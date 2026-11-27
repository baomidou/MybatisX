package com.baomidou.mybatis3.mapper

import com.baomidou.mybatis3.domain.BlogSetterDO
import org.apache.ibatis.annotations.Param

/**
 * insert 只支持这三种提示和代码生成
 */
interface BlogSetterMapper {
    fun selectOneById(@Param("id") id: Int?): BlogSetterDO?
}
