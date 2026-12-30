package com.baomidou.plugin.idea.mybatisx.sqlconvert.candidate;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.candidate.VariableCandidate.CandidateSource;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.ide.SqlVariableSessionStore;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableSpec;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableType;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableValue;
import org.junit.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class CandidateMergeAndHistoryTest {

    @Test
    public void testPriorityLayeringAndDeduplication() {
        List<VariableCandidate> presets = List.of(
            VariableCandidate.of("200", CandidateSource.PRESET),
            VariableCandidate.of("500", CandidateSource.PRESET)
        );
        List<VariableCandidate> merged = CandidateMergeEngine.merge(
            List.of("PASTE_1", "COMMON"),
            List.of("COMMON", "HIST_1"),
            List.of("HIST_1", "DB_1"),
            presets,
            10
        );

        assertEquals(6, merged.size());
        assertEquals("PASTE_1", merged.get(0).value());
        assertEquals(CandidateSource.PASTE, merged.get(0).source());
        assertEquals("COMMON", merged.get(1).value());
        assertEquals(CandidateSource.PASTE, merged.get(1).source());
        assertEquals("HIST_1", merged.get(2).value());
        assertEquals(CandidateSource.HISTORY, merged.get(2).source());
        assertEquals("DB_1", merged.get(3).value());
        assertEquals(CandidateSource.DB_RECENT, merged.get(3).source());
        assertEquals("200", merged.get(4).value());
        assertEquals(CandidateSource.PRESET, merged.get(4).source());
    }

    @Test
    public void testCollectionMultiSelectToggleCsvAndJsonArray() {
        // Comma-separated toggle
        String s1 = CandidateMergeEngine.toggleCollectionItem("", "SKU01", SqlVariableType.STRING);
        assertEquals("SKU01", s1);
        String s2 = CandidateMergeEngine.toggleCollectionItem(s1, "SKU02", SqlVariableType.STRING);
        assertEquals("SKU01, SKU02", s2);
        assertTrue(CandidateMergeEngine.containsCollectionItem(s2, "SKU01"));
        assertTrue(CandidateMergeEngine.containsCollectionItem(s2, "SKU02"));
        String s3 = CandidateMergeEngine.toggleCollectionItem(s2, "SKU01", SqlVariableType.STRING);
        assertEquals("SKU02", s3);
        assertFalse(CandidateMergeEngine.containsCollectionItem(s3, "SKU01"));

        // JSON array toggle preserves JSON format
        String j1 = CandidateMergeEngine.toggleCollectionItem("[10, 20]", "30", SqlVariableType.NUMBER);
        assertEquals("[10, 20, 30]", j1);
        assertTrue(CandidateMergeEngine.containsCollectionItem(j1, "20"));
        String j2 = CandidateMergeEngine.toggleCollectionItem(j1, "20", SqlVariableType.NUMBER);
        assertEquals("[10, 30]", j2);
    }

    @Test
    public void testBuiltinPresetsForBooleanDateAndPagination() {
        Clock fixedClock = Clock.fixed(Instant.parse("2026-12-30T10:20:30Z"), ZoneOffset.UTC);

        SqlVariableSpec dateSpec = new SqlVariableSpec("createDate", SqlVariableType.DATE, false, false, null, null, null, null);
        List<VariableCandidate> datePresets = BuiltinPresetCandidateProvider.provide(dateSpec, SqlVariableType.DATE, fixedClock);
        assertEquals(4, datePresets.size());
        assertEquals("2026-12-30", datePresets.get(0).value());
        assertEquals("2026-12-29", datePresets.get(1).value());
        assertEquals("2026-12-23", datePresets.get(2).value());
        assertEquals("2026-12-01", datePresets.get(3).value());

        SqlVariableSpec limitSpec = new SqlVariableSpec("limit", SqlVariableType.NUMBER, true, false, null, null, null, null, SqlVariableSpec.PaginationRole.LIMIT);
        List<VariableCandidate> limitPresets = BuiltinPresetCandidateProvider.provide(limitSpec, SqlVariableType.NUMBER, fixedClock);
        assertEquals(List.of("20", "50", "100", "200", "500"), limitPresets.stream().map(VariableCandidate::value).toList());
    }

    @Test
    public void testHistoryPersistenceSkipsPlaceholderSamplesAndRoundTripsJson() {
        SqlVariableSpec subjectSpec = new SqlVariableSpec("subjectNo", SqlVariableType.STRING, true, false, null, null, null, null);
        SqlVariableSpec areaSpec = new SqlVariableSpec("areaNo", SqlVariableType.STRING, true, false, null, null, null, null);
        List<SqlVariableSpec> specs = List.of(subjectSpec, areaSpec);

        Map<String, List<String>> store = new LinkedHashMap<>();
        // Placeholder "subjectNo_1" must be ignored; real value "AREA_01" must be persisted
        Map<String, SqlVariableValue> run1 = Map.of(
            "subjectNo", SqlVariableValue.enabled(SqlVariableType.STRING, "subjectNo_1"),
            "areaNo", SqlVariableValue.enabled(SqlVariableType.STRING, "AREA_01")
        );
        assertTrue(SqlVariableSessionStore.recordHistoryIntoMap(store, "mapper#A", run1, specs, 200));
        assertTrue(SqlVariableSessionStore.queryHistory(store, "mapper#A", "subjectNo").isEmpty());
        assertEquals(List.of("AREA_01"), SqlVariableSessionStore.queryHistory(store, "mapper#A", "areaNo"));

        // Serialize and deserialize across IDE restart
        String json = SqlVariableSessionStore.serializeHistoryMap(store);
        Map<String, List<String>> restored = SqlVariableSessionStore.deserializeHistoryMap(json);

        // Even another statement using the same variable name inherits project-wide history!
        assertEquals(List.of("AREA_01"), SqlVariableSessionStore.queryHistory(restored, "mapper#B", "areaNo"));

        // Recording a newer value moves it to the front
        Map<String, SqlVariableValue> run2 = Map.of(
            "subjectNo", SqlVariableValue.enabled(SqlVariableType.STRING, "SUBJ_REAL"),
            "areaNo", SqlVariableValue.enabled(SqlVariableType.STRING, "AREA_02")
        );
        SqlVariableSessionStore.recordHistoryIntoMap(restored, "mapper#A", run2, specs, 200);
        assertEquals(List.of("AREA_02", "AREA_01"), SqlVariableSessionStore.queryHistory(restored, "mapper#A", "areaNo"));
        assertEquals(List.of("SUBJ_REAL"), SqlVariableSessionStore.queryHistory(restored, "mapper#A", "subjectNo"));
    }
}
