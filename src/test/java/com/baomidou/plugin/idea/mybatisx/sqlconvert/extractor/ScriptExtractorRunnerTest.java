package com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.compat.CompatColumn;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.compat.CompatDbms;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.compat.CompatDialect;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.compat.CompatFormatter;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.compat.CompatOut;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.compat.CompatRow;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.compat.CompatRowList;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.compat.CompatTable;
import org.junit.Assert;
import org.junit.Test;

import java.math.BigDecimal;
import java.net.URI;
import java.net.URL;
import java.sql.Types;
import java.util.Arrays;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;

public class ScriptExtractorRunnerTest {

    public static final class FakeSqlStyle {
        public static boolean areKeywordsLowerCase(Object project) {
            return project != null;
        }
    }

    private static ResultSelectionData sampleDictData() {
        List<ResultColumnMeta> cols = List.of(
            new ResultColumnMeta(0, "id", "BIGINT", Types.BIGINT, "system_dict_data", false, true),
            new ResultColumnMeta(1, "label", "VARCHAR", Types.VARCHAR, "system_dict_data", false, false),
            new ResultColumnMeta(2, "remark", "VARCHAR", Types.VARCHAR, "system_dict_data", false, false),
            new ResultColumnMeta(3, "amount", "DECIMAL", Types.DECIMAL, "system_dict_data", false, false)
        );
        List<Object> row1 = Arrays.asList(9L, "暂停", "停用状态", new BigDecimal("1E+3"));
        List<Object> row2 = Arrays.asList(88L, "婚假", null, new BigDecimal("25.50"));
        return new ResultSelectionData(
            cols, List.of(row1, row2), null, "system_dict_data", "test_f1_ftw", "mysql", false, false, false
        );
    }

    @Test
    public void testCompatBindingsAndHelpers() {
        ResultSelectionData data = sampleDictData();
        Map<String, Object> bindings = ScriptExtractorRunner.buildDataGripBindings(data, null);

        Assert.assertTrue(bindings.get("OUT") instanceof Appendable);
        CompatOut out = (CompatOut) bindings.get("OUT");
        out.append("abcdef", 1, 4);
        Assert.assertEquals("bcd", out.toString());

        CompatTable table = (CompatTable) bindings.get("TABLE");
        Assert.assertNotNull(table);
        Assert.assertEquals("system_dict_data", table.getName());
        Assert.assertNotNull(table.getParent());
        Assert.assertEquals("test_f1_ftw", table.getParent().getName());
        Assert.assertSame(table.getParent(), table.getDasParent());

        @SuppressWarnings("unchecked")
        List<CompatColumn> columns = (List<CompatColumn>) bindings.get("COLUMNS");
        Assert.assertEquals(0, columns.get(0).columnNumber());
        Assert.assertEquals(1, columns.get(1).columnNumber());
        Assert.assertEquals(Types.BIGINT, columns.get(0).type());

        CompatRowList rows = (CompatRowList) bindings.get("ROWS");
        Assert.assertEquals(2, rows.size());
        CompatRow firstRow = rows.get(0);
        CompatRow secondRow = rows.get(1);
        Assert.assertEquals(4, firstRow.data().size());

        CompatFormatter formatter = (CompatFormatter) bindings.get("FORMATTER");
        Assert.assertEquals("1000", formatter.format(firstRow, columns.get(3)));
        Assert.assertFalse(formatter.isStringLiteral(firstRow, columns.get(0)));
        Assert.assertTrue(formatter.isStringLiteral(firstRow, columns.get(1)));
        Assert.assertFalse(formatter.isStringLiteral(secondRow, columns.get(2)));
        Assert.assertEquals("VARCHAR", formatter.getTypeName(secondRow, columns.get(2)));

        CompatDialect dialect = (CompatDialect) bindings.get("DIALECT");
        Assert.assertSame(dialect.getDbms(), dialect.getFamilyId());
        CompatDbms dbms = dialect.getDbms();
        Assert.assertTrue(dbms.isMysql());
        Assert.assertFalse(dbms.isClickHouse());
        Assert.assertFalse(dbms.isDb2());
        Assert.assertEquals(Boolean.FALSE, dbms.methodMissing("isSomeFutureDb", null));

        // When no source table is inferred, TABLE should be null (matching DataGrip behavior)
        ResultSelectionData noTable = new ResultSelectionData(
            data.getColumns(), data.getRows(), null, null, null, "clickhouse", false, false, false
        );
        Map<String, Object> noTableBindings = ScriptExtractorRunner.buildDataGripBindings(noTable, null);
        Assert.assertNull(noTableBindings.get("TABLE"));
        Assert.assertTrue(((CompatDialect) noTableBindings.get("DIALECT")).getDbms().isClickHouse());
    }

