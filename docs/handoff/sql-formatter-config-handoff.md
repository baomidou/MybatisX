# SQL 格式化与 `.sqlformat` 配置交接文档

本文档沉淀 MyBatisX SQL 格式化设置页与 `.sqlformat` 配置文件之间的基础约束与同步规范，供后续维护与 AI 协作直接遵循。

## 1. 文件关联与支持范围

- **文件关联**：在 `src/main/resources/META-INF/yaml.xml` 中通过 `<fileType name="YAML" fileNames=".sqlformat"/>` 将 `.sqlformat` 关联为 YAML 文件类型；`gradle.properties` 中的 `platformBundledPlugins` 需保留 `org.jetbrains.plugins.yaml`。
- **支持的文件名**：`.sqlformat`、`.sqlformat.yml`、`.sqlformat.yaml`、`.sqlformat.json`（统一由 `ConfigLoader.DEFAULT_CONFIG_FILE_NAMES` 定义）。

## 2. 补全、Schema 与设置页 1:1 对齐原则（核心规范）

`.sqlformat` 的编辑器补全（`SqlFormatCompletionContributor`）、双语 JSON Schema（`sqlformat.schema.json` / `sqlformat.schema.zh_CN.json`）以及 `SqlFormatterConfig.toYaml()` 导出，**必须与设置页 `SqlFormatterSettingsPanel` 实际提供的配置项严格保持 1:1 一致**，不得暴露设置页不存在或已取消的配置项。

- **当前已对齐的配置全集**：
  - 根键：`dialect`、`customDialects`、`style`、`mybatis`
  - `customDialects.<name>`：`extends`、`extraKeywords`、`extraFunctions`、`identifierQuote`、`stringQuote`
  - `style`：`preset`、`indentSize`、`useTabs`、`maxLineLength`、`semicolon`、`case`、`newlines`、`alignment`
  - `style.case`：`keywords`、`functions`、`dataTypes`、`identifiers`
  - `style.newlines`：`majorClauses`、`selectColumns`、`insertColumns`、`commaPosition`、`joinBreak`、`joinOnNewLine`、`logicalOperator`、`subqueryNewline`、`windowOverWrap`、`functionCallWrap`、`functionCallMaxLength`
  - `style.alignment`：`keywords`、`aliases`、`operators`、`parenOpen`、`parenClose`
  - `mybatis`：`preservePlaceholders`、`formatDynamicTags`、`dynamicTagAlignment`、`branchTagBodyIndent`、`containerTagBodyIndent`、`formatAnnotationSql`、`annotationSqlStyle`
- **已明确排除（设置页无对应控件）**：
  - `style.preserveBlankLines`（设置页硬编码为 `false`）
  - `style.newlines.selectWidthMode`、`style.newlines.selectMaxLineLength`、`style.newlines.insertWidthMode`、`style.newlines.insertMaxLineLength`
  - `customDialects.<name>` 下的 `extendsDialect`、`extraDataTypes`、`supportsDollarQuotedStrings`、`supportsHashLineComment`
- **仅限 IDE 全局（不写入 `.sqlformat`）**：
  - `enableSqlFormatCheckBox`、`reformatStatementAtCaretOnlyCheckBox`、`configFileOrder`
- **运行时兼容**：`ConfigLoader` 仍保留对历史配置键及大小写的兼容解析，但补全、Schema 校验与 `toYaml()` 导出均以当前设置页为准。

## 3. 配置值大小写规范

- **字母类配置值全大写**：`dialect`、自定义方言 `extends` 以及所有枚举值（如 `STANDARD`、`COMPACT`、`ALIGNED`、`AUTO`、`ALWAYS`、`NEVER`、`UPPER`、`LOWER`、`PRESERVE`、`WITH_SQL`、`LEFTMOST` 等）在补全候选、JSON Schema 与 `SqlFormatterConfig.toYaml()` 导出中**统一使用全大写**。
- **布尔值保持小写**：YAML/JSON 布尔值保持标准小写 `true` / `false`。

## 4. 本地化提示与去重规范

- `SqlFormatCompletionContributor`（在 `yaml.xml` 与 `json-schema.xml` 以 `order="first"` 注册）通过 `MybatisXBundle.message(...)` 实时读取当前有效语言（跟随 IDE 或 MyBatisX 语言设置），在补全列表右侧（`typeText`）直接展示中文或英文含义，并过滤底层 `JsonSchemaCompletionContributor` 产生的无含义/小写重复条目。
- `SqlFormatJsonSchemaProviderFactory` 根据当前有效语言动态返回 `/schemas/sqlformat.schema.zh_CN.json` 或 `/schemas/sqlformat.schema.json`，保障 `Ctrl+Q` 悬浮文档与校验提示语言一致。

## 5. 后续变更同步清单

每当在 `SqlFormatterSettingsPanel` 中新增、修改或下线 SQL 格式化配置项时，必须同步检查并更新以下 5 处：
1. `src/main/java/com/baomidou/plugin/idea/mybatisx/format/config/SqlFormatCompletionContributor.java`
2. `src/main/resources/schemas/sqlformat.schema.json` 与 `src/main/resources/schemas/sqlformat.schema.zh_CN.json`
3. `src/main/resources/messages/MybatisXBundle.properties` 与 `src/main/resources/messages/MybatisXBundle_zh_CN.properties`（`sqlformat.completion.*`）
4. `src/main/java/com/baomidou/plugin/idea/mybatisx/format/config/SqlFormatterConfig.java`（`toYaml()`）
5. `src/test/java/com/baomidou/plugin/idea/mybatisx/format/SqlFormatCompletionTest.java`（守护断言；注意平台测试需在 `setUp()` 中通过 `VfsRootAccess.allowRootAccess` 放行插件 JAR 与沙盒插件目录）
