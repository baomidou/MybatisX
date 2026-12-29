package com.baomidou.plugin.idea.mybatisx.sqlconvert.method;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.engine.MybatisXmlSqlConverter;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.engine.SqlVariableExtractor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.WrapperSqlIr.Combinator;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.WrapperSqlIr.CompareOp;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.WrapperSqlIr.ConditionNode;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.WrapperSqlIr.DynamicGuard;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.WrapperSqlIr.OperationKind;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.WrapperSqlIr.OrderByItem;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.WrapperSqlIr.ValueExpr;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlConversionResult;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlFormatStyle;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlStatementSource;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableSpec;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableType;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableValue;
import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Pure JUnit4 tests for {@link WrapperSqlRenderer}, {@link LogicDeleteConfig},
 * {@link LogicDeleteResolver} YAML/properties parsing, and annotation CDATA normalization.
 */
public class WrapperSqlRendererTest {

    @Test
    public void testDynamicSelectWithEqAndEqIfPresentAndLogicDeleteSwitching() {
        LogicDeleteConfig logicDelete = LogicDeleteConfig.detected(
            "deleted", "0", "1", "@TableLogic (BaseDO.deleted)", "deleted", "0", "1"
        );
        WrapperSqlIr ir = new WrapperSqlIr(
            "com.example.StocktakingResultDetailMapper",
            "selectListByTaskNoAndSkuCode",
            "/src/StocktakingResultDetailMapper.java",
            OperationKind.SELECT_LIST,
            "ftw_stocktaking_result_detail",
            List.of("id", "task_no", "sku_code", "deleted"),
            List.of(),
            false,
            List.of(),
            List.of(
                new ConditionNode.Comparison("task_no", CompareOp.EQ,
                    new ValueExpr.Variable("taskNo", SqlVariableType.STRING, null, "String"),
                    DynamicGuard.ALWAYS),
                new ConditionNode.Comparison("sku_code", CompareOp.EQ,
                    new ValueExpr.Variable("skuCode", SqlVariableType.STRING, null, "String"),
                    new DynamicGuard.NotBlank("skuCode"))
            ),
            List.of(),
            null,
            List.of(new OrderByItem("id", false, DynamicGuard.ALWAYS)),
            null,
            null,
            logicDelete,
            Map.of("taskNo", SqlVariableType.STRING, "skuCode", SqlVariableType.STRING),
            Map.of(),
            Map.of("taskNo", "String", "skuCode", "String"),
            List.of(),
            false
        );

        SqlStatementSource autoSource = WrapperSqlRenderer.toStatementSource(ir, LogicDeleteMode.AUTO);
        assertEquals(SqlStatementSource.SourceKind.DEFAULT_WRAPPER, autoSource.getSourceKind());
        assertTrue(autoSource.supportsLogicDeleteSwitching());

        List<SqlVariableSpec> specs = SqlVariableExtractor.extract(autoSource);
        assertEquals(2, specs.size());

        // Case 1: skuCode disabled -> omitted from WHERE, deleted = 0 present
        Map<String, SqlVariableValue> vals = new LinkedHashMap<>();
        vals.put("taskNo", new SqlVariableValue(true, SqlVariableType.STRING, "TASK001"));
        vals.put("skuCode", new SqlVariableValue(false, SqlVariableType.STRING, ""));

        SqlConversionResult r1 = MybatisXmlSqlConverter.convert(autoSource, specs, vals, SqlFormatStyle.SINGLE_LINE, null, "mysql");
        assertTrue(r1.getWarnings().isEmpty());
        String sql1 = r1.getExecutableSql();
        assertTrue("Expected deleted = 0 in AUTO mode: " + sql1, sql1.contains("deleted = 0"));
        assertTrue("Expected task_no = 'TASK001': " + sql1, sql1.contains("task_no = 'TASK001'"));
        assertFalse("sku_code must be omitted when disabled: " + sql1, sql1.contains("sku_code ="));
        assertTrue("Expected ORDER BY id DESC: " + sql1, sql1.toUpperCase().contains("ORDER BY ID DESC"));

        // Case 2: skuCode enabled -> included in WHERE
        vals.put("skuCode", new SqlVariableValue(true, SqlVariableType.STRING, "SKU-99"));
        SqlConversionResult r2 = MybatisXmlSqlConverter.convert(autoSource, specs, vals, SqlFormatStyle.SINGLE_LINE, null, "mysql");
        assertTrue(r2.getExecutableSql().contains("sku_code = 'SKU-99'"));

        // Case 3: Switch live to PHYSICAL mode -> deleted = 0 disappears!
        SqlStatementSource physicalSource = autoSource.withLogicDeleteMode(LogicDeleteMode.PHYSICAL);
        assertEquals(LogicDeleteMode.PHYSICAL, physicalSource.getLogicDeleteMode());
        SqlConversionResult r3 = MybatisXmlSqlConverter.convert(physicalSource, specs, vals, SqlFormatStyle.SINGLE_LINE, null, "mysql");
        assertFalse("PHYSICAL mode must not include deleted = 0: " + r3.getExecutableSql(),
            r3.getExecutableSql().contains("deleted = 0"));
        assertTrue(r3.getExecutableSql().contains("task_no = 'TASK001'"));
    }

