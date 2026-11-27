package com.baomidou.mybatis3.mapper

import org.apache.ibatis.annotations.Param

/**
 * 支持以 resultMap 的形式提示
 */
interface BlogResultTypeMapper {

    /* 基础类型验证 */
    fun countByAge(@Param("age") age: Int?): Byte?

    fun countByAgeA(@Param("age") age: Int?): Short?

    fun countByAgeB(@Param("age") age: Int?): Boolean?

    fun countByAgeC(@Param("age") age: Int?): Int?

    fun countByAgeD(@Param("age") age: Int?): Long?

    fun countByAgeE(@Param("age") age: Int?): Float?

    fun countByAgeF(@Param("age") age: Int?): Double?

    /* 数组类型的验证 */
    fun selectBlobTextById(id: Int): ByteArray?
}
