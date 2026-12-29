package com.baomidou.plugin.idea.mybatisx.datasource.exec;

import com.baomidou.plugin.idea.mybatisx.datasource.exec.StandaloneConnectionManager.ManagedJdbcConnection;
import com.baomidou.plugin.idea.mybatisx.datasource.model.DbmsType;
import com.baomidou.plugin.idea.mybatisx.datasource.model.JdbcUrlComposer;
import com.baomidou.plugin.idea.mybatisx.datasource.model.MybatisXDataSourceConfig;
import com.baomidou.plugin.idea.mybatisx.format.dialect.DbVersion;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.SqlSchemaMetadata;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.ColumnDescriptor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.RoutineDescriptor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.SchemaDescriptor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.TableDescriptor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.DataSourceRanker;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.JdbcUrlParser;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.TestOnly;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * In-memory metadata cache for standalone MyBatisX DataSources.
 * <p>
 * All read methods are strictly non-blocking (zero network I/O) so UI, SQL completion,
 * and Mapper XML table/column validation never block the EDT or ReadAction. Background JDBC
 * {@link DatabaseMetaData} introspection populates the cache asynchronously via {@link #refreshAsync}.
 */
public final class StandaloneMetadataCache {

    private static final Logger LOG = Logger.getInstance(StandaloneMetadataCache.class);
    private static final int MAX_INTROSPECTED_SCHEMAS = 5;
    private static final int MAX_TABLES_PER_SCHEMA = 5000;
    private static final int MAX_COLUMNS_PER_SCHEMA = 60_000;
    private static final int MAX_ROUTINES_PER_SCHEMA = 500;

    private static final class DsMetadataSnapshot {
        final List<SchemaDescriptor> schemas;
        final Map<String, List<TableDescriptor>> tablesBySchema;
        final Map<String, Map<String, String>> tableNamesBySchema;
        final Map<String, List<ColumnDescriptor>> columnsBySchemaAndTable;
        final Map<String, List<RoutineDescriptor>> routinesBySchema;
        final Set<String> introspectedSchemas;
        final @Nullable String databaseVersion;
        final long loadedAtMs;

        DsMetadataSnapshot(@NotNull List<SchemaDescriptor> schemas,
                           @NotNull Map<String, List<TableDescriptor>> tablesBySchema,
                           @NotNull Map<String, List<ColumnDescriptor>> columnsBySchemaAndTable,
                           @NotNull Map<String, List<RoutineDescriptor>> routinesBySchema,
                           @NotNull Set<String> introspectedSchemas,
                           @Nullable String databaseVersion) {
            this.schemas = List.copyOf(schemas);
            this.tablesBySchema = tablesBySchema;
            this.columnsBySchemaAndTable = columnsBySchemaAndTable;
            this.routinesBySchema = routinesBySchema;
            this.introspectedSchemas = Set.copyOf(introspectedSchemas);
            this.databaseVersion = databaseVersion;
            this.tableNamesBySchema = buildTableNameMaps(tablesBySchema);
            this.loadedAtMs = System.currentTimeMillis();
        }

        private static @NotNull Map<String, Map<String, String>> buildTableNameMaps(
            @NotNull Map<String, List<TableDescriptor>> tablesBySchema
        ) {
            Map<String, Map<String, String>> out = new LinkedHashMap<>(tablesBySchema.size());
            for (Map.Entry<String, List<TableDescriptor>> entry : tablesBySchema.entrySet()) {
                Map<String, String> names = new LinkedHashMap<>(entry.getValue().size());
                for (TableDescriptor td : entry.getValue()) {
                    if (td != null && !td.name().isBlank()) {
                        names.putIfAbsent(td.name().toLowerCase(Locale.ROOT), td.name());
                    }
                }
                out.put(entry.getKey(), names);
            }
            return out;
        }
    }

    private final Map<String, DsMetadataSnapshot> cache = new ConcurrentHashMap<>();
    private final Map<String, String> detectedVersions = new ConcurrentHashMap<>();
    private final Set<String> refreshingIds = Collections.newSetFromMap(new ConcurrentHashMap<>());
    private final Map<String, List<Runnable>> pendingCallbacks = new ConcurrentHashMap<>();

    public @Nullable String getDatabaseVersion(@NotNull String rawDataSourceId) {
        DsMetadataSnapshot snap = cache.get(rawDataSourceId);
        if (snap != null && snap.databaseVersion != null && !snap.databaseVersion.isBlank()) {
            return snap.databaseVersion;
        }
        return detectedVersions.get(rawDataSourceId);
    }

    public void recordDetectedVersion(@NotNull String rawDataSourceId, @Nullable String rawVersion) {
        if (rawDataSourceId.isBlank() || rawVersion == null || rawVersion.isBlank()) {
            return;
        }
        if (DbVersion.parse(rawVersion) != null) {
            detectedVersions.put(rawDataSourceId, rawVersion.trim());
        }
    }

    public boolean hasSnapshot(@NotNull String rawDataSourceId) {
        return cache.containsKey(rawDataSourceId);
    }

    public boolean isRefreshing(@NotNull String rawDataSourceId) {
        return refreshingIds.contains(rawDataSourceId);
    }

    public boolean hasSchemaIntrospected(@NotNull String rawDataSourceId, @Nullable String schemaKey) {
        DsMetadataSnapshot snap = cache.get(rawDataSourceId);
        if (snap == null) {
            return false;
        }
        String norm = normalizeSchemaKey(schemaKey);
        if (!norm.isEmpty()) {
            return snap.introspectedSchemas.contains(norm);
        }
        return !snap.introspectedSchemas.isEmpty();
    }

    public @NotNull List<SchemaDescriptor> getSchemas(@NotNull MybatisXDataSourceConfig config) {
        DsMetadataSnapshot snap = cache.get(config.getId());
        if (snap != null && !snap.schemas.isEmpty()) {
            return snap.schemas;
        }
        String fallback = extractFallbackSchema(config);
        if (fallback != null && !fallback.isBlank()) {
            return List.of(new SchemaDescriptor(fallback, fallback, AllIcons.Nodes.DataSchema));
        }
        return List.of();
    }

    public @NotNull List<TableDescriptor> getTables(@NotNull String rawDataSourceId, @Nullable String schemaKey) {
        DsMetadataSnapshot snap = cache.get(rawDataSourceId);
        if (snap == null) {
            return List.of();
        }
        String norm = normalizeSchemaKey(schemaKey);
        if (!norm.isEmpty()) {
            List<TableDescriptor> exact = snap.tablesBySchema.get(norm);
            return exact != null ? exact : List.of();
        }
        List<TableDescriptor> merged = new ArrayList<>();
        for (List<TableDescriptor> tables : snap.tablesBySchema.values()) {
            merged.addAll(tables);
            if (merged.size() >= MAX_TABLES_PER_SCHEMA) {
                break;
            }
        }
        return merged;
    }

    public int getLoadedTableCount(@NotNull String rawDataSourceId, @Nullable String schemaKey) {
        DsMetadataSnapshot snap = cache.get(rawDataSourceId);
        if (snap == null) {
            return 0;
        }
        String norm = normalizeSchemaKey(schemaKey);
        if (!norm.isEmpty()) {
            List<TableDescriptor> exact = snap.tablesBySchema.get(norm);
            return exact != null ? exact.size() : 0;
        }
        int total = 0;
        for (List<TableDescriptor> tables : snap.tablesBySchema.values()) {
            total += tables.size();
        }
        return total;
    }

    public @NotNull List<ColumnDescriptor> getColumns(@NotNull String rawDataSourceId,
                                                      @Nullable String schemaKey,
                                                      @NotNull String tableName) {
        DsMetadataSnapshot snap = cache.get(rawDataSourceId);
        if (snap == null || tableName.isBlank()) {
            return List.of();
        }
        String cleanTable = tableName.trim().toLowerCase(Locale.ROOT);
        String norm = normalizeSchemaKey(schemaKey);
        if (!norm.isEmpty()) {
            String key = norm + "|" + cleanTable;
            List<ColumnDescriptor> exact = snap.columnsBySchemaAndTable.get(key);
            if (exact != null) {
                return exact;
            }
            // If that schema was already introspected, do not leak columns from another schema
            if (snap.introspectedSchemas.contains(norm)) {
                return List.of();
            }
        }
        List<ColumnDescriptor> defaultSchemaCols = snap.columnsBySchemaAndTable.get("|" + cleanTable);
        if (defaultSchemaCols != null) {
            return defaultSchemaCols;
        }
        for (Map.Entry<String, List<ColumnDescriptor>> e : snap.columnsBySchemaAndTable.entrySet()) {
            if (e.getKey().endsWith("|" + cleanTable)) {
                return e.getValue();
            }
        }
        return List.of();
    }

    public @NotNull List<RoutineDescriptor> getRoutines(@NotNull String rawDataSourceId, @Nullable String schemaKey) {
        DsMetadataSnapshot snap = cache.get(rawDataSourceId);
        if (snap == null) {
            return List.of();
        }
        String norm = normalizeSchemaKey(schemaKey);
        if (!norm.isEmpty()) {
            List<RoutineDescriptor> exact = snap.routinesBySchema.get(norm);
            if (exact != null) {
                return exact;
            }
        }
        List<RoutineDescriptor> merged = new ArrayList<>();
        for (List<RoutineDescriptor> routines : snap.routinesBySchema.values()) {
            merged.addAll(routines);
            if (merged.size() >= MAX_ROUTINES_PER_SCHEMA) {
                break;
            }
        }
        return merged;
    }

    /**
     * Returns a non-blocking, O(1) {@link SqlSchemaMetadata} view over the cached snapshot for
     * {@code rawDataSourceId} and {@code schemaKey}. Never performs network I/O.
     */
    public @NotNull SqlSchemaMetadata resolveSchemaMetadata(@NotNull String rawDataSourceId,
                                                            @Nullable String schemaKey) {
        DsMetadataSnapshot snap = cache.get(rawDataSourceId);
        if (snap == null) {
            return SqlSchemaMetadata.EMPTY;
        }
        String defaultNorm = resolveEffectiveSchemaNorm(snap, schemaKey);
        if (defaultNorm == null) {
            return SqlSchemaMetadata.EMPTY;
        }
        Map<String, String> defaultTables = snap.tableNamesBySchema.get(defaultNorm);
        if (defaultTables == null || defaultTables.isEmpty()) {
            return SqlSchemaMetadata.EMPTY;
        }

        return new SqlSchemaMetadata() {
            @Override
            public boolean hasLoadedTables() {
                return true;
            }

            @Override
            public @NotNull TableLookup lookupTable(@Nullable String explicitSchema, @NotNull String tableName) {
                String lowerTable = tableName.trim().toLowerCase(Locale.ROOT);
                String targetSchemaNorm = (explicitSchema == null || explicitSchema.isBlank())
                    ? defaultNorm
                    : explicitSchema.trim().toLowerCase(Locale.ROOT);
                if (!snap.introspectedSchemas.contains(targetSchemaNorm)) {
                    return TableLookup.UNKNOWN;
                }
                Map<String, String> tables = snap.tableNamesBySchema.get(targetSchemaNorm);
                if (tables == null || tables.isEmpty()) {
                    return TableLookup.UNKNOWN;
                }
                return tables.containsKey(lowerTable) ? TableLookup.EXISTS : TableLookup.NOT_FOUND;
            }

            @Override
            public @Nullable Collection<String> getTableColumns(@Nullable String explicitSchema, @NotNull String tableName) {
                String lowerTable = tableName.trim().toLowerCase(Locale.ROOT);
                String targetSchemaNorm = (explicitSchema == null || explicitSchema.isBlank())
                    ? defaultNorm
                    : explicitSchema.trim().toLowerCase(Locale.ROOT);
                List<ColumnDescriptor> cols = snap.columnsBySchemaAndTable.get(targetSchemaNorm + "|" + lowerTable);
                if (cols == null || cols.isEmpty()) {
                    return null;
                }
                List<String> names = new ArrayList<>(cols.size());
                for (ColumnDescriptor cd : cols) {
                    if (cd != null && !cd.name().isBlank()) {
                        names.add(cd.name());
                    }
                }
                return names.isEmpty() ? null : names;
            }

            @Override
            public @NotNull Collection<String> getAvailableTableNames(@Nullable String explicitSchema) {
                String targetSchemaNorm = (explicitSchema == null || explicitSchema.isBlank())
                    ? defaultNorm
                    : explicitSchema.trim().toLowerCase(Locale.ROOT);
                Map<String, String> tables = snap.tableNamesBySchema.get(targetSchemaNorm);
                return tables != null ? tables.values() : List.of();
            }
        };
    }

    private static @Nullable String resolveEffectiveSchemaNorm(@NotNull DsMetadataSnapshot snap,
                                                               @Nullable String schemaKey) {
        String norm = normalizeSchemaKey(schemaKey);
        if (!norm.isEmpty()) {
            return snap.introspectedSchemas.contains(norm) ? norm : null;
        }
        if (snap.introspectedSchemas.contains("")) {
            return "";
        }
        if (snap.introspectedSchemas.size() == 1) {
            return snap.introspectedSchemas.iterator().next();
        }
        for (String key : snap.introspectedSchemas) {
            Map<String, String> tables = snap.tableNamesBySchema.get(key);
            if (tables != null && !tables.isEmpty()) {
                return key;
            }
        }
        return null;
    }

    public @NotNull Map<String, Map<String, Integer>> matchTablesByDataSource(@NotNull Collection<String> tableNames,
                                                                              @NotNull String idPrefix) {
        if (tableNames.isEmpty() || cache.isEmpty()) {
            return Map.of();
        }
        Set<String> targets = new LinkedHashSet<>();
        for (String t : tableNames) {
            if (t != null && !t.isBlank()) {
                targets.add(t.trim().toLowerCase(Locale.ROOT));
            }
        }
        if (targets.isEmpty()) {
            return Map.of();
        }

        Map<String, Map<String, Integer>> result = new LinkedHashMap<>();
        for (Map.Entry<String, DsMetadataSnapshot> dsEntry : cache.entrySet()) {
            String fullDsId = idPrefix + dsEntry.getKey();
            DsMetadataSnapshot snap = dsEntry.getValue();
            Map<String, Integer> hitsBySchema = new LinkedHashMap<>();
            for (SchemaDescriptor schema : snap.schemas) {
                List<TableDescriptor> tables = snap.tablesBySchema.get(schema.key().toLowerCase(Locale.ROOT));
                if (tables == null || tables.isEmpty()) {
                    continue;
                }
                int hits = 0;
                for (TableDescriptor td : tables) {
                    if (targets.contains(td.name().toLowerCase(Locale.ROOT))) {
                        hits++;
                    }
                }
                if (hits > 0) {
                    hitsBySchema.put(schema.key(), hits);
                }
            }
            if (!hitsBySchema.isEmpty()) {
                result.put(fullDsId, hitsBySchema);
            }
        }
        return result;
    }

    public void invalidate(@Nullable String rawDataSourceId) {
        if (rawDataSourceId != null) {
            cache.remove(rawDataSourceId);
            detectedVersions.remove(rawDataSourceId);
        }
    }

    public void invalidateAll() {
        cache.clear();
        detectedVersions.clear();
    }

    @TestOnly
    public void putSnapshotForTest(@NotNull String rawDataSourceId,
                                   @NotNull List<SchemaDescriptor> schemas,
                                   @NotNull Map<String, List<TableDescriptor>> tablesBySchema,
                                   @NotNull Map<String, List<ColumnDescriptor>> columnsBySchemaAndTable,
                                   @Nullable String databaseVersion) {
        Map<String, List<TableDescriptor>> normTables = new LinkedHashMap<>();
        Set<String> introspected = new LinkedHashSet<>();
        for (Map.Entry<String, List<TableDescriptor>> e : tablesBySchema.entrySet()) {
            String key = normalizeSchemaKey(e.getKey());
            normTables.put(key, List.copyOf(e.getValue()));
            introspected.add(key);
        }
        Map<String, List<ColumnDescriptor>> normCols = new LinkedHashMap<>();
        for (Map.Entry<String, List<ColumnDescriptor>> e : columnsBySchemaAndTable.entrySet()) {
            normCols.put(e.getKey().toLowerCase(Locale.ROOT), List.copyOf(e.getValue()));
        }
        cache.put(
            rawDataSourceId,
            new DsMetadataSnapshot(schemas, normTables, normCols, Map.of(), introspected, databaseVersion)
        );
    }

    /**
     * Triggers an asynchronous non-blocking background introspection of schemas, tables, views,
     * columns, and routines for {@code config}. Never prompts interactively for passwords.
     */
    public void refreshAsync(@Nullable Project project,
                             @NotNull MybatisXDataSourceConfig config,
                             @Nullable Runnable onComplete) {
        refreshAsync(project, config, null, true, onComplete);
    }

    /**
     * Triggers a non-blocking background introspection prioritizing {@code preferredSchemaKey}.
     * <ul>
     *   <li>When {@code forceRefresh} is {@code false} and {@code preferredSchemaKey} is already cached,
     *       {@code onComplete} runs immediately without network I/O.</li>
     *   <li>When a snapshot already exists and only {@code preferredSchemaKey} is missing, introspects
     *       that schema incrementally and merges it into the existing snapshot.</li>
     * </ul>
     */
    public void refreshAsync(@Nullable Project project,
                             @NotNull MybatisXDataSourceConfig config,
                             @Nullable String preferredSchemaKey,
                             boolean forceRefresh,
                             @Nullable Runnable onComplete) {
        String dsId = config.getId();
        String normPreferred = normalizeSchemaKey(preferredSchemaKey);

        if (!forceRefresh) {
            DsMetadataSnapshot existing = cache.get(dsId);
            if (existing != null) {
                boolean alreadyCovered = !normPreferred.isEmpty()
                    ? existing.introspectedSchemas.contains(normPreferred)
                    : !existing.introspectedSchemas.isEmpty();
                if (alreadyCovered) {
                    runCallbackSafely(onComplete);
                    return;
                }
            }
        }

        if (onComplete != null) {
            pendingCallbacks.computeIfAbsent(dsId, k -> new CopyOnWriteArrayList<>()).add(onComplete);
        }
        if (!refreshingIds.add(dsId)) {
            return;
        }

        MybatisXDataSourceConfig snapshotCfg = config.copy();
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            try {
                DsMetadataSnapshot existing = forceRefresh ? null : cache.get(dsId);
                DsMetadataSnapshot loaded;
                if (existing != null && !normPreferred.isEmpty() && !existing.introspectedSchemas.contains(normPreferred)) {
                    loaded = introspectSingleSchemaAndMerge(project, snapshotCfg, existing, preferredSchemaKey.trim());
                } else {
                    loaded = introspectSync(project, snapshotCfg, preferredSchemaKey);
                }
                if (loaded != null) {
                    cache.put(dsId, loaded);
                }
            } catch (Throwable ex) {
                LOG.debug("Background metadata introspection skipped for standalone datasource " + snapshotCfg.getName() + ": " + ex.getMessage());
            } finally {
                refreshingIds.remove(dsId);
                List<Runnable> callbacks = pendingCallbacks.remove(dsId);
                if (callbacks != null) {
                    for (Runnable cb : callbacks) {
                        runCallbackSafely(cb);
                    }
                }
            }
        });
    }

    private static void runCallbackSafely(@Nullable Runnable callback) {
        if (callback == null) {
            return;
        }
        try {
            callback.run();
        } catch (RuntimeException ignored) {
        }
    }

    private @Nullable DsMetadataSnapshot introspectSingleSchemaAndMerge(@Nullable Project project,
                                                                        @NotNull MybatisXDataSourceConfig config,
                                                                        @NotNull DsMetadataSnapshot existing,
                                                                        @NotNull String targetSchema) {
        try (ManagedJdbcConnection managed = StandaloneConnectionManager.openConnection(
            project, config, null, null, true, false
        )) {
            Connection conn = managed.getConnection();
            DatabaseMetaData meta = conn.getMetaData();
            if (meta == null) {
                return existing;
            }
            boolean useCatalogs = config.getDbmsTypeOption().usesCatalogAsSchema();

            Map<String, List<TableDescriptor>> tablesBySchema = new LinkedHashMap<>(existing.tablesBySchema);
            Map<String, List<ColumnDescriptor>> columnsBySchemaAndTable = new LinkedHashMap<>(existing.columnsBySchemaAndTable);
            Map<String, List<RoutineDescriptor>> routinesBySchema = new LinkedHashMap<>(existing.routinesBySchema);
            Set<String> introspected = new LinkedHashSet<>(existing.introspectedSchemas);

            introspectOneSchema(meta, useCatalogs, targetSchema, tablesBySchema, columnsBySchemaAndTable, routinesBySchema, introspected);

            List<SchemaDescriptor> schemas = new ArrayList<>(existing.schemas);
            boolean hasSchemaEntry = false;
            for (SchemaDescriptor sd : schemas) {
                if (sd.key().equalsIgnoreCase(targetSchema)) {
                    hasSchemaEntry = true;
                    break;
                }
            }
            if (!hasSchemaEntry) {
                schemas.add(new SchemaDescriptor(targetSchema, targetSchema, AllIcons.Nodes.DataSchema));
                schemas.sort(Comparator.comparing(SchemaDescriptor::displayName, String.CASE_INSENSITIVE_ORDER));
            }
            String detectedVer = detectDatabaseVersion(conn, meta, config.getDbmsTypeOption());
            String effectiveVer = detectedVer != null ? detectedVer : existing.databaseVersion;
            if (effectiveVer != null) {
                detectedVersions.put(config.getId(), effectiveVer);
            }
            return new DsMetadataSnapshot(schemas, tablesBySchema, columnsBySchemaAndTable, routinesBySchema, introspected, effectiveVer);
        } catch (Throwable ex) {
            LOG.debug("Incremental schema introspection error for " + targetSchema + ": " + ex.getMessage());
            return existing;
        }
    }

    private @Nullable DsMetadataSnapshot introspectSync(@Nullable Project project,
                                                        @NotNull MybatisXDataSourceConfig config,
                                                        @Nullable String preferredSchemaKey) {
        try (ManagedJdbcConnection managed = StandaloneConnectionManager.openConnection(
            project, config, null, null, true, false
        )) {
            Connection conn = managed.getConnection();
            DatabaseMetaData meta = conn.getMetaData();
            if (meta == null) {
                return null;
            }
            DbmsType dbms = config.getDbmsTypeOption();
            boolean useCatalogs = dbms.usesCatalogAsSchema();

            // 1. Collect schemas / catalogs
            LinkedHashSet<String> schemaNames = new LinkedHashSet<>();
            if (useCatalogs) {
                try (ResultSet rs = meta.getCatalogs()) {
                    while (rs.next()) {
                        String cat = rs.getString(1);
                        if (cat != null && !cat.isBlank()) {
                            schemaNames.add(cat.trim());
                        }
                    }
                } catch (SQLException ignored) {
                }
            } else {
                try (ResultSet rs = meta.getSchemas()) {
                    while (rs.next()) {
                        String sch = rs.getString(1);
                        if (sch != null && !sch.isBlank()) {
                            schemaNames.add(sch.trim());
                        }
                    }
                } catch (SQLException ignored) {
                }
            }
            String fallback = extractFallbackSchema(config);
            if (schemaNames.isEmpty() && fallback != null && !fallback.isBlank()) {
                schemaNames.add(fallback);
            }

            List<SchemaDescriptor> schemas = new ArrayList<>(schemaNames.size());
            for (String s : schemaNames) {
                schemas.add(new SchemaDescriptor(s, s, AllIcons.Nodes.DataSchema));
            }
            schemas.sort(Comparator.comparing(SchemaDescriptor::displayName, String.CASE_INSENSITIVE_ORDER));

            // 2. Pick priority schemas to introspect (explicit preferredSchemaKey first, then URL fallback, then non-system)
            List<String> targetSchemas = selectPrioritySchemas(schemaNames, preferredSchemaKey, fallback);

            Map<String, List<TableDescriptor>> tablesBySchema = new LinkedHashMap<>();
            Map<String, List<ColumnDescriptor>> columnsBySchemaAndTable = new LinkedHashMap<>();
            Map<String, List<RoutineDescriptor>> routinesBySchema = new LinkedHashMap<>();
            Set<String> introspected = new LinkedHashSet<>();

            if (targetSchemas.isEmpty()) {
                // Schema-less databases (e.g. SQLite): introspect default namespace ""
                introspectOneSchema(meta, useCatalogs, null, tablesBySchema, columnsBySchemaAndTable, routinesBySchema, introspected);
            } else {
                for (String target : targetSchemas) {
                    introspectOneSchema(meta, useCatalogs, target, tablesBySchema, columnsBySchemaAndTable, routinesBySchema, introspected);
                }
            }

            String detectedVer = detectDatabaseVersion(conn, meta, dbms);
            if (detectedVer != null) {
                detectedVersions.put(config.getId(), detectedVer);
            }
            return new DsMetadataSnapshot(schemas, tablesBySchema, columnsBySchemaAndTable, routinesBySchema, introspected, detectedVer);
        } catch (Throwable ex) {
            LOG.debug("Metadata introspection error: " + ex.getMessage());
            return null;
        }
    }

    /**
     * Detects the connected server version safely:
     * <ol>
     *   <li>JDBC {@link DatabaseMetaData#getDatabaseProductVersion()} (zero SQL / no extra privilege)</li>
     *   <li>JDBC {@link DatabaseMetaData#getDatabaseMajorVersion()} / {@code MinorVersion}</li>
     *   <li>Lightweight dialect version query (gracefully ignored if account lacks privilege)</li>
     * </ol>
     */
    static @Nullable String detectDatabaseVersion(@NotNull Connection conn,
                                                  @Nullable DatabaseMetaData meta,
                                                  @NotNull DbmsType dbms) {
        if (meta != null) {
            try {
                String productVer = meta.getDatabaseProductVersion();
                if (productVer != null && DbVersion.parse(productVer) != null) {
                    return productVer.trim();
                }
            } catch (Throwable ignored) {
            }
            try {
                int major = meta.getDatabaseMajorVersion();
                int minor = meta.getDatabaseMinorVersion();
                if (major > 0) {
                    return major + "." + Math.max(0, minor);
                }
            } catch (Throwable ignored) {
            }
        }
        String[] fallbackQueries = switch (dbms) {
            case MYSQL, MARIADB, TIDB, OCEANBASE -> new String[]{"SELECT VERSION()"};
            case POSTGRESQL, KINGBASE -> new String[]{"SELECT current_setting('server_version')", "SELECT version()"};
            case ORACLE -> new String[]{"SELECT version FROM v$instance", "SELECT banner FROM v$version WHERE ROWNUM = 1"};
            default -> new String[0];
        };
        for (String sql : fallbackQueries) {
            try (Statement st = conn.createStatement()) {
                try {
                    st.setQueryTimeout(5);
                } catch (Throwable ignored) {
                }
                try (ResultSet rs = st.executeQuery(sql)) {
                    if (rs.next()) {
                        String val = rs.getString(1);
                        if (val != null && DbVersion.parse(val) != null) {
                            return val.trim();
                        }
                    }
                }
            } catch (Throwable ignored) {
                // Account may lack privilege (e.g. Oracle v$instance/v$version); fall back to user default version
            }
        }
        return null;
    }

    private static void introspectOneSchema(@NotNull DatabaseMetaData meta,
                                            boolean useCatalogs,
                                            @Nullable String target,
                                            @NotNull Map<String, List<TableDescriptor>> tablesBySchema,
                                            @NotNull Map<String, List<ColumnDescriptor>> columnsBySchemaAndTable,
                                            @NotNull Map<String, List<RoutineDescriptor>> routinesBySchema,
                                            @NotNull Set<String> introspected) {
        String normSchema = target == null ? "" : target.trim().toLowerCase(Locale.ROOT);
        String catParam = useCatalogs ? target : null;
        String schParam = useCatalogs ? null : target;

        // Tables & views
        List<TableDescriptor> tables = new ArrayList<>();
        try (ResultSet rs = meta.getTables(catParam, schParam, "%", new String[]{"TABLE", "VIEW"})) {
            while (rs.next() && tables.size() < MAX_TABLES_PER_SCHEMA) {
                String tblName = rs.getString("TABLE_NAME");
                String tblType = rs.getString("TABLE_TYPE");
                String remarks = safeGetString(rs, "REMARKS");
                if (tblName != null && !tblName.isBlank()) {
                    tables.add(new TableDescriptor(
                        tblName.trim(),
                        target,
                        tblType != null ? tblType.trim() : "TABLE",
                        trimToNull(remarks)
                    ));
                }
            }
        } catch (SQLException ignored) {
        }
        tables.sort(Comparator.comparing(TableDescriptor::name, String.CASE_INSENSITIVE_ORDER));
        tablesBySchema.put(normSchema, tables);
        introspected.add(normSchema);

        // Columns (single round-trip per introspected schema)
        if (!tables.isEmpty()) {
            Map<String, List<ColumnDescriptor>> groupedCols = new LinkedHashMap<>();
            try (ResultSet rs = meta.getColumns(catParam, schParam, "%", "%")) {
                int count = 0;
                while (rs.next() && count < MAX_COLUMNS_PER_SCHEMA) {
                    String tbl = rs.getString("TABLE_NAME");
                    String col = rs.getString("COLUMN_NAME");
                    if (tbl == null || tbl.isBlank() || col == null || col.isBlank()) {
                        continue;
                    }
                    String typeName = safeGetString(rs, "TYPE_NAME");
                    int colSize = safeGetInt(rs, "COLUMN_SIZE");
                    int decimalDigits = safeGetInt(rs, "DECIMAL_DIGITS");
                    String fullType = formatColumnType(typeName, colSize, decimalDigits);
                    boolean nullable = safeGetInt(rs, "NULLABLE") != DatabaseMetaData.columnNoNulls;
                    boolean autoGen = "YES".equalsIgnoreCase(safeGetString(rs, "IS_AUTOINCREMENT"));
                    String remarks = trimToNull(safeGetString(rs, "REMARKS"));
                    String mapKey = normSchema + "|" + tbl.trim().toLowerCase(Locale.ROOT);
                    groupedCols.computeIfAbsent(mapKey, k -> new ArrayList<>())
                        .add(new ColumnDescriptor(col.trim(), tbl.trim(), fullType, nullable, false, autoGen, remarks));
                    count++;
                }
            } catch (SQLException ignored) {
            }
            columnsBySchemaAndTable.putAll(groupedCols);
        }

        // Routines (procedures)
        List<RoutineDescriptor> routines = new ArrayList<>();
        try (ResultSet rs = meta.getProcedures(catParam, schParam, "%")) {
            while (rs.next() && routines.size() < MAX_ROUTINES_PER_SCHEMA) {
                String procName = rs.getString("PROCEDURE_NAME");
                if (procName != null && !procName.isBlank()) {
                    routines.add(new RoutineDescriptor(
                        procName.trim(),
                        target,
                        "PROCEDURE",
                        trimToNull(safeGetString(rs, "REMARKS"))
                    ));
                }
            }
        } catch (SQLException ignored) {
        }
        routines.sort(Comparator.comparing(RoutineDescriptor::name, String.CASE_INSENSITIVE_ORDER));
        routinesBySchema.put(normSchema, routines);
    }

    private static @NotNull List<String> selectPrioritySchemas(@NotNull Set<String> allSchemas,
                                                               @Nullable String preferredSchemaKey,
                                                               @Nullable String fallback) {
        List<String> selected = new ArrayList<>();
        addMatchingSchema(allSchemas, preferredSchemaKey, selected);
        if (preferredSchemaKey != null && !preferredSchemaKey.isBlank() && selected.isEmpty()) {
            selected.add(preferredSchemaKey.trim());
        }
        addMatchingSchema(allSchemas, fallback, selected);
        for (String s : allSchemas) {
            if (selected.size() >= MAX_INTROSPECTED_SCHEMAS) {
                break;
            }
            if (!DataSourceRanker.isSystemSchema(s) && !containsIgnoreCase(selected, s)) {
                selected.add(s);
            }
        }
        if (selected.isEmpty() && !allSchemas.isEmpty()) {
            selected.add(allSchemas.iterator().next());
        }
        return selected;
    }

    private static void addMatchingSchema(@NotNull Set<String> allSchemas,
                                          @Nullable String candidate,
                                          @NotNull List<String> target) {
        if (candidate == null || candidate.isBlank()) {
            return;
        }
        for (String s : allSchemas) {
            if (s.equalsIgnoreCase(candidate.trim()) && !containsIgnoreCase(target, s)) {
                target.add(s);
                return;
            }
        }
    }

    private static boolean containsIgnoreCase(@NotNull List<String> list, @NotNull String value) {
        for (String s : list) {
            if (s.equalsIgnoreCase(value)) {
                return true;
            }
        }
        return false;
    }

    private static @NotNull String normalizeSchemaKey(@Nullable String schemaKey) {
        return schemaKey == null ? "" : schemaKey.trim().toLowerCase(Locale.ROOT);
    }

    private static @Nullable String extractFallbackSchema(@NotNull MybatisXDataSourceConfig config) {
        if (!config.isUseCustomUrl() && !config.getDatabase().isBlank()) {
            return config.getDatabase();
        }
        String url = JdbcUrlComposer.composeEffectiveUrl(config, null);
        JdbcUrlParser.ParsedJdbcUrl parsed = JdbcUrlParser.parse(url);
        if (parsed != null) {
            if (parsed.schema() != null && !parsed.schema().isBlank()) {
                return parsed.schema();
            }
            if (parsed.database() != null && !parsed.database().isBlank()) {
                return parsed.database();
            }
        }
        return null;
    }

    private static final Set<String> TYPES_WITHOUT_DISPLAY_SIZE = Set.of(
        "date", "datetime", "timestamp", "timestamptz", "time", "timetz", "year",
        "text", "tinytext", "mediumtext", "longtext",
        "blob", "tinyblob", "mediumblob", "longblob",
        "clob", "nclob", "json", "jsonb", "bytea", "boolean", "bool", "uuid"
    );

    public static @NotNull String formatColumnType(@Nullable String typeName, int size, int decimalDigits) {
        if (typeName == null || typeName.isBlank()) {
            return "";
        }
        String clean = typeName.trim();
        if (clean.contains("(")) {
            return clean;
        }
        String baseLower = clean.toLowerCase(Locale.ROOT);
        int spaceIdx = baseLower.indexOf(' ');
        String headLower = spaceIdx > 0 ? baseLower.substring(0, spaceIdx) : baseLower;
        if (TYPES_WITHOUT_DISPLAY_SIZE.contains(headLower)) {
            return clean;
        }
        if (size > 0 && size <= 65535) {
            if (decimalDigits > 0) {
                return clean + "(" + size + "," + decimalDigits + ")";
            }
            return clean + "(" + size + ")";
        }
        return clean;
    }

    private static @Nullable String safeGetString(@NotNull ResultSet rs, @NotNull String col) {
        try {
            return rs.getString(col);
        } catch (SQLException ignored) {
            return null;
        }
    }

    private static int safeGetInt(@NotNull ResultSet rs, @NotNull String col) {
        try {
            return rs.getInt(col);
        } catch (SQLException ignored) {
            return 0;
        }
    }

    private static @Nullable String trimToNull(@Nullable String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }
}
