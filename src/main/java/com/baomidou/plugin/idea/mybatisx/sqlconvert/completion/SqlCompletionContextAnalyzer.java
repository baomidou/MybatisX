package com.baomidou.plugin.idea.mybatisx.sqlconvert.completion;

import com.baomidou.plugin.idea.mybatisx.format.dialect.BuiltInDialects;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlDialect;
import com.baomidou.plugin.idea.mybatisx.format.lexer.SqlLexer;
import com.baomidou.plugin.idea.mybatisx.format.lexer.SqlLexer.TokenSpan;
import com.baomidou.plugin.idea.mybatisx.format.lexer.SqlTokenType;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.SqlCompletionContext.CteDef;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.SqlCompletionContext.Kind;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.SqlCompletionContext.TableRef;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Pure-Java, fault-tolerant analyzer that inspects SQL text around the caret to determine
 * completion context (table/view/schema, qualified columns, aliases, CTEs, INSERT column list,
 * data types, clause continuations, keywords, functions).
 * <p>
 * Reuses {@link SqlLexer} and {@link SqlDialect} from the formatter engine and contains zero
 * IntelliJ / {@code com.intellij.database.*} dependencies.
 */
public final class SqlCompletionContextAnalyzer {

    private static final SqlLexer LEXER = new SqlLexer();

    private static final Set<String> TABLE_CLAUSE_STOP_KEYWORDS = Set.of(
        "WHERE", "ON", "USING", "JOIN", "STRAIGHT_JOIN", "LEFT", "RIGHT", "INNER", "FULL", "CROSS", "NATURAL", "OUTER",
        "GROUP", "ORDER", "HAVING", "LIMIT", "OFFSET", "FETCH", "UNION", "INTERSECT", "EXCEPT", "MINUS",
        "SET", "VALUES", "VALUE", "FOR", "WINDOW", "QUALIFY", "RETURNING", "INTO", "SELECT", "FROM",
        "WHEN", "THEN", "ELSE", "END", "CONNECT", "START", "PIVOT", "UNPIVOT", "APPLY", "LATERAL",
        "FORCE", "USE", "IGNORE", "DUPLICATE", "CONFLICT", "DO", "OUTPUT", "OPTION"
    );

    private static final Set<String> ALIAS_FORBIDDEN_KEYWORDS = Set.of(
        "WHERE", "ON", "USING", "JOIN", "STRAIGHT_JOIN", "LEFT", "RIGHT", "INNER", "FULL", "CROSS", "NATURAL", "OUTER",
        "GROUP", "ORDER", "HAVING", "LIMIT", "OFFSET", "FETCH", "UNION", "INTERSECT", "EXCEPT", "MINUS",
        "SET", "VALUES", "VALUE", "FOR", "WINDOW", "QUALIFY", "RETURNING", "INTO", "SELECT", "FROM",
        "AND", "OR", "XOR", "NOT", "WHEN", "THEN", "ELSE", "END", "IS", "IN", "LIKE", "ILIKE", "BETWEEN",
        "EXISTS", "CASE", "CAST", "WITH", "RECURSIVE", "FORCE", "USE", "IGNORE", "DUPLICATE",
        "CONFLICT", "DO", "OUTPUT", "PIVOT", "UNPIVOT", "CONNECT", "START", "APPLY", "LATERAL",
        "INSERT", "UPDATE", "DELETE", "REPLACE", "MERGE", "CREATE", "ALTER", "DROP", "TRUNCATE",
        "SHOW", "DESC", "DESCRIBE", "EXPLAIN", "ONLY", "TABLE", "VIEW", "INDEX", "SCHEMA"
    );

    private static final Set<String> KEYWORD_ONLY_LEADERS = Set.of(
        "INSERT", "REPLACE", "MERGE", "DELETE",
        "LEFT", "RIGHT", "INNER", "FULL", "CROSS", "NATURAL", "OUTER",
        "GROUP", "ORDER", "PARTITION",
        "IS", "FOR", "CREATE", "ALTER", "DROP", "TRUNCATE",
        "UNION", "INTERSECT", "EXCEPT", "SIMILAR", "CONNECT", "START"
    );

    private static final Set<String> TABLE_INTRO_KEYWORDS = Set.of(
        "FROM", "JOIN", "STRAIGHT_JOIN", "INTO"
    );

    private static final Set<String> VALUE_END_KEYWORDS = Set.of(
        "NULL", "TRUE", "FALSE", "UNKNOWN", "CURRENT_DATE", "CURRENT_TIME", "CURRENT_TIMESTAMP",
        "SYSDATE", "SYSTIMESTAMP", "ROWNUM", "ROWID"
    );

    private static final Set<String> DATA_TYPE_FUNCTIONS = Set.of(
        "CAST", "TRY_CAST", "SAFE_CAST"
    );

    private static final Set<String> CONVERT_FUNCTIONS = Set.of(
        "CONVERT", "TRY_CONVERT"
    );

    private static final Set<String> DDL_COLUMN_TYPE_KEYWORDS = Set.of(
        "ADD", "MODIFY", "CHANGE", "COLUMN"
    );

    private SqlCompletionContextAnalyzer() {
    }

    private record SigToken(SqlTokenType type, int start, int end, String raw, String upper) {
        boolean isWord() {
            return type == SqlTokenType.IDENTIFIER
                || type == SqlTokenType.QUOTED_IDENTIFIER
                || type == SqlTokenType.KEYWORD
                || type == SqlTokenType.FUNCTION
                || type == SqlTokenType.DATA_TYPE;
        }

