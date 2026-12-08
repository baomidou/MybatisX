package com.baomidou.plugin.idea.mybatisx.format.engine;

import com.baomidou.plugin.idea.mybatisx.format.config.CommaPosition;
import com.baomidou.plugin.idea.mybatisx.format.config.InsertWidthMode;
import com.baomidou.plugin.idea.mybatisx.format.config.KeywordAlignment;
import com.baomidou.plugin.idea.mybatisx.format.config.ParenCloseAlignment;
import com.baomidou.plugin.idea.mybatisx.format.config.OperatorPosition;
import com.baomidou.plugin.idea.mybatisx.format.config.SelectColumnsMode;
import com.baomidou.plugin.idea.mybatisx.format.config.SemicolonMode;
import com.baomidou.plugin.idea.mybatisx.format.config.SqlFormatterConfig.ResolvedFormatConfig;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlDialect;
import com.baomidou.plugin.idea.mybatisx.format.lexer.SqlLexer;
import com.baomidou.plugin.idea.mybatisx.format.lexer.SqlToken;
import com.baomidou.plugin.idea.mybatisx.format.lexer.SqlTokenType;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Deterministic, idempotent SQL formatter engine supporting presets, case transforms,
 * clause/column/join/logical/subquery line-breaking, river/alias/operator alignment,
 * and graceful degradation on incomplete SQL fragments.
 */
public final class SqlFormatterEngine {
    private static final Set<String> MAJOR_CLAUSES = Set.of(
        "SELECT", "FROM", "WHERE", "GROUP BY", "HAVING", "WINDOW", "QUALIFY",
        "ORDER BY", "LIMIT", "OFFSET", "FETCH FIRST", "FETCH NEXT",
        "UNION", "UNION ALL", "UNION DISTINCT", "INTERSECT", "EXCEPT",
        "INSERT", "INSERT INTO", "INSERT IGNORE", "REPLACE INTO", "INSERT ALL",
        "INTO", "VALUES", "UPDATE", "SET", "DELETE", "DELETE FROM",
        "MERGE", "MERGE INTO", "WHEN MATCHED", "WHEN NOT MATCHED",
        "RETURNING", "ON CONFLICT", "DO NOTHING", "DO UPDATE",
        "ON DUPLICATE KEY UPDATE", "START WITH", "CONNECT BY", "CONNECT BY NOCYCLE",
        "FOR UPDATE", "WITH", "WITH RECURSIVE", "OUTPUT"
    );

    private static final Set<String> JOIN_CLAUSES = Set.of(
        "JOIN", "INNER JOIN", "LEFT JOIN", "LEFT OUTER JOIN",
        "RIGHT JOIN", "RIGHT OUTER JOIN", "FULL JOIN", "FULL OUTER JOIN",
        "CROSS JOIN", "NATURAL JOIN", "STRAIGHT_JOIN", "CROSS APPLY", "OUTER APPLY"
    );

    private static final Set<String> QUERY_START_CLAUSES = Set.of(
        "SELECT", "WITH", "WITH RECURSIVE", "VALUES"
    );

    private static final Set<String> UNARY_PREFIX_TRIGGERS = Set.of(
        "SELECT", "WHERE", "AND", "OR", "XOR", "HAVING", "ON", "SET", "VALUES",
        "CASE", "WHEN", "THEN", "ELSE", "BETWEEN", "NOT BETWEEN", "RETURN", "RETURNING",
        "=", "!=", "<>", "<", ">", "<=", ">=", "+", "-", "*", "/", "%", ",", "("
    );

    private static final Set<String> NO_SPACE_AROUND_OPERATORS = Set.of("::", "->", "->>", "#>", "#>>");

    private static final Set<String> ALIGNABLE_COMPARATORS = Set.of(
        "=", "!=", "<>", "<=", ">=", "<", ">", "&lt;=", "&gt;=", "&lt;&gt;", "&lt;", "&gt;", ":="
    );

    private static final int INSERT_PAREN_ALIGN_OFFSET = 7;

    public enum FragmentClauseHint {
        NONE,
        WHERE,
        SET,
        INSERT,
        VALUES
    }

    private enum ClauseKind {
        NONE,
        WITH,
        SELECT,
        FROM,
        JOIN,
        ON,
        WHERE,
        GROUP_BY,
        HAVING,
        QUALIFY,
        ORDER_BY,
        LIMIT,
        INSERT,
        VALUES,
        UPDATE,
        SET,
        DELETE,
        RETURNING,
        OTHER
    }

    private enum LineKind {
        NORMAL,
        CONTINUATION,
        LEADING_COMMA,
        LEADING_LOGICAL,
        INSERT_ALIGNED_PAREN,
        BLOCK_MARKER
    }

    private static final class RenderedToken {
        final SqlTokenType type;
        final String text;
        final boolean attachNoSpaceBefore;
        final boolean attachNoSpaceAfter;

        RenderedToken(SqlTokenType type, String text, boolean attachNoSpaceBefore, boolean attachNoSpaceAfter) {
            this.type = type;
            this.text = text;
            this.attachNoSpaceBefore = attachNoSpaceBefore;
            this.attachNoSpaceAfter = attachNoSpaceAfter;
        }
    }

    private static final class LogicalLine {
        final int scopeId;
        int baseIndentLevel;
        final LineKind kind;
        final ClauseKind clause;
        final String leadingKeyword;
        final String leadingComma;
        final List<RenderedToken> bodyTokens = new ArrayList<>();
        int initialParenDepth;
        int subqueryOpenLineIndex = -1;
        int closeSubqueryScopeId = -1;
        boolean forceBreakAfter;
        String postCommentSuffix;

        LogicalLine(int scopeId, int baseIndentLevel, LineKind kind, ClauseKind clause,
                    String leadingKeyword, String leadingComma) {
            this.scopeId = scopeId;
            this.baseIndentLevel = baseIndentLevel;
            this.kind = kind;
            this.clause = clause;
            this.leadingKeyword = leadingKeyword;
            this.leadingComma = leadingComma;
        }

        boolean isEmpty() {
            return (leadingKeyword == null || leadingKeyword.isEmpty())
                && (leadingComma == null || leadingComma.isEmpty())
                && bodyTokens.isEmpty();
        }
    }

    private static final class ScopeState {
        final int id;
        int baseIndent;
        final int parenDepthAtEntry;
        final LogicalLine openLine;
        final int openLineScopeId;
        ClauseKind currentClause = ClauseKind.NONE;
        boolean selectExpandColumns;
        boolean betweenPendingAnd;
        int caseDepth;
        boolean afterJoinOn;

        ScopeState(int id, int baseIndent, int parenDepthAtEntry, LogicalLine openLine, int openLineScopeId) {
            this.id = id;
            this.baseIndent = baseIndent;
            this.parenDepthAtEntry = parenDepthAtEntry;
            this.openLine = openLine;
            this.openLineScopeId = openLineScopeId;
        }
    }

    private final SqlLexer lexer = new SqlLexer();

    public FormatResult format(String sql, ResolvedFormatConfig config, SqlDialect dialect) {
        return formatWithDynamicPlaceholders(sql, config, dialect, 0);
    }

    public FormatResult format(String sql, ResolvedFormatConfig config, SqlDialect dialect, Integer adaptiveInsertWidth) {
        return formatWithDynamicPlaceholders(sql, config, dialect, 0, FragmentClauseHint.NONE, adaptiveInsertWidth);
    }

    /**
     * Formats an SQL statement or fragment while keeping track of the base indent level
     * (used both standalone and for nested MyBatis dynamic SQL fragments).
     */
    public FormatResult formatWithDynamicPlaceholders(String sql,
                                                      ResolvedFormatConfig config,
                                                      SqlDialect dialect,
                                                      int initialIndentLevel) {
        return formatWithDynamicPlaceholders(sql, config, dialect, initialIndentLevel, FragmentClauseHint.NONE, null);
    }

