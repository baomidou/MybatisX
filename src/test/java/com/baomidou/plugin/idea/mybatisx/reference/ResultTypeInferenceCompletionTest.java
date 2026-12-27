package com.baomidou.plugin.idea.mybatisx.reference;

import com.baomidou.plugin.idea.mybatisx.inspection.MapperMethodInspection;
import com.baomidou.plugin.idea.mybatisx.setting.config.AbstractStatementGenerator;
import com.baomidou.plugin.idea.mybatisx.util.SelectResultTypeResolver;
import com.intellij.codeInsight.completion.CompletionType;
import com.intellij.codeInsight.daemon.impl.HighlightInfo;
import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.codeInsight.lookup.LookupElementPresentation;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiMethod;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.jetbrains.annotations.NotNull;
import org.junit.Test;

import static org.junit.Assert.assertNotEquals;

import java.util.List;
import java.util.Optional;

/**
 * Tests {@code resultType} inference and completion from bound Mapper method return types,
 * covering direct POJOs, {@code List}/{@code Set}/{@code Collection}/{@code Optional}/{@code IPage}/
 * {@code Cursor}/arrays, {@code Map} with and without {@code @MapKey}, {@code List<Map<...>>},
 * raw/wildcard collections, generic super-mappers, nested classes, {@code ResultHandler},
 * linked {@code <resultMap type="...">}, and {@link MapperMethodInspection}.
 */
