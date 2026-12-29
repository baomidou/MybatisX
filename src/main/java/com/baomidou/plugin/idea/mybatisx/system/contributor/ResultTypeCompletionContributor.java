package com.baomidou.plugin.idea.mybatisx.system.contributor;

import com.baomidou.plugin.idea.mybatisx.alias.AliasDesc;
import com.baomidou.plugin.idea.mybatisx.alias.AliasFacade;
import com.baomidou.plugin.idea.mybatisx.annotation.Annotation;
import com.baomidou.plugin.idea.mybatisx.util.DomUtils;
import com.baomidou.plugin.idea.mybatisx.util.JavaUtils;
import com.baomidou.plugin.idea.mybatisx.util.SelectResultTypeResolver;
import com.baomidou.plugin.idea.mybatisx.util.SelectResultTypeResolver.InferredResultType;
import com.intellij.codeInsight.completion.CompletionContributor;
import com.intellij.codeInsight.completion.CompletionParameters;
import com.intellij.codeInsight.completion.CompletionResultSet;
import com.intellij.codeInsight.completion.CompletionType;
import com.intellij.codeInsight.completion.CompletionUtilCore;
import com.intellij.codeInsight.completion.InsertHandler;
import com.intellij.codeInsight.completion.InsertionContext;
import com.intellij.codeInsight.completion.PrioritizedLookupElement;
import com.intellij.codeInsight.completion.impl.CamelHumpMatcher;
import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.codeInsight.lookup.LookupElementBuilder;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.IndexNotReadyException;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.psi.ElementManipulators;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.search.PsiShortNamesCache;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.xml.XmlAttribute;
import com.intellij.psi.xml.XmlAttributeValue;
import com.intellij.psi.xml.XmlTag;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Provides smart {@code resultType} (and linked {@code <resultMap type="...">}) completion in MyBatis Mapper XML
 * by inferring the expected row class from the bound Mapper method's actual return type
 * (including {@code List}, {@code Map}, {@code @MapKey}, {@code IPage}, {@code Optional}, arrays, and generic super-mappers),
 * along with project class short-name fallback when typing without dots (e.g. {@code resultType="vo"}).
 */
public class ResultTypeCompletionContributor extends CompletionContributor {

    private static final double PRIMARY_RETURN_TYPE_PRIORITY = 1000.0;
    private static final double EXACT_ALIAS_BOOST_PRIORITY = 1005.0;
    private static final double SECONDARY_RETURN_TYPE_PRIORITY = 950.0;
    private static final double SHORT_NAME_CLASS_PRIORITY = 100.0;
    private static final int MAX_SHORT_NAME_CLASS_RESULTS = 50;

    private static final Set<String> STATEMENT_TAGS = Set.of("select", "insert", "update", "delete", "selectKey");

    private static final Map<String, List<String>> BUILT_IN_ALIASES_BY_FQN = Map.ofEntries(
        Map.entry("java.util.Map", List.of("map")),
        Map.entry("java.util.HashMap", List.of("hashmap")),
        Map.entry("java.lang.String", List.of("string")),
        Map.entry("java.lang.Integer", List.of("int", "integer")),
        Map.entry("java.lang.Long", List.of("long")),
        Map.entry("java.lang.Boolean", List.of("boolean")),
        Map.entry("java.lang.Double", List.of("double")),
        Map.entry("java.lang.Float", List.of("float")),
        Map.entry("java.lang.Short", List.of("short")),
        Map.entry("java.lang.Byte", List.of("byte")),
        Map.entry("java.math.BigDecimal", List.of("decimal", "bigdecimal")),
        Map.entry("java.math.BigInteger", List.of("biginteger")),
        Map.entry("java.util.Date", List.of("date")),
        Map.entry("java.lang.Object", List.of("object"))
    );

