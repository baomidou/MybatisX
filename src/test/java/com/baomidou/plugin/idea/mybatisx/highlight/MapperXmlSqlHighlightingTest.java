package com.baomidou.plugin.idea.mybatisx.highlight;

import com.baomidou.plugin.idea.mybatisx.format.config.SqlHighlightingMode;
import com.baomidou.plugin.idea.mybatisx.format.config.SqlValidationMode;
import com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings;
import com.baomidou.plugin.idea.mybatisx.setting.SqlHighlightingConfigurable;
import com.baomidou.plugin.idea.mybatisx.setting.SqlHighlightingSettingsPanel;
import com.baomidou.plugin.idea.mybatisx.setting.SqlKeywordVersionSettingsState;
import com.intellij.codeInsight.daemon.impl.HighlightInfo;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.lang.injection.InjectedLanguageManager;
import com.intellij.lexer.Lexer;
import com.intellij.openapi.editor.colors.EditorColorsManager;
import com.intellij.openapi.editor.colors.EditorColorsScheme;
import com.intellij.openapi.editor.markup.TextAttributes;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.options.ConfigurationException;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.tree.IElementType;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.LightVirtualFile;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.jetbrains.annotations.NotNull;
import org.junit.Test;

import java.awt.Color;
import java.awt.Font;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Platform integration tests verifying MyBatisX built-in SQL highlighting (Mapper XML,
 * XML entities, CDATA, and injected {@code <script>} annotations), Druid SQL syntax validation
 * (including {@code <include>} expansion and no duplicate errors on {@code <script>}), and the
 * dedicated {@link SqlHighlightingConfigurable} settings submenu.
 */
public class MapperXmlSqlHighlightingTest extends LightJavaCodeInsightFixtureTestCase {

