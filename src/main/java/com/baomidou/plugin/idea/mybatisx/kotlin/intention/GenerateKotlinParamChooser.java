package com.baomidou.plugin.idea.mybatisx.kotlin.intention;

import com.baomidou.plugin.idea.mybatisx.annotation.Annotation;
import com.baomidou.plugin.idea.mybatisx.kotlin.util.KotlinPsiUtils;
import com.intellij.psi.PsiElement;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtParameter;

/**
 * Chooser for {@link GenerateKotlinParamAnnotationIntention}.
 */
public class GenerateKotlinParamChooser extends KotlinFileIntentionChooser {

    /**
     * Singleton instance.
     */
    public static final KotlinFileIntentionChooser INSTANCE = new GenerateKotlinParamChooser();

    @Override
    public boolean isAvailable(@NotNull PsiElement element) {
        KtNamedFunction ktFunction = PsiTreeUtil.getParentOfType(element, KtNamedFunction.class, false);
        if (ktFunction == null
            || ktFunction.getValueParameterList() == null
            || ktFunction.getValueParameters().isEmpty()
            || !KotlinPsiUtils.isAbstractInterfaceFunction(ktFunction)) {
            return false;
        }
        KtParameter parameter = PsiTreeUtil.getParentOfType(element, KtParameter.class, false);
        if (parameter != null && PsiTreeUtil.isAncestor(ktFunction, parameter, true)) {
            return !KotlinPsiUtils.isAnnotationPresent(parameter, Annotation.PARAM);
        }
        return !KotlinPsiUtils.isAllParametersWithAnnotation(ktFunction, Annotation.PARAM);
    }
}
