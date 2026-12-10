# MySQL 常见格式化场景示例集

本目录位于 `sample/mybatis3-demo/src/main/resources/mapper/format-mysql/`，用于集中展示 MyBatisX SQL Formatter 在 **MySQL 方言 (`dialect: mysql`) + 默认 `STANDARD` 预设** 下的常见格式化场景，方便在 IDE（`Ctrl+Alt+L` / `Format SQL`）与 CLI 中直观对比和回归测试。

> 说明：由于 `sample/mybatis3-demo/src/main/resources/application.yml` 配置的是 `mapper/*.xml`（非递归），且单测使用 H2 内存库，因此本子目录下的示例 XML **不会**被 Spring Boot 单测扫描加载，可以安全编写纯 MySQL 语法与多表结构。

## 目录结构

- `.sqlformat`：当前目录的格式化配置基准（`dialect: mysql`、`style.preset: standard`）
- `before/`：未格式化 / 排版杂乱的原始 Mapper XML（可在 IDE 中直接打开并执行 `Reformat Code` 体验）
- `after/`：基于 `.sqlformat` 格式化后的预期结果对照版（与集成测试断言保持严格一致）

## 场景清单

| 文件 | 覆盖场景 |
| --- | --- |
| `01-select-query-joins.xml` | `<resultMap>`（含 `association`/`collection`）、`<sql>`/`<include>`（含 `<property>`）、`DISTINCT`、`SQL_CALC_FOUND_ROWS`、反引号标识符、多表 `INNER`/`LEFT`/`RIGHT`/`CROSS`/`STRAIGHT_JOIN`、`GROUP BY` + `HAVING`、索引提示（`FORCE`/`USE`/`IGNORE INDEX`）、`LIMIT offset, size`、`FOR UPDATE SKIP LOCKED` / `NOWAIT` |
| `02-insert-upsert-batch.xml` | 单行 `INSERT`、超长列自适应换行（`insertColumns: auto`）、`<selectKey>`（`LAST_INSERT_ID()`）、多行批量 `VALUES`、`INSERT IGNORE`、`REPLACE INTO`、`INSERT ... SELECT`、`ON DUPLICATE KEY UPDATE`、`<foreach>` 批量插入与批量 Upsert |
| `03-update-delete.xml` | 单表多列 `UPDATE`、带 `ORDER BY ... LIMIT` 的 `UPDATE`/`DELETE`、MySQL 多表关联 `UPDATE ... JOIN ... SET`、`CASE WHEN` + `<foreach>` 批量更新、MySQL 多表关联 `DELETE o, oi FROM ... JOIN ...` |
| `04-dynamic-tags-cdata.xml` | `<where>`、`<set>`、`<if>`、`<choose>/<when>/<otherwise>`、`<trim>`（`prefix`/`suffix`/`prefixOverrides`/`suffixOverrides`）、`<foreach>`（`IN` 与 `OR` 组合）、`<bind>`、`<![CDATA[ ... ]]>`（`<`, `<=`, `>`, `>=`, `<>`）与 `REGEXP`、`${ew.customSqlSegment}`、`#{...,jdbcType=...}` 占位符保护 |
| `05-mysql-functions-cte-window.xml` | MySQL 条件/空值/字符串/日期函数（`IF`、`IFNULL`、`GROUP_CONCAT`、`CONCAT_WS`、`FIND_IN_SET`、`DATE_FORMAT`、`DATE_ADD`/`DATE_SUB`、`DATEDIFF`、`STR_TO_DATE`）、JSON 函数（`JSON_EXTRACT`、`JSON_UNQUOTE`、`JSON_OBJECT`、`JSON_ARRAY`、`JSON_CONTAINS`、`->>`）、`CAST`/`CONVERT`、MySQL 8.0 `WITH RECURSIVE` 递归 CTE、窗口函数（`ROW_NUMBER`/`RANK`/`DENSE_RANK`/`SUM OVER`/`LAG`/`LEAD`） |
| `06-subquery-union-edge-cases.xml` | `UNION` / `UNION ALL`、多层嵌套子查询（派生表、标量子查询、`IN`、`EXISTS`/`NOT EXISTS`）、子查询内嵌 `<if>`/`<foreach>` 动态标签、XML/SQL `--`/`#`/`/* */` 混合注释、转义单引号与双引号字符串、反引号保留字列（`` `order` ``、`` `group` ``、`` `desc` ``）、空语句标签与分号保留 |

## 快速验证命令

```powershell
# 校验 after/ 下文件格式与幂等性
.\gradlew.bat checkSqlFormat -PformatTarget=sample/mybatis3-demo/src/main/resources/mapper/format-mysql/after -PformatConfig=sample/mybatis3-demo/src/main/resources/mapper/format-mysql/.sqlformat

# 运行 MySQL 场景集 before -> after 对照与幂等性回归测试
.\gradlew.bat test --tests "com.baomidou.plugin.idea.mybatisx.format.MybatisFormatterIntegrationTest.testSampleMysqlFormatShowcaseBeforeAfterAndIdempotency"
```
