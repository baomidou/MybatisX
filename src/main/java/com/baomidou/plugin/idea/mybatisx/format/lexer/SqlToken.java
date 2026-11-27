package com.baomidou.plugin.idea.mybatisx.format.lexer;

import java.util.Objects;

/**
 * Immutable lexical token produced by {@link SqlLexer}.
 */
public final class SqlToken {
    private final SqlTokenType type;
    private final String text;
    private final boolean blankLineBefore;

    public SqlToken(SqlTokenType type, String text) {
        this(type, text, false);
    }

    public SqlToken(SqlTokenType type, String text, boolean blankLineBefore) {
        this.type = Objects.requireNonNull(type, "type");
        this.text = Objects.requireNonNull(text, "text");
        this.blankLineBefore = blankLineBefore;
    }

    public SqlTokenType getType() {
        return type;
    }

    public String getText() {
        return text;
    }

    public boolean isBlankLineBefore() {
        return blankLineBefore;
    }

    public SqlToken withType(SqlTokenType newType) {
        return new SqlToken(newType, this.text, this.blankLineBefore);
    }

    public SqlToken withTextAndType(String newText, SqlTokenType newType) {
        return new SqlToken(newType, newText, this.blankLineBefore);
    }

    public String upperText() {
        return text.toUpperCase(java.util.Locale.ROOT);
    }

    public boolean isWordLike() {
        return type == SqlTokenType.KEYWORD
            || type == SqlTokenType.FUNCTION
            || type == SqlTokenType.DATA_TYPE
            || type == SqlTokenType.IDENTIFIER;
    }

    @Override
    public String toString() {
        return type + "(" + text + ")";
    }
}
