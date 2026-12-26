package com.baomidou.plugin.idea.mybatisx.sqlconvert;

import com.baomidou.plugin.idea.mybatisx.format.dialect.BuiltInDialects;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlDialect;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.SqlCompletionContext;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.SqlCompletionContext.Kind;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.SqlCompletionContextAnalyzer;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Pure JUnit tests covering {@link SqlCompletionContextAnalyzer} across all common SQL
 * editing contexts (table/schema/column/alias/CTE/INSERT/CAST/ORDER BY/suppression/multi-stmt).
 */
public class SqlCompletionContextAnalyzerTest {

    private static final SqlDialect MYSQL = BuiltInDialects.find("mysql");
    private static final SqlDialect PG = BuiltInDialects.find("postgresql");

    private static SqlCompletionContext analyzeAtPipe(String sqlWithPipe, SqlDialect dialect) {
        int caret = sqlWithPipe.indexOf('|');
        assertTrue("Test SQL must contain '|'", caret >= 0);
        String sql = sqlWithPipe.substring(0, caret) + sqlWithPipe.substring(caret + 1);
        return SqlCompletionContextAnalyzer.analyze(sql, caret, dialect);
    }

    @Test
    public void testFromTablePrefixLikeScreenshot() {
        SqlCompletionContext ctx = analyzeAtPipe(
            "SELECT *\nFROM mrc_|\nWHERE id = 1",
            MYSQL
        );
        assertEquals(Kind.TABLE_OR_SCHEMA, ctx.kind());
        assertEquals("mrc_", ctx.prefix());
        assertNull(ctx.qualifier());
        assertTrue("In-progress table token mrc_ should be excluded from tableRefs", ctx.tableRefs().isEmpty());
    }

    @Test
    public void testQualifiedTableAfterSchemaDot() {
        SqlCompletionContext ctx = analyzeAtPipe(
            "SELECT * FROM test_f1_ftw.mrc_| WHERE id = 1",
            MYSQL
        );
        assertEquals(Kind.QUALIFIED_TABLE, ctx.kind());
        assertEquals("test_f1_ftw", ctx.qualifier());
        assertEquals("mrc_", ctx.prefix());
        assertEquals("test_f1_ftw", ctx.effectiveSchemaQualifier());
    }

    @Test
    public void testQualifiedTableEmptyPrefixAfterDot() {
        SqlCompletionContext ctx = analyzeAtPipe(
            "SELECT * FROM test_f1_ftw.|",
            MYSQL
        );
        assertEquals(Kind.QUALIFIED_TABLE, ctx.kind());
        assertEquals("test_f1_ftw", ctx.qualifier());
        assertEquals("", ctx.prefix());
    }

    @Test
    public void testSelectListSeesTablesDefinedBelow() {
        SqlCompletionContext ctx = analyzeAtPipe(
            "SELECT |\nFROM mrc_tag_position tp\nLEFT JOIN ftw_factory fl ON tp.loc_no = fl.location_no",
            MYSQL
        );
        assertEquals(Kind.COLUMN_OR_EXPR, ctx.kind());
        assertTrue(ctx.inSelectList());
        assertEquals(2, ctx.tableRefs().size());
        assertEquals("mrc_tag_position", ctx.tableRefs().get(0).tableName());
        assertEquals("tp", ctx.tableRefs().get(0).alias());
        assertEquals("ftw_factory", ctx.tableRefs().get(1).tableName());
        assertEquals("fl", ctx.tableRefs().get(1).alias());
    }

    @Test
    public void testQualifiedColumnWithAliasInSelectAndJoinOn() {
        SqlCompletionContext selectCtx = analyzeAtPipe(
            "SELECT tp.| FROM mrc_tag_position tp",
            MYSQL
        );
        assertEquals(Kind.QUALIFIED_COLUMN, selectCtx.kind());
        assertEquals("tp", selectCtx.qualifier());
        assertEquals("", selectCtx.prefix());
        assertEquals(1, selectCtx.tableRefs().size());

        SqlCompletionContext joinOnCtx = analyzeAtPipe(
            "SELECT * FROM mrc_tag_position tp LEFT JOIN ftw_factory fl ON tp.loc_no = fl.loc|",
            MYSQL
        );
        assertEquals(Kind.QUALIFIED_COLUMN, joinOnCtx.kind());
        assertEquals("fl", joinOnCtx.qualifier());
        assertEquals("loc", joinOnCtx.prefix());
        assertEquals(2, joinOnCtx.tableRefs().size());
    }

    @Test
    public void testAliasDoesNotCaptureClauseKeywordWhere() {
        SqlCompletionContext ctx = analyzeAtPipe(
            "SELECT * FROM mrc_tag_position\nWHERE |",
            MYSQL
        );
        assertEquals(Kind.COLUMN_OR_EXPR, ctx.kind());
        assertEquals(1, ctx.tableRefs().size());
        assertNull(ctx.tableRefs().get(0).alias());
    }

