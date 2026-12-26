package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.format.config.CustomDialectConfig;
import com.baomidou.plugin.idea.mybatisx.format.dialect.BuiltInDialects;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.druid.DruidRuntimeConfig;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.rules.SqlValidationRuleRegistry;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.ui.JBColor;
import com.intellij.ui.SimpleListCellRenderer;
import com.intellij.ui.TitledSeparator;
import com.intellij.ui.ToolbarDecorator;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.table.AbstractTableModel;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.event.ActionListener;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;

/**
 * Parent settings panel for {@code Settings -> Tools -> MybatisX -> SQL Language & Editing}.
 * <p>
 * Centralizes the shared global default SQL dialect and custom SQL dialect definitions so that
 * both {@link SqlFormatterConfigurable} and {@link SqlHighlightingConfigurable} inherit them cleanly,
 * even when SQL Formatting is disabled.
 */
public final class SqlLanguageSettingsPanel {

    private final @Nullable BiConsumer<String, Map<String, CustomDialectConfig>> onDialectChanged;
    private final JPanel rootPanel;

    private final JBLabel introIconLabel = new JBLabel(AllIcons.General.Information);
    private final JTextArea introBannerArea = createWrapHintArea();

    private final TitledSeparator dialectSeparator = new TitledSeparator();
    private final JBLabel defaultDialectLabel = new JBLabel();
    private final ComboBox<String> dialectCombo = new ComboBox<>();
    private final JTextArea defaultDialectHintArea = createWrapHintArea();

    private final TitledSeparator customDialectsSeparator = new TitledSeparator();
    private final JBLabel customDialectsDescLabel = new JBLabel();
    private final Map<String, CustomDialectConfig> customDialects = new LinkedHashMap<>();
    private final CustomDialectTableModel customDialectTableModel = new CustomDialectTableModel();
    private final JBTable customDialectTable = new JBTable(customDialectTableModel);

    private final TitledSeparator validationRulesSeparator = new TitledSeparator();
    private final JTextArea validationRulesHintArea = createWrapHintArea();
    private final JTextArea validationRulesArea = new JTextArea(8, 40);
    private final JButton viewBuiltInRulesButton = new JButton();
    private final JButton insertSampleRulesButton = new JButton();

    private final TitledSeparator foreachSeparator = new TitledSeparator();
    private final JBCheckBox foreachPrioritizeCollectionsCheckBox = new JBCheckBox("", true);
    private final JBCheckBox foreachExpandTemplatesCheckBox = new JBCheckBox("", true);
    private final JBLabel foreachItemNamingLabel = new JBLabel();
    private final ComboBox<ForeachItemNamingStrategy> foreachItemNamingCombo =
        new ComboBox<>(ForeachItemNamingStrategy.values());
    private final JBLabel foreachTemplatesDescLabel = new JBLabel();
    private final List<ForeachTemplateConfig> foreachTemplates = new ArrayList<>();
    private final ForeachTemplateTableModel foreachTemplateTableModel = new ForeachTemplateTableModel();
    private final JBTable foreachTemplateTable = new JBTable(foreachTemplateTableModel);
    private final JButton foreachRestoreDefaultsButton = new JButton();

    private final DruidRuntimeSettingsSection druidRuntimeSection = new DruidRuntimeSettingsSection();

    private final TitledSeparator childrenSeparator = new TitledSeparator();
    private final JBLabel formatterSummaryLabel = new JBLabel();
    private final ActionLink openFormatterLink = new ActionLink("", (ActionListener) e ->
        SettingsSessionContext.navigateToConfigurable(getRootPanel(), SqlFormatterConfigurable.ID));
    private final JBLabel highlightingSummaryLabel = new JBLabel();
    private final ActionLink openHighlightingLink = new ActionLink("", (ActionListener) e ->
        SettingsSessionContext.navigateToConfigurable(getRootPanel(), SqlHighlightingConfigurable.ID));

    private boolean updatingUi;

