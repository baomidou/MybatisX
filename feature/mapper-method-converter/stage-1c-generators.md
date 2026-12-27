# Stage 1C：四形态代码生成器（Wave 1 并行）

- **前置依赖**：Stage 0
- **可并行阶段**：Stage 1A、Stage 1B、Stage 2B
- **推荐模型**：中速 / 高性价比模型（纯 IR → 代码渲染，规则确定，易于单测）
- **独占写入范围**：
  - `src/main/java/com/baomidou/plugin/idea/mybatisx/methodconvert/generator/**`
  - `src/test/java/com/baomidou/plugin/idea/mybatisx/methodconvert/generator/**`

---

## 1. 目标

实现 4 个 `MethodRepresentationGenerator`（纯 Java，**不修改 PSI 文件**，仅输出格式化后的目标代码文本、`import` 集合与 `@Param` 需求清单），供 Preview 与原子写回共同复用。

---

## 2. 交付清单与详细设计

### 2.1 `SqlBodyBuilder.java`（XML 与注解共用的 SQL 渲染内核）

- **投影生成**：
  - 全列：若目标 XML 存在 `Base_Column_List` 可选复用 `<include refid="Base_Column_List"/>` 或生成显式列/`*`
  - 指定列 / 单列解包：输出精确列名（如 `SELECT sku_code` / `SELECT DISTINCT sku_code`）
  - `SELECT_COUNT` → `SELECT COUNT(1)`；`SELECT_EXISTS` → `SELECT COUNT(1) > 0`（或方言适配）
- **动态 `WHERE` 树渲染**：
  - 递归渲染 `LogicalGroup` 与 `PredicateNode`；若存在任意非 `ALWAYS` 的 `DynamicGuard`，外层使用 `<where>...</where>` 包裹，内部用 `<if test="...">AND col = #{param}</if>`
  - OGNL 判空生成规则：
    - `NOT_NULL` → `x != null`
    - `NOT_BLANK` → `x != null and x != ''`
    - `NOT_EMPTY_COLLECTION` → `ids != null and !ids.isEmpty()`
    - `NOT_EMPTY_ARRAY` → `arr != null and arr.length > 0`
  - `IN` / `NOT IN` 自动生成标准 `<foreach collection="..." item="item" open="(" separator="," close=")">#{item}</foreach>`
  - `LIKE` 系列按方言生成 `CONCAT('%', #{x}, '%')` / `CONCAT(#{x}, '%')` / `CONCAT('%', #{x})`
  - **XML 转义**：`needsXmlEscaping = true` 时（XML 全部 + 注解含 `<script>` 时），自动将 `<`、`<=`、`>`、`&` 转为 `&lt;`、`&lt;=`、`&gt;`、`&amp;`
- **逻辑删除自动补齐**：
  - 当 `ir.entityMeta.logicDelete != null` 且 `options.logicDeletePolicy == AUTO_APPEND` 且 `WHERE` 中未包含逻辑删除列时，自动附加 `AND <deletedCol> = <notDeletedValue>`。

### 2.2 `XmlStatementGenerator.java`（IR → XML）

- 生成完整 `<select id="..." resultType="...">` / `<update>` / `<delete>` / `<insert>` 标签
- `resultType` 自动根据返回类型推算（`List<DO>` → `DO` FQN，`List<String>` → `java.lang.String`，`Long` → `java.lang.Long`）
- 调用仓库现有 `MybatisSqlFormatter`（按项目 `.sqlformat` / 全局配置）格式化最终 XML 片段
- 生成对应的 Java 接口抽象方法签名（去除 `default` 与方法体，多参数或按需补 `@Param`）

### 2.3 `AnnotationSqlGenerator.java`（IR → `@Select/@Update/@Delete/@Insert`）

- 判断是否含动态标签（`<where>`/`<if>`/`<foreach>`/`<set>`/`<trim>`）：
  - 含动态标签：自动包裹 `<script>...</script>` 并启用 XML 转义
  - 纯静态 SQL：不包 `<script>`，保留原生 `<`、`<=` 可读性
