package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.datasource.model.DataSourceProviderMode;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.intellij.ui.JBColor;
import com.intellij.ui.TitledSeparator;
import com.intellij.ui.components.JBCheckBox;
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
 * <p>
 * Cascaded under {@link DataSourceQueryConfigurable}: active only when
 * {@link DataSourceProviderMode#MYBATISX} is selected; disabled with an explanatory banner
 * when DataGrip plugin data sources or {@code NONE} are selected.
 */
public class ExcelExportSettingsPanel {

    private final JPanel rootPanel;
    private final JPanel contentPanel;
    private final SettingsSessionContext.CascadeDisabledBanner cascadeBanner;
    private @NotNull DataSourceProviderMode activeProviderMode = DataSourceProviderMode.MYBATISX;
    private boolean cascadeEnabled = true;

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

    private final TitledSeparator sqlSheetSeparator = new TitledSeparator();
    private final JBCheckBox exportOriginalSqlCheckBox = new JBCheckBox();
    private final JBLabel exportOriginalSqlHint = new JBLabel();

    private final TitledSeparator previewSeparator = new TitledSeparator();
    private final JBLabel previewButtonLabel = new JBLabel();
    private final JBLabel previewHeadersLabel = new JBLabel();
    private final JBLabel previewSheetsLabel = new JBLabel();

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
        styleHint(exportOriginalSqlHint);

        exportOriginalSqlCheckBox.setSelected(true);

        scopeAllRadio.addActionListener(e -> updatePreview());
        scopeSelectedRadio.addActionListener(e -> updatePreview());
        headerOriginalRadio.addActionListener(e -> updatePreview());
        headerCommentRadio.addActionListener(e -> updatePreview());
        exportOriginalSqlCheckBox.addActionListener(e -> updatePreview());

        JPanel previewCard = new JPanel(new GridLayout(3, 1, 0, JBUI.scale(6)));
        previewCard.setBorder(JBUI.Borders.compound(
            JBUI.Borders.customLine(JBColor.border()),
            JBUI.Borders.empty(10, 12)
        ));
        previewCard.setBackground(UIUtil.getPanelBackground());
        previewButtonLabel.setFont(JBFont.label());
        previewHeadersLabel.setFont(JBFont.label());
        previewSheetsLabel.setFont(JBFont.label());
        previewCard.add(previewButtonLabel);
        previewCard.add(previewHeadersLabel);
        previewCard.add(previewSheetsLabel);

        JPanel previewWrapper = new JPanel(new BorderLayout());
        previewWrapper.setOpaque(false);
        previewWrapper.add(previewCard, BorderLayout.CENTER);

        cascadeBanner = new SettingsSessionContext.CascadeDisabledBanner(() ->
            SettingsSessionContext.navigateToConfigurable(getRootPanel(), DataSourceQueryConfigurable.ID)
        );

        contentPanel = FormBuilder.createFormBuilder()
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
            .addComponent(sqlSheetSeparator)
            .addComponent(exportOriginalSqlCheckBox)
            .addComponent(indentHint(exportOriginalSqlHint))
            .addVerticalGap(12)
            .addComponent(previewSeparator)
            .addComponent(previewWrapper)
            .addComponentFillVertically(new JPanel(), 0)
            .getPanel();

        rootPanel = new JPanel(new BorderLayout(0, JBUI.scale(8)));
        rootPanel.setBorder(JBUI.Borders.empty(6, 10));
        rootPanel.add(cascadeBanner.getPanel(), BorderLayout.NORTH);
        rootPanel.add(contentPanel, BorderLayout.CENTER);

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

        sqlSheetSeparator.setText(MybatisXBundle.message("settings.excelExport.section.extraSheet"));
        exportOriginalSqlCheckBox.setText(MybatisXBundle.message("settings.excelExport.exportOriginalSql"));
        exportOriginalSqlHint.setText("<html>" + MybatisXBundle.message("settings.excelExport.exportOriginalSql.hint") + "</html>");

        previewSeparator.setText(MybatisXBundle.message("settings.excelExport.section.preview"));
        updateCascadeState();
        updatePreview();
    }

    public void applyProviderMode(@NotNull DataSourceProviderMode mode) {
        this.activeProviderMode = mode;
        this.cascadeEnabled = mode == DataSourceProviderMode.MYBATISX;
        updateCascadeState();
    }

    public boolean isCascadeEnabled() {
        return cascadeEnabled;
    }

    private void updateCascadeState() {
        boolean disabled = !cascadeEnabled;
        String msgKey = activeProviderMode == DataSourceProviderMode.DATAGRIP
            ? "settings.cascade.disabledByDataGrip.excelExport"
            : "settings.cascade.disabledByNone.excelExport";
        cascadeBanner.update(
            disabled,
            MybatisXBundle.message(msgKey),
            MybatisXBundle.message("settings.cascade.switchProviderLink")
        );
        SettingsSessionContext.setComponentTreeEnabled(contentPanel, cascadeEnabled);
        rootPanel.revalidate();
        rootPanel.repaint();
    }

    public void loadFrom(@Nullable ExcelExportSettingsState state) {
        ExcelExportSettingsState effective = state != null ? state : new ExcelExportSettingsState();
        ExcelExportDefaultScope scope = effective.resolveDefaultScope();
        scopeAllRadio.setSelected(scope == ExcelExportDefaultScope.ALL);
        scopeSelectedRadio.setSelected(scope == ExcelExportDefaultScope.SELECTED);

        ExcelExportHeaderMode headerMode = effective.resolveHeaderMode();
        headerOriginalRadio.setSelected(headerMode == ExcelExportHeaderMode.ORIGINAL_NAME);
        headerCommentRadio.setSelected(headerMode == ExcelExportHeaderMode.COLUMN_COMMENT);

        exportOriginalSqlCheckBox.setSelected(effective.resolveExportOriginalSql());
        updatePreview();
    }

    public @NotNull ExcelExportSettingsState buildState() {
        ExcelExportSettingsState state = new ExcelExportSettingsState();
        state.setDefaultScopeOption(getSelectedDefaultScope());
        state.setHeaderModeOption(getSelectedHeaderMode());
        state.setExportOriginalSqlOption(isExportOriginalSqlSelected());
        return state;
    }

    public @NotNull ExcelExportDefaultScope getSelectedDefaultScope() {
        return scopeSelectedRadio.isSelected() ? ExcelExportDefaultScope.SELECTED : ExcelExportDefaultScope.ALL;
    }

    public @NotNull ExcelExportHeaderMode getSelectedHeaderMode() {
        return headerCommentRadio.isSelected() ? ExcelExportHeaderMode.COLUMN_COMMENT : ExcelExportHeaderMode.ORIGINAL_NAME;
    }

    public boolean isExportOriginalSqlSelected() {
        return exportOriginalSqlCheckBox.isSelected();
    }

    private void updatePreview() {
        ExcelExportDefaultScope scope = getSelectedDefaultScope();
        String buttonText = MybatisXBundle.message(scope.getButtonBundleKey());
        previewButtonLabel.setText(MybatisXBundle.message("settings.excelExport.preview.button", buttonText));

        String headerPreviewKey = getSelectedHeaderMode() == ExcelExportHeaderMode.COLUMN_COMMENT
            ? "settings.excelExport.preview.headersComment"
            : "settings.excelExport.preview.headersOriginal";
        previewHeadersLabel.setText(MybatisXBundle.message(headerPreviewKey));

        String sheetsPreviewKey = isExportOriginalSqlSelected()
            ? "settings.excelExport.preview.sheetsWithSql"
            : "settings.excelExport.preview.sheetsOnlyResult";
        previewSheetsLabel.setText(MybatisXBundle.message(sheetsPreviewKey));
    }
}
