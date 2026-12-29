# Mapper 方法四形态自由转换执行计划

> 目标：在 MyBatisX 中为 **Java 与 Kotlin Mapper** 同步支持 `XML`、`@Select/@Update/@Delete/@Insert 注解`、`标准 MP default Lambda`、`default LambdaX` 四种实现形态的**安全、高保真、双向自由互转**。

---

## 1. 已对齐的产品与技术决策基线

本执行计划已通过需求梳理定型，所有阶段必须严格遵循以下 12 项基线决策：

1. **四形态互转**：`XML` ↔ 注解（`@Select/@Update/@Delete/@Insert`） ↔ 标准 MyBatis-Plus `default Lambda` ↔ `default LambdaX`（`BaseMapperX` / `LambdaQueryWrapperX` / `LambdaUpdateWrapperX`，按项目 classpath 自动探测并支持设置页自定义类名）。
2. **CRUD 全量范围**：`XML ↔ 注解` 全量支持 `select` / `update` / `delete` / `insert`；`Lambda / LambdaX` 支持 `select` / `update` / `delete`，对 `insert` 自动灰置 Lambda 目标并说明原因（`UNSUPPORTED_INSERT_TO_LAMBDA`）。
3. **Java + Kotlin 同步支持**：
   - Java 与 Kotlin Mapper 同步支持完整四形态互转（遵循仓库 `withKotlin.xml` 可选插件隔离架构，核心包严禁直接 import `org.jetbrains.kotlin.*`）。
   - Kotlin 侧解析同时兼容 `KtQueryWrapper`/`KtUpdateWrapper`（属性引用 `DO::prop`）与 `LambdaQueryWrapper`/`LambdaQueryWrapperX`（`DO::getProp` / `SFunction { it.prop }`）；生成时标准 Lambda 默认产出 `KtQueryWrapper`（可在设置页切回 `LambdaQueryWrapper`），LambdaX 按探测到的 `WrapperX` 生成，注解默认生成 Kotlin raw string `"""...""".trimIndent()`。
4. **XML ↔ 注解最大无损保真**：
   - `XML → 注解`：自动内联展开 `<include refid="..."/>`（无法解析的外部片段显式告警）、`resultMap` → `@ResultMap("...")`（保留 XML 中的 `<resultMap>` 定义）、`useGeneratedKeys`/`keyProperty`/`keyColumn`/`flushCache`/`useCache`/`timeout`/`fetchSize`/`statementType` → `@Options(...)`、`<selectKey>` → `@SelectKey(...)`。
   - `注解 → XML`：对称还原上述全部注解属性与子标签。
5. **XML 生命周期管理**：
   - `XML → Java/Kotlin`：默认删除旧 XML 语句标签（设置页可切换为“注释保留”），若整份 XML 仅剩空 `<mapper>` 壳则保留文件不删除。
   - `Java/Kotlin → XML`：若目标 Mapper XML 尚不存在，自动复用 MyBatisX 现有创建流程（`GenerateMapperIntention` 逻辑）生成 XML 文件并插入语句。
6. **复杂 SQL → Lambda 分级护栏**：
   - **硬红线（`🚫 UNSUPPORTED`）**：`JOIN`、`UNION`、CTE（`WITH`）、窗口函数（`OVER`）、相关子查询、Upsert、表名与实体不匹配、返回自定义 VO/DTO/Map — 严格禁止转 Lambda，但 **`XML ↔ 注解` 直通快路径保持 100% 无损可用**。
   - **可控降级（`⚠️ DEGRADED`）**：`GROUP BY`、`HAVING`、简单 SQL 函数表达式允许通过 `.groupBy()` / `.having()` / `.apply()` / `.last()` 逃生舱生成，并在确认框中明示风险。
   - **分支翻译**：简单 `<choose>/<when>/<otherwise>` 优先翻译为 Java/Kotlin `if / else if / else` 分支（双向可逆）。
7. **`@TableLogic` 智能语义对齐**（复用仓库现有 `LogicDeleteResolver`，同时覆盖实体/父类 `@TableLogic` 与全局 `application*.yml/properties`）：
   - `Lambda → SQL` 查询/更新自动补齐 `deleted = 0`（或 `IS NULL`）；`SQL → Lambda` 自动去重已有的逻辑删除条件避免重复生成。
   - 当实体启用逻辑删除时，`delete(wrapper) → SQL` 默认改写为逻辑软删除 `UPDATE table SET deleted = 1 WHERE ... AND deleted = 0`（并给用户明示提示，防止误变物理 `DELETE`）；支持在设置页切换为“仅提醒”或“忽略”。
