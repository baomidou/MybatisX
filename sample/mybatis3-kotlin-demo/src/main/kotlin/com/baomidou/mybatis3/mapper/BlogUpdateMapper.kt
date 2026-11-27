package com.baomidou.mybatis3.mapper

import com.baomidou.mybatis3.domain.Blog
import com.baomidou.mybatisplus.core.mapper.BaseMapper
import org.apache.ibatis.annotations.Param

interface BlogUpdateMapper : BaseMapper<Blog> {

    fun updateAgeAndContentByIdIn(
        @Param("age") age: Int?,
        @Param("content") content: String?,
        @Param("idList") idList: Collection<Long>
    ): Int

    fun updateAgeAndContentByIdNotIn(
        @Param("age") age: Int?,
        @Param("content") content: String?,
        @Param("idList") idList: Collection<Long>
    ): Int

    fun updateAgeAndContentByIdBetween(
        @Param("age") age: Int?,
        @Param("content") content: String?,
        @Param("beginId") beginId: Long?,
        @Param("endId") endId: Long?
    ): Int

    fun updateAgeAndContentByIdLike(
        @Param("age") age: Int?,
        @Param("content") content: String?,
        @Param("id") id: Long?
    ): Int

    fun updateAgeAndContentByTitleNotLike(
        @Param("age") age: Int?,
        @Param("content") content: String?,
        @Param("title") title: String?
    ): Int

    fun updateAgeAndContentByTitleStartWith(
        @Param("age") age: Int?,
        @Param("content") content: String?,
        @Param("title") title: String?
    ): Int

    fun updateAgeAndContentByTitleEndWith(
        @Param("age") age: Int?,
        @Param("content") content: String?,
        @Param("title") title: String?
    ): Int

    fun updateAgeAndContentByTitleContaining(
        @Param("age") age: Int?,
        @Param("content") content: String?,
        @Param("title") title: String?
    ): Int

    fun updateAgeAndContentByTitleIgnoreCase(
        @Param("age") age: Int?,
        @Param("content") content: String?,
        @Param("title") title: String?
    ): Int

    fun updateAgeAndContentByIdGreaterThan(
        @Param("age") age: Int?,
        @Param("content") content: String?,
        @Param("id") id: Long?
    ): Int

    fun updateAgeAndContentByIdGreaterThanEqual(
        @Param("age") age: Int?,
        @Param("content") content: String?,
        @Param("id") id: Long?
    ): Int

    fun updateAgeAndContentByIdIs(
        @Param("age") age: Int?,
        @Param("content") content: String?,
        @Param("id") id: Long?
    ): Int

    fun updateAgeByAgeAfter(@Param("age") age: Int?, @Param("oldAge") oldAge: Int?): Int

    /**
     * 当年龄为1时更新年龄和内容
     * @param content 内容
     * @param age 年龄
     * @return 更新的记录数
     */
    fun updateAgeAndContentByAgeTrue(@Param("age") age: Int?, @Param("content") content: String?): Int

    fun updateAgeAndContentByAgeFalse(@Param("age") age: Int?, @Param("content") content: String?): Int

    fun updateSelective(blog: Blog): Int
}
