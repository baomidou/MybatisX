package com.baomidou.plugin.idea.mybatisx.generate.setting;

import com.baomidou.plugin.idea.mybatisx.generate.dto.TemplateSettingDTO;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.setting.PluginLanguage;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import com.intellij.ui.JBSplitter;

import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.Scrollable;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Dimension;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;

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

    public void testDomainNoticeCardAlignedToInputColumnWithZeroPreferredSize() {
        TemplateSettingsPanel panel = new TemplateSettingsPanel();
        panel.applyTexts();

        assertTrue(panel.getRootPanel() instanceof Scrollable);
        assertTrue(((Scrollable) panel.getRootPanel()).getScrollableTracksViewportWidth());
        assertFalse(panel.isDomainNoticeVisible());

        JBSplitter splitter = (JBSplitter) ((BorderLayout) panel.getRootPanel().getLayout())
            .getLayoutComponent(BorderLayout.CENTER);
        assertEquals(0.28f, splitter.getProportion(), 0.001f);

        JPanel metadataPanel = (JPanel) splitter.getSecondComponent();
        JPanel form = (JPanel) ((BorderLayout) metadataPanel.getLayout())
            .getLayoutComponent(BorderLayout.CENTER);
        GridBagLayout formLayout = (GridBagLayout) form.getLayout();

        JPanel noticeCardPanel = null;
        for (int i = 0; i < form.getComponentCount(); i++) {
            if (form.getComponent(i) instanceof JPanel && ((JPanel) form.getComponent(i)).getLayout() instanceof CardLayout) {
                noticeCardPanel = (JPanel) form.getComponent(i);
                GridBagConstraints gbc = formLayout.getConstraints(noticeCardPanel);
                assertEquals(0, gbc.gridx);
                assertEquals(2, gbc.gridwidth);
                assertEquals(GridBagConstraints.BOTH, gbc.fill);
                break;
            }
        }
        assertNotNull(noticeCardPanel);
        assertEquals(new Dimension(0, 0), noticeCardPanel.getPreferredSize());
        assertEquals(new Dimension(0, 0), noticeCardPanel.getMinimumSize());

        JPanel noticeWrapper = (JPanel) noticeCardPanel.getComponent(1);
        JPanel noticePanel = (JPanel) ((BorderLayout) noticeWrapper.getLayout())
            .getLayoutComponent(BorderLayout.SOUTH);
        JTextArea noticeArea = (JTextArea) ((BorderLayout) noticePanel.getLayout())
            .getLayoutComponent(BorderLayout.CENTER);
        assertNotNull(noticeArea);
        assertTrue(noticeArea.getLineWrap());
        assertTrue(noticeArea.getWrapStyleWord());
        assertFalse(noticeArea.isEditable());
        assertFalse(noticeArea.getText().isBlank());

        String zhNotice = MybatisXBundle.message(PluginLanguage.CHINESE, "template.notice.customDomain");
        String enNotice = MybatisXBundle.message(PluginLanguage.ENGLISH, "template.notice.customDomain");
        assertTrue(zhNotice.contains("不可用"));
        assertTrue(zhNotice.contains("以模板为准"));
        assertTrue(enNotice.contains("Disabled Options"));
        assertTrue(enNotice.contains("Governed by Template"));
    }
}
