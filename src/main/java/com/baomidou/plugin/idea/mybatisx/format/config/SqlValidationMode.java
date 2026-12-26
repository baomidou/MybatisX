package com.baomidou.plugin.idea.mybatisx.format.config;

import java.util.Locale;

/**
 * Controls when MyBatisX's built-in Druid SQL syntax validation is active.
 */
public enum SqlValidationMode {
    /**
     * Automatically activates only when no external {@code SQL} language plugin is present
     * (e.g. IntelliJ IDEA Community Edition / Free Mode), avoiding duplicate error markers in Ultimate.
     */
    AUTO,
    /**
     * Always runs MyBatisX Druid SQL syntax validation regardless of external SQL plugins.
     */
    ALWAYS,
    /**
     * Disables MyBatisX Druid SQL syntax validation.
     */
    DISABLED;

    public static SqlValidationMode fromString(String raw) {
        if (raw == null || raw.isBlank()) {
            return AUTO;
        }
        try {
            return valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return AUTO;
        }
    }
}
