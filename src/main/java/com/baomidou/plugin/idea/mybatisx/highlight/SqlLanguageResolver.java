package com.baomidou.plugin.idea.mybatisx.highlight;

import com.baomidou.plugin.idea.mybatisx.datasource.storage.ProjectMapperDataSourceService;
import com.baomidou.plugin.idea.mybatisx.format.config.CustomDialectConfig;
import com.baomidou.plugin.idea.mybatisx.format.config.SqlHighlightingMode;
import com.baomidou.plugin.idea.mybatisx.format.config.SqlValidationMode;
import com.baomidou.plugin.idea.mybatisx.format.dialect.BuiltInDialects;
import com.baomidou.plugin.idea.mybatisx.format.dialect.DbVersion;
import com.baomidou.plugin.idea.mybatisx.format.dialect.DialectRegistry;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlDialect;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlKeywordVersionRegistry;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.rules.SqlValidationRuleRegistry;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.rules.SqlValidationRulesFileStore;
import com.baomidou.plugin.idea.mybatisx.injection.IdeaBuiltInSqlInjectionManager;
import com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings;
import com.baomidou.plugin.idea.mybatisx.setting.SqlFormatterSettingsState;
import com.baomidou.plugin.idea.mybatisx.setting.SqlKeywordVersionSettingsState;
import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer;
import com.intellij.injected.editor.VirtualFileWindow;
import com.intellij.lang.Language;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.PathManager;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManager;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileManager;
import com.intellij.openapi.vfs.newvfs.BulkFileListener;
import com.intellij.openapi.vfs.newvfs.events.VFileEvent;
import com.intellij.util.FileContentUtilCore;
import com.intellij.util.messages.MessageBusConnection;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Resolves the target SQL language for injection/highlighting based on {@link SqlHighlightingMode}
 * and caches the global {@link SqlDialect} derived solely from {@link MybatisXSettings} (no disk I/O).
 */
public final class SqlLanguageResolver {

    private static volatile DialectSnapshot cachedDialect;
    private static volatile boolean rulesSupplierRegistered;
    private static volatile boolean rulesFileListenerRegistered;
    private static volatile boolean keywordVersionSupplierRegistered;

    private SqlLanguageResolver() {
    }

