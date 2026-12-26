package com.baomidou.plugin.idea.mybatisx.ui;

import com.baomidou.plugin.idea.mybatisx.generate.setting.TemplateSettingsConfigurable;
import com.baomidou.plugin.idea.mybatisx.generate.setting.TemplateSettingsPanel;
import com.baomidou.plugin.idea.mybatisx.generate.typemapping.TypeMappingSettingsConfigurable;
import com.baomidou.plugin.idea.mybatisx.generate.typemapping.TypeMappingSettingsPanel;
import com.baomidou.plugin.idea.mybatisx.generate.ui.CodeGenerateUI;
import com.baomidou.plugin.idea.mybatisx.generate.ui.TablePreviewUI;
import com.baomidou.plugin.idea.mybatisx.format.config.SqlHighlightingMode;
import com.baomidou.plugin.idea.mybatisx.setting.MybatisConfigurable;
import com.baomidou.plugin.idea.mybatisx.setting.MybatisSettingForm;
import com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings;
import com.baomidou.plugin.idea.mybatisx.setting.PluginLanguage;
import com.baomidou.plugin.idea.mybatisx.setting.SqlFormatterConfigurable;
import com.baomidou.plugin.idea.mybatisx.setting.SqlFormatterSettingsPanel;
import com.baomidou.plugin.idea.mybatisx.setting.SqlHighlightingConfigurable;
import com.baomidou.plugin.idea.mybatisx.setting.SqlHighlightingSettingsPanel;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;

import javax.swing.JComponent;
import java.awt.Component;
import java.awt.Container;
import java.util.ArrayList;
import java.util.List;

/**
 * Verifies {@link HelpTutorialButton} integration, i18n resolution, and enabled state across settings panels.
 */
public class HelpTutorialButtonTest extends LightJavaCodeInsightFixtureTestCase {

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

    public void testAllSettingsPanelsContainLocalizedHelpTutorialButtons() {
        MybatisXSettings settings = MybatisXSettings.getInstance();
        settings.setLanguageOption(PluginLanguage.CHINESE);

        MybatisConfigurable mainConfigurable = new MybatisConfigurable();
        SqlFormatterConfigurable sqlConfigurable = new SqlFormatterConfigurable();
        SqlHighlightingConfigurable sqlHighlightingConfigurable = new SqlHighlightingConfigurable();
        TemplateSettingsConfigurable templateConfigurable = new TemplateSettingsConfigurable();
        TypeMappingSettingsConfigurable typeMappingConfigurable = new TypeMappingSettingsConfigurable();
        try {
            JComponent mainRoot = mainConfigurable.createComponent();
            JComponent sqlRoot = sqlConfigurable.createComponent();
            JComponent sqlHighlightingRoot = sqlHighlightingConfigurable.createComponent();
            JComponent templateRoot = templateConfigurable.createComponent();
            JComponent typeMappingRoot = typeMappingConfigurable.createComponent();

            List<HelpTutorialButton> mainButtons = collectHelpButtons(mainRoot);
            List<HelpTutorialButton> sqlButtons = collectHelpButtons(sqlRoot);
            List<HelpTutorialButton> sqlHighlightingButtons = collectHelpButtons(sqlHighlightingRoot);
            List<HelpTutorialButton> templateButtons = collectHelpButtons(templateRoot);
            List<HelpTutorialButton> typeMappingButtons = collectHelpButtons(typeMappingRoot);
            List<HelpTutorialButton> codeGenButtons = collectHelpButtons(new CodeGenerateUI().getRootPanel());
            List<HelpTutorialButton> tablePreviewButtons = collectHelpButtons(new TablePreviewUI().getRootPanel());
            List<HelpTutorialButton> smartJpaButtons = collectHelpButtons(new SmartJpaAdvanceUI().getRootPanel());

            assertEquals(4, mainButtons.size());
            assertTrue("Expected at least 8 help buttons on SQL Formatter panel", sqlButtons.size() >= 8);
            assertEquals(6, sqlHighlightingButtons.size());
            assertEquals(3, templateButtons.size());
            assertEquals(1, typeMappingButtons.size());
            assertEquals(3, codeGenButtons.size());
            assertEquals(2, tablePreviewButtons.size());
            assertEquals(1, smartJpaButtons.size());

            List<HelpTutorialButton> allButtons = new ArrayList<>();
            allButtons.addAll(mainButtons);
            allButtons.addAll(sqlButtons);
            allButtons.addAll(sqlHighlightingButtons);
            allButtons.addAll(templateButtons);
            allButtons.addAll(typeMappingButtons);
            allButtons.addAll(codeGenButtons);
            allButtons.addAll(tablePreviewButtons);
            allButtons.addAll(smartJpaButtons);

            for (HelpTutorialButton btn : allButtons) {
                assertNotNull("Help icon must be set", btn.getIcon());
                assertFalse("Title must resolve in Chinese: " + btn.getTitleKey(),
                    btn.getTutorialTitle().equals(btn.getTitleKey()));
                assertFalse("Body must resolve in Chinese: " + btn.getBodyKey(),
                    btn.getTutorialBodyHtml().equals(btn.getBodyKey()));
                assertFalse(btn.getTutorialTitle().isBlank());
                assertFalse(btn.getTutorialBodyHtml().isBlank());
                btn.doClick();
            }

            // Switch to English and verify live language updates on main form & child configurables
            MybatisSettingForm form = extractField(mainConfigurable, "mybatisSettingForm", MybatisSettingForm.class);
            form.languageComboBox.setSelectedItem(PluginLanguage.ENGLISH);
            mainConfigurable.apply();

            assertTrue(
                "Expected patterns tutorial button on main form",
                mainButtons.stream().anyMatch(b -> "New Mapper Pattern Keywords".equals(b.getTutorialTitle()))
            );
            assertEquals("SQL Formatter & .sqlformat Guide", sqlButtons.get(0).getTutorialTitle());
            assertEquals("Built-in SQL Highlighting Mode", sqlHighlightingButtons.get(0).getTutorialTitle());
            assertEquals("Code Generation Templates Guide", templateButtons.get(0).getTutorialTitle());
            assertEquals("Type Mapping Tutorial", typeMappingButtons.get(0).getTutorialTitle());

            for (HelpTutorialButton btn : sqlHighlightingButtons) {
                assertFalse("Title must resolve in English: " + btn.getTitleKey(),
                    btn.getTutorialTitle().equals(btn.getTitleKey()));
                assertFalse("Body must resolve in English: " + btn.getBodyKey(),
                    btn.getTutorialBodyHtml().equals(btn.getBodyKey()));
            }
            for (HelpTutorialButton btn : mainButtons) {
                assertFalse("Title must resolve in English: " + btn.getTitleKey(),
                    btn.getTutorialTitle().equals(btn.getTitleKey()));
                assertFalse("Body must resolve in English: " + btn.getBodyKey(),
                    btn.getTutorialBodyHtml().equals(btn.getBodyKey()));
            }
        } finally {
            mainConfigurable.disposeUIResources();
            sqlConfigurable.disposeUIResources();
            sqlHighlightingConfigurable.disposeUIResources();
            templateConfigurable.disposeUIResources();
            typeMappingConfigurable.disposeUIResources();
        }
    }

