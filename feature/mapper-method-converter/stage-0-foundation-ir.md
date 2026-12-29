# Stage 0：核心契约、IR 模型、Kotlin 隔离桥与上下文探测（Wave 0 基座）

- **前置依赖**：无（最先执行，执行完即冻结公共契约，解锁后续 4 路并行开发）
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

建立整套四形态双语言（Java + Kotlin）转换的**冻结契约**（不可变 IR 模型 + 扩展 SPI + Kotlin 隔离桥接口）以及**项目上下文自动探测服务**，让 Wave 1/2 的 4 个并行分支可以完全解耦开发与单测。

---

## 2. 交付清单与详细设计

### 2.1 `model/` 不可变中间表示（纯 Java，严禁依赖 PSI、Kotlin PSI 或 Druid）

1. **`ConversionMode.java`**（枚举）
   - `XML`、`ANNOTATION`、`LAMBDA`、`LAMBDA_X`
2. **`SourceLanguage.java`**（枚举）
   - `JAVA`、`KOTLIN`（标识当前 Mapper 接口所在源码语言，供解析/生成/原子写回分流，不引入 `org.jetbrains.kotlin.*` 依赖）
3. **`StatementKind.java`**（枚举）
   - `SELECT_LIST`、`SELECT_ONE`、`SELECT_FIRST_ONE`、`SELECT_COUNT`、`SELECT_EXISTS`、`SELECT_PAGE`、`UPDATE`、`DELETE`、`INSERT`
4. **`MapperMethodIR.java`**（核心 IR 根对象，Builder 模式 + 不可变集合）
   - `ConversionMode sourceMode`
   - `SourceLanguage sourceLanguage`
   - `StatementKind statementKind`
   - `MethodSignatureIR signature`：
     - 方法名、返回值类型 FQN、返回类型语义分类 `ReturnKind`（`ENTITY`、`ENTITY_LIST`、`ENTITY_OPTIONAL`、`SINGLE_COLUMN`、`SINGLE_COLUMN_LIST`、`COUNT`、`EXISTS`、`MP_IPAGE`、`PAGE_RESULT`、`AFFECTED_ROWS`、`VOID`、`UNSUPPORTED_CUSTOM_TYPE`）、泛型参数 FQN、分页参数引用 `PaginationParamIR`（标识 `IPage<DO>` 参数或 `BaseMapperX` `PageParam` 请求参数）
     - 参数列表 `ParamIR(name, paramAnnotation, typeFqn, nullable, collection, stringType, arrayType, pojoParam, nestedPropertyTypes)`
   - `EntityMetaIR entityMeta`：
     - 实体 FQN、表名、主键属性与列名、持久化列有序列表 `allPersistentColumns`
     - 双向映射表 `Map<propertyName, ColumnMetaIR>` 与 `Map<columnNameLower, String propertyName>`
     - 逻辑删除元数据 `LogicDeleteMeta`（适配仓库已有 `LogicDeleteConfig`，包含 `detected`、`column`、`notDeletedLiteral`、`deletedLiteral`、`source`）
     - `autoResultMap` 标记、含 `@TableField(fill = ...)` 字段集合、含 `typeHandler` 字段集合
   - `ProjectionIR projection`：
     - `ProjectionMode`（`ALL_ENTITY_COLUMNS`、`EXPLICIT_COLUMNS`、`SINGLE_COLUMN`、`COUNT`、`EXISTS`、`RAW_EXPRESSIONS`）
     - 指定实体属性/列名列表、单列解包 `singleColumnProperty`、`distinct`、目标 XML 是否已存在 `Base_Column_List` 标记
   - `ConditionNode whereClause`（密封/多态条件树）：
     - `LogicalGroup(AND | OR, List<ConditionNode> children, DynamicGuard guard)`
     - `PredicateNode(propertyName, columnName, PredicateOp, ParamExpr paramExpr, DynamicGuard guard, boolean negated)`
       - `PredicateOp`：`EQ, NE, GT, GE, LT, LE, LIKE, NOT_LIKE, LIKE_LEFT, LIKE_RIGHT, IN, NOT_IN, BETWEEN, IS_NULL, IS_NOT_NULL, RAW_APPLY`
       - `ParamExpr`（密封多态）：
         - `FlatParam(paramName)`
         - `NestedPathParam(rootParamName, List<String> propertyPath, boolean singlePojoImplicitRoot)`（支持 `reqVO.getOrderNo()` / `reqVO.orderNo` ↔ `#{reqVO.orderNo}` 或单对象 `#{orderNo}`）
         - `ArrayRangeParam(ParamExpr arrayExpr)`（支持 LambdaX 2 参数组 `betweenIfPresent(col, reqVO.getCreateTime())` ↔ `BETWEEN #{reqVO.createTime[0]} AND #{reqVO.createTime[1]}`）
         - `BetweenPairParam(ParamExpr startExpr, ParamExpr endExpr, boolean partialIfPresent)`（支持标准 3 参 `between`/`betweenIfPresent`）
         - `LiteralExpr(sqlLiteral, javaLiteral, kotlinLiteral)` / `EnumConstantExpr(enumFqn, constantName, getterName, sqlLiteral)`
     - `ChooseBranchNode(List<WhenBranch(DynamicGuard, List<ConditionNode>)> branches, List<ConditionNode> otherwiseNodes)`（支持简单 `<choose>/<when>/<otherwise>` ↔ Java/Kotlin `if / else if / else` 双向互转）
     - `RawSqlNode(String sqlFragment, List<ParamExpr> paramRefs, DynamicGuard guard, String reason)`（可控降级逃生舱节点）
   - `List<SetAssignmentIR> updateAssignments`（用于 `UPDATE ... SET`，支持字段赋值、表达式与 `DynamicGuard`）
   - `List<OrderByIR> orderByList`（属性/列名 + `ASC/DESC` + 可选 `DynamicGuard`）
   - `List<String> groupByColumns`、`String havingClause`、`Integer limit`、`String lastClause`
   - `List<EarlyReturnGuardIR> earlyReturns`（例如 Java `if (StrUtil.isBlank(orderNo)) return Collections.emptyList();` / Kotlin `if (orderNo.isNullOrBlank()) return emptyList()`，记录受保护表达式、判空类型及早退返回语义 `EMPTY_LIST` / `NULL` / `ZERO` / `FALSE` / `EMPTY_PAGE`）
   - `PostProcessIdiomIR postProcess`（`NONE`、`STREAM_MAP_SINGLE_COLUMN`、`STREAM_DISTINCT_MAP`、`FIND_FIRST_OR_ELSE_NULL`、`UNSUPPORTED_POST_PROCESS`）
   - `StatementMetadataIR statementMetadata`（`XML ↔ 注解` 无损直通附属元数据）：
     - `resultMap`、`resultType`、`parameterType`
     - `OptionsMetaIR(useGeneratedKeys, keyProperty, keyColumn, flushCache, useCache, timeout, fetchSize, statementType, resultSetType, resultOrdered)`
     - `SelectKeyMetaIR(statement, keyProperty, keyColumn, before, resultType, statementType)`
     - `List<String> inlinedIncludeRefIds`、`List<String> unresolvedIncludeRefIds`
   - `List<SemanticRisk> risks`
   - `String rawSqlBody`（用于 `XML ↔ ANNOTATION` 无损直通保底）