    public FormatResult formatWithDynamicPlaceholders(String sql,
                                                      ResolvedFormatConfig config,
                                                      SqlDialect dialect,
                                                      int initialIndentLevel,
                                                      FragmentClauseHint clauseHint) {
        return formatWithDynamicPlaceholders(sql, config, dialect, initialIndentLevel, clauseHint, null);
    }

    public FormatResult formatWithDynamicPlaceholders(String sql,
                                                      ResolvedFormatConfig config,
                                                      SqlDialect dialect,
                                                      int initialIndentLevel,
                                                      FragmentClauseHint clauseHint,
                                                      Integer adaptiveInsertWidth) {
        List<String> warnings = new ArrayList<>();
        if (dialect.isFallbackUsed() && dialect.getFallbackWarning() != null) {
            warnings.add(dialect.getFallbackWarning());
        }
        if (sql == null || sql.isBlank()) {
            return new FormatResult("", dialect.getName(), dialect.isFallbackUsed(), false, false, warnings);
        }

        SqlLexer.LexResult lex = lexer.tokenize(sql, dialect, config.isPreservePlaceholders());
        warnings.addAll(lex.getWarnings());
        List<SqlToken> tokens = lex.getTokens();
        if (tokens.isEmpty()) {
            return new FormatResult("", dialect.getName(), dialect.isFallbackUsed(), lex.isDegraded(), false, warnings);
        }

        List<StatementSlice> statements = splitStatements(tokens);
        StringBuilder out = new StringBuilder();
        String indentUnit = config.indentUnit();
        String baseIndentPrefix = indentUnit.repeat(Math.max(0, initialIndentLevel));

        for (int s = 0; s < statements.size(); s++) {
            StatementSlice slice = statements.get(s);
            if (slice.tokens.isEmpty()) {
                continue;
            }
            String formattedStmt = formatSingleStatement(slice.tokens, config, dialect, initialIndentLevel, clauseHint, adaptiveInsertWidth);
            if (formattedStmt.isEmpty()) {
                continue;
            }
            boolean emitSemicolon = switch (config.getSemicolon()) {
                case ALWAYS -> !isCommentOnly(slice.tokens);
                case NEVER -> false;
                case PRESERVE -> slice.hadSemicolon;
            };
            if (emitSemicolon) {
                formattedStmt = appendSemicolonSafely(formattedStmt, baseIndentPrefix);
            }
            if (out.length() > 0) {
                out.append("\n\n");
            }
            out.append(formattedStmt);
        }

        return new FormatResult(
            out.toString(),
            dialect.getName(),
            dialect.isFallbackUsed(),
            lex.isDegraded(),
            false,
            warnings
        );
    }

    private static boolean isCommentOnly(List<SqlToken> tokens) {
        for (SqlToken token : tokens) {
            if (token.getType() != SqlTokenType.LINE_COMMENT && token.getType() != SqlTokenType.BLOCK_COMMENT) {
                return false;
            }
        }
        return true;
    }

    private static String appendSemicolonSafely(String formattedStmt, String baseIndentPrefix) {
        int lastNewline = formattedStmt.lastIndexOf('\n');
        String lastLine = lastNewline >= 0 ? formattedStmt.substring(lastNewline + 1) : formattedStmt;
        String trimmedLast = lastLine.trim();
        if (trimmedLast.startsWith("--") || trimmedLast.endsWith("*/")) {
            return formattedStmt + "\n" + baseIndentPrefix + ";";
        }
        return formattedStmt + ";";
    }

    private static final class StatementSlice {
        final List<SqlToken> tokens;
        final boolean hadSemicolon;

        StatementSlice(List<SqlToken> tokens, boolean hadSemicolon) {
            this.tokens = tokens;
            this.hadSemicolon = hadSemicolon;
        }
    }

    private static List<StatementSlice> splitStatements(List<SqlToken> tokens) {
        List<StatementSlice> slices = new ArrayList<>();
        List<SqlToken> current = new ArrayList<>();
        int parenDepth = 0;
        for (SqlToken tok : tokens) {
            if (tok.getType() == SqlTokenType.LPAREN) {
                parenDepth++;
                current.add(tok);
            } else if (tok.getType() == SqlTokenType.RPAREN) {
                if (parenDepth > 0) {
                    parenDepth--;
                }
                current.add(tok);
            } else if (tok.getType() == SqlTokenType.SEMICOLON && parenDepth == 0) {
                if (!current.isEmpty()) {
                    slices.add(new StatementSlice(current, true));
                    current = new ArrayList<>();
                }
            } else {
                current.add(tok);
            }
        }
        if (!current.isEmpty()) {
            slices.add(new StatementSlice(current, false));
        }
        return slices;
    }

    private String formatSingleStatement(List<SqlToken> tokens,
                                         ResolvedFormatConfig config,
                                         SqlDialect dialect,
                                         int initialIndentLevel,
                                         FragmentClauseHint clauseHint,
                                         Integer adaptiveInsertWidth) {
        List<ScopeState> allScopes = new ArrayList<>();
        List<LogicalLine> lines = buildLogicalLines(tokens, config, initialIndentLevel, clauseHint, allScopes);
        if (lines.isEmpty()) {
            return "";
        }
        if (config.getKeywordAlignment() != KeywordAlignment.NONE) {
            adjustRiverSubqueryIndents(lines, allScopes, config);
        }
        int insertMaxLen = config.resolveEffectiveInsertWidth(adaptiveInsertWidth);
        if (config.getMaxLineLength() > 0 || insertMaxLen > 0) {
            lines = wrapLongLines(lines, config, insertMaxLen);
        }
        return renderLines(lines, config);
    }

