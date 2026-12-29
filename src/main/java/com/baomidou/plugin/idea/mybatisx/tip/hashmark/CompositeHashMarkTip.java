package com.baomidou.plugin.idea.mybatisx.tip.hashmark;

import com.baomidou.plugin.idea.mybatisx.annotation.Annotation;
import com.baomidou.plugin.idea.mybatisx.dom.model.IdDomElement;
import com.baomidou.plugin.idea.mybatisx.dom.model.Mapper;
import com.baomidou.plugin.idea.mybatisx.dom.model.Sql;
import com.baomidou.plugin.idea.mybatisx.util.JavaUtils;
import com.baomidou.plugin.idea.mybatisx.util.MapperUtils;
import com.baomidou.plugin.idea.mybatisx.util.OgnlUtils;
import java.util.List;
import com.baomidou.plugin.idea.mybatisx.util.StringUtils;
import com.intellij.codeInsight.completion.CompletionResultSet;
import com.intellij.codeInsight.completion.JavaLookupElementBuilder;
import com.intellij.codeInsight.lookup.LookupElementBuilder;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiAnnotationMemberValue;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiConstantEvaluationHelper;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.PsiParameterList;
import com.intellij.psi.PsiType;
import com.intellij.psi.javadoc.PsiDocComment;
import com.intellij.psi.javadoc.PsiDocTag;
import com.intellij.psi.javadoc.PsiDocTagValue;
import com.intellij.psi.javadoc.PsiDocToken;
import com.intellij.psi.util.PsiUtil;
import com.intellij.psi.xml.XmlTag;
import com.intellij.util.xml.DomUtil;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * #{}提示的内容, 不仅仅只是字段， 还包括mybatis支持的7大属性配置
 *
 * @author ls9527
 */
@Slf4j
public class CompositeHashMarkTip {

    public static final String DOT = ".";
    public static final String PARAM = "param";
    private static final List<HashMarkTip> hashMarkTips = new ArrayList<>() {
        {
            add(new JdbcTypeHashMarkTip());
            add(new TypeHandlerHashMarkTip());
            add(new JavaTypeHashMark());
            add(new ResultMapHashMarkTip());
            add(new ModeHashMarkTip());
            add(new NumericScaleHashMarkTip());
            add(new JdbcTypeNameHashMarkTip());
        }
    };
    private final Project project;

    public CompositeHashMarkTip(Project project) {
        this.project = project;
    }

    /**
     * Add element for psi parameter.
     * <p>
     * 提示的内容参考:
     * see <a href="https://mybatis.org/mybatis-3/zh/sqlmap-xml.html#select">sqlmap-xml.html#select</a>
     *
     * @param wrappedText
     * @param editorCaret
     */
    public void addElementForPsiParameter(CompletionResultSet result,
                                          IdDomElement idDomElement,
                                          String wrappedText,
                                          int editorCaret,
                                          @Nullable PsiElement xmlElement) {
        if (idDomElement instanceof Sql sql) {
            List<PsiMethod> candidateMethods = OgnlUtils.findMethodsIncludingSql(sql, project);
            if (candidateMethods.isEmpty()) {
                log.info("no candidate psiMethod found for <sql> id={}", MapperUtils.getId(sql));
                return;
            }
            Mapper mapper = MapperUtils.getMapper(idDomElement);
            for (PsiMethod candidateMethod : candidateMethods) {
                addElementForPsiParameter(result, candidateMethod, idDomElement.getXmlTag(),
                    mapper, wrappedText, editorCaret, xmlElement);
            }
            return;
        }
        Optional<PsiMethod> methodOptional = JavaUtils.findMethod(project, idDomElement);
        if (methodOptional.isEmpty()) {
            log.info("the psiMethod is null");
            return;
        }
        addElementForPsiParameter(result, methodOptional.get(), idDomElement.getXmlTag(),
            MapperUtils.getMapper(idDomElement), wrappedText, editorCaret, xmlElement);
    }

