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
    private Boolean previousReformatAtCaretOnly;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        MybatisXSettings settings = MybatisXSettings.getInstance();
        previousEnabled = settings.getEnableSqlFormatter();
        previousReformatAtCaretOnly = settings.getReformatStatementAtCaretOnly();
        settings.setEnableSqlFormatter(Boolean.TRUE);
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            MybatisXSettings settings = MybatisXSettings.getInstance();
            settings.setEnableSqlFormatter(previousEnabled);
            settings.setReformatStatementAtCaretOnly(previousReformatAtCaretOnly);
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

    public void testDefaultsEnableFormatting() {
        MybatisXSettings settings = MybatisXSettings.getInstance();
        assertTrue("SQL formatting should be enabled by default", settings.isSqlFormatterEnabled());
        assertTrue("Caret-only statement formatting should be enabled by default", settings.isReformatStatementAtCaretOnly());
    }

    public void testFormatSqlActionFollowsEnableSwitch() {
        myFixture.configureByText("ActionMapper.xml", """
            <mapper namespace="com.example.ActionMapper">
                <select id="selectById">select id from t_blog</select>
            </mapper>
            """);
        var action = new com.baomidou.plugin.idea.mybatisx.format.action.FormatSqlAction();
        MybatisXSettings.getInstance().setEnableSqlFormatter(Boolean.TRUE);
        var enabledPresentation = myFixture.testAction(action);
        assertTrue("FormatSqlAction should be visible when SQL Formatter is enabled", enabledPresentation.isEnabledAndVisible());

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
        Integer previousMaxLineLength = settings.getSqlFormatter().getMaxLineLength();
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

            settings.getSqlFormatter().setMaxLineLength(70);
            reformat();
            String fixedOut = myFixture.getEditor().getDocument().getText();
            assertTrue("maxLineLength(70) should wrap INSERT columns or VALUES", !fixedOut.equals(adaptiveOut));
            for (String line : fixedOut.split("\n")) {
                if (line.contains("#{") || line.contains("t_blog(")) {
                    assertTrue("maxLineLength(70) line exceeded: " + line, line.length() <= 70);
                }
            }
            reformat();
            assertEquals("Fixed reformat must be idempotent", fixedOut, myFixture.getEditor().getDocument().getText());
        } finally {
            settings.getSqlFormatter().setMaxLineLength(previousMaxLineLength);
            settings.getSqlFormatter().setInsertWidthMode(previousMode);
            settings.getSqlFormatter().setInsertMaxLineLength(previousFixedWidth);
        }
    }

    public void testFormatSqlActionSelectionInsideTagOnlyFormatsThatTag() {
        MybatisXSettings.getInstance().setEnableSqlFormatter(Boolean.TRUE);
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
        Integer previousMaxLineLength = settings.getSqlFormatter().getMaxLineLength();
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
        Integer previousMaxLineLength = settings.getSqlFormatter().getMaxLineLength();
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

    public void testReformatAndFormatSqlActionCaretBehaviorInMapperXml() {
        MybatisXSettings settings = MybatisXSettings.getInstance();
        settings.setEnableSqlFormatter(Boolean.TRUE);
        settings.setReformatStatementAtCaretOnly(Boolean.TRUE);

        String mapper = """
            <mapper namespace="com.example.CaretMapper">
                <resultMap id="BaseMap" type="com.example.Blog">
                    <id column="id" property="id"/>
                </resultMap>
                <select id="selectById">select id, title from t_blog <where><if test="id != null">and id = #{id}</if></where></select>
                <insert id="insertBlog">insert into t_blog(id, title) values (#{id}, #{title})</insert>
            </mapper>
            """;

        // 1. Ctrl+Alt+L with caret on <select id="select|ById"> (no selection) formats ONLY <select> and preserves caret on id
        myFixture.configureByText("CaretReformatIdMapper.xml", mapper);
        int idCaretOffset = mapper.indexOf("selectById") + "select".length();
        myFixture.getEditor().getCaretModel().moveToOffset(idCaretOffset);
        reformat();
        String outAfterIdReformat = myFixture.getEditor().getDocument().getText();
        assertFalse("Enclosing <select> should be formatted when caret is on id attribute",
            outAfterIdReformat.contains("select id, title from t_blog"));
        assertTrue("Other <insert> tag must remain untouched",
            outAfterIdReformat.contains("<insert id=\"insertBlog\">insert into t_blog(id, title) values (#{id}, #{title})</insert>"));
        assertEquals("Caret on <select id=...> should stay at the exact offset",
            idCaretOffset, myFixture.getEditor().getCaretModel().getOffset());

        // 2. Ctrl+Alt+L with caret inside inner <if> dynamic tag formats ONLY enclosing <select>
        myFixture.configureByText("CaretReformatDynamicMapper.xml", mapper);
        myFixture.getEditor().getCaretModel().moveToOffset(mapper.indexOf("test=\"id != null\"") + 5);
        reformat();
        String outAfterIfReformat = myFixture.getEditor().getDocument().getText();
        assertFalse("Enclosing <select> should be formatted when caret is inside <if>",
            outAfterIfReformat.contains("select id, title from t_blog"));
        assertTrue("Other <insert> tag must remain untouched when caret is inside <if>",
            outAfterIfReformat.contains("<insert id=\"insertBlog\">insert into t_blog(id, title) values (#{id}, #{title})</insert>"));

        // 3. Ctrl+Alt+L with caret outside statement tags (inside <resultMap>) formats the entire file
        myFixture.configureByText("CaretReformatOutsideMapper.xml", mapper);
        myFixture.getEditor().getCaretModel().moveToOffset(mapper.indexOf("BaseMap"));
        reformat();
        String outAfterOutsideReformat = myFixture.getEditor().getDocument().getText();
        assertFalse("<select> should be formatted when caret is outside statement tags",
            outAfterOutsideReformat.contains("select id, title from t_blog"));
        assertFalse("<insert> should also be formatted when caret is outside statement tags",
            outAfterOutsideReformat.contains("insert into t_blog(id, title) values (#{id}, #{title})"));

        // 4. FormatSqlAction with caret on <select id="select|ById"> (no selection) formats ONLY <select>
        var formatAction = new com.baomidou.plugin.idea.mybatisx.format.action.FormatSqlAction();
        myFixture.configureByText("CaretActionInsideMapper.xml", mapper);
        myFixture.getEditor().getCaretModel().moveToOffset(idCaretOffset);
        myFixture.testAction(formatAction);
        String outAfterActionInside = myFixture.getEditor().getDocument().getText();
        assertFalse("FormatSqlAction should format enclosing <select> when caret is on id attribute",
            outAfterActionInside.contains("select id, title from t_blog"));
        assertTrue("FormatSqlAction should keep other <insert> untouched",
            outAfterActionInside.contains("<insert id=\"insertBlog\">insert into t_blog(id, title) values (#{id}, #{title})</insert>"));

        // 5. FormatSqlAction with caret outside statement tags formats the entire file
        myFixture.configureByText("CaretActionOutsideMapper.xml", mapper);
        myFixture.getEditor().getCaretModel().moveToOffset(mapper.indexOf("BaseMap"));
        myFixture.testAction(formatAction);
        String outAfterActionOutside = myFixture.getEditor().getDocument().getText();
        assertFalse("FormatSqlAction should format <select> when caret is outside statement tags",
            outAfterActionOutside.contains("select id, title from t_blog"));
        assertFalse("FormatSqlAction should format <insert> when caret is outside statement tags",
            outAfterActionOutside.contains("insert into t_blog(id, title) values (#{id}, #{title})"));

        // 6. Disabling reformatStatementAtCaretOnly restores whole-file formatting even when caret is inside <select>
        settings.setReformatStatementAtCaretOnly(Boolean.FALSE);
        myFixture.configureByText("CaretDisabledReformatMapper.xml", mapper);
        myFixture.getEditor().getCaretModel().moveToOffset(idCaretOffset);
        reformat();
        String outDisabledReformat = myFixture.getEditor().getDocument().getText();
        assertFalse("<select> formatted when caret-only option is disabled",
            outDisabledReformat.contains("select id, title from t_blog"));
        assertFalse("<insert> also formatted when caret-only option is disabled",
            outDisabledReformat.contains("insert into t_blog(id, title) values (#{id}, #{title})"));

        myFixture.configureByText("CaretDisabledActionMapper.xml", mapper);
        myFixture.getEditor().getCaretModel().moveToOffset(idCaretOffset);
        myFixture.testAction(formatAction);
        String outDisabledAction = myFixture.getEditor().getDocument().getText();
        assertFalse("FormatSqlAction formats <select> when caret-only option is disabled",
            outDisabledAction.contains("select id, title from t_blog"));
        assertFalse("FormatSqlAction formats <insert> when caret-only option is disabled",
            outDisabledAction.contains("insert into t_blog(id, title) values (#{id}, #{title})"));

        // 7. Boundary check: caret right before '<select' or right after '</select>' is OUTSIDE the tag -> whole file formatted
        settings.setReformatStatementAtCaretOnly(Boolean.TRUE);
        int beforeSelectStart = mapper.indexOf("<select id=\"selectById\">");
        myFixture.configureByText("BoundaryBeforeStartReformatMapper.xml", mapper);
        myFixture.getEditor().getCaretModel().moveToOffset(beforeSelectStart);
        reformat();
        String outBeforeStartReformat = myFixture.getEditor().getDocument().getText();
        assertFalse("Caret right before <select must format <select>",
            outBeforeStartReformat.contains("select id, title from t_blog"));
        assertFalse("Caret right before <select must also format <insert> (whole file)",
            outBeforeStartReformat.contains("insert into t_blog(id, title) values (#{id}, #{title})"));

        int afterSelectEnd = mapper.indexOf("</select>") + "</select>".length();
        myFixture.configureByText("BoundaryAfterEndReformatMapper.xml", mapper);
        myFixture.getEditor().getCaretModel().moveToOffset(afterSelectEnd);
        reformat();
        String outAfterEndReformat = myFixture.getEditor().getDocument().getText();
        assertFalse("Caret right after </select> must format <select>",
            outAfterEndReformat.contains("select id, title from t_blog"));
        assertFalse("Caret right after </select> must also format <insert> (whole file)",
            outAfterEndReformat.contains("insert into t_blog(id, title) values (#{id}, #{title})"));

        myFixture.configureByText("BoundaryBeforeStartActionMapper.xml", mapper);
        myFixture.getEditor().getCaretModel().moveToOffset(beforeSelectStart);
        myFixture.testAction(formatAction);
        String outBeforeStartAction = myFixture.getEditor().getDocument().getText();
        assertFalse("FormatSqlAction right before <select must format whole file",
            outBeforeStartAction.contains("insert into t_blog(id, title) values (#{id}, #{title})"));

        myFixture.configureByText("BoundaryAfterEndActionMapper.xml", mapper);
        myFixture.getEditor().getCaretModel().moveToOffset(afterSelectEnd);
        myFixture.testAction(formatAction);
        String outAfterEndAction = myFixture.getEditor().getDocument().getText();
        assertFalse("FormatSqlAction right after </select> must format whole file",
            outAfterEndAction.contains("insert into t_blog(id, title) values (#{id}, #{title})"));
    }

    public void testCtrlAltLOnInjectedSqlInsideSelectFormatsEnclosingTagOnly() {
        MybatisXSettings settings = MybatisXSettings.getInstance();
        settings.setEnableSqlFormatter(Boolean.TRUE);
        settings.setReformatStatementAtCaretOnly(Boolean.TRUE);

        String mapper = """
            <mapper namespace="com.example.InjectedSqlMapper">
                <select id="selectLatestByBoxNos">
                    SELECT a.id,          a.train_no,
                           a.container_owner_ship
                    FROM t_box a
                    WHERE a.row_num = 1
                </select>
                <insert id="insertBlog">insert into t_blog(id, title) values (#{id}, #{title})</insert>
            </mapper>
            """;

        // Register a temporary injector on <select> XmlText to simulate IntelliJ Database/IntelliLang SQL injection
        com.intellij.lang.Language targetLang = com.intellij.lang.Language.findLanguageByID("SQL");
        if (targetLang == null) {
            targetLang = com.intellij.openapi.fileTypes.PlainTextLanguage.INSTANCE;
        }
        final com.intellij.lang.Language langToInject = targetLang;
        com.intellij.lang.injection.MultiHostInjector injector = new com.intellij.lang.injection.MultiHostInjector() {
            @Override
            public void getLanguagesToInject(@NotNull com.intellij.lang.injection.MultiHostRegistrar registrar,
                                             @NotNull com.intellij.psi.PsiElement context) {
                if (context instanceof com.intellij.psi.xml.XmlText xmlText
                    && xmlText.getParentTag() != null
                    && "select".equals(xmlText.getParentTag().getName())
                    && !xmlText.getText().isBlank()) {
                    registrar.startInjecting(langToInject)
                        .addPlace(null, null, (com.intellij.psi.PsiLanguageInjectionHost) xmlText,
                            com.intellij.openapi.util.TextRange.from(0, xmlText.getTextLength()))
                        .doneInjecting();
                }
            }

            @Override
            public @NotNull java.util.List<? extends Class<? extends com.intellij.psi.PsiElement>> elementsToInjectIn() {
                return java.util.List.of(com.intellij.psi.xml.XmlText.class);
            }
        };

        var disposable = com.intellij.openapi.util.Disposer.newDisposable();
        com.intellij.lang.injection.MultiHostInjector.MULTIHOST_INJECTOR_EP_NAME
            .getPoint(getProject())
            .registerExtension(injector, disposable);
        Integer previousMaxLineLength = settings.getSqlFormatter().getMaxLineLength();
        try {
            myFixture.configureByText("InjectedCaretMapper.xml", mapper);
            int sqlCaretOffset = mapper.indexOf("a.train_no");
            myFixture.getEditor().getCaretModel().moveToOffset(sqlCaretOffset);

            // Obtain injected EditorWindow just as ReformatCodeAction receives when setInjectedContext(true)
            com.intellij.openapi.editor.Editor injectedEditor =
                com.intellij.psi.impl.source.tree.injected.InjectedLanguageEditorUtil
                    .getEditorForInjectedLanguageNoCommit(myFixture.getEditor(), myFixture.getFile());
            assertTrue("Expected EditorWindow when caret is on injected SQL",
                injectedEditor instanceof com.intellij.injected.editor.EditorWindow);

            com.intellij.openapi.actionSystem.AnAction reformatAction =
                com.intellij.openapi.actionSystem.ActionManager.getInstance()
                    .getAction(IdeActions.ACTION_EDITOR_REFORMAT);
            assertTrue("ReformatCode should be overridden by MybatisReformatCodeAction",
                reformatAction instanceof com.baomidou.plugin.idea.mybatisx.format.action.MybatisReformatCodeAction);

            com.intellij.openapi.actionSystem.DataContext injectedContext =
                com.intellij.openapi.actionSystem.impl.SimpleDataContext.builder()
                    .add(com.intellij.openapi.actionSystem.CommonDataKeys.PROJECT, getProject())
                    .add(com.intellij.openapi.actionSystem.CommonDataKeys.EDITOR, injectedEditor)
                    .add(com.intellij.openapi.actionSystem.CommonDataKeys.PSI_FILE,
                        ((com.intellij.injected.editor.EditorWindow) injectedEditor).getInjectedFile())
                    .build();
            com.intellij.openapi.actionSystem.AnActionEvent event =
                com.intellij.openapi.actionSystem.AnActionEvent.createFromAnAction(
                    reformatAction, null, com.intellij.openapi.actionSystem.ActionPlaces.KEYBOARD_SHORTCUT, injectedContext);
            reformatAction.actionPerformed(event);

            String formatted = myFixture.getEditor().getDocument().getText();
            assertFalse("Extra spaces in 'SELECT a.id,          a.train_no' must be formatted",
                formatted.contains("a.id,          a.train_no"));
            assertTrue("Formatted SQL must preserve SELECT a.id",
                formatted.contains("SELECT a.id"));
            assertTrue("Unselected <insert> tag must remain untouched",
                formatted.contains("<insert id=\"insertBlog\">insert into t_blog(id, title) values (#{id}, #{title})</insert>"));
        } finally {
            com.intellij.openapi.util.Disposer.dispose(disposable);
        }
    }

    public void testFormatSqlActionHasNoKeymapConflictAndAcceptsCustomShortcut() {
        com.intellij.openapi.actionSystem.AnAction registered =
            com.intellij.openapi.actionSystem.ActionManager.getInstance()
                .getAction(com.baomidou.plugin.idea.mybatisx.format.action.FormatSqlAction.ACTION_ID);
        assertTrue("mybatisx.formatSql should resolve to FormatSqlAction",
            registered instanceof com.baomidou.plugin.idea.mybatisx.format.action.FormatSqlAction);

        com.intellij.openapi.keymap.Keymap activeKeymap =
            com.intellij.openapi.keymap.KeymapManager.getInstance().getActiveKeymap();
        assertEquals("mybatisx.formatSql must not register a conflicting keymap binding on ReformatCode",
            0, activeKeymap.getShortcuts(com.baomidou.plugin.idea.mybatisx.format.action.FormatSqlAction.ACTION_ID).length);

        // If the user explicitly assigns a custom shortcut to mybatisx.formatSql, it is honored
        com.intellij.openapi.actionSystem.KeyboardShortcut customShortcut =
            com.intellij.openapi.actionSystem.KeyboardShortcut.fromString("ctrl alt shift K");
        assertNotNull(customShortcut);
        activeKeymap.addShortcut(com.baomidou.plugin.idea.mybatisx.format.action.FormatSqlAction.ACTION_ID, customShortcut);
        try {
            assertEquals("Custom mybatisx.formatSql shortcut should be reflected in active keymap",
                com.intellij.openapi.keymap.KeymapUtil.getShortcutText(customShortcut),
                com.intellij.openapi.keymap.KeymapUtil.getShortcutText(
                    com.intellij.openapi.keymap.KeymapUtil.getActiveKeymapShortcuts(
                        com.baomidou.plugin.idea.mybatisx.format.action.FormatSqlAction.ACTION_ID
                    )
                ));
        } finally {
            activeKeymap.removeShortcut(com.baomidou.plugin.idea.mybatisx.format.action.FormatSqlAction.ACTION_ID, customShortcut);
        }

        assertEquals("Removing custom shortcut should leave mybatisx.formatSql unbound again",
            0, activeKeymap.getShortcuts(com.baomidou.plugin.idea.mybatisx.format.action.FormatSqlAction.ACTION_ID).length);
    }

    public void testPostFormatProcessorHasNoDirectKotlinClassReferences() throws Exception {
        for (Class<?> cls : new Class<?>[]{
            com.baomidou.plugin.idea.mybatisx.format.ide.MybatisSqlPostFormatProcessor.class,
            com.baomidou.plugin.idea.mybatisx.format.ide.KotlinAnnotationSqlFormatter.class
        }) {
            String resourceName = cls.getSimpleName() + ".class";
            try (var in = cls.getResourceAsStream(resourceName)) {
                assertNotNull("Expected bytecode resource for " + cls.getName(), in);
                String bytes = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.ISO_8859_1);
                assertFalse(cls.getName() + " must not directly reference org.jetbrains.kotlin.*",
                    bytes.contains("org/jetbrains/kotlin/"));
            }
        }
    }

    public void testReformatCodeActionHasTemplatePresentation() {
        com.intellij.openapi.actionSystem.AnAction reformatAction =
            com.intellij.openapi.actionSystem.ActionManager.getInstance()
                .getAction(IdeActions.ACTION_EDITOR_REFORMAT);
        assertTrue("ReformatCode should be overridden by MybatisReformatCodeAction",
            reformatAction instanceof com.baomidou.plugin.idea.mybatisx.format.action.MybatisReformatCodeAction);

        com.intellij.openapi.actionSystem.Presentation template = reformatAction.getTemplatePresentation();
        assertNotNull("ReformatCode template text must not be null", template.getText());
        assertFalse("ReformatCode template text must not be blank", template.getText().isBlank());
        assertNotNull("ReformatCode template description must not be null", template.getDescription());
        assertFalse("ReformatCode template description must not be blank", template.getDescription().isBlank());
        assertNotNull("ReformatCode template icon must not be null", template.getIcon());

        myFixture.configureByText("MenuCheckMapper.xml", """
            <?xml version="1.0" encoding="UTF-8" ?>
            <!DOCTYPE mapper PUBLIC "-//mybatis.org//DTD Mapper 3.0//EN" "http://mybatis.org/dtd/mybatis-3-mapper.dtd">
            <mapper namespace="com.example.MenuCheckMapper">
                <select id="selectOne">select 1</select>
            </mapper>
            """);

        com.intellij.openapi.actionSystem.DataContext editorContext =
            com.intellij.openapi.actionSystem.impl.SimpleDataContext.builder()
                .add(com.intellij.openapi.actionSystem.CommonDataKeys.PROJECT, getProject())
                .add(com.intellij.openapi.actionSystem.CommonDataKeys.EDITOR, myFixture.getEditor())
                .build();
        for (String place : new String[]{
            com.intellij.openapi.actionSystem.ActionPlaces.MAIN_MENU,
            com.intellij.openapi.actionSystem.ActionPlaces.EDITOR_POPUP
        }) {
            com.intellij.openapi.actionSystem.AnActionEvent event =
                com.intellij.openapi.actionSystem.AnActionEvent.createFromAnAction(
                    reformatAction, null, place, editorContext);
            com.intellij.openapi.application.ApplicationManager.getApplication()
                .runReadAction(() -> reformatAction.update(event));
            assertTrue("ReformatCode must remain visible in " + place, event.getPresentation().isVisible());
            assertNotNull("ReformatCode text must not be null in " + place, event.getPresentation().getText());
            assertFalse("ReformatCode text must not be blank in " + place, event.getPresentation().getText().isBlank());
        }

        com.intellij.openapi.actionSystem.DataContext projectViewContext =
            com.intellij.openapi.actionSystem.impl.SimpleDataContext.builder()
                .add(com.intellij.openapi.actionSystem.CommonDataKeys.PROJECT, getProject())
                .add(com.intellij.openapi.actionSystem.CommonDataKeys.VIRTUAL_FILE_ARRAY,
                    new com.intellij.openapi.vfs.VirtualFile[]{myFixture.getFile().getVirtualFile()})
                .build();
        com.intellij.openapi.actionSystem.AnActionEvent projectViewEvent =
            com.intellij.openapi.actionSystem.AnActionEvent.createFromAnAction(
                reformatAction, null, com.intellij.openapi.actionSystem.ActionPlaces.PROJECT_VIEW_POPUP, projectViewContext);
        com.intellij.openapi.application.ApplicationManager.getApplication()
            .runReadAction(() -> reformatAction.update(projectViewEvent));
        assertTrue("ReformatCode must remain visible in ProjectViewPopup",
            projectViewEvent.getPresentation().isVisible());
        assertNotNull("ReformatCode text must not be null in ProjectViewPopup",
            projectViewEvent.getPresentation().getText());
        assertFalse("ReformatCode text must not be blank in ProjectViewPopup",
            projectViewEvent.getPresentation().getText().isBlank());
    }
}
