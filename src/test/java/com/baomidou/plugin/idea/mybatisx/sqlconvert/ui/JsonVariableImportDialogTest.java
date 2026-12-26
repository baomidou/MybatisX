package com.baomidou.plugin.idea.mybatisx.sqlconvert.ui;

import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer;
import com.intellij.codeInsight.daemon.impl.HighlightInfo;
import com.intellij.lang.Language;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.openapi.application.PathManager;
import com.intellij.openapi.editor.ex.EditorEx;
import com.intellij.openapi.editor.ex.EditorMarkupModel;
import com.intellij.openapi.vfs.newvfs.impl.VfsRootAccess;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiFile;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import com.intellij.ui.LanguageTextField;

import java.util.List;

/**
 * Platform tests verifying {@link JsonVariableImportDialog} uses IntelliJ's native
 * {@link LanguageTextField} with native JSON PSI, semantic property-key highlighting,
 * and native syntax diagnostics.
 */
public class JsonVariableImportDialogTest extends LightJavaCodeInsightFixtureTestCase {

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        VfsRootAccess.allowRootAccess(getTestRootDisposable(), PathManager.getPluginsPath());
    }

    public void testNativeLanguageTextFieldSupportsDaemonHighlighting() {
        Language jsonLanguage = JsonVariableImportDialog.resolveJsonLanguage();
        assertEquals("JSON", jsonLanguage.getID());

        String sample = "{\n  \"skuCode\": \"skuCode_1\"\n}";
        LanguageTextField field = JsonVariableImportDialog.createJsonEditorField(getProject(), sample);
        assertNotNull(field);
        assertEquals(sample, field.getText());

        PsiFile psiFile = PsiDocumentManager.getInstance(getProject()).getPsiFile(field.getDocument());
        assertNotNull("LanguageTextField document must back a PSI file", psiFile);
        assertEquals("JSON", psiFile.getLanguage().getID());
        assertTrue("PSI file must be physical for DaemonCodeAnalyzer", psiFile.isPhysical());
        assertTrue(
            "DaemonCodeAnalyzer must treat the JSON import PSI file as highlightable",
            DaemonCodeAnalyzer.getInstance(getProject()).isHighlightingAvailable(psiFile)
        );
    }

    public void testConfigureJsonEditorEnablesLineNumbersAndErrorStripe() {
        myFixture.configureByText("variables.json", "{\n  \"rfidCode\": \"rfidCode_1\"\n}");
        EditorEx editor = (EditorEx) myFixture.getEditor();
        JsonVariableImportDialog.configureJsonEditor(editor);

        assertTrue(editor.getSettings().isLineNumbersShown());
        assertTrue(editor.getSettings().isIndentGuidesShown());
        assertTrue(editor.getSettings().isCaretRowShown());
        assertTrue(((EditorMarkupModel) editor.getMarkupModel()).isErrorStripeVisible());
    }

    public void testNativeJsonSemanticPropertyKeyHighlightingAndSyntaxErrors() {
        myFixture.configureByText(
            "variables.json",
            """
            {
              "rfidCode": "rfidCode_1",
              "skuCode": "skuCode_1"
            }
            """
        );
        List<HighlightInfo> validHighlights = myFixture.doHighlighting();
        boolean hasPropertyKeyAttr = validHighlights.stream()
            .anyMatch(info -> info.forcedTextAttributesKey != null
                && "JSON.PROPERTY_KEY".equals(info.forcedTextAttributesKey.getExternalName()));
        assertTrue("Native JsonLiteralAnnotator should highlight JSON property keys", hasPropertyKeyAttr);

        myFixture.configureByText(
            "broken.json",
            """
            {
              "rfidCode": "rfidCode_1"
              "skuCode": "skuCode_1"
            }
            """
        );
        List<HighlightInfo> errorHighlights = myFixture.doHighlighting(HighlightSeverity.ERROR);
        assertFalse("Native JSON parser should report syntax errors on missing comma", errorHighlights.isEmpty());
    }
}
