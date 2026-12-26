package com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Snapshot of the currently selected result set cells (in view sort order) prepared for
 * built-in and scripted extractors.
 */
public final class ResultSelectionData {

    private final List<ResultColumnMeta> columns;
    private final List<List<Object>> rows;
    private final boolean @Nullable [][] selectionMask;
    private final @Nullable String tableName;
    private final @Nullable String schemaName;
    private final @Nullable String dialectId;
    private final boolean transposed;
    private final boolean skipComputed;
    private final boolean skipGenerated;
    private final List<TableKeyInfo> tableKeys;

    public ResultSelectionData(@NotNull List<ResultColumnMeta> columns,
                               @NotNull List<List<Object>> rows,
                               boolean @Nullable [][] selectionMask,
                               @Nullable String tableName,
                               @Nullable String schemaName,
                               @Nullable String dialectId,
                               boolean transposed,
                               boolean skipComputed,
                               boolean skipGenerated) {
        this(columns, rows, selectionMask, tableName, schemaName, dialectId, transposed, skipComputed, skipGenerated, List.of());
    }

    public ResultSelectionData(@NotNull List<ResultColumnMeta> columns,
                               @NotNull List<List<Object>> rows,
                               boolean @Nullable [][] selectionMask,
                               @Nullable String tableName,
                               @Nullable String schemaName,
                               @Nullable String dialectId,
                               boolean transposed,
                               boolean skipComputed,
                               boolean skipGenerated,
                               @NotNull List<TableKeyInfo> tableKeys) {
        this.columns = List.copyOf(columns);
        List<List<Object>> copiedRows = new ArrayList<>(rows.size());
        for (List<Object> row : rows) {
            copiedRows.add(new ArrayList<>(row));
        }
        this.rows = copiedRows;
        this.selectionMask = selectionMask;
        this.tableName = tableName;
        this.schemaName = schemaName;
        this.dialectId = dialectId;
        this.transposed = transposed;
        this.skipComputed = skipComputed;
        this.skipGenerated = skipGenerated;
        this.tableKeys = List.copyOf(tableKeys);
    }

    public @NotNull List<ResultColumnMeta> getColumns() {
        return columns;
    }

    public @NotNull List<List<Object>> getRows() {
        return rows;
    }

    public int getRowCount() {
        return rows.size();
    }

    public int getColumnCount() {
        return columns.size();
    }

    public boolean isEmpty() {
        return columns.isEmpty() || rows.isEmpty();
    }

    public boolean isCellSelected(int rowIdx, int colIdx) {
        if (selectionMask == null) {
            return true;
        }
        if (rowIdx < 0 || rowIdx >= selectionMask.length) {
            return false;
        }
        boolean[] maskRow = selectionMask[rowIdx];
        return colIdx >= 0 && colIdx < maskRow.length && maskRow[colIdx];
    }

    public @Nullable Object getValueAt(int rowIdx, int colIdx) {
        if (rowIdx < 0 || rowIdx >= rows.size()) {
            return null;
        }
        List<Object> row = rows.get(rowIdx);
        return colIdx >= 0 && colIdx < row.size() ? row.get(colIdx) : null;
    }

    public @Nullable String getTableName() {
        return tableName;
    }

    public @NotNull String getEffectiveTableName() {
        return (tableName == null || tableName.isBlank()) ? "MY_TABLE" : tableName.trim();
    }

    public @Nullable String getSchemaName() {
        return schemaName;
    }

    public @Nullable String getDialectId() {
        return dialectId;
    }

    public boolean isTransposed() {
        return transposed;
    }

    public boolean isSkipComputed() {
        return skipComputed;
    }

    public boolean isSkipGenerated() {
        return skipGenerated;
    }

    public @NotNull List<TableKeyInfo> getTableKeys() {
        return tableKeys;
    }

    /**
     * Returns a copy with computed/generated columns excluded when the corresponding flags are set.
     */
    public @NotNull ResultSelectionData filtered() {
        if (!skipComputed && !skipGenerated) {
            return this;
        }
        List<Integer> keptIndices = new ArrayList<>(columns.size());
        List<ResultColumnMeta> keptCols = new ArrayList<>(columns.size());
        for (int i = 0; i < columns.size(); i++) {
            ResultColumnMeta col = columns.get(i);
            if (skipComputed && col.computed()) {
                continue;
            }
            if (skipGenerated && col.generated()) {
                continue;
            }
            keptIndices.add(i);
            keptCols.add(col);
        }
        if (keptIndices.size() == columns.size()) {
            return this;
        }
        List<List<Object>> keptRows = new ArrayList<>(rows.size());
        boolean[][] keptMask = selectionMask == null ? null : new boolean[rows.size()][keptIndices.size()];
        for (int r = 0; r < rows.size(); r++) {
            List<Object> srcRow = rows.get(r);
            List<Object> dstRow = new ArrayList<>(keptIndices.size());
            for (int c = 0; c < keptIndices.size(); c++) {
                int srcCol = keptIndices.get(c);
                dstRow.add(srcCol < srcRow.size() ? srcRow.get(srcCol) : null);
                if (keptMask != null) {
                    keptMask[r][c] = isCellSelected(r, srcCol);
                }
            }
            keptRows.add(dstRow);
        }
        return new ResultSelectionData(
            keptCols, keptRows, keptMask,
            tableName, schemaName, dialectId,
            transposed, false, false, tableKeys
        );
    }
}
