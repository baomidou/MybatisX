package com.baomidou.plugin.idea.mybatisx.index;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.components.PersistentStateComponent;
import com.intellij.openapi.components.State;
import com.intellij.openapi.components.Storage;
import com.intellij.openapi.components.StoragePathMacros;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.impl.LoadTextUtil;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ProjectRootManager;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileManager;
import com.intellij.openapi.vfs.newvfs.BulkFileListener;
import com.intellij.openapi.vfs.newvfs.events.VFileDeleteEvent;
import com.intellij.openapi.vfs.newvfs.events.VFileEvent;
import com.intellij.openapi.vfs.newvfs.events.VFileMoveEvent;
import com.intellij.openapi.vfs.newvfs.events.VFilePropertyChangeEvent;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 项目级轻量持久化映射热缓存（仅存 URL 字符串，不持有任何 PSI/VirtualFile 引用）。
 * <p>
 * 在 Smart Mode 正常命中索引时顺路记录 {@code canonicalNamespace <-> xmlUrl / sourceUrl}；
 * 当 IDEA 处于项目启动、切换分支或 Maven/Gradle 刷新导致的 Dumb Mode（建索引期）时，
 * 允许 {@code DumbAware} 的 LineMarkerProvider 基于 VFS + 轻量文本核验提前渲染小鸟并支持跳转，
 * 建索引完成后自动由权威 {@link MybatisMapperXmlIndex} 与 PSI 无缝接管。
 */
@State(
    name = "MybatisXMapperQuickLinkCache",
    storages = @Storage(StoragePathMacros.CACHE_FILE)
)
public final class MapperQuickLinkCache implements PersistentStateComponent<MapperQuickLinkCache.State>, Disposable {

    private static final int MAX_ENTRIES = 8192;

    public static final class State {
        public Map<String, String> namespaceToXmlUrls = new LinkedHashMap<>();
        public Map<String, String> namespaceToSourceUrls = new LinkedHashMap<>();
    }

    private final Project project;
    private final ConcurrentHashMap<String, List<String>> namespaceToXmlUrls = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, List<String>> namespaceToSourceUrls = new ConcurrentHashMap<>();

    public MapperQuickLinkCache(@NotNull Project project) {
        this.project = project;
        project.getMessageBus().connect(this).subscribe(VirtualFileManager.VFS_CHANGES, new BulkFileListener() {
            @Override
            public void after(@NotNull List<? extends VFileEvent> events) {
                for (VFileEvent event : events) {
                    if (event instanceof VFileDeleteEvent
                        || event instanceof VFileMoveEvent
                        || (event instanceof VFilePropertyChangeEvent propEvent
                            && VirtualFile.PROP_NAME.equals(propEvent.getPropertyName()))) {
                        VirtualFile file = event.getFile();
                        if (file != null) {
                            String name = file.getName();
                            if (name.endsWith(".xml")) {
                                pruneInvalidUrl(namespaceToXmlUrls, file.getUrl());
                            } else if (name.endsWith(".java") || name.endsWith(".kt")) {
                                pruneInvalidUrl(namespaceToSourceUrls, file.getUrl());
                            }
                        }
                    }
                }
            }
        });
    }

    @Nullable
    public static MapperQuickLinkCache getInstance(@NotNull Project project) {
        if (project.isDisposed()) {
            return null;
        }
        return project.getService(MapperQuickLinkCache.class);
    }

    @Override
    @NotNull
    public State getState() {
        State state = new State();
        int count = 0;
        for (Map.Entry<String, List<String>> entry : namespaceToXmlUrls.entrySet()) {
            if (count++ >= MAX_ENTRIES) {
                break;
            }
            if (!entry.getValue().isEmpty()) {
                state.namespaceToXmlUrls.put(entry.getKey(), String.join("\n", entry.getValue()));
            }
        }
        count = 0;
        for (Map.Entry<String, List<String>> entry : namespaceToSourceUrls.entrySet()) {
            if (count++ >= MAX_ENTRIES) {
                break;
            }
            if (!entry.getValue().isEmpty()) {
                state.namespaceToSourceUrls.put(entry.getKey(), String.join("\n", entry.getValue()));
            }
        }
        return state;
    }

