package com.baomidou.plugin.idea.mybatisx.dateparam;

import com.baomidou.plugin.idea.mybatisx.format.dialect.BuiltInDialects;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlDialect;
import com.baomidou.plugin.idea.mybatisx.format.lexer.SqlLexer;
import com.baomidou.plugin.idea.mybatisx.format.lexer.SqlLexer.TokenSpan;
import com.baomidou.plugin.idea.mybatisx.format.lexer.SqlTokenType;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.SqlCompletionContext;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.SqlCompletionContext.TableRef;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.SqlCompletionContextAnalyzer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Pure-Java analyzer that inspects normalized SQL text around a {@code #{...}} placeholder
 * to determine the comparison operator ({@code >=}, {@code <=}, {@code BETWEEN}, {@code =}, etc.),
 * the target column reference ({@code l.operate_time}), and the candidate/resolved source table(s).
 */
public final class DateParamContextAnalyzer {

    public enum ComparisonOp {
        EQ("="),
        NEQ("<>"),
        GT(">"),
        GTE(">="),
        LT("<"),
        LTE("<="),
        BETWEEN_START("BETWEEN ... AND"),
        BETWEEN_END("BETWEEN ... AND"),
        IN("IN"),
        SET_ASSIGN("="),
        UNKNOWN("=");

        private final String sqlSymbol;

        ComparisonOp(@NotNull String sqlSymbol) {
            this.sqlSymbol = sqlSymbol;
        }

        public @NotNull String sqlSymbol() {
            return sqlSymbol;
        }

        public boolean isUpperBoundExclusiveOrInclusive() {
            return this == LTE || this == LT || this == BETWEEN_END;
        }

        public boolean isRangeOrEquality() {
            return this == EQ || this == NEQ || this == GT || this == GTE
                || this == LT || this == LTE || this == BETWEEN_START || this == BETWEEN_END;
        }

        public @NotNull ComparisonOp flip() {
            return switch (this) {
                case GT -> LT;
                case GTE -> LTE;
                case LT -> GT;
                case LTE -> GTE;
                default -> this;
            };
        }
    }

    public record ColumnBindingContext(
        @NotNull ComparisonOp operator,
        @Nullable String columnQualifier,
        @Nullable String columnName,
        @Nullable String columnDisplayExpr,
        @Nullable TableRef resolvedTable,
        @NotNull List<TableRef> candidateTables
    ) {
        public static @NotNull ColumnBindingContext empty() {
            return new ColumnBindingContext(ComparisonOp.UNKNOWN, null, null, null, null, List.of());
        }

        public boolean hasColumn() {
            return columnName != null && !columnName.isBlank();
        }
    }

    private record SigTok(SqlTokenType type, int start, int end, String raw, String upper) {
        boolean isIdentLike() {
            return type == SqlTokenType.IDENTIFIER
                || type == SqlTokenType.QUOTED_IDENTIFIER
                || type == SqlTokenType.KEYWORD
                || type == SqlTokenType.FUNCTION
                || type == SqlTokenType.DATA_TYPE;
        }

        boolean isDot() {
            return type == SqlTokenType.DOT || ".".equals(raw);
        }

        boolean isPlaceholder() {
            return type == SqlTokenType.MYBATIS_PLACEHOLDER
                || raw.startsWith("#{")
                || raw.startsWith("${");
        }
    }

    private static final SqlLexer LEXER = new SqlLexer();

    private record ColumnRef(
        @Nullable String schemaQualifier,
        @Nullable String qualifier,
        @NotNull String columnName,
        @NotNull String displayExpr
    ) {
    }

    private DateParamContextAnalyzer() {
    }

    /**
     * Analyzes the normalized SQL around {@code placeholderStartOffset} (start of {@code #{...}}).
     */
    public static @NotNull ColumnBindingContext analyze(@Nullable String normalizedSql,
                                                        int placeholderStartOffset,
                                                        @Nullable SqlDialect dialect) {
        if (normalizedSql == null || normalizedSql.isEmpty()) {
            return ColumnBindingContext.empty();
        }
        int clampedOffset = Math.max(0, Math.min(placeholderStartOffset, normalizedSql.length()));
        SqlDialect effectiveDialect = dialect != null ? dialect : BuiltInDialects.ansi();

        List<SigTok> tokens = tokenizeSignificant(normalizedSql, effectiveDialect);
        if (tokens.isEmpty()) {
            return ColumnBindingContext.empty();
        }
        int paramIdx = findPlaceholderTokenIndex(tokens, clampedOffset);
        if (paramIdx < 0) {
            return ColumnBindingContext.empty();
        }

        SqlCompletionContext completionCtx = SqlCompletionContextAnalyzer.analyze(
            normalizedSql, clampedOffset, effectiveDialect
        );
        List<TableRef> tableRefs = completionCtx.tableRefs();

        // Pattern 1: col <op> #{param}  OR  SET col = #{param}
        ComparisonOp leftOp = parseOperatorBefore(tokens, paramIdx);
        if (leftOp != null) {
            int opStartIdx = findOperatorStartBefore(tokens, paramIdx);
            ColumnRef col = readColumnRefLeft(tokens, opStartIdx - 1);
            if (col != null) {
                ComparisonOp effectiveOp = (leftOp == ComparisonOp.EQ && completionCtx.inSetClause())
                    ? ComparisonOp.SET_ASSIGN
                    : leftOp;
                return buildResult(effectiveOp, col, tableRefs);
            }
        }

        // Pattern 2: col BETWEEN #{start} AND #{end}
        if (paramIdx >= 2 && "BETWEEN".equals(tokens.get(paramIdx - 1).upper())) {
            ColumnRef col = readColumnRefLeft(tokens, paramIdx - 2);
            if (col != null) {
                return buildResult(ComparisonOp.BETWEEN_START, col, tableRefs);
            }
        }
        if (paramIdx >= 4 && "AND".equals(tokens.get(paramIdx - 1).upper())) {
            // Walk back over the BETWEEN lower-bound expression (typically 1 token like #{start} or literal)
            int betweenIdx = findBetweenBeforeAnd(tokens, paramIdx - 1);
            if (betweenIdx >= 1) {
                ColumnRef col = readColumnRefLeft(tokens, betweenIdx - 1);
                if (col != null) {
                    return buildResult(ComparisonOp.BETWEEN_END, col, tableRefs);
                }
            }
        }

        // Pattern 3: col IN (#{p1}, #{p2}, ...)
        int inParenIdx = findEnclosingInOpenParen(tokens, paramIdx);
        if (inParenIdx >= 2 && "IN".equals(tokens.get(inParenIdx - 1).upper())) {
            int beforeIn = inParenIdx - 2;
            if (beforeIn >= 0 && "NOT".equals(tokens.get(beforeIn).upper())) {
                beforeIn--;
            }
            ColumnRef col = readColumnRefLeft(tokens, beforeIn);
            if (col != null) {
                return buildResult(ComparisonOp.IN, col, tableRefs);
            }
        }

        // Pattern 4: Reversed comparison: #{param} <op> col
        ComparisonOp rightOp = parseOperatorAfter(tokens, paramIdx);
        if (rightOp != null) {
            int opEndIdx = findOperatorEndAfter(tokens, paramIdx);
            ColumnRef col = readColumnRefRight(tokens, opEndIdx + 1);
            if (col != null) {
                return buildResult(rightOp.flip(), col, tableRefs);
            }
        }

        return new ColumnBindingContext(ComparisonOp.UNKNOWN, null, null, null, null, tableRefs);
    }

    private static @NotNull ColumnBindingContext buildResult(@NotNull ComparisonOp op,
                                                             @NotNull ColumnRef col,
                                                             @NotNull List<TableRef> tableRefs) {
        TableRef resolved = null;
        if (col.qualifier() != null) {
            for (TableRef ref : tableRefs) {
                if (ref.matchesQualifier(col.qualifier())) {
                    resolved = ref;
                    break;
                }
            }
            if (resolved == null && col.schemaQualifier() != null) {
                resolved = new TableRef(col.schemaQualifier(), col.qualifier(), null);
            }
        } else if (tableRefs.size() == 1) {
            resolved = tableRefs.get(0);
        }
        return new ColumnBindingContext(
            op,
            col.qualifier(),
            col.columnName(),
            col.displayExpr(),
            resolved,
            tableRefs
        );
    }

    private static @NotNull List<SigTok> tokenizeSignificant(@NotNull String sql, @NotNull SqlDialect dialect) {
        List<TokenSpan> spans = LEXER.tokenizeWithSpans(sql, dialect);
        List<SigTok> out = new ArrayList<>(spans.size());
        for (TokenSpan span : spans) {
            SqlTokenType t = span.type();
            if (t == null || t == SqlTokenType.LINE_COMMENT || t == SqlTokenType.BLOCK_COMMENT) {
                continue;
            }
            String raw = sql.substring(span.start(), span.end());
            out.add(new SigTok(t, span.start(), span.end(), raw, raw.toUpperCase(Locale.ROOT)));
        }
        return out;
    }

    private static int findPlaceholderTokenIndex(@NotNull List<SigTok> tokens, int offset) {
        int best = -1;
        int bestDist = Integer.MAX_VALUE;
        for (int i = 0; i < tokens.size(); i++) {
            SigTok tok = tokens.get(i);
            if (offset >= tok.start() && offset <= tok.end()) {
                return i;
            }
            if (tok.isPlaceholder()) {
                int dist = Math.abs(tok.start() - offset);
                if (dist < bestDist && dist <= 4) {
                    bestDist = dist;
                    best = i;
                }
            }
        }
        return best;
    }

    private static @Nullable ComparisonOp parseOperatorBefore(@NotNull List<SigTok> tokens, int paramIdx) {
        if (paramIdx <= 0) {
            return null;
        }
        String prev = tokens.get(paramIdx - 1).raw();
        if (paramIdx >= 2) {
            String prev2 = tokens.get(paramIdx - 2).raw();
            ComparisonOp combined = mapOperator(prev2 + prev);
            if (combined != null && tokens.get(paramIdx - 2).end() == tokens.get(paramIdx - 1).start()) {
                return combined;
            }
        }
        return mapOperator(prev);
    }

    private static int findOperatorStartBefore(@NotNull List<SigTok> tokens, int paramIdx) {
        if (paramIdx >= 2) {
            String prev2 = tokens.get(paramIdx - 2).raw();
            String prev1 = tokens.get(paramIdx - 1).raw();
            if (mapOperator(prev2 + prev1) != null
                && tokens.get(paramIdx - 2).end() == tokens.get(paramIdx - 1).start()) {
                return paramIdx - 2;
            }
        }
        return paramIdx - 1;
    }

    private static @Nullable ComparisonOp parseOperatorAfter(@NotNull List<SigTok> tokens, int paramIdx) {
        if (paramIdx + 1 >= tokens.size()) {
            return null;
        }
        String next1 = tokens.get(paramIdx + 1).raw();
        if (paramIdx + 2 < tokens.size()) {
            String next2 = tokens.get(paramIdx + 2).raw();
            ComparisonOp combined = mapOperator(next1 + next2);
            if (combined != null && tokens.get(paramIdx + 1).end() == tokens.get(paramIdx + 2).start()) {
                return combined;
            }
        }
        return mapOperator(next1);
    }

    private static int findOperatorEndAfter(@NotNull List<SigTok> tokens, int paramIdx) {
        if (paramIdx + 2 < tokens.size()) {
            String next1 = tokens.get(paramIdx + 1).raw();
            String next2 = tokens.get(paramIdx + 2).raw();
            if (mapOperator(next1 + next2) != null
                && tokens.get(paramIdx + 1).end() == tokens.get(paramIdx + 2).start()) {
                return paramIdx + 2;
            }
        }
        return paramIdx + 1;
    }

    private static @Nullable ComparisonOp mapOperator(@NotNull String op) {
        return switch (op) {
            case "=" -> ComparisonOp.EQ;
            case "!=", "<>" -> ComparisonOp.NEQ;
            case ">" -> ComparisonOp.GT;
            case ">=" -> ComparisonOp.GTE;
            case "<" -> ComparisonOp.LT;
            case "<=" -> ComparisonOp.LTE;
            default -> null;
        };
    }

    private static int findBetweenBeforeAnd(@NotNull List<SigTok> tokens, int andIdx) {
        int depth = 0;
        int limit = Math.max(0, andIdx - 12);
        for (int i = andIdx - 1; i >= limit; i--) {
            String raw = tokens.get(i).raw();
            String upper = tokens.get(i).upper();
            if (")".equals(raw)) {
                depth++;
            } else if ("(".equals(raw)) {
                if (depth == 0) {
                    return -1;
                }
                depth--;
            } else if (depth == 0) {
                if ("BETWEEN".equals(upper)) {
                    return i;
                }
                if ("AND".equals(upper) || "OR".equals(upper) || "WHERE".equals(upper) || "ON".equals(upper)) {
                    return -1;
                }
            }
        }
        return -1;
    }

    private static int findEnclosingInOpenParen(@NotNull List<SigTok> tokens, int paramIdx) {
        int depth = 0;
        int limit = Math.max(0, paramIdx - 32);
        for (int i = paramIdx - 1; i >= limit; i--) {
            String raw = tokens.get(i).raw();
            if (")".equals(raw)) {
                depth++;
            } else if ("(".equals(raw)) {
                if (depth == 0) {
                    return i;
                }
                depth--;
            }
        }
        return -1;
    }

    private static @Nullable ColumnRef readColumnRefLeft(@NotNull List<SigTok> tokens, int idx) {
        if (idx < 0 || idx >= tokens.size()) {
            return null;
        }
        SigTok colTok = tokens.get(idx);
        if (!colTok.isIdentLike() || isClauseBoundaryKeyword(colTok.upper())) {
            return null;
        }
        String colName = stripQuotes(colTok.raw());
        if (colName.isEmpty()) {
            return null;
        }
        if (idx >= 2 && tokens.get(idx - 1).isDot() && tokens.get(idx - 2).isIdentLike()) {
            String qual = stripQuotes(tokens.get(idx - 2).raw());
            if (idx >= 4 && tokens.get(idx - 3).isDot() && tokens.get(idx - 4).isIdentLike()) {
                String schema = stripQuotes(tokens.get(idx - 4).raw());
                return new ColumnRef(schema, qual, colName, schema + "." + qual + "." + colName);
            }
            return new ColumnRef(null, qual, colName, qual + "." + colName);
        }
        return new ColumnRef(null, null, colName, colName);
    }

    private static @Nullable ColumnRef readColumnRefRight(@NotNull List<SigTok> tokens, int idx) {
        if (idx < 0 || idx >= tokens.size()) {
            return null;
        }
        SigTok first = tokens.get(idx);
        if (!first.isIdentLike() || isClauseBoundaryKeyword(first.upper())) {
            return null;
        }
        String firstIdent = stripQuotes(first.raw());
        if (firstIdent.isEmpty()) {
            return null;
        }
        if (idx + 2 < tokens.size() && tokens.get(idx + 1).isDot() && tokens.get(idx + 2).isIdentLike()) {
            String secondIdent = stripQuotes(tokens.get(idx + 2).raw());
            if (idx + 4 < tokens.size() && tokens.get(idx + 3).isDot() && tokens.get(idx + 4).isIdentLike()) {
                String thirdIdent = stripQuotes(tokens.get(idx + 4).raw());
                return new ColumnRef(firstIdent, secondIdent, thirdIdent, firstIdent + "." + secondIdent + "." + thirdIdent);
            }
            return new ColumnRef(null, firstIdent, secondIdent, firstIdent + "." + secondIdent);
        }
        return new ColumnRef(null, null, firstIdent, firstIdent);
    }

    private static boolean isClauseBoundaryKeyword(@NotNull String upper) {
        return switch (upper) {
            case "SELECT", "FROM", "WHERE", "AND", "OR", "NOT", "ON", "SET", "VALUES",
                 "CASE", "WHEN", "THEN", "ELSE", "END", "EXISTS", "IN", "IS", "NULL",
                 "TRUE", "FALSE", "BETWEEN", "LIKE", "HAVING", "GROUP", "ORDER", "BY" -> true;
            default -> false;
        };
    }

    private static @NotNull String stripQuotes(@NotNull String raw) {
        if (raw.length() >= 2) {
            char first = raw.charAt(0);
            char last = raw.charAt(raw.length() - 1);
            if ((first == '`' && last == '`')
                || (first == '"' && last == '"')
                || (first == '[' && last == ']')) {
                return raw.substring(1, raw.length() - 1);
            }
        }
        return raw;
    }
}
