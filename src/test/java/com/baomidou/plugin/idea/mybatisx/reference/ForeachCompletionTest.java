package com.baomidou.plugin.idea.mybatisx.reference;

import com.baomidou.plugin.idea.mybatisx.setting.ForeachCompletionSettingsState;
import com.baomidou.plugin.idea.mybatisx.setting.ForeachItemNamingStrategy;
import com.baomidou.plugin.idea.mybatisx.setting.ForeachTemplateConfig;
import com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings;
import com.baomidou.plugin.idea.mybatisx.setting.SqlCompletionConfigurable;
import com.baomidou.plugin.idea.mybatisx.setting.SqlCompletionSettingsPanel;
import com.baomidou.plugin.idea.mybatisx.setting.SqlCompletionSettingsState;
import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.codeInsight.lookup.LookupElementPresentation;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.junit.Test;

import java.lang.reflect.Field;
import java.util.List;

public class ForeachCompletionTest extends LightJavaCodeInsightFixtureTestCase {

    private ForeachCompletionSettingsState savedSettings;
    private SqlCompletionSettingsState savedSqlCompletion;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        savedSettings = MybatisXSettings.getInstance().getForeachCompletion().copy();
        savedSqlCompletion = MybatisXSettings.getInstance().getSqlCompletion().copy();
        MybatisXSettings.getInstance().setForeachCompletion(new ForeachCompletionSettingsState());
        MybatisXSettings.getInstance().setSqlCompletion(new SqlCompletionSettingsState());
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            if (savedSettings != null) {
                MybatisXSettings.getInstance().setForeachCompletion(savedSettings);
            }
            if (savedSqlCompletion != null) {
                MybatisXSettings.getInstance().setSqlCompletion(savedSqlCompletion);
            }
        } finally {
            super.tearDown();
        }
    }

    @Test
    public void testForeachCollectionCompletion() {
        myFixture.configureByText("User.java",
            "package com.baomidou.mybatis3.domain;\n" +
                "public class User {\n" +
                "    private String name;\n" +
                "}\n");

        myFixture.configureByText("UserMapper.java",
            "package com.baomidou.mybatis3.mapper;\n" +
                "import com.baomidou.mybatis3.domain.User;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "import java.util.List;\n" +
                "public interface UserMapper {\n" +
                "    List<User> findUser(@Param(\"users\") List<User> users);\n" +
                "}\n");

        // Test completion in 'collection' attribute
        myFixture.configureByText("UserMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.baomidou.mybatis3.mapper.UserMapper\">\n" +
                "    <select id=\"findUser\">\n" +
                "        <foreach collection=\"us<caret>\" item=\"user\">\n" +
                "        </foreach>\n" +
                "    </select>\n" +
                "</mapper>");

        myFixture.completeBasic();
        List<String> lookupElementStrings = myFixture.getLookupElementStrings();
        assertNotNull(lookupElementStrings);
        assertContainsElements(lookupElementStrings, "users");
    }

    @Test
    public void testBindValueCompletion() {
        myFixture.configureByText("User.java",
            "package com.baomidou.mybatis3.domain;\n" +
                "public class User {\n" +
                "    private String name;\n" +
                "}\n");

        myFixture.configureByText("UserMapper.java",
            "package com.baomidou.mybatis3.mapper;\n" +
                "import com.baomidou.mybatis3.domain.User;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "import java.util.List;\n" +
                "public interface UserMapper {\n" +
                "    List<User> findUser(@Param(\"query\") User query);\n" +
                "}\n");

        // Test completion in 'bind' 'value' attribute
        myFixture.configureByText("UserMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.baomidou.mybatis3.mapper.UserMapper\">\n" +
                "    <select id=\"findUser\">\n" +
                "        <bind name=\"pattern\" value=\"qu<caret>ery\" />\n" +
                "    </select>\n" +
                "</mapper>");

        myFixture.completeBasic();
        List<String> lookupElementStrings = myFixture.getLookupElementStrings();
        assertNotNull(lookupElementStrings);
        assertContainsElements(lookupElementStrings, "query");
    }

    @Test
    public void testSmartSingularDerivation() {
        ForeachItemNamingStrategy smart = ForeachItemNamingStrategy.SMART_SINGULAR;
        assertEquals("code", ForeachCompletionSupport.deriveItemName("tagCodes", smart));
        assertEquals("id", ForeachCompletionSupport.deriveItemName("orderIds", smart));
        assertEquals("no", ForeachCompletionSupport.deriveItemName("boxNos", smart));
        assertEquals("key", ForeachCompletionSupport.deriveItemName("bizKeys", smart));
        assertEquals("code", ForeachCompletionSupport.deriveItemName("tagCodeList", smart));
        assertEquals("id", ForeachCompletionSupport.deriveItemName("orderIdList", smart));
        assertEquals("boxLocation", ForeachCompletionSupport.deriveItemName("boxLocationList", smart));
        assertEquals("user", ForeachCompletionSupport.deriveItemName("users", smart));
        assertEquals("category", ForeachCompletionSupport.deriveItemName("categories", smart));
        assertEquals("box", ForeachCompletionSupport.deriveItemName("boxes", smart));
        assertEquals("status", ForeachCompletionSupport.deriveItemName("statuses", smart));
        assertEquals("code", ForeachCompletionSupport.deriveItemName("query.tagCodes", smart));
        assertEquals("item", ForeachCompletionSupport.deriveItemName("list", smart));
        assertEquals("item", ForeachCompletionSupport.deriveItemName("array", smart));
        assertEquals("item", ForeachCompletionSupport.deriveItemName("collection", smart));
        assertEquals("item", ForeachCompletionSupport.deriveItemName("tagCodes", ForeachItemNamingStrategy.FIXED_ITEM));
    }

    @Test
    public void testCollectionTypePrioritizationAndKeywordFiltering() {
        myFixture.configureByText("OrderMapper.java",
            "package com.example.mapper;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "import java.util.List;\n" +
                "import java.util.Map;\n" +
                "public interface OrderMapper {\n" +
                "    void query(@Param(\"alphaName\") String alphaName,\n" +
                "               @Param(\"count\") int count,\n" +
                "               @Param(\"extraMap\") Map<String, Object> extraMap,\n" +
                "               @Param(\"tagCodes\") List<String> tagCodes,\n" +
                "               @Param(\"orderIds\") String[] orderIds);\n" +
                "}\n");

        myFixture.configureByText("OrderMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.example.mapper.OrderMapper\">\n" +
                "    <select id=\"query\">\n" +
                "        SELECT * FROM t_order WHERE id IN\n" +
                "        <foreach collection=\"<caret>\">\n" +
                "        </foreach>\n" +
                "    </select>\n" +
                "</mapper>");

        LookupElement[] elements = myFixture.completeBasic();
        assertNotNull(elements);
        assertTrue("Expected non-empty completion list", elements.length > 0);

        List<String> names = myFixture.getLookupElementStrings();
        assertNotNull(names);
        assertDoesntContain(names, "and", "or", "null", "true", "false", "eq", "gt", "neq");

        int firstOrderIds = names.indexOf("orderIds");
        int firstTagCodes = names.indexOf("tagCodes");
        int firstMap = names.indexOf("extraMap");
        int firstScalar = names.indexOf("alphaName");
        assertTrue("orderIds should appear", firstOrderIds >= 0);
        assertTrue("tagCodes should appear", firstTagCodes >= 0);
        assertTrue("extraMap should appear", firstMap >= 0);
        assertTrue("alphaName should still appear", firstScalar >= 0);
        assertTrue("Collections should rank before Map", firstOrderIds < firstMap && firstTagCodes < firstMap);
        assertTrue("Map should rank before scalar", firstMap < firstScalar);

        // Inside "WHERE id IN", IN template should be promoted first for top collection
        LookupElementPresentation firstPresentation = new LookupElementPresentation();
        elements[0].renderElement(firstPresentation);
        assertNotNull(firstPresentation.getTailText());
        assertTrue("IN template should rank first after IN keyword, got: " + firstPresentation.getTailText(),
            firstPresentation.getTailText().contains("open=\"(\""));
    }

    @Test
    public void testCollectionAttributeTemplateInsertsMissingAttrsOnly() {
        myFixture.configureByText("BoxMapper.java",
            "package com.example.mapper;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "import java.util.List;\n" +
                "public interface BoxMapper {\n" +
                "    void updateBoxLocation(@Param(\"boxLocationList\") List<String> boxLocationList);\n" +
                "}\n");

        myFixture.configureByText("BoxMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.example.mapper.BoxMapper\">\n" +
                "    <update id=\"updateBoxLocation\">\n" +
                "        WITH t1 AS (\n" +
                "            <foreach collection=\"bo<caret>\"\n" +
                "        )\n" +
                "        SELECT 1\n" +
                "    </update>\n" +
                "</mapper>");

        LookupElement[] elements = myFixture.completeBasic();
        assertNotNull(elements);
        LookupElement unionElement = findByTailSubstring(elements, "UNION ALL");
        assertNotNull("Expected UNION ALL template option", unionElement);
        myFixture.getLookup().setCurrentItem(unionElement);
        myFixture.finishLookup('\n');

        String result = myFixture.getFile().getText();
        assertTrue("Expected missing item and separator attributes, got:\n" + result,
            result.contains("collection=\"boxLocationList\" item=\"boxLocation\" separator=\"UNION ALL\""));
    }

    @Test
    public void testCollectionAttributeTemplatePreservesExistingItem() {
        myFixture.configureByText("TagMapper.java",
            "package com.example.mapper;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "import java.util.List;\n" +
                "public interface TagMapper {\n" +
                "    void findByTags(@Param(\"tagCodes\") List<String> tagCodes);\n" +
                "}\n");

        myFixture.configureByText("TagMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.example.mapper.TagMapper\">\n" +
                "    <select id=\"findByTags\">\n" +
                "        SELECT * FROM t_tag WHERE code IN\n" +
                "        <foreach collection=\"tag<caret>\" item=\"customCode\"></foreach>\n" +
                "    </select>\n" +
                "</mapper>");

        LookupElement[] elements = myFixture.completeBasic();
        assertNotNull(elements);
        LookupElement inElement = findByTailSubstring(elements, "open=\"(\"");
        assertNotNull("Expected IN template option", inElement);
        myFixture.getLookup().setCurrentItem(inElement);
        myFixture.finishLookup('\n');

        String result = myFixture.getFile().getText();
        assertTrue("Existing item attribute must be preserved, got:\n" + result,
            result.contains("item=\"customCode\""));
        assertTrue("Missing open/separator/close should be added, got:\n" + result,
            result.contains("open=\"(\" separator=\",\" close=\")\""));
    }

    @Test
    public void testTagBodyForeachSnippetRespectsContextAndAngleBracket() {
        myFixture.configureByText("TagBodyMapper.java",
            "package com.example.mapper;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "import java.util.List;\n" +
                "public interface TagBodyMapper {\n" +
                "    void findByTags(@Param(\"tagCodes\") List<String> tagCodes);\n" +
                "}\n");

        myFixture.configureByText("TagBodyMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.example.mapper.TagBodyMapper\">\n" +
                "    <select id=\"findByTags\">\n" +
                "        SELECT * FROM t_tag WHERE code IN <for<caret>\n" +
                "    </select>\n" +
                "</mapper>");

        LookupElement[] elements = myFixture.completeBasic();
        assertNotNull(elements);
        assertTrue("Expected foreach snippet candidates", elements.length >= 2);
        LookupElement first = elements[0];
        myFixture.getLookup().setCurrentItem(first);
        myFixture.finishLookup('\n');

        String result = myFixture.getFile().getText();
        assertFalse("Should not produce double angle bracket <<foreach", result.contains("<<foreach"));
        assertTrue("Expected complete IN foreach snippet, got:\n" + result,
            result.contains("<foreach collection=\"tagCodes\" item=\"code\" open=\"(\" separator=\",\" close=\")\">#{code}</foreach>"));
    }

    @Test
    public void testSqlCompletionConfigurableForeachSettingsApplyAndReset() throws Exception {
        SqlCompletionConfigurable configurable = new SqlCompletionConfigurable();
        try {
            configurable.createComponent();
            configurable.reset();
            assertFalse(configurable.isModified());

            Field panelField = SqlCompletionConfigurable.class.getDeclaredField("panel");
            panelField.setAccessible(true);
            SqlCompletionSettingsPanel panel = (SqlCompletionSettingsPanel) panelField.get(configurable);
            assertNotNull(panel);

            ForeachCompletionSettingsState modified = panel.getForeachCompletionStateCopy();
            modified.setPrioritizeCollections(false);
            modified.setAutoIndexForMap(false);
            modified.setItemNamingStrategyOption(ForeachItemNamingStrategy.FIXED_ITEM);
            List<ForeachTemplateConfig> templates = modified.resolveTemplates();
            assertEquals(3, templates.size());
            templates.get(2).setEnabled(false);
            modified.setTemplates(templates);

            panel.loadFrom(panel.getSqlCompletionStateCopy(), modified);
            assertTrue(configurable.isModified());

            configurable.apply();
            assertFalse(configurable.isModified());

            ForeachCompletionSettingsState persisted = MybatisXSettings.getInstance().getForeachCompletion();
            assertFalse(persisted.isPrioritizeCollectionsEnabled());
            assertFalse(persisted.isAutoIndexForMapEnabled());
            assertEquals(ForeachItemNamingStrategy.FIXED_ITEM, persisted.resolveItemNamingStrategy());
            assertEquals(2, persisted.resolveEnabledTemplates().size());
        } finally {
            configurable.disposeUIResources();
        }
    }

    private static LookupElement findByTailSubstring(LookupElement[] elements, String needle) {
        for (LookupElement element : elements) {
            LookupElementPresentation presentation = new LookupElementPresentation();
            element.renderElement(presentation);
            String tail = presentation.getTailText();
            if (tail != null && tail.contains(needle)) {
                return element;
            }
        }
        return null;
    }
}
