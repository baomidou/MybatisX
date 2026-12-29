package com.baomidou.plugin.idea.mybatisx.inspection;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.inspection.MapperAnnotationTextBlockInspection.BatchConvertResult;
import com.baomidou.plugin.idea.mybatisx.inspection.MapperAnnotationTextBlockInspection.ScanResult;
import com.intellij.codeInsight.daemon.impl.HighlightInfo;
import com.intellij.codeInsight.hints.BlockConstraints;
import com.intellij.codeInsight.hints.HorizontalConstraints;
import com.intellij.codeInsight.hints.InlayHintsCollector;
import com.intellij.codeInsight.hints.InlayHintsSink;
import com.intellij.codeInsight.hints.NoSettings;
import com.intellij.codeInsight.hints.presentation.InlayPresentation;
import com.intellij.codeInsight.hints.presentation.RootInlayPresentation;
import com.intellij.codeInsight.intention.IntentionAction;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.pom.java.LanguageLevel;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.PsiAnnotation;
import com.intellij.testFramework.IdeaTestUtil;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.jetbrains.annotations.NotNull;
import org.junit.Test;

import java.util.ArrayList;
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

    @Test
    public void testWholeFileQuickFixConvertsAllAnnotationsBottomToTop() {
        myFixture.configureByText("MultiMapper.java",
            """
            package demo;
            import org.apache.ibatis.annotations.Param;
            import org.apache.ibatis.annotations.Select;
            import org.apache.ibatis.annotations.Update;
            public interface MultiMapper {
                @Select(<caret>{
                    "SELECT *",
                    "FROM t_user",
                    "WHERE id = #{id}"
                })
                Object find(@Param("id") Long id);

                @Update({
                    "<script>",
                    "UPDATE t_user",
                    "SET status = 0",
                    "WHERE id = #{id}",
                    "</script>"
                })
                int disable(@Param("id") Long id);
            }
            """);

        assertEquals(2, findTextBlockHints().size());

        IntentionAction fileFix = myFixture.findSingleIntention(
            MybatisXBundle.message("mapperAnnotation.inspection.textBlock.fix.file", 2)
        );
        myFixture.launchAction(fileFix);

        String expected =
            """
            package demo;
            import org.apache.ibatis.annotations.Param;
            import org.apache.ibatis.annotations.Select;
            import org.apache.ibatis.annotations.Update;
            public interface MultiMapper {
                @Select(\"""
                    SELECT *
                    FROM t_user
                    WHERE id = #{id}
                    \""")
                Object find(@Param("id") Long id);

                @Update(\"""
                    <script>
                    UPDATE t_user
                    SET status = 0
                    WHERE id = #{id}
                    </script>
                    \""")
                int disable(@Param("id") Long id);
            }
            """;
        assertEquals(expected, myFixture.getFile().getText());
        assertEmpty(findTextBlockHints());
    }

    @Test
    public void testSingleAnnotationFileOmitsWholeFileQuickFix() {
        myFixture.configureByText("SingleMapper.java",
            """
            package demo;
            import org.apache.ibatis.annotations.Select;
            public interface SingleMapper {
                @Select(<caret>{
                    "SELECT *",
                    "FROM t_user"
                })
                Object find();
            }
            """);

        assertEquals(1, findTextBlockHints().size());
        String wholeFileText = MybatisXBundle.message("mapperAnnotation.inspection.textBlock.fix.file", 1);
        assertTrue(myFixture.getAvailableIntentions().stream()
            .noneMatch(a -> wholeFileText.equals(a.getText())));
    }

    @Test
    public void testScanAndBatchConvertDirectory() {
        PsiFile f1 = myFixture.addFileToProject("dao/FirstDao.java",
            """
            package dao;
            import org.apache.ibatis.annotations.Select;
            public interface FirstDao {
                @Select({"SELECT *", "FROM t_a"})
                Object a();
            }
            """);
        PsiFile f2 = myFixture.addFileToProject("dao/sub/SecondDao.java",
            """
            package dao.sub;
            import org.apache.ibatis.annotations.Update;
            public interface SecondDao {
                @Update({"UPDATE t_b", "SET c = 1"})
                int b();
                @Update("UPDATE t_b " + "SET c = 2")
                int c();
            }
            """);
        myFixture.addFileToProject("dao/CleanDao.java",
            """
            package dao;
            import org.apache.ibatis.annotations.Select;
            public interface CleanDao {
                @Select("SELECT 1")
                int one();
            }
            """);

        VirtualFile daoDir = f1.getVirtualFile().getParent();
        ScanResult scan = MapperAnnotationTextBlockInspection.scanTargets(getProject(), List.of(daoDir), null);
        assertEquals(3, scan.totalJavaFiles());
        assertEquals(0, scan.skippedJdkFiles());
        assertEquals(2, scan.entries().size());
        assertEquals(3, scan.totalAnnotations());

        BatchConvertResult result = MapperAnnotationTextBlockInspection.convertFiles(
            getProject(), List.of(f1.getVirtualFile(), f2.getVirtualFile())
        );
        assertEquals(2, result.convertedFiles());
        assertEquals(3, result.convertedAnnotations());
        assertTrue(f1.getText().contains("@Select(\"\"\"\n"));
        assertTrue(f2.getText().contains("@Update(\"\"\"\n"));
        assertEquals(0, MapperAnnotationTextBlockInspection.scanTargets(getProject(), List.of(daoDir), null).entries().size());

        // JDK 17 skips conversion
        IdeaTestUtil.withLevel(getModule(), LanguageLevel.JDK_17, () -> {
            PsiFile jdk17File = myFixture.addFileToProject("dao/LegacyDao.java",
                """
                package dao;
                import org.apache.ibatis.annotations.Select;
                public interface LegacyDao {
                    @Select({"SELECT *", "FROM t_legacy"})
                    Object find();
                }
                """);
            ScanResult legacyScan = MapperAnnotationTextBlockInspection.scanTargets(
                getProject(), List.of(jdk17File.getVirtualFile()), null
            );
            assertEquals(1, legacyScan.skippedJdkFiles());
            assertEmpty(legacyScan.entries());
        });
    }

    @Test
    public void testInlayHintsProviderCollectsAboveConvertibleAnnotationsOnJdk21Only() {
        PsiJavaFile file = (PsiJavaFile) myFixture.configureByText("InlayMapper.java",
            """
            package demo;
            import org.apache.ibatis.annotations.Select;
            public interface InlayMapper {
                @Select({"SELECT *", "FROM t_user"})
                Object find();

                @Select("SELECT 1")
                int one();
            }
            """);

        MapperAnnotationTextBlockInlayHintsProvider provider = new MapperAnnotationTextBlockInlayHintsProvider();
        List<Integer> offsets = new ArrayList<>();
        InlayHintsSink recordingSink = new InlayHintsSink() {
            @Override
            public void addInlineElement(int offset, boolean relatesToPrecedingText,
                                         @NotNull InlayPresentation presentation, boolean placeAtTheEndOfLine) {
            }

            @Override
            public void addInlineElement(int offset,
                                         @NotNull RootInlayPresentation<?> presentation,
                                         @NotNull HorizontalConstraints constraints) {
            }

            @Override
            public void addBlockElement(int offset, boolean relatesToPrecedingText, boolean showAbove,
                                        int priority, @NotNull InlayPresentation presentation) {
                offsets.add(offset);
            }

            @Override
            public void addBlockElement(int offset, boolean showAbove,
                                        @NotNull RootInlayPresentation<?> presentation,
                                        @NotNull BlockConstraints constraints) {
                offsets.add(offset);
            }
        };

        InlayHintsCollector collector = provider.getCollectorFor(file, myFixture.getEditor(), new NoSettings(), recordingSink);
        assertNotNull("Expected inlay collector on JDK 21", collector);
        for (PsiAnnotation annotation : PsiTreeUtil.findChildrenOfType(file, PsiAnnotation.class)) {
            collector.collect(annotation, myFixture.getEditor(), recordingSink);
        }
        assertEquals("Expected one inlay hint above convertible @Select only", 1, offsets.size());

        IdeaTestUtil.withLevel(getModule(), LanguageLevel.JDK_17, () -> {
            assertNull("Expected no inlay collector on JDK 17",
                provider.getCollectorFor(file, myFixture.getEditor(), new NoSettings(), recordingSink));
        });
    }

    private List<HighlightInfo> findTextBlockHints() {
        String expectedMessage = MybatisXBundle.message("mapperAnnotation.inspection.textBlock.message");
        return myFixture.doHighlighting().stream()
            .filter(info -> expectedMessage.equals(info.getDescription()))
            .toList();
    }
}
