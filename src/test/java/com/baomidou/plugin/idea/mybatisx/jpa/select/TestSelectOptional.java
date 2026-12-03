package com.baomidou.plugin.idea.mybatisx.jpa.select;

import com.baomidou.plugin.idea.mybatisx.dom.model.Mapper;
import com.baomidou.plugin.idea.mybatisx.jpa.BaseJpaTest;
import com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings;
import com.baomidou.plugin.idea.mybatisx.smartjpa.common.MapperClassGenerateFactory;
import com.baomidou.plugin.idea.mybatisx.smartjpa.common.iftest.ConditionIfTestWrapper;
import com.baomidou.plugin.idea.mybatisx.smartjpa.component.mapping.EntityMappingHolder;
import com.baomidou.plugin.idea.mybatisx.smartjpa.component.mapping.EntityMappingResolverFactory;
import com.baomidou.plugin.idea.mybatisx.smartjpa.operate.generate.Generator;
import com.baomidou.plugin.idea.mybatisx.smartjpa.operate.generate.PlatformGenerator;
import com.baomidou.plugin.idea.mybatisx.smartjpa.operate.generate.PlatformSimpleGenerator;
import com.baomidou.plugin.idea.mybatisx.ui.SmartJpaAdvanceUI;
import com.baomidou.plugin.idea.mybatisx.util.MapperUtils;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiTypeElement;
import com.intellij.psi.util.PsiTreeUtil;

import java.io.IOException;
import java.util.Collections;
import java.util.Optional;
import java.util.Set;

/**
 * Tests JPA Optional return mode for global settings and per-generation Advance overrides.
 */
public class TestSelectOptional extends BaseJpaTest {

    private Boolean previousOptionalMode;

