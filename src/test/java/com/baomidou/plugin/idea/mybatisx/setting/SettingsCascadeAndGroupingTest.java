package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.datasource.model.DataSourceProviderMode;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.MybatisXDataSourceState;
import com.baomidou.plugin.idea.mybatisx.datasource.ui.DataSourceSettingsPanel;
import com.baomidou.plugin.idea.mybatisx.format.config.CustomDialectConfig;
import com.baomidou.plugin.idea.mybatisx.format.config.SqlHighlightingMode;
import com.baomidou.plugin.idea.mybatisx.format.config.SqlValidationMode;
import com.baomidou.plugin.idea.mybatisx.generate.setting.CodeGenerationGroupConfigurable;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.CompositeSqlExecutionBridge;
import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.options.SearchableConfigurable;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBCheckBox;

import javax.swing.table.TableModel;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Verifies the restructured 3-group MyBatisX Settings tree, live cross-page cascading between
 * {@link DataSourceQueryConfigurable} and its child pages ({@link DataSourceConfigurable},
 * {@link DataExtractorConfigurable}, {@link ExcelExportConfigurable}), shared SQL dialect sync
 * across {@link SqlLanguageConfigurable}, and intra-page cascading disables.
 */
public class SettingsCascadeAndGroupingTest extends LightJavaCodeInsightFixtureTestCase {

    private String previousProviderMode;
    private boolean previousValidateTagSql;
    private String previousFormatterDialect;
    private Map<String, SqlFormatterSettingsState.CustomDialectState> previousCustomDialects;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        MybatisXDataSourceState dsState = MybatisXDataSourceState.getInstance();
        previousProviderMode = dsState.getDataSourceProviderMode();
        previousValidateTagSql = dsState.isValidateTagSqlSyntax();

        SqlFormatterSettingsState fmt = MybatisXSettings.getInstance().getSqlFormatter();
        previousFormatterDialect = fmt.getDialect();
        previousCustomDialects = new LinkedHashMap<>();
        if (fmt.getCustomDialects() != null) {
            for (Map.Entry<String, SqlFormatterSettingsState.CustomDialectState> e : fmt.getCustomDialects().entrySet()) {
                previousCustomDialects.put(e.getKey(), e.getValue().copy());
            }
        }
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            MybatisXDataSourceState dsState = MybatisXDataSourceState.getInstance();
            dsState.setDataSourceProviderMode(previousProviderMode);
            dsState.setValidateTagSqlSyntax(previousValidateTagSql);