    private SqlHighlightingMode prevHighlightMode;
    private boolean prevStandaloneSql;
    private SqlValidationMode prevValidationMode;
    private String prevAnalysisDialect;
    private SqlKeywordVersionSettingsState prevKeywordVersion;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        MybatisXSettings settings = MybatisXSettings.getInstance();
        prevHighlightMode = settings.getSqlHighlightingModeOption();
        prevStandaloneSql = settings.isSqlHighlightStandaloneSqlFiles();
        prevValidationMode = settings.getSqlValidationModeOption();
        prevAnalysisDialect = settings.getSqlFormatter().getDialect();
        prevKeywordVersion = settings.getSqlKeywordVersion().copy();
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            MybatisXSettings settings = MybatisXSettings.getInstance();
            settings.setSqlHighlightingModeOption(prevHighlightMode);
            settings.setSqlHighlightStandaloneSqlFiles(prevStandaloneSql);
            settings.setSqlValidationModeOption(prevValidationMode);
            settings.getSqlFormatter().setDialect(prevAnalysisDialect);
            settings.setSqlKeywordVersion(prevKeywordVersion);
            SqlLanguageResolver.invalidateAndRefreshEditors(false);
        } finally {
            super.tearDown();
        }
    }

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return JAVA_17;
    }

    private void addMybatisAnnotations() {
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
    public void testMapperXmlPreservesWhitespaceEntitiesAndCdataAndHighlightsTokens() {
        MybatisXSettings.getInstance().setSqlHighlightingModeOption(SqlHighlightingMode.ALWAYS);
        MybatisXSettings.getInstance().setSqlValidationModeOption(SqlValidationMode.DISABLED);

        assertSame(MyBatisXSqlFileType.INSTANCE, MyBatisXSqlLanguage.INSTANCE.getAssociatedFileType());

        myFixture.addClass("package demo; public interface BlogDeleteMapper {}");
        PsiFile file = myFixture.configureByText("BlogDeleteMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
            "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\">\n" +
            "<mapper namespace=\"demo.BlogDeleteMapper\">\n" +
            "    <delete id=\"delByIdAndAgeAfter\">\n" +
            "        DELETE\n" +
            "        FROM t_blog\n" +
            "        WHERE id = #{id,jdbcType=NUMERIC}\n" +
            "            AND age &gt; #{age,jdbcType=NUMERIC}\n" +
            "    </delete>\n" +
            "    <delete id=\"delByIdLessThan\">\n" +
            "        DELETE FROM t_blog\n" +
            "        WHERE id <![CDATA[ < ]]> #{id,jdbcType=NUMERIC}\n" +
            "    </delete>\n" +
            "</mapper>\n"
        );

        int deleteOffset = file.getText().indexOf("DELETE");
        PsiElement injectedDelete = InjectedLanguageManager.getInstance(getProject())
            .findInjectedElementAt(file, deleteOffset);
        assertNotNull("Expected MyBatisXSql injection at DELETE", injectedDelete);
        PsiFile injFile = injectedDelete.getContainingFile();
        assertTrue("Expected MyBatisXSqlFile, got " + injFile, injFile instanceof MyBatisXSqlFile);
        assertSame(MyBatisXSqlFileType.INSTANCE, injFile.getVirtualFile().getFileType());

        String injText = injFile.getText();
        assertTrue("Injected SQL must preserve whitespace between DELETE and FROM, got: " + injText,
            injText.contains("DELETE") && injText.contains("FROM t_blog") && !injText.contains("DELETEFROM"));
        assertTrue("Injected SQL must keep &gt; entity inside the contiguous injected range, got: " + injText,
            injText.contains("AND age &gt; #{age,jdbcType=NUMERIC}"));
        assertEquals(MyBatisXSqlTokenTypes.KEYWORD, injectedDelete.getNode().getElementType());

        int gtOffset = file.getText().indexOf("&gt;");
        PsiElement injectedGt = InjectedLanguageManager.getInstance(getProject())
            .findInjectedElementAt(file, gtOffset);
        assertNotNull("Expected MyBatisXSql injection covering &gt; without splitting background", injectedGt);
        assertEquals("&gt;", injectedGt.getText());
        // XmlTextLiteralEscaper decodes &gt; to > during PSI lexing before patching leaf text back to &gt;,
        // so the PSI leaf keeps OPERATOR while MyBatisXSqlAnnotator highlights &gt; with XML_ENTITY below.
        IElementType gtElementType = injectedGt.getNode().getElementType();
        assertTrue("Expected OPERATOR or XML_ENTITY for injected &gt; leaf, got " + gtElementType,
            gtElementType == MyBatisXSqlTokenTypes.OPERATOR || gtElementType == MyBatisXSqlTokenTypes.XML_ENTITY);

        int cdataOpOffset = file.getText().indexOf("<![CDATA[ < ]]>") + "<![CDATA[ ".length();
        PsiElement injectedCdata = InjectedLanguageManager.getInstance(getProject())
            .findInjectedElementAt(file, cdataOpOffset);
        assertNotNull("Expected MyBatisXSql injection inside CDATA interior", injectedCdata);
        assertEquals("<", injectedCdata.getText());
        assertEquals(MyBatisXSqlTokenTypes.OPERATOR, injectedCdata.getNode().getElementType());
        assertFalse("CDATA wrapper must stay outside injected SQL text",
            injectedCdata.getContainingFile().getText().contains("<![CDATA["));

        List<HighlightInfo> highlights = myFixture.doHighlighting();
        int fromOffset = file.getText().indexOf("FROM t_blog");
        int eqOffset = file.getText().indexOf("= #{id,jdbcType=NUMERIC}");
        int hashOffset = file.getText().indexOf("#{id,jdbcType=NUMERIC}");
        boolean hasKeywordAttr = highlights.stream().anyMatch(info ->
            info.startOffset == fromOffset
                && info.endOffset == fromOffset + "FROM".length()
                && MyBatisXSqlSyntaxHighlighter.KEYWORD.equals(info.forcedTextAttributesKey)
        );
        boolean hasOperatorAttr = highlights.stream().anyMatch(info ->
            info.startOffset == eqOffset
                && info.endOffset == eqOffset + 1
                && MyBatisXSqlSyntaxHighlighter.OPERATOR.equals(info.forcedTextAttributesKey)
        );
        boolean hasXmlEntityAttr = highlights.stream().anyMatch(info ->
            info.startOffset == gtOffset
                && info.endOffset == gtOffset + "&gt;".length()
                && MyBatisXSqlSyntaxHighlighter.XML_ENTITY.equals(info.forcedTextAttributesKey)
        );
        boolean hasPlaceholderAttr = highlights.stream().anyMatch(info ->
            info.startOffset == hashOffset
                && info.endOffset == hashOffset + "#{id,jdbcType=NUMERIC}".length()
                && MyBatisXSqlSyntaxHighlighter.HASH_PLACEHOLDER.equals(info.forcedTextAttributesKey)
        );
        assertTrue("Expected MyBatisXSql KEYWORD highlight on FROM", hasKeywordAttr);
        assertTrue("Expected MyBatisXSql OPERATOR highlight on =", hasOperatorAttr);
        assertTrue("Expected MyBatisXSql XML_ENTITY highlight on &gt;", hasXmlEntityAttr);
        assertTrue("Expected MyBatisXSql HASH_PLACEHOLDER highlight on #{id,jdbcType=NUMERIC}", hasPlaceholderAttr);
    }

    @Test
    public void testJavaScriptAnnotationHighlightsSqlTokens() {
        MybatisXSettings.getInstance().setSqlHighlightingModeOption(SqlHighlightingMode.ALWAYS);
        MybatisXSettings.getInstance().setSqlValidationModeOption(SqlValidationMode.DISABLED);

        addMybatisAnnotations();
        PsiFile file = myFixture.configureByText("ScriptHighlightMapper.java",
            "package demo;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "import org.apache.ibatis.annotations.Select;\n" +
                "public interface ScriptHighlightMapper {\n" +
                "    @Select(\"\"\"\n" +
                "        <script>\n" +
                "        SELECT id FROM t_blog\n" +
                "        <if test=\"id != null\">\n" +
                "            WHERE id = #{id}\n" +
                "        </if>\n" +
                "        </script>\n" +
                "        \"\"\")\n" +
                "    int findOne(@Param(\"id\") Long id);\n" +
                "}\n"
        );

        List<HighlightInfo> highlights = myFixture.doHighlighting();
        int selectOffset = file.getText().indexOf("SELECT id");
        int placeholderOffset = file.getText().indexOf("#{id}");

        boolean selectHighlighted = highlights.stream().anyMatch(info ->
            info.startOffset == selectOffset
                && info.endOffset == selectOffset + "SELECT".length()
                && MyBatisXSqlSyntaxHighlighter.KEYWORD.equals(info.forcedTextAttributesKey)
        );
        boolean placeholderHighlighted = highlights.stream().anyMatch(info ->
            info.startOffset == placeholderOffset
                && info.endOffset == placeholderOffset + "#{id}".length()
                && MyBatisXSqlSyntaxHighlighter.HASH_PLACEHOLDER.equals(info.forcedTextAttributesKey)
        );
        assertTrue("Expected SQL KEYWORD highlight inside <script> annotation", selectHighlighted);
        assertTrue("Expected SQL HASH_PLACEHOLDER highlight inside <script> annotation", placeholderHighlighted);
    }

    @Test
    public void testXmlSqlSyntaxValidatorExpandsIncludeAndMapsErrors() {
        MybatisXSettings.getInstance().setSqlHighlightingModeOption(SqlHighlightingMode.ALWAYS);
        MybatisXSettings.getInstance().setSqlValidationModeOption(SqlValidationMode.ALWAYS);
        MybatisXSettings.getInstance().getSqlFormatter().setDialect("mysql");
        SqlLanguageResolver.invalidateAndRefreshEditors(false);

        myFixture.addClass("package demo; public interface IncludeValidationMapper {}");
        PsiFile file = myFixture.configureByText("IncludeValidationMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
            "<mapper namespace=\"demo.IncludeValidationMapper\">\n" +
            "    <sql id=\"Base_Column_List\">\n" +
            "        id, age, content, title, money\n" +
            "    </sql>\n" +
            "    <select id=\"selectValid\">\n" +
            "        SELECT\n" +
            "        <include refid=\"Base_Column_List\"/>\n" +
            "        FROM t_blog\n" +
            "        WHERE id = #{id,jdbcType=NUMERIC}\n" +
            "    </select>\n" +
            "    <select id=\"selectBroken\">\n" +
            "        SELECT\n" +
            "        <include refid=\"Base_Column_List\"/>,\n" +
            "        FROM t_blog\n" +
            "        WHERE id = #{id,jdbcType=NUMERIC}\n" +
            "    </select>\n" +
            "    <select id=\"selectUnresolvedInclude\">\n" +
            "        SELECT <include refid=\"Missing_Fragment\"/> FROMx t_blog\n" +
            "    </select>\n" +
            "</mapper>\n"
        );

        int brokenStart = file.getText().indexOf("<select id=\"selectBroken\">");
        int brokenEnd = file.getText().indexOf("</select>", brokenStart);
        int validStart = file.getText().indexOf("<select id=\"selectValid\">");
        int validEnd = file.getText().indexOf("</select>", validStart);
        int unresolvedStart = file.getText().indexOf("<select id=\"selectUnresolvedInclude\">");
        int unresolvedEnd = file.getText().indexOf("</select>", unresolvedStart);

        List<HighlightInfo> sqlErrors = myFixture.doHighlighting().stream()
            .filter(info -> info.getSeverity() == HighlightSeverity.ERROR && info.getDescription() != null
                && info.getDescription().toLowerCase().contains("syntax error"))
            .collect(Collectors.toList());

        assertFalse("Expected Druid syntax error inside selectBroken", sqlErrors.isEmpty());
        assertTrue("Expected error to fall inside selectBroken",
            sqlErrors.stream().anyMatch(e -> e.startOffset >= brokenStart && e.endOffset <= brokenEnd));
        assertTrue("Expected no Druid syntax errors inside selectValid",
            sqlErrors.stream().noneMatch(e -> e.startOffset >= validStart && e.endOffset <= validEnd));
        assertTrue("Expected unresolved <include> to be skipped without false positives",
            sqlErrors.stream().noneMatch(e -> e.startOffset >= unresolvedStart && e.endOffset <= unresolvedEnd));
    }

    @Test
    public void testScriptAnnotationDoesNotDuplicateSyntaxErrors() {
        MybatisXSettings.getInstance().setSqlValidationModeOption(SqlValidationMode.ALWAYS);
        MybatisXSettings.getInstance().getSqlFormatter().setDialect("mysql");
        SqlLanguageResolver.invalidateAndRefreshEditors(false);

        addMybatisAnnotations();
        myFixture.configureByText("ScriptErrorMapper.java",
            "package demo;\n" +
                "import org.apache.ibatis.annotations.Select;\n" +
                "public interface ScriptErrorMapper {\n" +
                "    @Select(\"<script>SELECT id, FROM t_blog</script>\")\n" +
                "    int bad();\n" +
                "}\n"
        );

        List<HighlightInfo> druidErrors = myFixture.doHighlighting().stream()
            .filter(info -> info.getSeverity() == HighlightSeverity.ERROR
                && info.getDescription() != null
                && info.getDescription().toLowerCase().contains("syntax error"))
            .collect(Collectors.toList());
        assertEquals("Expected exactly one Druid syntax error on <script> annotation, got: " + druidErrors,
            1, druidErrors.size());
    }

    @Test
    public void testLegacyValidationMigrationAndConfigurableLifecycle() throws Exception {
        // Legacy enableSqlSyntaxValidation=true migrates to ALWAYS
        MybatisXSettings legacyOn = new MybatisXSettings();
        legacyOn.setEnableSqlSyntaxValidation(Boolean.TRUE);
        MybatisXSettings targetOn = new MybatisXSettings();
        targetOn.loadState(legacyOn);
        assertEquals(SqlValidationMode.ALWAYS, targetOn.getSqlValidationModeOption());
        assertNull(targetOn.getEnableSqlSyntaxValidation());

        // Legacy enableSqlSyntaxValidation=false migrates to AUTO (Community Edition active by default)
        MybatisXSettings legacyOff = new MybatisXSettings();
        legacyOff.setEnableSqlSyntaxValidation(Boolean.FALSE);
        MybatisXSettings targetOff = new MybatisXSettings();
        targetOff.loadState(legacyOff);
        assertEquals(SqlValidationMode.AUTO, targetOff.getSqlValidationModeOption());
        assertNull(targetOff.getEnableSqlSyntaxValidation());

        // Configurable apply & reset + global dialect always follows sqlFormatter.dialect
        MybatisXSettings settings = MybatisXSettings.getInstance();
        settings.setSqlHighlightingModeOption(SqlHighlightingMode.AUTO);
        settings.setSqlHighlightStandaloneSqlFiles(true);
        settings.setSqlValidationModeOption(SqlValidationMode.AUTO);
        settings.getSqlFormatter().setDialect("postgresql");
        SqlLanguageResolver.invalidateAndRefreshEditors(false);

        SqlHighlightingConfigurable configurable = new SqlHighlightingConfigurable();
        try {
            assertNotNull(configurable.createComponent());
            assertFalse(configurable.isModified());

            var panelField = SqlHighlightingConfigurable.class.getDeclaredField("panel");
            panelField.setAccessible(true);
            SqlHighlightingSettingsPanel panel = (SqlHighlightingSettingsPanel) panelField.get(configurable);
            assertEquals("postgresql", panel.getInheritedDialect());
            assertEquals("postgresql", SqlLanguageResolver.resolveGlobalDialect().getName());

            panel.setSqlHighlightingMode(SqlHighlightingMode.ALWAYS);
            panel.setHighlightStandaloneSqlFiles(false);
            panel.setSqlValidationMode(SqlValidationMode.ALWAYS);
            assertTrue(configurable.isModified());

            configurable.apply();
            assertFalse(configurable.isModified());
            assertEquals(SqlHighlightingMode.ALWAYS, settings.getSqlHighlightingModeOption());
            assertFalse(settings.isSqlHighlightStandaloneSqlFiles());
            assertEquals(SqlValidationMode.ALWAYS, settings.getSqlValidationModeOption());
            assertEquals("postgresql", SqlLanguageResolver.resolveGlobalDialect().getName());

            panel.setSqlHighlightingMode(SqlHighlightingMode.DISABLED);
            assertTrue(configurable.isModified());
            configurable.reset();
            assertFalse(configurable.isModified());
            assertEquals(SqlHighlightingMode.ALWAYS, panel.getSqlHighlightingMode());
        } finally {
            configurable.disposeUIResources();
        }
    }

    @Test
    public void testStandaloneSqlFileHighlightingValidationAndOverriderSafety() {
        MybatisXSettings settings = MybatisXSettings.getInstance();
        settings.setSqlHighlightingModeOption(SqlHighlightingMode.AUTO);
        settings.setSqlHighlightStandaloneSqlFiles(true);
        settings.setSqlValidationModeOption(SqlValidationMode.ALWAYS);
        settings.getSqlFormatter().setDialect("mysql");
        SqlLanguageResolver.invalidateAndRefreshEditors(false);

        // Verify FileTypeOverrider safety across .sql vs non-.sql and toggle states
        MyBatisXSqlFileTypeOverrider overrider = new MyBatisXSqlFileTypeOverrider();
        LightVirtualFile sqlVFile = new LightVirtualFile("demo_query.sql", "SELECT 1");
        LightVirtualFile xmlVFile = new LightVirtualFile("demo_mapper.xml", "<mapper/>");
        assertNull("Overrider must never match non-.sql files", overrider.getOverriddenFileType(xmlVFile));

        FileType overridden = overrider.getOverriddenFileType(sqlVFile);
        if (SqlLanguageResolver.hasExternalSqlLanguage()) {
            assertNull("Overrider must never hijack .sql when external SQL plugin exists", overridden);
        } else {
            assertSame("Overrider must claim .sql in Community/no-SQL mode", MyBatisXSqlFileType.INSTANCE, overridden);
            settings.setSqlHighlightStandaloneSqlFiles(false);
            assertNull("Overrider must respect standalone .sql checkbox when disabled",
                overrider.getOverriddenFileType(sqlVFile));
            settings.setSqlHighlightStandaloneSqlFiles(true);
            settings.setSqlHighlightingModeOption(SqlHighlightingMode.DISABLED);
            assertNull("Overrider must respect DISABLED highlighting mode",
                overrider.getOverriddenFileType(sqlVFile));
        }

        // Verify standalone MyBatisXSqlFile runs Druid validation when enabled
        settings.setSqlHighlightingModeOption(SqlHighlightingMode.AUTO);
        settings.setSqlValidationModeOption(SqlValidationMode.ALWAYS);
        myFixture.configureByText(MyBatisXSqlFileType.INSTANCE, "SELECT id, FROM t_blog WHERE id = #{id}");
        List<HighlightInfo> sqlErrors = myFixture.doHighlighting().stream()
            .filter(info -> info.getSeverity() == HighlightSeverity.ERROR
                && info.getDescription() != null
                && info.getDescription().toLowerCase().contains("syntax error"))
            .collect(Collectors.toList());
        assertFalse("Expected Druid syntax error in standalone MyBatisXSqlFile", sqlErrors.isEmpty());
    }

    @Test
    public void testVersionGatedMysqlJsonFunctionsAndConfigurableValidation() throws Exception {
        MybatisXSettings settings = MybatisXSettings.getInstance();
        settings.setSqlHighlightingModeOption(SqlHighlightingMode.ALWAYS);
        settings.setSqlValidationModeOption(SqlValidationMode.DISABLED);
        settings.getSqlFormatter().setDialect("mysql");

        myFixture.addClass("package demo; public interface JsonTraceMapper {}");
        PsiFile file = myFixture.configureByText("JsonTraceMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
            "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\">\n" +
            "<mapper namespace=\"demo.JsonTraceMapper\">\n" +
            "    <select id=\"findTrace\">\n" +
            "        SELECT JSON_UNQUOTE(JSON_EXTRACT(dcr.old_data, '$.epc')) COLLATE utf8mb4_unicode_ci,\n" +
            "               ROW_NUMBER() OVER (ORDER BY dcr.id DESC) AS rn\n" +
            "        FROM ftw_data_change_record dcr\n" +
            "    </select>\n" +
            "</mapper>\n"
        );

        int jsonUnquoteOffset = file.getText().indexOf("JSON_UNQUOTE");
        int jsonExtractOffset = file.getText().indexOf("JSON_EXTRACT");
        int rowNumberOffset = file.getText().indexOf("ROW_NUMBER");
        int collateOffset = file.getText().indexOf("COLLATE");

        // MySQL 5.6 fallback: universal COLLATE highlights, JSON_* (5.7+) and ROW_NUMBER (8.0+) do not highlight as FUNCTION
        SqlKeywordVersionSettingsState v56State = new SqlKeywordVersionSettingsState();
        v56State.setMysqlDefaultVersion("5.6");
        settings.setSqlKeywordVersion(v56State);
        SqlLanguageResolver.invalidateAndRefreshEditors(false);

        List<HighlightInfo> hl56 = myFixture.doHighlighting();
        assertTrue(hasAttr(hl56, collateOffset, "COLLATE", MyBatisXSqlSyntaxHighlighter.KEYWORD));
        assertFalse(hasAttr(hl56, jsonUnquoteOffset, "JSON_UNQUOTE", MyBatisXSqlSyntaxHighlighter.FUNCTION));
        assertFalse(hasAttr(hl56, jsonExtractOffset, "JSON_EXTRACT", MyBatisXSqlSyntaxHighlighter.FUNCTION));
        assertFalse(hasAttr(hl56, rowNumberOffset, "ROW_NUMBER", MyBatisXSqlSyntaxHighlighter.FUNCTION));

        // MySQL 5.7 fallback: JSON_UNQUOTE & JSON_EXTRACT highlight as FUNCTION, ROW_NUMBER (8.0+) stays IDENTIFIER
        SqlKeywordVersionSettingsState v57State = new SqlKeywordVersionSettingsState();
        v57State.setMysqlDefaultVersion("5.7");
        settings.setSqlKeywordVersion(v57State);
        SqlLanguageResolver.invalidateAndRefreshEditors(false);

        List<HighlightInfo> hl57 = myFixture.doHighlighting();
        assertTrue(hasAttr(hl57, jsonUnquoteOffset, "JSON_UNQUOTE", MyBatisXSqlSyntaxHighlighter.FUNCTION));
        assertTrue(hasAttr(hl57, jsonExtractOffset, "JSON_EXTRACT", MyBatisXSqlSyntaxHighlighter.FUNCTION));
        assertFalse(hasAttr(hl57, rowNumberOffset, "ROW_NUMBER", MyBatisXSqlSyntaxHighlighter.FUNCTION));

        // MySQL 8.0 fallback: JSON_UNQUOTE, JSON_EXTRACT, and ROW_NUMBER all highlight as FUNCTION
        SqlKeywordVersionSettingsState v80State = new SqlKeywordVersionSettingsState();
        v80State.setMysqlDefaultVersion("8.0");
        settings.setSqlKeywordVersion(v80State);
        SqlLanguageResolver.invalidateAndRefreshEditors(false);

        List<HighlightInfo> hl80 = myFixture.doHighlighting();
        assertTrue(hasAttr(hl80, jsonUnquoteOffset, "JSON_UNQUOTE", MyBatisXSqlSyntaxHighlighter.FUNCTION));
        assertTrue(hasAttr(hl80, jsonExtractOffset, "JSON_EXTRACT", MyBatisXSqlSyntaxHighlighter.FUNCTION));
        assertTrue(hasAttr(hl80, rowNumberOffset, "ROW_NUMBER", MyBatisXSqlSyntaxHighlighter.FUNCTION));

        // Verify SqlHighlightingConfigurable persists & validates default versions
        SqlHighlightingConfigurable configurable = new SqlHighlightingConfigurable();
        try {
            assertNotNull(configurable.createComponent());
            var panelField = SqlHighlightingConfigurable.class.getDeclaredField("panel");
            panelField.setAccessible(true);
            SqlHighlightingSettingsPanel panel = (SqlHighlightingSettingsPanel) panelField.get(configurable);

            panel.setMysqlDefaultVersion("invalid-ver");
            assertTrue(configurable.isModified());
            boolean threw = false;
            try {
                configurable.apply();
            } catch (ConfigurationException expected) {
                threw = true;
            }
            assertTrue("Invalid default DB version must fail validation", threw);

            panel.setMysqlDefaultVersion("5.7");
            panel.setPostgresqlDefaultVersion("15.4");
            panel.setOracleDefaultVersion("19c");
            configurable.apply();
            assertFalse(configurable.isModified());
            assertEquals("5.7", settings.getSqlKeywordVersion().getMysqlDefaultVersion());
            assertEquals("15.4", settings.getSqlKeywordVersion().getPostgresqlDefaultVersion());
            assertEquals("19c", settings.getSqlKeywordVersion().getOracleDefaultVersion());
        } finally {
            configurable.disposeUIResources();
        }
    }

    @Test
    public void testJsonQuoteAndJsonArrayHighlightingAndManualColorCustomization() throws Exception {
        MybatisXSettings settings = MybatisXSettings.getInstance();
        settings.setSqlHighlightingModeOption(SqlHighlightingMode.ALWAYS);
        settings.setSqlValidationModeOption(SqlValidationMode.DISABLED);
        settings.getSqlFormatter().setDialect("ansi");
        SqlLanguageResolver.invalidateAndRefreshEditors(false);

        // 1. Default ANSI dialect still distinguishes json_quote / json_array as FUNCTION in Mapper XML
        myFixture.addClass("package demo; public interface JsonFnMapper {}");
        PsiFile file = myFixture.configureByText("JsonFnMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
            "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\">\n" +
            "<mapper namespace=\"demo.JsonFnMapper\">\n" +
            "    <select id=\"findByTag\">\n" +
            "        SELECT id FROM t_item\n" +
            "        WHERE JSON_CONTAINS(tags, json_array(json_quote(#{tag})))\n" +
            "    </select>\n" +
            "</mapper>\n"
        );

        int jsonArrayOffset = file.getText().indexOf("json_array");
        int jsonQuoteOffset = file.getText().indexOf("json_quote");
        int jsonContainsOffset = file.getText().indexOf("JSON_CONTAINS");

        List<HighlightInfo> hl = myFixture.doHighlighting();
        assertTrue("Expected json_array to highlight as FUNCTION under default ansi dialect",
            hasAttr(hl, jsonArrayOffset, "json_array", MyBatisXSqlSyntaxHighlighter.FUNCTION));
        assertTrue("Expected json_quote to highlight as FUNCTION under default ansi dialect",
            hasAttr(hl, jsonQuoteOffset, "json_quote", MyBatisXSqlSyntaxHighlighter.FUNCTION));
        assertTrue("Expected JSON_CONTAINS to highlight as FUNCTION under default ansi dialect",
            hasAttr(hl, jsonContainsOffset, "JSON_CONTAINS", MyBatisXSqlSyntaxHighlighter.FUNCTION));

        // 2. ColorSettingsPage demo text showcases JSON_ARRAY & JSON_QUOTE and lexes them as FUNCTION
        MyBatisXSqlColorSettingsPage colorPage = new MyBatisXSqlColorSettingsPage();
        String demoText = colorPage.getDemoText();
        assertTrue(demoText.contains("JSON_ARRAY"));
        assertTrue(demoText.contains("JSON_QUOTE"));
        Lexer demoLexer = colorPage.getHighlighter().getHighlightingLexer();
        demoLexer.start(demoText, 0, demoText.length(), 0);
        IElementType jsonArrayType = null;
        IElementType jsonQuoteType = null;
        IElementType quotedIdType = null;
        while (demoLexer.getTokenType() != null) {
            String tok = demoText.substring(demoLexer.getTokenStart(), demoLexer.getTokenEnd());
            if ("JSON_ARRAY".equals(tok)) jsonArrayType = demoLexer.getTokenType();
            if ("JSON_QUOTE".equals(tok)) jsonQuoteType = demoLexer.getTokenType();
            if ("`user_name`".equals(tok)) quotedIdType = demoLexer.getTokenType();
            demoLexer.advance();
        }
        assertEquals(MyBatisXSqlTokenTypes.FUNCTION, jsonArrayType);
        assertEquals(MyBatisXSqlTokenTypes.FUNCTION, jsonQuoteType);
        assertEquals(MyBatisXSqlTokenTypes.QUOTED_IDENTIFIER, quotedIdType);

        // 3. Manual color customization via SqlHighlightingConfigurable persists to active EditorColorsScheme
        EditorColorsManager colorManager = EditorColorsManager.getInstance();
        EditorColorsScheme originalScheme = colorManager.getGlobalScheme();
        TextAttributes originalFnAttrs = MyBatisXSqlColorSchemeHelper.resolveEffectiveAttributes(
            originalScheme,
            MyBatisXSqlSyntaxHighlighter.FUNCTION
        );
        Color customColor = new Color(0x12, 0xAB, 0x34);
        TextAttributes customFnAttrs = MyBatisXSqlColorSchemeHelper.withStyle(originalFnAttrs, customColor, true, false);

        SqlHighlightingConfigurable configurable = new SqlHighlightingConfigurable();
        try {
            assertNotNull(configurable.createComponent());
            var panelField = SqlHighlightingConfigurable.class.getDeclaredField("panel");
            panelField.setAccessible(true);
            SqlHighlightingSettingsPanel panel = (SqlHighlightingSettingsPanel) panelField.get(configurable);

            panel.setDraftColorOverrides(Map.of(MyBatisXSqlSyntaxHighlighter.FUNCTION, customFnAttrs));
            assertTrue("Draft color overrides must mark configurable modified", configurable.isModified());

            // Reset discards draft overrides without mutating global color scheme
            configurable.reset();
            assertFalse(configurable.isModified());
            assertFalse(panel.hasPendingColorOverrides());
            assertEquals(
                originalFnAttrs.getForegroundColor(),
                MyBatisXSqlColorSchemeHelper.resolveEffectiveAttributes(
                    colorManager.getGlobalScheme(),
                    MyBatisXSqlSyntaxHighlighter.FUNCTION
                ).getForegroundColor()
            );

            // Apply persists custom color & font style into the active EditorColorsScheme
            panel.setDraftColorOverrides(Map.of(MyBatisXSqlSyntaxHighlighter.FUNCTION, customFnAttrs));
            assertTrue(configurable.isModified());
            configurable.apply();
            assertFalse(configurable.isModified());
            assertFalse(panel.hasPendingColorOverrides());

            TextAttributes persisted = MyBatisXSqlColorSchemeHelper.resolveEffectiveAttributes(
                colorManager.getGlobalScheme(),
                MyBatisXSqlSyntaxHighlighter.FUNCTION
            );
            assertEquals(customColor, persisted.getForegroundColor());
            assertEquals(Font.BOLD, persisted.getFontType());
        } finally {
            configurable.disposeUIResources();
            MyBatisXSqlColorSchemeHelper.applyColorOverrides(Map.of(MyBatisXSqlSyntaxHighlighter.FUNCTION, originalFnAttrs));
            colorManager.setGlobalScheme(originalScheme);
        }
    }

    private static boolean hasAttr(List<HighlightInfo> highlights,
                                   int startOffset,
                                   String token,
                                   com.intellij.openapi.editor.colors.TextAttributesKey expectedKey) {
        return highlights.stream().anyMatch(info ->
            info.startOffset == startOffset
                && info.endOffset == startOffset + token.length()
                && expectedKey.equals(info.forcedTextAttributesKey)
        );
    }
}
