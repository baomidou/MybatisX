package com.baomidou.plugin.idea.mybatisx.generate.setting;

import com.baomidou.plugin.idea.mybatisx.generate.typemapping.TypeMappingSettingsConfigurable;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings;
import com.baomidou.plugin.idea.mybatisx.setting.SettingsSessionContext;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.options.SearchableConfigurable;
import com.intellij.ui.JBColor;
import com.intellij.ui.TitledSeparator;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.awt.event.ActionListener;

/**
 * Parent Settings group under {@code Settings -> Tools -> MybatisX -> Code Generation},
 * organizing {@link TemplateSettingsConfigurable} and {@link TypeMappingSettingsConfigurable}.
 */
public class CodeGenerationGroupConfigurable implements SearchableConfigurable, Configurable.Composite {

    public static final String ID = "mybatisx.codeGeneration";

    private final MybatisXSettings settings;
    private Configurable[] children;
    private JPanel rootPanel;
    private JBLabel introLabel;
    private TitledSeparator subpagesSeparator;
    private JBLabel templateSummaryLabel;
    private ActionLink openTemplatesLink;
    private JBLabel typeMappingSummaryLabel;
    private ActionLink openTypeMappingLink;
    private Runnable languageChangeListener;

    public CodeGenerationGroupConfigurable() {
        this.settings = MybatisXSettings.getInstance();
    }

    @Override
    public @NotNull String getId() {
        return ID;
    }

    @Override
    public @Nls String getDisplayName() {
        return MybatisXBundle.message("settings.codeGeneration.displayName");
    }

    @Override
    public Configurable @NotNull [] getConfigurables() {
        if (children == null) {
            children = new Configurable[]{
                new TemplateSettingsConfigurable(),
                new TypeMappingSettingsConfigurable()
            };
        }
        return children;
    }

    @Override
    public @Nullable JComponent createComponent() {
        if (rootPanel == null) {
            introLabel = new JBLabel("", AllIcons.General.Information, SwingConstants.LEFT);
            introLabel.setFont(JBUI.Fonts.smallFont());
            JPanel banner = new JPanel(new BorderLayout(JBUI.scale(6), 0));
            banner.setBackground(SettingsSessionContext.INFO_BANNER_BG);
            banner.setBorder(JBUI.Borders.compound(
                JBUI.Borders.customLine(JBColor.border()),
                JBUI.Borders.empty(6, 10)
            ));
            banner.add(introLabel, BorderLayout.CENTER);

            subpagesSeparator = new TitledSeparator();
            templateSummaryLabel = new JBLabel();
            templateSummaryLabel.setFont(JBFont.label());
            openTemplatesLink = new ActionLink("", (ActionListener) e ->
                SettingsSessionContext.navigateToConfigurable(rootPanel, "mybatisx.templateSettings"));

            typeMappingSummaryLabel = new JBLabel();
            typeMappingSummaryLabel.setFont(JBFont.label());
            openTypeMappingLink = new ActionLink("", (ActionListener) e ->
                SettingsSessionContext.navigateToConfigurable(rootPanel, "mybatisx.typeMappingSettings"));

            JPanel card = new JPanel(new GridLayout(2, 1, 0, JBUI.scale(8)));
            card.setBorder(JBUI.Borders.compound(
                JBUI.Borders.customLine(JBColor.border()),
                JBUI.Borders.empty(10, 12)
            ));
            card.setBackground(UIUtil.getPanelBackground());
            card.add(buildRow(templateSummaryLabel, openTemplatesLink));
            card.add(buildRow(typeMappingSummaryLabel, openTypeMappingLink));

            rootPanel = FormBuilder.createFormBuilder()
                .addComponent(banner)
                .addVerticalGap(8)
                .addComponent(subpagesSeparator)
                .addComponent(card)
                .addComponentFillVertically(new JPanel(), 0)
                .getPanel();
            rootPanel.setBorder(JBUI.Borders.empty(6, 10));
        }
        if (languageChangeListener == null) {
            languageChangeListener = this::applyTexts;
            settings.addLanguageChangeListener(languageChangeListener);
        }
        applyTexts();
        return rootPanel;
    }

    private static @NotNull JPanel buildRow(@NotNull JBLabel label, @NotNull ActionLink link) {
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(8), 0));
        row.setOpaque(false);
        row.add(label);
        row.add(link);
        return row;
    }

    private void applyTexts() {
        if (rootPanel == null) {
            return;
        }
        introLabel.setText("<html>" + MybatisXBundle.message("settings.codeGeneration.intro") + "</html>");
        subpagesSeparator.setText(MybatisXBundle.message("settings.codeGeneration.section.subpages"));
        templateSummaryLabel.setText(MybatisXBundle.message("settings.codeGeneration.subpage.templates"));
        typeMappingSummaryLabel.setText(MybatisXBundle.message("settings.codeGeneration.subpage.typeMapping"));
        String openText = MybatisXBundle.message("settings.common.openSubpage");
        openTemplatesLink.setText(openText);
        openTypeMappingLink.setText(openText);
        rootPanel.revalidate();
        rootPanel.repaint();
    }

    @Override
    public boolean isModified() {
        return false;
    }

    @Override
    public void apply() {
        // Overview group page; edits live on child configurables
    }

    @Override
    public void reset() {
        applyTexts();
    }

    @Override
    public void disposeUIResources() {
        if (languageChangeListener != null) {
            settings.removeLanguageChangeListener(languageChangeListener);
            languageChangeListener = null;
        }
        rootPanel = null;
    }
}
