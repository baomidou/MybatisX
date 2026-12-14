package com.baomidou.plugin.idea.mybatisx.reference;

import com.baomidou.plugin.idea.mybatisx.dom.model.Mapper;
import com.baomidou.plugin.idea.mybatisx.util.DomUtils;
import com.baomidou.plugin.idea.mybatisx.util.JavaUtils;
import com.baomidou.plugin.idea.mybatisx.util.OgnlUtils;
import com.intellij.openapi.project.DumbModeTask;
import com.intellij.openapi.project.DumbServiceImpl;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiReference;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.xml.XmlAttributeValue;
import com.intellij.testFramework.DumbModeTestUtils;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.junit.Test;

import java.util.Arrays;

public class DumbModeGuardTest extends LightJavaCodeInsightFixtureTestCase {

    @Test
    public void testDumbModeGuardsDoNotThrowIndexNotReadyAndRecoverAfterIndexing() {
        myFixture.configureByText("User.java",
            "package com.baomidou.mybatis3.domain;\n" +
                "public class User {\n" +
                "    private String name;\n" +
                "}\n");

        myFixture.configureByText("UserMapper.java",
            "package com.baomidou.mybatis3.mapper;\n" +
                "import com.baomidou.mybatis3.domain.User;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "import java.util.List;\n" +
                "public interface UserMapper {\n" +
                "    List<User> findUser(@Param(\"user\") User user);\n" +
                "}\n");

        PsiFile xmlFile = myFixture.configureByText("UserMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.baomidou.mybatis3.mapper.UserMapper\">\n" +
                "    <select id=\"findUser\">\n" +
                "        SELECT * FROM user WHERE 1=1\n" +
                "        <if test=\"user.name != null\">\n" +
                "            AND name = #{user.name}\n" +
                "        </if>\n" +
                "    </select>\n" +
                "</mapper>");

        // Capture references before dumb mode (simulating cached PSI references when dumb mode starts)
        XmlAttributeValue testAttrValue = PsiTreeUtil.findChildrenOfType(xmlFile, XmlAttributeValue.class).stream()
            .filter(v -> "user.name != null".equals(v.getValue()))
            .findFirst()
            .orElseThrow();
        PsiReference[] cachedRefs = testAttrValue.getReferences();
        assertTrue("Expected TestParamReference before dumb mode", cachedRefs.length > 0);
        PsiReference userNameRef = Arrays.stream(cachedRefs)
            .filter(r -> "user.name".equals(r.getCanonicalText()))
            .findFirst()
            .orElseThrow();

        // Verify normal resolution in smart mode first
        assertNotNull("Should resolve user.name in smart mode", userNameRef.resolve());

        // Enter dumb mode synchronously and verify all guarded operations degrade safely
        DumbModeTestUtils.runInDumbModeSynchronously(getProject(), () -> {
            assertTrue(DumbServiceImpl.getInstance(getProject()).isDumb());

            assertTrue(JavaUtils.findClazz(getProject(), "com.baomidou.mybatis3.mapper.UserMapper").isEmpty());
            assertTrue(JavaUtils.findClasses(getProject(), "com.baomidou.mybatis3.mapper.UserMapper").isEmpty());
            assertTrue(DomUtils.findDomElements(getProject(), Mapper.class).isEmpty());
            assertTrue(OgnlUtils.findCandidatePsiMethods(testAttrValue).isEmpty());
            assertNull(OgnlUtils.resolveExpression(testAttrValue, "user.name"));

            // Cached reference must report soft=true and resolve()=null in dumb mode without IndexNotReadyException
            assertTrue("Reference should be soft during dumb mode", userNameRef.isSoft());
            assertNull("Reference resolve should return null during dumb mode", userNameRef.resolve());
            assertEquals(0, userNameRef.getVariants().length);

            // New reference lookup during dumb mode returns empty
            assertEquals(0, testAttrValue.getReferences().length);
        });

        // After dumb mode ends, resolution works again
        PsiElement resolvedAfterDumb = userNameRef.resolve();
        assertNotNull("Should resolve user.name after indexing completes", resolvedAfterDumb);
    }
}
