package com.baomidou.plugin.idea.mybatisx.sqlconvert.completion;

import com.baomidou.plugin.idea.mybatisx.format.dialect.BuiltInDialects;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlDialect;
import com.baomidou.plugin.idea.mybatisx.format.mybatis.MybatisXmlNode;
import com.baomidou.plugin.idea.mybatisx.format.mybatis.MybatisXmlScanner;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.SqlCompletionContext.CteDef;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.SqlCompletionContext.TableRef;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure-Java helper that normalizes a MyBatis Mapper XML statement body into plain SQL while
 * mapping the caret offset accurately (including {@code <if>}, {@code <where>}, {@code <set>},
 * {@code <trim>}, {@code <foreach>}, {@code <choose>}, {@code <![CDATA[...]]>}, XML entities,
 * and {@code <include refid="..."/>} expansion).
 * <p>
 * Provides both:
 * <ul>
 *   <li>Caret SQL extraction for {@link SqlCompletionContextAnalyzer} (XML table/column completion)</li>
 *   <li>Symbol resolution at caret for table/column navigation (DataGrip Database tool window jump)</li>
 * </ul>
 * Contains zero IntelliJ Platform or {@code com.intellij.database.*} dependencies.
 */
public final class MapperXmlSqlContextHelper {

    private static final int MAX_INCLUDE_DEPTH = 8;
    private static final Pattern XML_ATTR_PATTERN = Pattern.compile("([a-zA-Z_][\\w:-]*)\\s*=\\s*(\"([^\"]*)\"|'([^']*)')");
    private static final Pattern XML_ENTITY_PATTERN = Pattern.compile("&(?:#(\\d+)|#x([0-9a-fA-F]+)|([a-zA-Z][\\w.-]*));");
    private static final Set<String> TABLE_INTRO_KEYWORDS = Set.of("FROM", "JOIN", "STRAIGHT_JOIN", "INTO", "UPDATE", "USING");
    private static final Set<String> SQL_KEYWORDS_SKIP_GOTO = Set.of(
        "SELECT", "DISTINCT", "ALL", "FROM", "WHERE", "AND", "OR", "NOT", "AS", "ON", "USING",
        "JOIN", "INNER", "LEFT", "RIGHT", "FULL", "CROSS", "OUTER", "NATURAL", "STRAIGHT_JOIN",
        "GROUP", "ORDER", "BY", "HAVING", "LIMIT", "OFFSET", "FETCH", "ASC", "DESC", "NULLS",
        "FIRST", "LAST", "UNION", "INTERSECT", "EXCEPT", "MINUS", "INSERT", "INTO", "VALUES",
        "VALUE", "UPDATE", "SET", "DELETE", "REPLACE", "MERGE", "CASE", "WHEN", "THEN", "ELSE",
        "END", "IN", "IS", "NULL", "TRUE", "FALSE", "LIKE", "ILIKE", "BETWEEN", "EXISTS", "WITH",
        "RECURSIVE", "FOR", "CAST", "CONVERT", "INTERVAL", "OVER", "PARTITION", "WINDOW", "ROW",
        "ROWS", "RANGE", "UNBOUNDED", "PRECEDING", "FOLLOWING", "CURRENT", "DUAL"
    );

    public record NormalizedSql(@NotNull String sql, int caretOffset, boolean caretInSqlText) {
    }

    public enum TargetKind {
        TABLE,
        QUALIFIED_COLUMN,
        UNQUALIFIED_COLUMN
    }

    public record CaretDbTarget(@NotNull TargetKind kind,
                                @Nullable String explicitSchema,
                                @Nullable String tableName,
                                @Nullable String columnName,
                                @NotNull List<TableRef> candidateTables) {
    }

    private MapperXmlSqlContextHelper() {
    }

