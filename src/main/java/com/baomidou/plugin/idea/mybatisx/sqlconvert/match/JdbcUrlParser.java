package com.baomidou.plugin.idea.mybatisx.sqlconvert.match;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure-Java parser for common JDBC URLs (MySQL, MariaDB, PostgreSQL, Oracle, SQL Server,
 * Dameng, OceanBase, Kingbase, Doris, StarRocks, ClickHouse, DB2, H2, SQLite).
 * Extracts normalized DBMS type, host, port, database/catalog name, and optional schema parameter.
 */
public final class JdbcUrlParser {

    private static final Pattern GENERIC_SLASH_URL = Pattern.compile(
        "^jdbc:(?:[a-z0-9_+.-]+:)*([a-z0-9_+-]+):(?://|//[^@]*@)([^/?;]+)(?:/([^?;]*))?(?:[?;](.*))?$",
        Pattern.CASE_INSENSITIVE
    );

    private static final Pattern ORACLE_THIN_SLASH = Pattern.compile(
        "^jdbc:oracle:[^:]*:@//([^/?:;]+)(?::(\\d+))?/([^?;]+)(?:[?;](.*))?$",
        Pattern.CASE_INSENSITIVE
    );

    private static final Pattern ORACLE_THIN_SID = Pattern.compile(
        "^jdbc:oracle:[^:]*:@([^/?:;]+)(?::(\\d+))?:([^?;]+)(?:[?;](.*))?$",
        Pattern.CASE_INSENSITIVE
    );

    private static final Pattern SQLSERVER_URL = Pattern.compile(
        "^jdbc:sqlserver://([^/;]+)(?:;(.*))?$",
        Pattern.CASE_INSENSITIVE
    );

    private static final Pattern H2_URL = Pattern.compile(
        "^jdbc:h2:(?:mem:|file:|tcp://[^/]+/|nio:|ssl://[^/]+/)?([^;?#]+)(?:;(.*))?$",
        Pattern.CASE_INSENSITIVE
    );

    private static final Pattern SQLITE_URL = Pattern.compile(
        "^jdbc:sqlite:([^?#]+)",
        Pattern.CASE_INSENSITIVE
    );

    private static final Pattern PARAM_KV = Pattern.compile("([a-zA-Z0-9_.-]+)=([^&;]+)");

    private JdbcUrlParser() {
    }

    public record ParsedJdbcUrl(@NotNull String rawUrl,
                                @NotNull String dbms,
                                @Nullable String host,
                                @Nullable Integer port,
                                @Nullable String database,
                                @Nullable String schema) {

        public @Nullable String normalizedHost() {
            return normalizeHost(host);
        }

        public @Nullable Integer effectivePort() {
            return port != null ? port : defaultPortForDbms(dbms);
        }
    }

