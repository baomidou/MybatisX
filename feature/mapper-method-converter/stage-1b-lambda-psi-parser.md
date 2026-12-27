# Stage 1B：Lambda & LambdaX Java PSI 解析器（Wave 1 并行）

- **前置依赖**：Stage 0
- **可并行阶段**：Stage 1A、Stage 1C、Stage 2B
- **推荐模型**：高推理模型
- **独占写入范围**：
  - `src/main/java/com/baomidou/plugin/idea/mybatisx/methodconvert/lambda/parser/**`
  - `src/test/java/com/baomidou/plugin/idea/mybatisx/methodconvert/lambda/parser/**`

---

## 1. 目标

解析 Mapper 接口中 `default` 方法的 Java PSI AST，精准识别 **标准 `default Lambda`** 与 **`default LambdaX`**（含混写态），输出完整的 `MapperMethodIR`，并准确捕获**早退守卫、Stream 惯用法、不可下推逻辑与 MP 隐式语义风险**。

---

## 2. 核心识别规则与交付清单

### 2.1 形态判定：`LambdaMethodClassifier.java`

判定一个 `default` 方法属于 `LAMBDA` 还是 `LAMBDA_X`（或非 Wrapper 方法）：
- 出现 `LambdaQueryWrapperX` / `LambdaUpdateWrapperX`（含用户自定义 WrapperX 类）且调用了 `*IfPresent` 方法，或直接调用 `BaseMapperX` 快捷方法（`selectList(SFunction, Object)`、`selectOne(SFunction, Object)`、`selectFirstOne(...)`） → `LAMBDA_X`
- 出现标准 `LambdaQueryWrapper` / `LambdaUpdateWrapper` / `Wrappers.lambdaQuery()` / `Wrappers.lambdaUpdate()` / 仅实例化 `LambdaQueryWrapperX` 但未调用任何 X 特有方法 → 判定为 `LAMBDA`（同时记录原始包装类类型以便用户互转 `Lambda ↔ LambdaX`）
- 方法体不含任何 Mapper 查询/更新调用 → 不可转换

### 2.2 `LambdaPsiParser.java` & `LambdaXPsiParser.java`（共用核心引擎 `AbstractLambdaPsiParser`）

按顺序拆解 `default` 方法体的语句序列：

1. **前置短路早退守卫提取（`EarlyReturnExtractor`）**
   - 识别方法顶部的守卫模式（如用户截图第 44-46 行）：
     ```java
     if (StringUtils.isBlank(orderNo)) { return Collections.emptyList(); }
     if (CollUtil.isEmpty(ids)) { return List.of(); }
     if (id == null) { return null; }
     ```
   - 解析受保护参数名、判空类型（`NOT_BLANK` / `NOT_EMPTY_COLLECTION` / `NOT_NULL`）及返回值语义（`EMPTY_LIST` / `NULL` / `ZERO` / `FALSE`）
   - 写入 `MapperMethodIR.earlyReturns`，同时附加 `SemanticRisk(WARNING, EARLY_RETURN_SEMANTIC_CHANGE)`（注意：**绝不能**把早退守卫当成可选 `<if>` 条件！）

2. **Wrapper 链式调用拆解（`WrapperChainAnalyzer`）**
   - 支持两种风格：
     - 内联写法：`return selectList(new LambdaQueryWrapperX<DO>().eq(...));`
     - 局部变量写法：`LambdaQueryWrapper<DO> query = ...; query.eq(...); if (cond) { query.like(...); } return selectList(query);`
   - **支持 `if (...) { wrapper.eq(...); }` 语句块**：自动将外部 `if` 条件折叠为对应 `PredicateNode` 的 `DynamicGuard`！
   - **方法引用解析（`SFunction` → 属性名）**：
     - 解析 `FactoryOrderDetailDO::getSkuCode` / `DO::isDeleted` → 还原为实体属性名 `skuCode` / `deleted`，并通过 `EntityMetaIR` 映射到数据库列名。
   - **标准 MP 谓词映射**：
     - 2 参：`eq`、`ne`、`gt`、`ge`、`lt`、`le`、`like`、`notLike`、`likeLeft`、`likeRight`、`in`、`notIn`、`between`、`isNull`、`isNotNull` → `DynamicGuard.ALWAYS`
     - 3 参（带 `boolean condition` 首参）：分析首参表达式（如 `StringUtils.isNotBlank(x)`、`x != null`、`CollUtil.isNotEmpty(ids)`）→ 对应 `DynamicGuard`
   - **LambdaX 谓词映射**：
     - `eqIfPresent`、`neIfPresent`、`gtIfPresent`、`geIfPresent`、`ltIfPresent`、`leIfPresent`、`likeIfPresent`、`inIfPresent`、`betweenIfPresent` → 根据参数 Java 类型自动推导精准 `DynamicGuard`（`String` → `NOT_BLANK`，`Collection` → `NOT_EMPTY_COLLECTION`，数组 → `NOT_EMPTY_ARRAY`，其他 → `NOT_NULL`）
   - **逻辑分组嵌套**：
     - `.and(w -> w.eq(...).or().eq(...))` / `.or(w -> ...)` → 递归构造 `LogicalGroup(AND | OR, children)`
     - 链式扁平 `.or()` → 按优先级拆分为 `LogicalGroup(OR, ...)`
   - **投影、排序与更新**：
     - `.select(DO::getA, DO::getB)` → `ProjectionIR`
     - `.orderByAsc(...)` / `.orderByDesc(...)` → `OrderByIR`
     - `.last("LIMIT 1")` / `.last("limit 1")` → 识别为 `limit = 1`；其他 `.last(...)` / `.apply(...)` 记为 `RawSqlNode` + `DEGRADED_RAW_SQL`
     - `LambdaUpdateWrapper.set(DO::getX, val)` / `setSql(...)` → `updateAssignments`

