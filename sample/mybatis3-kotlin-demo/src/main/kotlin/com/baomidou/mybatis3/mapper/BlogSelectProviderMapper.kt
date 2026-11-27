package com.baomidou.mybatis3.mapper

import com.baomidou.mybatis3.domain.Blog
import com.baomidou.mybatis3.provider.CustomSelectProvider
import org.apache.ibatis.annotations.Param
import org.apache.ibatis.annotations.SelectProvider

interface BlogSelectProviderMapper {

    @SelectProvider(value = CustomSelectProvider::class, method = "selectByPrimaryKey")
    fun selectByPrimaryKey(@Param("id") id: Long?): Blog?
}
