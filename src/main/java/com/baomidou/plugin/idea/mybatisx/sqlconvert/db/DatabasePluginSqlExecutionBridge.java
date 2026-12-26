package com.baomidou.plugin.idea.mybatisx.sqlconvert.db;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.JdbcUrlParser;
import com.intellij.database.Dbms;
import com.intellij.database.dataSource.DatabaseConnection;
import com.intellij.database.dataSource.DatabaseConnectionManager;
import com.intellij.database.dataSource.LocalDataSource;
import com.intellij.database.model.DasNamespace;
import com.intellij.database.model.DasObject;
import com.intellij.database.model.DasTable;
import com.intellij.database.model.ObjectKind;
import com.intellij.database.psi.DbDataSource;
import com.intellij.database.psi.DbPsiFacade;
import com.intellij.database.remote.jdbc.RemoteConnection;
import com.intellij.database.remote.jdbc.RemoteResultSet;
import com.intellij.database.remote.jdbc.RemoteResultSetMetaData;
import com.intellij.database.remote.jdbc.RemoteStatement;
import com.intellij.database.util.DasUtil;
import com.intellij.database.util.DbImplUtil;
import com.intellij.database.util.DbImplUtilCore;
import com.intellij.database.util.DbUIUtil;
import com.intellij.database.util.GuardedRef;
import com.intellij.database.util.ObjectPath;
import com.intellij.database.util.SearchPath;
import com.intellij.database.util.TreePattern;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.project.Project;
import com.intellij.util.containers.JBIterable;
import icons.DatabaseIcons;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.rmi.RemoteException;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

/**
 * IntelliJ IDEA Ultimate Database Tools implementation of {@link SqlExecutionBridge}.
 * Registered exclusively in {@code META-INF/database.xml}.
 */
public final class DatabasePluginSqlExecutionBridge implements SqlExecutionBridge {

    private static final Logger LOG = Logger.getInstance(DatabasePluginSqlExecutionBridge.class);
    private static final int MAX_HEX_PREVIEW_BYTES = 32;

    private final Project project;

    public DatabasePluginSqlExecutionBridge(@NotNull Project project) {
        this.project = project;
    }

    @Override
    public @NotNull List<DataSourceDescriptor> listDataSources() {
        List<DataSourceDescriptor> result = new ArrayList<>();
        DbPsiFacade facade = DbPsiFacade.getInstance(project);
        if (facade == null) {
            return result;
        }
        for (DbDataSource dbDs : facade.getDataSources()) {
            LocalDataSource local = DbImplUtilCore.getLocalDataSource(dbDs);
            if (local == null) {
                continue;
            }
            String id = local.getUniqueId();
            if (id == null || id.isBlank()) {
                continue;
            }
            String name = local.getName() != null ? local.getName() : id;
            Dbms dbms = local.getDbms();
            String dbmsName = dbms != null ? dbms.getDisplayName() : "";
            String groupPath = normalizeGroupPath(local.getGroupName());
            List<SchemaDescriptor> schemas = collectSchemas(dbDs, local);
            result.add(new DataSourceDescriptor(
                id,
                name,
                dbmsName,
                local.getUrl(),
                local.isReadOnly(),
                local.getIcon(),
                groupPath,
                schemas
            ));
        }
        return result;
    }

    @Override
    public @NotNull List<SchemaDescriptor> listSchemas(@NotNull String dataSourceId) {
        DbDataSource dbDs = findDbDataSource(dataSourceId);
        if (dbDs == null) {
            return List.of();
        }
        LocalDataSource local = DbImplUtilCore.getLocalDataSource(dbDs);
        return collectSchemas(dbDs, local);
    }

