package com.baomidou.plugin.idea.mybatisx.highlight.validation;

import com.baomidou.plugin.idea.mybatisx.datasource.model.DataSourceProviderMode;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.MybatisXDataSourceState;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.ProjectMapperDataSourceService;
import com.baomidou.plugin.idea.mybatisx.dom.model.Mapper;
import com.baomidou.plugin.idea.mybatisx.dom.model.Sql;
import com.baomidou.plugin.idea.mybatisx.format.config.SqlValidationMode;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlDialect;
import com.baomidou.plugin.idea.mybatisx.highlight.SqlLanguageResolver;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.util.DomUtils;
import com.baomidou.plugin.idea.mybatisx.util.MapperUtils;
import com.intellij.lang.ASTNode;
import com.intellij.lang.annotation.AnnotationHolder;
import com.intellij.lang.annotation.Annotator;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.lang.injection.InjectedLanguageManager;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.util.CachedValue;
import com.intellij.psi.util.CachedValueProvider;
import com.intellij.psi.util.CachedValuesManager;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlTag;
import com.intellij.psi.xml.XmlTokenType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Validates complete SQL statements inside MyBatis Mapper XML statement tags
 * ({@code <select>}, {@code <insert>}, {@code <update>}, {@code <delete>}) using Druid
 * for SQL syntax parsing and {@link SqlSchemaValidator} for table/alias/column validation
 * against the active DataSource and Database (both MyBatisX standalone and DataGrip metadata
 * via {@code SqlExecutionBridge}).
 * <p>
 * Controlled by {@link MybatisXDataSourceState#isValidateTagSqlSyntax()} (default enabled)
 * and {@link SqlValidationMode}. Reusable {@code <sql>} fragments are skipped directly, while
 * {@code <include refid="..."/>} references inside statement tags are expanded when resolvable.
 */
public class MybatisXmlSqlSyntaxAnnotator implements Annotator, DumbAware {

    private static final Set<String> VALIDATABLE_TAGS = Set.of("select", "insert", "update", "delete");

    private static final Key<CachedValue<Map<String, String>>> LOCAL_SQL_FRAGMENTS_KEY =
        Key.create("mybatisx.localSqlFragments");

    @Override
    public void annotate(@NotNull PsiElement element, @NotNull AnnotationHolder holder) {
        if (!isMapperTagSqlValidationEnabled()) {
            return;
        }
        if (!(element instanceof XmlTag tag)) {
            return;
        }
        ProgressManager.checkCanceled();
        PsiFile containingFile = tag.getContainingFile();
        if (!DomUtils.isMybatisFile(containingFile)) {
            return;
        }
        // Injected <script> XML inside Java/Kotlin annotations is validated by the annotation annotators
        // with accurate string-escape offset mapping; avoid duplicate errors here.
        Project project = element.getProject();
        if (InjectedLanguageManager.getInstance(project).isInjectedFragment(containingFile)) {
            return;
        }
        String tagName = tag.getName().toLowerCase(Locale.ROOT);
        if (!VALIDATABLE_TAGS.contains(tagName)) {
            return;
        }

        // Run MyBatisX SQL syntax and schema validation in both MyBatisX and DataGrip modes
        // using cached metadata from SqlExecutionBridge (independent of IDEA SQL injection).
        ProjectMapperDataSourceService dsService = ProjectMapperDataSourceService.getInstance(project);
        if (!shouldValidateXmlStatement(dsService != null ? dsService.getActiveProviderMode() : null)) {
            return;
        }

        int[] bodyRange = extractTagBodyRange(tag);
        if (bodyRange == null) {
            return;
        }
        int bodyStart = bodyRange[0];
        int bodyEnd = bodyRange[1];

        int tagStart = tag.getTextRange().getStartOffset();
        String tagText = tag.getText();
        int relStart = bodyStart - tagStart;
        int relEnd = bodyEnd - tagStart;
        if (relStart < 0 || relEnd > tagText.length() || relStart >= relEnd) {
            return;
        }

        String xmlBody = tagText.substring(relStart, relEnd);
        Function<String, String> includeResolver = buildIncludeResolver(containingFile, project);

        VirtualFile virtualFile = containingFile.getVirtualFile();
        String filePath = virtualFile != null ? virtualFile.getPath() : null;
        String statementId = tag.getAttributeValue("id");

        SqlDialect dialect = dsService != null
            ? dsService.resolveEffectiveDialect(filePath, statementId)
            : SqlLanguageResolver.resolveGlobalDialect();

        boolean runSchemaValidation = shouldRunSchemaValidation(
            dsService != null ? dsService.getActiveProviderMode() : null,
            SqlLanguageResolver.hasExternalSqlLanguage()
        );

        SqlSchemaMetadata schemaMetadata = (dsService != null && runSchemaValidation)
            ? dsService.resolveEffectiveSchemaMetadata(filePath, statementId)
            : null;

        SqlLanguageResolver.ensureValidationRulesProviderRegistered();
        SqlSyntaxValidator.ValidationResult result = SqlSyntaxValidator.validateMybatisXmlStatementWithSchema(
            xmlBody,
            dialect,
            includeResolver,
            schemaMetadata,
            project
        );

        for (SqlSyntaxError error : result.syntaxErrors()) {
            reportError(holder, bodyStart, bodyEnd, error.startOffset(), error.endOffset(), error.message());
        }
        for (SqlSchemaIssue issue : result.schemaIssues()) {
            reportError(holder, bodyStart, bodyEnd, issue.startOffset(), issue.endOffset(), formatSchemaIssue(issue));
        }
    }

    public static boolean shouldValidateXmlStatement(@Nullable DataSourceProviderMode mode) {
        return true;
    }

    public static boolean shouldRunSchemaValidation(@Nullable DataSourceProviderMode mode,
                                                    boolean hasExternalSqlLanguage) {
        return mode != DataSourceProviderMode.NONE;
    }

    private static boolean isMapperTagSqlValidationEnabled() {
        if (!MybatisXDataSourceState.isValidateTagSqlSyntaxSafe()) {
            return false;
        }
        return SqlLanguageResolver.getValidationMode() != SqlValidationMode.DISABLED;
    }

    private static void reportError(@NotNull AnnotationHolder holder,
                                    int bodyStart,
                                    int bodyEnd,
                                    int relStart,
                                    int relEnd,
                                    @NotNull String message) {
        int start = bodyStart + relStart;
        int end = bodyStart + relEnd;
        if (end <= start) {
            end = Math.min(start + 1, bodyEnd);
        }
        if (start >= bodyEnd) {
            start = Math.max(bodyStart, bodyEnd - 1);
            end = bodyEnd;
        }
        holder.newAnnotation(HighlightSeverity.ERROR, message)
            .range(new TextRange(start, end))
            .create();
    }

    private static @NotNull String formatSchemaIssue(@NotNull SqlSchemaIssue issue) {
        String base = switch (issue.kind()) {
            case UNKNOWN_TABLE -> {
                String fullName = (issue.qualifier() != null && !issue.qualifier().isBlank())
                    ? issue.qualifier() + "." + issue.symbol()
                    : issue.symbol();
                yield MybatisXBundle.message("sqlValidation.schema.unknownTable", fullName);
            }
            case UNKNOWN_QUALIFIER -> MybatisXBundle.message("sqlValidation.schema.unknownQualifier", issue.symbol());
            case UNKNOWN_COLUMN -> {
                if (issue.tableName() != null && !issue.tableName().isBlank()) {
                    yield MybatisXBundle.message("sqlValidation.schema.unknownColumnInTable", issue.symbol(), issue.tableName());
                }
                if (issue.qualifier() != null && !issue.qualifier().isBlank()) {
                    yield MybatisXBundle.message("sqlValidation.schema.unknownColumnInTable", issue.symbol(), issue.qualifier());
                }
                yield MybatisXBundle.message("sqlValidation.schema.unknownColumn", issue.symbol());
            }
        };
        if (issue.suggestion() != null && !issue.suggestion().isBlank()) {
            return base + MybatisXBundle.message("sqlValidation.schema.didYouMean", issue.suggestion());
        }
        return base;
    }

    private static @Nullable int[] extractTagBodyRange(@NotNull XmlTag tag) {
        int bodyStart = -1;
        int bodyEnd = -1;
        for (ASTNode child = tag.getNode().getFirstChildNode(); child != null; child = child.getTreeNext()) {
            if (child.getElementType() == XmlTokenType.XML_TAG_END) {
                bodyStart = child.getTextRange().getEndOffset();
                break;
            }
            if (child.getElementType() == XmlTokenType.XML_EMPTY_ELEMENT_END) {
                return null;
            }
        }
        for (ASTNode child = tag.getNode().getLastChildNode(); child != null; child = child.getTreePrev()) {
            if (child.getElementType() == XmlTokenType.XML_END_TAG_START) {
                bodyEnd = child.getTextRange().getStartOffset();
                break;
            }
        }
        if (bodyStart < 0 || bodyEnd <= bodyStart) {
            return null;
        }
        return new int[]{bodyStart, bodyEnd};
    }

    private static @Nullable String extractTagBodyText(@NotNull XmlTag tag) {
        int[] range = extractTagBodyRange(tag);
        if (range == null) {
            return null;
        }
        int tagStart = tag.getTextRange().getStartOffset();
        String tagText = tag.getText();
        int relStart = range[0] - tagStart;
        int relEnd = range[1] - tagStart;
        if (relStart < 0 || relEnd > tagText.length() || relStart > relEnd) {
            return null;
        }
        return tagText.substring(relStart, relEnd);
    }

    private static @NotNull Map<String, String> getLocalSqlFragments(@NotNull XmlFile xmlFile) {
        return CachedValuesManager.getManager(xmlFile.getProject()).getCachedValue(xmlFile, LOCAL_SQL_FRAGMENTS_KEY, () -> {
            Map<String, String> localFragments = new HashMap<>();
            XmlTag rootTag = xmlFile.getRootTag();
            if (rootTag != null) {
                String ns = rootTag.getAttributeValue("namespace");
                String localNamespace = (ns != null && !ns.isBlank()) ? ns.trim() : null;
                for (XmlTag subTag : rootTag.getSubTags()) {
                    if ("sql".equalsIgnoreCase(subTag.getName())) {
                        String id = subTag.getAttributeValue("id");
                        if (id != null && !id.isBlank()) {
                            String body = extractTagBodyText(subTag);
                            if (body != null) {
                                String trimmedId = id.trim();
                                localFragments.put(trimmedId, body);
                                if (localNamespace != null) {
                                    localFragments.put(localNamespace + "." + trimmedId, body);
                                }
                            }
                        }
                    }
                }
            }
            return CachedValueProvider.Result.create(
                localFragments.isEmpty() ? Collections.emptyMap() : Collections.unmodifiableMap(localFragments),
                xmlFile
            );
        }, false);
    }

    private static @NotNull Function<String, String> buildIncludeResolver(@NotNull PsiFile file, @NotNull Project project) {
        Map<String, String> localFragments = file instanceof XmlFile xmlFile
            ? getLocalSqlFragments(xmlFile)
            : Collections.emptyMap();

        return refid -> {
            if (refid == null || refid.isBlank()) {
                return null;
            }
            String trimmed = refid.trim();
            String local = localFragments.get(trimmed);
            if (local != null) {
                return local;
            }
            int lastDot = trimmed.lastIndexOf('.');
            if (lastDot <= 0 || lastDot >= trimmed.length() - 1 || DumbService.isDumb(project)) {
                return null;
            }
            String targetNamespace = trimmed.substring(0, lastDot);
            String targetId = trimmed.substring(lastDot + 1);
            try {
                Collection<Mapper> mappers = MapperUtils.findMappers(project, targetNamespace);
                for (Mapper mapper : mappers) {
                    for (Sql sql : mapper.getSqls()) {
                        String sqlId = sql.getId().getStringValue();
                        if (targetId.equals(sqlId)) {
                            XmlTag sqlTag = sql.getXmlTag();
                            if (sqlTag != null) {
                                return extractTagBodyText(sqlTag);
                            }
                        }
                    }
                }
            } catch (RuntimeException ignored) {
                return null;
            }
            return null;
        };
    }
}
