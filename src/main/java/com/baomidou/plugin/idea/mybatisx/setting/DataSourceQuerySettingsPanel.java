package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.datasource.model.DataSourceBindingScope;
import com.baomidou.plugin.idea.mybatisx.datasource.model.DataSourceProviderMode;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.MybatisXDataSourceState;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.injection.IdeaBuiltInSqlInjectionManager;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.DefaultMethodParseMode;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.LogicDeleteConfig;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.LogicDeleteMode;
import com.intellij.icons.AllIcons;
import com.intellij.ide.DataManager;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManager;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.ui.JBColor;
import com.intellij.ui.SimpleListCellRenderer;
import com.intellij.ui.TitledSeparator;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBRadioButton;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.ButtonGroup;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.awt.event.ActionListener;
import java.util.function.Consumer;

/**
 * Parent settings panel for {@code Settings -> Tools -> MybatisX -> Data Sources & Query}.
 * <p>
 * Selects the active {@link DataSourceProviderMode} (DataGrip plugin / MyBatisX built-in / Disabled)
 * and visualizes the cascading availability of child pages (MyBatisX Data Sources, Result Copy /
 * Extractors, and Excel Export) as well as the XML-to-SQL dialog execution mode.
 */
public final class DataSourceQuerySettingsPanel {

    private static final Color STATUS_ENABLED_FG = new JBColor(new Color(0x1B7F37), new Color(0x57AB5A));
    private static final Color STATUS_DISABLED_FG = UIUtil.getContextHelpForeground();

    private final boolean databasePluginAvailable;
    private final @Nullable Consumer<DataSourceProviderMode> onModeSelected;
    private final @Nullable Consumer<Boolean> onValidateTagSqlSyntaxChanged;
    private final JPanel rootPanel;

    private final JBLabel envBannerLabel = new JBLabel("", AllIcons.General.Information, SwingConstants.LEFT);

    private final TitledSeparator modeSeparator = new TitledSeparator();
    private final JBRadioButton dataGripRadio = new JBRadioButton();
    private final JBLabel dataGripHint = new JBLabel();
    private final JBRadioButton mybatisXRadio = new JBRadioButton();
    private final JBLabel mybatisXHint = new JBLabel();
    private final JBRadioButton noneRadio = new JBRadioButton();
    private final JBLabel noneHint = new JBLabel();

    private final TitledSeparator validationSeparator = new TitledSeparator();
    private final JBCheckBox validateTagSqlSyntaxCheckBox = new JBCheckBox("", true);
    private final JBLabel validateTagSqlSyntaxHint = new JBLabel();
    private final JPanel ideaSqlInjectionPanel = new JPanel(new BorderLayout(JBUI.scale(8), JBUI.scale(2)));
    private final JBLabel ideaSqlInjectionStatusLabel = new JBLabel();
    private final ActionLink ideaSqlInjectionToggleLink = new ActionLink();
    private final JBLabel ideaSqlInjectionHintLabel = new JBLabel();

    private final TitledSeparator bindingScopeSeparator = new TitledSeparator();
    private final JBRadioButton scopeProjectRadio = new JBRadioButton();
    private final JBLabel scopeProjectHint = new JBLabel();
    private final JBRadioButton scopeXmlFileRadio = new JBRadioButton();
    private final JBLabel scopeXmlFileHint = new JBLabel();
    private final JBRadioButton scopeTagRadio = new JBRadioButton();
    private final JBLabel scopeTagHint = new JBLabel();
    private final JBCheckBox syncIdeaScopeCheckBox = new JBCheckBox("", false);
    private final JBLabel syncIdeaScopeHint = new JBLabel();
    private final JBCheckBox showXmlDataSourceBarCheckBox = new JBCheckBox("", true);
    private final JBLabel showXmlDataSourceBarHint = new JBLabel();

