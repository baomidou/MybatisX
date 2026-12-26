package com.baomidou.plugin.idea.mybatisx.format;

import com.baomidou.plugin.idea.mybatisx.format.config.CaseOption;
import com.baomidou.plugin.idea.mybatisx.format.config.CommaPosition;
import com.baomidou.plugin.idea.mybatisx.format.config.ConfigLoader;
import com.baomidou.plugin.idea.mybatisx.format.config.InsertWidthMode;
import com.baomidou.plugin.idea.mybatisx.format.config.KeywordAlignment;
import com.baomidou.plugin.idea.mybatisx.format.config.ParenCloseAlignment;
import com.baomidou.plugin.idea.mybatisx.format.config.ParenOpenAlignment;
import com.baomidou.plugin.idea.mybatisx.format.config.OperatorPosition;
import com.baomidou.plugin.idea.mybatisx.format.config.SelectColumnsMode;
import com.baomidou.plugin.idea.mybatisx.format.config.SemicolonMode;
import com.baomidou.plugin.idea.mybatisx.format.config.SqlFormatterConfig;
import com.baomidou.plugin.idea.mybatisx.format.config.StylePreset;
import com.baomidou.plugin.idea.mybatisx.format.engine.FormatResult;
import com.baomidou.plugin.idea.mybatisx.format.ide.EditorViewportWidthResolver;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SqlFormatterEngineTest {

    private static int columnAt(String text, int index) {
        int lastNewline = text.lastIndexOf('\n', index);
        return index - (lastNewline + 1);
    }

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
        assertTrue(out.contains("CAST (u.age AS VARCHAR(20)) AS age_str,"));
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
        assertTrue(out.contains("INNER JOIN sys_org o"));
        assertTrue(out.contains("        ON o.id = u.org_id"));
        assertTrue(out.contains("     WHERE u.tenant_id               = 100"));
        assertTrue(out.contains("       AND u.deleted                 = FALSE"));
        assertTrue(out.contains("       AND u.payload::JSONB->>'role' = 'admin'"));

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

    @Test
    public void testInsertAdaptiveAndFixedWidthWrapping() {
        String insertSql = "insert into t_blog(id, title, content, money, age, create_time) "
            + "values (#{id,jdbcType=NUMERIC}, coalesce(#{title,jdbcType=VARCHAR}, 'untitled'), #{content,jdbcType=VARCHAR}, #{money,jdbcType=DECIMAL}, #{age,jdbcType=NUMERIC}, #{createTime,jdbcType=TIMESTAMP})";

        // Narrow maxLineLength (60 cols): wraps both INSERT column list and VALUES list, ignoring adaptive viewport width (220)
        SqlFormatterConfig narrowCfg = SqlFormatterConfig.defaults();
        narrowCfg.getStyle().setMaxLineLength(60);
        narrowCfg.getStyle().getNewlines().setFunctionCallWrap(SelectColumnsMode.NEVER);
        SqlFormatterFacade narrowFacade = new SqlFormatterFacade(narrowCfg);
        assertEquals(InsertWidthMode.ADAPTIVE, SqlFormatterFacade.createDefault().getConfig().getInsertWidthMode());

        String narrow = narrowFacade.formatSql(insertSql, null, 220).getFormattedText();
        assertTrue(narrow.contains("INSERT INTO t_blog ("));
        assertTrue(narrow.contains("\n    "));
        assertTrue(narrow.contains("COALESCE(#{title,jdbcType=VARCHAR}, 'untitled'),"));
        for (String line : narrow.split("\n")) {
            assertTrue("Line exceeded 60 chars: " + line, line.length() <= 60);
        }
        assertEquals(narrow, narrowFacade.formatSql(narrow, null, 220).getFormattedText());

        // Wide maxLineLength (220 cols): keeps INSERT and VALUES on compact single lines even with narrow viewport (60)
        SqlFormatterConfig wideCfg = SqlFormatterConfig.defaults();
        wideCfg.getStyle().setMaxLineLength(220);
        wideCfg.getStyle().getNewlines().setFunctionCallWrap(SelectColumnsMode.NEVER);
        SqlFormatterFacade wideFacade = new SqlFormatterFacade(wideCfg);
        String wide = wideFacade.formatSql(insertSql, null, 60).getFormattedText();
        assertEquals(2, wide.split("\n").length);

        // maxLineLength (75 cols) also governs INSERT/VALUES regardless of insertMaxLineLength
        SqlFormatterConfig fixedCfg = SqlFormatterConfig.defaults();
        fixedCfg.getStyle().setMaxLineLength(75);
        fixedCfg.getStyle().getNewlines()
            .setInsertWidthMode(InsertWidthMode.FIXED)
            .setInsertMaxLineLength(200)
            .setFunctionCallWrap(SelectColumnsMode.NEVER);
        SqlFormatterFacade fixedFacade = new SqlFormatterFacade(fixedCfg);
        String fixedOut = fixedFacade.formatSql(insertSql, null, 220).getFormattedText();
        assertTrue("maxLineLength(75) should ignore adaptive=220 and wrap VALUES", fixedOut.split("\n").length > 2);
        for (String line : fixedOut.split("\n")) {
            assertTrue("Line exceeded 75 chars: " + line, line.length() <= 75);
        }
        assertEquals(fixedOut, fixedFacade.formatSql(fixedOut, null, 220).getFormattedText());

        // EditorViewportWidthResolver column calculation
        assertEquals(Integer.valueOf(110), EditorViewportWidthResolver.computeColumnsFromPixelWidth(900, 8));
        assertEquals(Integer.valueOf(20), EditorViewportWidthResolver.computeColumnsFromPixelWidth(100, 8));
        assertEquals(null, EditorViewportWidthResolver.computeColumnsFromPixelWidth(0, 8));
    }

    @Test
    public void testInsertLeadingCommaPlacementAndAlignment() {
        String insertSql = "insert into t_user(id, user_name, nick_name, age) "
            + "values (#{id,jdbcType=NUMERIC}, coalesce(#{userName,jdbcType=VARCHAR}, 'anon'), #{nickName,jdbcType=VARCHAR}, #{age,jdbcType=NUMERIC})";

        // River RIGHT alignment + BEFORE comma + FIXED(20) + NEWLINE_INDENT
        SqlFormatterConfig alignedCfg = SqlFormatterConfig.defaults();
        alignedCfg.getStyle().getAlignment()
            .setKeywords(KeywordAlignment.RIGHT)
            .setParenOpen(ParenOpenAlignment.NEWLINE_INDENT);
        alignedCfg.getStyle().getCaseConfig().setKeywords(CaseOption.LOWER);
        alignedCfg.getStyle().setMaxLineLength(20);
        alignedCfg.getStyle().getNewlines()
            .setCommaPosition(CommaPosition.BEFORE)
            .setFunctionCallWrap(SelectColumnsMode.NEVER);
        SqlFormatterFacade alignedFacade = new SqlFormatterFacade(alignedCfg);
        String alignedOut = alignedFacade.formatSql(insertSql).getFormattedText();

        String expectedAlignedNewline = ""
            + "insert into t_user (\n"
            + "                       id\n"
            + "                       , user_name\n"
            + "                       , nick_name\n"
            + "                       , age\n"
            + ")\n"
            + "     values (\n"
            + "                #{id,jdbcType=NUMERIC}\n"
            + "                , COALESCE(#{userName,jdbcType=VARCHAR}, 'anon')\n"
            + "                , #{nickName,jdbcType=VARCHAR}\n"
            + "                , #{age,jdbcType=NUMERIC}\n"
            + "     )";
        assertEquals(expectedAlignedNewline, alignedOut);
        assertIdempotent(alignedFacade, insertSql);

        // River RIGHT + BEFORE comma + FIXED(20) + AFTER_OPENING + WITH_OPENING
        alignedCfg.getStyle().getAlignment()
            .setParenOpen(ParenOpenAlignment.AFTER_OPENING)
            .setParenClose(ParenCloseAlignment.WITH_OPENING);
        SqlFormatterFacade alignedAfterFacade = new SqlFormatterFacade(alignedCfg);
        String alignedAfterOut = alignedAfterFacade.formatSql(insertSql).getFormattedText();

        String expectedAlignedAfter = ""
            + "insert into t_user (id\n"
            + "                    , user_name\n"
            + "                    , nick_name\n"
            + "                    , age\n"
            + "                   )\n"
            + "     values (#{id,jdbcType=NUMERIC}\n"
            + "             , COALESCE(#{userName,jdbcType=VARCHAR}, 'anon')\n"
            + "             , #{nickName,jdbcType=VARCHAR}\n"
            + "             , #{age,jdbcType=NUMERIC}\n"
            + "            )";
        assertEquals(expectedAlignedAfter, alignedAfterOut);
        assertIdempotent(alignedAfterFacade, insertSql);

        // Standard (KeywordAlignment.NONE) + BEFORE comma + FIXED(20) + AFTER_OPENING + WITH_OPENING
        SqlFormatterConfig stdCfg = SqlFormatterConfig.defaults();
        stdCfg.getStyle().getAlignment()
            .setKeywords(KeywordAlignment.NONE)
            .setParenOpen(ParenOpenAlignment.AFTER_OPENING)
            .setParenClose(ParenCloseAlignment.WITH_OPENING);
        stdCfg.getStyle().setMaxLineLength(20);
        stdCfg.getStyle().getNewlines()
            .setCommaPosition(CommaPosition.BEFORE)
            .setFunctionCallWrap(SelectColumnsMode.NEVER);
        SqlFormatterFacade stdFacade = new SqlFormatterFacade(stdCfg);
        String stdOut = stdFacade.formatSql(insertSql).getFormattedText();

        String expectedStdAfter = ""
            + "INSERT INTO t_user (id\n"
            + "                    , user_name\n"
            + "                    , nick_name\n"
            + "                    , age\n"
            + "                   )\n"
            + "VALUES (#{id,jdbcType=NUMERIC}\n"
            + "        , COALESCE(#{userName,jdbcType=VARCHAR}, 'anon')\n"
            + "        , #{nickName,jdbcType=VARCHAR}\n"
            + "        , #{age,jdbcType=NUMERIC}\n"
            + "       )";
        assertEquals(expectedStdAfter, stdOut);
        assertIdempotent(stdFacade, insertSql);

        // Batch VALUES (...), (...) with BEFORE comma
        SqlFormatterConfig batchCfg = SqlFormatterConfig.defaults();
        batchCfg.getStyle().getAlignment().setKeywords(KeywordAlignment.RIGHT);
        batchCfg.getStyle().getCaseConfig().setKeywords(CaseOption.LOWER);
        batchCfg.getStyle().setMaxLineLength(28);
        batchCfg.getStyle().getNewlines()
            .setCommaPosition(CommaPosition.BEFORE);
        SqlFormatterFacade batchFacade = new SqlFormatterFacade(batchCfg);
        String batchSql = "insert into t_user(id, name) values (1, 'alice'), (2, 'bob')";
        String batchOut = batchFacade.formatSql(batchSql).getFormattedText();
        assertTrue(batchOut.contains("\n          , (2, 'bob')"));
        assertIdempotent(batchFacade, batchSql);
        assertIdempotent(alignedFacade, batchSql);
    }

    @Test
    public void testInsertColumnsAlwaysAndNeverUnifiedParenAlignment() {
        SqlFormatterConfig cfg = SqlFormatterConfig.defaults();
        assertEquals(SelectColumnsMode.AUTO, cfg.resolve().getInsertColumns());
        assertEquals(InsertWidthMode.ADAPTIVE, cfg.resolve().getInsertWidthMode());
        cfg.getStyle().getCaseConfig().setKeywords(CaseOption.LOWER);
        cfg.getStyle().getAlignment()
            .setKeywords(KeywordAlignment.NONE)
            .setParenOpen(ParenOpenAlignment.NEWLINE_INDENT);
        cfg.getStyle().getNewlines()
            .setInsertColumns(SelectColumnsMode.ALWAYS)
            .setCommaPosition(CommaPosition.BEFORE);

        String xmlInput = """
            <mapper namespace="com.example.UserMapper">
                <insert id="insertUser">
                    insert into t_user(id, user_name, nick_name, age, dept_id, create_time) values (#{id,jdbcType=NUMERIC}, #{userName,jdbcType=VARCHAR}, #{nickName,jdbcType=VARCHAR}, #{age,jdbcType=NUMERIC}, #{deptId,jdbcType=NUMERIC}, #{createTime,jdbcType=TIMESTAMP})
                </insert>
            </mapper>""";

        // 1. ParenOpenAlignment.NEWLINE_INDENT + ParenCloseAlignment.LINE_START + CommaPosition.BEFORE
        SqlFormatterFacade lineStartFacade = new SqlFormatterFacade(cfg);
        String expectedLineStartXml = """
            <mapper namespace="com.example.UserMapper">
                <insert id="insertUser">
                    insert into t_user (
                                           id
                                           , user_name
                                           , nick_name
                                           , age
                                           , dept_id
                                           , create_time
                    )
                    values (
                               #{id,jdbcType=NUMERIC}
                               , #{userName,jdbcType=VARCHAR}
                               , #{nickName,jdbcType=VARCHAR}
                               , #{age,jdbcType=NUMERIC}
                               , #{deptId,jdbcType=NUMERIC}
                               , #{createTime,jdbcType=TIMESTAMP}
                    )
                </insert>
            </mapper>""";
        String formattedLineStartXml = lineStartFacade.formatMapperXml(xmlInput).getFormattedText();
        assertEquals(expectedLineStartXml, formattedLineStartXml);
        assertEquals(expectedLineStartXml, lineStartFacade.formatMapperXml(formattedLineStartXml).getFormattedText());

        // 2. CommaPosition.AFTER + ParenOpenAlignment.AFTER_OPENING + ParenCloseAlignment.WITH_OPENING
        cfg.getStyle().getNewlines().setCommaPosition(CommaPosition.AFTER);
        cfg.getStyle().getAlignment()
            .setParenOpen(ParenOpenAlignment.AFTER_OPENING)
            .setParenClose(ParenCloseAlignment.WITH_OPENING);
        SqlFormatterFacade afterFacade = new SqlFormatterFacade(cfg);
        String expectedAfterXml = """
            <mapper namespace="com.example.UserMapper">
                <insert id="insertUser">
                    insert into t_user (id,
                                        user_name,
                                        nick_name,
                                        age,
                                        dept_id,
                                        create_time
                                       )
                    values (#{id,jdbcType=NUMERIC},
                            #{userName,jdbcType=VARCHAR},
                            #{nickName,jdbcType=VARCHAR},
                            #{age,jdbcType=NUMERIC},
                            #{deptId,jdbcType=NUMERIC},
                            #{createTime,jdbcType=TIMESTAMP}
                           )
                </insert>
            </mapper>""";
        String formattedAfterXml = afterFacade.formatMapperXml(xmlInput).getFormattedText();
        assertEquals(expectedAfterXml, formattedAfterXml);
        assertEquals(expectedAfterXml, afterFacade.formatMapperXml(formattedAfterXml).getFormattedText());

        // 3. Nested function call stays inline unless exceeding maxLineLength, and wraps cleanly when over maxLineLength
        String nestedSql = "insert into t_user(id, user_name, age) values (#{id}, coalesce(#{userName}, 'anon'), #{age})";
        String nestedOut = afterFacade.formatSql(nestedSql).getFormattedText();
        assertTrue(nestedOut.contains("COALESCE(#{userName}, 'anon'),"));
        assertIdempotent(afterFacade, nestedSql);

        SqlFormatterConfig narrowExprCfg = cfg.copy();
        narrowExprCfg.getStyle().setMaxLineLength(40);
        SqlFormatterFacade narrowExprFacade = new SqlFormatterFacade(narrowExprCfg);
        String longNestedSql = "insert into t_user(id, user_name) values (#{id}, coalesce(#{userName,jdbcType=VARCHAR}, 'default_guest_user'))";
        String longNestedOut = narrowExprFacade.formatSql(longNestedSql).getFormattedText();
        assertTrue("Long nested expression inside ALWAYS insert should still wrap by maxLineLength:\n" + longNestedOut,
            longNestedOut.contains("COALESCE(#{userName,jdbcType=VARCHAR},"));
        assertIdempotent(narrowExprFacade, longNestedSql);

        // 4. Batch VALUES idempotency under both comma positions
        String batchSql = "insert into t_user(id, name) values (1, 'alice'), (2, 'bob')";
        assertIdempotent(lineStartFacade, batchSql);
        assertIdempotent(afterFacade, batchSql);

        // 5. River RIGHT alignment + ALWAYS + BEFORE comma + AFTER_OPENING + WITH_OPENING
        SqlFormatterConfig riverCfg = SqlFormatterConfig.defaults();
        riverCfg.getStyle().getAlignment()
            .setKeywords(KeywordAlignment.RIGHT)
            .setParenOpen(ParenOpenAlignment.AFTER_OPENING)
            .setParenClose(ParenCloseAlignment.WITH_OPENING);
        riverCfg.getStyle().getCaseConfig().setKeywords(CaseOption.LOWER);
        riverCfg.getStyle().getNewlines()
            .setInsertColumns(SelectColumnsMode.ALWAYS)
            .setCommaPosition(CommaPosition.BEFORE);
        SqlFormatterFacade riverFacade = new SqlFormatterFacade(riverCfg);
        String riverOut = riverFacade.formatSql("insert into t_user(id, name) values (1, 'alice')").getFormattedText();
        String expectedRiver = ""
            + "insert into t_user (id\n"
            + "                    , name\n"
            + "                   )\n"
            + "     values (1\n"
            + "             , 'alice'\n"
            + "            )";
        assertEquals(expectedRiver, riverOut);
        assertIdempotent(riverFacade, riverOut);

        // 6. insertColumns = NEVER keeps column & value lists on single lines even on narrow maxLineLength
        SqlFormatterConfig neverCfg = SqlFormatterConfig.defaults();
        neverCfg.getStyle().setMaxLineLength(30);
        neverCfg.getStyle().getNewlines()
            .setInsertColumns(SelectColumnsMode.NEVER)
            .setInsertWidthMode(InsertWidthMode.FIXED)
            .setInsertMaxLineLength(30);
        SqlFormatterFacade neverFacade = new SqlFormatterFacade(neverCfg);
        String neverOut = neverFacade.formatSql("insert into t_user(id, user_name, nick_name) values (1, 'alice', 'ali')").getFormattedText();
        assertEquals("INSERT INTO t_user (id, user_name, nick_name)\nVALUES (1, 'alice', 'ali')", neverOut);
        assertIdempotent(neverFacade, neverOut);
    }

    @Test
    public void testSubqueryClosingParenAlignment() {
        String raw = "select a.id from (select id from t_box where container_no in ('A')) a where a.row_num = 1";

        SqlFormatterConfig lineStartCfg = SqlFormatterConfig.defaults().setDialect("mysql");
        lineStartCfg.getStyle().getAlignment().setParenClose(ParenCloseAlignment.LINE_START);
        SqlFormatterFacade lineStartFacade = new SqlFormatterFacade(lineStartCfg);
        String lineStartOut = lineStartFacade.formatSql(raw).getFormattedText();
        int fromOpen = lineStartOut.indexOf("FROM");
        int closeParen = lineStartOut.indexOf(") a");
        assertTrue(fromOpen >= 0 && closeParen > fromOpen);
        assertEquals(columnAt(lineStartOut, fromOpen), columnAt(lineStartOut, closeParen));
        assertIdempotent(lineStartFacade, raw);

        // Subquery inside INSERT VALUES (insertColumns=ALWAYS + BEFORE comma + LINE_START):
        // ')' aligns with the ', (' line start; outer VALUES ')' stays aligned with VALUES
        SqlFormatterConfig insertSubCfg = SqlFormatterConfig.defaults().setDialect("mysql");
        insertSubCfg.getStyle().getNewlines()
            .setInsertColumns(SelectColumnsMode.ALWAYS)
            .setCommaPosition(CommaPosition.BEFORE);
        insertSubCfg.getStyle().getAlignment().setParenClose(ParenCloseAlignment.LINE_START);
        SqlFormatterFacade insertSubFacade = new SqlFormatterFacade(insertSubCfg);
        String insertSubSql = "insert into t_user(id, dept_id, create_time) values (#{id}, "
            + "(select d.id from t_dept d left join t_org o on d.org_id = o.id where d.id = #{deptId} and o.status = 1 or o.type = 'CORE'), "
            + "now())";
        String insertSubOut = insertSubFacade.formatSql(insertSubSql).getFormattedText();
        int valuesKw = insertSubOut.indexOf("VALUES");
        int commaOpen = insertSubOut.indexOf(", (");
        int nowComma = insertSubOut.indexOf(", NOW()");
        int innerCloseParenIdx = insertSubOut.lastIndexOf(')', nowComma);
        int outerClose = insertSubOut.lastIndexOf(')');
        assertTrue(valuesKw >= 0 && commaOpen > valuesKw && innerCloseParenIdx > commaOpen && outerClose > innerCloseParenIdx);
        assertEquals(columnAt(insertSubOut, commaOpen), columnAt(insertSubOut, innerCloseParenIdx));
        assertEquals(columnAt(insertSubOut, valuesKw), columnAt(insertSubOut, outerClose));
        assertIdempotent(insertSubFacade, insertSubSql);

        // Subquery under AND/OR condition (including useTabs=true):
        // Under ParenOpenAlignment.NEWLINE_INDENT, subquery indents +4 cols from '(' visual col (21 + 4 = 25)
        SqlFormatterConfig tabAndCfg = SqlFormatterConfig.defaults().setDialect("mysql");
        tabAndCfg.getStyle().setUseTabs(true);
        tabAndCfg.getStyle().getAlignment().setParenOpen(ParenOpenAlignment.NEWLINE_INDENT);
        SqlFormatterFacade tabAndFacade = new SqlFormatterFacade(tabAndCfg);
        String andSubSql = "select u.id from t_user u where u.status = 1 and u.age >= 18 "
            + "and u.dept_id in (select d2.id from t_dept d2 where d2.active = 1 or d2.level > 2)";
        String andSubOut = tabAndFacade.formatSql(andSubSql).getFormattedText();
        String expectedAndSub = ""
            + "SELECT u.id\n"
            + "FROM t_user u\n"
            + "WHERE u.status = 1\n"
            + "\tAND u.age >= 18\n"
            + "\tAND u.dept_id IN (\n"
            + "\t                     SELECT d2.id\n"
            + "\t                     FROM t_dept d2\n"
            + "\t                     WHERE d2.active = 1\n"
            + "\t                         OR d2.level > 2\n"
            + "\t)";
        assertEquals(expectedAndSub, andSubOut);
        assertIdempotent(tabAndFacade, andSubSql);

        // useTabs=true with indentSize=2 uses 2-col tab width consistently instead of hardcoded 4
        SqlFormatterConfig tab2Cfg = SqlFormatterConfig.defaults().setDialect("mysql");
        tab2Cfg.getStyle().setUseTabs(true).setIndentSize(2);
        tab2Cfg.getStyle().getAlignment().setParenOpen(ParenOpenAlignment.NEWLINE_INDENT);
        assertEquals(2, tab2Cfg.resolve().indentDisplayWidth());
        SqlFormatterFacade tab2Facade = new SqlFormatterFacade(tab2Cfg);
        String tab2Out = tab2Facade.formatSql(andSubSql).getFormattedText();
        String expectedTab2 = ""
            + "SELECT u.id\n"
            + "FROM t_user u\n"
            + "WHERE u.status = 1\n"
            + "\tAND u.age >= 18\n"
            + "\tAND u.dept_id IN (\n"
            + "\t                   SELECT d2.id\n"
            + "\t                   FROM t_dept d2\n"
            + "\t                   WHERE d2.active = 1\n"
            + "\t                     OR d2.level > 2\n"
            + "\t)";
        assertEquals(expectedTab2, tab2Out);
        assertIdempotent(tab2Facade, andSubSql);

        // ParenOpenAlignment.LINE_START_INDENT indents subquery relative to the line start containing '('
        SqlFormatterConfig parenLineStartCfg = SqlFormatterConfig.defaults().setDialect("mysql");
        parenLineStartCfg.getStyle().getAlignment().setParenOpen(ParenOpenAlignment.LINE_START_INDENT);
        SqlFormatterFacade parenLineStartFacade = new SqlFormatterFacade(parenLineStartCfg);
        String nestedSubSql = "select a.id from (select b.id from t_b b where b.c_id in (select c.id from t_c c where c.active = 1 or c.flag = 2)) t";
        String nestedSubOut = parenLineStartFacade.formatSql(nestedSubSql).getFormattedText();
        String expectedLineStart = ""
            + "SELECT a.id\n"
            + "FROM (\n"
            + "    SELECT b.id\n"
            + "    FROM t_b b\n"
            + "    WHERE b.c_id IN (\n"
            + "        SELECT c.id\n"
            + "        FROM t_c c\n"
            + "        WHERE c.active = 1\n"
            + "            OR c.flag = 2\n"
            + "    )\n"
            + ") t";
        assertEquals(expectedLineStart, nestedSubOut);
        assertIdempotent(parenLineStartFacade, nestedSubSql);

        // ParenOpenAlignment.LINE_START_INDENT with useTabs=true uses tabs for each indent level
        SqlFormatterConfig tabLineStartCfg = SqlFormatterConfig.defaults().setDialect("mysql");
        tabLineStartCfg.getStyle().setUseTabs(true);
        tabLineStartCfg.getStyle().getAlignment().setParenOpen(ParenOpenAlignment.LINE_START_INDENT);
        SqlFormatterFacade tabLineStartFacade = new SqlFormatterFacade(tabLineStartCfg);
        String tabLineStartOut = tabLineStartFacade.formatSql(andSubSql).getFormattedText();
        String expectedTabLineStart = ""
            + "SELECT u.id\n"
            + "FROM t_user u\n"
            + "WHERE u.status = 1\n"
            + "\tAND u.age >= 18\n"
            + "\tAND u.dept_id IN (\n"
            + "\t\tSELECT d2.id\n"
            + "\t\tFROM t_dept d2\n"
            + "\t\tWHERE d2.active = 1\n"
            + "\t\t\tOR d2.level > 2\n"
            + "\t)";
        assertEquals(expectedTabLineStart, tabLineStartOut);
        assertIdempotent(tabLineStartFacade, andSubSql);

        // Subquery in SELECT projection continuation / leading comma indents from '(' column under NEWLINE_INDENT
        SqlFormatterConfig leadCommaCfg = SqlFormatterConfig.defaults().setDialect("mysql");
        leadCommaCfg.getStyle().getNewlines().setCommaPosition(CommaPosition.BEFORE);
        leadCommaCfg.getStyle().getAlignment().setParenOpen(ParenOpenAlignment.NEWLINE_INDENT);
        SqlFormatterFacade leadCommaFacade = new SqlFormatterFacade(leadCommaCfg);
        String projSubSql = "select u.id, (select count(*) from t_order o where o.user_id = u.id) as order_cnt from t_user u";
        String projSubOut = leadCommaFacade.formatSql(projSubSql).getFormattedText();
        int leadCommaOpen = projSubOut.indexOf(", (");
        int projSubSelect = projSubOut.indexOf("SELECT COUNT(*)");
        assertTrue(leadCommaOpen >= 0 && projSubSelect > leadCommaOpen);
        // '(' is at leadCommaOpen + 2, so NEWLINE_INDENT places SELECT at (leadCommaOpen + 2) + 4
        assertEquals(columnAt(projSubOut, leadCommaOpen) + 2 + 4, columnAt(projSubOut, projSubSelect));
        assertIdempotent(leadCommaFacade, projSubSql);

        // KeywordAlignment.RIGHT + LINE_START: ')' aligns with the line that contains the opening '('
        SqlFormatterConfig rightCfg = SqlFormatterConfig.defaults().setDialect("mysql");
        rightCfg.getStyle().getAlignment()
            .setKeywords(KeywordAlignment.RIGHT)
            .setParenClose(ParenCloseAlignment.LINE_START);
        SqlFormatterFacade rightFacade = new SqlFormatterFacade(rightCfg);
        String rightSql = "select u.id from t_user u left join t_org o1 on u.org_id = o1.id "
            + "where u.status = 1 and u.dept_id in (select d.id from t_dept d left join t_org o on d.org_id = o.id where d.active = 1)";
        String rightOut = rightFacade.formatSql(rightSql).getFormattedText();
        int inOpen = rightOut.indexOf("IN (");
        int rightClose = rightOut.lastIndexOf(')');
        assertTrue(inOpen >= 0 && rightClose > inOpen);
        int inLineBegin = rightOut.lastIndexOf('\n', inOpen) + 1;
        int inLineContent = inLineBegin;
        while (inLineContent < rightOut.length() && Character.isWhitespace(rightOut.charAt(inLineContent))) {
            inLineContent++;
        }
        assertEquals(columnAt(rightOut, inLineContent), columnAt(rightOut, rightClose));
        assertIdempotent(rightFacade, rightSql);

        SqlFormatterConfig withOpeningCfg = SqlFormatterConfig.defaults().setDialect("mysql");
        withOpeningCfg.getStyle().getAlignment()
            .setParenOpen(ParenOpenAlignment.NEWLINE_INDENT)
            .setParenClose(ParenCloseAlignment.WITH_OPENING);
        SqlFormatterFacade withOpeningFacade = new SqlFormatterFacade(withOpeningCfg);
        String withOpeningOut = withOpeningFacade.formatSql(raw).getFormattedText();
        int alignedFromOpen = withOpeningOut.indexOf("FROM (");
        int alignedClose = withOpeningOut.indexOf(") a");
        int openParenIndex = alignedFromOpen + "FROM ".length();
        assertEquals(columnAt(withOpeningOut, openParenIndex), columnAt(withOpeningOut, alignedClose));
        int alignedSubSelect = withOpeningOut.indexOf("SELECT id");
        assertEquals(columnAt(withOpeningOut, openParenIndex) + 4, columnAt(withOpeningOut, alignedSubSelect));

        assertIdempotent(withOpeningFacade, raw);
    }

    @Test
    public void testMultiLevelNestedSubqueriesAndParenOpenModes() {
        String deepSql = "select u.id from t_user u where u.status = 1 "
            + "and u.dept_id in (select d.id from t_dept d where d.org_id in "
            + "(select o.id from t_org o where o.tenant_id in "
            + "(select t.id from t_tenant t where t.group_id in "
            + "(select g.id from t_group g where g.active = 1))))";

        // Mode 1: AFTER_OPENING + WITH_OPENING across 4 nested subquery layers
        SqlFormatterConfig afterOpeningCfg = SqlFormatterConfig.defaults().setDialect("mysql");
        afterOpeningCfg.getStyle().getAlignment()
            .setParenOpen(ParenOpenAlignment.AFTER_OPENING)
            .setParenClose(ParenCloseAlignment.WITH_OPENING);
        SqlFormatterFacade afterFacade = new SqlFormatterFacade(afterOpeningCfg);
        String afterOut = afterFacade.formatSql(deepSql).getFormattedText();
        String expectedAfter = ""
            + "SELECT u.id\n"
            + "FROM t_user u\n"
            + "WHERE u.status = 1\n"
            + "    AND u.dept_id IN (SELECT d.id\n"
            + "                      FROM t_dept d\n"
            + "                      WHERE d.org_id IN (SELECT o.id\n"
            + "                                         FROM t_org o\n"
            + "                                         WHERE o.tenant_id IN (SELECT t.id\n"
            + "                                                               FROM t_tenant t\n"
            + "                                                               WHERE t.group_id IN (SELECT g.id\n"
            + "                                                                                    FROM t_group g\n"
            + "                                                                                    WHERE g.active = 1\n"
            + "                                                                                   )\n"
            + "                                                              )\n"
            + "                                        )\n"
            + "                     )";
        assertEquals(expectedAfter, afterOut);
        assertIdempotent(afterFacade, deepSql);

        // Mode 1 + LINE_START
        afterOpeningCfg.getStyle().getAlignment().setParenClose(ParenCloseAlignment.LINE_START);
        SqlFormatterFacade afterLineStartFacade = new SqlFormatterFacade(afterOpeningCfg);
        String afterLineStartOut = afterLineStartFacade.formatSql(deepSql).getFormattedText();
        int p1OpenLine = afterLineStartOut.indexOf("AND u.dept_id IN (");
        int p2OpenLine = afterLineStartOut.indexOf("WHERE d.org_id IN (");
        int p3OpenLine = afterLineStartOut.indexOf("WHERE o.tenant_id IN (");
        int p4OpenLine = afterLineStartOut.indexOf("WHERE t.group_id IN (");
        String[] afterLines = afterLineStartOut.split("\n");
        assertEquals(columnAt(afterLineStartOut, p4OpenLine), columnAt(afterLineStartOut, afterLineStartOut.indexOf(")", p4OpenLine)));
        assertEquals(columnAt(afterLineStartOut, p1OpenLine), columnAt(afterLineStartOut, afterLineStartOut.lastIndexOf(')')));
        assertTrue(afterLines[afterLines.length - 4].trim().equals(")"));
        assertIdempotent(afterLineStartFacade, deepSql);

        // Mode 2: NEWLINE_INDENT + WITH_OPENING across 4 nested subquery layers
        SqlFormatterConfig newlineIndentCfg = SqlFormatterConfig.defaults().setDialect("mysql");
        newlineIndentCfg.getStyle().getAlignment()
            .setParenOpen(ParenOpenAlignment.NEWLINE_INDENT)
            .setParenClose(ParenCloseAlignment.WITH_OPENING);
        SqlFormatterFacade newlineFacade = new SqlFormatterFacade(newlineIndentCfg);
        String newlineOut = newlineFacade.formatSql(deepSql).getFormattedText();
        String expectedNewline = ""
            + "SELECT u.id\n"
            + "FROM t_user u\n"
            + "WHERE u.status = 1\n"
            + "    AND u.dept_id IN (\n"
            + "                         SELECT d.id\n"
            + "                         FROM t_dept d\n"
            + "                         WHERE d.org_id IN (\n"
            + "                                               SELECT o.id\n"
            + "                                               FROM t_org o\n"
            + "                                               WHERE o.tenant_id IN (\n"
            + "                                                                        SELECT t.id\n"
            + "                                                                        FROM t_tenant t\n"
            + "                                                                        WHERE t.group_id IN (\n"
            + "                                                                                                SELECT g.id\n"
            + "                                                                                                FROM t_group g\n"
            + "                                                                                                WHERE g.active = 1\n"
            + "                                                                                            )\n"
            + "                                                                    )\n"
            + "                                           )\n"
            + "                     )";
        assertEquals(expectedNewline, newlineOut);
        assertIdempotent(newlineFacade, deepSql);

        // Mode 1 + KeywordAlignment.RIGHT with LEFT JOIN inside subquery (padding inside '(' so river aligns)
        SqlFormatterConfig rightAfterCfg = SqlFormatterConfig.defaults().setDialect("mysql");
        rightAfterCfg.getStyle().getAlignment()
            .setKeywords(KeywordAlignment.RIGHT)
            .setParenOpen(ParenOpenAlignment.AFTER_OPENING)
            .setParenClose(ParenCloseAlignment.WITH_OPENING);
        SqlFormatterFacade rightAfterFacade = new SqlFormatterFacade(rightAfterCfg);
        String rightNestedSql = "select u.id from t_user u where u.dept_id in "
            + "(select d.id from t_dept d left join t_org o on d.org_id = o.id where d.active = 1)";
        String rightAfterOut = rightAfterFacade.formatSql(rightNestedSql).getFormattedText();
        int outerParen = rightAfterOut.indexOf("IN (");
        int innerLeftJoin = rightAfterOut.indexOf("LEFT JOIN t_org o");
        int innerWhere = rightAfterOut.indexOf("WHERE d.active = 1");
        int rightAfterClose = rightAfterOut.lastIndexOf(')');
        assertTrue(outerParen >= 0 && innerLeftJoin > outerParen && innerWhere > innerLeftJoin);
        assertEquals(columnAt(rightAfterOut, outerParen + 3) + 1, columnAt(rightAfterOut, innerLeftJoin));
        assertEquals(columnAt(rightAfterOut, rightAfterOut.indexOf("SELECT d.id")) + "SELECT".length(),
            columnAt(rightAfterOut, innerWhere) + "WHERE".length());
        assertEquals(columnAt(rightAfterOut, outerParen + 3), columnAt(rightAfterOut, rightAfterClose));
        assertIdempotent(rightAfterFacade, rightNestedSql);

        // Chained subqueries on same line + literal '(' in string must not disturb '(' column tracking
        String edgeSql = "select (select d.id from (select o.id from t_org o where o.active = 1) o) as sub_id "
            + "from t_user u where u.tag = '(' and u.id in (select b.user_id from t_box b where b.status = 1)";
        String edgeAfter = afterFacade.formatSql(edgeSql).getFormattedText();
        int tagInParen = edgeAfter.indexOf("AND u.id IN (");
        int boxFrom = edgeAfter.indexOf("FROM t_box b");
        assertTrue(tagInParen >= 0 && boxFrom > tagInParen);
        assertEquals(columnAt(edgeAfter, tagInParen + "AND u.id IN ".length()) + 1, columnAt(edgeAfter, boxFrom));
        assertIdempotent(afterFacade, edgeSql);
        assertIdempotent(newlineFacade, edgeSql);

        // Multiline parenthesized boolean block exceeding maxLineLength aligns to '('
        String boolParenSql = "select id from t_user where (status = 1 and deleted = 0 and tenant_id = 100 and dept_id = 200 and role_code = 'SUPER_ADMIN')";
        String boolAfter = afterFacade.formatSql(boolParenSql).getFormattedText();
        int boolOpenCol = columnAt(boolAfter, boolAfter.indexOf("WHERE (") + "WHERE ".length());
        int boolAndCol = columnAt(boolAfter, boolAfter.indexOf("AND deleted = 0"));
        assertEquals(boolOpenCol + 1, boolAndCol);
        assertEquals(boolOpenCol, columnAt(boolAfter, boolAfter.lastIndexOf(')')));
        assertIdempotent(afterFacade, boolParenSql);

        String boolNewline = newlineFacade.formatSql(boolParenSql).getFormattedText();
        int boolNlOpenCol = columnAt(boolNewline, boolNewline.indexOf("WHERE (") + "WHERE ".length());
        int boolNlStatusCol = columnAt(boolNewline, boolNewline.indexOf("status = 1"));
        int boolNlAndCol = columnAt(boolNewline, boolNewline.indexOf("AND deleted = 0"));
        assertEquals(boolNlOpenCol + 4, boolNlStatusCol);
        assertEquals(boolNlOpenCol + 4, boolNlAndCol);
        assertEquals(boolNlOpenCol, columnAt(boolNewline, boolNewline.lastIndexOf(')')));
        assertIdempotent(newlineFacade, boolParenSql);

        // Long IN (...) list wrapping aligns wrapped rows with '(' under both AFTER_OPENING and NEWLINE_INDENT
        String longInSql = "select id from t_user where code in ('CODE_0001', 'CODE_0002', 'CODE_0003', "
            + "'CODE_0004', 'CODE_0005', 'CODE_0006', 'CODE_0007', 'CODE_0008', 'CODE_0009', 'CODE_0010')";
        String longInAfter = afterFacade.formatSql(longInSql).getFormattedText();
        int inAfterOpenCol = columnAt(longInAfter, longInAfter.indexOf("IN (") + "IN ".length());
        int inAfterWrappedCol = columnAt(longInAfter, longInAfter.indexOf("'CODE_0007'"));
        assertEquals(inAfterOpenCol + 1, inAfterWrappedCol);
        assertEquals(inAfterOpenCol, columnAt(longInAfter, longInAfter.lastIndexOf(')')));
        assertIdempotent(afterFacade, longInSql);

        String longInNl = newlineFacade.formatSql(longInSql).getFormattedText();
        int inNlOpenCol = columnAt(longInNl, longInNl.indexOf("IN (") + "IN ".length());
        int inNlRow1Col = columnAt(longInNl, longInNl.indexOf("'CODE_0001'"));
        int inNlRow2Col = columnAt(longInNl, longInNl.indexOf("'CODE_0007'"));
        assertEquals(inNlOpenCol + 4, inNlRow1Col);
        assertEquals(inNlOpenCol + 4, inNlRow2Col);
        assertEquals(inNlOpenCol, columnAt(longInNl, longInNl.lastIndexOf(')')));
        assertIdempotent(newlineFacade, longInSql);
    }

    @Test
    public void testAllParenthesisConstructsSupportParenOpenModes() {
        SqlFormatterConfig afterCfg = SqlFormatterConfig.defaults().setDialect("mysql");
        afterCfg.getStyle().getAlignment()
            .setParenOpen(ParenOpenAlignment.AFTER_OPENING)
            .setParenClose(ParenCloseAlignment.WITH_OPENING);
        SqlFormatterFacade afterFacade = new SqlFormatterFacade(afterCfg);

        SqlFormatterConfig newlineCfg = SqlFormatterConfig.defaults().setDialect("mysql");
        newlineCfg.getStyle().getAlignment()
            .setParenOpen(ParenOpenAlignment.NEWLINE_INDENT)
            .setParenClose(ParenCloseAlignment.WITH_OPENING);
        SqlFormatterFacade newlineFacade = new SqlFormatterFacade(newlineCfg);

        // 1. Short single-line parens & compound keywords before '(' remain inline/spaced under both modes
        String shortSql = "select count(*), now(), cast(id as varchar(20)), coalesce(a, b) from t_user where status not in (1, 2)";
        assertTrue(afterFacade.formatSql(shortSql).getFormattedText().contains("COUNT(*)"));
        assertTrue(afterFacade.formatSql(shortSql).getFormattedText().contains("NOT IN (1, 2)"));
        assertTrue(newlineFacade.formatSql(shortSql).getFormattedText().contains("COUNT(*)"));
        assertTrue(newlineFacade.formatSql(shortSql).getFormattedText().contains("NOT IN (1, 2)"));

        // 2. Nested function calls exceeding maxLineLength obey both AFTER_OPENING and NEWLINE_INDENT
        String nestedFnSql = "select coalesce(nullif(trim(concat(u.very_long_first_name, ' ', u.very_long_last_name, ' ', u.very_long_title)), ''), u.fallback_name) from t_user u";
        String fnAfter = afterFacade.formatSql(nestedFnSql).getFormattedText();
        int concatAfterOpen = columnAt(fnAfter, fnAfter.indexOf("CONCAT(") + "CONCAT".length());
        int titleAfterCol = columnAt(fnAfter, fnAfter.indexOf("u.very_long_title"));
        assertEquals(concatAfterOpen + 1, titleAfterCol);
        assertEquals(columnAt(fnAfter, fnAfter.indexOf("COALESCE(") + "COALESCE".length()), columnAt(fnAfter, fnAfter.lastIndexOf(')')));
        assertIdempotent(afterFacade, nestedFnSql);

        String fnNewline = newlineFacade.formatSql(nestedFnSql).getFormattedText();
        int coalNlOpen = columnAt(fnNewline, fnNewline.indexOf("COALESCE(") + "COALESCE".length());
        int nullifNlCol = columnAt(fnNewline, fnNewline.indexOf("NULLIF("));
        int trimNlOpen = columnAt(fnNewline, fnNewline.indexOf("TRIM(") + "TRIM".length());
        int concatNlCol = columnAt(fnNewline, fnNewline.indexOf("CONCAT("));
        int concatNlOpen = columnAt(fnNewline, fnNewline.indexOf("CONCAT(") + "CONCAT".length());
        int firstArgNlCol = columnAt(fnNewline, fnNewline.indexOf("u.very_long_first_name"));
        assertEquals(coalNlOpen + 4, nullifNlCol);
        assertEquals(trimNlOpen + 4, concatNlCol);
        assertEquals(concatNlOpen + 4, firstArgNlCol);
        assertEquals(coalNlOpen, columnAt(fnNewline, fnNewline.lastIndexOf(')')));
        assertIdempotent(newlineFacade, nestedFnSql);

        // 3. Long window specification OVER (PARTITION BY ... ORDER BY ...)
        String winSql = "select user_id, row_number() over (partition by dept_id, tenant_id, org_id order by create_time desc, score desc, id asc) as rn from t_emp";
        SqlFormatterConfig winAfterCfg = afterCfg.copy();
        winAfterCfg.getStyle().getNewlines().setWindowOverWrap(SelectColumnsMode.AUTO);
        SqlFormatterFacade winAfterFacade = new SqlFormatterFacade(winAfterCfg);
        String winAfter = winAfterFacade.formatSql(winSql).getFormattedText();
        int winAfterOpen = columnAt(winAfter, winAfter.indexOf("OVER (") + "OVER ".length());
        int winAfterOrder = columnAt(winAfter, winAfter.indexOf("ORDER BY"));
        assertEquals(winAfterOpen + 1, winAfterOrder);
        assertEquals(winAfterOpen, columnAt(winAfter, winAfter.indexOf(')', winAfter.indexOf("id ASC"))));
        assertIdempotent(winAfterFacade, winSql);

        SqlFormatterConfig winNlCfg = newlineCfg.copy();
        winNlCfg.getStyle().getNewlines().setWindowOverWrap(SelectColumnsMode.AUTO);
        SqlFormatterFacade winNlFacade = new SqlFormatterFacade(winNlCfg);
        String winNewline = winNlFacade.formatSql(winSql).getFormattedText();
        int winNlOpen = columnAt(winNewline, winNewline.indexOf("OVER (") + "OVER ".length());
        int winNlPart = columnAt(winNewline, winNewline.indexOf("PARTITION BY"));
        int winNlOrder = columnAt(winNewline, winNewline.indexOf("ORDER BY"));
        assertEquals(winNlOpen + 4, winNlPart);
        assertEquals(winNlOpen + 4, winNlOrder);
        assertIdempotent(winNlFacade, winSql);

        // 4. Wrapper & UNION ALL parentheses: ((SELECT ... ) UNION ALL (SELECT ... )) & (EXISTS (SELECT ...))
        String unionSql = "select * from ((select id from t_a where active = 1) union all (select id from t_b where active = 2)) t";
        String unionAfter = afterFacade.formatSql(unionSql).getFormattedText();
        int outerUnionAfterOpen = columnAt(unionAfter, unionAfter.indexOf("FROM (") + "FROM ".length());
        assertEquals(outerUnionAfterOpen + 1, columnAt(unionAfter, unionAfter.indexOf("UNION ALL")));
        assertEquals(outerUnionAfterOpen + 1 + 1, columnAt(unionAfter, unionAfter.indexOf("FROM t_a")));
        assertIdempotent(afterFacade, unionSql);

        String unionNl = newlineFacade.formatSql(unionSql).getFormattedText();
        int outerUnionNlIdx = unionNl.indexOf("FROM (") + "FROM ".length();
        int outerUnionNlOpen = columnAt(unionNl, outerUnionNlIdx);
        int unionAllNlCol = columnAt(unionNl, unionNl.indexOf("UNION ALL"));
        int innerSubNlOpen = columnAt(unionNl, unionNl.indexOf("(\n", outerUnionNlIdx + 1));
        assertEquals(outerUnionNlOpen + 4, unionAllNlCol);
        assertEquals(innerSubNlOpen + 4, columnAt(unionNl, unionNl.indexOf("SELECT id")));
        assertIdempotent(newlineFacade, unionSql);

        String existsWrapSql = "select id from t_a where (exists (select 1 from t_b where t_b.id = t_a.id))";
        String existsNl = newlineFacade.formatSql(existsWrapSql).getFormattedText();
        int existsOuterOpen = columnAt(existsNl, existsNl.indexOf("WHERE (") + "WHERE ".length());
        int existsKwCol = columnAt(existsNl, existsNl.indexOf("EXISTS ("));
        int existsInnerOpen = columnAt(existsNl, existsNl.indexOf("EXISTS (") + "EXISTS ".length());
        assertEquals(existsOuterOpen + 4, existsKwCol);
        assertEquals(existsInnerOpen + 4, columnAt(existsNl, existsNl.indexOf("SELECT 1")));
        assertIdempotent(newlineFacade, existsWrapSql);
        assertIdempotent(afterFacade, existsWrapSql);

        // 5. Long arithmetic expression in parens
        String arithSql = "select (col_alpha_one + col_beta_two + col_gamma_three + col_delta_four + col_epsilon_five + col_zeta_six) as total from t_num";
        String arithAfter = afterFacade.formatSql(arithSql).getFormattedText();
        int arithOpen = columnAt(arithAfter, arithAfter.indexOf("SELECT (") + "SELECT ".length());
        int arithPlus = columnAt(arithAfter, arithAfter.indexOf("+ col_zeta_six"));
        assertEquals(arithOpen + 1, arithPlus);
        assertIdempotent(afterFacade, arithSql);
        assertIdempotent(newlineFacade, arithSql);

        // 6. Non-FORCE_NEWLINE INSERT/VALUES wrapping obeys both AFTER_OPENING and NEWLINE_INDENT
        String insSql = "insert into t_item(item_id, item_code, item_name, item_desc) values (#{id}, #{code}, #{name}, #{desc})";
        SqlFormatterConfig insAfterCfg = afterCfg.copy();
        insAfterCfg.getStyle().setMaxLineLength(50);
        SqlFormatterFacade insAfterFacade = new SqlFormatterFacade(insAfterCfg);
        String insAfter = insAfterFacade.formatSql(insSql, null, 160).getFormattedText();
        int insAfterOpen = columnAt(insAfter, insAfter.indexOf("t_item (") + "t_item ".length());
        assertEquals(insAfterOpen + 1, columnAt(insAfter, insAfter.indexOf("item_desc")));
        assertEquals(insAfterOpen, columnAt(insAfter, insAfter.indexOf(')', insAfter.indexOf("item_desc"))));
        assertIdempotent(insAfterFacade, insSql);

        SqlFormatterConfig insNlCfg = newlineCfg.copy();
        insNlCfg.getStyle().setMaxLineLength(50);
        SqlFormatterFacade insNlFacade = new SqlFormatterFacade(insNlCfg);
        String insNl = insNlFacade.formatSql(insSql, null, 160).getFormattedText();
        int insNlOpen = columnAt(insNl, insNl.indexOf("t_item (") + "t_item ".length());
        assertEquals(insNlOpen + 4, columnAt(insNl, insNl.indexOf("item_id")));
        assertEquals(insNlOpen + 4, columnAt(insNl, insNl.indexOf("item_name")));
        assertEquals(insNlOpen, columnAt(insNl, insNl.indexOf(')', insNl.indexOf("item_desc"))));
        assertIdempotent(insNlFacade, insSql);
    }

    @Test
    public void testWindowOverWrapModes() {
        String sql = "select a.id, row_number() over (partition by a.container_no order by a.create_time desc) as row_num "
            + "from t_box a where a.id in ("
            + "select b.id, row_number() over (partition by b.container_no order by b.create_time desc) as row_num "
            + "from t_box b)";

        // Default (NEVER): both outer and nested subquery OVER (...) stay on a single line
        SqlFormatterConfig defaultCfg = SqlFormatterConfig.defaults().setDialect("mysql");
        assertEquals(SelectColumnsMode.NEVER, defaultCfg.resolve().getWindowOverWrap());
        SqlFormatterFacade neverFacade = new SqlFormatterFacade(defaultCfg);
        String neverOut = neverFacade.formatSql(sql).getFormattedText();
        assertTrue("Expected outer ROW_NUMBER() OVER (...) on one line:\n" + neverOut,
            neverOut.contains("ROW_NUMBER() OVER (PARTITION BY a.container_no ORDER BY a.create_time DESC) AS row_num"));
        assertTrue("Expected nested subquery ROW_NUMBER() OVER (...) on one line:\n" + neverOut,
            neverOut.contains("ROW_NUMBER() OVER (PARTITION BY b.container_no ORDER BY b.create_time DESC) AS row_num"));
        assertIdempotent(neverFacade, sql);

        // AUTO: outer fits <= 85 cols (one line), deeper subquery exceeds 85 cols and wraps
        SqlFormatterConfig autoCfg = SqlFormatterConfig.defaults().setDialect("mysql");
        autoCfg.getStyle().setMaxLineLength(85);
        autoCfg.getStyle().getNewlines().setWindowOverWrap(SelectColumnsMode.AUTO);
        SqlFormatterFacade autoFacade = new SqlFormatterFacade(autoCfg);
        String autoOut = autoFacade.formatSql(sql).getFormattedText();
        assertTrue("Expected outer ROW_NUMBER() OVER (...) on one line in AUTO:\n" + autoOut,
            autoOut.contains("ROW_NUMBER() OVER (PARTITION BY a.container_no ORDER BY a.create_time DESC) AS row_num"));
        assertFalse("Expected nested subquery ROW_NUMBER() OVER (...) to wrap in AUTO:\n" + autoOut,
            autoOut.contains("ROW_NUMBER() OVER (PARTITION BY b.container_no ORDER BY b.create_time DESC) AS row_num"));
        assertIdempotent(autoFacade, sql);

        // ALWAYS: wraps non-empty OVER (...), keeps empty OVER () on one line
        SqlFormatterConfig alwaysCfg = SqlFormatterConfig.defaults().setDialect("mysql");
        alwaysCfg.getStyle().getNewlines().setWindowOverWrap(SelectColumnsMode.ALWAYS);
        SqlFormatterFacade alwaysFacade = new SqlFormatterFacade(alwaysCfg);
        String alwaysSql = "select row_number() over (partition by a.k order by a.id) as r1, count(*) over () as r2 from t_a a";
        String alwaysOut = alwaysFacade.formatSql(alwaysSql).getFormattedText();
        assertTrue("Expected OVER (PARTITION BY ...) to wrap in ALWAYS:\n" + alwaysOut,
            alwaysOut.contains("ROW_NUMBER() OVER (\n"));
        assertTrue("Expected empty OVER () to stay on one line in ALWAYS:\n" + alwaysOut,
            alwaysOut.contains("COUNT(*) OVER () AS r2"));
        assertIdempotent(alwaysFacade, alwaysSql);
    }

    @Test
    public void testFunctionCallWrapModesAndThreshold() {
        // Default: AUTO follows global maxLineLength (no separate 40-char cutoff)
        SqlFormatterConfig defaultCfg = SqlFormatterConfig.defaults().setDialect("mysql");
        assertEquals(SelectColumnsMode.AUTO, defaultCfg.resolve().getFunctionCallWrap());
        SqlFormatterFacade defaultFacade = new SqlFormatterFacade(defaultCfg);

        String dateSubSql = "delete from t_operation_log where create_time < date_sub(now(), interval #{retentionDays} day) order by id asc limit 1000";
        String dateSubOut = defaultFacade.formatSql(dateSubSql).getFormattedText();
        assertTrue("Expected DATE_SUB(...) within maxLineLength to stay on one line:\n" + dateSubOut,
            dateSubOut.contains("WHERE create_time < DATE_SUB(NOW(), INTERVAL #{retentionDays} day)"));
        assertIdempotent(defaultFacade, dateSubSql);

        // Narrow maxLineLength: AUTO wraps when line exceeds maxLineLength, and expands args across commas
        SqlFormatterConfig autoCfg = SqlFormatterConfig.defaults().setDialect("mysql");
        autoCfg.getStyle().setMaxLineLength(50);
        SqlFormatterFacade autoFacade = new SqlFormatterFacade(autoCfg);

        // Short function call stays inline when line fits within maxLineLength
        String shortFitSql = "select u.id from t_user u where u.name like concat('%', #{k}, '%')";
        String shortFitOut = autoFacade.formatSql(shortFitSql).getFormattedText();
        assertTrue("Expected short CONCAT(...) within line width to stay inline:\n" + shortFitOut,
            shortFitOut.contains("CONCAT('%', #{k}, '%')"));
        assertIdempotent(autoFacade, shortFitSql);

        // Long function call (> maxLineLength) wraps in AUTO mode with comma-separated args, while inner short functions stay inline
        String longSql = "select coalesce(nullif(trim(u.name), ''), concat(u.first_name, '-', u.last_name)) as display_name from t_user u";
        String longOut = autoFacade.formatSql(longSql).getFormattedText();
        assertTrue("Expected outer COALESCE(...) exceeding maxLineLength to wrap:\n" + longOut,
            longOut.contains("COALESCE(\n"));
        assertTrue("Expected inner short NULLIF(TRIM(u.name), '') to stay inline:\n" + longOut,
            longOut.contains("NULLIF(TRIM(u.name), ''),"));
        assertTrue("Expected inner short CONCAT(...) to stay inline:\n" + longOut,
            longOut.contains("CONCAT(u.first_name, '-', u.last_name)"));
        assertIdempotent(autoFacade, longSql);

        // Dialect-agnostic: custom UDF / schema-qualified function works without wordlist entry
        SqlFormatterConfig pgCfg = SqlFormatterConfig.defaults().setDialect("postgresql");
        pgCfg.getStyle().setMaxLineLength(55);
        SqlFormatterFacade pgFacade = new SqlFormatterFacade(pgCfg);
        String udfSql = "select u.id from t_user u where my_schema.my_udf(u.a, u.b) = 1";
        String udfOut = pgFacade.formatSql(udfSql).getFormattedText();
        assertTrue("Expected short custom UDF to stay on one line:\n" + udfOut,
            udfOut.contains("my_schema.my_udf(u.a, u.b)"));
        assertIdempotent(pgFacade, udfSql);

        // NEVER: keeps even long function calls on a single line
        SqlFormatterConfig neverCfg = SqlFormatterConfig.defaults().setDialect("mysql");
        neverCfg.getStyle().getNewlines().setFunctionCallWrap(SelectColumnsMode.NEVER);
        SqlFormatterFacade neverFacade = new SqlFormatterFacade(neverCfg);
        String neverOut = neverFacade.formatSql(longSql).getFormattedText();
        assertTrue("Expected long COALESCE(...) to stay on one line in NEVER:\n" + neverOut,
            neverOut.contains("COALESCE(NULLIF(TRIM(u.name), ''), CONCAT(u.first_name, '-', u.last_name))"));
        assertIdempotent(neverFacade, longSql);

        // ALWAYS: wraps even short splittable function calls with comma-separated args
        String shortSql = "select u.id from t_user u where u.user_name like concat('%', #{keyword}, '%') order by u.id desc";
        SqlFormatterConfig alwaysCfg = SqlFormatterConfig.defaults().setDialect("mysql");
        alwaysCfg.getStyle().getNewlines().setFunctionCallWrap(SelectColumnsMode.ALWAYS);
        SqlFormatterFacade alwaysFacade = new SqlFormatterFacade(alwaysCfg);
        String alwaysOut = alwaysFacade.formatSql(shortSql).getFormattedText();
        assertTrue("Expected short CONCAT(...) to wrap in ALWAYS:\n" + alwaysOut,
            alwaysOut.contains("CONCAT(\n"));
        assertTrue("Expected args inside wrapped CONCAT(...) to break on commas:\n" + alwaysOut,
            alwaysOut.contains("'%',\n"));
        assertIdempotent(alwaysFacade, shortSql);
    }

    @Test
    public void testSelectAdaptiveAndFixedWidthWrapping() {
        String sql = "select u.id, u.user_name, u.email, u.status, u.created_at from t_user u";

        // Wide maxLineLength (120): stays on one line even when editor viewport is narrow (40)
        SqlFormatterConfig wideCfg = SqlFormatterConfig.defaults().setDialect("mysql");
        wideCfg.getStyle().setMaxLineLength(120);
        wideCfg.getStyle().getNewlines().setSelectColumns(SelectColumnsMode.AUTO);
        SqlFormatterFacade wideFacade = new SqlFormatterFacade(wideCfg);

        String wideOut = wideFacade.formatSql(sql, null, 40).getFormattedText();
        assertTrue("Expected SELECT list to stay on one line under maxLineLength=120:\n" + wideOut,
            wideOut.startsWith("SELECT u.id, u.user_name, u.email, u.status, u.created_at\nFROM"));

        // Narrow maxLineLength (40): wraps greedily even when editor viewport is wide (160) or selectMaxLineLength is 200
        SqlFormatterConfig narrowCfg = SqlFormatterConfig.defaults().setDialect("mysql");
        narrowCfg.getStyle().setMaxLineLength(40);
        narrowCfg.getStyle().getNewlines()
            .setSelectColumns(SelectColumnsMode.AUTO)
            .setSelectWidthMode(InsertWidthMode.FIXED)
            .setSelectMaxLineLength(200);
        SqlFormatterFacade narrowFacade = new SqlFormatterFacade(narrowCfg);

        String narrowOut = narrowFacade.formatSql(sql, null, 160).getFormattedText();
        assertEquals(
            "SELECT u.id, u.user_name, u.email,\n    u.status, u.created_at\nFROM t_user u",
            narrowOut
        );
        assertEquals(narrowOut, narrowFacade.formatSql(narrowOut, null, 160).getFormattedText());
    }

    @Test
    public void testSelectColumnsNeverAlwaysAutoModes() {
        String sql = "select a.id, a.train_no, a.container_owner_ship, a.container_type, a.update_time, a.create_id, a.box_id "
            + "from (select a.id, a.train_no, a.container_owner_ship from t_box a) t";

        // 1. NEVER: accumulates all SELECT fields on one line until FROM even under narrow maxLineLength
        SqlFormatterConfig neverCfg = SqlFormatterConfig.defaults().setDialect("mysql");
        neverCfg.getStyle().setMaxLineLength(30);
        neverCfg.getStyle().getNewlines()
            .setSelectColumns(SelectColumnsMode.NEVER)
            .setSelectWidthMode(InsertWidthMode.FIXED)
            .setSelectMaxLineLength(30);
        SqlFormatterFacade neverFacade = new SqlFormatterFacade(neverCfg);
        String neverOut = neverFacade.formatSql(sql).getFormattedText();
        assertEquals(
            "SELECT a.id, a.train_no, a.container_owner_ship, a.container_type, a.update_time, a.create_id, a.box_id\n"
                + "FROM (\n"
                + "    SELECT a.id, a.train_no, a.container_owner_ship\n"
                + "    FROM t_box a\n"
                + ") t",
            neverOut
        );
        assertIdempotent(neverFacade, neverOut);

        // 2. ALWAYS: every SELECT column is placed on its own line regardless of width
        SqlFormatterConfig alwaysCfg = SqlFormatterConfig.defaults().setDialect("mysql");
        alwaysCfg.getStyle().setMaxLineLength(200);
        alwaysCfg.getStyle().getNewlines().setSelectColumns(SelectColumnsMode.ALWAYS);
        SqlFormatterFacade alwaysFacade = new SqlFormatterFacade(alwaysCfg);
        String alwaysOut = alwaysFacade.formatSql("select a.id, a.train_no, a.box_id from t_box a").getFormattedText();
        assertEquals("SELECT a.id,\n    a.train_no,\n    a.box_id\nFROM t_box a", alwaysOut);
        assertIdempotent(alwaysFacade, alwaysOut);

        // 3. AUTO with alignAliases + BEFORE comma: multi-column lines pack greedily without misaligning AS
        SqlFormatterConfig autoAliasCfg = SqlFormatterConfig.defaults().setDialect("mysql");
        autoAliasCfg.getStyle().setMaxLineLength(45);
        autoAliasCfg.getStyle().getAlignment().setAliases(true);
        autoAliasCfg.getStyle().getNewlines()
            .setSelectColumns(SelectColumnsMode.AUTO)
            .setCommaPosition(CommaPosition.BEFORE);
        SqlFormatterFacade autoAliasFacade = new SqlFormatterFacade(autoAliasCfg);
        String aliasSql = "select a.id as id, a.train_no as trainNo, a.box_id as boxId from t_box a";
        String aliasOut = autoAliasFacade.formatSql(aliasSql).getFormattedText();
        assertEquals(
            "SELECT a.id AS id, a.train_no AS trainNo\n    , a.box_id AS boxId\nFROM t_box a",
            aliasOut
        );
        assertIdempotent(autoAliasFacade, aliasOut);
    }

    @Test
    public void testOnDuplicateKeyUpdateValuesFunctionFormatting() {
        SqlFormatterConfig cfg = SqlFormatterConfig.defaults().setDialect("mysql");
        cfg.getStyle().getNewlines().setInsertColumns(SelectColumnsMode.AUTO);
        SqlFormatterFacade facade = new SqlFormatterFacade(cfg);

        String sql = "insert into t_user (user_name, nick_name, email, status, update_time) "
            + "values (#{u.userName}, #{u.nickName}, #{u.email}, #{u.status}, now()) "
            + "on duplicate key update nick_name = values(nick_name), email = values(email), "
            + "status = ifnull(values(status), 1), update_time = now()";

        String expected = "INSERT INTO t_user (user_name, nick_name, email, status, update_time)\n"
            + "VALUES (#{u.userName}, #{u.nickName}, #{u.email}, #{u.status}, NOW())\n"
            + "ON DUPLICATE KEY UPDATE nick_name = VALUES(nick_name),\n"
            + "    email = VALUES(email),\n"
            + "    status = IFNULL(VALUES(status), 1),\n"
            + "    update_time = NOW()";

        String out = facade.formatSql(sql).getFormattedText();
        assertEquals(expected, out);
        assertIdempotent(facade, out);
    }

    @Test
    public void testInsertLongColumnsAndValuesGreedyConsistency() {
        SqlFormatterConfig cfg = SqlFormatterConfig.defaults().setDialect("mysql");
        cfg.getStyle().setMaxLineLength(100);
        cfg.getStyle().getNewlines().setInsertColumns(SelectColumnsMode.AUTO);
        SqlFormatterFacade facade = new SqlFormatterFacade(cfg);

        String sql = "INSERT INTO `t_order` ("
            + "order_no, user_id, merchant_id, product_title, total_amount, "
            + "discount_amount, pay_amount, pay_channel, order_status, receiver_name, "
            + "receiver_phone, receiver_address, remark, create_time, update_time"
            + ") VALUES ("
            + "#{orderNo}, #{userId}, #{merchantId}, #{productTitle}, #{totalAmount}, "
            + "#{discountAmount}, #{payAmount}, #{payChannel}, #{orderStatus}, #{receiverName}, "
            + "#{receiverPhone}, #{receiverAddress}, #{remark}, NOW(), NOW()"
            + ")";

        String out = facade.formatSql(sql).getFormattedText();
        // Column list must wrap greedily (multiple columns per line), matching VALUES behavior
        assertTrue("Column list should wrap greedily rather than 1 column per line:\n" + out,
            out.contains("order_no, user_id,"));
        assertTrue("Table name and '(' must have a space:\n" + out,
            out.contains("INSERT INTO `t_order` ("));
        for (String line : out.split("\n")) {
            assertTrue("Line exceeded 100 chars: " + line, line.length() <= 100);
        }
        assertIdempotent(facade, out);
    }

    @Test
    public void testInsertMultiRowsValuesAlignmentAndModes() {
        String sql = "INSERT INTO t_blog (title, content, age, money, create_time) "
            + "VALUES ('title-1', 'content-1', 18, 100.50, NOW()), "
            + "('title-2', 'content-2', 20, 200.00, NOW()), "
            + "('title-3', 'content-3', 25, 350.75, NOW())";

        // 1. AUTO mode: compact single-line tuples, VALUES on its own line, all tuples aligned at 1 indent level
        SqlFormatterConfig autoCfg = SqlFormatterConfig.defaults().setDialect("mysql");
        autoCfg.getStyle().setMaxLineLength(100);
        autoCfg.getStyle().getNewlines().setInsertColumns(SelectColumnsMode.AUTO);
        SqlFormatterFacade autoFacade = new SqlFormatterFacade(autoCfg);
        String autoOut = autoFacade.formatSql(sql).getFormattedText();
        String expectedAuto = ""
            + "INSERT INTO t_blog (title, content, age, money, create_time)\n"
            + "VALUES\n"
            + "    ('title-1', 'content-1', 18, 100.50, NOW()),\n"
            + "    ('title-2', 'content-2', 20, 200.00, NOW()),\n"
            + "    ('title-3', 'content-3', 25, 350.75, NOW())";
        assertEquals(expectedAuto, autoOut);
        assertIdempotent(autoFacade, autoOut);

        // 2. ALWAYS mode: VALUES on its own line, every tuple '(' and ')' aligned at 1 indent level, items at 2 levels
        SqlFormatterConfig alwaysCfg = SqlFormatterConfig.defaults().setDialect("mysql");
        alwaysCfg.getStyle().getNewlines().setInsertColumns(SelectColumnsMode.ALWAYS);
        SqlFormatterFacade alwaysFacade = new SqlFormatterFacade(alwaysCfg);
        String alwaysOut = alwaysFacade.formatSql(sql).getFormattedText();
        String expectedAlways = ""
            + "INSERT INTO t_blog (\n"
            + "    title,\n"
            + "    content,\n"
            + "    age,\n"
            + "    money,\n"
            + "    create_time\n"
            + ")\n"
            + "VALUES\n"
            + "    (\n"
            + "        'title-1',\n"
            + "        'content-1',\n"
            + "        18,\n"
            + "        100.50,\n"
            + "        NOW()\n"
            + "    ),\n"
            + "    (\n"
            + "        'title-2',\n"
            + "        'content-2',\n"
            + "        20,\n"
            + "        200.00,\n"
            + "        NOW()\n"
            + "    ),\n"
            + "    (\n"
            + "        'title-3',\n"
            + "        'content-3',\n"
            + "        25,\n"
            + "        350.75,\n"
            + "        NOW()\n"
            + "    )";
        assertEquals(expectedAlways, alwaysOut);
        assertIdempotent(alwaysFacade, alwaysOut);
    }

    @Test
    public void testMysqlCaseWhenFormattingAutoLinkedAlwaysAndNever() {
        String sql = "SELECT u.user_id, u.region, "
            + "CASE u.vip_level WHEN 1 THEN 'Bronze' WHEN 2 THEN 'Silver' WHEN 3 THEN 'Gold' ELSE 'Normal' END AS vip_title, "
            + "CASE WHEN o.total_amount >= 1000 AND u.is_active = 1 THEN "
            + "CASE WHEN o.discount_rate > 0.2 THEN 'High_Value_Discounted' "
            + "WHEN o.discount_rate > 0 AND o.discount_rate <= 0.2 THEN 'High_Value_Normal' "
            + "ELSE 'High_Value_FullPrice' END "
            + "WHEN o.total_amount >= 500 OR (u.vip_level >= 2 AND o.order_count > 5) THEN 'Mid_Value' "
            + "ELSE 'Low_Value' END AS customer_segment, "
            + "SUM(CASE WHEN o.status IN ('PAID', 'COMPLETED') AND o.refund_amount = 0 "
            + "THEN o.total_amount * (1 - COALESCE(o.discount_rate, 0)) "
            + "WHEN o.status = 'PARTIAL_REFUND' THEN o.total_amount - o.refund_amount "
            + "ELSE 0 END) AS net_revenue "
            + "FROM users u LEFT JOIN orders o ON u.user_id = o.user_id AND o.created_at >= '2026-01-01' "
            + "WHERE o.order_type = CASE WHEN u.region IN ('CN', 'SG', 'JP') THEN 'APAC_DIRECT' ELSE 'GLOBAL_STANDARD' END "
            + "GROUP BY u.user_id, u.region, CASE WHEN o.total_amount >= 1000 THEN 'Tier1' ELSE 'Tier2' END "
            + "HAVING SUM(CASE WHEN o.status = 'COMPLETED' THEN 1 ELSE 0 END) >= 3 "
            + "ORDER BY CASE WHEN customer_segment LIKE 'High_Value%' THEN 1 "
            + "WHEN customer_segment = 'Mid_Value' THEN 2 ELSE 3 END ASC, net_revenue DESC;";

        SqlFormatterConfig autoCfg = SqlFormatterConfig.defaults().setDialect("mysql");
        autoCfg.getStyle().setMaxLineLength(100);
        autoCfg.getStyle().getNewlines()
            .setSelectColumns(SelectColumnsMode.ALWAYS)
            .setJoinOnNewLine(true)
            .setCaseWhenWrap(SelectColumnsMode.AUTO);
        SqlFormatterFacade autoFacade = new SqlFormatterFacade(autoCfg);
        String autoOut = autoFacade.formatSql(sql).getFormattedText();

        String expectedAuto = ""
            + "SELECT u.user_id,\n"
            + "    u.region,\n"
            + "    CASE u.vip_level\n"
            + "        WHEN 1 THEN 'Bronze'\n"
            + "        WHEN 2 THEN 'Silver'\n"
            + "        WHEN 3 THEN 'Gold'\n"
            + "        ELSE 'Normal'\n"
            + "    END AS vip_title,\n"
            + "    CASE\n"
            + "        WHEN o.total_amount >= 1000 AND u.is_active = 1 THEN\n"
            + "            CASE\n"
            + "                WHEN o.discount_rate > 0.2 THEN 'High_Value_Discounted'\n"
            + "                WHEN o.discount_rate > 0 AND o.discount_rate <= 0.2 THEN 'High_Value_Normal'\n"
            + "                ELSE 'High_Value_FullPrice'\n"
            + "            END\n"
            + "        WHEN o.total_amount >= 500 OR (u.vip_level >= 2 AND o.order_count > 5) THEN 'Mid_Value'\n"
            + "        ELSE 'Low_Value'\n"
            + "    END AS customer_segment,\n"
            + "    SUM(\n"
            + "        CASE\n"
            + "            WHEN o.status IN ('PAID', 'COMPLETED') AND o.refund_amount = 0\n"
            + "                THEN o.total_amount * (1 - COALESCE(o.discount_rate, 0))\n"
            + "            WHEN o.status = 'PARTIAL_REFUND'\n"
            + "                THEN o.total_amount - o.refund_amount\n"
            + "            ELSE 0\n"
            + "        END\n"
            + "    ) AS net_revenue\n"
            + "FROM users u\n"
            + "LEFT JOIN orders o\n"
            + "ON u.user_id = o.user_id\n"
            + "    AND o.created_at >= '2026-01-01'\n"
            + "WHERE o.order_type = CASE\n"
            + "        WHEN u.region IN ('CN', 'SG', 'JP') THEN 'APAC_DIRECT'\n"
            + "        ELSE 'GLOBAL_STANDARD'\n"
            + "    END\n"
            + "GROUP BY u.user_id,\n"
            + "    u.region,\n"
            + "    CASE\n"
            + "        WHEN o.total_amount >= 1000 THEN 'Tier1'\n"
            + "        ELSE 'Tier2'\n"
            + "    END\n"
            + "HAVING SUM(\n"
            + "    CASE\n"
            + "        WHEN o.status = 'COMPLETED' THEN 1\n"
            + "        ELSE 0\n"
            + "    END\n"
            + ") >= 3\n"
            + "ORDER BY CASE\n"
            + "        WHEN customer_segment LIKE 'High_Value%' THEN 1\n"
            + "        WHEN customer_segment = 'Mid_Value' THEN 2\n"
            + "        ELSE 3\n"
            + "    END ASC,\n"
            + "    net_revenue DESC;";
        assertEquals(expectedAuto, autoOut);
        assertIdempotent(autoFacade, autoOut);

        // Long WHEN condition must NOT be split at AND/OR inside WHEN line
        String longWhenSql = "SELECT CASE WHEN o.total_amount >= 100000 AND o.discount_rate <= 0.15 AND u.is_active = 1 "
            + "AND u.region IN ('CN', 'SG', 'JP') THEN 'VIP' ELSE 'NORMAL' END AS tag FROM orders o";
        String longWhenOut = autoFacade.formatSql(longWhenSql).getFormattedText();
        assertTrue("Long WHEN condition should stay intact on one line:\n" + longWhenOut,
            longWhenOut.contains("        WHEN o.total_amount >= 100000 AND o.discount_rate <= 0.15 AND u.is_active = 1 AND u.region IN ('CN', 'SG', 'JP')\n"
                + "            THEN 'VIP'"));
        assertIdempotent(autoFacade, longWhenOut);

        // ALWAYS mode: every plain THEN wraps onto its own indented line
        SqlFormatterConfig alwaysCfg = SqlFormatterConfig.defaults().setDialect("mysql");
        alwaysCfg.getStyle().setMaxLineLength(120);
        alwaysCfg.getStyle().getNewlines().setCaseWhenWrap(SelectColumnsMode.ALWAYS);
        SqlFormatterFacade alwaysFacade = new SqlFormatterFacade(alwaysCfg);
        String alwaysOut = alwaysFacade.formatSql(
            "SELECT CASE u.vip_level WHEN 1 THEN 'Bronze' ELSE 'Normal' END AS vip_title FROM users u"
        ).getFormattedText();
        assertTrue("ALWAYS mode should break before THEN:\n" + alwaysOut,
            alwaysOut.contains("        WHEN 1\n            THEN 'Bronze'\n        ELSE 'Normal'\n    END AS vip_title"));
        assertIdempotent(alwaysFacade, alwaysOut);

        // NEVER mode: keeps legacy behavior without expanding CASE block
        SqlFormatterConfig neverCfg = SqlFormatterConfig.defaults().setDialect("mysql");
        neverCfg.getStyle().setMaxLineLength(120);
        neverCfg.getStyle().getNewlines().setCaseWhenWrap(SelectColumnsMode.NEVER);
        SqlFormatterFacade neverFacade = new SqlFormatterFacade(neverCfg);
        String neverOut = neverFacade.formatSql(
            "SELECT CASE u.vip_level WHEN 1 THEN 'Bronze' ELSE 'Normal' END AS vip_title FROM users u"
        ).getFormattedText();
        assertTrue("NEVER mode should keep short CASE inline:\n" + neverOut,
            neverOut.contains("CASE u.vip_level WHEN 1 THEN 'Bronze' ELSE 'Normal' END AS vip_title"));
        assertIdempotent(neverFacade, neverOut);
    }

    @Test
    public void testSelectColumnsAfterCaseWhenWrapInAutoAlwaysAndBeforeCommaModes() {
        String sql = "SELECT tp.epc AS epc, mat.tag_uid AS tid, "
            + "CASE WHEN tp.avail_qty > 0 THEN 'AVAILABLE' ELSE 'OCCUPIED' END AS status, "
            + "s.sku_code AS skuCode, s.barcode AS barcode, s.sku_name AS skuName, s.sku_spec AS spec, "
            + "fl.workshop_no AS workshopNo, IFNULL(fl.workshop_name, 'DEFAULT') AS workshopName, "
            + "IFNULL(NULLIF(mat.last_location_no, ''), 'UNASSIGNED') AS locationCode, "
            + "TRIM(CONCAT_WS(' - ', NULLIF(fl.workshop_name, ''), "
            + "NULLIF(IFNULL(NULLIF(mat.last_location_no, ''), fl.location_no), ''))) AS fullLocationPath, "
            + "tp.last_report_time AS regTime "
            + "FROM mrc_tag_position tp";

        // 1. selectColumns=AUTO + caseWhenWrap=AUTO (STANDARD default):
        //    CASE aligns on its own line, and columns after END wrap cleanly within maxLineLength.
        SqlFormatterConfig autoCfg = SqlFormatterConfig.defaults().setDialect("mysql");
        autoCfg.getStyle().setMaxLineLength(100);
        autoCfg.getStyle().getNewlines()
            .setSelectColumns(SelectColumnsMode.AUTO)
            .setCaseWhenWrap(SelectColumnsMode.AUTO);
        SqlFormatterFacade autoFacade = new SqlFormatterFacade(autoCfg);
        String autoOut = autoFacade.formatSql(sql).getFormattedText();
        String expectedAuto = ""
            + "SELECT tp.epc AS epc, mat.tag_uid AS tid,\n"
            + "    CASE\n"
            + "        WHEN tp.avail_qty > 0 THEN 'AVAILABLE'\n"
            + "        ELSE 'OCCUPIED'\n"
            + "    END AS status,\n"
            + "    s.sku_code AS skuCode, s.barcode AS barcode, s.sku_name AS skuName, s.sku_spec AS spec,\n"
            + "    fl.workshop_no AS workshopNo, IFNULL(fl.workshop_name, 'DEFAULT') AS workshopName,\n"
            + "    IFNULL(NULLIF(mat.last_location_no, ''), 'UNASSIGNED') AS locationCode, TRIM(\n"
            + "        CONCAT_WS(\n"
            + "            ' - ',\n"
            + "            NULLIF(fl.workshop_name, ''),\n"
            + "            NULLIF(IFNULL(NULLIF(mat.last_location_no, ''), fl.location_no), '')\n"
            + "        )\n"
            + "    ) AS fullLocationPath, tp.last_report_time AS regTime\n"
            + "FROM mrc_tag_position tp";
        assertEquals(expectedAuto, autoOut);
        for (String line : autoOut.split("\n")) {
            assertTrue("Line exceeded maxLineLength=100: " + line, line.length() <= 100);
        }
        assertIdempotent(autoFacade, autoOut);

        // 2. selectColumns=AUTO + caseWhenWrap=ALWAYS: THEN breaks and columns after END still wrap.
        SqlFormatterConfig alwaysCaseCfg = SqlFormatterConfig.defaults().setDialect("mysql");
        alwaysCaseCfg.getStyle().setMaxLineLength(100);
        alwaysCaseCfg.getStyle().getNewlines()
            .setSelectColumns(SelectColumnsMode.AUTO)
            .setCaseWhenWrap(SelectColumnsMode.ALWAYS);
        SqlFormatterFacade alwaysCaseFacade = new SqlFormatterFacade(alwaysCaseCfg);
        String alwaysCaseOut = alwaysCaseFacade.formatSql(sql).getFormattedText();
        assertTrue("Expected THEN on its own indented line:\n" + alwaysCaseOut,
            alwaysCaseOut.contains("        WHEN tp.avail_qty > 0\n            THEN 'AVAILABLE'"));
        assertTrue("Expected columns after END to break and wrap:\n" + alwaysCaseOut,
            alwaysCaseOut.contains("    END AS status,\n    s.sku_code AS skuCode,"));
        for (String line : alwaysCaseOut.split("\n")) {
            assertTrue("Line exceeded maxLineLength=100 in caseWhenWrap=ALWAYS: " + line, line.length() <= 100);
        }
        assertIdempotent(alwaysCaseFacade, alwaysCaseOut);

        // 3. selectColumns=AUTO + commaPosition=BEFORE: leading commas align at CASE and after END.
        String shortSql = "SELECT tp.epc AS epc, mat.tag_uid AS tid, "
            + "CASE WHEN tp.avail_qty > 0 THEN 'AVAILABLE' ELSE 'OCCUPIED' END AS status, "
            + "s.sku_code AS skuCode, s.barcode AS barcode, s.sku_name AS skuName, s.sku_spec AS spec, "
            + "fl.workshop_no AS workshopNo "
            + "FROM mrc_tag_position tp";
        SqlFormatterConfig beforeCommaCfg = SqlFormatterConfig.defaults().setDialect("mysql");
        beforeCommaCfg.getStyle().setMaxLineLength(100);
        beforeCommaCfg.getStyle().getNewlines()
            .setSelectColumns(SelectColumnsMode.AUTO)
            .setCommaPosition(CommaPosition.BEFORE)
            .setCaseWhenWrap(SelectColumnsMode.AUTO);
        SqlFormatterFacade beforeCommaFacade = new SqlFormatterFacade(beforeCommaCfg);
        String beforeCommaOut = beforeCommaFacade.formatSql(shortSql).getFormattedText();
        String expectedBeforeComma = ""
            + "SELECT tp.epc AS epc, mat.tag_uid AS tid\n"
            + "    , CASE\n"
            + "        WHEN tp.avail_qty > 0 THEN 'AVAILABLE'\n"
            + "        ELSE 'OCCUPIED'\n"
            + "    END AS status\n"
            + "    , s.sku_code AS skuCode, s.barcode AS barcode, s.sku_name AS skuName, s.sku_spec AS spec\n"
            + "    , fl.workshop_no AS workshopNo\n"
            + "FROM mrc_tag_position tp";
        assertEquals(expectedBeforeComma, beforeCommaOut);
        assertIdempotent(beforeCommaFacade, beforeCommaOut);

        // 4. selectColumns=NEVER + caseWhenWrap=AUTO: respects NEVER without forcing SELECT comma breaks.
        SqlFormatterConfig neverSelectCfg = SqlFormatterConfig.defaults().setDialect("mysql");
        neverSelectCfg.getStyle().setMaxLineLength(50);
        neverSelectCfg.getStyle().getNewlines()
            .setSelectColumns(SelectColumnsMode.NEVER)
            .setCaseWhenWrap(SelectColumnsMode.AUTO);
        SqlFormatterFacade neverSelectFacade = new SqlFormatterFacade(neverSelectCfg);
        String neverSelectOut = neverSelectFacade.formatSql(
            "SELECT a, b, CASE WHEN x > 0 THEN 1 ELSE 0 END AS c, d, e FROM t"
        ).getFormattedText();
        assertEquals(
            "SELECT a, b, CASE\n        WHEN x > 0 THEN 1\n        ELSE 0\n    END AS c, d, e\nFROM t",
            neverSelectOut
        );
        assertIdempotent(neverSelectFacade, neverSelectOut);

        // 5. Nested CASE inside WHEN keeps inner END protected while outer END releases normal wrapping.
        SqlFormatterConfig nestedCfg = SqlFormatterConfig.defaults().setDialect("mysql");
        nestedCfg.getStyle().setMaxLineLength(60);
        nestedCfg.getStyle().getNewlines()
            .setSelectColumns(SelectColumnsMode.AUTO)
            .setCaseWhenWrap(SelectColumnsMode.AUTO);
        SqlFormatterFacade nestedFacade = new SqlFormatterFacade(nestedCfg);
        String nestedSql = "SELECT CASE WHEN CASE WHEN x = 1 THEN 'A' ELSE 'B' END = 'A' "
            + "AND y = 2 AND z = 3 AND w = 4 THEN 'OK' ELSE 'NO' END AS res, "
            + "col_one AS c1, col_two AS c2, col_three AS c3, col_four AS c4 FROM t";
        String nestedOut = nestedFacade.formatSql(nestedSql).getFormattedText();
        assertTrue("Inner END inside outer WHEN must not split at AND:\n" + nestedOut,
            nestedOut.contains("        END = 'A' AND y = 2 AND z = 3 AND w = 4 THEN 'OK'"));
        assertTrue("Columns after outer END must wrap within maxLineLength:\n" + nestedOut,
            nestedOut.contains("    END AS res,\n    col_one AS c1, col_two AS c2, col_three AS c3,\n    col_four AS c4"));
        assertIdempotent(nestedFacade, nestedOut);

        // 6. Long arithmetic expression after outer END (without comma) wraps cleanly instead of overflowing.
        SqlFormatterConfig exprCfg = SqlFormatterConfig.defaults().setDialect("mysql");
        exprCfg.getStyle().setMaxLineLength(60);
        exprCfg.getStyle().getNewlines()
            .setSelectColumns(SelectColumnsMode.ALWAYS)
            .setCaseWhenWrap(SelectColumnsMode.AUTO);
        SqlFormatterFacade exprFacade = new SqlFormatterFacade(exprCfg);
        String exprOut = exprFacade.formatSql(
            "SELECT CASE WHEN a = 1 THEN 1 ELSE 0 END + col_one + col_two + col_three + col_four + col_five AS total FROM t"
        ).getFormattedText();
        assertTrue("Long expression after outer END should wrap at '+':\n" + exprOut,
            exprOut.contains("    END + col_one + col_two + col_three + col_four\n    + col_five AS total"));
        assertIdempotent(exprFacade, exprOut);
    }
}
