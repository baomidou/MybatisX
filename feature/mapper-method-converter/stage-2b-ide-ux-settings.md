# Stage 2B：IDE 交互入口、实时预览、设置页与双语国际化（Wave 2 并行）

- **前置依赖**：Stage 0（仅依赖冻结的 `ConversionOrchestrator` SPI 与 `MethodConvertSettings`，**可与 Stage 1A/1B/1C/2A 完全并行开发**）
- **可并行阶段**：Stage 1A、Stage 1B、Stage 1C、Stage 2A
- **推荐模型**：中速 / 高性价比模型
- **独占写入范围**：
  - `src/main/java/com/baomidou/plugin/idea/mybatisx/methodconvert/ide/**`
  - `src/main/java/com/baomidou/plugin/idea/mybatisx/methodconvert/setting/MethodConvertConfigurable.java`
  - `src/main/java/com/baomidou/plugin/idea/mybatisx/methodconvert/setting/MethodConvertSettingsPanel.java`
  - `src/test/java/com/baomidou/plugin/idea/mybatisx/methodconvert/ide/**`
  - `feature/mapper-method-converter/stage-2b-registration-snippet.md`（输出待 Stage 3 合并的 `plugin.xml` 与 `MybatisXBundle*.properties` 增量片段，避免与并行阶段冲突）

---

## 1. 目标

打造高信任感、零学习成本的 IntelliJ IDEA 交互体验：单一克制的 `Alt+Enter` 入口、状态清晰的目标选择器、原生实时 Diff 预览、风险护栏确认弹窗与设置面板。

---

## 2. 交付清单与详细设计

### 2.1 统一双端 `Alt+Enter` 入口

1. **`ConvertMapperMethodIntention.java`**（实现 `IntentionAction` + `IntentionActionWithFixAllOption` 非必要，重点实现 `generatePreview`）
   - **Java 端触发位置**：Mapper 接口中的 `default` 方法、`@Select/@Update/@Delete/@Insert` 注解方法、或已绑定 XML 语句的抽象方法（光标在方法签名、注解或方法体内均可触发）。
   - **XML 端触发位置**：Mapper XML 中的 `<select>` / `<update>` / `<delete>` / `<insert>` 标签内（光标在标签名、属性或语句体内均可触发）。
   - **菜单克制**：在 `Alt+Enter` 列表只占 **1 行**：`转换 Mapper 方法实现形式...`（`Convert Mapper Method Implementation...`）。
   - 支持 **`generatePreview(...)`**：调用 `ConversionOrchestrator.buildPreviewPlan(...)` 返回 `IntentionPreviewInfo.CustomDiff`（单文件 Diff 或跨文件 XML 预览），用户悬停即可看到最终代码。

### 2.2 目标选择器 Popup 与风险护栏交互

1. **`TargetModeChooserPopup.java`**
   - 展示其余 3 个目标选项，每行包含：**状态图标 + 目标名称 + 简短说明**：
     - ✅ `转为 XML (<select>)` — 无损转换
     - ✅ `转为 @Select 注解` — 无损转换（Text Block）
     - ⚠️ `转为 default Lambda` — 部分降级（含 `GROUP BY`）
     - 🚫 `转为 default LambdaX` — 不可用：含多表 `JOIN` / 未检测到 `LambdaQueryWrapperX`
   - **不可用项灰置显示原因**（选中不执行，悬停/右侧展示完整原因），消除黑盒感。
   - 支持键盘上下选择实时联动预览，或快捷键 `1/2/3` 一步直达。
2. **`ConversionRiskConfirmDialog.java`**
   - 仅当所选目标存在**需要用户决策的风险**时弹出（无风险直接静默执行，不打扰！）：
     - 存在 Early Return 早退守卫时，提供单选：
       - `保留外层 default 早退守卫，仅下沉查询方法（推荐）`
       - `直接转为纯 SQL（移除早退守卫并添加注释提醒）`
     - 存在 `AUTO_FILL_LOST` / `TYPE_HANDLER_LOST` / `DEGRADED_RAW_SQL` 时，简明列出差异摘要与“继续转换”按钮。
3. **`ConversionFeedbackNotifier.java`**
   - 转换成功后发送轻量 Balloon 通知（使用现有 `MybatisX Notification` 分组）：
     - Java → XML 时附带 `跳转到 XML 语句` 可点击链接（若设置未开启自动跳转）
     - 自动补齐了逻辑删除条件时提示 `已自动补齐逻辑删除条件 deleted = 0`，附带 `配置策略` 链接直达设置页。

### 2.3 设置面板与双语资源草案

1. **`MethodConvertSettingsPanel.java`** & **`MethodConvertConfigurable.java`**
   - 挂载在 `MybatisX` 设置树下（风格与 `SqlFormatterSettingsPanel` / `SqlHighlightingSettingsPanel` 一致），提供以下分组：
     - **逻辑删除处理**：自动补齐（推荐） / 仅提醒 / 忽略
     - **LambdaX 适配**：优先极简快捷方法（如 `selectList(col, val)`） vs 始终展开 Wrapper；自定义 `BaseMapperX` / `LambdaQueryWrapperX` 全限定类名（逗号分隔）
     - **转换后行为**：旧 XML 语句处理（删除 / 注释保留）；Java → XML 后自动跳转开关
2. **`stage-2b-registration-snippet.md`**
   - 列出本阶段新增的 `plugin.xml` `<intentionAction>`、`<applicationConfigurable>`、`<applicationService>` 片段，以及 `MybatisXBundle.properties` / `MybatisXBundle_zh_CN.properties` 全部中英文 Key，供 Stage 3 无冲突一键合并。

---

## 3. 验收标准与测试命令

- **单测（使用 Stub `ConversionOrchestrator`，不依赖 Stage 2A 实现）**：
  1. `ConvertMapperMethodIntentionTest`：验证在 Java `default` 方法、注解方法、XML `<select>` 标签上 `isAvailable == true`，在普通非 Mapper 类上 `isAvailable == false`
  2. `TargetModeChooserModelTest`：验证自动排除当前形态、按 ✅/⚠️/🚫 正确渲染与拦截不可用项
  3. `MethodConvertSettingsPanelTest`：`isModified` / `apply` / `reset` 双向绑定一致
- **运行命令**：
  ```bash
  ./gradlew test --tests "com.baomidou.plugin.idea.mybatisx.methodconvert.ide.*"
  ```
