package com.baomidou.plugin.idea.mybatisx.sqlconvert.sample;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.ColumnDescriptor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.SqlExecutionOutcome;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.SqlExecutionRequest;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableSpec;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableType;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.sample.DbRecentSampleResult.SampleTuple;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.sample.SqlVariableColumnBindingExtractor.ExtractionResult;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.sample.SqlVariableColumnBindingExtractor.TableAliasBinding;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.sample.SqlVariableColumnBindingExtractor.VariableColumnBinding;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Samples recent real rows and per-variable distinct values from the selected DataSource.
 * <p>
 * Strategy:
 * <ol>
 *   <li>Joint query first: builds a lightweight, read-only SELECT over the statement's FROM/JOIN tables
 *       ordered by the detected recent timestamp/PK column so cross-table variables (e.g. {@code subjectNo},
 *       {@code warehouseNo}, {@code areaNo}) stay mutually consistent and return real data.</li>
 *   <li>Single-column fallback: if the joint query fails/times out or leaves mapped variables without values,
 *       falls back to lightweight per-table single-column queries.</li>
 * </ol>
 */
public final class DbRecentValueSampler {

    public static final int DEFAULT_TIMEOUT_MS = 3_000;
    private static final int SAMPLE_SCAN_ROWS = 30;
    private static final int MAX_TUPLES = 6;
    private static final int MAX_VALUES_PER_VAR = 8;
    private static final int MAX_FALLBACK_VARS = 4;
    private static final int MAX_CACHE_ENTRIES = 64;
    private static final long CACHE_TTL_MS = 120_000L;

    private static final Pattern ALIAS_REF = Pattern.compile("(?i)\\b([a-zA-Z_][a-zA-Z0-9_$]*)\\s*\\.");

