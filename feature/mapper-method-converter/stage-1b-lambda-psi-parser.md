# Stage 1B：Java & Kotlin Lambda / LambdaX PSI 解析器（Wave 1 并行）

- **前置依赖**：Stage 0
- **可并行阶段**：Stage 1A、Stage 1C、Stage 2B
- **推荐模型**：高推理模型
- **独占写入范围**：
  - `src/main/java/com/baomidou/plugin/idea/mybatisx/methodconvert/lambda/parser/**`
  - `src/main/java/com/baomidou/plugin/idea/mybatisx/kotlin/methodconvert/parser/**`
  - `src/test/java/com/baomidou/plugin/idea/mybatisx/methodconvert/lambda/parser/**`

---

## 1. 目标

解析 **Java Mapper `default` 方法**与 **Kotlin Mapper 接口默认方法** 的 PSI AST，精准识别 **标准 `default Lambda`**（含 Kotlin `KtQueryWrapper`/`KtUpdateWrapper`）与 **`default LambdaX`**（含混写态），输出完整的 `MapperMethodIR`，并准确捕获**早退守卫、ReqVO 嵌套属性路径、数组版 `betweenIfPresent`、`if-else` 分支、分页、Stream/Kotlin 集合惯用法与 MP 隐式语义风险（含逻辑软删除）**。

---

## 2. 复用与隔离原则

1. **优先复用仓库现有能力**：参考/复用 `sqlconvert/method/JavaWrapperPsiParser` 已验证的 Wrapper 方法表、常量求值、枚举 getter 解析、`EntityMetadataResolver`、`LogicDeleteResolver` 经验，同时补齐代码转换专用的元数据（源属性名、早退守卫、POJO 嵌套表达式、`if-else` 分支结构、`Lambda` vs `LambdaX` 分类、风险审计）。
2. **Kotlin 隔离**：Kotlin PSI 解析器（`KotlinLambdaPsiParser`、`KotlinLambdaMethodClassifier`）全部放在 `kotlin/methodconvert/parser/**`，通过 `KotlinMethodConvertBridge` 被编排器调用。

---

## 3. 核心识别规则与交付清单

### 3.1 形态判定：`LambdaMethodClassifier.java` & `KotlinLambdaMethodClassifier.java`

判定一个 Java `default` 方法或 Kotlin 有方法体的接口函数属于 `LAMBDA` 还是 `LAMBDA_X`（或非 Wrapper 方法）：
- 出现 `LambdaQueryWrapperX` / `LambdaUpdateWrapperX`（含用户自定义 WrapperX 类）且调用了 `*IfPresent` 方法，或直接调用 `BaseMapperX` 快捷方法（`selectList(SFunction, Object)`、`selectOne(SFunction, Object)`、`selectFirstOne(...)`、`selectPage(PageParam, Wrapper)`） → `LAMBDA_X`
- 出现标准 `LambdaQueryWrapper` / `LambdaUpdateWrapper` / `Wrappers.lambdaQuery()` / `Wrappers.lambdaUpdate()` / Kotlin `KtQueryWrapper` / `KtUpdateWrapper` / `Wrappers.ktQuery()` / `Wrappers.ktUpdate()`，或仅实例化 `WrapperX` 但未调用任何 X 特有方法 → `LAMBDA`（记录原始包装类类型以支持 `Lambda ↔ LambdaX` 互转）
- 方法体不含任何 Mapper 查询/更新/删除调用 → 不可转换

### 3.2 Java 解析引擎：`AbstractLambdaPsiParser` + `LambdaPsiParser` + `LambdaXPsiParser`

按顺序拆解 Java `default` 方法体的语句序列：

1. **前置短路早退守卫提取（`EarlyReturnExtractor`）**
   - 识别方法顶部的守卫模式：
     ```java
     if (StringUtils.isBlank(orderNo)) { return Collections.emptyList(); }
     if (CollUtil.isEmpty(ids)) { return List.of(); }
     if (reqVO == null || StrUtil.isBlank(reqVO.getOrderNo())) { return PageResult.empty(); }
     if (id == null) { return null; }
     ```
   - 解析受保护参数表达式（含 `NestedPathParam`）、判空类型（`NOT_BLANK` / `NOT_EMPTY_COLLECTION` / `NOT_NULL`）及返回值语义（`EMPTY_LIST` / `NULL` / `ZERO` / `FALSE` / `EMPTY_PAGE`）。
   - 写入 `MapperMethodIR.earlyReturns`，附加 `SemanticRisk(WARNING, EARLY_RETURN_SEMANTIC_CHANGE)`（**绝不能**把早退守卫当成普通 `<if>`！）。

