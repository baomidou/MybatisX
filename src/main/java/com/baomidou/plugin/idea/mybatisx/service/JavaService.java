package com.baomidou.plugin.idea.mybatisx.service;

import com.baomidou.plugin.idea.mybatisx.dom.model.IdDomElement;
import com.baomidou.plugin.idea.mybatisx.dom.model.Mapper;
import com.baomidou.plugin.idea.mybatisx.index.MapperQuickLinkCache;
import com.baomidou.plugin.idea.mybatisx.index.MybatisMapperXmlIndex;
import com.baomidou.plugin.idea.mybatisx.model.MapperNamespace;
import com.baomidou.plugin.idea.mybatisx.util.JavaUtils;
import com.baomidou.plugin.idea.mybatisx.util.MapperUtils;
import com.intellij.lang.java.JavaLanguage;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ProjectRootManager;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.util.ModificationTracker;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiElementFactory;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiImportList;
import com.intellij.psi.PsiImportStatement;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiManager;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiType;
import com.intellij.psi.impl.source.PsiClassReferenceType;
import com.intellij.psi.search.searches.ClassInheritorsSearch;
import com.intellij.psi.util.CachedValue;
import com.intellij.psi.util.CachedValueProvider;
import com.intellij.psi.util.CachedValuesManager;
import com.intellij.psi.util.PsiModificationTracker;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlTag;
import com.intellij.util.CommonProcessors;
import com.intellij.util.Processor;
import com.intellij.util.xml.DomElement;
import com.intellij.util.xml.DomFileElement;
import com.intellij.util.xml.DomManager;
import org.jetbrains.annotations.NotNull;

import java.io.Serial;
import java.io.Serializable;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * The type Java service.
 *
 * @author yanglin
 */
