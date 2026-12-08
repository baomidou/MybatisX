package com.baomidou.plugin.idea.mybatisx.format.config;

import java.util.Locale;

/**
 * Width determination policy for wrapping INSERT column/value lists.
 * <ul>
 *     <li>{@link #ADAPTIVE}: dynamically uses the active editor viewport width in columns (falling back to {@code insertMaxLineLength} when no UI editor is available).</li>
 *     <li>{@link #FIXED}: always wraps INSERT statements at the configured fixed {@code insertMaxLineLength}.</li>
 *     <li>{@link #FORCE_NEWLINE}: forces each column/value onto its own line with parenthesis-aligned leading commas.</li>
 * </ul>
 */
public enum InsertWidthMode {
    ADAPTIVE,
    FIXED,
    FORCE_NEWLINE;

    public static InsertWidthMode fromString(String value, InsertWidthMode defaultValue) {
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        for (InsertWidthMode mode : values()) {
            if (mode.name().equals(normalized)) {
                return mode;
            }
        }
        throw new ConfigValidationException("style.newlines.insertWidthMode", "Unsupported insertWidthMode: " + value);
    }
}
