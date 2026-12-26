package com.baomidou.plugin.idea.mybatisx.inspection;

import com.intellij.codeInsight.daemon.impl.HighlightInfo;
import com.intellij.codeInsight.intention.IntentionAction;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.psi.PsiFile;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.jetbrains.annotations.NotNull;

import java.util.List;

public class MapperXmlOgnlSingleCharInspectionTest extends LightJavaCodeInsightFixtureTestCase {

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return JAVA_17;
    }

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        myFixture.enableInspections(MapperXmlOgnlSingleCharInspection.class);
        myFixture.addClass(
            """
            package org.apache.ibatis.annotations;
            import java.lang.annotation.*;
            @Retention(RetentionPolicy.RUNTIME)
            @Target(ElementType.PARAMETER)
            public @interface Param { String value(); }
            """
        );
        myFixture.addClass(
            """
            package org.apache.ibatis.annotations;
            public @interface Select { String[] value(); }
            """
        );
    }

    public void testReportsErrorOnNonDigitSingleCharAndFixesWithToStringWithoutBrokenRef() {
        myFixture.addClass(
            """
            package com.example;
            import org.apache.ibatis.annotations.Param;
            public interface StockMapper {
                int countBySku(@Param("skuCode") String skuCode);
            }
            """
        );
        PsiFile xml = myFixture.addFileToProject("mapper/StockMapper.xml",
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <mapper namespace="com.example.StockMapper">
                <select id="countBySku" resultType="int">
                    SELECT COUNT(1) FROM ftw_sku
                    <where>
                        <if test="skuCode != null and skuCode <caret>!= 'a'">
                            AND sku_code = #{skuCode}
                        </if>
                    </where>
                </select>
            </mapper>
            """
        );
        myFixture.configureFromExistingVirtualFile(xml.getVirtualFile());

        List<HighlightInfo> errors = findOgnlCharErrors();
        assertSize(1, errors);
        assertTrue("Expected NumberFormatException guidance in message: " + errors.get(0).getDescription(),
            errors.get(0).getDescription().contains("NumberFormatException"));

        List<IntentionAction> fixes = myFixture.getAvailableIntentions().stream()
            .filter(a -> a.getText().contains("'a'.toString()") || a.getText().contains("\"a\"") || a.getText().contains("&quot;a&quot;"))
            .toList();
        assertTrue("Expected .toString(), outer-single-quote, and &quot; fixes, got: " + fixes, fixes.size() >= 3);
        assertTrue("Expected .toString() fix prioritized first, got: " + fixes.get(0).getText(),
            fixes.get(0).getText().contains("'a'.toString()"));

        myFixture.launchAction(fixes.get(0));
        assertTrue(myFixture.getFile().getText().contains("skuCode != 'a'.toString()"));
        assertEmpty(findOgnlCharErrors());
        // Ensure TestParamReferenceContributor does not flag .toString() as unresolved error
        List<HighlightInfo> allErrors = myFixture.doHighlighting().stream()
            .filter(info -> info.getSeverity() == HighlightSeverity.ERROR)
            .toList();
        assertEmpty("Expected zero errors after applying .toString() fix, got: " + allErrors, allErrors);
    }

    public void testReportsDigitCharAsciiCodeAndOuterSingleQuoteFix() {
        myFixture.addClass(
            """
            package com.example;
            import org.apache.ibatis.annotations.Param;
            public interface StockMapper {
                int countBySku(@Param("skuCode") String skuCode);
            }
            """
        );
        PsiFile xml = myFixture.addFileToProject("mapper/StockMapper.xml",
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE mapper PUBLIC "-//mybatis.org//DTD Mapper 3.0//EN" "http://mybatis.org/dtd/mybatis-3-mapper.dtd">
            <mapper namespace="com.example.StockMapper">
                <select id="countBySku" resultType="int">
                    SELECT COUNT(1) FROM ftw_sku
                    <where>
                        <if test="skuCode != null and skuCode != '' and skuCode <caret>== '1'">
                            AND sku_code = #{skuCode}
                        </if>
                    </where>
                </select>
            </mapper>
            """
        );
        myFixture.configureFromExistingVirtualFile(xml.getVirtualFile());

        List<HighlightInfo> errors = findOgnlCharErrors();
        assertSize(1, errors);
        assertTrue("Expected ASCII code 49 mentioned in message: " + errors.get(0).getDescription(),
            errors.get(0).getDescription().contains("49"));

        IntentionAction outerSingleQuoteFix = myFixture.getAvailableIntentions().stream()
            .filter(a -> a.getText().contains("\"1\""))
            .findFirst()
            .orElse(null);
        assertNotNull("Expected outer single-quote swap quick-fix", outerSingleQuoteFix);

        myFixture.launchAction(outerSingleQuoteFix);
        assertTrue("Expected test='skuCode != null and skuCode != \"\" and skuCode == \"1\"', got:\n" + myFixture.getFile().getText(),
            myFixture.getFile().getText().contains("test='skuCode != null and skuCode != \"\" and skuCode == \"1\"'"));
        assertEmpty(findOgnlCharErrors());
    }

    public void testReportsEqualsCallAndFixesWithQuotEntity() {
        myFixture.addClass(
            """
            package com.example;
            import org.apache.ibatis.annotations.Param;
            public interface StockMapper {
                int countBySku(@Param("skuCode") String skuCode);
            }
            """
        );
        PsiFile xml = myFixture.addFileToProject("mapper/StockMapper.xml",
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE mapper PUBLIC "-//mybatis.org//DTD Mapper 3.0//EN" "http://mybatis.org/dtd/mybatis-3-mapper.dtd">
            <mapper namespace="com.example.StockMapper">
                <select id="countBySku" resultType="int">
                    SELECT COUNT(1) FROM ftw_sku
                    <where>
                        <if test="skuCode != null and skuCode.<caret>equals('a')">
                            AND sku_code = #{skuCode}
                        </if>
                    </where>
                </select>
            </mapper>
            """
        );
        myFixture.configureFromExistingVirtualFile(xml.getVirtualFile());

        List<HighlightInfo> errors = findOgnlCharErrors();
        assertSize(1, errors);
        assertTrue("Expected equals() false warning in message: " + errors.get(0).getDescription(),
            errors.get(0).getDescription().contains("equals"));

        IntentionAction quotFix = myFixture.getAvailableIntentions().stream()
            .filter(a -> a.getText().contains("&quot;a&quot;"))
            .findFirst()
            .orElse(null);
        assertNotNull("Expected &quot;a&quot; quick-fix", quotFix);

        myFixture.launchAction(quotFix);
        assertTrue(myFixture.getFile().getText().contains("skuCode.equals(&quot;a&quot;)"));
        assertEmpty(findOgnlCharErrors());
    }

    public void testPrioritizesNumericFixForIntegerParameter() {
        myFixture.addClass(
            """
            package com.example;
            import org.apache.ibatis.annotations.Param;
            public interface OrderMapper {
                int countByStatus(@Param("status") Integer status);
            }
            """
        );
        PsiFile xml = myFixture.addFileToProject("mapper/OrderMapper.xml",
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE mapper PUBLIC "-//mybatis.org//DTD Mapper 3.0//EN" "http://mybatis.org/dtd/mybatis-3-mapper.dtd">
            <mapper namespace="com.example.OrderMapper">
                <select id="countByStatus" resultType="int">
                    SELECT COUNT(1) FROM orders
                    <where>
                        <if test="status <caret>== '1'">
                            AND status = #{status}
                        </if>
                    </where>
                </select>
            </mapper>
            """
        );
        myFixture.configureFromExistingVirtualFile(xml.getVirtualFile());

        List<HighlightInfo> errors = findOgnlCharErrors();
        assertSize(1, errors);

        List<IntentionAction> fixes = myFixture.getAvailableIntentions().stream()
            .filter(a -> a.getText().contains(" 1") || a.getText().contains("'1'.toString()"))
            .toList();
        assertFalse(fixes.isEmpty());
        assertTrue("Expected numeric literal fix prioritized first for Integer operand, got: " + fixes.get(0).getText(),
            fixes.get(0).getText().contains("1") && !fixes.get(0).getText().contains("toString"));

        myFixture.launchAction(fixes.get(0));
        assertTrue(myFixture.getFile().getText().contains("test=\"status == 1\""));
        assertEmpty(findOgnlCharErrors());
    }

    public void testSkipsMultiCharEmptyDoubleQuotedAndActualCharParameters() {
        myFixture.addClass(
            """
            package com.example;
            import org.apache.ibatis.annotations.Param;
            public interface StockMapper {
                int count(@Param("skuCode") String skuCode, @Param("flag") char flag, @Param("boxed") Character boxed);
            }
            """
        );
        PsiFile xml = myFixture.addFileToProject("mapper/StockMapper.xml",
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE mapper PUBLIC "-//mybatis.org//DTD Mapper 3.0//EN" "http://mybatis.org/dtd/mybatis-3-mapper.dtd">
            <mapper namespace="com.example.StockMapper">
                <select id="count" resultType="int">
                    SELECT COUNT(1) FROM ftw_sku
                    <where>
                        <if test="skuCode != null and skuCode != '' and skuCode != 'saz'">
                            AND sku_code = #{skuCode}
                        </if>
                        <if test='skuCode != null and skuCode == "1"'>
                            AND sku_code = #{skuCode}
                        </if>
                        <if test="skuCode != null and skuCode == 'a'.toString()">
                            AND sku_code = #{skuCode}
                        </if>
                        <if test="skuCode != null and skuCode.equals(&quot;a&quot;)">
                            AND sku_code = #{skuCode}
                        </if>
                        <if test="flag == 'Y' and boxed != 'N'">
                            AND 1 = 1
                        </if>
                        <if test="skuCode != null and skuCode.charAt(0) == 'A'">
                            AND 1 = 1
                        </if>
                    </where>
                </select>
            </mapper>
            """
        );
        myFixture.configureFromExistingVirtualFile(xml.getVirtualFile());
        assertEmpty(findOgnlCharErrors());
    }

    public void testReportsErrorInWhenTagAndScriptAnnotation() {
        myFixture.configureByText("ScriptMapper.java",
            "package com.example;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "import org.apache.ibatis.annotations.Select;\n" +
                "public interface ScriptMapper {\n" +
                "    @Select(\"\"\"\n" +
                "        <script>\n" +
                "        SELECT 1 FROM dual\n" +
                "        <where>\n" +
                "            <choose>\n" +
                "                <when test=\"skuCode != null and skuCode == '1'\">\n" +
                "                    AND 1 = 1\n" +
                "                </when>\n" +
                "            </choose>\n" +
                "        </where>\n" +
                "        </script>\n" +
                "        \"\"\")\n" +
                "    int selectByScript(@Param(\"skuCode\") String skuCode);\n" +
                "}\n"
        );

        List<HighlightInfo> allHighlights = myFixture.doHighlighting();
        List<HighlightInfo> errors = allHighlights.stream()
            .filter(info -> info.getSeverity() == HighlightSeverity.ERROR
                && info.getDescription() != null
                && info.getDescription().contains("OGNL"))
            .toList();
        assertEquals("Expected 1 OGNL error, all highlights: " + allHighlights, 1, errors.size());
        assertTrue("Expected ASCII code 49 in injected <script> error: " + errors.get(0).getDescription(),
            errors.get(0).getDescription().contains("49"));
    }

    private List<HighlightInfo> findOgnlCharErrors() {
        return myFixture.doHighlighting().stream()
            .filter(info -> info.getSeverity() == HighlightSeverity.ERROR
                && info.getDescription() != null
                && info.getDescription().contains("OGNL"))
            .toList();
    }
}
