package com.baomidou.plugin.idea.mybatisx.highlight.validation;

import com.alibaba.druid.DbType;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlDialect;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.druid.DruidEngineManager;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.druid.impl.DruidSyntaxValidatorImpl;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.rules.SqlValidationRuleSet;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.function.Function;

/**
 * Facade delegating complete SQL statement validation (plain SQL or MyBatis dynamic XML bodies)
 * to the active {@link com.baomidou.plugin.idea.mybatisx.highlight.validation.druid.DruidEngine}
 * resolved for the given {@link Project} (bundled Druid by default, or a user-configured external
 * Druid JAR loaded in an isolated classloader).
 */
public final class SqlSyntaxValidator {

    private SqlSyntaxValidator() {
    }

    /**
     * Combined syntax and semantic schema validation outcome for a single SQL statement.
     */
    public record ValidationResult(
        @NotNull List<SqlSyntaxError> syntaxErrors,
        @NotNull List<SqlSchemaIssue> schemaIssues
    ) {
        public static final ValidationResult EMPTY = new ValidationResult(List.of(), List.of());

        public boolean isValid() {
            return syntaxErrors.isEmpty() && schemaIssues.isEmpty();
        }
    }

    public static @NotNull List<SqlSyntaxError> validateStatement(@Nullable String sql, @Nullable SqlDialect dialect) {
        return validateStatement(sql, dialect, null);
    }

    public static @NotNull List<SqlSyntaxError> validateStatement(@Nullable String sql,
                                                                  @Nullable SqlDialect dialect,
                                                                  @Nullable Project project) {
        return validateStatementWithSchema(sql, dialect, null, null, project).syntaxErrors();
    }

    public static @NotNull ValidationResult validateStatementWithSchema(@Nullable String sql,
                                                                        @Nullable SqlDialect dialect,
                                                                        @Nullable SqlSchemaMetadata schemaMetadata) {
        return validateStatementWithSchema(sql, dialect, schemaMetadata, null, null);
    }

    public static @NotNull ValidationResult validateStatementWithSchema(@Nullable String sql,
                                                                        @Nullable SqlDialect dialect,
                                                                        @Nullable SqlSchemaMetadata schemaMetadata,
                                                                        @Nullable SqlValidationRuleSet explicitRules) {
        return validateStatementWithSchema(sql, dialect, schemaMetadata, explicitRules, null);
    }

    public static @NotNull ValidationResult validateStatementWithSchema(@Nullable String sql,
                                                                        @Nullable SqlDialect dialect,
                                                                        @Nullable SqlSchemaMetadata schemaMetadata,
                                                                        @Nullable SqlValidationRuleSet explicitRules,
                                                                        @Nullable Project project) {
        return DruidEngineManager.getEngine(project).validateStatementWithSchema(
            sql, dialect, schemaMetadata, explicitRules
        );
    }

    public static @NotNull List<SqlSyntaxError> validateMybatisXmlStatement(@Nullable String xmlBody,
                                                                            @Nullable SqlDialect dialect) {
        return validateMybatisXmlStatement(xmlBody, dialect, (Function<String, String>) null, null);
    }

    public static @NotNull List<SqlSyntaxError> validateMybatisXmlStatement(@Nullable String xmlBody,
                                                                            @Nullable SqlDialect dialect,
                                                                            @Nullable Project project) {
        return validateMybatisXmlStatement(xmlBody, dialect, null, project);
    }

    public static @NotNull List<SqlSyntaxError> validateMybatisXmlStatement(@Nullable String xmlBody,
                                                                            @Nullable SqlDialect dialect,
                                                                            @Nullable Function<String, String> includeResolver) {
        return validateMybatisXmlStatement(xmlBody, dialect, includeResolver, null);
    }

    public static @NotNull List<SqlSyntaxError> validateMybatisXmlStatement(@Nullable String xmlBody,
                                                                            @Nullable SqlDialect dialect,
                                                                            @Nullable Function<String, String> includeResolver,
                                                                            @Nullable Project project) {
        return validateMybatisXmlStatementWithSchema(xmlBody, dialect, includeResolver, null, null, project).syntaxErrors();
    }

    public static @NotNull ValidationResult validateMybatisXmlStatementWithSchema(@Nullable String xmlBody,
                                                                                  @Nullable SqlDialect dialect,
                                                                                  @Nullable Function<String, String> includeResolver,
                                                                                  @Nullable SqlSchemaMetadata schemaMetadata) {
        return validateMybatisXmlStatementWithSchema(xmlBody, dialect, includeResolver, schemaMetadata, null, null);
    }

    public static @NotNull ValidationResult validateMybatisXmlStatementWithSchema(@Nullable String xmlBody,
                                                                                  @Nullable SqlDialect dialect,
                                                                                  @Nullable Function<String, String> includeResolver,
                                                                                  @Nullable SqlSchemaMetadata schemaMetadata,
                                                                                  @Nullable SqlValidationRuleSet explicitRules) {
        return validateMybatisXmlStatementWithSchema(xmlBody, dialect, includeResolver, schemaMetadata, explicitRules, null);
    }

    public static @NotNull ValidationResult validateMybatisXmlStatementWithSchema(@Nullable String xmlBody,
                                                                                  @Nullable SqlDialect dialect,
                                                                                  @Nullable Function<String, String> includeResolver,
                                                                                  @Nullable SqlSchemaMetadata schemaMetadata,
                                                                                  @Nullable Project project) {
        return validateMybatisXmlStatementWithSchema(xmlBody, dialect, includeResolver, schemaMetadata, null, project);
    }

    public static @NotNull ValidationResult validateMybatisXmlStatementWithSchema(@Nullable String xmlBody,
                                                                                  @Nullable SqlDialect dialect,
                                                                                  @Nullable Function<String, String> includeResolver,
                                                                                  @Nullable SqlSchemaMetadata schemaMetadata,
                                                                                  @Nullable SqlValidationRuleSet explicitRules,
                                                                                  @Nullable Project project) {
        return DruidEngineManager.getEngine(project).validateMybatisXmlStatementWithSchema(
            xmlBody, dialect, includeResolver, schemaMetadata, explicitRules
        );
    }

    public static @NotNull List<SqlSyntaxError> validateDocumentText(@Nullable String text,
                                                                     @Nullable SqlDialect dialect) {
        return validateDocumentText(text, dialect, null);
    }

    public static @NotNull List<SqlSyntaxError> validateDocumentText(@Nullable String text,
                                                                     @Nullable SqlDialect dialect,
                                                                     @Nullable Project project) {
        return DruidEngineManager.getEngine(project).validateDocumentText(text, dialect);
    }

    /**
     * Maps a {@link SqlDialect} to Druid's bundled {@link DbType} enum.
     */
    public static @NotNull DbType resolveDbType(@Nullable SqlDialect dialect) {
        return DruidSyntaxValidatorImpl.resolveDbType(dialect);
    }
}