    @Override
    public void fillCompletionVariants(@NotNull CompletionParameters parameters, @NotNull CompletionResultSet result) {
        CompletionType completionType = parameters.getCompletionType();
        if (completionType != CompletionType.BASIC && completionType != CompletionType.SMART) {
            return;
        }
        Project project = parameters.getEditor().getProject();
        if (project == null || DumbService.isDumb(project)) {
            return;
        }

        PsiFile originalFile = parameters.getOriginalFile();
        if (!DomUtils.isMybatisFile(originalFile)) {
            return;
        }

        PsiElement position = parameters.getPosition();
        XmlAttributeValue attributeValue = PsiTreeUtil.getParentOfType(position, XmlAttributeValue.class, false);
        if (attributeValue == null) {
            return;
        }
        XmlAttribute attribute = PsiTreeUtil.getParentOfType(attributeValue, XmlAttribute.class, true);
        if (attribute == null) {
            return;
        }
        XmlTag tag = PsiTreeUtil.getParentOfType(attribute, XmlTag.class, true);
        if (tag == null) {
            return;
        }

        String tagName = tag.getName();
        String attrName = attribute.getName();
        boolean isSelectResultType = "select".equals(tagName) && "resultType".equals(attrName);
        boolean isResultMapType = "resultMap".equals(tagName) && "type".equals(attrName);
        boolean isOtherClassTypeAttr = ("selectKey".equals(tagName) && "resultType".equals(attrName))
            || ("collection".equals(tagName) && "ofType".equals(attrName))
            || ("association".equals(tagName) && "javaType".equals(attrName))
            || ("parameterType".equals(attrName) && STATEMENT_TAGS.contains(tagName));

        if (!isSelectResultType && !isResultMapType && !isOtherClassTypeAttr) {
            return;
        }

        String fullPrefix = extractAttributePrefix(attributeValue, parameters.getOffset());
        if (fullPrefix == null) {
            return;
        }

        CompletionResultSet prefixedResult = result.withPrefixMatcher(new CamelHumpMatcher(fullPrefix, false));
        Set<String> addedFqns = new HashSet<>();
        Set<String> addedAliases = new HashSet<>();

        int inferredAdded = 0;
        if (isSelectResultType || isResultMapType) {
            XmlTag resolveTag = findOriginalTag(parameters, tag);
            List<InferredResultType> inferredList = isSelectResultType
                ? SelectResultTypeResolver.inferForSelectTag(resolveTag)
                : SelectResultTypeResolver.inferForResultMapTag(resolveTag);

            for (int i = 0; i < inferredList.size(); i++) {
                InferredResultType inferred = inferredList.get(i);
                double basePriority = (inferred.primary() ? PRIMARY_RETURN_TYPE_PRIORITY : SECONDARY_RETURN_TYPE_PRIORITY)
                    - (i * 2.0);
                if (addedFqns.add(inferred.insertQualifiedName())) {
                    LookupElement fqnElement = buildInferredClassElement(inferred);
                    prefixedResult.addElement(PrioritizedLookupElement.withPriority(fqnElement, basePriority));
                    inferredAdded++;
                }

                List<String> aliases = findAliasesForClass(project, inferred.psiClass(), resolveTag);
                for (int aIdx = 0; aIdx < aliases.size(); aIdx++) {
                    String alias = aliases.get(aIdx);
                    String aliasKey = alias.toLowerCase(Locale.ROOT);
                    if (!addedAliases.add(aliasKey)) {
                        continue;
                    }
                    boolean exactLowercaseAliasMatch = inferred.primary()
                        && !fullPrefix.isEmpty()
                        && fullPrefix.equals(alias);
                    double aliasPriority = exactLowercaseAliasMatch
                        ? EXACT_ALIAS_BOOST_PRIORITY
                        : basePriority - 0.5 - (aIdx * 0.1);
                    LookupElement aliasElement = buildInferredAliasElement(alias, inferred);
                    prefixedResult.addElement(PrioritizedLookupElement.withPriority(aliasElement, aliasPriority));
                    inferredAdded++;
                }
            }
        }

        if (completionType == CompletionType.SMART) {
            if (inferredAdded > 0) {
                result.stopHere();
            }
            return;
        }

        // When typing without dots (e.g. resultType="vo"), AliasConverter only attaches AliasClassReference
        // so IntelliJ's Java class completion does not run. Provide matching project classes as a fallback
        // ranked well below inferred method return types.
        if (!fullPrefix.contains(".") && (fullPrefix.length() >= 2 || parameters.getInvocationCount() >= 2)) {
            addShortNameProjectClasses(project, fullPrefix, parameters.getInvocationCount(), addedFqns, prefixedResult);
        }

        if (!addedAliases.isEmpty() || !addedFqns.isEmpty()) {
            result.runRemainingContributors(parameters, completionResult -> {
                LookupElement item = completionResult.getLookupElement();
                String lookup = item.getLookupString();
                if (addedFqns.contains(lookup) || addedAliases.contains(lookup.toLowerCase(Locale.ROOT))) {
                    return;
                }
                result.passResult(completionResult);
            });
        }
    }

