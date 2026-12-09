package com.baomidou.plugin.idea.mybatisx.format.config;

import java.util.Locale;

/**
 * Alignment policy for closing parentheses {@code )} across multiline parenthesized blocks
 * (subqueries, {@code IN (...)} lists, function calls, and {@code INSERT} column/{@code VALUES} tuples).
 */
public enum ParenCloseAlignment {
    /** Closing {@code )} on its own line aligned with the left edge of the line that contains the opening {@code (}. */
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