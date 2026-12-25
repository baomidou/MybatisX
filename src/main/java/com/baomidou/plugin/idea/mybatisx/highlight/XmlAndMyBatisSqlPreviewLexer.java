package com.baomidou.plugin.idea.mybatisx.highlight;

import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlDialect;
import com.baomidou.plugin.idea.mybatisx.format.lexer.SqlLexer;
import com.baomidou.plugin.idea.mybatisx.format.lexer.SqlLexer.TokenSpan;
import com.intellij.lexer.LexerBase;
import com.intellij.lexer.XmlLexer;
import com.intellij.psi.TokenType;
import com.intellij.psi.tree.IElementType;
import com.intellij.psi.xml.XmlTokenType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Composite lexer for the SQL Formatter live preview panel:
 * tokenizes XML / dynamic tags, attributes, and XML comments via {@link XmlLexer},
 * and delegates {@link XmlTokenType#XML_DATA_CHARACTERS} bodies (as well as pure SQL inputs)
 * to {@link SqlLexer#tokenizeWithSpans(CharSequence, SqlDialect)}.
 */
public class XmlAndMyBatisSqlPreviewLexer extends LexerBase {

    private final SqlLexer sqlLexer = new SqlLexer();
    private final Supplier<SqlDialect> dialectSupplier;

    private CharSequence buffer = "";
    private int startOffset;
    private int endOffset;
    private List<Segment> segments = List.of();
    private int index;

    public XmlAndMyBatisSqlPreviewLexer(@NotNull Supplier<SqlDialect> dialectSupplier) {
        this.dialectSupplier = dialectSupplier;
    }

    @Override
    public void start(@NotNull CharSequence buffer, int startOffset, int endOffset, int initialState) {
        this.buffer = buffer;
        this.startOffset = startOffset;
        this.endOffset = endOffset;
        this.index = 0;
        if (startOffset >= endOffset) {
            this.segments = List.of();
            return;
        }
        SqlDialect dialect = dialectSupplier.get();
        List<Segment> out = new ArrayList<>();
        if (looksLikeXml(buffer, startOffset, endOffset)) {
            scanXmlWithEmbeddedSql(buffer, startOffset, endOffset, dialect, out);
        } else {
            appendSqlSpans(buffer, startOffset, endOffset, dialect, out);
        }
        this.segments = out;
    }

    private void scanXmlWithEmbeddedSql(@NotNull CharSequence buf,
                                        int start,
                                        int end,
                                        @NotNull SqlDialect dialect,
                                        @NotNull List<Segment> out) {
        XmlLexer xmlLexer = new XmlLexer();
        xmlLexer.start(buf, start, end, 0);
        IElementType tokenType;
        while ((tokenType = xmlLexer.getTokenType()) != null) {
            int tokStart = xmlLexer.getTokenStart();
            int tokEnd = xmlLexer.getTokenEnd();
            if (tokenType == XmlTokenType.XML_DATA_CHARACTERS) {
                appendSqlSpans(buf, tokStart, tokEnd, dialect, out);
            } else {
                out.add(new Segment(tokenType, tokStart, tokEnd));
            }
            xmlLexer.advance();
        }
    }

    private void appendSqlSpans(@NotNull CharSequence buf,
                                int start,
                                int end,
                                @NotNull SqlDialect dialect,
                                @NotNull List<Segment> out) {
        if (start >= end) {
            return;
        }
        List<TokenSpan> spans = sqlLexer.tokenizeWithSpans(buf.subSequence(start, end), dialect);
        for (TokenSpan span : spans) {
            int s = start + span.start();
            int e = start + span.end();
            IElementType mapped = span.type() == null
                ? TokenType.WHITE_SPACE
                : MyBatisXSqlTokenTypes.map(span.type(), buf, s, e);
            out.add(new Segment(mapped, s, e));
        }
    }

    private static boolean looksLikeXml(@NotNull CharSequence buf, int start, int end) {
        for (int i = start; i < end - 1; i++) {
            if (buf.charAt(i) == '<') {
                char next = buf.charAt(i + 1);
                if (Character.isLetter(next) || next == '/' || next == '!' || next == '?') {
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    public int getState() {
        return 0;
    }

    @Override
    public @Nullable IElementType getTokenType() {
        return index < segments.size() ? segments.get(index).type() : null;
    }

    @Override
    public int getTokenStart() {
        return index < segments.size() ? segments.get(index).start() : endOffset;
    }

    @Override
    public int getTokenEnd() {
        return index < segments.size() ? segments.get(index).end() : endOffset;
    }

    @Override
    public void advance() {
        if (index < segments.size()) {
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

    private record Segment(IElementType type, int start, int end) {
    }
}
