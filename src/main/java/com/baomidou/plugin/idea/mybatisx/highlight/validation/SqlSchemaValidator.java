package com.baomidou.plugin.idea.mybatisx.highlight.validation;

import com.alibaba.druid.sql.ast.SQLStatement;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlDialect;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.druid.impl.DruidSchemaValidatorImpl;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.rules.SqlValidationRuleSet;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Facade delegating AST-based semantic SQL schema validation to {@link DruidSchemaValidatorImpl}.
 * <p>
 * Runtime validation with external Druid JARs runs through
 * {@link com.baomidou.plugin.idea.mybatisx.highlight.validation.druid.DruidEngineManager} so AST
 * classes stay strictly inside the isolated classloader.
 * <p>
 * IMPORTANT: Pure Java with zero IntelliJ Platform or {@code com.intellij.database.*} dependencies.
 */
public final class SqlSchemaValidator {

    private SqlSchemaValidator() {
    }

    public static @NotNull List<SqlSchemaIssue> validate(@NotNull List<SQLStatement> statements,
                                                         @NotNull String originalSource,
                                                         @NotNull MappedSqlBuilder builder,
                                                         @Nullable SqlDialect dialect,
                                                         @Nullable SqlSchemaMetadata metadata) {
        return DruidSchemaValidatorImpl.validate(statements, originalSource, builder, dialect, metadata, null);
    }

    public static @NotNull List<SqlSchemaIssue> validate(@NotNull List<SQLStatement> statements,
                                                         @NotNull String originalSource,
                                                         @NotNull MappedSqlBuilder builder,
                                                         @Nullable SqlDialect dialect,
                                                         @Nullable SqlSchemaMetadata metadata,
                                                         @Nullable SqlValidationRuleSet explicitRules) {
        return DruidSchemaValidatorImpl.validate(statements, originalSource, builder, dialect, metadata, explicitRules);
    }
}