5. **`DynamicGuard.java`**
   - `ALWAYS`、`NOT_NULL(ParamExpr)`、`NOT_BLANK(ParamExpr)`、`NOT_EMPTY_COLLECTION(ParamExpr)`、`NOT_EMPTY_ARRAY(ParamExpr)`、`ARRAY_LENGTH_TWO(ParamExpr)`、`CUSTOM_EXPR(String javaExpr, String kotlinExpr, String ognlExpr)`、`AND(List<DynamicGuard>)`
6. **`SemanticRisk.java`** & **`ConversionCapability.java`**
   - `RiskLevel`：`INFO`、`WARNING`、`BLOCKING`
   - `RiskCode`：
     - 阻断级（仅针对无法表达的特定目标如 Lambda）：`UNSUPPORTED_JOIN`、`UNSUPPORTED_UNION`、`UNSUPPORTED_CTE`、`UNSUPPORTED_WINDOW_FUNCTION`、`UNSUPPORTED_SUBQUERY`、`UNSUPPORTED_UPSERT`、`UNSUPPORTED_TABLE_MISMATCH`、`UNSUPPORTED_INSERT_TO_LAMBDA`、`UNSUPPORTED_RETURN_TYPE`、`UNSUPPORTED_POST_PROCESS`、`LAMBDA_X_NOT_FOUND`
     - 提醒/决策级：`LOGIC_DELETE_MISSING`、`LOGIC_DELETE_SOFT_REWRITE`、`EARLY_RETURN_SEMANTIC_CHANGE`、`AUTO_FILL_LOST`、`TYPE_HANDLER_LOST`、`EMPTY_IN_COLLECTION`、`DEGRADED_RAW_SQL`、`RESULT_MAP_DEPENDENCY`、`UNRESOLVED_INCLUDE_REF`、`RESULTS_ANNOTATION_COMPLEX`
   - `ConversionStatus`：`SUPPORTED`（✅）、`DEGRADED`（⚠️）、`UNSUPPORTED`（🚫）
   - `TargetOptionAssessment(ConversionMode target, ConversionStatus status, List<SemanticRisk> risks, String summaryKey)`
