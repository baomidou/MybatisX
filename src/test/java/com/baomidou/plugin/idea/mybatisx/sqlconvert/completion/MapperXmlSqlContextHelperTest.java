package com.baomidou.plugin.idea.mybatisx.sqlconvert.completion;

import com.baomidou.plugin.idea.mybatisx.datasource.exec.StandaloneMetadataCache;
import com.baomidou.plugin.idea.mybatisx.format.dialect.BuiltInDialects;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.MapperXmlSqlContextHelper.CaretDbTarget;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.MapperXmlSqlContextHelper.NormalizedSql;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.MapperXmlSqlContextHelper.TargetKind;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.ColumnDescriptor;
import org.junit.Test;

import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class MapperXmlSqlContextHelperTest {

    @Test
    public void testNormalizeMapsCaretAcrossDynamicTagsAndEntities() {
        String xml = """
            SELECT mat.tag_uid
            FROM mrc_asset_tag mat
            <where>
                <if test="minId != null">
                    AND mat.id &gt;= #{minId}
                </if>
            </where>
            """;
        int caretInXml = xml.indexOf("mat.tag_uid") + "mat.tag_uid".length();
        NormalizedSql normalized = MapperXmlSqlContextHelper.normalize(xml, caretInXml, null);
        assertTrue(normalized.caretInSqlText());
        assertTrue(normalized.sql().contains("WHERE"));
        assertTrue(normalized.sql().contains(">="));
        assertTrue(normalized.sql().endsWith("AND mat.id >= #{minId}\n    \n") || normalized.sql().contains("AND mat.id >= #{minId}"));
        assertEquals("mat.tag_uid", normalized.sql().substring(normalized.caretOffset() - "mat.tag_uid".length(), normalized.caretOffset()));
    }

    @Test
    public void testResolveTableAndQualifiedColumnAndIncludeTargets() {
        String xml = """
            SELECT mat.tag_uid AS tagUid, item_code
            FROM mrc_asset_tag mat
            <include refid="joinPart"/>
            WHERE mat.id = #{id}
            """;
        Map<String, String> includes = Map.of("joinPart", "LEFT JOIN mrc_item mi ON mi.code = mat.item_code");

        // Qualified column via alias
        int colOffset = xml.indexOf("tag_uid") + 2;
        CaretDbTarget colTarget = MapperXmlSqlContextHelper.resolveTargetInXml(xml, colOffset, BuiltInDialects.find("mysql"), includes::get);
        assertNotNull(colTarget);
        assertEquals(TargetKind.QUALIFIED_COLUMN, colTarget.kind());
        assertEquals("mrc_asset_tag", colTarget.tableName());
        assertEquals("tag_uid", colTarget.columnName());

        // Table alias qualifier itself -> jumps to table
        int aliasOffset = xml.indexOf("mat.tag_uid") + 1;
        CaretDbTarget aliasTarget = MapperXmlSqlContextHelper.resolveTargetInXml(xml, aliasOffset, BuiltInDialects.find("mysql"), includes::get);
        assertNotNull(aliasTarget);
        assertEquals(TargetKind.TABLE, aliasTarget.kind());
        assertEquals("mrc_asset_tag", aliasTarget.tableName());
        assertNull(aliasTarget.columnName());

        // Table name in FROM clause
        int tableOffset = xml.indexOf("mrc_asset_tag") + 3;
        CaretDbTarget tableTarget = MapperXmlSqlContextHelper.resolveTargetInXml(xml, tableOffset, BuiltInDialects.find("mysql"), includes::get);
        assertNotNull(tableTarget);
        assertEquals(TargetKind.TABLE, tableTarget.kind());
        assertEquals("mrc_asset_tag", tableTarget.tableName());

        // Unqualified column -> includes expanded table candidates
        int unqualOffset = xml.indexOf("item_code") + 2;
        CaretDbTarget unqualTarget = MapperXmlSqlContextHelper.resolveTargetInXml(xml, unqualOffset, BuiltInDialects.find("mysql"), includes::get);
        assertNotNull(unqualTarget);
        assertEquals(TargetKind.UNQUALIFIED_COLUMN, unqualTarget.kind());
        assertEquals("item_code", unqualTarget.columnName());
        assertTrue(unqualTarget.candidateTables().stream().anyMatch(t -> "mrc_asset_tag".equalsIgnoreCase(t.tableName())));
        assertTrue(unqualTarget.candidateTables().stream().anyMatch(t -> "mrc_item".equalsIgnoreCase(t.tableName())));
    }

    @Test
    public void testSchemaQualifiedAndSuppressedPositions() {
        String xml = """
            SELECT db1.mrc_asset_tag.tag_uid
            FROM db1.mrc_asset_tag
            <!-- mrc_asset_tag comment -->
            <if test="id != null">
                WHERE id = #{id}
            </if>
            """;
        // Schema.table.column
        int colOffset = xml.indexOf("tag_uid") + 2;
        CaretDbTarget colTarget = MapperXmlSqlContextHelper.resolveTargetInXml(xml, colOffset, BuiltInDialects.find("mysql"), null);
        assertNotNull(colTarget);
        assertEquals(TargetKind.QUALIFIED_COLUMN, colTarget.kind());
        assertEquals("db1", colTarget.explicitSchema());
        assertEquals("mrc_asset_tag", colTarget.tableName());
        assertEquals("tag_uid", colTarget.columnName());

        // Schema.table in FROM
        int tblOffset = xml.indexOf("FROM db1.mrc_asset_tag") + "FROM db1.mrc_".length();
        CaretDbTarget tblTarget = MapperXmlSqlContextHelper.resolveTargetInXml(xml, tblOffset, BuiltInDialects.find("mysql"), null);
        assertNotNull(tblTarget);
        assertEquals(TargetKind.TABLE, tblTarget.kind());
        assertEquals("db1", tblTarget.explicitSchema());
        assertEquals("mrc_asset_tag", tblTarget.tableName());

        // Inside #{id} placeholder -> null
        int paramOffset = xml.indexOf("#{id}") + 3;
        assertNull(MapperXmlSqlContextHelper.resolveTargetInXml(xml, paramOffset, BuiltInDialects.find("mysql"), null));

        // Inside XML comment -> null
        int commentOffset = xml.indexOf("comment") + 2;
        assertNull(MapperXmlSqlContextHelper.resolveTargetInXml(xml, commentOffset, BuiltInDialects.find("mysql"), null));

        // Inside <if test="..."> attribute -> caretInSqlText is false
        int attrOffset = xml.indexOf("test=\"id") + 6;
        NormalizedSql attrNorm = MapperXmlSqlContextHelper.normalize(xml, attrOffset, null);
        assertFalse(attrNorm.caretInSqlText());
        assertNull(MapperXmlSqlContextHelper.resolveTargetAtCaret(attrNorm, BuiltInDialects.find("mysql")));
    }

    @Test
    public void testForeachUnionAllDerivedTableColumns() {
        String xml = """
            UPDATE t_detail d
            JOIN (
                <foreach collection="list" item="item" separator="UNION ALL">
                    SELECT #{item.id} AS id, #{item.detailQty} AS detail_qty
                </foreach>
            ) v ON d.id = v.id
            SET d.detail_qty = v.det
            """;
        int caretInXml = xml.indexOf("v.det") + "v.det".length();
        NormalizedSql normalized = MapperXmlSqlContextHelper.normalize(xml, caretInXml, null);
        assertTrue(normalized.caretInSqlText());
        SqlCompletionContext ctx = SqlCompletionContextAnalyzer.analyze(
            normalized.sql(),
            normalized.caretOffset(),
            BuiltInDialects.find("mysql")
        );
        assertEquals(SqlCompletionContext.Kind.QUALIFIED_COLUMN, ctx.kind());
        assertEquals("v", ctx.qualifier());
        assertEquals("det", ctx.prefix());
        assertEquals(1, ctx.cteDefs().size());
        assertEquals("v", ctx.cteDefs().get(0).name());
        assertTrue(ctx.cteDefs().get(0).columns().contains("id"));
        assertTrue(ctx.cteDefs().get(0).columns().contains("detail_qty"));
    }

    @Test
    public void testColumnCompletionPresentationAndTypeFormatting() {
        ColumnDescriptor notNullPk = new ColumnDescriptor("id", "mrc_asset_tag", "BIGINT", false, true, true, "主键ID");
        assertEquals("bigint · NOT NULL", MapperXmlTableColumnCompletionContributor.formatColumnTypeAndNullability(notNullPk));
        assertEquals(" [PK]  主键ID", MapperXmlTableColumnCompletionContributor.formatColumnTailText(notNullPk, null));

        ColumnDescriptor nullableCol = new ColumnDescriptor("item_name", "mrc_asset_tag", "VARCHAR(128)", true, false, false, "物料名称");
        assertEquals("varchar(128) · NULL", MapperXmlTableColumnCompletionContributor.formatColumnTypeAndNullability(nullableCol));
        assertEquals(" (mat)  物料名称", MapperXmlTableColumnCompletionContributor.formatColumnTailText(nullableCol, "mat"));

        assertEquals("DECIMAL(10,2)", StandaloneMetadataCache.formatColumnType("DECIMAL", 10, 2));
        assertEquals("VARCHAR(64)", StandaloneMetadataCache.formatColumnType("VARCHAR", 64, 0));
        assertEquals("DATETIME", StandaloneMetadataCache.formatColumnType("DATETIME", 19, 0));
        assertEquals("TEXT", StandaloneMetadataCache.formatColumnType("TEXT", 65535, 0));
        assertEquals("JSON", StandaloneMetadataCache.formatColumnType("JSON", 1073741824, 0));
    }

    @Test
    public void testCteForeachUpdateJoinResolvesTableAliasAndCteColumns() {
        String xml = """
            with t1 as (
            <foreach collection="boxLocationList" item="item" separator="UNION ALL" >
                SELECT #{item.boxNo} as box_no , #{item.locationNo} as location_no , #{item.locationName} as location_name
            </foreach>
            )
            update ftw_factory_order_box ffot
            inner join t1 on ffot.box_no = t1.box_no
            and ffot.order_no = #{orderNo}
            set ffot.location_no = t1.location_no,
            ffot.location_name = t1.location_name
            where ffot.order_no = #{orderNo}
            """;
        int caretOnFfot = xml.indexOf("ffot.location_no") + "ffot.".length();
        NormalizedSql normFfot = MapperXmlSqlContextHelper.normalize(xml, caretOnFfot, null);
        assertTrue(normFfot.caretInSqlText());
        SqlCompletionContext ctxFfot = SqlCompletionContextAnalyzer.analyze(
            normFfot.sql(),
            normFfot.caretOffset(),
            BuiltInDialects.find("mysql")
        );
        assertEquals(SqlCompletionContext.Kind.QUALIFIED_COLUMN, ctxFfot.kind());
        assertEquals("ffot", ctxFfot.qualifier());
        assertTrue(ctxFfot.tableRefs().stream().anyMatch(ref -> ref.matchesQualifier("ffot")
            && "ftw_factory_order_box".equalsIgnoreCase(ref.tableName())));

        assertEquals(1, ctxFfot.cteDefs().size());
        assertEquals("t1", ctxFfot.cteDefs().get(0).name());
        assertTrue(ctxFfot.cteDefs().get(0).columns().contains("box_no"));
        assertTrue(ctxFfot.cteDefs().get(0).columns().contains("location_no"));
        assertTrue(ctxFfot.cteDefs().get(0).columns().contains("location_name"));
    }
}
