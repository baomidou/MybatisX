# Stage 1A：XML / Java+Kotlin 注解 SQL 解析器与 Druid 隔离桥接（Wave 1 并行）

- **前置依赖**：Stage 0
- **可并行阶段**：Stage 1B、Stage 1C、Stage 2B
- **推荐模型**：高推理模型
- **独占写入范围**：
  - `src/main/java/com/baomidou/plugin/idea/mybatisx/highlight/validation/druid/DruidEngine.java`（仅追加 1 个 DTO 解析方法）
  - `src/main/java/com/baomidou/plugin/idea/mybatisx/highlight/validation/druid/impl/DruidEngineImpl.java`（委托调用新实现）
  - `src/main/java/com/baomidou/plugin/idea/mybatisx/highlight/validation/druid/impl/DruidSqlIrParserImpl.java`（新增）
  - `src/main/java/com/baomidou/plugin/idea/mybatisx/methodconvert/sql/**`
  - `src/main/java/com/baomidou/plugin/idea/mybatisx/kotlin/methodconvert/sql/**`（Kotlin 注解语句提取）
  - `src/test/java/com/baomidou/plugin/idea/mybatisx/methodconvert/sql/**`

---

## 1. 目标

实现 `XmlStatementParser`（XML → `MapperMethodIR`）与 `AnnotationSqlParser`（Java & Kotlin `@Select/@Update/@Delete/@Insert` + `@Options/@SelectKey/@ResultMap` → `MapperMethodIR`），精准划分**单表无损区、可控降级区与不可转红线**，同时完整保留 `XML ↔ 注解` 直通所需的全部附属元数据。

---

## 2. 核心设计约束

1. **严守 Druid 类加载隔离**：`DruidEngine` 运行在 `DruidEngineClassLoader`（child-first）中，任何 `com.alibaba.druid.*` 类**绝对禁止**出现在 `highlight.validation.druid.impl` 之外；跨边界传递一律使用纯插件 DTO。
2. **严守 Kotlin 可选插件隔离**：解析 Kotlin `KtAnnotationEntry`（`@Select`/`@Update`/`@Delete`/`@Insert`/`@Options`/`@SelectKey`/`@ResultMap` 及 raw string / `arrayOf` / `[...]` / `+` 拼接）的代码仅位于 `kotlin/methodconvert/sql/**`，通过 `KotlinMethodConvertBridge` 暴露纯 DTO 给 `AnnotationSqlParser`。

---

## 3. 交付清单与详细设计

### 3.1 `DruidEngine` 扩展：单表 SQL AST → 纯 DTO 结构化解析

1. 在 `DruidEngine` 新增方法（并在 `smokeTest()` 中补一条单表 `SELECT` 冒烟调用）：
   ```java
   @NotNull ParsedSqlStatement parseSingleTableSql(@Nullable String sql, @Nullable SqlDialect dialect);
   ```
2. `DruidSqlIrParserImpl` 内部使用 Druid `SQLParserUtils` 解析：
   - **硬红线识别（返回 `SemanticRisk(BLOCKING)`）**：
     - `SQLJoinTableSource` → `UNSUPPORTED_JOIN`
     - `SQLUnionQuery` → `UNSUPPORTED_UNION`
     - `SQLWithSubqueryClause` → `UNSUPPORTED_CTE`
     - `SQLOver` 窗口函数 → `UNSUPPORTED_WINDOW_FUNCTION`
     - `WHERE` / `FROM` 中嵌套相关子查询 → `UNSUPPORTED_SUBQUERY`
     - `MySqlInsertStatement` 含 `duplicateKeyUpdate` 等 Upsert → `UNSUPPORTED_UPSERT`
   - **单表提取（支持 `SELECT`、`UPDATE`、`DELETE`；`INSERT` 标记 `UNSUPPORTED_INSERT_TO_LAMBDA` 但完整保留 `rawSqlBody` 供 `XML ↔ 注解` 直通）**：
     - 表名 + 可选表别名（自动剥离列前缀别名，如 `t.order_no` → `order_no`）
     - 投影列表：`*`、具体列名、`DISTINCT`、`COUNT(*)`/`COUNT(1)`；含 `SUM/MAX/MIN/AVG` 或函数表达式标记 `WARNING (DEGRADED_RAW_SQL)`
     - `WHERE` 表达式树递归转换：`SQLBinaryOpExpr`（`=`/`!=`/`>`/`>=`/`<`/`<=`/`LIKE`/`AND`/`OR`）、`SQLInListExpr`、`SQLBetweenExpr`、`IS NULL`/`IS NOT NULL`；`CONCAT('%', ?, '%')` 还原为 `LIKE`/`LIKE_LEFT`/`LIKE_RIGHT`；复杂 SQL 函数表达式（如 `DATE(create_time) = ?`）产出 `RawSqlNode` + `WARNING (DEGRADED_RAW_SQL)`
     - `UPDATE` 的 `SET col = expr` 列表
     - `ORDER BY`、`GROUP BY`、`HAVING`、`LIMIT`（`GROUP BY`/`HAVING` 标 `WARNING (DEGRADED_RAW_SQL)` 允许降级生成）

