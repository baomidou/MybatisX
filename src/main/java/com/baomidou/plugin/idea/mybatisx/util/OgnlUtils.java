package com.baomidou.plugin.idea.mybatisx.util;

import com.baomidou.plugin.idea.mybatisx.annotation.Annotation;
import com.baomidou.plugin.idea.mybatisx.dom.model.IdDomElement;
import com.baomidou.plugin.idea.mybatisx.dom.model.Mapper;
import com.baomidou.plugin.idea.mybatisx.dom.model.Sql;
import com.baomidou.plugin.idea.mybatisx.injection.MapperAnnotationInjector;
import com.baomidou.plugin.idea.mybatisx.model.MapperNamespace;
import com.intellij.codeInsight.AnnotationUtil;
import com.intellij.lang.injection.InjectedLanguageManager;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiAnnotationMemberValue;
import com.intellij.psi.PsiArrayType;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiClassType;
import com.intellij.psi.PsiConstantEvaluationHelper;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiLanguageInjectionHost;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.PsiParameterList;
import com.intellij.psi.PsiSubstitutor;
import com.intellij.psi.PsiType;
import com.intellij.psi.PsiTypes;
import com.intellij.psi.PsiVariable;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.util.TypeConversionUtil;
import com.intellij.psi.xml.XmlAttribute;
import com.intellij.psi.xml.XmlAttributeValue;
import com.intellij.psi.xml.XmlElement;
import com.intellij.psi.xml.XmlTag;
import com.intellij.util.xml.DomUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Utility for analyzing OGNL expressions in Mybatis XML.
 */
public class OgnlUtils {

    /**
     * Resolves an OGNL list/map property like "size", "isEmpty", "keys", etc.
     */
    @Nullable
    public static PsiElement resolveOgnlSpecialProperty(@Nullable PsiType type, String name, Project project) {
        if (type == null || name == null || name.isEmpty() || DumbService.isDumb(project)) {
            return null;
        }

        if ("size".equals(name) || "isEmpty".equals(name)) {
            PsiClass col = JavaPsiFacade.getInstance(project).findClass("java.util.Collection", GlobalSearchScope.allScope(project));
            PsiClass map = JavaPsiFacade.getInstance(project).findClass("java.util.Map", GlobalSearchScope.allScope(project));
            boolean isCol = col != null && (type instanceof PsiArrayType || isInheritor(type, col));
            boolean isMap = isInheritor(type, map);

            if (isCol || isMap) {
                return resolveMethodInType(type, "size".equals(name) ? "size" : "isEmpty", project);
            }
        }
        if ("keys".equals(name) || "values".equals(name) || "entrySet".equals(name)) {
            PsiClass map = JavaPsiFacade.getInstance(project).findClass("java.util.Map", GlobalSearchScope.allScope(project));
            if (isInheritor(type, map)) {
                return resolveMethodInType(type, name, project);
            }
        }
        return null;
    }

    private static boolean isInheritor(@NotNull PsiType type, PsiClass clazz) {
        if (clazz == null) {
            return false;
        }
        if (type instanceof PsiClassType classType) {
            PsiClass resolve = classType.resolve();
            if (resolve != null) {
                return resolve.isInheritor(clazz, true);
            }
        }
        return false;
    }

    /**
     * Resolves a path expression starting from a given method context.
     *
     * @param contextElement The XML element context (to find the mapper method).
     * @param expression     The expression path (e.g. "user.name").
     * @return The resolved PsiElement (Field or Method), or null if not found.
     */
    @Nullable
    public static PsiElement resolveExpression(@NotNull PsiElement contextElement, @NotNull String expression) {
        if (DumbService.isDumb(contextElement.getProject())) {
            return null;
        }
        String[] parts = expression.split("\\.");
        if (parts.length == 0) return null;
        String rootName = stripBrackets(parts[0]);
        boolean rootIndexed = hasBrackets(parts[0]);
        if (rootName.isEmpty()) return null;

        PsiElement scopedVar = resolveBindVariable(contextElement, rootName);
        if (scopedVar == null) {
            scopedVar = resolveForeachVariable(contextElement, rootName);
        }
        if (scopedVar != null) {
            return resolveRemainingParts(scopedVar, rootIndexed, parts, 1, contextElement.getProject());
        }

        List<PsiMethod> psiMethods = findCandidatePsiMethods(contextElement);
        for (PsiMethod psiMethod : psiMethods) {
            PsiElement target = resolveTarget(psiMethod, expression, contextElement.getProject());
            if (target != null) {
                return target;
            }
        }
        return null;
    }

    @NotNull
    private static PsiElement resolveXmlScopeContext(@NotNull PsiElement context) {
        if (context instanceof XmlElement) {
            return context;
        }
        PsiLanguageInjectionHost host = InjectedLanguageManager.getInstance(context.getProject()).getInjectionHost(context);
        return host instanceof XmlElement ? host : context;
    }

