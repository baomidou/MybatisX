package com.baomidou.plugin.idea.mybatisx.kotlin;

import com.intellij.codeInsight.lookup.LookupElement;
import org.junit.Test;

import java.util.List;

/**
 * Tests SmartJPA CRUD method-name completion inside Kotlin Mapper interfaces.
 */
public class KotlinMapperMethodCompletionTest extends BaseKotlinIntentionTest {

    private void assertContainsLookup(List<String> lookups, String expected) {
        assertNotNull("Expected completion popup to contain '" + expected + "', but lookup list was null", lookups);
        assertTrue("Expected completion popup to contain '" + expected + "', got: " + lookups,
            lookups.contains(expected));
    }

    private void assertDoesNotContainMybatisCrud(List<String> lookups, String context) {
        if (lookups == null) {
            return;
        }
        assertFalse(context + ": should not suggest 'selectAll', got: " + lookups, lookups.contains("selectAll"));
        assertFalse(context + ": should not suggest 'selectOne', got: " + lookups, lookups.contains("selectOne"));
        assertFalse(context + ": should not suggest 'insertSelective', got: " + lookups, lookups.contains("insertSelective"));
        assertFalse(context + ": should not suggest 'updateSelective', got: " + lookups, lookups.contains("updateSelective"));
    }

    @Test
    public void testBareIdentifierCompletionAboveExistingMethodsAndCrudPrefixes() {
        addMybatisAndPersistenceStubs();
        addKotlinBlogEntity();

        // Exact layout from screenshot: bare identifier above an existing fun declaration
        myFixture.configureByText("BlogUpdateMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatis3.domain.Blog\n" +
                "import com.baomidou.mybatisplus.core.mapper.BaseMapper\n" +
                "import org.apache.ibatis.annotations.Param\n\n" +
                "interface BlogUpdateMapper : BaseMapper<Blog> {\n\n" +
                "    selectIdAnd<caret>\n\n" +
                "    fun updateAgeAndContentByIdIn(\n" +
                "        @Param(\"age\") age: Int?,\n" +
                "        @Param(\"content\") content: String?,\n" +
                "        @Param(\"idList\") idList: Collection<Long>\n" +
                "    ): Int\n" +
                "}\n");
        myFixture.completeBasic();
        List<String> selectAfterAnd = myFixture.getLookupElementStrings();
        assertContainsLookup(selectAfterAnd, "AndTitle");
        assertContainsLookup(selectAfterAnd, "AndAge");
        assertContainsLookup(selectAfterAnd, "AndContent");

        // Empty line at method level
        myFixture.configureByText("EmptyLineMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatis3.domain.Blog\n" +
                "import com.baomidou.mybatisplus.core.mapper.BaseMapper\n\n" +
                "interface EmptyLineMapper : BaseMapper<Blog> {\n" +
                "    <caret>\n" +
                "}\n");
        myFixture.completeBasic();
        List<String> emptyLineLookups = myFixture.getLookupElementStrings();
        assertContainsLookup(emptyLineLookups, "selectById");
        assertContainsLookup(emptyLineLookups, "insertAll");
        assertContainsLookup(emptyLineLookups, "updateSelective");
        assertContainsLookup(emptyLineLookups, "deleteById");
        assertContainsLookup(emptyLineLookups, "count");

        // Single/short CRUD prefixes: s / u / in / de / co
        myFixture.configureByText("PrefixSelectMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatis3.domain.Blog\n" +
                "import com.baomidou.mybatisplus.core.mapper.BaseMapper\n\n" +
                "interface PrefixSelectMapper : BaseMapper<Blog> {\n" +
                "    s<caret>\n" +
                "}\n");
        myFixture.completeBasic();
        assertContainsLookup(myFixture.getLookupElementStrings(), "selectAllById");

        myFixture.configureByText("PrefixInsertMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatis3.domain.Blog\n" +
                "import com.baomidou.mybatisplus.core.mapper.BaseMapper\n\n" +
                "interface PrefixInsertMapper : BaseMapper<Blog> {\n" +
                "    in<caret>\n" +
                "}\n");
        myFixture.completeBasic();
        assertContainsLookup(myFixture.getLookupElementStrings(), "insertSelective");

        myFixture.configureByText("PrefixUpdateMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatis3.domain.Blog\n" +
                "import com.baomidou.mybatisplus.core.mapper.BaseMapper\n\n" +
                "interface PrefixUpdateMapper : BaseMapper<Blog> {\n" +
                "    up<caret>\n" +
                "}\n");
        myFixture.completeBasic();
        assertContainsLookup(myFixture.getLookupElementStrings(), "updateSelective");

        myFixture.configureByText("PrefixDeleteMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatis3.domain.Blog\n" +
                "import com.baomidou.mybatisplus.core.mapper.BaseMapper\n\n" +
                "interface PrefixDeleteMapper : BaseMapper<Blog> {\n" +
                "    de<caret>\n" +
                "}\n");
        myFixture.completeBasic();
        assertContainsLookup(myFixture.getLookupElementStrings(), "deleteById");

        myFixture.configureByText("PrefixCountMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatis3.domain.Blog\n" +
                "import com.baomidou.mybatisplus.core.mapper.BaseMapper\n\n" +
                "interface PrefixCountMapper : BaseMapper<Blog> {\n" +
                "    co<caret>\n" +
                "}\n");
        myFixture.completeBasic();
        assertContainsLookup(myFixture.getLookupElementStrings(), "count");
    }

