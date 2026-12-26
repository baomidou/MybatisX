package com.baomidou.plugin.idea.mybatisx.sqlconvert.completion;

import com.baomidou.plugin.idea.mybatisx.format.config.CaseOption;
import com.baomidou.plugin.idea.mybatisx.format.dialect.BuiltInDialects;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlDialect;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.ColumnDescriptor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.RoutineDescriptor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.SchemaDescriptor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.TableDescriptor;
import com.intellij.openapi.util.Key;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Runtime context attached to the SQL preview editor inside {@code ConvertXmlToSqlDialog}.
 * Supplies the active DataSource/Schema, SQL dialect, keyword casing, and TTL-cached database
 * metadata without referencing any {@code com.intellij.database.*} classes directly.
 */
public final class SqlPreviewCompletionContext {

    public static final Key<SqlPreviewCompletionContext> KEY =
        Key.create("mybatisx.sqlconvert.previewCompletionContext");

    private static final long CACHE_TTL_MS = 30_000L;

    private record CacheEntry<T>(T value, long loadedAtMs) {
        boolean isFresh(long nowMs) {
            return nowMs - loadedAtMs <= CACHE_TTL_MS;
        }
    }

    private final @Nullable SqlExecutionBridge dbBridge;
    private final Supplier<SqlDialect> dialectSupplier;
    private final Supplier<CaseOption> keywordCaseSupplier;

    private volatile @Nullable String dataSourceId;
    private volatile @Nullable String schemaKey;

    private final Map<String, CacheEntry<List<SchemaDescriptor>>> schemaCache = new ConcurrentHashMap<>();
    private final Map<String, CacheEntry<List<TableDescriptor>>> tableCache = new ConcurrentHashMap<>();
    private final Map<String, CacheEntry<List<ColumnDescriptor>>> columnCache = new ConcurrentHashMap<>();
    private final Map<String, CacheEntry<List<RoutineDescriptor>>> routineCache = new ConcurrentHashMap<>();

    public SqlPreviewCompletionContext(@Nullable SqlExecutionBridge dbBridge,
                                       @NotNull Supplier<SqlDialect> dialectSupplier,
                                       @NotNull Supplier<CaseOption> keywordCaseSupplier) {
        this.dbBridge = dbBridge;
        this.dialectSupplier = dialectSupplier;
        this.keywordCaseSupplier = keywordCaseSupplier;
    }

    public boolean hasDatabaseMetadata() {
        return dbBridge != null && dataSourceId != null && !dataSourceId.isBlank();
    }

    public void setTarget(@Nullable String dataSourceId, @Nullable String schemaKey) {
        String normDs = normalize(dataSourceId);
        String normSchema = normalize(schemaKey);
        if (!equalsNullable(this.dataSourceId, normDs)) {
            this.dataSourceId = normDs;
            invalidateCache();
        }
        this.schemaKey = normSchema;
    }

    public void setSchemaKey(@Nullable String schemaKey) {
        this.schemaKey = normalize(schemaKey);
    }

    public @Nullable String getDataSourceId() {
        return dataSourceId;
    }

    public @Nullable String getSchemaKey() {
        return schemaKey;
    }

    public @NotNull SqlDialect getDialect() {
        SqlDialect d = dialectSupplier.get();
        return d != null ? d : BuiltInDialects.ansi();
    }

    public @NotNull CaseOption getKeywordCase() {
        CaseOption option = keywordCaseSupplier.get();
        return option != null ? option : CaseOption.UPPER;
    }

    public void invalidateCache() {
        schemaCache.clear();
        tableCache.clear();
        columnCache.clear();
        routineCache.clear();
    }

    public @NotNull List<SchemaDescriptor> getSchemas() {
        SqlExecutionBridge bridge = dbBridge;
        String dsId = dataSourceId;
        if (bridge == null || dsId == null) {
            return List.of();
        }
        long now = System.currentTimeMillis();
        CacheEntry<List<SchemaDescriptor>> cached = schemaCache.get(dsId);
        if (cached != null && cached.isFresh(now)) {
            return cached.value();
        }
        List<SchemaDescriptor> loaded = safeList(bridge.listSchemas(dsId));
        schemaCache.put(dsId, new CacheEntry<>(loaded, now));
        return loaded;
    }

    public @NotNull List<TableDescriptor> getTables(@Nullable String explicitSchema) {
        SqlExecutionBridge bridge = dbBridge;
        String dsId = dataSourceId;
        if (bridge == null || dsId == null) {
            return List.of();
        }
        String effectiveSchema = explicitSchema != null && !explicitSchema.isBlank()
            ? explicitSchema.trim()
            : schemaKey;
        String key = dsId + "|" + (effectiveSchema == null ? "" : effectiveSchema.toLowerCase(Locale.ROOT));
        long now = System.currentTimeMillis();
        CacheEntry<List<TableDescriptor>> cached = tableCache.get(key);
        if (cached != null && cached.isFresh(now)) {
            return cached.value();
        }
        List<TableDescriptor> loaded = safeList(bridge.listTables(dsId, effectiveSchema));
        tableCache.put(key, new CacheEntry<>(loaded, now));
        return loaded;
    }

    public @NotNull List<ColumnDescriptor> getColumns(@Nullable String explicitSchema, @NotNull String tableName) {
        SqlExecutionBridge bridge = dbBridge;
        String dsId = dataSourceId;
        if (bridge == null || dsId == null || tableName.isBlank()) {
            return List.of();
        }
        String effectiveSchema = explicitSchema != null && !explicitSchema.isBlank()
            ? explicitSchema.trim()
            : schemaKey;
        String key = dsId + "|"
            + (effectiveSchema == null ? "" : effectiveSchema.toLowerCase(Locale.ROOT)) + "|"
            + tableName.trim().toLowerCase(Locale.ROOT);
        long now = System.currentTimeMillis();
        CacheEntry<List<ColumnDescriptor>> cached = columnCache.get(key);
        if (cached != null && cached.isFresh(now)) {
            return cached.value();
        }
        List<ColumnDescriptor> loaded = safeList(bridge.listColumns(dsId, effectiveSchema, tableName.trim()));
        columnCache.put(key, new CacheEntry<>(loaded, now));
        return loaded;
    }

    public @NotNull List<RoutineDescriptor> getRoutines(@Nullable String explicitSchema) {
        SqlExecutionBridge bridge = dbBridge;
        String dsId = dataSourceId;
        if (bridge == null || dsId == null) {
            return List.of();
        }
        String effectiveSchema = explicitSchema != null && !explicitSchema.isBlank()
            ? explicitSchema.trim()
            : schemaKey;
        String key = dsId + "|" + (effectiveSchema == null ? "" : effectiveSchema.toLowerCase(Locale.ROOT));
        long now = System.currentTimeMillis();
        CacheEntry<List<RoutineDescriptor>> cached = routineCache.get(key);
        if (cached != null && cached.isFresh(now)) {
            return cached.value();
        }
        List<RoutineDescriptor> loaded = safeList(bridge.listRoutines(dsId, effectiveSchema));
        routineCache.put(key, new CacheEntry<>(loaded, now));
        return loaded;
    }

    private static <T> @NotNull List<T> safeList(@Nullable List<T> list) {
        return list == null ? List.of() : list;
    }

    private static @Nullable String normalize(@Nullable String s) {
        if (s == null) {
            return null;
        }
        String trimmed = s.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static boolean equalsNullable(@Nullable String a, @Nullable String b) {
        return a == null ? b == null : a.equals(b);
    }
}
