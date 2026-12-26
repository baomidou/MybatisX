package com.baomidou.plugin.idea.mybatisx.index;

import com.baomidou.plugin.idea.mybatisx.model.MapperNamespace;
import com.intellij.ide.highlighter.XmlFileType;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.IndexNotReadyException;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ProjectRootManager;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.util.ModificationTracker;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.util.CachedValue;
import com.intellij.psi.util.CachedValueProvider;
import com.intellij.psi.util.CachedValuesManager;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlTag;
import com.intellij.util.indexing.DataIndexer;
import com.intellij.util.indexing.DefaultFileTypeSpecificInputFilter;
import com.intellij.util.indexing.FileBasedIndex;
import com.intellij.util.indexing.FileBasedIndexExtension;
import com.intellij.util.indexing.FileContent;
import com.intellij.util.indexing.ID;
import com.intellij.util.io.DataExternalizer;
import com.intellij.util.io.DataInputOutputUtil;
import com.intellij.util.io.EnumeratorStringDescriptor;
import com.intellij.util.io.IOUtil;
import com.intellij.util.io.KeyDescriptor;
import org.jetbrains.annotations.NotNull;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * MyBatis Mapper XML 增量文件索引（namespace -> 直接语句 id 集合）。
 * <p>
 * 使用平台 {@link FileBasedIndex} 持久化并按单文件增量更新：
 * <ul>
 *     <li>编辑 Java/Kotlin/普通文件不会触发任何重索引；</li>
 *     <li>LineMarker 渲染阶段仅做 O(1) 倒排索引查找，零 XML AST/DOM 解析；</li>
 *     <li>点击跳转时才按需加载命中的单个或少数 XML 文件。</li>
 * </ul>
 */
public final class MybatisMapperXmlIndex extends FileBasedIndexExtension<String, MybatisMapperXmlIndexData> {

    private static final Logger LOG = Logger.getInstance(MybatisMapperXmlIndex.class);

    public static final ID<String, MybatisMapperXmlIndexData> NAME =
        ID.create("com.baomidou.plugin.idea.mybatisx.mapperXmlIndex");

    private static final int INDEX_VERSION = 1;

    private static final Set<String> STATEMENT_TAGS = Set.of("select", "insert", "update", "delete");

    private static final Key<CachedValue<Set<String>>> MAPPER_PACKAGE_NAMES_KEY =
        Key.create("mybatisx.mapperPackageNames");

    private static final Key<CachedValue<GlobalSearchScope>> ALL_MAPPER_FILES_SCOPE_KEY =
        Key.create("mybatisx.allMapperFilesScope");

    @Override
    @NotNull
    public ID<String, MybatisMapperXmlIndexData> getName() {
        return NAME;
    }

    @Override
    @NotNull
    public DataIndexer<String, MybatisMapperXmlIndexData, FileContent> getIndexer() {
        return inputData -> {
            CharSequence content = inputData.getContentAsText();
            MybatisMapperXmlScanner.ScanResult scanned = MybatisMapperXmlScanner.scan(content);
            if (scanned == null || scanned.getCanonicalNamespace().isEmpty()) {
                return Collections.emptyMap();
            }
            return Collections.singletonMap(
                scanned.getCanonicalNamespace(),
                new MybatisMapperXmlIndexData(scanned.getStatementIds())
            );
        };
    }

    @Override
    @NotNull
    public KeyDescriptor<String> getKeyDescriptor() {
        return EnumeratorStringDescriptor.INSTANCE;
    }

    @Override
    @NotNull
    public DataExternalizer<MybatisMapperXmlIndexData> getValueExternalizer() {
        return new DataExternalizer<>() {
            @Override
            public void save(@NotNull DataOutput out, MybatisMapperXmlIndexData value) throws IOException {
                Set<String> ids = value == null ? Collections.emptySet() : value.getStatementIds();
                DataInputOutputUtil.writeINT(out, ids.size());
                for (String id : ids) {
                    IOUtil.writeUTF(out, id);
                }
            }

            @Override
            public MybatisMapperXmlIndexData read(@NotNull DataInput in) throws IOException {
                int size = DataInputOutputUtil.readINT(in);
                if (size <= 0) {
                    return MybatisMapperXmlIndexData.EMPTY;
                }
                List<String> ids = new ArrayList<>(size);
                for (int i = 0; i < size; i++) {
                    ids.add(IOUtil.readUTF(in));
                }
                return new MybatisMapperXmlIndexData(ids);
            }
        };
    }