    /**
     * Normalizes {@code xmlBody} into plain SQL while tracking {@code bodyCaretOffset} back to the
     * resulting SQL buffer. Returns {@code caretInSqlText = false} when the caret sits inside an
     * XML tag header/attribute or XML comment.
     */
    public static @NotNull NormalizedSql normalize(@NotNull String xmlBody,
                                                   int bodyCaretOffset,
                                                   @Nullable Function<String, String> includeResolver) {
        int clampedCaret = Math.max(0, Math.min(bodyCaretOffset, xmlBody.length()));
        if (xmlBody.isEmpty()) {
            return new NormalizedSql("", 0, true);
        }
        MybatisXmlScanner.ScanResult scan = new MybatisXmlScanner().scanSqlFragment(xmlBody);
        if (!scan.isValid()) {
            boolean inSql = !isInsideUnclosedXmlMarkup(xmlBody, clampedCaret);
            return new NormalizedSql(xmlBody, clampedCaret, inSql);
        }
        BuildState state = new BuildState(clampedCaret, includeResolver, true);
        walkNodes(scan.getNodes(), state);
        int finalCaret = state.mappedCaret >= 0 ? state.mappedCaret : state.out.length();
        finalCaret = Math.max(0, Math.min(finalCaret, state.out.length()));
        boolean inSql = state.caretInSqlText && !isInsideUnclosedXmlMarkup(xmlBody, clampedCaret);
        return new NormalizedSql(state.out.toString(), finalCaret, inSql);
    }

    private static boolean isInsideUnclosedXmlMarkup(@NotNull String xmlBody, int caret) {
        int i = 0;
        while (i < caret) {
            if (xmlBody.charAt(i) != '<') {
                i++;
                continue;
            }
            if (xmlBody.startsWith("<![CDATA[", i)) {
                int close = xmlBody.indexOf("]]>", i + 9);
                if (close < 0 || caret <= close + 3) {
                    return caret < i + 9 || (close >= 0 && caret > close);
                }
                i = close + 3;
                continue;
            }
            if (xmlBody.startsWith("<!--", i)) {
                int close = xmlBody.indexOf("-->", i + 4);
                if (close < 0 || caret < close + 3) {
                    return true;
                }
                i = close + 3;
                continue;
            }
            if (i + 1 == caret) {
                return true;
            }
            char next = xmlBody.charAt(i + 1);
            if (!(next == '/' || next == '?' || next == '!' || Character.isLetter(next) || next == '_')) {
                i++;
                continue;
            }
            char quote = 0;
            int j = i + 2;
            while (j < caret) {
                char ch = xmlBody.charAt(j);
                if (quote != 0) {
                    if (ch == quote) {
                        quote = 0;
                    }
                } else if (ch == '"' || ch == '\'') {
                    quote = ch;
                } else if (ch == '>') {
                    break;
                }
                j++;
            }
            if (j >= caret) {
                return true;
            }
            i = j + 1;
        }
        return false;
    }

