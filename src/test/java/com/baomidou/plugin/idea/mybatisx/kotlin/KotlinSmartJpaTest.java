package com.baomidou.plugin.idea.mybatisx.kotlin;

import com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings;
import com.intellij.psi.PsiFile;
import org.junit.Test;

/**
 * Tests {@code [MybatisX] Generate Mybatis Sql} intention for Kotlin Mapper interfaces.
 */
public class KotlinSmartJpaTest extends BaseKotlinIntentionTest {

    private PsiFile createMapperXml(String namespace, String entityFqn) {
        return myFixture.configureByText("TipMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"" + namespace + "\">\n" +
                "    <resultMap id=\"BaseResultMap\" type=\"" + entityFqn + "\">\n" +
                "        <id column=\"id\" property=\"id\"/>\n" +
                "        <result column=\"title\" property=\"title\"/>\n" +
                "        <result column=\"content\" property=\"content\"/>\n" +
                "        <result column=\"money\" property=\"money\"/>\n" +
                "        <result column=\"age\" property=\"age\"/>\n" +
                "        <result column=\"create_time\" property=\"createTime\"/>\n" +
                "    </resultMap>\n" +
                "    <sql id=\"Base_Column_List\">\n" +
                "        id, title, content, money, age, create_time\n" +
                "    </sql>\n" +
                "</mapper>\n");
    }

    @Test
    public void testBareSelectByIdAndFunSelectOneById() {
        addMybatisAndPersistenceStubs();
        addKotlinBlogEntity();

        PsiFile xmlFile = createMapperXml("com.baomidou.mybatis3.mapper.TipMapper", "com.baomidou.mybatis3.domain.Blog");

        // 1. Bare identifier syntax: selectById
        myFixture.configureByText("TipMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatisplus.core.mapper.BaseMapper\n" +
                "import com.baomidou.mybatis3.domain.Blog\n\n" +
                "interface TipMapper : BaseMapper<Blog> {\n" +
                "    selectById<caret>\n" +
                "}\n");
        invokeIntention(INTENTION_GENERATE_SQL);

        String ktText = myFixture.getFile().getText();
        assertTrue("Expected Kotlin function signature, got:\n" + ktText,
            ktText.contains("fun selectById(@Param(\"id\") id: Long?): List<Blog>"));
        assertTrue("Expected @Param import, got:\n" + ktText,
            ktText.contains("import org.apache.ibatis.annotations.Param"));
        assertFalse("Should not import java.util.List in Kotlin, got:\n" + ktText,
            ktText.contains("import java.util.List"));

        String xmlText = xmlFile.getText();
        assertTrue("Expected <select id=\"selectById\" resultMap=\"BaseResultMap\">, got:\n" + xmlText,
            xmlText.contains("<select id=\"selectById\" resultMap=\"BaseResultMap\">"));
        assertTrue("Expected id = #{id,jdbcType=NUMERIC}, got:\n" + xmlText,
            xmlText.contains("#{id,jdbcType=NUMERIC}"));

        // 2. Incomplete `fun` syntax: fun selectOneById
        myFixture.configureByText("TipMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatisplus.core.mapper.BaseMapper\n" +
                "import com.baomidou.mybatis3.domain.Blog\n\n" +
                "interface TipMapper : BaseMapper<Blog> {\n" +
                "    fun selectOneById<caret>\n" +
                "}\n");
        invokeIntention(INTENTION_GENERATE_SQL);

        String ktOneText = myFixture.getFile().getText();
        assertTrue("Expected nullable single return Blog?, got:\n" + ktOneText,
            ktOneText.contains("fun selectOneById(@Param(\"id\") id: Long?): Blog?"));
    }