    @Test
    public void testCompositeClassLoaderDelegatesNonGroovyResourcesAndIsolatesGroovyMetadata() throws Exception {
        URL dbResourceUrl = URI.create("file:///virtual/com/intellij/database/util/DbSqlUtil.class").toURL();
        URL groovyMetaUrl = URI.create("file:///virtual/META-INF/groovy/org.codehaus.groovy.runtime.ExtensionModule").toURL();

        ClassLoader emptyPrimary = new ClassLoader(null) {
            @Override
            public URL getResource(String name) {
                return null;
            }

            @Override
            public Enumeration<URL> getResources(String name) {
                return Collections.emptyEnumeration();
            }
        };

        ClassLoader pluginDelegate = new ClassLoader(null) {
            @Override
            public URL getResource(String name) {
                if ("com/intellij/database/util/DbSqlUtil.class".equals(name)) {
                    return dbResourceUrl;
                }
                if ("META-INF/groovy/org.codehaus.groovy.runtime.ExtensionModule".equals(name)) {
                    return groovyMetaUrl;
                }
                return null;
            }

            @Override
            public Enumeration<URL> getResources(String name) {
                URL found = getResource(name);
                return found != null
                    ? Collections.enumeration(List.of(found))
                    : Collections.emptyEnumeration();
            }
        };

        ClassLoader sharedComposite = GroovyRuntimeLocator.createCompositeClassLoader(
            emptyPrimary, false, List.of(pluginDelegate)
        );
        Assert.assertEquals(dbResourceUrl, sharedComposite.getResource("com/intellij/database/util/DbSqlUtil.class"));
        Assert.assertEquals(
            groovyMetaUrl,
            sharedComposite.getResource("META-INF/groovy/org.codehaus.groovy.runtime.ExtensionModule")
        );

        ClassLoader isolatedComposite = GroovyRuntimeLocator.createCompositeClassLoader(
            emptyPrimary, true, List.of(pluginDelegate)
        );
        Assert.assertEquals(dbResourceUrl, isolatedComposite.getResource("com/intellij/database/util/DbSqlUtil.class"));
        Assert.assertNull(
            isolatedComposite.getResource("META-INF/groovy/org.codehaus.groovy.runtime.ExtensionModule")
        );
        Assert.assertFalse(
            isolatedComposite.getResources("META-INF/groovy/org.codehaus.groovy.runtime.ExtensionModule").hasMoreElements()
        );
    }

