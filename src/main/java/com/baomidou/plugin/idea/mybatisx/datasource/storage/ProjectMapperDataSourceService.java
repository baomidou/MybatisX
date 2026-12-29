package com.baomidou.plugin.idea.mybatisx.datasource.storage;

import com.baomidou.plugin.idea.mybatisx.datasource.model.DataSourceBindingScope;
import com.baomidou.plugin.idea.mybatisx.datasource.model.DataSourceProviderMode;
import com.baomidou.plugin.idea.mybatisx.format.dialect.BuiltInDialects;
import com.baomidou.plugin.idea.mybatisx.format.dialect.DbVersion;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlDialect;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlKeywordVersionRegistry;
import com.baomidou.plugin.idea.mybatisx.highlight.SqlLanguageResolver;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.SqlSchemaMetadata;
import com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.MapperAnnotationSqlSupport;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.CompositeSqlExecutionBridge;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.SqlResolutionSyncState;
import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.components.PersistentStateComponent;
import com.intellij.openapi.components.State;
import com.intellij.openapi.components.Storage;
import com.intellij.openapi.components.StoragePathMacros;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.fileEditor.FileEditor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import com.intellij.ui.EditorNotifications;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Project-level persistent state holding the single shared DataSource and Database/Schema selection
 * used across all Mapper XML files in the current project.
 * <p>
 * Stored in {@code .idea/workspace.xml} ({@link StoragePathMacros#WORKSPACE_FILE}).
 * IMPORTANT: Contains zero {@code com.intellij.database.*} imports so Community Edition runs cleanly.
 */
@State(
    name = "MybatisXProjectMapperDataSource",
    storages = @Storage(StoragePathMacros.WORKSPACE_FILE)
)
public final class ProjectMapperDataSourceService
    implements PersistentStateComponent<ProjectMapperDataSourceService.State>, Disposable {

    public static final class BindingEntry {
        public String dataSourceId = "";
        public String schemaKey = "";

        public BindingEntry() {
        }

        public BindingEntry(@NotNull String dataSourceId, @NotNull String schemaKey) {
            this.dataSourceId = dataSourceId;
            this.schemaKey = schemaKey;
        }
    }

    public record ResolvedBinding(
        @NotNull DataSourceBindingScope sourceScope,
        @NotNull String dataSourceId,
        @NotNull String schemaKey
    ) {
        public @Nullable String normalizedSchemaKey() {
            return schemaKey.isBlank() ? null : schemaKey;
        }

        public boolean isInheritedFor(@NotNull DataSourceBindingScope activeScope) {
            return sourceScope != activeScope;
        }
    }

    public enum IdeaScopeSyncStatus {
        NOT_APPLICABLE,
        SYNCED,
        OUT_OF_SYNC,
        TAG_CONFLICT,
        UNAVAILABLE
    }

    public enum VersionSource {
        DATASOURCE_DETECTED,
        DEFAULT_FALLBACK,
        UNVERSIONED
    }

    public record ResolvedDialectInfo(
        @NotNull SqlDialect dialect,
        @NotNull String canonicalDialect,
        @Nullable DbVersion effectiveVersion,
        @Nullable String rawDetectedVersion,
        @NotNull VersionSource versionSource
    ) {
    }

    public static final class State {
        public String dataGripDataSourceId = "";
        public String dataGripSchemaKey = "";
        public String mybatisXDataSourceId = "";
        public String mybatisXSchemaKey = "";
        public Map<String, BindingEntry> dataGripFileBindings = new LinkedHashMap<>();
        public Map<String, BindingEntry> dataGripTagBindings = new LinkedHashMap<>();
        public Map<String, BindingEntry> mybatisXFileBindings = new LinkedHashMap<>();
        public Map<String, BindingEntry> mybatisXTagBindings = new LinkedHashMap<>();
    }

    private final Project project;
    private State state = new State();
    private final Set<String> autoSyncedKeys = Collections.newSetFromMap(new ConcurrentHashMap<>());
    private final Set<String> autoSyncedIdeaScopeKeys = Collections.newSetFromMap(new ConcurrentHashMap<>());
    private final Map<String, Boolean> annotationBannerPresence = new ConcurrentHashMap<>();
    private final Runnable globalDataSourceListener;
    private final Runnable languageChangeListener;

    public ProjectMapperDataSourceService(@NotNull Project project) {
        this.project = project;
        this.globalDataSourceListener = () -> {
            autoSyncedKeys.clear();
            autoSyncedIdeaScopeKeys.clear();
            notifyProjectEditorsAndDaemon();
        };
        this.languageChangeListener = this::notifyProjectEditorsOnly;
        try {
            MybatisXDataSourceState.getInstance().addChangeListener(globalDataSourceListener);
        } catch (Throwable ignored) {
        }
        try {
            MybatisXSettings.getInstance().addLanguageChangeListener(languageChangeListener);
        } catch (Throwable ignored) {
        }
        subscribeAnnotationBannerRefresh(project);
    }

    private void subscribeAnnotationBannerRefresh(@NotNull Project project) {
        try {
            project.getMessageBus().connect(this).subscribe(
                DaemonCodeAnalyzer.DAEMON_EVENT_TOPIC,
                new DaemonCodeAnalyzer.DaemonListener() {
                    @Override
                    public void daemonFinished(@NotNull Collection<? extends FileEditor> fileEditors) {
                        if (project.isDisposed()) {
                            return;
                        }
                        for (FileEditor fileEditor : fileEditors) {
                            VirtualFile vf = fileEditor.getFile();
                            if (!MapperAnnotationSqlSupport.isSupportedCodeFile(vf)) {
                                continue;
                            }
                            boolean hasAnn = ReadAction.compute(() -> {
                                if (project.isDisposed() || !vf.isValid()) {
                                    return false;
                                }
                                PsiFile psiFile = PsiManager.getInstance(project).findFile(vf);
                                return MapperAnnotationSqlSupport.hasStatementAnnotation(psiFile);
                            });
                            String key = normalizeFileKey(vf.getPath());
                            if (key == null) {
                                continue;
                            }
                            Boolean prev = annotationBannerPresence.put(key, hasAnn);
                            if (prev != null && prev != hasAnn) {
                                EditorNotifications.getInstance(project).updateNotifications(vf);
                            }
                        }
                    }
                }
            );
        } catch (Throwable ignored) {
        }
    }

    public static @Nullable ProjectMapperDataSourceService getInstance(@NotNull Project project) {
        if (project.isDisposed()) {
            return null;
        }
        try {
            return project.getService(ProjectMapperDataSourceService.class);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    public boolean isDatabasePluginAvailable() {
        SqlExecutionBridge bridge = SqlExecutionBridge.getInstance(project);
        return bridge != null && bridge.isDatabasePluginAvailable();
    }

    public @NotNull DataSourceProviderMode getActiveProviderMode() {
        boolean dbAvailable = isDatabasePluginAvailable();
        try {
            return MybatisXDataSourceState.getInstance().resolveProviderMode(dbAvailable);
        } catch (Throwable ignored) {
            return dbAvailable ? DataSourceProviderMode.DATAGRIP : DataSourceProviderMode.MYBATISX;
        }
    }

    public @NotNull DataSourceBindingScope getBindingScope() {
        return MybatisXDataSourceState.resolveBindingScopeSafe();
    }

    public @Nullable String getActiveDataSourceId() {
        DataSourceProviderMode mode = getActiveProviderMode();
        String raw = switch (mode) {
            case DATAGRIP -> state.dataGripDataSourceId;
            case MYBATISX -> state.mybatisXDataSourceId;
            case NONE -> null;
        };
        return (raw == null || raw.isBlank()) ? null : raw.trim();
    }

    public @Nullable String getActiveSchemaKey() {
        DataSourceProviderMode mode = getActiveProviderMode();
        String raw = switch (mode) {
            case DATAGRIP -> state.dataGripSchemaKey;
            case MYBATISX -> state.mybatisXSchemaKey;
            case NONE -> null;
        };
        return (raw == null || raw.isBlank()) ? null : raw.trim();
    }

    public @Nullable ResolvedBinding resolveEffectiveBinding(@Nullable String filePath,
                                                             @Nullable String statementId) {
        return resolveEffectiveBindingForMode(getActiveProviderMode(), getBindingScope(), filePath, statementId);
    }

    public @Nullable ResolvedBinding resolveEffectiveBindingForMode(@NotNull DataSourceProviderMode mode,
                                                                    @NotNull DataSourceBindingScope scope,
                                                                    @Nullable String filePath,
                                                                    @Nullable String statementId) {
        if (mode == DataSourceProviderMode.NONE) {
            return null;
        }
        String fileKey = normalizeFileKey(filePath);
        String stmtKey = normalizeStatementId(statementId);

        if (scope == DataSourceBindingScope.TAG && fileKey != null && stmtKey != null) {
            BindingEntry tagEntry = getTagBindingsMap(mode).get(buildTagKey(fileKey, stmtKey));
            if (isValidEntry(tagEntry)) {
                return new ResolvedBinding(DataSourceBindingScope.TAG, tagEntry.dataSourceId.trim(), trim(tagEntry.schemaKey));
            }
        }
        if ((scope == DataSourceBindingScope.TAG || scope == DataSourceBindingScope.XML_FILE) && fileKey != null) {
            BindingEntry fileEntry = getFileBindingsMap(mode).get(fileKey);
            if (isValidEntry(fileEntry)) {
                return new ResolvedBinding(DataSourceBindingScope.XML_FILE, fileEntry.dataSourceId.trim(), trim(fileEntry.schemaKey));
            }
        }
        String projDs = mode == DataSourceProviderMode.DATAGRIP ? state.dataGripDataSourceId : state.mybatisXDataSourceId;
        String projSchema = mode == DataSourceProviderMode.DATAGRIP ? state.dataGripSchemaKey : state.mybatisXSchemaKey;
        if (projDs != null && !projDs.isBlank()) {
            return new ResolvedBinding(DataSourceBindingScope.PROJECT, projDs.trim(), trim(projSchema));
        }
        return null;
    }

    public @Nullable BindingEntry getExplicitFileBinding(@NotNull DataSourceProviderMode mode, @Nullable String filePath) {
        String key = normalizeFileKey(filePath);
        if (key == null || mode == DataSourceProviderMode.NONE) {
            return null;
        }
        BindingEntry entry = getFileBindingsMap(mode).get(key);
        return isValidEntry(entry) ? entry : null;
    }

    public @Nullable BindingEntry getExplicitTagBinding(@NotNull DataSourceProviderMode mode,
                                                        @Nullable String filePath,
                                                        @Nullable String statementId) {
        String fileKey = normalizeFileKey(filePath);
        String stmtKey = normalizeStatementId(statementId);
        if (fileKey == null || stmtKey == null || mode == DataSourceProviderMode.NONE) {
            return null;
        }
        BindingEntry entry = getTagBindingsMap(mode).get(buildTagKey(fileKey, stmtKey));
        return isValidEntry(entry) ? entry : null;
    }

    public void setSelection(@NotNull DataSourceProviderMode mode,
                             @Nullable String dataSourceId,
                             @Nullable String schemaKey) {
        String normDs = trim(dataSourceId);
        String normSchema = trim(schemaKey);
        boolean changed;
        if (mode == DataSourceProviderMode.DATAGRIP) {
            changed = !Objects.equals(state.dataGripDataSourceId, normDs)
                || !Objects.equals(state.dataGripSchemaKey, normSchema);
            state.dataGripDataSourceId = normDs;
            state.dataGripSchemaKey = normSchema;
        } else if (mode == DataSourceProviderMode.MYBATISX) {
            changed = !Objects.equals(state.mybatisXDataSourceId, normDs)
                || !Objects.equals(state.mybatisXSchemaKey, normSchema);
            state.mybatisXDataSourceId = normDs;
            state.mybatisXSchemaKey = normSchema;
        } else {
            return;
        }

        if (!normDs.isEmpty() && CompositeSqlExecutionBridge.isStandaloneId(normDs)) {
            triggerStandaloneMetadataSync(normDs, normSchema.isEmpty() ? null : normSchema, false);
        } else if (!normDs.isEmpty() && mode == DataSourceProviderMode.DATAGRIP
            && MybatisXDataSourceState.isSyncIdeaSqlResolutionScopeSafe()
            && getBindingScope() == DataSourceBindingScope.PROJECT) {
            autoSyncedIdeaScopeKeys.clear();
            SqlExecutionBridge bridge = SqlExecutionBridge.getInstance(project);
            if (bridge != null) {
                bridge.syncSqlResolutionScope(null, null, normDs, normSchema.isEmpty() ? null : normSchema);
            }
        }
        if (changed) {
            notifyProjectEditorsAndDaemon();
        }
    }

    public void setFileSelection(@NotNull DataSourceProviderMode mode,
                                 @Nullable VirtualFile file,
                                 @Nullable String filePath,
                                 @Nullable String dataSourceId,
                                 @Nullable String schemaKey) {
        String fileKey = normalizeFileKey(filePath != null ? filePath : (file != null ? file.getPath() : null));
        if (fileKey == null || mode == DataSourceProviderMode.NONE) {
            return;
        }
        String normDs = trim(dataSourceId);
        String normSchema = trim(schemaKey);
        Map<String, BindingEntry> map = getFileBindingsMap(mode);
        BindingEntry prev = map.get(fileKey);
        boolean changed;
        if (normDs.isEmpty()) {
            changed = map.remove(fileKey) != null;
            if (mode == DataSourceProviderMode.DATAGRIP && file != null
                && MybatisXDataSourceState.isSyncIdeaSqlResolutionScopeSafe()) {
                autoSyncedIdeaScopeKeys.clear();
                SqlExecutionBridge bridge = SqlExecutionBridge.getInstance(project);
                if (bridge != null) {
                    bridge.clearSqlResolutionScope(file);
                }
            }
        } else {
            changed = prev == null
                || !Objects.equals(prev.dataSourceId, normDs)
                || !Objects.equals(prev.schemaKey, normSchema);
            map.put(fileKey, new BindingEntry(normDs, normSchema));
            if (CompositeSqlExecutionBridge.isStandaloneId(normDs)) {
                triggerStandaloneMetadataSync(normDs, normSchema.isEmpty() ? null : normSchema, false);
            } else if (mode == DataSourceProviderMode.DATAGRIP && file != null
                && MybatisXDataSourceState.isSyncIdeaSqlResolutionScopeSafe()) {
                autoSyncedIdeaScopeKeys.clear();
                SqlExecutionBridge bridge = SqlExecutionBridge.getInstance(project);
                if (bridge != null) {
                    bridge.syncSqlResolutionScope(file, normDs, normSchema.isEmpty() ? null : normSchema);
                }
            }
        }
        if (changed) {
            notifyProjectEditorsAndDaemon();
        }
    }

    public void clearFileSelection(@NotNull DataSourceProviderMode mode,
                                   @Nullable VirtualFile file,
                                   @Nullable String filePath) {
        setFileSelection(mode, file, filePath, "", "");
    }

    public void setTagSelection(@NotNull DataSourceProviderMode mode,
                                @Nullable VirtualFile file,
                                @Nullable String filePath,
                                @Nullable String statementId,
                                @Nullable String dataSourceId,
                                @Nullable String schemaKey) {
        String effectivePath = filePath != null ? filePath : (file != null ? file.getPath() : null);
        String fileKey = normalizeFileKey(effectivePath);
        String stmtKey = normalizeStatementId(statementId);
        if (fileKey == null || stmtKey == null || mode == DataSourceProviderMode.NONE) {
            return;
        }
        String normDs = trim(dataSourceId);
        String normSchema = trim(schemaKey);
        String tagKey = buildTagKey(fileKey, stmtKey);
        Map<String, BindingEntry> map = getTagBindingsMap(mode);
        BindingEntry prev = map.get(tagKey);
        boolean changed;
        if (normDs.isEmpty()) {
            changed = map.remove(tagKey) != null;
        } else {
            changed = prev == null
                || !Objects.equals(prev.dataSourceId, normDs)
                || !Objects.equals(prev.schemaKey, normSchema);
            map.put(tagKey, new BindingEntry(normDs, normSchema));
            if (CompositeSqlExecutionBridge.isStandaloneId(normDs)) {
                triggerStandaloneMetadataSync(normDs, normSchema.isEmpty() ? null : normSchema, false);
            }
        }
        if (mode == DataSourceProviderMode.DATAGRIP && file != null
            && MybatisXDataSourceState.isSyncIdeaSqlResolutionScopeSafe()) {
            autoSyncedIdeaScopeKeys.clear();
            syncFileIfConsistentForTags(mode, file, fileKey);
        }
        if (changed) {
            notifyProjectEditorsAndDaemon();
        }
    }

    public void clearTagSelection(@NotNull DataSourceProviderMode mode,
                                  @Nullable VirtualFile file,
                                  @Nullable String filePath,
                                  @Nullable String statementId) {
        setTagSelection(mode, file, filePath, statementId, "", "");
    }

    private void syncFileIfConsistentForTags(@NotNull DataSourceProviderMode mode,
                                             @NotNull VirtualFile file,
                                             @NotNull String fileKey) {
        SqlExecutionBridge bridge = SqlExecutionBridge.getInstance(project);
        if (bridge == null) {
            return;
        }
        BindingEntry unique = findUniqueTagBindingInFile(mode, fileKey);
        if (hasConflictingTagBindingsInFile(mode, fileKey)) {
            return;
        }
        if (unique != null) {
            bridge.syncSqlResolutionScope(file, unique.dataSourceId, unique.schemaKey.isBlank() ? null : unique.schemaKey);
        } else {
            ResolvedBinding fallback = resolveEffectiveBindingForMode(mode, DataSourceBindingScope.XML_FILE, fileKey, null);
            if (fallback != null && fallback.sourceScope() == DataSourceBindingScope.XML_FILE) {
                bridge.syncSqlResolutionScope(file, fallback.dataSourceId(), fallback.normalizedSchemaKey());
            } else {
                bridge.clearSqlResolutionScope(file);
            }
        }
    }

    public boolean hasConflictingTagBindingsInFile(@NotNull DataSourceProviderMode mode, @Nullable String filePath) {
        String fileKey = normalizeFileKey(filePath);
        if (fileKey == null || mode == DataSourceProviderMode.NONE) {
            return false;
        }
        String prefix = fileKey + "#";
        BindingEntry first = null;
        for (Map.Entry<String, BindingEntry> e : getTagBindingsMap(mode).entrySet()) {
            if (!e.getKey().startsWith(prefix) || !isValidEntry(e.getValue())) {
                continue;
            }
            if (first == null) {
                first = e.getValue();
            } else if (!Objects.equals(first.dataSourceId, e.getValue().dataSourceId)
                || !Objects.equals(first.schemaKey, e.getValue().schemaKey)) {
                return true;
            }
        }
        return false;
    }

    private @Nullable BindingEntry findUniqueTagBindingInFile(@NotNull DataSourceProviderMode mode, @NotNull String fileKey) {
        String prefix = fileKey + "#";
        BindingEntry first = null;
        for (Map.Entry<String, BindingEntry> e : getTagBindingsMap(mode).entrySet()) {
            if (!e.getKey().startsWith(prefix) || !isValidEntry(e.getValue())) {
                continue;
            }
            if (first == null) {
                first = e.getValue();
            } else if (!Objects.equals(first.dataSourceId, e.getValue().dataSourceId)
                || !Objects.equals(first.schemaKey, e.getValue().schemaKey)) {
                return null;
            }
        }
        return first;
    }

    public @NotNull IdeaScopeSyncStatus getIdeaSqlResolutionSyncStatus(@Nullable VirtualFile file,
                                                                       @Nullable String statementId) {
        DataSourceProviderMode mode = getActiveProviderMode();
        if (mode != DataSourceProviderMode.DATAGRIP) {
            return IdeaScopeSyncStatus.NOT_APPLICABLE;
        }
        String filePath = file != null ? file.getPath() : null;
        DataSourceBindingScope scope = getBindingScope();
        if (scope == DataSourceBindingScope.TAG && hasConflictingTagBindingsInFile(mode, filePath)) {
            return IdeaScopeSyncStatus.TAG_CONFLICT;
        }
        ResolvedBinding binding = resolveEffectiveBindingForMode(mode, scope, filePath, statementId);
        if (binding == null) {
            return IdeaScopeSyncStatus.NOT_APPLICABLE;
        }
        SqlExecutionBridge bridge = SqlExecutionBridge.getInstance(project);
        if (bridge == null) {
            return IdeaScopeSyncStatus.UNAVAILABLE;
        }
        VirtualFile scopeTargetFile = (scope == DataSourceBindingScope.PROJECT || binding.sourceScope() == DataSourceBindingScope.PROJECT)
            ? null
            : file;
        SqlResolutionSyncState state = bridge.getSqlResolutionScopeState(
            scopeTargetFile,
            file,
            binding.dataSourceId(),
            binding.normalizedSchemaKey()
        );
        if (state == SqlResolutionSyncState.SYNCED) {
            autoSyncedIdeaScopeKeys.remove(buildIdeaScopeSyncDedupKey(scopeTargetFile, file, binding));
        }
        return switch (state) {
            case SYNCED -> IdeaScopeSyncStatus.SYNCED;
            case OUT_OF_SYNC -> IdeaScopeSyncStatus.OUT_OF_SYNC;
            case UNAVAILABLE -> IdeaScopeSyncStatus.UNAVAILABLE;
            case NOT_APPLICABLE -> IdeaScopeSyncStatus.NOT_APPLICABLE;
        };
    }

    public boolean ensureIdeaSqlResolutionScopeSynced(@Nullable VirtualFile file, @Nullable String statementId) {
        DataSourceProviderMode mode = getActiveProviderMode();
        if (mode != DataSourceProviderMode.DATAGRIP || !MybatisXDataSourceState.isSyncIdeaSqlResolutionScopeSafe()) {
            return false;
        }
        String filePath = file != null ? file.getPath() : null;
        DataSourceBindingScope scope = getBindingScope();
        if (scope == DataSourceBindingScope.TAG && hasConflictingTagBindingsInFile(mode, filePath)) {
            return false;
        }
        ResolvedBinding binding = resolveEffectiveBindingForMode(mode, scope, filePath, statementId);
        if (binding == null) {
            return false;
        }
        SqlExecutionBridge bridge = SqlExecutionBridge.getInstance(project);
        if (bridge == null) {
            return false;
        }
        VirtualFile scopeTargetFile = (scope == DataSourceBindingScope.PROJECT || binding.sourceScope() == DataSourceBindingScope.PROJECT)
            ? null
            : file;
        String dedupKey = buildIdeaScopeSyncDedupKey(scopeTargetFile, file, binding);
        if (autoSyncedIdeaScopeKeys.contains(dedupKey)) {
            return false;
        }
        SqlResolutionSyncState state = bridge.getSqlResolutionScopeState(
            scopeTargetFile,
            file,
            binding.dataSourceId(),
            binding.normalizedSchemaKey()
        );
        if (state == SqlResolutionSyncState.SYNCED) {
            autoSyncedIdeaScopeKeys.remove(dedupKey);
            return false;
        }
        if (state != SqlResolutionSyncState.OUT_OF_SYNC) {
            return false;
        }
        autoSyncedIdeaScopeKeys.add(dedupKey);
        boolean ok = bridge.syncSqlResolutionScope(
            scopeTargetFile,
            file,
            binding.dataSourceId(),
            binding.normalizedSchemaKey()
        );
        if (!ok) {
            autoSyncedIdeaScopeKeys.remove(dedupKey);
            return false;
        }
        scheduleNotifyProjectEditorsAndDaemon();
        return true;
    }

    public boolean syncIdeaSqlResolutionScope(@Nullable VirtualFile file, @Nullable String statementId) {
        DataSourceProviderMode mode = getActiveProviderMode();
        if (mode != DataSourceProviderMode.DATAGRIP) {
            return false;
        }
        SqlExecutionBridge bridge = SqlExecutionBridge.getInstance(project);
        if (bridge == null) {
            return false;
        }
        DataSourceBindingScope scope = getBindingScope();
        String filePath = file != null ? file.getPath() : null;
        ResolvedBinding binding = resolveEffectiveBindingForMode(mode, scope, filePath, statementId);
        if (binding == null) {
            return false;
        }
        VirtualFile scopeTargetFile = (scope == DataSourceBindingScope.PROJECT || binding.sourceScope() == DataSourceBindingScope.PROJECT)
            ? null
            : file;
        boolean ok = bridge.syncSqlResolutionScope(
            scopeTargetFile,
            file,
            binding.dataSourceId(),
            binding.normalizedSchemaKey()
        );
        if (ok) {
            autoSyncedIdeaScopeKeys.clear();
            notifyProjectEditorsAndDaemon();
        }
        return ok;
    }

    public static @NotNull String buildIdeaScopeSyncDedupKey(@Nullable VirtualFile scopeTargetFile,
                                                             @Nullable VirtualFile contextFile,
                                                             @NotNull ResolvedBinding binding) {
        String scopePrefix = scopeTargetFile == null ? "P:" : "F:";
        String fileKey = contextFile == null
            ? "<PROJECT>"
            : Objects.toString(normalizeFileKey(contextFile.getPath()), "");
        return scopePrefix + fileKey + "|" + binding.dataSourceId() + "|" + binding.schemaKey();
    }

    public void clearSelection(@NotNull DataSourceProviderMode mode) {
        setSelection(mode, "", "");
    }

    /**
     * Resolves the effective SQL dialect (with database version-aware keywords/functions/types)
     * for Mapper XML highlighting and validation: prefers the bound DataSource's DBMS dialect and
     * detected server version, falling back to configured default versions and global dialect.
     */
    public @NotNull SqlDialect resolveActiveDialect() {
        return resolveEffectiveDialect(null, null);
    }

    public @NotNull SqlDialect resolveEffectiveDialect(@Nullable String filePath, @Nullable String statementId) {
        return resolveEffectiveDialectInfo(filePath, statementId).dialect();
    }

    public @NotNull ResolvedDialectInfo resolveEffectiveDialectInfo(@Nullable String filePath,
                                                                    @Nullable String statementId) {
        SqlLanguageResolver.ensureKeywordVersionProviderRegistered();
        ResolvedBinding binding = resolveEffectiveBinding(filePath, statementId);
        SqlDialect baseDialect = null;
        String rawDetected = null;
        if (binding != null) {
            SqlExecutionBridge bridge = SqlExecutionBridge.getInstance(project);
            if (bridge != null) {
                try {
                    String suggested = bridge.suggestFormatterDialect(binding.dataSourceId());
                    if (suggested != null && !suggested.isBlank()) {
                        baseDialect = BuiltInDialects.find(suggested);
                    }
                    rawDetected = bridge.getDatabaseVersion(binding.dataSourceId());
                } catch (RuntimeException ignored) {
                }
            }
        }
        if (baseDialect == null) {
            baseDialect = SqlLanguageResolver.resolveGlobalDialectRaw();
        }
        String canonical = BuiltInDialects.canonicalName(baseDialect.getName());
        DbVersion detected = DbVersion.parse(rawDetected);
        DbVersion effectiveVersion;
        VersionSource source;
        if (detected != null) {
            effectiveVersion = detected;
            source = VersionSource.DATASOURCE_DETECTED;
        } else if (SqlKeywordVersionRegistry.isVersionedDialect(canonical)) {
            DbVersion fallback = SqlKeywordVersionRegistry.resolveDefaultVersion(canonical);
            if (fallback != null) {
                effectiveVersion = fallback;
                source = VersionSource.DEFAULT_FALLBACK;
            } else {
                effectiveVersion = null;
                source = VersionSource.UNVERSIONED;
            }
        } else {
            effectiveVersion = null;
            source = VersionSource.UNVERSIONED;
        }
        SqlDialect versioned = SqlKeywordVersionRegistry.applyVersion(baseDialect, effectiveVersion);
        return new ResolvedDialectInfo(versioned, canonical, effectiveVersion, rawDetected, source);
    }

    /**
     * Resolves non-blocking, in-memory table/column metadata for the project's active DataSource
     * and Schema (zero network I/O). Returns {@link SqlSchemaMetadata#EMPTY} when in {@code NONE}
     * mode, no DataSource is selected, or metadata is not loaded yet.
     */
    public @NotNull SqlSchemaMetadata resolveActiveSchemaMetadata() {
        return resolveEffectiveSchemaMetadata(null, null);
    }

    public @NotNull SqlSchemaMetadata resolveEffectiveSchemaMetadata(@Nullable String filePath,
                                                                     @Nullable String statementId) {
        DataSourceProviderMode mode = getActiveProviderMode();
        if (mode == DataSourceProviderMode.NONE) {
            return SqlSchemaMetadata.EMPTY;
        }
        ResolvedBinding binding = resolveEffectiveBinding(filePath, statementId);
        if (binding == null) {
            return SqlSchemaMetadata.EMPTY;
        }
        SqlExecutionBridge bridge = SqlExecutionBridge.getInstance(project);
        if (bridge == null) {
            return SqlSchemaMetadata.EMPTY;
        }
        String dsId = binding.dataSourceId();
        String schemaKey = binding.normalizedSchemaKey();
        try {
            SqlSchemaMetadata meta = bridge.resolveSchemaMetadata(dsId, schemaKey);
            if (!meta.hasLoadedTables() && CompositeSqlExecutionBridge.isStandaloneId(dsId)) {
                triggerAutoMetadataSyncOnce(dsId, schemaKey);
            }
            return meta;
        } catch (RuntimeException ignored) {
            return SqlSchemaMetadata.EMPTY;
        }
    }

    /**
     * Forces a metadata refresh for the currently active project DataSource &amp; Schema and updates
     * all open Mapper XML editor banners and inspections.
     */
    public void forceRefreshMetadata() {
        forceRefreshMetadata(null, null);
    }

    public void forceRefreshMetadata(@Nullable String filePath, @Nullable String statementId) {
        ResolvedBinding binding = resolveEffectiveBinding(filePath, statementId);
        String dsId = binding != null ? binding.dataSourceId() : null;
        String schemaKey = binding != null ? binding.normalizedSchemaKey() : null;
        autoSyncedKeys.clear();
        autoSyncedIdeaScopeKeys.clear();
        if (dsId != null && CompositeSqlExecutionBridge.isStandaloneId(dsId)) {
            triggerStandaloneMetadataSync(dsId, schemaKey, true);
            notifyProjectEditorsOnly();
        } else {
            notifyProjectEditorsAndDaemon();
        }
    }

    private void triggerAutoMetadataSyncOnce(@NotNull String dsId, @Nullable String schemaKey) {
        String key = dsId + "|" + (schemaKey == null ? "" : schemaKey.toLowerCase(Locale.ROOT));
        if (!autoSyncedKeys.add(key)) {
            return;
        }
        triggerStandaloneMetadataSync(dsId, schemaKey, false);
    }

    private void triggerStandaloneMetadataSync(@NotNull String dsId,
                                               @Nullable String schemaKey,
                                               boolean force) {
        SqlExecutionBridge bridge = SqlExecutionBridge.getInstance(project);
        if (bridge == null) {
            return;
        }
        bridge.triggerMetadataRefresh(dsId, schemaKey, force, this::notifyProjectEditorsAndDaemon);
    }

    public void notifyProjectEditorsAndDaemon() {
        if (project.isDisposed()) {
            return;
        }
        Runnable task = () -> {
            if (project.isDisposed()) {
                return;
            }
            EditorNotifications.getInstance(project).updateAllNotifications();
            if (ApplicationManager.getApplication() != null) {
                EditorFactory.getInstance().refreshAllEditors();
            }
            DaemonCodeAnalyzer.getInstance(project).restart();
        };
        if (ApplicationManager.getApplication() == null || ApplicationManager.getApplication().isDispatchThread()) {
            task.run();
        } else {
            ApplicationManager.getApplication().invokeLater(task, ModalityState.any());
        }
    }

    private void scheduleNotifyProjectEditorsAndDaemon() {
        if (project.isDisposed()) {
            return;
        }
        if (ApplicationManager.getApplication() == null) {
            notifyProjectEditorsAndDaemon();
            return;
        }
        ApplicationManager.getApplication().invokeLater(() -> {
            if (!project.isDisposed()) {
                EditorNotifications.getInstance(project).updateAllNotifications();
                DaemonCodeAnalyzer.getInstance(project).restart();
            }
        }, ModalityState.nonModal());
    }

    private void notifyProjectEditorsOnly() {
        if (project.isDisposed()) {
            return;
        }
        Runnable task = () -> {
            if (!project.isDisposed()) {
                EditorNotifications.getInstance(project).updateAllNotifications();
            }
        };
        if (ApplicationManager.getApplication() == null || ApplicationManager.getApplication().isDispatchThread()) {
            task.run();
        } else {
            ApplicationManager.getApplication().invokeLater(task, ModalityState.any());
        }
    }

    @Override
    public @NotNull State getState() {
        return state;
    }

    @Override
    public void loadState(@NotNull State loaded) {
        State next = new State();
        if (loaded != null) {
            next.dataGripDataSourceId = trim(loaded.dataGripDataSourceId);
            next.dataGripSchemaKey = trim(loaded.dataGripSchemaKey);
            next.mybatisXDataSourceId = trim(loaded.mybatisXDataSourceId);
            next.mybatisXSchemaKey = trim(loaded.mybatisXSchemaKey);
            next.dataGripFileBindings = copyBindingsMap(loaded.dataGripFileBindings);
            next.dataGripTagBindings = copyBindingsMap(loaded.dataGripTagBindings);
            next.mybatisXFileBindings = copyBindingsMap(loaded.mybatisXFileBindings);
            next.mybatisXTagBindings = copyBindingsMap(loaded.mybatisXTagBindings);
        }
        this.state = next;
    }

    private @NotNull Map<String, BindingEntry> getFileBindingsMap(@NotNull DataSourceProviderMode mode) {
        if (mode == DataSourceProviderMode.DATAGRIP) {
            if (state.dataGripFileBindings == null) {
                state.dataGripFileBindings = new LinkedHashMap<>();
            }
            return state.dataGripFileBindings;
        }
        if (state.mybatisXFileBindings == null) {
            state.mybatisXFileBindings = new LinkedHashMap<>();
        }
        return state.mybatisXFileBindings;
    }

    private @NotNull Map<String, BindingEntry> getTagBindingsMap(@NotNull DataSourceProviderMode mode) {
        if (mode == DataSourceProviderMode.DATAGRIP) {
            if (state.dataGripTagBindings == null) {
                state.dataGripTagBindings = new LinkedHashMap<>();
            }
            return state.dataGripTagBindings;
        }
        if (state.mybatisXTagBindings == null) {
            state.mybatisXTagBindings = new LinkedHashMap<>();
        }
        return state.mybatisXTagBindings;
    }

    private static @NotNull Map<String, BindingEntry> copyBindingsMap(@Nullable Map<String, BindingEntry> src) {
        Map<String, BindingEntry> copy = new LinkedHashMap<>();
        if (src == null) {
            return copy;
        }
        for (Map.Entry<String, BindingEntry> e : src.entrySet()) {
            if (e.getKey() == null || e.getKey().isBlank() || !isValidEntry(e.getValue())) {
                continue;
            }
            copy.put(e.getKey().trim(), new BindingEntry(trim(e.getValue().dataSourceId), trim(e.getValue().schemaKey)));
        }
        return copy;
    }

    private static boolean isValidEntry(@Nullable BindingEntry entry) {
        return entry != null && entry.dataSourceId != null && !entry.dataSourceId.isBlank();
    }

    public static @Nullable String normalizeFileKey(@Nullable String rawPath) {
        if (rawPath == null || rawPath.isBlank()) {
            return null;
        }
        return rawPath.trim().replace('\\', '/');
    }

    public static @Nullable String normalizeStatementId(@Nullable String rawId) {
        if (rawId == null || rawId.isBlank()) {
            return null;
        }
        return rawId.trim();
    }

    private static @NotNull String buildTagKey(@NotNull String fileKey, @NotNull String statementId) {
        return fileKey + "#" + statementId;
    }

    private static @NotNull String trim(@Nullable String value) {
        return value == null ? "" : value.trim();
    }

    @Override
    public void dispose() {
        try {
            MybatisXDataSourceState.getInstance().removeChangeListener(globalDataSourceListener);
        } catch (Throwable ignored) {
        }
        try {
            MybatisXSettings.getInstance().removeLanguageChangeListener(languageChangeListener);
        } catch (Throwable ignored) {
        }
        autoSyncedKeys.clear();
        autoSyncedIdeaScopeKeys.clear();
        annotationBannerPresence.clear();
    }
}
