package com.baomidou.plugin.idea.mybatisx.sqlconvert.ide;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlStatementSource;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.ui.ConvertXmlToSqlDialog;
import com.intellij.codeInsight.intention.IntentionAction;
import com.intellij.codeInsight.intention.preview.IntentionPreviewInfo;
import com.intellij.lang.injection.InjectedLanguageManager;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiFile;
import com.intellij.psi.impl.source.tree.injected.InjectedLanguageEditorUtil;
import com.intellij.psi.xml.XmlTag;
import com.intellij.util.IncorrectOperationException;
import org.jetbrains.annotations.NotNull;

/**
 * Alt+Enter lightbulb intention available on MyBatis Mapper XML statement tags
 * ({@code <select>}, {@code <insert>}, {@code <update>}, {@code <delete>}, {@code <sql>})
 * to open the interactive XML-to-SQL conversion and execution dialog.
 */
public class ConvertXmlToSqlIntention implements IntentionAction, DumbAware {

    private volatile boolean nonXmlTarget = false;

    @Override
    public @NotNull String getText() {
        return MybatisXBundle.message(
            nonXmlTarget ? "intention.mybatisx.runCallerSql.text" : "intention.mybatisx.convertXmlToSql.text"
        );
    }

    @Override
    public @NotNull String getFamilyName() {
        return MybatisXBundle.message("intention.mybatisx.convertXmlToSql.familyName");
    }

    @Override
    public boolean isAvailable(@NotNull Project project, Editor editor, PsiFile file) {
        if (editor == null || file == null) {
            nonXmlTarget = false;
            return false;
        }
        ConvertXmlToSqlAction.ResolvedTarget target = ConvertXmlToSqlAction.resolveTarget(project, editor, file);
        nonXmlTarget = target != null && target.xmlTag() == null;
        return target != null;
    }

    @Override
    public void invoke(@NotNull Project project, Editor editor, PsiFile file) throws IncorrectOperationException {
        if (editor == null || file == null) {
            return;
        }
        Editor topEditor = InjectedLanguageEditorUtil.getTopLevelEditor(editor);
        PsiDocumentManager docManager = PsiDocumentManager.getInstance(project);
        if (docManager.isUncommited(topEditor.getDocument())) {
            docManager.commitDocument(topEditor.getDocument());
        }
        PsiFile topFile = InjectedLanguageManager.getInstance(project).getTopLevelFile(file);
        if (topFile == null) {
            topFile = docManager.getPsiFile(topEditor.getDocument());
        }
        if (topFile == null) {
            return;
        }
        ConvertXmlToSqlAction.openTargetAtOffset(project, topFile, topEditor.getCaretModel().getOffset());
    }

    @Override
    public boolean startInWriteAction() {
        return false;
    }

    @Override
    public @NotNull IntentionPreviewInfo generatePreview(@NotNull Project project, @NotNull Editor editor, @NotNull PsiFile file) {
        return IntentionPreviewInfo.EMPTY;
    }
}
