package com.baomidou.plugin.idea.mybatisx.format.config;

import java.util.Locale;

/**
 * Line-breaking policy for SELECT projection columns.
 */
public enum SelectColumnsMode {
    ALWAYS,
    NEVER,
    AUTO;

    public static SelectColumnsMode fromString(String value, SelectColumnsMode defaultValue) {
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        for (SelectColumnsMode mode : values()) {
            if (mode.name().equals(normalized)) {
                return mode;
            }
        }
        throw new ConfigValidationException("style.newlines.selectColumns", "Unsupported selectColumns mode: " + value);
    }
}
