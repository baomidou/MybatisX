package com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.SqlExecutionOutcome;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.ui.ResultTablePanel;
import org.junit.Assert;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.swing.RowSorter;
import javax.swing.SortOrder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.file.Path;
import java.sql.Date;
import java.sql.Time;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

public class ResultExcelExporterTest {

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void testExportAllTypesAndValidateOoxmlStructure() throws Exception {
        List<ResultColumnMeta> cols = List.of(
            new ResultColumnMeta(0, "id", "BIGINT", Types.BIGINT, "orders", false, true),
            new ResultColumnMeta(1, "snowflake_id", "BIGINT", Types.BIGINT, "orders", false, false),
            new ResultColumnMeta(2, "name", "VARCHAR", Types.VARCHAR, "orders", false, false),
            new ResultColumnMeta(3, "amount", "DECIMAL", Types.DECIMAL, "orders", false, false),
            new ResultColumnMeta(4, "huge_decimal", "DECIMAL", Types.DECIMAL, "orders", false, false),
            new ResultColumnMeta(5, "active", "BOOLEAN", Types.BOOLEAN, "orders", false, false),
            new ResultColumnMeta(6, "biz_date", "DATE", Types.DATE, "orders", false, false),
            new ResultColumnMeta(7, "created_at", "TIMESTAMP", Types.TIMESTAMP, "orders", false, false),
            new ResultColumnMeta(8, "biz_time", "TIME", Types.TIME, "orders", false, false),
            new ResultColumnMeta(9, "old_date", "DATE", Types.DATE, "orders", false, false),
            new ResultColumnMeta(10, "raw_bytes", "BLOB", Types.BLOB, "orders", false, false)
        );
        List<Object> row1 = Arrays.asList(
            42L,
            1874512345678901234L, // 19-digit Snowflake ID -> must be text to preserve exact digits
            "  车间A & <SKU>\u0000\u0007\n第二行  ",
            new BigDecimal("1234.50"),
            new BigDecimal("12345678901234567890.12345"), // >15 significant digits -> must be text
            Boolean.TRUE,
            Date.valueOf(LocalDate.of(2026, 12, 26)),
            Timestamp.valueOf(LocalDateTime.of(2026, 12, 26, 12, 0, 0)),
            Time.valueOf("06:00:00"),
            LocalDate.of(1899, 5, 1), // pre-1900-03-01 -> ISO string fallback
            new byte[]{0x0A, (byte) 0xFF}
        );
        List<Object> row2 = Arrays.asList(
            new BigInteger("999999999999999"), // max 15-digit exact integer
            null,
            "=SUM(A1:A2)", // string starting with '=' must stay inlineStr (no formula injection)
            BigDecimal.ZERO,
            Double.NaN,
            Boolean.FALSE,
            null,
            null,
            null,
            null,
            null
        );

        ResultSelectionData data = new ResultSelectionData(
            cols, List.of(row1, row2), null, "orders", "app", "mysql", false, false, false
        );

        Path output = temporaryFolder.newFile("typed_export.xlsx").toPath();
        ResultExcelExporter.ExportSummary summary = ResultExcelExporter.export(data, output, "selectSkuLocationList");
        Assert.assertEquals(2, summary.rowCount());
        Assert.assertEquals(11, summary.columnCount());
        Assert.assertEquals(1, summary.sheetCount());

        try (ZipFile zip = new ZipFile(output.toFile())) {
            Assert.assertNotNull(zip.getEntry("[Content_Types].xml"));
            Assert.assertNotNull(zip.getEntry("_rels/.rels"));
            Assert.assertNotNull(zip.getEntry("xl/workbook.xml"));
            Assert.assertNotNull(zip.getEntry("xl/_rels/workbook.xml.rels"));
            Assert.assertNotNull(zip.getEntry("xl/styles.xml"));
            Assert.assertNotNull(zip.getEntry("xl/worksheets/sheet1.xml"));

            // Ensure every XML entry parses cleanly with namespace-aware DOM parser
            parseXml(zip, "[Content_Types].xml");
            parseXml(zip, "_rels/.rels");
            Document wb = parseXml(zip, "xl/workbook.xml");
            parseXml(zip, "xl/_rels/workbook.xml.rels");
            parseXml(zip, "xl/styles.xml");
            Document sheet = parseXml(zip, "xl/worksheets/sheet1.xml");

            Element sheetEl = (Element) wb.getElementsByTagName("sheet").item(0);
            Assert.assertEquals("selectSkuLocationList", sheetEl.getAttribute("name"));

            Map<String, Element> cells = indexCellsByRef(sheet);
            // Header row
            Assert.assertEquals("id", readCellText(cells.get("A1")));
            Assert.assertEquals("1", cells.get("A1").getAttribute("s"));
            Assert.assertEquals("raw_bytes", readCellText(cells.get("K1")));

            // Row 2 typed cells
            Assert.assertEquals("n", cells.get("A2").getAttribute("t"));
            Assert.assertEquals("42", readCellText(cells.get("A2")));

            // 19-digit Snowflake ID preserved as exact text with text style
            Assert.assertEquals("inlineStr", cells.get("B2").getAttribute("t"));
            Assert.assertEquals("6", cells.get("B2").getAttribute("s"));
            Assert.assertEquals("1874512345678901234", readCellText(cells.get("B2")));

            // XML control chars stripped, XML entities escaped, leading/trailing spaces & newline preserved
            Assert.assertEquals("inlineStr", cells.get("C2").getAttribute("t"));
            Assert.assertEquals("  车间A & <SKU>\n第二行  ", readCellText(cells.get("C2")));
            Element c2Text = (Element) cells.get("C2").getElementsByTagName("t").item(0);
            Assert.assertEquals("preserve", c2Text.getAttribute("xml:space"));

            // Numeric decimal vs high-precision text decimal
            Assert.assertEquals("n", cells.get("D2").getAttribute("t"));
            Assert.assertEquals("1234.50", readCellText(cells.get("D2")));
            Assert.assertEquals("inlineStr", cells.get("E2").getAttribute("t"));
            Assert.assertEquals("12345678901234567890.12345", readCellText(cells.get("E2")));

            // Boolean
            Assert.assertEquals("b", cells.get("F2").getAttribute("t"));
            Assert.assertEquals("1", readCellText(cells.get("F2")));

            // Date / DateTime / Time serials
            Assert.assertEquals("3", cells.get("G2").getAttribute("s"));
            Assert.assertEquals("46382", readCellText(cells.get("G2"))); // 2026-12-26 serial
            Assert.assertEquals("4", cells.get("H2").getAttribute("s"));
            Assert.assertEquals(46382.5d, Double.parseDouble(readCellText(cells.get("H2"))), 1e-6);
            Assert.assertEquals("5", cells.get("I2").getAttribute("s"));
            Assert.assertEquals(0.25d, Double.parseDouble(readCellText(cells.get("I2"))), 1e-6);

            // Pre-1900 date falls back to ISO text
            Assert.assertEquals("inlineStr", cells.get("J2").getAttribute("t"));
            Assert.assertEquals("1899-05-01", readCellText(cells.get("J2")));

            // Bytes formatted as hex
            Assert.assertEquals("0x0AFF", readCellText(cells.get("K2")));

            // Row 3 checks
            Assert.assertEquals("n", cells.get("A3").getAttribute("t"));
            Assert.assertEquals("999999999999999", readCellText(cells.get("A3")));
            Assert.assertNull("Null cell should be omitted", cells.get("B3"));
            Assert.assertEquals("inlineStr", cells.get("C3").getAttribute("t"));
            Assert.assertEquals("=SUM(A1:A2)", readCellText(cells.get("C3")));
            Assert.assertEquals("n", cells.get("D3").getAttribute("t"));
            Assert.assertEquals("0", readCellText(cells.get("D3")));
            Assert.assertEquals("inlineStr", cells.get("E3").getAttribute("t"));
            Assert.assertEquals("NaN", readCellText(cells.get("E3")));
            Assert.assertEquals("b", cells.get("F3").getAttribute("t"));
            Assert.assertEquals("0", readCellText(cells.get("F3")));
        }
    }

