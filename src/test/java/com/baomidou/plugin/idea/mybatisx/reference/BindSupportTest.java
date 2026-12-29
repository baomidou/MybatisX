package com.baomidou.plugin.idea.mybatisx.reference;

import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiReference;
import com.intellij.psi.xml.XmlAttributeValue;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.junit.Test;

import java.util.List;

public class BindSupportTest extends LightJavaCodeInsightFixtureTestCase {

    private void configureMapperBase() {
        myFixture.configureByText("User.java",
            "package com.baomidou.mybatis3.domain;\n" +
                "public class User {\n" +
                "    private String name;\n" +
                "    public String getName() { return name; }\n" +
                "}\n");

        myFixture.configureByText("UserMapper.java",
            "package com.baomidou.mybatis3.mapper;\n" +
                "import com.baomidou.mybatis3.domain.User;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "import java.util.List;\n" +
                "public interface UserMapper {\n" +
                "    List<User> findUser(@Param(\"query\") User query, @Param(\"path\") String path);\n" +
                "}\n");
    }

    @Test
    public void testBindVariableCompletionInIfTest() {
        configureMapperBase();
        myFixture.configureByText("UserMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.baomidou.mybatis3.mapper.UserMapper\">\n" +
                "    <select id=\"findUser\">\n" +
                "        <bind name=\"pattern\" value=\"'%' + query.name + '%'\" />\n" +
                "        <if test=\"pa<caret>\">\n" +
                "        </if>\n" +
                "    </select>\n" +
                "</mapper>");

        myFixture.completeBasic();
        List<String> lookupElementStrings = myFixture.getLookupElementStrings();
        assertNotNull(lookupElementStrings);
        assertContainsElements(lookupElementStrings, "pattern", "path");
    }

    @Test
    public void testBindVariableNotVisibleBeforeDeclaration() {
        configureMapperBase();
        myFixture.configureByText("UserMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.baomidou.mybatis3.mapper.UserMapper\">\n" +
                "    <select id=\"findUser\">\n" +
                "        <if test=\"pat<caret>\">\n" +
                "        </if>\n" +
                "        <bind name=\"pattern\" value=\"'%' + query.name + '%'\" />\n" +
                "    </select>\n" +
                "</mapper>");

        myFixture.completeBasic();
        List<String> lookupElementStrings = myFixture.getLookupElementStrings();
        if (lookupElementStrings != null) {
            assertDoesntContain(lookupElementStrings, "pattern");
        }
    }

    @Test
    public void testBindVariableReferenceInIfTest() {
        configureMapperBase();
        myFixture.configureByText("UserMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.baomidou.mybatis3.mapper.UserMapper\">\n" +
                "    <select id=\"findUser\">\n" +
                "        <bind name=\"pattern\" value=\"'%' + query.name + '%'\" />\n" +
                "        <if test=\"pat<caret>tern != null\">\n" +
                "        </if>\n" +
                "    </select>\n" +
                "</mapper>");

        PsiReference reference = myFixture.getReferenceAtCaretPosition();
        assertNotNull(reference);
        PsiElement resolved = reference.resolve();
        assertInstanceOf(resolved, XmlAttributeValue.class);
        assertEquals("pattern", ((XmlAttributeValue) resolved).getValue());
    }

    @Test
    public void testBindVariableInHashMarkReference() {
        configureMapperBase();
        myFixture.configureByText("UserMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.baomidou.mybatis3.mapper.UserMapper\">\n" +
                "    <select id=\"findUser\"><bind name=\"pattern\" value=\"'%' + query.name + '%'\" />#{pat<caret>tern}</select>\n" +
                "</mapper>");

        PsiReference ref = myFixture.getReferenceAtCaretPosition();
        PsiElement resolved = ref != null ? ref.resolve() : null;
        if (resolved == null) {
            PsiElement element = myFixture.getFile().findElementAt(myFixture.getCaretOffset());
            assertNotNull(element);
            PsiElement[] targets = new HashMarkGotoDeclarationHandler()
                .getGotoDeclarationTargets(element, myFixture.getCaretOffset(), myFixture.getEditor());
            assertNotNull(targets);
            assertEquals(1, targets.length);
            resolved = targets[0];
        }
        assertInstanceOf(resolved, XmlAttributeValue.class);
        assertEquals("pattern", ((XmlAttributeValue) resolved).getValue());
    }

    @Test
    public void testBindVariableInHashMarkCompletion() {
        configureMapperBase();
        myFixture.configureByText("UserMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.baomidou.mybatis3.mapper.UserMapper\">\n" +
                "    <select id=\"findUser\">\n" +
                "        <bind name=\"pattern\" value=\"'%' + query.name + '%'\" />\n" +
                "        <bind name=\"pathVar\" value=\"'%' + path + '%'\" />\n" +
                "        SELECT * FROM user WHERE name LIKE #{pa<caret>}\n" +
                "    </select>\n" +
                "</mapper>");

        myFixture.completeBasic();
        List<String> lookupElementStrings = myFixture.getLookupElementStrings();
        assertNotNull(lookupElementStrings);
        assertContainsElements(lookupElementStrings, "pattern", "pathVar");
    }
}
