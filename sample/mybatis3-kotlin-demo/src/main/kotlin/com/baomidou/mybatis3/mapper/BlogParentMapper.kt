package com.baomidou.mybatis3.mapper

import com.baomidou.mybatis3.domain.Blog
import org.apache.ibatis.annotations.Param

interface BlogParentMapper {
    fun selectByAge(@Param("age") age: Int?): List<Blog>
}
