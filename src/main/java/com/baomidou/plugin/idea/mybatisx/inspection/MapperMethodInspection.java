package com.baomidou.plugin.idea.mybatisx.inspection;

import com.baomidou.plugin.idea.mybatisx.annotation.Annotation;
import com.baomidou.plugin.idea.mybatisx.dom.model.Select;
import com.baomidou.plugin.idea.mybatisx.locator.MapperLocator;
import com.baomidou.plugin.idea.mybatisx.service.JavaService;
import com.baomidou.plugin.idea.mybatisx.setting.config.AbstractStatementGenerator;
import com.baomidou.plugin.idea.mybatisx.util.JavaUtils;
import com.google.common.collect.Lists;
import com.intellij.codeInspection.InspectionManager;
import com.intellij.codeInspection.LocalQuickFix;
import com.intellij.codeInspection.ProblemDescriptor;
import com.intellij.codeInspection.ProblemHighlightType;
import com.intellij.openapi.project.DumbService;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiClassType;
import com.intellij.psi.PsiIdentifier;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.PsiType;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.util.xml.DomElement;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * The type Mapper method inspection.
 *
 * @author yanglin
 */
public class MapperMethodInspection extends MapperInspection {

    public static final Set<String> MYBATIS_PLUS_BASE_MAPPER_NAMES = new HashSet<>() {
        {
            // mp3
            add("com.baomidou.mybatisplus.core.mapper.BaseMapper");
            // mp2
            add("com.baomidou.mybatisplus.mapper.BaseMapper");
        }
    };
    public static final String MAP_KEY = "org.apache.ibatis.annotations.MapKey";
    public static final String MAP = "java.util.Map";
    public static final String COLLECTION = "java.util.Collection";
    public static final String LIST = "java.util.List";
    public static final String SET = "java.util.Set";
    private static final Set<String> STATEMENT_PROVIDER_NAMES = new HashSet<>() {
        {
            add("org.apache.ibatis.annotations.SelectProvider");
            add("org.apache.ibatis.annotations.UpdateProvider");
            add("org.apache.ibatis.annotations.InsertProvider");
            add("org.apache.ibatis.annotations.DeleteProvider");
        }
    };

    @Nullable
    @Override
    public ProblemDescriptor[] checkMethod(@NotNull PsiMethod method, @NotNull InspectionManager manager, boolean isOnTheFly) {
        if (DumbService.isDumb(method.getProject())
            || !MapperLocator.getInstance(method.getProject()).process(method)
            || JavaUtils.isAnyAnnotationPresent(method, Annotation.STATEMENT_SYMMETRIES)) {
            return EMPTY_ARRAY;
        }
        List<ProblemDescriptor> res = createProblemDescriptors(method, manager, isOnTheFly);
        return res.toArray(new ProblemDescriptor[0]);
    }

    private List<ProblemDescriptor> createProblemDescriptors(PsiMethod method, InspectionManager manager, boolean isOnTheFly) {
        ArrayList<ProblemDescriptor> res = Lists.newArrayList();
        Optional<ProblemDescriptor> p1 = checkStatementExists(method, manager, isOnTheFly);
        p1.ifPresent(res::add);
        Optional<ProblemDescriptor> p2 = checkResultType(method, manager, isOnTheFly);
        p2.ifPresent(res::add);
        return res;
    }

    private Optional<ProblemDescriptor> checkResultType(PsiMethod method, InspectionManager manager, boolean isOnTheFly) {
        Optional<DomElement> ele = JavaService.getInstance(method.getProject()).findStatement(method);

        boolean found = true;
        ProblemDescriptor descriptor = null;
        if (ele.isEmpty()) {
            found = false;
        }
        Select select = null;
        if (found) {
            DomElement domElement = ele.get();
            if (domElement instanceof Select) {
                select = (Select) domElement;
            } else {
                found = false;
            }
        }
        if (found) {
            PsiIdentifier ide = method.getNameIdentifier();
            if (null == ide || null != select.getResultMap().getValue()) {
                found = false;
            }
        }
        PsiType returnType = method.getReturnType();
        if (isWildcardCollection(returnType)) {
            // 返回类型为 List<?> 等无界通配符集合，允许映射为任意结果类型（如 map 或实体类）
            found = false;
        }
        Optional<PsiClass> target = AbstractStatementGenerator.getSelectResultType(method);
        if (found) {
            if (target.isEmpty()) {
                found = false;
            }
        }
        // 验证MapKey注解
        if (found) {
            final PsiClass targetClass = target.get();
            // 如果返回的是Map, 并且有@MapKey的注解
            if (targetClass.isInterface() && MAP.equals(targetClass.getQualifiedName()) && isMapType(returnType)) {
                Optional<PsiAnnotation> first = Stream.of(method.getAnnotations())
                    .filter(psiAnnotation -> Objects.equals(psiAnnotation.getQualifiedName(), MAP_KEY))
                    .findFirst();
                // 如果找不到MapKey的注解,提示错误信息
                if (first.isEmpty()) {
                    PsiIdentifier ide = method.getNameIdentifier();
                    String descriptionTemplate = "@MapKey is required";
                    descriptor = manager.createProblemDescriptor(ide,
                        descriptionTemplate,
                        (LocalQuickFix) null,
                        ProblemHighlightType.GENERIC_ERROR,
                        isOnTheFly);
                    // 缺少 @MapKey 时已报告错误，跳过后续 resultType 匹配检查
                    found = false;
                }
            }
        }
        // 有可能出错的情况
        if (found) {
            final PsiClass targetClass = target.get();
            PsiClass clazz = select.getResultType().getValue();
            if (clazz == null) {
                final String aliasValue = select.getResultType().getStringValue();
                if (aliasValue != null) {
                    // 别名识别失败, 无需提示
                    String descriptionTemplate = "the alias \"" + aliasValue + "\" not recognized";
                    PsiIdentifier ide = method.getNameIdentifier();
                    descriptor = manager.createProblemDescriptor(ide,
                        descriptionTemplate,
                        (LocalQuickFix) null,
                        ProblemHighlightType.WEAK_WARNING,
                        isOnTheFly);
                }
            }
            if (descriptor == null && !equalsOrInheritor(clazz, targetClass)) {
                String srcType = clazz != null ? clazz.getQualifiedName() : "";
                String targetType = targetClass.getQualifiedName();
                String descriptionTemplate = "Result type not match for select id=\"#ref\""
                    + "\n srcType: " + srcType
                    + "\n targetType: " + targetType;
                PsiIdentifier ide = method.getNameIdentifier();
                descriptor = manager.createProblemDescriptor(ide,
                    descriptionTemplate,
                    (LocalQuickFix) null,
                    ProblemHighlightType.GENERIC_ERROR,
                    isOnTheFly);
            }
        }
        return Optional.ofNullable(descriptor);
    }

