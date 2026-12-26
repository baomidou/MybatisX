package com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor;

import org.junit.Assert;
import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

public class DataExtractorRegistryTest {

    @Test
    public void testMergeCsvFormatsPrecedence() {
        CsvFormatSpec dgCsv = CsvFormatSpec.defaultCsv();
        dgCsv.setValueSeparator(";");
        dgCsv.setNullText("DG_NULL");

        CsvFormatSpec mxCsv = CsvFormatSpec.defaultCsv();
        mxCsv.setValueSeparator("|");
        mxCsv.setNullText("MX_NULL");

        List<CsvFormatSpec> shared = DataExtractorRegistry.mergeCsvFormats(
            ExtractorConfigMode.SHARED_DATAGRIP, List.of(dgCsv), List.of(mxCsv)
        );
        Assert.assertEquals("DG_NULL", findByName(shared, "CSV").getNullText());

        List<CsvFormatSpec> standalone = DataExtractorRegistry.mergeCsvFormats(
            ExtractorConfigMode.MYBATISX_STANDALONE, List.of(dgCsv), List.of(mxCsv)
        );
        Assert.assertEquals("MX_NULL", findByName(standalone, "CSV").getNullText());

        List<CsvFormatSpec> merged = DataExtractorRegistry.mergeCsvFormats(
            ExtractorConfigMode.MERGED, List.of(dgCsv), List.of(mxCsv)
        );
        Assert.assertEquals("MX_NULL", findByName(merged, "CSV").getNullText());
    }

    @Test
    public void testMergeCsvFormatsDedupesDataGripLocalizedBuiltIns() {
        CsvFormatSpec dgCsv = CsvFormatSpec.defaultCsv();
        dgCsv.setId("Comma-separated (CSV)_id");
        dgCsv.setName("CSV");
        CsvFormatSpec dgTsv = CsvFormatSpec.defaultTsv();
        dgTsv.setId("Tab-separated (TSV)_id");
        dgTsv.setName("TSV");
        CsvFormatSpec dgPipe = CsvFormatSpec.defaultPipe();
        dgPipe.setId("Pipe-separated_id");
        dgPipe.setName("\u7ba1\u9053\u5206\u9694");
        CsvFormatSpec dgSemi = CsvFormatSpec.defaultSemicolon();
        dgSemi.setId("Semicolon-separated_id");
        dgSemi.setName("\u4ee5\u5206\u53f7\u5206\u9694");

        List<CsvFormatSpec> merged = DataExtractorRegistry.mergeCsvFormats(
            ExtractorConfigMode.MERGED,
            List.of(dgCsv, dgTsv, dgPipe, dgSemi),
            CsvFormatSpec.builtInDefaults()
        );
        Assert.assertEquals(4, merged.size());
        Assert.assertEquals(CsvFormatSpec.ID_PIPE, DataExtractorRegistry.canonicalCsvId(dgPipe));

        CsvFormatSpec custom = CsvFormatSpec.defaultPipe();
        custom.setId("my_pipe_export");
        custom.setName("My pipe export");
        Assert.assertNull(DataExtractorRegistry.canonicalCsvId(custom));
    }

