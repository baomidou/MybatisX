package com.baomidou.plugin.idea.mybatisx.highlight.validation.druid.impl;

import com.alibaba.druid.DbType;
import com.alibaba.druid.VERSION;
import com.baomidou.plugin.idea.mybatisx.format.dialect.BuiltInDialects;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlDialect;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.SqlSchemaMetadata;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.SqlSyntaxError;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.SqlSyntaxValidator.ValidationResult;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.druid.DruidEngine;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.rules.SqlValidationRuleSet;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.SqlColumnOriginResolver.ColumnOrigin;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.SqlColumnOriginResolver.JdbcColumnSignal;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Default {@link DruidEngine} implementation bound directly to whichever {@code com.alibaba.druid.*}
 * version is visible in its defining classloader (either the plugin's bundled Druid or an external
 * JAR loaded via {@link com.baomidou.plugin.idea.mybatisx.highlight.validation.druid.DruidEngineClassLoader}).
 */
public final class DruidEngineImpl implements DruidEngine {

    public static final DruidEngineImpl INSTANCE = new DruidEngineImpl();

    public DruidEngineImpl() {
    }

    @Override
    public @NotNull ValidationResult validateStatementWithSchema(@Nullable String sql,
                                                                 @Nullable SqlDialect dialect,
                                                                 @Nullable SqlSchemaMetadata schemaMetadata,
                                                                 @Nullable SqlValidationRuleSet explicitRules) {
        return DruidSyntaxValidatorImpl.validateStatementWithSchema(sql, dialect, schemaMetadata, explicitRules);
    }

    @Override
    public @NotNull ValidationResult validateMybatisXmlStatementWithSchema(@Nullable String xmlBody,
                                                                           @Nullable SqlDialect dialect,
                                                                           @Nullable Function<String, String> includeResolver,
                                                                           @Nullable SqlSchemaMetadata schemaMetadata,
                                                                           @Nullable SqlValidationRuleSet explicitRules) {
        return DruidSyntaxValidatorImpl.validateMybatisXmlStatementWithSchema(
            xmlBody, dialect, includeResolver, schemaMetadata, explicitRules
        );
    }

    @Override
    public @NotNull List<SqlSyntaxError> validateDocumentText(@Nullable String text,
                                                              @Nullable SqlDialect dialect) {
        return DruidSyntaxValidatorImpl.validateDocumentText(text, dialect);
    }

    @Override
    public @NotNull List<ColumnOrigin> resolveColumnOrigins(@Nullable String executedSql,
                                                            @Nullable String dialectId,
                                                            @NotNull List<JdbcColumnSignal> jdbcColumns) {
        return DruidColumnOriginResolverImpl.resolve(executedSql, dialectId, jdbcColumns);
    }

    @Override
    public @NotNull String resolveDbTypeName(@Nullable SqlDialect dialect) {
        DbType dbType = DruidSyntaxValidatorImpl.resolveDbType(dialect);
        return dbType.name();
    }

    @Override
    public @NotNull String getDruidVersion() {
        try {
            String ver = VERSION.getVersionNumber();
            if (ver != null && !ver.isBlank()) {
                return ver.trim();
            }
        } catch (Throwable ignored) {
        }
        try {
            return VERSION.MajorVersion + "." + VERSION.MinorVersion + "." + VERSION.RevisionVersion;
        } catch (Throwable ignored) {
            return "unknown";
        }
    }