    @Override
    public @NotNull Map<String, Map<String, Integer>> matchTablesByDataSource(@NotNull Collection<String> tableNames) {
        if (tableNames.isEmpty()) {
            return Map.of();
        }
        DbPsiFacade facade = DbPsiFacade.getInstance(project);
        if (facade == null) {
            return Map.of();
        }
        List<String> cleanTables = new ArrayList<>();
        Set<String> dedup = new LinkedHashSet<>();
        for (String t : tableNames) {
            if (t == null || t.isBlank()) {
                continue;
            }
            String trimmed = t.trim();
            if (dedup.add(trimmed.toLowerCase(Locale.ROOT))) {
                cleanTables.add(trimmed);
                if (cleanTables.size() >= 20) {
                    break;
                }
            }
        }
        if (cleanTables.isEmpty()) {
            return Map.of();
        }

        Map<String, Map<String, Integer>> result = new LinkedHashMap<>();
        for (DbDataSource dbDs : facade.getDataSources()) {
            LocalDataSource local = DbImplUtilCore.getLocalDataSource(dbDs);
            if (local == null) {
                continue;
            }
            String dsId = local.getUniqueId();
            if (dsId == null || dsId.isBlank()) {
                continue;
            }
            List<DasNamespace> namespaces = collectNamespaceObjects(dbDs, local);
            if (namespaces.isEmpty()) {
                continue;
            }
            Map<String, Integer> hitsBySchema = new LinkedHashMap<>();
            for (DasNamespace ns : namespaces) {
                String display = buildSchemaDisplayName(ns);
                if (display.isBlank() || hitsBySchema.containsKey(display)) {
                    continue;
                }
                int hits = 0;
                for (String tableName : cleanTables) {
                    if (hasTableInNamespace(ns, tableName)) {
                        hits++;
                    }
                }
                if (hits > 0) {
                    hitsBySchema.put(display, hits);
                }
            }
            if (!hitsBySchema.isEmpty()) {
                result.put(dsId, hitsBySchema);
            }
        }
        return result;
    }

    private static boolean hasTableInNamespace(@NotNull DasNamespace ns, @NotNull String tableName) {
        try {
            if (DasUtil.findChild(ns, DasTable.class, ObjectKind.TABLE, tableName) != null) {
                return true;
            }
            String lower = tableName.toLowerCase(Locale.ROOT);
            if (!lower.equals(tableName)
                && DasUtil.findChild(ns, DasTable.class, ObjectKind.TABLE, lower) != null) {
                return true;
            }
            String upper = tableName.toUpperCase(Locale.ROOT);
            if (!upper.equals(tableName)
                && DasUtil.findChild(ns, DasTable.class, ObjectKind.TABLE, upper) != null) {
                return true;
            }
        } catch (RuntimeException ignored) {
        }
        return false;
    }

    private @NotNull List<DasNamespace> collectNamespaceObjects(@NotNull DbDataSource dbDs,
                                                                @Nullable LocalDataSource local) {
        List<DasNamespace> namespaces = new ArrayList<>();
        TreePattern scope = local != null ? local.getIntrospectionScope() : null;
        if (scope != null) {
            try {
                JBIterable<? extends DasNamespace> visible = DbImplUtilCore.getNamespaces(dbDs, scope);
                if (visible != null) {
                    for (DasNamespace ns : visible) {
                        if (ns != null && ns.getName() != null && !ns.getName().isBlank()) {
                            namespaces.add(ns);
                        }
                    }
                }
            } catch (RuntimeException ex) {
                LOG.debug("Failed to enumerate visible namespaces for datasource " + dbDs.getName(), ex);
            }
        }
        if (namespaces.isEmpty()) {
            try {
                JBIterable<? extends DasNamespace> iterable = DasUtil.getSchemas(dbDs);
                if (iterable != null) {
                    for (DasNamespace ns : iterable) {
                        if (ns != null && ns.getName() != null && !ns.getName().isBlank()) {
                            namespaces.add(ns);
                        }
                    }
                }
            } catch (RuntimeException ex) {
                LOG.debug("Failed to enumerate schemas for datasource " + dbDs.getName(), ex);
            }
        }
        return namespaces;
    }

    private @NotNull List<SchemaDescriptor> collectSchemas(@NotNull DbDataSource dbDs,
                                                           @Nullable LocalDataSource local) {
        Map<String, SchemaDescriptor> schemas = new LinkedHashMap<>();
        for (DasNamespace ns : collectNamespaceObjects(dbDs, local)) {
            addSchemaDescriptor(schemas, ns);
        }
        // Fallback: if the DataSource has not been introspected yet, surface the database/schema
        // declared directly in its JDBC URL so the Schema box is not blank on first open.
        if (schemas.isEmpty() && local != null && local.getUrl() != null) {
            JdbcUrlParser.ParsedJdbcUrl parsed = JdbcUrlParser.parse(local.getUrl());
            if (parsed != null) {
                String urlDb = parsed.schema() != null && !parsed.schema().isBlank()
                    ? parsed.schema()
                    : parsed.database();
                if (urlDb != null && !urlDb.isBlank()) {
                    schemas.putIfAbsent(urlDb, new SchemaDescriptor(urlDb, urlDb, DatabaseIcons.Schema));
                }
            }
        }
        List<SchemaDescriptor> list = new ArrayList<>(schemas.values());
        list.sort(Comparator.comparing(SchemaDescriptor::displayName, String.CASE_INSENSITIVE_ORDER));
        return list;
    }

