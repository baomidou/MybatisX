package com.baomidou.plugin.idea.mybatisx.sqlconvert.model;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.List;

/**
 * Result of converting a MyBatis XML statement with concrete variable values.
 */
public final class SqlConversionResult {

    public record BoundParameter(@NotNull String expression,
                                 @NotNull SqlVariableType type,
                                 @Nullable String displayValue,
                                 boolean isNull) {
    }

    private final String executableSql;
    private final String parameterizedSql;
    private final List<BoundParameter> boundParameters;
    private final int substitutedPlaceholderCount;
    private final int expandedIncludeCount;
    private final List<String> warnings;

    public SqlConversionResult(@NotNull String executableSql,
                               @NotNull String parameterizedSql,
                               @NotNull List<BoundParameter> boundParameters,
                               int substitutedPlaceholderCount,
                               int expandedIncludeCount,
                               @NotNull List<String> warnings) {
        this.executableSql = executableSql;
        this.parameterizedSql = parameterizedSql;
        this.boundParameters = Collections.unmodifiableList(boundParameters);
        this.substitutedPlaceholderCount = substitutedPlaceholderCount;
        this.expandedIncludeCount = expandedIncludeCount;
        this.warnings = Collections.unmodifiableList(warnings);
    }

    public @NotNull String getExecutableSql() {
        return executableSql;
    }

    public @NotNull String getParameterizedSql() {
        return parameterizedSql;
    }

    public @NotNull List<BoundParameter> getBoundParameters() {
        return boundParameters;
    }

    public int getSubstitutedPlaceholderCount() {
        return substitutedPlaceholderCount;
    }

    public int getExpandedIncludeCount() {
        return expandedIncludeCount;
    }

    public @NotNull List<String> getWarnings() {
        return warnings;
    }
}
