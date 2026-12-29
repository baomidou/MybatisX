package com.baomidou.plugin.idea.mybatisx.sqlconvert.completion;

import com.baomidou.plugin.idea.mybatisx.highlight.MyBatisXSqlFile;
import com.baomidou.plugin.idea.mybatisx.injection.MapperXmlSqlInjector;
import com.baomidou.plugin.idea.mybatisx.tip.hashmark.HashMarkClosingBraceInsertHandler;
import com.baomidou.plugin.idea.mybatisx.util.DomUtils;
import com.intellij.codeInsight.AutoPopupController;
import com.intellij.codeInsight.editorActions.TypedHandlerDelegate;
import com.intellij.codeInsight.template.TemplateManager;
import com.intellij.injected.editor.EditorWindow;
import com.intellij.lang.injection.InjectedLanguageManager;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.xml.XmlFile;
import org.jetbrains.annotations.NotNull;

/**
 * Automatically opens SQL completion popup after typing {@code .} (e.g. {@code d.}, {@code t.},
 * {@code schema.}) and skips over an already-present closing {@code }} of MyBatis {@code #{...}} /
 * {@code ${...}} placeholders inside MyBatisX injected SQL fragments, Mapper XML statement bodies,
 * and Java/Kotlin MyBatis SQL annotation literals.
 * <p>
 * Contains zero {@code com.intellij.database.*} or {@code org.jetbrains.kotlin.*} imports.
 */
public final class MyBatisXSqlTypedHandler extends TypedHandlerDelegate {

    @Override
    public @NotNull Result beforeCharTyped(char c,
                                           @NotNull Project project,
                                           @NotNull Editor editor,
                                           @NotNull PsiFile file,
                                           @NotNull FileType fileType) {
        if (c != '}' || project.isDisposed() || editor.isDisposed()) {
            return Result.CONTINUE;
        }
        if (editor.getSelectionModel().hasSelection() || editor.getCaretModel().getCaretCount() != 1) {
            return Result.CONTINUE;
        }
        if (!isInsideMybatisSqlContext(editor, file)) {
            return Result.CONTINUE;
        }
        int offset = editor.getCaretModel().getOffset();
        CharSequence seq = editor.getDocument().getCharsSequence();
        if (HashMarkClosingBraceInsertHandler.shouldOvertypeClosingBrace(seq, offset)) {
            Editor hostEditor = unwrapHostEditor(editor);
            TemplateManager templateManager = TemplateManager.getInstance(project);
            if (templateManager.getActiveTemplate(hostEditor) != null) {
                templateManager.finishTemplate(hostEditor);
            }
            if (editor.getCaretModel().getOffset() == offset) {
                editor.getCaretModel().moveToOffset(offset + 1);
            }
            return Result.STOP;
        }
        return Result.CONTINUE;
    }

    private static @NotNull Editor unwrapHostEditor(@NotNull Editor editor) {
        Editor current = editor;
        while (current instanceof EditorWindow editorWindow) {
            current = editorWindow.getDelegate();
        }
        return current;
    }

    @Override
    public @NotNull Result checkAutoPopup(char charTyped,
                                          @NotNull Project project,
                                          @NotNull Editor editor,
                                          @NotNull PsiFile file) {
        if (charTyped != '.' || project.isDisposed()) {
            return Result.CONTINUE;
        }
        if (isInsideMybatisSqlContext(editor, file)) {
            AutoPopupController.getInstance(project).scheduleAutoPopup(editor);
            return Result.STOP;
        }
        return Result.CONTINUE;
    }

    private static boolean isInsideMybatisSqlContext(@NotNull Editor editor, @NotNull PsiFile file) {
        if (file instanceof MyBatisXSqlFile) {
            return true;
        }
        if (editor instanceof EditorWindow editorWindow) {
            PsiFile topLevel = InjectedLanguageManager.getInstance(file.getProject()).getTopLevelFile(file);
            if (topLevel != null && topLevel != file) {
                return isInsideMybatisSqlContext(editorWindow.getDelegate(), topLevel);
            }
        }
        int offset = editor.getCaretModel().getOffset();
        if (file instanceof XmlFile && DomUtils.isMybatisFile(file)) {
            int len = file.getTextLength();
            if (len <= 0) {
                return false;
            }
            int probe = Math.max(0, Math.min(offset > 0 ? offset - 1 : 0, len - 1));
            PsiElement leaf = file.findElementAt(probe);
            return leaf != null && MapperXmlSqlInjector.isInsideStatementTag(leaf);
        }
        if (file instanceof PsiJavaFile
            || "kotlin".equalsIgnoreCase(file.getLanguage().getID())
            || MapperAnnotationSqlSupport.isSupportedCodeFile(file.getVirtualFile())) {
            return MapperAnnotationSqlSupport.isInsideStatementAnnotationLiteral(file, offset);
        }
        return false;
    }
}
