package com.baomidou.plugin.idea.mybatisx.generate.ui;

import com.baomidou.plugin.idea.mybatisx.generate.dto.ConfigSetting;
import com.baomidou.plugin.idea.mybatisx.generate.dto.DomainInfo;
import com.baomidou.plugin.idea.mybatisx.generate.dto.GenerateConfig;
import com.baomidou.plugin.idea.mybatisx.generate.dto.TemplateAnnotationType;
import com.baomidou.plugin.idea.mybatisx.generate.dto.TemplateSettingDTO;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import com.intellij.ui.components.JBLabel;

import javax.swing.AbstractButton;
import javax.swing.ButtonGroup;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Tests template-to-option UI linkage in {@link CodeGenerateUI}.
 */
public class CodeGenerateUITest extends LightJavaCodeInsightFixtureTestCase {

    public void testHasCustomDomainTemplateDetection() {
        assertFalse(CodeGenerateUI.hasCustomDomainTemplate(null));

        ConfigSetting empty = new ConfigSetting();
        empty.setTemplateSettingDTOList(Collections.emptyList());
        assertFalse(CodeGenerateUI.hasCustomDomainTemplate(empty));

        assertFalse(CodeGenerateUI.hasCustomDomainTemplate(
            createConfigSetting("mybatis-plus3", "mapperInterface", "mapperInterface.ftl", Set.of("mapperInterface.ftl"))
        ));
        assertFalse(CodeGenerateUI.hasCustomDomainTemplate(
            createConfigSetting("custom-vo", "vo", "vo.ftl", Set.of("vo.ftl"))
        ));
        assertFalse(CodeGenerateUI.hasCustomDomainTemplate(
            createConfigSetting("missing-file", "domain", "domain.ftl", Set.of("mapperInterface.ftl"))
        ));
        assertTrue(CodeGenerateUI.hasCustomDomainTemplate(
            createConfigSetting("custom-model-swagger", "domain", "domain.ftl", Set.of("domain.ftl"))
        ));
    }

