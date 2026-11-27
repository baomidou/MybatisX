package com.baomidou.mybatis3.domain

import java.util.Date

open class ParentDTO(
    open var createTime: Date? = null,
    open var updateTime: Date? = null
) {
    companion object {
        /**
         * 用于测试忽略静态字段
         */
        private const val serialVersionUID = 1L
    }
}
