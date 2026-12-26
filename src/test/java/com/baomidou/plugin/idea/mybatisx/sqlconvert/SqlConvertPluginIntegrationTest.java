package com.baomidou.plugin.idea.mybatisx.sqlconvert;

import com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings;
import com.baomidou.plugin.idea.mybatisx.setting.PluginLanguage;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.engine.MybatisXmlSqlConverter;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.engine.OgnlExpressionEvaluator;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.engine.SqlVariableExtractor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.ide.ConvertXmlToSqlAction;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.ide.ConvertXmlToSqlIntention;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.ide.PsiXmlStatementExtractor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.ide.SqlVariableSessionStore;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.DataSourceRanker;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.JdbcUrlParser;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.SpringConfigDataSourceScanner;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.SqlTableReferenceExtractor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.XmlDataSourceContext;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.XmlDataSourceContextResolver;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlConversionResult;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlStatementSource;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableSpec;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableType;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableValue;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.ui.ConvertXmlToSqlDialog;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.ui.DataSourceTreeModelBuilder;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.ui.DataSourceTreeSelector;
import com.intellij.openapi.actionSystem.ActionUiKind;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.Presentation;
import com.intellij.openapi.actionSystem.impl.SimpleDataContext;
import com.intellij.psi.PsiFile;
import com.intellij.psi.xml.XmlTag;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * Integration tests covering PSI extraction, cross-mapper {@code <include>} resolution,
 * Java Mapper method parameter type inference, Intention/Action availability, i18n, and
 * strict zero-{@code com.intellij.database} bytecode isolation for Community Edition.
 */
public class SqlConvertPluginIntegrationTest extends LightJavaCodeInsightFixtureTestCase {