8. **早退守卫与后置流处理**：
   - 前置早退守卫（如 `if (StrUtil.isBlank(x)) return Collections.emptyList();` / Kotlin `if (x.isNullOrBlank()) return emptyList()`）转 SQL 时弹窗决策：默认推荐**保留外层默认方法守卫 + 生成下沉内部 XML/注解方法**，同时提供“移除守卫直接下沉并加注释提醒”选项。
   - 单列 `.stream().map(DO::getX).toList()` / `.distinct()` / `.findFirst().orElse(null)`（及 Kotlin `.map { it.x }` / `.distinct()` / `.firstOrNull()`）自动折叠进 SQL（`SELECT [DISTINCT] col` / `LIMIT 1`）；复杂 `.filter()` / `Collectors.toMap()` / `.associateBy()` / 业务副作用逻辑严格 `🚫` 拦截。
9. **全实体 `SELECT` 列风格**：默认符合阿里规约（设置页可切换为 `SELECT *`）：转 XML 时若目标 XML 存在 `Base_Column_List` 则优先复用 `<include refid="Base_Column_List"/>`，否则展开实体显式列名；转 `@Select` 注解时展开实体显式列名。
10. **分页与嵌套参数表达式**：
    - 支持标准 MyBatis-Plus `IPage<DO>`（互转 `selectPage(page, wrapper)`）与 `BaseMapperX` `PageResult<DO>`（互转 `selectPage(reqVO, wrapper)`）。
    - 支持扁平参数与 POJO/ReqVO 嵌套属性路径（如 `reqVO.getOrderNo()` / `reqVO.orderNo` ↔ `#{reqVO.orderNo}` 或单对象 `#{orderNo}`），并支持 LambdaX 单数组参数 `betweenIfPresent(col, arr)` ↔ `BETWEEN #{arr[0]} AND #{arr[1]}`。
11. **IDE 入口与轻量预览节奏**：
    - Java / Kotlin / XML 统一提供单行 `Alt+Enter` 意图入口（`转换 Mapper 方法实现形式...`）+ 编辑器右键 Refactor/MyBatisX 菜单同入口（单方法粒度）。
    - `Alt+Enter` 悬停展示默认目标原生 Diff 预览；按回车弹出轻量目标选择 Popup（上下切换 + `1/2/3` 快捷键，`✅`/`⚠️`/`🚫` 状态与原因）；无风险目标静默落地（单事务 `Ctrl+Z` 跨文件撤销 + Balloon 轻量反馈），仅存在需决策风险时才弹确认框与 Diff 预览。

---

## 2. 总体架构与并行拓扑（DAG）

采用 **统一不可变 `MapperMethodIR` + 4 形态解析/生成 + `XML ↔ 注解` 无损直通快路径 + Java/Kotlin 双语言隔离桥接** 架构：

```mermaid
flowchart TD
    S0["Wave 0: Stage 0<br/>IR 契约 / SPI / Kotlin 隔离桥 / 上下文与 LambdaX 探测"]
    S1A["Wave 1A: Stage 1A<br/>XML & Java/Kotlin 注解 SQL 解析 + Druid 隔离桥接"]
    S1B["Wave 1B: Stage 1B<br/>Java & Kotlin Lambda/LambdaX PSI 解析器"]
    S1C["Wave 1C: Stage 1C<br/>Java/Kotlin/XML 四形态代码生成器"]
    S2A["Wave 2A: Stage 2A<br/>编排器 / 无损直通 / 语义护栏 / 跨文件原子写回"]
    S2B["Wave 2B: Stage 2B<br/>Alt+Enter + 右键入口 / Popup / 预览 / 设置页 / i18n"]
    S3["Wave 3: Stage 3<br/>plugin.xml & withKotlin.xml 接线 / 双语言 12 方向矩阵测试 / 验收"]

    S0 --> S1A
    S0 --> S1B
    S0 --> S1C
    S1A --> S2A
    S1B --> S2A
    S1C --> S2A
    S0 --> S2B
    S2A --> S3
    S2B --> S3
```

