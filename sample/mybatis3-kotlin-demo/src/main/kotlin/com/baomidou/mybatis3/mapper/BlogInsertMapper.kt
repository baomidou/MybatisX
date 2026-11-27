package com.baomidou.mybatis3.mapper

import com.baomidou.mybatis3.domain.Blog
import com.baomidou.mybatisplus.core.mapper.BaseMapper
import org.apache.ibatis.annotations.Param

/**
 * insert 只支持这三种提示和代码生成
 */
interface BlogInsertMapper : BaseMapper<Blog> {

    fun insertSelective(blog: Blog): Int

    fun insertBatch(@Param("blogCollection") blogCollection: Collection<Blog>): Int

    fun insertAll(blog: Blog): Int

    /* oracle 的批量插入 */
    fun insertBatchWithUnion(@Param("blogCollection") blogCollection: Collection<Blog>): Int

    /* oracle 的批量插入 */
    fun insertBatchWithAll(@Param("blogCollection") blogCollection: Collection<Blog>): Int
}