    @Test
    public void testGroovyScriptResolvesInlineFqnAndRunsDataGripMultirowAndOneRowPatterns() throws Exception {
        GroovyRuntimeLocator.GroovyRuntimeInfo runtime = GroovyRuntimeLocator.autoDetectGroovy();
        if (!runtime.available() || runtime.classLoader() == null) {
            return;
        }

        ResultSelectionData data = sampleDictData();

        String multiRowScript = """
            SEP = ", "
            QUOTE = "'"
            STRING_PREFIX = DIALECT.getDbms().isMicrosoft() ? "N" : ""
            NEWLINE = "\\n"
            KEYWORDS_LOWERCASE = com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.ScriptExtractorRunnerTest.FakeSqlStyle.areKeywordsLowerCase(PROJECT)
            KW_INSERT_INTO = KEYWORDS_LOWERCASE ? "insert into " : "INSERT INTO "
            KW_VALUES = KEYWORDS_LOWERCASE ? ") values" : ") VALUES"
            KW_NULL = KEYWORDS_LOWERCASE ? "null" : "NULL"
            assert !DIALECT.getDbms().isFutureEngine()

            begin = true
            ROWS.each { dataRow ->
                if (begin) {
                    OUT.append(KW_INSERT_INTO)
                    if (TABLE == null) OUT.append("MY_TABLE")
                    else OUT.append(TABLE.getParent().getName()).append(".").append(TABLE.getName())
                    OUT.append(" (")
                    COLUMNS.eachWithIndex { column, idx ->
                        OUT.append(column.name()).append(idx != COLUMNS.size() - 1 ? SEP : "")
                    }
                    OUT.append(KW_VALUES).append(NEWLINE)
                    begin = false
                } else {
                    OUT.append(",").append(NEWLINE)
                }
                OUT.append("(")
                COLUMNS.eachWithIndex { column, idx ->
                    def value = dataRow.value(column)
                    def skipQuote = value == null || !FORMATTER.isStringLiteral(dataRow, column)
                    def stringValue = value != null ? FORMATTER.format(dataRow, column) : KW_NULL
                    if (DIALECT.getDbms().isMysql()) stringValue = stringValue.replace("\\\\", "\\\\\\\\")
                    OUT.append(skipQuote ? "" : STRING_PREFIX + QUOTE)
                       .append(stringValue.replace(QUOTE, QUOTE + QUOTE))
                       .append(skipQuote ? "" : QUOTE)
                       .append(idx != COLUMNS.size() - 1 ? SEP : "")
                }
                OUT.append(")")
            }
            OUT.append(";")
            """;

        String multiRowOut = ScriptExtractorRunner.runGroovyScriptText(
            multiRowScript, "SQL-Insert-Multirow.sql.groovy", data, runtime, null
        );
        String expectedMultiRow = String.join("\n",
            "INSERT INTO test_f1_ftw.system_dict_data (id, label, remark, amount) VALUES",
            "(9, '暂停', '停用状态', 1000),",
            "(88, '婚假', NULL, 25.50);"
        );
        Assert.assertEquals(expectedMultiRow, multiRowOut);

        String oneRowScript = """
            SEP = ", "
            QUOTE = "'"
            KEYWORDS_LOWERCASE = com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.ScriptExtractorRunnerTest.FakeSqlStyle.areKeywordsLowerCase(PROJECT)
            KW_NULL = KEYWORDS_LOWERCASE ? "null" : "NULL"
            def values = []
            ROWS.each { row ->
                def col = COLUMNS[1]
                def val = row.value(col)
                values.add(val == null ? KW_NULL : QUOTE + FORMATTER.format(row, col) + QUOTE)
            }
            OUT.append(values.join(SEP))
            """;
        String oneRowOut = ScriptExtractorRunner.runGroovyScriptText(
            oneRowScript, "One-row.sql.groovy", data, runtime, null
        );
        Assert.assertEquals("'暂停', '婚假'", oneRowOut);

        // If com.intellij.database.util.DbSqlUtil is present on classpath (Ultimate SDK test env),
        // verify inline FQN class resolution without an explicit import does not fail with "No such property: com".
        if (isClassPresent("com.intellij.database.util.DbSqlUtil")) {
            String fqnProbeScript = "OUT.append(com.intellij.database.util.DbSqlUtil.class.getName())";
            String resolvedName = ScriptExtractorRunner.runGroovyScriptText(
                fqnProbeScript, "DbSqlUtilProbe.sql.groovy", data, runtime, null
            );
            Assert.assertEquals("com.intellij.database.util.DbSqlUtil", resolvedName);
        }
    }

