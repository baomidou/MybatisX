package com.baomidou.plugin.idea.mybatisx.format.lexer;

/**
 * Lexical token types emitted by {@link SqlLexer}.
 */
public enum SqlTokenType {
    KEYWORD,
    FUNCTION,
    DATA_TYPE,
    IDENTIFIER,
    QUOTED_IDENTIFIER,
    STRING_LITERAL,
    NUMBER_LITERAL,
    OPERATOR,
    COMMA,
    DOT,
    LPAREN,
    RPAREN,
    LBRACKET,
    RBRACKET,
    SEMICOLON,
    LINE_COMMENT,
    BLOCK_COMMENT,
    MYBATIS_PLACEHOLDER,
    MYBATIS_INLINE_TAG,
    MYBATIS_BLOCK_TAG,
    MYBATIS_TAG_OPEN,
    MYBATIS_TAG_CLOSE
}
