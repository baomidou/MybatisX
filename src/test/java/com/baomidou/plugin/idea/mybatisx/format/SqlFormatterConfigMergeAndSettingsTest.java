package com.baomidou.plugin.idea.mybatisx.format;

import com.baomidou.plugin.idea.mybatisx.format.SqlFormatterProjectResolver.ResolveResult;
import com.baomidou.plugin.idea.mybatisx.format.config.CaseOption;
import com.baomidou.plugin.idea.mybatisx.format.config.CommaPosition;
import com.baomidou.plugin.idea.mybatisx.format.config.ConfigLoader;
import com.baomidou.plugin.idea.mybatisx.format.config.ConfigValidationException;
import com.baomidou.plugin.idea.mybatisx.format.config.CustomDialectConfig;
import com.baomidou.plugin.idea.mybatisx.format.config.DynamicTagAlignment;
import com.baomidou.plugin.idea.mybatisx.format.config.InsertWidthMode;
import com.baomidou.plugin.idea.mybatisx.format.config.KeywordAlignment;
import com.baomidou.plugin.idea.mybatisx.format.config.OperatorPosition;
import com.baomidou.plugin.idea.mybatisx.format.config.ParenCloseAlignment;
import com.baomidou.plugin.idea.mybatisx.format.config.ParenOpenAlignment;
import com.baomidou.plugin.idea.mybatisx.format.config.SelectColumnsMode;
import com.baomidou.plugin.idea.mybatisx.format.config.SemicolonMode;
import com.baomidou.plugin.idea.mybatisx.format.config.SqlFormatterConfig;
import com.baomidou.plugin.idea.mybatisx.format.config.SqlFormatterConfig.ResolvedFormatConfig;
import com.baomidou.plugin.idea.mybatisx.format.config.StylePreset;
import com.baomidou.plugin.idea.mybatisx.setting.SqlFormatterSettingsPanel;
import com.baomidou.plugin.idea.mybatisx.setting.SqlFormatterSettingsState;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class SqlFormatterConfigMergeAndSettingsTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    @Test
    public void testGlobalSettingsStatePreservesPresetInheritanceAndOverrides() {
        SqlFormatterConfig uiEdited = SqlFormatterConfig.defaults();
        uiEdited.setDialect("mysql");
        uiEdited.getStyle().setPreset(StylePreset.STANDARD);
        // Matches STANDARD baseline -> stored as null
        uiEdited.getStyle().setIndentSize(4);
        uiEdited.getStyle().setMaxLineLength(100);
        // Differs from STANDARD baseline -> stored explicitly
        uiEdited.getStyle().getCaseConfig().setKeywords(CaseOption.LOWER);
        uiEdited.getStyle().getNewlines().setCommaPosition(CommaPosition.BEFORE);
        uiEdited.getMybatis().setFormatDynamicTags(false);
        uiEdited.putCustomDialect("gaussdb", new CustomDialectConfig()
            .setExtendsDialect("postgresql")
            .setExtraKeywords(List.of("DISTRIBUTE BY"))
            .setIdentifierQuote("\""));

        SqlFormatterSettingsState state = new SqlFormatterSettingsState();
        state.applyFrom(uiEdited);

        assertEquals("mysql", state.getDialect());
        assertEquals("STANDARD", state.getPreset());
        assertNull(state.getIndentSize());
        assertNull(state.getMaxLineLength());
        assertEquals("LOWER", state.getKeywordCase());
        assertEquals("BEFORE", state.getCommaPosition());
        assertEquals(Boolean.FALSE, state.getFormatDynamicTags());
        assertNotNull(state.getCustomDialects().get("gaussdb"));

        SqlFormatterConfig restored = state.toSqlFormatterConfig();
        ResolvedFormatConfig resolved = restored.resolve();
        assertEquals("mysql", resolved.getDialect());
        assertEquals(StylePreset.STANDARD, resolved.getPreset());
        assertEquals(4, resolved.getIndentSize());
        assertEquals(CaseOption.LOWER, resolved.getKeywordCase());
        assertEquals(CommaPosition.BEFORE, resolved.getCommaPosition());
        assertFalse(resolved.isFormatDynamicTags());
        assertTrue(resolved.isPreservePlaceholders());

        // Switching project preset to COMPACT inherits COMPACT indentSize=2 since global indentSize matched STANDARD baseline
        SqlFormatterConfig projectOverlay = ConfigLoader.loadFromYaml("""
            style:
              preset: compact
            """);
        ResolvedFormatConfig mergedResolved = SqlFormatterConfig.merge(restored, projectOverlay).resolve();
        assertEquals("mysql", mergedResolved.getDialect());
        assertEquals(StylePreset.COMPACT, mergedResolved.getPreset());
        assertEquals(2, mergedResolved.getIndentSize());
        assertEquals(SelectColumnsMode.AUTO, mergedResolved.getSelectColumns());
        // Global explicit overrides remain active unless overridden by .sqlformat
        assertEquals(CaseOption.LOWER, mergedResolved.getKeywordCase());
        assertEquals(CommaPosition.BEFORE, mergedResolved.getCommaPosition());
        assertFalse(mergedResolved.isFormatDynamicTags());
    }

    @Test
    public void testProjectSqlformatYamlAndJsonMergeWithHigherPriority() throws Exception {
        SqlFormatterSettingsState globalState = new SqlFormatterSettingsState();
        globalState.setDialect("mysql");
        globalState.setPreset("ALIGNED");
        globalState.setKeywordCase("UPPER");
        globalState.setFormatDynamicTags(true);
        SqlFormatterSettingsState.CustomDialectState globalCustom = new SqlFormatterSettingsState.CustomDialectState();
        globalCustom.setExtendsDialect("postgresql");
        globalCustom.setExtraKeywords(List.of("DISTRIBUTE BY"));
        globalCustom.setIdentifierQuote("\"");
        globalState.getCustomDialects().put("gaussdb", globalCustom);

        SqlFormatterConfig globalConfig = globalState.toSqlFormatterConfig();

        Path projectRoot = tempFolder.newFolder("project-yaml").toPath();
        Path sqlFormatFile = projectRoot.resolve(".sqlformat");
        Files.writeString(sqlFormatFile, """
            # Project-level SQL formatter overrides
            style:
              indentSize: 2
              case:
                keywords: lower
              semicolon: always
            customDialects:
              gaussdb:
                extraFunctions:
                  - GAUSS_HASH
              dm8:
                extends: oracle
                extraKeywords:
                  - CONNECT BY
            mybatis:
              preservePlaceholders: false
            """, StandardCharsets.UTF_8);

        Path mapperFile = projectRoot.resolve("src/main/resources/UserMapper.xml");
        Files.createDirectories(mapperFile.getParent());
        Files.writeString(mapperFile, "<mapper/>", StandardCharsets.UTF_8);

        ResolveResult result = SqlFormatterProjectResolver.resolve(globalConfig, projectRoot, mapperFile);
        assertTrue(result.getWarnings().isEmpty());
        assertEquals(List.of(sqlFormatFile.toAbsolutePath().normalize()), result.getAppliedProjectFiles());

        ResolvedFormatConfig resolved = result.getConfig().resolve();
        // Inherited from global since .sqlformat omitted dialect & preset
        assertEquals("mysql", resolved.getDialect());
        assertEquals(StylePreset.ALIGNED, resolved.getPreset());
        assertEquals(KeywordAlignment.RIGHT, resolved.getKeywordAlignment());
        assertTrue(resolved.isAlignAliases());
        assertTrue(resolved.isFormatDynamicTags());
        // Overridden by .sqlformat
        assertEquals(2, resolved.getIndentSize());
        assertEquals(CaseOption.LOWER, resolved.getKeywordCase());
        assertEquals(SemicolonMode.ALWAYS, resolved.getSemicolon());
        assertFalse(resolved.isPreservePlaceholders());

        // Custom dialects merged
        CustomDialectConfig gauss = resolved.getCustomDialects().get("gaussdb");
        assertNotNull(gauss);
        assertEquals("postgresql", gauss.getExtendsDialect());
        assertEquals(List.of("DISTRIBUTE BY"), gauss.getExtraKeywords());
        assertEquals(List.of("GAUSS_HASH"), gauss.getExtraFunctions());
        assertNotNull(resolved.getCustomDialects().get("dm8"));

        // JSON .sqlformat with explicit dialect: ansi overrides global mysql
        Path jsonRoot = tempFolder.newFolder("project-json").toPath();
        Files.writeString(jsonRoot.resolve(".sqlformat"), """
            {
              // Override dialect explicitly back to ansi
              "dialect": "ansi",
              "style": {
                "newlines": {
                  "logicalOperator": "after"
                }
              }
            }
            """, StandardCharsets.UTF_8);
        ResolveResult jsonRes = SqlFormatterProjectResolver.resolve(globalConfig, jsonRoot, null);
        ResolvedFormatConfig jsonResolved = jsonRes.getConfig().resolve();
        assertEquals("ansi", jsonResolved.getDialect());
        assertEquals(OperatorPosition.AFTER, jsonResolved.getLogicalOperator());
        assertEquals(StylePreset.ALIGNED, jsonResolved.getPreset());
    }

    @Test
    public void testSubmoduleSqlformatOverridesRootSqlformatAndInvalidFileFallsBack() throws Exception {
        SqlFormatterConfig global = SqlFormatterConfig.defaults().setDialect("mysql");
        Path root = tempFolder.newFolder("multi-module").toPath();
        Path subModule = root.resolve("analytics-module");
        Files.createDirectories(subModule);
        Path targetSql = subModule.resolve("query.sql");
        Files.writeString(targetSql, "select 1;", StandardCharsets.UTF_8);

        Files.writeString(root.resolve(".sqlformat"), """
            dialect: postgresql
            style:
              indentSize: 4
            """, StandardCharsets.UTF_8);
        Files.writeString(subModule.resolve(".sqlformat"), """
            style:
              indentSize: 2
            """, StandardCharsets.UTF_8);

        ResolveResult result = SqlFormatterProjectResolver.resolve(global, root, targetSql);
        assertEquals(2, result.getAppliedProjectFiles().size());
        ResolvedFormatConfig resolved = result.getConfig().resolve();
        assertEquals("postgresql", resolved.getDialect());
        assertEquals(2, resolved.getIndentSize());

        // Broken .sqlformat falls back cleanly with warning instead of throwing
        Path brokenRoot = tempFolder.newFolder("broken-project").toPath();
        Files.writeString(brokenRoot.resolve(".sqlformat"), "style:\n  indentSize: 999\n", StandardCharsets.UTF_8);
        ResolveResult brokenResult = SqlFormatterProjectResolver.resolve(global, brokenRoot, null);
        assertFalse(brokenResult.getWarnings().isEmpty());
        assertTrue(brokenResult.getAppliedProjectFiles().isEmpty());
        assertEquals("mysql", brokenResult.getConfig().resolve().getDialect());
    }

    @Test
    public void testToYamlRoundTrip() {
        SqlFormatterConfig original = SqlFormatterConfig.defaults()
            .setDialect("postgresql");
        original.getStyle().setPreset(StylePreset.ALIGNED).setIndentSize(2);
        original.putCustomDialect("my_pg", new CustomDialectConfig()
            .setExtendsDialect("postgresql")
            .setExtraKeywords(List.of("DISTRIBUTE BY"))
            .setIdentifierQuote("\""));

        String yaml = original.toYaml();
        ResolvedFormatConfig reparsed = ConfigLoader.loadFromYaml(yaml).resolve();
        ResolvedFormatConfig origResolved = original.resolve();

        assertEquals(origResolved.getDialect(), reparsed.getDialect());
        assertEquals(origResolved.getPreset(), reparsed.getPreset());
        assertEquals(origResolved.getIndentSize(), reparsed.getIndentSize());
        assertEquals(origResolved.getKeywordAlignment(), reparsed.getKeywordAlignment());
        assertEquals(origResolved.getCustomDialects(), reparsed.getCustomDialects());
        assertEquals(origResolved.getSelectWidthMode(), reparsed.getSelectWidthMode());
        assertEquals(origResolved.getSelectMaxLineLength(), reparsed.getSelectMaxLineLength());
        assertEquals(origResolved.getInsertWidthMode(), reparsed.getInsertWidthMode());
        assertEquals(origResolved.getInsertMaxLineLength(), reparsed.getInsertMaxLineLength());
    }

    @Test
    public void testSelectWidthSettingsInheritanceAndYamlOverride() {
        SqlFormatterConfig defaults = SqlFormatterConfig.defaults();
        assertEquals(InsertWidthMode.ADAPTIVE, defaults.resolve().getSelectWidthMode());
        assertEquals(100, defaults.resolve().getSelectMaxLineLength());

        SqlFormatterSettingsState state = new SqlFormatterSettingsState();
        state.applyFrom(defaults);
        assertNull(state.getSelectWidthMode());
        assertNull(state.getSelectMaxLineLength());

        SqlFormatterConfig fixed = SqlFormatterConfig.defaults();
        fixed.getStyle().getNewlines()
            .setSelectColumns(SelectColumnsMode.AUTO)
            .setSelectWidthMode(InsertWidthMode.FIXED)
            .setSelectMaxLineLength(76);
        state.applyFrom(fixed);
        assertEquals("FIXED", state.getSelectWidthMode());
        assertEquals(Integer.valueOf(76), state.getSelectMaxLineLength());

        ResolvedFormatConfig restored = state.toSqlFormatterConfig().resolve();
        assertEquals(InsertWidthMode.FIXED, restored.getSelectWidthMode());
        assertEquals(76, restored.getSelectMaxLineLength());
        assertEquals(100, restored.resolveEffectiveSelectWidth(160));

        SqlFormatterConfig yamlCfg = ConfigLoader.loadFromYaml("""
            style:
              newlines:
                selectColumns: auto
                selectWidthMode: fixed
                selectMaxLineLength: 68
            """);
        assertEquals(InsertWidthMode.FIXED, yamlCfg.resolve().getSelectWidthMode());
        assertEquals(68, yamlCfg.resolve().getSelectMaxLineLength());

        try {
            ConfigLoader.loadFromYaml("style:\n  newlines:\n    selectMaxLineLength: 10\n");
            org.junit.Assert.fail("Expected ConfigValidationException for selectMaxLineLength < 20");
        } catch (ConfigValidationException expected) {
            assertTrue(expected.getMessage().contains("20"));
        }
    }

    @Test
    public void testInsertWidthSettingsInheritanceAndYamlOverride() {
        SqlFormatterConfig defaults = SqlFormatterConfig.defaults();
        assertEquals(InsertWidthMode.ADAPTIVE, defaults.resolve().getInsertWidthMode());
        assertEquals(100, defaults.resolve().getInsertMaxLineLength());

        SqlFormatterSettingsState state = new SqlFormatterSettingsState();
        state.applyFrom(defaults);
        assertNull(state.getInsertWidthMode());
        assertNull(state.getInsertMaxLineLength());

        SqlFormatterConfig fixed = SqlFormatterConfig.defaults();
        fixed.getStyle().getNewlines()
            .setInsertWidthMode(InsertWidthMode.FIXED)
            .setInsertMaxLineLength(88);
        state.applyFrom(fixed);
        assertEquals("FIXED", state.getInsertWidthMode());
        assertEquals(Integer.valueOf(88), state.getInsertMaxLineLength());

        ResolvedFormatConfig restored = state.toSqlFormatterConfig().resolve();
        assertEquals(InsertWidthMode.FIXED, restored.getInsertWidthMode());
        assertEquals(88, restored.getInsertMaxLineLength());
        assertEquals(100, restored.resolveEffectiveInsertWidth(160));

        SqlFormatterConfig yamlCfg = ConfigLoader.loadFromYaml("""
            style:
              newlines:
                insertWidthMode: fixed
                insertMaxLineLength: 72
            """);
        assertEquals(InsertWidthMode.FIXED, yamlCfg.resolve().getInsertWidthMode());
        assertEquals(72, yamlCfg.resolve().getInsertMaxLineLength());

        try {
            ConfigLoader.loadFromYaml("style:\n  newlines:\n    insertMaxLineLength: 10\n");
            org.junit.Assert.fail("Expected ConfigValidationException for insertMaxLineLength < 20");
        } catch (ConfigValidationException expected) {
            assertTrue(expected.getMessage().contains("20"));
        }
    }

    @Test
    public void testPreviewColumnsFromSampleWidth() {
        // 800px usable, 88 chars measuring 633.6px (7.2px/char): floor(800 / 7.2) - 3 = 111 - 3 = 108
        assertEquals(Integer.valueOf(108),
            SqlFormatterSettingsPanel.computeColumnsFromSampleWidth(800, 633.6, 88));
        // Clamped to minimum 20 columns
        assertEquals(Integer.valueOf(20),
            SqlFormatterSettingsPanel.computeColumnsFromSampleWidth(100, 720.0, 88));
        // Invalid inputs return null
        assertNull(SqlFormatterSettingsPanel.computeColumnsFromSampleWidth(0, 633.6, 88));
        assertNull(SqlFormatterSettingsPanel.computeColumnsFromSampleWidth(800, 0, 88));
        assertNull(SqlFormatterSettingsPanel.computeColumnsFromSampleWidth(800, 633.6, 0));
    }

    @Test
    public void testInsertColumnsAndUseTabsWidthAndPreviewModes() {
        // YAML & state round-trip for insertColumns=always and never
        SqlFormatterConfig yamlCfg = ConfigLoader.loadFromYaml("""
            style:
              indentSize: 2
              useTabs: true
              newlines:
                insertColumns: always
            """);
        ResolvedFormatConfig resolvedCfg = yamlCfg.resolve();
        assertEquals(SelectColumnsMode.ALWAYS, resolvedCfg.getInsertColumns());
        assertEquals(2, resolvedCfg.indentDisplayWidth());

        SqlFormatterSettingsState state = new SqlFormatterSettingsState();
        state.applyFrom(yamlCfg);
        assertEquals("ALWAYS", state.getInsertColumns());
        assertEquals(SelectColumnsMode.ALWAYS, state.toSqlFormatterConfig().resolve().getInsertColumns());

        // Backward compatibility: legacy insertWidthMode=force_newline migrates cleanly to insertColumns=ALWAYS
        SqlFormatterConfig legacyYamlCfg = ConfigLoader.loadFromYaml("""
            style:
              newlines:
                insertWidthMode: force_newline
            """);
        assertEquals(InsertWidthMode.ADAPTIVE, legacyYamlCfg.resolve().getInsertWidthMode());
        assertEquals(SelectColumnsMode.ALWAYS, legacyYamlCfg.resolve().getInsertColumns());

        SqlFormatterSettingsState legacyState = new SqlFormatterSettingsState();
        legacyState.setInsertWidthMode("FORCE_NEWLINE");
        ResolvedFormatConfig legacyStateResolved = legacyState.toSqlFormatterConfig().resolve();
        assertEquals(InsertWidthMode.ADAPTIVE, legacyStateResolved.getInsertWidthMode());
        assertEquals(SelectColumnsMode.ALWAYS, legacyStateResolved.getInsertColumns());

        // 6 preview modes: SELECT (default), INSERT, UPDATE, DELETE, ANNOTATION_SELECT, ALL
        assertEquals(6, SqlFormatterSettingsPanel.PreviewMode.values().length);
        String selectSample = SqlFormatterSettingsPanel.getPreviewSample(SqlFormatterSettingsPanel.PreviewMode.SELECT);
        assertTrue(selectSample.contains("<select "));
        assertFalse(selectSample.contains("<insert "));

        String insertSample = SqlFormatterSettingsPanel.getPreviewSample(SqlFormatterSettingsPanel.PreviewMode.INSERT);
        assertTrue(insertSample.contains("<insert "));
        assertFalse(insertSample.contains("<select "));

        String updateSample = SqlFormatterSettingsPanel.getPreviewSample(SqlFormatterSettingsPanel.PreviewMode.UPDATE);
        assertTrue(updateSample.contains("<update "));
        assertFalse(updateSample.contains("<select "));

        String deleteSample = SqlFormatterSettingsPanel.getPreviewSample(SqlFormatterSettingsPanel.PreviewMode.DELETE);
        assertTrue(deleteSample.contains("<delete "));
        assertFalse(deleteSample.contains("<select "));

        String allSample = SqlFormatterSettingsPanel.getPreviewSample(SqlFormatterSettingsPanel.PreviewMode.ALL);
        assertTrue(allSample.contains("<select ")
            && allSample.contains("<insert ")
            && allSample.contains("<update ")
            && allSample.contains("<delete "));

        com.baomidou.plugin.idea.mybatisx.format.SqlFormatterFacade defaultFacade =
            com.baomidou.plugin.idea.mybatisx.format.SqlFormatterFacade.createDefault();
        for (SqlFormatterSettingsPanel.PreviewMode mode : SqlFormatterSettingsPanel.PreviewMode.values()) {
            String sample = SqlFormatterSettingsPanel.getPreviewSample(mode);
            if (mode == SqlFormatterSettingsPanel.PreviewMode.ANNOTATION_SELECT) {
                String annotated = com.baomidou.plugin.idea.mybatisx.format.ide.MybatisSqlPostFormatProcessor
                    .formatAnnotationPreview(sample, defaultFacade, 100);
                assertTrue(annotated.contains("@Select("));
                assertTrue(annotated.contains("SELECT u.id"));
                continue;
            }
            com.baomidou.plugin.idea.mybatisx.format.engine.FormatResult res = defaultFacade.formatMapperXml(sample);
            assertFalse("Preview sample degraded for mode " + mode, res.isDegraded());
            assertTrue("Expected non-empty formatted preview for mode " + mode, !res.getFormattedText().isBlank());
        }

        // Annotation SQL config YAML & state round-trip
        SqlFormatterConfig annCfg = ConfigLoader.loadFromYaml("""
            mybatis:
              formatAnnotationSql: false
              annotationSqlStyle: string_array
            """);
        assertFalse(annCfg.resolve().isFormatAnnotationSql());
        assertEquals(com.baomidou.plugin.idea.mybatisx.format.config.AnnotationSqlStyle.STRING_ARRAY,
            annCfg.resolve().getAnnotationSqlStyle());

        SqlFormatterSettingsState annState = new SqlFormatterSettingsState();
        annState.applyFrom(annCfg);
        assertEquals(Boolean.FALSE, annState.getFormatAnnotationSql());
        assertEquals("STRING_ARRAY", annState.getAnnotationSqlStyle());
        ResolvedFormatConfig annRestored = annState.toSqlFormatterConfig().resolve();
        assertFalse(annRestored.isFormatAnnotationSql());
        assertEquals(com.baomidou.plugin.idea.mybatisx.format.config.AnnotationSqlStyle.STRING_ARRAY,
            annRestored.getAnnotationSqlStyle());

        // Preview rendering respects AnnotationSqlStyle & formatAnnotationSql
        String annSample = SqlFormatterSettingsPanel.getPreviewSample(SqlFormatterSettingsPanel.PreviewMode.ANNOTATION_SELECT);
        String arrayPreview = com.baomidou.plugin.idea.mybatisx.format.ide.MybatisSqlPostFormatProcessor
            .formatAnnotationPreview(annSample, new SqlFormatterFacade(
                SqlFormatterConfig.defaults().setMybatis(new SqlFormatterConfig.MybatisConfig()
                    .setAnnotationSqlStyle(com.baomidou.plugin.idea.mybatisx.format.config.AnnotationSqlStyle.STRING_ARRAY))), 100);
        assertTrue(arrayPreview.contains("@Select({\n"));

        String disabledPreview = com.baomidou.plugin.idea.mybatisx.format.ide.MybatisSqlPostFormatProcessor
            .formatAnnotationPreview(annSample, new SqlFormatterFacade(annCfg), 100);
        assertTrue(disabledPreview.contains("select u.id, coalesce("));
    }

    @Test
    public void testParenOpenAndDynamicTagAlignmentConfigRoundTrip() {
        // Defaults: LINE_START_INDENT + LINE_START + WITH_SQL
        SqlFormatterConfig defaults = SqlFormatterConfig.defaults();
        assertEquals(ParenOpenAlignment.LINE_START_INDENT, defaults.resolve().getParenOpenAlignment());
        assertEquals(ParenCloseAlignment.LINE_START, defaults.resolve().getParenCloseAlignment());
        assertEquals(DynamicTagAlignment.WITH_SQL, defaults.resolve().getDynamicTagAlignment());

        SqlFormatterSettingsState defaultState = new SqlFormatterSettingsState();
        defaultState.applyFrom(defaults);
        assertNull(defaultState.getParenOpenAlignment());
        assertNull(defaultState.getDynamicTagAlignment());

        // YAML + SettingsState round-trip for AFTER_OPENING & LEFTMOST
        SqlFormatterConfig customCfg = ConfigLoader.loadFromYaml("""
            style:
              alignment:
                parenOpen: after_opening
                parenClose: with_opening
            mybatis:
              dynamicTagAlignment: leftmost
            """);
        ResolvedFormatConfig resolved = customCfg.resolve();
        assertEquals(ParenOpenAlignment.AFTER_OPENING, resolved.getParenOpenAlignment());
        assertEquals(ParenCloseAlignment.WITH_OPENING, resolved.getParenCloseAlignment());
        assertEquals(DynamicTagAlignment.LEFTMOST, resolved.getDynamicTagAlignment());

        SqlFormatterSettingsState customState = new SqlFormatterSettingsState();
        customState.applyFrom(customCfg);
        assertEquals("AFTER_OPENING", customState.getParenOpenAlignment());
        assertEquals("WITH_OPENING", customState.getParenCloseAlignment());
        assertEquals("LEFTMOST", customState.getDynamicTagAlignment());

        ResolvedFormatConfig restored = customState.toSqlFormatterConfig().resolve();
        assertEquals(ParenOpenAlignment.AFTER_OPENING, restored.getParenOpenAlignment());
        assertEquals(ParenCloseAlignment.WITH_OPENING, restored.getParenCloseAlignment());
        assertEquals(DynamicTagAlignment.LEFTMOST, restored.getDynamicTagAlignment());

        // YAML export round-trip
        ResolvedFormatConfig reparsed = ConfigLoader.loadFromYaml(customCfg.toYaml()).resolve();
        assertEquals(ParenOpenAlignment.AFTER_OPENING, reparsed.getParenOpenAlignment());
        assertEquals(ParenCloseAlignment.WITH_OPENING, reparsed.getParenCloseAlignment());
        assertEquals(DynamicTagAlignment.LEFTMOST, reparsed.getDynamicTagAlignment());

        // YAML + SettingsState round-trip for NEWLINE_INDENT
        SqlFormatterConfig newlineIndentCfg = ConfigLoader.loadFromYaml("""
            style:
              alignment:
                parenOpen: newline_indent
            """);
        assertEquals(ParenOpenAlignment.NEWLINE_INDENT, newlineIndentCfg.resolve().getParenOpenAlignment());
        SqlFormatterSettingsState newlineIndentState = new SqlFormatterSettingsState();
        newlineIndentState.applyFrom(newlineIndentCfg);
        assertEquals("NEWLINE_INDENT", newlineIndentState.getParenOpenAlignment());
        assertEquals(ParenOpenAlignment.NEWLINE_INDENT, newlineIndentState.toSqlFormatterConfig().resolve().getParenOpenAlignment());
        assertEquals(ParenOpenAlignment.NEWLINE_INDENT, ConfigLoader.loadFromYaml(newlineIndentCfg.toYaml()).resolve().getParenOpenAlignment());
    }

    @Test
    public void testGenerateProjectSqlFormatFileAndLegacyAnnotationMigration() throws Exception {
        Path projectRoot = tempFolder.newFolder("gen-sqlformat").toPath();
        SqlFormatterConfig cfg = SqlFormatterConfig.defaults().setDialect("mysql");
        cfg.getStyle().setIndentSize(2);
        Path generated = SqlFormatterSettingsPanel.writeProjectConfigFile(projectRoot, cfg.toYaml());
        assertTrue(Files.isRegularFile(generated));
        assertEquals(ConfigLoader.PROJECT_CONFIG_FILE_NAME, generated.getFileName().toString());

        ConfigLoader.LoadResult loaded = ConfigLoader.loadWithWarnings(generated);
        assertTrue(loaded.getWarnings().isEmpty());
        assertEquals("mysql", loaded.getConfig().resolve().getDialect());
        assertEquals(2, loaded.getConfig().resolve().getIndentSize());

        // Legacy MybatisXSettings migration: useJdk17TextBlock=false -> annotationSqlStyle=STRING_CONCAT
        com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings legacy =
            new com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings();
        legacy.setUseJdk17TextBlock(Boolean.FALSE);
        com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings target =
            new com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings();
        target.loadState(legacy);
        assertEquals("STRING_CONCAT", target.getSqlFormatter().getAnnotationSqlStyle());
        assertNull(target.getUseJdk17TextBlock());
    }

    @Test
    public void testAdaptiveInsertWidthFallbackNullPresetMergeAndLegacyNullState() throws Exception {
        // #7: Unified maxLineLength: both SELECT and INSERT ignore adaptive editor width and per-clause width overrides
        SqlFormatterConfig adaptiveCfg = SqlFormatterConfig.defaults();
        adaptiveCfg.getStyle().setMaxLineLength(96);
        adaptiveCfg.getStyle().getNewlines().setInsertWidthMode(InsertWidthMode.ADAPTIVE);
        adaptiveCfg.getStyle().getNewlines().setInsertMaxLineLength(64);
        ResolvedFormatConfig adaptiveResolved = adaptiveCfg.resolve();
        assertEquals(96, adaptiveResolved.resolveEffectiveInsertWidth(null));
        assertEquals(96, adaptiveResolved.resolveEffectiveInsertWidth(72));

        adaptiveCfg.getStyle().getNewlines().setInsertWidthMode(InsertWidthMode.FIXED);
        assertEquals(96, adaptiveCfg.resolve().resolveEffectiveInsertWidth(72));

        adaptiveCfg.getStyle().getNewlines().setSelectWidthMode(InsertWidthMode.ADAPTIVE);
        adaptiveCfg.getStyle().getNewlines().setSelectMaxLineLength(64);
        assertEquals(96, adaptiveCfg.resolve().resolveEffectiveSelectWidth(null));
        assertEquals(96, adaptiveCfg.resolve().resolveEffectiveSelectWidth(72));
        adaptiveCfg.getStyle().getNewlines().setSelectWidthMode(InsertWidthMode.FIXED);
        assertEquals(96, adaptiveCfg.resolve().resolveEffectiveSelectWidth(72));

        // #8: style.preset: null in .sqlformat must not override global ALIGNED preset
        SqlFormatterConfig globalAligned = SqlFormatterConfig.defaults();
        globalAligned.getStyle().setPreset(StylePreset.ALIGNED);
        Path projectRoot = tempFolder.newFolder("null-preset").toPath();
        Files.writeString(projectRoot.resolve(".sqlformat"), """
            style:
              preset: null
              indentSize: 2
            """, StandardCharsets.UTF_8);
        ResolveResult nullPresetResult = SqlFormatterProjectResolver.resolve(globalAligned, projectRoot, null);
        assertEquals(StylePreset.ALIGNED, nullPresetResult.getConfig().resolve().getPreset());
        assertEquals(2, nullPresetResult.getConfig().resolve().getIndentSize());

        // #9: Legacy deserialized null fields compare equal to panel state after normalization
        SqlFormatterSettingsState legacyNullState = new SqlFormatterSettingsState();
        legacyNullState.setDialect(null);
        legacyNullState.setPreset(null);
        legacyNullState.setPreservePlaceholders(null);
        legacyNullState.setFormatDynamicTags(null);
        legacyNullState.setFormatAnnotationSql(null);

        SqlFormatterSettingsPanel panel = new SqlFormatterSettingsPanel();
        try {
            panel.loadFrom(legacyNullState);
            assertEquals(legacyNullState.normalized(), panel.toSettingsState().normalized());
        } finally {
            panel.dispose();
        }
    }

    @Test
    public void testValidationBoundsYamlScalarAndDiscoveryOrderSettings() throws Exception {
        // #14: maxLineLength > 500 throws ConfigValidationException
        SqlFormatterConfig tooWide = SqlFormatterConfig.defaults();
        tooWide.getStyle().setMaxLineLength(501);
        try {
            tooWide.resolve();
            org.junit.Assert.fail("Expected ConfigValidationException for maxLineLength > 500");
        } catch (ConfigValidationException expected) {
            assertTrue(expected.getMessage().contains("500"));
        }

        // #14: Circular custom dialect inheritance throws ConfigValidationException
        SqlFormatterConfig circular = SqlFormatterConfig.defaults();
        CustomDialectConfig d1 = new CustomDialectConfig();
        d1.setExtendsDialect("d2");
        CustomDialectConfig d2 = new CustomDialectConfig();
        d2.setExtendsDialect("d1");
        circular.putCustomDialect("d1", d1);
        circular.putCustomDialect("d2", d2);
        try {
            circular.resolve();
            org.junit.Assert.fail("Expected ConfigValidationException for circular custom dialect inheritance");
        } catch (ConfigValidationException expected) {
            assertTrue(expected.getMessage().toLowerCase().contains("circular"));
        }

        // #14: yamlScalar quotes reserved words and numeric literals
        SqlFormatterConfig scalarCfg = SqlFormatterConfig.defaults().setDialect("mysql");
        CustomDialectConfig custom = new CustomDialectConfig();
        custom.setExtendsDialect("true");
        custom.setExtraKeywords(List.of("null", "123"));
        scalarCfg.putCustomDialect("demo", custom);
        String yaml = scalarCfg.toYaml();
        assertTrue("Expected quoted YAML scalars:\n" + yaml,
            yaml.contains("'true'") && yaml.contains("'null'") && yaml.contains("'123'"));

        // #15: Configurable project config discovery order
        Path root = tempFolder.newFolder("discovery-order").toPath();
        Files.writeString(root.resolve(".sqlformat"), "dialect: mysql\n", StandardCharsets.UTF_8);
        Files.writeString(root.resolve(".sqlformat.yml"), "dialect: postgresql\n", StandardCharsets.UTF_8);

        List<Path> defaultOrder = ConfigLoader.discoverProjectConfigFiles(root, null);
        assertEquals(List.of(root.resolve(".sqlformat")), defaultOrder);

        List<String> ymlFirst = ConfigLoader.parseConfigFileDiscoveryOrder(".sqlformat.yml, .sqlformat");
        List<Path> customOrder = ConfigLoader.discoverProjectConfigFiles(root, null, ymlFirst);
        assertEquals(List.of(root.resolve(".sqlformat.yml")), customOrder);

        SqlFormatterSettingsState state = new SqlFormatterSettingsState();
        state.setConfigFileOrder(".sqlformat.yml, .sqlformat.json");
        SqlFormatterSettingsPanel panel = new SqlFormatterSettingsPanel();
        try {
            panel.loadFrom(state);
            assertEquals(".sqlformat.yml, .sqlformat.json", panel.toSettingsState().getConfigFileOrder());
        } finally {
            panel.dispose();
        }
    }

    @Test
    public void testPreserveBlankLinesAndPlaceholderNormalization() {
        // #16: preserveBlankLines = false collapses blank lines; true preserves at most 1 blank line
        String sql = "select id, name\nfrom t_user\n\n\nwhere id = #{  userId ,  jdbcType = NUMERIC }";

        SqlFormatterConfig defaultCfg = SqlFormatterConfig.defaults().setDialect("mysql");
        String defaultFormatted = new SqlFormatterFacade(defaultCfg).formatSql(sql).getFormattedText();
        assertFalse("Default preserveBlankLines=false should not keep blank lines:\n" + defaultFormatted,
            defaultFormatted.contains("\n\n"));
        assertTrue("Default preservePlaceholders=true keeps placeholder verbatim:\n" + defaultFormatted,
            defaultFormatted.contains("#{  userId ,  jdbcType = NUMERIC }"));

        SqlFormatterConfig preserveCfg = ConfigLoader.loadFromYaml("""
            dialect: mysql
            style:
              preserveBlankLines: true
            mybatis:
              preservePlaceholders: false
            """);
        String preservedFormatted = new SqlFormatterFacade(preserveCfg).formatSql(sql).getFormattedText();
        assertTrue("Expected single preserved blank line before WHERE:\n" + preservedFormatted,
            preservedFormatted.contains("\n\nWHERE id = "));
        assertFalse("Multiple blank lines should collapse to 1:\n" + preservedFormatted,
            preservedFormatted.contains("\n\n\n"));
        // #17: preservePlaceholders = false normalizes internal placeholder spacing
        assertTrue("Expected normalized placeholder #{userId, jdbcType=NUMERIC}:\n" + preservedFormatted,
            preservedFormatted.contains("#{userId, jdbcType=NUMERIC}"));

        // SettingsState & Panel round-trip for preserveBlankLines
        SqlFormatterSettingsState state = new SqlFormatterSettingsState();
        state.applyFrom(preserveCfg);
        assertEquals(Boolean.TRUE, state.getPreserveBlankLines());
        SqlFormatterSettingsPanel panel = new SqlFormatterSettingsPanel();
        try {
            panel.loadFrom(state);
            assertTrue(panel.toSqlFormatterConfig().resolve().isPreserveBlankLines());
        } finally {
            panel.dispose();
        }
    }

    @Test
    public void testPreserveBlankLinesWithDynamicTagsDoesNotFabricateBlankLines() {
        SqlFormatterConfig preserveCfg = ConfigLoader.loadFromYaml("""
            dialect: mysql
            style:
              preset: standard
              preserveBlankLines: true
              newlines:
                insertColumns: auto
            """);
        SqlFormatterFacade facade = new SqlFormatterFacade(preserveCfg);

        String xmlWithoutBlankLines = """
            <mapper namespace="DemoMapper">
                <insert id="batchUpsertUsersForeach">
                    <selectKey keyProperty="id" order="AFTER" resultType="java.lang.Long">
                        SELECT LAST_INSERT_ID()
                    </selectKey>
                    INSERT INTO t_user(user_name, nick_name)
                    VALUES
                    <foreach collection="users" item="u" separator=",">
                        (#{u.userName}, #{u.nickName})
                    </foreach>
                    ON DUPLICATE KEY UPDATE nick_name = VALUES(nick_name)
                </insert>
            </mapper>
            """;
        String formatted = facade.formatMapperXml(xmlWithoutBlankLines).getFormattedText();
        assertFalse("Should not fabricate blank line after <foreach>:\n" + formatted,
            formatted.contains("separator=\",\">\n\n"));
        assertFalse("Should not fabricate blank line after </foreach>:\n" + formatted,
            formatted.contains("</foreach>\n\n"));
        assertFalse("Should not fabricate blank line after </selectKey>:\n" + formatted,
            formatted.contains("</selectKey>\n\n"));

        // Intentional blank line inside <foreach> / after </foreach> should still be preserved
        String xmlWithIntentionalBlankLine = """
            <mapper namespace="DemoMapper">
                <insert id="batchUpsertUsersForeach">
                    INSERT INTO t_user(user_name, nick_name)
                    VALUES
                    <foreach collection="users" item="u" separator=",">

                        (#{u.userName}, #{u.nickName})
                    </foreach>

                    ON DUPLICATE KEY UPDATE nick_name = VALUES(nick_name)
                </insert>
            </mapper>
            """;
        String preserved = facade.formatMapperXml(xmlWithIntentionalBlankLine).getFormattedText();
        assertTrue("Intentional blank line after <foreach> should be preserved:\n" + preserved,
            preserved.contains("separator=\",\">\n\n"));
        assertTrue("Intentional blank line after </foreach> should be preserved:\n" + preserved,
            preserved.contains("</foreach>\n\n"));

        // Unclosed single-line comment right before a dynamic tag must not swallow the tag marker
        String xmlWithLineCommentBeforeTag = """
            <mapper namespace="DemoMapper">
                <select id="findUsers" resultType="User">
                    SELECT id, user_name
                    FROM t_user -- base table<if test="status != null">
                        WHERE status = #{status}
                    </if>
                </select>
            </mapper>
            """;
        String commentFormatted = facade.formatMapperXml(xmlWithLineCommentBeforeTag).getFormattedText();
        assertTrue("Line comment should remain intact before <if>:\n" + commentFormatted,
            commentFormatted.contains("-- base table\n"));
        assertTrue("<if> tag should remain outside the line comment:\n" + commentFormatted,
            commentFormatted.contains("<if test=\"status != null\">"));
    }

    @Test
    public void testTwoTierPanelAdvancedTableEditingAndFiltering() throws Exception {
        SqlFormatterSettingsPanel panel = new SqlFormatterSettingsPanel();
        try {
            var tabsField = SqlFormatterSettingsPanel.class.getDeclaredField("tabbedPane");
            tabsField.setAccessible(true);
            javax.swing.JTabbedPane tabs = (javax.swing.JTabbedPane) tabsField.get(panel);
            assertEquals(2, tabs.getTabCount());

            var modelField = SqlFormatterSettingsPanel.class.getDeclaredField("advancedTableModel");
            modelField.setAccessible(true);
            javax.swing.table.TableModel model = (javax.swing.table.TableModel) modelField.get(panel);
            assertEquals(4, model.getColumnCount());
            int totalRows = model.getRowCount();
            assertTrue("Expected > 15 advanced settings rows, got: " + totalRows, totalRows > 15);
            assertEquals("style.useTabs", model.getValueAt(0, 1));
            assertEquals("style.maxLineLength", model.getValueAt(1, 1));
            assertFalse("Config key column should be read-only", model.isCellEditable(0, 1));
            assertFalse("Description column should be read-only", model.isCellEditable(0, 3));

            // Edit maxLineLength (row 1) via table model and verify round-trip to config
            model.setValueAt(128, 1, 2);
            assertEquals(128, panel.toSqlFormatterConfig().resolve().getMaxLineLength());

            // Verify default windowOverWrap is NEVER and can be changed via YAML & panel
            assertEquals(com.baomidou.plugin.idea.mybatisx.format.config.SelectColumnsMode.NEVER,
                panel.toSqlFormatterConfig().resolve().getWindowOverWrap());

            // Filter by config key "parenOpen" and verify visible rows narrow down
            var searchField = SqlFormatterSettingsPanel.class.getDeclaredField("advancedSearchField");
            searchField.setAccessible(true);
            com.intellij.ui.components.JBTextField search = (com.intellij.ui.components.JBTextField) searchField.get(panel);
            search.setText("parenOpen");
            assertEquals(1, model.getRowCount());
        } finally {
            panel.dispose();
        }
    }

    @Test
    public void testAdvancedSpinnerEditorCommitsAndStopsOnEnter() throws Exception {
        SqlFormatterSettingsPanel panel = new SqlFormatterSettingsPanel();
        try {
            var tableField = SqlFormatterSettingsPanel.class.getDeclaredField("advancedSettingsTable");
            tableField.setAccessible(true);
            javax.swing.JTable table = (javax.swing.JTable) tableField.get(panel);

            // Row 1 is maxLineLength (INT)
            assertTrue(table.editCellAt(1, 2));
            assertTrue(table.isEditing());

            java.awt.Component editorComp = table.getEditorComponent();
            assertTrue(editorComp instanceof javax.swing.JSpinner);
            javax.swing.JSpinner spinner = (javax.swing.JSpinner) editorComp;
            javax.swing.JFormattedTextField spinnerTextField =
                ((javax.swing.JSpinner.DefaultEditor) spinner.getEditor()).getTextField();

            // Simulate manual typing and pressing Enter (ActionEvent)
            spinnerTextField.setText("144");
            for (java.awt.event.ActionListener listener : spinnerTextField.getActionListeners()) {
                listener.actionPerformed(new java.awt.event.ActionEvent(
                    spinnerTextField, java.awt.event.ActionEvent.ACTION_PERFORMED, ""));
            }

            assertFalse("Cell editing should stop after pressing Enter", table.isEditing());
            assertEquals(144, table.getValueAt(1, 2));
            assertEquals(144, panel.toSqlFormatterConfig().resolve().getMaxLineLength());

            // Also verify out-of-range manual input is clamped on Enter
            assertTrue(table.editCellAt(1, 2));
            spinnerTextField.setText("999");
            for (java.awt.event.ActionListener listener : spinnerTextField.getActionListeners()) {
                listener.actionPerformed(new java.awt.event.ActionEvent(
                    spinnerTextField, java.awt.event.ActionEvent.ACTION_PERFORMED, ""));
            }

            assertFalse(table.isEditing());
            assertEquals(500, table.getValueAt(1, 2));
            assertEquals(500, panel.toSqlFormatterConfig().resolve().getMaxLineLength());
        } finally {
            panel.dispose();
        }
    }
}