    @Override
    @NotNull
    public FileBasedIndex.InputFilter getInputFilter() {
        return new DefaultFileTypeSpecificInputFilter(XmlFileType.INSTANCE);
    }

    @Override
    public boolean dependsOnFileContent() {
        return true;
    }

    @Override
    public int getVersion() {
        return INDEX_VERSION;
    }

    /**
     * 返回仅在 Mapper XML 索引内容变化时才递增的 {@link ModificationTracker}。
     */
    @NotNull
    public static ModificationTracker getModificationTracker(@NotNull Project project) {
        return () -> FileBasedIndex.getInstance().getIndexModificationStamp(NAME, project);
    }

    /**
     * O(1) 判断给定 namespace 是否存在对应的 Mapper XML（命中首个即短路，零 XML 解析）。
     */
    public static boolean hasMapper(@NotNull Project project, @NotNull String canonicalNamespace) {
        if (canonicalNamespace.isEmpty() || DumbService.isDumb(project)) {
            return false;
        }
        ProgressManager.checkCanceled();
        VirtualFile[] firstMatched = new VirtualFile[1];
        try {
            FileBasedIndex.getInstance().processValues(
                NAME,
                canonicalNamespace,
                null,
                (file, value) -> {
                    firstMatched[0] = file;
                    return false;
                },
                GlobalSearchScope.allScope(project)
            );
        } catch (IndexNotReadyException e) {
            return false;
        } catch (RuntimeException e) {
            LOG.warn("MybatisMapperXmlIndex.hasMapper failed, degrade to false", e);
            return false;
        }
        if (firstMatched[0] != null) {
            MapperQuickLinkCache quickCache = MapperQuickLinkCache.getInstance(project);
            if (quickCache != null) {
                quickCache.recordXmlFile(canonicalNamespace, firstMatched[0]);
            }
            return true;
        }
        return false;
    }

    /**
     * O(1) 收集指定 namespace 集合在索引中的全部直接 statement id（零 XML 解析）。
     */
    @NotNull
    public static Set<String> getStatementIds(@NotNull Project project, @NotNull Collection<String> canonicalNamespaces) {
        if (canonicalNamespaces.isEmpty() || DumbService.isDumb(project)) {
            return Collections.emptySet();
        }
        Set<String> result = new HashSet<>();
        GlobalSearchScope scope = GlobalSearchScope.allScope(project);
        FileBasedIndex index = FileBasedIndex.getInstance();
        MapperQuickLinkCache quickCache = MapperQuickLinkCache.getInstance(project);
        try {
            for (String namespace : canonicalNamespaces) {
                ProgressManager.checkCanceled();
                if (namespace == null || namespace.isEmpty()) {
                    continue;
                }
                List<VirtualFile> nsFiles = new ArrayList<>(2);
                index.processValues(NAME, namespace, null, (file, value) -> {
                    if (file.isValid()) {
                        nsFiles.add(file);
                    }
                    if (value != null && !value.getStatementIds().isEmpty()) {
                        result.addAll(value.getStatementIds());
                    }
                    return true;
                }, scope);
                if (!nsFiles.isEmpty() && quickCache != null) {
                    quickCache.recordXmlFiles(namespace, nsFiles);
                }
            }
        } catch (IndexNotReadyException e) {
            return Collections.emptySet();
        } catch (RuntimeException e) {
            LOG.warn("MybatisMapperXmlIndex.getStatementIds failed, degrade to empty", e);
            return Collections.emptySet();
        }
        return result.isEmpty() ? Collections.emptySet() : Collections.unmodifiableSet(result);
    }

    /**
     * O(1) 查找给定 namespace 对应的全部 Mapper XML 虚拟文件，同时顺路刷新热缓存。
     */
    @NotNull
    public static List<VirtualFile> findMapperFiles(@NotNull Project project, @NotNull String canonicalNamespace) {
        if (canonicalNamespace.isEmpty() || DumbService.isDumb(project)) {
            return Collections.emptyList();
        }
        List<VirtualFile> files = new ArrayList<>(2);
        try {
            FileBasedIndex.getInstance().processValues(
                NAME,
                canonicalNamespace,
                null,
                (file, value) -> {
                    ProgressManager.checkCanceled();
                    if (file.isValid()) {
                        files.add(file);
                    }
                    return true;
                },
                GlobalSearchScope.allScope(project)
            );
        } catch (IndexNotReadyException e) {
            return Collections.emptyList();
        } catch (RuntimeException e) {
            LOG.warn("MybatisMapperXmlIndex.findMapperFiles failed, degrade to empty", e);
            return Collections.emptyList();
        }
        if (!files.isEmpty()) {
            MapperQuickLinkCache quickCache = MapperQuickLinkCache.getInstance(project);
            if (quickCache != null) {
                quickCache.recordXmlFiles(canonicalNamespace, files);
            }
        }
        return files;
    }