    @Test
    public void testThreePartQualifiedColumn() {
        SqlCompletionContext ctx = analyzeAtPipe(
            "SELECT test_f1_ftw.mrc_tag_position.| FROM test_f1_ftw.mrc_tag_position",
            MYSQL
        );
        assertEquals(Kind.QUALIFIED_COLUMN, ctx.kind());
        assertEquals("test_f1_ftw", ctx.secondQualifier());
        assertEquals("mrc_tag_position", ctx.qualifier());
    }

    @Test
    public void testInsertColumnsContext() {
        SqlCompletionContext ctx = analyzeAtPipe(
            "INSERT INTO t_user (id, na|)",
            MYSQL
        );
        assertEquals(Kind.INSERT_COLUMNS, ctx.kind());
        assertEquals("t_user", ctx.targetTable());
        assertEquals("na", ctx.prefix());
    }

    @Test
    public void testUpdateSetClause() {
        SqlCompletionContext ctx = analyzeAtPipe(
            "UPDATE t_user u SET |",
            MYSQL
        );
        assertEquals(Kind.COLUMN_OR_EXPR, ctx.kind());
        assertTrue(ctx.inSetClause());
        assertEquals(1, ctx.tableRefs().size());
        assertEquals("t_user", ctx.tableRefs().get(0).tableName());
        assertEquals("u", ctx.tableRefs().get(0).alias());
    }

    @Test
    public void testCastDataTypeContext() {
        SqlCompletionContext ctx = analyzeAtPipe(
            "SELECT CAST(id AS var|) FROM t_user",
            MYSQL
        );
        assertEquals(Kind.DATA_TYPE, ctx.kind());
        assertEquals("var", ctx.prefix());
    }

    @Test
    public void testAfterTableRefAndAfterValueAndOrderBy() {
        SqlCompletionContext afterTable = analyzeAtPipe(
            "SELECT * FROM t_user u wh|",
            MYSQL
        );
        assertEquals(Kind.AFTER_TABLE_REF, afterTable.kind());
        assertEquals("wh", afterTable.prefix());

        SqlCompletionContext afterValue = analyzeAtPipe(
            "SELECT * FROM t_user WHERE id = 1 |",
            MYSQL
        );
        assertEquals(Kind.AFTER_VALUE_OR_COLUMN, afterValue.kind());

        SqlCompletionContext orderByItem = analyzeAtPipe(
            "SELECT * FROM t_user ORDER BY id |",
            MYSQL
        );
        assertEquals(Kind.AFTER_ORDER_BY_ITEM, orderByItem.kind());

        SqlCompletionContext afterDesc = analyzeAtPipe(
            "SELECT * FROM t_user ORDER BY id DESC |",
            MYSQL
        );
        assertFalse("DESC inside ORDER BY must not be treated as DESCRIBE table", afterDesc.kind() == Kind.TABLE_OR_SCHEMA);
    }

    @Test
    public void testKeywordOnlyLeaders() {
        assertEquals("LEFT", analyzeAtPipe("SELECT * FROM t_user LEFT |", MYSQL).previousKeyword());
        assertEquals(Kind.KEYWORD_ONLY, analyzeAtPipe("SELECT * FROM t_user LEFT |", MYSQL).kind());
        assertEquals("GROUP", analyzeAtPipe("SELECT * FROM t_user GROUP |", MYSQL).previousKeyword());
        assertEquals("IS NOT", analyzeAtPipe("SELECT * FROM t_user WHERE id IS NOT |", MYSQL).previousKeyword());
        assertEquals("INSERT", analyzeAtPipe("INSERT |", MYSQL).previousKeyword());
        assertEquals("DELETE", analyzeAtPipe("DELETE |", MYSQL).previousKeyword());
    }

    @Test
    public void testCteColumnsAndAliasResolution() {
        SqlCompletionContext ctx = analyzeAtPipe(
            "WITH active_users AS (SELECT u.id, u.user_name AS uname FROM t_user u WHERE u.status = 1) "
                + "SELECT au.| FROM active_users au",
            PG
        );
        assertEquals(Kind.QUALIFIED_COLUMN, ctx.kind());
        assertEquals("au", ctx.qualifier());
        assertEquals(1, ctx.cteDefs().size());
        assertEquals("active_users", ctx.cteDefs().get(0).name());
        assertEquals(2, ctx.cteDefs().get(0).columns().size());
        assertEquals("id", ctx.cteDefs().get(0).columns().get(0));
        assertEquals("uname", ctx.cteDefs().get(0).columns().get(1));
    }

    @Test
    public void testQuotedBacktickPrefix() {
        SqlCompletionContext ctx = analyzeAtPipe(
            "SELECT * FROM `mrc_|",
            MYSQL
        );
        assertEquals(Kind.TABLE_OR_SCHEMA, ctx.kind());
        assertEquals('`', ctx.quoteChar());
        assertEquals("mrc_", ctx.prefix());
    }

