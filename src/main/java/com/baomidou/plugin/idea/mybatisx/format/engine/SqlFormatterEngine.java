package com.baomidou.plugin.idea.mybatisx.format.engine;

import com.baomidou.plugin.idea.mybatisx.format.config.CommaPosition;
import com.baomidou.plugin.idea.mybatisx.format.config.DynamicTagAlignment;
import com.baomidou.plugin.idea.mybatisx.format.config.DynamicTagBodyIndent;
import com.baomidou.plugin.idea.mybatisx.format.config.InsertWidthMode;
import com.baomidou.plugin.idea.mybatisx.format.config.KeywordAlignment;
import com.baomidou.plugin.idea.mybatisx.format.config.ParenCloseAlignment;
import com.baomidou.plugin.idea.mybatisx.format.config.ParenOpenAlignment;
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
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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

    private static final Set<String> SET_OP_CLAUSES = Set.of(
        "UNION", "UNION ALL", "UNION DISTINCT", "INTERSECT", "EXCEPT"
    );

    private static final Set<String> PAREN_SPLITTABLE_KEYWORDS = Set.of(
        "AND", "OR", "XOR", "UNION", "UNION ALL", "UNION DISTINCT",
        "INTERSECT", "EXCEPT", "ORDER BY", "PARTITION BY", "WHEN", "ELSE"
    );

    private static final Set<String> PAREN_CLAUSE_SPLIT_KEYWORDS = Set.of(
        "ORDER BY", "PARTITION BY", "WHEN", "ELSE", "ROWS BETWEEN", "RANGE BETWEEN", "GROUPS BETWEEN"
    );

    private static final Set<String> WINDOW_CLAUSE_SPLIT_KEYWORDS = Set.of(
        "ORDER BY", "PARTITION BY", "ROWS BETWEEN", "RANGE BETWEEN", "GROUPS BETWEEN"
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

    private static final Set<String> EXPRESSION_WRAP_OPERATORS = Set.of(
        "+", "-", "*", "/", "%", "||"
    );

    public enum FragmentClauseHint {
        NONE,
        WHERE,
        SET,
        INSERT,
        VALUES
    }

    public enum TagSemantic {
        WHERE,
        SET,
        TRIM_PAREN,
        CHOOSE,
        BRANCH,
        FOREACH,
        IF,
        CDATA
    }

    public record TagDescriptor(String tagName,
                                TagSemantic semantic,
                                String renderedText,
                                boolean hasOpenParenAttr,
                                boolean hasCloseParenAttr,
                                boolean dynamicTag) {
    }

    private enum ScopeKind {
        ROOT,
        SUBQUERY,
        PAREN_BLOCK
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
        DYNAMIC_TAG,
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
        final ScopeState scope;
        final int scopeId;
        int baseIndentLevel;
        int relativeIndentLevel;
        int foreachIndentLevel;
        final LineKind kind;
        final ClauseKind clause;
        final String leadingKeyword;
        final String leadingComma;
        final List<RenderedToken> bodyTokens = new ArrayList<>();
        int initialParenDepth;
        boolean attachToOpenParen;
        ScopeState closeScope;
        int tagIndentExtra;
        boolean forceBreakAfter;
        boolean blankLineBefore;
        String postCommentSuffix;
        CaseFrame caseBranchFrame;
        int caseThenTokenIdx = -1;
        boolean caseThenIsNestedCase;
        boolean caseBodyLine;
        boolean endedCase;

        LogicalLine(ScopeState scope, int baseIndentLevel, int relativeIndentLevel, LineKind kind,
                    ClauseKind clause, String leadingKeyword, String leadingComma) {
            this.scope = scope;
            this.scopeId = scope.id;
            this.baseIndentLevel = baseIndentLevel;
            this.relativeIndentLevel = relativeIndentLevel;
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

    private static final class ChooseSnapshot {
        final ClauseKind entryClause;
        final boolean selectExpandColumns;
        final boolean betweenPendingAnd;
        final boolean afterJoinOn;

        ChooseSnapshot(ClauseKind entryClause, boolean selectExpandColumns,
                       boolean betweenPendingAnd, boolean afterJoinOn) {
            this.entryClause = entryClause;
            this.selectExpandColumns = selectExpandColumns;
            this.betweenPendingAnd = betweenPendingAnd;
            this.afterJoinOn = afterJoinOn;
        }
    }

    private record TagIndentFrame(int tagExtra, DynamicTagBodyIndent bodyIndent, boolean withSqlTagAlign) {
    }

    private static final class CaseFrame {
        final int id;
        final int baseRelIndent;
        final int parenDepthAtEntry;
        boolean inThen;

        CaseFrame(int id, int baseRelIndent, int parenDepthAtEntry) {
            this.id = id;
            this.baseRelIndent = baseRelIndent;
            this.parenDepthAtEntry = parenDepthAtEntry;
        }
    }

    private static final class ScopeState {
        final int id;
        final ScopeKind kind;
        final ScopeState parentScope;
        int baseIndent;
        final int parenDepthAtEntry;
        LogicalLine openLine;
        int openParenTokenIdx;
        int openParenOrdinal;
        boolean eligibleForAttach;
        boolean firstSqlLineCreated;
        ClauseKind currentClause = ClauseKind.NONE;
        boolean selectExpandColumns;
        boolean betweenPendingAnd;
        int caseDepth;
        final Deque<CaseFrame> caseStack = new ArrayDeque<>();
        boolean afterJoinOn;
        boolean isFunctionCall;
        final Deque<Integer> foreachIndentStack = new ArrayDeque<>();
        final Deque<TagIndentFrame> tagIndentExtraStack = new ArrayDeque<>();
        final Deque<ChooseSnapshot> chooseStack = new ArrayDeque<>();
        int estimatedBaseVisualCol;
        int resolvedBaseVisualCol;
        int resolvedLeadingTabCount;

        ScopeState(int id, ScopeKind kind, ScopeState parentScope, int baseIndent, int parenDepthAtEntry,
                   LogicalLine openLine, int openParenTokenIdx, int openParenOrdinal, boolean eligibleForAttach) {
            this.id = id;
            this.kind = kind;
            this.parentScope = parentScope;
            this.baseIndent = baseIndent;
            this.parenDepthAtEntry = parenDepthAtEntry;
            this.openLine = openLine;
            this.openParenTokenIdx = openParenTokenIdx;
            this.openParenOrdinal = openParenOrdinal;
            this.eligibleForAttach = eligibleForAttach;
        }

        int currentForeachExtraIndent() {
            int sum = 0;
            for (int v : foreachIndentStack) {
                sum += v;
            }
            return sum;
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
        return formatWithDynamicPlaceholders(
            sql, config, dialect, initialIndentLevel, clauseHint, adaptiveInsertWidth, Collections.emptyMap()
        );
    }

    public FormatResult formatWithDynamicPlaceholders(String sql,
                                                      ResolvedFormatConfig config,
                                                      SqlDialect dialect,
                                                      int initialIndentLevel,
                                                      FragmentClauseHint clauseHint,
                                                      Integer adaptiveInsertWidth,
                                                      Map<String, TagDescriptor> tagDescriptors) {
        Map<String, TagDescriptor> effectiveTags = tagDescriptors == null ? Collections.emptyMap() : tagDescriptors;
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
            String formattedStmt = formatSingleStatement(
                slice.tokens, config, dialect, initialIndentLevel, clauseHint, adaptiveInsertWidth, effectiveTags
            );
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
                                         Integer adaptiveInsertWidth,
                                         Map<String, TagDescriptor> tagDescriptors) {
        List<ScopeState> allScopes = new ArrayList<>();
        int insertMaxLen = config.resolveEffectiveInsertWidth(adaptiveInsertWidth);
        int selectMaxLen = config.resolveEffectiveSelectWidth(adaptiveInsertWidth);
        List<LogicalLine> lines = buildLogicalLines(
            tokens, config, initialIndentLevel, clauseHint, insertMaxLen, selectMaxLen, allScopes, tagDescriptors
        );
        if (lines.isEmpty()) {
            return "";
        }
        estimateScopeBaseColumns(lines, allScopes, config);
        if (config.getCaseWhenWrap() == SelectColumnsMode.AUTO && config.getMaxLineLength() > 0) {
            lines = wrapCaseThenLines(lines, allScopes, config);
        }
        if (config.getMaxLineLength() > 0 || insertMaxLen > 0 || selectMaxLen > 0) {
            lines = wrapLongLines(lines, allScopes, config, insertMaxLen, selectMaxLen);
        }
        return renderLines(lines, allScopes, config);
    }

    private List<LogicalLine> buildLogicalLines(List<SqlToken> tokens,
                                                ResolvedFormatConfig config,
                                                int initialIndentLevel,
                                                FragmentClauseHint clauseHint,
                                                int insertMaxLen,
                                                int selectMaxLen,
                                                List<ScopeState> allScopes,
                                                Map<String, TagDescriptor> tagDescriptors) {
        List<LogicalLine> lines = new ArrayList<>();
        Deque<ScopeState> scopes = new ArrayDeque<>();
        int nextScopeId = 1;
        int nextCaseId = 1;
        int indentWidth = Math.max(1, config.indentDisplayWidth());
        ScopeState rootScope = new ScopeState(
            nextScopeId++, ScopeKind.ROOT, null, initialIndentLevel, 0, null, -1, -1, false
        );
        rootScope.estimatedBaseVisualCol = Math.max(0, initialIndentLevel) * indentWidth;
        allScopes.add(rootScope);
        ParenScanInfo parenScanInfo = analyzeParens(tokens, config);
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

        Deque<Integer> managedParenDepths = new ArrayDeque<>();
        int parenDepth = 0;
        LogicalLine currentLine = new LogicalLine(
            rootScope, rootScope.baseIndent, 0, LineKind.NORMAL, rootScope.currentClause, null, null
        );
        lines.add(currentLine);

        for (int i = 0; i < tokens.size(); i++) {
            SqlToken tok = tokens.get(i);
            SqlToken prev = i > 0 ? tokens.get(i - 1) : null;
            SqlToken next = i + 1 < tokens.size() ? tokens.get(i + 1) : null;
            boolean prevIsTagBoundary = isTagBoundaryToken(prev);
            boolean nextIsTagBoundary = isTagBoundaryToken(next);
            SqlToken prevSql = prevNonTagToken(tokens, i);
            ScopeState scope = scopes.peek();
            String upper = tok.upperText();

            // 1. Dynamic MyBatis open/close tags & block markers
            if (tok.getType() == SqlTokenType.MYBATIS_TAG_OPEN) {
                TagDescriptor desc = tagDescriptors.get(tok.getText());
                TagSemantic semantic = desc != null ? desc.semantic() : TagSemantic.IF;
                String tagLower = desc != null && desc.tagName() != null ? desc.tagName().toLowerCase(Locale.ROOT) : "";
                boolean isContainerTag = semantic == TagSemantic.WHERE
                    || semantic == TagSemantic.SET
                    || semantic == TagSemantic.CHOOSE
                    || "trim".equals(tagLower);
                DynamicTagBodyIndent bodyIndent = isContainerTag
                    ? config.getContainerTagBodyIndent()
                    : config.getBranchTagBodyIndent();
                boolean withSqlAlign = config.getDynamicTagAlignment() == DynamicTagAlignment.WITH_SQL;
                int tagDepth = scope.tagIndentExtraStack.isEmpty()
                    ? 0
                    : scope.tagIndentExtraStack.peek().tagExtra()
                        + (scope.tagIndentExtraStack.peek().bodyIndent() == DynamicTagBodyIndent.INDENT ? 1 : 0);
                int tagExtra = tagDepth;
                int pushForeachIndent = 0;
                if (semantic == TagSemantic.FOREACH) {
                    boolean isInConditionContext = scope.currentClause != ClauseKind.INSERT
                        && scope.currentClause != ClauseKind.VALUES
                        && !isImmediateParenBlockEntry(scope, lines, currentLine);
                    boolean prevEndedWithIn = lineEndsWithInKeyword(currentLine);
                    boolean prevWasLogical = currentLine.kind == LineKind.LEADING_LOGICAL;
                    if (isInConditionContext && (prevEndedWithIn || (desc != null && desc.hasOpenParenAttr()))) {
                        if (prevWasLogical || currentLine.relativeIndentLevel > 0) {
                            tagExtra = Math.max(tagDepth, 1);
                            if (bodyIndent == DynamicTagBodyIndent.INDENT) {
                                pushForeachIndent = withSqlAlign ? tagExtra : 1;
                            }
                        } else if (prevEndedWithIn) {
                            if (bodyIndent == DynamicTagBodyIndent.INDENT) {
                                pushForeachIndent = withSqlAlign ? Math.max(1, tagExtra) : 1;
                            }
                        } else if (tagExtra > 0 && withSqlAlign && bodyIndent == DynamicTagBodyIndent.INDENT) {
                            pushForeachIndent = tagExtra;
                        }
                    }
                }
                scope.tagIndentExtraStack.push(new TagIndentFrame(tagExtra, bodyIndent, withSqlAlign));
                scope.firstSqlLineCreated = true;
                LogicalLine tagLine = new LogicalLine(
                    scope, scope.baseIndent, 0, LineKind.DYNAMIC_TAG, scope.currentClause, null, null
                );
                tagLine.tagIndentExtra = tagExtra;
                String renderedTag = desc != null ? desc.renderedText() : tok.getText();
                tagLine.bodyTokens.add(new RenderedToken(SqlTokenType.MYBATIS_TAG_OPEN, renderedTag, false, false));
                currentLine = currentLine.isEmpty() ? replaceEmptyLine(lines, tagLine) : appendLine(lines, tagLine);

                // Update scope state according to tag semantics
                switch (semantic) {
                    case WHERE -> {
                        scope.currentClause = ClauseKind.WHERE;
                        scope.afterJoinOn = false;
                        scope.betweenPendingAnd = false;
                        scope.foreachIndentStack.push(0);
                    }
                    case SET -> {
                        scope.currentClause = ClauseKind.SET;
                        scope.afterJoinOn = false;
                        scope.betweenPendingAnd = false;
                        scope.foreachIndentStack.push(0);
                    }
                    case CHOOSE -> {
                        scope.chooseStack.push(new ChooseSnapshot(
                            scope.currentClause, scope.selectExpandColumns, scope.betweenPendingAnd, scope.afterJoinOn
                        ));
                        scope.foreachIndentStack.push(0);
                    }
                    case BRANCH -> {
                        if (!scope.chooseStack.isEmpty()) {
                            ChooseSnapshot snap = scope.chooseStack.peek();
                            scope.currentClause = snap.entryClause;
                            scope.selectExpandColumns = snap.selectExpandColumns;
                            scope.betweenPendingAnd = snap.betweenPendingAnd;
                            scope.afterJoinOn = snap.afterJoinOn;
                        }
                        scope.foreachIndentStack.push(0);
                    }
                    case FOREACH -> scope.foreachIndentStack.push(pushForeachIndent);
                    default -> scope.foreachIndentStack.push(0);
                }

                if (next != null) {
                    currentLine = newContinuationLine(scope);
                    lines.add(currentLine);
                }
                continue;
            }

            if (tok.getType() == SqlTokenType.MYBATIS_TAG_CLOSE) {
                TagDescriptor desc = tagDescriptors.get(tok.getText());
                TagSemantic semantic = desc != null ? desc.semantic() : TagSemantic.IF;
                int closeTagExtra = scope.tagIndentExtraStack.isEmpty() ? 0 : scope.tagIndentExtraStack.pop().tagExtra();
                if (!scope.foreachIndentStack.isEmpty()) {
                    scope.foreachIndentStack.pop();
                }
                if (semantic == TagSemantic.CHOOSE && !scope.chooseStack.isEmpty()) {
                    ChooseSnapshot snap = scope.chooseStack.pop();
                    if (snap.entryClause != ClauseKind.NONE) {
                        scope.currentClause = snap.entryClause;
                    }
                }
                scope.firstSqlLineCreated = true;
                LogicalLine tagLine = new LogicalLine(
                    scope, scope.baseIndent, 0, LineKind.DYNAMIC_TAG, scope.currentClause, null, null
                );
                tagLine.tagIndentExtra = closeTagExtra;
                String renderedTag = desc != null ? desc.renderedText() : tok.getText();
                tagLine.bodyTokens.add(new RenderedToken(SqlTokenType.MYBATIS_TAG_CLOSE, renderedTag, false, false));
                currentLine = currentLine.isEmpty() ? replaceEmptyLine(lines, tagLine) : appendLine(lines, tagLine);
                if (next != null) {
                    currentLine = newContinuationLine(scope);
                    lines.add(currentLine);
                }
                continue;
            }

            if (tok.getType() == SqlTokenType.MYBATIS_BLOCK_TAG) {
                TagDescriptor desc = tagDescriptors.get(tok.getText());
                boolean isDynTag = desc != null && desc.dynamicTag();
                LineKind blkKind = isDynTag ? LineKind.DYNAMIC_TAG : LineKind.BLOCK_MARKER;
                scope.firstSqlLineCreated = true;
                LogicalLine blkLine = new LogicalLine(scope, scope.baseIndent, 0, blkKind, scope.currentClause, null, null);
                blkLine.tagIndentExtra = isDynTag && !scope.tagIndentExtraStack.isEmpty()
                    ? scope.tagIndentExtraStack.peek().tagExtra()
                        + (scope.tagIndentExtraStack.peek().bodyIndent() == DynamicTagBodyIndent.INDENT ? 1 : 0)
                    : 0;
                currentLine = currentLine.isEmpty() ? replaceEmptyLine(lines, blkLine) : appendLine(lines, blkLine);
                currentLine.bodyTokens.add(new RenderedToken(tok.getType(), tok.getText(), false, false));
                if (next != null) {
                    currentLine = newContinuationLine(scope);
                    lines.add(currentLine);
                }
                continue;
            }

            // 2. Comments
            if (tok.getType() == SqlTokenType.LINE_COMMENT) {
                if (currentLine.isEmpty()) {
                    scope.firstSqlLineCreated = true;
                }
                currentLine.bodyTokens.add(new RenderedToken(SqlTokenType.LINE_COMMENT, tok.getText(), false, false));
                currentLine.forceBreakAfter = true;
                if (next != null) {
                    currentLine = newContinuationLine(scope);
                    lines.add(currentLine);
                }
                continue;
            }

            if (tok.getType() == SqlTokenType.BLOCK_COMMENT) {
                markFirstSqlLineIfEmpty(scope, currentLine);
                currentLine.bodyTokens.add(new RenderedToken(SqlTokenType.BLOCK_COMMENT, tok.getText(), false, false));
                continue;
            }

            // 3. Parentheses, Subquery & Multiline ParenBlock scopes
            if (tok.isBlankLineBefore() && currentLine.isEmpty() && lines.size() > 1) {
                currentLine.blankLineBefore = true;
            }
            if (tok.getType() == SqlTokenType.LPAREN) {
                boolean isSubquery = config.isSubqueryNewline() && isSubqueryStart(tokens, i);
                boolean isParenBlock = !isSubquery
                    && shouldOpenParenBlock(tokens, i, currentLine, scope, parenDepth, config, insertMaxLen, parenScanInfo);
                boolean isInsertClauseTopParen = (scope.currentClause == ClauseKind.INSERT || scope.currentClause == ClauseKind.VALUES)
                    && scope.kind != ScopeKind.PAREN_BLOCK
                    && parenDepth == scope.parenDepthAtEntry;
                boolean isFnCallScope = isParenBlock
                    && !isInsertClauseTopParen
                    && isFunctionCallParen(tokens, i, scope, parenDepth);
                boolean openNewScope = isSubquery || isParenBlock;
                boolean attachLeft = shouldAttachLparen(prev, tokens, i, scope);
                markFirstSqlLineIfEmpty(scope, currentLine);
                int openTokenIdx = currentLine.bodyTokens.size();
                int openOrdinal = countLparens(currentLine.bodyTokens);
                currentLine.bodyTokens.add(new RenderedToken(SqlTokenType.LPAREN, "(", attachLeft, !openNewScope));
                parenDepth++;
                if (openNewScope) {
                    managedParenDepths.push(parenDepth);
                    boolean eligibleForAttach = config.getParenOpenAlignment() == ParenOpenAlignment.AFTER_OPENING
                        && !hasCommentImmediatelyAfterParen(tokens, i);
                    ScopeKind childKind = isSubquery ? ScopeKind.SUBQUERY : ScopeKind.PAREN_BLOCK;
                    ScopeState childScope = new ScopeState(
                        nextScopeId++,
                        childKind,
                        scope,
                        scope.baseIndent + 1,
                        parenDepth,
                        currentLine,
                        openTokenIdx,
                        openOrdinal,
                        eligibleForAttach
                    );
                    int lineStartEst = estimateLineStartCol(currentLine, scope, indentWidth);
                    int parenOffsetInBody = findTokenCharOffsetInBody(
                        currentLine.bodyTokens, joinBodyTokens(currentLine.bodyTokens), openTokenIdx
                    );
                    int openColEst = lineStartEst + Math.max(0, parenOffsetInBody);
                    childScope.estimatedBaseVisualCol = computeChildBaseVisualCol(
                        config.getParenOpenAlignment(), lineStartEst, openColEst, indentWidth
                    );
                    if (childKind == ScopeKind.PAREN_BLOCK) {
                        childScope.currentClause = scope.currentClause;
                        childScope.betweenPendingAnd = scope.betweenPendingAnd;
                        childScope.afterJoinOn = scope.afterJoinOn;
                        childScope.isFunctionCall = isFnCallScope;
                    }
                    allScopes.add(childScope);
                    scopes.push(childScope);
                    currentLine = new LogicalLine(
                        childScope,
                        childScope.baseIndent,
                        0,
                        LineKind.NORMAL,
                        childKind == ScopeKind.SUBQUERY ? ClauseKind.NONE : childScope.currentClause,
                        null,
                        null
                    );
                    lines.add(currentLine);
                }
                continue;
            }

            if (tok.getType() == SqlTokenType.RPAREN) {
                boolean closingManagedScope = !managedParenDepths.isEmpty() && managedParenDepths.peek() == parenDepth;
                if (parenDepth > 0) {
                    parenDepth--;
                }
                if (closingManagedScope) {
                    managedParenDepths.pop();
                    ScopeState closedScope = scopes.peek();
                    if (scopes.size() > 1) {
                        scopes.pop();
                    }
                    ScopeState parentScope = scopes.peek();
                    LogicalLine closeLine = new LogicalLine(
                        parentScope, parentScope.baseIndent, 0, LineKind.CONTINUATION, parentScope.currentClause, null, null
                    );
                    closeLine.closeScope = closedScope;
                    currentLine = currentLine.isEmpty() ? replaceEmptyLine(lines, closeLine) : appendLine(lines, closeLine);
                    currentLine.bodyTokens.add(new RenderedToken(SqlTokenType.RPAREN, ")", false, false));
                } else {
                    currentLine.bodyTokens.add(new RenderedToken(SqlTokenType.RPAREN, ")", true, false));
                }
                continue;
            }

            // 4. Keyword handling at scope's base paren depth
            boolean atScopeTopLevel = (parenDepth == scope.parenDepthAtEntry);

            if (tok.getType() == SqlTokenType.KEYWORD) {
                String casedKw = config.getKeywordCase().apply(tok.getText());

                // CASE ... END depth tracking & structured formatting
                boolean structuredCase = config.getCaseWhenWrap() != SelectColumnsMode.NEVER;
                if ("CASE".equals(upper)) {
                    if (structuredCase) {
                        CaseFrame parentCase = scope.caseStack.peek();
                        boolean insideThen = parentCase != null
                            && parentCase.inThen
                            && parenDepth == parentCase.parenDepthAtEntry
                            && prevSql != null
                            && prevSql.getType() == SqlTokenType.KEYWORD
                            && "THEN".equals(prevSql.upperText());
                        int caseBaseRel;
                        if (insideThen) {
                            currentLine.caseThenIsNestedCase = true;
                            caseBaseRel = parentCase.baseRelIndent + 2;
                            LogicalLine caseLine = new LogicalLine(
                                scope, scope.baseIndent, caseBaseRel, LineKind.CONTINUATION, scope.currentClause, null, null
                            );
                            caseLine.caseBodyLine = true;
                            currentLine = currentLine.isEmpty() ? replaceEmptyLine(lines, caseLine) : appendLine(lines, caseLine);
                        } else if (currentLine.isEmpty()) {
                            caseBaseRel = currentLine.relativeIndentLevel;
                            currentLine.caseBodyLine = true;
                        } else if (scope.kind != ScopeKind.PAREN_BLOCK && currentLine.relativeIndentLevel == 0) {
                            caseBaseRel = 1;
                        } else {
                            caseBaseRel = currentLine.relativeIndentLevel;
                        }
                        scope.caseStack.push(new CaseFrame(nextCaseId++, caseBaseRel, parenDepth));
                        scope.caseDepth++;
                        markFirstSqlLineIfEmpty(scope, currentLine);
                        currentLine.bodyTokens.add(new RenderedToken(SqlTokenType.KEYWORD, casedKw, false, false));
                        continue;
                    }
                    scope.caseDepth++;
                    markFirstSqlLineIfEmpty(scope, currentLine);
                    currentLine.bodyTokens.add(new RenderedToken(SqlTokenType.KEYWORD, casedKw, false, false));
                    continue;
                }
                if (structuredCase && !scope.caseStack.isEmpty() && parenDepth == scope.caseStack.peek().parenDepthAtEntry) {
                    CaseFrame frame = scope.caseStack.peek();
                    if ("WHEN".equals(upper)) {
                        frame.inThen = false;
                        LogicalLine whenLine = new LogicalLine(
                            scope, scope.baseIndent, frame.baseRelIndent + 1, LineKind.CONTINUATION, scope.currentClause, null, null
                        );
                        whenLine.caseBranchFrame = frame;
                        whenLine.caseBodyLine = true;
                        whenLine.bodyTokens.add(new RenderedToken(SqlTokenType.KEYWORD, casedKw, false, false));
                        currentLine = currentLine.isEmpty() ? replaceEmptyLine(lines, whenLine) : appendLine(lines, whenLine);
                        markFirstSqlLine(scope, currentLine);
                        continue;
                    }
                    if ("THEN".equals(upper)) {
                        frame.inThen = true;
                        SqlToken nextSql = nextNonTriviaToken(tokens, i);
                        boolean nextIsCase = nextSql != null && nextSql.getType() == SqlTokenType.KEYWORD && "CASE".equals(nextSql.upperText());
                        if (nextIsCase) {
                            currentLine.caseThenIsNestedCase = true;
                            currentLine.bodyTokens.add(new RenderedToken(SqlTokenType.KEYWORD, casedKw, false, false));
                        } else if (config.getCaseWhenWrap() == SelectColumnsMode.ALWAYS) {
                            LogicalLine thenLine = new LogicalLine(
                                scope, scope.baseIndent, frame.baseRelIndent + 2, LineKind.CONTINUATION, scope.currentClause, null, null
                            );
                            thenLine.caseBodyLine = true;
                            thenLine.bodyTokens.add(new RenderedToken(SqlTokenType.KEYWORD, casedKw, false, false));
                            currentLine = currentLine.isEmpty() ? replaceEmptyLine(lines, thenLine) : appendLine(lines, thenLine);
                        } else {
                            if (currentLine.caseBranchFrame == frame && !currentLine.caseThenIsNestedCase) {
                                currentLine.caseThenTokenIdx = currentLine.bodyTokens.size();
                            }
                            currentLine.bodyTokens.add(new RenderedToken(SqlTokenType.KEYWORD, casedKw, false, false));
                        }
                        continue;
                    }
                    if ("ELSE".equals(upper)) {
                        frame.inThen = false;
                        LogicalLine elseLine = new LogicalLine(
                            scope, scope.baseIndent, frame.baseRelIndent + 1, LineKind.CONTINUATION, scope.currentClause, null, null
                        );
                        elseLine.caseBodyLine = true;
                        elseLine.bodyTokens.add(new RenderedToken(SqlTokenType.KEYWORD, casedKw, false, false));
                        currentLine = currentLine.isEmpty() ? replaceEmptyLine(lines, elseLine) : appendLine(lines, elseLine);
                        markFirstSqlLine(scope, currentLine);
                        continue;
                    }
                }
                if ("END".equals(upper)) {
                    if (structuredCase && !scope.caseStack.isEmpty() && parenDepth == scope.caseStack.peek().parenDepthAtEntry) {
                        CaseFrame frame = scope.caseStack.pop();
                        if (scope.caseDepth > 0) {
                            scope.caseDepth--;
                        }
                        LogicalLine endLine = new LogicalLine(
                            scope, scope.baseIndent, frame.baseRelIndent, LineKind.CONTINUATION, scope.currentClause, null, null
                        );
                        boolean stillInsideCase = !scope.caseStack.isEmpty();
                        endLine.caseBodyLine = stillInsideCase;
                        endLine.endedCase = !stillInsideCase;
                        endLine.bodyTokens.add(new RenderedToken(SqlTokenType.KEYWORD, casedKw, false, false));
                        currentLine = currentLine.isEmpty() ? replaceEmptyLine(lines, endLine) : appendLine(lines, endLine);
                        markFirstSqlLine(scope, currentLine);
                        continue;
                    }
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

                // Set operations (UNION / INTERSECT / EXCEPT) directly inside a parenthesized block
                if (atScopeTopLevel && scope.kind == ScopeKind.PAREN_BLOCK && scope.caseDepth == 0
                    && SET_OP_CLAUSES.contains(upper)) {
                    LogicalLine setOpLine = new LogicalLine(
                        scope, scope.baseIndent, 0, LineKind.CONTINUATION, scope.currentClause, null, null
                    );
                    setOpLine.bodyTokens.add(new RenderedToken(SqlTokenType.KEYWORD, casedKw, false, false));
                    currentLine = currentLine.isEmpty() ? replaceEmptyLine(lines, setOpLine) : appendLine(lines, setOpLine);
                    markFirstSqlLine(scope, currentLine);
                    if (next != null && next.getType() != SqlTokenType.LINE_COMMENT && !nextIsTagBoundary) {
                        currentLine = newContinuationLine(scope);
                        lines.add(currentLine);
                    }
                    continue;
                }

                // Major clauses (SELECT, FROM, WHERE, GROUP BY, ORDER BY, SET, VALUES, UNION, ...)
                if (atScopeTopLevel && scope.kind != ScopeKind.PAREN_BLOCK && scope.caseDepth == 0
                    && MAJOR_CLAUSES.contains(upper)
                    && !("VALUES".equals(upper) && isValuesFunctionCall(tokens, i, scope))) {
                    ClauseKind newClause = classifyClause(upper);
                    scope.currentClause = newClause;
                    scope.afterJoinOn = false;
                    scope.betweenPendingAnd = false;

                    if (newClause == ClauseKind.SELECT) {
                        scope.selectExpandColumns = shouldExpandSelectColumns(tokens, i, parenDepth, config, selectMaxLen);
                    }

                    boolean breakMajor = config.isMajorClauses() && !currentLine.isEmpty();
                    if (breakMajor || currentLine.isEmpty()) {
                        LogicalLine clauseLine = new LogicalLine(
                            scope, scope.baseIndent, 0, LineKind.NORMAL, newClause, casedKw, null
                        );
                        clauseLine.blankLineBefore = tok.isBlankLineBefore() && !lines.isEmpty();
                        if (currentLine.isEmpty()) {
                            clauseLine.blankLineBefore |= currentLine.blankLineBefore;
                            currentLine = replaceEmptyLine(lines, clauseLine);
                        } else {
                            currentLine = clauseLine;
                            lines.add(currentLine);
                        }
                        markFirstSqlLine(scope, currentLine);
                    } else {
                        currentLine.bodyTokens.add(new RenderedToken(SqlTokenType.KEYWORD, casedKw, false, false));
                    }
                    if (newClause == ClauseKind.VALUES
                        && config.getInsertColumns() != SelectColumnsMode.NEVER
                        && hasMultipleValuesTuples(tokens, i, parenDepth)) {
                        currentLine = newContinuationLine(scope);
                        lines.add(currentLine);
                    }
                    continue;
                }

                // JOIN clauses
                if (atScopeTopLevel && scope.kind != ScopeKind.PAREN_BLOCK && scope.caseDepth == 0 && JOIN_CLAUSES.contains(upper)) {
                    scope.currentClause = ClauseKind.JOIN;
                    scope.afterJoinOn = false;
                    scope.betweenPendingAnd = false;
                    if (config.isJoinBreak() && !currentLine.isEmpty()) {
                        currentLine = new LogicalLine(
                            scope, scope.baseIndent, 0, LineKind.NORMAL, ClauseKind.JOIN, casedKw, null
                        );
                        currentLine.blankLineBefore = tok.isBlankLineBefore() && !lines.isEmpty();
                        lines.add(currentLine);
                        markFirstSqlLine(scope, currentLine);
                    } else if (currentLine.isEmpty()) {
                        LogicalLine joinLine = new LogicalLine(
                            scope, scope.baseIndent, 0, LineKind.NORMAL, ClauseKind.JOIN, casedKw, null
                        );
                        joinLine.blankLineBefore = currentLine.blankLineBefore || (tok.isBlankLineBefore() && lines.size() > 1);
                        currentLine = replaceEmptyLine(lines, joinLine);
                        markFirstSqlLine(scope, currentLine);
                    } else {
                        currentLine.bodyTokens.add(new RenderedToken(SqlTokenType.KEYWORD, casedKw, false, false));
                    }
                    continue;
                }

                // ON after JOIN
                if (atScopeTopLevel && scope.kind != ScopeKind.PAREN_BLOCK && scope.caseDepth == 0
                    && "ON".equals(upper) && scope.currentClause == ClauseKind.JOIN) {
                    scope.currentClause = ClauseKind.ON;
                    scope.afterJoinOn = true;
                    if (config.isJoinOnNewLine() && !currentLine.isEmpty()) {
                        currentLine = new LogicalLine(
                            scope, scope.baseIndent, 0, LineKind.NORMAL, ClauseKind.ON, casedKw, null
                        );
                        lines.add(currentLine);
                        markFirstSqlLine(scope, currentLine);
                    } else {
                        currentLine.bodyTokens.add(new RenderedToken(SqlTokenType.KEYWORD, casedKw, false, false));
                    }
                    continue;
                }

                // Logical operators (AND / OR)
                if (atScopeTopLevel && scope.caseDepth == 0 && ("AND".equals(upper) || "OR".equals(upper))) {
                    if (prevSql == null && currentLine.isEmpty() && scope.currentClause == ClauseKind.NONE) {
                        // Leading AND/OR inside a standalone fragment stays flush at fragment base indent,
                        // and activates WHERE mode for any subsequent AND/OR in the same fragment.
                        scope.currentClause = ClauseKind.WHERE;
                        markFirstSqlLineIfEmpty(scope, currentLine);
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
                            int foreachExtra = scope.kind == ScopeKind.PAREN_BLOCK ? 0 : scope.currentForeachExtraIndent();
                            int relIndent = resolveTagAwareRelIndent(scope, 1, foreachExtra);
                            LogicalLine logicalLine = new LogicalLine(
                                scope, scope.baseIndent, relIndent, LineKind.LEADING_LOGICAL, scope.currentClause, casedKw, null
                            );
                            logicalLine.foreachIndentLevel = foreachExtra;
                            logicalLine.blankLineBefore = tok.isBlankLineBefore() && !lines.isEmpty();
                            if (currentLine.isEmpty()) {
                                logicalLine.blankLineBefore |= currentLine.blankLineBefore;
                                currentLine = replaceEmptyLine(lines, logicalLine);
                            } else {
                                currentLine = appendLine(lines, logicalLine);
                            }
                            markFirstSqlLine(scope, currentLine);
                        } else {
                            markFirstSqlLineIfEmpty(scope, currentLine);
                            currentLine.bodyTokens.add(new RenderedToken(SqlTokenType.KEYWORD, casedKw, false, false));
                            if (next != null
                                && next.getType() != SqlTokenType.LINE_COMMENT
                                && !nextIsTagBoundary
                                && !(prevIsTagBoundary && currentLine.bodyTokens.size() == 1)) {
                                currentLine = newContinuationLine(scope);
                                lines.add(currentLine);
                            }
                        }
                        continue;
                    }
                }

                markFirstSqlLineIfEmpty(scope, currentLine);
                currentLine.bodyTokens.add(new RenderedToken(SqlTokenType.KEYWORD, casedKw, false, false));
                continue;
            }

            // 5. Commas
            if (tok.getType() == SqlTokenType.COMMA) {
                boolean multilineValuesTupleComma = scope.currentClause == ClauseKind.VALUES
                    && scope.kind != ScopeKind.PAREN_BLOCK
                    && config.getInsertColumns() != SelectColumnsMode.NEVER
                    && atScopeTopLevel
                    && scope.caseDepth == 0
                    && !nextIsTagBoundary
                    && (currentLine.closeScope != null || (next != null && next.getType() == SqlTokenType.LPAREN));
                boolean structuredCaseBoundaryComma = config.getCaseWhenWrap() != SelectColumnsMode.NEVER
                    && atScopeTopLevel
                    && scope.caseDepth == 0
                    && next != null
                    && !nextIsTagBoundary
                    && allowsStructuredCaseCommaBreak(scope, config)
                    && (currentLine.endedCase || isNextSqlTokenCase(tokens, i));
                boolean shouldBreakComma = multilineValuesTupleComma
                    || structuredCaseBoundaryComma
                    || shouldBreakOnComma(scope, atScopeTopLevel, next, config);
                if (!shouldBreakComma) {
                    markFirstSqlLineIfEmpty(scope, currentLine);
                    currentLine.bodyTokens.add(new RenderedToken(SqlTokenType.COMMA, ",", !currentLine.isEmpty(), false));
                    continue;
                }
                if (config.getCommaPosition() == CommaPosition.AFTER) {
                    markFirstSqlLineIfEmpty(scope, currentLine);
                    boolean leadingCommaAfterTag = currentLine.isEmpty() && prevIsTagBoundary;
                    currentLine.bodyTokens.add(new RenderedToken(SqlTokenType.COMMA, ",", !leadingCommaAfterTag, false));
                    if (next != null && next.getType() != SqlTokenType.LINE_COMMENT && !nextIsTagBoundary && !leadingCommaAfterTag) {
                        currentLine = newContinuationLine(scope);
                        lines.add(currentLine);
                    }
                } else {
                    if (next != null && !nextIsTagBoundary) {
                        int foreachExtra = scope.kind == ScopeKind.PAREN_BLOCK ? 0 : scope.currentForeachExtraIndent();
                        int relIndent = resolveTagAwareRelIndent(scope, 1, foreachExtra);
                        LogicalLine commaLine = new LogicalLine(
                            scope, scope.baseIndent, relIndent, LineKind.LEADING_COMMA, scope.currentClause, null, ","
                        );
                        commaLine.foreachIndentLevel = foreachExtra;
                        currentLine = currentLine.isEmpty() ? replaceEmptyLine(lines, commaLine) : appendLine(lines, commaLine);
                        markFirstSqlLine(scope, currentLine);
                    } else {
                        markFirstSqlLineIfEmpty(scope, currentLine);
                        currentLine.bodyTokens.add(new RenderedToken(SqlTokenType.COMMA, ",", !currentLine.isEmpty(), false));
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
                markFirstSqlLineIfEmpty(scope, currentLine);
                String opText = tok.getText();
                if (NO_SPACE_AROUND_OPERATORS.contains(opText)) {
                    currentLine.bodyTokens.add(new RenderedToken(SqlTokenType.OPERATOR, opText, true, true));
                } else if (("+" .equals(opText) || "-".equals(opText)) && isUnaryOperator(prevSql)) {
                    currentLine.bodyTokens.add(new RenderedToken(SqlTokenType.OPERATOR, opText, false, true));
                } else {
                    currentLine.bodyTokens.add(new RenderedToken(SqlTokenType.OPERATOR, opText, false, false));
                }
                continue;
            }

            // 8. Functions, DataTypes, Identifiers, Literals, Placeholders
            markFirstSqlLineIfEmpty(scope, currentLine);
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

    private static void markFirstSqlLineIfEmpty(ScopeState scope, LogicalLine line) {
        if (!scope.firstSqlLineCreated && line.isEmpty() && line.kind != LineKind.DYNAMIC_TAG && line.kind != LineKind.BLOCK_MARKER) {
            markFirstSqlLine(scope, line);
        }
    }

    private static void markFirstSqlLine(ScopeState scope, LogicalLine line) {
        if (!scope.firstSqlLineCreated) {
            scope.firstSqlLineCreated = true;
            if (scope.eligibleForAttach && line.kind != LineKind.DYNAMIC_TAG && line.kind != LineKind.BLOCK_MARKER) {
                line.attachToOpenParen = true;
            }
        }
    }

    private static int resolveTagAwareRelIndent(ScopeState scope, int baseClauseRel, int foreachExtra) {
        if (scope.kind == ScopeKind.PAREN_BLOCK) {
            return 0;
        }
        if (!scope.tagIndentExtraStack.isEmpty() && scope.tagIndentExtraStack.peek().withSqlTagAlign()) {
            TagIndentFrame top = scope.tagIndentExtraStack.peek();
            int tagTarget = top.tagExtra() + (top.bodyIndent() == DynamicTagBodyIndent.INDENT ? 1 : 0);
            if (top.bodyIndent() == DynamicTagBodyIndent.ALIGN) {
                return Math.max(tagTarget, foreachExtra);
            }
            return Math.max(baseClauseRel + foreachExtra, tagTarget);
        }
        return baseClauseRel + foreachExtra;
    }

    private static LogicalLine newContinuationLine(ScopeState scope) {
        int foreachExtra = scope.kind == ScopeKind.PAREN_BLOCK ? 0 : scope.currentForeachExtraIndent();
        int rel = resolveTagAwareRelIndent(scope, scope.currentClause != ClauseKind.NONE ? 1 : 0, foreachExtra);
        LogicalLine line = new LogicalLine(scope, scope.baseIndent, rel, LineKind.CONTINUATION, scope.currentClause, null, null);
        line.foreachIndentLevel = foreachExtra;
        return line;
    }

    private static boolean isTagBoundaryToken(SqlToken tok) {
        if (tok == null) {
            return false;
        }
        SqlTokenType t = tok.getType();
        return t == SqlTokenType.MYBATIS_TAG_OPEN || t == SqlTokenType.MYBATIS_TAG_CLOSE || t == SqlTokenType.MYBATIS_BLOCK_TAG;
    }

    private static SqlToken prevNonTagToken(List<SqlToken> tokens, int idx) {
        for (int j = idx - 1; j >= 0; j--) {
            SqlToken t = tokens.get(j);
            if (!isTagBoundaryToken(t) && t.getType() != SqlTokenType.LINE_COMMENT && t.getType() != SqlTokenType.BLOCK_COMMENT) {
                return t;
            }
        }
        return null;
    }

    private static boolean isImmediateParenBlockEntry(ScopeState scope, List<LogicalLine> lines, LogicalLine currentLine) {
        if (scope.kind != ScopeKind.PAREN_BLOCK) {
            return false;
        }
        return currentLine.isEmpty() && !scope.firstSqlLineCreated;
    }

    private static boolean lineEndsWithInKeyword(LogicalLine line) {
        if (line == null || line.bodyTokens.isEmpty()) {
            return false;
        }
        for (int i = line.bodyTokens.size() - 1; i >= 0; i--) {
            RenderedToken t = line.bodyTokens.get(i);
            if (t.type == SqlTokenType.LINE_COMMENT || t.type == SqlTokenType.BLOCK_COMMENT) {
                continue;
            }
            if (t.type == SqlTokenType.KEYWORD) {
                String up = t.text.toUpperCase(Locale.ROOT);
                return "IN".equals(up) || "NOT IN".equals(up);
            }
            return false;
        }
        return false;
    }

    private static int countLparens(List<RenderedToken> tokens) {
        int count = 0;
        for (RenderedToken t : tokens) {
            if (t.type == SqlTokenType.LPAREN) {
                count++;
            }
        }
        return count;
    }

    private static boolean hasCommentImmediatelyAfterParen(List<SqlToken> tokens, int lparenIndex) {
        if (lparenIndex + 1 >= tokens.size()) {
            return false;
        }
        SqlTokenType nextType = tokens.get(lparenIndex + 1).getType();
        return nextType == SqlTokenType.LINE_COMMENT || nextType == SqlTokenType.BLOCK_COMMENT;
    }

    private static final class ParenScanInfo {
        final int[] matchRparen;
        final boolean[] hasTagOrLineComment;
        final boolean[] hasSubquery;
        final boolean[] hasCase;
        final boolean[] hasSplittableAtDepth1;
        final boolean[] hasBinaryOpFallbackAtDepth1;
        final int[] normalizedSpanLen;

        ParenScanInfo(int size) {
            this.matchRparen = new int[size];
            java.util.Arrays.fill(this.matchRparen, -1);
            this.hasTagOrLineComment = new boolean[size];
            this.hasSubquery = new boolean[size];
            this.hasCase = new boolean[size];
            this.hasSplittableAtDepth1 = new boolean[size];
            this.hasBinaryOpFallbackAtDepth1 = new boolean[size];
            this.normalizedSpanLen = new int[size];
        }
    }

    private static final class ParenScanFrame {
        final int lparenIdx;
        boolean hasTagOrLineComment;
        boolean hasSubquery;
        boolean hasCase;
        boolean hasSplittable;
        boolean hasBinaryOpFallback;
        boolean pendingBetween;
        int spanLen;
        SqlToken prevTok;
        SqlToken prevNonTagTok;
        boolean prevAttachAfter;

        ParenScanFrame(int lparenIdx, SqlToken lparenTok) {
            this.lparenIdx = lparenIdx;
            this.spanLen = 1;
            this.prevTok = lparenTok;
            this.prevAttachAfter = true;
        }
    }

    private static ParenScanInfo analyzeParens(List<SqlToken> tokens, ResolvedFormatConfig config) {
        ParenScanInfo info = new ParenScanInfo(tokens.size());
        Deque<ParenScanFrame> stack = new ArrayDeque<>();
        for (int i = 0; i < tokens.size(); i++) {
            SqlToken t = tokens.get(i);
            SqlTokenType type = t.getType();
            if (type == SqlTokenType.LPAREN) {
                if (!stack.isEmpty()) {
                    ParenScanFrame parent = stack.peek();
                    boolean attachBefore = shouldAttachLparen(parent.prevTok, tokens, i, null);
                    if (!attachBefore && !parent.prevAttachAfter) {
                        parent.spanLen++;
                    }
                    if (config.isSubqueryNewline() && isSubqueryStart(tokens, i)) {
                        for (ParenScanFrame frame : stack) {
                            frame.hasSubquery = true;
                        }
                    }
                }
                stack.push(new ParenScanFrame(i, t));
                continue;
            }
            if (type == SqlTokenType.RPAREN) {
                if (stack.isEmpty()) {
                    continue;
                }
                ParenScanFrame closed = stack.pop();
                closed.spanLen += 1;
                int openIdx = closed.lparenIdx;
                info.matchRparen[openIdx] = i;
                info.hasTagOrLineComment[openIdx] = closed.hasTagOrLineComment;
                info.hasSubquery[openIdx] = closed.hasSubquery;
                info.hasCase[openIdx] = closed.hasCase;
                info.hasSplittableAtDepth1[openIdx] = closed.hasSplittable;
                info.hasBinaryOpFallbackAtDepth1[openIdx] = closed.hasBinaryOpFallback;
                info.normalizedSpanLen[openIdx] = closed.spanLen;
                if (!stack.isEmpty()) {
                    ParenScanFrame parent = stack.peek();
                    parent.hasTagOrLineComment |= closed.hasTagOrLineComment;
                    parent.hasSubquery |= closed.hasSubquery;
                    parent.hasCase |= closed.hasCase;
                    parent.spanLen += closed.spanLen;
                    parent.prevTok = t;
                    parent.prevNonTagTok = t;
                    parent.prevAttachAfter = false;
                }
                continue;
            }
            if (stack.isEmpty()) {
                continue;
            }
            ParenScanFrame top = stack.peek();
            if (type == SqlTokenType.MYBATIS_TAG_OPEN
                || type == SqlTokenType.MYBATIS_TAG_CLOSE
                || type == SqlTokenType.MYBATIS_BLOCK_TAG
                || type == SqlTokenType.LINE_COMMENT) {
                top.hasTagOrLineComment = true;
                continue;
            }
            if (type == SqlTokenType.COMMA) {
                top.hasSplittable = true;
            } else if (type == SqlTokenType.KEYWORD) {
                String up = t.upperText();
                if ("CASE".equals(up)) {
                    for (ParenScanFrame frame : stack) {
                        frame.hasCase = true;
                    }
                }
                if ("BETWEEN".equals(up) || "NOT BETWEEN".equals(up)) {
                    top.pendingBetween = true;
                } else if ("AND".equals(up) && top.pendingBetween) {
                    top.pendingBetween = false;
                } else if (PAREN_SPLITTABLE_KEYWORDS.contains(up)) {
                    top.hasSplittable = true;
                }
            } else if (type == SqlTokenType.OPERATOR) {
                String op = t.getText();
                if (EXPRESSION_WRAP_OPERATORS.contains(op)
                    && !(("+".equals(op) || "-".equals(op)) && isUnaryOperator(top.prevNonTagTok))) {
                    top.hasBinaryOpFallback = true;
                }
            }

            boolean attachBefore = type == SqlTokenType.COMMA
                || type == SqlTokenType.DOT
                || type == SqlTokenType.LBRACKET
                || type == SqlTokenType.RBRACKET
                || (type == SqlTokenType.OPERATOR && NO_SPACE_AROUND_OPERATORS.contains(t.getText()));
            boolean attachAfter = type == SqlTokenType.DOT
                || type == SqlTokenType.LBRACKET
                || (type == SqlTokenType.OPERATOR && (NO_SPACE_AROUND_OPERATORS.contains(t.getText())
                    || (("+".equals(t.getText()) || "-".equals(t.getText())) && isUnaryOperator(top.prevNonTagTok))));
            if (!attachBefore && !top.prevAttachAfter) {
                top.spanLen++;
            }
            top.spanLen += t.getText().length();
            top.prevTok = t;
            top.prevAttachAfter = attachAfter;
            if (type != SqlTokenType.BLOCK_COMMENT) {
                top.prevNonTagTok = t;
            }
        }
        return info;
    }

    private static int estimateLineStartCol(LogicalLine line, ScopeState scope, int indentWidth) {
        if (line.attachToOpenParen) {
            return scope.estimatedBaseVisualCol;
        }
        int base = scope.estimatedBaseVisualCol + line.relativeIndentLevel * indentWidth;
        if (line.leadingKeyword != null && !line.leadingKeyword.isEmpty()) {
            return base + line.leadingKeyword.length() + 1;
        }
        if (line.leadingComma != null && !line.leadingComma.isEmpty()) {
            return base + 2;
        }
        return base;
    }

    private static int findLastBreakTokenIndex(List<RenderedToken> bodyTokens,
                                                 int initialDepth,
                                                 boolean allowInnerParenComma) {
        int depth = initialDepth;
        boolean pendingBetween = false;
        int lastBreakTokenIdx = -1;
        for (int i = 0; i < bodyTokens.size(); i++) {
            RenderedToken t = bodyTokens.get(i);
            if (t.type == SqlTokenType.LPAREN) {
                depth++;
            } else if (t.type == SqlTokenType.RPAREN && depth > 0) {
                depth--;
            } else if (i > 0) {
                if (depth == 0) {
                    if (t.type == SqlTokenType.COMMA) {
                        lastBreakTokenIdx = i + 1;
                    } else if (t.type == SqlTokenType.KEYWORD) {
                        String up = t.text.toUpperCase(Locale.ROOT);
                        if ("BETWEEN".equals(up) || "NOT BETWEEN".equals(up)) {
                            pendingBetween = true;
                        } else if ("AND".equals(up) && pendingBetween) {
                            pendingBetween = false;
                        } else if ("AND".equals(up) || "OR".equals(up) || "XOR".equals(up)) {
                            lastBreakTokenIdx = i;
                        }
                    }
                } else if (allowInnerParenComma && depth == 1 && t.type == SqlTokenType.COMMA) {
                    lastBreakTokenIdx = i + 1;
                }
            }
        }
        return lastBreakTokenIdx;
    }

    private static boolean willAnyChildParenOpenByWidth(List<SqlToken> tokens,
                                                       int parentLparenIdx,
                                                       ParenScanInfo scanInfo,
                                                       ResolvedFormatConfig config,
                                                       int effectiveMaxLen,
                                                       int parentLineStartCol,
                                                       int parentOpenCol) {
        int matchIdx = scanInfo.matchRparen[parentLparenIdx];
        if (matchIdx < 0 || effectiveMaxLen <= 0) {
            return false;
        }
        int indentWidth = Math.max(1, config.indentDisplayWidth());
        int childBaseCol = computeChildBaseVisualCol(
            config.getParenOpenAlignment(), parentLineStartCol, parentOpenCol, indentWidth
        );
        int offset = childBaseCol;
        int j = parentLparenIdx + 1;
        while (j < matchIdx) {
            SqlToken t = tokens.get(j);
            if (t.getType() == SqlTokenType.LPAREN) {
                int childEnd = scanInfo.matchRparen[j];
                if (childEnd < 0) {
                    return false;
                }
                if (isWindowOverParen(tokens, j)) {
                    SelectColumnsMode overWrap = config.getWindowOverWrap();
                    if (overWrap == SelectColumnsMode.NEVER) {
                        offset += scanInfo.normalizedSpanLen[j];
                        j = childEnd + 1;
                        continue;
                    }
                    if (overWrap == SelectColumnsMode.ALWAYS
                        && (scanInfo.hasSplittableAtDepth1[j] || scanInfo.hasBinaryOpFallbackAtDepth1[j])) {
                        return true;
                    }
                } else if (isFunctionCallParen(tokens, j, null, 0)) {
                    SelectColumnsMode fnWrap = config.getFunctionCallWrap();
                    if (fnWrap == SelectColumnsMode.NEVER) {
                        offset += scanInfo.normalizedSpanLen[j];
                        j = childEnd + 1;
                        continue;
                    }
                    if (fnWrap == SelectColumnsMode.ALWAYS
                        && (scanInfo.hasSplittableAtDepth1[j] || scanInfo.hasBinaryOpFallbackAtDepth1[j])) {
                        return true;
                    }
                }
                if (offset + scanInfo.normalizedSpanLen[j] > effectiveMaxLen) {
                    if (scanInfo.hasSplittableAtDepth1[j]
                        || scanInfo.hasBinaryOpFallbackAtDepth1[j]
                        || willAnyChildParenOpenByWidth(tokens, j, scanInfo, config, effectiveMaxLen, childBaseCol, offset)) {
                        return true;
                    }
                }
                offset += scanInfo.normalizedSpanLen[j];
                j = childEnd + 1;
                continue;
            }
            offset += t.getText().length() + 1;
            j++;
        }
        return false;
    }

    private static boolean shouldOpenParenBlock(List<SqlToken> tokens,
                                                int lparenIndex,
                                                LogicalLine currentLine,
                                                ScopeState scope,
                                                int parenDepth,
                                                ResolvedFormatConfig config,
                                                int insertMaxLen,
                                                ParenScanInfo scanInfo) {
        if (lparenIndex < 0 || lparenIndex >= scanInfo.matchRparen.length || scanInfo.matchRparen[lparenIndex] < 0) {
            return false;
        }
        if (scanInfo.hasTagOrLineComment[lparenIndex] || scanInfo.hasSubquery[lparenIndex]) {
            return true;
        }
        if (config.getCaseWhenWrap() != SelectColumnsMode.NEVER && scanInfo.hasCase[lparenIndex]) {
            return true;
        }
        if (isWindowOverParen(tokens, lparenIndex)) {
            SelectColumnsMode overWrap = config.getWindowOverWrap();
            if (overWrap == SelectColumnsMode.NEVER) {
                return false;
            }
            if (overWrap == SelectColumnsMode.ALWAYS) {
                return scanInfo.hasSplittableAtDepth1[lparenIndex] || scanInfo.hasBinaryOpFallbackAtDepth1[lparenIndex];
            }
        }

        boolean inInsertOrValues = scope.currentClause == ClauseKind.INSERT || scope.currentClause == ClauseKind.VALUES;
        boolean isDirectInsertParen = inInsertOrValues
            && scope.kind != ScopeKind.PAREN_BLOCK
            && parenDepth == scope.parenDepthAtEntry;
        if (isDirectInsertParen) {
            if (config.getInsertColumns() == SelectColumnsMode.ALWAYS && scanInfo.hasSplittableAtDepth1[lparenIndex]) {
                return true;
            }
            if (config.getInsertColumns() == SelectColumnsMode.NEVER) {
                return false;
            }
        }

        if (!isDirectInsertParen && isFunctionCallParen(tokens, lparenIndex, scope, parenDepth)) {
            SelectColumnsMode fnWrap = config.getFunctionCallWrap();
            if (fnWrap == SelectColumnsMode.NEVER) {
                return false;
            }
            if (fnWrap == SelectColumnsMode.ALWAYS) {
                return scanInfo.hasSplittableAtDepth1[lparenIndex] || scanInfo.hasBinaryOpFallbackAtDepth1[lparenIndex];
            }
        }

        int effectiveMaxLen;
        if (isDirectInsertParen && config.getInsertColumns() == SelectColumnsMode.AUTO) {
            effectiveMaxLen = insertMaxLen;
        } else if (inInsertOrValues
            && config.getInsertColumns() == SelectColumnsMode.AUTO
            && config.getInsertWidthMode() == InsertWidthMode.ADAPTIVE
            && insertMaxLen > 0) {
            effectiveMaxLen = insertMaxLen;
        } else {
            effectiveMaxLen = config.getMaxLineLength();
        }
        if (effectiveMaxLen <= 0) {
            return false;
        }

        int indentWidth = Math.max(1, config.indentDisplayWidth());
        SqlToken prev = lparenIndex > 0 ? tokens.get(lparenIndex - 1) : null;
        int bodyBefore = joinBodyTokens(currentLine.bodyTokens).length();
        boolean attachLeft = shouldAttachLparen(prev, tokens, lparenIndex, scope);
        int lineStartCol = estimateLineStartCol(currentLine, scope, indentWidth);
        int fullLinePrefix = lineStartCol + bodyBefore + (bodyBefore > 0 && !attachLeft ? 1 : 0);

        int prefixForCheck = fullLinePrefix;
        int openLineStartForCheck = lineStartCol;
        int lastBreakIdx = findLastBreakTokenIndex(currentLine.bodyTokens, currentLine.initialParenDepth, false);
        if (lastBreakIdx >= 0) {
            int wrappedRel = scope.kind == ScopeKind.PAREN_BLOCK ? 0 : 1 + scope.currentForeachExtraIndent();
            int wrappedStart = scope.estimatedBaseVisualCol
                + wrappedRel * indentWidth
                + (config.getCommaPosition() == CommaPosition.BEFORE ? 2 : 0);
            int tailLen = joinBodyTokens(currentLine.bodyTokens.subList(lastBreakIdx, currentLine.bodyTokens.size())).length();
            int wrappedPrefix = wrappedStart + tailLen + (tailLen > 0 && !attachLeft ? 1 : 0);
            if (wrappedPrefix < fullLinePrefix) {
                prefixForCheck = wrappedPrefix;
                openLineStartForCheck = wrappedStart;
            }
        }

        if (prefixForCheck + scanInfo.normalizedSpanLen[lparenIndex] <= effectiveMaxLen) {
            return false;
        }
        if (scanInfo.hasSplittableAtDepth1[lparenIndex] || scanInfo.hasBinaryOpFallbackAtDepth1[lparenIndex]) {
            return true;
        }
        return willAnyChildParenOpenByWidth(tokens, lparenIndex, scanInfo, config, effectiveMaxLen, openLineStartForCheck, prefixForCheck);
    }

    private static LogicalLine appendLine(List<LogicalLine> lines, LogicalLine line) {
        lines.add(line);
        return line;
    }

    private static LogicalLine replaceEmptyLine(List<LogicalLine> lines, LogicalLine replacement) {
        if (!lines.isEmpty() && lines.get(lines.size() - 1).isEmpty()) {
            lines.set(lines.size() - 1, replacement);
        } else {
            lines.add(replacement);
        }
        return replacement;
    }

    private static final Set<String> NON_FUNCTION_ATTACH_CONTEXTS = Set.of(
        "TABLE", "VIEW", "INTO", "INDEX", "WITH",
        "INSERT", "INSERT INTO", "INSERT IGNORE", "REPLACE INTO", "INSERT ALL"
    );

    private static final Set<String> INSERT_TABLE_PAREN_KEYWORDS = Set.of(
        "INTO", "INSERT", "INSERT INTO", "INSERT IGNORE", "REPLACE INTO", "INSERT ALL"
    );

    private static boolean isInsertTargetTableParen(List<SqlToken> tokens, int lparenIndex) {
        if (tokens == null || lparenIndex < 2) {
            return false;
        }
        int j = lparenIndex - 1;
        boolean sawTableIdent = false;
        while (j >= 0) {
            SqlToken t = tokens.get(j);
            if (isTagBoundaryToken(t) || t.getType() == SqlTokenType.LINE_COMMENT || t.getType() == SqlTokenType.BLOCK_COMMENT) {
                j--;
                continue;
            }
            if (t.getType() == SqlTokenType.IDENTIFIER || t.getType() == SqlTokenType.QUOTED_IDENTIFIER) {
                sawTableIdent = true;
                j--;
                continue;
            }
            if (t.getType() == SqlTokenType.DOT && sawTableIdent) {
                j--;
                continue;
            }
            return sawTableIdent
                && t.getType() == SqlTokenType.KEYWORD
                && INSERT_TABLE_PAREN_KEYWORDS.contains(t.upperText());
        }
        return false;
    }

    private static boolean isFunctionCallParen(List<SqlToken> tokens,
                                               int lparenIndex,
                                               ScopeState scope,
                                               int parenDepth) {
        if (lparenIndex <= 0 || lparenIndex >= tokens.size()) {
            return false;
        }
        if (isInsertTargetTableParen(tokens, lparenIndex)) {
            return false;
        }
        SqlToken prev = tokens.get(lparenIndex - 1);
        if (!shouldAttachLparen(prev, tokens, lparenIndex, scope) || isWindowOverParen(tokens, lparenIndex)) {
            return false;
        }
        if (scope != null && scope.currentClause == ClauseKind.WITH && parenDepth == scope.parenDepthAtEntry) {
            return false;
        }
        if (prev.getType() != SqlTokenType.FUNCTION && prev.getType() != SqlTokenType.DATA_TYPE && lparenIndex >= 2) {
            SqlToken prev2 = tokens.get(lparenIndex - 2);
            if (prev2.getType() == SqlTokenType.KEYWORD && NON_FUNCTION_ATTACH_CONTEXTS.contains(prev2.upperText())) {
                return false;
            }
        }
        return true;
    }

    private static boolean isWindowOverParen(List<SqlToken> tokens, int lparenIndex) {
        for (int j = lparenIndex - 1; j >= 0; j--) {
            SqlToken t = tokens.get(j);
            SqlTokenType type = t.getType();
            if (type == SqlTokenType.BLOCK_COMMENT
                || type == SqlTokenType.LINE_COMMENT
                || type == SqlTokenType.MYBATIS_TAG_OPEN
                || type == SqlTokenType.MYBATIS_TAG_CLOSE
                || type == SqlTokenType.MYBATIS_BLOCK_TAG) {
                continue;
            }
            return type == SqlTokenType.KEYWORD && "OVER".equals(t.upperText());
        }
        return false;
    }

    private static boolean hasMultipleValuesTuples(List<SqlToken> tokens, int valuesIdx, int baseDepth) {
        int depth = baseDepth;
        int tupleCount = 0;
        boolean expectTupleStart = true;
        for (int j = valuesIdx + 1; j < tokens.size(); j++) {
            SqlToken t = tokens.get(j);
            SqlTokenType type = t.getType();
            if (isTagBoundaryToken(t) || type == SqlTokenType.LINE_COMMENT || type == SqlTokenType.BLOCK_COMMENT) {
                continue;
            }
            if (type == SqlTokenType.LPAREN) {
                if (depth == baseDepth) {
                    if (!expectTupleStart) {
                        return false;
                    }
                    tupleCount++;
                    if (tupleCount >= 2) {
                        return true;
                    }
                    expectTupleStart = false;
                }
                depth++;
            } else if (type == SqlTokenType.RPAREN) {
                if (depth == baseDepth) {
                    return false;
                }
                depth--;
            } else if (depth == baseDepth) {
                if (type == SqlTokenType.COMMA && !expectTupleStart) {
                    expectTupleStart = true;
                } else if (type == SqlTokenType.SEMICOLON || type == SqlTokenType.KEYWORD) {
                    return false;
                } else if (expectTupleStart) {
                    return false;
                }
            }
        }
        return false;
    }

    private static final Set<String> VALUES_FN_PREDECESSOR_KEYWORDS = Set.of(
        "CASE", "WHEN", "THEN", "ELSE", "AND", "OR", "XOR", "NOT", "IN", "ON", "SET", "AS", "RETURN"
    );

    /**
     * Distinguishes MySQL's {@code VALUES(col)} function call (e.g. inside {@code ON DUPLICATE KEY UPDATE})
     * from the {@code INSERT ... VALUES (...)} clause keyword.
     */
    private static boolean isValuesFunctionCall(List<SqlToken> tokens, int valuesIdx, ScopeState scope) {
        if (valuesIdx < 0 || valuesIdx >= tokens.size()) {
            return false;
        }
        SqlToken tok = tokens.get(valuesIdx);
        if (tok.getType() != SqlTokenType.KEYWORD || !"VALUES".equals(tok.upperText())) {
            return false;
        }
        SqlToken next = nextNonTriviaToken(tokens, valuesIdx);
        if (next == null || next.getType() != SqlTokenType.LPAREN) {
            return false;
        }
        SqlToken prevSql = prevNonTagToken(tokens, valuesIdx);
        if (prevSql == null) {
            return false;
        }
        SqlTokenType prevType = prevSql.getType();
        if (prevType == SqlTokenType.OPERATOR || prevType == SqlTokenType.COMMA) {
            return true;
        }
        if (prevType == SqlTokenType.KEYWORD && VALUES_FN_PREDECESSOR_KEYWORDS.contains(prevSql.upperText())) {
            return true;
        }
        if (prevType == SqlTokenType.LPAREN) {
            if (scope != null && scope.currentClause == ClauseKind.SET) {
                return true;
            }
            SqlToken beforeParen = prevNonTagToken(tokens, valuesIdx - 1);
            return shouldAttachLparen(beforeParen);
        }
        return false;
    }

    private static SqlToken nextNonTriviaToken(List<SqlToken> tokens, int idx) {
        for (int j = idx + 1; j < tokens.size(); j++) {
            SqlToken t = tokens.get(j);
            SqlTokenType type = t.getType();
            if (type != SqlTokenType.LINE_COMMENT
                && type != SqlTokenType.BLOCK_COMMENT
                && type != SqlTokenType.MYBATIS_TAG_OPEN
                && type != SqlTokenType.MYBATIS_TAG_CLOSE
                && type != SqlTokenType.MYBATIS_BLOCK_TAG) {
                return t;
            }
        }
        return null;
    }

    private static boolean shouldAttachLparen(SqlToken prev, List<SqlToken> tokens, int lparenIndex, ScopeState scope) {
        if (isInsertTargetTableParen(tokens, lparenIndex)) {
            return false;
        }
        if (shouldAttachLparen(prev)) {
            return true;
        }
        return lparenIndex > 0
            && tokens != null
            && prev != null
            && "VALUES".equals(prev.upperText())
            && isValuesFunctionCall(tokens, lparenIndex - 1, scope);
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
        SqlToken beforeParen = lparenIndex > 0 ? prevNonTagToken(tokens, lparenIndex) : null;
        for (int j = lparenIndex + 1; j < tokens.size(); j++) {
            SqlToken t = tokens.get(j);
            if (t.getType() == SqlTokenType.LINE_COMMENT
                || t.getType() == SqlTokenType.BLOCK_COMMENT
                || t.getType() == SqlTokenType.MYBATIS_TAG_OPEN
                || t.getType() == SqlTokenType.MYBATIS_TAG_CLOSE) {
                continue;
            }
            if (t.getType() == SqlTokenType.KEYWORD && QUERY_START_CLAUSES.contains(t.upperText())) {
                if ("VALUES".equals(t.upperText()) && shouldAttachLparen(beforeParen)) {
                    return false;
                }
                return true;
            }
            return false;
        }
        return false;
    }

    private static boolean shouldExpandSelectColumns(List<SqlToken> tokens, int selectIdx, int baseDepth,
                                                   ResolvedFormatConfig config, int selectMaxLen) {
        return config.getSelectColumns() == SelectColumnsMode.ALWAYS;
    }

    private static boolean shouldBreakOnComma(ScopeState scope, boolean atScopeTopLevel, SqlToken next, ResolvedFormatConfig config) {
        if (next == null) {
            return false;
        }
        if (!atScopeTopLevel || scope.caseDepth > 0) {
            return false;
        }
        if (scope.kind == ScopeKind.PAREN_BLOCK) {
            if (scope.isFunctionCall) {
                return true;
            }
            return scope.parentScope != null
                && scope.parentScope.kind != ScopeKind.PAREN_BLOCK
                && (scope.currentClause == ClauseKind.INSERT || scope.currentClause == ClauseKind.VALUES)
                && config.getInsertColumns() == SelectColumnsMode.ALWAYS;
        }
        return switch (scope.currentClause) {
            case SELECT -> scope.selectExpandColumns;
            case GROUP_BY, ORDER_BY, SET, RETURNING -> true;
            case FROM -> false;
            default -> false;
        };
    }

    private static boolean allowsStructuredCaseCommaBreak(ScopeState scope, ResolvedFormatConfig config) {
        if (scope.currentClause == ClauseKind.SELECT && config.getSelectColumns() == SelectColumnsMode.NEVER) {
            return false;
        }
        if ((scope.currentClause == ClauseKind.INSERT || scope.currentClause == ClauseKind.VALUES)
            && config.getInsertColumns() == SelectColumnsMode.NEVER) {
            return false;
        }
        return true;
    }

    private static boolean isNextSqlTokenCase(List<SqlToken> tokens, int commaIdx) {
        for (int j = commaIdx + 1; j < tokens.size(); j++) {
            SqlToken t = tokens.get(j);
            if (t.getType() == SqlTokenType.BLOCK_COMMENT) {
                continue;
            }
            return t.getType() == SqlTokenType.KEYWORD && "CASE".equals(t.upperText());
        }
        return false;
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
            case "SET", "ON DUPLICATE KEY UPDATE" -> ClauseKind.SET;
            case "DELETE", "DELETE FROM" -> ClauseKind.DELETE;
            case "RETURNING" -> ClauseKind.RETURNING;
            default -> ClauseKind.OTHER;
        };
    }

    private void estimateScopeBaseColumns(List<LogicalLine> lines, List<ScopeState> allScopes, ResolvedFormatConfig config) {
        renderLinesInternal(lines, allScopes, config, false);
    }

    private List<LogicalLine> wrapCaseThenLines(List<LogicalLine> lines,
                                                List<ScopeState> allScopes,
                                                ResolvedFormatConfig config) {
        Map<Integer, Integer> scopeRiverWidth = computeScopeRiverWidths(lines, config);
        int maxLen = config.getMaxLineLength();
        Set<Integer> framesToBreak = new HashSet<>();
        for (LogicalLine line : lines) {
            if (line.caseBranchFrame == null || line.caseThenIsNestedCase || line.caseThenTokenIdx <= 0) {
                continue;
            }
            int prefixLen = computeRenderedPrefixLength(line, config, scopeRiverWidth);
            int lineLen = prefixLen + joinBodyTokens(line.bodyTokens).length();
            if (lineLen > maxLen) {
                framesToBreak.add(line.caseBranchFrame.id);
            }
        }
        if (framesToBreak.isEmpty()) {
            return lines;
        }
        List<LogicalLine> result = new ArrayList<>(lines.size());
        for (LogicalLine line : lines) {
            if (line.caseBranchFrame != null
                && !line.caseThenIsNestedCase
                && line.caseThenTokenIdx > 0
                && line.caseThenTokenIdx < line.bodyTokens.size()
                && framesToBreak.contains(line.caseBranchFrame.id)) {
                int splitIdx = line.caseThenTokenIdx;
                LogicalLine head = new LogicalLine(
                    line.scope, line.baseIndentLevel, line.relativeIndentLevel, line.kind, line.clause, line.leadingKeyword, line.leadingComma
                );
                head.foreachIndentLevel = line.foreachIndentLevel;
                head.initialParenDepth = line.initialParenDepth;
                head.attachToOpenParen = line.attachToOpenParen;
                head.closeScope = line.closeScope;
                head.caseBranchFrame = line.caseBranchFrame;
                head.caseBodyLine = true;
                head.bodyTokens.addAll(line.bodyTokens.subList(0, splitIdx));
                result.add(head);

                LogicalLine tail = new LogicalLine(
                    line.scope,
                    line.baseIndentLevel,
                    line.caseBranchFrame.baseRelIndent + 2,
                    LineKind.CONTINUATION,
                    line.clause,
                    null,
                    null
                );
                tail.foreachIndentLevel = line.foreachIndentLevel;
                tail.initialParenDepth = computeParenDepthAt(line.bodyTokens, line.initialParenDepth, splitIdx);
                tail.caseBodyLine = true;
                tail.bodyTokens.addAll(line.bodyTokens.subList(splitIdx, line.bodyTokens.size()));
                result.add(tail);

                relocateScopesOpenedOnLine(allScopes, line, head, tail, splitIdx, config, scopeRiverWidth);
            } else {
                result.add(line);
            }
        }
        return result;
    }

    private static void relocateScopesOpenedOnLine(List<ScopeState> allScopes,
                                                   LogicalLine original,
                                                   LogicalLine head,
                                                   LogicalLine tail,
                                                   int splitIdx,
                                                   ResolvedFormatConfig config,
                                                   Map<Integer, Integer> scopeRiverWidth) {
        for (ScopeState s : allScopes) {
            if (s.openLine == original) {
                if (s.openParenTokenIdx < head.bodyTokens.size()) {
                    s.openLine = head;
                } else {
                    s.openLine = tail;
                    s.openParenTokenIdx = Math.max(0, s.openParenTokenIdx - splitIdx);
                    s.openParenOrdinal = countLparens(tail.bodyTokens.subList(0, Math.min(s.openParenTokenIdx, tail.bodyTokens.size())));
                    int tailPrefix = computeRenderedPrefixLength(tail, config, scopeRiverWidth);
                    int tokenOffset = findTokenCharOffsetInBody(
                        tail.bodyTokens, joinBodyTokens(tail.bodyTokens), s.openParenTokenIdx
                    );
                    if (tokenOffset >= 0) {
                        int indentWidth = Math.max(1, config.indentDisplayWidth());
                        int tailLineStartCol = tail.scope.resolvedBaseVisualCol + tail.relativeIndentLevel * indentWidth;
                        int updatedOpenCol = tailPrefix + tokenOffset;
                        s.resolvedBaseVisualCol = computeChildBaseVisualCol(
                            config.getParenOpenAlignment(), tailLineStartCol, updatedOpenCol, indentWidth
                        );
                    }
                }
            }
        }
    }

    private List<LogicalLine> wrapLongLines(List<LogicalLine> lines,
                                            List<ScopeState> allScopes,
                                            ResolvedFormatConfig config,
                                            int insertMaxLen,
                                            int selectMaxLen) {
        Map<Integer, Integer> scopeRiverWidth = computeScopeRiverWidths(lines, config);
        return wrapLongLinesInternal(lines, allScopes, config, insertMaxLen, selectMaxLen, scopeRiverWidth);
    }

    private List<LogicalLine> wrapLongLinesInternal(List<LogicalLine> lines,
                                                    List<ScopeState> allScopes,
                                                    ResolvedFormatConfig config,
                                                    int insertMaxLen,
                                                    int selectMaxLen,
                                                    Map<Integer, Integer> scopeRiverWidth) {
        List<LogicalLine> result = new ArrayList<>(lines.size());
        for (LogicalLine line : lines) {
            if (line.kind == LineKind.BLOCK_MARKER || line.kind == LineKind.DYNAMIC_TAG || line.bodyTokens.size() <= 1) {
                result.add(line);
                continue;
            }
            if (line.caseBodyLine && config.getCaseWhenWrap() != SelectColumnsMode.NEVER) {
                result.add(line);
                continue;
            }
            if (line.clause == ClauseKind.SELECT && config.getSelectColumns() == SelectColumnsMode.NEVER) {
                result.add(line);
                continue;
            }
            boolean isInsertLine = line.clause == ClauseKind.INSERT || line.clause == ClauseKind.VALUES;
            boolean useInsertWidth = isInsertLine
                && config.getInsertColumns() == SelectColumnsMode.AUTO
                && !(config.getInsertWidthMode() == InsertWidthMode.FIXED
                    && line.scope.parentScope != null
                    && line.scope.parentScope.kind == ScopeKind.PAREN_BLOCK);
            boolean useSelectWidth = line.clause == ClauseKind.SELECT
                && config.getSelectColumns() == SelectColumnsMode.AUTO;
            int maxLen = useInsertWidth ? insertMaxLen : (useSelectWidth ? selectMaxLen : config.getMaxLineLength());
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
            // Split deterministically at top-level commas, logical operators, clause keywords, or fallback operators
            boolean allowInnerParenComma = isInsertLine
                && line.scope.kind != ScopeKind.PAREN_BLOCK
                && config.getInsertColumns() == SelectColumnsMode.AUTO;
            int splitIdx = findSplitIndex(line.bodyTokens, prefixLen, maxLen, line.initialParenDepth, allowInnerParenComma, config);
            if (splitIdx <= 0 || splitIdx >= line.bodyTokens.size()) {
                result.add(line);
                continue;
            }
            boolean leadingCommaSplit = config.getCommaPosition() == CommaPosition.BEFORE
                && splitIdx > 1
                && line.bodyTokens.get(splitIdx - 1).type == SqlTokenType.COMMA;

            LogicalLine head = new LogicalLine(
                line.scope, line.baseIndentLevel, line.relativeIndentLevel, line.kind, line.clause, line.leadingKeyword, line.leadingComma
            );
            head.foreachIndentLevel = line.foreachIndentLevel;
            head.initialParenDepth = line.initialParenDepth;
            head.attachToOpenParen = line.attachToOpenParen;
            head.closeScope = line.closeScope;
            head.bodyTokens.addAll(line.bodyTokens.subList(0, leadingCommaSplit ? splitIdx - 1 : splitIdx));
            result.add(head);

            int tailRelIndent = line.scope.kind == ScopeKind.PAREN_BLOCK ? 0 : 1 + line.foreachIndentLevel;
            LogicalLine tail = new LogicalLine(
                line.scope,
                line.baseIndentLevel,
                tailRelIndent,
                leadingCommaSplit ? LineKind.LEADING_COMMA : LineKind.CONTINUATION,
                line.clause,
                null,
                leadingCommaSplit ? "," : null
            );
            tail.foreachIndentLevel = line.foreachIndentLevel;
            tail.initialParenDepth = computeParenDepthAt(line.bodyTokens, line.initialParenDepth, splitIdx);
            tail.bodyTokens.addAll(line.bodyTokens.subList(splitIdx, line.bodyTokens.size()));

            relocateScopesOpenedOnLine(allScopes, line, head, tail, splitIdx, config, scopeRiverWidth);

            // Recursively wrap tail if still too long
            result.addAll(wrapLongLinesInternal(List.of(tail), allScopes, config, insertMaxLen, selectMaxLen, scopeRiverWidth));
        }
        return result;
    }

    private static Map<Integer, Integer> computeScopeRiverWidths(List<LogicalLine> lines, ResolvedFormatConfig config) {
        Map<Integer, Integer> scopeRiverWidth = new HashMap<>();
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
                                                   Map<Integer, Integer> scopeRiverWidth) {
        int baseLen = line.scope.resolvedBaseVisualCol;
        int indentWidth = config.indentDisplayWidth();
        KeywordAlignment align = config.getKeywordAlignment();
        if (align != KeywordAlignment.NONE) {
            int riverWidth = scopeRiverWidth.getOrDefault(line.scopeId, 0);
            if (riverWidth > 0) {
                return baseLen + riverWidth + 1 + line.foreachIndentLevel * indentWidth;
            }
        }
        if (line.leadingKeyword != null && !line.leadingKeyword.isEmpty()) {
            return baseLen + line.relativeIndentLevel * indentWidth + line.leadingKeyword.length() + 1;
        }
        if (line.leadingComma != null && !line.leadingComma.isEmpty()) {
            return baseLen + line.relativeIndentLevel * indentWidth + 2;
        }
        return baseLen + line.relativeIndentLevel * indentWidth;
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
                                      boolean allowInnerParenComma,
                                      ResolvedFormatConfig config) {
        int depth = initialDepth;
        int len = prefixLen;
        int lastDepth0CommaAfter = -1;
        int lastDepth0Logical = -1;
        int lastDepth0WindowClauseKw = -1;
        int lastDepth0CaseClauseKw = -1;
        int lastDepth0BinaryOp = -1;
        int lastDepth1CommaAfter = -1;
        boolean exceeded = false;
        boolean pendingBetween = false;
        boolean splitOpAfter = config.getLogicalOperator() == OperatorPosition.AFTER;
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
                if (lastDepth0Logical > 0 && lastDepth0Logical < tokens.size()) {
                    return lastDepth0Logical;
                }
                if (lastDepth0WindowClauseKw > 0 && lastDepth0WindowClauseKw < tokens.size()) {
                    return lastDepth0WindowClauseKw;
                }
                if (lastDepth0CommaAfter > 0 && lastDepth0CommaAfter < tokens.size()) {
                    return lastDepth0CommaAfter;
                }
                if (lastDepth0CaseClauseKw > 0 && lastDepth0CaseClauseKw < tokens.size()) {
                    return lastDepth0CaseClauseKw;
                }
                if (allowInnerParenComma && lastDepth1CommaAfter > 0 && lastDepth1CommaAfter < tokens.size()) {
                    return lastDepth1CommaAfter;
                }
                if (lastDepth0BinaryOp > 0 && lastDepth0BinaryOp < tokens.size()) {
                    return lastDepth0BinaryOp;
                }
            }

            if (i > 0 && i + 1 < tokens.size()) {
                if (depth == 0) {
                    if (t.type == SqlTokenType.COMMA) {
                        if (exceeded) {
                            return i + 1;
                        }
                        lastDepth0CommaAfter = i + 1;
                    } else if (t.type == SqlTokenType.KEYWORD) {
                        String up = t.text.toUpperCase(Locale.ROOT);
                        if ("BETWEEN".equals(up) || "NOT BETWEEN".equals(up)) {
                            pendingBetween = true;
                        } else if ("AND".equals(up) && pendingBetween) {
                            pendingBetween = false;
                        } else if ("AND".equals(up) || "OR".equals(up) || "XOR".equals(up)) {
                            int splitPos = splitOpAfter ? i + 1 : i;
                            if (exceeded && splitPos > 0 && splitPos < tokens.size()) {
                                return splitPos;
                            }
                            lastDepth0Logical = splitPos;
                        } else if (WINDOW_CLAUSE_SPLIT_KEYWORDS.contains(up)) {
                            if (exceeded) {
                                return i;
                            }
                            lastDepth0WindowClauseKw = i;
                        } else if (PAREN_CLAUSE_SPLIT_KEYWORDS.contains(up)) {
                            if (exceeded) {
                                return i;
                            }
                            lastDepth0CaseClauseKw = i;
                        }
                    } else if (t.type == SqlTokenType.OPERATOR
                        && EXPRESSION_WRAP_OPERATORS.contains(t.text)
                        && !t.attachNoSpaceBefore
                        && !t.attachNoSpaceAfter) {
                        int splitPos = splitOpAfter ? i + 1 : i;
                        if (exceeded && splitPos > 0 && splitPos < tokens.size()) {
                            return splitPos;
                        }
                        lastDepth0BinaryOp = splitPos;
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

    private String renderLines(List<LogicalLine> lines, List<ScopeState> allScopes, ResolvedFormatConfig config) {
        return renderLinesInternal(lines, allScopes, config, true);
    }

    private String renderLinesInternal(List<LogicalLine> lines,
                                       List<ScopeState> allScopes,
                                       ResolvedFormatConfig config,
                                       boolean applyAlignments) {
        int indentWidth = Math.max(1, config.indentDisplayWidth());
        KeywordAlignment kwAlign = config.getKeywordAlignment();

        // Precompute river width per scopeId for LEFT / RIGHT keyword alignment
        Map<Integer, Integer> scopeRiverWidth = computeScopeRiverWidths(lines, config);

        // Precompute rendered body strings so alignment passes operate identically on first and subsequent runs
        List<String> bodyStrings = new ArrayList<>(lines.size());
        for (LogicalLine line : lines) {
            bodyStrings.add(joinBodyTokens(line.bodyTokens));
        }

        if (applyAlignments) {
            if (config.isAlignAliases()) {
                applyAliasAlignment(lines, bodyStrings);
            }
            if (config.isAlignOperators()) {
                applyOperatorAlignment(lines, bodyStrings);
            }
        }

        // Index child scopes by the LogicalLine that opens them
        Map<LogicalLine, List<ScopeState>> scopesOpenedOnLine = new IdentityHashMap<>();
        for (ScopeState s : allScopes) {
            if (s.kind == ScopeKind.ROOT) {
                s.resolvedBaseVisualCol = Math.max(0, s.baseIndent) * indentWidth;
                s.resolvedLeadingTabCount = config.isUseTabs() ? Math.max(0, s.baseIndent) : 0;
            } else if (s.openLine != null) {
                scopesOpenedOnLine.computeIfAbsent(s.openLine, k -> new ArrayList<>()).add(s);
            }
        }

        Map<ScopeState, Integer> openParenVisualCol = new IdentityHashMap<>();
        Map<ScopeState, Integer> openLineStartVisualCol = new IdentityHashMap<>();
        Map<ScopeState, Integer> openLineTabCounts = new IdentityHashMap<>();

        List<StringBuilder> physicalLines = new ArrayList<>(lines.size());
        for (int i = 0; i < lines.size(); i++) {
            LogicalLine line = lines.get(i);
            ScopeState scope = line.scope;
            String body = bodyStrings.get(i);
            int riverWidth = scopeRiverWidth.getOrDefault(line.scopeId, 0);

            StringBuilder targetPhysLine;
            int bodyStartCharIdxOnPhysLine;

            if (line.attachToOpenParen && !physicalLines.isEmpty() && scope.openLine != null) {
                targetPhysLine = physicalLines.get(physicalLines.size() - 1);
                bodyStartCharIdxOnPhysLine = appendAttachedLineContent(
                    targetPhysLine, line, body, kwAlign, riverWidth
                );
            } else {
                targetPhysLine = new StringBuilder();
                physicalLines.add(targetPhysLine);

                if (line.kind == LineKind.DYNAMIC_TAG) {
                    if (config.getDynamicTagAlignment() == DynamicTagAlignment.LEFTMOST) {
                        bodyStartCharIdxOnPhysLine = 0;
                        targetPhysLine.append(body);
                    } else {
                        int tagCol = scope.resolvedBaseVisualCol + line.tagIndentExtra * indentWidth;
                        targetPhysLine.append(buildVisualIndent(tagCol, scope, config));
                        bodyStartCharIdxOnPhysLine = targetPhysLine.length();
                        targetPhysLine.append(body);
                    }
                } else if (line.kind == LineKind.BLOCK_MARKER) {
                    targetPhysLine.append(buildVisualIndent(scope.resolvedBaseVisualCol, scope, config));
                    bodyStartCharIdxOnPhysLine = targetPhysLine.length();
                    targetPhysLine.append(body);
                } else if (line.closeScope != null) {
                    ScopeState closed = line.closeScope;
                    int targetCol = config.getParenCloseAlignment() == ParenCloseAlignment.WITH_OPENING
                        ? openParenVisualCol.getOrDefault(closed, scope.resolvedBaseVisualCol)
                        : openLineStartVisualCol.getOrDefault(closed, scope.resolvedBaseVisualCol);
                    int maxTabs = openLineTabCounts.getOrDefault(closed, scope.resolvedLeadingTabCount);
                    targetPhysLine.append(buildVisualIndentWithTabLimit(targetCol, maxTabs, config));
                    bodyStartCharIdxOnPhysLine = targetPhysLine.length();
                    targetPhysLine.append(body);
                } else if (kwAlign == KeywordAlignment.NONE || riverWidth <= 0) {
                    bodyStartCharIdxOnPhysLine = appendStandardLine(
                        targetPhysLine, scope, line, body, indentWidth, config
                    );
                } else {
                    bodyStartCharIdxOnPhysLine = appendRiverAlignedLine(
                        targetPhysLine, scope, kwAlign, riverWidth, line, body, indentWidth, config
                    );
                }
            }

            List<ScopeState> openedHere = scopesOpenedOnLine.get(line);
            if (openedHere != null) {
                String physText = targetPhysLine.toString();
                int lineLeftCol = firstNonWhitespaceVisualCol(physText, indentWidth);
                int lineTabs = config.isUseTabs() ? countLeadingTabs(physText) : 0;
                for (ScopeState child : openedHere) {
                    int tokenCharInBody = findTokenCharOffsetInBody(line.bodyTokens, body, child.openParenTokenIdx);
                    int parenCharIdx = tokenCharInBody >= 0
                        ? bodyStartCharIdxOnPhysLine + tokenCharInBody
                        : physText.indexOf('(');
                    int parenCol = parenCharIdx >= 0
                        ? visualColumnAtCharIndex(physText, parenCharIdx, indentWidth)
                        : lineLeftCol;
                    openParenVisualCol.put(child, parenCol);
                    openLineStartVisualCol.put(child, lineLeftCol);
                    openLineTabCounts.put(child, lineTabs);
                    child.resolvedBaseVisualCol = computeChildBaseVisualCol(
                        config.getParenOpenAlignment(), lineLeftCol, parenCol, indentWidth
                    );
                    child.resolvedLeadingTabCount = config.getParenOpenAlignment() == ParenOpenAlignment.LINE_START_INDENT
                        ? lineTabs + 1
                        : lineTabs;
                }
            }
        }

        if (!applyAlignments) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < physicalLines.size(); i++) {
            if (i > 0) {
                out.append('\n');
            }
            out.append(physicalLines.get(i));
        }
        return out.toString();
    }

    private static int computeChildBaseVisualCol(ParenOpenAlignment alignment,
                                                 int lineStartCol,
                                                 int openParenCol,
                                                 int indentWidth) {
        return switch (alignment) {
            case AFTER_OPENING -> openParenCol + 1;
            case NEWLINE_INDENT -> openParenCol + indentWidth;
            case LINE_START_INDENT -> lineStartCol + indentWidth;
        };
    }

    private static int appendAttachedLineContent(StringBuilder sb,
                                                 LogicalLine line,
                                                 String body,
                                                 KeywordAlignment kwAlign,
                                                 int riverWidth) {
        if (line.leadingKeyword != null && !line.leadingKeyword.isEmpty()) {
            if (kwAlign == KeywordAlignment.RIGHT && riverWidth > 0) {
                int pad = Math.max(0, riverWidth - line.leadingKeyword.length());
                sb.append(" ".repeat(pad)).append(line.leadingKeyword);
            } else if (kwAlign == KeywordAlignment.LEFT && riverWidth > 0) {
                int pad = Math.max(0, riverWidth - line.leadingKeyword.length());
                sb.append(line.leadingKeyword).append(" ".repeat(pad));
            } else {
                sb.append(line.leadingKeyword);
            }
            if (!body.isEmpty()) {
                sb.append(' ');
            }
        } else if (kwAlign != KeywordAlignment.NONE && riverWidth > 0) {
            sb.append(" ".repeat(riverWidth + 1));
        }
        int bodyStart = sb.length();
        sb.append(body);
        return bodyStart;
    }

    private static int appendStandardLine(StringBuilder sb,
                                          ScopeState scope,
                                          LogicalLine line,
                                          String body,
                                          int indentWidth,
                                          ResolvedFormatConfig config) {
        int targetCol = scope.resolvedBaseVisualCol + line.relativeIndentLevel * indentWidth;
        sb.append(buildVisualIndent(targetCol, scope, config));
        if (line.leadingKeyword != null && !line.leadingKeyword.isEmpty()) {
            sb.append(line.leadingKeyword);
            if (!body.isEmpty()) {
                sb.append(' ');
            }
        } else if (line.leadingComma != null && !line.leadingComma.isEmpty()) {
            sb.append(line.leadingComma);
            if (!body.isEmpty()) {
                sb.append(' ');
            }
        }
        int bodyStart = sb.length();
        sb.append(body);
        return bodyStart;
    }

    private static int appendRiverAlignedLine(StringBuilder sb,
                                              ScopeState scope,
                                              KeywordAlignment align,
                                              int riverWidth,
                                              LogicalLine line,
                                              String body,
                                              int indentWidth,
                                              ResolvedFormatConfig config) {
        sb.append(buildVisualIndent(scope.resolvedBaseVisualCol, scope, config));
        if (line.leadingKeyword != null && !line.leadingKeyword.isEmpty()) {
            int pad = Math.max(0, riverWidth - line.leadingKeyword.length());
            if (align == KeywordAlignment.RIGHT) {
                sb.append(" ".repeat(pad)).append(line.leadingKeyword);
            } else {
                sb.append(line.leadingKeyword).append(" ".repeat(pad));
            }
            if (!body.isEmpty()) {
                sb.append(' ');
            }
        } else if (line.leadingComma != null && !line.leadingComma.isEmpty()) {
            if (align == KeywordAlignment.LEFT) {
                int extraBodyIndent = line.foreachIndentLevel * indentWidth;
                sb.append(" ".repeat(Math.max(0, extraBodyIndent))).append(line.leadingComma);
            } else {
                int prefixPad = Math.max(0, riverWidth - 1);
                sb.append(" ".repeat(prefixPad)).append(line.leadingComma);
            }
            if (!body.isEmpty()) {
                sb.append(' ');
            }
        } else {
            int extraBodyIndent = line.foreachIndentLevel * indentWidth;
            sb.append(" ".repeat(riverWidth + 1 + extraBodyIndent));
        }
        int bodyStart = sb.length();
        sb.append(body);
        return bodyStart;
    }

    private static String buildVisualIndent(int targetVisualCol, ScopeState scope, ResolvedFormatConfig config) {
        if (targetVisualCol <= 0) {
            return "";
        }
        if (!config.isUseTabs()) {
            return " ".repeat(targetVisualCol);
        }
        int tabWidth = Math.max(1, config.indentDisplayWidth());
        int maxTabs;
        if (scope.kind == ScopeKind.ROOT) {
            maxTabs = targetVisualCol / tabWidth;
        } else if (config.getParenOpenAlignment() == ParenOpenAlignment.LINE_START_INDENT) {
            maxTabs = scope.resolvedLeadingTabCount + Math.max(0, (targetVisualCol - scope.resolvedBaseVisualCol) / tabWidth);
        } else {
            maxTabs = scope.resolvedLeadingTabCount;
        }
        return buildVisualIndentWithTabLimit(targetVisualCol, maxTabs, config);
    }

    private static String buildVisualIndentWithTabLimit(int targetVisualCol, int maxTabs, ResolvedFormatConfig config) {
        if (targetVisualCol <= 0) {
            return "";
        }
        if (!config.isUseTabs()) {
            return " ".repeat(targetVisualCol);
        }
        int tabWidth = Math.max(1, config.indentDisplayWidth());
        int tabs = Math.max(0, Math.min(maxTabs, targetVisualCol / tabWidth));
        int spaces = Math.max(0, targetVisualCol - tabs * tabWidth);
        return "\t".repeat(tabs) + " ".repeat(spaces);
    }

    private static int countLeadingTabs(String text) {
        int count = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\t') {
                count++;
            } else {
                break;
            }
        }
        return count;
    }

    private static int firstNonWhitespaceVisualCol(String text, int tabWidth) {
        int col = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\t') {
                col += tabWidth;
            } else if (Character.isWhitespace(c)) {
                col++;
            } else {
                break;
            }
        }
        return col;
    }

    private static int visualColumnAtCharIndex(String text, int charEndExclusive, int tabWidth) {
        int col = 0;
        int limit = Math.min(charEndExclusive, text.length());
        for (int i = 0; i < limit; i++) {
            if (text.charAt(i) == '\t') {
                col += tabWidth;
            } else {
                col++;
            }
        }
        return col;
    }

    private static int findTokenCharOffsetInBody(List<RenderedToken> tokens, String alignedBody, int targetIdx) {
        if (targetIdx < 0 || targetIdx >= tokens.size()) {
            return -1;
        }
        int pos = 0;
        for (int i = 0; i <= targetIdx; i++) {
            String tokText = tokens.get(i).text;
            int found = alignedBody.indexOf(tokText, pos);
            if (found < 0) {
                return -1;
            }
            if (i == targetIdx) {
                return found;
            }
            pos = found + tokText.length();
        }
        return -1;
    }

    private static boolean hasAnyMultiColumnSelectLine(List<LogicalLine> lines, List<Integer> groupIndices) {
        for (int lineIdx : groupIndices) {
            List<RenderedToken> tokens = lines.get(lineIdx).bodyTokens;
            int depth = lines.get(lineIdx).initialParenDepth;
            boolean sawTopComma = false;
            for (RenderedToken t : tokens) {
                if (t.type == SqlTokenType.LINE_COMMENT || t.type == SqlTokenType.BLOCK_COMMENT) {
                    continue;
                }
                if (sawTopComma) {
                    return true;
                }
                if (t.type == SqlTokenType.LPAREN) {
                    depth++;
                } else if (t.type == SqlTokenType.RPAREN && depth > 0) {
                    depth--;
                } else if (depth == 0 && t.type == SqlTokenType.COMMA) {
                    sawTopComma = true;
                }
            }
        }
        return false;
    }

    private static void applyAliasAlignment(List<LogicalLine> lines, List<String> bodyStrings) {
        int i = 0;
        while (i < lines.size()) {
            LogicalLine current = lines.get(i);
            if (current.kind == LineKind.DYNAMIC_TAG || current.kind == LineKind.BLOCK_MARKER || current.clause != ClauseKind.SELECT) {
                i++;
                continue;
            }
            int scopeId = current.scopeId;
            List<Integer> groupIndices = new ArrayList<>();
            int scan = i;
            while (scan < lines.size()) {
                LogicalLine l = lines.get(scan);
                if (l.kind == LineKind.DYNAMIC_TAG || l.kind == LineKind.BLOCK_MARKER) {
                    scan++;
                    continue;
                }
                if (l.scopeId == scopeId) {
                    if (l.clause != ClauseKind.SELECT) {
                        break;
                    }
                    if (!groupIndices.isEmpty() && l.kind == LineKind.NORMAL && l.leadingKeyword != null) {
                        break;
                    }
                    groupIndices.add(scan);
                } else if (!isDescendantScope(l.scope, scopeId)) {
                    break;
                }
                scan++;
            }
            i = Math.max(i + 1, scan);
            if (groupIndices.size() < 2 || hasAnyMultiColumnSelectLine(lines, groupIndices)) {
                continue;
            }
            // Find max expression length before " AS " in groupIndices
            int maxLeft = 0;
            int[] splitPositions = new int[groupIndices.size()];
            for (int g = 0; g < groupIndices.size(); g++) {
                int lineIdx = groupIndices.get(g);
                String body = bodyStrings.get(lineIdx);
                int idx = findTopLevelAsIndex(lines.get(lineIdx).bodyTokens, body);
                splitPositions[g] = idx;
                if (idx > 0) {
                    maxLeft = Math.max(maxLeft, idx);
                }
            }
            if (maxLeft == 0) {
                continue;
            }
            for (int g = 0; g < groupIndices.size(); g++) {
                int idx = splitPositions[g];
                if (idx > 0 && idx < maxLeft) {
                    int lineIdx = groupIndices.get(g);
                    String body = bodyStrings.get(lineIdx);
                    String left = body.substring(0, idx);
                    String right = body.substring(idx);
                    bodyStrings.set(lineIdx, left + " ".repeat(maxLeft - idx) + right);
                }
            }
        }
    }

    private static boolean isDescendantScope(ScopeState scope, int ancestorScopeId) {
        ScopeState cur = scope;
        while (cur != null) {
            if (cur.id == ancestorScopeId) {
                return true;
            }
            cur = cur.parentScope;
        }
        return false;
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
                || current.kind == LineKind.DYNAMIC_TAG
                || (clause != ClauseKind.SET && clause != ClauseKind.WHERE && clause != ClauseKind.ON && clause != ClauseKind.HAVING)) {
                i++;
                continue;
            }
            int scopeId = current.scopeId;
            List<Integer> groupIndices = new ArrayList<>();
            int scan = i;
            while (scan < lines.size()) {
                LogicalLine l = lines.get(scan);
                if (l.kind == LineKind.BLOCK_MARKER || l.kind == LineKind.DYNAMIC_TAG) {
                    scan++;
                    continue;
                }
                if (l.scopeId == scopeId) {
                    if (l.clause != clause) {
                        break;
                    }
                    if (!groupIndices.isEmpty() && l.kind == LineKind.NORMAL && l.leadingKeyword != null) {
                        break;
                    }
                    groupIndices.add(scan);
                } else if (!isDescendantScope(l.scope, scopeId)) {
                    break;
                }
                scan++;
            }
            i = Math.max(i + 1, scan);
            if (groupIndices.size() < 2) {
                continue;
            }
            int maxLeft = 0;
            int[] opOffsets = new int[groupIndices.size()];
            for (int g = 0; g < groupIndices.size(); g++) {
                int lineIdx = groupIndices.get(g);
                int opIdx = findAlignableOperatorCharIndex(lines.get(lineIdx).bodyTokens);
                opOffsets[g] = opIdx;
                if (opIdx > 0) {
                    maxLeft = Math.max(maxLeft, opIdx);
                }
            }
            if (maxLeft == 0) {
                continue;
            }
            for (int g = 0; g < groupIndices.size(); g++) {
                int opIdx = opOffsets[g];
                if (opIdx > 0 && opIdx < maxLeft) {
                    int lineIdx = groupIndices.get(g);
                    String body = bodyStrings.get(lineIdx);
                    if (opIdx <= body.length()) {
                        String left = body.substring(0, opIdx);
                        String right = body.substring(opIdx);
                        bodyStrings.set(lineIdx, left + " ".repeat(maxLeft - opIdx) + right);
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
            if (depth == 0 && t.type == SqlTokenType.OPERATOR
                && (ALIGNABLE_COMPARATORS.contains(t.text) || t.text.startsWith(SqlLexer.OP_MARKER_PREFIX))) {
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
