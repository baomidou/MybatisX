package com.baomidou.plugin.idea.mybatisx.sqlconvert.ide;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlFormatStyle;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableValue;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Remembers recent user variable inputs per Mapper statement (in-memory LRU cache) and
 * dialog preferences (last DataSource, Schema, format toggle, max rows) per project.
 */
public final class SqlVariableSessionStore {

    public static final int DEFAULT_MAX_ROWS = 200;

    private static final int MAX_CACHED_STATEMENTS = 100;
    private static final String KEY_LAST_DATA_SOURCE = "mybatisx.sqlConvert.lastDataSourceId";
    private static final String KEY_LAST_SCHEMA = "mybatisx.sqlConvert.lastSchemaKey";
    private static final String KEY_SCOPED_DATA_SOURCE_PREFIX = "mybatisx.sqlConvert.scopeDs.";
    private static final String KEY_SCOPED_SCHEMA_PREFIX = "mybatisx.sqlConvert.scopeSchema.";
    private static final String KEY_FORMAT_SQL = "mybatisx.sqlConvert.formatSql";
    private static final String KEY_FORMAT_STYLE = "mybatisx.sqlConvert.formatStyle";
    private static final String KEY_MAX_ROWS = "mybatisx.sqlConvert.maxRows";
    private static final String KEY_LAST_EXPORT_DIR = "mybatisx.sqlConvert.lastExportDir";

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
