package com.baomidou.plugin.idea.mybatisx.sqlconvert.match;

import com.baomidou.plugin.idea.mybatisx.model.MapperNamespace;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.SpringConfigDataSourceScanner.ParsedConfigFile;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.SpringConfigDataSourceScanner.RawJdbcEntry;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.SqlTableReferenceExtractor.SqlTableRef;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.XmlDataSourceContext.JdbcEndpointHint;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlStatementSource;
import com.baomidou.plugin.idea.mybatisx.util.JavaUtils;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.module.ModuleManager;
import com.intellij.openapi.module.ModuleUtilCore;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ModuleRootManager;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiAnnotationMemberValue;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiLiteralExpression;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiModifierListOwner;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Resolves the owning engineering project/module ("工程") of a Mapper XML file and gathers
 * JDBC configuration hints, {@code @DS} annotations, SQL table references, and domain name tokens.
 * <p>
 * IMPORTANT: Contains ZERO {@code com.intellij.database.*} imports so Community Edition runs safely.
 */
public final class XmlDataSourceContextResolver {

    private static final int MAX_CONFIG_FILES = 32;
    private static final long MAX_CONFIG_FILE_BYTES = 256 * 1024;
    private static final int MAX_RESOURCE_DIR_DEPTH = 3;

    private static final Set<String> PROJECT_MARKER_FILES = Set.of(
        "pom.xml", "build.gradle", "build.gradle.kts", "settings.gradle", "settings.gradle.kts", ".git"
    );

    private static final Set<String> DS_ANNOTATION_SIMPLE_NAMES = Set.of(
        "DS", "DataSource", "TargetDataSource"
    );

    private static final Set<String> STRUCTURAL_NOISE_TOKENS = Set.of(
        "com", "org", "net", "cn", "io", "gov", "edu",
        "src", "main", "test", "java", "kotlin", "resources", "resource",
        "mapper", "mappers", "dao", "dal", "xml", "sql",
        "module", "modules", "service", "services", "server", "admin", "api", "app", "web",
        "boot", "starter", "common", "core", "impl", "biz", "entity", "model", "dto", "vo",
        "controller", "manager", "config", "mysql", "postgres", "postgresql", "oracle",
        "project", "projects", "workspace", "ideaprojects"
    );

    private XmlDataSourceContextResolver() {
    }

    /**
     * Resolves {@link XmlDataSourceContext} for the given XML statement and file.
     * Must be invoked inside a read action.
     */
    public static @NotNull XmlDataSourceContext resolve(@NotNull Project project,
                                                        @Nullable VirtualFile sourceFile,
                                                        @NotNull SqlStatementSource statementSource) {
        Module owningModule = sourceFile != null ? ModuleUtilCore.findModuleForFile(sourceFile, project) : null;
        VirtualFile engineeringRoot = resolveEngineeringRoot(project, owningModule, sourceFile);

        String engineeringRootName = engineeringRoot != null ? engineeringRoot.getName() : project.getName();
        String moduleName = owningModule != null ? owningModule.getName() : null;
        String scopeKey = buildScopeKey(project, engineeringRoot, owningModule);
        String relativeXmlPath = buildRelativePath(engineeringRoot, sourceFile);

        List<SqlTableRef> referencedTables = SqlTableReferenceExtractor.extract(statementSource);
        Set<String> dsAnnotations = new LinkedHashSet<>(statementSource.getExtraDsHints());
        dsAnnotations.addAll(resolveDsAnnotations(project, statementSource));

        // Discover tiered modules belonging to the XML's owning engineering project
        Map<Module, Integer> tieredModules = discoverRelatedModules(project, owningModule, engineeringRoot);

        // Scan config files across those modules + engineering root
        List<ScannedConfig> scannedConfigs = scanConfigs(tieredModules, engineeringRoot);

        // Gather active profiles & application names (preferring Tier 1/2/3 base configs)
        Set<String> activeProfiles = new LinkedHashSet<>();
        Set<String> applicationNames = new LinkedHashSet<>();
        for (ScannedConfig sc : scannedConfigs) {
            activeProfiles.addAll(sc.parsed.activeProfiles());
            applicationNames.addAll(sc.parsed.applicationNames());
        }

        List<JdbcEndpointHint> endpoints = new ArrayList<>();
        Set<String> dedupEndpoints = new HashSet<>();
        for (ScannedConfig sc : scannedConfigs) {
            for (RawJdbcEntry entry : sc.parsed.jdbcEntries()) {
                String profile = entry.documentProfile() != null ? entry.documentProfile() : sc.parsed.fileProfile();
                boolean activeMatch = profile != null && activeProfiles.contains(profile.toLowerCase(Locale.ROOT));
                String dedupKey = sc.tier + "|" + (profile == null ? "" : profile) + "|"
                    + (entry.configKey() == null ? "" : entry.configKey()) + "|" + entry.parsedUrl().rawUrl();
                if (dedupEndpoints.add(dedupKey)) {
                    endpoints.add(new JdbcEndpointHint(
                        entry.parsedUrl(),
                        entry.configKey(),
                        profile,
                        activeMatch,
                        sc.tier
                    ));
                }
            }
        }

        Set<String> nameTokens = collectMeaningfulTokens(
            engineeringRootName,
            moduleName,
            relativeXmlPath,
            statementSource.getNamespace(),
            applicationNames,
            dsAnnotations
        );

        return new XmlDataSourceContext(
            scopeKey,
            engineeringRootName,
            moduleName,
            relativeXmlPath,
            statementSource.getNamespace(),
            applicationNames,
            dsAnnotations,
            referencedTables,
            endpoints,
            nameTokens
        );
    }

