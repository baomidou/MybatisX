package com.baomidou.plugin.idea.mybatisx.kotlin;

import com.baomidou.plugin.idea.mybatisx.dom.model.Mapper;
import com.baomidou.plugin.idea.mybatisx.kotlin.smartjpa.KotlinMapperClassGenerateFactory;
import com.baomidou.plugin.idea.mybatisx.kotlin.util.KotlinPsiUtils;
import com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings;
import com.baomidou.plugin.idea.mybatisx.smartjpa.common.iftest.ConditionIfTestWrapper;
import com.baomidou.plugin.idea.mybatisx.smartjpa.component.mapping.EntityMappingHolder;
import com.baomidou.plugin.idea.mybatisx.smartjpa.component.mapping.EntityMappingResolverFactory;
import com.baomidou.plugin.idea.mybatisx.smartjpa.operate.generate.Generator;
import com.baomidou.plugin.idea.mybatisx.smartjpa.operate.generate.PlatformGenerator;
import com.baomidou.plugin.idea.mybatisx.smartjpa.operate.generate.PlatformSimpleGenerator;
import com.baomidou.plugin.idea.mybatisx.ui.SmartJpaAdvanceUI;
import com.baomidou.plugin.idea.mybatisx.util.MapperUtils;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.kotlin.psi.KtClass;
import org.junit.Test;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Tests {@code [MybatisX] Generate Mybatis Sql for Advance} availability,
 * {@code <if test>} XML generation, annotation generation, and Kotlin DTO creation.
 */
public class KotlinSmartJpaAdvanceTest extends BaseKotlinIntentionTest {

    @Test
    public void testAdvanceIntentionAvailability() {
        addMybatisAndPersistenceStubs();
        addKotlinBlogEntity();

        myFixture.configureByText("AdvanceMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatisplus.core.mapper.BaseMapper\n" +
                "import com.baomidou.mybatis3.domain.Blog\n\n" +
                "interface AdvanceMapper : BaseMapper<Blog> {\n" +
                "    selectByIdAndTitle<caret>\n" +
                "}\n");
        assertTrue("Expected Advance intention for bare identifier",
            findIntention(INTENTION_GENERATE_SQL_ADVANCE).isPresent());

        myFixture.configureByText("AdvanceFunMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatisplus.core.mapper.BaseMapper\n" +
                "import com.baomidou.mybatis3.domain.Blog\n\n" +
                "interface AdvanceFunMapper : BaseMapper<Blog> {\n" +
                "    fun selectByIdAndTitle<caret>\n" +
                "}\n");
        assertTrue("Expected Advance intention for incomplete fun syntax",
            findIntention(INTENTION_GENERATE_SQL_ADVANCE).isPresent());
    }

