package com.baomidou.mybatis3.mapper

import com.baomidou.mybatis3.domain.Blog
import com.baomidou.mybatis3.domain.BlogAgeContentDTO
import com.baomidou.mybatis3.domain.BlogIdTitleDTO
import com.baomidou.mybatis3.domain.BlogTitleContentDTO
import com.baomidou.mybatisplus.core.mapper.BaseMapper
import com.baomidou.mybatisplus.core.metadata.IPage
import com.baomidou.mybatisplus.extension.plugins.pagination.Page
import org.apache.ibatis.annotations.MapKey
import org.apache.ibatis.annotations.Param

interface ExampleMapper : BaseMapper<Blog> {
    // 测试默认检测不爆红
    fun checkDefaultMethod() {}

    fun updateIdAndContentByAllFields(@Param("id") id: Long?, @Param("content") content: String?): Int

    fun selectIdAndTitleById(@Param("id") id: Long?): List<BlogIdTitleDTO>

    fun selectOneById(@Param("id") id: Long?): Blog?

    fun selectAgeAndContentById(@Param("id") id: Long?): List<BlogAgeContentDTO>

    fun insertAll(blog: Blog): Blog?

    fun selectTitleAndContentByTitle(@Param("title") title: String?): List<BlogTitleContentDTO>

    fun selectTitleAndContentById(@Param("id") id: Long?): List<BlogTitleContentDTO>

    fun selectByTitle(page: Page<Blog>, @Param("title") title: String?): IPage<Blog>

    @MapKey("id")
    fun selectCreateTimeByAge(@Param("blog") xxxx: Blog?, @Param("age") age: Int): Map<String, Blog>
}
