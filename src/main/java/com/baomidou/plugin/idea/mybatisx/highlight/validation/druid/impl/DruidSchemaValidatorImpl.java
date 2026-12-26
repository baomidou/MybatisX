package com.baomidou.plugin.idea.mybatisx.highlight.validation.druid.impl;

import com.baomidou.plugin.idea.mybatisx.highlight.validation.MappedSqlBuilder;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.SqlSchemaIssue;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.SqlSchemaMetadata;

import com.alibaba.druid.sql.ast.SQLExpr;
import com.alibaba.druid.sql.ast.SQLName;
import com.alibaba.druid.sql.ast.SQLObject;
import com.alibaba.druid.sql.ast.SQLOrderBy;
import com.alibaba.druid.sql.ast.SQLOver;
import com.alibaba.druid.sql.ast.SQLStatement;
import com.alibaba.druid.sql.ast.SQLWindow;
import com.alibaba.druid.sql.ast.expr.SQLAggregateExpr;
import com.alibaba.druid.sql.ast.expr.SQLAllColumnExpr;
import com.alibaba.druid.sql.ast.expr.SQLAllExpr;
import com.alibaba.druid.sql.ast.expr.SQLAnyExpr;
import com.alibaba.druid.sql.ast.expr.SQLArrayExpr;
import com.alibaba.druid.sql.ast.expr.SQLBetweenExpr;
import com.alibaba.druid.sql.ast.expr.SQLBinaryOpExpr;
import com.alibaba.druid.sql.ast.expr.SQLBinaryOpExprGroup;
import com.alibaba.druid.sql.ast.expr.SQLCaseExpr;
import com.alibaba.druid.sql.ast.expr.SQLCastExpr;
import com.alibaba.druid.sql.ast.expr.SQLDefaultExpr;
import com.alibaba.druid.sql.ast.expr.SQLExistsExpr;
import com.alibaba.druid.sql.ast.expr.SQLExtractExpr;
import com.alibaba.druid.sql.ast.expr.SQLGroupingSetExpr;
import com.alibaba.druid.sql.ast.expr.SQLIdentifierExpr;
import com.alibaba.druid.sql.ast.expr.SQLInListExpr;
import com.alibaba.druid.sql.ast.expr.SQLInSubQueryExpr;
import com.alibaba.druid.sql.ast.expr.SQLIntervalExpr;
import com.alibaba.druid.sql.ast.expr.SQLJSONExpr;
import com.alibaba.druid.sql.ast.expr.SQLListExpr;
import com.alibaba.druid.sql.ast.expr.SQLLiteralExpr;
import com.alibaba.druid.sql.ast.expr.SQLMethodInvokeExpr;
import com.alibaba.druid.sql.ast.expr.SQLNotExpr;
import com.alibaba.druid.sql.ast.expr.SQLPropertyExpr;
import com.alibaba.druid.sql.ast.expr.SQLQueryExpr;
import com.alibaba.druid.sql.ast.expr.SQLSomeExpr;
import com.alibaba.druid.sql.ast.expr.SQLUnaryExpr;
import com.alibaba.druid.sql.ast.expr.SQLValuesExpr;
import com.alibaba.druid.sql.ast.expr.SQLVariantRefExpr;
import com.alibaba.druid.sql.ast.statement.SQLDeleteStatement;
import com.alibaba.druid.sql.ast.statement.SQLExprTableSource;
import com.alibaba.druid.sql.ast.statement.SQLInsertStatement;
import com.alibaba.druid.sql.ast.statement.SQLJoinTableSource;
import com.alibaba.druid.sql.ast.statement.SQLReplaceStatement;
import com.alibaba.druid.sql.ast.statement.SQLSelect;
import com.alibaba.druid.sql.ast.statement.SQLSelectGroupByClause;
import com.alibaba.druid.sql.ast.statement.SQLSelectItem;
import com.alibaba.druid.sql.ast.statement.SQLSelectOrderByItem;
import com.alibaba.druid.sql.ast.statement.SQLSelectQuery;
import com.alibaba.druid.sql.ast.statement.SQLSelectQueryBlock;
import com.alibaba.druid.sql.ast.statement.SQLSelectStatement;
import com.alibaba.druid.sql.ast.statement.SQLSubqueryTableSource;
import com.alibaba.druid.sql.ast.statement.SQLTableSource;
import com.alibaba.druid.sql.ast.statement.SQLUnionQuery;
import com.alibaba.druid.sql.ast.statement.SQLUnionQueryTableSource;
import com.alibaba.druid.sql.ast.statement.SQLUpdateSetItem;
import com.alibaba.druid.sql.ast.statement.SQLUpdateStatement;
import com.alibaba.druid.sql.ast.statement.SQLWithSubqueryClause;
import com.alibaba.druid.sql.dialect.mysql.ast.statement.MySqlDeleteStatement;
import com.alibaba.druid.sql.dialect.mysql.ast.statement.MySqlInsertStatement;
import com.alibaba.druid.sql.dialect.postgresql.ast.stmt.PGInsertStatement;
import com.baomidou.plugin.idea.mybatisx.format.dialect.BuiltInDialects;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlDialect;
import com.baomidou.plugin.idea.mybatisx.format.lexer.SqlLexer;
import com.baomidou.plugin.idea.mybatisx.format.lexer.SqlLexer.TokenSpan;
import com.baomidou.plugin.idea.mybatisx.format.lexer.SqlTokenType;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.SqlSchemaIssue.Kind;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.SqlSchemaMetadata.TableLookup;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.rules.SqlValidationRuleRegistry;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.rules.SqlValidationRuleSet;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Semantic validator operating on Alibaba Druid SQL ASTs to verify table names, table/alias qualifiers,
 * and column names against {@link SqlSchemaMetadata} (DataGrip or MyBatisX standalone metadata),
 * mapping every diagnostic accurately back to the original SQL / MyBatis XML source offsets.
 * <p>
 * Pure Java with zero IntelliJ Platform or {@code com.intellij.database.*} dependencies.
 */
public final class DruidSchemaValidatorImpl {

    private static final SqlLexer LEXER = new SqlLexer();
    private static final String DYNAMIC_PLACEHOLDER = "__mbx_dyn__";
    private static final int MAX_ISSUES_PER_STATEMENT = 32;

    private static final Set<String> TABLE_INTRO_KEYWORDS = Set.of(
        "from", "join", "straight_join", "into", "update", "using"
    );

    private DruidSchemaValidatorImpl() {
    }

    public static @NotNull List<SqlSchemaIssue> validate(@NotNull List<SQLStatement> statements,
                                                         @NotNull String originalSource,
                                                         @NotNull MappedSqlBuilder builder,
                                                         @Nullable SqlDialect dialect,
                                                         @Nullable SqlSchemaMetadata metadata) {
        return validate(statements, originalSource, builder, dialect, metadata, null);
    }

    public static @NotNull List<SqlSchemaIssue> validate(@NotNull List<SQLStatement> statements,
                                                         @NotNull String originalSource,
                                                         @NotNull MappedSqlBuilder builder,
                                                         @Nullable SqlDialect dialect,
                                                         @Nullable SqlSchemaMetadata metadata,
                                                         @Nullable SqlValidationRuleSet explicitRules) {
        if (statements.isEmpty()) {
            return List.of();
        }
        SqlDialect resolvedDialect = dialect != null ? dialect : BuiltInDialects.ansi();
        SqlSchemaMetadata resolvedMeta = metadata != null ? metadata : SqlSchemaMetadata.EMPTY;
        SqlValidationRuleSet resolvedRules = explicitRules != null
            ? explicitRules
            : SqlValidationRuleRegistry.resolve(resolvedDialect);
        String normalizedSql = builder.build();
        if (normalizedSql.isBlank()) {
            return List.of();
        }
        ValidationContext ctx = new ValidationContext(
            originalSource, normalizedSql, builder, resolvedDialect, resolvedMeta, resolvedRules
        );
        for (SQLStatement stmt : statements) {
            if (stmt == null || ctx.issues.size() >= MAX_ISSUES_PER_STATEMENT) {
                break;
            }
            validateStatement(stmt, ctx);
        }
        return ctx.issues;
    }

    private static void validateStatement(@NotNull SQLStatement stmt, @NotNull ValidationContext ctx) {
        if (stmt instanceof SQLSelectStatement selectStmt) {
            validateSelect(selectStmt.getSelect(), null, ctx);
        } else if (stmt instanceof SQLInsertStatement insertStmt) {
            validateInsert(insertStmt, ctx);
        } else if (stmt instanceof SQLReplaceStatement replaceStmt) {
            validateReplace(replaceStmt, ctx);
        } else if (stmt instanceof SQLUpdateStatement updateStmt) {
            validateUpdate(updateStmt, ctx);
        } else if (stmt instanceof SQLDeleteStatement deleteStmt) {
            validateDelete(deleteStmt, ctx);
        }
    }

