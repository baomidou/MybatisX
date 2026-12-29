package com.baomidou.plugin.idea.mybatisx.inspection;

import com.intellij.codeInsight.daemon.impl.HighlightInfo;
import com.intellij.codeInsight.intention.IntentionAction;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.psi.PsiFile;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.jetbrains.annotations.NotNull;
import org.junit.Test;

import java.util.List;

/**
 * Verifies red error highlighting and actual-parameter replacement quick-fixes for mismatched
 * MyBatis parameters across Mapper XML ({@code #{...}}, {@code ${...}}, {@code <if test>},
 * {@code <foreach collection>}, {@code <bind>}) and Java annotations ({@code @Select} / {@code <script>}).
 */
public class MapperXmlParameterInspectionTest extends LightJavaCodeInsightFixtureTestCase {

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        myFixture.enableInspections(
            MapperXmlParameterInspection.class,
            MapperAnnotationParameterInspection.class
        );
        addMybatisStubs();
    }

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return JAVA_17;
    }

    private void addMybatisStubs() {
        myFixture.addClass(
            "package org.apache.ibatis.annotations;\n" +
                "public @interface Param { String value(); }\n"
        );
        myFixture.addClass(
            "package org.apache.ibatis.annotations;\n" +
                "public @interface Select { String[] value(); }\n"
        );
        myFixture.addClass(
            "package org.apache.ibatis.session;\n" +
                "public class RowBounds {}\n"
        );
    }

    @Test
    public void testUnresolvedHashMarkParamHighlightedRedAndFixedWithBestMatch() {
        myFixture.addClass(
            "package demo;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "import java.util.List;\n" +
                "public interface AppFactoryStockMapper {\n" +
                "    List<String> selectSkuLocationList(\n" +
                "        @Param(\"skuCode\") String skuCode,\n" +
                "        @Param(\"subjectNo\") String subjectNo,\n" +
                "        @Param(\"workshopNo\") String workshopNo\n" +
                "    );\n" +
                "}\n"
        );

        PsiFile xmlFile = myFixture.configureByText("AppFactoryStockMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\">\n" +
                "<mapper namespace=\"demo.AppFactoryStockMapper\">\n" +
                "    <select id=\"selectSkuLocationList\">\n" +
                "        SELECT 1 FROM mrc_tag_position tp\n" +
                "        WHERE tp.deleted = 0\n" +
                "          AND tp.subject_no = #{subje<caret>aaaactNo}\n" +
                "          AND tp.item_code = #{skuCode}\n" +
                "    </select>\n" +
                "</mapper>\n"
        );

        List<HighlightInfo> errors = findParamErrors();
        assertSize(1, errors);
        HighlightInfo err = errors.get(0);
        PsiFile hostXmlFile = com.intellij.lang.injection.InjectedLanguageManager.getInstance(getProject())
            .getTopLevelFile(xmlFile);
        assertEquals("subjeaaaactNo", hostXmlFile.getText().substring(err.getStartOffset(), err.getEndOffset()));
        assertTrue("Expected available parameters in message, got: " + err.getDescription(),
            err.getDescription() != null && err.getDescription().contains("subjectNo"));

        List<IntentionAction> fixes = findReplaceParamIntentions();
        assertTrue("Expected quick-fixes for all 3 actual params, got: " + fixes, fixes.size() >= 3);
        assertTrue("Expected closest match 'subjectNo' first, got: " + fixes.get(0).getText(),
            fixes.get(0).getText().contains("'subjectNo'"));
        assertTrue("Expected 'skuCode' in fix list",
            fixes.stream().anyMatch(f -> f.getText().contains("'skuCode'")));
        assertTrue("Expected 'workshopNo' in fix list",
            fixes.stream().anyMatch(f -> f.getText().contains("'workshopNo'")));

        myFixture.launchAction(fixes.get(0));
        assertTrue(myFixture.getFile().getText().contains("AND tp.subject_no = #{subjectNo}"));
        assertEmpty(findParamErrors());
    }

    @Test
    public void testPreservesJdbcTypeOptionWhenReplacingParameter() {
        myFixture.addClass(
            "package demo;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "public interface StockMapper {\n" +
                "    int count(@Param(\"subjectNo\") String subjectNo, @Param(\"skuCode\") String skuCode);\n" +
                "}\n"
        );

        myFixture.configureByText("StockMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\">\n" +
                "<mapper namespace=\"demo.StockMapper\">\n" +
                "    <select id=\"count\">\n" +
                "        SELECT COUNT(1) FROM t WHERE subject_no = #{subje<caret>aaaactNo, jdbcType=VARCHAR}\n" +
                "    </select>\n" +
                "</mapper>\n"
        );

        assertSize(1, findParamErrors());
        List<IntentionAction> fixes = findReplaceParamIntentions();
        assertFalse(fixes.isEmpty());
        assertTrue(fixes.get(0).getText().contains("'subjectNo'"));

        myFixture.launchAction(fixes.get(0));
        assertTrue(myFixture.getFile().getText().contains("#{subjectNo, jdbcType=VARCHAR}"));
        assertEmpty(findParamErrors());
    }

    @Test
    public void testSinglePojoParameterSuggestsFields() {
        myFixture.addClass(
            "package demo;\n" +
                "public class SkuQuery {\n" +
                "    private String subjectNo;\n" +
                "    private String skuCode;\n" +
                "    public String getSubjectNo() { return subjectNo; }\n" +
                "    public String getSkuCode() { return skuCode; }\n" +
                "}\n"
        );
        myFixture.addClass(
            "package demo;\n" +
                "public interface PojoMapper {\n" +
                "    int count(SkuQuery query);\n" +
                "}\n"
        );

        myFixture.configureByText("PojoMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\">\n" +
                "<mapper namespace=\"demo.PojoMapper\">\n" +
                "    <select id=\"count\">\n" +
                "        SELECT COUNT(1) FROM t WHERE subject_no = #{subje<caret>aaaactNo} AND sku = #{skuCode}\n" +
                "    </select>\n" +
                "</mapper>\n"
        );

        assertSize(1, findParamErrors());
        List<IntentionAction> fixes = findReplaceParamIntentions();
        assertTrue(fixes.size() >= 2);
        assertTrue(fixes.get(0).getText().contains("'subjectNo'"));

        myFixture.launchAction(fixes.get(0));
        assertTrue(myFixture.getFile().getText().contains("subject_no = #{subjectNo}"));
        assertEmpty(findParamErrors());
    }

    @Test
    public void testNestedPropertyMismatchAndMissingPrefixSuggestions() {
        myFixture.addClass(
            "package demo;\n" +
                "public class SkuQuery {\n" +
                "    private String subjectNo;\n" +
                "    private String skuCode;\n" +
                "}\n"
        );
        myFixture.addClass(
            "package demo;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "public interface ReqMapper {\n" +
                "    int count(@Param(\"req\") SkuQuery req);\n" +
                "}\n"
        );

        myFixture.configureByText("ReqMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\">\n" +
                "<mapper namespace=\"demo.ReqMapper\">\n" +
                "    <select id=\"count\">\n" +
                "        SELECT COUNT(1) FROM t WHERE subject_no = #{req.subje<caret>aaaactNo} AND sku = #{req.skuCode}\n" +
                "    </select>\n" +
                "</mapper>\n"
        );

        assertSize(1, findParamErrors());
        List<IntentionAction> fixes = findReplaceParamIntentions();
        assertFalse(fixes.isEmpty());
        assertTrue("Expected 'req.subjectNo' first, got: " + fixes.get(0).getText(),
            fixes.get(0).getText().contains("'req.subjectNo'"));

        myFixture.launchAction(fixes.get(0));
        assertTrue(myFixture.getFile().getText().contains("#{req.subjectNo}"));
        assertEmpty(findParamErrors());
    }

    @Test
    public void testMissingParamPrefixSuggestsPrefixedProperty() {
        myFixture.addClass(
            "package demo;\n" +
                "public class SkuQuery {\n" +
                "    private String subjectNo;\n" +
                "    private String skuCode;\n" +
                "}\n"
        );
        myFixture.addClass(
            "package demo;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "public interface PrefixMapper {\n" +
                "    int count(@Param(\"req\") SkuQuery req);\n" +
                "}\n"
        );

        myFixture.configureByText("PrefixMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\">\n" +
                "<mapper namespace=\"demo.PrefixMapper\">\n" +
                "    <select id=\"count\">\n" +
                "        SELECT COUNT(1) FROM t WHERE subject_no = #{subje<caret>aaaactNo}\n" +
                "    </select>\n" +
                "</mapper>\n"
        );

        assertSize(1, findParamErrors());
        List<IntentionAction> fixes = findReplaceParamIntentions();
        assertFalse(fixes.isEmpty());
        assertTrue("Expected 'req.subjectNo' first when prefix is omitted, got: " + fixes.get(0).getText(),
            fixes.get(0).getText().contains("'req.subjectNo'"));

        myFixture.launchAction(fixes.get(0));
        assertTrue(myFixture.getFile().getText().contains("#{req.subjectNo}"));
        assertEmpty(findParamErrors());
    }

    @Test
    public void testDollarPlaceholderAndForeachAndBindValidation() {
        myFixture.addClass(
            "package demo;\n" +
                "public class TagItem {\n" +
                "    private String epc;\n" +
                "    private String code;\n" +
                "}\n"
        );
        myFixture.addClass(
            "package demo;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "import java.util.List;\n" +
                "public interface DynamicMapper {\n" +
                "    int search(@Param(\"items\") List<TagItem> items, @Param(\"orderBy\") String orderBy);\n" +
                "}\n"
        );

        myFixture.configureByText("DynamicMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\">\n" +
                "<mapper namespace=\"demo.DynamicMapper\">\n" +
                "    <select id=\"search\">\n" +
                "        <bind name=\"pattern\" value=\"'%' + orderBy + '%'\"/>\n" +
                "        SELECT 1 FROM t WHERE p = #{pattern}\n" +
                "        <foreach collection=\"items\" item=\"item\" index=\"idx\">\n" +
                "            AND epc = #{item.epc} AND pos = #{idx} AND bad = #{item.ep<caret>ccc}\n" +
                "        </foreach>\n" +
                "        ORDER BY ${orderBby}\n" +
                "    </select>\n" +
                "</mapper>\n"
        );

        List<HighlightInfo> errors = findParamErrors();
        assertSize(2, errors);

        List<IntentionAction> fixes = findReplaceParamIntentions();
        assertFalse(fixes.isEmpty());
        assertTrue("Expected 'item.epc' first, got: " + fixes.get(0).getText(),
            fixes.get(0).getText().contains("'item.epc'"));

        myFixture.launchAction(fixes.get(0));
        assertTrue(myFixture.getFile().getText().contains("AND bad = #{item.epc}"));
        assertSize(1, findParamErrors()); // Only ${orderBby} remains
    }

    @Test
    public void testNoFalsePositivesForMapObjectListBuiltinsCommentsAndUnboundStatements() {
        myFixture.addClass(
            "package demo;\n" +
                "import org.apache.ibatis.session.RowBounds;\n" +
                "import java.util.List;\n" +
                "import java.util.Map;\n" +
                "public interface SafeMapper {\n" +
                "    int byMap(Map<String, Object> params);\n" +
                "    int byObject(Object param);\n" +
                "    int byList(List<Long> ids, RowBounds rb);\n" +
                "    int bySingle(String id);\n" +
                "}\n"
        );

        myFixture.configureByText("SafeMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\">\n" +
                "<mapper namespace=\"demo.SafeMapper\">\n" +
                "    <select id=\"byMap\">\n" +
                "        SELECT 1 FROM t WHERE a = #{dynamicKey} AND b = #{nested.key}\n" +
                "    </select>\n" +
                "    <select id=\"byObject\">\n" +
                "        SELECT 1 FROM t WHERE a = #{anything}\n" +
                "    </select>\n" +
                "    <select id=\"byList\">\n" +
                "        SELECT 1 FROM t WHERE id IN\n" +
                "        <foreach collection=\"list\" item=\"id\" open=\"(\" close=\")\" separator=\",\">#{id}</foreach>\n" +
                "    </select>\n" +
                "    <select id=\"bySingle\">\n" +
                "        <!-- #{ignoredInComment} -->\n" +
                "        SELECT 1 FROM t WHERE id = #{_parameter} AND db = #{_databaseId} AND p = #{param1} AND a = #{arg0}\n" +
                "    </select>\n" +
                "</mapper>\n"
        );

        assertEmpty(findParamErrors());
    }

    @Test
    public void testManyCandidatesProvidesChooseFromAllOverflowFix() {
        myFixture.addClass(
            "package demo;\n" +
                "public class BigQuery {\n" +
                "    private String f1;\n" +
                "    private String f2;\n" +
                "    private String f3;\n" +
                "    private String f4;\n" +
                "    private String f5;\n" +
                "    private String f6;\n" +
                "    private String f7;\n" +
                "    private String f8;\n" +
                "    private String f9;\n" +
                "    private String f10;\n" +
                "}\n"
        );
        myFixture.addClass(
            "package demo;\n" +
                "public interface BigMapper {\n" +
                "    int count(BigQuery query);\n" +
                "}\n"
        );

        myFixture.configureByText("BigMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\">\n" +
                "<mapper namespace=\"demo.BigMapper\">\n" +
                "    <select id=\"count\">\n" +
                "        SELECT 1 FROM t WHERE a = #{unknown<caret>Field}\n" +
                "    </select>\n" +
                "</mapper>\n"
        );

        assertSize(1, findParamErrors());
        List<IntentionAction> fixes = findReplaceParamIntentions();
        assertTrue("Expected top 6 direct fixes + 1 chooser fix, got: " + fixes.size(),
            fixes.size() == ParameterQuickFixFactory.MAX_DIRECT_FIXES_WITH_CHOOSER + 1);
        assertTrue("Expected overflow chooser fix mentioning 10 candidates",
            fixes.stream().anyMatch(f -> f.getText().contains("10")));
    }

    @Test
    public void testIfTestMismatchOffersQuickFixesViaTestParamReference() {
        myFixture.addClass(
            "package demo;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "public interface IfTestMapper {\n" +
                "    int count(@Param(\"subjectNo\") String subjectNo, @Param(\"skuCode\") String skuCode);\n" +
                "}\n"
        );

        myFixture.configureByText("IfTestMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\">\n" +
                "<mapper namespace=\"demo.IfTestMapper\">\n" +
                "    <select id=\"count\">\n" +
                "        SELECT 1 FROM t\n" +
                "        <where>\n" +
                "            <if test=\"subje<caret>aaaactNo != null\">\n" +
                "                AND subject_no = #{subjectNo}\n" +
                "            </if>\n" +
                "        </where>\n" +
                "    </select>\n" +
                "</mapper>\n"
        );

        List<HighlightInfo> testErrors = myFixture.doHighlighting(HighlightSeverity.ERROR);
        assertFalse("Expected red error highlight on unresolved variable in <if test>", testErrors.isEmpty());

        List<IntentionAction> fixes = findReplaceParamIntentions();
        assertTrue("Expected quick-fixes in <if test>, got: " + fixes, fixes.size() >= 2);
        assertTrue("Expected 'subjectNo' prioritized, got: " + fixes.get(0).getText(),
            fixes.get(0).getText().contains("'subjectNo'"));

        myFixture.launchAction(fixes.get(0));
        assertTrue(myFixture.getFile().getText().contains("<if test=\"subjectNo != null\">"));
        List<HighlightInfo> remainingErrors = myFixture.doHighlighting(HighlightSeverity.ERROR).stream()
            .filter(info -> info.getDescription() == null || !info.getDescription().contains("URI is not registered"))
            .toList();
        assertEmpty(remainingErrors);
    }

    @Test
    public void testScriptAnnotationMismatchHighlightedAndFixed() {
        myFixture.configureByText("ScriptStockMapper.java",
            "package demo;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "import org.apache.ibatis.annotations.Select;\n" +
                "public interface ScriptStockMapper {\n" +
                "    @Select(\"\"\"\n" +
                "        <script>\n" +
                "        SELECT 1 FROM t WHERE subject_no = #{subje<caret>aaaactNo} AND sku = #{skuCode}\n" +
                "        </script>\n" +
                "        \"\"\")\n" +
                "    int count(@Param(\"subjectNo\") String subjectNo, @Param(\"skuCode\") String skuCode);\n" +
                "}\n"
        );

        assertSize(1, findParamErrors());
        List<IntentionAction> fixes = findReplaceParamIntentions();
        assertTrue(fixes.size() >= 2);
        assertTrue(fixes.get(0).getText().contains("'subjectNo'"));

        myFixture.launchAction(fixes.get(0));
        assertTrue(myFixture.getFile().getText().contains("subject_no = #{subjectNo}"));
        assertEmpty(findParamErrors());
    }

    @Test
    public void testPlainAnnotationMismatchHighlightedAndFixed() {
        myFixture.configureByText("AnnoStockMapper.java",
            "package demo;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "import org.apache.ibatis.annotations.Select;\n" +
                "public interface AnnoStockMapper {\n" +
                "    @Select(\"SELECT 1 FROM t WHERE subject_no = #{subje<caret>aaaactNo} AND sku = #{skuCode}\")\n" +
                "    int count(@Param(\"subjectNo\") String subjectNo, @Param(\"skuCode\") String skuCode);\n" +
                "}\n"
        );

        assertSize(1, findParamErrors());
        List<IntentionAction> fixes = findReplaceParamIntentions();
        assertTrue(fixes.size() >= 2);
        assertTrue(fixes.get(0).getText().contains("'subjectNo'"));

        myFixture.launchAction(fixes.get(0));
        assertTrue(myFixture.getFile().getText().contains("subject_no = #{subjectNo}"));
        assertEmpty(findParamErrors());
    }

    private List<HighlightInfo> findParamErrors() {
        return myFixture.doHighlighting().stream()
            .filter(info -> info.getSeverity() == HighlightSeverity.ERROR
                && info.getDescription() != null
                && (info.getDescription().contains("MyBatis parameter")
                    || info.getDescription().contains("无法解析参数")
                    || info.getDescription().contains("Cannot resolve property")
                    || info.getDescription().contains("不存在属性")))
            .toList();
    }

    private List<IntentionAction> findReplaceParamIntentions() {
        return myFixture.getAvailableIntentions().stream()
            .filter(a -> a.getText().startsWith("Change to '")
                || a.getText().startsWith("改为 '")
                || a.getText().startsWith("Choose from all parameters")
                || a.getText().startsWith("从全部参数中选择"))
            .toList();
    }
}
