package com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure-Java dialect SQL generator and DDL comment parser supporting multi-strategy database
 * column comment lookup across MySQL / MariaDB / TiDB / Doris / StarRocks / OceanBase,
 * PostgreSQL / Kingbase / GaussDB, Oracle / Dameng (DM), SQL Server, ClickHouse, H2, DB2, and SQLite.
 * <p>
 * IMPORTANT: Contains ZERO {@code com.intellij.database.*} imports.
 */
public final class SqlColumnCommentQueryHelper {

    private static final Pattern MYSQL_CREATE_COLUMN_LINE = Pattern.compile(
        "^\\s*(?:`([^`]+)`|\"([^\"]+)\"|([a-zA-Z_][a-zA-Z0-9_$]*))\\s+(.+)$"
    );
    private static final Pattern MYSQL_COLUMN_COMMENT_TOKEN = Pattern.compile(
        "(?i)\\bCOMMENT\\s*(?:=\\s*)?('(?:''|\\\\.|[^'\\\\])*'|\"(?:\"\"|\\\\.|[^\"\\\\])*\")"
    );
    private static final Set<String> DDL_CONSTRAINT_PREFIXES = Set.of(
        "primary", "unique", "key", "index", "fulltext", "spatial", "constraint", "foreign", "check"
    );

    private static final Pattern SQLITE_LINE_COMMENT = Pattern.compile("--([^\\r\\n]*)");
    private static final Pattern SQLITE_BLOCK_COMMENT = Pattern.compile("/\\*(.*?)\\*/", Pattern.DOTALL);

    private SqlColumnCommentQueryHelper() {
    }

    public enum DialectFamily {
        MYSQL_LIKE,
        POSTGRES_LIKE,
        ORACLE_LIKE,
        SQLSERVER,
        CLICKHOUSE,
        H2,
        DB2,
        SQLITE,
        GENERIC
    }

    public static @NotNull DialectFamily classifyDialect(@Nullable String dialectId) {
        if (dialectId == null || dialectId.isBlank()) {
            return DialectFamily.GENERIC;
        }
        String lower = dialectId.trim().toLowerCase(Locale.ROOT);
        if (lower.contains("mysql")
            || lower.contains("maria")
            || lower.contains("tidb")
            || lower.contains("doris")
            || lower.contains("starrocks")
            || lower.contains("oceanbase")) {
            return DialectFamily.MYSQL_LIKE;
        }
        if (lower.contains("postgres") || lower.contains("kingbase") || lower.contains("gauss")) {
            return DialectFamily.POSTGRES_LIKE;
        }
        if (lower.contains("oracle") || lower.equals("dm") || lower.contains("dameng")) {
            return DialectFamily.ORACLE_LIKE;
        }
        if (lower.contains("sqlserver") || lower.contains("mssql")) {
            return DialectFamily.SQLSERVER;
        }
        if (lower.contains("clickhouse")) {
            return DialectFamily.CLICKHOUSE;
        }
        if (lower.contains("h2")) {
            return DialectFamily.H2;
        }
        if (lower.contains("db2")) {
            return DialectFamily.DB2;
        }
        if (lower.contains("sqlite")) {
            return DialectFamily.SQLITE;
        }
        return DialectFamily.GENERIC;
    }

