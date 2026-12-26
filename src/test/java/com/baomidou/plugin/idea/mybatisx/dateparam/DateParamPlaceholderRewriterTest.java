package com.baomidou.plugin.idea.mybatisx.dateparam;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class DateParamPlaceholderRewriterTest {

    @Test
    public void testSetJdbcTypeOnPlainPlaceholder() {
        assertEquals(
            "#{startTime, jdbcType=DATE}",
            DateParamPlaceholderRewriter.setJdbcType("#{startTime}", "DATE")
        );
    }

    @Test
    public void testSetJdbcTypeUpdatesExistingOption() {
        assertEquals(
            "#{startTime, jdbcType=DATE}",
            DateParamPlaceholderRewriter.setJdbcType("#{startTime, jdbcType=TIMESTAMP}", "DATE")
        );
        assertEquals(
            "#{startTime, mode=IN, jdbcType=DATE}",
            DateParamPlaceholderRewriter.setJdbcType("#{startTime, mode=IN, jdbcType=TIMESTAMP}", "DATE")
        );
    }

    @Test
    public void testSetJdbcTypePreservesOtherOptions() {
        assertEquals(
            "#{startTime, mode=IN, jdbcType=DATE}",
            DateParamPlaceholderRewriter.setJdbcType("#{startTime, mode=IN}", "DATE")
        );
    }

    @Test
    public void testRemoveJdbcTypeSingleOption() {
        assertEquals(
            "#{endTime}",
            DateParamPlaceholderRewriter.removeJdbcType("#{endTime, jdbcType=DATE}")
        );
    }

    @Test
    public void testRemoveJdbcTypePreservesSiblingOptions() {
        assertEquals(
            "#{endTime, mode=IN}",
            DateParamPlaceholderRewriter.removeJdbcType("#{endTime, jdbcType=DATE, mode=IN}")
        );
        assertEquals(
            "#{endTime, mode=IN}",
            DateParamPlaceholderRewriter.removeJdbcType("#{endTime, mode=IN, jdbcType=DATE}")
        );
    }

    @Test
    public void testRemoveJdbcTypeNoOpWhenMissing() {
        assertEquals(
            "#{startTime}",
            DateParamPlaceholderRewriter.removeJdbcType("#{startTime}")
        );
    }
}
