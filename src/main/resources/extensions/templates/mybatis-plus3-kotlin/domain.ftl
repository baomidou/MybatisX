package ${domain.packageName}

import com.baomidou.mybatisplus.annotation.IdType
import com.baomidou.mybatisplus.annotation.TableField
import com.baomidou.mybatisplus.annotation.TableId
import com.baomidou.mybatisplus.annotation.TableName
<#list tableClass.importList as fieldType>
import ${fieldType}
</#list>
import java.io.Serializable

/**
 * ${tableClass.remark!}
 * @TableName ${tableClass.tableName}
 */
@TableName(value = "${tableClass.tableName}")
<#if tableClass.allFields?has_content>data </#if>class ${tableClass.shortClassName}(
<#list tableClass.allFields as field>
<#if field.remark?has_content>
    /**
     * ${field.remark}
     */
</#if>
<#if field.primaryKey>
    @TableId<#if field.autoIncrement>(type = IdType.AUTO)</#if>
<#else>
    @TableField(value = "${field.columnName}")
</#if>
    var ${field.fieldName}: ${field.kotlinTypeName}? = null<#sep>,</#sep>
</#list>
) : Serializable