    public SqlLanguageSettingsPanel(@Nullable BiConsumer<String, Map<String, CustomDialectConfig>> onDialectChanged) {
        this.onDialectChanged = onDialectChanged;

        dialectCombo.setEditable(true);
        defaultDialectLabel.setLabelFor(dialectCombo);
        defaultDialectHintArea.setForeground(UIUtil.getContextHelpForeground());
        customDialectsDescLabel.setFont(JBUI.Fonts.smallFont());
        customDialectsDescLabel.setForeground(UIUtil.getContextHelpForeground());

        JPanel introBanner = new JPanel(new BorderLayout(JBUI.scale(6), 0));
        introBanner.setBackground(SettingsSessionContext.INFO_BANNER_BG);
        introBanner.setBorder(JBUI.Borders.compound(
            JBUI.Borders.customLine(JBColor.border()),
            JBUI.Borders.empty(6, 10)
        ));
        introIconLabel.setVerticalAlignment(SwingConstants.TOP);
        introBanner.add(introIconLabel, BorderLayout.WEST);
        introBanner.add(introBannerArea, BorderLayout.CENTER);

        customDialectTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        customDialectTable.setFillsViewportHeight(true);
        JPanel tablePanel = ToolbarDecorator.createDecorator(customDialectTable)
            .setAddAction(btn -> addCustomDialect())
            .setEditAction(btn -> editSelectedCustomDialect())
            .setRemoveAction(btn -> removeSelectedCustomDialect())
            .disableUpDownActions()
            .createPanel();
        tablePanel.setPreferredSize(new Dimension(-1, JBUI.scale(190)));
        tablePanel.setMinimumSize(new Dimension(JBUI.scale(320), JBUI.scale(130)));

        JPanel customSection = new JPanel(new BorderLayout(0, JBUI.scale(6)));
        customSection.add(customDialectsDescLabel, BorderLayout.NORTH);
        customSection.add(tablePanel, BorderLayout.CENTER);

        validationRulesHintArea.setForeground(UIUtil.getContextHelpForeground());
        validationRulesArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, JBUI.Fonts.label().getSize()));
        validationRulesArea.setLineWrap(false);
        validationRulesArea.setTabSize(2);
        JBScrollPane rulesScrollPane = new JBScrollPane(validationRulesArea);
        rulesScrollPane.setPreferredSize(new Dimension(-1, JBUI.scale(150)));
        rulesScrollPane.setMinimumSize(new Dimension(JBUI.scale(320), JBUI.scale(110)));

        JPanel rulesButtonsPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0));
        rulesButtonsPanel.setOpaque(false);
        viewBuiltInRulesButton.addActionListener(e -> showBuiltInRulesDialog());
        insertSampleRulesButton.addActionListener(e -> insertSampleRules());
        rulesButtonsPanel.add(viewBuiltInRulesButton);
        rulesButtonsPanel.add(insertSampleRulesButton);

        JPanel rulesSection = new JPanel(new BorderLayout(0, JBUI.scale(6)));
        rulesSection.add(validationRulesHintArea, BorderLayout.NORTH);
        rulesSection.add(rulesScrollPane, BorderLayout.CENTER);
        rulesSection.add(rulesButtonsPanel, BorderLayout.SOUTH);

        foreachItemNamingLabel.setLabelFor(foreachItemNamingCombo);
        foreachItemNamingCombo.setRenderer(SimpleListCellRenderer.create("", strategy ->
            strategy == null ? "" : MybatisXBundle.message("foreachCompletion.itemNaming." + strategy.name())
        ));
        foreachItemNamingCombo.setSelectedItem(ForeachItemNamingStrategy.SMART_SINGULAR);
        foreachTemplatesDescLabel.setFont(JBUI.Fonts.smallFont());
        foreachTemplatesDescLabel.setForeground(UIUtil.getContextHelpForeground());

        foreachTemplateTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        foreachTemplateTable.setFillsViewportHeight(true);
        foreachTemplateTable.getColumnModel().getColumn(0).setMaxWidth(JBUI.scale(56));
        foreachTemplateTable.getColumnModel().getColumn(5).setMaxWidth(JBUI.scale(64));
        JPanel foreachTablePanel = ToolbarDecorator.createDecorator(foreachTemplateTable)
            .setAddAction(btn -> addForeachTemplate())
            .setEditAction(btn -> editSelectedForeachTemplate())
            .setRemoveAction(btn -> removeSelectedForeachTemplate())
            .setMoveUpAction(btn -> moveSelectedForeachTemplate(-1))
            .setMoveDownAction(btn -> moveSelectedForeachTemplate(1))
            .createPanel();
        foreachTablePanel.setPreferredSize(new Dimension(-1, JBUI.scale(150)));
        foreachTablePanel.setMinimumSize(new Dimension(JBUI.scale(320), JBUI.scale(110)));

        JPanel foreachRestoreRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        foreachRestoreRow.setOpaque(false);
        foreachRestoreDefaultsButton.addActionListener(e -> restoreDefaultForeachTemplates());
        foreachRestoreRow.add(foreachRestoreDefaultsButton);

        JPanel foreachTableSection = new JPanel(new BorderLayout(0, JBUI.scale(6)));
        foreachTableSection.add(foreachTemplatesDescLabel, BorderLayout.NORTH);
        foreachTableSection.add(foreachTablePanel, BorderLayout.CENTER);
        foreachTableSection.add(foreachRestoreRow, BorderLayout.SOUTH);

        JPanel foreachSection = FormBuilder.createFormBuilder()
            .addComponent(foreachPrioritizeCollectionsCheckBox)
            .addComponent(foreachExpandTemplatesCheckBox)
            .addLabeledComponent(foreachItemNamingLabel, foreachItemNamingCombo)
            .addVerticalGap(4)
            .addComponent(foreachTableSection)
            .getPanel();

        JPanel childrenCard = new JPanel(new GridLayout(2, 1, 0, JBUI.scale(6)));
        childrenCard.setBorder(JBUI.Borders.compound(
            JBUI.Borders.customLine(JBColor.border()),
            JBUI.Borders.empty(10, 12)
        ));
        childrenCard.setBackground(UIUtil.getPanelBackground());
        formatterSummaryLabel.setFont(JBFont.label());
        highlightingSummaryLabel.setFont(JBFont.label());
        childrenCard.add(buildChildRow(formatterSummaryLabel, openFormatterLink));
        childrenCard.add(buildChildRow(highlightingSummaryLabel, openHighlightingLink));

        JPanel dialectHintWrapper = new JPanel(new BorderLayout());
        dialectHintWrapper.setOpaque(false);
        dialectHintWrapper.setBorder(JBUI.Borders.empty(4, 4, 0, 0));
        dialectHintWrapper.add(defaultDialectHintArea, BorderLayout.CENTER);

        rootPanel = FormBuilder.createFormBuilder()
            .addComponent(introBanner)
            .addVerticalGap(8)
            .addComponent(dialectSeparator)
            .addLabeledComponent(defaultDialectLabel, dialectCombo)
            .addComponent(dialectHintWrapper)
            .addVerticalGap(10)
            .addComponent(customDialectsSeparator)
            .addComponentFillVertically(customSection, 4)
            .addVerticalGap(10)
            .addComponent(validationRulesSeparator)
            .addComponent(rulesSection)
            .addVerticalGap(10)
            .addComponent(foreachSeparator)
            .addComponent(foreachSection)
            .addVerticalGap(10)
            .addComponent(druidRuntimeSection.getComponent())
            .addVerticalGap(10)
            .addComponent(childrenSeparator)
            .addComponent(childrenCard)
            .getPanel();
        rootPanel.setBorder(JBUI.Borders.empty(6, 10));

        dialectCombo.addActionListener(e -> {
            if (!updatingUi) {
                notifyDialectDraftChanged();
            }
        });

        refreshDialectCombo("ansi");
        loadForeachCompletionState(new ForeachCompletionSettingsState());
        applyTexts();
    }

    private static @NotNull JTextArea createWrapHintArea() {
        JTextArea area = new JTextArea();
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setEditable(false);
        area.setFocusable(false);
        area.setOpaque(false);
        area.setBorder(JBUI.Borders.empty());
        area.setFont(JBUI.Fonts.smallFont());
        area.setColumns(20);
        area.setMinimumSize(new Dimension(0, 0));
        return area;
    }

    private static @NotNull JPanel buildChildRow(@NotNull JBLabel label, @NotNull ActionLink link) {
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(8), 0));
        row.setOpaque(false);
        row.add(label);
        row.add(link);
        return row;
    }

    public @NotNull JPanel getRootPanel() {
        return rootPanel;
    }

    public void loadDialectState(@Nullable String dialect, @Nullable Map<String, CustomDialectConfig> custom) {
        updatingUi = true;
        try {
            customDialects.clear();
            customDialects.putAll(SettingsSessionContext.deepCopyCustomDialects(custom));
            customDialectTableModel.fireTableDataChanged();
            refreshDialectCombo(dialect);
        } finally {
            updatingUi = false;
        }
    }

    public @NotNull String getSelectedDialect() {
        Object editorItem = dialectCombo.isEditable()
            ? dialectCombo.getEditor().getItem()
            : dialectCombo.getSelectedItem();
        if (editorItem == null) {
            editorItem = dialectCombo.getSelectedItem();
        }
        String val = editorItem == null ? "ansi" : String.valueOf(editorItem).trim();
        return val.isEmpty() ? "ansi" : val;
    }

    public @NotNull Map<String, CustomDialectConfig> getCustomDialectsCopy() {
        return SettingsSessionContext.deepCopyCustomDialects(customDialects);
    }

    public @NotNull String getValidationRulesJson() {
        String text = validationRulesArea.getText();
        return text == null ? "" : text.trim();
    }

    public void loadValidationRulesJson(@Nullable String json) {
        validationRulesArea.setText(json == null ? "" : json);
        validationRulesArea.setCaretPosition(0);
    }

    public void loadForeachCompletionState(@Nullable ForeachCompletionSettingsState state) {
        ForeachCompletionSettingsState effective = state == null ? new ForeachCompletionSettingsState() : state;
        boolean prevUpdating = updatingUi;
        updatingUi = true;
        try {
            foreachPrioritizeCollectionsCheckBox.setSelected(effective.isPrioritizeCollectionsEnabled());
            foreachExpandTemplatesCheckBox.setSelected(effective.isExpandTemplatesInCollectionEnabled());
            foreachItemNamingCombo.setSelectedItem(effective.resolveItemNamingStrategy());
            foreachTemplates.clear();
            for (ForeachTemplateConfig tpl : effective.resolveTemplates()) {
                foreachTemplates.add(tpl.copy());
            }
            foreachTemplateTableModel.fireTableDataChanged();
        } finally {
            updatingUi = prevUpdating;
        }
    }

    public @NotNull ForeachCompletionSettingsState getForeachCompletionStateCopy() {
        ForeachCompletionSettingsState copy = new ForeachCompletionSettingsState();
        copy.setPrioritizeCollections(foreachPrioritizeCollectionsCheckBox.isSelected());
        copy.setExpandTemplatesInCollection(foreachExpandTemplatesCheckBox.isSelected());
        Object selected = foreachItemNamingCombo.getSelectedItem();
        copy.setItemNamingStrategyOption(selected instanceof ForeachItemNamingStrategy strategy
            ? strategy
            : ForeachItemNamingStrategy.SMART_SINGULAR);
        List<ForeachTemplateConfig> tplCopies = new ArrayList<>(foreachTemplates.size());
        for (ForeachTemplateConfig tpl : foreachTemplates) {
            tplCopies.add(tpl.copy());
        }
        copy.setTemplates(tplCopies);
        return copy;
    }

    public void loadDruidRuntimeState(@Nullable Project project,
                                      @Nullable DruidRuntimeConfig globalConfig,
                                      boolean projectOverride,
                                      @Nullable DruidRuntimeConfig projectConfig) {
        druidRuntimeSection.loadState(project, globalConfig, projectOverride, projectConfig);
    }

    public @NotNull DruidRuntimeConfig getDruidGlobalConfigCopy() {
        return druidRuntimeSection.getGlobalConfigCopy();
    }

    public boolean isDruidProjectOverrideEnabled() {
        return druidRuntimeSection.isProjectOverrideEnabled();
    }

    public @NotNull DruidRuntimeConfig getDruidProjectConfigCopy() {
        return druidRuntimeSection.getProjectConfigCopy();
    }

    public @Nullable Project getDruidActiveProject() {
        return druidRuntimeSection.getActiveProject();
    }

    public void dispose() {
        druidRuntimeSection.dispose();
    }

    public void applyTexts() {
        introBannerArea.setText(MybatisXBundle.message("settings.sqlLanguage.intro"));
        dialectSeparator.setText(MybatisXBundle.message("settings.sqlLanguage.section.defaultDialect"));
        defaultDialectLabel.setText(MybatisXBundle.message("sqlFormatter.label.dialect"));
        defaultDialectHintArea.setText(MybatisXBundle.message("settings.sqlLanguage.defaultDialect.hint"));
        customDialectsSeparator.setText(MybatisXBundle.message("settings.sqlLanguage.section.customDialects"));
        customDialectsDescLabel.setText(MybatisXBundle.message("sqlFormatter.customDialects.description"));
        customDialectTableModel.fireTableStructureChanged();

        validationRulesSeparator.setText(MybatisXBundle.message("settings.sqlLanguage.section.validationRules"));
        validationRulesHintArea.setText(MybatisXBundle.message("settings.sqlLanguage.validationRules.hint"));
        viewBuiltInRulesButton.setText(MybatisXBundle.message("settings.sqlLanguage.validationRules.viewBuiltIn"));
        insertSampleRulesButton.setText(MybatisXBundle.message("settings.sqlLanguage.validationRules.insertSample"));

        foreachSeparator.setText(MybatisXBundle.message("settings.sqlLanguage.section.foreachCompletion"));
        foreachPrioritizeCollectionsCheckBox.setText(MybatisXBundle.message("foreachCompletion.checkbox.prioritizeCollections"));
        foreachExpandTemplatesCheckBox.setText(MybatisXBundle.message("foreachCompletion.checkbox.expandTemplatesInCollection"));
        foreachItemNamingLabel.setText(MybatisXBundle.message("foreachCompletion.label.itemNamingStrategy"));
        foreachItemNamingCombo.repaint();
        foreachTemplatesDescLabel.setText(MybatisXBundle.message("foreachCompletion.templates.description"));
        foreachRestoreDefaultsButton.setText(MybatisXBundle.message("foreachCompletion.button.restoreDefaults"));
        foreachTemplateTableModel.fireTableStructureChanged();
        configureForeachTableColumnWidths();

        druidRuntimeSection.applyTexts();

        childrenSeparator.setText(MybatisXBundle.message("settings.sqlLanguage.section.subpages"));
        formatterSummaryLabel.setText(MybatisXBundle.message("settings.sqlLanguage.subpage.formatter"));
        highlightingSummaryLabel.setText(MybatisXBundle.message("settings.sqlLanguage.subpage.highlighting"));
        String openText = MybatisXBundle.message("settings.common.openSubpage");
        openFormatterLink.setText(openText);
        openHighlightingLink.setText(openText);

        rootPanel.revalidate();
        rootPanel.repaint();
    }

    private void showBuiltInRulesDialog() {
        JTextArea area = new JTextArea(SqlValidationRuleRegistry.getBuiltInRulesJson());
        area.setEditable(false);
        area.setFont(new Font(Font.MONOSPACED, Font.PLAIN, JBUI.Fonts.label().getSize()));
        area.setCaretPosition(0);
        JBScrollPane scroll = new JBScrollPane(area);
        scroll.setPreferredSize(new Dimension(JBUI.scale(620), JBUI.scale(420)));
        DialogWrapper dialog = new DialogWrapper(rootPanel, false) {
            {
                setTitle(MybatisXBundle.message("settings.sqlLanguage.validationRules.builtInTitle"));
                init();
            }

            @Override
            protected @Nullable JComponent createCenterPanel() {
                return scroll;
            }
        };
        dialog.show();
    }

    private void insertSampleRules() {
        String sample = """
            {
              "dialects": {
                "mysql": {
                  "astRules": [
                    { "node": "binaryOp", "operator": "COLLATE", "action": "skipRight" }
                  ],
                  "ignoreIdentifiers": [],
                  "ignorePropertyNames": [],
                  "functionArgTokenRules": [
                    {
                      "functions": ["CONVERT"],
                      "tokenPattern": "^(?:utf8mb4|utf8|latin1)(?:_[a-z0-9]+)*$"
                    }
                  ],
                  "parserRewrites": [
                    {
                      "name": "strip-example-hint",
                      "pattern": "/\\\\*\\\\+[^*]*\\\\*/",
                      "replacement": " ",
                      "action": "replace",
                      "skipCommentsAndStrings": false
                    }
                  ]
                }
              }
            }
            """;
        validationRulesArea.setText(sample);
        validationRulesArea.setCaretPosition(0);
    }

    private void addCustomDialect() {
        CustomDialectEditorDialog dialog = new CustomDialectEditorDialog(
            rootPanel, null, null, collectKnownDialectIds(null)
        );
        if (dialog.showAndGet()) {
            String name = dialog.getDialectName();
            customDialects.put(name, dialog.toCustomDialectConfig());
            customDialectTableModel.fireTableDataChanged();
            refreshDialectCombo(getSelectedDialect());
            notifyDialectDraftChanged();
        }
    }

    private void editSelectedCustomDialect() {
        int row = customDialectTable.getSelectedRow();
        if (row < 0) {
            return;
        }
        String oldName = customDialectTableModel.getKeyAt(row);
        CustomDialectConfig existing = customDialects.get(oldName);
        CustomDialectEditorDialog dialog = new CustomDialectEditorDialog(
            rootPanel, oldName, existing, collectKnownDialectIds(oldName)
        );
        if (dialog.showAndGet()) {
            String newName = dialog.getDialectName();
            if (!oldName.equals(newName)) {
                customDialects.remove(oldName);
            }
            customDialects.put(newName, dialog.toCustomDialectConfig());
            customDialectTableModel.fireTableDataChanged();
            refreshDialectCombo(getSelectedDialect());
            notifyDialectDraftChanged();
        }
    }

    private void removeSelectedCustomDialect() {
        int row = customDialectTable.getSelectedRow();
        if (row < 0) {
            return;
        }
        String key = customDialectTableModel.getKeyAt(row);
        customDialects.remove(key);
        customDialectTableModel.fireTableDataChanged();
        refreshDialectCombo(getSelectedDialect());
        notifyDialectDraftChanged();
    }

    private Set<String> collectKnownDialectIds(@Nullable String excludeCustomName) {
        Set<String> ids = new LinkedHashSet<>(BuiltInDialects.all().keySet());
        for (String key : customDialects.keySet()) {
            if (excludeCustomName == null || !key.equalsIgnoreCase(excludeCustomName)) {
                ids.add(key.toLowerCase(Locale.ROOT));
            }
        }
        return ids;
    }

    private void refreshDialectCombo(@Nullable String selected) {
        boolean prevUpdating = updatingUi;
        updatingUi = true;
        try {
            DefaultComboBoxModel<String> model = new DefaultComboBoxModel<>();
            for (String builtIn : BuiltInDialects.all().keySet()) {
                model.addElement(builtIn);
            }
            for (String custom : customDialects.keySet()) {
                if (model.getIndexOf(custom) < 0) {
                    model.addElement(custom);
                }
            }
            dialectCombo.setModel(model);
            String target = (selected == null || selected.isBlank()) ? "ansi" : selected.trim();
            dialectCombo.setSelectedItem(target);
        } finally {
            updatingUi = prevUpdating;
        }
    }

    private void notifyDialectDraftChanged() {
        if (onDialectChanged != null) {
            onDialectChanged.accept(getSelectedDialect(), getCustomDialectsCopy());
        }
    }

    private void addForeachTemplate() {
        ForeachTemplateEditorDialog dialog = new ForeachTemplateEditorDialog(rootPanel, null);
        if (dialog.showAndGet()) {
            foreachTemplates.add(dialog.toConfig());
            int last = foreachTemplates.size() - 1;
            foreachTemplateTableModel.fireTableRowsInserted(last, last);
            foreachTemplateTable.getSelectionModel().setSelectionInterval(last, last);
        }
    }

    private void editSelectedForeachTemplate() {
        int row = foreachTemplateTable.getSelectedRow();
        if (row < 0 || row >= foreachTemplates.size()) {
            return;
        }
        ForeachTemplateEditorDialog dialog = new ForeachTemplateEditorDialog(rootPanel, foreachTemplates.get(row));
        if (dialog.showAndGet()) {
            foreachTemplates.set(row, dialog.toConfig());
            foreachTemplateTableModel.fireTableRowsUpdated(row, row);
        }
    }

    private void removeSelectedForeachTemplate() {
        int row = foreachTemplateTable.getSelectedRow();
        if (row < 0 || row >= foreachTemplates.size()) {
            return;
        }
        foreachTemplates.remove(row);
        foreachTemplateTableModel.fireTableDataChanged();
        if (!foreachTemplates.isEmpty()) {
            int next = Math.min(row, foreachTemplates.size() - 1);
            foreachTemplateTable.getSelectionModel().setSelectionInterval(next, next);
        }
    }

    private void moveSelectedForeachTemplate(int delta) {
        int row = foreachTemplateTable.getSelectedRow();
        int target = row + delta;
        if (row < 0 || target < 0 || target >= foreachTemplates.size()) {
            return;
        }
        ForeachTemplateConfig item = foreachTemplates.remove(row);
        foreachTemplates.add(target, item);
        foreachTemplateTableModel.fireTableDataChanged();
        foreachTemplateTable.getSelectionModel().setSelectionInterval(target, target);
    }

    private void restoreDefaultForeachTemplates() {
        foreachPrioritizeCollectionsCheckBox.setSelected(true);
        foreachExpandTemplatesCheckBox.setSelected(true);
        foreachItemNamingCombo.setSelectedItem(ForeachItemNamingStrategy.SMART_SINGULAR);
        foreachTemplates.clear();
        foreachTemplates.addAll(ForeachTemplateConfig.defaultTemplates());
        foreachTemplateTableModel.fireTableDataChanged();
    }

    private void configureForeachTableColumnWidths() {
        if (foreachTemplateTable.getColumnModel().getColumnCount() >= 6) {
            foreachTemplateTable.getColumnModel().getColumn(0).setMaxWidth(JBUI.scale(56));
            foreachTemplateTable.getColumnModel().getColumn(5).setMaxWidth(JBUI.scale(64));
        }
    }

    private final class ForeachTemplateTableModel extends AbstractTableModel {
        private final String[] columnKeys = {
            "foreachCompletion.templates.column.enabled",
            "foreachCompletion.templates.column.name",
            "foreachCompletion.templates.column.open",
            "foreachCompletion.templates.column.separator",
            "foreachCompletion.templates.column.close",
            "foreachCompletion.templates.column.insertBody"
        };

        @Override
        public int getRowCount() {
            return foreachTemplates.size();
        }

        @Override
        public int getColumnCount() {
            return columnKeys.length;
        }

        @Override
        public String getColumnName(int column) {
            return MybatisXBundle.message(columnKeys[column]);
        }

        @Override
        public Class<?> getColumnClass(int columnIndex) {
            return (columnIndex == 0 || columnIndex == 5) ? Boolean.class : String.class;
        }

        @Override
        public boolean isCellEditable(int rowIndex, int columnIndex) {
            return columnIndex == 0 || columnIndex == 5;
        }

        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            ForeachTemplateConfig tpl = foreachTemplates.get(rowIndex);
            return switch (columnIndex) {
                case 0 -> tpl.isEnabled();
                case 1 -> tpl.resolveDisplayName();
                case 2 -> tpl.getOpen() == null ? "" : tpl.getOpen();
                case 3 -> tpl.getSeparator() == null ? "" : tpl.getSeparator();
                case 4 -> tpl.getClose() == null ? "" : tpl.getClose();
                case 5 -> tpl.isInsertItemBody();
                default -> "";
            };
        }

        @Override
        public void setValueAt(Object aValue, int rowIndex, int columnIndex) {
            if (rowIndex < 0 || rowIndex >= foreachTemplates.size()) {
                return;
            }
            ForeachTemplateConfig tpl = foreachTemplates.get(rowIndex);
            if (columnIndex == 0 && aValue instanceof Boolean b) {
                tpl.setEnabled(b);
                fireTableCellUpdated(rowIndex, columnIndex);
            } else if (columnIndex == 5 && aValue instanceof Boolean b) {
                tpl.setInsertItemBody(b);
                fireTableCellUpdated(rowIndex, columnIndex);
            }
        }
    }

    private final class CustomDialectTableModel extends AbstractTableModel {
        private final String[] columnKeys = {
            "sqlFormatter.customDialects.column.name",
            "sqlFormatter.customDialects.column.extends",
            "sqlFormatter.customDialects.column.idQuote",
            "sqlFormatter.customDialects.column.strQuote",
            "sqlFormatter.customDialects.column.extraKeywords",
            "sqlFormatter.customDialects.column.extraFunctions"
        };

        String getKeyAt(int row) {
            return new ArrayList<>(customDialects.keySet()).get(row);
        }

        @Override
        public int getRowCount() {
            return customDialects.size();
        }

        @Override
        public int getColumnCount() {
            return columnKeys.length;
        }

        @Override
        public String getColumnName(int column) {
            return MybatisXBundle.message(columnKeys[column]);
        }

        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            String key = getKeyAt(rowIndex);
            CustomDialectConfig cfg = customDialects.get(key);
            if (cfg == null) {
                return "";
            }
            return switch (columnIndex) {
                case 0 -> key;
                case 1 -> safeStr(cfg.getExtendsDialect());
                case 2 -> safeStr(cfg.getIdentifierQuote());
                case 3 -> safeStr(cfg.getStringQuote());
                case 4 -> String.join(", ", cfg.getExtraKeywords());
                case 5 -> String.join(", ", cfg.getExtraFunctions());
                default -> "";
            };
        }

        private String safeStr(@Nullable String s) {
            return s == null ? "" : s;
        }
    }
}