    @Test
    public void testAllBundledGroovyExtractorScriptsProduceExpectedOutput() throws Exception {
        GroovyRuntimeLocator.GroovyRuntimeInfo runtime = GroovyRuntimeLocator.autoDetectGroovy();
        if (!runtime.available() || runtime.classLoader() == null) {
            return;
        }

        List<ResultColumnMeta> cols = List.of(
            new ResultColumnMeta(0, "id", "BIGINT", Types.BIGINT, "users", false, true),
            new ResultColumnMeta(1, "name", "VARCHAR", Types.VARCHAR, "users", false, false),
            new ResultColumnMeta(2, "email", "VARCHAR", Types.VARCHAR, "users", false, false),
            new ResultColumnMeta(3, "active", "BOOLEAN", Types.BOOLEAN, "users", false, false)
        );
        List<List<Object>> rows = List.of(
            Arrays.asList(1L, "Alice", "a@example.com", Boolean.TRUE),
            Arrays.asList(2L, "张三", null, Boolean.FALSE)
        );
        List<TableKeyInfo> keys = List.of(
            new TableKeyInfo("PRIMARY", true, List.of("id")),
            new TableKeyInfo("uk_email", false, List.of("email"))
        );
        ResultSelectionData data = new ResultSelectionData(
            cols, rows, null, "users", "app", "mysql", false, false, false, keys
        );

        String sqlInsert = ScriptExtractorRunner.runGroovyScriptText(
            BundledExtractorCatalog.loadBundledContent("SQL-Insert-Statements.sql.groovy"),
            "SQL-Insert-Statements.sql.groovy", data, runtime, null, null
        );
        Assert.assertEquals(
            "INSERT INTO users (id, name, email, active) VALUES (1, 'Alice', 'a@example.com', true);\n"
                + "INSERT INTO users (id, name, email, active) VALUES (2, '张三', NULL, false);",
            sqlInsert
        );

        String sqlMulti = ScriptExtractorRunner.runGroovyScriptText(
            BundledExtractorCatalog.loadBundledContent("SQL-Insert-Multirow.sql.groovy"),
            "SQL-Insert-Multirow.sql.groovy", data, runtime, null, null
        );
        Assert.assertEquals(
            "INSERT INTO users (id, name, email, active)\n"
                + "VALUES (1, 'Alice', 'a@example.com', true),\n"
                + "       (2, '张三', NULL, false);",
            sqlMulti
        );

        String sqlUpdatePk = ScriptExtractorRunner.runGroovyScriptText(
            BundledExtractorCatalog.loadBundledContent("SQL-Update-Statements.sql.groovy"),
            "SQL-Update-Statements.sql.groovy", data, runtime, null, TableKeyInfo.TOKEN_PRIMARY_KEY
        );
        Assert.assertEquals(
            "UPDATE users SET name = 'Alice', email = 'a@example.com', active = true WHERE id = 1;\n"
                + "UPDATE users SET name = '张三', email = NULL, active = false WHERE id = 2;",
            sqlUpdatePk
        );

        String sqlUpdateUk = ScriptExtractorRunner.runGroovyScriptText(
            BundledExtractorCatalog.loadBundledContent("SQL-Update-Statements.sql.groovy"),
            "SQL-Update-Statements.sql.groovy", data, runtime, null, TableKeyInfo.TOKEN_INDEX_PREFIX + "uk_email"
        );
        Assert.assertEquals(
            "UPDATE users SET id = 1, name = 'Alice', active = true WHERE email = 'a@example.com';\n"
                + "UPDATE users SET id = 2, name = '张三', active = false WHERE email IS NULL;",
            sqlUpdateUk
        );

        String sqlDeletePk = ScriptExtractorRunner.runGroovyScriptText(
            BundledExtractorCatalog.loadBundledContent("SQL-Delete-Statements.sql.groovy"),
            "SQL-Delete-Statements.sql.groovy", data, runtime, null, TableKeyInfo.TOKEN_PRIMARY_KEY
        );
        Assert.assertEquals(
            "DELETE FROM users WHERE id = 1;\nDELETE FROM users WHERE id = 2;",
            sqlDeletePk
        );

        String sqlDeleteUk = ScriptExtractorRunner.runGroovyScriptText(
            BundledExtractorCatalog.loadBundledContent("SQL-Delete-Statements.sql.groovy"),
            "SQL-Delete-Statements.sql.groovy", data, runtime, null, TableKeyInfo.TOKEN_INDEX_PREFIX + "uk_email"
        );
        Assert.assertEquals(
            "DELETE FROM users WHERE email = 'a@example.com';\nDELETE FROM users WHERE email IS NULL;",
            sqlDeleteUk
        );

        ResultSelectionData noKeysData = new ResultSelectionData(
            cols, rows, null, "users", "app", "mysql", false, false, false
        );
        String sqlDeleteFallback = ScriptExtractorRunner.runGroovyScriptText(
            BundledExtractorCatalog.loadBundledContent("SQL-Delete-Statements.sql.groovy"),
            "SQL-Delete-Statements.sql.groovy", noKeysData, runtime, null, null
        );
        Assert.assertEquals(
            "DELETE FROM users WHERE id = 1;\nDELETE FROM users WHERE id = 2;",
            sqlDeleteFallback
        );

        String json = ScriptExtractorRunner.runGroovyScriptText(
            BundledExtractorCatalog.loadBundledContent("JSON-Groovy.json.groovy"),
            "JSON-Groovy.json.groovy", data, runtime, null, null
        );
        Assert.assertTrue(json.startsWith("[\n  {"));
        Assert.assertTrue(json.contains("\"email\": null"));

        String jsonLines = ScriptExtractorRunner.runGroovyScriptText(
            BundledExtractorCatalog.loadBundledContent("JSON-Lines-Groovy.jsonl.groovy"),
            "JSON-Lines-Groovy.jsonl.groovy", data, runtime, null, null
        );
        Assert.assertEquals(2, jsonLines.split("\n").length);

        String md = ScriptExtractorRunner.runGroovyScriptText(
            BundledExtractorCatalog.loadBundledContent("Markdown-Groovy.md.groovy"),
            "Markdown-Groovy.md.groovy", data, runtime, null, null
        );
        Assert.assertTrue(md.startsWith("| id | name | email | active |\n| --- | --- | --- | --- |"));

        String html = ScriptExtractorRunner.runGroovyScriptText(
            BundledExtractorCatalog.loadBundledContent("HTML-Groovy.html.groovy"),
            "HTML-Groovy.html.groovy", data, runtime, null, null
        );
        Assert.assertTrue(html.contains("<th>email</th>"));
        Assert.assertTrue(html.contains("<td>Alice</td>"));

        String xml = ScriptExtractorRunner.runGroovyScriptText(
            BundledExtractorCatalog.loadBundledContent("XML-Groovy.xml.groovy"),
            "XML-Groovy.xml.groovy", data, runtime, null, null
        );
        Assert.assertTrue(xml.contains("<email/>"));

        String pretty = ScriptExtractorRunner.runGroovyScriptText(
            BundledExtractorCatalog.loadBundledContent("Pretty-Groovy.txt.groovy"),
            "Pretty-Groovy.txt.groovy", data, runtime, null, null
        );
        Assert.assertTrue(pretty.contains("<null>"));
        Assert.assertTrue(pretty.contains("张三"));

        String oneRow = ScriptExtractorRunner.runGroovyScriptText(
            BundledExtractorCatalog.loadBundledContent("One-Row.sql.groovy"),
            "One-Row.sql.groovy", data, runtime, null, null
        );
        Assert.assertEquals("1, Alice, a@example.com, true, 2, 张三, null, false", oneRow);
    }

    private static boolean isClassPresent(String className) {
        try {
            Class.forName(className, false, ScriptExtractorRunnerTest.class.getClassLoader());
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }
}
