package com.baomidou.plugin.idea.mybatisx.service;

import com.baomidou.plugin.idea.mybatisx.dom.model.IdDomElement;
import com.baomidou.plugin.idea.mybatisx.dom.model.Mapper;
import com.baomidou.plugin.idea.mybatisx.index.MapperQuickLinkCache;
import com.baomidou.plugin.idea.mybatisx.index.MybatisMapperXmlIndex;
import com.baomidou.plugin.idea.mybatisx.kotlin.util.KotlinPsiUtils;
import com.baomidou.plugin.idea.mybatisx.model.MapperNamespace;
import com.baomidou.plugin.idea.mybatisx.util.MapperUtils;
import com.baomidou.plugin.idea.mybatisx.util.StringUtils;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ProjectRootManager;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import com.intellij.psi.util.CachedValue;
import com.intellij.psi.util.CachedValueProvider;
import com.intellij.psi.util.CachedValuesManager;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlTag;
import com.intellij.util.CommonProcessors;
import com.intellij.util.Processor;
import com.intellij.util.xml.DomFileElement;
import com.intellij.util.xml.DomManager;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.name.FqName;
import org.jetbrains.kotlin.psi.KtClass;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtPsiUtil;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public class KotlinService {

    private static final Key<CachedValue<Set<String>>> KT_CLASS_STATEMENT_IDS_KEY =
        Key.create("mybatisx.ktClassStatementIds");

    public static KotlinService getInstance(@NotNull Project project) {
        return project.getService(KotlinService.class);
    }

    /**
     * O(1) 判断 Kotlin Mapper 接口是否存在对应的 Mapper XML（零 XML 解析）。
     */
    public boolean hasMapperXml(@NotNull KtClass clazz) {
        Project project = clazz.getProject();
        if (DumbService.isDumb(project) || !clazz.isInterface()) {
            return false;
        }
        String canonicalNs = resolveCanonicalNamespace(clazz);
        if (canonicalNs.isEmpty()) {
            return false;
        }
        boolean found = MybatisMapperXmlIndex.hasMapper(project, canonicalNs);
        if (found) {
            recordSourceFileLink(project, canonicalNs, clazz);
        }
        return found;
    }

    /**
     * O(1) 判断 Kotlin Mapper 方法是否存在对应 XML 语句（按 KtClass 级缓存，零 XML 解析）。
     */
    public boolean hasStatement(@NotNull KtNamedFunction ktMethod) {
        Project project = ktMethod.getProject();
        if (DumbService.isDumb(project)) {
            return false;
        }
        KtClass parentClass = PsiTreeUtil.getParentOfType(ktMethod, KtClass.class);
        String methodName = ktMethod.getName();
        if (parentClass == null || !parentClass.isInterface() || StringUtils.isBlank(methodName)) {
            return false;
        }
        return getAllStatementIds(parentClass).contains(methodName);
    }

    /**
     * 按需解析 Kotlin 接口对应的 {@code <mapper>} XML 标签列表（供延迟跳转使用）。
     */
    @NotNull
    public List<XmlTag> findMapperXmlTags(@NotNull KtClass clazz) {
        Project project = clazz.getProject();
        if (DumbService.isDumb(project) || !clazz.isValid() || !clazz.isInterface()) {
            return Collections.emptyList();
        }
        String canonicalNs = resolveCanonicalNamespace(clazz);
        if (canonicalNs.isEmpty()) {
            return Collections.emptyList();
        }
        recordSourceFileLink(project, canonicalNs, clazz);
        return MybatisMapperXmlIndex.findMapperXmlTags(project, canonicalNs);
    }

    /**
     * 按需解析 Kotlin 方法对应的语句 XML 标签列表（供延迟跳转使用）。
     */
    @NotNull
    public List<XmlTag> findStatementXmlTags(@NotNull KtNamedFunction ktMethod) {
        Project project = ktMethod.getProject();
        if (DumbService.isDumb(project) || !ktMethod.isValid()) {
            return Collections.emptyList();
        }
        KtClass parentClass = PsiTreeUtil.getParentOfType(ktMethod, KtClass.class);
        String methodName = ktMethod.getName();
        if (parentClass == null || !parentClass.isValid() || !parentClass.isInterface() || StringUtils.isBlank(methodName)) {
            return Collections.emptyList();
        }
        Set<String> namespaces = collectCandidateNamespaces(parentClass);
        if (namespaces.isEmpty()) {
            return Collections.emptyList();
        }
        String selfNs = resolveCanonicalNamespace(parentClass);
        if (!selfNs.isEmpty()) {
            recordSourceFileLink(project, selfNs, parentClass);
        }
        return MybatisMapperXmlIndex.findStatementXmlTags(project, namespaces, methodName);
    }

    /**
     * Process Kotlin Class
     *
     * @param clazz     the ktclass
     * @param processor the processor
     */
    public void processKotlinClass(@NotNull KtClass clazz, @NotNull Processor<Mapper> processor) {
        Project project = clazz.getProject();
        if (DumbService.isDumb(project)) {
            return;
        }
        String ns = resolveClassFqn(clazz);
        if (StringUtils.isBlank(ns)) {
            return;
        }
        MapperNamespace targetNs = MapperNamespace.of(ns);
        for (Mapper mapper : MapperUtils.findMappers(project, targetNs)) {
            if (!processor.process(mapper)) {
                return;
            }
        }
    }

    /**
     * Find first Mapper XML associated with the Kotlin class.
     *
     * @param target the Kotlin mapper class
     * @return optional mapper
     */
    public Optional<Mapper> findWithFindFirstProcessor(@NotNull KtClass target) {
        CommonProcessors.FindFirstProcessor<Mapper> processor = new CommonProcessors.FindFirstProcessor<>();
        processKotlinClass(target, processor);
        return Optional.ofNullable(processor.getFoundValue());
    }

    /**
     * process KtNamedFunction
     *
     * @param ktMethod  the kotlin method
     * @param processor the processor
     */
    public void processKotlinMethod(@NotNull KtNamedFunction ktMethod, @NotNull Processor<IdDomElement> processor) {
        Project project = ktMethod.getProject();
        if (DumbService.isDumb(project)) {
            return;
        }
        KtClass parentClass = PsiTreeUtil.getParentOfType(ktMethod, KtClass.class);
        if (parentClass == null || !parentClass.isInterface()) {
            return;
        }
        String methodName = ktMethod.getName();
        if (StringUtils.isBlank(methodName)) {
            return;
        }
        Set<String> namespaces = collectCandidateNamespaces(parentClass);
        if (namespaces.isEmpty()) {
            return;
        }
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

    @NotNull
    private static Set<String> getAllStatementIds(@NotNull KtClass parentClass) {
        Project project = parentClass.getProject();
        if (DumbService.isDumb(project)) {
            return Collections.emptySet();
        }
        return CachedValuesManager.getManager(project).getCachedValue(parentClass, KT_CLASS_STATEMENT_IDS_KEY, () -> {
            Project currentProject = parentClass.getProject();
            Set<String> namespaces = collectCandidateNamespaces(parentClass);
            Set<String> statementIds = namespaces.isEmpty()
                ? Collections.emptySet()
                : MybatisMapperXmlIndex.getStatementIds(currentProject, namespaces);
            return CachedValueProvider.Result.create(
                statementIds,
                MybatisMapperXmlIndex.getModificationTracker(currentProject),
                JavaService.jvmCodeModificationTracker(currentProject),
                ProjectRootManager.getInstance(currentProject)
            );
        }, false);
    }

    @NotNull
    private static Set<String> collectCandidateNamespaces(@NotNull KtClass parentClass) {
        Project project = parentClass.getProject();
        Set<String> namespaces = new LinkedHashSet<>(2);
        String parentNs = resolveCanonicalNamespace(parentClass);
        if (!parentNs.isEmpty() && MybatisMapperXmlIndex.hasMapper(project, parentNs)) {
            namespaces.add(parentNs);
        }
        Optional<PsiClass> psiClassOpt = KotlinPsiUtils.toPsiClass(parentClass);
        psiClassOpt.ifPresent(psiClass -> namespaces.addAll(JavaService.getInheritorMapperNamespaces(psiClass)));
        return namespaces;
    }

    @NotNull
    public static String resolveCanonicalNamespace(@NotNull KtClass clazz) {
        String fqn = resolveClassFqn(clazz);
        return StringUtils.isBlank(fqn) ? "" : MapperNamespace.of(fqn).getCanonicalName();
    }

    @Nullable
    private static String resolveClassFqn(@NotNull KtClass clazz) {
        FqName fqName = clazz.getFqName();
        if (fqName != null) {
            return fqName.asString();
        }
        String name = clazz.getName();
        if (StringUtils.isBlank(name)) {
            return null;
        }
        String packageName = KtPsiUtil.getPackageName(clazz);
        return StringUtils.isBlank(packageName) ? name : packageName + "." + name;
    }

    private static void recordSourceFileLink(@NotNull Project project, @NotNull String canonicalNs, @NotNull KtClass clazz) {
        MapperQuickLinkCache quickCache = MapperQuickLinkCache.getInstance(project);
        if (quickCache == null) {
            return;
        }
        PsiFile containingFile = clazz.getContainingFile();
        if (containingFile != null) {
            quickCache.recordSourceFile(canonicalNs, containingFile.getVirtualFile());
        }
    }
}
