package com.baomidou.plugin.idea.mybatisx.highlight.validation;

import com.baomidou.plugin.idea.mybatisx.format.dialect.BuiltInDialects;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlDialect;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.SqlSyntaxValidator.ValidationResult;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.rules.SqlValidationRuleRegistry;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.rules.SqlValidationRuleSet;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.Test;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class SqlValidationRuleRegistryTest {

    private static final SqlDialect MYSQL = BuiltInDialects.find("mysql");

    private static SqlSchemaMetadata buildTraceSchema() {
        Map<String, List<String>> tables = new LinkedHashMap<>();
        tables.put("mrc_asset_tag", List.of("id", "epc", "tag_uid", "tid", "deleted"));
        tables.put("ftw_data_change_record", List.of("id", "deleted", "biz_no", "change_type", "record_status", "v_epc", "old_data"));
        return new SqlSchemaMetadata() {
            @Override
            public boolean hasLoadedTables() {
                return true;
            }

            @Override
            public @NotNull TableLookup lookupTable(@Nullable String explicitSchema, @NotNull String tableName) {
                return tables.containsKey(tableName.trim().toLowerCase(Locale.ROOT))
                    ? TableLookup.EXISTS
                    : TableLookup.NOT_FOUND;
            }

            @Override
            public @Nullable Collection<String> getTableColumns(@Nullable String explicitSchema, @NotNull String tableName) {
                return tables.get(tableName.trim().toLowerCase(Locale.ROOT));
            }

            @Override
            public @NotNull Collection<String> getAvailableTableNames(@Nullable String explicitSchema) {
                return tables.keySet();
            }
        };
    }

    @Test
    public void builtInRulesJsonIsValidAndFixesFigure1CollateQueries() {
        assertNull(SqlValidationRuleRegistry.validateRulesJson(SqlValidationRuleRegistry.getBuiltInRulesJson()));

        String xmlBody = """
            SELECT mat.tag_uid
            FROM mrc_asset_tag mat
            WHERE mat.deleted = 0
              <if test="rfidCode != null and rfidCode != ''">
                AND (
                    mat.epc = #{rfidCode}
                    OR EXISTS (
                        SELECT 1
                        FROM ftw_data_change_record dcr
                        WHERE dcr.deleted = 0
                          AND dcr.biz_no COLLATE utf8mb4_unicode_ci = mat.tag_uid
                          AND dcr.change_type COLLATE utf8mb4_unicode_ci = 'CHANGE_TAG'
                          AND dcr.record_status COLLATE utf8mb4_unicode_ci = 'SUCC'
                          AND (
                              dcr.v_epc COLLATE utf8mb4_unicode_ci = #{rfidCode}
                              OR JSON_UNQUOTE(JSON_EXTRACT(dcr.old_data, '$.epc')) COLLATE utf8mb4_unicode_ci = #{rfidCode}
                          )
                    )
                )
              </if>
            UNION ALL
            SELECT mat.tag_uid
            FROM mrc_asset_tag mat
            WHERE mat.deleted = 0
              AND EXISTS (
                  SELECT 1
                  FROM ftw_data_change_record dcr
                  WHERE dcr.deleted = 0
                    AND dcr.biz_no COLLATE utf8mb4_0900_ai_ci = mat.tag_uid
                    AND dcr.change_type COLLATE utf8mb4_unicode_ci = 'CHANGE_TAG'
                    AND dcr.record_status COLLATE utf8mb4_unicode_ci = 'SUCC'
                    AND (
                        dcr.v_epc COLLATE utf8mb4_unicode_ci = #{rfidCode}
                        OR JSON_UNQUOTE(JSON_EXTRACT(dcr.old_data, '$.epc')) COLLATE utf8mb4_unicode_ci = #{rfidCode}
                    )
              )
            """;

        ValidationResult result = SqlSyntaxValidator.validateMybatisXmlStatementWithSchema(
            xmlBody, MYSQL, null, buildTraceSchema()
        );
        assertTrue("Expected zero syntax errors, got: " + result.syntaxErrors(), result.syntaxErrors().isEmpty());
        assertTrue("Expected zero schema issues on COLLATE clauses, got: " + result.schemaIssues(), result.schemaIssues().isEmpty());
    }

    @Test
    public void collateSkipRightStillValidatesLeftHandSideColumn() {
        String sql = """
            SELECT 1
            FROM ftw_data_change_record dcr
            WHERE dcr.biz_no_typo COLLATE utf8mb4_unicode_ci = 'CHANGE_TAG'
            """;

        ValidationResult result = SqlSyntaxValidator.validateStatementWithSchema(sql, MYSQL, buildTraceSchema());
        assertTrue(result.syntaxErrors().isEmpty());
        assertEquals(1, result.schemaIssues().size());
        SqlSchemaIssue issue = result.schemaIssues().get(0);
        assertEquals(SqlSchemaIssue.Kind.UNKNOWN_COLUMN, issue.kind());
        assertEquals("biz_no_typo", issue.symbol());
        assertEquals("biz_no_typo", sql.substring(issue.startOffset(), issue.endOffset()));
    }

    @Test
    public void customAstAndIdentifierRulesApplyWithoutCodeChanges() {
        String customJson = """
            {
              "dialects": {
                "mysql": {
                  "astRules": [
                    { "node": "methodInvoke", "name": "CUSTOM_META_*", "action": "skipArgs" }
                  ],
                  "ignoreIdentifiers": ["FUTURE_MYSQL_CONST"],
                  "ignorePropertyNames": ["future_pseudo"],
                  "functionArgTokenRules": [
                    { "functions": ["MY_CAST"], "tokenPattern": "^u8_[a-z0-9_]+$" }
                  ]
                }
              }
            }
            """;
        SqlValidationRuleSet rules = SqlValidationRuleRegistry.resolve(MYSQL, customJson);
        String sql = """
            SELECT
                FUTURE_MYSQL_CONST,
                dcr.future_pseudo,
                CUSTOM_META_FLAG(magic_token),
                MY_CAST(dcr.biz_no, u8_general_ci)
            FROM ftw_data_change_record dcr
            WHERE dcr.deleted = 0
            """;

        ValidationResult result = SqlSyntaxValidator.validateStatementWithSchema(
            sql, MYSQL, buildTraceSchema(), rules
        );
        assertTrue("Expected custom AST/identifier rules to silence false positives, got: " + result.schemaIssues(),
            result.isValid());
    }

    @Test
    public void parserRewritesFixFutureSyntaxSkipStringsAndPreserveOffsets() {
        String customJson = """
            {
              "dialects": {
                "mysql": {
                  "parserRewrites": [
                    {
                      "name": "strip-future-clause",
                      "pattern": "\\\\bFUTURE_QUALIFY\\\\s+\\\\w+\\\\s*=\\\\s*\\\\d+",
                      "replacement": " ",
                      "action": "replace",
                      "skipCommentsAndStrings": true
                    }
                  ]
                }
              }
            }
            """;
        SqlValidationRuleSet rules = SqlValidationRuleRegistry.resolve(MYSQL, customJson);
        String sql = """
            SELECT dcr.biz_no, dcr.bad_col
            FROM ftw_data_change_record dcr
            WHERE dcr.deleted = 0
              AND dcr.change_type = 'FUTURE_QUALIFY x = 1'
            FUTURE_QUALIFY mode = 2
            """;

        ValidationResult result = SqlSyntaxValidator.validateStatementWithSchema(
            sql, MYSQL, buildTraceSchema(), rules
        );
        assertTrue("Expected rewrite to allow Druid parsing, got: " + result.syntaxErrors(), result.syntaxErrors().isEmpty());
        assertEquals(1, result.schemaIssues().size());
        SqlSchemaIssue issue = result.schemaIssues().get(0);
        assertEquals("bad_col", issue.symbol());
        assertEquals("bad_col", sql.substring(issue.startOffset(), issue.endOffset()));

        // Verify skipValidation rewrite action
        String skipJson = """
            {
              "dialects": {
                "mysql": {
                  "parserRewrites": [
                    {
                      "pattern": "\\\\bSYNTAX_FROM_MYSQL_10\\\\b",
                      "action": "skipValidation"
                    }
                  ]
                }
              }
            }
            """;
        SqlValidationRuleSet skipRules = SqlValidationRuleRegistry.resolve(MYSQL, skipJson);
        String futureSql = "SELECT * FROM ftw_data_change_record SYNTAX_FROM_MYSQL_10 (((";
        assertTrue(SqlSyntaxValidator.validateStatementWithSchema(
            futureSql, MYSQL, buildTraceSchema(), skipRules
        ).isValid());
    }

    @Test
    public void validateRulesJsonReportsSyntaxAndSchemaErrors() {
        assertNotNull(SqlValidationRuleRegistry.validateRulesJson("{ invalid json"));
        assertNotNull(SqlValidationRuleRegistry.validateRulesJson(
            "{\"dialects\":{\"mysql\":{\"astRules\":[{\"node\":\"unknown\",\"operator\":\"X\",\"action\":\"skipNode\"}]}}}"
        ));
        assertNotNull(SqlValidationRuleRegistry.validateRulesJson(
            "{\"dialects\":{\"mysql\":{\"astRules\":[{\"node\":\"binaryOp\",\"action\":\"skipRight\"}]}}}"
        ));
        assertNotNull(SqlValidationRuleRegistry.validateRulesJson(
            "{\"dialects\":{\"mysql\":{\"parserRewrites\":[{\"pattern\":\"[unclosed\",\"replacement\":\"\"}]}}}"
        ));
    }

    @Test
    public void userRulesProviderAppliesGloballyWithoutChangingEffectiveDialect() {
        String customJson = """
            {
              "dialects": {
                "mysql": {
                  "ignoreIdentifiers": ["MY_USER_SUPPLIED_TOKEN"]
                }
              }
            }
            """;
        try {
            SqlValidationRuleRegistry.setUserRulesSupplier(() -> customJson);
            String sql = "SELECT MY_USER_SUPPLIED_TOKEN FROM ftw_data_change_record dcr WHERE dcr.deleted = 0";
            ValidationResult result = SqlSyntaxValidator.validateStatementWithSchema(sql, MYSQL, buildTraceSchema());
            assertTrue("Expected user rules supplier to apply to MySQL dialect, got: " + result.schemaIssues(),
                result.isValid());
        } finally {
            SqlValidationRuleRegistry.setUserRulesSupplier(null);
        }
    }
}