    @NotNull
    private static LookupElement buildInferredClassElement(@NotNull InferredResultType inferred) {
        PsiClass psiClass = inferred.psiClass();
        String insertFqn = inferred.insertQualifiedName();
        String displayFqn = inferred.displayQualifiedName();
        String presentable = buildClassPresentableName(psiClass, displayFqn);
        String packageTail = buildPackageTail(displayFqn, presentable);
        String typeText = buildInferredTypeText(inferred);

        LookupElementBuilder builder = LookupElementBuilder.create(psiClass, insertFqn)
            .withPresentableText(presentable)
            .withTailText(packageTail, true)
            .withTypeText(typeText, true)
            .withIcon(psiClass.getIcon(0))
            .withInsertHandler(createReplaceAttributeValueHandler(insertFqn));

        builder = addClassLookupStrings(builder, psiClass, insertFqn, displayFqn, presentable);
        if (inferred.primary()) {
            builder = builder.bold();
        }
        return builder;
    }

    @NotNull
    private static LookupElement buildInferredAliasElement(@NotNull String alias,
                                                           @NotNull InferredResultType inferred) {
        LookupElementBuilder builder = LookupElementBuilder.create(alias)
            .withPresentableText(alias)
            .withTailText(" (" + inferred.displayQualifiedName() + ")", true)
            .withTypeText(buildInferredTypeText(inferred), true)
            .withIcon(inferred.psiClass().getIcon(0))
            .withInsertHandler(createReplaceAttributeValueHandler(alias));
        if (inferred.primary()) {
            builder = builder.bold();
        }
        return builder;
    }

    @NotNull
    private static String buildInferredTypeText(@NotNull InferredResultType inferred) {
        String base = "← " + inferred.sourceReturnTypeText();
        if (inferred.note() != null && !inferred.note().isBlank()) {
            return base + " (" + inferred.note() + ")";
        }
        return base;
    }

