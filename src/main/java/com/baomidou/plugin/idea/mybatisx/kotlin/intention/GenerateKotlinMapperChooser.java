package com.baomidou.plugin.idea.mybatisx.kotlin.intention;

import com.baomidou.plugin.idea.mybatisx.util.StringUtils;
import com.intellij.psi.PsiElement;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.kotlin.psi.KtClass;

/**
 * Chooser for {@link GenerateKotlinMapperIntention}.
 */
public class GenerateKotlinMapperChooser extends KotlinFileIntentionChooser {

    /**
     * Singleton instance.
     */
    public static final KotlinFileIntentionChooser INSTANCE = new GenerateKotlinMapperChooser();

    @Override
    public boolean isAvailable(@NotNull PsiElement element) {
        if (element.getParent() instanceof KtClass ktClass) {
            return isTargetInterfaceWithoutXml(ktClass);
        }
        KtClass ktClass = PsiTreeUtil.getParentOfType(element, KtClass.class, false);
        if (ktClass != null && PsiTreeUtil.isAncestor(ktClass.getModifierList(), element, false)) {
            return isTargetInterfaceWithoutXml(ktClass);
        }
        return false;
    }

    private boolean isTargetInterfaceWithoutXml(@NotNull KtClass ktClass) {
        return ktClass.isInterface()
            && !ktClass.isLocal()
            && StringUtils.isNotBlank(ktClass.getName())
            && !isTargetPresentInXml(ktClass);
    }
}
