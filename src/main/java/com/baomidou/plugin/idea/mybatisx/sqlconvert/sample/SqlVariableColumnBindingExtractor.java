package com.baomidou.plugin.idea.mybatisx.sqlconvert.sample;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlStatementSource;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Extracts table aliases, JOIN clauses, variable-to-column bindings (e.g. {@code wl.warehouse_area_no = #{areaNo}}),
 * and safe static predicates (e.g. {@code tp.deleted = 0}) from a MyBatis XML statement.
 * <p>
 * Used both to sample recent real values from the database and to reverse-align pasted web fields
 * (such as {@code warehouse_area_no} or {@code warehouseAreaNo} -> {@code areaNo}).
 */
public final class SqlVariableColumnBindingExtractor {

    private static final int MAX_INCLUDE_DEPTH = 6;

    private static final Pattern INCLUDE_TAG = Pattern.compile(
        "<include\\b[^>]*\\brefid\\s*=\\s*['\"]([^'\"]+)['\"][^>]*/?>",
        Pattern.CASE_INSENSITIVE
    );

    private static final Pattern FOREACH_TAG = Pattern.compile(
        "<foreach\\b([^>]*)>([\\s\\S]*?)</foreach>",
        Pattern.CASE_INSENSITIVE
    );

    private static final Pattern XML_ATTR = Pattern.compile(
        "([a-zA-Z_][\\w:-]*)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')"
    );

    private static final Pattern XML_COMMENT = Pattern.compile("<!--.*?-->", Pattern.DOTALL);
    private static final Pattern SQL_BLOCK_COMMENT = Pattern.compile("/\\*.*?\\*/", Pattern.DOTALL);
    private static final Pattern SQL_LINE_COMMENT = Pattern.compile("--[^\\r\\n]*");
    private static final Pattern WHERE_TAG = Pattern.compile("<where\\b[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern XML_TAG = Pattern.compile("<[^>]+>");

    private static final String IDENT = "[`\"\\[]?[a-zA-Z_][a-zA-Z0-9_$]*[`\"\\]]?";
    private static final String QUALIFIED_TABLE = "(" + IDENT + "(?:\\s*\\.\\s*" + IDENT + ")?)";
    private static final String PLACEHOLDER = "[#$]\\{([^},:\\s]+)(?:[^}]*)\\}";

    private static final Pattern FROM_CLAUSE = Pattern.compile(
        "(?i)\\bFROM\\s+" + QUALIFIED_TABLE + "(?:\\s+(?:AS\\s+)?(" + IDENT + "))?"
    );

    private static final Pattern JOIN_CLAUSE = Pattern.compile(
        "(?i)\\b((?:INNER|LEFT(?:\\s+OUTER)?|RIGHT(?:\\s+OUTER)?|FULL(?:\\s+OUTER)?|CROSS)\\s+JOIN|JOIN)\\s+"
            + QUALIFIED_TABLE + "(?:\\s+(?:AS\\s+)?(" + IDENT + "))?\\s+ON\\s+"
    );

    private static final Pattern COL_OP_VAR = Pattern.compile(
        "(?i)(?:(" + IDENT + ")\\s*\\.\\s*)?(" + IDENT + ")\\s*(=|!=|<>|>=|<=|>|<|LIKE|ILIKE)\\s*"
            + "(?:CONCAT\\s*\\([^)]*)?" + PLACEHOLDER
    );

    private static final Pattern VAR_OP_COL = Pattern.compile(
        "(?i)" + PLACEHOLDER + "\\s*(=|!=|<>|>=|<=|>|<)\\s*(?:(" + IDENT + ")\\s*\\.\\s*)?(" + IDENT + ")"
    );

    private static final Pattern COL_IN_FOREACH = Pattern.compile(
        "(?i)(?:(" + IDENT + ")\\s*\\.\\s*)?(" + IDENT + ")\\s+(?:NOT\\s+)?IN\\s*\\(\\s*__FOREACH_(\\d+)__\\s*\\)"
    );

    private static final Pattern COL_BETWEEN_VARS = Pattern.compile(
        "(?i)(?:(" + IDENT + ")\\s*\\.\\s*)?(" + IDENT + ")\\s+BETWEEN\\s+" + PLACEHOLDER + "\\s+AND\\s+" + PLACEHOLDER
    );

    private static final Pattern SIMPLE_STATIC_PREDICATE = Pattern.compile(
        "(?i)^(?:(" + IDENT + ")\\s*\\.\\s*)?(" + IDENT + ")\\s*"
            + "(?:(?:=|!=|<>|>|>=|<|<=)\\s*(?:'[^']*'|\\d+(?:\\.\\d+)?)|IS\\s+(?:NOT\\s+)?NULL)$"
    );

    private static final Set<String> NON_ALIAS_KEYWORDS = Set.of(
        "where", "inner", "left", "right", "full", "outer", "cross", "join", "on", "using",
        "group", "order", "having", "limit", "offset", "fetch", "union", "except", "intersect",
        "set", "values", "into", "for", "and", "or", "as", "select", "from"
    );

    private static final Set<String> NOISE_COLUMNS = Set.of(
        "select", "from", "where", "and", "or", "not", "case", "when", "then", "else", "end",
        "limit", "offset", "order", "group", "having", "by", "as", "on", "in", "is", "null", "true", "false"
    );

    private SqlVariableColumnBindingExtractor() {
    }

    public record TableAliasBinding(
        @NotNull String alias,
        @Nullable String schemaQualifier,
        @NotNull String tableName,
        boolean mainTable,
        @Nullable String joinKeyword,
        @Nullable String onClause
    ) {
        public @NotNull String qualifiedTableName() {
            return schemaQualifier != null && !schemaQualifier.isBlank()
                ? schemaQualifier + "." + tableName
                : tableName;
        }
    }

    public record VariableColumnBinding(
        @NotNull String variableName,
        @Nullable String tableAlias,
        @Nullable String schemaQualifier,
        @NotNull String tableName,
        @NotNull String columnName,
        @NotNull String operator
    ) {
        public @NotNull String displayQualifiedColumn() {
            String prefix = tableAlias != null && !tableAlias.isBlank() ? tableAlias : tableName;
            return prefix + "." + columnName;
        }
    }

    public record ExtractionResult(
        @NotNull List<TableAliasBinding> tables,
        @NotNull Map<String, VariableColumnBinding> variableBindings,
        @NotNull List<String> staticPredicates
    ) {
        public static ExtractionResult empty() {
            return new ExtractionResult(List.of(), Map.of(), List.of());
        }

        public @Nullable TableAliasBinding getMainTable() {
            for (TableAliasBinding t : tables) {
                if (t.mainTable()) {
                    return t;
                }
            }
            return tables.isEmpty() ? null : tables.get(0);
        }

        public @Nullable TableAliasBinding findTableByAliasOrName(@Nullable String aliasOrName) {
            if (aliasOrName == null || aliasOrName.isBlank()) {
                return null;
            }
            String target = aliasOrName.toLowerCase(Locale.ROOT);
            for (TableAliasBinding t : tables) {
                if (t.alias().toLowerCase(Locale.ROOT).equals(target)) {
                    return t;
                }
            }
            for (TableAliasBinding t : tables) {
                if (t.tableName().toLowerCase(Locale.ROOT).equals(target)) {
                    return t;
                }
            }
            return null;
        }
    }

    public static @NotNull ExtractionResult extract(@NotNull SqlStatementSource source) {
        String expanded = expandIncludes(source.getRawXmlBody(), source.getFragmentResolver(), 0, new HashSet<>());
        return extractFromRawXml(expanded);
    }

    public static @NotNull ExtractionResult extractFromRawXml(@Nullable String rawXml) {
        if (rawXml == null || rawXml.isBlank()) {
            return ExtractionResult.empty();
        }
        String text = rawXml.replace("<![CDATA[", " ").replace("]]>", " ");
        text = XML_COMMENT.matcher(text).replaceAll(" ");
        text = text.replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&");

        // Replace <foreach collection="varName">...</foreach> with indexed markers before stripping XML tags
        List<String> foreachCollections = new ArrayList<>();
        Matcher feMatcher = FOREACH_TAG.matcher(text);
        StringBuilder afterForeach = new StringBuilder();
        while (feMatcher.find()) {
            String attrs = feMatcher.group(1);
            String collection = readXmlAttr(attrs, "collection");
            if (collection != null && !collection.isBlank()) {
                int idx = foreachCollections.size();
                foreachCollections.add(collection.trim());
                feMatcher.appendReplacement(afterForeach, Matcher.quoteReplacement(" __FOREACH_" + idx + "__ "));
            } else {
                feMatcher.appendReplacement(afterForeach, Matcher.quoteReplacement(" " + feMatcher.group(2) + " "));
            }
        }
        feMatcher.appendTail(afterForeach);
        text = afterForeach.toString();

        // Keep WHERE semantics from <where> tags
        text = WHERE_TAG.matcher(text).replaceAll(" WHERE ");
        text = XML_TAG.matcher(text).replaceAll(" ");
        text = SQL_BLOCK_COMMENT.matcher(text).replaceAll(" ");
        text = SQL_LINE_COMMENT.matcher(text).replaceAll(" ");

        List<TableAliasBinding> tables = extractTablesAndJoins(text);
        Map<String, TableAliasBinding> aliasMap = new LinkedHashMap<>();
        for (TableAliasBinding binding : tables) {
            aliasMap.putIfAbsent(binding.alias().toLowerCase(Locale.ROOT), binding);
            aliasMap.putIfAbsent(binding.tableName().toLowerCase(Locale.ROOT), binding);
        }
        TableAliasBinding mainTable = tables.isEmpty() ? null : tables.get(0);

        Map<String, VariableColumnBinding> variableBindings = new LinkedHashMap<>();

        // 1. col IN (__FOREACH_i__)
        Matcher inMatcher = COL_IN_FOREACH.matcher(text);
        while (inMatcher.find()) {
            String alias = stripQuotesNullable(inMatcher.group(1));
            String col = stripQuotes(inMatcher.group(2));
            int idx = Integer.parseInt(inMatcher.group(3));
            if (idx >= 0 && idx < foreachCollections.size()) {
                registerBinding(variableBindings, foreachCollections.get(idx), alias, col, "IN", aliasMap, mainTable);
            }
        }

        // 2. col BETWEEN #{v1} AND #{v2}
        Matcher betweenMatcher = COL_BETWEEN_VARS.matcher(text);
        while (betweenMatcher.find()) {
            String alias = stripQuotesNullable(betweenMatcher.group(1));
            String col = stripQuotes(betweenMatcher.group(2));
            String var1 = betweenMatcher.group(3).trim();
            String var2 = betweenMatcher.group(4).trim();
            registerBinding(variableBindings, var1, alias, col, "BETWEEN", aliasMap, mainTable);
            registerBinding(variableBindings, var2, alias, col, "BETWEEN", aliasMap, mainTable);
        }

        // 3. col OP #{var}
        Matcher colVarMatcher = COL_OP_VAR.matcher(text);
        while (colVarMatcher.find()) {
            String alias = stripQuotesNullable(colVarMatcher.group(1));
            String col = stripQuotes(colVarMatcher.group(2));
            String op = colVarMatcher.group(3).toUpperCase(Locale.ROOT);
            String varName = colVarMatcher.group(4).trim();
            registerBinding(variableBindings, varName, alias, col, op, aliasMap, mainTable);
        }

        // 4. #{var} OP col
        Matcher varColMatcher = VAR_OP_COL.matcher(text);
        while (varColMatcher.find()) {
            String varName = varColMatcher.group(1).trim();
            String op = varColMatcher.group(2).toUpperCase(Locale.ROOT);
            String alias = stripQuotesNullable(varColMatcher.group(3));
            String col = stripQuotes(varColMatcher.group(4));
            registerBinding(variableBindings, varName, alias, col, op, aliasMap, mainTable);
        }

        List<String> staticPredicates = extractSafeStaticWherePredicates(text, aliasMap, mainTable);

        return new ExtractionResult(
            Collections.unmodifiableList(tables),
            Collections.unmodifiableMap(variableBindings),
            Collections.unmodifiableList(staticPredicates)
        );
    }

    private static void registerBinding(@NotNull Map<String, VariableColumnBinding> out,
                                        @NotNull String varName,
                                        @Nullable String alias,
                                        @NotNull String col,
                                        @NotNull String op,
                                        @NotNull Map<String, TableAliasBinding> aliasMap,
                                        @Nullable TableAliasBinding mainTable) {
        if (varName.isBlank() || col.isBlank() || NOISE_COLUMNS.contains(col.toLowerCase(Locale.ROOT))) {
            return;
        }
        TableAliasBinding resolved = null;
        if (alias != null && !alias.isBlank()) {
            resolved = aliasMap.get(alias.toLowerCase(Locale.ROOT));
        }
        if (resolved == null && alias == null) {
            resolved = mainTable;
        }
        if (resolved == null) {
            return;
        }
        out.putIfAbsent(varName, new VariableColumnBinding(
            varName,
            resolved.alias(),
            resolved.schemaQualifier(),
            resolved.tableName(),
            col,
            op
        ));
    }

    private static @NotNull List<TableAliasBinding> extractTablesAndJoins(@NotNull String sql) {
        List<TableAliasBinding> result = new ArrayList<>();
        int mainFromPos = findTopLevelKeyword(sql, "FROM", 0);
        if (mainFromPos < 0) {
            return result;
        }

        Matcher fromMatcher = FROM_CLAUSE.matcher(sql);
        fromMatcher.region(mainFromPos, sql.length());
        int scanStart = mainFromPos;
        if (fromMatcher.lookingAt()) {
            String rawTable = fromMatcher.group(1);
            String rawAlias = stripQuotesNullable(fromMatcher.group(2));
            String[] parts = splitQualifiedTable(rawTable);
            String schema = parts[0];
            String table = parts[1];
            if (!table.isEmpty() && !NON_ALIAS_KEYWORDS.contains(table.toLowerCase(Locale.ROOT))) {
                String alias = (rawAlias != null && !NON_ALIAS_KEYWORDS.contains(rawAlias.toLowerCase(Locale.ROOT)))
                    ? rawAlias
                    : table;
                result.add(new TableAliasBinding(alias, schema, table, true, null, null));
                scanStart = fromMatcher.end();
                if (rawAlias != null && NON_ALIAS_KEYWORDS.contains(rawAlias.toLowerCase(Locale.ROOT))) {
                    // Backtrack before the mistakenly consumed keyword
                    scanStart = fromMatcher.start(2);
                }
            }
        }
        if (result.isEmpty()) {
            return result;
        }

        // Stop JOIN scanning at top-level WHERE / GROUP / ORDER / HAVING / LIMIT / UNION
        int clauseLimit = findTopLevelClauseEnd(sql, scanStart, false);

        Matcher joinMatcher = JOIN_CLAUSE.matcher(sql);
        joinMatcher.region(scanStart, clauseLimit);
        List<int[]> joinMatches = new ArrayList<>();
        List<String[]> joinMeta = new ArrayList<>();
        while (joinMatcher.find()) {
            if (!isTopLevel(sql, joinMatcher.start())) {
                continue;
            }
            String joinKw = joinMatcher.group(1).replaceAll("\\s+", " ").toUpperCase(Locale.ROOT);
            String rawTable = joinMatcher.group(2);
            String rawAlias = stripQuotesNullable(joinMatcher.group(3));
            String[] parts = splitQualifiedTable(rawTable);
            String schema = parts[0];
            String table = parts[1];
            if (table.isEmpty() || NON_ALIAS_KEYWORDS.contains(table.toLowerCase(Locale.ROOT))) {
                continue;
            }
            String alias = (rawAlias != null && !NON_ALIAS_KEYWORDS.contains(rawAlias.toLowerCase(Locale.ROOT)))
                ? rawAlias
                : table;
            joinMatches.add(new int[]{joinMatcher.start(), joinMatcher.end()});
            joinMeta.add(new String[]{alias, schema, table, joinKw});
        }

        for (int i = 0; i < joinMatches.size(); i++) {
            int onStart = joinMatches.get(i)[1];
            int onEnd = (i + 1 < joinMatches.size()) ? joinMatches.get(i + 1)[0] : clauseLimit;
            String rawOn = sql.substring(onStart, Math.max(onStart, onEnd)).trim();
            // Exclude dynamic/parameterized ON clauses that would break standalone sampling
            if (rawOn.isEmpty() || rawOn.contains("#{") || rawOn.contains("${") || rawOn.contains("__FOREACH_")) {
                continue;
            }
            String[] meta = joinMeta.get(i);
            result.add(new TableAliasBinding(meta[0], meta[1], meta[2], false, meta[3], rawOn));
        }

        return result;
    }

    private static @NotNull List<String> extractSafeStaticWherePredicates(@NotNull String sql,
                                                                          @NotNull Map<String, TableAliasBinding> aliasMap,
                                                                          @Nullable TableAliasBinding mainTable) {
        int whereIdx = findTopLevelKeyword(sql, "WHERE", 0);
        if (whereIdx < 0) {
            return List.of();
        }
        int start = whereIdx + 5;
        int end = findTopLevelClauseEnd(sql, start, true);
        if (end <= start) {
            return List.of();
        }
        String whereBody = sql.substring(start, end).trim();
        if (whereBody.isEmpty()) {
            return List.of();
        }

        List<String> predicates = new ArrayList<>();
        // Split on top-level AND / OR; only keep segments bounded by AND (not OR) to stay strictly safe
        String[] parts = whereBody.split("(?i)\\bAND\\b");
        for (String rawPart : parts) {
            String trimmed = rawPart.trim();
            if (trimmed.isEmpty()
                || trimmed.contains("#{")
                || trimmed.contains("${")
                || trimmed.contains("__FOREACH_")
                || trimmed.matches("(?i).*\\bOR\\b.*")) {
                continue;
            }
            // Strip optional leading/trailing single pair of parens
            while (trimmed.startsWith("(") && trimmed.endsWith(")") && trimmed.length() > 2) {
                trimmed = trimmed.substring(1, trimmed.length() - 1).trim();
            }
            Matcher m = SIMPLE_STATIC_PREDICATE.matcher(trimmed);
            if (!m.matches()) {
                continue;
            }
            String alias = stripQuotesNullable(m.group(1));
            String col = stripQuotes(m.group(2));
            if (NOISE_COLUMNS.contains(col.toLowerCase(Locale.ROOT))) {
                continue;
            }
            if (alias != null && !aliasMap.containsKey(alias.toLowerCase(Locale.ROOT))) {
                continue;
            }
            if (alias == null && mainTable == null) {
                continue;
            }
            predicates.add(trimmed);
        }
        return predicates;
    }

    private static int findTopLevelKeyword(@NotNull String sql, @NotNull String keyword, int fromIndex) {
        Pattern p = Pattern.compile("(?i)\\b" + keyword + "\\b");
        Matcher m = p.matcher(sql);
        m.region(fromIndex, sql.length());
        while (m.find()) {
            if (isTopLevel(sql, m.start())) {
                return m.start();
            }
        }
        return -1;
    }

    private static int findTopLevelClauseEnd(@NotNull String sql, int fromIndex, boolean afterWhere) {
        String regex = afterWhere
            ? "(?i)\\b(GROUP\\s+BY|ORDER\\s+BY|HAVING|LIMIT|OFFSET|FETCH\\s+(?:FIRST|NEXT)|UNION|FOR\\s+UPDATE)\\b"
            : "(?i)\\b(WHERE|GROUP\\s+BY|ORDER\\s+BY|HAVING|LIMIT|OFFSET|FETCH\\s+(?:FIRST|NEXT)|UNION|FOR\\s+UPDATE)\\b";
        Pattern p = Pattern.compile(regex);
        Matcher m = p.matcher(sql);
        m.region(fromIndex, sql.length());
        while (m.find()) {
            if (isTopLevel(sql, m.start())) {
                return m.start();
            }
        }
        return sql.length();
    }

    private static boolean isTopLevel(@NotNull String sql, int pos) {
        int depth = 0;
        boolean inQuote = false;
        for (int i = 0; i < pos && i < sql.length(); i++) {
            char c = sql.charAt(i);
            if (c == '\'' && (i == 0 || sql.charAt(i - 1) != '\\')) {
                inQuote = !inQuote;
            } else if (!inQuote) {
                if (c == '(') {
                    depth++;
                } else if (c == ')') {
                    depth = Math.max(0, depth - 1);
                }
            }
        }
        return depth == 0 && !inQuote;
    }

    private static String @NotNull [] splitQualifiedTable(@NotNull String rawTable) {
        int dot = rawTable.indexOf('.');
        if (dot >= 0) {
            return new String[]{
                stripQuotes(rawTable.substring(0, dot)),
                stripQuotes(rawTable.substring(dot + 1))
            };
        }
        return new String[]{null, stripQuotes(rawTable)};
    }

    private static @Nullable String readXmlAttr(@NotNull String attrs, @NotNull String name) {
        Matcher m = XML_ATTR.matcher(attrs);
        while (m.find()) {
            if (name.equalsIgnoreCase(m.group(1))) {
                String dq = m.group(2);
                return dq != null ? dq : m.group(3);
            }
        }
        return null;
    }

    private static @NotNull String expandIncludes(@NotNull String body,
                                                  @NotNull SqlStatementSource.SqlFragmentResolver resolver,
                                                  int depth,
                                                  @NotNull Set<String> visiting) {
        if (depth >= MAX_INCLUDE_DEPTH || !body.contains("<include")) {
            return body;
        }
        Matcher m = INCLUDE_TAG.matcher(body);
        StringBuilder sb = new StringBuilder();
        while (m.find()) {
            String refid = m.group(1) != null ? m.group(1).trim() : "";
            String replacement = " ";
            if (!refid.isEmpty() && visiting.add(refid)) {
                Optional<String> fragment = resolver.resolve(refid);
                if (fragment.isPresent()) {
                    replacement = " " + expandIncludes(fragment.get(), resolver, depth + 1, visiting) + " ";
                }
                visiting.remove(refid);
            }
            m.appendReplacement(sb, Matcher.quoteReplacement(replacement));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private static @Nullable String stripQuotesNullable(@Nullable String ident) {
        if (ident == null || ident.isBlank()) {
            return null;
        }
        String s = stripQuotes(ident);
        return s.isEmpty() ? null : s;
    }

    private static @NotNull String stripQuotes(@NotNull String ident) {
        String s = ident.trim();
        if (s.length() >= 2) {
            char first = s.charAt(0);
            char last = s.charAt(s.length() - 1);
            if ((first == '`' && last == '`')
                || (first == '"' && last == '"')
                || (first == '[' && last == ']')) {
                return s.substring(1, s.length() - 1).trim();
            }
        }
        return s;
    }
}