    private static @Nullable VirtualFile resolveEngineeringRoot(@NotNull Project project,
                                                                @Nullable Module owningModule,
                                                                @Nullable VirtualFile sourceFile) {
        VirtualFile startDir = null;
        if (owningModule != null) {
            VirtualFile[] contentRoots = ModuleRootManager.getInstance(owningModule).getContentRoots();
            if (contentRoots.length > 0) {
                startDir = contentRoots[0];
            }
        }
        if (startDir == null && sourceFile != null) {
            startDir = sourceFile.isDirectory() ? sourceFile : sourceFile.getParent();
        }
        if (startDir == null) {
            return null;
        }

        // Walk upward to find the outermost enclosing build/git project root (e.g. multi-module Maven root)
        // Stop cleanly before escaping far above project base or hitting filesystem root.
        VirtualFile highestMarkerRoot = null;
        VirtualFile cur = startDir;
        int steps = 0;
        while (cur != null && steps < 8) {
            boolean hasMarker = hasProjectMarker(cur);
            if (hasMarker) {
                highestMarkerRoot = cur;
                // Stop if this directory has .git or settings.gradle* (definitive engineering root)
                if (cur.findChild(".git") != null
                    || cur.findChild("settings.gradle") != null
                    || cur.findChild("settings.gradle.kts") != null) {
                    break;
                }
            } else if (highestMarkerRoot != null) {
                // Left the contiguous Maven/Gradle module hierarchy
                break;
            }
            cur = cur.getParent();
            steps++;
        }

        return highestMarkerRoot != null ? highestMarkerRoot : startDir;
    }

    private static boolean hasProjectMarker(@NotNull VirtualFile dir) {
        if (!dir.isDirectory()) {
            return false;
        }
        for (String marker : PROJECT_MARKER_FILES) {
            if (dir.findChild(marker) != null) {
                return true;
            }
        }
        return false;
    }

    private static @NotNull String buildScopeKey(@NotNull Project project,
                                                 @Nullable VirtualFile engineeringRoot,
                                                 @Nullable Module owningModule) {
        if (engineeringRoot != null) {
            return "root:" + engineeringRoot.getPath().toLowerCase(Locale.ROOT);
        }
        if (owningModule != null) {
            return "module:" + owningModule.getName().toLowerCase(Locale.ROOT);
        }
        String basePath = project.getBasePath();
        return basePath != null ? "project:" + basePath.toLowerCase(Locale.ROOT) : "project:__default__";
    }

    private static @Nullable String buildRelativePath(@Nullable VirtualFile root, @Nullable VirtualFile file) {
        if (file == null) {
            return null;
        }
        if (root != null) {
            String rel = VfsUtilCore.getRelativePath(file, root, '/');
            if (rel != null) {
                return rel;
            }
        }
        return file.getName();
    }

