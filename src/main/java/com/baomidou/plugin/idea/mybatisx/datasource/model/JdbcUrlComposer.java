package com.baomidou.plugin.idea.mybatisx.datasource.model;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.JdbcUrlParser;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure-Java JDBC URL assembler, default URL parameter merger, and host:port rewriter for
 * SSH tunnels and local network proxy relays.
 */
public final class JdbcUrlComposer {

    private static final Pattern GENERIC_SLASH_HOST = Pattern.compile(
        "^(jdbc:(?:[a-zA-Z0-9_+.-]+:)*//(?:[^/@?#]+@)?)(\\[[^\\]]+\\]|[^/?;:,]+)(?::(\\d+))?(.*)$",
        Pattern.CASE_INSENSITIVE
    );

    private static final Pattern ORACLE_THIN_SLASH = Pattern.compile(
        "^(jdbc:oracle:[^:]*:@//)(\\[[^\\]]+\\]|[^/?:;]+)(?::(\\d+))?(/.*)$",
        Pattern.CASE_INSENSITIVE
    );

    private static final Pattern ORACLE_THIN_SID = Pattern.compile(
        "^(jdbc:oracle:[^:]*:@)(\\[[^\\]]+\\]|[^/?:;]+)(?::(\\d+))?(:.*)$",
        Pattern.CASE_INSENSITIVE
    );

    private static final Pattern SQLSERVER_HOST = Pattern.compile(
        "^(jdbc:sqlserver://)(\\[[^\\]]+\\]|[^/;]+)(.*)$",
        Pattern.CASE_INSENSITIVE
    );

    private JdbcUrlComposer() {
    }

    public record HostPort(@NotNull String host, int port) {
    }

    /**
     * Composes the full effective JDBC URL for the given DataSource configuration by:
     * <ol>
     *   <li>Building the base URL from structured fields or {@code customJdbcUrl}</li>
     *   <li>Starting with enabled global default parameters (when {@code applyDefaultUrlParams} is true)</li>
     *   <li>Applying per-DataSource URL parameters (overrides value or disables a global default)</li>
     *   <li>Preserving any inline parameters present in {@code customJdbcUrl} with highest precedence</li>
     * </ol>
     */
    public static @NotNull String composeEffectiveUrl(@NotNull MybatisXDataSourceConfig config,
                                                      @Nullable List<UrlParamEntry> globalDefaultParams) {
        DbmsType dbms = config.getDbmsTypeOption();
        String rawBase = config.isUseCustomUrl()
            ? config.getCustomJdbcUrl()
            : buildBaseUrl(dbms, config.getHost(), config.getPort(), config.getDatabase(), config.getOracleConnectionMode());
        if (rawBase.isBlank()) {
            return "";
        }

        DbmsType effectiveDbms = dbms == DbmsType.CUSTOM ? DbmsType.detectFromUrl(rawBase) : dbms;
        DbmsType.UrlParamSyntax syntax = resolveParamSyntax(effectiveDbms, rawBase);

        SplitUrl split = splitBaseAndParams(rawBase, syntax);
        Map<String, ParamSlot> merged = new LinkedHashMap<>();

        // For structured URLs (e.g. SQL Server ;databaseName=...), keep base structural params first
        if (!config.isUseCustomUrl()) {
            for (ParamSlot baseParam : split.inlineParams()) {
                putParam(merged, baseParam.key(), baseParam.value());
            }
        }

        // 1. Global defaults for this DBMS
        if (config.isApplyDefaultUrlParams()) {
            List<UrlParamEntry> defaults = globalDefaultParams != null
                ? globalDefaultParams
                : effectiveDbms.buildBuiltInDefaultUrlParams();
            for (UrlParamEntry entry : defaults) {
                if (entry == null || !entry.isEnabled() || entry.getKey().isBlank()) {
                    continue;
                }
                putParam(merged, entry.getKey(), entry.getValue());
            }
        }

        // 2. Per-DataSource overrides (a disabled entry explicitly suppresses an inherited default)
        for (UrlParamEntry entry : config.getUrlParams()) {
            if (entry == null || entry.getKey().isBlank()) {
                continue;
            }
            String normKey = entry.getKey().trim().toLowerCase(Locale.ROOT);
            if (!entry.isEnabled()) {
                merged.remove(normKey);
            } else {
                putParam(merged, entry.getKey(), entry.getValue());
            }
        }

        // 3. Inline parameters already written in customJdbcUrl (highest precedence)
        if (config.isUseCustomUrl()) {
            for (ParamSlot inline : split.inlineParams()) {
                putParam(merged, inline.key(), inline.value());
            }
        }

        return formatWithParams(split.baseUrl(), syntax, new ArrayList<>(merged.values()));
    }

