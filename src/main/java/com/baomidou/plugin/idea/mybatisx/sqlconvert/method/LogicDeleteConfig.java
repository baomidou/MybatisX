package com.baomidou.plugin.idea.mybatisx.sqlconvert.method;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * Pure immutable snapshot of logical-delete metadata resolved for a MyBatis-Plus entity,
 * combined with user-configured fallback defaults.
 */
public record LogicDeleteConfig(
    boolean detected,
    @Nullable String detectedColumn,
    @Nullable String detectedNotDeletedLiteral,
    @Nullable String detectedDeletedLiteral,
    @Nullable String detectedSource,
    @NotNull String fallbackColumn,
    @NotNull String fallbackNotDeletedLiteral,
    @NotNull String fallbackDeletedLiteral
) {

    public static final String DEFAULT_COLUMN = "deleted";
    public static final String DEFAULT_NOT_DELETED = "0";
    public static final String DEFAULT_DELETED = "1";

    public record EffectiveLogicDelete(
        boolean enabled,
        @NotNull String column,
        @NotNull String notDeletedLiteral,
        @NotNull String deletedLiteral,
        boolean usingFallback,
        @Nullable String sourceDescription
    ) {
        public @NotNull String buildNotDeletedCondition() {
            if ("null".equalsIgnoreCase(notDeletedLiteral.trim())) {
                return column + " IS NULL";
            }
            return column + " = " + notDeletedLiteral;
        }

        public @NotNull String buildDeletedAssignment() {
            return column + " = " + deletedLiteral;
        }
    }

    public static @NotNull LogicDeleteConfig none(@Nullable String fallbackColumn,
                                                  @Nullable String fallbackNotDeleted,
                                                  @Nullable String fallbackDeleted) {
        return new LogicDeleteConfig(
            false,
            null,
            null,
            null,
            null,
            normalizeColumn(fallbackColumn),
            formatSqlLiteral(fallbackNotDeleted, DEFAULT_NOT_DELETED),
            formatSqlLiteral(fallbackDeleted, DEFAULT_DELETED)
        );
    }

    public static @NotNull LogicDeleteConfig detected(@NotNull String column,
                                                      @Nullable String notDeletedRaw,
                                                      @Nullable String deletedRaw,
                                                      @Nullable String source,
                                                      @Nullable String fallbackColumn,
                                                      @Nullable String fallbackNotDeleted,
                                                      @Nullable String fallbackDeleted) {
        String normFallbackNotDel = formatSqlLiteral(fallbackNotDeleted, DEFAULT_NOT_DELETED);
        String normFallbackDel = formatSqlLiteral(fallbackDeleted, DEFAULT_DELETED);
        return new LogicDeleteConfig(
            true,
            normalizeColumn(column),
            formatSqlLiteral(notDeletedRaw, normFallbackNotDel),
            formatSqlLiteral(deletedRaw, normFallbackDel),
            source,
            normalizeColumn(fallbackColumn),
            normFallbackNotDel,
            normFallbackDel
        );
    }

    public @NotNull EffectiveLogicDelete resolve(@NotNull LogicDeleteMode mode) {
        if (mode == LogicDeleteMode.PHYSICAL) {
            String col = detected && detectedColumn != null ? detectedColumn : fallbackColumn;
            String notDel = detected && detectedNotDeletedLiteral != null ? detectedNotDeletedLiteral : fallbackNotDeletedLiteral;
            String del = detected && detectedDeletedLiteral != null ? detectedDeletedLiteral : fallbackDeletedLiteral;
            return new EffectiveLogicDelete(false, col, notDel, del, !detected, detectedSource);
        }
        if (mode == LogicDeleteMode.AUTO) {
            if (!detected || detectedColumn == null || detectedColumn.isBlank()) {
                return new EffectiveLogicDelete(false, fallbackColumn, fallbackNotDeletedLiteral, fallbackDeletedLiteral, true, null);
            }
            return new EffectiveLogicDelete(
                true,
                detectedColumn,
                detectedNotDeletedLiteral != null ? detectedNotDeletedLiteral : fallbackNotDeletedLiteral,
                detectedDeletedLiteral != null ? detectedDeletedLiteral : fallbackDeletedLiteral,
                false,
                detectedSource
            );
        }
        // LogicDeleteMode.LOGIC_DELETE: force logical delete using detected config or fallback defaults
        if (detected && detectedColumn != null && !detectedColumn.isBlank()) {
            return new EffectiveLogicDelete(
                true,
                detectedColumn,
                detectedNotDeletedLiteral != null ? detectedNotDeletedLiteral : fallbackNotDeletedLiteral,
                detectedDeletedLiteral != null ? detectedDeletedLiteral : fallbackDeletedLiteral,
                false,
                detectedSource
            );
        }
        return new EffectiveLogicDelete(
            true,
            fallbackColumn,
            fallbackNotDeletedLiteral,
            fallbackDeletedLiteral,
            true,
            null
        );
    }

    public static @NotNull String normalizeColumn(@Nullable String column) {
        if (column == null || column.isBlank()) {
            return DEFAULT_COLUMN;
        }
        return column.trim();
    }

    /**
     * Converts a raw MyBatis-Plus logic-delete value string (e.g. {@code "0"}, {@code "1"},
     * {@code "null"}, {@code "b'0'"}, {@code "false"}, {@code "'N'"}, {@code "N"}, {@code "now()"})
     * into a safe SQL literal expression.
     */
    public static @NotNull String formatSqlLiteral(@Nullable String rawValue, @NotNull String defaultLiteral) {
        if (rawValue == null || rawValue.isBlank()) {
            return defaultLiteral;
        }
        String trimmed = rawValue.trim();
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if ("null".equals(lower)) {
            return "NULL";
        }
        if ("true".equals(lower) || "false".equals(lower)) {
            return lower;
        }
        if (trimmed.matches("[-+]?\\d+(\\.\\d+)?")) {
            return trimmed;
        }
        // Already single-quoted, bit literal b'0'/B'1', or SQL function call like now()
        if ((trimmed.startsWith("'") && trimmed.endsWith("'") && trimmed.length() >= 2)
            || trimmed.matches("[bBxX]'[0-9a-fA-F]+'")) {
            return trimmed;
        }
        if (trimmed.matches("[A-Za-z_][A-Za-z0-9_]*\\s*\\(.*\\)")) {
            return trimmed;
        }
        return "'" + trimmed.replace("'", "''") + "'";
    }
}
