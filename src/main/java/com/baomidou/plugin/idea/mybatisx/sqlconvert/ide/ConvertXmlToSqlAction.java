package com.baomidou.plugin.idea.mybatisx.sqlconvert.ide;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.CallerSqlExtractor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.MapperMethodSqlExtractor;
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
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.SmartPointerManager;
import com.intellij.psi.SmartPsiElementPointer;
import com.intellij.psi.impl.source.tree.injected.InjectedLanguageEditorUtil;
import com.intellij.psi.xml.XmlTag;
import com.intellij.util.concurrency.AppExecutorUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Editor context-menu and Code-menu action to convert the enclosing MyBatis XML tag
 * ({@code <select>}, {@code <insert>}, {@code <update>}, {@code <delete>}, {@code <sql>})
 * or Java/Kotlin Mapper method (statement annotation, {@code default} Wrapper method, or
 * XML-bound abstract method) into executable SQL in an interactive dialog.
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
        ResolvedTarget target = resolveTarget(project, rawEditor, e.getData(CommonDataKeys.PSI_FILE));
        if (target != null && target.xmlTag() == null) {
            e.getPresentation().setText(MybatisXBundle.message("action.mybatisx.runCallerSql.text"));
            e.getPresentation().setDescription(MybatisXBundle.message("action.mybatisx.runCallerSql.description"));
        }
        e.getPresentation().setEnabledAndVisible(target != null);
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
        int caretOffset = topEditor.getCaretModel().getOffset();
        openTargetAtOffset(project, topFile, caretOffset);
    }

    public static void openTargetAtOffset(@NotNull Project project,
                                          @NotNull PsiFile topFile,
                                          int caretOffset) {
        XmlTag tag = PsiXmlStatementExtractor.findEnclosingStatementTag(topFile, caretOffset);
        if (tag != null) {
            SqlStatementSource source = PsiXmlStatementExtractor.extract(project, tag);
            new ConvertXmlToSqlDialog(project, source, topFile.getVirtualFile()).show();
            return;
        }
        CallerSqlExtractor.CallerTarget callerTarget = CallerSqlExtractor.findEnclosingCallerTarget(topFile, caretOffset);
        if (callerTarget != null) {
            openCallerConvertDialog(project, callerTarget.callPointer());
            return;
        }
        PsiMethod javaMethod = MapperMethodSqlExtractor.findEnclosingJavaMapperMethod(topFile, caretOffset);
        if (javaMethod != null) {
            SmartPsiElementPointer<PsiMethod> pointer =
                SmartPointerManager.getInstance(project).createSmartPsiElementPointer(javaMethod);
            openMethodConvertDialog(project, pointer);
            return;
        }
        PsiElement ktFn = MapperMethodSqlExtractor.findEnclosingKotlinMapperFunction(topFile, caretOffset);
        if (ktFn != null) {
            SmartPsiElementPointer<PsiElement> pointer =
                SmartPointerManager.getInstance(project).createSmartPsiElementPointer(ktFn);
            openKotlinMethodConvertDialog(project, pointer);
        }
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

    /**
     * Asynchronously extracts a Java Mapper method ({@code @Select/@Insert/@Update/@Delete},
     * {@code default} Wrapper method, or XML-bound abstract method) off the EDT and opens the dialog.
     */
    public static void openMethodConvertDialog(@NotNull Project project,
                                               @NotNull SmartPsiElementPointer<PsiMethod> methodPointer) {
        if (project.isDisposed()) {
            return;
        }
        ReadAction.nonBlocking(() -> {
                if (project.isDisposed()) {
                    return null;
                }
                PsiMethod method = methodPointer.getElement();
                if (method == null || !method.isValid()) {
                    return null;
                }
                MapperMethodSqlExtractor.ExtractedTarget extracted = MapperMethodSqlExtractor.extract(project, method);
                return extracted != null ? new StatementTarget(extracted.source(), extracted.virtualFile()) : null;
            })
            .expireWith(project)
            .finishOnUiThread(ModalityState.defaultModalityState(), target -> {
                if (target != null && !project.isDisposed()) {
                    new ConvertXmlToSqlDialog(project, target.source(), target.virtualFile()).show();
                }
            })
            .submit(AppExecutorUtil.getAppExecutorService());
    }

    /**
     * Asynchronously extracts a Kotlin Mapper function off the EDT and opens the dialog.
     */
    public static void openKotlinMethodConvertDialog(@NotNull Project project,
                                                     @NotNull SmartPsiElementPointer<PsiElement> functionPointer) {
        if (project.isDisposed()) {
            return;
        }
        ReadAction.nonBlocking(() -> {
                if (project.isDisposed()) {
                    return null;
                }
                PsiElement fn = functionPointer.getElement();
                if (fn == null || !fn.isValid()) {
                    return null;
                }
                MapperMethodSqlExtractor.ExtractedTarget extracted = MapperMethodSqlExtractor.extractKotlin(project, fn);
                return extracted != null ? new StatementTarget(extracted.source(), extracted.virtualFile()) : null;
            })
            .expireWith(project)
            .finishOnUiThread(ModalityState.defaultModalityState(), target -> {
                if (target != null && !project.isDisposed()) {
                    new ConvertXmlToSqlDialog(project, target.source(), target.virtualFile()).show();
                }
            })
            .submit(AppExecutorUtil.getAppExecutorService());
    }

    /**
     * Asynchronously extracts a caller-site Mapper or Service ChainWrapper call (Java or Kotlin)
     * off the EDT and opens the interactive Run SQL dialog.
     */
    public static void openCallerConvertDialog(@NotNull Project project,
                                               @NotNull SmartPsiElementPointer<PsiElement> callPointer) {
        if (project.isDisposed()) {
            return;
        }
        ReadAction.nonBlocking(() -> {
                if (project.isDisposed()) {
                    return null;
                }
                PsiElement callEl = callPointer.getElement();
                if (callEl == null || !callEl.isValid()) {
                    return null;
                }
                MapperMethodSqlExtractor.ExtractedTarget extracted = CallerSqlExtractor.extract(project, callEl);
                return extracted != null ? new StatementTarget(extracted.source(), extracted.virtualFile()) : null;
            })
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

    record ResolvedTarget(@Nullable XmlTag xmlTag,
                          @Nullable CallerSqlExtractor.CallerTarget callerTarget,
                          @Nullable PsiMethod javaMethod,
                          @Nullable PsiElement kotlinFunction) {
    }

    static @Nullable ResolvedTarget resolveTarget(@NotNull Project project,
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
        int caretOffset = topEditor.getCaretModel().getOffset();
        XmlTag tag = PsiXmlStatementExtractor.findEnclosingStatementTag(topFile, caretOffset);
        if (tag != null) {
            return new ResolvedTarget(tag, null, null, null);
        }
        CallerSqlExtractor.CallerTarget callerTarget = CallerSqlExtractor.findEnclosingCallerTarget(topFile, caretOffset);
        if (callerTarget != null) {
            return new ResolvedTarget(null, callerTarget, null, null);
        }
        PsiMethod javaMethod = MapperMethodSqlExtractor.findEnclosingJavaMapperMethod(topFile, caretOffset);
        if (javaMethod != null) {
            return new ResolvedTarget(null, null, javaMethod, null);
        }
        PsiElement ktFn = MapperMethodSqlExtractor.findEnclosingKotlinMapperFunction(topFile, caretOffset);
        if (ktFn != null) {
            return new ResolvedTarget(null, null, null, ktFn);
        }
        return null;
    }

    static @Nullable XmlTag resolveTargetTag(@NotNull Project project,
                                             @NotNull Editor rawEditor,
                                             @Nullable PsiFile eventFile) {
        ResolvedTarget target = resolveTarget(project, rawEditor, eventFile);
        return target != null ? target.xmlTag() : null;
    }
}
