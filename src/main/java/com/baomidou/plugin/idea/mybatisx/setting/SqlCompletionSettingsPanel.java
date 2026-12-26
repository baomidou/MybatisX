package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.format.config.CustomDialectConfig;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.fileChooser.FileChooser;
import com.intellij.openapi.fileChooser.FileChooserDescriptor;
import com.intellij.openapi.fileChooser.FileChooserFactory;
import com.intellij.openapi.fileChooser.FileSaverDescriptor;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileWrapper;
import com.intellij.ui.JBColor;
import com.intellij.ui.SimpleListCellRenderer;
import com.intellij.ui.TitledSeparator;
import com.intellij.ui.ToolbarDecorator;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBTabbedPane;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.table.AbstractTableModel;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.event.ActionListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Dedicated Settings panel under
 * {@code Settings -> Tools -> MybatisX -> SQL Language & Editing -> SQL Smart Completion}.
 * <p>
 * Organizes smart completion configuration into three clean tabs:
 * <ol>
 *   <li>General &amp; {@code <if>} type-aware null/empty check rules</li>
 *   <li>{@code <foreach>} collection ranking, Map indexing, naming strategy, and attribute/tag templates</li>
 *   <li>Configurable MyBatis dynamic tag &amp; SQL syntax template library with dialect filtering and JSON sharing</li>
 * </ol>
 */
public final class SqlCompletionSettingsPanel {

    private final JPanel rootPanel = new JPanel(new BorderLayout(0, JBUI.scale(8)));

    // Header: master switch + inherited dialect + JSON import/export
    private final JBCheckBox enableSmartCompletionCheckBox = new JBCheckBox("", true);
    private final JBLabel inheritedDialectTitleLabel = new JBLabel();
    private final JBLabel inheritedDialectValueLabel = new JBLabel("ansi");
    private final ActionLink editDialectLink = new ActionLink("", (ActionListener) e ->
        SettingsSessionContext.navigateToConfigurable(getRootPanel(), SqlLanguageConfigurable.ID));
    private final JButton importJsonButton = new JButton();
    private final JButton exportJsonButton = new JButton();

    private final JBTabbedPane tabbedPane = new JBTabbedPane();

    // Tab 1: General & <if>
    private final TitledSeparator ifGeneralSeparator = new TitledSeparator();
    private final JBCheckBox expandTemplatesInTestCheckBox = new JBCheckBox("", true);
    private final JBCheckBox autoAddContextClauseCheckBox = new JBCheckBox("", true);
    private final JBCheckBox enableIncludeSqlCheckBox = new JBCheckBox("", true);
    private final TitledSeparator ifRulesSeparator = new TitledSeparator();
    private final JTextArea ifRulesHintArea = createWrapHintArea();
    private final List<IfTestRuleConfig> ifTestRules = new ArrayList<>();
    private final IfTestRuleTableModel ifTestRuleTableModel = new IfTestRuleTableModel();
    private final JBTable ifTestRuleTable = new JBTable(ifTestRuleTableModel);
    private final JButton ifRulesRestoreButton = new JButton();

    // Tab 2: <foreach>
    private final TitledSeparator foreachBehaviorSeparator = new TitledSeparator();
    private final JBCheckBox foreachPrioritizeCollectionsCheckBox = new JBCheckBox("", true);
    private final JBCheckBox foreachExpandTemplatesCheckBox = new JBCheckBox("", true);
    private final JBCheckBox foreachAutoIndexForMapCheckBox = new JBCheckBox("", true);
    private final JBLabel foreachItemNamingLabel = new JBLabel();
    private final ComboBox<ForeachItemNamingStrategy> foreachItemNamingCombo =
        new ComboBox<>(ForeachItemNamingStrategy.values());
    private final TitledSeparator foreachTemplatesSeparator = new TitledSeparator();
    private final JBLabel foreachTemplatesDescLabel = new JBLabel();
    private final List<ForeachTemplateConfig> foreachTemplates = new ArrayList<>();
    private final ForeachTemplateTableModel foreachTemplateTableModel = new ForeachTemplateTableModel();
    private final JBTable foreachTemplateTable = new JBTable(foreachTemplateTableModel);
    private final JButton foreachRestoreDefaultsButton = new JButton();

    // Tab 3: Tag & SQL Syntax Templates
    private final JBLabel snippetIntroIcon = new JBLabel(AllIcons.General.Information);
    private final JTextArea snippetIntroArea = createWrapHintArea();
    private final JBLabel snippetFilterLabel = new JBLabel();
    private final ComboBox<SnippetCategoryFilter> snippetCategoryFilterCombo =
        new ComboBox<>(SnippetCategoryFilter.values());
    private final List<SqlSnippetTemplateConfig> allSnippetTemplates = new ArrayList<>();
    private final List<SqlSnippetTemplateConfig> filteredSnippetTemplates = new ArrayList<>();
    private final SnippetTemplateTableModel snippetTableModel = new SnippetTemplateTableModel();
    private final JBTable snippetTable = new JBTable(snippetTableModel);
    private final JButton snippetDuplicateButton = new JButton();
    private final JButton snippetRestoreDefaultsButton = new JButton();

    private String inheritedDialect = "ansi";
    private Map<String, CustomDialectConfig> inheritedCustomDialects = new LinkedHashMap<>();
    private boolean updatingUi;

