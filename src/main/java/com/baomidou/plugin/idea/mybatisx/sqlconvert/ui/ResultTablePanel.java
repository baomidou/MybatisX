package com.baomidou.plugin.idea.mybatisx.sqlconvert.ui;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.SqlExecutionOutcome;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.DataExtractorRegistry;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.ResultColumnMeta;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.ResultSelectionData;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.TableKeyInfo;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionPopupMenu;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.colors.EditorColorsManager;
import com.intellij.openapi.editor.colors.EditorColorsScheme;
import com.intellij.openapi.editor.colors.EditorFontType;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.ui.popup.JBPopup;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.ui.JBColor;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextArea;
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
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JViewport;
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
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.math.BigDecimal;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * DataGrip-style query result table panel supporting:
 * <ul>
 *   <li>IDE editor monospace typography, subtle zebra striping, crisp 1px gridlines, and seamless header/gutter chrome</li>
 *   <li>DataGrip column headers with data-type / primary-key icons, active-column cross-highlight, hover state, and sleek sort chevrons</li>
 *   <li>Type-aware cell formatting (right-aligned numbers, italic {@code <null>} placeholders, single-line preview for multi-line values)</li>
 *   <li>Cell drag-selection, Shift/Ctrl multi-selection, Ctrl+A select all, and crisp 1px active-cell focus ring</li>
 *   <li>Left right-aligned row-number gutter (click/drag to select entire rows) and flat select-all corner</li>
 *   <li>Numeric-aware sorting, full-dataset column auto-sizing, double-click column border auto-fit, and quick cell value viewer</li>
 *   <li>Ctrl+C copying strictly selected cells in current view sort order (no implicit full-table copy)</li>
 * </ul>
 */
public class ResultTablePanel extends JBScrollPane {

    static final String NULL_DISPLAY_TEXT = "<null>";

    private static final int AUTO_FIT_SAMPLE_LIMIT = 1000;
    private static final int HEADER_HEIGHT = JBUI.scale(28);
    private static final int SORT_ZONE_WIDTH = JBUI.scale(18);
    private static final int TYPE_ICON_WIDTH = JBUI.scale(18);
    private static final int TYPE_ICON_HEIGHT = JBUI.scale(14);
    private static final int CELL_HORIZONTAL_PAD = JBUI.scale(8);
    private static final int MIN_COLUMN_WIDTH = JBUI.scale(68);
    private static final int DEFAULT_MAX_COLUMN_WIDTH = JBUI.scale(380);
    private static final int EXPLICIT_MAX_COLUMN_WIDTH = JBUI.scale(720);
    private static final int RESIZE_HANDLE_TOLERANCE = JBUI.scale(5);
    private static final int TOOLTIP_MAX_CHARS = 2000;

    // DataGrip New UI inspired color tokens (adapt automatically between Light and Dark themes)
    private static final Color HEADER_BG = new JBColor(new Color(0xF7F8FA), new Color(0x2B2D30));
    private static final Color HEADER_HOVER_BG = new JBColor(new Color(0xEBECF0), new Color(0x35373C));
    private static final Color HEADER_ACTIVE_BG = new JBColor(new Color(0xEBF1FC), new Color(0x2C3546));
    private static final Color HEADER_SELECTED_BG = new JBColor(new Color(0xD4E2FF), new Color(0x2E436E));
    private static final Color HEADER_BORDER_COLOR = new JBColor(new Color(0xD8DCE3), new Color(0x393B40));
    private static final Color GRID_LINE_COLOR = new JBColor(new Color(0xE6E8EC), new Color(0x303237));
    private static final Color ROW_NUM_BG = HEADER_BG;
    private static final Color ROW_NUM_ACTIVE_BG = HEADER_ACTIVE_BG;
    private static final Color ROW_NUM_SELECTED_BG = HEADER_SELECTED_BG;
    private static final Color ROW_NUM_FG = new JBColor(new Color(0x8C959F), new Color(0x6F737A));
    private static final Color CELL_SELECTED_BG = new JBColor(new Color(0xD4E2FF), new Color(0x214283));
    private static final Color CELL_SELECTED_FG = new JBColor(new Color(0x000000), new Color(0xFFFFFF));
    private static final Color CELL_FOCUS_BORDER_COLOR = new JBColor(new Color(0x3574F0), new Color(0x548AF7));
    private static final Color NULL_FG = new JBColor(new Color(0x8C959F), new Color(0x7A7E85));
    private static final Color NULL_SELECTED_FG = new JBColor(new Color(0x4E5C78), new Color(0xA6B8DC));
    private static final Color SORT_HINT_COLOR = new JBColor(new Color(0x8C959F), new Color(0x6F737A));
    private static final Color SORT_ACTIVE_COLOR = new JBColor(new Color(0x3574F0), new Color(0x548AF7));
    private static final Color CORNER_TRIANGLE_COLOR = new JBColor(new Color(0xC2C7D0), new Color(0x52555C));

    // Column type icon tints (subtle DataGrip New UI accents)
    private static final Color ICON_PK_COLOR = new JBColor(new Color(0xB8811C), new Color(0xD9A343));
    private static final Color ICON_INT_COLOR = new JBColor(new Color(0x3574F0), new Color(0x6C95EB));
    private static final Color ICON_DEC_COLOR = new JBColor(new Color(0x2B78C5), new Color(0x56A8F5));
    private static final Color ICON_STR_COLOR = new JBColor(new Color(0x3B8749), new Color(0x6AAB73));
    private static final Color ICON_DATE_COLOR = new JBColor(new Color(0x7B52AB), new Color(0xB388FF));
    private static final Color ICON_BOOL_COLOR = new JBColor(new Color(0x2C7A75), new Color(0x57A6A1));
    private static final Color ICON_JSON_COLOR = new JBColor(new Color(0xA85D2F), new Color(0xCF8E6D));
    private static final Color ICON_BIN_COLOR = new JBColor(new Color(0x6E7781), new Color(0x8C959F));

    private final ResultSetTableModel tableModel = new ResultSetTableModel();
    private final JBTable dataTable = new DataGripResultTable(tableModel);
    private final ControlledRowSorter rowSorter = new ControlledRowSorter(tableModel);
    private final RowNumberTableModel rowNumberModel = new RowNumberTableModel();
    private final JBTable rowHeaderTable = new JBTable(rowNumberModel);
    private final Runnable onCopyRequested;
    private final List<Runnable> selectionChangeListeners = new ArrayList<>();
    private @Nullable ExtractorSelectorButton extractorSelector;
    private @Nullable Runnable onExportSelectedRequested;
    private @Nullable Runnable onExportAllRequested;

