package com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor;

import com.intellij.ide.plugins.IdeaPluginDescriptor;
import com.intellij.ide.plugins.PluginManagerCore;
import com.intellij.openapi.application.PathManager;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.extensions.PluginId;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Resolves DataGrip and MybatisX extractor directories, detects whether the optional
 * {@code com.intellij.database} plugin is active, and reads/writes DataGrip's standard
 * {@code csv-formats.xml} / {@code databaseSettings.xml} safely without compile-time
 * dependency on internal Database plugin classes.
 */
public final class DataGripExtractorPaths {

    private static final Logger LOG = Logger.getInstance(DataGripExtractorPaths.class);
    private static final String DATABASE_PLUGIN_ID = "com.intellij.database";

    private DataGripExtractorPaths() {
    }

    /**
     * Returns {@code true} when IntelliJ's Database Tools / DataGrip plugin is loaded and enabled.
     */
    public static boolean isDatabasePluginAvailable() {
        try {
            IdeaPluginDescriptor descriptor = PluginManagerCore.getPlugin(PluginId.getId(DATABASE_PLUGIN_ID));
            return descriptor != null && descriptor.isEnabled();
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static @NotNull Path getIdeConfigDir() {
        try {
            return PathManager.getConfigDir();
        } catch (Throwable ignored) {
            return Path.of(System.getProperty("user.home", "."), ".mybatisx");
        }
    }

    /**
     * Standard JetBrains DataGrip extractor scripts directory:
     * {@code <IDE config>/extensions/com.intellij.database/data/extractors}.
     */
    public static @NotNull Path getDataGripScriptDir() {
        return getIdeConfigDir()
            .resolve("extensions")
            .resolve(DATABASE_PLUGIN_ID)
            .resolve("data")
            .resolve("extractors");
    }

    /**
     * Default MybatisX standalone extractor scripts directory:
     * {@code <IDE config>/extensions/mybatisx/data/extractors}.
     */
    public static @NotNull Path getDefaultMybatisXScriptDir() {
        return getIdeConfigDir()
            .resolve("extensions")
            .resolve("mybatisx")
            .resolve("data")
            .resolve("extractors");
    }

    public static @NotNull Path getMybatisXScriptDir(@Nullable String customDir) {
        if (customDir != null && !customDir.isBlank()) {
            return Path.of(customDir.trim());
        }
        return getDefaultMybatisXScriptDir();
    }

    /**
     * Concrete {@code csv-formats.xml} path used by MybatisX standalone / merged modes.
     * Lives inside the MybatisX extractors directory so all default CSV and script formats
     * are visible and editable together in a single directory (unless pointed directly at
     * DataGrip's own extractors directory, in which case DataGrip's {@code options/csv-formats.xml} is reused).
     */
    public static @NotNull Path getMybatisXCsvFormatsXml(@Nullable String customScriptDir) {
        Path scriptDir = getMybatisXScriptDir(customScriptDir);
        try {
            if (scriptDir.toAbsolutePath().normalize().equals(getDataGripScriptDir().toAbsolutePath().normalize())) {
                return getDataGripCsvFormatsXml();
            }
        } catch (Exception ignored) {
        }
        return scriptDir.resolve("csv-formats.xml");
    }

    /**
     * Ensures MybatisX's {@code csv-formats.xml} exists on disk without overwriting an existing file.
     * Migrates any legacy {@code legacyFormats} from {@code mybatisx.xml} if present, otherwise seeds
     * the four built-in defaults (CSV, TSV, Pipe-separated, Semicolon-separated).
     */
    public static void ensureMybatisXCsvFormatsFile(@NotNull Path xmlFile,
                                                    @Nullable List<CsvFormatSpec> legacyFormats) {
        if (Files.exists(xmlFile)) {
            return;
        }
        List<CsvFormatSpec> seed = (legacyFormats != null && !legacyFormats.isEmpty())
            ? legacyFormats
            : CsvFormatSpec.builtInDefaults();
        try {
            writeDataGripCsvFormats(xmlFile, seed);
        } catch (IOException ex) {
            LOG.warn("Failed to materialize MybatisX csv-formats.xml: " + xmlFile, ex);
        }
    }

    public static @NotNull Path getDataGripCsvFormatsXml() {
        return getIdeConfigDir().resolve("options").resolve("csv-formats.xml");
    }

    public static @NotNull Path getDataGripDatabaseSettingsXml() {
        return getIdeConfigDir().resolve("options").resolve("databaseSettings.xml");
    }

    /**
     * Reads CSV format definitions from {@code csvFormatsXml}, falling back to legacy
     * {@code databaseSettings.xml} if {@code csvFormatsXml} is missing or contains no formats.
     */
    public static @NotNull List<CsvFormatSpec> readDataGripCsvFormatsWithFallback(@NotNull Path csvFormatsXml,
                                                                                  @NotNull Path databaseSettingsXml) {
        List<CsvFormatSpec> primary = readDataGripCsvFormats(csvFormatsXml);
        if (!primary.isEmpty()) {
            return primary;
        }
        return readDataGripCsvFormats(databaseSettingsXml);
    }

    /**
     * Reads CSV format definitions from DataGrip's {@code csv-formats.xml} (or legacy {@code databaseSettings.xml})
     * if present. Returns an empty list if the file does not exist or cannot be parsed.
     */
    public static @NotNull List<CsvFormatSpec> readDataGripCsvFormats(@NotNull Path xmlFile) {
        if (!Files.isRegularFile(xmlFile)) {
            return List.of();
        }
        List<CsvFormatSpec> results = new ArrayList<>();
        try {
            Document doc = newSecureDocumentBuilder().parse(xmlFile.toFile());
            NodeList formatNodes = doc.getElementsByTagName("csv-format");
            for (int i = 0; i < formatNodes.getLength(); i++) {
                Node node = formatNodes.item(i);
                if (node instanceof Element el) {
                    CsvFormatSpec spec = parseCsvFormatElement(el);
                    if (spec != null) {
                        results.add(spec);
                    }
                }
            }
        } catch (Exception ex) {
            LOG.debug("Failed to parse DataGrip csv-formats.xml: " + xmlFile, ex);
        }
        return results;
    }

    /**
     * Writes CSV formats back into DataGrip's {@code csv-formats.xml} format, preserving existing
     * container structure ({@code <csv-formats>} or {@code <formats>}) where possible.
     */
    public static void writeDataGripCsvFormats(@NotNull Path xmlFile, @NotNull List<CsvFormatSpec> formats) throws IOException {
        try {
            Path parent = xmlFile.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            DocumentBuilder builder = newSecureDocumentBuilder();
            Document doc;
            Element formatsRoot;
            if (Files.isRegularFile(xmlFile)) {
                doc = builder.parse(xmlFile.toFile());
                Element component = findOrCreateComponent(doc, "CsvFormatsSettings");
                formatsRoot = findFirstChildElement(component, "csv-formats");
                if (formatsRoot == null) {
                    formatsRoot = findFirstChildElement(component, "formats");
                }
                if (formatsRoot == null) {
                    formatsRoot = doc.createElement("csv-formats");
                    component.appendChild(formatsRoot);
                }
                while (formatsRoot.getFirstChild() != null) {
                    formatsRoot.removeChild(formatsRoot.getFirstChild());
                }
            } else {
                doc = builder.newDocument();
                Element app = doc.createElement("application");
                doc.appendChild(app);
                Element component = doc.createElement("component");
                component.setAttribute("name", "CsvFormatsSettings");
                app.appendChild(component);
                formatsRoot = doc.createElement("csv-formats");
                component.appendChild(formatsRoot);
            }

            for (CsvFormatSpec spec : formats) {
                formatsRoot.appendChild(buildCsvFormatElement(doc, spec));
            }
            saveDocument(doc, xmlFile);
        } catch (IOException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IOException("Failed to write DataGrip csv-formats.xml: " + ex.getMessage(), ex);
        }
    }

    /**
     * Reads DataGrip's last selected extractor name from {@code databaseSettings.xml} if available.
     */
    public static @Nullable String readDataGripActiveExtractorName(@NotNull Path xmlFile) {
        if (!Files.isRegularFile(xmlFile)) {
            return null;
        }
        try {
            Document doc = newSecureDocumentBuilder().parse(xmlFile.toFile());
            NodeList options = doc.getElementsByTagName("option");
            for (int i = 0; i < options.getLength(); i++) {
                Node node = options.item(i);
                if (node instanceof Element el) {
                    String name = el.getAttribute("name");
                    if ("default-extractor".equals(name) || "extractor".equals(name) || "data-extractor".equals(name)) {
                        String val = el.getAttribute("value");
                        if (val != null && !val.isBlank()) {
                            return val.trim();
                        }
                    }
                }
            }
        } catch (Exception ex) {
            LOG.debug("Failed to read active extractor from DataGrip databaseSettings.xml: " + xmlFile, ex);
        }
        return null;
    }

    static @Nullable CsvFormatSpec parseCsvFormatElement(@NotNull Element el) {
        String name = el.getAttribute("name");
        String id = el.getAttribute("id");
        if ((name == null || name.isBlank()) && (id == null || id.isBlank())) {
            return null;
        }
        CsvFormatSpec spec = new CsvFormatSpec();
        spec.setId(id != null && !id.isBlank() ? id : normalizeFormatId(name));
        spec.setName(name != null && !name.isBlank() ? name : id);

        Element dataEl = findFirstChildElement(el, "data");
        boolean hasHeader = findFirstChildElement(el, "header") != null
            || findFirstChildElement(el, "header-format") != null;
        if (dataEl != null) {
            Element recordEl = findFirstChildElement(dataEl, "record-format");
            if (recordEl != null) {
                if (recordEl.hasAttribute("valueSeparator")) {
                    spec.setValueSeparator(unescapeXmlAttr(recordEl.getAttribute("valueSeparator")));
                }
                if (recordEl.hasAttribute("recordSeparator")) {
                    spec.setRecordSeparator(unescapeXmlAttr(recordEl.getAttribute("recordSeparator")));
                }
                if (recordEl.hasAttribute("nullText")) {
                    spec.setNullText(recordEl.getAttribute("nullText"));
                }
                if (recordEl.hasAttribute("prefix")) {
                    spec.setRowPrefix(unescapeXmlAttr(recordEl.getAttribute("prefix")));
                }
                if (recordEl.hasAttribute("suffix")) {
                    spec.setRowSuffix(unescapeXmlAttr(recordEl.getAttribute("suffix")));
                }
                if (recordEl.hasAttribute("columnPrefix")) {
                    spec.setColumnPrefix(unescapeXmlAttr(recordEl.getAttribute("columnPrefix")));
                }
                if (recordEl.hasAttribute("columnSuffix")) {
                    spec.setColumnSuffix(unescapeXmlAttr(recordEl.getAttribute("columnSuffix")));
                }
                if (recordEl.hasAttribute("trimWhitespace")) {
                    spec.setTrimWhitespace(Boolean.parseBoolean(recordEl.getAttribute("trimWhitespace")));
                }
                if (recordEl.hasAttribute("quotationPolicy")) {
                    spec.setQuotationPolicyEnum(parseQuotationPolicy(recordEl.getAttribute("quotationPolicy")));
                }
                Element quoteEl = findFirstChildElement(recordEl, "quotation");
                if (quoteEl != null) {
                    // Official JetBrains DataGrip nests <quotes left="..." right="..." leftEscaped="..."/>
                    // inside <quotation>; also support direct attributes on <quotation> for backward compatibility.
                    Element quotesChild = findFirstChildElement(quoteEl, "quotes");
                    Element quoteSource = quotesChild != null ? quotesChild : quoteEl;
                    if (quoteSource.hasAttribute("left")) {
                        spec.setQuoteChar(quoteSource.getAttribute("left"));
                    }
                    if (quoteSource.hasAttribute("leftEscaped") && quoteSource.getAttribute("leftEscaped").startsWith("\\")) {
                        spec.setEscapeMethodEnum(CsvFormatSpec.EscapeMethod.BACKSLASH);
                    }
                }
            }
            if (findFirstChildElement(dataEl, "header") != null || findFirstChildElement(dataEl, "header-format") != null) {
                hasHeader = true;
            }
            spec.setFirstRowIsHeader(hasHeader);
        }
        return spec;
    }

    private static @NotNull Element buildCsvFormatElement(@NotNull Document doc, @NotNull CsvFormatSpec spec) {
        Element el = doc.createElement("csv-format");
        el.setAttribute("name", spec.getName());
        String id = spec.getId().isBlank() ? UUID.randomUUID().toString() : spec.getId();
        el.setAttribute("id", id);

        Element dataEl = doc.createElement("data");
        Element recordEl = buildRecordFormatElement(doc, spec);
        dataEl.appendChild(recordEl);
        el.appendChild(dataEl);

        if (spec.isFirstRowIsHeader()) {
            Element headerEl = doc.createElement("header");
            headerEl.appendChild(buildRecordFormatElement(doc, spec));
            el.appendChild(headerEl);
        }
        return el;
    }

    private static @NotNull Element buildRecordFormatElement(@NotNull Document doc, @NotNull CsvFormatSpec spec) {
        Element recordEl = doc.createElement("record-format");
        recordEl.setAttribute("valueSeparator", spec.getValueSeparator());
        recordEl.setAttribute("recordSeparator", spec.getRecordSeparator());
        recordEl.setAttribute("nullText", spec.getNullText());
        recordEl.setAttribute("prefix", spec.getRowPrefix());
        recordEl.setAttribute("suffix", spec.getRowSuffix());
        if (!spec.getColumnPrefix().isEmpty()) {
            recordEl.setAttribute("columnPrefix", spec.getColumnPrefix());
        }
        if (!spec.getColumnSuffix().isEmpty()) {
            recordEl.setAttribute("columnSuffix", spec.getColumnSuffix());
        }
        recordEl.setAttribute("trimWhitespace", String.valueOf(spec.isTrimWhitespace()));
        recordEl.setAttribute("quotationPolicy", toDataGripQuotationPolicy(spec.resolveQuotationPolicy()));

        Element quotationEl = doc.createElement("quotation");
        Element quotesEl = doc.createElement("quotes");
        String q = spec.getQuoteChar();
        String escaped = spec.resolveEscapeMethod() == CsvFormatSpec.EscapeMethod.BACKSLASH ? "\\" + q : q + q;
        quotesEl.setAttribute("left", q);
        quotesEl.setAttribute("right", q);
        quotesEl.setAttribute("leftEscaped", escaped);
        quotesEl.setAttribute("rightEscaped", escaped);
        quotationEl.appendChild(quotesEl);
        recordEl.appendChild(quotationEl);
        return recordEl;
    }

    private static @NotNull CsvFormatSpec.QuotationPolicy parseQuotationPolicy(@NotNull String raw) {
        String lower = raw.trim().toLowerCase(Locale.ROOT);
        if (lower.contains("always")) {
            return CsvFormatSpec.QuotationPolicy.ALWAYS;
        }
        if (lower.contains("never")) {
            return CsvFormatSpec.QuotationPolicy.NEVER;
        }
        return CsvFormatSpec.QuotationPolicy.AS_NEEDED;
    }

    private static @NotNull String toDataGripQuotationPolicy(@NotNull CsvFormatSpec.QuotationPolicy policy) {
        return switch (policy) {
            case ALWAYS -> "always";
            case NEVER -> "never";
            case AS_NEEDED -> "as needed";
        };
    }

    private static @NotNull String normalizeFormatId(@NotNull String name) {
        String lower = name.trim().toLowerCase(Locale.ROOT);
        if (lower.equals("csv") || lower.contains("(csv)") || lower.startsWith("comma")) return CsvFormatSpec.ID_CSV;
        if (lower.equals("tsv") || lower.contains("(tsv)") || lower.startsWith("tab")) return CsvFormatSpec.ID_TSV;
        if (lower.contains("pipe")) return CsvFormatSpec.ID_PIPE;
        if (lower.contains("semicolon")) return CsvFormatSpec.ID_SEMICOLON;
        return lower.replaceAll("[^a-z0-9]+", "_");
    }

    private static @NotNull String unescapeXmlAttr(@NotNull String attr) {
        return attr.replace("&#x9;", "\t")
            .replace("&#9;", "\t")
            .replace("&#10;", "\n")
            .replace("&#13;", "\r");
    }

    private static @NotNull Element findOrCreateComponent(@NotNull Document doc, @NotNull String componentName) {
        Element root = doc.getDocumentElement();
        if (root == null) {
            root = doc.createElement("application");
            doc.appendChild(root);
        }
        NodeList components = root.getElementsByTagName("component");
        for (int i = 0; i < components.getLength(); i++) {
            if (components.item(i) instanceof Element el && componentName.equals(el.getAttribute("name"))) {
                return el;
            }
        }
        Element created = doc.createElement("component");
        created.setAttribute("name", componentName);
        root.appendChild(created);
        return created;
    }

    private static @Nullable Element findFirstChildElement(@NotNull Element parent, @NotNull String tagName) {
        NodeList children = parent.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child instanceof Element el && tagName.equals(el.getTagName())) {
                return el;
            }
        }
        return null;
    }

    private static @NotNull DocumentBuilder newSecureDocumentBuilder() throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        try {
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        } catch (Exception ignored) {
        }
        factory.setExpandEntityReferences(false);
        return factory.newDocumentBuilder();
    }

    private static void saveDocument(@NotNull Document doc, @NotNull Path target) throws Exception {
        TransformerFactory tf = TransformerFactory.newInstance();
        Transformer transformer = tf.newTransformer();
        transformer.setOutputProperty(OutputKeys.INDENT, "yes");
        transformer.setOutputProperty(OutputKeys.ENCODING, StandardCharsets.UTF_8.name());
        transformer.setOutputProperty("{http://xml.apache.org/xslt}indent-amount", "2");
        try (var out = Files.newBufferedWriter(target, StandardCharsets.UTF_8)) {
            transformer.transform(new DOMSource(doc), new StreamResult(out));
        }
    }
}
