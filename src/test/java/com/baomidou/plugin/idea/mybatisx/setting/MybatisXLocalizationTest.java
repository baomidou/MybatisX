package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.format.action.FormatSqlAction;
import com.baomidou.plugin.idea.mybatisx.generate.action.MybatisGeneratorMainAction;
import com.baomidou.plugin.idea.mybatisx.generate.ui.CodeGenerateUI;
import com.baomidou.plugin.idea.mybatisx.generate.ui.TablePreviewUI;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.ui.SmartJpaAdvanceUI;
import com.intellij.openapi.actionSystem.ActionUiKind;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.actionSystem.Presentation;
import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.options.SearchableConfigurable;
import com.intellij.openapi.options.ex.ConfigurableExtensionPointUtil;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;

import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JTabbedPane;
import javax.swing.table.TableModel;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;

/**
 * Tests MyBatisX i18n resource bundles, IDE-locale default resolution, live language switching,
 * settings UI forms/panels, and localized menu actions.
 */
public class MybatisXLocalizationTest extends LightJavaCodeInsightFixtureTestCase {

    private String previousLanguage;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        previousLanguage = MybatisXSettings.getInstance().getLanguage();
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            MybatisXSettings.getInstance().setLanguageOption(PluginLanguage.fromCode(previousLanguage));
        } finally {
            super.tearDown();
        }
    }

    public void testLanguageCodeParsingAndLocaleResolution() {
        assertEquals(PluginLanguage.FOLLOW_IDE, PluginLanguage.fromCode(null));
        assertEquals(PluginLanguage.FOLLOW_IDE, PluginLanguage.fromCode(""));
        assertEquals(PluginLanguage.FOLLOW_IDE, PluginLanguage.fromCode("FOLLOW_IDE"));
        assertEquals(PluginLanguage.FOLLOW_IDE, PluginLanguage.fromCode("auto"));
        assertEquals(PluginLanguage.ENGLISH, PluginLanguage.fromCode("en"));
        assertEquals(PluginLanguage.ENGLISH, PluginLanguage.fromCode("ENGLISH"));
        assertEquals(PluginLanguage.CHINESE, PluginLanguage.fromCode("zh"));
        assertEquals(PluginLanguage.CHINESE, PluginLanguage.fromCode("zh_CN"));
        assertEquals(PluginLanguage.CHINESE, PluginLanguage.fromCode("CHINESE"));

        assertEquals(PluginLanguage.CHINESE, MybatisXBundle.resolveFromLocale(Locale.SIMPLIFIED_CHINESE));
        assertEquals(PluginLanguage.CHINESE, MybatisXBundle.resolveFromLocale(Locale.CHINESE));
        assertEquals(PluginLanguage.ENGLISH, MybatisXBundle.resolveFromLocale(Locale.ENGLISH));
        assertEquals(PluginLanguage.ENGLISH, MybatisXBundle.resolveFromLocale(Locale.US));
        assertEquals(PluginLanguage.ENGLISH, MybatisXBundle.resolveFromLocale(Locale.JAPANESE));
    }

    public void testBundleParityBetweenEnglishAndChinese() throws IOException {
        Properties en = loadProperties("/messages/MybatisXBundle.properties");
        Properties zh = loadProperties("/messages/MybatisXBundle_zh_CN.properties");

        Set<String> enKeys = en.stringPropertyNames();
        Set<String> zhKeys = zh.stringPropertyNames();

        assertFalse("English bundle should not be empty", enKeys.isEmpty());
        for (String key : enKeys) {
            assertTrue("Missing key in zh_CN bundle: " + key, zhKeys.contains(key));
            assertFalse("Blank value in en bundle for key: " + key, en.getProperty(key).isBlank());
            assertFalse("Blank value in zh_CN bundle for key: " + key, zh.getProperty(key).isBlank());
        }
        for (String key : zhKeys) {
            assertTrue("Extra key in zh_CN bundle not in root bundle: " + key, enKeys.contains(key));
        }
    }

    public void testExplicitLanguageIgnoresJvmDefaultLocale() {
        Locale previousDefault = Locale.getDefault();
        try {
            Locale.setDefault(Locale.SIMPLIFIED_CHINESE);
            assertEquals("New Mapper Pattern Keywords",
                MybatisXBundle.message(PluginLanguage.ENGLISH, "settings.mybatisx.borderTitle"));
            assertEquals("Reset Style to Preset",
                MybatisXBundle.message(PluginLanguage.ENGLISH, "sqlFormatter.button.resetPreset"));

            Locale.setDefault(Locale.ENGLISH);
            assertEquals("新建 Mapper 方法匹配关键字",
                MybatisXBundle.message(PluginLanguage.CHINESE, "settings.mybatisx.borderTitle"));
            assertEquals("重置为预设风格",
                MybatisXBundle.message(PluginLanguage.CHINESE, "sqlFormatter.button.resetPreset"));
        } finally {
            Locale.setDefault(previousDefault);
        }
    }

    public void testDefaultsToFollowIdeAndDropdownSwitchesMainAndSqlFormatterPages() {
        MybatisXSettings settings = MybatisXSettings.getInstance();
        settings.setLanguage(null);
        assertEquals(PluginLanguage.FOLLOW_IDE, settings.getLanguageOption());

        MybatisConfigurable mainConfigurable = new MybatisConfigurable();
        SqlFormatterConfigurable formatterConfigurable = new SqlFormatterConfigurable();
        try {
            mainConfigurable.createComponent();
            mainConfigurable.reset();

            formatterConfigurable.createComponent();
            formatterConfigurable.reset();

            MybatisSettingForm form = new MybatisSettingForm();
            form.setSelectedLanguage(PluginLanguage.FOLLOW_IDE);
            assertFalse(mainConfigurable.isModified());

            // Simulate user switching dropdown to Chinese on main configurable
            mainConfigurable.reset();
            form = extractFormViaConfigurable(mainConfigurable);
            assertNotNull(form);
            form.languageComboBox.setSelectedItem(PluginLanguage.CHINESE);

            // Live preview on main settings form switches immediately
            assertTrue(mainConfigurable.isModified());
            assertEquals("Mapper 图标", form.mapperIconLabel.getText());
            assertEquals("小鸟图标", form.birdRadioButton.getText());
            assertEquals("默认", form.defaultRadioButton.getText());
            assertEquals("是", form.yesRadioButton.getText());
            assertEquals("否", form.noRadioButton.getText());
            assertEquals("JPA Optional 模式", form.jpaOptionalLabel.getText());
            assertEquals("开", form.jpaOptionalOnRadioButton.getText());
            assertEquals("关", form.jpaOptionalOffRadioButton.getText());
            assertEquals("常规与外观", form.generalSeparator.getText());
            assertEquals("新建 Mapper 方法匹配关键字", form.patternsSeparator.getText());
            assertEquals("SmartJPA 补全与生成", form.smartJpaSeparator.getText());

            // Apply persists selection and updates open SqlFormatterConfigurable & actions
            mainConfigurable.apply();
            assertFalse(mainConfigurable.isModified());
            assertEquals(PluginLanguage.CHINESE, settings.getLanguageOption());
            assertEquals("SQL 格式化", formatterConfigurable.getDisplayName());

            SqlFormatterSettingsPanel formatterPanel = extractFormatterPanelViaConfigurable(formatterConfigurable);
            assertNotNull(formatterPanel);
            assertEquals("启用 SQL 格式化", extractField(formatterPanel, "enableSqlFormatCheckBox", JCheckBox.class).getText());
            assertEquals("重置为预设风格", extractField(formatterPanel, "resetPresetButton", JButton.class).getText());
            assertEquals("生成 .sqlformat", extractField(formatterPanel, "generateFileAction", javax.swing.Action.class).getValue(javax.swing.Action.NAME));
            assertEquals("复制为 .sqlformat", extractField(formatterPanel, "copyYamlAction", javax.swing.Action.class).getValue(javax.swing.Action.NAME));
            JTabbedPane tabs = extractField(formatterPanel, "tabbedPane", JTabbedPane.class);
            assertEquals("基础设置", tabs.getTitleAt(0));
            assertEquals("高级设置", tabs.getTitleAt(1));
            TableModel advancedModel = extractField(formatterPanel, "advancedTableModel", TableModel.class);
            assertEquals("配置项", advancedModel.getColumnName(0));
            assertEquals("配置键 (.sqlformat)", advancedModel.getColumnName(1));
            assertEquals("配置值", advancedModel.getColumnName(2));
            assertEquals("配置含义", advancedModel.getColumnName(3));
            com.intellij.ui.components.ActionLink editDialectLink = extractField(formatterPanel, "editDialectLink", com.intellij.ui.components.ActionLink.class);
            assertEquals("修改全局方言...", editDialectLink.getText());

            myFixture.configureByText("LangTestMapper.xml", "<mapper namespace=\"a\"><select id=\"x\">select 1</select></mapper>");
            var formatPresentation = myFixture.testAction(new FormatSqlAction());
            assertEquals("格式化 SQL (MyBatisX)", formatPresentation.getText());

            Presentation genPresentation = updateActionPresentation(new MybatisGeneratorMainAction());
            assertEquals("MybatisX 代码生成器", genPresentation.getText());

            // Switch dropdown to English and apply
            form.languageComboBox.setSelectedItem(PluginLanguage.ENGLISH);
            assertTrue(mainConfigurable.isModified());
            assertEquals("Mapper Icon", form.mapperIconLabel.getText());
            assertEquals("Bird", form.birdRadioButton.getText());
            assertEquals("JPA Optional Mode", form.jpaOptionalLabel.getText());
            assertEquals("On", form.jpaOptionalOnRadioButton.getText());
            assertEquals("Off", form.jpaOptionalOffRadioButton.getText());
            mainConfigurable.apply();

            assertEquals(PluginLanguage.ENGLISH, settings.getLanguageOption());
            assertEquals("SQL Formatter", formatterConfigurable.getDisplayName());
            assertEquals("Enable SQL Formatter", extractField(formatterPanel, "enableSqlFormatCheckBox", JCheckBox.class).getText());
            assertEquals("Reset Style to Preset", extractField(formatterPanel, "resetPresetButton", JButton.class).getText());
            assertEquals("Generate .sqlformat", extractField(formatterPanel, "generateFileAction", javax.swing.Action.class).getValue(javax.swing.Action.NAME));
            assertEquals("Copy as .sqlformat", extractField(formatterPanel, "copyYamlAction", javax.swing.Action.class).getValue(javax.swing.Action.NAME));
            assertEquals("Basic Settings", tabs.getTitleAt(0));
            assertEquals("Advanced Settings", tabs.getTitleAt(1));
            assertEquals("Setting", advancedModel.getColumnName(0));
            assertEquals("Config Key (.sqlformat)", advancedModel.getColumnName(1));
            assertEquals("Value", advancedModel.getColumnName(2));
            assertEquals("Meaning", advancedModel.getColumnName(3));
            assertEquals("Change global dialect...", editDialectLink.getText());

            formatPresentation = myFixture.testAction(new FormatSqlAction());
            assertEquals("Format SQL (MyBatisX)", formatPresentation.getText());
            genPresentation = updateActionPresentation(new MybatisGeneratorMainAction());
            assertEquals("MybatisX-Generator", genPresentation.getText());
        } finally {
            mainConfigurable.disposeUIResources();
            formatterConfigurable.disposeUIResources();
        }
    }

    public void testGeneratorAndSmartJpaFormsInstantiateInBothLanguages() {
        MybatisXSettings settings = MybatisXSettings.getInstance();
        Boolean previousOptionalMode = settings.getJpaOptionalMode();
        try {
            settings.setJpaOptionalMode(null);
            assertFalse("JPA Optional mode should default to disabled", settings.isJpaOptionalMode());

            settings.setLanguageOption(PluginLanguage.CHINESE);
            assertNotNull(new TablePreviewUI().getRootPanel());
            assertNotNull(new CodeGenerateUI().getRootPanel());
            SmartJpaAdvanceUI zhUi = new SmartJpaAdvanceUI();
            assertNotNull(zhUi.getRootPanel());
            assertFalse(zhUi.isOptionalMode());

            settings.setJpaOptionalMode(Boolean.TRUE);
            SmartJpaAdvanceUI overrideUi = new SmartJpaAdvanceUI();
            assertTrue("Advance UI should initialize Optional mode from global setting", overrideUi.isOptionalMode());
            extractField(overrideUi, "optionalOffRadioButton", javax.swing.JRadioButton.class).setSelected(true);
            assertFalse(overrideUi.isOptionalMode());
            assertTrue("Toggling Advance UI should not mutate global JPA Optional mode", settings.isJpaOptionalMode());

            settings.setLanguageOption(PluginLanguage.ENGLISH);
            assertNotNull(new TablePreviewUI().getRootPanel());
            assertNotNull(new CodeGenerateUI().getRootPanel());
            assertNotNull(new SmartJpaAdvanceUI().getRootPanel());
        } finally {
            settings.setJpaOptionalMode(previousOptionalMode);
        }
    }

    public void testJpaOptionalSettingApplyAndReset() {
        MybatisXSettings settings = MybatisXSettings.getInstance();
        Boolean previousOptionalMode = settings.getJpaOptionalMode();
        settings.setJpaOptionalMode(Boolean.FALSE);

        MybatisConfigurable configurable = new MybatisConfigurable();
        try {
            configurable.createComponent();
            configurable.reset();
            MybatisSettingForm form = extractFormViaConfigurable(configurable);
            assertNotNull(form);
            assertFalse(form.jpaOptionalOnRadioButton.isSelected());
            assertTrue(form.jpaOptionalOffRadioButton.isSelected());
            assertFalse(configurable.isModified());

            form.jpaOptionalOnRadioButton.setSelected(true);
            assertTrue(configurable.isModified());

            configurable.apply();
            assertFalse(configurable.isModified());
            assertTrue(settings.isJpaOptionalMode());

            form.jpaOptionalOffRadioButton.setSelected(true);
            assertTrue(configurable.isModified());
            configurable.reset();
            assertFalse(configurable.isModified());
            assertTrue(form.jpaOptionalOnRadioButton.isSelected());
        } finally {
            configurable.disposeUIResources();
            settings.setJpaOptionalMode(previousOptionalMode);
        }
    }

    public void testSubmenuConfigurablesFollowPluginLanguage() {
        MybatisXSettings settings = MybatisXSettings.getInstance();
        var rootConfigurables = ConfigurableExtensionPointUtil.getConfigurables(getProject(), true);

        settings.setLanguageOption(PluginLanguage.CHINESE);
        assertEquals("数据源与查询", findConfigurableDisplayName(rootConfigurables, "mybatisx.dataSourceQuery"));
        assertEquals("SQL 语言与编辑", findConfigurableDisplayName(rootConfigurables, "mybatisx.sqlLanguage"));
        assertEquals("SQL 智能补全", findConfigurableDisplayName(rootConfigurables, "mybatisx.sqlCompletion"));
        assertEquals("代码生成", findConfigurableDisplayName(rootConfigurables, "mybatisx.codeGeneration"));
        assertEquals("SQL 格式化", findConfigurableDisplayName(rootConfigurables, "mybatisx.sqlFormatter"));
        assertEquals("SQL 着色与校验", findConfigurableDisplayName(rootConfigurables, "mybatisx.sqlHighlighting"));
        assertEquals("数据源配置", findConfigurableDisplayName(rootConfigurables, "mybatisx.dataSources"));
        assertEquals("结果复制 / 提取器", findConfigurableDisplayName(rootConfigurables, "mybatisx.dataExtractor"));
        assertEquals("Excel 导出", findConfigurableDisplayName(rootConfigurables, "mybatisx.excelExport"));
        assertEquals("模板设置", findConfigurableDisplayName(rootConfigurables, "mybatisx.templateSettings"));
        assertEquals("类型映射设置", findConfigurableDisplayName(rootConfigurables, "mybatisx.typeMappingSettings"));

        settings.setLanguageOption(PluginLanguage.ENGLISH);
        assertEquals("Data Sources & Query", findConfigurableDisplayName(rootConfigurables, "mybatisx.dataSourceQuery"));
        assertEquals("SQL Language & Editing", findConfigurableDisplayName(rootConfigurables, "mybatisx.sqlLanguage"));
        assertEquals("SQL Smart Completion", findConfigurableDisplayName(rootConfigurables, "mybatisx.sqlCompletion"));
        assertEquals("Code Generation", findConfigurableDisplayName(rootConfigurables, "mybatisx.codeGeneration"));
        assertEquals("SQL Formatter", findConfigurableDisplayName(rootConfigurables, "mybatisx.sqlFormatter"));
        assertEquals("SQL Highlighting & Validation", findConfigurableDisplayName(rootConfigurables, "mybatisx.sqlHighlighting"));
        assertEquals("Data Sources", findConfigurableDisplayName(rootConfigurables, "mybatisx.dataSources"));
        assertEquals("Result Copy / Extractors", findConfigurableDisplayName(rootConfigurables, "mybatisx.dataExtractor"));
        assertEquals("Excel Export", findConfigurableDisplayName(rootConfigurables, "mybatisx.excelExport"));
        assertEquals("Templates Settings", findConfigurableDisplayName(rootConfigurables, "mybatisx.templateSettings"));
        assertEquals("Type Mapping Settings", findConfigurableDisplayName(rootConfigurables, "mybatisx.typeMappingSettings"));
    }

    private static String findConfigurableDisplayName(java.util.List<Configurable> configurables, String targetId) {
        for (Configurable configurable : configurables) {
            if (configurable instanceof SearchableConfigurable searchable && targetId.equals(searchable.getId())) {
                return configurable.getDisplayName();
            }
            if (configurable instanceof Configurable.Composite composite) {
                String nested = findConfigurableDisplayName(java.util.Arrays.asList(composite.getConfigurables()), targetId);
                if (nested != null) {
                    return nested;
                }
            }
        }
        return null;
    }

    private static SqlFormatterSettingsPanel extractFormatterPanelViaConfigurable(SqlFormatterConfigurable configurable) {
        return extractField(configurable, "panel", SqlFormatterSettingsPanel.class);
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

    private static Presentation updateActionPresentation(com.intellij.openapi.actionSystem.AnAction action) {
        AnActionEvent event = AnActionEvent.createEvent(
            action,
            DataContext.EMPTY_CONTEXT,
            new Presentation(),
            "test",
            ActionUiKind.NONE,
            null
        );
        action.update(event);
        return event.getPresentation();
    }

    private static MybatisSettingForm extractFormViaConfigurable(MybatisConfigurable configurable) {
        return extractField(configurable, "mybatisSettingForm", MybatisSettingForm.class);
    }

    private static Properties loadProperties(String resourcePath) throws IOException {
        Properties props = new Properties();
        try (InputStream stream = MybatisXLocalizationTest.class.getResourceAsStream(resourcePath)) {
            assertNotNull("Missing resource: " + resourcePath, stream);
            props.load(new InputStreamReader(stream, StandardCharsets.UTF_8));
        }
        return props;
    }
}
