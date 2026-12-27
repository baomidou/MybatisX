package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.format.config.CustomDialectConfig;
import com.baomidou.plugin.idea.mybatisx.format.dialect.BuiltInDialects;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.druid.DruidRuntimeConfig;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.rules.SqlValidationRuleRegistry;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.rules.SqlValidationRulesFileStore;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.rules.SqlValidationRulesFileStore.BasicIgnoreLists;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.ui.JBColor;
import com.intellij.ui.SimpleListCellRenderer;
import com.intellij.ui.TitledSeparator;
import com.intellij.ui.ToolbarDecorator;
import com.intellij.ui.components.ActionLink;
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
import java.io.IOException;
import java.nio.file.Path;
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

    /**
     * Temporarily hides the Custom SQL Dialects table and SQL Validation Rules UI sections
     * before release until the configuration UX is finalized. All underlying storage, file loading,
     * inheritance, and schema validation remain active.
     */
    private static final boolean SHOW_CUSTOM_DIALECT_AND_RULES_UI = false;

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
    private final JTextArea basicRulesHintArea = createWrapHintArea();
    private final JBLabel rulesScopeLabel = new JBLabel();
    private final ComboBox<String> rulesScopeCombo = new ComboBox<>();
    private final JBLabel ignoreIdentifiersLabel = new JBLabel();
    private final JTextArea ignoreIdentifiersArea = new JTextArea(2, 36);
    private final JBLabel ignorePropertyNamesLabel = new JBLabel();
    private final JTextArea ignorePropertyNamesArea = new JTextArea(2, 36);

    private final ActionLink advancedRulesToggle = new ActionLink("", (ActionListener) e -> toggleAdvancedRules());
    private final JPanel advancedRulesPanel = new JPanel(new BorderLayout(0, JBUI.scale(6)));
    private final JTextArea validationRulesHintArea = createWrapHintArea();
    private final JBLabel rulesFilePathLabel = new JBLabel();
    private final JBLabel rulesStatusLabel = new JBLabel();
    private final JButton openRulesFileButton = new JButton();
    private final JButton reloadRulesButton = new JButton();
    private final JButton viewBuiltInRulesButton = new JButton();
    private final JButton insertSampleRulesButton = new JButton();
    private boolean advancedRulesExpanded;

    private final Map<String, BasicIgnoreLists> basicRulesDraft = new LinkedHashMap<>();
    private String activeRulesScope = "*";
    private @Nullable Path rulesFilePath;
    private @Nullable String legacyRulesJson;
    private @Nullable String currentRawRulesJson;
    private boolean updatingRulesScope;

    private final DruidRuntimeSettingsSection druidRuntimeSection = new DruidRuntimeSettingsSection();

    private final TitledSeparator childrenSeparator = new TitledSeparator();
    private final JBLabel completionSummaryLabel = new JBLabel();
    private final ActionLink openCompletionLink = new ActionLink("", (ActionListener) e ->
        SettingsSessionContext.navigateToConfigurable(getRootPanel(), SqlCompletionConfigurable.ID));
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
        dialectCombo.setRenderer(SimpleListCellRenderer.create((label, value, index) -> {
            if (value == null) {
                label.setText("");
            } else if (isPreviewDialect(value)) {
                label.setText(value + " " + MybatisXBundle.message("settings.sqlLanguage.dialect.previewSuffix"));
            } else {
                label.setText(value);
            }
        }));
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

        basicRulesHintArea.setForeground(UIUtil.getContextHelpForeground());
        rulesScopeCombo.setRenderer(SimpleListCellRenderer.create((label, value, index) -> {
            if (value == null) {
                label.setText("");
            } else if ("*".equals(value)) {
                label.setText(MybatisXBundle.message("settings.sqlLanguage.validationRules.scopeAll"));
            } else if (isPreviewDialect(value)) {
                label.setText(value + " " + MybatisXBundle.message("settings.sqlLanguage.dialect.previewSuffix"));
            } else {
                label.setText(value);
            }
        }));
        rulesScopeCombo.addActionListener(e -> {
            if (!updatingRulesScope) {
                commitCurrentScopeEditorsToDraft();
                Object sel = rulesScopeCombo.getSelectedItem();
                activeRulesScope = sel == null ? "*" : String.valueOf(sel).trim().toLowerCase(Locale.ROOT);
                if (activeRulesScope.isEmpty()) {
                    activeRulesScope = "*";
                }
                loadScopeDraftIntoEditors(activeRulesScope);
            }
        });

        ignoreIdentifiersArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, JBUI.Fonts.label().getSize()));
        ignoreIdentifiersArea.setLineWrap(true);
        ignoreIdentifiersArea.setWrapStyleWord(true);
        JBScrollPane ignoreIdsScroll = new JBScrollPane(ignoreIdentifiersArea);
        ignoreIdsScroll.setPreferredSize(new Dimension(-1, JBUI.scale(48)));

        ignorePropertyNamesArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, JBUI.Fonts.label().getSize()));
        ignorePropertyNamesArea.setLineWrap(true);
        ignorePropertyNamesArea.setWrapStyleWord(true);
        JBScrollPane ignorePropsScroll = new JBScrollPane(ignorePropertyNamesArea);
        ignorePropsScroll.setPreferredSize(new Dimension(-1, JBUI.scale(48)));

        JPanel basicRulesForm = FormBuilder.createFormBuilder()
            .addComponent(basicRulesHintArea)
            .addVerticalGap(4)
            .addLabeledComponent(rulesScopeLabel, rulesScopeCombo)
            .addLabeledComponent(ignoreIdentifiersLabel, ignoreIdsScroll)
            .addLabeledComponent(ignorePropertyNamesLabel, ignorePropsScroll)
            .getPanel();

        validationRulesHintArea.setForeground(UIUtil.getContextHelpForeground());
        rulesFilePathLabel.setFont(JBUI.Fonts.smallFont());
        rulesFilePathLabel.setForeground(UIUtil.getContextHelpForeground());
        rulesStatusLabel.setFont(JBUI.Fonts.smallFont());

        JPanel metaPanel = new JPanel(new GridLayout(0, 1, 0, JBUI.scale(3)));
        metaPanel.setOpaque(false);
        metaPanel.add(validationRulesHintArea);
        metaPanel.add(rulesFilePathLabel);
        metaPanel.add(rulesStatusLabel);

        JPanel rulesButtonsPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0));
        rulesButtonsPanel.setOpaque(false);
        openRulesFileButton.addActionListener(e -> openRulesFileInEditor());
        reloadRulesButton.addActionListener(e -> reloadRulesFromDisk());
        viewBuiltInRulesButton.addActionListener(e -> showBuiltInRulesDialog());
        insertSampleRulesButton.addActionListener(e -> writeMySqlSampleToFile());
        rulesButtonsPanel.add(openRulesFileButton);
        rulesButtonsPanel.add(reloadRulesButton);
        rulesButtonsPanel.add(viewBuiltInRulesButton);
        rulesButtonsPanel.add(insertSampleRulesButton);

        advancedRulesPanel.setOpaque(false);
        advancedRulesPanel.setBorder(JBUI.Borders.empty(6, 14, 2, 0));
        advancedRulesPanel.add(metaPanel, BorderLayout.CENTER);
        advancedRulesPanel.add(rulesButtonsPanel, BorderLayout.SOUTH);
        advancedRulesPanel.setVisible(false);

        JPanel toggleRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        toggleRow.setOpaque(false);
        toggleRow.add(advancedRulesToggle);

        JPanel rulesSection = new JPanel(new BorderLayout(0, JBUI.scale(6)));
        rulesSection.add(basicRulesForm, BorderLayout.NORTH);
        rulesSection.add(toggleRow, BorderLayout.CENTER);
        rulesSection.add(advancedRulesPanel, BorderLayout.SOUTH);

        JPanel childrenCard = new JPanel(new GridLayout(3, 1, 0, JBUI.scale(6)));
        childrenCard.setBorder(JBUI.Borders.compound(
            JBUI.Borders.customLine(JBColor.border()),
            JBUI.Borders.empty(10, 12)
        ));
        childrenCard.setBackground(UIUtil.getPanelBackground());
        completionSummaryLabel.setFont(JBFont.label());
        formatterSummaryLabel.setFont(JBFont.label());
        highlightingSummaryLabel.setFont(JBFont.label());
        childrenCard.add(buildChildRow(completionSummaryLabel, openCompletionLink));
        childrenCard.add(buildChildRow(formatterSummaryLabel, openFormatterLink));
        childrenCard.add(buildChildRow(highlightingSummaryLabel, openHighlightingLink));

        JPanel dialectHintWrapper = new JPanel(new BorderLayout());
        dialectHintWrapper.setOpaque(false);
        dialectHintWrapper.setBorder(JBUI.Borders.empty(4, 4, 0, 0));
        dialectHintWrapper.add(defaultDialectHintArea, BorderLayout.CENTER);

        FormBuilder builder = FormBuilder.createFormBuilder()
            .addComponent(introBanner)
            .addVerticalGap(8)
            .addComponent(dialectSeparator)
            .addLabeledComponent(defaultDialectLabel, dialectCombo)
            .addComponent(dialectHintWrapper)
            .addVerticalGap(10);
        if (SHOW_CUSTOM_DIALECT_AND_RULES_UI) {
            builder
                .addComponent(customDialectsSeparator)
                .addComponentFillVertically(customSection, 4)
                .addVerticalGap(10)
                .addComponent(validationRulesSeparator)
                .addComponent(rulesSection)
                .addVerticalGap(10);
        }
        builder
            .addComponent(druidRuntimeSection.getComponent())
            .addVerticalGap(10)
            .addComponent(childrenSeparator)
            .addComponent(childrenCard);
        if (!SHOW_CUSTOM_DIALECT_AND_RULES_UI) {
            builder.addComponentFillVertically(new JPanel(), 0);
        }
        rootPanel = builder.getPanel();
        rootPanel.setBorder(JBUI.Borders.empty(6, 10));

        dialectCombo.addActionListener(e -> {
            if (!updatingUi) {
                notifyDialectDraftChanged();
            }
        });

        refreshDialectCombo("mysql");
        refreshRulesScopeCombo();
        applyTexts();
    }

    private static boolean isPreviewDialect(@NotNull String dialectName) {
        return "postgresql".equalsIgnoreCase(dialectName) || "oracle".equalsIgnoreCase(dialectName);
    }

    private void toggleAdvancedRules() {
        advancedRulesExpanded = !advancedRulesExpanded;
        advancedRulesPanel.setVisible(advancedRulesExpanded);
        updateAdvancedToggleAppearance();
        rootPanel.revalidate();
        rootPanel.repaint();
    }

    private void updateAdvancedToggleAppearance() {
        advancedRulesToggle.setIcon(advancedRulesExpanded ? AllIcons.General.ArrowDown : AllIcons.General.ArrowRight);
        advancedRulesToggle.setText(MybatisXBundle.message(advancedRulesExpanded
            ? "settings.sqlLanguage.validationRules.advancedToggleExpanded"
            : "settings.sqlLanguage.validationRules.advancedToggleCollapsed"));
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

    public @NotNull Map<String, BasicIgnoreLists> getBasicRulesDraftCopy() {
        commitCurrentScopeEditorsToDraft();
        Map<String, BasicIgnoreLists> copy = new LinkedHashMap<>();
        for (Map.Entry<String, BasicIgnoreLists> entry : basicRulesDraft.entrySet()) {
            BasicIgnoreLists lists = entry.getValue();
            if (lists != null && !lists.isEmpty()) {
                copy.put(entry.getKey(), new BasicIgnoreLists(
                    new ArrayList<>(lists.ignoreIdentifiers()),
                    new ArrayList<>(lists.ignorePropertyNames())
                ));
            }
        }
        return copy;
    }

    public void loadValidationRulesState(@Nullable Path filePath, @Nullable String legacyJson) {
        this.rulesFilePath = filePath;
        this.legacyRulesJson = legacyJson;
        reloadRulesFromDisk();
    }

    public void reloadRulesFromDisk() {
        String raw = "";
        if (rulesFilePath != null) {
            try {
                if (SqlValidationRulesFileStore.migrateLegacyIfNeeded(rulesFilePath, legacyRulesJson)) {
                    SqlValidationRulesFileStore.invalidateCache();
                    SqlValidationRuleRegistry.invalidateUserRules();
                }
                raw = SqlValidationRulesFileStore.readRaw(rulesFilePath);
            } catch (IOException ignored) {
                raw = legacyRulesJson == null ? "" : legacyRulesJson;
            }
        } else if (legacyRulesJson != null) {
            raw = legacyRulesJson;
        }
        currentRawRulesJson = raw;
        basicRulesDraft.clear();
        basicRulesDraft.putAll(SqlValidationRulesFileStore.readAllBasicIgnoreLists(raw));
        refreshRulesScopeCombo();
        loadScopeDraftIntoEditors(activeRulesScope);
        updateRulesFileMetadataUi(raw);
    }

    private void commitCurrentScopeEditorsToDraft() {
        if (updatingRulesScope) {
            return;
        }
        String key = (activeRulesScope == null || activeRulesScope.isBlank())
            ? "*"
            : activeRulesScope.trim().toLowerCase(Locale.ROOT);
        List<String> ids = SqlValidationRulesFileStore.parseTokenInput(ignoreIdentifiersArea.getText());
        List<String> props = SqlValidationRulesFileStore.parseTokenInput(ignorePropertyNamesArea.getText());
        if (ids.isEmpty() && props.isEmpty()) {
            basicRulesDraft.remove(key);
        } else {
            basicRulesDraft.put(key, new BasicIgnoreLists(ids, props));
        }
    }

    private void loadScopeDraftIntoEditors(@NotNull String scopeKey) {
        updatingRulesScope = true;
        try {
            BasicIgnoreLists lists = basicRulesDraft.getOrDefault(scopeKey.toLowerCase(Locale.ROOT), BasicIgnoreLists.EMPTY);
            ignoreIdentifiersArea.setText(String.join(", ", lists.ignoreIdentifiers()));
            ignorePropertyNamesArea.setText(String.join(", ", lists.ignorePropertyNames()));
            ignoreIdentifiersArea.setCaretPosition(0);
            ignorePropertyNamesArea.setCaretPosition(0);
        } finally {
            updatingRulesScope = false;
        }
    }

    private void refreshRulesScopeCombo() {
        updatingRulesScope = true;
        try {
            DefaultComboBoxModel<String> model = new DefaultComboBoxModel<>();
            Set<String> scopes = new LinkedHashSet<>();
            scopes.add("*");
            scopes.addAll(BuiltInDialects.EXPOSED_DIALECTS);
            for (String custom : customDialects.keySet()) {
                scopes.add(custom.toLowerCase(Locale.ROOT));
            }
            scopes.addAll(basicRulesDraft.keySet());
            for (String scope : scopes) {
                model.addElement(scope);
            }
            rulesScopeCombo.setModel(model);
            String target = (activeRulesScope == null || !scopes.contains(activeRulesScope)) ? "*" : activeRulesScope;
            activeRulesScope = target;
            rulesScopeCombo.setSelectedItem(target);
        } finally {
            updatingRulesScope = false;
        }
    }

    private void updateRulesFileMetadataUi(@Nullable String rawJson) {
        String pathDisplay = rulesFilePath != null
            ? rulesFilePath.toString()
            : "$APP_CONFIG$/" + SqlValidationRulesFileStore.FILE_NAME;
        rulesFilePathLabel.setText(MybatisXBundle.message("settings.sqlLanguage.validationRules.filePath", pathDisplay));
        if (rawJson == null || rawJson.isBlank()) {
            rulesStatusLabel.setText(MybatisXBundle.message("settings.sqlLanguage.validationRules.statusEmpty"));
            rulesStatusLabel.setForeground(UIUtil.getContextHelpForeground());
            return;
        }
        String err = SqlValidationRuleRegistry.validateRulesJson(rawJson);
        if (err == null) {
            rulesStatusLabel.setText(MybatisXBundle.message("settings.sqlLanguage.validationRules.statusValid"));
            rulesStatusLabel.setForeground(JBColor.namedColor("Label.successForeground", new JBColor(0x2E7D32, 0x6AAB73)));
        } else {
            rulesStatusLabel.setText(MybatisXBundle.message("settings.sqlLanguage.validationRules.statusInvalid", err));
            rulesStatusLabel.setForeground(JBColor.RED);
        }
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
        basicRulesHintArea.setText(MybatisXBundle.message("settings.sqlLanguage.validationRules.basicHint"));
        rulesScopeLabel.setText(MybatisXBundle.message("settings.sqlLanguage.validationRules.scope"));
        ignoreIdentifiersLabel.setText(MybatisXBundle.message("settings.sqlLanguage.validationRules.ignoreIdentifiers"));
        ignorePropertyNamesLabel.setText(MybatisXBundle.message("settings.sqlLanguage.validationRules.ignorePropertyNames"));
        updateAdvancedToggleAppearance();
        validationRulesHintArea.setText(MybatisXBundle.message("settings.sqlLanguage.validationRules.hint"));
        openRulesFileButton.setText(MybatisXBundle.message("settings.sqlLanguage.validationRules.openFile"));
        reloadRulesButton.setText(MybatisXBundle.message("settings.sqlLanguage.validationRules.reload"));
        viewBuiltInRulesButton.setText(MybatisXBundle.message("settings.sqlLanguage.validationRules.viewBuiltIn"));
        insertSampleRulesButton.setText(MybatisXBundle.message("settings.sqlLanguage.validationRules.insertSample"));
        updateRulesFileMetadataUi(currentRawRulesJson);

        druidRuntimeSection.applyTexts();

        childrenSeparator.setText(MybatisXBundle.message("settings.sqlLanguage.section.subpages"));
        completionSummaryLabel.setText(MybatisXBundle.message("settings.sqlLanguage.subpage.completion"));
        formatterSummaryLabel.setText(MybatisXBundle.message("settings.sqlLanguage.subpage.formatter"));
        highlightingSummaryLabel.setText(MybatisXBundle.message("settings.sqlLanguage.subpage.highlighting"));
        String openText = MybatisXBundle.message("settings.common.openSubpage");
        openCompletionLink.setText(openText);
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

    private void openRulesFileInEditor() {
        if (rulesFilePath == null) {
            Messages.showInfoMessage(
                rootPanel,
                MybatisXBundle.message("settings.sqlLanguage.validationRules.noProject", SqlValidationRulesFileStore.FILE_NAME),
                MybatisXBundle.message("settings.sqlLanguage.section.validationRules")
            );
            return;
        }
        try {
            SqlValidationRulesFileStore.ensureFileExists(rulesFilePath, legacyRulesJson);
        } catch (IOException ex) {
            Messages.showErrorDialog(
                rootPanel,
                MybatisXBundle.message("settings.sqlLanguage.validationRules.openFailed", ex.getMessage()),
                MybatisXBundle.message("settings.sqlLanguage.section.validationRules")
            );
            return;
        }
        Project project = getDruidActiveProject();
        if (project == null || project.isDisposed()) {
            Messages.showInfoMessage(
                rootPanel,
                MybatisXBundle.message("settings.sqlLanguage.validationRules.noProject", rulesFilePath.toString()),
                MybatisXBundle.message("settings.sqlLanguage.section.validationRules")
            );
            return;
        }
        VirtualFile vf = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(rulesFilePath);
        if (vf != null) {
            vf.refresh(false, false);
            FileEditorManager.getInstance(project).openFile(vf, true);
        }
        reloadRulesFromDisk();
    }

    private void writeMySqlSampleToFile() {
        if (rulesFilePath == null) {
            return;
        }
        try {
            String existing = SqlValidationRulesFileStore.readRaw(rulesFilePath);
            if (SqlValidationRulesFileStore.hasMeaningfulRules(existing)) {
                int answer = Messages.showYesNoDialog(
                    rootPanel,
                    MybatisXBundle.message("settings.sqlLanguage.validationRules.overwriteConfirmMessage"),
                    MybatisXBundle.message("settings.sqlLanguage.validationRules.overwriteConfirmTitle"),
                    Messages.getWarningIcon()
                );
                if (answer != Messages.YES) {
                    return;
                }
            }
            SqlValidationRulesFileStore.writeRaw(rulesFilePath, SqlValidationRulesFileStore.SAMPLE_MYSQL_JSON);
            SqlValidationRuleRegistry.invalidateUserRules();
            reloadRulesFromDisk();
        } catch (IOException ex) {
            Messages.showErrorDialog(
                rootPanel,
                MybatisXBundle.message("settings.sqlLanguage.validationRules.openFailed", ex.getMessage()),
                MybatisXBundle.message("settings.sqlLanguage.section.validationRules")
            );
        }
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
            refreshRulesScopeCombo();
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
            refreshRulesScopeCombo();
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
        refreshRulesScopeCombo();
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
            for (String exposed : BuiltInDialects.EXPOSED_DIALECTS) {
                model.addElement(exposed);
            }
            for (String custom : customDialects.keySet()) {
                if (model.getIndexOf(custom) < 0) {
                    model.addElement(custom);
                }
            }
            String target = (selected == null || selected.isBlank()) ? "mysql" : selected.trim();
            if (model.getIndexOf(target) < 0) {
                // Keep legacy saved dialect visible without expanding default dropdown options
                model.addElement(target);
            }
            dialectCombo.setModel(model);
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
