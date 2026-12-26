package com.baomidou.plugin.idea.mybatisx.highlight;

import com.baomidou.plugin.idea.mybatisx.highlight.validation.SqlSyntaxError;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.SqlSyntaxValidator;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.SqlPreviewCompletionContext;
import com.intellij.lang.annotation.AnnotationHolder;
import com.intellij.lang.annotation.Annotator;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.lang.injection.InjectedLanguageManager;
import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.impl.source.tree.LeafPsiElement;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Provides guaranteed token-level syntax coloring for injected {@link MyBatisXSqlLanguage} fragments
 * (resilient across Community Edition, Unified Free Mode, dynamic plugin updates, and Dumb Mode)
 * and runs Druid SQL syntax validation for standalone {@code .sql} files opened via
 * {@link MyBatisXSqlFileType}.
 */
public class MyBatisXSqlAnnotator implements Annotator, DumbAware {

    @Override
    public void annotate(@NotNull PsiElement element, @NotNull AnnotationHolder holder) {
        PsiFile containingFile = element.getContainingFile();
        if (!(containingFile instanceof MyBatisXSqlFile)) {
            return;
        }
        boolean injected = InjectedLanguageManager.getInstance(element.getProject()).isInjectedFragment(containingFile);

        if (injected) {
            if (!(element instanceof LeafPsiElement)) {
                return;
            }
            TextAttributesKey key = MyBatisXSqlSyntaxHighlighter.mapKey(element.getNode().getElementType());
            if (key == null) {
                return;
            }
            TextRange range = element.getTextRange();
            if (range.isEmpty()) {
                return;
            }
            holder.newSilentAnnotation(HighlightSeverity.INFORMATION)
                .range(range)
                .textAttributes(key)
                .create();
            return;
        }

        // Top-level standalone .sql file in Community Edition: run Druid SQL syntax validation.
        // Skip the transient SQL preview dialog editor, which manages its own dialect independently.
        if (element instanceof MyBatisXSqlFile sqlFile
            && sqlFile.getUserData(SqlPreviewCompletionContext.KEY) == null
            && SqlLanguageResolver.isSqlSyntaxValidationEnabled()) {
            String text = sqlFile.getText();
            if (text == null || text.isBlank()) {
                return;
            }
            List<SqlSyntaxError> errors = SqlSyntaxValidator.validateStatement(
                text,
                SqlLanguageResolver.resolveGlobalDialect(),
                element.getProject()
            );
            int fileLen = text.length();
            for (SqlSyntaxError error : errors) {
                int start = Math.max(0, Math.min(error.startOffset(), fileLen - 1));
                int end = Math.max(start + 1, Math.min(error.endOffset(), fileLen));
                holder.newAnnotation(HighlightSeverity.ERROR, error.message())
                    .range(new TextRange(start, end))
                    .create();
            }
        }
    }
}