    private static void addShortNameProjectClasses(@NotNull Project project,
                                                   @NotNull String fullPrefix,
                                                   int invocationCount,
                                                   @NotNull Set<String> addedFqns,
                                                   @NotNull CompletionResultSet prefixedResult) {
        CamelHumpMatcher matcher = new CamelHumpMatcher(fullPrefix, false);
        GlobalSearchScope scope = invocationCount >= 2
            ? GlobalSearchScope.allScope(project)
            : GlobalSearchScope.projectScope(project);
        PsiShortNamesCache cache = PsiShortNamesCache.getInstance(project);

        int[] count = {0};
        try {
            cache.processAllClassNames(className -> {
                ProgressManager.checkCanceled();
                if (count[0] >= MAX_SHORT_NAME_CLASS_RESULTS) {
                    return false;
                }
                if (!matcher.prefixMatches(className)) {
                    return true;
                }
                PsiClass[] classes = cache.getClassesByName(className, scope);
                for (PsiClass psiClass : classes) {
                    ProgressManager.checkCanceled();
                    if (count[0] >= MAX_SHORT_NAME_CLASS_RESULTS) {
                        return false;
                    }
                    if (!isEligibleFallbackClass(psiClass)) {
                        continue;
                    }
                    String insertFqn = SelectResultTypeResolver.resolveInsertQualifiedName(psiClass);
                    if (insertFqn.isEmpty() || !addedFqns.add(insertFqn)) {
                        continue;
                    }
                    String displayFqn = psiClass.getQualifiedName() != null ? psiClass.getQualifiedName() : insertFqn;
                    String presentable = buildClassPresentableName(psiClass, displayFqn);
                    String packageTail = buildPackageTail(displayFqn, presentable);

                    LookupElementBuilder builder = LookupElementBuilder.create(psiClass, insertFqn)
                        .withPresentableText(presentable)
                        .withTailText(packageTail, true)
                        .withIcon(psiClass.getIcon(0))
                        .withInsertHandler(createReplaceAttributeValueHandler(insertFqn));
                    builder = addClassLookupStrings(builder, psiClass, insertFqn, displayFqn, presentable);
                    prefixedResult.addElement(PrioritizedLookupElement.withPriority(builder, SHORT_NAME_CLASS_PRIORITY));
                    count[0]++;
                }
                return true;
            });
        } catch (IndexNotReadyException ignored) {
        }
    }

    private static boolean isEligibleFallbackClass(@NotNull PsiClass psiClass) {
        if (!psiClass.isValid() || psiClass.isAnnotationType()) {
            return false;
        }
        String qName = psiClass.getQualifiedName();
        if (qName == null || qName.isBlank()) {
            return false;
        }
        return psiClass.hasModifierProperty(PsiModifier.PUBLIC) || !psiClass.hasModifierProperty(PsiModifier.PRIVATE);
    }

    @NotNull
    private static LookupElementBuilder addClassLookupStrings(@NotNull LookupElementBuilder builder,
                                                              @NotNull PsiClass psiClass,
                                                              @NotNull String insertFqn,
                                                              @NotNull String displayFqn,
                                                              @NotNull String presentable) {
        String simpleName = psiClass.getName();
        if (simpleName != null && !simpleName.isEmpty()) {
            builder = builder.withLookupString(simpleName);
        }
        if (!presentable.equals(simpleName)) {
            builder = builder.withLookupString(presentable);
        }
        if (!displayFqn.equals(insertFqn)) {
            builder = builder.withLookupString(displayFqn);
        }
        return builder;
    }

    @NotNull
    private static String buildClassPresentableName(@NotNull PsiClass psiClass, @NotNull String displayFqn) {
        PsiClass containingClass = psiClass.getContainingClass();
        String simpleName = psiClass.getName();
        if (simpleName == null || simpleName.isEmpty()) {
            return displayFqn;
        }
        if (containingClass != null && containingClass.getName() != null) {
            return containingClass.getName() + "." + simpleName;
        }
        return simpleName;
    }

    @NotNull
    private static String buildPackageTail(@NotNull String displayFqn, @NotNull String presentable) {
        String suffix = "." + presentable;
        if (displayFqn.endsWith(suffix)) {
            String pkg = displayFqn.substring(0, displayFqn.length() - suffix.length());
            if (!pkg.isEmpty()) {
                return " (" + pkg + ")";
            }
        }
        String pkg = StringUtil.getPackageName(displayFqn);
        return pkg.isEmpty() ? "" : " (" + pkg + ")";
    }

