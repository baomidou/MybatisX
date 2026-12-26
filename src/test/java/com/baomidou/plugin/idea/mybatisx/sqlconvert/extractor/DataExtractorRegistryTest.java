package com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor;

import org.junit.Assert;
import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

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
        } finally {
            Files.deleteIfExists(xml);
            Files.deleteIfExists(tmpDir);
        }
    }

    @Test
    public void testControlCharEscapingRoundTrip() {
        String raw = "\t\r\n\\";
        String escaped = CsvFormatSpec.escapeControlChars(raw);
        Assert.assertEquals("\\t\\r\\n\\\\", escaped);
        Assert.assertEquals(raw, CsvFormatSpec.unescapeControlChars(escaped));
    }

    private static CsvFormatSpec findByName(List<CsvFormatSpec> list, String name) {
        return list.stream().filter(f -> f.getName().equalsIgnoreCase(name)).findFirst().orElseThrow();
    }

    private static ExtractorDescriptor findByDisplay(List<ExtractorDescriptor> list, String display) {
        return list.stream().filter(d -> d.displayName().equals(display)).findFirst().orElseThrow();
    }
}
