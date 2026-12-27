package com.baomidou.plugin.idea.mybatisx.format.dialect;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Built-in dialect catalog covering ANSI SQL and mainstream database dialects.
 */
public final class BuiltInDialects {
    /**
     * Built-in dialects exposed directly in Settings dropdowns by default.
     * Other dialects remain registered internally for backward compatibility with existing configs.
     */
    public static final List<String> EXPOSED_DIALECTS = List.of("mysql", "postgresql", "oracle");

    private static final Map<String, SqlDialect> DIALECTS = new LinkedHashMap<>();
    private static final Map<String, String> ALIASES = new LinkedHashMap<>();

    static {
        SqlDialect ansi = buildAnsi();
        register(ansi);
        register(buildMysql(ansi), "mariadb", "tidb");
        register(buildPostgresql(ansi), "postgres", "pg", "pgsql");
        register(buildSqlServer(ansi), "mssql", "tsql", "sql_server");
        register(buildOracle(ansi), "plsql");
        register(buildSqlite(ansi));
        register(buildBigQuery(ansi), "bq");
        register(buildSnowflake(ansi));
    }

    private BuiltInDialects() {
    }

    private static void register(SqlDialect dialect, String... aliases) {
        String key = dialect.getName().toLowerCase(Locale.ROOT);
        DIALECTS.put(key, dialect);
        if (aliases != null) {
            for (String alias : aliases) {
                ALIASES.put(alias.toLowerCase(Locale.ROOT), key);
            }
        }
    }

    public static SqlDialect ansi() {
        return DIALECTS.get("ansi");
    }

    public static SqlDialect mysql() {
        return DIALECTS.get("mysql");
    }

    public static SqlDialect find(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        String normalized = name.trim().toLowerCase(Locale.ROOT);
        String canonical = ALIASES.getOrDefault(normalized, normalized);
        return DIALECTS.get(canonical);
    }

    public static String canonicalName(String name) {
        if (name == null || name.isBlank()) {
            return "ansi";
        }
        String normalized = name.trim().toLowerCase(Locale.ROOT);
        return ALIASES.getOrDefault(normalized, normalized);
    }

    public static Map<String, SqlDialect> all() {
        return Collections.unmodifiableMap(DIALECTS);
    }

    private static SqlDialect buildAnsi() {
        return SqlDialect.builder("ansi")
            .primaryIdentifierQuote(QuotePair.DOUBLE_QUOTE)
            .addStringQuote('\'')
            .addKeywords(
                "SELECT", "DISTINCT", "ALL", "FROM", "WHERE", "GROUP", "BY", "HAVING",
                "ORDER", "ASC", "DESC", "LIMIT", "OFFSET", "FETCH", "FIRST", "NEXT", "ROWS", "ONLY",
                "AS", "ON", "USING", "JOIN", "INNER", "LEFT", "RIGHT", "FULL", "OUTER", "CROSS", "NATURAL",
                "UNION", "INTERSECT", "EXCEPT",
                "INSERT", "INTO", "VALUES", "UPDATE", "SET", "DELETE", "MERGE", "WHEN", "MATCHED",
                "CREATE", "ALTER", "DROP", "TABLE", "VIEW", "INDEX", "SCHEMA", "PRIMARY", "KEY",
                "FOREIGN", "REFERENCES", "CONSTRAINT", "UNIQUE", "CHECK", "DEFAULT", "NOT", "NULL",
                "AND", "OR", "XOR", "IN", "EXISTS", "BETWEEN", "LIKE", "IS", "TRUE", "FALSE", "UNKNOWN",
                "CASE", "THEN", "ELSE", "END", "CAST", "WITH", "RECURSIVE", "OVER", "PARTITION",
                "WINDOW", "RANGE", "UNBOUNDED", "PRECEDING", "FOLLOWING", "CURRENT", "ROW", "NULLS", "LAST",
                "FOR", "WAIT", "NOWAIT", "SKIP", "LOCKED", "CASCADE", "RESTRICT", "TRUNCATE", "EXPLAIN"
            )
            .addCompoundKeywords(
                "GROUP BY", "ORDER BY", "PARTITION BY",
                "LEFT JOIN", "LEFT OUTER JOIN", "RIGHT JOIN", "RIGHT OUTER JOIN",
                "INNER JOIN", "FULL JOIN", "FULL OUTER JOIN", "CROSS JOIN", "NATURAL JOIN",
                "INSERT INTO", "DELETE FROM", "MERGE INTO",
                "UNION ALL", "UNION DISTINCT", "EXCEPT ALL", "INTERSECT ALL",
                "FETCH FIRST", "FETCH NEXT", "ROWS ONLY",
                "IS NULL", "IS NOT", "IS NOT NULL", "NOT IN", "NOT LIKE", "NOT EXISTS", "NOT BETWEEN",
                "NULLS FIRST", "NULLS LAST", "FOR UPDATE",
                "WHEN MATCHED", "WHEN NOT MATCHED", "PRIMARY KEY", "FOREIGN KEY", "NOT NULL",
                "WITH RECURSIVE", "CREATE TABLE", "DROP TABLE", "ALTER TABLE", "CREATE VIEW"
            )
            .addFunctions(
                "COUNT", "SUM", "AVG", "MIN", "MAX",
                "COALESCE", "NULLIF", "ABS", "ROUND", "CEIL", "CEILING", "FLOOR", "MOD", "POWER", "SQRT",
                "UPPER", "LOWER", "TRIM", "LTRIM", "RTRIM", "SUBSTR", "SUBSTRING", "LENGTH", "CHAR_LENGTH",
                "CONCAT", "REPLACE", "POSITION", "EXTRACT", "CURRENT_DATE", "CURRENT_TIME", "CURRENT_TIMESTAMP",
                "ROW_NUMBER", "RANK", "DENSE_RANK", "NTILE", "LEAD", "LAG", "FIRST_VALUE", "LAST_VALUE"
            )
            .addDataTypes(
                "INT", "INTEGER", "BIGINT", "SMALLINT", "TINYINT", "DECIMAL", "NUMERIC", "FLOAT", "DOUBLE",
                "REAL", "BOOLEAN", "BOOL", "CHAR", "VARCHAR", "TEXT", "CLOB", "BLOB",
                "DATE", "TIME", "TIMESTAMP", "INTERVAL", "UUID", "BINARY", "VARBINARY"
            )
            .build();
    }