### 3.2 动态标签与占位符预处理（复用 `MybatisXmlScanner`）

1. **`MybatisDynamicSqlPreprocessor.java`**
   - 扫描 XML 语句体或 `@Select("<script>...</script>")` 内部文本：
     - **展开 `<include refid="..."/>`**：通过回调读取同 Mapper `<sql id="...">`；若引用了外部命名空间或缺失片段，记录 `unresolvedIncludeRefIds` + `WARNING (UNRESOLVED_INCLUDE_REF)`。
     - 解码 XML 实体（`&lt;` `&gt;` `&amp;` `&quot;`）与 `<![CDATA[...]]>`。
     - **`<if test="...">...</if>`**：解析 OGNL 条件为 `DynamicGuard`（支持扁平与嵌套路径：`x != null`、`x != null and x != ''`、`reqVO.orderNo != null and reqVO.orderNo != ''`、`ids != null and !ids.isEmpty()` / `ids.size() > 0`、`arr != null and arr.length == 2`），并用合成注释标记包裹内部片段使整体可交由 Druid 解析。
     - **简单 `<choose>/<when>/<otherwise>`**：当各分支均为同层级条件谓词时，保留分支边界标记，解析为 `ChooseBranchNode`（供 Lambda 生成器还原为 `if / else if / else`）；无法安全线性展开的跨子句 `<choose>` 标 `DEGRADED_RAW_SQL` 并保留 `rawSqlBody`。
     - **`<foreach>`**：折叠为单占位符 `(__MYBATISX_FOREACH_0__)`，使 Druid 解析为 `SQLInListExpr`，还原后映射为 `PredicateOp.IN` / `NOT_IN` + `DynamicGuard.NOT_EMPTY_COLLECTION`。
     - **占位符识别**：将 `#{param}`、`#{reqVO.orderNo, jdbcType=...}`、`#{reqVO.createTime[0]}` 替换为可逆占位符 `__MYBATISX_PARAM_n__` 并解析为 `FlatParam` / `NestedPathParam` / 识别成对 `[0]`/`[1]` 为 `ArrayRangeParam`；`${...}` 标记 `WARNING (DEGRADED_RAW_SQL)`。
     - 处理 `<where>` / `<set>` / `<trim>` 的前导 `AND`/`OR`/尾部 `,` 自动裁剪。

### 3.3 两个 Parser 实现