    @Test
    public void testAdvanceDynamicIfWhereXmlAndCustomKotlinDto() {
        addMybatisAndPersistenceStubs();
        addKotlinBlogEntity();

        PsiFile xmlFile = myFixture.configureByText("AdvanceDtoMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.baomidou.mybatis3.mapper.AdvanceDtoMapper\">\n" +
                "</mapper>\n");

        myFixture.configureByText("AdvanceDtoMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatisplus.core.mapper.BaseMapper\n" +
                "import com.baomidou.mybatis3.domain.Blog\n\n" +
                "interface AdvanceDtoMapper : BaseMapper<Blog> {\n" +
                "    selectByIdAndTitle<caret>\n" +
                "}\n");

        PsiElement element = KotlinPsiUtils.findElementAtCaret(myFixture.getFile(), myFixture.getEditor());
        assertNotNull(element);
        PsiElement statementElement = element.getParent();
        KtClass ktClass = PsiTreeUtil.getParentOfType(element, KtClass.class);
        assertNotNull(ktClass);
        PsiClass mapperClass = KotlinPsiUtils.toPsiClass(ktClass).orElseThrow();

        EntityMappingHolder holder = new EntityMappingResolverFactory(getProject()).searchEntity(mapperClass);
        PlatformGenerator platformGenerator = new PlatformSimpleGenerator().getPlatformGenerator(
            getProject(), statementElement, holder, "selectByIdAndTitle");

        Set<String> selectedFields = new HashSet<>();
        selectedFields.add("id");
        selectedFields.add("title");
        ConditionIfTestWrapper wrapper = new ConditionIfTestWrapper(
            getProject(),
            selectedFields,
            List.of("title", "age"),
            platformGenerator.getAllFields(),
            platformGenerator.getDefaultDateWord()
        );
        wrapper.setAllFields("title, age");
        wrapper.setResultMap("BlogTitleAgeMap");
        wrapper.setResultType(false);
        wrapper.setResultTypeClass("com.baomidou.mybatis3.domain.BlogTitleAgeDTO");
        wrapper.setGeneratorType(SmartJpaAdvanceUI.GeneratorEnum.MYBATIS_XML);
        wrapper.setDefaultDateList(Collections.emptyList());
        wrapper.setNewLine(3);

        Optional<Mapper> mapper = MapperUtils.findFirstMapper(getProject(), mapperClass);
        assertTrue(mapper.isPresent());
        wrapper.setMapper(mapper.get());

        KotlinMapperClassGenerateFactory factory = new KotlinMapperClassGenerateFactory(
            getProject(),
            myFixture.getEditor(),
            statementElement,
            "selectByIdAndTitle",
            mapperClass,
            platformGenerator.getParameter(),
            wrapper,
            platformGenerator.getReturn()
        );
        PsiMethod tempJavaMethod = factory.createTempJavaMethod();
        Generator generator = wrapper.getGenerator(factory);

        WriteCommandAction.runWriteCommandAction(getProject(), () ->
            platformGenerator.generateMapperXml(tempJavaMethod, wrapper, wrapper.getResultTxFields(), generator));

        String ktText = myFixture.getFile().getText();
        assertTrue("Expected custom DTO return type in Kotlin mapper, got:\n" + ktText,
            ktText.contains("fun selectByIdAndTitle(@Param(\"id\") id: Long?, @Param(\"title\") title: String?): List<BlogTitleAgeDTO>"));
        assertTrue("Expected import of generated DTO, got:\n" + ktText,
            ktText.contains("import com.baomidou.mybatis3.domain.BlogTitleAgeDTO"));

        String xmlText = xmlFile.getText();
        assertTrue("Expected <where> dynamic SQL in XML, got:\n" + xmlText,
            xmlText.contains("<where>"));
        assertTrue("Expected <if test=\"id != null\">, got:\n" + xmlText,
            xmlText.contains("<if test=\"id != null\">"));
        assertTrue("Expected <if test=\"title != null and title != ''\">, got:\n" + xmlText,
            xmlText.contains("<if test=\"title != null and title != ''\">"));
        assertTrue("Expected custom resultMap in XML, got:\n" + xmlText,
            xmlText.contains("<resultMap id=\"BlogTitleAgeMap\" type=\"com.baomidou.mybatis3.domain.BlogTitleAgeDTO\">"));

        VirtualFile dtoVirtualFile = myFixture.findFileInTempDir("com/baomidou/mybatis3/domain/BlogTitleAgeDTO.kt");
        assertNotNull("Expected BlogTitleAgeDTO.kt to be created", dtoVirtualFile);
        PsiFile dtoFile = PsiManager.getInstance(getProject()).findFile(dtoVirtualFile);
        assertNotNull("Expected PsiFile for BlogTitleAgeDTO.kt", dtoFile);
        String dtoText = dtoFile.getText();
        assertTrue("Expected Kotlin data class DTO, got:\n" + dtoText,
            dtoText.contains("data class BlogTitleAgeDTO("));
        assertTrue("Expected title property in DTO, got:\n" + dtoText,
            dtoText.contains("var title: String? = null"));
        assertTrue("Expected age property as Int? in DTO, got:\n" + dtoText,
            dtoText.contains("var age: Int? = null"));
    }

