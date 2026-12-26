package com.baomidou.plugin.idea.mybatisx.datasource.exec;

import com.baomidou.plugin.idea.mybatisx.datasource.exec.StandaloneConnectionManager.ManagedJdbcConnection;
import com.baomidou.plugin.idea.mybatisx.datasource.model.DbmsType;
import com.baomidou.plugin.idea.mybatisx.datasource.model.JdbcUrlComposer;
import com.baomidou.plugin.idea.mybatisx.datasource.model.MybatisXDataSourceConfig;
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

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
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

/**
 * In-memory metadata cache for standalone MyBatisX DataSources.
 * <p>
 * All read methods are strictly non-blocking (zero network I/O) so UI and SQL completion
 * never block the EDT or ReadAction. Background JDBC {@link DatabaseMetaData} introspection
 * populates the cache asynchronously via {@link #refreshAsync}.
 */
public final class StandaloneMetadataCache {

    private static final Logger LOG = Logger.getInstance(StandaloneMetadataCache.class);
    private static final int MAX_INTROSPECTED_SCHEMAS = 5;
    private static final int MAX_TABLES_PER_SCHEMA = 2000;
    private static final int MAX_ROUTINES_PER_SCHEMA = 300;

    private static final class DsMetadataSnapshot {
        final List<SchemaDescriptor> schemas;
        final Map<String, List<TableDescriptor>> tablesBySchema;
        final Map<String, List<ColumnDescriptor>> columnsBySchemaAndTable;
        final Map<String, List<RoutineDescriptor>> routinesBySchema;
        final long loadedAtMs;

        DsMetadataSnapshot(@NotNull List<SchemaDescriptor> schemas,
                           @NotNull Map<String, List<TableDescriptor>> tablesBySchema,
                           @NotNull Map<String, List<ColumnDescriptor>> columnsBySchemaAndTable,
                           @NotNull Map<String, List<RoutineDescriptor>> routinesBySchema) {
            this.schemas = schemas;
            this.tablesBySchema = tablesBySchema;
            this.columnsBySchemaAndTable = columnsBySchemaAndTable;
            this.routinesBySchema = routinesBySchema;
            this.loadedAtMs = System.currentTimeMillis();
        }
    }

    private final Map<String, DsMetadataSnapshot> cache = new ConcurrentHashMap<>();
    private final Set<String> refreshingIds = Collections.newSetFromMap(new ConcurrentHashMap<>());

    public boolean hasSnapshot(@NotNull String rawDataSourceId) {
        return cache.containsKey(rawDataSourceId);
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
        if (schemaKey != null && !schemaKey.isBlank()) {
            List<TableDescriptor> exact = snap.tablesBySchema.get(schemaKey.trim().toLowerCase(Locale.ROOT));
            if (exact != null) {
                return exact;
            }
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

    public @NotNull List<ColumnDescriptor> getColumns(@NotNull String rawDataSourceId,
                                                      @Nullable String schemaKey,
                                                      @NotNull String tableName) {
        DsMetadataSnapshot snap = cache.get(rawDataSourceId);
        if (snap == null || tableName.isBlank()) {
            return List.of();
        }
        String cleanTable = tableName.trim().toLowerCase(Locale.ROOT);
        if (schemaKey != null && !schemaKey.isBlank()) {
            String key = schemaKey.trim().toLowerCase(Locale.ROOT) + "|" + cleanTable;
            List<ColumnDescriptor> exact = snap.columnsBySchemaAndTable.get(key);
            if (exact != null) {
                return exact;
            }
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
        if (schemaKey != null && !schemaKey.isBlank()) {
            List<RoutineDescriptor> exact = snap.routinesBySchema.get(schemaKey.trim().toLowerCase(Locale.ROOT));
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
        }
    }

    public void invalidateAll() {
        cache.clear();
    }

    /**
     * Triggers an asynchronous non-blocking background introspection of schemas, tables, views,
     * columns, and routines for {@code config}. Never prompts interactively for passwords.
     */
    public void refreshAsync(@Nullable Project project,
                             @NotNull MybatisXDataSourceConfig config,
                             @Nullable Runnable onComplete) {
        String dsId = config.getId();
        if (!refreshingIds.add(dsId)) {
            return;
        }
        MybatisXDataSourceConfig snapshotCfg = config.copy();
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            try {
                DsMetadataSnapshot loaded = introspectSync(project, snapshotCfg);
                if (loaded != null) {
                    cache.put(dsId, loaded);
                }
            } catch (Throwable ex) {
                LOG.debug("Background metadata introspection skipped for standalone datasource " + snapshotCfg.getName() + ": " + ex.getMessage());
            } finally {
                refreshingIds.remove(dsId);
                if (onComplete != null) {
                    try {
                        onComplete.run();
                    } catch (RuntimeException ignored) {
                    }
                }
            }
        });
    }

    private @Nullable DsMetadataSnapshot introspectSync(@Nullable Project project,
                                                        @NotNull MybatisXDataSourceConfig config) {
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

            // 2. Pick priority schemas to introspect tables/columns/routines (URL default first, then non-system)
            List<String> targetSchemas = selectPrioritySchemas(schemaNames, fallback);

            Map<String, List<TableDescriptor>> tablesBySchema = new LinkedHashMap<>();
            Map<String, List<ColumnDescriptor>> columnsBySchemaAndTable = new LinkedHashMap<>();
            Map<String, List<RoutineDescriptor>> routinesBySchema = new LinkedHashMap<>();

            for (String target : targetSchemas) {
                String normSchema = target.toLowerCase(Locale.ROOT);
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

                // Columns (single round-trip per priority schema when table count is manageable)
                if (!tables.isEmpty() && tables.size() <= 500) {
                    Map<String, List<ColumnDescriptor>> groupedCols = new LinkedHashMap<>();
                    try (ResultSet rs = meta.getColumns(catParam, schParam, "%", "%")) {
                        int count = 0;
                        while (rs.next() && count < 15_000) {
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

            return new DsMetadataSnapshot(schemas, tablesBySchema, columnsBySchemaAndTable, routinesBySchema);
        } catch (Throwable ex) {
            LOG.debug("Metadata introspection error: " + ex.getMessage());
            return null;
        }
    }

    private static @NotNull List<String> selectPrioritySchemas(@NotNull Set<String> allSchemas,
                                                               @Nullable String fallback) {
        List<String> selected = new ArrayList<>();
        if (fallback != null && !fallback.isBlank()) {
            for (String s : allSchemas) {
                if (s.equalsIgnoreCase(fallback)) {
                    selected.add(s);
                    break;
                }
            }
        }
        for (String s : allSchemas) {
            if (selected.size() >= MAX_INTROSPECTED_SCHEMAS) {
                break;
            }
            if (!DataSourceRanker.isSystemSchema(s) && !selected.contains(s)) {
                selected.add(s);
            }
        }
        if (selected.isEmpty() && !allSchemas.isEmpty()) {
            selected.add(allSchemas.iterator().next());
        }
        return selected;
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
