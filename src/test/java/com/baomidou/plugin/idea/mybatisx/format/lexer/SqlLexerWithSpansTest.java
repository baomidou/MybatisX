package com.baomidou.plugin.idea.mybatisx.format.lexer;

import com.baomidou.plugin.idea.mybatisx.format.config.CustomDialectConfig;
import com.baomidou.plugin.idea.mybatisx.format.dialect.BuiltInDialects;
import com.baomidou.plugin.idea.mybatisx.format.dialect.DialectRegistry;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlDialect;
import com.baomidou.plugin.idea.mybatisx.format.lexer.SqlLexer.TokenSpan;
import org.junit.Test;

import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Unit tests verifying {@link SqlLexer#tokenizeWithSpans(CharSequence, SqlDialect)}.
 */
public class SqlLexerWithSpansTest {

    private final SqlLexer lexer = new SqlLexer();

    @Test
    public void spansCoverInputContiguouslyWithoutGaps() {
        String sql = """
            -- single line comment
            /* multi-line
               comment */
            SELECT
                u.id,
                `user_name` AS display_name,
                COALESCE(u.nick, 'guest') AS nick,
                CAST(u.age AS VARCHAR) AS age_text
            FROM t_user u
            WHERE u.status = 1
              AND u.score &lt;= 99.5
              AND u.id = #{userId,jdbcType=NUMERIC}
            ORDER BY ${orderBy};
            """;

        List<TokenSpan> spans = lexer.tokenizeWithSpans(sql, BuiltInDialects.find("mysql"));
        assertFalse(spans.isEmpty());
        assertContiguousAndExact(sql, spans);

        assertEquals(SqlTokenType.LINE_COMMENT, findSpan(sql, spans, "-- single line comment").type());
        assertEquals(SqlTokenType.BLOCK_COMMENT, findSpan(sql, spans, "/* multi-line\n   comment */").type());
        assertEquals(SqlTokenType.KEYWORD, findSpan(sql, spans, "SELECT").type());
        assertEquals(SqlTokenType.QUOTED_IDENTIFIER, findSpan(sql, spans, "`user_name`").type());
        assertEquals(SqlTokenType.FUNCTION, findSpan(sql, spans, "COALESCE").type());
        assertEquals(SqlTokenType.STRING_LITERAL, findSpan(sql, spans, "'guest'").type());
        assertEquals(SqlTokenType.DATA_TYPE, findSpan(sql, spans, "VARCHAR").type());
        assertEquals(SqlTokenType.NUMBER_LITERAL, findSpan(sql, spans, "99.5").type());
        assertEquals(SqlTokenType.OPERATOR, findSpan(sql, spans, "&lt;=").type());
        assertEquals(SqlTokenType.MYBATIS_PLACEHOLDER, findSpan(sql, spans, "#{userId,jdbcType=NUMERIC}").type());
        assertEquals(SqlTokenType.MYBATIS_PLACEHOLDER, findSpan(sql, spans, "${orderBy}").type());
        assertEquals(SqlTokenType.IDENTIFIER, findSpan(sql, spans, "display_name").type());
    }

    @Test
    public void respectsDialectSpecificCommentsAndQuotes() {
        String mysqlSql = "# hash comment\nSELECT `col` FROM t";
        List<TokenSpan> mysqlSpans = lexer.tokenizeWithSpans(mysqlSql, BuiltInDialects.find("mysql"));
        assertContiguousAndExact(mysqlSql, mysqlSpans);
        assertEquals(SqlTokenType.LINE_COMMENT, findSpan(mysqlSql, mysqlSpans, "# hash comment").type());
        assertEquals(SqlTokenType.QUOTED_IDENTIFIER, findSpan(mysqlSql, mysqlSpans, "`col`").type());

        String pgSql = "SELECT \"col\", $$body$$ FROM t WHERE a::text = 'x'";
        List<TokenSpan> pgSpans = lexer.tokenizeWithSpans(pgSql, BuiltInDialects.find("postgresql"));
        assertContiguousAndExact(pgSql, pgSpans);
        assertEquals(SqlTokenType.QUOTED_IDENTIFIER, findSpan(pgSql, pgSpans, "\"col\"").type());
        assertEquals(SqlTokenType.STRING_LITERAL, findSpan(pgSql, pgSpans, "$$body$$").type());
        assertEquals(SqlTokenType.OPERATOR, findSpan(pgSql, pgSpans, "::").type());
    }

    @Test
    public void respectsCustomDialectKeywordsAndFunctions() {
        CustomDialectConfig custom = new CustomDialectConfig();
        custom.setExtendsDialect("mysql");
        custom.setExtraKeywords(List.of("QUALIFY"));
        custom.setExtraFunctions(List.of("MY_CUSTOM_FN"));
        SqlDialect dialect = new DialectRegistry(Map.of("my_db", custom)).resolve("my_db");

        String sql = "SELECT MY_CUSTOM_FN(a) FROM t QUALIFY rn = 1";
        List<TokenSpan> spans = lexer.tokenizeWithSpans(sql, dialect);
        assertContiguousAndExact(sql, spans);
        assertEquals(SqlTokenType.FUNCTION, findSpan(sql, spans, "MY_CUSTOM_FN").type());
        assertEquals(SqlTokenType.KEYWORD, findSpan(sql, spans, "QUALIFY").type());
    }

    @Test
    public void handlesEmptyAndUnterminatedLiteralsGracefully() {
        assertTrue(lexer.tokenizeWithSpans("", BuiltInDialects.ansi()).isEmpty());
        assertTrue(lexer.tokenizeWithSpans(null, BuiltInDialects.ansi()).isEmpty());

        String broken = "SELECT 'unterminated";
        List<TokenSpan> spans = lexer.tokenizeWithSpans(broken, BuiltInDialects.ansi());
        assertContiguousAndExact(broken, spans);
        assertEquals(SqlTokenType.STRING_LITERAL, findSpan(broken, spans, "'unterminated").type());
    }

    @Test
    public void whitespaceSpansHaveNullType() {
        String sql = "  SELECT\t1 ";
        List<TokenSpan> spans = lexer.tokenizeWithSpans(sql, BuiltInDialects.ansi());
        assertContiguousAndExact(sql, spans);
        assertNull(spans.get(0).type());
        assertEquals("  ", sql.substring(spans.get(0).start(), spans.get(0).end()));
    }

    @Test
    public void keepsDigitPrefixedIdentifierIntact() {
        String sql = "SELECT u.1234if1d FROM t_user u";
        List<TokenSpan> spans = lexer.tokenizeWithSpans(sql, BuiltInDialects.find("mysql"));
        assertContiguousAndExact(sql, spans);
        assertEquals(SqlTokenType.IDENTIFIER, findSpan(sql, spans, "1234if1d").type());

        SqlLexer.LexResult lexResult = lexer.tokenize(sql, BuiltInDialects.find("mysql"), true);
        assertEquals("1234if1d", lexResult.getTokens().get(3).getText());
        assertEquals(SqlTokenType.IDENTIFIER, lexResult.getTokens().get(3).getType());
    }

    @Test
    public void keepsXmlEntitiesIntactInMysqlHighlightMode() {
        String sql = "SELECT CASE WHEN a &#62; 0 AND b &#x3c; 10 AND c &amp; 1 THEN 1 ELSE 0 END";
        List<TokenSpan> spans = lexer.tokenizeWithSpans(sql, BuiltInDialects.find("mysql"));
        assertContiguousAndExact(sql, spans);

        assertEquals(SqlTokenType.OPERATOR, findSpan(sql, spans, "&#62;").type());
        assertEquals(SqlTokenType.OPERATOR, findSpan(sql, spans, "&#x3c;").type());
        assertEquals(SqlTokenType.OPERATOR, findSpan(sql, spans, "&amp;").type());
        assertEquals(SqlTokenType.NUMBER_LITERAL, findSpan(sql, spans, "0").type());
        assertEquals(SqlTokenType.KEYWORD, findSpan(sql, spans, "END").type());
    }

    private static void assertContiguousAndExact(String sql, List<TokenSpan> spans) {
        int cursor = 0;
        StringBuilder rebuilt = new StringBuilder(sql.length());
        for (TokenSpan span : spans) {
            assertEquals("Span must start at previous end", cursor, span.start());
            assertTrue("Span must be non-empty", span.end() > span.start());
            rebuilt.append(sql, span.start(), span.end());
            cursor = span.end();
        }
        assertEquals("Spans must cover full input", sql.length(), cursor);
        assertEquals(sql, rebuilt.toString());
    }

    private static TokenSpan findSpan(String sql, List<TokenSpan> spans, String text) {
        for (TokenSpan span : spans) {
            if (sql.substring(span.start(), span.end()).equals(text)) {
                return span;
            }
        }
        assertNotNull("Expected token span not found: " + text, null);
        throw new AssertionError("Unreachable");
    }
}