    @Test
    public void testMergeScriptDescriptorsDisambiguatesAndOverrides() {
        GroovyRuntimeLocator.GroovyRuntimeInfo groovyOk = new GroovyRuntimeLocator.GroovyRuntimeInfo(
            GroovyRuntimeLocator.RuntimeSource.IDE_BUNDLED, null, List.of(), null, "3.0.21", true, "ok"
        );
        GroovyRuntimeLocator.JsRuntimeInfo jsMissing = new GroovyRuntimeLocator.JsRuntimeInfo(false, null, "missing");

        List<Path> dg = List.of(
            Path.of("/dg/HTML-Groovy.html.groovy"),
            Path.of("/dg/HTML-JavaScript.html.js"),
            Path.of("/dg/JSON-Groovy.json.groovy")
        );
        List<Path> mx = List.of(
            Path.of("/mx/JSON-Groovy.json.groovy"),
            Path.of("/mx/Custom-Copy.groovy")
        );

        List<ExtractorDescriptor> merged = DataExtractorRegistry.mergeScriptDescriptors(
            ExtractorConfigMode.MERGED, dg, mx, groovyOk, jsMissing
        );
        Assert.assertEquals(4, merged.size());

        ExtractorDescriptor htmlGroovy = findByDisplay(merged, "HTML (groovy)");
        Assert.assertTrue(htmlGroovy.available());
        Assert.assertEquals(ExtractorDescriptor.Source.DATAGRIP, htmlGroovy.source());

        ExtractorDescriptor htmlJs = findByDisplay(merged, "HTML (js)");
        Assert.assertFalse(htmlJs.available());
        Assert.assertEquals(ExtractorDescriptor.Source.DATAGRIP, htmlJs.source());

        ExtractorDescriptor json = findByDisplay(merged, "JSON");
        Assert.assertEquals(ExtractorDescriptor.Source.MYBATISX, json.source());
        Assert.assertEquals(Path.of("/mx/JSON-Groovy.json.groovy"), json.scriptPath());

        ExtractorDescriptor custom = findByDisplay(merged, "Custom-Copy");
        Assert.assertEquals(ExtractorDescriptor.Source.MYBATISX, custom.source());
    }

    @Test
    public void testDataGripCsvFormatsXmlRoundTrip() throws Exception {
        Path tmpDir = Files.createTempDirectory("mybatisx-csv-test-");
        Path xml = tmpDir.resolve("csv-formats.xml");
        try {
            CsvFormatSpec custom = new CsvFormatSpec(
                "my_custom", "My Custom", "\t", "\r\n", "N/A",
                CsvFormatSpec.QuotationPolicy.ALWAYS, "'", CsvFormatSpec.EscapeMethod.BACKSLASH,
                true, false
            );
            custom.setRowPrefix("(");
            custom.setRowSuffix(")");
            custom.setColumnPrefix("[");
            custom.setColumnSuffix("]");

            DataGripExtractorPaths.writeDataGripCsvFormats(xml, List.of(custom));
            List<CsvFormatSpec> loaded = DataGripExtractorPaths.readDataGripCsvFormats(xml);

            Assert.assertEquals(1, loaded.size());
            CsvFormatSpec got = loaded.get(0);
            Assert.assertEquals("my_custom", got.getId());
            Assert.assertEquals("My Custom", got.getName());
            Assert.assertEquals("\t", got.getValueSeparator());
            Assert.assertEquals("\r\n", got.getRecordSeparator());
            Assert.assertEquals("N/A", got.getNullText());
            Assert.assertEquals(CsvFormatSpec.QuotationPolicy.ALWAYS, got.resolveQuotationPolicy());
            Assert.assertEquals("'", got.getQuoteChar());
            Assert.assertEquals(CsvFormatSpec.EscapeMethod.BACKSLASH, got.resolveEscapeMethod());
            Assert.assertTrue(got.isTrimWhitespace());
            Assert.assertFalse(got.isFirstRowIsHeader());
            Assert.assertEquals("(", got.getRowPrefix());
            Assert.assertEquals(")", got.getRowSuffix());
            Assert.assertEquals("[", got.getColumnPrefix());
            Assert.assertEquals("]", got.getColumnSuffix());
        } finally {
            Files.deleteIfExists(xml);
            Files.deleteIfExists(tmpDir);
        }
    }

