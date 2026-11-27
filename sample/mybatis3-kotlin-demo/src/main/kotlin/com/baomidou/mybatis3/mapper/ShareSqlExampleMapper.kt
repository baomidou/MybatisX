package com.baomidou.mybatis3.mapper

import com.baomidou.mybatis3.alias.QueryDTO
import org.apache.ibatis.annotations.Mapper
import org.apache.ibatis.annotations.Param

@Mapper
interface ShareSqlExampleMapper {
    fun selectList(@Param("param") param: QueryDTO?): List<*>
}
