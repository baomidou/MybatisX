package com.baomidou.mybatis3.mapper

import com.baomidou.mybatis3.domain.Blog
import com.baomidou.mybatisplus.core.mapper.BaseMapper
import org.apache.ibatis.annotations.Param
import org.apache.ibatis.annotations.ResultMap
import org.apache.ibatis.annotations.Select

interface BlogScriptMapper : BaseMapper<Blog> {

    @Select("select * from t_blog where age = #{age,jdbcType=NUMERIC}")
    @ResultMap("BaseResultMap")
    fun selectAllByAge(@Param("age") age: Int?): List<Blog>

    @Select(
        "<script>" +
            "select * from t_blog" +
            " <where>" +
            "<if test=\"title!=null\">" +
            " title = #{title,jdbcType=NUMERIC}" +
            "</if>" +
            "</where>" +
            "</script>"
    )
    @ResultMap("BaseResultMap")
    fun selectAllByTitle(@Param("title") title: String?): List<Blog>
}