    private List<LogicalLine> buildLogicalLines(List<SqlToken> tokens,
                                                ResolvedFormatConfig config,
                                                int initialIndentLevel,
                                                FragmentClauseHint clauseHint,
                                                List<ScopeState> allScopes) {
        List<LogicalLine> lines = new ArrayList<>();
        Deque<ScopeState> scopes = new ArrayDeque<>();
        int nextScopeId = 1;
        ScopeState rootScope = new ScopeState(nextScopeId++, initialIndentLevel, 0, null, -1);
        allScopes.add(rootScope);
        if (clauseHint == FragmentClauseHint.WHERE) {
            rootScope.currentClause = ClauseKind.WHERE;
        } else if (clauseHint == FragmentClauseHint.SET) {
            rootScope.currentClause = ClauseKind.SET;
        } else if (clauseHint == FragmentClauseHint.INSERT) {
            rootScope.currentClause = ClauseKind.INSERT;
        } else if (clauseHint == FragmentClauseHint.VALUES) {
            rootScope.currentClause = ClauseKind.VALUES;
        }
        scopes.push(rootScope);

        Deque<Integer> subqueryParenDepths = new ArrayDeque<>();
        Deque<Integer> subqueryOpenLineIndices = new ArrayDeque<>();
        int parenDepth = 0;
        LogicalLine currentLine = new LogicalLine(rootScope.id, rootScope.baseIndent, LineKind.NORMAL, rootScope.currentClause, null, null);
        lines.add(currentLine);

        for (int i = 0; i < tokens.size(); i++) {
            SqlToken tok = tokens.get(i);
            SqlToken prev = i > 0 ? tokens.get(i - 1) : null;
            SqlToken next = i + 1 < tokens.size() ? tokens.get(i + 1) : null;
            ScopeState scope = scopes.peek();
            String upper = tok.upperText();

            // 1. Block dynamic MyBatis markers occupy their own structural line when standalone
            if (tok.getType() == SqlTokenType.MYBATIS_BLOCK_TAG) {
                if (!currentLine.isEmpty()) {
                    currentLine = new LogicalLine(scope.id, scope.baseIndent, LineKind.BLOCK_MARKER, scope.currentClause, null, null);
                    lines.add(currentLine);
                } else {
                    currentLine = replaceEmptyLine(lines, new LogicalLine(scope.id, scope.baseIndent, LineKind.BLOCK_MARKER, scope.currentClause, null, null));
                }
                currentLine.bodyTokens.add(new RenderedToken(tok.getType(), tok.getText(), false, false));
                if (next != null) {
                    currentLine = new LogicalLine(scope.id, scope.baseIndent, LineKind.CONTINUATION, scope.currentClause, null, null);
                    lines.add(currentLine);
                }
                continue;
            }

            // 2. Comments
            if (tok.getType() == SqlTokenType.LINE_COMMENT) {
                if (currentLine.isEmpty()) {
                    currentLine.bodyTokens.add(new RenderedToken(SqlTokenType.LINE_COMMENT, tok.getText(), false, false));
                    currentLine.forceBreakAfter = true;
                } else {
                    // Attach inline comment or break onto next line
                    currentLine.bodyTokens.add(new RenderedToken(SqlTokenType.LINE_COMMENT, tok.getText(), false, false));
                    currentLine.forceBreakAfter = true;
                }
                if (next != null) {
                    currentLine = new LogicalLine(scope.id, scope.baseIndent, LineKind.CONTINUATION, scope.currentClause, null, null);
                    lines.add(currentLine);
                }
                continue;
            }

            if (tok.getType() == SqlTokenType.BLOCK_COMMENT) {
                currentLine.bodyTokens.add(new RenderedToken(SqlTokenType.BLOCK_COMMENT, tok.getText(), false, false));
                continue;
            }

            // 3. Parentheses & Subquery scopes
            if (tok.getType() == SqlTokenType.LPAREN) {
                boolean isSubquery = config.isSubqueryNewline() && isSubqueryStart(tokens, i);
                if (!isSubquery && isForceNewlineInsertOuterParen(scope, parenDepth, config)) {
                    boolean emptyParens = next != null && next.getType() == SqlTokenType.RPAREN;
                    LogicalLine parenLine = new LogicalLine(
                        scope.id, scope.baseIndent, LineKind.INSERT_ALIGNED_PAREN, scope.currentClause, null, null
                    );
                    currentLine = currentLine.isEmpty() ? replaceEmptyLine(lines, parenLine) : appendLine(lines, parenLine);
                    currentLine.bodyTokens.add(new RenderedToken(SqlTokenType.LPAREN, "(", false, emptyParens));
                    parenDepth++;
                    continue;
                }
                boolean attachLeft = shouldAttachLparen(prev);
                currentLine.bodyTokens.add(new RenderedToken(SqlTokenType.LPAREN, "(", attachLeft, !isSubquery));
                parenDepth++;
                if (isSubquery) {
                    subqueryParenDepths.push(parenDepth);
                    subqueryOpenLineIndices.push(lines.indexOf(currentLine));
                    int subBaseIndent = computeSubqueryBaseIndent(currentLine, scope, config);
                    ScopeState subScope = new ScopeState(nextScopeId++, subBaseIndent, parenDepth, currentLine, scope.id);
                    allScopes.add(subScope);
                    scopes.push(subScope);
                    currentLine = new LogicalLine(subScope.id, subScope.baseIndent, LineKind.NORMAL, ClauseKind.NONE, null, null);
                    lines.add(currentLine);
                }
                continue;
            }

            if (tok.getType() == SqlTokenType.RPAREN) {
                boolean closingSubquery = !subqueryParenDepths.isEmpty() && subqueryParenDepths.peek() == parenDepth;
                boolean forceAlignClose = !closingSubquery && isForceNewlineInsertInnerParen(scope, parenDepth, config);
                if (parenDepth > 0) {
                    parenDepth--;
                }
                if (closingSubquery) {
                    subqueryParenDepths.pop();
                    int openLineIndex = subqueryOpenLineIndices.isEmpty() ? -1 : subqueryOpenLineIndices.pop();
                    ScopeState closedScope = scopes.peek();
                    if (scopes.size() > 1) {
                        scopes.pop();
                    }
                    ScopeState parentScope = scopes.peek();
                    boolean alignWithOpening = config.getParenCloseAlignment() == ParenCloseAlignment.WITH_OPENING
                        && openLineIndex >= 0;
                    LineKind closeKind = alignWithOpening ? LineKind.INSERT_ALIGNED_PAREN : LineKind.CONTINUATION;
                    LogicalLine openParenLine = closedScope.openLine;
                    int closeIndentLevel = alignWithOpening
                        ? parentScope.baseIndent
                        : openParenLine != null ? openParenLine.baseIndentLevel : parentScope.baseIndent;
                    if (!currentLine.isEmpty()) {
                        currentLine = new LogicalLine(parentScope.id, closeIndentLevel, closeKind, parentScope.currentClause, null, null);
                        lines.add(currentLine);
                    } else {
                        currentLine = replaceEmptyLine(lines, new LogicalLine(parentScope.id, closeIndentLevel, closeKind, parentScope.currentClause, null, null));
                    }
                    if (openLineIndex >= 0) {
                        currentLine.subqueryOpenLineIndex = openLineIndex;
                    }
                    currentLine.bodyTokens.add(new RenderedToken(SqlTokenType.RPAREN, ")", false, false));
                } else if (forceAlignClose) {
                    if (prev == null || prev.getType() != SqlTokenType.LPAREN) {
                        LineKind closeKind = config.getParenCloseAlignment() == ParenCloseAlignment.WITH_OPENING
                            ? LineKind.INSERT_ALIGNED_PAREN
                            : LineKind.CONTINUATION;
                        currentLine = new LogicalLine(
                            scope.id, scope.baseIndent, closeKind, scope.currentClause, null, null
                        );
                        lines.add(currentLine);
                    }
                    currentLine.bodyTokens.add(new RenderedToken(SqlTokenType.RPAREN, ")", true, false));
                } else {
                    currentLine.bodyTokens.add(new RenderedToken(SqlTokenType.RPAREN, ")", true, false));
                }
                continue;
            }

            // 4. Keyword handling at scope's base paren depth
            boolean atScopeTopLevel = (parenDepth == scope.parenDepthAtEntry);

            if (tok.getType() == SqlTokenType.KEYWORD) {
                String casedKw = config.getKeywordCase().apply(tok.getText());

                // CASE ... END depth tracking
                if ("CASE".equals(upper)) {
                    scope.caseDepth++;
                    currentLine.bodyTokens.add(new RenderedToken(SqlTokenType.KEYWORD, casedKw, false, false));
                    continue;
                }
                if ("END".equals(upper)) {
                    if (scope.caseDepth > 0) {
                        scope.caseDepth--;
                    }
                    currentLine.bodyTokens.add(new RenderedToken(SqlTokenType.KEYWORD, casedKw, false, false));
                    continue;
                }
                if ("BETWEEN".equals(upper) || "NOT BETWEEN".equals(upper)) {
                    scope.betweenPendingAnd = true;
                    currentLine.bodyTokens.add(new RenderedToken(SqlTokenType.KEYWORD, casedKw, false, false));
                    continue;
                }

                // Major clauses (SELECT, FROM, WHERE, GROUP BY, ORDER BY, SET, VALUES, UNION, ...)
                if (atScopeTopLevel && scope.caseDepth == 0 && MAJOR_CLAUSES.contains(upper)) {
                    ClauseKind newClause = classifyClause(upper);
                    scope.currentClause = newClause;
                    scope.afterJoinOn = false;
                    scope.betweenPendingAnd = false;

                    if (newClause == ClauseKind.SELECT) {
                        scope.selectExpandColumns = shouldExpandSelectColumns(tokens, i, parenDepth, config);
                    }

                    boolean breakMajor = config.isMajorClauses() && !currentLine.isEmpty();
                    if (breakMajor || currentLine.isEmpty()) {
                        LogicalLine clauseLine = new LogicalLine(
                            scope.id, scope.baseIndent, LineKind.NORMAL, newClause, casedKw, null
                        );
                        if (currentLine.isEmpty()) {
                            currentLine = replaceEmptyLine(lines, clauseLine);
                        } else {
                            currentLine = clauseLine;
                            lines.add(currentLine);
                        }
                    } else {
                        currentLine.bodyTokens.add(new RenderedToken(SqlTokenType.KEYWORD, casedKw, false, false));
                    }
                    continue;
                }

                // JOIN clauses
                if (atScopeTopLevel && scope.caseDepth == 0 && JOIN_CLAUSES.contains(upper)) {
                    scope.currentClause = ClauseKind.JOIN;
                    scope.afterJoinOn = false;
                    scope.betweenPendingAnd = false;
                    if (config.isJoinBreak() && !currentLine.isEmpty()) {
                        currentLine = new LogicalLine(
                            scope.id, scope.baseIndent, LineKind.NORMAL, ClauseKind.JOIN, casedKw, null
                        );
                        lines.add(currentLine);
                    } else if (currentLine.isEmpty()) {
                        currentLine = replaceEmptyLine(lines, new LogicalLine(
                            scope.id, scope.baseIndent, LineKind.NORMAL, ClauseKind.JOIN, casedKw, null
                        ));
                    } else {
                        currentLine.bodyTokens.add(new RenderedToken(SqlTokenType.KEYWORD, casedKw, false, false));
                    }
                    continue;
                }

                // ON after JOIN
                if (atScopeTopLevel && scope.caseDepth == 0 && "ON".equals(upper) && scope.currentClause == ClauseKind.JOIN) {
                    scope.currentClause = ClauseKind.ON;
                    scope.afterJoinOn = true;
                    if (config.isJoinOnNewLine() && !currentLine.isEmpty()) {
                        currentLine = new LogicalLine(
                            scope.id, scope.baseIndent, LineKind.NORMAL, ClauseKind.ON, casedKw, null
                        );
                        lines.add(currentLine);
                    } else {
                        currentLine.bodyTokens.add(new RenderedToken(SqlTokenType.KEYWORD, casedKw, false, false));
                    }
                    continue;
                }

                // Logical operators (AND / OR)
                if (atScopeTopLevel && scope.caseDepth == 0 && ("AND".equals(upper) || "OR".equals(upper))) {
                    if (i == 0 && currentLine.isEmpty() && scope.currentClause == ClauseKind.NONE) {
                        // Leading AND/OR inside a MyBatis <if>/<when> fragment stays flush at fragment base indent,
                        // and activates WHERE mode for any subsequent AND/OR in the same fragment.
                        scope.currentClause = ClauseKind.WHERE;
                        currentLine.bodyTokens.add(new RenderedToken(SqlTokenType.KEYWORD, casedKw, false, false));
                        continue;
                    }
                    if ("AND".equals(upper) && scope.betweenPendingAnd) {
                        scope.betweenPendingAnd = false;
                        currentLine.bodyTokens.add(new RenderedToken(SqlTokenType.KEYWORD, casedKw, false, false));
                        continue;
                    }
                    if (scope.currentClause == ClauseKind.WHERE
                        || scope.currentClause == ClauseKind.HAVING
                        || scope.currentClause == ClauseKind.ON
                        || scope.currentClause == ClauseKind.QUALIFY) {
                        if (config.getLogicalOperator() == OperatorPosition.BEFORE) {
                            if (currentLine.isEmpty()) {
                                currentLine = replaceEmptyLine(lines, new LogicalLine(
                                    scope.id, scope.baseIndent, LineKind.LEADING_LOGICAL, scope.currentClause, casedKw, null
                                ));
                            } else {
                                currentLine = new LogicalLine(
                                    scope.id, scope.baseIndent, LineKind.LEADING_LOGICAL, scope.currentClause, casedKw, null
                                );
                                lines.add(currentLine);
                            }
                        } else {
                            currentLine.bodyTokens.add(new RenderedToken(SqlTokenType.KEYWORD, casedKw, false, false));
                            if (next != null && next.getType() != SqlTokenType.LINE_COMMENT) {
                                currentLine = new LogicalLine(
                                    scope.id, scope.baseIndent, LineKind.CONTINUATION, scope.currentClause, null, null
                                );
                                lines.add(currentLine);
                            }
                        }
                        continue;
                    }
                }

                currentLine.bodyTokens.add(new RenderedToken(SqlTokenType.KEYWORD, casedKw, false, false));
                continue;
            }

            // 5. Commas
            if (tok.getType() == SqlTokenType.COMMA) {
                if (isForceNewlineInsertInnerParen(scope, parenDepth, config) && scope.caseDepth == 0 && next != null) {
                    currentLine = new LogicalLine(
                        scope.id, scope.baseIndent, LineKind.INSERT_ALIGNED_PAREN, scope.currentClause, null, ","
                    );
                    lines.add(currentLine);
                    continue;
                }
                boolean shouldBreakComma = shouldBreakOnComma(scope, atScopeTopLevel, next, config);
                if (!shouldBreakComma) {
                    currentLine.bodyTokens.add(new RenderedToken(SqlTokenType.COMMA, ",", true, false));
                    continue;
                }
                if (config.getCommaPosition() == CommaPosition.AFTER) {
                    currentLine.bodyTokens.add(new RenderedToken(SqlTokenType.COMMA, ",", true, false));
                    if (next != null && next.getType() != SqlTokenType.LINE_COMMENT) {
                        currentLine = new LogicalLine(
                            scope.id, scope.baseIndent, LineKind.CONTINUATION, scope.currentClause, null, null
                        );
                        lines.add(currentLine);
                    }
                } else {
                    if (next != null) {
                        currentLine = new LogicalLine(
                            scope.id, scope.baseIndent, LineKind.LEADING_COMMA, scope.currentClause, null, ","
                        );
                        lines.add(currentLine);
                    } else {
                        currentLine.bodyTokens.add(new RenderedToken(SqlTokenType.COMMA, ",", true, false));
                    }
                }
                continue;
            }

            // 6. Dots and brackets
            if (tok.getType() == SqlTokenType.DOT) {
                currentLine.bodyTokens.add(new RenderedToken(SqlTokenType.DOT, ".", true, true));
                continue;
            }
            if (tok.getType() == SqlTokenType.LBRACKET) {
                currentLine.bodyTokens.add(new RenderedToken(SqlTokenType.LBRACKET, "[", true, true));
                continue;
            }
            if (tok.getType() == SqlTokenType.RBRACKET) {
                currentLine.bodyTokens.add(new RenderedToken(SqlTokenType.RBRACKET, "]", true, false));
                continue;
            }

            // 7. Operators (handle unary +/- and Postgres ::)
            if (tok.getType() == SqlTokenType.OPERATOR) {
                String opText = tok.getText();
                if (NO_SPACE_AROUND_OPERATORS.contains(opText)) {
                    currentLine.bodyTokens.add(new RenderedToken(SqlTokenType.OPERATOR, opText, true, true));
                } else if (("+" .equals(opText) || "-".equals(opText)) && isUnaryOperator(prev)) {
                    currentLine.bodyTokens.add(new RenderedToken(SqlTokenType.OPERATOR, opText, false, true));
                } else {
                    currentLine.bodyTokens.add(new RenderedToken(SqlTokenType.OPERATOR, opText, false, false));
                }
                continue;
            }

            // 8. Functions, DataTypes, Identifiers, Literals, Placeholders
            String formattedText = switch (tok.getType()) {
                case FUNCTION -> config.getFunctionCase().apply(tok.getText());
                case DATA_TYPE -> config.getDataTypeCase().apply(tok.getText());
                case IDENTIFIER -> config.getIdentifierCase().apply(tok.getText());
                default -> tok.getText();
            };
            currentLine.bodyTokens.add(new RenderedToken(tok.getType(), formattedText, false, false));
        }

        // Remove empty trailing lines if any
        List<LogicalLine> cleaned = new ArrayList<>(lines.size());
        for (LogicalLine line : lines) {
            if (!line.isEmpty()) {
                cleaned.add(line);
            }
        }
        return cleaned;
    }

