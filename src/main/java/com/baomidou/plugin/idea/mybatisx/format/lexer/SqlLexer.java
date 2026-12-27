package com.baomidou.plugin.idea.mybatisx.format.lexer;

import com.baomidou.plugin.idea.mybatisx.format.dialect.QuotePair;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlDialect;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Fault-tolerant SQL lexer with dialect awareness, MyBatis placeholder protection,
 * XML entity operator handling, compound keyword merging, and contextual disambiguation.
 */
public final class SqlLexer {
    public static final String MARKER_PREFIX = "\u0000MB_";
    public static final String INLINE_MARKER_PREFIX = "\u0000MB_INLINE_";
    public static final String BLOCK_MARKER_PREFIX = "\u0000MB_BLOCK_";
    public static final String TAG_OPEN_MARKER_PREFIX = "\u0000MB_TAG_OPEN_";
    public static final String TAG_CLOSE_MARKER_PREFIX = "\u0000MB_TAG_CLOSE_";
    public static final String OP_MARKER_PREFIX = "\u0000MB_OP_";
    public static final String MARKER_SUFFIX = "\u0000";

    private static final Set<String> DATA_TYPE_ARG_FOLLOWERS = Set.of(
        "CAST", "TRY_CAST", "SAFE_CAST", "CONVERT", "TRY_CONVERT"
    );

    private static final Set<String> TABLE_BEFORE_PAREN_KEYWORDS = Set.of(
        "INTO", "INSERT INTO", "TABLE", "CREATE TABLE", "ALTER TABLE", "DROP TABLE",
        "UPDATE", "JOIN", "INNER JOIN", "LEFT JOIN", "LEFT OUTER JOIN",
        "RIGHT JOIN", "RIGHT OUTER JOIN", "FULL JOIN", "FULL OUTER JOIN",
        "CROSS JOIN", "NATURAL JOIN", "FROM", "MERGE INTO",
        "VIEW", "CREATE VIEW", "CREATE MATERIALIZED VIEW",
        "INDEX", "KEY", "PRIMARY KEY", "FOREIGN KEY", "UNIQUE", "CONSTRAINT", "REFERENCES",
        "WITH", "RECURSIVE", "WITH RECURSIVE", "PROCEDURE", "TRIGGER", "PARTITION"
    );

    public static final class LexResult {
        private final List<SqlToken> tokens;
        private final boolean degraded;
        private final List<String> warnings;

        public LexResult(List<SqlToken> tokens, boolean degraded, List<String> warnings) {
            this.tokens = Collections.unmodifiableList(tokens);
            this.degraded = degraded;
            this.warnings = Collections.unmodifiableList(warnings);
        }

        public List<SqlToken> getTokens() {
            return tokens;
        }

        public boolean isDegraded() {
            return degraded;
        }

        public List<String> getWarnings() {
            return warnings;
        }
    }

    /**
     * Exact character span emitted by {@link #tokenizeWithSpans(CharSequence, SqlDialect)}.
     * A {@code null} {@link #type()} represents whitespace.
     */
    public record TokenSpan(SqlTokenType type, int start, int end) {
    }

    public LexResult tokenize(String sql, SqlDialect dialect, boolean preservePlaceholders) {
        if (sql == null || sql.isEmpty()) {
            return new LexResult(List.of(), false, List.of());
        }
        Scanner scanner = new Scanner(sql, dialect, preservePlaceholders, null, null);
        List<SqlToken> raw = scanner.scanAll();
        List<SqlToken> merged = mergeCompoundKeywords(raw, dialect);
        List<SqlToken> resolved = resolveContextualTokens(merged, dialect, false);
        return new LexResult(resolved, scanner.degraded, scanner.warnings);
    }

    /**
     * Tokenizes {@code sql} while preserving exact, contiguous character offsets covering
     * {@code [0, sql.length())} (including whitespace spans with {@code type == null}).
     * Intended for IDE syntax highlighting where offset fidelity is required.
     */
    public List<TokenSpan> tokenizeWithSpans(CharSequence sql, SqlDialect dialect) {
        if (sql == null || sql.isEmpty()) {
            return List.of();
        }
        String src = sql.toString();
        List<TokenSpan> spans = new ArrayList<>();
        List<Integer> tokenSpanIndexes = new ArrayList<>();
        Scanner scanner = new Scanner(src, dialect, true, spans, tokenSpanIndexes);
        List<SqlToken> raw = scanner.scanAll();
        List<SqlToken> resolved = resolveContextualTokens(raw, dialect, true);
        for (int i = 0; i < resolved.size() && i < tokenSpanIndexes.size(); i++) {
            int spanIdx = tokenSpanIndexes.get(i);
            TokenSpan prev = spans.get(spanIdx);
            SqlTokenType resolvedType = resolved.get(i).getType();
            if (prev.type() != resolvedType) {
                spans.set(spanIdx, new TokenSpan(resolvedType, prev.start(), prev.end()));
            }
        }
        return spans;
    }