    @Override
    public void setUp() throws Exception {
        super.setUp();
        previousOptionalMode = MybatisXSettings.getInstance().getJpaOptionalMode();
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            MybatisXSettings.getInstance().setJpaOptionalMode(previousOptionalMode);
        } finally {
            super.tearDown();
        }
    }

    public void testSelectOneDefaultDisabledReturnsEntity() throws IOException {
        MybatisXSettings.getInstance().setJpaOptionalMode(Boolean.FALSE);
        launchAction("selectOneById");

        PsiFile mapperFile = myFixture.getFile();
        String text = mapperFile.getText();
        assertTrue("Expected plain Blog return when JPA Optional mode is off, got:\n" + text,
            text.contains("Blog selectOneById(@Param(\"id\") Long id);"));
        assertFalse("Should not import java.util.Optional when mode is off, got:\n" + text,
            text.contains("import java.util.Optional;"));
    }

    public void testSelectOneGlobalEnabledReturnsOptionalAndKeepsListAndIntUnchanged() throws IOException {
        MybatisXSettings.getInstance().setJpaOptionalMode(Boolean.TRUE);
        launchAction("selectOneById");

        PsiFile mapperFile = myFixture.getFile();
        String text = mapperFile.getText();
        assertTrue("Expected Optional<Blog> return when JPA Optional mode is on, got:\n" + text,
            text.contains("Optional<Blog> selectOneById(@Param(\"id\") Long id);"));
        assertTrue("Expected java.util.Optional import, got:\n" + text,
            text.contains("import java.util.Optional;"));

        PsiFile xmlFile = myFixture.configureFromTempProjectFile("template/TipMapper.xml");
        String xmlText = xmlFile.getText();
        assertTrue("Expected XML select to keep resultMap=\"BaseResultMap\", got:\n" + xmlText,
            xmlText.contains("<select id=\"selectOneById\" resultMap=\"BaseResultMap\">"));

        // Collection query (selectById) should remain List<Blog>
        launchAction("selectById");
        String listMapperText = myFixture.getFile().getText();
        assertTrue("Expected List<Blog> for selectById even when Optional mode is on, got:\n" + listMapperText,
            listMapperText.contains("List<Blog> selectById(@Param(\"id\") Long id);"));
        assertFalse("Should not import Optional for List return, got:\n" + listMapperText,
            listMapperText.contains("import java.util.Optional;"));

        // Count query should remain int
        launchAction("countById");
        String countMapperText = myFixture.getFile().getText();
        assertTrue("Expected int for countById even when Optional mode is on, got:\n" + countMapperText,
            countMapperText.contains("int countById(@Param(\"id\") Long id);"));
        assertFalse("Should not import Optional for int return, got:\n" + countMapperText,
            countMapperText.contains("import java.util.Optional;"));
    }

    public void testAdvanceTemporaryOptionalOverrideDoesNotMutateGlobalSetting() {
        // Global OFF, temporary Advance ON with Annotation + custom DTO
        MybatisXSettings.getInstance().setJpaOptionalMode(Boolean.FALSE);
        String resultOn = runAdvanceSelectOne("selectOneById", true, SmartJpaAdvanceUI.GeneratorEnum.MYBATIS_ANNOTATION);
        assertTrue("Expected temporary Optional<Blog> return in Java mapper, got:\n" + resultOn,
            resultOn.contains("Optional<Blog> selectOneById(@Param(\"id\") Long id);"));
        assertTrue("Expected java.util.Optional import in Java mapper, got:\n" + resultOn,
            resultOn.contains("import java.util.Optional;"));
        assertFalse("Global JPA Optional mode must stay false after temporary Advance override",
            MybatisXSettings.getInstance().isJpaOptionalMode());

        // Global ON, temporary Advance OFF with XML
        MybatisXSettings.getInstance().setJpaOptionalMode(Boolean.TRUE);
        String resultOff = runAdvanceSelectOne("selectOneById", false, SmartJpaAdvanceUI.GeneratorEnum.MYBATIS_XML);
        assertTrue("Expected temporary plain Blog return when Advance overrides Optional to off, got:\n" + resultOff,
            resultOff.contains("Blog selectOneById(@Param(\"id\") Long id);"));
        assertFalse("Should not import Optional when Advance overrides Optional to off, got:\n" + resultOff,
            resultOff.contains("import java.util.Optional;"));
        assertTrue("Global JPA Optional mode must stay true after temporary Advance override",
            MybatisXSettings.getInstance().isJpaOptionalMode());
    }

    private String runAdvanceSelectOne(String tipName,
                                       boolean optionalMode,
                                       SmartJpaAdvanceUI.GeneratorEnum generatorType) {
        myFixture.configureByFiles("template/Blog.java", "template/TipMapper.xml");
        PsiFile mapperJava = myFixture.addFileToProject("template/TipMapper.java",
            "package template;\n\npublic interface TipMapper {\n    " + tipName + "<caret>\n}\n");
        myFixture.configureFromTempProjectFile("template/TipMapper.java");
        myFixture.openFileInEditor(mapperJava.getVirtualFile());

        PsiElement element = myFixture.getFile().findElementAt(myFixture.getCaretOffset() - 1);
        assertNotNull(element);
        PsiTypeElement statementElement = PsiTreeUtil.getParentOfType(element, PsiTypeElement.class);
        if (statementElement == null) {
            statementElement = PsiTreeUtil.getPrevSiblingOfType(element, PsiTypeElement.class);
        }
        assertNotNull(statementElement);
        PsiClass mapperClass = PsiTreeUtil.getParentOfType(statementElement, PsiClass.class);
        assertNotNull(mapperClass);

        EntityMappingHolder holder = new EntityMappingResolverFactory(getProject()).searchEntity(mapperClass);
        PlatformGenerator platformGenerator = new PlatformSimpleGenerator()
            .getPlatformGenerator(getProject(), element, holder, statementElement.getText());

        ConditionIfTestWrapper wrapper = new ConditionIfTestWrapper(
            getProject(),
            Set.of("id"),
            Collections.emptyList(),
            platformGenerator.getAllFields(),
            platformGenerator.getDefaultDateWord()
        );
        wrapper.setAllFields("id, title");
        wrapper.setResultMap("BaseResultMap");
        wrapper.setResultType(generatorType == SmartJpaAdvanceUI.GeneratorEnum.MYBATIS_ANNOTATION);
        wrapper.setResultTypeClass("template.Blog");
        wrapper.setGeneratorType(generatorType);
        wrapper.setDefaultDateList(Collections.emptyList());
        wrapper.setNewLine(3);
        wrapper.setOptionalMode(optionalMode);

        Optional<Mapper> mapper = MapperUtils.findFirstMapper(getProject(), mapperClass);
        mapper.ifPresent(wrapper::setMapper);

        MapperClassGenerateFactory factory = new MapperClassGenerateFactory(
            getProject(),
            myFixture.getEditor(),
            statementElement,
            mapperClass,
            platformGenerator.getParameter(),
            wrapper,
            platformGenerator.getReturn()
        );
        String newMethodString = factory.generateMethodStr(wrapper.getResultType());
        PsiMethod psiMethod = JavaPsiFacade.getInstance(getProject()).getElementFactory()
            .createMethodFromText(newMethodString, mapperClass);
        Generator generator = wrapper.getGenerator(factory);

        WriteCommandAction.runWriteCommandAction(getProject(), () ->
            platformGenerator.generateMapperXml(psiMethod, wrapper, wrapper.getResultTxFields(), generator));

        return myFixture.getFile().getText();
    }
}
