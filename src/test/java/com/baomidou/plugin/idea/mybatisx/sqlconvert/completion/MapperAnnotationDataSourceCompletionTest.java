package com.baomidou.plugin.idea.mybatisx.sqlconvert.completion;

import com.baomidou.plugin.idea.mybatisx.datasource.model.DataSourceBindingScope;
import com.baomidou.plugin.idea.mybatisx.datasource.model.DataSourceProviderMode;
import com.baomidou.plugin.idea.mybatisx.datasource.model.DbmsType;
import com.baomidou.plugin.idea.mybatisx.datasource.model.MybatisXDataSourceConfig;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.MybatisXDataSourceState;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.ProjectMapperDataSourceService;
import com.baomidou.plugin.idea.mybatisx.datasource.ui.MapperXmlDataSourceEditorNotificationProvider;
import com.baomidou.plugin.idea.mybatisx.format.config.SqlHighlightingMode;
import com.baomidou.plugin.idea.mybatisx.highlight.MyBatisXSqlLanguage;
import com.baomidou.plugin.idea.mybatisx.highlight.SqlLanguageResolver;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.CompositeSqlExecutionBridge;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.ColumnDescriptor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.SchemaDescriptor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.TableDescriptor;
import com.intellij.codeInsight.daemon.impl.HighlightInfo;
import com.intellij.codeInsight.editorActions.TypedHandlerDelegate;
import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.lang.injection.InjectedLanguageManager;
import com.intellij.openapi.fileEditor.FileEditor;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.jetbrains.annotations.NotNull;
import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;

/**
 * Integration tests covering DataSource banner visibility, binding scopes, table/column/derived-column/keyword
 * completion, dot auto-popup, and SQL schema validation inside Java and Kotlin MyBatis annotations.
 */
public class MapperAnnotationDataSourceCompletionTest extends LightJavaCodeInsightFixtureTestCase {

    private static final String RAW_DS_ID = "ann-test-mysql";
    private static final String FULL_DS_ID = CompositeSqlExecutionBridge.STANDALONE_ID_PREFIX + RAW_DS_ID;
    private static final String SCHEMA = "retail_db";