    /**
     * Add element for psi parameter using a resolved Mapper {@link PsiMethod}.
     */
    public void addElementForPsiParameter(CompletionResultSet result,
                                          PsiMethod psiMethod,
                                          @Nullable XmlTag rootTag,
                                          @Nullable Mapper mapper,
                                          String wrappedText,
                                          int editorCaret,
                                          @Nullable PsiElement xmlElement) {
        log.info("CompletionContributor xml start");
        // 焦点前面的字段名称
        String fieldFrontOfCaret = wrappedText.substring(0, editorCaret);

        boolean hasHashMark = fieldFrontOfCaret.contains(",");
        if (!hasHashMark) {
            String trimmedFieldFront = fieldFrontOfCaret.stripLeading();
            CompletionResultSet variableResult = result.withPrefixMatcher(trimmedFieldFront);
            PsiParameterList parameterList = psiMethod.getParameterList();
            boolean canUseFields = parameterList.getParametersCount() == 1;
            // 方法参数有注释的情况， 需要提升注释的内容
            PsiDocComment docComment = psiMethod.getDocComment();
            PsiDocTag[] params = null;
            if (docComment != null) {
                params = docComment.findTagsByName(PARAM);
            }

            for (PsiParameter psiParameter : parameterList.getParameters()) {
                String fieldName = findFieldNameByParam(psiParameter);

                promptFields(variableResult, psiParameter, params, trimmedFieldFront, fieldName, canUseFields);
            }

            if (xmlElement != null) {
                for (XmlTag bindTag : com.baomidou.plugin.idea.mybatisx.util.OgnlUtils.findVisibleBindTags(xmlElement)) {
                    String bindName = bindTag.getAttributeValue("name");
                    if (!StringUtils.isEmpty(bindName)) {
                        variableResult.addElement(LookupElementBuilder.create(bindName)
                            .withInsertHandler(HashMarkClosingBraceInsertHandler.INSTANCE));
                    }
                }
                PsiElement current = xmlElement;
                while (current != null && !current.equals(rootTag)) {
                    if (current instanceof XmlTag tag) {
                        if ("foreach".equals(tag.getName())) {
                            String item = tag.getAttributeValue("item");
                            if (!StringUtils.isEmpty(item)) {
                                variableResult.addElement(LookupElementBuilder.create(item)
                                    .withInsertHandler(HashMarkClosingBraceInsertHandler.INSTANCE));
                            }
                        }
                    }
                    current = current.getParent();
                }
            }

        }

        CompletionResultSet completionResultSet = result;
        // 已经提示了字段,才能提示二级类型或者一级类型
        // see mybatis : org.apache.ibatis.builder.SqlSourceBuilder#PARAMETER_PROPERTIES
        boolean tipOfSecondLevel = false;
        // tip 7 types
        String latestText = findLatestText(wrappedText, editorCaret);
        if (!StringUtils.isEmpty(latestText)) {
            for (HashMarkTip hashMarkTip : hashMarkTips) {
                String tipText = "," + hashMarkTip.getName() + "=";
                if (latestText.startsWith(tipText)) {
                    tipOfSecondLevel = true;
                    String prefixMatcher = latestText.substring(tipText.length());
                    completionResultSet = result.withPrefixMatcher(prefixMatcher);
                    if (mapper != null || !(hashMarkTip instanceof ResultMapHashMarkTip)) {
                        hashMarkTip.tipValue(completionResultSet, mapper);
                    }
                    break;
                }

            }
        }
        // 存在逗号`,`标记，并且已经是`=`符号
        if (hasHashMark && !tipOfSecondLevel) {
            HashMarkTipInsertHandler hashMarkTipInsertHandler = new HashMarkTipInsertHandler();
            if (!StringUtils.isEmpty(latestText)) {
                completionResultSet = result.withPrefixMatcher(latestText);
            }
            PsiElement contextElement = rootTag != null ? rootTag : psiMethod;
            for (HashMarkTip hashMarkTip : hashMarkTips) {
                String tipText = "," + hashMarkTip.getName() + "=";
                LookupElementBuilder element = LookupElementBuilder.create(tipText)
                    .withInsertHandler(hashMarkTipInsertHandler)
                    .withPsiElement(contextElement);
                completionResultSet.addElement(element);
            }
        }


        log.info("CompletionContributor xml end");

    }

