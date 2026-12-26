package com.baomidou.plugin.idea.mybatisx.datasource.model;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Built-in DBMS presets for MyBatisX standalone data sources, including default ports,
 * JDBC driver metadata, formatter dialect mapping, URL parameter syntax, and sensible
 * built-in default URL parameters.
 */
public enum DbmsType {

    MYSQL(
        "MySQL",
        "mysql",
        3306,
        "com.mysql.cj.jdbc.Driver",
        List.of("com.mysql.jdbc.Driver"),
        "com.mysql", "mysql-connector-j", "8.4.0",
        List.of("mysql-connector-j", "mysql-connector-java"),
        UrlParamSyntax.QUERY,
        false
    ),
    MARIADB(
        "MariaDB",
        "mariadb",
        3306,
        "org.mariadb.jdbc.Driver",
        List.of("com.mysql.cj.jdbc.Driver"),
        "org.mariadb.jdbc", "mariadb-java-client", "3.4.1",
        List.of("mariadb-java-client"),
        UrlParamSyntax.QUERY,
        false
    ),
    POSTGRESQL(
        "PostgreSQL",
        "postgresql",
        5432,
        "org.postgresql.Driver",
        List.of(),
        "org.postgresql", "postgresql", "42.7.4",
        List.of("postgresql-"),
        UrlParamSyntax.QUERY,
        false
    ),
    ORACLE(
        "Oracle",
        "oracle",
        1521,
        "oracle.jdbc.OracleDriver",
        List.of("oracle.jdbc.driver.OracleDriver"),
        "com.oracle.database.jdbc", "ojdbc11", "23.5.0.24.07",
        List.of("ojdbc11", "ojdbc10", "ojdbc8", "ojdbc"),
        UrlParamSyntax.QUERY,
        false
    ),
    SQLSERVER(
        "SQL Server",
        "sqlserver",
        1433,
        "com.microsoft.sqlserver.jdbc.SQLServerDriver",
        List.of(),
        "com.microsoft.sqlserver", "mssql-jdbc", "12.8.1.jre11",
        List.of("mssql-jdbc", "sqljdbc"),
        UrlParamSyntax.SEMICOLON,
        false
    ),
    DM(
        "Dameng (达梦)",
        "dm",
        5236,
        "dm.jdbc.driver.DmDriver",
        List.of(),
        "com.dameng", "DmJdbcDriver18", "8.1.3.140",
        List.of("dmjdbcdriver", "dm8jdbcdriver"),
        UrlParamSyntax.QUERY,
        false
    ),
    KINGBASE(
        "KingbaseES (人大金仓)",
        "postgresql",
        54321,
        "com.kingbase8.Driver",
        List.of("org.postgresql.Driver"),
        null, null, null,
        List.of("kingbase8", "kingbase"),
        UrlParamSyntax.QUERY,
        false
    ),
    OCEANBASE(
        "OceanBase",
        "mysql",
        2881,
        "com.oceanbase.jdbc.Driver",
        List.of("com.mysql.cj.jdbc.Driver"),
        "com.oceanbase", "oceanbase-client", "2.4.11",
        List.of("oceanbase-client", "mysql-connector-j"),
        UrlParamSyntax.QUERY,
        false
    ),
    TIDB(
        "TiDB",
        "mysql",
        4000,
        "com.mysql.cj.jdbc.Driver",
        List.of("com.mysql.jdbc.Driver"),
        "com.mysql", "mysql-connector-j", "8.4.0",
        List.of("mysql-connector-j", "mysql-connector-java"),
        UrlParamSyntax.QUERY,
        false
    ),
    DORIS(
        "Apache Doris",
        "doris",
        9030,
        "com.mysql.cj.jdbc.Driver",
        List.of("com.mysql.jdbc.Driver"),
        "com.mysql", "mysql-connector-j", "8.4.0",
        List.of("mysql-connector-j", "mysql-connector-java"),
        UrlParamSyntax.QUERY,
        false
    ),
    STARROCKS(
        "StarRocks",
        "starrocks",
        9030,
        "com.mysql.cj.jdbc.Driver",
        List.of("com.mysql.jdbc.Driver"),
        "com.mysql", "mysql-connector-j", "8.4.0",
        List.of("mysql-connector-j", "mysql-connector-java"),
        UrlParamSyntax.QUERY,
        false
    ),
    CLICKHOUSE(
        "ClickHouse",
        "clickhouse",
        8123,
        "com.clickhouse.jdbc.ClickHouseDriver",
        List.of("ru.yandex.clickhouse.ClickHouseDriver"),
        "com.clickhouse", "clickhouse-jdbc", "0.6.5",
        List.of("clickhouse-jdbc"),
        UrlParamSyntax.QUERY,
        false
    ),
    DB2(
        "IBM DB2",
        "db2",
        50000,
        "com.ibm.db2.jcc.DB2Driver",
        List.of(),
        "com.ibm.db2", "jcc", "11.5.9.0",
        List.of("jcc-", "db2jcc"),
        UrlParamSyntax.DB2_COLON,
        false
    ),
    SQLITE(
        "SQLite",
        "sqlite",
        0,
        "org.sqlite.JDBC",
        List.of(),
        "org.xerial", "sqlite-jdbc", "3.46.1.3",
        List.of("sqlite-jdbc"),
        UrlParamSyntax.QUERY,
        true
    ),
    H2(
        "H2",
        "h2",
        9092,
        "org.h2.Driver",
        List.of(),
        "com.h2database", "h2", "2.3.232",
        List.of("h2-"),
        UrlParamSyntax.SEMICOLON,
        true
    ),
    CUSTOM(
        "Custom JDBC",
        "ansi",
        0,
        "",
        List.of(),
        null, null, null,
        List.of(),
        UrlParamSyntax.QUERY,
        false
    );

