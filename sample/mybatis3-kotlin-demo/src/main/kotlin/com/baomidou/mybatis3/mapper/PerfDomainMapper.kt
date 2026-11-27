package com.baomidou.mybatis3.mapper

import com.baomidou.mybatis3.domain.PerfDomain
import com.baomidou.mybatisplus.core.mapper.BaseMapper
import org.apache.ibatis.annotations.Param

interface PerfDomainMapper : BaseMapper<PerfDomain> {

    /**
     * 测试 100 个字段下的提示, 不卡顿
     */
    fun selectAllByTitleAfterAndAppearAfterOrderByAgeDescAndDown(
        @Param("title") title: String?,
        @Param("appear") appear: String?
    ): List<PerfDomain>

    fun selectAllByIdAndExact(@Param("id") id: String?, @Param("exact") exact: String?): List<PerfDomain>
}