        boolean isIdentOrQuoted() {
            return type == SqlTokenType.IDENTIFIER || type == SqlTokenType.QUOTED_IDENTIFIER;
        }

        boolean isKeyword(String kw) {
            return type == SqlTokenType.KEYWORD && upper.equals(kw);
        }

        String unquoted() {
            return stripQuotes(raw);
        }
    }

    private enum Clause {
        NONE,
        SELECT,
        FROM,
        JOIN,
        ON,
        WHERE,
        GROUP_BY,
        HAVING,
        ORDER_BY,
        LIMIT,
        SET,
        VALUES,
        INSERT_INTO,
        UPDATE,
        DELETE,
        DDL
    }

    private enum FrameKind {
        SUBQUERY,
        INSERT_COLUMNS,
        CAST_TYPE,
        CONVERT_FUNC,
        EXPR,
        DDL_COLUMNS
    }

    private static final class ParenFrame {
        final FrameKind frameKind;
        final @Nullable String tableName;
        Clause clause = Clause.NONE;
        boolean inFromList;
        int commaCount;
        boolean sawAs;

        ParenFrame(FrameKind frameKind, @Nullable String tableName) {
            this.frameKind = frameKind;
            this.tableName = tableName;
        }
    }

    public static boolean isInsideLiteralOrCommentOrPlaceholder(@Nullable String sql,
                                                                 int caretOffset,
                                                                 @Nullable SqlDialect dialect) {
        if (sql == null || sql.isEmpty()) {
            return false;
        }
        SqlDialect effectiveDialect = dialect != null ? dialect : BuiltInDialects.ansi();
        int clamped = Math.max(0, Math.min(caretOffset, sql.length()));
        List<TokenSpan> spans = LEXER.tokenizeWithSpans(sql, effectiveDialect);
        return isSuppressedAt(sql, spans, clamped);
    }