    // -------------------------------------------------------------------------
    // SELECT / WITH / UNION
    // -------------------------------------------------------------------------

    private static @Nullable TableBinding validateSelect(@Nullable SQLSelect select,
                                                         @Nullable QueryScope parentScope,
                                                         @NotNull ValidationContext ctx) {
        if (select == null) {
            return null;
        }
        QueryScope withScope = parentScope;
        SQLWithSubqueryClause withClause = select.getWithSubQuery();
        if (withClause != null && withClause.getEntries() != null && !withClause.getEntries().isEmpty()) {
            withScope = new QueryScope(parentScope);
            registerWithClause(withClause, withScope, ctx);
        }

        SQLSelectQuery query = select.getQuery();
        QueryScope outerOrderScope = null;
        TableBinding projection = null;
        if (query instanceof SQLSelectQueryBlock block) {
            BlockResult res = validateQueryBlock(block, withScope, ctx);
            outerOrderScope = res.scope;
            projection = res.projectedBinding;
        } else if (query instanceof SQLUnionQuery union) {
            BlockResult res = validateUnionQuery(union, withScope, ctx);
            outerOrderScope = res.scope;
            projection = res.projectedBinding;
        }

        if (select.getOrderBy() != null && outerOrderScope != null) {
            validateOrderBy(select.getOrderBy(), outerOrderScope, true, ctx);
        }
        return projection;
    }

    private static @NotNull BlockResult validateUnionQuery(@NotNull SQLUnionQuery union,
                                                           @Nullable QueryScope parentScope,
                                                           @NotNull ValidationContext ctx) {
        QueryScope withScope = parentScope;
        if (union.getWith() != null && union.getWith().getEntries() != null && !union.getWith().getEntries().isEmpty()) {
            withScope = new QueryScope(parentScope);
            registerWithClause(union.getWith(), withScope, ctx);
        }

        List<SQLSelectQuery> branches = new ArrayList<>();
        collectUnionBranches(union, branches);

        BlockResult firstResult = null;
        for (SQLSelectQuery branch : branches) {
            if (branch instanceof SQLSelectQueryBlock block) {
                BlockResult res = validateQueryBlock(block, withScope, ctx);
                if (firstResult == null) {
                    firstResult = res;
                }
            } else if (branch instanceof SQLUnionQuery nested) {
                BlockResult res = validateUnionQuery(nested, withScope, ctx);
                if (firstResult == null) {
                    firstResult = res;
                }
            }
        }

        if (union.getOrderBy() != null && firstResult != null) {
            validateOrderBy(union.getOrderBy(), firstResult.scope, true, ctx);
        }
        return firstResult != null ? firstResult : new BlockResult(new QueryScope(withScope), null);
    }

    private static void collectUnionBranches(@NotNull SQLUnionQuery union, @NotNull List<SQLSelectQuery> out) {
        List<SQLSelectQuery> relations = union.getRelations();
        if (relations != null && !relations.isEmpty()) {
            for (SQLSelectQuery rel : relations) {
                if (rel instanceof SQLUnionQuery nested) {
                    collectUnionBranches(nested, out);
                } else if (rel != null) {
                    out.add(rel);
                }
            }
            return;
        }
        if (union.getLeft() instanceof SQLUnionQuery leftUnion) {
            collectUnionBranches(leftUnion, out);
        } else if (union.getLeft() != null) {
            out.add(union.getLeft());
        }
        if (union.getRight() instanceof SQLUnionQuery rightUnion) {
            collectUnionBranches(rightUnion, out);
        } else if (union.getRight() != null) {
            out.add(union.getRight());
        }
    }

    private static void registerWithClause(@NotNull SQLWithSubqueryClause withClause,
                                           @NotNull QueryScope scope,
                                           @NotNull ValidationContext ctx) {
        for (SQLWithSubqueryClause.Entry entry : withClause.getEntries()) {
            if (entry == null) {
                continue;
            }
            String cteName = stripQuotes(entry.getAlias());
            if (cteName.isEmpty()) {
                continue;
            }
            Map<String, String> explicitCols = extractExplicitColumnNames(entry.getColumns());
            // For recursive CTEs, register stub binding before validating body so self-references resolve
            if (Boolean.TRUE.equals(withClause.getRecursive())) {
                scope.registerCte(cteName, new TableBinding(
                    cteName.toLowerCase(Locale.ROOT), cteName, cteName, null, explicitCols, true
                ));
            }
            TableBinding bodyProjection = null;
            if (entry.getSubQuery() != null) {
                bodyProjection = validateSelect(entry.getSubQuery(), scope, ctx);
            }
            Map<String, String> finalCols = explicitCols != null
                ? explicitCols
                : (bodyProjection != null ? bodyProjection.columnsLowerToOriginal : null);
            scope.registerCte(cteName, new TableBinding(
                cteName.toLowerCase(Locale.ROOT), cteName, cteName, null, finalCols, true
            ));
        }
    }

    private static @NotNull BlockResult validateQueryBlock(@NotNull SQLSelectQueryBlock block,
                                                           @Nullable QueryScope parentScope,
                                                           @NotNull ValidationContext ctx) {
        QueryScope scope = new QueryScope(parentScope);

        // 1. Collect FROM / JOIN table sources first, deferring ON/USING validation until scope has all joined tables
        List<JoinConditionTask> joinTasks = new ArrayList<>();
        if (block.getFrom() != null) {
            collectTableSource(block.getFrom(), scope, joinTasks, ctx);
        }

        // 2. Validate JOIN ON / USING conditions
        for (JoinConditionTask task : joinTasks) {
            if (task.condition != null) {
                validateExpr(task.condition, scope, false, ctx);
            }
            if (task.usingCols != null) {
                for (SQLExpr col : task.usingCols) {
                    validateExpr(col, scope, false, ctx);
                }
            }
        }

        // 3. Collect SELECT projection aliases (valid in GROUP BY, HAVING, ORDER BY, QUALIFY)
        List<SQLSelectItem> selectItems = block.getSelectList();
        if (selectItems != null) {
            for (SQLSelectItem item : selectItems) {
                if (item == null) {
                    continue;
                }
                String alias = stripQuotes(item.getAlias());
                if (!alias.isEmpty()) {
                    scope.selectAliasesLower.add(alias.toLowerCase(Locale.ROOT));
                }
            }
        }

        // 4. Validate SELECT expressions
        boolean allowAliasInSelect = ctx.allowsSelectAliasInSameSelect();
        if (selectItems != null) {
            for (SQLSelectItem item : selectItems) {
                if (item != null && item.getExpr() != null) {
                    validateExpr(item.getExpr(), scope, allowAliasInSelect, ctx);
                }
            }
        }

        // 5. Validate WHERE
        if (block.getWhere() != null) {
            validateExpr(block.getWhere(), scope, allowAliasInSelect, ctx);
        }

        // 6. Validate START WITH / CONNECT BY (Oracle hierarchical queries)
        if (block.getStartWith() != null) {
            validateExpr(block.getStartWith(), scope, false, ctx);
        }
        if (block.getConnectBy() != null) {
            validateExpr(block.getConnectBy(), scope, false, ctx);
        }

        // 7. Validate GROUP BY + HAVING
        SQLSelectGroupByClause groupBy = block.getGroupBy();
        if (groupBy != null) {
            if (groupBy.getItems() != null) {
                for (SQLExpr item : groupBy.getItems()) {
                    validateExpr(item, scope, true, ctx);
                }
            }
            if (groupBy.getHaving() != null) {
                validateExpr(groupBy.getHaving(), scope, true, ctx);
            }
        }

        // 8. Validate QUALIFY & WINDOW clauses
        if (block.getQualify() != null) {
            validateExpr(block.getQualify(), scope, true, ctx);
        }
        if (block.getWindows() != null) {
            for (SQLWindow win : block.getWindows()) {
                if (win != null && win.getOver() != null) {
                    validateOver(win.getOver(), scope, ctx);
                }
            }
        }

        // 9. Validate ORDER BY
        if (block.getOrderBy() != null) {
            validateOrderBy(block.getOrderBy(), scope, true, ctx);
        }

        // Build projected column map in case this query block is a subquery / CTE
        Map<String, String> projectedCols = extractProjectedColumns(selectItems, scope);
        TableBinding projectedBinding = new TableBinding(null, null, "", null, projectedCols, true);
        return new BlockResult(scope, projectedBinding);
    }

