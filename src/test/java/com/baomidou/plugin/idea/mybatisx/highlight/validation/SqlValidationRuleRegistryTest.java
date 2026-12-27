package com.baomidou.plugin.idea.mybatisx.highlight.validation;

import com.baomidou.plugin.idea.mybatisx.format.config.CustomDialectConfig;
import com.baomidou.plugin.idea.mybatisx.format.dialect.BuiltInDialects;
import com.baomidou.plugin.idea.mybatisx.format.dialect.DialectRegistry;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlDialect;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.SqlSyntaxValidator.ValidationResult;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.rules.SqlValidationRuleRegistry;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.rules.SqlValidationRuleSet;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.rules.SqlValidationRulesFileStore;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.rules.SqlValidationRulesFileStore.BasicIgnoreLists;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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

    @Test
    public void customDialectInheritsParentValidationRulesAndDruidDbType() {
        DialectRegistry registry = new DialectRegistry(Map.of(
            "my_mysql", new CustomDialectConfig().setExtendsDialect("mysql"),
            "my_mysql_child", new CustomDialectConfig().setExtendsDialect("my_mysql"),
            "my_oracle_alias", new CustomDialectConfig().setExtendsDialect("oracle")
        ));
        SqlDialect child = registry.resolve("my_mysql_child");
        assertEquals(List.of("my_mysql", "mysql"), child.getInheritanceChain());

        String userJson = """
            {
              "dialects": {
                "mysql": {
                  "ignoreIdentifiers": ["PARENT_MYSQL_TOKEN"]
                },
                "my_mysql": {
                  "ignoreIdentifiers": ["MID_LEVEL_TOKEN"]
                }
              }
            }
            """;
        SqlValidationRuleSet resolved = SqlValidationRuleRegistry.resolve(child, userJson);
        assertTrue("Should inherit built-in mysql COLLATE rule",
            resolved.getAstRules().stream().anyMatch(r -> "collate".equals(r.operator())));
        assertTrue("Should inherit built-in mysql convert tokenPattern rule",
            resolved.isIgnoredFunctionArgToken("convert", "utf8mb4_0900_ai_ci"));
        assertTrue("Should inherit user mysql identifier", resolved.isIgnoredIdentifier("parent_mysql_token"));
        assertTrue("Should inherit user intermediate parent identifier", resolved.isIgnoredIdentifier("mid_level_token"));

        String sql = "SELECT PARENT_MYSQL_TOKEN, MID_LEVEL_TOKEN FROM ftw_data_change_record dcr "
            + "WHERE dcr.deleted = 0 AND dcr.biz_no COLLATE utf8mb4_unicode_ci = 'x'";
        ValidationResult result = SqlSyntaxValidator.validateStatementWithSchema(sql, child, buildTraceSchema(), resolved);
        assertTrue("Expected zero errors/issues via inherited rules & Druid DbType, got syntax="
            + result.syntaxErrors() + ", schema=" + result.schemaIssues(), result.isValid());
    }

    @Test
    public void excludeAndDisabledRulesOverrideInheritedRules() {
        String userJson = """
            {
              "dialects": {
                "mysql": {
                  "excludeIdentifiers": ["dual"],
                  "excludePropertyNames": ["rowid"],
                  "astRules": [
                    { "node": "binaryOp", "operator": "COLLATE", "action": "skipRight", "disabled": true }
                  ]
                }
              }
            }
            """;
        SqlValidationRuleSet resolved = SqlValidationRuleRegistry.resolve(MYSQL, userJson);
        assertFalse("excludeIdentifiers must remove built-in 'dual'", resolved.isIgnoredIdentifier("dual"));
        assertFalse("excludePropertyNames must remove built-in 'rowid'", resolved.isIgnoredPropertyName("rowid"));
        assertTrue("disabled astRule must remove built-in COLLATE skipRight",
            resolved.getAstRules().stream().noneMatch(r -> "collate".equals(r.operator())));

        String disableDialectJson = """
            {
              "dialects": {
                "mysql": {
                  "disabled": true,
                  "ignoreIdentifiers": ["ONLY_THIS_TOKEN"]
                }
              }
            }
            """;
        SqlValidationRuleSet disabled = SqlValidationRuleRegistry.resolve(MYSQL, disableDialectJson);
        assertTrue(disabled.isIgnoredIdentifier("only_this_token"));
        assertFalse("dialect disabled=true must clear built-in rules", disabled.isIgnoredIdentifier("dual"));
        assertTrue(disabled.getAstRules().isEmpty());
    }

    @Test
    public void fileStoreMigratesAndPartiallyUpdatesWithoutClobberingAdvancedRules() throws Exception {
        Path tempDir = Files.createTempDirectory("mybatisx-rules-test");
        Path file = tempDir.resolve(SqlValidationRulesFileStore.FILE_NAME);
        try {
            String legacyJson = """
                {
                  "$schema": "https://example.com/schema.json",
                  "dialects": {
                    "mysql": {
                      "astRules": [
                        { "node": "methodInvoke", "name": "CUSTOM_FN", "action": "skipArgs" }
                      ],
                      "ignoreIdentifiers": ["OLD_TOKEN"],
                      "parserRewrites": [
                        { "name": "r1", "pattern": "\\\\bFOO\\\\b", "replacement": " ", "action": "replace" }
                      ]
                    },
                    "oracle": {
                      "ignorePropertyNames": ["ORACLE_PROP"]
                    }
                  }
                }
                """;
            assertTrue(SqlValidationRulesFileStore.migrateLegacyIfNeeded(file, legacyJson));
            assertFalse("Second migration call must not overwrite existing file",
                SqlValidationRulesFileStore.migrateLegacyIfNeeded(file, "{\"dialects\":{}}"));

            String migrated = SqlValidationRulesFileStore.readRaw(file);
            assertTrue(SqlValidationRulesFileStore.hasMeaningfulRules(migrated));
            assertNull(SqlValidationRuleRegistry.validateRulesJson(migrated));

            String updated = SqlValidationRulesFileStore.applyBasicIgnoreUpdates(
                migrated,
                Map.of("mysql", new BasicIgnoreLists(List.of("NEW_TOKEN_1", "NEW_TOKEN_2"), List.of("NEW_PROP")))
            );
            assertNull(SqlValidationRuleRegistry.validateRulesJson(updated));
            assertTrue("Must preserve $schema", updated.contains("\"$schema\""));
            assertTrue("Must preserve astRules", updated.contains("CUSTOM_FN"));
            assertTrue("Must preserve parserRewrites", updated.contains("\"r1\""));
            assertTrue("Must preserve untouched oracle section", updated.contains("ORACLE_PROP"));
            assertTrue("Must contain updated mysql ignoreIdentifiers", updated.contains("NEW_TOKEN_1"));
            assertFalse("Must replace old mysql ignoreIdentifiers", updated.contains("OLD_TOKEN"));
        } finally {
            Files.deleteIfExists(file);
            Files.deleteIfExists(tempDir);
        }
    }
}
