package com.baomidou.plugin.idea.mybatisx.format.dialect;

import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlKeywordVersionRegistry.KeywordVersionEntry;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlKeywordVersionRegistry.TokenKind;
import com.baomidou.plugin.idea.mybatisx.format.lexer.SqlLexer;
import com.baomidou.plugin.idea.mybatisx.format.lexer.SqlLexer.TokenSpan;
import com.baomidou.plugin.idea.mybatisx.format.lexer.SqlTokenType;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Unit tests for {@link SqlKeywordVersionRegistry} covering MySQL, PostgreSQL, and Oracle
 * version-gated keyword/function/data-type highlighting, universal keyword persistence, and custom overrides.
 */
public class SqlKeywordVersionRegistryTest {

    @Test
    public void mysqlVersionGatingFollowsExactReleaseBoundaries() {
        SqlDialect base = BuiltInDialects.find("mysql");

        SqlDialect v56 = SqlKeywordVersionRegistry.applyVersion(base, DbVersion.parse("5.6"), List.of());
        // Universal SQL & baseline MySQL stay highlighted
        assertTrue(v56.isKeyword("SELECT"));
        assertTrue(v56.isKeyword("FROM"));
        assertTrue(v56.isKeyword("COLLATE"));
        assertTrue(v56.isFunction("CONCAT"));
        assertTrue(v56.isFunction("IFNULL"));
        // 5.7+ and 8.0+ features are gated OFF on 5.6
        assertFalse(v56.isFunction("JSON_EXTRACT"));
        assertFalse(v56.isFunction("JSON_UNQUOTE"));
        assertFalse(v56.isDataType("JSON"));
        assertFalse(v56.isKeyword("OVER"));
        assertFalse(v56.isFunction("ROW_NUMBER"));
        assertFalse(v56.isFunction("JSON_TABLE"));
        assertFalse(v56.isFunction("JSON_VALUE"));
        assertFalse(v56.isDataType("VECTOR"));

        SqlDialect v57 = SqlKeywordVersionRegistry.applyVersion(base, DbVersion.parse("5.7"), List.of());
        assertTrue(v57.isFunction("JSON_EXTRACT"));
        assertTrue(v57.isFunction("JSON_UNQUOTE"));
        assertTrue(v57.isFunction("JSON_OBJECT"));
        assertTrue(v57.isDataType("JSON"));
        assertFalse(v57.isFunction("JSON_MERGE_PATCH")); // 5.7.22
        assertFalse(v57.isKeyword("OVER"));              // 8.0
        assertFalse(v57.isFunction("ROW_NUMBER"));       // 8.0
        assertFalse(v57.isFunction("JSON_TABLE"));       // 8.0
        assertFalse(v57.isFunction("REGEXP_REPLACE"));   // 8.0

        SqlDialect v5722 = SqlKeywordVersionRegistry.applyVersion(base, DbVersion.parse("5.7.22"), List.of());
        assertTrue(v5722.isFunction("JSON_MERGE_PATCH"));
        assertTrue(v5722.isFunction("JSON_PRETTY"));
        assertFalse(v5722.isFunction("ROW_NUMBER"));

        SqlDialect v80 = SqlKeywordVersionRegistry.applyVersion(base, DbVersion.parse("8.0"), List.of());
        assertTrue(v80.isFunction("JSON_EXTRACT"));
        assertTrue(v80.isFunction("JSON_UNQUOTE"));
        assertTrue(v80.isFunction("JSON_TABLE"));
        assertTrue(v80.isFunction("ROW_NUMBER"));
        assertTrue(v80.isFunction("REGEXP_REPLACE"));
        assertTrue(v80.isKeyword("OVER"));
        assertTrue(v80.isKeyword("WINDOW"));
        assertTrue(v80.isKeyword("WITH"));
        assertTrue(v80.isCompoundKeyword("SKIP LOCKED"));
        assertFalse(v80.isKeyword("LATERAL"));           // 8.0.14
        assertFalse(v80.isFunction("JSON_VALUE"));       // 8.0.21
        assertFalse(v80.isKeyword("INTERSECT"));         // 8.0.31
        assertFalse(v80.isDataType("VECTOR"));           // 9.0

        SqlDialect v8036 = SqlKeywordVersionRegistry.applyVersion(base, DbVersion.parse("8.0.36"), List.of());
        assertTrue(v8036.isKeyword("LATERAL"));
        assertTrue(v8036.isFunction("JSON_OVERLAPS"));
        assertTrue(v8036.isFunction("JSON_VALUE"));
        assertTrue(v8036.isKeyword("INTERSECT"));
        assertTrue(v8036.isKeyword("EXCEPT"));
        assertFalse(v8036.isDataType("VECTOR"));

        SqlDialect v90 = SqlKeywordVersionRegistry.applyVersion(base, DbVersion.parse("9.0"), List.of());
        assertTrue(v90.isDataType("VECTOR"));
        assertTrue(v90.isFunction("STRING_TO_VECTOR"));
    }