    private static List<SqlToken> mergeCompoundKeywords(List<SqlToken> input, SqlDialect dialect) {
        if (input.isEmpty()) {
            return input;
        }
        int maxWords = 1;
        for (String ck : dialect.getCompoundKeywords()) {
            int count = ck.split(" ").length;
            if (count > maxWords) {
                maxWords = count;
            }
        }
        if (maxWords <= 1) {
            return input;
        }

        List<SqlToken> out = new ArrayList<>(input.size());
        int i = 0;
        while (i < input.size()) {
            SqlToken current = input.get(i);
            if (current.getType() != SqlTokenType.KEYWORD && current.getType() != SqlTokenType.IDENTIFIER) {
                out.add(current);
                i++;
                continue;
            }
            int matchedLen = 1;
            String matchedPhrase = null;
            int limit = Math.min(maxWords, input.size() - i);
            StringBuilder candidate = new StringBuilder(current.upperText());
            for (int span = 2; span <= limit; span++) {
                SqlToken next = input.get(i + span - 1);
                if (next.getType() != SqlTokenType.KEYWORD && next.getType() != SqlTokenType.IDENTIFIER) {
                    break;
                }
                // Do not merge into a dotted qualified name such as a.order
                if (i + span < input.size() && input.get(i + span).getType() == SqlTokenType.DOT) {
                    break;
                }
                if (i > 0 && input.get(i - 1).getType() == SqlTokenType.DOT) {
                    break;
                }
                candidate.append(' ').append(next.upperText());
                String phrase = candidate.toString();
                if (dialect.isCompoundKeyword(phrase)) {
                    matchedLen = span;
                    matchedPhrase = joinOriginalWords(input, i, span);
                }
            }
            if (matchedLen > 1) {
                out.add(new SqlToken(SqlTokenType.KEYWORD, matchedPhrase, current.isBlankLineBefore()));
                i += matchedLen;
            } else {
                out.add(current);
                i++;
            }
        }
        return out;
    }

    private static String joinOriginalWords(List<SqlToken> tokens, int start, int span) {
        StringBuilder sb = new StringBuilder();
        for (int k = 0; k < span; k++) {
            if (k > 0) {
                sb.append(' ');
            }
            sb.append(tokens.get(start + k).getText());
        }
        return sb.toString();
    }

    private static List<SqlToken> resolveContextualTokens(List<SqlToken> tokens,
                                                          SqlDialect dialect,
                                                          boolean recognizeCallSyntaxAsFunction) {
        List<SqlToken> out = new ArrayList<>(tokens);
        List<String> parenContextStack = new ArrayList<>();

        for (int i = 0; i < out.size(); i++) {
            SqlToken tok = out.get(i);
            if (tok.getType() == SqlTokenType.LPAREN) {
                String owner = i > 0 ? out.get(i - 1).upperText() : "";
                parenContextStack.add(owner);
                continue;
            }
            if (tok.getType() == SqlTokenType.RPAREN) {
                if (!parenContextStack.isEmpty()) {
                    parenContextStack.remove(parenContextStack.size() - 1);
                }
                continue;
            }
            if (!tok.isWordLike()) {
                continue;
            }

            SqlToken prev = prevSignificantToken(out, i);
            SqlToken next = nextSignificantToken(out, i);
            String upper = tok.upperText();

            // Qualified names (e.g. u.order or db.select) are identifiers,
            // except schema-qualified function calls (e.g. pg_catalog.json_array(x)) when highlighting.
            if (next != null && next.getType() == SqlTokenType.DOT) {
                out.set(i, tok.withType(SqlTokenType.IDENTIFIER));
                continue;
            }
            if (prev != null && prev.getType() == SqlTokenType.DOT) {
                if (recognizeCallSyntaxAsFunction
                    && next != null && next.getType() == SqlTokenType.LPAREN
                    && !isTableOrDeclarationBeforeParen(out, i)
                    && !isCteColumnListHeader(out, i)
                    && !dialect.isDisabledFunction(upper)) {
                    out.set(i, tok.withType(SqlTokenType.FUNCTION));
                } else {
                    out.set(i, tok.withType(SqlTokenType.IDENTIFIER));
                }
                continue;
            }

            // Column aliases after AS (unless inside CAST(x AS TYPE) or followed by '(' such as WITH cte AS ()
            if (prev != null && prev.getType() == SqlTokenType.KEYWORD && "AS".equals(prev.upperText())) {
                String currentParenOwner = parenContextStack.isEmpty() ? "" : parenContextStack.get(parenContextStack.size() - 1);
                if (DATA_TYPE_ARG_FOLLOWERS.contains(currentParenOwner)) {
                    out.set(i, tok.withType(SqlTokenType.DATA_TYPE));
                } else if (next == null || next.getType() != SqlTokenType.LPAREN) {
                    out.set(i, tok.withType(SqlTokenType.IDENTIFIER));
                }
                continue;
            }

            // Word followed by '('
            if (next != null && next.getType() == SqlTokenType.LPAREN) {
                if (isTableOrDeclarationBeforeParen(out, i) || isCteColumnListHeader(out, i)) {
                    out.set(i, tok.withType(SqlTokenType.IDENTIFIER));
                } else if (dialect.isFunction(upper)) {
                    out.set(i, tok.withType(SqlTokenType.FUNCTION));
                } else if (dialect.isDataType(upper)) {
                    out.set(i, tok.withType(SqlTokenType.DATA_TYPE));
                } else if (dialect.isKeyword(upper) || dialect.isCompoundKeyword(upper)) {
                    out.set(i, tok.withType(SqlTokenType.KEYWORD));
                } else if (recognizeCallSyntaxAsFunction && !dialect.isDisabledFunction(upper)) {
                    out.set(i, tok.withType(SqlTokenType.FUNCTION));
                } else {
                    // Preserve UDF/identifier casing while formatter keeps '(' attached
                    out.set(i, tok.withType(SqlTokenType.IDENTIFIER));
                }
                continue;
            }

            if (dialect.isKeyword(upper) || dialect.isCompoundKeyword(upper)) {
                out.set(i, tok.withType(SqlTokenType.KEYWORD));
            } else if (dialect.isDataType(upper)) {
                out.set(i, tok.withType(SqlTokenType.DATA_TYPE));
            } else if (dialect.isFunction(upper)) {
                // Niladic built-in functions like SYSDATE / CURRENT_TIMESTAMP / NOW
                out.set(i, tok.withType(SqlTokenType.FUNCTION));
            } else {
                out.set(i, tok.withType(SqlTokenType.IDENTIFIER));
            }
        }
        return out;
    }

