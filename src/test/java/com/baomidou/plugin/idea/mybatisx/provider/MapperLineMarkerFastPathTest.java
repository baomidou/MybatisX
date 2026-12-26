package com.baomidou.plugin.idea.mybatisx.provider;

import com.baomidou.plugin.idea.mybatisx.index.MybatisMapperXmlIndex;
import com.baomidou.plugin.idea.mybatisx.locator.MapperLocator;
import com.intellij.codeInsight.daemon.LineMarkerInfo;
import com.intellij.codeInsight.daemon.RelatedItemLineMarkerInfo;
import com.intellij.navigation.GotoRelatedItem;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiIdentifier;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.xml.XmlTag;
import com.intellij.psi.xml.XmlToken;
import com.intellij.psi.xml.XmlTokenType;
import com.intellij.testFramework.DumbModeTestUtils;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.junit.Test;

import java.util.Collection;
import java.util.List;
import java.util.Objects;

/**
 * 验证 Mapper/XML/Injection 小鸟跳转图标在 Fast Pass、懒加载、多目标、继承、内部类与 Dumb Mode 下的正确性。
 */
public class MapperLineMarkerFastPathTest extends LightJavaCodeInsightFixtureTestCase {

    @Test
    public void testJavaAndXmlFastPassLineMarkersAndLazyTargets() {
        PsiFile javaFile = myFixture.configureByText("UserMapper.java",
            "package com.demo.mapper;\n"
                + "public interface UserMapper {\n"
                + "    String findById(Long id);\n"
                + "    String missingMethod();\n"
                + "    default String helper() { return \"ok\"; }\n"
                + "}\n");

        PsiFile xmlFile = myFixture.configureByText("UserMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n"
                + "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n"
                + "<mapper namespace=\"com.demo.mapper.UserMapper\">\n"
                + "    <select id=\"findById\" resultType=\"string\">SELECT 'a'</select>\n"
                + "    <select id=\"orphanStatement\" resultType=\"string\">SELECT 'b'</select>\n"
                + "</mapper>");

        assertTrue(MybatisMapperXmlIndex.hasMapper(getProject(), "com.demo.mapper.UserMapper"));
        assertTrue(MybatisMapperXmlIndex.getAllMapperPackageNames(getProject()).contains("com.demo.mapper"));

        PsiClass mapperClass = PsiTreeUtil.findChildOfType(javaFile, PsiClass.class);
        assertNotNull(mapperClass);
        assertTrue(MapperLocator.getInstance(getProject()).process(mapperClass));

        MapperLineMarkerProvider javaProvider = new MapperLineMarkerProvider();
        // 仅锚定叶子 PsiIdentifier，复合 PsiClass 节点应直接返回 null
        assertNull(javaProvider.getLineMarkerInfo(mapperClass));

        PsiIdentifier classId = mapperClass.getNameIdentifier();
        assertNotNull(classId);
        LineMarkerInfo<?> classMarker = javaProvider.getLineMarkerInfo(classId);
        assertTrue("Expected RelatedItemLineMarkerInfo for mapper interface",
            classMarker instanceof RelatedItemLineMarkerInfo<?>);
        Collection<? extends GotoRelatedItem> classItems =
            ((RelatedItemLineMarkerInfo<?>) classMarker).createGotoRelatedItems();
        assertEquals(1, classItems.size());
        assertTrue(classItems.iterator().next().getElement() instanceof XmlTag);

        PsiMethod findById = mapperClass.findMethodsByName("findById", false)[0];
        PsiIdentifier findByIdName = Objects.requireNonNull(findById.getNameIdentifier());
        LineMarkerInfo<?> methodMarker = javaProvider.getLineMarkerInfo(findByIdName);
        assertTrue("Expected RelatedItemLineMarkerInfo for findById",
            methodMarker instanceof RelatedItemLineMarkerInfo<?>);
        Collection<? extends GotoRelatedItem> methodItems =
            ((RelatedItemLineMarkerInfo<?>) methodMarker).createGotoRelatedItems();
        assertEquals(1, methodItems.size());
        PsiElement xmlTarget = methodItems.iterator().next().getElement();
        assertTrue(xmlTarget instanceof XmlTag && "findById".equals(((XmlTag) xmlTarget).getAttributeValue("id")));

        PsiMethod missing = mapperClass.findMethodsByName("missingMethod", false)[0];
        PsiIdentifier missingName = Objects.requireNonNull(missing.getNameIdentifier());
        assertNull(javaProvider.getLineMarkerInfo(missingName));

        PsiMethod helper = mapperClass.findMethodsByName("helper", false)[0];
        assertNull(javaProvider.getLineMarkerInfo(Objects.requireNonNull(helper.getNameIdentifier())));

        // 验证 XML -> Java Fast Pass
        StatementLineMarkerProvider xmlProvider = new StatementLineMarkerProvider();
        List<XmlToken> nameTokens = PsiTreeUtil.findChildrenOfType(xmlFile, XmlToken.class).stream()
            .filter(t -> t.getTokenType() == XmlTokenType.XML_NAME)
            .toList();

        int matchedMarkers = 0;
        for (XmlToken token : nameTokens) {
            LineMarkerInfo<?> info = xmlProvider.getLineMarkerInfo(token);
            if (info != null) {
                matchedMarkers++;
                assertTrue(info instanceof RelatedItemLineMarkerInfo<?>);
            }
        }
        // <mapper> 和 <select id="findById"> 应命中 2 个小鸟，orphanStatement 和闭合标签不应命中
        assertEquals(2, matchedMarkers);

        // 验证 Dumb Mode 期间凭借热缓存依然能秒出小鸟且不抛出 IndexNotReadyException
        DumbModeTestUtils.runInDumbModeSynchronously(getProject(), () -> {
            assertNotNull("Expected mapper class marker in dumb mode",
                javaProvider.getLineMarkerInfo(classId));
            assertNotNull("Expected mapper method marker in dumb mode",
                javaProvider.getLineMarkerInfo(findByIdName));
            assertNull("Missing method must not show marker in dumb mode",
                javaProvider.getLineMarkerInfo(missingName));

            int dumbXmlMarkers = 0;
            for (XmlToken token : nameTokens) {
                if (xmlProvider.getLineMarkerInfo(token) != null) {
                    dumbXmlMarkers++;
                }
            }
            assertEquals("Expected mapper & statement markers in dumb mode", 2, dumbXmlMarkers);
        });
    }

