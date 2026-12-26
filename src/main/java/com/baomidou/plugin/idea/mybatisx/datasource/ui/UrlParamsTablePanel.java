package com.baomidou.plugin.idea.mybatisx.datasource.ui;

import com.baomidou.plugin.idea.mybatisx.datasource.model.SecretMasker;
import com.baomidou.plugin.idea.mybatisx.datasource.model.UrlParamEntry;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.intellij.ui.ToolbarDecorator;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JPanel;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableCellEditor;
import java.awt.BorderLayout;
import java.awt.Component;
import java.util.ArrayList;
import java.util.List;

/**
 * Reusable editable table panel for JDBC URL parameters (Enabled / Key / Value) with
 * automatic value masking for sensitive parameter keys.
 */
public final class UrlParamsTablePanel extends JPanel {

    private final List<UrlParamEntry> entries = new ArrayList<>();
    private final ParamsTableModel tableModel;
    private final JBTable table;
    private @Nullable Runnable onChanged;

    public UrlParamsTablePanel() {
        super(new BorderLayout());
        this.tableModel = new ParamsTableModel();
        this.table = new JBTable(tableModel);
        table.setRowHeight(JBUI.scale(24));
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setStriped(true);
        table.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        table.getTableHeader().setReorderingAllowed(false);

        table.getColumnModel().getColumn(0).setPreferredWidth(JBUI.scale(54));
        table.getColumnModel().getColumn(0).setMaxWidth(JBUI.scale(66));
        table.getColumnModel().getColumn(1).setPreferredWidth(JBUI.scale(180));
        table.getColumnModel().getColumn(2).setPreferredWidth(JBUI.scale(220));
        table.getColumnModel().getColumn(2).setCellRenderer(new MaskedValueRenderer());

        JPanel decorated = ToolbarDecorator.createDecorator(table)
            .setAddAction(btn -> addRow())
            .setRemoveAction(btn -> removeSelectedRow())
            .disableUpDownActions()
            .createPanel();
        add(decorated, BorderLayout.CENTER);
        applyTexts();
    }

    public void setOnChanged(@Nullable Runnable onChanged) {
        this.onChanged = onChanged;
    }

    public void applyTexts() {
        table.getEmptyText().setText(MybatisXBundle.message("dataSource.urlParams.empty"));
        table.getColumnModel().getColumn(0).setHeaderValue(MybatisXBundle.message("dataSource.urlParams.col.enabled"));
        table.getColumnModel().getColumn(1).setHeaderValue(MybatisXBundle.message("dataSource.urlParams.col.key"));
        table.getColumnModel().getColumn(2).setHeaderValue(MybatisXBundle.message("dataSource.urlParams.col.value"));
        table.getTableHeader().repaint();
    }

    public void setEntries(@Nullable List<UrlParamEntry> source) {
        stopEditing();
        entries.clear();
        if (source != null) {
            for (UrlParamEntry e : source) {
                if (e != null) {
                    entries.add(e.copy());
                }
            }
        }
        tableModel.fireTableDataChanged();
    }

    public @NotNull List<UrlParamEntry> getEntriesCopy() {
        stopEditing();
        List<UrlParamEntry> out = new ArrayList<>(entries.size());
        for (UrlParamEntry e : entries) {
            if (e != null && !e.getKey().isBlank()) {
                out.add(e.copy());
            }
        }
        return out;
    }

    public void stopEditing() {
        if (table.isEditing()) {
            TableCellEditor editor = table.getCellEditor();
            if (editor != null) {
                editor.stopCellEditing();
            }
        }
    }

    private void addRow() {
        stopEditing();
        int idx = entries.size();
        entries.add(new UrlParamEntry("", "", true));
        tableModel.fireTableRowsInserted(idx, idx);
        table.setRowSelectionInterval(idx, idx);
        table.editCellAt(idx, 1);
        fireChanged();
    }

    private void removeSelectedRow() {
        stopEditing();
        int row = table.getSelectedRow();
        if (row >= 0 && row < entries.size()) {
            entries.remove(row);
            tableModel.fireTableRowsDeleted(row, row);
            if (!entries.isEmpty()) {
                int next = Math.min(row, entries.size() - 1);
                table.setRowSelectionInterval(next, next);
            }
            fireChanged();
        }
    }

    private void fireChanged() {
        if (onChanged != null) {
            onChanged.run();
        }
    }

    private final class ParamsTableModel extends AbstractTableModel {
        @Override
        public int getRowCount() {
            return entries.size();
        }

        @Override
        public int getColumnCount() {
            return 3;
        }

        @Override
        public String getColumnName(int column) {
            return switch (column) {
                case 0 -> MybatisXBundle.message("dataSource.urlParams.col.enabled");
                case 1 -> MybatisXBundle.message("dataSource.urlParams.col.key");
                case 2 -> MybatisXBundle.message("dataSource.urlParams.col.value");
                default -> "";
            };
        }

        @Override
        public Class<?> getColumnClass(int columnIndex) {
            return columnIndex == 0 ? Boolean.class : String.class;
        }

        @Override
        public boolean isCellEditable(int rowIndex, int columnIndex) {
            return true;
        }

        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            UrlParamEntry entry = entries.get(rowIndex);
            return switch (columnIndex) {
                case 0 -> entry.isEnabled();
                case 1 -> entry.getKey();
                case 2 -> entry.getValue();
                default -> "";
            };
        }

        @Override
        public void setValueAt(Object aValue, int rowIndex, int columnIndex) {
            if (rowIndex < 0 || rowIndex >= entries.size()) {
                return;
            }
            UrlParamEntry entry = entries.get(rowIndex);
            switch (columnIndex) {
                case 0 -> entry.setEnabled(Boolean.TRUE.equals(aValue));
                case 1 -> entry.setKey(aValue == null ? "" : String.valueOf(aValue));
                case 2 -> entry.setValue(aValue == null ? "" : String.valueOf(aValue));
                default -> {
                    return;
                }
            }
            fireTableRowsUpdated(rowIndex, rowIndex);
            fireChanged();
        }
    }

    private final class MaskedValueRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                       boolean hasFocus, int row, int column) {
            super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            String text = value == null ? "" : String.valueOf(value);
            if (row >= 0 && row < entries.size()) {
                UrlParamEntry entry = entries.get(row);
                if (SecretMasker.isSensitiveParamKey(entry.getKey()) && !text.isEmpty()) {
                    setText(SecretMasker.MASK);
                }
            }
            return this;
        }
    }
}
