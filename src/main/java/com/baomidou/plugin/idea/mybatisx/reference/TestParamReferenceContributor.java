package com.baomidou.plugin.idea.mybatisx.reference;

import com.baomidou.plugin.idea.mybatisx.dom.model.Sql;
import com.baomidou.plugin.idea.mybatisx.inspection.MapperParameterValidator;
import com.baomidou.plugin.idea.mybatisx.inspection.ParameterQuickFixFactory;
import com.baomidou.plugin.idea.mybatisx.util.MapperUtils;
import com.baomidou.plugin.idea.mybatisx.util.OgnlUtils;
import com.intellij.codeInspection.LocalQuickFix;
import com.intellij.codeInspection.LocalQuickFixProvider;
import com.intellij.util.xml.DomUtil;
import com.intellij.codeInsight.lookup.LookupElementBuilder;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.patterns.PlatformPatterns;
import com.intellij.patterns.PsiElementPattern;
import com.intellij.patterns.StandardPatterns;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiAnnotationMemberValue;
import com.intellij.psi.PsiArrayType;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiConstantEvaluationHelper;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.PsiParameterList;
import com.intellij.psi.PsiReference;
import com.intellij.psi.PsiReferenceBase;
import com.intellij.psi.PsiReferenceContributor;
import com.intellij.psi.PsiReferenceProvider;
import com.intellij.psi.PsiReferenceRegistrar;
import com.intellij.psi.PsiType;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.xml.XmlAttribute;
import com.intellij.psi.xml.XmlAttributeValue;
import com.intellij.psi.xml.XmlTag;
import com.intellij.util.PlatformIcons;
import com.intellij.util.ProcessingContext;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.beans.Introspector;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static com.baomidou.plugin.idea.mybatisx.util.OgnlUtils.resolveClass;

/**
 * <if test="username != null">
 * <when test="username != null">
 * 提示
 */
public class TestParamReferenceContributor extends PsiReferenceContributor {

    public static final PsiElementPattern.Capture<XmlAttributeValue> TEST_ATTRIBUTE_VALUE = PlatformPatterns.psiElement(XmlAttributeValue.class)
        .withParent(PlatformPatterns.psiElement(XmlAttribute.class)
            .withName("test")
            .withParent(PlatformPatterns.psiElement(XmlTag.class)
                .withName(StandardPatterns.string().oneOf("if", "when", "foreach", "bind"))));

    public static final PsiElementPattern.Capture<XmlAttributeValue> COLLECTION_ATTRIBUTE_VALUE = PlatformPatterns.psiElement(XmlAttributeValue.class)
        .withParent(PlatformPatterns.psiElement(XmlAttribute.class)
            .withName("collection")
            .withParent(PlatformPatterns.psiElement(XmlTag.class)
                .withName("foreach")));

    public static final PsiElementPattern.Capture<XmlAttributeValue> BIND_ATTRIBUTE_VALUE = PlatformPatterns.psiElement(XmlAttributeValue.class)
        .withParent(PlatformPatterns.psiElement(XmlAttribute.class)
            .withName("value")
            .withParent(PlatformPatterns.psiElement(XmlTag.class)
                .withName("bind")));