    /**
     * Resolves whether the caret in {@code normalized} sits on a SQL table or column identifier
     * (skipping keywords, literals, comments, {@code #{...}}, {@code ${...}}, and CTEs).
     */
    public static @Nullable CaretDbTarget resolveTargetAtCaret(@NotNull NormalizedSql normalized,
                                                               @Nullable SqlDialect dialect) {
        if (!normalized.caretInSqlText()) {
            return null;
        }
        String sql = normalized.sql();
        if (sql.isEmpty()) {
            return null;
        }
        int caret = Math.max(0, Math.min(normalized.caretOffset(), sql.length()));
        SqlDialect effectiveDialect = dialect != null ? dialect : BuiltInDialects.ansi();

        if (SqlCompletionContextAnalyzer.isInsideLiteralOrCommentOrPlaceholder(sql, caret, effectiveDialect)) {
            return null;
        }

        int[] tokenBounds = findIdentifierBounds(sql, caret);
        if (tokenBounds == null) {
            return null;
        }
        int tokStart = tokenBounds[0];
        int tokEnd = tokenBounds[1];
        String rawToken = sql.substring(tokStart, tokEnd);
        String ident = stripQuotes(rawToken);
        if (ident.isEmpty() || ident.startsWith("#") || ident.startsWith("$")) {
            return null;
        }

        // Check dotted chain segments around this identifier: e.g. [schema, table, col] or [alias, col]
        List<String> leftParts = collectDotPartsLeft(sql, tokStart);
        List<String> rightParts = collectDotPartsRight(sql, tokEnd);
        int partIndex = leftParts.size();
        int totalParts = leftParts.size() + 1 + rightParts.size();

        // Analyze statement context right at the end of this identifier to reuse CTE & tableRef parsing
        SqlCompletionContext ctx = SqlCompletionContextAnalyzer.analyze(sql, tokEnd, effectiveDialect);
        List<TableRef> tableRefs = ctx.tableRefs();
        List<CteDef> cteDefs = ctx.cteDefs();

        // Case 1: Qualified chain (a.b or a.b.c)
        if (totalParts == 3) {
            String first = leftParts.isEmpty() ? ident : leftParts.get(0);
            String second = partIndex == 0 ? rightParts.get(0) : (partIndex == 1 ? ident : leftParts.get(1));
            String third = rightParts.isEmpty() ? ident : rightParts.get(rightParts.size() - 1);
            if (partIndex == 2) {
                return new CaretDbTarget(TargetKind.QUALIFIED_COLUMN, first, second, third, tableRefs);
            }
            if (partIndex == 1) {
                return new CaretDbTarget(TargetKind.TABLE, first, second, null, tableRefs);
            }
            return null; // schema segment itself
        }

        if (totalParts == 2) {
            String first = partIndex == 0 ? ident : leftParts.get(0);
            String second = partIndex == 0 ? rightParts.get(0) : ident;
            if (isTablePosition(sql, partIndex == 0 ? tokStart : findLeftChainStart(sql, tokStart))) {
                if (partIndex == 1) {
                    return new CaretDbTarget(TargetKind.TABLE, first, second, null, tableRefs);
                }
                return null; // schema segment before table
            }
            if (partIndex == 1) {
                // a.b in expression position -> resolve 'a' as alias/table or CTE
                if (matchesCte(cteDefs, first)) {
                    return null;
                }
                TableRef matched = findTableRefByQualifier(tableRefs, first);
                if (matched != null) {
                    if (matchesCte(cteDefs, matched.tableName())) {
                        return null;
                    }
                    return new CaretDbTarget(
                        TargetKind.QUALIFIED_COLUMN,
                        matched.schemaQualifier(),
                        matched.tableName(),
                        second,
                        List.of(matched)
                    );
                }
                // Fallback: 'a' might be the direct table name (e.g. inside <sql> fragment)
                return new CaretDbTarget(TargetKind.QUALIFIED_COLUMN, null, first, second, tableRefs);
            }
            // Clicking on the qualifier 'a' in 'a.b' -> jump to the underlying table
            TableRef matched = findTableRefByQualifier(tableRefs, first);
            if (matched != null && !matchesCte(cteDefs, matched.tableName())) {
                return new CaretDbTarget(
                    TargetKind.TABLE,
                    matched.schemaQualifier(),
                    matched.tableName(),
                    null,
                    List.of(matched)
                );
            }
            return null;
        }

        // Case 2: Unqualified single identifier
        String upper = ident.toUpperCase(Locale.ROOT);
        if (!isQuotedToken(rawToken) && SQL_KEYWORDS_SKIP_GOTO.contains(upper)) {
            return null;
        }
        // Skip function calls like COUNT(x) / COALESCE(a, b)
        if (nextNonWhitespaceChar(sql, tokEnd) == '(') {
            return null;
        }
        if (matchesCte(cteDefs, ident)) {
            return null;
        }
        if (isTablePosition(sql, tokStart)) {
            return new CaretDbTarget(TargetKind.TABLE, null, ident, null, tableRefs);
        }
        // Check if identifier matches a declared table alias -> jump to that table
        for (TableRef ref : tableRefs) {
            if (ref.alias() != null && ref.alias().equalsIgnoreCase(ident)) {
                if (matchesCte(cteDefs, ref.tableName())) {
                    return null;
                }
                return new CaretDbTarget(
                    TargetKind.TABLE,
                    ref.schemaQualifier(),
                    ref.tableName(),
                    null,
                    List.of(ref)
                );
            }
        }
        // Check if identifier matches a table name directly
        for (TableRef ref : tableRefs) {
            if (ref.tableName().equalsIgnoreCase(ident)) {
                if (matchesCte(cteDefs, ref.tableName())) {
                    return null;
                }
                // Ambiguous only if a column has the same name; prefer column if in SELECT/WHERE/SET, table otherwise
                if (!isLikelyColumnClause(sql, tokStart)) {
                    return new CaretDbTarget(
                        TargetKind.TABLE,
                        ref.schemaQualifier(),
                        ref.tableName(),
                        null,
                        List.of(ref)
                    );
                }
            }
        }
        if (tableRefs.isEmpty()) {
            return null;
        }
        // Filter out CTE sources for unqualified column lookup
        List<TableRef> physicalRefs = new ArrayList<>(tableRefs.size());
        for (TableRef ref : tableRefs) {
            if (!matchesCte(cteDefs, ref.tableName())) {
                physicalRefs.add(ref);
            }
        }
        if (physicalRefs.isEmpty()) {
            return null;
        }
        return new CaretDbTarget(TargetKind.UNQUALIFIED_COLUMN, null, null, ident, physicalRefs);
    }

