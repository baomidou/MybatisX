package com.baomidou.plugin.idea.mybatisx.kotlin.intention;

import com.baomidou.plugin.idea.mybatisx.annotation.Annotation;
import com.baomidou.plugin.idea.mybatisx.kotlin.util.KotlinPsiUtils;
import com.intellij.psi.PsiElement;
import com.intellij.psi.util.PsiTreeUtil;
import com.baomidou.plugin.idea.mybatisx.util.StringUtils;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.kotlin.psi.KtClass;
import org.jetbrains.kotlin.psi.KtNamedFunction;

/**
 * Chooser for {@link GenerateKotlinStatementIntention}.
 */
public class GenerateKotlinStatementChooser extends KotlinFileIntentionChooser {

    /**
     * Singleton instance.
     */
    public static final KotlinFileIntentionChooser INSTANCE = new GenerateKotlinStatementChooser();

    @Override
    public boolean isAvailable(@NotNull PsiElement element) {
        KtNamedFunction ktFunction = PsiTreeUtil.getParentOfType(element, KtNamedFunction.class, false);
        if (ktFunction == null
            || ktFunction.getValueParameterList() == null
            || StringUtils.isBlank(ktFunction.getName())
            || !KotlinPsiUtils.isAbstractInterfaceFunction(ktFunction)) {
            return false;
        }
        KtClass ktClass = PsiTreeUtil.getParentOfType(ktFunction, KtClass.class);
        return ktClass != null
            && ktClass.isInterface()
            && !KotlinPsiUtils.isAnyAnnotationPresent(ktFunction, Annotation.STATEMENT_SYMMETRIES)
            && isTargetPresentInXml(ktClass);
    }
}
