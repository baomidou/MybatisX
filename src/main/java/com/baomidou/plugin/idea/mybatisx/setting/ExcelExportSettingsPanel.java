package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.intellij.ui.JBColor;
import com.intellij.ui.TitledSeparator;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBRadioButton;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.ButtonGroup;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.GridLayout;

/**
 * Settings UI panel for configuring Excel ({@code .xlsx}) export defaults:
 * default export scope (determines primary button text &amp; action) and column header naming
 * (original SQL column name vs. database column comment resolved via table/column lineage).
 */
public class ExcelExportSettingsPanel {

    private final JPanel rootPanel;

    private final TitledSeparator scopeSeparator = new TitledSeparator();
    private final JBRadioButton scopeAllRadio = new JBRadioButton();
    private final JBLabel scopeAllHint = new JBLabel();
    private final JBRadioButton scopeSelectedRadio = new JBRadioButton();
    private final JBLabel scopeSelectedHint = new JBLabel();

    private final TitledSeparator headerSeparator = new TitledSeparator();
    private final JBRadioButton headerOriginalRadio = new JBRadioButton();
    private final JBLabel headerOriginalHint = new JBLabel();
    private final JBRadioButton headerCommentRadio = new JBRadioButton();
    private final JBLabel headerCommentHint = new JBLabel();

    private final TitledSeparator previewSeparator = new TitledSeparator();
    private final JBLabel previewButtonLabel = new JBLabel();
    private final JBLabel previewHeadersLabel = new JBLabel();

    public ExcelExportSettingsPanel() {
        ButtonGroup scopeGroup = new ButtonGroup();
        scopeGroup.add(scopeAllRadio);
        scopeGroup.add(scopeSelectedRadio);
        scopeAllRadio.setSelected(true);

        ButtonGroup headerGroup = new ButtonGroup();
        headerGroup.add(headerOriginalRadio);
        headerGroup.add(headerCommentRadio);
        headerOriginalRadio.setSelected(true);

        styleHint(scopeAllHint);
        styleHint(scopeSelectedHint);
        styleHint(headerOriginalHint);
        styleHint(headerCommentHint);

        scopeAllRadio.addActionListener(e -> updatePreview());
        scopeSelectedRadio.addActionListener(e -> updatePreview());
        headerOriginalRadio.addActionListener(e -> updatePreview());
        headerCommentRadio.addActionListener(e -> updatePreview());

        JPanel previewCard = new JPanel(new GridLayout(2, 1, 0, JBUI.scale(6)));
        previewCard.setBorder(JBUI.Borders.compound(
            JBUI.Borders.customLine(JBColor.border()),
            JBUI.Borders.empty(10, 12)
        ));
        previewCard.setBackground(UIUtil.getPanelBackground());
        previewButtonLabel.setFont(JBFont.label());
        previewHeadersLabel.setFont(JBFont.label());
        previewCard.add(previewButtonLabel);
        previewCard.add(previewHeadersLabel);

        JPanel previewWrapper = new JPanel(new BorderLayout());
        previewWrapper.setOpaque(false);
        previewWrapper.add(previewCard, BorderLayout.CENTER);

        rootPanel = FormBuilder.createFormBuilder()
            .addComponent(scopeSeparator)
            .addComponent(scopeAllRadio)
            .addComponent(indentHint(scopeAllHint))
            .addVerticalGap(4)
            .addComponent(scopeSelectedRadio)
            .addComponent(indentHint(scopeSelectedHint))
            .addVerticalGap(12)
            .addComponent(headerSeparator)
            .addComponent(headerOriginalRadio)
            .addComponent(indentHint(headerOriginalHint))
            .addVerticalGap(4)
            .addComponent(headerCommentRadio)
            .addComponent(indentHint(headerCommentHint))
            .addVerticalGap(12)
            .addComponent(previewSeparator)
            .addComponent(previewWrapper)
            .addComponentFillVertically(new JPanel(), 0)
            .getPanel();
        rootPanel.setBorder(JBUI.Borders.empty(6, 10));

        applyTexts();
    }