    private static int computeSubqueryBaseIndent(LogicalLine openLine, ScopeState parentScope, ResolvedFormatConfig config) {
        int indentWidth = Math.max(1, config.indentDisplayWidth());
        if (openLine.kind == LineKind.INSERT_ALIGNED_PAREN) {
            int parenOffset = INSERT_PAREN_ALIGN_OFFSET
                + (openLine.leadingComma != null && !openLine.leadingComma.isEmpty() ? 2 : 0);
            return openLine.baseIndentLevel + (parenOffset / indentWidth) + 1;
        }
        int openLineEffectiveIndent = openLine.baseIndentLevel;
        if (config.getKeywordAlignment() == KeywordAlignment.NONE) {
            boolean extraIndent = openLine.kind == LineKind.LEADING_LOGICAL
                || openLine.kind == LineKind.LEADING_COMMA
                || (openLine.kind == LineKind.CONTINUATION && openLine.clause != ClauseKind.NONE);
            if (extraIndent) {
                openLineEffectiveIndent++;
            }
        }
        return Math.max(parentScope.baseIndent, openLineEffectiveIndent) + 1;
    }

    private static void adjustRiverSubqueryIndents(List<LogicalLine> lines,
                                                   List<ScopeState> allScopes,
                                                   ResolvedFormatConfig config) {
        java.util.Map<Integer, Integer> scopeRiverWidth = computeScopeRiverWidths(lines, config);
        int indentWidth = Math.max(1, config.indentDisplayWidth());
        KeywordAlignment align = config.getKeywordAlignment();
        for (ScopeState subScope : allScopes) {
            if (subScope.openLine == null) {
                continue;
            }
            LogicalLine openLine = subScope.openLine;
            int riverWidth = scopeRiverWidth.getOrDefault(subScope.openLineScopeId, 0);
            int targetBaseIndent;
            if (openLine.kind == LineKind.INSERT_ALIGNED_PAREN) {
                int offset = (riverWidth > 0 ? riverWidth + 1 : INSERT_PAREN_ALIGN_OFFSET)
                    + (openLine.leadingComma != null && !openLine.leadingComma.isEmpty() ? 2 : 0);
                targetBaseIndent = openLine.baseIndentLevel + (offset / indentWidth) + 1;
            } else if (riverWidth > 0) {
                boolean hasLeadKw = openLine.leadingKeyword != null && !openLine.leadingKeyword.isEmpty();
                boolean hasLeadComma = openLine.leadingComma != null && !openLine.leadingComma.isEmpty();
                if (!hasLeadKw && !hasLeadComma) {
                    targetBaseIndent = openLine.baseIndentLevel + ((riverWidth + 1) / indentWidth) + 1;
                } else if (align == KeywordAlignment.RIGHT) {
                    int pad = hasLeadKw
                        ? Math.max(0, riverWidth - openLine.leadingKeyword.length())
                        : Math.max(0, riverWidth - 1);
                    targetBaseIndent = openLine.baseIndentLevel + (pad / indentWidth) + 1;
                } else {
                    targetBaseIndent = openLine.baseIndentLevel + 1;
                }
            } else {
                targetBaseIndent = openLine.baseIndentLevel + 1;
            }
            int delta = targetBaseIndent - subScope.baseIndent;
            if (delta != 0) {
                subScope.baseIndent = targetBaseIndent;
                for (LogicalLine line : lines) {
                    if (line.scopeId == subScope.id || line.closeSubqueryScopeId == subScope.id) {
                        line.baseIndentLevel += delta;
                    }
                }
            }
        }
    }

