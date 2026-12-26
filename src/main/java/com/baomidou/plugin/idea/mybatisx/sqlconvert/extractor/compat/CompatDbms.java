package com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.compat;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * DataGrip-compatible {@code DIALECT.getDbms()} stub exposed to extractor scripts.
 */
public class CompatDbms {

    private final String name;
    private final String lower;

    public CompatDbms(@Nullable String dialectId) {
        this.name = (dialectId == null || dialectId.isBlank()) ? "ANSI" : dialectId.trim();
        this.lower = this.name.toLowerCase(Locale.ROOT);
    }

    public @NotNull String getName() {
        return name;
    }

    public @NotNull String getDisplayName() {
        return name;
    }

    public boolean isMysql() {
        return lower.contains("mysql") || lower.contains("maria") || lower.contains("tidb")
            || lower.contains("doris") || lower.contains("starrocks") || lower.contains("oceanbase");
    }

    public boolean isMysqlBase() {
        return isMysql();
    }

    public boolean isMariaDB() {
        return lower.contains("maria");
    }

    public boolean isPostgres() {
        return lower.contains("postgres") || lower.contains("pg") || lower.contains("gauss")
            || lower.contains("kingbase") || lower.contains("redshift") || lower.contains("greenplum");
    }

    public boolean isOracle() {
        return lower.contains("oracle") || lower.equals("dm") || lower.contains("dameng");
    }

    public boolean isMicrosoft() {
        return lower.contains("sqlserver") || lower.contains("mssql") || lower.contains("microsoft");
    }

    public boolean isTransactSql() {
        return isMicrosoft() || isSybase();
    }

    public boolean isSybase() {
        return lower.contains("sybase") || lower.contains("ase");
    }

    public boolean isSqlite() {
        return lower.contains("sqlite");
    }

    public boolean isH2() {
        return lower.equals("h2");
    }

    public boolean isDb2() {
        return lower.contains("db2");
    }

    public boolean isClickHouse() {
        return lower.contains("clickhouse");
    }

    public boolean isClickhouse() {
        return isClickHouse();
    }

    public boolean isDerby() {
        return lower.contains("derby");
    }

    public boolean isHsql() {
        return lower.contains("hsql");
    }

    public boolean isRedshift() {
        return lower.contains("redshift");
    }

    public boolean isSnowflake() {
        return lower.contains("snowflake");
    }

    public boolean isBigQuery() {
        return lower.contains("bigquery");
    }

    public boolean isExasol() {
        return lower.contains("exasol");
    }

    public boolean isFirebird() {
        return lower.contains("firebird");
    }

    public boolean isGreenplum() {
        return lower.contains("greenplum");
    }

    public boolean isVertica() {
        return lower.contains("vertica");
    }

    public boolean isCassandra() {
        return lower.contains("cassandra");
    }

    public boolean isMongo() {
        return lower.contains("mongo");
    }

    public boolean isInformix() {
        return lower.contains("informix");
    }

    public boolean isDuckDB() {
        return lower.contains("duckdb");
    }

    public boolean isTiDB() {
        return lower.contains("tidb");
    }

    public boolean isOceanBase() {
        return lower.contains("oceanbase");
    }

    public boolean isDoris() {
        return lower.contains("doris");
    }

    /**
     * Groovy dynamic dispatch fallback so future DataGrip {@code DIALECT.getDbms().isXxx()}
     * dialect predicates never fail with {@code MissingMethodException}.
     */
    public Object methodMissing(String name, Object args) {
        if (name != null && name.startsWith("is") && name.length() > 2) {
            return Boolean.FALSE;
        }
        throw new UnsupportedOperationException("Unknown DBMS method: " + name);
    }

    @Override
    public String toString() {
        return name;
    }
}
