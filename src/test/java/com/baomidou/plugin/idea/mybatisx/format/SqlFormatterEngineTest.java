package com.baomidou.plugin.idea.mybatisx.format;

import com.baomidou.plugin.idea.mybatisx.format.config.CaseOption;
import com.baomidou.plugin.idea.mybatisx.format.config.CommaPosition;
import com.baomidou.plugin.idea.mybatisx.format.config.ConfigLoader;
import com.baomidou.plugin.idea.mybatisx.format.config.KeywordAlignment;
import com.baomidou.plugin.idea.mybatisx.format.config.OperatorPosition;
import com.baomidou.plugin.idea.mybatisx.format.config.SelectColumnsMode;
import com.baomidou.plugin.idea.mybatisx.format.config.SemicolonMode;
import com.baomidou.plugin.idea.mybatisx.format.config.SqlFormatterConfig;
import com.baomidou.plugin.idea.mybatisx.format.config.StylePreset;
import com.baomidou.plugin.idea.mybatisx.format.engine.FormatResult;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SqlFormatterEngineTest {

    private static void assertIdempotent(SqlFormatterFacade facade, String sql) {
        FormatResult first = facade.formatSql(sql);
        FormatResult second = facade.formatSql(first.getFormattedText());
        assertEquals("Formatting must be strictly idempotent", first.getFormattedText(), second.getFormattedText());
    }

    @Test
    public void testStandardPresetAndContextSensitiveCasing() {
        SqlFormatterConfig cfg = SqlFormatterConfig.defaults().setDialect("mysql");
        SqlFormatterFacade facade = new SqlFormatterFacade(cfg);

        String raw = "select u.id, u.order, cast(u.age as varchar(20)) as age_str, ifnull(u.nick, 'n/a') as nick_name "
            + "from t_user u left join t_dept d on u.dept_id = d.id "
            + "where u.status = 1 and u.age between 18 and 30 and u.id in (select user_id from t_vip where level >= 2) "
            + "order by u.create_time desc;";

        FormatResult res = facade.formatSql(raw);
        String out = res.getFormattedText();

        assertTrue(out.contains("SELECT u.id,"));
        // Dotted identifier 'u.order' must preserve lowercase instead of becoming u.ORDER
        assertTrue(out.contains("u.order,"));
        // CAST(... AS VARCHAR(20)) data type uppercased, AS alias preserved
        assertTrue(out.contains("CAST(u.age AS VARCHAR(20)) AS age_str,"));
        assertTrue(out.contains("IFNULL(u.nick, 'n/a') AS nick_name"));
        // BETWEEN ... AND ... must stay on one logical condition line
        assertTrue(out.contains("AND u.age BETWEEN 18 AND 30"));
        assertTrue(out.endsWith(";"));

        assertIdempotent(facade, raw);
    }

    @Test
    public void testAlignedPresetWithRiverLeadingCommasAliasesAndOperators() {
        SqlFormatterConfig cfg = ConfigLoader.loadFromYaml("""
            dialect: postgresql
            style:
              preset: aligned
            """);
        SqlFormatterFacade facade = new SqlFormatterFacade(cfg);

        String raw = "select id as user_id, coalesce(nick_name, full_name) as display_name, created_at as ts "
            + "from sys_user u inner join sys_org o on o.id = u.org_id "
            + "where u.tenant_id = 100 and u.deleted = false and u.payload::jsonb->>'role' = 'admin'";

        FormatResult res = facade.formatSql(raw);
        String out = res.getFormattedText();

        assertTrue(out.contains("    SELECT id                             AS user_id"));
        assertTrue(out.contains("         , COALESCE(nick_name, full_name) AS display_name"));
        assertTrue(out.contains("         , created_at                     AS ts"));
        assertTrue(out.contains(" INNER JOIN sys_org o"));
        assertTrue(out.contains("        ON o.id = u.org_id"));
        assertTrue(out.contains("     WHERE u.tenant_id               = 100"));
        assertTrue(out.contains("       AND u.deleted                 = false"));
        assertTrue(out.contains("       AND u.payload::jsonb->>'role' = 'admin'"));

        assertIdempotent(facade, raw);
    }

    @Test
    public void testCompactPresetAndNewlineToggles() {
        SqlFormatterConfig cfg = SqlFormatterConfig.defaults().setDialect("ansi");
        cfg.getStyle().setPreset(StylePreset.COMPACT)
            .setSemicolon(SemicolonMode.NEVER)
            .getCaseConfig().setKeywords(CaseOption.LOWER);
        cfg.getStyle().getNewlines()
            .setSelectColumns(SelectColumnsMode.NEVER)
            .setLogicalOperator(OperatorPosition.AFTER)
            .setSubqueryNewline(false);

        SqlFormatterFacade facade = new SqlFormatterFacade(cfg);
        String raw = "SELECT id, name, age FROM t_user WHERE age > 10 AND status = 'OK' AND id IN (SELECT uid FROM t_admin);";
        String out = facade.formatSql(raw).getFormattedText();

        assertTrue(out.startsWith("select id, name, age\nfrom t_user\nwhere age > 10 and\n  status = 'OK' and\n  id in (select uid from t_admin)"));
        assertFalse(out.endsWith(";"));
        assertIdempotent(facade, raw);
    }

    @Test
    public void testDialectSpecificConstructsAndCustomDialect() {
        SqlFormatterConfig cfg = ConfigLoader.loadFromYaml("""
            dialect: my_clickhouse
            customDialects:
              my_clickhouse:
                extends: mysql
                extraKeywords:
                  - PREWHERE
                  - ARRAY JOIN
                extraFunctions:
                  - toYYYYMMDD
                identifierQuote: "`"
            style:
              case:
                functions: preserve
            """);
        SqlFormatterFacade facade = new SqlFormatterFacade(cfg);

        String chSql = "select `user_id`, toYYYYMMDD(create_time) as dt from events prewhere status = 1 group by user_id, dt";
        FormatResult chRes = facade.formatSql(chSql);
        assertFalse(chRes.isDialectFallback());
        assertTrue(chRes.getFormattedText().contains("toYYYYMMDD(create_time)"));
        assertTrue(chRes.getFormattedText().contains("PREWHERE"));
        assertIdempotent(facade, chSql);

        // SQL Server bracket identifiers & TOP
        String tsql = "SELECT TOP 10 [user name], ISNULL([score], 0) FROM [dbo].[users] WITH (NOLOCK) WHERE [id] = @userId";
        assertIdempotent(new SqlFormatterFacade(SqlFormatterConfig.defaults().setDialect("sqlserver")), tsql);

        // Oracle CONNECT BY & q-quote literal
        String oracleSql = "SELECT id, NVL(name, q'[N/A]'), SYSDATE FROM dual START WITH parent_id IS NULL CONNECT BY PRIOR id = parent_id";
        assertIdempotent(new SqlFormatterFacade(SqlFormatterConfig.defaults().setDialect("oracle")), oracleSql);

        // BigQuery backtick & QUALIFY
        String bqSql = "SELECT user_id, ROW_NUMBER() OVER (PARTITION BY dept ORDER BY score DESC) AS rn FROM `proj.ds.emp` QUALIFY rn = 1";
        assertIdempotent(new SqlFormatterFacade(SqlFormatterConfig.defaults().setDialect("bigquery")), bqSql);

        // Unknown dialect falls back cleanly to ANSI without exception
        FormatResult fallbackRes = facade.formatSql("select a, b from t_unknown where a = 1", "non_existent_db");
        assertTrue(fallbackRes.isDialectFallback());
        assertEquals("ansi", fallbackRes.getResolvedDialect());
        assertTrue(fallbackRes.getFormattedText().contains("SELECT a,"));
    }

    @Test
    public void testCommentsUnaryOperatorsAndBrokenSqlGracefulDegradation() {
        SqlFormatterFacade facade = SqlFormatterFacade.createDefault();

        String commented = "SELECT -1 AS neg, a - b AS diff -- trailing comment\nFROM t_num /* block */ WHERE x = +5";
        FormatResult commentRes = facade.formatSql(commented);
        assertTrue(commentRes.getFormattedText().contains("-1 AS neg"));
        assertTrue(commentRes.getFormattedText().contains("a - b AS diff -- trailing comment\nFROM t_num"));
        assertIdempotent(facade, commented);

        // Unterminated string literal and trailing comma should not throw
        String broken = "SELECT id, 'unclosed string FROM t_blog WHERE";
        FormatResult brokenRes = facade.formatSql(broken);
        assertTrue(brokenRes.isDegraded());
        assertFalse(brokenRes.getWarnings().isEmpty());
        assertIdempotent(facade, broken);

        // Empty input
        assertEquals("", facade.formatSql("   \n\t ").getFormattedText());
    }
}
