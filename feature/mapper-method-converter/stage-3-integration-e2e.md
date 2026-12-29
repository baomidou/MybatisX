# Stage 3：全链路接线、Java+Kotlin 12 方向矩阵测试与发版验收（Wave 3 收口）

- **前置依赖**：Stage 2A、Stage 2B（即前面全部阶段完成）
- **推荐模型**：中/高推理模型（联调排查边界问题与双语言回归测试）
- **独占写入范围**：
  - `src/main/resources/META-INF/plugin.xml`
  - `src/main/resources/META-INF/withKotlin.xml`
  - `src/main/resources/messages/MybatisXBundle.properties`
  - `src/main/resources/messages/MybatisXBundle_zh_CN.properties`
  - `src/test/java/com/baomidou/plugin/idea/mybatisx/methodconvert/e2e/**`
  - `CHANGE_LOG.md`
  - `feature/mapper-method-converter/README.md`（全部状态置为已完成）

---

## 1. 目标

完成 `plugin.xml`、`withKotlin.xml` 与双语国际化接线，打通前端 UI（Alt+Enter & 右键菜单）与后端编排器及 Kotlin 桥接服务的真实装配，执行完整的 **Java + Kotlin 双语言 12 方向转换矩阵测试、回环等价测试与真实业务案例回归**，并验证整包构建通过。

---

## 2. 交付清单与详细步骤

### 2.1 插件接线与装配

1. 合并 `stage-2b-registration-snippet.md` 中的配置到 `src/main/resources/META-INF/plugin.xml`：
   - 注册 `MethodConvertSettings`（`applicationService`）
   - 注册 `ConversionOrchestrator`（`projectService`，指向 `ConversionOrchestratorImpl`）
   - 注册 `ConvertMapperMethodIntention`（支持 `JAVA` 与 `XML`）
   - 注册 `ConvertMapperMethodAction`（挂入 `EditorPopupMenu` 与 `RefactoringMenu`）
   - 注册 `MethodConvertConfigurable`（挂在 `parentId="mybatisx.settings"` 下）
2. 合并 Kotlin 隔离配置到 `src/main/resources/META-INF/withKotlin.xml`：
   - 注册 `KotlinMethodConvertBridge`（`projectService`，指向 `KotlinMethodConvertBridgeImpl`）
   - 注册 `ConvertKotlinMapperMethodIntention`（`<language>kotlin</language>`）
3. 合并中英文资源键到 `MybatisXBundle.properties` 与 `MybatisXBundle_zh_CN.properties`，核对无缺失 Key 与乱码。
4. 校验 `MethodConvertSettings` 与 `MethodConvertSettingsPanel` 配置项 1:1 对齐（无孤立字段）；校验无任何 `org.jetbrains.kotlin.*` 或 `com.alibaba.druid.*` 越界 import。

### 2.2 端到端测试矩阵（`src/test/java/.../methodconvert/e2e/`）

1. **`FourWayConversionMatrixTest.java`（Java 12 方向全覆盖）**
   - 构造包含 `BaseMapperX` + `LambdaQueryWrapperX` + `IPage`/`PageResult` + `@TableName` + `@TableLogic` 实体、Mapper 与 XML 的测试夹具
   - 验证全部 **4 × 3 = 12** 个方向的真实转换结果：
     - `XML` ↔ `ANNOTATION`（含动态 `<if>`/`<choose>`/`<foreach>`、`<include refid>` 内联、`resultMap` ↔ `@ResultMap`、`<insert useGeneratedKeys>` + `<selectKey>` ↔ `@Options` + `@SelectKey`、复杂 `JOIN` 直通）
     - `XML` ↔ `LAMBDA` / `LAMBDA_X`（含显式列 / `Base_Column_List` 复用、`<choose>` ↔ `if-else`、`IPage` 分页、`OrderPageReqVO` 嵌套路径与数组 `betweenIfPresent`）
     - `ANNOTATION` ↔ `LAMBDA` / `LAMBDA_X`
     - `LAMBDA` ↔ `LAMBDA_X`
