# Stage 2A：转换编排器、语义护栏与跨文件原子写回（Wave 2 并行）

- **前置依赖**：Stage 1A、Stage 1B、Stage 1C
- **可并行阶段**：Stage 2B
- **推荐模型**：高推理模型
- **独占写入范围**：
  - `src/main/java/com/baomidou/plugin/idea/mybatisx/methodconvert/engine/**`
  - `src/test/java/com/baomidou/plugin/idea/mybatisx/methodconvert/engine/**`

---

## 1. 目标

实现 `ConversionOrchestratorImpl`，把 Parser、语义护栏、XML↔注解无损直通快路径、Generator 和跨文件原子 PSI 写回引擎串成可预览、可安全撤销的完整后端服务。

---

## 2. 交付清单与详细设计

### 2.1 `DirectSqlBridgeConverter.java`（`XML ↔ ANNOTATION` 无损直通快路径）

- **核心价值**：当 SQL 包含多表 `JOIN`、CTE、窗口函数、复杂 `<choose>` 时，虽然不能降维转 Lambda，但 **`XML ↔ @Select/@Update/@Delete/@Insert` 仍应支持 100% 无损互转**！
- 实现规则：
  - `XML → ANNOTATION`：直接提取 XML 标签体 → 检查是否引用 `<resultMap>`（若引用则自动保留 `@ResultMap("...")` 或提示风险）→ 若含动态标签自动包 `<script>` → 按 JDK 版本生成 Text Block / 拼接串 → 调用 `AnnotationSqlFormatter` 美化
  - `ANNOTATION → XML`：提取注解字符串/Text Block/数组 → 剥离外层 `<script>` → 修复纯 SQL 中的未转义 `<` / `<=` / `&` → 生成目标 XML 标签并调用 `MybatisSqlFormatter` 美化

### 2.2 `SemanticGuardrailAnalyzer.java`（语义安全护栏引擎）

在 Parser 输出 IR 后、Generator 生成前执行统一风险审计：
1. **逻辑删除审计**：`Lambda/LambdaX → XML/ANNOTATION` 且实体存在 `@TableLogic` → 根据 `MethodConvertSettings` 标记自动补齐通知或警告。
2. **早退守卫审计（Early Return）**：`Lambda/LambdaX → XML/ANNOTATION` 且 `ir.earlyReturns` 非空 → 标记 `EARLY_RETURN_SEMANTIC_CHANGE`，支持 `ConversionOptions` 的三种策略：
   - `KEEP_DEFAULT_WRAPPER`（推荐）：保留原 `default` 方法与早退守卫，自动生成一个下沉查询方法（如 `selectSkuCodeListByOrderNoInternal(...)` 或自定义后缀）挂载 XML / `@Select` 并由原方法调用！
   - `INLINE_DROP_GUARD`：显式确认后移除早退守卫直接下沉为纯 SQL 方法（在上方补 `// NOTE` 注释提示调用方判空）。
   - `ABORT`：中止转换。
3. **自动填充 / TypeHandler / 空 IN 集合审计**：汇总生成可读的 `SemanticRisk` 列表供 Preview 与弹窗展示。

### 2.3 `ConversionOrchestratorImpl.java`（实现 `ConversionOrchestrator` SPI）

- `detectCurrentMode(ctx)`：精确判断光标所在方法/XML 语句当前属于 4 种形态中的哪一种
- `assessAllTargets(ctx)`：返回其余 3 个目标的 `TargetOptionAssessment`（✅/⚠️/🚫 + 明确理由）
- `buildPreviewPlan(ctx, target, options)`：**纯只读计算**（不触发写锁，安全用于 IntelliJ 原生 `IntentionPreviewInfo`）
- `applyConversion(ctx, plan)`：调用原子写回器完成代码落地

### 2.4 `AtomicCrossFileWriter.java`（跨 Java + XML 原子 PSI 写回引擎）

- **单事务原子撤销**：通过 `WriteCommandAction.writeCommandAction(project, javaFile, xmlFile)` 包裹全部修改，保证 **`Ctrl+Z` 一次完整撤销跨文件改动**。
- **Java 文件变更**：
  - `default` ↔ 抽象方法：保留原始 Javadoc 注释与非语句注解（如 `@Deprecated`、`@InterceptorIgnore`）
  - 精确维护 `@Param`：转 XML / `@Select` 时，多参数或 XML 明确命名引用时自动补齐缺失的 `@Param("...")`；转回单参数 `default Lambda` 时可选清理冗余 `@Param`
  - 通过 `JavaCodeStyleManager.shortenClassReferences` + `optimizeImports` 自动补全并清理无用 `import`（绝不留废弃的 `LambdaQueryWrapper` 或 `@Select` import）
- **XML 文件变更**：
  - `Java → XML`：自动查找对应 Mapper XML（复用 `JavaService` / `MapperUtils`）；若 XML 不存在则提示或复用现有创建逻辑；在合理位置（同类型语句之后或 `</mapper>` 之前）插入格式化后的标签并保持缩进对齐
  - `XML → Java`：根据设置**删除原 XML 标签**或将其转为 XML 注释（`COMMENT_OUT`），清理多余空行

---

## 3. 验收标准与测试命令

- **平台集成单测（`BasePlatformTestCase`）**：
  1. 含 `LEFT JOIN` 的复杂 XML ↔ `@Select("<script>")` 直通互转 100% 保留 SQL 与动态标签，且评估转 Lambda 返回 `UNSUPPORTED_JOIN`
  2. Early Return 的 `KEEP_DEFAULT_WRAPPER` 策略：生成外层 `default` 守卫 + 内部 XML/注解方法，编译结构合法
  3. 跨文件写回后校验：Java import 自动增删、Javadoc 保留、`@Param` 补齐、XML 节点插入/删除
  4. 调用 `UndoManager` 执行一次 Undo，Java 与 XML 文件 100% 恢复原状
- **运行命令**：
  ```bash
  ./gradlew test --tests "com.baomidou.plugin.idea.mybatisx.methodconvert.engine.*"
  ```