    /**
     * Convenience helper that inspects {@code xmlBody} and returns a column/table target at {@code bodyCaretOffset}.
     */
    public static @Nullable CaretDbTarget resolveTargetInXml(@NotNull String xmlBody,
                                                             int bodyCaretOffset,
                                                             @Nullable SqlDialect dialect,
                                                             @Nullable Function<String, String> includeResolver) {
        NormalizedSql normalized = normalize(xmlBody, bodyCaretOffset, includeResolver);
        return resolveTargetAtCaret(normalized, dialect);
    }

    // -------------------------------------------------------------------------
    // XML Normalization with Caret Mapping
    // -------------------------------------------------------------------------

    private static final class BuildState {
        final StringBuilder out = new StringBuilder();
        final int targetCaret;
        final @Nullable Function<String, String> includeResolver;
        final Set<String> activeIncludes = new HashSet<>();
        int cursor;
        int mappedCaret = -1;
        boolean caretInSqlText = true;
        boolean trackCaret;
        int includeDepth;

        BuildState(int targetCaret, @Nullable Function<String, String> includeResolver, boolean trackCaret) {
            this.targetCaret = targetCaret;
            this.includeResolver = includeResolver;
            this.trackCaret = trackCaret;
        }

        void ensureSpace() {
            if (!out.isEmpty()) {
                char last = out.charAt(out.length() - 1);
                if (!Character.isWhitespace(last)) {
                    out.append(' ');
                }
            }
        }

        void appendRawText(@NotNull String raw, int baseOffset, boolean decodeEntities) {
            int len = raw.length();
            if (!decodeEntities || raw.indexOf('&') < 0) {
                if (trackCaret && mappedCaret < 0 && targetCaret >= baseOffset && targetCaret <= baseOffset + len) {
                    mappedCaret = out.length() + (targetCaret - baseOffset);
                }
                out.append(raw);
                return;
            }
            Matcher matcher = XML_ENTITY_PATTERN.matcher(raw);
            int pos = 0;
            while (matcher.find()) {
                int s = matcher.start();
                int e = matcher.end();
                if (s > pos) {
                    if (trackCaret && mappedCaret < 0 && targetCaret >= baseOffset + pos && targetCaret <= baseOffset + s) {
                        mappedCaret = out.length() + (targetCaret - (baseOffset + pos));
                    }
                    out.append(raw, pos, s);
                }
                String decoded = decodeEntity(matcher);
                if (trackCaret && mappedCaret < 0 && targetCaret >= baseOffset + s && targetCaret <= baseOffset + e) {
                    mappedCaret = out.length() + (targetCaret == baseOffset + e ? decoded.length() : 0);
                }
                out.append(decoded);
                pos = e;
            }
            if (pos < len) {
                if (trackCaret && mappedCaret < 0 && targetCaret >= baseOffset + pos && targetCaret <= baseOffset + len) {
                    mappedCaret = out.length() + (targetCaret - (baseOffset + pos));
                }
                out.append(raw, pos, len);
            }
        }
    }

