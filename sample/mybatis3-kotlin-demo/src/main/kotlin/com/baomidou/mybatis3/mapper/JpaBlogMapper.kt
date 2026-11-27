package com.baomidou.mybatis3.mapper

import com.baomidou.mybatis3.domain.JpaBlog
import org.apache.ibatis.annotations.Param

interface JpaBlogMapper : CustomBaseMapper<Int, JpaBlog> {

    fun selectByIdAndTitle(@Param("id") id: Long?, @Param("title") title: String?): List<JpaBlog>

    fun selectByAgeAndContentOrderByAge(@Param("age") age: Int?, @Param("content") content: String?): List<JpaBlog>

    fun updateSelective(jpaBlog: JpaBlog): Int
}
