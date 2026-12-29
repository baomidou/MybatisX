package com.baomidou.plugin.idea.mybatisx.inspection;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.intellij.codeInsight.daemon.impl.HighlightInfo;
import com.intellij.codeInsight.intention.IntentionAction;
import com.intellij.pom.java.LanguageLevel;
import com.intellij.testFramework.IdeaTestUtil;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.jetbrains.annotations.NotNull;
import org.junit.Test;

import java.util.List;

/**
 * Tests {@link MapperAnnotationTextBlockInspection} and its Text Block quick-fix.
 */
public class MapperAnnotationTextBlockInspectionTest extends LightJavaCodeInsightFixtureTestCase {

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return JAVA_21;
    }

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        myFixture.enableInspections(MapperAnnotationTextBlockInspection.class);
        myFixture.addClass(
            "package org.apache.ibatis.annotations;\n" +
                "public @interface Update { String[] value(); }\n"
        );
        myFixture.addClass(
            "package org.apache.ibatis.annotations;\n" +
                "public @interface Select { String[] value(); }\n"
        );
        myFixture.addClass(
            "package org.apache.ibatis.annotations;\n" +
                "public @interface Param { String value(); }\n"
        );
    }

    @Test
    public void testArrayScriptWithConcatenationSuggestsAndConvertsOnJdk21() {
        myFixture.configureByText("WfTaskListDao.java",
            """
            package demo;
            import org.apache.ibatis.annotations.Param;
            import org.apache.ibatis.annotations.Update;
            public interface WfTaskListDao {
                @Update(<caret>{
                    "<script>",
                    "update sys_wf_task_list",
                    "set task_flag = 0",
                    "where func_id not in ('eqEntering','bigPartEnter','eqReceive','mlAssessPlan','maMaintainApply','maPlanMonth') " +
                        "and finish_date is null and data_id in",
                    "<foreach item='id' collection='ids' open='(' separator=',' close=')'>",
                    "#{id}",
                    "</foreach>",
                    "</script>"
                })
                int batchSetTaskFlag(@Param("ids") Long[] ids);
            }
            """);

        List<HighlightInfo> hints = findTextBlockHints();
        assertEquals("Expected one Text Block suggestion on JDK 21, got: " + hints, 1, hints.size());

        IntentionAction fix = myFixture.findSingleIntention(
            MybatisXBundle.message("mapperAnnotation.inspection.textBlock.fix")
        );
        myFixture.launchAction(fix);

        String expected =
            """
            package demo;
            import org.apache.ibatis.annotations.Param;
            import org.apache.ibatis.annotations.Update;
            public interface WfTaskListDao {
                @Update(\"""
                    <script>
                    update sys_wf_task_list
                    set task_flag = 0
                    where func_id not in ('eqEntering','bigPartEnter','eqReceive','mlAssessPlan','maMaintainApply','maPlanMonth') and finish_date is null and data_id in
                    <foreach item='id' collection='ids' open='(' separator=',' close=')'>
                    #{id}
                    </foreach>
                    </script>
                    \""")
                int batchSetTaskFlag(@Param("ids") Long[] ids);
            }
            """;
        assertEquals(expected, myFixture.getFile().getText());
        assertEmpty(findTextBlockHints());
    }

    @Test
    public void testDoesNotSuggestOnJdk17() {
        IdeaTestUtil.withLevel(getModule(), LanguageLevel.JDK_17, () -> {
            myFixture.configureByText("Jdk17Mapper.java",
                """
                package demo;
                import org.apache.ibatis.annotations.Param;
                import org.apache.ibatis.annotations.Update;
                public interface Jdk17Mapper {
                    @Update({
                        "<script>",
                        "update sys_wf_task_list",
                        "set task_flag = 0",
                        "</script>"
                    })
                    int batchSetTaskFlag(@Param("ids") Long[] ids);
                }
                """);

            assertEmpty(findTextBlockHints());
        });
    }

    @Test
    public void testStringConcatenationConvertsToTextBlock() {
        myFixture.configureByText("ConcatMapper.java",
            """
            package demo;
            import org.apache.ibatis.annotations.Select;
            public interface ConcatMapper {
                @Select(<caret>"SELECT * " + "FROM t_user " + "WHERE id = #{id}")
                Object findById(Long id);
            }
            """);

        assertEquals(1, findTextBlockHints().size());
        IntentionAction fix = myFixture.findSingleIntention(
            MybatisXBundle.message("mapperAnnotation.inspection.textBlock.fix")
        );
        myFixture.launchAction(fix);

        String expected =
            """
            package demo;
            import org.apache.ibatis.annotations.Select;
            public interface ConcatMapper {
                @Select(\"""
                    SELECT *
                    FROM t_user
                    WHERE id = #{id}
                    \""")
                Object findById(Long id);
            }
            """;
        assertEquals(expected, myFixture.getFile().getText());
    }

    @Test
    public void testDoesNotBreakInsideSingleQuotedSqlLiteral() {
        myFixture.configureByText("QuotedConcatMapper.java",
            """
            package demo;
            import org.apache.ibatis.annotations.Select;
            public interface QuotedConcatMapper {
                @Select("SELECT a FROM t WHERE name = 'foo " + "bar'")
                Object find();
            }
            """);

        assertEmpty(findTextBlockHints());
    }

    @Test
    public void testNamedValueAttributeAndEscaping() {
        myFixture.configureByText("NamedValueMapper.java",
            """
            package demo;
            import org.apache.ibatis.annotations.Select;
            public interface NamedValueMapper {
                @Select(value = <caret>{
                    "SELECT 'a\\\\b'",
                    "FROM \\"\\"\\"tbl\\"\\"\\""
                })
                Object find();
            }
            """);

        assertEquals(1, findTextBlockHints().size());
        IntentionAction fix = myFixture.findSingleIntention(
            MybatisXBundle.message("mapperAnnotation.inspection.textBlock.fix")
        );
        myFixture.launchAction(fix);

        String text = myFixture.getFile().getText();
        assertTrue("Expected value = text block, got:\n" + text, text.contains("@Select(value = \"\"\"\n"));
        assertTrue("Expected escaped backslash, got:\n" + text, text.contains("SELECT 'a\\\\b'"));
        assertTrue("Expected escaped triple quotes, got:\n" + text, text.contains("FROM \\\"\"\"tbl\\\"\"\""));
    }

    @Test
    public void testSkipsNonConvertibleAndAlreadyTextBlockForms() {
        myFixture.configureByText("SkipMapper.java",
            """
            package demo;
            import org.apache.ibatis.annotations.Select;
            public interface SkipMapper {
                String PREFIX = "SELECT *";

                @Select(\"""
                    SELECT *
                    FROM t_user
                    \""")
                Object alreadyTextBlock();

                @Select({"SELECT 1"})
                int singleElementArray();

                @Select("SELECT 1")
                int singleString();

                @Select({PREFIX, "FROM t_user"})
                Object withConstant();

                @Select({
                    "SELECT *", // keep comment
                    "FROM t_user"
                })
                Object withComment();
            }
            """);

        assertEmpty(findTextBlockHints());
    }

    private List<HighlightInfo> findTextBlockHints() {
        String expectedMessage = MybatisXBundle.message("mapperAnnotation.inspection.textBlock.message");
        return myFixture.doHighlighting().stream()
            .filter(info -> expectedMessage.equals(info.getDescription()))
            .toList();
    }
}