    private static SqlDialect buildMysql(SqlDialect ansi) {
        return ansi.toBuilder("mysql")
            .primaryIdentifierQuote(QuotePair.BACKTICK)
            .addRecognizedIdentifierQuote(QuotePair.DOUBLE_QUOTE)
            .addStringQuote('\'')
            .addStringQuote('"')
            .supportsHashLineComment(true)
            .addKeywords(
                "STRAIGHT_JOIN", "FORCE", "USE", "IGNORE", "DUPLICATE", "AUTO_INCREMENT",
                "UNSIGNED", "ZEROFILL", "ENGINE", "CHARSET", "COLLATE", "COMMENT",
                "REPLACE", "LOW_PRIORITY", "HIGH_PRIORITY", "SQL_CALC_FOUND_ROWS", "REGEXP", "RLIKE",
                "ON DUPLICATE KEY UPDATE", "FORCE INDEX", "USE INDEX", "IGNORE INDEX",
                "INSERT IGNORE", "REPLACE INTO"
            )
            .addFunctions(
                "IF", "IFNULL", "NULLIF", "GROUP_CONCAT", "FIND_IN_SET", "CONCAT_WS",
                "DATE_FORMAT", "STR_TO_DATE", "NOW", "SYSDATE", "CURDATE", "DATEDIFF", "DATE_ADD", "DATE_SUB",
                "JSON_EXTRACT", "JSON_UNQUOTE", "JSON_OBJECT", "JSON_ARRAY", "JSON_CONTAINS", "JSON_CONTAINS_PATH",
                "JSON_QUOTE", "JSON_SET", "JSON_INSERT", "JSON_REPLACE", "JSON_REMOVE", "JSON_MERGE",
                "JSON_MERGE_PRESERVE", "JSON_MERGE_PATCH", "JSON_APPEND", "JSON_ARRAY_APPEND", "JSON_ARRAY_INSERT",
                "JSON_KEYS", "JSON_LENGTH", "JSON_DEPTH", "JSON_TYPE", "JSON_VALID", "JSON_SEARCH",
                "JSON_PRETTY", "JSON_STORAGE_SIZE", "JSON_STORAGE_FREE", "JSON_ARRAYAGG", "JSON_OBJECTAGG",
                "JSON_TABLE", "JSON_VALUE", "JSON_OVERLAPS", "JSON_SCHEMA_VALID", "JSON_SCHEMA_VALIDATION_REPORT",
                "LAST_INSERT_ID", "UUID", "MD5", "SHA2", "LOCATE", "INSTR", "CONVERT"
            )
            .addDataTypes(
                "MEDIUMINT", "DATETIME", "YEAR", "TINYTEXT", "MEDIUMTEXT", "LONGTEXT",
                "TINYBLOB", "MEDIUMBLOB", "LONGBLOB", "JSON", "ENUM", "SET", "BIT"
            )
            .build();
    }