    public enum UrlParamSyntax {
        /** Standard {@code ?k1=v1&k2=v2} */
        QUERY,
        /** Semicolon-delimited {@code ;k1=v1;k2=v2} (SQL Server, H2) */
        SEMICOLON,
        /** DB2 colon-prefixed {@code :k1=v1;k2=v2;} */
        DB2_COLON
    }

    private final String displayName;
    private final String formatterDialect;
    private final int defaultPort;
    private final String driverClassName;
    private final List<String> fallbackDriverClasses;
    private final @Nullable String mavenGroupId;
    private final @Nullable String mavenArtifactId;
    private final @Nullable String mavenVersion;
    private final List<String> jarNameHints;
    private final UrlParamSyntax urlParamSyntax;
    private final boolean fileBased;

    DbmsType(@NotNull String displayName,
             @NotNull String formatterDialect,
             int defaultPort,
             @NotNull String driverClassName,
             @NotNull List<String> fallbackDriverClasses,
             @Nullable String mavenGroupId,
             @Nullable String mavenArtifactId,
             @Nullable String mavenVersion,
             @NotNull List<String> jarNameHints,
             @NotNull UrlParamSyntax urlParamSyntax,
             boolean fileBased) {
        this.displayName = displayName;
        this.formatterDialect = formatterDialect;
        this.defaultPort = defaultPort;
        this.driverClassName = driverClassName;
        this.fallbackDriverClasses = fallbackDriverClasses;
        this.mavenGroupId = mavenGroupId;
        this.mavenArtifactId = mavenArtifactId;
        this.mavenVersion = mavenVersion;
        this.jarNameHints = jarNameHints;
        this.urlParamSyntax = urlParamSyntax;
        this.fileBased = fileBased;
    }

    public @NotNull String getDisplayName() {
        return displayName;
    }

    public @NotNull String getFormatterDialect() {
        return formatterDialect;
    }

    public int getDefaultPort() {
        return defaultPort;
    }

    public @NotNull String getDriverClassName() {
        return driverClassName;
    }

    public @NotNull List<String> getFallbackDriverClasses() {
        return fallbackDriverClasses;
    }

    public @Nullable String getMavenGroupId() {
        return mavenGroupId;
    }

    public @Nullable String getMavenArtifactId() {
        return mavenArtifactId;
    }

    public @Nullable String getMavenVersion() {
        return mavenVersion;
    }

    public boolean supportsAutoDownload() {
        return mavenGroupId != null && mavenArtifactId != null && mavenVersion != null;
    }

    public @NotNull List<String> getJarNameHints() {
        return jarNameHints;
    }

    public @NotNull UrlParamSyntax getUrlParamSyntax() {
        return urlParamSyntax;
    }

    public boolean isFileBased() {
        return fileBased;
    }

    public boolean usesCatalogAsSchema() {
        return switch (this) {
            case MYSQL, MARIADB, TIDB, DORIS, STARROCKS, OCEANBASE, CLICKHOUSE -> true;
            default -> false;
        };
    }

