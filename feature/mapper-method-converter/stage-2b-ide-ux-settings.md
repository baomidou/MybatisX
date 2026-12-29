# Stage 2B：IDE 双端入口、轻量 Popup、原生预览、设置页与双语国际化（Wave 2 并行）

- **前置依赖**：Stage 0（仅依赖冻结的 `ConversionOrchestrator` SPI、`KotlinMethodConvertBridge` 与 `MethodConvertSettings`，**可与 Stage 1A/1B/1C/2A 完全并行开发**）
- **可并行阶段**：Stage 1A、Stage 1B、Stage 1C、Stage 2A
- **推荐模型**：中速 / 高性价比模型
- **独占写入范围**：
  - `src/main/java/com/baomidou/plugin/idea/mybatisx/methodconvert/ide/**`
  - `src/main/java/com/baomidou/plugin/idea/mybatisx/kotlin/methodconvert/ide/**`
  - `src/main/java/com/baomidou/plugin/idea/mybatisx/methodconvert/setting/MethodConvertConfigurable.java`
  - `src/main/java/com/baomidou/plugin/idea/mybatisx/methodconvert/setting/MethodConvertSettingsPanel.java`
  - `src/test/java/com/baomidou/plugin/idea/mybatisx/methodconvert/ide/**`
  - `feature/mapper-method-converter/stage-2b-registration-snippet.md`（输出待 Stage 3 合并的 `plugin.xml`、`withKotlin.xml` 与 `MybatisXBundle*.properties` 增量片段，避免与并行阶段冲突）

---

## 1. 目标

打造克制、低打扰、高信任感的 IntelliJ IDEA 交互体验：Java / Kotlin / XML 统一单行 `Alt+Enter` + 右键菜单复用、悬停原生 Diff 预览、轻量目标选择 Popup、按需弹出的风险确认弹窗（带 Diff）以及完整设置面板与双语资源。

---

## 2. 交付清单与详细设计

### 2.1 统一入口：单行 `Alt+Enter` + 编辑器右键菜单

1. **`ConvertMapperMethodIntention.java`**（Java + XML，实现 `IntentionAction` + `generatePreview`）
   - **Java 端触发位置**：Mapper 接口中的 `default` 方法、`@Select/@Update/@Delete/@Insert` 注解方法、或已绑定 XML 语句的抽象方法（光标在方法签名、注解或方法体内均可触发）。
   - **XML 端触发位置**：Mapper XML 中的 `<select>` / `<update>` / `<delete>` / `<insert>` 标签内（光标在标签名、属性或语句体内均可触发）。
   - **菜单克制**：在 `Alt+Enter` 列表仅占 **1 行**：`转换 Mapper 方法实现形式...`（`Convert Mapper Method Implementation...`）。
   - **原生 `generatePreview(...)`**：调用只读 `ConversionOrchestrator.buildPreviewPlan(...)` 渲染默认推荐目标的 `IntentionPreviewInfo.CustomDiff`（单文件 Diff 或跨文件 XML 预览），悬停即见结果。
2. **`ConvertKotlinMapperMethodIntention.java`**（位于 `kotlin/methodconvert/ide/`，在 `withKotlin.xml` 挂载，支持 Kotlin Mapper 接口默认方法、注解方法与 XML 绑定抽象方法，复用与 Java 端一致的文案、预览与触发流）。
3. **`ConvertMapperMethodAction.java`**（`AnAction`，挂入 `EditorPopupMenu` 与 `RefactoringMenu` / MyBatisX 菜单组）
   - 在 Java / Kotlin / XML 编辑器中复用与 `ConvertMapperMethodIntention` 完全一致的可用性判定与弹窗编排流程（仅在有效 Mapper 方法/XML 语句处可见可用），满足习惯右键重构的用户。

### 2.2 轻量目标选择器 Popup 与按需风险护栏交互

1. **`TargetModeChooserPopup.java`**
   - 展示其余 3 个目标选项，每行包含：**状态图标 + 目标名称 + 简短说明**：
     - ✅ `转为 XML (<select>)` — 无损转换
     - ✅ `转为 @Select 注解` — 无损转换（Text Block / Kotlin raw string）
     - ⚠️ `转为 default Lambda` — 部分降级（含 `GROUP BY`）
     - 🚫 `转为 default LambdaX` — 不可用：含多表 `JOIN` / `<insert>` 不支持 / 未检测到 `LambdaQueryWrapperX`
   - 不可用项灰置显示原因（选中不执行，右侧/Tooltip 展示完整原因），消除黑盒感。
   - 支持键盘上下选择，或快捷键 **`1` / `2` / `3`** 一步直达。
   - **无风险直落**：所选目标无“需用户决策的风险”时直接静默执行（单事务 `Ctrl+Z` 可撤销），零多余弹窗打扰！