    private static SqlDialect buildPostgresql(SqlDialect ansi) {
        return ansi.toBuilder("postgresql")
            .primaryIdentifierQuote(QuotePair.DOUBLE_QUOTE)
            .supportsDollarQuotedStrings(true)
            .addKeywords(
                "ILIKE", "SIMILAR", "TO", "RETURNING", "LATERAL", "CONFLICT", "DO", "NOTHING",
                "MATERIALIZED", "CONCURRENTLY", "EXCLUDED", "FILTER", "WITHIN", "GENERATED", "ALWAYS", "IDENTITY",
                "NOT ILIKE", "DISTINCT ON", "ON CONFLICT", "DO NOTHING", "DO UPDATE",
                "WITHIN GROUP", "CREATE MATERIALIZED VIEW", "SIMILAR TO"
            )
            .addFunctions(
                "STRING_AGG", "ARRAY_AGG", "JSON_AGG", "JSONB_AGG", "JSONB_BUILD_OBJECT", "JSON_BUILD_OBJECT",
                "DATE_TRUNC", "TO_CHAR", "TO_DATE", "TO_TIMESTAMP", "TO_NUMBER", "AGE", "CLOCK_TIMESTAMP",
                "GEN_RANDOM_UUID", "SPLIT_PART", "REGEXP_REPLACE", "REGEXP_MATCHES", "UNNEST", "GENERATE_SERIES",
                "GREATEST", "LEAST", "ARRAY_LENGTH"
            )
            .addDataTypes(
                "SERIAL", "BIGSERIAL", "SMALLSERIAL", "JSON", "JSONB", "BYTEA",
                "TIMESTAMPTZ", "TIMETZ", "INET", "CIDR", "TEXT", "INT2", "INT4", "INT8", "FLOAT4", "FLOAT8"
            )
            .build();
    }

    private static SqlDialect buildSqlServer(SqlDialect ansi) {
        return ansi.toBuilder("sqlserver")
            .primaryIdentifierQuote(QuotePair.BRACKETS)
            .addRecognizedIdentifierQuote(QuotePair.DOUBLE_QUOTE)
            .addKeywords(
                "TOP", "PERCENT", "WITH", "TIES", "OUTPUT", "INSERTED", "DELETED",
                "APPLY", "NOLOCK", "UPDLOCK", "HOLDLOCK", "ROWLOCK", "PIVOT", "UNPIVOT",
                "OPTION", "RECOMPILE", "GO", "EXEC", "EXECUTE",
                "CROSS APPLY", "OUTER APPLY", "WITH TIES"
            )
            .addFunctions(
                "ISNULL", "IIF", "GETDATE", "GETUTCDATE", "SYSDATETIME", "DATEADD", "DATEDIFF", "DATENAME", "DATEPART",
                "TRY_CAST", "TRY_CONVERT", "CONVERT", "STRING_AGG", "STRING_SPLIT", "CHARINDEX", "PATINDEX",
                "STUFF", "LEN", "NEWID", "SCOPE_IDENTITY", "FORMAT", "JSON_VALUE", "JSON_QUERY"
            )
            .addDataTypes(
                "NVARCHAR", "NCHAR", "NTEXT", "DATETIME2", "DATETIMEOFFSET", "SMALLDATETIME",
                "UNIQUEIDENTIFIER", "BIT", "MONEY", "SMALLMONEY", "VARBINARY", "IMAGE", "SYSNAME"
            )
            .build();
    }

    private static SqlDialect buildOracle(SqlDialect ansi) {
        return ansi.toBuilder("oracle")
            .primaryIdentifierQuote(QuotePair.DOUBLE_QUOTE)
            .addKeywords(
                "CONNECT", "START", "PRIOR", "NOCYCLE", "SIBLINGS", "ROWNUM", "ROWID", "LEVEL",
                "SYSDATE", "SYSTIMESTAMP", "DUAL", "MINUS", "PIVOT", "UNPIVOT",
                "CONNECT BY", "START WITH", "ORDER SIBLINGS BY", "INSERT ALL", "CONNECT BY NOCYCLE"
            )
            .addFunctions(
                "NVL", "NVL2", "DECODE", "LISTAGG", "WM_CONCAT", "TO_DATE", "TO_CHAR", "TO_NUMBER", "TO_TIMESTAMP",
                "TRUNC", "ADD_MONTHS", "MONTHS_BETWEEN", "LAST_DAY", "NEXT_DAY",
                "REGEXP_LIKE", "REGEXP_SUBSTR", "REGEXP_REPLACE", "INSTR", "SUBSTR", "SYS_GUID",
                "GREATEST", "LEAST", "USERENV", "SYS_CONTEXT"
            )
            .addDataTypes(
                "VARCHAR2", "NVARCHAR2", "NUMBER", "BINARY_FLOAT", "BINARY_DOUBLE",
                "RAW", "LONG", "NCLOB", "ROWID", "UROWID"
            )
            .build();
    }

