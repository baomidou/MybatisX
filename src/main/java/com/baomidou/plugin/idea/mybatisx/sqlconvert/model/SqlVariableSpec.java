package com.baomidou.plugin.idea.mybatisx.sqlconvert.model;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Metadata for a single variable discovered in a MyBatis XML statement.
 */
public final class SqlVariableSpec {
    private final String name;
    private final SqlVariableType type;
    private final boolean required;
    private final boolean rawPlaceholder;
    private final @Nullable SqlVariableType collectionElementType;
    private final Map<String, SqlVariableType> collectionItemFields;
    private final @Nullable String jdbcTypeHint;
    private final @Nullable String javaTypeHint;

    public SqlVariableSpec(@NotNull String name,
                           @NotNull SqlVariableType type,
                           boolean required,
                           boolean rawPlaceholder,
                           @Nullable SqlVariableType collectionElementType,
                           @Nullable Map<String, SqlVariableType> collectionItemFields,
                           @Nullable String jdbcTypeHint,
                           @Nullable String javaTypeHint) {
        this.name = name;
        this.type = type;
        this.required = required;
        this.rawPlaceholder = rawPlaceholder;
        this.collectionElementType = collectionElementType;
        this.collectionItemFields = collectionItemFields == null || collectionItemFields.isEmpty()
            ? Collections.emptyMap()
            : Collections.unmodifiableMap(new LinkedHashMap<>(collectionItemFields));
        this.jdbcTypeHint = jdbcTypeHint;
        this.javaTypeHint = javaTypeHint;
    }

    public @NotNull String getName() {
        return name;
    }

    public @NotNull SqlVariableType getType() {
        return type;
    }

    public boolean isRequired() {
        return required;
    }

    public boolean isRawPlaceholder() {
        return rawPlaceholder;
    }

    public @Nullable SqlVariableType getCollectionElementType() {
        return collectionElementType;
    }

    public @NotNull Map<String, SqlVariableType> getCollectionItemFields() {
        return collectionItemFields;
    }

    public @Nullable String getJdbcTypeHint() {
        return jdbcTypeHint;
    }

    public @Nullable String getJavaTypeHint() {
        return javaTypeHint;
    }

    /**
     * Generates a friendly default value matching this variable's inferred type and structure
     * (including JSON array templates for object collections used in {@code <foreach>}).
     */
    public @NotNull String buildDefaultSampleValue() {
        if (type == SqlVariableType.COLLECTION) {
            if (!collectionItemFields.isEmpty()) {
                StringBuilder sb = new StringBuilder();
                sb.append("[{");
                int idx = 0;
                for (Map.Entry<String, SqlVariableType> entry : collectionItemFields.entrySet()) {
                    if (idx++ > 0) {
                        sb.append(", ");
                    }
                    sb.append('"').append(escapeJson(entry.getKey())).append("\": ");
                    SqlVariableType fieldType = entry.getValue();
                    String sample = fieldType.defaultSampleValue(entry.getKey());
                    if (fieldType == SqlVariableType.NUMBER || fieldType == SqlVariableType.BOOLEAN) {
                        sb.append(sample);
                    } else {
                        sb.append('"').append(escapeJson(sample)).append('"');
                    }
                }
                sb.append("}]");
                return sb.toString();
            }
            SqlVariableType elem = collectionElementType != null ? collectionElementType : SqlVariableType.STRING;
            if (elem == SqlVariableType.NUMBER) {
                return "1, 2";
            }
            if (elem == SqlVariableType.BOOLEAN) {
                return "true, false";
            }
            return "a, b";
        }
        return type.defaultSampleValue(name);
    }

    private static String escapeJson(String text) {
        return text.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
