package com.baomidou.plugin.idea.mybatisx.sqlconvert.sample;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableSpec;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableType;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.sample.SqlVariableColumnBindingExtractor.ExtractionResult;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class DbRecentValueSamplerTest {

    private static final String SAMPLE_JOIN_XML = """
        SELECT tp.id
        FROM mrc_tag_position tp
        INNER JOIN mrc_asset_tag mat ON tp.tag_uid = mat.tag_uid AND mat.deleted = 0
        INNER JOIN ftw_warehouse_location wl ON mat.last_location_no = wl.location_no AND wl.deleted = 0
        WHERE tp.deleted = 0
          AND tp.subject_no = #{subjectNo}
          AND wl.warehouse_no = #{warehouseNo}
          AND wl.warehouse_area_no = #{areaNo}
        LIMIT #{limit}
        """;

    private List<SqlVariableSpec> specs;
    private ExtractionResult extraction;

    @Before
    public void setUp() {
        DbRecentValueSampler.clearCache();
        specs = List.of(
            new SqlVariableSpec("subjectNo", SqlVariableType.STRING, true, false, null, null, null, null),
            new SqlVariableSpec("warehouseNo", SqlVariableType.STRING, true, false, null, null, null, null),
            new SqlVariableSpec("areaNo", SqlVariableType.STRING, true, false, null, null, null, null),
            new SqlVariableSpec("limit", SqlVariableType.NUMBER, true, false, null, null, null, null, SqlVariableSpec.PaginationRole.LIMIT)
        );
        extraction = SqlVariableColumnBindingExtractor.extractFromRawXml(SAMPLE_JOIN_XML);
    }

    @Test
    public void testJointSamplingDetectsUpdateAndCreateSortColumnsAndBuildsTuples() {
        List<String> executedSqls = new ArrayList<>();
        StubBridge bridge = new StubBridge(
            Map.of("mrc_tag_position", List.of(
                new SqlExecutionBridge.ColumnDescriptor("id", "mrc_tag_position", "BIGINT", false, true, true, null),
                new SqlExecutionBridge.ColumnDescriptor("create_time", "mrc_tag_position", "DATETIME", false, false, false, null),
                new SqlExecutionBridge.ColumnDescriptor("update_time", "mrc_tag_position", "DATETIME", false, false, false, null)
            )),
            req -> {
                executedSqls.add(req.sql());
                return SqlExecutionBridge.SqlExecutionOutcome.resultSet(
                    List.of("v_0", "v_1", "v_2", "__sort_ts"),
                    List.of("VARCHAR", "VARCHAR", "VARCHAR", "DATETIME"),
                    List.of(
                        List.of("SUBJ_01", "WH_01", "AREA_A", "2026-12-30 10:15:00"),
                        List.of("SUBJ_01", "WH_01", "AREA_A", "2026-12-30 10:10:00"), // duplicate tuple should be deduped
                        List.of("SUBJ_02", "WH_02", "AREA_B", "2026-12-29 18:00:00")
                    ),
                    false,
                    12
                );
            }
        );

        DbRecentSampleResult res = DbRecentValueSampler.sample(
            bridge, "ds1", "test_db", "mysql", "stmt1",
            extraction, specs, RecentSortMode.UPDATE_TIME, true, null
        );

        assertTrue(res.success());
        assertFalse(res.degradedToSingleColumn());
        assertEquals("update_time", res.sortColumnUsed());
        assertEquals(1, executedSqls.size());
        assertTrue(executedSqls.get(0).contains("ORDER BY `tp`.`update_time` DESC LIMIT 30"));
        assertTrue(executedSqls.get(0).contains("INNER JOIN `mrc_asset_tag` `mat`"));
        assertTrue(executedSqls.get(0).contains("INNER JOIN `ftw_warehouse_location` `wl`"));
        assertTrue(executedSqls.get(0).contains("tp.deleted = 0"));

        assertEquals(2, res.tuples().size());
        assertEquals("SUBJ_01", res.tuples().get(0).valuesByVariable().get("subjectNo"));
        assertEquals("AREA_A", res.tuples().get(0).valuesByVariable().get("areaNo"));
        assertEquals("12-30 10:15", res.tuples().get(0).timestampDisplay());

        assertEquals(List.of("SUBJ_01", "SUBJ_02"), res.valuesByVariable().get("subjectNo"));
        assertEquals(List.of("WH_01", "WH_02"), res.valuesByVariable().get("warehouseNo"));
        assertEquals(List.of("AREA_A", "AREA_B"), res.valuesByVariable().get("areaNo"));

        // Switch sort mode to CREATE_TIME
        executedSqls.clear();
        DbRecentSampleResult createRes = DbRecentValueSampler.sample(
            bridge, "ds1", "test_db", "mysql", "stmt1",
            extraction, specs, RecentSortMode.CREATE_TIME, true, null
        );
        assertEquals("create_time", createRes.sortColumnUsed());
        assertTrue(executedSqls.get(0).contains("ORDER BY `tp`.`create_time` DESC"));
    }

    @Test
    public void testFallbackToSingleColumnQueriesWhenJointQueryFails() {
        List<String> executedSqls = new ArrayList<>();
        StubBridge bridge = new StubBridge(
            Map.of(
                "mrc_tag_position", List.of(
                    new SqlExecutionBridge.ColumnDescriptor("id", "mrc_tag_position", "BIGINT", false, true, true, null)
                ),
                "ftw_warehouse_location", List.of(
                    new SqlExecutionBridge.ColumnDescriptor("id", "ftw_warehouse_location", "BIGINT", false, true, true, null)
                )
            ),
            req -> {
                executedSqls.add(req.sql());
                if (req.sql().contains("JOIN")) {
                    return SqlExecutionBridge.SqlExecutionOutcome.failure("JOIN timeout", 100);
                }
                if (req.sql().contains("`subject_no`")) {
                    return SqlExecutionBridge.SqlExecutionOutcome.resultSet(
                        List.of("subject_no"), List.of("VARCHAR"),
                        List.of(List.of("S_FALLBACK_1"), List.of("S_FALLBACK_2")), false, 5
                    );
                }
                if (req.sql().contains("`warehouse_no`")) {
                    return SqlExecutionBridge.SqlExecutionOutcome.resultSet(
                        List.of("warehouse_no"), List.of("VARCHAR"),
                        List.of(List.of("W_FALLBACK_1")), false, 5
                    );
                }
                return SqlExecutionBridge.SqlExecutionOutcome.resultSet(
                    List.of("warehouse_area_no"), List.of("VARCHAR"),
                    List.of(List.of("A_FALLBACK_1")), false, 5
                );
            }
        );

        DbRecentSampleResult res = DbRecentValueSampler.sample(
            bridge, "ds1", "test_db", "mysql", "stmt_fallback",
            extraction, specs, RecentSortMode.UPDATE_TIME, true, null
        );

        assertTrue(res.success());
        assertTrue(res.degradedToSingleColumn());
        assertTrue(res.tuples().isEmpty());
        assertEquals(List.of("S_FALLBACK_1", "S_FALLBACK_2"), res.valuesByVariable().get("subjectNo"));
        assertEquals(List.of("W_FALLBACK_1"), res.valuesByVariable().get("warehouseNo"));
        assertEquals(List.of("A_FALLBACK_1"), res.valuesByVariable().get("areaNo"));
    }

    @Test
    public void testDialectPaginationSqlFormatting() {
        List<SqlVariableColumnBindingExtractor.VariableColumnBinding> bindings =
            DbRecentValueSampler.collectSampleableBindings(extraction, specs);

        String pgSql = DbRecentValueSampler.buildJointSampleSql(extraction, bindings, "update_time", "postgresql");
        assertNotNull(pgSql);
        assertTrue(pgSql.contains("\"tp\".\"subject_no\""));
        assertTrue(pgSql.endsWith("LIMIT 30"));

        String oracleSql = DbRecentValueSampler.buildJointSampleSql(extraction, bindings, "update_time", "oracle");
        assertNotNull(oracleSql);
        assertTrue(oracleSql.endsWith("FETCH FIRST 30 ROWS ONLY"));

        String mssqlSql = DbRecentValueSampler.buildJointSampleSql(extraction, bindings, "update_time", "sqlserver");
        assertNotNull(mssqlSql);
        assertTrue(mssqlSql.startsWith("SELECT TOP 30 [tp].[subject_no]"));
    }

    private static final class StubBridge implements SqlExecutionBridge {
        private final Map<String, List<ColumnDescriptor>> columnsByTable;
        private final java.util.function.Function<SqlExecutionRequest, SqlExecutionOutcome> executor;

        StubBridge(Map<String, List<ColumnDescriptor>> columnsByTable,
                   java.util.function.Function<SqlExecutionRequest, SqlExecutionOutcome> executor) {
            this.columnsByTable = columnsByTable;
            this.executor = executor;
        }

        @Override
        public @NotNull List<DataSourceDescriptor> listDataSources() {
            return List.of();
        }

        @Override
        public @NotNull List<SchemaDescriptor> listSchemas(@NotNull String dataSourceId) {
            return List.of();
        }

        @Override
        public @NotNull List<ColumnDescriptor> listColumns(@NotNull String dataSourceId,
                                                           @Nullable String schemaKey,
                                                           @NotNull String tableName) {
            return columnsByTable.getOrDefault(tableName, List.of());
        }

        @Override
        public @Nullable String suggestFormatterDialect(@NotNull String dataSourceId) {
            return "mysql";
        }

        @Override
        public @NotNull SqlExecutionOutcome executeSql(@NotNull SqlExecutionRequest request,
                                                       @Nullable Consumer<Runnable> cancelHookRegistrar) {
            return executor.apply(request);
        }

        @Override
        public boolean openInConsole(@NotNull String dataSourceId, @Nullable String schemaKey, @NotNull String sql) {
            return false;
        }
    }
}