    public static @NotNull SqlCompletionContext analyze(@Nullable String fullSql,
                                                        int caretOffset,
                                                        @Nullable SqlDialect dialect) {
        String text = fullSql == null ? "" : fullSql;
        SqlDialect effectiveDialect = dialect != null ? dialect : BuiltInDialects.ansi();
        int clampedCaret = Math.max(0, Math.min(caretOffset, text.length()));

        List<TokenSpan> fullSpans = LEXER.tokenizeWithSpans(text, effectiveDialect);
        if (isSuppressedAt(text, fullSpans, clampedCaret)) {
            return SqlCompletionContext.suppressed();
        }

        // Isolate the single SQL statement enclosing caretOffset (split on top-level ';')
        int stmtStart = 0;
        int stmtEnd = text.length();
        for (TokenSpan span : fullSpans) {
            if (span.type() == SqlTokenType.SEMICOLON) {
                if (span.end() <= clampedCaret) {
                    stmtStart = span.end();
                } else if (span.start() >= clampedCaret) {
                    stmtEnd = span.start();
                    break;
                }
            }
        }
        String stmtText = text.substring(stmtStart, stmtEnd);
        int localCaret = clampedCaret - stmtStart;

        PrefixParse parsed = parsePrefixAndQualifiers(stmtText, localCaret);
        // When the caret sits right after a trailing '.' (e.g. "SELECT tp.| FROM tbl tp"),
        // mask that single dot with a space so SqlLexer does not reclassify the following
        // clause keyword (FROM/JOIN/WHERE/SET/...) as an identifier.
        String tokenizableStmt = stmtText;
        if (parsed.qualifier != null && parsed.prefix.isEmpty() && parsed.quoteChar == 0) {
            int dotPos = skipHorizontalWhitespaceBack(stmtText, localCaret) - 1;
            if (dotPos >= 0 && stmtText.charAt(dotPos) == '.') {
                tokenizableStmt = stmtText.substring(0, dotPos) + ' ' + stmtText.substring(dotPos + 1);
            }
        }
        List<TokenSpan> stmtSpans = LEXER.tokenizeWithSpans(tokenizableStmt, effectiveDialect);
        List<SigToken> allTokens = extractSignificantTokens(stmtText, stmtSpans);
        List<SigToken> beforeTokens = new ArrayList<>();
        for (SigToken tok : allTokens) {
            if (tok.end() <= parsed.exprStartOffset) {
                beforeTokens.add(tok);
            } else {
                break;
            }
        }

        List<CteDef> cteDefs = new ArrayList<>(parseCteDefs(allTokens));
        List<TableRef> tableRefs = parseTableRefs(allTokens, parsed.exprStartOffset, localCaret, effectiveDialect, cteDefs);

        if (beforeTokens.isEmpty()) {
            if (parsed.qualifier != null) {
                return new SqlCompletionContext(
                    Kind.QUALIFIED_COLUMN, parsed.prefix, parsed.quoteChar,
                    parsed.qualifier, parsed.secondQualifier, null, null,
                    tableRefs, cteDefs, false, false
                );
            }
            return new SqlCompletionContext(
                Kind.STATEMENT_START, parsed.prefix, parsed.quoteChar,
                null, null, null, null,
                tableRefs, cteDefs, false, false
            );
        }

        // Walk beforeTokens to compute active clause & paren context
        Deque<ParenFrame> frames = new ArrayDeque<>();
        ParenFrame top = new ParenFrame(FrameKind.SUBQUERY, null);
        frames.push(top);

        for (int i = 0; i < beforeTokens.size(); i++) {
            SigToken tok = beforeTokens.get(i);
            SigToken prev = i > 0 ? beforeTokens.get(i - 1) : null;
            SigToken prev2 = i > 1 ? beforeTokens.get(i - 2) : null;
            ParenFrame cur = frames.peek();

            if (tok.type() == SqlTokenType.LPAREN) {
                ParenFrame nextFrame = createParenFrame(prev, prev2, cur);
                frames.push(nextFrame);
                continue;
            }
            if (tok.type() == SqlTokenType.RPAREN) {
                if (frames.size() > 1) {
                    frames.pop();
                }
                continue;
            }
            if (tok.type() == SqlTokenType.COMMA) {
                cur.commaCount++;
                cur.sawAs = false;
                continue;
            }
            if (tok.isKeyword("AS")) {
                cur.sawAs = true;
                continue;
            }
            if (tok.type() == SqlTokenType.KEYWORD || tok.isWord()) {
                updateClauseState(cur, tok, prev, prev2);
            }
        }

        ParenFrame activeFrame = frames.peek();
        SigToken last = beforeTokens.get(beforeTokens.size() - 1);
        SigToken prevLast = beforeTokens.size() >= 2 ? beforeTokens.get(beforeTokens.size() - 2) : null;
        boolean inSelectList = activeFrame.clause == Clause.SELECT;
        boolean inSetClause = activeFrame.clause == Clause.SET;

        // 1. Qualified expression after '.'
        if (parsed.qualifier != null) {
            boolean tablePos = isExpectingTablePosition(activeFrame, last, prevLast);
            return new SqlCompletionContext(
                tablePos ? Kind.QUALIFIED_TABLE : Kind.QUALIFIED_COLUMN,
                parsed.prefix, parsed.quoteChar,
                parsed.qualifier, parsed.secondQualifier,
                last.type() == SqlTokenType.KEYWORD ? last.upper() : null,
                activeFrame.tableName,
                tableRefs, cteDefs, inSelectList, inSetClause
            );
        }

        // 2. Inside INSERT INTO table (col1, col2, |)
        if (activeFrame.frameKind == FrameKind.INSERT_COLUMNS && activeFrame.tableName != null) {
            return new SqlCompletionContext(
                Kind.INSERT_COLUMNS, parsed.prefix, parsed.quoteChar,
                null, null, last.type() == SqlTokenType.KEYWORD ? last.upper() : null,
                activeFrame.tableName, tableRefs, cteDefs, false, false
            );
        }

        // 3. Inside CAST(expr AS |) or CONVERT(expr, |)
        if (activeFrame.frameKind == FrameKind.CAST_TYPE && activeFrame.sawAs) {
            return new SqlCompletionContext(
                Kind.DATA_TYPE, parsed.prefix, parsed.quoteChar,
                null, null, "AS", null, tableRefs, cteDefs, false, false
            );
        }
        if (activeFrame.frameKind == FrameKind.CONVERT_FUNC && activeFrame.commaCount == 1
            && (last.type() == SqlTokenType.COMMA)) {
            return new SqlCompletionContext(
                Kind.DATA_TYPE, parsed.prefix, parsed.quoteChar,
                null, null, "CONVERT", null, tableRefs, cteDefs, false, false
            );
        }

        // 4. DDL column type position (e.g. ALTER TABLE t ADD col | or CREATE TABLE t (col |)
        if (isDdlDataTypePosition(activeFrame, last, prevLast)) {
            return new SqlCompletionContext(
                Kind.DATA_TYPE, parsed.prefix, parsed.quoteChar,
                null, null, prevLast != null && prevLast.type() == SqlTokenType.KEYWORD ? prevLast.upper() : null,
                activeFrame.tableName, tableRefs, cteDefs, false, false
            );
        }

        // 5. Explicit table / schema position: FROM |, JOIN |, INTO |, UPDATE |, DESC |, FROM t1, |
        if (isExpectingTablePosition(activeFrame, last, prevLast)) {
            return new SqlCompletionContext(
                Kind.TABLE_OR_SCHEMA, parsed.prefix, parsed.quoteChar,
                null, null, last.type() == SqlTokenType.KEYWORD ? last.upper() : null,
                null, tableRefs, cteDefs, false, false
            );
        }

        // 6. Prefix keywords expecting a continuation keyword (LEFT |, GROUP |, ORDER |, IS |, IS NOT |, INSERT |, DELETE |, etc.)
        if (last.type() == SqlTokenType.KEYWORD) {
            if (last.upper().equals("NOT") && prevLast != null && prevLast.isKeyword("IS")) {
                return new SqlCompletionContext(
                    Kind.KEYWORD_ONLY, parsed.prefix, parsed.quoteChar,
                    null, null, "IS NOT", null, tableRefs, cteDefs, inSelectList, inSetClause
                );
            }
            if (last.upper().equals("NOT") && isAfterValuePosition(prevLast)) {
                return new SqlCompletionContext(
                    Kind.KEYWORD_ONLY, parsed.prefix, parsed.quoteChar,
                    null, null, "NOT", null, tableRefs, cteDefs, inSelectList, inSetClause
                );
            }
            if (KEYWORD_ONLY_LEADERS.contains(last.upper())) {
                return new SqlCompletionContext(
                    Kind.KEYWORD_ONLY, parsed.prefix, parsed.quoteChar,
                    null, null, last.upper(), null, tableRefs, cteDefs, inSelectList, inSetClause
                );
            }
        }

        // 7. After a table reference in FROM/JOIN/UPDATE/INSERT INTO -> clause continuations
        if (isAfterTableRefPosition(activeFrame, last)) {
            return new SqlCompletionContext(
                Kind.AFTER_TABLE_REF, parsed.prefix, parsed.quoteChar,
                null, null, activeFrame.clause.name(), null, tableRefs, cteDefs, false, false
            );
        }

        // 8. After an item in ORDER BY -> ASC/DESC/NULLS FIRST/NULLS LAST/LIMIT/OFFSET
        if (activeFrame.clause == Clause.ORDER_BY && isExpressionEndToken(last)) {
            return new SqlCompletionContext(
                Kind.AFTER_ORDER_BY_ITEM, parsed.prefix, parsed.quoteChar,
                null, null, "ORDER_BY_ITEM", null, tableRefs, cteDefs, false, false
            );
        }

        // 9. After a value/column in WHERE/HAVING/ON -> AND/OR/IN/IS NULL/LIKE/BETWEEN/ORDER BY/GROUP BY/LIMIT
        if ((activeFrame.clause == Clause.WHERE || activeFrame.clause == Clause.HAVING || activeFrame.clause == Clause.ON)
            && isExpressionEndToken(last)) {
            return new SqlCompletionContext(
                Kind.AFTER_VALUE_OR_COLUMN, parsed.prefix, parsed.quoteChar,
                null, null, activeFrame.clause.name(), null, tableRefs, cteDefs, false, false
            );
        }

        // 10. Default expression / column position (SELECT, WHERE, ON, HAVING, GROUP BY, ORDER BY, SET, operators, '(')
        String prevKw = last.type() == SqlTokenType.KEYWORD ? last.upper() : null;
        return new SqlCompletionContext(
            Kind.COLUMN_OR_EXPR, parsed.prefix, parsed.quoteChar,
            null, null, prevKw, activeFrame.tableName,
            tableRefs, cteDefs, inSelectList, inSetClause
        );
    }

