# Stage 2A：转换编排器、无损直通、语义护栏与双语言跨文件原子写回（Wave 2 并行）

- **前置依赖**：Stage 1A、Stage 1B、Stage 1C
- **可并行阶段**：Stage 2B
- **推荐模型**：高推理模型
- **独占写入范围**：
  - `src/main/java/com/baomidou/plugin/idea/mybatisx/methodconvert/engine/**`
  - `src/main/java/com/baomidou/plugin/idea/mybatisx/kotlin/methodconvert/engine/**`
  - `src/test/java/com/baomidou/plugin/idea/mybatisx/methodconvert/engine/**`

---

## 1. 目标

实现 `ConversionOrchestratorImpl` 与 `KotlinMethodConvertBridgeImpl`，把 Java/Kotlin/XML 解析器、`XML ↔ 注解` 全保真直通快路径、语义安全护栏、四形态生成器以及**跨 Java/Kotlin + XML 原子 PSI 写回引擎**串成可只读预览、可一次 `Ctrl+Z` 撤销的完整后端服务。

---

## 2. 交付清单与详细设计

### 2.1 `DirectSqlBridgeConverter.java`（`XML ↔ ANNOTATION` 全属性无损直通快路径）

- **核心价值**：当 SQL 包含多表 `JOIN`、CTE、窗口函数、复杂 `<choose>`、自定义 VO 返回或 `<insert>` 时，虽然不能转 Lambda，但 **Java/Kotlin 的 `XML ↔ @Select/@Update/@Delete/@Insert` 仍支持 100% 无损互转**！
- **实现规则**：
  - **`XML → ANNOTATION`（支持 Java 与 Kotlin）**：
    1. 提取 XML 标签体，**自动内联展开同 Mapper `<include refid="..."/>`**（若存在外部命名空间或缺失的 `<sql>`，保留原样并附加 `UNRESOLVED_INCLUDE_REF` 风险供确认弹窗提醒）。
    2. 映射附属属性与子标签：
       - `resultMap="BaseResultMap"` → `@ResultMap("BaseResultMap")`（保留 XML 中的 `<resultMap>` 定义不删除！）
       - `useGeneratedKeys`、`keyProperty`、`keyColumn`、`flushCache`、`useCache`、`timeout`、`fetchSize`、`statementType`、`resultSetType`、`resultOrdered` → `@Options(...)`
       - `<selectKey ...>` → `@SelectKey(...)`
    3. 含动态标签自动包 `<script>...</script>` 并保持 XML 转义；纯静态 SQL 还原 `&lt;`/`&gt;`/`&amp;` 为原生符号提高可读性。
    4. 按目标语言（Java Text Block/拼接 或 Kotlin raw string）与项目 `AnnotationSqlStyle` 调用 `AnnotationSqlFormatter` 美化。
  - **`ANNOTATION → XML`（支持 Java 与 Kotlin）**：
    1. 提取 `@Select/@Update/@Delete/@Insert` 文本内容并剥离外层 `<script>`。
    2. 对称还原 `@ResultMap` → `resultMap="..."`、`@Options` → 对应 XML 属性、`@SelectKey` → `<selectKey>` 子标签；遇到 `@Results` 复杂映射记录 `RESULTS_ANNOTATION_COMPLEX` 风险。
    3. 修复纯 SQL 中的未转义 `<` / `<=` / `&` 为 XML 实体（或保留已有 CDATA），生成目标 XML 标签并调用 `MybatisSqlFormatter` 美化。

### 2.2 `SemanticGuardrailAnalyzer.java`（语义安全护栏引擎）

在 Parser 输出 IR 后、Generator 生成前执行统一风险审计：
1. **逻辑删除审计（含软删除改写）**：
   - `Lambda/LambdaX → XML/ANNOTATION` 且实体启用逻辑删除：
     - `SELECT` / `UPDATE`：按 `MethodConvertSettings.logicDeletePolicy` 标记 `LOGIC_DELETE_MISSING`（`AUTO_APPEND` 时自动补齐并通知，`WARN_ONLY` 时提醒）。
     - `DELETE`（`delete(wrapper)`）：当 `rewriteDeleteToSoftUpdate == true` 时标记 `LOGIC_DELETE_SOFT_REWRITE`（明确提示将生成逻辑软删除 `UPDATE SET deleted = 1` 而非物理 `DELETE`，并在确认框中允许用户核对或切换物理删除）。
2. **早退守卫审计（Early Return）**：
   - `Lambda/LambdaX → XML/ANNOTATION` 且 `ir.earlyReturns` 非空 → 标记 `EARLY_RETURN_SEMANTIC_CHANGE`，支持 `ConversionOptions` 的三种策略（Java & Kotlin 均适用）：
     - `KEEP_DEFAULT_WRAPPER`（推荐默认）：保留外层 `default`（或 Kotlin 接口默认）方法与早退守卫，自动生成下沉内部查询方法（如 `selectSkuCodeListByOrderNoInternal(...)`）挂载 XML / `@Select` 并由外层委托调用。
     - `INLINE_DROP_GUARD`：确认后移除早退守卫直接下沉为纯 SQL 方法（在方法上方补 `// NOTE:` 注释提醒调用方判空）。
     - `ABORT`：中止转换。
3. **其余风险汇总**：`AUTO_FILL_LOST`、`TYPE_HANDLER_LOST`、`EMPTY_IN_COLLECTION`、`DEGRADED_RAW_SQL`、`RESULT_MAP_DEPENDENCY`、`UNRESOLVED_INCLUDE_REF`、`RESULTS_ANNOTATION_COMPLEX`，按严重级别分类，清晰区分“需弹确认框的风险”与“仅 Balloon 告知的提示”。

