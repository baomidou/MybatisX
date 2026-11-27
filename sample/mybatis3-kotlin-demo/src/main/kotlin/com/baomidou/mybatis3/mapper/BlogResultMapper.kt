package com.baomidou.mybatis3.mapper

import com.baomidou.mybatis3.domain.Blog
import org.apache.ibatis.annotations.Param
import java.util.Date

/**
 * 支持以 resultMap 的形式提示
 */
interface BlogResultMapper {

    /**
     * 测试一长串的提示性能
     */
    fun selectAllByAgeAndTitleContainingAndCreateTimeBetweenAndIdInOrderByCreateTimeDesc(
        @Param("age") age: Int?,
        @Param("title") title: String?,
        @Param("beginCreateTime") beginCreateTime: Date?,
        @Param("endCreateTime") endCreateTime: Date?,
        @Param("idList") idList: Collection<Long>
    ): List<Blog>
}
