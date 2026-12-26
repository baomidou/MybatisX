package com.baomidou.plugin.idea.mybatisx.datasource.exec;

import com.baomidou.plugin.idea.mybatisx.datasource.exec.StandaloneConnectionManager.ManagedJdbcConnection;
import com.baomidou.plugin.idea.mybatisx.datasource.model.DbmsType;
import com.baomidou.plugin.idea.mybatisx.datasource.model.JdbcUrlComposer;
import com.baomidou.plugin.idea.mybatisx.datasource.model.MybatisXDataSourceConfig;
import com.baomidou.plugin.idea.mybatisx.datasource.model.SecretMasker;
import com.baomidou.plugin.idea.mybatisx.datasource.model.UrlParamEntry;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.MybatisXDataSourceState;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.SqlSchemaMetadata;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlSchemaSwitchPlanner;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.SqlColumnCommentQueryHelper;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.TableKeyInfo;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.SqlTableReferenceExtractor;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigDecimal;
import java.sql.Blob;
import java.sql.Clob;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;

/**
 * Pure-JDBC implementation of {@link SqlExecutionBridge} backed by MyBatisX standalone
 * DataSources ({@link MybatisXDataSourceState}).
 * <p>
 * IMPORTANT: Contains ZERO {@code com.intellij.database.*} imports so IntelliJ IDEA Community
 * Edition and environments without DataGrip run with full SQL execution, result grids,
 * data extractors, schema switching, and metadata completion.
 */
public final class MybatisXStandaloneSqlExecutionBridge implements SqlExecutionBridge {

    private static final Logger LOG = Logger.getInstance(MybatisXStandaloneSqlExecutionBridge.class);
    private static final int MAX_HEX_PREVIEW_BYTES = 32;

    private final Project project;
    private final StandaloneMetadataCache metadataCache = new StandaloneMetadataCache();

    public MybatisXStandaloneSqlExecutionBridge(@NotNull Project project) {
        this.project = project;
    }

    public @NotNull StandaloneMetadataCache getMetadataCache() {
        return metadataCache;
    }

    @Override
    public boolean isDatabasePluginAvailable() {
        return false;
    }

    @Override
    public boolean supportsOpenInConsole(@NotNull String dataSourceId) {
        return false;
    }

    @Override
    public @NotNull List<DataSourceDescriptor> listDataSources() {
        MybatisXDataSourceState state = MybatisXDataSourceState.getInstance();
        List<MybatisXDataSourceConfig> configs = state.getDataSources();
        List<DataSourceDescriptor> result = new ArrayList<>(configs.size());
        for (MybatisXDataSourceConfig cfg : configs) {
            if (cfg == null) {
                continue;
            }
            List<UrlParamEntry> defaults = state.getEffectiveDefaultUrlParams(cfg.getDbmsTypeOption());
            String maskedUrl = JdbcUrlComposer.composeMaskedDisplayUrl(cfg, defaults);
            String name = cfg.getName().isBlank() ? cfg.getId() : cfg.getName();
            String groupPath = cfg.getGroupPath().isBlank() ? null : cfg.getGroupPath();
            List<SchemaDescriptor> schemas = metadataCache.getSchemas(cfg);
            result.add(new DataSourceDescriptor(
                cfg.getId(),
                name,
                cfg.getDbmsTypeOption().getDisplayName(),
                maskedUrl,
                cfg.isReadOnly(),
                AllIcons.Nodes.DataTables,
                groupPath,
                schemas
            ));
        }
        return result;
    }

    @Override
    public @NotNull List<SchemaDescriptor> listSchemas(@NotNull String dataSourceId) {
        MybatisXDataSourceConfig cfg = MybatisXDataSourceState.getInstance().findById(dataSourceId);
        if (cfg == null) {
            return List.of();
        }
        return metadataCache.getSchemas(cfg);
    }

    @Override
    public @NotNull List<TableDescriptor> listTables(@NotNull String dataSourceId, @Nullable String schemaKey) {
        return metadataCache.getTables(dataSourceId, schemaKey);
    }

    @Override
    public @NotNull List<ColumnDescriptor> listColumns(@NotNull String dataSourceId,
                                                       @Nullable String schemaKey,
                                                       @NotNull String tableName) {
        return metadataCache.getColumns(dataSourceId, schemaKey, tableName);
    }

