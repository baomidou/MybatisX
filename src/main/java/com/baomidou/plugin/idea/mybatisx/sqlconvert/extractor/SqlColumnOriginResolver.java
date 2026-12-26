package com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor;

import com.baomidou.plugin.idea.mybatisx.highlight.validation.druid.DruidEngineManager;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;

/**
 * Facade tracing each non-computed column in a SQL {@code SELECT} result set back to its original
 * physical database {@code (schema, table, column)} via the active
 * {@link com.baomidou.plugin.idea.mybatisx.highlight.validation.druid.DruidEngine} (bundled Druid
 * by default, or a user-configured external Druid JAR loaded in an isolated classloader).
 * <p>
 * IMPORTANT: Contains ZERO {@code com.intellij.database.*} or {@code com.alibaba.druid.*} imports.
 */
public final class SqlColumnOriginResolver {

    private SqlColumnOriginResolver() {
    }

    public record TableRef(@Nullable String schemaName, @NotNull String tableName) {
        public @NotNull String normalizedKey() {
            String s = schemaName == null ? "" : schemaName.trim().toLowerCase(Locale.ROOT);
            return s + "|" + tableName.trim().toLowerCase(Locale.ROOT);
        }
    }

    /**
     * Raw per-column signals reported by JDBC {@code ResultSetMetaData} (or {@link ResultColumnMeta}).
     */
    public record JdbcColumnSignal(
        @NotNull String label,
        @Nullable String jdbcSchemaName,
        @Nullable String jdbcTableName,
        @Nullable String jdbcColumnName
    ) {
    }

    /**
     * Resolved physical column lineage for a single result set column.
     */
    public record ColumnOrigin(
        @Nullable String schemaName,
        @Nullable String tableName,
        @Nullable String columnName,
        boolean expressionComputed,
        @NotNull List<TableRef> candidateTables
    ) {
        public static @NotNull ColumnOrigin computed() {
            return new ColumnOrigin(null, null, null, true, List.of());
        }

        public boolean hasResolvedTableAndColumn() {
            return !expressionComputed
                && tableName != null && !tableName.isBlank()
                && columnName != null && !columnName.isBlank();
        }
    }

    /**
     * Resolves column origins for every column in {@code jdbcColumns} using the default engine.
     * The returned list always has the exact same length as {@code jdbcColumns}.
     */
    public static @NotNull List<ColumnOrigin> resolve(@Nullable String executedSql,
                                                      @Nullable String dialectId,
                                                      @NotNull List<JdbcColumnSignal> jdbcColumns) {
        return resolve(executedSql, dialectId, jdbcColumns, null);
    }

    /**
     * Resolves column origins using the Druid engine configured for {@code project}.
     */
    public static @NotNull List<ColumnOrigin> resolve(@Nullable String executedSql,
                                                      @Nullable String dialectId,
                                                      @NotNull List<JdbcColumnSignal> jdbcColumns,
                                                      @Nullable Project project) {
        if (jdbcColumns.isEmpty()) {
            return List.of();
        }
        return DruidEngineManager.getEngine(project).resolveColumnOrigins(executedSql, dialectId, jdbcColumns);
    }
}
