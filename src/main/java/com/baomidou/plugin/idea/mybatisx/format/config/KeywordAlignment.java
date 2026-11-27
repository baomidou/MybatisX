package com.baomidou.plugin.idea.mybatisx.format.config;

import java.util.Locale;

/**
 * Alignment policy for major SQL clause keywords (river alignment).
 */
public enum KeywordAlignment {
    NONE,
    LEFT,
    RIGHT;

    public static KeywordAlignment fromString(String value, KeywordAlignment defaultValue) {
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        for (KeywordAlignment alignment : values()) {
            if (alignment.name().equals(normalized)) {
                return alignment;
            }
        }
        throw new ConfigValidationException("style.alignment.keywords", "Unsupported keyword alignment: " + value);
    }
}