    /**
     * O(1) 仅返回实际包含 {@code statementId} 的 Mapper XML 虚拟文件列表，避免加载同 namespace 下不含该语句的其他文件。
     */
    @NotNull
    public static List<VirtualFile> findStatementFiles(@NotNull Project project,
                                                       @NotNull Collection<String> canonicalNamespaces,
                                                       @NotNull String statementId) {
        if (canonicalNamespaces.isEmpty() || statementId.isEmpty() || DumbService.isDumb(project)) {
            return Collections.emptyList();
        }
        Set<VirtualFile> files = new LinkedHashSet<>(2);
        GlobalSearchScope scope = GlobalSearchScope.allScope(project);
        FileBasedIndex index = FileBasedIndex.getInstance();
        MapperQuickLinkCache quickCache = MapperQuickLinkCache.getInstance(project);
        try {
            for (String namespace : canonicalNamespaces) {
                ProgressManager.checkCanceled();
                if (namespace == null || namespace.isEmpty()) {
                    continue;
                }
                List<VirtualFile> nsFiles = new ArrayList<>(2);
                index.processValues(NAME, namespace, null, (file, value) -> {
                    ProgressManager.checkCanceled();
                    if (file.isValid()) {
                        nsFiles.add(file);
                        if (value != null && value.containsStatementId(statementId)) {
                            files.add(file);
                        }
                    }
                    return true;
                }, scope);
                if (!nsFiles.isEmpty() && quickCache != null) {
                    quickCache.recordXmlFiles(namespace, nsFiles);
                }
            }
        } catch (IndexNotReadyException e) {
            return Collections.emptyList();
        } catch (RuntimeException e) {
            LOG.warn("MybatisMapperXmlIndex.findStatementFiles failed, degrade to empty", e);
            return Collections.emptyList();
        }
        return files.isEmpty() ? Collections.emptyList() : new ArrayList<>(files);
    }

    /**
     * 按需解析命中 Mapper XML 的根 {@code <mapper>} 标签（供延迟跳转目标使用，无需构建 DOM 代理）。
     */
    @NotNull
    public static List<XmlTag> findMapperXmlTags(@NotNull Project project, @NotNull String canonicalNamespace) {
        List<VirtualFile> files = findMapperFiles(project, canonicalNamespace);
        if (files.isEmpty()) {
            return Collections.emptyList();
        }
        PsiManager psiManager = PsiManager.getInstance(project);
        List<XmlTag> result = new ArrayList<>(files.size());
        for (VirtualFile file : files) {
            ProgressManager.checkCanceled();
            PsiFile psiFile = psiManager.findFile(file);
            if (psiFile instanceof XmlFile xmlFile) {
                XmlTag rootTag = xmlFile.getRootTag();
                if (rootTag != null && "mapper".equals(rootTag.getName())) {
                    String ns = rootTag.getAttributeValue("namespace");
                    if (canonicalNamespace.equals(MapperNamespace.of(ns).getCanonicalName())) {
                        result.add(rootTag);
                    }
                }
            }
        }
        return result;
    }

    /**
     * 按需解析命中 Mapper XML 中对应 {@code id} 的语句 {@link XmlTag}（供延迟跳转目标使用，无需构建 DOM 代理）。
     */
    @NotNull
    public static List<XmlTag> findStatementXmlTags(@NotNull Project project,
                                                    @NotNull Collection<String> canonicalNamespaces,
                                                    @NotNull String statementId) {
        List<VirtualFile> files = findStatementFiles(project, canonicalNamespaces, statementId);
        if (files.isEmpty()) {
            return Collections.emptyList();
        }
        PsiManager psiManager = PsiManager.getInstance(project);
        List<XmlTag> result = new ArrayList<>(files.size());
        for (VirtualFile file : files) {
            ProgressManager.checkCanceled();
            PsiFile psiFile = psiManager.findFile(file);
            if (psiFile instanceof XmlFile xmlFile) {
                XmlTag rootTag = xmlFile.getRootTag();
                if (rootTag == null || !"mapper".equals(rootTag.getName())) {
                    continue;
                }
                for (XmlTag subTag : rootTag.getSubTags()) {
                    if (STATEMENT_TAGS.contains(subTag.getName())
                        && statementId.equals(subTag.getAttributeValue("id"))) {
                        result.add(subTag);
                    }
                }
            }
        }
        return result;
    }

