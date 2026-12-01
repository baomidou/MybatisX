package com.baomidou.mybatis3.mapper;

import com.baomidou.mybatis3.domain.Blog;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface MultiDataSourceMapper {

    List<Blog> selectByAge(@Param("age") Integer age);

    List<Blog> selectByTitle(@Param("title") String title);

    Long selectCountByAge(@Param("age") Integer age);
}
