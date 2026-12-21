package com.baomidou.plugin.idea.mybatisx.generate.type;

import org.junit.Assert;
import org.junit.Test;
import org.mybatis.generator.api.IntrospectedColumn;
import org.mybatis.generator.api.IntrospectedTable;
import org.mybatis.generator.api.dom.java.Field;
import org.mybatis.generator.api.dom.java.FullyQualifiedJavaType;
import org.mybatis.generator.api.dom.java.TopLevelClass;
import org.mybatis.generator.codegen.mybatis3.IntrospectedTableMyBatis3Impl;
import org.mybatis.generator.config.Context;
import org.mybatis.generator.config.GeneratedKey;
import org.mybatis.generator.config.ModelType;
import org.mybatis.generator.config.TableConfiguration;

public class JpaAnnotationTypeOperatorTest {

    @Test
    public void shouldUseJakartaPersistenceForSpringBoot3() {
        AnnotationTypeOperator operator = AnnotationTypeOperatorFactory.findByType(
            "JPA", JpaAnnotationTypeOperator.JAKARTA_PERSISTENCE_PACKAGE);
        TopLevelClass topLevelClass = new TopLevelClass(new FullyQualifiedJavaType("com.example.User"));
        IntrospectedTable table = createTable();

        operator.addModelClassComment(topLevelClass, table);

        Assert.assertTrue(topLevelClass.getImportedTypes().stream()
            .anyMatch(t -> "jakarta.persistence.Table".equals(t.getFullyQualifiedName())));
        Assert.assertTrue(topLevelClass.getImportedTypes().stream()
            .anyMatch(t -> "jakarta.persistence.GenerationType".equals(t.getFullyQualifiedName())));
        Assert.assertFalse(topLevelClass.getImportedTypes().stream()
            .anyMatch(t -> t.getFullyQualifiedName().startsWith("javax.persistence")));

        Field idField = new Field("id", new FullyQualifiedJavaType("java.lang.Long"));
        IntrospectedColumn idColumn = table.getPrimaryKeyColumns().get(0);
        operator.addFieldComment(idField, table, idColumn);
        Assert.assertTrue(idField.getAnnotations().contains("@Id"));
        Assert.assertTrue(idField.getAnnotations().contains("@GeneratedValue(strategy = GenerationType.IDENTITY)"));
    }

    @Test
    public void shouldKeepJavaxPersistenceByDefault() {
        AnnotationTypeOperator operator = AnnotationTypeOperatorFactory.findByType("JPA");
        TopLevelClass topLevelClass = new TopLevelClass(new FullyQualifiedJavaType("com.example.User"));
        IntrospectedTable table = createTable();

        operator.addModelClassComment(topLevelClass, table);

        Assert.assertTrue(topLevelClass.getImportedTypes().stream()
            .anyMatch(t -> "javax.persistence.Table".equals(t.getFullyQualifiedName())));
        Assert.assertTrue(topLevelClass.getImportedTypes().stream()
            .anyMatch(t -> "javax.persistence.Id".equals(t.getFullyQualifiedName())));
    }

    private IntrospectedTable createTable() {
        Context context = new Context(ModelType.FLAT);
        TableConfiguration tc = new TableConfiguration(context);
        tc.setTableName("sys_user");
        tc.setGeneratedKey(new GeneratedKey("id", "MySql", true, null));

        IntrospectedTableMyBatis3Impl table = new IntrospectedTableMyBatis3Impl();
        table.setContext(context);
        table.setTableConfiguration(tc);
        table.setFullyQualifiedTable(new org.mybatis.generator.api.FullyQualifiedTable(
            null, null, "sys_user", "User", null, false, null, null, null, false, null, context));

        IntrospectedColumn col = new IntrospectedColumn();
        col.setContext(context);
        col.setActualColumnName("id");
        col.setJavaProperty("id");
        col.setIdentity(true);
        table.addColumn(col);
        table.addPrimaryKeyColumn("id");
        return table;
    }
}