    /**
     * 项目级缓存：所有已索引 Mapper XML 文件组成的 {@link GlobalSearchScope}。
     * 仅在 Mapper XML 索引或项目根变化时失效，供 {@code UseScopeEnlarger} 为 POJO 私有字段高效扩展 XML 查找作用域。
     */
    @NotNull
    public static GlobalSearchScope getAllMapperFilesScope(@NotNull Project project) {
        if (DumbService.isDumb(project)) {
            return GlobalSearchScope.EMPTY_SCOPE;
        }
        return CachedValuesManager.getManager(project).getCachedValue(project, ALL_MAPPER_FILES_SCOPE_KEY, () -> {
            Set<VirtualFile> files = new LinkedHashSet<>();
            GlobalSearchScope allScope = GlobalSearchScope.allScope(project);
            FileBasedIndex index = FileBasedIndex.getInstance();
            try {
                List<String> keys = new ArrayList<>();
                index.processAllKeys(NAME, key -> {
                    ProgressManager.checkCanceled();
                    keys.add(key);
                    return true;
                }, allScope, null);
                for (String key : keys) {
                    ProgressManager.checkCanceled();
                    index.processValues(NAME, key, null, (file, value) -> {
                        ProgressManager.checkCanceled();
                        if (file.isValid()) {
                            files.add(file);
                        }
                        return true;
                    }, allScope);
                }
            } catch (IndexNotReadyException e) {
                return CachedValueProvider.Result.create(
                    GlobalSearchScope.EMPTY_SCOPE,
                    getModificationTracker(project),
                    ProjectRootManager.getInstance(project)
                );
            } catch (RuntimeException e) {
                LOG.warn("MybatisMapperXmlIndex.getAllMapperFilesScope failed", e);
            }
            GlobalSearchScope scope = files.isEmpty()
                ? GlobalSearchScope.EMPTY_SCOPE
                : GlobalSearchScope.filesScope(project, files);
            return CachedValueProvider.Result.create(
                scope,
                getModificationTracker(project),
                ProjectRootManager.getInstance(project)
            );
        }, false);
    }

    /**
     * 项目级缓存：所有 Mapper XML 的 namespace 所在包名集合。
     * 仅在 Mapper XML 索引或项目根变化时失效，彻底消除 {@code MapperXmlPackageProvider} 重复扫描全项目与查类开销。
     */
    @NotNull
    public static Set<String> getAllMapperPackageNames(@NotNull Project project) {
        if (DumbService.isDumb(project)) {
            return Collections.emptySet();
        }
        return CachedValuesManager.getManager(project).getCachedValue(project, MAPPER_PACKAGE_NAMES_KEY, () -> {
            Set<String> packages = new HashSet<>();
            try {
                FileBasedIndex.getInstance().processAllKeys(
                    NAME,
                    key -> {
                        ProgressManager.checkCanceled();
                        addPackagePrefixes(key, packages);
                        return true;
                    },
                    GlobalSearchScope.allScope(project),
                    null
                );
            } catch (IndexNotReadyException e) {
                return CachedValueProvider.Result.create(
                    Collections.emptySet(),
                    getModificationTracker(project),
                    ProjectRootManager.getInstance(project)
                );
            } catch (RuntimeException e) {
                LOG.warn("MybatisMapperXmlIndex.getAllMapperPackageNames failed", e);
            }
            return CachedValueProvider.Result.create(
                Collections.unmodifiableSet(packages),
                getModificationTracker(project),
                ProjectRootManager.getInstance(project)
            );
        }, false);
    }

    private static void addPackagePrefixes(@NotNull String canonicalNamespace, @NotNull Set<String> packages) {
        int lastDot = canonicalNamespace.lastIndexOf('.');
        if (lastDot <= 0) {
            return;
        }
        String parent = canonicalNamespace.substring(0, lastDot);
        packages.add(parent);
        // 兼容内部类 Mapper（如 com.foo.Outer.InnerMapper -> 实际包名为 com.foo）
        while (lastDot > 0) {
            int prevDot = parent.lastIndexOf('.');
            if (prevDot < 0) {
                break;
            }
            char segmentFirst = parent.charAt(prevDot + 1);
            if (!Character.isUpperCase(segmentFirst)) {
                break;
            }
            parent = parent.substring(0, prevDot);
            if (!parent.isEmpty()) {
                packages.add(parent);
            }
            lastDot = prevDot;
        }
    }
}