    private String previousLanguage;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        previousLanguage = MybatisXSettings.getInstance().getLanguage();
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            MybatisXSettings.getInstance().setLanguageOption(PluginLanguage.fromCode(previousLanguage));
        } finally {
            super.tearDown();
        }
    }

    public void testPsiExtractionResolvesIncludesAndJavaParameterTypes() {
        myFixture.addClass("""
            package com.example;
            import java.time.LocalDateTime;
            import java.util.List;
            public interface BlogMapper {
                void selectCustom(Long id, String title, LocalDateTime createdAfter, List<Long> tagIds);
            }
            """);

        PsiFile xmlFile = myFixture.configureByText("BlogMapper.xml", """
            <?xml version="1.0" encoding="UTF-8" ?>
            <!DOCTYPE mapper PUBLIC "-//mybatis.org//DTD Mapper 3.0//EN" "http://mybatis.org/dtd/mybatis-3-mapper.dtd" >
            <mapper namespace="com.example.BlogMapper">
                <sql id="Base_Column_List">id, title, created_at</sql>
                <select id="selectCustom">
                    SELECT <include refid="Base_Column_List"/>
                    FROM t_blog
                    <where>
                        <if test="id != null">AND id = #{id}</if>
                        <if test="title != null and title != ''">AND title = #{title}</if>
                        <if test="createdAfter != null">AND created_at &gt;= #{createdAfter}</if>
                        <if test="tagIds != null and tagIds.size() &gt; 0">
                            AND tag_id IN
                            <foreach collection="tagIds" item="tid" open="(" separator="," close=")">#{tid}</foreach>
                        </if>
                    </where>
                </select>
            </mapper>
            """);

        int offset = xmlFile.getText().indexOf("SELECT <include");
        XmlTag tag = PsiXmlStatementExtractor.findEnclosingStatementTag(xmlFile, offset);
        assertNotNull("Should find enclosing <select> tag", tag);
        assertEquals("select", tag.getName());

        SqlStatementSource source = PsiXmlStatementExtractor.extract(getProject(), tag);
        assertEquals("com.example.BlogMapper", source.getNamespace());
        assertEquals("selectCustom", source.getStatementId());
        assertEquals("id, title, created_at", source.getSqlFragments().get("Base_Column_List"));

        List<SqlVariableSpec> specs = SqlVariableExtractor.extract(source);
        assertEquals(4, specs.size());
        assertEquals(SqlVariableType.NUMBER, specs.get(0).getType());
        assertEquals(SqlVariableType.STRING, specs.get(1).getType());
        assertEquals(SqlVariableType.DATETIME, specs.get(2).getType());
        assertEquals(SqlVariableType.COLLECTION, specs.get(3).getType());
        assertEquals(SqlVariableType.NUMBER, specs.get(3).getCollectionElementType());

        Map<String, SqlVariableValue> vals = SqlVariableExtractor.buildInitialValues(specs, null);
        SqlConversionResult result = MybatisXmlSqlConverter.convert(source, specs, vals, true, null, "mysql");
        assertEquals(1, result.getExpandedIncludeCount());
        assertTrue(result.getExecutableSql().contains("id, title, created_at"));
        assertTrue(result.getExecutableSql().contains("tag_id IN (1, 2)"));
    }

    public void testIntentionAndActionAvailabilityAndLocalization() {
        PsiFile mapperFile = myFixture.configureByText("DemoMapper.xml", """
            <?xml version="1.0" encoding="UTF-8" ?>
            <!DOCTYPE mapper PUBLIC "-//mybatis.org//DTD Mapper 3.0//EN" "http://mybatis.org/dtd/mybatis-3-mapper.dtd" >
            <mapper namespace="com.example.DemoMapper">
                <resultMap id="BaseMap" type="java.lang.Object">
                    <id column="id" property="id"/>
                </resultMap>
                <select id="findById">
                    SELECT id FROM t_demo WHERE id = #{id}
                </select>
            </mapper>
            """);

        ConvertXmlToSqlIntention intention = new ConvertXmlToSqlIntention();
        assertFalse("Dialog intention must not start in write action", intention.startInWriteAction());

        // Inside <select> -> available
        int insideSelect = mapperFile.getText().indexOf("findById");
        myFixture.getEditor().getCaretModel().moveToOffset(insideSelect);
        assertTrue(intention.isAvailable(getProject(), myFixture.getEditor(), mapperFile));

        MybatisXSettings.getInstance().setLanguageOption(PluginLanguage.CHINESE);
        assertEquals("[MybatisX] 转换 XML 为可执行 SQL", intention.getText());
        Presentation zhPres = updateAction(new ConvertXmlToSqlAction(), mapperFile);
        assertTrue(zhPres.isEnabledAndVisible());
        assertEquals("转换 XML 为 SQL (MyBatisX)", zhPres.getText());

        MybatisXSettings.getInstance().setLanguageOption(PluginLanguage.ENGLISH);
        assertEquals("[MybatisX] Convert XML to SQL", intention.getText());
        Presentation enPres = updateAction(new ConvertXmlToSqlAction(), mapperFile);
        assertTrue(enPres.isEnabledAndVisible());
        assertEquals("Convert XML to SQL (MyBatisX)", enPres.getText());

        // Inside <resultMap> -> unavailable
        int insideResultMap = mapperFile.getText().indexOf("BaseMap");
        myFixture.getEditor().getCaretModel().moveToOffset(insideResultMap);
        assertFalse(intention.isAvailable(getProject(), myFixture.getEditor(), mapperFile));
        assertFalse(updateAction(new ConvertXmlToSqlAction(), mapperFile).isEnabledAndVisible());

        // Non-MyBatis XML -> unavailable
        PsiFile plainXml = myFixture.configureByText("plain.xml", "<root><select id=\"x\">SELECT 1</select></root>");
        myFixture.getEditor().getCaretModel().moveToOffset(plainXml.getText().indexOf("SELECT"));
        assertFalse(intention.isAvailable(getProject(), myFixture.getEditor(), plainXml));
    }

    private Presentation updateAction(AnAction action, PsiFile file) {
        var dataContext = SimpleDataContext.builder()
            .add(CommonDataKeys.PROJECT, getProject())
            .add(CommonDataKeys.EDITOR, myFixture.getEditor())
            .add(CommonDataKeys.PSI_FILE, file)
            .build();
        AnActionEvent event = AnActionEvent.createEvent(
            action, dataContext, new Presentation(), "test", ActionUiKind.NONE, null
        );
        action.update(event);
        return event.getPresentation();
    }

    public void testXmlDataSourceContextResolverFindsConfigAndTables() {
        myFixture.addFileToProject("src/main/resources/application.yml", """
            spring:
              application:
                name: dtb-ftw-admin
              profiles:
                active: local
            """);
        myFixture.addFileToProject("src/main/resources/application-local.yml", """
            spring:
              datasource:
                url: jdbc:mysql://192.168.1.88:3306/test_f1_ftw?useUnicode=true
            """);
        PsiFile xmlFile = myFixture.addFileToProject("src/main/resources/mapper/factory/StockMapper.xml", """
            <?xml version="1.0" encoding="UTF-8" ?>
            <!DOCTYPE mapper PUBLIC "-//mybatis.org//DTD Mapper 3.0//EN" "http://mybatis.org/dtd/mybatis-3-mapper.dtd" >
            <mapper namespace="com.dtb.ftw.module.retail.StockMapper">
                <select id="listStock">
                    SELECT tp.epc FROM mrc_tag_position tp
                    LEFT JOIN ftw_factory_location fl ON tp.loc_no = fl.location_no
                </select>
            </mapper>
            """);

        int offset = xmlFile.getText().indexOf("SELECT tp.epc");
        XmlTag tag = PsiXmlStatementExtractor.findEnclosingStatementTag(xmlFile, offset);
        assertNotNull(tag);
        SqlStatementSource source = PsiXmlStatementExtractor.extract(getProject(), tag);

        XmlDataSourceContext ctx = XmlDataSourceContextResolver.resolve(getProject(), xmlFile.getVirtualFile(), source);
        assertTrue(ctx.getReferencedTableNames().contains("mrc_tag_position"));
        assertTrue(ctx.getReferencedTableNames().contains("ftw_factory_location"));
        assertTrue(ctx.getNameTokens().contains("ftw"));
        assertTrue(ctx.getNameTokens().contains("retail"));
        assertTrue(
            "Expected Spring Boot JDBC endpoint from application-local.yml",
            ctx.getJdbcEndpoints().stream().anyMatch(e ->
                "192.168.1.88".equals(e.parsedUrl().normalizedHost())
                    && "test_f1_ftw".equals(e.parsedUrl().database())
                    && e.activeProfileMatch()
            )
        );
    }

    public void testCoreClassesHaveZeroDatabasePluginBytecodeReferences() throws IOException {
        Class<?>[] coreClasses = {
            SqlExecutionBridge.class,
            ConvertXmlToSqlDialog.class,
            DataSourceTreeModelBuilder.class,
            DataSourceTreeSelector.class,
            ConvertXmlToSqlAction.class,
            ConvertXmlToSqlIntention.class,
            PsiXmlStatementExtractor.class,
            SqlVariableSessionStore.class,
            MybatisXmlSqlConverter.class,
            SqlVariableExtractor.class,
            OgnlExpressionEvaluator.class,
            JdbcUrlParser.class,
            SqlTableReferenceExtractor.class,
            SpringConfigDataSourceScanner.class,
            XmlDataSourceContext.class,
            XmlDataSourceContextResolver.class,
            DataSourceRanker.class
        };
        for (Class<?> clazz : coreClasses) {
            String resource = "/" + clazz.getName().replace('.', '/') + ".class";
            try (InputStream in = clazz.getResourceAsStream(resource)) {
                assertNotNull("Class bytes not found for " + clazz.getName(), in);
                String latin1 = new String(in.readAllBytes(), StandardCharsets.ISO_8859_1);
                assertFalse(
                    clazz.getName() + " must not reference com/intellij/database/ directly (breaks Community Edition)",
                    latin1.contains("com/intellij/database/")
                );
            }
        }
    }
}
