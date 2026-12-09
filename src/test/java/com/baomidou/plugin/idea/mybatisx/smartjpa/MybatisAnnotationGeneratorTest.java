package com.baomidou.plugin.idea.mybatisx.smartjpa;

import com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings;
import com.baomidou.plugin.idea.mybatisx.smartjpa.common.MapperClassGenerateFactory;
import com.baomidou.plugin.idea.mybatisx.smartjpa.common.iftest.ConditionFieldWrapper;
import com.baomidou.plugin.idea.mybatisx.smartjpa.common.iftest.NeverContainsFieldWrapper;
import com.baomidou.plugin.idea.mybatisx.smartjpa.component.TypeDescriptor;
import com.baomidou.plugin.idea.mybatisx.smartjpa.operate.generate.MybatisAnnotationGenerator;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.jetbrains.annotations.NotNull;
import org.junit.Test;

import java.util.Collections;
import java.util.List;

/**
 * Tests {@link MybatisAnnotationGenerator} output under both JDK 17+ text block mode
 * (default) and legacy pre-JDK 17 string concatenation mode.
 */
public class MybatisAnnotationGeneratorTest extends LightJavaCodeInsightFixtureTestCase {

    private Boolean previousUseJdk17TextBlock;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        previousUseJdk17TextBlock = MybatisXSettings.getInstance().getUseJdk17TextBlock();
        myFixture.addClass("package org.apache.ibatis.annotations; public @interface Select { String[] value(); }");
        myFixture.addClass("package org.apache.ibatis.annotations; public @interface Insert { String[] value(); }");
        myFixture.addClass("package org.apache.ibatis.annotations; public @interface Update { String[] value(); }");
        myFixture.addClass("package org.apache.ibatis.annotations; public @interface Delete { String[] value(); }");
        myFixture.addClass("package org.apache.ibatis.annotations; public @interface ResultMap { String[] value(); }");
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            MybatisXSettings.getInstance().setUseJdk17TextBlock(previousUseJdk17TextBlock);
        } finally {
            super.tearDown();
        }
    }

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return JAVA_17;
    }

    @Test
    public void testDefaultSettingsIsJdk17Plus() {
        assertTrue("Default MybatisXSettings should enable JDK 17+ text block",
            MybatisXSettings.getInstance().isUseJdk17TextBlock());
    }

    @Test
    public void testJavaAnnotationGenerationWithJdk17TextBlock() {
        MybatisXSettings.getInstance().setUseJdk17TextBlock(Boolean.TRUE);
        String sqlBody = "\nselect id, title\nfrom blog\nwhere <if test=\"title != null\">title = #{title}</if>\n";

        String selectText = generateMethodInJavaMapper("selectByTitle",
            gen -> gen.generateSelect("selectByTitle", sqlBody, false, "BaseResultMap", null, Collections.emptyList(), null));
        assertTrue("Expected @ResultMap annotation, got:\n" + selectText,
            selectText.contains("@ResultMap(\"BaseResultMap\")"));
        assertTrue("Expected @Select text block without escaped quotes, got:\n" + selectText,
            selectText.contains("@Select(\"\"\"\n") && selectText.contains("<if test=\"title != null\">") && selectText.contains("\"\"\")"));
        assertFalse("Did not expect legacy string concatenation in JDK 17+ mode",
            selectText.contains("+ \""));

        String insertText = generateMethodInJavaMapper("insertBlog",
            gen -> gen.generateInsert("insertBlog", "\ninsert into blog(title) values (#{title})\n"));
        assertTrue("Expected @Insert text block, got:\n" + insertText,
            insertText.contains("@Insert(\"\"\"\n")
                && insertText.contains("<script>")
                && insertText.contains("</script>")
                && insertText.contains("\"\"\")"));

        String updateText = generateMethodInJavaMapper("updateBlog",
            gen -> gen.generateUpdate("updateBlog", "\nupdate blog set title = #{title}\n"));
        assertTrue("Expected @Update text block, got:\n" + updateText,
            updateText.contains("@Update(\"\"\"\n")
                && updateText.contains("<script>")
                && updateText.contains("</script>")
                && updateText.contains("\"\"\")"));

        String deleteText = generateMethodInJavaMapper("deleteBlog",
            gen -> gen.generateDelete("deleteBlog", "\ndelete from blog where id = #{id}\n"));
        assertTrue("Expected @Delete text block, got:\n" + deleteText,
            deleteText.contains("@Delete(\"\"\"\n")
                && deleteText.contains("<script>")
                && deleteText.contains("</script>")
                && deleteText.contains("\"\"\")"));
    }

    @Test
    public void testJavaAnnotationGenerationBeforeJdk17() {
        MybatisXSettings.getInstance().setUseJdk17TextBlock(Boolean.FALSE);
        String sqlBody = "\nselect id, title\nfrom blog\nwhere <if test=\"title != null\">title = #{title}</if>\n";

        String selectText = generateMethodInJavaMapper("selectByTitle",
            gen -> gen.generateSelect("selectByTitle", sqlBody, true, null, "java.lang.String", Collections.emptyList(), null));
        assertTrue("Expected legacy @Select string concatenation, got:\n" + selectText,
            selectText.contains("@Select(\"<script>\"") && selectText.contains("+ \"where <if test=\\\"title != null\\\">title = #{title}</if>\""));
        assertFalse("Did not expect text block triple quotes in pre-JDK 17 mode",
            selectText.contains("\"\"\""));

        String deleteText = generateMethodInJavaMapper("deleteBlog",
            gen -> gen.generateDelete("deleteBlog", "\ndelete from blog\nwhere id = #{id}\n"));
        assertTrue("Expected legacy @Delete string concatenation, got:\n" + deleteText,
            deleteText.contains("@Delete(\"<script>\"") && deleteText.contains("+ \"</script>\""));
    }

    @Test
    public void testJavaAnnotationGenerationHonorsUnifiedAnnotationSqlStyle() {
        String prevStyle = MybatisXSettings.getInstance().getSqlFormatter().getAnnotationSqlStyle();
        try {
            MybatisXSettings.getInstance().getSqlFormatter().setAnnotationSqlStyle("STRING_ARRAY");
            String arrayText = generateMethodInJavaMapper("selectByTitle",
                gen -> gen.generateSelect("selectByTitle", "\nselect id, title\nfrom blog\n", true, null, "java.lang.String", Collections.emptyList(), null));
            assertTrue("Expected @Select string array style, got:\n" + arrayText,
                arrayText.contains("@Select({") && arrayText.contains("\"select id, title\","));

            MybatisXSettings.getInstance().getSqlFormatter().setAnnotationSqlStyle("STRING_CONCAT");
            String concatText = generateMethodInJavaMapper("deleteBlog",
                gen -> gen.generateDelete("deleteBlog", "\ndelete from blog\nwhere id = #{id}\n"));
            assertTrue("Expected @Delete string concatenation style, got:\n" + concatText,
                concatText.contains("@Delete(\"<script>\"") && concatText.contains("+ \"delete from blog\""));
        } finally {
            MybatisXSettings.getInstance().getSqlFormatter().setAnnotationSqlStyle(prevStyle);
        }
    }

    private String generateMethodInJavaMapper(String methodName, java.util.function.Consumer<MybatisAnnotationGenerator> action) {
        myFixture.configureByText(methodName + "Mapper.java",
            "package com.example;\n\n" +
                "public interface " + methodName + "Mapper {\n" +
                "    " + methodName + "<caret>\n" +
                "}\n");

        PsiJavaFile javaFile = (PsiJavaFile) myFixture.getFile();
        PsiElement element = javaFile.findElementAt(myFixture.getEditor().getCaretModel().getOffset());
        assertNotNull(element);
        PsiClass mapperClass = PsiTreeUtil.getParentOfType(element, PsiClass.class);
        assertNotNull(mapperClass);

        TypeDescriptor emptyDescriptor = new TypeDescriptor() {
            @Override
            public List<String> getImportList() {
                return Collections.emptyList();
            }

            @Override
            public String getContent(List<String> defaultDateList) {
                return "int";
            }
        };
        TypeDescriptor emptyParamDescriptor = new TypeDescriptor() {
            @Override
            public List<String> getImportList() {
                return Collections.emptyList();
            }

            @Override
            public String getContent(List<String> defaultDateList) {
                return "()";
            }
        };

        ConditionFieldWrapper wrapper = new NeverContainsFieldWrapper(getProject(), Collections.emptyList());
        MapperClassGenerateFactory factory = new MapperClassGenerateFactory(
            getProject(),
            myFixture.getEditor(),
            element,
            mapperClass,
            emptyParamDescriptor,
            wrapper,
            emptyDescriptor
        ) {};
        MybatisAnnotationGenerator generator = new MybatisAnnotationGenerator(factory, null, getProject());
        WriteCommandAction.runWriteCommandAction(getProject(), () -> action.accept(generator));
        return myFixture.getFile().getText();
    }
}
