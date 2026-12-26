package com.baomidou.plugin.idea.mybatisx.setting;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * Strategy for naming Excel header columns when exporting SQL query results.
 */
public enum ExcelExportHeaderMode {

    /**
     * Default: keep the original SQL result column label (column name or {@code AS} alias).
     */
    ORIGINAL_NAME("settings.excelExport.headerMode.originalName"),

    /**
     * Trace non-computed columns back to their source table &amp; column and use database column comments.
     */
    COLUMN_COMMENT("settings.excelExport.headerMode.columnComment");

    private final String bundleKey;

    ExcelExportHeaderMode(@NotNull String bundleKey) {
        this.bundleKey = bundleKey;
    }

    public @NotNull String getBundleKey() {
        return bundleKey;
    }

    public static @NotNull ExcelExportHeaderMode fromCode(@Nullable String code) {
        if (code == null || code.isBlank()) {
            return ORIGINAL_NAME;
        }
        String normalized = code.trim().toUpperCase(Locale.ROOT);
        for (ExcelExportHeaderMode value : values()) {
            if (value.name().equals(normalized)) {
                return value;
            }
        }
        return ORIGINAL_NAME;
    }
}