    public void testSqlFormatterHelpButtonsRemainEnabledWhenFormattingDisabled() {
        SqlFormatterSettingsPanel panel = new SqlFormatterSettingsPanel();
        try {
            panel.setSqlFormattingEnabled(false);
            List<HelpTutorialButton> buttons = collectHelpButtons(panel.getRootPanel());
            assertFalse(buttons.isEmpty());
            for (HelpTutorialButton btn : buttons) {
                assertTrue("Help tutorial button should stay enabled even when formatter is disabled", btn.isEnabled());
            }
        } finally {
            panel.dispose();
        }
    }

    public void testSqlHighlightingHelpButtonsRemainEnabledWhenHighlightingDisabled() {
        SqlHighlightingSettingsPanel panel = new SqlHighlightingSettingsPanel();
        try {
            panel.setSqlHighlightingMode(SqlHighlightingMode.DISABLED);
            List<HelpTutorialButton> buttons = collectHelpButtons(panel.getRootPanel());
            assertEquals(6, buttons.size());
            for (HelpTutorialButton btn : buttons) {
                assertTrue("Help tutorial button should stay enabled even when highlighting is disabled", btn.isEnabled());
            }
        } finally {
            panel.dispose();
        }
    }

    public void testTemplateAndTypeMappingPanelsStandaloneHelpButtons() {
        MybatisXSettings.getInstance().setLanguageOption(PluginLanguage.ENGLISH);
        TemplateSettingsPanel templatePanel = new TemplateSettingsPanel();
        templatePanel.applyTexts();
        List<HelpTutorialButton> templateButtons = collectHelpButtons(templatePanel.getRootPanel());
        assertEquals(3, templateButtons.size());
        assertEquals("Code Generation Templates Guide", templateButtons.get(0).getTutorialTitle());

        TypeMappingSettingsPanel typePanel = new TypeMappingSettingsPanel();
        typePanel.applyTexts();
        List<HelpTutorialButton> typeButtons = collectHelpButtons(typePanel.getRootPanel());
        assertEquals(1, typeButtons.size());
        assertEquals("Type Mapping Tutorial", typeButtons.get(0).getTutorialTitle());
    }

    private static List<HelpTutorialButton> collectHelpButtons(Component root) {
        List<HelpTutorialButton> result = new ArrayList<>();
        collectHelpButtonsRecursive(root, result);
        return result;
    }

    private static void collectHelpButtonsRecursive(Component component, List<HelpTutorialButton> out) {
        if (component instanceof HelpTutorialButton btn) {
            out.add(btn);
        }
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                collectHelpButtonsRecursive(child, out);
            }
        }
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
