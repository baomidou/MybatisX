package com.baomidou.plugin.idea.mybatisx.datasource.exec;

import com.baomidou.plugin.idea.mybatisx.datasource.exec.StandaloneConnectionManager.ManagedJdbcConnection;
import com.baomidou.plugin.idea.mybatisx.datasource.model.DbmsType;
import com.baomidou.plugin.idea.mybatisx.datasource.model.JdbcUrlComposer;
import com.baomidou.plugin.idea.mybatisx.datasource.model.MybatisXDataSourceConfig;
import com.baomidou.plugin.idea.mybatisx.datasource.model.SecretMasker;
import com.baomidou.plugin.idea.mybatisx.datasource.model.UrlParamEntry;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.MybatisXDataSourceState;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlSchemaSwitchPlanner;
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
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
        MybatisXDataSourceConfig cfg = MybatisXDataSourceState.getInstance().findById(dataSourceId);
        if (cfg == null) {
            return;
        }
        metadataCache.refreshAsync(project, cfg, onRefreshed);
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
                        return readResultSet(rs, maxRows, startNs, request.schemaKey(), request.sql(), dialectId);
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

    private static @NotNull SqlExecutionOutcome readResultSet(@NotNull ResultSet rs,
                                                              int maxRows,
                                                              long startNs,
                                                              @Nullable String schemaKey,
                                                              @NotNull String executedSql,
                                                              @Nullable String dialectId) throws SQLException {
        ResultSetMetaData meta = rs.getMetaData();
        int colCount = meta != null ? meta.getColumnCount() : 0;
        List<String> colNames = new ArrayList<>(colCount);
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
            if (label == null || label.isBlank()) {
                label = safeMetaString(() -> meta.getColumnName(colIdx));
            }
            colNames.add(label != null ? label : ("col_" + colIdx));
            String typeName = safeMetaString(() -> meta.getColumnTypeName(colIdx));
            colTypes.add(typeName != null ? typeName : "");
            colJdbcTypes.add(safeMetaInt(() -> meta.getColumnType(colIdx), Types.OTHER));
            String tableName = safeMetaString(() -> meta.getTableName(colIdx));
            String normalizedTable = tableName != null ? tableName.trim() : "";
            colTableNames.add(normalizedTable);
            if (!normalizedTable.isEmpty()) {
                distinctTables.add(normalizedTable);
            }
            if (inferredSchema == null) {
                String colSchema = safeMetaString(() -> meta.getSchemaName(colIdx));
                if (colSchema != null && !colSchema.isBlank()) {
                    inferredSchema = colSchema.trim();
                } else {
                    String colCatalog = safeMetaString(() -> meta.getCatalogName(colIdx));
                    if (colCatalog != null && !colCatalog.isBlank()) {
                        inferredSchema = colCatalog.trim();
                    }
                }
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

        return SqlExecutionOutcome.resultSetRich(
            colNames, colTypes, displayRows, truncated, elapsedMs(startNs),
            colJdbcTypes, colTableNames, colComputed, colGenerated, rawRows,
            inferredTable, inferredSchema, dialectId
        );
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