    private static boolean isTableOrDeclarationBeforeParen(List<SqlToken> tokens, int idx) {
        int cur = idx;
        while (true) {
            int prevIdx = prevSignificantTokenIndex(tokens, cur);
            if (prevIdx < 0) {
                return false;
            }
            SqlToken prev = tokens.get(prevIdx);
            if (prev.getType() == SqlTokenType.DOT) {
                int qualIdx = prevSignificantTokenIndex(tokens, prevIdx);
                if (qualIdx < 0) {
                    return false;
                }
                cur = qualIdx;
                continue;
            }
            return prev.getType() == SqlTokenType.KEYWORD
                && TABLE_BEFORE_PAREN_KEYWORDS.contains(prev.upperText());
        }
    }

    private static boolean isCteColumnListHeader(List<SqlToken> tokens, int idx) {
        int lparenIdx = nextSignificantTokenIndex(tokens, idx);
        if (lparenIdx < 0 || tokens.get(lparenIdx).getType() != SqlTokenType.LPAREN) {
            return false;
        }
        int depth = 0;
        int rparenIdx = -1;
        for (int j = lparenIdx; j < tokens.size(); j++) {
            SqlTokenType t = tokens.get(j).getType();
            if (t == SqlTokenType.LPAREN) {
                depth++;
            } else if (t == SqlTokenType.RPAREN) {
                depth--;
                if (depth == 0) {
                    rparenIdx = j;
                    break;
                }
            }
        }
        if (rparenIdx < 0) {
            return false;
        }
        int afterCloseIdx = nextSignificantTokenIndex(tokens, rparenIdx);
        if (afterCloseIdx < 0) {
            return false;
        }
        SqlToken afterClose = tokens.get(afterCloseIdx);
        if (!"AS".equals(afterClose.upperText())) {
            return false;
        }
        int afterAsIdx = nextSignificantTokenIndex(tokens, afterCloseIdx);
        return afterAsIdx >= 0 && tokens.get(afterAsIdx).getType() == SqlTokenType.LPAREN;
    }

    private static int prevSignificantTokenIndex(List<SqlToken> tokens, int idx) {
        for (int j = idx - 1; j >= 0; j--) {
            if (!isIgnoredForContext(tokens.get(j).getType())) {
                return j;
            }
        }
        return -1;
    }

    private static int nextSignificantTokenIndex(List<SqlToken> tokens, int idx) {
        for (int j = idx + 1; j < tokens.size(); j++) {
            if (!isIgnoredForContext(tokens.get(j).getType())) {
                return j;
            }
        }
        return -1;
    }

    private static boolean isIgnoredForContext(SqlTokenType type) {
        return type == SqlTokenType.MYBATIS_TAG_OPEN
            || type == SqlTokenType.MYBATIS_TAG_CLOSE
            || type == SqlTokenType.MYBATIS_BLOCK_TAG
            || type == SqlTokenType.LINE_COMMENT
            || type == SqlTokenType.BLOCK_COMMENT;
    }

