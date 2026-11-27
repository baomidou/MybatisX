package com.baomidou.mybatis3.provider

import org.apache.ibatis.jdbc.SQL

class CustomSelectProvider {
    fun selectByPrimaryKey(param: Map<String, Any?>): String {
        return object : SQL() {
            init {
                SELECT("*")
                FROM("t_blog")
                WHERE("id=" + param["id"])
            }
        }.toString()
    }
}
