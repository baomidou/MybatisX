package com.baomidou.plugin.idea.mybatisx.index;

import org.junit.Test;

import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * 覆盖 {@link MybatisMapperXmlScanner} 的各类 XML/Java/Kotlin 扫描边界测试。
 */
public class MybatisMapperXmlScannerTest {

    @Test
    public void testStandardMapperWithComplexTagsCommentsCdataAndGreaterThanInAttr() {
        String xml = "\uFEFF<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
            + "<!-- top comment <mapper namespace=\"wrong\"/> -->\n"
            + "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\">\n"
            + "<mapper namespace=\"com.example.Outer$InnerMapper\">\n"
            + "    <resultMap id=\"BaseResultMap\" type=\"com.example.User\"/>\n"
            + "    <sql id=\"Base_Column_List\">id, name</sql>\n"
            + "    <!-- <select id=\"commentedOut\">SELECT 1</select> -->\n"
            + "    <select id=\"findByAge\" resultType=\"com.example.User\">\n"
            + "        SELECT * FROM t_user\n"
            + "        <where>\n"
            + "            <if test=\"age > 18 and name != null\">\n"
            + "                AND age <![CDATA[ >= ]]> #{age}\n"
            + "                <![CDATA[ <select id=\"fakeInCdata\"/> ]]>\n"
            + "            </if>\n"
            + "        </where>\n"
            + "    </select>\n"
            + "    <insert id=\"insertUser\">\n"
            + "        <selectKey id=\"nestedKey\" keyProperty=\"id\" order=\"AFTER\" resultType=\"long\">\n"
            + "            SELECT LAST_INSERT_ID()\n"
            + "        </selectKey>\n"
            + "        INSERT INTO t_user(name) VALUES(#{name})\n"
            + "    </insert>\n"
            + "    <update id='updateUser'>UPDATE t_user SET name=#{name}</update>\n"
            + "    <delete id=\"deleteById\"/>\n"
            + "</mapper>\n";

        MybatisMapperXmlScanner.ScanResult result = MybatisMapperXmlScanner.scan(xml);
        assertNotNull(result);
        assertEquals("com.example.Outer.InnerMapper", result.getCanonicalNamespace());
        assertEquals(Set.of("findByAge", "insertUser", "updateUser", "deleteById"), result.getStatementIds());
        assertFalse(result.getStatementIds().contains("BaseResultMap"));
        assertFalse(result.getStatementIds().contains("Base_Column_List"));
        assertFalse(result.getStatementIds().contains("commentedOut"));
        assertFalse(result.getStatementIds().contains("fakeInCdata"));
        assertFalse(result.getStatementIds().contains("nestedKey"));

        int mapperOffset = MybatisMapperXmlScanner.findMapperTagOffset(xml);
        assertTrue(mapperOffset > 0);
        assertTrue(xml.substring(mapperOffset).startsWith("mapper"));

        int updateOffset = MybatisMapperXmlScanner.findStatementTagOffset(xml, "updateUser");
        assertTrue(updateOffset > 0);
        assertTrue(xml.substring(updateOffset).startsWith("update id='updateUser'"));

        assertEquals(-1, MybatisMapperXmlScanner.findStatementTagOffset(xml, "nonExistent"));
    }

    @Test
    public void testNoDoctypeAndSelfClosingMapper() {
        String xml = "<mapper namespace=\"demo.EmptyMapper\"/>";
        MybatisMapperXmlScanner.ScanResult result = MybatisMapperXmlScanner.scan(xml);
        assertNotNull(result);
        assertEquals("demo.EmptyMapper", result.getCanonicalNamespace());
        assertTrue(result.getStatementIds().isEmpty());
    }

    @Test
    public void testNonMapperXmlReturnsNullImmediately() {
        assertNull(MybatisMapperXmlScanner.scan("<?xml version=\"1.0\"?><project><modelVersion>4.0.0</modelVersion></project>"));
        assertNull(MybatisMapperXmlScanner.scan("<configuration><mappers/></configuration>"));
        assertNull(MybatisMapperXmlScanner.scan("<mapper><select id=\"a\">SELECT 1</select></mapper>"));
    }

    @Test
    public void testFindJavaAndKotlinTypeAndMethodOffsetsIgnoreCommentsAndStrings() {
        String javaSrc = "package com.demo;\n"
            + "// interface FakeMapper { void selectById(); }\n"
            + "import org.apache.ibatis.annotations.Select;\n"
            + "public interface UserMapper {\n"
            + "    /* void selectById() */\n"
            + "    @Select(\"SELECT selectById() FROM t\")\n"
            + "    User selectById(Long id);\n"
            + "}\n";

        int typeOffset = MybatisMapperXmlScanner.findJavaOrKotlinTypeOffset(javaSrc, "UserMapper");
        assertTrue(typeOffset > 0);
        assertEquals(javaSrc.indexOf("UserMapper {"), typeOffset);

        int methodOffset = MybatisMapperXmlScanner.findJavaOrKotlinMethodOffset(javaSrc, "selectById");
        assertEquals(javaSrc.indexOf("selectById(Long id)"), methodOffset);

        String ktSrc = "package com.demo\n"
            + "interface KotlinUserMapper {\n"
            + "    fun findAll(): List<String>\n"
            + "}\n";
        assertEquals(ktSrc.indexOf("KotlinUserMapper"),
            MybatisMapperXmlScanner.findJavaOrKotlinTypeOffset(ktSrc, "KotlinUserMapper"));
        assertEquals(ktSrc.indexOf("findAll"),
            MybatisMapperXmlScanner.findJavaOrKotlinMethodOffset(ktSrc, "findAll"));
    }
}