    private static void walkNodes(@NotNull List<MybatisXmlNode> nodes, @NotNull BuildState state) {
        for (MybatisXmlNode node : nodes) {
            switch (node.getKind()) {
                case TEXT, RAW_OUTSIDE -> {
                    String raw = node.getRawText();
                    state.appendRawText(raw, state.cursor, true);
                    state.cursor += raw.length();
                }
                case CDATA_SECTION -> {
                    String raw = node.getRawText();
                    int innerStart = raw.startsWith("<![CDATA[") ? 9 : 0;
                    int innerEnd = raw.endsWith("]]>") ? raw.length() - 3 : raw.length();
                    if (state.trackCaret && state.mappedCaret < 0
                        && state.targetCaret >= state.cursor && state.targetCaret < state.cursor + innerStart) {
                        state.caretInSqlText = false;
                        state.mappedCaret = state.out.length();
                    }
                    if (innerEnd > innerStart) {
                        state.appendRawText(raw.substring(innerStart, innerEnd), state.cursor + innerStart, false);
                    }
                    if (state.trackCaret && state.mappedCaret < 0
                        && state.targetCaret > state.cursor + innerEnd && state.targetCaret <= state.cursor + raw.length()) {
                        state.caretInSqlText = false;
                        state.mappedCaret = state.out.length();
                    }
                    state.cursor += raw.length();
                }
                case XML_COMMENT -> {
                    String raw = node.getRawText();
                    if (state.trackCaret && state.mappedCaret < 0
                        && state.targetCaret >= state.cursor && state.targetCaret < state.cursor + raw.length()) {
                        state.caretInSqlText = false;
                        state.mappedCaret = state.out.length();
                    }
                    state.ensureSpace();
                    state.cursor += raw.length();
                }
                case DYNAMIC_ELEMENT, STATEMENT_ELEMENT -> handleElement(node, state);
            }
        }
    }