    /**
     * 参考
     * com.intellij.codeInsight.completion.JavaLookupElementBuilder
     * com.intellij.codeInsight.completion.JavaCompletionUtil
     * <p>
     * 提示类的全称: com.intellij.codeInsight.completion.JavaPsiClassReferenceElement (com.baomidou.mybatis3.domain.Blog)
     * 提示类的简称: com.intellij.codeInsight.lookup.PsiTypeLookupItem  (Blog)
     * 提示指定的单个属性: com.intellij.codeInsight.lookup.VariableLookupItem
     *
     * @param result
     * @param psiParameter
     * @param params
     * @param fieldFrontOfCaret
     * @param fieldName
     * @param canUseFields      是否能使用参数的类型的属性名称
     */
    private void promptFields(CompletionResultSet result, PsiParameter psiParameter, PsiDocTag[] params, String fieldFrontOfCaret, String fieldName, boolean canUseFields) {
        Optional<PsiClass> clazz = JavaUtils.findClazz(psiParameter.getProject(), psiParameter.getType().getCanonicalText());
        boolean isPrimitive = true;
        // 是一个类型:
        if (clazz.isPresent()) {
            PsiClass psiClass = clazz.get();
            // Integer, String 等
            String qualifiedName = psiClass.getQualifiedName();
            if (qualifiedName == null
                || qualifiedName.startsWith("java.lang")
                || qualifiedName.startsWith("java.math")) {
                // do nothing
            } else {
                // 如果只有一个字段， 并且字段没有配置 @Param
                if (canUseFields && fieldName == null) {
                    for (PsiField allField : psiClass.getAllFields()) {
                        addFieldTip(result, allField);
                    }
                    // 引用类型已经提示了, 基本类型不应该再次提示
                    isPrimitive = false;
                }

                // 如果有@Param注解, 支持二级连续提示
                if (fieldName != null) {
                    // 提示当前类型的所有字段
                    if (fieldFrontOfCaret.startsWith(fieldName + DOT)) {
                        result = result.withPrefixMatcher(fieldFrontOfCaret.substring(fieldName.length() + 1));

                        for (PsiField allField : psiClass.getAllFields()) {
                            addFieldTip(result, allField);
                        }
                        // 引用类型已经提示了, 基本类型不应该再次提示
                        isPrimitive = false;
                    }
                }

            }

        }
        // 基本类型不用关心连续提示的问题
        if (isPrimitive && fieldName != null) {
            LookupElementBuilder lookupElementBuilder = LookupElementBuilder.create(fieldName)
                .withInsertHandler(HashMarkClosingBraceInsertHandler.INSTANCE);
            // 方法有注释的情况, 如果当前参数有注释, 加入参数注释
            if (params != null) {
                // 方法的参数名称和注释名称一致的情况下
                Optional<PsiDocTag> foundDocTagOfParam = Arrays.stream(params)
                    .filter(p -> {
                        PsiDocTagValue valueElement = p.getValueElement();
                        if (valueElement != null) {
                            return valueElement.getText().equals(psiParameter.getName());
                        }
                        return false;
                    })
                    .findAny();
                if (foundDocTagOfParam.isPresent()) {
                    PsiDocTag psiDocTag = foundDocTagOfParam.get();
                    String tailText = Arrays.stream(psiDocTag.getDataElements())
                        .filter(p -> p instanceof PsiDocToken)
                        .map(PsiElement::getText)
                        .collect(Collectors.joining());
                    String trimmedText = tailText.trim();
                    if (!StringUtils.isEmpty(trimmedText)) {
                        trimmedText = "(" + trimmedText + ")";
                        lookupElementBuilder = lookupElementBuilder.withTailText(trimmedText);
                    }
                }
            }
            result.addElement(lookupElementBuilder);
        }


    }

    private void addFieldTip(CompletionResultSet result, PsiField allField) {
        LookupElementBuilder lookupElementBuilder = JavaLookupElementBuilder.forField(allField)
            .withInsertHandler(HashMarkClosingBraceInsertHandler.INSTANCE);
        // 如果字段上面有注释, 把注释加到末尾
        PsiDocComment docComment = allField.getDocComment();
        if (docComment != null) {
            String text = Arrays.stream(docComment.getDescriptionElements())
                .filter(p -> p instanceof PsiDocToken)
                .map(PsiElement::getText)
                .collect(Collectors.joining());
            String trimmedText = text.trim();
            if (!StringUtils.isEmpty(trimmedText)) {
                trimmedText = "(" + trimmedText + ")";
                lookupElementBuilder = lookupElementBuilder.withTailText(trimmedText);
            }
        }
        result.addElement(lookupElementBuilder);
    }


    private String findFieldNameByParam(PsiParameter psiParameter) {
        String fieldName = null;
        PsiConstantEvaluationHelper constantEvaluationHelper = JavaPsiFacade.getInstance(project).getConstantEvaluationHelper();
        PsiAnnotation annotation = psiParameter.getAnnotation(Annotation.PARAM.getQualifiedName());
        // 有注解, 优先使用注解名称
        if (annotation != null) {
            String paramValue = OgnlUtils.extractParamValue(annotation, constantEvaluationHelper);
            if (paramValue != null) {
                fieldName = paramValue;
            }
        }

        return fieldName;
    }


    private String findLatestText(String wrappedText, int editorCaret) {
        for (int caret = editorCaret - 1; caret >= 0; caret--) {
            if (',' == wrappedText.charAt(caret)) {
                return wrappedText.substring(caret, editorCaret);
            }
        }
        return wrappedText.substring(0, editorCaret);
    }

    public PsiElement findReference(PsiElement myElement) {
        return findReference(myElement, null);
    }