    @Override
    public void registerReferenceProviders(@NotNull PsiReferenceRegistrar registrar) {
        PsiReferenceProvider provider = new PsiReferenceProvider() {
            @Override
            public PsiReference @NotNull [] getReferencesByElement(@NotNull PsiElement element, @NotNull ProcessingContext context) {
                if (!(element instanceof XmlAttributeValue)
                    || DumbService.isDumb(element.getProject())
                    || !MapperUtils.isElementWithinMybatisFile(element)) {
                    return PsiReference.EMPTY_ARRAY;
                }
                String text = element.getText();
                if (text == null || text.isEmpty()) {
                    return PsiReference.EMPTY_ARRAY;
                }
                List<PsiReference> references = new ArrayList<>();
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

                // Simple state machine for tokenizer
                // Needs to handle:
                // 1. Identifiers (user, name, etc.)
                // 2. Dots (.)
                // 3. Method calls ()
                // 4. Static access @Class@Member
                // 5. String literals ("...", '...', &quot;...&quot;, &apos;...&apos;)

                for (int i = offset; i < end; i++) {
                    int skipEnd = OgnlUtils.skipStringLiteral(text, i, end);
                    if (skipEnd != -1) {
                        if (startCoords != -1) {
                            addReference(element, references, sb.toString(), startCoords);
                            sb = new StringBuilder();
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
                        // Dot outside an identifier chain (e.g. 'a'.toString(), "a".equals(x), foo().trim())
                        // starts a chained member/method access rather than a root Mapper parameter.
                        skippingChainedMember = true;
                    } else if (c == '(') {
                        // Method start. If we have a pending token, register it.
                        if (startCoords != -1) {
                            String value = sb.toString();
                            addReference(element, references, value, startCoords);
                            sb = new StringBuilder();
                            startCoords = -1;
                        }
                    } else {
                        if (startCoords != -1) {
                            addReference(element, references, sb.toString(), startCoords);
                            sb = new StringBuilder();
                            startCoords = -1;
                        }
                    }
                }
                if (startCoords != -1) {
                    addReference(element, references, sb.toString(), startCoords);
                }

                return references.toArray(new PsiReference[0]);
            }
        };
        registrar.registerReferenceProvider(TEST_ATTRIBUTE_VALUE, provider);
        registrar.registerReferenceProvider(COLLECTION_ATTRIBUTE_VALUE, provider);
        registrar.registerReferenceProvider(BIND_ATTRIBUTE_VALUE, provider);
    }

    private void addReference(PsiElement element, List<PsiReference> references, String value, int startOffset) {
        if (isKeyword(value)) return;
        if (value.matches("[\\d.]+")) return;
        references.add(new TestParamReference(element, new TextRange(startOffset, startOffset + value.length()), value));
    }

    private boolean isKeyword(String value) {
        return "and".equals(value) || "or".equals(value) || "null".equals(value) || "true".equals(value) || "false".equals(value)
            || "not".equals(value) || "new".equals(value) || "instanceof".equals(value)
            || "lt".equals(value) || "gt".equals(value) || "lte".equals(value) || "gte".equals(value)
            || "eq".equals(value) || "neq".equals(value);
    }

    public static class TestParamReference extends PsiReferenceBase<PsiElement> implements LocalQuickFixProvider {
        private final String value;
        private final boolean inSqlFragment;

        public TestParamReference(@NotNull PsiElement element, TextRange rangeInElement, String value) {
            super(element, rangeInElement);
            this.value = value;
            this.inSqlFragment = DomUtil.findDomElement(element, Sql.class) != null;
        }

        public @NotNull String getExpressionValue() {
            return value;
        }

        @Override
        public boolean isSoft() {
            if (DumbService.isDumb(myElement.getProject())) {
                return true;
            }
            if (value.startsWith("@")) {
                return super.isSoft();
            }
            if (!inSqlFragment) {
                if (MapperParameterValidator.isImplicitOrDynamicAllowed(myElement, value)) {
                    return true;
                }
                return super.isSoft();
            }
            // 在公共 <sql> 片段中：
            // 如果能找到候选方法，且表达式的根参数（如 param）在候选方法中能匹配到，
            // 说明该公共片段针对这些方法有明确的来源。此时不是软引用，需严格校验字段是否存在；
            // 否则（找不到引用该 sql 的方法，或者根参数都不匹配），保持为软引用，避免误报红。
            if (MapperParameterValidator.isImplicitOrDynamicAllowed(myElement, value)) {
                return true;
            }
            List<PsiMethod> candidatePsiMethods = OgnlUtils.findCandidatePsiMethods(myElement);
            if (candidatePsiMethods.isEmpty()) {
                return true;
            }
            String rootParam = value.split("\\.")[0];
            Project project = myElement.getProject();
            for (PsiMethod method : candidatePsiMethods) {
                if (OgnlUtils.hasRootParam(method, rootParam, project)) {
                    return false;
                }
            }
            return true;
        }

        @Override
        public LocalQuickFix @Nullable [] getQuickFixes() {
            if (DumbService.isDumb(myElement.getProject()) || value.startsWith("@")) {
                return LocalQuickFix.EMPTY_ARRAY;
            }
            boolean preferCollection = COLLECTION_ATTRIBUTE_VALUE.accepts(myElement);
            MapperParameterValidator.ValidationResult result = MapperParameterValidator.validate(
                myElement, value, true, false, preferCollection
            );
            if (result.valid() || result.suggestions().isEmpty()) {
                return LocalQuickFix.EMPTY_ARRAY;
            }
            return ParameterQuickFixFactory.createQuickFixes(
                value, result.failingSegment(), result.suggestions(), getRangeInElement()
            );
        }

        @Override
        public @Nullable PsiElement resolve() {
            if (DumbService.isDumb(myElement.getProject())) {
                return null;
            }
            // Check for Static Access
            if (value.startsWith("@")) {
                return resolveStatic(value);
            }

            return OgnlUtils.resolveExpression(myElement, this.value);
        }

        private PsiElement resolveStatic(String value) {
            Project project = myElement.getProject();
            JavaPsiFacade facade = JavaPsiFacade.getInstance(project);
            GlobalSearchScope scope = GlobalSearchScope.allScope(project);

            // Case 1: @Class@  (e.g. @java.lang.Math@)
            if (value.endsWith("@")) {
                String className = value.substring(1, value.length() - 1);
                return facade.findClass(className, scope);
            }

            // Case 2: @Class@Member (e.g. @java.lang.Math@PI)
            // Scanner splits this into one token? or multiple?
            // Our scanner: Character.isJavaIdentifierPart includes letters, numbers.
            // '.' and '@' are manually included.
            // So "@java.lang.Math@PI" is one token.

            int secondAt = value.indexOf('@', 1);
            if (secondAt > 1 && secondAt < value.length() - 1) {
                String className = value.substring(1, secondAt);
                String memberName = value.substring(secondAt + 1);

                PsiClass psiClass = facade.findClass(className, scope);
                if (psiClass != null) {
                    // Try field
                    PsiField field = psiClass.findFieldByName(memberName, true);
                    if (field != null && field.hasModifierProperty(PsiModifier.STATIC)) {
                        return field;
                    }
                    // Try method
                    PsiMethod[] methods = psiClass.findMethodsByName(memberName, true);
                    for (PsiMethod m : methods) {
                        if (m.hasModifierProperty(PsiModifier.STATIC)) {
                            return m;
                        }
                    }
                }
            }
            return null;
        }

        @Nullable
        private PsiMethod getPsiMethod() {
            return OgnlUtils.getPsiMethod(myElement);
        }

        @Override
        public Object @NotNull [] getVariants() {
            if (DumbService.isDumb(myElement.getProject())) {
                return new Object[0];
            }
            List<PsiMethod> psiMethods = OgnlUtils.findCandidatePsiMethods(myElement);
            if (psiMethods.isEmpty()) return new Object[0];

            int lastDot = value.lastIndexOf('.');
            com.baomidou.plugin.idea.mybatisx.setting.SqlCompletionSettingsState sqlCompSettings =
                IfCompletionSupport.getSettings();
            boolean smartCompletionEnabled = sqlCompSettings.isSmartTagCompletionEnabled();
            if (lastDot == -1) {
                if (smartCompletionEnabled && COLLECTION_ATTRIBUTE_VALUE.accepts(myElement)) {
                    com.baomidou.plugin.idea.mybatisx.setting.ForeachCompletionSettingsState foreachSettings =
                        ForeachCompletionSupport.getSettings();
                    if (foreachSettings.isPrioritizeCollectionsEnabled()) {
                        return ForeachCompletionSupport.buildCollectionAttributeVariants(
                            myElement, psiMethods, foreachSettings
                        );
                    }
                    if (foreachSettings.isExpandTemplatesInCollectionEnabled()) {
                        return mergeTemplatesIntoLegacyVariants(getTopLevelVariants(psiMethods), psiMethods, foreachSettings);
                    }
                }
                if (smartCompletionEnabled
                    && sqlCompSettings.isExpandTemplatesInTestAttributeEnabled()
                    && TEST_ATTRIBUTE_VALUE.accepts(myElement)) {
                    return IfCompletionSupport.buildTestAttributeVariants(
                        myElement, psiMethods, getRangeInElement(), sqlCompSettings
                    );
                }
                return getTopLevelVariants(psiMethods);
            } else {
                String prefix = value.substring(0, lastDot);
                String lookupPrefix = value.substring(0, lastDot + 1);

                PsiElement target = OgnlUtils.resolveExpression(myElement, prefix);
                PsiType type = OgnlUtils.getType(target);

                if (type != null) {
                    if (smartCompletionEnabled
                        && sqlCompSettings.isExpandTemplatesInTestAttributeEnabled()
                        && TEST_ATTRIBUTE_VALUE.accepts(myElement)) {
                        return IfCompletionSupport.buildMemberTestVariants(
                            type, lookupPrefix, myElement, getRangeInElement(), sqlCompSettings
                        );
                    }
                    return getMemberVariants(type, lookupPrefix, myElement.getProject());
                }
            }
            return new Object[0];
        }

        private void addBindVariants(List<Object> variants, Set<String> addedNames) {
            for (XmlTag bindTag : OgnlUtils.findVisibleBindTags(myElement)) {
                String name = bindTag.getAttributeValue("name");
                if (name != null && !name.isEmpty() && addedNames.add(name)) {
                    variants.add(LookupElementBuilder.create(name)
                        .withTypeText("bind")
                        .withIcon(PlatformIcons.VARIABLE_ICON));
                }
            }
        }

        private void addForeachVariants(List<Object> variants) {
            PsiElement current = myElement;
            while (current != null) {
                if (current instanceof XmlTag tag) {
                    if ("foreach".equals(tag.getName())) {
                        String item = tag.getAttributeValue("item");
                        if (item != null) {
                            variants.add(LookupElementBuilder.create(item).withIcon(PlatformIcons.VARIABLE_ICON));
                        }
                        String index = tag.getAttributeValue("index");
                        if (index != null) {
                            variants.add(LookupElementBuilder.create(index).withIcon(PlatformIcons.VARIABLE_ICON));
                        }
                    }
                }
                current = current.getParent();
            }
        }

        private Object[] getTopLevelVariants(List<PsiMethod> psiMethods) {
            List<Object> variants = new ArrayList<>();
            Set<String> addedNames = new HashSet<>();
            Project project = myElement.getProject();
            PsiConstantEvaluationHelper constantEvaluationHelper = JavaPsiFacade.getInstance(project).getConstantEvaluationHelper();

            for (PsiMethod psiMethod : psiMethods) {
                PsiParameterList parameterList = psiMethod.getParameterList();
                for (PsiParameter psiParameter : parameterList.getParameters()) {
                    PsiAnnotation annotation = psiParameter.getAnnotation(com.baomidou.plugin.idea.mybatisx.annotation.Annotation.PARAM.getQualifiedName());
                    if (annotation != null) {
                        PsiAnnotationMemberValue paramAnnotationValue = annotation.findAttributeValue("value");
                        String paramValue = (String) constantEvaluationHelper.computeConstantExpression(paramAnnotationValue);
                        if (paramValue != null && addedNames.add(paramValue)) {
                            variants.add(LookupElementBuilder.create(paramValue)
                                .withTypeText(psiParameter.getType().getPresentableText())
                                .withIcon(psiParameter.getIcon(0)));
                        }
                    } else {
                        String name = psiParameter.getName();
                        if (addedNames.add(name)) {
                            variants.add(LookupElementBuilder.create(name)
                                .withTypeText(psiParameter.getType().getPresentableText())
                                .withIcon(psiParameter.getIcon(0)));
                        }
                        if (parameterList.getParametersCount() == 1) {
                            addMemberVariants(variants, psiParameter.getType(), "", project);
                        }
                    }
                }
            }
            addBindVariants(variants, addedNames);
            addForeachVariants(variants);
            // Add keywords
            addKeywords(variants);
            return variants.toArray();
        }

        private Object[] mergeTemplatesIntoLegacyVariants(
            Object[] legacyVariants,
            List<PsiMethod> psiMethods,
            com.baomidou.plugin.idea.mybatisx.setting.ForeachCompletionSettingsState foreachSettings
        ) {
            List<Object> merged = new ArrayList<>(List.of(legacyVariants));
            Object[] smartVariants = ForeachCompletionSupport.buildCollectionAttributeVariants(
                myElement, psiMethods, foreachSettings
            );
            for (Object variant : smartVariants) {
                if (variant instanceof com.intellij.codeInsight.lookup.LookupElement el
                    && el.getLookupString() != null) {
                    // Append template-expanded lookup entries (distinct non-String objects)
                    Object unwrapped = el instanceof com.intellij.codeInsight.lookup.LookupElementDecorator<?> dec
                        ? dec.getDelegate().getObject()
                        : el.getObject();
                    if (!(unwrapped instanceof String)) {
                        merged.add(variant);
                    }
                }
            }
            return merged.toArray();
        }

        private void addKeywords(List<Object> variants) {
            String[] keywords = {"and", "or", "null", "true", "false", "new", "not", "eq", "neq", "lt", "gt", "lte", "gte"};
            for (String k : keywords) {
                variants.add(LookupElementBuilder.create(k).bold());
            }
        }

        private Object[] getMemberVariants(PsiType type, String prefix, Project project) {
            List<Object> variants = new ArrayList<>();
            addMemberVariants(variants, type, prefix, project);
            return variants.toArray();
        }

        private void addMemberVariants(List<Object> variants, PsiType type, String prefix, Project project) {
            if (type instanceof PsiArrayType) {
                variants.add(LookupElementBuilder.create(prefix + "length")
                    .withTypeText("int")
                    .withIcon(PlatformIcons.FIELD_ICON));
            }

            PsiClass psiClass = resolveClass(type);
            if (psiClass != null) {
                Set<String> addedProperties = new HashSet<>();
                for (PsiField field : psiClass.getAllFields()) {
                    variants.add(LookupElementBuilder.create(field.getName())
                        .withPresentableText(prefix + field.getName())
                        .withTypeText(field.getType().getPresentableText())
                        .withIcon(field.getIcon(0)));
                    addedProperties.add(field.getName());
                }
                for (PsiMethod method : psiClass.getAllMethods()) {
                    if (!method.isConstructor() && BaseJpaTestIsOk(method)) {
                        // Add the method itself
                        variants.add(LookupElementBuilder.create(prefix + method.getName() + "()")
                            .withTypeText(method.getReturnType() != null ? method.getReturnType().getPresentableText() : "")
                            .withIcon(method.getIcon(0)));

                        // Also add as a property if it's a getter
                        String name = method.getName();
                        String propertyName = null;
                        if (name.startsWith("get") && name.length() > 3) {
                            propertyName = Introspector.decapitalize(name.substring(3));
                        } else if (name.startsWith("is") && name.length() > 2) {
                            propertyName = Introspector.decapitalize(name.substring(2));
                        }

                        if (propertyName != null && !addedProperties.contains(propertyName)) {
                            variants.add(LookupElementBuilder.create(prefix + propertyName)
                                .withTypeText(method.getReturnType() != null ? method.getReturnType().getPresentableText() : "")
                                .withIcon(method.getIcon(0)));
                            addedProperties.add(propertyName);
                        }
                    }
                }
            }
        }


        private boolean BaseJpaTestIsOk(PsiMethod method) {
            // Filter Object methods?
            String name = method.getName();
            return !"wait".equals(name) && !"notify".equals(name) && !"notifyAll".equals(name)
                && !"getClass".equals(name) && !"clone".equals(name) && !"finalize".equals(name);
        }
    }
}
