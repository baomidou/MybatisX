package com.baomidou.plugin.idea.mybatisx.format.config;

import java.util.Locale;

/**
 * Placement of logical operators (AND/OR) across line breaks.
 */
public enum OperatorPosition {
    BEFORE,
    AFTER;

    public static OperatorPosition fromString(String value, OperatorPosition defaultValue) {
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        for (OperatorPosition pos : values()) {
            if (pos.name().equals(normalized)) {
                return pos;
            }
        }
        throw new ConfigValidationException("style.newlines.logicalOperator", "Unsupported logicalOperator: " + value);
    }
}
