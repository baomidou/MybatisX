package com.baomidou.plugin.idea.mybatisx.format.config;

import java.util.Locale;

/**
 * Controls indentation of SQL/child content inside MyBatis dynamic tags.
 */
public enum DynamicTagBodyIndent {
    /**
     * Indent body content one level inside the enclosing dynamic tag (default).
     */
    INDENT,
    /**
     * Align body content at the same column as the enclosing dynamic tag.
     */
    ALIGN;

    public static DynamicTagBodyIndent fromString(String value, DynamicTagBodyIndent defaultValue, String keyPath) {
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        for (DynamicTagBodyIndent option : values()) {
            if (option.name().equals(normalized)) {
                return option;
            }
        }
        throw new ConfigValidationException(keyPath, "Unsupported dynamic tag body indent: " + value);
    }
}