public class JavaService implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    private static final Key<CachedValue<Set<String>>> INHERITOR_MAPPER_NAMESPACES_KEY =
        Key.create("mybatisx.inheritorMapperNamespaces");

    private static final Key<CachedValue<Set<String>>> CLASS_STATEMENT_IDS_KEY =
        Key.create("mybatisx.classStatementIds");

    private final Project project;

    private final JavaPsiFacade javaPsiFacade;

    private final EditorService editorService;

    /**
     * Instantiates a new Java service.
     *
     * @param project the project
     */
    public JavaService(Project project) {
        this.project = project;
        this.javaPsiFacade = JavaPsiFacade.getInstance(project);
        this.editorService = EditorService.getInstance(project);
    }

    /**
     * Gets instance.
     *
     * @param project the project
     * @return the instance
     */
    public static JavaService getInstance(@NotNull Project project) {
        return project.getService(JavaService.class);
    }

    /**
     * Gets reference clazz of psi field.
     *
     * @param field the field
     * @return the reference clazz of psi field
     */
    public Optional<PsiClass> getReferenceClazzOfPsiField(@NotNull PsiElement field) {
        if (!(field instanceof PsiField)) {
            return Optional.empty();
        }
        PsiType type = ((PsiField) field).getType();
        return type instanceof PsiClassReferenceType ? Optional.ofNullable(((PsiClassReferenceType) type).resolve()) :
            Optional.empty();
    }

    /**
     * Find statement optional.
     *
     * @param method the method
     * @return the optional
     */
    public Optional<DomElement> findStatement(@NotNull PsiMethod method) {
        CommonProcessors.FindFirstProcessor<IdDomElement> processor = new CommonProcessors.FindFirstProcessor<>();
        processMethod(method, processor);
        return processor.isFound() ? Optional.ofNullable(processor.getFoundValue()) : Optional.empty();
    }

    /**
     * O(1) 判断给定 Mapper 接口是否存在对应的 Mapper XML（零 XML 解析，供 Fast Pass LineMarker 使用）。
     */
    public boolean hasMapperXml(@NotNull PsiClass psiClass) {
        if (DumbService.isDumb(project)) {
            return false;
        }
        String canonicalNs = MapperNamespace.fromPsiClass(psiClass).getCanonicalName();
        if (canonicalNs.isEmpty()) {
            return false;
        }
        boolean found = MybatisMapperXmlIndex.hasMapper(project, canonicalNs);
        if (found) {
            recordSourceClassLink(canonicalNs, psiClass);
        }
        return found;
    }

    /**
     * O(1) 判断给定 Mapper 方法是否在当前接口或子接口对应的 Mapper XML 中存在语句（按 PsiClass 级缓存，零 XML 解析）。
     */
    public boolean hasStatement(@NotNull PsiMethod psiMethod) {
        if (DumbService.isDumb(project)) {
            return false;
        }
        PsiClass psiClass = psiMethod.getContainingClass();
        if (psiClass == null) {
            return false;
        }
        return getAllStatementIds(psiClass).contains(psiMethod.getName());
    }

    /**
     * 按需解析接口对应的 {@code <mapper>} XML 标签列表（供延迟跳转使用，无需构建 DOM 代理）。
     */
    @NotNull
    public List<XmlTag> findMapperXmlTags(@NotNull PsiClass psiClass) {
        if (DumbService.isDumb(project) || !psiClass.isValid()) {
            return Collections.emptyList();
        }
        String canonicalNs = MapperNamespace.fromPsiClass(psiClass).getCanonicalName();
        if (canonicalNs.isEmpty()) {
            return Collections.emptyList();
        }
        recordSourceClassLink(canonicalNs, psiClass);
        return MybatisMapperXmlIndex.findMapperXmlTags(project, canonicalNs);
    }

    /**
     * O(1) 查找方法对应的 Mapper XML 虚拟文件列表（零 XML 解析，供 {@code UseScopeEnlarger} 等轻量路径使用）。
     */
    @NotNull
    public List<VirtualFile> findStatementFiles(@NotNull PsiMethod psiMethod) {
        if (DumbService.isDumb(project) || !psiMethod.isValid()) {
            return Collections.emptyList();
        }
        PsiClass psiClass = psiMethod.getContainingClass();
        if (psiClass == null || !psiClass.isValid()) {
            return Collections.emptyList();
        }
        Set<String> namespaces = collectCandidateNamespaces(psiClass);
        if (namespaces.isEmpty()) {
            return Collections.emptyList();
        }
        return MybatisMapperXmlIndex.findStatementFiles(project, namespaces, psiMethod.getName());
    }

    /**
     * 按需解析方法对应的 {@code <select|insert|update|delete>} XML 标签列表（供延迟跳转与 Ctrl+Alt+B 使用）。
     */
    @NotNull
    public List<XmlTag> findStatementXmlTags(@NotNull PsiMethod psiMethod) {
        if (DumbService.isDumb(project) || !psiMethod.isValid()) {
            return Collections.emptyList();
        }
        PsiClass psiClass = psiMethod.getContainingClass();
        if (psiClass == null || !psiClass.isValid()) {
            return Collections.emptyList();
        }
        Set<String> namespaces = collectCandidateNamespaces(psiClass);
        if (namespaces.isEmpty()) {
            return Collections.emptyList();
        }
        String selfNs = MapperNamespace.fromPsiClass(psiClass).getCanonicalName();
        if (!selfNs.isEmpty()) {
            recordSourceClassLink(selfNs, psiClass);
        }
        return MybatisMapperXmlIndex.findStatementXmlTags(project, namespaces, psiMethod.getName());
    }

    /**
     * Process.
     *
     * @param psiMethod the psi method
     * @param processor the processor
     */
    public void processMethod(@NotNull PsiMethod psiMethod, @NotNull Processor<IdDomElement> processor) {
        if (DumbService.isDumb(project)) {
            return;
        }
        PsiClass psiClass = psiMethod.getContainingClass();
        if (null == psiClass) {
            return;
        }
        String methodName = psiMethod.getName();
        Set<String> namespaces = collectCandidateNamespaces(psiClass);
        if (namespaces.isEmpty()) {
            return;
        }
        // 先通过索引精准筛出包含 methodName 的 XML 文件，再只对命中文件取 DOM，避免 O(M^2) 全量扫描
        List<VirtualFile> matchedFiles = MybatisMapperXmlIndex.findStatementFiles(project, namespaces, methodName);
        if (matchedFiles.isEmpty()) {
            return;
        }
        PsiManager psiManager = PsiManager.getInstance(project);
        DomManager domManager = DomManager.getDomManager(project);
        for (VirtualFile file : matchedFiles) {
            ProgressManager.checkCanceled();
            PsiFile psiFile = psiManager.findFile(file);
            if (!(psiFile instanceof XmlFile xmlFile)) {
                continue;
            }
            DomFileElement<Mapper> fileElement = domManager.getFileElement(xmlFile, Mapper.class);
            if (fileElement == null) {
                continue;
            }
            Mapper mapper = fileElement.getRootElement();
            if (!mapper.isValid()) {
                continue;
            }
            for (IdDomElement idDom : mapper.getDaoElements()) {
                if (methodName.equals(MapperUtils.getId(idDom)) && !processor.process(idDom)) {
                    return;
                }
            }
        }
    }

    /**
     * 收集当前接口自身（若存在对应 XML）及其已绑定 Mapper XML 的子类 namespace 集合。
     */
    @NotNull
    public Set<String> collectCandidateNamespaces(@NotNull PsiClass psiClass) {
        return collectCandidateNamespacesStatic(psiClass);
    }

    @NotNull
    private static Set<String> collectCandidateNamespacesStatic(@NotNull PsiClass psiClass) {
        Project project = psiClass.getProject();
        Set<String> namespaces = new LinkedHashSet<>(2);
        String selfNs = MapperNamespace.fromPsiClass(psiClass).getCanonicalName();
        if (!selfNs.isEmpty() && MybatisMapperXmlIndex.hasMapper(project, selfNs)) {
            namespaces.add(selfNs);
        }
        namespaces.addAll(getInheritorMapperNamespaces(psiClass));
        return namespaces;
    }

    /**
     * 按 PsiClass 缓存该接口及其子接口对应的全部 Mapper statement id 集合。
     * 一个接口内 N 个方法共享一次索引汇总，单方法判断降至 O(1) HashSet.contains。
     */
    @NotNull
    private static Set<String> getAllStatementIds(@NotNull PsiClass psiClass) {
        Project project = psiClass.getProject();
        if (DumbService.isDumb(project)) {
            return Collections.emptySet();
        }
        return CachedValuesManager.getManager(project).getCachedValue(psiClass, CLASS_STATEMENT_IDS_KEY, () -> {
            Project currentProject = psiClass.getProject();
            Set<String> namespaces = collectCandidateNamespacesStatic(psiClass);
            Set<String> statementIds = namespaces.isEmpty()
                ? Collections.emptySet()
                : MybatisMapperXmlIndex.getStatementIds(currentProject, namespaces);
            return CachedValueProvider.Result.create(
                statementIds,
                MybatisMapperXmlIndex.getModificationTracker(currentProject),
                jvmCodeModificationTracker(currentProject),
                ProjectRootManager.getInstance(currentProject)
            );
        }, false);
    }

    /**
     * 仅包含实际存在 Mapper XML 的子类 namespace 集合。
     * 使用 Java/Kotlin 语言级 + Mapper XML 索引级 tracker，避免任意文件击键导致继承搜索反复重跑。
     */
    @NotNull
    public static Set<String> getInheritorMapperNamespaces(@NotNull PsiClass psiClass) {
        Project project = psiClass.getProject();
        if (DumbService.isDumb(project)) {
            return Collections.emptySet();
        }
        return CachedValuesManager.getManager(project).getCachedValue(psiClass, INHERITOR_MAPPER_NAMESPACES_KEY, () -> {
            Project currentProject = psiClass.getProject();
            Set<String> result = new LinkedHashSet<>();
            ClassInheritorsSearch.search(psiClass).forEach(inheritor -> {
                ProgressManager.checkCanceled();
                String ns = MapperNamespace.fromPsiClass(inheritor).getCanonicalName();
                if (!ns.isEmpty() && MybatisMapperXmlIndex.hasMapper(currentProject, ns)) {
                    result.add(ns);
                }
                return true;
            });
            return CachedValueProvider.Result.create(
                result.isEmpty() ? Collections.emptySet() : Collections.unmodifiableSet(result),
                MybatisMapperXmlIndex.getModificationTracker(currentProject),
                jvmCodeModificationTracker(currentProject),
                ProjectRootManager.getInstance(currentProject)
            );
        }, false);
    }

    @NotNull
    public static ModificationTracker jvmCodeModificationTracker(@NotNull Project project) {
        return PsiModificationTracker.getInstance(project).forLanguages(
            lang -> lang.isKindOf(JavaLanguage.INSTANCE) || "kotlin".equalsIgnoreCase(lang.getID())
        );
    }

    private void recordSourceClassLink(@NotNull String canonicalNs, @NotNull PsiClass psiClass) {
        MapperQuickLinkCache quickCache = MapperQuickLinkCache.getInstance(project);
        if (quickCache == null) {
            return;
        }
        PsiFile containingFile = psiClass.getContainingFile();
        if (containingFile != null) {
            quickCache.recordSourceFile(canonicalNs, containingFile.getVirtualFile());
        }
    }


    /**
     * Process.
     *
     * @param clazz     the clazz
     * @param processor the processor
     */
    public void processClass(@NotNull PsiClass clazz, @NotNull Processor<Mapper> processor) {
        MapperNamespace targetNs = MapperNamespace.fromPsiClass(clazz);
        for (Mapper mapper : MapperUtils.findMappers(clazz.getProject(), targetNs)) {
            if (!processor.process(mapper)) {
                return;
            }
        }
    }


    /**
     * Find with find first processor optional.
     *
     * @param target the target
     * @return the optional
     */
    public Optional<Mapper> findWithFindFirstProcessor(@NotNull PsiClass target) {
        CommonProcessors.FindFirstProcessor<Mapper> processor = new CommonProcessors.FindFirstProcessor<>();
        processClass(target, processor);
        return Optional.ofNullable(processor.getFoundValue());
    }

    /**
     * Import clazz.
     *
     * @param file      the file
     * @param clazzName the clazz name
     */
    public void importClazz(PsiJavaFile file, String clazzName) {
        if (!JavaUtils.hasImportClazz(file, clazzName)) {
            Optional<PsiClass> clazz = JavaUtils.findClazz(project, clazzName);
            PsiImportList importList = file.getImportList();
            if (clazz.isPresent() && null != importList) {
                PsiElementFactory elementFactory = javaPsiFacade.getElementFactory();
                PsiImportStatement statement = elementFactory.createImportStatement(clazz.get());
                importList.add(statement);
                editorService.format(file, statement);
            }
        }
    }
}
