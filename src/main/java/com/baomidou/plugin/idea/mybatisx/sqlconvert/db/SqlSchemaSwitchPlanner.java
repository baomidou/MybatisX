package com.baomidou.plugin.idea.mybatisx.sqlconvert.db;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;

/**
 * Builds DBMS-appropriate SQL statements to switch the active database/schema on an open
 * JDBC connection prior to executing user SQL.
 * <p>
 * IMPORTANT: Contains ZERO {@code com.intellij.database.*} imports so Community Edition stays isolated.
 */
public final class SqlSchemaSwitchPlanner {

    private SqlSchemaSwitchPlanner() {
    }

    /**
     * Produces zero, one, or two SQL statements that ensure the active session database/schema
     * matches the selected Schema before executing the user's SQL.
     *
     * @param dialectKey          normalized dialect/DBMS key (e.g. {@code mysql}, {@code postgresql}, {@code sqlserver}, {@code oracle})
     * @param schemaKey           selected schema key from UI (e.g. {@code test_f1_ftw} or {@code mydb.public})
     * @param namespaceName       exact leaf {@code DasNamespace} name when resolved from IDE model (nullable)
     * @param parentNamespaceName exact parent {@code DasNamespace} name when resolved from IDE model (nullable)
     */
    public static @NotNull List<String> buildSwitchStatements(@Nullable String dialectKey,
                                                              @Nullable String schemaKey,
                                                              @Nullable String namespaceName,
                                                              @Nullable String parentNamespaceName) {
        String normalizedDialect = dialectKey == null ? "" : dialectKey.trim().toLowerCase(Locale.ROOT);
        if (normalizedDialect.isEmpty() || "sqlite".equals(normalizedDialect) || "redis".equals(normalizedDialect)) {
            return List.of();
        }

        String catalog = null;
        String schema = null;
        String single = null;

        String cleanNs = trimToNull(namespaceName);
        String cleanParent = trimToNull(parentNamespaceName);
        String cleanKey = trimToNull(schemaKey);

        if (cleanNs != null) {
            if (cleanParent != null) {
                catalog = cleanParent;
                schema = cleanNs;
            } else {
                single = cleanNs;
            }
        } else if (cleanKey != null) {
            if (isSingleLevelDatabaseDialect(normalizedDialect)) {
                single = cleanKey;
            } else {
                int dot = cleanKey.indexOf('.');
                if (dot > 0 && dot < cleanKey.length() - 1) {
                    catalog = trimToNull(cleanKey.substring(0, dot));
                    schema = trimToNull(cleanKey.substring(dot + 1));
                } else {
                    single = cleanKey;
                }
            }
        }

        if (single == null && catalog == null && schema == null) {
            return List.of();
        }

        return switch (normalizedDialect) {
            case "mysql", "mariadb", "tidb", "oceanbase", "clickhouse", "doris", "starrocks" -> {
                String targetDb = firstNonNull(single, schema, catalog);
                yield targetDb == null ? List.of() : List.of("USE " + quoteBacktick(targetDb));
            }
            case "sqlserver", "mssql", "tsql" -> {
                String targetDb = firstNonNull(catalog, single);
                yield targetDb == null ? List.of() : List.of("USE " + quoteBracket(targetDb));
            }
            case "postgresql", "postgres", "pg", "pgsql", "kingbase", "gaussdb", "greenplum" -> {
                String targetSchema = firstNonNull(schema, single);
                yield targetSchema == null ? List.of() : List.of("SET search_path TO " + quoteDouble(targetSchema));
            }
            case "oracle", "plsql", "dm", "dameng" -> {
                String targetSchema = firstNonNull(schema, single);
                yield targetSchema == null ? List.of() : List.of("ALTER SESSION SET CURRENT_SCHEMA = " + quoteDouble(targetSchema));
            }
            case "db2" -> {
                String targetSchema = firstNonNull(schema, single);
                yield targetSchema == null ? List.of() : List.of("SET CURRENT SCHEMA = " + quoteDouble(targetSchema));
            }
            case "h2" -> {
                String targetSchema = firstNonNull(schema, single);
                yield targetSchema == null ? List.of() : List.of("SET SCHEMA " + quoteDouble(targetSchema));
            }
            case "snowflake" -> {
                if (catalog != null && schema != null) {
                    yield List.of(
                        "USE DATABASE " + quoteDouble(catalog),
                        "USE SCHEMA " + quoteDouble(schema)
                    );
                }
                String targetSchema = firstNonNull(schema, single, catalog);
                yield targetSchema == null ? List.of() : List.of("USE SCHEMA " + quoteDouble(targetSchema));
            }
            default -> List.of();
        };
    }

    private static boolean isSingleLevelDatabaseDialect(@NotNull String normalizedDialect) {
        return switch (normalizedDialect) {
            case "mysql", "mariadb", "tidb", "oceanbase", "clickhouse", "doris", "starrocks" -> true;
            default -> false;
        };
    }

    private static @Nullable String trimToNull(@Nullable String s) {
        if (s == null) {
            return null;
        }
        String trimmed = s.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static @Nullable String firstNonNull(@Nullable String... candidates) {
        for (String c : candidates) {
            if (c != null && !c.isBlank()) {
                return c;
            }
        }
        return null;
    }

    private static @NotNull String quoteBacktick(@NotNull String ident) {
        return "`" + ident.replace("`", "``") + "`";
    }

    private static @NotNull String quoteDouble(@NotNull String ident) {
        return "\"" + ident.replace("\"", "\"\"") + "\"";
    }

    private static @NotNull String quoteBracket(@NotNull String ident) {
        return "[" + ident.replace("]", "]]") + "]";
    }
}
