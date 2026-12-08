package com.baomidou.plugin.idea.mybatisx.generate.setting;

import com.baomidou.plugin.idea.mybatisx.generate.dto.TemplateSettingDTO;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.setting.PluginLanguage;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import com.intellij.ui.JBSplitter;
import com.intellij.util.ui.JBUI;

import javax.swing.JEditorPane;
import javax.swing.JPanel;
import javax.swing.Scrollable;
import java.awt.BorderLayout;
import java.awt.Dimension;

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

    public void testDomainNoticePanelAdaptiveWidthAndNarrowerLeftTree() {
        TemplateSettingsPanel panel = new TemplateSettingsPanel();
        panel.applyTexts();

        assertTrue(panel.getRootPanel() instanceof Scrollable);
        assertTrue(((Scrollable) panel.getRootPanel()).getScrollableTracksViewportWidth());

        JBSplitter splitter = (JBSplitter) ((BorderLayout) panel.getRootPanel().getLayout())
            .getLayoutComponent(BorderLayout.CENTER);
        assertEquals(0.28f, splitter.getProportion(), 0.001f);

        JPanel metadataPanel = (JPanel) splitter.getSecondComponent();
        JPanel noticePanel = (JPanel) ((BorderLayout) metadataPanel.getLayout())
            .getLayoutComponent(BorderLayout.SOUTH);

        assertNotNull(noticePanel);
        assertFalse(noticePanel.isVisible());

        JEditorPane noticePane = (JEditorPane) ((BorderLayout) noticePanel.getLayout())
            .getLayoutComponent(BorderLayout.CENTER);
        assertNotNull(noticePane);
        assertFalse(noticePane.getText().isBlank());

        Dimension preferred = noticePane.getPreferredSize();
        assertTrue("Notice preferred width should stay compact to avoid horizontal scrollbars",
            preferred.width <= JBUI.scale(150));
        assertTrue("Notice preferred height should expand for wrapped text",
            preferred.height > JBUI.scale(40));

        String zhNotice = MybatisXBundle.message(PluginLanguage.CHINESE, "template.notice.customDomain");
        String enNotice = MybatisXBundle.message(PluginLanguage.ENGLISH, "template.notice.customDomain");
        assertTrue(zhNotice.contains("不可用"));
        assertTrue(zhNotice.contains("以模板为准"));
        assertTrue(enNotice.contains("Disabled Options"));
        assertTrue(enNotice.contains("Governed by Template"));
    }
}
