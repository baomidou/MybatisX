package com.baomidou.plugin.idea.mybatisx.format.config;

import java.util.Locale;

/**
 * Built-in formatting preset styles.
 */
public enum StylePreset {
    STANDARD,
    COMPACT,
    ALIGNED;

    public static StylePreset fromString(String value, StylePreset defaultValue) {
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        for (StylePreset preset : values()) {
            if (preset.name().equals(normalized)) {
                return preset;
            }
        }
        throw new ConfigValidationException("style.preset", "Unsupported preset: " + value);
    }
}