    @Test
    public void testDeleteAcrossAllThreeLogicDeleteModes() {
        LogicDeleteConfig noDetected = LogicDeleteConfig.none("is_deleted", "0", "1");
        WrapperSqlIr ir = new WrapperSqlIr(
            "com.example.OrderMapper",
            "deleteByTaskNo",
            null,
            OperationKind.DELETE,
            "t_order",
            List.of("id", "task_no"),
            List.of(),
            false,
            List.of(),
            List.of(new ConditionNode.Comparison("task_no", CompareOp.EQ,
                new ValueExpr.Variable("taskNo", SqlVariableType.STRING, null, "String"),
                DynamicGuard.ALWAYS)),
            List.of(),
            null,
            List.of(),
            null,
            null,
            noDetected,
            Map.of("taskNo", SqlVariableType.STRING),
            Map.of(),
            Map.of(),
            List.of(),
            false
        );

        // AUTO (nothing detected) -> physical DELETE
        WrapperSqlRenderer.RenderedStatement auto = WrapperSqlRenderer.render(ir, LogicDeleteMode.AUTO);
        assertEquals("delete", auto.tagName());
        assertTrue(auto.rawXmlBody().startsWith("DELETE FROM t_order"));

        // LOGIC_DELETE (forced) -> soft-delete UPDATE using fallback column/values
        WrapperSqlRenderer.RenderedStatement forced = WrapperSqlRenderer.render(ir, LogicDeleteMode.LOGIC_DELETE);
        assertEquals("update", forced.tagName());
        assertTrue(forced.rawXmlBody().contains("UPDATE t_order"));
        assertTrue(forced.rawXmlBody().contains("SET is_deleted = 1"));
        assertTrue(forced.rawXmlBody().contains("is_deleted = 0"));

        // PHYSICAL -> physical DELETE
        WrapperSqlRenderer.RenderedStatement physical = WrapperSqlRenderer.render(ir, LogicDeleteMode.PHYSICAL);
        assertEquals("delete", physical.tagName());
        assertTrue(physical.rawXmlBody().startsWith("DELETE FROM t_order"));
    }

