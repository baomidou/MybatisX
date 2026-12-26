package com.baomidou.plugin.idea.mybatisx.sqlconvert.match;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlStatementSource;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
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
 * Lightweight, fault-tolerant extractor that identifies database table references (and optional
 * explicit schema qualifiers such as {@code schema_name.table_name}) from a MyBatis XML statement
 * and its referenced {@code <include>} fragments.
 */
public final class SqlTableReferenceExtractor {

    private static final int MAX_INCLUDE_DEPTH = 6;

    private static final Pattern INCLUDE_TAG = Pattern.compile(
        "<include\\b[^>]*\\brefid\\s*=\\s*['\"]([^'\"]+)['\"][^>]*/?>",
        Pattern.CASE_INSENSITIVE
    );

    private static final Pattern XML_COMMENT = Pattern.compile("<!--.*?-->", Pattern.DOTALL);
    private static final Pattern XML_TAG = Pattern.compile("<[^>]+>");
    private static final Pattern SQL_BLOCK_COMMENT = Pattern.compile("/\\*.*?\\*/", Pattern.DOTALL);
    private static final Pattern SQL_LINE_COMMENT = Pattern.compile("--[^\\r\\n]*");
    private static final Pattern SINGLE_QUOTED = Pattern.compile("'(?:''|[^'])*'");
    private static final Pattern MYBATIS_PLACEHOLDER = Pattern.compile("[#$]\\{[^}]+\\}");

    // Match CTE names: WITH cte_name AS ( ... ) , cte2 AS ( ... )
    private static final Pattern CTE_NAME = Pattern.compile(
        "(?i)(?:\\bWITH\\s+(?:RECURSIVE\\s+)?|,\\s*)([`\"\\[]?[a-zA-Z_][a-zA-Z0-9_$]*[`\"\\]]?)\\s*(?:\\([^)]*\\)\\s*)?AS\\s*\\("
    );

    // Match FROM / JOIN / UPDATE / INTO / DELETE FROM followed by optional schema.table
    private static final Pattern TABLE_REF = Pattern.compile(
        "(?i)(?:\\bFROM\\b|\\bJOIN\\b|\\bINTO\\b|\\bUPDATE\\s+(?:LOW_PRIORITY\\s+|IGNORE\\s+)?|\\bDELETE\\s+(?:LOW_PRIORITY\\s+|QUICK\\s+|IGNORE\\s+)?FROM\\b)"
            + "\\s+([`\"\\[]?[a-zA-Z_][a-zA-Z0-9_$]*[`\"\\]]?(?:\\s*\\.\\s*[`\"\\[]?[a-zA-Z_][a-zA-Z0-9_$]*[`\"\\]]?)?)"
    );

    private static final Set<String> SQL_KEYWORD_NOISE = Set.of(
        "select", "where", "set", "values", "value", "dual", "unnest", "lateral",
        "only", "table", "inner", "left", "right", "full", "outer", "cross",
        "on", "using", "as", "and", "or", "not", "null", "true", "false",
        "case", "when", "then", "else", "end", "union", "all", "distinct",
        "group", "order", "having", "limit", "offset", "fetch", "for", "into",
        "from", "join", "update", "delete", "insert", "replace", "merge", "with",
        "values_placeholder", "json_table", "generate_series"
    );

    private SqlTableReferenceExtractor() {
    }

    public record SqlTableRef(@Nullable String schemaQualifier, @NotNull String tableName) {
        public @NotNull String normalizedTableName() {
            return tableName.toLowerCase(Locale.ROOT);
        }

        public @Nullable String normalizedSchema() {
            return schemaQualifier == null ? null : schemaQualifier.toLowerCase(Locale.ROOT);
        }
    }

    public static @NotNull List<SqlTableRef> extract(@NotNull SqlStatementSource source) {
        String expanded = expandIncludes(source.getRawXmlBody(), source.getFragmentResolver(), 0, new HashSet<>());
        return extractFromRawText(expanded);
    }

    public static @NotNull List<SqlTableRef> extractFromRawText(@Nullable String rawSqlOrXml) {
        if (rawSqlOrXml == null || rawSqlOrXml.isBlank()) {
            return List.of();
        }
        String text = rawSqlOrXml;
        // Unwrap CDATA markers while keeping SQL inside
        text = text.replace("<![CDATA[", " ").replace("]]>", " ");
        text = XML_COMMENT.matcher(text).replaceAll(" ");
        text = XML_TAG.matcher(text).replaceAll(" ");
        text = text.replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&");
        text = SQL_BLOCK_COMMENT.matcher(text).replaceAll(" ");
        text = SQL_LINE_COMMENT.matcher(text).replaceAll(" ");
        text = SINGLE_QUOTED.matcher(text).replaceAll(" '' ");
        text = MYBATIS_PLACEHOLDER.matcher(text).replaceAll(" ? ");

        Set<String> cteNames = new HashSet<>();
        Matcher cteMatcher = CTE_NAME.matcher(text);
        while (cteMatcher.find()) {
            String cte = stripQuotes(cteMatcher.group(1));
            if (!cte.isEmpty()) {
                cteNames.add(cte.toLowerCase(Locale.ROOT));
            }
        }

        Map<String, SqlTableRef> deduplicated = new LinkedHashMap<>();
        Matcher m = TABLE_REF.matcher(text);
        while (m.find()) {
            // Skip subqueries like FROM (SELECT ...)
            String matched = m.group(1);
            if (matched == null || matched.isBlank()) {
                continue;
            }
            // Check next non-whitespace char after match: if '(' it's a table-valued function call
            int endIdx = m.end();
            while (endIdx < text.length() && Character.isWhitespace(text.charAt(endIdx))) {
                endIdx++;
            }
            if (endIdx < text.length() && text.charAt(endIdx) == '(') {
                // Allowed for INSERT INTO tbl (col1, col2) — check keyword before match
                String fullMatchUpper = m.group(0).trim().toUpperCase(Locale.ROOT);
                if (!fullMatchUpper.startsWith("INTO")) {
                    continue;
                }
            }

            String schema = null;
            String table;
            int dot = matched.indexOf('.');
            if (dot >= 0) {
                schema = stripQuotes(matched.substring(0, dot));
                table = stripQuotes(matched.substring(dot + 1));
            } else {
                table = stripQuotes(matched);
            }
            if (table.isEmpty()) {
                continue;
            }
            String lowerTable = table.toLowerCase(Locale.ROOT);
            if (SQL_KEYWORD_NOISE.contains(lowerTable) || cteNames.contains(lowerTable)) {
                continue;
            }
            if (schema != null && (schema.isEmpty() || SQL_KEYWORD_NOISE.contains(schema.toLowerCase(Locale.ROOT)))) {
                schema = null;
            }
            String key = (schema == null ? "" : schema.toLowerCase(Locale.ROOT)) + "." + lowerTable;
            deduplicated.putIfAbsent(key, new SqlTableRef(schema, table));
        }

        return new ArrayList<>(deduplicated.values());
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
