package com.baomidou.plugin.idea.mybatisx.reference;

import com.baomidou.plugin.idea.mybatisx.setting.ForeachCompletionSettingsState;
import com.baomidou.plugin.idea.mybatisx.setting.ForeachItemNamingStrategy;
import com.baomidou.plugin.idea.mybatisx.setting.ForeachTemplateConfig;
import com.baomidou.plugin.idea.mybatisx.setting.IfTestTypeCategory;
import com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings;
import com.baomidou.plugin.idea.mybatisx.setting.SqlCompletionSettingsState;
import com.baomidou.plugin.idea.mybatisx.util.OgnlUtils;
import com.intellij.codeInsight.completion.InsertHandler;
import com.intellij.codeInsight.completion.PrioritizedLookupElement;
import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.codeInsight.lookup.LookupElementBuilder;
import com.intellij.codeInsight.template.Template;
import com.intellij.codeInsight.template.TemplateManager;
import com.intellij.codeInsight.template.impl.ConstantNode;
import com.intellij.injected.editor.DocumentWindow;
import com.intellij.injected.editor.EditorWindow;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiArrayType;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiConstantEvaluationHelper;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.PsiParameterList;
import com.intellij.psi.PsiType;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.xml.XmlAttribute;
import com.intellij.psi.xml.XmlAttributeValue;
import com.intellij.psi.xml.XmlTag;
import com.intellij.util.PlatformIcons;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.Icon;
import java.beans.Introspector;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Shared helpers for smart {@code <foreach>} completion: collection type classification &amp; ranking,
 * smart singular {@code item} derivation, SQL context template promotion, and template insertion.
 */
public final class ForeachCompletionSupport {

