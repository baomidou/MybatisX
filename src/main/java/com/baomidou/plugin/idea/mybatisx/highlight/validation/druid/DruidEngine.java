package com.baomidou.plugin.idea.mybatisx.highlight.validation.druid;

import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlDialect;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.SqlSchemaMetadata;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.SqlSyntaxError;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.SqlSyntaxValidator.ValidationResult;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.rules.SqlValidationRuleSet;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.SqlColumnOriginResolver.ColumnOrigin;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.SqlColumnOriginResolver.JdbcColumnSignal;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.Function;

/**
 * Pure-plugin service contract isolating all Alibaba Druid parser and AST operations behind
 * parent-classloader DTOs so an external Druid JAR can be loaded inside a child-first
 * {@link DruidEngineClassLoader} with zero AST rewriting and zero {@code ClassCastException}s.
 * <p>
 * Implementations MUST reside in {@code ...highlight.validation.druid.impl} and MUST NOT leak
 * any {@code com.alibaba.druid.*} types in this interface.
 */
public interface DruidEngine {

    @NotNull ValidationResult validateStatementWithSchema(@Nullable String sql,
                                                          @Nullable SqlDialect dialect,
                                                          @Nullable SqlSchemaMetadata schemaMetadata,
                                                          @Nullable SqlValidationRuleSet explicitRules);

    @NotNull ValidationResult validateMybatisXmlStatementWithSchema(@Nullable String xmlBody,
                                                                    @Nullable SqlDialect dialect,
                                                                    @Nullable Function<String, String> includeResolver,
                                                                    @Nullable SqlSchemaMetadata schemaMetadata,
                                                                    @Nullable SqlValidationRuleSet explicitRules);

    @NotNull List<SqlSyntaxError> validateDocumentText(@Nullable String text,
                                                       @Nullable SqlDialect dialect);

    @NotNull List<ColumnOrigin> resolveColumnOrigins(@Nullable String executedSql,
                                                     @Nullable String dialectId,
                                                     @NotNull List<JdbcColumnSignal> jdbcColumns);

    /**
     * Returns the Druid {@code DbType} identifier mapped from {@code dialect}.
     */
    @NotNull String resolveDbTypeName(@Nullable SqlDialect dialect);

    /**
     * Returns the runtime Druid version detected from the classloader hosting this engine.
     */
    @NotNull String getDruidVersion();

    /**
     * Exercises core parser, AST schema validator, AST rule matcher, and column origin resolver
     * code paths to detect binary incompatibilities (e.g. removed classes/methods in a future
     * major Druid version) before activating the engine.
     *
     * @throws RuntimeException or {@link LinkageError} when the loaded Druid JAR is incompatible.
     */
    void smokeTest();
}