    private static void handleElement(@NotNull MybatisXmlNode node, @NotNull BuildState state) {
        String tag = node.getTagName() == null ? "" : node.getTagName().toLowerCase(Locale.ROOT);
        int openStart = state.cursor;
        String openTag = node.getOpenTag();
        int openEnd = openStart + openTag.length();
        if (state.trackCaret && state.mappedCaret < 0
            && state.targetCaret >= openStart && state.targetCaret < openEnd) {
            state.caretInSqlText = false;
            state.mappedCaret = state.out.length();
        }
        state.cursor = openEnd;

        if ("include".equals(tag)) {
            int tagEnd = node.isSelfClosing() ? openEnd : openEnd + subtreeLengthWithoutOpen(node);
            if (!node.isSelfClosing()) {
                state.cursor = tagEnd;
            }
            if (state.trackCaret && state.mappedCaret < 0
                && state.targetCaret >= openEnd && state.targetCaret < tagEnd) {
                state.caretInSqlText = false;
                state.mappedCaret = state.out.length();
            }
            String refid = readXmlAttribute(openTag, "refid");
            if (state.includeResolver != null && refid != null && !refid.isBlank()
                && state.includeDepth < MAX_INCLUDE_DEPTH) {
                String key = refid.trim();
                if (state.activeIncludes.add(key)) {
                    try {
                        String fragment = state.includeResolver.apply(key);
                        if (fragment != null && !fragment.isBlank()) {
                            MybatisXmlScanner.ScanResult fragScan = new MybatisXmlScanner().scanSqlFragment(fragment);
                            if (fragScan.isValid()) {
                                state.ensureSpace();
                                int savedCursor = state.cursor;
                                boolean savedTrack = state.trackCaret;
                                state.cursor = 0;
                                state.trackCaret = false;
                                state.includeDepth++;
                                try {
                                    walkNodes(fragScan.getNodes(), state);
                                } finally {
                                    state.includeDepth--;
                                    state.trackCaret = savedTrack;
                                    state.cursor = savedCursor;
                                }
                                state.ensureSpace();
                            }
                        }
                    } finally {
                        state.activeIncludes.remove(key);
                    }
                }
            } else {
                state.ensureSpace();
            }
            return;
        }

        if ("bind".equals(tag) || "selectkey".equals(tag)) {
            int endOffset = openEnd + subtreeLengthWithoutOpen(node);
            if (state.trackCaret && state.mappedCaret < 0
                && state.targetCaret >= openStart && state.targetCaret < endOffset) {
                state.caretInSqlText = false;
                state.mappedCaret = state.out.length();
            }
            state.ensureSpace();
            state.cursor = endOffset;
            return;
        }

        if (node.isSelfClosing()) {
            state.ensureSpace();
            return;
        }

        switch (tag) {
            case "where" -> {
                state.ensureSpace();
                state.out.append("WHERE ");
                walkNodes(node.getChildren(), state);
                state.ensureSpace();
            }
            case "set" -> {
                state.ensureSpace();
                state.out.append("SET ");
                walkNodes(node.getChildren(), state);
                state.ensureSpace();
            }
            case "trim" -> {
                String prefix = readXmlAttribute(openTag, "prefix");
                String suffix = readXmlAttribute(openTag, "suffix");
                state.ensureSpace();
                if (prefix != null && !prefix.isEmpty()) {
                    state.out.append(prefix).append(' ');
                }
                walkNodes(node.getChildren(), state);
                if (suffix != null && !suffix.isEmpty()) {
                    state.ensureSpace();
                    state.out.append(suffix);
                }
                state.ensureSpace();
            }
            case "foreach" -> {
                String open = readXmlAttribute(openTag, "open");
                String close = readXmlAttribute(openTag, "close");
                state.ensureSpace();
                if (open != null && !open.isEmpty()) {
                    state.out.append(open);
                }
                walkNodes(node.getChildren(), state);
                if (close != null && !close.isEmpty()) {
                    state.out.append(close);
                }
                state.ensureSpace();
            }
            default -> {
                state.ensureSpace();
                walkNodes(node.getChildren(), state);
                state.ensureSpace();
            }
        }
        String closeTag = node.getCloseTag();
        if (closeTag != null) {
            int closeStart = state.cursor;
            int closeEnd = closeStart + closeTag.length();
            if (state.trackCaret && state.mappedCaret < 0
                && state.targetCaret >= closeStart && state.targetCaret < closeEnd) {
                state.caretInSqlText = false;
                state.mappedCaret = state.out.length();
            }
            state.cursor = closeEnd;
        }
    }

    private static int subtreeLengthWithoutOpen(@NotNull MybatisXmlNode node) {
        int sum = node.getCloseTag() == null ? 0 : node.getCloseTag().length();
        for (MybatisXmlNode child : node.getChildren()) {
            sum += totalNodeLength(child);
        }
        return sum;
    }

    private static int totalNodeLength(@NotNull MybatisXmlNode node) {
        return switch (node.getKind()) {
            case TEXT, RAW_OUTSIDE, CDATA_SECTION, XML_COMMENT -> node.getRawText().length();
            case DYNAMIC_ELEMENT, STATEMENT_ELEMENT -> node.getOpenTag().length() + subtreeLengthWithoutOpen(node);
        };
    }