    @Test
    public void testCollectionInBetweenInsertUpdateDeleteAndCount() {
        addMybatisAndPersistenceStubs();
        addKotlinBlogEntity();

        PsiFile xmlFile = createMapperXml("com.baomidou.mybatis3.mapper.TipMapper", "com.baomidou.mybatis3.domain.Blog");

        // selectByIdIn -> Collection<Long> (non-null)
        myFixture.configureByText("TipMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatisplus.core.mapper.BaseMapper\n" +
                "import com.baomidou.mybatis3.domain.Blog\n\n" +
                "interface TipMapper : BaseMapper<Blog> {\n" +
                "    selectByIdIn<caret>\n" +
                "}\n");
        invokeIntention(INTENTION_GENERATE_SQL);
        assertTrue("Expected Collection<Long>, got:\n" + myFixture.getFile().getText(),
            myFixture.getFile().getText().contains("fun selectByIdIn(@Param(\"idList\") idList: Collection<Long>): List<Blog>"));
        assertTrue("Expected <foreach> in XML, got:\n" + xmlFile.getText(),
            xmlFile.getText().contains("<foreach collection=\"idList\""));

        // selectByAgeBetween -> beginAge: Int?, endAge: Int?
        myFixture.configureByText("TipMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatisplus.core.mapper.BaseMapper\n" +
                "import com.baomidou.mybatis3.domain.Blog\n\n" +
                "interface TipMapper : BaseMapper<Blog> {\n" +
                "    selectByAgeBetween<caret>\n" +
                "}\n");
        invokeIntention(INTENTION_GENERATE_SQL);
        assertTrue("Expected Int? between params, got:\n" + myFixture.getFile().getText(),
            myFixture.getFile().getText().contains(
                "fun selectByAgeBetween(@Param(\"beginAge\") beginAge: Int?, @Param(\"endAge\") endAge: Int?): List<Blog>"));

        // insertSelective -> blog: Blog): Int
        myFixture.configureByText("TipMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatisplus.core.mapper.BaseMapper\n" +
                "import com.baomidou.mybatis3.domain.Blog\n\n" +
                "interface TipMapper : BaseMapper<Blog> {\n" +
                "    insertSelective<caret>\n" +
                "}\n");
        invokeIntention(INTENTION_GENERATE_SQL);
        assertTrue("Expected insertSelective(blog: Blog): Int, got:\n" + myFixture.getFile().getText(),
            myFixture.getFile().getText().contains("fun insertSelective(blog: Blog): Int"));
        assertTrue("Expected <insert id=\"insertSelective\">, got:\n" + xmlFile.getText(),
            xmlFile.getText().contains("<insert id=\"insertSelective\">"));

        // updateAgeAndContentById -> Int
        myFixture.configureByText("TipMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatisplus.core.mapper.BaseMapper\n" +
                "import com.baomidou.mybatis3.domain.Blog\n\n" +
                "interface TipMapper : BaseMapper<Blog> {\n" +
                "    updateAgeAndContentById<caret>\n" +
                "}\n");
        invokeIntention(INTENTION_GENERATE_SQL);
        String updateKt = myFixture.getFile().getText();
        String normalizedUpdateKt = updateKt.replaceAll("\\s+", " ").replace("( ", "(").replace(" )", ")");
        assertTrue("Expected update signature, got:\n" + updateKt,
            normalizedUpdateKt.contains(
                "fun updateAgeAndContentById(@Param(\"age\") age: Int?, @Param(\"content\") content: String?, @Param(\"id\") id: Long?): Int"));

        // delById -> Int (primary key not wrapped in <if>)
        myFixture.configureByText("TipMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatisplus.core.mapper.BaseMapper\n" +
                "import com.baomidou.mybatis3.domain.Blog\n\n" +
                "interface TipMapper : BaseMapper<Blog> {\n" +
                "    delById<caret>\n" +
                "}\n");
        invokeIntention(INTENTION_GENERATE_SQL);
        assertTrue("Expected delById signature, got:\n" + myFixture.getFile().getText(),
            myFixture.getFile().getText().contains("fun delById(@Param(\"id\") id: Long?): Int"));
        assertTrue("Expected <delete id=\"delById\">, got:\n" + xmlFile.getText(),
            xmlFile.getText().contains("<delete id=\"delById\">"));

        // countById -> Int
        myFixture.configureByText("TipMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatisplus.core.mapper.BaseMapper\n" +
                "import com.baomidou.mybatis3.domain.Blog\n\n" +
                "interface TipMapper : BaseMapper<Blog> {\n" +
                "    countById<caret>\n" +
                "}\n");
        invokeIntention(INTENTION_GENERATE_SQL);
        assertTrue("Expected countById signature returning Int, got:\n" + myFixture.getFile().getText(),
            myFixture.getFile().getText().contains("fun countById(@Param(\"id\") id: Long?): Int"));
    }

