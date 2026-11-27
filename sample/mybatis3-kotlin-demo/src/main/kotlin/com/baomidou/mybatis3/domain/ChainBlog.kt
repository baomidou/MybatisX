package com.baomidou.mybatis3.domain

import com.baomidou.mybatisplus.annotation.TableField
import com.baomidou.mybatisplus.annotation.TableId
import com.baomidou.mybatisplus.annotation.TableName
import java.math.BigDecimal
import java.util.Date

@TableName("t_blog")
data class ChainBlog(
    @TableId("id")
    var id: Long? = null,
    var title: String? = null,
    var content: String? = null,
    var money: BigDecimal? = null,
    var age: Int? = null,
    @TableField("create_time")
    var createTime: Date? = null
)
