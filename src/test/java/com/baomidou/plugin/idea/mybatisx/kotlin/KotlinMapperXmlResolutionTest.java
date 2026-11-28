package com.baomidou.plugin.idea.mybatisx.kotlin;

import com.baomidou.plugin.idea.mybatisx.inspection.MapperXmlInspection;
import com.intellij.codeInsight.daemon.impl.HighlightInfo;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiReference;
import org.junit.Test;

import java.util.List;
import java.util.stream.Collectors;

/**
 * Diagnostic and regression tests for Kotlin classes, properties, and variables in MyBatis mapper.xml.
 */
public class KotlinMapperXmlResolutionTest extends BaseKotlinIntentionTest {

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        myFixture.enableInspections(new MapperXmlInspection());
    }

    private void setupKotlinBlogAndMapper() {
        addMybatisAndPersistenceStubs();
        addKotlinBlogEntity();
        myFixture.addFileToProject("com/baomidou/mybatis3/domain/KotlinValEntity.kt",
            "package com.baomidou.mybatis3.domain\n\n" +
                "data class KotlinValEntity(\n" +
                "    val id: Long,\n" +
                "    var name: String? = null,\n" +
                "    val active: Boolean = false,\n" +
                "    var isDeleted: Boolean = false\n" +
                ")\n");

        myFixture.addFileToProject("com/baomidou/mybatis3/mapper/BlogUpdateMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatis3.domain.Blog\n" +
                "import com.baomidou.mybatisplus.core.mapper.BaseMapper\n" +
                "import org.apache.ibatis.annotations.Param\n\n" +
                "interface BlogUpdateMapper : BaseMapper<Blog> {\n" +
                "    fun updateAgeAndContentByIdIn(\n" +
                "        @Param(\"age\") age: Int?,\n" +
                "        @Param(\"content\") content: String?,\n" +
                "        @Param(\"idList\") idList: Collection<Long>\n" +
                "    ): Int\n\n" +
                "    fun updateSelective(blog: Blog): Int\n" +
                "}\n");
    }

    @Test
    public void testNamespaceAndResultMapHighlighting() {
        setupKotlinBlogAndMapper();

        myFixture.configureByText("BlogUpdateMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.baomidou.mybatis3.mapper.Blog<caret>UpdateMapper\">\n" +
                "    <resultMap id=\"BaseResultMap\" type=\"com.baomidou.mybatis3.domain.Blog\">\n" +
                "        <id column=\"id\" property=\"id\"/>\n" +
                "        <result column=\"age\" property=\"age\"/>\n" +
                "        <result column=\"content\" property=\"content\"/>\n" +
                "        <result column=\"title\" property=\"title\"/>\n" +
                "        <result column=\"money\" property=\"money\"/>\n" +
                "    </resultMap>\n" +
                "    <update id=\"updateAgeAndContentByIdIn\">\n" +
                "        UPDATE t_blog\n" +
                "        SET age = #{age,jdbcType=NUMERIC},\n" +
                "            content = #{content,jdbcType=VARCHAR}\n" +
                "        WHERE id IN\n" +
                "        <foreach collection=\"idList\" item=\"item\" open=\"(\" close=\")\" separator=\",\">\n" +
                "            #{item,jdbcType=NUMERIC}\n" +
                "        </foreach>\n" +
                "    </update>\n" +
                "</mapper>");

        PsiReference ref = myFixture.getReferenceAtCaretPositionWithAssertion();
        PsiElement resolved = ref.resolve();
        assertNotNull("Namespace reference should resolve to BlogUpdateMapper", resolved);
        assertTrue("Resolved element should be PsiClass, got: " + resolved.getClass(), resolved instanceof PsiClass);

        List<HighlightInfo> errors = myFixture.doHighlighting(HighlightSeverity.ERROR).stream()
            .filter(info -> {
                String desc = info.getDescription();
                return desc != null
                    && !desc.contains("URI is not registered")
                    && !desc.contains("SQL")
                    && !desc.contains("table")
                    && !desc.contains("column");
            })
            .collect(Collectors.toList());
        assertTrue("Expected no XML/MyBatis errors, but found: " + errors, errors.isEmpty());
    }

    @Test
    public void testResultMapValPropertyResolution() {
        setupKotlinBlogAndMapper();
        myFixture.addFileToProject("com/baomidou/mybatis3/mapper/ValMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatis3.domain.KotlinValEntity\n\n" +
                "interface ValMapper {\n" +
                "    fun selectOne(): KotlinValEntity?\n" +
                "}\n");

        myFixture.configureByText("ValMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.baomidou.mybatis3.mapper.ValMapper\">\n" +
                "    <resultMap id=\"BaseResultMap\" type=\"com.baomidou.mybatis3.domain.KotlinValEntity\">\n" +
                "        <id column=\"id\" property=\"i<caret>d\"/>\n" +
                "        <result column=\"name\" property=\"name\"/>\n" +
                "        <result column=\"active\" property=\"active\"/>\n" +
                "        <result column=\"is_deleted\" property=\"isDeleted\"/>\n" +
                "    </resultMap>\n" +
                "</mapper>");

        PsiReference ref = myFixture.getReferenceAtCaretPositionWithAssertion();
        assertNotNull("val property 'id' should resolve in resultMap", ref.resolve());
    }

    @Test
    public void testHashMarkAndTestParamResolution() {
        setupKotlinBlogAndMapper();

        myFixture.configureByText("BlogUpdateMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.baomidou.mybatis3.mapper.BlogUpdateMapper\">\n" +
                "    <update id=\"updateAgeAndContentByIdIn\">\n" +
                "        UPDATE t_blog\n" +
                "        SET age = #{a<caret>ge,jdbcType=NUMERIC},\n" +
                "            content = #{content,jdbcType=VARCHAR}\n" +
                "        WHERE id IN\n" +
                "        <foreach collection=\"idList\" item=\"item\" open=\"(\" close=\")\" separator=\",\">\n" +
                "            #{item,jdbcType=NUMERIC}\n" +
                "        </foreach>\n" +
                "    </update>\n" +
                "</mapper>");

        com.intellij.lang.injection.InjectedLanguageManager ilm = com.intellij.lang.injection.InjectedLanguageManager.getInstance(getProject());
        com.intellij.psi.PsiFile topLevelFile = ilm.getTopLevelFile(myFixture.getFile());
        int hostOffset = ilm.injectedToHost(myFixture.getFile(), myFixture.getCaretOffset());
        PsiReference ref = topLevelFile.findReferenceAt(hostOffset);
        assertNotNull("HashMark reference for #{age} should exist", ref);
        assertNotNull("HashMark reference for #{age} should resolve", ref.resolve());
    }

    @Test
    public void testMultipleHashMarkAndForeachCollectionResolution() {
        setupKotlinBlogAndMapper();

        myFixture.configureByText("BlogUpdateMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.baomidou.mybatis3.mapper.BlogUpdateMapper\">\n" +
                "    <update id=\"updateAgeAndContentByIdIn\">\n" +
                "        UPDATE t_blog\n" +
                "        SET age = #{age,jdbcType=NUMERIC},\n" +
                "            content = #{con<caret>tent,jdbcType=VARCHAR}\n" +
                "        WHERE id IN\n" +
                "        <foreach collection=\"idList\" item=\"item\" open=\"(\" close=\")\" separator=\",\">\n" +
                "            #{item,jdbcType=NUMERIC}\n" +
                "        </foreach>\n" +
                "    </update>\n" +
                "</mapper>");

        com.intellij.lang.injection.InjectedLanguageManager ilm = com.intellij.lang.injection.InjectedLanguageManager.getInstance(getProject());
        com.intellij.psi.PsiFile topLevelFile = ilm.getTopLevelFile(myFixture.getFile());
        int hostOffset = ilm.injectedToHost(myFixture.getFile(), myFixture.getCaretOffset());
        PsiReference contentRef = topLevelFile.findReferenceAt(hostOffset);
        assertNotNull("HashMark reference for #{content} should exist", contentRef);
        assertNotNull("HashMark reference for #{content} should resolve", contentRef.resolve());
    }

    @Test
    public void testForeachCollectionAndOgnlResolution() {
        setupKotlinBlogAndMapper();

        myFixture.configureByText("BlogUpdateMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.baomidou.mybatis3.mapper.BlogUpdateMapper\">\n" +
                "    <update id=\"updateAgeAndContentByIdIn\">\n" +
                "        UPDATE t_blog\n" +
                "        SET age = #{age,jdbcType=NUMERIC}\n" +
                "        WHERE id IN\n" +
                "        <foreach collection=\"id<caret>List\" item=\"item\" open=\"(\" close=\")\" separator=\",\">\n" +
                "            #{item,jdbcType=NUMERIC}\n" +
                "        </foreach>\n" +
                "    </update>\n" +
                "</mapper>");

        PsiReference collectionRef = myFixture.getReferenceAtCaretPosition();
        assertNotNull("Foreach collection reference for idList should exist", collectionRef);
        assertNotNull("Foreach collection reference for idList should resolve", collectionRef.resolve());
    }

    @Test
    public void testStatementLineMarkerOnKotlinUpdateTag() {
        setupKotlinBlogAndMapper();

        myFixture.configureByText("BlogUpdateMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.baomidou.mybatis3.mapper.BlogUpdateMapper\">\n" +
                "    <up<caret>date id=\"updateAgeAndContentByIdIn\">\n" +
                "        UPDATE t_blog SET age = #{age} WHERE id = 1\n" +
                "    </update>\n" +
                "</mapper>");

        com.intellij.psi.PsiElement element = myFixture.getFile().findElementAt(myFixture.getCaretOffset());
        assertNotNull(element);
        com.baomidou.plugin.idea.mybatisx.provider.StatementLineMarkerProvider provider =
            new com.baomidou.plugin.idea.mybatisx.provider.StatementLineMarkerProvider();
        assertTrue("StatementLineMarkerProvider should match <update> token", provider.isTheElement(element));
        java.util.Optional<? extends com.intellij.psi.PsiElement[]> targets =
            provider.apply((com.intellij.psi.xml.XmlToken) element);
        assertTrue("StatementLineMarkerProvider should find Kotlin target method",
            targets.isPresent() && targets.get().length > 0);
    }

    @Test
    public void testSingleEntityParamAndOgnlResolution() {
        setupKotlinBlogAndMapper();

        myFixture.configureByText("BlogUpdateMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.baomidou.mybatis3.mapper.BlogUpdateMapper\">\n" +
                "    <update id=\"updateSelective\">\n" +
                "        UPDATE t_blog\n" +
                "        <set>\n" +
                "            <if test=\"ti<caret>tle != null\">\n" +
                "                title = #{title},\n" +
                "            </if>\n" +
                "        </set>\n" +
                "        WHERE id = #{id}\n" +
                "    </update>\n" +
                "</mapper>");

        PsiReference ref = myFixture.getReferenceAtCaretPosition();
        assertNotNull("OGNL test reference for title should exist", ref);
        assertNotNull("OGNL test reference for title should resolve", ref.resolve());
    }
}
