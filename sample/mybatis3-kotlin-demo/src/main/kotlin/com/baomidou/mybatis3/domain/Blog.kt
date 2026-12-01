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
)
