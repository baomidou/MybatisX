package com.baomidou.plugin.idea.mybatisx.kotlin.intention;

import com.baomidou.plugin.idea.mybatisx.intention.GenericIntention;
import com.baomidou.plugin.idea.mybatisx.kotlin.util.KotlinPsiUtils;
import com.baomidou.plugin.idea.mybatisx.setting.config.AbstractStatementGenerator;
import com.intellij.codeInsight.intention.preview.IntentionPreviewInfo;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.util.IncorrectOperationException;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.kotlin.psi.KtNamedFunction;

/**
 * Intention action to generate a MyBatis XML statement for an existing Kotlin Mapper method.
 */
public class GenerateKotlinStatementIntention extends GenericIntention {

    /**
     * Instantiates a new Generate kotlin statement intention.
     */
    public GenerateKotlinStatementIntention() {
        super(GenerateKotlinStatementChooser.INSTANCE);
    }

    @NotNull
    @Override
    public String getText() {
        return "[MybatisX] Generate new statement";
    }

    @Override
    public @NotNull IntentionPreviewInfo generatePreview(@NotNull Project project, @NotNull Editor editor, @NotNull PsiFile file) {
        return IntentionPreviewInfo.EMPTY;
    }

    @Override
    public void invoke(@NotNull Project project, Editor editor, PsiFile file) throws IncorrectOperationException {
        PsiElement element = KotlinPsiUtils.findElementAtCaret(file, editor);
        if (element == null) {
            return;
        }
        KtNamedFunction ktFunction = PsiTreeUtil.getParentOfType(element, KtNamedFunction.class, false);
        KotlinPsiUtils.toPsiMethod(ktFunction)
            .ifPresent(psiMethod -> AbstractStatementGenerator.applyGenerate(psiMethod, project));
    }
}
