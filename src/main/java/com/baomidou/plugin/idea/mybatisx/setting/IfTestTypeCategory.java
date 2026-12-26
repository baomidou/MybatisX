package com.baomidou.plugin.idea.mybatisx.setting;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Java parameter type categories used to choose the default OGNL null/empty check expression
 * in {@code <if test="...">} and {@code <when test="...">} smart completion.
 */
public enum IfTestTypeCategory {
    STRING,
    COLLECTION,
    ARRAY,
    MAP,
    OTHER;

    public static @NotNull IfTestTypeCategory fromCode(@Nullable String code) {
        if (code == null || code.isBlank()) {
            return OTHER;
        }
        String normalized = code.trim();
        for (IfTestTypeCategory category : values()) {
            if (category.name().equalsIgnoreCase(normalized)) {
                return category;
            }
        }
        return OTHER;
    }

    public @NotNull String defaultExpressionTemplate() {
        return switch (this) {
            case STRING -> "${param} != null and ${param} != ''";
            case COLLECTION -> "${param} != null and !${param}.isEmpty()";
            case ARRAY -> "${param} != null and ${param}.length > 0";
            case MAP -> "${param} != null and !${param}.isEmpty()";
            case OTHER -> "${param} != null";
        };
    }
}
