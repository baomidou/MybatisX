package com.baomidou.plugin.idea.mybatisx.util;

import com.baomidou.plugin.idea.mybatisx.model.MapperNamespace;

import com.baomidou.plugin.idea.mybatisx.annotation.Annotation;
import com.baomidou.plugin.idea.mybatisx.dom.model.IdDomElement;
import com.baomidou.plugin.idea.mybatisx.service.KotlinClassResolver;
import com.google.common.collect.Lists;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.IndexNotReadyException;
import com.intellij.openapi.project.Project;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiAnnotationMemberValue;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiImportList;
import com.intellij.psi.PsiImportStatement;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.PsiModifierList;
import com.intellij.psi.PsiModifierListOwner;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.util.PropertyUtil;
import com.intellij.psi.util.PsiTreeUtil;
import com.baomidou.plugin.idea.mybatisx.util.ArrayUtils;
import com.baomidou.plugin.idea.mybatisx.util.StringUtils;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * The type Java utils.
 *
 * @author yanglin
 */
public final class JavaUtils {

    private JavaUtils() {
        throw new UnsupportedOperationException();
    }

    /**
     * Is model clazz boolean.
     *
     * @param clazz the clazz
     * @return the boolean
     */
    public static boolean isModelClazz(@Nullable PsiClass clazz) {
        return null != clazz && !clazz.isAnnotationType() && !clazz.isInterface() && !clazz.isEnum() && clazz.isValid();
    }

    /**
     * Find settable psi field optional.
     *
     * @param clazz        the clazz
     * @param propertyName the property name
     * @return the optional
     */
    public static Optional<PsiField> findSettablePsiField(@NotNull PsiClass clazz, @Nullable String propertyName) {
        return Optional.ofNullable(PropertyUtil.findPropertyField(clazz, propertyName, false));
    }

    /**
     * Find settable psi fields psi field [ ].
     *
     * @param clazz the clazz
     * @return the psi field [ ]
     */
    @NotNull
    public static PsiField[] findSettablePsiFields(@NotNull PsiClass clazz) {
        PsiMethod[] methods = clazz.getAllMethods();
        List<PsiField> fields = Lists.newArrayList();
        for (PsiMethod method : methods) {
            if (PropertyUtil.isSimplePropertySetter(method)) {
                Optional<PsiField> psiField = findSettablePsiField(clazz, PropertyUtil.getPropertyName(method));
                psiField.ifPresent(fields::add);
            }
        }
        return fields.toArray(new PsiField[0]);
    }

    /**
     * Is element within interface boolean.
     *
     * @param element the element
     * @return the boolean
     */
    public static boolean isElementWithinInterface(@Nullable PsiElement element) {
        if (element instanceof PsiClass && ((PsiClass) element).isInterface()) {
            return true;
        }
        PsiClass type = PsiTreeUtil.getParentOfType(element, PsiClass.class);
        return Optional.ofNullable(type).isPresent() && type.isInterface();
    }

    /**
     * Find clazz optional.
     *
     * @param project   the project
     * @param clazzName the clazz name
     * @return the optional
     */
    public static Optional<PsiClass> findClazz(@NotNull Project project, @NotNull String clazzName) {
        if (DumbService.isDumb(project)) {
            return Optional.empty();
        }
        String classNameNeedFind = clazzName;
        if (classNameNeedFind.contains("$")) {
            classNameNeedFind = classNameNeedFind.replace("$", ".");
        }
        final JavaPsiFacade instance = JavaPsiFacade.getInstance(project);
        PsiClass found;
        try {
            found = instance.findClass(classNameNeedFind, GlobalSearchScope.allScope(project));
        } catch (IndexNotReadyException e) {
            return Optional.empty();
        }
        if (found != null) {
            return Optional.of(found);
        }
        KotlinClassResolver kotlinResolver = project.getService(KotlinClassResolver.class);
        if (kotlinResolver != null) {
            return kotlinResolver.findClass(classNameNeedFind);
        }
        return Optional.empty();
    }

