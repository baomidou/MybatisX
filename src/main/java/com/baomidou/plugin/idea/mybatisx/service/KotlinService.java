package com.baomidou.plugin.idea.mybatisx.service;

import com.baomidou.plugin.idea.mybatisx.dom.model.IdDomElement;
import com.baomidou.plugin.idea.mybatisx.dom.model.Mapper;
import com.baomidou.plugin.idea.mybatisx.kotlin.util.KotlinPsiUtils;
import com.baomidou.plugin.idea.mybatisx.model.MapperNamespace;
import com.baomidou.plugin.idea.mybatisx.model.MapperStatementId;
import com.baomidou.plugin.idea.mybatisx.util.MapperUtils;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiClass;
import com.intellij.psi.search.searches.ClassInheritorsSearch;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.util.CommonProcessors;
import com.intellij.util.Processor;
import com.intellij.util.Query;
import org.apache.commons.lang3.StringUtils;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.kotlin.name.FqName;
import org.jetbrains.kotlin.psi.KtClass;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtPsiUtil;

import java.util.Collection;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

public class KotlinService {

    public static KotlinService getInstance(@NotNull Project project) {
        return project.getService(KotlinService.class);
    }

    /**
     * Process Kotlin Class
     *
     * @param clazz     the ktclass
     * @param processor the processor
     */
    public void processKotlinClass(@NotNull KtClass clazz, @NotNull Processor<Mapper> processor) {
        String ns = resolveClassFqn(clazz);
        if (StringUtils.isBlank(ns)) {
            return;
        }
        MapperNamespace targetNs = MapperNamespace.of(ns);
        for (Mapper mapper : MapperUtils.findMappers(clazz.getProject())) {
            if (MapperUtils.getNamespace(mapper).equals(targetNs)) {
                processor.process(mapper);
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
        KtClass parentClass = PsiTreeUtil.getParentOfType(ktMethod, KtClass.class);
        if (parentClass == null || !parentClass.isInterface()) {
            return;
        }
        String parentNs = resolveClassFqn(parentClass);
        String methodName = ktMethod.getName();
        if (StringUtils.isBlank(parentNs) || StringUtils.isBlank(methodName)) {
            return;
        }

        Set<MapperStatementId> ids = new HashSet<>();
        ids.add(MapperStatementId.of(MapperNamespace.of(parentNs), methodName));

        Optional<PsiClass> psiClassOpt = KotlinPsiUtils.toPsiClass(parentClass);
        if (psiClassOpt.isPresent()) {
            Query<PsiClass> search = ClassInheritorsSearch.search(psiClassOpt.get());
            for (PsiClass subClass : search.findAll()) {
                ids.add(MapperStatementId.of(MapperNamespace.fromPsiClass(subClass), methodName));
            }
        }

        Collection<Mapper> mappers = MapperUtils.findMappers(ktMethod.getProject());
        mappers.stream()
            .flatMap(mapper -> mapper.getDaoElements().stream())
            .filter(idDom -> ids.contains(MapperUtils.getIdSignature(idDom)))
            .forEach(processor::process);
    }

    private String resolveClassFqn(@NotNull KtClass clazz) {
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
}
