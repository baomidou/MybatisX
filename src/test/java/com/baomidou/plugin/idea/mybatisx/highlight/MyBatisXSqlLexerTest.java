package com.baomidou.plugin.idea.mybatisx.highlight;

import com.baomidou.plugin.idea.mybatisx.format.dialect.BuiltInDialects;
import com.intellij.lexer.Lexer;
import com.intellij.psi.TokenType;
import com.intellij.psi.tree.IElementType;
import com.intellij.psi.xml.XmlTokenType;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Unit tests for {@link MyBatisXSqlLexer} and {@link XmlAndMyBatisSqlPreviewLexer}.
 */
public class MyBatisXSqlLexerTest {

    @Test
    public void lexerBaseMapsHashAndDollarPlaceholdersSeparately() {
        String sql = "SELECT id FROM t WHERE id = #{id} ORDER BY ${orderBy}";
        Lexer lexer = new MyBatisXSqlLexer(() -> BuiltInDialects.find("mysql"));
        lexer.start(sql, 0, sql.length(), 0);

        List<Tok> tokens = drain(lexer, sql);
        assertExactCoverage(sql, tokens);
        assertEquals(0, lexer.getState());
        assertEquals(MyBatisXSqlTokenTypes.KEYWORD, find(tokens, "SELECT").type());
        assertEquals(MyBatisXSqlTokenTypes.MYBATIS_PLACEHOLDER, find(tokens, "#{id}").type());
        assertEquals(MyBatisXSqlTokenTypes.MYBATIS_DOLLAR_PLACEHOLDER, find(tokens, "${orderBy}").type());
        assertEquals(TokenType.WHITE_SPACE, tokens.stream().filter(t -> t.text().equals(" ")).findFirst().orElseThrow().type());
    }

    @Test
    public void lexerBaseRespectsStartAndEndSlice() {
        String whole = "PREFIX SELECT a FROM b SUFFIX";
        int start = whole.indexOf("SELECT");
        int end = whole.indexOf(" SUFFIX");
        Lexer lexer = new MyBatisXSqlLexer(BuiltInDialects::ansi);
        lexer.start(whole, start, end, 0);

        List<Tok> tokens = drain(lexer, whole);
        assertEquals(start, tokens.get(0).start());
        assertEquals(end, tokens.get(tokens.size() - 1).end());
        assertEquals(MyBatisXSqlTokenTypes.KEYWORD, find(tokens, "SELECT").type());
        assertEquals(MyBatisXSqlTokenTypes.IDENTIFIER, find(tokens, "b").type());
    }

    @Test
    public void previewLexerHighlightsXmlTagsAndEmbeddedSql() {
        String xml = """
            <mapper namespace="com.example.UserMapper">
                <select id="findUsers">
                    SELECT u.id, 'guest' AS name
                    FROM t_user u
                    <if test="id != null">
                        AND u.id = #{id}
                    </if>
                </select>
            </mapper>""";
        XmlAndMyBatisSqlPreviewLexer lexer = new XmlAndMyBatisSqlPreviewLexer(() -> BuiltInDialects.find("mysql"));
        lexer.start(xml, 0, xml.length(), 0);

        List<Tok> tokens = drain(lexer, xml);
        assertExactCoverage(xml, tokens);

        assertEquals(XmlTokenType.XML_NAME, find(tokens, "select").type());
        assertEquals(XmlTokenType.XML_NAME, find(tokens, "id").type());
        assertEquals(MyBatisXSqlTokenTypes.KEYWORD, find(tokens, "SELECT").type());
        assertEquals(MyBatisXSqlTokenTypes.STRING_LITERAL, find(tokens, "'guest'").type());
        assertEquals(XmlTokenType.XML_NAME, find(tokens, "if").type());
        assertEquals(MyBatisXSqlTokenTypes.MYBATIS_PLACEHOLDER, find(tokens, "#{id}").type());
    }

    @Test
    public void previewLexerHandlesPlainSqlWithoutXmlTags() {
        String sql = "SELECT COUNT(*) FROM t_user WHERE status = 1 AND name = #{name}";
        XmlAndMyBatisSqlPreviewLexer lexer = new XmlAndMyBatisSqlPreviewLexer(() -> BuiltInDialects.find("postgresql"));
        lexer.start(sql, 0, sql.length(), 0);

        List<Tok> tokens = drain(lexer, sql);
        assertExactCoverage(sql, tokens);
        assertEquals(MyBatisXSqlTokenTypes.KEYWORD, find(tokens, "SELECT").type());
        assertEquals(MyBatisXSqlTokenTypes.FUNCTION, find(tokens, "COUNT").type());
        assertEquals(MyBatisXSqlTokenTypes.NUMBER_LITERAL, find(tokens, "1").type());
        assertEquals(MyBatisXSqlTokenTypes.MYBATIS_PLACEHOLDER, find(tokens, "#{name}").type());
    }

    private static List<Tok> drain(Lexer lexer, String source) {
        List<Tok> out = new ArrayList<>();
        while (lexer.getTokenType() != null) {
            int s = lexer.getTokenStart();
            int e = lexer.getTokenEnd();
            out.add(new Tok(lexer.getTokenType(), source.substring(s, e), s, e));
            lexer.advance();
        }
        return out;
    }

    private static void assertExactCoverage(String source, List<Tok> tokens) {
        assertTrue(!tokens.isEmpty());
        int cursor = 0;
        StringBuilder rebuilt = new StringBuilder();
        for (Tok tok : tokens) {
            assertEquals(cursor, tok.start());
            assertTrue(tok.end() > tok.start());
            rebuilt.append(tok.text());
            cursor = tok.end();
        }
        assertEquals(source.length(), cursor);
        assertEquals(source, rebuilt.toString());
    }

    private static Tok find(List<Tok> tokens, String text) {
        for (Tok tok : tokens) {
            if (tok.text().equals(text)) {
                return tok;
            }
        }
        assertNotNull("Token not found: " + text, null);
        throw new AssertionError("Unreachable");
    }

    private record Tok(IElementType type, String text, int start, int end) {
    }
}
