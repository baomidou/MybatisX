package com.baomidou.plugin.idea.mybatisx.sqlconvert.ide;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.engine.MiniJsonParser;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlFormatStyle;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableSpec;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableType;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableValue;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Remembers recent user variable inputs per Mapper statement (in-memory LRU cache),
 * cross-restart persisted value history per statement and variable name, and
 * dialog preferences (last DataSource, Schema, format toggle, max rows) per project.
 */
public final class SqlVariableSessionStore {

    public static final int DEFAULT_MAX_ROWS = 200;
    public static final int MAX_HISTORY_VALUES_PER_KEY = 8;
    public static final int MAX_PERSISTED_HISTORY_KEYS = 200;

    private static final int MAX_CACHED_STATEMENTS = 100;
    private static final String KEY_LAST_DATA_SOURCE = "mybatisx.sqlConvert.lastDataSourceId";
    private static final String KEY_LAST_SCHEMA = "mybatisx.sqlConvert.lastSchemaKey";
    private static final String KEY_SCOPED_DATA_SOURCE_PREFIX = "mybatisx.sqlConvert.scopeDs.";
    private static final String KEY_SCOPED_SCHEMA_PREFIX = "mybatisx.sqlConvert.scopeSchema.";
    private static final String KEY_FORMAT_SQL = "mybatisx.sqlConvert.formatSql";
    private static final String KEY_FORMAT_STYLE = "mybatisx.sqlConvert.formatStyle";
    private static final String KEY_MAX_ROWS = "mybatisx.sqlConvert.maxRows";
    private static final String KEY_LAST_EXPORT_DIR = "mybatisx.sqlConvert.lastExportDir";
    private static final String KEY_VARIABLE_HISTORY = "mybatisx.sqlConvert.varHistory.v1";