    public static @Nullable ParsedJdbcUrl parse(@Nullable String rawUrl) {
        if (rawUrl == null) {
            return null;
        }
        String trimmed = rawUrl.trim();
        if (trimmed.isEmpty() || !trimmed.regionMatches(true, 0, "jdbc:", 0, 5)) {
            return null;
        }
        // Strip common JDBC proxy/wrapper prefixes (p6spy, log4jdbc, spy, aws-wrapper, etc.)
        String cleaned = stripWrapperPrefixes(trimmed);

        // 1. SQL Server: jdbc:sqlserver://host:1433;databaseName=mydb
        Matcher sqlServerMatcher = SQLSERVER_URL.matcher(cleaned);
        if (sqlServerMatcher.matches()) {
            HostPort hp = parseFirstHostPort(sqlServerMatcher.group(1));
            String params = sqlServerMatcher.group(2);
            String db = findParam(params, "databaseName", "database");
            String schema = findParam(params, "currentSchema", "schema");
            return new ParsedJdbcUrl(trimmed, "sqlserver", hp.host, hp.port, cleanName(db), cleanName(schema));
        }

        // 2. Oracle thin: @//host:1521/service or @host:1521:sid
        Matcher oracleSlash = ORACLE_THIN_SLASH.matcher(cleaned);
        if (oracleSlash.matches()) {
            String host = cleanName(oracleSlash.group(1));
            Integer port = parsePort(oracleSlash.group(2));
            String service = cleanName(oracleSlash.group(3));
            String schema = findParam(oracleSlash.group(4), "currentSchema", "schema");
            return new ParsedJdbcUrl(trimmed, "oracle", host, port, service, cleanName(schema));
        }
        Matcher oracleSid = ORACLE_THIN_SID.matcher(cleaned);
        if (oracleSid.matches()) {
            String host = cleanName(oracleSid.group(1));
            Integer port = parsePort(oracleSid.group(2));
            String sid = cleanName(oracleSid.group(3));
            String schema = findParam(oracleSid.group(4), "currentSchema", "schema");
            return new ParsedJdbcUrl(trimmed, "oracle", host, port, sid, cleanName(schema));
        }

        // 3. H2
        Matcher h2Matcher = H2_URL.matcher(cleaned);
        if (h2Matcher.matches()) {
            String path = h2Matcher.group(1);
            String params = h2Matcher.group(2);
            String db = extractLastPathSegment(path);
            String schema = findParam(params, "SCHEMA", "currentSchema");
            return new ParsedJdbcUrl(trimmed, "h2", "localhost", null, cleanName(db), cleanName(schema));
        }

        // 4. SQLite
        Matcher sqliteMatcher = SQLITE_URL.matcher(cleaned);
        if (sqliteMatcher.matches()) {
            String db = extractLastPathSegment(sqliteMatcher.group(1));
            return new ParsedJdbcUrl(trimmed, "sqlite", "localhost", null, cleanName(db), null);
        }

        // 5. Generic slash-based JDBC URLs (MySQL, MariaDB, PostgreSQL, DM, OceanBase, ClickHouse, DB2, etc.)
        Matcher generic = GENERIC_SLASH_URL.matcher(cleaned);
        if (generic.matches()) {
            String rawDriver = generic.group(1);
            String dbms = normalizeDbms(rawDriver, cleaned);
            HostPort hp = parseFirstHostPort(generic.group(2));
            String dbPath = generic.group(3);
            String params = generic.group(4);

            String database = cleanName(dbPath);
            if (database != null && database.contains("/")) {
                database = cleanName(database.substring(0, database.indexOf('/')));
            }
            if (database == null) {
                database = cleanName(findParam(params, "databaseName", "database", "db"));
            }
            String schema = cleanName(findParam(params, "currentSchema", "schema", "searchPath"));
            if ("dm".equals(dbms) && schema == null && database != null) {
                // Dameng commonly puts schema name in the URL path segment
                schema = database;
            }
            return new ParsedJdbcUrl(trimmed, dbms, hp.host, hp.port, database, schema);
        }

        return null;
    }

    public static @NotNull String normalizeDbms(@Nullable String raw, @Nullable String urlHint) {
        String s = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if (s.contains("mysql") || s.contains("cobar") || s.contains("tidb")) {
            return "mysql";
        }
        if (s.contains("maria")) {
            return "mariadb";
        }
        if (s.contains("oceanbase")) {
            return "mysql";
        }
        if (s.contains("doris")) {
            return "doris";
        }
        if (s.contains("starrocks")) {
            return "starrocks";
        }
        if (s.contains("postgres") || s.contains("kingbase") || s.contains("opengauss") || s.contains("gauss")) {
            return "postgresql";
        }
        if (s.contains("oracle")) {
            return "oracle";
        }
        if (s.contains("sqlserver") || s.contains("mssql") || s.contains("jtds")) {
            return "sqlserver";
        }
        if (s.equals("dm") || s.contains("dameng")) {
            return "dm";
        }
        if (s.contains("clickhouse")) {
            return "clickhouse";
        }
        if (s.contains("db2")) {
            return "db2";
        }
        if (s.contains("sqlite")) {
            return "sqlite";
        }
        if (s.equals("h2")) {
            return "h2";
        }
        if (urlHint != null) {
            String lower = urlHint.toLowerCase(Locale.ROOT);
            if (lower.contains(":mysql")) {
                return "mysql";
            }
            if (lower.contains(":mariadb")) {
                return "mariadb";
            }
            if (lower.contains(":postgres")) {
                return "postgresql";
            }
            if (lower.contains(":oracle")) {
                return "oracle";
            }
            if (lower.contains(":sqlserver")) {
                return "sqlserver";
            }
            if (lower.contains(":dm:")) {
                return "dm";
            }
        }
        return s;
    }

    public static boolean areDbmsCompatible(@Nullable String a, @Nullable String b) {
        if (a == null || a.isBlank() || b == null || b.isBlank()) {
            return false;
        }
        String na = normalizeDbms(a, null);
        String nb = normalizeDbms(b, null);
        if (na.equals(nb)) {
            return true;
        }
        // MySQL-protocol compatible family
        return isMysqlFamily(na) && isMysqlFamily(nb);
    }

    private static boolean isMysqlFamily(@NotNull String dbms) {
        return "mysql".equals(dbms) || "mariadb".equals(dbms) || "doris".equals(dbms) || "starrocks".equals(dbms);
    }

