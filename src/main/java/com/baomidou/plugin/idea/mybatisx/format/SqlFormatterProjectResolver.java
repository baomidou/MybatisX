package com.baomidou.plugin.idea.mybatisx.format;

import com.baomidou.plugin.idea.mybatisx.format.config.ConfigLoader;
import com.baomidou.plugin.idea.mybatisx.format.config.ConfigValidationException;
import com.baomidou.plugin.idea.mybatisx.format.config.SqlFormatterConfig;
import com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Computable;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Resolves effective {@link SqlFormatterConfig} by merging global {@link MybatisXSettings}
 * with project-level {@code .sqlformat} file(s), where project configuration takes higher priority.
 */
public final class SqlFormatterProjectResolver {

    private SqlFormatterProjectResolver() {
    }

    public static final class ResolveResult {
        private final SqlFormatterConfig config;
        private final SqlFormatterFacade facade;
        private final List<Path> appliedProjectFiles;
        private final List<String> warnings;

        public ResolveResult(SqlFormatterConfig config,
                             SqlFormatterFacade facade,
                             List<Path> appliedProjectFiles,
                             List<String> warnings) {
            this.config = config;
            this.facade = facade;
            this.appliedProjectFiles = Collections.unmodifiableList(new ArrayList<>(appliedProjectFiles));
            this.warnings = Collections.unmodifiableList(new ArrayList<>(warnings));
        }

        public SqlFormatterConfig getConfig() {
            return config;
        }

        public SqlFormatterFacade getFacade() {
            return facade;
        }

        public List<Path> getAppliedProjectFiles() {
            return appliedProjectFiles;
        }

        public List<String> getWarnings() {
            return warnings;
        }
    }

    public static @NotNull ResolveResult resolve(@Nullable Project project) {
        return resolve(project, null);
    }

    public static @NotNull ResolveResult resolve(@Nullable Project project, @Nullable VirtualFile targetFile) {
        var state = MybatisXSettings.getInstance().getSqlFormatter();
        SqlFormatterConfig globalBase = state.toSqlFormatterConfig();
        List<String> fileOrder = ConfigLoader.parseConfigFileDiscoveryOrder(state.getConfigFileOrder());
        Path projectRoot = (project != null && project.getBasePath() != null)
            ? Paths.get(project.getBasePath())
            : null;
        Path targetPath = (targetFile != null && targetFile.isInLocalFileSystem())
            ? Paths.get(targetFile.getPath())
            : null;
        return resolve(globalBase, projectRoot, targetPath, fileOrder, true);
    }

    public static @NotNull ResolveResult resolve(@Nullable SqlFormatterConfig globalBase,
                                                 @Nullable Path projectRoot,
                                                 @Nullable Path targetFile) {
        return resolve(globalBase, projectRoot, targetFile, ConfigLoader.DEFAULT_CONFIG_FILE_NAMES, false);
    }

    public static @NotNull ResolveResult resolve(@Nullable SqlFormatterConfig globalBase,
                                                 @Nullable Path projectRoot,
                                                 @Nullable Path targetFile,
                                                 @Nullable List<String> fileOrder) {
        return resolve(globalBase, projectRoot, targetFile, fileOrder, false);
    }

    private static @NotNull ResolveResult resolve(@Nullable SqlFormatterConfig globalBase,
                                                  @Nullable Path projectRoot,
                                                  @Nullable Path targetFile,
                                                  @Nullable List<String> fileOrder,
                                                  boolean useIdeaVfs) {
        SqlFormatterConfig current = globalBase == null
            ? SqlFormatterConfig.defaults()
            : globalBase.copy();
        List<Path> appliedFiles = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        List<Path> configFiles = ConfigLoader.discoverProjectConfigFiles(projectRoot, targetFile, fileOrder);
        for (Path configFile : configFiles) {
            try {
                String content = readConfigContent(configFile, useIdeaVfs);
                if (content != null && !content.isBlank()) {
                    ConfigLoader.LoadResult mergeRes = ConfigLoader.mergeFromContentWithWarnings(
                        current, content, configFile.getFileName().toString()
                    );
                    current = mergeRes.getConfig();
                    for (String w : mergeRes.getWarnings()) {
                        warnings.add(configFile.getFileName() + ": " + w);
                    }
                    appliedFiles.add(configFile);
                }
            } catch (ConfigValidationException | IOException ex) {
                warnings.add("Failed to load project config '" + configFile + "': " + ex.getMessage());
            }
        }

        current.resolve();
        return new ResolveResult(current, new SqlFormatterFacade(current), appliedFiles, warnings);
    }

    private static String readConfigContent(Path configFile, boolean useIdeaVfs) throws IOException {
        if (useIdeaVfs && ApplicationManager.getApplication() != null) {
            VirtualFile vf = LocalFileSystem.getInstance().findFileByNioFile(configFile);
            if (vf != null && vf.isValid() && !vf.isDirectory()) {
                return ApplicationManager.getApplication().runReadAction((Computable<String>) () -> {
                    Document cachedDoc = FileDocumentManager.getInstance().getCachedDocument(vf);
                    if (cachedDoc != null) {
                        return cachedDoc.getText();
                    }
                    try {
                        return VfsUtilCore.loadText(vf);
                    } catch (IOException ignored) {
                        return null;
                    }
                });
            }
        }
        return Files.readString(configFile, StandardCharsets.UTF_8);
    }
}
