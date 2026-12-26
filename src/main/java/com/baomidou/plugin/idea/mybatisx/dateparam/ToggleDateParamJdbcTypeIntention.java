package com.baomidou.plugin.idea.mybatisx.dateparam;

import com.baomidou.plugin.idea.mybatisx.dateparam.DateParamAnalysisEngine.AnalysisResult;
import com.baomidou.plugin.idea.mybatisx.dateparam.MapperXmlDateParamResolver.ResolvedPlaceholder;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer;
import com.intellij.codeInsight.intention.IntentionAction;
import com.intellij.codeInsight.intention.preview.IntentionPreviewInfo;
import com.intellij.lang.injection.InjectedLanguageManager;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiFile;
import com.intellij.psi.impl.source.tree.injected.InjectedLanguageEditorUtil;
import com.intellij.util.IncorrectOperationException;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Alt+Enter intention action on date/time {@code #{...}} placeholders in MyBatis Mapper XML
 * allowing one-keystroke toggling between date-only ({@code jdbcType=DATE}) and date-time
 * (removing {@code jdbcType=DATE}) parameter binding.
 */
public class ToggleDateParamJdbcTypeIntention implements IntentionAction, DumbAware {

    private volatile @NotNull String currentText = "";

    @Override
    public @NotNull String getText() {
        return currentText.isEmpty()
            ? MybatisXBundle.message("dateParam.intention.familyName")
            : currentText;
    }

    @Override
    public @NotNull String getFamilyName() {
        return MybatisXBundle.message("dateParam.intention.familyName");
    }

    @Override
    public boolean isAvailable(@NotNull Project project, Editor editor, PsiFile file) {
        if (editor == null || file == null) {
            return false;
        }
        ResolvedPlaceholder resolved = MapperXmlDateParamResolver.resolveAtCaret(project, editor, file);
        if (resolved == null) {
            return false;
        }
        AnalysisResult analysis = resolved.analysis();
        if (analysis.hasIneffectiveJdbcType()) {
            currentText = MybatisXBundle.message("dateParam.intention.removeIneffectiveJdbcType");
            return true;
        }
        if (analysis.canSwitchToDateTime()) {
            currentText = MybatisXBundle.message("dateParam.intention.switchDateTime");
            return true;
        }
        if (analysis.canSwitchToDateOnly()) {
            currentText = MybatisXBundle.message("dateParam.intention.switchDateOnly");
            return true;
        }
        return false;
    }

    @Override
    public void invoke(@NotNull Project project, Editor editor, PsiFile file) throws IncorrectOperationException {
        if (editor == null || file == null) {
            return;
        }
        ResolvedPlaceholder resolved = MapperXmlDateParamResolver.resolveAtCaret(project, editor, file);
        if (resolved == null) {
            return;
        }
        Editor topEditor = InjectedLanguageEditorUtil.getTopLevelEditor(editor);
        PsiFile topFile = InjectedLanguageManager.getInstance(project).getTopLevelFile(file);
        Document doc = topFile != null
            ? PsiDocumentManager.getInstance(project).getDocument(topFile)
            : topEditor.getDocument();
        if (doc == null) {
            return;
        }
        TextRange range = resolved.rangeInFile();
        if (range.getStartOffset() < 0 || range.getEndOffset() > doc.getTextLength()) {
            return;
        }
        String current = doc.getText(range);
        String updated = computeReplacement(current, resolved.analysis());
        if (updated != null && !updated.equals(current)) {
            doc.replaceString(range.getStartOffset(), range.getEndOffset(), updated);
            PsiDocumentManager.getInstance(project).commitDocument(doc);
            DaemonCodeAnalyzer.getInstance(project).restart();
        }
    }

    private static @Nullable String computeReplacement(@NotNull String current, @NotNull AnalysisResult analysis) {
        if (analysis.hasIneffectiveJdbcType() || analysis.canSwitchToDateTime()) {
            return DateParamPlaceholderRewriter.removeJdbcType(current);
        }
        if (analysis.canSwitchToDateOnly()) {
            return DateParamPlaceholderRewriter.setJdbcType(current, "DATE");
        }
        return null;
    }

    @Override
    public boolean startInWriteAction() {
        return true;
    }

    @Override
    public @NotNull IntentionPreviewInfo generatePreview(@NotNull Project project,
                                                         @NotNull Editor editor,
                                                         @NotNull PsiFile file) {
        ResolvedPlaceholder resolved = MapperXmlDateParamResolver.resolveAtCaret(project, editor, file);
        if (resolved == null) {
            return IntentionPreviewInfo.EMPTY;
        }
        String current = resolved.analysis().input().placeholderText();
        String updated = computeReplacement(current, resolved.analysis());
        if (updated == null || updated.equals(current)) {
            return IntentionPreviewInfo.EMPTY;
        }
        return new IntentionPreviewInfo.CustomDiff(
            file.getFileType(),
            current,
            updated
        );
    }
}
