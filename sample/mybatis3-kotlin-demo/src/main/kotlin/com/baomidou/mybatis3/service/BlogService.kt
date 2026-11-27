package com.baomidou.mybatis3.service

import com.baomidou.mybatis3.domain.Blog
import com.baomidou.mybatis3.mapper.BlogSelectMapper
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Service
import javax.annotation.Resource

@Service
class BlogService {

    @Resource
    private lateinit var blogSelectMapper: BlogSelectMapper

    @Autowired
    private lateinit var blogSelectMapper2: BlogSelectMapper

    fun selectByAgeIs(age: Int?): List<Blog> {
        return blogSelectMapper.selectByAgeIs(age)
    }
}
