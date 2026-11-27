package com.baomidou.mybatis3.mapper

import com.baomidou.mybatis3.domain.Blog
import org.apache.ibatis.annotations.Param

interface BlogTipMapper {
    /**
     * @param id 主键id
     * @return 博客名称
     */
    fun selectByKey(@Param("id") id: Long?): Blog?

    /**
     * 通过id更新
     * @param blog blog请求对象
     * @return 更新的行数
     */
    fun updateById(@Param("blog") blog: Blog): Int
}