    /**
     * Collects {@code <bind>} tags visible at the given PSI context, ordered from nearest/latest to outermost.
     */
    @NotNull
    public static List<XmlTag> findVisibleBindTags(@NotNull PsiElement context) {
        List<XmlTag> result = new ArrayList<>();
        PsiElement xmlContext = resolveXmlScopeContext(context);
        int contextOffset = xmlContext.getTextOffset();
        PsiElement current = xmlContext;
        while (current != null) {
            if (current instanceof XmlTag tag) {
                if ("mapper".equals(tag.getName())) {
                    break;
                }
                XmlTag[] subTags = tag.getSubTags();
                for (int i = subTags.length - 1; i >= 0; i--) {
                    XmlTag subTag = subTags[i];
                    if ("bind".equals(subTag.getName()) && subTag.getTextRange().getEndOffset() <= contextOffset) {
                        result.add(subTag);
                    } else if ("include".equals(subTag.getName()) && subTag.getTextRange().getEndOffset() <= contextOffset) {
                        collectBindTagsFromIncludedSql(subTag, result, new HashSet<>());
                    }
                }
            }
            current = current.getParent();
        }
        return result;
    }

    private static void collectBindTagsFromIncludedSql(@NotNull XmlTag includeTag,
                                                       @NotNull List<XmlTag> result,
                                                       @NotNull Set<String> visitedSqlKeys) {
        String refid = includeTag.getAttributeValue("refid");
        if (refid == null || refid.isBlank()) {
            return;
        }
        XmlTag sqlTag = resolveIncludedSqlTag(includeTag, refid.trim(), visitedSqlKeys);
        if (sqlTag == null) {
            return;
        }
        XmlTag[] subTags = sqlTag.getSubTags();
        for (int i = subTags.length - 1; i >= 0; i--) {
            XmlTag subTag = subTags[i];
            if ("bind".equals(subTag.getName())) {
                result.add(subTag);
            } else if ("include".equals(subTag.getName())) {
                collectBindTagsFromIncludedSql(subTag, result, visitedSqlKeys);
            }
        }
    }

    public static @Nullable XmlTag resolveIncludedSqlTag(@NotNull XmlTag contextTag,
                                                         @NotNull String refid,
                                                         @NotNull Set<String> visitedSqlKeys) {
        Mapper currentMapper = DomUtil.findDomElement(contextTag, Mapper.class);
        if (currentMapper != null && !refid.contains(".")) {
            for (Sql sql : currentMapper.getSqls()) {
                if (refid.equals(MapperUtils.getId(sql))) {
                    String key = MapperUtils.getNamespace(currentMapper).getCanonicalName() + "#" + refid;
                    return visitedSqlKeys.add(key) ? sql.getXmlTag() : null;
                }
            }
        }
        for (Mapper mapper : MapperUtils.findMappers(contextTag.getProject())) {
            MapperNamespace ns = MapperUtils.getNamespace(mapper);
            boolean sameMapper = mapper.equals(currentMapper);
            for (Sql sql : mapper.getSqls()) {
                String sqlId = MapperUtils.getId(sql);
                if (sqlId == null) {
                    continue;
                }
                if ((sameMapper && refid.equals(sqlId))
                    || refid.equals(ns.getCanonicalName() + "." + sqlId)
                    || refid.equals(ns.getJvmName() + "." + sqlId)) {
                    String key = ns.getCanonicalName() + "#" + sqlId;
                    return visitedSqlKeys.add(key) ? sql.getXmlTag() : null;
                }
            }
        }
        return null;
    }

    @Nullable
    public static PsiElement resolveBindVariable(@NotNull PsiElement context, @NotNull String name) {
        for (XmlTag bindTag : findVisibleBindTags(context)) {
            if (name.equals(bindTag.getAttributeValue("name"))) {
                XmlAttribute nameAttr = bindTag.getAttribute("name");
                if (nameAttr != null) {
                    return nameAttr.getValueElement();
                }
            }
        }
        return null;
    }

    private static final ThreadLocal<Set<XmlAttributeValue>> RESOLVING_VAR_TYPES = new ThreadLocal<>();

    /**
     * Collects enclosing {@code <foreach>} tags visible at the given PSI context, ordered from innermost to outermost.
     * Excludes the {@code <foreach>} tag whose attribute contains {@code context}, since its {@code item}/{@code index}
     * variables are only visible inside the tag body.
     */
    @NotNull
    public static List<XmlTag> findVisibleForeachTags(@NotNull PsiElement context) {
        List<XmlTag> result = new ArrayList<>();
        PsiElement xmlContext = resolveXmlScopeContext(context);
        XmlAttribute enclosingAttr = PsiTreeUtil.getParentOfType(xmlContext, XmlAttribute.class, false);
        XmlTag skipTag = enclosingAttr != null ? enclosingAttr.getParent() : null;
        PsiElement current = xmlContext;
        while (current != null) {
            if (current instanceof XmlTag tag) {
                if ("mapper".equals(tag.getName())) {
                    break;
                }
                if ("foreach".equals(tag.getName()) && tag != skipTag) {
                    result.add(tag);
                }
            }
            current = current.getParent();
        }
        return result;
    }