    private static SqlToken prevSignificantToken(List<SqlToken> tokens, int idx) {
        for (int j = idx - 1; j >= 0; j--) {
            SqlToken t = tokens.get(j);
            if (!isIgnoredForContext(t.getType())) {
                return t;
            }
        }
        return null;
    }

    private static SqlToken nextSignificantToken(List<SqlToken> tokens, int idx) {
        for (int j = idx + 1; j < tokens.size(); j++) {
            SqlToken t = tokens.get(j);
            if (!isIgnoredForContext(t.getType())) {
                return t;
            }
        }
        return null;
    }

    private static final class Scanner {
        private final String src;
        private final int len;
        private final SqlDialect dialect;
        private final boolean preservePlaceholders;
        private final List<TokenSpan> spans;
        private final List<Integer> tokenSpanIndexes;
        private int pos;
        private boolean degraded;
        private final List<String> warnings = new ArrayList<>();

        Scanner(String src,
                SqlDialect dialect,
                boolean preservePlaceholders,
                List<TokenSpan> spans,
                List<Integer> tokenSpanIndexes) {
            this.src = src;
            this.len = src.length();
            this.dialect = dialect;
            this.preservePlaceholders = preservePlaceholders;
            this.spans = spans;
            this.tokenSpanIndexes = tokenSpanIndexes;
        }

        private void emitToken(List<SqlToken> tokens, SqlToken token, int tokenStart) {
            tokens.add(token);
            if (spans != null && tokenSpanIndexes != null) {
                tokenSpanIndexes.add(spans.size());
                spans.add(new TokenSpan(token.getType(), tokenStart, pos));
            }
        }

