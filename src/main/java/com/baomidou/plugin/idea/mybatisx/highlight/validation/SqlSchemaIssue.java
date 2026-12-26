package com.baomidou.plugin.idea.mybatisx.highlight.validation;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Represents a single semantic table, qualifier/alias, or column validation issue mapped back
 * to the original SQL / MyBatis XML source text.
 */
public record SqlSchemaIssue(
    @NotNull Kind kind,
    int startOffset,
    int endOffset,
    int line,
    int column,
    @NotNull String symbol,
    @Nullable String qualifier,
    @Nullable String tableName,
    @Nullable String suggestion
) {

    public enum Kind {
        UNKNOWN_TABLE,
        UNKNOWN_QUALIFIER,
        UNKNOWN_COLUMN
    }

    public @NotNull String defaultMessage() {
        StringBuilder sb = new StringBuilder();
        switch (kind) {
            case UNKNOWN_TABLE -> {
                if (qualifier != null && !qualifier.isBlank()) {
                    sb.append("Unknown table '").append(qualifier).append('.').append(symbol).append('\'');
                } else {
                    sb.append("Unknown table '").append(symbol).append('\'');
                }
            }
            case UNKNOWN_QUALIFIER -> sb.append("Unknown table or alias '").append(symbol).append('\'');
            case UNKNOWN_COLUMN -> {
                sb.append("Unknown column '").append(symbol).append('\'');
                if (tableName != null && !tableName.isBlank()) {
                    sb.append(" in table '").append(tableName).append('\'');
                } else if (qualifier != null && !qualifier.isBlank()) {
                    sb.append(" in '").append(qualifier).append('\'');
                }
            }
        }
        if (suggestion != null && !suggestion.isBlank()) {
            sb.append("; did you mean '").append(suggestion).append("'?");
        }
        return sb.toString();
    }

    public @NotNull SqlSyntaxError toSyntaxError() {
        return new SqlSyntaxError(startOffset, endOffset, line, column, defaultMessage());
    }
}
