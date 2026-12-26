package com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor;

import com.baomidou.plugin.idea.mybatisx.setting.ExcelExportDefaultScope;
import com.baomidou.plugin.idea.mybatisx.setting.ExcelExportHeaderMode;
import com.baomidou.plugin.idea.mybatisx.setting.ExcelExportSettingsState;
import com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.ColumnCommentLookupResult;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.SqlColumnOriginResolver.ColumnOrigin;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.SqlColumnOriginResolver.JdbcColumnSignal;
import org.junit.Assert;
import org.junit.Test;

import java.sql.SQLException;
import java.sql.Types;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class SqlColumnOriginAndCommentTest {

    private static final String REAL_WORLD_JOIN_SQL = """
        SELECT tp.epc AS epc,
               mat.tag_uid AS tid,
               CASE
                   WHEN tp.avail_qty > 0 THEN 'AVAILABLE'
                   ELSE 'OCCUPIED'
               END AS status,
               s.sku_code AS skuCode,
               s.barcode AS barcode,
               s.sku_name AS skuName,
               s.sku_spec AS spec,
               fl.workshop_no AS workshopNo,
               IFNULL(fl.workshop_name, '默认车间') AS workshopName,
               CONCAT_WS(' · ', NULLIF(fl.workshop_name, ''), fl.location_name) AS fullLocationPath,
               IFNULL(SUM(tp.avail_qty + tp.frozen_qty), 0) AS stock
        FROM mrc_tag_position tp
        INNER JOIN mrc_asset_tag mat ON tp.tag_uid = mat.tag_uid
        LEFT JOIN ftw_sku s ON mat.sku_code = s.sku_code
        LEFT JOIN ftw_factory_location fl ON mat.last_location_no = fl.location_no
        """;

    @Test
    public void testRealWorldJoinSqlTracesAliasesAndSeparatesComputedColumns() {
        // Simulate MySQL Connector/J returning table aliases ("tp", "mat", "s", "fl") in getTableName()
        List<JdbcColumnSignal> signals = List.of(
            new JdbcColumnSignal("epc", "test_f1_ftw", "tp", "epc"),
            new JdbcColumnSignal("tid", "test_f1_ftw", "mat", "tag_uid"),
            new JdbcColumnSignal("status", "", "", ""),
            new JdbcColumnSignal("skuCode", "test_f1_ftw", "s", "sku_code"),
            new JdbcColumnSignal("barcode", "test_f1_ftw", "s", "barcode"),
            new JdbcColumnSignal("skuName", "test_f1_ftw", "s", "sku_name"),
            new JdbcColumnSignal("spec", "test_f1_ftw", "s", "sku_spec"),
            new JdbcColumnSignal("workshopNo", "test_f1_ftw", "fl", "workshop_no"),
            new JdbcColumnSignal("workshopName", "", "", ""),
            new JdbcColumnSignal("fullLocationPath", "", "", ""),
            new JdbcColumnSignal("stock", "", "", "")
        );

        List<ColumnOrigin> origins = SqlColumnOriginResolver.resolve(REAL_WORLD_JOIN_SQL, "mysql", signals);
        Assert.assertEquals(11, origins.size());

        // Non-computed columns traced back to physical tables & column names
        assertOrigin(origins.get(0), "mrc_tag_position", "epc", false);
        assertOrigin(origins.get(1), "mrc_asset_tag", "tag_uid", false);
        assertOrigin(origins.get(3), "ftw_sku", "sku_code", false);
        assertOrigin(origins.get(4), "ftw_sku", "barcode", false);
        assertOrigin(origins.get(5), "ftw_sku", "sku_name", false);
        assertOrigin(origins.get(6), "ftw_sku", "sku_spec", false);
        assertOrigin(origins.get(7), "ftw_factory_location", "workshop_no", false);

        // Computed columns flagged accurately
        Assert.assertTrue(origins.get(2).expressionComputed());
        Assert.assertTrue(origins.get(8).expressionComputed());
        Assert.assertTrue(origins.get(9).expressionComputed());
        Assert.assertTrue(origins.get(10).expressionComputed());
    }

    @Test
    public void testCteAndSubqueryLineageTracesToBaseTable() {
        String sql = """
            WITH base_sku AS (
                SELECT s.sku_code AS code,
                       s.sku_name AS title,
                       UPPER(s.sku_spec) AS upperSpec
                FROM db_prod.ftw_sku s
            )
            SELECT sub.itemCode, sub.title, sub.upperSpec
            FROM (
                SELECT b.code AS itemCode, b.title, b.upperSpec
                FROM base_sku b
            ) sub
            """;

        List<JdbcColumnSignal> signals = List.of(
            new JdbcColumnSignal("itemCode", null, null, null),
            new JdbcColumnSignal("title", null, null, null),
            new JdbcColumnSignal("upperSpec", null, null, null)
        );
        List<ColumnOrigin> origins = SqlColumnOriginResolver.resolve(sql, "postgresql", signals);
        Assert.assertEquals(3, origins.size());
        Assert.assertEquals("db_prod", origins.get(0).schemaName());
        assertOrigin(origins.get(0), "ftw_sku", "sku_code", false);
        Assert.assertEquals("db_prod", origins.get(1).schemaName());
        assertOrigin(origins.get(1), "ftw_sku", "sku_name", false);
        Assert.assertTrue("Expression inside CTE must remain computed", origins.get(2).expressionComputed());
    }

    @Test
    public void testWildcardAndCrossSchemaOriginResolution() {
        String sql = """
            SELECT tp.*, mat.tag_uid AS tid, CASE WHEN 1=1 THEN 'Y' END AS flag
            FROM db_a.mrc_tag_position tp
            JOIN db_b.mrc_asset_tag mat ON tp.tag_uid = mat.tag_uid
            """;
        List<JdbcColumnSignal> signals = List.of(
            new JdbcColumnSignal("epc", "db_a", "tp", "epc"),
            new JdbcColumnSignal("tid", "db_b", "mat", "tag_uid"),
            new JdbcColumnSignal("flag", "", "", "")
        );
        List<ColumnOrigin> origins = SqlColumnOriginResolver.resolve(sql, "mysql", signals);
        Assert.assertEquals("db_a", origins.get(0).schemaName());
        assertOrigin(origins.get(0), "mrc_tag_position", "epc", false);
        Assert.assertEquals("db_b", origins.get(1).schemaName());
        assertOrigin(origins.get(1), "mrc_asset_tag", "tag_uid", false);
        Assert.assertTrue(origins.get(2).expressionComputed());
    }

    @Test
    public void testHeaderResolverReplacesCommentsForFullAndPartialSelection() {
        List<ResultColumnMeta> fullCols = List.of(
            new ResultColumnMeta(0, "epc", "VARCHAR", Types.VARCHAR, "tp", false, false, "test_f1_ftw", "tp", "epc"),
            new ResultColumnMeta(1, "tid", "VARCHAR", Types.VARCHAR, "mat", false, false, "test_f1_ftw", "mat", "tag_uid"),
            new ResultColumnMeta(2, "status", "VARCHAR", Types.VARCHAR, null, false, false),
            new ResultColumnMeta(3, "skuCode", "VARCHAR", Types.VARCHAR, "s", false, false, "test_f1_ftw", "s", "sku_code"),
            new ResultColumnMeta(4, "barcode", "VARCHAR", Types.VARCHAR, "s", false, false, "test_f1_ftw", "s", "barcode"),
            new ResultColumnMeta(5, "skuName", "VARCHAR", Types.VARCHAR, "s", false, false, "test_f1_ftw", "s", "sku_name"),
            new ResultColumnMeta(6, "spec", "VARCHAR", Types.VARCHAR, "s", false, false, "test_f1_ftw", "s", "sku_spec"),
            new ResultColumnMeta(7, "workshopNo", "VARCHAR", Types.VARCHAR, "fl", false, false, "test_f1_ftw", "fl", "workshop_no"),
            new ResultColumnMeta(8, "workshopName", "VARCHAR", Types.VARCHAR, null, false, false),
            new ResultColumnMeta(9, "fullLocationPath", "VARCHAR", Types.VARCHAR, null, false, false),
            new ResultColumnMeta(10, "stock", "BIGINT", Types.BIGINT, null, false, false)
        );

        Map<String, Map<String, String>> dbComments = new LinkedHashMap<>();
        SqlColumnCommentQueryHelper.putComment(dbComments, "mrc_tag_position", "epc", "EPC 编码");
        SqlColumnCommentQueryHelper.putComment(dbComments, "mrc_asset_tag", "tag_uid", "标签唯一编号");
        SqlColumnCommentQueryHelper.putComment(dbComments, "ftw_sku", "sku_code", "SKU 编码");
        SqlColumnCommentQueryHelper.putComment(dbComments, "ftw_sku", "sku_name", "商品名称");
        SqlColumnCommentQueryHelper.putComment(dbComments, "ftw_sku", "sku_spec", "规格型号");
        // Intentionally leave ftw_sku.barcode & ftw_factory_location.workshop_no uncommented to verify fallback

        ExcelColumnHeaderResolver.CommentLookupProvider stubFetcher = tables ->
            new ColumnCommentLookupResult(dbComments, true, false, null);

        // 1. Full result export
        ExcelColumnHeaderResolver.HeaderResolutionResult fullRes = ExcelColumnHeaderResolver.resolve(
            fullCols, fullCols, REAL_WORLD_JOIN_SQL, "mysql", "test_f1_ftw", stubFetcher
        );
        Assert.assertEquals(7, fullRes.nonComputedCount());
        Assert.assertEquals(5, fullRes.resolvedCommentCount());
        Assert.assertFalse(fullRes.commentUnavailable());

        ResultSelectionData fullData = new ResultSelectionData(
            fullCols,
            List.of(List.of("E1", "T1", "AVAILABLE", "SKU1", "B1", "Nike", "42", "W1", "默认车间", "path", 10)),
            null, null, "test_f1_ftw", "mysql", false, false, false
        );
        ResultSelectionData renamedFull = fullRes.applyTo(fullData);
        Assert.assertEquals("EPC 编码", renamedFull.getColumns().get(0).name());
        Assert.assertEquals("标签唯一编号", renamedFull.getColumns().get(1).name());
        Assert.assertEquals("status", renamedFull.getColumns().get(2).name()); // computed kept
        Assert.assertEquals("SKU 编码", renamedFull.getColumns().get(3).name());
        Assert.assertEquals("barcode", renamedFull.getColumns().get(4).name()); // uncommented kept
        Assert.assertEquals("商品名称", renamedFull.getColumns().get(5).name());
        Assert.assertEquals("规格型号", renamedFull.getColumns().get(6).name());
        Assert.assertEquals("workshopNo", renamedFull.getColumns().get(7).name()); // uncommented kept
        Assert.assertEquals("workshopName", renamedFull.getColumns().get(8).name()); // computed kept

        // 2. Partial selection (only columns 1 "tid" and 6 "spec")
        List<ResultColumnMeta> selectedCols = List.of(fullCols.get(1), fullCols.get(6));
        ExcelColumnHeaderResolver.HeaderResolutionResult selRes = ExcelColumnHeaderResolver.resolve(
            fullCols, selectedCols, REAL_WORLD_JOIN_SQL, "mysql", "test_f1_ftw", stubFetcher
        );
        Assert.assertEquals(2, selRes.nonComputedCount());
        Assert.assertEquals(2, selRes.resolvedCommentCount());
        Assert.assertFalse(selRes.commentUnavailable());

        ResultSelectionData selData = new ResultSelectionData(
            selectedCols, List.of(List.of("T1", "42")), null, null, "test_f1_ftw", "mysql", false, false, false
        );
        ResultSelectionData renamedSel = selRes.applyTo(selData);
        Assert.assertEquals("标签唯一编号", renamedSel.getColumns().get(0).name());
        Assert.assertEquals("规格型号", renamedSel.getColumns().get(1).name());
    }

    @Test
    public void testHeaderResolverFlagsPermissionUnavailableWhenZeroCommentsFound() {
        List<ResultColumnMeta> fullCols = List.of(
            new ResultColumnMeta(0, "tid", "VARCHAR", Types.VARCHAR, "mat", false, false, null, "mat", "tag_uid"),
            new ResultColumnMeta(1, "status", "VARCHAR", Types.VARCHAR, null, false, false)
        );
        String sql = "SELECT mat.tag_uid AS tid, CASE WHEN 1=1 THEN 'OK' END AS status FROM mrc_asset_tag mat";

        // 1. Non-computed column present, but datasource returns no comments (permission denied)
        ExcelColumnHeaderResolver.HeaderResolutionResult deniedRes = ExcelColumnHeaderResolver.resolve(
            fullCols,
            fullCols,
            sql,
            "mysql",
            "test_f1_ftw",
            tables -> new ColumnCommentLookupResult(Map.of(), false, true, "Access denied")
        );
        Assert.assertEquals(1, deniedRes.nonComputedCount());
        Assert.assertEquals(0, deniedRes.resolvedCommentCount());
        Assert.assertTrue(deniedRes.commentUnavailable());
        Assert.assertTrue(deniedRes.permissionDenied());

        // 2. Selecting ONLY computed column "status" must NOT trigger permission error
        ExcelColumnHeaderResolver.HeaderResolutionResult computedOnlyRes = ExcelColumnHeaderResolver.resolve(
            fullCols,
            List.of(fullCols.get(1)),
            sql,
            "mysql",
            "test_f1_ftw",
            tables -> ColumnCommentLookupResult.empty()
        );
        Assert.assertEquals(0, computedOnlyRes.nonComputedCount());
        Assert.assertFalse(computedOnlyRes.commentUnavailable());
    }

    @Test
    public void testParseMySqlAndSqliteCreateTableComments() {
        String mysqlDdl = """
            CREATE TABLE `ftw_sku` (
              `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键ID',
              `sku_code` varchar(64) NOT NULL COMMENT 'SKU 编码',
              `sku_spec` varchar(128) DEFAULT '' COMMENT '规格''型号'', 含逗号',
              `price` decimal(10,2) DEFAULT 0.00 COMMENT '单价\\n元',
              `no_comment` int DEFAULT 0,
              PRIMARY KEY (`id`),
              KEY `idx_sku_code` (`sku_code`) COMMENT '索引注释'
            ) ENGINE=InnoDB COMMENT='SKU 主表'
            """;

        Map<String, String> mysqlComments = SqlColumnCommentQueryHelper.parseMySqlCreateTableComments(mysqlDdl);
        Assert.assertEquals("主键ID", mysqlComments.get("id"));
        Assert.assertEquals("SKU 编码", mysqlComments.get("sku_code"));
        Assert.assertEquals("规格'型号', 含逗号", mysqlComments.get("sku_spec"));
        Assert.assertEquals("单价\n元", mysqlComments.get("price"));
        Assert.assertNull(mysqlComments.get("no_comment"));
        Assert.assertNull("Constraint/index lines must be ignored", mysqlComments.get("key"));

        String sqliteDdl = """
            CREATE TABLE ftw_sku (
              id INTEGER PRIMARY KEY, -- 主键ID
              sku_code TEXT NOT NULL, /* SKU 编码 */
              sku_name TEXT
            )
            """;
        Map<String, String> sqliteComments = SqlColumnCommentQueryHelper.parseSqliteCreateTableComments(sqliteDdl);
        Assert.assertEquals("主键ID", sqliteComments.get("id"));
        Assert.assertEquals("SKU 编码", sqliteComments.get("sku_code"));
        Assert.assertNull(sqliteComments.get("sku_name"));
    }

    @Test
    public void testCatalogQueriesAndPermissionClassification() {
        List<String> mysqlQueries = SqlColumnCommentQueryHelper.buildCatalogQueries("mysql", "test_f1_ftw", List.of("ftw_sku"));
        Assert.assertEquals(3, mysqlQueries.size());
        Assert.assertTrue(mysqlQueries.get(0).contains("information_schema.COLUMNS"));
        Assert.assertTrue(mysqlQueries.get(1).contains("DATABASE()"));

        List<String> pgQueries = SqlColumnCommentQueryHelper.buildCatalogQueries("postgresql", "public", List.of("ftw_sku"));
        Assert.assertEquals(3, pgQueries.size());
        Assert.assertTrue(pgQueries.get(0).contains("pg_catalog.col_description"));

        List<String> oracleQueries = SqlColumnCommentQueryHelper.buildCatalogQueries("oracle", "APP", List.of("FTW_SKU"));
        Assert.assertEquals(3, oracleQueries.size());
        Assert.assertTrue(oracleQueries.get(0).contains("ALL_COL_COMMENTS"));
        Assert.assertTrue(oracleQueries.get(1).contains("USER_COL_COMMENTS"));

        Assert.assertTrue(SqlColumnCommentQueryHelper.isPermissionDeniedError(new SQLException("SELECT command denied", "42000", 1142)));
        Assert.assertTrue(SqlColumnCommentQueryHelper.isPermissionDeniedError(new SQLException("permission denied for table", "42501", 0)));
        Assert.assertTrue(SqlColumnCommentQueryHelper.isPermissionDeniedError(new SQLException("ORA-00942: table or view does not exist", "42000", 942)));
        Assert.assertFalse(SqlColumnCommentQueryHelper.isPermissionDeniedError(new SQLException("Connection timed out", "08S01", 0)));
    }

    @Test
    public void testExcelExportSettingsStateDefaultsAndSerialization() {
        ExcelExportSettingsState defaults = new ExcelExportSettingsState();
        Assert.assertEquals(ExcelExportHeaderMode.ORIGINAL_NAME, defaults.resolveHeaderMode());
        Assert.assertEquals(ExcelExportDefaultScope.ALL, defaults.resolveDefaultScope());
        Assert.assertTrue(defaults.resolveExportOriginalSql());

        ExcelExportSettingsState custom = new ExcelExportSettingsState();
        custom.setHeaderModeOption(ExcelExportHeaderMode.COLUMN_COMMENT);
        custom.setDefaultScopeOption(ExcelExportDefaultScope.SELECTED);
        custom.setExportOriginalSqlOption(false);
        Assert.assertEquals(ExcelExportHeaderMode.COLUMN_COMMENT, custom.resolveHeaderMode());
        Assert.assertEquals(ExcelExportDefaultScope.SELECTED, custom.resolveDefaultScope());
        Assert.assertFalse(custom.resolveExportOriginalSql());
        Assert.assertEquals(custom.normalized(), custom.copy().normalized());
        Assert.assertNotEquals(defaults.normalized(), custom.normalized());

        Assert.assertEquals(ExcelExportHeaderMode.COLUMN_COMMENT, ExcelExportHeaderMode.fromCode("column_comment"));
        Assert.assertEquals(ExcelExportHeaderMode.ORIGINAL_NAME, ExcelExportHeaderMode.fromCode("unknown"));
        Assert.assertEquals(ExcelExportDefaultScope.SELECTED, ExcelExportDefaultScope.fromCode("selected"));
        Assert.assertEquals(ExcelExportDefaultScope.ALL, ExcelExportDefaultScope.fromCode(null));

        ExcelExportSettingsState toggledScope = defaults.withDefaultScope(ExcelExportDefaultScope.SELECTED);
        Assert.assertEquals(ExcelExportDefaultScope.SELECTED, toggledScope.resolveDefaultScope());
        Assert.assertEquals(ExcelExportHeaderMode.ORIGINAL_NAME, toggledScope.resolveHeaderMode());
        Assert.assertTrue(toggledScope.resolveExportOriginalSql());
        Assert.assertEquals(ExcelExportDefaultScope.ALL, defaults.resolveDefaultScope());

        ExcelExportSettingsState toggledHeader = toggledScope.withHeaderMode(ExcelExportHeaderMode.COLUMN_COMMENT);
        Assert.assertEquals(ExcelExportDefaultScope.SELECTED, toggledHeader.resolveDefaultScope());
        Assert.assertEquals(ExcelExportHeaderMode.COLUMN_COMMENT, toggledHeader.resolveHeaderMode());
        Assert.assertTrue(toggledHeader.resolveExportOriginalSql());

        ExcelExportSettingsState toggledSql = toggledHeader.withExportOriginalSql(false);
        Assert.assertEquals(ExcelExportDefaultScope.SELECTED, toggledSql.resolveDefaultScope());
        Assert.assertEquals(ExcelExportHeaderMode.COLUMN_COMMENT, toggledSql.resolveHeaderMode());
        Assert.assertFalse(toggledSql.resolveExportOriginalSql());

        MybatisXSettings settings = new MybatisXSettings();
        int[] notifications = {0};
        Runnable listener = () -> notifications[0]++;
        settings.addExcelExportSettingsChangeListener(listener);
        settings.updateExcelExportDefaultScope(ExcelExportDefaultScope.ALL);
        Assert.assertEquals(0, notifications[0]);
        settings.updateExcelExportDefaultScope(ExcelExportDefaultScope.SELECTED);
        Assert.assertEquals(1, notifications[0]);
        Assert.assertEquals(ExcelExportDefaultScope.SELECTED, settings.getExcelExport().resolveDefaultScope());
        Assert.assertEquals(ExcelExportHeaderMode.ORIGINAL_NAME, settings.getExcelExport().resolveHeaderMode());
        Assert.assertTrue(settings.getExcelExport().resolveExportOriginalSql());

        settings.updateExcelExportHeaderMode(ExcelExportHeaderMode.COLUMN_COMMENT);
        Assert.assertEquals(2, notifications[0]);
        Assert.assertEquals(ExcelExportDefaultScope.SELECTED, settings.getExcelExport().resolveDefaultScope());
        Assert.assertEquals(ExcelExportHeaderMode.COLUMN_COMMENT, settings.getExcelExport().resolveHeaderMode());

        settings.updateExcelExportHeaderMode(ExcelExportHeaderMode.COLUMN_COMMENT);
        Assert.assertEquals(2, notifications[0]);

        settings.updateExcelExportOriginalSql(true);
        Assert.assertEquals(2, notifications[0]);
        settings.updateExcelExportOriginalSql(false);
        Assert.assertEquals(3, notifications[0]);
        Assert.assertFalse(settings.getExcelExport().resolveExportOriginalSql());
        settings.updateExcelExportOriginalSql(false);
        Assert.assertEquals(3, notifications[0]);
        settings.updateExcelExportOriginalSql(true);
        Assert.assertEquals(4, notifications[0]);
        Assert.assertTrue(settings.getExcelExport().resolveExportOriginalSql());
        settings.removeExcelExportSettingsChangeListener(listener);
    }

    private static void assertOrigin(ColumnOrigin origin, String expectedTable, String expectedColumn, boolean expectedComputed) {
        Assert.assertEquals(expectedComputed, origin.expressionComputed());
        Assert.assertEquals(expectedTable, origin.tableName());
        Assert.assertEquals(expectedColumn, origin.columnName());
    }
}
