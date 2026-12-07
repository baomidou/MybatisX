package com.baomidou.plugin.idea.mybatisx.generate.setting;

import com.baomidou.plugin.idea.mybatisx.generate.dto.TemplateSettingDTO;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.setting.PluginLanguage;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import com.intellij.ui.JBSplitter;
import com.intellij.ui.components.JBLabel;

import javax.swing.JPanel;
import java.awt.BorderLayout;

public class TemplateSettingsPanelTest extends LightJavaCodeInsightFixtureTestCase {

    public void testIsDomainTemplateMatchesOnlyDomainConfigName() {
        assertFalse(TemplateSettingsPanel.isDomainTemplate(null));

        TemplateSettingDTO mapper = new TemplateSettingDTO();
        mapper.setConfigName("mapperInterface");
        mapper.setConfigFile("mapperInterface.ftl");
        assertFalse(TemplateSettingsPanel.isDomainTemplate(mapper));

        TemplateSettingDTO domain = new TemplateSettingDTO();
        domain.setConfigName("domain");
        domain.setConfigFile("domain.ftl");
        assertTrue(TemplateSettingsPanel.isDomainTemplate(domain));
    }

    public void testDomainNoticePanelPlacedAtBottomOfRightPanelAndLocalized() {
        TemplateSettingsPanel panel = new TemplateSettingsPanel();
        panel.applyTexts();

        JBSplitter splitter = (JBSplitter) ((BorderLayout) panel.getRootPanel().getLayout())
            .getLayoutComponent(BorderLayout.CENTER);
        JPanel metadataPanel = (JPanel) splitter.getSecondComponent();
        JPanel noticePanel = (JPanel) ((BorderLayout) metadataPanel.getLayout())
            .getLayoutComponent(BorderLayout.SOUTH);

        assertNotNull(noticePanel);
        assertFalse(noticePanel.isVisible());

        JBLabel noticeLabel = (JBLabel) ((BorderLayout) noticePanel.getLayout())
            .getLayoutComponent(BorderLayout.CENTER);
        assertNotNull(noticeLabel);
        assertFalse(noticeLabel.getText().isBlank());

        String zhNotice = MybatisXBundle.message(PluginLanguage.CHINESE, "template.notice.customDomain");
        String enNotice = MybatisXBundle.message(PluginLanguage.ENGLISH, "template.notice.customDomain");
        assertTrue(zhNotice.contains("不可用"));
        assertTrue(zhNotice.contains("以模板为准"));
        assertTrue(enNotice.contains("Disabled Options"));
        assertTrue(enNotice.contains("Governed by Template"));
        assertEquals(MybatisXBundle.message("template.notice.customDomain"), noticeLabel.getText());
    }
}