    /**
     * Find clazz optional.
     *
     * @param project   the project
     * @param clazzName the clazz name
     * @return the optional
     */
    public static Optional<PsiClass[]> findClasses(@NotNull Project project, @NotNull String clazzName) {
        if (DumbService.isDumb(project)) {
            return Optional.empty();
        }
        String classNameNeedFind = clazzName;
        if (classNameNeedFind.contains("$")) {
            classNameNeedFind = classNameNeedFind.replace("$", ".");
        }
        PsiClass[] classes;
        try {
            classes = JavaPsiFacade.getInstance(project).findClasses(classNameNeedFind, GlobalSearchScope.allScope(project));
        } catch (IndexNotReadyException e) {
            return Optional.empty();
        }
        if (classes.length > 0) {
            return Optional.of(classes);
        }
        KotlinClassResolver kotlinResolver = project.getService(KotlinClassResolver.class);
        if (kotlinResolver != null) {
            return Optional.of(kotlinResolver.findClasses(classNameNeedFind));
        }
        return Optional.of(classes);
    }

    /**
     * Find method optional.
     *
     * @param project    the project
     * @param clazzName  the clazz name
     * @param methodName the method name
     * @return the optional
     */
    public static Optional<PsiMethod> findMethod(@NotNull Project project, @Nullable MapperNamespace namespace, @Nullable String methodName) {
        if (namespace == null || namespace.isEmpty() || StringUtils.isBlank(methodName)) {
            return Optional.empty();
        }
        return findMethod(project, namespace.getCanonicalName(), methodName);
    }

    public static Optional<PsiMethod[]> findMethods(@NotNull Project project, @Nullable MapperNamespace namespace, @Nullable String methodName) {
        if (namespace == null || namespace.isEmpty() || StringUtils.isBlank(methodName)) {
            return Optional.empty();
        }
        return findMethods(project, namespace.getCanonicalName(), methodName);
    }

    public static Optional<PsiMethod> findMethod(@NotNull Project project, @Nullable String clazzName, @Nullable String methodName) {
        if (StringUtils.isBlank(clazzName) && StringUtils.isBlank(methodName)) {
            return Optional.empty();
        }
        assert clazzName != null;
        Optional<PsiClass> clazz = findClazz(project, clazzName);
        if (clazz.isPresent()) {
            PsiMethod[] methods = clazz.get().findMethodsByName(methodName, true);
            if (ArrayUtils.isEmpty(methods)) {
                return Optional.empty();
            }
            // 优先匹配非 default/非实现的方法 (忽略 default 方法，除非全是 default 方法)
            for (PsiMethod method : methods) {
                if (!method.hasModifierProperty(PsiModifier.DEFAULT) && method.getBody() == null) {
                    return Optional.of(method);
                }
            }
            return Optional.of(methods[0]);
        }
        return Optional.empty();
    }

    /**
     * Find method optional.
     *
     * @param project    the project
     * @param clazzName  the clazz name
     * @param methodName the method name
     * @return the optional
     */
    public static Optional<PsiMethod[]> findMethods(@NotNull Project project, @Nullable String clazzName, @Nullable String methodName) {
        if (StringUtils.isBlank(clazzName) && StringUtils.isBlank(methodName)) {
            return Optional.empty();
        }
        assert clazzName != null;
        Optional<PsiClass[]> classes = findClasses(project, clazzName);
        if (classes.isPresent()) {

            List<PsiMethod> collect = Arrays.stream(classes.get())
                .map(psiClass -> psiClass.findMethodsByName(methodName, true))
                .flatMap(Arrays::stream)
                .toList();
            return collect.isEmpty() ? Optional.empty() : Optional.of(collect.toArray(new PsiMethod[0]));

        }
        return Optional.empty();
    }


