package com.baomidou.mybatis3.mapper

import com.baomidou.mybatis3.domain.Blog
import com.baomidou.mybatisplus.core.mapper.BaseMapper
import org.apache.ibatis.annotations.Param

interface BlogDeleteMapper : BaseMapper<Blog> {

    fun delById(id: Long?): Int

    fun delByIdAndAgeAfter(@Param("id") id: Long?, @Param("age") age: Int?): Int

    fun delByIdIn(@Param("idList") idList: Collection<Long>): Int

    fun delByIdNotIn(@Param("idList") idList: Collection<Long>): Int

    fun delByIdBetween(@Param("beginId") beginId: Long?, @Param("endId") endId: Long?): Int

    fun delByTitleLike(@Param("title") title: String?): Int

    fun delByTitleNotLike(@Param("title") title: String?): Int

    fun delByTitleStartWith(@Param("title") title: String?): Int

    fun delByTitleEndWith(@Param("title") title: String?): Int

    fun delByTitleContaining(@Param("title") title: String?): Int

    fun delByAgeTrue(): Int

    fun delByAgeFalse(): Int

    fun delByTitleIgnoreCase(@Param("title") title: String?): Int

    fun delByTitleIs(@Param("title") title: String?): Int

    fun delByIdGreaterThan(@Param("id") id: Long?): Int

    fun delByIdGreaterThanEqual(@Param("id") id: Long?): Int

    fun delByIdLessThan(@Param("id") id: Long?): Int

    // 测试用的,不是生成的
    fun deleteAll(): Int
}