    /**
     * Composes the effective JDBC URL and masks any embedded credentials or sensitive parameter values.
     */
    public static @NotNull String composeMaskedDisplayUrl(@NotNull MybatisXDataSourceConfig config,
                                                          @Nullable List<UrlParamEntry> globalDefaultParams) {
        return SecretMasker.maskJdbcUrl(composeEffectiveUrl(config, globalDefaultParams));
    }

    /**
     * Builds a clean base JDBC URL (without query parameters) from structured fields.
     */
    public static @NotNull String buildBaseUrl(@NotNull DbmsType dbms,
                                               @Nullable String host,
                                               int port,
                                               @Nullable String database,
                                               @Nullable String oracleConnectionMode) {
        String h = host == null || host.isBlank() ? "localhost" : host.trim();
        int effectivePort = port > 0 ? port : dbms.getDefaultPort();
        String db = database == null ? "" : database.trim();
        String hostPort = formatHostPort(h, effectivePort);

        return switch (dbms) {
            case MYSQL, TIDB, DORIS, STARROCKS -> "jdbc:mysql://" + hostPort + (db.isEmpty() ? "" : "/" + db);
            case MARIADB -> "jdbc:mariadb://" + hostPort + (db.isEmpty() ? "" : "/" + db);
            case POSTGRESQL -> "jdbc:postgresql://" + hostPort + "/" + (db.isEmpty() ? "postgres" : db);
            case ORACLE -> {
                String target = db.isEmpty() ? "orcl" : db;
                if (MybatisXDataSourceConfig.ORACLE_MODE_SID.equalsIgnoreCase(oracleConnectionMode)) {
                    yield "jdbc:oracle:thin:@" + hostPort + ":" + target;
                }
                yield "jdbc:oracle:thin:@//" + hostPort + "/" + target;
            }
            case SQLSERVER -> "jdbc:sqlserver://" + hostPort + (db.isEmpty() ? "" : ";databaseName=" + db);
            case DM -> "jdbc:dm://" + hostPort + (db.isEmpty() ? "" : "/" + db);
            case KINGBASE -> "jdbc:kingbase8://" + hostPort + "/" + (db.isEmpty() ? "test" : db);
            case OCEANBASE -> "jdbc:oceanbase://" + hostPort + (db.isEmpty() ? "" : "/" + db);
            case CLICKHOUSE -> "jdbc:clickhouse://" + hostPort + (db.isEmpty() ? "" : "/" + db);
            case DB2 -> "jdbc:db2://" + hostPort + "/" + (db.isEmpty() ? "sample" : db);
            case SQLITE -> "jdbc:sqlite:" + (db.isEmpty() ? ":memory:" : db);
            case H2 -> {
                if (db.startsWith("mem:") || db.startsWith("file:") || db.startsWith("tcp:") || db.startsWith("ssl:")) {
                    yield "jdbc:h2:" + db;
                }
                if (host != null && !host.isBlank() && !"localhost".equalsIgnoreCase(h) && effectivePort > 0) {
                    yield "jdbc:h2:tcp://" + hostPort + "/" + (db.isEmpty() ? "~/test" : db);
                }
                yield "jdbc:h2:" + (db.isEmpty() ? "mem:test" : db);
            }
            case CUSTOM -> "";
        };
    }

