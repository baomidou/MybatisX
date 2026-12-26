package com.baomidou.plugin.idea.mybatisx.highlight;

import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlDialect;
import com.intellij.lexer.Lexer;
import com.intellij.openapi.editor.DefaultLanguageHighlighterColors;
import com.intellij.openapi.editor.HighlighterColors;
import com.intellij.openapi.editor.XmlHighlighterColors;
import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.openapi.fileTypes.SyntaxHighlighterBase;
import com.intellij.psi.TokenType;
import com.intellij.psi.tree.IElementType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.function.Supplier;

import static com.intellij.openapi.editor.colors.TextAttributesKey.createTextAttributesKey;

/**
 * Syntax highlighter for {@link MyBatisXSqlLanguage}.
 * All {@link TextAttributesKey} entries fall back to {@link DefaultLanguageHighlighterColors}
 * so light and dark IDE themes work out of the box.
 */
public class MyBatisXSqlSyntaxHighlighter extends SyntaxHighlighterBase {

    public static final TextAttributesKey KEYWORD =
        createTextAttributesKey("MYBATISX_SQL_KEYWORD", DefaultLanguageHighlighterColors.KEYWORD);
    public static final TextAttributesKey FUNCTION =
        createTextAttributesKey("MYBATISX_SQL_FUNCTION", DefaultLanguageHighlighterColors.FUNCTION_DECLARATION);
    public static final TextAttributesKey DATA_TYPE =
        createTextAttributesKey("MYBATISX_SQL_DATA_TYPE", DefaultLanguageHighlighterColors.CLASS_NAME);
    public static final TextAttributesKey IDENTIFIER =
        createTextAttributesKey("MYBATISX_SQL_IDENTIFIER", DefaultLanguageHighlighterColors.IDENTIFIER);
    public static final TextAttributesKey QUOTED_IDENTIFIER =
        createTextAttributesKey("MYBATISX_SQL_QUOTED_IDENTIFIER", DefaultLanguageHighlighterColors.INSTANCE_FIELD);
    public static final TextAttributesKey STRING =
        createTextAttributesKey("MYBATISX_SQL_STRING", DefaultLanguageHighlighterColors.STRING);
    public static final TextAttributesKey NUMBER =
        createTextAttributesKey("MYBATISX_SQL_NUMBER", DefaultLanguageHighlighterColors.NUMBER);
    public static final TextAttributesKey OPERATOR =
        createTextAttributesKey("MYBATISX_SQL_OPERATOR", DefaultLanguageHighlighterColors.OPERATION_SIGN);
    public static final TextAttributesKey XML_ENTITY =
        createTextAttributesKey("MYBATISX_SQL_XML_ENTITY", XmlHighlighterColors.XML_ENTITY_REFERENCE);
    public static final TextAttributesKey COMMA =
        createTextAttributesKey("MYBATISX_SQL_COMMA", DefaultLanguageHighlighterColors.COMMA);
    public static final TextAttributesKey DOT =
        createTextAttributesKey("MYBATISX_SQL_DOT", DefaultLanguageHighlighterColors.DOT);
    public static final TextAttributesKey SEMICOLON =
        createTextAttributesKey("MYBATISX_SQL_SEMICOLON", DefaultLanguageHighlighterColors.SEMICOLON);
    public static final TextAttributesKey PARENTHESES =
        createTextAttributesKey("MYBATISX_SQL_PARENTHESES", DefaultLanguageHighlighterColors.PARENTHESES);
    public static final TextAttributesKey BRACKETS =
        createTextAttributesKey("MYBATISX_SQL_BRACKETS", DefaultLanguageHighlighterColors.BRACKETS);
    public static final TextAttributesKey LINE_COMMENT =
        createTextAttributesKey("MYBATISX_SQL_LINE_COMMENT", DefaultLanguageHighlighterColors.LINE_COMMENT);
    public static final TextAttributesKey BLOCK_COMMENT =
        createTextAttributesKey("MYBATISX_SQL_BLOCK_COMMENT", DefaultLanguageHighlighterColors.BLOCK_COMMENT);
    public static final TextAttributesKey HASH_PLACEHOLDER =
        createTextAttributesKey("MYBATISX_SQL_HASH_PLACEHOLDER", DefaultLanguageHighlighterColors.METADATA);
    public static final TextAttributesKey DOLLAR_PLACEHOLDER =
        createTextAttributesKey("MYBATISX_SQL_DOLLAR_PLACEHOLDER", DefaultLanguageHighlighterColors.CONSTANT);
    public static final TextAttributesKey BAD_CHARACTER =
        createTextAttributesKey("MYBATISX_SQL_BAD_CHARACTER", HighlighterColors.BAD_CHARACTER);