    @Test
    public void testSelectionMaskOmitsUnselectedCells() throws Exception {
        List<ResultColumnMeta> cols = List.of(
            new ResultColumnMeta(0, "c1", "INT", Types.INTEGER, "t", false, false),
            new ResultColumnMeta(1, "c2", "VARCHAR", Types.VARCHAR, "t", false, false)
        );
        List<List<Object>> rows = List.of(
            List.of(10, "alpha"),
            List.of(20, "beta")
        );
        boolean[][] mask = {
            {true, false},
            {false, true}
        };
        ResultSelectionData data = new ResultSelectionData(cols, rows, mask, "t", null, "mysql", false, false, false);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ResultExcelExporter.ExportSummary summary = ResultExcelExporter.export(data, out, "Selection");
        Assert.assertEquals(2, summary.rowCount());
        Assert.assertEquals(2, summary.columnCount());

        Map<String, byte[]> entries = readZipEntries(out.toByteArray());
        Document sheet = parseXmlBytes(entries.get("xl/worksheets/sheet1.xml"));
        Map<String, Element> cells = indexCellsByRef(sheet);
        Assert.assertEquals("10", readCellText(cells.get("A2")));
        Assert.assertNull("Unselected cell B2 should be empty", cells.get("B2"));
        Assert.assertNull("Unselected cell A3 should be empty", cells.get("A3"));
        Assert.assertEquals("beta", readCellText(cells.get("B3")));
    }