        List<SqlToken> scanAll() {
            List<SqlToken> tokens = new ArrayList<>();
            while (pos < len) {
                int wsStart = pos;
                boolean blankLineBefore = skipWhitespaceAndDetectBlankLine();
                if (spans != null && pos > wsStart) {
                    spans.add(new TokenSpan(null, wsStart, pos));
                }
                if (pos >= len) {
                    break;
                }
                int tokStart = pos;
                char c = src.charAt(pos);

                // Synthetic placeholders injected by MyBatis XML processor
                if (c == '\u0000' && src.startsWith(MARKER_PREFIX, pos)) {
                    emitToken(tokens, scanSyntheticMarker(blankLineBefore), tokStart);
                    continue;
                }

                // MyBatis placeholders #{...} and ${...}
                if ((c == '#' || c == '$') && pos + 1 < len && src.charAt(pos + 1) == '{') {
                    emitToken(tokens, scanMybatisPlaceholder(blankLineBefore), tokStart);
                    continue;
                }

                // XML escaped comparison operators (&lt;=, &gt;=, &lt;&gt;, &lt;, &gt;)
                // In highlighting mode (spans != null), also keep other XML entities (&amp;, &#62;, &#x3E;, etc.)
                // intact so numeric entities do not turn the rest of the line into a MySQL '#' comment.
                if (c == '&') {
                    String xmlOp = matchXmlEntityOperator();
                    if (xmlOp == null && spans != null) {
                        xmlOp = matchAnyXmlEntity();
                    }
                    if (xmlOp != null) {
                        pos += xmlOp.length();
                        emitToken(tokens, new SqlToken(SqlTokenType.OPERATOR, xmlOp, blankLineBefore), tokStart);
                        continue;
                    }
                }

                // Line comments (-- or dialect-specific # )
                if (c == '-' && pos + 1 < len && src.charAt(pos + 1) == '-') {
                    emitToken(tokens, scanLineComment(blankLineBefore), tokStart);
                    continue;
                }
                if (c == '#' && dialect.isSupportsHashLineComment()) {
                    emitToken(tokens, scanLineComment(blankLineBefore), tokStart);
                    continue;
                }

                // Block comment /* ... */
                if (c == '/' && pos + 1 < len && src.charAt(pos + 1) == '*') {
                    emitToken(tokens, scanBlockComment(blankLineBefore), tokStart);
                    continue;
                }

                // Dollar-quoted strings $$...$$ or $tag$...$tag$
                if (c == '$' && dialect.isSupportsDollarQuotedStrings()) {
                    String tag = matchDollarTag();
                    if (tag != null) {
                        emitToken(tokens, scanDollarQuotedString(tag, blankLineBefore), tokStart);
                        continue;
                    }
                }

                // Prefixed strings: N'...', E'...', X'...', B'...', Oracle q'[...]'
                if ((c == 'q' || c == 'Q') && pos + 2 < len && src.charAt(pos + 1) == '\'') {
                    emitToken(tokens, scanOracleQQuote(blankLineBefore), tokStart);
                    continue;
                }
                if ((c == 'n' || c == 'N' || c == 'e' || c == 'E' || c == 'x' || c == 'X' || c == 'b' || c == 'B')
                    && pos + 1 < len && dialect.isStringQuote(src.charAt(pos + 1))) {
                    emitToken(tokens, scanPrefixedStringLiteral(blankLineBefore), tokStart);
                    continue;
                }

                // Quoted identifier vs bracket subscript vs string literal
                QuotePair idQuote = dialect.findIdentifierQuoteByOpen(c);
                if (idQuote != null) {
                    if (c == '[' && isLikelyArraySubscript(tokens)) {
                        pos++;
                        emitToken(tokens, new SqlToken(SqlTokenType.LBRACKET, "[", blankLineBefore), tokStart);
                        continue;
                    }
                    emitToken(tokens, scanDelimited(idQuote.getOpen(), idQuote.getClose(), SqlTokenType.QUOTED_IDENTIFIER, blankLineBefore), tokStart);
                    continue;
                }

                if (dialect.isStringQuote(c)) {
                    emitToken(tokens, scanStringLiteral(c, blankLineBefore), tokStart);
                    continue;
                }

                if (c == ']') {
                    pos++;
                    emitToken(tokens, new SqlToken(SqlTokenType.RBRACKET, "]", blankLineBefore), tokStart);
                    continue;
                }
                if (c == '[') {
                    pos++;
                    emitToken(tokens, new SqlToken(SqlTokenType.LBRACKET, "[", blankLineBefore), tokStart);
                    continue;
                }

                // Punctuation
                if (c == ',') {
                    pos++;
                    emitToken(tokens, new SqlToken(SqlTokenType.COMMA, ",", blankLineBefore), tokStart);
                    continue;
                }
                if (c == '.') {
                    pos++;
                    emitToken(tokens, new SqlToken(SqlTokenType.DOT, ".", blankLineBefore), tokStart);
                    continue;
                }
                if (c == '(') {
                    pos++;
                    emitToken(tokens, new SqlToken(SqlTokenType.LPAREN, "(", blankLineBefore), tokStart);
                    continue;
                }
                if (c == ')') {
                    pos++;
                    emitToken(tokens, new SqlToken(SqlTokenType.RPAREN, ")", blankLineBefore), tokStart);
                    continue;
                }
                if (c == ';') {
                    pos++;
                    emitToken(tokens, new SqlToken(SqlTokenType.SEMICOLON, ";", blankLineBefore), tokStart);
                    continue;
                }

                // Numbers
                if (Character.isDigit(c)) {
                    emitToken(tokens, scanNumber(blankLineBefore), tokStart);
                    continue;
                }

                // Words / identifiers / keywords (include @var or :namedParam in T-SQL / Oracle)
                if (isWordStart(c) || ((c == '@' || c == ':') && pos + 1 < len && isWordStart(src.charAt(pos + 1)))) {
                    if (c == ':' && pos + 1 < len && src.charAt(pos + 1) == ':') {
                        pos += 2;
                        emitToken(tokens, new SqlToken(SqlTokenType.OPERATOR, "::", blankLineBefore), tokStart);
                        continue;
                    }
                    if (c == ':' && pos + 1 < len && src.charAt(pos + 1) == '=') {
                        pos += 2;
                        emitToken(tokens, new SqlToken(SqlTokenType.OPERATOR, ":=", blankLineBefore), tokStart);
                        continue;
                    }
                    emitToken(tokens, scanWord(blankLineBefore), tokStart);
                    continue;
                }

                // Multi-char & single-char operators
                String op = scanOperator();
                emitToken(tokens, new SqlToken(SqlTokenType.OPERATOR, op, blankLineBefore), tokStart);
            }
            return tokens;
        }

        private boolean skipWhitespaceAndDetectBlankLine() {
            int newlines = 0;
            while (pos < len) {
                char c = src.charAt(pos);
                if (c == '\n') {
                    newlines++;
                    pos++;
                } else if (c == '\r') {
                    newlines++;
                    pos++;
                    if (pos < len && src.charAt(pos) == '\n') {
                        pos++;
                    }
                } else if (Character.isWhitespace(c)) {
                    pos++;
                } else {
                    break;
                }
            }
            return newlines >= 2;
        }