    private static SqlDialect buildSqlite(SqlDialect ansi) {
        return ansi.toBuilder("sqlite")
            .primaryIdentifierQuote(QuotePair.DOUBLE_QUOTE)
            .addRecognizedIdentifierQuote(QuotePair.BACKTICK)
            .addRecognizedIdentifierQuote(QuotePair.BRACKETS)
            .addKeywords(
                "AUTOINCREMENT", "WITHOUT", "ROWID", "STRICT", "PRAGMA", "VACUUM", "ATTACH", "DETACH",
                "RETURNING", "GLOB", "REGEXP", "CONFLICT", "DO", "NOTHING",
                "WITHOUT ROWID", "ON CONFLICT", "DO NOTHING", "DO UPDATE", "INSERT OR REPLACE", "INSERT OR IGNORE"
            )
            .addFunctions(
                "IFNULL", "IIF", "PRINTF", "STRFTIME", "DATETIME", "JULIANDAY", "UNIXEPOCH",
                "JSON_EXTRACT", "JSON_EACH", "JSON_TREE", "JSON_QUOTE", "JSON_ARRAY", "JSON_OBJECT",
                "JSON_SET", "JSON_INSERT", "JSON_REPLACE", "JSON_REMOVE", "JSON_TYPE", "JSON_VALID",
                "JSON_PATCH", "JSON_ARRAY_LENGTH", "JSON_GROUP_ARRAY", "JSON_GROUP_OBJECT",
                "GROUP_CONCAT", "TYPEOF", "TOTAL", "CHANGES", "LAST_INSERT_ROWID"
            )
            .addDataTypes("INTEGER", "REAL", "TEXT", "BLOB", "NUMERIC")
            .build();
    }

    private static SqlDialect buildBigQuery(SqlDialect ansi) {
        return ansi.toBuilder("bigquery")
            .primaryIdentifierQuote(QuotePair.BACKTICK)
            .addStringQuote('\'')
            .addStringQuote('"')
            .supportsHashLineComment(true)
            .addKeywords(
                "QUALIFY", "UNNEST", "STRUCT", "ARRAY", "SAFE_CAST", "EXCEPT", "REPLACE",
                "PIVOT", "UNPIVOT", "TABLESAMPLE", "SYSTEM", "ORDINAL", "SAFE_OFFSET",
                "GROUP BY ALL", "ORDER BY ALL"
            )
            .addFunctions(
                "SAFE_CAST", "SAFE_DIVIDE", "IFNULL", "IF", "ARRAY_AGG", "STRING_AGG", "ARRAY_CONCAT",
                "FORMAT_TIMESTAMP", "FORMAT_DATE", "PARSE_TIMESTAMP", "TIMESTAMP_TRUNC", "DATE_TRUNC", "DATE_DIFF",
                "TIMESTAMP_DIFF", "GENERATE_UUID", "JSON_VALUE", "JSON_EXTRACT_SCALAR", "APPROX_COUNT_DISTINCT"
            )
            .addDataTypes(
                "INT64", "FLOAT64", "NUMERIC", "BIGNUMERIC", "BOOL", "STRING", "BYTES",
                "DATE", "DATETIME", "TIME", "TIMESTAMP", "GEOGRAPHY", "JSON", "STRUCT", "ARRAY"
            )
            .build();
    }

    private static SqlDialect buildSnowflake(SqlDialect ansi) {
        return ansi.toBuilder("snowflake")
            .primaryIdentifierQuote(QuotePair.DOUBLE_QUOTE)
            .supportsDollarQuotedStrings(true)
            .addKeywords(
                "QUALIFY", "FLATTEN", "LATERAL", "ILIKE", "RLIKE", "SAMPLE", "TABLESAMPLE",
                "COPY", "STAGE", "PIPE", "STREAM", "TASK", "WAREHOUSE", "TRANSIENT", "TEMPORARY",
                "NOT ILIKE", "COPY INTO", "CREATE OR REPLACE"
            )
            .addFunctions(
                "IFF", "NVL", "NVL2", "ZEROIFNULL", "NULLIFZERO", "EQUAL_NULL",
                "ARRAY_CONSTRUCT", "ARRAY_AGG", "OBJECT_CONSTRUCT", "PARSE_JSON", "TRY_PARSE_JSON",
                "TRY_TO_TIMESTAMP", "TRY_TO_NUMBER", "TRY_TO_DATE", "TRY_CAST",
                "LISTAGG", "SPLIT_PART", "DATEADD", "DATEDIFF", "DATE_TRUNC", "GET_PATH"
            )
            .addDataTypes(
                "VARIANT", "OBJECT", "ARRAY", "NUMBER", "FLOAT", "VARCHAR", "STRING",
                "TIMESTAMP_NTZ", "TIMESTAMP_LTZ", "TIMESTAMP_TZ", "BINARY", "GEOGRAPHY"
            )
            .build();
    }
}