    @Test
    public void testHeaderOnlyExportForZeroRowResultSet() throws Exception {
        SqlExecutionOutcome emptyOutcome = SqlExecutionOutcome.resultSet(
            List.of("workshopNo", "workshopName", "stock"),
            List.of("VARCHAR", "VARCHAR", "BIGINT"),
            List.of(),
            false,
            16
        );
        ResultSelectionData data = ResultExcelExporter.fromOutcome(emptyOutcome);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ResultExcelExporter.ExportSummary summary = ResultExcelExporter.export(data, out, "selectSkuLocationList");
        Assert.assertEquals(0, summary.rowCount());
        Assert.assertEquals(3, summary.columnCount());
        Assert.assertEquals(1, summary.sheetCount());

        Map<String, byte[]> entries = readZipEntries(out.toByteArray());
        Document sheet = parseXmlBytes(entries.get("xl/worksheets/sheet1.xml"));
        Map<String, Element> cells = indexCellsByRef(sheet);
        Assert.assertEquals("workshopNo", readCellText(cells.get("A1")));
        Assert.assertEquals("workshopName", readCellText(cells.get("B1")));
        Assert.assertEquals("stock", readCellText(cells.get("C1")));
        Assert.assertNull(cells.get("A2"));
    }

    @Test
    public void testMultiSheetSplitRepeatsHeaderRow() throws Exception {
        List<ResultColumnMeta> cols = List.of(
            new ResultColumnMeta(0, "seq", "INT", Types.INTEGER, "t", false, false)
        );
        List<List<Object>> rows = List.of(List.of(1), List.of(2), List.of(3), List.of(4), List.of(5));
        ResultSelectionData data = new ResultSelectionData(cols, rows, null, "t", null, "mysql", false, false, false);

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ResultExcelExporter.ExportSummary summary = ResultExcelExporter.export(data, out, "BigQueryResult", 2, null);
        Assert.assertEquals(5, summary.rowCount());
        Assert.assertEquals(1, summary.columnCount());
        Assert.assertEquals(3, summary.sheetCount());

        Map<String, byte[]> entries = readZipEntries(out.toByteArray());
        Assert.assertTrue(entries.containsKey("xl/worksheets/sheet1.xml"));
        Assert.assertTrue(entries.containsKey("xl/worksheets/sheet2.xml"));
        Assert.assertTrue(entries.containsKey("xl/worksheets/sheet3.xml"));

        Document wb = parseXmlBytes(entries.get("xl/workbook.xml"));
        NodeList sheets = wb.getElementsByTagName("sheet");
        Assert.assertEquals(3, sheets.getLength());
        Assert.assertEquals("BigQueryResult", ((Element) sheets.item(0)).getAttribute("name"));
        Assert.assertEquals("BigQueryResult (2)", ((Element) sheets.item(1)).getAttribute("name"));
        Assert.assertEquals("BigQueryResult (3)", ((Element) sheets.item(2)).getAttribute("name"));

        Document sheet3 = parseXmlBytes(entries.get("xl/worksheets/sheet3.xml"));
        Map<String, Element> s3Cells = indexCellsByRef(sheet3);
        Assert.assertEquals("seq", readCellText(s3Cells.get("A1")));
        Assert.assertEquals("5", readCellText(s3Cells.get("A2")));
    }

