package com.baomidou.plugin.idea.mybatisx.inspection;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.inspection.MapperAnnotationTextBlockInspection.FileEntry;
import com.baomidou.plugin.idea.mybatisx.inspection.MapperAnnotationTextBlockInspection.ScanResult;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.ui.ToolbarDecorator;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableColumnModel;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Preview and confirmation dialog for batch-converting MyBatis annotation SQL statements
 * to Java Text Blocks across selected files, folders, or modules.
 */
public class ConvertAnnotationToTextBlockDialog extends DialogWrapper {

    private final ScanResult scanResult;
    private final EntryTableModel tableModel;

    public ConvertAnnotationToTextBlockDialog(@NotNull Project project, @NotNull ScanResult scanResult) {
        super(project);
        this.scanResult = scanResult;
        this.tableModel = new EntryTableModel(scanResult.entries());
        setTitle(MybatisXBundle.message("mapperAnnotation.textBlock.dialog.title"));
        init();
        updateOkState();
    }

    @Override
    protected @Nullable JComponent createCenterPanel() {
        JPanel root = new JPanel(new BorderLayout(0, JBUI.scale(8)));
        root.setPreferredSize(new Dimension(JBUI.scale(720), JBUI.scale(380)));

        String summary = scanResult.skippedJdkFiles() > 0
            ? MybatisXBundle.message(
                "mapperAnnotation.textBlock.dialog.summaryWithSkip",
                scanResult.entries().size(),
                scanResult.totalAnnotations(),
                scanResult.skippedJdkFiles()
            )
            : MybatisXBundle.message(
                "mapperAnnotation.textBlock.dialog.summary",
                scanResult.entries().size(),
                scanResult.totalAnnotations()
            );
        JBLabel summaryLabel = new JBLabel(summary);
        root.add(summaryLabel, BorderLayout.NORTH);

        JBTable table = new JBTable(tableModel);
        table.setRowHeight(JBUI.scale(24));
        table.setFillsViewportHeight(true);
        table.getTableHeader().setReorderingAllowed(false);

        TableColumnModel columns = table.getColumnModel();
        columns.getColumn(0).setPreferredWidth(JBUI.scale(52));
        columns.getColumn(0).setMaxWidth(JBUI.scale(64));
        columns.getColumn(1).setPreferredWidth(JBUI.scale(460));
        columns.getColumn(2).setPreferredWidth(JBUI.scale(96));
        columns.getColumn(2).setMaxWidth(JBUI.scale(120));
        columns.getColumn(3).setPreferredWidth(JBUI.scale(88));
        columns.getColumn(3).setMaxWidth(JBUI.scale(120));

        tableModel.addTableModelListener(e -> updateOkState());

        JPanel tablePanel = ToolbarDecorator.createDecorator(table)
            .disableAddAction()
            .disableRemoveAction()
            .disableUpDownActions()
            .createPanel();
        root.add(tablePanel, BorderLayout.CENTER);

        JPanel footer = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0));
        JButton selectAll = new JButton(MybatisXBundle.message("mapperAnnotation.textBlock.dialog.selectAll"));
        selectAll.addActionListener(e -> tableModel.setAllSelected(true));
        JButton deselectAll = new JButton(MybatisXBundle.message("mapperAnnotation.textBlock.dialog.deselectAll"));
        deselectAll.addActionListener(e -> tableModel.setAllSelected(false));
        footer.add(selectAll);
        footer.add(deselectAll);
        root.add(footer, BorderLayout.SOUTH);

        return root;
    }

    private void updateOkState() {
        int files = 0;
        int annotations = 0;
        for (int i = 0; i < tableModel.entries.size(); i++) {
            if (tableModel.selected[i]) {
                files++;
                annotations += tableModel.entries.get(i).annotationCount();
            }
        }
        setOKButtonText(MybatisXBundle.message("mapperAnnotation.textBlock.dialog.ok", files, annotations));
        setOKActionEnabled(files > 0);
    }

    public @NotNull List<VirtualFile> getSelectedFiles() {
        List<VirtualFile> files = new ArrayList<>();
        for (int i = 0; i < tableModel.entries.size(); i++) {
            if (tableModel.selected[i]) {
                files.add(tableModel.entries.get(i).file());
            }
        }
        return files;
    }

    private static final class EntryTableModel extends AbstractTableModel {

        private final List<FileEntry> entries;
        private final boolean[] selected;

        EntryTableModel(@NotNull List<FileEntry> entries) {
            this.entries = entries;
            this.selected = new boolean[entries.size()];
            Arrays.fill(this.selected, true);
        }

        void setAllSelected(boolean value) {
            Arrays.fill(selected, value);
            fireTableDataChanged();
        }

        @Override
        public int getRowCount() {
            return entries.size();
        }

        @Override
        public int getColumnCount() {
            return 4;
        }

        @Override
        public String getColumnName(int column) {
            return switch (column) {
                case 0 -> MybatisXBundle.message("mapperAnnotation.textBlock.dialog.col.select");
                case 1 -> MybatisXBundle.message("mapperAnnotation.textBlock.dialog.col.file");
                case 2 -> MybatisXBundle.message("mapperAnnotation.textBlock.dialog.col.jdk");
                case 3 -> MybatisXBundle.message("mapperAnnotation.textBlock.dialog.col.count");
                default -> "";
            };
        }

        @Override
        public Class<?> getColumnClass(int columnIndex) {
            return switch (columnIndex) {
                case 0 -> Boolean.class;
                case 3 -> Integer.class;
                default -> String.class;
            };
        }

        @Override
        public boolean isCellEditable(int rowIndex, int columnIndex) {
            return columnIndex == 0;
        }

        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            FileEntry entry = entries.get(rowIndex);
            return switch (columnIndex) {
                case 0 -> selected[rowIndex];
                case 1 -> entry.relativePath();
                case 2 -> "JDK " + entry.languageLevel().feature();
                case 3 -> entry.annotationCount();
                default -> "";
            };
        }

        @Override
        public void setValueAt(Object aValue, int rowIndex, int columnIndex) {
            if (columnIndex == 0 && aValue instanceof Boolean b) {
                selected[rowIndex] = b;
                fireTableCellUpdated(rowIndex, columnIndex);
            }
        }
    }
}
