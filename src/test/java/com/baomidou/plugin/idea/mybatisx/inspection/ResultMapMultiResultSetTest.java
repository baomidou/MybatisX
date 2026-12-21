package com.baomidou.plugin.idea.mybatisx.inspection;

import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.junit.Test;

public class ResultMapMultiResultSetTest extends LightJavaCodeInsightFixtureTestCase {

    @Test
    public void testMultipleCommaSeparatedResultMapsDoNotHighlightError() {
        myFixture.enableInspections(new MapperXmlInspection(), new MapperMethodInspection());

        myFixture.configureByText("User.java",
            "package com.example;\n" +
                "public class User { private Long id; }\n");

        myFixture.configureByText("Role.java",
            "package com.example;\n" +
                "public class Role { private Long id; }\n");

        myFixture.configureByText("UserMapper.java",
            "package com.example;\n" +
                "import java.util.List;\n" +
                "public interface UserMapper {\n" +
                "    List<Object> callMultiResult();\n" +
                "    List<Object> callInvalidMultiResult();\n" +
                "}\n");

        myFixture.configureByText("UserMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.example.UserMapper\">\n" +
                "    <resultMap id=\"userMap\" type=\"com.example.User\"/>\n" +
                "    <resultMap id=\"roleMap\" type=\"com.example.Role\"/>\n" +
                "    <select id=\"callMultiResult\" resultMap=\"userMap, roleMap\" resultSets=\"users, roles\">\n" +
                "        CALL proc_user_roles()\n" +
                "    </select>\n" +
                "    <select id=\"callInvalidMultiResult\" resultMap=\"userMap, <error descr=\\\"Cannot resolve resultMap 'missingMap'\\\">missingMap</error>\">\n" +
                "        CALL proc_missing()\n" +
                "    </select>\n" +
                "</mapper>\n");

        myFixture.checkHighlighting(true, false, true);
    }
}
