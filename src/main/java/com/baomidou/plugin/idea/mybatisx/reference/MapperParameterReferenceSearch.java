package com.baomidou.plugin.idea.mybatisx.reference;

import com.baomidou.plugin.idea.mybatisx.annotation.Annotation;
import com.baomidou.plugin.idea.mybatisx.injection.MapperAnnotationInjector;
import com.baomidou.plugin.idea.mybatisx.injection.MapperXmlSqlInjector;
import com.baomidou.plugin.idea.mybatisx.service.JavaService;
import com.baomidou.plugin.idea.mybatisx.util.OgnlUtils;
import com.intellij.openapi.application.QueryExecutorBase;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiArrayType;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiConstantEvaluationHelper;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiLiteralExpression;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.PsiReference;
import com.intellij.psi.PsiReferenceBase;
import com.intellij.psi.PsiType;
import com.intellij.psi.search.PsiSearchScopeUtil;
import com.intellij.psi.search.SearchScope;
import com.intellij.psi.search.searches.ReferencesSearch;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.xml.XmlAttribute;
import com.intellij.psi.xml.XmlAttributeValue;
import com.intellij.psi.xml.XmlTag;
import com.intellij.psi.xml.XmlText;
import com.intellij.util.IncorrectOperationException;
import com.intellij.util.Processor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Enables reverse navigation (Find Usages / Show Usages / Ctrl+Click) from a Mapper {@link PsiParameter}
 * (including {@code @Param("...")}) to:
 * <ul>
 *     <li>{@code #{...}} and {@code ${...}} placeholders inside bound Mapper XML statements
 *         ({@code <select>}, {@code <insert>}, {@code <update>}, {@code <delete>}) and transitively
 *         {@code <include>}d {@code <sql>} fragments (including {@code <![CDATA[...]]>});</li>
 *     <li>Dynamic SQL OGNL attributes ({@code <if test>}, {@code <when test>}, {@code <foreach collection>},
 *         {@code <bind value>}) inside bound Mapper XML statements and included {@code <sql>} fragments;</li>
 *     <li>{@code #{...}} and {@code ${...}} placeholders inside {@code @Select}, {@code @Insert},
 *         {@code @Update}, and {@code @Delete} annotations.</li>
 * </ul>
 */
public class MapperParameterReferenceSearch extends QueryExecutorBase<PsiReference, ReferencesSearch.SearchParameters> {

    private static final Set<String> OGNL_KEYWORDS = Set.of(
        "and", "or", "null", "true", "false", "not", "new", "instanceof",
        "lt", "gt", "lte", "gte", "eq", "neq"
    );

    public record UsageLocation(
        @NotNull PsiElement element,
        @NotNull TextRange rangeInElement,
        @Nullable String statementId
    ) {
    }

    public MapperParameterReferenceSearch() {
        super(true);
    }

    @Override
    public void processQuery(@NotNull ReferencesSearch.SearchParameters queryParameters,
                             @NotNull Processor<? super PsiReference> consumer) {
        if (!(queryParameters.getElementToSearch() instanceof PsiParameter psiParameter)) {
            return;
        }
        searchForParameter(psiParameter, psiParameter, queryParameters.getEffectiveSearchScope(), consumer);
    }

    /**
     * Searches both statement annotations and bound Mapper XML statements for references to {@code psiParameter},
     * emitting {@link PsiReference}s that resolve to {@code targetElement} (which may be {@code psiParameter}
     * itself for Java or the underlying {@code KtParameter} for Kotlin).
     */
    public static void searchForParameter(@NotNull PsiParameter psiParameter,
                                          @NotNull PsiElement targetElement,
                                          @NotNull SearchScope effectiveScope,
                                          @NotNull Processor<? super PsiReference> consumer) {
        PsiMethod method = PsiTreeUtil.getParentOfType(psiParameter, PsiMethod.class);
        if (method == null) {
            return;
        }
        Set<String> targetNames = resolveTargetParameterNames(psiParameter, method);
        if (targetNames.isEmpty()) {
            return;
        }

        Set<String> emittedKeys = new HashSet<>();
        boolean continueSearch = collectAnnotationUsages(method, targetNames, effectiveScope, emittedKeys, location ->
            emitSearchReferenceIfNotDuplicate(location, targetElement, consumer)
        );
        if (!continueSearch) {
            return;
        }

        Project project = psiParameter.getProject();
        if (DumbService.isDumb(project)) {
            return;
        }
        collectXmlUsages(method, targetNames, effectiveScope, emittedKeys, location ->
            emitSearchReferenceIfNotDuplicate(location, targetElement, consumer)
        );
    }

    /**
     * Returns {@code true} when {@code method} is a non-default, non-static Mapper interface method
     * that is backed by a statement annotation ({@code @Select}/{@code @Insert}/{@code @Update}/{@code @Delete})
     * or at least one bound Mapper XML statement.
     */
    public static boolean isBoundMapperMethod(@NotNull PsiMethod method) {
        if (!method.isValid()
            || method.hasModifierProperty(PsiModifier.STATIC)
            || method.hasModifierProperty(PsiModifier.DEFAULT)) {
            return false;
        }
        PsiClass containingClass = method.getContainingClass();
        if (containingClass == null || !containingClass.isInterface()) {
            return false;
        }
        for (PsiAnnotation annotation : method.getAnnotations()) {
            if (MapperAnnotationInjector.isStatementAnnotation(annotation)) {
                return true;
            }
        }
        Project project = method.getProject();
        if (DumbService.isDumb(project)) {
            return false;
        }
        return !JavaService.getInstance(project).findStatementFiles(method).isEmpty();
    }

    private static boolean emitSearchReferenceIfNotDuplicate(@NotNull UsageLocation location,
                                                             @NotNull PsiElement targetElement,
                                                             @NotNull Processor<? super PsiReference> consumer) {
        if (hasEquivalentReferenceOnElement(location.element(), location.rangeInElement(), targetElement)) {
            return true;
        }
        return consumer.process(new MapperParameterUsageReference(location.element(), location.rangeInElement(), targetElement));
    }

    private static boolean hasEquivalentReferenceOnElement(@NotNull PsiElement element,
                                                           @NotNull TextRange rangeInElement,
                                                           @NotNull PsiElement targetElement) {
        // IntelliJ's default ReferencesSearch scans IN_CODE | IN_STRINGS | IN_FOREIGN_LANGUAGES,
        // which picks up XmlAttributeValue references (e.g. TestParamReference) but does NOT scan
        // plain XmlToken text/CDATA (IN_PLAIN_TEXT). Only suppress duplicates on XmlAttributeValue.
        if (!(element instanceof XmlAttributeValue)) {
            return false;
        }
        for (PsiReference existing : element.getReferences()) {
            if (existing instanceof MapperParameterUsageReference) {
                continue;
            }
            if (!rangeInElement.equals(existing.getRangeInElement())) {
                continue;
            }
            PsiElement resolved = existing.resolve();
            if (resolved != null && (resolved.isEquivalentTo(targetElement) || targetElement.isEquivalentTo(resolved))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Collects all XML and annotation usage locations for a Mapper {@link PsiParameter} without scope restriction
     * (used by {@link MapperParamGotoDeclarationHandler} for direct navigation from {@code @Param("...")}).
     */
    public static @NotNull List<UsageLocation> collectAllUsageLocations(@NotNull PsiParameter psiParameter) {
        PsiMethod method = PsiTreeUtil.getParentOfType(psiParameter, PsiMethod.class);
        if (method == null) {
            return Collections.emptyList();
        }
        Set<String> targetNames = resolveTargetParameterNames(psiParameter, method);
        if (targetNames.isEmpty()) {
            return Collections.emptyList();
        }
        List<UsageLocation> results = new ArrayList<>();
        Set<String> emittedKeys = new HashSet<>();
        if (!DumbService.isDumb(psiParameter.getProject())) {
            collectXmlUsages(method, targetNames, null, emittedKeys, location -> {
                results.add(location);
                return true;
            });
        }
        collectAnnotationUsages(method, targetNames, null, emittedKeys, location -> {
            results.add(location);
            return true;
        });
        return results;
    }

    static @NotNull Set<String> resolveTargetParameterNames(@NotNull PsiParameter psiParameter,
                                                            @NotNull PsiMethod method) {
        List<PsiParameter> realParams = OgnlUtils.getRealParameters(method);
        int paramIndex = -1;
        for (int i = 0; i < realParams.size(); i++) {
            if (realParams.get(i).isEquivalentTo(psiParameter)) {
                paramIndex = i;
                break;
            }
        }
        if (paramIndex < 0) {
            return Collections.emptySet();
        }

        Project project = psiParameter.getProject();
        PsiConstantEvaluationHelper helper = JavaPsiFacade.getInstance(project).getConstantEvaluationHelper();
        Set<String> names = new LinkedHashSet<>();

        PsiAnnotation paramAnnotation = psiParameter.getAnnotation(Annotation.PARAM.getQualifiedName());
        if (paramAnnotation != null) {
            String paramValue = OgnlUtils.extractParamValue(paramAnnotation, helper);
            if (paramValue != null && !paramValue.isEmpty()) {
                names.add(paramValue);
            }
            names.add("param" + (paramIndex + 1));
            return names;
        }

        String javaName = psiParameter.getName();
        if (javaName != null && !javaName.isEmpty()) {
            names.add(javaName);
        }
        names.add("param" + (paramIndex + 1));
        names.add("arg" + paramIndex);

        if (realParams.size() == 1) {
            names.add("_parameter");
            PsiType type = psiParameter.getType();
            if (OgnlUtils.isTypeOrInheritor(type, "java.util.List", project)) {
                names.add("list");
            }
            if (OgnlUtils.isTypeOrInheritor(type, "java.util.Collection", project)
                || OgnlUtils.isTypeOrInheritor(type, "java.lang.Iterable", project)) {
                names.add("collection");
            }
            if (type instanceof PsiArrayType) {
                names.add("array");
            }
        }
        return names;
    }

    private static boolean collectAnnotationUsages(@NotNull PsiMethod method,
                                                   @NotNull Set<String> targetNames,
                                                   @Nullable SearchScope effectiveScope,
                                                   @NotNull Set<String> emittedKeys,
                                                   @NotNull Processor<UsageLocation> consumer) {
        for (PsiAnnotation annotation : method.getAnnotations()) {
            ProgressManager.checkCanceled();
            if (!MapperAnnotationInjector.isStatementAnnotation(annotation)) {
                continue;
            }
            Collection<PsiLiteralExpression> literals = PsiTreeUtil.findChildrenOfType(annotation, PsiLiteralExpression.class);
            for (PsiLiteralExpression literal : literals) {
                ProgressManager.checkCanceled();
                if (effectiveScope != null && !PsiSearchScopeUtil.isInScope(effectiveScope, literal)) {
                    continue;
                }
                if (!collectHashMarkUsagesInText(literal, literal.getText(), 0, targetNames,
                    Collections.emptySet(), method.getName(), emittedKeys, consumer)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean collectXmlUsages(@NotNull PsiMethod method,
                                            @NotNull Set<String> targetNames,
                                            @Nullable SearchScope effectiveScope,
                                            @NotNull Set<String> emittedKeys,
                                            @NotNull Processor<UsageLocation> consumer) {
        List<XmlTag> statementTags = JavaService.getInstance(method.getProject()).findStatementXmlTags(method);
        if (statementTags.isEmpty()) {
            return true;
        }
        for (XmlTag statementTag : statementTags) {
            ProgressManager.checkCanceled();
            if (effectiveScope != null && !PsiSearchScopeUtil.isInScope(effectiveScope, statementTag)) {
                continue;
            }
            String statementId = statementTag.getAttributeValue("id");
            Set<String> visitedSqlKeys = new HashSet<>();
            if (!scanXmlTag(statementTag, targetNames, Collections.emptySet(), visitedSqlKeys,
                statementId, emittedKeys, consumer)) {
                return false;
            }
        }
        return true;
    }

    private static boolean scanXmlTag(@NotNull XmlTag tag,
                                      @NotNull Set<String> targetNames,
                                      @NotNull Set<String> outerShadowed,
                                      @NotNull Set<String> visitedSqlKeys,
                                      @Nullable String statementId,
                                      @NotNull Set<String> emittedKeys,
                                      @NotNull Processor<UsageLocation> consumer) {
        ProgressManager.checkCanceled();
        String tagName = tag.getName();

        // Check OGNL attributes on this tag in the outer scope (before <foreach> item/index or <bind> name take effect).
        if ("if".equals(tagName) || "when".equals(tagName)) {
            if (!scanOgnlAttribute(tag, "test", targetNames, outerShadowed, statementId, emittedKeys, consumer)) {
                return false;
            }
        } else if ("foreach".equals(tagName)) {
            if (!scanOgnlAttribute(tag, "collection", targetNames, outerShadowed, statementId, emittedKeys, consumer)) {
                return false;
            }
        } else if ("bind".equals(tagName)) {
            return scanOgnlAttribute(tag, "value", targetNames, outerShadowed, statementId, emittedKeys, consumer);
        } else if ("include".equals(tagName)) {
            String refid = tag.getAttributeValue("refid");
            if (refid != null && !refid.isBlank()) {
                XmlTag sqlTag = OgnlUtils.resolveIncludedSqlTag(tag, refid.trim(), visitedSqlKeys);
                if (sqlTag != null) {
                    return scanXmlTag(sqlTag, targetNames, outerShadowed, visitedSqlKeys,
                        statementId, emittedKeys, consumer);
                }
            }
            return true;
        }

        Set<String> currentShadowed = outerShadowed;
        if ("foreach".equals(tagName)) {
            String item = tag.getAttributeValue("item");
            String index = tag.getAttributeValue("index");
            if ((item != null && !item.isBlank()) || (index != null && !index.isBlank())) {
                currentShadowed = new HashSet<>(outerShadowed);
                if (item != null && !item.isBlank()) {
                    currentShadowed.add(item.trim());
                }
                if (index != null && !index.isBlank()) {
                    currentShadowed.add(index.trim());
                }
            }
        }

        // Walk direct children in document order so <bind name="..."> shadows subsequent siblings only.
        for (PsiElement child = tag.getFirstChild(); child != null; child = child.getNextSibling()) {
            ProgressManager.checkCanceled();
            if (child instanceof XmlText xmlText) {
                if (!scanXmlText(xmlText, targetNames, currentShadowed, statementId, emittedKeys, consumer)) {
                    return false;
                }
            } else if (child instanceof XmlTag childTag) {
                if (!scanXmlTag(childTag, targetNames, currentShadowed, visitedSqlKeys,
                    statementId, emittedKeys, consumer)) {
                    return false;
                }
                if ("bind".equals(childTag.getName())) {
                    String bindName = childTag.getAttributeValue("name");
                    if (bindName != null && !bindName.isBlank()) {
                        if (currentShadowed == outerShadowed) {
                            currentShadowed = new HashSet<>(outerShadowed);
                        }
                        currentShadowed.add(bindName.trim());
                    }
                }
            }
        }
        return true;
    }

    private static boolean scanXmlText(@NotNull XmlText xmlText,
                                       @NotNull Set<String> targetNames,
                                       @NotNull Set<String> shadowedNames,
                                       @Nullable String statementId,
                                       @NotNull Set<String> emittedKeys,
                                       @NotNull Processor<UsageLocation> consumer) {
        String hostText = xmlText.getText();
        if (!HashMarkPlaceholderParser.hasPlaceholder(hostText)) {
            return true;
        }
        List<TextRange> sqlRanges = MapperXmlSqlInjector.collectSqlRanges(xmlText);
        int hostLen = hostText.length();
        for (TextRange segRange : sqlRanges) {
            int segStart = Math.max(0, segRange.getStartOffset());
            int segEnd = Math.min(hostLen, segRange.getEndOffset());
            if (segStart >= segEnd) {
                continue;
            }
            String segment = hostText.substring(segStart, segEnd);
            if (!HashMarkPlaceholderParser.hasPlaceholder(segment)) {
                continue;
            }
            if (!collectHashMarkUsagesInText(xmlText, segment, segStart, targetNames,
                shadowedNames, statementId, emittedKeys, consumer)) {
                return false;
            }
        }
        return true;
    }

    private static boolean collectHashMarkUsagesInText(@NotNull PsiElement hostElement,
                                                       @NotNull String text,
                                                       int baseOffset,
                                                       @NotNull Set<String> targetNames,
                                                       @NotNull Set<String> shadowedNames,
                                                       @Nullable String statementId,
                                                       @NotNull Set<String> emittedKeys,
                                                       @NotNull Processor<UsageLocation> consumer) {
        for (HashMarkPlaceholderParser.ParsedPlaceholder parsed : HashMarkPlaceholderParser.parseAllPlaceholders(text)) {
            TextRange varRange = parsed.variableRange();
            if (varRange == null) {
                continue;
            }
            String varExpr = varRange.substring(text);
            String rootName = extractRootIdentifier(varExpr);
            if (rootName == null || shadowedNames.contains(rootName) || !targetNames.contains(rootName)) {
                continue;
            }
            int relStart = baseOffset + varRange.getStartOffset();
            TextRange refRange = new TextRange(relStart, relStart + rootName.length());
            if (!emitLocation(hostElement, refRange, statementId, emittedKeys, consumer)) {
                return false;
            }
        }
        return true;
    }

    private static boolean scanOgnlAttribute(@NotNull XmlTag tag,
                                             @NotNull String attrName,
                                             @NotNull Set<String> targetNames,
                                             @NotNull Set<String> shadowedNames,
                                             @Nullable String statementId,
                                             @NotNull Set<String> emittedKeys,
                                             @NotNull Processor<UsageLocation> consumer) {
        XmlAttribute attr = tag.getAttribute(attrName);
        if (attr == null) {
            return true;
        }
        XmlAttributeValue attrValue = attr.getValueElement();
        if (attrValue == null) {
            return true;
        }
        String text = attrValue.getText();
        if (text == null || text.isEmpty()) {
            return true;
        }

        int offset = 0;
        char quoteChar = 0;
        if (text.startsWith("\"") || text.startsWith("'")) {
            quoteChar = text.charAt(0);
            offset = 1;
        }
        int end = text.length();
        if (quoteChar != 0 && text.endsWith(String.valueOf(quoteChar)) && text.length() > 1) {
            end = text.length() - 1;
        }

        StringBuilder sb = new StringBuilder();
        int startCoords = -1;
        boolean skippingChainedMember = false;

        for (int i = offset; i < end; i++) {
            int skipEnd = OgnlUtils.skipStringLiteral(text, i, end);
            if (skipEnd != -1) {
                if (startCoords != -1) {
                    if (!emitOgnlTokenIfMatched(attrValue, sb.toString(), startCoords, targetNames,
                        shadowedNames, statementId, emittedKeys, consumer)) {
                        return false;
                    }
                    sb.setLength(0);
                    startCoords = -1;
                }
                skippingChainedMember = false;
                i = skipEnd;
                continue;
            }

            char c = text.charAt(i);
            if (skippingChainedMember) {
                if (Character.isJavaIdentifierPart(c) || c == '.') {
                    continue;
                }
                skippingChainedMember = false;
            }

            if (Character.isJavaIdentifierPart(c) || (startCoords != -1 && c == '.') || c == '@') {
                if (startCoords == -1) {
                    startCoords = i;
                }
                sb.append(c);
            } else if (c == '.') {
                skippingChainedMember = true;
            } else {
                if (startCoords != -1) {
                    if (!emitOgnlTokenIfMatched(attrValue, sb.toString(), startCoords, targetNames,
                        shadowedNames, statementId, emittedKeys, consumer)) {
                        return false;
                    }
                    sb.setLength(0);
                    startCoords = -1;
                }
            }
        }
        if (startCoords != -1) {
            return emitOgnlTokenIfMatched(attrValue, sb.toString(), startCoords, targetNames,
                shadowedNames, statementId, emittedKeys, consumer);
        }
        return true;
    }

    private static boolean emitOgnlTokenIfMatched(@NotNull XmlAttributeValue attrValue,
                                                  @NotNull String token,
                                                  int tokenStart,
                                                  @NotNull Set<String> targetNames,
                                                  @NotNull Set<String> shadowedNames,
                                                  @Nullable String statementId,
                                                  @NotNull Set<String> emittedKeys,
                                                  @NotNull Processor<UsageLocation> consumer) {
        if (token.isEmpty() || token.startsWith("@") || OGNL_KEYWORDS.contains(token)) {
            return true;
        }
        String rootName = extractRootIdentifier(token);
        if (rootName == null || shadowedNames.contains(rootName) || !targetNames.contains(rootName)) {
            return true;
        }
        TextRange refRange = new TextRange(tokenStart, tokenStart + rootName.length());
        return emitLocation(attrValue, refRange, statementId, emittedKeys, consumer);
    }

    private static @Nullable String extractRootIdentifier(@NotNull String expression) {
        int len = expression.length();
        if (len == 0 || !Character.isJavaIdentifierStart(expression.charAt(0))) {
            return null;
        }
        int end = 1;
        while (end < len && Character.isJavaIdentifierPart(expression.charAt(end))) {
            end++;
        }
        if (end < len) {
            char next = expression.charAt(end);
            if (next != '.' && next != '[') {
                return null;
            }
        }
        return expression.substring(0, end);
    }

    private static boolean emitLocation(@NotNull PsiElement element,
                                        @NotNull TextRange rangeInElement,
                                        @Nullable String statementId,
                                        @NotNull Set<String> emittedKeys,
                                        @NotNull Processor<UsageLocation> consumer) {
        PsiFile containingFile = element.getContainingFile();
        TextRange elemRange = element.getTextRange();
        if (containingFile == null || elemRange == null) {
            return true;
        }
        int absStart = elemRange.getStartOffset() + rangeInElement.getStartOffset();
        int absEnd = elemRange.getStartOffset() + rangeInElement.getEndOffset();
        String dedupKey = System.identityHashCode(containingFile) + ":" + absStart + ":" + absEnd;
        if (!emittedKeys.add(dedupKey)) {
            return true;
        }
        return consumer.process(new UsageLocation(element, rangeInElement, statementId));
    }

    private static final class MapperParameterUsageReference extends PsiReferenceBase<PsiElement> {
        private final PsiElement targetElement;

        private MapperParameterUsageReference(@NotNull PsiElement element,
                                              @NotNull TextRange rangeInElement,
                                              @NotNull PsiElement targetElement) {
            super(element, rangeInElement, true);
            this.targetElement = targetElement;
        }

        @Override
        public @Nullable PsiElement resolve() {
            return targetElement.isValid() ? targetElement : null;
        }

        @Override
        public PsiElement handleElementRename(@NotNull String newElementName) throws IncorrectOperationException {
            // Keep @Param-bound and synthetic search references safe during Java/Kotlin parameter rename.
            return myElement;
        }
    }
}
