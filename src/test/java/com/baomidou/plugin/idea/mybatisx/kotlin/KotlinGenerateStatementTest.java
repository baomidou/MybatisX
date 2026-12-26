package com.baomidou.plugin.idea.mybatisx.kotlin;

import com.intellij.psi.PsiFile;
import org.junit.Test;

/**
 * Tests {@code [MybatisX] Generate new statement} intention for Kotlin Mapper interfaces.
 */
public class KotlinGenerateStatementTest extends BaseKotlinIntentionTest {

    @Test
    public void testGenerateSelectStatementsWithAutoResultType() {
        addMybatisAndPersistenceStubs();
        addKotlinBlogEntity();

        PsiFile xmlFile = myFixture.configureByText("KotlinMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.baomidou.mybatis3.mapper.KotlinMapper\">\n" +
                "</mapper>\n");

        myFixture.configureByText("KotlinMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatis3.domain.Blog\n\n" +
                "interface KotlinMapper {\n" +
                "    fun <caret>selectById(id: Long?): Blog?\n" +
                "}\n");

        invokeIntention(INTENTION_GENERATE_STATEMENT);

        String xmlText = xmlFile.getText();
        assertTrue("Expected <select id=\"selectById\"> in XML, got:\n" + xmlText,
            xmlText.contains("<select id=\"selectById\""));
        assertTrue("Expected resultType=\"com.baomidou.mybatis3.domain.Blog\", got:\n" + xmlText,
            xmlText.contains("resultType=\"com.baomidou.mybatis3.domain.Blog\""));
    }

    @Test
    public void testGenerateSelectListStatementInfersElementResultType() {
        addMybatisAndPersistenceStubs();
        addKotlinBlogEntity();

        PsiFile xmlFile = myFixture.configureByText("KotlinListMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.baomidou.mybatis3.mapper.KotlinListMapper\">\n" +
                "</mapper>\n");

        myFixture.configureByText("KotlinListMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatis3.domain.Blog\n\n" +
                "interface KotlinListMapper {\n" +
                "    fun <caret>selectAllBlogs(): List<Blog>\n" +
                "}\n");

        invokeIntention(INTENTION_GENERATE_STATEMENT);

        String xmlText = xmlFile.getText();
        assertTrue("Expected <select id=\"selectAllBlogs\"> in XML, got:\n" + xmlText,
            xmlText.contains("<select id=\"selectAllBlogs\""));
        assertTrue("Expected List<Blog> to infer resultType=\"com.baomidou.mybatis3.domain.Blog\", got:\n" + xmlText,
            xmlText.contains("resultType=\"com.baomidou.mybatis3.domain.Blog\""));
    }

    @Test
    public void testGenerateSelectListMapAndMapKeyStatements() {
        addMybatisAndPersistenceStubs();
        addKotlinBlogEntity();
        myFixture.addClass(
            "package org.apache.ibatis.annotations;\n" +
                "import java.lang.annotation.*;\n" +
                "@Retention(RetentionPolicy.RUNTIME)\n" +
                "@Target(ElementType.METHOD)\n" +
                "public @interface MapKey { String value(); }\n"
        );

        PsiFile xmlFile = myFixture.configureByText("KotlinMapMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.baomidou.mybatis3.mapper.KotlinMapMapper\">\n" +
                "</mapper>\n");

        myFixture.configureByText("KotlinMapMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatis3.domain.Blog\n" +
                "import org.apache.ibatis.annotations.MapKey\n\n" +
                "interface KotlinMapMapper {\n" +
                "    fun <caret>selectMapList(): List<Map<String, Any>>\n" +
                "}\n");
        invokeIntention(INTENTION_GENERATE_STATEMENT);
        String xmlAfterMapList = xmlFile.getText();
        assertTrue("Expected <select id=\"selectMapList\"> in XML, got:\n" + xmlAfterMapList,
            xmlAfterMapList.contains("id=\"selectMapList\""));
        assertTrue("Expected List<Map<String, Any>> to infer resultType=\"java.util.Map\", got:\n" + xmlAfterMapList,
            xmlAfterMapList.contains("resultType=\"java.util.Map\""));

        myFixture.configureByText("KotlinMapMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatis3.domain.Blog\n" +
                "import org.apache.ibatis.annotations.MapKey\n\n" +
                "interface KotlinMapMapper {\n" +
                "    @MapKey(\"id\")\n" +
                "    fun <caret>selectBlogMap(): Map<Long, Blog>\n" +
                "}\n");
        invokeIntention(INTENTION_GENERATE_STATEMENT);
        String xmlAfterBlogMap = xmlFile.getText();
        assertTrue("Expected <select id=\"selectBlogMap\"> in XML, got:\n" + xmlAfterBlogMap,
            xmlAfterBlogMap.contains("id=\"selectBlogMap\""));
        assertTrue("Expected @MapKey Map<Long, Blog> to infer resultType=\"com.baomidou.mybatis3.domain.Blog\", got:\n" + xmlAfterBlogMap,
            xmlAfterBlogMap.contains("resultType=\"com.baomidou.mybatis3.domain.Blog\""));
    }

