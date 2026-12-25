package com.baomidou.plugin.idea.mybatisx.format;

import com.baomidou.plugin.idea.mybatisx.format.config.CaseOption;
import com.baomidou.plugin.idea.mybatisx.format.config.CommaPosition;
import com.baomidou.plugin.idea.mybatisx.format.config.ConfigLoader;
import com.baomidou.plugin.idea.mybatisx.format.config.ConfigValidationException;
import com.baomidou.plugin.idea.mybatisx.format.config.CustomDialectConfig;
import com.baomidou.plugin.idea.mybatisx.format.config.KeywordAlignment;
import com.baomidou.plugin.idea.mybatisx.format.config.OperatorPosition;
import com.baomidou.plugin.idea.mybatisx.format.config.SelectColumnsMode;
import com.baomidou.plugin.idea.mybatisx.format.config.SemicolonMode;
import com.baomidou.plugin.idea.mybatisx.format.config.SqlFormatterConfig;
import com.baomidou.plugin.idea.mybatisx.format.config.SqlFormatterConfig.ResolvedFormatConfig;
import com.baomidou.plugin.idea.mybatisx.format.config.StylePreset;
import org.junit.Test;

import java.nio.file.Paths;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class ConfigLoaderTest {

    @Test
    public void testYamlConfigWithPresetAndPartialOverrides() {
        String yaml = """
            # Global comment with #{placeholder} text inside comment
            dialect: postgresql
            customDialects:
              gaussdb:
                extends: postgresql
                extraKeywords:
                  - DISTRIBUTE BY
                  - PARTITION BY RANGE
                extraFunctions: [PG_STAT_ACTIVITY, CUSTOM_HASH]
                identifierQuote: '"'
                stringQuote: "'"
            style:
              preset: compact
              indentSize: 3 # inline comment should not affect value
              case:
                keywords: lower
                identifiers: preserve
              newlines:
                commaPosition: before
              alignment:
                aliases: true
            mybatis:
              preservePlaceholders: true
              formatDynamicTags: false
            """;

        SqlFormatterConfig raw = ConfigLoader.loadFromYaml(yaml);
        ResolvedFormatConfig resolved = raw.resolve();

        assertEquals("postgresql", resolved.getDialect());
        assertEquals(StylePreset.COMPACT, resolved.getPreset());
        // Overridden fields
        assertEquals(3, resolved.getIndentSize());
        assertEquals(CaseOption.LOWER, resolved.getKeywordCase());
        assertEquals(CaseOption.PRESERVE, resolved.getIdentifierCase());
        assertEquals(CommaPosition.BEFORE, resolved.getCommaPosition());
        assertTrue(resolved.isAlignAliases());
        assertFalse(resolved.isFormatDynamicTags());
        // Inherited COMPACT baseline fields not explicitly overridden
        assertEquals(120, resolved.getMaxLineLength());
        assertEquals(SelectColumnsMode.AUTO, resolved.getSelectColumns());
        assertEquals(OperatorPosition.AFTER, resolved.getLogicalOperator());
        assertFalse(resolved.isSubqueryNewline());
        assertTrue(resolved.isPreservePlaceholders());

        CustomDialectConfig gaussdb = resolved.getCustomDialects().get("gaussdb");
        assertNotNull(gaussdb);
        assertEquals("postgresql", gaussdb.getExtendsDialect());
        assertEquals(List.of("DISTRIBUTE BY", "PARTITION BY RANGE"), gaussdb.getExtraKeywords());
        assertEquals(List.of("PG_STAT_ACTIVITY", "CUSTOM_HASH"), gaussdb.getExtraFunctions());
        assertEquals("\"", gaussdb.getIdentifierQuote());
        assertEquals("'", gaussdb.getStringQuote());
    }

    @Test
    public void testJsonConfigWithAlignedPresetAndDottedCustomDialect() {
        String json = """
            {
              // JSON comment support
              "dialect": "oracle",
              "customDialects": {
                "tsql_ext": {
                  "extends": "sqlserver",
                  "extraKeywords": ["OPTION", "FOR JSON PATH"],
                  "identifierQuote": "[]"
                }
              },
              "style": {
                "preset": "aligned",
                "useTabs": false,
                "semicolon": "always"
              }
            }
            """;

        SqlFormatterConfig config = ConfigLoader.loadFromJson(json);
        ResolvedFormatConfig resolved = config.resolve();

        assertEquals("oracle", resolved.getDialect());
        assertEquals(StylePreset.ALIGNED, resolved.getPreset());
        assertEquals(KeywordAlignment.RIGHT, resolved.getKeywordAlignment());
        assertEquals(CommaPosition.BEFORE, resolved.getCommaPosition());
        assertTrue(resolved.isJoinOnNewLine());
        assertTrue(resolved.isAlignAliases());
        assertTrue(resolved.isAlignOperators());
        assertEquals(SemicolonMode.ALWAYS, resolved.getSemicolon());
        assertEquals("[]", resolved.getCustomDialects().get("tsql_ext").getIdentifierQuote());
    }

    @Test
    public void testDottedYamlKeysAndExampleFilesLoadCleanly() throws Exception {
        String yaml = """
            customDialects.my_db.extends: mysql
            customDialects.my_db.identifierQuote: "`"
            style.preset: standard
            style.useTabs: true
            """;
        ResolvedFormatConfig resolved = ConfigLoader.loadFromYaml(yaml).resolve();
        assertTrue(resolved.isUseTabs());
        assertEquals("\t", resolved.indentUnit());
        assertEquals("mysql", resolved.getCustomDialects().get("my_db").getExtendsDialect());
        assertEquals("`", resolved.getCustomDialects().get("my_db").getIdentifierQuote());

        ResolvedFormatConfig exampleYaml = ConfigLoader.load(Paths.get("config/sql-formatter.example.yml")).resolve();
        assertEquals("mysql", exampleYaml.getDialect());
        assertEquals(StylePreset.STANDARD, exampleYaml.getPreset());

        ResolvedFormatConfig exampleJson = ConfigLoader.load(Paths.get("config/sql-formatter.example.json")).resolve();
        assertEquals("postgresql", exampleJson.getDialect());
        assertEquals(StylePreset.ALIGNED, exampleJson.getPreset());
    }

    @Test(expected = ConfigValidationException.class)
    public void testInvalidIndentSizeThrowsValidationException() {
        String yaml = """
            style:
              indentSize: 99
            """;
        ConfigLoader.loadFromYaml(yaml);
    }

    @Test(expected = ConfigValidationException.class)
    public void testInvalidPresetThrowsValidationException() {
        String json = "{\"style\": {\"preset\": \"unknown_preset\"}}";
        ConfigLoader.loadFromJson(json);
    }

    @Test
    public void testUnknownKeysEmitSpellcheckWarningsWithoutBlockingValidFieldsAndThrowInStrictMode() {
        String yamlWithTypos = """
            dialect: mysql
            indentSize: 2
            style:
              indent_size: 2
              case:
                keyword: lower
            mybatis:
              dynamicTagAlign: with_sql
            """;

        ConfigLoader.LoadResult res = ConfigLoader.loadAutoWithWarnings(yamlWithTypos, ".sqlformat");
        assertEquals("mysql", res.getConfig().resolve().getDialect());
        List<String> warnings = res.getWarnings();
        assertEquals(4, warnings.size());
        assertTrue(warnings.stream().anyMatch(w -> w.contains("indentSize") && w.contains("style.indentSize")));
        assertTrue(warnings.stream().anyMatch(w -> w.contains("style.indent_size") && w.contains("style.indentSize")));
        assertTrue(warnings.stream().anyMatch(w -> w.contains("style.case.keyword") && w.contains("style.case.keywords")));
        assertTrue(warnings.stream().anyMatch(w -> w.contains("mybatis.dynamicTagAlign") && w.contains("mybatis.dynamicTagAlignment")));

        try {
            ConfigLoader.loadAuto(yamlWithTypos, ".sqlformat", true);
            org.junit.Assert.fail("Expected ConfigValidationException in strict mode");
        } catch (ConfigValidationException expected) {
            assertTrue(expected.getMessage().contains("Unknown key"));
        }
    }

    @Test
    public void testCustomDialectExtraFieldsAndExampleConfigsLoadWithoutWarnings() throws Exception {
        // #17: extraDataTypes, supportsDollarQuotedStrings, supportsHashLineComment
        String yaml = """
            dialect: my_pg_plus
            customDialects:
              my_pg_plus:
                extends: ansi
                extraDataTypes:
                  - JSONB
                supportsDollarQuotedStrings: true
                supportsHashLineComment: true
            """;
        ConfigLoader.LoadResult res = ConfigLoader.loadFromYamlWithWarnings(yaml);
        assertTrue(res.getWarnings().isEmpty());
        CustomDialectConfig custom = res.getConfig().resolve().getCustomDialects().get("my_pg_plus");
        assertNotNull(custom);
        assertEquals(List.of("JSONB"), custom.getExtraDataTypes());
        assertEquals(Boolean.TRUE, custom.getSupportsDollarQuotedStrings());
        assertEquals(Boolean.TRUE, custom.getSupportsHashLineComment());

        var registry = new com.baomidou.plugin.idea.mybatisx.format.dialect.DialectRegistry(
            res.getConfig().resolve().getCustomDialects()
        );
        var dialect = registry.resolve("my_pg_plus");
        assertTrue(dialect.isDataType("jsonb"));
        assertTrue(dialect.isSupportsDollarQuotedStrings());
        assertTrue(dialect.isSupportsHashLineComment());

        String exported = res.getConfig().toYaml();
        assertTrue(exported.contains("extraDataTypes:"));
        assertTrue(exported.contains("supportsDollarQuotedStrings: true"));
        assertTrue(exported.contains("supportsHashLineComment: true"));

        // #18: Example YAML & JSON load cleanly without unknown-key warnings
        ConfigLoader.LoadResult exampleYaml = ConfigLoader.loadWithWarnings(Paths.get("config/sql-formatter.example.yml"));
        assertTrue("Example YAML should have no warnings: " + exampleYaml.getWarnings(), exampleYaml.getWarnings().isEmpty());
        ConfigLoader.LoadResult exampleJson = ConfigLoader.loadWithWarnings(Paths.get("config/sql-formatter.example.json"));
        assertTrue("Example JSON should have no warnings: " + exampleJson.getWarnings(), exampleJson.getWarnings().isEmpty());
    }

    @Test
    public void testFunctionCallWrapAndLegacyMaxLengthCompatibility() {
        String yaml = """
            style:
              newlines:
                functionCallWrap: never
                functionCallMaxLength: 55
            """;
        ConfigLoader.LoadResult res = ConfigLoader.loadFromYamlWithWarnings(yaml);
        assertTrue("Legacy functionCallMaxLength should be ignored without warnings: " + res.getWarnings(),
            res.getWarnings().isEmpty());
        var resolved = res.getConfig().resolve();
        assertEquals(SelectColumnsMode.NEVER, resolved.getFunctionCallWrap());
        String exported = res.getConfig().toYaml();
        assertTrue(exported.contains("functionCallWrap: NEVER"));
        assertFalse(exported.contains("functionCallMaxLength"));
    }

    @Test
    public void testCaseWhenWrapConfigRoundTrip() {
        String defaultYaml = "dialect: mysql\n";
        ConfigLoader.LoadResult defaultRes = ConfigLoader.loadFromYamlWithWarnings(defaultYaml);
        assertEquals(SelectColumnsMode.AUTO, defaultRes.getConfig().resolve().getCaseWhenWrap());

        String yaml = """
            style:
              newlines:
                caseWhenWrap: always
            """;
        ConfigLoader.LoadResult res = ConfigLoader.loadFromYamlWithWarnings(yaml);
        assertTrue("caseWhenWrap should load without warnings: " + res.getWarnings(), res.getWarnings().isEmpty());
        assertEquals(SelectColumnsMode.ALWAYS, res.getConfig().resolve().getCaseWhenWrap());
        assertTrue(res.getConfig().toYaml().contains("caseWhenWrap: ALWAYS"));
    }
}
