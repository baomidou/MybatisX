package com.baomidou.plugin.idea.mybatisx.generate.plugin;

import com.baomidou.plugin.idea.mybatisx.util.StringUtils;
import org.mybatis.generator.api.IntrospectedColumn;
import org.mybatis.generator.api.IntrospectedTable;
import org.mybatis.generator.api.PluginAdapter;
import org.mybatis.generator.api.dom.java.Field;
import org.mybatis.generator.api.dom.java.Method;
import org.mybatis.generator.api.dom.java.TopLevelClass;

import java.util.List;
import java.util.stream.Stream;

public class IgnoreParentFieldsPlugin extends PluginAdapter {

    public IgnoreParentFieldsPlugin() {

    }


    @Override
    public boolean validate(List<String> warnings) {
        return true;
    }


    @Override
    public boolean modelFieldGenerated(Field field, TopLevelClass topLevelClass, IntrospectedColumn introspectedColumn, IntrospectedTable introspectedTable, ModelClassType modelClassType) {
        String fieldName = field != null ? field.getName() : null;
        String columnName = introspectedColumn != null ? introspectedColumn.getActualColumnName() : null;
        return noneMatch(fieldName) && noneMatch(columnName);
    }

    private boolean noneMatch(String name) {
        if (StringUtils.isBlank(name) || getProperties() == null) {
            return true;
        }
        String parentFields = getProperties().getProperty("parentFields");
        if (StringUtils.isBlank(parentFields)) {
            return true;
        }
        String[] splitArray = StringUtils.split(parentFields, ",");
        if (splitArray == null || splitArray.length == 0) {
            return true;
        }
        return Stream.of(splitArray).noneMatch(item -> item.trim().equals(name));
    }


    @Override
    public boolean modelSetterMethodGenerated(Method method, TopLevelClass topLevelClass, IntrospectedColumn introspectedColumn, IntrospectedTable introspectedTable, ModelClassType modelClassType) {
        return noneMatchColumn(introspectedColumn);
    }

    @Override
    public boolean modelGetterMethodGenerated(Method method, TopLevelClass topLevelClass, IntrospectedColumn introspectedColumn, IntrospectedTable introspectedTable, ModelClassType modelClassType) {
        return noneMatchColumn(introspectedColumn);
    }

    private boolean noneMatchColumn(IntrospectedColumn introspectedColumn) {
        if (introspectedColumn == null) {
            return true;
        }
        return noneMatch(introspectedColumn.getJavaProperty()) && noneMatch(introspectedColumn.getActualColumnName());
    }


    @Override
    public boolean modelExampleClassGenerated(TopLevelClass topLevelClass, IntrospectedTable introspectedTable) {
        String superClass = getProperties() != null ? getProperties().getProperty("superClass") : null;
        if (StringUtils.isNotBlank(superClass)) {
            topLevelClass.setSuperClass(superClass);
        }
        return true;
    }
}