    private static final Map<String, Map<String, SqlVariableValue>> VARIABLE_CACHE =
        new LinkedHashMap<>(32, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, Map<String, SqlVariableValue>> eldest) {
                return size() > MAX_CACHED_STATEMENTS;
            }
        };

    private SqlVariableSessionStore() {
    }

    public static synchronized @Nullable Map<String, SqlVariableValue> loadVariables(@NotNull Project project,
                                                                                     @NotNull String statementKey) {
        Map<String, SqlVariableValue> cached = VARIABLE_CACHE.get(cacheKey(project, statementKey));
        if (cached == null) {
            return null;
        }
        Map<String, SqlVariableValue> copy = new LinkedHashMap<>(cached.size());
        for (Map.Entry<String, SqlVariableValue> entry : cached.entrySet()) {
            copy.put(entry.getKey(), entry.getValue().copy());
        }
        return copy;
    }

    public static synchronized void saveVariables(@NotNull Project project,
                                                  @NotNull String statementKey,
                                                  @NotNull Map<String, SqlVariableValue> values) {
        Map<String, SqlVariableValue> copy = new LinkedHashMap<>(values.size());
        for (Map.Entry<String, SqlVariableValue> entry : values.entrySet()) {
            copy.put(entry.getKey(), entry.getValue().copy());
        }
        VARIABLE_CACHE.put(cacheKey(project, statementKey), copy);
    }

    /**
     * Loads persisted historical values for {@code varName}, prioritizing values previously used
     * in {@code statementKey} and then supplementing with project-wide history for the same variable name.
     */
    public static synchronized @NotNull List<String> loadVariableHistory(@NotNull Project project,
                                                                         @NotNull String statementKey,
                                                                         @NotNull String varName) {
        Map<String, List<String>> store = readHistoryStore(project);
        return queryHistory(store, statementKey, varName);
    }

    /**
     * Persists user-provided real variable values (filtering out disabled, blank, and generated
     * placeholder sample values) into project-level storage so they survive IDE restarts.
     */
    public static synchronized void recordVariableHistory(@NotNull Project project,
                                                          @NotNull String statementKey,
                                                          @NotNull Map<String, SqlVariableValue> values,
                                                          @NotNull List<SqlVariableSpec> specs,
                                                          int currentMaxRows) {
        Map<String, List<String>> store = readHistoryStore(project);
        boolean changed = recordHistoryIntoMap(store, statementKey, values, specs, currentMaxRows);
        if (changed) {
            PropertiesComponent.getInstance(project).setValue(KEY_VARIABLE_HISTORY, serializeHistoryMap(store));
        }
    }

    public static @NotNull List<String> queryHistory(@NotNull Map<String, List<String>> store,
                                                     @NotNull String statementKey,
                                                     @NotNull String varName) {
        Set<String> result = new LinkedHashSet<>();
        List<String> stmtVals = store.get(statementHistoryKey(statementKey, varName));
        if (stmtVals != null) {
            for (String v : stmtVals) {
                if (result.size() < MAX_HISTORY_VALUES_PER_KEY && v != null && !v.isBlank()) {
                    result.add(v);
                }
            }
        }
        List<String> globalVals = store.get(globalHistoryKey(varName));
        if (globalVals != null) {
            for (String v : globalVals) {
                if (result.size() < MAX_HISTORY_VALUES_PER_KEY && v != null && !v.isBlank()) {
                    result.add(v);
                }
            }
        }
        return Collections.unmodifiableList(new ArrayList<>(result));
    }

    public static boolean recordHistoryIntoMap(@NotNull Map<String, List<String>> store,
                                               @NotNull String statementKey,
                                               @NotNull Map<String, SqlVariableValue> values,
                                               @NotNull List<SqlVariableSpec> specs,
                                               int currentMaxRows) {
        boolean changed = false;
        for (SqlVariableSpec spec : specs) {
            SqlVariableValue val = values.get(spec.getName());
            if (val == null || !val.isEnabled()) {
                continue;
            }
            String text = val.getRawText().trim();
            if (text.isEmpty() || text.length() > 512) {
                continue;
            }
            if (isPlaceholderSampleValue(spec, val.getType(), text, currentMaxRows)) {
                continue;
            }
            changed |= prependHistoryValue(store, statementHistoryKey(statementKey, spec.getName()), text);
            changed |= prependHistoryValue(store, globalHistoryKey(spec.getName()), text);
        }
        if (changed) {
            trimHistoryStore(store, MAX_PERSISTED_HISTORY_KEYS);
        }
        return changed;
    }

    public static boolean isPlaceholderSampleValue(@NotNull SqlVariableSpec spec,
                                                   @NotNull SqlVariableType effectiveType,
                                                   @NotNull String trimmedText,
                                                   int currentMaxRows) {
        if (effectiveType == SqlVariableType.BOOLEAN) {
            // Booleans already have built-in presets; no need to clutter history
            return true;
        }
        String defaultSample = spec.buildDefaultSampleValue(currentMaxRows);
        if (trimmedText.equals(defaultSample)) {
            return true;
        }
        String fallbackDefault = spec.buildDefaultSampleValue();
        if (trimmedText.equals(fallbackDefault)) {
            return true;
        }
        if (effectiveType == SqlVariableType.STRING) {
            String leaf = spec.getName();
            int dot = leaf.lastIndexOf('.');
            if (dot >= 0 && dot + 1 < leaf.length()) {
                leaf = leaf.substring(dot + 1);
            }
            if (trimmedText.equals(leaf + "_1")) {
                return true;
            }
        }
        return false;
    }

    private static boolean prependHistoryValue(@NotNull Map<String, List<String>> store,
                                               @NotNull String key,
                                               @NotNull String value) {
        List<String> existing = store.remove(key);
        List<String> updated = new ArrayList<>();
        updated.add(value);
        if (existing != null) {
            for (String item : existing) {
                if (updated.size() >= MAX_HISTORY_VALUES_PER_KEY) {
                    break;
                }
                if (item != null && !item.isBlank() && !item.equals(value)) {
                    updated.add(item);
                }
            }
        }
        store.put(key, updated);
        return existing == null || !updated.equals(existing);
    }

    private static void trimHistoryStore(@NotNull Map<String, List<String>> store, int maxKeys) {
        while (store.size() > maxKeys) {
            String eldest = store.keySet().iterator().next();
            store.remove(eldest);
        }
    }

    private static @NotNull Map<String, List<String>> readHistoryStore(@NotNull Project project) {
        String raw = PropertiesComponent.getInstance(project).getValue(KEY_VARIABLE_HISTORY);
        return deserializeHistoryMap(raw);
    }

    public static @NotNull Map<String, List<String>> deserializeHistoryMap(@Nullable String json) {
        Map<String, List<String>> map = new LinkedHashMap<>();
        if (json == null || json.isBlank()) {
            return map;
        }
        try {
            Object parsed = MiniJsonParser.parse(json);
            if (!(parsed instanceof Map<?, ?> root)) {
                return map;
            }
            for (Map.Entry<?, ?> entry : root.entrySet()) {
                if (!(entry.getValue() instanceof List<?> rawList)) {
                    continue;
                }
                List<String> vals = new ArrayList<>();
                for (Object item : rawList) {
                    if (item != null && vals.size() < MAX_HISTORY_VALUES_PER_KEY) {
                        String s = String.valueOf(item).trim();
                        if (!s.isEmpty() && !vals.contains(s)) {
                            vals.add(s);
                        }
                    }
                }
                if (!vals.isEmpty()) {
                    map.put(String.valueOf(entry.getKey()), vals);
                }
            }
        } catch (MiniJsonParser.JsonParseException ignored) {
        }
        return map;
    }

    public static @NotNull String serializeHistoryMap(@NotNull Map<String, List<String>> map) {
        return MiniJsonParser.toJson(map);
    }

    private static @NotNull String statementHistoryKey(@NotNull String statementKey, @NotNull String varName) {
        return "s:" + Integer.toHexString(statementKey.hashCode()) + ":" + varName;
    }

    private static @NotNull String globalHistoryKey(@NotNull String varName) {
        int dot = varName.lastIndexOf('.');
        String leaf = dot >= 0 && dot + 1 < varName.length() ? varName.substring(dot + 1) : varName;
        return "g:" + leaf;
    }

    public static @Nullable String getLastDataSourceId(@NotNull Project project) {
        return PropertiesComponent.getInstance(project).getValue(KEY_LAST_DATA_SOURCE);
    }

    public static void setLastDataSourceId(@NotNull Project project, @Nullable String dataSourceId) {
        PropertiesComponent.getInstance(project).setValue(KEY_LAST_DATA_SOURCE, dataSourceId);
    }

    public static @Nullable String getLastSchemaKey(@NotNull Project project) {
        return PropertiesComponent.getInstance(project).getValue(KEY_LAST_SCHEMA);
    }

    public static void setLastSchemaKey(@NotNull Project project, @Nullable String schemaKey) {
        PropertiesComponent.getInstance(project).setValue(KEY_LAST_SCHEMA, schemaKey);
    }

    public static @Nullable String getLastDataSourceId(@NotNull Project project, @NotNull String scopeKey) {
        return PropertiesComponent.getInstance(project).getValue(scopedDsKey(scopeKey));
    }

    public static void setLastDataSourceId(@NotNull Project project,
                                           @NotNull String scopeKey,
                                           @Nullable String dataSourceId) {
        PropertiesComponent.getInstance(project).setValue(scopedDsKey(scopeKey), dataSourceId);
        PropertiesComponent.getInstance(project).setValue(KEY_LAST_DATA_SOURCE, dataSourceId);
    }

    public static @Nullable String getLastSchemaKey(@NotNull Project project,
                                                    @NotNull String scopeKey,
                                                    @NotNull String dataSourceId) {
        return PropertiesComponent.getInstance(project).getValue(scopedSchemaKey(scopeKey, dataSourceId));
    }

    public static void setLastSchemaKey(@NotNull Project project,
                                        @NotNull String scopeKey,
                                        @NotNull String dataSourceId,
                                        @Nullable String schemaKey) {
        PropertiesComponent.getInstance(project).setValue(scopedSchemaKey(scopeKey, dataSourceId), schemaKey);
        PropertiesComponent.getInstance(project).setValue(KEY_LAST_SCHEMA, schemaKey);
    }

    private static @NotNull String scopedDsKey(@NotNull String scopeKey) {
        return KEY_SCOPED_DATA_SOURCE_PREFIX + Integer.toHexString(scopeKey.hashCode());
    }

    private static @NotNull String scopedSchemaKey(@NotNull String scopeKey, @NotNull String dataSourceId) {
        return KEY_SCOPED_SCHEMA_PREFIX + Integer.toHexString((scopeKey + "::" + dataSourceId).hashCode());
    }

    public static boolean isFormatSqlEnabled(@NotNull Project project) {
        return PropertiesComponent.getInstance(project).getBoolean(KEY_FORMAT_SQL, true);
    }

    public static void setFormatSqlEnabled(@NotNull Project project, boolean enabled) {
        PropertiesComponent.getInstance(project).setValue(KEY_FORMAT_SQL, enabled, true);
    }

    public static @NotNull SqlFormatStyle getFormatStyle(@NotNull Project project) {
        String saved = PropertiesComponent.getInstance(project).getValue(KEY_FORMAT_STYLE);
        SqlFormatStyle fallback = isFormatSqlEnabled(project) ? SqlFormatStyle.DEFAULT : SqlFormatStyle.RAW;
        return SqlFormatStyle.fromName(saved, fallback);
    }

    public static void setFormatStyle(@NotNull Project project, @NotNull SqlFormatStyle style) {
        PropertiesComponent.getInstance(project).setValue(KEY_FORMAT_STYLE, style.name());
        setFormatSqlEnabled(project, style.isFormattingEnabled());
    }

    public static int getMaxRows(@NotNull Project project) {
        return PropertiesComponent.getInstance(project).getInt(KEY_MAX_ROWS, DEFAULT_MAX_ROWS);
    }

    public static void setMaxRows(@NotNull Project project, int maxRows) {
        PropertiesComponent.getInstance(project).setValue(KEY_MAX_ROWS, maxRows, DEFAULT_MAX_ROWS);
    }

    public static @Nullable String getLastExportDir(@NotNull Project project) {
        return PropertiesComponent.getInstance(project).getValue(KEY_LAST_EXPORT_DIR);
    }

    public static void setLastExportDir(@NotNull Project project, @Nullable String dirPath) {
        PropertiesComponent.getInstance(project).setValue(KEY_LAST_EXPORT_DIR, dirPath);
    }

    private static String cacheKey(@NotNull Project project, @NotNull String statementKey) {
        return project.getLocationHash() + "::" + statementKey;
    }
}