    private static @NotNull Map<Module, Integer> discoverRelatedModules(@NotNull Project project,
                                                                        @Nullable Module owningModule,
                                                                        @Nullable VirtualFile engineeringRoot) {
        Map<Module, Integer> tiered = new LinkedHashMap<>();
        Module[] allModules = ModuleManager.getInstance(project).getModules();
        if (allModules.length == 0) {
            return tiered;
        }

        // Tier 1: owning module itself
        if (owningModule != null) {
            tiered.put(owningModule, 1);

            // Tier 2: modules that directly or transitively depend on owningModule
            // (e.g. ftw-server / dtb-ftw-admin-server depending on ftw-module-retail)
            Map<Module, List<Module>> reverseDeps = new HashMap<>();
            for (Module m : allModules) {
                if (m.isDisposed()) {
                    continue;
                }
                for (Module dep : ModuleRootManager.getInstance(m).getDependencies()) {
                    reverseDeps.computeIfAbsent(dep, k -> new ArrayList<>()).add(m);
                }
            }
            Deque<Module> queue = new ArrayDeque<>();
            queue.add(owningModule);
            while (!queue.isEmpty()) {
                Module cur = queue.poll();
                for (Module dependent : reverseDeps.getOrDefault(cur, List.of())) {
                    if (!tiered.containsKey(dependent)) {
                        tiered.put(dependent, 2);
                        queue.add(dependent);
                    }
                }
            }
        }

        // Tier 3: sibling modules inside the SAME engineering root
        if (engineeringRoot != null) {
            List<Module> siblings = new ArrayList<>();
            for (Module m : allModules) {
                if (m.isDisposed() || tiered.containsKey(m)) {
                    continue;
                }
                for (VirtualFile root : ModuleRootManager.getInstance(m).getContentRoots()) {
                    if (VfsUtilCore.isAncestor(engineeringRoot, root, false)) {
                        siblings.add(m);
                        break;
                    }
                }
            }
            // Prioritize starter/server/admin/app/web modules first within Tier 3
            siblings.sort((a, b) -> Integer.compare(starterPriority(b.getName()), starterPriority(a.getName())));
            for (Module m : siblings) {
                tiered.put(m, 3);
            }
        }

        return tiered;
    }

    private static int starterPriority(@NotNull String moduleName) {
        String lower = moduleName.toLowerCase(Locale.ROOT);
        if (lower.contains("server") || lower.contains("admin") || lower.contains("bootstrap")
            || lower.contains("application") || lower.endsWith("-app") || lower.endsWith("-web")
            || lower.endsWith("-start") || lower.endsWith("-boot")) {
            return 2;
        }
        if (lower.contains("api") || lower.contains("gateway") || lower.contains("job")) {
            return 1;
        }
        return 0;
    }

    private static @NotNull List<ScannedConfig> scanConfigs(@NotNull Map<Module, Integer> tieredModules,
                                                            @Nullable VirtualFile engineeringRoot) {
        List<ScannedConfig> results = new ArrayList<>();
        Set<String> visitedPaths = new HashSet<>();

        for (Map.Entry<Module, Integer> entry : tieredModules.entrySet()) {
            if (results.size() >= MAX_CONFIG_FILES) {
                break;
            }
            Module module = entry.getKey();
            int tier = entry.getValue();
            if (module.isDisposed()) {
                continue;
            }
            for (VirtualFile contentRoot : ModuleRootManager.getInstance(module).getContentRoots()) {
                scanModuleContentRoot(contentRoot, tier, visitedPaths, results);
                if (results.size() >= MAX_CONFIG_FILES) {
                    break;
                }
            }
        }

        if (engineeringRoot != null && results.size() < MAX_CONFIG_FILES) {
            scanModuleContentRoot(engineeringRoot, 3, visitedPaths, results);
        }

        return results;
    }

    private static void scanModuleContentRoot(@NotNull VirtualFile contentRoot,
                                              int tier,
                                              @NotNull Set<String> visitedPaths,
                                              @NotNull List<ScannedConfig> results) {
        // Common resource & config directories (skip target/build/test)
        String[] relDirs = {
            "src/main/resources",
            "resources",
            "config",
            "src/main/config"
        };
        for (String rel : relDirs) {
            VirtualFile dir = contentRoot.findFileByRelativePath(rel);
            if (dir != null && dir.isDirectory()) {
                scanDirectory(dir, tier, 0, visitedPaths, results);
                if (results.size() >= MAX_CONFIG_FILES) {
                    return;
                }
            }
        }
    }

    private static void scanDirectory(@NotNull VirtualFile dir,
                                      int tier,
                                      int depth,
                                      @NotNull Set<String> visitedPaths,
                                      @NotNull List<ScannedConfig> results) {
        if (depth > MAX_RESOURCE_DIR_DEPTH || results.size() >= MAX_CONFIG_FILES) {
            return;
        }
        String dirName = dir.getName().toLowerCase(Locale.ROOT);
        if (dirName.equals("target") || dirName.equals("build") || dirName.equals("node_modules")
            || dirName.equals(".git") || dirName.equals(".idea") || dirName.equals("mapper")
            || dirName.equals("mappers") || dirName.equals("static") || dirName.equals("templates")) {
            return;
        }
        VirtualFile[] children = dir.getChildren();
        if (children == null) {
            return;
        }
        for (VirtualFile child : children) {
            if (results.size() >= MAX_CONFIG_FILES) {
                return;
            }
            if (child.isDirectory()) {
                // Only descend into config/profile-like subdirectories to stay fast
                String childLower = child.getName().toLowerCase(Locale.ROOT);
                if (depth == 0 && (childLower.equals("config") || childLower.equals("conf")
                    || childLower.equals("spring") || childLower.equals("mybatis")
                    || childLower.equals("profiles") || childLower.equals("env"))) {
                    scanDirectory(child, tier, depth + 1, visitedPaths, results);
                }
                continue;
            }
            if (!SpringConfigDataSourceScanner.isCandidateConfigFileName(child.getName())) {
                continue;
            }
            if (child.getLength() <= 0 || child.getLength() > MAX_CONFIG_FILE_BYTES) {
                continue;
            }
            String path = child.getPath();
            if (!visitedPaths.add(path)) {
                continue;
            }
            try {
                String content = new String(child.contentsToByteArray(false), StandardCharsets.UTF_8);
                ParsedConfigFile parsed = SpringConfigDataSourceScanner.parseContent(child.getName(), content);
                if (!parsed.jdbcEntries().isEmpty()
                    || !parsed.activeProfiles().isEmpty()
                    || !parsed.applicationNames().isEmpty()) {
                    results.add(new ScannedConfig(tier, parsed));
                }
            } catch (IOException | RuntimeException ignored) {
                // Best-effort read
            }
        }
    }

