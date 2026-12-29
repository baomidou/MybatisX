package com.baomidou.plugin.idea.mybatisx.tip.hashmark;

import com.baomidou.plugin.idea.mybatisx.format.config.SqlHighlightingMode;
import com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings;
import com.intellij.codeInsight.lookup.Lookup;
import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.codeInsight.template.TemplateManager;
import com.intellij.codeInsight.template.impl.TemplateManagerImpl;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.jetbrains.annotations.NotNull;

/**
 * Tests for auto-closing {@code }} after selecting MyBatis {@code #{...}} / {@code ${...}}
 * completion candidates (keeping the caret inside {@code #{var<caret>}}) and skipping over the
 * closing {@code }} when typed manually.
 */
public class HashMarkClosingBraceCompletionTest extends LightJavaCodeInsightFixtureTestCase {

    private String savedHighlightingMode;

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return JAVA_17;
    }

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        TemplateManagerImpl.setTemplateTesting(getTestRootDisposable());
        savedHighlightingMode = MybatisXSettings.getInstance().getSqlHighlightingMode();
        MybatisXSettings.getInstance().setSqlHighlightingMode(SqlHighlightingMode.ALWAYS.name());
        myFixture.addClass("package org.apache.ibatis.annotations;\npublic @interface Select { String[] value(); }\n");
        myFixture.addClass("package org.apache.ibatis.annotations;\npublic @interface Param { String value(); }\n");
        myFixture.addClass(
            "package com.demo;\n" +
                "public class OrderQuery {\n" +
                "    private String orderNo;\n" +
                "    private String status;\n" +
                "}\n"
        );
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            MybatisXSettings.getInstance().setSqlHighlightingMode(savedHighlightingMode);
        } finally {
            super.tearDown();
        }
    }

    public void testHasClosingBracePureCases() {
        assertTrue(HashMarkClosingBraceInsertHandler.hasClosingBrace("}", 0));
        assertTrue(HashMarkClosingBraceInsertHandler.hasClosingBrace("  }", 0));
        assertTrue(HashMarkClosingBraceInsertHandler.hasClosingBrace("d}", 0));
        assertTrue(HashMarkClosingBraceInsertHandler.hasClosingBrace(".name}", 0));
        assertTrue(HashMarkClosingBraceInsertHandler.hasClosingBrace("[0].name}", 0));
        assertTrue(HashMarkClosingBraceInsertHandler.hasClosingBrace("['k']}", 0));
        assertTrue(HashMarkClosingBraceInsertHandler.hasClosingBrace(", jdbcType=VARCHAR}", 0));
        assertTrue(HashMarkClosingBraceInsertHandler.hasClosingBrace(", jdbcType=VARCHAR, mode=IN}", 0));
        assertTrue(HashMarkClosingBraceInsertHandler.hasClosingBrace(", typeHandler=com.foo.Outer$Inner}", 0));
        assertTrue(HashMarkClosingBraceInsertHandler.hasClosingBrace(", javaType=byte[], resultMap=my-map}", 0));
        assertTrue(HashMarkClosingBraceInsertHandler.hasClosingBrace(", }", 0));
        assertTrue(HashMarkClosingBraceInsertHandler.hasClosingBrace(", jdbcType=}", 0));
        assertTrue(HashMarkClosingBraceInsertHandler.hasClosingBrace(", jdbcType=VARCHAR} AND a = #{b}", 0));

        assertFalse(HashMarkClosingBraceInsertHandler.hasClosingBrace("", 0));
        assertFalse(HashMarkClosingBraceInsertHandler.hasClosingBrace("\nAND order_no = #{orderNo}", 0));
        assertFalse(HashMarkClosingBraceInsertHandler.hasClosingBrace(" AND deleted = 0", 0));
        assertFalse(HashMarkClosingBraceInsertHandler.hasClosingBrace(" AND status = #{status}", 0));
        assertFalse(HashMarkClosingBraceInsertHandler.hasClosingBrace(")", 0));
        assertFalse(HashMarkClosingBraceInsertHandler.hasClosingBrace(", #{other})", 0));
        assertFalse(HashMarkClosingBraceInsertHandler.hasClosingBrace(", b = #{b}", 0));
        assertFalse(HashMarkClosingBraceInsertHandler.hasClosingBrace(", b = ${b}", 0));
        assertFalse(HashMarkClosingBraceInsertHandler.hasClosingBrace(", 'x}')", 0));
        assertFalse(HashMarkClosingBraceInsertHandler.hasClosingBrace(", b FROM t WHERE c = #{c}", 0));
        assertFalse(HashMarkClosingBraceInsertHandler.hasClosingBrace("</select>", 0));
        assertFalse(HashMarkClosingBraceInsertHandler.hasClosingBrace(", jdbcType=VARCHAR\n", 0));
    }

    public void testShouldOvertypeClosingBracePureCases() {
        assertTrue(HashMarkClosingBraceInsertHandler.shouldOvertypeClosingBrace("#{orderNo}", "#{orderNo".length()));
        assertTrue(HashMarkClosingBraceInsertHandler.shouldOvertypeClosingBrace("${orderNo}", "${orderNo".length()));
        assertTrue(HashMarkClosingBraceInsertHandler.shouldOvertypeClosingBrace("WHERE id = #{user.name, jdbcType=VARCHAR}", "WHERE id = #{user.name, jdbcType=VARCHAR".length()));
        assertTrue(HashMarkClosingBraceInsertHandler.shouldOvertypeClosingBrace("#{}", "#{".length()));

        assertFalse(HashMarkClosingBraceInsertHandler.shouldOvertypeClosingBrace("#{orderNo}", "#{orderNo}".length()));
        assertFalse(HashMarkClosingBraceInsertHandler.shouldOvertypeClosingBrace("#{orderNo}", "#{order".length()));
        assertFalse(HashMarkClosingBraceInsertHandler.shouldOvertypeClosingBrace("#{a} }", "#{a} ".length()));
        assertFalse(HashMarkClosingBraceInsertHandler.shouldOvertypeClosingBrace("{orderNo}", "{orderNo".length()));
        assertFalse(HashMarkClosingBraceInsertHandler.shouldOvertypeClosingBrace("#{orderNo\n}", "#{orderNo\n".length()));
    }

    public void testJavaTextBlockAnnotationCompletesClosingBraceAndOvertypesBrace() {
        myFixture.configureByText("OrderBoxMapper.java",
            "package com.demo;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "import org.apache.ibatis.annotations.Select;\n" +
                "import java.util.List;\n" +
                "public interface OrderBoxMapper {\n" +
                "    @Select(\"\"\"\n" +
                "        SELECT * from ftw_factory_order_box WHERE order_no = #{or<caret>\n" +
                "        SELECT DISTINCT location_no AS locationNo\n" +
                "        FROM ftw_factory_order_box\n" +
                "        WHERE deleted = 0\n" +
                "          AND order_no = #{orderNo}\n" +
                "          AND location_no IS NOT NULL\n" +
                "        \"\"\")\n" +
                "    List<String> listLocations(@Param(\"orderNo\") String orderNo, @Param(\"orderType\") String orderType);\n" +
                "}\n"
        );

        completeAndFinish("orderNo", Lookup.NORMAL_SELECT_CHAR);

        myFixture.checkResult(
            "package com.demo;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "import org.apache.ibatis.annotations.Select;\n" +
                "import java.util.List;\n" +
                "public interface OrderBoxMapper {\n" +
                "    @Select(\"\"\"\n" +
                "        SELECT * from ftw_factory_order_box WHERE order_no = #{orderNo<caret>}\n" +
                "        SELECT DISTINCT location_no AS locationNo\n" +
                "        FROM ftw_factory_order_box\n" +
                "        WHERE deleted = 0\n" +
                "          AND order_no = #{orderNo}\n" +
                "          AND location_no IS NOT NULL\n" +
                "        \"\"\")\n" +
                "    List<String> listLocations(@Param(\"orderNo\") String orderNo, @Param(\"orderType\") String orderType);\n" +
                "}\n"
        );

        // Typing '}' right before the auto-closed '}' skips over it without producing '}}'.
        myFixture.type('}');

        myFixture.checkResult(
            "package com.demo;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "import org.apache.ibatis.annotations.Select;\n" +
                "import java.util.List;\n" +
                "public interface OrderBoxMapper {\n" +
                "    @Select(\"\"\"\n" +
                "        SELECT * from ftw_factory_order_box WHERE order_no = #{orderNo}<caret>\n" +
                "        SELECT DISTINCT location_no AS locationNo\n" +
                "        FROM ftw_factory_order_box\n" +
                "        WHERE deleted = 0\n" +
                "          AND order_no = #{orderNo}\n" +
                "          AND location_no IS NOT NULL\n" +
                "        \"\"\")\n" +
                "    List<String> listLocations(@Param(\"orderNo\") String orderNo, @Param(\"orderType\") String orderType);\n" +
                "}\n"
        );
        assertNull(TemplateManager.getInstance(getProject()).getActiveTemplate(myFixture.getEditor()));
    }

    public void testEnterAndTabJumpOutOfClosingBraceWithoutSplittingLine() {
        // 1. Java text block: Enter after accepting variable jumps past '}' instead of inserting newline before '}'
        myFixture.configureByText("JumpOutMapper.java",
            "package com.demo;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "import org.apache.ibatis.annotations.Select;\n" +
                "public interface JumpOutMapper {\n" +
                "    @Select(\"\"\"\n" +
                "        SELECT * FROM t_order WHERE order_no = #{or<caret>\n" +
                "        \"\"\")\n" +
                "    String find(@Param(\"orderNo\") String orderNo, @Param(\"orderType\") String orderType);\n" +
                "}\n"
        );

        completeAndFinish("orderNo", Lookup.NORMAL_SELECT_CHAR);
        assertNotNull(TemplateManager.getInstance(getProject()).getActiveTemplate(myFixture.getEditor()));
        myFixture.checkResult(
            "package com.demo;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "import org.apache.ibatis.annotations.Select;\n" +
                "public interface JumpOutMapper {\n" +
                "    @Select(\"\"\"\n" +
                "        SELECT * FROM t_order WHERE order_no = #{orderNo<caret>}\n" +
                "        \"\"\")\n" +
                "    String find(@Param(\"orderNo\") String orderNo, @Param(\"orderType\") String orderType);\n" +
                "}\n"
        );

        myFixture.type('\n');
        assertNull(TemplateManager.getInstance(getProject()).getActiveTemplate(myFixture.getEditor()));
        myFixture.checkResult(
            "package com.demo;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "import org.apache.ibatis.annotations.Select;\n" +
                "public interface JumpOutMapper {\n" +
                "    @Select(\"\"\"\n" +
                "        SELECT * FROM t_order WHERE order_no = #{orderNo}<caret>\n" +
                "        \"\"\")\n" +
                "    String find(@Param(\"orderNo\") String orderNo, @Param(\"orderType\") String orderType);\n" +
                "}\n"
        );

        // 2. Mapper XML: Tab jumps past '}'
        addOrderMapperJava();
        configureXml(
            "        SELECT * FROM t_order WHERE order_no = #{or<caret>\n"
        );
        completeAndFinish("orderNo", Lookup.NORMAL_SELECT_CHAR);
        checkXmlResult(
            "        SELECT * FROM t_order WHERE order_no = #{orderNo<caret>}\n"
        );
        myFixture.type('\t');
        checkXmlResult(
            "        SELECT * FROM t_order WHERE order_no = #{orderNo}<caret>\n"
        );

        // 3. Typing option inside template then pressing Enter jumps past '}'
        configureXml(
            "        SELECT * FROM t_order WHERE order_no = #{or<caret>\n"
        );
        completeAndFinish("orderNo", Lookup.NORMAL_SELECT_CHAR);
        myFixture.type(",jdbcType=VARCHAR\n");
        checkXmlResult(
            "        SELECT * FROM t_order WHERE order_no = #{orderNo,jdbcType=VARCHAR}<caret>\n"
        );
    }

    public void testJavaSingleLineAnnotationAtFragmentEndCompletesClosingBrace() {
        myFixture.configureByText("SingleLineMapper.java",
            "package com.demo;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "import org.apache.ibatis.annotations.Select;\n" +
                "public interface SingleLineMapper {\n" +
                "    @Select(\"SELECT * FROM t_order WHERE order_no = #{or<caret>\")\n" +
                "    String findOne(@Param(\"orderNo\") String orderNo, @Param(\"orderType\") String orderType);\n" +
                "}\n"
        );

        completeAndFinish("orderNo", Lookup.NORMAL_SELECT_CHAR);

        myFixture.checkResult(
            "package com.demo;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "import org.apache.ibatis.annotations.Select;\n" +
                "public interface SingleLineMapper {\n" +
                "    @Select(\"SELECT * FROM t_order WHERE order_no = #{orderNo<caret>}\")\n" +
                "    String findOne(@Param(\"orderNo\") String orderNo, @Param(\"orderType\") String orderType);\n" +
                "}\n"
        );

        myFixture.type('}');

        myFixture.checkResult(
            "package com.demo;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "import org.apache.ibatis.annotations.Select;\n" +
                "public interface SingleLineMapper {\n" +
                "    @Select(\"SELECT * FROM t_order WHERE order_no = #{orderNo}<caret>\")\n" +
                "    String findOne(@Param(\"orderNo\") String orderNo, @Param(\"orderType\") String orderType);\n" +
                "}\n"
        );
    }

    public void testJavaAnnotationScriptBlockCompletesClosingBrace() {
        myFixture.configureByText("ScriptMapper.java",
            "package com.demo;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "import org.apache.ibatis.annotations.Select;\n" +
                "public interface ScriptMapper {\n" +
                "    @Select(\"<script>SELECT * FROM t_order WHERE order_no = #{or<caret></script>\")\n" +
                "    String findOne(@Param(\"orderNo\") String orderNo, @Param(\"orderType\") String orderType);\n" +
                "}\n"
        );

        completeAndFinish("orderNo", Lookup.NORMAL_SELECT_CHAR);

        myFixture.checkResult(
            "package com.demo;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "import org.apache.ibatis.annotations.Select;\n" +
                "public interface ScriptMapper {\n" +
                "    @Select(\"<script>SELECT * FROM t_order WHERE order_no = #{orderNo<caret>}</script>\")\n" +
                "    String findOne(@Param(\"orderNo\") String orderNo, @Param(\"orderType\") String orderType);\n" +
                "}\n"
        );
    }

    public void testXmlUnclosedPlaceholderWithSameLineSecondPlaceholder() {
        addOrderMapperJava();
        configureXml(
            "        SELECT * FROM t_order WHERE order_no = #{or<caret> AND status = #{status}\n"
        );

        completeAndFinish("orderNo", Lookup.NORMAL_SELECT_CHAR);

        checkXmlResult(
            "        SELECT * FROM t_order WHERE order_no = #{orderNo<caret>} AND status = #{status}\n"
        );

        myFixture.type('}');

        checkXmlResult(
            "        SELECT * FROM t_order WHERE order_no = #{orderNo}<caret> AND status = #{status}\n"
        );
    }

    public void testXmlDollarPlaceholderAndCommaFollowedByAnotherPlaceholder() {
        addOrderMapperJava();
        configureXml(
            "        INSERT INTO t_order(order_no, status) VALUES (${or<caret>, #{status})\n"
        );

        completeAndFinish("orderNo", Lookup.NORMAL_SELECT_CHAR);

        checkXmlResult(
            "        INSERT INTO t_order(order_no, status) VALUES (${orderNo<caret>}, #{status})\n"
        );

        myFixture.type('}');

        checkXmlResult(
            "        INSERT INTO t_order(order_no, status) VALUES (${orderNo}<caret>, #{status})\n"
        );
    }

    public void testXmlAlreadyClosedPlaceholderDoesNotDuplicateBrace() {
        addOrderMapperJava();
        configureXml(
            "        SELECT * FROM t_order WHERE order_no = #{or<caret>}\n"
        );

        completeAndFinish("orderNo", Lookup.NORMAL_SELECT_CHAR);

        checkXmlResult(
            "        SELECT * FROM t_order WHERE order_no = #{orderNo<caret>}\n"
        );
    }

    public void testXmlAlreadyClosedWithOptionsPreservesOptionsAndCaret() {
        addOrderMapperJava();
        configureXml(
            "        SELECT * FROM t_order WHERE order_no = #{or<caret>, jdbcType=VARCHAR}\n"
        );

        completeAndFinish("orderNo", Lookup.NORMAL_SELECT_CHAR);

        checkXmlResult(
            "        SELECT * FROM t_order WHERE order_no = #{orderNo<caret>, jdbcType=VARCHAR}\n"
        );
    }

    public void testXmlDotAndCommaAndClosingBraceCompletionChars() {
        myFixture.addClass(
            "package com.demo;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "public interface OrderMapper {\n" +
                "    String find(@Param(\"query\") OrderQuery query, @Param(\"queryType\") String queryType, @Param(\"orderNo\") String orderNo, @Param(\"orderType\") String orderType);\n" +
                "}\n"
        );

        // 1. Accept @Param object with '.' -> inserts ".}" with caret before '}', then accept field -> caret stays before '}'
        configureXml(
            "        SELECT * FROM t_order WHERE order_no = #{qu<caret>\n"
        );
        completeAndFinish("query", '.');
        checkXmlResult(
            "        SELECT * FROM t_order WHERE order_no = #{query.<caret>}\n"
        );
        completeAndFinish("orderNo", Lookup.NORMAL_SELECT_CHAR);
        checkXmlResult(
            "        SELECT * FROM t_order WHERE order_no = #{query.orderNo<caret>}\n"
        );
        myFixture.type('}');
        checkXmlResult(
            "        SELECT * FROM t_order WHERE order_no = #{query.orderNo}<caret>\n"
        );

        // 2. Accept variable with ',' -> inserts ",}" with caret before '}'
        configureXml(
            "        SELECT * FROM t_order WHERE order_no = #{or<caret>\n"
        );
        completeAndFinish("orderNo", ',');
        checkXmlResult(
            "        SELECT * FROM t_order WHERE order_no = #{orderNo,<caret>}\n"
        );

        // 3. Accept variable with '}' when unclosed -> single '}', caret outside
        configureXml(
            "        SELECT * FROM t_order WHERE order_no = #{or<caret>\n"
        );
        completeAndFinish("orderNo", '}');
        checkXmlResult(
            "        SELECT * FROM t_order WHERE order_no = #{orderNo}<caret>\n"
        );

        // 4. Accept variable with '}' when already closed -> overtypes '}', still single '}'
        configureXml(
            "        SELECT * FROM t_order WHERE order_no = #{or<caret>}\n"
        );
        completeAndFinish("orderNo", '}');
        checkXmlResult(
            "        SELECT * FROM t_order WHERE order_no = #{orderNo}<caret>\n"
        );

        // 5. Accept variable with ' ' -> space lands after '}'
        configureXml(
            "        SELECT * FROM t_order WHERE order_no = #{or<caret>\n"
        );
        completeAndFinish("orderNo", ' ');
        checkXmlResult(
            "        SELECT * FROM t_order WHERE order_no = #{orderNo} <caret>\n"
        );
    }

    public void testXmlSinglePojoFieldForeachBindAndJdbcTypeCompleteClosingBrace() {
        myFixture.addClass(
            "package com.demo;\n" +
                "public interface OrderMapper {\n" +
                "    String find(OrderQuery query);\n" +
                "}\n"
        );

        // Single POJO field
        configureXml(
            "        SELECT * FROM t_order WHERE order_no = #{or<caret>\n"
        );
        completeAndFinish("orderNo", Lookup.NORMAL_SELECT_CHAR);
        checkXmlResult(
            "        SELECT * FROM t_order WHERE order_no = #{orderNo<caret>}\n"
        );

        // <bind> and <foreach>
        configureXml(
            "        <bind name=\"orderPattern\" value=\"'%' + orderNo + '%'\"/>\n" +
                "        SELECT * FROM t_order WHERE order_no LIKE #{orderPat<caret>\n"
        );
        completeAndFinish("orderPattern", Lookup.NORMAL_SELECT_CHAR);
        checkXmlResult(
            "        <bind name=\"orderPattern\" value=\"'%' + orderNo + '%'\"/>\n" +
                "        SELECT * FROM t_order WHERE order_no LIKE #{orderPattern<caret>}\n"
        );

        configureXml(
            "        SELECT * FROM t_order WHERE id IN\n" +
                "        <foreach collection=\"status\" item=\"boxItem\" open=\"(\" separator=\",\" close=\")\">\n" +
                "            #{box<caret>\n" +
                "        </foreach>\n"
        );
        completeAndFinish("boxItem", Lookup.NORMAL_SELECT_CHAR);
        checkXmlResult(
            "        SELECT * FROM t_order WHERE id IN\n" +
                "        <foreach collection=\"status\" item=\"boxItem\" open=\"(\" separator=\",\" close=\")\">\n" +
                "            #{boxItem<caret>}\n" +
                "        </foreach>\n"
        );

        // jdbcType option value
        configureXml(
            "        SELECT * FROM t_order WHERE order_no = #{orderNo,jdbcType=VARC<caret>\n"
        );
        completeAndFinish("VARCHAR", Lookup.NORMAL_SELECT_CHAR);
        checkXmlResult(
            "        SELECT * FROM t_order WHERE order_no = #{orderNo,jdbcType=VARCHAR<caret>}\n"
        );
    }

    public void testXmlWithoutSqlInjectionCompletesClosingBraceAndOvertypes() {
        MybatisXSettings.getInstance().setSqlHighlightingMode(SqlHighlightingMode.DISABLED.name());
        addOrderMapperJava();
        configureXml(
            "        SELECT * FROM t_order WHERE order_no = #{or<caret>"
        );

        completeAndFinish("orderNo", Lookup.NORMAL_SELECT_CHAR);

        checkXmlResult(
            "        SELECT * FROM t_order WHERE order_no = #{orderNo<caret>}"
        );

        myFixture.type('}');

        checkXmlResult(
            "        SELECT * FROM t_order WHERE order_no = #{orderNo}<caret>"
        );
    }

    private void addOrderMapperJava() {
        myFixture.addClass(
            "package com.demo;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "public interface OrderMapper {\n" +
                "    String find(@Param(\"orderNo\") String orderNo, @Param(\"orderType\") String orderType, @Param(\"status\") String status);\n" +
                "}\n"
        );
    }

    private void configureXml(String body) {
        myFixture.configureByText("OrderMapper.xml", wrapXml(body));
    }

    private void checkXmlResult(String body) {
        myFixture.checkResult(wrapXml(body));
    }

    private static String wrapXml(String body) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
            "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\">\n" +
            "<mapper namespace=\"com.demo.OrderMapper\">\n" +
            "    <select id=\"find\">\n" +
            body +
            "    </select>\n" +
            "</mapper>\n";
    }

    private void completeAndFinish(String lookupString, char completionChar) {
        LookupElement[] elements = myFixture.completeBasic();
        if (elements == null) {
            // Single unambiguous match was auto-inserted by completeBasic().
            return;
        }
        LookupElement target = null;
        for (LookupElement element : elements) {
            if (lookupString.equals(element.getLookupString())) {
                target = element;
                break;
            }
        }
        assertNotNull("Expected completion candidate '" + lookupString + "', actual=" + myFixture.getLookupElementStrings(), target);
        myFixture.getLookup().setCurrentItem(target);
        myFixture.finishLookup(completionChar);
    }
}