    @Test
    public void testMultiStatementIsolation() {
        SqlCompletionContext ctx = analyzeAtPipe(
            "SELECT * FROM t_alpha a; SELECT | FROM t_beta b",
            MYSQL
        );
        assertEquals(Kind.COLUMN_OR_EXPR, ctx.kind());
        assertEquals(1, ctx.tableRefs().size());
        assertEquals("t_beta", ctx.tableRefs().get(0).tableName());
        assertEquals("b", ctx.tableRefs().get(0).alias());
    }

    @Test
    public void testCommaSeparatedFromList() {
        SqlCompletionContext ctx = analyzeAtPipe(
            "SELECT * FROM t_a a, |",
            MYSQL
        );
        assertEquals(Kind.TABLE_OR_SCHEMA, ctx.kind());
        assertEquals(1, ctx.tableRefs().size());
        assertEquals("t_a", ctx.tableRefs().get(0).tableName());
    }

    @Test
    public void testSuppressionInsideStringCommentAndPlaceholder() {
        assertTrue(analyzeAtPipe("SELECT * FROM t WHERE name = 'abc|'", MYSQL).isSuppressed());
        assertTrue(analyzeAtPipe("SELECT * FROM t WHERE name = 'abc|", MYSQL).isSuppressed());
        assertFalse(analyzeAtPipe("SELECT * FROM t WHERE name = 'abc' |", MYSQL).isSuppressed());
        assertTrue(analyzeAtPipe("SELECT * FROM t -- comment mrc_|", MYSQL).isSuppressed());
        assertFalse(analyzeAtPipe("SELECT * FROM t -- comment\nWHERE |", MYSQL).isSuppressed());
        assertTrue(analyzeAtPipe("SELECT * FROM t /* block | */", MYSQL).isSuppressed());
        assertTrue(analyzeAtPipe("SELECT * FROM t WHERE id = #{us|}", MYSQL).isSuppressed());
    }

    @Test
    public void testDerivedTableJoinColumns() {
        SqlCompletionContext ctx = analyzeAtPipe(
            "UPDATE t_detail d JOIN (SELECT #{item.id} AS id, #{item.detailQty} AS detail_qty) v "
                + "ON d.id = v.id SET d.detail_qty = v.det|",
            MYSQL
        );
        assertEquals(Kind.QUALIFIED_COLUMN, ctx.kind());
        assertEquals("v", ctx.qualifier());
        assertEquals("det", ctx.prefix());
        assertEquals(1, ctx.cteDefs().size());
        assertEquals("v", ctx.cteDefs().get(0).name());
        assertEquals(2, ctx.cteDefs().get(0).columns().size());
        assertEquals("id", ctx.cteDefs().get(0).columns().get(0));
        assertEquals("detail_qty", ctx.cteDefs().get(0).columns().get(1));
        assertTrue(ctx.tableRefs().stream().anyMatch(r -> "v".equals(r.tableName())));
    }

    @Test
    public void testDerivedTableFromWithAsAndKeywordAlias() {
        SqlCompletionContext ctx = analyzeAtPipe(
            "SELECT t.| FROM (SELECT #{id} AS id, #{status} AS status, #{type} AS type) AS t",
            MYSQL
        );
        assertEquals(Kind.QUALIFIED_COLUMN, ctx.kind());
        assertEquals("t", ctx.qualifier());
        assertEquals(1, ctx.cteDefs().size());
        assertEquals("t", ctx.cteDefs().get(0).name());
        assertEquals(3, ctx.cteDefs().get(0).columns().size());
        assertEquals("id", ctx.cteDefs().get(0).columns().get(0));
        assertEquals("status", ctx.cteDefs().get(0).columns().get(1));
        assertEquals("type", ctx.cteDefs().get(0).columns().get(2));
    }

    @Test
    public void testDerivedTableUnionAllUsesFirstSelect() {
        SqlCompletionContext ctx = analyzeAtPipe(
            "SELECT v.| FROM (SELECT 1 AS id, 'a' AS detail_qty UNION ALL SELECT 2 AS other_id, 'b' AS other_qty) v",
            MYSQL
        );
        assertEquals(Kind.QUALIFIED_COLUMN, ctx.kind());
        assertEquals("v", ctx.qualifier());
        assertEquals(1, ctx.cteDefs().size());
        assertEquals(2, ctx.cteDefs().get(0).columns().size());
        assertEquals("id", ctx.cteDefs().get(0).columns().get(0));
        assertEquals("detail_qty", ctx.cteDefs().get(0).columns().get(1));
    }

    @Test
    public void testEmptyStatementStart() {
        SqlCompletionContext ctx = analyzeAtPipe("|", MYSQL);
        assertNotNull(ctx);
        assertEquals(Kind.STATEMENT_START, ctx.kind());
        assertEquals("", ctx.prefix());
    }
}