    private static boolean isSuppressedAt(@NotNull String sql, @NotNull List<TokenSpan> spans, int offset) {
        for (TokenSpan span : spans) {
            SqlTokenType type = span.type();
            if (type == null) {
                continue;
            }
            if (span.start() >= offset) {
                break;
            }
            if (offset > span.end()) {
                continue;
            }
            switch (type) {
                case LINE_COMMENT -> {
                    // Suppressed through the end of the line unless the line already terminated before offset
                    char lastChar = sql.charAt(span.end() - 1);
                    if (offset < span.end() || (lastChar != '\n' && lastChar != '\r')) {
                        return true;
                    }
                }
                case BLOCK_COMMENT -> {
                    if (offset < span.end()) {
                        return true;
                    }
                    int len = span.end() - span.start();
                    if (len < 4 || sql.charAt(span.end() - 2) != '*' || sql.charAt(span.end() - 1) != '/') {
                        return true;
                    }
                }
                case STRING_LITERAL -> {
                    if (offset < span.end()) {
                        return true;
                    }
                    int len = span.end() - span.start();
                    char open = sql.charAt(span.start());
                    if (len < 2 || sql.charAt(span.end() - 1) != open) {
                        return true;
                    }
                }
                case MYBATIS_PLACEHOLDER, MYBATIS_INLINE_TAG, MYBATIS_BLOCK_TAG, MYBATIS_TAG_OPEN, MYBATIS_TAG_CLOSE -> {
                    if (offset < span.end()) {
                        return true;
                    }
                    if (sql.charAt(span.end() - 1) != '}' && sql.charAt(span.end() - 1) != '>') {
                        return true;
                    }
                }
                default -> {
                    // Identifiers, quoted identifiers, keywords, etc. allow completion.
                }
            }
        }
        return false;
    }

    private record PrefixParse(String prefix, char quoteChar, @Nullable String qualifier,
                               @Nullable String secondQualifier, int exprStartOffset) {
    }

    private static @NotNull PrefixParse parsePrefixAndQualifiers(@NotNull String text, int caret) {
        int i = caret;
        while (i > 0 && isIdentChar(text.charAt(i - 1))) {
            i--;
        }
        char quoteChar = 0;
        String prefix = text.substring(i, caret);
        int exprStart = i;
        if (i > 0) {
            char before = text.charAt(i - 1);
            if (before == '`' || before == '[' || before == '"') {
                // Only treat '"' as identifier quote if there isn't a closing quote before it (already suppressed if string)
                quoteChar = before;
                exprStart = i - 1;
            }
        }

        int pos = skipHorizontalWhitespaceBack(text, exprStart);
        String qualifier = null;
        String secondQualifier = null;
        if (pos > 0 && text.charAt(pos - 1) == '.') {
            IdentBack q1 = readIdentBack(text, pos - 1);
            if (q1 != null) {
                qualifier = q1.ident;
                exprStart = q1.start;
                int pos2 = skipHorizontalWhitespaceBack(text, exprStart);
                if (pos2 > 0 && text.charAt(pos2 - 1) == '.') {
                    IdentBack q2 = readIdentBack(text, pos2 - 1);
                    if (q2 != null) {
                        secondQualifier = q2.ident;
                        exprStart = q2.start;
                    }
                }
            }
        }
        return new PrefixParse(prefix, quoteChar, qualifier, secondQualifier, exprStart);
    }

