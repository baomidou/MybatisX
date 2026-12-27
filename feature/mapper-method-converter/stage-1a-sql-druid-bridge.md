# Stage 1A：XML / 注解 SQL 解析器与 Druid 隔离桥接（Wave 1 并行）

- **前置依赖**：Stage 0
- **可并行阶段**：Stage 1B、Stage 1C、Stage 2B
- **推荐模型**：高推理模型
- **独占写入范围**：
  - `src/main/java/com/baomidou/plugin/idea/mybatisx/highlight/validation/druid/DruidEngine.java`（仅追加 1 个 DTO 解析方法）
  - `src/main/java/com/baomidou/plugin/idea/mybatisx/highlight/validation/druid/impl/DruidEngineImpl.java`（委托调用新实现）
  - `src/main/java/com/baomidou/plugin/idea/mybatisx/highlight/validation/druid/impl/DruidSqlIrParserImpl.java`（新增）
  - `src/main/java/com/baomidou/plugin/idea/mybatisx/methodconvert/sql/**`
  - `src/test/java/com/baomidou/plugin/idea/mybatisx/methodconvert/sql/**`

---

## 1. 目标

实现 `XmlStatementParser`（XML → `MapperMethodIR`）与 `AnnotationSqlParser`（`@Select/@Update/@Delete/@Insert` → `MapperMethodIR`），精准划分**单表无损区、降级逃生区与不可转红线**。

---

## 2. 核心设计约束

> **严守类加载隔离**：`DruidEngine` 运行在 `DruidEngineClassLoader`（child-first）中，任何 `com.alibaba.druid.*` 类**绝对禁止**出现在 `highlight.validation.druid.impl` 之外。跨边界传递必须使用位于 `methodconvert/model` 或 `highlight/validation/druid` 的纯插件 DTO。

---

## 3. 交付清单与详细设计

### 3.1 `DruidEngine` 扩展：单表 SQL AST → 纯 DTO 结构化解析

1. 在 `DruidEngine` 新增方法（以及在 `smokeTest()` 中补一条单表 `SELECT` 冒烟调用）：
   ```java
   @NotNull ParsedSqlStatement parseSingleTableSql(@Nullable String sql, @Nullable SqlDialect dialect);
   ```
2. `DruidSqlIrParserImpl` 内部使用 Druid `SQLParserUtils` 解析：
   - **红线识别（立即返回 `SemanticRisk(BLOCKING)`）**：
     - `SQLJoinTableSource` → `UNSUPPORTED_JOIN`
     - `SQLUnionQuery` → `UNSUPPORTED_UNION`
     - `SQLWithSubqueryClause` → `UNSUPPORTED_CTE`
     - `SQLOver` 窗口函数 → `UNSUPPORTED_WINDOW_FUNCTION`
     - `WHERE` / `FROM` 中嵌套相关子查询 → `UNSUPPORTED_SUBQUERY`
     - `MySqlInsertStatement` 含 `duplicateKeyUpdate` → `UNSUPPORTED_UPSERT`
   - **单表提取（支持 `SELECT`、`UPDATE`、`DELETE`）**：
     - 表名 + 可选表别名（自动剥离列前缀别名，如 `t.order_no` → `order_no`）
     - 投影列表：`*`、具体列名、`DISTINCT`、`COUNT(*)`/`COUNT(1)`；含 `SUM/MAX/MIN` 或函数表达式标记为 `DEGRADED_RAW_SQL`
     - `WHERE` 表达式树递归转换：`SQLBinaryOpExpr`（`=`/`!=`/`>`/`>=`/`<`/`<=`/`LIKE`/`AND`/`OR`）、`SQLInListExpr`、`SQLBetweenExpr`、`IS NULL`/`IS NOT NULL`；`CONCAT('%', ?, '%')` 还原为 `LIKE`/`LIKE_LEFT`/`LIKE_RIGHT`
     - `UPDATE` 的 `SET col = expr` 列表
     - `ORDER BY`、`GROUP BY`、`HAVING`、`LIMIT`（`GROUP BY`/`HAVING` 标 `WARNING` 降级）

### 3.2 动态标签与占位符预处理（复用 `MybatisXmlScanner`）

