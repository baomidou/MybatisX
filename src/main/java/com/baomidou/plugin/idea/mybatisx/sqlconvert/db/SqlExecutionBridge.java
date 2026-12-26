package com.baomidou.plugin.idea.mybatisx.sqlconvert.db;

import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.Icon;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Optional bridge interface to IntelliJ IDEA Ultimate's {@code com.intellij.database} plugin.
 * <p>
 * IMPORTANT: This interface and its callers MUST NOT import any {@code com.intellij.database.*}
 * classes so IntelliJ IDEA Community Edition (without the Database plugin) runs cleanly with zero
 * {@link NoClassDefFoundError} risk. The concrete implementation is registered exclusively inside
 * {@code META-INF/database.xml}.
 */
public interface SqlExecutionBridge {

    /**
     * Returns the optional Database plugin bridge if {@code com.intellij.database} is installed
     * and active, or {@code null} in Community Edition / environments without Database Tools.
     */
    static @Nullable SqlExecutionBridge getInstance(@NotNull Project project) {
        if (project.isDisposed()) {
            return null;
        }
        try {
            return project.getService(SqlExecutionBridge.class);
        } catch (LinkageError | RuntimeException ignored) {
            return null;
        }
    }

    record DataSourceDescriptor(@NotNull String id,
                                @NotNull String name,
                                @NotNull String dbmsName,
                                @Nullable String url,
                                boolean readOnly,
                                @Nullable Icon icon,
                                @Nullable String groupPath,
                                @NotNull List<SchemaDescriptor> schemas) {
        public DataSourceDescriptor(@NotNull String id,
                                    @NotNull String name,
                                    @NotNull String dbmsName,
                                    @Nullable String url,
                                    boolean readOnly,
                                    @Nullable Icon icon) {
            this(id, name, dbmsName, url, readOnly, icon, null, List.of());
        }
    }

    record SchemaDescriptor(@NotNull String key,
                            @NotNull String displayName,
                            @Nullable Icon icon) {
        public SchemaDescriptor(@NotNull String key, @NotNull String displayName) {
            this(key, displayName, null);
        }
    }

    record SqlExecutionRequest(@NotNull String dataSourceId,
                               @Nullable String schemaKey,
                               @NotNull String sql,
                               int maxRows) {
    }

    record SqlExecutionOutcome(boolean success,
                               boolean hasResultSet,
                               @NotNull List<String> columnNames,
                               @NotNull List<String> columnTypes,
                               @NotNull List<List<String>> rows,
                               boolean truncated,
                               int affectedRows,
                               long durationMs,
                               @Nullable String errorMessage) {

        public static SqlExecutionOutcome resultSet(@NotNull List<String> columnNames,
                                                    @NotNull List<String> columnTypes,
                                                    @NotNull List<List<String>> rows,
                                                    boolean truncated,
                                                    long durationMs) {
            return new SqlExecutionOutcome(true, true, columnNames, columnTypes, rows, truncated, -1, durationMs, null);
        }

        public static SqlExecutionOutcome updateCount(int affectedRows, long durationMs) {
            return new SqlExecutionOutcome(true, false, List.of(), List.of(), List.of(), false, affectedRows, durationMs, null);
        }

        public static SqlExecutionOutcome failure(@NotNull String errorMessage, long durationMs) {
            return new SqlExecutionOutcome(false, false, List.of(), List.of(), List.of(), false, -1, durationMs, errorMessage);
        }
    }

    /**
     * Lists all JDBC-capable DataSources configured in the current project.
     */
    @NotNull List<DataSourceDescriptor> listDataSources();

    /**
     * Lists known schemas / databases for the specified DataSource.
     */
    @NotNull List<SchemaDescriptor> listSchemas(@NotNull String dataSourceId);

    /**
     * Counts how many of {@code tableNames} exist in each schema of each configured DataSource
     * using the in-memory introspected model (no network I/O).
     * Returns a map of {@code dataSourceId -> (schemaKey -> matchedTableCount)}.
     */
    default @NotNull Map<String, Map<String, Integer>> matchTablesByDataSource(@NotNull Collection<String> tableNames) {
        return Map.of();
    }

    /**
     * Suggests a MyBatisX SQL formatter dialect name (e.g. {@code mysql}, {@code postgresql}, {@code oracle})
     * matching the specified DataSource's DBMS, or {@code null} if unknown.
     */
    @Nullable String suggestFormatterDialect(@NotNull String dataSourceId);

    /**
     * Executes SQL synchronously against the selected DataSource (call from a background thread).
     * Registers a cancellation callback via {@code cancelHookRegistrar} once the statement is created.
     */
    @NotNull SqlExecutionOutcome executeSql(@NotNull SqlExecutionRequest request,
                                            @Nullable Consumer<Runnable> cancelHookRegistrar);

    /**
     * Opens the given SQL in IntelliJ's native Database Query Console attached to the selected DataSource.
     * Must be invoked on EDT.
     */
    boolean openInConsole(@NotNull String dataSourceId,
                          @Nullable String schemaKey,
                          @NotNull String sql);
}
