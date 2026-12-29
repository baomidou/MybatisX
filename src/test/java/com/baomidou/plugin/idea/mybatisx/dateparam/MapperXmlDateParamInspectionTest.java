package com.baomidou.plugin.idea.mybatisx.dateparam;

import com.baomidou.plugin.idea.mybatisx.inspection.MapperParameterValidator;
import com.baomidou.plugin.idea.mybatisx.inspection.MapperParameterValidator.ResolvedExpressionType;
import com.intellij.codeInsight.daemon.impl.HighlightInfo;
import com.intellij.codeInsight.intention.IntentionAction;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.psi.PsiFile;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.xml.XmlText;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.jetbrains.annotations.NotNull;
import org.junit.Test;

import java.util.List;

/**
 * End-to-end PSI tests verifying Java type resolution, {@link MapperXmlDateParamInspection}
 * warnings &amp; quick-fixes, and {@link ToggleDateParamJdbcTypeIntention} in MyBatis Mapper XML.
 */
public class MapperXmlDateParamInspectionTest extends LightJavaCodeInsightFixtureTestCase {

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        myFixture.enableInspections(MapperXmlDateParamInspection.class);
        myFixture.addClass(
            "package org.apache.ibatis.annotations;\n" +
                "public @interface Param { String value(); }\n"
        );
    }

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return JAVA_17;
    }

    @Test
    public void testLocalDateTimeWithJdbcTypeDateWarnsAndQuickFixRemovesIt() {
        myFixture.addClass(
            "package demo;\n" +
                "import java.time.LocalDateTime;\n" +
                "public class LogQuery {\n" +
                "    private LocalDateTime startTime;\n" +
                "    private LocalDateTime endTime;\n" +
                "    public LocalDateTime getStartTime() { return startTime; }\n" +
                "    public LocalDateTime getEndTime() { return endTime; }\n" +
                "}\n"
        );
        myFixture.addClass(
            "package demo;\n" +
                "import java.util.List;\n" +
                "public interface TraceMapper {\n" +
                "    List<String> selectLogs(LogQuery query);\n" +
                "}\n"
        );

        PsiFile xmlFile = myFixture.configureByText("TraceMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\">\n" +
                "<mapper namespace=\"demo.TraceMapper\">\n" +
                "    <select id=\"selectLogs\">\n" +
                "        SELECT 1 FROM mrc_asset_tag_log l\n" +
                "        WHERE l.operate_time &gt;= #{startTime}\n" +
                "          AND l.operate_time &lt;= #{end<caret>Time, jdbcType=DATE}\n" +
                "    </select>\n" +
                "</mapper>\n"
        );

        com.intellij.lang.injection.InjectedLanguageManager ilm =
            com.intellij.lang.injection.InjectedLanguageManager.getInstance(getProject());
        PsiFile hostXmlFile = ilm.getTopLevelFile(xmlFile);
        int hostCaretOffset = ilm.injectedToHost(xmlFile, myFixture.getCaretOffset());
        XmlText xmlText = PsiTreeUtil.getParentOfType(
            hostXmlFile.findElementAt(hostCaretOffset), XmlText.class, false
        );
        assertNotNull(xmlText);
        ResolvedExpressionType resolved = MapperParameterValidator.resolveExpressionType(xmlText, "endTime");
        assertNotNull(resolved);
        assertEquals("java.time.LocalDateTime", resolved.canonicalText());

        List<HighlightInfo> warnings = myFixture.doHighlighting(HighlightSeverity.WARNING);
        assertTrue("Expected warning on ineffective jdbcType=DATE for LocalDateTime", !warnings.isEmpty());

        IntentionAction fix = myFixture.getAvailableIntentions().stream()
            .filter(a -> a.getText().contains("jdbcType"))
            .findFirst()
            .orElse(null);
        assertNotNull("Expected quick fix / intention to remove ineffective jdbcType=DATE", fix);
        myFixture.launchAction(fix);

        String after = myFixture.getFile().getText();
        assertTrue("Expected jdbcType=DATE to be removed, got:\n" + after, after.contains("#{endTime}"));
        assertFalse(after.contains("jdbcType=DATE"));
    }

    @Test
    public void testToggleIntentionAddsAndRemovesJdbcTypeDateOnUtilDate() {
        myFixture.addClass(
            "package demo;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "import java.util.Date;\n" +
                "import java.util.List;\n" +
                "public interface DateTraceMapper {\n" +
                "    List<String> selectLogs(@Param(\"startTime\") Date startTime);\n" +
                "}\n"
        );

        myFixture.configureByText("DateTraceMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\">\n" +
                "<mapper namespace=\"demo.DateTraceMapper\">\n" +
                "    <select id=\"selectLogs\">\n" +
                "        SELECT 1 FROM mrc_asset_tag_log l\n" +
                "        WHERE l.operate_time &gt;= #{start<caret>Time}\n" +
                "    </select>\n" +
                "</mapper>\n"
        );

        ToggleDateParamJdbcTypeIntention intention = new ToggleDateParamJdbcTypeIntention();
        assertTrue(intention.isAvailable(getProject(), myFixture.getEditor(), myFixture.getFile()));
        myFixture.launchAction(intention);
        assertTrue(myFixture.getFile().getText().contains("#{startTime, jdbcType=DATE}"));

        // Toggle back to Date & Time
        assertTrue(intention.isAvailable(getProject(), myFixture.getEditor(), myFixture.getFile()));
        myFixture.launchAction(intention);
        assertTrue(myFixture.getFile().getText().contains("#{startTime}"));
        assertFalse(myFixture.getFile().getText().contains("jdbcType=DATE"));
    }
}
