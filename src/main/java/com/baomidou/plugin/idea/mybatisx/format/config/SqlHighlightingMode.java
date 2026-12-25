package com.baomidou.plugin.idea.mybatisx.format.config;

import java.util.Locale;

/**
 * Controls when MyBatisX's built-in {@code MyBatisXSql} syntax highlighting and injection are active.
 */
public enum SqlHighlightingMode {
    /**
     * Automatically activates only when no external {@code SQL} language plugin is present (e.g. IntelliJ Community).
     */
    AUTO,
    /**
     * Always uses MyBatisX built-in SQL highlighting regardless of external SQL plugins.
     */
    ALWAYS,
    /**
     * Disables MyBatisX built-in SQL highlighting and injection.
     */
    DISABLED;

    public static SqlHighlightingMode fromString(String raw) {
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