    @Override
    public @NotNull List<RoutineDescriptor> listRoutines(@NotNull String dataSourceId, @Nullable String schemaKey) {
        return metadataCache.getRoutines(dataSourceId, schemaKey);
    }

    @Override
    public @NotNull Map<String, Map<String, Integer>> matchTablesByDataSource(@NotNull Collection<String> tableNames) {
        return metadataCache.matchTablesByDataSource(tableNames, "");
    }

    @Override
    public void triggerMetadataRefresh(@NotNull String dataSourceId, @Nullable Runnable onRefreshed) {
        triggerMetadataRefresh(dataSourceId, null, true, onRefreshed);
    }

    @Override
    public void triggerMetadataRefresh(@NotNull String dataSourceId,
                                       @Nullable String schemaKey,
                                       boolean force,
                                       @Nullable Runnable onRefreshed) {
        MybatisXDataSourceConfig cfg = MybatisXDataSourceState.getInstance().findById(dataSourceId);
        if (cfg == null) {
            return;
        }
        metadataCache.refreshAsync(project, cfg, schemaKey, force, onRefreshed);
    }

    @Override
    public boolean isMetadataRefreshing(@NotNull String dataSourceId) {
        return metadataCache.isRefreshing(dataSourceId);
    }

    @Override
    public int getLoadedTableCount(@NotNull String dataSourceId, @Nullable String schemaKey) {
        return metadataCache.getLoadedTableCount(dataSourceId, schemaKey);
    }

    @Override
    public @NotNull SqlSchemaMetadata resolveSchemaMetadata(@NotNull String dataSourceId,
                                                            @Nullable String schemaKey) {
        return metadataCache.resolveSchemaMetadata(dataSourceId, schemaKey);
    }

    @Override
    public @Nullable String suggestFormatterDialect(@NotNull String dataSourceId) {
        MybatisXDataSourceConfig cfg = MybatisXDataSourceState.getInstance().findById(dataSourceId);
        if (cfg == null) {
            return null;
        }
        DbmsType dbms = cfg.getDbmsTypeOption();
        if (dbms == DbmsType.CUSTOM) {
            DbmsType detected = DbmsType.detectFromUrl(cfg.getCustomJdbcUrl());
            return detected.getFormatterDialect();
        }
        return dbms.getFormatterDialect();
    }

    @Override
    public @Nullable String getDatabaseVersion(@NotNull String dataSourceId) {
        return metadataCache.getDatabaseVersion(dataSourceId);
    }

    @Override
    public @NotNull SqlExecutionOutcome executeSql(@NotNull SqlExecutionRequest request,
                                                   @Nullable Consumer<Runnable> cancelHookRegistrar) {
        long startNs = System.nanoTime();
        MybatisXDataSourceState state = MybatisXDataSourceState.getInstance();
        MybatisXDataSourceConfig config = state.findById(request.dataSourceId());
        if (config == null) {
            return SqlExecutionOutcome.failure("Data source not found: " + request.dataSourceId(), elapsedMs(startNs));
        }

        List<UrlParamEntry> defaults = state.getEffectiveDefaultUrlParams(config.getDbmsTypeOption());
        String dialectId = suggestFormatterDialect(config.getId());

        try (ManagedJdbcConnection managed = StandaloneConnectionManager.openConnection(
            project, config, defaults, null, true, true
        )) {
            Connection conn = managed.getConnection();
            try {
                String detectedVer = StandaloneMetadataCache.detectDatabaseVersion(conn, conn.getMetaData(), config.getDbmsTypeOption());
                metadataCache.recordDetectedVersion(config.getId(), detectedVer);
            } catch (Throwable ignored) {
            }
            applySchemaSwitch(conn, config.getDbmsTypeOption(), dialectId, request.schemaKey());

            try (Statement stmt = conn.createStatement()) {
                if (cancelHookRegistrar != null) {
                    cancelHookRegistrar.accept(() -> {
                        try {
                            stmt.cancel();
                        } catch (Exception ignored) {
                        }
                    });
                }
                if (config.getQueryTimeoutSeconds() > 0) {
                    try {
                        stmt.setQueryTimeout(config.getQueryTimeoutSeconds());
                    } catch (SQLException | RuntimeException ignored) {
                    }
                }
                int maxRows = request.maxRows();
                if (maxRows > 0) {
                    try {
                        stmt.setMaxRows(maxRows + 1);
                    } catch (SQLException | RuntimeException ignored) {
                    }
                }

                boolean hasResultSet = stmt.execute(request.sql());
                if (!metadataCache.hasSnapshot(config.getId())) {
                    metadataCache.refreshAsync(project, config, null);
                }

                if (hasResultSet) {
                    try (ResultSet rs = stmt.getResultSet()) {
                        if (rs == null) {
                            return SqlExecutionOutcome.resultSet(List.of(), List.of(), List.of(), false, elapsedMs(startNs));
                        }
                        return readResultSet(conn, config.getDbmsTypeOption().usesCatalogAsSchema(), rs, maxRows, startNs, request.schemaKey(), request.sql(), dialectId);
                    }
                } else {
                    int updateCount = stmt.getUpdateCount();
                    return SqlExecutionOutcome.updateCount(Math.max(0, updateCount), elapsedMs(startNs));
                }
            } catch (Throwable ex) {
                String safeErr = SecretMasker.maskExceptionMessage(formatSqlError(ex), managed.getRuntimeSecrets());
                return SqlExecutionOutcome.failure(safeErr, elapsedMs(startNs));
            }
        } catch (Throwable ex) {
            String safeErr = SecretMasker.maskExceptionMessage(formatSqlError(ex), List.of());
            return SqlExecutionOutcome.failure(safeErr, elapsedMs(startNs));
        }
    }

