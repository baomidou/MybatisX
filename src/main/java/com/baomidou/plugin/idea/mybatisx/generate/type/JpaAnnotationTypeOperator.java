package com.baomidou.plugin.idea.mybatisx.generate.type;

import org.mybatis.generator.api.IntrospectedColumn;
import org.mybatis.generator.api.IntrospectedTable;
import org.mybatis.generator.api.dom.java.Field;
import org.mybatis.generator.api.dom.java.FullyQualifiedJavaType;
import org.mybatis.generator.api.dom.java.TopLevelClass;
import org.mybatis.generator.config.GeneratedKey;
import org.mybatis.generator.internal.util.StringUtility;

public class JpaAnnotationTypeOperator implements AnnotationTypeOperator {
    public static final String JAVAX_PERSISTENCE_PACKAGE = "javax.persistence";
    public static final String JAKARTA_PERSISTENCE_PACKAGE = "jakarta.persistence";

    private final String persistencePackage;

    public JpaAnnotationTypeOperator() {
        this(JAVAX_PERSISTENCE_PACKAGE);
    }

    public JpaAnnotationTypeOperator(String persistencePackage) {
        this.persistencePackage = JAKARTA_PERSISTENCE_PACKAGE.equals(persistencePackage)
            ? JAKARTA_PERSISTENCE_PACKAGE
            : JAVAX_PERSISTENCE_PACKAGE;
    }

    @Override
    public void addModelClassComment(TopLevelClass topLevelClass, IntrospectedTable introspectedTable) {
        topLevelClass.addImportedType(new FullyQualifiedJavaType(persistencePackage + ".Table"));
        topLevelClass.addImportedType(new FullyQualifiedJavaType(persistencePackage + ".Id"));
        topLevelClass.addImportedType(new FullyQualifiedJavaType(persistencePackage + ".Column"));
        topLevelClass.addImportedType(new FullyQualifiedJavaType(persistencePackage + ".GeneratedValue"));
        topLevelClass.addImportedType(new FullyQualifiedJavaType(persistencePackage + ".GenerationType"));
        topLevelClass.addAnnotation("@Table(name=\"" + introspectedTable.getFullyQualifiedTableNameAtRuntime() + "\")");
    }

    @Override
    public void addFieldComment(Field field, IntrospectedTable introspectedTable, IntrospectedColumn introspectedColumn) {
        for (IntrospectedColumn column : introspectedTable.getPrimaryKeyColumns()) {
            if (introspectedColumn == column) {
                field.addAnnotation("@Id");
                break;
            }
        }
        GeneratedKey generatedKey = introspectedTable.getTableConfiguration().getGeneratedKey();
        if (introspectedColumn.isIdentity()) {
            if (generatedKey != null && "JDBC".equals(generatedKey.getRuntimeSqlStatement())) {
                field.addAnnotation("@GeneratedValue(generator = \"JDBC\")");
            } else {
                field.addAnnotation("@GeneratedValue(strategy = GenerationType.IDENTITY)");
            }
        } else if (introspectedColumn.isSequenceColumn() && generatedKey != null) {
            field.addAnnotation("@SequenceGenerator(name=\"\",sequenceName=\"" + generatedKey.getRuntimeSqlStatement() + "\")");
        }

        String column = introspectedColumn.getActualColumnName();
        if (StringUtility.stringContainsSpace(column) || introspectedTable.getTableConfiguration().isAllColumnDelimitingEnabled()) {
            column = introspectedColumn.getContext().getBeginningDelimiter()
                + column
                + introspectedColumn.getContext().getEndingDelimiter();
        }
        if (!column.equals(introspectedColumn.getJavaProperty())) {
            field.addAnnotation("@Column(name = \"" + column + "\")");
        }
    }

    @Override
    public void addSerialVersionUIDAnnotation(Field field, IntrospectedTable introspectedTable) {

    }

}
