# Mapper 方法四形态自由转换执行计划

> 目标：在 MyBatisX 中支持 `default Lambda`、`default LambdaX`、`@Select/@Update/@Delete/@Insert 注解`、`XML` 四种 Mapper 实现形态的**安全、高体验、双向自由互转**。

---

## 1. 总体架构与并行拓扑（DAG）

采用 **4 Parser → 统一 `MapperMethodIR` → 4 Generator** + **XML ↔ 注解无损直通快路径** 架构，将 12 种两两转换收口为可并行研发的独立模块。

```mermaid
flowchart TD
    S0["Wave 0: Stage 0<br/>IR 契约 / SPI / 上下文与 LambdaX 探测"]
    S1A["Wave 1A: Stage 1A<br/>XML & SQL 解析 + Druid 隔离桥接"]
    S1B["Wave 1B: Stage 1B<br/>Lambda & LambdaX PSI 解析器"]
    S1C["Wave 1C: Stage 1C<br/>四形态代码生成器"]
    S2A["Wave 2A: Stage 2A<br/>编排器 / 语义护栏 / 原子写回"]
    S2B["Wave 2B: Stage 2B<br/>IDE 入口 / Preview / 设置页 / i18n"]
    S3["Wave 3: Stage 3<br/>全链路接线 / 12 方向矩阵测试 / 验收"]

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
> - `Stage 1A/1B/1C` 全部完成后执行 `Stage 2A`；最后由 `Stage 3` 统一接线 `plugin.xml` 与端到端回归。

---

## 2. 阶段索引、模型选型与状态看板

| 波次 | 阶段文档 | 核心职责 | 前置依赖 | 推荐模型档位 | 状态 |
| :--- | :--- | :--- | :--- | :--- | :--- |
| Wave 0 | [stage-0-foundation-ir.md](./stage-0-foundation-ir.md) | 冻结 IR/SPI 契约、实体/逻辑删除/工具类/LambdaX 探测 | 无 | **高推理模型**（架构契约定型） | `[ ] 待开始` |
| Wave 1 | [stage-1a-sql-druid-bridge.md](./stage-1a-sql-druid-bridge.md) | `DruidEngine` 隔离解析 + `MybatisXmlScanner` 动态标签转 IR | Stage 0 | **高推理模型**（AST + 类加载隔离） | `[ ] 待开始` |
| Wave 1 | [stage-1b-lambda-psi-parser.md](./stage-1b-lambda-psi-parser.md) | Java PSI 解析 Lambda/LambdaX 链、早退守卫、Stream 惯用法 | Stage 0 | **高推理模型**（PSI 语义分析） | `[ ] 待开始` |
| Wave 1 | [stage-1c-generators.md](./stage-1c-generators.md) | IR → XML / 注解 / Lambda / LambdaX 四套生成器 | Stage 0 | **中速/高性价比模型**（规则清晰） | `[ ] 待开始` |
| Wave 2 | [stage-2a-orchestrator-guardrails.md](./stage-2a-orchestrator-guardrails.md) | 编排器、XML↔注解直通、语义护栏、跨文件原子写回 | 1A, 1B, 1C | **高推理模型**（跨文件 PSI + 事务安全） | `[ ] 待开始` |
| Wave 2 | [stage-2b-ide-ux-settings.md](./stage-2b-ide-ux-settings.md) | Alt+Enter 入口、原生 Diff Preview、风险弹窗、设置页与双语 | Stage 0 | **中速/高性价比模型**（UI/IDE 模板） | `[ ] 待开始` |
| Wave 3 | [stage-3-integration-e2e.md](./stage-3-integration-e2e.md) | `plugin.xml` 接线、12 方向矩阵与回环测试、打包验收 | 2A, 2B | **中/高模型**（联调修缺陷） | `[ ] 待开始` |

---

## 3. 文件归属矩阵（并行零冲突红线）

新功能统一归属包：`com.baomidou.plugin.idea.mybatisx.methodconvert`

| 阶段 | 独占写入目录 / 文件 | 禁止修改的共享文件 |
| :--- | :--- | :--- |
| Stage 0 | `methodconvert/model/**`, `methodconvert/spi/**`, `methodconvert/context/**`, `methodconvert/setting/MethodConvertSettings.java` | `plugin.xml`, `MybatisXBundle*.properties` |
| Stage 1A | `methodconvert/sql/**`, `highlight/validation/druid/DruidEngine.java`（仅追加 1 个 DTO 方法）, `highlight/validation/druid/impl/DruidSqlIrParserImpl.java` | `methodconvert/model/**`, `plugin.xml` |
| Stage 1B | `methodconvert/lambda/parser/**` | `methodconvert/model/**`, `plugin.xml` |
| Stage 1C | `methodconvert/generator/**` | `methodconvert/model/**`, `plugin.xml` |
| Stage 2A | `methodconvert/engine/**` | `plugin.xml`, `methodconvert/ide/**` |
| Stage 2B | `methodconvert/ide/**`, `methodconvert/setting/MethodConvertConfigurable.java`, `methodconvert/setting/MethodConvertSettingsPanel.java` | `methodconvert/engine/**`（仅依赖 SPI 接口） |
| Stage 3 | `src/main/resources/META-INF/plugin.xml`, `src/main/resources/messages/MybatisXBundle*.properties`, `src/test/java/.../methodconvert/e2e/**`, `CHANGE_LOG.md` | —（统一收口集成） |

---

## 4. 项目全局硬约束（所有阶段必须遵守）

1. **Druid 类加载隔离**：严禁在 `highlight.validation.druid.impl` 之外 import 任何 `com.alibaba.druid.*` 类型（参见 `DruidEngine.java` 注释）。
2. **复用现有基础设施**：
   - 实体/表/列映射：`EntityMappingResolverFactory`、`MybatisPlus3MappingResolver`
   - XML 动态标签扫描：`MybatisXmlScanner`
   - SQL 格式化：`MybatisSqlFormatter`、`AnnotationSqlFormatter`
3. **测试规范**：
   - 优先编写纯 JUnit4 单测（快速秒级运行）；涉及 IntelliJ PSI/Platform 的测试使用 `BasePlatformTestCase`（如遇沙盒路径限制，参照 `SqlFormatCompletionTest` 放行 `VfsRootAccess`）。
   - 单阶段验证命令：`./gradlew test --tests "com.baomidou.plugin.idea.mybatisx.methodconvert.*"`
4. **本地提交规范**：每个阶段通过单测后，按仓库 `AGENTS.md` 执行精确路径的简体中文 `git commit`（不 `git push`）。

---

## 5. 下次新开会话一键派发模板

```text
请严格按照 `feature/mapper-method-converter/stage-<编号>.md` 执行本阶段实现：
1. 先阅读该阶段文档与 `feature/mapper-method-converter/README.md` 中的文件归属矩阵；
2. 仅修改本阶段允许写入的目录与测试文件，不得擅自改动冻结契约；
3. 完成后运行文档指定的 Gradle 单测并确保全部通过；
4. 更新 `feature/mapper-method-converter/README.md` 中对应阶段状态为 `[x] 已完成`。
```