    private static @Nullable String readXmlAttribute(@NotNull String openTag, @NotNull String attrName) {
        Matcher m = XML_ATTR_PATTERN.matcher(openTag);
        while (m.find()) {
            if (attrName.equalsIgnoreCase(m.group(1))) {
                String dq = m.group(3);
                return dq != null ? dq : m.group(4);
            }
        }
        return null;
    }

    private static @NotNull String decodeEntity(@NotNull Matcher matcher) {
        String dec = matcher.group(1);
        if (dec != null) {
            try {
                return new String(Character.toChars(Integer.parseInt(dec)));
            } catch (IllegalArgumentException ignored) {
                return matcher.group();
            }
        }
        String hex = matcher.group(2);
        if (hex != null) {
            try {
                return new String(Character.toChars(Integer.parseInt(hex, 16)));
            } catch (IllegalArgumentException ignored) {
                return matcher.group();
            }
        }
        String name = matcher.group(3);
        if (name == null) {
            return matcher.group();
        }
        return switch (name.toLowerCase(Locale.ROOT)) {
            case "lt" -> "<";
            case "gt" -> ">";
            case "amp" -> "&";
            case "quot" -> "\"";
            case "apos" -> "'";
            default -> matcher.group();
        };
    }

    // -------------------------------------------------------------------------
    // Caret Identifier & Clause Helpers
    // -------------------------------------------------------------------------

    private static @Nullable int[] findIdentifierBounds(@NotNull String sql, int caret) {
        int len = sql.length();
        int probe = caret;
        if (probe >= len || !isIdentChar(sql.charAt(probe))) {
            if (probe > 0 && isIdentChar(sql.charAt(probe - 1))) {
                probe = probe - 1;
            } else {
                return null;
            }
        }
        int start = probe;
        while (start > 0 && isIdentChar(sql.charAt(start - 1))) {
            start--;
        }
        int end = probe + 1;
        while (end < len && isIdentChar(sql.charAt(end))) {
            end++;
        }
        // Include surrounding quote delimiters if present
        if (start > 0 && end < len) {
            char before = sql.charAt(start - 1);
            char after = sql.charAt(end);
            if ((before == '`' && after == '`')
                || (before == '"' && after == '"')
                || (before == '[' && after == ']')) {
                return new int[]{start - 1, end + 1};
            }
        }
        return new int[]{start, end};
    }

    private static @NotNull List<String> collectDotPartsLeft(@NotNull String sql, int tokStart) {
        List<String> reversed = new ArrayList<>();
        int pos = tokStart;
        while (reversed.size() < 2) {
            int i = pos - 1;
            while (i >= 0 && Character.isWhitespace(sql.charAt(i))) {
                i--;
            }
            if (i < 0 || sql.charAt(i) != '.') {
                break;
            }
            i--;
            while (i >= 0 && Character.isWhitespace(sql.charAt(i))) {
                i--;
            }
            if (i < 0) {
                break;
            }
            int[] prevBounds = findIdentifierBounds(sql, i);
            if (prevBounds == null) {
                break;
            }
            reversed.add(stripQuotes(sql.substring(prevBounds[0], prevBounds[1])));
            pos = prevBounds[0];
        }
        List<String> ordered = new ArrayList<>(reversed.size());
        for (int i = reversed.size() - 1; i >= 0; i--) {
            ordered.add(reversed.get(i));
        }
        return ordered;
    }

    private static @NotNull List<String> collectDotPartsRight(@NotNull String sql, int tokEnd) {
        List<String> parts = new ArrayList<>();
        int len = sql.length();
        int pos = tokEnd;
        while (parts.size() < 2) {
            int i = pos;
            while (i < len && Character.isWhitespace(sql.charAt(i))) {
                i++;
            }
            if (i >= len || sql.charAt(i) != '.') {
                break;
            }
            i++;
            while (i < len && Character.isWhitespace(sql.charAt(i))) {
                i++;
            }
            if (i >= len) {
                break;
            }
            int[] nextBounds = findIdentifierBounds(sql, i);
            if (nextBounds == null) {
                break;
            }
            parts.add(stripQuotes(sql.substring(nextBounds[0], nextBounds[1])));
            pos = nextBounds[1];
        }
        return parts;
    }

