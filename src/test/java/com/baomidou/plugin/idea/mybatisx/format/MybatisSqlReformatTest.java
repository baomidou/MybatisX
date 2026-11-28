package com.baomidou.plugin.idea.mybatisx.format;

import com.intellij.openapi.actionSystem.IdeActions;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.jetbrains.annotations.NotNull;

/**
 * Verifies that IDE "Reformat Code" rewrites only the SQL parts of Mapper XML / Mapper Java files
 * through {@code MybatisSqlPostFormatProcessor}.
 */
public class MybatisSqlReformatTest extends LightJavaCodeInsightFixtureTestCase {

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return JAVA_17;
    }

    private void reformat() {
        myFixture.performEditorAction(IdeActions.ACTION_EDITOR_REFORMAT);
    }

    private void addMybatisAnnotations() {
        for (String name : new String[]{"Select", "Insert", "Update", "Delete"}) {
            myFixture.addClass("package org.apache.ibatis.annotations;\n"
                + "public @interface " + name + " { String[] value(); }\n");
        }
        myFixture.addClass("package org.apache.ibatis.annotations;\npublic @interface Param { String value(); }\n");
    }

    public void testMapperXmlStatementsFormattedOthersUntouched() {
        myFixture.configureByText("BlogMapper.xml", """
            <?xml version="1.0" encoding="UTF-8" ?>
            <!DOCTYPE mapper PUBLIC "-//mybatis.org//DTD Mapper 3.0//EN" "http://mybatis.org/dtd/mybatis-3-mapper.dtd">
            <mapper namespace="com.example.BlogMapper">
                <resultMap id="BaseResultMap" type="com.example.Blog">
                    <id column="id" property="id"/>
                </resultMap>
                <select id="selectById" resultMap="BaseResultMap">
                select id, title from t_blog where id = #{id} and status = 1 order by id desc
                </select>
                <update id="updateTitle">
                    update t_blog <set><if test="title != null">title = #{title},</if></set> where id = #{id}
                </update>
            </mapper>
            """);
        reformat();
        String once = myFixture.getEditor().getDocument().getText();
        System.out.println("=== XML after reformat ===\n" + once);

        assertTrue(once.contains("<resultMap id=\"BaseResultMap\" type=\"com.example.Blog\">"));
        assertTrue(once.contains("<id column=\"id\" property=\"id\"/>"));
        assertTrue("SQL keywords should be formatted: " + once, once.toUpperCase().contains("FROM T_BLOG"));
        assertFalse("select body should be split into lines", once.contains("select id, title from t_blog where id"));
        assertTrue(once.contains("#{id}"));
        assertTrue(once.contains("<if test=\"title != null\">"));

        reformat();
        assertEquals("Reformat must be idempotent", once, myFixture.getEditor().getDocument().getText());
    }

    public void testNonMapperXmlUntouchedBySqlFormatter() {
        String text = """
            <beans>
                <select id="x">select a from b where c = 1</select>
            </beans>
            """;
        myFixture.configureByText("beans.xml", text);
        reformat();
        assertTrue(myFixture.getEditor().getDocument().getText().contains("select a from b where c = 1"));
    }

    public void testMapperJavaAnnotationSqlFormatted() {
        addMybatisAnnotations();
        myFixture.configureByText("BlogMapper.java", """
            package demo;
            import org.apache.ibatis.annotations.*;
            public interface BlogMapper {
                @Select(\"""
                    select id, title from t_blog where id = #{id} and status = 1
                    \""")
                Object selectById(@Param("id") Long id);

                @Delete("delete   from t_blog where id = #{id}")
                int deleteById(@Param("id") Long id);

                @Update({"update t_blog set title = #{title}", "where id = #{id}"})
                int updateTitle(@Param("id") Long id, @Param("title") String title);

                @Param("select a from b")
                String notSql();
            }
            """);
        reformat();
        String once = myFixture.getEditor().getDocument().getText();
        System.out.println("=== Java after reformat ===\n" + once);

        assertFalse("text block SQL should be multi-line", once.contains("select id, title from t_blog where id"));
        assertTrue(once.contains("#{id}"));
        assertFalse("plain literal whitespace should be normalized", once.contains("delete   from"));
        assertTrue("plain literal stays single line", once.matches("(?s).*@Delete\\(\"[^\"\\n]+\"\\).*"));
        assertTrue("non statement annotations untouched", once.contains("@Param(\"select a from b\")"));

        reformat();
        assertEquals("Reformat must be idempotent", once, myFixture.getEditor().getDocument().getText());
    }

    public void testPlainSqlFileNotAffected() {
        String sql = "select a from b where c = 1";
        myFixture.configureByText("plain.txt", sql);
        reformat();
        assertEquals(sql, myFixture.getEditor().getDocument().getText());
    }
}