    private static @Nullable Map<String, String> extractProjectedColumns(@Nullable List<SQLSelectItem> items,
                                                                         @NotNull QueryScope innerScope) {
        if (items == null || items.isEmpty()) {
            return null;
        }
        Map<String, String> cols = new LinkedHashMap<>();
        for (SQLSelectItem item : items) {
            if (item == null) {
                continue;
            }
            SQLExpr expr = item.getExpr();
            if (expr instanceof SQLAllColumnExpr) {
                if (innerScope.hasOpaqueSource || innerScope.tableSources.isEmpty()) {
                    return null;
                }
                for (TableBinding tb : innerScope.tableSources) {
                    if (tb.columnsLowerToOriginal == null) {
                        return null;
                    }
                    cols.putAll(tb.columnsLowerToOriginal);
                }
                continue;
            }
            if (expr instanceof SQLPropertyExpr prop && "*".equals(prop.getName())) {
                String owner = extractSimpleIdentifier(prop.getOwner());
                if (owner == null) {
                    return null;
                }
                TableBinding tb = innerScope.lookupQualifier(owner.toLowerCase(Locale.ROOT));
                if (tb == null || tb.columnsLowerToOriginal == null) {
                    return null;
                }
                cols.putAll(tb.columnsLowerToOriginal);
                continue;
            }
            String alias = stripQuotes(item.getAlias());
            if (!alias.isEmpty()) {
                cols.putIfAbsent(alias.toLowerCase(Locale.ROOT), alias);
                continue;
            }
            if (expr instanceof SQLIdentifierExpr id) {
                String name = stripQuotes(id.getName());
                if (!name.isEmpty() && !isDynamicPlaceholder(name)) {
                    cols.putIfAbsent(name.toLowerCase(Locale.ROOT), name);
                    continue;
                }
            }
            if (expr instanceof SQLPropertyExpr prop) {
                String name = stripQuotes(prop.getName());
                if (!name.isEmpty() && !isDynamicPlaceholder(name)) {
                    cols.putIfAbsent(name.toLowerCase(Locale.ROOT), name);
                    continue;
                }
            }
            // Complex unaliased expression -> cannot safely enumerate all projected columns
            return null;
        }
        return cols.isEmpty() ? null : cols;
    }

    // -------------------------------------------------------------------------
    // INSERT / REPLACE / UPDATE / DELETE
    // -------------------------------------------------------------------------

    private static void validateInsert(@NotNull SQLInsertStatement stmt, @NotNull ValidationContext ctx) {
        QueryScope scope = new QueryScope(null);
        if (stmt.getWith() != null && stmt.getWith().getEntries() != null && !stmt.getWith().getEntries().isEmpty()) {
            registerWithClause(stmt.getWith(), scope, ctx);
        }

        TableBinding targetBinding = resolveExprTableSource(stmt.getTableSource(), scope, ctx);
        if (targetBinding != null) {
            scope.addTableBinding(targetBinding);
            scope.upsertTargetBinding = targetBinding;
            String rowAlias = stripQuotes(stmt.getAlias());
            if (!rowAlias.isEmpty() && !rowAlias.equalsIgnoreCase(targetBinding.displayAlias)) {
                scope.byQualifierLower.putIfAbsent(rowAlias.toLowerCase(Locale.ROOT), targetBinding);
            }
        }

        validateInsertTargetColumns(stmt.getColumns(), targetBinding, ctx);

        if (stmt.getQuery() != null) {
            validateSelect(stmt.getQuery(), scope.ctesByLowerName.isEmpty() ? null : scope, ctx);
        }

        if (stmt.getValuesList() != null) {
            for (SQLInsertStatement.ValuesClause vc : stmt.getValuesList()) {
                if (vc != null && vc.getValues() != null) {
                    for (SQLExpr val : vc.getValues()) {
                        validateValueExprSubqueriesOnly(val, scope, ctx);
                    }
                }
            }
        }

        if (stmt instanceof MySqlInsertStatement mysqlIns && mysqlIns.getDuplicateKeyUpdate() != null) {
            for (SQLExpr updExpr : mysqlIns.getDuplicateKeyUpdate()) {
                if (updExpr instanceof SQLBinaryOpExpr bin) {
                    validateColumnTargetExpr(bin.getLeft(), scope, targetBinding, ctx);
                    validateExpr(bin.getRight(), scope, false, ctx);
                } else {
                    validateExpr(updExpr, scope, false, ctx);
                }
            }
        }

        if (stmt instanceof PGInsertStatement pgIns) {
            if (pgIns.getOnConflictTarget() != null) {
                validateInsertTargetColumns(pgIns.getOnConflictTarget(), targetBinding, ctx);
            }
            if (pgIns.getOnConflictWhere() != null) {
                validateExpr(pgIns.getOnConflictWhere(), scope, false, ctx);
            }
            if (pgIns.getOnConflictUpdateSetItems() != null) {
                for (SQLUpdateSetItem setItem : pgIns.getOnConflictUpdateSetItems()) {
                    if (setItem == null) {
                        continue;
                    }
                    validateColumnTargetExpr(setItem.getColumn(), scope, targetBinding, ctx);
                    validateExpr(setItem.getValue(), scope, false, ctx);
                }
            }
            if (pgIns.getOnConflictUpdateWhere() != null) {
                validateExpr(pgIns.getOnConflictUpdateWhere(), scope, false, ctx);
            }
            if (pgIns.getReturning() != null) {
                validateExpr(pgIns.getReturning(), scope, false, ctx);
            }
        }
    }

    private static void validateReplace(@NotNull SQLReplaceStatement stmt, @NotNull ValidationContext ctx) {
        QueryScope scope = new QueryScope(null);
        TableBinding targetBinding = resolveExprTableSource(stmt.getTableSource(), scope, ctx);
        if (targetBinding != null) {
            scope.addTableBinding(targetBinding);
        }
        validateInsertTargetColumns(stmt.getColumns(), targetBinding, ctx);
        if (stmt.getQuery() != null && stmt.getQuery().getSubQuery() != null) {
            validateSelect(stmt.getQuery().getSubQuery(), null, ctx);
        }
        if (stmt.getValuesList() != null) {
            for (SQLInsertStatement.ValuesClause vc : stmt.getValuesList()) {
                if (vc != null && vc.getValues() != null) {
                    for (SQLExpr val : vc.getValues()) {
                        validateValueExprSubqueriesOnly(val, scope, ctx);
                    }
                }
            }
        }
    }

    private static void validateInsertTargetColumns(@Nullable List<SQLExpr> columns,
                                                    @Nullable TableBinding targetBinding,
                                                    @NotNull ValidationContext ctx) {
        if (columns == null || columns.isEmpty() || targetBinding == null || targetBinding.columnsLowerToOriginal == null) {
            return;
        }
        for (SQLExpr colExpr : columns) {
            if (colExpr instanceof SQLIdentifierExpr id) {
                String colName = stripQuotes(id.getName());
                if (colName.isEmpty() || isDynamicPlaceholder(colName)) {
                    continue;
                }
                if (!targetBinding.columnsLowerToOriginal.containsKey(colName.toLowerCase(Locale.ROOT))) {
                    reportUnknownColumn(id, null, colName, targetBinding.tableName, targetBinding.columnsLowerToOriginal.values(), ctx);
                }
            } else if (colExpr instanceof SQLPropertyExpr prop) {
                String colName = stripQuotes(prop.getName());
                if (colName.isEmpty() || isDynamicPlaceholder(colName)) {
                    continue;
                }
                if (!targetBinding.columnsLowerToOriginal.containsKey(colName.toLowerCase(Locale.ROOT))) {
                    String owner = extractSimpleIdentifier(prop.getOwner());
                    reportUnknownColumn(prop, owner, colName, targetBinding.tableName, targetBinding.columnsLowerToOriginal.values(), ctx);
                }
            }
        }
    }

    /**
     * Inside INSERT VALUES(...), only validate nested scalar subqueries rather than treating
     * bare identifiers (such as dialect constants/sequences) as table columns.
     */
    private static void validateValueExprSubqueriesOnly(@Nullable SQLExpr expr,
                                                        @NotNull QueryScope scope,
                                                        @NotNull ValidationContext ctx) {
        if (expr == null) {
            return;
        }
        if (expr instanceof SQLQueryExpr q) {
            validateSelect(q.getSubQuery(), scope, ctx);
        } else if (expr instanceof SQLBinaryOpExpr bin) {
            validateValueExprSubqueriesOnly(bin.getLeft(), scope, ctx);
            validateValueExprSubqueriesOnly(bin.getRight(), scope, ctx);
        } else if (expr instanceof SQLMethodInvokeExpr fn && fn.getArguments() != null) {
            for (SQLExpr arg : fn.getArguments()) {
                validateValueExprSubqueriesOnly(arg, scope, ctx);
            }
        } else if (expr instanceof SQLCaseExpr caseExpr) {
            validateValueExprSubqueriesOnly(caseExpr.getValueExpr(), scope, ctx);
            if (caseExpr.getItems() != null) {
                for (SQLCaseExpr.Item item : caseExpr.getItems()) {
                    if (item != null) {
                        validateValueExprSubqueriesOnly(item.getConditionExpr(), scope, ctx);
                        validateValueExprSubqueriesOnly(item.getValueExpr(), scope, ctx);
                    }
                }
            }
            validateValueExprSubqueriesOnly(caseExpr.getElseExpr(), scope, ctx);
        }
    }

