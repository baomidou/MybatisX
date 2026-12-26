package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.format.dialect.DbVersion;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlKeywordVersionRegistry;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlKeywordVersionRegistry.EntryKey;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlKeywordVersionRegistry.KeywordVersionEntry;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlKeywordVersionRegistry.TokenKind;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.setting.SqlKeywordVersionSettingsState.CustomKeywordRuleState;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.SimpleListCellRenderer;
import com.intellij.ui.ToolbarDecorator;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBTextField;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.ListSelectionModel;
import javax.swing.event.DocumentEvent;
import javax.swing.table.AbstractTableModel;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Modal dialog displaying the built-in and user-customized SQL keyword/function/data-type
 * version mapping table for MySQL, PostgreSQL, and Oracle.
 * <p>
 * Users can filter by dialect/keyword, add custom versioned entries, override the minimum
 * version or enabled state of any built-in entry, and revert overrides back to built-in defaults.
 * Contains ZERO {@code com.intellij.database.*} references.
 */
public final class KeywordVersionConfigDialog extends DialogWrapper {

    private static final String FILTER_ALL = "ALL";

    private final Map<EntryKey, KeywordVersionEntry> builtInMap = new LinkedHashMap<>();
    private final Map<EntryKey, CustomKeywordRuleState> customMap = new LinkedHashMap<>();

    private final ComboBox<String> dialectFilterCombo = new ComboBox<>(new String[]{
        FILTER_ALL, "mysql", "postgresql", "oracle"
    });
    private final JBTextField searchField = new JBTextField(18);
    private final RuleTableModel tableModel = new RuleTableModel();
    private final JBTable table = new JBTable(tableModel);
    private final JBLabel summaryLabel = new JBLabel();

    public KeywordVersionConfigDialog(@NotNull Component parent,
                                      @Nullable List<CustomKeywordRuleState> initialCustomRules) {
        super(parent, true);
        for (KeywordVersionEntry entry : SqlKeywordVersionRegistry.getBuiltInEntries()) {
            builtInMap.put(entry.key(), entry);
        }
        if (initialCustomRules != null) {
            for (CustomKeywordRuleState rule : initialCustomRules) {
                if (rule != null && !rule.getDialect().isBlank() && !rule.getToken().isBlank()) {
                    CustomKeywordRuleState copy = rule.copy();
                    customMap.put(copy.toEntry().key(), copy);
                }
            }
        }
        setTitle(MybatisXBundle.message("sqlHighlighting.keywordVersion.dialog.title"));
        setOKButtonText(MybatisXBundle.message("common.button.ok"));
        setCancelButtonText(MybatisXBundle.message("common.button.cancel"));
        init();
        rebuildRows();
    }

    public @NotNull List<CustomKeywordRuleState> getCustomRules() {
        List<CustomKeywordRuleState> out = new ArrayList<>(customMap.size());
        for (CustomKeywordRuleState rule : customMap.values()) {
            out.add(rule.copy());
        }
        return out;
    }

