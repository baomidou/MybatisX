package com.baomidou.plugin.idea.mybatisx.kotlin.service;

import com.baomidou.plugin.idea.mybatisx.kotlin.util.KotlinPsiUtils;
import com.baomidou.plugin.idea.mybatisx.service.KotlinClassResolver;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.IndexNotReadyException;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiClass;
import com.intellij.psi.search.GlobalSearchScope;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.kotlin.idea.stubindex.KotlinFullClassNameIndex;
import org.jetbrains.kotlin.psi.KtClassOrObject;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Resolves Kotlin classes/interfaces by FQN via Kotlin stub index and converts them to {@link PsiClass}.
 */
public class KotlinClassResolverImpl implements KotlinClassResolver {

    private final Project project;

    public KotlinClassResolverImpl(@NotNull Project project) {
        this.project = project;
    }

    @Override
    public Optional<PsiClass> findClass(@NotNull String qualifiedName) {
        PsiClass[] classes = findClasses(qualifiedName);
        return classes.length > 0 ? Optional.of(classes[0]) : Optional.empty();
    }

    @Override
    public PsiClass @NotNull [] findClasses(@NotNull String qualifiedName) {
        if (DumbService.isDumb(project)) {
            return PsiClass.EMPTY_ARRAY;
        }
        Collection<KtClassOrObject> ktClasses;
        try {
            ktClasses = KotlinFullClassNameIndex.INSTANCE.get(
                qualifiedName,
                project,
                GlobalSearchScope.allScope(project)
            );
        } catch (IndexNotReadyException e) {
            return PsiClass.EMPTY_ARRAY;
        }
        if (ktClasses.isEmpty()) {
            return PsiClass.EMPTY_ARRAY;
        }
        List<PsiClass> result = new ArrayList<>(ktClasses.size());
        for (KtClassOrObject ktClassOrObject : ktClasses) {
            if (ktClassOrObject instanceof org.jetbrains.kotlin.psi.KtClass ktClass) {
                KotlinPsiUtils.toPsiClass(ktClass).ifPresent(result::add);
            }
        }
        return result.toArray(PsiClass.EMPTY_ARRAY);
    }
}