    /**
     * Builds ordered dialect-specific system catalog SQL queries that return 3 columns:
     * {@code (table_name, column_name, column_comment)}.
     */
    public static @NotNull List<String> buildCatalogQueries(@Nullable String dialectId,
                                                            @Nullable String schemaName,
                                                            @NotNull Collection<String> rawTableNames) {
        List<String> tables = deduplicateNonBlank(rawTableNames);
        if (tables.isEmpty()) {
            return List.of();
        }
        String cleanSchema = blankToNull(schemaName);
        DialectFamily family = classifyDialect(dialectId);
        List<String> queries = new ArrayList<>();

        switch (family) {
            case MYSQL_LIKE -> {
                String lowerIn = buildSqlStringInList(tables, true);
                if (cleanSchema != null) {
                    queries.add(
                        "SELECT TABLE_NAME, COLUMN_NAME, COLUMN_COMMENT FROM information_schema.COLUMNS "
                            + "WHERE LOWER(TABLE_SCHEMA) = " + sqlStringLiteral(cleanSchema.toLowerCase(Locale.ROOT))
                            + " AND LOWER(TABLE_NAME) IN (" + lowerIn + ")"
                    );
                }
                queries.add(
                    "SELECT TABLE_NAME, COLUMN_NAME, COLUMN_COMMENT FROM information_schema.COLUMNS "
                        + "WHERE TABLE_SCHEMA = DATABASE() AND LOWER(TABLE_NAME) IN (" + lowerIn + ")"
                );
                queries.add(
                    "SELECT TABLE_NAME, COLUMN_NAME, COLUMN_COMMENT FROM information_schema.COLUMNS "
                        + "WHERE LOWER(TABLE_NAME) IN (" + lowerIn + ")"
                );
            }
            case POSTGRES_LIKE -> {
                String lowerIn = buildSqlStringInList(tables, true);
                if (cleanSchema != null) {
                    queries.add(
                        "SELECT c.relname, a.attname, pg_catalog.col_description(a.attrelid, a.attnum) "
                            + "FROM pg_catalog.pg_attribute a "
                            + "JOIN pg_catalog.pg_class c ON a.attrelid = c.oid "
                            + "JOIN pg_catalog.pg_namespace n ON c.relnamespace = n.oid "
                            + "WHERE a.attnum > 0 AND NOT a.attisdropped "
                            + "AND LOWER(n.nspname) = " + sqlStringLiteral(cleanSchema.toLowerCase(Locale.ROOT))
                            + " AND LOWER(c.relname) IN (" + lowerIn + ")"
                    );
                }
                queries.add(
                    "SELECT c.relname, a.attname, pg_catalog.col_description(a.attrelid, a.attnum) "
                        + "FROM pg_catalog.pg_attribute a "
                        + "JOIN pg_catalog.pg_class c ON a.attrelid = c.oid "
                        + "JOIN pg_catalog.pg_namespace n ON c.relnamespace = n.oid "
                        + "WHERE a.attnum > 0 AND NOT a.attisdropped "
                        + "AND n.nspname = current_schema() AND LOWER(c.relname) IN (" + lowerIn + ")"
                );
                queries.add(
                    "SELECT c.relname, a.attname, pg_catalog.col_description(a.attrelid, a.attnum) "
                        + "FROM pg_catalog.pg_attribute a "
                        + "JOIN pg_catalog.pg_class c ON a.attrelid = c.oid "
                        + "JOIN pg_catalog.pg_namespace n ON c.relnamespace = n.oid "
                        + "WHERE a.attnum > 0 AND NOT a.attisdropped "
                        + "AND n.nspname NOT IN ('pg_catalog', 'information_schema') "
                        + "AND LOWER(c.relname) IN (" + lowerIn + ")"
                );
            }
            case ORACLE_LIKE -> {
                String upperIn = buildSqlStringInListUpper(tables);
                if (cleanSchema != null) {
                    queries.add(
                        "SELECT TABLE_NAME, COLUMN_NAME, COMMENTS FROM ALL_COL_COMMENTS "
                            + "WHERE UPPER(OWNER) = " + sqlStringLiteral(cleanSchema.toUpperCase(Locale.ROOT))
                            + " AND UPPER(TABLE_NAME) IN (" + upperIn + ")"
                    );
                }
                queries.add(
                    "SELECT TABLE_NAME, COLUMN_NAME, COMMENTS FROM USER_COL_COMMENTS "
                        + "WHERE UPPER(TABLE_NAME) IN (" + upperIn + ")"
                );
                queries.add(
                    "SELECT TABLE_NAME, COLUMN_NAME, COMMENTS FROM ALL_COL_COMMENTS "
                        + "WHERE UPPER(TABLE_NAME) IN (" + upperIn + ")"
                );
            }
            case SQLSERVER -> {
                String lowerIn = buildSqlStringInList(tables, true);
                if (cleanSchema != null) {
                    queries.add(
                        "SELECT t.name, c.name, CAST(ep.value AS NVARCHAR(4000)) "
                            + "FROM sys.columns c "
                            + "JOIN sys.objects t ON c.object_id = t.object_id "
                            + "JOIN sys.schemas s ON t.schema_id = s.schema_id "
                            + "LEFT JOIN sys.extended_properties ep "
                            + "ON ep.major_id = c.object_id AND ep.minor_id = c.column_id "
                            + "AND ep.class = 1 AND ep.name = 'MS_Description' "
                            + "WHERE LOWER(s.name) = " + sqlStringLiteral(cleanSchema.toLowerCase(Locale.ROOT))
                            + " AND LOWER(t.name) IN (" + lowerIn + ")"
                    );
                }
                queries.add(
                    "SELECT t.name, c.name, CAST(ep.value AS NVARCHAR(4000)) "
                        + "FROM sys.columns c "
                        + "JOIN sys.objects t ON c.object_id = t.object_id "
                        + "LEFT JOIN sys.extended_properties ep "
                        + "ON ep.major_id = c.object_id AND ep.minor_id = c.column_id "
                        + "AND ep.class = 1 AND ep.name = 'MS_Description' "
                        + "WHERE LOWER(t.name) IN (" + lowerIn + ")"
                );
            }
            case CLICKHOUSE -> {
                String lowerIn = buildSqlStringInList(tables, true);
                if (cleanSchema != null) {
                    queries.add(
                        "SELECT table, name, comment FROM system.columns "
                            + "WHERE lower(database) = " + sqlStringLiteral(cleanSchema.toLowerCase(Locale.ROOT))
                            + " AND lower(table) IN (" + lowerIn + ")"
                    );
                }
                queries.add(
                    "SELECT table, name, comment FROM system.columns "
                        + "WHERE database = currentDatabase() AND lower(table) IN (" + lowerIn + ")"
                );
            }
            case H2 -> {
                String upperIn = buildSqlStringInListUpper(tables);
                if (cleanSchema != null) {
                    queries.add(
                        "SELECT TABLE_NAME, COLUMN_NAME, REMARKS FROM INFORMATION_SCHEMA.COLUMNS "
                            + "WHERE UPPER(TABLE_SCHEMA) = " + sqlStringLiteral(cleanSchema.toUpperCase(Locale.ROOT))
                            + " AND UPPER(TABLE_NAME) IN (" + upperIn + ")"
                    );
                }
                queries.add(
                    "SELECT TABLE_NAME, COLUMN_NAME, REMARKS FROM INFORMATION_SCHEMA.COLUMNS "
                        + "WHERE UPPER(TABLE_NAME) IN (" + upperIn + ")"
                );
            }
            case DB2 -> {
                String upperIn = buildSqlStringInListUpper(tables);
                if (cleanSchema != null) {
                    queries.add(
                        "SELECT TABNAME, COLNAME, REMARKS FROM SYSCAT.COLUMNS "
                            + "WHERE UPPER(TABSCHEMA) = " + sqlStringLiteral(cleanSchema.toUpperCase(Locale.ROOT))
                            + " AND UPPER(TABNAME) IN (" + upperIn + ")"
                    );
                }
                queries.add(
                    "SELECT TABNAME, COLNAME, REMARKS FROM SYSCAT.COLUMNS "
                        + "WHERE UPPER(TABNAME) IN (" + upperIn + ")"
                );
            }
            case SQLITE -> {
                // Handled via sqlite_master DDL parsing separately
            }
            case GENERIC -> {
                String lowerIn = buildSqlStringInList(tables, true);
                queries.add(
                    "SELECT TABLE_NAME, COLUMN_NAME, COLUMN_COMMENT FROM information_schema.COLUMNS "
                        + "WHERE LOWER(TABLE_NAME) IN (" + lowerIn + ")"
                );
                queries.add(
                    "SELECT TABLE_NAME, COLUMN_NAME, REMARKS FROM INFORMATION_SCHEMA.COLUMNS "
                        + "WHERE LOWER(TABLE_NAME) IN (" + lowerIn + ")"
                );
            }
        }
        return queries;
    }

