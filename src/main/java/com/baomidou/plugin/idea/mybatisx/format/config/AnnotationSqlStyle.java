package com.baomidou.plugin.idea.mybatisx.format.config;

import java.util.Locale;

/**
 * Formatting style for SQL inside Java Mapper statement annotations
 * ({@code @Select}, {@code @Insert}, {@code @Update}, {@code @Delete}).
 */
public enum AnnotationSqlStyle {
    PRESERVE,
    TEXT_BLOCK,
    STRING_ARRAY,
    STRING_CONCAT;

    public static AnnotationSqlStyle fromString(String value, AnnotationSqlStyle defaultValue) {
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        for (AnnotationSqlStyle style : values()) {
            if (style.name().equals(normalized)) {
                return style;
            }
        }
        throw new ConfigValidationException("mybatis.annotationSqlStyle", "Unsupported annotationSqlStyle: " + value);
    }
}
