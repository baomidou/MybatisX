package com.baomidou.plugin.idea.mybatisx.reference;

import com.baomidou.plugin.idea.mybatisx.format.config.CustomDialectConfig;
import com.baomidou.plugin.idea.mybatisx.format.config.XmlComparisonFixStrategy;
import com.baomidou.plugin.idea.mybatisx.setting.ForeachCompletionSettingsState;
import com.baomidou.plugin.idea.mybatisx.setting.ForeachTemplateConfig;
import com.baomidou.plugin.idea.mybatisx.setting.IfTestRuleConfig;
import com.baomidou.plugin.idea.mybatisx.setting.IfTestTypeCategory;
import com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings;
import com.baomidou.plugin.idea.mybatisx.setting.SqlCompletionSettingsState;
import com.baomidou.plugin.idea.mybatisx.setting.SqlFormatterSettingsState;
import com.baomidou.plugin.idea.mybatisx.setting.SqlSnippetCategory;
import com.baomidou.plugin.idea.mybatisx.setting.SqlSnippetTemplateConfig;
import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.codeInsight.lookup.LookupElementPresentation;
import com.intellij.psi.impl.source.tree.injected.InjectedLanguageEditorUtil;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * End-to-end completion &amp; configuration tests for type-aware {@code <if>}, enhanced
 * {@code <foreach>}, {@code <include>} lookup, configurable tag/SQL syntax templates,
 * dialect filtering, and JSON config import/export.
 */
public class SqlSmartCompletionTest extends LightJavaCodeInsightFixtureTestCase {

    private SqlCompletionSettingsState savedSqlCompletion;
    private ForeachCompletionSettingsState savedForeach;
    private String savedDialect;
    private Map<String, SqlFormatterSettingsState.CustomDialectState> savedCustomDialects;
    private XmlComparisonFixStrategy savedXmlFixStrategy;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        MybatisXSettings settings = MybatisXSettings.getInstance();
        savedSqlCompletion = settings.getSqlCompletion().copy();
        savedForeach = settings.getForeachCompletion().copy();
        savedDialect = settings.getSqlFormatter().getDialect();
        savedCustomDialects = new LinkedHashMap<>();
        if (settings.getSqlFormatter().getCustomDialects() != null) {
            for (var e : settings.getSqlFormatter().getCustomDialects().entrySet()) {
                savedCustomDialects.put(e.getKey(), e.getValue().copy());
            }
        }
        savedXmlFixStrategy = settings.getXmlComparisonFixStrategyOption();

