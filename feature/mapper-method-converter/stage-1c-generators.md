# Stage 1C：Java / Kotlin / XML 四形态代码生成器（Wave 1 并行）

- **前置依赖**：Stage 0
- **可并行阶段**：Stage 1A、Stage 1B、Stage 2B
- **推荐模型**：中速 / 高性价比模型（纯 IR → 代码文本渲染，不依赖 PSI，规则确定，易于单测）
- **独占写入范围**：
  - `src/main/java/com/baomidou/plugin/idea/mybatisx/methodconvert/generator/**`
  - `src/test/java/com/baomidou/plugin/idea/mybatisx/methodconvert/generator/**`

---

## 1. 目标

实现 4 个 `MethodRepresentationGenerator`（纯 Java，**不修改 PSI 文件、不依赖 Kotlin PSI**，仅输出格式化后的目标 Java / Kotlin / XML 代码文本、`import` FQN 集合与 `@Param` 需求清单），供实时 Preview 与跨文件原子写回共同复用。

---

## 2. 交付清单与详细设计

### 2.1 `SqlBodyBuilder.java`（XML 与注解共用的 SQL 渲染内核）

- **投影生成（默认符合阿里规约，可配置切换）**：
  - 全列（`ALL_ENTITY_COLUMNS`）：
    - `options.fullEntitySelectStyle == EXPLICIT_PREFER_BASE_COLUMN_LIST`（默认）：
      - 面向 **XML** 且目标 XML 存在 `<sql id="Base_Column_List">` → 生成 `SELECT <include refid="Base_Column_List"/>`
      - 面向 **XML（无 `Base_Column_List`）** 或 **注解** → 展开 `ir.entityMeta.allPersistentColumns` 显式列名
    - `options.fullEntitySelectStyle == SELECT_STAR` → 生成 `SELECT *`
  - 指定列 / 单列解包：输出精确列名（如 `SELECT sku_code` / `SELECT DISTINCT sku_code`）
  - `SELECT_COUNT` → `SELECT COUNT(1)`；`SELECT_EXISTS` → 按方言生成 `SELECT COUNT(1) > 0`（或兼容方言写法）
  - `SELECT_PAGE` → 生成标准业务查询 SQL（**不手写 `LIMIT`**，由 MyBatis-Plus 分页拦截器自动接管）
- **动态 `WHERE` 树与 `ChooseBranchNode` 渲染**：
  - 递归渲染 `LogicalGroup`、`PredicateNode`、`ChooseBranchNode`、`RawSqlNode`；存在任意动态条件时外层用 `<where>...</where>` 包裹，内部生成 `<if test="...">AND ...</if>` 与 `<choose><when test="...">...</when><otherwise>...</otherwise></choose>`
  - 参数表达式渲染：
    - `FlatParam` → `#{orderNo}`
    - `NestedPathParam` → 有 `@Param` 或多参数时 `#{reqVO.orderNo}`，单 POJO 无 `@Param` 时支持 `#{orderNo}`
    - `ArrayRangeParam` → `<if test="reqVO.createTime != null and reqVO.createTime.length == 2">AND col BETWEEN #{reqVO.createTime[0]} AND #{reqVO.createTime[1]}</if>`
    - `BetweenPairParam(partialIfPresent = true)` → 自动拆分为独立 `<if test="start != null">AND col &gt;= #{start}</if>` 与 `<if test="end != null">AND col &lt;= #{end}</if>`
  - OGNL 判空生成规则：
    - `NOT_NULL` → `x != null`
    - `NOT_BLANK` → `x != null and x != ''`
    - `NOT_EMPTY_COLLECTION` → `ids != null and !ids.isEmpty()`
    - `NOT_EMPTY_ARRAY` → `arr != null and arr.length > 0`
    - `ARRAY_LENGTH_TWO` → `arr != null and arr.length == 2`
  - `IN` / `NOT IN` 自动生成标准 `<foreach collection="..." item="item" open="(" separator="," close=")">#{item}</foreach>`
  - `LIKE` 系列按 `env.sqlDialect` 生成 `CONCAT('%', #{x}, '%')` / `CONCAT(#{x}, '%')` / `CONCAT('%', #{x})`（PostgreSQL/Oracle 按方言适配）
  - **XML 转义**：`needsXmlEscaping = true` 时（XML 全部 + 注解含 `<script>` 时），自动将 `<`、`<=`、`>`、`&` 转为 `&lt;`、`&lt;=`、`&gt;`、`&amp;`
