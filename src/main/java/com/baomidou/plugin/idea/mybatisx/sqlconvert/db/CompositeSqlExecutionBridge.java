package com.baomidou.plugin.idea.mybatisx.sqlconvert.db;

import com.baomidou.plugin.idea.mybatisx.datasource.exec.MybatisXStandaloneSqlExecutionBridge;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.MybatisXDataSourceState;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Unified {@link SqlExecutionBridge} registered in {@code META-INF/plugin.xml}.
 * <p>
 * Combines IntelliJ's optional {@link IdeDatabaseSqlExecutionBridge} (when {@code com.intellij.database}
 * is installed in Ultimate / DataGrip) with {@link MybatisXStandaloneSqlExecutionBridge} (always available,
 * enabling full SQL execution, result grids, data extractors, and metadata completion in Community Edition
 * and environments without DataGrip).
 * <p>
 * IMPORTANT: Contains ZERO {@code com.intellij.database.*} imports.
 */
public final class CompositeSqlExecutionBridge implements SqlExecutionBridge, Disposable {

    public static final String STANDALONE_ID_PREFIX = "mybatisx:";
    private static final String STANDALONE_GROUP_PREFIX = "MyBatisX";

    private final Project project;
    private final MybatisXStandaloneSqlExecutionBridge standaloneBridge;
    private final Runnable stateChangeListener;

    public CompositeSqlExecutionBridge(@NotNull Project project) {
        this.project = project;
        this.standaloneBridge = new MybatisXStandaloneSqlExecutionBridge(project);
        this.stateChangeListener = () -> standaloneBridge.getMetadataCache().invalidateAll();
        try {
            MybatisXDataSourceState.getInstance().addChangeListener(stateChangeListener);
        } catch (Throwable ignored) {
        }
    }

    private @Nullable IdeDatabaseSqlExecutionBridge ideBridge() {
        return IdeDatabaseSqlExecutionBridge.getInstance(project);
    }

    public static boolean isStandaloneId(@Nullable String dataSourceId) {
        return dataSourceId != null && dataSourceId.startsWith(STANDALONE_ID_PREFIX);
    }

    public static @NotNull String stripStandalonePrefix(@NotNull String dataSourceId) {
        return isStandaloneId(dataSourceId)
            ? dataSourceId.substring(STANDALONE_ID_PREFIX.length())
            : dataSourceId;
    }

    @Override
    public boolean isDatabasePluginAvailable() {
        return ideBridge() != null;
    }

    @Override
    public boolean supportsOpenInConsole(@NotNull String dataSourceId) {
        return ideBridge() != null && !isStandaloneId(dataSourceId);
    }

    @Override
    public @NotNull List<DataSourceDescriptor> listDataSources() {
        List<DataSourceDescriptor> combined = new ArrayList<>();
        IdeDatabaseSqlExecutionBridge ide = ideBridge();
        if (ide != null) {
            combined.addAll(ide.listDataSources());
        }

        boolean includeStandalone = ide == null
            || MybatisXDataSourceState.getInstance().isShowInUltimateWhenDatabasePluginPresent();
        if (includeStandalone) {
            List<DataSourceDescriptor> standaloneList = standaloneBridge.listDataSources();
            boolean prefixGroup = ide != null && !combined.isEmpty();
            for (DataSourceDescriptor ds : standaloneList) {
                String groupPath = ds.groupPath();
                if (prefixGroup) {
                    groupPath = (groupPath == null || groupPath.isBlank())
                        ? STANDALONE_GROUP_PREFIX
                        : STANDALONE_GROUP_PREFIX + "/" + groupPath;
                }
                combined.add(new DataSourceDescriptor(
                    STANDALONE_ID_PREFIX + ds.id(),
                    ds.name(),
                    ds.dbmsName(),
                    ds.url(),
                    ds.readOnly(),
                    ds.icon(),
                    groupPath,
                    ds.schemas()
                ));
            }
        }
        return combined;
    }

    @Override
    public @NotNull List<SchemaDescriptor> listSchemas(@NotNull String dataSourceId) {
        if (isStandaloneId(dataSourceId)) {
            return standaloneBridge.listSchemas(stripStandalonePrefix(dataSourceId));
        }
        IdeDatabaseSqlExecutionBridge ide = ideBridge();
        return ide != null ? ide.listSchemas(dataSourceId) : List.of();
    }

    @Override
    public @NotNull List<TableDescriptor> listTables(@NotNull String dataSourceId, @Nullable String schemaKey) {
        if (isStandaloneId(dataSourceId)) {
            return standaloneBridge.listTables(stripStandalonePrefix(dataSourceId), schemaKey);
        }
        IdeDatabaseSqlExecutionBridge ide = ideBridge();
        return ide != null ? ide.listTables(dataSourceId, schemaKey) : List.of();
    }

