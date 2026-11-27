package com.baomidou.mybatis3.mapper

import com.baomidou.mybatis3.domain.JpaBlog
import org.apache.ibatis.annotations.Delete
import org.apache.ibatis.annotations.Insert
import org.apache.ibatis.annotations.Param
import org.apache.ibatis.annotations.Select
import org.apache.ibatis.annotations.Update

/**
 * @Entity com.baomidou.mybatis3.domain.JpaBlog
 */
interface BlogAnnotationMapper {

    @Select(
        "<script>" +
            "select id ,title ,content ,money ,age ,create_time as createTime from t_blog" +
            "<where>" +
            "<if test=\"id != null\">" +
            "id = #{id,jdbcType=NUMERIC}" +
            "</if>" +
            "</where>" +
            "</script>"
    )
    fun selectOneById(@Param("id") id: Long?): JpaBlog?

    @Update(
        "<script>" +
            "update t_blog" +
            " set title = #{title,jdbcType=VARCHAR}" +
            "<where>" +
            "<if test=\"id != null\">" +
            "id = #{id,jdbcType=NUMERIC}" +
            "</if>" +
            "</where>" +
            "</script>"
    )
    fun updateTitleById(@Param("title") title: String?, @Param("id") id: Long?): Int

    @Update(
        "<script>" +
            "update t_blog" +
            " set title = #{title,jdbcType=VARCHAR}," +
            " content = #{content,jdbcType=VARCHAR}" +
            "<where>" +
            "id = #{id,jdbcType=NUMERIC}" +
            " AND title = #{oldtitle,jdbcType=VARCHAR}" +
            "</where>" +
            "</script>"
    )
    fun updateTitleAndContentByIdAndTitle(
        @Param("title") title: String?,
        @Param("content") content: String?,
        @Param("id") id: Long?,
        @Param("oldtitle") oldtitle: String?
    ): Int

    @Delete(
        "<script>" +
            "delete from t_blog" +
            "<where>" +
            "<if test=\"id != null\">" +
            "id = #{id,jdbcType=NUMERIC}" +
            "</if>" +
            "</where>" +
            "</script>"
    )
    fun delById(@Param("id") id: Long?): Int

    @Insert(
        "<script>" +
            "insert into t_blog" +
            "<trim prefix=\"(\" suffix=\")\" suffixOverrides=\",\"><if test=\"id != null\">id,</if>" +
            "<if test=\"title != null\">title,</if>" +
            "<if test=\"content != null\">content,</if>" +
            "<if test=\"money != null\">money,</if>" +
            "<if test=\"age != null\">age,</if>" +
            "<if test=\"createTime != null\">create_time,</if></trim>" +
            "values" +
            "<trim prefix=\"(\" suffix=\")\" suffixOverrides=\",\"><if test=\"id != null\">#{id,jdbcType=NUMERIC},</if>" +
            "<if test=\"title != null\">#{title,jdbcType=VARCHAR},</if>" +
            "<if test=\"content != null\">#{content,jdbcType=VARCHAR},</if>" +
            "<if test=\"money != null\">#{money,jdbcType=DECIMAL},</if>" +
            "<if test=\"age != null\">#{age,jdbcType=NUMERIC},</if>" +
            "<if test=\"createTime != null\">#{createTime,jdbcType=TIMESTAMP},</if>" +
            "</trim>" +
            "</script>"
    )
    fun insertSelective(jpaBlog: JpaBlog): Int
}
