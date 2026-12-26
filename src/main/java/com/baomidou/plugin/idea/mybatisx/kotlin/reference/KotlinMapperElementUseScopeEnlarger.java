package com.baomidou.plugin.idea.mybatisx.kotlin.reference;

import com.baomidou.plugin.idea.mybatisx.index.MybatisMapperXmlIndex;
import com.baomidou.plugin.idea.mybatisx.kotlin.util.KotlinPsiUtils;
import com.baomidou.plugin.idea.mybatisx.service.JavaService;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.search.SearchScope;
import com.intellij.psi.search.UseScopeEnlarger;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.lexer.KtTokens;
import org.jetbrains.kotlin.psi.KtClass;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtParameter;
import org.jetbrains.kotlin.psi.KtProperty;

import java.util.List;
import java.util.Optional;

/**
 * Expands the IntelliJ use scope for Kotlin Mapper function {@link KtParameter}s and private/internal
 * Kotlin DTO/Entity properties so Find Usages and Ctrl+Click discover Mapper XML references.
 */
public class KotlinMapperElementUseScopeEnlarger extends UseScopeEnlarger {

    @Override
    public @Nullable SearchScope getAdditionalUseScope(@NotNull PsiElement element) {
        Project project = element.getProject();
        if (DumbService.isDumb(project)) {
            return null;
        }
        if (element instanceof KtParameter ktParameter) {
            if (ktParameter.hasValOrVar()) {
                if (!ktParameter.hasModifier(KtTokens.PRIVATE_KEYWORD)
                    && !ktParameter.hasModifier(KtTokens.INTERNAL_KEYWORD)) {
                    return null;
                }
                GlobalSearchScope scope = MybatisMapperXmlIndex.getAllMapperFilesScope(project);
                return GlobalSearchScope.EMPTY_SCOPE.equals(scope) ? null : scope;
            }
            KtNamedFunction ktFunction = PsiTreeUtil.getParentOfType(ktParameter, KtNamedFunction.class);
            if (ktFunction == null || !ktFunction.getValueParameters().contains(ktParameter)) {
                return null;
            }
            Optional<PsiMethod> psiMethod = KotlinPsiUtils.toPsiMethod(ktFunction);
            if (psiMethod.isEmpty()) {
                return null;
            }
            List<VirtualFile> files = JavaService.getInstance(project).findStatementFiles(psiMethod.get());
            return files.isEmpty() ? null : GlobalSearchScope.filesScope(project, files);
        }
        if (element instanceof KtProperty ktProperty) {
            if (!ktProperty.hasModifier(KtTokens.PRIVATE_KEYWORD)
                && !ktProperty.hasModifier(KtTokens.INTERNAL_KEYWORD)) {
                return null;
            }
            KtClass ktClass = PsiTreeUtil.getParentOfType(ktProperty, KtClass.class);
            if (ktClass == null || ktClass.isInterface() || ktClass.isAnnotation()) {
                return null;
            }
            GlobalSearchScope scope = MybatisMapperXmlIndex.getAllMapperFilesScope(project);
            return GlobalSearchScope.EMPTY_SCOPE.equals(scope) ? null : scope;
        }
        return null;
    }
}
