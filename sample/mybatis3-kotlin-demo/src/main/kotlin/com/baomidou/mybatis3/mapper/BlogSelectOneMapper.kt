package com.baomidou.mybatis3.mapper

import com.baomidou.mybatis3.domain.Blog
import com.baomidou.mybatisplus.core.mapper.BaseMapper
import org.apache.ibatis.annotations.Param
import java.util.Date

interface BlogSelectOneMapper : BaseMapper<Blog> {

    fun selectOneById(@Param("id") id: Long?): Blog?

    // 假设 title 是唯一索引
    fun selectOneByTitle(@Param("title") title: String?): Blog?

    // 假设 content + age 是联合唯一索引
    fun selectOneByContentAndAge(@Param("content") content: String?, @Param("age") age: Int?): Blog?

    fun selectAllByTitle(@Param("title") title: String?): List<Blog>

    fun selectAllByCreateTimeBetween(
        @Param("beginCreateTime") beginCreateTime: Date?,
        @Param("endCreateTime") endCreateTime: Date?
    ): List<Blog>

    fun selectTitleById(@Param("id") id: Long?): List<String>
}
