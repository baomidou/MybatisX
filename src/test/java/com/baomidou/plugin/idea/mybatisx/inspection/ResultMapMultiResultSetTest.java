package com.baomidou.plugin.idea.mybatisx.inspection;

import com.intellij.codeInsight.daemon.impl.HighlightInfo;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiReference;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.jetbrains.annotations.NotNull;
import org.junit.Test;

import java.util.List;

public class ResultMapMultiResultSetTest extends LightJavaCodeInsightFixtureTestCase {

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return JAVA_17;
    }

    @Test
    public void testMultipleCommaSeparatedResultMapsDoNotHighlightError() {
        myFixture.enableInspections(new MapperXmlInspection(), new MapperMethodInspection());

        myFixture.addClass(
            "package com.example;\n" +
                "public class User { private Long id; }\n");

        myFixture.addClass(
            "package com.example;\n" +
                "public class Role { private Long id; }\n");

        myFixture.addClass(
            "package com.example;\n" +
                "import java.util.List;\n" +
                "public interface UserMapper {\n" +
                "    List<Object> callMultiResult();\n" +
                "    List<Object> callInvalidMultiResult();\n" +
                "}\n");

        PsiFile xmlFile = myFixture.configureByText("UserMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.example.UserMapper\">\n" +
                "    <resultMap id=\"userMap\" type=\"com.example.User\"/>\n" +
                "    <resultMap id=\"roleMap\" type=\"com.example.Role\"/>\n" +
                "    <select id=\"callMultiResult\" resultMap=\"userMap, roleMap\" resultSets=\"users, roles\">\n" +
                "        CALL proc_user_roles()\n" +
                "    </select>\n" +
                "    <select id=\"callInvalidMultiResult\" resultMap=\"userMap, missingMap\">\n" +
                "        CALL proc_missing()\n" +
                "    </select>\n" +
                "</mapper>\n");

        String text = xmlFile.getText();
        PsiReference userRef = xmlFile.findReferenceAt(text.indexOf("userMap, roleMap") + 1);
        assertNotNull("Expected reference for first resultMap 'userMap'", userRef);
        assertNotNull("Expected 'userMap' to resolve", userRef.resolve());

        PsiReference roleRef = xmlFile.findReferenceAt(text.indexOf("roleMap\" resultSets") + 1);
        assertNotNull("Expected reference for second resultMap 'roleMap'", roleRef);
        assertNotNull("Expected 'roleMap' to resolve", roleRef.resolve());

        PsiReference missingRef = xmlFile.findReferenceAt(text.indexOf("missingMap") + 1);
        assertNotNull("Expected reference for 'missingMap'", missingRef);
        assertNull("Expected 'missingMap' to remain unresolved", missingRef.resolve());

        List<HighlightInfo> resultMapErrors = myFixture.doHighlighting(HighlightSeverity.ERROR).stream()
            .filter(info -> info.getDescription() != null
                && !info.getDescription().contains("URI is not registered"))
            .toList();
        assertTrue("Valid comma-separated resultMap 'userMap, roleMap' must not report error: " + resultMapErrors,
            resultMapErrors.stream().noneMatch(e -> text.substring(e.getStartOffset(), e.getEndOffset()).contains("roleMap")));
        assertTrue("Invalid 'missingMap' must be highlighted as error: " + resultMapErrors,
            resultMapErrors.stream().anyMatch(e ->
                (e.getDescription() != null && e.getDescription().contains("missingMap"))
                    || text.substring(e.getStartOffset(), e.getEndOffset()).contains("missingMap")));
    }
}