    @Test
    public void testOfficialDataGripNestedQuotesAndFallbackCompat() throws Exception {
        Path tmpDir = Files.createTempDirectory("mybatisx-dg-csv-compat-");
        Path missingCsvXml = tmpDir.resolve("csv-formats.xml");
        Path legacyDbSettingsXml = tmpDir.resolve("databaseSettings.xml");
        try {
            String legacyXml = """
                <application>
                  <component name="DatabaseSettings">
                    <csv-formats>
                      <csv-format name="Comma-Separated Values (CSV)">
                        <data>
                          <record-format prefix="" suffix="" nullText="NULL" quotationPolicy="as needed" valueSeparator="," recordSeparator="&#10;">
                            <quotation>
                              <quotes left="&quot;" right="&quot;" leftEscaped="&quot;&quot;" rightEscaped="&quot;&quot;" />
                            </quotation>
                          </record-format>
                        </data>
                        <header>
                          <record-format valueSeparator="," recordSeparator="&#10;" />
                        </header>
                      </csv-format>
                    </csv-formats>
                  </component>
                </application>
                """;
            Files.writeString(legacyDbSettingsXml, legacyXml, StandardCharsets.UTF_8);

            List<CsvFormatSpec> loaded = DataGripExtractorPaths.readDataGripCsvFormatsWithFallback(
                missingCsvXml, legacyDbSettingsXml
            );
            Assert.assertEquals(1, loaded.size());
            CsvFormatSpec csv = loaded.get(0);
            Assert.assertEquals(CsvFormatSpec.ID_CSV, csv.getId());
            Assert.assertEquals("NULL", csv.getNullText());
            Assert.assertEquals("\"", csv.getQuoteChar());
            Assert.assertTrue(csv.isFirstRowIsHeader());

            // Merging DataGrip's "Comma-Separated Values (CSV)" with builtInDefaults must not duplicate CSV
            List<CsvFormatSpec> merged = DataExtractorRegistry.mergeCsvFormats(
                ExtractorConfigMode.SHARED_DATAGRIP, loaded, List.of()
            );
            Assert.assertEquals(4, merged.size());
            Assert.assertEquals("NULL", merged.stream()
                .filter(f -> CsvFormatSpec.ID_CSV.equals(f.getId()))
                .findFirst().orElseThrow().getNullText());

            // ensureMybatisXCsvFormatsFile seeds defaults once and never overwrites user edits
            Path mybatisCsv = tmpDir.resolve("mybatis-csv-formats.xml");
            DataGripExtractorPaths.ensureMybatisXCsvFormatsFile(mybatisCsv, null);
            Assert.assertTrue(Files.isRegularFile(mybatisCsv));
            Assert.assertEquals(4, DataGripExtractorPaths.readDataGripCsvFormats(mybatisCsv).size());
        } finally {
            deleteRecursively(tmpDir);
        }
    }

    @Test
    public void testBundledDefaultScriptsMaterializePreserveEditsAndRestore() throws Exception {
        Path tmpDir = Files.createTempDirectory("mybatisx-defaults-test-");
        try {
            int created = BundledExtractorCatalog.materializeMissingDefaults(tmpDir);
            Assert.assertEquals(BundledExtractorCatalog.listEntries().size(), created);

            Path insertFile = tmpDir.resolve("SQL-Insert-Statements.sql.groovy");
            Assert.assertTrue(Files.isRegularFile(insertFile));
            Assert.assertTrue(BundledExtractorCatalog.isUnmodifiedBundledScript(insertFile));

            // User modifies a materialized default script
            Files.writeString(insertFile, "OUT.append('custom')", StandardCharsets.UTF_8);
            Assert.assertFalse(BundledExtractorCatalog.isUnmodifiedBundledScript(insertFile));

            // Re-running materialize must not overwrite user modifications
            Assert.assertEquals(0, BundledExtractorCatalog.materializeMissingDefaults(tmpDir));
            Assert.assertEquals("OUT.append('custom')", Files.readString(insertFile, StandardCharsets.UTF_8));

            // Explicit restore resets back to bundled default
            BundledExtractorCatalog.restoreDefaultScript(tmpDir, "SQL-Insert-Statements.sql.groovy");
            Assert.assertTrue(BundledExtractorCatalog.isUnmodifiedBundledScript(insertFile));

            // Retired scripts (SQL IN / Where Clause) are removed and legacy SQL Delete is upgraded by migration
            Path retiredIn = tmpDir.resolve("SQL-IN.sql.groovy");
            Path retiredWhere = tmpDir.resolve("Where-Clause.sql.groovy");
            Path deleteFile = tmpDir.resolve("SQL-Delete-Statements.sql.groovy");
            Files.writeString(retiredIn, "/* MybatisX / DataGrip compatible Groovy extractor: SQL IN */", StandardCharsets.UTF_8);
            Files.writeString(retiredWhere, "/* MybatisX / DataGrip compatible Groovy extractor: Where Clause */", StandardCharsets.UTF_8);
            Files.writeString(deleteFile, "def resolveDeleteKeyCols(List allCols, List selectedCols, List tableKeys) { return selectedCols }", StandardCharsets.UTF_8);

            Assert.assertEquals(3, BundledExtractorCatalog.migrateBundledScripts(tmpDir));
            Assert.assertFalse(Files.exists(retiredIn));
            Assert.assertFalse(Files.exists(retiredWhere));
            Assert.assertTrue(BundledExtractorCatalog.isUnmodifiedBundledScript(deleteFile));
        } finally {
            deleteRecursively(tmpDir);
        }
    }