- **逻辑删除智能对齐（复用 `LogicDeleteConfig` 语义）**：
  - `SELECT` / `UPDATE`：当 `ir.entityMeta.logicDelete.detected == true` 且 `options.logicDeletePolicy == AUTO_APPEND` 且 `WHERE` 中尚未包含逻辑删除列时，自动附加 `AND <col> = <notDeletedLiteral>`（或 `AND <col> IS NULL`）。
  - `DELETE` 软删除改写：当 `ir.statementKind == DELETE` 且 `ir.entityMeta.logicDelete.detected == true` 且 `options.logicDeletePolicy == AUTO_APPEND` 且 `options.rewriteDeleteToSoftUpdate == true` 时，自动生成软删除语句（标为 `<update>` / `@Update`）：
    `UPDATE <table> SET <col> = <deletedLiteral> <where> ... AND <col> = <notDeletedLiteral> </where>`，避免误变物理 `DELETE`！

### 2.2 `XmlStatementGenerator.java`（IR → XML + Java/Kotlin 抽象方法签名）

- 生成完整 `<select>` / `<update>` / `<delete>` / `<insert>` 标签（若 `DELETE` 触发逻辑软删除改写则产出 `<update>`）
- **完整还原 `StatementMetadataIR`**：`id`、`resultMap` / `resultType`、`parameterType`、`useGeneratedKeys`、`keyProperty`、`keyColumn`、`flushCache`、`useCache`、`timeout`、`fetchSize`、`statementType`、`resultSetType`、`resultOrdered` 以及 `<selectKey>` 子标签
- `resultType` 自动根据返回类型推算（`List<DO>` / `IPage<DO>` / `PageResult<DO>` → `DO` FQN，`List<String>` → `java.lang.String`，`Long` → `java.lang.Long`）
- 调用仓库现有 `MybatisSqlFormatter`（按项目 `.sqlformat` / 全局配置）格式化最终 XML 片段
- 按 `ir.sourceLanguage` 生成对应的接口抽象方法签名：
  - Java：去除 `default` 与方法体，多参数或命名引用补 `@Param`
  - Kotlin：去除方法体与 `=` 表达式体，保留参数可空性（`?`）与返回类型，补 `@Param`

### 2.3 `AnnotationSqlGenerator.java`（IR → Java / Kotlin `@Select/@Update/@Delete/@Insert`）

- 判断是否含动态标签（`<where>`/`<if>`/`<choose>`/`<foreach>`/`<set>`/`<trim>`）：
  - 含动态标签：自动包裹 `<script>...</script>` 并启用 XML 转义
  - 纯静态 SQL：不包 `<script>`，保留原生 `<`、`<=` 可读性
- **完整生成附属注解**：
  - `statementMetadata.resultMap` → `@ResultMap("...")`
  - `statementMetadata.options` 非空字段 → `@Options(useGeneratedKeys = true, keyProperty = "id", ...)`
  - `statementMetadata.selectKey` → `@SelectKey(statement = ..., keyProperty = ..., before = ..., resultType = ...)`
- **双语言与格式风格自适应（遵循项目 `AnnotationSqlStyle`）**：
  - **Java**：遵循项目 `AnnotationSqlStyle`；为 `PRESERVE` 时，JDK ≥ 15 生成 Text Block `"""\n...\n"""`，JDK < 15 生成多行 `"..." + \n "..."` 拼接
  - **Kotlin**：遵循项目 `AnnotationSqlStyle`；为 `PRESERVE` 时默认生成整洁的 Kotlin raw string `"""\n...\n""".trimIndent()`
- 接入仓库现有 `AnnotationSqlFormatter`（支持 `kotlin = false / true`）美化注解 SQL，返回需新增的 `org.apache.ibatis.annotations.*` import 集合

### 2.4 `LambdaCodeGenerator.java`（IR → Java / Kotlin 标准 `default Lambda`）

- **能力评估 `assess()`**：
  - 含任意 `BLOCKING` 风险（`UNSUPPORTED_JOIN`/`UNSUPPORTED_UNION`/`UNSUPPORTED_CTE`/`UNSUPPORTED_WINDOW_FUNCTION`/`UNSUPPORTED_SUBQUERY`/`UNSUPPORTED_UPSERT`/`UNSUPPORTED_TABLE_MISMATCH`/`UNSUPPORTED_INSERT_TO_LAMBDA`/`UNSUPPORTED_RETURN_TYPE`/`UNSUPPORTED_POST_PROCESS`） → `UNSUPPORTED` 并附原因
  - 含 `DEGRADED_RAW_SQL`（`GROUP BY`/`HAVING`/自定义 SQL 函数表达式） → `DEGRADED`（允许生成 `.groupBy()`/`.having()`/`.apply()`/`.last()`）
- **Java 生成规则**：
  - `Wrappers.<DO>lambdaQuery()` / `Wrappers.<DO>lambdaUpdate()`
  - 3 参动态条件自动复用 `env.utilStyle`（Hutool `StrUtil.isNotBlank` / Spring `StringUtils.hasText` / Apache `StringUtils.isNotBlank` / 原生判空）
  - `NestedPathParam` → `reqVO.getOrderNo()`；`ArrayRangeParam` → 判空后 `between(DO::getCreateTime, arr[0], arr[1])`
  - `ChooseBranchNode` → 生成整洁的 `if (...) { ... } else if (...) { ... } else { ... }` 分支块
  - `SELECT_PAGE` → `selectPage(page, wrapper)`
  - 单列返回 → `.select(DO::getSkuCode)` + `.stream().map(DO::getSkuCode).toList()`（JDK < 16 自动 `.collect(Collectors.toList())`）
  - 保留 `earlyReturns`（在 `Lambda ↔ LambdaX` 互转时不丢失！）
