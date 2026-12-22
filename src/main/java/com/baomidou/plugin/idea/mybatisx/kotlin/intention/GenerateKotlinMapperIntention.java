package com.baomidou.plugin.idea.mybatisx.kotlin.intention;

import com.baomidou.plugin.idea.mybatisx.intention.GenerateMapperIntention;
import com.baomidou.plugin.idea.mybatisx.intention.GenericIntention;
import com.baomidou.plugin.idea.mybatisx.kotlin.util.KotlinPsiUtils;
import com.intellij.codeInsight.intention.preview.IntentionPreviewInfo;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.util.IncorrectOperationException;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.kotlin.psi.KtClass;
import org.jetbrains.kotlin.psi.KtFile;

/**
 * Intention action to generate a Mapper XML file for a Kotlin Mapper interface.
 */
public class GenerateKotlinMapperIntention extends GenericIntention {

    /**
     * Instantiates a new Generate kotlin mapper intention.
     */
    public GenerateKotlinMapperIntention() {
        super(GenerateKotlinMapperChooser.INSTANCE);
    }

    @NotNull
    @Override
    public String getText() {
        return "[MybatisX] Generate mapper of xml";
    }

    @Override
    public boolean startInWriteAction() {
        return false;
    }

    @Override
    public @NotNull IntentionPreviewInfo generatePreview(@NotNull Project project, @NotNull Editor editor, @NotNull PsiFile file) {
        return IntentionPreviewInfo.EMPTY;
    }

    @Override
    public void invoke(@NotNull final Project project, final Editor editor, PsiFile file) throws IncorrectOperationException {
        if (!(file instanceof KtFile)) {
            return;
        }
        PsiElement element = KotlinPsiUtils.findElementAtCaret(file, editor);
        if (element == null) {
            return;
        }
        KtClass ktClass = PsiTreeUtil.getParentOfType(element, KtClass.class, false);
        KotlinPsiUtils.toPsiClass(ktClass)
            .ifPresent(psiClass -> GenerateMapperIntention.invokeForClass(project, editor, psiClass));
    }
}