2. **Wrapper 链式调用与分支拆解（`WrapperChainAnalyzer`）**
   - 支持内联写法与局部变量写法（含 `if (...) { query.eq(...); }` 单分支折叠为 `DynamicGuard`）。
   - **支持 `if / else if / else` 多分支**：当各分支仅向同一 Wrapper 追加谓词时，构造成 `ChooseBranchNode`（便于转为 `<choose>/<when>/<otherwise>`）。
   - **方法引用解析（`SFunction` → 属性名 + 列名）**：解析 `DO::getSkuCode` / `DO::isDeleted` → 还原实体属性名与 DB 列名。
   - **POJO / ReqVO 参数表达式解析**：
     - 扁平参数 `orderNo` → `FlatParam("orderNo")`
     - Getter 链 `reqVO.getOrderNo()` / `reqVO.getFilter().getCode()` → `NestedPathParam("reqVO", ["orderNo"], ...)`
     - 2 参数组范围 `betweenIfPresent(DO::getCreateTime, reqVO.getCreateTime())` → 当第二个参数类型为数组（如 `LocalDateTime[]`）时，识别为 `ArrayRangeParam` + `DynamicGuard.ARRAY_LENGTH_TWO`；3 参 `betweenIfPresent(col, start, end)` → `BetweenPairParam(partialIfPresent = true)`。
   - **标准 MP 与 LambdaX 谓词映射**：
     - 2 参标准谓词（`eq`/`ne`/`gt`/`ge`/`lt`/`le`/`like`/`notLike`/`likeLeft`/`likeRight`/`in`/`notIn`/`between`/`isNull`/`isNotNull`）→ `DynamicGuard.ALWAYS`
     - 3 参（带 `boolean condition` 首参）→ 分析首参表达式（Hutool / Spring / Commons / 原生判空）还原精准 `DynamicGuard`
     - LambdaX `*IfPresent` 谓词 → 根据参数 Java 类型自动推导 `DynamicGuard`（`String` → `NOT_BLANK`、`Collection` → `NOT_EMPTY_COLLECTION`、数组 → `NOT_EMPTY_ARRAY` / `ARRAY_LENGTH_TWO`、其他 → `NOT_NULL`）
   - **逻辑分组嵌套**：`.and(w -> ...)` / `.or(w -> ...)` 与扁平 `.or()` → `LogicalGroup`。
   - **投影、分组、排序与更新**：`.select(...)`、`.groupBy(...)`、`.having(...)`、`.orderByAsc/Desc(...)`、`.last("LIMIT 1")`（识别为 `limit = 1`；其他 `.last(...)`/`.apply(...)` 记为 `RawSqlNode` + `DEGRADED_RAW_SQL`）、`LambdaUpdateWrapper.set(...)` / `setSql(...)`。

3. **终结调用与后置流分析（`TerminalCallAnalyzer`）**
   - 终结方法映射：
     - `selectList(w)` → `SELECT_LIST`
     - `selectOne(w)` → `SELECT_ONE`
     - `selectFirstOne(w)` / `selectOne(w)` + `LIMIT 1` → `SELECT_FIRST_ONE`
     - `selectCount(w)` → `SELECT_COUNT`
     - `exists(w)` → `SELECT_EXISTS`
     - `selectPage(page, w)`（标准 `IPage<DO>`）或 `selectPage(reqVO, w)`（`BaseMapperX` 返回 `PageResult<DO>`） → `SELECT_PAGE`（记录 `PaginationParamIR`）
     - `delete(w)` → `DELETE`
     - `update(entity, w)` → `UPDATE`（若 `entity != null` 且实体含 `@TableField(fill = ...)`，记 `AUTO_FILL_LOST`）
   - `BaseMapperX` 快捷终结方法（如 `selectList(DO::getOrderNo, orderNo)`、`selectOne(DO::getCode, code)`、`selectCount(DO::getStatus, status)`）→ 直接构造单条件 `EQ` + 对应 `StatementKind`。
   - **后置流惯用法识别**：
     - `.stream().map(DO::getSkuCode).toList()` / `.collect(Collectors.toList())` → `STREAM_MAP_SINGLE_COLUMN`（收窄投影列为 `skuCode`）
     - 追加 `.distinct()` → `STREAM_DISTINCT_MAP`（设置 `projection.distinct = true`）
     - `.stream().findFirst().orElse(null)` → `FIND_FIRST_OR_ELSE_NULL`（设置 `SELECT_FIRST_ONE` + `limit = 1`）
     - 其余复杂流操作（`.filter(...)`、`Collectors.toMap(...)`、外部方法调用）→ `BLOCKING (UNSUPPORTED_POST_PROCESS)`。

