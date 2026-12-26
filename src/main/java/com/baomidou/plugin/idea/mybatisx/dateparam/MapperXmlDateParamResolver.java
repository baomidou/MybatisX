package com.baomidou.plugin.idea.mybatisx.dateparam;

import com.baomidou.plugin.idea.mybatisx.datasource.model.DataSourceProviderMode;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.ProjectMapperDataSourceService;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.ProjectMapperDataSourceService.ResolvedBinding;
import com.baomidou.plugin.idea.mybatisx.dateparam.DateParamAnalysisEngine.AnalysisInput;
import com.baomidou.plugin.idea.mybatisx.dateparam.DateParamAnalysisEngine.AnalysisResult;
import com.baomidou.plugin.idea.mybatisx.dateparam.DateParamContextAnalyzer.ColumnBindingContext;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlDialect;
import com.baomidou.plugin.idea.mybatisx.highlight.SqlLanguageResolver;
import com.baomidou.plugin.idea.mybatisx.injection.MapperXmlSqlInjector;
import com.baomidou.plugin.idea.mybatisx.inspection.MapperParameterValidator;
import com.baomidou.plugin.idea.mybatisx.inspection.MapperParameterValidator.ResolvedExpressionType;
import com.baomidou.plugin.idea.mybatisx.reference.HashMarkPlaceholderParser;
import com.baomidou.plugin.idea.mybatisx.reference.HashMarkPlaceholderParser.ParsedPlaceholder;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.MapperXmlPsiSqlSupport;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.MapperXmlSqlContextHelper;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.MapperXmlSqlContextHelper.NormalizedSql;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.SqlCompletionContext.TableRef;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.ColumnDescriptor;
import com.baomidou.plugin.idea.mybatisx.util.DomUtils;
import com.intellij.lang.injection.InjectedLanguageManager;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.impl.source.tree.injected.InjectedLanguageEditorUtil;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlTag;
import com.intellij.psi.xml.XmlText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/**
 * PSI + DataSource bridge that resolves MyBatis Mapper XML {@code #{...}} placeholders into
 * {@link DateParamAnalysisEngine.AnalysisResult} instances using Java type resolution,
 * normalized SQL comparison/column context, and cached database column metadata.
 */
public final class MapperXmlDateParamResolver {

    public record ResolvedPlaceholder(
        @NotNull XmlText xmlText,
        @NotNull XmlTag statementTag,
        @NotNull TextRange rangeInXmlText,
        @NotNull TextRange rangeInFile,
        @NotNull ParsedPlaceholder parsed,
        @NotNull AnalysisResult analysis
    ) {
    }

    private record ColumnMetadataMatch(
        @Nullable String tableName,
        @Nullable String columnName,
        @Nullable String dataType
    ) {
    }

    private MapperXmlDateParamResolver() {
    }

