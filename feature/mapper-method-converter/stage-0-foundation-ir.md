# Stage 0：核心契约、IR 模型与上下文探测（Wave 0 基座）

- **前置依赖**：无（最先执行，执行完即冻结公共契约，解锁后续并行开发）
- **推荐模型**：高推理模型
- **独占写入范围**：
  - `src/main/java/com/baomidou/plugin/idea/mybatisx/methodconvert/model/**`
  - `src/main/java/com/baomidou/plugin/idea/mybatisx/methodconvert/spi/**`
  - `src/main/java/com/baomidou/plugin/idea/mybatisx/methodconvert/context/**`
  - `src/main/java/com/baomidou/plugin/idea/mybatisx/methodconvert/setting/MethodConvertSettings.java`
  - `src/test/java/com/baomidou/plugin/idea/mybatisx/methodconvert/context/**`
  - `src/test/java/com/baomidou/plugin/idea/mybatisx/methodconvert/model/**`

---

## 1. 目标

建立整套四形态转换的**冻结契约**（不可变 IR 模型 + 扩展 SPI）以及**项目上下文自动探测服务**，让 Wave 1/2 的 4 个并行分支可以完全解耦开发与单测。

---

## 2. 交付清单与详细设计

### 2.1 `model/` 不可变中间表示（纯 Java，不依赖 PSI 或 Druid）

1. **`ConversionMode.java`**（枚举）
   - `XML`、`ANNOTATION`、`LAMBDA`、`LAMBDA_X`
2. **`StatementKind.java`**（枚举）
   - `SELECT_LIST`、`SELECT_ONE`、`SELECT_FIRST_ONE`、`SELECT_COUNT`、`SELECT_EXISTS`、`UPDATE`、`DELETE`、`INSERT`
3. **`MapperMethodIR.java`**（核心 IR 根对象，Builder 模式 + 不可变集合）
   - `ConversionMode sourceMode`
   - `StatementKind statementKind`
   - `MethodSignatureIR signature`（方法名、返回值类型 FQN、泛型参数、参数列表 `ParamIR(name, paramAnnotation, typeFqn, collection, stringType, arrayType)`）
   - `EntityMetaIR entityMeta`（实体 FQN、表名、主键字段、列映射表 `Map<propertyName, ColumnMetaIR>`、逻辑删除列 `LogicDeleteMeta`、`autoResultMap` 标记、含 `typeHandler`/`fill` 字段集合）
   - `ProjectionIR projection`（全列 / 指定实体属性列 / 单列解包 `singleColumnProperty` / `distinct` / 聚合函数）
   - `ConditionNode whereClause`（密封/多态条件树）：
     - `LogicalGroup(AND | OR, List<ConditionNode> children)`
     - `PredicateNode(propertyOrColumn, PredicateOp, paramExpr, DynamicGuard, boolean negated)`
       - `PredicateOp`: `EQ, NE, GT, GE, LT, LE, LIKE, NOT_LIKE, LIKE_LEFT, LIKE_RIGHT, IN, NOT_IN, BETWEEN, IS_NULL, IS_NOT_NULL, RAW_APPLY`
     - `RawSqlNode(String sqlFragment, List<String> paramRefs, String reason)`（降级逃生舱节点）
   - `List<SetAssignmentIR> updateAssignments`（用于 `UPDATE ... SET`）
   - `List<OrderByIR> orderByList`（属性/列名 + `ASC/DESC`）
   - `List<String> groupByColumns`、`String havingClause`、`Integer limit`、`String lastClause`
   - `List<EarlyReturnGuardIR> earlyReturns`（例如 `if (isBlank(orderNo)) return emptyList()`）
   - `PostProcessIdiomIR postProcess`（`NONE`、`STREAM_MAP_SINGLE_COLUMN`、`STREAM_DISTINCT_MAP`、`FIND_FIRST_OR_ELSE_NULL`、`UNSUPPORTED_JAVA_LOGIC`）
   - `List<SemanticRisk> risks`（见下）
   - `String rawSqlBody`（用于 `XML ↔ ANNOTATION` 无损直通保底）
4. **`DynamicGuard.java`**
   - `ALWAYS`（必选）、`NOT_NULL`、`NOT_BLANK`（String）、`NOT_EMPTY_COLLECTION`、`NOT_EMPTY_ARRAY`、`CUSTOM_EXPR(String javaExpr, String ognlExpr)`
5. **`SemanticRisk.java`** & **`ConversionCapability.java`**
   - `RiskLevel`: `INFO`、`WARNING`、`BLOCKING`
   - `RiskCode`: `LOGIC_DELETE_MISSING`、`EARLY_RETURN_SEMANTIC_CHANGE`、`AUTO_FILL_LOST`、`TYPE_HANDLER_LOST`、`EMPTY_IN_COLLECTION`、`DEGRADED_RAW_SQL`、`UNSUPPORTED_JOIN`、`UNSUPPORTED_SUBQUERY`、`UNSUPPORTED_CTE`、`UNSUPPORTED_JAVA_POST_PROCESS`、`RESULT_MAP_DEPENDENCY`、`LAMBDA_X_NOT_FOUND`
   - `ConversionStatus`: `SUPPORTED`（✅）、`DEGRADED`（⚠️）、`UNSUPPORTED`（🚫）
   - `TargetOptionAssessment(ConversionMode target, ConversionStatus status, List<SemanticRisk> risks, String summaryKey)`
