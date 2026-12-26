package com.baomidou.plugin.idea.mybatisx.sqlconvert.ui;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.SqlExecutionOutcome;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.DataExtractorRegistry;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.ResultColumnMeta;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.ResultSelectionData;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.TableKeyInfo;
import com.intellij.icons.AllIcons;
import com.intellij.ui.JBColor;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.RowSorter;
import javax.swing.SortOrder;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.JTableHeader;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableColumn;
import javax.swing.table.TableColumnModel;
import javax.swing.table.TableRowSorter;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;

/**
 * DataGrip-style query result table panel supporting:
 * <ul>
 *   <li>Cell drag-selection, Shift/Ctrl multi-selection, and Ctrl+A select all</li>
 *   <li>Left row-number gutter (click/drag to select entire rows)</li>
 *   <li>Split column header hit areas (click label to select entire column, click right sort arrow to cycle ASC/DESC/NONE)</li>
 *   <li>Ctrl+C copying strictly selected cells in current view sort order (no implicit full-table copy)</li>
 *   <li>Context menu with Copy, Select All, Switch Extractor, and Sort options</li>
 * </ul>
 */
public class ResultTablePanel extends JBScrollPane {

    private static final int SORT_ZONE_WIDTH = JBUI.scale(20);
    private static final Color HEADER_SELECTED_BG = new JBColor(new Color(0xDCEBFF), new Color(0x2E436E));
    private static final Color ROW_NUM_BG = new JBColor(new Color(0xF5F6F8), new Color(0x2B2D30));
    private static final Color ROW_NUM_SELECTED_BG = new JBColor(new Color(0xDCEBFF), new Color(0x2E436E));
    private static final Color SORT_HINT_COLOR = new JBColor(new Color(0x8C959F), new Color(0x6F737A));
    private static final Color SORT_ACTIVE_COLOR = new JBColor(new Color(0x0969DA), new Color(0x548AF7));

    private final ResultSetTableModel tableModel = new ResultSetTableModel();
    private final JBTable dataTable = new JBTable(tableModel);
    private final ControlledRowSorter rowSorter = new ControlledRowSorter(tableModel);
    private final RowNumberTableModel rowNumberModel = new RowNumberTableModel();
    private final JBTable rowHeaderTable = new JBTable(rowNumberModel);
    private final Runnable onCopyRequested;
    private final List<Runnable> selectionChangeListeners = new ArrayList<>();
    private @Nullable ExtractorSelectorButton extractorSelector;
    private @Nullable Runnable onExportSelectedRequested;
    private @Nullable Runnable onExportAllRequested;

    private int anchorHeaderCol = -1;
    private int anchorRowHeader = -1;
    private int hoveredHeaderCol = -1;

    public ResultTablePanel(@NotNull Runnable onCopyRequested) {
        this.onCopyRequested = onCopyRequested;
        configureDataTable();
        configureRowNumberGutter();
        configureHeaderInteractions();
        configureShortcutsAndPopup();
        setViewportView(dataTable);
        setRowHeaderView(rowHeaderTable);
        setCorner(JScrollPane.UPPER_LEFT_CORNER, createSelectAllCorner());
    }

    public void setExtractorSelector(@Nullable ExtractorSelectorButton selector) {
        this.extractorSelector = selector;
    }

    public void setExportCallbacks(@Nullable Runnable onExportSelectedRequested,
                                   @Nullable Runnable onExportAllRequested) {
        this.onExportSelectedRequested = onExportSelectedRequested;
        this.onExportAllRequested = onExportAllRequested;
    }

    public void addSelectionChangeListener(@NotNull Runnable listener) {
        selectionChangeListeners.add(listener);
    }

    private void notifySelectionChanged() {
        for (Runnable listener : selectionChangeListeners) {
            listener.run();
        }
    }

    public boolean hasSelectedCells() {
        return dataTable.getSelectedRowCount() > 0 && dataTable.getSelectedColumnCount() > 0;
    }

    public boolean hasResultColumns() {
        return dataTable.getColumnCount() > 0;
    }

    public @NotNull JBTable getTable() {
        return dataTable;
    }

    public void setOutcome(@NotNull SqlExecutionOutcome outcome) {
        rowSorter.setSortKeys(null);
        tableModel.setOutcome(outcome);
        configureColumns(outcome);
        updateRowHeaderWidth();
        dataTable.clearSelection();
        rowHeaderTable.revalidate();
        rowHeaderTable.repaint();
        dataTable.getTableHeader().repaint();
        notifySelectionChanged();
    }

    public boolean hasComputedOrGeneratedMetadata() {
        return tableModel.hasComputedOrGeneratedMetadata();
    }

