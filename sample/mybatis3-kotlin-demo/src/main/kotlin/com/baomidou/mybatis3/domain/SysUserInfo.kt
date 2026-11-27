package com.baomidou.mybatis3.domain

import com.baomidou.mybatisplus.annotation.IdType
import com.baomidou.mybatisplus.annotation.TableId
import com.baomidou.mybatisplus.annotation.TableName

@TableName("sys_user_info")
data class SysUserInfo(
    @TableId(type = IdType.ASSIGN_ID)
    var id: String? = null
)