    @Override
    protected @Nullable JComponent createCenterPanel() {
        dialectFilterCombo.setRenderer(SimpleListCellRenderer.create("", code -> {
            if (code == null || FILTER_ALL.equals(code)) {
                return MybatisXBundle.message("sqlHighlighting.keywordVersion.filter.all");
            }
            return formatDialectName(code);
        }));
        dialectFilterCombo.addActionListener(e -> rebuildRows());

        searchField.getEmptyText().setText(MybatisXBundle.message("sqlHighlighting.keywordVersion.filter.searchPlaceholder"));
        searchField.getDocument().addDocumentListener(new DocumentAdapter() {
            @Override
            protected void textChanged(@NotNull DocumentEvent e) {
                rebuildRows();
            }
        });

        JPanel filterBar = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(8), 0));
        filterBar.add(new JBLabel(MybatisXBundle.message("sqlHighlighting.keywordVersion.filter.dialectLabel")));
        filterBar.add(dialectFilterCombo);
        filterBar.add(new JBLabel(MybatisXBundle.message("sqlHighlighting.keywordVersion.filter.searchLabel")));
        filterBar.add(searchField);

        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setFillsViewportHeight(true);
        table.setAutoCreateRowSorter(true);
        table.getColumnModel().getColumn(0).setPreferredWidth(JBUI.scale(95));
        table.getColumnModel().getColumn(1).setPreferredWidth(JBUI.scale(90));
        table.getColumnModel().getColumn(2).setPreferredWidth(JBUI.scale(90));
        table.getColumnModel().getColumn(3).setPreferredWidth(JBUI.scale(220));
        table.getColumnModel().getColumn(4).setPreferredWidth(JBUI.scale(100));
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && table.getSelectedRow() >= 0) {
                    editSelectedRow();
                }
            }
        });

        JPanel tablePanel = ToolbarDecorator.createDecorator(table)
            .setAddAction(btn -> addRule())
            .setEditAction(btn -> editSelectedRow())
            .setEditActionUpdater(e -> table.getSelectedRow() >= 0)
            .setRemoveAction(btn -> removeOrRevertSelectedRow())
            .setRemoveActionUpdater(e -> {
                RowItem item = getSelectedRowItem();
                return item != null && item.hasCustomRule;
            })
            .disableUpDownActions()
            .createPanel();
        tablePanel.setPreferredSize(new Dimension(JBUI.scale(680), JBUI.scale(400)));

        summaryLabel.setFont(JBUI.Fonts.smallFont());
        summaryLabel.setForeground(UIUtil.getContextHelpForeground());
        summaryLabel.setBorder(JBUI.Borders.emptyTop(6));

        JPanel root = new JPanel(new BorderLayout(0, JBUI.scale(8)));
        root.add(filterBar, BorderLayout.NORTH);
        root.add(tablePanel, BorderLayout.CENTER);
        root.add(summaryLabel, BorderLayout.SOUTH);
        return root;
    }

    private @Nullable RowItem getSelectedRowItem() {
        int viewRow = table.getSelectedRow();
        if (viewRow < 0) {
            return null;
        }
        int modelRow = table.convertRowIndexToModel(viewRow);
        if (modelRow < 0 || modelRow >= tableModel.rows.size()) {
            return null;
        }
        return tableModel.rows.get(modelRow);
    }

    private void addRule() {
        String selectedDialect = String.valueOf(dialectFilterCombo.getSelectedItem());
        String defaultDialect = FILTER_ALL.equals(selectedDialect) ? "mysql" : selectedDialect;
        RuleEditorDialog editor = new RuleEditorDialog(
            table,
            new CustomKeywordRuleState(defaultDialect, TokenKind.FUNCTION, "", "8.0", true),
            false
        );
        if (editor.showAndGet()) {
            CustomKeywordRuleState result = editor.toRuleState();
            customMap.put(result.toEntry().key(), result);
            rebuildRows();
        }
    }

    private void editSelectedRow() {
        RowItem item = getSelectedRowItem();
        if (item == null) {
            return;
        }
        CustomKeywordRuleState seed = new CustomKeywordRuleState(
            item.entry.dialect(),
            item.entry.kind(),
            item.entry.token(),
            item.entry.minVersion() == null ? "" : item.entry.minVersion(),
            item.entry.enabled()
        );
        boolean lockIdentity = item.isBuiltIn;
        RuleEditorDialog editor = new RuleEditorDialog(table, seed, lockIdentity);
        if (editor.showAndGet()) {
            CustomKeywordRuleState updated = editor.toRuleState();
            if (!lockIdentity) {
                customMap.remove(item.entry.key());
            }
            KeywordVersionEntry builtIn = builtInMap.get(updated.toEntry().key());
            if (builtIn != null && matchesBuiltIn(updated, builtIn)) {
                customMap.remove(builtIn.key());
            } else {
                customMap.put(updated.toEntry().key(), updated);
            }
            rebuildRows();
        }
    }

    private void removeOrRevertSelectedRow() {
        RowItem item = getSelectedRowItem();
        if (item == null || !item.hasCustomRule) {
            return;
        }
        customMap.remove(item.entry.key());
        rebuildRows();
    }

    private static boolean matchesBuiltIn(@NotNull CustomKeywordRuleState rule,
                                          @NotNull KeywordVersionEntry builtIn) {
        String builtInVer = builtIn.minVersion() == null ? "" : builtIn.minVersion();
        return rule.isEnabled() == builtIn.enabled()
            && rule.getMinVersion().equals(builtInVer);
    }

    private void rebuildRows() {
        String dialectFilter = String.valueOf(dialectFilterCombo.getSelectedItem());
        String query = searchField.getText() == null ? "" : searchField.getText().trim().toLowerCase(Locale.ROOT);

        List<KeywordVersionEntry> customEntries = new ArrayList<>(customMap.size());
        for (CustomKeywordRuleState rule : customMap.values()) {
            customEntries.add(rule.toEntry());
        }
        List<KeywordVersionEntry> merged = SqlKeywordVersionRegistry.getMergedEntries(customEntries);
        List<RowItem> visible = new ArrayList<>(merged.size());
        for (KeywordVersionEntry entry : merged) {
            if (!FILTER_ALL.equals(dialectFilter) && !entry.dialect().equals(dialectFilter)) {
                continue;
            }
            if (!query.isEmpty()) {
                String tokenLower = entry.token().toLowerCase(Locale.ROOT);
                String verLower = entry.minVersion() == null ? "" : entry.minVersion().toLowerCase(Locale.ROOT);
                if (!tokenLower.contains(query) && !verLower.contains(query)) {
                    continue;
                }
            }
            boolean isBuiltIn = builtInMap.containsKey(entry.key());
            boolean hasCustom = customMap.containsKey(entry.key());
            visible.add(new RowItem(entry, isBuiltIn, hasCustom));
        }

        tableModel.setRows(visible);
        summaryLabel.setText(MybatisXBundle.message(
            "sqlHighlighting.keywordVersion.dialog.summary",
            visible.size(),
            builtInMap.size(),
            customMap.size()
        ));
    }

    private static @NotNull String formatDialectName(@NotNull String dialect) {
        return switch (dialect.toLowerCase(Locale.ROOT)) {
            case "mysql" -> "MySQL";
            case "postgresql" -> "PostgreSQL";
            case "oracle" -> "Oracle";
            default -> dialect;
        };
    }

    private static @NotNull String formatTokenKind(@NotNull TokenKind kind) {
        return MybatisXBundle.message("sqlHighlighting.keywordVersion.kind." + kind.name());
    }

    private record RowItem(
        @NotNull KeywordVersionEntry entry,
        boolean isBuiltIn,
        boolean hasCustomRule
    ) {
    }

    private final class RuleTableModel extends AbstractTableModel {
        private final String[] columnKeys = {
            "sqlHighlighting.keywordVersion.column.dialect",
            "sqlHighlighting.keywordVersion.column.minVersion",
            "sqlHighlighting.keywordVersion.column.kind",
            "sqlHighlighting.keywordVersion.column.token",
            "sqlHighlighting.keywordVersion.column.source"
        };
        private List<RowItem> rows = new ArrayList<>();

        void setRows(@NotNull List<RowItem> next) {
            this.rows = next;
            fireTableDataChanged();
        }

        @Override
        public int getRowCount() {
            return rows.size();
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
            RowItem item = rows.get(rowIndex);
            KeywordVersionEntry e = item.entry;
            return switch (columnIndex) {
                case 0 -> formatDialectName(e.dialect());
                case 1 -> e.minVersion() == null
                    ? MybatisXBundle.message("sqlHighlighting.keywordVersion.always")
                    : e.minVersion();
                case 2 -> formatTokenKind(e.kind());
                case 3 -> e.token();
                case 4 -> formatSourceStatus(item);
                default -> "";
            };
        }

        private @NotNull String formatSourceStatus(@NotNull RowItem item) {
            if (!item.entry.enabled()) {
                return MybatisXBundle.message("sqlHighlighting.keywordVersion.source.disabled");
            }
            if (item.hasCustomRule && item.isBuiltIn) {
                return MybatisXBundle.message("sqlHighlighting.keywordVersion.source.override");
            }
            if (item.hasCustomRule) {
                return MybatisXBundle.message("sqlHighlighting.keywordVersion.source.custom");
            }
            return MybatisXBundle.message("sqlHighlighting.keywordVersion.source.builtIn");
        }
    }

    private static final class RuleEditorDialog extends DialogWrapper {
        private final ComboBox<String> dialectCombo = new ComboBox<>(new String[]{"mysql", "postgresql", "oracle"});
        private final ComboBox<TokenKind> kindCombo = new ComboBox<>(TokenKind.values());
        private final JBTextField tokenField = new JBTextField(22);
        private final JBTextField minVersionField = new JBTextField(12);
        private final JBCheckBox enabledCheckBox = new JBCheckBox("", true);

        RuleEditorDialog(@NotNull Component parent,
                         @NotNull CustomKeywordRuleState initial,
                         boolean lockIdentity) {
            super(parent, true);
            setTitle(MybatisXBundle.message(
                lockIdentity
                    ? "sqlHighlighting.keywordVersion.editDialog.editTitle"
                    : "sqlHighlighting.keywordVersion.editDialog.addTitle"
            ));
            setOKButtonText(MybatisXBundle.message("common.button.ok"));
            setCancelButtonText(MybatisXBundle.message("common.button.cancel"));
            dialectCombo.setRenderer(SimpleListCellRenderer.create("", code ->
                code == null ? "" : formatDialectName(code)
            ));
            kindCombo.setRenderer(SimpleListCellRenderer.create("", kind ->
                kind == null ? "" : formatTokenKind(kind)
            ));
            dialectCombo.setSelectedItem(initial.getDialect().isEmpty() ? "mysql" : initial.getDialect());
            kindCombo.setSelectedItem(initial.getTokenKindOption());
            tokenField.setText(initial.getToken());
            minVersionField.setText(initial.getMinVersion());
            minVersionField.getEmptyText().setText(MybatisXBundle.message("sqlHighlighting.keywordVersion.editDialog.minVersionHint"));
            enabledCheckBox.setSelected(initial.isEnabled());
            enabledCheckBox.setText(MybatisXBundle.message("sqlHighlighting.keywordVersion.editDialog.enabled"));

            if (lockIdentity) {
                dialectCombo.setEnabled(false);
                kindCombo.setEnabled(false);
                tokenField.setEditable(false);
            }
            init();
        }

        @Override
        protected @Nullable JComponent createCenterPanel() {
            return FormBuilder.createFormBuilder()
                .addLabeledComponent(MybatisXBundle.message("sqlHighlighting.keywordVersion.column.dialect") + ":", dialectCombo)
                .addLabeledComponent(MybatisXBundle.message("sqlHighlighting.keywordVersion.column.kind") + ":", kindCombo)
                .addLabeledComponent(MybatisXBundle.message("sqlHighlighting.keywordVersion.column.token") + ":", tokenField)
                .addLabeledComponent(MybatisXBundle.message("sqlHighlighting.keywordVersion.column.minVersion") + ":", minVersionField)
                .addComponent(enabledCheckBox)
                .getPanel();
        }

        @Override
        protected @Nullable ValidationInfo doValidate() {
            String token = tokenField.getText() == null ? "" : tokenField.getText().trim();
            if (token.isEmpty()) {
                return new ValidationInfo(
                    MybatisXBundle.message("sqlHighlighting.keywordVersion.editDialog.tokenRequired"),
                    tokenField
                );
            }
            String ver = minVersionField.getText() == null ? "" : minVersionField.getText().trim();
            if (!DbVersion.isValidUserInput(ver)) {
                return new ValidationInfo(
                    MybatisXBundle.message("sqlHighlighting.keywordVersion.editDialog.invalidVersion", ver),
                    minVersionField
                );
            }
            return null;
        }

        @NotNull CustomKeywordRuleState toRuleState() {
            String dialect = dialectCombo.getSelectedItem() == null ? "mysql" : String.valueOf(dialectCombo.getSelectedItem());
            TokenKind kind = kindCombo.getSelectedItem() instanceof TokenKind k ? k : TokenKind.KEYWORD;
            String token = tokenField.getText() == null ? "" : tokenField.getText().trim();
            String minVer = minVersionField.getText() == null ? "" : minVersionField.getText().trim();
            return new CustomKeywordRuleState(dialect, kind, token, minVer, enabledCheckBox.isSelected());
        }
    }
}
