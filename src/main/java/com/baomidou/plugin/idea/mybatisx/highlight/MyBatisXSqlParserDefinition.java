package com.baomidou.plugin.idea.mybatisx.highlight;

import com.intellij.extapi.psi.ASTWrapperPsiElement;
import com.intellij.lang.ASTNode;
import com.intellij.lang.ParserDefinition;
import com.intellij.lang.PsiBuilder;
import com.intellij.lang.PsiParser;
import com.intellij.lexer.Lexer;
import com.intellij.openapi.project.Project;
import com.intellij.psi.FileViewProvider;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.tree.IElementType;
import com.intellij.psi.tree.IFileElementType;
import com.intellij.psi.tree.TokenSet;
import org.jetbrains.annotations.NotNull;

/**
 * Minimal flat {@link ParserDefinition} for {@link MyBatisXSqlLanguage}.
 * Produces a flat, error-free AST wrapping lexer tokens so language injection, highlighting,
 * and {@code #{}} completion work cleanly without competing SQL syntax error squiggles.
 */
public class MyBatisXSqlParserDefinition implements ParserDefinition {

    public static final IFileElementType FILE = new IFileElementType(MyBatisXSqlLanguage.INSTANCE);

    @Override
    public @NotNull Lexer createLexer(Project project) {
        return new MyBatisXSqlLexer(() -> SqlLanguageResolver.resolveDialectForProject(project));
    }

    @Override
    public @NotNull PsiParser createParser(Project project) {
        return (root, builder) -> {
            PsiBuilder.Marker rootMarker = builder.mark();
            while (!builder.eof()) {
                IElementType tokenType = builder.getTokenType();
                if (tokenType == MyBatisXSqlTokenTypes.MYBATIS_PLACEHOLDER
                    || tokenType == MyBatisXSqlTokenTypes.MYBATIS_DOLLAR_PLACEHOLDER) {
                    PsiBuilder.Marker placeholderMarker = builder.mark();
                    builder.advanceLexer();
                    placeholderMarker.done(MyBatisXSqlTokenTypes.PLACEHOLDER_EXPR);
                } else {
                    builder.advanceLexer();
                }
            }
            rootMarker.done(root);
            return builder.getTreeBuilt();
        };
    }

    @Override
    public @NotNull IFileElementType getFileNodeType() {
        return FILE;
    }

    @Override
    public @NotNull TokenSet getCommentTokens() {
        return MyBatisXSqlTokenTypes.COMMENTS;
    }

    @Override
    public @NotNull TokenSet getStringLiteralElements() {
        return MyBatisXSqlTokenTypes.STRINGS;
    }

    @Override
    public @NotNull PsiElement createElement(ASTNode node) {
        if (node.getElementType() == MyBatisXSqlTokenTypes.PLACEHOLDER_EXPR) {
            return new MyBatisXSqlPlaceholderElement(node);
        }
        return new ASTWrapperPsiElement(node);
    }

    @Override
    public @NotNull PsiFile createFile(@NotNull FileViewProvider viewProvider) {
        return new MyBatisXSqlFile(viewProvider);
    }
}