    /**
     * Returns built-in sensible default JDBC URL parameters for this DBMS.
     */
    public @NotNull List<UrlParamEntry> buildBuiltInDefaultUrlParams() {
        List<UrlParamEntry> list = new ArrayList<>();
        switch (this) {
            case MYSQL, TIDB, DORIS, STARROCKS -> {
                list.add(new UrlParamEntry("useUnicode", "true", true));
                list.add(new UrlParamEntry("characterEncoding", "UTF-8", true));
                list.add(new UrlParamEntry("serverTimezone", "Asia/Shanghai", true));
                list.add(new UrlParamEntry("useSSL", "false", true));
                list.add(new UrlParamEntry("allowPublicKeyRetrieval", "true", true));
                list.add(new UrlParamEntry("connectTimeout", "10000", true));
                list.add(new UrlParamEntry("socketTimeout", "60000", true));
            }
            case MARIADB -> {
                list.add(new UrlParamEntry("useUnicode", "true", true));
                list.add(new UrlParamEntry("characterEncoding", "UTF-8", true));
                list.add(new UrlParamEntry("connectTimeout", "10000", true));
                list.add(new UrlParamEntry("socketTimeout", "60000", true));
            }
            case POSTGRESQL, KINGBASE -> {
                list.add(new UrlParamEntry("connectTimeout", "10", true));
                list.add(new UrlParamEntry("socketTimeout", "60", true));
                list.add(new UrlParamEntry("ApplicationName", "MybatisX", true));
            }
            case SQLSERVER -> {
                list.add(new UrlParamEntry("encrypt", "true", true));
                list.add(new UrlParamEntry("trustServerCertificate", "true", true));
                list.add(new UrlParamEntry("loginTimeout", "15", true));
            }
            case ORACLE -> {
                list.add(new UrlParamEntry("oracle.net.CONNECT_TIMEOUT", "10000", true));
            }
            case DM -> {
                list.add(new UrlParamEntry("useUnicode", "true", true));
                list.add(new UrlParamEntry("characterEncoding", "UTF-8", true));
                list.add(new UrlParamEntry("zeroDateTimeBehavior", "convertToNull", true));
            }
            case OCEANBASE -> {
                list.add(new UrlParamEntry("useUnicode", "true", true));
                list.add(new UrlParamEntry("characterEncoding", "UTF-8", true));
                list.add(new UrlParamEntry("useSSL", "false", true));
                list.add(new UrlParamEntry("connectTimeout", "10000", true));
                list.add(new UrlParamEntry("socketTimeout", "60000", true));
            }
            case CLICKHOUSE -> {
                list.add(new UrlParamEntry("connect_timeout", "10", true));
                list.add(new UrlParamEntry("socket_timeout", "60", true));
            }
            default -> {
            }
        }
        return list;
    }

    public static @NotNull DbmsType fromCode(@Nullable String code) {
        if (code == null || code.isBlank()) {
            return MYSQL;
        }
        String norm = code.trim().toUpperCase(Locale.ROOT);
        try {
            return DbmsType.valueOf(norm);
        } catch (IllegalArgumentException ignored) {
            return switch (norm) {
                case "POSTGRES", "PG", "PGSQL" -> POSTGRESQL;
                case "MSSQL", "TSQL" -> SQLSERVER;
                case "DAMENG" -> DM;
                case "KINGBASE8" -> KINGBASE;
                default -> MYSQL;
            };
        }
    }

    public static @NotNull DbmsType detectFromUrl(@Nullable String jdbcUrl) {
        if (jdbcUrl == null || jdbcUrl.isBlank()) {
            return CUSTOM;
        }
        String lower = jdbcUrl.trim().toLowerCase(Locale.ROOT);
        if (lower.contains(":mariadb:")) return MARIADB;
        if (lower.contains(":oceanbase:")) return OCEANBASE;
        if (lower.contains(":mysql:")) return MYSQL;
        if (lower.contains(":kingbase")) return KINGBASE;
        if (lower.contains(":postgresql:") || lower.contains(":postgres:")) return POSTGRESQL;
        if (lower.contains(":oracle:")) return ORACLE;
        if (lower.contains(":sqlserver:") || lower.contains(":jtds:")) return SQLSERVER;
        if (lower.contains(":dm:")) return DM;
        if (lower.contains(":clickhouse:")) return CLICKHOUSE;
        if (lower.contains(":db2:")) return DB2;
        if (lower.contains(":sqlite:")) return SQLITE;
        if (lower.contains(":h2:")) return H2;
        return CUSTOM;
    }

    @Override
    public String toString() {
        return displayName;
    }
}
