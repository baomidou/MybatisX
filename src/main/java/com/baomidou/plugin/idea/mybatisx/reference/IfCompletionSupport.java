package com.baomidou.plugin.idea.mybatisx.reference;

import com.baomidou.plugin.idea.mybatisx.setting.ForeachCompletionSettingsState;
import com.baomidou.plugin.idea.mybatisx.setting.IfTestRuleConfig;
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
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.PsiParameterList;
import com.intellij.psi.PsiType;
import com.intellij.psi.util.PsiTreeUtil;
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
 * Shared helpers for type-aware {@code <if test="...">} / {@code <when test="...">} completion,
 * Java type classification into {@link IfTestTypeCategory}, OGNL expression rendering,
 * SQL clause context detection, and interactive {@code <if>} tag insertion.
 */
public final class IfCompletionSupport {

    private static final Set<String> STRING_CANONICAL_TYPES = Set.of(
        "java.lang.String", "java.lang.CharSequence", "java.lang.StringBuilder", "java.lang.StringBuffer"
    );
    private static final Set<String> STRING_SHORT_NAMES = Set.of(
        "String", "CharSequence", "StringBuilder", "StringBuffer"
    );
    private static final String[] OGNL_KEYWORDS = {
        "and", "or", "null", "true", "false", "new", "not", "eq", "neq", "lt", "gt", "lte", "gte"
    };
    private static final Pattern FOLLOWING_OPERATOR_PATTERN = Pattern.compile(
        "^\\s*(?:!=|==|<=|>=|<|>|\\.|\\b(?:eq|neq|lt|gt|lte|gte)\\b)",
        Pattern.CASE_INSENSITIVE
    );
    private static final Pattern XML_COMMENT_PATTERN = Pattern.compile("<!--.*?-->", Pattern.DOTALL);
    private static final Pattern XML_TAG_PATTERN = Pattern.compile("<[^>]*>");
    private static final Pattern TRAILING_WHERE_PATTERN = Pattern.compile(
        "\\b(?:WHERE|AND|OR)\\b",
        Pattern.CASE_INSENSITIVE
    );
    private static final Pattern TRAILING_SET_PATTERN = Pattern.compile(
        "\\bSET\\b",
        Pattern.CASE_INSENSITIVE
    );

    private IfCompletionSupport() {
    }

    public enum SqlClauseContext {
        WHERE_CLAUSE,
        SET_CLAUSE,
        GENERIC
    }

    public enum ParamOrigin {
        METHOD_PARAM(30.0),
        NESTED_PROPERTY(20.0),
        BIND_OR_FOREACH(15.0);

        private final double priority;

        ParamOrigin(double priority) {
            this.priority = priority;
        }

        public double priority() {
            return priority;
        }
    }

    public record ParamCandidate(
        @NotNull String name,
        @NotNull String typeText,
        @NotNull IfTestTypeCategory category,
        @NotNull ParamOrigin origin,
        @Nullable Icon icon
    ) {
        public double basePriority() {
            return origin.priority();
        }
    }

    public static @NotNull SqlCompletionSettingsState getSettings() {
        return MybatisXSettings.getInstance().getSqlCompletion();
    }

    public static @NotNull IfTestTypeCategory classifyType(@Nullable PsiType type, @NotNull Project project) {
        if (type == null) {
            return IfTestTypeCategory.OTHER;
        }
        if (type instanceof PsiArrayType) {
            return IfTestTypeCategory.ARRAY;
        }
        if (OgnlUtils.isTypeOrInheritor(type, "java.lang.String", project)
            || OgnlUtils.isTypeOrInheritor(type, "java.lang.CharSequence", project)) {
            return IfTestTypeCategory.STRING;
        }
        ForeachCompletionSupport.CollectionKind collKind = ForeachCompletionSupport.classifyType(type, project);
        if (collKind == ForeachCompletionSupport.CollectionKind.COLLECTION_OR_ARRAY) {
            return IfTestTypeCategory.COLLECTION;
        }
        if (collKind == ForeachCompletionSupport.CollectionKind.MAP) {
            return IfTestTypeCategory.MAP;
        }
        String canonical = stripGenerics(type.getCanonicalText());
        if (STRING_CANONICAL_TYPES.contains(canonical)) {
            return IfTestTypeCategory.STRING;
        }
        String presentable = stripGenerics(type.getPresentableText());
        if (STRING_SHORT_NAMES.contains(presentable)) {
            return IfTestTypeCategory.STRING;
        }
        return IfTestTypeCategory.OTHER;
    }

