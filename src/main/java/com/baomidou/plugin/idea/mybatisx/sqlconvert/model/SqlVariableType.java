package com.baomidou.plugin.idea.mybatisx.sqlconvert.model;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Value type used to format user-provided variables into executable SQL literals
 * and convert them into Java values for MyBatis OGNL evaluation.
 */
public enum SqlVariableType {
    STRING("sqlConvert.type.STRING"),
    NUMBER("sqlConvert.type.NUMBER"),
    BOOLEAN("sqlConvert.type.BOOLEAN"),
    DATE("sqlConvert.type.DATE"),
    DATETIME("sqlConvert.type.DATETIME"),
    COLLECTION("sqlConvert.type.COLLECTION"),
    RAW("sqlConvert.type.RAW");

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter DATETIME_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final String bundleKey;

    SqlVariableType(String bundleKey) {
        this.bundleKey = bundleKey;
    }

    public @NotNull String getBundleKey() {
        return bundleKey;
    }

    public boolean isQuotedInSql() {
        return this == STRING || this == DATE || this == DATETIME;
    }

    public @NotNull String defaultSampleValue(@Nullable String varName) {
        return switch (this) {
            case NUMBER -> "1";
            case BOOLEAN -> "true";
            case DATE -> LocalDate.now().format(DATE_FMT);
            case DATETIME -> LocalDateTime.now().withNano(0).format(DATETIME_FMT);
            case COLLECTION -> "1, 2";
            case RAW -> varName != null && varName.toLowerCase(Locale.ROOT).contains("order") ? "id DESC" : "1";
            case STRING -> {
                if (varName == null || varName.isBlank()) {
                    yield "sample";
                }
                int dot = varName.lastIndexOf('.');
                String leaf = dot >= 0 && dot + 1 < varName.length() ? varName.substring(dot + 1) : varName;
                yield leaf + "_1";
            }
        };
    }

    public static @Nullable SqlVariableType fromJdbcType(@Nullable String jdbcType) {
        if (jdbcType == null || jdbcType.isBlank()) {
            return null;
        }
        String upper = jdbcType.trim().toUpperCase(Locale.ROOT);
        return switch (upper) {
            case "TINYINT", "SMALLINT", "INTEGER", "INT", "BIGINT",
                 "FLOAT", "REAL", "DOUBLE", "NUMERIC", "DECIMAL" -> NUMBER;
            case "BOOLEAN", "BIT" -> BOOLEAN;
            case "DATE" -> DATE;
            case "TIMESTAMP", "TIMESTAMP_WITH_TIMEZONE", "DATETIME", "TIME", "TIME_WITH_TIMEZONE" -> DATETIME;
            case "CHAR", "VARCHAR", "LONGVARCHAR", "NCHAR", "NVARCHAR", "LONGNVARCHAR", "CLOB", "NCLOB", "SQLXML" -> STRING;
            case "ARRAY" -> COLLECTION;
            default -> null;
        };
    }

    public static @Nullable SqlVariableType fromJavaTypeName(@Nullable String typeName) {
        if (typeName == null || typeName.isBlank()) {
            return null;
        }
        String clean = typeName.trim();
        int genericIdx = clean.indexOf('<');
        String raw = genericIdx >= 0 ? clean.substring(0, genericIdx).trim() : clean;
        if (raw.endsWith("[]")) {
            return COLLECTION;
        }
        String lower = raw.toLowerCase(Locale.ROOT);
        if (lower.equals("int") || lower.equals("long") || lower.equals("short") || lower.equals("byte")
            || lower.equals("double") || lower.equals("float")
            || lower.endsWith(".integer") || lower.endsWith(".long") || lower.endsWith(".short")
            || lower.endsWith(".byte") || lower.endsWith(".double") || lower.endsWith(".float")
            || lower.endsWith(".bigdecimal") || lower.endsWith(".biginteger") || lower.endsWith(".number")
            || lower.equals("integer") || lower.equals("bigdecimal") || lower.equals("biginteger")) {
            return NUMBER;
        }
        if (lower.equals("boolean") || lower.endsWith(".boolean")) {
            return BOOLEAN;
        }
        if (lower.endsWith(".localdate") || lower.equals("localdate") || lower.equals("java.sql.date")) {
            return DATE;
        }
        if (lower.endsWith(".localdatetime") || lower.endsWith(".instant") || lower.endsWith(".offsetdatetime")
            || lower.endsWith(".zoneddatetime") || lower.equals("java.util.date") || lower.equals("java.sql.timestamp")
            || lower.equals("localdatetime") || lower.equals("date") || lower.equals("timestamp")) {
            return DATETIME;
        }
        if (lower.endsWith(".list") || lower.endsWith(".set") || lower.endsWith(".collection")
            || lower.endsWith(".iterable") || lower.endsWith(".arraylist") || lower.endsWith(".hashset")
            || lower.equals("list") || lower.equals("set") || lower.equals("collection")) {
            return COLLECTION;
        }
        if (lower.equals("string") || lower.endsWith(".string") || lower.equals("char")
            || lower.endsWith(".character") || lower.endsWith(".charsequence") || lower.endsWith(".uuid")) {
            return STRING;
        }
        return null;
    }
}
