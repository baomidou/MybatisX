package com.baomidou.plugin.idea.mybatisx.setting;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * Default export scope triggered by clicking the primary Excel export button
 * in the XML-to-SQL dialog (also determines the primary button label).
 */
public enum ExcelExportDefaultScope {

    /**
     * Default: export all query results.
     */
    ALL("sqlConvert.button.exportExcelAllShort", "settings.excelExport.defaultScope.all"),

    /**
     * Export currently selected cells in the result grid.
     */
    SELECTED("sqlConvert.button.exportExcelSelectedShort", "settings.excelExport.defaultScope.selected");

    private final String buttonBundleKey;
    private final String settingBundleKey;

    ExcelExportDefaultScope(@NotNull String buttonBundleKey, @NotNull String settingBundleKey) {
        this.buttonBundleKey = buttonBundleKey;
        this.settingBundleKey = settingBundleKey;
    }

    public @NotNull String getButtonBundleKey() {
        return buttonBundleKey;
    }

    public @NotNull String getSettingBundleKey() {
        return settingBundleKey;
    }

    public static @NotNull ExcelExportDefaultScope fromCode(@Nullable String code) {
        if (code == null || code.isBlank()) {
            return ALL;
        }
        String normalized = code.trim().toUpperCase(Locale.ROOT);
        for (ExcelExportDefaultScope value : values()) {
            if (value.name().equals(normalized)) {
                return value;
            }
        }
        return ALL;
    }
}