    public static @Nullable String normalizeHost(@Nullable String host) {
        if (host == null) {
            return null;
        }
        String trimmed = host.trim().toLowerCase(Locale.ROOT);
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
            trimmed = trimmed.substring(1, trimmed.length() - 1);
        }
        if ("127.0.0.1".equals(trimmed) || "::1".equals(trimmed) || "0:0:0:0:0:0:0:1".equals(trimmed)) {
            return "localhost";
        }
        return trimmed;
    }

    public static @Nullable Integer defaultPortForDbms(@Nullable String dbms) {
        if (dbms == null) {
            return null;
        }
        return switch (dbms) {
            case "mysql", "mariadb" -> 3306;
            case "postgresql" -> 5432;
            case "oracle" -> 1521;
            case "sqlserver" -> 1433;
            case "dm" -> 5236;
            case "db2" -> 50000;
            case "clickhouse" -> 8123;
            case "doris", "starrocks" -> 9030;
            default -> null;
        };
    }

    private static @NotNull String stripWrapperPrefixes(@NotNull String url) {
        String current = url;
        String[] wrappers = {
            "jdbc:p6spy:",
            "jdbc:log4jdbc:",
            "jdbc:spy:",
            "jdbc:aws-wrapper:",
            "jdbc:tc:"
        };
        boolean changed = true;
        while (changed) {
            changed = false;
            for (String w : wrappers) {
                if (current.regionMatches(true, 0, w, 0, w.length())) {
                    current = "jdbc:" + current.substring(w.length());
                    changed = true;
                }
            }
        }
        // Strip sub-protocols like jdbc:mysql:replication:// or jdbc:mysql:loadbalance://
        current = current.replaceFirst("(?i)^(jdbc:(?:mysql|mariadb|postgresql)):(?:replication|loadbalance|failover)://", "$1://");
        return current;
    }

    private static @NotNull HostPort parseFirstHostPort(@NotNull String authority) {
        String first = authority;
        int comma = first.indexOf(',');
        if (comma >= 0) {
            first = first.substring(0, comma);
        }
        int at = first.lastIndexOf('@');
        if (at >= 0) {
            first = first.substring(at + 1);
        }
        first = first.trim();
        if (first.startsWith("[")) {
            int close = first.indexOf(']');
            if (close > 0) {
                String host = first.substring(1, close);
                Integer port = null;
                if (close + 1 < first.length() && first.charAt(close + 1) == ':') {
                    port = parsePort(first.substring(close + 2));
                }
                return new HostPort(cleanName(host), port);
            }
        }
        int colon = first.lastIndexOf(':');
        if (colon > 0) {
            String portPart = first.substring(colon + 1);
            Integer port = parsePort(portPart);
            if (port != null) {
                return new HostPort(cleanName(first.substring(0, colon)), port);
            }
        }
        return new HostPort(cleanName(first), null);
    }

    private static @Nullable Integer parsePort(@Nullable String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            int val = Integer.parseInt(text.trim());
            return (val > 0 && val <= 65535) ? val : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static @Nullable String findParam(@Nullable String queryString, String... keys) {
        if (queryString == null || queryString.isBlank()) {
            return null;
        }
        Matcher m = PARAM_KV.matcher(queryString);
        while (m.find()) {
            String k = m.group(1);
            String v = m.group(2);
            for (String target : keys) {
                if (target.equalsIgnoreCase(k)) {
                    String decoded = urlDecodeSafe(v);
                    int comma = decoded.indexOf(',');
                    if (comma >= 0) {
                        decoded = decoded.substring(0, comma);
                    }
                    return decoded;
                }
            }
        }
        return null;
    }

    private static @NotNull String urlDecodeSafe(@NotNull String value) {
        try {
            return URLDecoder.decode(value, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ignored) {
            return value;
        }
    }

    private static @Nullable String extractLastPathSegment(@Nullable String path) {
        if (path == null || path.isBlank()) {
            return null;
        }
        String normalized = path.replace('\\', '/');
        int slash = normalized.lastIndexOf('/');
        String seg = slash >= 0 ? normalized.substring(slash + 1) : normalized;
        int dot = seg.lastIndexOf('.');
        if (dot > 0 && (seg.endsWith(".db") || seg.endsWith(".sqlite") || seg.endsWith(".sqlite3") || seg.endsWith(".mv.db"))) {
            seg = seg.substring(0, dot);
        }
        return seg;
    }

    private static @Nullable String cleanName(@Nullable String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = urlDecodeSafe(raw.trim());
        if (trimmed.isEmpty() || trimmed.contains("${")) {
            return null;
        }
        return trimmed;
    }

    private record HostPort(@Nullable String host, @Nullable Integer port) {
    }
}
