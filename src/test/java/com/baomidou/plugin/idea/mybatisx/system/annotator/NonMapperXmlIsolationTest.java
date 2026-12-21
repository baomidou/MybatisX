package com.baomidou.plugin.idea.mybatisx.system.annotator;

import com.intellij.codeInsight.daemon.impl.HighlightInfo;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiReference;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.junit.Test;

import java.util.List;

public class NonMapperXmlIsolationTest extends LightJavaCodeInsightFixtureTestCase {

    @Test
    public void testAndroidManifestAndGenericXmlDoNotTriggerMybatisErrors() {
        PsiFile manifest = myFixture.configureByText("AndroidManifest.xml",
            "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n" +
                "<manifest package=\"com.example.app\">\n" +
                "    <application>\n" +
                "        <if test=\"invalid expression\"/>\n" +
                "        <foreach collection=\"items\"/>\n" +
                "        <meta-data value=\"#{nonExistentParam}\"/>\n" +
                "    </application>\n" +
                "</manifest>\n");

        List<HighlightInfo> errors = myFixture.doHighlighting(HighlightSeverity.ERROR);
        assertTrue("Non-mapper XML should not produce MyBatisX highlight errors: " + errors, errors.isEmpty());

        int testOffset = manifest.getText().indexOf("invalid");
        PsiElement testEl = manifest.findElementAt(testOffset);
        assertNotNull(testEl);
        PsiReference[] refs = testEl.getParent().getReferences();
        for (PsiReference ref : refs) {
            assertFalse("Non-mapper XML should not attach TestParamReference",
                ref.getClass().getName().contains("mybatisx"));
        }
    }
}