    public static @Nullable String renderTestExpression(@NotNull String paramName,
                                                        @NotNull IfTestTypeCategory category,
                                                        @NotNull SqlCompletionSettingsState settings) {
        IfTestRuleConfig rule = settings.resolveIfTestRule(category);
        if (!rule.isEnabled()) {
            return null;
        }
        return rule.render(paramName);
    }

    public static @NotNull String renderTestExpressionOrDefault(@NotNull String paramName,
                                                                @NotNull IfTestTypeCategory category,
                                                                @NotNull SqlCompletionSettingsState settings) {
        IfTestRuleConfig rule = settings.resolveIfTestRule(category);
        return rule.render(paramName);
    }

    public static @NotNull List<ParamCandidate> collectCandidates(@NotNull PsiElement context,
                                                                  @NotNull List<PsiMethod> psiMethods) {
        Project project = context.getProject();
        PsiConstantEvaluationHelper evalHelper = JavaPsiFacade.getInstance(project).getConstantEvaluationHelper();
        Map<String, ParamCandidate> map = new LinkedHashMap<>();

        for (PsiMethod method : psiMethods) {
            PsiParameterList paramList = method.getParameterList();
            PsiParameter[] params = paramList.getParameters();
            for (PsiParameter param : params) {
                PsiType paramType = param.getType();
                IfTestTypeCategory cat = classifyType(paramType, project);
                String typeText = paramType.getPresentableText();
                Icon icon = param.getIcon(0);

                PsiAnnotation paramAnno = param.getAnnotation(
                    com.baomidou.plugin.idea.mybatisx.annotation.Annotation.PARAM.getQualifiedName()
                );
                if (paramAnno != null) {
                    Object computed = evalHelper.computeConstantExpression(paramAnno.findAttributeValue("value"));
                    if (computed instanceof String paramName && !paramName.isEmpty()) {
                        putCandidate(map, new ParamCandidate(paramName, typeText, cat, ParamOrigin.METHOD_PARAM, icon));
                    }
                } else {
                    String name = param.getName();
                    if (!name.isEmpty()) {
                        putCandidate(map, new ParamCandidate(name, typeText, cat, ParamOrigin.METHOD_PARAM, icon));
                    }
                    if (params.length == 1) {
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
                IfTestTypeCategory cat = classifyType(bindType, project);
                String typeText = bindType != null ? bindType.getPresentableText() : "bind";
                putCandidate(map, new ParamCandidate(name, typeText, cat, ParamOrigin.BIND_OR_FOREACH, PlatformIcons.VARIABLE_ICON));
            }
        }

        for (XmlTag foreachTag : OgnlUtils.findVisibleForeachTags(context)) {
            String item = foreachTag.getAttributeValue("item");
            if (item != null && !item.isEmpty()) {
                PsiElement resolved = OgnlUtils.resolveForeachVariable(context, item);
                PsiType varType = OgnlUtils.getType(resolved);
                IfTestTypeCategory cat = classifyType(varType, project);
                String typeText = varType != null ? varType.getPresentableText() : "foreach item";
                putCandidate(map, new ParamCandidate(item, typeText, cat, ParamOrigin.BIND_OR_FOREACH, PlatformIcons.VARIABLE_ICON));
            }
            String index = foreachTag.getAttributeValue("index");
            if (index != null && !index.isEmpty()) {
                PsiElement resolved = OgnlUtils.resolveForeachVariable(context, index);
                PsiType varType = OgnlUtils.getType(resolved);
                IfTestTypeCategory cat = classifyType(varType, project);
                String typeText = varType != null ? varType.getPresentableText() : "foreach index";
                putCandidate(map, new ParamCandidate(index, typeText, cat, ParamOrigin.BIND_OR_FOREACH, PlatformIcons.VARIABLE_ICON));
            }
        }

        List<ParamCandidate> result = new ArrayList<>(map.values());
        result.sort(Comparator.comparingDouble(ParamCandidate::basePriority).reversed()
            .thenComparing(ParamCandidate::name));
        return result;
    }

    private static void addSingleParamMemberCandidates(@NotNull Map<String, ParamCandidate> map,
                                                       @NotNull PsiType paramType,
                                                       @NotNull Project project) {
        IfTestTypeCategory rootCat = classifyType(paramType, project);
        if (rootCat != IfTestTypeCategory.OTHER) {
            return;
        }
        PsiClass psiClass = OgnlUtils.resolveClass(paramType);
        if (psiClass == null || isStandardLibraryClass(psiClass)) {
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
                putCandidate(map, new ParamCandidate(
                    name, type.getPresentableText(), classifyType(type, project),
                    ParamOrigin.NESTED_PROPERTY, field.getIcon(0)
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
            String propName = extractGetterPropertyName(method.getName());
            if (propName != null && !"class".equals(propName) && seen.add(propName)) {
                PsiType retType = method.getReturnType();
                putCandidate(map, new ParamCandidate(
                    propName, retType != null ? retType.getPresentableText() : "",
                    classifyType(retType, project), ParamOrigin.NESTED_PROPERTY, method.getIcon(0)
                ));
            }
        }
    }

    /**
     * Builds smart top-level completion variants inside {@code <if test="...">} and {@code <when test="...">}.
     */
    public static Object @NotNull [] buildTestAttributeVariants(@NotNull PsiElement attrValueElement,
                                                                @NotNull List<PsiMethod> psiMethods,
                                                                @NotNull TextRange refRange,
                                                                @NotNull SqlCompletionSettingsState settings) {
        List<ParamCandidate> candidates = collectCandidates(attrValueElement, psiMethods);
        boolean allowExpand = !hasFollowingComparisonOperator(attrValueElement.getText(), refRange.getEndOffset());

        List<Object> variants = new ArrayList<>();
        for (ParamCandidate candidate : candidates) {
            double base = candidate.basePriority();
            if (allowExpand) {
                String expr = renderTestExpression(candidate.name(), candidate.category(), settings);
                if (expr != null && !expr.isBlank()) {
                    LookupElementBuilder expanded = LookupElementBuilder
                        .create(new TestExprKey(candidate.name(), expr), candidate.name())
                        .withPresentableText(candidate.name())
                        .withTailText("  -> " + expr, true)
                        .withTypeText(candidate.typeText())
                        .withIcon(candidate.icon())
                        .withInsertHandler(createReplaceExpressionInsertHandler(expr));
                    variants.add(PrioritizedLookupElement.withPriority(expanded, base + 10.0));
                }
            }
            LookupElementBuilder pure = LookupElementBuilder.create(candidate.name())
                .withTypeText(candidate.typeText())
                .withIcon(candidate.icon());
            variants.add(PrioritizedLookupElement.withPriority(pure, base));
        }

        for (String kw : OGNL_KEYWORDS) {
            variants.add(PrioritizedLookupElement.withPriority(LookupElementBuilder.create(kw).bold(), -10.0));
        }
        return variants.toArray();
    }

    /**
     * Builds smart member completion variants for chained expressions like {@code <if test="query.na<caret>">}.
     */
    public static Object @NotNull [] buildMemberTestVariants(@NotNull PsiType ownerType,
                                                             @NotNull String lookupPrefix,
                                                             @NotNull PsiElement attrValueElement,
                                                             @NotNull TextRange refRange,
                                                             @NotNull SqlCompletionSettingsState settings) {
        Project project = attrValueElement.getProject();
        boolean allowExpand = !hasFollowingComparisonOperator(attrValueElement.getText(), refRange.getEndOffset());
        List<Object> variants = new ArrayList<>();

        if (ownerType instanceof PsiArrayType) {
            String expr = lookupPrefix + "length";
            variants.add(PrioritizedLookupElement.withPriority(
                LookupElementBuilder.create(expr).withTypeText("int").withIcon(PlatformIcons.FIELD_ICON), 25.0
            ));
        }

        // OGNL special properties for Collection / Map (size, isEmpty, keys, values, entrySet)
        Set<String> addedOgnlNames = new HashSet<>();
        IfTestTypeCategory ownerCat = classifyType(ownerType, project);
        if (ownerCat == IfTestTypeCategory.COLLECTION || ownerCat == IfTestTypeCategory.MAP) {
            addOgnlSpecialMember(variants, addedOgnlNames, lookupPrefix, "size", "int", 28.0);
            addOgnlSpecialMember(variants, addedOgnlNames, lookupPrefix, "size()", "int", 27.0);
            addOgnlSpecialMember(variants, addedOgnlNames, lookupPrefix, "isEmpty", "boolean", 26.0);
            addOgnlSpecialMember(variants, addedOgnlNames, lookupPrefix, "isEmpty()", "boolean", 25.0);
        }
        if (ownerCat == IfTestTypeCategory.MAP) {
            addOgnlSpecialMember(variants, addedOgnlNames, lookupPrefix, "keys", "Set", 24.0);
            addOgnlSpecialMember(variants, addedOgnlNames, lookupPrefix, "values", "Collection", 23.0);
            addOgnlSpecialMember(variants, addedOgnlNames, lookupPrefix, "entrySet", "Set", 22.0);
        }

        PsiClass psiClass = OgnlUtils.resolveClass(ownerType);
        if (psiClass != null) {
            Set<String> seenProps = new HashSet<>(addedOgnlNames);
            for (PsiField field : psiClass.getAllFields()) {
                if (isObjectClassMember(field.getContainingClass())) {
                    continue;
                }
                String name = field.getName();
                if (seenProps.add(name)) {
                    addMemberPropertyVariants(variants, lookupPrefix + name, field.getType(), field.getIcon(0),
                        project, allowExpand, settings);
                }
            }
            for (PsiMethod method : psiClass.getAllMethods()) {
                if (method.isConstructor() || isObjectClassMember(method.getContainingClass())) {
                    continue;
                }
                String name = method.getName();
                if (isFilteredObjectMethod(name)) {
                    continue;
                }
                String propName = method.getParameterList().getParametersCount() == 0
                    ? extractGetterPropertyName(name)
                    : null;
                if (propName != null && !"class".equals(propName) && seenProps.add(propName)) {
                    addMemberPropertyVariants(variants, lookupPrefix + propName, method.getReturnType(), method.getIcon(0),
                        project, allowExpand, settings);
                }
                if (addedOgnlNames.add(name + "()")) {
                    variants.add(PrioritizedLookupElement.withPriority(
                        LookupElementBuilder.create(lookupPrefix + name + "()")
                            .withTypeText(method.getReturnType() != null ? method.getReturnType().getPresentableText() : "")
                            .withIcon(method.getIcon(0)),
                        5.0
                    ));
                }
            }
        }
        return variants.toArray();
    }

    private static void addOgnlSpecialMember(@NotNull List<Object> variants,
                                             @NotNull Set<String> addedNames,
                                             @NotNull String lookupPrefix,
                                             @NotNull String memberName,
                                             @NotNull String typeText,
                                             double priority) {
        if (addedNames.add(memberName)) {
            Icon icon = memberName.endsWith("()") ? PlatformIcons.METHOD_ICON : PlatformIcons.PROPERTY_ICON;
            variants.add(PrioritizedLookupElement.withPriority(
                LookupElementBuilder.create(lookupPrefix + memberName)
                    .withTypeText(typeText)
                    .withIcon(icon),
                priority
            ));
        }
    }

    private static void addMemberPropertyVariants(@NotNull List<Object> variants,
                                                  @NotNull String fullPath,
                                                  @Nullable PsiType propType,
                                                  @Nullable Icon icon,
                                                  @NotNull Project project,
                                                  boolean allowExpand,
                                                  @NotNull SqlCompletionSettingsState settings) {
        String typeText = propType != null ? propType.getPresentableText() : "";
        if (allowExpand) {
            IfTestTypeCategory cat = classifyType(propType, project);
            String expr = renderTestExpression(fullPath, cat, settings);
            if (expr != null && !expr.isBlank()) {
                LookupElementBuilder expanded = LookupElementBuilder
                    .create(new TestExprKey(fullPath, expr), fullPath)
                    .withPresentableText(fullPath)
                    .withTailText("  -> " + expr, true)
                    .withTypeText(typeText)
                    .withIcon(icon)
                    .withInsertHandler(createReplaceExpressionInsertHandler(expr));
                variants.add(PrioritizedLookupElement.withPriority(expanded, 30.0));
            }
        }
        variants.add(PrioritizedLookupElement.withPriority(
            LookupElementBuilder.create(fullPath).withTypeText(typeText).withIcon(icon),
            20.0
        ));
    }

    private static @NotNull InsertHandler<LookupElement> createReplaceExpressionInsertHandler(@NotNull String expression) {
        return (context, item) -> {
            Document document = context.getDocument();
            int start = context.getStartOffset();
            int end = context.getTailOffset();
            document.replaceString(start, end, expression);
            context.getEditor().getCaretModel().moveToOffset(start + expression.length());
        };
    }

    public static boolean hasFollowingComparisonOperator(@Nullable String attrValueText, int refEndOffset) {
        if (attrValueText == null || refEndOffset >= attrValueText.length()) {
            return false;
        }
        String tail = attrValueText.substring(refEndOffset);
        if (tail.endsWith("\"") || tail.endsWith("'")) {
            tail = tail.substring(0, tail.length() - 1);
        }
        return FOLLOWING_OPERATOR_PATTERN.matcher(tail).find();
    }

    /**
     * Detects whether the caret sits inside a {@code WHERE} clause, {@code SET} clause, or generic SQL context.
     */
    public static @NotNull SqlClauseContext detectClauseContext(@NotNull XmlTag enclosingTag,
                                                                @NotNull CharSequence fileText,
                                                                int hostOffset) {
        XmlTag cursor = enclosingTag;
        while (cursor != null) {
            String tagName = cursor.getName();
            if ("set".equals(tagName)) {
                return SqlClauseContext.SET_CLAUSE;
            }
            if ("where".equals(tagName)) {
                return SqlClauseContext.WHERE_CLAUSE;
            }
            if ("trim".equals(tagName)) {
                String prefix = cursor.getAttributeValue("prefix");
                if (prefix != null) {
                    String upper = prefix.trim().toUpperCase(Locale.ROOT);
                    if (upper.startsWith("SET")) {
                        return SqlClauseContext.SET_CLAUSE;
                    }
                    if (upper.startsWith("WHERE")) {
                        return SqlClauseContext.WHERE_CLAUSE;
                    }
                }
            }
            if ("select".equals(tagName) || "update".equals(tagName) || "delete".equals(tagName)
                || "insert".equals(tagName) || "sql".equals(tagName) || "mapper".equals(tagName)) {
                break;
            }
            cursor = cursor.getParentTag();
        }

        int end = Math.max(0, Math.min(hostOffset, fileText.length()));
        int start = Math.max(0, end - 400);
        String snippet = fileText.subSequence(start, end).toString();
        snippet = XML_COMMENT_PATTERN.matcher(snippet).replaceAll(" ");
        snippet = XML_TAG_PATTERN.matcher(snippet).replaceAll(" ");

        int lastWhere = findLastMatchEnd(TRAILING_WHERE_PATTERN, snippet);
        int lastSet = findLastMatchEnd(TRAILING_SET_PATTERN, snippet);
        if (lastSet > lastWhere) {
            return SqlClauseContext.SET_CLAUSE;
        }
        if (lastWhere >= 0) {
            return SqlClauseContext.WHERE_CLAUSE;
        }
        return SqlClauseContext.GENERIC;
    }

    /**
     * Converts a camelCase Java parameter path (e.g. {@code query.userName}) into a snake_case SQL column hint
     * ({@code user_name}).
     */
    public static @NotNull String toSnakeCaseColumn(@Nullable String paramExpr) {
        if (paramExpr == null || paramExpr.isBlank()) {
            return "column";
        }
        String raw = paramExpr.trim();
        int dot = raw.lastIndexOf('.');
        String leaf = dot >= 0 ? raw.substring(dot + 1) : raw;
        if (leaf.isEmpty()) {
            return "column";
        }
        StringBuilder sb = new StringBuilder(leaf.length() + 4);
        for (int i = 0; i < leaf.length(); i++) {
            char c = leaf.charAt(i);
            if (Character.isUpperCase(c)) {
                if (i > 0) {
                    char prev = leaf.charAt(i - 1);
                    boolean prevLowerOrDigit = Character.isLowerCase(prev) || Character.isDigit(prev);
                    boolean nextLower = (i + 1 < leaf.length()) && Character.isLowerCase(leaf.charAt(i + 1));
                    if (prevLowerOrDigit || nextLower) {
                        sb.append('_');
                    }
                }
                sb.append(Character.toLowerCase(c));
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    /**
     * Creates an interactive insert handler for a full {@code <if test="...">...</if>} tag snippet.
     */
    public static @NotNull InsertHandler<LookupElement> createFullIfTagInsertHandler(
        @Nullable String paramName,
        @NotNull String testExpr,
        @NotNull SqlClauseContext clauseContext,
        boolean autoContextClause,
        boolean includeForeachInBody,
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

            int lineNum = document.getLineNumber(startOffset);
            int lineStart = document.getLineStartOffset(lineNum);
            String indent = extractLeadingWhitespace(document.getText(new TextRange(lineStart, startOffset)));
            String innerIndent = indent + "    ";

            document.deleteString(startOffset, tailOffset);

            Template template = TemplateManager.getInstance(project).createTemplate("", "");
            template.setToReformat(false);
            if (paramName == null || paramName.isEmpty()) {
                template.addTextSegment("<if test=\"");
                template.addVariable("TEST", new ConstantNode(testExpr.isEmpty() ? "param != null" : testExpr), true);
                template.addTextSegment("\">\n" + innerIndent);
                template.addEndVariable();
                template.addTextSegment("\n" + indent + "</if>");
            } else {
                template.addTextSegment("<if test=\"" + escapeXmlAttr(testExpr) + "\">\n" + innerIndent);
                if (includeForeachInBody) {
                    ForeachCompletionSettingsState foreachSettings = ForeachCompletionSupport.getSettings();
                    String itemName = ForeachCompletionSupport.deriveItemName(
                        paramName, foreachSettings.resolveItemNamingStrategy()
                    );
                    String colHint = toSnakeCaseColumn(stripPluralForColumn(paramName));
                    template.addTextSegment("AND ");
                    template.addVariable("COL", new ConstantNode(colHint), true);
                    template.addTextSegment(" IN\n" + innerIndent
                        + "<foreach collection=\"" + escapeXmlAttr(paramName) + "\" item=\"" + escapeXmlAttr(itemName)
                        + "\" open=\"(\" separator=\",\" close=\")\">#{" + itemName + "}</foreach>");
                    template.addEndVariable();
                } else if (autoContextClause && clauseContext == SqlClauseContext.WHERE_CLAUSE) {
                    String colHint = toSnakeCaseColumn(paramName);
                    template.addTextSegment("AND ");
                    template.addVariable("COL", new ConstantNode(colHint), true);
                    template.addTextSegment(" = #{" + paramName + "}");
                    template.addEndVariable();
                } else if (autoContextClause && clauseContext == SqlClauseContext.SET_CLAUSE) {
                    String colHint = toSnakeCaseColumn(paramName);
                    template.addVariable("COL", new ConstantNode(colHint), true);
                    template.addTextSegment(" = #{" + paramName + "},");
                    template.addEndVariable();
                } else {
                    template.addEndVariable();
                }
                template.addTextSegment("\n" + indent + "</if>");
            }

            editor.getCaretModel().moveToOffset(startOffset);
            TemplateManager.getInstance(project).startTemplate(editor, template);
        };
    }

    private static @NotNull String stripPluralForColumn(@NotNull String paramName) {
        String raw = paramName;
        int dot = raw.lastIndexOf('.');
        String leaf = dot >= 0 ? raw.substring(dot + 1) : raw;
        for (String suffix : List.of("List", "Set", "Array", "Collection")) {
            if (leaf.length() > suffix.length() && leaf.endsWith(suffix)) {
                leaf = leaf.substring(0, leaf.length() - suffix.length());
                break;
            }
        }
        if (leaf.length() > 3 && leaf.endsWith("ies")) {
            return leaf.substring(0, leaf.length() - 3) + "y";
        }
        if (leaf.length() > 2 && leaf.endsWith("s") && !leaf.endsWith("ss")) {
            return leaf.substring(0, leaf.length() - 1);
        }
        return leaf;
    }

    private static int findLastMatchEnd(@NotNull Pattern pattern, @NotNull String text) {
        var m = pattern.matcher(text);
        int last = -1;
        while (m.find()) {
            last = m.end();
        }
        return last;
    }

    private static @Nullable String extractGetterPropertyName(@NotNull String methodName) {
        if (methodName.startsWith("get") && methodName.length() > 3) {
            return Introspector.decapitalize(methodName.substring(3));
        }
        if (methodName.startsWith("is") && methodName.length() > 2) {
            return Introspector.decapitalize(methodName.substring(2));
        }
        return null;
    }

    private static boolean isStandardLibraryClass(@NotNull PsiClass psiClass) {
        String fqn = psiClass.getQualifiedName();
        return fqn != null && (fqn.startsWith("java.lang.") || fqn.startsWith("java.time.")
            || fqn.startsWith("java.math.") || fqn.equals("java.util.Date") || fqn.equals("java.sql.Date")
            || fqn.equals("java.sql.Timestamp"));
    }

    private static boolean isObjectClassMember(@Nullable PsiClass containingClass) {
        return containingClass != null && "java.lang.Object".equals(containingClass.getQualifiedName());
    }

    private static boolean isFilteredObjectMethod(@NotNull String name) {
        return "wait".equals(name) || "notify".equals(name) || "notifyAll".equals(name)
            || "getClass".equals(name) || "clone".equals(name) || "finalize".equals(name);
    }

    private static void putCandidate(@NotNull Map<String, ParamCandidate> map, @NotNull ParamCandidate candidate) {
        ParamCandidate existing = map.get(candidate.name());
        if (existing == null || candidate.basePriority() > existing.basePriority()) {
            map.put(candidate.name(), candidate);
        }
    }

    private static @NotNull String stripGenerics(@Nullable String typeText) {
        if (typeText == null) {
            return "";
        }
        int idx = typeText.indexOf('<');
        return (idx >= 0 ? typeText.substring(0, idx) : typeText).trim();
    }

    private static @NotNull String extractLeadingWhitespace(@NotNull String text) {
        int i = 0;
        while (i < text.length() && (text.charAt(i) == ' ' || text.charAt(i) == '\t')) {
            i++;
        }
        return text.substring(0, i);
    }

    private static @NotNull String escapeXmlAttr(@NotNull String value) {
        return value.replace("&", "&amp;")
            .replace("\"", "&quot;")
            .replace("<", "&lt;")
            .replace(">", "&gt;");
    }

    private static final class TestExprKey {
        private final String paramName;
        private final String expression;

        private TestExprKey(String paramName, String expression) {
            this.paramName = paramName;
            this.expression = expression;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof TestExprKey that)) return false;
            return Objects.equals(paramName, that.paramName) && Objects.equals(expression, that.expression);
        }

        @Override
        public int hashCode() {
            return Objects.hash(paramName, expression);
        }
    }
}