    private static void validateUpdate(@NotNull SQLUpdateStatement stmt, @NotNull ValidationContext ctx) {
        QueryScope scope = new QueryScope(null);
        if (stmt.getWith() != null && stmt.getWith().getEntries() != null && !stmt.getWith().getEntries().isEmpty()) {
            registerWithClause(stmt.getWith(), scope, ctx);
        }
        List<JoinConditionTask> joinTasks = new ArrayList<>();
        if (stmt.getTableSource() != null) {
            collectTableSource(stmt.getTableSource(), scope, joinTasks, ctx);
        }
        if (stmt.getFrom() != null) {
            collectTableSource(stmt.getFrom(), scope, joinTasks, ctx);
        }
        for (JoinConditionTask task : joinTasks) {
            if (task.condition != null) {
                validateExpr(task.condition, scope, false, ctx);
            }
            if (task.usingCols != null) {
                for (SQLExpr col : task.usingCols) {
                    validateExpr(col, scope, false, ctx);
                }
            }
        }

        TableBinding primaryTarget = scope.tableSources.size() == 1 ? scope.tableSources.get(0) : null;
        if (stmt.getItems() != null) {
            for (SQLUpdateSetItem item : stmt.getItems()) {
                if (item == null) {
                    continue;
                }
                validateColumnTargetExpr(item.getColumn(), scope, primaryTarget, ctx);
                validateExpr(item.getValue(), scope, false, ctx);
            }
        }
        if (stmt.getWhere() != null) {
            validateExpr(stmt.getWhere(), scope, false, ctx);
        }
        if (stmt.getOrderBy() != null) {
            validateOrderBy(stmt.getOrderBy(), scope, false, ctx);
        }
        if (stmt.getReturning() != null) {
            for (SQLExpr ret : stmt.getReturning()) {
                validateExpr(ret, scope, false, ctx);
            }
        }
    }

    private static void validateDelete(@NotNull SQLDeleteStatement stmt, @NotNull ValidationContext ctx) {
        QueryScope scope = new QueryScope(null);
        if (stmt.getWith() != null && stmt.getWith().getEntries() != null && !stmt.getWith().getEntries().isEmpty()) {
            registerWithClause(stmt.getWith(), scope, ctx);
        }
        List<JoinConditionTask> joinTasks = new ArrayList<>();
        if (stmt.getFrom() != null) {
            // Multi-table DELETE (e.g. DELETE u FROM t_user u JOIN t_dept d ON ...):
            // getFrom() holds the real tables; getTableSource() holds target alias(es).
            collectTableSource(stmt.getFrom(), scope, joinTasks, ctx);
            if (stmt.getUsing() != null) {
                collectTableSource(stmt.getUsing(), scope, joinTasks, ctx);
            }
        } else {
            if (stmt.getTableSource() != null) {
                collectTableSource(stmt.getTableSource(), scope, joinTasks, ctx);
            }
            if (stmt.getUsing() != null) {
                collectTableSource(stmt.getUsing(), scope, joinTasks, ctx);
            }
        }
        for (JoinConditionTask task : joinTasks) {
            if (task.condition != null) {
                validateExpr(task.condition, scope, false, ctx);
            }
            if (task.usingCols != null) {
                for (SQLExpr col : task.usingCols) {
                    validateExpr(col, scope, false, ctx);
                }
            }
        }
        if (stmt.getWhere() != null) {
            validateExpr(stmt.getWhere(), scope, false, ctx);
        }
        if (stmt instanceof MySqlDeleteStatement mysqlDel && mysqlDel.getOrderBy() != null) {
            validateOrderBy(mysqlDel.getOrderBy(), scope, false, ctx);
        }
    }

    private static void validateColumnTargetExpr(@Nullable SQLExpr target,
                                                 @NotNull QueryScope scope,
                                                 @Nullable TableBinding singleTarget,
                                                 @NotNull ValidationContext ctx) {
        if (target == null) {
            return;
        }
        if (target instanceof SQLListExpr listExpr && listExpr.getItems() != null) {
            for (SQLExpr item : listExpr.getItems()) {
                validateColumnTargetExpr(item, scope, singleTarget, ctx);
            }
            return;
        }
        if (target instanceof SQLIdentifierExpr id && singleTarget != null) {
            if (singleTarget.columnsLowerToOriginal == null) {
                return;
            }
            String colName = stripQuotes(id.getName());
            if (colName.isEmpty() || isDynamicPlaceholder(colName)) {
                return;
            }
            if (!singleTarget.columnsLowerToOriginal.containsKey(colName.toLowerCase(Locale.ROOT))) {
                reportUnknownColumn(id, null, colName, singleTarget.tableName, singleTarget.columnsLowerToOriginal.values(), ctx);
            }
            return;
        }
        validateExpr(target, scope, false, ctx);
    }

    // -------------------------------------------------------------------------
    // Table Source Collection
    // -------------------------------------------------------------------------

    private static void collectTableSource(@NotNull SQLTableSource tableSource,
                                           @NotNull QueryScope scope,
                                           @NotNull List<JoinConditionTask> joinTasks,
                                           @NotNull ValidationContext ctx) {
        if (tableSource instanceof SQLJoinTableSource join) {
            if (join.getLeft() != null) {
                collectTableSource(join.getLeft(), scope, joinTasks, ctx);
            }
            if (join.getRight() != null) {
                collectTableSource(join.getRight(), scope, joinTasks, ctx);
            }
            if (join.getCondition() != null || (join.getUsing() != null && !join.getUsing().isEmpty())) {
                joinTasks.add(new JoinConditionTask(join.getCondition(), join.getUsing()));
            }
            return;
        }

        if (tableSource instanceof SQLExprTableSource exprTs) {
            TableBinding binding = resolveExprTableSource(exprTs, scope, ctx);
            if (binding != null) {
                scope.addTableBinding(binding);
            }
            return;
        }

        if (tableSource instanceof SQLSubqueryTableSource subTs) {
            TableBinding innerProj = validateSelect(subTs.getSelect(), scope, ctx);
            String alias = stripQuotes(subTs.getAlias());
            Map<String, String> explicitCols = extractExplicitColumnNames(subTs.getColumns());
            Map<String, String> cols = explicitCols != null
                ? explicitCols
                : (innerProj != null ? innerProj.columnsLowerToOriginal : null);
            String qualKey = alias.isEmpty() ? null : alias.toLowerCase(Locale.ROOT);
            scope.addTableBinding(new TableBinding(qualKey, alias.isEmpty() ? null : alias, alias, null, cols, true));
            return;
        }

        if (tableSource instanceof SQLUnionQueryTableSource unionTs) {
            BlockResult innerRes = unionTs.getUnion() != null
                ? validateUnionQuery(unionTs.getUnion(), scope, ctx)
                : null;
            String alias = stripQuotes(unionTs.getAlias());
            Map<String, String> explicitCols = extractExplicitColumnNames(unionTs.getColumns());
            Map<String, String> cols = explicitCols != null
                ? explicitCols
                : (innerRes != null && innerRes.projectedBinding != null
                    ? innerRes.projectedBinding.columnsLowerToOriginal
                    : null);
            String qualKey = alias.isEmpty() ? null : alias.toLowerCase(Locale.ROOT);
            scope.addTableBinding(new TableBinding(qualKey, alias.isEmpty() ? null : alias, alias, null, cols, true));
            return;
        }

        // Other table sources (VALUES, UNNEST, LATERAL VIEW, table-valued functions) -> opaque binding
        String alias = stripQuotes(tableSource.getAlias());
        scope.hasOpaqueSource = true;
        if (!alias.isEmpty()) {
            scope.addTableBinding(new TableBinding(alias.toLowerCase(Locale.ROOT), alias, alias, null, null, true));
        }
    }