    /**
     * Resolves all date/time-relevant {@code #{...}} placeholders inside {@code xmlText}.
     */
    public static @NotNull List<ResolvedPlaceholder> resolveInXmlText(@NotNull XmlText xmlText) {
        Project project = xmlText.getProject();
        if (project.isDisposed() || DumbService.isDumb(project)) {
            return List.of();
        }
        if (!MapperXmlSqlInjector.isInsideStatementTag(xmlText)) {
            return List.of();
        }
        String hostText = xmlText.getText();
        if (hostText == null || !hostText.contains("#{")) {
            return List.of();
        }
        PsiFile containingFile = xmlText.getContainingFile();
        if (!(containingFile instanceof XmlFile xmlFile) || !DomUtils.isMybatisFile(xmlFile)) {
            return List.of();
        }
        if (InjectedLanguageManager.getInstance(project).isInjectedFragment(xmlFile)) {
            return List.of();
        }

        XmlTag stmtTag = findEnclosingStatementTag(xmlText);
        if (stmtTag == null) {
            return List.of();
        }
        int[] bodyRange = MapperXmlPsiSqlSupport.extractTagBodyRange(stmtTag);
        if (bodyRange == null) {
            return List.of();
        }
        int bodyStart = bodyRange[0];
        int bodyEnd = bodyRange[1];
        int stmtStart = stmtTag.getTextRange().getStartOffset();
        String stmtText = stmtTag.getText();
        int relBodyStart = bodyStart - stmtStart;
        int relBodyEnd = bodyEnd - stmtStart;
        if (relBodyStart < 0 || relBodyEnd > stmtText.length() || relBodyStart >= relBodyEnd) {
            return List.of();
        }
        String xmlBody = stmtText.substring(relBodyStart, relBodyEnd);

        List<TextRange> sqlRanges = MapperXmlSqlInjector.collectSqlRanges(xmlText);
        if (sqlRanges.isEmpty()) {
            return List.of();
        }

        VirtualFile vf = xmlFile.getVirtualFile();
        String filePath = vf != null ? vf.getPath() : null;
        String rawId = stmtTag.getAttributeValue("id");
        String statementId = (rawId == null || rawId.isBlank()) ? null : rawId.trim();

        ProjectMapperDataSourceService dsService = ProjectMapperDataSourceService.getInstance(project);
        ResolvedBinding binding = null;
        SqlDialect dialect = SqlLanguageResolver.resolveGlobalDialect();
        if (dsService != null) {
            dialect = dsService.resolveEffectiveDialect(filePath, statementId);
            if (dsService.getActiveProviderMode() != DataSourceProviderMode.NONE) {
                binding = dsService.resolveEffectiveBinding(filePath, statementId);
            }
        }
        SqlExecutionBridge bridge = binding != null ? SqlExecutionBridge.getInstance(project) : null;
        Function<String, String> includeResolver = MapperXmlPsiSqlSupport.buildIncludeResolver(xmlFile, project);

        int xmlTextStart = xmlText.getTextRange().getStartOffset();
        int hostLen = hostText.length();
        List<ResolvedPlaceholder> results = new ArrayList<>();

        for (TextRange segRange : sqlRanges) {
            int segStart = Math.max(0, segRange.getStartOffset());
            int segEnd = Math.min(hostLen, segRange.getEndOffset());
            if (segStart >= segEnd) {
                continue;
            }
            String segment = hostText.substring(segStart, segEnd);
            if (!segment.contains("#{")) {
                continue;
            }
            List<ParsedPlaceholder> placeholders = HashMarkPlaceholderParser.parseAllPlaceholders(segment);
            for (ParsedPlaceholder parsed : placeholders) {
                if (parsed.dollar() || parsed.variableRange() == null) {
                    continue;
                }
                String varExpr = parsed.variableRange().substring(segment).trim();
                if (varExpr.isEmpty()) {
                    continue;
                }
                TextRange pRange = parsed.placeholderRange();
                String placeholderText = pRange.substring(segment);
                TextRange relInXmlText = new TextRange(
                    segStart + pRange.getStartOffset(),
                    segStart + pRange.getEndOffset()
                );
                TextRange rangeInFile = new TextRange(
                    xmlTextStart + relInXmlText.getStartOffset(),
                    xmlTextStart + relInXmlText.getEndOffset()
                );

                // 1. Resolve Java parameter type
                ResolvedExpressionType javaResolved = MapperParameterValidator.resolveExpressionType(xmlText, varExpr);
                String javaTypeFqn = javaResolved != null ? javaResolved.canonicalText() : null;
                String javaOwnerLabel = javaResolved != null ? javaResolved.ownerDisplayName() : null;

                // 2. Resolve SQL comparison operator & column reference
                int bodyCaretOffset = Math.max(0, Math.min(rangeInFile.getStartOffset() - bodyStart, xmlBody.length()));
                NormalizedSql normalized = MapperXmlSqlContextHelper.normalize(xmlBody, bodyCaretOffset, includeResolver);
                ColumnBindingContext colCtx = DateParamContextAnalyzer.analyze(
                    normalized.sql(), normalized.caretOffset(), dialect
                );

                // 3. Resolve cached DB column dataType (purely in-memory, zero network IO)
                ColumnMetadataMatch colMeta = lookupColumnMetadata(bridge, binding, colCtx);

                String jdbcType = DateParamPlaceholderRewriter.getOptionValue(parsed.options(), "jdbcType");
                String javaTypeAttr = DateParamPlaceholderRewriter.getOptionValue(parsed.options(), "javaType");
                String typeHandler = DateParamPlaceholderRewriter.getOptionValue(parsed.options(), "typeHandler");

                String resolvedTableName = colMeta.tableName() != null
                    ? colMeta.tableName()
                    : (colCtx.resolvedTable() != null ? colCtx.resolvedTable().tableName() : null);
                String resolvedColumnName = colMeta.columnName() != null ? colMeta.columnName() : colCtx.columnName();

                AnalysisInput input = new AnalysisInput(
                    placeholderText,
                    varExpr,
                    jdbcType,
                    javaTypeAttr,
                    typeHandler,
                    javaTypeFqn,
                    javaOwnerLabel,
                    dialect != null ? dialect.getName() : null,
                    binding != null,
                    resolvedTableName,
                    resolvedColumnName,
                    colCtx.columnDisplayExpr(),
                    colMeta.dataType(),
                    colCtx.operator()
                );

                AnalysisResult analysis = DateParamAnalysisEngine.analyze(input);
                if (analysis != null) {
                    results.add(new ResolvedPlaceholder(
                        xmlText,
                        stmtTag,
                        relInXmlText,
                        rangeInFile,
                        parsed,
                        analysis
                    ));
                }
            }
        }
        return results;
    }