    private Font gridFont;
    private Font gridFallbackFont;
    private Font gridFontItalic;
    private Font rowNumberFont;
    private Color tableBackground;
    private Color stripedBackground;
    private Color tableForeground;

    private int anchorHeaderCol = -1;
    private int anchorRowHeader = -1;
    private int hoveredHeaderCol = -1;

    public ResultTablePanel(@NotNull Runnable onCopyRequested) {
        this.onCopyRequested = onCopyRequested;
        refreshThemeTokens();
        configureDataTable();
        configureRowNumberGutter();
        configureHeaderInteractions();
        configureShortcutsAndPopup();
        configureScrollChrome();
    }

    @Override
    public void updateUI() {
        super.updateUI();
        if (dataTable != null && rowHeaderTable != null) {
            refreshThemeTokens();
            applyThemeToTables();
        }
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

    public @Nullable String getSelectionSummaryText() {
        int rowCount = dataTable.getSelectedRowCount();
        int colCount = dataTable.getSelectedColumnCount();
        if (rowCount <= 0 || colCount <= 0) {
            return null;
        }
        if (rowCount == 1 && colCount == 1) {
            int r = dataTable.getSelectedRow();
            int c = dataTable.getSelectedColumn();
            if (r >= 0 && c >= 0) {
                return MybatisXBundle.message("sqlConvert.result.selectionSingle", r + 1, c + 1);
            }
        }
        return MybatisXBundle.message("sqlConvert.result.selectionSummary", rowCount, colCount);
    }

    public void setOutcome(@NotNull SqlExecutionOutcome outcome) {
        refreshThemeTokens();
        applyThemeToTables();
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

    public void autoFitAllColumns() {
        int colCount = dataTable.getColumnCount();
        for (int viewCol = 0; viewCol < colCount; viewCol++) {
            autoFitColumn(viewCol, DEFAULT_MAX_COLUMN_WIDTH);
        }
        dataTable.revalidate();
        dataTable.repaint();
        dataTable.getTableHeader().repaint();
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

    private void refreshThemeTokens() {
        EditorColorsScheme scheme = getGlobalEditorScheme();
        Font resolvedFont = null;
        if (scheme != null) {
            try {
                Font editorFont = scheme.getFont(EditorFontType.PLAIN);
                if (editorFont != null && editorFont.getSize() > 0) {
                    resolvedFont = editorFont;
                }
            } catch (Throwable ignored) {
            }
        }
        if (resolvedFont == null) {
            int baseSize = Math.max(12, JBUI.Fonts.label().getSize());
            resolvedFont = new Font(Font.MONOSPACED, Font.PLAIN, baseSize);
        }
        this.gridFont = resolvedFont;
        this.gridFallbackFont = resolveGridFallbackFont(resolvedFont);
        this.gridFontItalic = resolvedFont.deriveFont(Font.ITALIC);
        this.rowNumberFont = resolvedFont.deriveFont(Math.max(10f, resolvedFont.getSize2D() - 1f));

        Color bg = null;
        Color fg = null;
        if (scheme != null) {
            try {
                bg = scheme.getDefaultBackground();
                fg = scheme.getDefaultForeground();
            } catch (Throwable ignored) {
            }
        }
        this.tableBackground = bg != null ? bg : UIUtil.getTableBackground();
        this.tableForeground = fg != null ? fg : UIUtil.getTableForeground();
        this.stripedBackground = deriveStripedBackground(this.tableBackground);
    }

    private void applyThemeToTables() {
        dataTable.setFont(gridFont);
        dataTable.setBackground(tableBackground);
        dataTable.setForeground(tableForeground);
        dataTable.setGridColor(GRID_LINE_COLOR);
        dataTable.setSelectionBackground(CELL_SELECTED_BG);
        dataTable.setSelectionForeground(CELL_SELECTED_FG);

        FontMetrics fm = dataTable.getFontMetrics(gridFont);
        int fontHeight = fm.getHeight();
        if (gridFallbackFont != gridFont) {
            fontHeight = Math.max(fontHeight, dataTable.getFontMetrics(gridFallbackFont).getHeight());
        }
        int rowHeight = Math.max(JBUI.scale(24), fontHeight + JBUI.scale(6));
        dataTable.setRowHeight(rowHeight);
        rowHeaderTable.setRowHeight(rowHeight);
        rowHeaderTable.setFont(rowNumberFont);
        rowHeaderTable.setBackground(ROW_NUM_BG);
        rowHeaderTable.setGridColor(GRID_LINE_COLOR);

        JViewport viewport = getViewport();
        if (viewport != null) {
            viewport.setBackground(tableBackground);
        }
        JViewport colHeader = getColumnHeader();
        if (colHeader != null) {
            colHeader.setBackground(HEADER_BG);
        }
        JViewport rowHeader = getRowHeader();
        if (rowHeader != null) {
            rowHeader.setBackground(ROW_NUM_BG);
        }
    }

    private void configureScrollChrome() {
        setBorder(JBUI.Borders.empty());
        setViewportBorder(null);
        setViewportView(dataTable);
        setRowHeaderView(rowHeaderTable);

        JViewport viewport = getViewport();
        if (viewport != null) {
            viewport.setBackground(tableBackground);
        }
        JViewport colHeader = getColumnHeader();
        if (colHeader != null) {
            colHeader.setBackground(HEADER_BG);
            colHeader.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, HEADER_BORDER_COLOR));
        }
        JViewport rowHeader = getRowHeader();
        if (rowHeader != null) {
            rowHeader.setBackground(ROW_NUM_BG);
            rowHeader.setBorder(null);
        }

        setCorner(JScrollPane.UPPER_LEFT_CORNER, new SelectAllCorner());
        setCorner(JScrollPane.UPPER_RIGHT_CORNER, createCornerFiller(HEADER_BG, 0, 0, 1, 0));
        setCorner(JScrollPane.LOWER_LEFT_CORNER, createCornerFiller(ROW_NUM_BG, 0, 0, 0, 1));
        setCorner(JScrollPane.LOWER_RIGHT_CORNER, createCornerFiller(tableBackground, 0, 0, 0, 0));
    }

    private static @NotNull JPanel createCornerFiller(@NotNull Color bg, int top, int left, int bottom, int right) {
        JPanel filler = new JPanel();
        filler.setOpaque(true);
        filler.setBackground(bg);
        if (top > 0 || left > 0 || bottom > 0 || right > 0) {
            filler.setBorder(BorderFactory.createMatteBorder(top, left, bottom, right, HEADER_BORDER_COLOR));
        }
        return filler;
    }

    private void configureDataTable() {
        dataTable.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);
        dataTable.setAutoCreateRowSorter(false);
        dataTable.setRowSorter(rowSorter);
        dataTable.setStriped(false);
        dataTable.setShowGrid(true);
        dataTable.setShowHorizontalLines(true);
        dataTable.setShowVerticalLines(true);
        dataTable.setIntercellSpacing(new Dimension(1, 1));
        dataTable.setFillsViewportHeight(true);
        dataTable.setCellSelectionEnabled(true);
        dataTable.setRowSelectionAllowed(true);
        dataTable.setColumnSelectionAllowed(true);
        dataTable.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        dataTable.getColumnModel().getSelectionModel().setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        dataTable.setDefaultRenderer(Object.class, new ResultCellRenderer());
        applyThemeToTables();

        dataTable.getSelectionModel().addListSelectionListener(e -> {
            rowHeaderTable.repaint();
            dataTable.getTableHeader().repaint();
            if (!e.getValueIsAdjusting()) {
                notifySelectionChanged();
            }
        });
        dataTable.getColumnModel().getSelectionModel().addListSelectionListener(e -> {
            rowHeaderTable.repaint();
            dataTable.getTableHeader().repaint();
            if (!e.getValueIsAdjusting()) {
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
        rowHeaderTable.setFont(rowNumberFont);
        rowHeaderTable.setFocusable(false);
        rowHeaderTable.setStriped(false);
        rowHeaderTable.setCellSelectionEnabled(false);
        rowHeaderTable.setRowSelectionAllowed(false);
        rowHeaderTable.setShowHorizontalLines(true);
        rowHeaderTable.setShowVerticalLines(false);
        rowHeaderTable.setIntercellSpacing(new Dimension(0, 1));
        rowHeaderTable.setGridColor(GRID_LINE_COLOR);
        rowHeaderTable.setFillsViewportHeight(true);
        rowHeaderTable.setBackground(ROW_NUM_BG);
        rowHeaderTable.setBorder(BorderFactory.createMatteBorder(0, 0, 0, 1, HEADER_BORDER_COLOR));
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
                    showContextMenu(rowHeaderTable, e.getX(), e.getY(), row, -1);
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

    private boolean isColumnActive(int viewCol) {
        return dataTable.getSelectedRowCount() > 0 && dataTable.isColumnSelected(viewCol);
    }

    private void configureHeaderInteractions() {
        JTableHeader header = dataTable.getTableHeader();
        header.setReorderingAllowed(false);
        header.setBackground(HEADER_BG);
        header.setOpaque(true);
        header.setDefaultRenderer(new SplitHeaderRenderer());

        MouseAdapter headerMouse = new MouseAdapter() {
            private boolean draggingCols;

            @Override
            public void mouseClicked(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e) && e.getClickCount() == 2) {
                    int resizeCol = resolveResizeBorderColumn(header, e.getX());
                    if (resizeCol >= 0) {
                        autoFitColumn(resizeCol, EXPLICIT_MAX_COLUMN_WIDTH);
                        dataTable.revalidate();
                        dataTable.repaint();
                        header.repaint();
                    }
                }
            }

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
                    showContextMenu(header, e.getX(), e.getY(), -1, viewCol);
                    return;
                }
                if (!SwingUtilities.isLeftMouseButton(e)
                    || header.getResizingColumn() != null
                    || resolveResizeBorderColumn(header, e.getX()) >= 0) {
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

    private static int resolveResizeBorderColumn(@NotNull JTableHeader header, int mouseX) {
        int colCount = header.getColumnModel().getColumnCount();
        for (int col = 0; col < colCount; col++) {
            Rectangle rect = header.getHeaderRect(col);
            if (Math.abs(mouseX - (rect.x + rect.width)) <= RESIZE_HANDLE_TOLERANCE) {
                return col;
            }
        }
        return -1;
    }

    private static boolean isInSortZone(@NotNull JTableHeader header, int viewCol, int mouseX) {
        Rectangle rect = header.getHeaderRect(viewCol);
        return mouseX >= rect.x + rect.width - SORT_ZONE_WIDTH - JBUI.scale(2);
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
            public void mouseClicked(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e) && e.getClickCount() == 2) {
                    int viewRow = dataTable.rowAtPoint(e.getPoint());
                    int viewCol = dataTable.columnAtPoint(e.getPoint());
                    if (viewRow >= 0 && viewCol >= 0) {
                        showCellValuePopup(viewRow, viewCol);
                    }
                }
            }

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
                showContextMenu(dataTable, e.getX(), e.getY(), viewRow, viewCol);
            }
        });
    }

    private void showContextMenu(@NotNull Component invoker, int x, int y, int viewRow, int viewCol) {
        DefaultActionGroup group = new DefaultActionGroup();
        group.add(UiActions.action(
            MybatisXBundle.message("sqlConvert.result.copy"), AllIcons.Actions.Copy,
            this::hasSelectedCells, null, onCopyRequested
        ));
        if (viewRow >= 0 && viewRow < dataTable.getRowCount()
            && viewCol >= 0 && viewCol < dataTable.getColumnCount()) {
            group.add(UiActions.action(
                MybatisXBundle.message("sqlConvert.result.viewCellValue"), AllIcons.Actions.Show,
                () -> showCellValuePopup(viewRow, viewCol)
            ));
        }
        group.add(UiActions.action(
            MybatisXBundle.message("sqlConvert.result.selectAll"), null,
            () -> dataTable.getRowCount() > 0 && dataTable.getColumnCount() > 0, null, this::selectAllCells
        ));

        if (onExportSelectedRequested != null || onExportAllRequested != null) {
            group.addSeparator();
            DefaultActionGroup exportGroup = new DefaultActionGroup(MybatisXBundle.message("sqlConvert.button.exportExcel"), true);
            exportGroup.getTemplatePresentation().setIcon(AllIcons.ToolbarDecorator.Export);
            Runnable exportSelected = onExportSelectedRequested;
            if (exportSelected != null) {
                exportGroup.add(UiActions.action(
                    MybatisXBundle.message("sqlConvert.button.exportExcelSelected"), null,
                    this::hasSelectedCells, null, exportSelected
                ));
            }
            Runnable exportAll = onExportAllRequested;
            if (exportAll != null) {
                exportGroup.add(UiActions.action(
                    MybatisXBundle.message("sqlConvert.button.exportExcelAll"), null,
                    this::hasResultColumns, null, exportAll
                ));
            }
            group.add(exportGroup);
        }

        if (extractorSelector != null) {
            group.addSeparator();
            DefaultActionGroup switchGroup = extractorSelector.buildActionGroup(false);
            switchGroup.setPopup(true);
            switchGroup.getTemplatePresentation().setText(MybatisXBundle.message("sqlConvert.result.switchExtractor"));
            group.add(switchGroup);
        }

        if (viewCol >= 0 && viewCol < dataTable.getColumnCount()) {
            int modelCol = dataTable.convertColumnIndexToModel(viewCol);
            group.addSeparator();
            group.add(UiActions.action(MybatisXBundle.message("sqlConvert.result.sortAsc"), null,
                () -> rowSorter.setSortKeys(List.of(new RowSorter.SortKey(modelCol, SortOrder.ASCENDING)))));
            group.add(UiActions.action(MybatisXBundle.message("sqlConvert.result.sortDesc"), null,
                () -> rowSorter.setSortKeys(List.of(new RowSorter.SortKey(modelCol, SortOrder.DESCENDING)))));
            if (!rowSorter.getSortKeys().isEmpty()) {
                group.add(UiActions.action(MybatisXBundle.message("sqlConvert.result.clearSort"), null,
                    () -> rowSorter.setSortKeys(null)));
            }
        }

        if (dataTable.getColumnCount() > 0) {
            group.addSeparator();
            group.add(UiActions.action(
                MybatisXBundle.message("sqlConvert.result.autoFitColumns"), null,
                this::autoFitAllColumns
            ));
        }

        ActionPopupMenu popupMenu = ActionManager.getInstance().createActionPopupMenu("MybatisX.SqlConvert.ResultTable", group);
        popupMenu.setTargetComponent(dataTable);
        popupMenu.getComponent().show(invoker, x, y);
    }

    private void showCellValuePopup(int viewRow, int viewCol) {
        if (ApplicationManager.getApplication() == null) {
            return;
        }
        if (viewRow < 0 || viewRow >= dataTable.getRowCount()
            || viewCol < 0 || viewCol >= dataTable.getColumnCount()) {
            return;
        }
        int modelRow = dataTable.convertRowIndexToModel(viewRow);
        int modelCol = dataTable.convertColumnIndexToModel(viewCol);
        ResultColumnMeta meta = tableModel.getColumnMeta(modelCol);
        Object valObj = tableModel.getValueAt(modelRow, modelCol);
        boolean isNull = valObj == null;
        String displayText = isNull ? NULL_DISPLAY_TEXT : String.valueOf(valObj);

        JPanel root = new JPanel(new BorderLayout(0, JBUI.scale(6)));
        root.setBorder(JBUI.Borders.empty(8, 10, 10, 10));
        root.setBackground(UIUtil.getPanelBackground());

        JPanel topBar = new JPanel(new BorderLayout(JBUI.scale(8), 0));
        topBar.setOpaque(false);

        JPanel titleGroup = new JPanel(new BorderLayout(JBUI.scale(6), 0));
        titleGroup.setOpaque(false);
        JBLabel colLabel = new JBLabel(meta.name(), new ColumnTypeIcon(meta, tableModel.isPrimaryKeyColumn(modelCol)), SwingConstants.LEFT);
        colLabel.setFont(JBFont.label().asBold());
        titleGroup.add(colLabel, BorderLayout.WEST);

        String typeText = meta.typeName().isBlank() ? "" : meta.typeName();
        if (!typeText.isEmpty()) {
            JBLabel typeLabel = new JBLabel(typeText);
            typeLabel.setFont(JBUI.Fonts.smallFont());
            typeLabel.setForeground(UIUtil.getContextHelpForeground());
            titleGroup.add(typeLabel, BorderLayout.CENTER);
        }
        topBar.add(titleGroup, BorderLayout.CENTER);

        JButton copyBtn = new JButton(MybatisXBundle.message("sqlConvert.result.copyCellValue"), AllIcons.Actions.Copy);
        copyBtn.setFocusable(false);
        copyBtn.addActionListener(e ->
            CopyPasteManager.getInstance().setContents(new StringSelection(isNull ? "NULL" : displayText))
        );
        topBar.add(copyBtn, BorderLayout.EAST);
        root.add(topBar, BorderLayout.NORTH);

        JBTextArea area = new JBTextArea(displayText);
        area.setEditable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setFont(isNull ? gridFontItalic : resolveFontForText(displayText));
        area.setBackground(tableBackground);
        area.setForeground(isNull ? NULL_FG : tableForeground);
        area.setBorder(JBUI.Borders.empty(6, 8));
        area.setCaretPosition(0);

        JBScrollPane scroll = new JBScrollPane(area);
        scroll.setBorder(JBUI.Borders.customLine(HEADER_BORDER_COLOR));
        int prefW = displayText.length() > 160 ? JBUI.scale(560) : JBUI.scale(400);
        int prefH = displayText.length() > 300 || displayText.indexOf('\n') >= 0 ? JBUI.scale(260) : JBUI.scale(130);
        scroll.setPreferredSize(new Dimension(prefW, prefH));
        root.add(scroll, BorderLayout.CENTER);

        JBPopup popup = JBPopupFactory.getInstance()
            .createComponentPopupBuilder(root, area)
            .setRequestFocus(true)
            .setFocusable(true)
            .setResizable(true)
            .setMovable(true)
            .setCancelOnClickOutside(true)
            .setCancelKeyEnabled(true)
            .setShowBorder(true)
            .setShowShadow(true)
            .createPopup();
        popup.showInFocusCenter();
    }

    private void configureColumns(@NotNull SqlExecutionOutcome outcome) {
        TableColumnModel cm = dataTable.getColumnModel();
        List<String> colNames = outcome.columnNames();
        for (int viewCol = 0; viewCol < colNames.size() && viewCol < cm.getColumnCount(); viewCol++) {
            TableColumn column = cm.getColumn(viewCol);
            column.setHeaderValue(colNames.get(viewCol));
            autoFitColumn(viewCol, DEFAULT_MAX_COLUMN_WIDTH);
        }
    }

    private void autoFitColumn(int viewCol, int maxWidth) {
        TableColumnModel cm = dataTable.getColumnModel();
        if (viewCol < 0 || viewCol >= cm.getColumnCount()) {
            return;
        }
        int modelCol = dataTable.convertColumnIndexToModel(viewCol);
        String header = tableModel.getColumnName(modelCol);

        Font headerFont = JBFont.label().asBold();
        FontMetrics headerFm = dataTable.getFontMetrics(headerFont);
        FontMetrics cellFm = dataTable.getFontMetrics(gridFont);
        FontMetrics fallbackCellFm = gridFallbackFont == gridFont
            ? cellFm
            : dataTable.getFontMetrics(gridFallbackFont);

        int width = headerFm.stringWidth(header)
            + TYPE_ICON_WIDTH
            + SORT_ZONE_WIDTH
            + JBUI.scale(28);

        int rowCount = tableModel.getRowCount();
        int sampleLimit = Math.min(rowCount, AUTO_FIT_SAMPLE_LIMIT);
        int nullWidth = -1;
        for (int r = 0; r < sampleLimit; r++) {
            Object raw = tableModel.getValueAt(r, modelCol);
            int cellW;
            if (raw == null) {
                if (nullWidth < 0) {
                    nullWidth = dataTable.getFontMetrics(gridFontItalic).stringWidth(NULL_DISPLAY_TEXT);
                }
                cellW = nullWidth;
            } else {
                String singleLine = formatSingleLineDisplay(String.valueOf(raw));
                String clipped = singleLine.length() > 96 ? singleLine.substring(0, 96) : singleLine;
                cellW = (gridFallbackFont != gridFont && gridFont.canDisplayUpTo(clipped) >= 0
                    ? fallbackCellFm
                    : cellFm).stringWidth(clipped);
            }
            width = Math.max(width, cellW + CELL_HORIZONTAL_PAD * 2 + JBUI.scale(10));
            if (width >= maxWidth) {
                width = maxWidth;
                break;
            }
        }

        int clamped = Math.max(MIN_COLUMN_WIDTH, Math.min(maxWidth, width));
        TableColumn column = cm.getColumn(viewCol);
        column.setMinWidth(JBUI.scale(48));
        column.setPreferredWidth(clamped);
        column.setWidth(clamped);
    }

    private void updateRowHeaderWidth() {
        FontMetrics fm = rowHeaderTable.getFontMetrics(rowNumberFont);
        String maxDigits = String.valueOf(Math.max(100, dataTable.getRowCount()));
        int width = Math.max(JBUI.scale(40), fm.stringWidth(maxDigits) + JBUI.scale(18));
        TableColumn col = rowHeaderTable.getColumnModel().getColumn(0);
        col.setPreferredWidth(width);
        col.setMinWidth(width);
        col.setMaxWidth(width);
        rowHeaderTable.setPreferredScrollableViewportSize(new Dimension(width, 0));
    }

    static @NotNull Font resolveGridFallbackFont(@NotNull Font baseFont) {
        if (canDisplaySampleCjk(baseFont)) {
            return baseFont;
        }
        int size = baseFont.getSize();
        float size2D = baseFont.getSize2D();
        Font mono = new Font(Font.MONOSPACED, Font.PLAIN, size);
        if (canDisplaySampleCjk(mono)) {
            return mono;
        }
        Font labelFont = null;
        try {
            labelFont = UIUtil.getLabelFont();
        } catch (Throwable ignored) {
        }
        if (labelFont != null) {
            Font derivedLabel = labelFont.deriveFont(Font.PLAIN, size2D);
            if (canDisplaySampleCjk(derivedLabel)) {
                return derivedLabel;
            }
        }
        Font dialog = new Font(Font.DIALOG, Font.PLAIN, size);
        if (canDisplaySampleCjk(dialog)) {
            return dialog;
        }
        return labelFont != null ? labelFont.deriveFont(Font.PLAIN, size2D) : baseFont;
    }

    private static boolean canDisplaySampleCjk(@NotNull Font font) {
        return font.canDisplay('中') && font.canDisplay('国') && font.canDisplay('品');
    }

    private @NotNull Font resolveFontForText(@NotNull String text) {
        if (gridFallbackFont == gridFont || text.isEmpty() || gridFont.canDisplayUpTo(text) < 0) {
            return gridFont;
        }
        return gridFallbackFont;
    }

    private static @Nullable EditorColorsScheme getGlobalEditorScheme() {
        try {
            if (ApplicationManager.getApplication() != null) {
                EditorColorsManager manager = EditorColorsManager.getInstance();
                if (manager != null) {
                    return manager.getGlobalScheme();
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static @NotNull Color deriveStripedBackground(@NotNull Color base) {
        double luminance = 0.2126 * base.getRed() + 0.7152 * base.getGreen() + 0.0722 * base.getBlue();
        if (luminance < 128.0) {
            return new Color(
                Math.min(255, base.getRed() + 7),
                Math.min(255, base.getGreen() + 7),
                Math.min(255, base.getBlue() + 9)
            );
        }
        return new Color(
            Math.max(0, base.getRed() - 7),
            Math.max(0, base.getGreen() - 6),
            Math.max(0, base.getBlue() - 4)
        );
    }

    static @NotNull String formatSingleLineDisplay(@NotNull String value) {
        if (value.indexOf('\n') < 0 && value.indexOf('\r') < 0) {
            return value;
        }
        StringBuilder sb = new StringBuilder(value.length());
        int len = value.length();
        for (int i = 0; i < len; i++) {
            char ch = value.charAt(i);
            if (ch == '\r') {
                if (i + 1 < len && value.charAt(i + 1) == '\n') {
                    i++;
                }
                sb.append(" ↵ ");
            } else if (ch == '\n') {
                sb.append(" ↵ ");
            } else {
                sb.append(ch);
            }
        }
        return sb.toString();
    }

    private static @NotNull String escapeHtml(@NotNull String text) {
        StringBuilder sb = new StringBuilder(text.length() + 16);
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            switch (ch) {
                case '&' -> sb.append("&amp;");
                case '<' -> sb.append("&lt;");
                case '>' -> sb.append("&gt;");
                case '"' -> sb.append("&quot;");
                default -> sb.append(ch);
            }
        }
        return sb.toString();
    }

    private final class DataGripResultTable extends JBTable {
        DataGripResultTable(ResultSetTableModel model) {
            super(model);
        }

        @Override
        protected JTableHeader createDefaultTableHeader() {
            return new JTableHeader(columnModel) {
                @Override
                public Dimension getPreferredSize() {
                    Dimension d = super.getPreferredSize();
                    d.height = Math.max(d.height, HEADER_HEIGHT);
                    return d;
                }
            };
        }

        @Override
        public @Nullable String getToolTipText(MouseEvent e) {
            Point p = e.getPoint();
            int viewRow = rowAtPoint(p);
            int viewCol = columnAtPoint(p);
            if (viewRow < 0 || viewCol < 0) {
                return null;
            }
            int modelRow = convertRowIndexToModel(viewRow);
            int modelCol = convertColumnIndexToModel(viewCol);
            Object val = tableModel.getValueAt(modelRow, modelCol);
            if (val == null) {
                return null;
            }
            String text = String.valueOf(val);
            boolean multiline = text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0;
            int colWidth = getColumnModel().getColumn(viewCol).getWidth();
            String singleLine = multiline ? formatSingleLineDisplay(text) : text;
            int textWidth = getFontMetrics(resolveFontForText(singleLine)).stringWidth(singleLine);
            if (!multiline && textWidth + CELL_HORIZONTAL_PAD * 2 <= colWidth) {
                return null;
            }
            String preview = text.length() > TOOLTIP_MAX_CHARS
                ? text.substring(0, TOOLTIP_MAX_CHARS) + "\n..."
                : text;
            return "<html><body style='font-family:monospace;white-space:pre-wrap;max-width:480px;'>"
                + escapeHtml(preview)
                + "</body></html>";
        }
    }

    private final class SelectAllCorner extends JPanel {
        private boolean hovered;

        SelectAllCorner() {
            setOpaque(true);
            setToolTipText(MybatisXBundle.message("sqlConvert.result.selectAll"));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setBorder(BorderFactory.createMatteBorder(0, 0, 1, 1, HEADER_BORDER_COLOR));
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent e) {
                    hovered = true;
                    repaint();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    hovered = false;
                    repaint();
                }

                @Override
                public void mouseClicked(MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e)) {
                        selectAllCells();
                    }
                }
            });
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(hovered ? HEADER_HOVER_BG : HEADER_BG);
                g2.fillRect(0, 0, getWidth(), getHeight());

                // Subtle bottom-right triangle cue (spreadsheet / DataGrip select-all affordance)
                int pad = JBUI.scale(5);
                int tri = JBUI.scale(7);
                int x2 = getWidth() - pad;
                int y2 = getHeight() - pad;
                g2.setColor(hovered ? SORT_ACTIVE_COLOR : CORNER_TRIANGLE_COLOR);
                g2.fillPolygon(new int[]{x2, x2 - tri, x2}, new int[]{y2 - tri, y2, y2}, 3);
            } finally {
                g2.dispose();
            }
        }
    }

    private static final class ControlledRowSorter extends TableRowSorter<ResultSetTableModel> {
        ControlledRowSorter(ResultSetTableModel model) {
            super(model);
        }

        @Override
        public void toggleSortOrder(int column) {
            // Suppress BasicTableHeaderUI's automatic toggle; sorting is handled explicitly via the sort chevron zone.
        }

        @Override
        protected boolean useToString(int column) {
            return false;
        }

        @Override
        public Comparator<?> getComparator(int column) {
            ResultSetTableModel model = getModel();
            boolean numeric = model != null && column >= 0 && column < model.getColumnCount()
                && model.getColumnMeta(column).isNumeric();
            return (o1, o2) -> compareCellValues(o1, o2, numeric);
        }

        private static int compareCellValues(@Nullable Object o1, @Nullable Object o2, boolean numeric) {
            if (o1 == o2) {
                return 0;
            }
            if (o1 == null) {
                return -1;
            }
            if (o2 == null) {
                return 1;
            }
            String s1 = String.valueOf(o1).trim();
            String s2 = String.valueOf(o2).trim();
            if (numeric) {
                BigDecimal n1 = tryParseDecimal(s1);
                BigDecimal n2 = tryParseDecimal(s2);
                if (n1 != null && n2 != null) {
                    return n1.compareTo(n2);
                }
            }
            int ci = s1.compareToIgnoreCase(s2);
            return ci != 0 ? ci : s1.compareTo(s2);
        }

        private static @Nullable BigDecimal tryParseDecimal(@NotNull String s) {
            if (s.isEmpty()) {
                return null;
            }
            try {
                return new BigDecimal(s);
            } catch (NumberFormatException ignored) {
                return null;
            }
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
            label.setOpaque(true);
            label.setHorizontalAlignment(SwingConstants.RIGHT);
            label.setFont(rowNumberFont);

            boolean entireRowSelected = isEntireRowSelected(row);
            boolean rowActive = dataTable.getSelectedColumnCount() > 0 && dataTable.isRowSelected(row);
            if (entireRowSelected) {
                label.setBackground(ROW_NUM_SELECTED_BG);
                label.setForeground(UIUtil.getLabelForeground());
            } else if (rowActive) {
                label.setBackground(ROW_NUM_ACTIVE_BG);
                label.setForeground(UIUtil.getLabelForeground());
            } else {
                label.setBackground(ROW_NUM_BG);
                label.setForeground(ROW_NUM_FG);
            }
            label.setBorder(JBUI.Borders.empty(0, 8, 0, 8));
            return label;
        }
    }

    private final class SplitHeaderRenderer implements TableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                       boolean hasFocus, int row, int column) {
            int modelCol = table.convertColumnIndexToModel(column);
            SortOrder order = getCurrentSortOrder(modelCol);
            boolean colSelected = isEntireColumnSelected(column);
            boolean colActive = isColumnActive(column);
            boolean hovered = hoveredHeaderCol == column;
            boolean showSortHint = hovered && order == SortOrder.UNSORTED;
            ResultColumnMeta meta = tableModel.getColumnMeta(modelCol);
            boolean isPk = tableModel.isPrimaryKeyColumn(modelCol);
            String tooltip = buildHeaderTooltip(meta, isPk);

            Color bg;
            if (colSelected) {
                bg = HEADER_SELECTED_BG;
            } else if (colActive) {
                bg = HEADER_ACTIVE_BG;
            } else if (hovered) {
                bg = HEADER_HOVER_BG;
            } else {
                bg = HEADER_BG;
            }

            HeaderCellPanel wrapper = new HeaderCellPanel(bg, colSelected || colActive);
            wrapper.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 0, 1, HEADER_BORDER_COLOR),
                JBUI.Borders.empty(0, 7, 0, 2)
            ));
            wrapper.setToolTipText(tooltip);

            JLabel iconLabel = new JLabel(new ColumnTypeIcon(meta, isPk));
            iconLabel.setOpaque(false);
            iconLabel.setBorder(JBUI.Borders.emptyRight(5));
            iconLabel.setToolTipText(tooltip);
            wrapper.add(iconLabel, BorderLayout.WEST);

            JLabel titleLabel = new JLabel(value != null ? String.valueOf(value) : "");
            titleLabel.setOpaque(false);
            titleLabel.setHorizontalAlignment(SwingConstants.LEADING);
            titleLabel.setFont((order != SortOrder.UNSORTED || colSelected) ? JBFont.label().asBold() : JBFont.label());
            titleLabel.setForeground(UIUtil.getLabelForeground());
            titleLabel.setToolTipText(tooltip);
            wrapper.add(titleLabel, BorderLayout.CENTER);

            JLabel sortLabel = new JLabel(new SortZoneIcon(order, showSortHint));
            sortLabel.setHorizontalAlignment(SwingConstants.CENTER);
            sortLabel.setPreferredSize(new Dimension(SORT_ZONE_WIDTH, HEADER_HEIGHT));
            sortLabel.setOpaque(false);
            sortLabel.setToolTipText(tooltip);
            wrapper.add(sortLabel, BorderLayout.EAST);
            return wrapper;
        }

        private @NotNull String buildHeaderTooltip(@NotNull ResultColumnMeta meta, boolean isPk) {
            StringBuilder sb = new StringBuilder(meta.name());
            if (!meta.typeName().isBlank()) {
                sb.append(" : ").append(meta.typeName());
            }
            if (isPk) {
                sb.append(" [PK]");
            }
            String originTbl = meta.originTableName();
            String originCol = meta.originColumnName();
            if (originTbl != null && !originTbl.isBlank()) {
                sb.append(" (").append(originTbl);
                if (originCol != null && !originCol.isBlank() && !originCol.equalsIgnoreCase(meta.name())) {
                    sb.append('.').append(originCol);
                }
                sb.append(')');
            }
            return sb.toString();
        }
    }

    private static final class HeaderCellPanel extends JPanel {
        private final boolean accentBottom;

        HeaderCellPanel(@NotNull Color bg, boolean accentBottom) {
            super(new BorderLayout());
            this.accentBottom = accentBottom;
            setOpaque(true);
            setBackground(bg);
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (accentBottom) {
                g.setColor(CELL_FOCUS_BORDER_COLOR);
                int h = JBUI.scale(2);
                g.fillRect(0, getHeight() - h, getWidth() - 1, h);
            }
        }
    }

    private static final class ColumnTypeIcon implements Icon {
        private enum Kind {
            PK, INTEGER, DECIMAL, STRING, DATE_TIME, BOOLEAN, JSON, BINARY, OTHER
        }

        private final Kind kind;

        ColumnTypeIcon(@NotNull ResultColumnMeta meta, boolean isPk) {
            this.kind = classify(meta, isPk);
        }

        private static Kind classify(@NotNull ResultColumnMeta meta, boolean isPk) {
            if (isPk) {
                return Kind.PK;
            }
            String upper = meta.typeName().toUpperCase(Locale.ROOT);
            if (upper.contains("JSON")) {
                return Kind.JSON;
            }
            if (meta.isBoolean()) {
                return Kind.BOOLEAN;
            }
            if (meta.isDateOrTime()) {
                return Kind.DATE_TIME;
            }
            if (meta.isBinary()) {
                return Kind.BINARY;
            }
            if (meta.isNumeric()) {
                if (meta.jdbcType() == Types.DECIMAL || meta.jdbcType() == Types.NUMERIC
                    || meta.jdbcType() == Types.FLOAT || meta.jdbcType() == Types.DOUBLE || meta.jdbcType() == Types.REAL
                    || upper.contains("DEC") || upper.contains("NUM") || upper.contains("FLOAT")
                    || upper.contains("DOUBLE") || upper.contains("REAL")) {
                    return Kind.DECIMAL;
                }
                return Kind.INTEGER;
            }
            if ((!meta.typeName().isBlank() || meta.jdbcType() != Types.OTHER) && meta.isStringType()) {
                return Kind.STRING;
            }
            return Kind.OTHER;
        }

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                int w = getIconWidth();
                int h = getIconHeight();

                switch (kind) {
                    case PK -> paintKeyIcon(g2, x, y, w, h);
                    case DATE_TIME -> paintClockIcon(g2, x, y, w, h);
                    case BOOLEAN -> paintBooleanIcon(g2, x, y, w, h);
                    case INTEGER -> paintBadgeText(g2, "123", ICON_INT_COLOR, x, y, w, h);
                    case DECIMAL -> paintBadgeText(g2, "1.2", ICON_DEC_COLOR, x, y, w, h);
                    case STRING -> paintBadgeText(g2, "abc", ICON_STR_COLOR, x, y, w, h);
                    case JSON -> paintBadgeText(g2, "{}", ICON_JSON_COLOR, x, y, w, h);
                    case BINARY -> paintBadgeText(g2, "01", ICON_BIN_COLOR, x, y, w, h);
                    case OTHER -> paintGenericColumnIcon(g2, x, y, w, h);
                }
            } finally {
                g2.dispose();
            }
        }

        private static void paintBadgeText(Graphics2D g2, String text, Color color, int x, int y, int w, int h) {
            g2.setColor(color);
            Font badgeFont = new Font(Font.MONOSPACED, Font.BOLD, Math.max(8, JBUI.scale(9)));
            g2.setFont(badgeFont);
            FontMetrics fm = g2.getFontMetrics();
            int tx = x + (w - fm.stringWidth(text)) / 2;
            int ty = y + (h + fm.getAscent() - fm.getDescent()) / 2;
            g2.drawString(text, tx, ty);
        }

        private static void paintKeyIcon(Graphics2D g2, int x, int y, int w, int h) {
            g2.setColor(ICON_PK_COLOR);
            g2.setStroke(new BasicStroke(Math.max(1.2f, JBUI.scale(1)), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            int cy = y + h / 2;
            int r = JBUI.scale(3);
            int bowX = x + JBUI.scale(2);
            g2.drawOval(bowX, cy - r, r * 2, r * 2);
            int shaftStart = bowX + r * 2;
            int shaftEnd = x + w - JBUI.scale(2);
            g2.drawLine(shaftStart, cy, shaftEnd, cy);
            g2.drawLine(shaftEnd - JBUI.scale(3), cy, shaftEnd - JBUI.scale(3), cy + JBUI.scale(3));
            g2.drawLine(shaftEnd, cy, shaftEnd, cy + JBUI.scale(3));
        }

        private static void paintClockIcon(Graphics2D g2, int x, int y, int w, int h) {
            g2.setColor(ICON_DATE_COLOR);
            g2.setStroke(new BasicStroke(Math.max(1.1f, JBUI.scale(1)), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            int d = Math.min(w, h) - JBUI.scale(3);
            int ox = x + (w - d) / 2;
            int oy = y + (h - d) / 2;
            g2.drawOval(ox, oy, d, d);
            int cx = ox + d / 2;
            int cy = oy + d / 2;
            g2.drawLine(cx, cy, cx, oy + JBUI.scale(2));
            g2.drawLine(cx, cy, ox + d - JBUI.scale(3), cy);
        }

        private static void paintBooleanIcon(Graphics2D g2, int x, int y, int w, int h) {
            g2.setColor(ICON_BOOL_COLOR);
            g2.setStroke(new BasicStroke(Math.max(1.1f, JBUI.scale(1)), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            int s = Math.min(w, h) - JBUI.scale(3);
            int ox = x + (w - s) / 2;
            int oy = y + (h - s) / 2;
            g2.drawRoundRect(ox, oy, s, s, JBUI.scale(2), JBUI.scale(2));
            g2.drawLine(ox + JBUI.scale(2), oy + s / 2, ox + s / 2 - 1, oy + s - JBUI.scale(3));
            g2.drawLine(ox + s / 2 - 1, oy + s - JBUI.scale(3), ox + s - JBUI.scale(2), oy + JBUI.scale(3));
        }

        private static void paintGenericColumnIcon(Graphics2D g2, int x, int y, int w, int h) {
            g2.setColor(ICON_BIN_COLOR);
            g2.setStroke(new BasicStroke(Math.max(1.0f, JBUI.scale(1))));
            int bw = JBUI.scale(10);
            int bh = JBUI.scale(10);
            int ox = x + (w - bw) / 2;
            int oy = y + (h - bh) / 2;
            g2.drawRect(ox, oy, bw, bh);
            g2.drawLine(ox, oy + JBUI.scale(3), ox + bw, oy + JBUI.scale(3));
        }

        @Override
        public int getIconWidth() {
            return TYPE_ICON_WIDTH;
        }

        @Override
        public int getIconHeight() {
            return TYPE_ICON_HEIGHT;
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
            if (order == SortOrder.UNSORTED && !showHint) {
                return;
            }
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setStroke(new BasicStroke(1.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                int cx = x + getIconWidth() / 2;
                int cy = y + getIconHeight() / 2;
                int arm = JBUI.scale(3);
                if (order == SortOrder.ASCENDING) {
                    g2.setColor(SORT_ACTIVE_COLOR);
                    g2.drawPolyline(
                        new int[]{cx - arm, cx, cx + arm},
                        new int[]{cy + 2, cy - 2, cy + 2},
                        3
                    );
                } else if (order == SortOrder.DESCENDING) {
                    g2.setColor(SORT_ACTIVE_COLOR);
                    g2.drawPolyline(
                        new int[]{cx - arm, cx, cx + arm},
                        new int[]{cy - 2, cy + 2, cy - 2},
                        3
                    );
                } else if (showHint) {
                    g2.setColor(SORT_HINT_COLOR);
                    int smallArm = Math.max(2, JBUI.scale(2));
                    g2.drawPolyline(
                        new int[]{cx - smallArm, cx, cx + smallArm},
                        new int[]{cy - 1, cy - 4, cy - 1},
                        3
                    );
                    g2.drawPolyline(
                        new int[]{cx - smallArm, cx, cx + smallArm},
                        new int[]{cy + 2, cy + 5, cy + 2},
                        3
                    );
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
        private Set<String> primaryKeyColumnsLower = Set.of();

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

            Set<String> pkCols = new HashSet<>();
            for (TableKeyInfo key : this.tableKeys) {
                if (key.primaryKey()) {
                    for (String col : key.columnNames()) {
                        if (col != null && !col.isBlank()) {
                            pkCols.add(col.toLowerCase(Locale.ROOT));
                        }
                    }
                }
            }
            this.primaryKeyColumnsLower = pkCols.isEmpty() ? Set.of() : pkCols;
            fireTableStructureChanged();
        }

        boolean isPrimaryKeyColumn(int modelCol) {
            if (primaryKeyColumnsLower.isEmpty() || modelCol < 0 || modelCol >= columns.size()) {
                return false;
            }
            String name = columns.get(modelCol);
            if (name != null && primaryKeyColumnsLower.contains(name.toLowerCase(Locale.ROOT))) {
                return true;
            }
            if (modelCol < columnOriginNames.size()) {
                String orig = columnOriginNames.get(modelCol);
                return orig != null && !orig.isBlank() && primaryKeyColumnsLower.contains(orig.toLowerCase(Locale.ROOT));
            }
            return false;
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

    private final class ResultCellRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                       boolean hasFocus, int row, int column) {
            JLabel label = (JLabel) super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            label.setOpaque(true);

            int modelCol = table.convertColumnIndexToModel(column);
            ResultColumnMeta meta = tableModel.getColumnMeta(modelCol);
            label.setHorizontalAlignment(meta.isNumeric() ? SwingConstants.RIGHT : SwingConstants.LEFT);

            if (isSelected) {
                label.setBackground(CELL_SELECTED_BG);
            } else {
                label.setBackground((row & 1) == 0 ? tableBackground : stripedBackground);
            }

            if (value == null) {
                label.setText(NULL_DISPLAY_TEXT);
                label.setFont(gridFontItalic);
                label.setForeground(isSelected ? NULL_SELECTED_FG : NULL_FG);
            } else {
                String displayText = formatSingleLineDisplay(String.valueOf(value));
                label.setText(displayText);
                label.setFont(resolveFontForText(displayText));
                label.setForeground(isSelected ? CELL_SELECTED_FG : tableForeground);
            }

            if (hasFocus) {
                label.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(CELL_FOCUS_BORDER_COLOR, 1),
                    JBUI.Borders.empty(0, CELL_HORIZONTAL_PAD - 1)
                ));
            } else {
                label.setBorder(JBUI.Borders.empty(0, CELL_HORIZONTAL_PAD));
            }
            return label;
        }
    }
}