    /**
     * Resolves the standalone global SQL validation rules JSON file path
     * ({@code $APP_CONFIG$/mybatisx-sql-validation-rules.json}), or {@code null} when no
     * IntelliJ application is active (e.g. pure unit tests).
     */
    public static @Nullable Path getValidationRulesFilePath() {
        if (ApplicationManager.getApplication() == null) {
            return null;
        }
        try {
            return PathManager.getConfigDir().resolve("options").resolve(SqlValidationRulesFileStore.FILE_NAME);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    /**
     * Ensures {@link SqlValidationRuleRegistry} reads user-configured validation/rewrite rules from
     * {@code $APP_CONFIG$/mybatisx-sql-validation-rules.json}, migrating legacy
     * {@code mybatisx.xml} {@code validationRulesJson} safely on first access without deleting the
     * backup field. Also subscribes to VFS saves for live hot-reload.
     */
    public static void ensureValidationRulesProviderRegistered() {
        if (ApplicationManager.getApplication() == null) {
            return;
        }
        if (!rulesSupplierRegistered) {
            rulesSupplierRegistered = true;
            SqlValidationRuleRegistry.setUserRulesSupplier(() -> {
                if (ApplicationManager.getApplication() == null) {
                    return null;
                }
                try {
                    Path rulesFile = getValidationRulesFilePath();
                    SqlFormatterSettingsState state = MybatisXSettings.getInstance().getSqlFormatter();
                    String legacyJson = state == null ? null : state.getValidationRulesJson();
                    if (rulesFile != null) {
                        SqlValidationRulesFileStore.migrateLegacyIfNeeded(rulesFile, legacyJson);
                        String fromFile = SqlValidationRulesFileStore.readCached(rulesFile);
                        if (fromFile != null) {
                            return fromFile;
                        }
                    }
                    return legacyJson;
                } catch (RuntimeException ignored) {
                    return null;
                }
            });
        }
        if (!rulesFileListenerRegistered) {
            rulesFileListenerRegistered = true;
            try {
                MessageBusConnection conn = ApplicationManager.getApplication().getMessageBus().connect();
                conn.subscribe(VirtualFileManager.VFS_CHANGES, new BulkFileListener() {
                    @Override
                    public void after(@NotNull List<? extends @NotNull VFileEvent> events) {
                        boolean relevant = false;
                        for (VFileEvent event : events) {
                            String path = event.getPath();
                            if (path.endsWith("/" + SqlValidationRulesFileStore.FILE_NAME)
                                || path.endsWith("\\" + SqlValidationRulesFileStore.FILE_NAME)
                                || path.equals(SqlValidationRulesFileStore.FILE_NAME)) {
                                relevant = true;
                                break;
                            }
                        }
                        if (relevant) {
                            SqlValidationRulesFileStore.invalidateCache();
                            SqlValidationRuleRegistry.invalidateUserRules();
                            ApplicationManager.getApplication().invokeLater(() -> invalidateAndRefreshEditors(false));
                        }
                    }
                });
            } catch (RuntimeException ignored) {
            }
        }
    }

    /**
     * Ensures {@link SqlKeywordVersionRegistry} reads persisted fallback default database versions
     * and user-defined keyword-version rules from {@link MybatisXSettings}.
     */
    public static void ensureKeywordVersionProviderRegistered() {
        if (keywordVersionSupplierRegistered) {
            return;
        }
        if (ApplicationManager.getApplication() == null) {
            return;
        }
        keywordVersionSupplierRegistered = true;
        SqlKeywordVersionRegistry.setUserConfigSupplier(() -> {
            if (ApplicationManager.getApplication() == null) {
                return SqlKeywordVersionRegistry.UserKeywordVersionConfig.EMPTY;
            }
            try {
                SqlKeywordVersionSettingsState state = MybatisXSettings.getInstance().getSqlKeywordVersion();
                return state == null
                    ? SqlKeywordVersionRegistry.UserKeywordVersionConfig.EMPTY
                    : state.toUserKeywordVersionConfig();
            } catch (RuntimeException ignored) {
                return SqlKeywordVersionRegistry.UserKeywordVersionConfig.EMPTY;
            }
        });
    }

    public static boolean hasExternalSqlLanguage() {
        return Language.findLanguageByID("SQL") != null;
    }

    public static @NotNull SqlHighlightingMode getHighlightingMode() {
        if (ApplicationManager.getApplication() == null) {
            return SqlHighlightingMode.AUTO;
        }
        try {
            return MybatisXSettings.getInstance().getSqlHighlightingModeOption();
        } catch (RuntimeException ignored) {
            return SqlHighlightingMode.AUTO;
        }
    }

    /**
     * Returns the SQL {@link Language} to inject:
     * <ul>
     *   <li>{@link SqlHighlightingMode#DISABLED}: {@code null}</li>
     *   <li>{@link SqlHighlightingMode#ALWAYS}: {@link MyBatisXSqlLanguage#INSTANCE}</li>
     *   <li>{@link SqlHighlightingMode#AUTO}: external {@code SQL} language if available, otherwise {@link MyBatisXSqlLanguage#INSTANCE}</li>
     * </ul>
     */
    public static @Nullable Language resolveTargetSqlLanguage() {
        SqlHighlightingMode mode = getHighlightingMode();
        if (mode == SqlHighlightingMode.DISABLED) {
            return null;
        }
        if (mode == SqlHighlightingMode.ALWAYS) {
            return MyBatisXSqlLanguage.INSTANCE;
        }
        Language external = Language.findLanguageByID("SQL");
        return external != null ? external : MyBatisXSqlLanguage.INSTANCE;
    }

    /**
     * Returns {@code true} when Java/Kotlin MyBatis statement annotations should inject
     * {@link MyBatisXSqlLanguage#INSTANCE} (aligned with Mapper XML: active unless highlighting is
     * {@code DISABLED} or IDEA's built-in MyBatis SQL injection is explicitly kept enabled in Ultimate
     * {@code AUTO} mode).
     */
    public static boolean shouldInjectAnnotationFallbackSql(@Nullable Project project) {
        return shouldInjectAnnotationFallbackSql(
            getHighlightingMode(),
            hasExternalSqlLanguage(),
            IdeaBuiltInSqlInjectionManager.hasEnabledMybatisMapperSqlInjection(project)
        );
    }

    public static boolean shouldInjectAnnotationFallbackSql(@NotNull SqlHighlightingMode mode,
                                                            boolean hasExternalSqlLanguage,
                                                            boolean ideaBuiltInMybatisInjectionEnabled) {
        if (mode == SqlHighlightingMode.DISABLED) {
            return false;
        }
        if (mode == SqlHighlightingMode.ALWAYS) {
            return true;
        }
        return !hasExternalSqlLanguage || !ideaBuiltInMybatisInjectionEnabled;
    }

    /**
     * Resolves the target SQL language for Java/Kotlin MyBatis statement annotations
     * ({@code @Select/@Insert/@Update/@Delete}), preferring {@link MyBatisXSqlLanguage#INSTANCE}
     * consistently with Mapper XML so MyBatisX drives highlighting, completion, and validation cleanly.
     */
    public static @Nullable Language resolveTargetAnnotationSqlLanguage(@Nullable Project project) {
        SqlHighlightingMode mode = getHighlightingMode();
        if (mode == SqlHighlightingMode.DISABLED) {
            return null;
        }
        if (shouldInjectAnnotationFallbackSql(project)) {
            return MyBatisXSqlLanguage.INSTANCE;
        }
        return resolveTargetSqlLanguage();
    }

    /**
     * Returns {@code true} when {@link MyBatisXSqlLanguage#INSTANCE} should be injected inside
     * Mapper XML statement tags ({@code ALWAYS}, no external SQL plugin, or IDEA's built-in
     * MyBatis/iBatis XML SQL injection rules are explicitly disabled).
     */
    public static boolean shouldInjectFallbackSql() {
        return shouldInjectFallbackSql(null);
    }

    public static boolean shouldInjectFallbackSql(@Nullable Project project) {
        return shouldInjectFallbackSql(
            getHighlightingMode(),
            hasExternalSqlLanguage(),
            IdeaBuiltInSqlInjectionManager.areMybatisMapperSqlInjectionsDisabled(project)
        );
    }

    public static boolean shouldInjectFallbackSql(@NotNull SqlHighlightingMode mode,
                                                  boolean hasExternalSqlLanguage,
                                                  boolean ideaBuiltInMybatisInjectionDisabled) {
        if (mode == SqlHighlightingMode.DISABLED) {
            return false;
        }
        if (mode == SqlHighlightingMode.ALWAYS) {
            return true;
        }
        return !hasExternalSqlLanguage || ideaBuiltInMybatisInjectionDisabled;
    }

    /**
     * Returns {@code true} when standalone {@code .sql} files should use {@link MyBatisXSqlFileType}
     * (Community Edition / no external SQL language plugin only).
     */
    public static boolean shouldHighlightStandaloneSqlFiles() {
        if (ApplicationManager.getApplication() == null || hasExternalSqlLanguage()) {
            return false;
        }
        if (getHighlightingMode() == SqlHighlightingMode.DISABLED) {
            return false;
        }
        try {
            return MybatisXSettings.getInstance().isSqlHighlightStandaloneSqlFiles();
        } catch (RuntimeException ignored) {
            return true;
        }
    }

    public static @NotNull SqlValidationMode getValidationMode() {
        if (ApplicationManager.getApplication() == null) {
            return SqlValidationMode.AUTO;
        }
        try {
            return MybatisXSettings.getInstance().getSqlValidationModeOption();
        } catch (RuntimeException ignored) {
            return SqlValidationMode.AUTO;
        }
    }

    /**
     * Returns {@code true} when Druid-based SQL syntax validation is active:
     * <ul>
     *   <li>{@link SqlValidationMode#DISABLED}: {@code false}</li>
     *   <li>{@link SqlValidationMode#ALWAYS}: {@code true}</li>
     *   <li>{@link SqlValidationMode#AUTO}: {@code true} only when no external {@code SQL} plugin is installed</li>
     * </ul>
     */
    public static boolean isSqlSyntaxValidationEnabled() {
        SqlValidationMode mode = getValidationMode();
        if (mode == SqlValidationMode.DISABLED) {
            return false;
        }
        if (mode == SqlValidationMode.ALWAYS) {
            return true;
        }
        return !hasExternalSqlLanguage();
    }

    /**
     * Resolves the global {@link SqlDialect} without applying database version filtering.
     */
    public static @NotNull SqlDialect resolveGlobalDialectRaw() {
        ensureValidationRulesProviderRegistered();
        ensureKeywordVersionProviderRegistered();
        if (ApplicationManager.getApplication() == null) {
            return BuiltInDialects.ansi();
        }
        MybatisXSettings settings;
        SqlFormatterSettingsState state;
        try {
            settings = MybatisXSettings.getInstance();
            state = settings.getSqlFormatter();
        } catch (RuntimeException ignored) {
            return BuiltInDialects.ansi();
        }
        String dialectName = (state != null && state.getDialect() != null && !state.getDialect().isBlank())
            ? state.getDialect().trim()
            : "ansi";
        Map<String, SqlFormatterSettingsState.CustomDialectState> rawCustom = state == null ? null : state.getCustomDialects();
        int customHash = rawCustom == null ? 0 : rawCustom.hashCode();
        DialectSnapshot snap = cachedDialect;
        if (snap != null
            && Objects.equals(snap.dialectName, dialectName)
            && snap.customHash == customHash
            && Objects.equals(snap.customSnapshot, rawCustom)) {
            return snap.dialect;
        }
        Map<String, CustomDialectConfig> customConfigs = new LinkedHashMap<>();
        Map<String, SqlFormatterSettingsState.CustomDialectState> customCopy = new LinkedHashMap<>();
        if (rawCustom != null) {
            for (Map.Entry<String, SqlFormatterSettingsState.CustomDialectState> entry : rawCustom.entrySet()) {
                if (entry.getKey() != null && !entry.getKey().isBlank() && entry.getValue() != null) {
                    customConfigs.put(entry.getKey().trim(), entry.getValue().toCustomDialectConfig());
                    customCopy.put(entry.getKey(), entry.getValue().copy());
                }
            }
        }
        SqlDialect resolved = new DialectRegistry(customConfigs).resolve(dialectName);
        cachedDialect = new DialectSnapshot(dialectName, customHash, customCopy, resolved);
        return resolved;
    }

    /**
     * Resolves the global {@link SqlDialect} used by SQL highlighting and syntax validation
     * from {@link MybatisXSettings#getSqlFormatter()} with fallback database version filtering applied.
     */
    public static @NotNull SqlDialect resolveGlobalDialect() {
        SqlDialect raw = resolveGlobalDialectRaw();
        DbVersion defaultVer = SqlKeywordVersionRegistry.resolveDefaultVersion(raw.getName());
        return SqlKeywordVersionRegistry.applyVersion(raw, defaultVer);
    }

    /**
     * Resolves the effective version-aware {@link SqlDialect} for the given project, preferring
     * its active bound DataSource's DBMS and detected server version when available.
     */
    public static @NotNull SqlDialect resolveDialectForProject(@Nullable Project project) {
        return resolveDialectForContext(project, null, null);
    }

    /**
     * Resolves the effective version-aware {@link SqlDialect} for {@code virtualFile}, unwrapping
     * injected {@link VirtualFileWindow} instances to locate the host Mapper XML file binding.
     */
    public static @NotNull SqlDialect resolveDialectForFile(@Nullable Project project,
                                                            @Nullable VirtualFile virtualFile) {
        VirtualFile effectiveFile = virtualFile instanceof VirtualFileWindow window
            ? window.getDelegate()
            : virtualFile;
        String filePath = effectiveFile != null ? effectiveFile.getPath() : null;
        return resolveDialectForContext(project, filePath, null);
    }

    /**
     * Resolves the effective version-aware {@link SqlDialect} for a specific Mapper XML file and
     * optional statement tag {@code id}, honoring Project / XML File / Tag DataSource bindings,
     * auto-detected database versions, and configured default fallback versions.
     */
    public static @NotNull SqlDialect resolveDialectForContext(@Nullable Project project,
                                                               @Nullable String filePath,
                                                               @Nullable String statementId) {
        ensureValidationRulesProviderRegistered();
        ensureKeywordVersionProviderRegistered();
        if (project != null && !project.isDisposed()) {
            ProjectMapperDataSourceService dsService = ProjectMapperDataSourceService.getInstance(project);
            if (dsService != null) {
                return dsService.resolveEffectiveDialect(filePath, statementId);
            }
        }
        return resolveGlobalDialect();
    }

    /**
     * Resolves a {@link SqlDialect} from an explicit dialect name and custom dialect map (used by live preview).
     */
    public static @NotNull SqlDialect resolveDialect(@Nullable String dialectName,
                                                     @Nullable Map<String, CustomDialectConfig> customDialects) {
        return resolveDialect(dialectName, customDialects, null);
    }

    /**
     * Resolves a version-aware {@link SqlDialect} from an explicit dialect name, custom dialect map,
     * and optional draft {@link SqlKeywordVersionSettingsState} (used by live settings preview).
     */
    public static @NotNull SqlDialect resolveDialect(@Nullable String dialectName,
                                                     @Nullable Map<String, CustomDialectConfig> customDialects,
                                                     @Nullable SqlKeywordVersionSettingsState versionSettings) {
        ensureKeywordVersionProviderRegistered();
        SqlDialect raw = new DialectRegistry(customDialects).resolve(dialectName);
        if (versionSettings != null) {
            SqlKeywordVersionRegistry.UserKeywordVersionConfig cfg = versionSettings.toUserKeywordVersionConfig();
            DbVersion ver = SqlKeywordVersionRegistry.resolveDefaultVersion(raw.getName(), cfg);
            return SqlKeywordVersionRegistry.applyVersion(raw, ver, cfg.customEntries());
        }
        DbVersion ver = SqlKeywordVersionRegistry.resolveDefaultVersion(raw.getName());
        return SqlKeywordVersionRegistry.applyVersion(raw, ver);
    }

    /**
     * Invalidates cached dialect metadata and refreshes open editors / re-injects languages after settings change.
     */
    public static void invalidateAndRefreshEditors(boolean reparseOpenFiles) {
        cachedDialect = null;
        ensureValidationRulesProviderRegistered();
        ensureKeywordVersionProviderRegistered();
        SqlValidationRuleRegistry.invalidateUserRules();
        SqlKeywordVersionRegistry.invalidateUserConfig();
        if (ApplicationManager.getApplication() == null) {
            return;
        }
        EditorFactory.getInstance().refreshAllEditors();
        for (Project project : ProjectManager.getInstance().getOpenProjects()) {
            if (project.isDisposed()) {
                continue;
            }
            if (reparseOpenFiles) {
                VirtualFile[] openFiles = FileEditorManager.getInstance(project).getOpenFiles();
                if (openFiles.length > 0) {
                    FileContentUtilCore.reparseFiles(Arrays.asList(openFiles));
                }
            }
            DaemonCodeAnalyzer.getInstance(project).restart();
        }
    }

    private record DialectSnapshot(
        String dialectName,
        int customHash,
        Map<String, SqlFormatterSettingsState.CustomDialectState> customSnapshot,
        SqlDialect dialect
    ) {
    }
}
