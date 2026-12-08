package com.baomidou.plugin.idea.mybatisx.format.config;

import java.util.Locale;

/**
 * Alignment policy for closing parentheses of multiline subqueries (and INSERT forced-newline tuples).
 */
public enum ParenCloseAlignment {
    /** Closing {@code )} on its own line aligned with the current block indent (subquery clause indent for subqueries, outer clause indent for INSERT tuples). */
    LINE_START,
    /** Closing {@code )} aligned vertically with the opening {@code (}. */
    WITH_OPENING;

    public static ParenCloseAlignment fromString(String value, ParenCloseAlignment defaultValue) {
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        for (ParenCloseAlignment alignment : values()) {
            if (alignment.name().equals(normalized)) {
                return alignment;
            }
        }
        throw new ConfigValidationException("style.alignment.parenClose", "Unsupported paren close alignment: " + value);
    }
}