public class ResultTypeInferenceCompletionTest extends LightJavaCodeInsightFixtureTestCase {

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return JAVA_17;
    }

    private void addMybatisStubs() {
        myFixture.addClass(
            "package org.apache.ibatis.annotations;\n" +
                "import java.lang.annotation.*;\n" +
                "@Retention(RetentionPolicy.RUNTIME)\n" +
                "@Target(ElementType.METHOD)\n" +
                "public @interface MapKey { String value(); }\n"
        );
        myFixture.addClass(
            "package org.apache.ibatis.type;\n" +
                "import java.lang.annotation.*;\n" +
                "@Retention(RetentionPolicy.RUNTIME)\n" +
                "@Target(ElementType.TYPE)\n" +
                "public @interface Alias { String value(); }\n"
        );
        myFixture.addClass(
            "package org.apache.ibatis.cursor;\n" +
                "public interface Cursor<T> extends java.lang.Iterable<T> {}\n"
        );
        myFixture.addClass(
            "package org.apache.ibatis.session;\n" +
                "public interface ResultHandler<T> {}\n"
        );
        myFixture.addClass(
            "package com.baomidou.mybatisplus.core.metadata;\n" +
                "public interface IPage<T> {}\n"
        );
    }

    private void addVoClasses() {
        myFixture.addClass(
            "package com.dtb.sdc.module.retail.controller.admin.code.vo;\n" +
                "public class ProductTraceTagRespVO {\n" +
                "    private String epc;\n" +
                "    private String tagUid;\n" +
                "}\n"
        );
        myFixture.addClass(
            "package com.dtb.sdc.module.retail.controller.admin.code.vo;\n" +
                "public class TagSummary {\n" +
                "    private String skuCode;\n" +
                "}\n"
        );
        myFixture.addClass(
            "package com.dtb.sdc.module.retail.controller.admin.code.vo;\n" +
                "public class OtherBoxVO {\n" +
                "    private Long id;\n" +
                "}\n"
        );
    }

    @Test
    public void testListVoCompletionWithEmptyAndVoPrefix() {
        addMybatisStubs();
        addVoClasses();

        myFixture.addClass(
            "package com.dtb.sdc.module.retail.dal.mysql.code;\n" +
                "import com.dtb.sdc.module.retail.controller.admin.code.vo.ProductTraceTagRespVO;\n" +
                "import java.util.List;\n" +
                "public interface ProductTraceMapper {\n" +
                "    List<ProductTraceTagRespVO> selectTagsBySkuCode(String skuCode);\n" +
                "}\n"
        );

        String fqn = "com.dtb.sdc.module.retail.controller.admin.code.vo.ProductTraceTagRespVO";

        // 1. Empty prefix: inferred VO ranks #1
        myFixture.configureByText("ProductTraceMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.dtb.sdc.module.retail.dal.mysql.code.ProductTraceMapper\">\n" +
                "    <select id=\"selectTagsBySkuCode\" resultType=\"<caret>\">\n" +
                "        SELECT 1\n" +
                "    </select>\n" +
                "</mapper>");

        LookupElement[] emptyElements = myFixture.completeBasic();
        assertNotNull(emptyElements);
        assertTrue("Expected completion items", emptyElements.length > 0);
        assertEquals("Inferred List element VO should rank #1", fqn, emptyElements[0].getLookupString());

        LookupElementPresentation pres = new LookupElementPresentation();
        emptyElements[0].renderElement(pres);
        assertEquals("ProductTraceTagRespVO", pres.getItemText());
        assertNotNull(pres.getTypeText());
        assertTrue("Type text should show source return type, got: " + pres.getTypeText(),
            pres.getTypeText().contains("List<ProductTraceTagRespVO>"));

        // 2. Typing "vo" (exact screenshot scenario): inferred VO ranks #1 above other project *VO classes
        myFixture.configureByText("ProductTraceMapperVo.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.dtb.sdc.module.retail.dal.mysql.code.ProductTraceMapper\">\n" +
                "    <select id=\"selectTagsBySkuCode\" resultType=\"vo<caret>\">\n" +
                "        SELECT 1\n" +
                "    </select>\n" +
                "</mapper>");

        LookupElement[] voElements = myFixture.completeBasic();
        assertNotNull(voElements);
        assertTrue("Expected multiple *VO suggestions", voElements.length >= 2);
        assertEquals("Inferred return type VO should rank #1 for prefix 'vo'", fqn, voElements[0].getLookupString());

        myFixture.getLookup().setCurrentItem(voElements[0]);
        myFixture.finishLookup('\n');
        String textAfter = myFixture.getFile().getText();
        assertTrue("Expected full FQN inserted cleanly, got:\n" + textAfter,
            textAfter.contains("resultType=\"" + fqn + "\""));
    }

    @Test
    public void testVoPrefixMatchesPackageSegmentWhenClassNameHasNoVo() {
        addMybatisStubs();
        addVoClasses();

        myFixture.addClass(
            "package com.dtb.sdc.module.retail.dal.mysql.code;\n" +
                "import com.dtb.sdc.module.retail.controller.admin.code.vo.TagSummary;\n" +
                "import java.util.List;\n" +
                "public interface SummaryMapper {\n" +
                "    List<TagSummary> selectSummaries();\n" +
                "}\n"
        );

        String fqn = "com.dtb.sdc.module.retail.controller.admin.code.vo.TagSummary";
        myFixture.configureByText("SummaryMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.dtb.sdc.module.retail.dal.mysql.code.SummaryMapper\">\n" +
                "    <select id=\"selectSummaries\" resultType=\"vo<caret>\">\n" +
                "        SELECT 1\n" +
                "    </select>\n" +
                "</mapper>");

        LookupElement[] elements = myFixture.completeBasic();
        assertNotNull(elements);
        assertTrue("Expected inferred TagSummary to match package segment 'vo'", elements.length > 0);
        assertEquals(fqn, elements[0].getLookupString());
    }

    @Test
    public void testDottedPrefixReplacesEntireAttributeWithoutDuplication() {
        addMybatisStubs();
        addVoClasses();

        myFixture.addClass(
            "package com.dtb.sdc.module.retail.dal.mysql.code;\n" +
                "import com.dtb.sdc.module.retail.controller.admin.code.vo.ProductTraceTagRespVO;\n" +
                "import java.util.List;\n" +
                "public interface DottedMapper {\n" +
                "    List<ProductTraceTagRespVO> selectTags();\n" +
                "}\n"
        );

        String fqn = "com.dtb.sdc.module.retail.controller.admin.code.vo.ProductTraceTagRespVO";
        myFixture.configureByText("DottedMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.dtb.sdc.module.retail.dal.mysql.code.DottedMapper\">\n" +
                "    <select id=\"selectTags\" resultType=\"com.dtb.vo<caret>\">\n" +
                "        SELECT 1\n" +
                "    </select>\n" +
                "</mapper>");

        LookupElement[] elements = myFixture.completeBasic();
        if (elements != null && elements.length > 0) {
            assertEquals(fqn, elements[0].getLookupString());
            myFixture.getLookup().setCurrentItem(elements[0]);
            myFixture.finishLookup('\n');
        }
        String text = myFixture.getFile().getText();
        assertTrue("Expected clean full FQN without duplicated package prefix, got:\n" + text,
            text.contains("resultType=\"" + fqn + "\""));
        assertFalse("Must not duplicate com.dtb prefix", text.contains("com.dtb.com.dtb"));
    }

    @Test
    public void testListOfMapAndConcreteMapSubtypesInference() {
        addMybatisStubs();

        myFixture.addClass(
            "package com.example.mapper;\n" +
                "import java.util.*;\n" +
                "public interface MapListMapper {\n" +
                "    List<Map<String, Object>> selectMapList();\n" +
                "    List<HashMap<String, Object>> selectHashMapList();\n" +
                "    List<LinkedHashMap<String, Object>> selectLinkedMapList();\n" +
                "}\n"
        );

        // 1. List<Map<String, Object>> with empty prefix -> java.util.Map & map at top, never java.util.List
        myFixture.configureByText("MapListMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.example.mapper.MapListMapper\">\n" +
                "    <select id=\"selectMapList\" resultType=\"<caret>\">SELECT 1</select>\n" +
                "</mapper>");

        LookupElement[] elements = myFixture.completeBasic();
        assertNotNull(elements);
        assertTrue(elements.length >= 2);
        assertEquals("java.util.Map", elements[0].getLookupString());
        assertEquals("map", elements[1].getLookupString());
        assertNotEquals("Must never rank java.util.List as inferred resultType", "java.util.List", elements[0].getLookupString());

        // 2. List<Map<String, Object>> with exact lowercase prefix "map" -> "map" ranks #1
        myFixture.configureByText("MapListMapperExact.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.example.mapper.MapListMapper\">\n" +
                "    <select id=\"selectMapList\" resultType=\"map<caret>\">SELECT 1</select>\n" +
                "</mapper>");

        LookupElement[] mapElements = myFixture.completeBasic();
        assertNotNull(mapElements);
        assertTrue(mapElements.length >= 2);
        assertEquals("map", mapElements[0].getLookupString());
        assertEquals("java.util.Map", mapElements[1].getLookupString());

        // 3. List<HashMap<String, Object>> -> java.util.HashMap & hashmap
        myFixture.configureByText("HashMapListMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.example.mapper.MapListMapper\">\n" +
                "    <select id=\"selectHashMapList\" resultType=\"<caret>\">SELECT 1</select>\n" +
                "</mapper>");

        LookupElement[] hashMapElements = myFixture.completeBasic();
        assertNotNull(hashMapElements);
        assertEquals("java.util.HashMap", hashMapElements[0].getLookupString());
        assertEquals("hashmap", hashMapElements[1].getLookupString());

        // 4. List<LinkedHashMap<String, Object>> -> java.util.LinkedHashMap (no wrong 'map' alias at #2)
        myFixture.configureByText("LinkedMapListMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.example.mapper.MapListMapper\">\n" +
                "    <select id=\"selectLinkedMapList\" resultType=\"<caret>\">SELECT 1</select>\n" +
                "</mapper>");

        LookupElement[] linkedElements = myFixture.completeBasic();
        assertNotNull(linkedElements);
        assertEquals("java.util.LinkedHashMap", linkedElements[0].getLookupString());
    }

    @Test
    public void testTopLevelMapWithAndWithoutMapKey() {
        addMybatisStubs();
        addVoClasses();

        myFixture.addClass(
            "package com.example.mapper;\n" +
                "import com.dtb.sdc.module.retail.controller.admin.code.vo.ProductTraceTagRespVO;\n" +
                "import org.apache.ibatis.annotations.MapKey;\n" +
                "import java.util.*;\n" +
                "public interface MapReturnMapper {\n" +
                "    Map<String, Object> selectSingleRowMap();\n" +
                "    LinkedHashMap<String, Object> selectSingleOrderedMap();\n" +
                "    @MapKey(\"epc\") Map<String, ProductTraceTagRespVO> selectVoMapWithMapKey();\n" +
                "    @MapKey(\"id\") Map<Long, Map<String, Object>> selectNestedMapWithMapKey();\n" +
                "    Map<String, ProductTraceTagRespVO> selectVoMapWithoutMapKey();\n" +
                "}\n"
        );

        String voFqn = "com.dtb.sdc.module.retail.controller.admin.code.vo.ProductTraceTagRespVO";

        // 1. Single-row Map<String, Object> (no @MapKey) -> java.util.Map & map
        myFixture.configureByText("MapReturn1.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.example.mapper.MapReturnMapper\">\n" +
                "    <select id=\"selectSingleRowMap\" resultType=\"<caret>\">SELECT 1</select>\n" +
                "</mapper>");
        LookupElement[] r1 = myFixture.completeBasic();
        assertNotNull(r1);
        assertEquals("java.util.Map", r1[0].getLookupString());
        assertEquals("map", r1[1].getLookupString());

        // 2. @MapKey Map<String, ProductTraceTagRespVO> -> infers ProductTraceTagRespVO, NOT java.util.Map
        myFixture.configureByText("MapReturn2.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.example.mapper.MapReturnMapper\">\n" +
                "    <select id=\"selectVoMapWithMapKey\" resultType=\"<caret>\">SELECT 1</select>\n" +
                "</mapper>");
        LookupElement[] r2 = myFixture.completeBasic();
        assertNotNull(r2);
        assertEquals(voFqn, r2[0].getLookupString());

        // 3. @MapKey Map<Long, Map<String, Object>> -> infers java.util.Map & map
        myFixture.configureByText("MapReturn3.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.example.mapper.MapReturnMapper\">\n" +
                "    <select id=\"selectNestedMapWithMapKey\" resultType=\"<caret>\">SELECT 1</select>\n" +
                "</mapper>");
        LookupElement[] r3 = myFixture.completeBasic();
        assertNotNull(r3);
        assertEquals("java.util.Map", r3[0].getLookupString());
        assertEquals("map", r3[1].getLookupString());

        // 4. Map<String, ProductTraceTagRespVO> without @MapKey -> primary is Map, secondary is VO (for typing "vo")
        myFixture.configureByText("MapReturn4.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.example.mapper.MapReturnMapper\">\n" +
                "    <select id=\"selectVoMapWithoutMapKey\" resultType=\"<caret>\">SELECT 1</select>\n" +
                "</mapper>");
        LookupElement[] r4 = myFixture.completeBasic();
        assertNotNull(r4);
        assertEquals("java.util.Map", r4[0].getLookupString());
        assertEquals("map", r4[1].getLookupString());
        assertEquals(voFqn, r4[2].getLookupString());
        LookupElementPresentation secondaryPres = new LookupElementPresentation();
        r4[2].renderElement(secondaryPres);
        assertNotNull(secondaryPres.getTypeText());
        assertTrue("Secondary Map value hint should mention @MapKey, got: " + secondaryPres.getTypeText(),
            secondaryPres.getTypeText().contains("@MapKey"));

        // And typing "vo" still ranks the secondary VO candidate #1
        myFixture.configureByText("MapReturn5.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.example.mapper.MapReturnMapper\">\n" +
                "    <select id=\"selectVoMapWithoutMapKey\" resultType=\"vo<caret>\">SELECT 1</select>\n" +
                "</mapper>");
        LookupElement[] r5 = myFixture.completeBasic();
        assertNotNull(r5);
        assertEquals(voFqn, r5[0].getLookupString());
    }

    @Test
    public void testAllResolverEdgeCases() {
        addMybatisStubs();
        addVoClasses();

        myFixture.addClass(
            "package com.example.domain;\n" +
                "public class CustomGenericBean<T> { private T payload; }\n"
        );
        myFixture.addClass(
            "package com.example.domain;\n" +
                "import com.dtb.sdc.module.retail.controller.admin.code.vo.ProductTraceTagRespVO;\n" +
                "import java.util.ArrayList;\n" +
                "public class CustomTagList extends ArrayList<ProductTraceTagRespVO> {}\n"
        );
        myFixture.addClass(
            "package com.example.domain;\n" +
                "import com.dtb.sdc.module.retail.controller.admin.code.vo.ProductTraceTagRespVO;\n" +
                "import java.util.HashMap;\n" +
                "public class CustomTagMap extends HashMap<Long, ProductTraceTagRespVO> {}\n"
        );
        myFixture.addClass(
            "package com.example.domain;\n" +
                "public class OuterModel {\n" +
                "    public static class InnerVO { private String code; }\n" +
                "}\n"
        );

        PsiClass mapperClass = myFixture.addClass(
            "package com.example.mapper;\n" +
                "import com.baomidou.mybatisplus.core.metadata.IPage;\n" +
                "import com.dtb.sdc.module.retail.controller.admin.code.vo.ProductTraceTagRespVO;\n" +
                "import com.example.domain.*;\n" +
                "import org.apache.ibatis.annotations.MapKey;\n" +
                "import org.apache.ibatis.cursor.Cursor;\n" +
                "import org.apache.ibatis.session.ResultHandler;\n" +
                "import java.util.*;\n" +
                "public interface EdgeCaseMapper {\n" +
                "    List selectRawList();\n" +
                "    List<?> selectWildcardList();\n" +
                "    List<? extends ProductTraceTagRespVO> selectExtendsList();\n" +
                "    List<? super ProductTraceTagRespVO> selectSuperList();\n" +
                "    List<List<String>> selectNestedList();\n" +
                "    Set<ProductTraceTagRespVO> selectSet();\n" +
                "    Collection<ProductTraceTagRespVO> selectCollection();\n" +
                "    Optional<ProductTraceTagRespVO> selectOptionalVo();\n" +
                "    Optional<Map<String, Object>> selectOptionalMap();\n" +
                "    IPage<ProductTraceTagRespVO> selectPageVo();\n" +
                "    IPage<Map<String, Object>> selectPageMap();\n" +
                "    Cursor<ProductTraceTagRespVO> selectCursorVo();\n" +
                "    ProductTraceTagRespVO[] selectVoArray();\n" +
                "    Map<String, Object>[] selectMapArray();\n" +
                "    byte[] selectBlob();\n" +
                "    void streamTags(ResultHandler<ProductTraceTagRespVO> handler);\n" +
                "    void selectNothing();\n" +
                "    int countTags();\n" +
                "    CustomGenericBean<String> selectGenericBean();\n" +
                "    CustomTagList selectCustomTagList();\n" +
                "    @MapKey(\"id\") CustomTagMap selectCustomTagMap();\n" +
                "    @MapKey(\"id\") Map selectRawMapWithMapKey();\n" +
                "    @MapKey(\"id\") Map<Long, ?> selectWildcardMapWithMapKey();\n" +
                "    @MapKey(\"id\") Map<Long, ? extends ProductTraceTagRespVO> selectExtendsMapWithMapKey();\n" +
                "    List<OuterModel.InnerVO> selectInnerVoList();\n" +
                "}\n"
        );

        String voFqn = "com.dtb.sdc.module.retail.controller.admin.code.vo.ProductTraceTagRespVO";

        assertInferredPrimary(mapperClass, "selectRawList", null);
        assertInferredPrimary(mapperClass, "selectWildcardList", null);
        assertInferredPrimary(mapperClass, "selectExtendsList", voFqn);
        assertInferredPrimary(mapperClass, "selectSuperList", null);
        assertInferredPrimary(mapperClass, "selectNestedList", null);
        assertInferredPrimary(mapperClass, "selectSet", voFqn);
        assertInferredPrimary(mapperClass, "selectCollection", voFqn);
        assertInferredPrimary(mapperClass, "selectOptionalVo", voFqn);
        assertInferredPrimary(mapperClass, "selectOptionalMap", "java.util.Map");
        assertInferredPrimary(mapperClass, "selectPageVo", voFqn);
        assertInferredPrimary(mapperClass, "selectPageMap", "java.util.Map");
        assertInferredPrimary(mapperClass, "selectCursorVo", voFqn);
        assertInferredPrimary(mapperClass, "selectVoArray", voFqn);
        assertInferredPrimary(mapperClass, "selectMapArray", "java.util.Map");
        assertInferredPrimary(mapperClass, "selectBlob", null);
        assertInferredPrimary(mapperClass, "streamTags", voFqn);
        assertInferredPrimary(mapperClass, "selectNothing", null);
        assertInferredPrimary(mapperClass, "countTags", "java.lang.Integer");
        assertInferredPrimary(mapperClass, "selectGenericBean", "com.example.domain.CustomGenericBean");
        assertInferredPrimary(mapperClass, "selectCustomTagList", voFqn);
        assertInferredPrimary(mapperClass, "selectCustomTagMap", voFqn);
        assertInferredPrimary(mapperClass, "selectRawMapWithMapKey", null);
        assertInferredPrimary(mapperClass, "selectWildcardMapWithMapKey", null);
        assertInferredPrimary(mapperClass, "selectExtendsMapWithMapKey", voFqn);
        assertInferredPrimary(mapperClass, "selectInnerVoList", "com.example.domain.OuterModel.InnerVO");

        // Verify nested class uses JVM binary name OuterModel$InnerVO for XML insertion
        PsiMethod innerMethod = mapperClass.findMethodsByName("selectInnerVoList", false)[0];
        List<SelectResultTypeResolver.InferredResultType> innerInferred =
            SelectResultTypeResolver.inferResultTypes(innerMethod, mapperClass);
        assertEquals(1, innerInferred.size());
        assertEquals("com.example.domain.OuterModel$InnerVO", innerInferred.get(0).insertQualifiedName());
    }

    @Test
    public void testInheritedGenericMapperSubstitution() {
        addMybatisStubs();
        addVoClasses();

        myFixture.addClass(
            "package com.example.mapper;\n" +
                "import org.apache.ibatis.annotations.MapKey;\n" +
                "import java.util.*;\n" +
                "public interface BaseGenericMapper<T> {\n" +
                "    List<T> selectAllItems();\n" +
                "    @MapKey(\"epc\") Map<String, T> selectItemMap();\n" +
                "}\n"
        );
        myFixture.addClass(
            "package com.example.mapper;\n" +
                "import com.dtb.sdc.module.retail.controller.admin.code.vo.ProductTraceTagRespVO;\n" +
                "public interface ChildTagMapper extends BaseGenericMapper<ProductTraceTagRespVO> {}\n"
        );

        String voFqn = "com.dtb.sdc.module.retail.controller.admin.code.vo.ProductTraceTagRespVO";

        myFixture.configureByText("ChildTagMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.example.mapper.ChildTagMapper\">\n" +
                "    <select id=\"selectAllItems\" resultType=\"<caret>\">SELECT 1</select>\n" +
                "</mapper>");
        LookupElement[] e1 = myFixture.completeBasic();
        assertNotNull(e1);
        assertEquals(voFqn, e1[0].getLookupString());

        myFixture.configureByText("ChildTagMapperMap.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.example.mapper.ChildTagMapper\">\n" +
                "    <select id=\"selectItemMap\" resultType=\"<caret>\">SELECT 1</select>\n" +
                "</mapper>");
        LookupElement[] e2 = myFixture.completeBasic();
        assertNotNull(e2);
        assertEquals(voFqn, e2[0].getLookupString());
    }

    @Test
    public void testResultMapTypeInfersFromReferencingSelectAndSmartCompletion() {
        addMybatisStubs();
        addVoClasses();

        myFixture.addClass(
            "package com.example.mapper;\n" +
                "import com.dtb.sdc.module.retail.controller.admin.code.vo.ProductTraceTagRespVO;\n" +
                "import java.util.List;\n" +
                "public interface ResultMapInferMapper {\n" +
                "    List<ProductTraceTagRespVO> selectTags();\n" +
                "}\n"
        );

        String voFqn = "com.dtb.sdc.module.retail.controller.admin.code.vo.ProductTraceTagRespVO";

        myFixture.configureByText("ResultMapInferMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.example.mapper.ResultMapInferMapper\">\n" +
                "    <resultMap id=\"TagResultMap\" type=\"<caret>\">\n" +
                "    </resultMap>\n" +
                "    <select id=\"selectTags\" resultMap=\"TagResultMap\">\n" +
                "        SELECT 1\n" +
                "    </select>\n" +
                "</mapper>");

        LookupElement[] elements = myFixture.completeBasic();
        assertNotNull(elements);
        assertEquals(voFqn, elements[0].getLookupString());

        // Smart completion (Ctrl+Shift+Space) on <select resultType=""> returns only inferred return type
        myFixture.configureByText("SmartResultType.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.example.mapper.ResultMapInferMapper\">\n" +
                "    <select id=\"selectTags\" resultType=\"<caret>\">SELECT 1</select>\n" +
                "</mapper>");

        LookupElement[] smartElements = myFixture.complete(CompletionType.SMART);
        if (smartElements != null) {
            assertEquals(1, smartElements.length);
            assertEquals(voFqn, smartElements[0].getLookupString());
            myFixture.finishLookup('\n');
        }
        String afterSmart = myFixture.getFile().getText();
        assertTrue("Smart completion with single inferred type should insert FQN, got:\n" + afterSmart,
            afterSmart.contains("resultType=\"" + voFqn + "\""));
    }

    @Test
    public void testShortNameProjectClassFallbackWhenMethodMissing() {
        addMybatisStubs();
        addVoClasses();

        myFixture.addClass(
            "package com.example.mapper;\n" +
                "public interface EmptyMapper {}\n"
        );

        myFixture.configureByText("EmptyMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.example.mapper.EmptyMapper\">\n" +
                "    <select id=\"notYetDeclared\" resultType=\"vo<caret>\">SELECT 1</select>\n" +
                "</mapper>");

        myFixture.completeBasic();
        List<String> strings = myFixture.getLookupElementStrings();
        assertNotNull(strings);
        assertContainsElements(strings,
            "com.dtb.sdc.module.retail.controller.admin.code.vo.ProductTraceTagRespVO",
            "com.dtb.sdc.module.retail.controller.admin.code.vo.OtherBoxVO");
    }

    @Test
    public void testMapperMethodInspectionForListMapAndMapKey() {
        addMybatisStubs();
        addVoClasses();
        myFixture.enableInspections(new MapperMethodInspection());

        myFixture.configureByText("InspectMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.example.mapper.InspectMapper\">\n" +
                "    <select id=\"selectMapList\" resultType=\"map\">SELECT 1</select>\n" +
                "    <select id=\"selectVoMapOk\" resultType=\"com.dtb.sdc.module.retail.controller.admin.code.vo.ProductTraceTagRespVO\">SELECT 1</select>\n" +
                "    <select id=\"selectVoMapMismatch\" resultType=\"map\">SELECT 1</select>\n" +
                "    <select id=\"selectNestedMapOk\" resultType=\"map\">SELECT 1</select>\n" +
                "    <select id=\"selectRawListOk\" resultType=\"map\">SELECT 1</select>\n" +
                "    <select id=\"selectWildcardListOk\" resultType=\"map\">SELECT 1</select>\n" +
                "    <select id=\"selectMapMissingAnnotation\" resultType=\"map\">SELECT 1</select>\n" +
                "</mapper>");

        PsiFile mapperJavaFile = myFixture.addFileToProject("com/example/mapper/InspectMapper.java",
            "package com.example.mapper;\n" +
                "import com.dtb.sdc.module.retail.controller.admin.code.vo.ProductTraceTagRespVO;\n" +
                "import org.apache.ibatis.annotations.MapKey;\n" +
                "import java.util.*;\n" +
                "public interface InspectMapper {\n" +
                "    List<Map<String, Object>> selectMapList();\n" +
                "    @MapKey(\"epc\") Map<String, ProductTraceTagRespVO> selectVoMapOk();\n" +
                "    @MapKey(\"epc\") Map<String, ProductTraceTagRespVO> selectVoMapMismatch();\n" +
                "    @MapKey(\"id\") Map<Long, Map<String, Object>> selectNestedMapOk();\n" +
                "    List selectRawListOk();\n" +
                "    List<?> selectWildcardListOk();\n" +
                "    Map<String, Object> selectMapMissingAnnotation();\n" +
                "}\n");
        myFixture.configureFromExistingVirtualFile(mapperJavaFile.getVirtualFile());

        List<HighlightInfo> errors = myFixture.doHighlighting().stream()
            .filter(info -> info.getSeverity() == HighlightSeverity.ERROR)
            .toList();
        assertEquals("Expected exactly 2 inspection errors, got: " + errors, 2, errors.size());
        assertTrue("Expected resultType mismatch error on selectVoMapMismatch, got: " + errors,
            errors.stream().anyMatch(e -> e.getDescription() != null
                && e.getDescription().contains("selectVoMapMismatch")
                && e.getDescription().contains("ProductTraceTagRespVO")));
        assertTrue("Expected @MapKey required error on selectMapMissingAnnotation, got: " + errors,
            errors.stream().anyMatch(e -> "@MapKey is required".equals(e.getDescription())));
    }

    private void assertInferredPrimary(PsiClass mapperClass, String methodName, String expectedFqn) {
        PsiMethod[] methods = mapperClass.findMethodsByName(methodName, false);
        assertEquals("Expected single method " + methodName, 1, methods.length);
        Optional<PsiClass> inferred = AbstractStatementGenerator.getSelectResultType(methods[0]);
        if (expectedFqn == null) {
            assertTrue("Expected empty resultType for " + methodName + ", got " +
                inferred.map(PsiClass::getQualifiedName).orElse(null), inferred.isEmpty());
        } else {
            assertTrue("Expected " + expectedFqn + " for " + methodName + ", got empty", inferred.isPresent());
            assertEquals("Mismatch for " + methodName, expectedFqn, inferred.get().getQualifiedName());
        }
    }
}
