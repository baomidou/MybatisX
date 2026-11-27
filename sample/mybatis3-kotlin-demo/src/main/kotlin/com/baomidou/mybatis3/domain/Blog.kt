package com.baomidou.mybatis3.domain

import com.baomidou.mybatisplus.annotation.TableField
import com.baomidou.mybatisplus.annotation.TableId
import com.baomidou.mybatisplus.annotation.TableName
import java.math.BigDecimal
import java.util.Date

@TableName("t_blog")
data class Blog(
    /**
     * 单个id
     */
    @TableId("id")
    var id: Long? = null,
    /**
     * 标题
     */
    var title: String? = null,
    /**
     * 内容
     */
    var content: String? = null,
    /**
     * 金额
     */
    var money: BigDecimal? = null,
    /**
     * 年龄
     */
    var age: Int? = null,
    /**
     * 创建时间
     */
    @TableField("create_time")
    var createTime: Date? = null,
    /**
     * 大文本
     */
    @TableField("blob_text")
    var blobText: ByteArray? = null,
    /**
     * 对象数组
     */
    var objects: Array<JpaBlog>? = null,
    /**
     * List的Id
     */
    var ids: List<Int>? = null
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false

        other as Blog

        if (id != other.id) return false
        if (title != other.title) return false
        if (content != other.content) return false
        if (money != other.money) return false
        if (age != other.age) return false
        if (createTime != other.createTime) return false
        if (!blobText.contentEquals(other.blobText)) return false
        if (!objects.contentEquals(other.objects)) return false
        if (ids != other.ids) return false

        return true
    }

    override fun hashCode(): Int {
        var result = id?.hashCode() ?: 0
        result = 31 * result + (title?.hashCode() ?: 0)
        result = 31 * result + (content?.hashCode() ?: 0)
        result = 31 * result + (money?.hashCode() ?: 0)
        result = 31 * result + (age ?: 0)
        result = 31 * result + (createTime?.hashCode() ?: 0)
        result = 31 * result + (blobText?.contentHashCode() ?: 0)
        result = 31 * result + (objects?.contentHashCode() ?: 0)
        result = 31 * result + (ids?.hashCode() ?: 0)
        return result
    }
}