    private static LogicalLine appendLine(List<LogicalLine> lines, LogicalLine line) {
        lines.add(line);
        return line;
    }

    private static boolean isForceNewlineInsertClause(ScopeState scope, ResolvedFormatConfig config) {
        return config.getInsertWidthMode() == InsertWidthMode.FORCE_NEWLINE
            && (scope.currentClause == ClauseKind.INSERT || scope.currentClause == ClauseKind.VALUES);
    }

    private static boolean isForceNewlineInsertOuterParen(ScopeState scope, int parenDepth, ResolvedFormatConfig config) {
        return isForceNewlineInsertClause(scope, config) && parenDepth == scope.parenDepthAtEntry;
    }

    private static boolean isForceNewlineInsertInnerParen(ScopeState scope, int parenDepth, ResolvedFormatConfig config) {
        return isForceNewlineInsertClause(scope, config) && parenDepth == scope.parenDepthAtEntry + 1;
    }

    private static LogicalLine replaceEmptyLine(List<LogicalLine> lines, LogicalLine replacement) {
        if (!lines.isEmpty() && lines.get(lines.size() - 1).isEmpty()) {
            lines.set(lines.size() - 1, replacement);
        } else {
            lines.add(replacement);
        }
        return replacement;
    }

    private static boolean shouldAttachLparen(SqlToken prev) {
        if (prev == null) {
            return false;
        }
        return prev.getType() == SqlTokenType.FUNCTION
            || prev.getType() == SqlTokenType.DATA_TYPE
            || prev.getType() == SqlTokenType.IDENTIFIER
            || prev.getType() == SqlTokenType.QUOTED_IDENTIFIER
            || prev.getType() == SqlTokenType.RBRACKET;
    }

    private static boolean isUnaryOperator(SqlToken prev) {
        if (prev == null) {
            return true;
        }
        if (prev.getType() == SqlTokenType.LPAREN
            || prev.getType() == SqlTokenType.COMMA
            || prev.getType() == SqlTokenType.OPERATOR
            || prev.getType() == SqlTokenType.LBRACKET) {
            return true;
        }
        return prev.getType() == SqlTokenType.KEYWORD && UNARY_PREFIX_TRIGGERS.contains(prev.upperText());
    }

    private static boolean isSubqueryStart(List<SqlToken> tokens, int lparenIndex) {
        for (int j = lparenIndex + 1; j < tokens.size(); j++) {
            SqlToken t = tokens.get(j);
            if (t.getType() == SqlTokenType.LINE_COMMENT || t.getType() == SqlTokenType.BLOCK_COMMENT) {
                continue;
            }
            return t.getType() == SqlTokenType.KEYWORD && QUERY_START_CLAUSES.contains(t.upperText());
        }
        return false;
    }

    private static boolean shouldExpandSelectColumns(List<SqlToken> tokens, int selectIdx, int baseDepth, ResolvedFormatConfig config) {
        SelectColumnsMode mode = config.getSelectColumns();
        if (mode == SelectColumnsMode.ALWAYS) {
            return true;
        }
        if (mode == SelectColumnsMode.NEVER) {
            return false;
        }
        // AUTO: inspect normalized length of the projection list until FROM / end at same depth
        int depth = baseDepth;
        int commaCount = 0;
        int estimatedLength = "SELECT ".length() + baseDepth * config.indentDisplayWidth();
        for (int i = selectIdx + 1; i < tokens.size(); i++) {
            SqlToken t = tokens.get(i);
            if (t.getType() == SqlTokenType.LINE_COMMENT) {
                return true;
            }
            if (t.getType() == SqlTokenType.MYBATIS_BLOCK_TAG) {
                return true;
            }
            if (t.getType() == SqlTokenType.LPAREN) {
                depth++;
            } else if (t.getType() == SqlTokenType.RPAREN) {
                if (depth == baseDepth) {
                    break;
                }
                depth--;
            } else if (depth == baseDepth) {
                if (t.getType() == SqlTokenType.KEYWORD && MAJOR_CLAUSES.contains(t.upperText())) {
                    break;
                }
                if (t.getType() == SqlTokenType.COMMA) {
                    commaCount++;
                }
            }
            estimatedLength += t.getText().length() + 1;
            if (estimatedLength > config.getMaxLineLength()) {
                return true;
            }
        }
        return commaCount > 0 && estimatedLength > config.getMaxLineLength();
    }

    private static boolean shouldBreakOnComma(ScopeState scope, boolean atScopeTopLevel, SqlToken next, ResolvedFormatConfig config) {
        if (next == null) {
            return false;
        }
        if (!atScopeTopLevel || scope.caseDepth > 0) {
            return false;
        }
        return switch (scope.currentClause) {
            case SELECT -> scope.selectExpandColumns;
            case GROUP_BY, ORDER_BY, SET, RETURNING -> true;
            case FROM -> scope.selectExpandColumns;
            default -> false;
        };
    }