    private static @NotNull Set<String> resolveDsAnnotations(@NotNull Project project,
                                                             @NotNull SqlStatementSource statementSource) {
        Set<String> hints = new LinkedHashSet<>();
        if (DumbService.isDumb(project) || statementSource.getNamespace().isBlank()) {
            return hints;
        }
        try {
            MapperNamespace ns = MapperNamespace.of(statementSource.getNamespace());
            if (!statementSource.getStatementId().isBlank()) {
                PsiMethod[] methods = JavaUtils.findMethods(project, ns, statementSource.getStatementId())
                    .orElse(PsiMethod.EMPTY_ARRAY);
                for (PsiMethod method : methods) {
                    extractDsAnnotation(method, hints);
                    PsiClass containing = method.getContainingClass();
                    if (containing != null) {
                        extractDsAnnotation(containing, hints);
                    }
                }
            }
            if (hints.isEmpty()) {
                PsiClass[] classes = JavaUtils.findClasses(project, statementSource.getNamespace())
                    .orElse(PsiClass.EMPTY_ARRAY);
                for (PsiClass clazz : classes) {
                    extractDsAnnotation(clazz, hints);
                }
            }
        } catch (RuntimeException ignored) {
            // Best-effort PSI inspection
        }
        return hints;
    }

    private static void extractDsAnnotation(@NotNull PsiModifierListOwner owner, @NotNull Set<String> target) {
        var modList = owner.getModifierList();
        if (modList == null) {
            return;
        }
        for (PsiAnnotation annotation : modList.getAnnotations()) {
            String qName = annotation.getQualifiedName();
            if (qName == null) {
                continue;
            }
            String simple = qName.contains(".") ? qName.substring(qName.lastIndexOf('.') + 1) : qName;
            if (!DS_ANNOTATION_SIMPLE_NAMES.contains(simple)) {
                continue;
            }
            PsiAnnotationMemberValue val = annotation.findAttributeValue("value");
            if (val == null) {
                val = annotation.findAttributeValue("name");
            }
            if (val instanceof PsiLiteralExpression lit && lit.getValue() instanceof String s && !s.isBlank()) {
                target.add(s.trim().toLowerCase(Locale.ROOT));
            } else if (val != null) {
                String raw = val.getText().replace("\"", "").trim();
                if (!raw.isEmpty() && !raw.contains("{")) {
                    target.add(raw.toLowerCase(Locale.ROOT));
                }
            }
        }
    }

    static @NotNull Set<String> collectMeaningfulTokens(@Nullable String engineeringRootName,
                                                        @Nullable String moduleName,
                                                        @Nullable String relativeXmlPath,
                                                        @NotNull String namespace,
                                                        @NotNull Set<String> applicationNames,
                                                        @NotNull Set<String> dsAnnotations) {
        Set<String> tokens = new LinkedHashSet<>();
        addFilteredTokens(tokens, engineeringRootName);
        addFilteredTokens(tokens, moduleName);
        for (String app : applicationNames) {
            addFilteredTokens(tokens, app);
        }
        for (String ds : dsAnnotations) {
            addFilteredTokens(tokens, ds);
        }
        addFilteredTokens(tokens, relativeXmlPath);
        addFilteredTokens(tokens, namespace);
        return tokens;
    }

    private static void addFilteredTokens(@NotNull Set<String> target, @Nullable String raw) {
        for (String tok : XmlDataSourceContext.tokenizeIdentifier(raw)) {
            if (!STRUCTURAL_NOISE_TOKENS.contains(tok)) {
                target.add(tok);
            }
        }
    }

    private record ScannedConfig(int tier, @NotNull ParsedConfigFile parsed) {
    }
}