    @Test
    public void testIncompleteFunSyntaxAndChainedCompletion() {
        addMybatisAndPersistenceStubs();
        addKotlinBlogEntity();

        myFixture.configureByText("FunSyntaxMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatis3.domain.Blog\n" +
                "import com.baomidou.mybatisplus.core.mapper.BaseMapper\n\n" +
                "interface FunSyntaxMapper : BaseMapper<Blog> {\n" +
                "    fun selectIdAnd<caret>\n" +
                "}\n");
        myFixture.completeBasic();
        List<String> funLookups = myFixture.getLookupElementStrings();
        assertContainsLookup(funLookups, "AndAge");
        assertContainsLookup(funLookups, "AndTitle");

        // Incomplete `fun ` with no name yet
        myFixture.configureByText("FunEmptySyntaxMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatis3.domain.Blog\n" +
                "import com.baomidou.mybatisplus.core.mapper.BaseMapper\n\n" +
                "interface FunEmptySyntaxMapper : BaseMapper<Blog> {\n" +
                "    fun <caret>\n" +
                "}\n");
        myFixture.completeBasic();
        assertContainsLookup(myFixture.getLookupElementStrings(), "selectById");
        assertContainsLookup(myFixture.getLookupElementStrings(), "insertSelective");

        // Chained fragment progression: select -> selectBy -> selectById
        myFixture.configureByText("ChainMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatis3.domain.Blog\n" +
                "import com.baomidou.mybatisplus.core.mapper.BaseMapper\n\n" +
                "interface ChainMapper : BaseMapper<Blog> {\n" +
                "    select<caret>\n" +
                "}\n");
        LookupElement[] elements = myFixture.completeBasic();
        assertNotNull(elements);
        assertContainsLookup(myFixture.getLookupElementStrings(), "selectById");
        assertContainsLookup(myFixture.getLookupElementStrings(), "selectAllById");
        assertContainsLookup(myFixture.getLookupElementStrings(), "selectOneById");

        myFixture.configureByText("ChainByMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatis3.domain.Blog\n" +
                "import com.baomidou.mybatisplus.core.mapper.BaseMapper\n\n" +
                "interface ChainByMapper : BaseMapper<Blog> {\n" +
                "    selectBy<caret>\n" +
                "}\n");
        myFixture.completeBasic();
        assertContainsLookup(myFixture.getLookupElementStrings(), "selectById");
        assertContainsLookup(myFixture.getLookupElementStrings(), "selectByCreateTime");
    }

