package com.baomidou.plugin.idea.mybatisx.sqlconvert.method;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;

/**
 * Pure, immutable, PSI-free intermediate representation of a MyBatis-Plus {@code default}
 * Wrapper / shortcut method. Decouples PSI parsing from MyBatis dynamic SQL rendering and
 * enables instant in-memory re-rendering when switching {@link LogicDeleteMode}.
 */
public record WrapperSqlIr(
    @NotNull String namespace,
    @NotNull String methodName,
    @Nullable String filePath,
    @NotNull OperationKind operation,
    @NotNull String tableName,
    @NotNull List<String> allEntityColumns,
    @NotNull List<String> explicitSelectColumns,
    boolean distinct,
    @NotNull List<UpdateAssignment> insertAssignments,
    @NotNull List<UpdateAssignment> updateAssignments,
    @NotNull List<ConditionNode> whereConditions,
    @NotNull List<String> groupByColumns,
    @Nullable String havingSql,
    @NotNull List<OrderByItem> orderByItems,
    @Nullable Integer limit,
    @Nullable PaginationSpec pagination,
    @Nullable String rawLastSql,
    @NotNull LogicDeleteConfig logicDeleteConfig,
    @NotNull Map<String, SqlVariableType> javaTypeHints,
    @NotNull Map<String, SqlVariableType> collectionElementHints,
    @NotNull Map<String, String> javaTypeDisplayNames,
    @NotNull List<String> warnings,
    boolean hasUnsupportedLogic
) {

    public WrapperSqlIr(
        @NotNull String namespace,
        @NotNull String methodName,
        @Nullable String filePath,
        @NotNull OperationKind operation,
        @NotNull String tableName,
        @NotNull List<String> allEntityColumns,
        @NotNull List<String> explicitSelectColumns,
        boolean distinct,
        @NotNull List<UpdateAssignment> updateAssignments,
        @NotNull List<ConditionNode> whereConditions,
        @NotNull List<String> groupByColumns,
        @Nullable String havingSql,
        @NotNull List<OrderByItem> orderByItems,
        @Nullable Integer limit,
        @Nullable String rawLastSql,
        @NotNull LogicDeleteConfig logicDeleteConfig,
        @NotNull Map<String, SqlVariableType> javaTypeHints,
        @NotNull Map<String, SqlVariableType> collectionElementHints,
        @NotNull Map<String, String> javaTypeDisplayNames,
        @NotNull List<String> warnings,
        boolean hasUnsupportedLogic
    ) {
        this(
            namespace,
            methodName,
            filePath,
            operation,
            tableName,
            allEntityColumns,
            explicitSelectColumns,
            distinct,
            List.of(),
            updateAssignments,
            whereConditions,
            groupByColumns,
            havingSql,
            orderByItems,
            limit,
            null,
            rawLastSql,
            logicDeleteConfig,
            javaTypeHints,
            collectionElementHints,
            javaTypeDisplayNames,
            warnings,
            hasUnsupportedLogic
        );
    }

    public enum OperationKind {
        INSERT,
        SELECT_LIST,
        SELECT_ONE,
        SELECT_FIRST_ONE,
        SELECT_COUNT,
        SELECT_EXISTS,
        SELECT_PAGE,
        UPDATE,
        DELETE
    }

    public record PaginationSpec(
        @NotNull ValueExpr limit,
        @Nullable ValueExpr offset
    ) {
    }

    public enum CompareOp {
        EQ("="),
        NE("!="),
        GT(">"),
        GE(">="),
        LT("<"),
        LE("<="),
        LIKE("LIKE"),
        NOT_LIKE("NOT LIKE"),
        LIKE_LEFT("LIKE"),
        LIKE_RIGHT("LIKE");

        private final String sqlOp;

        CompareOp(@NotNull String sqlOp) {
            this.sqlOp = sqlOp;
        }

        public @NotNull String getSqlOp() {
            return sqlOp;
        }
    }

    public enum Combinator {
        AND,
        OR
    }

    public sealed interface ValueExpr permits ValueExpr.Literal, ValueExpr.LiteralList, ValueExpr.Variable {

        record Literal(@NotNull String sqlLiteral) implements ValueExpr {
        }

        record LiteralList(@NotNull List<String> sqlLiterals) implements ValueExpr {
        }

        record Variable(
            @NotNull String name,
            @Nullable SqlVariableType typeHint,
            @Nullable SqlVariableType collectionElemHint,
            @Nullable String javaTypeDisplay
        ) implements ValueExpr {
        }
    }

    public sealed interface DynamicGuard permits
        DynamicGuard.Always,
        DynamicGuard.NotNull,
        DynamicGuard.NotBlank,
        DynamicGuard.NotEmptyCollection,
        DynamicGuard.CustomOgnl,
        DynamicGuard.And {

        Always ALWAYS = new Always();

        record Always() implements DynamicGuard {
        }

        record NotNull(@org.jetbrains.annotations.NotNull String varName) implements DynamicGuard {
        }

        record NotBlank(@org.jetbrains.annotations.NotNull String varName) implements DynamicGuard {
        }

        record NotEmptyCollection(@org.jetbrains.annotations.NotNull String varName) implements DynamicGuard {
        }

        record CustomOgnl(@org.jetbrains.annotations.NotNull String ognlExpression) implements DynamicGuard {
        }

        record And(@org.jetbrains.annotations.NotNull List<DynamicGuard> guards) implements DynamicGuard {
            public static @org.jetbrains.annotations.NotNull DynamicGuard combine(
                @org.jetbrains.annotations.NotNull DynamicGuard left,
                @org.jetbrains.annotations.NotNull DynamicGuard right
            ) {
                if (left instanceof Always) {
                    return right;
                }
                if (right instanceof Always) {
                    return left;
                }
                java.util.ArrayList<DynamicGuard> merged = new java.util.ArrayList<>();
                if (left instanceof And a) {
                    merged.addAll(a.guards());
                } else {
                    merged.add(left);
                }
                if (right instanceof And b) {
                    merged.addAll(b.guards());
                } else {
                    merged.add(right);
                }
                return new And(List.copyOf(merged));
            }
        }
    }

    public sealed interface ConditionNode permits
        ConditionNode.Comparison,
        ConditionNode.In,
        ConditionNode.Between,
        ConditionNode.NullCheck,
        ConditionNode.RawSql,
        ConditionNode.LogicalGroup {

        @NotNull DynamicGuard guard();

        record Comparison(
            @NotNull String column,
            @NotNull CompareOp operator,
            @NotNull ValueExpr value,
            @NotNull DynamicGuard guard
        ) implements ConditionNode {
        }

        record In(
            @NotNull String column,
            boolean negated,
            @NotNull ValueExpr value,
            @NotNull DynamicGuard guard
        ) implements ConditionNode {
        }

        /**
         * Represents both standard {@code between(col, start, end)} and dynamic
         * {@code betweenIfPresent(col, start, end)} (when {@code partialIfPresent} is true,
         * providing only {@code start} emits {@code >= start} and only {@code end} emits {@code <= end}).
         */
        record Between(
            @NotNull String column,
            boolean negated,
            @NotNull ValueExpr start,
            @NotNull ValueExpr end,
            boolean partialIfPresent,
            @NotNull DynamicGuard guard
        ) implements ConditionNode {
        }

        record NullCheck(
            @NotNull String column,
            boolean isNull,
            @NotNull DynamicGuard guard
        ) implements ConditionNode {
        }

        record RawSql(
            @NotNull String sqlTemplate,
            @NotNull List<ValueExpr> params,
            @NotNull DynamicGuard guard
        ) implements ConditionNode {
        }

        record LogicalGroup(
            @NotNull Combinator combinator,
            @NotNull List<ConditionNode> children,
            @NotNull DynamicGuard guard
        ) implements ConditionNode {
        }
    }

    public record UpdateAssignment(
        @NotNull String column,
        @Nullable ValueExpr value,
        @Nullable String rawSql,
        @NotNull DynamicGuard guard
    ) {
    }

    public record OrderByItem(
        @NotNull String column,
        boolean ascending,
        @NotNull DynamicGuard guard
    ) {
    }

    public WrapperSqlIr {
        allEntityColumns = List.copyOf(allEntityColumns);
        explicitSelectColumns = List.copyOf(explicitSelectColumns);
        insertAssignments = List.copyOf(insertAssignments);
        updateAssignments = List.copyOf(updateAssignments);
        whereConditions = List.copyOf(whereConditions);
        groupByColumns = List.copyOf(groupByColumns);
        orderByItems = List.copyOf(orderByItems);
        javaTypeHints = Map.copyOf(javaTypeHints);
        collectionElementHints = Map.copyOf(collectionElementHints);
        javaTypeDisplayNames = Map.copyOf(javaTypeDisplayNames);
        warnings = List.copyOf(warnings);
    }

    public @NotNull String statementKey() {
        String prefix = (filePath != null && !filePath.isBlank()) ? filePath : namespace;
        return prefix + "#" + methodName;
    }
}