    private static int findLeftChainStart(@NotNull String sql, int tokStart) {
        int pos = tokStart;
        while (true) {
            int i = pos - 1;
            while (i >= 0 && Character.isWhitespace(sql.charAt(i))) {
                i--;
            }
            if (i < 0 || sql.charAt(i) != '.') {
                return pos;
            }
            i--;
            while (i >= 0 && Character.isWhitespace(sql.charAt(i))) {
                i--;
            }
            if (i < 0) {
                return pos;
            }
            int[] prevBounds = findIdentifierBounds(sql, i);
            if (prevBounds == null) {
                return pos;
            }
            pos = prevBounds[0];
        }
    }

    private static boolean isTablePosition(@NotNull String sql, int chainStart) {
        String prev = previousWord(sql, chainStart);
        return prev != null && TABLE_INTRO_KEYWORDS.contains(prev.toUpperCase(Locale.ROOT));
    }

    private static boolean isLikelyColumnClause(@NotNull String sql, int offset) {
        int i = offset - 1;
        while (i >= 0) {
            while (i >= 0 && !Character.isLetterOrDigit(sql.charAt(i)) && sql.charAt(i) != '_') {
                i--;
            }
            if (i < 0) {
                return false;
            }
            int end = i + 1;
            while (i >= 0 && (Character.isLetterOrDigit(sql.charAt(i)) || sql.charAt(i) == '_')) {
                i--;
            }
            String w = sql.substring(i + 1, end).toUpperCase(Locale.ROOT);
            switch (w) {
                case "SELECT", "WHERE", "ON", "SET", "HAVING", "ORDER", "GROUP", "BY", "AND", "OR" -> {
                    return true;
                }
                case "FROM", "JOIN", "STRAIGHT_JOIN", "INTO", "UPDATE", "USING" -> {
                    return false;
                }
                default -> {
                }
            }
        }
        return false;
    }

    private static @Nullable String previousWord(@NotNull String sql, int offset) {
        int i = offset - 1;
        while (i >= 0 && Character.isWhitespace(sql.charAt(i))) {
            i--;
        }
        if (i < 0 || !isIdentChar(sql.charAt(i))) {
            return null;
        }
        int end = i + 1;
        while (i >= 0 && isIdentChar(sql.charAt(i))) {
            i--;
        }
        return sql.substring(i + 1, end);
    }

    private static char nextNonWhitespaceChar(@NotNull String sql, int offset) {
        for (int i = offset; i < sql.length(); i++) {
            char c = sql.charAt(i);
            if (!Character.isWhitespace(c)) {
                return c;
            }
        }
        return 0;
    }

    private static boolean isIdentChar(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '$';
    }

    private static boolean isQuotedToken(@NotNull String raw) {
        if (raw.length() < 2) {
            return false;
        }
        char first = raw.charAt(0);
        char last = raw.charAt(raw.length() - 1);
        return (first == '`' && last == '`')
            || (first == '"' && last == '"')
            || (first == '[' && last == ']');
    }

    private static @NotNull String stripQuotes(@NotNull String raw) {
        if (isQuotedToken(raw)) {
            return raw.substring(1, raw.length() - 1);
        }
        return raw;
    }

    private static boolean matchesCte(@NotNull List<CteDef> cteDefs, @NotNull String name) {
        for (CteDef cte : cteDefs) {
            if (cte.matchesName(name)) {
                return true;
            }
        }
        return false;
    }

    private static @Nullable TableRef findTableRefByQualifier(@NotNull List<TableRef> tableRefs, @NotNull String qualifier) {
        for (TableRef ref : tableRefs) {
            if (ref.matchesQualifier(qualifier)) {
                return ref;
            }
        }
        return null;
    }
}
