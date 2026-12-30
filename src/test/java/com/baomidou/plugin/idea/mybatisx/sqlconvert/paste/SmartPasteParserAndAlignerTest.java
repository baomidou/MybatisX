package com.baomidou.plugin.idea.mybatisx.sqlconvert.paste;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableSpec;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableType;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableValue;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.paste.SmartPasteAligner.AlignmentResult;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.paste.SmartPasteAligner.MatchLevel;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.paste.SmartPasteParser.FormatType;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.paste.SmartPasteParser.ParseResult;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.sample.SqlVariableColumnBindingExtractor.VariableColumnBinding;
import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SmartPasteParserAndAlignerTest {

    private static List<SqlVariableSpec> sampleSpecs() {
        return List.of(
            new SqlVariableSpec("subjectNo", SqlVariableType.STRING, true, false, null, null, null, null),
            new SqlVariableSpec("warehouseNo", SqlVariableType.STRING, true, false, null, null, null, null),
            new SqlVariableSpec("areaNo", SqlVariableType.STRING, true, false, null, null, null, null),
            new SqlVariableSpec("assignedSkuCodes", SqlVariableType.COLLECTION, false, false, SqlVariableType.STRING, null, null, null)
        );
    }

    private static Map<String, VariableColumnBinding> sampleColumnBindings() {
        return Map.of(
            "subjectNo", new VariableColumnBinding("subjectNo", "tp", null, "mrc_tag_position", "subject_no", "="),
            "warehouseNo", new VariableColumnBinding("warehouseNo", "wl", null, "ftw_warehouse_location", "warehouse_no", "="),
            "areaNo", new VariableColumnBinding("areaNo", "wl", null, "ftw_warehouse_location", "warehouse_area_no", "=")
        );
    }

    @Test
    public void testJsonWithCamelSnakeSqlColumnReverseLookupAndUnmatched() {
        String pasted = """
            {
              "subject_no": "SUBJ_88",
              "warehouseNo": "WH_09",
              "warehouseAreaNo": "AREA_Z",
              "storeNickname": "旗舰店"
            }
            """;

        ParseResult parsed = SmartPasteParser.parse(pasted);
        assertEquals(FormatType.JSON_OBJECT, parsed.format());

        AlignmentResult aligned = SmartPasteAligner.align(parsed, sampleSpecs(), sampleColumnBindings());
        assertEquals(3, aligned.matched().size());
        assertEquals(MatchLevel.NORMALIZED, aligned.matched().get("subjectNo").matchLevel());
        assertEquals("SUBJ_88", aligned.matched().get("subjectNo").entry().rawValue());
        assertEquals(MatchLevel.EXACT, aligned.matched().get("warehouseNo").matchLevel());
        assertEquals(MatchLevel.SQL_COLUMN, aligned.matched().get("areaNo").matchLevel());
        assertEquals("AREA_Z", aligned.matched().get("areaNo").entry().rawValue());

        assertEquals(1, aligned.unmatched().size());
        assertEquals("storeNickname", aligned.unmatched().get(0).sourceKey());
        assertEquals("旗舰店", aligned.unmatched().get(0).value());

        Map<String, SqlVariableValue> values = new LinkedHashMap<>();
        int updated = SmartPasteAligner.applyMatched(aligned, sampleSpecs(), values);
        assertEquals(3, updated);
        assertEquals("AREA_Z", values.get("areaNo").getRawText());
    }

    @Test
    public void testUrlQueryStringAndRepeatedParams() {
        String url = "https://admin.example.com/api/stocktaking/list?subject_no=S100&warehouse_area_no=A02&assignedSkuCodes=SKU1&assignedSkuCodes=SKU2&extraKey=foo";

        ParseResult parsed = SmartPasteParser.parse(url);
        assertEquals(FormatType.URL_QUERY, parsed.format());

        AlignmentResult aligned = SmartPasteAligner.align(parsed, sampleSpecs(), sampleColumnBindings());
        assertEquals("S100", aligned.matched().get("subjectNo").entry().rawValue());
        assertEquals("A02", aligned.matched().get("areaNo").entry().rawValue());
        assertTrue(aligned.matched().get("assignedSkuCodes").entry().isCollectionLike());
        assertEquals("SKU1, SKU2", aligned.matched().get("assignedSkuCodes").entry().rawValue());
        assertEquals(1, aligned.unmatched().size());
        assertEquals("extraKey", aligned.unmatched().get(0).sourceKey());
    }

    @Test
    public void testKeyValueLinesAndChineseColon() {
        String webDetail = """
            subjectNo：SUBJ_CN
            warehouse_no: WH_CN
            areaCode: AREA_CUSTOM
            """;

        ParseResult parsed = SmartPasteParser.parse(webDetail);
        assertEquals(FormatType.KEY_VALUE_LINES, parsed.format());

        AlignmentResult aligned = SmartPasteAligner.align(parsed, sampleSpecs(), sampleColumnBindings());
        assertEquals("SUBJ_CN", aligned.matched().get("subjectNo").entry().rawValue());
        assertEquals("WH_CN", aligned.matched().get("warehouseNo").entry().rawValue());
        assertEquals(1, aligned.unmatched().size());
        assertEquals("areaCode", aligned.unmatched().get(0).sourceKey());
        assertEquals("AREA_CUSTOM", aligned.unmatched().get(0).value());
    }

    @Test
    public void testJsonArrayAndTsvTableCollectExtraCandidates() {
        String jsonArray = """
            [
              {"subjectNo": "S1", "warehouseNo": "W1"},
              {"subjectNo": "S2", "warehouseNo": "W2"}
            ]
            """;
        ParseResult jsonParsed = SmartPasteParser.parse(jsonArray);
        assertEquals(FormatType.JSON_ARRAY, jsonParsed.format());
        AlignmentResult jsonAligned = SmartPasteAligner.align(jsonParsed, sampleSpecs(), sampleColumnBindings());
        assertEquals("S1", jsonAligned.matched().get("subjectNo").entry().rawValue());
        assertEquals(List.of("S1", "S2"), jsonAligned.matched().get("subjectNo").extraCandidates());

        String tsv = "subject_no\twarehouse_no\twarehouse_area_no\nS10\tW10\tA10\nS20\tW20\tA20";
        ParseResult tsvParsed = SmartPasteParser.parse(tsv);
        assertEquals(FormatType.TSV_TABLE, tsvParsed.format());
        AlignmentResult tsvAligned = SmartPasteAligner.align(tsvParsed, sampleSpecs(), sampleColumnBindings());
        assertEquals("S10", tsvAligned.matched().get("subjectNo").entry().rawValue());
        assertEquals(List.of("A10", "A20"), tsvAligned.matched().get("areaNo").extraCandidates());
        assertFalse(tsvAligned.matched().isEmpty());
    }
}
