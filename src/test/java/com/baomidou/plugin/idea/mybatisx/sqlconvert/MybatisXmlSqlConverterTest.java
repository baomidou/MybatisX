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
}