    @Test
    public void testExportWithOriginalSqlSecondSheet() throws Exception {
        List<ResultColumnMeta> cols = List.of(
            new ResultColumnMeta(0, "id", "BIGINT", Types.BIGINT, "t_order", false, true),
            new ResultColumnMeta(1, "order_no", "VARCHAR", Types.VARCHAR, "t_order", false, false)
        );
        List<List<Object>> rows = List.of(
            List.of(1001L, "DBCK202611020001")
        );
        ResultSelectionData data = new ResultSelectionData(cols, rows, null, "t_order", "wms", "mysql", false, false, false);

        String originalSql = String.join("\r\n",
            "-- 调拨出库分页查询",
            "SELECT",
            "    t.id,",
            "    t.order_no",
            "FROM t_transfer_out t",
            "",
            "WHERE t.qty > 0 AND t.status <> 'CANCELLED'",
            "  AND t.remark = '=SUM(A1:A2)'"
        );

        Path output = temporaryFolder.newFile("with_sql_sheet.xlsx").toPath();
        ResultExcelExporter.ExportSummary summary = ResultExcelExporter.export(
            data,
            output,
            "selectTransferOutPage",
            new ResultExcelExporter.SqlSheetSpec(originalSql, "原始查询语句", "原始查询语句"),
            null
        );
        Assert.assertEquals(1, summary.rowCount());
        Assert.assertEquals(2, summary.columnCount());
        Assert.assertEquals(2, summary.sheetCount());

        try (ZipFile zip = new ZipFile(output.toFile())) {
            parseXml(zip, "[Content_Types].xml");
            parseXml(zip, "_rels/.rels");
            Document wb = parseXml(zip, "xl/workbook.xml");
            Document rels = parseXml(zip, "xl/_rels/workbook.xml.rels");
            parseXml(zip, "xl/styles.xml");
            Document sheet1 = parseXml(zip, "xl/worksheets/sheet1.xml");
            Document sheet2 = parseXml(zip, "xl/worksheets/sheet2.xml");

            NodeList sheets = wb.getElementsByTagName("sheet");
            Assert.assertEquals(2, sheets.getLength());
            Assert.assertEquals("selectTransferOutPage", ((Element) sheets.item(0)).getAttribute("name"));
            Assert.assertEquals("原始查询语句", ((Element) sheets.item(1)).getAttribute("name"));
            Assert.assertEquals("rId2", ((Element) sheets.item(1)).getAttribute("r:id"));

            // Sheet 1 remains selected; Sheet 2 is not active tab
            Element s1View = (Element) sheet1.getElementsByTagName("sheetView").item(0);
            Element s2View = (Element) sheet2.getElementsByTagName("sheetView").item(0);
            Assert.assertEquals("1", s1View.getAttribute("tabSelected"));
            Assert.assertEquals("", s2View.getAttribute("tabSelected"));
            Assert.assertEquals(0, sheet2.getElementsByTagName("autoFilter").getLength());

            // Verify workbook rels contains sheet1, sheet2, and styles
            Assert.assertEquals(3, rels.getElementsByTagName("Relationship").getLength());

            Map<String, Element> s2Cells = indexCellsByRef(sheet2);
            Assert.assertEquals("原始查询语句", readCellText(s2Cells.get("A1")));
            Assert.assertEquals("1", s2Cells.get("A1").getAttribute("s"));

            // Entire multi-line SQL must stay in a single cell (A2) with normalized LF newlines
            String expectedNormalizedSql = originalSql.replace("\r\n", "\n");
            Assert.assertEquals(expectedNormalizedSql, readCellText(s2Cells.get("A2")));
            Assert.assertEquals("inlineStr", s2Cells.get("A2").getAttribute("t"));
            Assert.assertEquals("7", s2Cells.get("A2").getAttribute("s"));
            Element a2Text = (Element) s2Cells.get("A2").getElementsByTagName("t").item(0);
            Assert.assertEquals("preserve", a2Text.getAttribute("xml:space"));
            Assert.assertNull(s2Cells.get("A3"));

            // Dimension ref covers only header + single SQL cell
            Element dimension = (Element) sheet2.getElementsByTagName("dimension").item(0);
            Assert.assertEquals("A1:A2", dimension.getAttribute("ref"));

            // Row 2 has explicit customHeight tall enough for 8 lines
            Element row2 = (Element) sheet2.getElementsByTagName("row").item(1);
            Assert.assertEquals("1", row2.getAttribute("customHeight"));
            Assert.assertTrue(Double.parseDouble(row2.getAttribute("ht")) >= 100.0d);
        }
    }

