package com.baomidou.plugin.idea.mybatisx.sqlconvert.completion;

import com.baomidou.plugin.idea.mybatisx.datasource.model.DataSourceProviderMode;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.ProjectMapperDataSourceService;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.ProjectMapperDataSourceService.ResolvedBinding;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlDialect;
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
import com.intellij.codeInsight.completion.PrioritizedLookupElement;
import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.codeInsight.lookup.LookupElementBuilder;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiElement;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Provides in-editor table and column completion inside Mapper XML statement tags
 * using cached metadata from {@link SqlExecutionBridge} (supporting both
 * {@link DataSourceProviderMode#MYBATISX} standalone data sources and
 * {@link DataSourceProviderMode#DATAGRIP} in-memory DAS metadata without depending on
 * IDEA's built-in SQL injection or SQL Resolution Scopes).
 * <p>
 * Column suggestions prominently display:
 * <ul>
 *   <li>Column data type (e.g. {@code varchar(64)}, {@code decimal(10,2)}, {@code datetime})</li>
 *   <li>Nullability ({@code NOT NULL} / {@code NULL})</li>
 *   <li>Column comment (plus {@code [PK]} when marked as primary key)</li>
 * </ul>
 * Strictly non-blocking (reads cached metadata only; zero network I/O) and contains zero
 * {@code com.intellij.database.*} dependencies so Community Edition works cleanly.
 */
public final class MapperXmlTableColumnCompletionContributor extends CompletionContributor implements DumbAware {

    private static final int MAX_COMMENT_LEN = 64;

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
        ProjectMapperDataSourceService dsService = ProjectMapperDataSourceService.getInstance(project);
        if (dsService == null || !isEnabledForMode(dsService.getActiveProviderMode())) {
            return;
        }
        SqlExecutionBridge bridge = SqlExecutionBridge.getInstance(project);
        if (bridge == null) {
            return;
        }

        StatementContext stmtCtx = MapperXmlPsiSqlSupport.resolveStatementContext(
            position,
            parameters.getOffset(),
            parameters.getEditor()
        );
        if (stmtCtx == null) {
            return;
        }
        ResolvedBinding binding = dsService.resolveEffectiveBinding(stmtCtx.filePath(), stmtCtx.statementId());
        if (binding == null) {
            return;
        }

        NormalizedSql normalized = MapperXmlSqlContextHelper.normalize(
            stmtCtx.xmlBody(),
            stmtCtx.bodyCaretOffset(),
            stmtCtx.includeResolver()
        );
        if (!normalized.caretInSqlText()) {
            return;
        }

        SqlDialect dialect = dsService.resolveEffectiveDialect(stmtCtx.filePath(), stmtCtx.statementId());
        SqlCompletionContext ctx = SqlCompletionContextAnalyzer.analyze(
            normalized.sql(),
            normalized.caretOffset(),
            dialect
        );
        if (ctx.isSuppressed()) {
            return;
        }

        String dsId = binding.dataSourceId();
        String defaultSchema = binding.normalizedSchemaKey();
        CompletionResultSet rs = result.withPrefixMatcher(ctx.prefix()).caseInsensitive();
        Set<String> emitted = new LinkedHashSet<>();

        switch (ctx.kind()) {
            case QUALIFIED_TABLE -> {
                String schema = ctx.effectiveSchemaQualifier();
                if (schema != null) {
                    addTables(rs, emitted, bridge, dsId, schema, defaultSchema, true, 120.0);
                }
            }
            case QUALIFIED_COLUMN -> handleQualifiedColumn(rs, emitted, bridge, dsId, defaultSchema, ctx);
            case TABLE_OR_SCHEMA -> {
                addTables(rs, emitted, bridge, dsId, defaultSchema, defaultSchema, false, 110.0);
                addSchemas(rs, emitted, bridge, dsId, 80.0);
            }
            case INSERT_COLUMNS -> {
                if (ctx.targetTable() != null) {
                    String schema = findSchemaForTable(ctx.tableRefs(), ctx.targetTable());
                    addColumns(rs, emitted, bridge, dsId, schema != null ? schema : defaultSchema, ctx.targetTable(), null, 120.0);
                }
            }
            case KEYWORD_ONLY -> {
                if ("INTO".equals(ctx.previousKeyword())) {
                    addTables(rs, emitted, bridge, dsId, defaultSchema, defaultSchema, false, 95.0);
                }
            }
            case AFTER_VALUE_OR_COLUMN -> addReferencedColumns(rs, emitted, bridge, dsId, defaultSchema, ctx, 60.0);
            case COLUMN_OR_EXPR -> {
                addReferencedColumns(rs, emitted, bridge, dsId, defaultSchema, ctx, 100.0);
                double tblPriority = ctx.tableRefs().isEmpty() && ctx.cteDefs().isEmpty() ? 45.0 : 28.0;
                addTables(rs, emitted, bridge, dsId, defaultSchema, defaultSchema, false, tblPriority);
            }
            default -> {
            }
        }
    }

    public static boolean isEnabledForMode(@Nullable DataSourceProviderMode mode) {
        return mode == DataSourceProviderMode.MYBATISX || mode == DataSourceProviderMode.DATAGRIP;
    }

    private static void handleQualifiedColumn(@NotNull CompletionResultSet rs,
                                              @NotNull Set<String> emitted,
                                              @NotNull SqlExecutionBridge bridge,
                                              @NotNull String dsId,
                                              @Nullable String defaultSchema,
                                              @NotNull SqlCompletionContext ctx) {
        String qualifier = ctx.qualifier();
        if (qualifier == null || qualifier.isBlank()) {
            return;
        }
        String secondQualifier = ctx.secondQualifier();

        if (secondQualifier == null) {
            for (CteDef cte : ctx.cteDefs()) {
                if (cte.matchesName(qualifier)) {
                    addCteColumns(rs, emitted, cte, 120.0);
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
                    addCteColumns(rs, emitted, cte, 120.0);
                    continue;
                }
                String effectiveSchema = ref.schemaQualifier() != null ? ref.schemaQualifier() : defaultSchema;
                addColumns(rs, emitted, bridge, dsId, effectiveSchema, ref.tableName(), null, 120.0);
            }
            return;
        }

        if (secondQualifier != null) {
            addColumns(rs, emitted, bridge, dsId, secondQualifier, qualifier, null, 118.0);
            return;
        }

        for (SchemaDescriptor schema : bridge.listSchemas(dsId)) {
            if (schema.key().equalsIgnoreCase(qualifier) || schema.displayName().equalsIgnoreCase(qualifier)) {
                addTables(rs, emitted, bridge, dsId, schema.key(), defaultSchema, true, 118.0);
                return;
            }
        }

        addColumns(rs, emitted, bridge, dsId, defaultSchema, qualifier, null, 110.0);
    }

    private static void addReferencedColumns(@NotNull CompletionResultSet rs,
                                             @NotNull Set<String> emitted,
                                             @NotNull SqlExecutionBridge bridge,
                                             @NotNull String dsId,
                                             @Nullable String defaultSchema,
                                             @NotNull SqlCompletionContext ctx,
                                             double colPriority) {
        boolean multipleSources = ctx.tableRefs().size() > 1;
        for (TableRef ref : ctx.tableRefs()) {
            CteDef cte = findCte(ctx.cteDefs(), ref.tableName());
            if (cte != null) {
                addCteColumns(rs, emitted, cte, colPriority);
                continue;
            }
            String effectiveSchema = ref.schemaQualifier() != null ? ref.schemaQualifier() : defaultSchema;
            String sourceLabel = multipleSources ? ref.displayQualifier() : null;
            addColumns(rs, emitted, bridge, dsId, effectiveSchema, ref.tableName(), sourceLabel, colPriority);
        }
    }

    private static void addTables(@NotNull CompletionResultSet rs,
                                  @NotNull Set<String> emitted,
                                  @NotNull SqlExecutionBridge bridge,
                                  @NotNull String dsId,
                                  @Nullable String targetSchema,
                                  @Nullable String defaultSchema,
                                  boolean fromExplicitSchema,
                                  double priority) {
        List<TableDescriptor> tables = bridge.listTables(dsId, targetSchema);
        for (TableDescriptor table : tables) {
            String key = "T:" + table.name().toLowerCase(Locale.ROOT) + ":"
                + (table.schemaName() == null ? "" : table.schemaName().toLowerCase(Locale.ROOT));
            if (!emitted.add(key)) {
                continue;
            }
            LookupElementBuilder builder = LookupElementBuilder.create(table.name())
                .withPresentableText(table.name())
                .withIcon(AllIcons.Nodes.DataTables);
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
                                   double priority) {
        for (SchemaDescriptor schema : bridge.listSchemas(dsId)) {
            String name = schema.displayName();
            if (name.isBlank()) {
                continue;
            }
            String key = "S:" + name.toLowerCase(Locale.ROOT);
            if (!emitted.add(key)) {
                continue;
            }
            LookupElementBuilder builder = LookupElementBuilder.create(name)
                .withPresentableText(name)
                .withIcon(schema.icon() != null ? schema.icon() : AllIcons.Nodes.DataSchema)
                .withTypeText("schema", true);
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
                                   double priority) {
        List<ColumnDescriptor> columns = bridge.listColumns(dsId, schemaKey, tableName);
        for (ColumnDescriptor col : columns) {
            String key = "C:" + col.name().toLowerCase(Locale.ROOT) + ":"
                + (sourceLabel == null ? "" : sourceLabel.toLowerCase(Locale.ROOT));
            if (!emitted.add(key)) {
                continue;
            }
            LookupElement element = buildColumnLookupElement(col, sourceLabel, priority);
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
                                      double priority) {
        for (String col : cte.columns()) {
            String key = "C:" + col.toLowerCase(Locale.ROOT) + ":" + cte.name().toLowerCase(Locale.ROOT);
            if (!emitted.add(key)) {
                continue;
            }
            LookupElementBuilder builder = LookupElementBuilder.create(col)
                .withPresentableText(col)
                .withIcon(AllIcons.Nodes.DataColumn)
                .withTailText(" (" + cte.name() + ")", true)
                .withTypeText("派生列", true);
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