    private final TitledSeparator methodRunSqlSeparator = new TitledSeparator();
    private final JBCheckBox showAnnotationSqlInlayCheckBox = new JBCheckBox("", true);
    private final JBCheckBox showDefaultMethodSqlInlayCheckBox = new JBCheckBox("", true);
    private final JBCheckBox showXmlBoundMethodSqlInlayCheckBox = new JBCheckBox("", true);
    private final JBCheckBox showCallerRunSqlGutterCheckBox = new JBCheckBox("", true);
    private final JBLabel methodInlayHint = new JBLabel();
    private final JBLabel defaultParseModeLabel = new JBLabel();
    private final ComboBox<DefaultMethodParseMode> defaultParseModeCombo = new ComboBox<>(DefaultMethodParseMode.values());
    private final JBLabel defaultParseModeHint = new JBLabel();
    private final JBLabel logicDeleteModeLabel = new JBLabel();
    private final ComboBox<LogicDeleteMode> logicDeleteModeCombo = new ComboBox<>(LogicDeleteMode.values());
    private final JBLabel logicDeleteModeHint = new JBLabel();
    private final JBLabel logicDeleteFallbackColLabel = new JBLabel();
    private final JBTextField logicDeleteFallbackColField = new JBTextField(LogicDeleteConfig.DEFAULT_COLUMN, 12);
    private final JBLabel logicDeleteFallbackNotDelLabel = new JBLabel();
    private final JBTextField logicDeleteFallbackNotDelField = new JBTextField(LogicDeleteConfig.DEFAULT_NOT_DELETED, 8);
    private final JBLabel logicDeleteFallbackDelLabel = new JBLabel();
    private final JBTextField logicDeleteFallbackDelField = new JBTextField(LogicDeleteConfig.DEFAULT_DELETED, 8);
    private final JBLabel logicDeleteFallbackHint = new JBLabel();

    private final TitledSeparator cascadeSeparator = new TitledSeparator();
    private final JBLabel dialogBehaviorStatusLabel = new JBLabel();
    private final JBLabel dataSourcesChildStatusLabel = new JBLabel();
    private final ActionLink openDataSourcesLink = new ActionLink("", (ActionListener) e ->
        SettingsSessionContext.navigateToConfigurable(getRootPanel(), DataSourceConfigurable.ID));
    private final JBLabel extractorChildStatusLabel = new JBLabel();
    private final ActionLink openExtractorLink = new ActionLink("", (ActionListener) e ->
        SettingsSessionContext.navigateToConfigurable(getRootPanel(), DataExtractorConfigurable.ID));
    private final JBLabel excelChildStatusLabel = new JBLabel();
    private final ActionLink openExcelLink = new ActionLink("", (ActionListener) e ->
        SettingsSessionContext.navigateToConfigurable(getRootPanel(), ExcelExportConfigurable.ID));

    private boolean updatingUi;

    public DataSourceQuerySettingsPanel(boolean databasePluginAvailable,
                                        @Nullable Consumer<DataSourceProviderMode> onModeSelected) {
        this(databasePluginAvailable, onModeSelected, null);
    }

