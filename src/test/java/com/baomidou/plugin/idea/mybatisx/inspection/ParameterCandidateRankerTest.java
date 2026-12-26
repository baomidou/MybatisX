package com.baomidou.plugin.idea.mybatisx.inspection;

import com.baomidou.plugin.idea.mybatisx.inspection.ParameterCandidateRanker.CandidateSource;
import com.baomidou.plugin.idea.mybatisx.inspection.ParameterCandidateRanker.ParameterCandidate;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ParameterCandidateRankerTest {

    @Test
    public void testRanksStretchedTypoBestMatchFirst() {
        List<ParameterCandidate> candidates = List.of(
            new ParameterCandidate("skuCode", "String", CandidateSource.PARAMETER, false),
            new ParameterCandidate("workshopNo", "String", CandidateSource.PARAMETER, false),
            new ParameterCandidate("subjectNo", "String", CandidateSource.PARAMETER, false)
        );

        List<ParameterCandidate> ranked = ParameterCandidateRanker.rank("subjeaaaactNo", candidates, null, false);
        assertEquals("subjectNo", ranked.get(0).path());
        assertTrue(ParameterCandidateRanker.isHighConfidenceMatch("subjeaaaactNo", ranked.get(0), null, ranked.size()));
    }

    @Test
    public void testRanksSnakeCaseToCamelCaseExactEquivalenceFirst() {
        List<ParameterCandidate> candidates = List.of(
            new ParameterCandidate("skuCode", "String", CandidateSource.PARAMETER, false),
            new ParameterCandidate("subjectNo", "String", CandidateSource.PARAMETER, false)
        );

        List<ParameterCandidate> ranked = ParameterCandidateRanker.rank("subject_no", candidates, null, false);
        assertEquals("subjectNo", ranked.get(0).path());
        assertTrue(ParameterCandidateRanker.isHighConfidenceMatch("subject_no", ranked.get(0), null, ranked.size()));
    }

    @Test
    public void testRanksCaseInsensitiveMismatchFirst() {
        List<ParameterCandidate> candidates = List.of(
            new ParameterCandidate("skuCode", "String", CandidateSource.PARAMETER, false),
            new ParameterCandidate("subjectNo", "String", CandidateSource.PARAMETER, false)
        );

        List<ParameterCandidate> ranked = ParameterCandidateRanker.rank("subjectno", candidates, null, false);
        assertEquals("subjectNo", ranked.get(0).path());
        assertTrue(ParameterCandidateRanker.isHighConfidenceMatch("subjectno", ranked.get(0), null, ranked.size()));
    }

    @Test
    public void testRanksNestedPropertyMatchWhenPrefixMissing() {
        List<ParameterCandidate> candidates = List.of(
            new ParameterCandidate("req", "SkuQuery", CandidateSource.PARAMETER, false),
            new ParameterCandidate("req.skuCode", "String", CandidateSource.NESTED_PROPERTY, false),
            new ParameterCandidate("req.subjectNo", "String", CandidateSource.NESTED_PROPERTY, false)
        );

        List<ParameterCandidate> ranked = ParameterCandidateRanker.rank("subjeaaaactNo", candidates, null, false);
        assertEquals("req.subjectNo", ranked.get(0).path());
        assertTrue(ParameterCandidateRanker.isHighConfidenceMatch("subjeaaaactNo", ranked.get(0), null, ranked.size()));
    }

    @Test
    public void testRanksDottedPropertyTypoWithFailingLeaf() {
        List<ParameterCandidate> candidates = List.of(
            new ParameterCandidate("req.skuCode", "String", CandidateSource.POJO_PROPERTY, false),
            new ParameterCandidate("req.subjectNo", "String", CandidateSource.POJO_PROPERTY, false),
            new ParameterCandidate("tenantId", "Long", CandidateSource.PARAMETER, false)
        );

        List<ParameterCandidate> ranked = ParameterCandidateRanker.rank("req.subjeaaaactNo", candidates, "subjeaaaactNo", false);
        assertEquals("req.subjectNo", ranked.get(0).path());
        assertTrue(ParameterCandidateRanker.isHighConfidenceMatch("req.subjeaaaactNo", ranked.get(0), "subjeaaaactNo", ranked.size()));
    }

    @Test
    public void testPreferCollectionBoostsIterableCandidate() {
        List<ParameterCandidate> candidates = List.of(
            new ParameterCandidate("subjectNo", "String", CandidateSource.PARAMETER, false),
            new ParameterCandidate("items", "List<TagItem>", CandidateSource.PARAMETER, true)
        );

        List<ParameterCandidate> ranked = ParameterCandidateRanker.rank("xyz", candidates, null, true);
        assertEquals("items", ranked.get(0).path());
    }

    @Test
    public void testUnrelatedTypoWithMultipleCandidatesIsNotHighConfidence() {
        List<ParameterCandidate> candidates = List.of(
            new ParameterCandidate("subjectNo", "String", CandidateSource.PARAMETER, false),
            new ParameterCandidate("skuCode", "String", CandidateSource.PARAMETER, false)
        );

        List<ParameterCandidate> ranked = ParameterCandidateRanker.rank("zzzzz", candidates, null, false);
        assertEquals(2, ranked.size());
        assertFalse(ParameterCandidateRanker.isHighConfidenceMatch("zzzzz", ranked.get(0), null, ranked.size()));
    }
}