2. **`ConversionRiskConfirmDialog.java`**
   - **仅当所选目标存在需用户决策的风险时弹出**，上方展示风险项与决策控件，下方附紧凑的 **Java/Kotlin & XML Diff 预览**：
     - 存在 Early Return 早退守卫时提供单选：
       - `保留外层默认方法早退守卫，仅下沉内部 SQL 方法（推荐）`（支持微调下沉方法名后缀）
       - `移除早退守卫直接转为纯 SQL（在方法上方添加 TODO 注释提醒）`
     - 存在 `LOGIC_DELETE_SOFT_REWRITE`（`delete(wrapper)` + `@TableLogic`）时明示将改写为逻辑软删除 `UPDATE SET deleted = 1`，允许确认或本次改为物理 `DELETE`。
     - 存在 `DEGRADED_RAW_SQL` / `AUTO_FILL_LOST` / `TYPE_HANDLER_LOST` / `UNRESOLVED_INCLUDE_REF` / `RESULTS_ANNOTATION_COMPLEX` 时简明列出差异摘要与“继续转换”按钮。
3. **`ConversionFeedbackNotifier.java`**
   - 转换成功后发送轻量 Balloon 通知（使用现有 `MybatisX Notification` 分组）：
     - `Java/Kotlin → XML` 时附带 `跳转到 XML 语句` 可点击链接（若设置未开启自动跳转）；若本次自动创建了缺失的 XML 文件则一并提示路径。
     - 自动补齐了逻辑删除条件或执行了软删除改写时提示具体改写内容，附带 `配置策略` 链接直达设置页。

### 2.3 设置面板与双语资源草案

1. **`MethodConvertSettingsPanel.java`** & **`MethodConvertConfigurable.java`**
   - 挂载在 `MybatisX` 设置树下（风格与 `SqlFormatterSettingsPanel` / `SqlHighlightingSettingsPanel` 一致），与 `MethodConvertSettings` 1:1 双向绑定：
     - **逻辑删除处理**：策略下拉（自动补齐推荐 / 仅提醒 / 忽略）+ 复选框“启用逻辑删除时将 `delete(wrapper) → SQL` 改写为逻辑软删除 `UPDATE`”
     - **SQL 列生成风格**：全实体查询默认风格（优先复用 `Base_Column_List` 否则展开显式列 [推荐] / 始终使用 `SELECT *`）
     - **Lambda 与 Kotlin 风格**：
       - LambdaX 写法偏好（优先极简快捷方法如 `selectList(col, val)` / 始终展开 Wrapper）
       - Kotlin 标准 Lambda 默认 Wrapper（`KtQueryWrapper` [推荐] / `LambdaQueryWrapper`）
       - 自定义 `BaseMapperX` / `LambdaQueryWrapperX` / `LambdaUpdateWrapperX` 全限定类名（逗号分隔）
     - **转换后行为**：旧 XML 语句处理（删除 [默认] / 注释保留）；`Java/Kotlin → XML` 后自动跳转开关
2. **`stage-2b-registration-snippet.md`**
   - 列出本阶段新增的：
     - `plugin.xml`：`<applicationService>`、`<projectService>`、`<intentionAction>`（JAVA + XML）、`<applicationConfigurable>`、`<action>`（`EditorPopupMenu` & `RefactoringMenu`）
     - `withKotlin.xml`：`<projectService>`（`KotlinMethodConvertBridge`）、`<intentionAction>`（`kotlin`）
     - `MybatisXBundle.properties` / `MybatisXBundle_zh_CN.properties` 全部中英文 Key，供 Stage 3 零冲突合并。

---

## 3. 验收标准与测试命令

- **单测（使用 Stub `ConversionOrchestrator`，不依赖 Stage 2A 实现）**：
  1. `ConvertMapperMethodIntentionTest`：验证在 Java `default` 方法、注解方法、XML `<select>`/`<insert>` 标签上 `isAvailable == true`，在普通非 Mapper 类上 `isAvailable == false`
  2. `ConvertMapperMethodActionTest`：验证编辑器右键菜单 `update()` 可见性与触发分发一致
  3. `TargetModeChooserModelTest`：验证自动排除当前形态、按 ✅/⚠️/🚫 渲染与拦截不可用项、数字快捷键 `1/2/3` 映射与“无风险静默执行 vs 有风险弹确认框”分流逻辑
  4. `MethodConvertSettingsPanelTest`：全部配置项 `isModified` / `apply` / `reset` 1:1 双向绑定一致
- **运行命令**：
  ```bash
  ./gradlew test --tests "com.baomidou.plugin.idea.mybatisx.methodconvert.ide.*"
  ```
