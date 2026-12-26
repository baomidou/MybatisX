package com.baomidou.plugin.idea.mybatisx.highlight.validation.druid;

import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlDialect;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.SqlSchemaMetadata;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.SqlSyntaxError;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.SqlSyntaxValidator.ValidationResult;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.druid.DruidArtifactLocator.ProjectDruidCandidate;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.druid.DruidEngineClassLoader.LoadedExternalEngine;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.druid.impl.DruidEngineImpl;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.rules.SqlValidationRuleSet;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.SqlColumnOriginResolver.ColumnOrigin;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.SqlColumnOriginResolver.JdbcColumnSignal;
import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer;
import com.intellij.notification.NotificationGroupManager;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManager;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Application-scoped manager that resolves, caches, smoke-tests, hot-reloads, and safely falls back
 * {@link DruidEngine} instances across global and optional project-level configurations.
 * <p>
 * Safe to invoke without a running IntelliJ {@code Application} (returns bundled
 * {@link DruidEngineImpl#INSTANCE}).
 */
public final class DruidEngineManager implements Disposable {

    private static final Logger LOG = Logger.getInstance(DruidEngineManager.class);
    private static final String NOTIFICATION_GROUP_ID = "MybatisX Notification";
    private static final long PROJECT_PROBE_TTL_MS = 60_000L;

    public enum EffectiveSource {
        BUNDLED,
        LOCAL_JAR,
        DOWNLOADED,
        PROJECT_LIBRARY
    }

    public record RuntimeStatus(
        @NotNull EffectiveSource effectiveSource,
        @NotNull String effectiveVersion,
        @Nullable Path activeJarPath,
        boolean fromProjectOverride,
        boolean fallbackOccurred,
        @Nullable String fallbackReason,
        boolean olderThanBundled,
        @NotNull String bundledVersion
    ) {
    }

    public record ResolvedEngine(
        @NotNull DruidEngine engine,
        @NotNull RuntimeStatus status
    ) {
    }

    public record SmokeTestOutcome(
        boolean success,
        @Nullable String version,
        boolean olderThanBundled,
        @Nullable String errorMessage
    ) {
    }

    private record CachedExternalEntry(
        @NotNull String cacheKey,
        @NotNull Path jarPath,
        @NotNull String version,
        @NotNull DruidEngineClassLoader classLoader,
        @NotNull DruidEngine engine
    ) {
        void closeQuietly() {
            try {
                classLoader.close();
            } catch (IOException ignored) {
            }
        }
    }

    private record FailedEntry(@NotNull String reason) {
    }

    private record ProjectProbeEntry(@Nullable ProjectDruidCandidate candidate, long probedAtMs) {
    }

    private final Map<String, CachedExternalEntry> externalCache = new ConcurrentHashMap<>();
    private final Map<String, FailedEntry> failedCache = new ConcurrentHashMap<>();
    private final Map<String, ProjectProbeEntry> projectProbeCache = new ConcurrentHashMap<>();
    private final Set<String> notifiedFallbackKeys = ConcurrentHashMap.newKeySet();

    public static @Nullable DruidEngineManager getInstanceOrNull() {
        if (ApplicationManager.getApplication() == null) {
            return null;
        }
        try {
            return ApplicationManager.getApplication().getService(DruidEngineManager.class);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    /**
     * Static entry point usable from both IntelliJ runtime and standalone pure-Java unit tests.
     */
    public static @NotNull DruidEngine getEngine(@Nullable Project project) {
        DruidEngineManager manager = getInstanceOrNull();
        if (manager == null) {
            return DruidEngineImpl.INSTANCE;
        }
        return manager.resolveEngine(project).engine();
    }

    public static @NotNull RuntimeStatus getStatus(@Nullable Project project) {
        DruidEngineManager manager = getInstanceOrNull();
        if (manager == null) {
            String bundled = DruidVersion.getBundledVersion();
            return new RuntimeStatus(
                EffectiveSource.BUNDLED, bundled, null, false, false, null, false, bundled
            );
        }
        return manager.resolveEngine(project).status();
    }

    public @NotNull ResolvedEngine resolveEngine(@Nullable Project project) {
        String bundledVersion = DruidVersion.getBundledVersion();
        boolean fromProjectOverride = false;
        DruidRuntimeConfig config;

        ProjectDruidSettingsService projectService = ProjectDruidSettingsService.getInstance(project);
        if (projectService != null && projectService.isOverrideGlobal()) {
            fromProjectOverride = true;
            config = projectService.getRuntimeConfigCopy();
        } else {
            config = readGlobalConfigSafe();
        }

        DruidRuntimeMode mode = config.resolveMode();
        if (mode == DruidRuntimeMode.LOCAL_JAR) {
            String rawPath = config.getLocalJarPath();
            if (rawPath.isEmpty()) {
                return fallbackToBundled(
                    bundledVersion, fromProjectOverride,
                    "No local Druid JAR path configured", "empty-local-jar", project
                );
            }
            Path jarPath = Path.of(rawPath).toAbsolutePath().normalize();
            return loadExternalOrFallback(
                jarPath, EffectiveSource.LOCAL_JAR, bundledVersion, fromProjectOverride, project
            );
        }

        if (mode == DruidRuntimeMode.DOWNLOADED) {
            String version = config.getDownloadedVersion();
            Path jarPath = DruidArtifactLocator.resolveDownloadedJarPath(version);
            if (jarPath == null || !Files.isRegularFile(jarPath)) {
                return fallbackToBundled(
                    bundledVersion, fromProjectOverride,
                    "Downloaded Druid JAR not found for version: " + version,
                    "missing-downloaded:" + version, project
                );
            }
            return loadExternalOrFallback(
                jarPath, EffectiveSource.DOWNLOADED, bundledVersion, fromProjectOverride, project
            );
        }

        // BUNDLED mode (optionally upgraded when project contains a strictly newer Druid JAR)
        if (config.isAutoUseNewerProjectDruid() && project != null && !project.isDisposed()) {
            ProjectDruidCandidate candidate = probeProjectCached(project, bundledVersion);
            if (candidate != null) {
                return loadExternalOrFallback(
                    candidate.jarPath(), EffectiveSource.PROJECT_LIBRARY, bundledVersion, fromProjectOverride, project
                );
            }
        }

        return new ResolvedEngine(
            DruidEngineImpl.INSTANCE,
            new RuntimeStatus(EffectiveSource.BUNDLED, bundledVersion, null, fromProjectOverride, false, null, false, bundledVersion)
        );
    }

    /**
     * Validates a candidate external JAR in an isolated classloader without mutating active caches.
     */
    public static @NotNull SmokeTestOutcome smokeTestJar(@Nullable Path jarPath) {
        String bundled = DruidVersion.getBundledVersion();
        if (jarPath == null || !Files.isRegularFile(jarPath)) {
            return new SmokeTestOutcome(false, null, false, "JAR file does not exist");
        }
        if (!DruidVersion.hasParserClasses(jarPath)) {
            return new SmokeTestOutcome(false, null, false,
                "Selected JAR does not contain Druid SQL parser classes (SQLParserUtils / DbType)");
        }
        try {
            LoadedExternalEngine loaded = DruidEngineClassLoader.loadAndVerify(
                jarPath, DruidEngine.class.getClassLoader()
            );
            String version = loaded.engine().getDruidVersion();
            if (version == null || version.isBlank() || "unknown".equals(version)) {
                String fromJar = DruidVersion.readVersionFromJar(jarPath);
                if (fromJar != null && !fromJar.isBlank()) {
                    version = fromJar;
                }
            }
            loaded.classLoader().close();
            boolean older = DruidVersion.isOlder(version, bundled);
            return new SmokeTestOutcome(true, version, older, null);
        } catch (Throwable ex) {
            return new SmokeTestOutcome(false, null, false, DruidArtifactLocator.describeThrowable(ex));
        }
    }

    /**
     * Deletes a cached downloaded Druid JAR and releases its cached classloader if loaded.
     */
    public boolean deleteDownloadedJar(@NotNull Path jarPath) throws IOException {
        Path norm = jarPath.toAbsolutePath().normalize();
        externalCache.entrySet().removeIf(entry -> {
            if (entry.getValue().jarPath().equals(norm)) {
                entry.getValue().closeQuietly();
                return true;
            }
            return false;
        });
        failedCache.keySet().removeIf(key -> key.startsWith(norm + "@"));
        notifiedFallbackKeys.removeIf(key -> key.startsWith(norm + "@"));
        boolean deleted = Files.deleteIfExists(norm);
        if (deleted) {
            reloadAndRefreshEditors(null);
        }
        return deleted;
    }

    /**
     * Clears cached classloaders, negative caches, and project probes, then triggers live
     * editor re-analysis via {@link DaemonCodeAnalyzer#restart()}.
     */
    public void reloadAndRefreshEditors(@Nullable Project targetProject) {
        projectProbeCache.clear();
        failedCache.clear();
        notifiedFallbackKeys.clear();
        for (Map.Entry<String, CachedExternalEntry> entry : externalCache.entrySet()) {
            CachedExternalEntry removed = externalCache.remove(entry.getKey());
            if (removed != null) {
                removed.closeQuietly();
            }
        }
        restartDaemons(targetProject);
    }

    /**
     * Invalidates only the cached project-library probe (e.g. when user clicks Refresh).
     */
    public void clearProjectProbeCache(@Nullable Project project) {
        if (project == null) {
            projectProbeCache.clear();
        } else {
            projectProbeCache.remove(projectCacheKey(project));
        }
    }

    private @NotNull ResolvedEngine loadExternalOrFallback(@NotNull Path jarPath,
                                                           @NotNull EffectiveSource source,
                                                           @NotNull String bundledVersion,
                                                           boolean fromProjectOverride,
                                                           @Nullable Project project) {
        Path norm = jarPath.toAbsolutePath().normalize();
        if (!Files.isRegularFile(norm)) {
            return fallbackToBundled(
                bundledVersion, fromProjectOverride,
                "JAR file not found: " + norm, "missing:" + norm, project
            );
        }
        String cacheKey = buildCacheKey(norm);

        FailedEntry previousFailure = failedCache.get(cacheKey);
        if (previousFailure != null) {
            return fallbackToBundled(
                bundledVersion, fromProjectOverride, previousFailure.reason(), cacheKey, project
            );
        }

        CachedExternalEntry cached = externalCache.get(cacheKey);
        if (cached != null) {
            DruidEngine safeEngine = new FallbackDruidEngine(cached.engine(), cacheKey, norm, project);
            boolean older = DruidVersion.isOlder(cached.version(), bundledVersion);
            return new ResolvedEngine(
                safeEngine,
                new RuntimeStatus(source, cached.version(), norm, fromProjectOverride, false, null, older, bundledVersion)
            );
        }

        if (!DruidVersion.hasParserClasses(norm)) {
            String reason = "JAR does not contain Druid SQL parser classes: " + norm.getFileName();
            failedCache.put(cacheKey, new FailedEntry(reason));
            return fallbackToBundled(bundledVersion, fromProjectOverride, reason, cacheKey, project);
        }

        try {
            LoadedExternalEngine loaded = DruidEngineClassLoader.loadAndVerify(
                norm, DruidEngine.class.getClassLoader()
            );
            String version = loaded.engine().getDruidVersion();
            if (version == null || version.isBlank() || "unknown".equals(version)) {
                String fromJar = DruidVersion.readVersionFromJar(norm);
                version = fromJar != null ? fromJar : "unknown";
            }
            CachedExternalEntry created = new CachedExternalEntry(
                cacheKey, norm, version, loaded.classLoader(), loaded.engine()
            );
            CachedExternalEntry race = externalCache.putIfAbsent(cacheKey, created);
            CachedExternalEntry effective = race != null ? race : created;
            if (race != null) {
                created.closeQuietly();
            }
            DruidEngine safeEngine = new FallbackDruidEngine(effective.engine(), cacheKey, norm, project);
            boolean older = DruidVersion.isOlder(effective.version(), bundledVersion);
            return new ResolvedEngine(
                safeEngine,
                new RuntimeStatus(source, effective.version(), norm, fromProjectOverride, false, null, older, bundledVersion)
            );
        } catch (Throwable ex) {
            String reason = DruidArtifactLocator.describeThrowable(ex);
            LOG.warn("Failed to load external Druid JAR " + norm + ", falling back to bundled " + bundledVersion, ex);
            failedCache.put(cacheKey, new FailedEntry(reason));
            return fallbackToBundled(bundledVersion, fromProjectOverride, reason, cacheKey, project);
        }
    }

    private @NotNull ResolvedEngine fallbackToBundled(@NotNull String bundledVersion,
                                                      boolean fromProjectOverride,
                                                      @NotNull String reason,
                                                      @NotNull String notifyKey,
                                                      @Nullable Project project) {
        notifyFallbackOnce(notifyKey, bundledVersion, reason, project);
        return new ResolvedEngine(
            DruidEngineImpl.INSTANCE,
            new RuntimeStatus(
                EffectiveSource.BUNDLED, bundledVersion, null, fromProjectOverride, true, reason, false, bundledVersion
            )
        );
    }

    private void recordRuntimeFailure(@NotNull String cacheKey,
                                      @NotNull Path jarPath,
                                      @NotNull Throwable ex,
                                      @Nullable Project project) {
        String reason = DruidArtifactLocator.describeThrowable(ex);
        LOG.warn("External Druid runtime incompatibility for " + jarPath + "; falling back to bundled", ex);
        failedCache.putIfAbsent(cacheKey, new FailedEntry(reason));
        CachedExternalEntry removed = externalCache.remove(cacheKey);
        if (removed != null) {
            removed.closeQuietly();
        }
        notifyFallbackOnce(cacheKey, DruidVersion.getBundledVersion(), reason, project);
    }

    private void notifyFallbackOnce(@NotNull String notifyKey,
                                    @NotNull String bundledVersion,
                                    @NotNull String reason,
                                    @Nullable Project project) {
        if (!notifiedFallbackKeys.add(notifyKey)) {
            return;
        }
        if (ApplicationManager.getApplication() == null) {
            return;
        }
        ApplicationManager.getApplication().invokeLater(() -> {
            try {
                String title = MybatisXBundle.message("druid.runtime.fallback.title");
                String content = MybatisXBundle.message("druid.runtime.fallback.content", bundledVersion, reason);
                NotificationGroupManager.getInstance()
                    .getNotificationGroup(NOTIFICATION_GROUP_ID)
                    .createNotification(title, content, NotificationType.WARNING)
                    .notify(project != null && !project.isDisposed() ? project : null);
            } catch (Throwable ignored) {
            }
        }, ModalityState.nonModal());
    }

    private @Nullable ProjectDruidCandidate probeProjectCached(@NotNull Project project, @NotNull String bundledVersion) {
        String key = projectCacheKey(project);
        long now = System.currentTimeMillis();
        ProjectProbeEntry cached = projectProbeCache.get(key);
        if (cached != null && now - cached.probedAtMs() < PROJECT_PROBE_TTL_MS) {
            return cached.candidate();
        }
        ProjectDruidCandidate found = DruidArtifactLocator.findNewerProjectDruid(project, bundledVersion);
        projectProbeCache.put(key, new ProjectProbeEntry(found, now));
        return found;
    }

    private static @NotNull String projectCacheKey(@NotNull Project project) {
        String hash = project.getLocationHash();
        return hash != null && !hash.isBlank() ? hash : project.getName();
    }

    private static @NotNull DruidRuntimeConfig readGlobalConfigSafe() {
        try {
            return MybatisXSettings.getInstance().getDruidRuntime().copy();
        } catch (Throwable ignored) {
            return new DruidRuntimeConfig();
        }
    }

    private static @NotNull String buildCacheKey(@NotNull Path normJar) {
        long mtime = 0L;
        try {
            mtime = Files.getLastModifiedTime(normJar).toMillis();
        } catch (IOException ignored) {
        }
        return normJar + "@" + mtime;
    }

    private static void restartDaemons(@Nullable Project targetProject) {
        if (ApplicationManager.getApplication() == null) {
            return;
        }
        Runnable task = () -> {
            if (targetProject != null) {
                if (!targetProject.isDisposed()) {
                    DaemonCodeAnalyzer.getInstance(targetProject).restart();
                }
                return;
            }
            for (Project open : ProjectManager.getInstance().getOpenProjects()) {
                if (open != null && !open.isDisposed()) {
                    DaemonCodeAnalyzer.getInstance(open).restart();
                }
            }
        };
        if (ApplicationManager.getApplication().isDispatchThread()) {
            task.run();
        } else {
            ApplicationManager.getApplication().invokeLater(task, ModalityState.any());
        }
    }

    @Override
    public void dispose() {
        for (CachedExternalEntry entry : externalCache.values()) {
            entry.closeQuietly();
        }
        externalCache.clear();
        failedCache.clear();
        projectProbeCache.clear();
        notifiedFallbackKeys.clear();
    }

    /**
     * Wraps an external {@link DruidEngine} so binary incompatibilities ({@link LinkageError},
     * {@link ClassCastException}) automatically fall back to the bundled engine without breaking
     * editor highlighting or export actions.
     */
    private final class FallbackDruidEngine implements DruidEngine {

        private final DruidEngine delegate;
        private final String cacheKey;
        private final Path jarPath;
        private final @Nullable Project project;

        FallbackDruidEngine(@NotNull DruidEngine delegate,
                            @NotNull String cacheKey,
                            @NotNull Path jarPath,
                            @Nullable Project project) {
            this.delegate = delegate;
            this.cacheKey = cacheKey;
            this.jarPath = jarPath;
            this.project = project;
        }

        @Override
        public @NotNull ValidationResult validateStatementWithSchema(@Nullable String sql,
                                                                     @Nullable SqlDialect dialect,
                                                                     @Nullable SqlSchemaMetadata schemaMetadata,
                                                                     @Nullable SqlValidationRuleSet explicitRules) {
            try {
                return delegate.validateStatementWithSchema(sql, dialect, schemaMetadata, explicitRules);
            } catch (LinkageError | ClassCastException ex) {
                recordRuntimeFailure(cacheKey, jarPath, ex, project);
                return DruidEngineImpl.INSTANCE.validateStatementWithSchema(sql, dialect, schemaMetadata, explicitRules);
            }
        }

        @Override
        public @NotNull ValidationResult validateMybatisXmlStatementWithSchema(@Nullable String xmlBody,
                                                                               @Nullable SqlDialect dialect,
                                                                               @Nullable Function<String, String> includeResolver,
                                                                               @Nullable SqlSchemaMetadata schemaMetadata,
                                                                               @Nullable SqlValidationRuleSet explicitRules) {
            try {
                return delegate.validateMybatisXmlStatementWithSchema(
                    xmlBody, dialect, includeResolver, schemaMetadata, explicitRules
                );
            } catch (LinkageError | ClassCastException ex) {
                recordRuntimeFailure(cacheKey, jarPath, ex, project);
                return DruidEngineImpl.INSTANCE.validateMybatisXmlStatementWithSchema(
                    xmlBody, dialect, includeResolver, schemaMetadata, explicitRules
                );
            }
        }

        @Override
        public @NotNull List<SqlSyntaxError> validateDocumentText(@Nullable String text,
                                                                  @Nullable SqlDialect dialect) {
            try {
                return delegate.validateDocumentText(text, dialect);
            } catch (LinkageError | ClassCastException ex) {
                recordRuntimeFailure(cacheKey, jarPath, ex, project);
                return DruidEngineImpl.INSTANCE.validateDocumentText(text, dialect);
            }
        }

        @Override
        public @NotNull List<ColumnOrigin> resolveColumnOrigins(@Nullable String executedSql,
                                                                @Nullable String dialectId,
                                                                @NotNull List<JdbcColumnSignal> jdbcColumns) {
            try {
                return delegate.resolveColumnOrigins(executedSql, dialectId, jdbcColumns);
            } catch (LinkageError | ClassCastException ex) {
                recordRuntimeFailure(cacheKey, jarPath, ex, project);
                return DruidEngineImpl.INSTANCE.resolveColumnOrigins(executedSql, dialectId, jdbcColumns);
            }
        }

        @Override
        public @NotNull String resolveDbTypeName(@Nullable SqlDialect dialect) {
            try {
                return delegate.resolveDbTypeName(dialect);
            } catch (LinkageError | ClassCastException ex) {
                recordRuntimeFailure(cacheKey, jarPath, ex, project);
                return DruidEngineImpl.INSTANCE.resolveDbTypeName(dialect);
            }
        }

        @Override
        public @NotNull String getDruidVersion() {
            try {
                return delegate.getDruidVersion();
            } catch (LinkageError | ClassCastException ex) {
                recordRuntimeFailure(cacheKey, jarPath, ex, project);
                return DruidEngineImpl.INSTANCE.getDruidVersion();
            }
        }

        @Override
        public void smokeTest() {
            delegate.smokeTest();
        }
    }
}
