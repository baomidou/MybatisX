package com.baomidou.plugin.idea.mybatisx.smartjpa.component.mapping;

import com.baomidou.plugin.idea.mybatisx.smartjpa.common.appender.JdbcTypeUtils;
import com.baomidou.plugin.idea.mybatisx.smartjpa.component.TxField;
import com.baomidou.plugin.idea.mybatisx.smartjpa.util.FieldUtil;
import com.baomidou.plugin.idea.mybatisx.util.StringUtils;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiAnnotationMemberValue;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiClassType;
import com.intellij.psi.PsiConstantEvaluationHelper;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiJavaCodeReferenceElement;
import com.intellij.psi.PsiLiteralExpression;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.PsiReferenceList;
import com.intellij.psi.PsiReferenceParameterList;
import com.intellij.psi.PsiType;
import com.intellij.psi.util.PsiUtil;
import org.jetbrains.annotations.NotNull;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * The type Jpa mapping resolver.
 */
public abstract class JpaMappingResolver {


    /**
     * The constant JAVAX_PERSISTENCE_TABLE.
     */
    public static final String JAVAX_PERSISTENCE_TABLE = "javax.persistence.Table";
    public static final String JAKARTA_PERSISTENCE_TABLE = "jakarta.persistence.Table";
    /**
     * The constant JAVAX_PERSISTENCE_COLUMN.
     */
    public static final String JAVAX_PERSISTENCE_COLUMN = "javax.persistence.Column";
    public static final String JAKARTA_PERSISTENCE_COLUMN = "jakarta.persistence.Column";
    /**
     * The constant COLUMN_NAME.
     */
    public static final String COLUMN_NAME = "name";
    /**
     * The constant TABLE_NAME.
     */
    public static final String TABLE_NAME = "name";
    public static final String ID_ANNOTATION = "javax.persistence.Id";
    public static final String JAKARTA_ID_ANNOTATION = "jakarta.persistence.Id";

    /**
     * Find entity class by mapper class optional.
     *
     * @param mapperClass the mapper class
     * @return the optional
     */
    public static Optional<PsiClass> findEntityClassByMapperClass(PsiClass mapperClass) {
        JavaPsiFacade instance = JavaPsiFacade.getInstance(mapperClass.getProject());
        PsiReferenceList extendsList = mapperClass.getExtendsList();
        if (extendsList != null) {
            @NotNull PsiJavaCodeReferenceElement[] referenceElements = extendsList.getReferenceElements();
            for (PsiJavaCodeReferenceElement referenceElement : referenceElements) {
                PsiReferenceParameterList parameterList = referenceElement.getParameterList();
                if (parameterList == null) {
                    continue;
                }
                Optional<PsiClass> found = findJpaEntityFromTypes(parameterList.getTypeArguments(), mapperClass, instance);
                if (found.isPresent()) {
                    return found;
                }
            }
        }
        for (PsiClassType superType : mapperClass.getExtendsListTypes()) {
            Optional<PsiClass> found = findJpaEntityFromTypes(superType.getParameters(), mapperClass, instance);
            if (found.isPresent()) {
                return found;
            }
        }
        return Optional.empty();
    }

    private static Optional<PsiClass> findJpaEntityFromTypes(PsiType[] typeArguments,
                                                              PsiClass mapperClass,
                                                              JavaPsiFacade instance) {
        for (PsiType type : typeArguments) {
            String canonicalText = type.getCanonicalText();
            // 当存在多个类型的时候, 排除主键类型. java/kotlin 开头的包
            if (StringUtils.isEmpty(canonicalText)
                || canonicalText.startsWith("java")
                || canonicalText.startsWith("kotlin")) {
                continue;
            }
            PsiClass entityClass = PsiUtil.resolveClassInClassTypeOnly(type);
            if (entityClass == null) {
                entityClass = instance.findClass(canonicalText, mapperClass.getResolveScope());
            }
            if (entityClass == null) {
                continue;
            }
            PsiAnnotation annotation = findPersistenceAnnotation(entityClass, JAKARTA_PERSISTENCE_TABLE, JAVAX_PERSISTENCE_TABLE);
            if (annotation == null) {
                continue;
            }
            return Optional.of(entityClass);
        }
        return Optional.empty();
    }