- **Kotlin 生成规则（`ir.sourceLanguage == KOTLIN`）**：
  - 根据 `options.kotlinLambdaStyle` 与 `env.ktWrapperAvailable`：
    - 默认 `KT_WRAPPER`（且 classpath 存在 `KtQueryWrapper`）：生成 `KtQueryWrapper(DO::class.java)` / `KtUpdateWrapper(DO::class.java)` + 属性引用 `DO::orderNo`
    - 切回 `LAMBDA_WRAPPER`（或无 `KtQueryWrapper`）：生成 `Wrappers.lambdaQuery(DO::class.java)` + `DO::getOrderNo` / `SFunction { it.orderNo }`
  - 判空使用地道 Kotlin 表达式（`!orderNo.isNullOrBlank()`、`!ids.isNullOrEmpty()`、`status != null`）
  - `NestedPathParam` → `reqVO.orderNo`；单列返回 → `.map { it.skuCode }`（可选 `.distinct()`）；`SELECT_FIRST_ONE` → `.firstOrNull()` 或 `.last("LIMIT 1")`
  - 简单单链支持表达式体 `fun ... = selectList(...)`，含早退或 `if-else` 生成块体 `{ ... }`

### 2.5 `LambdaXCodeGenerator.java`（IR → Java / Kotlin `default LambdaX`）

- 能力评估 `assess()`：先复用 `LambdaCodeGenerator` 的红线校验；若 `env.lambdaXCapability.available == false`，返回 `UNSUPPORTED(LAMBDA_X_NOT_FOUND)`。
- **极简快捷方法折叠**（`options.preferLambdaXShorthand && 无复杂排序/投影/早退/分页 && 单条件 EQ && env.lambdaXCapability 支持该签名`）：
  - Java：`return selectList(FactoryOrderDetailDO::getOrderNo, orderNo);`
  - Kotlin：`fun selectListByOrderNo(orderNo: String): List<FactoryOrderDetailDO> = selectList(FactoryOrderDetailDO::getOrderNo, orderNo)`
- **WrapperX 链式生成**：
  - 按 `env.lambdaXCapability` 实际内省到的方法集合生成 `eqIfPresent`/`likeIfPresent`/`inIfPresent`/`betweenIfPresent`（含 2 参数组 `betweenIfPresent(DO::getCreateTime, reqVO.getCreateTime())` / Kotlin `reqVO.createTime`）；不存在对应 `*IfPresent` 时优雅回退到标准 3 参写法。
  - `SELECT_PAGE` + `PageResult<DO>` → `selectPage(reqVO, new LambdaQueryWrapperX<DO>()...)`。
  - `SELECT_FIRST_ONE` → 优先 `selectFirstOne(wrapper)`，否则回退 `.last("LIMIT 1")` + `selectOne`。

---

## 3. 验收标准与测试命令

- **纯 JUnit4 黄金快照测试（秒级运行）**：
  1. 同一份 `MapperMethodIR` 分别生成 XML（复用 `Base_Column_List` 与展开显式列对比、`SELECT *` 开关）、Java 注解（JDK 17 Text Block & JDK 11 拼接）、Kotlin 注解（`"""...""".trimIndent()`）、Java Lambda（Hutool & Spring）、Kotlin Lambda（`KtQueryWrapper` & `LambdaQueryWrapper`）、Java/Kotlin LambdaX（快捷 1 行 & WrapperX 展开）
  2. `<choose>/<when>/<otherwise>` ↔ Java/Kotlin `if / else if / else` 双向渲染校验
  3. `@TableLogic`：`SELECT`/`UPDATE` 自动补齐 `deleted = 0` 且不重复；`DELETE` 改写为 `<update>` / `@Update` `SET deleted = 1 WHERE ... AND deleted = 0`
  4. `OrderPageReqVO` 嵌套路径 + `selectPage(reqVO, wrapper)` + 数组版 `betweenIfPresent` 渲染校验
  5. `<insert>` + `@Options(useGeneratedKeys = true, keyProperty = "id")` + `@SelectKey` + `@ResultMap` 渲染校验
  6. `<` / `<=` 在纯 `@Select` 不转义、在 `<script>` 与 XML 中正确转义为 `&lt;` / `&lt;=`
- **运行命令**：
  ```bash
  ./gradlew test --tests "com.baomidou.plugin.idea.mybatisx.methodconvert.generator.*"
  ```
