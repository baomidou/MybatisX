package com.baomidou.plugin.idea.mybatisx.highlight;

import com.intellij.openapi.editor.colors.EditorColorsScheme;
import com.intellij.openapi.editor.ex.util.LexerEditorHighlighter;
import com.intellij.openapi.editor.highlighter.EditorHighlighter;
import com.intellij.openapi.fileTypes.EditorHighlighterProvider;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Explicit {@link EditorHighlighterProvider} for {@link MyBatisXSqlFileType} so both injected
 * {@code MyBatisXSql} fragments and standalone Community Edition {@code .sql} files resolve
 * {@link MyBatisXSqlSyntaxHighlighter} directly without falling back to plain text.
 */
public class MyBatisXSqlEditorHighlighterProvider implements EditorHighlighterProvider {

    @Override
    public @NotNull EditorHighlighter getEditorHighlighter(@Nullable Project project,
                                                           @NotNull FileType fileType,
                                                           @Nullable VirtualFile virtualFile,
                                                           @NotNull EditorColorsScheme colors) {
        return new LexerEditorHighlighter(
            new MyBatisXSqlSyntaxHighlighter(() -> SqlLanguageResolver.resolveDialectForFile(project, virtualFile)),
            colors
        );
    }
}