    /**
     * Resolves the single date/time {@code #{...}} placeholder at the editor's caret offset,
     * transparently unwrapping injected SQL fragments back to the host Mapper XML file.
     */
    public static @Nullable ResolvedPlaceholder resolveAtCaret(@NotNull Project project,
                                                               @NotNull Editor editor,
                                                               @NotNull PsiFile file) {
        if (project.isDisposed() || DumbService.isDumb(project)) {
            return null;
        }
        Editor topEditor = InjectedLanguageEditorUtil.getTopLevelEditor(editor);
        PsiFile topFile = InjectedLanguageManager.getInstance(project).getTopLevelFile(file);
        if (!(topFile instanceof XmlFile xmlFile) || !DomUtils.isMybatisFile(xmlFile)) {
            return null;
        }
        int offset = topEditor.getCaretModel().getOffset();
        int len = xmlFile.getTextLength();
        if (len == 0) {
            return null;
        }
        int probe = Math.max(0, Math.min(offset, len - 1));
        PsiElement leaf = xmlFile.findElementAt(probe);
        if (leaf == null && probe > 0) {
            leaf = xmlFile.findElementAt(probe - 1);
        }
        if (leaf == null) {
            return null;
        }
        XmlText xmlText = PsiTreeUtil.getParentOfType(leaf, XmlText.class, false);
        if (xmlText == null && offset > 0) {
            PsiElement prevLeaf = xmlFile.findElementAt(Math.max(0, offset - 1));
            if (prevLeaf != null) {
                xmlText = PsiTreeUtil.getParentOfType(prevLeaf, XmlText.class, false);
            }
        }
        if (xmlText == null) {
            return null;
        }
        for (ResolvedPlaceholder item : resolveInXmlText(xmlText)) {
            TextRange r = item.rangeInFile();
            if (offset >= r.getStartOffset() && offset <= r.getEndOffset()) {
                return item;
            }
        }
        return null;
    }

    private static @NotNull ColumnMetadataMatch lookupColumnMetadata(@Nullable SqlExecutionBridge bridge,
                                                                     @Nullable ResolvedBinding binding,
                                                                     @NotNull ColumnBindingContext colCtx) {
        if (bridge == null || binding == null || !colCtx.hasColumn()) {
            return new ColumnMetadataMatch(null, colCtx.columnName(), null);
        }
        String dsId = binding.dataSourceId();
        String defaultSchema = binding.normalizedSchemaKey();
        String targetCol = colCtx.columnName();
        if (targetCol == null || targetCol.isBlank()) {
            return new ColumnMetadataMatch(null, null, null);
        }

        if (colCtx.resolvedTable() != null) {
            TableRef ref = colCtx.resolvedTable();
            ColumnDescriptor match = findColumnInTable(bridge, dsId, defaultSchema, ref, targetCol);
            if (match != null) {
                return new ColumnMetadataMatch(
                    match.tableName() != null && !match.tableName().isBlank() ? match.tableName() : ref.tableName(),
                    match.name(),
                    match.dataType()
                );
            }
        }

        for (TableRef ref : colCtx.candidateTables()) {
            if (ref.equals(colCtx.resolvedTable())) {
                continue;
            }
            ColumnDescriptor match = findColumnInTable(bridge, dsId, defaultSchema, ref, targetCol);
            if (match != null) {
                return new ColumnMetadataMatch(
                    match.tableName() != null && !match.tableName().isBlank() ? match.tableName() : ref.tableName(),
                    match.name(),
                    match.dataType()
                );
            }
        }

        return new ColumnMetadataMatch(
            colCtx.resolvedTable() != null ? colCtx.resolvedTable().tableName() : null,
            targetCol,
            null
        );
    }

    private static @Nullable ColumnDescriptor findColumnInTable(@NotNull SqlExecutionBridge bridge,
                                                                @NotNull String dsId,
                                                                @Nullable String defaultSchema,
                                                                @NotNull TableRef ref,
                                                                @NotNull String targetCol) {
        String schema = (ref.schemaQualifier() != null && !ref.schemaQualifier().isBlank())
            ? ref.schemaQualifier()
            : defaultSchema;
        try {
            List<ColumnDescriptor> cols = bridge.listColumns(dsId, schema, ref.tableName());
            for (ColumnDescriptor col : cols) {
                if (col != null && targetCol.equalsIgnoreCase(col.name())) {
                    return col;
                }
            }
        } catch (RuntimeException ignored) {
        }
        return null;
    }

    private static @Nullable XmlTag findEnclosingStatementTag(@NotNull PsiElement element) {
        XmlTag tag = PsiTreeUtil.getParentOfType(element, XmlTag.class, false);
        while (tag != null) {
            String name = tag.getName().toLowerCase(Locale.ROOT);
            if (MapperXmlPsiSqlSupport.STATEMENT_TAGS.contains(name)) {
                return tag;
            }
            tag = tag.getParentTag();
        }
        return null;
    }
}