    public PsiElement findReference(PsiElement myElement, @Nullable TextRange rangeInElement) {
        String fieldName = findFieldName(myElement, rangeInElement);
        if (!StringUtils.isEmpty(fieldName)) {
            String rootName = fieldName.contains(".") ? fieldName.substring(0, fieldName.indexOf('.')) : fieldName;
            int bracketIdx = rootName.indexOf('[');
            if (bracketIdx >= 0) {
                rootName = rootName.substring(0, bracketIdx);
            }
            PsiElement scopedVar = OgnlUtils.resolveBindVariable(myElement, rootName);
            if (scopedVar == null) {
                scopedVar = OgnlUtils.resolveForeachVariable(myElement, rootName);
            }
            if (scopedVar != null) {
                return OgnlUtils.resolveExpression(myElement, fieldName);
            }
        }
        List<PsiMethod> candidateMethods = OgnlUtils.findCandidatePsiMethods(myElement);
        for (PsiMethod psiMethod : candidateMethods) {
            PsiElement ref = findReferenceInMethod(psiMethod, fieldName);
            if (ref == null && !StringUtils.isEmpty(fieldName)) {
                ref = OgnlUtils.resolveTarget(psiMethod, fieldName, project);
            }
            if (ref != null) {
                return ref;
            }
        }
        return null;
    }

    private PsiElement findReferenceInMethod(PsiMethod psiMethod, String fieldName) {
        PsiParameterList parameterList = psiMethod.getParameterList();
        if (parameterList.isEmpty() || StringUtils.isEmpty(fieldName)) {
            return null;
        }
        // 没有字段名称, 不需要查找引用
        PsiConstantEvaluationHelper constantEvaluationHelper = JavaPsiFacade.getInstance(project).getConstantEvaluationHelper();
        int parametersCount = parameterList.getParametersCount();
        @NotNull PsiParameter[] parameters = parameterList.getParameters();
        for (PsiParameter psiParameter : parameters) {
            PsiAnnotation annotation = psiParameter.getAnnotation(Annotation.PARAM.getQualifiedName());
            if (annotation != null) {
                String paramValue = OgnlUtils.extractParamValue(annotation, constantEvaluationHelper);
                // 设置了 @Param 但是内容是空, 这种情况不予处理
                if (paramValue == null) {
                    continue;
                }
                if (paramValue.equals(fieldName)) {
                    return psiParameter;
                }
                String prefix = paramValue + ".";
                if (fieldName.startsWith(prefix)) {
                    String fieldSuffix = fieldName.substring(prefix.length());
                    PsiElement field = getPsiElement(fieldSuffix, psiParameter);
                    if (field != null) {
                        return field;
                    }
                }
            } else {
                // @Param 注解一定为空的情况下的跳转处理

                // 兼容java8开启 -parameters 参数的方式，这种方式不需要@Param参数
                if (Objects.equals(psiParameter.getName(), fieldName)) {
                    return psiParameter;
                }

                if (parametersCount == 1) {
                    PsiElement field = getPsiElement(fieldName, psiParameter);
                    if (field != null) {
                        return field;
                    }
                }
            }
        }
        return null;
    }

    @Nullable
    private PsiElement getPsiElement(String fieldName, PsiParameter psiParameter) {
        PsiType currentType = psiParameter.getType();
        String[] parts = fieldName.split("\\.");
        PsiElement resolved = null;
        for (String part : parts) {
            if (part.isEmpty() || currentType == null) {
                return null;
            }
            resolved = OgnlUtils.resolveMemberInType(currentType, part, project);
            if (resolved == null) {
                PsiClass psiClass = PsiUtil.resolveClassInClassTypeOnly(currentType);
                if (psiClass == null) {
                    psiClass = JavaUtils.findClazz(project, currentType.getCanonicalText()).orElse(null);
                }
                if (psiClass != null) {
                    for (PsiField field : psiClass.getAllFields()) {
                        if (Objects.equals(field.getName(), part)) {
                            resolved = field;
                            break;
                        }
                    }
                }
            }
            if (resolved == null) {
                return null;
            }
            currentType = OgnlUtils.getType(resolved);
        }
        return resolved;
    }

    @NotNull
    private String findFieldName(PsiElement myElement, @Nullable TextRange rangeInElement) {
        String text = myElement.getText();
        if (rangeInElement != null && rangeInElement.getEndOffset() <= text.length()) {
            return rangeInElement.substring(text).trim();
        }
        int commaIndex = text.indexOf(",");
        int braceIndex = text.indexOf("}");
        int endIndex = -1;
        // 逗号在大括号前面, 字段名字就是逗号前面的内容
        if (commaIndex != -1 && commaIndex < braceIndex) {
            endIndex = commaIndex;
        }
        // 结尾是大括号
        if (endIndex == -1) {
            endIndex = braceIndex;
        }
        if (endIndex <= 2) {
            return "";
        }
        return text.substring(2, endIndex).trim();
    }
}