    enum SnippetCategoryFilter {
        ALL,
        MYBATIS_TAG,
        SQL_SYNTAX,
        CUSTOM
    }

    public SqlCompletionSettingsPanel() {
        JPanel headerPanel = buildHeaderPanel();
        JPanel generalIfTab = buildGeneralAndIfTab();
        JPanel foreachTab = buildForeachTab();
        JPanel snippetsTab = buildSnippetsTab();

        tabbedPane.addTab("", generalIfTab);
        tabbedPane.addTab("", foreachTab);
        tabbedPane.addTab("", snippetsTab);

        rootPanel.setBorder(JBUI.Borders.empty(6, 10));
        rootPanel.add(headerPanel, BorderLayout.NORTH);
        rootPanel.add(tabbedPane, BorderLayout.CENTER);

        enableSmartCompletionCheckBox.addActionListener(e -> {
            if (!updatingUi) {
                updateCascadeEnablement();
            }
        });

        loadFrom(new SqlCompletionSettingsState(), new ForeachCompletionSettingsState());
        applyTexts();
        updateCascadeEnablement();
    }

    private @NotNull JPanel buildHeaderPanel() {
        JPanel topRow = new JPanel(new BorderLayout(JBUI.scale(8), 0));
        topRow.setOpaque(false);
        enableSmartCompletionCheckBox.setFont(JBFont.label().asBold());
        topRow.add(enableSmartCompletionCheckBox, BorderLayout.WEST);

        JPanel ioButtons = new JPanel(new FlowLayout(FlowLayout.RIGHT, JBUI.scale(6), 0));
        ioButtons.setOpaque(false);
        importJsonButton.addActionListener(e -> importConfigJson());
        exportJsonButton.addActionListener(e -> exportConfigJson());
        ioButtons.add(importJsonButton);
        ioButtons.add(exportJsonButton);
        topRow.add(ioButtons, BorderLayout.EAST);

        JPanel dialectRow = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(8), 0));
        dialectRow.setOpaque(false);
        inheritedDialectTitleLabel.setForeground(UIUtil.getContextHelpForeground());
        inheritedDialectValueLabel.setFont(JBFont.label().asBold());
        dialectRow.add(inheritedDialectTitleLabel);
        dialectRow.add(inheritedDialectValueLabel);
        dialectRow.add(editDialectLink);

        JPanel header = new JPanel(new BorderLayout(0, JBUI.scale(4)));
        header.setOpaque(false);
        header.add(topRow, BorderLayout.NORTH);
        header.add(dialectRow, BorderLayout.SOUTH);
        return header;
    }

    private @NotNull JPanel buildGeneralAndIfTab() {
        ifRulesHintArea.setForeground(UIUtil.getContextHelpForeground());

        ifTestRuleTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        ifTestRuleTable.setFillsViewportHeight(true);
        ifTestRuleTable.setRowHeight(JBUI.scale(24));
        ifTestRuleTable.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && ifTestRuleTable.isEnabled()) {
                    int col = ifTestRuleTable.columnAtPoint(e.getPoint());
                    if (col != 0) {
                        editSelectedIfRule();
                    }
                }
            }
        });

        JPanel ifRuleTablePanel = ToolbarDecorator.createDecorator(ifTestRuleTable)
            .setEditAction(btn -> editSelectedIfRule())
            .disableAddAction()
            .disableRemoveAction()
            .disableUpDownActions()
            .createPanel();
        ifRuleTablePanel.setPreferredSize(new Dimension(-1, JBUI.scale(175)));
        ifRuleTablePanel.setMinimumSize(new Dimension(JBUI.scale(320), JBUI.scale(140)));

        JPanel restoreRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        restoreRow.setOpaque(false);
        ifRulesRestoreButton.addActionListener(e -> restoreDefaultIfRules());
        restoreRow.add(ifRulesRestoreButton);

        JPanel rulesSection = new JPanel(new BorderLayout(0, JBUI.scale(6)));
        rulesSection.add(ifRulesHintArea, BorderLayout.NORTH);
        rulesSection.add(ifRuleTablePanel, BorderLayout.CENTER);
        rulesSection.add(restoreRow, BorderLayout.SOUTH);

        JPanel tab = FormBuilder.createFormBuilder()
            .addComponent(ifGeneralSeparator)
            .addComponent(expandTemplatesInTestCheckBox)
            .addComponent(autoAddContextClauseCheckBox)
            .addComponent(enableIncludeSqlCheckBox)
            .addVerticalGap(8)
            .addComponent(ifRulesSeparator)
            .addComponentFillVertically(rulesSection, 4)
            .getPanel();
        tab.setBorder(JBUI.Borders.empty(8, 6));
        return tab;
    }

    private @NotNull JPanel buildForeachTab() {
        foreachItemNamingLabel.setLabelFor(foreachItemNamingCombo);
        foreachItemNamingCombo.setRenderer(SimpleListCellRenderer.create("", strategy ->
            strategy == null ? "" : MybatisXBundle.message("foreachCompletion.itemNaming." + strategy.name())
        ));
        foreachItemNamingCombo.setSelectedItem(ForeachItemNamingStrategy.SMART_SINGULAR);

        foreachTemplatesDescLabel.setFont(JBUI.Fonts.smallFont());
        foreachTemplatesDescLabel.setForeground(UIUtil.getContextHelpForeground());

        foreachTemplateTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        foreachTemplateTable.setFillsViewportHeight(true);
        foreachTemplateTable.setRowHeight(JBUI.scale(24));
        foreachTemplateTable.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && foreachTemplateTable.isEnabled()) {
                    int col = foreachTemplateTable.columnAtPoint(e.getPoint());
                    if (col != 0 && col != 6 && col != 7) {
                        editSelectedForeachTemplate();
                    }
                }
            }
        });

        JPanel foreachTablePanel = ToolbarDecorator.createDecorator(foreachTemplateTable)
            .setAddAction(btn -> addForeachTemplate())
            .setEditAction(btn -> editSelectedForeachTemplate())
            .setRemoveAction(btn -> removeSelectedForeachTemplate())
            .setMoveUpAction(btn -> moveSelectedForeachTemplate(-1))
            .setMoveDownAction(btn -> moveSelectedForeachTemplate(1))
            .createPanel();
        foreachTablePanel.setPreferredSize(new Dimension(-1, JBUI.scale(190)));
        foreachTablePanel.setMinimumSize(new Dimension(JBUI.scale(320), JBUI.scale(130)));

        JPanel restoreRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        restoreRow.setOpaque(false);
        foreachRestoreDefaultsButton.addActionListener(e -> restoreDefaultForeachTemplates());
        restoreRow.add(foreachRestoreDefaultsButton);

        JPanel tableSection = new JPanel(new BorderLayout(0, JBUI.scale(6)));
        tableSection.add(foreachTemplatesDescLabel, BorderLayout.NORTH);
        tableSection.add(foreachTablePanel, BorderLayout.CENTER);
        tableSection.add(restoreRow, BorderLayout.SOUTH);

        JPanel tab = FormBuilder.createFormBuilder()
            .addComponent(foreachBehaviorSeparator)
            .addComponent(foreachPrioritizeCollectionsCheckBox)
            .addComponent(foreachExpandTemplatesCheckBox)
            .addComponent(foreachAutoIndexForMapCheckBox)
            .addLabeledComponent(foreachItemNamingLabel, foreachItemNamingCombo)
            .addVerticalGap(8)
            .addComponent(foreachTemplatesSeparator)
            .addComponentFillVertically(tableSection, 4)
            .getPanel();
        tab.setBorder(JBUI.Borders.empty(8, 6));
        return tab;
    }

    private @NotNull JPanel buildSnippetsTab() {
        JPanel banner = new JPanel(new BorderLayout(JBUI.scale(6), 0));
        banner.setBackground(SettingsSessionContext.INFO_BANNER_BG);
        banner.setBorder(JBUI.Borders.compound(
            JBUI.Borders.customLine(JBColor.border()),
            JBUI.Borders.empty(6, 10)
        ));
        snippetIntroIcon.setVerticalAlignment(SwingConstants.TOP);
        banner.add(snippetIntroIcon, BorderLayout.WEST);
        banner.add(snippetIntroArea, BorderLayout.CENTER);

        snippetCategoryFilterCombo.setRenderer(SimpleListCellRenderer.create("", filter ->
            filter == null ? "" : MybatisXBundle.message("sqlCompletion.snippet.filter." + filter.name())
        ));
        snippetCategoryFilterCombo.setSelectedItem(SnippetCategoryFilter.ALL);
        snippetCategoryFilterCombo.addActionListener(e -> {
            if (!updatingUi) {
                rebuildFilteredSnippets();
            }
        });

        JPanel filterRow = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0));
        filterRow.setOpaque(false);
        filterRow.add(snippetFilterLabel);
        filterRow.add(snippetCategoryFilterCombo);

        snippetTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        snippetTable.setFillsViewportHeight(true);
        snippetTable.setRowHeight(JBUI.scale(24));
        snippetTable.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && snippetTable.isEnabled()) {
                    int col = snippetTable.columnAtPoint(e.getPoint());
                    if (col != 0) {
                        editSelectedSnippet();
                    }
                }
            }
        });

        JPanel snippetTablePanel = ToolbarDecorator.createDecorator(snippetTable)
            .setAddAction(btn -> addSnippet())
            .setEditAction(btn -> editSelectedSnippet())
            .setRemoveAction(btn -> removeSelectedSnippet())
            .setMoveUpAction(btn -> moveSelectedSnippet(-1))
            .setMoveDownAction(btn -> moveSelectedSnippet(1))
            .createPanel();
        snippetTablePanel.setPreferredSize(new Dimension(-1, JBUI.scale(260)));
        snippetTablePanel.setMinimumSize(new Dimension(JBUI.scale(360), JBUI.scale(160)));

        JPanel bottomRow = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0));
        bottomRow.setOpaque(false);
        snippetDuplicateButton.addActionListener(e -> duplicateSelectedSnippet());
        snippetRestoreDefaultsButton.addActionListener(e -> restoreDefaultSnippets());
        bottomRow.add(snippetDuplicateButton);
        bottomRow.add(snippetRestoreDefaultsButton);

        JPanel north = new JPanel(new BorderLayout(0, JBUI.scale(6)));
        north.setOpaque(false);
        north.add(banner, BorderLayout.NORTH);
        north.add(filterRow, BorderLayout.SOUTH);

        JPanel tab = new JPanel(new BorderLayout(0, JBUI.scale(6)));
        tab.setBorder(JBUI.Borders.empty(8, 6));
        tab.add(north, BorderLayout.NORTH);
        tab.add(snippetTablePanel, BorderLayout.CENTER);
        tab.add(bottomRow, BorderLayout.SOUTH);
        return tab;
    }

    public @NotNull JPanel getRootPanel() {
        return rootPanel;
    }

    public @NotNull String getInheritedDialect() {
        return inheritedDialect;
    }

    public void updateInheritedDialect(@Nullable String dialect,
                                       @Nullable Map<String, CustomDialectConfig> customDialects) {
        this.inheritedDialect = (dialect == null || dialect.isBlank()) ? "ansi" : dialect.trim();
        this.inheritedCustomDialects = SettingsSessionContext.deepCopyCustomDialects(customDialects);
        inheritedDialectValueLabel.setText(this.inheritedDialect);
    }

    public void loadFrom(@Nullable SqlCompletionSettingsState completionState,
                         @Nullable ForeachCompletionSettingsState foreachState) {
        SqlCompletionSettingsState effectiveComp = completionState == null
            ? new SqlCompletionSettingsState()
            : completionState;
        ForeachCompletionSettingsState effectiveForeach = foreachState == null
            ? new ForeachCompletionSettingsState()
            : foreachState;

        boolean prevUpdating = updatingUi;
        updatingUi = true;
        try {
            enableSmartCompletionCheckBox.setSelected(effectiveComp.isSmartTagCompletionEnabled());
            expandTemplatesInTestCheckBox.setSelected(effectiveComp.isExpandTemplatesInTestAttributeEnabled());
            autoAddContextClauseCheckBox.setSelected(effectiveComp.isAutoAddContextClauseInIfEnabled());
            enableIncludeSqlCheckBox.setSelected(effectiveComp.isIncludeSqlCompletionEnabled());

            ifTestRules.clear();
            for (IfTestRuleConfig rule : effectiveComp.resolveIfTestRules()) {
                ifTestRules.add(rule.copy());
            }
            ifTestRuleTableModel.fireTableDataChanged();

            foreachPrioritizeCollectionsCheckBox.setSelected(effectiveForeach.isPrioritizeCollectionsEnabled());
            foreachExpandTemplatesCheckBox.setSelected(effectiveForeach.isExpandTemplatesInCollectionEnabled());
            foreachAutoIndexForMapCheckBox.setSelected(effectiveForeach.isAutoIndexForMapEnabled());
            foreachItemNamingCombo.setSelectedItem(effectiveForeach.resolveItemNamingStrategy());
            foreachTemplates.clear();
            for (ForeachTemplateConfig tpl : effectiveForeach.resolveTemplates()) {
                foreachTemplates.add(tpl.copy());
            }
            foreachTemplateTableModel.fireTableDataChanged();

            allSnippetTemplates.clear();
            for (SqlSnippetTemplateConfig tpl : effectiveComp.resolveSnippetTemplates()) {
                allSnippetTemplates.add(tpl.copy());
            }
            rebuildFilteredSnippets();
        } finally {
            updatingUi = prevUpdating;
        }
        updateCascadeEnablement();
    }

    public @NotNull SqlCompletionSettingsState getSqlCompletionStateCopy() {
        SqlCompletionSettingsState copy = new SqlCompletionSettingsState();
        copy.setEnableSmartTagCompletion(enableSmartCompletionCheckBox.isSelected());
        copy.setExpandTemplatesInTestAttribute(expandTemplatesInTestCheckBox.isSelected());
        copy.setAutoAddContextClauseInIf(autoAddContextClauseCheckBox.isSelected());
        copy.setEnableIncludeSqlCompletion(enableIncludeSqlCheckBox.isSelected());
        List<IfTestRuleConfig> ruleCopies = new ArrayList<>(ifTestRules.size());
        for (IfTestRuleConfig rule : ifTestRules) {
            ruleCopies.add(rule.copy());
        }
        copy.setIfTestRules(ruleCopies);
        List<SqlSnippetTemplateConfig> snippetCopies = new ArrayList<>(allSnippetTemplates.size());
        for (SqlSnippetTemplateConfig tpl : allSnippetTemplates) {
            snippetCopies.add(tpl.copy());
        }
        copy.setSnippetTemplates(snippetCopies);
        return copy;
    }

    public @NotNull ForeachCompletionSettingsState getForeachCompletionStateCopy() {
        ForeachCompletionSettingsState copy = new ForeachCompletionSettingsState();
        copy.setPrioritizeCollections(foreachPrioritizeCollectionsCheckBox.isSelected());
        copy.setExpandTemplatesInCollection(foreachExpandTemplatesCheckBox.isSelected());
        copy.setAutoIndexForMap(foreachAutoIndexForMapCheckBox.isSelected());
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

    public void setSmartCompletionEnabled(boolean enabled) {
        enableSmartCompletionCheckBox.setSelected(enabled);
        updateCascadeEnablement();
    }

    public boolean isSmartCompletionEnabled() {
        return enableSmartCompletionCheckBox.isSelected();
    }

    private void updateCascadeEnablement() {
        boolean enabled = enableSmartCompletionCheckBox.isSelected();
        SettingsSessionContext.setComponentTreeEnabled(tabbedPane, enabled);
        // Keep tabs switchable so the user can inspect settings even when disabled, while inner controls remain disabled
        tabbedPane.setEnabled(true);
    }

    public void applyTexts() {
        enableSmartCompletionCheckBox.setText(MybatisXBundle.message("sqlCompletion.checkbox.enableMaster"));
        inheritedDialectTitleLabel.setText(MybatisXBundle.message("sqlCompletion.label.inheritedDialect"));
        editDialectLink.setText(MybatisXBundle.message("settings.common.editGlobalDialect"));
        importJsonButton.setText(MybatisXBundle.message("sqlCompletion.button.importJson"));
        exportJsonButton.setText(MybatisXBundle.message("sqlCompletion.button.exportJson"));

        tabbedPane.setTitleAt(0, MybatisXBundle.message("sqlCompletion.tab.generalAndIf"));
        tabbedPane.setTitleAt(1, MybatisXBundle.message("sqlCompletion.tab.foreach"));
        tabbedPane.setTitleAt(2, MybatisXBundle.message("sqlCompletion.tab.snippets"));

        // Tab 1
        ifGeneralSeparator.setText(MybatisXBundle.message("sqlCompletion.section.general"));
        expandTemplatesInTestCheckBox.setText(MybatisXBundle.message("sqlCompletion.checkbox.expandInTest"));
        autoAddContextClauseCheckBox.setText(MybatisXBundle.message("sqlCompletion.checkbox.autoContextClause"));
        enableIncludeSqlCheckBox.setText(MybatisXBundle.message("sqlCompletion.checkbox.enableIncludeSql"));
        ifRulesSeparator.setText(MybatisXBundle.message("sqlCompletion.section.ifRules"));
        ifRulesHintArea.setText(MybatisXBundle.message("sqlCompletion.ifRules.hint"));
        ifRulesRestoreButton.setText(MybatisXBundle.message("sqlCompletion.ifRules.button.restoreDefaults"));
        ifTestRuleTableModel.fireTableStructureChanged();
        configureIfRuleColumnWidths();

        // Tab 2
        foreachBehaviorSeparator.setText(MybatisXBundle.message("sqlCompletion.section.foreachBehavior"));
        foreachPrioritizeCollectionsCheckBox.setText(MybatisXBundle.message("foreachCompletion.checkbox.prioritizeCollections"));
        foreachExpandTemplatesCheckBox.setText(MybatisXBundle.message("foreachCompletion.checkbox.expandTemplatesInCollection"));
        foreachAutoIndexForMapCheckBox.setText(MybatisXBundle.message("foreachCompletion.checkbox.autoIndexForMap"));
        foreachItemNamingLabel.setText(MybatisXBundle.message("foreachCompletion.label.itemNamingStrategy"));
        foreachItemNamingCombo.repaint();
        foreachTemplatesSeparator.setText(MybatisXBundle.message("sqlCompletion.section.foreachTemplates"));
        foreachTemplatesDescLabel.setText(MybatisXBundle.message("foreachCompletion.templates.description"));
        foreachRestoreDefaultsButton.setText(MybatisXBundle.message("foreachCompletion.button.restoreDefaults"));
        foreachTemplateTableModel.fireTableStructureChanged();
        configureForeachTableColumnWidths();

        // Tab 3
        snippetIntroArea.setText(MybatisXBundle.message("sqlCompletion.snippet.intro"));
        snippetFilterLabel.setText(MybatisXBundle.message("sqlCompletion.snippet.filterLabel"));
        snippetCategoryFilterCombo.repaint();
        snippetDuplicateButton.setText(MybatisXBundle.message("sqlCompletion.snippet.button.duplicate"));
        snippetRestoreDefaultsButton.setText(MybatisXBundle.message("sqlCompletion.snippet.button.restoreDefaults"));
        snippetTableModel.fireTableStructureChanged();
        configureSnippetColumnWidths();

        rootPanel.revalidate();
        rootPanel.repaint();
    }

    public void dispose() {
        // No background threads or editor instances to release
    }

    // --- Tab 1 actions ---

    private void editSelectedIfRule() {
        int row = ifTestRuleTable.getSelectedRow();
        if (row < 0 || row >= ifTestRules.size()) {
            return;
        }
        IfTestRuleEditorDialog dialog = new IfTestRuleEditorDialog(rootPanel, ifTestRules.get(row));
        if (dialog.showAndGet()) {
            ifTestRules.set(row, dialog.toConfig());
            ifTestRuleTableModel.fireTableRowsUpdated(row, row);
        }
    }

    private void restoreDefaultIfRules() {
        expandTemplatesInTestCheckBox.setSelected(true);
        autoAddContextClauseCheckBox.setSelected(true);
        enableIncludeSqlCheckBox.setSelected(true);
        ifTestRules.clear();
        ifTestRules.addAll(IfTestRuleConfig.defaultRules());
        ifTestRuleTableModel.fireTableDataChanged();
    }

    private void configureIfRuleColumnWidths() {
        if (ifTestRuleTable.getColumnModel().getColumnCount() >= 4) {
            ifTestRuleTable.getColumnModel().getColumn(0).setMaxWidth(JBUI.scale(56));
            ifTestRuleTable.getColumnModel().getColumn(1).setPreferredWidth(JBUI.scale(110));
            ifTestRuleTable.getColumnModel().getColumn(2).setPreferredWidth(JBUI.scale(190));
            ifTestRuleTable.getColumnModel().getColumn(3).setPreferredWidth(JBUI.scale(290));
        }
    }

    // --- Tab 2 actions ---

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
        foreachAutoIndexForMapCheckBox.setSelected(true);
        foreachItemNamingCombo.setSelectedItem(ForeachItemNamingStrategy.SMART_SINGULAR);
        foreachTemplates.clear();
        foreachTemplates.addAll(ForeachTemplateConfig.defaultTemplates());
        foreachTemplateTableModel.fireTableDataChanged();
    }

    private void configureForeachTableColumnWidths() {
        if (foreachTemplateTable.getColumnModel().getColumnCount() >= 8) {
            foreachTemplateTable.getColumnModel().getColumn(0).setMaxWidth(JBUI.scale(52));
            foreachTemplateTable.getColumnModel().getColumn(1).setPreferredWidth(JBUI.scale(110));
            foreachTemplateTable.getColumnModel().getColumn(2).setPreferredWidth(JBUI.scale(55));
            foreachTemplateTable.getColumnModel().getColumn(3).setPreferredWidth(JBUI.scale(90));
            foreachTemplateTable.getColumnModel().getColumn(4).setPreferredWidth(JBUI.scale(55));
            foreachTemplateTable.getColumnModel().getColumn(5).setPreferredWidth(JBUI.scale(110));
            foreachTemplateTable.getColumnModel().getColumn(6).setMaxWidth(JBUI.scale(64));
            foreachTemplateTable.getColumnModel().getColumn(7).setMaxWidth(JBUI.scale(72));
        }
    }

    // --- Tab 3 actions ---

    private void rebuildFilteredSnippets() {
        SnippetCategoryFilter filter = snippetCategoryFilterCombo.getSelectedItem() instanceof SnippetCategoryFilter f
            ? f
            : SnippetCategoryFilter.ALL;
        filteredSnippetTemplates.clear();
        for (SqlSnippetTemplateConfig tpl : allSnippetTemplates) {
            if (matchesFilter(tpl, filter)) {
                filteredSnippetTemplates.add(tpl);
            }
        }
        snippetTableModel.fireTableDataChanged();
    }

    private static boolean matchesFilter(@NotNull SqlSnippetTemplateConfig tpl, @NotNull SnippetCategoryFilter filter) {
        return switch (filter) {
            case ALL -> true;
            case MYBATIS_TAG -> tpl.resolveCategory() == SqlSnippetCategory.MYBATIS_TAG;
            case SQL_SYNTAX -> tpl.resolveCategory() == SqlSnippetCategory.SQL_SYNTAX;
            case CUSTOM -> tpl.resolveCategory() == SqlSnippetCategory.CUSTOM;
        };
    }

    private void addSnippet() {
        SqlSnippetTemplateEditorDialog dialog = new SqlSnippetTemplateEditorDialog(rootPanel, null);
        if (dialog.showAndGet()) {
            SqlSnippetTemplateConfig created = dialog.toConfig();
            allSnippetTemplates.add(created);
            rebuildFilteredSnippets();
            int idx = filteredSnippetTemplates.indexOf(created);
            if (idx >= 0) {
                snippetTable.getSelectionModel().setSelectionInterval(idx, idx);
            }
        }
    }

    private void editSelectedSnippet() {
        int row = snippetTable.getSelectedRow();
        if (row < 0 || row >= filteredSnippetTemplates.size()) {
            return;
        }
        SqlSnippetTemplateConfig target = filteredSnippetTemplates.get(row);
        int allIdx = allSnippetTemplates.indexOf(target);
        if (allIdx < 0) {
            return;
        }
        SqlSnippetTemplateEditorDialog dialog = new SqlSnippetTemplateEditorDialog(rootPanel, target);
        if (dialog.showAndGet()) {
            SqlSnippetTemplateConfig updated = dialog.toConfig();
            allSnippetTemplates.set(allIdx, updated);
            rebuildFilteredSnippets();
            int nextRow = filteredSnippetTemplates.indexOf(updated);
            if (nextRow >= 0) {
                snippetTable.getSelectionModel().setSelectionInterval(nextRow, nextRow);
            }
        }
    }

    private void duplicateSelectedSnippet() {
        int row = snippetTable.getSelectedRow();
        if (row < 0 || row >= filteredSnippetTemplates.size()) {
            return;
        }
        SqlSnippetTemplateConfig source = filteredSnippetTemplates.get(row);
        SqlSnippetTemplateConfig copy = source.copy();
        copy.setId(null);
        copy.setName(source.resolveDisplayName() + " (Copy)");
        copy.setCategory(SqlSnippetCategory.CUSTOM.name());
        SqlSnippetTemplateEditorDialog dialog = new SqlSnippetTemplateEditorDialog(rootPanel, copy);
        if (dialog.showAndGet()) {
            SqlSnippetTemplateConfig created = dialog.toConfig();
            allSnippetTemplates.add(created);
            rebuildFilteredSnippets();
            int idx = filteredSnippetTemplates.indexOf(created);
            if (idx >= 0) {
                snippetTable.getSelectionModel().setSelectionInterval(idx, idx);
            }
        }
    }

    private void removeSelectedSnippet() {
        int row = snippetTable.getSelectedRow();
        if (row < 0 || row >= filteredSnippetTemplates.size()) {
            return;
        }
        SqlSnippetTemplateConfig target = filteredSnippetTemplates.get(row);
        allSnippetTemplates.remove(target);
        rebuildFilteredSnippets();
        if (!filteredSnippetTemplates.isEmpty()) {
            int next = Math.min(row, filteredSnippetTemplates.size() - 1);
            snippetTable.getSelectionModel().setSelectionInterval(next, next);
        }
    }

    private void moveSelectedSnippet(int delta) {
        int row = snippetTable.getSelectedRow();
        int targetFilteredIdx = row + delta;
        if (row < 0 || targetFilteredIdx < 0 || targetFilteredIdx >= filteredSnippetTemplates.size()) {
            return;
        }
        SqlSnippetTemplateConfig moving = filteredSnippetTemplates.get(row);
        SqlSnippetTemplateConfig neighbor = filteredSnippetTemplates.get(targetFilteredIdx);
        int idxA = allSnippetTemplates.indexOf(moving);
        int idxB = allSnippetTemplates.indexOf(neighbor);
        if (idxA < 0 || idxB < 0) {
            return;
        }
        allSnippetTemplates.set(idxA, neighbor);
        allSnippetTemplates.set(idxB, moving);
        rebuildFilteredSnippets();
        snippetTable.getSelectionModel().setSelectionInterval(targetFilteredIdx, targetFilteredIdx);
    }

    private void restoreDefaultSnippets() {
        allSnippetTemplates.clear();
        allSnippetTemplates.addAll(SqlSnippetTemplateConfig.defaultTemplates());
        rebuildFilteredSnippets();
    }

    private void configureSnippetColumnWidths() {
        if (snippetTable.getColumnModel().getColumnCount() >= 6) {
            snippetTable.getColumnModel().getColumn(0).setMaxWidth(JBUI.scale(52));
            snippetTable.getColumnModel().getColumn(1).setPreferredWidth(JBUI.scale(92));
            snippetTable.getColumnModel().getColumn(2).setPreferredWidth(JBUI.scale(150));
            snippetTable.getColumnModel().getColumn(3).setPreferredWidth(JBUI.scale(120));
            snippetTable.getColumnModel().getColumn(4).setPreferredWidth(JBUI.scale(120));
            snippetTable.getColumnModel().getColumn(5).setPreferredWidth(JBUI.scale(110));
        }
    }

    // --- JSON Import / Export ---

    private void exportConfigJson() {
        FileSaverDescriptor descriptor = new FileSaverDescriptor(
            MybatisXBundle.message("sqlCompletion.io.exportTitle"),
            MybatisXBundle.message("sqlCompletion.io.exportDesc"),
            "json"
        );
        VirtualFileWrapper wrapper = FileChooserFactory.getInstance()
            .createSaveFileDialog(descriptor, rootPanel)
            .save("mybatisx-completion-templates.json");
        if (wrapper == null) {
            return;
        }
        String json = SqlCompletionSettingsState.exportBundleToJson(
            getSqlCompletionStateCopy(),
            getForeachCompletionStateCopy()
        );
        try {
            Files.writeString(wrapper.getFile().toPath(), json, StandardCharsets.UTF_8);
            Messages.showInfoMessage(
                rootPanel,
                MybatisXBundle.message("sqlCompletion.io.exportSuccess", wrapper.getFile().getAbsolutePath()),
                MybatisXBundle.message("sqlCompletion.io.exportTitle")
            );
        } catch (IOException ex) {
            Messages.showErrorDialog(
                rootPanel,
                MybatisXBundle.message("sqlCompletion.io.exportFailed", ex.getMessage()),
                MybatisXBundle.message("sqlCompletion.io.exportTitle")
            );
        }
    }

    private void importConfigJson() {
        FileChooserDescriptor descriptor = new FileChooserDescriptor(true, false, false, false, false, false)
            .withFileFilter(vf -> "json".equalsIgnoreCase(vf.getExtension()))
            .withTitle(MybatisXBundle.message("sqlCompletion.io.importTitle"))
            .withDescription(MybatisXBundle.message("sqlCompletion.io.importDesc"));
        VirtualFile selected = FileChooser.chooseFile(descriptor, null, null);
        if (selected == null) {
            return;
        }
        try {
            String json = Files.readString(Path.of(selected.getPath()), StandardCharsets.UTF_8);
            SqlCompletionSettingsState.CompletionConfigBundle bundle =
                SqlCompletionSettingsState.importBundleFromJson(json);
            SqlCompletionSettingsState nextComp = bundle.sqlCompletion != null
                ? bundle.sqlCompletion
                : getSqlCompletionStateCopy();
            ForeachCompletionSettingsState nextForeach = bundle.foreachCompletion != null
                ? bundle.foreachCompletion
                : getForeachCompletionStateCopy();
            loadFrom(nextComp, nextForeach);
            Messages.showInfoMessage(
                rootPanel,
                MybatisXBundle.message("sqlCompletion.io.importSuccess"),
                MybatisXBundle.message("sqlCompletion.io.importTitle")
            );
        } catch (IOException | IllegalArgumentException ex) {
            Messages.showErrorDialog(
                rootPanel,
                MybatisXBundle.message("sqlCompletion.io.importFailed", ex.getMessage()),
                MybatisXBundle.message("sqlCompletion.io.importTitle")
            );
        }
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

    // --- Table Models ---

    private final class IfTestRuleTableModel extends AbstractTableModel {
        private final String[] columnKeys = {
            "sqlCompletion.ifRules.column.enabled",
            "sqlCompletion.ifRules.column.category",
            "sqlCompletion.ifRules.column.javaTypes",
            "sqlCompletion.ifRules.column.expression"
        };

        @Override
        public int getRowCount() {
            return ifTestRules.size();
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
            return columnIndex == 0 ? Boolean.class : String.class;
        }

        @Override
        public boolean isCellEditable(int rowIndex, int columnIndex) {
            return columnIndex == 0 || columnIndex == 3;
        }

        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            IfTestRuleConfig rule = ifTestRules.get(rowIndex);
            IfTestTypeCategory cat = rule.resolveCategory();
            return switch (columnIndex) {
                case 0 -> rule.isEnabled();
                case 1 -> MybatisXBundle.message("sqlCompletion.ifRule.category." + cat.name());
                case 2 -> MybatisXBundle.message("sqlCompletion.ifRule.types." + cat.name());
                case 3 -> rule.resolveExpressionTemplate();
                default -> "";
            };
        }

        @Override
        public void setValueAt(Object aValue, int rowIndex, int columnIndex) {
            if (rowIndex < 0 || rowIndex >= ifTestRules.size()) {
                return;
            }
            IfTestRuleConfig rule = ifTestRules.get(rowIndex);
            if (columnIndex == 0 && aValue instanceof Boolean b) {
                rule.setEnabled(b);
                fireTableCellUpdated(rowIndex, columnIndex);
            } else if (columnIndex == 3 && aValue instanceof String s && !s.isBlank()) {
                rule.setExpressionTemplate(s.trim());
                fireTableCellUpdated(rowIndex, columnIndex);
            }
        }
    }

    private final class ForeachTemplateTableModel extends AbstractTableModel {
        private final String[] columnKeys = {
            "foreachCompletion.templates.column.enabled",
            "foreachCompletion.templates.column.name",
            "foreachCompletion.templates.column.open",
            "foreachCompletion.templates.column.separator",
            "foreachCompletion.templates.column.close",
            "foreachCompletion.templates.column.contextTrigger",
            "foreachCompletion.templates.column.insertBody",
            "foreachCompletion.templates.column.wrapWithIf"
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
            return (columnIndex == 0 || columnIndex == 6 || columnIndex == 7) ? Boolean.class : String.class;
        }

        @Override
        public boolean isCellEditable(int rowIndex, int columnIndex) {
            return columnIndex == 0 || columnIndex == 6 || columnIndex == 7;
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
                case 5 -> tpl.resolveEffectiveContextTrigger();
                case 6 -> tpl.isInsertItemBody();
                case 7 -> tpl.isWrapWithIf();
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
            } else if (columnIndex == 6 && aValue instanceof Boolean b) {
                tpl.setInsertItemBody(b);
                fireTableCellUpdated(rowIndex, columnIndex);
            } else if (columnIndex == 7 && aValue instanceof Boolean b) {
                tpl.setWrapWithIf(b);
                fireTableCellUpdated(rowIndex, columnIndex);
            }
        }
    }

    private final class SnippetTemplateTableModel extends AbstractTableModel {
        private final String[] columnKeys = {
            "sqlCompletion.snippet.column.enabled",
            "sqlCompletion.snippet.column.category",
            "sqlCompletion.snippet.column.name",
            "sqlCompletion.snippet.column.triggers",
            "sqlCompletion.snippet.column.dialects",
            "sqlCompletion.snippet.column.context"
        };

        @Override
        public int getRowCount() {
            return filteredSnippetTemplates.size();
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
            return columnIndex == 0 ? Boolean.class : String.class;
        }

        @Override
        public boolean isCellEditable(int rowIndex, int columnIndex) {
            return columnIndex == 0;
        }

        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            SqlSnippetTemplateConfig tpl = filteredSnippetTemplates.get(rowIndex);
            return switch (columnIndex) {
                case 0 -> tpl.isEnabled();
                case 1 -> MybatisXBundle.message("sqlCompletion.snippet.category." + tpl.resolveCategory().name());
                case 2 -> tpl.resolveDisplayName();
                case 3 -> tpl.getTriggers() == null ? "" : tpl.getTriggers();
                case 4 -> tpl.resolveDialectSummary();
                case 5 -> tpl.getContextKeywords() == null ? "" : tpl.getContextKeywords();
                default -> "";
            };
        }

        @Override
        public void setValueAt(Object aValue, int rowIndex, int columnIndex) {
            if (rowIndex < 0 || rowIndex >= filteredSnippetTemplates.size()) {
                return;
            }
            if (columnIndex == 0 && aValue instanceof Boolean b) {
                filteredSnippetTemplates.get(rowIndex).setEnabled(b);
                fireTableCellUpdated(rowIndex, columnIndex);
            }
        }
    }
}
