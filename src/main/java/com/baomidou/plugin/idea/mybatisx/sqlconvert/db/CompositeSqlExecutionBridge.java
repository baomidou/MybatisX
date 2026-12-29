package com.baomidou.plugin.idea.mybatisx.sqlconvert.db;

import com.baomidou.plugin.idea.mybatisx.datasource.exec.MybatisXStandaloneSqlExecutionBridge;
import com.baomidou.plugin.idea.mybatisx.datasource.model.DataSourceProviderMode;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.MybatisXDataSourceState;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.SqlSchemaMetadata;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.TestOnly;

import java.util.ArrayList;
import java.util.Collection;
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

    @TestOnly
    public @NotNull com.baomidou.plugin.idea.mybatisx.datasource.exec.StandaloneMetadataCache getStandaloneMetadataCacheForTest() {
        return standaloneBridge.getMetadataCache();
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
    public @NotNull DataSourceProviderMode getProviderMode() {
        return resolveActiveProviderMode(ideBridge() != null);
    }

    @Override
    public boolean supportsInlineExecution() {
        return getProviderMode() != DataSourceProviderMode.NONE;
    }

    @Override
    public boolean supportsOpenInConsole(@NotNull String dataSourceId) {
        return getProviderMode() == DataSourceProviderMode.DATAGRIP
            && ideBridge() != null
            && !isStandaloneId(dataSourceId);
    }

    @Override
    public @NotNull List<DataSourceDescriptor> listDataSources() {
        IdeDatabaseSqlExecutionBridge ide = ideBridge();
        DataSourceProviderMode mode = resolveActiveProviderMode(ide != null);
        if (mode == DataSourceProviderMode.NONE) {
            return List.of();
        }
        if (mode == DataSourceProviderMode.DATAGRIP) {
            return ide != null ? ide.listDataSources() : List.of();
        }
        List<DataSourceDescriptor> standaloneList = standaloneBridge.listDataSources();
        List<DataSourceDescriptor> wrapped = new ArrayList<>(standaloneList.size());
        for (DataSourceDescriptor ds : standaloneList) {
            wrapped.add(new DataSourceDescriptor(
                STANDALONE_ID_PREFIX + ds.id(),
                ds.name(),
                ds.dbmsName(),
                ds.url(),
                ds.readOnly(),
                ds.icon(),
                ds.groupPath(),
                ds.schemas()
            ));
        }
        return wrapped;
    }

    private static @NotNull DataSourceProviderMode resolveActiveProviderMode(boolean databasePluginAvailable) {
        try {
            return MybatisXDataSourceState.getInstance().resolveProviderMode(databasePluginAvailable);
        } catch (Throwable ignored) {
            return databasePluginAvailable ? DataSourceProviderMode.DATAGRIP : DataSourceProviderMode.MYBATISX;
        }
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
        IdeDatabaseSqlExecutionBridge ide = ideBridge();
        DataSourceProviderMode mode = resolveActiveProviderMode(ide != null);
        if (mode == DataSourceProviderMode.NONE) {
            return Map.of();
        }
        if (mode == DataSourceProviderMode.DATAGRIP) {
            return ide != null ? ide.matchTablesByDataSource(tableNames) : Map.of();
        }
        return standaloneBridge.getMetadataCache().matchTablesByDataSource(tableNames, STANDALONE_ID_PREFIX);
    }

    @Override
    public void triggerMetadataRefresh(@NotNull String dataSourceId, @Nullable Runnable onRefreshed) {
        triggerMetadataRefresh(dataSourceId, null, false, onRefreshed);
    }

    @Override
    public void triggerMetadataRefresh(@NotNull String dataSourceId,
                                       @Nullable String schemaKey,
                                       boolean force,
                                       @Nullable Runnable onRefreshed) {
        if (isStandaloneId(dataSourceId)) {
            standaloneBridge.triggerMetadataRefresh(stripStandalonePrefix(dataSourceId), schemaKey, force, onRefreshed);
        }
    }

    @Override
    public boolean isMetadataRefreshing(@NotNull String dataSourceId) {
        if (isStandaloneId(dataSourceId)) {
            return standaloneBridge.isMetadataRefreshing(stripStandalonePrefix(dataSourceId));
        }
        return false;
    }

    @Override
    public int getLoadedTableCount(@NotNull String dataSourceId, @Nullable String schemaKey) {
        if (isStandaloneId(dataSourceId)) {
            return standaloneBridge.getLoadedTableCount(stripStandalonePrefix(dataSourceId), schemaKey);
        }
        IdeDatabaseSqlExecutionBridge ide = ideBridge();
        return ide != null ? ide.getLoadedTableCount(dataSourceId, schemaKey) : 0;
    }

    @Override
    public @NotNull SqlSchemaMetadata resolveSchemaMetadata(@NotNull String dataSourceId,
                                                            @Nullable String schemaKey) {
        if (isStandaloneId(dataSourceId)) {
            return standaloneBridge.resolveSchemaMetadata(stripStandalonePrefix(dataSourceId), schemaKey);
        }
        IdeDatabaseSqlExecutionBridge ide = ideBridge();
        return ide != null ? ide.resolveSchemaMetadata(dataSourceId, schemaKey) : SqlSchemaMetadata.EMPTY;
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
    public @Nullable String getDatabaseVersion(@NotNull String dataSourceId) {
        if (isStandaloneId(dataSourceId)) {
            return standaloneBridge.getDatabaseVersion(stripStandalonePrefix(dataSourceId));
        }
        IdeDatabaseSqlExecutionBridge ide = ideBridge();
        return ide != null ? ide.getDatabaseVersion(dataSourceId) : null;
    }

    @Override
    public @NotNull SqlExecutionOutcome executeSql(@NotNull SqlExecutionRequest request,
                                                   @Nullable Consumer<Runnable> cancelHookRegistrar) {
        if (getProviderMode() == DataSourceProviderMode.NONE) {
            return SqlExecutionOutcome.failure("DataSource is disabled in MyBatisX settings.", 0);
        }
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
    public @NotNull SqlResolutionSyncState getSqlResolutionScopeState(@Nullable VirtualFile scopeTargetFile,
                                                                      @Nullable VirtualFile contextFile,
                                                                      @Nullable String dataSourceId,
                                                                      @Nullable String schemaKey) {
        if (dataSourceId == null || dataSourceId.isBlank() || isStandaloneId(dataSourceId)) {
            return SqlResolutionSyncState.NOT_APPLICABLE;
        }
        if (getProviderMode() != DataSourceProviderMode.DATAGRIP) {
            return SqlResolutionSyncState.NOT_APPLICABLE;
        }
        IdeDatabaseSqlExecutionBridge ide = ideBridge();
        return ide != null
            ? ide.getSqlResolutionScopeState(scopeTargetFile, contextFile, dataSourceId, schemaKey)
            : SqlResolutionSyncState.UNAVAILABLE;
    }

    @Override
    public boolean syncSqlResolutionScope(@Nullable VirtualFile scopeTargetFile,
                                          @Nullable VirtualFile contextFile,
                                          @Nullable String dataSourceId,
                                          @Nullable String schemaKey) {
        if (dataSourceId == null || dataSourceId.isBlank() || isStandaloneId(dataSourceId)) {
            return false;
        }
        if (getProviderMode() != DataSourceProviderMode.DATAGRIP) {
            return false;
        }
        IdeDatabaseSqlExecutionBridge ide = ideBridge();
        return ide != null && ide.syncSqlResolutionScope(scopeTargetFile, contextFile, dataSourceId, schemaKey);
    }

    @Override
    public boolean clearSqlResolutionScope(@Nullable VirtualFile file) {
        if (getProviderMode() != DataSourceProviderMode.DATAGRIP) {
            return false;
        }
        IdeDatabaseSqlExecutionBridge ide = ideBridge();
        return ide != null && ide.clearSqlResolutionScope(file);
    }

    @Override
    public boolean canNavigateToDatabaseNode(@NotNull String dataSourceId,
                                             @Nullable String schemaKey,
                                             @Nullable String explicitSchema,
                                             @NotNull String tableName,
                                             @Nullable String columnName) {
        if (isStandaloneId(dataSourceId) || getProviderMode() != DataSourceProviderMode.DATAGRIP) {
            return false;
        }
        IdeDatabaseSqlExecutionBridge ide = ideBridge();
        return ide != null && ide.canNavigateToDatabaseNode(dataSourceId, schemaKey, explicitSchema, tableName, columnName);
    }

    @Override
    public boolean navigateToDatabaseNode(@NotNull String dataSourceId,
                                          @Nullable String schemaKey,
                                          @Nullable String explicitSchema,
                                          @NotNull String tableName,
                                          @Nullable String columnName) {
        if (isStandaloneId(dataSourceId) || getProviderMode() != DataSourceProviderMode.DATAGRIP) {
            return false;
        }
        IdeDatabaseSqlExecutionBridge ide = ideBridge();
        return ide != null && ide.navigateToDatabaseNode(dataSourceId, schemaKey, explicitSchema, tableName, columnName);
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
