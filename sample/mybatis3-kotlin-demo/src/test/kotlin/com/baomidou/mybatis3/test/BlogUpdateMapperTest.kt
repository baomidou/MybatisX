package com.baomidou.mybatis3.test

import com.baomidou.mybatis3.MybatisPlus3Application
import com.baomidou.mybatis3.domain.Blog
import com.baomidou.mybatis3.mapper.BlogDeleteMapper
import com.baomidou.mybatis3.mapper.BlogInsertMapper
import com.baomidou.mybatis3.mapper.BlogUpdateMapper
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import java.math.BigDecimal
import java.util.Date
import javax.annotation.Resource

@SpringBootTest(classes = [MybatisPlus3Application::class])
class BlogUpdateMapperTest {

    @Resource
    private lateinit var blogUpdateMapper: BlogUpdateMapper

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
    fun updateAgeAndContentByIdIn() {
        val changeCount = blogUpdateMapper.updateAgeAndContentByIdIn(50, "content-new", listOf(1L, 3L, 4L, 10L))
        assertEquals(3, changeCount)
    }

    @Test
    fun updateAgeAndContentByIdNotIn() {
        val changeCount = blogUpdateMapper.updateAgeAndContentByIdNotIn(50, "content-new", listOf(1L, 3L, 4L, 10L))
        assertEquals(2, changeCount)
    }

    @Test
    fun updateAgeAndContentByIdBetween() {
        val changeCount = blogUpdateMapper.updateAgeAndContentByIdBetween(50, "content-new", 2L, 5L)
        assertEquals(4, changeCount)
    }

    @Test
    fun updateAgeAndContentByIdLike() {
        val changeCount = blogUpdateMapper.updateAgeAndContentByIdLike(50, "content-new", 3L)
        assertEquals(1, changeCount)
    }

    @Test
    fun updateAgeAndContentByIdNotLike() {
        val changeCount = blogUpdateMapper.updateAgeAndContentByTitleNotLike(50, "content-new", "baomidou-a")
        assertEquals(4, changeCount)
    }

    @Test
    fun updateAgeAndContentByIdStartWith() {
        val changeCount = blogUpdateMapper.updateAgeAndContentByTitleStartWith(50, "content-new", "baomidou")
        assertEquals(2, changeCount)
    }

    @Test
    fun updateAgeAndContentByIdEndWith() {
        val changeCount = blogUpdateMapper.updateAgeAndContentByTitleEndWith(50, "content-new", "-a")
        assertEquals(3, changeCount)
    }

    @Test
    fun updateAgeAndContentByIdContaining() {
        val changeCount = blogUpdateMapper.updateAgeAndContentByTitleContaining(50, "content-new", "baomidou")
        assertEquals(2, changeCount)
    }

    @Test
    fun updateAgeAndContentByIdTrue() {
        val changeCount = blogUpdateMapper.updateAgeAndContentByAgeTrue(50, "content-new")
        assertEquals(1, changeCount)
    }

    @Test
    fun updateAgeAndContentByIdFalse() {
        val changeCount = blogUpdateMapper.updateAgeAndContentByAgeFalse(50, "content-new")
        assertEquals(1, changeCount)
    }

    @Test
    fun updateAgeAndContentByIdIgnoreCase() {
        val changeCount = blogUpdateMapper.updateAgeAndContentByTitleIgnoreCase(50, "content-new", "apaCHE-A")
        assertEquals(1, changeCount)
    }

    @Test
    fun updateAgeAndContentByIdGreaterThan() {
        val changeCount = blogUpdateMapper.updateAgeAndContentByIdGreaterThan(50, "content-new", 4L)
        assertEquals(1, changeCount)
    }

    @Test
    fun updateAgeAndContentByIdGreaterThanEqual() {
        val changeCount = blogUpdateMapper.updateAgeAndContentByIdGreaterThanEqual(50, "content-new", 4L)
        assertEquals(2, changeCount)
    }

    @Test
    fun updateAgeAndContentByIdIs() {
        val changeCount = blogUpdateMapper.updateAgeAndContentByIdIs(50, "content-new", 4L)
        assertEquals(1, changeCount)
    }

    @Test
    fun updateAgeByIdAndAgeAfter() {
        val changeCount = blogUpdateMapper.updateAgeByAgeAfter(50, 20)
        assertEquals(3, changeCount)
    }

    @Test
    fun updateSelective() {
        val blog = Blog(id = 3L, age = 30, content = "haha")
        val changeCount = blogUpdateMapper.updateSelective(blog)
        assertEquals(1, changeCount)
    }
}
