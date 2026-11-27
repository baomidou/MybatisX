package com.baomidou.plugin.idea.mybatisx.format.config;

import java.util.Locale;

/**
 * Comma placement policy in multi-line column or expression lists.
 */
public enum CommaPosition {
    AFTER,
    BEFORE;

    public static CommaPosition fromString(String value, CommaPosition defaultValue) {
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        for (CommaPosition pos : values()) {
            if (pos.name().equals(normalized)) {
                return pos;
            }
        }
        throw new ConfigValidationException("style.newlines.commaPosition", "Unsupported commaPosition: " + value);
    }
}