> **并行度说明**：
> - `Stage 0` 完成后，**`Stage 1A`、`Stage 1B`、`Stage 1C`、`Stage 2B` 最多可 4 路并行**（`2B` 仅依赖 `Stage 0` 冻结的 `ConversionOrchestrator` 接口与 DTO，先用 mock/stub 即可独立开发与单测）。
> - `Stage 1A/1B/1C` 全部完成后执行 `Stage 2A`；最后由 `Stage 3` 统一接线 `plugin.xml` / `withKotlin.xml` 与全链路端到端回归。

---

## 3. 阶段索引、模型选型与状态看板

| 波次 | 阶段文档 | 核心职责 | 前置依赖 | 推荐模型档位 | 状态 |
| :--- | :--- | :--- | :--- | :--- | :--- |
| Wave 0 | [stage-0-foundation-ir.md](./stage-0-foundation-ir.md) | 冻结 IR/SPI/Kotlin 桥接契约、实体/逻辑删除/工具类/LambdaX 探测 | 无 | **高推理模型**（架构契约定型） | `[ ] 待开始` |
| Wave 1 | [stage-1a-sql-druid-bridge.md](./stage-1a-sql-druid-bridge.md) | `DruidEngine` 隔离解析 + `MybatisXmlScanner` 动态标签/附属属性转 IR（含 Kotlin 注解） | Stage 0 | **高推理模型**（AST + 类加载隔离） | `[ ] 待开始` |
| Wave 1 | [stage-1b-lambda-psi-parser.md](./stage-1b-lambda-psi-parser.md) | Java & Kotlin PSI 解析 Lambda/LambdaX/KtQueryWrapper、早退、ReqVO、分页与流惯用法 | Stage 0 | **高推理模型**（双语言 PSI 语义分析） | `[ ] 待开始` |
| Wave 1 | [stage-1c-generators.md](./stage-1c-generators.md) | IR → XML / 注解（Java+Kotlin）/ Lambda（Java+KtQueryWrapper）/ LambdaX 四套生成器 | Stage 0 | **中速/高性价比模型**（纯 IR 渲染，规则清晰） | `[ ] 待开始` |
| Wave 2 | [stage-2a-orchestrator-guardrails.md](./stage-2a-orchestrator-guardrails.md) | 编排器、XML↔注解全属性直通、语义护栏（含软删改写）、Java/Kotlin+XML 原子写回 | 1A, 1B, 1C | **高推理模型**（跨文件 PSI + 事务安全） | `[ ] 待开始` |
| Wave 2 | [stage-2b-ide-ux-settings.md](./stage-2b-ide-ux-settings.md) | Alt+Enter（Java/Kotlin/XML）+ 右键菜单、Popup、原生 Preview、风险弹窗、设置页与双语 | Stage 0 | **中速/高性价比模型**（UI/IDE 模板） | `[ ] 待开始` |
| Wave 3 | [stage-3-integration-e2e.md](./stage-3-integration-e2e.md) | `plugin.xml` / `withKotlin.xml` 接线、Java+Kotlin 12 方向矩阵与回环测试、打包验收 | 2A, 2B | **中/高模型**（联调修缺陷） | `[ ] 待开始` |

---

## 4. 文件归属矩阵（并行零冲突红线）

- 核心功能包：`com.baomidou.plugin.idea.mybatisx.methodconvert`
- Kotlin 隔离包（仅在 `withKotlin.xml` 加载）：`com.baomidou.plugin.idea.mybatisx.kotlin.methodconvert`

