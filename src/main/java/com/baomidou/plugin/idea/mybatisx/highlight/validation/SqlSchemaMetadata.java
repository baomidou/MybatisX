package com.baomidou.plugin.idea.mybatisx.highlight.validation;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.List;

/**
 * Pure-Java read-only abstraction of database table and column metadata used by
 * {@link SqlSchemaValidator} to verify table names and column names in MyBatis SQL statements.
 * <p>
 * Contains zero IntelliJ Platform or {@code com.intellij.database.*} dependencies so it can be
 * backed equally by DataGrip's in-memory DAS model, MyBatisX's standalone JDBC metadata cache,
 * or unit test fixtures.
 */
public interface SqlSchemaMetadata {

    enum TableLookup {
        /** Table or view is confirmed to exist in the introspected schema. */
        EXISTS,
        /** Target schema is introspected and the table/view does not exist in it. */
        NOT_FOUND,
        /** Target schema is not introspected/loaded; do not emit false positives. */
        UNKNOWN
    }

    /**
     * Empty metadata instance used when no DataSource is configured or metadata has not been loaded yet.
     */
    SqlSchemaMetadata EMPTY = new SqlSchemaMetadata() {
        @Override
        public boolean hasLoadedTables() {
            return false;
        }

        @Override
        public @NotNull TableLookup lookupTable(@Nullable String explicitSchema, @NotNull String tableName) {
            return TableLookup.UNKNOWN;
        }

        @Override
        public @Nullable Collection<String> getTableColumns(@Nullable String explicitSchema, @NotNull String tableName) {
            return null;
        }

        @Override
        public @NotNull Collection<String> getAvailableTableNames(@Nullable String explicitSchema) {
            return List.of();
        }
    };

    /**
     * Returns {@code true} when table metadata for the active schema has actually been loaded.
     * When {@code false}, physical table/column existence checks are skipped conservatively to prevent
     * false positives while SQL syntax and intra-query alias/CTE validation still run.
     */
    boolean hasLoadedTables();

    /**
     * Checks whether {@code tableName} (table or view) exists in {@code explicitSchema}
     * (or the active default schema when {@code explicitSchema} is {@code null}).
     */
    @NotNull TableLookup lookupTable(@Nullable String explicitSchema, @NotNull String tableName);

    /**
     * Returns the column names of {@code tableName} (preserving original casing), or {@code null}
     * if column metadata for this table is unavailable/unloaded (distinct from a confirmed table whose
     * columns are known).
     */
    @Nullable Collection<String> getTableColumns(@Nullable String explicitSchema, @NotNull String tableName);

    /**
     * Returns known table/view names in {@code explicitSchema} (or active default schema) for typo suggestions.
     */
    default @NotNull Collection<String> getAvailableTableNames(@Nullable String explicitSchema) {
        return List.of();
    }
}
