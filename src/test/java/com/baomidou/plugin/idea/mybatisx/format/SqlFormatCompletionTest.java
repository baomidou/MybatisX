package com.baomidou.plugin.idea.mybatisx.format;

import com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings;
import com.baomidou.plugin.idea.mybatisx.setting.PluginLanguage;
import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.codeInsight.lookup.LookupElementPresentation;
import com.intellij.openapi.application.PathManager;
import com.intellij.openapi.vfs.newvfs.impl.VfsRootAccess;
import com.intellij.psi.PsiFile;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;

import java.util.List;

/**
 * Verifies that {@code .sqlformat} is associated with YAML and that localized auto-completion
 * with uppercase enum/dialect values and meanings works for {@code .sqlformat}, {@code .sqlformat.yml},
 * {@code .sqlformat.yaml}, and {@code .sqlformat.json}.
 */
public class SqlFormatCompletionTest extends BasePlatformTestCase {

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        String jarPath = PathManager.getJarPathForClass(SqlFormatCompletionTest.class);
        if (jarPath != null) {
            VfsRootAccess.allowRootAccess(getTestRootDisposable(), jarPath);
        }
        VfsRootAccess.allowRootAccess(getTestRootDisposable(), PathManager.getPluginsPath());
    }

    public void testSqlFormatAssociatedWithYaml() {
        PsiFile file = myFixture.configureByText(".sqlformat", "dialect: MYSQL\n");
        assertEquals("YAML", file.getFileType().getName());
    }

    public void testRootKeyCompletionWithLocalizedMeaning() {
        MybatisXSettings settings = MybatisXSettings.getInstance();
        PluginLanguage previous = settings.getLanguageOption();
        try {
            settings.setLanguageOption(PluginLanguage.CHINESE);
            myFixture.configureByText(".sqlformat", "<caret>");
            LookupElement[] elements = myFixture.completeBasic();
            assertNotNull(elements);
            List<String> variants = myFixture.getLookupElementStrings();
            assertNotNull(variants);
            assertTrue(variants.containsAll(List.of("dialect", "customDialects", "style", "mybatis")));

            LookupElement dialectItem = findLookup(elements, "dialect");
            assertNotNull(dialectItem);
            String zhTypeText = renderTypeText(dialectItem);
            assertNotNull(zhTypeText);
            assertTrue("Expected Chinese meaning for dialect, got: " + zhTypeText, zhTypeText.contains("方言"));

            settings.setLanguageOption(PluginLanguage.ENGLISH);
            myFixture.configureByText(".sqlformat", "<caret>");
            LookupElement[] enElements = myFixture.completeBasic();
            LookupElement enDialect = findLookup(enElements, "dialect");
            assertNotNull(enDialect);
            String enTypeText = renderTypeText(enDialect);
            assertNotNull(enTypeText);
            assertTrue("Expected English meaning for dialect, got: " + enTypeText, enTypeText.contains("dialect"));
        } finally {
            settings.setLanguageOption(previous);
        }
    }

    public void testUppercaseEnumAndDialectCompletionWithMeaning() {
        MybatisXSettings settings = MybatisXSettings.getInstance();
        PluginLanguage previous = settings.getLanguageOption();
        try {
            settings.setLanguageOption(PluginLanguage.CHINESE);

            myFixture.configureByText(".sqlformat", "dialect: <caret>\n");
            LookupElement[] dialectElements = myFixture.completeBasic();
            List<String> dialects = myFixture.getLookupElementStrings();
            assertNotNull(dialects);
            assertTrue(dialects.containsAll(List.of("ANSI", "MYSQL", "POSTGRESQL", "ORACLE")));
            assertFalse("Lowercase mysql should not be suggested", dialects.contains("mysql"));

            myFixture.configureByText(".sqlformat",
                "style:\n" +
                    "  preset: <caret>");
            myFixture.completeBasic();
            List<String> presets = myFixture.getLookupElementStrings();
            assertNotNull(presets);
            assertTrue(presets.containsAll(List.of("STANDARD", "COMPACT", "ALIGNED")));
            assertFalse("Lowercase standard should not be suggested", presets.contains("standard"));

            myFixture.configureByText(".sqlformat",
                "style:\n" +
                    "  newlines:\n" +
                    "    selectColumns: <caret>");
            LookupElement[] selectElements = myFixture.completeBasic();
            List<String> selectColumns = myFixture.getLookupElementStrings();
            assertNotNull(selectColumns);
            assertTrue(selectColumns.containsAll(List.of("ALWAYS", "NEVER", "AUTO")));
            assertFalse("Lowercase auto should not be suggested", selectColumns.contains("auto"));

            LookupElement autoElem = findLookup(selectElements, "AUTO");
            assertNotNull(autoElem);
            String autoMeaning = renderTypeText(autoElem);
            assertNotNull(autoMeaning);
            assertTrue("Expected Chinese meaning for AUTO, got: " + autoMeaning, autoMeaning.contains("自动换行"));
        } finally {
            settings.setLanguageOption(previous);
        }
    }

    public void testSqlFormatYmlAndJsonCompletion() {
        myFixture.configureByText(".sqlformat.yml",
            "mybatis:\n" +
                "  <caret>");
        myFixture.completeBasic();
        List<String> mybatisKeys = myFixture.getLookupElementStrings();
        assertNotNull(mybatisKeys);
        assertTrue(mybatisKeys.containsAll(List.of("preservePlaceholders", "formatDynamicTags", "dynamicTagAlignment")));

        myFixture.configureByText(".sqlformat.json",
            "{\n" +
                "  \"<caret>\"\n" +
                "}");
        myFixture.completeBasic();
        List<String> jsonRootKeys = myFixture.getLookupElementStrings();
        assertNotNull(jsonRootKeys);
        assertTrue(jsonRootKeys.containsAll(List.of("dialect", "style", "mybatis")));
    }

    public void testUiAlignedKeysAndRemovedAbsentKeys() {
        myFixture.configureByText(".sqlformat",
            "style:\n" +
                "  <caret>");
        myFixture.completeBasic();
        List<String> styleKeys = myFixture.getLookupElementStrings();
        assertNotNull(styleKeys);
        assertTrue(styleKeys.containsAll(List.of("preset", "indentSize", "useTabs", "maxLineLength", "semicolon", "case", "newlines", "alignment")));
        assertFalse(styleKeys.contains("preserveBlankLines"));

        myFixture.configureByText(".sqlformat",
            "style:\n" +
                "  newlines:\n" +
                "    <caret>");
        myFixture.completeBasic();
        List<String> newlineKeys = myFixture.getLookupElementStrings();
        assertNotNull(newlineKeys);
        assertTrue("Expected newline keys, got: " + newlineKeys, newlineKeys.containsAll(List.of(
            "majorClauses", "selectColumns", "insertColumns", "commaPosition",
            "joinBreak", "joinOnNewLine", "logicalOperator", "subqueryNewline",
            "windowOverWrap", "functionCallWrap", "caseWhenWrap"
        )));
        assertFalse(newlineKeys.contains("functionCallMaxLength"));
        assertFalse(newlineKeys.contains("selectWidthMode"));
        assertFalse(newlineKeys.contains("selectMaxLineLength"));
        assertFalse(newlineKeys.contains("insertWidthMode"));
        assertFalse(newlineKeys.contains("insertMaxLineLength"));

        myFixture.configureByText(".sqlformat",
            "customDialects:\n" +
                "  my_db:\n" +
                "    <caret>");
        myFixture.completeBasic();
        List<String> customKeys = myFixture.getLookupElementStrings();
        assertNotNull(customKeys);
        assertTrue(customKeys.containsAll(List.of("extends", "extraKeywords", "extraFunctions", "identifierQuote", "stringQuote")));
        assertFalse(customKeys.contains("extendsDialect"));
        assertFalse(customKeys.contains("extraDataTypes"));
        assertFalse(customKeys.contains("supportsDollarQuotedStrings"));
        assertFalse(customKeys.contains("supportsHashLineComment"));
    }

    private static LookupElement findLookup(LookupElement[] elements, String lookupString) {
        if (elements == null) {
            return null;
        }
        for (LookupElement element : elements) {
            if (lookupString.equals(element.getLookupString())) {
                return element;
            }
        }
        return null;
    }

    private static String renderTypeText(LookupElement element) {
        LookupElementPresentation presentation = new LookupElementPresentation();
        element.renderElement(presentation);
        return presentation.getTypeText();
    }
}