    @Test
    public void testGenerateInsertUpdateDeleteStatements() {
        addMybatisAndPersistenceStubs();
        addKotlinBlogEntity();

        PsiFile xmlFile = myFixture.configureByText("CrudMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.baomidou.mybatis3.mapper.CrudMapper\">\n" +
                "</mapper>\n");

        myFixture.configureByText("CrudMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatis3.domain.Blog\n\n" +
                "interface CrudMapper {\n" +
                "    fun <caret>insertBlog(blog: Blog): Int\n" +
                "}\n");
        invokeIntention(INTENTION_GENERATE_STATEMENT);
        assertTrue("Expected <insert id=\"insertBlog\">, got:\n" + xmlFile.getText(),
            xmlFile.getText().contains("<insert id=\"insertBlog\">"));

        myFixture.configureByText("CrudMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatis3.domain.Blog\n\n" +
                "interface CrudMapper {\n" +
                "    fun <caret>updateBlog(blog: Blog): Int\n" +
                "}\n");
        invokeIntention(INTENTION_GENERATE_STATEMENT);
        assertTrue("Expected <update id=\"updateBlog\">, got:\n" + xmlFile.getText(),
            xmlFile.getText().contains("<update id=\"updateBlog\">"));

        myFixture.configureByText("CrudMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "interface CrudMapper {\n" +
                "    fun <caret>deleteBlog(id: Long?): Int\n" +
                "}\n");
        invokeIntention(INTENTION_GENERATE_STATEMENT);
        assertTrue("Expected <delete id=\"deleteBlog\">, got:\n" + xmlFile.getText(),
            xmlFile.getText().contains("<delete id=\"deleteBlog\">"));
    }

    @Test
    public void testNotAvailableWhenAnnotatedOrConcreteOrMissingXml() {
        addMybatisAndPersistenceStubs();
        addKotlinBlogEntity();

        myFixture.configureByText("AnnotatedMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.baomidou.mybatis3.mapper.AnnotatedMapper\">\n" +
                "</mapper>\n");

        myFixture.configureByText("AnnotatedMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import org.apache.ibatis.annotations.Select\n\n" +
                "interface AnnotatedMapper {\n" +
                "    @Select(\"select 1\")\n" +
                "    fun <caret>selectCount(): Int\n" +
                "}\n");
        assertTrue("Should not be available when @Select is already present",
            findIntention(INTENTION_GENERATE_STATEMENT).isEmpty());

        myFixture.configureByText("NoXmlMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "interface NoXmlMapper {\n" +
                "    fun <caret>selectById(id: Long?): Int\n" +
                "}\n");
        assertTrue("Should not be available when no XML is linked",
            findIntention(INTENTION_GENERATE_STATEMENT).isEmpty());
    }
}