    @Test
    public void testAdvanceAnnotationGenerationInKotlinMapper() {
        addMybatisAndPersistenceStubs();
        addKotlinBlogEntity();

        myFixture.configureByText("AnnotAdvanceMapper.kt",
            "package com.baomidou.mybatis3.mapper\n\n" +
                "import com.baomidou.mybatisplus.core.mapper.BaseMapper\n" +
                "import com.baomidou.mybatis3.domain.Blog\n\n" +
                "interface AnnotAdvanceMapper : BaseMapper<Blog> {\n" +
                "    selectByTitle<caret>\n" +
                "}\n");

        PsiElement element = KotlinPsiUtils.findElementAtCaret(myFixture.getFile(), myFixture.getEditor());
        assertNotNull(element);
        PsiElement statementElement = element.getParent();
        KtClass ktClass = PsiTreeUtil.getParentOfType(element, KtClass.class);
        assertNotNull(ktClass);
        PsiClass mapperClass = KotlinPsiUtils.toPsiClass(ktClass).orElseThrow();

        EntityMappingHolder holder = new EntityMappingResolverFactory(getProject()).searchEntity(mapperClass);
        PlatformGenerator platformGenerator = new PlatformSimpleGenerator().getPlatformGenerator(
            getProject(), statementElement, holder, "selectByTitle");

        ConditionIfTestWrapper wrapper = new ConditionIfTestWrapper(
            getProject(),
            Set.of("title"),
            Collections.emptyList(),
            platformGenerator.getAllFields(),
            platformGenerator.getDefaultDateWord()
        );
        wrapper.setAllFields("id, title");
        wrapper.setResultType(true);
        wrapper.setResultTypeClass("com.baomidou.mybatis3.domain.Blog");
        wrapper.setGeneratorType(SmartJpaAdvanceUI.GeneratorEnum.MYBATIS_ANNOTATION);
        wrapper.setDefaultDateList(Collections.emptyList());
        wrapper.setNewLine(3);

        KotlinMapperClassGenerateFactory factory = new KotlinMapperClassGenerateFactory(
            getProject(),
            myFixture.getEditor(),
            statementElement,
            "selectByTitle",
            mapperClass,
            platformGenerator.getParameter(),
            wrapper,
            platformGenerator.getReturn()
        );
        PsiMethod tempJavaMethod = factory.createTempJavaMethod();
        Generator generator = wrapper.getGenerator(factory);

        WriteCommandAction.runWriteCommandAction(getProject(), () ->
            platformGenerator.generateMapperXml(tempJavaMethod, wrapper, wrapper.getResultTxFields(), generator));

        String ktText = myFixture.getFile().getText();
        assertTrue("Expected @Select import, got:\n" + ktText,
            ktText.contains("import org.apache.ibatis.annotations.Select"));
        assertTrue("Expected @Param import, got:\n" + ktText,
            ktText.contains("import org.apache.ibatis.annotations.Param"));
        assertTrue("Expected @Select annotation with JDK 17+ text block <script>, got:\n" + ktText,
            ktText.contains("@Select(")
                && ktText.contains("\"\"\"\n<script>")
                && ktText.contains("<if test=\"title != null and title != ''\">")
                && ktText.contains("\"\"\""));
        assertTrue("Expected Kotlin fun declaration, got:\n" + ktText,
            ktText.contains("fun selectByTitle(@Param(\"title\") title: String?): List<Blog>"));
    }

    @Test
    public void testAdvanceAnnotationGenerationBeforeJdk17InKotlinMapper() {
        MybatisXSettings settings = MybatisXSettings.getInstance();
        Boolean previous = settings.getUseJdk17TextBlock();
        settings.setUseJdk17TextBlock(Boolean.FALSE);
        try {
            addMybatisAndPersistenceStubs();
            addKotlinBlogEntity();

            myFixture.configureByText("AnnotAdvanceLegacyMapper.kt",
                "package com.baomidou.mybatis3.mapper\n\n" +
                    "import com.baomidou.mybatisplus.core.mapper.BaseMapper\n" +
                    "import com.baomidou.mybatis3.domain.Blog\n\n" +
                    "interface AnnotAdvanceLegacyMapper : BaseMapper<Blog> {\n" +
                    "    selectByTitle<caret>\n" +
                    "}\n");

            PsiElement element = KotlinPsiUtils.findElementAtCaret(myFixture.getFile(), myFixture.getEditor());
            assertNotNull(element);
            PsiElement statementElement = element.getParent();
            KtClass ktClass = PsiTreeUtil.getParentOfType(element, KtClass.class);
            assertNotNull(ktClass);
            PsiClass mapperClass = KotlinPsiUtils.toPsiClass(ktClass).orElseThrow();

            EntityMappingHolder holder = new EntityMappingResolverFactory(getProject()).searchEntity(mapperClass);
            PlatformGenerator platformGenerator = new PlatformSimpleGenerator().getPlatformGenerator(
                getProject(), statementElement, holder, "selectByTitle");

            ConditionIfTestWrapper wrapper = new ConditionIfTestWrapper(
                getProject(),
                Set.of("title"),
                Collections.emptyList(),
                platformGenerator.getAllFields(),
                platformGenerator.getDefaultDateWord()
            );
            wrapper.setAllFields("id, title");
            wrapper.setResultType(true);
            wrapper.setResultTypeClass("com.baomidou.mybatis3.domain.Blog");
            wrapper.setGeneratorType(SmartJpaAdvanceUI.GeneratorEnum.MYBATIS_ANNOTATION);
            wrapper.setDefaultDateList(Collections.emptyList());
            wrapper.setNewLine(3);

            KotlinMapperClassGenerateFactory factory = new KotlinMapperClassGenerateFactory(
                getProject(),
                myFixture.getEditor(),
                statementElement,
                "selectByTitle",
                mapperClass,
                platformGenerator.getParameter(),
                wrapper,
                platformGenerator.getReturn()
            );
            PsiMethod tempJavaMethod = factory.createTempJavaMethod();
            Generator generator = wrapper.getGenerator(factory);

            WriteCommandAction.runWriteCommandAction(getProject(), () ->
                platformGenerator.generateMapperXml(tempJavaMethod, wrapper, wrapper.getResultTxFields(), generator));

            String ktText = myFixture.getFile().getText();
            assertTrue("Expected @Select annotation with legacy <script> string concatenation, got:\n" + ktText,
                ktText.contains("@Select(")
                    && ktText.contains("\"<script>\"")
                    && ktText.contains("+ \"<if test=\\\"title != null and title != ''\\\">\""));
        } finally {
            settings.setUseJdk17TextBlock(previous);
        }
    }