### 3.3 Kotlin 解析引擎：`KotlinLambdaPsiParser.java`（位于 `kotlin/methodconvert/parser/`）

与 Java 解析器产出**完全同构的 `MapperMethodIR`**（`sourceLanguage = KOTLIN`），额外覆盖 Kotlin 专属语法：
- **函数体形态**：支持表达式体 `fun findByOrderNo(orderNo: String) = selectList(...)` 与块体 `fun findByOrderNo(...): List<DO> { ... }`。
- **双 Wrapper 风格全兼容**：
  - `KtQueryWrapper(DO::class.java)` / `KtUpdateWrapper(DO::class.java)` / `Wrappers.ktQuery(DO::class.java)` → 解析属性引用 `DO::orderNo`（`KtCallableReferenceExpression`）。
  - `LambdaQueryWrapper<DO>()` / `LambdaQueryWrapperX<DO>()` / `LambdaUpdateWrapper<DO>()` → 同时支持 `DO::getOrderNo`、`SFunction { it.orderNo }`、`(DO::getOrderNo)`。
- **Kotlin 惯用法**：
  - 前置早退守卫：`if (orderNo.isNullOrBlank()) return emptyList()`、`if (ids.isNullOrEmpty()) return emptyList()`、`if (id == null) return null`
  - 判空条件参数：`!orderNo.isNullOrBlank()`、`!ids.isNullOrEmpty()`、`status != null`
  - POJO 属性访问：`reqVO.orderNo` → `NestedPathParam("reqVO", ["orderNo"], ...)`；数组范围 `betweenIfPresent(DO::getCreateTime, reqVO.createTime)` → `ArrayRangeParam`
  - `if / else if / else` 与 `when` 简单分支 → `ChooseBranchNode`
  - Kotlin 后置集合链：`.map { it.skuCode }` / `.map(DO::skuCode)` → `STREAM_MAP_SINGLE_COLUMN`；`.distinct()` → `STREAM_DISTINCT_MAP`；`.firstOrNull()` → `FIND_FIRST_OR_ELSE_NULL`；`.filter { ... }` / `.associateBy { ... }` → `BLOCKING (UNSUPPORTED_POST_PROCESS)`。

### 3.4 MP 隐式机制风险自动标注（Java & Kotlin 共用）

- 实体启用逻辑删除（`@TableLogic` 或全局配置）：
  - `SELECT` / `UPDATE` → 附加 `LOGIC_DELETE_MISSING`（供生成器自动补齐）
  - `DELETE`（`delete(wrapper)`） → 附加 `LOGIC_DELETE_SOFT_REWRITE`（供生成器改写为软删除 `UPDATE` 并提醒用户）
- 实体存在 `typeHandler` 或 `autoResultMap = true` → 附加 `TYPE_HANDLER_LOST`（`WARNING`）
- 标准 `in(col, list)` 无判空守卫 → 附加 `EMPTY_IN_COLLECTION`（`WARNING`）

---

## 4. 验收标准与测试命令

- **Java & Kotlin PSI 单测用例（基于 `BasePlatformTestCase`，内建轻量 Stub `BaseMapper`/`BaseMapperX`/`LambdaQueryWrapper`/`LambdaQueryWrapperX`/`KtQueryWrapper`/`IPage`/`PageResult`）**：
  1. `BaseMapperX` 1 行快捷调用（Java & Kotlin）→ `SELECT_LIST` + 单条件 `EQ`
  2. 早退 + 混写 `LambdaQueryWrapperX` + `.select()` + `.stream().map().toList()`（及 Kotlin `.map { it.skuCode }` / `.firstOrNull()`）
  3. `OrderPageReqVO` 嵌套属性 + `selectPage(reqVO, wrapper)` + 数组版 `betweenIfPresent(DO::getCreateTime, reqVO.getCreateTime())`
  4. Kotlin `KtQueryWrapper(DO::class.java).eq(DO::orderNo, orderNo)` 与 `LambdaQueryWrapperX` 均准确解析
  5. `if / else if / else` 分支 → `ChooseBranchNode`；嵌套 `.and(w -> w.eq(...).or().like(...))`
  6. `delete(wrapper)` + `@TableLogic` → 精准标记 `LOGIC_DELETE_SOFT_REWRITE`
  7. 复杂 `.filter()` / `Collectors.toMap()` / Kotlin `.associateBy()` → 精准触发 `UNSUPPORTED_POST_PROCESS` 拦截
- **运行命令**：
  ```bash
  ./gradlew test --tests "com.baomidou.plugin.idea.mybatisx.methodconvert.lambda.parser.*"
  ```