    private static void addSchemaDescriptor(@NotNull Map<String, SchemaDescriptor> target,
                                            @Nullable DasNamespace ns) {
        if (ns == null || ns.getName() == null || ns.getName().isBlank()) {
            return;
        }
        String display = buildSchemaDisplayName(ns);
        if (!display.isBlank()) {
            target.putIfAbsent(display, new SchemaDescriptor(display, display, DatabaseIcons.Schema));
        }
    }

    private static @Nullable String normalizeGroupPath(@Nullable String rawGroupName) {
        if (rawGroupName == null) {
            return null;
        }
        String trimmed = rawGroupName.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    @Override
    public @Nullable String suggestFormatterDialect(@NotNull String dataSourceId) {
        DbDataSource dbDs = findDbDataSource(dataSourceId);
        if (dbDs == null) {
            return null;
        }
        LocalDataSource local = DbImplUtilCore.getLocalDataSource(dbDs);
        if (local == null) {
            return null;
        }
        Dbms dbms = local.getDbms();
        if (dbms != null) {
            if (dbms.isMysql()) {
                return "mysql";
            }
            if (dbms.isPostgres()) {
                return "postgresql";
            }
            if (dbms.isOracle()) {
                return "oracle";
            }
            if (dbms.isSqlite()) {
                return "sqlite";
            }
            if (dbms.isH2()) {
                return "h2";
            }
            if (dbms.isDb2()) {
                return "db2";
            }
            if (dbms.isClickHouse()) {
                return "clickhouse";
            }
            String name = dbms.getName() == null ? "" : dbms.getName().toLowerCase(Locale.ROOT);
            if (name.contains("mssql") || name.contains("sqlserver")) {
                return "sqlserver";
            }
            if (name.contains("maria")) {
                return "mariadb";
            }
            if (name.contains("snowflake")) {
                return "snowflake";
            }
            if (name.contains("bigquery")) {
                return "bigquery";
            }
            if (name.contains("doris")) {
                return "doris";
            }
            if (name.contains("starrocks")) {
                return "starrocks";
            }
            if (name.contains("dameng") || name.equals("dm")) {
                return "dm";
            }
        }
        String url = local.getUrl();
        if (url != null) {
            String lower = url.toLowerCase(Locale.ROOT);
            if (lower.contains(":mysql") || lower.contains(":mariadb") || lower.contains(":oceanbase")) {
                return "mysql";
            }
            if (lower.contains(":postgresql") || lower.contains(":postgres") || lower.contains(":kingbase")) {
                return "postgresql";
            }
            if (lower.contains(":oracle")) {
                return "oracle";
            }
            if (lower.contains(":dm:")) {
                return "dm";
            }
            if (lower.contains(":sqlserver")) {
                return "sqlserver";
            }
            if (lower.contains(":sqlite")) {
                return "sqlite";
            }
            if (lower.contains(":h2:")) {
                return "h2";
            }
        }
        return null;
    }

    @Override
    public @NotNull SqlExecutionOutcome executeSql(@NotNull SqlExecutionRequest request,
                                                   @Nullable Consumer<Runnable> cancelHookRegistrar) {
        long startNs = System.nanoTime();
        DbDataSource dbDs = findDbDataSource(request.dataSourceId());
        if (dbDs == null) {
            return SqlExecutionOutcome.failure("Data source not found: " + request.dataSourceId(), elapsedMs(startNs));
        }
        LocalDataSource local = DbImplUtilCore.getLocalDataSource(dbDs);
        if (local == null) {
            return SqlExecutionOutcome.failure("Selected data source is not a JDBC local data source.", elapsedMs(startNs));
        }

        DasNamespace selectedNs = findNamespace(dbDs, request.schemaKey());
        SearchPath searchPath = selectedNs != null ? DbImplUtilCore.getSearchPath(dbDs, selectedNs) : null;
        ObjectPath destination = searchPath != null ? searchPath.getCurrent() : null;

        DatabaseConnectionManager.Builder builder = DatabaseConnectionManager.getInstance()
            .build(project, local)
            .setAskPassword(true);
        if (destination != null) {
            builder.setDestination(destination);
        }

        try (GuardedRef<DatabaseConnection> connRef = builder.createBlocking()) {
            DatabaseConnection dbConn = connRef.get();
            if (dbConn == null) {
                return SqlExecutionOutcome.failure("Failed to acquire database connection.", elapsedMs(startNs));
            }
            if (searchPath != null) {
                try {
                    DbImplUtil.switchSchemaThroughJdbc(searchPath, dbConn, local);
                } catch (SQLException | RuntimeException ex) {
                    LOG.debug("Schema switch skipped/failed for " + request.schemaKey(), ex);
                }
            }
            RemoteConnection remoteConn = dbConn.getRemoteConnection();
            if (remoteConn == null) {
                return SqlExecutionOutcome.failure("Remote JDBC connection is unavailable.", elapsedMs(startNs));
            }
            RemoteStatement stmt = remoteConn.createStatement();
            if (cancelHookRegistrar != null) {
                cancelHookRegistrar.accept(() -> {
                    try {
                        stmt.cancel();
                    } catch (Exception ignored) {
                    }
                });
            }
            try {
                int maxRows = request.maxRows();
                if (maxRows > 0) {
                    try {
                        stmt.setMaxRows(maxRows + 1);
                    } catch (SQLException | RemoteException ignored) {
                        // Some drivers do not support setMaxRows; enforce limit while iterating below
                    }
                }
                boolean hasResultSet = stmt.execute(request.sql());
                if (hasResultSet) {
                    RemoteResultSet rs = stmt.getResultSet();
                    if (rs == null) {
                        return SqlExecutionOutcome.resultSet(List.of(), List.of(), List.of(), false, elapsedMs(startNs));
                    }
                    try {
                        return readResultSet(rs, maxRows, startNs);
                    } finally {
                        try {
                            rs.close();
                        } catch (Exception ignored) {
                        }
                    }
                } else {
                    int updateCount = stmt.getUpdateCount();
                    return SqlExecutionOutcome.updateCount(Math.max(0, updateCount), elapsedMs(startNs));
                }
            } finally {
                try {
                    stmt.close();
                } catch (Exception ignored) {
                }
            }
        } catch (Throwable ex) {
            return SqlExecutionOutcome.failure(formatExecutionError(ex), elapsedMs(startNs));
        }
    }

    @Override
    public boolean openInConsole(@NotNull String dataSourceId,
                                 @Nullable String schemaKey,
                                 @NotNull String sql) {
        DbDataSource dbDs = findDbDataSource(dataSourceId);
        if (dbDs == null) {
            return false;
        }
        LocalDataSource local = DbImplUtilCore.getLocalDataSource(dbDs);
        if (local == null) {
            return false;
        }
        DasObject namespace = findNamespace(dbDs, schemaKey);
        return DbUIUtil.openInConsole(project, local, namespace, sql, false) != null;
    }

    private static @NotNull SqlExecutionOutcome readResultSet(@NotNull RemoteResultSet rs,
                                                              int maxRows,
                                                              long startNs) throws RemoteException, SQLException {
        RemoteResultSetMetaData meta = rs.getMetaData();
        int colCount = meta != null ? meta.getColumnCount() : 0;
        List<String> colNames = new ArrayList<>(colCount);
        List<String> colTypes = new ArrayList<>(colCount);
        for (int i = 1; i <= colCount; i++) {
            String label = meta.getColumnLabel(i);
            if (label == null || label.isBlank()) {
                label = meta.getColumnName(i);
            }
            colNames.add(label != null ? label : ("col_" + i));
            String typeName = meta.getColumnTypeName(i);
            colTypes.add(typeName != null ? typeName : "");
        }

        List<List<String>> rows = new ArrayList<>();
        boolean truncated = false;
        while (rs.next()) {
            if (maxRows > 0 && rows.size() >= maxRows) {
                truncated = true;
                break;
            }
            List<String> row = new ArrayList<>(colCount);
            for (int i = 1; i <= colCount; i++) {
                row.add(formatCellValue(rs, i));
            }
            rows.add(row);
        }
        return SqlExecutionOutcome.resultSet(colNames, colTypes, rows, truncated, elapsedMs(startNs));
    }

    private static @Nullable String formatCellValue(@NotNull RemoteResultSet rs, int colIndex) {
        try {
            Object val = rs.getObject(colIndex);
            if (val == null) {
                return null;
            }
            if (val instanceof byte[] bytes) {
                return formatBytesPreview(bytes);
            }
            return String.valueOf(val);
        } catch (Throwable ex) {
            try {
                return rs.getString(colIndex);
            } catch (Throwable ignored) {
                return "<error: " + ex.getMessage() + ">";
            }
        }
    }

    private static @NotNull String formatBytesPreview(byte[] bytes) {
        int limit = Math.min(bytes.length, MAX_HEX_PREVIEW_BYTES);
        StringBuilder sb = new StringBuilder(limit * 2 + 16);
        sb.append("0x");
        for (int i = 0; i < limit; i++) {
            sb.append(String.format("%02X", bytes[i]));
        }
        if (bytes.length > limit) {
            sb.append("... (").append(bytes.length).append(" bytes)");
        }
        return sb.toString();
    }

    private @Nullable DbDataSource findDbDataSource(@NotNull String dataSourceId) {
        DbPsiFacade facade = DbPsiFacade.getInstance(project);
        if (facade == null) {
            return null;
        }
        for (DbDataSource dbDs : facade.getDataSources()) {
            LocalDataSource local = DbImplUtilCore.getLocalDataSource(dbDs);
            if (local != null && Objects.equals(dataSourceId, local.getUniqueId())) {
                return dbDs;
            }
        }
        return null;
    }

    private static @Nullable DasNamespace findNamespace(@NotNull DbDataSource dbDs, @Nullable String schemaKey) {
        if (schemaKey == null || schemaKey.isBlank()) {
            return null;
        }
        try {
            JBIterable<? extends DasNamespace> iterable = DasUtil.getSchemas(dbDs);
            if (iterable != null) {
                for (DasNamespace ns : iterable) {
                    if (ns != null && schemaKey.equals(buildSchemaDisplayName(ns))) {
                        return ns;
                    }
                }
            }
        } catch (RuntimeException ignored) {
        }
        try {
            LocalDataSource local = DbImplUtilCore.getLocalDataSource(dbDs);
            TreePattern scope = local != null ? local.getIntrospectionScope() : null;
            if (scope != null) {
                JBIterable<? extends DasNamespace> visible = DbImplUtilCore.getNamespaces(dbDs, scope);
                if (visible != null) {
                    for (DasNamespace ns : visible) {
                        if (ns != null && schemaKey.equals(buildSchemaDisplayName(ns))) {
                            return ns;
                        }
                    }
                }
            }
        } catch (RuntimeException ignored) {
        }
        return null;
    }

    private static @NotNull String buildSchemaDisplayName(@NotNull DasNamespace ns) {
        String name = ns.getName() == null ? "" : ns.getName();
        DasObject parent = ns.getDasParent();
        if (parent instanceof DasNamespace parentNs && parentNs.getName() != null && !parentNs.getName().isBlank()) {
            return parentNs.getName() + "." + name;
        }
        return name;
    }

    private static @NotNull String formatExecutionError(@NotNull Throwable ex) {
        Throwable root = ex;
        while (root.getCause() != null && root.getCause() != root) {
            if (root instanceof SQLException) {
                break;
            }
            root = root.getCause();
        }
        if (root instanceof SQLException sqlEx) {
            StringBuilder sb = new StringBuilder();
            if (sqlEx.getSQLState() != null && !sqlEx.getSQLState().isBlank()) {
                sb.append('[').append(sqlEx.getSQLState()).append("] ");
            }
            if (sqlEx.getErrorCode() != 0) {
                sb.append("(Code ").append(sqlEx.getErrorCode()).append(") ");
            }
            sb.append(sqlEx.getMessage() != null ? sqlEx.getMessage() : sqlEx.toString());
            return sb.toString();
        }
        String msg = root.getMessage();
        return (msg == null || msg.isBlank()) ? root.getClass().getSimpleName() : msg;
    }

    private static long elapsedMs(long startNs) {
        return Math.max(0L, (System.nanoTime() - startNs) / 1_000_000L);
    }
}