    @Test
    public void testMapperDetectionViaXmlKdocAndInheritedBaseMapper() {
        addMybatisAndPersistenceStubs();
        addKotlinBlogEntity();

        // 1. XML ResultMap only (no BaseMapper)
        myFixture.configureByText("XmlOnlyMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.baomidou.mybatis3.mapper.XmlOnlyMapper\">\n" +
                "    <resultMap id=\"BaseResultMap\" type=\"com.baomidou.mybatis3.domain.Blog\">\n" +
                "        <id column=\"id\" property=\"id\"/>\n" +
                "        <result column=\"title\" property=\"title\"/>\n" +
                "    </resultMap>\n" +
                "</mapper>\n");
        myFixture.configureByText("XmlOnlyMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "interface XmlOnlyMapper {\n" +
                "    selectBy<caret>\n" +
                "}\n");
        myFixture.completeBasic();
        assertContainsLookup(myFixture.getLookupElementStrings(), "selectByTitle");

        // 2. KDoc @Entity only (no XML, no BaseMapper)
        myFixture.configureByText("KdocOnlyMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "/**\n" +
                " * @Entity com.baomidou.mybatis3.domain.Blog\n" +
                " */\n" +
                "interface KdocOnlyMapper {\n" +
                "    selectBy<caret>\n" +
                "}\n");
        myFixture.completeBasic();
        assertContainsLookup(myFixture.getLookupElementStrings(), "selectByAge");

        // 3. Indirect inheritance of BaseMapper
        myFixture.addFileToProject("com/baomidou/mybatis3/mapper/ProjectBaseMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatisplus.core.mapper.BaseMapper\n\n" +
                "interface ProjectBaseMapper<T> : BaseMapper<T>\n");
        myFixture.configureByText("IndirectMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatis3.domain.Blog\n\n" +
                "interface IndirectMapper : ProjectBaseMapper<Blog> {\n" +
                "    selectBy<caret>\n" +
                "}\n");
        myFixture.completeBasic();
        assertContainsLookup(myFixture.getLookupElementStrings(), "selectByMoney");
    }

    @Test
    public void testNotTriggeredInInvalidPositionsOrNonMapperClasses() {
        addMybatisAndPersistenceStubs();
        addKotlinBlogEntity();

        // Inside method body
        myFixture.configureByText("MethodBodyMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatis3.domain.Blog\n" +
                "import com.baomidou.mybatisplus.core.mapper.BaseMapper\n\n" +
                "interface MethodBodyMapper : BaseMapper<Blog> {\n" +
                "    fun foo() {\n" +
                "        sel<caret>\n" +
                "    }\n" +
                "}\n");
        myFixture.completeBasic();
        assertDoesNotContainMybatisCrud(myFixture.getLookupElementStrings(), "method body");

        // Inside parameter list
        myFixture.configureByText("ParamListMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatis3.domain.Blog\n" +
                "import com.baomidou.mybatisplus.core.mapper.BaseMapper\n\n" +
                "interface ParamListMapper : BaseMapper<Blog> {\n" +
                "    fun foo(sel<caret>)\n" +
                "}\n");
        myFixture.completeBasic();
        assertDoesNotContainMybatisCrud(myFixture.getLookupElementStrings(), "parameter list");

        // Inside return type
        myFixture.configureByText("ReturnTypeMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatis3.domain.Blog\n" +
                "import com.baomidou.mybatisplus.core.mapper.BaseMapper\n\n" +
                "interface ReturnTypeMapper : BaseMapper<Blog> {\n" +
                "    fun foo(): sel<caret>\n" +
                "}\n");
        myFixture.completeBasic();
        assertDoesNotContainMybatisCrud(myFixture.getLookupElementStrings(), "return type");

        // Inside line comment & KDoc
        myFixture.configureByText("CommentMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatis3.domain.Blog\n" +
                "import com.baomidou.mybatisplus.core.mapper.BaseMapper\n\n" +
                "interface CommentMapper : BaseMapper<Blog> {\n" +
                "    // sel<caret>\n" +
                "}\n");
        myFixture.completeBasic();
        assertDoesNotContainMybatisCrud(myFixture.getLookupElementStrings(), "line comment");

        // Inside annotation string literal
        myFixture.configureByText("AnnotationMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatis3.domain.Blog\n" +
                "import com.baomidou.mybatisplus.core.mapper.BaseMapper\n" +
                "import org.apache.ibatis.annotations.Select\n\n" +
                "interface AnnotationMapper : BaseMapper<Blog> {\n" +
                "    @Select(\"sel<caret>\")\n" +
                "    fun list(): List<Blog>\n" +
                "}\n");
        myFixture.completeBasic();
        assertDoesNotContainMybatisCrud(myFixture.getLookupElementStrings(), "annotation literal");

        // Inside companion object of a Mapper interface
        myFixture.configureByText("CompanionMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatis3.domain.Blog\n" +
                "import com.baomidou.mybatisplus.core.mapper.BaseMapper\n\n" +
                "interface CompanionMapper : BaseMapper<Blog> {\n" +
                "    companion object {\n" +
                "        sel<caret>\n" +
                "    }\n" +
                "}\n");
        myFixture.completeBasic();
        assertDoesNotContainMybatisCrud(myFixture.getLookupElementStrings(), "companion object");

        // Regular class (not an interface)
        myFixture.configureByText("RegularClass.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatis3.domain.Blog\n" +
                "import com.baomidou.mybatisplus.core.mapper.BaseMapper\n\n" +
                "abstract class RegularClass : BaseMapper<Blog> {\n" +
                "    sel<caret>\n" +
                "}\n");
        myFixture.completeBasic();
        assertDoesNotContainMybatisCrud(myFixture.getLookupElementStrings(), "regular class");

        // Plain non-mapper interface
        myFixture.configureByText("PlainInterface.kt",
            "package com.baomidou.mybatis3.service\n\n" +
                "interface PlainInterface {\n" +
                "    sel<caret>\n" +
                "}\n");
        myFixture.completeBasic();
        assertDoesNotContainMybatisCrud(myFixture.getLookupElementStrings(), "plain non-mapper interface");

        // Already-complete function name edit and extension receiver dot
        myFixture.configureByText("ExistingSignatureMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatis3.domain.Blog\n" +
                "import com.baomidou.mybatisplus.core.mapper.BaseMapper\n\n" +
                "interface ExistingSignatureMapper : BaseMapper<Blog> {\n" +
                "    fun sel<caret>(id: Long?): Blog?\n" +
                "}\n");
        myFixture.completeBasic();
        assertDoesNotContainMybatisCrud(myFixture.getLookupElementStrings(), "existing function signature");

        myFixture.configureByText("ExtensionDotMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatis3.domain.Blog\n" +
                "import com.baomidou.mybatisplus.core.mapper.BaseMapper\n\n" +
                "interface ExtensionDotMapper : BaseMapper<Blog> {\n" +
                "    fun String.<caret>\n" +
                "}\n");
        myFixture.completeBasic();
        assertDoesNotContainMybatisCrud(myFixture.getLookupElementStrings(), "extension receiver dot");
    }
}
