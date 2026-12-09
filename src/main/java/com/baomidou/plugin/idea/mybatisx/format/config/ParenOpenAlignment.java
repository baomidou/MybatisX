package com.baomidou.plugin.idea.mybatisx.format.config;

import java.util.Locale;

/**
 * Alignment policy for content following an opening parenthesis {@code (}
 * across all wrapped or multiline SQL constructs (subqueries, function calls,
 * {@code IN (...)} lists, boolean/expression groups, window specs, and non-{@code FORCE_NEWLINE}
 * {@code INSERT}/{@code VALUES} tuples).
 */
public enum ParenOpenAlignment {
    /** Continue writing content immediately after {@code (} and align subsequent lines with that column. */
    AFTER_OPENING,
    /** Break onto a new line after {@code (} and indent relative to the {@code (} column. */
    NEWLINE_INDENT,
    /** Break onto a new line after {@code (} and indent relative to the start of the line containing {@code (}. */
    LINE_START_INDENT;

    public static ParenOpenAlignment fromString(String value, ParenOpenAlignment defaultValue) {
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        for (ParenOpenAlignment alignment : values()) {
            if (alignment.name().equals(normalized)) {
                return alignment;
            }
        }
        throw new ConfigValidationException("style.alignment.parenOpen", "Unsupported paren open alignment: " + value);
    }
}
