package com.baomidou.plugin.idea.mybatisx.dateparam;

import com.baomidou.plugin.idea.mybatisx.dateparam.DateParamAnalysisEngine.AnalysisInput;
import com.baomidou.plugin.idea.mybatisx.dateparam.DateParamAnalysisEngine.AnalysisResult;
import com.baomidou.plugin.idea.mybatisx.dateparam.DateParamAnalysisEngine.DateParamGranularity;
import com.baomidou.plugin.idea.mybatisx.dateparam.DateParamAnalysisEngine.DbColumnTemporalKind;
import com.baomidou.plugin.idea.mybatisx.dateparam.DateParamAnalysisEngine.RiskKind;
import com.baomidou.plugin.idea.mybatisx.dateparam.DateParamAnalysisEngine.SuggestedFix;
import com.baomidou.plugin.idea.mybatisx.dateparam.DateParamContextAnalyzer.ComparisonOp;
import com.baomidou.plugin.idea.mybatisx.setting.DateParamHintDisplayStyle;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class DateParamAnalysisEngineTest {

    @Test
    public void testUtilDateDefaultVsJdbcTypeDateOnMysqlDatetime() {
        AnalysisResult defaultRes = DateParamAnalysisEngine.analyze(new AnalysisInput(
            "#{startTime}", "startTime", null, null, null,
            "java.util.Date", "QueryReq.startTime",
            "mysql", true, "mrc_asset_tag_log", "operate_time", "l.operate_time", "DATETIME", ComparisonOp.GTE
        ));
        assertNotNull(defaultRes);
        assertEquals(DateParamGranularity.DATE_TIME, defaultRes.granularity());
        assertEquals("DateTypeHandler", defaultRes.typeHandlerDisplay());
        assertFalse(defaultRes.hasWarnings());
        assertTrue(defaultRes.canSwitchToDateOnly());
        assertFalse(defaultRes.canSwitchToDateTime());
        assertTrue(defaultRes.formatInlayLabel(DateParamHintDisplayStyle.FORMAT).contains("yyyy-MM-dd HH:mm:ss"));
        assertTrue(defaultRes.formatInlayLabel(DateParamHintDisplayStyle.EXAMPLE).contains(DateParamAnalysisEngine.SAMPLE_DATETIME));
        assertTrue(defaultRes.runtimeExample().parametersLog().contains("(Timestamp)"));
        assertTrue(defaultRes.runtimeExample().effectiveDbSql().contains("'" + DateParamAnalysisEngine.SAMPLE_DATETIME + "'"));

        // Now with jdbcType=DATE on <= upper bound against DATETIME column
        AnalysisResult dateOnlyRes = DateParamAnalysisEngine.analyze(new AnalysisInput(
            "#{endTime, jdbcType=DATE}", "endTime", "DATE", null, null,
            "java.util.Date", "QueryReq.endTime",
            "mysql", true, "mrc_asset_tag_log", "operate_time", "l.operate_time", "DATETIME", ComparisonOp.LTE
        ));
        assertNotNull(dateOnlyRes);
        assertEquals(DateParamGranularity.DATE_ONLY, dateOnlyRes.granularity());
        assertEquals("DateOnlyTypeHandler", dateOnlyRes.typeHandlerDisplay());
        assertTrue(dateOnlyRes.hasWarnings());
        assertEquals(RiskKind.DATE_ONLY_ON_DATETIME_UPPER_BOUND, dateOnlyRes.primaryRisk().kind());
        assertEquals(SuggestedFix.REMOVE_JDBC_TYPE, dateOnlyRes.primaryRisk().suggestedFix());
        assertTrue(dateOnlyRes.formatInlayLabel(DateParamHintDisplayStyle.FORMAT).startsWith("⚠ "));
        assertTrue(dateOnlyRes.formatInlayLabel(DateParamHintDisplayStyle.FORMAT).contains("yyyy-MM-dd"));
        assertNotNull(dateOnlyRes.runtimeExample().effectiveDbNote());
    }

    @Test
    public void testLocalDateTimeWithJdbcTypeDateFlagsIneffectiveWarning() {
        AnalysisResult res = DateParamAnalysisEngine.analyze(new AnalysisInput(
            "#{endTime, jdbcType=DATE}", "endTime", "DATE", null, null,
            "java.time.LocalDateTime", "QueryReq.endTime",
            "mysql", true, "mrc_asset_tag_log", "operate_time", "l.operate_time", "DATETIME", ComparisonOp.LTE
        ));
        assertNotNull(res);
        assertEquals(DateParamGranularity.DATE_TIME, res.granularity());
        assertTrue(res.hasIneffectiveJdbcType());
        assertTrue(res.hasWarnings());
        assertEquals(RiskKind.INEFFECTIVE_JDBC_TYPE_ON_JAVA_TIME, res.primaryRisk().kind());
        assertEquals(SuggestedFix.REMOVE_JDBC_TYPE, res.primaryRisk().suggestedFix());
    }

    @Test
    public void testMysqlDateColumnWithDateTimeParamWarns() {
        AnalysisResult res = DateParamAnalysisEngine.analyze(new AnalysisInput(
            "#{bizDate}", "bizDate", null, null, null,
            "java.util.Date", "QueryReq.bizDate",
            "mysql", true, "t_bill", "biz_date", "b.biz_date", "DATE", ComparisonOp.GTE
        ));
        assertNotNull(res);
        assertEquals(DbColumnTemporalKind.DATE_ONLY, res.columnKind());
        assertEquals(DateParamGranularity.DATE_TIME, res.granularity());
        assertTrue(res.hasWarnings());
        assertEquals(RiskKind.DATETIME_ON_DATE_ONLY_COLUMN, res.primaryRisk().kind());
        assertEquals(SuggestedFix.SET_JDBC_TYPE_DATE, res.primaryRisk().suggestedFix());
    }

    @Test
    public void testOracleDateColumnTreatedAsDateTimeAndWarnsOnTimestampAndDateOnlyUpperBound() {
        AnalysisResult tsRes = DateParamAnalysisEngine.analyze(new AnalysisInput(
            "#{startTime}", "startTime", null, null, null,
            "java.util.Date", "QueryReq.startTime",
            "oracle", true, "T_LOG", "OPERATE_TIME", "l.OPERATE_TIME", "DATE", ComparisonOp.GTE
        ));
        assertNotNull(tsRes);
        assertEquals(DbColumnTemporalKind.DATE_TIME, tsRes.columnKind());
        assertTrue(tsRes.hasWarnings());
        assertEquals(RiskKind.ORACLE_TIMESTAMP_ON_DATE_COLUMN, tsRes.primaryRisk().kind());
        assertTrue(tsRes.runtimeExample().effectiveDbSql().contains("TIMESTAMP '"));

        AnalysisResult dateOnlyUpper = DateParamAnalysisEngine.analyze(new AnalysisInput(
            "#{endTime, jdbcType=DATE}", "endTime", "DATE", null, null,
            "java.util.Date", "QueryReq.endTime",
            "oracle", true, "T_LOG", "OPERATE_TIME", "l.OPERATE_TIME", "DATE", ComparisonOp.LTE
        ));
        assertNotNull(dateOnlyUpper);
        assertEquals(DateParamGranularity.DATE_ONLY, dateOnlyUpper.granularity());
        assertTrue(dateOnlyUpper.hasWarnings());
        assertEquals(RiskKind.DATE_ONLY_ON_DATETIME_UPPER_BOUND, dateOnlyUpper.primaryRisk().kind());
        assertTrue(dateOnlyUpper.runtimeExample().effectiveDbSql().contains("DATE '"));
    }

    @Test
    public void testNonDateParametersReturnNull() {
        AnalysisResult strOnVarchar = DateParamAnalysisEngine.analyze(new AnalysisInput(
            "#{skuCode}", "skuCode", null, null, null,
            "java.lang.String", "QueryReq.skuCode",
            "mysql", true, "t_sku", "sku_code", "s.sku_code", "VARCHAR(64)", ComparisonOp.EQ
        ));
        assertNull(strOnVarchar);

        AnalysisResult longOnBigint = DateParamAnalysisEngine.analyze(new AnalysisInput(
            "#{id}", "id", null, null, null,
            "java.lang.Long", "QueryReq.id",
            "mysql", true, "t_sku", "id", "s.id", "BIGINT", ComparisonOp.EQ
        ));
        assertNull(longOnBigint);
    }

    @Test
    public void testStringOnTemporalColumnAndTemporalOnVarcharColumn() {
        AnalysisResult strOnPgTs = DateParamAnalysisEngine.analyze(new AnalysisInput(
            "#{startTime}", "startTime", null, null, null,
            "java.lang.String", "QueryReq.startTime",
            "postgresql", true, "t_log", "operate_time", "l.operate_time", "TIMESTAMP", ComparisonOp.GTE
        ));
        assertNotNull(strOnPgTs);
        assertEquals(DateParamGranularity.RAW_STRING, strOnPgTs.granularity());
        assertEquals(RiskKind.STRING_PARAM_ON_TEMPORAL_COLUMN, strOnPgTs.primaryRisk().kind());

        AnalysisResult localDtOnVarchar = DateParamAnalysisEngine.analyze(new AnalysisInput(
            "#{startTime}", "startTime", null, null, null,
            "java.time.LocalDateTime", "QueryReq.startTime",
            "mysql", true, "t_log", "operate_time_str", "l.operate_time_str", "VARCHAR(32)", ComparisonOp.GTE
        ));
        assertNotNull(localDtOnVarchar);
        assertEquals(RiskKind.TEMPORAL_PARAM_ON_STRING_COLUMN, localDtOnVarchar.primaryRisk().kind());
    }

    @Test
    public void testDetailCardHtmlContainsRuntimeExample() {
        AnalysisResult res = DateParamAnalysisEngine.analyze(new AnalysisInput(
            "#{startTime}", "startTime", null, null, null,
            "java.util.Date", "QueryReq.startTime",
            "mysql", false, null, "operate_time", "l.operate_time", null, ComparisonOp.GTE
        ));
        assertNotNull(res);
        String html = DateParamDetailCardRenderer.buildTooltipHtml(res);
        assertTrue(html.contains("Preparing:"));
        assertTrue(html.contains("Parameters:"));
        assertTrue(html.contains("l.operate_time"));
    }
}