            SqlFormatterSettingsState fmt = MybatisXSettings.getInstance().getSqlFormatter();
            fmt.setDialect(previousFormatterDialect);
            fmt.setCustomDialects(previousCustomDialects);
        } finally {
            super.tearDown();
        }
    }

    public void testSettingsTreeHasThreeCohesiveGroupsWithExpectedChildren() {
        MybatisConfigurable root = new MybatisConfigurable();
        Configurable[] groups = root.getConfigurables();
        assertEquals(3, groups.length);
        assertEquals(DataSourceQueryConfigurable.ID, ((SearchableConfigurable) groups[0]).getId());
        assertEquals(SqlLanguageConfigurable.ID, ((SearchableConfigurable) groups[1]).getId());
        assertEquals(CodeGenerationGroupConfigurable.ID, ((SearchableConfigurable) groups[2]).getId());

        List<String> dsChildIds = Arrays.stream(((Configurable.Composite) groups[0]).getConfigurables())
            .map(c -> ((SearchableConfigurable) c).getId())
            .toList();
        assertEquals(List.of(DataSourceConfigurable.ID, DataExtractorConfigurable.ID, ExcelExportConfigurable.ID), dsChildIds);

        List<String> sqlChildIds = Arrays.stream(((Configurable.Composite) groups[1]).getConfigurables())
            .map(c -> ((SearchableConfigurable) c).getId())
            .toList();
        assertEquals(List.of(SqlCompletionConfigurable.ID, SqlFormatterConfigurable.ID, SqlHighlightingConfigurable.ID), sqlChildIds);

        List<String> codeGenChildIds = Arrays.stream(((Configurable.Composite) groups[2]).getConfigurables())
            .map(c -> ((SearchableConfigurable) c).getId())
            .toList();
        assertEquals(List.of("mybatisx.templateSettings", "mybatisx.typeMappingSettings"), codeGenChildIds);
    }

    public void testDataSourceProviderModeCascadesLiveAcrossAllChildPages() {
        SettingsSessionContext ctx = new SettingsSessionContext();
        DataSourceQueryConfigurable parent = new DataSourceQueryConfigurable(ctx);
        Configurable[] children = parent.getConfigurables();
        DataSourceConfigurable dsChild = (DataSourceConfigurable) children[0];
        DataExtractorConfigurable extractorChild = (DataExtractorConfigurable) children[1];
        ExcelExportConfigurable excelChild = (ExcelExportConfigurable) children[2];

        try {
            parent.createComponent();
            dsChild.createComponent();
            extractorChild.createComponent();
            excelChild.createComponent();

            DataSourceSettingsPanel dsPanel = extractField(dsChild, "panel", DataSourceSettingsPanel.class);
            DataExtractorSettingsPanel extractorPanel = extractField(extractorChild, "panel", DataExtractorSettingsPanel.class);
            ExcelExportSettingsPanel excelPanel = extractField(excelChild, "panel", ExcelExportSettingsPanel.class);

            // Switch to DATAGRIP via shared context -> only standalone DataSource panel disables; Extractor & Excel stay enabled
            ctx.setProviderModeDraft(DataSourceProviderMode.DATAGRIP);
            if (ctx.isDatabasePluginAvailable()) {
                assertFalse("DataSource panel must be disabled in DATAGRIP mode", dsPanel.isCascadeEnabled());
                assertTrue("DataExtractor panel must stay enabled in DATAGRIP mode", extractorPanel.isCascadeEnabled());
                assertTrue("ExcelExport panel must stay enabled in DATAGRIP mode", excelPanel.isCascadeEnabled());
            }

            // Switch to MYBATISX -> all 3 child pages must enable immediately
            ctx.setProviderModeDraft(DataSourceProviderMode.MYBATISX);
            assertTrue("DataSource panel must be enabled in MYBATISX mode", dsPanel.isCascadeEnabled());
            assertTrue("DataExtractor panel must be enabled in MYBATISX mode", extractorPanel.isCascadeEnabled());
            assertTrue("ExcelExport panel must be enabled in MYBATISX mode", excelPanel.isCascadeEnabled());

            // Switch to NONE -> all 3 child pages must disable immediately
            ctx.setProviderModeDraft(DataSourceProviderMode.NONE);
            assertFalse("DataSource panel must be disabled in NONE mode", dsPanel.isCascadeEnabled());
            assertFalse("DataExtractor panel must be disabled in NONE mode", extractorPanel.isCascadeEnabled());
            assertFalse("ExcelExport panel must be disabled in NONE mode", excelPanel.isCascadeEnabled());

            // Validate tag SQL syntax switch lives in Data Sources & Query (default ON) and syncs live with SQL Highlighting
            SqlHighlightingConfigurable hlConfigurable = new SqlHighlightingConfigurable(ctx);
            try {
                hlConfigurable.createComponent();
                DataSourceQuerySettingsPanel queryPanel = extractField(parent, "panel", DataSourceQuerySettingsPanel.class);
                SqlHighlightingSettingsPanel hlPanel = extractField(hlConfigurable, "panel", SqlHighlightingSettingsPanel.class);

                assertTrue("Validate tag SQL syntax must default to enabled", queryPanel.isValidateTagSqlSyntax());
                assertTrue(hlPanel.isValidateTagSqlSyntax());

                ctx.setValidateTagSqlSyntaxDraft(false, null);
                assertFalse("DataSourceQuerySettingsPanel must sync draft=false", queryPanel.isValidateTagSqlSyntax());
                assertFalse("SqlHighlightingSettingsPanel must sync draft=false", hlPanel.isValidateTagSqlSyntax());

                ctx.setValidateTagSqlSyntaxDraft(true, null);
                assertTrue("DataSourceQuerySettingsPanel must sync draft=true", queryPanel.isValidateTagSqlSyntax());
                assertTrue("SqlHighlightingSettingsPanel must sync draft=true", hlPanel.isValidateTagSqlSyntax());
            } finally {
                hlConfigurable.disposeUIResources();
            }
        } finally {
            parent.disposeUIResources();
            dsChild.disposeUIResources();
            extractorChild.disposeUIResources();
            excelChild.disposeUIResources();
        }
    }

    public void testProviderModeFallsBackWhenDatabasePluginMissingAndBridgeObeysModes() {
        assertEquals(DataSourceProviderMode.MYBATISX, DataSourceProviderMode.resolveEffective("DATAGRIP", false));
        assertEquals(DataSourceProviderMode.DATAGRIP, DataSourceProviderMode.resolveEffective("DATAGRIP", true));
        assertEquals(DataSourceProviderMode.NONE, DataSourceProviderMode.resolveEffective("NONE", false));

        CompositeSqlExecutionBridge bridge = new CompositeSqlExecutionBridge(getProject());
        try {
            MybatisXDataSourceState state = MybatisXDataSourceState.getInstance();
            state.setProviderMode(DataSourceProviderMode.MYBATISX);
            assertEquals(DataSourceProviderMode.MYBATISX, bridge.getProviderMode());
            assertTrue(bridge.supportsInlineExecution());
            assertFalse(bridge.supportsOpenInConsole("dg-1"));

            state.setProviderMode(DataSourceProviderMode.NONE);
            assertEquals(DataSourceProviderMode.NONE, bridge.getProviderMode());
            assertFalse(bridge.supportsInlineExecution());
            assertTrue(bridge.listDataSources().isEmpty());

            if (bridge.isDatabasePluginAvailable()) {
                state.setProviderMode(DataSourceProviderMode.DATAGRIP);
                assertEquals(DataSourceProviderMode.DATAGRIP, bridge.getProviderMode());
                assertTrue("DATAGRIP mode must enable inline execution and Excel export", bridge.supportsInlineExecution());
                assertTrue(bridge.supportsOpenInConsole("dg-1"));
                assertFalse(bridge.supportsOpenInConsole(CompositeSqlExecutionBridge.STANDALONE_ID_PREFIX + "mx-1"));
            }
        } finally {
            bridge.dispose();
        }
    }

    public void testSqlLanguageDialectSyncsLiveAcrossFormatterAndHighlighting() {
        SettingsSessionContext ctx = new SettingsSessionContext();
        SqlLanguageConfigurable parent = new SqlLanguageConfigurable(ctx);
        Configurable[] children = parent.getConfigurables();
        SqlCompletionConfigurable completionChild = (SqlCompletionConfigurable) children[0];
        SqlFormatterConfigurable formatterChild = (SqlFormatterConfigurable) children[1];
        SqlHighlightingConfigurable highlightingChild = (SqlHighlightingConfigurable) children[2];

        try {
            parent.createComponent();
            completionChild.createComponent();
            formatterChild.createComponent();
            highlightingChild.createComponent();

            CustomDialectConfig dm8 = new CustomDialectConfig().setExtendsDialect("oracle");
            ctx.updateSqlDialectDraft("dm8", Map.of("dm8", dm8), null);

            SqlLanguageSettingsPanel langPanel = extractField(parent, "panel", SqlLanguageSettingsPanel.class);
            SqlCompletionSettingsPanel compPanel = extractField(completionChild, "panel", SqlCompletionSettingsPanel.class);
            SqlFormatterSettingsPanel fmtPanel = extractField(formatterChild, "panel", SqlFormatterSettingsPanel.class);
            SqlHighlightingSettingsPanel hlPanel = extractField(highlightingChild, "panel", SqlHighlightingSettingsPanel.class);

            assertEquals("dm8", langPanel.getSelectedDialect());
            assertEquals("dm8", compPanel.getInheritedDialect());
            assertEquals("dm8", fmtPanel.getInheritedDialect());
            assertEquals("dm8", fmtPanel.toSqlFormatterConfig().getDialect());
            assertTrue(fmtPanel.toSqlFormatterConfig().getCustomDialects().containsKey("dm8"));
            assertEquals("dm8", hlPanel.getInheritedDialect());

            // Verify exposed default built-in dialects are narrowed to mysql, postgresql, oracle
            ComboBox<?> dialectCombo = extractField(langPanel, "dialectCombo", ComboBox.class);
            List<String> comboItems = new java.util.ArrayList<>();
            for (int i = 0; i < dialectCombo.getItemCount(); i++) {
                comboItems.add(String.valueOf(dialectCombo.getItemAt(i)));
            }
            assertEquals(List.of("mysql", "postgresql", "oracle", "dm8"), comboItems);

            assertTrue("Only SQL Language parent should report modified when dialect changes", parent.isModified());
            assertFalse("SQL Completion child must not report modified for parent dialect change", completionChild.isModified());
            assertFalse("SQL Formatter child must not report modified for parent dialect change", formatterChild.isModified());
            assertFalse("SQL Highlighting child must not report modified for parent dialect change", highlightingChild.isModified());

            ActionLink compEditLink = extractField(compPanel, "editDialectLink", ActionLink.class);
            ActionLink fmtEditLink = extractField(fmtPanel, "editDialectLink", ActionLink.class);
            ActionLink hlEditLink = extractField(hlPanel, "editDialectLink", ActionLink.class);
            compPanel.setSmartCompletionEnabled(false);
            fmtPanel.setSqlFormattingEnabled(false);
            assertTrue("editDialectLink on SQL Completion must stay enabled when completion is disabled", compEditLink.isEnabled());
            assertTrue("editDialectLink on SQL Formatter must stay enabled when formatting is disabled", fmtEditLink.isEnabled());
            assertTrue("editDialectLink on SQL Highlighting must stay enabled", hlEditLink.isEnabled());
        } finally {
            parent.disposeUIResources();
            completionChild.disposeUIResources();
            formatterChild.disposeUIResources();
            highlightingChild.disposeUIResources();
        }
    }

    public void testSqlFormatterIntraPageCascadingDisablesDynamicTagAndAnnotationRows() {
        SqlFormatterSettingsPanel panel = new SqlFormatterSettingsPanel();
        try {
            TableModel model = extractField(panel, "advancedTableModel", TableModel.class);
            int dynamicAlignRow = findAdvancedRow(model, "mybatis.dynamicTagAlignment");
            int branchIndentRow = findAdvancedRow(model, "mybatis.branchTagBodyIndent");
            int containerIndentRow = findAdvancedRow(model, "mybatis.containerTagBodyIndent");
            int annotationStyleRow = findAdvancedRow(model, "mybatis.annotationSqlStyle");

            assertTrue(dynamicAlignRow >= 0 && branchIndentRow >= 0 && containerIndentRow >= 0 && annotationStyleRow >= 0);
            assertTrue(model.isCellEditable(dynamicAlignRow, 2));
            assertTrue(model.isCellEditable(annotationStyleRow, 2));

            panel.setFormatDynamicTags(false);
            assertFalse("dynamicTagAlignment must be disabled when formatDynamicTags=false", model.isCellEditable(dynamicAlignRow, 2));
            assertFalse("branchTagBodyIndent must be disabled when formatDynamicTags=false", model.isCellEditable(branchIndentRow, 2));
            assertFalse("containerTagBodyIndent must be disabled when formatDynamicTags=false", model.isCellEditable(containerIndentRow, 2));
            assertTrue("annotationSqlStyle stays enabled when formatAnnotationSql=true", model.isCellEditable(annotationStyleRow, 2));

            panel.setFormatAnnotationSql(false);
            assertFalse("annotationSqlStyle must be disabled when formatAnnotationSql=false", model.isCellEditable(annotationStyleRow, 2));

            panel.setFormatDynamicTags(true);
            panel.setFormatAnnotationSql(true);
            assertTrue(model.isCellEditable(dynamicAlignRow, 2));
            assertTrue(model.isCellEditable(annotationStyleRow, 2));
        } finally {
            panel.dispose();
        }
    }

    public void testSqlHighlightingIntraPageCascadingDisablesDependentControls() {
        SqlHighlightingSettingsPanel panel = new SqlHighlightingSettingsPanel();
        try {
            JBCheckBox standaloneCheck = extractField(panel, "highlightStandaloneSqlCheckBox", JBCheckBox.class);
            ActionLink colorLink = extractField(panel, "customizeColorsLink", ActionLink.class);
            com.intellij.ui.components.JBTextField mysqlVerField = extractField(panel, "mysqlVersionField", com.intellij.ui.components.JBTextField.class);
            javax.swing.JButton keywordTableBtn = extractField(panel, "configureKeywordTableButton", javax.swing.JButton.class);
            JBCheckBox validateTagCheck = extractField(panel, "validateTagSqlSyntaxCheckBox", JBCheckBox.class);
            ComboBox<?> xmlFixCombo = extractField(panel, "xmlComparisonFixStrategyCombo", ComboBox.class);
            ActionLink editDialectLink = extractField(panel, "editDialectLink", ActionLink.class);

            panel.setSqlHighlightingMode(SqlHighlightingMode.DISABLED);
            panel.setSqlValidationMode(SqlValidationMode.ALWAYS);
            assertFalse(standaloneCheck.isEnabled());
            assertFalse(colorLink.isEnabled());
            assertFalse(mysqlVerField.isEnabled());
            assertFalse(keywordTableBtn.isEnabled());
            assertTrue(validateTagCheck.isEnabled());
            assertTrue(editDialectLink.isEnabled());
            assertTrue(xmlFixCombo.isEnabled());

            panel.setSqlValidationMode(SqlValidationMode.DISABLED);
            assertFalse("validateTagSqlSyntaxCheckBox must disable when validationMode=DISABLED", validateTagCheck.isEnabled());
            assertTrue("editDialectLink stays enabled even when highlighting and validation are DISABLED", editDialectLink.isEnabled());
            assertTrue("XML comparison fix strategy remains enabled independently of Druid validation", xmlFixCombo.isEnabled());
        } finally {
            panel.dispose();
        }
    }

    public void testNewSettingsClassesHaveZeroDatabasePluginBytecodeReferences() throws IOException {
        Class<?>[] classes = {
            SettingsSessionContext.class,
            DataSourceQueryConfigurable.class,
            DataSourceQuerySettingsPanel.class,
            SqlLanguageConfigurable.class,
            SqlLanguageSettingsPanel.class,
            SqlCompletionConfigurable.class,
            SqlCompletionSettingsPanel.class,
            IfTestRuleEditorDialog.class,
            SqlSnippetTemplateEditorDialog.class,
            CustomDialectEditorDialog.class,
            KeywordVersionConfigDialog.class,
            SqlKeywordVersionSettingsState.class,
            CodeGenerationGroupConfigurable.class
        };
        for (Class<?> clazz : classes) {
            String resource = "/" + clazz.getName().replace('.', '/') + ".class";
            try (InputStream in = clazz.getResourceAsStream(resource)) {
                assertNotNull("Class bytes not found for " + clazz.getName(), in);
                String latin1 = new String(in.readAllBytes(), StandardCharsets.ISO_8859_1);
                assertFalse(
                    clazz.getName() + " must not reference com/intellij/database/ directly",
                    latin1.contains("com/intellij/database/")
                );
            }
        }
    }

    public void testCustomDialectEditorDialogPreservesHiddenFields() {
        CustomDialectConfig existing = new CustomDialectConfig()
            .setExtendsDialect("postgresql")
            .setIdentifierQuote("\"")
            .setStringQuote("'")
            .setExtraKeywords(List.of("DISTRIBUTE BY"))
            .setExtraFunctions(List.of("PG_STAT_ACTIVITY"))
            .setExtraDataTypes(List.of("JSONB"))
            .setSupportsDollarQuotedStrings(Boolean.TRUE)
            .setSupportsHashLineComment(Boolean.FALSE);

        javax.swing.JPanel parent = new javax.swing.JPanel();
        CustomDialectEditorDialog dialog = new CustomDialectEditorDialog(
            parent, "gaussdb", existing, java.util.Set.of("mysql", "postgresql", "oracle")
        );
        try {
            CustomDialectConfig saved = dialog.toCustomDialectConfig();
            assertEquals("postgresql", saved.getExtendsDialect());
            assertEquals(List.of("DISTRIBUTE BY"), saved.getExtraKeywords());
            assertEquals(List.of("PG_STAT_ACTIVITY"), saved.getExtraFunctions());
            assertEquals(List.of("JSONB"), saved.getExtraDataTypes());
            assertEquals(Boolean.TRUE, saved.getSupportsDollarQuotedStrings());
            assertEquals(Boolean.FALSE, saved.getSupportsHashLineComment());
        } finally {
            dialog.close(com.intellij.openapi.ui.DialogWrapper.CANCEL_EXIT_CODE);
        }
    }

    private static int findAdvancedRow(TableModel model, String yamlKey) {
        for (int i = 0; i < model.getRowCount(); i++) {
            if (yamlKey.equals(model.getValueAt(i, 1))) {
                return i;
            }
        }
        return -1;
    }

    private static <T> T extractField(Object target, String fieldName, Class<T> type) {
        try {
            var field = target.getClass().getDeclaredField(fieldName);
            field.setAccessible(true);
            return type.cast(field.get(target));
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }
}
