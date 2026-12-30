package com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.dto;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.ResultColumnMeta;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.ResultSelectionData;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.dto.DtoCodeGenerator.DtoClassOptions;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.dto.DtoCodeGenerator.DtoGenerationOptions;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.dto.DtoCodeGenerator.ExistingFieldInfo;
import org.junit.Test;

import java.math.BigDecimal;
import java.sql.Types;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DtoCodeGeneratorTest {

    @Test
    public void inferDefaultClassName_fromTableOrMethod() {
        assertEquals("TagPositionDTO", DtoCodeGenerator.inferDefaultClassName("tag_position", null));
        assertEquals("TagPositionDTO", DtoCodeGenerator.inferDefaultClassName("db.tag_position", null));
        assertEquals("PageByWarehouseAreaDTO", DtoCodeGenerator.inferDefaultClassName(null, "selectPageByWarehouseArea"));
        assertEquals("OrderDTO", DtoCodeGenerator.inferDefaultClassName("order_dto", null));
        assertEquals("QueryResultDTO", DtoCodeGenerator.inferDefaultClassName("MY_TABLE", null));
    }

    @Test
    public void toCamelCase_handlesSnakeAndExistingCamelCase() {
        assertEquals("positionId", DtoCodeGenerator.toCamelCase("position_id"));
        assertEquals("tagUid", DtoCodeGenerator.toCamelCase("tagUid"));
        assertEquals("skuName", DtoCodeGenerator.toCamelCase("skuName"));
        assertEquals("epc", DtoCodeGenerator.toCamelCase("EPC"));
    }

    @Test
    public void inferJavaType_mapsCommonJdbcTypes() {
        assertEquals("java.lang.Long", DtoCodeGenerator.inferJavaType(col(0, "id", "BIGINT", Types.BIGINT)));
        assertEquals("java.lang.Integer", DtoCodeGenerator.inferJavaType(col(1, "qty", "INT", Types.INTEGER)));
        assertEquals("java.lang.Boolean", DtoCodeGenerator.inferJavaType(col(2, "deleted", "TINYINT(1)", Types.TINYINT)));
        assertEquals("java.math.BigDecimal", DtoCodeGenerator.inferJavaType(col(3, "amount", "DECIMAL", Types.DECIMAL)));
        assertEquals("java.time.LocalDate", DtoCodeGenerator.inferJavaType(col(4, "biz_date", "DATE", Types.DATE)));
        assertEquals("java.time.LocalDateTime", DtoCodeGenerator.inferJavaType(col(5, "created_at", "DATETIME", Types.TIMESTAMP)));
        assertEquals("java.lang.String", DtoCodeGenerator.inferJavaType(col(6, "sku_code", "VARCHAR", Types.VARCHAR)));
    }

    @Test
    public void generateInstantiationCode_setterSingleAndNullHandling() {
        ResultSelectionData selection = sampleSelection(List.of(
            Arrays.asList(10489L, "SKU001", null, new BigDecimal("12.50"), LocalDateTime.of(2026, 12, 30, 10, 15, 0))
        ));
        List<DtoFieldSpec> fields = DtoCodeGenerator.buildFieldsForNewDto(selection, null);
        DtoTargetSpec target = new DtoTargetSpec(
            "PositionDTO", "com.demo", false,
            DtoGenerationStyle.SETTER, DtoGenerationStyle.SETTER,
            false, true, false, false, List.of(), fields, 5, 5
        );

        String skippedNulls = DtoCodeGenerator.generateInstantiationCode(selection, target, new DtoGenerationOptions(DtoListWrapper.LIST_OF, false));
        assertTrue(skippedNulls.contains("PositionDTO dto = new PositionDTO();"));
        assertTrue(skippedNulls.contains("dto.setPositionId(10489L);"));
        assertTrue(skippedNulls.contains("dto.setSkuCode(\"SKU001\");"));
        assertTrue(skippedNulls.contains("dto.setAmount(new BigDecimal(\"12.50\"));"));
        assertTrue(skippedNulls.contains("dto.setCreatedAt(LocalDateTime.parse(\"2026-12-30T10:15:00\"));"));
        assertFalse(skippedNulls.contains("setRemark("));

        String withNulls = DtoCodeGenerator.generateInstantiationCode(selection, target, new DtoGenerationOptions(DtoListWrapper.LIST_OF, true));
        assertTrue(withNulls.contains("dto.setRemark(null);"));
    }

    @Test
    public void generateInstantiationCode_builderMultiRowWithListWrappers() {
        ResultSelectionData selection = sampleSelection(List.of(
            Arrays.asList(1L, "A", "ok", new BigDecimal("1.00"), LocalDateTime.of(2026, 1, 1, 0, 0, 0)),
            Arrays.asList(2L, "B", null, new BigDecimal("2.00"), LocalDateTime.of(2026, 1, 2, 0, 0, 0))
        ));
        List<DtoFieldSpec> fields = DtoCodeGenerator.buildFieldsForNewDto(selection, null);
        DtoTargetSpec target = new DtoTargetSpec(
            "ItemDTO", null, false,
            DtoGenerationStyle.BUILDER, DtoGenerationStyle.BUILDER,
            true, true, true, false, List.of(), fields, 5, 5
        );

        String listOf = DtoCodeGenerator.generateInstantiationCode(selection, target, new DtoGenerationOptions(DtoListWrapper.LIST_OF, false));
        assertTrue(listOf.startsWith("List<ItemDTO> list = List.of("));
        assertTrue(listOf.contains("ItemDTO.builder()"));
        assertTrue(listOf.contains(".positionId(1L)"));
        assertTrue(listOf.contains(".positionId(2L)"));
        assertTrue(listOf.contains(".remark(\"ok\")"));

        String arraysAsList = DtoCodeGenerator.generateInstantiationCode(selection, target, new DtoGenerationOptions(DtoListWrapper.ARRAYS_AS_LIST, false));
        assertTrue(arraysAsList.startsWith("List<ItemDTO> list = Arrays.asList("));
    }

    @Test
    public void generateInstantiationCode_constructorPreservesOrderAndNullPlaceholders() {
        ResultSelectionData selection = sampleSelection(List.of(
            Arrays.asList(10L, "SKU-1", null, new BigDecimal("9.99"), LocalDateTime.of(2026, 5, 1, 8, 30, 0))
        ));
        DtoTargetSpec target = DtoCodeGenerator.buildTargetForExistingDto(
            "PosRecord",
            "com.demo",
            selection,
            List.of(
                new ExistingFieldInfo("skuCode", "java.lang.String", "String", false, null, true),
                new ExistingFieldInfo("positionId", "java.lang.Long", "Long", false, null, true),
                new ExistingFieldInfo("extraField", "java.lang.String", "String", false, null, true)
            ),
            false, false, true, true,
            List.of("skuCode", "positionId", "extraField"),
            DtoGenerationStyle.CONSTRUCTOR
        );

        assertEquals(2, target.matchedColumnCount());
        String code = DtoCodeGenerator.generateInstantiationCode(selection, target, DtoGenerationOptions.defaults());
        assertEquals("PosRecord dto = new PosRecord(\"SKU-1\", 10L, null);", code);
    }

    @Test
    public void buildTargetForExistingDto_matchesCaseInsensitiveAndSnakeToCamel() {
        ResultSelectionData selection = new ResultSelectionData(
            List.of(
                col(0, "POSITION_ID", "BIGINT", Types.BIGINT),
                col(1, "sku_code", "VARCHAR", Types.VARCHAR),
                col(2, "unmatched_col", "VARCHAR", Types.VARCHAR)
            ),
            List.of(Arrays.asList(99L, "ABC", "X")),
            null, "mrc_tag_position", null, "MYSQL", false, false, false
        );

        DtoTargetSpec target = DtoCodeGenerator.buildTargetForExistingDto(
            "TagDTO", "com.demo", selection,
            List.of(
                new ExistingFieldInfo("positionId", "java.lang.Long", "Long", true, "setPositionId", false),
                new ExistingFieldInfo("skuCode", "java.lang.String", "String", true, "setSkuCode", false)
            ),
            false, true, false, false, List.of(), DtoGenerationStyle.SETTER
        );

        assertEquals(3, target.totalResultColumns());
        assertEquals(2, target.matchedColumnCount());
        assertEquals("positionId", target.fields().get(0).fieldName());
        assertEquals("skuCode", target.fields().get(1).fieldName());
    }

    @Test
    public void generateDtoClassSource_lombokAndPlainPojo() {
        ResultSelectionData selection = new ResultSelectionData(
            List.of(
                new ResultColumnMeta(0, "position_id", "BIGINT", Types.BIGINT, "tp", false, false, null, "mrc_tag_position", "id"),
                new ResultColumnMeta(1, "amount", "DECIMAL", Types.DECIMAL, "tp", false, false, null, "mrc_tag_position", "amount")
            ),
            List.of(Arrays.asList(1L, new BigDecimal("10.00"))),
            null, "mrc_tag_position", null, "MYSQL", false, false, false
        );
        Map<String, Map<String, String>> comments = Map.of(
            "mrc_tag_position", Map.of("id", "位置主键", "amount", "金额")
        );
        List<DtoFieldSpec> fields = DtoCodeGenerator.buildFieldsForNewDto(selection, comments);
        DtoTargetSpec target = new DtoTargetSpec(
            "TagPosDTO", "com.example.dto", false,
            DtoGenerationStyle.BUILDER, DtoGenerationStyle.BUILDER,
            true, true, true, false, List.of(), fields, 2, 2
        );

        String lombokSrc = DtoCodeGenerator.generateDtoClassSource(target, DtoClassOptions.defaults());
        assertTrue(lombokSrc.contains("package com.example.dto;"));
        assertTrue(lombokSrc.contains("import java.math.BigDecimal;"));
        assertTrue(lombokSrc.contains("import lombok.Builder;"));
        assertTrue(lombokSrc.contains("@Data"));
        assertTrue(lombokSrc.contains("@Builder"));
        assertTrue(lombokSrc.contains("* 位置主键"));
        assertTrue(lombokSrc.contains("private Long positionId;"));

        String pojoSrc = DtoCodeGenerator.generateDtoClassSource(target, new DtoClassOptions(false, false));
        assertFalse(pojoSrc.contains("lombok"));
        assertTrue(pojoSrc.contains("public Long getPositionId()"));
        assertTrue(pojoSrc.contains("public void setPositionId(Long positionId)"));
    }

    private static ResultSelectionData sampleSelection(List<List<Object>> rows) {
        return new ResultSelectionData(
            List.of(
                col(0, "positionId", "BIGINT", Types.BIGINT),
                col(1, "sku_code", "VARCHAR", Types.VARCHAR),
                col(2, "remark", "VARCHAR", Types.VARCHAR),
                col(3, "amount", "DECIMAL", Types.DECIMAL),
                col(4, "created_at", "DATETIME", Types.TIMESTAMP)
            ),
            rows,
            null, "mrc_tag_position", null, "MYSQL", false, false, false
        );
    }

    private static ResultColumnMeta col(int idx, String name, String typeName, int jdbcType) {
        return new ResultColumnMeta(idx, name, typeName, jdbcType, "mrc_tag_position", false, false);
    }
}
