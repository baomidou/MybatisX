package com.baomidou.plugin.idea.mybatisx.kotlin.reference;

import com.baomidou.plugin.idea.mybatisx.annotation.Annotation;
import com.baomidou.plugin.idea.mybatisx.kotlin.util.KotlinPsiUtils;
import com.baomidou.plugin.idea.mybatisx.reference.MapperParamGotoDeclarationHandler;
import com.intellij.codeInsight.navigation.actions.GotoDeclarationHandler;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.DumbService;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.psi.KtAnnotationEntry;
import org.jetbrains.kotlin.psi.KtParameter;
import org.jetbrains.kotlin.psi.KtStringTemplateExpression;

/**
 * Enables direct Ctrl+Click / Ctrl+B navigation from the string literal inside {@code @Param("...")}
 * on a Kotlin Mapper function parameter to all matching usages in Mapper XML and annotations.
 */
public class KotlinMapperParamGotoDeclarationHandler implements GotoDeclarationHandler {

    @Override
    public PsiElement @Nullable [] getGotoDeclarationTargets(@Nullable PsiElement sourceElement, int offset, Editor editor) {
        if (sourceElement == null || DumbService.isDumb(sourceElement.getProject())) {
            return null;
        }
        PsiParameter psiParameter = findParameterFromKotlinParamLiteral(sourceElement);
        if (psiParameter == null) {
            return null;
        }
        return MapperParamGotoDeclarationHandler.buildNavigationTargets(psiParameter);
    }

    private static @Nullable PsiParameter findParameterFromKotlinParamLiteral(@NotNull PsiElement sourceElement) {
        KtStringTemplateExpression stringExpr =
            PsiTreeUtil.getParentOfType(sourceElement, KtStringTemplateExpression.class, false);
        if (stringExpr == null) {
            return null;
        }
        KtAnnotationEntry annotationEntry = PsiTreeUtil.getParentOfType(stringExpr, KtAnnotationEntry.class);
        if (annotationEntry == null || !isParamAnnotationEntry(annotationEntry)) {
            return null;
        }
        KtParameter ktParameter = PsiTreeUtil.getParentOfType(annotationEntry, KtParameter.class);
        if (ktParameter == null || !KotlinPsiUtils.isAnnotationPresent(ktParameter, Annotation.PARAM)) {
            return null;
        }
        return KotlinMapperParameterReferenceSearch.resolvePsiParameter(ktParameter);
    }

    private static boolean isParamAnnotationEntry(@NotNull KtAnnotationEntry entry) {
        if (entry.getShortName() != null && "Param".equals(entry.getShortName().asString())) {
            return true;
        }
        return entry.getTypeReference() != null
            && Annotation.PARAM.getQualifiedName().equals(entry.getTypeReference().getText().trim());
    }
}
