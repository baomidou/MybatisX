package com.baomidou.mybatis3.test

import com.baomidou.mybatis3.MybatisPlus3Application
import com.baomidou.mybatis3.domain.Blog
import com.baomidou.mybatis3.mapper.BlogDeleteMapper
import com.baomidou.mybatis3.mapper.BlogInsertMapper
import com.baomidou.mybatis3.mapper.BlogSetterMapper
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
class BookSetterMapperTest {

    @Resource
    private lateinit var blogSetterMapper: BlogSetterMapper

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
        blogInsertMapper.insertAll(Blog(id = 2L, title = "title-b", content = "content-a", age = 30, money = BigDecimal.valueOf(5500), createTime = Date()))
        blogInsertMapper.insertAll(Blog(id = 3L, title = "baomidou-a", content = "content-a", age = 40, money = BigDecimal.valueOf(5500), createTime = Date()))
        blogInsertMapper.insertAll(Blog(id = 4L, title = "baomidou-b", content = "content-a", age = 0, money = BigDecimal.valueOf(5500), createTime = Date()))
        blogInsertMapper.insertAll(Blog(id = 5L, title = "apache-a", content = "content-a", age = 1, money = BigDecimal.valueOf(5500), createTime = Date()))
    }

    @Test
    fun testSelect() {
        val blogSetterDO = blogSetterMapper.selectOneById(1)
        println(blogSetterDO)
        assertNotNull(blogSetterDO)
        assertEquals("title-a", blogSetterDO?.oName)
    }
}