    @Test
    public void testCustomJpaGenericMapperAndKDocEntityMapping() {
        addMybatisAndPersistenceStubs();

        myFixture.addFileToProject("com/baomidou/mybatis3/domain/JpaBlog.kt",
            "package com.baomidou.mybatis3.domain\n\n" +
                "import javax.persistence.Column\n" +
                "import javax.persistence.Id\n" +
                "import javax.persistence.Table\n\n" +
                "@Table(name = \"t_blog\")\n" +
                "class JpaBlog(\n" +
                "    @Id var id: Long? = null,\n" +
                "    var title: String? = null,\n" +
                "    @Column(name = \"create_time\") var createTime: String? = null\n" +
                ")\n");

        myFixture.addFileToProject("com/baomidou/mybatis3/mapper/CustomBaseMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "interface CustomBaseMapper<P, T>\n");

        PsiFile jpaXml = myFixture.configureByText("JpaBlogMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.baomidou.mybatis3.mapper.JpaBlogMapper\">\n" +
                "</mapper>\n");

        myFixture.configureByText("JpaBlogMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatis3.domain.JpaBlog\n\n" +
                "interface JpaBlogMapper : CustomBaseMapper<Int, JpaBlog> {\n" +
                "    selectByIdAndTitle<caret>\n" +
                "}\n");
        invokeIntention(INTENTION_GENERATE_SQL);
        assertTrue("Expected CustomBaseMapper<Int, JpaBlog> to resolve JpaBlog, got:\n" + myFixture.getFile().getText(),
            myFixture.getFile().getText().contains(
                "fun selectByIdAndTitle(@Param(\"id\") id: Long?, @Param(\"title\") title: String?): List<JpaBlog>"));
        assertTrue("Expected t_blog in XML, got:\n" + jpaXml.getText(),
            jpaXml.getText().contains("from t_blog"));

        // KDoc @Entity mapping
        PsiFile kdocXml = myFixture.configureByText("KDocMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.baomidou.mybatis3.mapper.KDocMapper\">\n" +
                "</mapper>\n");

        myFixture.configureByText("KDocMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "/**\n" +
                " * @Entity com.baomidou.mybatis3.domain.JpaBlog\n" +
                " */\n" +
                "interface KDocMapper {\n" +
                "    selectOneByTitle<caret>\n" +
                "}\n");
        invokeIntention(INTENTION_GENERATE_SQL);
        String kdocKt = myFixture.getFile().getText();
        assertTrue("Expected KDoc @Entity to resolve JpaBlog and import it, got:\n" + kdocKt,
            kdocKt.contains("import com.baomidou.mybatis3.domain.JpaBlog")
                && kdocKt.contains("fun selectOneByTitle(@Param(\"title\") title: String?): JpaBlog?"));
        assertTrue("Expected t_blog in XML, got:\n" + kdocXml.getText(),
            kdocXml.getText().contains("from t_blog"));
    }

    @Test
    public void testNotAvailableOnCompleteFunctionsOrRegularClasses() {
        addMybatisAndPersistenceStubs();
        addKotlinBlogEntity();

        myFixture.configureByText("CompleteMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatisplus.core.mapper.BaseMapper\n" +
                "import com.baomidou.mybatis3.domain.Blog\n\n" +
                "interface CompleteMapper : BaseMapper<Blog> {\n" +
                "    fun selectById<caret>(id: Long?): Blog?\n" +
                "}\n");
        assertTrue("Should not be available on already complete function",
            findIntention(INTENTION_GENERATE_SQL).isEmpty());
        assertTrue("Advance should not be available on already complete function",
            findIntention(INTENTION_GENERATE_SQL_ADVANCE).isEmpty());

        myFixture.configureByText("RegularClass.kt",
            "package com.baomidou.mybatis3.service\n\n" +
                "class RegularClass {\n" +
                "    selectById<caret>\n" +
                "}\n");
        assertTrue("Should not be available inside non-interface class",
            findIntention(INTENTION_GENERATE_SQL).isEmpty());
    }

    @Test
    public void testGlobalOptionalModeForKotlinSelectOneAndList() {
        MybatisXSettings settings = MybatisXSettings.getInstance();
        Boolean previous = settings.getJpaOptionalMode();
        settings.setJpaOptionalMode(Boolean.TRUE);
        try {
            addMybatisAndPersistenceStubs();
            addKotlinBlogEntity();

            PsiFile xmlFile = createMapperXml("com.baomidou.mybatis3.mapper.OptionalMapper", "com.baomidou.mybatis3.domain.Blog");

            myFixture.configureByText("OptionalMapper.kt",
                "package com.baomidou.mybatis3.mapper\n\n" +
                    "import com.baomidou.mybatisplus.core.mapper.BaseMapper\n" +
                    "import com.baomidou.mybatis3.domain.Blog\n\n" +
                    "interface OptionalMapper : BaseMapper<Blog> {\n" +
                    "    fun selectOneById<caret>\n" +
                    "}\n");
            invokeIntention(INTENTION_GENERATE_SQL);

            String ktOneText = myFixture.getFile().getText();
            assertTrue("Expected Optional<Blog> return in Kotlin, got:\n" + ktOneText,
                ktOneText.contains("fun selectOneById(@Param(\"id\") id: Long?): Optional<Blog>"));
            assertTrue("Expected import java.util.Optional in Kotlin, got:\n" + ktOneText,
                ktOneText.contains("import java.util.Optional"));
            assertTrue("Expected XML select to keep BaseResultMap, got:\n" + xmlFile.getText(),
                xmlFile.getText().contains("<select id=\"selectOneById\" resultMap=\"BaseResultMap\">"));

            createMapperXml("com.baomidou.mybatis3.mapper.OptionalListMapper", "com.baomidou.mybatis3.domain.Blog");
            myFixture.configureByText("OptionalListMapper.kt",
                "package com.baomidou.mybatis3.mapper\n\n" +
                    "import com.baomidou.mybatisplus.core.mapper.BaseMapper\n" +
                    "import com.baomidou.mybatis3.domain.Blog\n\n" +
                    "interface OptionalListMapper : BaseMapper<Blog> {\n" +
                    "    selectById<caret>\n" +
                    "}\n");
            invokeIntention(INTENTION_GENERATE_SQL);

            String ktListText = myFixture.getFile().getText();
            assertTrue("Expected List<Blog> for selectById in Kotlin even when Optional mode is on, got:\n" + ktListText,
                ktListText.contains("fun selectById(@Param(\"id\") id: Long?): List<Blog>"));
            assertFalse("Should not import java.util.Optional for List return, got:\n" + ktListText,
                ktListText.contains("import java.util.Optional"));
        } finally {
            settings.setJpaOptionalMode(previous);
        }
    }
}