        settings.setSqlCompletion(new SqlCompletionSettingsState());
        settings.setForeachCompletion(new ForeachCompletionSettingsState());
        settings.getSqlFormatter().setDialect("mysql");
        settings.getSqlFormatter().setCustomDialects(new LinkedHashMap<>());
        settings.setXmlComparisonFixStrategyOption(XmlComparisonFixStrategy.ENTITY);
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            MybatisXSettings settings = MybatisXSettings.getInstance();
            if (savedSqlCompletion != null) {
                settings.setSqlCompletion(savedSqlCompletion);
            }
            if (savedForeach != null) {
                settings.setForeachCompletion(savedForeach);
            }
            settings.getSqlFormatter().setDialect(savedDialect);
            settings.getSqlFormatter().setCustomDialects(savedCustomDialects);
            settings.setXmlComparisonFixStrategyOption(savedXmlFixStrategy);
        } finally {
            super.tearDown();
        }
    }

    @Test
    public void testIfTestAttributeTypeAwareExpansion() {
        myFixture.configureByText("OrderQueryMapper.java",
            "package com.example.mapper;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "import java.util.List;\n" +
                "import java.util.Map;\n" +
                "public interface OrderQueryMapper {\n" +
                "    void search(@Param(\"userName\") String userName,\n" +
                "                @Param(\"status\") Integer status,\n" +
                "                @Param(\"orderIds\") List<Long> orderIds,\n" +
                "                @Param(\"tagCodes\") String[] tagCodes,\n" +
                "                @Param(\"extraMap\") Map<String, Object> extraMap);\n" +
                "}\n");

        // 1. String -> != null and != ''
        myFixture.configureByText("OrderQueryMapper1.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.example.mapper.OrderQueryMapper\">\n" +
                "    <select id=\"search\">\n" +
                "        SELECT * FROM t_order WHERE 1=1\n" +
                "        <if test=\"userN<caret>\">\n" +
                "            AND user_name = #{userName}\n" +
                "        </if>\n" +
                "    </select>\n" +
                "</mapper>");

        LookupElement[] stringElements = myFixture.completeBasic();
        assertNotNull(stringElements);
        LookupElement stringExpanded = findByTailSubstring(stringElements, "userName != null and userName != ''");
        assertNotNull("String param should offer != null and != '' expansion", stringExpanded);
        myFixture.getLookup().setCurrentItem(stringExpanded);
        myFixture.finishLookup('\n');
        assertTrue(myFixture.getFile().getText().contains("test=\"userName != null and userName != ''\""));

        // 2. Integer -> ONLY != null (never != '')
        myFixture.configureByText("OrderQueryMapper2.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.example.mapper.OrderQueryMapper\">\n" +
                "    <select id=\"search\">\n" +
                "        SELECT * FROM t_order WHERE 1=1\n" +
                "        <if test=\"stat<caret>\">\n" +
                "        </if>\n" +
                "    </select>\n" +
                "</mapper>");

        LookupElement[] intElements = myFixture.completeBasic();
        assertNotNull(intElements);
        LookupElement intExpanded = findByTailSubstring(intElements, "status != null");
        assertNotNull("Integer param should offer status != null", intExpanded);
        assertNull("Integer param must NOT offer != ''", findByTailSubstring(intElements, "status != ''"));

        // 3. Collection -> !isEmpty()
        myFixture.configureByText("OrderQueryMapper3.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.example.mapper.OrderQueryMapper\">\n" +
                "    <select id=\"search\">\n" +
                "        SELECT * FROM t_order WHERE 1=1\n" +
                "        <if test=\"orderI<caret>\">\n" +
                "        </if>\n" +
                "    </select>\n" +
                "</mapper>");

        LookupElement[] listElements = myFixture.completeBasic();
        assertNotNull(listElements);
        assertNotNull(findByTailSubstring(listElements, "orderIds != null and !orderIds.isEmpty()"));

        // 4. Array -> .length > 0
        myFixture.configureByText("OrderQueryMapper4.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.example.mapper.OrderQueryMapper\">\n" +
                "    <select id=\"search\">\n" +
                "        SELECT * FROM t_order WHERE 1=1\n" +
                "        <if test=\"tagC<caret>\">\n" +
                "        </if>\n" +
                "    </select>\n" +
                "</mapper>");

        LookupElement[] arrayElements = myFixture.completeBasic();
        assertNotNull(arrayElements);
        assertNotNull(findByTailSubstring(arrayElements, "tagCodes != null and tagCodes.length > 0"));

        // 5. Already followed by operator -> suppress expanded duplicate
        myFixture.configureByText("OrderQueryMapper5.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.example.mapper.OrderQueryMapper\">\n" +
                "    <select id=\"search\">\n" +
                "        SELECT * FROM t_order WHERE 1=1\n" +
                "        <if test=\"stat<caret> == 1\">\n" +
                "        </if>\n" +
                "    </select>\n" +
                "</mapper>");

        LookupElement[] operatorFollowing = myFixture.completeBasic();
        if (operatorFollowing != null) {
            assertNull("Should not offer != null expansion when operator already follows",
                findByTailSubstring(operatorFollowing, "status != null"));
        }
    }

    @Test
    public void testIfTestChainedMemberTypeAwareExpansion() {
        myFixture.configureByText("OrderQueryDto.java",
            "package com.example.dto;\n" +
                "public class OrderQueryDto {\n" +
                "    private String buyerName;\n" +
                "    private Long tenantId;\n" +
                "}\n");
        myFixture.configureByText("DtoQueryMapper.java",
            "package com.example.mapper;\n" +
                "import com.example.dto.OrderQueryDto;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "public interface DtoQueryMapper {\n" +
                "    void find(@Param(\"query\") OrderQueryDto query);\n" +
                "}\n");
        myFixture.configureByText("DtoQueryMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.example.mapper.DtoQueryMapper\">\n" +
                "    <select id=\"find\">\n" +
                "        SELECT * FROM t_order WHERE 1=1\n" +
                "        <if test=\"query.buy<caret>\">\n" +
                "        </if>\n" +
                "    </select>\n" +
                "</mapper>");

        LookupElement[] elements = myFixture.completeBasic();
        assertNotNull(elements);
        LookupElement expanded = findByTailSubstring(elements, "query.buyerName != null and query.buyerName != ''");
        assertNotNull("Chained String DTO property should expand with != null and != ''", expanded);
        myFixture.getLookup().setCurrentItem(expanded);
        myFixture.finishLookup('\n');
        assertTrue(myFixture.getFile().getText().contains("test=\"query.buyerName != null and query.buyerName != ''\""));
    }

    @Test
    public void testTrimContextPromotionAndCdataTrigger() {
        myFixture.configureByText("TrimSelectMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.example.mapper.TrimSelectMapper\">\n" +
                "    <select id=\"list\">\n" +
                "        SELECT * FROM t_user\n" +
                "        trim<caret>\n" +
                "    </select>\n" +
                "</mapper>");
        LookupElement[] fromTrims = myFixture.completeBasic();
        assertNotNull(fromTrims);
        LookupElementPresentation firstFrom = new LookupElementPresentation();
        fromTrims[0].renderElement(firstFrom);
        assertTrue("Expected <trim> WHERE preset promoted first after FROM, got: " + firstFrom.getTailText(),
            firstFrom.getTailText() != null && firstFrom.getTailText().contains("WHERE"));

        myFixture.configureByText("TrimUpdateMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.example.mapper.TrimUpdateMapper\">\n" +
                "    <update id=\"upd\">\n" +
                "        UPDATE t_user\n" +
                "        trim<caret>\n" +
                "    </update>\n" +
                "</mapper>");
        LookupElement[] updTrims = myFixture.completeBasic();
        assertNotNull(updTrims);
        LookupElementPresentation firstUpd = new LookupElementPresentation();
        updTrims[0].renderElement(firstUpd);
        assertTrue("Expected <trim> SET preset promoted first after UPDATE, got: " + firstUpd.getTailText(),
            firstUpd.getTailText() != null && firstUpd.getTailText().contains("SET"));

        // Exact 2-char trigger "cd" expands CDATA block
        myFixture.configureByText("CdataMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.example.mapper.CdataMapper\">\n" +
                "    <select id=\"list\">\n" +
                "        SELECT * FROM t_user WHERE age cd<caret>\n" +
                "    </select>\n" +
                "</mapper>");
        LookupElement[] cdElements = myFixture.completeBasic();
        if (cdElements != null) {
            LookupElement cd = findByLookupString(cdElements, "cd");
            assertNotNull("Expected CDATA template for exact trigger 'cd'", cd);
            myFixture.getLookup().setCurrentItem(cd);
            myFixture.finishLookup('\n');
        }
        assertTrue(getHostDocumentText().contains("<![CDATA["));
    }

    private String getHostDocumentText() {
        return InjectedLanguageEditorUtil.getTopLevelEditor(myFixture.getEditor()).getDocument().getText();
    }

    @Test
    public void testCustomIfRuleAndFullIfSnippetInWhereAndSetContexts() {
        SqlCompletionSettingsState customState = MybatisXSettings.getInstance().getSqlCompletion().copy();
        List<IfTestRuleConfig> rules = customState.resolveIfTestRules();
        for (IfTestRuleConfig r : rules) {
            if (r.resolveCategory() == IfTestTypeCategory.STRING) {
                r.setExpressionTemplate("${param} != null and ${param}.trim() != ''");
            }
        }
        customState.setIfTestRules(rules);
        MybatisXSettings.getInstance().setSqlCompletion(customState);

        myFixture.configureByText("UserUpdateMapper.java",
            "package com.example.mapper;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "public interface UserUpdateMapper {\n" +
                "    int updateUser(@Param(\"userName\") String userName, @Param(\"status\") Integer status);\n" +
                "}\n");

        // Inside <set> -> generates "user_name = #{userName},"
        myFixture.configureByText("UserUpdateMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.example.mapper.UserUpdateMapper\">\n" +
                "    <update id=\"updateUser\">\n" +
                "        UPDATE t_user\n" +
                "        <set>\n" +
                "            <if<caret>\n" +
                "        </set>\n" +
                "    </update>\n" +
                "</mapper>");

        LookupElement[] elements = myFixture.completeBasic();
        assertNotNull(elements);
        LookupElement userNameIf = findByTailSubstring(elements, "userName.trim() != ''");
        assertNotNull("Custom String rule should be reflected in <if> snippet", userNameIf);
        myFixture.getLookup().setCurrentItem(userNameIf);
        myFixture.finishLookup('\n');

        String xml = myFixture.getFile().getText();
        assertFalse("Must not produce <<if", xml.contains("<<if"));
        assertTrue("Expected custom test expression, got:\n" + xml,
            xml.contains("<if test=\"userName != null and userName.trim() != ''\">"));
        assertTrue("Expected SET clause body with trailing comma, got:\n" + xml,
            xml.contains("user_name = #{userName},"));
    }

    @Test
    public void testForeachMapAutoIndexWrapWithIfAndCustomContextTrigger() {
        ForeachCompletionSettingsState foreachState = new ForeachCompletionSettingsState();
        List<ForeachTemplateConfig> templates = foreachState.resolveTemplates();
        templates.add(new ForeachTemplateConfig(
            "custom_or", "OR Conditions", true, "", "OR", "", false, "WHERE", true
        ));
        foreachState.setTemplates(templates);
        MybatisXSettings.getInstance().setForeachCompletion(foreachState);

        myFixture.configureByText("MapForeachMapper.java",
            "package com.example.mapper;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "import java.util.Map;\n" +
                "public interface MapForeachMapper {\n" +
                "    void findByAttrs(@Param(\"attrs\") Map<String, Object> attrs);\n" +
                "}\n");

        myFixture.configureByText("MapForeachMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.example.mapper.MapForeachMapper\">\n" +
                "    <select id=\"findByAttrs\">\n" +
                "        SELECT * FROM t_attr WHERE for<caret>\n" +
                "    </select>\n" +
                "</mapper>");

        LookupElement[] elements = myFixture.completeBasic();
        assertNotNull(elements);
        assertTrue("Expected foreach snippets", elements.length > 0);
        // Custom template with contextTrigger="WHERE" should be promoted to #1
        LookupElementPresentation firstPres = new LookupElementPresentation();
        elements[0].renderElement(firstPres);
        assertTrue("Expected custom OR template promoted first in WHERE context, got: " + firstPres.getTailText(),
            firstPres.getTailText() != null && firstPres.getTailText().contains("OR Conditions"));

        myFixture.getLookup().setCurrentItem(elements[0]);
        myFixture.finishLookup('\n');

        String xml = getHostDocumentText();
        assertTrue("Expected wrapWithIf around Map foreach, got:\n" + xml,
            xml.contains("<if test=\"attrs != null and !attrs.isEmpty()\">"));
        assertTrue("Expected automatic index=\"key\" and smart singular item=\"attr\" for Map, got:\n" + xml,
            xml.contains("collection=\"attrs\" index=\"key\" item=\"attr\" separator=\"OR\""));
        assertEquals("val", ForeachCompletionSupport.deriveItemName(
            "extraMap",
            com.baomidou.plugin.idea.mybatisx.setting.ForeachItemNamingStrategy.SMART_SINGULAR,
            ForeachCompletionSupport.CollectionKind.MAP
        ));
    }

    @Test
    public void testIncludeSqlFragmentCompletionWithPreview() {
        myFixture.configureByText("IncludeMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.example.mapper.IncludeMapper\">\n" +
                "    <sql id=\"Base_Column_List\">\n" +
                "        id, user_name, status\n" +
                "    </sql>\n" +
                "    <sql id=\"Audit_Column_List\">\n" +
                "        created_at, updated_at\n" +
                "    </sql>\n" +
                "    <select id=\"selectAll\">\n" +
                "        SELECT <inc<caret>\n" +
                "        FROM t_user\n" +
                "    </select>\n" +
                "</mapper>");

        LookupElement[] elements = myFixture.completeBasic();
        assertNotNull(elements);
        LookupElement baseCol = findByTailSubstring(elements, "id, user_name, status");
        assertNotNull("Expected Base_Column_List include with SQL body preview", baseCol);
        myFixture.getLookup().setCurrentItem(baseCol);
        myFixture.finishLookup('\n');

        String xml = myFixture.getFile().getText();
        assertFalse("Must not produce <<include", xml.contains("<<include"));
        assertTrue("Expected clean <include refid=\"Base_Column_List\"/>, got:\n" + xml,
            xml.contains("<include refid=\"Base_Column_List\"/>"));
    }

    @Test
    public void testDialectAwareSnippetsDateRangeAndCustomTemplate() {
        myFixture.configureByText("ReportMapper.java",
            "package com.example.mapper;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "import java.time.LocalDateTime;\n" +
                "public interface ReportMapper {\n" +
                "    void query(@Param(\"keyword\") String keyword,\n" +
                "               @Param(\"beginTime\") LocalDateTime beginTime,\n" +
                "               @Param(\"endTime\") LocalDateTime endTime);\n" +
                "}\n");

        // 1. MySQL dialect -> LIKE CONCAT (sole match auto-inserts or ranks first; Oracle || is hidden)
        MybatisXSettings.getInstance().getSqlFormatter().setDialect("mysql");
        myFixture.configureByText("ReportMapperMysql.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.example.mapper.ReportMapper\">\n" +
                "    <select id=\"query\">\n" +
                "        SELECT * FROM t_report WHERE title like<caret>\n" +
                "    </select>\n" +
                "</mapper>");
        LookupElement[] mysqlLikes = myFixture.completeBasic();
        if (mysqlLikes != null) {
            assertNotNull("MySQL LIKE CONCAT should appear", findByTailSubstring(mysqlLikes, "LIKE CONCAT"));
            assertNull("Oracle/PG || LIKE should be hidden in MySQL dialect", findByTailSubstring(mysqlLikes, "||"));
        } else {
            String autoInserted = myFixture.getFile().getText();
            assertTrue("Expected MySQL LIKE CONCAT auto-inserted, got:\n" + autoInserted,
                autoInserted.contains("LIKE CONCAT('%', #{keyword}, '%')"));
            assertFalse("Oracle/PG || LIKE must not be inserted in MySQL dialect", autoInserted.contains("||"));
        }

        // 2. Custom dialect dm8 extending oracle -> LIKE || (sole match auto-inserts or ranks first; MySQL CONCAT is hidden)
        CustomDialectConfig dm8 = new CustomDialectConfig().setExtendsDialect("oracle");
        Map<String, SqlFormatterSettingsState.CustomDialectState> customMap = new LinkedHashMap<>();
        customMap.put("dm8", SqlFormatterSettingsState.CustomDialectState.from(dm8));
        MybatisXSettings.getInstance().getSqlFormatter().setCustomDialects(customMap);
        MybatisXSettings.getInstance().getSqlFormatter().setDialect("dm8");

        myFixture.configureByText("ReportMapperDm8.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.example.mapper.ReportMapper\">\n" +
                "    <select id=\"query\">\n" +
                "        SELECT * FROM t_report WHERE title like<caret>\n" +
                "    </select>\n" +
                "</mapper>");
        LookupElement[] dmLikes = myFixture.completeBasic();
        if (dmLikes != null) {
            assertNotNull("Custom dialect extending oracle should inherit Oracle/PG || LIKE",
                findByTailSubstring(dmLikes, "||"));
            assertNull("MySQL CONCAT should be hidden for dm8(oracle)", findByTailSubstring(dmLikes, "CONCAT"));
        } else {
            String autoInserted = myFixture.getFile().getText();
            assertTrue("Expected Oracle/PG || LIKE auto-inserted for dm8(oracle), got:\n" + autoInserted,
                autoInserted.contains("LIKE '%' || #{keyword} || '%'"));
            assertFalse("MySQL CONCAT must not be inserted for dm8(oracle)", autoInserted.contains("CONCAT"));
        }

        // 3. Date range snippet auto-detects beginTime/endTime and respects CDATA strategy
        MybatisXSettings.getInstance().setXmlComparisonFixStrategyOption(XmlComparisonFixStrategy.CDATA);
        myFixture.configureByText("ReportMapperRange.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.example.mapper.ReportMapper\">\n" +
                "    <select id=\"query\">\n" +
                "        SELECT * FROM t_report\n" +
                "        <where>\n" +
                "            dateran<caret>\n" +
                "        </where>\n" +
                "    </select>\n" +
                "</mapper>");
        LookupElement[] rangeElements = myFixture.completeBasic();
        if (rangeElements != null) {
            LookupElement rangeTpl = findByLookupString(rangeElements, "daterange");
            assertNotNull("Expected daterange template", rangeTpl);
            myFixture.getLookup().setCurrentItem(rangeTpl);
            myFixture.finishLookup('\n');
        }
        String rangeXml = getHostDocumentText();
        assertTrue("Expected detected beginTime param, got:\n" + rangeXml,
            rangeXml.contains("<if test=\"beginTime != null\">"));
        assertTrue("Expected detected endTime param, got:\n" + rangeXml,
            rangeXml.contains("<if test=\"endTime != null\">"));
        assertTrue("Expected CDATA >= operator when XmlComparisonFixStrategy=CDATA, got:\n" + rangeXml,
            rangeXml.contains("<![CDATA[ >= ]]>"));
    }

    @Test
    public void testMasterSwitchDisablesSmartCompletionsAndJsonRoundTrip() {
        // Export & import JSON bundle round-trip
        SqlCompletionSettingsState comp = new SqlCompletionSettingsState();
        List<SqlSnippetTemplateConfig> snippets = comp.resolveSnippetTemplates();
        snippets.add(new SqlSnippetTemplateConfig(
            null, "Soft Delete Guard", SqlSnippetCategory.CUSTOM, true,
            "notdel", "", "WHERE, AND", "Filter deleted=0", "AND is_deleted = 0$END$"
        ));
        comp.setSnippetTemplates(snippets);
        ForeachCompletionSettingsState fe = new ForeachCompletionSettingsState();
        fe.setAutoIndexForMap(false);

        String json = SqlCompletionSettingsState.exportBundleToJson(comp, fe);
        SqlCompletionSettingsState.CompletionConfigBundle imported =
            SqlCompletionSettingsState.importBundleFromJson(json);
        assertNotNull(imported.sqlCompletion);
        assertNotNull(imported.foreachCompletion);
        assertEquals(comp.normalized(), imported.sqlCompletion);
        assertEquals(fe.normalized(), imported.foreachCompletion);

        // Master switch OFF suppresses custom template completion
        comp.setEnableSmartTagCompletion(false);
        MybatisXSettings.getInstance().setSqlCompletion(comp);
        myFixture.configureByText("DisabledMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\" >\n" +
                "<mapper namespace=\"com.example.mapper.DisabledMapper\">\n" +
                "    <select id=\"list\">\n" +
                "        SELECT * FROM t_demo WHERE notd<caret>\n" +
                "    </select>\n" +
                "</mapper>");
        LookupElement[] disabled = myFixture.completeBasic();
        if (disabled != null) {
            assertNull("Master switch OFF must suppress snippet templates", findByLookupString(disabled, "notdel"));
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

    private static LookupElement findByLookupString(LookupElement[] elements, String lookup) {
        for (LookupElement element : elements) {
            if (lookup.equalsIgnoreCase(element.getLookupString())) {
                return element;
            }
        }
        return null;
    }
}