    private static @Nullable TableBinding resolveExprTableSource(@Nullable SQLExprTableSource ts,
                                                                 @NotNull QueryScope scope,
                                                                 @NotNull ValidationContext ctx) {
        if (ts == null) {
            return null;
        }
        String rawTable = ts.getTableName();
        String tableName = stripQuotes(rawTable);
        String explicitSchema = stripQuotes(ts.getSchema());
        if (explicitSchema.isEmpty()) {
            explicitSchema = null;
        }
        String alias = stripQuotes(ts.getAlias());

        if (tableName.isEmpty() || isDynamicPlaceholder(tableName) || isDynamicPlaceholder(explicitSchema)) {
            scope.hasOpaqueSource = true;
            if (!alias.isEmpty()) {
                return new TableBinding(alias.toLowerCase(Locale.ROOT), alias, tableName, explicitSchema, null, false);
            }
            return null;
        }

        String lowerTable = tableName.toLowerCase(Locale.ROOT);
        if ("dual".equals(lowerTable) && explicitSchema == null) {
            return null;
        }

        String effectiveQual = !alias.isEmpty() ? alias : tableName;
        String qualKey = effectiveQual.toLowerCase(Locale.ROOT);

        // 1. Check CTEs in visible scope (only when no explicit schema qualifier)
        if (explicitSchema == null) {
            TableBinding cte = scope.lookupCte(lowerTable);
            if (cte != null) {
                return new TableBinding(qualKey, effectiveQual, cte.tableName, null, cte.columnsLowerToOriginal, true);
            }
        }

        // 2. Check physical table metadata if loaded
        if (ctx.metadata.hasLoadedTables()) {
            TableLookup lookup = ctx.metadata.lookupTable(explicitSchema, tableName);
            if (lookup == TableLookup.NOT_FOUND) {
                SQLObject anchor = ts.getExpr() != null ? ts.getExpr() : ts;
                Collection<String> available = ctx.metadata.getAvailableTableNames(explicitSchema);
                String suggestion = findClosestMatch(tableName, available);
                ctx.reportIssue(
                    Kind.UNKNOWN_TABLE,
                    anchor,
                    explicitSchema,
                    tableName,
                    true,
                    tableName,
                    explicitSchema,
                    null,
                    suggestion
                );
                // Register with unknown columns so downstream column refs on this table do not cascade errors
                return new TableBinding(qualKey, effectiveQual, tableName, explicitSchema, null, false);
            }
            if (lookup == TableLookup.EXISTS) {
                Map<String, String> cols = ctx.loadColumnsMap(explicitSchema, tableName);
                return new TableBinding(qualKey, effectiveQual, tableName, explicitSchema, cols, false);
            }
        }

        // 3. Metadata not loaded or external schema unintrospected -> keep binding for qualifier checking
        return new TableBinding(qualKey, effectiveQual, tableName, explicitSchema, null, false);
    }

    // -------------------------------------------------------------------------
    // Expression Validation
    // -------------------------------------------------------------------------

    private static void validateOrderBy(@Nullable SQLOrderBy orderBy,
                                        @NotNull QueryScope scope,
                                        boolean allowSelectAliases,
                                        @NotNull ValidationContext ctx) {
        if (orderBy == null || orderBy.getItems() == null) {
            return;
        }
        for (SQLSelectOrderByItem item : orderBy.getItems()) {
            if (item != null && item.getExpr() != null) {
                validateExpr(item.getExpr(), scope, allowSelectAliases, ctx);
            }
        }
    }

    private static void validateOver(@Nullable SQLOver over,
                                     @NotNull QueryScope scope,
                                     @NotNull ValidationContext ctx) {
        if (over == null) {
            return;
        }
        if (over.getPartitionBy() != null) {
            for (SQLExpr expr : over.getPartitionBy()) {
                validateExpr(expr, scope, false, ctx);
            }
        }
        if (over.getOrderBy() != null) {
            validateOrderBy(over.getOrderBy(), scope, false, ctx);
        }
    }

    private static void validateExpr(@Nullable SQLExpr expr,
                                     @NotNull QueryScope scope,
                                     boolean allowSelectAliases,
                                     @NotNull ValidationContext ctx) {
        if (expr == null || ctx.issues.size() >= MAX_ISSUES_PER_STATEMENT) {
            return;
        }
        if (DruidAstRuleMatcher.shouldSkipAstClass(ctx.rules, expr)) {
            return;
        }
        if (expr instanceof SQLLiteralExpr
            || expr instanceof SQLVariantRefExpr
            || expr instanceof SQLAllColumnExpr
            || expr instanceof SQLDefaultExpr
            || expr instanceof SQLJSONExpr) {
            return;
        }

        if (expr instanceof SQLIdentifierExpr id) {
            validateUnqualifiedIdentifier(id, scope, allowSelectAliases, ctx);
            return;
        }

        if (expr instanceof SQLPropertyExpr prop) {
            validatePropertyExpr(prop, scope, ctx);
            return;
        }

        if (expr instanceof SQLBinaryOpExpr bin) {
            if (DruidAstRuleMatcher.matchesBinaryAction(ctx.rules, bin, "skipnode")) {
                return;
            }
            if (!DruidAstRuleMatcher.matchesBinaryAction(ctx.rules, bin, "skipleft")) {
                validateExpr(bin.getLeft(), scope, allowSelectAliases, ctx);
            }
            if (!DruidAstRuleMatcher.matchesBinaryAction(ctx.rules, bin, "skipright")) {
                validateExpr(bin.getRight(), scope, allowSelectAliases, ctx);
            }
            return;
        }

        if (expr instanceof SQLBinaryOpExprGroup group) {
            if (group.getItems() != null) {
                for (SQLExpr item : group.getItems()) {
                    validateExpr(item, scope, allowSelectAliases, ctx);
                }
            }
            return;
        }

        if (expr instanceof SQLUnaryExpr unary) {
            if (DruidAstRuleMatcher.shouldSkipUnaryNode(ctx.rules, unary)) {
                return;
            }
            validateExpr(unary.getExpr(), scope, allowSelectAliases, ctx);
            return;
        }

        if (expr instanceof SQLNotExpr notExpr) {
            validateExpr(notExpr.getExpr(), scope, allowSelectAliases, ctx);
            return;
        }

        if (expr instanceof SQLBetweenExpr between) {
            validateExpr(between.getTestExpr(), scope, allowSelectAliases, ctx);
            validateExpr(between.getBeginExpr(), scope, allowSelectAliases, ctx);
            validateExpr(between.getEndExpr(), scope, allowSelectAliases, ctx);
            return;
        }

        if (expr instanceof SQLInListExpr inList) {
            validateExpr(inList.getExpr(), scope, allowSelectAliases, ctx);
            if (inList.getTargetList() != null) {
                for (SQLExpr item : inList.getTargetList()) {
                    validateExpr(item, scope, allowSelectAliases, ctx);
                }
            }
            return;
        }

        if (expr instanceof SQLInSubQueryExpr inSub) {
            validateExpr(inSub.getExpr(), scope, allowSelectAliases, ctx);
            validateSelect(inSub.getSubQuery(), scope, ctx);
            return;
        }

        if (expr instanceof SQLExistsExpr existsExpr) {
            validateSelect(existsExpr.getSubQuery(), scope, ctx);
            return;
        }

        if (expr instanceof SQLQueryExpr queryExpr) {
            validateSelect(queryExpr.getSubQuery(), scope, ctx);
            return;
        }

        if (expr instanceof SQLAnyExpr anyExpr) {
            validateSelect(anyExpr.getSubQuery(), scope, ctx);
            return;
        }

        if (expr instanceof SQLAllExpr allExpr) {
            validateSelect(allExpr.getSubQuery(), scope, ctx);
            return;
        }

        if (expr instanceof SQLSomeExpr someExpr) {
            validateSelect(someExpr.getSubQuery(), scope, ctx);
            return;
        }

        if (expr instanceof SQLCaseExpr caseExpr) {
            validateExpr(caseExpr.getValueExpr(), scope, allowSelectAliases, ctx);
            if (caseExpr.getItems() != null) {
                for (SQLCaseExpr.Item item : caseExpr.getItems()) {
                    if (item != null) {
                        validateExpr(item.getConditionExpr(), scope, allowSelectAliases, ctx);
                        validateExpr(item.getValueExpr(), scope, allowSelectAliases, ctx);
                    }
                }
            }
            validateExpr(caseExpr.getElseExpr(), scope, allowSelectAliases, ctx);
            return;
        }

        if (expr instanceof SQLCastExpr castExpr) {
            // Only validate the inner expression, never the target SQLDataType
            validateExpr(castExpr.getExpr(), scope, allowSelectAliases, ctx);
            return;
        }

        if (expr instanceof SQLIntervalExpr intervalExpr) {
            // Only validate the value expression, never the interval unit
            validateExpr(intervalExpr.getValue(), scope, allowSelectAliases, ctx);
            return;
        }

        if (expr instanceof SQLExtractExpr extractExpr) {
            validateExpr(extractExpr.getValue(), scope, allowSelectAliases, ctx);
            return;
        }

        if (expr instanceof SQLAggregateExpr agg) {
            validateMethodInvokeExpr(agg, scope, allowSelectAliases, ctx);
            if (agg.getOrderBy() != null) {
                validateOrderBy(agg.getOrderBy(), scope, allowSelectAliases, ctx);
            }
            if (agg.getWithinGroup() != null) {
                validateOrderBy(agg.getWithinGroup(), scope, allowSelectAliases, ctx);
            }
            if (agg.getOver() != null) {
                validateOver(agg.getOver(), scope, ctx);
            }
            if (agg.getFilter() != null) {
                validateExpr(agg.getFilter(), scope, allowSelectAliases, ctx);
            }
            return;
        }

        if (expr instanceof SQLMethodInvokeExpr fn) {
            validateMethodInvokeExpr(fn, scope, allowSelectAliases, ctx);
            return;
        }

        if (expr instanceof SQLListExpr listExpr) {
            if (listExpr.getItems() != null) {
                for (SQLExpr item : listExpr.getItems()) {
                    validateExpr(item, scope, allowSelectAliases, ctx);
                }
            }
            return;
        }

        if (expr instanceof SQLValuesExpr valuesExpr) {
            if (valuesExpr.getValues() != null) {
                for (SQLExpr item : valuesExpr.getValues()) {
                    validateExpr(item, scope, allowSelectAliases, ctx);
                }
            }
            return;
        }

        if (expr instanceof SQLGroupingSetExpr groupSet) {
            if (groupSet.getParameters() != null) {
                for (SQLExpr param : groupSet.getParameters()) {
                    validateExpr(param, scope, allowSelectAliases, ctx);
                }
            }
            return;
        }

        if (expr instanceof SQLArrayExpr arrayExpr) {
            validateExpr(arrayExpr.getExpr(), scope, allowSelectAliases, ctx);
            if (arrayExpr.getValues() != null) {
                for (SQLExpr val : arrayExpr.getValues()) {
                    validateExpr(val, scope, allowSelectAliases, ctx);
                }
            }
        }
    }