    @Override
    public boolean openInConsole(@NotNull String dataSourceId,
                                 @Nullable String schemaKey,
                                 @NotNull String sql) {
        return false;
    }

    private static void applySchemaSwitch(@NotNull Connection conn,
                                          @NotNull DbmsType dbms,
                                          @Nullable String dialectKey,
                                          @Nullable String schemaKey) {
        if (schemaKey == null || schemaKey.isBlank()) {
            return;
        }
        String trimmed = schemaKey.trim();
        try {
            if (dbms.usesCatalogAsSchema()) {
                conn.setCatalog(trimmed);
            } else {
                conn.setSchema(trimmed);
            }
        } catch (SQLException | RuntimeException ex) {
            LOG.debug("JDBC setCatalog/setSchema skipped for " + trimmed + ": " + ex.getMessage());
        }

        List<String> switchStatements = SqlSchemaSwitchPlanner.buildSwitchStatements(
            dialectKey, trimmed, null, null
        );
        for (String switchSql : switchStatements) {
            try (Statement st = conn.createStatement()) {
                st.execute(switchSql);
            } catch (SQLException | RuntimeException ex) {
                LOG.debug("Explicit schema switch statement skipped [" + switchSql + "]: " + ex.getMessage());
            }
        }
    }

    private static @NotNull SqlExecutionOutcome readResultSet(@NotNull Connection conn,
                                                              boolean useCatalogAsSchema,
                                                              @NotNull ResultSet rs,
                                                              int maxRows,
                                                              long startNs,
                                                              @Nullable String schemaKey,
                                                              @NotNull String executedSql,
                                                              @Nullable String dialectId) throws SQLException {
        ResultSetMetaData meta = rs.getMetaData();
        int colCount = meta != null ? meta.getColumnCount() : 0;
        List<String> colNames = new ArrayList<>(colCount);
        List<String> colOriginNames = new ArrayList<>(colCount);
        List<String> colOriginSchemas = new ArrayList<>(colCount);
        List<String> colTypes = new ArrayList<>(colCount);
        List<Integer> colJdbcTypes = new ArrayList<>(colCount);
        List<String> colTableNames = new ArrayList<>(colCount);
        List<Boolean> colComputed = new ArrayList<>(colCount);
        List<Boolean> colGenerated = new ArrayList<>(colCount);
        Set<String> distinctTables = new LinkedHashSet<>();
        String inferredSchema = null;

        for (int i = 1; i <= colCount; i++) {
            final int colIdx = i;
            String label = safeMetaString(() -> meta.getColumnLabel(colIdx));
            String rawColName = safeMetaString(() -> meta.getColumnName(colIdx));
            String origColName = invokeMetaString(meta, "getOriginalName", colIdx);
            if (label == null || label.isBlank()) {
                label = rawColName;
            }
            colNames.add(label != null ? label : ("col_" + colIdx));
            String effectiveOrigCol = (origColName != null && !origColName.isBlank())
                ? origColName.trim()
                : (rawColName != null ? rawColName.trim() : "");
            colOriginNames.add(effectiveOrigCol);
            String typeName = safeMetaString(() -> meta.getColumnTypeName(colIdx));
            colTypes.add(typeName != null ? typeName : "");
            colJdbcTypes.add(safeMetaInt(() -> meta.getColumnType(colIdx), Types.OTHER));
            String origTableName = invokeMetaString(meta, "getOriginalTableName", colIdx);
            String tableName = (origTableName != null && !origTableName.isBlank())
                ? origTableName
                : safeMetaString(() -> meta.getTableName(colIdx));
            String normalizedTable = tableName != null ? tableName.trim() : "";
            colTableNames.add(normalizedTable);
            if (!normalizedTable.isEmpty()) {
                distinctTables.add(normalizedTable);
            }
            String colSchema = safeMetaString(() -> meta.getSchemaName(colIdx));
            if (colSchema == null || colSchema.isBlank()) {
                colSchema = safeMetaString(() -> meta.getCatalogName(colIdx));
            }
            String normalizedColSchema = colSchema != null ? colSchema.trim() : "";
            colOriginSchemas.add(normalizedColSchema);
            if (inferredSchema == null && !normalizedColSchema.isEmpty()) {
                inferredSchema = normalizedColSchema;
            }
            colComputed.add(false);
            colGenerated.add(safeMetaBool(() -> meta.isAutoIncrement(colIdx)));
        }

        String inferredTable = null;
        if (distinctTables.size() == 1) {
            inferredTable = distinctTables.iterator().next();
        } else if (distinctTables.isEmpty()) {
            List<SqlTableReferenceExtractor.SqlTableRef> refs = SqlTableReferenceExtractor.extractFromRawText(executedSql);
            if (refs.size() == 1) {
                inferredTable = refs.get(0).tableName();
                if (inferredSchema == null && refs.get(0).schemaQualifier() != null && !refs.get(0).schemaQualifier().isBlank()) {
                    inferredSchema = refs.get(0).schemaQualifier();
                }
            }
        }
        if (inferredSchema == null && schemaKey != null && !schemaKey.isBlank()) {
            inferredSchema = schemaKey.trim();
        }

        List<List<String>> displayRows = new ArrayList<>();
        List<List<Object>> rawRows = new ArrayList<>();
        boolean truncated = false;
        while (rs.next()) {
            if (maxRows > 0 && displayRows.size() >= maxRows) {
                truncated = true;
                break;
            }
            List<String> displayRow = new ArrayList<>(colCount);
            List<Object> rawRow = new ArrayList<>(colCount);
            for (int i = 1; i <= colCount; i++) {
                Object safeRaw = readSafeRawValue(rs, i);
                rawRow.add(safeRaw);
                displayRow.add(formatRawCellValue(safeRaw));
            }
            displayRows.add(displayRow);
            rawRows.add(rawRow);
        }

        List<TableKeyInfo> tableKeys = readTableKeys(conn, useCatalogAsSchema, inferredSchema, inferredTable);

        return SqlExecutionOutcome.resultSetRich(
            colNames, colTypes, displayRows, truncated, elapsedMs(startNs),
            colJdbcTypes, colTableNames, colComputed, colGenerated, rawRows,
            inferredTable, inferredSchema, dialectId, tableKeys, colOriginNames, colOriginSchemas
        );
    }