    @Nullable
    public static PsiElement resolveForeachVariable(@NotNull PsiElement context, @NotNull String name) {
        for (XmlTag tag : findVisibleForeachTags(context)) {
            String item = tag.getAttributeValue("item");
            if (name.equals(item)) {
                XmlAttribute itemAttr = tag.getAttribute("item");
                if (itemAttr != null) return itemAttr.getValueElement();
            }
            String index = tag.getAttributeValue("index");
            if (name.equals(index)) {
                XmlAttribute indexAttr = tag.getAttribute("index");
                if (indexAttr != null) return indexAttr.getValueElement();
            }
        }
        return null;
    }

    @Nullable
    public static PsiMethod getPsiMethod(@NotNull PsiElement contextElement) {
        List<PsiMethod> methods = findCandidatePsiMethods(contextElement);
        return methods.isEmpty() ? null : methods.get(0);
    }

    @NotNull
    public static List<PsiMethod> findCandidatePsiMethods(@NotNull PsiElement contextElement) {
        if (DumbService.isDumb(contextElement.getProject())) {
            return Collections.emptyList();
        }
        PsiMethod annotationMethod = findAnnotationMethod(contextElement);
        if (annotationMethod != null) {
            return Collections.singletonList(annotationMethod);
        }
        IdDomElement domElement = DomUtil.findDomElement(contextElement, IdDomElement.class);
        if (domElement == null) {
            PsiLanguageInjectionHost host = InjectedLanguageManager.getInstance(contextElement.getProject()).getInjectionHost(contextElement);
            if (host != null) {
                domElement = DomUtil.findDomElement(host, IdDomElement.class);
            }
        }
        if (domElement == null) {
            return Collections.emptyList();
        }
        Object idValue = domElement.getId().getValue();
        if (idValue instanceof PsiMethod) {
            return Collections.singletonList((PsiMethod) idValue);
        }
        if (domElement instanceof Sql sql) {
            return findMethodsIncludingSql(sql, contextElement.getProject());
        }
        return Collections.emptyList();
    }

    /**
     * Resolves the enclosing Mapper {@link PsiMethod} when {@code contextElement} resides inside
     * an injected XML or nested SQL fragment on a MyBatis statement annotation.
     */
    @Nullable
    public static PsiMethod findAnnotationMethod(@NotNull PsiElement contextElement) {
        InjectedLanguageManager manager = InjectedLanguageManager.getInstance(contextElement.getProject());
        PsiElement current = contextElement;
        for (int depth = 0; depth < 3; depth++) {
            PsiLanguageInjectionHost host = manager.getInjectionHost(current);
            if (host == null) {
                return null;
            }
            PsiAnnotation annotation = PsiTreeUtil.getParentOfType(host, PsiAnnotation.class);
            if (MapperAnnotationInjector.isStatementAnnotation(annotation)) {
                return PsiTreeUtil.getParentOfType(annotation, PsiMethod.class);
            }
            current = host;
        }
        return null;
    }