    private static ClauseKind classifyClause(String upper) {
        return switch (upper) {
            case "WITH", "WITH RECURSIVE" -> ClauseKind.WITH;
            case "SELECT" -> ClauseKind.SELECT;
            case "FROM" -> ClauseKind.FROM;
            case "WHERE" -> ClauseKind.WHERE;
            case "GROUP BY" -> ClauseKind.GROUP_BY;
            case "HAVING" -> ClauseKind.HAVING;
            case "QUALIFY" -> ClauseKind.QUALIFY;
            case "ORDER BY" -> ClauseKind.ORDER_BY;
            case "LIMIT", "OFFSET", "FETCH FIRST", "FETCH NEXT" -> ClauseKind.LIMIT;
            case "INSERT", "INSERT INTO", "INSERT IGNORE", "REPLACE INTO", "INSERT ALL", "INTO" -> ClauseKind.INSERT;
            case "VALUES" -> ClauseKind.VALUES;
            case "UPDATE" -> ClauseKind.UPDATE;
            case "SET" -> ClauseKind.SET;
            case "DELETE", "DELETE FROM" -> ClauseKind.DELETE;
            case "RETURNING" -> ClauseKind.RETURNING;
            default -> ClauseKind.OTHER;
        };
    }

    private List<LogicalLine> wrapLongLines(List<LogicalLine> lines, ResolvedFormatConfig config, int insertMaxLen) {
        java.util.Map<Integer, Integer> scopeRiverWidth = computeScopeRiverWidths(lines, config);
        return wrapLongLinesInternal(lines, config, insertMaxLen, scopeRiverWidth);
    }

    private List<LogicalLine> wrapLongLinesInternal(List<LogicalLine> lines,
                                                    ResolvedFormatConfig config,
                                                    int insertMaxLen,
                                                    java.util.Map<Integer, Integer> scopeRiverWidth) {
        List<LogicalLine> result = new ArrayList<>(lines.size());
        for (LogicalLine line : lines) {
            if (line.kind == LineKind.BLOCK_MARKER || line.bodyTokens.size() <= 3) {
                result.add(line);
                continue;
            }
            boolean isInsertLine = line.clause == ClauseKind.INSERT || line.clause == ClauseKind.VALUES;
            int maxLen = isInsertLine ? insertMaxLen : config.getMaxLineLength();
            if (maxLen <= 0) {
                result.add(line);
                continue;
            }
            String preview = joinBodyTokens(line.bodyTokens);
            int prefixLen = computeRenderedPrefixLength(line, config, scopeRiverWidth);
            if (prefixLen + preview.length() <= maxLen) {
                result.add(line);
                continue;
            }
            // Split deterministically at top-level commas, logical operators, or (for INSERT/VALUES) outer paren commas
            int splitIdx = findSplitIndex(line.bodyTokens, prefixLen, maxLen, line.initialParenDepth, isInsertLine);
            if (splitIdx <= 0 || splitIdx >= line.bodyTokens.size()) {
                result.add(line);
                continue;
            }
            boolean leadingCommaSplit = config.getCommaPosition() == CommaPosition.BEFORE
                && splitIdx > 1
                && line.bodyTokens.get(splitIdx - 1).type == SqlTokenType.COMMA;

            LogicalLine head = new LogicalLine(line.scopeId, line.baseIndentLevel, line.kind, line.clause, line.leadingKeyword, line.leadingComma);
            head.initialParenDepth = line.initialParenDepth;
            head.bodyTokens.addAll(line.bodyTokens.subList(0, leadingCommaSplit ? splitIdx - 1 : splitIdx));
            result.add(head);

            LogicalLine tail = new LogicalLine(
                line.scopeId,
                line.baseIndentLevel,
                leadingCommaSplit ? LineKind.LEADING_COMMA : LineKind.CONTINUATION,
                line.clause,
                null,
                leadingCommaSplit ? "," : null
            );
            tail.initialParenDepth = computeParenDepthAt(line.bodyTokens, line.initialParenDepth, splitIdx);
            tail.bodyTokens.addAll(line.bodyTokens.subList(splitIdx, line.bodyTokens.size()));
            // Recursively wrap tail if still too long
            result.addAll(wrapLongLinesInternal(List.of(tail), config, insertMaxLen, scopeRiverWidth));
        }
        return result;
    }

    private static java.util.Map<Integer, Integer> computeScopeRiverWidths(List<LogicalLine> lines, ResolvedFormatConfig config) {
        java.util.Map<Integer, Integer> scopeRiverWidth = new java.util.HashMap<>();
        if (config.getKeywordAlignment() != KeywordAlignment.NONE) {
            for (LogicalLine line : lines) {
                if (line.leadingKeyword != null && !line.leadingKeyword.isEmpty()) {
                    scopeRiverWidth.merge(line.scopeId, line.leadingKeyword.length(), Math::max);
                }
            }
        }
        return scopeRiverWidth;
    }

    private static int computeRenderedPrefixLength(LogicalLine line,
                                                   ResolvedFormatConfig config,
                                                   java.util.Map<Integer, Integer> scopeRiverWidth) {
        int baseLen = line.baseIndentLevel * config.indentDisplayWidth();
        int indentWidth = config.indentDisplayWidth();
        KeywordAlignment align = config.getKeywordAlignment();
        if (align != KeywordAlignment.NONE) {
            int riverWidth = scopeRiverWidth.getOrDefault(line.scopeId, 0);
            if (riverWidth > 0) {
                if ((line.leadingKeyword != null && !line.leadingKeyword.isEmpty())
                    || (line.leadingComma != null && !line.leadingComma.isEmpty())) {
                    return baseLen + riverWidth + 1;
                }
                return baseLen + riverWidth + 1;
            }
        }
        if (line.kind == LineKind.INSERT_ALIGNED_PAREN) {
            int offset = (align != KeywordAlignment.NONE && scopeRiverWidth.getOrDefault(line.scopeId, 0) > 0)
                ? scopeRiverWidth.get(line.scopeId) + 1
                : INSERT_PAREN_ALIGN_OFFSET;
            return baseLen + offset + (line.leadingComma != null && !line.leadingComma.isEmpty() ? 2 : 0);
        }
        if (line.leadingKeyword != null && !line.leadingKeyword.isEmpty()) {
            int extra = line.kind == LineKind.LEADING_LOGICAL ? indentWidth : 0;
            return baseLen + extra + line.leadingKeyword.length() + 1;
        }
        if (line.leadingComma != null && !line.leadingComma.isEmpty()) {
            return baseLen + indentWidth + 2;
        }
        if (line.kind == LineKind.CONTINUATION && line.clause != ClauseKind.NONE) {
            return baseLen + indentWidth;
        }
        return baseLen;
    }

    private static int computeParenDepthAt(List<RenderedToken> tokens, int initialDepth, int endExclusive) {
        int depth = initialDepth;
        for (int i = 0; i < endExclusive && i < tokens.size(); i++) {
            RenderedToken t = tokens.get(i);
            if (t.type == SqlTokenType.LPAREN) {
                depth++;
            } else if (t.type == SqlTokenType.RPAREN && depth > 0) {
                depth--;
            }
        }
        return depth;
    }