    private static void validateMethodInvokeExpr(@NotNull SQLMethodInvokeExpr fn,
                                                 @NotNull QueryScope scope,
                                                 boolean allowSelectAliases,
                                                 @NotNull ValidationContext ctx) {
        String methodLower = fn.getMethodName() == null ? "" : fn.getMethodName().toLowerCase(Locale.ROOT);
        if (ctx.rules.matchesMethodAction(methodLower, "skipnode")) {
            return;
        }

        if (!ctx.rules.matchesMethodAction(methodLower, "skipargs") && fn.getArguments() != null) {
            for (SQLExpr arg : fn.getArguments()) {
                if (arg instanceof SQLIdentifierExpr id) {
                    String lower = stripQuotes(id.getName()).toLowerCase(Locale.ROOT);
                    if (ctx.rules.isIgnoredFunctionArgToken(methodLower, lower)) {
                        continue;
                    }
                }
                validateExpr(arg, scope, allowSelectAliases, ctx);
            }
        }
        if (fn.getFrom() != null) {
            validateExpr(fn.getFrom(), scope, allowSelectAliases, ctx);
        }
        if (fn.getUsing() != null) {
            validateExpr(fn.getUsing(), scope, allowSelectAliases, ctx);
        }
        if (fn.getFor() != null) {
            validateExpr(fn.getFor(), scope, allowSelectAliases, ctx);
        }
    }

    private static void validateUnqualifiedIdentifier(@NotNull SQLIdentifierExpr id,
                                                      @NotNull QueryScope scope,
                                                      boolean allowSelectAliases,
                                                      @NotNull ValidationContext ctx) {
        String rawName = id.getName();
        String colName = stripQuotes(rawName);
        if (colName.isEmpty() || isDynamicPlaceholder(colName)) {
            return;
        }
        if (colName.startsWith("@") || colName.startsWith(":") || colName.startsWith("$")) {
            return;
        }
        String lower = colName.toLowerCase(Locale.ROOT);
        if (ctx.rules.isIgnoredIdentifier(lower)) {
            return;
        }
        // Only check SELECT aliases when allowed (ORDER BY / GROUP BY / HAVING / QUALIFY)
        if (allowSelectAliases && scope.selectAliasesLower.contains(lower)) {
            return;
        }
        // Without any table source in the scope chain (e.g. "SELECT 1"), skip
        if (!scope.hasAnyTableSourceInChain()) {
            return;
        }

        // Walk current scope and enclosing scopes (correlated subqueries)
        QueryScope cursor = scope;
        boolean sawOpaqueOrUnknown = false;
        while (cursor != null) {
            if (cursor.hasOpaqueSource) {
                sawOpaqueOrUnknown = true;
            }
            for (TableBinding tb : cursor.tableSources) {
                if (tb.columnsLowerToOriginal == null) {
                    sawOpaqueOrUnknown = true;
                } else if (tb.columnsLowerToOriginal.containsKey(lower)) {
                    return; // Resolved!
                }
            }
            cursor = cursor.parent;
        }

        if (sawOpaqueOrUnknown) {
            // At least one visible table has unknown columns -> cannot prove column is missing
            return;
        }

        // All visible tables have known columns and none contains this identifier -> report error
        List<String> candidateCols = new ArrayList<>();
        for (TableBinding tb : scope.tableSources) {
            if (tb.columnsLowerToOriginal != null) {
                candidateCols.addAll(tb.columnsLowerToOriginal.values());
            }
        }
        String singleTableName = scope.tableSources.size() == 1 ? scope.tableSources.get(0).tableName : null;
        reportUnknownColumn(id, null, colName, singleTableName, candidateCols, ctx);
    }

    private static void validatePropertyExpr(@NotNull SQLPropertyExpr prop,
                                             @NotNull QueryScope scope,
                                             @NotNull ValidationContext ctx) {
        String colName = stripQuotes(prop.getName());
        if (colName.isEmpty() || isDynamicPlaceholder(colName)) {
            return;
        }
        String colLower = colName.toLowerCase(Locale.ROOT);
        if (ctx.rules.isIgnoredPropertyName(colLower)) {
            return;
        }

        SQLExpr ownerExpr = prop.getOwner();
        if (ownerExpr == null) {
            return;
        }

        // Case 1: 3-part reference (schema.table.col OR alias.struct_col.field)
        if (ownerExpr instanceof SQLPropertyExpr ownerProp) {
            String first = extractSimpleIdentifier(ownerProp.getOwner());
            String second = stripQuotes(ownerProp.getName());
            if (first == null || second.isEmpty() || isDynamicPlaceholder(first) || isDynamicPlaceholder(second)) {
                return;
            }
            TableBinding schemaTable = scope.lookupSchemaTable(
                first.toLowerCase(Locale.ROOT),
                second.toLowerCase(Locale.ROOT)
            );
            if (schemaTable != null) {
                if (!"*".equals(colName) && schemaTable.columnsLowerToOriginal != null
                    && !schemaTable.columnsLowerToOriginal.containsKey(colLower)) {
                    reportUnknownColumn(prop, first + "." + second, colName, schemaTable.tableName,
                        schemaTable.columnsLowerToOriginal.values(), ctx);
                }
                return;
            }
            // Could be alias.json_or_struct_col.field -> validate alias.json_or_struct_col only
            TableBinding aliasBinding = scope.lookupQualifier(first.toLowerCase(Locale.ROOT));
            if (aliasBinding != null && aliasBinding.columnsLowerToOriginal != null
                && !aliasBinding.columnsLowerToOriginal.containsKey(second.toLowerCase(Locale.ROOT))) {
                reportUnknownColumn(ownerProp, first, second, aliasBinding.tableName,
                    aliasBinding.columnsLowerToOriginal.values(), ctx);
            }
            return;
        }

        // Case 2: Complex non-identifier owner (e.g. (func()).field) -> validate owner expression only
        if (!(ownerExpr instanceof SQLIdentifierExpr ownerId)) {
            validateExpr(ownerExpr, scope, false, ctx);
            return;
        }

        String ownerName = stripQuotes(ownerId.getName());
        if (ownerName.isEmpty() || isDynamicPlaceholder(ownerName)
            || ownerName.startsWith("@") || ownerName.startsWith(":")) {
            return;
        }
        String ownerLower = ownerName.toLowerCase(Locale.ROOT);

        // Look up qualifier in current or enclosing scopes
        TableBinding binding = scope.lookupQualifier(ownerLower);
        if (binding == null && scope.upsertTargetBinding != null
            && ("excluded".equals(ownerLower) || "new".equals(ownerLower) || "old".equals(ownerLower))) {
            binding = scope.upsertTargetBinding;
        }

        if (binding != null) {
            if ("*".equals(colName)) {
                return;
            }
            if (binding.columnsLowerToOriginal == null) {
                return; // Columns unavailable/opaque -> skip
            }
            if (!binding.columnsLowerToOriginal.containsKey(colLower)) {
                reportUnknownColumn(prop, ownerName, colName, binding.tableName,
                    binding.columnsLowerToOriginal.values(), ctx);
            }
            return;
        }

        // Qualifier not found in scope -> report UNKNOWN_QUALIFIER if query has concrete table sources
        if (!scope.hasAnyTableSourceInChain() || scope.hasAnyOpaqueSourceInChain()) {
            return;
        }
        String suggestion = findClosestMatch(ownerName, scope.collectVisibleQualifiers());
        ctx.reportIssue(
            Kind.UNKNOWN_QUALIFIER,
            ownerId,
            null,
            ownerName,
            false,
            ownerName,
            null,
            null,
            suggestion
        );
    }