    private boolean isMapType(PsiType type) {
        if (type instanceof PsiClassType) {
            PsiClass psiClass = ((PsiClassType) type).resolve();
            if (psiClass != null) {
                String qName = psiClass.getQualifiedName();
                if (MAP.equals(qName)) {
                    return true;
                }
                // If it's a List/Collection, it's not a Map result type that needs @MapKey
                if (qName != null && (qName.startsWith("java.util.List") || qName.startsWith("java.util.Collection") || qName.startsWith("java.util.Set"))) {
                    return false;
                }
                // Check inheritance for Map
                PsiClass mapClass = JavaPsiFacade.getInstance(psiClass.getProject()).findClass(MAP, GlobalSearchScope.allScope(psiClass.getProject()));
                return mapClass != null && psiClass.isInheritor(mapClass, true);
            }
        }
        return false;
    }

    private boolean isWildcardCollection(PsiType type) {
        if (type instanceof PsiClassType classType) {
            PsiClass psiClass = classType.resolve();
            if (psiClass != null) {
                String qName = psiClass.getQualifiedName();
                if (qName != null && (qName.equals("java.util.List") || qName.equals("java.util.Collection") || qName.equals("java.util.Set"))) {
                    PsiType[] parameters = classType.getParameters();
                    if (parameters.length == 1) {
                        PsiType param = parameters[0];
                        if (param instanceof com.intellij.psi.PsiWildcardType wildcardType) {
                            return !wildcardType.isExtends() && !wildcardType.isSuper();
                        }
                    }
                }
            }
        }
        return false;
    }

    private boolean equalsOrInheritor(PsiClass child, PsiClass parent) {
        if (child == null) {
            return false;
        }
        return child.equals(parent) || child.isInheritor(parent, true);
    }

    private Optional<ProblemDescriptor> checkStatementExists(PsiMethod method, InspectionManager manager, boolean isOnTheFly) {
        PsiIdentifier ide = method.getNameIdentifier();
        // SelectProvider爆红 issue: https://gitee.com/baomidou/MybatisX/issues/I17JQ4
        PsiAnnotation[] annotation = method.getAnnotations();
        // 如果存在提供者注解, 就返回验证成功
        for (PsiAnnotation psiAnnotation : annotation) {
            if (STATEMENT_PROVIDER_NAMES.contains(psiAnnotation.getQualifiedName())) {
                return Optional.empty();
            }
        }
        JavaService instance = JavaService.getInstance(method.getProject());
        if (instance.findStatement(method).isEmpty() && null != ide) {
            if (isMybatisPlusMethod(method)) {
                return Optional.empty();
            }
            // issue https://gitee.com/baomidou/MybatisX/issues/I3IT80
            if (method.hasModifierProperty(PsiModifier.DEFAULT)
                || method.hasModifierProperty(PsiModifier.STATIC)
                || method.hasModifierProperty(PsiModifier.PRIVATE)
                || method.getBody() != null) {
                return Optional.empty();
            }
            return Optional.of(manager.createProblemDescriptor(ide, "Statement with id=\"#ref\" not defined in mapper xml",
                new StatementNotExistsQuickFix(method), ProblemHighlightType.GENERIC_ERROR, isOnTheFly));
        }
        return Optional.empty();
    }

    private boolean isMybatisPlusMethod(PsiMethod method) {
        PsiClass parentOfType = PsiTreeUtil.getParentOfType(method, PsiClass.class);
        if (parentOfType == null) {
            return false;
        }
        PsiMethod[] methodsBySignature = parentOfType.findMethodsBySignature(method, true);
        if (methodsBySignature.length > 1) {
            for (int index = methodsBySignature.length; index > 0; index--) {
                PsiClass mapperClass = PsiTreeUtil.getParentOfType(methodsBySignature[index - 1], PsiClass.class);
                if (mapperClass == null) {
                    continue;
                }
                if (MYBATIS_PLUS_BASE_MAPPER_NAMES.contains(mapperClass.getQualifiedName())) {
                    return true;
                }
            }
            return true;
        }
        return false;
    }

}