    @Override
    public void loadState(@NotNull State state) {
        namespaceToXmlUrls.clear();
        namespaceToSourceUrls.clear();
        if (state.namespaceToXmlUrls != null) {
            for (Map.Entry<String, String> entry : state.namespaceToXmlUrls.entrySet()) {
                List<String> urls = splitUrls(entry.getValue());
                if (entry.getKey() != null && !urls.isEmpty()) {
                    namespaceToXmlUrls.put(entry.getKey(), urls);
                }
            }
        }
        if (state.namespaceToSourceUrls != null) {
            for (Map.Entry<String, String> entry : state.namespaceToSourceUrls.entrySet()) {
                List<String> urls = splitUrls(entry.getValue());
                if (entry.getKey() != null && !urls.isEmpty()) {
                    namespaceToSourceUrls.put(entry.getKey(), urls);
                }
            }
        }
    }

    @NotNull
    private static List<String> splitUrls(@Nullable String joined) {
        if (joined == null || joined.isEmpty()) {
            return Collections.emptyList();
        }
        String[] parts = joined.split("\n");
        List<String> result = new ArrayList<>(parts.length);
        for (String part : parts) {
            if (!part.isEmpty()) {
                result.add(part);
            }
        }
        return result.isEmpty() ? Collections.emptyList() : List.copyOf(result);
    }

    @Override
    public void dispose() {
        namespaceToXmlUrls.clear();
        namespaceToSourceUrls.clear();
    }

    public void recordXmlFiles(@NotNull String canonicalNamespace, @NotNull Collection<VirtualFile> xmlFiles) {
        if (canonicalNamespace.isEmpty() || xmlFiles.isEmpty()) {
            return;
        }
        List<String> urls = new ArrayList<>(xmlFiles.size());
        for (VirtualFile file : xmlFiles) {
            if (file != null && file.isValid()) {
                urls.add(file.getUrl());
            }
        }
        if (!urls.isEmpty()) {
            namespaceToXmlUrls.put(canonicalNamespace, List.copyOf(urls));
        }
    }

    public void recordXmlFile(@NotNull String canonicalNamespace, @Nullable VirtualFile xmlFile) {
        if (canonicalNamespace.isEmpty() || xmlFile == null || !xmlFile.isValid()) {
            return;
        }
        String url = xmlFile.getUrl();
        namespaceToXmlUrls.compute(canonicalNamespace, (k, existing) -> {
            if (existing == null || existing.isEmpty()) {
                return List.of(url);
            }
            if (existing.contains(url)) {
                return existing;
            }
            List<String> updated = new ArrayList<>(existing.size() + 1);
            updated.addAll(existing);
            updated.add(url);
            return List.copyOf(updated);
        });
    }

    public void recordSourceFile(@NotNull String canonicalNamespace, @Nullable VirtualFile sourceFile) {
        if (canonicalNamespace.isEmpty() || sourceFile == null || !sourceFile.isValid()) {
            return;
        }
        String url = sourceFile.getUrl();
        namespaceToSourceUrls.compute(canonicalNamespace, (k, existing) -> {
            if (existing == null || existing.isEmpty()) {
                return List.of(url);
            }
            if (existing.contains(url)) {
                return existing;
            }
            List<String> updated = new ArrayList<>(existing.size() + 1);
            updated.addAll(existing);
            updated.add(url);
            return List.copyOf(updated);
        });
    }

    public void recordSourceClasses(@NotNull String canonicalNamespace, @NotNull PsiClass[] classes) {
        if (canonicalNamespace.isEmpty() || classes.length == 0) {
            return;
        }
        List<String> urls = new ArrayList<>(classes.length);
        for (PsiClass psiClass : classes) {
            if (psiClass == null || !psiClass.isValid()) {
                continue;
            }
            PsiFile file = psiClass.getContainingFile();
            if (file != null) {
                VirtualFile vf = file.getVirtualFile();
                if (vf != null && vf.isValid()) {
                    String url = vf.getUrl();
                    if (!urls.contains(url)) {
                        urls.add(url);
                    }
                }
            }
        }
        if (!urls.isEmpty()) {
            namespaceToSourceUrls.put(canonicalNamespace, List.copyOf(urls));
        }
    }