    private String prevProviderMode;
    private String prevBindingScope;
    private boolean prevValidateTagSql;
    private boolean prevShowBanner;
    private List<MybatisXDataSourceConfig> prevDataSources;

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return JAVA_17;
    }

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        MybatisXDataSourceState dsState = MybatisXDataSourceState.getInstance();
        prevProviderMode = dsState.getDataSourceProviderMode();
        prevBindingScope = dsState.getDataSourceBindingScope();
        prevValidateTagSql = dsState.isValidateTagSqlSyntax();
        prevShowBanner = dsState.isShowMapperXmlDataSourceBar();
        prevDataSources = dsState.getDataSources().stream().map(MybatisXDataSourceConfig::copy).toList();

        MybatisXDataSourceConfig cfg = new MybatisXDataSourceConfig();
        cfg.setId(RAW_DS_ID);
        cfg.setName("Retail MySQL");
        cfg.setDbmsTypeOption(DbmsType.MYSQL);
        cfg.setHost("127.0.0.1");
        cfg.setPort(3306);
        cfg.setDatabase(SCHEMA);

        dsState.setDataSources(List.of(cfg));
        dsState.setProviderMode(DataSourceProviderMode.MYBATISX);
        dsState.setBindingScope(DataSourceBindingScope.PROJECT);
        dsState.setValidateTagSqlSyntax(true);
        dsState.setShowMapperXmlDataSourceBar(true);

        SqlExecutionBridge bridge = SqlExecutionBridge.getInstance(getProject());
        assertTrue(bridge instanceof CompositeSqlExecutionBridge);
        CompositeSqlExecutionBridge composite = (CompositeSqlExecutionBridge) bridge;
        composite.getStandaloneMetadataCacheForTest().putSnapshotForTest(
            RAW_DS_ID,
            List.of(new SchemaDescriptor(SCHEMA, SCHEMA)),
            Map.of(SCHEMA, List.of(
                new TableDescriptor("ftw_stocktaking_result_detail", SCHEMA, "TABLE", "盘点结果明细表"),
                new TableDescriptor("ftw_stocktaking_result_tag", SCHEMA, "TABLE", "盘点标签明细表")
            )),
            Map.of(
                SCHEMA + "|ftw_stocktaking_result_detail", List.of(
                    new ColumnDescriptor("id", "ftw_stocktaking_result_detail", "BIGINT", false, true, true, "主键"),
                    new ColumnDescriptor("task_no", "ftw_stocktaking_result_detail", "VARCHAR(64)", false, false, false, "任务号"),
                    new ColumnDescriptor("subtask_no", "ftw_stocktaking_result_detail", "VARCHAR(64)", false, false, false, "子任务号"),
                    new ColumnDescriptor("sku_code", "ftw_stocktaking_result_detail", "VARCHAR(64)", false, false, false, "SKU编码"),
                    new ColumnDescriptor("scan_qty", "ftw_stocktaking_result_detail", "INT", false, false, false, "扫描数量"),
                    new ColumnDescriptor("diff_qty", "ftw_stocktaking_result_detail", "INT", false, false, false, "差异数量"),
                    new ColumnDescriptor("system_qty", "ftw_stocktaking_result_detail", "INT", false, false, false, "系统数量"),
                    new ColumnDescriptor("diff_rate", "ftw_stocktaking_result_detail", "DECIMAL(10,4)", true, false, false, "差异率"),
                    new ColumnDescriptor("stocktaking_result", "ftw_stocktaking_result_detail", "VARCHAR(32)", true, false, false, "盘点结果"),
                    new ColumnDescriptor("updater", "ftw_stocktaking_result_detail", "VARCHAR(64)", true, false, false, "更新人"),
                    new ColumnDescriptor("update_time", "ftw_stocktaking_result_detail", "DATETIME", true, false, false, "更新时间")
                ),
                SCHEMA + "|ftw_stocktaking_result_tag", List.of(
                    new ColumnDescriptor("tag_uid", "ftw_stocktaking_result_tag", "VARCHAR(64)", false, true, false, "标签UID"),
                    new ColumnDescriptor("task_no", "ftw_stocktaking_result_tag", "VARCHAR(64)", false, false, false, "任务号"),
                    new ColumnDescriptor("subtask_no", "ftw_stocktaking_result_tag", "VARCHAR(64)", false, false, false, "子任务号"),
                    new ColumnDescriptor("sku_code", "ftw_stocktaking_result_tag", "VARCHAR(64)", false, false, false, "SKU编码"),
                    new ColumnDescriptor("deleted", "ftw_stocktaking_result_tag", "BIT(1)", false, false, false, "逻辑删除"),
                    new ColumnDescriptor("stocktaking_result", "ftw_stocktaking_result_tag", "VARCHAR(32)", true, false, false, "盘点结果")
                )
            ),
            "8.0.36"
        );

        ProjectMapperDataSourceService dsService = ProjectMapperDataSourceService.getInstance(getProject());
        assertNotNull(dsService);
        dsService.setSelection(DataSourceProviderMode.MYBATISX, FULL_DS_ID, SCHEMA);
        addMybatisAnnotations();
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            ProjectMapperDataSourceService dsService = ProjectMapperDataSourceService.getInstance(getProject());
            if (dsService != null) {
                dsService.clearSelection(DataSourceProviderMode.MYBATISX);
                dsService.clearSelection(DataSourceProviderMode.DATAGRIP);
            }
            SqlExecutionBridge bridge = SqlExecutionBridge.getInstance(getProject());
            if (bridge instanceof CompositeSqlExecutionBridge composite) {
                composite.getStandaloneMetadataCacheForTest().invalidateAll();
            }
            MybatisXDataSourceState dsState = MybatisXDataSourceState.getInstance();
            dsState.setDataSources(prevDataSources);
            dsState.setDataSourceProviderMode(prevProviderMode);
            dsState.setDataSourceBindingScope(prevBindingScope);
            dsState.setValidateTagSqlSyntax(prevValidateTagSql);
            dsState.setShowMapperXmlDataSourceBar(prevShowBanner);
        } finally {
            super.tearDown();
        }
    }

    private void addMybatisAnnotations() {
        myFixture.addClass("package org.apache.ibatis.annotations;\npublic @interface Select { String[] value(); }\n");
        myFixture.addClass("package org.apache.ibatis.annotations;\npublic @interface Update { String[] value(); }\n");
        myFixture.addClass("package org.apache.ibatis.annotations;\npublic @interface Insert { String[] value(); }\n");
        myFixture.addClass("package org.apache.ibatis.annotations;\npublic @interface Delete { String[] value(); }\n");
        myFixture.addClass("package org.apache.ibatis.annotations;\npublic @interface Param { String value(); }\n");
    }

    @Test
    public void testTopDataSourceBannerShowsOnlyOnJavaAndKotlinFilesWithSqlAnnotations() {
        PsiFile annotatedJava = myFixture.addFileToProject("demo/AnnotatedMapper.java", """
            package demo;
            import org.apache.ibatis.annotations.Update;
            public interface AnnotatedMapper {
                @Update(\"\"\"
                    UPDATE ftw_stocktaking_result_detail SET scan_qty = 1
                    \"\"\")
                int updateQty();
            }
            """);
        PsiFile plainJavaMapper = myFixture.addFileToProject("demo/PlainMapper.java", """
            package demo;
            public interface PlainMapper {
                int countAll();
            }
            """);
        PsiFile annotatedKotlin = myFixture.addFileToProject("demo/AnnotatedKtMapper.kt", """
            package demo
            import org.apache.ibatis.annotations.Select
            interface AnnotatedKtMapper {
                @Select("SELECT * FROM ftw_stocktaking_result_detail")
                fun listAll(): Int
            }
            """);
        PsiFile plainKotlin = myFixture.addFileToProject("demo/PlainKtMapper.kt", """
            package demo
            interface PlainKtMapper {
                fun listAll(): Int
            }
            """);

        MapperXmlDataSourceEditorNotificationProvider provider = new MapperXmlDataSourceEditorNotificationProvider();
        FileEditor dummyEditor = (FileEditor) Proxy.newProxyInstance(
            FileEditor.class.getClassLoader(),
            new Class<?>[]{FileEditor.class},
            (proxy, method, args) -> null
        );

        assertNotNull(provider.collectNotificationData(getProject(), annotatedJava.getVirtualFile()).apply(dummyEditor));
        assertNull(provider.collectNotificationData(getProject(), plainJavaMapper.getVirtualFile()).apply(dummyEditor));
        assertNotNull(provider.collectNotificationData(getProject(), annotatedKotlin.getVirtualFile()).apply(dummyEditor));
        assertNull(provider.collectNotificationData(getProject(), plainKotlin.getVirtualFile()).apply(dummyEditor));

        // Shared showMapperXmlDataSourceBar toggle controls annotation files as well
        MybatisXDataSourceState dsState = MybatisXDataSourceState.getInstance();
        dsState.setShowMapperXmlDataSourceBar(false);
        assertNull(provider.collectNotificationData(getProject(), annotatedJava.getVirtualFile()).apply(dummyEditor));
        assertNull(provider.collectNotificationData(getProject(), annotatedKotlin.getVirtualFile()).apply(dummyEditor));
        dsState.setShowMapperXmlDataSourceBar(true);
        assertNotNull(provider.collectNotificationData(getProject(), annotatedJava.getVirtualFile()).apply(dummyEditor));

        // Method-level statement ID resolution for TAG scope
        int javaMethodOffset = annotatedJava.getText().indexOf("scan_qty");
        assertEquals("updateQty", MapperAnnotationSqlSupport.resolveStatementIdAtOffset(annotatedJava, javaMethodOffset));
        int ktMethodOffset = annotatedKotlin.getText().indexOf("ftw_stocktaking_result_detail");
        assertEquals("listAll", MapperAnnotationSqlSupport.resolveStatementIdAtOffset(annotatedKotlin, ktMethodOffset));
    }

    @Test
    public void testJavaTextBlockUpdateJoinCompletesTablesColumnsDerivedColumnsAndKeywords() {
        // 1. Table completion after UPDATE
        myFixture.configureByText("StocktakingTableMapper.java", """
            package demo;
            import org.apache.ibatis.annotations.Update;
            public interface StocktakingTableMapper {
                @Update(\"\"\"
                    UPDATE ftw_<caret>
                    \"\"\")
                int updateDetail();
            }
            """);
        LookupElement[] tableLookups = myFixture.completeBasic();
        assertNotNull("Expected table lookup elements", tableLookups);
        List<String> tableNames = myFixture.getLookupElementStrings();
        assertNotNull(tableNames);
        assertTrue("Expected ftw_stocktaking_result_detail, got: " + tableNames,
            tableNames.contains("ftw_stocktaking_result_detail"));
        assertTrue("Expected ftw_stocktaking_result_tag, got: " + tableNames,
            tableNames.contains("ftw_stocktaking_result_tag"));

        // 2. Qualified table alias column completion (d.<caret>) in UPDATE ... LEFT JOIN (...) t SET d.<caret>
        PsiFile configured = myFixture.configureByText("StocktakingColMapper.java", """
            package demo;
            import org.apache.ibatis.annotations.Update;
            public interface StocktakingColMapper {
                @Update(\"\"\"
                    UPDATE ftw_stocktaking_result_detail d
                    LEFT JOIN (
                        SELECT task_no, subtask_no, sku_code, COUNT(tag_uid) AS scan_qty_agg
                        FROM ftw_stocktaking_result_tag
                        WHERE deleted = b'0' AND task_no = #{taskNo}
                        GROUP BY task_no, subtask_no, sku_code
                    ) t ON d.task_no = t.task_no
                    SET d.<caret>
                    \"\"\")
                int updateDetail(String taskNo);
            }
            """);
        PsiFile hostColFile = InjectedLanguageManager.getInstance(getProject()).getTopLevelFile(configured);
        int sqlOffset = hostColFile.getText().indexOf("UPDATE ftw_stocktaking_result_detail");
        PsiElement injected = InjectedLanguageManager.getInstance(getProject())
            .findInjectedElementAt(hostColFile, sqlOffset);
        assertNotNull("Expected MyBatisXSql injection", injected);
        assertEquals(MyBatisXSqlLanguage.INSTANCE, injected.getContainingFile().getLanguage());

        myFixture.completeBasic();
        List<String> dCols = myFixture.getLookupElementStrings();
        assertNotNull("Expected d.* column completions", dCols);
        assertTrue("Expected scan_qty in d.* completion, got: " + dCols, dCols.contains("scan_qty"));
        assertTrue("Expected diff_qty in d.* completion, got: " + dCols, dCols.contains("diff_qty"));
        assertTrue("Expected system_qty in d.* completion, got: " + dCols, dCols.contains("system_qty"));

        // 3. Derived subquery column completion (t.<caret>) inside COALESCE(t.<caret>, 0)
        myFixture.configureByText("StocktakingDerivedMapper.java", """
            package demo;
            import org.apache.ibatis.annotations.Update;
            public interface StocktakingDerivedMapper {
                @Update(\"\"\"
                    UPDATE ftw_stocktaking_result_detail d
                    LEFT JOIN (
                        SELECT task_no, subtask_no, sku_code, COUNT(tag_uid) AS scan_qty_agg
                        FROM ftw_stocktaking_result_tag
                        GROUP BY task_no, subtask_no, sku_code
                    ) t ON d.task_no = t.task_no
                    SET d.scan_qty = COALESCE(t.<caret>, 0)
                    \"\"\")
                int updateDetail();
            }
            """);
        myFixture.completeBasic();
        List<String> tCols = myFixture.getLookupElementStrings();
        assertNotNull("Expected derived table t.* completions", tCols);
        assertTrue("Expected scan_qty_agg in t.* completion, got: " + tCols, tCols.contains("scan_qty_agg"));
        assertTrue("Expected task_no in t.* completion, got: " + tCols, tCols.contains("task_no"));
        assertTrue("Expected sku_code in t.* completion, got: " + tCols, tCols.contains("sku_code"));

        // 4. Low-priority dialect keyword & function completion ranked below columns
        myFixture.configureByText("StocktakingExprMapper.java", """
            package demo;
            import org.apache.ibatis.annotations.Select;
            public interface StocktakingExprMapper {
                @Select(\"\"\"
                    SELECT <caret> FROM ftw_stocktaking_result_detail d
                    \"\"\")
                int queryDetail();
            }
            """);
        myFixture.completeBasic();
        List<String> exprItems = myFixture.getLookupElementStrings();
        assertNotNull("Expected SELECT expression completions", exprItems);
        assertTrue("Expected column scan_qty", exprItems.contains("scan_qty"));
        assertTrue("Expected alias d", exprItems.contains("d"));
        assertTrue("Expected SQL function COALESCE", exprItems.contains("COALESCE"));
        assertTrue("Columns should rank before SQL functions",
            exprItems.indexOf("scan_qty") < exprItems.indexOf("COALESCE"));
    }

    @Test
    public void testScriptBlockAndKotlinAnnotationCompletion() {
        // Java <script> annotation completion
        myFixture.configureByText("ScriptCompleteMapper.java", """
            package demo;
            import org.apache.ibatis.annotations.Param;
            import org.apache.ibatis.annotations.Select;
            public interface ScriptCompleteMapper {
                @Select(\"\"\"
                    <script>
                    SELECT d.<caret>
                    FROM ftw_stocktaking_result_detail d
                    <if test="taskNo != null">
                        WHERE d.task_no = #{taskNo}
                    </if>
                    </script>
                    \"\"\")
                int find(@Param("taskNo") String taskNo);
            }
            """);
        myFixture.completeBasic();
        List<String> scriptCols = myFixture.getLookupElementStrings();
        assertNotNull("Expected column completion inside <script> annotation", scriptCols);
        assertTrue("Expected scan_qty in <script>, got: " + scriptCols, scriptCols.contains("scan_qty"));
        assertTrue("Expected task_no in <script>, got: " + scriptCols, scriptCols.contains("task_no"));

        // Kotlin triple-quoted annotation completion
        myFixture.configureByText("KotlinStocktakingMapper.kt", """
            package demo
            import org.apache.ibatis.annotations.Update
            interface KotlinStocktakingMapper {
                @Update(\"\"\"
                    UPDATE ftw_stocktaking_result_detail d
                    SET d.<caret>
                    \"\"\")
                fun updateQty(): Int
            }
            """);
        myFixture.completeBasic();
        List<String> ktCols = myFixture.getLookupElementStrings();
        assertNotNull("Expected column completion in Kotlin @Update", ktCols);
        assertTrue("Expected scan_qty in Kotlin @Update, got: " + ktCols, ktCols.contains("scan_qty"));
        assertTrue("Expected diff_qty in Kotlin @Update, got: " + ktCols, ktCols.contains("diff_qty"));
    }

    @Test
    public void testAnnotationSchemaValidationDetectsUnknownTableAndColumnAndHonorsToggle() {
        myFixture.configureByText("SchemaValidateMapper.java", """
            package demo;
            import org.apache.ibatis.annotations.Select;
            public interface SchemaValidateMapper {
                @Select(\"\"\"
                    SELECT d.scan_qty, d.no_such_col
                    FROM ftw_stocktaking_result_detail d
                    \"\"\")
                int badColumn();

                @Select("SELECT id FROM no_such_table")
                int badTable();

                @Select(\"\"\"
                    SELECT d.scan_qty, d.task_no
                    FROM ftw_stocktaking_result_detail d
                    WHERE d.sku_code = #{skuCode}
                    \"\"\")
                int validQuery(String skuCode);
            }
            """);

        List<HighlightInfo> errors = myFixture.doHighlighting().stream()
            .filter(info -> info.getSeverity() == HighlightSeverity.ERROR)
            .toList();
        assertTrue("Expected unknown column error on no_such_col, got: " + errors,
            errors.stream().anyMatch(e -> "no_such_col".equals(e.getText())));
        assertTrue("Expected unknown table error on no_such_table, got: " + errors,
            errors.stream().anyMatch(e -> "no_such_table".equals(e.getText())));
        assertFalse("Valid column scan_qty should not be flagged as error: " + errors,
            errors.stream().anyMatch(e -> "scan_qty".equals(e.getText())));

        // Disabling validateTagSqlSyntax suppresses annotation SQL schema errors
        MybatisXDataSourceState.getInstance().setValidateTagSqlSyntax(false);
        MybatisXDataSourceState.getInstance().notifyChanged();
        List<HighlightInfo> errorsAfterDisable = myFixture.doHighlighting().stream()
            .filter(info -> info.getSeverity() == HighlightSeverity.ERROR)
            .toList();
        assertFalse("Expected no unknown column error when validation toggle is off",
            errorsAfterDisable.stream().anyMatch(e -> "no_such_col".equals(e.getText())));
        assertFalse("Expected no unknown table error when validation toggle is off",
            errorsAfterDisable.stream().anyMatch(e -> "no_such_table".equals(e.getText())));
    }

    @Test
    public void testDotTypedHandlerAndAnnotationFallbackPolicy() {
        assertFalse(SqlLanguageResolver.shouldInjectAnnotationFallbackSql(SqlHighlightingMode.DISABLED, true, false));
        assertTrue(SqlLanguageResolver.shouldInjectAnnotationFallbackSql(SqlHighlightingMode.ALWAYS, true, true));
        assertTrue(SqlLanguageResolver.shouldInjectAnnotationFallbackSql(SqlHighlightingMode.AUTO, false, false));
        assertTrue(SqlLanguageResolver.shouldInjectAnnotationFallbackSql(SqlHighlightingMode.AUTO, true, false));
        assertFalse(SqlLanguageResolver.shouldInjectAnnotationFallbackSql(SqlHighlightingMode.AUTO, true, true));

        PsiFile file = myFixture.configureByText("DotTriggerMapper.java", """
            package demo;
            import org.apache.ibatis.annotations.Select;
            public interface DotTriggerMapper {
                @Select("SELECT d<caret> FROM ftw_stocktaking_result_detail d")
                int query();
            }
            """);
        MyBatisXSqlTypedHandler handler = new MyBatisXSqlTypedHandler();
        assertEquals(
            TypedHandlerDelegate.Result.STOP,
            handler.checkAutoPopup('.', getProject(), myFixture.getEditor(), file)
        );
        assertEquals(
            TypedHandlerDelegate.Result.CONTINUE,
            handler.checkAutoPopup('a', getProject(), myFixture.getEditor(), file)
        );
    }
}