    @Override
    public void smokeTest() {
        SqlDialect mysql = BuiltInDialects.find("mysql");
        SqlDialect pg = BuiltInDialects.find("postgresql");
        SqlSchemaMetadata smokeMeta = new SmokeSchemaMetadata();
        SqlValidationRuleSet smokeRules = new SqlValidationRuleSet(
            List.of(
                new SqlValidationRuleSet.AstRule("binaryop", "collate", "", "skipright"),
                new SqlValidationRuleSet.AstRule("unaryop", "not", "", "skipnode"),
                new SqlValidationRuleSet.AstRule("astclass", "", "nonexistentastnode", "skipnode")
            ),
            Set.of(),
            Set.of(),
            List.of(),
            List.of()
        );

        // 1. MySQL SELECT with schema validation + AST rule matcher
        ValidationResult mysqlRes = validateStatementWithSchema(
            "SELECT u.id, u.name FROM t_user u WHERE u.name = 'a' ORDER BY u.id LIMIT 10",
            mysql, smokeMeta, smokeRules
        );
        if (!mysqlRes.isValid()) {
            throw new IllegalStateException("Smoke test MySQL SELECT failed: " + mysqlRes);
        }

        // 2. MySQL INSERT ... ON DUPLICATE KEY UPDATE (loads MySqlInsertStatement)
        ValidationResult mysqlIns = validateStatementWithSchema(
            "INSERT INTO t_user (id, name) VALUES (1, 'a') ON DUPLICATE KEY UPDATE name = VALUES(name)",
            mysql, smokeMeta, smokeRules
        );
        if (!mysqlIns.syntaxErrors().isEmpty()) {
            throw new IllegalStateException("Smoke test MySQL INSERT failed: " + mysqlIns.syntaxErrors());
        }

        // 3. MySQL DELETE (loads MySqlDeleteStatement)
        ValidationResult mysqlDel = validateStatementWithSchema(
            "DELETE FROM t_user WHERE id = 1 ORDER BY id LIMIT 1",
            mysql, smokeMeta, smokeRules
        );
        if (!mysqlDel.isValid()) {
            throw new IllegalStateException("Smoke test MySQL DELETE failed: " + mysqlDel);
        }

        // 4. PostgreSQL INSERT ... ON CONFLICT (loads PGInsertStatement)
        ValidationResult pgIns = validateStatementWithSchema(
            "INSERT INTO t_user (id, name) VALUES (1, 'a') ON CONFLICT (id) DO UPDATE SET name = EXCLUDED.name",
            pg, smokeMeta, smokeRules
        );
        if (!pgIns.syntaxErrors().isEmpty()) {
            throw new IllegalStateException("Smoke test PostgreSQL INSERT failed: " + pgIns.syntaxErrors());
        }

        // 5. Intentional syntax error detection
        ValidationResult badSql = validateStatementWithSchema(
            "SELECT FROM WHERE",
            mysql, null, null
        );
        if (badSql.syntaxErrors().isEmpty()) {
            throw new IllegalStateException("Smoke test failed to detect invalid SQL syntax");
        }

        // 6. Column origin lineage resolution
        List<ColumnOrigin> origins = resolveColumnOrigins(
            "SELECT u.id, u.name FROM t_user u",
            "mysql",
            List.of(
                new JdbcColumnSignal("id", null, "u", "id"),
                new JdbcColumnSignal("name", null, "u", "name")
            )
        );
        if (origins.size() != 2 || !"t_user".equalsIgnoreCase(origins.get(0).tableName())) {
            throw new IllegalStateException("Smoke test column origin resolution failed: " + origins);
        }
    }

    private static final class SmokeSchemaMetadata implements SqlSchemaMetadata {
        private static final Map<String, List<String>> TABLES = Map.of(
            "t_user", List.of("id", "name")
        );

        @Override
        public boolean hasLoadedTables() {
            return true;
        }

        @Override
        public @NotNull TableLookup lookupTable(@Nullable String schemaName, @NotNull String tableName) {
            return TABLES.containsKey(tableName.toLowerCase(java.util.Locale.ROOT))
                ? TableLookup.EXISTS
                : TableLookup.NOT_FOUND;
        }

        @Override
        public @Nullable Collection<String> getTableColumns(@Nullable String schemaName, @NotNull String tableName) {
            return TABLES.get(tableName.toLowerCase(java.util.Locale.ROOT));
        }

        @Override
        public @NotNull Collection<String> getAvailableTableNames(@Nullable String schemaName) {
            return TABLES.keySet();
        }
    }
}
