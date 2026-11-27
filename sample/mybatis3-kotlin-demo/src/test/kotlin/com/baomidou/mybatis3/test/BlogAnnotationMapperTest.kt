package com.baomidou.mybatis3.test

import com.baomidou.mybatis3.MybatisPlus3Application
import com.baomidou.mybatis3.domain.Blog
import com.baomidou.mybatis3.domain.JpaBlog
import com.baomidou.mybatis3.mapper.BlogAnnotationMapper
import com.baomidou.mybatis3.mapper.BlogDeleteMapper
import com.baomidou.mybatis3.mapper.BlogInsertMapper
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import java.math.BigDecimal
import java.util.Date
import javax.annotation.Resource

@SpringBootTest(classes = [MybatisPlus3Application::class])
class BlogAnnotationMapperTest {

    @Resource
    private lateinit var blogInsertMapper: BlogInsertMapper

    @Resource
    private lateinit var blogAnnotationMapper: BlogAnnotationMapper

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
    fun selectById() {
        val blog: JpaBlog? = blogAnnotationMapper.selectOneById(1L)
        assertNotNull(blog)
    }

    @Test
    fun updateTitleById() {
        val title2 = blogAnnotationMapper.updateTitleById("title2", 1L)
        assertEquals(1, title2)
    }

    @Test
    fun updateTitleAndContentByIdAndTitle() {
        val title2 = blogAnnotationMapper.updateTitleAndContentByIdAndTitle("title2", "content2", 1L, "title-a")
        assertEquals(1, title2)
    }

    @Test
    fun delById() {
        val effectRows = blogAnnotationMapper.delById(1L)
        assertEquals(1, effectRows)
    }

    @Test
    fun insertSelective() {
        val blogE = JpaBlog(
            id = 9L,
            title = "title-xx",
            content = "content-xx",
            age = 55,
            money = BigDecimal.valueOf(2233),
            createTime = Date()
        )
        val effectRows = blogAnnotationMapper.insertSelective(blogE)
        assertEquals(1, effectRows)
    }
}