        private SqlToken scanSyntheticMarker(boolean blankLineBefore) {
            int end = src.indexOf(MARKER_SUFFIX, pos + MARKER_PREFIX.length());
            if (end < 0) {
                pos = len;
                degraded = true;
                return new SqlToken(SqlTokenType.IDENTIFIER, src.substring(pos), blankLineBefore);
            }
            String tokenText = src.substring(pos, end + 1);
            pos = end + 1;
            if (tokenText.startsWith(INLINE_MARKER_PREFIX)) {
                return new SqlToken(SqlTokenType.MYBATIS_INLINE_TAG, tokenText, blankLineBefore);
            }
            if (tokenText.startsWith(TAG_OPEN_MARKER_PREFIX)) {
                return new SqlToken(SqlTokenType.MYBATIS_TAG_OPEN, tokenText, blankLineBefore);
            }
            if (tokenText.startsWith(TAG_CLOSE_MARKER_PREFIX)) {
                return new SqlToken(SqlTokenType.MYBATIS_TAG_CLOSE, tokenText, blankLineBefore);
            }
            if (tokenText.startsWith(BLOCK_MARKER_PREFIX)) {
                return new SqlToken(SqlTokenType.MYBATIS_BLOCK_TAG, tokenText, blankLineBefore);
            }
            if (tokenText.startsWith(OP_MARKER_PREFIX)) {
                return new SqlToken(SqlTokenType.OPERATOR, tokenText, blankLineBefore);
            }
            return new SqlToken(SqlTokenType.IDENTIFIER, tokenText, blankLineBefore);
        }

        private SqlToken scanMybatisPlaceholder(boolean blankLineBefore) {
            int start = pos;
            pos += 2; // skip #{ or ${
            int depth = 1;
            char activeQuote = 0;
            while (pos < len && depth > 0) {
                char c = src.charAt(pos);
                if (activeQuote != 0) {
                    if (c == '\\' && pos + 1 < len) {
                        pos += 2;
                        continue;
                    }
                    if (c == activeQuote) {
                        activeQuote = 0;
                    }
                    pos++;
                } else {
                    if (c == '\'' || c == '"') {
                        activeQuote = c;
                    } else if (c == '{') {
                        depth++;
                    } else if (c == '}') {
                        depth--;
                    }
                    pos++;
                }
            }
            if (depth > 0) {
                degraded = true;
                warnings.add("Unterminated MyBatis placeholder starting at index " + start);
            }
            String raw = src.substring(start, pos);
            if (!preservePlaceholders && raw.length() >= 3 && raw.endsWith("}")) {
                String prefix = raw.substring(0, 2);
                String body = normalizePlaceholderBody(raw.substring(2, raw.length() - 1));
                raw = prefix + body + "}";
            }
            return new SqlToken(SqlTokenType.MYBATIS_PLACEHOLDER, raw, blankLineBefore);
        }

        private static String normalizePlaceholderBody(String body) {
            String trimmed = body.trim();
            if (trimmed.isEmpty()) {
                return "";
            }
            StringBuilder sb = new StringBuilder(trimmed.length());
            char activeQuote = 0;
            boolean pendingSpace = false;
            for (int i = 0; i < trimmed.length(); i++) {
                char c = trimmed.charAt(i);
                if (activeQuote != 0) {
                    sb.append(c);
                    if (c == '\\' && i + 1 < trimmed.length()) {
                        sb.append(trimmed.charAt(++i));
                    } else if (c == activeQuote) {
                        activeQuote = 0;
                    }
                    continue;
                }
                if (c == '\'' || c == '"') {
                    if (pendingSpace && sb.length() > 0) {
                        sb.append(' ');
                    }
                    pendingSpace = false;
                    activeQuote = c;
                    sb.append(c);
                } else if (Character.isWhitespace(c)) {
                    pendingSpace = true;
                } else if (c == ',') {
                    pendingSpace = false;
                    sb.append(", ");
                } else if (c == '=') {
                    pendingSpace = false;
                    sb.append('=');
                } else {
                    if (pendingSpace && sb.length() > 0) {
                        char prev = sb.charAt(sb.length() - 1);
                        if (prev != ' ' && prev != '=' && prev != '(' && c != ')') {
                            sb.append(' ');
                        }
                    }
                    pendingSpace = false;
                    sb.append(c);
                }
            }
            return sb.toString().trim();
        }

        private String matchXmlEntityOperator() {
            String lower = src.substring(pos, Math.min(len, pos + 10)).toLowerCase(Locale.ROOT);
            if (lower.startsWith("&lt;&gt;")) return src.substring(pos, pos + 8);
            if (lower.startsWith("&lt;=")) return src.substring(pos, pos + 5);
            if (lower.startsWith("&gt;=")) return src.substring(pos, pos + 5);
            if (lower.startsWith("&lt;")) return src.substring(pos, pos + 4);
            if (lower.startsWith("&gt;")) return src.substring(pos, pos + 4);
            return null;
        }