    @Override
    public @NotNull ColumnCommentLookupResult fetchColumnComments(@NotNull String dataSourceId,
                                                                  @Nullable String defaultSchemaKey,
                                                                  @NotNull Collection<TableColumnLookup> tables) {
        if (tables.isEmpty()) {
            return ColumnCommentLookupResult.empty();
        }
        Map<String, Map<String, String>> commentsByTable = new LinkedHashMap<>();
        boolean metadataAccessible = false;
        boolean permissionDenied = false;
        String failureReason = null;

        List<TableColumnLookup> distinctTables = new ArrayList<>();
        Set<String> seenKeys = new LinkedHashSet<>();
        for (TableColumnLookup req : tables) {
            if (req == null || req.tableName().isBlank()) {
                continue;
            }
            String sch = (req.schemaName() != null && !req.schemaName().isBlank())
                ? req.schemaName().trim()
                : (defaultSchemaKey != null && !defaultSchemaKey.isBlank() ? defaultSchemaKey.trim() : null);
            String tbl = req.tableName().trim();
            String key = (sch == null ? "" : sch.toLowerCase(Locale.ROOT)) + "|" + tbl.toLowerCase(Locale.ROOT);
            if (seenKeys.add(key)) {
                distinctTables.add(new TableColumnLookup(sch, tbl));
            }
        }
        if (distinctTables.isEmpty()) {
            return ColumnCommentLookupResult.empty();
        }

        // Strategy 1: Cached StandaloneMetadataCache (0 network I/O)
        for (TableColumnLookup req : distinctTables) {
            List<ColumnDescriptor> cachedCols = metadataCache.getColumns(dataSourceId, req.schemaName(), req.tableName());
            if (!cachedCols.isEmpty()) {
                metadataAccessible = true;
                for (ColumnDescriptor col : cachedCols) {
                    SqlColumnCommentQueryHelper.putComment(commentsByTable, req.tableName(), col.name(), col.comment());
                }
            }
        }

        List<TableColumnLookup> missingTables = collectTablesWithoutComments(distinctTables, commentsByTable);
        if (missingTables.isEmpty()) {
            return new ColumnCommentLookupResult(commentsByTable, metadataAccessible, false, null);
        }

        MybatisXDataSourceState state = MybatisXDataSourceState.getInstance();
        MybatisXDataSourceConfig config = state.findById(dataSourceId);
        if (config == null) {
            return new ColumnCommentLookupResult(commentsByTable, metadataAccessible, permissionDenied, "Data source not found: " + dataSourceId);
        }
        List<UrlParamEntry> defaults = state.getEffectiveDefaultUrlParams(config.getDbmsTypeOption());
        String dialectId = suggestFormatterDialect(config.getId());
        SqlColumnCommentQueryHelper.DialectFamily family = SqlColumnCommentQueryHelper.classifyDialect(dialectId);

        try (ManagedJdbcConnection managed = StandaloneConnectionManager.openConnection(
            project, config, defaults, null, true, true
        )) {
            Connection conn = managed.getConnection();
            applySchemaSwitch(conn, config.getDbmsTypeOption(), dialectId, defaultSchemaKey);

            // Strategy 2: Dialect system catalog queries grouped by schema
            Map<String, List<String>> bySchema = new LinkedHashMap<>();
            for (TableColumnLookup req : missingTables) {
                String key = req.schemaName() != null ? req.schemaName() : "";
                bySchema.computeIfAbsent(key, k -> new ArrayList<>()).add(req.tableName());
            }
            for (Map.Entry<String, List<String>> entry : bySchema.entrySet()) {
                String sch = entry.getKey().isEmpty() ? null : entry.getKey();
                List<String> tblList = entry.getValue();
                for (String catalogSql : SqlColumnCommentQueryHelper.buildCatalogQueries(dialectId, sch, tblList)) {
                    try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery(catalogSql)) {
                        int rowHits = 0;
                        while (rs.next()) {
                            rowHits++;
                            SqlColumnCommentQueryHelper.putComment(
                                commentsByTable, rs.getString(1), rs.getString(2), rs.getString(3)
                            );
                        }
                        if (rowHits > 0) {
                            metadataAccessible = true;
                        }
                        if (allTablesHaveComments(tblList, commentsByTable)) {
                            break;
                        }
                    } catch (Throwable ex) {
                        if (SqlColumnCommentQueryHelper.isPermissionDeniedError(ex)) {
                            permissionDenied = true;
                            failureReason = SecretMasker.maskExceptionMessage(formatSqlError(ex), managed.getRuntimeSecrets());
                        }
                        LOG.debug("Standalone catalog comment query failed: " + ex.getMessage());
                    }
                }
            }

            // Strategy 3: MySQL-like SHOW FULL COLUMNS
            missingTables = collectTablesWithoutComments(distinctTables, commentsByTable);
            if (!missingTables.isEmpty() && family == SqlColumnCommentQueryHelper.DialectFamily.MYSQL_LIKE) {
                for (TableColumnLookup req : missingTables) {
                    String sql = SqlColumnCommentQueryHelper.buildMySqlShowFullColumnsSql(req.schemaName(), req.tableName());
                    try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery(sql)) {
                        int rowHits = 0;
                        while (rs.next()) {
                            rowHits++;
                            String col = safeJdbcString(rs, "Field", 1);
                            String comment = safeJdbcString(rs, "Comment", 9);
                            SqlColumnCommentQueryHelper.putComment(commentsByTable, req.tableName(), col, comment);
                        }
                        if (rowHits > 0) {
                            metadataAccessible = true;
                        }
                    } catch (Throwable ex) {
                        if (SqlColumnCommentQueryHelper.isPermissionDeniedError(ex)) {
                            permissionDenied = true;
                            failureReason = SecretMasker.maskExceptionMessage(formatSqlError(ex), managed.getRuntimeSecrets());
                        }
                    }
                }
            }

