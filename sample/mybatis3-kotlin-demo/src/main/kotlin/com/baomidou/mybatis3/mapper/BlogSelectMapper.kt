package com.baomidou.mybatis3.mapper

import com.baomidou.mybatis3.domain.Blog
import com.baomidou.mybatisplus.core.mapper.BaseMapper
import org.apache.ibatis.annotations.Param

interface BlogSelectMapper : BaseMapper<Blog> {

    fun selectByIdAndAgeAfter(@Param("id") id: Long?, @Param("age") age: Int?): List<Blog>

    fun selectByIdIn(@Param("idList") idList: Collection<Long>): List<Blog>

    fun selectByIdNotIn(@Param("idList") idList: Collection<Long>): List<Blog>

    fun selectByAgeBetween(@Param("beginAge") beginAge: Int?, @Param("endAge") endAge: Int?): List<Blog>

    fun selectByIdLike(@Param("id") id: Long?): List<Blog>

    fun selectByIdNotLike(@Param("id") id: Long?): List<Blog>

    fun selectByIdStartWith(@Param("id") id: Long?): List<Blog>

    fun selectByTitleEndWith(@Param("title") title: String?): List<Blog>

    fun selectByTitleContaining(@Param("title") title: String?): List<Blog>

    fun selectByAgeTrue(): List<Blog>

    fun selectByAgeFalse(): List<Blog>

    fun selectByTitleIgnoreCase(@Param("title") title: String?): List<Blog>

    fun selectByAgeGreaterThan(@Param("age") age: Int?): List<Blog>

    fun selectByAgeGreaterThanEqual(@Param("age") age: Int?): List<Blog>

    fun selectByAgeLessThan(@Param("age") age: Int?): List<Blog>

    fun selectByAgeLessThanEqual(@Param("age") age: Int?): List<Blog>

    fun selectByAgeIs(@Param("age") age: Int?): List<Blog>

    fun selectByAgeAndTitle(@Param("age") age: Int?, @Param("title") title: String?): List<Blog>

    fun selectIdAndTitleAndCreateTimeAndContentById(@Param("id") id: Long?): List<Blog>
}
