package com.baomidou.plugin.idea.mybatisx.format;

import com.intellij.openapi.application.PathManager;
import com.intellij.openapi.vfs.newvfs.impl.VfsRootAccess;
import com.intellij.psi.PsiFile;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;

import java.util.List;

/**
 * Verifies that {@code .sqlformat} is associated with YAML and that JSON Schema
 * auto-completion works for {@code .sqlformat}, {@code .sqlformat.yml}, {@code .sqlformat.yaml},
 * and {@code .sqlformat.json}.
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
        PsiFile file = myFixture.configureByText(".sqlformat", "dialect: mysql\n");
        assertEquals("YAML", file.getFileType().getName());
    }

    public void testRootKeyCompletion() {
        myFixture.configureByText(".sqlformat", "<caret>");
        myFixture.completeBasic();
        List<String> variants = myFixture.getLookupElementStrings();
        assertNotNull(variants);
        assertTrue(variants.containsAll(List.of("dialect", "customDialects", "style", "mybatis")));
    }

    public void testNestedKeyAndEnumValueCompletion() {
        myFixture.configureByText(".sqlformat",
            "dialect: <caret>\n");
        myFixture.completeBasic();
        List<String> dialects = myFixture.getLookupElementStrings();
        assertNotNull(dialects);
        assertTrue(dialects.containsAll(List.of("ansi", "mysql", "postgresql", "oracle")));

        myFixture.configureByText(".sqlformat",
            "style:\n" +
                "  <caret>");
        myFixture.completeBasic();
        List<String> styleKeys = myFixture.getLookupElementStrings();
        assertNotNull(styleKeys);
        assertTrue(styleKeys.containsAll(List.of("preset", "indentSize", "useTabs", "case", "newlines", "alignment")));

        myFixture.configureByText(".sqlformat",
            "style:\n" +
                "  preset: <caret>");
        myFixture.completeBasic();
        List<String> presets = myFixture.getLookupElementStrings();
        assertNotNull(presets);
        assertTrue(presets.containsAll(List.of("standard", "compact", "aligned")));

        myFixture.configureByText(".sqlformat",
            "style:\n" +
                "  newlines:\n" +
                "    selectColumns: <caret>");
        myFixture.completeBasic();
        List<String> selectColumns = myFixture.getLookupElementStrings();
        assertNotNull(selectColumns);
        assertTrue(selectColumns.containsAll(List.of("always", "never", "auto")));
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
}
