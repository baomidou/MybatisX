package com.baomidou.plugin.idea.mybatisx.highlight;

import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlDialect;
import com.intellij.ide.highlighter.XmlFileHighlighter;
import com.intellij.lexer.Lexer;
import com.intellij.openapi.editor.colors.EditorColorsScheme;
import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.openapi.editor.ex.util.LexerEditorHighlighter;
import com.intellij.openapi.fileTypes.SyntaxHighlighterBase;
import com.intellij.psi.TokenType;
import com.intellij.psi.tree.IElementType;
import org.jetbrains.annotations.NotNull;

import java.util.function.Supplier;

/**
 * Composite {@link LexerEditorHighlighter} used by the SQL Formatter settings live preview.
 * XML tags/attributes/comments use the platform XML highlighter while embedded SQL text uses
 * {@link MyBatisXSqlSyntaxHighlighter}.
 */
public class XmlAndMyBatisSqlEditorHighlighter extends LexerEditorHighlighter {

    public XmlAndMyBatisSqlEditorHighlighter(@NotNull EditorColorsScheme scheme,
                                             @NotNull Supplier<SqlDialect> dialectSupplier) {
        super(new CompositePreviewSyntaxHighlighter(dialectSupplier), scheme);
    }

    private static final class CompositePreviewSyntaxHighlighter extends SyntaxHighlighterBase {
        private final Supplier<SqlDialect> dialectSupplier;
        private final XmlFileHighlighter xmlHighlighter = new XmlFileHighlighter();

        private CompositePreviewSyntaxHighlighter(Supplier<SqlDialect> dialectSupplier) {
            this.dialectSupplier = dialectSupplier;
        }

        @Override
        public @NotNull Lexer getHighlightingLexer() {
            return new XmlAndMyBatisSqlPreviewLexer(dialectSupplier);
        }

        @Override
        public TextAttributesKey @NotNull [] getTokenHighlights(IElementType tokenType) {
            if (tokenType == null || tokenType == TokenType.WHITE_SPACE) {
                return TextAttributesKey.EMPTY_ARRAY;
            }
            if (tokenType.getLanguage() == MyBatisXSqlLanguage.INSTANCE) {
                TextAttributesKey key = MyBatisXSqlSyntaxHighlighter.mapKey(tokenType);
                return key == null ? TextAttributesKey.EMPTY_ARRAY : pack(key);
            }
            return xmlHighlighter.getTokenHighlights(tokenType);
        }
    }
}