        private String matchAnyXmlEntity() {
            int i = pos + 1;
            if (i >= len) {
                return null;
            }
            char first = src.charAt(i);
            if (first == '#') {
                i++;
                if (i >= len) {
                    return null;
                }
                if (src.charAt(i) == 'x' || src.charAt(i) == 'X') {
                    i++;
                    int hexStart = i;
                    while (i < len && isHexDigit(src.charAt(i))) {
                        i++;
                    }
                    if (i == hexStart || i >= len || src.charAt(i) != ';') {
                        return null;
                    }
                    return src.substring(pos, i + 1);
                }
                int digitStart = i;
                while (i < len && src.charAt(i) >= '0' && src.charAt(i) <= '9') {
                    i++;
                }
                if (i == digitStart || i >= len || src.charAt(i) != ';') {
                    return null;
                }
                return src.substring(pos, i + 1);
            }
            if (!Character.isLetter(first)) {
                return null;
            }
            i++;
            while (i < len) {
                char ch = src.charAt(i);
                if (Character.isLetterOrDigit(ch) || ch == '_' || ch == '.' || ch == '-') {
                    i++;
                } else {
                    break;
                }
            }
            if (i >= len || src.charAt(i) != ';') {
                return null;
            }
            return src.substring(pos, i + 1);
        }

        private static boolean isHexDigit(char ch) {
            return (ch >= '0' && ch <= '9')
                || (ch >= 'a' && ch <= 'f')
                || (ch >= 'A' && ch <= 'F');
        }

        private SqlToken scanLineComment(boolean blankLineBefore) {
            int start = pos;
            while (pos < len && src.charAt(pos) != '\n' && src.charAt(pos) != '\r') {
                pos++;
            }
            return new SqlToken(SqlTokenType.LINE_COMMENT, src.substring(start, pos), blankLineBefore);
        }

        private SqlToken scanBlockComment(boolean blankLineBefore) {
            int start = pos;
            int close = src.indexOf("*/", pos + 2);
            if (close < 0) {
                pos = len;
                degraded = true;
                warnings.add("Unterminated block comment starting at index " + start);
            } else {
                pos = close + 2;
            }
            return new SqlToken(SqlTokenType.BLOCK_COMMENT, src.substring(start, pos), blankLineBefore);
        }

        private String matchDollarTag() {
            int i = pos + 1;
            while (i < len) {
                char c = src.charAt(i);
                if (c == '$') {
                    return src.substring(pos, i + 1);
                }
                if (!Character.isLetterOrDigit(c) && c != '_') {
                    return null;
                }
                i++;
            }
            return null;
        }

        private SqlToken scanDollarQuotedString(String tag, boolean blankLineBefore) {
            int start = pos;
            int close = src.indexOf(tag, pos + tag.length());
            if (close < 0) {
                pos = len;
                degraded = true;
                warnings.add("Unterminated dollar-quoted string " + tag);
            } else {
                pos = close + tag.length();
            }
            return new SqlToken(SqlTokenType.STRING_LITERAL, src.substring(start, pos), blankLineBefore);
        }

        private SqlToken scanOracleQQuote(boolean blankLineBefore) {
            int start = pos;
            pos += 2; // skip q'
            if (pos >= len) {
                degraded = true;
                return new SqlToken(SqlTokenType.STRING_LITERAL, src.substring(start), blankLineBefore);
            }
            char open = src.charAt(pos++);
            char close = switch (open) {
                case '[' -> ']';
                case '{' -> '}';
                case '(' -> ')';
                case '<' -> '>';
                default -> open;
            };
            String terminator = close + "'";
            int end = src.indexOf(terminator, pos);
            if (end < 0) {
                pos = len;
                degraded = true;
                warnings.add("Unterminated Oracle q-quote literal starting at index " + start);
            } else {
                pos = end + 2;
            }
            return new SqlToken(SqlTokenType.STRING_LITERAL, src.substring(start, pos), blankLineBefore);
        }

        private SqlToken scanPrefixedStringLiteral(boolean blankLineBefore) {
            int start = pos;
            pos++; // skip prefix letter
            char quote = src.charAt(pos);
            SqlToken body = scanStringLiteral(quote, blankLineBefore);
            return new SqlToken(SqlTokenType.STRING_LITERAL, src.charAt(start) + body.getText(), blankLineBefore);
        }

        private SqlToken scanStringLiteral(char quote, boolean blankLineBefore) {
            int start = pos;
            pos++;
            while (pos < len) {
                char c = src.charAt(pos++);
                if (c == '\\' && pos < len) {
                    pos++;
                    continue;
                }
                if (c == quote) {
                    if (pos < len && src.charAt(pos) == quote) {
                        pos++;
                        continue;
                    }
                    return new SqlToken(SqlTokenType.STRING_LITERAL, src.substring(start, pos), blankLineBefore);
                }
            }
            degraded = true;
            warnings.add("Unterminated string literal starting at index " + start);
            return new SqlToken(SqlTokenType.STRING_LITERAL, src.substring(start), blankLineBefore);
        }

