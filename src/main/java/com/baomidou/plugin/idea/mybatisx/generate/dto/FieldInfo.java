package com.baomidou.plugin.idea.mybatisx.generate.dto;

import lombok.Getter;
import org.mybatis.generator.api.IntrospectedColumn;
import org.mybatis.generator.api.dom.java.FullyQualifiedJavaType;

/**
 * 字段信息
 */
@Getter
public class FieldInfo {
    /**
     * 字段名称
     */
    private String fieldName;
    /**
     * 列名称
     */
    private String columnName;
    /**
     * 列实际限制的长度
     */
    private int columnLength;
    /**
     * 列的精度
     */
    private int columnScale;
    /**
     * java 字段类型是不是数组类型, 用于排除导入
     */
    private boolean columnIsArray;
    /**
     * java类型短名称
     */
    private String shortTypeName;
    /**
     * java类型的长名称, 用于导入
     */
    private String fullTypeName;
    /**
     * 字段注释
     */
    private String remark;
    /**
     * jdbcType 的值
     */
    private String jdbcType;

    /**
     * 是否允许为空
     */
    private boolean nullable;
    /**
     * 是否自增
     */
    private boolean autoIncrement;
    /**
     * 是否为主键
     */
    private boolean primaryKey;
    /**
     * Kotlin 类型短名称（如 Int, Long, String, ByteArray, Any）
     */
    private String kotlinTypeName;

    public static FieldInfo build(IntrospectedColumn introspectedColumn) {
        return build(introspectedColumn, false);
    }

    public static FieldInfo build(IntrospectedColumn introspectedColumn, boolean primaryKey) {
        FieldInfo fieldInfo = new FieldInfo();
        fieldInfo.fieldName = introspectedColumn.getJavaProperty();
        fieldInfo.columnName = introspectedColumn.getActualColumnName();
        fieldInfo.jdbcType = introspectedColumn.getJdbcTypeName();
        fieldInfo.columnLength = introspectedColumn.getLength();
        fieldInfo.columnScale = introspectedColumn.getScale();
        FullyQualifiedJavaType fullyQualifiedJavaType = introspectedColumn.getFullyQualifiedJavaType();
        fieldInfo.shortTypeName = fullyQualifiedJavaType.getShortName();
        fieldInfo.fullTypeName = fullyQualifiedJavaType.getFullyQualifiedName();
        fieldInfo.columnIsArray = fullyQualifiedJavaType.isArray();
        fieldInfo.kotlinTypeName = toKotlinTypeName(fullyQualifiedJavaType);
        fieldInfo.remark = introspectedColumn.getRemarks();
        fieldInfo.nullable = introspectedColumn.isNullable();
        fieldInfo.autoIncrement = introspectedColumn.isAutoIncrement();
        fieldInfo.primaryKey = primaryKey;
        return fieldInfo;
    }

    public static String toKotlinTypeName(FullyQualifiedJavaType javaType) {
        if (javaType == null) {
            return "Any";
        }
        String fqName = javaType.getFullyQualifiedName();
        if (javaType.isArray()) {
            return switch (fqName) {
                case "byte[]" -> "ByteArray";
                case "int[]" -> "IntArray";
                case "long[]" -> "LongArray";
                case "short[]" -> "ShortArray";
                case "float[]" -> "FloatArray";
                case "double[]" -> "DoubleArray";
                case "boolean[]" -> "BooleanArray";
                case "char[]" -> "CharArray";
                default -> {
                    String shortName = javaType.getShortName();
                    String elementType = shortName.endsWith("[]")
                        ? shortName.substring(0, shortName.length() - 2)
                        : shortName;
                    yield "Array<" + mapScalarToKotlin(elementType, elementType) + ">";
                }
            };
        }
        return mapScalarToKotlin(fqName, javaType.getShortName());
    }

    private static String mapScalarToKotlin(String fqName, String shortName) {
        return switch (fqName) {
            case "java.lang.Integer", "int", "Integer" -> "Int";
            case "java.lang.Long", "long" -> "Long";
            case "java.lang.Short", "short" -> "Short";
            case "java.lang.Byte", "byte" -> "Byte";
            case "java.lang.Float", "float" -> "Float";
            case "java.lang.Double", "double" -> "Double";
            case "java.lang.Boolean", "boolean" -> "Boolean";
            case "java.lang.Character", "char", "Character" -> "Char";
            case "java.lang.String" -> "String";
            case "java.lang.Object", "Object" -> "Any";
            default -> shortName;
        };
    }

}
