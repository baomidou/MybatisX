package com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.compat;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;

/**
 * DataGrip-compatible row object passed inside {@code ROWS}.
 */
public class CompatRow {

    private final int rowNumber;
    private final boolean first;
    private final boolean last;
    private final List<Object> values;
    private final Map<String, Integer> columnIndexByName;
    private final boolean @Nullable [] selectedMask;

    public CompatRow(int rowNumber,
                     boolean first,
                     boolean last,
                     @NotNull List<Object> values,
                     @NotNull Map<String, Integer> columnIndexByName,
                     boolean @Nullable [] selectedMask) {
        this.rowNumber = rowNumber;
        this.first = first;
        this.last = last;
        this.values = values;
        this.columnIndexByName = columnIndexByName;
        this.selectedMask = selectedMask;
    }

    public int rowNumber() {
        return rowNumber;
    }

    public int getRowNumber() {
        return rowNumber;
    }

    public boolean first() {
        return first;
    }

    public boolean isFirst() {
        return first;
    }

    public boolean last() {
        return last;
    }

    public boolean isLast() {
        return last;
    }

    public @Nullable Object value(@Nullable Object col) {
        int idx = resolveColumnIndex(col);
        if (idx < 0 || idx >= values.size()) {
            return null;
        }
        if (selectedMask != null && (idx >= selectedMask.length || !selectedMask[idx])) {
            return null;
        }
        return values.get(idx);
    }

    public @Nullable Object getValue(@Nullable Object col) {
        return value(col);
    }

    public @NotNull List<Object> data() {
        return values;
    }

    public @Nullable Object data(@Nullable Object col) {
        return value(col);
    }

    public boolean hasValue(@Nullable Object col) {
        int idx = resolveColumnIndex(col);
        if (idx < 0 || idx >= values.size()) {
            return false;
        }
        if (selectedMask != null && (idx >= selectedMask.length || !selectedMask[idx])) {
            return false;
        }
        return true;
    }

    public @NotNull List<Object> getValues() {
        return values;
    }

    private int resolveColumnIndex(@Nullable Object col) {
        if (col instanceof CompatColumn compatCol) {
            return compatCol.getIndex();
        }
        if (col instanceof Number num) {
            return num.intValue();
        }
        if (col instanceof String name) {
            Integer idx = columnIndexByName.get(name);
            return idx != null ? idx : -1;
        }
        return -1;
    }
}
