package com.baomidou.plugin.idea.mybatisx.sqlconvert.completion;

import com.baomidou.plugin.idea.mybatisx.format.config.CaseOption;
import com.baomidou.plugin.idea.mybatisx.format.dialect.QuotePair;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlDialect;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.SqlCompletionContext.CteDef;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.SqlCompletionContext.Kind;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.SqlCompletionContext.TableRef;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.ColumnDescriptor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.RoutineDescriptor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.SchemaDescriptor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.TableDescriptor;
import com.intellij.codeInsight.AutoPopupController;
import com.intellij.codeInsight.completion.CompletionContributor;
import com.intellij.codeInsight.completion.CompletionParameters;
import com.intellij.codeInsight.completion.CompletionResultSet;
import com.intellij.codeInsight.completion.CompletionType;
import com.intellij.codeInsight.completion.InsertHandler;
import com.intellij.codeInsight.completion.InsertionContext;
import com.intellij.codeInsight.completion.PrioritizedLookupElement;
import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.codeInsight.lookup.LookupElementBuilder;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * DataGrip-style SQL completion contributor strictly scoped to the SQL preview editor
 * inside {@code ConvertXmlToSqlDialog} (activated only when {@link SqlPreviewCompletionContext#KEY}
 * is present on the editor or file).
 * <p>
 * Provides context-aware completion for:
 * <ul>
 *   <li>Tables and views (active schema or explicit {@code schema.} qualifier)</li>
 *   <li>Columns (resolved from table aliases, table names, CTEs, and {@code INSERT INTO tbl (...)})</li>
 *   <li>Schemas / databases (auto-inserts {@code .} and immediately triggers table popup)</li>
 *   <li>Table aliases and CTE names declared in the current statement</li>
 *   <li>Dialect-specific keywords, compound clauses, functions, data types, and DB routines</li>
 * </ul>
 * Contains zero {@code com.intellij.database.*} dependencies so Community Edition works seamlessly.
 */
public final class SqlPreviewCompletionContributor extends CompletionContributor implements DumbAware {

    private static final int MAX_COMMENT_TAIL_LEN = 42;

    private static final Set<String> NO_PAREN_FUNCTIONS = Set.of(
        "CURRENT_DATE", "CURRENT_TIME", "CURRENT_TIMESTAMP",
        "SYSDATE", "SYSTIMESTAMP", "LOCALTIME", "LOCALTIMESTAMP",
        "USER", "CURRENT_USER", "ROWNUM", "ROWID"
    );

    static final List<String> EXTRA_STATEMENT_STARTERS = List.of(
        "SELECT", "SELECT * FROM", "INSERT INTO", "UPDATE", "DELETE FROM",
        "WITH", "CREATE TABLE", "ALTER TABLE", "DROP TABLE", "TRUNCATE TABLE",
        "EXPLAIN", "SHOW", "DESCRIBE", "DESC"
    );

    static final List<String> AFTER_TABLE_KEYWORDS = List.of(
        "WHERE", "LEFT JOIN", "INNER JOIN", "RIGHT JOIN", "FULL JOIN", "CROSS JOIN", "JOIN",
        "GROUP BY", "ORDER BY", "HAVING", "LIMIT", "OFFSET",
        "UNION", "UNION ALL", "ON", "USING", "AS", "SET", "VALUES", "FOR UPDATE"
    );

    static final List<String> AFTER_VALUE_KEYWORDS = List.of(
        "AND", "OR", "IS NULL", "IS NOT NULL", "IN", "NOT IN",
        "BETWEEN", "NOT BETWEEN", "LIKE", "NOT LIKE", "EXISTS", "NOT EXISTS",
        "ORDER BY", "GROUP BY", "HAVING", "LIMIT", "OFFSET",
        "UNION", "UNION ALL", "FOR UPDATE"
    );

    static final List<String> AFTER_ORDER_BY_KEYWORDS = List.of(
        "ASC", "DESC", "NULLS FIRST", "NULLS LAST", "LIMIT", "OFFSET", "UNION", "UNION ALL"
    );

    private static final List<String> EXTRA_COMMON_KEYWORDS = List.of(
        "SHOW", "DESCRIBE", "DESC", "VALUES", "VALUE", "INTO", "USE",
        "TABLES", "DATABASES", "COLUMNS", "INDEX", "EXPLAIN"
    );

    @Override
    public void fillCompletionVariants(@NotNull CompletionParameters parameters,
                                       @NotNull CompletionResultSet result) {
        if (parameters.getCompletionType() != CompletionType.BASIC) {
            return;
        }
        Editor editor = parameters.getEditor();
        SqlPreviewCompletionContext previewCtx = resolvePreviewContext(editor, parameters.getOriginalFile());
        if (previewCtx == null) {
            return;
        }

        // Read directly from Document to avoid IntelliJ's dummy completion identifier inside copied PSI files.
        String text = editor.getDocument().getText();
        int offset = Math.max(0, Math.min(parameters.getOffset(), text.length()));
        SqlDialect dialect = previewCtx.getDialect();
        CaseOption kwCase = previewCtx.getKeywordCase();

        SqlCompletionContext ctx = SqlCompletionContextAnalyzer.analyze(text, offset, dialect);
        if (ctx.isSuppressed()) {
            result.stopHere();
            return;
        }

        CompletionResultSet rs = result.withPrefixMatcher(ctx.prefix()).caseInsensitive();
        Set<String> emitted = new LinkedHashSet<>();

        switch (ctx.kind()) {
            case STATEMENT_START -> {
                addKeywordList(rs, emitted, EXTRA_STATEMENT_STARTERS, kwCase, 100.0);
                addDialectKeywords(rs, emitted, dialect, kwCase, 60.0);
                addDialectFunctions(rs, emitted, dialect, kwCase, 45.0);
                if (previewCtx.hasDatabaseMetadata()) {
                    addSchemas(rs, emitted, previewCtx, dialect, ctx, 40.0);
                }
            }
            case QUALIFIED_TABLE -> {
                String schema = ctx.effectiveSchemaQualifier();
                if (previewCtx.hasDatabaseMetadata() && schema != null) {
                    addTables(rs, emitted, previewCtx, schema, dialect, ctx, 120.0, true);
                }
            }
            case QUALIFIED_COLUMN -> {
                handleQualifiedColumn(rs, emitted, previewCtx, dialect, ctx);
            }
            case TABLE_OR_SCHEMA -> {
                if (previewCtx.hasDatabaseMetadata()) {
                    addTables(rs, emitted, previewCtx, null, dialect, ctx, 110.0, false);
                }
                addCteNames(rs, emitted, ctx, dialect, 105.0);
                if (previewCtx.hasDatabaseMetadata()) {
                    addSchemas(rs, emitted, previewCtx, dialect, ctx, 80.0);
                }
                addDialectKeywords(rs, emitted, dialect, kwCase, 40.0);
            }
            case INSERT_COLUMNS -> {
                if (previewCtx.hasDatabaseMetadata() && ctx.targetTable() != null) {
                    String schema = findSchemaForTable(ctx.tableRefs(), ctx.targetTable());
                    addColumnsForTable(rs, emitted, previewCtx, schema, ctx.targetTable(), null, dialect, ctx, 120.0);
                }
                addDialectKeywords(rs, emitted, dialect, kwCase, 40.0);
            }
            case DATA_TYPE -> {
                addDialectDataTypes(rs, emitted, dialect, kwCase, 100.0);
                addDialectKeywords(rs, emitted, dialect, kwCase, 45.0);
            }
            case KEYWORD_ONLY -> {
                List<String> boosted = resolveFollowerKeywords(ctx.previousKeyword(), dialect);
                addKeywordList(rs, emitted, boosted, kwCase, 110.0);
                addDialectKeywords(rs, emitted, dialect, kwCase, 55.0);
                if (previewCtx.hasDatabaseMetadata() && "INTO".equals(ctx.previousKeyword())) {
                    addTables(rs, emitted, previewCtx, null, dialect, ctx, 95.0, false);
                }
            }
            case AFTER_TABLE_REF -> {
                addKeywordList(rs, emitted, AFTER_TABLE_KEYWORDS, kwCase, 95.0);
                if ("FROM".equals(ctx.previousKeyword()) || "JOIN".equals(ctx.previousKeyword())) {
                    addKeywordList(rs, emitted, List.of("AS"), kwCase, 96.0);
                }
                addDialectKeywords(rs, emitted, dialect, kwCase, 50.0);
            }
            case AFTER_ORDER_BY_ITEM -> {
                addKeywordList(rs, emitted, AFTER_ORDER_BY_KEYWORDS, kwCase, 95.0);
                addDialectKeywords(rs, emitted, dialect, kwCase, 50.0);
            }
            case AFTER_VALUE_OR_COLUMN -> {
                List<String> boosted = new ArrayList<>(AFTER_VALUE_KEYWORDS);
                if (dialect.isKeyword("ILIKE")) {
                    boosted.add("ILIKE");
                }
                addKeywordList(rs, emitted, boosted, kwCase, 92.0);
                addReferencedColumnsAndAliases(rs, emitted, previewCtx, dialect, ctx, 60.0, 50.0);
                addDialectFunctions(rs, emitted, dialect, kwCase, 48.0);
                addDialectKeywords(rs, emitted, dialect, kwCase, 45.0);
            }
            case COLUMN_OR_EXPR -> {
                if (ctx.inSelectList()) {
                    addSnippet(rs, emitted, "*", "all columns", 88.0);
                    addSnippet(rs, emitted, formatCase("COUNT(*)", kwCase), "function", 72.0);
                }
                if ("ASC".equals(ctx.previousKeyword()) || "DESC".equals(ctx.previousKeyword())) {
                    addKeywordList(rs, emitted, List.of("LIMIT", "OFFSET", "NULLS FIRST", "NULLS LAST", "UNION", "UNION ALL"), kwCase, 95.0);
                }
                addReferencedColumnsAndAliases(rs, emitted, previewCtx, dialect, ctx, 100.0, 90.0);
                if (previewCtx.hasDatabaseMetadata()) {
                    double tblPriority = ctx.tableRefs().isEmpty() && ctx.cteDefs().isEmpty() ? 45.0 : 28.0;
                    addTables(rs, emitted, previewCtx, null, dialect, ctx, tblPriority, false);
                    addSchemas(rs, emitted, previewCtx, dialect, ctx, 32.0);
                    addRoutines(rs, emitted, previewCtx, 62.0);
                }
                addDialectFunctions(rs, emitted, dialect, kwCase, 70.0);
                addDialectKeywords(rs, emitted, dialect, kwCase, 55.0);
                addDialectDataTypes(rs, emitted, dialect, kwCase, 38.0);
            }
            default -> {
            }
        }
        result.stopHere();
    }

    private static @Nullable SqlPreviewCompletionContext resolvePreviewContext(@NotNull Editor editor,
                                                                               @NotNull PsiFile originalFile) {
        SqlPreviewCompletionContext fromEditor = editor.getUserData(SqlPreviewCompletionContext.KEY);
        if (fromEditor != null) {
            return fromEditor;
        }
        return originalFile.getUserData(SqlPreviewCompletionContext.KEY);
    }

    private static void handleQualifiedColumn(@NotNull CompletionResultSet rs,
                                              @NotNull Set<String> emitted,
                                              @NotNull SqlPreviewCompletionContext previewCtx,
                                              @NotNull SqlDialect dialect,
                                              @NotNull SqlCompletionContext ctx) {
        String qualifier = ctx.qualifier();
        if (qualifier == null || qualifier.isBlank()) {
            return;
        }
        String secondQualifier = ctx.secondQualifier();

        // 1. Check CTE directly by name
        if (secondQualifier == null) {
            for (CteDef cte : ctx.cteDefs()) {
                if (cte.matchesName(qualifier)) {
                    addCteColumns(rs, emitted, cte, dialect, ctx, 120.0);
                    return;
                }
            }
        }

        // 2. Match against table aliases and table names in the current statement
        List<TableRef> matchedRefs = new ArrayList<>();
        for (TableRef ref : ctx.tableRefs()) {
            if (secondQualifier != null) {
                if (ref.matchesQualifiedTable(secondQualifier, qualifier)) {
                    matchedRefs.add(ref);
                }
            } else if (ref.matchesQualifier(qualifier)) {
                matchedRefs.add(ref);
            }
        }

        if (!matchedRefs.isEmpty()) {
            for (TableRef ref : matchedRefs) {
                CteDef cte = findCte(ctx.cteDefs(), ref.tableName());
                if (cte != null) {
                    addCteColumns(rs, emitted, cte, dialect, ctx, 120.0);
                } else if (previewCtx.hasDatabaseMetadata()) {
                    addColumnsForTable(rs, emitted, previewCtx, ref.schemaQualifier(), ref.tableName(), null, dialect, ctx, 120.0);
                }
            }
            return;
        }

        if (!previewCtx.hasDatabaseMetadata()) {
            return;
        }

        // 3. Explicit schema.table.column (even if table not listed in FROM yet)
        if (secondQualifier != null) {
            addColumnsForTable(rs, emitted, previewCtx, secondQualifier, qualifier, null, dialect, ctx, 118.0);
            return;
        }

        // 4. Qualifier matches a schema name -> show tables/views inside that schema
        for (SchemaDescriptor schema : previewCtx.getSchemas()) {
            if (schema.key().equalsIgnoreCase(qualifier) || schema.displayName().equalsIgnoreCase(qualifier)) {
                addTables(rs, emitted, previewCtx, schema.key(), dialect, ctx, 118.0, true);
                return;
            }
        }

        // 5. Fallback: treat qualifier as a direct table name in active schema
        addColumnsForTable(rs, emitted, previewCtx, null, qualifier, null, dialect, ctx, 110.0);
    }

    private static void addReferencedColumnsAndAliases(@NotNull CompletionResultSet rs,
                                                       @NotNull Set<String> emitted,
                                                       @NotNull SqlPreviewCompletionContext previewCtx,
                                                       @NotNull SqlDialect dialect,
                                                       @NotNull SqlCompletionContext ctx,
                                                       double colPriority,
                                                       double aliasPriority) {
        boolean multipleSources = ctx.tableRefs().size() > 1;
        for (TableRef ref : ctx.tableRefs()) {
            if (ref.alias() != null && !ref.alias().isBlank()) {
                addAlias(rs, emitted, ref.alias(), ref.tableName(), dialect, ctx, aliasPriority);
            }
            CteDef cte = findCte(ctx.cteDefs(), ref.tableName());
            if (cte != null) {
                addCteColumns(rs, emitted, cte, dialect, ctx, colPriority);
            } else if (previewCtx.hasDatabaseMetadata()) {
                String sourceLabel = multipleSources ? ref.displayQualifier() : null;
                addColumnsForTable(rs, emitted, previewCtx, ref.schemaQualifier(), ref.tableName(), sourceLabel, dialect, ctx, colPriority);
            }
        }
        // Also expose CTE names & unreferenced CTE columns if no FROM refs exist yet
        if (ctx.tableRefs().isEmpty()) {
            for (CteDef cte : ctx.cteDefs()) {
                addCteColumns(rs, emitted, cte, dialect, ctx, colPriority - 5.0);
            }
        }
        addCteNames(rs, emitted, ctx, dialect, aliasPriority - 2.0);
    }

    private static void addTables(@NotNull CompletionResultSet rs,
                                  @NotNull Set<String> emitted,
                                  @NotNull SqlPreviewCompletionContext previewCtx,
                                  @Nullable String explicitSchema,
                                  @NotNull SqlDialect dialect,
                                  @NotNull SqlCompletionContext ctx,
                                  double priority,
                                  boolean fromExplicitSchema) {
        List<TableDescriptor> tables = previewCtx.getTables(explicitSchema);
        InsertHandler<LookupElement> handler = buildIdentifierInsertHandler(dialect, ctx.quoteChar());
        for (TableDescriptor table : tables) {
            String key = "T:" + table.name().toLowerCase(Locale.ROOT) + ":"
                + (table.schemaName() == null ? "" : table.schemaName().toLowerCase(Locale.ROOT));
            if (!emitted.add(key)) {
                continue;
            }
            String insertText = formatIdentifierForInsert(table.name(), dialect, ctx.quoteChar());
            LookupElementBuilder builder = LookupElementBuilder.create(insertText)
                .withPresentableText(table.name())
                .withIcon(AllIcons.Nodes.DataTables)
                .withInsertHandler(handler);
            String comment = truncateComment(table.comment());
            if (comment != null) {
                builder = builder.withTailText("  " + comment, true);
            }
            String typeText = table.isView()
                ? "view"
                : (!fromExplicitSchema && table.schemaName() != null ? table.schemaName() : "table");
            builder = builder.withTypeText(typeText, true);
            rs.addElement(PrioritizedLookupElement.withPriority(builder, table.isView() ? priority - 1.0 : priority));
        }
    }

    private static void addSchemas(@NotNull CompletionResultSet rs,
                                   @NotNull Set<String> emitted,
                                   @NotNull SqlPreviewCompletionContext previewCtx,
                                   @NotNull SqlDialect dialect,
                                   @NotNull SqlCompletionContext ctx,
                                   double priority) {
        InsertHandler<LookupElement> schemaHandler = buildSchemaInsertHandler(ctx.quoteChar());
        for (SchemaDescriptor schema : previewCtx.getSchemas()) {
            String name = schema.displayName();
            if (name.isBlank()) {
                continue;
            }
            String key = "S:" + name.toLowerCase(Locale.ROOT);
            if (!emitted.add(key)) {
                continue;
            }
            String insertText = formatSchemaForInsert(name, dialect, ctx.quoteChar());
            LookupElementBuilder builder = LookupElementBuilder.create(insertText)
                .withPresentableText(name)
                .withIcon(schema.icon() != null ? schema.icon() : AllIcons.Nodes.DataSchema)
                .withTypeText("schema", true)
                .withInsertHandler(schemaHandler);
            rs.addElement(PrioritizedLookupElement.withPriority(builder, priority));
        }
    }

    private static void addColumnsForTable(@NotNull CompletionResultSet rs,
                                           @NotNull Set<String> emitted,
                                           @NotNull SqlPreviewCompletionContext previewCtx,
                                           @Nullable String explicitSchema,
                                           @NotNull String tableName,
                                           @Nullable String sourceLabel,
                                           @NotNull SqlDialect dialect,
                                           @NotNull SqlCompletionContext ctx,
                                           double priority) {
        List<ColumnDescriptor> columns = previewCtx.getColumns(explicitSchema, tableName);
        InsertHandler<LookupElement> handler = buildIdentifierInsertHandler(dialect, ctx.quoteChar());
        for (ColumnDescriptor col : columns) {
            String key = "C:" + col.name().toLowerCase(Locale.ROOT) + ":"
                + (sourceLabel == null ? "" : sourceLabel.toLowerCase(Locale.ROOT));
            if (!emitted.add(key)) {
                continue;
            }
            String insertText = formatIdentifierForInsert(col.name(), dialect, ctx.quoteChar());
            LookupElementBuilder builder = LookupElementBuilder.create(insertText)
                .withPresentableText(col.name())
                .withIcon(AllIcons.Nodes.DataColumn)
                .withInsertHandler(handler);

            StringBuilder tail = new StringBuilder();
            if (col.primaryKey()) {
                tail.append(" [PK]");
            }
            if (sourceLabel != null && !sourceLabel.isBlank()) {
                tail.append(" (").append(sourceLabel).append(')');
            }
            String comment = truncateComment(col.comment());
            if (comment != null) {
                tail.append("  ").append(comment);
            }
            if (tail.length() > 0) {
                builder = builder.withTailText(tail.toString(), true);
            }
            String typeText = col.dataType();
            if (!typeText.isBlank()) {
                builder = builder.withTypeText(typeText.toLowerCase(Locale.ROOT), true);
            }
            double itemPriority = col.primaryKey() ? priority + 1.0 : priority;
            rs.addElement(PrioritizedLookupElement.withPriority(builder, itemPriority));
        }
    }

    private static void addCteNames(@NotNull CompletionResultSet rs,
                                    @NotNull Set<String> emitted,
                                    @NotNull SqlCompletionContext ctx,
                                    @NotNull SqlDialect dialect,
                                    double priority) {
        InsertHandler<LookupElement> handler = buildIdentifierInsertHandler(dialect, ctx.quoteChar());
        for (CteDef cte : ctx.cteDefs()) {
            String key = "CTE:" + cte.name().toLowerCase(Locale.ROOT);
            if (!emitted.add(key)) {
                continue;
            }
            String insertText = formatIdentifierForInsert(cte.name(), dialect, ctx.quoteChar());
            LookupElementBuilder builder = LookupElementBuilder.create(insertText)
                .withPresentableText(cte.name())
                .withIcon(AllIcons.Nodes.DataTables)
                .withTypeText("CTE", true)
                .withInsertHandler(handler);
            rs.addElement(PrioritizedLookupElement.withPriority(builder, priority));
        }
    }

    private static void addCteColumns(@NotNull CompletionResultSet rs,
                                      @NotNull Set<String> emitted,
                                      @NotNull CteDef cte,
                                      @NotNull SqlDialect dialect,
                                      @NotNull SqlCompletionContext ctx,
                                      double priority) {
        InsertHandler<LookupElement> handler = buildIdentifierInsertHandler(dialect, ctx.quoteChar());
        for (String col : cte.columns()) {
            String key = "C:" + col.toLowerCase(Locale.ROOT) + ":" + cte.name().toLowerCase(Locale.ROOT);
            if (!emitted.add(key)) {
                continue;
            }
            String insertText = formatIdentifierForInsert(col, dialect, ctx.quoteChar());
            LookupElementBuilder builder = LookupElementBuilder.create(insertText)
                .withPresentableText(col)
                .withIcon(AllIcons.Nodes.DataColumn)
                .withTailText(" (" + cte.name() + ")", true)
                .withTypeText("CTE col", true)
                .withInsertHandler(handler);
            rs.addElement(PrioritizedLookupElement.withPriority(builder, priority));
        }
    }

    private static void addAlias(@NotNull CompletionResultSet rs,
                                 @NotNull Set<String> emitted,
                                 @NotNull String alias,
                                 @NotNull String tableName,
                                 @NotNull SqlDialect dialect,
                                 @NotNull SqlCompletionContext ctx,
                                 double priority) {
        String key = "A:" + alias.toLowerCase(Locale.ROOT);
        if (!emitted.add(key)) {
            return;
        }
        String insertText = formatIdentifierForInsert(alias, dialect, ctx.quoteChar());
        LookupElementBuilder builder = LookupElementBuilder.create(insertText)
            .withPresentableText(alias)
            .withIcon(AllIcons.Nodes.Tag)
            .withTailText(" -> " + tableName, true)
            .withTypeText("alias", true)
            .withInsertHandler(buildIdentifierInsertHandler(dialect, ctx.quoteChar()));
        rs.addElement(PrioritizedLookupElement.withPriority(builder, priority));
    }

    private static void addRoutines(@NotNull CompletionResultSet rs,
                                    @NotNull Set<String> emitted,
                                    @NotNull SqlPreviewCompletionContext previewCtx,
                                    double priority) {
        InsertHandler<LookupElement> handler = buildFunctionInsertHandler();
        for (RoutineDescriptor routine : previewCtx.getRoutines(null)) {
            String key = "R:" + routine.name().toLowerCase(Locale.ROOT);
            if (!emitted.add(key)) {
                continue;
            }
            LookupElementBuilder builder = LookupElementBuilder.create(routine.name())
                .withIcon(AllIcons.Nodes.Function)
                .withTailText("()", true)
                .withTypeText("routine", true)
                .withInsertHandler(handler);
            rs.addElement(PrioritizedLookupElement.withPriority(builder, priority));
        }
    }

    static void addDialectKeywords(@NotNull CompletionResultSet rs,
                                   @NotNull Set<String> emitted,
                                   @NotNull SqlDialect dialect,
                                   @NotNull CaseOption kwCase,
                                   double priority) {
        addDialectKeywords(rs, emitted, dialect, kwCase, priority, 0);
    }

    static void addDialectKeywords(@NotNull CompletionResultSet rs,
                                   @NotNull Set<String> emitted,
                                   @NotNull SqlDialect dialect,
                                   @NotNull CaseOption kwCase,
                                   double priority,
                                   int grouping) {
        addKeywordList(rs, emitted, dialect.getCompoundKeywords(), kwCase, priority + 2.0, grouping);
        addKeywordList(rs, emitted, dialect.getKeywords(), kwCase, priority, grouping);
        addKeywordList(rs, emitted, EXTRA_COMMON_KEYWORDS, kwCase, priority - 2.0, grouping);
    }

    static void addKeywordList(@NotNull CompletionResultSet rs,
                               @NotNull Set<String> emitted,
                               @NotNull Iterable<String> keywords,
                               @NotNull CaseOption kwCase,
                               double priority) {
        addKeywordList(rs, emitted, keywords, kwCase, priority, 0);
    }

    static void addKeywordList(@NotNull CompletionResultSet rs,
                               @NotNull Set<String> emitted,
                               @NotNull Iterable<String> keywords,
                               @NotNull CaseOption kwCase,
                               double priority,
                               int grouping) {
        for (String raw : keywords) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String key = "K:" + raw.toUpperCase(Locale.ROOT);
            if (!emitted.add(key)) {
                continue;
            }
            String display = formatCase(raw, kwCase);
            LookupElementBuilder builder = LookupElementBuilder.create(display)
                .bold()
                .withTypeText("keyword", true);
            rs.addElement(wrapPriority(builder, priority, grouping));
        }
    }

    static void addDialectFunctions(@NotNull CompletionResultSet rs,
                                    @NotNull Set<String> emitted,
                                    @NotNull SqlDialect dialect,
                                    @NotNull CaseOption kwCase,
                                    double priority) {
        addDialectFunctions(rs, emitted, dialect, kwCase, priority, 0);
    }

    static void addDialectFunctions(@NotNull CompletionResultSet rs,
                                    @NotNull Set<String> emitted,
                                    @NotNull SqlDialect dialect,
                                    @NotNull CaseOption kwCase,
                                    double priority,
                                    int grouping) {
        InsertHandler<LookupElement> parenHandler = buildFunctionInsertHandler();
        for (String raw : dialect.getFunctions()) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String upper = raw.toUpperCase(Locale.ROOT);
            String key = "F:" + upper;
            if (!emitted.add(key)) {
                continue;
            }
            String display = formatCase(raw, kwCase);
            boolean needsParens = !NO_PAREN_FUNCTIONS.contains(upper);
            LookupElementBuilder builder = LookupElementBuilder.create(display)
                .withIcon(AllIcons.Nodes.Function)
                .withTypeText("function", true);
            if (needsParens) {
                builder = builder.withTailText("()", true).withInsertHandler(parenHandler);
            }
            rs.addElement(wrapPriority(builder, priority, grouping));
        }
    }

    static void addDialectDataTypes(@NotNull CompletionResultSet rs,
                                    @NotNull Set<String> emitted,
                                    @NotNull SqlDialect dialect,
                                    @NotNull CaseOption kwCase,
                                    double priority) {
        addDialectDataTypes(rs, emitted, dialect, kwCase, priority, 0);
    }

    static void addDialectDataTypes(@NotNull CompletionResultSet rs,
                                    @NotNull Set<String> emitted,
                                    @NotNull SqlDialect dialect,
                                    @NotNull CaseOption kwCase,
                                    double priority,
                                    int grouping) {
        for (String raw : dialect.getDataTypes()) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String key = "DT:" + raw.toUpperCase(Locale.ROOT);
            if (!emitted.add(key)) {
                continue;
            }
            String display = formatCase(raw, kwCase);
            LookupElementBuilder builder = LookupElementBuilder.create(display)
                .withIcon(AllIcons.Nodes.Type)
                .withTypeText("type", true);
            rs.addElement(wrapPriority(builder, priority, grouping));
        }
    }

    private static @NotNull LookupElement wrapPriority(@NotNull LookupElement element,
                                                       double priority,
                                                       int grouping) {
        LookupElement prioritized = PrioritizedLookupElement.withPriority(element, priority);
        return grouping == 0 ? prioritized : PrioritizedLookupElement.withGrouping(prioritized, grouping);
    }

    private static void addSnippet(@NotNull CompletionResultSet rs,
                                   @NotNull Set<String> emitted,
                                   @NotNull String text,
                                   @NotNull String typeText,
                                   double priority) {
        String key = "SN:" + text.toUpperCase(Locale.ROOT);
        if (!emitted.add(key)) {
            return;
        }
        LookupElementBuilder builder = LookupElementBuilder.create(text)
            .withIcon(AllIcons.Nodes.Constant)
            .withTypeText(typeText, true);
        rs.addElement(PrioritizedLookupElement.withPriority(builder, priority));
    }

    static @NotNull List<String> resolveFollowerKeywords(@Nullable String prevKw, @NotNull SqlDialect dialect) {
        if (prevKw == null) {
            return List.of();
        }
        return switch (prevKw) {
            case "LEFT", "RIGHT", "FULL" -> List.of("JOIN", "OUTER JOIN");
            case "INNER", "CROSS", "NATURAL", "OUTER" -> List.of("JOIN");
            case "GROUP", "ORDER", "PARTITION" -> List.of("BY");
            case "IS" -> List.of("NULL", "NOT NULL");
            case "IS NOT" -> List.of("NULL");
            case "NOT" -> List.of("IN", "LIKE", "ILIKE", "BETWEEN", "EXISTS", "NULL");
            case "INSERT" -> "mysql".equalsIgnoreCase(dialect.getName())
                ? List.of("INTO", "IGNORE INTO")
                : ("sqlite".equalsIgnoreCase(dialect.getName())
                    ? List.of("INTO", "OR REPLACE INTO", "OR IGNORE INTO")
                    : List.of("INTO"));
            case "REPLACE", "MERGE" -> List.of("INTO");
            case "DELETE" -> List.of("FROM");
            case "FOR" -> List.of("UPDATE");
            case "UNION", "INTERSECT", "EXCEPT" -> List.of("ALL", "DISTINCT", "SELECT");
            case "CREATE", "ALTER", "DROP" -> List.of("TABLE", "VIEW", "INDEX", "SCHEMA");
            case "TRUNCATE" -> List.of("TABLE");
            case "SIMILAR" -> List.of("TO");
            case "CONNECT" -> List.of("BY");
            case "START" -> List.of("WITH");
            default -> List.of();
        };
    }

    private static @Nullable CteDef findCte(@NotNull List<CteDef> cteDefs, @NotNull String name) {
        for (CteDef cte : cteDefs) {
            if (cte.matchesName(name)) {
                return cte;
            }
        }
        return null;
    }

    private static @Nullable String findSchemaForTable(@NotNull List<TableRef> refs, @NotNull String tableName) {
        for (TableRef ref : refs) {
            if (ref.tableName().equalsIgnoreCase(tableName) && ref.schemaQualifier() != null) {
                return ref.schemaQualifier();
            }
        }
        return null;
    }

    private static @NotNull String formatCase(@NotNull String raw, @NotNull CaseOption kwCase) {
        if (kwCase == CaseOption.LOWER) {
            return raw.toLowerCase(Locale.ROOT);
        }
        return raw.toUpperCase(Locale.ROOT);
    }

    static @NotNull String formatSchemaForInsert(@NotNull String schemaDisplay,
                                                 @NotNull SqlDialect dialect,
                                                 char alreadyOpenQuote) {
        if (alreadyOpenQuote != 0 || schemaDisplay.indexOf('.') < 0) {
            return formatIdentifierForInsert(schemaDisplay, dialect, alreadyOpenQuote);
        }
        String[] parts = schemaDisplay.split("\\.");
        QuotePair qp = dialect.getPrimaryIdentifierQuote();
        StringBuilder sb = new StringBuilder(schemaDisplay.length() + 4);
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) {
                sb.append('.');
            }
            String part = parts[i];
            if (needsQuoting(part)) {
                sb.append(qp.getOpen()).append(part).append(qp.getClose());
            } else {
                sb.append(part);
            }
        }
        return sb.toString();
    }

    static @NotNull String formatIdentifierForInsert(@NotNull String ident,
                                                     @NotNull SqlDialect dialect,
                                                     char alreadyOpenQuote) {
        if (alreadyOpenQuote != 0) {
            // Opening quote is already in the document before prefix; closing quote handled by InsertHandler.
            return ident;
        }
        if (needsQuoting(ident)) {
            QuotePair qp = dialect.getPrimaryIdentifierQuote();
            return qp.getOpen() + ident + qp.getClose();
        }
        return ident;
    }

    private static boolean needsQuoting(@NotNull String ident) {
        for (int i = 0; i < ident.length(); i++) {
            char c = ident.charAt(i);
            if (!(Character.isLetterOrDigit(c) || c == '_' || c == '$')) {
                return true;
            }
        }
        return false;
    }

    static @NotNull InsertHandler<LookupElement> buildIdentifierInsertHandler(@NotNull SqlDialect dialect,
                                                                              char openQuote) {
        char closeQuote = switch (openQuote) {
            case '[' -> ']';
            case '`' -> '`';
            case '"' -> '"';
            default -> (char) 0;
        };
        return (InsertionContext context, LookupElement item) -> {
            if (closeQuote == 0) {
                return;
            }
            Document doc = context.getDocument();
            int tail = context.getTailOffset();
            CharSequence seq = doc.getCharsSequence();
            if (tail >= seq.length() || seq.charAt(tail) != closeQuote) {
                doc.insertString(tail, String.valueOf(closeQuote));
                context.getEditor().getCaretModel().moveToOffset(tail + 1);
            } else {
                context.getEditor().getCaretModel().moveToOffset(tail + 1);
            }
        };
    }

    static @NotNull InsertHandler<LookupElement> buildSchemaInsertHandler(char openQuote) {
        char closeQuote = switch (openQuote) {
            case '[' -> ']';
            case '`' -> '`';
            case '"' -> '"';
            default -> (char) 0;
        };
        return (InsertionContext context, LookupElement item) -> {
            Document doc = context.getDocument();
            int tail = context.getTailOffset();
            CharSequence seq = doc.getCharsSequence();
            int insertPos = tail;
            if (closeQuote != 0) {
                if (insertPos >= seq.length() || seq.charAt(insertPos) != closeQuote) {
                    doc.insertString(insertPos, String.valueOf(closeQuote));
                }
                insertPos++;
                seq = doc.getCharsSequence();
            }
            if (insertPos >= seq.length() || seq.charAt(insertPos) != '.') {
                doc.insertString(insertPos, ".");
            }
            context.getEditor().getCaretModel().moveToOffset(insertPos + 1);
            Project project = context.getProject();
            Editor editor = context.getEditor();
            if (!project.isDisposed() && !editor.isDisposed()) {
                AutoPopupController.getInstance(project).scheduleAutoPopup(editor);
            }
        };
    }

    private static @NotNull InsertHandler<LookupElement> buildFunctionInsertHandler() {
        return (InsertionContext context, LookupElement item) -> {
            Document doc = context.getDocument();
            int tail = context.getTailOffset();
            CharSequence seq = doc.getCharsSequence();
            if (tail < seq.length() && seq.charAt(tail) == '(') {
                context.getEditor().getCaretModel().moveToOffset(tail + 1);
                return;
            }
            doc.insertString(tail, "()");
            context.getEditor().getCaretModel().moveToOffset(tail + 1);
        };
    }

    private static @Nullable String truncateComment(@Nullable String comment) {
        if (comment == null) {
            return null;
        }
        String singleLine = comment.replace('\r', ' ').replace('\n', ' ').trim();
        if (singleLine.isEmpty()) {
            return null;
        }
        return singleLine.length() > MAX_COMMENT_TAIL_LEN
            ? singleLine.substring(0, MAX_COMMENT_TAIL_LEN - 3) + "..."
            : singleLine;
    }
}
