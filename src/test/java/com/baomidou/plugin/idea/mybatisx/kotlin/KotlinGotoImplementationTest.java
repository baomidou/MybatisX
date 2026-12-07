package com.baomidou.plugin.idea.mybatisx.kotlin;

import com.intellij.codeInsight.navigation.GotoImplementationHandler;
import com.intellij.codeInsight.navigation.GotoTargetHandler;
import com.intellij.psi.PsiElement;
import com.intellij.psi.xml.XmlTag;
import org.junit.Test;

import java.util.Arrays;
import java.util.stream.Collectors;

public class KotlinGotoImplementationTest extends BaseKotlinIntentionTest {

    private void setupMappersAndXml() {
        addMybatisAndPersistenceStubs();
        addKotlinBlogEntity();

        // Java Mapper
        myFixture.addClass(
            "package com.baomidou.mybatis3.mapper;\n" +
                "import com.baomidou.mybatis3.domain.Blog;\n" +
                "import java.util.List;\n" +
                "public interface JavaBlogMapper {\n" +
                "    List<Blog> selectList();\n" +
                "}\n"
        );
        myFixture.addFileToProject("mapper/JavaBlogMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.baomidou.mybatis3.mapper.JavaBlogMapper\">\n" +
                "    <select id=\"selectList\" resultType=\"com.baomidou.mybatis3.domain.Blog\">\n" +
                "        SELECT * FROM t_blog\n" +
                "    </select>\n" +
                "</mapper>"
        );

        // Kotlin Mapper
        myFixture.addFileToProject("com/baomidou/mybatis3/mapper/KotlinBlogMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatis3.domain.Blog\n\n" +
                "interface KotlinBlogMapper {\n" +
                "    fun selectList(): List<Blog>\n" +
                "}\n"
        );
        myFixture.addFileToProject("mapper/KotlinBlogMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.baomidou.mybatis3.mapper.KotlinBlogMapper\">\n" +
                "    <select id=\"selectList\" resultType=\"com.baomidou.mybatis3.domain.Blog\">\n" +
                "        SELECT * FROM t_blog\n" +
                "    </select>\n" +
                "</mapper>"
        );
    }

    private PsiElement[] getImplementationsAtCaret() {
        GotoImplementationHandler handler = new GotoImplementationHandler();
        GotoTargetHandler.GotoData data = handler.getSourceAndTargetElements(myFixture.getEditor(), myFixture.getFile());
        assertNotNull("GotoData should not be null", data);
        return data.targets;
    }

    private void assertHasXmlTarget(String scenario, PsiElement[] targets) {
        String desc = Arrays.stream(targets)
            .map(e -> e.getClass().getSimpleName() + "(" + e.getContainingFile().getName() + ":" + e.getText().lines().findFirst().orElse("") + ")")
            .collect(Collectors.joining(", "));
        boolean hasXml = Arrays.stream(targets).anyMatch(e -> e instanceof XmlTag);
        assertTrue(scenario + " expected XmlTag target, but got: [" + desc + "]", hasXml);
    }

    @Test
    public void testJavaServiceToJavaMapperXml() {
        setupMappersAndXml();
        myFixture.configureByText("JavaService.java",
            "package com.baomidou.mybatis3.service;\n" +
                "import com.baomidou.mybatis3.mapper.JavaBlogMapper;\n" +
                "public class JavaService {\n" +
                "    private JavaBlogMapper mapper;\n" +
                "    public void test() { mapper.select<caret>List(); }\n" +
                "}\n"
        );
        assertHasXmlTarget("JavaService -> JavaMapper", getImplementationsAtCaret());
    }

    @Test
    public void testKotlinServiceToJavaMapperXml() {
        setupMappersAndXml();
        myFixture.configureByText("KotlinServiceJavaMapper.kt",
            "package com.baomidou.mybatis3.service\n\n" +
                "import com.baomidou.mybatis3.mapper.JavaBlogMapper\n\n" +
                "class KotlinService(private val mapper: JavaBlogMapper) {\n" +
                "    fun test() { mapper.select<caret>List() }\n" +
                "}\n"
        );
        assertHasXmlTarget("KotlinService -> JavaMapper", getImplementationsAtCaret());
    }

    @Test
    public void testKotlinServiceToKotlinMapperXml() {
        setupMappersAndXml();
        myFixture.configureByText("KotlinServiceKotlinMapper.kt",
            "package com.baomidou.mybatis3.service\n\n" +
                "import com.baomidou.mybatis3.mapper.KotlinBlogMapper\n\n" +
                "class KotlinService(private val mapper: KotlinBlogMapper) {\n" +
                "    fun test() { mapper.select<caret>List() }\n" +
                "}\n"
        );
        assertHasXmlTarget("KotlinService -> KotlinMapper", getImplementationsAtCaret());
    }

    @Test
    public void testJavaServiceToKotlinMapperXml() {
        setupMappersAndXml();
        myFixture.configureByText("JavaServiceKotlinMapper.java",
            "package com.baomidou.mybatis3.service;\n" +
                "import com.baomidou.mybatis3.mapper.KotlinBlogMapper;\n" +
                "public class JavaServiceKotlinMapper {\n" +
                "    private KotlinBlogMapper mapper;\n" +
                "    public void test() { mapper.select<caret>List(); }\n" +
                "}\n"
        );
        assertHasXmlTarget("JavaService -> KotlinMapper", getImplementationsAtCaret());
    }

    @Test
    public void testKotlinMapperMethodToXml() {
        setupMappersAndXml();
        myFixture.configureByText("KotlinBlogMapper2.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatis3.domain.Blog\n\n" +
                "interface KotlinBlogMapper {\n" +
                "    fun select<caret>List(): List<Blog>\n" +
                "}\n"
        );
        assertHasXmlTarget("KotlinMapper method", getImplementationsAtCaret());
    }

    @Test
    public void testKotlinMapperClassToXml() {
        setupMappersAndXml();
        myFixture.configureByText("KotlinBlogMapper3.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatis3.domain.Blog\n\n" +
                "interface KotlinBlog<caret>Mapper {\n" +
                "    fun selectList(): List<Blog>\n" +
                "}\n"
        );
        assertHasXmlTarget("KotlinMapper class", getImplementationsAtCaret());
    }
}