            // Strategy 4: SHOW CREATE TABLE (MySQL-like) or sqlite_master DDL parsing (SQLite)
            missingTables = collectTablesWithoutComments(distinctTables, commentsByTable);
            if (!missingTables.isEmpty() && (family == SqlColumnCommentQueryHelper.DialectFamily.MYSQL_LIKE
                || family == SqlColumnCommentQueryHelper.DialectFamily.SQLITE)) {
                for (TableColumnLookup req : missingTables) {
                    String ddlSql = family == SqlColumnCommentQueryHelper.DialectFamily.SQLITE
                        ? SqlColumnCommentQueryHelper.buildSqliteMasterSql(req.tableName())
                        : SqlColumnCommentQueryHelper.buildMySqlShowCreateTableSql(req.schemaName(), req.tableName());
                    try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery(ddlSql)) {
                        if (rs.next()) {
                            metadataAccessible = true;
                            String ddl = family == SqlColumnCommentQueryHelper.DialectFamily.SQLITE
                                ? rs.getString(1)
                                : rs.getString(2);
                            Map<String, String> parsed = family == SqlColumnCommentQueryHelper.DialectFamily.SQLITE
                                ? SqlColumnCommentQueryHelper.parseSqliteCreateTableComments(ddl)
                                : SqlColumnCommentQueryHelper.parseMySqlCreateTableComments(ddl);
                            for (Map.Entry<String, String> e : parsed.entrySet()) {
                                SqlColumnCommentQueryHelper.putComment(commentsByTable, req.tableName(), e.getKey(), e.getValue());
                            }
                        }
                    } catch (Throwable ex) {
                        if (SqlColumnCommentQueryHelper.isPermissionDeniedError(ex)) {
                            permissionDenied = true;
                            failureReason = SecretMasker.maskExceptionMessage(formatSqlError(ex), managed.getRuntimeSecrets());
                        }
                    }
                }
            }

            // Strategy 5: JDBC DatabaseMetaData.getColumns -> REMARKS
            missingTables = collectTablesWithoutComments(distinctTables, commentsByTable);
            if (!missingTables.isEmpty()) {
                try {
                    DatabaseMetaData dbMeta = conn.getMetaData();
                    if (dbMeta != null) {
                        boolean useCatalog = config.getDbmsTypeOption().usesCatalogAsSchema();
                        for (TableColumnLookup req : missingTables) {
                            String cat = useCatalog ? req.schemaName() : null;
                            String sch = useCatalog ? null : req.schemaName();
                            try (ResultSet rs = dbMeta.getColumns(cat, sch, req.tableName(), "%")) {
                                int rowHits = 0;
                                while (rs.next()) {
                                    rowHits++;
                                    String col = safeJdbcString(rs, "COLUMN_NAME", 4);
                                    String remarks = safeJdbcString(rs, "REMARKS", 12);
                                    SqlColumnCommentQueryHelper.putComment(commentsByTable, req.tableName(), col, remarks);
                                }
                                if (rowHits > 0) {
                                    metadataAccessible = true;
                                }
                            } catch (Throwable ex) {
                                if (SqlColumnCommentQueryHelper.isPermissionDeniedError(ex)) {
                                    permissionDenied = true;
                                    failureReason = SecretMasker.maskExceptionMessage(formatSqlError(ex), managed.getRuntimeSecrets());
                                }
                            }
                        }
                    }
                } catch (Throwable ex) {
                    if (SqlColumnCommentQueryHelper.isPermissionDeniedError(ex)) {
                        permissionDenied = true;
                        failureReason = SecretMasker.maskExceptionMessage(formatSqlError(ex), managed.getRuntimeSecrets());
                    }
                }
            }
        } catch (Throwable ex) {
            if (SqlColumnCommentQueryHelper.isPermissionDeniedError(ex)) {
                permissionDenied = true;
            }
            failureReason = SecretMasker.maskExceptionMessage(formatSqlError(ex), List.of());
            LOG.debug("Standalone live column comment lookup failed: " + ex.getMessage());
        }

        return new ColumnCommentLookupResult(commentsByTable, metadataAccessible, permissionDenied, failureReason);
    }

    private static @NotNull List<TableColumnLookup> collectTablesWithoutComments(
        @NotNull List<TableColumnLookup> all,
        @NotNull Map<String, Map<String, String>> commentsByTable
    ) {
        List<TableColumnLookup> missing = new ArrayList<>();
        for (TableColumnLookup req : all) {
            Map<String, String> found = commentsByTable.get(req.tableName().toLowerCase(Locale.ROOT));
            if (found == null || found.isEmpty()) {
                missing.add(req);
            }
        }
        return missing;
    }

    private static boolean allTablesHaveComments(@NotNull List<String> tables,
                                                 @NotNull Map<String, Map<String, String>> commentsByTable) {
        for (String t : tables) {
            Map<String, String> found = commentsByTable.get(t.toLowerCase(Locale.ROOT));
            if (found == null || found.isEmpty()) {
                return false;
            }
        }
        return true;
    }

    private static @Nullable String safeJdbcString(@NotNull ResultSet rs,
                                                   @NotNull String columnLabel,
                                                   int fallbackIndex) {
        try {
            return rs.getString(columnLabel);
        } catch (Throwable ignored) {
            try {
                return rs.getString(fallbackIndex);
            } catch (Throwable ignored2) {
                return null;
            }
        }
    }

    private static @Nullable String invokeMetaString(@NotNull ResultSetMetaData meta,
                                                     @NotNull String methodName,
                                                     int colIndex) {
        try {
            Object res = meta.getClass().getMethod(methodName, int.class).invoke(meta, colIndex);
            return res instanceof String s ? s : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static @NotNull List<TableKeyInfo> readTableKeys(@NotNull Connection conn,
                                                             boolean useCatalogAsSchema,
                                                             @Nullable String schemaName,
                                                             @Nullable String tableName) {
        if (tableName == null || tableName.isBlank()) {
            return List.of();
        }
        try {
            DatabaseMetaData meta = conn.getMetaData();
            if (meta == null) {
                return List.of();
            }
            String effectiveSchema = schemaName;
            if (effectiveSchema == null || effectiveSchema.isBlank()) {
                effectiveSchema = useCatalogAsSchema ? safeMetaString(conn::getCatalog) : safeMetaString(conn::getSchema);
            }
            String cat = useCatalogAsSchema ? blankToNull(effectiveSchema) : null;
            String sch = useCatalogAsSchema ? null : blankToNull(effectiveSchema);
            String cleanTable = tableName.trim();

            List<TableKeyInfo> out = collectTableKeys(meta, cat, sch, cleanTable);
            if (out.isEmpty()) {
                String upper = cleanTable.toUpperCase(Locale.ROOT);
                if (!upper.equals(cleanTable)) {
                    out = collectTableKeys(meta, cat, sch != null ? sch.toUpperCase(Locale.ROOT) : null, upper);
                }
            }
            if (out.isEmpty()) {
                String lower = cleanTable.toLowerCase(Locale.ROOT);
                if (!lower.equals(cleanTable)) {
                    out = collectTableKeys(meta, cat, sch != null ? sch.toLowerCase(Locale.ROOT) : null, lower);
                }
            }
            return out;
        } catch (Throwable ignored) {
            return List.of();
        }
    }

    private static @NotNull List<TableKeyInfo> collectTableKeys(@NotNull DatabaseMetaData meta,
                                                                @Nullable String catalog,
                                                                @Nullable String schema,
                                                                @NotNull String table) {
        List<TableKeyInfo> out = new ArrayList<>();
        Set<String> seenSignatures = new LinkedHashSet<>();

        TreeMap<Integer, String> pkColumnsBySeq = new TreeMap<>();
        String pkName = null;
        try (ResultSet pkRs = meta.getPrimaryKeys(catalog, schema, table)) {
            while (pkRs.next()) {
                String col = pkRs.getString("COLUMN_NAME");
                if (col == null || col.isBlank()) {
                    continue;
                }
                int seq = pkRs.getInt("KEY_SEQ");
                pkColumnsBySeq.put(seq > 0 ? seq : pkColumnsBySeq.size() + 1, col.trim());
                if (pkName == null) {
                    pkName = blankToNull(pkRs.getString("PK_NAME"));
                }
            }
        } catch (SQLException ignored) {
        }
        if (!pkColumnsBySeq.isEmpty()) {
            TableKeyInfo pkInfo = new TableKeyInfo(
                pkName != null ? pkName : "PRIMARY",
                true,
                new ArrayList<>(pkColumnsBySeq.values())
            );
            if (seenSignatures.add(pkInfo.columnSignature())) {
                out.add(pkInfo);
            }
        }

        Map<String, TreeMap<Integer, String>> uniqueIndexes = new LinkedHashMap<>();
        try (ResultSet idxRs = meta.getIndexInfo(catalog, schema, table, true, true)) {
            while (idxRs.next()) {
                if (idxRs.getBoolean("NON_UNIQUE")) {
                    continue;
                }
                short type = idxRs.getShort("TYPE");
                if (type == DatabaseMetaData.tableIndexStatistic) {
                    continue;
                }
                String idxName = blankToNull(idxRs.getString("INDEX_NAME"));
                String col = blankToNull(idxRs.getString("COLUMN_NAME"));
                if (idxName == null || col == null) {
                    continue;
                }
                int pos = idxRs.getInt("ORDINAL_POSITION");
                TreeMap<Integer, String> cols = uniqueIndexes.computeIfAbsent(idxName, k -> new TreeMap<>());
                cols.put(pos > 0 ? pos : cols.size() + 1, col);
            }
        } catch (SQLException ignored) {
        }

        List<Map.Entry<String, TreeMap<Integer, String>>> sortedIndexes = new ArrayList<>(uniqueIndexes.entrySet());
        sortedIndexes.sort(Comparator.comparing(Map.Entry::getKey, String.CASE_INSENSITIVE_ORDER));
        for (Map.Entry<String, TreeMap<Integer, String>> entry : sortedIndexes) {
            if (entry.getValue().isEmpty()) {
                continue;
            }
            TableKeyInfo idxInfo = new TableKeyInfo(
                entry.getKey(),
                false,
                new ArrayList<>(entry.getValue().values())
            );
            if (seenSignatures.add(idxInfo.columnSignature())) {
                out.add(idxInfo);
            }
        }
        return out;
    }

    private static @Nullable String blankToNull(@Nullable String s) {
        if (s == null) {
            return null;
        }
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }

    private static @Nullable Object readSafeRawValue(@NotNull ResultSet rs, int colIndex) {
        try {
            Object val = rs.getObject(colIndex);
            if (val == null) {
                return null;
            }
            if (val instanceof Clob clob) {
                long len = Math.min(clob.length(), 65_536L);
                return clob.getSubString(1, (int) len);
            }
            if (val instanceof Blob blob) {
                long len = Math.min(blob.length(), MAX_HEX_PREVIEW_BYTES + 1L);
                return blob.getBytes(1, (int) len);
            }
            if (val instanceof Number
                || val instanceof Boolean
                || val instanceof String
                || val instanceof byte[]
                || val instanceof java.util.Date
                || val instanceof java.time.temporal.Temporal
                || val instanceof java.util.UUID) {
                return val;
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

    private static @Nullable String formatRawCellValue(@Nullable Object val) {
        if (val == null) {
            return null;
        }
        if (val instanceof byte[] bytes) {
            return formatBytesPreview(bytes);
        }
        if (val instanceof BigDecimal bd) {
            return bd.toPlainString();
        }
        return String.valueOf(val);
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

    private static @NotNull String formatSqlError(@NotNull Throwable ex) {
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

    @FunctionalInterface
    private interface SqlStringSupplier {
        String get() throws SQLException;
    }

    @FunctionalInterface
    private interface SqlIntSupplier {
        int get() throws SQLException;
    }

    @FunctionalInterface
    private interface SqlBoolSupplier {
        boolean get() throws SQLException;
    }

    private static @Nullable String safeMetaString(@NotNull SqlStringSupplier supplier) {
        try {
            return supplier.get();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static int safeMetaInt(@NotNull SqlIntSupplier supplier, int fallback) {
        try {
            return supplier.get();
        } catch (Throwable ignored) {
            return fallback;
        }
    }

    private static boolean safeMetaBool(@NotNull SqlBoolSupplier supplier) {
        try {
            return supplier.get();
        } catch (Throwable ignored) {
            return false;
        }
    }
}