    private static int findSplitIndex(List<RenderedToken> tokens,
                                      int prefixLen,
                                      int maxLen,
                                      int initialDepth,
                                      boolean allowInnerParenComma) {
        int depth = initialDepth;
        int len = prefixLen;
        int lastDepth0CommaAfter = -1;
        int lastDepth0Logical = -1;
        int lastDepth1CommaAfter = -1;
        boolean exceeded = false;
        for (int i = 0; i < tokens.size(); i++) {
            RenderedToken t = tokens.get(i);
            if (t.type == SqlTokenType.LPAREN) {
                depth++;
            } else if (t.type == SqlTokenType.RPAREN && depth > 0) {
                depth--;
            }

            if (i > 0 && !t.attachNoSpaceBefore && !tokens.get(i - 1).attachNoSpaceAfter) {
                len++;
            }
            len += t.text.length();

            if (len > maxLen) {
                exceeded = true;
                if (lastDepth0Logical > 0) {
                    return lastDepth0Logical;
                }
                if (lastDepth0CommaAfter > 0 && lastDepth0CommaAfter < tokens.size()) {
                    return lastDepth0CommaAfter;
                }
                if (allowInnerParenComma && lastDepth1CommaAfter > 0 && lastDepth1CommaAfter < tokens.size()) {
                    return lastDepth1CommaAfter;
                }
            }

            if (i > 0 && i + 1 < tokens.size()) {
                if (depth == 0) {
                    if (t.type == SqlTokenType.COMMA) {
                        if (exceeded) {
                            return i + 1;
                        }
                        lastDepth0CommaAfter = i + 1;
                    } else if (t.type == SqlTokenType.KEYWORD
                        && ("AND".equalsIgnoreCase(t.text) || "OR".equalsIgnoreCase(t.text))) {
                        if (exceeded) {
                            return i;
                        }
                        lastDepth0Logical = i;
                    }
                } else if (allowInnerParenComma && depth == 1 && t.type == SqlTokenType.COMMA) {
                    if (exceeded) {
                        return i + 1;
                    }
                    lastDepth1CommaAfter = i + 1;
                }
            }
        }
        return -1;
    }

    private String renderLines(List<LogicalLine> lines, ResolvedFormatConfig config) {
        String indentUnit = config.indentUnit();
        KeywordAlignment kwAlign = config.getKeywordAlignment();

        // Precompute river width per scopeId for LEFT / RIGHT keyword alignment
        java.util.Map<Integer, Integer> scopeRiverWidth = new java.util.HashMap<>();
        if (kwAlign != KeywordAlignment.NONE) {
            for (LogicalLine line : lines) {
                if (line.leadingKeyword != null && !line.leadingKeyword.isEmpty()) {
                    scopeRiverWidth.merge(line.scopeId, line.leadingKeyword.length(), Math::max);
                }
            }
        }

        // Precompute rendered body strings so alignment passes operate identically on first and subsequent runs
        List<String> bodyStrings = new ArrayList<>(lines.size());
        for (LogicalLine line : lines) {
            bodyStrings.add(joinBodyTokens(line.bodyTokens));
        }

        if (config.isAlignAliases()) {
            applyAliasAlignment(lines, bodyStrings);
        }
        if (config.isAlignOperators()) {
            applyOperatorAlignment(lines, bodyStrings);
        }

        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) {
                sb.append('\n');
            }
            LogicalLine line = lines.get(i);
            String baseIndent = indentUnit.repeat(Math.max(0, line.baseIndentLevel));
            String body = bodyStrings.get(i);

            if (line.kind == LineKind.BLOCK_MARKER) {
                sb.append(baseIndent).append(body);
                continue;
            }

            if (isStandaloneCloseParen(body)
                && line.kind == LineKind.CONTINUATION
                && line.subqueryOpenLineIndex >= 0) {
                appendCloseParenAtOpenLineStart(
                    sb, line, lines, bodyStrings, config, scopeRiverWidth, indentUnit, body
                );
                continue;
            }