7. **`ConversionOptions.java`** & **`ConversionPlan.java`**
   - `ConversionOptions`：
     - `LogicDeletePolicy`（`AUTO_APPEND` / `WARN_ONLY` / `IGNORE`）
     - `boolean rewriteDeleteToSoftUpdate`（实体含逻辑删除时将 `delete(wrapper) → SQL` 改写为逻辑 `UPDATE`）
     - `EarlyReturnStrategy`（`KEEP_DEFAULT_WRAPPER` / `INLINE_DROP_GUARD` / `ABORT`）+ `String delegatedMethodSuffix`（默认 `Internal`）
     - `FullEntitySelectStyle`（`EXPLICIT_PREFER_BASE_COLUMN_LIST` / `SELECT_STAR`）
     - `boolean preferLambdaXShorthand`
     - `KotlinLambdaStyle`（`KT_WRAPPER` / `LAMBDA_WRAPPER`）
     - `OldXmlPolicy`（`DELETE` / `COMMENT_OUT`）
   - `ConversionPlan`：
     - `SourceLanguage targetLanguage`、目标接口方法代码片段（含主方法与可能的下沉内部方法）、目标 XML 代码片段、需新增的 `import` FQN 集合、需补齐/清理的 `@Param` 映射、需删除或注释的 XML 节点标识、`boolean needCreateXmlFile`、风险列表、Preview 用的前后文本快照。

### 2.2 `spi/` 冻结接口

1. **`MapperTargetContext.java`**（纯句柄封装：包含 `Project`、`SourceLanguage`、Java `PsiMethod` / Kotlin `PsiElement` / XML `XmlTag` 引用，核心包不暴露 `Kt*` 类型）
2. **`MethodRepresentationParser.java`**
   - `ConversionMode supportedMode()`
   - `boolean canParse(MapperTargetContext ctx)`
   - `ParseOutcome parse(MapperTargetContext ctx)`
3. **`MethodRepresentationGenerator.java`**
   - `ConversionMode targetMode()`
   - `TargetOptionAssessment assess(MapperMethodIR ir, ProjectEnvContext env, ConversionOptions options)`
   - `GeneratedCode generate(MapperMethodIR ir, ProjectEnvContext env, ConversionOptions options)`
4. **`ConversionOrchestrator.java`**（供 Stage 2B UI 提前依赖）
   - `ConversionMode detectCurrentMode(MapperTargetContext ctx)`
   - `List<TargetOptionAssessment> assessAllTargets(MapperTargetContext ctx)`
   - `ConversionPlan buildPreviewPlan(MapperTargetContext ctx, ConversionMode target, ConversionOptions options)`
   - `void applyConversion(MapperTargetContext ctx, ConversionPlan plan)`
5. **`KotlinMethodConvertBridge.java`**（可选项目服务 SPI，仅在 `withKotlin.xml` 中绑定实现；无 Kotlin 插件时返回 `null`）
   - `boolean isKotlinMapperFile(PsiFile file)`
   - `@Nullable MapperTargetContext resolveKotlinTargetAtCaret(PsiFile file, Editor editor)`
   - `@Nullable ConversionMode detectKotlinMethodMode(PsiElement ktFunction)`
   - `@Nullable ExtractedAnnotationData extractKotlinAnnotationStatement(PsiElement ktFunction)`（供 Stage 1A 复用）
   - `@NotNull ParseOutcome parseKotlinLambdaMethod(MapperTargetContext ctx, EntityMetaIR entityMeta, ProjectEnvContext env)`（供 Stage 1B 复用）
   - `void applyKotlinMethodPlan(MapperTargetContext ctx, ConversionPlan plan)`（供 Stage 2A 原子写回复用）

### 2.3 `context/` 项目环境与元数据探测（复用现有 MybatisX 服务）

