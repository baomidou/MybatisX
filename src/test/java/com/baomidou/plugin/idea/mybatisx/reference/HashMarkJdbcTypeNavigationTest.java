package com.baomidou.plugin.idea.mybatisx.reference;

import com.baomidou.plugin.idea.mybatisx.format.config.SqlHighlightingMode;
import com.baomidou.plugin.idea.mybatisx.highlight.MyBatisXSqlPlaceholderElement;
import com.baomidou.plugin.idea.mybatisx.highlight.SqlLanguageResolver;
import com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings;
import com.intellij.lang.injection.InjectedLanguageManager;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.PsiReference;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.jetbrains.annotations.NotNull;
import org.junit.Test;

import java.util.List;

/**
 * Verifies that variable and {@code jdbcType} inside {@code #{var,jdbcType=VARCHAR}}
 * resolve as two independent navigation paths across MyBatisXSql, plain XML, and Mapper annotations.
 */
public class HashMarkJdbcTypeNavigationTest extends LightJavaCodeInsightFixtureTestCase {

    private SqlHighlightingMode prevHighlightMode;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        prevHighlightMode = MybatisXSettings.getInstance().getSqlHighlightingModeOption();
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            MybatisXSettings.getInstance().setSqlHighlightingModeOption(prevHighlightMode);
            SqlLanguageResolver.invalidateAndRefreshEditors(false);
        } finally {
            super.tearDown();
        }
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
            "package org.apache.ibatis.type;\n" +
                "public enum JdbcType {\n" +
                "    VARCHAR,\n" +
                "    INTEGER,\n" +
                "    NUMERIC;\n" +
                "}\n"
        );
    }

    private void configureStockMapper() {
        addMybatisStubs();
        myFixture.addClass(
            "package demo;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "public interface StockMapper {\n" +
                "    int selectLocationMetadata(@Param(\"epc\") String epc);\n" +
                "}\n"
        );
    }

    @Test
    public void testParserSplitsVariableAndOptionsIntoIndependentRanges() {
        String text = "#{epc,jdbcType=VARCHAR}";
        HashMarkPlaceholderParser.ParsedHashMark parsed =
            HashMarkPlaceholderParser.parseSingle(text, 0, text.length() - 1);
        assertNotNull(parsed);
        assertNotNull(parsed.variableRange());
        assertEquals("epc", parsed.variableRange().substring(text));
        assertTrue(parsed.hasOptions());
        assertEquals(1, parsed.options().size());
        HashMarkPlaceholderParser.OptionSegment opt = parsed.options().get(0);
        assertEquals("jdbcType", opt.key());
        assertEquals("jdbcType", opt.keyRange().substring(text));
        assertEquals("VARCHAR", opt.value());
        assertNotNull(opt.valueRange());
        assertEquals("VARCHAR", opt.valueRange().substring(text));

        String spaced = "WHERE a = #{ a , jdbcType = INTEGER } AND b = #{ b , mode = IN , jdbcType = VARCHAR }";
        List<HashMarkPlaceholderParser.ParsedHashMark> all = HashMarkPlaceholderParser.parseAll(spaced);
        assertEquals(2, all.size());
        assertEquals("a", all.get(0).variableRange().substring(spaced));
        assertEquals("INTEGER", all.get(0).options().get(0).valueRange().substring(spaced));
        assertEquals("b", all.get(1).variableRange().substring(spaced));
        assertEquals(2, all.get(1).options().size());
        assertEquals("IN", all.get(1).options().get(0).valueRange().substring(spaced));
        assertEquals("VARCHAR", all.get(1).options().get(1).valueRange().substring(spaced));
    }

    @Test
    public void testIndependentVariableAndJdbcTypeNavigationInInjectedMyBatisXSql() {
        MybatisXSettings.getInstance().setSqlHighlightingModeOption(SqlHighlightingMode.ALWAYS);
        SqlLanguageResolver.invalidateAndRefreshEditors(false);
        configureStockMapper();

        PsiFile xmlFile = myFixture.configureByText("StockMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\">\n" +
                "<mapper namespace=\"demo.StockMapper\">\n" +
                "    <select id=\"selectLocationMetadata\">\n" +
                "        SELECT 1 FROM t tp\n" +
                "        <if test=\"epc != null and epc != ''\">\n" +
                "            AND tp.epc LIKE CONCAT('%', #{epc,jdbcType=VARCHAR}, '%')\n" +
                "        </if>\n" +
                "    </select>\n" +
                "</mapper>\n"
        );

        int hostPlaceholderStart = xmlFile.getText().indexOf("#{epc,jdbcType=VARCHAR}");
        PsiElement injectedLeaf = InjectedLanguageManager.getInstance(getProject())
            .findInjectedElementAt(xmlFile, hostPlaceholderStart + 2);
        assertNotNull("Expected injected MyBatisXSql leaf at #{epc,jdbcType=VARCHAR}", injectedLeaf);
        assertInstanceOf(injectedLeaf.getParent(), MyBatisXSqlPlaceholderElement.class);

        PsiFile injectedFile = injectedLeaf.getContainingFile();
        int injectedStart = injectedLeaf.getTextRange().getStartOffset();

        // GotoDeclarationHandler must defer to granular PsiReferences so Ctrl+Hover doesn't unify the range
        assertNull(
            "Expected HashMarkGotoDeclarationHandler to defer to MyBatisXSqlPlaceholderElement PsiReferences",
            new HashMarkGotoDeclarationHandler().getGotoDeclarationTargets(injectedLeaf, injectedStart + 2, myFixture.getEditor())
        );

        // 1. Variable segment: epc -> @Param("epc") String epc
        PsiReference varRef = injectedFile.findReferenceAt(injectedStart + 2);
        assertNotNull("Expected variable reference on epc", varRef);
        assertEquals("epc", varRef.getRangeInElement().substring(varRef.getElement().getText()));
        PsiElement varTarget = varRef.resolve();
        assertInstanceOf(varTarget, PsiParameter.class);
        assertEquals("epc", ((PsiParameter) varTarget).getName());

        // 2. jdbcType key segment: jdbcType -> org.apache.ibatis.type.JdbcType
        PsiReference keyRef = injectedFile.findReferenceAt(injectedStart + 6);
        assertNotNull("Expected jdbcType key reference", keyRef);
        assertEquals("jdbcType", keyRef.getRangeInElement().substring(keyRef.getElement().getText()));
        PsiElement keyTarget = keyRef.resolve();
        assertInstanceOf(keyTarget, PsiClass.class);
        assertEquals("org.apache.ibatis.type.JdbcType", ((PsiClass) keyTarget).getQualifiedName());

        // 3. jdbcType value segment: VARCHAR (including caret right before '}') -> JdbcType.VARCHAR
        PsiReference jdbcTypeRef = injectedFile.findReferenceAt(injectedStart + 15);
        assertNotNull("Expected jdbcType value reference on VARCHAR", jdbcTypeRef);
        assertEquals("VARCHAR", jdbcTypeRef.getRangeInElement().substring(jdbcTypeRef.getElement().getText()));
        PsiElement jdbcTypeTarget = jdbcTypeRef.resolve();
        assertInstanceOf(jdbcTypeTarget, PsiField.class);
        assertEquals("VARCHAR", ((PsiField) jdbcTypeTarget).getName());

        PsiReference jdbcTypeEndRef = injectedFile.findReferenceAt(injectedStart + 22);
        assertNotNull("Expected jdbcType value reference at end of VARCHAR before '}'", jdbcTypeEndRef);
        assertEquals("VARCHAR", jdbcTypeEndRef.getRangeInElement().substring(jdbcTypeEndRef.getElement().getText()));
        assertEquals(jdbcTypeTarget, jdbcTypeEndRef.resolve());

        // 4. Prefix '#{' must not resolve as a jump link
        assertNull("Expected no reference on opening '#'", injectedFile.findReferenceAt(injectedStart));
    }

    @Test
    public void testIndependentVariableAndJdbcTypeNavigationInPlainXml() {
        MybatisXSettings.getInstance().setSqlHighlightingModeOption(SqlHighlightingMode.DISABLED);
        SqlLanguageResolver.invalidateAndRefreshEditors(false);
        configureStockMapper();

        PsiFile xmlFile = myFixture.configureByText("StockMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\">\n" +
                "<mapper namespace=\"demo.StockMapper\">\n" +
                "    <select id=\"selectLocationMetadata\">\n" +
                "        AND tp.epc LIKE CONCAT('%', #{epc,jdbcType=VARCHAR}, '%')\n" +
                "    </select>\n" +
                "</mapper>\n"
        );

        int placeholderStart = xmlFile.getText().indexOf("#{epc,jdbcType=VARCHAR}");

        PsiReference varRef = xmlFile.findReferenceAt(placeholderStart + 2);
        assertNotNull("Expected variable reference in XML", varRef);
        assertEquals("epc", varRef.getRangeInElement().substring(varRef.getElement().getText()));
        PsiElement varTarget = varRef.resolve();
        assertInstanceOf(varTarget, PsiParameter.class);
        assertEquals("epc", ((PsiParameter) varTarget).getName());

        PsiReference jdbcTypeRef = xmlFile.findReferenceAt(placeholderStart + 15);
        assertNotNull("Expected jdbcType reference in XML", jdbcTypeRef);
        assertEquals("VARCHAR", jdbcTypeRef.getRangeInElement().substring(jdbcTypeRef.getElement().getText()));
        PsiElement jdbcTypeTarget = jdbcTypeRef.resolve();
        assertInstanceOf(jdbcTypeTarget, PsiField.class);
        assertEquals("VARCHAR", ((PsiField) jdbcTypeTarget).getName());
    }

    @Test
    public void testIndependentNavigationInScriptAnnotation() {
        addMybatisStubs();
        PsiFile javaFile = myFixture.configureByText("AnnotStockMapper.java",
            "package demo;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "import org.apache.ibatis.annotations.Select;\n" +
                "public interface AnnotStockMapper {\n" +
                "    @Select(\"\"\"\n" +
                "        <script>\n" +
                "        SELECT 1 FROM t WHERE epc = #{epc,jdbcType=VARCHAR}\n" +
                "        </script>\n" +
                "        \"\"\")\n" +
                "    int selectByEpc(@Param(\"epc\") String epc);\n" +
                "}\n"
        );

        int hostStart = javaFile.getText().indexOf("#{epc,jdbcType=VARCHAR}");
        PsiElement injected = InjectedLanguageManager.getInstance(getProject())
            .findInjectedElementAt(javaFile, hostStart + 2);
        assertNotNull("Expected XML injection inside <script>", injected);
        PsiFile xmlFile = injected.getContainingFile();
        int xmlPlaceholderStart = xmlFile.getText().indexOf("#{epc,jdbcType=VARCHAR}");

        PsiReference varRef = xmlFile.findReferenceAt(xmlPlaceholderStart + 2);
        assertNotNull(varRef);
        assertEquals("epc", varRef.getRangeInElement().substring(varRef.getElement().getText()));
        assertInstanceOf(varRef.resolve(), PsiParameter.class);

        PsiReference jdbcTypeRef = xmlFile.findReferenceAt(xmlPlaceholderStart + 15);
        assertNotNull(jdbcTypeRef);
        assertEquals("VARCHAR", jdbcTypeRef.getRangeInElement().substring(jdbcTypeRef.getElement().getText()));
        PsiElement jdbcTarget = jdbcTypeRef.resolve();
        assertInstanceOf(jdbcTarget, PsiField.class);
        assertEquals("VARCHAR", ((PsiField) jdbcTarget).getName());
    }
}