        private SqlToken scanDelimited(char open, char close, SqlTokenType type, boolean blankLineBefore) {
            int start = pos;
            pos++;
            while (pos < len) {
                char c = src.charAt(pos++);
                if (c == close) {
                    if (open == close && pos < len && src.charAt(pos) == close) {
                        pos++;
                        continue;
                    }
                    return new SqlToken(type, src.substring(start, pos), blankLineBefore);
                }
            }
            degraded = true;
            warnings.add("Unterminated quoted identifier starting at index " + start);
            return new SqlToken(type, src.substring(start), blankLineBefore);
        }

        private static boolean isLikelyArraySubscript(List<SqlToken> previousTokens) {
            if (previousTokens.isEmpty()) {
                return false;
            }
            SqlToken prev = previousTokens.get(previousTokens.size() - 1);
            return prev.getType() == SqlTokenType.IDENTIFIER
                || prev.getType() == SqlTokenType.QUOTED_IDENTIFIER
                || prev.getType() == SqlTokenType.RPAREN
                || prev.getType() == SqlTokenType.RBRACKET;
        }

        private SqlToken scanNumber(boolean blankLineBefore) {
            int start = pos;
            if (src.charAt(pos) == '0' && pos + 1 < len && (src.charAt(pos + 1) == 'x' || src.charAt(pos + 1) == 'X')) {
                pos += 2;
                while (pos < len && isHexDigit(src.charAt(pos))) {
                    pos++;
                }
                return new SqlToken(SqlTokenType.NUMBER_LITERAL, src.substring(start, pos), blankLineBefore);
            }
            while (pos < len && Character.isDigit(src.charAt(pos))) {
                pos++;
            }
            if (pos + 1 < len && src.charAt(pos) == '.' && Character.isDigit(src.charAt(pos + 1))) {
                pos++;
                while (pos < len && Character.isDigit(src.charAt(pos))) {
                    pos++;
                }
            }
            if (pos < len && (src.charAt(pos) == 'e' || src.charAt(pos) == 'E')) {
                int expPos = pos + 1;
                if (expPos < len && (src.charAt(expPos) == '+' || src.charAt(expPos) == '-')) {
                    expPos++;
                }
                if (expPos < len && Character.isDigit(src.charAt(expPos))) {
                    pos = expPos;
                    while (pos < len && Character.isDigit(src.charAt(pos))) {
                        pos++;
                    }
                }
            }
            // Keep malformed digit-prefixed identifiers (e.g. u.1234if1d) intact instead of
            // splitting them into NUMBER_LITERAL + IDENTIFIER and inserting a space when formatting.
            if (pos < len && isWordPart(src.charAt(pos))) {
                while (pos < len && isWordPart(src.charAt(pos))) {
                    pos++;
                }
                return new SqlToken(SqlTokenType.IDENTIFIER, src.substring(start, pos), blankLineBefore);
            }
            return new SqlToken(SqlTokenType.NUMBER_LITERAL, src.substring(start, pos), blankLineBefore);
        }

        private SqlToken scanWord(boolean blankLineBefore) {
            int start = pos;
            if (src.charAt(pos) == '@' || src.charAt(pos) == ':') {
                pos++;
                while (pos < len && (isWordPart(src.charAt(pos)) || src.charAt(pos) == '@')) {
                    pos++;
                }
                return new SqlToken(SqlTokenType.IDENTIFIER, src.substring(start, pos), blankLineBefore);
            }
            while (pos < len && isWordPart(src.charAt(pos))) {
                pos++;
            }
            String word = src.substring(start, pos);
            String upper = word.toUpperCase(Locale.ROOT);
            SqlTokenType type = dialect.isKeyword(upper)
                ? SqlTokenType.KEYWORD
                : (dialect.isDataType(upper)
                    ? SqlTokenType.DATA_TYPE
                    : (dialect.isFunction(upper) ? SqlTokenType.FUNCTION : SqlTokenType.IDENTIFIER));
            return new SqlToken(type, word, blankLineBefore);
        }

        private String scanOperator() {
            String remaining = src.substring(pos, Math.min(len, pos + 3));
            for (String op3 : new String[]{"<=>", "#>>", "->>"}) {
                if (remaining.startsWith(op3)) {
                    pos += 3;
                    return op3;
                }
            }
            if (pos + 1 < len) {
                String op2 = src.substring(pos, pos + 2);
                for (String known2 : new String[]{"<=", ">=", "<>", "!=", "::", ":=", "||", "->", "#>", "@>", "<@", "<<", ">>", "+=", "-=", "*=", "/="}) {
                    if (known2.equals(op2)) {
                        pos += 2;
                        return op2;
                    }
                }
            }
            return String.valueOf(src.charAt(pos++));
        }

        private static boolean isWordStart(char c) {
            return Character.isLetter(c) || c == '_';
        }

        private static boolean isWordPart(char c) {
            return Character.isLetterOrDigit(c) || c == '_' || c == '$';
        }
    }
}