    private record IdentBack(String ident, int start) {
    }

    private static @Nullable IdentBack readIdentBack(@NotNull String text, int endExclusive) {
        int end = skipHorizontalWhitespaceBack(text, endExclusive);
        if (end <= 0) {
            return null;
        }
        char last = text.charAt(end - 1);
        if (last == '`' || last == '"' || last == ']') {
            char open = last == ']' ? '[' : last;
            int openIdx = end - 2;
            while (openIdx >= 0 && text.charAt(openIdx) != open) {
                openIdx--;
            }
            if (openIdx >= 0) {
                String ident = text.substring(openIdx + 1, end - 1).trim();
                return ident.isEmpty() ? null : new IdentBack(ident, openIdx);
            }
            return null;
        }
        int start = end;
        while (start > 0 && isIdentChar(text.charAt(start - 1))) {
            start--;
        }
        if (start == end) {
            return null;
        }
        return new IdentBack(text.substring(start, end), start);
    }

    private static int skipHorizontalWhitespaceBack(@NotNull String text, int pos) {
        int i = pos;
        while (i > 0 && (text.charAt(i - 1) == ' ' || text.charAt(i - 1) == '\t' || text.charAt(i - 1) == '\r' || text.charAt(i - 1) == '\n')) {
            i--;
        }
        return i;
    }

    private static boolean isIdentChar(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '$';
    }

    private static @NotNull List<SigToken> extractSignificantTokens(@NotNull String text, @NotNull List<TokenSpan> spans) {
        List<SigToken> tokens = new ArrayList<>();
        for (TokenSpan span : spans) {
            SqlTokenType type = span.type();
            if (type == null || type == SqlTokenType.LINE_COMMENT || type == SqlTokenType.BLOCK_COMMENT) {
                continue;
            }
            String raw = text.substring(span.start(), span.end());
            tokens.add(new SigToken(type, span.start(), span.end(), raw, raw.toUpperCase(Locale.ROOT)));
        }
        return tokens;
    }

    private static @NotNull ParenFrame createParenFrame(@Nullable SigToken prev,
                                                        @Nullable SigToken prev2,
                                                        @NotNull ParenFrame parent) {
        if (prev != null && prev.isWord()) {
            String upper = prev.upper();
            if (DATA_TYPE_FUNCTIONS.contains(upper)) {
                return new ParenFrame(FrameKind.CAST_TYPE, null);
            }
            if (CONVERT_FUNCTIONS.contains(upper)) {
                return new ParenFrame(FrameKind.CONVERT_FUNC, null);
            }
            if (prev.isIdentOrQuoted() && (parent.clause == Clause.INSERT_INTO || (prev2 != null && prev2.isKeyword("INTO")))) {
                return new ParenFrame(FrameKind.INSERT_COLUMNS, prev.unquoted());
            }
            if (parent.clause == Clause.DDL && prev.isIdentOrQuoted()) {
                return new ParenFrame(FrameKind.DDL_COLUMNS, prev.unquoted());
            }
        }
        // Handle INSERT INTO schema.tbl (
        if (prev != null && prev.isIdentOrQuoted() && prev2 != null && prev2.type() == SqlTokenType.DOT
            && parent.clause == Clause.INSERT_INTO) {
            return new ParenFrame(FrameKind.INSERT_COLUMNS, prev.unquoted());
        }
        return new ParenFrame(FrameKind.EXPR, null);
    }

    private static void updateClauseState(@NotNull ParenFrame frame,
                                          @NotNull SigToken tok,
                                          @Nullable SigToken prev,
                                          @Nullable SigToken prev2) {
        if (tok.type() != SqlTokenType.KEYWORD) {
            return;
        }
        String kw = tok.upper();
        switch (kw) {
            case "SELECT" -> {
                frame.clause = Clause.SELECT;
                frame.inFromList = false;
            }
            case "FROM" -> {
                frame.clause = Clause.FROM;
                frame.inFromList = true;
            }
            case "JOIN", "STRAIGHT_JOIN" -> {
                frame.clause = Clause.JOIN;
                frame.inFromList = false;
            }
            case "ON" -> {
                if (prev == null || !prev.isKeyword("DUPLICATE")) {
                    frame.clause = Clause.ON;
                    frame.inFromList = false;
                }
            }
            case "WHERE" -> {
                frame.clause = Clause.WHERE;
                frame.inFromList = false;
            }
            case "BY" -> {
                if (prev != null && prev.isKeyword("GROUP")) {
                    frame.clause = Clause.GROUP_BY;
                    frame.inFromList = false;
                } else if (prev != null && prev.isKeyword("ORDER")) {
                    frame.clause = Clause.ORDER_BY;
                    frame.inFromList = false;
                }
            }
            case "HAVING" -> {
                frame.clause = Clause.HAVING;
                frame.inFromList = false;
            }
            case "LIMIT", "OFFSET", "FETCH" -> {
                frame.clause = Clause.LIMIT;
                frame.inFromList = false;
            }
            case "SET" -> {
                frame.clause = Clause.SET;
                frame.inFromList = false;
            }
            case "VALUES", "VALUE" -> {
                frame.clause = Clause.VALUES;
                frame.inFromList = false;
            }
            case "INTO" -> {
                frame.clause = Clause.INSERT_INTO;
                frame.inFromList = false;
            }
            case "UPDATE" -> {
                boolean isForOrDoUpdate = prev != null && (prev.isKeyword("FOR") || prev.isKeyword("DO") || prev.isKeyword("KEY"));
                if (!isForOrDoUpdate) {
                    frame.clause = Clause.UPDATE;
                    frame.inFromList = false;
                }
            }
            case "DELETE" -> {
                frame.clause = Clause.DELETE;
                frame.inFromList = false;
            }
            case "CREATE", "ALTER", "DROP", "TRUNCATE" -> {
                frame.clause = Clause.DDL;
                frame.inFromList = false;
            }
            default -> {
                if (TABLE_CLAUSE_STOP_KEYWORDS.contains(kw)) {
                    frame.inFromList = false;
                }
            }
        }
        if (prev != null && prev.isKeyword("NOT") && prev2 != null && prev2.isKeyword("IS")) {
            // Keep clause unchanged
        }
    }

