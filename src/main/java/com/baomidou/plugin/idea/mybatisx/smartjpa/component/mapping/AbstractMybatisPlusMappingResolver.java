package com.baomidou.plugin.idea.mybatisx.smartjpa.component.mapping;


import com.baomidou.plugin.idea.mybatisx.smartjpa.common.appender.JdbcTypeUtils;
import com.baomidou.plugin.idea.mybatisx.smartjpa.component.TxField;
import com.baomidou.plugin.idea.mybatisx.util.StringUtils;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiAnnotationMemberValue;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiClassType;
import com.intellij.psi.PsiConstantEvaluationHelper;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiJavaCodeReferenceElement;
import com.intellij.psi.PsiLiteralExpression;
import com.intellij.psi.PsiReferenceList;
import com.intellij.psi.PsiSubstitutor;
import com.intellij.psi.PsiType;
import com.intellij.psi.PsiTypeParameter;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.util.PsiUtil;
import com.intellij.psi.util.TypeConversionUtil;
import org.jetbrains.annotations.NotNull;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * The type Abstract mybatis plus mapping resolver.
 */
public abstract class AbstractMybatisPlusMappingResolver extends JpaMappingResolver implements EntityMappingResolver {

    /**
     * The constant VALUE.
     */
    public static final String VALUE = "value";

    /**
     * 获得表名注解
     *
     * @return table name annotation
     */
    @NotNull
    protected abstract String getTableNameAnnotation();

    @NotNull
    private List<TxField> determineFields(PsiClass psiClass) {
        return Arrays.stream(psiClass.getAllFields())
            .filter(this::filterField)
            .map(field -> {
                TxField txField = new TxField();
                txField.setTipName(StringUtils.upperCaseFirstChar(field.getName()));
                txField.setFieldType(field.getType().getCanonicalText());

                String columnName = getTableFieldAnnotation(field);
                // 实体的字段名称
                txField.setFieldName(field.getName());
                // 表的列名
                txField.setColumnName(columnName);

                txField.setPrimaryKey(findIsPrimaryKeyFromField(field));

                txField.setClassName(field.getContainingClass().getQualifiedName());
                Optional<String> jdbcTypeByJavaType = JdbcTypeUtils.findJdbcTypeByJavaType(field.getType().getCanonicalText());
                jdbcTypeByJavaType.ifPresent(txField::setJdbcType);
                return txField;
            }).collect(Collectors.toList());
    }

    protected Boolean findIsPrimaryKeyFromField(PsiField psiField) {
        return false;
    }

    /**
     * Gets table field annotation.
     *
     * @param field the field
     * @return the table field annotation,if not has annotation should be entity property name.
     */
    @NotNull
    protected abstract String getTableFieldAnnotation(@NotNull PsiField field);

    @Override
    public Optional<String> findTableName(PsiClass entityClass) {
        PsiAnnotation annotation = entityClass.getAnnotation(getTableNameAnnotation());
        // 获取 mp 的注解
        Optional<String> tableName = Optional.ofNullable(getAttributeValue(annotation, VALUE));

        // 获取 jpa 注解
        if (tableName.isEmpty()) {
            tableName = getTableNameByJpa(entityClass);
        }
        return tableName;
    }

    /**
     * Gets attribute value.
     *
     * @param fieldAnnotation the field annotation
     * @param value           the value
     * @return the attribute value
     */
    protected String getAttributeValue(PsiAnnotation fieldAnnotation, String value) {
        if (fieldAnnotation == null) {
            return null;
        }
        PsiAnnotationMemberValue attributeValue = fieldAnnotation.findAttributeValue(value);
        if (attributeValue == null || org.apache.commons.lang3.StringUtils.isBlank(attributeValue.getText())) {
            return null;
        }
        if (attributeValue instanceof PsiLiteralExpression psiLiteralExpression) {
            Object literalVal = psiLiteralExpression.getValue();
            return literalVal != null ? literalVal.toString() : null;
        }
        PsiConstantEvaluationHelper helper = JavaPsiFacade.getInstance(fieldAnnotation.getProject()).getConstantEvaluationHelper();
        Object evaluated = helper.computeConstantExpression(attributeValue);
        return evaluated != null ? evaluated.toString() : null;
    }