### 2.3 `ConversionOrchestratorImpl.java`（实现 `ConversionOrchestrator` SPI）

- `detectCurrentMode(ctx)`：精确判断光标所在 Java 方法、Kotlin 函数或 XML 语句当前属于 4 种形态中的哪一种（Kotlin 侧经由 `KotlinMethodConvertBridge` 路由）。
- `assessAllTargets(ctx)`：返回其余 3 个目标的 `TargetOptionAssessment`（✅/⚠️/🚫 + 明确理由；如 `<insert>` 或 `JOIN` 时，XML↔注解为 ✅，Lambda/LambdaX 为 🚫）。
- `buildPreviewPlan(ctx, target, options)`：**纯只读计算**（不触发写锁，安全用于 IntelliJ 原生 `IntentionPreviewInfo` 与风险确认框 Diff）。
- `applyConversion(ctx, plan)`：委托 `AtomicCrossFileWriter` 完成跨文件落地。

### 2.4 `AtomicCrossFileWriter.java` & `KotlinAtomicMethodWriter.java`（跨文件原子 PSI 写回）

- **单事务原子撤销**：通过 `WriteCommandAction.writeCommandAction(project, sourceFile, xmlFile)` 包裹全部修改，保证 **`Ctrl+Z` 一次完整撤销跨 Java/Kotlin + XML 的全部改动**。
- **Java 文件变更**：
  - `default` ↔ 抽象方法：保留原始 Javadoc 与非语句注解（如 `@Deprecated`、`@InterceptorIgnore`）；同步增删 `@Select/@Update/@Delete/@Insert`、`@Options`、`@SelectKey`、`@ResultMap`。
  - 精确维护 `@Param`：转 XML / 注解时多参数或命名引用自动补齐缺失 `@Param("...")`；转回 `default Lambda` 时清理不再需要的冗余 `@Param`。
  - `KEEP_DEFAULT_WRAPPER` 场景下，原地更新外层 `default` 方法体调用下沉方法，并在其紧邻下方插入下沉抽象/注解方法。
  - 通过 `JavaCodeStyleManager.shortenClassReferences` + `optimizeImports` 自动补全并清理废弃 `import`。
- **Kotlin 文件变更（`kotlin/methodconvert/engine/KotlinAtomicMethodWriter.java`）**：
  - 使用 `KtPsiFactory` 替换 `KtNamedFunction`（支持表达式体 `=` 与块体 `{}` 互转），保留 KDoc 与非语句注解，同步增删 MyBatis 注解与 `@Param`。
  - 复用 `KotlinPsiUtils.addImports(...)` 精确补齐 import 并清理本次转换后不再引用的废弃 MyBatis/Wrapper import。
- **XML 文件变更与缺失自动创建**：
  - `Java/Kotlin → XML`：通过 `JavaService` / `KotlinService` / `MapperUtils` 查找对应 Mapper XML；**若 XML 尚不存在**，自动复用 MyBatisX 现有创建机制（`GenerateMapperIntention` 同源模板与目录选择逻辑）创建 XML 文件后再在同事务中写入格式化语句。
  - 在合理位置（同类型语句之后或 `</mapper>` 之前）插入格式化标签并保持缩进对齐。
  - `XML → Java/Kotlin`：按设置**删除原 XML 标签**（默认）或**转为 XML 注释**（`COMMENT_OUT`），清理多余空行；若 XML 内已无语句标签，保留 `<mapper>` 根壳不删除文件。

### 2.5 `KotlinMethodConvertBridgeImpl.java`（位于 `kotlin/methodconvert/engine/`）

- 实现 Stage 0 冻结的 `KotlinMethodConvertBridge` 接口，在内部桥接 Stage 1A 的 `KotlinAnnotationStatementExtractor`、Stage 1B 的 `KotlinLambdaPsiParser` 与本阶段的 `KotlinAtomicMethodWriter`（由 Stage 3 在 `withKotlin.xml` 中注册）。

---

## 3. 验收标准与测试命令

- **平台集成单测（`BasePlatformTestCase`）**：
  1. 含 `LEFT JOIN` / `<insert useGeneratedKeys="true">` + `<selectKey>` + `<include refid>` + `resultMap` 的复杂 XML ↔ Java/Kotlin 注解直通互转 100% 保留 SQL 与附属元数据，且评估转 Lambda 返回对应 `BLOCKING`
  2. Early Return 的 `KEEP_DEFAULT_WRAPPER` 策略（Java 与 Kotlin 双测）：生成外层默认守卫 + 内部 XML/注解方法，PSI 结构合法
  3. `@TableLogic` 下的 `delete(wrapper)` → XML/注解：准确改写为 `<update>` / `@Update` 软删除并附 `LOGIC_DELETE_SOFT_REWRITE` 风险
  4. Java/Kotlin → XML 当目标 XML 不存在时，自动创建 XML 文件并写入语句；XML → Java/Kotlin 删除旧标签后保留空 `<mapper>` 壳
  5. 跨文件写回后校验 import 自动增删、Javadoc/KDoc 保留、`@Param` 维护；调用 `UndoManager` 执行一次 Undo，Java/Kotlin 与 XML 文件 100% 恢复原状
- **运行命令**：
  ```bash
  ./gradlew test --tests "com.baomidou.plugin.idea.mybatisx.methodconvert.engine.*"
  ```