2. **`KotlinFourWayConversionTest.java`（Kotlin 12 方向全覆盖）**
   - 构造 Kotlin Mapper 接口（`KtQueryWrapper`、`LambdaQueryWrapperX`、`@Select("""...""".trimIndent())`、XML 绑定 `fun`）
   - 验证 Kotlin 侧 `KtQueryWrapper` 默认生成与切换 `LambdaQueryWrapper` 选项、Kotlin `if (x.isNullOrBlank()) return emptyList()` 早退 `KEEP_DEFAULT_WRAPPER`、Kotlin `.map { it.skuCode }` / `.firstOrNull()` 折叠、以及 Kotlin `XML ↔ 注解`（含 `@Options`/`@ResultMap`）无损互转
3. **`RoundTripEquivalenceTest.java`（Java & Kotlin 回环一致性守护）**
   - 闭环链路：`LAMBDA_X → XML → ANNOTATION → LAMBDA → LAMBDA_X`（Java 与 Kotlin 各跑一轮）
   - 断言经过 4 步往返后，最终生成的 IR（表名、投影列、条件树、判空守卫、分支、排序、分页、无重复逻辑删除列）与初始 IR **语义完全等价**！
4. **`RealWorldFactoryMapperRegressionTest.java`（真实业务场景回归）**
   - 案例 A：`selectListByOrderNo(String orderNo)`（`BaseMapperX` 1 行快捷调用 ↔ XML ↔ 注解 ↔ 标准 Lambda）
   - 案例 B：`selectSkuCodeListByOrderNo(String orderNo)`（早退守卫 + 混写 `LambdaQueryWrapperX` + `.select(DO::getSkuCode)` + `.stream().map(...).toList()`）：
     - 验证转 XML / 注解触发早退护栏；选择 `KEEP_DEFAULT_WRAPPER` 时外层守卫保留且 SQL 折叠为 `SELECT sku_code`
     - 验证转标准 Lambda 时完整保留早退守卫与 `.stream().map(...).toList()`
   - 案例 C：`selectPage(OrderPageReqVO reqVO)`（`BaseMapperX.selectPage` + `reqVO.getOrderNo()` + 数组 `betweenIfPresent(DO::getCreateTime, reqVO.getCreateTime())`）
   - 案例 D：`updateBatchDetailQty(@Param("list") List<DO> list)`（虚表关联 `JOIN` 批量更新）与 `<insert>`（含 `useGeneratedKeys`/`<selectKey>`）：
     - 验证 `XML ↔ 注解` 无损互转
     - 验证转 `Lambda` / `LambdaX` 被精准拦截并提示 `UNSUPPORTED_JOIN` / `UNSUPPORTED_INSERT_TO_LAMBDA`
   - 案例 E：`deleteByOrderNo` + `@TableLogic`（验证 `delete(wrapper) → XML/注解` 改写为逻辑软删除 `UPDATE SET deleted = 1 WHERE ... AND deleted = 0`）
   - 案例 F：缺失 XML 自动创建、删除旧 XML 标签保留空 `<mapper>` 壳，以及跨文件单次 `Ctrl+Z` 原子撤销测试。

### 2.3 全量构建与发版验收

1. 运行全套新功能测试：
   ```bash
   ./gradlew test --tests "com.baomidou.plugin.idea.mybatisx.methodconvert.*"
   ```
2. 运行已有关键套件防回归（格式化、Druid 校验、SQL 转换与 Kotlin 支持）：
   ```bash
   ./gradlew test --tests "com.baomidou.plugin.idea.mybatisx.format.*" --tests "com.baomidou.plugin.idea.mybatisx.highlight.*" --tests "com.baomidou.plugin.idea.mybatisx.sqlconvert.*"
   ```
3. 执行插件构建验证无打包与依赖隔离问题：
   ```bash
   ./gradlew buildPlugin
   ```
4. 在 `CHANGE_LOG.md` 记录本次新特性，并将 `feature/mapper-method-converter/README.md` 所有阶段更新为 `[x] 已完成`。