            int parenAlignOffset = resolveParenAlignOffset(
                line, lines, bodyStrings, config, scopeRiverWidth, indentUnit
            );
            if (kwAlign == KeywordAlignment.NONE) {
                renderStandardLine(sb, baseIndent, indentUnit, line, body, parenAlignOffset);
            } else {
                int riverWidth = scopeRiverWidth.getOrDefault(line.scopeId, 0);
                renderRiverAlignedLine(sb, baseIndent, indentUnit, kwAlign, riverWidth, line, body, parenAlignOffset);
            }
        }
        return sb.toString();
    }

    private static int resolveParenAlignOffset(LogicalLine line,
                                               List<LogicalLine> lines,
                                               List<String> bodyStrings,
                                               ResolvedFormatConfig config,
                                               java.util.Map<Integer, Integer> scopeRiverWidth,
                                               String indentUnit) {
        if (line.kind != LineKind.INSERT_ALIGNED_PAREN) {
            return INSERT_PAREN_ALIGN_OFFSET;
        }
        if (line.subqueryOpenLineIndex >= 0 && line.subqueryOpenLineIndex < lines.size()) {
            LogicalLine openLine = lines.get(line.subqueryOpenLineIndex);
            String openBody = bodyStrings.get(line.subqueryOpenLineIndex);
            KeywordAlignment kwAlign = config.getKeywordAlignment();
            StringBuilder openRendered = new StringBuilder();
            String openBaseIndent = indentUnit.repeat(Math.max(0, openLine.baseIndentLevel));
            if (kwAlign == KeywordAlignment.NONE) {
                renderStandardLine(openRendered, openBaseIndent, indentUnit, openLine, openBody, INSERT_PAREN_ALIGN_OFFSET);
            } else {
                int riverWidth = scopeRiverWidth.getOrDefault(openLine.scopeId, 0);
                renderRiverAlignedLine(
                    openRendered, openBaseIndent, indentUnit, kwAlign, riverWidth, openLine, openBody, INSERT_PAREN_ALIGN_OFFSET
                );
            }
            int parenCol = openRendered.toString().indexOf('(');
            if (parenCol >= 0) {
                String closeBaseIndent = indentUnit.repeat(Math.max(0, line.baseIndentLevel));
                return Math.max(0, parenCol - closeBaseIndent.length());
            }
        }
        if (config.getKeywordAlignment() != KeywordAlignment.NONE
            && scopeRiverWidth.getOrDefault(line.scopeId, 0) > 0) {
            return scopeRiverWidth.get(line.scopeId) + 1;
        }
        return INSERT_PAREN_ALIGN_OFFSET;
    }

    private static void renderStandardLine(StringBuilder sb,
                                           String baseIndent,
                                           String indentUnit,
                                           LogicalLine line,
                                           String body,
                                           int parenAlignOffset) {
        sb.append(baseIndent);
        if (line.kind == LineKind.INSERT_ALIGNED_PAREN) {
            appendInsertAlignedParenBody(sb, parenAlignOffset, line, body);
            return;
        }
        if (line.leadingKeyword != null && !line.leadingKeyword.isEmpty()) {
            if (line.kind == LineKind.LEADING_LOGICAL) {
                sb.append(indentUnit);
            }
            sb.append(line.leadingKeyword);
            if (!body.isEmpty()) {
                sb.append(' ').append(body);
            }
        } else if (line.leadingComma != null && !line.leadingComma.isEmpty()) {
            sb.append(indentUnit).append(line.leadingComma);
            if (!body.isEmpty()) {
                sb.append(' ').append(body);
            }
        } else {
            if (line.kind == LineKind.CONTINUATION && line.clause != ClauseKind.NONE && !isStandaloneCloseParen(body)) {
                sb.append(indentUnit);
            }
            sb.append(body);
        }
    }

    private static void renderRiverAlignedLine(StringBuilder sb,
                                               String baseIndent,
                                               String indentUnit,
                                               KeywordAlignment align,
                                               int riverWidth,
                                               LogicalLine line,
                                               String body,
                                               int parenAlignOffset) {
        sb.append(baseIndent);
        if (riverWidth <= 0) {
            renderStandardLine(sb, "", indentUnit, line, body, parenAlignOffset);
            return;
        }
        if (line.kind == LineKind.INSERT_ALIGNED_PAREN) {
            appendInsertAlignedParenBody(sb, parenAlignOffset, line, body);
            return;
        }
        if (line.leadingKeyword != null && !line.leadingKeyword.isEmpty()) {
            int pad = Math.max(0, riverWidth - line.leadingKeyword.length());
            if (align == KeywordAlignment.RIGHT) {
                sb.append(" ".repeat(pad)).append(line.leadingKeyword);
            } else {
                sb.append(line.leadingKeyword).append(" ".repeat(pad));
            }
            if (!body.isEmpty()) {
                sb.append(' ').append(body);
            }
        } else if (line.leadingComma != null && !line.leadingComma.isEmpty()) {
            // Align leading comma with the body column (riverWidth + 1)
            int prefixPad = Math.max(0, riverWidth - 1);
            sb.append(" ".repeat(prefixPad)).append(line.leadingComma);
            if (!body.isEmpty()) {
                sb.append(' ').append(body);
            }
        } else {
            if (isStandaloneCloseParen(body)) {
                sb.append(body);
            } else {
                sb.append(" ".repeat(riverWidth + 1)).append(body);
            }
        }
    }

    private static void appendInsertAlignedParenBody(StringBuilder sb, int offset, LogicalLine line, String body) {
        sb.append(" ".repeat(offset));
        if (line.leadingComma != null && !line.leadingComma.isEmpty()) {
            sb.append(line.leadingComma);
            if (!body.isEmpty()) {
                sb.append(' ').append(body);
            }
        } else {
            sb.append(body);
        }
    }

    private static boolean isStandaloneCloseParen(String body) {
        String t = body.trim();
        return t.equals(")") || t.startsWith(") ") || t.startsWith("),") || t.startsWith(");");
    }

    private static void appendCloseParenAtOpenLineStart(StringBuilder sb,
                                                        LogicalLine closeLine,
                                                        List<LogicalLine> lines,
                                                        List<String> bodyStrings,
                                                        ResolvedFormatConfig config,
                                                        java.util.Map<Integer, Integer> scopeRiverWidth,
                                                        String indentUnit,
                                                        String body) {
        if (closeLine.subqueryOpenLineIndex < 0 || closeLine.subqueryOpenLineIndex >= lines.size()) {
            sb.append(indentUnit.repeat(Math.max(0, closeLine.baseIndentLevel))).append(body);
            return;
        }
        LogicalLine openLine = lines.get(closeLine.subqueryOpenLineIndex);
        String openBody = bodyStrings.get(closeLine.subqueryOpenLineIndex);
        StringBuilder openRendered = new StringBuilder();
        KeywordAlignment kwAlign = config.getKeywordAlignment();
        String openBaseIndent = indentUnit.repeat(Math.max(0, openLine.baseIndentLevel));
        if (kwAlign == KeywordAlignment.NONE) {
            renderStandardLine(openRendered, openBaseIndent, indentUnit, openLine, openBody, INSERT_PAREN_ALIGN_OFFSET);
        } else {
            int riverWidth = scopeRiverWidth.getOrDefault(openLine.scopeId, 0);
            renderRiverAlignedLine(
                openRendered, openBaseIndent, indentUnit, kwAlign, riverWidth, openLine, openBody, INSERT_PAREN_ALIGN_OFFSET
            );
        }
        String openText = openRendered.toString();
        int contentStart = 0;
        while (contentStart < openText.length() && Character.isWhitespace(openText.charAt(contentStart))) {
            contentStart++;
        }
        sb.append(openText, 0, contentStart).append(body.trim());
    }

    private static void applyAliasAlignment(List<LogicalLine> lines, List<String> bodyStrings) {
        int i = 0;
        while (i < lines.size()) {
            if (lines.get(i).clause != ClauseKind.SELECT) {
                i++;
                continue;
            }
            int scopeId = lines.get(i).scopeId;
            int start = i;
            while (i < lines.size() && lines.get(i).clause == ClauseKind.SELECT && lines.get(i).scopeId == scopeId) {
                i++;
            }
            // Find max expression length before " AS " in [start, i)
            int maxLeft = 0;
            int[] splitPositions = new int[i - start];
            for (int k = start; k < i; k++) {
                String body = bodyStrings.get(k);
                int idx = findTopLevelAsIndex(lines.get(k).bodyTokens, body);
                splitPositions[k - start] = idx;
                if (idx > 0) {
                    maxLeft = Math.max(maxLeft, idx);
                }
            }
            if (maxLeft == 0) {
                continue;
            }
            for (int k = start; k < i; k++) {
                int idx = splitPositions[k - start];
                if (idx > 0 && idx < maxLeft) {
                    String body = bodyStrings.get(k);
                    String left = body.substring(0, idx);
                    String right = body.substring(idx);
                    bodyStrings.set(k, left + " ".repeat(maxLeft - idx) + right);
                }
            }
        }
    }

    private static int findTopLevelAsIndex(List<RenderedToken> tokens, String renderedBody) {
        // Scan renderedBody outside quotes/comments/parens for " AS "
        int paren = 0;
        boolean inSingle = false;
        boolean inDouble = false;
        String upper = renderedBody.toUpperCase(Locale.ROOT);
        for (int i = 0; i < renderedBody.length(); i++) {
            char c = renderedBody.charAt(i);
            if (c == '\'' && !inDouble) {
                inSingle = !inSingle;
            } else if (c == '"' && !inSingle) {
                inDouble = !inDouble;
            } else if (!inSingle && !inDouble) {
                if (c == '(') paren++;
                else if (c == ')' && paren > 0) paren--;
                else if (paren == 0 && i > 0 && upper.startsWith(" AS ", i)) {
                    // Skip if line comment precedes
                    int lc = renderedBody.indexOf("--");
                    if (lc >= 0 && lc < i) {
                        return -1;
                    }
                    return i;
                }
            }
        }
        return -1;
    }

    private static void applyOperatorAlignment(List<LogicalLine> lines, List<String> bodyStrings) {
        int i = 0;
        while (i < lines.size()) {
            LogicalLine current = lines.get(i);
            ClauseKind clause = current.clause;
            if (current.kind == LineKind.BLOCK_MARKER
                || (clause != ClauseKind.SET && clause != ClauseKind.WHERE && clause != ClauseKind.ON && clause != ClauseKind.HAVING)) {
                i++;
                continue;
            }
            int scopeId = current.scopeId;
            int start = i;
            while (i < lines.size()
                && lines.get(i).scopeId == scopeId
                && lines.get(i).clause == clause
                && lines.get(i).kind != LineKind.BLOCK_MARKER) {
                i++;
            }
            if (i - start < 2) {
                continue;
            }
            int maxLeft = 0;
            int[] opOffsets = new int[i - start];
            for (int k = start; k < i; k++) {
                int opIdx = findAlignableOperatorCharIndex(lines.get(k).bodyTokens);
                opOffsets[k - start] = opIdx;
                if (opIdx > 0) {
                    maxLeft = Math.max(maxLeft, opIdx);
                }
            }
            if (maxLeft == 0) {
                continue;
            }
            for (int k = start; k < i; k++) {
                int opIdx = opOffsets[k - start];
                if (opIdx > 0 && opIdx < maxLeft) {
                    String body = bodyStrings.get(k);
                    if (opIdx <= body.length()) {
                        String left = body.substring(0, opIdx);
                        String right = body.substring(opIdx);
                        bodyStrings.set(k, left + " ".repeat(maxLeft - opIdx) + right);
                    }
                }
            }
        }
    }

    private static int findAlignableOperatorCharIndex(List<RenderedToken> tokens) {
        int depth = 0;
        int pos = 0;
        for (int i = 0; i < tokens.size(); i++) {
            RenderedToken t = tokens.get(i);
            if (t.type == SqlTokenType.LINE_COMMENT) {
                return -1;
            }
            if (t.type == SqlTokenType.LPAREN) depth++;
            else if (t.type == SqlTokenType.RPAREN && depth > 0) depth--;

            boolean needSpaceBefore = i > 0 && !t.attachNoSpaceBefore && !tokens.get(i - 1).attachNoSpaceAfter;
            if (needSpaceBefore) {
                pos++;
            }
            if (depth == 0 && t.type == SqlTokenType.OPERATOR && ALIGNABLE_COMPARATORS.contains(t.text)) {
                return pos;
            }
            pos += t.text.length();
        }
        return -1;
    }

    private static String joinBodyTokens(List<RenderedToken> tokens) {
        if (tokens.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < tokens.size(); i++) {
            RenderedToken tok = tokens.get(i);
            if (i > 0) {
                RenderedToken prev = tokens.get(i - 1);
                if (!tok.attachNoSpaceBefore && !prev.attachNoSpaceAfter) {
                    sb.append(' ');
                }
            }
            sb.append(tok.text);
        }
        return sb.toString();
    }
}
