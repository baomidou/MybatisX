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
class BlogDeleteMapperTest {

    @Resource
    private lateinit var blogInsertMapper: BlogInsertMapper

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
        blogInsertMapper.insertAll(Blog(id = 2L, title = "title-b", content = "content-a", age = 23, money = BigDecimal.valueOf(5500), createTime = Date()))
        blogInsertMapper.insertAll(Blog(id = 3L, title = "baomidou-a", content = "content-a", age = 23, money = BigDecimal.valueOf(5500), createTime = Date()))
        blogInsertMapper.insertAll(Blog(id = 4L, title = "baomidou-b", content = "content-a", age = 0, money = BigDecimal.valueOf(5500), createTime = Date()))
        blogInsertMapper.insertAll(Blog(id = 5L, title = "apache-a", content = "content-a", age = 1, money = BigDecimal.valueOf(5500), createTime = Date()))
    }

    @Test
    fun delByIdAndAgeAfter() {
        val noChange = blogDeleteMapper.delByIdAndAgeAfter(1L, 50)
        val hasChange = blogDeleteMapper.delByIdAndAgeAfter(1L, 20)
        assertEquals(0, noChange)
        assertEquals(1, hasChange)
    }

    @Test
    fun delByIdIn() {
        val changeCount = blogDeleteMapper.delByIdIn(listOf(2L, 3L, 4L))
        assertEquals(3, changeCount)
    }

    @Test
    fun delByIdNotIn() {
        val changeCount = blogDeleteMapper.delByIdNotIn(listOf(2L, 3L, 4L))
        assertEquals(2, changeCount)
    }

    @Test
    fun delByIdBetween() {
        val changeCount = blogDeleteMapper.delByIdBetween(2L, 4L)
        assertEquals(3, changeCount)
    }

    @Test
    fun delByIdNotLike() {
        val hasChange = blogDeleteMapper.delByTitleLike("title-a")
        assertEquals(1, hasChange)
        val noChange = blogDeleteMapper.delByTitleLike("title")
        assertEquals(0, noChange)
    }

    @Test
    fun delByIdStartWith() {
        val changeCount = blogDeleteMapper.delByTitleStartWith("-a")
        assertEquals(3, changeCount)
    }

    @Test
    fun delByIdEndWith() {
        val changeCount = blogDeleteMapper.delByTitleEndWith("baomidou")
        assertEquals(2, changeCount)
    }

    @Test
    fun delByIdContaining() {
        val changeCount = blogDeleteMapper.delByTitleContaining("dou")
        assertEquals(2, changeCount)
    }

    @Test
    fun delByAgeTrue() {
        val changeCount = blogDeleteMapper.delByAgeTrue()
        assertEquals(1, changeCount)
    }

    @Test
    fun delByAgeFalse() {
        val changeCount = blogDeleteMapper.delByAgeFalse()
        assertEquals(1, changeCount)
    }

    @Test
    fun delByTitleIgnoreCase() {
        val changeCount = blogDeleteMapper.delByTitleIgnoreCase("apaCHE-A")
        assertEquals(1, changeCount)
    }

    @Test
    fun delByTitleIs() {
        val changeCount = blogDeleteMapper.delByTitleIs("apache-a")
        assertEquals(1, changeCount)
    }

    @Test
    fun delByIdGreaterThan() {
        val changeCount = blogDeleteMapper.delByIdGreaterThan(3L)
        assertEquals(2, changeCount)
    }

    @Test
    fun delByIdLessThan() {
        val changeCount = blogDeleteMapper.delByIdLessThan(4L)
        assertEquals(3, changeCount)
    }

    /**
     * like 没有百分号
     */
    @Test
    fun delByTitleLike() {
        val changeCount = blogDeleteMapper.delByTitleLike("title")
        assertEquals(0, changeCount)
    }
}
