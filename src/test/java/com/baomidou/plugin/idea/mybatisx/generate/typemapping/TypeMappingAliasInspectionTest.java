package com.baomidou.plugin.idea.mybatisx.generate.typemapping;

import com.intellij.codeInsight.daemon.impl.HighlightInfo;
import com.intellij.codeInsight.intention.IntentionAction;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.openapi.application.PathManager;
import com.intellij.openapi.vfs.newvfs.impl.VfsRootAccess;
import com.intellij.psi.PsiFile;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;

import java.util.List;

public class TypeMappingAliasInspectionTest extends BasePlatformTestCase {

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        String jarPath = PathManager.getJarPathForClass(TypeMappingAliasInspection.class);
        if (jarPath != null) {
            VfsRootAccess.allowRootAccess(getTestRootDisposable(), jarPath);
        }
        myFixture.enableInspections(TypeMappingAliasInspection.class);
    }

    public void testValidAliasesHaveNoWarnings() {
        configureJson("type-mapping/mysql.json",
            """
            {
              "name": "MySQL",
              "aliases": {
                "integer": "int",
                "int4": "integer"
              },
              "rules": [
                { "type": "int", "java": "Integer", "jdbcType": "INTEGER" }
              ]
            }
            """
        );
        List<HighlightInfo> warnings = warningHighlights();
        assertEmpty(warnings);
    }

    public void testReportsUnresolvedDisabledSelfAndCyclicAliases() {
        configureJson("type-mapping/custom.json",
            """
            {
              "name": "Custom",
              "aliases": {
                "good": "varchar",
                "dangling": "missing_type",
                "disabledTarget": "tinyint",
                "self": "self",
                "cycleA": "cycleB",
                "cycleB": "cycleA"
              },
              "rules": [
                { "type": "varchar", "java": "String", "jdbcType": "VARCHAR" },
                { "type": "tinyint", "enabled": false, "java": "Integer", "jdbcType": "TINYINT" }
              ]
            }
            """
        );
        List<HighlightInfo> warnings = warningHighlights();
        assertSize(5, warnings);
    }

    public void testQuickFixRemovesInvalidAlias() {
        configureJson("type-mapping/custom.json",
            """
            {
              "name": "Custom",
              "aliases": {
                "good": "varchar",
                "<caret>dangling": "missing_type"
              },
              "rules": [
                { "type": "varchar", "java": "String", "jdbcType": "VARCHAR" }
              ]
            }
            """
        );
        List<HighlightInfo> warnings = warningHighlights();
        assertSize(1, warnings);

        IntentionAction fix = myFixture.findSingleIntention(
            com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle.message("typeMapping.inspection.alias.removeFix")
        );
        myFixture.launchAction(fix);

        String updated = myFixture.getFile().getText();
        assertFalse(updated.contains("dangling"));
        assertTrue(updated.contains("good"));
        assertEmpty(warningHighlights());
    }

    public void testIgnoresJsonOutsideTypeMappingDirectory() {
        configureJson("other/custom.json",
            """
            {
              "aliases": {
                "dangling": "missing_type"
              },
              "rules": []
            }
            """
        );
        assertEmpty(warningHighlights());
    }

    private void configureJson(String relativePath, String content) {
        PsiFile file = myFixture.addFileToProject(relativePath, content);
        myFixture.configureFromExistingVirtualFile(file.getVirtualFile());
    }

    private List<HighlightInfo> warningHighlights() {
        return myFixture.doHighlighting().stream()
            .filter(info -> info.getSeverity() == HighlightSeverity.WARNING
                && info.getDescription() != null
                && (info.getDescription().contains("rules")
                    || info.getDescription().contains("Self-referencing")
                    || info.getDescription().contains("自引用")
                    || info.getDescription().contains("cycle")
                    || info.getDescription().contains("循环")))
            .toList();
    }
}