    /**
     * Resolves the real remote database host and port for SSH port forwarding or local proxy relay.
     * Returns {@code null} for file-based/in-memory URLs (SQLite, embedded H2) or unparseable URLs.
     */
    public static @Nullable HostPort resolveTargetHostPort(@NotNull MybatisXDataSourceConfig config) {
        DbmsType dbms = config.getDbmsTypeOption();
        if (!config.isUseCustomUrl()) {
            if (dbms == DbmsType.SQLITE) {
                return null;
            }
            String host = config.getHost();
            int port = config.getPort() > 0 ? config.getPort() : dbms.getDefaultPort();
            if (host.isBlank() || port <= 0) {
                return null;
            }
            return new HostPort(stripIpv6Brackets(host), port);
        }
        JdbcUrlParser.ParsedJdbcUrl parsed = JdbcUrlParser.parse(config.getCustomJdbcUrl());
        if (parsed == null || parsed.host() == null || parsed.host().isBlank()) {
            return null;
        }
        if ("sqlite".equals(parsed.dbms())) {
            return null;
        }
        Integer port = parsed.effectivePort();
        if (port == null || port <= 0) {
            int fallback = dbms.getDefaultPort();
            if (fallback <= 0) {
                return null;
            }
            port = fallback;
        }
        return new HostPort(stripIpv6Brackets(parsed.host()), port);
    }

    /**
     * Rewrites the target host and port in a JDBC URL (typically to {@code 127.0.0.1:<localPort>}
     * when routing through an SSH tunnel or local proxy relay), preserving protocol, database,
     * and all URL parameters verbatim.
     */
    public static @NotNull String rewriteHostPort(@NotNull String jdbcUrl,
                                                  @NotNull String newHost,
                                                  int newPort) {
        String replacement = formatHostPort(newHost, newPort);

        Matcher sqlServer = SQLSERVER_HOST.matcher(jdbcUrl);
        if (sqlServer.matches()) {
            return sqlServer.group(1) + replacement + sqlServer.group(3);
        }

        Matcher oracleSlash = ORACLE_THIN_SLASH.matcher(jdbcUrl);
        if (oracleSlash.matches()) {
            return oracleSlash.group(1) + replacement + oracleSlash.group(4);
        }

        Matcher oracleSid = ORACLE_THIN_SID.matcher(jdbcUrl);
        if (oracleSid.matches()) {
            return oracleSid.group(1) + replacement + oracleSid.group(4);
        }

        Matcher generic = GENERIC_SLASH_HOST.matcher(jdbcUrl);
        if (generic.matches()) {
            return generic.group(1) + replacement + generic.group(4);
        }

        return jdbcUrl;
    }

    /**
     * Builds a sample URL preview for the Global Default URL Parameters settings page.
     */
    public static @NotNull String buildSamplePreviewUrl(@NotNull DbmsType dbms,
                                                        @NotNull List<UrlParamEntry> defaultParams) {
        MybatisXDataSourceConfig sample = MybatisXDataSourceConfig.createDefault("sample", dbms);
        if (dbms == DbmsType.CUSTOM) {
            sample.setUseCustomUrl(true);
            sample.setCustomJdbcUrl("jdbc:custom://127.0.0.1:3306/demo_db");
        } else if (dbms == DbmsType.SQLITE) {
            sample.setDatabase("/path/to/demo.db");
        } else if (dbms == DbmsType.H2) {
            sample.setDatabase("mem:demo_db");
        } else {
            sample.setHost("127.0.0.1");
            sample.setPort(dbms.getDefaultPort());
            sample.setDatabase(dbms == DbmsType.ORACLE ? "orcl" : "demo_db");
        }
        return composeMaskedDisplayUrl(sample, defaultParams);
    }

    private static @NotNull DbmsType.UrlParamSyntax resolveParamSyntax(@NotNull DbmsType dbms, @NotNull String rawUrl) {
        if (dbms == DbmsType.SQLSERVER || dbms == DbmsType.H2) {
            return DbmsType.UrlParamSyntax.SEMICOLON;
        }
        if (dbms == DbmsType.DB2) {
            return DbmsType.UrlParamSyntax.DB2_COLON;
        }
        if (dbms == DbmsType.CUSTOM && !rawUrl.contains("?") && rawUrl.contains(";")) {
            return DbmsType.UrlParamSyntax.SEMICOLON;
        }
        return DbmsType.UrlParamSyntax.QUERY;
    }

