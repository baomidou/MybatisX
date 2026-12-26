package com.baomidou.plugin.idea.mybatisx.highlight;

import com.baomidou.plugin.idea.mybatisx.format.lexer.SqlTokenType;
import com.intellij.psi.TokenType;
import com.intellij.psi.tree.IElementType;
import com.intellij.psi.tree.TokenSet;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * IntelliJ element types for {@link MyBatisXSqlLanguage}.
 */
public final class MyBatisXSqlTokenTypes {

    public static final IElementType KEYWORD = new MyBatisXSqlTokenType("KEYWORD");
    public static final IElementType FUNCTION = new MyBatisXSqlTokenType("FUNCTION");
    public static final IElementType DATA_TYPE = new MyBatisXSqlTokenType("DATA_TYPE");
    public static final IElementType IDENTIFIER = new MyBatisXSqlTokenType("IDENTIFIER");
    public static final IElementType QUOTED_IDENTIFIER = new MyBatisXSqlTokenType("QUOTED_IDENTIFIER");
    public static final IElementType STRING_LITERAL = new MyBatisXSqlTokenType("STRING_LITERAL");
    public static final IElementType NUMBER_LITERAL = new MyBatisXSqlTokenType("NUMBER_LITERAL");
    public static final IElementType OPERATOR = new MyBatisXSqlTokenType("OPERATOR");
    public static final IElementType XML_ENTITY = new MyBatisXSqlTokenType("XML_ENTITY");
    public static final IElementType COMMA = new MyBatisXSqlTokenType("COMMA");
    public static final IElementType DOT = new MyBatisXSqlTokenType("DOT");
    public static final IElementType LPAREN = new MyBatisXSqlTokenType("LPAREN");
    public static final IElementType RPAREN = new MyBatisXSqlTokenType("RPAREN");
    public static final IElementType LBRACKET = new MyBatisXSqlTokenType("LBRACKET");
    public static final IElementType RBRACKET = new MyBatisXSqlTokenType("RBRACKET");
    public static final IElementType SEMICOLON = new MyBatisXSqlTokenType("SEMICOLON");
    public static final IElementType LINE_COMMENT = new MyBatisXSqlTokenType("LINE_COMMENT");
    public static final IElementType BLOCK_COMMENT = new MyBatisXSqlTokenType("BLOCK_COMMENT");
    public static final IElementType MYBATIS_PLACEHOLDER = new MyBatisXSqlTokenType("MYBATIS_PLACEHOLDER");
    public static final IElementType MYBATIS_DOLLAR_PLACEHOLDER = new MyBatisXSqlTokenType("MYBATIS_DOLLAR_PLACEHOLDER");
    public static final IElementType PLACEHOLDER_EXPR = new MyBatisXSqlTokenType("PLACEHOLDER_EXPR");

    public static final TokenSet COMMENTS = TokenSet.create(LINE_COMMENT, BLOCK_COMMENT);
    public static final TokenSet STRINGS = TokenSet.create(STRING_LITERAL);

    private MyBatisXSqlTokenTypes() {
    }

    public static @NotNull IElementType map(@Nullable SqlTokenType tokenType, @NotNull CharSequence text, int start, int end) {
        if (tokenType == null) {
            return TokenType.WHITE_SPACE;
        }
        return switch (tokenType) {
            case KEYWORD -> KEYWORD;
            case FUNCTION -> FUNCTION;
            case DATA_TYPE -> DATA_TYPE;
            case IDENTIFIER -> IDENTIFIER;
            case QUOTED_IDENTIFIER -> QUOTED_IDENTIFIER;
            case STRING_LITERAL -> STRING_LITERAL;
            case NUMBER_LITERAL -> NUMBER_LITERAL;
            case OPERATOR -> isXmlEntity(text, start, end)
                ? XML_ENTITY
                : OPERATOR;
            case COMMA -> COMMA;
            case DOT -> DOT;
            case LPAREN -> LPAREN;
            case RPAREN -> RPAREN;
            case LBRACKET -> LBRACKET;
            case RBRACKET -> RBRACKET;
            case SEMICOLON -> SEMICOLON;
            case LINE_COMMENT -> LINE_COMMENT;
            case BLOCK_COMMENT -> BLOCK_COMMENT;
            case MYBATIS_PLACEHOLDER -> (start < end && text.charAt(start) == '$')
                ? MYBATIS_DOLLAR_PLACEHOLDER
                : MYBATIS_PLACEHOLDER;
            case MYBATIS_INLINE_TAG, MYBATIS_BLOCK_TAG, MYBATIS_TAG_OPEN, MYBATIS_TAG_CLOSE -> MYBATIS_PLACEHOLDER;
        };
    }

    private static boolean isXmlEntity(@NotNull CharSequence text, int start, int end) {
        return end - start >= 4 && text.charAt(start) == '&';
    }

    private static final class MyBatisXSqlTokenType extends IElementType {
        private MyBatisXSqlTokenType(@NotNull String debugName) {
            super(debugName, MyBatisXSqlLanguage.INSTANCE);
        }
    }
}
