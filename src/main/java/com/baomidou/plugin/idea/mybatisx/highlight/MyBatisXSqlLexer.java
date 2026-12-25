package com.baomidou.plugin.idea.mybatisx.highlight;

import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlDialect;
import com.baomidou.plugin.idea.mybatisx.format.lexer.SqlLexer;
import com.baomidou.plugin.idea.mybatisx.format.lexer.SqlLexer.TokenSpan;
import com.intellij.lexer.LexerBase;
import com.intellij.psi.tree.IElementType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.Supplier;

/**
 * IntelliJ {@link LexerBase} adapter around {@link SqlLexer#tokenizeWithSpans(CharSequence, SqlDialect)}.
 * Reuses the exact dialect, quote, comment, XML entity operator, and MyBatis placeholder rules of the formatter.
 */
public class MyBatisXSqlLexer extends LexerBase {

    private final SqlLexer sqlLexer = new SqlLexer();
    private final Supplier<SqlDialect> dialectSupplier;

    private CharSequence buffer = "";
    private int startOffset;
    private int endOffset;
    private List<TokenSpan> spans = List.of();
    private int index;

    public MyBatisXSqlLexer() {
        this(SqlLanguageResolver::resolveGlobalDialect);
    }

    public MyBatisXSqlLexer(@NotNull SqlDialect dialect) {
        this(() -> dialect);
    }

    public MyBatisXSqlLexer(@NotNull Supplier<SqlDialect> dialectSupplier) {
        this.dialectSupplier = dialectSupplier;
    }

    @Override
    public void start(@NotNull CharSequence buffer, int startOffset, int endOffset, int initialState) {
        this.buffer = buffer;
        this.startOffset = startOffset;
        this.endOffset = endOffset;
        this.index = 0;
        if (startOffset >= endOffset) {
            this.spans = List.of();
            return;
        }
        SqlDialect dialect = dialectSupplier.get();
        this.spans = sqlLexer.tokenizeWithSpans(buffer.subSequence(startOffset, endOffset), dialect);
    }

    @Override
    public int getState() {
        return 0;
    }

    @Override
    public @Nullable IElementType getTokenType() {
        if (index >= spans.size()) {
            return null;
        }
        TokenSpan span = spans.get(index);
        return MyBatisXSqlTokenTypes.map(span.type(), buffer, startOffset + span.start(), startOffset + span.end());
    }

    @Override
    public int getTokenStart() {
        if (index >= spans.size()) {
            return endOffset;
        }
        return startOffset + spans.get(index).start();
    }

    @Override
    public int getTokenEnd() {
        if (index >= spans.size()) {
            return endOffset;
        }
        return startOffset + spans.get(index).end();
    }

    @Override
    public void advance() {
        if (index < spans.size()) {
            index++;
        }
    }

    @Override
    public @NotNull CharSequence getBufferSequence() {
        return buffer;
    }

    @Override
    public int getBufferEnd() {
        return endOffset;
    }
}
