package com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor;

import com.alibaba.druid.DbType;
import com.alibaba.druid.sql.ast.SQLExpr;
import com.alibaba.druid.sql.ast.SQLStatement;
import com.alibaba.druid.sql.ast.expr.SQLAllColumnExpr;
import com.alibaba.druid.sql.ast.expr.SQLIdentifierExpr;
import com.alibaba.druid.sql.ast.expr.SQLPropertyExpr;
import com.alibaba.druid.sql.ast.statement.SQLExprTableSource;
import com.alibaba.druid.sql.ast.statement.SQLJoinTableSource;
import com.alibaba.druid.sql.ast.statement.SQLSelect;
import com.alibaba.druid.sql.ast.statement.SQLSelectItem;
import com.alibaba.druid.sql.ast.statement.SQLSelectQuery;
import com.alibaba.druid.sql.ast.statement.SQLSelectQueryBlock;
import com.alibaba.druid.sql.ast.statement.SQLSelectStatement;
import com.alibaba.druid.sql.ast.statement.SQLSubqueryTableSource;
import com.alibaba.druid.sql.ast.statement.SQLTableSource;
import com.alibaba.druid.sql.ast.statement.SQLUnionQuery;
import com.alibaba.druid.sql.ast.statement.SQLUnionQueryTableSource;
import com.alibaba.druid.sql.ast.statement.SQLWithSubqueryClause;
import com.alibaba.druid.sql.parser.SQLParserUtils;
import com.alibaba.druid.sql.parser.SQLStatementParser;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Traces each non-computed column in a SQL {@code SELECT} result set back to its original physical
 * database {@code (schema, table, column)} by combining Druid SQL AST lineage analysis
 * (aliases, JOINs, schema qualifiers, CTEs, subqueries, UNIONs, wildcards) with JDBC
 * {@code ResultSetMetaData} signals.
 * <p>
 * Computed expressions ({@code CASE}, {@code IFNULL}, {@code CONCAT_WS}, aggregates, arithmetic,
 * literals, scalar subqueries) are explicitly flagged with {@link ColumnOrigin#expressionComputed()}
 * so callers keep their original column label without treating them as missing-comment errors.
 * <p>
 * IMPORTANT: Pure Java with ZERO {@code com.intellij.database.*} imports.
 */
public final class SqlColumnOriginResolver {

    private static final int MAX_LINEAGE_DEPTH = 10;

    private static final Pattern SQL_BLOCK_COMMENT = Pattern.compile("/\\*.*?\\*/", Pattern.DOTALL);
    private static final Pattern SQL_LINE_COMMENT = Pattern.compile("--[^\\r\\n]*");
    private static final Pattern SINGLE_QUOTED = Pattern.compile("'(?:''|[^'])*'");
    private static final Pattern REGEX_TABLE_ALIAS = Pattern.compile(
        "(?i)(?:\\bFROM\\b|\\bJOIN\\b)\\s+"
            + "([`\"\\[]?[a-zA-Z_][a-zA-Z0-9_$]*[`\"\\]]?(?:\\s*\\.\\s*[`\"\\[]?[a-zA-Z_][a-zA-Z0-9_$]*[`\"\\]]?)?)"
            + "(?:\\s+(?:AS\\s+)?([`\"\\[]?[a-zA-Z_][a-zA-Z0-9_$]*[`\"\\]]?))?"
    );
    private static final Set<String> ALIAS_STOP_KEYWORDS = Set.of(
        "on", "using", "where", "group", "order", "having", "limit", "offset", "fetch",
        "inner", "left", "right", "full", "outer", "cross", "join", "union", "except",
        "intersect", "set", "values", "into", "for", "window", "qualify", "lateral",
        "natural", "straight_join", "as"
    );

    private SqlColumnOriginResolver() {
    }

    public record TableRef(@Nullable String schemaName, @NotNull String tableName) {
        public @NotNull String normalizedKey() {
            String s = schemaName == null ? "" : schemaName.trim().toLowerCase(Locale.ROOT);
            return s + "|" + tableName.trim().toLowerCase(Locale.ROOT);
        }
    }

    /**
     * Raw per-column signals reported by JDBC {@code ResultSetMetaData} (or {@link ResultColumnMeta}).
     */
    public record JdbcColumnSignal(
        @NotNull String label,
        @Nullable String jdbcSchemaName,
        @Nullable String jdbcTableName,
        @Nullable String jdbcColumnName
    ) {
    }

    /**
     * Resolved physical column lineage for a single result set column.
     */
    public record ColumnOrigin(
        @Nullable String schemaName,
        @Nullable String tableName,
        @Nullable String columnName,
        boolean expressionComputed,
        @NotNull List<TableRef> candidateTables
    ) {
        public static @NotNull ColumnOrigin computed() {
            return new ColumnOrigin(null, null, null, true, List.of());
        }

        public boolean hasResolvedTableAndColumn() {
            return !expressionComputed
                && tableName != null && !tableName.isBlank()
                && columnName != null && !columnName.isBlank();
        }
    }

    private sealed interface BoundSource permits PhysicalSource, SubquerySource {
    }

    private record PhysicalSource(@NotNull TableRef tableRef) implements BoundSource {
    }

    private record SubquerySource(@NotNull SQLSelectQueryBlock queryBlock) implements BoundSource {
    }

    private static final class QueryScope {
        final Map<String, BoundSource> sourcesByAlias = new LinkedHashMap<>();
        final List<BoundSource> orderedSources = new ArrayList<>();
        final List<TableRef> baseTables = new ArrayList<>();
        final Map<String, SQLSelectQueryBlock> cteByName;

        QueryScope(@NotNull Map<String, SQLSelectQueryBlock> cteByName) {
            this.cteByName = cteByName;
        }

        void register(@Nullable String alias, @NotNull BoundSource source) {
            orderedSources.add(source);
            if (alias != null && !alias.isBlank()) {
                sourcesByAlias.put(alias.toLowerCase(Locale.ROOT), source);
            }
            if (source instanceof PhysicalSource ps) {
                addBaseTableUnique(ps.tableRef());
                sourcesByAlias.putIfAbsent(ps.tableRef().tableName().toLowerCase(Locale.ROOT), source);
            }
        }

        void addBaseTableUnique(@NotNull TableRef ref) {
            String key = ref.normalizedKey();
            for (TableRef existing : baseTables) {
                if (existing.normalizedKey().equals(key)) {
                    return;
                }
            }
            baseTables.add(ref);
        }
    }

    /**
     * Resolves column origins for every column in {@code jdbcColumns}.
     * The returned list always has the exact same length as {@code jdbcColumns}.
     */
    public static @NotNull List<ColumnOrigin> resolve(@Nullable String executedSql,
                                                      @Nullable String dialectId,
                                                      @NotNull List<JdbcColumnSignal> jdbcColumns) {
        if (jdbcColumns.isEmpty()) {
            return List.of();
        }

        SQLSelectStatement selectStmt = parseSelectStatement(executedSql, dialectId);
        if (selectStmt != null && selectStmt.getSelect() != null) {
            SQLSelect select = selectStmt.getSelect();
            Map<String, SQLSelectQueryBlock> cteMap = extractCtes(select.getWithSubQuery());
            SQLSelectQueryBlock outerBlock = unwrapFirstQueryBlock(select.getQuery());
            if (outerBlock != null) {
                QueryScope scope = buildScope(outerBlock, cteMap);
                return resolveFromQueryBlock(outerBlock, scope, jdbcColumns);
            }
        }

        // Fallback when SQL is absent or uses exotic syntax not parsed by Druid
        return resolveWithRegexFallback(executedSql, jdbcColumns);
    }

    private static @NotNull List<ColumnOrigin> resolveFromQueryBlock(@NotNull SQLSelectQueryBlock block,
                                                                     @NotNull QueryScope scope,
                                                                     @NotNull List<JdbcColumnSignal> jdbcColumns) {
        List<SQLSelectItem> items = block.getSelectList();
        boolean hasWildcard = false;
        for (SQLSelectItem item : items) {
            if (isWildcardItem(item)) {
                hasWildcard = true;
                break;
            }
        }

        List<ColumnOrigin> result = new ArrayList<>(jdbcColumns.size());
        if (!hasWildcard && items.size() == jdbcColumns.size()) {
            for (int i = 0; i < jdbcColumns.size(); i++) {
                result.add(resolveSingleSelectItem(items.get(i), scope, jdbcColumns.get(i), 0));
            }
            return result;
        }

        // Wildcard or mismatched count: index explicit (non-wildcard) select items by output label
        Map<String, SQLSelectItem> uniqueItemsByLabel = new LinkedHashMap<>();
        Set<String> ambiguousLabels = new LinkedHashSet<>();
        List<BoundSource> wildcardSources = new ArrayList<>();
        for (SQLSelectItem item : items) {
            if (isWildcardItem(item)) {
                BoundSource owner = resolveWildcardOwner(item, scope);
                if (owner != null) {
                    wildcardSources.add(owner);
                }
                continue;
            }
            String outName = inferSelectItemOutputName(item);
            if (outName != null && !outName.isBlank()) {
                String key = outName.toLowerCase(Locale.ROOT);
                if (uniqueItemsByLabel.containsKey(key)) {
                    ambiguousLabels.add(key);
                } else {
                    uniqueItemsByLabel.put(key, item);
                }
            }
        }
        for (String dup : ambiguousLabels) {
            uniqueItemsByLabel.remove(dup);
        }

        List<TableRef> wildcardBaseTables = collectCandidateTables(wildcardSources, scope);
        for (JdbcColumnSignal sig : jdbcColumns) {
            SQLSelectItem explicit = uniqueItemsByLabel.get(sig.label().toLowerCase(Locale.ROOT));
            if (explicit != null) {
                result.add(resolveSingleSelectItem(explicit, scope, sig, 0));
                continue;
            }
            result.add(resolveWildcardOrFallbackColumn(sig, scope, wildcardSources, wildcardBaseTables));
        }
        return result;
    }

    private static @NotNull ColumnOrigin resolveSingleSelectItem(@NotNull SQLSelectItem item,
                                                                 @NotNull QueryScope scope,
                                                                 @Nullable JdbcColumnSignal sig,
                                                                 int depth) {
        if (depth > MAX_LINEAGE_DEPTH) {
            return fallbackFromJdbc(sig, scope);
        }
        SQLExpr expr = item.getExpr();
        if (expr == null) {
            return ColumnOrigin.computed();
        }
        if (expr instanceof SQLPropertyExpr prop) {
            return resolveQualifiedColumn(prop, scope, sig, depth);
        }
        if (expr instanceof SQLIdentifierExpr ident) {
            String rawCol = cleanIdentifier(ident.getName());
            if (rawCol.isEmpty()) {
                return ColumnOrigin.computed();
            }
            return resolveUnqualifiedColumn(rawCol, scope, sig, depth);
        }
        // Any function call (IFNULL, CONCAT_WS, SUM, ...), CASE WHEN, arithmetic, literal, or scalar subquery
        return ColumnOrigin.computed();
    }

    private static @NotNull ColumnOrigin resolveQualifiedColumn(@NotNull SQLPropertyExpr prop,
                                                                @NotNull QueryScope scope,
                                                                @Nullable JdbcColumnSignal sig,
                                                                int depth) {
        String rawCol = cleanIdentifier(prop.getName());
        if (rawCol.isEmpty() || "*".equals(rawCol)) {
            return fallbackFromJdbc(sig, scope);
        }
        SQLExpr ownerExpr = prop.getOwner();
        String ownerSchema = null;
        String ownerName = null;
        if (ownerExpr instanceof SQLIdentifierExpr ownerIdent) {
            ownerName = cleanIdentifier(ownerIdent.getName());
        } else if (ownerExpr instanceof SQLPropertyExpr ownerProp) {
            ownerName = cleanIdentifier(ownerProp.getName());
            if (ownerProp.getOwner() instanceof SQLIdentifierExpr schIdent) {
                ownerSchema = cleanIdentifier(schIdent.getName());
            }
        }
        if (ownerName == null || ownerName.isEmpty()) {
            return resolveUnqualifiedColumn(rawCol, scope, sig, depth);
        }

        BoundSource bound = scope.sourcesByAlias.get(ownerName.toLowerCase(Locale.ROOT));
        if (bound instanceof PhysicalSource ps) {
            String effectiveSchema = firstNonBlank(ps.tableRef().schemaName(), ownerSchema, sig != null ? sig.jdbcSchemaName() : null);
            return new ColumnOrigin(effectiveSchema, ps.tableRef().tableName(), rawCol, false, List.of(ps.tableRef()));
        }
        if (bound instanceof SubquerySource sub) {
            return traceIntoSubquery(sub.queryBlock(), rawCol, scope.cteByName, sig, depth + 1);
        }
        // Owner not found in alias map (e.g. schema.table.col without explicit alias match)
        TableRef directRef = new TableRef(firstNonBlank(ownerSchema, sig != null ? sig.jdbcSchemaName() : null), ownerName);
        return new ColumnOrigin(directRef.schemaName(), directRef.tableName(), rawCol, false, List.of(directRef));
    }

    private static @NotNull ColumnOrigin resolveUnqualifiedColumn(@NotNull String rawCol,
                                                                  @NotNull QueryScope scope,
                                                                  @Nullable JdbcColumnSignal sig,
                                                                  int depth) {
        // 1. If JDBC already told us which table (or alias) owns this column, resolve it via alias map
        if (sig != null && sig.jdbcTableName() != null && !sig.jdbcTableName().isBlank() && !isTempTableName(sig.jdbcTableName())) {
            TableRef mapped = resolveTableNameThroughScope(sig.jdbcTableName(), sig.jdbcSchemaName(), scope);
            if (mapped != null) {
                return new ColumnOrigin(
                    firstNonBlank(mapped.schemaName(), sig.jdbcSchemaName()),
                    mapped.tableName(),
                    rawCol,
                    false,
                    mergeCandidate(mapped, scope.baseTables)
                );
            }
        }
        // 2. Single source in FROM clause
        if (scope.orderedSources.size() == 1) {
            BoundSource only = scope.orderedSources.get(0);
            if (only instanceof PhysicalSource ps) {
                String schema = firstNonBlank(ps.tableRef().schemaName(), sig != null ? sig.jdbcSchemaName() : null);
                return new ColumnOrigin(schema, ps.tableRef().tableName(), rawCol, false, List.of(ps.tableRef()));
            }
            if (only instanceof SubquerySource sub) {
                return traceIntoSubquery(sub.queryBlock(), rawCol, scope.cteByName, sig, depth + 1);
            }
        }
        // 3. Multiple sources: try tracing into any subquery/CTE whose explicit select list defines rawCol
        for (BoundSource src : scope.orderedSources) {
            if (src instanceof SubquerySource sub) {
                ColumnOrigin nested = traceIntoSubqueryIfPresent(sub.queryBlock(), rawCol, scope.cteByName, sig, depth + 1);
                if (nested != null) {
                    return nested;
                }
            }
        }
        // 4. Multi-table JOIN with unqualified column -> let metadata lookup match across base tables
        String schema = sig != null ? blankToNull(sig.jdbcSchemaName()) : null;
        return new ColumnOrigin(schema, null, rawCol, false, List.copyOf(scope.baseTables));
    }

    private static @NotNull ColumnOrigin traceIntoSubquery(@NotNull SQLSelectQueryBlock subBlock,
                                                           @NotNull String targetColName,
                                                           @NotNull Map<String, SQLSelectQueryBlock> cteByName,
                                                           @Nullable JdbcColumnSignal sig,
                                                           int depth) {
        ColumnOrigin found = traceIntoSubqueryIfPresent(subBlock, targetColName, cteByName, sig, depth);
        if (found != null) {
            return found;
        }
        QueryScope subScope = buildScope(subBlock, cteByName);
        if (subScope.baseTables.size() == 1) {
            TableRef only = subScope.baseTables.get(0);
            return new ColumnOrigin(
                firstNonBlank(only.schemaName(), sig != null ? sig.jdbcSchemaName() : null),
                only.tableName(),
                targetColName,
                false,
                List.of(only)
            );
        }
        return new ColumnOrigin(
            sig != null ? blankToNull(sig.jdbcSchemaName()) : null,
            null,
            targetColName,
            false,
            List.copyOf(subScope.baseTables)
        );
    }

    private static @Nullable ColumnOrigin traceIntoSubqueryIfPresent(@NotNull SQLSelectQueryBlock subBlock,
                                                                     @NotNull String targetColName,
                                                                     @NotNull Map<String, SQLSelectQueryBlock> cteByName,
                                                                     @Nullable JdbcColumnSignal sig,
                                                                     int depth) {
        if (depth > MAX_LINEAGE_DEPTH) {
            return null;
        }
        QueryScope subScope = buildScope(subBlock, cteByName);
        boolean hasWildcard = false;
        for (SQLSelectItem item : subBlock.getSelectList()) {
            if (isWildcardItem(item)) {
                hasWildcard = true;
                continue;
            }
            String outName = inferSelectItemOutputName(item);
            if (outName != null && outName.equalsIgnoreCase(targetColName)) {
                return resolveSingleSelectItem(item, subScope, sig, depth);
            }
        }
        if (hasWildcard) {
            return resolveUnqualifiedColumn(targetColName, subScope, sig, depth);
        }
        return null;
    }

    private static @NotNull ColumnOrigin resolveWildcardOrFallbackColumn(@NotNull JdbcColumnSignal sig,
                                                                         @NotNull QueryScope scope,
                                                                         @NotNull List<BoundSource> wildcardSources,
                                                                         @NotNull List<TableRef> wildcardBaseTables) {
        String colName = firstNonBlank(sig.jdbcColumnName(), sig.label());
        if (colName == null || colName.isBlank()) {
            return ColumnOrigin.computed();
        }
        // 1. Check JDBC table name (which may be a real table name OR a table alias in MySQL Connector/J)
        if (sig.jdbcTableName() != null && !sig.jdbcTableName().isBlank() && !isTempTableName(sig.jdbcTableName())) {
            BoundSource bound = scope.sourcesByAlias.get(sig.jdbcTableName().trim().toLowerCase(Locale.ROOT));
            if (bound instanceof PhysicalSource ps) {
                return new ColumnOrigin(
                    firstNonBlank(ps.tableRef().schemaName(), sig.jdbcSchemaName()),
                    ps.tableRef().tableName(),
                    colName,
                    false,
                    mergeCandidate(ps.tableRef(), wildcardBaseTables)
                );
            }
            if (bound instanceof SubquerySource sub) {
                return traceIntoSubquery(sub.queryBlock(), colName, scope.cteByName, sig, 1);
            }
            TableRef direct = new TableRef(blankToNull(sig.jdbcSchemaName()), cleanIdentifier(sig.jdbcTableName()));
            return new ColumnOrigin(direct.schemaName(), direct.tableName(), colName, false, mergeCandidate(direct, wildcardBaseTables));
        }

        // 2. Check single wildcard subquery/CTE source
        if (wildcardSources.size() == 1 && wildcardSources.get(0) instanceof SubquerySource sub) {
            return traceIntoSubquery(sub.queryBlock(), colName, scope.cteByName, sig, 1);
        }

        // 3. Single candidate table
        if (wildcardBaseTables.size() == 1) {
            TableRef only = wildcardBaseTables.get(0);
            return new ColumnOrigin(
                firstNonBlank(only.schemaName(), sig.jdbcSchemaName()),
                only.tableName(),
                colName,
                false,
                List.of(only)
            );
        }

        // 4. Multiple candidate tables -> lookup across all referenced tables
        return new ColumnOrigin(blankToNull(sig.jdbcSchemaName()), null, colName, false, wildcardBaseTables);
    }

    private static @NotNull ColumnOrigin fallbackFromJdbc(@Nullable JdbcColumnSignal sig, @NotNull QueryScope scope) {
        if (sig == null) {
            return ColumnOrigin.computed();
        }
        String colName = firstNonBlank(sig.jdbcColumnName(), sig.label());
        if (colName == null) {
            return ColumnOrigin.computed();
        }
        if (sig.jdbcTableName() != null && !sig.jdbcTableName().isBlank() && !isTempTableName(sig.jdbcTableName())) {
            TableRef mapped = resolveTableNameThroughScope(sig.jdbcTableName(), sig.jdbcSchemaName(), scope);
            if (mapped != null) {
                return new ColumnOrigin(mapped.schemaName(), mapped.tableName(), colName, false, mergeCandidate(mapped, scope.baseTables));
            }
        }
        if (scope.baseTables.size() == 1) {
            TableRef only = scope.baseTables.get(0);
            return new ColumnOrigin(firstNonBlank(only.schemaName(), sig.jdbcSchemaName()), only.tableName(), colName, false, List.of(only));
        }
        return new ColumnOrigin(blankToNull(sig.jdbcSchemaName()), null, colName, false, List.copyOf(scope.baseTables));
    }

    private static @NotNull List<ColumnOrigin> resolveWithRegexFallback(@Nullable String executedSql,
                                                                        @NotNull List<JdbcColumnSignal> jdbcColumns) {
        Map<String, TableRef> aliasMap = new LinkedHashMap<>();
        List<TableRef> baseTables = new ArrayList<>();
        if (executedSql != null && !executedSql.isBlank()) {
            String stripped = SQL_BLOCK_COMMENT.matcher(executedSql).replaceAll(" ");
            stripped = SQL_LINE_COMMENT.matcher(stripped).replaceAll(" ");
            stripped = SINGLE_QUOTED.matcher(stripped).replaceAll(" '' ");
            Matcher m = REGEX_TABLE_ALIAS.matcher(stripped);
            while (m.find()) {
                String rawTable = m.group(1);
                String rawAlias = m.group(2);
                if (rawTable == null || rawTable.isBlank()) {
                    continue;
                }
                String schema = null;
                String table;
                int dot = rawTable.indexOf('.');
                if (dot >= 0) {
                    schema = cleanIdentifier(rawTable.substring(0, dot));
                    table = cleanIdentifier(rawTable.substring(dot + 1));
                } else {
                    table = cleanIdentifier(rawTable);
                }
                if (table.isEmpty() || ALIAS_STOP_KEYWORDS.contains(table.toLowerCase(Locale.ROOT))) {
                    continue;
                }
                TableRef ref = new TableRef(blankToNull(schema), table);
                aliasMap.putIfAbsent(table.toLowerCase(Locale.ROOT), ref);
                addUniqueTableRef(baseTables, ref);
                if (rawAlias != null && !rawAlias.isBlank()) {
                    String alias = cleanIdentifier(rawAlias);
                    if (!alias.isEmpty() && !ALIAS_STOP_KEYWORDS.contains(alias.toLowerCase(Locale.ROOT))) {
                        aliasMap.put(alias.toLowerCase(Locale.ROOT), ref);
                    }
                }
            }
        }

        List<ColumnOrigin> result = new ArrayList<>(jdbcColumns.size());
        for (JdbcColumnSignal sig : jdbcColumns) {
            String colName = firstNonBlank(sig.jdbcColumnName(), sig.label());
            if (colName == null || colName.isBlank()) {
                result.add(ColumnOrigin.computed());
                continue;
            }
            if (sig.jdbcTableName() != null && !sig.jdbcTableName().isBlank() && !isTempTableName(sig.jdbcTableName())) {
                String cleanTbl = cleanIdentifier(sig.jdbcTableName());
                TableRef mapped = aliasMap.get(cleanTbl.toLowerCase(Locale.ROOT));
                if (mapped != null) {
                    result.add(new ColumnOrigin(
                        firstNonBlank(mapped.schemaName(), sig.jdbcSchemaName()),
                        mapped.tableName(),
                        colName,
                        false,
                        mergeCandidate(mapped, baseTables)
                    ));
                } else {
                    TableRef direct = new TableRef(blankToNull(sig.jdbcSchemaName()), cleanTbl);
                    result.add(new ColumnOrigin(direct.schemaName(), direct.tableName(), colName, false, mergeCandidate(direct, baseTables)));
                }
            } else if (baseTables.size() == 1) {
                TableRef only = baseTables.get(0);
                result.add(new ColumnOrigin(
                    firstNonBlank(only.schemaName(), sig.jdbcSchemaName()),
                    only.tableName(),
                    colName,
                    false,
                    List.of(only)
                ));
            } else {
                result.add(new ColumnOrigin(blankToNull(sig.jdbcSchemaName()), null, colName, false, List.copyOf(baseTables)));
            }
        }
        return result;
    }

    private static @Nullable TableRef resolveTableNameThroughScope(@NotNull String jdbcTableName,
                                                                   @Nullable String jdbcSchemaName,
                                                                   @NotNull QueryScope scope) {
        String clean = cleanIdentifier(jdbcTableName);
        if (clean.isEmpty()) {
            return null;
        }
        BoundSource bound = scope.sourcesByAlias.get(clean.toLowerCase(Locale.ROOT));
        if (bound instanceof PhysicalSource ps) {
            return ps.tableRef();
        }
        return new TableRef(blankToNull(jdbcSchemaName), clean);
    }

    private static @NotNull QueryScope buildScope(@NotNull SQLSelectQueryBlock block,
                                                  @NotNull Map<String, SQLSelectQueryBlock> cteMap) {
        QueryScope scope = new QueryScope(cteMap);
        if (block.getFrom() != null) {
            collectTableSources(block.getFrom(), scope);
        }
        return scope;
    }

    private static void collectTableSources(@Nullable SQLTableSource source, @NotNull QueryScope scope) {
        if (source == null) {
            return;
        }
        if (source instanceof SQLJoinTableSource join) {
            collectTableSources(join.getLeft(), scope);
            collectTableSources(join.getRight(), scope);
            return;
        }
        if (source instanceof SQLExprTableSource exprSrc) {
            TableRef ref = parseExprTableSource(exprSrc);
            if (ref == null) {
                return;
            }
            String alias = cleanIdentifier(exprSrc.getAlias());
            // Check if this references a CTE when there is no explicit schema qualifier
            if (ref.schemaName() == null) {
                SQLSelectQueryBlock cteBlock = scope.cteByName.get(ref.tableName().toLowerCase(Locale.ROOT));
                if (cteBlock != null) {
                    String effectiveAlias = alias.isEmpty() ? ref.tableName() : alias;
                    scope.register(effectiveAlias, new SubquerySource(cteBlock));
                    // Also collect underlying base tables for wildcard fallback
                    QueryScope cteScope = buildScope(cteBlock, scope.cteByName);
                    for (TableRef bt : cteScope.baseTables) {
                        scope.addBaseTableUnique(bt);
                    }
                    return;
                }
            }
            scope.register(alias.isEmpty() ? ref.tableName() : alias, new PhysicalSource(ref));
            return;
        }
        if (source instanceof SQLSubqueryTableSource subSrc) {
            SQLSelectQueryBlock nested = subSrc.getSelect() != null
                ? unwrapFirstQueryBlock(subSrc.getSelect().getQuery())
                : null;
            if (nested != null) {
                String alias = cleanIdentifier(subSrc.getAlias());
                scope.register(alias, new SubquerySource(nested));
                QueryScope nestedScope = buildScope(nested, scope.cteByName);
                for (TableRef bt : nestedScope.baseTables) {
                    scope.addBaseTableUnique(bt);
                }
            }
            return;
        }
        if (source instanceof SQLUnionQueryTableSource unionSrc) {
            SQLSelectQueryBlock nested = unwrapFirstQueryBlock(unionSrc.getUnion());
            if (nested != null) {
                String alias = cleanIdentifier(unionSrc.getAlias());
                scope.register(alias, new SubquerySource(nested));
                QueryScope nestedScope = buildScope(nested, scope.cteByName);
                for (TableRef bt : nestedScope.baseTables) {
                    scope.addBaseTableUnique(bt);
                }
            }
        }
    }

    private static @Nullable TableRef parseExprTableSource(@NotNull SQLExprTableSource exprSrc) {
        SQLExpr expr = exprSrc.getExpr();
        if (expr instanceof SQLPropertyExpr prop) {
            String tbl = cleanIdentifier(prop.getName());
            String sch = prop.getOwner() != null ? cleanIdentifier(prop.getOwner().toString()) : null;
            if (sch != null && sch.contains(".")) {
                sch = cleanIdentifier(sch.substring(sch.lastIndexOf('.') + 1));
            }
            return tbl.isEmpty() ? null : new TableRef(blankToNull(sch), tbl);
        }
        if (expr instanceof SQLIdentifierExpr ident) {
            String tbl = cleanIdentifier(ident.getName());
            return tbl.isEmpty() ? null : new TableRef(null, tbl);
        }
        String name = exprSrc.getTableName(true);
        if (name != null && !name.isBlank()) {
            String schema = exprSrc.getSchema();
            return new TableRef(blankToNull(cleanIdentifier(schema)), cleanIdentifier(name));
        }
        return null;
    }

    private static @NotNull Map<String, SQLSelectQueryBlock> extractCtes(@Nullable SQLWithSubqueryClause withClause) {
        Map<String, SQLSelectQueryBlock> map = new LinkedHashMap<>();
        if (withClause == null || withClause.getEntries() == null) {
            return map;
        }
        for (SQLWithSubqueryClause.Entry entry : withClause.getEntries()) {
            if (entry == null || entry.getSubQuery() == null) {
                continue;
            }
            String alias = cleanIdentifier(entry.getAlias());
            SQLSelectQueryBlock block = unwrapFirstQueryBlock(entry.getSubQuery().getQuery());
            if (!alias.isEmpty() && block != null) {
                map.put(alias.toLowerCase(Locale.ROOT), block);
            }
        }
        return map;
    }

    private static @Nullable SQLSelectQueryBlock unwrapFirstQueryBlock(@Nullable SQLSelectQuery query) {
        SQLSelectQuery cur = query;
        int guard = 0;
        while (cur instanceof SQLUnionQuery union && guard++ < 16) {
            cur = union.getLeft();
        }
        return cur instanceof SQLSelectQueryBlock block ? block : null;
    }

    private static boolean isWildcardItem(@NotNull SQLSelectItem item) {
        SQLExpr expr = item.getExpr();
        if (expr instanceof SQLAllColumnExpr) {
            return true;
        }
        return expr instanceof SQLPropertyExpr prop && "*".equals(cleanIdentifier(prop.getName()));
    }

    private static @Nullable BoundSource resolveWildcardOwner(@NotNull SQLSelectItem item, @NotNull QueryScope scope) {
        SQLExpr expr = item.getExpr();
        if (expr instanceof SQLPropertyExpr prop && prop.getOwner() != null) {
            String owner = cleanIdentifier(prop.getOwner().toString());
            if (owner.contains(".")) {
                owner = cleanIdentifier(owner.substring(owner.lastIndexOf('.') + 1));
            }
            return scope.sourcesByAlias.get(owner.toLowerCase(Locale.ROOT));
        }
        return null;
    }

    private static @NotNull List<TableRef> collectCandidateTables(@NotNull List<BoundSource> wildcardSources,
                                                                  @NotNull QueryScope scope) {
        List<TableRef> out = new ArrayList<>();
        for (BoundSource src : wildcardSources) {
            if (src instanceof PhysicalSource ps) {
                addUniqueTableRef(out, ps.tableRef());
            } else if (src instanceof SubquerySource sub) {
                QueryScope subScope = buildScope(sub.queryBlock(), scope.cteByName);
                for (TableRef bt : subScope.baseTables) {
                    addUniqueTableRef(out, bt);
                }
            }
        }
        for (TableRef bt : scope.baseTables) {
            addUniqueTableRef(out, bt);
        }
        return out;
    }

    private static @Nullable String inferSelectItemOutputName(@NotNull SQLSelectItem item) {
        String alias = cleanIdentifier(item.getAlias());
        if (!alias.isEmpty()) {
            return alias;
        }
        SQLExpr expr = item.getExpr();
        if (expr instanceof SQLPropertyExpr prop) {
            String name = cleanIdentifier(prop.getName());
            return name.isEmpty() ? null : name;
        }
        if (expr instanceof SQLIdentifierExpr ident) {
            String name = cleanIdentifier(ident.getName());
            return name.isEmpty() ? null : name;
        }
        return null;
    }

    private static @Nullable SQLSelectStatement parseSelectStatement(@Nullable String sql, @Nullable String dialectId) {
        if (sql == null || sql.isBlank()) {
            return null;
        }
        DbType primary = resolveDruidDbType(dialectId);
        SQLSelectStatement parsed = tryParseSelect(sql, primary);
        if (parsed != null) {
            return parsed;
        }
        if (primary != DbType.mysql) {
            parsed = tryParseSelect(sql, DbType.mysql);
            if (parsed != null) {
                return parsed;
            }
        }
        if (primary != DbType.other) {
            return tryParseSelect(sql, DbType.other);
        }
        return null;
    }

    private static @Nullable SQLSelectStatement tryParseSelect(@NotNull String sql, @NotNull DbType dbType) {
        try {
            SQLStatementParser parser = SQLParserUtils.createSQLStatementParser(sql, dbType);
            List<SQLStatement> stmts = parser.parseStatementList();
            if (stmts == null || stmts.isEmpty()) {
                return null;
            }
            for (int i = stmts.size() - 1; i >= 0; i--) {
                if (stmts.get(i) instanceof SQLSelectStatement selectStmt) {
                    return selectStmt;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static @NotNull DbType resolveDruidDbType(@Nullable String dialectId) {
        if (dialectId == null || dialectId.isBlank()) {
            return DbType.mysql;
        }
        String lower = dialectId.trim().toLowerCase(Locale.ROOT);
        if (lower.contains("mysql") || lower.contains("doris") || lower.contains("starrocks") || lower.contains("tidb")) {
            return DbType.mysql;
        }
        if (lower.contains("maria")) {
            return DbType.mariadb;
        }
        if (lower.contains("postgres") || lower.contains("kingbase") || lower.contains("gauss")) {
            return DbType.postgresql;
        }
        if (lower.contains("oracle")) {
            return DbType.oracle;
        }
        if (lower.equals("dm") || lower.contains("dameng")) {
            return DbType.dm;
        }
        if (lower.contains("sqlserver") || lower.contains("mssql")) {
            return DbType.sqlserver;
        }
        if (lower.contains("sqlite")) {
            return DbType.sqlite;
        }
        if (lower.contains("h2")) {
            return DbType.h2;
        }
        if (lower.contains("db2")) {
            return DbType.db2;
        }
        if (lower.contains("clickhouse")) {
            return DbType.clickhouse;
        }
        if (lower.contains("oceanbase")) {
            return DbType.oceanbase;
        }
        return DbType.mysql;
    }

    private static boolean isTempTableName(@NotNull String tableName) {
        String trimmed = tableName.trim();
        return trimmed.startsWith("#sql") || trimmed.startsWith("/tmp/");
    }

    private static @NotNull List<TableRef> mergeCandidate(@NotNull TableRef primary, @NotNull List<TableRef> others) {
        List<TableRef> list = new ArrayList<>(others.size() + 1);
        list.add(primary);
        for (TableRef ref : others) {
            addUniqueTableRef(list, ref);
        }
        return list;
    }

    private static void addUniqueTableRef(@NotNull List<TableRef> target, @NotNull TableRef ref) {
        String key = ref.normalizedKey();
        for (TableRef existing : target) {
            if (existing.normalizedKey().equals(key)) {
                return;
            }
        }
        target.add(ref);
    }

    static @NotNull String cleanIdentifier(@Nullable String raw) {
        if (raw == null) {
            return "";
        }
        String s = raw.trim();
        while (s.length() >= 2) {
            char first = s.charAt(0);
            char last = s.charAt(s.length() - 1);
            if ((first == '`' && last == '`')
                || (first == '"' && last == '"')
                || (first == '[' && last == ']')) {
                s = s.substring(1, s.length() - 1).trim();
            } else {
                break;
            }
        }
        return s;
    }

    private static @Nullable String blankToNull(@Nullable String s) {
        if (s == null) {
            return null;
        }
        String trimmed = s.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static @Nullable String firstNonBlank(@Nullable String... candidates) {
        for (String c : candidates) {
            if (c != null && !c.isBlank()) {
                return c.trim();
            }
        }
        return null;
    }
}
