package com.baomidou.plugin.idea.mybatisx.highlight;

import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlDialect;
import com.baomidou.plugin.idea.mybatisx.format.lexer.SqlLexer;
import com.baomidou.plugin.idea.mybatisx.format.lexer.SqlLexer.TokenSpan;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.SqlSyntaxError;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.SqlSyntaxValidator;
import com.baomidou.plugin.idea.mybatisx.injection.MapperXmlSqlInjector;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.MapperAnnotationSqlSupport;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.SqlPreviewCompletionContext;
import com.intellij.lang.annotation.AnnotationHolder;
import com.intellij.lang.annotation.Annotator;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.lang.injection.InjectedLanguageManager;
import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiLanguageInjectionHost;
import com.intellij.psi.tree.IElementType;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Provides version-aware, DataSource-aware token-level syntax coloring for injected
 * {@link MyBatisXSqlLanguage} fragments (resilient across Community Edition, Unified Free Mode,
 * dynamic plugin updates, and Dumb Mode) and runs Druid SQL syntax validation for standalone
 * {@code .sql} files opened via {@link MyBatisXSqlFileType}.
 */
public class MyBatisXSqlAnnotator implements Annotator, DumbAware {

    private final SqlLexer sqlLexer = new SqlLexer();

    @Override
    public void annotate(@NotNull PsiElement element, @NotNull AnnotationHolder holder) {
        if (!(element instanceof MyBatisXSqlFile sqlFile)) {
            return;
        }
        Project project = sqlFile.getProject();
        InjectedLanguageManager ilm = InjectedLanguageManager.getInstance(project);
        boolean injected = ilm.isInjectedFragment(sqlFile);

        if (injected) {
            String text = sqlFile.getText();
            if (text == null || text.isEmpty()) {
                return;
            }
            PsiLanguageInjectionHost host = ilm.getInjectionHost(sqlFile);
            PsiFile topFile = host != null ? host.getContainingFile() : ilm.getTopLevelFile(sqlFile);
            VirtualFile hostVFile = topFile != null ? topFile.getVirtualFile() : null;
            String filePath = hostVFile != null ? hostVFile.getPath() : null;
            String statementId = host != null ? MapperXmlSqlInjector.findEnclosingStatementId(host) : null;
            if (statementId == null && host != null) {
                statementId = MapperAnnotationSqlSupport.findEnclosingStatementId(host);
            }
            SqlDialect dialect = SqlLanguageResolver.resolveDialectForContext(project, filePath, statementId);
            annotateSqlTokens(text, dialect, holder);
            return;
        }

        // Top-level standalone .sql file in Community Edition: run Druid SQL syntax validation.
        // Skip the transient SQL preview dialog editor, which manages its own dialect independently.
        if (sqlFile.getUserData(SqlPreviewCompletionContext.KEY) == null
            && SqlLanguageResolver.isSqlSyntaxValidationEnabled()) {
            String text = sqlFile.getText();
            if (text == null || text.isBlank()) {
                return;
            }
            SqlDialect dialect = SqlLanguageResolver.resolveDialectForFile(project, sqlFile.getVirtualFile());
            List<SqlSyntaxError> errors = SqlSyntaxValidator.validateStatement(
                text,
                dialect,
                project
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

    private void annotateSqlTokens(@NotNull String text,
                                   @NotNull SqlDialect dialect,
                                   @NotNull AnnotationHolder holder) {
        int textLen = text.length();
        List<TokenSpan> spans = sqlLexer.tokenizeWithSpans(text, dialect);
        for (TokenSpan span : spans) {
            if (span.type() == null) {
                continue;
            }
            int start = Math.max(0, span.start());
            int end = Math.min(textLen, span.end());
            if (end <= start) {
                continue;
            }
            IElementType elementType = MyBatisXSqlTokenTypes.map(span.type(), text, start, end);
            TextAttributesKey key = MyBatisXSqlSyntaxHighlighter.mapKey(elementType);
            if (key == null) {
                continue;
            }
            holder.newSilentAnnotation(HighlightSeverity.INFORMATION)
                .range(new TextRange(start, end))
                .textAttributes(key)
                .create();
        }
    }
}