3. **`BaseMapper` / `BaseMapperX` 终结调用与后置流分析（`TerminalCallAnalyzer`）**
   - 终结方法映射：
     - `selectList(w)` → `SELECT_LIST`
     - `selectOne(w)` → `SELECT_ONE`
     - `selectFirstOne(w)` / `selectOne(w)`+`LIMIT 1` → `SELECT_FIRST_ONE`
     - `selectCount(w)` → `SELECT_COUNT`
     - `exists(w)` → `SELECT_EXISTS`
     - `delete(w)` → `DELETE`
     - `update(entity, w)` → `UPDATE`（若 `entity != null` 且实体存在 `@TableField(fill = ...)`，记 `AUTO_FILL_LOST` 风险）
   - `BaseMapperX` 快捷终结方法（如用户截图第 39 行 `selectList(DO::getOrderNo, orderNo)`）：直接构造单条件 `EQ` + `SELECT_LIST`。
   - **后置流惯用法识别**：
     - `selectList(q).stream().map(DO::getSkuCode).toList()` / `.collect(Collectors.toList())` → `STREAM_MAP_SINGLE_COLUMN`（且校验与 `.select(DO::getSkuCode)` 一致或自动收窄投影列为 `skuCode`）
     - 追加 `.distinct()` → `STREAM_DISTINCT_MAP`（设置 `projection.distinct = true`）
     - `selectList(q).stream().findFirst().orElse(null)` → `FIND_FIRST_OR_ELSE_NULL`（设置 `SELECT_FIRST_ONE` + `limit = 1`）
     - 其余复杂流操作（`.filter(...)`、`.collect(Collectors.toMap(...))`、调用其他 Bean/方法）→ `UNSUPPORTED_JAVA_POST_PROCESS`（`BLOCKING` 风险，禁止静默丢弃转 SQL）

4. **MP 隐式机制风险自动标注**
   - 实体有 `@TableLogic` → 附加 `LOGIC_DELETE_MISSING`（`INFO`/`WARNING`，供 Generator 自动补齐）
   - 实体存在 `typeHandler` 或 `autoResultMap = true` → 附加 `TYPE_HANDLER_LOST`（`WARNING`）
   - 标准 `in(DO::getId, list)` 无判空守卫 → 附加 `EMPTY_IN_COLLECTION`（`WARNING`）

---

## 3. 验收标准与测试命令

- **PSI 单测用例（基于 `BasePlatformTestCase`，内建轻量 Stub `BaseMapper`/`BaseMapperX`/`LambdaQueryWrapper`/`LambdaQueryWrapperX`）**：
  1. 截图案例 1：`selectListByOrderNo`（`BaseMapperX` 1 行快捷调用）→ `SELECT_LIST` + 单条件 `EQ`
  2. 截图案例 2：`selectSkuCodeListByOrderNo`（早退 + 混写 `LambdaQueryWrapperX` + `.select()` + `.stream().map().toList()`）→ 正确提取 `earlyReturns`、`singleColumnProperty = "skuCode"`、`STREAM_MAP_SINGLE_COLUMN`
  3. 嵌套 `.and(w -> w.eq(...).or().like(...))` + 外部 `if (cond) { query.eq(...); }`
  4. `LambdaUpdateWrapper` 的 `.set()` + `.eq()` + 自动填充字段风险识别
  5. 复杂 `.filter()` / `Collectors.toMap()` → 精准触发 `UNSUPPORTED_JAVA_POST_PROCESS` 拦截
- **运行命令**：
  ```bash
  ./gradlew test --tests "com.baomidou.plugin.idea.mybatisx.methodconvert.lambda.parser.*"
  ```
