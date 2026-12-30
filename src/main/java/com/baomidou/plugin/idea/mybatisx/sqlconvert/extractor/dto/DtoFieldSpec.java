package com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.dto;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Field mapping metadata between a query result column and a target DTO field.
 */
public record DtoFieldSpec(
    @NotNull String fieldName,
    @NotNull String javaType,
    @NotNull String simpleType,
    int columnIndex,
    @NotNull String columnName,
    @Nullable String comment,
    boolean matchedExistingField,
    boolean hasSetter,
    @Nullable String setterName,
    boolean recordComponent
) {
    /**
     * Resolves the setter method name, falling back to JavaBean convention.
     */
    public @NotNull String effectiveSetterName() {
        if (setterName != null && !setterName.isBlank()) {
            return setterName;
        }
        return defaultSetterName(fieldName);
    }

    public static @NotNull String defaultSetterName(@NotNull String fieldName) {
        if (fieldName.isEmpty()) {
            return "set";
        }
        if (fieldName.length() > 1 && Character.isLowerCase(fieldName.charAt(0)) && Character.isUpperCase(fieldName.charAt(1))) {
            return "set" + fieldName;
        }
        return "set" + Character.toUpperCase(fieldName.charAt(0)) + fieldName.substring(1);
    }
}