    public @NotNull List<TableKeyInfo> getTableKeys() {
        return tableModel.getTableKeys();
    }

    public @NotNull List<String> getColumnNames() {
        return tableModel.getColumnNames();
    }

    public @NotNull List<ResultColumnMeta> getAllColumnMetas() {
        int count = tableModel.getColumnCount();
        List<ResultColumnMeta> metas = new ArrayList<>(count);
        for (int c = 0; c < count; c++) {
            metas.add(tableModel.getColumnMeta(c));
        }
        return metas;
    }

    /**
     * Builds a {@link ResultSelectionData} snapshot strictly from currently selected cells
     * ordered by current view sort order, or {@code null} if nothing is selected.
     */
    public @Nullable ResultSelectionData buildSelectionData() {
        return buildSelectionData(true);
    }

    /**
     * Builds a {@link ResultSelectionData} snapshot strictly from currently selected cells
     * ordered by current view sort order, or {@code null} if nothing is selected.
     *
     * @param applyExtractorSkipFlags {@code true} for copy extractors that respect skip-computed/generated settings;
     *                                {@code false} for raw exports such as Excel where all selected columns are kept
     */
    public @Nullable ResultSelectionData buildSelectionData(boolean applyExtractorSkipFlags) {
        int[] selectedViewRows = dataTable.getSelectedRows();
        int[] selectedViewCols = dataTable.getSelectedColumns();
        if (selectedViewRows.length == 0 || selectedViewCols.length == 0) {
            return null;
        }
        int selRowCount = selectedViewRows.length;
        int selColCount = selectedViewCols.length;
        boolean[][] mask = new boolean[selRowCount][selColCount];
        boolean allSelected = true;
        boolean anySelected = false;

        List<ResultColumnMeta> cols = new ArrayList<>(selColCount);
        int[] modelCols = new int[selColCount];
        for (int c = 0; c < selColCount; c++) {
            int modelCol = dataTable.convertColumnIndexToModel(selectedViewCols[c]);
            modelCols[c] = modelCol;
            cols.add(tableModel.getColumnMeta(modelCol));
        }

        List<List<Object>> rows = new ArrayList<>(selRowCount);
        for (int r = 0; r < selRowCount; r++) {
            int viewRow = selectedViewRows[r];
            int modelRow = dataTable.convertRowIndexToModel(viewRow);
            List<Object> rowValues = new ArrayList<>(selColCount);
            for (int c = 0; c < selColCount; c++) {
                int viewCol = selectedViewCols[c];
                boolean selected = dataTable.isCellSelected(viewRow, viewCol);
                mask[r][c] = selected;
                if (selected) {
                    anySelected = true;
                } else {
                    allSelected = false;
                }
                rowValues.add(tableModel.getRawValueAt(modelRow, modelCols[c]));
            }
            rows.add(rowValues);
        }

        if (!anySelected) {
            return null;
        }
        boolean skipComputed = applyExtractorSkipFlags && DataExtractorRegistry.isSkipComputedColumns();
        boolean skipGenerated = applyExtractorSkipFlags && DataExtractorRegistry.isSkipGeneratedColumns();
        return new ResultSelectionData(
            cols,
            rows,
            allSelected ? null : mask,
            tableModel.getInferredTableName(),
            tableModel.getInferredSchemaName(),
            tableModel.getDialectId(),
            false,
            skipComputed,
            skipGenerated,
            tableModel.getTableKeys()
        );
    }

    /**
     * Builds a {@link ResultSelectionData} snapshot of all currently displayed rows and columns
     * in current view sort order (never skipping computed or generated columns), or {@code null}
     * if the table has no columns.
     */
    public @Nullable ResultSelectionData buildAllRowsData() {
        int colCount = dataTable.getColumnCount();
        if (colCount <= 0) {
            return null;
        }
        int rowCount = dataTable.getRowCount();
        List<ResultColumnMeta> cols = new ArrayList<>(colCount);
        int[] modelCols = new int[colCount];
        for (int c = 0; c < colCount; c++) {
            int modelCol = dataTable.convertColumnIndexToModel(c);
            modelCols[c] = modelCol;
            cols.add(tableModel.getColumnMeta(modelCol));
        }

        List<List<Object>> rows = new ArrayList<>(rowCount);
        for (int r = 0; r < rowCount; r++) {
            int modelRow = dataTable.convertRowIndexToModel(r);
            List<Object> rowValues = new ArrayList<>(colCount);
            for (int c = 0; c < colCount; c++) {
                rowValues.add(tableModel.getRawValueAt(modelRow, modelCols[c]));
            }
            rows.add(rowValues);
        }

        return new ResultSelectionData(
            cols,
            rows,
            null,
            tableModel.getInferredTableName(),
            tableModel.getInferredSchemaName(),
            tableModel.getDialectId(),
            false,
            false,
            false
        );
    }