    /**
     * Find method optional.
     *
     * @param project the project
     * @param element the element
     * @return the optional
     */
    public static Optional<PsiMethod> findMethod(@NotNull Project project, @NotNull IdDomElement element) {
        return findMethod(project, MapperUtils.getNamespace(element), MapperUtils.getId(element));
    }

    /**
     * Is annotation present boolean.
     *
     * @param target     the target
     * @param annotation the annotation
     * @return the boolean
     */
    public static boolean isAnnotationPresent(@NotNull PsiModifierListOwner target, @NotNull Annotation annotation) {
        PsiModifierList modifierList = target.getModifierList();
        return null != modifierList && null != modifierList.findAnnotation(annotation.getQualifiedName());
    }

    /**
     * Gets psi annotation.
     *
     * @param target     the target
     * @param annotation the annotation
     * @return the psi annotation
     */
    public static Optional<PsiAnnotation> getPsiAnnotation(@NotNull PsiModifierListOwner target, @NotNull Annotation annotation) {
        PsiModifierList modifierList = target.getModifierList();
        return null == modifierList ? Optional.empty() : Optional.ofNullable(modifierList.findAnnotation(annotation.getQualifiedName()));
    }

    /**
     * Gets annotation attribute value.
     *
     * @param target     the target
     * @param annotation the annotation
     * @param attrName   the attr name
     * @return the annotation attribute value
     */
    public static Optional<PsiAnnotationMemberValue> getAnnotationAttributeValue(@NotNull PsiModifierListOwner target,
                                                                                 @NotNull Annotation annotation,
                                                                                 @NotNull String attrName) {
        if (!isAnnotationPresent(target, annotation)) {
            return Optional.empty();
        }
        Optional<PsiAnnotation> psiAnnotation = getPsiAnnotation(target, annotation);
        return psiAnnotation.map(value -> value.findAttributeValue(attrName));
    }

    /**
     * Gets annotation value.
     *
     * @param target     the target
     * @param annotation the annotation
     * @return the annotation value
     */
    public static Optional<PsiAnnotationMemberValue> getAnnotationValue(@NotNull PsiModifierListOwner target, @NotNull Annotation annotation) {
        return getAnnotationAttributeValue(target, annotation, "value");
    }

    /**
     * Gets annotation value text.
     *
     * @param target     the target
     * @param annotation the annotation
     * @return the annotation value text
     */
    public static Optional<String> getAnnotationValueText(@NotNull PsiModifierListOwner target, @NotNull Annotation annotation) {
        Optional<PsiAnnotationMemberValue> annotationValue = getAnnotationValue(target, annotation);
        return annotationValue.map(psiAnnotationMemberValue -> psiAnnotationMemberValue.getText().replace("\"", ""));
    }

    /**
     * Is any annotation present boolean.
     *
     * @param target      the target
     * @param annotations the annotations
     * @return the boolean
     */
    public static boolean isAnyAnnotationPresent(@NotNull PsiModifierListOwner target, @NotNull Set<Annotation> annotations) {
        for (Annotation annotation : annotations) {
            if (isAnnotationPresent(target, annotation)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Is all parameter with annotation boolean.
     *
     * @param method     the method
     * @param annotation the annotation
     * @return the boolean
     */
    public static boolean isAllParameterWithAnnotation(@NotNull PsiMethod method, @NotNull Annotation annotation) {
        PsiParameter[] parameters = method.getParameterList().getParameters();
        for (PsiParameter parameter : parameters) {
            if (!isAnnotationPresent(parameter, annotation)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Has import clazz boolean.
     *
     * @param file      the file
     * @param clazzName the clazz name
     * @return the boolean
     */
    public static boolean hasImportClazz(@NotNull PsiJavaFile file, @NotNull String clazzName) {
        PsiImportList importList = file.getImportList();
        if (null == importList) {
            return false;
        }
        PsiImportStatement[] statements = importList.getImportStatements();
        for (PsiImportStatement tmp : statements) {
            if (null != tmp && Objects.equals(tmp.getQualifiedName(), clazzName)) {
                return true;
            }
        }
        return false;
    }

}