    private static @NotNull SplitUrl splitBaseAndParams(@NotNull String rawUrl,
                                                        @NotNull DbmsType.UrlParamSyntax syntax) {
        List<ParamSlot> params = new ArrayList<>();
        if (syntax == DbmsType.UrlParamSyntax.QUERY) {
            int qIdx = rawUrl.indexOf('?');
            if (qIdx < 0) {
                return new SplitUrl(rawUrl, params);
            }
            String base = rawUrl.substring(0, qIdx);
            parseParamSegments(rawUrl.substring(qIdx + 1), "&", params);
            return new SplitUrl(base, params);
        }
        if (syntax == DbmsType.UrlParamSyntax.SEMICOLON) {
            int semiIdx = rawUrl.indexOf(';');
            if (semiIdx < 0) {
                return new SplitUrl(rawUrl, params);
            }
            String base = rawUrl.substring(0, semiIdx);
            parseParamSegments(rawUrl.substring(semiIdx + 1), ";", params);
            return new SplitUrl(base, params);
        }
        // DB2_COLON: jdbc:db2://host:50000/db:key1=val1;key2=val2;
        int slashIdx = rawUrl.indexOf("://");
        int dbSlash = slashIdx >= 0 ? rawUrl.indexOf('/', slashIdx + 3) : -1;
        int colonIdx = dbSlash >= 0 ? rawUrl.indexOf(':', dbSlash) : -1;
        if (colonIdx < 0) {
            return new SplitUrl(rawUrl, params);
        }
        String base = rawUrl.substring(0, colonIdx);
        parseParamSegments(rawUrl.substring(colonIdx + 1), ";", params);
        return new SplitUrl(base, params);
    }

    private static void parseParamSegments(@NotNull String paramString,
                                           @NotNull String delimiterRegex,
                                           @NotNull List<ParamSlot> out) {
        if (paramString.isBlank()) {
            return;
        }
        for (String seg : paramString.split(delimiterRegex)) {
            if (seg.isBlank()) {
                continue;
            }
            int eq = seg.indexOf('=');
            if (eq > 0) {
                String k = seg.substring(0, eq).trim();
                String v = seg.substring(eq + 1).trim();
                if (!k.isEmpty()) {
                    out.add(new ParamSlot(k, v));
                }
            }
        }
    }

    private static void putParam(@NotNull Map<String, ParamSlot> target,
                                 @NotNull String key,
                                 @Nullable String value) {
        String cleanKey = key.trim();
        if (cleanKey.isEmpty()) {
            return;
        }
        String normKey = cleanKey.toLowerCase(Locale.ROOT);
        target.put(normKey, new ParamSlot(cleanKey, value == null ? "" : value.trim()));
    }

    private static @NotNull String formatWithParams(@NotNull String baseUrl,
                                                    @NotNull DbmsType.UrlParamSyntax syntax,
                                                    @NotNull List<ParamSlot> params) {
        if (params.isEmpty()) {
            return baseUrl;
        }
        StringBuilder sb = new StringBuilder(baseUrl);
        switch (syntax) {
            case QUERY -> {
                sb.append('?');
                for (int i = 0; i < params.size(); i++) {
                    if (i > 0) sb.append('&');
                    sb.append(params.get(i).key()).append('=').append(params.get(i).value());
                }
            }
            case SEMICOLON -> {
                for (ParamSlot p : params) {
                    sb.append(';').append(p.key()).append('=').append(p.value());
                }
            }
            case DB2_COLON -> {
                sb.append(':');
                for (ParamSlot p : params) {
                    sb.append(p.key()).append('=').append(p.value()).append(';');
                }
            }
        }
        return sb.toString();
    }

    private static @NotNull String formatHostPort(@NotNull String host, int port) {
        String trimmed = host.trim();
        boolean ipv6Literal = trimmed.contains(":") && !trimmed.startsWith("[");
        String formattedHost = ipv6Literal ? "[" + trimmed + "]" : trimmed;
        return port > 0 ? formattedHost + ":" + port : formattedHost;
    }

    private static @NotNull String stripIpv6Brackets(@NotNull String host) {
        String trimmed = host.trim();
        if (trimmed.startsWith("[") && trimmed.endsWith("]") && trimmed.length() > 2) {
            return trimmed.substring(1, trimmed.length() - 1);
        }
        return trimmed;
    }

    private record ParamSlot(@NotNull String key, @NotNull String value) {
    }

    private record SplitUrl(@NotNull String baseUrl, @NotNull List<ParamSlot> inlineParams) {
    }
}
