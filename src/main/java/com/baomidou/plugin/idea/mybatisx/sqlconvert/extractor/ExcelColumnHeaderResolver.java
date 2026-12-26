package com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.ColumnCommentLookupResult;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.TableColumnLookup;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.SqlColumnOriginResolver.ColumnOrigin;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.SqlColumnOriginResolver.JdbcColumnSignal;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.SqlColumnOriginResolver.TableRef;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Resolves Excel header labels when {@code COLUMN_COMMENT} header mode is enabled:
 * <ol>
 *   <li>Traces every non-computed result column back to its physical {@code (schema, table, column)}
 *       via {@link SqlColumnOriginResolver}.</li>
 *   <li>Queries column comments via multi-strategy {@link CommentLookupProvider}.</li>
 *   <li>Replaces non-computed column headers with their resolved database comments while keeping
 *       original labels for computed expressions or individually uncommented columns.</li>
 *   <li>Flags {@link HeaderResolutionResult#commentUnavailable()} when non-computed columns exist
 *       yet zero comments could be retrieved (e.g., insufficient datasource permissions).</li>
 * </ol>
 * <p>
 * IMPORTANT: Pure Java with ZERO {@code com.intellij.database.*} imports.
 */
public final class ExcelColumnHeaderResolver {

    private ExcelColumnHeaderResolver() {
    }

    @FunctionalInterface
    public interface CommentLookupProvider {
        @NotNull ColumnCommentLookupResult fetch(@NotNull Collection<TableColumnLookup> tables);
    }

    public record HeaderResolutionResult(
        @NotNull List<String> resolvedHeadersByFullColumnIndex,
        @NotNull Map<Integer, String> headerByColumnIndex,
        int nonComputedCount,
        int resolvedCommentCount,
        boolean commentUnavailable,
        boolean permissionDenied
    ) {
        /**
         * Returns a copy of {@code data} with its column header names replaced by the resolved comments.
         */
        public @NotNull ResultSelectionData applyTo(@NotNull ResultSelectionData data) {
            if (resolvedCommentCount <= 0) {
                return data;
            }
            List<ResultColumnMeta> srcCols = data.getColumns();
            List<ResultColumnMeta> renamed = new ArrayList<>(srcCols.size());
            for (int i = 0; i < srcCols.size(); i++) {
                ResultColumnMeta col = srcCols.get(i);
                String mapped = headerByColumnIndex.get(col.columnIndex());
                if (mapped == null && col.columnIndex() >= 0 && col.columnIndex() < resolvedHeadersByFullColumnIndex.size()) {
                    mapped = resolvedHeadersByFullColumnIndex.get(col.columnIndex());
                }
                if (mapped != null && !mapped.isBlank()) {
                    renamed.add(col.withName(mapped));
                } else {
                    renamed.add(col);
                }
            }
            return new ResultSelectionData(
                renamed,
                data.getRows(),
                extractMask(data),
                data.getTableName(),
                data.getSchemaName(),
                data.getDialectId(),
                data.isTransposed(),
                data.isSkipComputed(),
                data.isSkipGenerated(),
                data.getTableKeys()
            );
        }

        private static boolean @Nullable [][] extractMask(@NotNull ResultSelectionData data) {
            int rCount = data.getRowCount();
            int cCount = data.getColumnCount();
            boolean allSelected = true;
            boolean[][] mask = new boolean[rCount][cCount];
            for (int r = 0; r < rCount; r++) {
                for (int c = 0; c < cCount; c++) {
                    boolean sel = data.isCellSelected(r, c);
                    mask[r][c] = sel;
                    if (!sel) {
                        allSelected = false;
                    }
                }
            }
            return allSelected ? null : mask;
        }
    }

    /**
     * Resolves header names for {@code targetColumns} using full query context {@code fullResultColumns}.
     */
    public static @NotNull HeaderResolutionResult resolve(@NotNull List<ResultColumnMeta> fullResultColumns,
                                                          @NotNull List<ResultColumnMeta> targetColumns,
                                                          @Nullable String executedSql,
                                                          @Nullable String dialectId,
                                                          @Nullable String defaultSchema,
                                                          @NotNull CommentLookupProvider lookupProvider) {
        return resolve(fullResultColumns, targetColumns, executedSql, dialectId, defaultSchema, lookupProvider, null);
    }

    public static @NotNull HeaderResolutionResult resolve(@NotNull List<ResultColumnMeta> fullResultColumns,
                                                          @NotNull List<ResultColumnMeta> targetColumns,
                                                          @Nullable String executedSql,
                                                          @Nullable String dialectId,
                                                          @Nullable String defaultSchema,
                                                          @NotNull CommentLookupProvider lookupProvider,
                                                          @Nullable Project project) {
        // 1. Resolve lineage across the FULL result set so SQL SELECT-list positions align 1-to-1
        List<JdbcColumnSignal> signals = new ArrayList<>(fullResultColumns.size());
        for (ResultColumnMeta col : fullResultColumns) {
            String effectiveTable = col.originTableName() != null && !col.originTableName().isBlank()
                ? col.originTableName()
                : col.tableName();
            signals.add(new JdbcColumnSignal(
                col.name(),
                col.originSchemaName(),
                effectiveTable,
                col.originColumnName()
            ));
        }
        List<ColumnOrigin> fullOrigins = SqlColumnOriginResolver.resolve(executedSql, dialectId, signals, project);

        // 2. Collect all tables needed by non-computed columns in targetColumns
        Map<String, TableColumnLookup> uniqueTables = new LinkedHashMap<>();
        int nonComputedCount = 0;
        for (ResultColumnMeta target : targetColumns) {
            ColumnOrigin origin = originForColumn(target, fullOrigins);
            if (origin == null || origin.expressionComputed()) {
                continue;
            }
            nonComputedCount++;
            if (origin.tableName() != null && !origin.tableName().isBlank()) {
                String sch = firstNonBlank(origin.schemaName(), defaultSchema);
                addTableLookup(uniqueTables, sch, origin.tableName());
            }
            for (TableRef candidate : origin.candidateTables()) {
                String sch = firstNonBlank(candidate.schemaName(), defaultSchema);
                addTableLookup(uniqueTables, sch, candidate.tableName());
            }
        }

        if (nonComputedCount == 0 || uniqueTables.isEmpty()) {
            List<String> origFull = fullResultColumns.stream().map(ResultColumnMeta::name).toList();
            return new HeaderResolutionResult(origFull, Map.of(), nonComputedCount, 0, false, false);
        }

        // 3. Query database comments across all needed tables
        ColumnCommentLookupResult lookupResult = lookupProvider.fetch(uniqueTables.values());
        Map<String, Map<String, String>> commentsMap = lookupResult.commentsByTableAndColumn();

        // 4. Resolve comment for every full column & target column
        List<String> fullHeaders = new ArrayList<>(fullResultColumns.size());
        Map<Integer, String> headerByColIdx = new LinkedHashMap<>();
        for (int i = 0; i < fullResultColumns.size(); i++) {
            ResultColumnMeta col = fullResultColumns.get(i);
            ColumnOrigin origin = i < fullOrigins.size() ? fullOrigins.get(i) : null;
            String comment = lookupCommentForOrigin(origin, col, commentsMap);
            String resolvedName = comment != null ? comment : col.name();
            fullHeaders.add(resolvedName);
            headerByColIdx.put(col.columnIndex(), resolvedName);
        }

        int resolvedTargetComments = 0;
        for (ResultColumnMeta target : targetColumns) {
            ColumnOrigin origin = originForColumn(target, fullOrigins);
            if (origin == null || origin.expressionComputed()) {
                continue;
            }
            String comment = lookupCommentForOrigin(origin, target, commentsMap);
            if (comment != null && !comment.isBlank()) {
                resolvedTargetComments++;
                headerByColIdx.put(target.columnIndex(), comment);
            }
        }

        boolean commentUnavailable = nonComputedCount > 0 && resolvedTargetComments == 0;
        return new HeaderResolutionResult(
            fullHeaders,
            headerByColIdx,
            nonComputedCount,
            resolvedTargetComments,
            commentUnavailable,
            lookupResult.permissionDenied()
        );
    }

    private static @Nullable ColumnOrigin originForColumn(@NotNull ResultColumnMeta col,
                                                          @NotNull List<ColumnOrigin> fullOrigins) {
        int idx = col.columnIndex();
        if (idx >= 0 && idx < fullOrigins.size()) {
            return fullOrigins.get(idx);
        }
        return null;
    }

    private static @Nullable String lookupCommentForOrigin(@Nullable ColumnOrigin origin,
                                                           @NotNull ResultColumnMeta col,
                                                           @NotNull Map<String, Map<String, String>> commentsMap) {
        if (origin == null || origin.expressionComputed() || commentsMap.isEmpty()) {
            return null;
        }
        List<String> colCandidates = new ArrayList<>(2);
        if (origin.columnName() != null && !origin.columnName().isBlank()) {
            colCandidates.add(origin.columnName().trim().toLowerCase(Locale.ROOT));
        }
        if (col.originColumnName() != null && !col.originColumnName().isBlank()) {
            String lc = col.originColumnName().trim().toLowerCase(Locale.ROOT);
            if (!colCandidates.contains(lc)) {
                colCandidates.add(lc);
            }
        }
        String labelLower = col.name().trim().toLowerCase(Locale.ROOT);
        if (!labelLower.isEmpty() && !colCandidates.contains(labelLower)) {
            colCandidates.add(labelLower);
        }

        // 1. Direct resolved table match
        if (origin.tableName() != null && !origin.tableName().isBlank()) {
            String comment = findInTable(commentsMap, origin.tableName(), colCandidates);
            if (comment != null) {
                return comment;
            }
        }
        // 2. Fallback across candidate tables from FROM / JOIN
        for (TableRef candidate : origin.candidateTables()) {
            String comment = findInTable(commentsMap, candidate.tableName(), colCandidates);
            if (comment != null) {
                return comment;
            }
        }
        return null;
    }

    private static @Nullable String findInTable(@NotNull Map<String, Map<String, String>> commentsMap,
                                                @NotNull String tableName,
                                                @NotNull List<String> colCandidates) {
        Map<String, String> cols = commentsMap.get(tableName.trim().toLowerCase(Locale.ROOT));
        if (cols == null || cols.isEmpty()) {
            return null;
        }
        for (String candidateCol : colCandidates) {
            String c = cols.get(candidateCol);
            if (c != null && !c.isBlank()) {
                return c.trim();
            }
        }
        return null;
    }

    private static void addTableLookup(@NotNull Map<String, TableColumnLookup> target,
                                       @Nullable String schemaName,
                                       @NotNull String tableName) {
        String cleanTable = tableName.trim();
        if (cleanTable.isEmpty()) {
            return;
        }
        String cleanSchema = schemaName == null || schemaName.isBlank() ? null : schemaName.trim();
        String key = (cleanSchema == null ? "" : cleanSchema.toLowerCase(Locale.ROOT))
            + "|" + cleanTable.toLowerCase(Locale.ROOT);
        target.putIfAbsent(key, new TableColumnLookup(cleanSchema, cleanTable));
    }

    private static @Nullable String firstNonBlank(@Nullable String a, @Nullable String b) {
        if (a != null && !a.isBlank()) {
            return a.trim();
        }
        if (b != null && !b.isBlank()) {
            return b.trim();
        }
        return null;
    }
}