- **JDK 版本自适应**：
  - `env.supportsTextBlocks == true`（JDK ≥ 15）：生成整洁的 Java Text Block `"""\n...\n"""`
  - `env.supportsTextBlocks == false`：生成多行 `"..." + \n "..."` 字符串拼接
- 接入 `AnnotationSqlFormatter` 格式化注解 SQL，返回需新增的 `org.apache.ibatis.annotations.*` import 集合

### 2.4 `LambdaCodeGenerator.java`（IR → 标准 `default Lambda`）

- 能力评估 `assess()`：若 `ir.risks` 含任意 `BLOCKING` 风险（如 `UNSUPPORTED_JOIN`、`UNSUPPORTED_CTE`），返回 `UNSUPPORTED` 并附原因；含 `DEGRADED_RAW_SQL` 返回 `DEGRADED`
- 生成标准 `default` 方法体：
  - 使用 `Wrappers.<DO>lambdaQuery()` 或 `new LambdaQueryWrapper<DO>()`（更新用 `LambdaUpdateWrapper`）
  - 动态条件通过 3 参谓词生成，**自动复用 `env.utilStyle` 检测到的项目已有工具类**（Hutool `StrUtil.isNotBlank` / Spring `StringUtils.hasText` / Apache `StringUtils.isNotBlank` / 原生表达式）
  - 逻辑分组生成 `.and(w -> ...)` / `.or(w -> ...)`
  - 单列返回（如 `List<String>` + `singleColumnProperty = "skuCode"`）自动生成 `.select(DO::getSkuCode)` + `.stream().map(DO::getSkuCode).toList()`（JDK < 16 自动用 `.collect(Collectors.toList())`）
  - 若存在 `earlyReturns`，完整保留前置早退守卫（在 `Lambda ↔ LambdaX` 互转时不丢失！）
  - 自动产出所需的精确 `import` 集合

### 2.5 `LambdaXCodeGenerator.java`（IR → `default LambdaX`）

- 能力评估 `assess()`：若 `env.lambdaXCapability.available == false`，返回 `UNSUPPORTED(LAMBDA_X_NOT_FOUND)`
- **极简快捷方法折叠**（当 `options.preferShorthand && 无复杂排序/投影/早退 && 单条件 EQ && env.lambdaXCapability 支持该签名`）：
  - 直接生成 1 行代码：`return selectList(FactoryOrderDetailDO::getOrderNo, orderNo);`
- **WrapperX 链式生成**：
  - 按 `env.lambdaXCapability` 实际内省到的方法集合，将带 `DynamicGuard` 的谓词生成 `eqIfPresent`/`likeIfPresent`/`inIfPresent`/`betweenIfPresent`；不存在对应 `*IfPresent` 时优雅回退到父类 3 参标准写法
  - 单条记录限制（`SELECT_FIRST_ONE`）：若支持 `selectFirstOne(wrapper)` 直接调用，否则回退 `.last("LIMIT 1")` + `selectOne`

---

## 3. 验收标准与测试命令

- **纯 JUnit4 黄金快照测试（不依赖重型 IDE 启动，秒级运行）**：
  1. 同一份 `MapperMethodIR` 分别生成 XML、注解（JDK 17 Text Block & JDK 11 拼接）、Lambda（Hutool & Spring 风格）、LambdaX（快捷 1 行 & WrapperX 展开）
  2. 验证 `<` / `<=` 在纯 `@Select` 不转义、在 `@Select("<script>")` 与 XML 中正确转义为 `&lt;` / `&lt;=`
  3. 验证 `@TableLogic` 自动补齐生效且不重复追加
  4. 验证单列 `List<String>` 在 SQL 侧折叠为 `SELECT sku_code`、在 Lambda 侧还原为 `.select(...).stream().map(...).toList()`
- **运行命令**：
  ```bash
  ./gradlew test --tests "com.baomidou.plugin.idea.mybatisx.methodconvert.generator.*"
  ```
