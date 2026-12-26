package com.baomidou.plugin.idea.mybatisx.inspection;

import com.baomidou.plugin.idea.mybatisx.annotation.Annotation;
import com.baomidou.plugin.idea.mybatisx.dom.model.IdDomElement;
import com.baomidou.plugin.idea.mybatisx.dom.model.Mapper;
import com.baomidou.plugin.idea.mybatisx.dom.model.Sql;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.inspection.ParameterCandidateRanker.CandidateSource;
import com.baomidou.plugin.idea.mybatisx.inspection.ParameterCandidateRanker.ParameterCandidate;
import com.baomidou.plugin.idea.mybatisx.util.JavaUtils;
import com.baomidou.plugin.idea.mybatisx.util.MapperUtils;
import com.baomidou.plugin.idea.mybatisx.util.OgnlUtils;
import com.intellij.lang.injection.InjectedLanguageManager;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiArrayType;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiClassType;
import com.intellij.psi.PsiConstantEvaluationHelper;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiLanguageInjectionHost;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.PsiPrimitiveType;
import com.intellij.psi.PsiSubstitutor;
import com.intellij.psi.PsiType;
import com.intellij.psi.PsiTypeParameter;
import com.intellij.psi.PsiTypes;
import com.intellij.psi.PsiWildcardType;
import com.intellij.psi.util.TypeConversionUtil;
import com.intellij.psi.xml.XmlAttribute;
import com.intellij.psi.xml.XmlElement;
import com.intellij.psi.xml.XmlTag;
import com.intellij.util.xml.DomUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.beans.Introspector;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Validates MyBatis parameter references (from {@code #{...}}, {@code ${...}}, and OGNL dynamic tag attributes)
 * against the bound Mapper method parameters, {@code <bind>} variables, and {@code <foreach>} loop variables,
 * and produces ranked replacement candidates from actual available parameters.
 */
public final class MapperParameterValidator {

    private static final int MAX_MESSAGE_SUGGESTIONS = 5;
    private static final double NESTED_PROMOTION_THRESHOLD = 0.45;

    private static final Set<String> OGNL_COLLECTION_SPECIAL_PROPS = Set.of("size", "isEmpty", "empty");
    private static final Set<String> OGNL_MAP_SPECIAL_PROPS = Set.of("size", "isEmpty", "empty", "keys", "values", "entrySet");
    private static final Set<String> OBJECT_METHOD_NAMES = Set.of(
        "getClass", "hashCode", "toString", "equals", "wait", "notify", "notifyAll", "clone", "finalize"
    );

    private MapperParameterValidator() {
    }

    public record ValidationResult(
        boolean valid,
        @Nullable String ownerTypeName,
        @Nullable String failingSegment,
        @NotNull List<ParameterCandidate> suggestions
    ) {
        public static ValidationResult ok() {
            return new ValidationResult(true, null, null, List.of());
        }
    }

    private record PathSegment(@NotNull String name, @NotNull String rawText, int bracketCount) {
    }

    private record UnwrapResult(boolean valid, @Nullable PsiType type) {
    }

    private record MethodWithSubstitutor(@NotNull PsiMethod method, @NotNull PsiSubstitutor substitutor) {
    }

    public record ResolvedExpressionType(
        @NotNull PsiType type,
        @NotNull String canonicalText,
        @Nullable String ownerDisplayName
    ) {
    }

    private record ChainOutcome(
        boolean valid,
        @Nullable String failedPrefix,
        @Nullable PsiType failedOwnerType,
        @Nullable String failedSegment,
        @Nullable PsiType resolvedType,
        @Nullable String ownerLabel
    ) {
        static ChainOutcome ok() {
            return new ChainOutcome(true, null, null, null, null, null);
        }

        static ChainOutcome ok(@Nullable PsiType resolvedType, @Nullable String ownerLabel) {
            return new ChainOutcome(true, null, null, null, resolvedType, ownerLabel);
        }

        static ChainOutcome failed(@NotNull String prefix, @Nullable PsiType ownerType, @NotNull String segment) {
            return new ChainOutcome(false, prefix, ownerType, segment, null, null);
        }
    }

    private record PropertyInfo(@NotNull String name, @Nullable PsiType type) {
    }

    /**
     * Resolves the Java {@link PsiType} and human-readable owner label (e.g. {@code ProductQueryReq.startTime}
     * or {@code UserMapper.selectByTime(startTime)}) for a MyBatis parameter expression in Mapper XML.
     * Returns {@code null} if the expression cannot be resolved to a concrete Java type.
     */
    public static @Nullable ResolvedExpressionType resolveExpressionType(@NotNull PsiElement contextElement,
                                                                         @NotNull String rawExpr) {
        Project project = contextElement.getProject();
        if (DumbService.isDumb(project)) {
            return null;
        }
        String trimmed = rawExpr.trim();
        if (trimmed.isEmpty() || trimmed.startsWith("@")) {
            return null;
        }
        List<PathSegment> segments = parsePathSegments(trimmed);
        if (segments == null || segments.isEmpty()) {
            return null;
        }

        PsiElement xmlContext = unwrapToXmlHost(contextElement);
        String root = segments.get(0).name();
        if ("_databaseId".equals(root)) {
            return null;
        }

        // 1. Local XML scoped variables (<bind>, <foreach>)
        PsiElement bindAttr = OgnlUtils.resolveBindVariable(xmlContext, root);
        if (bindAttr != null) {
            ChainOutcome outcome = validateOnScopedVar(bindAttr, segments, false, project);
            if (outcome.valid() && outcome.resolvedType() != null) {
                return toResolvedExpressionType(outcome.resolvedType(), "<bind> " + trimmed);
            }
        }
        PsiElement foreachAttr = OgnlUtils.resolveForeachVariable(xmlContext, root);
        if (foreachAttr != null) {
            ChainOutcome outcome = validateOnScopedVar(foreachAttr, segments, false, project);
            if (outcome.valid() && outcome.resolvedType() != null) {
                return toResolvedExpressionType(outcome.resolvedType(), "<foreach> " + trimmed);
            }
        }

        // 2. Caller-scoped <foreach>/<bind> when inside a reusable <sql> fragment
        Sql enclosingSql = DomUtil.findDomElement(xmlContext, Sql.class);
        if (enclosingSql != null) {
            List<XmlTag> includeTags = OgnlUtils.findIncludeTagsReferencingSql(enclosingSql, project);
            for (XmlTag includeTag : includeTags) {
                PsiElement callerBind = OgnlUtils.resolveBindVariable(includeTag, root);
                if (callerBind != null) {
                    ChainOutcome outcome = validateOnScopedVar(callerBind, segments, false, project);
                    if (outcome.valid() && outcome.resolvedType() != null) {
                        return toResolvedExpressionType(outcome.resolvedType(), "<bind> " + trimmed);
                    }
                }
                PsiElement callerForeach = OgnlUtils.resolveForeachVariable(includeTag, root);
                if (callerForeach != null) {
                    ChainOutcome outcome = validateOnScopedVar(callerForeach, segments, false, project);
                    if (outcome.valid() && outcome.resolvedType() != null) {
                        return toResolvedExpressionType(outcome.resolvedType(), "<foreach> " + trimmed);
                    }
                }
            }
        }

        // 3. Bound Mapper methods
        List<MethodWithSubstitutor> methods = resolveCandidateMethods(contextElement, xmlContext);
        if ("_parameter".equals(root)) {
            for (MethodWithSubstitutor mws : methods) {
                List<PsiParameter> realParams = OgnlUtils.getRealParameters(mws.method());
                if (realParams.size() == 1 && !hasParamAnnotation(realParams.get(0))) {
                    PsiType singleType = substituteType(realParams.get(0).getType(), mws.substitutor());
                    if (segments.size() == 1 && segments.get(0).bracketCount() == 0 && singleType != null) {
                        return toResolvedExpressionType(singleType, formatMethodParamOwner(mws.method(), "_parameter"));
                    }
                    ChainOutcome outcome = validateChainOnType(
                        singleType, segments.get(0).bracketCount(), segments, 1, "_parameter.", false, project
                    );
                    if (outcome.valid() && outcome.resolvedType() != null) {
                        String owner = outcome.ownerLabel() != null
                            ? outcome.ownerLabel()
                            : formatMethodParamOwner(mws.method(), trimmed);
                        return toResolvedExpressionType(outcome.resolvedType(), owner);
                    }
                }
            }
            return null;
        }

        for (MethodWithSubstitutor mws : methods) {
            ChainOutcome outcome = validateAgainstMethod(mws, segments, false, project);
            if (outcome.valid() && outcome.resolvedType() != null) {
                String owner = outcome.ownerLabel() != null
                    ? outcome.ownerLabel()
                    : formatMethodParamOwner(mws.method(), trimmed);
                return toResolvedExpressionType(outcome.resolvedType(), owner);
            }
        }
        return null;
    }

    private static @NotNull ResolvedExpressionType toResolvedExpressionType(@NotNull PsiType type,
                                                                            @Nullable String ownerLabel) {
        String canonical = type.getCanonicalText();
        return new ResolvedExpressionType(type, canonical, ownerLabel);
    }

    private static @NotNull String formatMethodParamOwner(@NotNull PsiMethod method, @NotNull String expr) {
        PsiClass cls = method.getContainingClass();
        String clsName = cls != null && cls.getName() != null ? cls.getName() + "." : "";
        return clsName + method.getName() + "(" + expr + ")";
    }

    public static @NotNull ValidationResult validate(@NotNull PsiElement contextElement,
                                                     @NotNull String rawExpr,
                                                     boolean allowOgnlMethods,
                                                     boolean isDollarPlaceholder) {
        return validate(contextElement, rawExpr, allowOgnlMethods, isDollarPlaceholder, false);
    }

    public static @NotNull ValidationResult validate(@NotNull PsiElement contextElement,
                                                     @NotNull String rawExpr,
                                                     boolean allowOgnlMethods,
                                                     boolean isDollarPlaceholder,
                                                     boolean preferCollection) {
        Project project = contextElement.getProject();
        if (DumbService.isDumb(project)) {
            return ValidationResult.ok();
        }
        String trimmed = rawExpr.trim();
        if (trimmed.isEmpty() || trimmed.startsWith("@")) {
            return ValidationResult.ok();
        }
        List<PathSegment> segments = parsePathSegments(trimmed);
        if (segments == null || segments.isEmpty()) {
            return ValidationResult.ok();
        }

        PsiElement xmlContext = unwrapToXmlHost(contextElement);
        String root = segments.get(0).name();

        // 1. Built-in MyBatis implicit variables
        if ("_databaseId".equals(root)) {
            return ValidationResult.ok();
        }

        List<MethodWithSubstitutor> methods = resolveCandidateMethods(contextElement, xmlContext);
        Sql enclosingSql = DomUtil.findDomElement(xmlContext, Sql.class);

        if ("_parameter".equals(root)) {
            return validateImplicitParameter(segments, methods, allowOgnlMethods, project);
        }

        // 2. <include><property name="..."/> for ${...} inside <sql>
        if (isDollarPlaceholder && enclosingSql != null && segments.size() == 1) {
            if (findIncludePropertyNames(enclosingSql, project).contains(root)) {
                return ValidationResult.ok();
            }
        }

        // 3. Local XML scoped variables (<bind>, <foreach>)
        ChainOutcome scopedFailure = null;
        PsiElement bindAttr = OgnlUtils.resolveBindVariable(xmlContext, root);
        if (bindAttr != null) {
            ChainOutcome outcome = validateOnScopedVar(bindAttr, segments, allowOgnlMethods, project);
            if (outcome.valid()) {
                return ValidationResult.ok();
            }
            scopedFailure = outcome;
        }
        PsiElement foreachAttr = OgnlUtils.resolveForeachVariable(xmlContext, root);
        if (foreachAttr != null) {
            ChainOutcome outcome = validateOnScopedVar(foreachAttr, segments, allowOgnlMethods, project);
            if (outcome.valid()) {
                return ValidationResult.ok();
            }
            if (scopedFailure == null) {
                scopedFailure = outcome;
            }
        }

        // 4. Caller-scoped <foreach>/<bind> when inside a reusable <sql> fragment
        if (enclosingSql != null) {
            List<XmlTag> includeTags = OgnlUtils.findIncludeTagsReferencingSql(enclosingSql, project);
            for (XmlTag includeTag : includeTags) {
                PsiElement callerBind = OgnlUtils.resolveBindVariable(includeTag, root);
                if (callerBind != null) {
                    ChainOutcome outcome = validateOnScopedVar(callerBind, segments, allowOgnlMethods, project);
                    if (outcome.valid()) {
                        return ValidationResult.ok();
                    }
                }
                PsiElement callerForeach = OgnlUtils.resolveForeachVariable(includeTag, root);
                if (callerForeach != null) {
                    ChainOutcome outcome = validateOnScopedVar(callerForeach, segments, allowOgnlMethods, project);
                    if (outcome.valid()) {
                        return ValidationResult.ok();
                    }
                }
            }
        }

        // 5. If no bound Mapper method could be resolved, avoid false positives (unless a local bind/foreach property failed)
        if (methods.isEmpty()) {
            if (scopedFailure != null) {
                return buildFailureResult(trimmed, segments, scopedFailure, xmlContext, methods, preferCollection, project);
            }
            return ValidationResult.ok();
        }

        // 6. Validate against bound Mapper methods
        ChainOutcome partialFailure = scopedFailure;
        for (MethodWithSubstitutor mws : methods) {
            if (hasUnresolvableParamAnnotation(mws.method(), project)) {
                return ValidationResult.ok();
            }
            ChainOutcome outcome = validateAgainstMethod(mws, segments, allowOgnlMethods, project);
            if (outcome.valid()) {
                return ValidationResult.ok();
            }
            if (partialFailure == null && outcome.failedOwnerType() != null) {
                partialFailure = outcome;
            }
        }

        return buildFailureResult(trimmed, segments, partialFailure, xmlContext, methods, preferCollection, project);
    }

    /**
     * Validates a placeholder variable inside a Java/Kotlin annotation method directly
     * (without XML {@code <bind>} / {@code <foreach>} tags).
     */
    public static @NotNull ValidationResult validateForMethod(@NotNull PsiMethod psiMethod,
                                                              @NotNull PsiElement contextElement,
                                                              @NotNull String rawExpr,
                                                              boolean allowOgnlMethods,
                                                              boolean isDollarPlaceholder) {
        Project project = contextElement.getProject();
        if (DumbService.isDumb(project)) {
            return ValidationResult.ok();
        }
        String trimmed = rawExpr.trim();
        if (trimmed.isEmpty() || trimmed.startsWith("@")) {
            return ValidationResult.ok();
        }
        List<PathSegment> segments = parsePathSegments(trimmed);
        if (segments == null || segments.isEmpty()) {
            return ValidationResult.ok();
        }
        String root = segments.get(0).name();
        if ("_databaseId".equals(root)) {
            return ValidationResult.ok();
        }

        List<MethodWithSubstitutor> methods = List.of(new MethodWithSubstitutor(psiMethod, PsiSubstitutor.EMPTY));
        if ("_parameter".equals(root)) {
            return validateImplicitParameter(segments, methods, allowOgnlMethods, project);
        }
        if (hasUnresolvableParamAnnotation(psiMethod, project)) {
            return ValidationResult.ok();
        }
        ChainOutcome outcome = validateAgainstMethod(methods.get(0), segments, allowOgnlMethods, project);
        if (outcome.valid()) {
            return ValidationResult.ok();
        }
        return buildFailureResult(trimmed, segments, outcome.failedOwnerType() != null ? outcome : null,
            null, methods, false, project);
    }

    /**
     * Returns {@code true} when an OGNL reference in {@code <if test>} / {@code <foreach collection>} / {@code <bind value>}
     * should be treated as soft (e.g. {@code _parameter}, {@code _databaseId}, {@code Map}/{@code Object} parameter,
     * dynamic property, or no bound Mapper method).
     */
    public static boolean isImplicitOrDynamicAllowed(@NotNull PsiElement contextElement, @NotNull String rawExpr) {
        Project project = contextElement.getProject();
        if (DumbService.isDumb(project)) {
            return true;
        }
        String trimmed = rawExpr.trim();
        if (trimmed.isEmpty() || trimmed.startsWith("@")) {
            return true;
        }
        ValidationResult result = validate(contextElement, trimmed, true, false, false);
        return result.valid();
    }

    /**
     * Builds an XML-entity-safe error description for {@link com.intellij.codeInspection.ProblemDescriptor}.
     */
    public static @NotNull String buildErrorMessage(@NotNull String rawExpr, @NotNull ValidationResult result) {
        String safeExpr = StringUtil.escapeXmlEntities(rawExpr);
        List<ParameterCandidate> suggestions = result.suggestions();
        if (result.ownerTypeName() != null && result.failingSegment() != null) {
            String safeSeg = StringUtil.escapeXmlEntities(result.failingSegment());
            String safeOwner = StringUtil.escapeXmlEntities(result.ownerTypeName());
            if (!suggestions.isEmpty()) {
                return MybatisXBundle.message(
                    "mapperXml.inspection.unresolvedParam.message.propertyWithSuggestions",
                    safeSeg,
                    safeOwner,
                    formatSuggestionPreview(suggestions)
                );
            }
            return MybatisXBundle.message(
                "mapperXml.inspection.unresolvedParam.message.property",
                safeSeg,
                safeOwner
            );
        }
        if (!suggestions.isEmpty()) {
            return MybatisXBundle.message(
                "mapperXml.inspection.unresolvedParam.message.withSuggestions",
                safeExpr,
                formatSuggestionPreview(suggestions)
            );
        }
        return MybatisXBundle.message(
            "mapperXml.inspection.unresolvedParam.message.noParams",
            safeExpr
        );
    }

    private static @NotNull String formatSuggestionPreview(@NotNull List<ParameterCandidate> suggestions) {
        int limit = Math.min(MAX_MESSAGE_SUGGESTIONS, suggestions.size());
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < limit; i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(StringUtil.escapeXmlEntities(suggestions.get(i).path()));
        }
        if (suggestions.size() > limit) {
            sb.append(", ...");
        }
        return sb.toString();
    }

    private static @NotNull ValidationResult validateImplicitParameter(@NotNull List<PathSegment> segments,
                                                                       @NotNull List<MethodWithSubstitutor> methods,
                                                                       boolean allowOgnlMethods,
                                                                       @NotNull Project project) {
        if (segments.size() == 1 || methods.isEmpty()) {
            return ValidationResult.ok();
        }
        ChainOutcome partialFailure = null;
        for (MethodWithSubstitutor mws : methods) {
            List<PsiParameter> realParams = OgnlUtils.getRealParameters(mws.method());
            if (realParams.size() != 1 || hasParamAnnotation(realParams.get(0))) {
                // Multi-param or @Param wraps parameters into a ParamMap (Map)
                return ValidationResult.ok();
            }
            PsiType singleType = substituteType(realParams.get(0).getType(), mws.substitutor());
            ChainOutcome outcome = validateChainOnType(singleType, segments.get(0).bracketCount(), segments, 1, "_parameter.", allowOgnlMethods, project);
            if (outcome.valid()) {
                return ValidationResult.ok();
            }
            if (partialFailure == null && outcome.failedOwnerType() != null) {
                partialFailure = outcome;
            }
        }
        if (partialFailure != null) {
            return buildFailureResult(joinSegments(segments), segments, partialFailure, null, methods, false, project);
        }
        return ValidationResult.ok();
    }

    private static @NotNull ChainOutcome validateOnScopedVar(@NotNull PsiElement attrValue,
                                                             @NotNull List<PathSegment> segments,
                                                             boolean allowOgnlMethods,
                                                             @NotNull Project project) {
        PsiType varType = OgnlUtils.getType(attrValue);
        if (segments.size() == 1 && segments.get(0).bracketCount() == 0) {
            return ChainOutcome.ok(varType, segments.get(0).name());
        }
        if (isDynamicType(varType, project)) {
            return ChainOutcome.ok();
        }
        return validateChainOnType(
            varType,
            segments.get(0).bracketCount(),
            segments,
            1,
            segments.get(0).rawText() + ".",
            allowOgnlMethods,
            project
        );
    }

    private static @NotNull ChainOutcome validateAgainstMethod(@NotNull MethodWithSubstitutor mws,
                                                               @NotNull List<PathSegment> segments,
                                                               boolean allowOgnlMethods,
                                                               @NotNull Project project) {
        PsiMethod method = mws.method();
        PsiSubstitutor substitutor = mws.substitutor();
        List<PsiParameter> realParams = OgnlUtils.getRealParameters(method);
        if (realParams.isEmpty()) {
            return ChainOutcome.failed("", null, segments.get(0).name());
        }

        PsiConstantEvaluationHelper evalHelper = JavaPsiFacade.getInstance(project).getConstantEvaluationHelper();
        int paramCount = realParams.size();
        PathSegment rootSeg = segments.get(0);
        String rootName = rootSeg.name();

        // Single unannotated Map / Object / unresolved parameter accepts any property name dynamically
        if (paramCount == 1 && !hasParamAnnotation(realParams.get(0))) {
            PsiType singleType = substituteType(realParams.get(0).getType(), substitutor);
            if (isDynamicType(singleType, project)) {
                return ChainOutcome.ok();
            }
        }

        ChainOutcome bestFailure = null;
        for (int i = 0; i < paramCount; i++) {
            PsiParameter param = realParams.get(i);
            PsiType paramType = substituteType(param.getType(), substitutor);
            PsiAnnotation paramAnno = param.getAnnotation(Annotation.PARAM.getQualifiedName());
            String paramAlias = "param" + (i + 1);
            String argAlias = "arg" + i;

            if (paramAnno != null) {
                String annoName = OgnlUtils.extractParamValue(paramAnno, evalHelper);
                if (Objects.equals(annoName, rootName) || paramAlias.equals(rootName)) {
                    ChainOutcome outcome = validateChainOnType(
                        paramType, rootSeg.bracketCount(), segments, 1, rootSeg.rawText() + ".", allowOgnlMethods, project
                    );
                    if (outcome.valid()) {
                        String owner = outcome.ownerLabel() != null
                            ? outcome.ownerLabel()
                            : formatMethodParamOwner(method, annoName != null ? annoName : rootName);
                        return ChainOutcome.ok(outcome.resolvedType(), owner);
                    }
                    if (bestFailure == null) {
                        bestFailure = outcome;
                    }
                }
            } else {
                boolean matchedDirectly = Objects.equals(param.getName(), rootName)
                    || paramAlias.equals(rootName)
                    || argAlias.equals(rootName);
                if (!matchedDirectly && paramCount == 1) {
                    if (("list".equals(rootName) && OgnlUtils.isTypeOrInheritor(paramType, "java.util.List", project))
                        || ("collection".equals(rootName) && isCollectionOrIterable(paramType, project))
                        || ("array".equals(rootName) && paramType instanceof PsiArrayType)) {
                        matchedDirectly = true;
                    }
                }

                if (matchedDirectly) {
                    ChainOutcome outcome = validateChainOnType(
                        paramType, rootSeg.bracketCount(), segments, 1, rootSeg.rawText() + ".", allowOgnlMethods, project
                    );
                    if (outcome.valid()) {
                        String owner = outcome.ownerLabel() != null
                            ? outcome.ownerLabel()
                            : formatMethodParamOwner(method, param.getName());
                        return ChainOutcome.ok(outcome.resolvedType(), owner);
                    }
                    if (bestFailure == null) {
                        bestFailure = outcome;
                    }
                }

                if (paramCount == 1 && isPojoType(paramType, project)) {
                    ChainOutcome directFieldOutcome = validateChainOnType(
                        paramType, 0, segments, 0, "", allowOgnlMethods, project
                    );
                    if (directFieldOutcome.valid()) {
                        return directFieldOutcome;
                    }
                    // Record partial match only when at least the first property on the POJO resolved (e.g. "addr.ciity")
                    if (bestFailure == null
                        && directFieldOutcome.failedPrefix() != null
                        && !directFieldOutcome.failedPrefix().isEmpty()) {
                        bestFailure = directFieldOutcome;
                    }
                }
            }
        }

        return bestFailure != null ? bestFailure : ChainOutcome.failed("", null, rootName);
    }

    private static @NotNull ChainOutcome validateChainOnType(@Nullable PsiType startType,
                                                             int startBrackets,
                                                             @NotNull List<PathSegment> segments,
                                                             int startIndex,
                                                             @NotNull String initialPrefix,
                                                             boolean allowOgnlMethods,
                                                             @NotNull Project project) {
        PsiType currentType = startType;
        if (startBrackets > 0) {
            UnwrapResult unwrapped = unwrapBrackets(currentType, startBrackets, project);
            if (!unwrapped.valid()) {
                return ChainOutcome.failed(initialPrefix, startType, segments.get(Math.max(0, startIndex - 1)).name());
            }
            currentType = unwrapped.type();
        }
        StringBuilder prefix = new StringBuilder(initialPrefix);
        String lastOwnerLabel = null;
        for (int i = startIndex; i < segments.size(); i++) {
            if (isDynamicType(currentType, project)) {
                return ChainOutcome.ok();
            }
            PathSegment seg = segments.get(i);
            String ownerPresentable = currentType != null ? currentType.getPresentableText() : null;
            MemberResolution res = resolveMember(currentType, seg.name(), allowOgnlMethods, project);
            if (!res.found) {
                return ChainOutcome.failed(prefix.toString(), currentType, seg.name());
            }
            if (ownerPresentable != null && !ownerPresentable.isBlank()) {
                lastOwnerLabel = ownerPresentable + "." + seg.name();
            }
            currentType = res.type;
            if (seg.bracketCount() > 0) {
                UnwrapResult unwrapped = unwrapBrackets(currentType, seg.bracketCount(), project);
                if (!unwrapped.valid()) {
                    return ChainOutcome.failed(prefix.toString(), currentType, seg.name());
                }
                currentType = unwrapped.type();
            }
            prefix.append(seg.rawText()).append('.');
        }
        return ChainOutcome.ok(currentType, lastOwnerLabel);
    }

    private static @NotNull UnwrapResult unwrapBrackets(@Nullable PsiType type, int count, @NotNull Project project) {
        PsiType current = type;
        for (int k = 0; k < count; k++) {
            if (isDynamicType(current, project)) {
                return new UnwrapResult(true, null); // Dynamic -> any deeper access accepted
            }
            if (current instanceof PsiArrayType arrayType) {
                current = arrayType.getComponentType();
            } else if (isCollectionOrIterable(current, project)
                || OgnlUtils.isTypeOrInheritor(current, "java.util.Map", project)) {
                current = OgnlUtils.extractComponentType(current, project);
            } else {
                return new UnwrapResult(false, null);
            }
        }
        return new UnwrapResult(true, current);
    }

    private record MemberResolution(boolean found, @Nullable PsiType type) {
    }

    private static @NotNull MemberResolution resolveMember(@Nullable PsiType type,
                                                           @NotNull String memberName,
                                                           boolean allowOgnlMethods,
                                                           @NotNull Project project) {
        if (isDynamicType(type, project)) {
            return new MemberResolution(true, null);
        }
        if (type instanceof PsiArrayType) {
            if ("length".equals(memberName)) {
                return new MemberResolution(true, PsiTypes.intType());
            }
            return new MemberResolution(false, null);
        }
        PsiClassType classType = unwrapToClassType(type);
        if (classType == null) {
            return new MemberResolution(false, null);
        }
        PsiClassType.ClassResolveResult resolveResult = classType.resolveGenerics();
        PsiClass psiClass = resolveResult.getElement();
        if (psiClass == null) {
            return new MemberResolution(true, null);
        }
        PsiSubstitutor classSubstitutor = resolveResult.getSubstitutor();

        // 1. Instance fields (including inherited & record components & Lombok fields)
        for (PsiField field : psiClass.getAllFields()) {
            if (field.hasModifierProperty(PsiModifier.STATIC)) {
                continue;
            }
            if (Objects.equals(field.getName(), memberName)) {
                PsiType fieldType = substituteMemberType(field.getType(), field.getContainingClass(), psiClass, classSubstitutor);
                return new MemberResolution(true, fieldType);
            }
        }

        // 2. JavaBean getters (getXxx / isXxx) and Java record accessors
        String capitalized = Character.toUpperCase(memberName.charAt(0)) + memberName.substring(1);
        for (PsiMethod method : psiClass.getAllMethods()) {
            if (method.isConstructor() || method.hasModifierProperty(PsiModifier.STATIC)
                || method.hasModifierProperty(PsiModifier.PRIVATE)) {
                continue;
            }
            PsiClass owner = method.getContainingClass();
            if (owner != null && "java.lang.Object".equals(owner.getQualifiedName())) {
                continue;
            }
            if (method.getParameterList().getParametersCount() == 0 && !PsiTypes.voidType().equals(method.getReturnType())) {
                String mName = method.getName();
                boolean getterMatch = ("get" + capitalized).equals(mName)
                    || (("is" + capitalized).equals(mName) && isBooleanType(method.getReturnType()))
                    || (psiClass.isRecord() && memberName.equals(mName))
                    || Objects.equals(extractGetterPropertyName(method), memberName);
                if (getterMatch) {
                    PsiType retType = substituteMemberType(method.getReturnType(), owner, psiClass, classSubstitutor);
                    return new MemberResolution(true, retType);
                }
            }
        }

        // 3. OGNL methods & special properties (in <if test>, <when test>, <bind value>, ${...})
        if (allowOgnlMethods) {
            PsiMethod[] namedMethods = psiClass.findMethodsByName(memberName, true);
            for (PsiMethod m : namedMethods) {
                if (!m.hasModifierProperty(PsiModifier.STATIC) && !m.hasModifierProperty(PsiModifier.PRIVATE)) {
                    PsiType retType = substituteMemberType(m.getReturnType(), m.getContainingClass(), psiClass, classSubstitutor);
                    return new MemberResolution(true, retType);
                }
            }
            if (OGNL_COLLECTION_SPECIAL_PROPS.contains(memberName) && isCollectionOrIterable(type, project)) {
                PsiType propType = "size".equals(memberName) ? PsiTypes.intType() : PsiTypes.booleanType();
                return new MemberResolution(true, propType);
            }
            if (OGNL_MAP_SPECIAL_PROPS.contains(memberName) && OgnlUtils.isTypeOrInheritor(type, "java.util.Map", project)) {
                PsiType propType = "size".equals(memberName) ? PsiTypes.intType()
                    : ("isEmpty".equals(memberName) || "empty".equals(memberName)) ? PsiTypes.booleanType() : null;
                return new MemberResolution(true, propType);
            }
            if (("empty".equals(memberName) || "isEmpty".equals(memberName) || "length".equals(memberName))
                && "java.lang.String".equals(psiClass.getQualifiedName())) {
                return new MemberResolution(true, "length".equals(memberName) ? PsiTypes.intType() : PsiTypes.booleanType());
            }
        }

        return new MemberResolution(false, null);
    }

    private static @NotNull ValidationResult buildFailureResult(@NotNull String rawExpr,
                                                                @NotNull List<PathSegment> segments,
                                                                @Nullable ChainOutcome partialFailure,
                                                                @Nullable PsiElement xmlContext,
                                                                @NotNull List<MethodWithSubstitutor> methods,
                                                                boolean preferCollection,
                                                                @NotNull Project project) {
        Map<String, ParameterCandidate> candidateMap = new LinkedHashMap<>();
        String ownerTypeName = null;
        String failingSegment = null;

        if (partialFailure != null && partialFailure.failedOwnerType() != null && partialFailure.failedSegment() != null) {
            ownerTypeName = partialFailure.failedOwnerType().getPresentableText();
            failingSegment = partialFailure.failedSegment();
            String prefix = partialFailure.failedPrefix() != null ? partialFailure.failedPrefix() : "";

            // 1. All accessible properties of the resolved prefix owner type
            for (PropertyInfo prop : collectProperties(partialFailure.failedOwnerType(), project)) {
                String path = prefix + prop.name();
                String typeText = prop.type() != null ? prop.type().getPresentableText() : null;
                boolean collLike = isCollectionOrArrayOrMap(prop.type(), project);
                candidateMap.putIfAbsent(path, new ParameterCandidate(path, typeText, CandidateSource.POJO_PROPERTY, collLike));
            }
            // 2. Also include top-level parameters in case the user mistakenly prefixed a top-level param
            collectTopLevelCandidates(rawExpr, segments, xmlContext, methods, false, candidateMap, project);
        } else {
            // Root failed
            if (segments.size() > 1) {
                failingSegment = segments.get(segments.size() - 1).name();
            }
            collectTopLevelCandidates(rawExpr, segments, xmlContext, methods, true, candidateMap, project);
        }

        List<ParameterCandidate> ranked = ParameterCandidateRanker.rank(
            rawExpr, candidateMap.values(), failingSegment, preferCollection
        );
        return new ValidationResult(false, ownerTypeName, failingSegment, ranked);
    }

    private static void collectTopLevelCandidates(@NotNull String rawExpr,
                                                  @NotNull List<PathSegment> segments,
                                                  @Nullable PsiElement xmlContext,
                                                  @NotNull List<MethodWithSubstitutor> methods,
                                                  boolean includeSmartNested,
                                                  @NotNull Map<String, ParameterCandidate> out,
                                                  @NotNull Project project) {
        PsiConstantEvaluationHelper evalHelper = JavaPsiFacade.getInstance(project).getConstantEvaluationHelper();

        // 1. Visible <foreach> loop variables
        if (xmlContext != null) {
            for (XmlTag foreachTag : OgnlUtils.findVisibleForeachTags(xmlContext)) {
                addForeachCandidate(foreachTag, "item", "foreach item", rawExpr, segments, includeSmartNested, out, project);
                addForeachCandidate(foreachTag, "index", "foreach index", rawExpr, segments, false, out, project);
            }
            // 2. Visible <bind> variables
            for (XmlTag bindTag : OgnlUtils.findVisibleBindTags(xmlContext)) {
                String bindName = bindTag.getAttributeValue("name");
                if (bindName != null && !bindName.isBlank()) {
                    XmlAttribute nameAttr = bindTag.getAttribute("name");
                    PsiType bindType = nameAttr != null && nameAttr.getValueElement() != null
                        ? OgnlUtils.getType(nameAttr.getValueElement())
                        : null;
                    String typeText = bindType != null ? bindType.getPresentableText() : "bind";
                    out.putIfAbsent(bindName, new ParameterCandidate(
                        bindName, typeText, CandidateSource.BIND, isCollectionOrArrayOrMap(bindType, project)
                    ));
                }
            }
        }

        // 3. Bound Mapper method parameters
        List<ParamEntry> pojoParamEntries = new ArrayList<>();
        boolean hasDirectScalarOrSimpleParam = false;

        for (MethodWithSubstitutor mws : methods) {
            List<PsiParameter> realParams = OgnlUtils.getRealParameters(mws.method());
            int paramCount = realParams.size();
            for (PsiParameter param : realParams) {
                PsiType paramType = substituteType(param.getType(), mws.substitutor());
                String typeText = paramType != null ? paramType.getPresentableText() : null;
                boolean collLike = isCollectionOrArrayOrMap(paramType, project);
                PsiAnnotation paramAnno = param.getAnnotation(Annotation.PARAM.getQualifiedName());

                if (paramAnno != null) {
                    String annoName = OgnlUtils.extractParamValue(paramAnno, evalHelper);
                    if (annoName != null && !annoName.isBlank()) {
                        out.putIfAbsent(annoName, new ParameterCandidate(annoName, typeText, CandidateSource.PARAMETER, collLike));
                        if (isPojoType(paramType, project)) {
                            pojoParamEntries.add(new ParamEntry(annoName, paramType));
                        } else {
                            hasDirectScalarOrSimpleParam = true;
                        }
                    }
                } else if (paramCount == 1) {
                    if (isPojoType(paramType, project)) {
                        for (PropertyInfo prop : collectProperties(paramType, project)) {
                            String propTypeText = prop.type() != null ? prop.type().getPresentableText() : null;
                            out.putIfAbsent(prop.name(), new ParameterCandidate(
                                prop.name(),
                                propTypeText,
                                CandidateSource.POJO_PROPERTY,
                                isCollectionOrArrayOrMap(prop.type(), project)
                            ));
                        }
                        if (segments.size() > 1) {
                            pojoParamEntries.add(new ParamEntry(param.getName(), paramType));
                        }
                    } else if (OgnlUtils.isTypeOrInheritor(paramType, "java.util.List", project)) {
                        out.putIfAbsent("list", new ParameterCandidate("list", typeText, CandidateSource.PARAMETER, true));
                        if (!"list".equals(param.getName())) {
                            out.putIfAbsent(param.getName(), new ParameterCandidate(param.getName(), typeText, CandidateSource.PARAMETER, true));
                        }
                        hasDirectScalarOrSimpleParam = true;
                    } else if (isCollectionOrIterable(paramType, project)) {
                        out.putIfAbsent("collection", new ParameterCandidate("collection", typeText, CandidateSource.PARAMETER, true));
                        if (!"collection".equals(param.getName())) {
                            out.putIfAbsent(param.getName(), new ParameterCandidate(param.getName(), typeText, CandidateSource.PARAMETER, true));
                        }
                        hasDirectScalarOrSimpleParam = true;
                    } else if (paramType instanceof PsiArrayType) {
                        out.putIfAbsent("array", new ParameterCandidate("array", typeText, CandidateSource.PARAMETER, true));
                        if (!"array".equals(param.getName())) {
                            out.putIfAbsent(param.getName(), new ParameterCandidate(param.getName(), typeText, CandidateSource.PARAMETER, true));
                        }
                        hasDirectScalarOrSimpleParam = true;
                    } else {
                        out.putIfAbsent(param.getName(), new ParameterCandidate(param.getName(), typeText, CandidateSource.PARAMETER, collLike));
                        hasDirectScalarOrSimpleParam = true;
                    }
                } else {
                    out.putIfAbsent(param.getName(), new ParameterCandidate(param.getName(), typeText, CandidateSource.PARAMETER, collLike));
                    if (isPojoType(paramType, project)) {
                        pojoParamEntries.add(new ParamEntry(param.getName(), paramType));
                    } else {
                        hasDirectScalarOrSimpleParam = true;
                    }
                }
            }
        }

        // 4. Smart nested property suggestions (e.g. "subjectNo" -> "req.subjectNo", or "reqq.subjectNo" -> "req.subjectNo")
        if (includeSmartNested && !pojoParamEntries.isEmpty()) {
            if (segments.size() > 1) {
                String restPath = joinSegmentsFrom(segments, 1);
                List<PathSegment> restSegments = segments.subList(1, segments.size());
                for (ParamEntry entry : pojoParamEntries) {
                    ChainOutcome restOutcome = validateChainOnType(entry.type(), 0, restSegments, 0, "", true, project);
                    if (restOutcome.valid()) {
                        String full = entry.name() + "." + restPath;
                        out.putIfAbsent(full, new ParameterCandidate(full, null, CandidateSource.POJO_PROPERTY, false));
                    }
                }
            } else {
                boolean includeAllNested = !hasDirectScalarOrSimpleParam && pojoParamEntries.size() == 1;
                for (ParamEntry entry : pojoParamEntries) {
                    for (PropertyInfo prop : collectProperties(entry.type(), project)) {
                        if (includeAllNested || ParameterCandidateRanker.nameDistance(rawExpr, prop.name()) <= NESTED_PROMOTION_THRESHOLD) {
                            String full = entry.name() + "." + prop.name();
                            String propTypeText = prop.type() != null ? prop.type().getPresentableText() : null;
                            out.putIfAbsent(full, new ParameterCandidate(
                                full, propTypeText, CandidateSource.NESTED_PROPERTY, isCollectionOrArrayOrMap(prop.type(), project)
                            ));
                        }
                    }
                }
            }
        }
    }

    private static void addForeachCandidate(@NotNull XmlTag foreachTag,
                                            @NotNull String attrName,
                                            @NotNull String fallbackType,
                                            @NotNull String rawExpr,
                                            @NotNull List<PathSegment> segments,
                                            boolean includeSmartNested,
                                            @NotNull Map<String, ParameterCandidate> out,
                                            @NotNull Project project) {
        String varName = foreachTag.getAttributeValue(attrName);
        if (varName == null || varName.isBlank()) {
            return;
        }
        XmlAttribute attr = foreachTag.getAttribute(attrName);
        PsiType varType = attr != null && attr.getValueElement() != null
            ? OgnlUtils.getType(attr.getValueElement())
            : null;
        String typeText = varType != null ? varType.getPresentableText() : fallbackType;
        out.putIfAbsent(varName, new ParameterCandidate(
            varName, typeText, CandidateSource.FOREACH, isCollectionOrArrayOrMap(varType, project)
        ));
        if (includeSmartNested && varType != null && isPojoType(varType, project)) {
            if (segments.size() == 1) {
                for (PropertyInfo prop : collectProperties(varType, project)) {
                    if (ParameterCandidateRanker.nameDistance(rawExpr, prop.name()) <= NESTED_PROMOTION_THRESHOLD) {
                        String full = varName + "." + prop.name();
                        String propTypeText = prop.type() != null ? prop.type().getPresentableText() : null;
                        out.putIfAbsent(full, new ParameterCandidate(
                            full, propTypeText, CandidateSource.NESTED_PROPERTY, isCollectionOrArrayOrMap(prop.type(), project)
                        ));
                    }
                }
            }
        }
    }

    private record ParamEntry(@NotNull String name, @Nullable PsiType type) {
    }

    private static @NotNull List<PropertyInfo> collectProperties(@Nullable PsiType type, @NotNull Project project) {
        PsiClassType classType = unwrapToClassType(type);
        if (classType == null) {
            return List.of();
        }
        PsiClassType.ClassResolveResult resolveResult = classType.resolveGenerics();
        PsiClass psiClass = resolveResult.getElement();
        if (psiClass == null) {
            return List.of();
        }
        PsiSubstitutor classSubstitutor = resolveResult.getSubstitutor();
        Map<String, PropertyInfo> props = new LinkedHashMap<>();

        for (PsiField field : psiClass.getAllFields()) {
            if (field.hasModifierProperty(PsiModifier.STATIC)) {
                continue;
            }
            PsiClass owner = field.getContainingClass();
            if (owner != null && "java.lang.Object".equals(owner.getQualifiedName())) {
                continue;
            }
            String name = field.getName();
            if (name.isEmpty() || name.startsWith("$")) {
                continue;
            }
            PsiType fieldType = substituteMemberType(field.getType(), owner, psiClass, classSubstitutor);
            props.putIfAbsent(name, new PropertyInfo(name, fieldType));
        }

        for (PsiMethod method : psiClass.getAllMethods()) {
            if (method.isConstructor() || method.hasModifierProperty(PsiModifier.STATIC)
                || method.hasModifierProperty(PsiModifier.PRIVATE)) {
                continue;
            }
            PsiClass owner = method.getContainingClass();
            if (owner != null && "java.lang.Object".equals(owner.getQualifiedName())) {
                continue;
            }
            if (method.getParameterList().getParametersCount() != 0 || PsiTypes.voidType().equals(method.getReturnType())) {
                continue;
            }
            String propName = extractGetterPropertyName(method);
            if (propName != null && !propName.isEmpty() && !propName.startsWith("$")) {
                PsiType retType = substituteMemberType(method.getReturnType(), owner, psiClass, classSubstitutor);
                props.putIfAbsent(propName, new PropertyInfo(propName, retType));
            }
        }

        return new ArrayList<>(props.values());
    }

    private static @Nullable String extractGetterPropertyName(@NotNull PsiMethod method) {
        String name = method.getName();
        if (OBJECT_METHOD_NAMES.contains(name)) {
            return null;
        }
        if (name.startsWith("get") && name.length() > 3 && Character.isUpperCase(name.charAt(3))) {
            return Introspector.decapitalize(name.substring(3));
        }
        if (name.startsWith("is") && name.length() > 2 && Character.isUpperCase(name.charAt(2))
            && isBooleanType(method.getReturnType())) {
            return Introspector.decapitalize(name.substring(2));
        }
        return null;
    }

    private static @NotNull List<MethodWithSubstitutor> resolveCandidateMethods(@NotNull PsiElement contextElement,
                                                                                @NotNull PsiElement xmlContext) {
        Project project = contextElement.getProject();
        List<PsiMethod> rawMethods = new ArrayList<>(OgnlUtils.findCandidatePsiMethods(contextElement));
        Mapper mapper = DomUtil.findDomElement(xmlContext, Mapper.class);
        PsiClass mapperClass = mapper != null ? mapper.getNamespace().getValue() : null;

        if (rawMethods.isEmpty() && mapper != null) {
            IdDomElement idDom = DomUtil.findDomElement(xmlContext, IdDomElement.class);
            if (idDom != null && !(idDom instanceof Sql)) {
                String stmtId = MapperUtils.getId(idDom);
                if (stmtId != null && !stmtId.isBlank()) {
                    JavaUtils.findMethods(project, MapperUtils.getNamespace(mapper), stmtId)
                        .ifPresent(arr -> Collections.addAll(rawMethods, arr));
                }
            }
        }

        if (rawMethods.isEmpty()) {
            return List.of();
        }
        List<MethodWithSubstitutor> result = new ArrayList<>(rawMethods.size());
        Set<PsiMethod> seen = new LinkedHashSet<>();
        for (PsiMethod method : rawMethods) {
            if (!seen.add(method)) {
                continue;
            }
            PsiSubstitutor substitutor = PsiSubstitutor.EMPTY;
            PsiClass ownerClass = method.getContainingClass();
            if (mapperClass != null && ownerClass != null
                && !mapperClass.isEquivalentTo(ownerClass)
                && mapperClass.isInheritor(ownerClass, true)) {
                substitutor = TypeConversionUtil.getSuperClassSubstitutor(ownerClass, mapperClass, PsiSubstitutor.EMPTY);
            }
            result.add(new MethodWithSubstitutor(method, substitutor));
        }
        return result;
    }

    private static @NotNull Set<String> findIncludePropertyNames(@NotNull Sql sql, @NotNull Project project) {
        Set<String> names = new LinkedHashSet<>();
        for (XmlTag includeTag : OgnlUtils.findIncludeTagsReferencingSql(sql, project)) {
            for (XmlTag child : includeTag.getSubTags()) {
                if ("property".equalsIgnoreCase(child.getName())) {
                    String propName = child.getAttributeValue("name");
                    if (propName != null && !propName.isBlank()) {
                        names.add(propName.trim());
                    }
                }
            }
        }
        return names;
    }

    private static boolean hasParamAnnotation(@NotNull PsiParameter parameter) {
        return parameter.getAnnotation(Annotation.PARAM.getQualifiedName()) != null;
    }

    private static boolean hasUnresolvableParamAnnotation(@NotNull PsiMethod method, @NotNull Project project) {
        PsiConstantEvaluationHelper evalHelper = JavaPsiFacade.getInstance(project).getConstantEvaluationHelper();
        for (PsiParameter param : OgnlUtils.getRealParameters(method)) {
            PsiAnnotation anno = param.getAnnotation(Annotation.PARAM.getQualifiedName());
            if (anno != null) {
                String value = OgnlUtils.extractParamValue(anno, evalHelper);
                if (value == null || value.isBlank()) {
                    return true;
                }
            }
        }
        return false;
    }

    private static @Nullable PsiType substituteType(@Nullable PsiType type, @NotNull PsiSubstitutor substitutor) {
        if (type == null || substitutor == PsiSubstitutor.EMPTY) {
            return type;
        }
        PsiType substituted = substitutor.substitute(type);
        return substituted != null ? substituted : type;
    }

    private static @Nullable PsiType substituteMemberType(@Nullable PsiType memberType,
                                                          @Nullable PsiClass memberOwner,
                                                          @NotNull PsiClass resolvedClass,
                                                          @NotNull PsiSubstitutor classSubstitutor) {
        if (memberType == null) {
            return null;
        }
        PsiSubstitutor effective = classSubstitutor;
        if (memberOwner != null && !resolvedClass.isEquivalentTo(memberOwner) && resolvedClass.isInheritor(memberOwner, true)) {
            effective = TypeConversionUtil.getSuperClassSubstitutor(memberOwner, resolvedClass, classSubstitutor);
        }
        PsiType substituted = effective.substitute(memberType);
        return substituted != null ? substituted : memberType;
    }

    private static @Nullable PsiClassType unwrapToClassType(@Nullable PsiType type) {
        if (type instanceof PsiWildcardType wildcard) {
            return wildcard.isExtends() ? unwrapToClassType(wildcard.getExtendsBound()) : null;
        }
        if (type instanceof PsiClassType classType) {
            PsiClass resolved = classType.resolve();
            if (resolved instanceof PsiTypeParameter tp) {
                PsiClassType[] bounds = tp.getExtendsListTypes();
                if (bounds.length > 0) {
                    return bounds[0];
                }
                return null;
            }
            return classType;
        }
        return null;
    }

    private static boolean isDynamicType(@Nullable PsiType type, @NotNull Project project) {
        if (type == null) {
            return true;
        }
        if (type instanceof PsiWildcardType wildcard) {
            return !wildcard.isExtends() || isDynamicType(wildcard.getExtendsBound(), project);
        }
        if (type instanceof PsiPrimitiveType || type instanceof PsiArrayType) {
            return false;
        }
        if (type instanceof PsiClassType classType) {
            PsiClass resolved = classType.resolve();
            if (resolved == null) {
                return true;
            }
            if (resolved instanceof PsiTypeParameter tp) {
                PsiClassType[] bounds = tp.getExtendsListTypes();
                if (bounds.length == 0) {
                    return true;
                }
                return isDynamicType(bounds[0], project);
            }
            String fqn = resolved.getQualifiedName();
            if ("java.lang.Object".equals(fqn)) {
                return true;
            }
            return OgnlUtils.isTypeOrInheritor(classType, "java.util.Map", project);
        }
        return false;
    }

    private static boolean isPojoType(@Nullable PsiType type, @NotNull Project project) {
        if (type == null || type instanceof PsiPrimitiveType || type instanceof PsiArrayType) {
            return false;
        }
        PsiClassType classType = unwrapToClassType(type);
        if (classType == null) {
            return false;
        }
        PsiClass resolved = classType.resolve();
        if (resolved == null || resolved.isEnum() || resolved.isAnnotationType()) {
            return false;
        }
        String fqn = resolved.getQualifiedName();
        if (fqn == null) {
            return false;
        }
        if (fqn.startsWith("java.lang.")
            || fqn.startsWith("java.math.")
            || fqn.startsWith("java.time.")
            || fqn.startsWith("java.sql.")
            || "java.util.Date".equals(fqn)
            || "java.util.UUID".equals(fqn)
            || "java.util.Calendar".equals(fqn)
            || "java.util.Currency".equals(fqn)
            || "java.util.Locale".equals(fqn)) {
            return false;
        }
        return !isCollectionOrIterable(classType, project)
            && !OgnlUtils.isTypeOrInheritor(classType, "java.util.Map", project);
    }

    private static boolean isCollectionOrIterable(@Nullable PsiType type, @NotNull Project project) {
        return OgnlUtils.isTypeOrInheritor(type, "java.util.Collection", project)
            || OgnlUtils.isTypeOrInheritor(type, "java.lang.Iterable", project);
    }

    private static boolean isCollectionOrArrayOrMap(@Nullable PsiType type, @NotNull Project project) {
        if (type == null) {
            return false;
        }
        return type instanceof PsiArrayType
            || isCollectionOrIterable(type, project)
            || OgnlUtils.isTypeOrInheritor(type, "java.util.Map", project);
    }

    private static boolean isBooleanType(@Nullable PsiType type) {
        return type != null
            && (PsiTypes.booleanType().equals(type) || "java.lang.Boolean".equals(type.getCanonicalText()));
    }

    private static @NotNull PsiElement unwrapToXmlHost(@NotNull PsiElement contextElement) {
        if (contextElement instanceof XmlElement) {
            return contextElement;
        }
        PsiLanguageInjectionHost host = InjectedLanguageManager.getInstance(contextElement.getProject())
            .getInjectionHost(contextElement);
        return host instanceof XmlElement ? host : contextElement;
    }

    /**
     * Parses a simple MyBatis property path (e.g. {@code subjectNo}, {@code req.items[0].code}, {@code map['k'].v})
     * into segments. Returns {@code null} for complex OGNL expressions containing operators or function calls.
     */
    static @Nullable List<PathSegment> parsePathSegments(@NotNull String expr) {
        int len = expr.length();
        List<PathSegment> segments = new ArrayList<>();
        StringBuilder nameBuf = new StringBuilder();
        int segStart = 0;
        int bracketCount = 0;
        int i = 0;
        while (i < len) {
            char c = expr.charAt(i);
            if (c == '.') {
                if (nameBuf.isEmpty()) {
                    return null;
                }
                segments.add(new PathSegment(nameBuf.toString(), expr.substring(segStart, i), bracketCount));
                nameBuf.setLength(0);
                bracketCount = 0;
                i++;
                segStart = i;
                continue;
            }
            if (c == '[') {
                if (nameBuf.isEmpty()) {
                    return null;
                }
                int close = findMatchingBracket(expr, i);
                if (close == -1) {
                    return null;
                }
                bracketCount++;
                i = close + 1;
                continue;
            }
            if (bracketCount > 0) {
                // After ']', only another '[', '.', or end is valid in a simple path
                return null;
            }
            if (nameBuf.isEmpty()) {
                if (!Character.isJavaIdentifierStart(c)) {
                    return null;
                }
            } else {
                if (!Character.isJavaIdentifierPart(c)) {
                    return null;
                }
            }
            nameBuf.append(c);
            i++;
        }
        if (nameBuf.isEmpty()) {
            return null;
        }
        segments.add(new PathSegment(nameBuf.toString(), expr.substring(segStart, len), bracketCount));
        return segments;
    }

    private static int findMatchingBracket(@NotNull String expr, int openIndex) {
        int depth = 0;
        char quote = 0;
        for (int i = openIndex; i < expr.length(); i++) {
            char c = expr.charAt(i);
            if (quote != 0) {
                if (c == '\\' && i + 1 < expr.length()) {
                    i++;
                } else if (c == quote) {
                    quote = 0;
                }
                continue;
            }
            if (c == '\'' || c == '"') {
                quote = c;
            } else if (c == '[') {
                depth++;
            } else if (c == ']') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static @NotNull String joinSegments(@NotNull List<PathSegment> segments) {
        return joinSegmentsFrom(segments, 0);
    }

    private static @NotNull String joinSegmentsFrom(@NotNull List<PathSegment> segments, int start) {
        StringBuilder sb = new StringBuilder();
        for (int i = start; i < segments.size(); i++) {
            if (i > start) {
                sb.append('.');
            }
            sb.append(segments.get(i).rawText());
        }
        return sb.toString();
    }
}