    @Test
    public void testSqlSheetDeduplicationDefaultsBlankAndOverlongLine() throws Exception {
        List<ResultColumnMeta> cols = List.of(
            new ResultColumnMeta(0, "id", "INT", Types.INTEGER, "t", false, false)
        );
        List<List<Object>> rows = List.of(List.of(1), List.of(2), List.of(3));
        ResultSelectionData data = new ResultSelectionData(cols, rows, null, "t", null, "mysql", false, false, false);

        // Blank SQL should not create a 2nd sheet
        ByteArrayOutputStream blankOut = new ByteArrayOutputStream();
        ResultExcelExporter.ExportSummary blankSummary = ResultExcelExporter.export(
            data, blankOut, "Original SQL", new ResultExcelExporter.SqlSheetSpec("   \n ", null, null), null
        );
        Assert.assertEquals(1, blankSummary.sheetCount());

        // Null sheetName/headerText falls back to defaults and deduplicates case-insensitively against data sheet name
        ByteArrayOutputStream dedupOut = new ByteArrayOutputStream();
        ResultExcelExporter.ExportSummary dedupSummary = ResultExcelExporter.export(
            data, dedupOut, "original sql", 2, new ResultExcelExporter.SqlSheetSpec("SELECT 1", null, null), null
        );
        Assert.assertEquals(3, dedupSummary.sheetCount()); // 2 data sheets + 1 SQL sheet
        Map<String, byte[]> dedupEntries = readZipEntries(dedupOut.toByteArray());
        Document dedupWb = parseXmlBytes(dedupEntries.get("xl/workbook.xml"));
        NodeList dedupSheets = dedupWb.getElementsByTagName("sheet");
        Assert.assertEquals(3, dedupSheets.getLength());
        Assert.assertEquals("original sql", ((Element) dedupSheets.item(0)).getAttribute("name"));
        Assert.assertEquals("original sql (2)", ((Element) dedupSheets.item(1)).getAttribute("name"));
        Assert.assertEquals("Original SQL_2", ((Element) dedupSheets.item(2)).getAttribute("name"));

        Document sqlSheet = parseXmlBytes(dedupEntries.get("xl/worksheets/sheet3.xml"));
        Map<String, Element> sqlCells = indexCellsByRef(sqlSheet);
        Assert.assertEquals("Original SQL", readCellText(sqlCells.get("A1")));
        Assert.assertEquals("SELECT 1", readCellText(sqlCells.get("A2")));

        // Single line exceeding MAX_CELL_CHARS splits across multiple rows with zero loss
        String hugeSingleLine = "SELECT '" + "x".repeat(ResultExcelExporter.MAX_CELL_CHARS + 25) + "'";
        ByteArrayOutputStream hugeOut = new ByteArrayOutputStream();
        ResultExcelExporter.ExportSummary hugeSummary = ResultExcelExporter.export(
            data, hugeOut, "Result", new ResultExcelExporter.SqlSheetSpec(hugeSingleLine, "SQL", "SQL"), null
        );
        Assert.assertEquals(2, hugeSummary.sheetCount());
        Map<String, byte[]> hugeEntries = readZipEntries(hugeOut.toByteArray());
        Document hugeSqlSheet = parseXmlBytes(hugeEntries.get("xl/worksheets/sheet2.xml"));
        Map<String, Element> hugeCells = indexCellsByRef(hugeSqlSheet);
        String reconstructed = readCellText(hugeCells.get("A2")) + readCellText(hugeCells.get("A3"));
        Assert.assertEquals(hugeSingleLine, reconstructed);
        Assert.assertNull(hugeCells.get("A4"));
    }

