package com.baomidou.plugin.idea.mybatisx.datasource.storage;

import com.baomidou.plugin.idea.mybatisx.datasource.model.DataSourceBindingScope;
import com.baomidou.plugin.idea.mybatisx.datasource.model.DataSourceProviderMode;
import com.baomidou.plugin.idea.mybatisx.datasource.model.DbmsType;
import com.baomidou.plugin.idea.mybatisx.datasource.model.MybatisXDataSourceConfig;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.DefaultMethodParseMode;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.LogicDeleteConfig;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.LogicDeleteMode;
import com.baomidou.plugin.idea.mybatisx.datasource.model.UrlParamEntry;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.PersistentStateComponent;
import com.intellij.openapi.components.RoamingType;
import com.intellij.openapi.components.State;
import com.intellij.openapi.components.Storage;
import com.intellij.util.xmlb.XmlSerializerUtil;
import com.intellij.util.xmlb.annotations.Transient;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Application-level persistent storage for MyBatisX standalone DataSources and per-DBMS default URL parameters.
 * <p>
 * Stored in {@code $APP_CONFIG$/mybatisx-datasources.xml} with {@link RoamingType#DISABLED} so
 * internal database host/tunnel topologies are never synced to cloud settings.
 * <p>
 * Security: Contains ZERO passwords, passphrases, or secret tokens.
 */
@State(
    name = "MybatisXDataSources",
    storages = @Storage(value = "mybatisx-datasources.xml", roamingType = RoamingType.DISABLED)
)
public final class MybatisXDataSourceState implements PersistentStateComponent<MybatisXDataSourceState>, Serializable {

    private List<MybatisXDataSourceConfig> dataSources = new ArrayList<>();
    private List<DbmsDefaultUrlParams> customDefaultUrlParams = new ArrayList<>();
    private String customDriverDownloadRepoUrl = "";
    private String customDriversDir = "";
    private String dataSourceProviderMode = "";
    private String dataSourceBindingScope = "";
    private boolean syncIdeaSqlResolutionScope = false;
    private boolean autoDisabledIdeaSqlInjectionOnce = false;
    private boolean validateTagSqlSyntax = true;
    private boolean showMapperXmlDataSourceBar = true;
    private boolean showInUltimateWhenDatabasePluginPresent = true;
    private String defaultMethodLogicDeleteMode = LogicDeleteMode.AUTO.name();
    private String defaultLogicDeleteColumn = LogicDeleteConfig.DEFAULT_COLUMN;
    private String defaultLogicNotDeletedValue = LogicDeleteConfig.DEFAULT_NOT_DELETED;
    private String defaultLogicDeletedValue = LogicDeleteConfig.DEFAULT_DELETED;
    private String defaultMethodParseMode = DefaultMethodParseMode.LENIENT.name();
    private boolean showAnnotationSqlInlay = true;
    private boolean showDefaultMethodSqlInlay = true;
    private boolean showXmlBoundMethodSqlInlay = true;
    private boolean showCallerRunSqlGutter = true;

    @Transient
    private final transient List<Runnable> changeListeners = new CopyOnWriteArrayList<>();

    public static @NotNull MybatisXDataSourceState getInstance() {
        return ApplicationManager.getApplication().getService(MybatisXDataSourceState.class);
    }

    public @NotNull List<MybatisXDataSourceConfig> getDataSources() {
        if (dataSources == null) {
            dataSources = new ArrayList<>();
        }
        return dataSources;
    }

    public void setDataSources(@Nullable List<MybatisXDataSourceConfig> dataSources) {
        List<MybatisXDataSourceConfig> copy = new ArrayList<>();
        if (dataSources != null) {
            for (MybatisXDataSourceConfig cfg : dataSources) {
                if (cfg != null) {
                    copy.add(cfg.copy());
                }
            }
        }
        this.dataSources = copy;
    }

    public @Nullable MybatisXDataSourceConfig findById(@Nullable String id) {
        if (id == null || id.isBlank()) {
            return null;
        }
        for (MybatisXDataSourceConfig cfg : getDataSources()) {
            if (Objects.equals(id, cfg.getId())) {
                return cfg;
            }
        }
        return null;
    }

    public @NotNull List<DbmsDefaultUrlParams> getCustomDefaultUrlParams() {
        if (customDefaultUrlParams == null) {
            customDefaultUrlParams = new ArrayList<>();
        }
        return customDefaultUrlParams;
    }

    public void setCustomDefaultUrlParams(@Nullable List<DbmsDefaultUrlParams> customDefaultUrlParams) {
        List<DbmsDefaultUrlParams> copy = new ArrayList<>();
        if (customDefaultUrlParams != null) {
            for (DbmsDefaultUrlParams item : customDefaultUrlParams) {
                if (item != null && !item.getDbmsType().isBlank()) {
                    copy.add(item.copy());
                }
            }
        }
        this.customDefaultUrlParams = copy;
    }

    /**
     * Resolves effective global default URL parameters for the given DBMS:
     * returns user-customized defaults if configured for that DBMS, otherwise the built-in defaults.
     */
    public @NotNull List<UrlParamEntry> getEffectiveDefaultUrlParams(@NotNull DbmsType dbms) {
        for (DbmsDefaultUrlParams item : getCustomDefaultUrlParams()) {
            if (dbms.name().equalsIgnoreCase(item.getDbmsType())) {
                List<UrlParamEntry> copy = new ArrayList<>(item.getParams().size());
                for (UrlParamEntry entry : item.getParams()) {
                    if (entry != null) {
                        copy.add(entry.copy());
                    }
                }
                return copy;
            }
        }
        return dbms.buildBuiltInDefaultUrlParams();
    }

    public @NotNull Map<DbmsType, List<UrlParamEntry>> snapshotEffectiveDefaultUrlParamsMap() {
        Map<DbmsType, List<UrlParamEntry>> map = new LinkedHashMap<>();
        for (DbmsType dbms : DbmsType.values()) {
            map.put(dbms, getEffectiveDefaultUrlParams(dbms));
        }
        return map;
    }

    /**
     * Replaces customized default URL params from a per-DBMS map, storing only entries that
     * differ from built-in defaults to keep XML clean.
     */
    public void replaceDefaultUrlParamsMap(@NotNull Map<DbmsType, List<UrlParamEntry>> map) {
        List<DbmsDefaultUrlParams> next = new ArrayList<>();
        for (Map.Entry<DbmsType, List<UrlParamEntry>> e : map.entrySet()) {
            DbmsType dbms = e.getKey();
            List<UrlParamEntry> candidate = normalizeParams(e.getValue());
            List<UrlParamEntry> builtIn = normalizeParams(dbms.buildBuiltInDefaultUrlParams());
            if (!candidate.equals(builtIn)) {
                next.add(new DbmsDefaultUrlParams(dbms.name(), candidate));
            }
        }
        this.customDefaultUrlParams = next;
    }

    public @NotNull String getCustomDriverDownloadRepoUrl() {
        return customDriverDownloadRepoUrl == null ? "" : customDriverDownloadRepoUrl;
    }

    public void setCustomDriverDownloadRepoUrl(@Nullable String customDriverDownloadRepoUrl) {
        this.customDriverDownloadRepoUrl = customDriverDownloadRepoUrl == null ? "" : customDriverDownloadRepoUrl.trim();
    }

    public @NotNull String getCustomDriversDir() {
        return customDriversDir == null ? "" : customDriversDir;
    }

    public void setCustomDriversDir(@Nullable String customDriversDir) {
        this.customDriversDir = customDriversDir == null ? "" : customDriversDir.trim();
    }

    public @NotNull String getDataSourceProviderMode() {
        return dataSourceProviderMode == null ? "" : dataSourceProviderMode;
    }

    public void setDataSourceProviderMode(@Nullable String dataSourceProviderMode) {
        this.dataSourceProviderMode = dataSourceProviderMode == null ? "" : dataSourceProviderMode.trim();
    }

    public @NotNull DataSourceProviderMode resolveProviderMode(boolean databasePluginAvailable) {
        return DataSourceProviderMode.resolveEffective(dataSourceProviderMode, databasePluginAvailable);
    }

    public void setProviderMode(@Nullable DataSourceProviderMode mode) {
        this.dataSourceProviderMode = mode == null ? "" : mode.name();
    }

    public @NotNull String getDataSourceBindingScope() {
        return dataSourceBindingScope == null ? "" : dataSourceBindingScope;
    }

    public void setDataSourceBindingScope(@Nullable String dataSourceBindingScope) {
        this.dataSourceBindingScope = dataSourceBindingScope == null ? "" : dataSourceBindingScope.trim();
    }

    public @NotNull DataSourceBindingScope resolveBindingScope() {
        return DataSourceBindingScope.fromCode(dataSourceBindingScope);
    }

    public void setBindingScope(@Nullable DataSourceBindingScope scope) {
        this.dataSourceBindingScope = scope == null ? "" : scope.name();
    }

    public static @NotNull DataSourceBindingScope resolveBindingScopeSafe() {
        if (ApplicationManager.getApplication() == null) {
            return DataSourceBindingScope.PROJECT;
        }
        try {
            MybatisXDataSourceState state = getInstance();
            return state == null ? DataSourceBindingScope.PROJECT : state.resolveBindingScope();
        } catch (RuntimeException ignored) {
            return DataSourceBindingScope.PROJECT;
        }
    }

    public boolean isSyncIdeaSqlResolutionScope() {
        return syncIdeaSqlResolutionScope;
    }

    public void setSyncIdeaSqlResolutionScope(boolean syncIdeaSqlResolutionScope) {
        this.syncIdeaSqlResolutionScope = syncIdeaSqlResolutionScope;
    }

    public static boolean isSyncIdeaSqlResolutionScopeSafe() {
        if (ApplicationManager.getApplication() == null) {
            return false;
        }
        try {
            MybatisXDataSourceState state = getInstance();
            return state != null && state.isSyncIdeaSqlResolutionScope();
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    public boolean isAutoDisabledIdeaSqlInjectionOnce() {
        return autoDisabledIdeaSqlInjectionOnce;
    }

    public void setAutoDisabledIdeaSqlInjectionOnce(boolean autoDisabledIdeaSqlInjectionOnce) {
        this.autoDisabledIdeaSqlInjectionOnce = autoDisabledIdeaSqlInjectionOnce;
    }

    public boolean isValidateTagSqlSyntax() {
        return validateTagSqlSyntax;
    }

    public void setValidateTagSqlSyntax(boolean validateTagSqlSyntax) {
        this.validateTagSqlSyntax = validateTagSqlSyntax;
    }

    public static boolean isValidateTagSqlSyntaxSafe() {
        if (ApplicationManager.getApplication() == null) {
            return true;
        }
        try {
            MybatisXDataSourceState state = getInstance();
            return state == null || state.isValidateTagSqlSyntax();
        } catch (RuntimeException ignored) {
            return true;
        }
    }

    public boolean isShowMapperXmlDataSourceBar() {
        return showMapperXmlDataSourceBar;
    }

    public void setShowMapperXmlDataSourceBar(boolean showMapperXmlDataSourceBar) {
        this.showMapperXmlDataSourceBar = showMapperXmlDataSourceBar;
    }

    public static boolean isShowMapperXmlDataSourceBarSafe() {
        if (ApplicationManager.getApplication() == null) {
            return true;
        }
        try {
            MybatisXDataSourceState state = getInstance();
            return state == null || state.isShowMapperXmlDataSourceBar();
        } catch (RuntimeException ignored) {
            return true;
        }
    }

    public boolean isShowInUltimateWhenDatabasePluginPresent() {
        return showInUltimateWhenDatabasePluginPresent;
    }

    public void setShowInUltimateWhenDatabasePluginPresent(boolean showInUltimateWhenDatabasePluginPresent) {
        this.showInUltimateWhenDatabasePluginPresent = showInUltimateWhenDatabasePluginPresent;
    }

    public @NotNull String getDefaultMethodLogicDeleteMode() {
        return defaultMethodLogicDeleteMode == null || defaultMethodLogicDeleteMode.isBlank()
            ? LogicDeleteMode.AUTO.name()
            : defaultMethodLogicDeleteMode;
    }

    public void setDefaultMethodLogicDeleteMode(@Nullable String mode) {
        this.defaultMethodLogicDeleteMode = mode == null || mode.isBlank()
            ? LogicDeleteMode.AUTO.name()
            : mode.trim();
    }

    public @NotNull LogicDeleteMode resolveDefaultMethodLogicDeleteMode() {
        return LogicDeleteMode.fromName(defaultMethodLogicDeleteMode);
    }

    public void setDefaultMethodLogicDeleteModeEnum(@NotNull LogicDeleteMode mode) {
        this.defaultMethodLogicDeleteMode = mode.name();
    }

    public static @NotNull LogicDeleteMode resolveDefaultMethodLogicDeleteModeSafe() {
        if (ApplicationManager.getApplication() == null) {
            return LogicDeleteMode.AUTO;
        }
        try {
            MybatisXDataSourceState state = getInstance();
            return state == null ? LogicDeleteMode.AUTO : state.resolveDefaultMethodLogicDeleteMode();
        } catch (RuntimeException ignored) {
            return LogicDeleteMode.AUTO;
        }
    }

    public @NotNull String getDefaultLogicDeleteColumn() {
        return defaultLogicDeleteColumn == null || defaultLogicDeleteColumn.isBlank()
            ? LogicDeleteConfig.DEFAULT_COLUMN
            : defaultLogicDeleteColumn.trim();
    }

    public void setDefaultLogicDeleteColumn(@Nullable String column) {
        this.defaultLogicDeleteColumn = column == null || column.isBlank()
            ? LogicDeleteConfig.DEFAULT_COLUMN
            : column.trim();
    }

    public static @NotNull String getDefaultLogicDeleteColumnSafe() {
        if (ApplicationManager.getApplication() == null) {
            return LogicDeleteConfig.DEFAULT_COLUMN;
        }
        try {
            MybatisXDataSourceState state = getInstance();
            return state == null ? LogicDeleteConfig.DEFAULT_COLUMN : state.getDefaultLogicDeleteColumn();
        } catch (RuntimeException ignored) {
            return LogicDeleteConfig.DEFAULT_COLUMN;
        }
    }

    public @NotNull String getDefaultLogicNotDeletedValue() {
        return defaultLogicNotDeletedValue == null || defaultLogicNotDeletedValue.isBlank()
            ? LogicDeleteConfig.DEFAULT_NOT_DELETED
            : defaultLogicNotDeletedValue.trim();
    }

    public void setDefaultLogicNotDeletedValue(@Nullable String value) {
        this.defaultLogicNotDeletedValue = value == null || value.isBlank()
            ? LogicDeleteConfig.DEFAULT_NOT_DELETED
            : value.trim();
    }

    public static @NotNull String getDefaultLogicNotDeletedValueSafe() {
        if (ApplicationManager.getApplication() == null) {
            return LogicDeleteConfig.DEFAULT_NOT_DELETED;
        }
        try {
            MybatisXDataSourceState state = getInstance();
            return state == null ? LogicDeleteConfig.DEFAULT_NOT_DELETED : state.getDefaultLogicNotDeletedValue();
        } catch (RuntimeException ignored) {
            return LogicDeleteConfig.DEFAULT_NOT_DELETED;
        }
    }

    public @NotNull String getDefaultLogicDeletedValue() {
        return defaultLogicDeletedValue == null || defaultLogicDeletedValue.isBlank()
            ? LogicDeleteConfig.DEFAULT_DELETED
            : defaultLogicDeletedValue.trim();
    }

    public void setDefaultLogicDeletedValue(@Nullable String value) {
        this.defaultLogicDeletedValue = value == null || value.isBlank()
            ? LogicDeleteConfig.DEFAULT_DELETED
            : value.trim();
    }

    public static @NotNull String getDefaultLogicDeletedValueSafe() {
        if (ApplicationManager.getApplication() == null) {
            return LogicDeleteConfig.DEFAULT_DELETED;
        }
        try {
            MybatisXDataSourceState state = getInstance();
            return state == null ? LogicDeleteConfig.DEFAULT_DELETED : state.getDefaultLogicDeletedValue();
        } catch (RuntimeException ignored) {
            return LogicDeleteConfig.DEFAULT_DELETED;
        }
    }

    public @NotNull String getDefaultMethodParseMode() {
        return defaultMethodParseMode == null || defaultMethodParseMode.isBlank()
            ? DefaultMethodParseMode.LENIENT.name()
            : defaultMethodParseMode;
    }

    public void setDefaultMethodParseMode(@Nullable String mode) {
        this.defaultMethodParseMode = mode == null || mode.isBlank()
            ? DefaultMethodParseMode.LENIENT.name()
            : mode.trim();
    }

    public @NotNull DefaultMethodParseMode resolveDefaultMethodParseMode() {
        return DefaultMethodParseMode.fromName(defaultMethodParseMode);
    }

    public void setDefaultMethodParseModeEnum(@NotNull DefaultMethodParseMode mode) {
        this.defaultMethodParseMode = mode.name();
    }

    public static @NotNull DefaultMethodParseMode resolveDefaultMethodParseModeSafe() {
        if (ApplicationManager.getApplication() == null) {
            return DefaultMethodParseMode.LENIENT;
        }
        try {
            MybatisXDataSourceState state = getInstance();
            return state == null ? DefaultMethodParseMode.LENIENT : state.resolveDefaultMethodParseMode();
        } catch (RuntimeException ignored) {
            return DefaultMethodParseMode.LENIENT;
        }
    }

    public boolean isShowAnnotationSqlInlay() {
        return showAnnotationSqlInlay;
    }

    public void setShowAnnotationSqlInlay(boolean showAnnotationSqlInlay) {
        this.showAnnotationSqlInlay = showAnnotationSqlInlay;
    }

    public static boolean isShowAnnotationSqlInlaySafe() {
        if (ApplicationManager.getApplication() == null) {
            return true;
        }
        try {
            MybatisXDataSourceState state = getInstance();
            return state == null || state.isShowAnnotationSqlInlay();
        } catch (RuntimeException ignored) {
            return true;
        }
    }

    public boolean isShowDefaultMethodSqlInlay() {
        return showDefaultMethodSqlInlay;
    }

    public void setShowDefaultMethodSqlInlay(boolean showDefaultMethodSqlInlay) {
        this.showDefaultMethodSqlInlay = showDefaultMethodSqlInlay;
    }

    public static boolean isShowDefaultMethodSqlInlaySafe() {
        if (ApplicationManager.getApplication() == null) {
            return true;
        }
        try {
            MybatisXDataSourceState state = getInstance();
            return state == null || state.isShowDefaultMethodSqlInlay();
        } catch (RuntimeException ignored) {
            return true;
        }
    }

    public boolean isShowXmlBoundMethodSqlInlay() {
        return showXmlBoundMethodSqlInlay;
    }

    public void setShowXmlBoundMethodSqlInlay(boolean showXmlBoundMethodSqlInlay) {
        this.showXmlBoundMethodSqlInlay = showXmlBoundMethodSqlInlay;
    }

    public static boolean isShowXmlBoundMethodSqlInlaySafe() {
        if (ApplicationManager.getApplication() == null) {
            return true;
        }
        try {
            MybatisXDataSourceState state = getInstance();
            return state == null || state.isShowXmlBoundMethodSqlInlay();
        } catch (RuntimeException ignored) {
            return true;
        }
    }

    public boolean isShowCallerRunSqlGutter() {
        return showCallerRunSqlGutter;
    }

    public void setShowCallerRunSqlGutter(boolean showCallerRunSqlGutter) {
        this.showCallerRunSqlGutter = showCallerRunSqlGutter;
    }

    public static boolean isShowCallerRunSqlGutterSafe() {
        if (ApplicationManager.getApplication() == null) {
            return true;
        }
        try {
            MybatisXDataSourceState state = getInstance();
            return state == null || state.isShowCallerRunSqlGutter();
        } catch (RuntimeException ignored) {
            return true;
        }
    }

    public void addChangeListener(@NotNull Runnable listener) {
        changeListeners.add(listener);
    }

    public void removeChangeListener(@NotNull Runnable listener) {
        changeListeners.remove(listener);
    }

    public void notifyChanged() {
        for (Runnable listener : changeListeners) {
            try {
                listener.run();
            } catch (RuntimeException ignored) {
            }
        }
    }

    @Override
    public @Nullable MybatisXDataSourceState getState() {
        return this;
    }

    @Override
    public void loadState(@NotNull MybatisXDataSourceState state) {
        XmlSerializerUtil.copyBean(state, this);
    }

    private static @NotNull List<UrlParamEntry> normalizeParams(@Nullable List<UrlParamEntry> input) {
        List<UrlParamEntry> out = new ArrayList<>();
        if (input != null) {
            for (UrlParamEntry entry : input) {
                if (entry != null && !entry.getKey().isBlank()) {
                    out.add(entry.copy());
                }
            }
        }
        return out;
    }

    /**
     * XmlSerializer-friendly bean storing customized default URL parameters for one DBMS.
     */
    public static class DbmsDefaultUrlParams implements Serializable {
        private String dbmsType = "";
        private List<UrlParamEntry> params = new ArrayList<>();

        public DbmsDefaultUrlParams() {
        }

        public DbmsDefaultUrlParams(@Nullable String dbmsType, @Nullable List<UrlParamEntry> params) {
            this.dbmsType = dbmsType == null ? "" : dbmsType.trim();
            setParams(params);
        }

        public @NotNull String getDbmsType() {
            return dbmsType == null ? "" : dbmsType;
        }

        public void setDbmsType(@Nullable String dbmsType) {
            this.dbmsType = dbmsType == null ? "" : dbmsType.trim();
        }

        public @NotNull List<UrlParamEntry> getParams() {
            if (params == null) {
                params = new ArrayList<>();
            }
            return params;
        }

        public void setParams(@Nullable List<UrlParamEntry> params) {
            List<UrlParamEntry> copy = new ArrayList<>();
            if (params != null) {
                for (UrlParamEntry entry : params) {
                    if (entry != null && !entry.getKey().isBlank()) {
                        copy.add(entry.copy());
                    }
                }
            }
            this.params = copy;
        }

        public @NotNull DbmsDefaultUrlParams copy() {
            return new DbmsDefaultUrlParams(getDbmsType(), getParams());
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof DbmsDefaultUrlParams that)) return false;
            return Objects.equals(getDbmsType(), that.getDbmsType())
                && Objects.equals(getParams(), that.getParams());
        }

        @Override
        public int hashCode() {
            return Objects.hash(getDbmsType(), getParams());
        }
    }
}