    @Test
    public void testSharedDataGripDeduplicatesAndFallsBackOnlyToBundledDefaults() {
        GroovyRuntimeLocator.GroovyRuntimeInfo groovyOk = new GroovyRuntimeLocator.GroovyRuntimeInfo(
            GroovyRuntimeLocator.RuntimeSource.IDE_BUNDLED, null, List.of(), null, "3.0.21", true, "ok"
        );
        GroovyRuntimeLocator.JsRuntimeInfo jsMissing = new GroovyRuntimeLocator.JsRuntimeInfo(false, null, "missing");

        List<Path> dg = List.of(
            Path.of("/dg/JSON-Groovy.json.groovy"),
            Path.of("/dg/DG-Custom.txt.groovy")
        );
        List<Path> mx = List.of(
            Path.of("/mx/JSON-Groovy.json.groovy"),
            Path.of("/mx/SQL-Update-Statements.sql.groovy"),
            Path.of("/mx/SQL-Delete-Statements.sql.groovy"),
            Path.of("/mx/MX-Standalone-Only.txt.groovy")
        );

        List<ExtractorDescriptor> shared = DataExtractorRegistry.mergeScriptDescriptors(
            ExtractorConfigMode.SHARED_DATAGRIP, dg, mx, groovyOk, jsMissing
        );
        Assert.assertEquals(4, shared.size());

        ExtractorDescriptor json = shared.stream()
            .filter(d -> d.scriptPath() != null && d.scriptPath().getFileName().toString().equals("JSON-Groovy.json.groovy"))
            .findFirst().orElseThrow();
        Assert.assertEquals(ExtractorDescriptor.Source.DATAGRIP, json.source());

        long keySelectableCount = shared.stream()
            .filter(ExtractorDescriptor::supportsUpdateKeySelection)
            .count();
        Assert.assertEquals(2L, keySelectableCount);

        Assert.assertTrue(shared.stream().anyMatch(d -> "DG-Custom".equals(d.displayName())));
        Assert.assertFalse(shared.stream().anyMatch(d -> "MX-Standalone-Only".equals(d.displayName())));
    }

    @Test
    public void testControlCharEscapingRoundTrip() {
        String raw = "\t\r\n\\";
        String escaped = CsvFormatSpec.escapeControlChars(raw);
        Assert.assertEquals("\\t\\r\\n\\\\", escaped);
        Assert.assertEquals(raw, CsvFormatSpec.unescapeControlChars(escaped));
    }

    private static void deleteRecursively(Path dir) throws IOException {
        if (!Files.exists(dir)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                }
            });
        }
    }

    private static CsvFormatSpec findByName(List<CsvFormatSpec> list, String name) {
        return list.stream().filter(f -> f.getName().equalsIgnoreCase(name)).findFirst().orElseThrow();
    }

    private static ExtractorDescriptor findByDisplay(List<ExtractorDescriptor> list, String display) {
        return list.stream().filter(d -> d.displayName().equals(display)).findFirst().orElseThrow();
    }
}