| 阶段 | 独占写入目录 / 文件 | 禁止修改的共享文件 |
| :--- | :--- | :--- |
| Stage 0 | `methodconvert/model/**`, `methodconvert/spi/**`, `methodconvert/context/**`, `methodconvert/setting/MethodConvertSettings.java` | `plugin.xml`, `withKotlin.xml`, `MybatisXBundle*.properties` |
| Stage 1A | `methodconvert/sql/**`, `kotlin/methodconvert/sql/**`, `highlight/validation/druid/DruidEngine.java`（仅追加 1 个 DTO 方法）, `highlight/validation/druid/impl/DruidEngineImpl.java`, `highlight/validation/druid/impl/DruidSqlIrParserImpl.java` | `methodconvert/model/**`, `plugin.xml`, `withKotlin.xml` |
| Stage 1B | `methodconvert/lambda/parser/**`, `kotlin/methodconvert/parser/**` | `methodconvert/model/**`, `plugin.xml`, `withKotlin.xml` |
| Stage 1C | `methodconvert/generator/**`（纯文本生成，不依赖 Kotlin PSI） | `methodconvert/model/**`, `plugin.xml`, `withKotlin.xml` |
| Stage 2A | `methodconvert/engine/**`, `kotlin/methodconvert/engine/**` | `plugin.xml`, `withKotlin.xml`, `methodconvert/ide/**` |
| Stage 2B | `methodconvert/ide/**`, `kotlin/methodconvert/ide/**`, `methodconvert/setting/MethodConvertConfigurable.java`, `methodconvert/setting/MethodConvertSettingsPanel.java`, `feature/mapper-method-converter/stage-2b-registration-snippet.md` | `methodconvert/engine/**`（仅依赖 SPI 接口） |
| Stage 3 | `src/main/resources/META-INF/plugin.xml`, `src/main/resources/META-INF/withKotlin.xml`, `src/main/resources/messages/MybatisXBundle*.properties`, `src/test/java/.../methodconvert/e2e/**`, `CHANGE_LOG.md`, `feature/mapper-method-converter/README.md` | —（统一收口集成） |

---

## 5. 项目全局硬约束（所有阶段必须遵守）

1. **Druid 类加载隔离**：严禁在 `highlight.validation.druid.impl` 之外 import 任何 `com.alibaba.druid.*` 类型（参见 `DruidEngine.java` 注释）。
2. **Kotlin 可选插件隔离**：严禁在 `com.baomidou.plugin.idea.mybatisx.kotlin.**` 之外 import 任何 `org.jetbrains.kotlin.*` 类型；核心代码通过 `KotlinMethodConvertBridge` 服务接口调用 Kotlin 实现，缺失 Kotlin 插件时自动优雅降级为仅 Java/XML 可用。
3. **优先复用仓库已有基础设施（避免重复造轮子）**：
   - 实体/表/列映射：`sqlconvert/method/EntityMetadataResolver`、`EntityMappingResolverFactory`
   - 逻辑删除解析：`sqlconvert/method/LogicDeleteResolver`、`LogicDeleteConfig`（已完整支持 `@TableLogic` 与 `application*.yml/properties` 全局配置）
   - Java/Kotlin Wrapper 参考与共享规则：`sqlconvert/method/JavaWrapperPsiParser`、`WrapperSqlIr`、`MapperMethodSqlExtractor`、`kotlin/util/KotlinPsiUtils`
   - XML 动态标签扫描：`format/mybatis/MybatisXmlScanner`
   - SQL 与注解格式化：`format/mybatis/MybatisSqlFormatter`、`format/mybatis/AnnotationSqlFormatter`（原生支持 Java 与 Kotlin，遵循 `AnnotationSqlStyle`）、`format/SqlFormatterProjectResolver`
   - 缺失 XML 自动创建：`intention/GenerateMapperIntention.invokeForClass`
4. **测试规范**：
   - 优先编写纯 JUnit4 单测（秒级运行）；涉及 IntelliJ Java/Kotlin/XML PSI 的测试使用 `BasePlatformTestCase`（如遇沙盒路径限制，参照 `SqlFormatCompletionTest` 放行 `VfsRootAccess`）。
   - 单阶段验证命令：`./gradlew test --tests "com.baomidou.plugin.idea.mybatisx.methodconvert.*"`
5. **本地提交规范**：每个阶段通过单测后，按仓库 `AGENTS.md` 执行精确路径的简体中文 `git commit`（不 `git push`）。

---

## 6. 下次新开会话一键派发模板

```text
请严格按照 `feature/mapper-method-converter/stage-<编号>.md` 执行本阶段实现：
1. 先阅读该阶段文档与 `feature/mapper-method-converter/README.md` 中的已对齐决策基线与文件归属矩阵；
2. 仅修改本阶段允许写入的目录与测试文件，不得擅自改动冻结契约；
3. 严守 Druid 类加载隔离与 Kotlin 可选插件隔离红线，优先复用仓库现有 sqlconvert/method 与 format 基础设施；
4. 完成后运行文档指定的 Gradle 单测并确保全部通过；
5. 更新 `feature/mapper-method-converter/README.md` 中对应阶段状态为 `[x] 已完成`。
```
