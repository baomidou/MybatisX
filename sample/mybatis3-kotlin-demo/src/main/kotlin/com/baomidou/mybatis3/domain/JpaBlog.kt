package com.baomidou.mybatis3.domain

import java.math.BigDecimal
import java.util.Date
import javax.persistence.Column
import javax.persistence.Id
import javax.persistence.Table

@Table(name = "t_blog")
open class JpaBlog(
    /**
     * id
     */
    @Id
    var id: Long? = null,
    /**
     * 标题
     */
    var title: String? = null,
    var content: String? = null,
    var money: BigDecimal? = null,
    var age: Int? = null,
    @Column(name = "create_time")
    override var createTime: Date? = null
) : ParentDTO() {
    companion object {
        /**
         * 用于测试忽略静态字段
         */
        private const val serialVersionUID = 1L
    }
}