    @NotNull
    public static List<PsiMethod> findMethodsIncludingSql(@NotNull Sql sql, @NotNull Project project) {
        String sqlId = MapperUtils.getId(sql);
        if (sqlId == null || sqlId.isEmpty()) {
            return Collections.emptyList();
        }
        Mapper mapper = MapperUtils.getMapper(sql);
        MapperNamespace namespace = mapper != null ? MapperUtils.getNamespace(mapper) : null;

        Set<String> targetIds = new HashSet<>();
        targetIds.add(sqlId);
        if (namespace != null && !namespace.isEmpty()) {
            targetIds.add(namespace.getCanonicalName() + "." + sqlId);
            targetIds.add(namespace.getJvmName() + "." + sqlId);
        }

        // Handle transitive includes between <sql> tags in the current mapper
        if (mapper != null) {
            boolean added;
            do {
                added = false;
                for (Sql otherSql : mapper.getSqls()) {
                    if (otherSql.equals(sql)) continue;
                    String otherId = MapperUtils.getId(otherSql);
                    if (otherId != null && !targetIds.contains(otherId)) {
                        XmlTag xmlTag = otherSql.getXmlTag();
                        if (xmlTag != null && includesAny(xmlTag, targetIds)) {
                            targetIds.add(otherId);
                            if (namespace != null && !namespace.isEmpty()) {
                                targetIds.add(namespace.getCanonicalName() + "." + otherId);
                                targetIds.add(namespace.getJvmName() + "." + otherId);
                            }
                            added = true;
                        }
                    }
                }
            } while (added);
        }

        List<PsiMethod> candidateMethods = new ArrayList<>();
        Set<PsiMethod> visitedMethods = new HashSet<>();

        // 1. Search in current mapper
        if (mapper != null) {
            for (IdDomElement daoElement : mapper.getDaoElements()) {
                XmlTag daoTag = daoElement.getXmlTag();
                if (daoTag != null && includesAny(daoTag, targetIds)) {
                    Object value = daoElement.getId().getValue();
                    if (value instanceof PsiMethod psiMethod) {
                        if (visitedMethods.add(psiMethod)) {
                            candidateMethods.add(psiMethod);
                        }
                    }
                }
            }
        }

        // 2. If none found in current mapper, search across all mappers in project
        if (candidateMethods.isEmpty()) {
            for (Mapper otherMapper : MapperUtils.findMappers(project)) {
                if (otherMapper.equals(mapper)) continue;
                for (IdDomElement daoElement : otherMapper.getDaoElements()) {
                    XmlTag daoTag = daoElement.getXmlTag();
                    if (daoTag != null && includesAny(daoTag, targetIds)) {
                        Object value = daoElement.getId().getValue();
                        if (value instanceof PsiMethod psiMethod) {
                            if (visitedMethods.add(psiMethod)) {
                                candidateMethods.add(psiMethod);
                            }
                        }
                    }
                }
            }
        }

        return candidateMethods;
    }

