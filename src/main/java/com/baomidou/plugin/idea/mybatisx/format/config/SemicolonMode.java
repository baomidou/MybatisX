package com.baomidou.plugin.idea.mybatisx.format.config;

import java.util.Locale;

/**
 * Trailing semicolon handling mode.
 */
public enum SemicolonMode {
    PRESERVE,
    ALWAYS,
    NEVER;

    public static SemicolonMode fromString(String value, SemicolonMode defaultValue) {
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        for (SemicolonMode mode : values()) {
            if (mode.name().equals(normalized)) {
                return mode;
            }
        }
        throw new ConfigValidationException("style.semicolon", "Unsupported semicolon mode: " + value);
    }
}
