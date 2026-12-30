package com.baomidou.plugin.idea.mybatisx.sqlconvert.sample;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlStatementSource;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.sample.SqlVariableColumnBindingExtractor.ExtractionResult;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.sample.SqlVariableColumnBindingExtractor.VariableColumnBinding;
import org.junit.Test;

import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class SqlVariableColumnBindingExtractorTest {

    @Test
    public void testMultiTableJoinWithAliasesForeachAndStaticPredicates() {
        String xml = """
            SELECT tp.id AS positionId, tp.tag_uid AS tagUid, wl.location_no AS locationNo
            FROM mrc_tag_position tp
            INNER JOIN mrc_asset_tag mat ON tp.tag_uid = mat.tag_uid AND mat.deleted = 0
            INNER JOIN ftw_warehouse_location wl ON mat.last_location_no = wl.location_no AND wl.deleted = 0
            WHERE tp.deleted = 0
              AND tp.subject_no = #{subjectNo}
              AND tp.avail_qty > 0
              AND wl.warehouse_no = #{warehouseNo}
              AND wl.warehouse_area_no = #{areaNo}
              <if test="lastId != null">
                AND tp.id > #{lastId}
              </if>
              <if test="assignedSkuCodes != null and assignedSkuCodes.size() > 0">
                AND tp.item_code IN (
                  <foreach collection="assignedSkuCodes" item="sku" separator=",">
                    #{sku}
                  </foreach>
                )
              </if>
            ORDER BY tp.id ASC
            LIMIT #{limit}
            """;

        ExtractionResult result = SqlVariableColumnBindingExtractor.extractFromRawXml(xml);

        assertEquals(3, result.tables().size());
        assertEquals("mrc_tag_position", result.tables().get(0).tableName());
        assertEquals("tp", result.tables().get(0).alias());
        assertTrue(result.tables().get(0).mainTable());

        VariableColumnBinding subject = result.variableBindings().get("subjectNo");
        assertNotNull(subject);
        assertEquals("mrc_tag_position", subject.tableName());
        assertEquals("subject_no", subject.columnName());

        VariableColumnBinding warehouse = result.variableBindings().get("warehouseNo");
        assertNotNull(warehouse);
        assertEquals("ftw_warehouse_location", warehouse.tableName());
        assertEquals("warehouse_no", warehouse.columnName());

        VariableColumnBinding area = result.variableBindings().get("areaNo");
        assertNotNull(area);
        assertEquals("ftw_warehouse_location", area.tableName());
        assertEquals("warehouse_area_no", area.columnName());

        VariableColumnBinding skuCodes = result.variableBindings().get("assignedSkuCodes");
        assertNotNull(skuCodes);
        assertEquals("mrc_tag_position", skuCodes.tableName());
        assertEquals("item_code", skuCodes.columnName());
        assertEquals("IN", skuCodes.operator());

        assertTrue(result.staticPredicates().contains("tp.deleted = 0"));
        assertTrue(result.staticPredicates().contains("tp.avail_qty > 0"));
    }

    @Test
    public void testIncludeExpansionReversedConditionAndBetween() {
        SqlStatementSource source = new SqlStatementSource(
            "test#select",
            "com.example.OrderMapper",
            "selectOrders",
            "select",
            """
            SELECT * FROM oms_order o
            <where>
              <include refid="Common_Filter"/>
              AND #{tenantId} = o.tenant_id
              AND o.create_time BETWEEN #{startTime} AND #{endTime}
            </where>
            """,
            Map.of("Common_Filter", "o.deleted = 0 AND o.order_no LIKE CONCAT('%', #{orderNo}, '%')"),
            Map.of(),
            Map.of(),
            Map.of(),
            null
        );

        ExtractionResult result = SqlVariableColumnBindingExtractor.extract(source);

        assertEquals("order_no", result.variableBindings().get("orderNo").columnName());
        assertEquals("tenant_id", result.variableBindings().get("tenantId").columnName());
        assertEquals("create_time", result.variableBindings().get("startTime").columnName());
        assertEquals("create_time", result.variableBindings().get("endTime").columnName());
        assertTrue(result.staticPredicates().contains("o.deleted = 0"));
    }
}