    private static final ScheduledExecutorService TIMEOUT_SCHEDULER = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "mybatisx-sqlconvert-sample-timeout");
        t.setDaemon(true);
        return t;
    });

    private record CacheEntry(@NotNull DbRecentSampleResult result, long createdAtMs) {
    }

    private static final Map<String, CacheEntry> SAMPLE_CACHE = new LinkedHashMap<>(32, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, CacheEntry> eldest) {
            return size() > MAX_CACHE_ENTRIES;
        }
    };

    private DbRecentValueSampler() {
    }

    public static void clearCache() {
        synchronized (SAMPLE_CACHE) {
            SAMPLE_CACHE.clear();
        }
    }

    public static @NotNull DbRecentSampleResult sample(@NotNull SqlExecutionBridge bridge,
                                                       @NotNull String dataSourceId,
                                                       @Nullable String schemaKey,
                                                       @Nullable String dialectName,
                                                       @NotNull String statementKey,
                                                       @NotNull ExtractionResult extraction,
                                                       @NotNull List<SqlVariableSpec> specs,
                                                       @NotNull RecentSortMode sortMode,
                                                       boolean forceRefresh,
                                                       @Nullable Consumer<Runnable> cancelHookRegistrar) {
        return sample(
            bridge, dataSourceId, schemaKey, dialectName, statementKey,
            extraction, specs, sortMode, forceRefresh, DEFAULT_TIMEOUT_MS, cancelHookRegistrar
        );
    }

    public static @NotNull DbRecentSampleResult sample(@NotNull SqlExecutionBridge bridge,
                                                       @NotNull String dataSourceId,
                                                       @Nullable String schemaKey,
                                                       @Nullable String dialectName,
                                                       @NotNull String statementKey,
                                                       @NotNull ExtractionResult extraction,
                                                       @NotNull List<SqlVariableSpec> specs,
                                                       @NotNull RecentSortMode sortMode,
                                                       boolean forceRefresh,
                                                       int timeoutMs,
                                                       @Nullable Consumer<Runnable> cancelHookRegistrar) {
        List<VariableColumnBinding> targetBindings = collectSampleableBindings(extraction, specs);
        if (targetBindings.isEmpty() || extraction.tables().isEmpty()) {
            return DbRecentSampleResult.empty(null);
        }

        String cacheKey = buildCacheKey(dataSourceId, schemaKey, statementKey, sortMode);
        if (!forceRefresh) {
            DbRecentSampleResult cached = getCached(cacheKey);
            if (cached != null) {
                return cached;
            }
        }

        AtomicBoolean cancelled = new AtomicBoolean(false);
        AtomicReference<Runnable> activeStmtCancel = new AtomicReference<>();
        Runnable combinedCancel = () -> {
            cancelled.set(true);
            Runnable stmtCancel = activeStmtCancel.getAndSet(null);
            if (stmtCancel != null) {
                try {
                    stmtCancel.run();
                } catch (Throwable ignored) {
                }
            }
        };
        if (cancelHookRegistrar != null) {
            cancelHookRegistrar.accept(combinedCancel);
        }

        long deadlineMs = System.currentTimeMillis() + Math.max(500, timeoutMs);
        String dialect = normalizeDialect(dialectName);

        TableAliasBinding mainTable = extraction.getMainTable();
        String mainSortCol = mainTable != null
            ? resolveSortColumn(bridge, dataSourceId, schemaKey, mainTable, sortMode)
            : null;

        List<SampleTuple> tuples = new ArrayList<>();
        Map<String, LinkedHashSet<String>> perVarValues = new LinkedHashMap<>();
        boolean jointSucceeded = false;

        // 1. Joint sampling query across main table + required JOIN tables
        if (!cancelled.get() && mainTable != null) {
            String jointSql = buildJointSampleSql(extraction, targetBindings, mainSortCol, dialect);
            if (jointSql != null) {
                SqlExecutionOutcome outcome = executeWithTimeout(
                    bridge, dataSourceId, schemaKey, jointSql,
                    remainingMs(deadlineMs), cancelled, activeStmtCancel
                );
                // If ORDER BY column failed (e.g. stale metadata), retry once without ORDER BY
                if (!cancelled.get() && !outcome.success() && mainSortCol != null && remainingMs(deadlineMs) > 400) {
                    String fallbackSql = buildJointSampleSql(extraction, targetBindings, null, dialect);
                    if (fallbackSql != null) {
                        outcome = executeWithTimeout(
                            bridge, dataSourceId, schemaKey, fallbackSql,
                            remainingMs(deadlineMs), cancelled, activeStmtCancel
                        );
                        if (outcome.success()) {
                            mainSortCol = null;
                        }
                    }
                }
                if (outcome.success() && outcome.hasResultSet()) {
                    jointSucceeded = true;
                    extractTuplesAndValues(outcome, targetBindings, mainSortCol != null, tuples, perVarValues);
                }
            }
        }

        // 2. Single-column fallback for variables still lacking values
        boolean degraded = false;
        int fallbackAttempts = 0;
        for (VariableColumnBinding binding : targetBindings) {
            if (cancelled.get() || remainingMs(deadlineMs) < 350 || fallbackAttempts >= MAX_FALLBACK_VARS) {
                break;
            }
            LinkedHashSet<String> existing = perVarValues.get(binding.variableName());
            if (existing != null && !existing.isEmpty()) {
                continue;
            }
            TableAliasBinding tableBinding = extraction.findTableByAliasOrName(
                binding.tableAlias() != null ? binding.tableAlias() : binding.tableName()
            );
            if (tableBinding == null) {
                tableBinding = new TableAliasBinding(
                    binding.tableName(), binding.schemaQualifier(), binding.tableName(), false, null, null
                );
            }
            String colSort = resolveSortColumn(bridge, dataSourceId, schemaKey, tableBinding, sortMode);
            String singleSql = buildSingleColumnSampleSql(tableBinding, binding.columnName(), colSort, extraction.staticPredicates(), dialect);
            fallbackAttempts++;
            SqlExecutionOutcome outcome = executeWithTimeout(
                bridge, dataSourceId, schemaKey, singleSql,
                remainingMs(deadlineMs), cancelled, activeStmtCancel
            );
            if (!cancelled.get() && !outcome.success() && colSort != null && remainingMs(deadlineMs) > 350) {
                String noSortSql = buildSingleColumnSampleSql(tableBinding, binding.columnName(), null, extraction.staticPredicates(), dialect);
                outcome = executeWithTimeout(
                    bridge, dataSourceId, schemaKey, noSortSql,
                    remainingMs(deadlineMs), cancelled, activeStmtCancel
                );
            }
            if (outcome.success() && outcome.hasResultSet()) {
                degraded = true;
                LinkedHashSet<String> set = perVarValues.computeIfAbsent(binding.variableName(), k -> new LinkedHashSet<>());
                for (List<String> row : outcome.rows()) {
                    if (row.isEmpty()) {
                        continue;
                    }
                    String cell = normalizeCellValue(row.get(0));
                    if (cell != null && set.size() < MAX_VALUES_PER_VAR) {
                        set.add(cell);
                    }
                }
            }
        }

        if (cancelled.get()) {
            return DbRecentSampleResult.empty(null);
        }

        Map<String, List<String>> finalPerVar = new LinkedHashMap<>();
        for (Map.Entry<String, LinkedHashSet<String>> e : perVarValues.entrySet()) {
            if (!e.getValue().isEmpty()) {
                finalPerVar.put(e.getKey(), Collections.unmodifiableList(new ArrayList<>(e.getValue())));
            }
        }

        boolean anyData = !tuples.isEmpty() || !finalPerVar.isEmpty();
        DbRecentSampleResult result = new DbRecentSampleResult(
            jointSucceeded || anyData,
            Collections.unmodifiableList(tuples),
            Collections.unmodifiableMap(finalPerVar),
            mainSortCol,
            degraded && !jointSucceeded,
            null
        );
        if (result.success()) {
            putCache(cacheKey, result);
        }
        return result;
    }

    static @NotNull List<VariableColumnBinding> collectSampleableBindings(@NotNull ExtractionResult extraction,
                                                                          @NotNull List<SqlVariableSpec> specs) {
        List<VariableColumnBinding> result = new ArrayList<>();
        for (SqlVariableSpec spec : specs) {
            if (spec.isRawPlaceholder()
                || spec.getPaginationRole() != SqlVariableSpec.PaginationRole.NONE
                || spec.getType() == SqlVariableType.BOOLEAN
                || spec.getType() == SqlVariableType.RAW) {
                continue;
            }
            VariableColumnBinding binding = extraction.variableBindings().get(spec.getName());
            if (binding != null) {
                result.add(binding);
            }
        }
        return result;
    }

    static @Nullable String resolveSortColumn(@NotNull SqlExecutionBridge bridge,
                                              @NotNull String dataSourceId,
                                              @Nullable String schemaKey,
                                              @NotNull TableAliasBinding table,
                                              @NotNull RecentSortMode mode) {
        String effectiveSchema = table.schemaQualifier() != null && !table.schemaQualifier().isBlank()
            ? table.schemaQualifier()
            : schemaKey;
        List<ColumnDescriptor> columns = bridge.listColumns(dataSourceId, effectiveSchema, table.tableName());
        if (columns.isEmpty() && effectiveSchema != null) {
            columns = bridge.listColumns(dataSourceId, null, table.tableName());
        }
        if (columns.isEmpty()) {
            return null;
        }
        Map<String, ColumnDescriptor> byLower = new LinkedHashMap<>();
        ColumnDescriptor pkCol = null;
        for (ColumnDescriptor col : columns) {
            byLower.putIfAbsent(col.name().toLowerCase(Locale.ROOT), col);
            if (pkCol == null && col.primaryKey()) {
                pkCol = col;
            }
        }

        List<RecentSortMode> cascade = switch (mode) {
            case UPDATE_TIME -> List.of(RecentSortMode.UPDATE_TIME, RecentSortMode.CREATE_TIME, RecentSortMode.PRIMARY_KEY);
            case CREATE_TIME -> List.of(RecentSortMode.CREATE_TIME, RecentSortMode.PRIMARY_KEY);
            case PRIMARY_KEY -> List.of(RecentSortMode.PRIMARY_KEY);
        };
        for (RecentSortMode m : cascade) {
            if (m == RecentSortMode.PRIMARY_KEY && pkCol != null) {
                return pkCol.name();
            }
            for (String candidate : m.getPreferredColumns()) {
                ColumnDescriptor found = byLower.get(candidate);
                if (found != null) {
                    return found.name();
                }
            }
        }
        return null;
    }

    static @Nullable String buildJointSampleSql(@NotNull ExtractionResult extraction,
                                                @NotNull List<VariableColumnBinding> bindings,
                                                @Nullable String sortCol,
                                                @NotNull String dialect) {
        TableAliasBinding mainTable = extraction.getMainTable();
        if (mainTable == null || bindings.isEmpty()) {
            return null;
        }

        // Determine which JOIN tables are needed by the bindings (plus transitive ON dependencies)
        Set<String> neededAliases = new LinkedHashSet<>();
        neededAliases.add(mainTable.alias().toLowerCase(Locale.ROOT));
        for (VariableColumnBinding b : bindings) {
            if (b.tableAlias() != null) {
                neededAliases.add(b.tableAlias().toLowerCase(Locale.ROOT));
            }
        }
        boolean expanded = true;
        while (expanded) {
            expanded = false;
            for (TableAliasBinding t : extraction.tables()) {
                if (t.mainTable() || t.onClause() == null) {
                    continue;
                }
                if (neededAliases.contains(t.alias().toLowerCase(Locale.ROOT))) {
                    Matcher m = ALIAS_REF.matcher(t.onClause());
                    while (m.find()) {
                        String ref = m.group(1).toLowerCase(Locale.ROOT);
                        if (neededAliases.add(ref)) {
                            expanded = true;
                        }
                    }
                }
            }
        }

        // Filter bindings to those whose table is actually reachable in FROM/JOIN
        Set<String> includedAliases = new LinkedHashSet<>();
        includedAliases.add(mainTable.alias().toLowerCase(Locale.ROOT));
        List<TableAliasBinding> includedJoins = new ArrayList<>();
        for (TableAliasBinding t : extraction.tables()) {
            if (!t.mainTable() && neededAliases.contains(t.alias().toLowerCase(Locale.ROOT)) && t.onClause() != null) {
                includedJoins.add(t);
                includedAliases.add(t.alias().toLowerCase(Locale.ROOT));
            }
        }

        StringBuilder selectList = new StringBuilder();
        for (int i = 0; i < bindings.size(); i++) {
            VariableColumnBinding b = bindings.get(i);
            String alias = b.tableAlias() != null ? b.tableAlias() : mainTable.alias();
            if (!includedAliases.contains(alias.toLowerCase(Locale.ROOT))) {
                continue;
            }
            if (!selectList.isEmpty()) {
                selectList.append(", ");
            }
            selectList.append(quoteIdent(alias, dialect)).append('.').append(quoteIdent(b.columnName(), dialect))
                .append(" AS ").append(quoteIdent("v_" + i, dialect));
        }
        if (selectList.isEmpty()) {
            return null;
        }
        if (sortCol != null && !sortCol.isBlank()) {
            selectList.append(", ")
                .append(quoteIdent(mainTable.alias(), dialect)).append('.').append(quoteIdent(sortCol, dialect))
                .append(" AS ").append(quoteIdent("__sort_ts", dialect));
        }

        StringBuilder sql = new StringBuilder("SELECT ");
        if ("sqlserver".equals(dialect)) {
            sql.append("TOP ").append(SAMPLE_SCAN_ROWS).append(' ');
        }
        sql.append(selectList);
        sql.append(" FROM ").append(formatTableRef(mainTable, dialect));
        for (TableAliasBinding j : includedJoins) {
            sql.append(' ').append(j.joinKeyword() != null ? j.joinKeyword() : "JOIN")
                .append(' ').append(formatTableRef(j, dialect))
                .append(" ON ").append(j.onClause());
        }

        List<String> whereParts = new ArrayList<>();
        for (String pred : extraction.staticPredicates()) {
            if (predicateOnlyUsesAliases(pred, includedAliases)) {
                whereParts.add(pred);
            }
        }
        if (!whereParts.isEmpty()) {
            sql.append(" WHERE ").append(String.join(" AND ", whereParts));
        }

        if (sortCol != null && !sortCol.isBlank()) {
            sql.append(" ORDER BY ")
                .append(quoteIdent(mainTable.alias(), dialect)).append('.').append(quoteIdent(sortCol, dialect))
                .append(" DESC");
        }

        appendLimitClause(sql, SAMPLE_SCAN_ROWS, dialect);
        return sql.toString();
    }

    static @NotNull String buildSingleColumnSampleSql(@NotNull TableAliasBinding table,
                                                      @NotNull String columnName,
                                                      @Nullable String sortCol,
                                                      @NotNull List<String> allStaticPredicates,
                                                      @NotNull String dialect) {
        StringBuilder sql = new StringBuilder("SELECT ");
        if ("sqlserver".equals(dialect)) {
            sql.append("TOP ").append(SAMPLE_SCAN_ROWS).append(' ');
        }
        sql.append(quoteIdent(columnName, dialect))
            .append(" FROM ").append(formatTableRefWithoutAlias(table, dialect));

        List<String> whereParts = new ArrayList<>();
        whereParts.add(quoteIdent(columnName, dialect) + " IS NOT NULL");
        String aliasLower = table.alias().toLowerCase(Locale.ROOT);
        for (String pred : allStaticPredicates) {
            String rewritten = rewritePredicateForSingleTable(pred, aliasLower);
            if (rewritten != null) {
                whereParts.add(rewritten);
            }
        }
        sql.append(" WHERE ").append(String.join(" AND ", whereParts));

        if (sortCol != null && !sortCol.isBlank()) {
            sql.append(" ORDER BY ").append(quoteIdent(sortCol, dialect)).append(" DESC");
        }
        appendLimitClause(sql, SAMPLE_SCAN_ROWS, dialect);
        return sql.toString();
    }

    private static void extractTuplesAndValues(@NotNull SqlExecutionOutcome outcome,
                                               @NotNull List<VariableColumnBinding> bindings,
                                               boolean hasSortCol,
                                               @NotNull List<SampleTuple> outTuples,
                                               @NotNull Map<String, LinkedHashSet<String>> outPerVar) {
        List<String> colNames = outcome.columnNames();
        Map<Integer, String> colIdxToVarName = new LinkedHashMap<>();
        int sortTsIdx = -1;
        for (int c = 0; c < colNames.size(); c++) {
            String colName = colNames.get(c);
            if ("__sort_ts".equalsIgnoreCase(colName)) {
                sortTsIdx = c;
            } else if (colName != null && colName.toLowerCase(Locale.ROOT).startsWith("v_")) {
                try {
                    int bIdx = Integer.parseInt(colName.substring(2));
                    if (bIdx >= 0 && bIdx < bindings.size()) {
                        colIdxToVarName.put(c, bindings.get(bIdx).variableName());
                    }
                } catch (NumberFormatException ignored) {
                }
            }
        }
        // Fallback positional mapping if driver didn't preserve column aliases
        if (colIdxToVarName.isEmpty()) {
            int limit = Math.min(bindings.size(), colNames.size());
            for (int c = 0; c < limit; c++) {
                colIdxToVarName.put(c, bindings.get(c).variableName());
            }
            if (hasSortCol && colNames.size() > bindings.size()) {
                sortTsIdx = bindings.size();
            }
        }

        Set<String> seenTupleSignatures = new LinkedHashSet<>();
        for (List<String> row : outcome.rows()) {
            Map<String, String> tupleValues = new LinkedHashMap<>();
            StringBuilder sig = new StringBuilder();
            for (Map.Entry<Integer, String> e : colIdxToVarName.entrySet()) {
                int cIdx = e.getKey();
                if (cIdx >= row.size()) {
                    continue;
                }
                String val = normalizeCellValue(row.get(cIdx));
                if (val == null) {
                    continue;
                }
                String varName = e.getValue();
                tupleValues.put(varName, val);
                sig.append(varName).append('=').append(val).append('|');

                LinkedHashSet<String> perVar = outPerVar.computeIfAbsent(varName, k -> new LinkedHashSet<>());
                if (perVar.size() < MAX_VALUES_PER_VAR) {
                    perVar.add(val);
                }
            }
            if (!tupleValues.isEmpty() && outTuples.size() < MAX_TUPLES && seenTupleSignatures.add(sig.toString())) {
                String ts = (sortTsIdx >= 0 && sortTsIdx < row.size())
                    ? formatTimestampHint(normalizeCellValue(row.get(sortTsIdx)))
                    : null;
                String summary = buildTupleSummary(tupleValues, ts);
                outTuples.add(new SampleTuple(tupleValues, ts, summary));
            }
        }
    }

    private static @NotNull String buildTupleSummary(@NotNull Map<String, String> values, @Nullable String tsHint) {
        StringBuilder sb = new StringBuilder();
        int count = 0;
        for (String v : values.values()) {
            if (count >= 2) {
                break;
            }
            if (count > 0) {
                sb.append(" / ");
            }
            sb.append(abbreviate(v, 14));
            count++;
        }
        if (values.size() > 2) {
            sb.append(" +").append(values.size() - 2);
        }
        if (tsHint != null && !tsHint.isBlank()) {
            sb.append(" (").append(tsHint).append(')');
        }
        return sb.toString();
    }

    private static @Nullable String formatTimestampHint(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String s = raw.trim();
        // e.g. 2026-12-30 10:22:33 -> 12-30 10:22
        if (s.length() >= 16 && s.charAt(4) == '-' && s.charAt(7) == '-') {
            return s.substring(5, 16);
        }
        if (s.length() >= 10 && s.charAt(4) == '-' && s.charAt(7) == '-') {
            return s.substring(5, 10);
        }
        return abbreviate(s, 12);
    }

    private static @NotNull String abbreviate(@NotNull String text, int maxLen) {
        if (text.length() <= maxLen) {
            return text;
        }
        return text.substring(0, Math.max(1, maxLen - 1)) + "…";
    }

    private static @Nullable String normalizeCellValue(@Nullable String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty() || "<null>".equalsIgnoreCase(trimmed) || "NULL".equals(trimmed)) {
            return null;
        }
        return trimmed;
    }

    private static @NotNull SqlExecutionOutcome executeWithTimeout(@NotNull SqlExecutionBridge bridge,
                                                                   @NotNull String dataSourceId,
                                                                   @Nullable String schemaKey,
                                                                   @NotNull String sql,
                                                                   long timeoutMs,
                                                                   @NotNull AtomicBoolean cancelled,
                                                                   @NotNull AtomicReference<Runnable> activeStmtCancel) {
        if (cancelled.get() || timeoutMs <= 0) {
            return SqlExecutionOutcome.failure("Cancelled or timed out", 0);
        }
        AtomicReference<Runnable> localCancel = new AtomicReference<>();
        ScheduledFuture<?> timeoutTask = TIMEOUT_SCHEDULER.schedule(() -> {
            Runnable c = localCancel.getAndSet(null);
            if (c != null) {
                try {
                    c.run();
                } catch (Throwable ignored) {
                }
            }
        }, timeoutMs, TimeUnit.MILLISECONDS);
        try {
            SqlExecutionRequest req = new SqlExecutionRequest(dataSourceId, schemaKey, sql, SAMPLE_SCAN_ROWS);
            return bridge.executeSql(req, hook -> {
                localCancel.set(hook);
                activeStmtCancel.set(hook);
                if (cancelled.get() && hook != null) {
                    try {
                        hook.run();
                    } catch (Throwable ignored) {
                    }
                }
            });
        } finally {
            timeoutTask.cancel(false);
            localCancel.set(null);
            activeStmtCancel.set(null);
        }
    }

    private static long remainingMs(long deadlineMs) {
        return Math.max(0L, deadlineMs - System.currentTimeMillis());
    }

    private static boolean predicateOnlyUsesAliases(@NotNull String pred, @NotNull Set<String> includedAliases) {
        Matcher m = ALIAS_REF.matcher(pred);
        while (m.find()) {
            if (!includedAliases.contains(m.group(1).toLowerCase(Locale.ROOT))) {
                return false;
            }
        }
        return true;
    }

    private static @Nullable String rewritePredicateForSingleTable(@NotNull String pred, @NotNull String tableAliasLower) {
        Matcher m = ALIAS_REF.matcher(pred);
        boolean foundAny = false;
        while (m.find()) {
            foundAny = true;
            if (!m.group(1).toLowerCase(Locale.ROOT).equals(tableAliasLower)) {
                return null;
            }
        }
        if (!foundAny) {
            return null;
        }
        return pred.replaceAll("(?i)\\b" + Pattern.quote(tableAliasLower) + "\\s*\\.", "");
    }

    private static @NotNull String formatTableRef(@NotNull TableAliasBinding t, @NotNull String dialect) {
        String base = formatTableRefWithoutAlias(t, dialect);
        if (t.alias().equalsIgnoreCase(t.tableName())) {
            return base;
        }
        return base + " " + quoteIdent(t.alias(), dialect);
    }

    private static @NotNull String formatTableRefWithoutAlias(@NotNull TableAliasBinding t, @NotNull String dialect) {
        if (t.schemaQualifier() != null && !t.schemaQualifier().isBlank()) {
            return quoteIdent(t.schemaQualifier(), dialect) + "." + quoteIdent(t.tableName(), dialect);
        }
        return quoteIdent(t.tableName(), dialect);
    }

    private static void appendLimitClause(@NotNull StringBuilder sql, int limit, @NotNull String dialect) {
        if ("sqlserver".equals(dialect)) {
            return;
        }
        if ("oracle".equals(dialect)) {
            sql.append(" FETCH FIRST ").append(limit).append(" ROWS ONLY");
        } else {
            sql.append(" LIMIT ").append(limit);
        }
    }

    private static @NotNull String quoteIdent(@NotNull String ident, @NotNull String dialect) {
        String clean = ident.trim();
        return switch (dialect) {
            case "postgresql", "oracle", "h2", "sqlite", "dm", "kingbase" -> "\"" + clean.replace("\"", "\"\"") + "\"";
            case "sqlserver" -> "[" + clean.replace("]", "]]") + "]";
            default -> "`" + clean.replace("`", "``") + "`";
        };
    }

    private static @NotNull String normalizeDialect(@Nullable String dialectName) {
        if (dialectName == null || dialectName.isBlank()) {
            return "mysql";
        }
        String lower = dialectName.toLowerCase(Locale.ROOT);
        if (lower.contains("postgres") || lower.equals("pg")) {
            return "postgresql";
        }
        if (lower.contains("oracle")) {
            return "oracle";
        }
        if (lower.contains("sqlserver") || lower.contains("mssql")) {
            return "sqlserver";
        }
        if (lower.contains("sqlite")) {
            return "sqlite";
        }
        if (lower.contains("h2")) {
            return "h2";
        }
        return "mysql";
    }

    private static @NotNull String buildCacheKey(@NotNull String dsId,
                                                 @Nullable String schemaKey,
                                                 @NotNull String statementKey,
                                                 @NotNull RecentSortMode mode) {
        return dsId + "::" + (schemaKey == null ? "" : schemaKey) + "::" + statementKey + "::" + mode.name();
    }

    private static @Nullable DbRecentSampleResult getCached(@NotNull String key) {
        synchronized (SAMPLE_CACHE) {
            CacheEntry entry = SAMPLE_CACHE.get(key);
            if (entry == null) {
                return null;
            }
            if (System.currentTimeMillis() - entry.createdAtMs() > CACHE_TTL_MS) {
                SAMPLE_CACHE.remove(key);
                return null;
            }
            return entry.result();
        }
    }

    private static void putCache(@NotNull String key, @NotNull DbRecentSampleResult result) {
        synchronized (SAMPLE_CACHE) {
            SAMPLE_CACHE.put(key, new CacheEntry(result, System.currentTimeMillis()));
        }
    }
}
