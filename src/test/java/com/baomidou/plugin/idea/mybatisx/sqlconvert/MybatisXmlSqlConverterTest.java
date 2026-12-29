package com.baomidou.plugin.idea.mybatisx.sqlconvert;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.engine.MybatisXmlSqlConverter;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.engine.SqlExecutionSafetyClassifier;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.engine.SqlVariableExtractor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlConversionResult;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlFormatStyle;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlStatementSource;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableSpec;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableType;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableValue;
import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class MybatisXmlSqlConverterTest {

    private static SqlStatementSource source(String tagName, String body, Map<String, String> fragments) {
        return new SqlStatementSource(
            "test#" + tagName,
            "com.example.BlogMapper",
            "testStmt",
            tagName,
            body,
            fragments,
            Map.of(),
            Map.of(),
            Map.of(),
            null
        );
    }

    @Test
    public void testIncludeExpansionAndTypedSubstitution() {
        String body = """
            SELECT <include refid="Base_Column_List"/>
            FROM t_blog
            WHERE id = #{id,jdbcType=NUMERIC}
              AND title = #{title,jdbcType=VARCHAR}
            """;
        SqlStatementSource src = source("select", body, Map.of("Base_Column_List", "id, age, content, title, money"));
        List<SqlVariableSpec> specs = SqlVariableExtractor.extract(src);
        assertEquals(2, specs.size());
        assertEquals("id", specs.get(0).getName());
        assertEquals(SqlVariableType.NUMBER, specs.get(0).getType());
        assertTrue(specs.get(0).isRequired());
        assertEquals("title", specs.get(1).getName());
        assertEquals(SqlVariableType.STRING, specs.get(1).getType());

        Map<String, SqlVariableValue> values = Map.of(
            "id", SqlVariableValue.enabled(SqlVariableType.NUMBER, "1001"),
            "title", SqlVariableValue.enabled(SqlVariableType.STRING, "O'Reilly MyBatis")
        );

        SqlConversionResult res = MybatisXmlSqlConverter.convert(src, specs, values, false, null, "mysql");
        assertEquals(1, res.getExpandedIncludeCount());
        assertEquals(2, res.getSubstitutedPlaceholderCount());
        assertTrue(res.getExecutableSql().contains("id, age, content, title, money"));
        assertTrue(res.getExecutableSql().contains("id = 1001"));
        assertTrue(res.getExecutableSql().contains("title = 'O''Reilly MyBatis'"));
        assertTrue(res.getParameterizedSql().contains("id = ?"));
        assertTrue(res.getParameterizedSql().contains("title = ?"));
        assertEquals(2, res.getBoundParameters().size());
    }

    @Test
    public void testDynamicWhereIfToggleUpdatesSqlAutomatically() {
        String body = """
            SELECT id, title FROM t_blog
            <where>
                <if test="id != null">
                    AND id = #{id,jdbcType=NUMERIC}
                </if>
                <if test="title != null and title != ''">
                    AND title LIKE CONCAT('%', #{title,jdbcType=VARCHAR}, '%')
                </if>
            </where>
            """;
        SqlStatementSource src = source("select", body, Map.of());
        List<SqlVariableSpec> specs = SqlVariableExtractor.extract(src);
        assertEquals(2, specs.size());
        assertFalse(specs.get(0).isRequired());
        assertFalse(specs.get(1).isRequired());

        // Case 1: both null -> <where> completely omitted
        Map<String, SqlVariableValue> allNull = Map.of(
            "id", SqlVariableValue.disabled(SqlVariableType.NUMBER, "1"),
            "title", SqlVariableValue.disabled(SqlVariableType.STRING, "foo")
        );
        SqlConversionResult r1 = MybatisXmlSqlConverter.convert(src, specs, allNull, false, null, "mysql");
        assertFalse("Empty <where> must not emit WHERE", r1.getExecutableSql().toUpperCase().contains("WHERE"));

        // Case 2: only title enabled -> leading AND stripped cleanly
        Map<String, SqlVariableValue> onlyTitle = Map.of(
            "id", SqlVariableValue.disabled(SqlVariableType.NUMBER, "1"),
            "title", SqlVariableValue.enabled(SqlVariableType.STRING, "java")
        );
        SqlConversionResult r2 = MybatisXmlSqlConverter.convert(src, specs, onlyTitle, false, null, "mysql");
        assertTrue(r2.getExecutableSql().contains("WHERE title LIKE CONCAT('%', 'java', '%')"));
        assertFalse(r2.getExecutableSql().contains("WHERE AND"));

        // Case 3: title enabled with empty string "" -> `title != ''` is false
        Map<String, SqlVariableValue> emptyTitle = Map.of(
            "id", SqlVariableValue.enabled(SqlVariableType.NUMBER, "7"),
            "title", SqlVariableValue.enabled(SqlVariableType.STRING, "")
        );
        SqlConversionResult r3 = MybatisXmlSqlConverter.convert(src, specs, emptyTitle, false, null, "mysql");
        assertTrue(r3.getExecutableSql().contains("WHERE id = 7"));
        assertFalse(r3.getExecutableSql().contains("LIKE"));
    }

    @Test
    public void testSetAndTrimInsertSelectiveAndChooseBindCdata() {
        String updateBody = """
            UPDATE t_blog
            <set>
                <if test="title != null">title = #{title,jdbcType=VARCHAR},</if>
                <if test="age != null">age = #{age,jdbcType=NUMERIC},</if>
            </set>
            WHERE age <![CDATA[ <= ]]> #{maxAge,jdbcType=NUMERIC}
            """;
        SqlStatementSource updateSrc = source("update", updateBody, Map.of());
        List<SqlVariableSpec> updateSpecs = SqlVariableExtractor.extract(updateSrc);
        Map<String, SqlVariableValue> updateVals = Map.of(
            "title", SqlVariableValue.enabled(SqlVariableType.STRING, "New Title"),
            "age", SqlVariableValue.disabled(SqlVariableType.NUMBER, "18"),
            "maxAge", SqlVariableValue.enabled(SqlVariableType.NUMBER, "30")
        );
        SqlConversionResult updateRes = MybatisXmlSqlConverter.convert(updateSrc, updateSpecs, updateVals, false, null, "mysql");
        assertTrue(updateRes.getExecutableSql().contains("SET title = 'New Title'"));
        assertFalse("Trailing comma inside <set> must be removed", updateRes.getExecutableSql().contains("'New Title',"));
        assertTrue(updateRes.getExecutableSql().contains("WHERE age  <=  30") || updateRes.getExecutableSql().contains("age <= 30"));

        String chooseBindBody = """
            <bind name="pattern" value="'%' + kw + '%'"/>
            SELECT * FROM t_blog
            <where>
                <choose>
                    <when test="mode == 1">title LIKE #{pattern}</when>
                    <when test="mode == 2">content LIKE #{pattern}</when>
                    <otherwise>id > 0</otherwise>
                </choose>
            </where>
            ORDER BY ${orderBy}
            """;
        SqlStatementSource cbSrc = source("select", chooseBindBody, Map.of());
        List<SqlVariableSpec> cbSpecs = SqlVariableExtractor.extract(cbSrc);
        // `pattern` is local <bind> variable and must not appear as user input variable
        assertTrue(cbSpecs.stream().noneMatch(s -> "pattern".equals(s.getName())));
        assertTrue(cbSpecs.stream().anyMatch(s -> "orderBy".equals(s.getName()) && s.isRawPlaceholder() && s.getType() == SqlVariableType.RAW));

        Map<String, SqlVariableValue> cbVals = Map.of(
            "kw", SqlVariableValue.enabled(SqlVariableType.STRING, "spring"),
            "mode", SqlVariableValue.enabled(SqlVariableType.NUMBER, "2"),
            "orderBy", SqlVariableValue.enabled(SqlVariableType.RAW, "id DESC")
        );
        SqlConversionResult cbRes = MybatisXmlSqlConverter.convert(cbSrc, cbSpecs, cbVals, false, null, "mysql");
        assertTrue(cbRes.getExecutableSql().contains("WHERE content LIKE '%spring%'"));
        assertFalse(cbRes.getExecutableSql().contains("title LIKE"));
        assertTrue(cbRes.getExecutableSql().contains("ORDER BY id DESC"));
    }

    @Test
    public void testForeachScalarAndObjectBatchAndJsonImport() {
        String scalarInBody = """
            SELECT id FROM t_blog
            WHERE id IN
            <foreach collection="idList" item="item" open="(" separator="," close=")">
                #{item,jdbcType=NUMERIC}
            </foreach>
            """;
        SqlStatementSource scalarSrc = source("select", scalarInBody, Map.of());
        List<SqlVariableSpec> scalarSpecs = SqlVariableExtractor.extract(scalarSrc);
        assertEquals(1, scalarSpecs.size());
        assertEquals("idList", scalarSpecs.get(0).getName());
        assertEquals(SqlVariableType.COLLECTION, scalarSpecs.get(0).getType());
        assertEquals(SqlVariableType.NUMBER, scalarSpecs.get(0).getCollectionElementType());

        Map<String, SqlVariableValue> scalarVals = Map.of(
            "idList", SqlVariableValue.enabled(SqlVariableType.COLLECTION, "10, 20, 30")
        );
        SqlConversionResult scalarRes = MybatisXmlSqlConverter.convert(scalarSrc, scalarSpecs, scalarVals, false, null, "mysql");
        assertTrue(scalarRes.getExecutableSql().contains("(10, 20, 30)"));

        String batchInsertBody = """
            INSERT INTO t_blog(id, title)
            VALUES
            <foreach collection="blogCollection" item="item" separator=",">
                (#{item.id,jdbcType=NUMERIC}, #{item.title,jdbcType=VARCHAR})
            </foreach>
            """;
        SqlStatementSource batchSrc = source("insert", batchInsertBody, Map.of());
        List<SqlVariableSpec> batchSpecs = SqlVariableExtractor.extract(batchSrc);
        assertEquals(1, batchSpecs.size());
        assertEquals("blogCollection", batchSpecs.get(0).getName());
        assertEquals(SqlVariableType.NUMBER, batchSpecs.get(0).getCollectionItemFields().get("id"));
        assertEquals(SqlVariableType.STRING, batchSpecs.get(0).getCollectionItemFields().get("title"));

        Map<String, SqlVariableValue> batchVals = new LinkedHashMap<>();
        int imported = SqlVariableExtractor.applyJsonObject(
            "{\"blogCollection\": [{\"id\": 1, \"title\": \"Alpha\"}, {\"id\": 2, \"title\": \"Beta\"}]}",
            batchSpecs,
            batchVals
        );
        assertEquals(1, imported);

        SqlConversionResult batchRes = MybatisXmlSqlConverter.convert(batchSrc, batchSpecs, batchVals, false, null, "mysql");
        assertTrue(batchRes.getExecutableSql().contains("(1, 'Alpha'), (2, 'Beta')"));
    }

    @Test
    public void testIncludeWithPropertyAndCycleProtection() {
        String body = """
            SELECT <include refid="cols"><property name="alias" value="b"/></include>
            FROM t_blog b
            """;
        SqlStatementSource src = source("select", body, Map.of("cols", "${alias}.id, ${alias}.title"));
        List<SqlVariableSpec> specs = SqlVariableExtractor.extract(src);
        assertTrue("Include <property> placeholders should not leak as user variables", specs.isEmpty());
        SqlConversionResult res = MybatisXmlSqlConverter.convert(src, specs, Map.of(), false, null, "mysql");
        assertTrue(res.getExecutableSql().contains("b.id, b.title"));

        // Cyclic include guard
        SqlStatementSource cyclicSrc = source("select", "SELECT <include refid=\"a\"/>", Map.of(
            "a", "<include refid=\"b\"/>",
            "b", "<include refid=\"a\"/>"
        ));
        SqlConversionResult cyclicRes = MybatisXmlSqlConverter.convert(cyclicSrc, List.of(), Map.of(), false, null, "mysql");
        assertTrue(cyclicRes.getWarnings().stream().anyMatch(w -> w.toLowerCase().contains("cyclic")));
    }

    @Test
    public void testSafetyClassifierAndSingleLineFormatting() {
        assertEquals(SqlExecutionSafetyClassifier.RiskLevel.READ_ONLY,
            SqlExecutionSafetyClassifier.classify("-- comment\nSELECT * FROM t_blog"));
        assertEquals(SqlExecutionSafetyClassifier.RiskLevel.READ_ONLY,
            SqlExecutionSafetyClassifier.classify("WITH cte AS (SELECT 1) SELECT * FROM cte"));
        assertEquals(SqlExecutionSafetyClassifier.RiskLevel.MUTATING,
            SqlExecutionSafetyClassifier.classify("UPDATE t_blog SET title = 'a' WHERE id = 1"));
        assertEquals(SqlExecutionSafetyClassifier.RiskLevel.DANGEROUS_UNFILTERED_WRITE,
            SqlExecutionSafetyClassifier.classify("DELETE FROM t_blog"));
        assertEquals(SqlExecutionSafetyClassifier.RiskLevel.DANGEROUS_UNFILTERED_WRITE,
            SqlExecutionSafetyClassifier.classify("TRUNCATE TABLE t_blog"));

        assertEquals(
            "SELECT id, title FROM t_blog WHERE title = 'a  b'",
            MybatisXmlSqlConverter.toSingleLineSql("SELECT id,\n       title\nFROM t_blog\nWHERE title = 'a  b'")
        );
    }

    @Test
    public void testFormatSqlTextSupportsStylesAndManualEdits() {
        String messy = "select id, name, status from t_user where id = 1 and status = 'ACTIVE' limit 10";

        String standard = MybatisXmlSqlConverter.formatSqlText(messy, SqlFormatStyle.STANDARD, null, "mysql");
        assertTrue(standard.contains("SELECT"));
        assertTrue(standard.contains("\nFROM t_user"));
        assertTrue(standard.contains("LIMIT 10"));

        String singleLine = MybatisXmlSqlConverter.formatSqlText(standard, SqlFormatStyle.SINGLE_LINE, null, "mysql");
        assertFalse(singleLine.contains("\n"));
        assertTrue(singleLine.contains("LIMIT 10"));

        String raw = MybatisXmlSqlConverter.formatSqlText(messy, SqlFormatStyle.RAW, null, "mysql");
        assertEquals(messy, raw);

        String aligned = MybatisXmlSqlConverter.formatSqlText(messy, SqlFormatStyle.ALIGNED, null, "postgresql");
        assertTrue(aligned.contains("SELECT"));
        assertTrue(aligned.contains("FROM"));
        assertTrue(aligned.contains("WHERE"));

        assertEquals(SqlFormatStyle.COMPACT, SqlFormatStyle.fromName("compact", SqlFormatStyle.DEFAULT));
        assertEquals(SqlFormatStyle.DEFAULT, SqlFormatStyle.fromName("unknown", SqlFormatStyle.DEFAULT));
    }

    @Test
    public void testPaginationLimitAndOffsetDefaultValues() {
        // 1. Single-arg LIMIT #{count} -> defaults to top maxRows (e.g. 100), unlimited (0) falls back to 200
        String singleLimitXml = """
            SELECT epc, tag_uid AS tagUid
            FROM mrc_asset_tag
            WHERE deleted = 0
              AND item_code = #{skuCode}
            ORDER BY id DESC
            LIMIT #{count}
            """;
        SqlStatementSource singleSrc = source("select", singleLimitXml, Map.of());
        List<SqlVariableSpec> singleSpecs = SqlVariableExtractor.extract(singleSrc);
        assertEquals(2, singleSpecs.size());
        SqlVariableSpec countSpec = singleSpecs.get(1);
        assertEquals("count", countSpec.getName());
        assertEquals(SqlVariableType.NUMBER, countSpec.getType());
        assertEquals(SqlVariableSpec.PaginationRole.LIMIT, countSpec.getPaginationRole());
        assertEquals("100", countSpec.buildDefaultSampleValue(100));
        assertEquals("500", countSpec.buildDefaultSampleValue(500));
        assertEquals("200", countSpec.buildDefaultSampleValue(0));

        Map<String, SqlVariableValue> singleVals = SqlVariableExtractor.buildInitialValues(singleSpecs, null, 100);
        SqlConversionResult singleRes = MybatisXmlSqlConverter.convert(singleSrc, singleSpecs, singleVals, false, null, "mysql");
        assertTrue(singleRes.getExecutableSql().contains("LIMIT 100"));

        // 2. Two-arg MySQL LIMIT #{offset}, #{pageSize} -> first page (offset=0), count=maxRows (100)
        String twoArgXml = """
            SELECT id, name FROM t_user
            WHERE status = #{status}
            ORDER BY id DESC
            LIMIT #{offset}, #{pageSize}
            """;
        SqlStatementSource twoArgSrc = source("select", twoArgXml, Map.of());
        List<SqlVariableSpec> twoArgSpecs = SqlVariableExtractor.extract(twoArgSrc);
        assertEquals(SqlVariableSpec.PaginationRole.OFFSET, twoArgSpecs.get(1).getPaginationRole());
        assertEquals(SqlVariableSpec.PaginationRole.LIMIT, twoArgSpecs.get(2).getPaginationRole());
        Map<String, SqlVariableValue> twoArgVals = SqlVariableExtractor.buildInitialValues(twoArgSpecs, null, 100);
        assertEquals("0", twoArgVals.get("offset").getRawText());
        assertEquals("100", twoArgVals.get("pageSize").getRawText());
        SqlConversionResult twoArgRes = MybatisXmlSqlConverter.convert(twoArgSrc, twoArgSpecs, twoArgVals, false, null, "mysql");
        assertTrue(twoArgRes.getExecutableSql().contains("LIMIT 0, 100"));

        // 3. LIMIT #{limit} OFFSET #{offset} (PostgreSQL / MySQL)
        String limitOffsetXml = "SELECT id FROM t_user ORDER BY id LIMIT #{limit} OFFSET #{offset}";
        SqlStatementSource loSrc = source("select", limitOffsetXml, Map.of());
        List<SqlVariableSpec> loSpecs = SqlVariableExtractor.extract(loSrc);
        Map<String, SqlVariableValue> loVals = SqlVariableExtractor.buildInitialValues(loSpecs, null, 100);
        assertEquals("100", loVals.get("limit").getRawText());
        assertEquals("0", loVals.get("offset").getRawText());
        SqlConversionResult loRes = MybatisXmlSqlConverter.convert(loSrc, loSpecs, loVals, false, null, "postgresql");
        assertTrue(loRes.getExecutableSql().contains("LIMIT 100 OFFSET 0"));

        // 4. Standard SQL OFFSET #{offset} ROWS FETCH NEXT #{size} ROWS ONLY
        String fetchXml = "SELECT id FROM t_user ORDER BY id OFFSET #{offset} ROWS FETCH NEXT #{size} ROWS ONLY";
        SqlStatementSource fetchSrc = source("select", fetchXml, Map.of());
        List<SqlVariableSpec> fetchSpecs = SqlVariableExtractor.extract(fetchSrc);
        Map<String, SqlVariableValue> fetchVals = SqlVariableExtractor.buildInitialValues(fetchSpecs, null, 100);
        assertEquals("0", fetchVals.get("offset").getRawText());
        assertEquals("100", fetchVals.get("size").getRawText());
        SqlConversionResult fetchRes = MybatisXmlSqlConverter.convert(fetchSrc, fetchSpecs, fetchVals, false, null, "postgresql");
        assertTrue(fetchRes.getExecutableSql().contains("OFFSET 0 ROWS FETCH NEXT 100 ROWS ONLY"));
    }

    @Test
    public void testPaginationWithDynamicXmlBindArithmeticAndFalsePositiveGuards() {
        // 1. Dynamic <if> splitting LIMIT offset and count + OGNL `!= ''` check should still stay NUMBER
        String dynamicXml = """
            SELECT id FROM t_user
            <if test="limit != null and limit != ''">
                LIMIT
                <if test="offset != null">#{offset},</if>
                #{limit}
            </if>
            """;
        SqlStatementSource dynSrc = source("select", dynamicXml, Map.of());
        List<SqlVariableSpec> dynSpecs = SqlVariableExtractor.extract(dynSrc);
        Map<String, SqlVariableValue> dynVals = SqlVariableExtractor.buildInitialValues(dynSpecs, null, 100);
        assertEquals(SqlVariableType.NUMBER, dynVals.get("limit").getType());
        assertEquals("100", dynVals.get("limit").getRawText());
        assertEquals("0", dynVals.get("offset").getRawText());
        SqlConversionResult dynRes = MybatisXmlSqlConverter.convert(dynSrc, dynSpecs, dynVals, false, null, "mysql");
        assertTrue("Expected LIMIT 0, 100 in:\n" + dynRes.getExecutableSql(),
            dynRes.getExecutableSql().replaceAll("\\s+", " ").contains("LIMIT 0, 100"));

        // 2. <choose> with different LIMIT forms + <include> fragment
        String chooseXml = """
            SELECT id FROM t_user
            <choose>
                <when test="offset != null">LIMIT #{offset}, #{size}</when>
                <otherwise><include refid="defaultLimit"/></otherwise>
            </choose>
            """;
        SqlStatementSource chooseSrc = source("select", chooseXml, Map.of("defaultLimit", "LIMIT #{fallbackSize}"));
        List<SqlVariableSpec> chooseSpecs = SqlVariableExtractor.extract(chooseSrc);
        Map<String, SqlVariableValue> chooseVals = SqlVariableExtractor.buildInitialValues(chooseSpecs, null, 100);
        assertEquals("0", chooseVals.get("offset").getRawText());
        assertEquals("100", chooseVals.get("size").getRawText());
        assertEquals("100", chooseVals.get("fallbackSize").getRawText());

        // 3. <bind name="offset" value="(pageNum - 1) * pageSize"/> + LIMIT #{offset}, #{pageSize} -> first page (pageNum=1 -> offset=0)
        String bindXml = """
            <bind name="offset" value="(pageNum - 1) * pageSize"/>
            SELECT id FROM t_user ORDER BY id LIMIT #{offset}, #{pageSize}
            """;
        SqlStatementSource bindSrc = source("select", bindXml, Map.of());
        List<SqlVariableSpec> bindSpecs = SqlVariableExtractor.extract(bindSrc);
        Map<String, SqlVariableValue> bindVals = SqlVariableExtractor.buildInitialValues(bindSpecs, null, 100);
        assertEquals("1", bindVals.get("pageNum").getRawText());
        assertEquals("100", bindVals.get("pageSize").getRawText());
        SqlConversionResult bindRes = MybatisXmlSqlConverter.convert(bindSrc, bindSpecs, bindVals, false, null, "mysql");
        assertTrue(bindRes.getExecutableSql().contains("LIMIT 0, 100"));

        // 4. Inline arithmetic LIMIT (#{pageNo} - 1) * #{size}, #{size} -> pageNo must remain 1 (first page), not 0!
        String arithXml = "SELECT id FROM t_user ORDER BY id LIMIT (#{pageNo} - 1) * #{size}, #{size}";
        SqlStatementSource arithSrc = source("select", arithXml, Map.of());
        List<SqlVariableSpec> arithSpecs = SqlVariableExtractor.extract(arithSrc);
        Map<String, SqlVariableValue> arithVals = SqlVariableExtractor.buildInitialValues(arithSpecs, null, 100);
        assertEquals("1", arithVals.get("pageNo").getRawText());
        assertEquals("100", arithVals.get("size").getRawText());
        SqlConversionResult arithRes = MybatisXmlSqlConverter.convert(arithSrc, arithSpecs, arithVals, false, null, "mysql");
        assertTrue(arithRes.getExecutableSql().contains("LIMIT (1 - 1) * 100, 100"));

        // 5. Raw placeholders ${offset}, ${limit}
        String rawXml = "SELECT id FROM t_user LIMIT ${offset}, ${limit}";
        SqlStatementSource rawSrc = source("select", rawXml, Map.of());
        List<SqlVariableSpec> rawSpecs = SqlVariableExtractor.extract(rawSrc);
        Map<String, SqlVariableValue> rawVals = SqlVariableExtractor.buildInitialValues(rawSpecs, null, 100);
        assertEquals("0", rawVals.get("offset").getRawText());
        assertEquals("100", rawVals.get("limit").getRawText());

        // 6. False-positive guards: column names `limit`/`offset`, string literals, and SQL comments
        String nonPagingXml = """
            SELECT id, t.limit, offset FROM t_quota t
            WHERE t.limit = #{limitVal,jdbcType=NUMERIC}
              AND offset >= #{offsetVal,jdbcType=NUMERIC}
              AND note = 'LIMIT #{ignoredNote}'
              -- LIMIT #{commentedLimit}
            """;
        SqlStatementSource guardSrc = source("select", nonPagingXml, Map.of());
        List<SqlVariableSpec> guardSpecs = SqlVariableExtractor.extract(guardSrc);
        for (SqlVariableSpec spec : guardSpecs) {
            assertEquals("Must not misclassify non-pagination variable: " + spec.getName(),
                SqlVariableSpec.PaginationRole.NONE, spec.getPaginationRole());
        }
        Map<String, SqlVariableValue> guardVals = SqlVariableExtractor.buildInitialValues(guardSpecs, null, 100);
        assertEquals("1", guardVals.get("limitVal").getRawText());
        assertEquals("1", guardVals.get("offsetVal").getRawText());
    }
}