    @NotNull
    private static List<String> findAliasesForClass(@NotNull Project project,
                                                    @NotNull PsiClass psiClass,
                                                    @Nullable PsiElement contextElement) {
        LinkedHashSet<String> aliases = new LinkedHashSet<>();
        String qName = psiClass.getQualifiedName();
        if (qName != null) {
            List<String> builtIns = BUILT_IN_ALIASES_BY_FQN.get(qName);
            if (builtIns != null) {
                aliases.addAll(builtIns);
            }
        }
        JavaUtils.getAnnotationValueText(psiClass, Annotation.ALIAS).ifPresent(alias -> {
            String trimmed = alias.trim();
            if (!trimmed.isEmpty()) {
                aliases.add(trimmed);
            }
        });
        try {
            for (AliasDesc desc : AliasFacade.getInstance(project).getAliasDescs(contextElement)) {
                if (desc == null || desc.getClazz() == null || desc.getAlias() == null) {
                    continue;
                }
                String alias = desc.getAlias().trim();
                if (alias.isEmpty()) {
                    continue;
                }
                if (psiClass.isEquivalentTo(desc.getClazz())
                    || (qName != null && qName.equals(desc.getClazz().getQualifiedName()))) {
                    aliases.add(alias);
                }
            }
        } catch (IndexNotReadyException ignored) {
        }
        return new ArrayList<>(aliases);
    }

    @Nullable
    private static String extractAttributePrefix(@NotNull XmlAttributeValue attributeValue, int caretOffset) {
        TextRange valueRange = ElementManipulators.getValueTextRange(attributeValue);
        int attrStart = attributeValue.getTextRange().getStartOffset();
        int valueStartOffset = attrStart + valueRange.getStartOffset();
        int valueEndOffset = attrStart + valueRange.getEndOffset();
        if (caretOffset < valueStartOffset || caretOffset > valueEndOffset) {
            return null;
        }
        PsiFile file = attributeValue.getContainingFile();
        if (file == null) {
            return null;
        }
        CharSequence text = file.getText();
        int clampedEnd = Math.min(caretOffset, text.length());
        if (valueStartOffset > clampedEnd) {
            return null;
        }
        String raw = text.subSequence(valueStartOffset, clampedEnd).toString();
        int dummyIdx = raw.indexOf(CompletionUtilCore.DUMMY_IDENTIFIER_TRIMMED);
        if (dummyIdx >= 0) {
            raw = raw.substring(0, dummyIdx);
        }
        return raw;
    }

    @NotNull
    private static XmlTag findOriginalTag(@NotNull CompletionParameters parameters, @NotNull XmlTag fallbackTag) {
        PsiElement originalPos = parameters.getOriginalPosition();
        if (originalPos != null) {
            XmlTag originalTag = PsiTreeUtil.getParentOfType(originalPos, XmlTag.class, false);
            if (originalTag != null && originalTag.getName().equals(fallbackTag.getName())) {
                return originalTag;
            }
        }
        return fallbackTag;
    }

    @NotNull
    private static InsertHandler<LookupElement> createReplaceAttributeValueHandler(@NotNull String textToInsert) {
        return (InsertionContext context, LookupElement item) -> {
            context.commitDocument();
            PsiFile file = context.getFile();
            int textLen = file.getTextLength();
            if (textLen == 0) {
                return;
            }
            int probeOffset = Math.max(0, Math.min(context.getStartOffset(), textLen - 1));
            PsiElement elem = file.findElementAt(probeOffset);
            XmlAttributeValue attrValue = PsiTreeUtil.getParentOfType(elem, XmlAttributeValue.class, false);
            if (attrValue == null && probeOffset > 0) {
                elem = file.findElementAt(probeOffset - 1);
                attrValue = PsiTreeUtil.getParentOfType(elem, XmlAttributeValue.class, false);
            }
            if (attrValue == null) {
                return;
            }
            TextRange valueRange = ElementManipulators.getValueTextRange(attrValue);
            int attrStart = attrValue.getTextRange().getStartOffset();
            int replaceStart = attrStart + valueRange.getStartOffset();
            int replaceEnd = attrStart + valueRange.getEndOffset();
            context.getDocument().replaceString(replaceStart, replaceEnd, textToInsert);
            context.getEditor().getCaretModel().moveToOffset(replaceStart + textToInsert.length());
        };
    }
}