    public void testCustomDomainTemplateDisablesBuiltInEntityOptionsWithoutLosingSelections() {
        CodeGenerateUI ui = new CodeGenerateUI();
        GenerateConfig config = createDefaultConfig();
        DomainInfo domainInfo = createDomainInfo();
        Map<String, ConfigSetting> settings = new LinkedHashMap<>();
        settings.put("mybatis-plus3",
            createConfigSetting("mybatis-plus3", "mapperInterface", "mapperInterface.ftl", Set.of("mapperInterface.ftl")));
        settings.put("custom-model-swagger",
            createConfigSetting("custom-model-swagger", "domain", "domain.ftl", Set.of("domain.ftl")));

        ui.fillData(getProject(), config, domainInfo, "mybatis-plus3", settings);

        JRadioButton jpaRadio = extractField(ui, "JPARadioButton", JRadioButton.class);
        JRadioButton noneRadio = extractField(ui, "noneRadioButton", JRadioButton.class);
        JCheckBox lombokCheckBox = extractField(ui, "lombokCheckBox", JCheckBox.class);
        JCheckBox commentCheckBox = extractField(ui, "commentCheckBox", JCheckBox.class);
        JCheckBox toStringCheckBox = extractField(ui, "toStringHashCodeEqualsCheckBox", JCheckBox.class);
        JCheckBox actualColumnAnnotationCheckBox = extractField(ui, "useActualColumnAnnotationInjectCheckBox", JCheckBox.class);
        JCheckBox needsModelCheckBox = extractField(ui, "needsModelCheckBox", JCheckBox.class);
        JCheckBox serializableCheckBox = extractField(ui, "serializableCheckBox", JCheckBox.class);
        JCheckBox actualColumnCheckBox = extractField(ui, "actualColumnCheckBox", JCheckBox.class);
        JCheckBox jsr310CheckBox = extractField(ui, "JSR310DateAPICheckBox", JCheckBox.class);
        JCheckBox needJdbcTypeCheckBox = extractField(ui, "needJdbcTypeCheckBox", JCheckBox.class);
        JComboBox<?> typeMappingComboBox = extractField(ui, "typeMappingComboBox", JComboBox.class);
        JBLabel noticeLabel = extractField(ui, "domainTemplateNoticeLabel", JBLabel.class);

        // Initially on mybatis-plus3: all entity options enabled and notice hidden
        assertTrue(jpaRadio.isSelected());
        assertTrue(lombokCheckBox.isSelected());
        assertTrue(jpaRadio.isEnabled());
        assertTrue(noneRadio.isEnabled());
        assertTrue(lombokCheckBox.isEnabled());
        assertTrue(commentCheckBox.isEnabled());
        assertTrue(toStringCheckBox.isEnabled());
        assertTrue(actualColumnAnnotationCheckBox.isEnabled());
        assertTrue(needsModelCheckBox.isEnabled());
        assertTrue(serializableCheckBox.isEnabled());
        assertFalse(noticeLabel.isVisible());

        // Switch to custom-model-swagger: built-in entity options disabled, notice shown, selections preserved
        JRadioButton swaggerRadio = findTemplateRadio(ui, "custom-model-swagger");
        assertNotNull(swaggerRadio);
        assertNotNull(swaggerRadio.getToolTipText());
        swaggerRadio.doClick();

        assertFalse(jpaRadio.isEnabled());
        assertFalse(noneRadio.isEnabled());
        assertFalse(lombokCheckBox.isEnabled());
        assertFalse(commentCheckBox.isEnabled());
        assertFalse(toStringCheckBox.isEnabled());
        assertFalse(actualColumnAnnotationCheckBox.isEnabled());
        assertFalse(needsModelCheckBox.isEnabled());
        assertFalse(serializableCheckBox.isEnabled());
        assertNotNull(lombokCheckBox.getToolTipText());
        assertTrue(noticeLabel.isVisible());

        // Options that still affect template ClassInfo/FieldInfo or XML remain enabled
        assertTrue(actualColumnCheckBox.isEnabled());
        assertTrue(jsr310CheckBox.isEnabled());
        assertTrue(needJdbcTypeCheckBox.isEnabled());
        assertTrue(typeMappingComboBox.isEnabled());

        // Preserved selections still round-trip through refreshGenerateConfig
        GenerateConfig refreshed = new GenerateConfig();
        ui.refreshGenerateConfig(refreshed);
        assertEquals(TemplateAnnotationType.JPA.name(), refreshed.getAnnotationType());
        assertTrue(refreshed.isUseLombokPlugin());
        assertEquals("custom-model-swagger", refreshed.getTemplatesName());

        // Switch back to mybatis-plus3: controls re-enabled and notice hidden
        JRadioButton mp3Radio = findTemplateRadio(ui, "mybatis-plus3");
        assertNotNull(mp3Radio);
        assertNull(mp3Radio.getToolTipText());
        mp3Radio.doClick();

        assertTrue(jpaRadio.isEnabled());
        assertTrue(lombokCheckBox.isEnabled());
        assertNull(lombokCheckBox.getToolTipText());
        assertTrue(jpaRadio.isSelected());
        assertTrue(lombokCheckBox.isSelected());
        assertFalse(noticeLabel.isVisible());

        // Calling fillData a second time (Previous -> Next) does not duplicate templateExtraPanel children
        JPanel templateExtraPanel = extractField(ui, "templateExtraPanel", JPanel.class);
        int componentCountBefore = templateExtraPanel.getComponentCount();
        ui.fillData(getProject(), refreshed, domainInfo, "mybatis-plus3", settings);
        assertEquals(componentCountBefore, templateExtraPanel.getComponentCount());
        assertTrue(noticeLabel.isVisible());
    }

    public void testAnnotationRoundTripBooleanResetAndDomainTableValues() {
        CodeGenerateUI ui = new CodeGenerateUI();
        DomainInfo domainInfo = createDomainInfo();
        Map<String, ConfigSetting> settings = new LinkedHashMap<>();
        settings.put("custom-domain",
            createConfigSetting("custom-domain", "domain", "domain.ftl", Set.of("domain.ftl")));

        for (TemplateAnnotationType type : TemplateAnnotationType.values()) {
            GenerateConfig config = new GenerateConfig();
            config.setAnnotationType(type.name());
            config.setUseLombokPlugin(type == TemplateAnnotationType.JPA);
            config.setNeedsComment(type == TemplateAnnotationType.MYBATIS_PLUS3);
            config.setTemplatesName("custom-domain");

            ui.fillData(getProject(), config, domainInfo, "custom-domain", settings);

            GenerateConfig refreshed = new GenerateConfig();
            ui.refreshGenerateConfig(refreshed);
            assertEquals(type.name(), refreshed.getAnnotationType());
            assertEquals(type == TemplateAnnotationType.JPA, refreshed.isUseLombokPlugin());
            assertEquals(type == TemplateAnnotationType.MYBATIS_PLUS3, refreshed.isNeedsComment());
            assertEquals(1, ui.model.getRowCount());
            assertEquals("com.example.domain", ui.model.getValueAt(0, 3));
        }
    }