    private static boolean isExpectingTablePosition(@NotNull ParenFrame frame,
                                                    @NotNull SigToken last,
                                                    @Nullable SigToken prevLast) {
        if (last.type() == SqlTokenType.KEYWORD) {
            String kw = last.upper();
            if (TABLE_INTRO_KEYWORDS.contains(kw)) {
                return true;
            }
            if (kw.equals("DESC") && frame.clause == Clause.NONE) {
                return true;
            }
            if (kw.equals("UPDATE")) {
                boolean isForOrDoUpdate = prevLast != null
                    && (prevLast.isKeyword("FOR") || prevLast.isKeyword("DO") || prevLast.isKeyword("KEY"));
                return !isForOrDoUpdate;
            }
            if (kw.equals("TABLE") && prevLast != null
                && (prevLast.isKeyword("TRUNCATE") || prevLast.isKeyword("ALTER") || prevLast.isKeyword("DROP")
                    || prevLast.isKeyword("EXISTS") || prevLast.isKeyword("DESC") || prevLast.upper().equals("DESCRIBE"))) {
                return true;
            }
            if ((kw.equals("LOW_PRIORITY") || kw.equals("IGNORE") || kw.equals("QUICK"))
                && prevLast != null && prevLast.isKeyword("UPDATE")) {
                return true;
            }
        }
        if (last.isIdentOrQuoted() && last.upper().equals("DESCRIBE") && frame.clause == Clause.NONE) {
            return true;
        }
        return last.type() == SqlTokenType.COMMA && frame.inFromList;
    }

    private static boolean isDdlDataTypePosition(@NotNull ParenFrame frame,
                                                 @NotNull SigToken last,
                                                 @Nullable SigToken prevLast) {
        if (frame.frameKind == FrameKind.DDL_COLUMNS && last.isIdentOrQuoted()) {
            return prevLast == null || prevLast.type() == SqlTokenType.COMMA || prevLast.type() == SqlTokenType.LPAREN;
        }
        if (frame.clause == Clause.DDL && last.isIdentOrQuoted() && prevLast != null
            && prevLast.type() == SqlTokenType.KEYWORD && DDL_COLUMN_TYPE_KEYWORDS.contains(prevLast.upper())) {
            return true;
        }
        return false;
    }

    private static boolean isAfterTableRefPosition(@NotNull ParenFrame frame, @NotNull SigToken last) {
        if (frame.clause != Clause.FROM && frame.clause != Clause.JOIN
            && frame.clause != Clause.UPDATE && frame.clause != Clause.INSERT_INTO) {
            return false;
        }
        return last.isIdentOrQuoted() || last.type() == SqlTokenType.RPAREN;
    }

    private static boolean isExpressionEndToken(@NotNull SigToken last) {
        if (last.isIdentOrQuoted()
            || last.type() == SqlTokenType.NUMBER_LITERAL
            || last.type() == SqlTokenType.STRING_LITERAL
            || last.type() == SqlTokenType.RPAREN
            || last.type() == SqlTokenType.MYBATIS_PLACEHOLDER) {
            return true;
        }
        return last.type() == SqlTokenType.KEYWORD && VALUE_END_KEYWORDS.contains(last.upper());
    }

    private static boolean isAfterValuePosition(@Nullable SigToken prev) {
        return prev != null && isExpressionEndToken(prev);
    }

    private static @NotNull List<CteDef> parseCteDefs(@NotNull List<SigToken> tokens) {
        List<CteDef> result = new ArrayList<>();
        int i = 0;
        if (i >= tokens.size() || !tokens.get(i).isKeyword("WITH")) {
            return result;
        }
        i++;
        if (i < tokens.size() && tokens.get(i).isKeyword("RECURSIVE")) {
            i++;
        }
        while (i < tokens.size()) {
            SigToken nameTok = tokens.get(i);
            if (!nameTok.isIdentOrQuoted()) {
                break;
            }
            String cteName = nameTok.unquoted();
            i++;
            List<String> explicitCols = new ArrayList<>();
            if (i < tokens.size() && tokens.get(i).type() == SqlTokenType.LPAREN) {
                int closeIdx = findMatchingParen(tokens, i);
                if (closeIdx < 0) {
                    break;
                }
                for (int k = i + 1; k < closeIdx; k++) {
                    if (tokens.get(k).isIdentOrQuoted()) {
                        explicitCols.add(tokens.get(k).unquoted());
                    }
                }
                i = closeIdx + 1;
            }
            if (i >= tokens.size() || !tokens.get(i).isKeyword("AS")) {
                break;
            }
            i++;
            if (i < tokens.size() && (tokens.get(i).isKeyword("MATERIALIZED") || tokens.get(i).isKeyword("NOT"))) {
                i++;
                if (i < tokens.size() && tokens.get(i).isKeyword("MATERIALIZED")) {
                    i++;
                }
            }
            if (i >= tokens.size() || tokens.get(i).type() != SqlTokenType.LPAREN) {
                break;
            }
            int bodyEnd = findMatchingParen(tokens, i);
            if (bodyEnd < 0) {
                break;
            }
            List<String> cols = !explicitCols.isEmpty()
                ? explicitCols
                : parseProjectedColumns(tokens, i + 1, bodyEnd);
            result.add(new CteDef(cteName, cols));
            i = bodyEnd + 1;
            if (i < tokens.size() && tokens.get(i).type() == SqlTokenType.COMMA) {
                i++;
            } else {
                break;
            }
        }
        return result;
    }

