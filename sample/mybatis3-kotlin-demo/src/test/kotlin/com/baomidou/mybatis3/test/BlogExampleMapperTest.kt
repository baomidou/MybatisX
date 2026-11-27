package com.baomidou.mybatis3.test

import com.baomidou.mybatis3.MybatisPlus3Application
import com.baomidou.mybatis3.domain.Blog
import com.baomidou.mybatis3.mapper.BlogDeleteMapper
import com.baomidou.mybatis3.mapper.BlogInsertMapper
import com.baomidou.mybatis3.mapper.ExampleMapper
import com.baomidou.mybatisplus.extension.plugins.pagination.Page
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import java.math.BigDecimal
import java.util.Date
import javax.annotation.Resource

@SpringBootTest(classes = [MybatisPlus3Application::class])
class BlogExampleMapperTest {

    @Resource
    private lateinit var blogInsertMapper: BlogInsertMapper

    @Resource
    private lateinit var exampleMapper: ExampleMapper

    @Resource
    private lateinit var blogDeleteMapper: BlogDeleteMapper

    @AfterEach
    fun destroyData() {
        blogDeleteMapper.deleteAll()
    }

    @BeforeEach
    fun initData() {
        blogDeleteMapper.deleteAll()
        blogInsertMapper.insertAll(Blog(id = 1L, title = "title-a", content = "content-a", age = 23, money = BigDecimal.valueOf(5500), createTime = Date()))
        blogInsertMapper.insertAll(Blog(id = 2L, title = "title-b", content = "content-a", age = 30, money = BigDecimal.valueOf(5500), createTime = Date()))
        blogInsertMapper.insertAll(Blog(id = 3L, title = "baomidou-a", content = "content-a", age = 40, money = BigDecimal.valueOf(5500), createTime = Date()))
        blogInsertMapper.insertAll(Blog(id = 4L, title = "baomidou-b", content = "content-a", age = 0, money = BigDecimal.valueOf(5500), createTime = Date()))
        blogInsertMapper.insertAll(Blog(id = 5L, title = "apache-a", content = "content-a", age = 1, money = BigDecimal.valueOf(5500), createTime = Date()))
    }

    @Test
    fun selectByIdIn() {
        val blogTitleContentDTOS = exampleMapper.selectTitleAndContentById(1L)
        assertEquals(1, blogTitleContentDTOS.size)
    }

    @Test
    fun selectByTitle() {
        val page = Page<Blog>(1, 10)
        exampleMapper.selectByTitle(page, "baomidou-b")
        assertEquals(1L, page.total)
    }
}