    @Override
    public Optional<PsiClass> findEntity(PsiClass mapperClass) {
        if (mapperClass == null) {
            return Optional.empty();
        }
        JavaPsiFacade javaPsiFacade = JavaPsiFacade.getInstance(mapperClass.getProject());
        GlobalSearchScope resolveScope = mapperClass.getResolveScope();

        PsiReferenceList extendsList = mapperClass.getExtendsList();
        if (extendsList != null) {
            PsiJavaCodeReferenceElement[] referenceElements = extendsList.getReferenceElements();
            for (PsiJavaCodeReferenceElement referenceElement : referenceElements) {
                String qualifiedName = referenceElement.getQualifiedName();
                if (getBaseMapperClassName().equals(qualifiedName)) {
                    PsiType[] typeParameters = referenceElement.getTypeParameters();
                    if (typeParameters.length > 0) {
                        PsiClass entityClass = resolveEntityClass(typeParameters[0], javaPsiFacade, resolveScope);
                        if (entityClass != null) {
                            return Optional.of(entityClass);
                        }
                    }
                } else {
                    // 递归查找，通过父类找到entity
                    PsiElement resolve = referenceElement.resolve();
                    if (resolve instanceof PsiClass extClass) {
                        Optional<PsiClass> found = findEntity(extClass);
                        if (found.isPresent()) {
                            return found;
                        }
                    }
                }
            }
        }

        // 兼容 Kotlin LightClass 等 extendsList.getReferenceElements() 为空、以及多层泛型继承场景
        PsiClass baseMapperClass = javaPsiFacade.findClass(getBaseMapperClassName(), resolveScope);
        if (baseMapperClass != null && mapperClass.isInheritor(baseMapperClass, true) && baseMapperClass.getTypeParameters().length > 0) {
            PsiSubstitutor substitutor = TypeConversionUtil.getSuperClassSubstitutor(baseMapperClass, mapperClass, PsiSubstitutor.EMPTY);
            PsiType entityType = substitutor.substitute(baseMapperClass.getTypeParameters()[0]);
            PsiClass entityClass = resolveEntityClass(entityType, javaPsiFacade, resolveScope);
            if (entityClass != null) {
                return Optional.of(entityClass);
            }
        }

        for (PsiClassType superType : mapperClass.getExtendsListTypes()) {
            PsiClass resolved = superType.resolve();
            if (resolved == null) {
                continue;
            }
            if (getBaseMapperClassName().equals(resolved.getQualifiedName())) {
                PsiType[] parameters = superType.getParameters();
                if (parameters.length > 0) {
                    PsiClass entityClass = resolveEntityClass(parameters[0], javaPsiFacade, resolveScope);
                    if (entityClass != null) {
                        return Optional.of(entityClass);
                    }
                }
            } else {
                Optional<PsiClass> found = findEntity(resolved);
                if (found.isPresent()) {
                    return found;
                }
            }
        }
        return Optional.empty();
    }

    private PsiClass resolveEntityClass(PsiType entityType, JavaPsiFacade javaPsiFacade, GlobalSearchScope resolveScope) {
        if (entityType == null) {
            return null;
        }
        PsiClass entityClass = PsiUtil.resolveClassInClassTypeOnly(entityType);
        if (entityClass == null) {
            entityClass = javaPsiFacade.findClass(entityType.getCanonicalText(), resolveScope);
        }
        return entityClass instanceof PsiTypeParameter ? null : entityClass;
    }


    /**
     * Gets base mapper class name.
     *
     * @return the base mapper class name
     */
    protected abstract String getBaseMapperClassName();

    @Override
    public List<TxField> findFields(PsiClass mapperClass, PsiClass entityClass) {
        return determineFields(entityClass);
    }

}
