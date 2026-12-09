package com.baomidou.plugin.idea.mybatisx.format;

import com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings;
import com.intellij.openapi.actionSystem.IdeActions;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.jetbrains.annotations.NotNull;

/**
 * Verifies that IDE "Reformat Code" rewrites only the SQL parts of Mapper XML / Mapper Java files
 * through {@code MybatisSqlPostFormatProcessor}, and respects the {@code enableSqlFormatter} toggle.
 */
public class MybatisSqlReformatTest extends LightJavaCodeInsightFixtureTestCase {

    private Boolean previousEnabled;
    private Boolean previousShowFormatSqlAction;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        MybatisXSettings settings = MybatisXSettings.getInstance();
        previousEnabled = settings.getEnableSqlFormatter();
        previousShowFormatSqlAction = settings.getShowFormatSqlAction();
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            MybatisXSettings settings = MybatisXSettings.getInstance();
            settings.setEnableSqlFormatter(previousEnabled);
            settings.setShowFormatSqlAction(previousShowFormatSqlAction);
        } finally {
            super.tearDown();
        }
    }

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

    public void testDefaultsEnableFormattingAndAction() {
        MybatisXSettings settings = MybatisXSettings.getInstance();
        assertTrue("SQL formatting should be enabled by default", settings.isSqlFormatterEnabled());
        assertTrue("Format SQL menu action should be visible by default", settings.isShowFormatSqlAction());
    }

    public void testFormatSqlActionVisibilitySwitch() {
        myFixture.configureByText("ActionMapper.xml", """
            <mapper namespace="com.example.ActionMapper">
                <select id="selectById">select id from t_blog</select>
            </mapper>
            """);
        var action = new com.baomidou.plugin.idea.mybatisx.format.action.FormatSqlAction();
        MybatisXSettings.getInstance().setEnableSqlFormatter(Boolean.TRUE);
        MybatisXSettings.getInstance().setShowFormatSqlAction(Boolean.TRUE);
        var enabledPresentation = myFixture.testAction(action);
        assertTrue("FormatSqlAction should be visible when switch is on", enabledPresentation.isEnabledAndVisible());

        MybatisXSettings.getInstance().setShowFormatSqlAction(Boolean.FALSE);
        var disabledPresentation = myFixture.testAction(action);
        assertFalse("FormatSqlAction should be hidden when switch is off", disabledPresentation.isEnabledAndVisible());

        MybatisXSettings.getInstance().setShowFormatSqlAction(Boolean.TRUE);
        MybatisXSettings.getInstance().setEnableSqlFormatter(Boolean.FALSE);
        var formatterDisabledPresentation = myFixture.testAction(action);
        assertFalse("FormatSqlAction should be disabled when SQL Formatter is disabled", formatterDisabledPresentation.isEnabledAndVisible());
    }

    public void testDisabledInSqlFormatterSettingsDoesNotFormatSql() {
        MybatisXSettings.getInstance().setEnableSqlFormatter(Boolean.FALSE);
        myFixture.configureByText("DisabledMapper.xml", """
            <mapper namespace="com.example.DisabledMapper">
                <select id="selectById">select id, title from t_blog where id = #{id}</select>
            </mapper>
            """);
        reformat();
        String text = myFixture.getEditor().getDocument().getText();
        assertTrue("SQL must stay untouched when disabled", text.contains("select id, title from t_blog where id = #{id}"));
    }

    public void testChainedReformatCommandAlsoFormatsSql() {
        addMybatisAnnotations();
        myFixture.configureByText("ChainedMapper.java", """
            package demo;
            import org.apache.ibatis.annotations.Delete;
            public interface ChainedMapper {
                @Delete("delete   from t_blog where id = #{id}")
                int deleteById(Long id);
            }
            """);
        WriteCommandAction.runWriteCommandAction(getProject(), "Optimize Imports", null, () ->
            com.intellij.psi.codeStyle.CodeStyleManager.getInstance(getProject())
                .reformatText(myFixture.getFile(), 0, myFixture.getFile().getTextLength())
        );
        String text = myFixture.getEditor().getDocument().getText();
        assertTrue("Chained Optimize Imports + Reformat should still format SQL: " + text,
            text.contains("@Delete(\"DELETE FROM t_blog WHERE id = #{id}\")"));
    }

    public void testMapperXmlInsertReformattedWithFallbackAndFixedWidth() {
        MybatisXSettings settings = MybatisXSettings.getInstance();
        String previousMode = settings.getSqlFormatter().getInsertWidthMode();
        Integer previousFixedWidth = settings.getSqlFormatter().getInsertMaxLineLength();
        try {
            settings.getSqlFormatter().setInsertWidthMode("ADAPTIVE");
            settings.getSqlFormatter().setInsertMaxLineLength(null);

            String mapper = """
                <?xml version="1.0" encoding="UTF-8" ?>
                <!DOCTYPE mapper PUBLIC "-//mybatis.org//DTD Mapper 3.0//EN" "http://mybatis.org/dtd/mybatis-3-mapper.dtd">
                <mapper namespace="com.example.BlogInsertMapper">
                    <insert id="insertBatch">
                        insert into t_blog(id, title, content, money, age, create_time)
                        values
                        <foreach collection="blogCollection" item="item" separator=",">
                            (#{item.id,jdbcType=NUMERIC}, #{item.title,jdbcType=VARCHAR}, #{item.content,jdbcType=VARCHAR}, #{item.money,jdbcType=DECIMAL}, #{item.age,jdbcType=NUMERIC}, #{item.createTime,jdbcType=TIMESTAMP})
                        </foreach>
                    </insert>
                    <insert id="insertAll">
                        insert into t_blog(id, title, content, money, age, create_time)
                        values (#{id,jdbcType=NUMERIC}, #{title,jdbcType=VARCHAR}, #{content,jdbcType=VARCHAR}, #{money,jdbcType=DECIMAL}, #{age,jdbcType=NUMERIC}, #{createTime,jdbcType=TIMESTAMP})
                    </insert>
                </mapper>
                """;
            myFixture.configureByText("BlogInsertMapper.xml", mapper);
            reformat();
            String adaptiveOut = myFixture.getEditor().getDocument().getText();
            for (String line : adaptiveOut.split("\n")) {
                if (line.contains("#{")) {
                    assertTrue("Adaptive fallback (100 cols) exceeded: " + line, line.length() <= 100);
                }
            }
            reformat();
            assertEquals("Adaptive reformat must be idempotent", adaptiveOut, myFixture.getEditor().getDocument().getText());

            settings.getSqlFormatter().setInsertWidthMode("FIXED");
            settings.getSqlFormatter().setInsertMaxLineLength(70);
            reformat();
            String fixedOut = myFixture.getEditor().getDocument().getText();
            assertTrue("FIXED(70) should wrap INSERT columns or VALUES", !fixedOut.equals(adaptiveOut));
            for (String line : fixedOut.split("\n")) {
                if (line.contains("#{") || line.contains("t_blog(")) {
                    assertTrue("Fixed(70) line exceeded: " + line, line.length() <= 70);
                }
            }
            reformat();
            assertEquals("Fixed reformat must be idempotent", fixedOut, myFixture.getEditor().getDocument().getText());
        } finally {
            settings.getSqlFormatter().setInsertWidthMode(previousMode);
            settings.getSqlFormatter().setInsertMaxLineLength(previousFixedWidth);
        }
    }

    public void testFormatSqlActionSelectionInsideTagOnlyFormatsThatTag() {
        MybatisXSettings.getInstance().setEnableSqlFormatter(Boolean.TRUE);
        MybatisXSettings.getInstance().setShowFormatSqlAction(Boolean.TRUE);
        String mapper = """
            <mapper namespace="com.example.SelectionMapper">
                <select id="selectById">select id, title from t_blog where id = #{id} and status = 1</select>
                <insert id="insertBlog">insert into t_blog(id, title) values (#{id}, #{title})</insert>
            </mapper>
            """;
        myFixture.configureByText("SelectionMapper.xml", mapper);

        // Select only the ID string "selectById" inside <select id="selectById">
        int idStart = mapper.indexOf("selectById");
        int idEnd = idStart + "selectById".length();
        myFixture.getEditor().getSelectionModel().setSelection(idStart, idEnd);

        myFixture.testAction(new com.baomidou.plugin.idea.mybatisx.format.action.FormatSqlAction());

        String out = myFixture.getEditor().getDocument().getText();
        assertFalse("Selected <select> tag should be formatted", out.contains("select id, title from t_blog where id = #{id} and status = 1"));
        assertTrue("Selected <select> tag should keep its id", out.contains("<select id=\"selectById\">"));
        assertTrue("Unselected <insert> tag must remain untouched", out.contains("<insert id=\"insertBlog\">insert into t_blog(id, title) values (#{id}, #{title})</insert>"));
    }

    public void testAnnotationSqlOptionsAndStyle() {
        addMybatisAnnotations();
        MybatisXSettings settings = MybatisXSettings.getInstance();
        Boolean prevFormatAnn = settings.getSqlFormatter().getFormatAnnotationSql();
        String prevStyle = settings.getSqlFormatter().getAnnotationSqlStyle();
        try {
            // 1. formatAnnotationSql = false skips annotation SQL reformatting
            settings.getSqlFormatter().setFormatAnnotationSql(Boolean.FALSE);
            String rawJava = """
                package demo;
                import org.apache.ibatis.annotations.*;
                public interface AnnOptionMapper {
                    @Select("select   id, title from t_blog where id = #{id}")
                    Object selectById(@Param("id") Long id);
                }
                """;
            myFixture.configureByText("AnnOptionMapper.java", rawJava);
            reformat();
            assertTrue("Expected unformatted SQL when formatAnnotationSql is false",
                myFixture.getEditor().getDocument().getText().contains("select   id, title from t_blog"));

            // 2. formatAnnotationSql = true + STRING_ARRAY converts single-line literal into array
            settings.getSqlFormatter().setFormatAnnotationSql(Boolean.TRUE);
            settings.getSqlFormatter().setAnnotationSqlStyle("STRING_ARRAY");
            reformat();
            String arrayOut = myFixture.getEditor().getDocument().getText();
            assertTrue("Expected string array style @Select({ ... }), got:\n" + arrayOut,
                arrayOut.contains("@Select({") && arrayOut.contains("SELECT id"));
        } finally {
            settings.getSqlFormatter().setFormatAnnotationSql(prevFormatAnn);
            settings.getSqlFormatter().setAnnotationSqlStyle(prevStyle);
        }
    }

    public void testKotlinMapperFormatActionSymmetryAndAnnotationPreview() {
        MybatisXSettings settings = MybatisXSettings.getInstance();
        Boolean prevFormatAnn = settings.getSqlFormatter().getFormatAnnotationSql();
        String prevStyle = settings.getSqlFormatter().getAnnotationSqlStyle();
        Integer prevIndent = settings.getSqlFormatter().getIndentSize();
        try {
            // #10: Symmetry helper returns false during implicit Generate / Paste commands
            WriteCommandAction.runWriteCommandAction(getProject(), "Generate", null, () ->
                assertFalse("Generate command should skip SQL post-format symmetrically",
                    com.baomidou.plugin.idea.mybatisx.format.ide.MybatisSqlPostFormatProcessor.isReformatCommandAllowed())
            );
            assertTrue(com.baomidou.plugin.idea.mybatisx.format.ide.MybatisSqlPostFormatProcessor.isReformatCommandAllowed());

            // #11: FormatSqlAction + Kotlin Mapper (.kt) annotation formatting
            settings.getSqlFormatter().setFormatAnnotationSql(Boolean.TRUE);
            settings.getSqlFormatter().setAnnotationSqlStyle("STRING_ARRAY");
            myFixture.configureByText("KotlinBlogMapper.kt", """
                package demo
                import org.apache.ibatis.annotations.Select
                interface KotlinBlogMapper {
                    @Select("select id, title from t_blog where id = #{id}")
                    fun selectById(id: Long): Any?
                }
                """);
            com.baomidou.plugin.idea.mybatisx.format.action.FormatSqlAction action =
                new com.baomidou.plugin.idea.mybatisx.format.action.FormatSqlAction();
            var presentation = myFixture.testAction(action);
            assertTrue("FormatSqlAction should be enabled on .kt mapper", presentation.isEnabledAndVisible());
            String ktOut = myFixture.getEditor().getDocument().getText();
            assertTrue("Expected Kotlin array annotation formatting, got:\n" + ktOut,
                ktOut.contains("@Select([") && ktOut.contains("SELECT id,"));

            // #12: Preview uses Java 4-space methodIndent even if SQL indentSize=2, and respects annotationSqlStyle when disabled
            settings.getSqlFormatter().setIndentSize(2);
            settings.getSqlFormatter().setFormatAnnotationSql(Boolean.FALSE);
            settings.getSqlFormatter().setAnnotationSqlStyle("STRING_CONCAT");
            var facade = new com.baomidou.plugin.idea.mybatisx.format.SqlFormatterFacade(
                settings.getSqlFormatter().toSqlFormatterConfig()
            );
            String preview = com.baomidou.plugin.idea.mybatisx.format.ide.MybatisSqlPostFormatProcessor
                .formatAnnotationPreview("select id, name\nfrom t_user", facade, null);
            assertTrue("Preview outer @Select must use 4-space Java indent:\n" + preview,
                preview.contains("\n    @Select("));
            assertTrue("Preview disabled formatAnnotationSql should still reflect STRING_CONCAT:\n" + preview,
                preview.contains("\"select id, name \" +\n            \"from t_user\""));
        } finally {
            settings.getSqlFormatter().setFormatAnnotationSql(prevFormatAnn);
            settings.getSqlFormatter().setAnnotationSqlStyle(prevStyle);
            settings.getSqlFormatter().setIndentSize(prevIndent);
        }
    }
}