    public void selectAllCells() {
        int rows = dataTable.getRowCount();
        int cols = dataTable.getColumnCount();
        if (rows <= 0 || cols <= 0) {
            return;
        }
        dataTable.setRowSelectionInterval(0, rows - 1);
        dataTable.setColumnSelectionInterval(0, cols - 1);
        dataTable.requestFocusInWindow();
    }

    private void configureDataTable() {
        dataTable.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        dataTable.setAutoCreateRowSorter(false);
        dataTable.setRowSorter(rowSorter);
        dataTable.setRowHeight(JBUI.scale(24));
        dataTable.setCellSelectionEnabled(true);
        dataTable.setRowSelectionAllowed(true);
        dataTable.setColumnSelectionAllowed(true);
        dataTable.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        dataTable.getColumnModel().getSelectionModel().setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        dataTable.setDefaultRenderer(Object.class, new ResultCellRenderer());

        dataTable.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                rowHeaderTable.repaint();
                dataTable.getTableHeader().repaint();
                notifySelectionChanged();
            }
        });
        dataTable.getColumnModel().getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                rowHeaderTable.repaint();
                dataTable.getTableHeader().repaint();
                notifySelectionChanged();
            }
        });
        rowSorter.addRowSorterListener(e -> {
            rowHeaderTable.revalidate();
            rowHeaderTable.repaint();
            dataTable.getTableHeader().repaint();
        });
    }

    private void configureRowNumberGutter() {
        rowHeaderTable.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        rowHeaderTable.setTableHeader(null);
        rowHeaderTable.setRowHeight(dataTable.getRowHeight());
        rowHeaderTable.setFocusable(false);
        rowHeaderTable.setCellSelectionEnabled(false);
        rowHeaderTable.setRowSelectionAllowed(false);
        rowHeaderTable.setShowHorizontalLines(true);
        rowHeaderTable.setShowVerticalLines(false);
        rowHeaderTable.setBackground(ROW_NUM_BG);
        rowHeaderTable.setBorder(BorderFactory.createMatteBorder(0, 0, 0, 1, JBColor.border()));
        rowHeaderTable.setDefaultRenderer(Object.class, new RowNumberRenderer());

        MouseAdapter gutterMouse = new MouseAdapter() {
            private boolean dragging;

            @Override
            public void mousePressed(MouseEvent e) {
                if (SwingUtilities.isRightMouseButton(e)) {
                    int row = rowHeaderTable.rowAtPoint(e.getPoint());
                    if (row >= 0 && dataTable.getColumnCount() > 0 && !isEntireRowSelected(row)) {
                        selectEntireRow(row, false, false);
                    }
                    showContextMenu(rowHeaderTable, e.getX(), e.getY(), -1);
                    return;
                }
                if (!SwingUtilities.isLeftMouseButton(e)) {
                    return;
                }
                int row = rowHeaderTable.rowAtPoint(e.getPoint());
                if (row < 0) {
                    return;
                }
                dragging = true;
                int menuMask = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
                boolean isCtrl = (e.getModifiersEx() & menuMask) != 0;
                boolean isShift = e.isShiftDown();
                selectEntireRow(row, isShift, isCtrl);
                dataTable.requestFocusInWindow();
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                if (!dragging || dataTable.getColumnCount() <= 0) {
                    return;
                }
                int row = rowHeaderTable.rowAtPoint(e.getPoint());
                if (row < 0 || anchorRowHeader < 0) {
                    return;
                }
                int start = Math.min(anchorRowHeader, row);
                int end = Math.max(anchorRowHeader, row);
                dataTable.setRowSelectionInterval(start, end);
                dataTable.setColumnSelectionInterval(0, dataTable.getColumnCount() - 1);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                dragging = false;
            }
        };
        rowHeaderTable.addMouseListener(gutterMouse);
        rowHeaderTable.addMouseMotionListener(gutterMouse);
        updateRowHeaderWidth();
    }

    private void selectEntireRow(int viewRow, boolean isShift, boolean isCtrl) {
        int colCount = dataTable.getColumnCount();
        if (colCount <= 0 || viewRow < 0 || viewRow >= dataTable.getRowCount()) {
            return;
        }
        if (isShift && anchorRowHeader >= 0) {
            int start = Math.min(anchorRowHeader, viewRow);
            int end = Math.max(anchorRowHeader, viewRow);
            dataTable.setRowSelectionInterval(start, end);
            dataTable.setColumnSelectionInterval(0, colCount - 1);
        } else if (isCtrl) {
            if (isEntireRowSelected(viewRow)) {
                dataTable.removeRowSelectionInterval(viewRow, viewRow);
            } else {
                dataTable.addRowSelectionInterval(viewRow, viewRow);
                dataTable.setColumnSelectionInterval(0, colCount - 1);
            }
            anchorRowHeader = viewRow;
        } else {
            dataTable.setRowSelectionInterval(viewRow, viewRow);
            dataTable.setColumnSelectionInterval(0, colCount - 1);
            anchorRowHeader = viewRow;
        }
        rowHeaderTable.repaint();
        dataTable.getTableHeader().repaint();
    }

    private boolean isEntireRowSelected(int viewRow) {
        int colCount = dataTable.getColumnCount();
        if (colCount <= 0) {
            return false;
        }
        return dataTable.getSelectedColumnCount() == colCount && dataTable.isRowSelected(viewRow);
    }

    private boolean isEntireColumnSelected(int viewCol) {
        int rowCount = dataTable.getRowCount();
        if (rowCount <= 0) {
            return false;
        }
        return dataTable.getSelectedRowCount() == rowCount && dataTable.isColumnSelected(viewCol);
    }

    private void configureHeaderInteractions() {
        JTableHeader header = dataTable.getTableHeader();
        header.setReorderingAllowed(false);
        header.setDefaultRenderer(new SplitHeaderRenderer(header.getDefaultRenderer()));

        MouseAdapter headerMouse = new MouseAdapter() {
            private boolean draggingCols;

            @Override
            public void mousePressed(MouseEvent e) {
                int viewCol = header.columnAtPoint(e.getPoint());
                if (viewCol < 0) {
                    return;
                }
                if (SwingUtilities.isRightMouseButton(e)) {
                    if (!isEntireColumnSelected(viewCol)) {
                        selectEntireColumn(viewCol, false, false);
                    }
                    showContextMenu(header, e.getX(), e.getY(), viewCol);
                    return;
                }
                if (!SwingUtilities.isLeftMouseButton(e) || header.getResizingColumn() != null) {
                    return;
                }
                if (isInSortZone(header, viewCol, e.getX())) {
                    int modelCol = dataTable.convertColumnIndexToModel(viewCol);
                    cycleSortOrder(modelCol);
                    header.repaint();
                    return;
                }
                draggingCols = true;
                int menuMask = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
                boolean isCtrl = (e.getModifiersEx() & menuMask) != 0;
                boolean isShift = e.isShiftDown();
                selectEntireColumn(viewCol, isShift, isCtrl);
                dataTable.requestFocusInWindow();
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                if (!draggingCols || header.getResizingColumn() != null || dataTable.getRowCount() <= 0) {
                    return;
                }
                int viewCol = header.columnAtPoint(e.getPoint());
                if (viewCol < 0 || anchorHeaderCol < 0) {
                    return;
                }
                int start = Math.min(anchorHeaderCol, viewCol);
                int end = Math.max(anchorHeaderCol, viewCol);
                dataTable.setRowSelectionInterval(0, dataTable.getRowCount() - 1);
                dataTable.setColumnSelectionInterval(start, end);
                header.repaint();
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                draggingCols = false;
            }

            @Override
            public void mouseMoved(MouseEvent e) {
                int viewCol = header.columnAtPoint(e.getPoint());
                if (viewCol != hoveredHeaderCol) {
                    hoveredHeaderCol = viewCol;
                    header.repaint();
                }
            }

            @Override
            public void mouseExited(MouseEvent e) {
                if (hoveredHeaderCol != -1) {
                    hoveredHeaderCol = -1;
                    header.repaint();
                }
            }
        };
        header.addMouseListener(headerMouse);
        header.addMouseMotionListener(headerMouse);
    }

    private static boolean isInSortZone(@NotNull JTableHeader header, int viewCol, int mouseX) {
        Rectangle rect = header.getHeaderRect(viewCol);
        return mouseX >= rect.x + rect.width - SORT_ZONE_WIDTH;
    }

    private void selectEntireColumn(int viewCol, boolean isShift, boolean isCtrl) {
        int rowCount = dataTable.getRowCount();
        if (rowCount <= 0 || viewCol < 0 || viewCol >= dataTable.getColumnCount()) {
            return;
        }
        if (isShift && anchorHeaderCol >= 0) {
            int start = Math.min(anchorHeaderCol, viewCol);
            int end = Math.max(anchorHeaderCol, viewCol);
            dataTable.setRowSelectionInterval(0, rowCount - 1);
            dataTable.setColumnSelectionInterval(start, end);
        } else if (isCtrl) {
            if (isEntireColumnSelected(viewCol)) {
                dataTable.removeColumnSelectionInterval(viewCol, viewCol);
            } else {
                dataTable.setRowSelectionInterval(0, rowCount - 1);
                dataTable.addColumnSelectionInterval(viewCol, viewCol);
            }
            anchorHeaderCol = viewCol;
        } else {
            dataTable.setRowSelectionInterval(0, rowCount - 1);
            dataTable.setColumnSelectionInterval(viewCol, viewCol);
            anchorHeaderCol = viewCol;
        }
        rowHeaderTable.repaint();
        dataTable.getTableHeader().repaint();
    }

    private void cycleSortOrder(int modelCol) {
        SortOrder current = getCurrentSortOrder(modelCol);
        if (current == SortOrder.ASCENDING) {
            rowSorter.setSortKeys(List.of(new RowSorter.SortKey(modelCol, SortOrder.DESCENDING)));
        } else if (current == SortOrder.DESCENDING) {
            rowSorter.setSortKeys(null);
        } else {
            rowSorter.setSortKeys(List.of(new RowSorter.SortKey(modelCol, SortOrder.ASCENDING)));
        }
    }

    private @NotNull SortOrder getCurrentSortOrder(int modelCol) {
        for (RowSorter.SortKey key : rowSorter.getSortKeys()) {
            if (key.getColumn() == modelCol) {
                return key.getSortOrder();
            }
        }
        return SortOrder.UNSORTED;
    }

    private JButton createSelectAllCorner() {
        JButton corner = new JButton();
        corner.setToolTipText(MybatisXBundle.message("sqlConvert.result.selectAll"));
        corner.setFocusable(false);
        corner.setBackground(ROW_NUM_BG);
        corner.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 1, JBColor.border()));
        corner.addActionListener(e -> selectAllCells());
        return corner;
    }

    private void configureShortcutsAndPopup() {
        int menuMask = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        dataTable.getActionMap().put("copy", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                onCopyRequested.run();
            }
        });
        dataTable.getInputMap(JComponent.WHEN_FOCUSED).put(
            KeyStroke.getKeyStroke(KeyEvent.VK_C, menuMask), "copy"
        );
        dataTable.getActionMap().put("mybatisxSelectAll", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                selectAllCells();
            }
        });
        dataTable.getInputMap(JComponent.WHEN_FOCUSED).put(
            KeyStroke.getKeyStroke(KeyEvent.VK_A, menuMask), "mybatisxSelectAll"
        );

        dataTable.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                handleTablePopup(e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                handleTablePopup(e);
            }

            private void handleTablePopup(MouseEvent e) {
                if (!e.isPopupTrigger()) {
                    return;
                }
                int viewRow = dataTable.rowAtPoint(e.getPoint());
                int viewCol = dataTable.columnAtPoint(e.getPoint());
                if (viewRow >= 0 && viewCol >= 0 && !dataTable.isCellSelected(viewRow, viewCol)) {
                    dataTable.setRowSelectionInterval(viewRow, viewRow);
                    dataTable.setColumnSelectionInterval(viewCol, viewCol);
                }
                showContextMenu(dataTable, e.getX(), e.getY(), viewCol);
            }
        });
    }

    private void showContextMenu(@NotNull Component invoker, int x, int y, int viewCol) {
        JPopupMenu menu = new JPopupMenu();

        JMenuItem copyItem = new JMenuItem(MybatisXBundle.message("sqlConvert.result.copy"), AllIcons.Actions.Copy);
        copyItem.setEnabled(dataTable.getSelectedRowCount() > 0 && dataTable.getSelectedColumnCount() > 0);
        copyItem.addActionListener(e -> onCopyRequested.run());
        menu.add(copyItem);

        JMenuItem selectAllItem = new JMenuItem(MybatisXBundle.message("sqlConvert.result.selectAll"));
        selectAllItem.setEnabled(dataTable.getRowCount() > 0 && dataTable.getColumnCount() > 0);
        selectAllItem.addActionListener(e -> selectAllCells());
        menu.add(selectAllItem);

        if (onExportSelectedRequested != null || onExportAllRequested != null) {
            menu.addSeparator();
            JMenu exportMenu = new JMenu(MybatisXBundle.message("sqlConvert.button.exportExcel"));
            exportMenu.setIcon(AllIcons.ToolbarDecorator.Export);
            if (onExportSelectedRequested != null) {
                JMenuItem exportSelItem = new JMenuItem(MybatisXBundle.message("sqlConvert.button.exportExcelSelected"));
                exportSelItem.setEnabled(hasSelectedCells());
                exportSelItem.addActionListener(e -> onExportSelectedRequested.run());
                exportMenu.add(exportSelItem);
            }
            if (onExportAllRequested != null) {
                JMenuItem exportAllItem = new JMenuItem(MybatisXBundle.message("sqlConvert.button.exportExcelAll"));
                exportAllItem.setEnabled(hasResultColumns());
                exportAllItem.addActionListener(e -> onExportAllRequested.run());
                exportMenu.add(exportAllItem);
            }
            menu.add(exportMenu);
        }

        if (extractorSelector != null) {
            menu.addSeparator();
            JMenu switchMenu = new JMenu(MybatisXBundle.message("sqlConvert.result.switchExtractor"));
            extractorSelector.populateSwitchSubmenu(switchMenu);
            menu.add(switchMenu);
        }

        if (viewCol >= 0 && viewCol < dataTable.getColumnCount()) {
            int modelCol = dataTable.convertColumnIndexToModel(viewCol);
            menu.addSeparator();
            JMenuItem sortAsc = new JMenuItem(MybatisXBundle.message("sqlConvert.result.sortAsc"));
            sortAsc.addActionListener(e -> rowSorter.setSortKeys(List.of(new RowSorter.SortKey(modelCol, SortOrder.ASCENDING))));
            menu.add(sortAsc);

            JMenuItem sortDesc = new JMenuItem(MybatisXBundle.message("sqlConvert.result.sortDesc"));
            sortDesc.addActionListener(e -> rowSorter.setSortKeys(List.of(new RowSorter.SortKey(modelCol, SortOrder.DESCENDING))));
            menu.add(sortDesc);

            if (!rowSorter.getSortKeys().isEmpty()) {
                JMenuItem clearSort = new JMenuItem(MybatisXBundle.message("sqlConvert.result.clearSort"));
                clearSort.addActionListener(e -> rowSorter.setSortKeys(null));
                menu.add(clearSort);
            }
        }

        menu.show(invoker, x, y);
    }

    private void configureColumns(@NotNull SqlExecutionOutcome outcome) {
        FontMetrics fm = dataTable.getFontMetrics(dataTable.getFont());
        TableColumnModel cm = dataTable.getColumnModel();
        List<String> colNames = outcome.columnNames();
        List<List<String>> rows = outcome.rows();
        int sampleLimit = Math.min(rows.size(), 50);
        for (int col = 0; col < colNames.size() && col < cm.getColumnCount(); col++) {
            String header = colNames.get(col);
            int width = fm.stringWidth(header) + SORT_ZONE_WIDTH + JBUI.scale(22);
            for (int r = 0; r < sampleLimit; r++) {
                List<String> row = rows.get(r);
                String cell = col < row.size() && row.get(col) != null ? row.get(col) : "NULL";
                String clipped = cell.length() > 60 ? cell.substring(0, 60) : cell;
                width = Math.max(width, fm.stringWidth(clipped) + JBUI.scale(22));
            }
            int clamped = Math.max(JBUI.scale(84), Math.min(JBUI.scale(340), width));
            TableColumn column = cm.getColumn(col);
            column.setPreferredWidth(clamped);
            column.setHeaderValue(header);
        }
    }

    private void updateRowHeaderWidth() {
        FontMetrics fm = rowHeaderTable.getFontMetrics(rowHeaderTable.getFont());
        String maxDigits = String.valueOf(Math.max(100, dataTable.getRowCount()));
        int width = Math.max(JBUI.scale(36), fm.stringWidth(maxDigits) + JBUI.scale(16));
        TableColumn col = rowHeaderTable.getColumnModel().getColumn(0);
        col.setPreferredWidth(width);
        col.setMinWidth(width);
        col.setMaxWidth(width);
        rowHeaderTable.setPreferredScrollableViewportSize(new Dimension(width, 0));
    }

    private static final class ControlledRowSorter extends TableRowSorter<ResultSetTableModel> {
        ControlledRowSorter(ResultSetTableModel model) {
            super(model);
        }

        @Override
        public void toggleSortOrder(int column) {
            // Suppress BasicTableHeaderUI's automatic toggle; sorting is handled explicitly via the sort arrow zone.
        }
    }

    private final class RowNumberTableModel extends AbstractTableModel {
        @Override
        public int getRowCount() {
            return dataTable.getRowCount();
        }

        @Override
        public int getColumnCount() {
            return 1;
        }

        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            return rowIndex + 1;
        }
    }

    private final class RowNumberRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                       boolean hasFocus, int row, int column) {
            JLabel label = (JLabel) super.getTableCellRendererComponent(table, value, false, false, row, column);
            label.setHorizontalAlignment(SwingConstants.CENTER);
            label.setFont(JBUI.Fonts.smallFont());
            boolean rowSelected = dataTable.isRowSelected(row);
            label.setBackground(rowSelected ? ROW_NUM_SELECTED_BG : ROW_NUM_BG);
            label.setForeground(rowSelected ? UIUtil.getLabelForeground() : UIUtil.getContextHelpForeground());
            label.setBorder(JBUI.Borders.empty(0, 4));
            return label;
        }
    }

    private final class SplitHeaderRenderer implements TableCellRenderer {
        private final TableCellRenderer delegate;

        SplitHeaderRenderer(TableCellRenderer delegate) {
            this.delegate = delegate;
        }

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                       boolean hasFocus, int row, int column) {
            Component comp = delegate.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            int modelCol = table.convertColumnIndexToModel(column);
            SortOrder order = getCurrentSortOrder(modelCol);
            boolean colSelected = isEntireColumnSelected(column);
            boolean showHint = hoveredHeaderCol == column && order == SortOrder.UNSORTED;
            ResultColumnMeta meta = tableModel.getColumnMeta(modelCol);
            String tooltip = meta.typeName().isBlank() ? meta.name() : meta.name() + " (" + meta.typeName() + ")";

            javax.swing.JPanel wrapper = new javax.swing.JPanel(new BorderLayout());
            wrapper.setOpaque(true);
            Color baseBg = colSelected
                ? HEADER_SELECTED_BG
                : (comp.getBackground() != null ? comp.getBackground() : ROW_NUM_BG);
            wrapper.setBackground(baseBg);
            wrapper.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 1, JBColor.border()));
            wrapper.setToolTipText(tooltip);

            if (comp instanceof JLabel label) {
                label.setIcon(null);
                label.setBorder(JBUI.Borders.empty(0, 6, 0, 2));
                label.setOpaque(false);
                label.setHorizontalAlignment(SwingConstants.LEADING);
                label.setToolTipText(tooltip);
                wrapper.add(label, BorderLayout.CENTER);
            } else {
                wrapper.add(comp, BorderLayout.CENTER);
            }

            JLabel sortLabel = new JLabel(new SortZoneIcon(order, showHint));
            sortLabel.setHorizontalAlignment(SwingConstants.CENTER);
            sortLabel.setPreferredSize(new Dimension(SORT_ZONE_WIDTH, JBUI.scale(22)));
            sortLabel.setOpaque(false);
            wrapper.add(sortLabel, BorderLayout.EAST);
            return wrapper;
        }
    }

    private static final class SortZoneIcon implements Icon {
        private final SortOrder order;
        private final boolean showHint;

        SortZoneIcon(@NotNull SortOrder order, boolean showHint) {
            this.order = order;
            this.showHint = showHint;
        }

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                int cx = x + getIconWidth() / 2;
                int cy = y + getIconHeight() / 2;
                if (order == SortOrder.ASCENDING) {
                    g2.setColor(SORT_ACTIVE_COLOR);
                    g2.fillPolygon(new int[]{cx, cx - 4, cx + 4}, new int[]{cy - 3, cy + 3, cy + 3}, 3);
                } else if (order == SortOrder.DESCENDING) {
                    g2.setColor(SORT_ACTIVE_COLOR);
                    g2.fillPolygon(new int[]{cx - 4, cx + 4, cx}, new int[]{cy - 3, cy - 3, cy + 3}, 3);
                } else if (showHint) {
                    g2.setColor(SORT_HINT_COLOR);
                    g2.fillPolygon(new int[]{cx, cx - 3, cx + 3}, new int[]{cy - 5, cy - 1, cy - 1}, 3);
                    g2.fillPolygon(new int[]{cx - 3, cx + 3, cx}, new int[]{cy + 1, cy + 1, cy + 5}, 3);
                }
            } finally {
                g2.dispose();
            }
        }

        @Override
        public int getIconWidth() {
            return JBUI.scale(12);
        }

        @Override
        public int getIconHeight() {
            return JBUI.scale(12);
        }
    }

    private static final class ResultSetTableModel extends AbstractTableModel {
        private List<String> columns = List.of();
        private List<String> columnTypes = List.of();
        private List<Integer> columnJdbcTypes = List.of();
        private List<String> columnTableNames = List.of();
        private List<String> columnOriginNames = List.of();
        private List<String> columnOriginSchemas = List.of();
        private List<Boolean> columnComputed = List.of();
        private List<Boolean> columnGenerated = List.of();
        private List<List<String>> displayRows = List.of();
        private List<List<Object>> rawRows = List.of();
        private @Nullable String inferredTableName;
        private @Nullable String inferredSchemaName;
        private @Nullable String dialectId;
        private List<TableKeyInfo> tableKeys = List.of();

        void setOutcome(@NotNull SqlExecutionOutcome outcome) {
            this.columns = outcome.columnNames();
            this.columnTypes = outcome.columnTypes();
            this.columnJdbcTypes = outcome.columnJdbcTypes();
            this.columnTableNames = outcome.columnTableNames();
            this.columnOriginNames = outcome.columnOriginNames();
            this.columnOriginSchemas = outcome.columnOriginSchemas();
            this.columnComputed = outcome.columnComputed();
            this.columnGenerated = outcome.columnGenerated();
            this.displayRows = outcome.rows();
            this.rawRows = outcome.rawRows();
            this.inferredTableName = outcome.inferredTableName();
            this.inferredSchemaName = outcome.inferredSchemaName();
            this.dialectId = outcome.dialectId();
            this.tableKeys = outcome.tableKeys();
            fireTableStructureChanged();
        }

        boolean hasComputedOrGeneratedMetadata() {
            for (Boolean b : columnComputed) {
                if (Boolean.TRUE.equals(b)) return true;
            }
            for (Boolean b : columnGenerated) {
                if (Boolean.TRUE.equals(b)) return true;
            }
            return false;
        }

        @NotNull ResultColumnMeta getColumnMeta(int modelCol) {
            String name = modelCol >= 0 && modelCol < columns.size() ? columns.get(modelCol) : "";
            String typeName = modelCol >= 0 && modelCol < columnTypes.size() ? columnTypes.get(modelCol) : "";
            int jdbcType = modelCol >= 0 && modelCol < columnJdbcTypes.size() ? columnJdbcTypes.get(modelCol) : Types.OTHER;
            String tbl = modelCol >= 0 && modelCol < columnTableNames.size() ? columnTableNames.get(modelCol) : null;
            String originCol = modelCol >= 0 && modelCol < columnOriginNames.size() ? columnOriginNames.get(modelCol) : null;
            String originSch = modelCol >= 0 && modelCol < columnOriginSchemas.size() ? columnOriginSchemas.get(modelCol) : null;
            boolean computed = modelCol >= 0 && modelCol < columnComputed.size() && Boolean.TRUE.equals(columnComputed.get(modelCol));
            boolean generated = modelCol >= 0 && modelCol < columnGenerated.size() && Boolean.TRUE.equals(columnGenerated.get(modelCol));
            String cleanTbl = tbl != null && !tbl.isBlank() ? tbl : null;
            String cleanOriginCol = originCol != null && !originCol.isBlank() ? originCol : null;
            String cleanOriginSch = originSch != null && !originSch.isBlank() ? originSch : null;
            return new ResultColumnMeta(
                modelCol, name, typeName, jdbcType, cleanTbl, computed, generated,
                cleanOriginSch, cleanTbl, cleanOriginCol
            );
        }

        @Nullable Object getRawValueAt(int modelRow, int modelCol) {
            if (!rawRows.isEmpty() && modelRow < rawRows.size()) {
                List<Object> row = rawRows.get(modelRow);
                return modelCol < row.size() ? row.get(modelCol) : null;
            }
            return getValueAt(modelRow, modelCol);
        }

        @Nullable String getInferredTableName() {
            return inferredTableName;
        }

        @Nullable String getInferredSchemaName() {
            return inferredSchemaName;
        }

        @Nullable String getDialectId() {
            return dialectId;
        }

        @NotNull List<TableKeyInfo> getTableKeys() {
            return tableKeys;
        }

        @NotNull List<String> getColumnNames() {
            return columns;
        }

        @Override
        public int getRowCount() {
            return displayRows.size();
        }

        @Override
        public int getColumnCount() {
            return columns.size();
        }

        @Override
        public String getColumnName(int column) {
            return columns.get(column);
        }

        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            List<String> row = displayRows.get(rowIndex);
            return columnIndex < row.size() ? row.get(columnIndex) : null;
        }
    }

    private static final class ResultCellRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                       boolean hasFocus, int row, int column) {
            JLabel label = (JLabel) super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            if (value == null) {
                label.setText("NULL");
                label.setFont(JBFont.label().asItalic());
                if (!isSelected) {
                    label.setForeground(UIUtil.getContextHelpForeground());
                }
            } else {
                label.setText(String.valueOf(value));
                label.setFont(JBFont.label());
                if (!isSelected) {
                    label.setForeground(UIUtil.getLabelForeground());
                }
            }
            return label;
        }
    }
}