    private static final Pattern CONTEXT_IN_PATTERN = Pattern.compile("\\bIN\\s*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern CONTEXT_VALUES_PATTERN = Pattern.compile("\\bVALUES\\s*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern CONTEXT_UNION_PATTERN = Pattern.compile(
        "(\\bWITH\\s+[\\w`\"]+\\s+AS\\s*\\(\\s*$|\\bUNION(?:\\s+ALL)?\\b)",
        Pattern.CASE_INSENSITIVE
    );
    private static final Pattern XML_TAG_PATTERN = Pattern.compile("<[^>]*>");
    private static final Pattern XML_COMMENT_PATTERN = Pattern.compile("<!--.*?-->", Pattern.DOTALL);

    private static final Set<String> GENERIC_COLLECTION_NAMES = Set.of(
        "list", "lists", "set", "sets", "array", "arrays", "collection", "collections",
        "coll", "iterable", "items", "item", "values", "value", "entries", "entry",
        "map", "maps", "elements", "element", "data", "datas", "params", "param"
    );
    private static final List<String> COLLECTION_SUFFIXES = List.of(
        "Collection", "Iterable", "Array", "Deque", "Queue", "List", "Set", "Coll"
    );
    private static final List<String> LEAF_NOUN_SUFFIXES = List.of("Code", "Id", "No", "Key");

    private static final Set<String> KNOWN_COLLECTION_TYPES = Set.of(
        "java.util.Collection", "java.util.List", "java.util.ArrayList", "java.util.LinkedList",
        "java.util.Vector", "java.util.CopyOnWriteArrayList",
        "java.util.Set", "java.util.HashSet", "java.util.LinkedHashSet", "java.util.TreeSet",
        "java.util.SortedSet", "java.util.NavigableSet", "java.util.CopyOnWriteArraySet",
        "java.util.Queue", "java.util.Deque", "java.util.ArrayDeque", "java.util.PriorityQueue",
        "java.lang.Iterable"
    );
    private static final Set<String> KNOWN_MAP_TYPES = Set.of(
        "java.util.Map", "java.util.HashMap", "java.util.LinkedHashMap", "java.util.TreeMap",
        "java.util.SortedMap", "java.util.NavigableMap",
        "java.util.concurrent.ConcurrentHashMap", "java.util.concurrent.ConcurrentMap"
    );
    private static final Set<String> KNOWN_COLLECTION_SHORT_NAMES = Set.of(
        "Collection", "List", "ArrayList", "LinkedList", "Vector", "CopyOnWriteArrayList",
        "Set", "HashSet", "LinkedHashSet", "TreeSet", "SortedSet", "NavigableSet",
        "Queue", "Deque", "ArrayDeque", "PriorityQueue", "Iterable"
    );
    private static final Set<String> KNOWN_MAP_SHORT_NAMES = Set.of(
        "Map", "HashMap", "LinkedHashMap", "TreeMap", "SortedMap", "NavigableMap",
        "ConcurrentHashMap", "ConcurrentMap"
    );

    private ForeachCompletionSupport() {
    }

    public enum CollectionKind {
        COLLECTION_OR_ARRAY(2),
        MAP(1),
        OTHER(0);

        private final int rank;

        CollectionKind(int rank) {
            this.rank = rank;
        }

        public int rank() {
            return rank;
        }

        public boolean isIterableOrMap() {
            return rank > 0;
        }
    }

    public enum CandidateOrigin {
        METHOD_PARAM(20.0),
        NESTED_PROPERTY(10.0),
        BIND_OR_FOREACH(8.0),
        IMPLICIT_ALIAS(5.0);

        private final double bonus;

        CandidateOrigin(double bonus) {
            this.bonus = bonus;
        }

        public double bonus() {
            return bonus;
        }
    }

    public record CollectionCandidate(
        @NotNull String name,
        @NotNull String typeText,
        @NotNull CollectionKind kind,
        @NotNull CandidateOrigin origin,
        @Nullable Icon icon
    ) {
        public double basePriority() {
            return switch (kind) {
                case COLLECTION_OR_ARRAY -> 100.0 + origin.bonus();
                case MAP -> 50.0 + origin.bonus();
                case OTHER -> origin.bonus();
            };
        }
    }

    public static @NotNull ForeachCompletionSettingsState getSettings() {
        return MybatisXSettings.getInstance().getForeachCompletion();
    }

    public static @NotNull CollectionKind classifyType(@Nullable PsiType type, @NotNull Project project) {
        if (type == null) {
            return CollectionKind.OTHER;
        }
        if (type instanceof PsiArrayType) {
            return CollectionKind.COLLECTION_OR_ARRAY;
        }
        if (OgnlUtils.isTypeOrInheritor(type, "java.util.Collection", project)
            || OgnlUtils.isTypeOrInheritor(type, "java.lang.Iterable", project)) {
            return CollectionKind.COLLECTION_OR_ARRAY;
        }
        if (OgnlUtils.isTypeOrInheritor(type, "java.util.Map", project)) {
            return CollectionKind.MAP;
        }
        // Fallback when JDK/library stubs are unavailable (e.g. light tests or indexing)
        String rawCanonical = stripGenerics(type.getCanonicalText());
        if (KNOWN_COLLECTION_TYPES.contains(rawCanonical)) {
            return CollectionKind.COLLECTION_OR_ARRAY;
        }
        if (KNOWN_MAP_TYPES.contains(rawCanonical)) {
            return CollectionKind.MAP;
        }
        String rawPresentable = stripGenerics(type.getPresentableText());
        if (KNOWN_COLLECTION_SHORT_NAMES.contains(rawPresentable)) {
            return CollectionKind.COLLECTION_OR_ARRAY;
        }
        if (KNOWN_MAP_SHORT_NAMES.contains(rawPresentable)) {
            return CollectionKind.MAP;
        }
        return CollectionKind.OTHER;
    }

    private static @NotNull String stripGenerics(@Nullable String typeText) {
        if (typeText == null) {
            return "";
        }
        int idx = typeText.indexOf('<');
        String raw = idx >= 0 ? typeText.substring(0, idx) : typeText;
        return raw.trim();
    }

    /**
     * Derives the default {@code item} variable name from a collection expression using the
     * configured naming strategy.
     */
    public static @NotNull String deriveItemName(@Nullable String collectionExpr,
                                                 @NotNull ForeachItemNamingStrategy strategy) {
        if (strategy == ForeachItemNamingStrategy.FIXED_ITEM) {
            return "item";
        }
        if (collectionExpr == null || collectionExpr.isBlank()) {
            return "item";
        }
        String raw = collectionExpr.trim();
        int lastDot = raw.lastIndexOf('.');
        String segment = lastDot >= 0 ? raw.substring(lastDot + 1) : raw;
        if (segment.isEmpty() || !Character.isJavaIdentifierStart(segment.charAt(0))) {
            return "item";
        }
        for (int i = 1; i < segment.length(); i++) {
            if (!Character.isJavaIdentifierPart(segment.charAt(i))) {
                return "item";
            }
        }
        String lower = segment.toLowerCase(Locale.ROOT);
        if (GENERIC_COLLECTION_NAMES.contains(lower)) {
            return "item";
        }

        String stem = segment;
        for (String suffix : COLLECTION_SUFFIXES) {
            if (stem.length() > suffix.length() && stem.endsWith(suffix)) {
                stem = stem.substring(0, stem.length() - suffix.length());
                break;
            }
        }
        stem = singularize(stem);
        stem = Introspector.decapitalize(stem);

        if (stem.isEmpty() || GENERIC_COLLECTION_NAMES.contains(stem.toLowerCase(Locale.ROOT))) {
            return "item";
        }

        // Simplify compound leaf identifiers like tagCode -> code, orderId -> id, boxNo -> no, bizKey -> key
        for (String leaf : LEAF_NOUN_SUFFIXES) {
            if (stem.length() > leaf.length() && stem.endsWith(leaf)) {
                char before = stem.charAt(stem.length() - leaf.length() - 1);
                if (Character.isLowerCase(before) || Character.isDigit(before)) {
                    return leaf.toLowerCase(Locale.ROOT);
                }
            }
        }
        if (stem.equals(segment)) {
            return "item";
        }
        return stem;
    }

    private static @NotNull String singularize(@NotNull String word) {
        int len = word.length();
        String lower = word.toLowerCase(Locale.ROOT);
        if (len > 4 && lower.endsWith("ies")) {
            return word.substring(0, len - 3) + "y";
        }
        if (len > 4 && (lower.endsWith("ches") || lower.endsWith("shes")
            || lower.endsWith("xes") || lower.endsWith("zes") || lower.endsWith("ses"))) {
            return word.substring(0, len - 2);
        }
        if (len > 2 && lower.endsWith("s")
            && !lower.endsWith("ss") && !lower.endsWith("us") && !lower.endsWith("is")) {
            return word.substring(0, len - 1);
        }
        return word;
    }

    public static @NotNull String deriveItemName(@Nullable String collectionExpr,
                                                 @NotNull ForeachItemNamingStrategy strategy,
                                                 @NotNull CollectionKind kind) {
        String derived = deriveItemName(collectionExpr, strategy);
        if (kind == CollectionKind.MAP && strategy != ForeachItemNamingStrategy.FIXED_ITEM && "item".equals(derived)) {
            return "val";
        }
        return derived;
    }

    /**
     * Checks whether the SQL context immediately preceding {@code offset} matches a configurable
     * trigger specification (comma/semicolon-separated trailing SQL keywords or {@code regex:...}).
     */
    public static boolean matchesContextTrigger(@Nullable String triggerSpec,
                                                @NotNull CharSequence text,
                                                int offset) {
        if (triggerSpec == null || triggerSpec.isBlank()) {
            return false;
        }
        String cleaned = extractCleanedSqlSnippet(text, offset);
        String trimmedEnd = cleaned.replaceAll("\\s+$", "");
        if (trimmedEnd.isEmpty()) {
            return false;
        }
        String spec = triggerSpec.trim();
        if (spec.regionMatches(true, 0, "regex:", 0, 6)) {
            String rawRegex = spec.substring(6).trim();
            if (rawRegex.isEmpty()) {
                return false;
            }
            try {
                return Pattern.compile(rawRegex, Pattern.CASE_INSENSITIVE).matcher(trimmedEnd).find();
            } catch (RuntimeException ignored) {
                return false;
            }
        }
        for (String part : spec.split("[,;]+")) {
            String kw = part.trim();
            if (kw.isEmpty()) {
                continue;
            }
            String upper = kw.toUpperCase(Locale.ROOT);
            if ("WITH".equals(upper)) {
                if (CONTEXT_UNION_PATTERN.matcher(trimmedEnd).find()) {
                    return true;
                }
                continue;
            }
            if ("UNION ALL".equals(upper) || "UNION".equals(upper)) {
                if (CONTEXT_UNION_PATTERN.matcher(trimmedEnd).find()) {
                    return true;
                }
                continue;
            }
            String escaped = Pattern.quote(kw).replaceAll("\\s+", "\\\\E\\\\s+\\\\Q");
            Pattern p = Pattern.compile("\\b" + escaped + "\\s*$", Pattern.CASE_INSENSITIVE);
            if (p.matcher(trimmedEnd).find()) {
                return true;
            }
        }
        return false;
    }

    private static @NotNull String extractCleanedSqlSnippet(@NotNull CharSequence text, int offset) {
        int end = Math.max(0, Math.min(offset, text.length()));
        int start = Math.max(0, end - 300);
        String snippet = text.subSequence(start, end).toString();
        snippet = XML_COMMENT_PATTERN.matcher(snippet).replaceAll(" ");
        snippet = XML_TAG_PATTERN.matcher(snippet).replaceAll(" ");
        return snippet;
    }

    /**
     * Detects which built-in template id best matches the SQL text preceding {@code offset}.
     */
    public static @Nullable String detectPreferredTemplateId(@NotNull CharSequence text, int offset) {
        String trimmedEnd = extractCleanedSqlSnippet(text, offset).replaceAll("\\s+$", "");
        if (CONTEXT_IN_PATTERN.matcher(trimmedEnd).find()) {
            return ForeachTemplateConfig.BUILTIN_IN;
        }
        if (CONTEXT_VALUES_PATTERN.matcher(trimmedEnd).find()) {
            return ForeachTemplateConfig.BUILTIN_VALUES;
        }
        if (CONTEXT_UNION_PATTERN.matcher(trimmedEnd).find()) {
            return ForeachTemplateConfig.BUILTIN_UNION_ALL;
        }
        return null;
    }

    /**
     * Promotes templates whose configured {@link ForeachTemplateConfig#resolveEffectiveContextTrigger()}
     * matches the SQL text preceding {@code offset}, preserving relative order otherwise.
     */
    public static @NotNull List<ForeachTemplateConfig> orderTemplatesForContext(@NotNull List<ForeachTemplateConfig> templates,
                                                                                @NotNull CharSequence text,
                                                                                int offset) {
        if (templates.size() <= 1) {
            return templates;
        }
        List<ForeachTemplateConfig> matched = new ArrayList<>();
        List<ForeachTemplateConfig> rest = new ArrayList<>();
        for (ForeachTemplateConfig tpl : templates) {
            String trigger = tpl.resolveEffectiveContextTrigger();
            if (!trigger.isEmpty() && matchesContextTrigger(trigger, text, offset)) {
                matched.add(tpl);
            } else {
                rest.add(tpl);
            }
        }
        if (!matched.isEmpty()) {
            matched.addAll(rest);
            return matched;
        }
        String preferredId = detectPreferredTemplateId(text, offset);
        return orderTemplatesForContext(templates, preferredId);
    }

    public static @NotNull List<ForeachTemplateConfig> orderTemplatesForContext(@NotNull List<ForeachTemplateConfig> templates,
                                                                                @Nullable String preferredId) {
        if (preferredId == null || templates.size() <= 1) {
            return templates;
        }
        List<ForeachTemplateConfig> ordered = new ArrayList<>(templates.size());
        for (ForeachTemplateConfig tpl : templates) {
            if (preferredId.equals(tpl.getId())) {
                ordered.add(tpl);
            }
        }
        for (ForeachTemplateConfig tpl : templates) {
            if (!preferredId.equals(tpl.getId())) {
                ordered.add(tpl);
            }
        }
        return ordered;
    }

    public static @NotNull List<CollectionCandidate> collectCandidates(@NotNull PsiElement context,
                                                                       @NotNull List<PsiMethod> psiMethods) {
        Project project = context.getProject();
        PsiConstantEvaluationHelper evalHelper = JavaPsiFacade.getInstance(project).getConstantEvaluationHelper();
        Map<String, CollectionCandidate> map = new LinkedHashMap<>();

        for (PsiMethod method : psiMethods) {
            PsiParameterList paramList = method.getParameterList();
            PsiParameter[] params = paramList.getParameters();
            for (PsiParameter param : params) {
                PsiType paramType = param.getType();
                CollectionKind kind = classifyType(paramType, project);
                String typeText = paramType.getPresentableText();
                Icon icon = param.getIcon(0);

                PsiAnnotation paramAnno = param.getAnnotation(
                    com.baomidou.plugin.idea.mybatisx.annotation.Annotation.PARAM.getQualifiedName()
                );
                if (paramAnno != null) {
                    Object computed = evalHelper.computeConstantExpression(paramAnno.findAttributeValue("value"));
                    if (computed instanceof String paramName && !paramName.isEmpty()) {
                        putCandidate(map, new CollectionCandidate(paramName, typeText, kind, CandidateOrigin.METHOD_PARAM, icon));
                    }
                } else {
                    String name = param.getName();
                    if (!name.isEmpty()) {
                        putCandidate(map, new CollectionCandidate(name, typeText, kind, CandidateOrigin.METHOD_PARAM, icon));
                    }
                    if (params.length == 1) {
                        addImplicitCollectionAliases(map, paramType, typeText, project);
                        addSingleParamMemberCandidates(map, paramType, project);
                    }
                }
            }
        }

        for (XmlTag bindTag : OgnlUtils.findVisibleBindTags(context)) {
            String name = bindTag.getAttributeValue("name");
            if (name != null && !name.isEmpty()) {
                PsiElement resolved = OgnlUtils.resolveBindVariable(context, name);
                PsiType bindType = OgnlUtils.getType(resolved);
                CollectionKind kind = classifyType(bindType, project);
                String typeText = bindType != null ? bindType.getPresentableText() : "bind";
                putCandidate(map, new CollectionCandidate(name, typeText, kind, CandidateOrigin.BIND_OR_FOREACH, PlatformIcons.VARIABLE_ICON));
            }
        }

        XmlTag enclosingForeach = PsiTreeUtil.getParentOfType(context, XmlTag.class, false);
        if (enclosingForeach != null && "foreach".equals(enclosingForeach.getName())) {
            enclosingForeach = PsiTreeUtil.getParentOfType(enclosingForeach, XmlTag.class, true);
        }
        while (enclosingForeach != null) {
            if ("foreach".equals(enclosingForeach.getName())) {
                String item = enclosingForeach.getAttributeValue("item");
                if (item != null && !item.isEmpty()) {
                    PsiElement resolved = OgnlUtils.resolveForeachVariable(context, item);
                    PsiType varType = OgnlUtils.getType(resolved);
                    CollectionKind kind = classifyType(varType, project);
                    String typeText = varType != null ? varType.getPresentableText() : "foreach item";
                    putCandidate(map, new CollectionCandidate(item, typeText, kind, CandidateOrigin.BIND_OR_FOREACH, PlatformIcons.VARIABLE_ICON));
                }
            }
            enclosingForeach = PsiTreeUtil.getParentOfType(enclosingForeach, XmlTag.class, true);
        }

        List<CollectionCandidate> result = new ArrayList<>(map.values());
        result.sort(Comparator.comparingDouble(CollectionCandidate::basePriority).reversed()
            .thenComparing(CollectionCandidate::name));
        return result;
    }

    private static void addImplicitCollectionAliases(@NotNull Map<String, CollectionCandidate> map,
                                                     @NotNull PsiType paramType,
                                                     @NotNull String typeText,
                                                     @NotNull Project project) {
        if (paramType instanceof PsiArrayType) {
            putCandidate(map, new CollectionCandidate("array", typeText, CollectionKind.COLLECTION_OR_ARRAY,
                CandidateOrigin.IMPLICIT_ALIAS, PlatformIcons.PARAMETER_ICON));
        } else if (OgnlUtils.isTypeOrInheritor(paramType, "java.util.List", project)) {
            putCandidate(map, new CollectionCandidate("list", typeText, CollectionKind.COLLECTION_OR_ARRAY,
                CandidateOrigin.IMPLICIT_ALIAS, PlatformIcons.PARAMETER_ICON));
            putCandidate(map, new CollectionCandidate("collection", typeText, CollectionKind.COLLECTION_OR_ARRAY,
                CandidateOrigin.IMPLICIT_ALIAS, PlatformIcons.PARAMETER_ICON));
        } else if (OgnlUtils.isTypeOrInheritor(paramType, "java.util.Collection", project)
            || OgnlUtils.isTypeOrInheritor(paramType, "java.lang.Iterable", project)) {
            putCandidate(map, new CollectionCandidate("collection", typeText, CollectionKind.COLLECTION_OR_ARRAY,
                CandidateOrigin.IMPLICIT_ALIAS, PlatformIcons.PARAMETER_ICON));
        }
    }

    private static void addSingleParamMemberCandidates(@NotNull Map<String, CollectionCandidate> map,
                                                       @NotNull PsiType paramType,
                                                       @NotNull Project project) {
        if (classifyType(paramType, project).isIterableOrMap()) {
            return;
        }
        PsiClass psiClass = OgnlUtils.resolveClass(paramType);
        if (psiClass == null) {
            return;
        }
        Set<String> seen = new HashSet<>();
        for (PsiField field : psiClass.getAllFields()) {
            if (isObjectClassMember(field.getContainingClass())) {
                continue;
            }
            String name = field.getName();
            if (seen.add(name)) {
                PsiType type = field.getType();
                putCandidate(map, new CollectionCandidate(
                    name, type.getPresentableText(), classifyType(type, project),
                    CandidateOrigin.NESTED_PROPERTY, field.getIcon(0)
                ));
            }
        }
        for (PsiMethod method : psiClass.getAllMethods()) {
            if (method.isConstructor() || isObjectClassMember(method.getContainingClass())) {
                continue;
            }
            if (method.getParameterList().getParametersCount() != 0) {
                continue;
            }
            String name = method.getName();
            String propName = null;
            if (name.startsWith("get") && name.length() > 3) {
                propName = Introspector.decapitalize(name.substring(3));
            } else if (name.startsWith("is") && name.length() > 2) {
                propName = Introspector.decapitalize(name.substring(2));
            }
            if (propName != null && !"class".equals(propName) && seen.add(propName)) {
                PsiType retType = method.getReturnType();
                putCandidate(map, new CollectionCandidate(
                    propName, retType != null ? retType.getPresentableText() : "",
                    classifyType(retType, project), CandidateOrigin.NESTED_PROPERTY, method.getIcon(0)
                ));
            }
        }
    }

    private static boolean isObjectClassMember(@Nullable PsiClass containingClass) {
        return containingClass != null && "java.lang.Object".equals(containingClass.getQualifiedName());
    }

    private static void putCandidate(@NotNull Map<String, CollectionCandidate> map,
                                     @NotNull CollectionCandidate candidate) {
        CollectionCandidate existing = map.get(candidate.name());
        if (existing == null || candidate.basePriority() > existing.basePriority()) {
            map.put(candidate.name(), candidate);
        }
    }

    /**
     * Builds sorted completion lookup elements for {@code <foreach collection="...">}.
     */
    public static Object @NotNull [] buildCollectionAttributeVariants(@NotNull PsiElement attrValueElement,
                                                                      @NotNull List<PsiMethod> psiMethods,
                                                                      @NotNull ForeachCompletionSettingsState settings) {
        List<CollectionCandidate> candidates = collectCandidates(attrValueElement, psiMethods);
        boolean expandTemplates = settings.isExpandTemplatesInCollectionEnabled();
        ForeachItemNamingStrategy namingStrategy = settings.resolveItemNamingStrategy();
        List<ForeachTemplateConfig> enabledTemplates = expandTemplates ? settings.resolveEnabledTemplates() : List.of();

        XmlTag foreachTag = PsiTreeUtil.getParentOfType(attrValueElement, XmlTag.class, true);
        int tagStart = foreachTag != null ? foreachTag.getTextOffset() : attrValueElement.getTextOffset();
        List<ForeachTemplateConfig> orderedTemplates = orderTemplatesForContext(
            enabledTemplates, attrValueElement.getContainingFile().getText(), tagStart
        );
        boolean tagHasItem = foreachTag != null && foreachTag.getAttribute("item") != null;
        boolean autoMapIndex = settings.isAutoIndexForMapEnabled();

        List<Object> variants = new ArrayList<>();
        for (CollectionCandidate candidate : candidates) {
            double basePriority = candidate.basePriority();
            boolean shouldPromoteTemplate = candidate.kind().isIterableOrMap()
                && !orderedTemplates.isEmpty()
                && !tagHasItem;
            double purePriority = shouldPromoteTemplate ? basePriority : basePriority + 2.0;

            LookupElement pureElement = LookupElementBuilder.create(candidate.name())
                .withTypeText(candidate.typeText())
                .withIcon(candidate.icon());
            variants.add(PrioritizedLookupElement.withPriority(pureElement, purePriority));

            if (candidate.kind().isIterableOrMap() && !orderedTemplates.isEmpty()) {
                String indexName = (candidate.kind() == CollectionKind.MAP && autoMapIndex) ? "key" : null;
                String itemName = deriveItemName(candidate.name(), namingStrategy, candidate.kind());
                for (int i = 0; i < orderedTemplates.size(); i++) {
                    ForeachTemplateConfig tpl = orderedTemplates.get(i);
                    if (!hasMissingAttributeForTemplate(foreachTag, tpl, indexName)) {
                        continue;
                    }
                    double tplPriority = shouldPromoteTemplate
                        ? basePriority + 5.0 - (i * 0.1)
                        : basePriority - 1.0 - (i * 0.1);
                    String tail = "  [" + tpl.resolveDisplayName() + "] " + formatAttrSummary(indexName, itemName, tpl);
                    LookupElementBuilder builder = LookupElementBuilder
                        .create(new TemplateVariantKey(candidate.name(), tpl.resolveDisplayName(), i), candidate.name())
                        .withPresentableText(candidate.name())
                        .withTailText(tail, true)
                        .withTypeText(candidate.typeText())
                        .withIcon(candidate.icon())
                        .withInsertHandler(createAttributeTemplateInsertHandler(indexName, itemName, tpl, namingStrategy));
                    variants.add(PrioritizedLookupElement.withPriority(builder, tplPriority));
                }
            }
        }
        return variants.toArray();
    }

    private static boolean hasMissingAttributeForTemplate(@Nullable XmlTag tag,
                                                          @NotNull ForeachTemplateConfig tpl,
                                                          @Nullable String indexName) {
        if (tag == null) {
            return true;
        }
        if (isNonEmpty(indexName) && tag.getAttribute("index") == null) {
            return true;
        }
        if (tag.getAttribute("item") == null) {
            return true;
        }
        if (isNonEmpty(tpl.getOpen()) && tag.getAttribute("open") == null) {
            return true;
        }
        if (isNonEmpty(tpl.getSeparator()) && tag.getAttribute("separator") == null) {
            return true;
        }
        return isNonEmpty(tpl.getClose()) && tag.getAttribute("close") == null;
    }

    private static @NotNull String formatAttrSummary(@Nullable String indexName,
                                                     @NotNull String itemName,
                                                     @NotNull ForeachTemplateConfig tpl) {
        StringBuilder sb = new StringBuilder();
        if (isNonEmpty(indexName)) {
            sb.append("index=\"").append(indexName).append("\" ");
        }
        sb.append("item=\"").append(itemName).append('"');
        if (isNonEmpty(tpl.getOpen())) {
            sb.append(" open=\"").append(tpl.getOpen()).append('"');
        }
        if (isNonEmpty(tpl.getSeparator())) {
            sb.append(" separator=\"").append(tpl.getSeparator()).append('"');
        }
        if (isNonEmpty(tpl.getClose())) {
            sb.append(" close=\"").append(tpl.getClose()).append('"');
        }
        return sb.toString();
    }

    private static @NotNull InsertHandler<LookupElement> createAttributeTemplateInsertHandler(
        @Nullable String indexName,
        @NotNull String itemName,
        @NotNull ForeachTemplateConfig tpl,
        @NotNull ForeachItemNamingStrategy namingStrategy
    ) {
        return (context, item) -> {
            Editor editor = context.getEditor();
            Document document = editor.getDocument();
            Project project = context.getProject();
            PsiDocumentManager.getInstance(project).commitDocument(document);

            int tailOffset = context.getTailOffset();
            CharSequence chars = document.getCharsSequence();
            int insertOffset = tailOffset;
            if (insertOffset < chars.length() && (chars.charAt(insertOffset) == '"' || chars.charAt(insertOffset) == '\'')) {
                insertOffset++;
            }

            PsiFile file = context.getFile();
            PsiElement elementAt = file.findElementAt(Math.max(0, context.getStartOffset()));
            XmlTag tag = PsiTreeUtil.getParentOfType(elementAt, XmlTag.class, true);
            if (tag == null || !"foreach".equals(tag.getName())) {
                // Fallback when XML tag hasn't finished parsing
                String attrs = " " + formatAttrSummary(indexName, itemName, tpl);
                document.insertString(insertOffset, attrs);
                editor.getCaretModel().moveToOffset(insertOffset + attrs.length());
                return;
            }

            // Ensure we never overwrite existing attributes on this <foreach> tag
            boolean needIndex = isNonEmpty(indexName) && tag.getAttribute("index") == null;
            boolean needItem = tag.getAttribute("item") == null;
            boolean needOpen = isNonEmpty(tpl.getOpen()) && tag.getAttribute("open") == null;
            boolean needSep = isNonEmpty(tpl.getSeparator()) && tag.getAttribute("separator") == null;
            boolean needClose = isNonEmpty(tpl.getClose()) && tag.getAttribute("close") == null;

            StringBuilder attrs = new StringBuilder();
            int itemValueRelativeStart = -1;
            int itemValueRelativeEnd = -1;
            if (needIndex) {
                attrs.append(" index=\"").append(escapeXmlAttr(indexName)).append('"');
            }
            if (needItem) {
                attrs.append(" item=\"");
                itemValueRelativeStart = attrs.length();
                attrs.append(itemName);
                itemValueRelativeEnd = attrs.length();
                attrs.append('"');
            }
            if (needOpen) {
                attrs.append(" open=\"").append(escapeXmlAttr(tpl.getOpen())).append('"');
            }
            if (needSep) {
                attrs.append(" separator=\"").append(escapeXmlAttr(tpl.getSeparator())).append('"');
            }
            if (needClose) {
                attrs.append(" close=\"").append(escapeXmlAttr(tpl.getClose())).append('"');
            }
            if (attrs.length() == 0) {
                return;
            }

            // Avoid double space when there is already whitespace before next attribute
            XmlAttribute collectionAttr = tag.getAttribute("collection");
            if (collectionAttr != null) {
                XmlAttributeValue val = collectionAttr.getValueElement();
                if (val != null) {
                    insertOffset = Math.max(insertOffset, val.getTextRange().getEndOffset());
                }
            }
            if (insertOffset < chars.length() && chars.charAt(insertOffset) == ' ') {
                // Keep single space separator before the next existing attribute
            }
            String insertStr = attrs.toString();
            document.insertString(insertOffset, insertStr);
            int endOffset = insertOffset + insertStr.length();

            if (namingStrategy == ForeachItemNamingStrategy.INTERACTIVE_PLACEHOLDER && needItem) {
                int absItemStart = insertOffset + itemValueRelativeStart;
                int absItemEnd = insertOffset + itemValueRelativeEnd;
                document.deleteString(absItemStart, absItemEnd);
                Template template = TemplateManager.getInstance(project).createTemplate("", "");
                template.setToReformat(false);
                template.addVariable("ITEM", new ConstantNode(itemName), true);
                int afterItemLen = (endOffset - absItemEnd);
                if (afterItemLen > 0) {
                    String afterItem = document.getText(new TextRange(absItemStart, absItemStart + afterItemLen));
                    document.deleteString(absItemStart, absItemStart + afterItemLen);
                    template.addTextSegment(afterItem);
                }
                template.addEndVariable();
                editor.getCaretModel().moveToOffset(absItemStart);
                TemplateManager.getInstance(project).startTemplate(editor, template);
            } else {
                editor.getCaretModel().moveToOffset(endOffset);
            }
        };
    }

    public static @NotNull String buildFullForeachSnippet(@NotNull String collectionName,
                                                          @NotNull String itemName,
                                                          @NotNull ForeachTemplateConfig tpl,
                                                          boolean inlineBody) {
        StringBuilder sb = new StringBuilder();
        sb.append("<foreach collection=\"").append(escapeXmlAttr(collectionName)).append('"');
        sb.append(' ').append(formatAttrSummary(null, itemName, tpl));
        sb.append('>');
        if (tpl.isInsertItemBody()) {
            if (inlineBody) {
                sb.append("#{").append(itemName).append('}');
            } else {
                sb.append("\n    #{").append(itemName).append("}\n");
            }
        }
        sb.append("</foreach>");
        return sb.toString();
    }

    public static @NotNull InsertHandler<LookupElement> createFullTagInsertHandler(
        @NotNull String collectionName,
        @NotNull String itemName,
        @NotNull ForeachTemplateConfig tpl,
        @NotNull ForeachItemNamingStrategy namingStrategy,
        boolean hasLeadingAngleBracket
    ) {
        return createFullTagInsertHandler(
            collectionName, itemName, null, CollectionKind.COLLECTION_OR_ARRAY, "", tpl, namingStrategy, hasLeadingAngleBracket
        );
    }

    public static @NotNull InsertHandler<LookupElement> createFullTagInsertHandler(
        @NotNull String collectionName,
        @NotNull String itemName,
        @Nullable String indexName,
        @NotNull CollectionKind collectionKind,
        @NotNull String collectionTypeText,
        @NotNull ForeachTemplateConfig tpl,
        @NotNull ForeachItemNamingStrategy namingStrategy,
        boolean hasLeadingAngleBracket
    ) {
        return (context, item) -> {
            Editor editor = context.getEditor();
            int startOffset = context.getStartOffset();
            int tailOffset = context.getTailOffset();
            if (editor instanceof EditorWindow editorWindow) {
                DocumentWindow docWindow = editorWindow.getDocument();
                startOffset = docWindow.injectedToHost(startOffset);
                tailOffset = docWindow.injectedToHost(tailOffset);
                editor = editorWindow.getDelegate();
            }
            Document document = editor.getDocument();
            Project project = context.getProject();

            if (hasLeadingAngleBracket && startOffset > 0 && document.getCharsSequence().charAt(startOffset - 1) == '<') {
                startOffset--;
            }

            // Compute line indentation for multi-line body formatting
            int lineNum = document.getLineNumber(startOffset);
            int lineStart = document.getLineStartOffset(lineNum);
            String linePrefix = document.getText(new TextRange(lineStart, startOffset));
            String baseIndent = extractLeadingWhitespace(linePrefix);
            boolean wrapIf = tpl.isWrapWithIf() && !collectionName.isBlank();
            String tagIndent = wrapIf ? baseIndent + "    " : baseIndent;
            String innerIndent = tagIndent + "    ";

            document.deleteString(startOffset, tailOffset);

            String ifOpenPrefix = "";
            String ifCloseSuffix = "";
            if (wrapIf) {
                IfTestTypeCategory ifCat = collectionTypeText.endsWith("[]")
                    ? IfTestTypeCategory.ARRAY
                    : (collectionKind == CollectionKind.MAP ? IfTestTypeCategory.MAP : IfTestTypeCategory.COLLECTION);
                SqlCompletionSettingsState compSettings = MybatisXSettings.getInstance().getSqlCompletion();
                String testExpr = IfCompletionSupport.renderTestExpressionOrDefault(collectionName, ifCat, compSettings);
                ifOpenPrefix = "<if test=\"" + escapeXmlAttr(testExpr) + "\">\n" + tagIndent;
                ifCloseSuffix = "\n" + baseIndent + "</if>";
            }

            StringBuilder openPartBuilder = new StringBuilder();
            openPartBuilder.append("<foreach collection=\"").append(escapeXmlAttr(collectionName)).append("\" ");
            if (isNonEmpty(indexName)) {
                openPartBuilder.append("index=\"").append(escapeXmlAttr(indexName)).append("\" ");
            }
            String openPart = openPartBuilder.toString();

            StringBuilder afterItemAttrs = new StringBuilder();
            afterItemAttrs.append('"');
            if (isNonEmpty(tpl.getOpen())) {
                afterItemAttrs.append(" open=\"").append(escapeXmlAttr(tpl.getOpen())).append('"');
            }
            if (isNonEmpty(tpl.getSeparator())) {
                afterItemAttrs.append(" separator=\"").append(escapeXmlAttr(tpl.getSeparator())).append('"');
            }
            if (isNonEmpty(tpl.getClose())) {
                afterItemAttrs.append(" close=\"").append(escapeXmlAttr(tpl.getClose())).append('"');
            }
            afterItemAttrs.append('>');

            boolean inlineBody = tpl.isInsertItemBody() && ForeachTemplateConfig.BUILTIN_IN.equals(tpl.getId());
            if (namingStrategy == ForeachItemNamingStrategy.INTERACTIVE_PLACEHOLDER) {
                Template template = TemplateManager.getInstance(project).createTemplate("", "");
                template.setToReformat(false);
                template.addTextSegment(ifOpenPrefix + openPart + "item=\"");
                template.addVariable("ITEM", new ConstantNode(itemName), true);
                template.addTextSegment(afterItemAttrs.toString());
                if (tpl.isInsertItemBody()) {
                    if (inlineBody) {
                        template.addTextSegment("#{");
                        template.addVariableSegment("ITEM");
                        template.addTextSegment("}");
                        template.addEndVariable();
                        template.addTextSegment("</foreach>" + ifCloseSuffix);
                    } else {
                        template.addTextSegment("\n" + innerIndent + "#{");
                        template.addVariableSegment("ITEM");
                        template.addTextSegment("}");
                        template.addEndVariable();
                        template.addTextSegment("\n" + tagIndent + "</foreach>" + ifCloseSuffix);
                    }
                } else {
                    template.addTextSegment("\n" + innerIndent);
                    template.addEndVariable();
                    template.addTextSegment("\n" + tagIndent + "</foreach>" + ifCloseSuffix);
                }
                editor.getCaretModel().moveToOffset(startOffset);
                TemplateManager.getInstance(project).startTemplate(editor, template);
                return;
            }

            String full;
            int caretOffset;
            if (tpl.isInsertItemBody()) {
                if (inlineBody) {
                    String prefix = ifOpenPrefix + openPart + "item=\"" + itemName + "\"" + afterItemAttrs.substring(1)
                        + "#{" + itemName + "}";
                    full = prefix + "</foreach>" + ifCloseSuffix;
                    caretOffset = startOffset + full.length();
                } else {
                    String body = "\n" + innerIndent + "#{" + itemName + "}";
                    full = ifOpenPrefix + openPart + "item=\"" + itemName + "\"" + afterItemAttrs.substring(1)
                        + body + "\n" + tagIndent + "</foreach>" + ifCloseSuffix;
                    caretOffset = startOffset + full.length();
                }
            } else {
                String prefix = ifOpenPrefix + openPart + "item=\"" + itemName + "\"" + afterItemAttrs.substring(1)
                    + "\n" + innerIndent;
                full = prefix + "\n" + tagIndent + "</foreach>" + ifCloseSuffix;
                caretOffset = startOffset + prefix.length();
            }
            document.insertString(startOffset, full);
            editor.getCaretModel().moveToOffset(caretOffset);
        };
    }

    private static @NotNull String extractLeadingWhitespace(@NotNull String text) {
        int i = 0;
        while (i < text.length() && (text.charAt(i) == ' ' || text.charAt(i) == '\t')) {
            i++;
        }
        return text.substring(0, i);
    }

    private static @NotNull String escapeXmlAttr(@Nullable String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        return value.replace("&", "&amp;")
            .replace("\"", "&quot;")
            .replace("<", "&lt;")
            .replace(">", "&gt;");
    }

    private static boolean isNonEmpty(@Nullable String value) {
        return value != null && !value.isEmpty();
    }

    /**
     * Distinct lookup object wrapper so IntelliJ retains multiple template entries sharing
     * the same {@code collection} lookup string.
     */
    private static final class TemplateVariantKey {
        private final String collectionName;
        private final String templateName;
        private final int index;

        private TemplateVariantKey(String collectionName, String templateName, int index) {
            this.collectionName = collectionName;
            this.templateName = templateName;
            this.index = index;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof TemplateVariantKey that)) return false;
            return index == that.index
                && Objects.equals(collectionName, that.collectionName)
                && Objects.equals(templateName, that.templateName);
        }

        @Override
        public int hashCode() {
            return Objects.hash(collectionName, templateName, index);
        }
    }
}
