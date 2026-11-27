package com.baomidou.plugin.idea.mybatisx.kotlin;

import org.junit.Test;

/**
 * Tests {@code [MybatisX] Generate @Param} intention for Kotlin Mapper interfaces.
 */
public class KotlinGenerateParamTest extends BaseKotlinIntentionTest {

    @Test
    public void testGenerateParamForSingleParameter() {
        addMybatisAndPersistenceStubs();
        addKotlinBlogEntity();

        myFixture.configureByText("BlogMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatis3.domain.Blog\n\n" +
                "interface BlogMapper {\n" +
                "    fun selectById(i<caret>d: Long?): Blog?\n" +
                "}\n");

        invokeIntention(INTENTION_GENERATE_PARAM);

        String text = myFixture.getFile().getText();
        assertTrue("Expected @Param import to be added, got:\n" + text,
            text.contains("import org.apache.ibatis.annotations.Param"));
        assertTrue("Expected @Param(\"id\") annotation on parameter, got:\n" + text,
            text.contains("@Param(\"id\") id: Long?"));
    }

    @Test
    public void testGenerateParamForAllMissingMethodParameters() {
        addMybatisAndPersistenceStubs();
        addKotlinBlogEntity();

        myFixture.configureByText("BlogMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatis3.domain.Blog\n" +
                "import org.apache.ibatis.annotations.Param\n\n" +
                "interface BlogMapper {\n" +
                "    fun <caret>selectByIdAndTitle(@Param(\"id\") id: Long?, title: String?, age: Int?): List<Blog>\n" +
                "}\n");

        invokeIntention(INTENTION_GENERATE_PARAM);

        String text = myFixture.getFile().getText();
        assertTrue("Expected existing @Param(\"id\") preserved, got:\n" + text,
            text.contains("@Param(\"id\") id: Long?"));
        assertTrue("Expected @Param(\"title\") added, got:\n" + text,
            text.contains("@Param(\"title\") title: String?"));
        assertTrue("Expected @Param(\"age\") added, got:\n" + text,
            text.contains("@Param(\"age\") age: Int?"));
        assertFalse("Should not duplicate @Param on id, got:\n" + text,
            text.contains("@Param(\"id\") @Param(\"id\")"));
    }

    @Test
    public void testNotAvailableWhenNoParametersOrBodyPresentOrAllAnnotated() {
        addMybatisAndPersistenceStubs();
        addKotlinBlogEntity();

        myFixture.configureByText("ZeroParamMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "interface ZeroParamMapper {\n" +
                "    fun <caret>selectAll(): Int\n" +
                "}\n");
        assertTrue("Should not be available on zero-arg function",
            findIntention(INTENTION_GENERATE_PARAM).isEmpty());

        myFixture.configureByText("DefaultBodyMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "interface DefaultBodyMapper {\n" +
                "    fun <caret>helper(x: String): String { return x }\n" +
                "}\n");
        assertTrue("Should not be available on concrete interface function with body",
            findIntention(INTENTION_GENERATE_PARAM).isEmpty());

        myFixture.configureByText("AnnotatedMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import org.apache.ibatis.annotations.Param\n\n" +
                "interface AnnotatedMapper {\n" +
                "    fun <caret>selectById(@Param(\"id\") id: Long?): Int\n" +
                "}\n");
        assertTrue("Should not be available when all parameters already have @Param",
            findIntention(INTENTION_GENERATE_PARAM).isEmpty());
    }
}
