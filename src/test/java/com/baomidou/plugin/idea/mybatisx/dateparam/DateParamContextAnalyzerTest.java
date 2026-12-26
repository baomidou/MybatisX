package com.baomidou.plugin.idea.mybatisx.dateparam;

import com.baomidou.plugin.idea.mybatisx.dateparam.DateParamContextAnalyzer.ColumnBindingContext;
import com.baomidou.plugin.idea.mybatisx.dateparam.DateParamContextAnalyzer.ComparisonOp;
import com.baomidou.plugin.idea.mybatisx.format.dialect.BuiltInDialects;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.MapperXmlSqlContextHelper;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.MapperXmlSqlContextHelper.NormalizedSql;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

public class DateParamContextAnalyzerTest {

    @Test
    public void testNestedExistsSubqueryWithXmlEntities() {
        String xmlBody = """
            SELECT pt.currentStatus FROM (
                SELECT 1 WHERE EXISTS (
                    SELECT 1 FROM mrc_asset_tag_log l
                    WHERE l.deleted = 0
                      AND l.epc = mat.epc
                      <if test="startTime != null">
                          AND l.operate_time &gt;= #{startTime}
                      </if>
                      <if test="endTime != null">
                          AND l.operate_time &lt;= #{endTime, jdbcType=DATE}
                      </if>
                )
            ) pt
            """;

        int startOffset = xmlBody.indexOf("#{startTime}");
        NormalizedSql normStart = MapperXmlSqlContextHelper.normalize(xmlBody, startOffset, null);
        ColumnBindingContext startCtx = DateParamContextAnalyzer.analyze(
            normStart.sql(), normStart.caretOffset(), BuiltInDialects.mysql()
        );
        assertEquals(ComparisonOp.GTE, startCtx.operator());
        assertEquals("l", startCtx.columnQualifier());
        assertEquals("operate_time", startCtx.columnName());
        assertNotNull(startCtx.resolvedTable());
        assertEquals("mrc_asset_tag_log", startCtx.resolvedTable().tableName());

        int endOffset = xmlBody.indexOf("#{endTime");
        NormalizedSql normEnd = MapperXmlSqlContextHelper.normalize(xmlBody, endOffset, null);
        ColumnBindingContext endCtx = DateParamContextAnalyzer.analyze(
            normEnd.sql(), normEnd.caretOffset(), BuiltInDialects.mysql()
        );
        assertEquals(ComparisonOp.LTE, endCtx.operator());
        assertEquals("operate_time", endCtx.columnName());
        assertNotNull(endCtx.resolvedTable());
        assertEquals("mrc_asset_tag_log", endCtx.resolvedTable().tableName());
    }

    @Test
    public void testBetweenStartAndEnd() {
        String sql = "SELECT * FROM t_order o WHERE o.create_time BETWEEN #{startTime} AND #{endTime}";
        ColumnBindingContext startCtx = DateParamContextAnalyzer.analyze(
            sql, sql.indexOf("#{startTime}"), BuiltInDialects.mysql()
        );
        assertEquals(ComparisonOp.BETWEEN_START, startCtx.operator());
        assertEquals("create_time", startCtx.columnName());
        assertNotNull(startCtx.resolvedTable());
        assertEquals("t_order", startCtx.resolvedTable().tableName());

        ColumnBindingContext endCtx = DateParamContextAnalyzer.analyze(
            sql, sql.indexOf("#{endTime}"), BuiltInDialects.mysql()
        );
        assertEquals(ComparisonOp.BETWEEN_END, endCtx.operator());
        assertEquals("create_time", endCtx.columnName());
        assertNotNull(endCtx.resolvedTable());
        assertEquals("t_order", endCtx.resolvedTable().tableName());
    }

    @Test
    public void testReversedComparisonFlipsOperator() {
        String sql = "SELECT * FROM t_log l WHERE #{endTime} >= l.operate_time";
        ColumnBindingContext ctx = DateParamContextAnalyzer.analyze(
            sql, sql.indexOf("#{endTime}"), BuiltInDialects.mysql()
        );
        assertEquals(ComparisonOp.LTE, ctx.operator());
        assertEquals("operate_time", ctx.columnName());
        assertNotNull(ctx.resolvedTable());
        assertEquals("t_log", ctx.resolvedTable().tableName());
    }

    @Test
    public void testUpdateSetAssignment() {
        String sql = "UPDATE t_log SET operate_time = #{operateTime} WHERE id = #{id}";
        ColumnBindingContext ctx = DateParamContextAnalyzer.analyze(
            sql, sql.indexOf("#{operateTime}"), BuiltInDialects.mysql()
        );
        assertEquals(ComparisonOp.SET_ASSIGN, ctx.operator());
        assertEquals("operate_time", ctx.columnName());
    }
}
