package com.baomidou.plugin.idea.mybatisx.sqlconvert;

import com.baomidou.plugin.idea.mybatisx.datasource.driver.JdbcDriverManager;
import com.baomidou.plugin.idea.mybatisx.datasource.exec.MybatisXStandaloneSqlExecutionBridge;
import com.baomidou.plugin.idea.mybatisx.datasource.exec.StandaloneConnectionManager;
import com.baomidou.plugin.idea.mybatisx.datasource.exec.StandaloneMetadataCache;
import com.baomidou.plugin.idea.mybatisx.datasource.model.DataSourceBindingScope;
import com.baomidou.plugin.idea.mybatisx.datasource.model.DataSourceProviderMode;
import com.baomidou.plugin.idea.mybatisx.datasource.model.DbmsType;
import com.baomidou.plugin.idea.mybatisx.datasource.model.JdbcUrlComposer;
import com.baomidou.plugin.idea.mybatisx.datasource.model.MybatisXDataSourceConfig;
import com.baomidou.plugin.idea.mybatisx.datasource.model.SecretMasker;
import com.baomidou.plugin.idea.mybatisx.datasource.network.IdeProxyResolver;
import com.baomidou.plugin.idea.mybatisx.datasource.network.LocalProxyRelay;
import com.baomidou.plugin.idea.mybatisx.datasource.network.SshTunnelManager;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.DataSourceSecretStore;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.MybatisXDataSourceState;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.ProjectMapperDataSourceService;
import com.baomidou.plugin.idea.mybatisx.datasource.ui.DataSourceManagerDialog;
import com.baomidou.plugin.idea.mybatisx.datasource.ui.DataSourceSettingsPanel;
import com.baomidou.plugin.idea.mybatisx.datasource.ui.MapperXmlDataSourceEditorNotificationProvider;
import com.baomidou.plugin.idea.mybatisx.datasource.ui.PasswordPromptDialog;
import com.baomidou.plugin.idea.mybatisx.datasource.ui.SpringImportDataSourceDialog;
import com.baomidou.plugin.idea.mybatisx.datasource.ui.UrlParamsTablePanel;
import com.baomidou.plugin.idea.mybatisx.format.config.CaseOption;
import com.baomidou.plugin.idea.mybatisx.format.dialect.BuiltInDialects;
import com.baomidou.plugin.idea.mybatisx.highlight.MyBatisXSqlFileType;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.MybatisXmlSqlSyntaxAnnotator;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.SqlSchemaIssue;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.SqlSchemaMetadata;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.SqlSchemaValidator;
import com.baomidou.plugin.idea.mybatisx.reference.MapperXmlTableColumnGotoDeclarationHandler;
import com.baomidou.plugin.idea.mybatisx.setting.DataSourceConfigurable;
import com.baomidou.plugin.idea.mybatisx.setting.ExcelExportConfigurable;
import com.baomidou.plugin.idea.mybatisx.setting.ExcelExportDefaultScope;
import com.baomidou.plugin.idea.mybatisx.setting.ExcelExportHeaderMode;
import com.baomidou.plugin.idea.mybatisx.setting.ExcelExportSettingsPanel;
import com.baomidou.plugin.idea.mybatisx.setting.ExcelExportSettingsState;
import com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings;
import com.baomidou.plugin.idea.mybatisx.setting.PluginLanguage;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.KotlinAnnotationSqlSupport;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.MapperAnnotationSqlSupport;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.MapperXmlPsiSqlSupport;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.MapperXmlSqlContextHelper;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.MapperXmlTableColumnCompletionContributor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.MyBatisXSqlTypedHandler;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.SqlCompletionContext;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.SqlCompletionContextAnalyzer;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.SqlPreviewCompletionContext;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.SqlPreviewCompletionContributor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.CompositeSqlExecutionBridge;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.IdeDatabaseSqlExecutionBridge;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlSchemaSwitchPlanner;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.engine.MybatisXmlSqlConverter;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.engine.OgnlExpressionEvaluator;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.engine.SqlVariableExtractor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.ExcelColumnHeaderResolver;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.ResultExcelExporter;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.SqlColumnCommentQueryHelper;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.SqlColumnOriginResolver;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.ide.CallerRunSqlLineMarkerProvider;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.ide.ConvertXmlToSqlAction;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.ide.ConvertXmlToSqlIntention;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.ide.MapperXmlSqlInlayHintsProvider;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.ide.PsiXmlStatementExtractor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.ide.SqlVariableSessionStore;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.CallerSqlExtractor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.KotlinCallerSqlSupport;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.DataSourceRanker;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.JdbcUrlParser;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.SpringConfigDataSourceScanner;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.SqlTableReferenceExtractor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.XmlDataSourceContext;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.XmlDataSourceContextResolver;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlConversionResult;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlFormatStyle;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlStatementSource;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableSpec;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableType;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableValue;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.ui.ConvertXmlToSqlDialog;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.ui.DataSourceTreeModelBuilder;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.ui.DataSourceTreeSelector;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.ui.ResultTablePanel;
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
import java.util.function.Consumer;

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

    public void testDataSourceTreeSelectorInstantiationAndSelection() {
        DataSourceTreeSelector selector = new DataSourceTreeSelector((ds, schemaKey) -> {
        });
        selector.setMinimumAndPreferredWidth(220);
        assertNull(selector.getSelectedDataSource());

        SqlExecutionBridge.SchemaDescriptor schema = new SqlExecutionBridge.SchemaDescriptor("test_db", "test_db");
        SqlExecutionBridge.DataSourceDescriptor ds = new SqlExecutionBridge.DataSourceDescriptor(
            "ds-1",
            "dev",
            "MySQL",
            "jdbc:mysql://localhost:3306/test_db",
            false,
            null,
            "F1",
            List.of(schema)
        );
        selector.setDataSources(List.of(ds), ds, "test_db");
        assertEquals(ds, selector.getSelectedDataSource());
        selector.setSelectedSchemaKey("test_db");
        selector.setEnabled(false);
        selector.setEnabled(true);
    }

    public void testSqlPreviewCompletionSuggestsTablesColumnsSchemasAndKeywords() {
        SqlExecutionBridge stubBridge = new SqlExecutionBridge() {
            @Override
            public List<DataSourceDescriptor> listDataSources() {
                return List.of();
            }

            @Override
            public List<SchemaDescriptor> listSchemas(String dataSourceId) {
                return List.of(new SchemaDescriptor("test_f1_ftw", "test_f1_ftw"));
            }

            @Override
            public List<TableDescriptor> listTables(String dataSourceId, String schemaKey) {
                return List.of(
                    new TableDescriptor("mrc_tag_position", "test_f1_ftw", "TABLE", "标签位置"),
                    new TableDescriptor("mrc_order_view", "test_f1_ftw", "VIEW", "订单视图")
                );
            }

            @Override
            public List<ColumnDescriptor> listColumns(String dataSourceId, String schemaKey, String tableName) {
                if ("mrc_tag_position".equalsIgnoreCase(tableName)) {
                    return List.of(
                        new ColumnDescriptor("id", tableName, "BIGINT", false, true, true, "主键"),
                        new ColumnDescriptor("epc_code", tableName, "VARCHAR(64)", true, false, false, "EPC")
                    );
                }
                return List.of();
            }

            @Override
            public String suggestFormatterDialect(String dataSourceId) {
                return "mysql";
            }

            @Override
            public SqlExecutionOutcome executeSql(SqlExecutionRequest request, Consumer<Runnable> cancelHookRegistrar) {
                return SqlExecutionOutcome.failure("stub", 0);
            }

            @Override
            public boolean openInConsole(String dataSourceId, String schemaKey, String sql) {
                return false;
            }
        };

        SqlPreviewCompletionContext previewCtx = new SqlPreviewCompletionContext(
            stubBridge,
            () -> BuiltInDialects.find("mysql"),
            () -> CaseOption.UPPER
        );
        previewCtx.setTarget("ds-1", "test_f1_ftw");

        // 1. Table completion after FROM mrc_
        PsiFile tableFile = myFixture.configureByText(MyBatisXSqlFileType.INSTANCE, "SELECT *\nFROM mrc_<caret>\nWHERE id = 1");
        tableFile.putUserData(SqlPreviewCompletionContext.KEY, previewCtx);
        myFixture.getEditor().putUserData(SqlPreviewCompletionContext.KEY, previewCtx);
        myFixture.completeBasic();
        List<String> tableLookups = myFixture.getLookupElementStrings();
        assertNotNull("Expected completion popup for FROM mrc_", tableLookups);
        assertTrue("Expected mrc_tag_position in " + tableLookups, tableLookups.contains("mrc_tag_position"));
        assertTrue("Expected mrc_order_view in " + tableLookups, tableLookups.contains("mrc_order_view"));

        // 2. Column completion after alias dot
        PsiFile colFile = myFixture.configureByText(MyBatisXSqlFileType.INSTANCE, "SELECT tp.<caret> FROM mrc_tag_position tp");
        colFile.putUserData(SqlPreviewCompletionContext.KEY, previewCtx);
        myFixture.getEditor().putUserData(SqlPreviewCompletionContext.KEY, previewCtx);
        myFixture.completeBasic();
        List<String> colLookups = myFixture.getLookupElementStrings();
        assertNotNull("Expected completion popup for tp.", colLookups);
        assertTrue("Expected epc_code in " + colLookups, colLookups.contains("epc_code"));
        assertTrue("Expected id in " + colLookups, colLookups.contains("id"));

        // 3. Keyword completion after table ref
        PsiFile kwFile = myFixture.configureByText(MyBatisXSqlFileType.INSTANCE, "SELECT * FROM mrc_tag_position tp wh<caret>");
        kwFile.putUserData(SqlPreviewCompletionContext.KEY, previewCtx);
        myFixture.getEditor().putUserData(SqlPreviewCompletionContext.KEY, previewCtx);
        myFixture.completeBasic();
        List<String> kwLookups = myFixture.getLookupElementStrings();
        assertNotNull("Expected keyword completion popup", kwLookups);
        assertTrue("Expected WHERE in " + kwLookups, kwLookups.contains("WHERE"));
    }

    public void testDataSourceProviderModeProjectSelectionAndXmlBanner() {
        // Default mode resolution: DataGrip when available, MyBatisX in Community Edition
        assertEquals(DataSourceProviderMode.DATAGRIP, DataSourceProviderMode.resolveEffective("", true));
        assertEquals(DataSourceProviderMode.MYBATISX, DataSourceProviderMode.resolveEffective("", false));
        assertEquals(DataSourceProviderMode.MYBATISX, DataSourceProviderMode.resolveEffective("MYBATISX", true));
        assertEquals(DataSourceProviderMode.NONE, DataSourceProviderMode.resolveEffective("NONE", true));

        MybatisXDataSourceState dsState = MybatisXDataSourceState.getInstance();
        String prevMode = dsState.getDataSourceProviderMode();
        boolean prevValidate = dsState.isValidateTagSqlSyntax();
        boolean prevShowBanner = dsState.isShowMapperXmlDataSourceBar();
        ProjectMapperDataSourceService projectDs = ProjectMapperDataSourceService.getInstance(getProject());
        assertNotNull(projectDs);
        try {
            assertTrue("Tag SQL syntax validation should default to enabled", dsState.isValidateTagSqlSyntax());
            assertTrue("Mapper XML data source banner should default to visible", dsState.isShowMapperXmlDataSourceBar());

            PsiFile mapperFile = myFixture.configureByText("BannerDemoMapper.xml", """
                <?xml version="1.0" encoding="UTF-8" ?>
                <!DOCTYPE mapper PUBLIC "-//mybatis.org//DTD Mapper 3.0//EN" "http://mybatis.org/dtd/mybatis-3-mapper.dtd" >
                <mapper namespace="com.example.BannerDemoMapper">
                    <select id="ping">SELECT 1</select>
                </mapper>
                """);
            PsiFile plainXml = myFixture.addFileToProject("plain-config.xml", "<root><item/></root>");

            MapperXmlDataSourceEditorNotificationProvider provider = new MapperXmlDataSourceEditorNotificationProvider();
            com.intellij.openapi.fileEditor.FileEditor dummyEditor =
                (com.intellij.openapi.fileEditor.FileEditor) java.lang.reflect.Proxy.newProxyInstance(
                    com.intellij.openapi.fileEditor.FileEditor.class.getClassLoader(),
                    new Class<?>[]{com.intellij.openapi.fileEditor.FileEditor.class},
                    (proxy, method, args) -> null
                );

            dsState.setProviderMode(DataSourceProviderMode.MYBATISX);
            projectDs.setSelection(DataSourceProviderMode.MYBATISX, "mybatisx:demo-1", "test_db");
            assertEquals("mybatisx:demo-1", projectDs.getActiveDataSourceId());
            assertEquals("test_db", projectDs.getActiveSchemaKey());

            // Non-mapper XML never shows the datasource switcher bar
            assertNull(provider.collectNotificationData(getProject(), plainXml.getVirtualFile()).apply(dummyEditor));
            // Mapper XML shows the datasource switcher bar in MYBATISX mode
            assertNotNull(provider.collectNotificationData(getProject(), mapperFile.getVirtualFile()).apply(dummyEditor));

            // Hiding the banner via settings suppresses it without clearing the active datasource binding
            dsState.setShowMapperXmlDataSourceBar(false);
            assertEquals("mybatisx:demo-1", projectDs.getActiveDataSourceId());
            assertNull(provider.collectNotificationData(getProject(), mapperFile.getVirtualFile()).apply(dummyEditor));
            dsState.setShowMapperXmlDataSourceBar(true);
            assertNotNull(provider.collectNotificationData(getProject(), mapperFile.getVirtualFile()).apply(dummyEditor));

            // NONE mode hides the top bar and clears active project datasource resolution
            dsState.setProviderMode(DataSourceProviderMode.NONE);
            assertNull(projectDs.getActiveDataSourceId());
            assertNull(provider.collectNotificationData(getProject(), mapperFile.getVirtualFile()).apply(dummyEditor));
        } finally {
            dsState.setDataSourceProviderMode(prevMode);
            dsState.setValidateTagSqlSyntax(prevValidate);
            dsState.setShowMapperXmlDataSourceBar(prevShowBanner);
            projectDs.clearSelection(DataSourceProviderMode.MYBATISX);
            projectDs.clearSelection(DataSourceProviderMode.DATAGRIP);
        }
    }

    public void testBindingScopeHierarchyFallbackAndTagConflict() {
        assertEquals(DataSourceBindingScope.PROJECT, DataSourceBindingScope.fromCode(""));
        assertEquals(DataSourceBindingScope.PROJECT, DataSourceBindingScope.fromCode("unknown"));
        assertEquals(DataSourceBindingScope.XML_FILE, DataSourceBindingScope.fromCode("XML_FILE"));
        assertEquals(DataSourceBindingScope.TAG, DataSourceBindingScope.fromCode("tag"));

        MybatisXDataSourceState dsState = MybatisXDataSourceState.getInstance();
        String prevMode = dsState.getDataSourceProviderMode();
        String prevScope = dsState.getDataSourceBindingScope();
        ProjectMapperDataSourceService projectDs = ProjectMapperDataSourceService.getInstance(getProject());
        assertNotNull(projectDs);
        String fileA = "/tmp/OrderMapper.xml";
        String fileB = "/tmp/UserMapper.xml";
        try {
            dsState.setProviderMode(DataSourceProviderMode.MYBATISX);
            dsState.setBindingScope(DataSourceBindingScope.PROJECT);
            projectDs.setSelection(DataSourceProviderMode.MYBATISX, "mybatisx:proj", "proj_db");
            projectDs.setFileSelection(DataSourceProviderMode.MYBATISX, null, fileA, "mybatisx:fileA", "db_a");
            projectDs.setTagSelection(DataSourceProviderMode.MYBATISX, null, fileA, "selectOrder", "mybatisx:tag1", "tag_db_1");

            // PROJECT scope ignores file/tag overrides
            ProjectMapperDataSourceService.ResolvedBinding projRes = projectDs.resolveEffectiveBinding(fileA, "selectOrder");
            assertNotNull(projRes);
            assertEquals(DataSourceBindingScope.PROJECT, projRes.sourceScope());
            assertEquals("mybatisx:proj", projRes.dataSourceId());
            assertEquals("proj_db", projRes.schemaKey());

            // XML_FILE scope uses file override for fileA and falls back to project for fileB
            dsState.setBindingScope(DataSourceBindingScope.XML_FILE);
            ProjectMapperDataSourceService.ResolvedBinding fileARes = projectDs.resolveEffectiveBinding(fileA, "selectOrder");
            assertNotNull(fileARes);
            assertEquals(DataSourceBindingScope.XML_FILE, fileARes.sourceScope());
            assertEquals("mybatisx:fileA", fileARes.dataSourceId());
            ProjectMapperDataSourceService.ResolvedBinding fileBRes = projectDs.resolveEffectiveBinding(fileB, "selectUser");
            assertNotNull(fileBRes);
            assertEquals(DataSourceBindingScope.PROJECT, fileBRes.sourceScope());
            assertEquals("mybatisx:proj", fileBRes.dataSourceId());

            // TAG scope follows TAG -> XML_FILE -> PROJECT hierarchy
            dsState.setBindingScope(DataSourceBindingScope.TAG);
            ProjectMapperDataSourceService.ResolvedBinding tagRes = projectDs.resolveEffectiveBinding(fileA, "selectOrder");
            assertNotNull(tagRes);
            assertEquals(DataSourceBindingScope.TAG, tagRes.sourceScope());
            assertEquals("mybatisx:tag1", tagRes.dataSourceId());
            assertEquals("tag_db_1", tagRes.schemaKey());

            ProjectMapperDataSourceService.ResolvedBinding tagFallbackFile = projectDs.resolveEffectiveBinding(fileA, "otherStmt");
            assertNotNull(tagFallbackFile);
            assertEquals(DataSourceBindingScope.XML_FILE, tagFallbackFile.sourceScope());
            assertEquals("mybatisx:fileA", tagFallbackFile.dataSourceId());

            ProjectMapperDataSourceService.ResolvedBinding tagFallbackProj = projectDs.resolveEffectiveBinding(fileB, "otherStmt");
            assertNotNull(tagFallbackProj);
            assertEquals(DataSourceBindingScope.PROJECT, tagFallbackProj.sourceScope());
            assertEquals("mybatisx:proj", tagFallbackProj.dataSourceId());

            // Single tag override in fileA has no conflict; adding a second differing tag creates a conflict
            assertFalse(projectDs.hasConflictingTagBindingsInFile(DataSourceProviderMode.MYBATISX, fileA));
            projectDs.setTagSelection(DataSourceProviderMode.MYBATISX, null, fileA, "updateOrder", "mybatisx:tag2", "tag_db_2");
            assertTrue(projectDs.hasConflictingTagBindingsInFile(DataSourceProviderMode.MYBATISX, fileA));

            // Clearing tag override restores fallback to XML_FILE
            projectDs.clearTagSelection(DataSourceProviderMode.MYBATISX, null, fileA, "selectOrder");
            ProjectMapperDataSourceService.ResolvedBinding afterClear = projectDs.resolveEffectiveBinding(fileA, "selectOrder");
            assertNotNull(afterClear);
            assertEquals(DataSourceBindingScope.XML_FILE, afterClear.sourceScope());
            assertFalse(projectDs.hasConflictingTagBindingsInFile(DataSourceProviderMode.MYBATISX, fileA));
        } finally {
            dsState.setDataSourceProviderMode(prevMode);
            dsState.setDataSourceBindingScope(prevScope);
            projectDs.clearTagSelection(DataSourceProviderMode.MYBATISX, null, fileA, "selectOrder");
            projectDs.clearTagSelection(DataSourceProviderMode.MYBATISX, null, fileA, "updateOrder");
            projectDs.clearFileSelection(DataSourceProviderMode.MYBATISX, null, fileA);
            projectDs.clearSelection(DataSourceProviderMode.MYBATISX);
        }
    }

    public void testDataGripModeEnablesMybatisXCompletionAndSchemaValidation() {
        assertTrue(MybatisXmlSqlSyntaxAnnotator.shouldValidateXmlStatement(DataSourceProviderMode.DATAGRIP));
        assertTrue(MybatisXmlSqlSyntaxAnnotator.shouldValidateXmlStatement(DataSourceProviderMode.MYBATISX));
        assertTrue(MybatisXmlSqlSyntaxAnnotator.shouldValidateXmlStatement(DataSourceProviderMode.NONE));
        assertTrue(MybatisXmlSqlSyntaxAnnotator.shouldValidateXmlStatement(null));

        assertTrue(MybatisXmlSqlSyntaxAnnotator.shouldRunSchemaValidation(DataSourceProviderMode.DATAGRIP, true));
        assertTrue(MybatisXmlSqlSyntaxAnnotator.shouldRunSchemaValidation(DataSourceProviderMode.DATAGRIP, false));
        assertTrue(MybatisXmlSqlSyntaxAnnotator.shouldRunSchemaValidation(DataSourceProviderMode.MYBATISX, true));
        assertTrue(MybatisXmlSqlSyntaxAnnotator.shouldRunSchemaValidation(DataSourceProviderMode.MYBATISX, false));
        assertFalse(MybatisXmlSqlSyntaxAnnotator.shouldRunSchemaValidation(DataSourceProviderMode.NONE, true));
        assertTrue(MybatisXmlSqlSyntaxAnnotator.shouldRunSchemaValidation(null, true));

        assertTrue(MapperXmlTableColumnCompletionContributor.isEnabledForMode(DataSourceProviderMode.DATAGRIP));
        assertTrue(MapperXmlTableColumnCompletionContributor.isEnabledForMode(DataSourceProviderMode.MYBATISX));
        assertFalse(MapperXmlTableColumnCompletionContributor.isEnabledForMode(DataSourceProviderMode.NONE));
        assertFalse(MapperXmlTableColumnCompletionContributor.isEnabledForMode(null));

        ProjectMapperDataSourceService projectDs = ProjectMapperDataSourceService.getInstance(getProject());
        assertNotNull(projectDs);
        MybatisXDataSourceState dsState = MybatisXDataSourceState.getInstance();
        String prevMode = dsState.getDataSourceProviderMode();
        boolean prevSync = dsState.isSyncIdeaSqlResolutionScope();
        try {
            dsState.setProviderMode(DataSourceProviderMode.MYBATISX);
            assertFalse(projectDs.ensureIdeaSqlResolutionScopeSynced(null, null));

            dsState.setProviderMode(DataSourceProviderMode.DATAGRIP);
            dsState.setSyncIdeaSqlResolutionScope(false);
            assertFalse(projectDs.ensureIdeaSqlResolutionScopeSynced(null, null));
        } finally {
            dsState.setDataSourceProviderMode(prevMode);
            dsState.setSyncIdeaSqlResolutionScope(prevSync);
        }
    }

    public void testGotoDeclarationDisabledOutsideDataGripMode() {
        PsiFile mapperFile = myFixture.configureByText("GotoGuardMapper.xml", """
            <?xml version="1.0" encoding="UTF-8" ?>
            <!DOCTYPE mapper PUBLIC "-//mybatis.org//DTD Mapper 3.0//EN" "http://mybatis.org/dtd/mybatis-3-mapper.dtd" >
            <mapper namespace="com.example.GotoGuardMapper">
                <select id="find">SELECT id FROM mrc_asset_tag</select>
            </mapper>
            """);
        int offset = mapperFile.getText().indexOf("mrc_asset_tag") + 3;
        com.intellij.psi.PsiElement elem = mapperFile.findElementAt(offset);
        assertNotNull(elem);

        MapperXmlTableColumnGotoDeclarationHandler handler = new MapperXmlTableColumnGotoDeclarationHandler();
        MybatisXDataSourceState dsState = MybatisXDataSourceState.getInstance();
        String prevMode = dsState.getDataSourceProviderMode();
        try {
            dsState.setProviderMode(DataSourceProviderMode.MYBATISX);
            assertNull(handler.getGotoDeclarationTargets(elem, offset, myFixture.getEditor()));

            dsState.setProviderMode(DataSourceProviderMode.NONE);
            assertNull(handler.getGotoDeclarationTargets(elem, offset, myFixture.getEditor()));
        } finally {
            dsState.setDataSourceProviderMode(prevMode);
        }
    }

    public void testCoreClassesHaveZeroDatabasePluginBytecodeReferences() throws IOException {
        Class<?>[] coreClasses = {
            SqlExecutionBridge.class,
            IdeDatabaseSqlExecutionBridge.class,
            CompositeSqlExecutionBridge.class,
            MybatisXStandaloneSqlExecutionBridge.class,
            StandaloneConnectionManager.class,
            StandaloneMetadataCache.class,
            JdbcDriverManager.class,
            DataSourceBindingScope.class,
            DataSourceProviderMode.class,
            DbmsType.class,
            JdbcUrlComposer.class,
            MybatisXDataSourceConfig.class,
            SecretMasker.class,
            IdeProxyResolver.class,
            LocalProxyRelay.class,
            SshTunnelManager.class,
            DataSourceSecretStore.class,
            MybatisXDataSourceState.class,
            ProjectMapperDataSourceService.class,
            DataSourceSettingsPanel.class,
            DataSourceManagerDialog.class,
            MapperXmlDataSourceEditorNotificationProvider.class,
            DataSourceConfigurable.class,
            PasswordPromptDialog.class,
            SpringImportDataSourceDialog.class,
            UrlParamsTablePanel.class,
            SqlSchemaMetadata.class,
            SqlSchemaIssue.class,
            SqlSchemaValidator.class,
            SqlSchemaSwitchPlanner.class,
            SqlFormatStyle.class,
            SqlCompletionContext.class,
            SqlCompletionContextAnalyzer.class,
            MapperXmlSqlContextHelper.class,
            MapperXmlPsiSqlSupport.class,
            MapperAnnotationSqlSupport.class,
            KotlinAnnotationSqlSupport.class,
            MyBatisXSqlTypedHandler.class,
            MapperXmlTableColumnCompletionContributor.class,
            MapperXmlTableColumnGotoDeclarationHandler.class,
            SqlPreviewCompletionContext.class,
            SqlPreviewCompletionContributor.class,
            ConvertXmlToSqlDialog.class,
            ResultTablePanel.class,
            ResultExcelExporter.class,
            SqlColumnOriginResolver.class,
            SqlColumnCommentQueryHelper.class,
            ExcelColumnHeaderResolver.class,
            ExcelExportHeaderMode.class,
            ExcelExportDefaultScope.class,
            ExcelExportSettingsState.class,
            ExcelExportSettingsPanel.class,
            ExcelExportConfigurable.class,
            DataSourceTreeModelBuilder.class,
            DataSourceTreeSelector.class,
            ConvertXmlToSqlAction.class,
            ConvertXmlToSqlIntention.class,
            MapperXmlSqlInlayHintsProvider.class,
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
            DataSourceRanker.class,
            CallerSqlExtractor.class,
            KotlinCallerSqlSupport.class,
            CallerRunSqlLineMarkerProvider.class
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
                assertFalse(
                    clazz.getName() + " must not reference org/jetbrains/kotlin/ directly (breaks when Kotlin plugin disabled)",
                    latin1.contains("org/jetbrains/kotlin/")
                );
            }
        }
    }
}
