package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.format.config.CustomDialectConfig;
import com.baomidou.plugin.idea.mybatisx.format.dialect.BuiltInDialects;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.ui.JBColor;
import com.intellij.ui.TitledSeparator;
import com.intellij.ui.ToolbarDecorator;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.DefaultComboBoxModel;
import javax.swing.JPanel;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.table.AbstractTableModel;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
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

    private final JBLabel introBannerLabel = new JBLabel("", AllIcons.General.Information, SwingConstants.LEFT);

    private final TitledSeparator dialectSeparator = new TitledSeparator();
    private final JBLabel defaultDialectLabel = new JBLabel();
    private final ComboBox<String> dialectCombo = new ComboBox<>();
    private final JBLabel defaultDialectHint = new JBLabel();

    private final TitledSeparator customDialectsSeparator = new TitledSeparator();
    private final JBLabel customDialectsDescLabel = new JBLabel();
    private final Map<String, CustomDialectConfig> customDialects = new LinkedHashMap<>();
    private final CustomDialectTableModel customDialectTableModel = new CustomDialectTableModel();
    private final JBTable customDialectTable = new JBTable(customDialectTableModel);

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
        defaultDialectHint.setFont(JBUI.Fonts.smallFont());
        defaultDialectHint.setForeground(UIUtil.getContextHelpForeground());
        customDialectsDescLabel.setFont(JBUI.Fonts.smallFont());
        customDialectsDescLabel.setForeground(UIUtil.getContextHelpForeground());

        JPanel introBanner = new JPanel(new BorderLayout(JBUI.scale(6), 0));
        introBanner.setBackground(SettingsSessionContext.INFO_BANNER_BG);
        introBanner.setBorder(JBUI.Borders.compound(
            JBUI.Borders.customLine(JBColor.border()),
            JBUI.Borders.empty(6, 10)
        ));
        introBannerLabel.setFont(JBUI.Fonts.smallFont());
        introBanner.add(introBannerLabel, BorderLayout.CENTER);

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
        dialectHintWrapper.setBorder(JBUI.Borders.emptyLeft(4));
        dialectHintWrapper.add(defaultDialectHint, BorderLayout.CENTER);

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
        applyTexts();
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

    public void applyTexts() {
        introBannerLabel.setText("<html>" + MybatisXBundle.message("settings.sqlLanguage.intro") + "</html>");
        dialectSeparator.setText(MybatisXBundle.message("settings.sqlLanguage.section.defaultDialect"));
        defaultDialectLabel.setText(MybatisXBundle.message("sqlFormatter.label.dialect"));
        defaultDialectHint.setText("<html>" + MybatisXBundle.message("settings.sqlLanguage.defaultDialect.hint") + "</html>");
        customDialectsSeparator.setText(MybatisXBundle.message("settings.sqlLanguage.section.customDialects"));
        customDialectsDescLabel.setText(MybatisXBundle.message("sqlFormatter.customDialects.description"));
        customDialectTableModel.fireTableStructureChanged();

        childrenSeparator.setText(MybatisXBundle.message("settings.sqlLanguage.section.subpages"));
        formatterSummaryLabel.setText(MybatisXBundle.message("settings.sqlLanguage.subpage.formatter"));
        highlightingSummaryLabel.setText(MybatisXBundle.message("settings.sqlLanguage.subpage.highlighting"));
        String openText = MybatisXBundle.message("settings.common.openSubpage");
        openFormatterLink.setText(openText);
        openHighlightingLink.setText(openText);

        rootPanel.revalidate();
        rootPanel.repaint();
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