    private static @NotNull List<String> parseProjectedColumns(@NotNull List<SigToken> tokens, int start, int end) {
        List<String> cols = new ArrayList<>();
        int i = start;
        if (i >= end || !tokens.get(i).isKeyword("SELECT")) {
            return cols;
        }
        i++;
        if (i < end && (tokens.get(i).isKeyword("DISTINCT") || tokens.get(i).isKeyword("ALL"))) {
            i++;
        }
        int depth = 0;
        int itemStart = i;
        Set<String> seen = new LinkedHashSet<>();
        for (int k = i; k <= end; k++) {
            boolean atBoundary = false;
            if (k == end) {
                atBoundary = true;
            } else {
                SigToken t = tokens.get(k);
                if (t.type() == SqlTokenType.LPAREN) {
                    depth++;
                } else if (t.type() == SqlTokenType.RPAREN) {
                    depth--;
                } else if (depth == 0 && (t.type() == SqlTokenType.COMMA || t.isKeyword("FROM") || t.isKeyword("UNION")
                    || t.isKeyword("INTERSECT") || t.isKeyword("EXCEPT"))) {
                    atBoundary = true;
                }
            }
            if (atBoundary) {
                String name = extractProjectionName(tokens, itemStart, k);
                if (name != null && !name.equals("*") && seen.add(name.toLowerCase(Locale.ROOT))) {
                    cols.add(name);
                }
                if (k < end && tokens.get(k).type() != SqlTokenType.COMMA) {
                    break;
                }
                itemStart = k + 1;
            }
        }
        return cols;
    }

    private static @Nullable String extractProjectionName(@NotNull List<SigToken> tokens, int start, int end) {
        if (start >= end) {
            return null;
        }
        // Check trailing AS alias or bare alias
        int lastIdx = end - 1;
        SigToken last = tokens.get(lastIdx);
        if (last.isIdentOrQuoted()) {
            return last.unquoted();
        }
        if (last.isWord() && lastIdx > start && tokens.get(lastIdx - 1).isKeyword("AS")) {
            return last.unquoted();
        }
        return null;
    }

