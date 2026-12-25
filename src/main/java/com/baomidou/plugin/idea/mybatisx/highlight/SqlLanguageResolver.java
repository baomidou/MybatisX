package com.baomidou.plugin.idea.mybatisx.highlight;

import com.baomidou.plugin.idea.mybatisx.format.config.CustomDialectConfig;
import com.baomidou.plugin.idea.mybatisx.format.config.SqlHighlightingMode;
import com.baomidou.plugin.idea.mybatisx.format.dialect.BuiltInDialects;
import com.baomidou.plugin.idea.mybatisx.format.dialect.DialectRegistry;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlDialect;
import com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings;
import com.baomidou.plugin.idea.mybatisx.setting.SqlFormatterSettingsState;
import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer;
import com.intellij.lang.Language;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManager;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.util.FileContentUtilCore;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Resolves the target SQL language for injection/highlighting based on {@link SqlHighlightingMode}
 * and caches the global {@link SqlDialect} derived solely from {@link MybatisXSettings} (no disk I/O).
 */
public final class SqlLanguageResolver {

    private static volatile DialectSnapshot cachedDialect;

    private SqlLanguageResolver() {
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
     * Returns {@code true} when {@link MyBatisXSqlLanguage#INSTANCE} is the active injection target.
     */
    public static boolean shouldInjectFallbackSql() {
        return resolveTargetSqlLanguage() == MyBatisXSqlLanguage.INSTANCE;
    }

    /**
     * Returns {@code true} when Druid-based SQL syntax validation is enabled (default {@code false}).
     */
    public static boolean isSqlSyntaxValidationEnabled() {
        if (ApplicationManager.getApplication() == null) {
            return false;
        }
        try {
            return MybatisXSettings.getInstance().isSqlSyntaxValidationEnabled();
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    /**
     * Resolves the global {@link SqlDialect} configured in {@link MybatisXSettings} (including custom dialects),
     * cached by value so lexer invocations stay allocation-light and perform zero file I/O.
     */
    public static @NotNull SqlDialect resolveGlobalDialect() {
        if (ApplicationManager.getApplication() == null) {
            return BuiltInDialects.ansi();
        }
        SqlFormatterSettingsState state;
        try {
            state = MybatisXSettings.getInstance().getSqlFormatter();
        } catch (RuntimeException ignored) {
            return BuiltInDialects.ansi();
        }
        if (state == null) {
            return BuiltInDialects.ansi();
        }
        String dialectName = (state.getDialect() == null || state.getDialect().isBlank())
            ? "ansi"
            : state.getDialect().trim();
        Map<String, SqlFormatterSettingsState.CustomDialectState> rawCustom = state.getCustomDialects();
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
     * Resolves a {@link SqlDialect} from an explicit dialect name and custom dialect map (used by live preview).
     */
    public static @NotNull SqlDialect resolveDialect(@Nullable String dialectName,
                                                     @Nullable Map<String, CustomDialectConfig> customDialects) {
        return new DialectRegistry(customDialects).resolve(dialectName);
    }

    /**
     * Invalidates cached dialect metadata and refreshes open editors / re-injects languages after settings change.
     */
    public static void invalidateAndRefreshEditors(boolean reparseOpenFiles) {
        cachedDialect = null;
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