    @Test
    public void testColumnLettersSheetAndFileNameHelpers() {
        Assert.assertEquals("A", ResultExcelExporter.toColumnLetters(0));
        Assert.assertEquals("Z", ResultExcelExporter.toColumnLetters(25));
        Assert.assertEquals("AA", ResultExcelExporter.toColumnLetters(26));
        Assert.assertEquals("AB", ResultExcelExporter.toColumnLetters(27));
        Assert.assertEquals("ZZ", ResultExcelExporter.toColumnLetters(701));
        Assert.assertEquals("AAA", ResultExcelExporter.toColumnLetters(702));

        Assert.assertEquals("Result", ResultExcelExporter.sanitizeSheetName(null));
        Assert.assertEquals("Result", ResultExcelExporter.sanitizeSheetName("   "));
        Assert.assertEquals("a_b_c", ResultExcelExporter.sanitizeSheetName("'a/b:c'"));
        Assert.assertEquals(31, ResultExcelExporter.sanitizeSheetName("012345678901234567890123456789012345").length());

        LocalDateTime ts = LocalDateTime.of(2026, 12, 26, 16, 55, 0);
        Assert.assertEquals(
            "selectSkuLocationList_20261226_165500.xlsx",
            ResultExcelExporter.suggestDefaultFileName("selectSkuLocationList", false, ts)
        );
        Assert.assertEquals(
            "selectSkuLocationList_selected_20261226_165500.xlsx",
            ResultExcelExporter.suggestDefaultFileName("selectSkuLocationList", true, ts)
        );
        Assert.assertEquals(
            "a_b_20261226_165500.xlsx",
            ResultExcelExporter.suggestDefaultFileName("a:b", false, ts)
        );
    }

    @Test
    public void testSanitizeCellTextTruncatesOverMaxChars() {
        String longText = "a".repeat(ResultExcelExporter.MAX_CELL_CHARS + 50);
        String sanitized = ResultExcelExporter.sanitizeCellText(longText);
        Assert.assertEquals(ResultExcelExporter.MAX_CELL_CHARS, sanitized.length());
        Assert.assertTrue(sanitized.endsWith("..."));
    }