1. **`XmlStatementParser.java`**（实现 `MethodRepresentationParser`，`mode = XML`）
   - 支持 `<select>`、`<update>`、`<delete>`、`<insert>` 四种标签。
   - **完整提取 `StatementMetadataIR`**：读取 `resultMap`、`resultType`、`parameterType`、`useGeneratedKeys`、`keyProperty`、`keyColumn`、`flushCache`、`useCache`、`timeout`、`fetchSize`、`statementType`、`resultSetType`、`resultOrdered` 以及 `<selectKey>` 子标签；若引用非空 `<resultMap>`（含 `<association>`/`<collection>`），记录 `RESULT_MAP_DEPENDENCY`。
   - **绑定方法签名与返回类型推断**：兼容 Java `PsiMethod` 与 Kotlin Light `PsiMethod` / `KtNamedFunction`：
     - 参数含 `IPage<DO>` → `SELECT_PAGE`；`BaseMapperX` 返回 `PageResult<DO>` + `PageParam` 参数 → `SELECT_PAGE`。
     - 返回自定义 VO/DTO/`Map` → `ReturnKind.UNSUPPORTED_CUSTOM_TYPE` + `BLOCKING (UNSUPPORTED_RETURN_TYPE)`（仅拦截转 Lambda，不影响转注解）。
     - `<insert>` → `StatementKind.INSERT` + `BLOCKING (UNSUPPORTED_INSERT_TO_LAMBDA)`。
   - **表名与逻辑删除校验**：
     - 校验 SQL 主表名与 `EntityMetaIR.tableName` 一致（忽略大小写与反引号），不一致标 `UNSUPPORTED_TABLE_MISMATCH`。
     - 依据 `EntityMetaIR.logicDelete` 自动识别并剥离 `WHERE` 中的 `deleted = 0` / `deleted IS NULL`（防止转 Lambda 后重复生成！）；若 `UPDATE` 仅执行 `SET deleted = 1` 且无其他业务更新列，识别为逻辑删除语义并合理映射为 `DELETE`（带提示）。
2. **`AnnotationSqlParser.java`**（实现 `MethodRepresentationParser`，`mode = ANNOTATION`）
   - Java 侧：解析 `@Select`、`@Update`、`@Delete`、`@Insert`（单字符串、Text Block `"""`、`+` 拼接、`{"..."}` 数组），同时读取同方法上的 `@ResultMap`、`@Options`、`@SelectKey`、`@Results`（`@Results` 含复杂嵌套时记录 `RESULTS_ANNOTATION_COMPLEX`）。
   - Kotlin 侧（`KotlinAnnotationStatementExtractor` 位于 `kotlin/methodconvert/sql/`）：复用 `KotlinAnnotationSqlFormatterImpl` 的字面量解析习惯，支持单串、raw string `"""...""".trimIndent()`、`+` 拼接、`arrayOf(...)`、`[...]`，并同样提取 `@ResultMap`、`@Options`、`@SelectKey`。
   - 剥离 `<script>...</script>` 包裹层后统一复用 `MybatisDynamicSqlPreprocessor` 与 `DruidEngine.parseSingleTableSql` 产出 `MapperMethodIR`。

---

## 4. 验收标准与测试命令

- **单测矩阵（纯 JUnit4 + 少量 Java/Kotlin PSI 测试）**：
  1. 单表静态 `SELECT` / `UPDATE` / `DELETE` / `COUNT` / `LIMIT 1` / `IPage` 分页 → 准确产出 `MapperMethodIR`
  2. 动态 XML：`<where>` + 多 `<if>`（含 `reqVO.orderNo` 嵌套路径）+ `<choose>/<when>/<otherwise>` + `<foreach>` `IN` + `BETWEEN #{arr[0]} AND #{arr[1]}` + `LIKE CONCAT('%', #{k}, '%')` → 准确还原 `DynamicGuard`、`ChooseBranchNode`、`NestedPathParam` 与 `ArrayRangeParam`
  3. 附属属性提取：`<insert useGeneratedKeys="true" keyProperty="id">` + `<selectKey>` + `resultMap` + `<include refid>` 展开与未解析告警
  4. 逻辑删除去重：XML 中的 `AND deleted = 0` / `AND deleted IS NULL` 识别后不进入普通条件节点
  5. 红线拦截与降级：`LEFT JOIN`/`UNION ALL`/CTE/窗口函数/相关子查询/自定义 VO 返回/`<insert>` → 精准 `BLOCKING`；`GROUP BY`/`HAVING`/函数表达式 → `WARNING (DEGRADED_RAW_SQL)`
  6. Java 与 Kotlin 注解全字面量格式（含 Kotlin `"""...""".trimIndent()` 与 `arrayOf(...)`）+ `@Options`/`@SelectKey`/`@ResultMap` 均解析通过
- **运行命令**：
  ```bash
  ./gradlew test --tests "com.baomidou.plugin.idea.mybatisx.methodconvert.sql.*"
  ```
