package com.baomidou.mybatis3.test

import com.baomidou.mybatis3.MybatisPlus3Application
import com.baomidou.mybatis3.domain.Blog
import com.baomidou.mybatis3.mapper.BlogDeleteMapper
import com.baomidou.mybatis3.mapper.BlogInsertMapper
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import java.math.BigDecimal
import java.util.Date
import javax.annotation.Resource

@SpringBootTest(classes = [MybatisPlus3Application::class])
class BlogInsertMapperTest {

    @Resource
    private lateinit var blogInsertMapper: BlogInsertMapper

    @Resource
    private lateinit var blogDeleteMapper: BlogDeleteMapper

    @BeforeEach
    fun cleanBefore() {
        blogDeleteMapper.deleteAll()
    }

    @AfterEach
    fun destroyData() {
        blogDeleteMapper.deleteAll()
    }

    @Test
    fun testInsertAll() {
        val blog = buildBean(1L)
        val changeCount = blogInsertMapper.insertAll(blog)
        assertEquals(1, changeCount)
    }

    @Test
    fun testInsertSelective() {
        val blog = buildBean(20L).apply {
            content = null
            age = null
        }
        val changeCount = blogInsertMapper.insertSelective(blog)
        assertEquals(1, changeCount)
    }

    @Test
    fun testInsertBatch() {
        val blogA = buildBean(100L)
        val blogB = buildBean(101L)
        val blogC = buildBean(102L)
        val changeCount = blogInsertMapper.insertBatch(listOf(blogA, blogB, blogC))
        assertEquals(3, changeCount)
    }

    private fun buildBean(id: Long): Blog {
        return Blog(
            id = id,
            age = 23,
            title = "title-a",
            content = "this is a content",
            money = BigDecimal("5.82"),
            createTime = Date()
        )
    }
}
