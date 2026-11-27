package com.baomidou.plugin.idea.mybatisx.format.config;

import java.util.Locale;

/**
 * Letter casing strategy for SQL tokens.
 */
public enum CaseOption {
    UPPER,
    LOWER,
    PRESERVE;

    public String apply(String raw) {
        if (raw == null || this == PRESERVE) {
            return raw;
        }
        return this == UPPER ? raw.toUpperCase(Locale.ROOT) : raw.toLowerCase(Locale.ROOT);
    }

    public static CaseOption fromString(String value, CaseOption defaultValue, String path) {
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        for (CaseOption option : values()) {
            if (option.name().equals(normalized)) {
                return option;
            }
        }
        throw new ConfigValidationException(path, "Unsupported case option: " + value);
    }
}
