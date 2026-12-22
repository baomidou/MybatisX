package com.baomidou.plugin.idea.mybatisx.kotlin;

import org.junit.Test;

/**
 * Tests {@code [MybatisX] Generate mapper of xml} intention for Kotlin Mapper interfaces.
 */
public class KotlinGenerateMapperTest extends BaseKotlinIntentionTest {

    @Test
    public void testAvailableOnKotlinInterfaceWithoutXml() {
        addMybatisAndPersistenceStubs();

        myFixture.configureByText("OrderMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "interface <caret>OrderMapper {\n" +
                "    fun selectById(id: Long?): Int\n" +
                "}\n");

        assertTrue("Expected intention '" + INTENTION_GENERATE_MAPPER + "' to be available on Kotlin interface name",
            findIntention(INTENTION_GENERATE_MAPPER).isPresent());
    }

    @Test
    public void testAvailableOnKotlinInterfaceModifierAnnotation() {
        myFixture.addClass(
            "package org.apache.ibatis.annotations;\n" +
                "public @interface Mapper {}\n"
        );

        myFixture.configureByText("AnnotatedOrderMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import org.apache.ibatis.annotations.Mapper\n\n" +
                "@Map<caret>per\n" +
                "interface AnnotatedOrderMapper {\n" +
                "    fun selectById(id: Long?): Int\n" +
                "}\n");

        assertTrue("Expected intention '" + INTENTION_GENERATE_MAPPER + "' to be available on @Mapper annotation",
            findIntention(INTENTION_GENERATE_MAPPER).isPresent());
    }

    @Test
    public void testNotAvailableWhenXmlAlreadyExistsOrNotInterfaceOrInsideMethod() {
        addMybatisAndPersistenceStubs();

        myFixture.configureByText("ExistingMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.baomidou.mybatis3.mapper.ExistingMapper\">\n" +
                "</mapper>\n");

        myFixture.configureByText("ExistingMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "interface <caret>ExistingMapper {\n" +
                "    fun selectById(id: Long?): Int\n" +
                "}\n");
        assertTrue("Should not be available when Mapper XML already exists",
            findIntention(INTENTION_GENERATE_MAPPER).isEmpty());

        myFixture.configureByText("PlainClass.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "class <caret>PlainClass\n");
        assertTrue("Should not be available on non-interface Kotlin class",
            findIntention(INTENTION_GENERATE_MAPPER).isEmpty());

        myFixture.configureByText("MethodCaretMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "interface MethodCaretMapper {\n" +
                "    fun <caret>selectById(id: Long?): Int\n" +
                "}\n");
        assertTrue("Should not be available when caret is inside a method",
            findIntention(INTENTION_GENERATE_MAPPER).isEmpty());
    }
}