    public void testDomainTemplatePreservesKotlinSuffix() {
        CodeGenerateUI ui = new CodeGenerateUI();
        DomainInfo domainInfo = createDomainInfo();
        domainInfo.setBasePath("src/main/kotlin");
        domainInfo.setFileName("${domain.fileName}");

        ConfigSetting kotlinSetting = createConfigSetting("mybatis-plus3-kotlin", "domain", "domain.ftl", Set.of("domain.ftl"));
        kotlinSetting.getTemplateSettingDTOList().getFirst().setSuffix(".kt");

        Map<String, ConfigSetting> settings = new LinkedHashMap<>();
        settings.put("mybatis-plus3-kotlin", kotlinSetting);

        GenerateConfig config = new GenerateConfig();
        config.setTemplatesName("mybatis-plus3-kotlin");

        ui.fillData(getProject(), config, domainInfo, "mybatis-plus3-kotlin", settings);

        GenerateConfig refreshed = new GenerateConfig();
        ui.refreshGenerateConfig(refreshed);
        assertEquals(1, refreshed.getModuleUIInfoList().size());
        var domainModule = refreshed.getModuleUIInfoList().getFirst();
        assertEquals("domain", domainModule.getConfigName());
        assertEquals(".kt", domainModule.getSuffix());
        assertEquals("${domain.fileName}.kt", domainModule.getFileNameWithSuffix());
    }

    public void testModulePathColumnSetValueAndResolveModuleDirectory() {
        CodeGenerateUI ui = new CodeGenerateUI();
        GenerateConfig config = createDefaultConfig();
        DomainInfo domainInfo = createDomainInfo();
        Map<String, ConfigSetting> settings = new LinkedHashMap<>();
        settings.put("mybatis-plus3",
            createConfigSetting("mybatis-plus3", "mapperInterface", "mapperInterface.ftl", Set.of("mapperInterface.ftl")));

        ui.fillData(getProject(), config, domainInfo, "mybatis-plus3", settings);

        @SuppressWarnings("unchecked")
        com.intellij.util.ui.ListTableModel<com.baomidou.plugin.idea.mybatisx.generate.dto.ModuleInfoGo> tableModel =
            extractField(ui, "model", com.intellij.util.ui.ListTableModel.class);
        com.intellij.util.ui.ColumnInfo<com.baomidou.plugin.idea.mybatisx.generate.dto.ModuleInfoGo, String> modulePathCol =
            (com.intellij.util.ui.ColumnInfo<com.baomidou.plugin.idea.mybatisx.generate.dto.ModuleInfoGo, String>) tableModel.getColumnInfos()[1];
        var item = tableModel.getRowValue(0);

        modulePathCol.setValue(item, "/custom/module/dir");
        assertEquals("/custom/module/dir", item.getModulePath());

        String resolvedDir = CodeGenerateUI.resolveModuleDirectoryPath(getModule());
        assertFalse(resolvedDir.endsWith(".iml"));
        assertFalse(resolvedDir.isEmpty());
    }

    private static JRadioButton findTemplateRadio(CodeGenerateUI ui, String name) {
        ButtonGroup group = extractField(ui, "templateButtonGroup", ButtonGroup.class);
        Enumeration<AbstractButton> elements = group.getElements();
        while (elements.hasMoreElements()) {
            AbstractButton button = elements.nextElement();
            if (name.equals(button.getText()) && button instanceof JRadioButton radio) {
                return radio;
            }
        }
        return null;
    }

    private static GenerateConfig createDefaultConfig() {
        GenerateConfig config = new GenerateConfig();
        config.setAnnotationType(TemplateAnnotationType.JPA.name());
        config.setUseLombokPlugin(true);
        config.setNeedsModel(true);
        config.setTemplatesName("mybatis-plus3");
        return config;
    }

    private static DomainInfo createDomainInfo() {
        DomainInfo info = new DomainInfo();
        info.setModulePath(".");
        info.setBasePath("src/main/java");
        info.setBasePackage("com.example");
        info.setRelativePackage("domain");
        info.setEncoding("UTF-8");
        info.setFileName("User");
        return info;
    }

    private static ConfigSetting createConfigSetting(String name,
                                                     String configName,
                                                     String configFile,
                                                     Set<String> existsFileNames) {
        TemplateSettingDTO dto = new TemplateSettingDTO();
        dto.setConfigName(configName);
        dto.setConfigFile(configFile);
        dto.setFileName("${domain.fileName}");
        dto.setSuffix(".java");
        dto.setPackageName("${domain.basePackage}");
        dto.setEncoding("UTF-8");
        dto.setBasePath("src/main/java");
        dto.setExistsFileNames(existsFileNames);

        ConfigSetting setting = new ConfigSetting();
        setting.setName(name);
        setting.setPath(".");
        setting.setTemplateSettingDTOList(List.of(dto));
        return setting;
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
