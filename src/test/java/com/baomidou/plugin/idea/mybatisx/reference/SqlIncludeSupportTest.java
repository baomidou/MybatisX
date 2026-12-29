package com.baomidou.plugin.idea.mybatisx.reference;

import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiReference;
import com.intellij.psi.xml.XmlAttributeValue;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.jetbrains.annotations.NotNull;
import org.junit.Test;

import java.util.List;

public class SqlIncludeSupportTest extends LightJavaCodeInsightFixtureTestCase {

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return JAVA_17;
    }

    private void configureMapperBase() {
        myFixture.addClass(
            "package org.apache.ibatis.annotations;\n" +
                "public @interface Param { String value(); }\n");

        myFixture.addClass(
            "package com.example;\n" +
                "public class User {\n" +
                "    private String name;\n" +
                "    public String getName() { return name; }\n" +
                "}\n");

        myFixture.addClass(
            "package com.example;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "import java.util.List;\n" +
                "public interface UserMapper {\n" +
                "    List<User> findUser(@Param(\"user\") User user);\n" +
                "}\n");
    }

    @Test
    public void testHashMarkCompletionInsideSqlTag() {
        configureMapperBase();
        myFixture.configureByText("UserMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.example.UserMapper\">\n" +
                "    <sql id=\"fromSql\">\n" +
                "        FROM user WHERE name = #{user.<caret>}\n" +
                "    </sql>\n" +
                "    <select id=\"findUser\">\n" +
                "        SELECT name <include refid=\"fromSql\"/>\n" +
                "    </select>\n" +
                "</mapper>");

        myFixture.completeBasic();
        List<String> lookupStrings = myFixture.getLookupElementStrings();
        assertNotNull(lookupStrings);
        assertContainsElements(lookupStrings, "name");
    }

    @Test
    public void testBindInsideIncludedSqlVisibleInSelect() {
        configureMapperBase();
        myFixture.configureByText("UserMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.example.UserMapper\">\n" +
                "    <sql id=\"bindSql\">\n" +
                "        <bind name=\"namePattern\" value=\"'%' + user.name + '%'\"/>\n" +
                "    </sql>\n" +
                "    <select id=\"findUser\">\n" +
                "        <include refid=\"bindSql\"/>\n" +
                "        SELECT name FROM user WHERE name LIKE #{name<caret>Pattern}\n" +
                "    </select>\n" +
                "</mapper>");

        PsiReference ref = myFixture.getReferenceAtCaretPosition();
        assertNotNull(ref);
        PsiElement resolved = ref.resolve();
        assertInstanceOf(resolved, XmlAttributeValue.class);
        assertEquals("namePattern", ((XmlAttributeValue) resolved).getValue());
    }

    @Test
    public void testHashMarkReferenceInsideSqlTagResolvesToField() {
        configureMapperBase();
        myFixture.configureByText("UserMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.example.UserMapper\">\n" +
                "    <sql id=\"fromSql\">\n" +
                "        FROM user WHERE name = #{user.na<caret>me}\n" +
                "    </sql>\n" +
                "    <select id=\"findUser\">\n" +
                "        SELECT name <include refid=\"fromSql\"/>\n" +
                "    </select>\n" +
                "</mapper>");

        PsiReference ref = myFixture.getReferenceAtCaretPosition();
        assertNotNull(ref);
        PsiElement resolved = ref.resolve();
        assertInstanceOf(resolved, PsiField.class);
        assertEquals("name", ((PsiField) resolved).getName());
    }
}