    public static @NotNull String buildMySqlShowFullColumnsSql(@Nullable String schemaName, @NotNull String tableName) {
        String target = quoteBacktickTarget(schemaName, tableName);
        return "SHOW FULL COLUMNS FROM " + target;
    }

    public static @NotNull String buildMySqlShowCreateTableSql(@Nullable String schemaName, @NotNull String tableName) {
        String target = quoteBacktickTarget(schemaName, tableName);
        return "SHOW CREATE TABLE " + target;
    }

    public static @NotNull String buildSqliteMasterSql(@NotNull String tableName) {
        return "SELECT sql FROM sqlite_master WHERE type IN ('table', 'view') AND lower(name) = "
            + sqlStringLiteral(tableName.trim().toLowerCase(Locale.ROOT));
    }

    /**
     * Parses column comments from a MySQL / MariaDB / TiDB / Doris {@code SHOW CREATE TABLE} DDL.
     * Returns a map of {@code lowercaseColumnName -> trimmedComment}.
     */
    public static @NotNull Map<String, String> parseMySqlCreateTableComments(@Nullable String ddl) {
        Map<String, String> result = new LinkedHashMap<>();
        if (ddl == null || ddl.isBlank()) {
            return result;
        }
        int openParen = ddl.indexOf('(');
        int closeParen = findMatchingBodyCloseParen(ddl, openParen);
        if (openParen < 0 || closeParen <= openParen) {
            return result;
        }
        String body = ddl.substring(openParen + 1, closeParen);
        for (String line : splitTopLevelCommaItems(body)) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            Matcher colMatcher = MYSQL_CREATE_COLUMN_LINE.matcher(trimmed);
            if (!colMatcher.matches()) {
                continue;
            }
            String colName = colMatcher.group(1) != null ? colMatcher.group(1)
                : (colMatcher.group(2) != null ? colMatcher.group(2) : colMatcher.group(3));
            if (colName == null || colName.isBlank()) {
                continue;
            }
            if (colMatcher.group(1) == null && colMatcher.group(2) == null
                && DDL_CONSTRAINT_PREFIXES.contains(colName.toLowerCase(Locale.ROOT))) {
                continue;
            }
            String rest = colMatcher.group(4);
            Matcher commentMatcher = MYSQL_COLUMN_COMMENT_TOKEN.matcher(rest);
            String lastComment = null;
            while (commentMatcher.find()) {
                lastComment = unquoteSqlString(commentMatcher.group(1));
            }
            if (lastComment != null && !lastComment.isBlank()) {
                result.put(colName.trim().toLowerCase(Locale.ROOT), lastComment.trim());
            }
        }
        return result;
    }

    /**
     * Parses inline SQL comments ({@code -- comment} or {@code /* comment *\/}) attached to column
     * definitions in a SQLite {@code CREATE TABLE} DDL.
     */
    public static @NotNull Map<String, String> parseSqliteCreateTableComments(@Nullable String ddl) {
        Map<String, String> result = new LinkedHashMap<>();
        if (ddl == null || ddl.isBlank()) {
            return result;
        }
        int openParen = ddl.indexOf('(');
        int closeParen = ddl.lastIndexOf(')');
        if (openParen < 0 || closeParen <= openParen) {
            return result;
        }
        String body = ddl.substring(openParen + 1, closeParen);
        for (String rawLine : body.split("\\r?\\n")) {
            String trimmed = rawLine.trim();
            if (trimmed.isEmpty() || trimmed.startsWith("--") || trimmed.startsWith("/*")) {
                continue;
            }
            String comment = null;
            Matcher lineM = SQLITE_LINE_COMMENT.matcher(trimmed);
            if (lineM.find()) {
                comment = lineM.group(1).trim();
            } else {
                Matcher blockM = SQLITE_BLOCK_COMMENT.matcher(trimmed);
                if (blockM.find()) {
                    comment = blockM.group(1).trim();
                }
            }
            if (comment == null || comment.isBlank()) {
                continue;
            }
            Matcher colM = MYSQL_CREATE_COLUMN_LINE.matcher(trimmed);
            if (!colM.matches()) {
                continue;
            }
            String colName = colM.group(1) != null ? colM.group(1)
                : (colM.group(2) != null ? colM.group(2) : colM.group(3));
            if (colName == null || colName.isBlank()) {
                continue;
            }
            if (DDL_CONSTRAINT_PREFIXES.contains(colName.toLowerCase(Locale.ROOT))) {
                continue;
            }
            result.put(colName.trim().toLowerCase(Locale.ROOT), comment);
        }
        return result;
    }

    /**
     * Classifies whether a database exception indicates insufficient metadata / catalog permissions.
     */
    public static boolean isPermissionDeniedError(@Nullable Throwable ex) {
        Throwable cur = ex;
        int depth = 0;
        while (cur != null && depth++ < 8) {
            if (cur instanceof SQLException sqlEx) {
                int code = sqlEx.getErrorCode();
                // MySQL 1044/1045/1142/1143/1227, Oracle 942/1031, SQL Server 229/297
                if (code == 1044 || code == 1045 || code == 1142 || code == 1143 || code == 1227
                    || code == 942 || code == 1031 || code == 229 || code == 297) {
                    return true;
                }
                String state = sqlEx.getSQLState();
                if ("42501".equals(state) || "28000".equals(state)) {
                    return true;
                }
            }
            String msg = cur.getMessage();
            if (msg != null) {
                String lower = msg.toLowerCase(Locale.ROOT);
                if (lower.contains("access denied")
                    || lower.contains("permission denied")
                    || lower.contains("command denied")
                    || lower.contains("insufficient privileges")
                    || lower.contains("not authorized")
                    || lower.contains("privilege")
                    || lower.contains("ora-01031")
                    || lower.contains("ora-00942")) {
                    return true;
                }
            }
            cur = cur.getCause();
        }
        return false;
    }

    public static void putComment(@NotNull Map<String, Map<String, String>> commentsByTableAndColumn,
                                  @Nullable String tableName,
                                  @Nullable String columnName,
                                  @Nullable String comment) {
        if (tableName == null || tableName.isBlank()
            || columnName == null || columnName.isBlank()
            || comment == null || comment.isBlank()) {
            return;
        }
        String normTable = tableName.trim().toLowerCase(Locale.ROOT);
        String normCol = columnName.trim().toLowerCase(Locale.ROOT);
        commentsByTableAndColumn
            .computeIfAbsent(normTable, k -> new LinkedHashMap<>())
            .putIfAbsent(normCol, comment.trim());
    }

    private static int findMatchingBodyCloseParen(@NotNull String ddl, int openParen) {
        if (openParen < 0) {
            return -1;
        }
        int depth = 0;
        boolean inSingle = false;
        boolean inDouble = false;
        boolean inBacktick = false;
        for (int i = openParen; i < ddl.length(); i++) {
            char ch = ddl.charAt(i);
            if (inSingle) {
                if (ch == '\\' && i + 1 < ddl.length()) {
                    i++;
                } else if (ch == '\'') {
                    if (i + 1 < ddl.length() && ddl.charAt(i + 1) == '\'') {
                        i++;
                    } else {
                        inSingle = false;
                    }
                }
            } else if (inDouble) {
                if (ch == '\\' && i + 1 < ddl.length()) {
                    i++;
                } else if (ch == '"') {
                    inDouble = false;
                }
            } else if (inBacktick) {
                if (ch == '`') {
                    inBacktick = false;
                }
            } else {
                if (ch == '\'') {
                    inSingle = true;
                } else if (ch == '"') {
                    inDouble = true;
                } else if (ch == '`') {
                    inBacktick = true;
                } else if (ch == '(') {
                    depth++;
                } else if (ch == ')') {
                    depth--;
                    if (depth == 0) {
                        return i;
                    }
                }
            }
        }
        return -1;
    }

    private static @NotNull List<String> splitTopLevelCommaItems(@NotNull String body) {
        List<String> items = new ArrayList<>();
        int depth = 0;
        boolean inSingle = false;
        boolean inDouble = false;
        boolean inBacktick = false;
        int start = 0;
        for (int i = 0; i < body.length(); i++) {
            char ch = body.charAt(i);
            if (inSingle) {
                if (ch == '\\' && i + 1 < body.length()) {
                    i++;
                } else if (ch == '\'') {
                    if (i + 1 < body.length() && body.charAt(i + 1) == '\'') {
                        i++;
                    } else {
                        inSingle = false;
                    }
                }
            } else if (inDouble) {
                if (ch == '\\' && i + 1 < body.length()) {
                    i++;
                } else if (ch == '"') {
                    inDouble = false;
                }
            } else if (inBacktick) {
                if (ch == '`') {
                    inBacktick = false;
                }
            } else {
                if (ch == '\'') {
                    inSingle = true;
                } else if (ch == '"') {
                    inDouble = true;
                } else if (ch == '`') {
                    inBacktick = true;
                } else if (ch == '(') {
                    depth++;
                } else if (ch == ')') {
                    depth = Math.max(0, depth - 1);
                } else if (ch == ',' && depth == 0) {
                    items.add(body.substring(start, i));
                    start = i + 1;
                }
            }
        }
        if (start < body.length()) {
            items.add(body.substring(start));
        }
        return items;
    }

    private static @NotNull String unquoteSqlString(@NotNull String quoted) {
        if (quoted.length() < 2) {
            return quoted;
        }
        char q = quoted.charAt(0);
        String inner = quoted.substring(1, quoted.length() - 1);
        StringBuilder sb = new StringBuilder(inner.length());
        for (int i = 0; i < inner.length(); i++) {
            char ch = inner.charAt(i);
            if (ch == '\\' && i + 1 < inner.length()) {
                char next = inner.charAt(++i);
                switch (next) {
                    case 'n' -> sb.append('\n');
                    case 'r' -> sb.append('\r');
                    case 't' -> sb.append('\t');
                    default -> sb.append(next);
                }
            } else if (ch == q && i + 1 < inner.length() && inner.charAt(i + 1) == q) {
                sb.append(q);
                i++;
            } else {
                sb.append(ch);
            }
        }
        return sb.toString();
    }

    private static @NotNull String quoteBacktickTarget(@Nullable String schemaName, @NotNull String tableName) {
        String tbl = "`" + tableName.trim().replace("`", "``") + "`";
        String cleanSchema = blankToNull(schemaName);
        if (cleanSchema == null) {
            return tbl;
        }
        return "`" + cleanSchema.replace("`", "``") + "`." + tbl;
    }

    private static @NotNull String buildSqlStringInList(@NotNull List<String> items, boolean lower) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            String v = lower ? items.get(i).toLowerCase(Locale.ROOT) : items.get(i);
            sb.append(sqlStringLiteral(v));
        }
        return sb.toString();
    }

    private static @NotNull String buildSqlStringInListUpper(@NotNull List<String> items) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < items.size(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(sqlStringLiteral(items.get(i).toUpperCase(Locale.ROOT)));
        }
        return sb.toString();
    }

    private static @NotNull String sqlStringLiteral(@NotNull String value) {
        return "'" + value.replace("'", "''") + "'";
    }

    private static @NotNull List<String> deduplicateNonBlank(@NotNull Collection<String> raw) {
        Set<String> seen = new LinkedHashSet<>();
        List<String> out = new ArrayList<>();
        for (String s : raw) {
            if (s == null || s.isBlank()) {
                continue;
            }
            String trimmed = s.trim();
            if (seen.add(trimmed.toLowerCase(Locale.ROOT))) {
                out.add(trimmed);
            }
        }
        return out;
    }

    private static @Nullable String blankToNull(@Nullable String s) {
        if (s == null) {
            return null;
        }
        String trimmed = s.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