    private static void reportUnknownColumn(@NotNull SQLObject node,
                                            @Nullable String qualifier,
                                            @NotNull String colName,
                                            @Nullable String tableName,
                                            @NotNull Collection<String> candidateCols,
                                            @NotNull ValidationContext ctx) {
        String suggestion = findClosestMatch(colName, candidateCols);
        String ownerForTokenLookup = qualifier;
        if (ownerForTokenLookup != null && ownerForTokenLookup.contains(".")) {
            ownerForTokenLookup = ownerForTokenLookup.substring(ownerForTokenLookup.lastIndexOf('.') + 1);
        }
        ctx.reportIssue(
            Kind.UNKNOWN_COLUMN,
            node,
            ownerForTokenLookup,
            colName,
            false,
            colName,
            qualifier,
            tableName,
            suggestion
        );
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private static @Nullable Map<String, String> extractExplicitColumnNames(@Nullable List<SQLName> cols) {
        if (cols == null || cols.isEmpty()) {
            return null;
        }
        Map<String, String> map = new LinkedHashMap<>();
        for (SQLName name : cols) {
            if (name == null) {
                continue;
            }
            String clean = stripQuotes(name.getSimpleName());
            if (!clean.isEmpty()) {
                map.putIfAbsent(clean.toLowerCase(Locale.ROOT), clean);
            }
        }
        return map.isEmpty() ? null : map;
    }

    private static @Nullable String extractSimpleIdentifier(@Nullable SQLExpr expr) {
        if (expr instanceof SQLIdentifierExpr id) {
            String clean = stripQuotes(id.getName());
            return clean.isEmpty() ? null : clean;
        }
        return null;
    }

    private static boolean isDynamicPlaceholder(@Nullable String name) {
        if (name == null || name.isEmpty()) {
            return false;
        }
        String lower = name.toLowerCase(Locale.ROOT);
        return DYNAMIC_PLACEHOLDER.equals(lower) || lower.contains("__mbx_");
    }

    private static @NotNull String stripQuotes(@Nullable String raw) {
        if (raw == null) {
            return "";
        }
        String s = raw.trim();
        if (s.length() >= 2) {
            char first = s.charAt(0);
            char last = s.charAt(s.length() - 1);
            if ((first == '`' && last == '`')
                || (first == '"' && last == '"')
                || (first == '[' && last == ']')) {
                return s.substring(1, s.length() - 1).trim();
            }
        }
        return s;
    }

    private static @Nullable String findClosestMatch(@NotNull String target, @NotNull Collection<String> candidates) {
        if (target.length() < 2 || candidates.isEmpty()) {
            return null;
        }
        String targetLower = target.toLowerCase(Locale.ROOT);
        int maxDist = targetLower.length() <= 4 ? 1 : 2;
        String best = null;
        int bestDist = Integer.MAX_VALUE;
        int checked = 0;
        for (String candidate : candidates) {
            if (candidate == null || candidate.isBlank()) {
                continue;
            }
            if (++checked > 500) {
                break;
            }
            String candLower = candidate.toLowerCase(Locale.ROOT);
            if (Math.abs(candLower.length() - targetLower.length()) > maxDist) {
                continue;
            }
            int dist = levenshteinDistance(targetLower, candLower);
            if (dist > 0 && dist <= maxDist && dist < bestDist) {
                bestDist = dist;
                best = candidate;
            }
        }
        return best;
    }

    private static int levenshteinDistance(@NotNull String a, @NotNull String b) {
        int lenA = a.length();
        int lenB = b.length();
        int[] prev = new int[lenB + 1];
        int[] curr = new int[lenB + 1];
        for (int j = 0; j <= lenB; j++) {
            prev[j] = j;
        }
        for (int i = 1; i <= lenA; i++) {
            curr[0] = i;
            char ca = a.charAt(i - 1);
            for (int j = 1; j <= lenB; j++) {
                int cost = ca == b.charAt(j - 1) ? 0 : 1;
                curr[j] = Math.min(Math.min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] tmp = prev;
            prev = curr;
            curr = tmp;
        }
        return prev[lenB];
    }

    private static int[] computeLineColumn(@NotNull String source, int offset) {
        int clamped = Math.max(0, Math.min(offset, source.length()));
        int line = 1;
        int col = 1;
        for (int i = 0; i < clamped; i++) {
            char c = source.charAt(i);
            if (c == '\r') {
                if (i + 1 < clamped && source.charAt(i + 1) == '\n') {
                    i++;
                }
                line++;
                col = 1;
            } else if (c == '\n') {
                line++;
                col = 1;
            } else {
                col++;
            }
        }
        return new int[]{line, col};
    }

    // -------------------------------------------------------------------------
    // Internal Data Structures
    // -------------------------------------------------------------------------

    private record JoinConditionTask(@Nullable SQLExpr condition, @Nullable List<SQLExpr> usingCols) {
    }

    private record BlockResult(@NotNull QueryScope scope, @Nullable TableBinding projectedBinding) {
    }

    private static final class TableBinding {
        final @Nullable String qualifierKey;
        final @Nullable String displayAlias;
        final @NotNull String tableName;
        final @Nullable String explicitSchema;
        final @Nullable Map<String, String> columnsLowerToOriginal;
        final boolean derived;

        TableBinding(@Nullable String qualifierKey,
                     @Nullable String displayAlias,
                     @NotNull String tableName,
                     @Nullable String explicitSchema,
                     @Nullable Map<String, String> columnsLowerToOriginal,
                     boolean derived) {
            this.qualifierKey = qualifierKey;
            this.displayAlias = displayAlias;
            this.tableName = tableName;
            this.explicitSchema = explicitSchema;
            this.columnsLowerToOriginal = columnsLowerToOriginal;
            this.derived = derived;
        }
    }

    private static final class QueryScope {
        final @Nullable QueryScope parent;
        final Map<String, TableBinding> ctesByLowerName = new LinkedHashMap<>();
        final List<TableBinding> tableSources = new ArrayList<>();
        final Map<String, TableBinding> byQualifierLower = new LinkedHashMap<>();
        final Map<String, TableBinding> bySchemaAndTableLower = new LinkedHashMap<>();
        final Set<String> selectAliasesLower = new LinkedHashSet<>();
        @Nullable TableBinding upsertTargetBinding;
        boolean hasOpaqueSource;

        QueryScope(@Nullable QueryScope parent) {
            this.parent = parent;
        }

        void registerCte(@NotNull String name, @NotNull TableBinding binding) {
            ctesByLowerName.put(name.toLowerCase(Locale.ROOT), binding);
        }

        void addTableBinding(@NotNull TableBinding binding) {
            tableSources.add(binding);
            if (binding.qualifierKey != null && !binding.qualifierKey.isEmpty()) {
                byQualifierLower.putIfAbsent(binding.qualifierKey, binding);
            }
            if (binding.explicitSchema != null && !binding.explicitSchema.isEmpty() && !binding.tableName.isEmpty()) {
                String fullKey = binding.explicitSchema.toLowerCase(Locale.ROOT)
                    + "." + binding.tableName.toLowerCase(Locale.ROOT);
                bySchemaAndTableLower.putIfAbsent(fullKey, binding);
            }
        }

        @Nullable TableBinding lookupCte(@NotNull String lowerName) {
            TableBinding local = ctesByLowerName.get(lowerName);
            if (local != null) {
                return local;
            }
            return parent != null ? parent.lookupCte(lowerName) : null;
        }

        @Nullable TableBinding lookupQualifier(@NotNull String lowerQual) {
            TableBinding local = byQualifierLower.get(lowerQual);
            if (local != null) {
                return local;
            }
            return parent != null ? parent.lookupQualifier(lowerQual) : null;
        }

        @Nullable TableBinding lookupSchemaTable(@NotNull String lowerSchema, @NotNull String lowerTable) {
            String key = lowerSchema + "." + lowerTable;
            TableBinding local = bySchemaAndTableLower.get(key);
            if (local != null) {
                return local;
            }
            return parent != null ? parent.lookupSchemaTable(lowerSchema, lowerTable) : null;
        }

        boolean hasAnyTableSourceInChain() {
            QueryScope cur = this;
            while (cur != null) {
                if (!cur.tableSources.isEmpty()) {
                    return true;
                }
                cur = cur.parent;
            }
            return false;
        }

        boolean hasAnyOpaqueSourceInChain() {
            QueryScope cur = this;
            while (cur != null) {
                if (cur.hasOpaqueSource) {
                    return true;
                }
                cur = cur.parent;
            }
            return false;
        }

        @NotNull List<String> collectVisibleQualifiers() {
            List<String> out = new ArrayList<>();
            Set<String> seen = new LinkedHashSet<>();
            QueryScope cur = this;
            while (cur != null) {
                for (TableBinding tb : cur.tableSources) {
                    if (tb.displayAlias != null && !tb.displayAlias.isEmpty()
                        && seen.add(tb.displayAlias.toLowerCase(Locale.ROOT))) {
                        out.add(tb.displayAlias);
                    }
                }
                cur = cur.parent;
            }
            return out;
        }
    }

    private record LexToken(SqlTokenType type, int start, int end, String unquotedLower) {
        boolean isIdentLike() {
            return type == SqlTokenType.IDENTIFIER
                || type == SqlTokenType.QUOTED_IDENTIFIER
                || type == SqlTokenType.KEYWORD
                || type == SqlTokenType.FUNCTION
                || type == SqlTokenType.DATA_TYPE;
        }
    }

    private static final class ValidationContext {
        final String originalSource;
        final String normalizedSql;
        final MappedSqlBuilder builder;
        final SqlDialect dialect;
        final SqlSchemaMetadata metadata;
        final SqlValidationRuleSet rules;
        final List<LexToken> tokens;
        final List<SqlSchemaIssue> issues = new ArrayList<>();
        final Set<Integer> usedTokenStarts = new HashSet<>();
        final Set<String> dedupIssues = new HashSet<>();
        final Map<String, Map<String, String>> columnsMemo = new HashMap<>();

        ValidationContext(@NotNull String originalSource,
                          @NotNull String normalizedSql,
                          @NotNull MappedSqlBuilder builder,
                          @NotNull SqlDialect dialect,
                          @NotNull SqlSchemaMetadata metadata,
                          @NotNull SqlValidationRuleSet rules) {
            this.originalSource = originalSource;
            this.normalizedSql = normalizedSql;
            this.builder = builder;
            this.dialect = dialect;
            this.metadata = metadata;
            this.rules = rules;
            this.tokens = buildTokenIndex(normalizedSql, dialect);
        }

        boolean allowsSelectAliasInSameSelect() {
            String name = dialect.getName() == null ? "" : dialect.getName().toLowerCase(Locale.ROOT);
            return "clickhouse".equals(name) || "bigquery".equals(name) || "snowflake".equals(name);
        }

        @Nullable Map<String, String> loadColumnsMap(@Nullable String explicitSchema, @NotNull String tableName) {
            String cacheKey = (explicitSchema == null ? "" : explicitSchema.toLowerCase(Locale.ROOT))
                + "|" + tableName.toLowerCase(Locale.ROOT);
            if (columnsMemo.containsKey(cacheKey)) {
                return columnsMemo.get(cacheKey);
            }
            Collection<String> rawCols = metadata.getTableColumns(explicitSchema, tableName);
            Map<String, String> map = null;
            if (rawCols != null && !rawCols.isEmpty()) {
                map = new LinkedHashMap<>(rawCols.size());
                for (String c : rawCols) {
                    if (c != null && !c.isBlank()) {
                        String trimmed = c.trim();
                        map.putIfAbsent(trimmed.toLowerCase(Locale.ROOT), trimmed);
                    }
                }
                if (map.isEmpty()) {
                    map = null;
                }
            }
            columnsMemo.put(cacheKey, map);
            return map;
        }

        void reportIssue(@NotNull Kind kind,
                         @NotNull SQLObject astNode,
                         @Nullable String ownerToken,
                         @NotNull String targetToken,
                         boolean isTableRef,
                         @NotNull String symbol,
                         @Nullable String qualifier,
                         @Nullable String tableName,
                         @Nullable String suggestion) {
            if (issues.size() >= MAX_ISSUES_PER_STATEMENT) {
                return;
            }
            int[] normRange = locateTokenRange(kind, astNode, ownerToken, targetToken, isTableRef);
            int[] origRange = builder.toOriginalRange(normRange[0], normRange[1]);
            String dedupKey = origRange[0] + ":" + origRange[1] + ":" + kind + ":" + symbol.toLowerCase(Locale.ROOT);
            if (!dedupIssues.add(dedupKey)) {
                return;
            }
            int[] lineCol = computeLineColumn(originalSource, origRange[0]);
            issues.add(new SqlSchemaIssue(
                kind,
                origRange[0],
                origRange[1],
                lineCol[0],
                lineCol[1],
                symbol,
                qualifier,
                tableName,
                suggestion
            ));
        }

        private int[] locateTokenRange(@NotNull Kind kind,
                                       @NotNull SQLObject astNode,
                                       @Nullable String ownerToken,
                                       @NotNull String targetToken,
                                       boolean isTableRef) {
            String targetLower = targetToken.toLowerCase(Locale.ROOT);
            String ownerLower = ownerToken == null || ownerToken.isBlank()
                ? null
                : ownerToken.toLowerCase(Locale.ROOT);
            boolean isQualifier = kind == Kind.UNKNOWN_QUALIFIER;

            int hintOffset = -1;
            int line = astNode.getSourceLine();
            int col = astNode.getSourceColumn();
            if (line > 0 && col > 0) {
                hintOffset = builder.lineColToOffset(line, col);
            }

            // 1. If Druid provided a source location, pick the closest matching token near hintOffset
            if (hintOffset >= 0) {
                LexToken bestNear = null;
                int bestDist = Integer.MAX_VALUE;
                for (int i = 0; i < tokens.size(); i++) {
                    LexToken tok = tokens.get(i);
                    if (!tok.isIdentLike() || !tok.unquotedLower.equals(targetLower)) {
                        continue;
                    }
                    if (!matchesContext(i, ownerLower, isTableRef, isQualifier)) {
                        continue;
                    }
                    int dist = Math.abs(tok.start - hintOffset);
                    if (dist <= 96 && dist < bestDist) {
                        if (!usedTokenStarts.contains(tok.start) || bestNear == null) {
                            bestDist = dist;
                            bestNear = tok;
                        }
                    }
                }
                if (bestNear != null) {
                    usedTokenStarts.add(bestNear.start);
                    return new int[]{bestNear.start, bestNear.end};
                }
            }

            // 2. Fallback: first unused contextual match in normalized SQL
            for (int i = 0; i < tokens.size(); i++) {
                LexToken tok = tokens.get(i);
                if (!tok.isIdentLike() || !tok.unquotedLower.equals(targetLower)) {
                    continue;
                }
                if (usedTokenStarts.contains(tok.start)) {
                    continue;
                }
                if (matchesContext(i, ownerLower, isTableRef, isQualifier)) {
                    usedTokenStarts.add(tok.start);
                    return new int[]{tok.start, tok.end};
                }
            }

            // 3. Relaxed fallback: any unused identifier match
            for (LexToken tok : tokens) {
                if (tok.isIdentLike() && tok.unquotedLower.equals(targetLower) && !usedTokenStarts.contains(tok.start)) {
                    usedTokenStarts.add(tok.start);
                    return new int[]{tok.start, tok.end};
                }
            }

            // 4. Last resort: any identifier match (even if already used)
            for (LexToken tok : tokens) {
                if (tok.isIdentLike() && tok.unquotedLower.equals(targetLower)) {
                    return new int[]{tok.start, tok.end};
                }
            }

            if (hintOffset >= 0) {
                return builder.expandTokenSpan(hintOffset);
            }
            return new int[]{0, Math.min(1, normalizedSql.length())};
        }

        private boolean matchesContext(int index,
                                       @Nullable String ownerLower,
                                       boolean isTableRef,
                                       boolean isQualifier) {
            LexToken prev = index > 0 ? tokens.get(index - 1) : null;
            LexToken prev2 = index > 1 ? tokens.get(index - 2) : null;
            LexToken next = index + 1 < tokens.size() ? tokens.get(index + 1) : null;

            if (isQualifier) {
                return next != null && next.type == SqlTokenType.DOT;
            }

            if (ownerLower != null) {
                return prev != null && prev.type == SqlTokenType.DOT
                    && prev2 != null && prev2.isIdentLike() && prev2.unquotedLower.equals(ownerLower);
            }

            if (isTableRef) {
                if (prev != null && prev.type == SqlTokenType.DOT) {
                    return true;
                }
                if (prev != null && prev.type == SqlTokenType.KEYWORD && TABLE_INTRO_KEYWORDS.contains(prev.unquotedLower)) {
                    return true;
                }
                return prev != null && prev.type == SqlTokenType.COMMA;
            }

            // Unqualified column
            if (prev != null && prev.type == SqlTokenType.DOT) {
                return false;
            }
            if (next != null && (next.type == SqlTokenType.LPAREN || next.type == SqlTokenType.DOT)) {
                return false;
            }
            if (prev != null && prev.type == SqlTokenType.KEYWORD
                && ("as".equals(prev.unquotedLower) || TABLE_INTRO_KEYWORDS.contains(prev.unquotedLower))) {
                return false;
            }
            return true;
        }

        private static @NotNull List<LexToken> buildTokenIndex(@NotNull String sql, @NotNull SqlDialect dialect) {
            List<TokenSpan> spans = LEXER.tokenizeWithSpans(sql, dialect);
            List<LexToken> out = new ArrayList<>(spans.size());
            for (TokenSpan span : spans) {
                SqlTokenType type = span.type();
                if (type == null || type == SqlTokenType.LINE_COMMENT || type == SqlTokenType.BLOCK_COMMENT) {
                    continue;
                }
                String raw = sql.substring(span.start(), span.end());
                out.add(new LexToken(type, span.start(), span.end(), stripQuotes(raw).toLowerCase(Locale.ROOT)));
            }
            return out;
        }
    }
}
