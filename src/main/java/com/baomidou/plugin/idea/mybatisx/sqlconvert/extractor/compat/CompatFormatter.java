package com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.compat;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.ResultColumnMeta;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigDecimal;

/**
 * DataGrip-compatible {@code FORMATTER} object exposed to extractor scripts.
 */
public class CompatFormatter {

    public @NotNull String format(@Nullable CompatRow row, @Nullable Object col) {
        if (row == null) {
            return "";
        }
        return formatValue(row.value(col), col);
    }

    public @NotNull String format(@Nullable CompatRow row, @Nullable Object col, @Nullable Object mode) {
        return format(row, col);
    }

    public @NotNull String formatValue(@Nullable Object value, @Nullable Object col) {
        if (value == null) {
            return "null";
        }
        if (value instanceof BigDecimal bd) {
            return bd.toPlainString();
        }
        if (value instanceof byte[] bytes) {
            return toHex(bytes);
        }
        return String.valueOf(value);
    }

    public @NotNull String formatValue(@Nullable Object value, @Nullable Object col, @Nullable Object mode) {
        return formatValue(value, col);
    }

    public boolean isStringLiteral(@Nullable CompatRow row, @Nullable Object col) {
        return row != null && isStringLiteral(row.value(col), col);
    }

    public boolean isStringLiteral(@Nullable Object value, @Nullable Object col) {
        if (value instanceof CompatRow row) {
            return isStringLiteral(row.value(col), col);
        }
        if (value == null || value instanceof Number || value instanceof Boolean) {
            return false;
        }
        if (col instanceof CompatColumn compatCol) {
            ResultColumnMeta meta = compatCol.getMeta();
            return meta.isStringType();
        }
        return true;
    }

    public @NotNull String getTypeName(@Nullable CompatRow row, @Nullable Object col) {
        return getTypeName(row != null ? row.value(col) : null, col);
    }

    public @NotNull String getTypeName(@Nullable Object value, @Nullable Object col) {
        if (value instanceof CompatRow row) {
            return getTypeName(row.value(col), col);
        }
        if (col instanceof CompatColumn compatCol && !compatCol.dataType().isBlank()) {
            return compatCol.dataType();
        }
        if (value == null) {
            return "NULL";
        }
        return value.getClass().getSimpleName();
    }

    private static @NotNull String toHex(byte[] bytes) {
        int limit = Math.min(bytes.length, 64);
        StringBuilder sb = new StringBuilder(limit * 2 + 2);
        sb.append("0x");
        for (int i = 0; i < limit; i++) {
            sb.append(String.format("%02X", bytes[i]));
        }
        if (bytes.length > limit) {
            sb.append("...");
        }
        return sb.toString();
    }
}
