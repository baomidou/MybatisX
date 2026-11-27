package com.baomidou.mybatis3.mapper

import com.baomidou.mybatis3.domain.Blog
import org.apache.ibatis.annotations.Param
import org.apache.ibatis.annotations.ResultMap
import org.apache.ibatis.annotations.Select

interface BlogChildBMapper : BlogParentMapper {

    @ResultMap("BaseResultMap")
    @Select(
        """
        <script>
        select age
        from t_blog
        <where>
        <if test="id != null">
        id = #{id,jdbcType=NUMERIC}
        </if>
        </where>
        </script>"""
    )
    fun selectAgeById(@Param("id") id: Long?): List<Blog>
}
