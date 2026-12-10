package com.baomidou.plugin.idea.mybatisx.format.config;

import java.util.Locale;

/**
 * Width determination policy for wrapping SELECT projection columns and INSERT column/value lists
 * when {@code selectColumns} / {@code insertColumns} is {@code AUTO}.
 * <ul>
 *     <li>{@link #ADAPTIVE}: dynamically uses the active editor viewport width in columns (falling back to {@code maxLineLength} when no UI editor is available).</li>
 *     <li>{@link #FIXED}: always wraps at the configured fixed {@code selectMaxLineLength} / {@code insertMaxLineLength}.</li>
 * </ul>
 */
public enum InsertWidthMode {
    ADAPTIVE,
    FIXED;

    public static InsertWidthMode fromString(String value, InsertWidthMode defaultValue) {
        return fromString(value, defaultValue, "style.newlines.insertWidthMode");
    }

    public static InsertWidthMode fromString(String value, InsertWidthMode defaultValue, String path) {
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        for (InsertWidthMode mode : values()) {
            if (mode.name().equals(normalized)) {
                return mode;
            }
        }
        throw new ConfigValidationException(path, "Unsupported width mode: " + value);
    }
}