    /**
     * Dumb Mode 专用：按热缓存 + O(1) 常见约定路径（零目录遍历）查找候选 Mapper XML。
     */
    @NotNull
    public List<VirtualFile> findCandidateXmlFilesInDumbMode(@NotNull String canonicalNamespace,
                                                             @Nullable VirtualFile sourceFile) {
        Set<VirtualFile> result = new LinkedHashSet<>(2);
        VirtualFileManager vfm = VirtualFileManager.getInstance();
        List<String> cachedUrls = namespaceToXmlUrls.get(canonicalNamespace);
        if (cachedUrls != null) {
            for (String url : cachedUrls) {
                VirtualFile vf = vfm.findFileByUrl(url);
                if (vf != null && vf.isValid() && !vf.isDirectory()) {
                    result.add(vf);
                }
            }
        }
        if (!result.isEmpty() || sourceFile == null || !sourceFile.isValid()) {
            return result.isEmpty() ? Collections.emptyList() : new ArrayList<>(result);
        }

        // 冷启动无热缓存时，仅做最多 3 次 O(1) 约定路径探测（绝不扫描目录）
        String simpleName = extractSimpleName(canonicalNamespace);
        if (simpleName.isEmpty()) {
            return Collections.emptyList();
        }
        String xmlFileName = simpleName + ".xml";
        VirtualFile parent = sourceFile.getParent();
        if (parent != null) {
            VirtualFile sibling = parent.findChild(xmlFileName);
            if (sibling != null && sibling.isValid() && !sibling.isDirectory()) {
                result.add(sibling);
            }
        }

        String sourceUrl = sourceFile.getUrl();
        String packageRelativeXml = canonicalNamespace.replace('.', '/') + ".xml";
        String replacedResourcesUrl = replaceSourceSegmentToResources(sourceUrl, xmlFileName);
        if (replacedResourcesUrl != null) {
            VirtualFile candidate = vfm.findFileByUrl(replacedResourcesUrl);
            if (candidate != null && candidate.isValid() && !candidate.isDirectory()) {
                result.add(candidate);
            }
        }
        String mapperDirUrl = replaceSourceSegmentToMapperDir(sourceUrl, xmlFileName);
        if (mapperDirUrl != null) {
            VirtualFile candidate = vfm.findFileByUrl(mapperDirUrl);
            if (candidate != null && candidate.isValid() && !candidate.isDirectory()) {
                result.add(candidate);
            }
        }
        if (result.isEmpty()) {
            for (VirtualFile root : ProjectRootManager.getInstance(project).getContentSourceRoots()) {
                VirtualFile direct = root.findFileByRelativePath(packageRelativeXml);
                if (direct != null && direct.isValid() && !direct.isDirectory()) {
                    result.add(direct);
                    break;
                }
                VirtualFile underMapper = root.findFileByRelativePath("mapper/" + xmlFileName);
                if (underMapper != null && underMapper.isValid() && !underMapper.isDirectory()) {
                    result.add(underMapper);
                    break;
                }
            }
        }
        return result.isEmpty() ? Collections.emptyList() : new ArrayList<>(result);
    }

    /**
     * Dumb Mode 专用：按热缓存 + O(1) SourceRoot 相对路径（零目录遍历）查找候选 Java/Kotlin Mapper 文件。
     */
    @NotNull
    public List<VirtualFile> findCandidateSourceFilesInDumbMode(@NotNull String canonicalNamespace,
                                                                @Nullable VirtualFile xmlFile) {
        Set<VirtualFile> result = new LinkedHashSet<>(2);
        VirtualFileManager vfm = VirtualFileManager.getInstance();
        List<String> cachedUrls = namespaceToSourceUrls.get(canonicalNamespace);
        if (cachedUrls != null) {
            for (String url : cachedUrls) {
                VirtualFile vf = vfm.findFileByUrl(url);
                if (vf != null && vf.isValid() && !vf.isDirectory()) {
                    result.add(vf);
                }
            }
        }
        if (!result.isEmpty()) {
            return new ArrayList<>(result);
        }

        // 先按同目录探测（XML 与 Java 同包存放场景）
        String simpleName = extractSimpleName(canonicalNamespace);
        if (xmlFile != null && xmlFile.isValid() && !simpleName.isEmpty()) {
            VirtualFile parent = xmlFile.getParent();
            if (parent != null) {
                VirtualFile sameDirJava = parent.findChild(simpleName + ".java");
                if (sameDirJava != null && sameDirJava.isValid() && !sameDirJava.isDirectory()) {
                    result.add(sameDirJava);
                }
                VirtualFile sameDirKt = parent.findChild(simpleName + ".kt");
                if (sameDirKt != null && sameDirKt.isValid() && !sameDirKt.isDirectory()) {
                    result.add(sameDirKt);
                }
            }
        }

        // 按 SourceRoot 直接相对路径探测（同时兼容内部类 Outer.Inner -> Outer.java）
        List<String> candidateRelPaths = buildSourceRelativePaths(canonicalNamespace);
        for (VirtualFile root : ProjectRootManager.getInstance(project).getContentSourceRoots()) {
            if (!root.isValid()) {
                continue;
            }
            for (String relPath : candidateRelPaths) {
                VirtualFile candidate = root.findFileByRelativePath(relPath);
                if (candidate != null && candidate.isValid() && !candidate.isDirectory()) {
                    result.add(candidate);
                }
            }
        }
        return result.isEmpty() ? Collections.emptyList() : new ArrayList<>(result);
    }