    @Test
    public void testBetweenIfPresentThreeBranchesAndInForeach() {
        WrapperSqlIr ir = new WrapperSqlIr(
            "com.example.OrderMapper",
            "selectByRangeAndCodes",
            null,
            OperationKind.SELECT_LIST,
            "t_order",
            List.of("id", "sku_code", "create_time"),
            List.of(),
            false,
            List.of(),
            List.of(
                new ConditionNode.Between(
                    "create_time",
                    false,
                    new ValueExpr.Variable("startTime", SqlVariableType.DATETIME, null, "LocalDateTime"),
                    new ValueExpr.Variable("endTime", SqlVariableType.DATETIME, null, "LocalDateTime"),
                    true,
                    DynamicGuard.ALWAYS
                ),
                new ConditionNode.In(
                    "sku_code",
                    false,
                    new ValueExpr.Variable("skuCodes", SqlVariableType.COLLECTION, SqlVariableType.STRING, "Collection<String>"),
                    new DynamicGuard.NotEmptyCollection("skuCodes")
                )
            ),
            List.of(),
            null,
            List.of(),
            null,
            null,
            LogicDeleteConfig.none("deleted", "0", "1"),
            Map.of(
                "startTime", SqlVariableType.DATETIME,
                "endTime", SqlVariableType.DATETIME,
                "skuCodes", SqlVariableType.COLLECTION
            ),
            Map.of("skuCodes", SqlVariableType.STRING),
            Map.of(),
            List.of(),
            false
        );

        SqlStatementSource source = WrapperSqlRenderer.toStatementSource(ir, LogicDeleteMode.AUTO);
        List<SqlVariableSpec> specs = SqlVariableExtractor.extract(source);

        // Both start and end + skuCodes
        Map<String, SqlVariableValue> vals = new LinkedHashMap<>();
        vals.put("startTime", new SqlVariableValue(true, SqlVariableType.DATETIME, "2026-01-01 00:00:00"));
        vals.put("endTime", new SqlVariableValue(true, SqlVariableType.DATETIME, "2026-01-31 23:59:59"));
        vals.put("skuCodes", new SqlVariableValue(true, SqlVariableType.COLLECTION, "A01, A02"));

        SqlConversionResult both = MybatisXmlSqlConverter.convert(source, specs, vals, SqlFormatStyle.SINGLE_LINE, null, "mysql");
        assertTrue(both.getExecutableSql().contains("BETWEEN '2026-01-01 00:00:00' AND '2026-01-31 23:59:59'"));
        assertTrue(both.getExecutableSql().contains("sku_code IN ('A01', 'A02')"));

        // Start only -> >=
        vals.put("endTime", new SqlVariableValue(false, SqlVariableType.DATETIME, ""));
        vals.put("skuCodes", new SqlVariableValue(false, SqlVariableType.COLLECTION, ""));
        SqlConversionResult startOnly = MybatisXmlSqlConverter.convert(source, specs, vals, SqlFormatStyle.SINGLE_LINE, null, "mysql");
        assertTrue(startOnly.getExecutableSql().contains("create_time >= '2026-01-01 00:00:00'"));
        assertFalse(startOnly.getExecutableSql().contains("sku_code IN"));

        // End only -> <=
        vals.put("startTime", new SqlVariableValue(false, SqlVariableType.DATETIME, ""));
        vals.put("endTime", new SqlVariableValue(true, SqlVariableType.DATETIME, "2026-01-31 23:59:59"));
        SqlConversionResult endOnly = MybatisXmlSqlConverter.convert(source, specs, vals, SqlFormatStyle.SINGLE_LINE, null, "mysql");
        assertTrue(endOnly.getExecutableSql().contains("create_time <= '2026-01-31 23:59:59'"));
    }

    @Test
    public void testNestedLogicalGroupDropsWhenAllInnerGuardsDisabled() {
        WrapperSqlIr ir = new WrapperSqlIr(
            "com.example.OrderMapper",
            "selectNested",
            null,
            OperationKind.SELECT_LIST,
            "t_order",
            List.of("id", "name", "code"),
            List.of(),
            false,
            List.of(),
            List.of(
                new ConditionNode.LogicalGroup(
                    Combinator.OR,
                    List.of(
                        new ConditionNode.Comparison("name", CompareOp.LIKE,
                            new ValueExpr.Variable("kw", SqlVariableType.STRING, null, "String"),
                            new DynamicGuard.NotBlank("kw")),
                        new ConditionNode.Comparison("code", CompareOp.EQ,
                            new ValueExpr.Variable("kw", SqlVariableType.STRING, null, "String"),
                            new DynamicGuard.NotBlank("kw"))
                    ),
                    DynamicGuard.ALWAYS
                )
            ),
            List.of(),
            null,
            List.of(),
            null,
            null,
            LogicDeleteConfig.none("deleted", "0", "1"),
            Map.of("kw", SqlVariableType.STRING),
            Map.of(),
            Map.of(),
            List.of(),
            false
        );

        SqlStatementSource source = WrapperSqlRenderer.toStatementSource(ir, LogicDeleteMode.AUTO);
        List<SqlVariableSpec> specs = SqlVariableExtractor.extract(source);

        // Disabled -> empty WHERE omitted completely (no dangling "WHERE ()")
        Map<String, SqlVariableValue> disabledVals = Map.of("kw", new SqlVariableValue(false, SqlVariableType.STRING, ""));
        SqlConversionResult r1 = MybatisXmlSqlConverter.convert(source, specs, disabledVals, SqlFormatStyle.SINGLE_LINE, null, "mysql");
        assertFalse("Empty nested group must vanish: " + r1.getExecutableSql(), r1.getExecutableSql().contains("WHERE"));

        // Enabled -> clean parenthesized OR group
        Map<String, SqlVariableValue> enabledVals = Map.of("kw", new SqlVariableValue(true, SqlVariableType.STRING, "ABC"));
        SqlConversionResult r2 = MybatisXmlSqlConverter.convert(source, specs, enabledVals, SqlFormatStyle.SINGLE_LINE, null, "mysql");
        assertTrue(r2.getExecutableSql().contains("(name LIKE CONCAT('%', 'ABC', '%') OR code = 'ABC')"));
    }