    private static boolean includesAny(@NotNull XmlTag rootTag, @NotNull Set<String> targetIds) {
        for (XmlTag child : rootTag.getSubTags()) {
            if ("include".equals(child.getName())) {
                String refid = child.getAttributeValue("refid");
                if (refid != null && targetIds.contains(refid)) {
                    return true;
                }
            }
            if (includesAny(child, targetIds)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Collects all {@code <include refid="..."/>} tags referencing the given {@code <sql>} fragment
     * (including transitive includes within the same mapper).
     */
    @NotNull
    public static List<XmlTag> findIncludeTagsReferencingSql(@NotNull Sql sql, @NotNull Project project) {
        String sqlId = MapperUtils.getId(sql);
        if (sqlId == null || sqlId.isEmpty() || DumbService.isDumb(project)) {
            return Collections.emptyList();
        }
        Mapper mapper = MapperUtils.getMapper(sql);
        MapperNamespace namespace = mapper != null ? MapperUtils.getNamespace(mapper) : null;

        Set<String> targetIds = new HashSet<>();
        targetIds.add(sqlId);
        if (namespace != null && !namespace.isEmpty()) {
            targetIds.add(namespace.getCanonicalName() + "." + sqlId);
            targetIds.add(namespace.getJvmName() + "." + sqlId);
        }

        if (mapper != null) {
            boolean added;
            do {
                added = false;
                for (Sql otherSql : mapper.getSqls()) {
                    if (otherSql.equals(sql)) continue;
                    String otherId = MapperUtils.getId(otherSql);
                    if (otherId != null && !targetIds.contains(otherId)) {
                        XmlTag xmlTag = otherSql.getXmlTag();
                        if (xmlTag != null && includesAny(xmlTag, targetIds)) {
                            targetIds.add(otherId);
                            if (namespace != null && !namespace.isEmpty()) {
                                targetIds.add(namespace.getCanonicalName() + "." + otherId);
                                targetIds.add(namespace.getJvmName() + "." + otherId);
                            }
                            added = true;
                        }
                    }
                }
            } while (added);
        }

        List<XmlTag> includeTags = new ArrayList<>();
        if (mapper != null) {
            for (IdDomElement daoElement : mapper.getDaoElements()) {
                XmlTag daoTag = daoElement.getXmlTag();
                if (daoTag != null) {
                    collectMatchingIncludeTags(daoTag, targetIds, includeTags);
                }
            }
        }
        if (includeTags.isEmpty()) {
            for (Mapper otherMapper : MapperUtils.findMappers(project)) {
                if (otherMapper.equals(mapper)) continue;
                for (IdDomElement daoElement : otherMapper.getDaoElements()) {
                    XmlTag daoTag = daoElement.getXmlTag();
                    if (daoTag != null) {
                        collectMatchingIncludeTags(daoTag, targetIds, includeTags);
                    }
                }
            }
        }
        return includeTags;
    }

    private static void collectMatchingIncludeTags(@NotNull XmlTag rootTag,
                                                   @NotNull Set<String> targetIds,
                                                   @NotNull List<XmlTag> out) {
        for (XmlTag child : rootTag.getSubTags()) {
            if ("include".equals(child.getName())) {
                String refid = child.getAttributeValue("refid");
                if (refid != null && targetIds.contains(refid)) {
                    out.add(child);
                }
            }
            collectMatchingIncludeTags(child, targetIds, out);
        }
    }

    /**
     * 判断给定的方法是否定义了指定名称的参数或属性根对象。
     * 当处于公共 <sql> 时，可据此判断当前表达式是否针对该方法，
     * 从而决定是否应当作为硬引用（校验其字段是否存在）。
     */
    public static boolean hasRootParam(PsiMethod psiMethod, String rootParamName, Project project) {
        if (psiMethod == null || rootParamName == null || rootParamName.isEmpty()) return false;
        PsiParameterList parameterList = psiMethod.getParameterList();
        PsiConstantEvaluationHelper constantEvaluationHelper = JavaPsiFacade.getInstance(project).getConstantEvaluationHelper();
        int parametersCount = parameterList.getParametersCount();

        for (PsiParameter psiParameter : parameterList.getParameters()) {
            PsiAnnotation annotation = psiParameter.getAnnotation(Annotation.PARAM.getQualifiedName());
            String definedName = null;
            boolean isAnnotated = false;

            if (annotation != null) {
                definedName = extractParamValue(annotation, constantEvaluationHelper);
                isAnnotated = true;
            }
            if (definedName == null) definedName = psiParameter.getName();

            if (isAnnotated && Objects.equals(definedName, rootParamName)) {
                return true;
            } else if (!isAnnotated) {
                if (Objects.equals(definedName, rootParamName)) {
                    return true;
                } else if (parametersCount == 1) {
                    PsiElement field = resolveFieldInType(psiParameter.getType(), rootParamName, project);
                    if (field == null) {
                        field = resolveMethodInType(psiParameter.getType(), rootParamName, project);
                    }
                    if (field != null) return true;
                }
            }
        }
        return false;
    }

    @Nullable
    public static String extractParamValue(@NotNull PsiAnnotation annotation,
                                           @NotNull PsiConstantEvaluationHelper constantEvaluationHelper) {
        String value = AnnotationUtil.getStringAttributeValue(annotation, "value");
        if (value != null) {
            return value;
        }
        PsiAnnotationMemberValue attrValue = annotation.findAttributeValue("value");
        if (attrValue == null) {
            return null;
        }
        Object computed = constantEvaluationHelper.computeConstantExpression(attrValue);
        if (computed != null) {
            return computed.toString();
        }
        String raw = attrValue.getText();
        if (raw != null && raw.length() >= 2 && raw.startsWith("\"") && raw.endsWith("\"")) {
            return raw.substring(1, raw.length() - 1);
        }
        return null;
    }

    /**
     * Checks whether a parameter is a MyBatis special framework parameter
     * ({@code RowBounds} or {@code ResultHandler}) that is excluded from SQL parameter indexing.
     */
    public static boolean isSpecialMybatisParameter(@NotNull PsiParameter parameter) {
        PsiType type = parameter.getType();
        Project project = parameter.getProject();
        return isTypeOrInheritor(type, "org.apache.ibatis.session.RowBounds", project)
            || isTypeOrInheritor(type, "org.apache.ibatis.session.ResultHandler", project);
    }

    /**
     * Returns method parameters excluding MyBatis special parameters ({@code RowBounds}, {@code ResultHandler}).
     */
    @NotNull
    public static List<PsiParameter> getRealParameters(@NotNull PsiMethod psiMethod) {
        PsiParameter[] all = psiMethod.getParameterList().getParameters();
        if (all.length == 0) {
            return Collections.emptyList();
        }
        List<PsiParameter> result = new ArrayList<>(all.length);
        for (PsiParameter param : all) {
            if (!isSpecialMybatisParameter(param)) {
                result.add(param);
            }
        }
        return result;
    }

    public static boolean isTypeOrInheritor(@Nullable PsiType type, @NotNull String targetFqn, @NotNull Project project) {
        if (!(type instanceof PsiClassType classType)) {
            return false;
        }
        if (DumbService.isDumb(project)) {
            String canonical = type.getCanonicalText();
            int genericIdx = canonical.indexOf('<');
            String raw = genericIdx >= 0 ? canonical.substring(0, genericIdx) : canonical;
            return targetFqn.equals(raw);
        }
        PsiClass psiClass = classType.resolve();
        if (psiClass == null) {
            return false;
        }
        if (targetFqn.equals(psiClass.getQualifiedName())) {
            return true;
        }
        PsiClass targetClass = JavaPsiFacade.getInstance(project).findClass(targetFqn, GlobalSearchScope.allScope(project));
        return targetClass != null && (psiClass.isEquivalentTo(targetClass) || psiClass.isInheritor(targetClass, true));
    }

    @Nullable
    public static PsiElement resolveTarget(PsiMethod psiMethod, String targetPath, Project project) {
        List<PsiParameter> realParams = getRealParameters(psiMethod);
        PsiConstantEvaluationHelper constantEvaluationHelper = JavaPsiFacade.getInstance(project).getConstantEvaluationHelper();
        int parametersCount = realParams.size();

        String[] parts = targetPath.split("\\.");
        if (parts.length == 0) return null;
        String rootSegment = parts[0];
        String rootParamName = stripBrackets(rootSegment);
        boolean rootIndexed = hasBrackets(rootSegment);
        if (rootParamName.isEmpty()) return null;

        for (int idx = 0; idx < parametersCount; idx++) {
            PsiParameter psiParameter = realParams.get(idx);
            PsiAnnotation annotation = psiParameter.getAnnotation(Annotation.PARAM.getQualifiedName());
            String definedName = null;
            boolean isAnnotated = false;

            if (annotation != null) {
                definedName = extractParamValue(annotation, constantEvaluationHelper);
                isAnnotated = true;
            }
            if (definedName == null) definedName = psiParameter.getName();

            boolean match = false;
            String paramAlias = "param" + (idx + 1);
            String argAlias = "arg" + idx;
            // Check for match
            if (isAnnotated && (Objects.equals(definedName, rootParamName) || paramAlias.equals(rootParamName))) {
                match = true;
            } else if (!isAnnotated) {
                if (Objects.equals(definedName, rootParamName)
                    || paramAlias.equals(rootParamName)
                    || argAlias.equals(rootParamName)) {
                    match = true;
                } else if (parametersCount == 1) {
                    PsiType singleType = psiParameter.getType();
                    if ("_parameter".equals(rootParamName)
                        || ("list".equals(rootParamName) && isTypeOrInheritor(singleType, "java.util.List", project))
                        || ("collection".equals(rootParamName)
                            && (isTypeOrInheritor(singleType, "java.util.Collection", project)
                                || isTypeOrInheritor(singleType, "java.lang.Iterable", project)))
                        || ("array".equals(rootParamName) && singleType instanceof PsiArrayType)) {
                        match = true;
                    } else {
                        // Fallback Single Param
                        PsiElement field = resolveFieldInType(singleType, rootParamName, project);
                        if (field == null) {
                            field = resolveMethodInType(singleType, rootParamName, project);
                        }

                        if (field != null) {
                            PsiElement resolved = resolveRemainingParts(field, rootIndexed, parts, 1, project);
                            if (resolved != null) return resolved;
                        }
                    }
                }
            }

            if (match) {
                PsiElement resolved = resolveRemainingParts(psiParameter, rootIndexed, parts, 1, project);
                if (resolved != null) return resolved;
            }
        }
        return null;
    }

    @Nullable
    private static PsiElement resolveRemainingParts(@NotNull PsiElement startElement,
                                                    boolean startIndexed,
                                                    @NotNull String[] parts,
                                                    int startIndex,
                                                    @NotNull Project project) {
        PsiElement current = startElement;
        PsiType currentType = getType(current);
        if (startIndexed) {
            currentType = extractComponentType(currentType, project);
        }
        for (int i = startIndex; i < parts.length; i++) {
            String rawPart = parts[i];
            String partName = stripBrackets(rawPart);
            boolean partIndexed = hasBrackets(rawPart);
            if (partName.isEmpty()) {
                return null;
            }
            if ("length".equals(partName) && currentType instanceof PsiArrayType) {
                currentType = PsiTypes.intType();
                continue;
            }
            current = resolveMemberInType(currentType, partName, project);
            if (current == null) {
                return null;
            }
            currentType = getType(current);
            if (partIndexed) {
                currentType = extractComponentType(currentType, project);
            }
        }
        return current;
    }

    private static boolean hasBrackets(@NotNull String segment) {
        int open = segment.indexOf('[');
        int close = segment.lastIndexOf(']');
        return open >= 0 && close > open;
    }

    @NotNull
    private static String stripBrackets(@NotNull String segment) {
        int open = segment.indexOf('[');
        return open >= 0 ? segment.substring(0, open) : segment;
    }

    @Nullable
    public static PsiType getType(PsiElement element) {
        if (element instanceof PsiVariable) return ((PsiVariable) element).getType();
        if (element instanceof PsiMethod) return ((PsiMethod) element).getReturnType();
        if (element instanceof XmlAttributeValue) {
            return getXmlAttributeVariableType((XmlAttributeValue) element);
        }
        return null;
    }

    @Nullable
    private static PsiType getXmlAttributeVariableType(@NotNull XmlAttributeValue attributeValue) {
        PsiElement parent = attributeValue.getParent();
        if (!(parent instanceof XmlAttribute attribute)) return null;
        XmlTag tag = attribute.getParent();
        if (tag == null) return null;

        Set<XmlAttributeValue> resolving = RESOLVING_VAR_TYPES.get();
        boolean owner = resolving == null;
        if (owner) {
            resolving = new HashSet<>();
            RESOLVING_VAR_TYPES.set(resolving);
        }
        if (!resolving.add(attributeValue)) {
            return null;
        }
        try {
            if ("foreach".equals(tag.getName())) {
                return getForeachVariableType(attributeValue, tag, attribute.getName());
            }
            if ("bind".equals(tag.getName()) && "name".equals(attribute.getName())) {
                return getBindVariableType(attributeValue, tag);
            }
            return null;
        } finally {
            resolving.remove(attributeValue);
            if (owner) {
                RESOLVING_VAR_TYPES.remove();
            }
        }
    }

    @Nullable
    private static PsiType getBindVariableType(@NotNull XmlAttributeValue attributeValue, @NotNull XmlTag bindTag) {
        String valueExpr = bindTag.getAttributeValue("value");
        if (valueExpr == null) return null;
        String trimmed = valueExpr.trim();
        if (trimmed.isEmpty()) return null;

        if (containsStringLiteral(trimmed)) {
            return JavaPsiFacade.getElementFactory(attributeValue.getProject())
                .createTypeByFQClassName("java.lang.String", attributeValue.getResolveScope());
        }
        if ("true".equals(trimmed) || "false".equals(trimmed)) {
            return PsiTypes.booleanType().getBoxedType(attributeValue.getManager(), attributeValue.getResolveScope());
        }
        PsiElement resolved = resolveExpression(attributeValue, trimmed);
        return resolved != null ? getType(resolved) : null;
    }

    private static boolean containsStringLiteral(@NotNull String expr) {
        for (int i = 0; i < expr.length(); i++) {
            if (skipStringLiteral(expr, i, expr.length()) != -1) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    private static PsiType getForeachVariableType(@NotNull XmlAttributeValue attributeValue,
                                                  @NotNull XmlTag tag,
                                                  @NotNull String attrName) {
        if ("index".equals(attrName)) {
            String collectionExpr = tag.getAttributeValue("collection");
            if (collectionExpr != null) {
                PsiElement resolvedCollection = resolveExpression(attributeValue, collectionExpr);
                if (resolvedCollection != null) {
                    PsiType collectionType = getType(resolvedCollection);
                    if (isTypeOrInheritor(collectionType, "java.util.Map", attributeValue.getProject())) {
                        return extractMapKeyType(collectionType, attributeValue.getProject());
                    }
                }
            }
            return PsiTypes.intType().getBoxedType(attributeValue.getManager(), attributeValue.getResolveScope());
        }

        if ("item".equals(attrName)) {
            String collectionExpr = tag.getAttributeValue("collection");
            if (collectionExpr != null) {
                PsiElement resolvedCollection = resolveExpression(attributeValue, collectionExpr);
                if (resolvedCollection != null) {
                    PsiType collectionType = getType(resolvedCollection);
                    return extractComponentType(collectionType, attributeValue.getProject());
                }
            }
        }
        return null;
    }

    @Nullable
    public static PsiType extractMapKeyType(@Nullable PsiType type, @NotNull Project project) {
        if (DumbService.isDumb(project)) {
            return null;
        }
        if (type instanceof PsiClassType classType) {
            PsiClassType.ClassResolveResult result = classType.resolveGenerics();
            PsiClass psiClass = result.getElement();
            if (psiClass != null) {
                PsiClass mapClass = JavaPsiFacade.getInstance(project)
                    .findClass("java.util.Map", GlobalSearchScope.allScope(project));
                if (mapClass != null
                    && mapClass.getTypeParameters().length >= 1
                    && (psiClass.isEquivalentTo(mapClass) || psiClass.isInheritor(mapClass, true))) {
                    PsiSubstitutor substitutor = TypeConversionUtil.getSuperClassSubstitutor(mapClass, psiClass, result.getSubstitutor());
                    return substitutor.substitute(mapClass.getTypeParameters()[0]);
                }
            }
        }
        return null;
    }

    @Nullable
    public static PsiType extractComponentType(@Nullable PsiType type, @NotNull Project project) {
        if (DumbService.isDumb(project)) {
            return null;
        }
        if (type instanceof PsiArrayType) {
            return ((PsiArrayType) type).getComponentType();
        }
        if (type instanceof PsiClassType classType) {
            PsiClassType.ClassResolveResult result = classType.resolveGenerics();
            PsiClass psiClass = result.getElement();
            if (psiClass != null) {
                JavaPsiFacade facade = JavaPsiFacade.getInstance(project);
                GlobalSearchScope scope = GlobalSearchScope.allScope(project);

                // Handle Collection
                PsiClass collectionClass = facade.findClass("java.util.Collection", scope);
                if (collectionClass != null
                    && collectionClass.getTypeParameters().length >= 1
                    && (psiClass.isEquivalentTo(collectionClass) || psiClass.isInheritor(collectionClass, true))) {
                    PsiSubstitutor substitutor = TypeConversionUtil.getSuperClassSubstitutor(collectionClass, psiClass, result.getSubstitutor());
                    PsiType substituted = substitutor.substitute(collectionClass.getTypeParameters()[0]);
                    if (substituted != null) return substituted;
                }

                // Handle Iterable
                PsiClass iterableClass = facade.findClass("java.lang.Iterable", scope);
                if (iterableClass != null
                    && iterableClass.getTypeParameters().length >= 1
                    && (psiClass.isEquivalentTo(iterableClass) || psiClass.isInheritor(iterableClass, true))) {
                    PsiSubstitutor substitutor = TypeConversionUtil.getSuperClassSubstitutor(iterableClass, psiClass, result.getSubstitutor());
                    PsiType substituted = substitutor.substitute(iterableClass.getTypeParameters()[0]);
                    if (substituted != null) return substituted;
                }

                // Handle Map (item is value)
                PsiClass mapClass = facade.findClass("java.util.Map", scope);
                if (mapClass != null
                    && mapClass.getTypeParameters().length >= 2
                    && (psiClass.isEquivalentTo(mapClass) || psiClass.isInheritor(mapClass, true))) {
                    PsiSubstitutor substitutor = TypeConversionUtil.getSuperClassSubstitutor(mapClass, psiClass, result.getSubstitutor());
                    return substitutor.substitute(mapClass.getTypeParameters()[1]);
                }
            }
        }
        return null;
    }

    @Nullable
    public static PsiElement resolveMemberInType(PsiType type, String name, Project project) {
        if (type == null) return null;
        PsiElement member = resolveFieldInType(type, name, project);
        if (member == null) {
            member = resolveMethodInType(type, name, project);
        }
        if (member == null) {
            member = resolveOgnlSpecialProperty(type, name, project);
        }
        return member;
    }

    @Nullable
    public static PsiElement resolveFieldInType(PsiType type, String fieldName, Project project) {
        PsiClass psiClass = resolveClass(type);
        if (psiClass != null) {
            for (PsiField field : psiClass.getAllFields()) {
                if (Objects.equals(field.getName(), fieldName)) {
                    return field;
                }
            }
        }
        return null;
    }

    @Nullable
    public static PsiElement resolveMethodInType(PsiType type, String methodName, Project project) {
        PsiClass psiClass = resolveClass(type);
        if (psiClass != null) {
            PsiMethod[] methods = psiClass.findMethodsByName(methodName, true);
            if (methods.length > 0) return methods[0];

            // 支持 Java Bean 属性 Getter 解析：如 businessTypes -> getBusinessTypes() / isBusinessTypes()
            if (!methodName.isEmpty()) {
                String capitalized = Character.toUpperCase(methodName.charAt(0)) + methodName.substring(1);
                PsiMethod[] getterMethods = psiClass.findMethodsByName("get" + capitalized, true);
                if (getterMethods.length > 0) return getterMethods[0];

                PsiMethod[] isMethods = psiClass.findMethodsByName("is" + capitalized, true);
                if (isMethods.length > 0) return isMethods[0];
            }
        }
        return null;
    }

    @Nullable
    public static PsiClass resolveClass(PsiType type) {
        if (type instanceof PsiClassType) {
            return ((PsiClassType) type).resolve();
        }
        return null;
    }

    /**
     * If the character/sequence at {@code currentIndex} starts a string literal
     * (e.g. {@code "}, {@code '}, {@code &quot;}, or {@code &apos;}), returns the index of the last character
     * of that literal so the caller can advance past it.
     * Otherwise returns -1.
     *
     * @param text         The full text containing the expression.
     * @param currentIndex The current index being examined.
     * @param endLimit     The boundary limit (usually excluding outer attribute quotes).
     * @return The end index of the literal (inclusive), or -1 if not a literal start.
     */
    public static int skipStringLiteral(@NotNull String text, int currentIndex, int endLimit) {
        if (text.startsWith("&quot;", currentIndex)) {
            int next = text.indexOf("&quot;", currentIndex + 6);
            return (next != -1 && next < endLimit) ? next + 5 : endLimit - 1;
        }
        if (text.startsWith("&apos;", currentIndex)) {
            int next = text.indexOf("&apos;", currentIndex + 6);
            return (next != -1 && next < endLimit) ? next + 5 : endLimit - 1;
        }
        char c = text.charAt(currentIndex);
        if (c == '"' || c == '\'') {
            int j = currentIndex + 1;
            while (j < endLimit) {
                if (text.charAt(j) == '\\') {
                    j += 2;
                    continue;
                }
                if (text.charAt(j) == c) {
                    return j;
                }
                j++;
            }
            return endLimit - 1;
        }
        return -1;
    }
}