    @Test
    public void postgresqlVersionGatingFollowsReleaseBoundaries() {
        SqlDialect base = BuiltInDialects.find("postgresql");

        SqlDialect v91 = SqlKeywordVersionRegistry.applyVersion(base, DbVersion.parse("9.1"), List.of());
        assertTrue(v91.isKeyword("SELECT"));
        assertTrue(v91.isKeyword("ILIKE"));
        assertFalse(v91.isDataType("JSON"));
        assertFalse(v91.isDataType("JSONB"));
        assertFalse(v91.isCompoundKeyword("ON CONFLICT"));

        SqlDialect v94 = SqlKeywordVersionRegistry.applyVersion(base, DbVersion.parse("9.4"), List.of());
        assertTrue(v94.isDataType("JSON"));
        assertTrue(v94.isDataType("JSONB"));
        assertTrue(v94.isKeyword("LATERAL"));
        assertTrue(v94.isFunction("JSONB_BUILD_OBJECT"));
        assertFalse(v94.isCompoundKeyword("ON CONFLICT")); // 9.5
        assertFalse(v94.isFunction("GEN_RANDOM_UUID"));    // 13.0
        assertFalse(v94.isKeyword("MERGE"));               // 15.0

        SqlDialect v14 = SqlKeywordVersionRegistry.applyVersion(base, DbVersion.parse("14.0"), List.of());
        assertTrue(v14.isCompoundKeyword("ON CONFLICT"));
        assertTrue(v14.isFunction("GEN_RANDOM_UUID"));
        assertTrue(v14.isFunction("DATE_BIN"));
        assertFalse(v14.isKeyword("MERGE"));               // 15.0
        assertFalse(v14.isFunction("ANY_VALUE"));          // 16.0
        assertFalse(v14.isFunction("JSON_TABLE"));         // 17.0

        SqlDialect v17 = SqlKeywordVersionRegistry.applyVersion(base, DbVersion.parse("17.0"), List.of());
        assertTrue(v17.isKeyword("MERGE"));
        assertTrue(v17.isFunction("REGEXP_LIKE"));
        assertTrue(v17.isFunction("ANY_VALUE"));
        assertTrue(v17.isFunction("JSON_TABLE"));
        assertFalse(v17.isFunction("UUIDV7"));             // 18.0

        SqlDialect v18 = SqlKeywordVersionRegistry.applyVersion(base, DbVersion.parse("18.0"), List.of());
        assertTrue(v18.isFunction("UUIDV7"));
    }

    @Test
    public void oracleVersionGatingFollowsReleaseBoundaries() {
        SqlDialect base = BuiltInDialects.find("oracle");

        SqlDialect v112 = SqlKeywordVersionRegistry.applyVersion(base, DbVersion.parse("11.2"), List.of());
        assertTrue(v112.isKeyword("SELECT"));
        assertTrue(v112.isKeyword("ROWNUM"));
        assertTrue(v112.isFunction("NVL"));
        assertTrue(v112.isFunction("LISTAGG"));
        assertTrue(v112.isKeyword("PIVOT"));
        assertFalse(v112.isKeyword("FETCH"));              // 12.1
        assertFalse(v112.isFunction("JSON_VALUE"));        // 12.1
        assertFalse(v112.isFunction("JSON_MERGEPATCH"));   // 19.0
        assertFalse(v112.isDataType("VECTOR"));            // 23.0

        SqlDialect v121 = SqlKeywordVersionRegistry.applyVersion(base, DbVersion.parse("12.1"), List.of());
        assertTrue(v121.isKeyword("FETCH"));
        assertTrue(v121.isCompoundKeyword("FETCH FIRST"));
        assertTrue(v121.isFunction("JSON_VALUE"));
        assertTrue(v121.isFunction("JSON_TABLE"));
        assertFalse(v121.isFunction("JSON_OBJECT"));       // 12.2
        assertFalse(v121.isFunction("JSON_MERGEPATCH"));   // 19.0

        SqlDialect v19 = SqlKeywordVersionRegistry.applyVersion(base, DbVersion.parse("19c"), List.of());
        assertTrue(v19.isFunction("JSON_OBJECT"));
        assertTrue(v19.isFunction("JSON_MERGEPATCH"));
        assertTrue(v19.isFunction("JSON_SERIALIZE"));
        assertFalse(v19.isDataType("JSON"));               // 21.0
        assertFalse(v19.isDataType("VECTOR"));             // 23.0

        SqlDialect v23 = SqlKeywordVersionRegistry.applyVersion(base, DbVersion.parse("23ai"), List.of());
        assertTrue(v23.isDataType("JSON"));
        assertTrue(v23.isDataType("BOOLEAN"));
        assertTrue(v23.isDataType("VECTOR"));
        assertTrue(v23.isFunction("VECTOR_DISTANCE"));
    }

