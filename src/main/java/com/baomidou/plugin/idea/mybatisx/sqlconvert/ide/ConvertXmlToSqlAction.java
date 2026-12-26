package com.baomidou.plugin.idea.mybatisx.sqlconvert.ide;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlStatementSource;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.ui.ConvertXmlToSqlDialog;
import com.intellij.lang.injection.InjectedLanguageManager;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiFile;
import com.intellij.psi.SmartPsiElementPointer;
import com.intellij.psi.impl.source.tree.injected.InjectedLanguageEditorUtil;
import com.intellij.psi.xml.XmlTag;
import com.intellij.util.concurrency.AppExecutorUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Editor context-menu and Code-menu action to convert the enclosing MyBatis XML tag
 * ({@code <select>}, {@code <insert>}, {@code <update>}, {@code <delete>}, {@code <sql>})
 * into executable SQL in an interactive dialog.
 */
public class ConvertXmlToSqlAction extends AnAction implements DumbAware {

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.BGT;
    }

    @Override
    public void update(@NotNull AnActionEvent e) {
        e.getPresentation().setText(MybatisXBundle.message("action.mybatisx.convertXmlToSql.text"));
        e.getPresentation().setDescription(MybatisXBundle.message("action.mybatisx.convertXmlToSql.description"));
        Project project = e.getProject();
        Editor rawEditor = e.getData(CommonDataKeys.EDITOR);
        if (project == null || rawEditor == null) {
            e.getPresentation().setEnabledAndVisible(false);
            return;
        }
        XmlTag tag = resolveTargetTag(project, rawEditor, e.getData(CommonDataKeys.PSI_FILE));
        e.getPresentation().setEnabledAndVisible(tag != null);
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent e) {
        Project project = e.getProject();
        Editor rawEditor = e.getData(CommonDataKeys.EDITOR);
        if (project == null || rawEditor == null) {
            return;
        }
        Editor topEditor = InjectedLanguageEditorUtil.getTopLevelEditor(rawEditor);
        PsiDocumentManager docManager = PsiDocumentManager.getInstance(project);
        if (docManager.isUncommited(topEditor.getDocument())) {
            docManager.commitDocument(topEditor.getDocument());
        }
        PsiFile topFile = docManager.getPsiFile(topEditor.getDocument());
        if (topFile == null) {
            return;
        }
        XmlTag tag = PsiXmlStatementExtractor.findEnclosingStatementTag(topFile, topEditor.getCaretModel().getOffset());
        if (tag == null) {
            return;
        }
        SqlStatementSource source = PsiXmlStatementExtractor.extract(project, tag);
        new ConvertXmlToSqlDialog(project, source, topFile.getVirtualFile()).show();
    }

    /**
     * Asynchronously extracts the statement pointed to by {@code tagPointer} off the EDT
     * and opens the interactive XML-to-SQL dialog on the UI thread.
     */
    public static void openConvertDialog(@NotNull Project project,
                                         @NotNull SmartPsiElementPointer<XmlTag> tagPointer) {
        if (project.isDisposed()) {
            return;
        }
        ReadAction.nonBlocking(() -> extractStatementTarget(project, tagPointer))
            .expireWith(project)
            .finishOnUiThread(ModalityState.defaultModalityState(), target -> {
                if (target != null && !project.isDisposed()) {
                    new ConvertXmlToSqlDialog(project, target.source(), target.virtualFile()).show();
                }
            })
            .submit(AppExecutorUtil.getAppExecutorService());
    }

    private static @Nullable StatementTarget extractStatementTarget(@NotNull Project project,
                                                                    @NotNull SmartPsiElementPointer<XmlTag> tagPointer) {
        if (project.isDisposed()) {
            return null;
        }
        XmlTag tag = tagPointer.getElement();
        if (tag == null || !tag.isValid()) {
            return null;
        }
        PsiFile containingFile = tag.getContainingFile();
        VirtualFile virtualFile = containingFile != null ? containingFile.getVirtualFile() : null;
        SqlStatementSource source = PsiXmlStatementExtractor.extract(project, tag);
        return new StatementTarget(source, virtualFile);
    }

    private record StatementTarget(@NotNull SqlStatementSource source, @Nullable VirtualFile virtualFile) {
    }

    static @Nullable XmlTag resolveTargetTag(@NotNull Project project,
                                             @NotNull Editor rawEditor,
                                             @Nullable PsiFile eventFile) {
        Editor topEditor = InjectedLanguageEditorUtil.getTopLevelEditor(rawEditor);
        PsiFile topFile = null;
        if (eventFile != null) {
            topFile = InjectedLanguageManager.getInstance(project).getTopLevelFile(eventFile);
        }
        if (topFile == null) {
            topFile = PsiDocumentManager.getInstance(project).getPsiFile(topEditor.getDocument());
        }
        if (topFile == null) {
            return null;
        }
        return PsiXmlStatementExtractor.findEnclosingStatementTag(topFile, topEditor.getCaretModel().getOffset());
    }
}
