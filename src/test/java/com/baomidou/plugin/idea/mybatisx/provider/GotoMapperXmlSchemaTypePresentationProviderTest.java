package com.baomidou.plugin.idea.mybatisx.provider;

import com.intellij.psi.PsiElement;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.xml.XmlTag;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.junit.Test;

public class GotoMapperXmlSchemaTypePresentationProviderTest extends LightJavaCodeInsightFixtureTestCase {

    @Test
    public void testContainerTextWithDatabaseId() {
        myFixture.configureByText("MultiDataSourceMapper-mysql.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.baomidou.mybatis3.mapper.MultiDataSourceMapper\">\n" +
                "    <select id=\"selectByAge\" databaseId=\"mysql\" resultType=\"int\">\n" +
                "        SELECT COUNT(*) FROM t_blog WHERE age = #{age}\n" +
                "    </select>\n" +
                "</mapper>");

        PsiElement fileElement = myFixture.getFile().findElementAt(0);
        XmlTag selectTag = PsiTreeUtil.findChildOfType(fileElement instanceof XmlTag ? (XmlTag) fileElement : myFixture.getFile(), XmlTag.class);
        while (selectTag != null && !"select".equals(selectTag.getName())) {
            selectTag = PsiTreeUtil.findChildOfType(selectTag, XmlTag.class);
        }
        assertNotNull(selectTag);

        GotoMapperXmlSchemaTypePresentationProvider provider = new GotoMapperXmlSchemaTypePresentationProvider();
        var presentation = provider.getTargetPresentation(selectTag, false);
        assertNotNull(presentation);
        System.out.println("PRESENTATION: " + presentation);
    }
}