    @Test
    public void testAdvanceOptionalModeTemporaryOverrideInKotlinMapper() {
        MybatisXSettings settings = MybatisXSettings.getInstance();
        Boolean previousOptional = settings.getJpaOptionalMode();
        settings.setJpaOptionalMode(Boolean.FALSE);
        try {
            addMybatisAndPersistenceStubs();
            addKotlinBlogEntity();

            myFixture.configureByText("OptionalAdvanceMapper.xml",
                "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                    "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                    "<mapper namespace=\"com.baomidou.mybatis3.mapper.OptionalAdvanceMapper\">\n" +
                    "</mapper>\n");

            myFixture.configureByText("OptionalAdvanceMapper.kt",
                "package com.baomidou.mybatis3.mapper\n\n" +
                    "import com.baomidou.mybatisplus.core.mapper.BaseMapper\n" +
                    "import com.baomidou.mybatis3.domain.Blog\n\n" +
                    "interface OptionalAdvanceMapper : BaseMapper<Blog> {\n" +
                    "    selectOneByIdAndTitle<caret>\n" +
                    "}\n");

            PsiElement element = KotlinPsiUtils.findElementAtCaret(myFixture.getFile(), myFixture.getEditor());
            assertNotNull(element);
            PsiElement statementElement = element.getParent();
            KtClass ktClass = PsiTreeUtil.getParentOfType(element, KtClass.class);
            assertNotNull(ktClass);
            PsiClass mapperClass = KotlinPsiUtils.toPsiClass(ktClass).orElseThrow();

            EntityMappingHolder holder = new EntityMappingResolverFactory(getProject()).searchEntity(mapperClass);
            PlatformGenerator platformGenerator = new PlatformSimpleGenerator().getPlatformGenerator(
                getProject(), statementElement, holder, "selectOneByIdAndTitle");

            ConditionIfTestWrapper wrapper = new ConditionIfTestWrapper(
                getProject(),
                Set.of("id"),
                List.of("title", "age"),
                platformGenerator.getAllFields(),
                platformGenerator.getDefaultDateWord()
            );
            wrapper.setAllFields("title, age");
            wrapper.setResultMap("BlogTitleAgeMap");
            wrapper.setResultType(false);
            wrapper.setResultTypeClass("com.baomidou.mybatis3.domain.BlogTitleAgeDTO");
            wrapper.setGeneratorType(SmartJpaAdvanceUI.GeneratorEnum.MYBATIS_XML);
            wrapper.setDefaultDateList(Collections.emptyList());
            wrapper.setNewLine(3);
            wrapper.setOptionalMode(true);

            Optional<Mapper> mapper = MapperUtils.findFirstMapper(getProject(), mapperClass);
            assertTrue(mapper.isPresent());
            wrapper.setMapper(mapper.get());

            KotlinMapperClassGenerateFactory factory = new KotlinMapperClassGenerateFactory(
                getProject(),
                myFixture.getEditor(),
                statementElement,
                "selectOneByIdAndTitle",
                mapperClass,
                platformGenerator.getParameter(),
                wrapper,
                platformGenerator.getReturn()
            );
            PsiMethod tempJavaMethod = factory.createTempJavaMethod();
            Generator generator = wrapper.getGenerator(factory);

            WriteCommandAction.runWriteCommandAction(getProject(), () ->
                platformGenerator.generateMapperXml(tempJavaMethod, wrapper, wrapper.getResultTxFields(), generator));

            String ktText = myFixture.getFile().getText();
            assertTrue("Expected Optional<BlogTitleAgeDTO> return in Kotlin mapper, got:\n" + ktText,
                ktText.contains("fun selectOneByIdAndTitle(@Param(\"id\") id: Long?, @Param(\"title\") title: String?): Optional<BlogTitleAgeDTO>"));
            assertTrue("Expected import java.util.Optional, got:\n" + ktText,
                ktText.contains("import java.util.Optional"));
            assertTrue("Expected import of DTO, got:\n" + ktText,
                ktText.contains("import com.baomidou.mybatis3.domain.BlogTitleAgeDTO"));
            assertFalse("Global JPA Optional mode must stay false",
                settings.isJpaOptionalMode());
        } finally {
            settings.setJpaOptionalMode(previousOptional);
        }
    }
}