    @Test
    public void testInheritedParentMethodAndInjectionLineMarkerFastPass() {
        myFixture.addClass("package org.springframework.beans.factory.annotation;\npublic @interface Autowired {}");

        PsiFile baseFile = myFixture.configureByText("BaseDao.java",
            "package com.demo.mapper;\n"
                + "public interface BaseDao {\n"
                + "    int countAll();\n"
                + "}\n");
        myFixture.configureByText("SubDao.java",
            "package com.demo.mapper;\n"
                + "public interface SubDao extends BaseDao {}\n");
        myFixture.configureByText("SubDao.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n"
                + "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n"
                + "<mapper namespace=\"com.demo.mapper.SubDao\">\n"
                + "    <select id=\"countAll\" resultType=\"int\">SELECT 1</select>\n"
                + "</mapper>");
        PsiFile serviceFile = myFixture.configureByText("DemoService.java",
            "package com.demo.service;\n"
                + "import com.demo.mapper.SubDao;\n"
                + "import org.springframework.beans.factory.annotation.Autowired;\n"
                + "public class DemoService {\n"
                + "    @Autowired\n"
                + "    private SubDao subDao;\n"
                + "}\n");

        // 父接口方法跳转到子接口 XML
        PsiClass baseClass = PsiTreeUtil.findChildOfType(baseFile, PsiClass.class);
        assertNotNull(baseClass);
        PsiMethod countAll = baseClass.findMethodsByName("countAll", false)[0];
        MapperLineMarkerProvider mapperProvider = new MapperLineMarkerProvider();
        LineMarkerInfo<?> parentMethodMarker = mapperProvider.getLineMarkerInfo(Objects.requireNonNull(countAll.getNameIdentifier()));
        assertTrue(parentMethodMarker instanceof RelatedItemLineMarkerInfo<?>);
        Collection<? extends GotoRelatedItem> items =
            ((RelatedItemLineMarkerInfo<?>) parentMethodMarker).createGotoRelatedItems();
        assertEquals(1, items.size());

        // Service 注入字段 Fast Pass 小鸟
        PsiField subDaoField = PsiTreeUtil.findChildOfType(serviceFile, PsiField.class);
        assertNotNull(subDaoField);
        InjectionLineMarkerProvider injectionProvider = new InjectionLineMarkerProvider();
        assertNull(injectionProvider.getLineMarkerInfo(subDaoField));
        LineMarkerInfo<?> fieldMarker = injectionProvider.getLineMarkerInfo(Objects.requireNonNull(subDaoField.getNameIdentifier()));
        assertTrue(fieldMarker instanceof RelatedItemLineMarkerInfo<?>);
    }
}
