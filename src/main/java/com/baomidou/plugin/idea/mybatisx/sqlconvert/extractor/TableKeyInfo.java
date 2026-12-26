package com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor;

import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * Primary key or unique index metadata for a query result table, used to drive
 * cascading key selection in the {@code SQL Updates} extractor.
 */
public record TableKeyInfo(
    @NotNull String name,
    boolean primaryKey,
    @NotNull List<String> columnNames
) {
    public static final String TOKEN_AUTO = "AUTO";
    public static final String TOKEN_PRIMARY_KEY = "PK";
    public static final String TOKEN_INDEX_PREFIX = "IDX:";

    public TableKeyInfo {
        columnNames = List.copyOf(columnNames);
    }

    public @NotNull String selectionToken() {
        return primaryKey ? TOKEN_PRIMARY_KEY : TOKEN_INDEX_PREFIX + name;
    }

    public @NotNull String columnSignature() {
        return columnNames.stream()
            .map(c -> c.toLowerCase(Locale.ROOT))
            .collect(Collectors.joining("\u0000"));
    }

    public @NotNull String joinedColumns() {
        return String.join(", ", columnNames);
    }

    public static boolean isAutoToken(@org.jetbrains.annotations.Nullable String token) {
        return token == null || token.isBlank() || TOKEN_AUTO.equalsIgnoreCase(token.trim());
    }

    public static boolean isPrimaryKeyToken(@org.jetbrains.annotations.Nullable String token) {
        return token != null && TOKEN_PRIMARY_KEY.equalsIgnoreCase(token.trim());
    }
}
