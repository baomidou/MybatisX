package com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor;

import org.junit.Assert;
import org.junit.Test;

import java.math.BigDecimal;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class BuiltInResultFormattersTest {

    private static ResultSelectionData sampleUsers() {
        List<ResultColumnMeta> cols = List.of(
            new ResultColumnMeta(0, "id", "BIGINT", Types.BIGINT, "users", false, true),
            new ResultColumnMeta(1, "name", "VARCHAR", Types.VARCHAR, "users", false, false),
            new ResultColumnMeta(2, "score", "DECIMAL", Types.DECIMAL, "users", true, false),
            new ResultColumnMeta(3, "active", "BOOLEAN", Types.BOOLEAN, "users", false, false)
        );
        List<Object> row1 = Arrays.asList(1L, "Alice, \"A\"", new BigDecimal("99.50"), Boolean.TRUE);
        List<Object> row2 = Arrays.asList(2L, null, new BigDecimal("10.00"), Boolean.FALSE);
        return new ResultSelectionData(cols, List.of(row1, row2), null, "users", "app", "mysql", false, false, false);
    }

    @Test
    public void testCsvAsNeededQuotingAndNullText() {
        CsvFormatSpec csv = CsvFormatSpec.defaultCsv();
        csv.setNullText("NULL");
        String out = BuiltInResultFormatters.formatCsv(sampleUsers(), csv);
        String expected = String.join("\n",
            "id,name,score,active",
            "1,\"Alice, \"\"A\"\"\",99.50,true",
            "2,NULL,10.00,false"
        );
        Assert.assertEquals(expected, out);
    }

    @Test
    public void testCsvAlwaysQuoteBackslashEscapeAndNoHeader() {
        CsvFormatSpec csv = CsvFormatSpec.defaultCsv();
        csv.setFirstRowIsHeader(false);
        csv.setQuotationPolicyEnum(CsvFormatSpec.QuotationPolicy.ALWAYS);
        csv.setEscapeMethodEnum(CsvFormatSpec.EscapeMethod.BACKSLASH);
        csv.setRowPrefix("[");
        csv.setRowSuffix("]");
        csv.setRecordSeparator("\r\n");

        List<ResultColumnMeta> cols = List.of(
            new ResultColumnMeta(0, "k", "VARCHAR", Types.VARCHAR, "t", false, false)
        );
        ResultSelectionData data = new ResultSelectionData(
            cols, List.of(List.of("a\"b\\c")), null, "t", null, "mysql", false, false, false
        );
        Assert.assertEquals("[\"a\\\"b\\\\c\"]", BuiltInResultFormatters.formatCsv(data, csv));
    }

    @Test
    public void testCsvNonContiguousSelectionMaskPreservesColumns() {
        List<ResultColumnMeta> cols = List.of(
            new ResultColumnMeta(0, "a", "INT", Types.INTEGER, "t", false, false),
            new ResultColumnMeta(1, "b", "INT", Types.INTEGER, "t", false, false)
        );
        List<List<Object>> rows = List.of(
            List.of(10, 20),
            List.of(30, 40)
        );
        boolean[][] mask = {
            {true, false},
            {false, true}
        };
        ResultSelectionData data = new ResultSelectionData(cols, rows, mask, "t", null, "mysql", false, false, false);
        CsvFormatSpec tsv = CsvFormatSpec.defaultTsv();
        String expected = "a\tb\n10\t\n\t40";
        Assert.assertEquals(expected, BuiltInResultFormatters.formatCsv(data, tsv));
    }

    @Test
    public void testSqlInsertTypedValuesAndSkipFlags() {
        ResultSelectionData base = sampleUsers();
        ResultSelectionData skipped = new ResultSelectionData(
            base.getColumns(), base.getRows(), null, base.getTableName(), base.getSchemaName(), base.getDialectId(),
            false, true, true
        );
        String out = BuiltInResultFormatters.formatSqlInsert(skipped);
        String expected = String.join("\n",
            "INSERT INTO users (name, active) VALUES ('Alice, \"A\"', true);",
            "INSERT INTO users (name, active) VALUES (NULL, false);"
        );
        Assert.assertEquals(expected, out);
    }

    @Test
    public void testSqlInsertHandlesMySqlBackslashAndBytesAndFallbackTable() {
        List<ResultColumnMeta> cols = List.of(
            new ResultColumnMeta(0, "path", "VARCHAR", Types.VARCHAR, null, false, false),
            new ResultColumnMeta(1, "raw", "BLOB", Types.BLOB, null, false, false)
        );
        List<Object> row = List.of("C:\\temp\\a'b", new byte[]{0x0A, (byte) 0xFF});
        ResultSelectionData data = new ResultSelectionData(cols, List.of(row), null, null, null, "mysql", false, false, false);
        Assert.assertEquals(
            "INSERT INTO MY_TABLE (path, raw) VALUES ('C:\\\\temp\\\\a''b', X'0AFF');",
            BuiltInResultFormatters.formatSqlInsert(data)
        );
    }

    @Test
    public void testSqlUpdateUsesIdAsWhereKey() {
        List<ResultColumnMeta> cols = List.of(
            new ResultColumnMeta(0, "name", "VARCHAR", Types.VARCHAR, "users", false, false),
            new ResultColumnMeta(1, "id", "BIGINT", Types.BIGINT, "users", false, false),
            new ResultColumnMeta(2, "age", "INT", Types.INTEGER, "users", false, false)
        );
        List<Object> row = Arrays.asList("Alice", 42L, 30);
        ResultSelectionData data = new ResultSelectionData(cols, List.of(row), null, "users", null, "postgresql", false, false, false);
        Assert.assertEquals(
            "UPDATE users SET name = 'Alice', age = 30 WHERE id = 42;",
            BuiltInResultFormatters.formatSqlUpdate(data)
        );
    }

    @Test
    public void testWhereClauseSingleColumnInAndNull() {
        List<ResultColumnMeta> cols = List.of(
            new ResultColumnMeta(0, "id", "BIGINT", Types.BIGINT, "users", false, false)
        );
        List<List<Object>> rows = new ArrayList<>();
        rows.add(List.of(1L));
        rows.add(List.of(2L));
        rows.add(Arrays.asList((Object) null));
        ResultSelectionData data = new ResultSelectionData(cols, rows, null, "users", null, "mysql", false, false, false);
        Assert.assertEquals("(id IN (1, 2) OR id IS NULL)", BuiltInResultFormatters.formatWhereClause(data));
    }

    @Test
    public void testWhereClauseMultipleColumns() {
        List<ResultColumnMeta> cols = List.of(
            new ResultColumnMeta(0, "k1", "INT", Types.INTEGER, "t", false, false),
            new ResultColumnMeta(1, "k2", "VARCHAR", Types.VARCHAR, "t", false, false)
        );
        List<List<Object>> rows = List.of(
            List.of(1, "a"),
            Arrays.asList(2, null)
        );
        ResultSelectionData data = new ResultSelectionData(cols, rows, null, "t", null, "mysql", false, false, false);
        Assert.assertEquals("(k1 = 1 AND k2 = 'a')\n  OR (k1 = 2 AND k2 IS NULL)", BuiltInResultFormatters.formatWhereClause(data));
    }

    @Test
    public void testSqlInSingleAndMultiColumn() {
        List<ResultColumnMeta> singleCol = List.of(
            new ResultColumnMeta(0, "code", "VARCHAR", Types.VARCHAR, "t", false, false)
        );
        List<List<Object>> singleRows = Arrays.asList(
            List.of("A"),
            List.of("B"),
            List.of("A"),
            Arrays.asList((Object) null)
        );
        ResultSelectionData singleData = new ResultSelectionData(singleCol, singleRows, null, "t", null, "mysql", false, false, false);
        Assert.assertEquals("('A', 'B', NULL)", BuiltInResultFormatters.formatSqlIn(singleData));

        List<ResultColumnMeta> multiCols = List.of(
            new ResultColumnMeta(0, "k1", "INT", Types.INTEGER, "t", false, false),
            new ResultColumnMeta(1, "k2", "VARCHAR", Types.VARCHAR, "t", false, false)
        );
        List<List<Object>> multiRows = List.of(
            List.of(1, "x"),
            List.of(1, "x"),
            List.of(2, "y")
        );
        ResultSelectionData multiData = new ResultSelectionData(multiCols, multiRows, null, "t", null, "mysql", false, false, false);
        Assert.assertEquals("((1, 'x'), (2, 'y'))", BuiltInResultFormatters.formatSqlIn(multiData));
    }

    @Test
    public void testSqlInsertMultirowStandardAndOracleAndSparse() {
        List<ResultColumnMeta> cols = List.of(
            new ResultColumnMeta(0, "id", "BIGINT", Types.BIGINT, "users", false, false),
            new ResultColumnMeta(1, "name", "VARCHAR", Types.VARCHAR, "users", false, false)
        );
        List<List<Object>> rows = List.of(
            List.of(1L, "Alice"),
            List.of(2L, "Bob")
        );
        ResultSelectionData mysqlData = new ResultSelectionData(cols, rows, null, "users", null, "mysql", false, false, false);
        Assert.assertEquals(
            "INSERT INTO users (id, name)\nVALUES (1, 'Alice'),\n       (2, 'Bob');",
            BuiltInResultFormatters.formatSqlInsertMultirow(mysqlData)
        );

        ResultSelectionData oracleData = new ResultSelectionData(cols, rows, null, "users", null, "oracle", false, false, false);
        Assert.assertEquals(
            "INSERT ALL\n  INTO users (id, name) VALUES (1, 'Alice')\n  INTO users (id, name) VALUES (2, 'Bob')\nSELECT 1 FROM DUAL;",
            BuiltInResultFormatters.formatSqlInsertMultirow(oracleData)
        );

        boolean[][] mask = {
            {true, true},
            {true, false}
        };
        ResultSelectionData sparseData = new ResultSelectionData(cols, rows, mask, "users", null, "mysql", false, false, false);
        Assert.assertEquals(
            "INSERT INTO users (id, name) VALUES (1, 'Alice');\nINSERT INTO users (id) VALUES (2);",
            BuiltInResultFormatters.formatSqlInsertMultirow(sparseData)
        );
    }

    @Test
    public void testSqlUpdateByCompositePrimaryKeyAndUniqueIndexAndFallback() {
        List<ResultColumnMeta> cols = List.of(
            new ResultColumnMeta(0, "tenant_id", "BIGINT", Types.BIGINT, "users", false, false),
            new ResultColumnMeta(1, "user_id", "BIGINT", Types.BIGINT, "users", false, false),
            new ResultColumnMeta(2, "email", "VARCHAR", Types.VARCHAR, "users", false, false),
            new ResultColumnMeta(3, "name", "VARCHAR", Types.VARCHAR, "users", false, false)
        );
        List<TableKeyInfo> keys = List.of(
            new TableKeyInfo("PRIMARY", true, List.of("tenant_id", "user_id")),
            new TableKeyInfo("uk_email", false, List.of("email"))
        );
        List<List<Object>> rows = List.of(List.of(10L, 42L, "a@example.com", "Alice"));
        ResultSelectionData data = new ResultSelectionData(cols, rows, null, "users", null, "mysql", false, false, false, keys);

        Assert.assertEquals(
            "UPDATE users SET email = 'a@example.com', name = 'Alice' WHERE tenant_id = 10 AND user_id = 42;",
            BuiltInResultFormatters.formatSqlUpdate(data, TableKeyInfo.TOKEN_PRIMARY_KEY)
        );
        Assert.assertEquals(
            "UPDATE users SET tenant_id = 10, user_id = 42, name = 'Alice' WHERE email = 'a@example.com';",
            BuiltInResultFormatters.formatSqlUpdate(data, TableKeyInfo.TOKEN_INDEX_PREFIX + "uk_email")
        );
        Assert.assertEquals(
            "UPDATE users SET email = 'a@example.com', name = 'Alice' WHERE tenant_id = 10 AND user_id = 42;",
            BuiltInResultFormatters.formatSqlUpdate(data, TableKeyInfo.TOKEN_INDEX_PREFIX + "missing_idx")
        );

        ResultSelectionData pkOnly = new ResultSelectionData(
            cols.subList(0, 2),
            List.of(List.of(10L, 42L)),
            null, "users", null, "mysql", false, false, false,
            List.of(new TableKeyInfo("PRIMARY", true, List.of("tenant_id", "user_id")))
        );
        Assert.assertEquals(
            "UPDATE users SET tenant_id = 10, user_id = 42 WHERE tenant_id = 10 AND user_id = 42;",
            BuiltInResultFormatters.formatSqlUpdate(pkOnly, TableKeyInfo.TOKEN_PRIMARY_KEY)
        );
    }

    @Test
    public void testSqlDeleteUsesKeyOrAllSelectedColumns() {
        List<ResultColumnMeta> cols = List.of(
            new ResultColumnMeta(0, "id", "BIGINT", Types.BIGINT, "users", false, false),
            new ResultColumnMeta(1, "name", "VARCHAR", Types.VARCHAR, "users", false, false)
        );
        List<List<Object>> rows = List.of(List.of(7L, "Alice"));
        ResultSelectionData withPk = new ResultSelectionData(
            cols, rows, null, "users", null, "mysql", false, false, false,
            List.of(new TableKeyInfo("PRIMARY", true, List.of("id")))
        );
        Assert.assertEquals("DELETE FROM users WHERE id = 7;", BuiltInResultFormatters.formatSqlDelete(withPk));

        ResultSelectionData withoutKeys = new ResultSelectionData(cols, rows, null, "users", null, "mysql", false, false, false);
        Assert.assertEquals("DELETE FROM users WHERE id = 7 AND name = 'Alice';", BuiltInResultFormatters.formatSqlDelete(withoutKeys));
    }

    @Test
    public void testStructuredTextFormats() {
        List<ResultColumnMeta> cols = List.of(
            new ResultColumnMeta(0, "id", "INT", Types.INTEGER, "users", false, false),
            new ResultColumnMeta(1, "1st note", "VARCHAR", Types.VARCHAR, "users", false, false),
            new ResultColumnMeta(2, "ok", "BOOLEAN", Types.BOOLEAN, "users", false, false)
        );
        List<List<Object>> rows = List.of(
            List.of(1, "a|b\n<c>", Boolean.TRUE),
            Arrays.asList(2, null, Boolean.FALSE)
        );
        ResultSelectionData data = new ResultSelectionData(cols, rows, null, "users", null, "mysql", false, false, false);

        String json = BuiltInResultFormatters.formatJson(data);
        Assert.assertTrue(json.startsWith("[\n  {"));
        Assert.assertTrue(json.contains("\"id\": 1"));
        Assert.assertTrue(json.contains("\"1st note\": \"a|b\\n<c>\""));
        Assert.assertTrue(json.contains("\"1st note\": null"));

        String jsonLines = BuiltInResultFormatters.formatJsonLines(data);
        Assert.assertEquals(2, jsonLines.split("\n").length);
        Assert.assertTrue(jsonLines.startsWith("{\"id\": 1, \"1st note\": \"a|b\\n<c>\", \"ok\": true}"));

        String md = BuiltInResultFormatters.formatMarkdown(data);
        Assert.assertTrue(md.startsWith("| id | 1st note | ok |\n| --- | --- | --- |"));
        Assert.assertTrue(md.contains("| 1 | a\\|b<br><c> | true |"));

        String html = BuiltInResultFormatters.formatHtml(data);
        Assert.assertTrue(html.contains("<th>1st note</th>"));
        Assert.assertTrue(html.contains("<td>a|b\n&lt;c&gt;</td>"));

        String xml = BuiltInResultFormatters.formatXml(data);
        Assert.assertTrue(xml.contains("<_1st_note>a|b\n&lt;c&gt;</_1st_note>"));
        Assert.assertTrue(xml.contains("<_1st_note/>"));

        String oneRow = BuiltInResultFormatters.formatOneRow(data);
        Assert.assertEquals("1, a|b <c>, true, 2, null, false", oneRow);
    }

    @Test
    public void testPrettyTableAlignsWideCharacters() {
        List<ResultColumnMeta> cols = List.of(
            new ResultColumnMeta(0, "id", "INT", Types.INTEGER, "t", false, false),
            new ResultColumnMeta(1, "name", "VARCHAR", Types.VARCHAR, "t", false, false)
        );
        List<List<Object>> rows = List.of(
            List.of(1, "张三"),
            List.of(2, "Bob")
        );
        ResultSelectionData data = new ResultSelectionData(cols, rows, null, "t", null, "mysql", false, false, false);
        Assert.assertEquals(
            String.join("\n",
                "+----+------+",
                "| id | name |",
                "+----+------+",
                "| 1  | 张三 |",
                "| 2  | Bob  |",
                "+----+------+"
            ),
            BuiltInResultFormatters.formatPretty(data)
        );
    }
}