1. **`EntityMetadataExtractor.java`**
   - **直接复用** `sqlconvert/method/EntityMetadataResolver` 获取实体类、表名、持久化列集合（含父类）及属性-列映射。
   - **直接复用** `sqlconvert/method/LogicDeleteResolver` 获取 `LogicDeleteConfig`（自动覆盖 `@TableLogic` 与 `application*.yml/properties` 全局逻辑删除配置）。
   - **增量补齐**：扫描 `@TableField(fill = ..., typeHandler = ...)` 与 `@TableName(autoResultMap = true)` 填充 `EntityMetaIR` 的风险探测字段。
2. **`ProjectEnvDetector.java`** → 产出 `ProjectEnvContext`（纯 DTO）
   - **JDK 与语言特性**：`supportsTextBlocks`（JDK ≥ 15）、`supportsStreamToList`（JDK ≥ 16）。
   - **格式化与方言配置**：复用 `SqlFormatterProjectResolver` 读取项目 `AnnotationSqlStyle` 与 `SqlDialect`。
   - **判空工具类探测**：
     - Java 侧优先级：Hutool（`cn.hutool.core.util.StrUtil` / `CollUtil`） > Spring（`org.springframework.util.StringUtils` / `CollectionUtils`） > Apache Commons（`org.apache.commons.lang3.StringUtils` / `CollectionUtils`） > 原生 Java。
     - Kotlin 侧优先使用标准库惯用法（`!x.isNullOrBlank()` / `!list.isNullOrEmpty()`）。
   - **Kotlin Wrapper 能力探测（`ktWrapperAvailable`）**：检测 classpath 是否存在 `com.baomidou.mybatisplus.extension.kotlin.KtQueryWrapper` 与 `KtUpdateWrapper`。
   - **LambdaX 能力内省（`LambdaXCapability`）**：
     - 沿当前 Mapper 父接口链递归探测是否继承 `BaseMapperX`（或设置中自定义类名），内省其实际拥有的快捷方法签名（`selectList(SFunction, Object)`、`selectOne(SFunction, Object)`、`selectFirstOne(...)`、`selectCount(SFunction, Object)`、`selectPage(PageParam, Wrapper)`）。
     - 探测 `LambdaQueryWrapperX` / `LambdaUpdateWrapperX`（优先同包/芋道包/用户配置 FQN），内省可用 `*IfPresent` 方法集合（含 2 参数组版 `betweenIfPresent(SFunction, Object[])` 与 3 参版 `betweenIfPresent(SFunction, Object, Object)`）。
3. **`MethodConvertSettings.java`**（`PersistentStateComponent` 纯状态 DTO，UI 在 Stage 2B 挂载）
   - `logicDeletePolicy`（默认 `AUTO_APPEND`，可选 `WARN_ONLY` / `IGNORE`）
   - `rewriteDeleteToSoftUpdate`（默认 `true`）
   - `fullEntitySelectStyle`（默认 `EXPLICIT_PREFER_BASE_COLUMN_LIST`，可选 `SELECT_STAR`）
   - `lambdaXPreference`（默认 `PREFER_SHORTHAND`，可选 `ALWAYS_WRAPPER`）
   - `customBaseMapperXFqns`、`customLambdaQueryWrapperXFqns`、`customLambdaUpdateWrapperXFqns`
   - `kotlinLambdaStyle`（默认 `KT_WRAPPER`，可选 `LAMBDA_WRAPPER`）
   - `oldXmlPolicy`（默认 `DELETE`，可选 `COMMENT_OUT`）
   - `navigateToXmlAfterConvert`（默认 `false`）

---

## 3. 验收标准与测试命令

- **单测覆盖**：
  - `MapperMethodIRTest`：IR 构建、不可变性、`ParamExpr`/`ChooseBranchNode`/`StatementMetadataIR` 结构完整性测试
  - `EntityMetadataExtractorTest`：验证复用 `EntityMetadataResolver` + `LogicDeleteResolver` 后，对 `@TableName(autoResultMap)`、`@TableField(value/exist/fill/typeHandler)`、`@TableId`、`@TableLogic` 及 `application.yml` 全局逻辑删除的准确解析
  - `ProjectEnvDetectorTest`：验证不同工具类依赖、JDK 级别、有/无 `BaseMapperX` + `LambdaQueryWrapperX`（含数组 `betweenIfPresent` 与 `selectPage`）+ `KtQueryWrapper` 时的内省结果
- **运行命令**：
  ```bash
  ./gradlew test --tests "com.baomidou.plugin.idea.mybatisx.methodconvert.model.*" --tests "com.baomidou.plugin.idea.mybatisx.methodconvert.context.*"
  ```
- **冻结确认**：完成并提交后，后续阶段不得破坏性修改 `model/` 与 `spi/` 的公开方法签名。
