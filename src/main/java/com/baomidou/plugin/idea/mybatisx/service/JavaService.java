package com.baomidou.plugin.idea.mybatisx.service;

import com.baomidou.plugin.idea.mybatisx.dom.model.IdDomElement;
import com.baomidou.plugin.idea.mybatisx.dom.model.Mapper;
import com.baomidou.plugin.idea.mybatisx.util.JavaUtils;
import com.baomidou.plugin.idea.mybatisx.model.MapperNamespace;
import com.baomidou.plugin.idea.mybatisx.util.MapperUtils;
import com.intellij.openapi.project.Project;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiElementFactory;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiImportList;
import com.intellij.psi.PsiImportStatement;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiType;
import com.intellij.psi.impl.source.PsiClassReferenceType;
import com.intellij.psi.search.searches.ClassInheritorsSearch;
import com.intellij.psi.util.CachedValueProvider;
import com.intellij.psi.util.CachedValuesManager;
import com.intellij.psi.util.PsiModificationTracker;
import com.intellij.util.CommonProcessors;
import com.intellij.util.Processor;
import com.intellij.util.xml.DomElement;
import org.jetbrains.annotations.NotNull;

import java.io.Serial;
import java.io.Serializable;
import java.util.Collections;
import java.util.LinkedHashSet;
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
     * Process.
     *
     * @param psiMethod the psi method
     * @param processor the processor
     */
    public void processMethod(@NotNull PsiMethod psiMethod, @NotNull Processor<IdDomElement> processor) {
        PsiClass psiClass = psiMethod.getContainingClass();
        if (null == psiClass) {
            return;
        }
        // 只在当前类及其子类对应 namespace 的 Mapper 中查找，避免遍历全项目所有语句
        Set<MapperNamespace> namespaces = new LinkedHashSet<>();
        namespaces.add(MapperNamespace.fromPsiClass(psiClass));
        namespaces.addAll(getInheritorNamespaces(psiClass));

        String methodName = psiMethod.getName();
        for (MapperNamespace namespace : namespaces) {
            for (Mapper mapper : MapperUtils.findMappers(project, namespace)) {
                for (IdDomElement idDom : mapper.getDaoElements()) {
                    if (methodName.equals(MapperUtils.getId(idDom)) && !processor.process(idDom)) {
                        return;
                    }
                }
            }
        }
    }

    /**
     * 子类 namespace 集合，按 PsiClass 缓存，Java 结构变化时自动失效（避免每个方法都执行一次继承搜索）
     */
    @NotNull
    private static Set<MapperNamespace> getInheritorNamespaces(@NotNull PsiClass psiClass) {
        return CachedValuesManager.getCachedValue(psiClass, () -> {
            Set<MapperNamespace> result = new LinkedHashSet<>();
            for (PsiClass inheritor : ClassInheritorsSearch.search(psiClass).findAll()) {
                result.add(MapperNamespace.fromPsiClass(inheritor));
            }
            return CachedValueProvider.Result.create(Collections.unmodifiableSet(result),
                PsiModificationTracker.MODIFICATION_COUNT);
        });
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