    private static final TextAttributesKey[] EMPTY_KEYS = new TextAttributesKey[0];

    private final @Nullable Supplier<SqlDialect> dialectSupplier;

    public MyBatisXSqlSyntaxHighlighter() {
        this(null);
    }

    public MyBatisXSqlSyntaxHighlighter(@Nullable Supplier<SqlDialect> dialectSupplier) {
        this.dialectSupplier = dialectSupplier;
    }

    @Override
    public @NotNull Lexer getHighlightingLexer() {
        return dialectSupplier == null ? new MyBatisXSqlLexer() : new MyBatisXSqlLexer(dialectSupplier);
    }

    @Override
    public TextAttributesKey @NotNull [] getTokenHighlights(IElementType tokenType) {
        TextAttributesKey key = mapKey(tokenType);
        return key == null ? EMPTY_KEYS : pack(key);
    }

    public static @Nullable TextAttributesKey mapKey(@Nullable IElementType tokenType) {
        if (tokenType == null || tokenType == TokenType.WHITE_SPACE) {
            return null;
        }
        if (tokenType == MyBatisXSqlTokenTypes.KEYWORD) return KEYWORD;
        if (tokenType == MyBatisXSqlTokenTypes.FUNCTION) return FUNCTION;
        if (tokenType == MyBatisXSqlTokenTypes.DATA_TYPE) return DATA_TYPE;
        if (tokenType == MyBatisXSqlTokenTypes.IDENTIFIER) return IDENTIFIER;
        if (tokenType == MyBatisXSqlTokenTypes.QUOTED_IDENTIFIER) return QUOTED_IDENTIFIER;
        if (tokenType == MyBatisXSqlTokenTypes.STRING_LITERAL) return STRING;
        if (tokenType == MyBatisXSqlTokenTypes.NUMBER_LITERAL) return NUMBER;
        if (tokenType == MyBatisXSqlTokenTypes.OPERATOR) return OPERATOR;
        if (tokenType == MyBatisXSqlTokenTypes.XML_ENTITY) return XML_ENTITY;
        if (tokenType == MyBatisXSqlTokenTypes.COMMA) return COMMA;
        if (tokenType == MyBatisXSqlTokenTypes.DOT) return DOT;
        if (tokenType == MyBatisXSqlTokenTypes.SEMICOLON) return SEMICOLON;
        if (tokenType == MyBatisXSqlTokenTypes.LPAREN || tokenType == MyBatisXSqlTokenTypes.RPAREN) return PARENTHESES;
        if (tokenType == MyBatisXSqlTokenTypes.LBRACKET || tokenType == MyBatisXSqlTokenTypes.RBRACKET) return BRACKETS;
        if (tokenType == MyBatisXSqlTokenTypes.LINE_COMMENT) return LINE_COMMENT;
        if (tokenType == MyBatisXSqlTokenTypes.BLOCK_COMMENT) return BLOCK_COMMENT;
        if (tokenType == MyBatisXSqlTokenTypes.MYBATIS_PLACEHOLDER) return HASH_PLACEHOLDER;
        if (tokenType == MyBatisXSqlTokenTypes.MYBATIS_DOLLAR_PLACEHOLDER) return DOLLAR_PLACEHOLDER;
        if (tokenType == TokenType.BAD_CHARACTER) return BAD_CHARACTER;
        return null;
    }
}
