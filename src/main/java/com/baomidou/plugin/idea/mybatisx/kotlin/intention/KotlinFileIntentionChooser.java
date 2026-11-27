package com.baomidou.plugin.idea.mybatisx.kotlin.intention;

import com.baomidou.plugin.idea.mybatisx.dom.model.Mapper;
import com.baomidou.plugin.idea.mybatisx.intention.IntentionChooser;
import com.baomidou.plugin.idea.mybatisx.kotlin.util.KotlinPsiUtils;
import com.baomidou.plugin.idea.mybatisx.service.KotlinService;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.kotlin.psi.KtClass;
import org.jetbrains.kotlin.psi.KtFile;

import java.util.Optional;

/**
 * Base intention chooser for Kotlin mapper interfaces.
 */
public abstract class KotlinFileIntentionChooser implements IntentionChooser {

    @Override
    public boolean isAvailable(@NotNull Project project, Editor editor, PsiFile file) {
        if (!(file instanceof KtFile)) {
            return false;
        }
        PsiElement element = KotlinPsiUtils.findElementAtCaret(file, editor);
        return element != null
            && KotlinPsiUtils.isElementWithinKotlinInterface(element)
            && isAvailable(element);
    }

    /**
     * Check whether the intention is available at the resolved Kotlin PSI element.
     *
     * @param element the resolved PSI element
     * @return true if available
     */
    public abstract boolean isAvailable(@NotNull PsiElement element);

    /**
     * Check whether the Kotlin mapper interface has a linked Mapper XML file.
     *
     * @param ktClass the Kotlin mapper interface
     * @return true if a matching Mapper XML exists
     */
    public boolean isTargetPresentInXml(@NotNull KtClass ktClass) {
        Optional<Mapper> mapper = KotlinService.getInstance(ktClass.getProject()).findWithFindFirstProcessor(ktClass);
        return mapper.isPresent();
    }
}