    public DataSourceQuerySettingsPanel(boolean databasePluginAvailable,
                                        @Nullable Consumer<DataSourceProviderMode> onModeSelected,
                                        @Nullable Consumer<Boolean> onValidateTagSqlSyntaxChanged) {
        this.databasePluginAvailable = databasePluginAvailable;
        this.onModeSelected = onModeSelected;
        this.onValidateTagSqlSyntaxChanged = onValidateTagSqlSyntaxChanged;

        ButtonGroup modeGroup = new ButtonGroup();
        modeGroup.add(dataGripRadio);
        modeGroup.add(mybatisXRadio);
        modeGroup.add(noneRadio);

        dataGripRadio.setEnabled(databasePluginAvailable);

        ButtonGroup scopeGroup = new ButtonGroup();
        scopeGroup.add(scopeProjectRadio);
        scopeGroup.add(scopeXmlFileRadio);
        scopeGroup.add(scopeTagRadio);

        styleHint(dataGripHint);
        styleHint(mybatisXHint);
        styleHint(noneHint);
        styleHint(validateTagSqlSyntaxHint);
        styleHint(ideaSqlInjectionHintLabel);
        styleHint(scopeProjectHint);
        styleHint(scopeXmlFileHint);
        styleHint(scopeTagHint);
        styleHint(syncIdeaScopeHint);
        styleHint(showXmlDataSourceBarHint);
        styleHint(methodInlayHint);
        styleHint(defaultParseModeHint);
        styleHint(logicDeleteModeHint);
        styleHint(logicDeleteFallbackHint);

        defaultParseModeCombo.setRenderer(SimpleListCellRenderer.create("", mode ->
            mode == null ? "" : MybatisXBundle.message(mode.getBundleKey())
        ));
        logicDeleteModeCombo.setRenderer(SimpleListCellRenderer.create("", mode ->
            mode == null ? "" : MybatisXBundle.message(mode.getBundleKey())
        ));

        ideaSqlInjectionPanel.setOpaque(false);
        JPanel injectionTopRow = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(8), 0));
        injectionTopRow.setOpaque(false);
        ideaSqlInjectionStatusLabel.setFont(JBFont.label());
        injectionTopRow.add(ideaSqlInjectionStatusLabel);
        ideaSqlInjectionToggleLink.addActionListener(e -> {
            Project project = resolveActiveProject();
            boolean currentlyEnabled = IdeaBuiltInSqlInjectionManager.hasEnabledMybatisMapperSqlInjection(project);
            if (ApplicationManager.getApplication() != null) {
                MybatisXDataSourceState state = MybatisXDataSourceState.getInstance();
                if (state != null) {
                    state.setAutoDisabledIdeaSqlInjectionOnce(true);
                }
            }
            IdeaBuiltInSqlInjectionManager.setMybatisMapperSqlInjectionEnabled(project, !currentlyEnabled);
            updateIdeaSqlInjectionControls();
        });
        injectionTopRow.add(ideaSqlInjectionToggleLink);
        ideaSqlInjectionPanel.add(injectionTopRow, BorderLayout.NORTH);
        ideaSqlInjectionPanel.add(indentHint(ideaSqlInjectionHintLabel), BorderLayout.CENTER);

        ActionListener radioListener = e -> {
            if (!updatingUi) {
                DataSourceProviderMode mode = getSelectedMode();
                updateCascadeSummary();
                if (this.onModeSelected != null) {
                    this.onModeSelected.accept(mode);
                }
            }
        };
        dataGripRadio.addActionListener(radioListener);
        mybatisXRadio.addActionListener(radioListener);
        noneRadio.addActionListener(radioListener);
        validateTagSqlSyntaxCheckBox.addActionListener(e -> {
            if (!updatingUi && this.onValidateTagSqlSyntaxChanged != null) {
                this.onValidateTagSqlSyntaxChanged.accept(validateTagSqlSyntaxCheckBox.isSelected());
            }
        });

        JPanel envBanner = new JPanel(new BorderLayout(JBUI.scale(6), 0));
        envBanner.setBackground(SettingsSessionContext.INFO_BANNER_BG);
        envBanner.setBorder(JBUI.Borders.compound(
            JBUI.Borders.customLine(JBColor.border()),
            JBUI.Borders.empty(6, 10)
        ));
        envBannerLabel.setFont(JBUI.Fonts.smallFont());
        envBanner.add(envBannerLabel, BorderLayout.CENTER);

        JPanel summaryCard = new JPanel(new GridLayout(4, 1, 0, JBUI.scale(6)));
        summaryCard.setBorder(JBUI.Borders.compound(
            JBUI.Borders.customLine(JBColor.border()),
            JBUI.Borders.empty(10, 12)
        ));
        summaryCard.setBackground(UIUtil.getPanelBackground());

        dialogBehaviorStatusLabel.setFont(JBFont.label());
        dataSourcesChildStatusLabel.setFont(JBFont.label());
        extractorChildStatusLabel.setFont(JBFont.label());
        excelChildStatusLabel.setFont(JBFont.label());

        summaryCard.add(dialogBehaviorStatusLabel);
        summaryCard.add(buildChildRow(dataSourcesChildStatusLabel, openDataSourcesLink));
        summaryCard.add(buildChildRow(extractorChildStatusLabel, openExtractorLink));
        summaryCard.add(buildChildRow(excelChildStatusLabel, openExcelLink));

        JPanel parseModeRow = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(8), 0));
        parseModeRow.setOpaque(false);
        parseModeRow.add(defaultParseModeLabel);
        parseModeRow.add(defaultParseModeCombo);

        JPanel logicDeleteModeRow = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(8), 0));
        logicDeleteModeRow.setOpaque(false);
        logicDeleteModeRow.add(logicDeleteModeLabel);
        logicDeleteModeRow.add(logicDeleteModeCombo);

        JPanel logicDeleteFallbackRow = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(8), 0));
        logicDeleteFallbackRow.setOpaque(false);
        logicDeleteFallbackRow.add(logicDeleteFallbackColLabel);
        logicDeleteFallbackRow.add(logicDeleteFallbackColField);
        logicDeleteFallbackRow.add(logicDeleteFallbackNotDelLabel);
        logicDeleteFallbackRow.add(logicDeleteFallbackNotDelField);
        logicDeleteFallbackRow.add(logicDeleteFallbackDelLabel);
        logicDeleteFallbackRow.add(logicDeleteFallbackDelField);

        rootPanel = FormBuilder.createFormBuilder()
            .addComponent(envBanner)
            .addVerticalGap(8)
            .addComponent(modeSeparator)
            .addComponent(dataGripRadio)
            .addComponent(indentHint(dataGripHint))
            .addVerticalGap(6)
            .addComponent(mybatisXRadio)
            .addComponent(indentHint(mybatisXHint))
            .addVerticalGap(6)
            .addComponent(noneRadio)
            .addComponent(indentHint(noneHint))
            .addVerticalGap(12)
            .addComponent(bindingScopeSeparator)
            .addComponent(scopeProjectRadio)
            .addComponent(indentHint(scopeProjectHint))
            .addVerticalGap(4)
            .addComponent(scopeXmlFileRadio)
            .addComponent(indentHint(scopeXmlFileHint))
            .addVerticalGap(4)
            .addComponent(scopeTagRadio)
            .addComponent(indentHint(scopeTagHint))
            .addVerticalGap(6)
            .addComponent(syncIdeaScopeCheckBox)
            .addComponent(indentHint(syncIdeaScopeHint))
            .addVerticalGap(6)
            .addComponent(showXmlDataSourceBarCheckBox)
            .addComponent(indentHint(showXmlDataSourceBarHint))
            .addVerticalGap(12)
            .addComponent(methodRunSqlSeparator)
            .addComponent(showAnnotationSqlInlayCheckBox)
            .addComponent(showDefaultMethodSqlInlayCheckBox)
            .addComponent(showXmlBoundMethodSqlInlayCheckBox)
            .addComponent(showCallerRunSqlGutterCheckBox)
            .addComponent(indentHint(methodInlayHint))
            .addVerticalGap(6)
            .addComponent(parseModeRow)
            .addComponent(indentHint(defaultParseModeHint))
            .addVerticalGap(6)
            .addComponent(logicDeleteModeRow)
            .addComponent(indentHint(logicDeleteModeHint))
            .addVerticalGap(4)
            .addComponent(logicDeleteFallbackRow)
            .addComponent(indentHint(logicDeleteFallbackHint))
            .addVerticalGap(12)
            .addComponent(validationSeparator)
            .addComponent(validateTagSqlSyntaxCheckBox)
            .addComponent(indentHint(validateTagSqlSyntaxHint))
            .addVerticalGap(6)
            .addComponent(ideaSqlInjectionPanel)
            .addVerticalGap(12)
            .addComponent(cascadeSeparator)
            .addComponent(summaryCard)
            .addComponentFillVertically(new JPanel(), 0)
            .getPanel();
        rootPanel.setBorder(JBUI.Borders.empty(6, 10));

        setSelectedMode(databasePluginAvailable ? DataSourceProviderMode.DATAGRIP : DataSourceProviderMode.MYBATISX);
        setBindingScope(DataSourceBindingScope.PROJECT);
        setSyncIdeaSqlResolutionScope(false);
        setShowMapperXmlDataSourceBar(true);
        setShowAnnotationSqlInlay(true);
        setShowDefaultMethodSqlInlay(true);
        setShowXmlBoundMethodSqlInlay(true);
        setShowCallerRunSqlGutter(true);
        setDefaultMethodParseMode(DefaultMethodParseMode.LENIENT);
        setDefaultMethodLogicDeleteMode(LogicDeleteMode.AUTO);
        setDefaultLogicDeleteColumn(LogicDeleteConfig.DEFAULT_COLUMN);
        setDefaultLogicNotDeletedValue(LogicDeleteConfig.DEFAULT_NOT_DELETED);
        setDefaultLogicDeletedValue(LogicDeleteConfig.DEFAULT_DELETED);
        applyTexts();
    }

    private static @NotNull JPanel buildChildRow(@NotNull JBLabel statusLabel, @NotNull ActionLink link) {
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(8), 0));
        row.setOpaque(false);
        row.add(statusLabel);
        row.add(link);
        return row;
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

    public @NotNull DataSourceProviderMode getSelectedMode() {
        if (noneRadio.isSelected()) {
            return DataSourceProviderMode.NONE;
        }
        if (dataGripRadio.isSelected() && databasePluginAvailable) {
            return DataSourceProviderMode.DATAGRIP;
        }
        return DataSourceProviderMode.MYBATISX;
    }

    public void setSelectedMode(@NotNull DataSourceProviderMode mode) {
        DataSourceProviderMode effective = (mode == DataSourceProviderMode.DATAGRIP && !databasePluginAvailable)
            ? DataSourceProviderMode.MYBATISX
            : mode;
        updatingUi = true;
        try {
            dataGripRadio.setSelected(effective == DataSourceProviderMode.DATAGRIP);
            mybatisXRadio.setSelected(effective == DataSourceProviderMode.MYBATISX);
            noneRadio.setSelected(effective == DataSourceProviderMode.NONE);
        } finally {
            updatingUi = false;
        }
        updateCascadeSummary();
    }

    public boolean isValidateTagSqlSyntax() {
        return validateTagSqlSyntaxCheckBox.isSelected();
    }

    public void setValidateTagSqlSyntax(boolean enabled) {
        updatingUi = true;
        try {
            validateTagSqlSyntaxCheckBox.setSelected(enabled);
        } finally {
            updatingUi = false;
        }
    }

    public @NotNull DataSourceBindingScope getSelectedBindingScope() {
        if (scopeXmlFileRadio.isSelected()) {
            return DataSourceBindingScope.XML_FILE;
        }
        if (scopeTagRadio.isSelected()) {
            return DataSourceBindingScope.TAG;
        }
        return DataSourceBindingScope.PROJECT;
    }

    public void setBindingScope(@NotNull DataSourceBindingScope scope) {
        updatingUi = true;
        try {
            scopeProjectRadio.setSelected(scope == DataSourceBindingScope.PROJECT);
            scopeXmlFileRadio.setSelected(scope == DataSourceBindingScope.XML_FILE);
            scopeTagRadio.setSelected(scope == DataSourceBindingScope.TAG);
        } finally {
            updatingUi = false;
        }
    }

    public boolean isSyncIdeaSqlResolutionScope() {
        return syncIdeaScopeCheckBox.isSelected();
    }

    public void setSyncIdeaSqlResolutionScope(boolean enabled) {
        updatingUi = true;
        try {
            syncIdeaScopeCheckBox.setSelected(enabled);
        } finally {
            updatingUi = false;
        }
    }

    public boolean isShowMapperXmlDataSourceBar() {
        return showXmlDataSourceBarCheckBox.isSelected();
    }

    public void setShowMapperXmlDataSourceBar(boolean enabled) {
        updatingUi = true;
        try {
            showXmlDataSourceBarCheckBox.setSelected(enabled);
        } finally {
            updatingUi = false;
        }
    }

    public boolean isShowAnnotationSqlInlay() {
        return showAnnotationSqlInlayCheckBox.isSelected();
    }

    public void setShowAnnotationSqlInlay(boolean enabled) {
        updatingUi = true;
        try {
            showAnnotationSqlInlayCheckBox.setSelected(enabled);
        } finally {
            updatingUi = false;
        }
    }

    public boolean isShowDefaultMethodSqlInlay() {
        return showDefaultMethodSqlInlayCheckBox.isSelected();
    }

    public void setShowDefaultMethodSqlInlay(boolean enabled) {
        updatingUi = true;
        try {
            showDefaultMethodSqlInlayCheckBox.setSelected(enabled);
        } finally {
            updatingUi = false;
        }
    }

    public boolean isShowXmlBoundMethodSqlInlay() {
        return showXmlBoundMethodSqlInlayCheckBox.isSelected();
    }

    public void setShowXmlBoundMethodSqlInlay(boolean enabled) {
        updatingUi = true;
        try {
            showXmlBoundMethodSqlInlayCheckBox.setSelected(enabled);
        } finally {
            updatingUi = false;
        }
    }

    public boolean isShowCallerRunSqlGutter() {
        return showCallerRunSqlGutterCheckBox.isSelected();
    }

    public void setShowCallerRunSqlGutter(boolean enabled) {
        updatingUi = true;
        try {
            showCallerRunSqlGutterCheckBox.setSelected(enabled);
        } finally {
            updatingUi = false;
        }
    }

    public @NotNull DefaultMethodParseMode getDefaultMethodParseMode() {
        Object sel = defaultParseModeCombo.getSelectedItem();
        return sel instanceof DefaultMethodParseMode mode ? mode : DefaultMethodParseMode.LENIENT;
    }

    public void setDefaultMethodParseMode(@NotNull DefaultMethodParseMode mode) {
        updatingUi = true;
        try {
            defaultParseModeCombo.setSelectedItem(mode);
        } finally {
            updatingUi = false;
        }
    }

    public @NotNull LogicDeleteMode getDefaultMethodLogicDeleteMode() {
        Object sel = logicDeleteModeCombo.getSelectedItem();
        return sel instanceof LogicDeleteMode mode ? mode : LogicDeleteMode.AUTO;
    }

    public void setDefaultMethodLogicDeleteMode(@NotNull LogicDeleteMode mode) {
        updatingUi = true;
        try {
            logicDeleteModeCombo.setSelectedItem(mode);
        } finally {
            updatingUi = false;
        }
    }

    public @NotNull String getDefaultLogicDeleteColumn() {
        String text = logicDeleteFallbackColField.getText();
        return text == null || text.isBlank() ? LogicDeleteConfig.DEFAULT_COLUMN : text.trim();
    }

    public void setDefaultLogicDeleteColumn(@Nullable String column) {
        updatingUi = true;
        try {
            logicDeleteFallbackColField.setText(column == null || column.isBlank() ? LogicDeleteConfig.DEFAULT_COLUMN : column.trim());
        } finally {
            updatingUi = false;
        }
    }

    public @NotNull String getDefaultLogicNotDeletedValue() {
        String text = logicDeleteFallbackNotDelField.getText();
        return text == null || text.isBlank() ? LogicDeleteConfig.DEFAULT_NOT_DELETED : text.trim();
    }

    public void setDefaultLogicNotDeletedValue(@Nullable String value) {
        updatingUi = true;
        try {
            logicDeleteFallbackNotDelField.setText(value == null || value.isBlank() ? LogicDeleteConfig.DEFAULT_NOT_DELETED : value.trim());
        } finally {
            updatingUi = false;
        }
    }

    public @NotNull String getDefaultLogicDeletedValue() {
        String text = logicDeleteFallbackDelField.getText();
        return text == null || text.isBlank() ? LogicDeleteConfig.DEFAULT_DELETED : text.trim();
    }

    public void setDefaultLogicDeletedValue(@Nullable String value) {
        updatingUi = true;
        try {
            logicDeleteFallbackDelField.setText(value == null || value.isBlank() ? LogicDeleteConfig.DEFAULT_DELETED : value.trim());
        } finally {
            updatingUi = false;
        }
    }

    public void applyTexts() {
        envBannerLabel.setText("<html>" + MybatisXBundle.message(
            databasePluginAvailable
                ? "settings.dataSourceQuery.env.ultimate"
                : "settings.dataSourceQuery.env.community"
        ) + "</html>");

        modeSeparator.setText(MybatisXBundle.message("settings.dataSourceQuery.section.providerMode"));
        dataGripRadio.setText(MybatisXBundle.message("dataSource.providerMode.datagrip"));
        dataGripHint.setText("<html>" + MybatisXBundle.message(
            databasePluginAvailable
                ? "settings.dataSourceQuery.mode.datagrip.hint"
                : "settings.dataSourceQuery.mode.datagrip.unavailableHint"
        ) + "</html>");

        mybatisXRadio.setText(MybatisXBundle.message("dataSource.providerMode.mybatisx"));
        mybatisXHint.setText("<html>" + MybatisXBundle.message("settings.dataSourceQuery.mode.mybatisx.hint") + "</html>");

        noneRadio.setText(MybatisXBundle.message("dataSource.providerMode.none"));
        noneHint.setText("<html>" + MybatisXBundle.message("settings.dataSourceQuery.mode.none.hint") + "</html>");

        bindingScopeSeparator.setText(MybatisXBundle.message("settings.dataSourceQuery.section.bindingScope"));
        scopeProjectRadio.setText(MybatisXBundle.message("dataSource.bindingScope.project.label"));
        scopeProjectHint.setText("<html>" + MybatisXBundle.message("dataSource.bindingScope.project.hint") + "</html>");
        scopeXmlFileRadio.setText(MybatisXBundle.message("dataSource.bindingScope.xmlFile.label"));
        scopeXmlFileHint.setText("<html>" + MybatisXBundle.message("dataSource.bindingScope.xmlFile.hint") + "</html>");
        scopeTagRadio.setText(MybatisXBundle.message("dataSource.bindingScope.tag.label"));
        scopeTagHint.setText("<html>" + MybatisXBundle.message("dataSource.bindingScope.tag.hint") + "</html>");
        syncIdeaScopeCheckBox.setText(MybatisXBundle.message("dataSource.syncIdeaSqlResolutionScope.label"));
        syncIdeaScopeHint.setText("<html>" + MybatisXBundle.message("dataSource.syncIdeaSqlResolutionScope.hint") + "</html>");
        showXmlDataSourceBarCheckBox.setText(MybatisXBundle.message("dataSource.showXmlDataSourceBar.label"));
        showXmlDataSourceBarHint.setText("<html>" + MybatisXBundle.message("dataSource.showXmlDataSourceBar.hint") + "</html>");

        methodRunSqlSeparator.setText(MybatisXBundle.message("settings.dataSourceQuery.section.methodRunSql"));
        showAnnotationSqlInlayCheckBox.setText(MybatisXBundle.message("settings.dataSourceQuery.methodInlay.annotation"));
        showDefaultMethodSqlInlayCheckBox.setText(MybatisXBundle.message("settings.dataSourceQuery.methodInlay.defaultWrapper"));
        showXmlBoundMethodSqlInlayCheckBox.setText(MybatisXBundle.message("settings.dataSourceQuery.methodInlay.xmlBound"));
        showCallerRunSqlGutterCheckBox.setText(MybatisXBundle.message("settings.dataSourceQuery.callerGutter.label"));
        methodInlayHint.setText("<html>" + MybatisXBundle.message("settings.dataSourceQuery.methodInlay.hint") + "</html>");
        defaultParseModeLabel.setText(MybatisXBundle.message("settings.dataSourceQuery.defaultParseMode.label"));
        defaultParseModeHint.setText("<html>" + MybatisXBundle.message("settings.dataSourceQuery.defaultParseMode.hint") + "</html>");
        defaultParseModeCombo.repaint();
        logicDeleteModeLabel.setText(MybatisXBundle.message("settings.dataSourceQuery.logicDeleteMode.label"));
        logicDeleteModeHint.setText("<html>" + MybatisXBundle.message("settings.dataSourceQuery.logicDeleteMode.hint") + "</html>");
        logicDeleteModeCombo.repaint();
        logicDeleteFallbackColLabel.setText(MybatisXBundle.message("settings.dataSourceQuery.logicDeleteFallback.column"));
        logicDeleteFallbackNotDelLabel.setText(MybatisXBundle.message("settings.dataSourceQuery.logicDeleteFallback.notDeleted"));
        logicDeleteFallbackDelLabel.setText(MybatisXBundle.message("settings.dataSourceQuery.logicDeleteFallback.deleted"));
        logicDeleteFallbackHint.setText("<html>" + MybatisXBundle.message("settings.dataSourceQuery.logicDeleteFallback.hint") + "</html>");

        validationSeparator.setText(MybatisXBundle.message("settings.dataSourceQuery.section.validation"));
        validateTagSqlSyntaxCheckBox.setText(MybatisXBundle.message("dataSource.validateTagSqlSyntax.label"));
        validateTagSqlSyntaxCheckBox.setToolTipText(MybatisXBundle.message("dataSource.validateTagSqlSyntax.tooltip"));
        validateTagSqlSyntaxHint.setText("<html>" + MybatisXBundle.message("settings.dataSourceQuery.validation.hint") + "</html>");
        updateIdeaSqlInjectionControls();

        cascadeSeparator.setText(MybatisXBundle.message("settings.dataSourceQuery.section.cascadeSummary"));

        String openText = MybatisXBundle.message("settings.common.openSubpage");
        openDataSourcesLink.setText(openText);
        openExtractorLink.setText(openText);
        openExcelLink.setText(openText);

        updateCascadeSummary();
        rootPanel.revalidate();
        rootPanel.repaint();
    }

    public void updateIdeaSqlInjectionControls() {
        Project project = resolveActiveProject();
        boolean hasRule = IdeaBuiltInSqlInjectionManager.hasAnyMybatisMapperSqlInjectionRule(project);
        ideaSqlInjectionPanel.setVisible(hasRule);
        if (!hasRule) {
            return;
        }
        boolean enabled = IdeaBuiltInSqlInjectionManager.hasEnabledMybatisMapperSqlInjection(project);
        if (enabled) {
            ideaSqlInjectionStatusLabel.setText(MybatisXBundle.message("settings.dataSourceQuery.ideaSqlInjection.enabled"));
            ideaSqlInjectionStatusLabel.setIcon(AllIcons.General.Warning);
            ideaSqlInjectionToggleLink.setText(MybatisXBundle.message("xmlDataSource.action.disableIdeaSqlInjection"));
        } else {
            ideaSqlInjectionStatusLabel.setText(MybatisXBundle.message("settings.dataSourceQuery.ideaSqlInjection.disabled"));
            ideaSqlInjectionStatusLabel.setIcon(AllIcons.General.InspectionsOK);
            ideaSqlInjectionToggleLink.setText(MybatisXBundle.message("xmlDataSource.action.restoreIdeaSqlInjection"));
        }
        ideaSqlInjectionHintLabel.setText("<html>" + MybatisXBundle.message("settings.dataSourceQuery.ideaSqlInjection.hint") + "</html>");
        ideaSqlInjectionPanel.revalidate();
        ideaSqlInjectionPanel.repaint();
    }

    private @Nullable Project resolveActiveProject() {
        if (ApplicationManager.getApplication() == null) {
            return null;
        }
        try {
            Project fromContext = CommonDataKeys.PROJECT.getData(DataManager.getInstance().getDataContext(rootPanel));
            if (fromContext != null && !fromContext.isDisposed()) {
                return fromContext;
            }
            for (Project open : ProjectManager.getInstance().getOpenProjects()) {
                if (!open.isDisposed()) {
                    return open;
                }
            }
        } catch (RuntimeException ignored) {
        }
        return null;
    }

    private void updateCascadeSummary() {
        DataSourceProviderMode mode = getSelectedMode();
        boolean mybatisXActive = mode == DataSourceProviderMode.MYBATISX;
        boolean queryFeaturesActive = mode != DataSourceProviderMode.NONE;
        boolean syncAvailable = mode == DataSourceProviderMode.DATAGRIP && databasePluginAvailable;
        scopeProjectRadio.setEnabled(queryFeaturesActive);
        scopeXmlFileRadio.setEnabled(queryFeaturesActive);
        scopeTagRadio.setEnabled(queryFeaturesActive);
        syncIdeaScopeCheckBox.setEnabled(syncAvailable);
        showXmlDataSourceBarCheckBox.setEnabled(queryFeaturesActive);

        String dialogKey = switch (mode) {
            case DATAGRIP -> "settings.dataSourceQuery.summary.dialog.datagrip";
            case MYBATISX -> "settings.dataSourceQuery.summary.dialog.mybatisx";
            case NONE -> "settings.dataSourceQuery.summary.dialog.none";
        };
        dialogBehaviorStatusLabel.setText(MybatisXBundle.message(dialogKey));
        dialogBehaviorStatusLabel.setForeground(mode == DataSourceProviderMode.NONE ? STATUS_DISABLED_FG : UIUtil.getLabelForeground());

        String dsStateBadge = MybatisXBundle.message(
            mybatisXActive
                ? "settings.dataSourceQuery.summary.status.enabled"
                : (mode == DataSourceProviderMode.DATAGRIP
                    ? "settings.dataSourceQuery.summary.status.disabledByDataGrip"
                    : "settings.dataSourceQuery.summary.status.disabledByNone")
        );
        Color dsBadgeColor = mybatisXActive ? STATUS_ENABLED_FG : STATUS_DISABLED_FG;

        String queryStateBadge = MybatisXBundle.message(
            queryFeaturesActive
                ? "settings.dataSourceQuery.summary.status.enabled"
                : "settings.dataSourceQuery.summary.status.disabledByNone"
        );
        Color queryBadgeColor = queryFeaturesActive ? STATUS_ENABLED_FG : STATUS_DISABLED_FG;

        dataSourcesChildStatusLabel.setText(MybatisXBundle.message(
            "settings.dataSourceQuery.summary.childRow",
            MybatisXBundle.message("settings.dataSources.displayName"),
            dsStateBadge
        ));
        dataSourcesChildStatusLabel.setForeground(dsBadgeColor);
        openDataSourcesLink.setVisible(mybatisXActive);

        extractorChildStatusLabel.setText(MybatisXBundle.message(
            "settings.dataSourceQuery.summary.childRow",
            MybatisXBundle.message("settings.dataExtractor.displayName"),
            queryStateBadge
        ));
        extractorChildStatusLabel.setForeground(queryBadgeColor);
        openExtractorLink.setVisible(queryFeaturesActive);

        excelChildStatusLabel.setText(MybatisXBundle.message(
            "settings.dataSourceQuery.summary.childRow",
            MybatisXBundle.message("settings.excelExport.displayName"),
            queryStateBadge
        ));
        excelChildStatusLabel.setForeground(queryBadgeColor);
        openExcelLink.setVisible(queryFeaturesActive);
    }
}
