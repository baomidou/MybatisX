package com.baomidou.mybatis3

import org.mybatis.spring.annotation.MapperScan
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.context.annotation.ImportResource

@SpringBootApplication
@MapperScan("com.baomidou.mybatis3.mapper")
@ImportResource("classpath:applicationContext.xml")
class MybatisPlus3Application

fun main(args: Array<String>) {
    runApplication<MybatisPlus3Application>(*args)
}
