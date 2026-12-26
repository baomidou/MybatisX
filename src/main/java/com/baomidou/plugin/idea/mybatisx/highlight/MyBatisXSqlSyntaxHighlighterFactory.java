package com.baomidou.plugin.idea.mybatisx.highlight;

import com.intellij.openapi.fileTypes.SyntaxHighlighter;
import com.intellij.openapi.fileTypes.SyntaxHighlighterFactory;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Factory creating {@link MyBatisXSqlSyntaxHighlighter} instances for {@link MyBatisXSqlLanguage}.
 */
public class MyBatisXSqlSyntaxHighlighterFactory extends SyntaxHighlighterFactory {

    @Override
    public @NotNull SyntaxHighlighter getSyntaxHighlighter(@Nullable Project project, @Nullable VirtualFile virtualFile) {
        return new MyBatisXSqlSyntaxHighlighter(() -> SqlLanguageResolver.resolveDialectForFile(project, virtualFile));
    }
}