    @Test
    public void testResultTablePanelBuildsSelectionAndAllRowsInViewOrder() {
        ResultTablePanel panel = new ResultTablePanel(() -> {
        });
        SqlExecutionOutcome outcome = SqlExecutionOutcome.resultSetRich(
            List.of("id", "name"),
            List.of("BIGINT", "VARCHAR"),
            List.of(List.of("2", "Beta"), List.of("1", "Alpha"), List.of("3", "Gamma")),
            false,
            12L,
            List.of(Types.BIGINT, Types.VARCHAR),
            List.of("t_item", "t_item"),
            List.of(false, false),
            List.of(true, false),
            List.of(List.of(2L, "Beta"), List.of(1L, "Alpha"), List.of(3L, "Gamma")),
            "t_item",
            "app",
            "mysql"
        );
        panel.setOutcome(outcome);
        Assert.assertTrue(panel.hasResultColumns());
        Assert.assertFalse(panel.hasSelectedCells());

        // Sort ascending by column 0 ("id") -> view order becomes 1 (Alpha), 2 (Beta), 3 (Gamma)
        panel.getTable().getRowSorter().setSortKeys(List.of(new RowSorter.SortKey(0, SortOrder.ASCENDING)));

        // All rows snapshot respects current view sort order and preserves generated/computed columns
        ResultSelectionData allData = panel.buildAllRowsData();
        Assert.assertNotNull(allData);
        Assert.assertEquals(3, allData.getRowCount());
        Assert.assertEquals(2, allData.getColumnCount());
        Assert.assertFalse(allData.isSkipComputed());
        Assert.assertFalse(allData.isSkipGenerated());
        Assert.assertEquals(1L, allData.getValueAt(0, 0));
        Assert.assertEquals("Alpha", allData.getValueAt(0, 1));
        Assert.assertEquals(3L, allData.getValueAt(2, 0));

        // Select first two view rows, column 1 ("name") only
        panel.getTable().setRowSelectionInterval(0, 1);
        panel.getTable().setColumnSelectionInterval(1, 1);
        Assert.assertTrue(panel.hasSelectedCells());

        ResultSelectionData selData = panel.buildSelectionData(false);
        Assert.assertNotNull(selData);
        Assert.assertEquals(2, selData.getRowCount());
        Assert.assertEquals(1, selData.getColumnCount());
        Assert.assertEquals("name", selData.getColumns().get(0).name());
        Assert.assertEquals("Alpha", selData.getValueAt(0, 0));
        Assert.assertEquals("Beta", selData.getValueAt(1, 0));
    }

    private static Document parseXml(ZipFile zip, String entryName) throws Exception {
        ZipEntry entry = zip.getEntry(entryName);
        Assert.assertNotNull("Missing ZIP entry: " + entryName, entry);
        try (InputStream in = zip.getInputStream(entry)) {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            return factory.newDocumentBuilder().parse(in);
        }
    }

    private static Document parseXmlBytes(byte[] bytes) throws Exception {
        Assert.assertNotNull(bytes);
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        return factory.newDocumentBuilder().parse(new ByteArrayInputStream(bytes));
    }

    private static Map<String, byte[]> readZipEntries(byte[] zipBytes) throws Exception {
        Map<String, byte[]> map = new LinkedHashMap<>();
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zipBytes))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                map.put(entry.getName(), zis.readAllBytes());
            }
        }
        return map;
    }

    private static Map<String, Element> indexCellsByRef(Document sheet) {
        Map<String, Element> map = new LinkedHashMap<>();
        NodeList cells = sheet.getElementsByTagName("c");
        for (int i = 0; i < cells.getLength(); i++) {
            Element el = (Element) cells.item(i);
            map.put(el.getAttribute("r"), el);
        }
        return map;
    }

    private static String readCellText(Element cell) {
        Assert.assertNotNull(cell);
        NodeList tNodes = cell.getElementsByTagName("t");
        if (tNodes.getLength() > 0) {
            return tNodes.item(0).getTextContent();
        }
        NodeList vNodes = cell.getElementsByTagName("v");
        if (vNodes.getLength() > 0) {
            return vNodes.item(0).getTextContent();
        }
        return "";
    }
}