    @Test
    public void testAnnotationPlainSqlWithRawLessThanSurvivesXmlScanning() {
        String rawUpdateSql = """
            UPDATE ftw_stocktaking_result_detail d
            SET d.stocktaking_result = CASE WHEN COALESCE(d.scan_qty, 0) < d.system_qty THEN 'LOSS' ELSE 'GAIN' END
            WHERE d.deleted = b'0' AND d.task_no = #{taskNo} AND d.sku_code != #{unmatchedSkuCode}
            """;
        String xmlBody = MapperMethodSqlExtractor.normalizeAnnotationSqlToXmlBody(rawUpdateSql, false);
        SqlStatementSource source = new SqlStatementSource(
            "test#updateDetail",
            "com.example.StocktakingResultDetailMapper",
            "updateDetailFromTagSummary",
            "update",
            xmlBody,
            Map.of(),
            Map.of("taskNo", SqlVariableType.STRING, "unmatchedSkuCode", SqlVariableType.STRING),
            Map.of(),
            Map.of(),
            null,
            SqlStatementSource.SourceKind.ANNOTATION,
            List.of(),
            null,
            null
        );

        List<SqlVariableSpec> specs = SqlVariableExtractor.extract(source);
        assertEquals(2, specs.size());
        Map<String, SqlVariableValue> vals = Map.of(
            "taskNo", new SqlVariableValue(true, SqlVariableType.STRING, "T-100"),
            "unmatchedSkuCode", new SqlVariableValue(true, SqlVariableType.STRING, "UNMATCHED")
        );
        SqlConversionResult result = MybatisXmlSqlConverter.convert(source, specs, vals, SqlFormatStyle.SINGLE_LINE, null, "mysql");
        assertTrue("No XML parse errors expected: " + result.getWarnings(), result.getWarnings().isEmpty());
        assertTrue(result.getExecutableSql().contains("< d.system_qty"));
        assertTrue(result.getExecutableSql().contains("d.task_no = 'T-100'"));
        assertEquals("StocktakingResultDetailMapper.updateDetailFromTagSummary (@Update)", source.getDisplayTitle());
    }

    @Test
    public void testLogicDeleteYamlAndPropertiesParsers() {
        String yaml = """
            mybatis-plus:
              global-config:
                db-config:
                  logic-delete-field: deleted
                  logic-delete-value: 1 # soft deleted
                  logic-not-delete-value: 0
            """;
        LogicDeleteResolver.GlobalLogicDeleteProps fromYaml = LogicDeleteResolver.parseYamlText(yaml, "application.yml");
        assertEquals("deleted", fromYaml.field());
        assertEquals("0", fromYaml.notDeleteValue());
        assertEquals("1", fromYaml.deleteValue());

        String props = """
            mybatis-plus.global-config.db-config.logic-delete-field=is_del
            mybatis-plus.global-config.db-config.logic-not-delete-value='N'
            mybatis-plus.global-config.db-config.logic-delete-value='Y'
            """;
        LogicDeleteResolver.GlobalLogicDeleteProps fromProps = LogicDeleteResolver.parsePropertiesText(props, "application.properties");
        assertEquals("is_del", fromProps.field());
        assertEquals("N", fromProps.notDeleteValue());
        assertEquals("Y", fromProps.deleteValue());
    }
}
