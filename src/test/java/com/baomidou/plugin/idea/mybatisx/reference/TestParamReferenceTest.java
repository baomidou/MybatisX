package com.baomidou.plugin.idea.mybatisx.reference;

import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.jetbrains.annotations.NotNull;
import org.junit.Test;

public class TestParamReferenceTest extends LightJavaCodeInsightFixtureTestCase {

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return JAVA_17;
    }

    @Test
    public void testCompletion() {
        myFixture.configureByText("User.java",
            "package com.baomidou.mybatis3.domain;\n" +
                "public class User {\n" +
                "    private String name;\n" +
                "    private int age;\n" +
                "    private String address;\n" +
                "    public String getName() { return name; }\n" +
                "    public void setName(String name) { this.name = name; }\n" +
                "}\n");

        myFixture.configureByText("UserMapper.java",
            "package com.baomidou.mybatis3.mapper;\n" +
                "import com.baomidou.mybatis3.domain.User;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "import java.util.List;\n" +
                "public interface UserMapper {\n" +
                "    List<User> findUser(@Param(\"user\") User user, @Param(\"role\") String role);\n" +
                "}\n");

        myFixture.configureByText("UserMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.baomidou.mybatis3.mapper.UserMapper\">\n" +
                "    <select id=\"findUser\">\n" +
                "        <if test=\"u<caret>\">\n" +
                "        </if>\n" +
                "    </select>\n" +
                "</mapper>");

        myFixture.completeBasic();
        java.util.List<String> lookupElementStrings = myFixture.getLookupElementStrings();
        assertNotNull(lookupElementStrings);
        assertContainsElements(lookupElementStrings, "user");
    }

    @Test
    public void testDotCompletion() {
        myFixture.configureByText("User.java",
            "package com.baomidou.mybatis3.domain;\n" +
                "public class User {\n" +
                "    private String name;\n" +
                "    public String getName() { return name; }\n" +
                "    public void setName(String name) { this.name = name; }\n" +
                "}\n");

        myFixture.configureByText("UserMapper.java",
            "package com.baomidou.mybatis3.mapper;\n" +
                "import com.baomidou.mybatis3.domain.User;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "import java.util.List;\n" +
                "public interface UserMapper {\n" +
                "    List<User> findUser(@Param(\"user\") User user);\n" +
                "}\n");

        myFixture.configureByText("UserMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.baomidou.mybatis3.mapper.UserMapper\">\n" +
                "    <select id=\"findUser\">\n" +
                "        <if test=\"user.<caret>\">\n" +
                "        </if>\n" +
                "    </select>\n" +
                "</mapper>");

        myFixture.completeBasic();
        java.util.List<String> lookupElementStrings = myFixture.getLookupElementStrings();
        assertNotNull(lookupElementStrings);
        assertContainsElements(lookupElementStrings, "user.name");
    }

    @Test
    public void testReferenceResolution() {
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

        myFixture.configureByText("UserMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.baomidou.mybatis3.mapper.UserMapper\">\n" +
                "    <select id=\"findUser\">\n" +
                "        <if test=\"us<caret>er != null\">\n" + // Check user
                "        </if>\n" +
                "    </select>\n" +
                "</mapper>");

        com.intellij.psi.PsiElement element = myFixture.getElementAtCaret();
        assertTrue(element instanceof com.intellij.psi.PsiParameter);
        assertEquals("user", ((com.intellij.psi.PsiParameter) element).getName());
    }

    @Test
    public void testMethodCompletionWithParentheses() {
        myFixture.configureByText("User.java",
            "package com.baomidou.mybatis3.domain;\n" +
                "public class User {\n" +
                "    private String name;\n" +
                "    private int age;\n" +
                "    private String address;\n" +
                "    public String getName() { return name; }\n" +
                "    public void setName(String name) { this.name = name; }\n" +
                "}\n");

        myFixture.configureByText("UserMapper.java",
            "package com.baomidou.mybatis3.mapper;\n" +
                "import com.baomidou.mybatis3.domain.User;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "import java.util.List;\n" +
                "public interface UserMapper {\n" +
                "    List<User> findUser(@Param(\"user\") User user);\n" +
                "}\n");

        myFixture.configureByText("UserMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.baomidou.mybatis3.mapper.UserMapper\">\n" +
                "    <select id=\"findUser\">\n" +
                "        <if test=\"user.getNa<caret>me() != null\">\n" +
                "        </if>\n" +
                "    </select>\n" +
                "</mapper>");

        myFixture.completeBasic();
        java.util.List<String> lookupElementStrings = myFixture.getLookupElementStrings();
        assertNotNull(lookupElementStrings);
        // We expect it to FAIL initially if we check for "getName()"
        // Current behavior is likely "getName" without parentheses
        assertContainsElements(lookupElementStrings, "user.getName()");
    }

    @Test
    public void testSqlIncludeReferenceResolution() {
        myFixture.configureByText("QueryDTO.java",
            "package com.baomidou.mybatis3.domain;\n" +
                "import java.util.List;\n" +
                "public class QueryDTO {\n" +
                "    private List<Integer> businessTypes;\n" +
                "    public List<Integer> getBusinessTypes() { return businessTypes; }\n" +
                "}\n");

        myFixture.configureByText("ExampleMapper.java",
            "package com.baomidou.mybatis3.mapper;\n" +
                "import com.baomidou.mybatis3.domain.QueryDTO;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "import java.util.List;\n" +
                "public interface ExampleMapper {\n" +
                "    List<?> selectList(@Param(\"param\") QueryDTO param, @Param(\"param2\") String param2);\n" +
                "}\n");

        myFixture.configureByText("ExampleMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.baomidou.mybatis3.mapper.ExampleMapper\">\n" +
                "    <sql id=\"commonWhere\">\n" +
                "        <if test=\"par<caret>am != null\">\n" +
                "        </if>\n" +
                "    </sql>\n" +
                "    <select id=\"selectList\">\n" +
                "        SELECT * FROM example\n" +
                "        <include refid=\"commonWhere\"/>\n" +
                "    </select>\n" +
                "</mapper>");

        com.intellij.psi.PsiElement element = myFixture.getElementAtCaret();
        assertTrue(element instanceof com.intellij.psi.PsiParameter);
        assertEquals("param", ((com.intellij.psi.PsiParameter) element).getName());
    }

    @Test
    public void testSqlIncludeFieldResolution() {
        myFixture.configureByText("QueryDTO.java",
            "package com.baomidou.mybatis3.domain;\n" +
                "import java.util.List;\n" +
                "public class QueryDTO {\n" +
                "    private List<Integer> businessTypes;\n" +
                "    public List<Integer> getBusinessTypes() { return businessTypes; }\n" +
                "}\n");

        myFixture.configureByText("ExampleMapper.java",
            "package com.baomidou.mybatis3.mapper;\n" +
                "import com.baomidou.mybatis3.domain.QueryDTO;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "import java.util.List;\n" +
                "public interface ExampleMapper {\n" +
                "    List<?> selectList(@Param(\"param\") QueryDTO param, @Param(\"param2\") String param2);\n" +
                "}\n");

        myFixture.configureByText("ExampleMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.baomidou.mybatis3.mapper.ExampleMapper\">\n" +
                "    <sql id=\"commonWhere\">\n" +
                "        <if test=\"param.business<caret>Types != null\">\n" +
                "        </if>\n" +
                "    </sql>\n" +
                "    <select id=\"selectList\">\n" +
                "        SELECT * FROM example\n" +
                "        <include refid=\"commonWhere\"/>\n" +
                "    </select>\n" +
                "</mapper>");

        com.intellij.psi.PsiElement element = myFixture.getElementAtCaret();
        assertNotNull(element);
        assertTrue(element instanceof com.intellij.psi.PsiField || element instanceof com.intellij.psi.PsiMethod);
    }

    @Test
    public void testSqlIncludeCompletion() {
        myFixture.configureByText("QueryDTO.java",
            "package com.baomidou.mybatis3.domain;\n" +
                "import java.util.List;\n" +
                "public class QueryDTO {\n" +
                "    private List<Integer> businessTypes;\n" +
                "    public List<Integer> getBusinessTypes() { return businessTypes; }\n" +
                "}\n");

        myFixture.configureByText("ExampleMapper.java",
            "package com.baomidou.mybatis3.mapper;\n" +
                "import com.baomidou.mybatis3.domain.QueryDTO;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "import java.util.List;\n" +
                "public interface ExampleMapper {\n" +
                "    List<?> selectList(@Param(\"param\") QueryDTO param, @Param(\"param2\") String param2);\n" +
                "}\n");

        myFixture.configureByText("ExampleMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.baomidou.mybatis3.mapper.ExampleMapper\">\n" +
                "    <sql id=\"commonWhere\">\n" +
                "        <if test=\"par<caret>\">\n" +
                "        </if>\n" +
                "    </sql>\n" +
                "    <select id=\"selectList\">\n" +
                "        SELECT * FROM example\n" +
                "        <include refid=\"commonWhere\"/>\n" +
                "    </select>\n" +
                "</mapper>");

        myFixture.completeBasic();
        java.util.List<String> lookupElementStrings = myFixture.getLookupElementStrings();
        assertNotNull(lookupElementStrings);
        assertContainsElements(lookupElementStrings, "param");
    }

    @Test
    public void testStringLiteralIgnoredInTest() {
        myFixture.configureByText("UserMapper.java",
            "package com.baomidou.mybatis3.mapper;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "import java.util.List;\n" +
                "public interface UserMapper {\n" +
                "    List<String> findUser(@Param(\"workshopNo\") String workshopNo);\n" +
                "}\n");

        myFixture.configureByText("UserMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.baomidou.mybatis3.mapper.UserMapper\">\n" +
                "    <select id=\"findUser\">\n" +
                "        <if test='workshopNo != \"FULL\"'>\n" +
                "        </if>\n" +
                "    </select>\n" +
                "</mapper>");

        com.intellij.psi.xml.XmlFile xmlFile = (com.intellij.psi.xml.XmlFile) myFixture.getFile();
        com.intellij.psi.xml.XmlTag rootTag = xmlFile.getRootTag();
        assertNotNull(rootTag);
        com.intellij.psi.xml.XmlTag selectTag = rootTag.findSubTags("select")[0];
        com.intellij.psi.xml.XmlTag ifTag = selectTag.findSubTags("if")[0];
        com.intellij.psi.xml.XmlAttribute testAttr = ifTag.getAttribute("test");
        assertNotNull(testAttr);
        com.intellij.psi.xml.XmlAttributeValue valueElement = testAttr.getValueElement();
        assertNotNull(valueElement);
        com.intellij.psi.PsiReference[] references = valueElement.getReferences();
        assertEquals(1, references.length);
        assertEquals("workshopNo", references[0].getCanonicalText());
    }

    @Test
    public void testForeachSameNameCollectionAndItemNoStackOverflow() {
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
                "    List<User> findByList(@Param(\"list\") List<User> list);\n" +
                "}\n");

        myFixture.configureByText("UserMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.baomidou.mybatis3.mapper.UserMapper\">\n" +
                "    <select id=\"findByList\">\n" +
                "        SELECT * FROM user WHERE id IN\n" +
                "        <foreach collection=\"li<caret>st\" item=\"list\" open=\"(\" separator=\",\" close=\")\">\n" +
                "            <if test=\"list.name != null\">#{list.name}</if>\n" +
                "        </foreach>\n" +
                "    </select>\n" +
                "</mapper>");

        com.intellij.psi.PsiElement collectionTarget = myFixture.getElementAtCaret();
        assertTrue("collection should resolve to mapper parameter", collectionTarget instanceof com.intellij.psi.PsiParameter);
        assertEquals("list", ((com.intellij.psi.PsiParameter) collectionTarget).getName());

        com.intellij.psi.xml.XmlFile xmlFile = (com.intellij.psi.xml.XmlFile) myFixture.getFile();
        com.intellij.psi.xml.XmlTag foreachTag = xmlFile.getRootTag().findSubTags("select")[0].findSubTags("foreach")[0];
        com.intellij.psi.xml.XmlAttributeValue itemValue = foreachTag.getAttribute("item").getValueElement();
        assertNotNull(itemValue);
        com.intellij.psi.PsiType itemType = com.baomidou.plugin.idea.mybatisx.util.OgnlUtils.getType(itemValue);
        assertNotNull(itemType);
        assertEquals("com.baomidou.mybatis3.domain.User", itemType.getCanonicalText());

        com.intellij.psi.xml.XmlAttributeValue ifTestValue = foreachTag.findSubTags("if")[0].getAttribute("test").getValueElement();
        assertNotNull(ifTestValue);
        com.intellij.psi.PsiElement fieldTarget = com.baomidou.plugin.idea.mybatisx.util.OgnlUtils.resolveExpression(ifTestValue, "list.name");
        assertTrue("body list.name should resolve to User.name field", fieldTarget instanceof com.intellij.psi.PsiField);
        assertEquals("name", ((com.intellij.psi.PsiField) fieldTarget).getName());
    }

    @Test
    public void testForeachSameNameCollectionAndIndexNoStackOverflow() {
        myFixture.configureByText("UserMapper.java",
            "package com.baomidou.mybatis3.mapper;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "import java.util.Map;\n" +
                "public interface UserMapper {\n" +
                "    void findByMap(@Param(\"map\") Map<String, Integer> map);\n" +
                "}\n");

        myFixture.configureByText("UserMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.baomidou.mybatis3.mapper.UserMapper\">\n" +
                "    <select id=\"findByMap\">\n" +
                "        <foreach collection=\"ma<caret>p\" index=\"map\" item=\"val\">\n" +
                "            <if test=\"map != null\">#{val}</if>\n" +
                "        </foreach>\n" +
                "    </select>\n" +
                "</mapper>");

        com.intellij.psi.PsiElement collectionTarget = myFixture.getElementAtCaret();
        assertTrue("collection should resolve to mapper parameter", collectionTarget instanceof com.intellij.psi.PsiParameter);
        assertEquals("map", ((com.intellij.psi.PsiParameter) collectionTarget).getName());

        com.intellij.psi.xml.XmlFile xmlFile = (com.intellij.psi.xml.XmlFile) myFixture.getFile();
        com.intellij.psi.xml.XmlTag foreachTag = xmlFile.getRootTag().findSubTags("select")[0].findSubTags("foreach")[0];
        com.intellij.psi.xml.XmlAttributeValue indexValue = foreachTag.getAttribute("index").getValueElement();
        assertNotNull(indexValue);
        com.intellij.psi.PsiType indexType = com.baomidou.plugin.idea.mybatisx.util.OgnlUtils.getType(indexValue);
        assertNotNull(indexType);
        assertEquals("java.lang.String", indexType.getCanonicalText());
    }

    @Test
    public void testNestedForeachShadowedItemNoStackOverflow() {
        myFixture.configureByText("User.java",
            "package com.baomidou.mybatis3.domain;\n" +
                "public class User {\n" +
                "    private String name;\n" +
                "    public String getName() { return name; }\n" +
                "}\n");

        myFixture.configureByText("Group.java",
            "package com.baomidou.mybatis3.domain;\n" +
                "import com.baomidou.mybatis3.domain.User;\n" +
                "import java.util.List;\n" +
                "public class Group {\n" +
                "    private List<User> users;\n" +
                "    public List<User> getUsers() { return users; }\n" +
                "}\n");

        myFixture.configureByText("GroupMapper.java",
            "package com.baomidou.mybatis3.mapper;\n" +
                "import com.baomidou.mybatis3.domain.Group;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "import java.util.List;\n" +
                "public interface GroupMapper {\n" +
                "    void findByGroups(@Param(\"groups\") List<Group> groups);\n" +
                "}\n");

        myFixture.configureByText("GroupMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.baomidou.mybatis3.mapper.GroupMapper\">\n" +
                "    <select id=\"findByGroups\">\n" +
                "        <foreach collection=\"groups\" item=\"item\">\n" +
                "            <foreach collection=\"item.us<caret>ers\" item=\"item\">\n" +
                "                <if test=\"item.name != null\">#{item.name}</if>\n" +
                "            </foreach>\n" +
                "        </foreach>\n" +
                "    </select>\n" +
                "</mapper>");

        com.intellij.psi.PsiElement collectionTarget = myFixture.getElementAtCaret();
        assertTrue("inner collection item.users should resolve to Group.users", collectionTarget instanceof com.intellij.psi.PsiField);
        assertEquals("users", ((com.intellij.psi.PsiField) collectionTarget).getName());

        com.intellij.psi.xml.XmlFile xmlFile = (com.intellij.psi.xml.XmlFile) myFixture.getFile();
        com.intellij.psi.xml.XmlTag innerForeach = xmlFile.getRootTag().findSubTags("select")[0]
            .findSubTags("foreach")[0].findSubTags("foreach")[0];
        com.intellij.psi.xml.XmlAttributeValue ifTestValue = innerForeach.findSubTags("if")[0].getAttribute("test").getValueElement();
        assertNotNull(ifTestValue);
        com.intellij.psi.PsiElement fieldTarget = com.baomidou.plugin.idea.mybatisx.util.OgnlUtils.resolveExpression(ifTestValue, "item.name");
        assertTrue("inner body item.name should resolve to User.name", fieldTarget instanceof com.intellij.psi.PsiField);
        assertEquals("name", ((com.intellij.psi.PsiField) fieldTarget).getName());
    }

    @Test
    public void testUnboundForeachSameNameCollectionAndItemNoStackOverflow() {
        myFixture.configureByText("EmptyMapper.java",
            "package com.baomidou.mybatis3.mapper;\n" +
                "public interface EmptyMapper {\n" +
                "}\n");

        myFixture.configureByText("EmptyMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.baomidou.mybatis3.mapper.EmptyMapper\">\n" +
                "    <select id=\"unknown\">\n" +
                "        <foreach collection=\"items\" item=\"items\">\n" +
                "            <if test=\"items != null\">#{items}</if>\n" +
                "        </foreach>\n" +
                "    </select>\n" +
                "</mapper>");

        com.intellij.psi.xml.XmlFile xmlFile = (com.intellij.psi.xml.XmlFile) myFixture.getFile();
        com.intellij.psi.xml.XmlTag foreachTag = xmlFile.getRootTag().findSubTags("select")[0].findSubTags("foreach")[0];
        com.intellij.psi.xml.XmlAttributeValue collectionValue = foreachTag.getAttribute("collection").getValueElement();
        com.intellij.psi.xml.XmlAttributeValue itemValue = foreachTag.getAttribute("item").getValueElement();
        assertNotNull(collectionValue);
        assertNotNull(itemValue);

        assertNull(com.baomidou.plugin.idea.mybatisx.util.OgnlUtils.resolveExpression(collectionValue, "items"));
        assertNull(com.baomidou.plugin.idea.mybatisx.util.OgnlUtils.getType(itemValue));
    }
}
