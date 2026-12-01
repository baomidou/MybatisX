package com.baomidou.plugin.idea.mybatisx.kotlin.intention;

import com.baomidou.plugin.idea.mybatisx.annotation.Annotation;
import com.baomidou.plugin.idea.mybatisx.intention.GenericIntention;
import com.baomidou.plugin.idea.mybatisx.kotlin.util.KotlinPsiUtils;
import com.intellij.codeInsight.intention.preview.IntentionPreviewInfo;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.codeStyle.CodeStyleManager;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.util.IncorrectOperationException;
import com.baomidou.plugin.idea.mybatisx.util.StringUtils;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.kotlin.psi.KtAnnotationEntry;
import org.jetbrains.kotlin.psi.KtFile;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtParameter;
import org.jetbrains.kotlin.psi.KtPsiFactory;

/**
 * Intention action to generate {@code @Param} annotations for Kotlin Mapper function parameters.
 */
public class GenerateKotlinParamAnnotationIntention extends GenericIntention {

    /**
     * Instantiates a new Generate kotlin param annotation intention.
     */
    public GenerateKotlinParamAnnotationIntention() {
        super(GenerateKotlinParamChooser.INSTANCE);
    }

    @NotNull
    @Override
    public String getText() {
        return "[MybatisX] Generate @Param";
    }

    @Override
    public @NotNull IntentionPreviewInfo generatePreview(@NotNull Project project, @NotNull Editor editor, @NotNull PsiFile file) {
        return IntentionPreviewInfo.EMPTY;
    }

    @Override
    public void invoke(@NotNull Project project, Editor editor, PsiFile file) throws IncorrectOperationException {
        if (!(file instanceof KtFile ktFile)) {
            return;
        }
        PsiElement element = KotlinPsiUtils.findElementAtCaret(file, editor);
        if (element == null) {
            return;
        }
        KtNamedFunction ktFunction = PsiTreeUtil.getParentOfType(element, KtNamedFunction.class, false);
        if (ktFunction == null) {
            return;
        }
        KtParameter parameter = PsiTreeUtil.getParentOfType(element, KtParameter.class, false);
        KtPsiFactory psiFactory = new KtPsiFactory(project);
        KotlinPsiUtils.addImport(ktFile, Annotation.PARAM.getQualifiedName());

        if (parameter != null && PsiTreeUtil.isAncestor(ktFunction, parameter, true)) {
            if (addParamAnnotation(psiFactory, parameter)) {
                CodeStyleManager.getInstance(project).reformat(parameter);
            }
        } else {
            boolean modified = false;
            for (KtParameter valueParameter : ktFunction.getValueParameters()) {
                if (addParamAnnotation(psiFactory, valueParameter)) {
                    modified = true;
                }
            }
            if (modified) {
                CodeStyleManager.getInstance(project).reformat(ktFunction);
            }
        }
    }

    private boolean addParamAnnotation(@NotNull KtPsiFactory psiFactory, @NotNull KtParameter parameter) {
        if (KotlinPsiUtils.isAnnotationPresent(parameter, Annotation.PARAM)) {
            return false;
        }
        String paramName = parameter.getName();
        if (StringUtils.isBlank(paramName)) {
            return false;
        }
        KtAnnotationEntry entry = psiFactory.createAnnotationEntry("@Param(\"" + paramName + "\")");
        parameter.addAnnotationEntry(entry);
        return true;
    }
}