    protected static PsiAnnotation findPersistenceAnnotation(PsiClass psiClass, String jakartaFqn, String javaxFqn) {
        PsiAnnotation annotation = psiClass.getAnnotation(jakartaFqn);
        return annotation != null ? annotation : psiClass.getAnnotation(javaxFqn);
    }

    protected static PsiAnnotation findPersistenceAnnotation(PsiField field, String jakartaFqn, String javaxFqn) {
        PsiAnnotation annotation = field.getAnnotation(jakartaFqn);
        return annotation != null ? annotation : field.getAnnotation(javaxFqn);
    }

    protected Optional<String> getTableNameByJpa(PsiClass entityClass) {
        if (entityClass == null) {
            throw new IllegalArgumentException("无法确认实体类, 请尝试重新打开Mapper");
        }
        PsiAnnotation annotation = findPersistenceAnnotation(entityClass, JAKARTA_PERSISTENCE_TABLE, JAVAX_PERSISTENCE_TABLE);
        if (annotation == null) {
            return Optional.empty();
        }
        PsiAnnotationMemberValue originTable = annotation.findAttributeValue(TABLE_NAME);
        if (originTable == null) {
            return Optional.empty();
        }
        if (originTable instanceof PsiLiteralExpression expression) {
            Object val = expression.getValue();
            return val == null ? Optional.empty() : Optional.of(val.toString());
        }
        Object evaluated = JavaPsiFacade.getInstance(entityClass.getProject())
            .getConstantEvaluationHelper()
            .computeConstantExpression(originTable);
        return evaluated == null ? Optional.empty() : Optional.of(evaluated.toString());
    }

    /**
     * Gets column name by jpa or camel.
     *
     * @param field the field
     * @return the column name by jpa or camel
     */
    protected String getColumnNameByJpaOrCamel(PsiField field) {
        String columnName = null;
        // 根据jpa的方式修改列名
        PsiAnnotation annotation = findPersistenceAnnotation(field, JAKARTA_PERSISTENCE_COLUMN, JAVAX_PERSISTENCE_COLUMN);
        if (annotation != null) {
            PsiAnnotationMemberValue originFieldAnnotation = annotation.findAttributeValue(COLUMN_NAME);
            PsiConstantEvaluationHelper constantEvaluationHelper = JavaPsiFacade.getInstance(field.getProject()).getConstantEvaluationHelper();
            if (originFieldAnnotation != null) {
                Object value = constantEvaluationHelper.computeConstantExpression(originFieldAnnotation);
                if (value != null) {
                    columnName = value.toString();
                }
            }
        }
        // 驼峰转下划线
        if (columnName == null) {
            columnName = getUnderLineName(field.getName());
        }
        return columnName;
    }

    @NotNull
    private String getUnderLineName(String camelName) {
        String[] strings = StringUtils.splitByCharacterTypeCamelCase(camelName);
        return Arrays.stream(strings)
            .map(StringUtils::lowerCaseFirstChar)
            .collect(Collectors.joining("_"));
    }

    /**
     * Init data by camel list.
     *
     * @param entityClass the entity class
     * @return the list
     */
    protected List<TxField> initDataByCamel(PsiClass entityClass) {
        // 去除有 static, transient 标记的字段
        List<PsiField> psiFieldList = FieldUtil.getPsiFieldList(entityClass);
        return psiFieldList.stream()
            .filter(this::filterField)
            .map(field -> {
                TxField txField = new TxField();
                txField.setTipName(StringUtils.upperCaseFirstChar(field.getName()));
                txField.setFieldType(field.getType().getCanonicalText());

                String columnName = getColumnNameByJpaOrCamel(field);
                // 实体的字段名称
                txField.setFieldName(field.getName());

                // 表的列名
                txField.setColumnName(columnName);
                if (field.hasAnnotation(JAKARTA_ID_ANNOTATION) || field.hasAnnotation(ID_ANNOTATION)) {
                    txField.setPrimaryKey(true);
                }

                txField.setClassName(field.getContainingClass().getQualifiedName());
                Optional<String> jdbcTypeByJavaType = JdbcTypeUtils.findJdbcTypeByJavaType(field.getType().getCanonicalText());
                jdbcTypeByJavaType.ifPresent(txField::setJdbcType);
                return txField;
            }).collect(Collectors.toList());
    }

    /**
     * JPA 提示忽略静态字段
     *
     * @param field
     * @return
     */
    protected boolean filterField(PsiField field) {
        return !field.hasModifierProperty(PsiModifier.STATIC);
    }

}