    private static int findMatchingParen(@NotNull List<SigToken> tokens, int openIdx) {
        int depth = 0;
        for (int i = openIdx; i < tokens.size(); i++) {
            SqlTokenType t = tokens.get(i).type();
            if (t == SqlTokenType.LPAREN) {
                depth++;
            } else if (t == SqlTokenType.RPAREN) {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static @NotNull List<TableRef> parseTableRefs(@NotNull List<SigToken> tokens,
                                                          int exprStartOffset,
                                                          int localCaret,
                                                          @NotNull SqlDialect dialect,
                                                          @NotNull List<CteDef> cteDefs) {
        Map<String, TableRef> refs = new LinkedHashMap<>();
        boolean inFromList = false;
        int fromDepth = -1;
        int depth = 0;

        for (int i = 0; i < tokens.size(); i++) {
            SigToken tok = tokens.get(i);
            if (tok.type() == SqlTokenType.LPAREN) {
                depth++;
                continue;
            }
            if (tok.type() == SqlTokenType.RPAREN) {
                if (inFromList && depth == fromDepth) {
                    inFromList = false;
                    fromDepth = -1;
                }
                depth = Math.max(0, depth - 1);
                continue;
            }

            boolean startsTable = false;
            if (tok.type() == SqlTokenType.KEYWORD) {
                String kw = tok.upper();
                if (kw.equals("FROM")) {
                    startsTable = true;
                    inFromList = true;
                    fromDepth = depth;
                } else if (kw.equals("JOIN") || kw.equals("STRAIGHT_JOIN") || kw.equals("INTO")) {
                    startsTable = true;
                    inFromList = false;
                } else if (kw.equals("UPDATE")) {
                    SigToken prev = i > 0 ? tokens.get(i - 1) : null;
                    if (prev == null || (!prev.isKeyword("FOR") && !prev.isKeyword("DO") && !prev.isKeyword("KEY"))) {
                        startsTable = true;
                        inFromList = false;
                    }
                } else if (kw.equals("TABLE")) {
                    SigToken prev = i > 0 ? tokens.get(i - 1) : null;
                    if (prev != null && (prev.isKeyword("TRUNCATE") || prev.isKeyword("ALTER"))) {
                        startsTable = true;
                        inFromList = false;
                    }
                } else if (inFromList && depth == fromDepth && TABLE_CLAUSE_STOP_KEYWORDS.contains(kw)) {
                    inFromList = false;
                    fromDepth = -1;
                }
            } else if (inFromList && depth == fromDepth && tok.type() == SqlTokenType.COMMA) {
                startsTable = true;
            }

            if (!startsTable) {
                continue;
            }

            int nextIdx = i + 1;
            // Skip optional MySQL modifiers after UPDATE / DELETE / INSERT
            while (nextIdx < tokens.size() && tokens.get(nextIdx).type() == SqlTokenType.KEYWORD
                && (tokens.get(nextIdx).isKeyword("LOW_PRIORITY")
                    || tokens.get(nextIdx).isKeyword("IGNORE")
                    || tokens.get(nextIdx).isKeyword("QUICK")
                    || tokens.get(nextIdx).isKeyword("ONLY"))) {
                nextIdx++;
            }
            if (nextIdx >= tokens.size()) {
                continue;
            }
            // Parse derived table subqueries like FROM/JOIN (SELECT ...) [AS] alias
            if (tokens.get(nextIdx).type() == SqlTokenType.LPAREN) {
                int closeIdx = findMatchingParen(tokens, nextIdx);
                if (closeIdx > nextIdx + 1 && tokens.get(nextIdx + 1).isKeyword("SELECT")) {
                    List<String> cols = parseProjectedColumns(tokens, nextIdx + 1, closeIdx);
                    int afterSubqueryIdx = closeIdx + 1;
                    String alias = null;
                    if (afterSubqueryIdx < tokens.size()) {
                        SigToken maybeAs = tokens.get(afterSubqueryIdx);
                        if (maybeAs.isKeyword("AS") && afterSubqueryIdx + 1 < tokens.size()
                            && tokens.get(afterSubqueryIdx + 1).isIdentOrQuoted()) {
                            alias = tokens.get(afterSubqueryIdx + 1).unquoted();
                        } else if (maybeAs.isIdentOrQuoted()
                            && !ALIAS_FORBIDDEN_KEYWORDS.contains(maybeAs.upper())
                            && !dialect.isKeyword(maybeAs.upper())) {
                            alias = maybeAs.unquoted();
                        }
                    }
                    if (alias != null && !alias.isBlank() && !cols.isEmpty()) {
                        cteDefs.add(new CteDef(alias, cols));
                        String key = "." + alias.toLowerCase(Locale.ROOT) + "#";
                        refs.putIfAbsent(key, new TableRef(null, alias, null));
                    }
                }
                continue;
            }

            SigToken first = tokens.get(nextIdx);
            // Skip the incomplete table token actively being edited at caret
            if (first.start() <= localCaret && first.end() >= exprStartOffset && first.start() >= exprStartOffset) {
                continue;
            }
            if (!first.isIdentOrQuoted()) {
                continue;
            }

            String schema = null;
            String table = first.unquoted();
            int afterTableIdx = nextIdx + 1;

            if (afterTableIdx + 1 < tokens.size()
                && tokens.get(afterTableIdx).type() == SqlTokenType.DOT
                && tokens.get(afterTableIdx + 1).isIdentOrQuoted()) {
                SigToken second = tokens.get(afterTableIdx + 1);
                if (second.start() <= localCaret && second.end() >= exprStartOffset && second.start() >= exprStartOffset) {
                    continue;
                }
                schema = table;
                table = second.unquoted();
                afterTableIdx += 2;
                // Handle catalog.schema.table
                if (afterTableIdx + 1 < tokens.size()
                    && tokens.get(afterTableIdx).type() == SqlTokenType.DOT
                    && tokens.get(afterTableIdx + 1).isIdentOrQuoted()) {
                    schema = schema + "." + table;
                    table = tokens.get(afterTableIdx + 1).unquoted();
                    afterTableIdx += 2;
                }
            }

            String alias = null;
            if (afterTableIdx < tokens.size()) {
                SigToken maybeAs = tokens.get(afterTableIdx);
                if (maybeAs.isKeyword("AS") && afterTableIdx + 1 < tokens.size()
                    && tokens.get(afterTableIdx + 1).isIdentOrQuoted()) {
                    alias = tokens.get(afterTableIdx + 1).unquoted();
                    afterTableIdx += 2;
                } else if (maybeAs.isIdentOrQuoted()
                    && !ALIAS_FORBIDDEN_KEYWORDS.contains(maybeAs.upper())
                    && !dialect.isKeyword(maybeAs.upper())) {
                    alias = maybeAs.unquoted();
                    afterTableIdx += 1;
                }
            }

            String key = (schema == null ? "" : schema.toLowerCase(Locale.ROOT))
                + "." + table.toLowerCase(Locale.ROOT)
                + "#" + (alias == null ? "" : alias.toLowerCase(Locale.ROOT));
            refs.putIfAbsent(key, new TableRef(schema, table, alias));
            i = afterTableIdx - 1;
        }
        return new ArrayList<>(refs.values());
    }

    private static @NotNull String stripQuotes(@NotNull String raw) {
        String s = raw.trim();
        if (s.length() >= 2) {
            char first = s.charAt(0);
            char last = s.charAt(s.length() - 1);
            if ((first == '`' && last == '`')
                || (first == '"' && last == '"')
                || (first == '[' && last == ']')) {
                return s.substring(1, s.length() - 1).trim();
            }
        }
        if (s.length() >= 1 && (s.charAt(0) == '`' || s.charAt(0) == '"' || s.charAt(0) == '[')) {
            return s.substring(1).trim();
        }
        return s;
    }
}