    /**
     * 轻量读取文件文本：优先读取已打开的缓存 Document，否则通过 {@link LoadTextUtil} 读取。
     */
    @Nullable
    public static CharSequence loadFileText(@NotNull VirtualFile file) {
        if (!file.isValid() || file.isDirectory()) {
            return null;
        }
        Document doc = FileDocumentManager.getInstance().getCachedDocument(file);
        if (doc != null) {
            return doc.getCharsSequence();
        }
        try {
            return LoadTextUtil.loadText(file);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    @NotNull
    public static String extractSimpleName(@NotNull String canonicalNamespace) {
        int lastDot = canonicalNamespace.lastIndexOf('.');
        return lastDot >= 0 ? canonicalNamespace.substring(lastDot + 1) : canonicalNamespace;
    }

    private static List<String> buildSourceRelativePaths(@NotNull String canonicalNamespace) {
        List<String> paths = new ArrayList<>(4);
        String basePath = canonicalNamespace.replace('.', '/');
        paths.add(basePath + ".java");
        paths.add(basePath + ".kt");
        // 兼容内部类：com.foo.Outer.Inner -> com/foo/Outer.java
        int lastDot = canonicalNamespace.lastIndexOf('.');
        if (lastDot > 0) {
            String outer = canonicalNamespace.substring(0, lastDot);
            int prevDot = outer.lastIndexOf('.');
            if (prevDot >= 0 && Character.isUpperCase(outer.charAt(prevDot + 1))) {
                String outerPath = outer.replace('.', '/');
                paths.add(outerPath + ".java");
                paths.add(outerPath + ".kt");
            }
        }
        return paths;
    }

    @Nullable
    private static String replaceSourceSegmentToResources(@NotNull String sourceUrl, @NotNull String xmlFileName) {
        int lastSlash = sourceUrl.lastIndexOf('/');
        if (lastSlash < 0) {
            return null;
        }
        String dirUrl = sourceUrl.substring(0, lastSlash);
        if (dirUrl.contains("/src/main/java/")) {
            return dirUrl.replace("/src/main/java/", "/src/main/resources/") + "/" + xmlFileName;
        }
        if (dirUrl.contains("/src/main/kotlin/")) {
            return dirUrl.replace("/src/main/kotlin/", "/src/main/resources/") + "/" + xmlFileName;
        }
        return null;
    }

    @Nullable
    private static String replaceSourceSegmentToMapperDir(@NotNull String sourceUrl, @NotNull String xmlFileName) {
        int idx = sourceUrl.indexOf("/src/main/java/");
        if (idx < 0) {
            idx = sourceUrl.indexOf("/src/main/kotlin/");
        }
        if (idx < 0) {
            return null;
        }
        return sourceUrl.substring(0, idx) + "/src/main/resources/mapper/" + xmlFileName;
    }

    private static void pruneInvalidUrl(@NotNull ConcurrentHashMap<String, List<String>> map, @NotNull String url) {
        map.forEach((key, urls) -> {
            if (urls.contains(url)) {
                map.computeIfPresent(key, (k, current) -> {
                    List<String> remaining = new ArrayList<>(current.size());
                    for (String item : current) {
                        if (!url.equals(item)) {
                            remaining.add(item);
                        }
                    }
                    return remaining.isEmpty() ? null : List.copyOf(remaining);
                });
            }
        });
    }
}