    private static void styleHint(@NotNull JBLabel label) {
        label.setFont(JBUI.Fonts.smallFont());
        label.setForeground(UIUtil.getContextHelpForeground());
    }

    private static @NotNull JPanel indentHint(@NotNull JBLabel label) {
        JPanel p = new JPanel(new BorderLayout());
        p.setOpaque(false);
        p.setBorder(JBUI.Borders.emptyLeft(24));
        p.add(label, BorderLayout.CENTER);
        return p;
    }

    public @NotNull JPanel getRootPanel() {
        return rootPanel;
    }

    public void applyTexts() {
        scopeSeparator.setText(MybatisXBundle.message("settings.excelExport.section.defaultScope"));
        scopeAllRadio.setText(MybatisXBundle.message("settings.excelExport.defaultScope.all"));
        scopeAllHint.setText(MybatisXBundle.message("settings.excelExport.defaultScope.all.hint"));
        scopeSelectedRadio.setText(MybatisXBundle.message("settings.excelExport.defaultScope.selected"));
        scopeSelectedHint.setText(MybatisXBundle.message("settings.excelExport.defaultScope.selected.hint"));

        headerSeparator.setText(MybatisXBundle.message("settings.excelExport.section.headerMode"));
        headerOriginalRadio.setText(MybatisXBundle.message("settings.excelExport.headerMode.originalName"));
        headerOriginalHint.setText(MybatisXBundle.message("settings.excelExport.headerMode.originalName.hint"));
        headerCommentRadio.setText(MybatisXBundle.message("settings.excelExport.headerMode.columnComment"));
        headerCommentHint.setText("<html>" + MybatisXBundle.message("settings.excelExport.headerMode.columnComment.hint") + "</html>");

        previewSeparator.setText(MybatisXBundle.message("settings.excelExport.section.preview"));
        updatePreview();
    }

    public void loadFrom(@Nullable ExcelExportSettingsState state) {
        ExcelExportSettingsState effective = state != null ? state : new ExcelExportSettingsState();
        ExcelExportDefaultScope scope = effective.resolveDefaultScope();
        scopeAllRadio.setSelected(scope == ExcelExportDefaultScope.ALL);
        scopeSelectedRadio.setSelected(scope == ExcelExportDefaultScope.SELECTED);

        ExcelExportHeaderMode headerMode = effective.resolveHeaderMode();
        headerOriginalRadio.setSelected(headerMode == ExcelExportHeaderMode.ORIGINAL_NAME);
        headerCommentRadio.setSelected(headerMode == ExcelExportHeaderMode.COLUMN_COMMENT);
        updatePreview();
    }

    public @NotNull ExcelExportSettingsState buildState() {
        ExcelExportSettingsState state = new ExcelExportSettingsState();
        state.setDefaultScopeOption(getSelectedDefaultScope());
        state.setHeaderModeOption(getSelectedHeaderMode());
        return state;
    }

    public @NotNull ExcelExportDefaultScope getSelectedDefaultScope() {
        return scopeSelectedRadio.isSelected() ? ExcelExportDefaultScope.SELECTED : ExcelExportDefaultScope.ALL;
    }

    public @NotNull ExcelExportHeaderMode getSelectedHeaderMode() {
        return headerCommentRadio.isSelected() ? ExcelExportHeaderMode.COLUMN_COMMENT : ExcelExportHeaderMode.ORIGINAL_NAME;
    }

    private void updatePreview() {
        ExcelExportDefaultScope scope = getSelectedDefaultScope();
        String buttonText = MybatisXBundle.message(scope.getButtonBundleKey());
        previewButtonLabel.setText(MybatisXBundle.message("settings.excelExport.preview.button", buttonText));

        String headerPreviewKey = getSelectedHeaderMode() == ExcelExportHeaderMode.COLUMN_COMMENT
            ? "settings.excelExport.preview.headersComment"
            : "settings.excelExport.preview.headersOriginal";
        previewHeadersLabel.setText(MybatisXBundle.message(headerPreviewKey));
    }
}