    @Test
    public void nullEffectiveVersionKeepsUniversalKeywordsAndExcludesVersionedOnes() {
        SqlDialect mysqlNoVer = SqlKeywordVersionRegistry.applyVersion(BuiltInDialects.find("mysql"), null, List.of());
        assertTrue(mysqlNoVer.isKeyword("SELECT"));
        assertTrue(mysqlNoVer.isKeyword("WHERE"));
        assertTrue(mysqlNoVer.isKeyword("COLLATE"));
        assertTrue(mysqlNoVer.isFunction("CONCAT"));
        assertFalse(mysqlNoVer.isFunction("JSON_EXTRACT"));
        assertFalse(mysqlNoVer.isFunction("JSON_UNQUOTE"));
        assertFalse(mysqlNoVer.isFunction("ROW_NUMBER"));
    }

    @Test
    public void customRulesOverrideBuiltInVersionsAndAddCustomTokens() {
        List<KeywordVersionEntry> custom = List.of(
            // Lower JSON_EXTRACT to 5.6
            new KeywordVersionEntry("mysql", TokenKind.FUNCTION, "JSON_EXTRACT", "5.6", true, false),
            // Disable JSON_UNQUOTE explicitly
            new KeywordVersionEntry("mysql", TokenKind.FUNCTION, "JSON_UNQUOTE", "5.7", false, false),
            // Add custom company UDF available from 8.0
            new KeywordVersionEntry("mysql", TokenKind.FUNCTION, "MY_CUSTOM_JSON_FN", "8.0", true, false),
            // Add always-on custom keyword (blank minVersion)
            new KeywordVersionEntry("mysql", TokenKind.KEYWORD, "MY_ALWAYS_KW", null, true, false)
        );

        SqlDialect v56 = SqlKeywordVersionRegistry.applyVersion(BuiltInDialects.find("mysql"), DbVersion.parse("5.6"), custom);
        assertTrue(v56.isFunction("JSON_EXTRACT"));
        assertFalse(v56.isFunction("JSON_UNQUOTE"));
        assertFalse(v56.isFunction("MY_CUSTOM_JSON_FN"));
        assertTrue(v56.isKeyword("MY_ALWAYS_KW"));

        SqlDialect v80 = SqlKeywordVersionRegistry.applyVersion(BuiltInDialects.find("mysql"), DbVersion.parse("8.0"), custom);
        assertTrue(v80.isFunction("JSON_EXTRACT"));
        assertFalse(v80.isFunction("JSON_UNQUOTE"));
        assertTrue(v80.isFunction("MY_CUSTOM_JSON_FN"));
        assertTrue(v80.isKeyword("MY_ALWAYS_KW"));
    }

    @Test
    public void sqlLexerTokenizesJsonUnquoteAndJsonExtractBasedOnResolvedVersion() {
        String sql = "SELECT JSON_UNQUOTE(JSON_EXTRACT(dcr.old_data, '$.epc')), json_array(json_quote(dcr.biz_no)) COLLATE utf8mb4_unicode_ci FROM t";
        SqlLexer lexer = new SqlLexer();

        SqlDialect mysql56 = SqlKeywordVersionRegistry.applyVersion(BuiltInDialects.find("mysql"), DbVersion.parse("5.6"), List.of());
        List<TokenSpan> spans56 = lexer.tokenizeWithSpans(sql, mysql56);
        assertEquals(SqlTokenType.IDENTIFIER, findTokenType(sql, spans56, "JSON_UNQUOTE"));
        assertEquals(SqlTokenType.IDENTIFIER, findTokenType(sql, spans56, "JSON_EXTRACT"));
        assertEquals(SqlTokenType.IDENTIFIER, findTokenType(sql, spans56, "json_array"));
        assertEquals(SqlTokenType.IDENTIFIER, findTokenType(sql, spans56, "json_quote"));
        assertEquals(SqlTokenType.KEYWORD, findTokenType(sql, spans56, "COLLATE"));

        SqlDialect mysql80 = SqlKeywordVersionRegistry.applyVersion(BuiltInDialects.find("mysql"), DbVersion.parse("8.0"), List.of());
        List<TokenSpan> spans80 = lexer.tokenizeWithSpans(sql, mysql80);
        assertEquals(SqlTokenType.FUNCTION, findTokenType(sql, spans80, "JSON_UNQUOTE"));
        assertEquals(SqlTokenType.FUNCTION, findTokenType(sql, spans80, "JSON_EXTRACT"));
        assertEquals(SqlTokenType.FUNCTION, findTokenType(sql, spans80, "json_array"));
        assertEquals(SqlTokenType.FUNCTION, findTokenType(sql, spans80, "json_quote"));
        assertEquals(SqlTokenType.KEYWORD, findTokenType(sql, spans80, "COLLATE"));
    }

    private static SqlTokenType findTokenType(String sql, List<TokenSpan> spans, String word) {
        for (TokenSpan span : spans) {
            if (span.type() != null && word.equals(sql.substring(span.start(), span.end()))) {
                return span.type();
            }
        }
        throw new AssertionError("Token not found: " + word);
    }
}
