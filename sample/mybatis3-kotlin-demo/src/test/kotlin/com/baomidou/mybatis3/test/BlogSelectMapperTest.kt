package com.baomidou.mybatis3.test

import com.baomidou.mybatis3.MybatisPlus3Application
import com.baomidou.mybatis3.domain.Blog
import com.baomidou.mybatis3.mapper.BlogDeleteMapper
import com.baomidou.mybatis3.mapper.BlogInsertMapper
import com.baomidou.mybatis3.mapper.BlogSelectMapper
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import java.math.BigDecimal
import java.util.Date
import javax.annotation.Resource

@SpringBootTest(classes = [MybatisPlus3Application::class])
class BlogSelectMapperTest {

    @Resource
    private lateinit var blogInsertMapper: BlogInsertMapper

    @Resource
    private lateinit var blogSelectMapper: BlogSelectMapper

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
    fun selectByIdAndAgeAfter() {
        val blogs = blogSelectMapper.selectByIdAndAgeAfter(1L, 20)
        assertEquals(1, blogs.size)
    }

    @Test
    fun selectByIdIn() {
        val blogs = blogSelectMapper.selectByIdIn(listOf(1L, 3L, 10L))
        assertEquals(2, blogs.size)
    }

    @Test
    fun selectByIdNotIn() {
        val blogs = blogSelectMapper.selectByIdNotIn(listOf(1L, 3L, 10L))
        assertEquals(3, blogs.size)
    }

    @Test
    fun selectByAgeBetween() {
        val blogs = blogSelectMapper.selectByAgeBetween(20, 40)
        assertEquals(3, blogs.size)
    }

    @Test
    fun selectByIdLike() {
        val blogs = blogSelectMapper.selectByIdLike(1L)
        assertEquals(1, blogs.size)
    }

    @Test
    fun selectByIdNotLike() {
        val blogs = blogSelectMapper.selectByIdNotLike(1L)
        assertEquals(4, blogs.size)
    }

    @Test
    fun selectByIdStartWith() {
        val blogs = blogSelectMapper.selectByIdStartWith(1L)
        assertEquals(1, blogs.size)
    }

    @Test
    fun selectByTitleEndWith() {
        val blogs = blogSelectMapper.selectByTitleEndWith("baomidou")
        assertEquals(2, blogs.size)
    }

    @Test
    fun selectByIdContaining() {
        val blogs = blogSelectMapper.selectByTitleContaining("midou")
        assertEquals(2, blogs.size)
    }

    @Test
    fun selectByIdTrue() {
        val blogs = blogSelectMapper.selectByAgeTrue()
        assertEquals(1, blogs.size)
    }

    @Test
    fun selectByIdFalse() {
        val blogs = blogSelectMapper.selectByAgeFalse()
        assertEquals(1, blogs.size)
    }

    @Test
    fun selectByTitleIgnoreCase() {
        val blogs = blogSelectMapper.selectByTitleIgnoreCase("aPacHE-A")
        assertEquals(1, blogs.size)
    }

    @Test
    fun selectByAgeGreaterThan() {
        val blogs = blogSelectMapper.selectByAgeGreaterThan(25)
        assertEquals(2, blogs.size)
    }

    @Test
    fun selectByAgeGreaterThanEqual() {
        val blogs = blogSelectMapper.selectByAgeGreaterThanEqual(23)
        assertEquals(3, blogs.size)
    }

    @Test
    fun selectByAgeLessThan() {
        val blogs = blogSelectMapper.selectByAgeLessThan(30)
        assertEquals(3, blogs.size)
    }

    @Test
    fun selectByAgeLessThanEqual() {
        val blogs = blogSelectMapper.selectByAgeLessThanEqual(30)
        assertEquals(4, blogs.size)
    }

    @Test
    fun selectByAgeIs() {
        val blogs = blogSelectMapper.selectByAgeIs(23)
        assertEquals(1, blogs.size)
    }
}
