package com.baomidou.plugin.idea.mybatisx.inspection;

import com.baomidou.plugin.idea.mybatisx.inspection.MapperXmlUnescapedSymbolScanner.UnescapedSymbol;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class MapperXmlUnescapedSymbolScannerTest {

    @Test
    public void detectsBareGreaterThanAndLessThanInSelect() {
        String xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE mapper PUBLIC "-//mybatis.org//DTD Mapper 3.0//EN" "http://mybatis.org/dtd/mybatis-3-mapper.dtd">
            <mapper namespace="com.example.StockMapper">
                <select id="selectMatchedEpc" resultType="map">
                    SELECT
                        CASE WHEN tp.avail_qty > 0 THEN 'AVAILABLE' ELSE 'OCCUPIED' END AS status
                    FROM mrc_tag_position tp
                    WHERE tp.qty < 10
                </select>
            </mapper>
            """;

        List<UnescapedSymbol> findings = MapperXmlUnescapedSymbolScanner.scanMapperXml(xml);
        assertEquals(2, findings.size());

        assertEquals(">", findings.get(0).symbol());
        assertEquals("&gt;", findings.get(0).entityReplacement());
        assertEquals("<![CDATA[>]]>", findings.get(0).cdataReplacement());
        assertEquals(">", xml.substring(findings.get(0).startOffset(), findings.get(0).endOffset()));

        assertEquals("<", findings.get(1).symbol());
        assertEquals("&lt;", findings.get(1).entityReplacement());
        assertEquals("<![CDATA[<]]>", findings.get(1).cdataReplacement());
        assertEquals("<", xml.substring(findings.get(1).startOffset(), findings.get(1).endOffset()));
    }

    @Test
    public void detectsCompoundSqlOperatorsAsSingleUnits() {
        String body = """
            SELECT a->>'k', b->'v', c << 1, d >> 1
            FROM t
            WHERE a >= 1 AND b <= 2 AND c <> 3 AND d <=> NULL AND (e & 1) = 1 AND f && g
            """;

        List<UnescapedSymbol> findings = MapperXmlUnescapedSymbolScanner.scanStatementBody(body);
        List<String> symbols = findings.stream().map(UnescapedSymbol::symbol).toList();
        assertEquals(List.of("->>", "->", "<<", ">>", ">=", "<=", "<>", "<=>", "&", "&&"), symbols);

        assertEquals("-&gt;&gt;", findings.get(0).entityReplacement());
        assertEquals("<![CDATA[->>]]>", findings.get(0).cdataReplacement());
        assertEquals("&lt;=&gt;", findings.get(7).entityReplacement());
        assertEquals("<![CDATA[<=>]]>", findings.get(7).cdataReplacement());
        assertEquals("&amp;", findings.get(8).entityReplacement());
        assertEquals("&amp;&amp;", findings.get(9).entityReplacement());
    }

    @Test
    public void ignoresCdataCommentsEntitiesAndDynamicTags() {
        String xml = """
            <mapper namespace="com.example.UserMapper">
                <select id="find" resultType="map">
                    <!-- comment with > < & -->
                    SELECT id, user_name
                    FROM t_user
                    <where>
                        <if test="age != null and age > 18">
                            AND age &gt;= #{age}
                            AND score &lt;= 100
                            AND code &lt;&gt; 'X'
                            AND flag = &#60;1&#62;
                            AND hex = &#x3C;2&#x3E;
                            AND name = 'a &amp; b'
                        </if>
                        <![CDATA[
                            AND created_at >= '2026-01-01' AND amount < 100 AND (mask & 1) = 1
                        ]]>
                    </where>
                    <selectKey keyProperty="id" order="AFTER" resultType="long">
                        SELECT LAST_INSERT_ID()
                    </selectKey>
                </select>
            </mapper>
            """;

        List<UnescapedSymbol> findings = MapperXmlUnescapedSymbolScanner.scanMapperXml(xml);
        assertTrue("Expected no findings but got: " + findings, findings.isEmpty());
    }

    @Test
    public void detectsNoSpaceLessThanEvenWhenNameLooksLikeTagOrKeywordPrefix() {
        String body = "SELECT CASE WHEN a<b THEN 1 WHEN a<select_cnt THEN 2 ELSE 3 END FROM t";
        List<UnescapedSymbol> findings = MapperXmlUnescapedSymbolScanner.scanStatementBody(body);
        assertEquals(2, findings.size());
        assertEquals("<", findings.get(0).symbol());
        assertEquals("<", findings.get(1).symbol());
    }

    @Test
    public void detectsBareAmpersandBeforeWordFollowedBySemicolon() {
        String body = "WHERE flags & mask = 1; SELECT a=1&b=2;";
        List<UnescapedSymbol> findings = MapperXmlUnescapedSymbolScanner.scanStatementBody(body);
        assertEquals(2, findings.size());
        assertEquals("&", findings.get(0).symbol());
        assertEquals("&", findings.get(1).symbol());
    }
}