6. **`ConversionOptions.java`** & **`ConversionPlan.java`**
   - `ConversionOptions`：本次转换选项（是否自动补齐逻辑删除、早退处理策略 `ABORT / KEEP_DEFAULT_WRAPPER / INLINE_DROP_GUARD`、是否使用 `BaseMapperX` 极简快捷方法、删除或注释旧 XML）
   - `ConversionPlan`：预览与执行共用的输出（目标 Java 代码片段、目标 XML 代码片段、需新增的 import 集合、需补齐的 `@Param` 映射、需删除的 XML 节点标识、风险列表）

### 2.2 `spi/` 冻结接口

1. **`MethodRepresentationParser.java`**
   - `ConversionMode supportedMode()`
   - `boolean canParse(MapperTargetContext ctx)`
   - `ParseOutcome parse(MapperTargetContext ctx)`（返回 `MapperMethodIR` 或不可解析的 `SemanticRisk` 列表）
2. **`MethodRepresentationGenerator.java`**
   - `ConversionMode targetMode()`
   - `TargetOptionAssessment assess(MapperMethodIR ir, ProjectEnvContext env, ConversionOptions options)`
   - `GeneratedCode generate(MapperMethodIR ir, ProjectEnvContext env, ConversionOptions options)`
3. **`ConversionOrchestrator.java`**（供 Stage 2B UI 提前依赖）
   - `ConversionMode detectCurrentMode(MapperTargetContext ctx)`
   - `List<TargetOptionAssessment> assessAllTargets(MapperTargetContext ctx)`
   - `ConversionPlan buildPreviewPlan(MapperTargetContext ctx, ConversionMode target, ConversionOptions options)`
   - `void applyConversion(MapperTargetContext ctx, ConversionPlan plan)`

### 2.3 `context/` 项目环境与元数据探测（复用现有 MybatisX 服务）

1. **`EntityMetadataExtractor.java`**
   - 复用 `EntityMappingResolverFactory` + `MybatisPlus3MappingResolver` 获取实体类、表名与字段映射。
   - **增量补齐**：解析 `@TableLogic`（值与删除值）、`@TableField(fill = ..., typeHandler = ..., exist = false)`、`@TableName(autoResultMap = true)`。
2. **`ProjectEnvDetector.java`** → 产出 `ProjectEnvContext`（纯 DTO）
   - **JDK 级别**：检测 `LanguageLevel`（`supportsTextBlocks` >= JDK 15，`supportsStreamToList` >= JDK 16）。
   - **判空工具类探测**：按项目 classpath 优先级探测字符串/集合工具类：
     - Hutool (`cn.hutool.core.util.StrUtil` / `CollUtil`)
     - Spring (`org.springframework.util.StringUtils` / `CollectionUtils`)
     - Apache Commons (`org.apache.commons.lang3.StringUtils` / `CollectionUtils`)
     - 兜底原生 Java (`s != null && !s.isBlank()` / `c != null && !c.isEmpty()`)
   - **LambdaX 能力内省（`LambdaXCapability`）**：
     - 沿当前 Mapper 父接口链递归探测是否继承 `BaseMapperX`（或设置中自定义类名），通过 PSI 内省其实际拥有的快捷方法签名（如 `selectList(SFunction, Object)`、`selectOne(SFunction, Object)`、`selectFirstOne(...)`、`selectCount(SFunction, Object)`）。
     - 探测 `LambdaQueryWrapperX`（优先同包/芋道包/用户配置 FQN），内省其可用 `*IfPresent` 方法集合（`eqIfPresent`、`neIfPresent`、`gtIfPresent`、`geIfPresent`、`ltIfPresent`、`leIfPresent`、`likeIfPresent`、`inIfPresent`、`betweenIfPresent`）。
3. **`MethodConvertSettings.java`**（`PersistentStateComponent` 纯状态 DTO，UI 在 Stage 2B 挂载）
   - 配置项：逻辑删除策略（`AUTO_APPEND` / `WARN_ONLY` / `IGNORE`）、LambdaX 快捷写法偏好（`PREFER_SHORTHAND` / `ALWAYS_WRAPPER`）、自定义 `BaseMapperX` / `LambdaQueryWrapperX` FQN 列表、转换后旧 XML 处理（`DELETE` / `COMMENT_OUT`）、转换后自动跳转到 XML 开关。

---

## 3. 验收标准与测试命令

- **单测覆盖**：
  - `MapperMethodIR` 构建与不可变性测试
  - `EntityMetadataExtractorTest`：验证 `@TableName`、`@TableField(value/exist/fill/typeHandler)`、`@TableId`、`@TableLogic` 准确解析
  - `ProjectEnvDetectorTest`：验证不同工具类依赖、不同 JDK 级别、有/无 `BaseMapperX` + `LambdaQueryWrapperX` 时的内省结果
- **运行命令**：
  ```bash
  ./gradlew test --tests "com.baomidou.plugin.idea.mybatisx.methodconvert.model.*" --tests "com.baomidou.plugin.idea.mybatisx.methodconvert.context.*"
  ```
- **冻结确认**：完成并提交后，后续阶段不得破坏性修改 `model/` 与 `spi/` 的公开方法签名。