1. **`MybatisDynamicSqlPreprocessor.java`**
   - 扫描 XML 语句体或 `@Select("<script>...</script>")` 内部文本：
     - 展开 `<include refid="..."/>`（通过回调读取同 Mapper `<sql id="...">`）
     - 解码 XML 实体（`&lt;` `&gt;` `&amp;` `&quot;`）与 `<![CDATA[...]]>`
     - 将 `<if test="..."> ... </if>` 中的 `test` OGNL 表达式解析为 `DynamicGuard`（识别 `x != null`、`x != null and x != ''`、`list != null and list.size() > 0` / `!list.isEmpty()`），并用合成标记占位（如 `/*__MYBATISX_GUARD_0__*/`）包裹内部 SQL 片段，保证整体仍是合法 SQL 可交由 Druid 解析！
     - 将 `<foreach collection="ids" item="item" open="(" separator="," close=")">#{item}</foreach>` 折叠为单占位符 `(__MYBATISX_FOREACH_0__)`，使 Druid 解析为 `SQLInListExpr`，还原后映射为 `PredicateOp.IN` + `DynamicGuard.NOT_EMPTY_COLLECTION`
     - 将 `#{paramName, jdbcType=...}` 替换为可逆占位符 `__MYBATISX_PARAM_0__`（`${...}` 直接标记 `WARNING` 降级）
     - 处理 `<where>` / `<set>` / `<trim>` 的前导 `AND`/`OR`/尾部 `,` 自动裁剪
   - 无法安全线性展开的 `<choose>/<when>/<otherwise>` 或跨子句动态拼接：标记 `DEGRADED_RAW_SQL` 或保留 `rawSqlBody` 供 `XML ↔ ANNOTATION` 直通。

### 3.3 两个 Parser 实现

1. **`XmlStatementParser.java`**（实现 `MethodRepresentationParser`，`mode = XML`）
   - 读取 XML 标签名（`select`/`update`/`delete`/`insert`）、`resultMap` / `resultType` / `useGeneratedKeys` / `keyProperty`
   - 若引用了非空 `<resultMap>`（含 `<association>`/`<collection>`），记录 `RESULT_MAP_DEPENDENCY` 风险
   - 校验 SQL 主表名与 `EntityMetaIR.tableName` 一致（忽略大小写与反引号），不一致标 `UNSUPPORTED_TABLE_MISMATCH`
   - 将 SQL 列名通过 `EntityMetaIR` 映射回 Java 属性名；若包含未映射的逻辑删除条件（如 `deleted = 0`），自动识别为逻辑删除字面量而非普通业务条件（防止转 Lambda 后重复生成 `eq(DO::getDeleted, 0)`！）
   - 推断 `StatementKind`（如 `COUNT(*)` → `SELECT_COUNT`，`LIMIT 1` + 返回单个 DO → `SELECT_FIRST_ONE`，`boolean` + `COUNT` → `SELECT_EXISTS`）
2. **`AnnotationSqlParser.java`**（实现 `MethodRepresentationParser`，`mode = ANNOTATION`）
   - 解析 Java PSI 上的 `@Select`、`@Update`、`@Delete`、`@Insert`（支持单字符串、Text Block `"""`、字符串 `+` 拼接、字符串数组 `{"...", "..."}`）
   - 剥离 `<script>...</script>` 包裹层后复用 `MybatisDynamicSqlPreprocessor` 与 `DruidEngine.parseSingleTableSql` 产出 `MapperMethodIR`

---

## 4. 验收标准与测试命令

- **单测矩阵（纯 JUnit4 + 少量 PSI 测试）**：
  1. 单表静态 `SELECT` / `UPDATE` / `DELETE` / `COUNT` / `LIMIT 1` → 准确产出 `MapperMethodIR`
  2. 动态 XML：`<where>` + 多 `<if test="x != null and x != ''">` + `<foreach>` `IN` + `LIKE CONCAT('%', #{k}, '%')` → 正确还原 `DynamicGuard` 与 `PredicateOp`
  3. 逻辑删除去重：XML 中的 `AND deleted = 0` 识别后不进入普通条件节点
  4. 红线拦截：`LEFT JOIN`、`UNION ALL`、CTE、窗口函数、相关子查询、虚表关联 `UPDATE` → 精准返回对应 `BLOCKING` 风险码
  5. `@Select` 四种字面量格式（单串、Text Block、`+` 拼接、`{"..."}` 数组）与 `<script>` 均解析通过
- **运行命令**：
  ```bash
  ./gradlew test --tests "com.baomidou.plugin.idea.mybatisx.methodconvert.sql.*"
  ```
