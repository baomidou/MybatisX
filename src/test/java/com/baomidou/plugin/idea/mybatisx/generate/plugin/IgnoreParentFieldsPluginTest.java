package com.baomidou.plugin.idea.mybatisx.generate.plugin;

import org.junit.Assert;
import org.junit.Test;
import org.mybatis.generator.api.IntrospectedColumn;
import org.mybatis.generator.api.IntrospectedTable;
import org.mybatis.generator.api.Plugin;
import org.mybatis.generator.api.dom.java.Field;
import org.mybatis.generator.api.dom.java.FullyQualifiedJavaType;
import org.mybatis.generator.api.dom.java.Method;
import org.mybatis.generator.api.dom.java.TopLevelClass;
import org.mybatis.generator.codegen.mybatis3.IntrospectedTableMyBatis3Impl;
import org.mybatis.generator.config.Context;
import org.mybatis.generator.config.ModelType;

import java.util.Properties;

public class IgnoreParentFieldsPluginTest {

    @Test
    public void shouldIgnoreFieldAndAccessorsForCamelCaseParentField() {
        IgnoreParentFieldsPlugin plugin = new IgnoreParentFieldsPlugin();
        Properties props = new Properties();
        props.setProperty("parentFields", "id, createTime");
        props.setProperty("superClass", "com.example.BaseEntity");
        plugin.setProperties(props);

        Context context = new Context(ModelType.FLAT);
        IntrospectedTable table = new IntrospectedTableMyBatis3Impl();
        table.setContext(context);
        TopLevelClass topLevelClass = new TopLevelClass(new FullyQualifiedJavaType("com.example.User"));

        IntrospectedColumn col = new IntrospectedColumn();
        col.setContext(context);
        col.setActualColumnName("create_time");
        col.setJavaProperty("createTime");

        Field field = new Field("createTime", new FullyQualifiedJavaType("java.time.LocalDateTime"));
        Method getter = new Method("getCreateTime");
        Method setter = new Method("setCreateTime");

        Assert.assertFalse(plugin.modelFieldGenerated(field, topLevelClass, col, table, Plugin.ModelClassType.BASE_RECORD));
        Assert.assertFalse(plugin.modelGetterMethodGenerated(getter, topLevelClass, col, table, Plugin.ModelClassType.BASE_RECORD));
        Assert.assertFalse(plugin.modelSetterMethodGenerated(setter, topLevelClass, col, table, Plugin.ModelClassType.BASE_RECORD));
    }

    @Test
    public void shouldHandleEmptyAndNullPropertiesSafely() {
        IgnoreParentFieldsPlugin plugin = new IgnoreParentFieldsPlugin();
        plugin.setProperties(new Properties());

        TopLevelClass topLevelClass = new TopLevelClass(new FullyQualifiedJavaType("com.example.User"));
        IntrospectedTable table = new IntrospectedTableMyBatis3Impl();
        Field field = new Field("name", FullyQualifiedJavaType.getStringInstance());
        IntrospectedColumn col = new IntrospectedColumn();
        col.setActualColumnName("name");
        col.setJavaProperty("name");

        Assert.assertTrue(plugin.modelFieldGenerated(field, topLevelClass, col, table, Plugin.ModelClassType.BASE_RECORD));
        Assert.assertTrue(plugin.modelExampleClassGenerated(topLevelClass, table));
        Assert.assertTrue(topLevelClass.getSuperClass().isEmpty());
    }
}
