package com.baomidou.plugin.idea.mybatisx.sqlconvert.completion;

import com.baomidou.plugin.idea.mybatisx.datasource.model.DataSourceProviderMode;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.ProjectMapperDataSourceService;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.ProjectMapperDataSourceService.ResolvedBinding;
import com.baomidou.plugin.idea.mybatisx.format.config.CaseOption;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlDialect;
import com.baomidou.plugin.idea.mybatisx.highlight.MyBatisXSqlLanguage;
import com.baomidou.plugin.idea.mybatisx.highlight.SqlLanguageResolver;
import com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings;
import com.baomidou.plugin.idea.mybatisx.setting.SqlFormatterSettingsState;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.MapperAnnotationSqlSupport.AnnotationSqlStatement;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.MapperXmlPsiSqlSupport.StatementContext;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.MapperXmlSqlContextHelper.NormalizedSql;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.SqlCompletionContext.CteDef;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.SqlCompletionContext.TableRef;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.ColumnDescriptor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.SchemaDescriptor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.TableDescriptor;
import com.intellij.codeInsight.completion.CompletionContributor;
import com.intellij.codeInsight.completion.CompletionParameters;
import com.intellij.codeInsight.completion.CompletionResultSet;
import com.intellij.codeInsight.completion.CompletionType;
import com.intellij.codeInsight.completion.InsertHandler;
import com.intellij.codeInsight.completion.PrioritizedLookupElement;
import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.codeInsight.lookup.LookupElementBuilder;
import com.intellij.icons.AllIcons;
import com.intellij.lang.Language;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Provides in-editor table, view, schema, column, alias, CTE/derived-column, and low-priority
 * dialect SQL keyword/function completion inside both Mapper XML statement tags and Java/Kotlin
 * MyBatis SQL annotations ({@code @Select}, {@code @Insert}, {@code @Update}, {@code @Delete},
 * including {@code <script>} blocks) using cached metadata from {@link SqlExecutionBridge}
 * (supporting both {@link DataSourceProviderMode#MYBATISX} and {@link DataSourceProviderMode#DATAGRIP}).
 * <p>
 * Column suggestions prominently display:
 * <ul>
 *   <li>Column data type (e.g. {@code varchar(64)}, {@code decimal(10,2)}, {@code datetime})</li>
 *   <li>Nullability ({@code NOT NULL} / {@code NULL})</li>
 *   <li>Column comment (plus {@code [PK]} when marked as primary key)</li>
 * </ul>
 * Strictly non-blocking (reads cached metadata only; zero network I/O) and contains zero
 * {@code com.intellij.database.*} or {@code org.jetbrains.kotlin.*} dependencies.
 */
public final class MapperXmlTableColumnCompletionContributor extends CompletionContributor implements DumbAware {

    private static final int MAX_COMMENT_LEN = 64;
    /** Lower than default grouping (0) so tables, columns, and MyBatis dynamic tag snippets always outrank SQL keywords/functions even on exact short matches (e.g. {@code for} -> {@code foreach} vs {@code FOR}). */
    private static final int KEYWORD_GROUPING = -1;

    private record ResolvedSqlInput(
        @Nullable String filePath,
        @Nullable String statementId,
        @NotNull NormalizedSql normalized
    ) {
    }

    @Override
    public void fillCompletionVariants(@NotNull CompletionParameters parameters,
                                       @NotNull CompletionResultSet result) {
        if (parameters.getCompletionType() != CompletionType.BASIC) {
            return;
        }
        PsiElement position = parameters.getOriginalPosition();
        if (position == null) {
            position = parameters.getPosition();
        }
        Project project = position.getProject();
        if (project.isDisposed()) {
            return;
        }

        ResolvedSqlInput input = resolveSqlInput(position, parameters);
        if (input == null || !input.normalized().caretInSqlText()) {
            return;
        }

        ProjectMapperDataSourceService dsService = ProjectMapperDataSourceService.getInstance(project);
        SqlExecutionBridge bridge = SqlExecutionBridge.getInstance(project);
        ResolvedBinding binding = (dsService != null && bridge != null && isEnabledForMode(dsService.getActiveProviderMode()))
            ? dsService.resolveEffectiveBinding(input.filePath(), input.statementId())
            : null;
        boolean emitKeywords = shouldEmitDialectKeywords(parameters.getOriginalFile());
        if (binding == null && !emitKeywords) {
            return;
        }

        SqlDialect dialect = dsService != null
            ? dsService.resolveEffectiveDialect(input.filePath(), input.statementId())
            : SqlLanguageResolver.resolveGlobalDialect();
        SqlCompletionContext ctx = SqlCompletionContextAnalyzer.analyze(
            input.normalized().sql(),
            input.normalized().caretOffset(),
            dialect
        );
        if (ctx.isSuppressed()) {
            return;
        }

        String dsId = binding != null ? binding.dataSourceId() : null;
        String defaultSchema = binding != null ? binding.normalizedSchemaKey() : null;
        CaseOption kwCase = resolveKeywordCase();
        CompletionResultSet rs = result.withPrefixMatcher(ctx.prefix()).caseInsensitive();
        Set<String> emitted = new LinkedHashSet<>();

        switch (ctx.kind()) {
            case STATEMENT_START -> {
                if (emitKeywords) {
                    SqlPreviewCompletionContributor.addKeywordList(
                        rs, emitted, SqlPreviewCompletionContributor.EXTRA_STATEMENT_STARTERS, kwCase, 45.0, KEYWORD_GROUPING
                    );
                    SqlPreviewCompletionContributor.addDialectKeywords(rs, emitted, dialect, kwCase, 20.0, KEYWORD_GROUPING);
                    SqlPreviewCompletionContributor.addDialectFunctions(rs, emitted, dialect, kwCase, 15.0, KEYWORD_GROUPING);
                }
                if (dsId != null) {
                    addSchemas(rs, emitted, bridge, dsId, dialect, ctx, 30.0);
                }
            }
            case QUALIFIED_TABLE -> {
                String schema = ctx.effectiveSchemaQualifier();
                if (dsId != null && schema != null) {
                    addTables(rs, emitted, bridge, dsId, schema, defaultSchema, true, dialect, ctx, 120.0);
                }
            }
            case QUALIFIED_COLUMN -> handleQualifiedColumn(rs, emitted, bridge, dsId, defaultSchema, dialect, ctx);
            case TABLE_OR_SCHEMA -> {
                if (dsId != null) {
                    addTables(rs, emitted, bridge, dsId, defaultSchema, defaultSchema, false, dialect, ctx, 110.0);
                }
                addCteNames(rs, emitted, ctx, dialect, 105.0);
                if (dsId != null) {
                    addSchemas(rs, emitted, bridge, dsId, dialect, ctx, 80.0);
                }
                if (emitKeywords) {
                    SqlPreviewCompletionContributor.addDialectKeywords(rs, emitted, dialect, kwCase, 20.0, KEYWORD_GROUPING);
                }
            }
            case INSERT_COLUMNS -> {
                if (dsId != null && ctx.targetTable() != null) {
                    String schema = findSchemaForTable(ctx.tableRefs(), ctx.targetTable());
                    addColumns(
                        rs, emitted, bridge, dsId,
                        schema != null ? schema : defaultSchema,
                        ctx.targetTable(), null, dialect, ctx, 120.0
                    );
                }
                if (emitKeywords) {
                    SqlPreviewCompletionContributor.addDialectKeywords(rs, emitted, dialect, kwCase, 20.0, KEYWORD_GROUPING);
                }
            }
            case DATA_TYPE -> {
                if (emitKeywords) {
                    SqlPreviewCompletionContributor.addDialectDataTypes(rs, emitted, dialect, kwCase, 45.0, KEYWORD_GROUPING);
                    SqlPreviewCompletionContributor.addDialectKeywords(rs, emitted, dialect, kwCase, 15.0, KEYWORD_GROUPING);
                }
            }
            case KEYWORD_ONLY -> {
                if (dsId != null && "INTO".equals(ctx.previousKeyword())) {
                    addTables(rs, emitted, bridge, dsId, defaultSchema, defaultSchema, false, dialect, ctx, 95.0);
                }
                if (emitKeywords) {
                    List<String> followers = SqlPreviewCompletionContributor.resolveFollowerKeywords(ctx.previousKeyword(), dialect);
                    SqlPreviewCompletionContributor.addKeywordList(rs, emitted, followers, kwCase, 45.0, KEYWORD_GROUPING);
                    SqlPreviewCompletionContributor.addDialectKeywords(rs, emitted, dialect, kwCase, 15.0, KEYWORD_GROUPING);
                }
            }
            case AFTER_TABLE_REF -> {
                if (emitKeywords) {
                    SqlPreviewCompletionContributor.addKeywordList(
                        rs, emitted, SqlPreviewCompletionContributor.AFTER_TABLE_KEYWORDS, kwCase, 40.0, KEYWORD_GROUPING
                    );
                    if ("FROM".equals(ctx.previousKeyword()) || "JOIN".equals(ctx.previousKeyword())) {
                        SqlPreviewCompletionContributor.addKeywordList(rs, emitted, List.of("AS"), kwCase, 41.0, KEYWORD_GROUPING);
                    }
                    SqlPreviewCompletionContributor.addDialectKeywords(rs, emitted, dialect, kwCase, 14.0, KEYWORD_GROUPING);
                }
            }
            case AFTER_ORDER_BY_ITEM -> {
                if (emitKeywords) {
                    SqlPreviewCompletionContributor.addKeywordList(
                        rs, emitted, SqlPreviewCompletionContributor.AFTER_ORDER_BY_KEYWORDS, kwCase, 45.0, KEYWORD_GROUPING
                    );
                    SqlPreviewCompletionContributor.addDialectKeywords(rs, emitted, dialect, kwCase, 14.0, KEYWORD_GROUPING);
                }
            }
            case AFTER_VALUE_OR_COLUMN -> {
                addReferencedColumns(rs, emitted, bridge, dsId, defaultSchema, dialect, ctx, 60.0);
                if (emitKeywords) {
                    SqlPreviewCompletionContributor.addKeywordList(
                        rs, emitted, SqlPreviewCompletionContributor.AFTER_VALUE_KEYWORDS, kwCase, 45.0, KEYWORD_GROUPING
                    );
                    SqlPreviewCompletionContributor.addDialectKeywords(rs, emitted, dialect, kwCase, 14.0, KEYWORD_GROUPING);
                }
            }
            case COLUMN_OR_EXPR -> {
                addReferencedColumns(rs, emitted, bridge, dsId, defaultSchema, dialect, ctx, 100.0);
                addTableAliases(rs, emitted, ctx, dialect, 90.0);
                if (dsId != null) {
                    double tblPriority = ctx.tableRefs().isEmpty() && ctx.cteDefs().isEmpty() ? 45.0 : 28.0;
                    addTables(rs, emitted, bridge, dsId, defaultSchema, defaultSchema, false, dialect, ctx, tblPriority);
                }
                if (emitKeywords) {
                    SqlPreviewCompletionContributor.addDialectFunctions(rs, emitted, dialect, kwCase, 18.0, KEYWORD_GROUPING);
                    SqlPreviewCompletionContributor.addDialectKeywords(rs, emitted, dialect, kwCase, 14.0, KEYWORD_GROUPING);
                }
            }
            default -> {
            }
        }
    }

    private static @Nullable ResolvedSqlInput resolveSqlInput(@NotNull PsiElement position,
                                                              @NotNull CompletionParameters parameters) {
        StatementContext xmlCtx = MapperXmlPsiSqlSupport.resolveStatementContext(
            position,
            parameters.getOffset(),
            parameters.getEditor()
        );
        if (xmlCtx != null) {
            NormalizedSql normalized = MapperXmlSqlContextHelper.normalize(
                xmlCtx.xmlBody(),
                xmlCtx.bodyCaretOffset(),
                xmlCtx.includeResolver()
            );
            return new ResolvedSqlInput(xmlCtx.filePath(), xmlCtx.statementId(), normalized);
        }

        AnnotationSqlStatement annCtx = MapperAnnotationSqlSupport.resolveStatementContext(
            position,
            parameters.getOffset(),
            parameters.getEditor()
        );
        if (annCtx != null) {
            NormalizedSql normalized = annCtx.scriptXml()
                ? MapperXmlSqlContextHelper.normalize(annCtx.sqlOrXmlBody(), annCtx.bodyCaretOffset(), null)
                : new NormalizedSql(annCtx.sqlOrXmlBody(), annCtx.bodyCaretOffset(), true);
            return new ResolvedSqlInput(annCtx.filePath(), annCtx.statementId(), normalized);
        }
        return null;
    }

    public static boolean isEnabledForMode(@Nullable DataSourceProviderMode mode) {
        return mode == DataSourceProviderMode.MYBATISX || mode == DataSourceProviderMode.DATAGRIP;
    }

    private static boolean shouldEmitDialectKeywords(@Nullable PsiFile originalFile) {
        if (originalFile == null) {
            return true;
        }
        Language lang = originalFile.getLanguage();
        if (lang.isKindOf(MyBatisXSqlLanguage.INSTANCE)) {
            return true;
        }
        Language externalSql = Language.findLanguageByID("SQL");
        return externalSql == null || !lang.isKindOf(externalSql);
    }

    private static @NotNull CaseOption resolveKeywordCase() {
        if (ApplicationManager.getApplication() == null) {
            return CaseOption.UPPER;
        }
        try {
            SqlFormatterSettingsState fmt = MybatisXSettings.getInstance().getSqlFormatter();
            if (fmt != null && "LOWER".equalsIgnoreCase(fmt.getKeywordCase())) {
                return CaseOption.LOWER;
            }
        } catch (RuntimeException ignored) {
        }
        return CaseOption.UPPER;
    }

    private static void handleQualifiedColumn(@NotNull CompletionResultSet rs,
                                              @NotNull Set<String> emitted,
                                              @Nullable SqlExecutionBridge bridge,
                                              @Nullable String dsId,
                                              @Nullable String defaultSchema,
                                              @NotNull SqlDialect dialect,
                                              @NotNull SqlCompletionContext ctx) {
        String qualifier = ctx.qualifier();
        if (qualifier == null || qualifier.isBlank()) {
            return;
        }
        String secondQualifier = ctx.secondQualifier();

        if (secondQualifier == null) {
            for (CteDef cte : ctx.cteDefs()) {
                if (cte.matchesName(qualifier)) {
                    addCteColumns(rs, emitted, cte, dialect, ctx, 120.0);
                    return;
                }
            }
        }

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
                    continue;
                }
                if (dsId != null && bridge != null) {
                    String effectiveSchema = ref.schemaQualifier() != null ? ref.schemaQualifier() : defaultSchema;
                    addColumns(rs, emitted, bridge, dsId, effectiveSchema, ref.tableName(), null, dialect, ctx, 120.0);
                }
            }
            return;
        }

        if (dsId == null || bridge == null) {
            return;
        }

        if (secondQualifier != null) {
            addColumns(rs, emitted, bridge, dsId, secondQualifier, qualifier, null, dialect, ctx, 118.0);
            return;
        }

        for (SchemaDescriptor schema : bridge.listSchemas(dsId)) {
            if (schema.key().equalsIgnoreCase(qualifier) || schema.displayName().equalsIgnoreCase(qualifier)) {
                addTables(rs, emitted, bridge, dsId, schema.key(), defaultSchema, true, dialect, ctx, 118.0);
                return;
            }
        }

        addColumns(rs, emitted, bridge, dsId, defaultSchema, qualifier, null, dialect, ctx, 110.0);
    }

    private static void addReferencedColumns(@NotNull CompletionResultSet rs,
                                             @NotNull Set<String> emitted,
                                             @Nullable SqlExecutionBridge bridge,
                                             @Nullable String dsId,
                                             @Nullable String defaultSchema,
                                             @NotNull SqlDialect dialect,
                                             @NotNull SqlCompletionContext ctx,
                                             double colPriority) {
        boolean multipleSources = ctx.tableRefs().size() > 1;
        for (TableRef ref : ctx.tableRefs()) {
            CteDef cte = findCte(ctx.cteDefs(), ref.tableName());
            if (cte != null) {
                addCteColumns(rs, emitted, cte, dialect, ctx, colPriority);
                continue;
            }
            if (dsId == null || bridge == null) {
                continue;
            }
            String effectiveSchema = ref.schemaQualifier() != null ? ref.schemaQualifier() : defaultSchema;
            String sourceLabel = multipleSources ? ref.displayQualifier() : null;
            addColumns(rs, emitted, bridge, dsId, effectiveSchema, ref.tableName(), sourceLabel, dialect, ctx, colPriority);
        }
    }

    private static void addTableAliases(@NotNull CompletionResultSet rs,
                                        @NotNull Set<String> emitted,
                                        @NotNull SqlCompletionContext ctx,
                                        @NotNull SqlDialect dialect,
                                        double priority) {
        InsertHandler<LookupElement> handler = SqlPreviewCompletionContributor.buildIdentifierInsertHandler(dialect, ctx.quoteChar());
        for (TableRef ref : ctx.tableRefs()) {
            if (ref.alias() == null || ref.alias().isBlank()) {
                continue;
            }
            String key = "A:" + ref.alias().toLowerCase(Locale.ROOT);
            if (!emitted.add(key)) {
                continue;
            }
            String insert = SqlPreviewCompletionContributor.formatIdentifierForInsert(ref.alias(), dialect, ctx.quoteChar());
            LookupElementBuilder builder = LookupElementBuilder.create(insert)
                .withPresentableText(ref.alias())
                .withIcon(AllIcons.Nodes.Variable)
                .withTailText("  " + ref.tableName(), true)
                .withTypeText("alias", true)
                .withInsertHandler(handler);
            rs.addElement(PrioritizedLookupElement.withPriority(builder, priority));
        }
        for (CteDef cte : ctx.cteDefs()) {
            String key = "A:" + cte.name().toLowerCase(Locale.ROOT);
            if (!emitted.add(key)) {
                continue;
            }
            String insert = SqlPreviewCompletionContributor.formatIdentifierForInsert(cte.name(), dialect, ctx.quoteChar());
            LookupElementBuilder builder = LookupElementBuilder.create(insert)
                .withPresentableText(cte.name())
                .withIcon(AllIcons.Nodes.DataTables)
                .withTypeText("CTE", true)
                .withInsertHandler(handler);
            rs.addElement(PrioritizedLookupElement.withPriority(builder, priority - 2.0));
        }
    }

    private static void addCteNames(@NotNull CompletionResultSet rs,
                                    @NotNull Set<String> emitted,
                                    @NotNull SqlCompletionContext ctx,
                                    @NotNull SqlDialect dialect,
                                    double priority) {
        InsertHandler<LookupElement> handler = SqlPreviewCompletionContributor.buildIdentifierInsertHandler(dialect, ctx.quoteChar());
        for (CteDef cte : ctx.cteDefs()) {
            String key = "T:" + cte.name().toLowerCase(Locale.ROOT) + ":";
            if (!emitted.add(key)) {
                continue;
            }
            String insert = SqlPreviewCompletionContributor.formatIdentifierForInsert(cte.name(), dialect, ctx.quoteChar());
            LookupElementBuilder builder = LookupElementBuilder.create(insert)
                .withPresentableText(cte.name())
                .withIcon(AllIcons.Nodes.DataTables)
                .withTypeText("CTE", true)
                .withInsertHandler(handler);
            rs.addElement(PrioritizedLookupElement.withPriority(builder, priority));
        }
    }

    private static void addTables(@NotNull CompletionResultSet rs,
                                  @NotNull Set<String> emitted,
                                  @NotNull SqlExecutionBridge bridge,
                                  @NotNull String dsId,
                                  @Nullable String targetSchema,
                                  @Nullable String defaultSchema,
                                  boolean fromExplicitSchema,
                                  @NotNull SqlDialect dialect,
                                  @NotNull SqlCompletionContext ctx,
                                  double priority) {
        InsertHandler<LookupElement> handler = SqlPreviewCompletionContributor.buildIdentifierInsertHandler(dialect, ctx.quoteChar());
        List<TableDescriptor> tables = bridge.listTables(dsId, targetSchema);
        for (TableDescriptor table : tables) {
            String key = "T:" + table.name().toLowerCase(Locale.ROOT) + ":"
                + (table.schemaName() == null ? "" : table.schemaName().toLowerCase(Locale.ROOT));
            if (!emitted.add(key)) {
                continue;
            }
            String insert = SqlPreviewCompletionContributor.formatIdentifierForInsert(table.name(), dialect, ctx.quoteChar());
            LookupElementBuilder builder = LookupElementBuilder.create(insert)
                .withPresentableText(table.name())
                .withIcon(AllIcons.Nodes.DataTables)
                .withInsertHandler(handler);
            String comment = truncateComment(table.comment());
            if (comment != null) {
                builder = builder.withTailText("  " + comment, true);
            }
            String typeText = table.isView()
                ? "view"
                : (!fromExplicitSchema && table.schemaName() != null && !table.schemaName().equalsIgnoreCase(defaultSchema)
                    ? table.schemaName()
                    : "table");
            builder = builder.withTypeText(typeText, true);
            rs.addElement(PrioritizedLookupElement.withPriority(builder, table.isView() ? priority - 1.0 : priority));
        }
    }

    private static void addSchemas(@NotNull CompletionResultSet rs,
                                   @NotNull Set<String> emitted,
                                   @NotNull SqlExecutionBridge bridge,
                                   @NotNull String dsId,
                                   @NotNull SqlDialect dialect,
                                   @NotNull SqlCompletionContext ctx,
                                   double priority) {
        InsertHandler<LookupElement> handler = SqlPreviewCompletionContributor.buildSchemaInsertHandler(ctx.quoteChar());
        for (SchemaDescriptor schema : bridge.listSchemas(dsId)) {
            String name = schema.displayName();
            if (name.isBlank()) {
                continue;
            }
            String key = "S:" + name.toLowerCase(Locale.ROOT);
            if (!emitted.add(key)) {
                continue;
            }
            String insert = SqlPreviewCompletionContributor.formatSchemaForInsert(name, dialect, ctx.quoteChar());
            LookupElementBuilder builder = LookupElementBuilder.create(insert)
                .withPresentableText(name)
                .withIcon(schema.icon() != null ? schema.icon() : AllIcons.Nodes.DataSchema)
                .withTypeText("schema", true)
                .withInsertHandler(handler);
            rs.addElement(PrioritizedLookupElement.withPriority(builder, priority));
        }
    }

    private static void addColumns(@NotNull CompletionResultSet rs,
                                   @NotNull Set<String> emitted,
                                   @NotNull SqlExecutionBridge bridge,
                                   @NotNull String dsId,
                                   @Nullable String schemaKey,
                                   @NotNull String tableName,
                                   @Nullable String sourceLabel,
                                   @NotNull SqlDialect dialect,
                                   @NotNull SqlCompletionContext ctx,
                                   double priority) {
        InsertHandler<LookupElement> handler = SqlPreviewCompletionContributor.buildIdentifierInsertHandler(dialect, ctx.quoteChar());
        List<ColumnDescriptor> columns = bridge.listColumns(dsId, schemaKey, tableName);
        for (ColumnDescriptor col : columns) {
            String key = "C:" + col.name().toLowerCase(Locale.ROOT) + ":"
                + (sourceLabel == null ? "" : sourceLabel.toLowerCase(Locale.ROOT));
            if (!emitted.add(key)) {
                continue;
            }
            LookupElement element = buildColumnLookupElement(col, sourceLabel, dialect, ctx.quoteChar(), handler, priority);
            rs.addElement(element);
        }
    }

    public static @NotNull LookupElement buildColumnLookupElement(@NotNull ColumnDescriptor col,
                                                                  @Nullable String sourceLabel,
                                                                  double priority) {
        LookupElementBuilder builder = LookupElementBuilder.create(col.name())
            .withPresentableText(col.name())
            .withIcon(AllIcons.Nodes.DataColumn);

        String tailText = formatColumnTailText(col, sourceLabel);
        if (!tailText.isEmpty()) {
            builder = builder.withTailText(tailText, true);
        }
        builder = builder.withTypeText(formatColumnTypeAndNullability(col), true);

        double itemPriority = col.primaryKey() ? priority + 1.0 : priority;
        return PrioritizedLookupElement.withPriority(builder, itemPriority);
    }

    private static @NotNull LookupElement buildColumnLookupElement(@NotNull ColumnDescriptor col,
                                                                   @Nullable String sourceLabel,
                                                                   @NotNull SqlDialect dialect,
                                                                   char openQuote,
                                                                   @NotNull InsertHandler<LookupElement> handler,
                                                                   double priority) {
        String insert = SqlPreviewCompletionContributor.formatIdentifierForInsert(col.name(), dialect, openQuote);
        LookupElementBuilder builder = LookupElementBuilder.create(insert)
            .withPresentableText(col.name())
            .withIcon(AllIcons.Nodes.DataColumn)
            .withInsertHandler(handler);

        String tailText = formatColumnTailText(col, sourceLabel);
        if (!tailText.isEmpty()) {
            builder = builder.withTailText(tailText, true);
        }
        builder = builder.withTypeText(formatColumnTypeAndNullability(col), true);

        double itemPriority = col.primaryKey() ? priority + 1.0 : priority;
        return PrioritizedLookupElement.withPriority(builder, itemPriority);
    }

    public static @NotNull String formatColumnTailText(@NotNull ColumnDescriptor col, @Nullable String sourceLabel) {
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
        return tail.toString();
    }

    public static @NotNull String formatColumnTypeAndNullability(@NotNull ColumnDescriptor col) {
        String nullability = col.nullable() ? "NULL" : "NOT NULL";
        String type = col.dataType().trim();
        if (type.isEmpty()) {
            return nullability;
        }
        return type.toLowerCase(Locale.ROOT) + " · " + nullability;
    }

    private static void addCteColumns(@NotNull CompletionResultSet rs,
                                      @NotNull Set<String> emitted,
                                      @NotNull CteDef cte,
                                      @NotNull SqlDialect dialect,
                                      @NotNull SqlCompletionContext ctx,
                                      double priority) {
        InsertHandler<LookupElement> handler = SqlPreviewCompletionContributor.buildIdentifierInsertHandler(dialect, ctx.quoteChar());
        for (String col : cte.columns()) {
            String key = "C:" + col.toLowerCase(Locale.ROOT) + ":" + cte.name().toLowerCase(Locale.ROOT);
            if (!emitted.add(key)) {
                continue;
            }
            String insert = SqlPreviewCompletionContributor.formatIdentifierForInsert(col, dialect, ctx.quoteChar());
            LookupElementBuilder builder = LookupElementBuilder.create(insert)
                .withPresentableText(col)
                .withIcon(AllIcons.Nodes.DataColumn)
                .withTailText(" (" + cte.name() + ")", true)
                .withTypeText("派生列", true)
                .withInsertHandler(handler);
            rs.addElement(PrioritizedLookupElement.withPriority(builder, priority));
        }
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

    private static @Nullable String truncateComment(@Nullable String comment) {
        if (comment == null) {
            return null;
        }
        String singleLine = comment.replace('\r', ' ').replace('\n', ' ').trim();
        if (singleLine.isEmpty()) {
            return null;
        }
        return singleLine.length() > MAX_COMMENT_LEN
            ? singleLine.substring(0, MAX_COMMENT_LEN - 3) + "..."
            : singleLine;
    }
}
