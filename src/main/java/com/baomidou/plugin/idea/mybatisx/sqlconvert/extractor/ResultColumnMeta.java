package com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.sql.Types;
import java.util.Locale;

/**
 * Metadata for a single result set column passed into built-in and scripted extractors.
 */
public record ResultColumnMeta(
    int columnIndex,
    @NotNull String name,
    @NotNull String typeName,
    int jdbcType,
    @Nullable String tableName,
    boolean computed,
    boolean generated,
    @Nullable String originSchemaName,
    @Nullable String originTableName,
    @Nullable String originColumnName
) {
    public ResultColumnMeta(int columnIndex,
                            @NotNull String name,
                            @NotNull String typeName,
                            int jdbcType,
                            @Nullable String tableName,
                            boolean computed,
                            boolean generated) {
        this(columnIndex, name, typeName, jdbcType, tableName, computed, generated, null, tableName, null);
    }

    public @NotNull ResultColumnMeta withName(@NotNull String newName) {
        return new ResultColumnMeta(
            columnIndex,
            newName,
            typeName,
            jdbcType,
            tableName,
            computed,
            generated,
            originSchemaName,
            originTableName,
            originColumnName
        );
    }
    public boolean isNumeric() {
        return switch (jdbcType) {
            case Types.TINYINT, Types.SMALLINT, Types.INTEGER, Types.BIGINT,
                 Types.FLOAT, Types.REAL, Types.DOUBLE, Types.NUMERIC, Types.DECIMAL -> true;
            default -> {
                String upper = typeName.toUpperCase(Locale.ROOT);
                yield upper.contains("INT")
                    || upper.contains("DECIMAL")
                    || upper.contains("NUMERIC")
                    || upper.contains("FLOAT")
                    || upper.contains("DOUBLE")
                    || upper.contains("REAL")
                    || upper.contains("NUMBER");
            }
        };
    }

    public boolean isBoolean() {
        if (jdbcType == Types.BOOLEAN || jdbcType == Types.BIT) {
            return true;
        }
        String upper = typeName.toUpperCase(Locale.ROOT);
        return upper.equals("BOOLEAN") || upper.equals("BOOL");
    }

    public boolean isBinary() {
        return switch (jdbcType) {
            case Types.BINARY, Types.VARBINARY, Types.LONGVARBINARY, Types.BLOB -> true;
            default -> {
                String upper = typeName.toUpperCase(Locale.ROOT);
                yield upper.contains("BLOB") || upper.contains("BINARY") || upper.equals("BYTEA");
            }
        };
    }

    public boolean isStringType() {
        return !isNumeric() && !isBoolean() && !isBinary();
    }

    public boolean isDateOrTime() {
        return switch (jdbcType) {
            case Types.DATE, Types.TIME, Types.TIMESTAMP, Types.TIME_WITH_TIMEZONE, Types.TIMESTAMP_WITH_TIMEZONE -> true;
            default -> {
                String upper = typeName.toUpperCase(Locale.ROOT);
                yield upper.contains("DATE") || upper.contains("TIME") || upper.contains("YEAR");
            }
        };
    }
}