    @Override
    public @NotNull List<ColumnDescriptor> listColumns(@NotNull String dataSourceId,
                                                       @Nullable String schemaKey,
                                                       @NotNull String tableName) {
        if (isStandaloneId(dataSourceId)) {
            return standaloneBridge.listColumns(stripStandalonePrefix(dataSourceId), schemaKey, tableName);
        }
        IdeDatabaseSqlExecutionBridge ide = ideBridge();
        return ide != null ? ide.listColumns(dataSourceId, schemaKey, tableName) : List.of();
    }

    @Override
    public @NotNull List<RoutineDescriptor> listRoutines(@NotNull String dataSourceId, @Nullable String schemaKey) {
        if (isStandaloneId(dataSourceId)) {
            return standaloneBridge.listRoutines(stripStandalonePrefix(dataSourceId), schemaKey);
        }
        IdeDatabaseSqlExecutionBridge ide = ideBridge();
        return ide != null ? ide.listRoutines(dataSourceId, schemaKey) : List.of();
    }

    @Override
    public @NotNull Map<String, Map<String, Integer>> matchTablesByDataSource(@NotNull Collection<String> tableNames) {
        Map<String, Map<String, Integer>> merged = new LinkedHashMap<>();
        IdeDatabaseSqlExecutionBridge ide = ideBridge();
        if (ide != null) {
            merged.putAll(ide.matchTablesByDataSource(tableNames));
        }
        boolean includeStandalone = ide == null
            || MybatisXDataSourceState.getInstance().isShowInUltimateWhenDatabasePluginPresent();
        if (includeStandalone) {
            merged.putAll(standaloneBridge.getMetadataCache().matchTablesByDataSource(tableNames, STANDALONE_ID_PREFIX));
        }
        return merged;
    }

    @Override
    public void triggerMetadataRefresh(@NotNull String dataSourceId, @Nullable Runnable onRefreshed) {
        if (isStandaloneId(dataSourceId)) {
            standaloneBridge.triggerMetadataRefresh(stripStandalonePrefix(dataSourceId), onRefreshed);
        }
    }

    @Override
    public @Nullable String suggestFormatterDialect(@NotNull String dataSourceId) {
        if (isStandaloneId(dataSourceId)) {
            return standaloneBridge.suggestFormatterDialect(stripStandalonePrefix(dataSourceId));
        }
        IdeDatabaseSqlExecutionBridge ide = ideBridge();
        return ide != null ? ide.suggestFormatterDialect(dataSourceId) : null;
    }

    @Override
    public @NotNull SqlExecutionOutcome executeSql(@NotNull SqlExecutionRequest request,
                                                   @Nullable Consumer<Runnable> cancelHookRegistrar) {
        if (isStandaloneId(request.dataSourceId())) {
            SqlExecutionRequest unwrapped = new SqlExecutionRequest(
                stripStandalonePrefix(request.dataSourceId()),
                request.schemaKey(),
                request.sql(),
                request.maxRows()
            );
            return standaloneBridge.executeSql(unwrapped, cancelHookRegistrar);
        }
        IdeDatabaseSqlExecutionBridge ide = ideBridge();
        if (ide == null) {
            return SqlExecutionOutcome.failure("IDE Database plugin is not available.", 0);
        }
        return ide.executeSql(request, cancelHookRegistrar);
    }

    @Override
    public @NotNull ColumnCommentLookupResult fetchColumnComments(@NotNull String dataSourceId,
                                                                  @Nullable String defaultSchemaKey,
                                                                  @NotNull Collection<TableColumnLookup> tables) {
        if (tables.isEmpty()) {
            return ColumnCommentLookupResult.empty();
        }
        if (isStandaloneId(dataSourceId)) {
            return standaloneBridge.fetchColumnComments(stripStandalonePrefix(dataSourceId), defaultSchemaKey, tables);
        }
        IdeDatabaseSqlExecutionBridge ide = ideBridge();
        return ide != null ? ide.fetchColumnComments(dataSourceId, defaultSchemaKey, tables) : ColumnCommentLookupResult.empty();
    }

    @Override
    public boolean openInConsole(@NotNull String dataSourceId,
                                 @Nullable String schemaKey,
                                 @NotNull String sql) {
        if (isStandaloneId(dataSourceId)) {
            return false;
        }
        IdeDatabaseSqlExecutionBridge ide = ideBridge();
        return ide != null && ide.openInConsole(dataSourceId, schemaKey, sql);
    }

    @Override
    public void dispose() {
        try {
            MybatisXDataSourceState.getInstance().removeChangeListener(stateChangeListener);
        } catch (Throwable ignored) {
        }
        standaloneBridge.getMetadataCache().invalidateAll();
    }
}
