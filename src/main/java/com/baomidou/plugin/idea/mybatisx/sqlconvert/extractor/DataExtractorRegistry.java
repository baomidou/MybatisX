package com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.setting.DataExtractorSettingsState;
import com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings;
import com.intellij.ide.actions.RevealFileAction;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.diagnostic.Logger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.awt.Desktop;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Resolves available built-in, CSV, and scripted (Groovy/JS) data extractors according to the
 * configured {@link ExtractorConfigMode}:
 * <ul>
 *   <li>{@link ExtractorConfigMode#SHARED_DATAGRIP}: reads DataGrip CSV formats and scripts directly;
 *       never initializes MybatisX's own extractor state.</li>
 *   <li>{@link ExtractorConfigMode#MYBATISX_STANDALONE}: uses MybatisX settings and script directory exclusively.</li>
 *   <li>{@link ExtractorConfigMode#MERGED}: merges scripts by name (MybatisX overrides DataGrip) and
 *       merges CSV formats / active extractor (MybatisX preferred, DataGrip fallback).</li>
 * </ul>
 */
public final class DataExtractorRegistry {

    private static final Logger LOG = Logger.getInstance(DataExtractorRegistry.class);
    private static final String KEY_SHARED_ACTIVE_EXTRACTOR = "mybatisx.sqlConvert.sharedActiveExtractorId";
    private static final String KEY_SHARED_UPDATE_KEY = "mybatisx.sqlConvert.sharedUpdateKeyToken";
    private static final String KEY_SHARED_SKIP_COMPUTED = "mybatisx.sqlConvert.sharedSkipComputed";
    private static final String KEY_SHARED_SKIP_GENERATED = "mybatisx.sqlConvert.sharedSkipGenerated";
    private static final String[] SECONDARY_SCRIPT_EXTS = {
        ".html", ".csv", ".tsv", ".json", ".md", ".sql", ".xml", ".txt", ".py"
    };

    private DataExtractorRegistry() {
    }

    public static @NotNull ExtractorConfigMode getEffectiveMode() {
        boolean hasDb = DataGripExtractorPaths.isDatabasePluginAvailable();
        DataExtractorSettingsState state = MybatisXSettings.getInstance().getDataExtractor();
        if (state == null) {
            return hasDb ? ExtractorConfigMode.SHARED_DATAGRIP : ExtractorConfigMode.MYBATISX_STANDALONE;
        }
        return state.resolveConfigMode(hasDb);
    }

    public static @Nullable String getConfiguredGroovyPath() {
        DataExtractorSettingsState state = MybatisXSettings.getInstance().getDataExtractor();
        return state != null ? state.getGroovyRuntimePath() : null;
    }

    public static @NotNull Path getMybatisXScriptDir() {
        DataExtractorSettingsState state = MybatisXSettings.getInstance().getDataExtractor();
        return DataGripExtractorPaths.getMybatisXScriptDir(state != null ? state.getCustomScriptDir() : null);
    }

    public static @NotNull Path getDataGripScriptDir() {
        return DataGripExtractorPaths.getDataGripScriptDir();
    }

    public static boolean isSkipComputedColumns() {
        ExtractorConfigMode mode = getEffectiveMode();
        if (mode == ExtractorConfigMode.SHARED_DATAGRIP) {
            return PropertiesComponent.getInstance().getBoolean(KEY_SHARED_SKIP_COMPUTED, false);
        }
        DataExtractorSettingsState state = MybatisXSettings.getInstance().getDataExtractor();
        return state != null && state.isSkipComputedColumnsEnabled();
    }

    public static void setSkipComputedColumns(boolean skip) {
        ExtractorConfigMode mode = getEffectiveMode();
        if (mode == ExtractorConfigMode.SHARED_DATAGRIP) {
            PropertiesComponent.getInstance().setValue(KEY_SHARED_SKIP_COMPUTED, skip, false);
            return;
        }
        MybatisXSettings.getInstance().getOrCreateDataExtractor().setSkipComputedColumns(skip);
    }

    public static boolean isSkipGeneratedColumns() {
        ExtractorConfigMode mode = getEffectiveMode();
        if (mode == ExtractorConfigMode.SHARED_DATAGRIP) {
            return PropertiesComponent.getInstance().getBoolean(KEY_SHARED_SKIP_GENERATED, false);
        }
        DataExtractorSettingsState state = MybatisXSettings.getInstance().getDataExtractor();
        return state != null && state.isSkipGeneratedColumnsEnabled();
    }

    public static void setSkipGeneratedColumns(boolean skip) {
        ExtractorConfigMode mode = getEffectiveMode();
        if (mode == ExtractorConfigMode.SHARED_DATAGRIP) {
            PropertiesComponent.getInstance().setValue(KEY_SHARED_SKIP_GENERATED, skip, false);
            return;
        }
        MybatisXSettings.getInstance().getOrCreateDataExtractor().setSkipGeneratedColumns(skip);
    }

    public static @NotNull String getUpdateKeyToken() {
        ExtractorConfigMode mode = getEffectiveMode();
        String raw;
        if (mode == ExtractorConfigMode.SHARED_DATAGRIP) {
            raw = PropertiesComponent.getInstance().getValue(KEY_SHARED_UPDATE_KEY);
        } else {
            DataExtractorSettingsState state = MybatisXSettings.getInstance().getDataExtractor();
            raw = state != null ? state.getUpdateKeyToken() : null;
        }
        return TableKeyInfo.isAutoToken(raw) ? TableKeyInfo.TOKEN_AUTO : raw.trim();
    }

    public static void setUpdateKeyToken(@Nullable String token) {
        String normalized = TableKeyInfo.isAutoToken(token) ? null : token.trim();
        ExtractorConfigMode mode = getEffectiveMode();
        if (mode == ExtractorConfigMode.SHARED_DATAGRIP) {
            if (normalized == null) {
                PropertiesComponent.getInstance().unsetValue(KEY_SHARED_UPDATE_KEY);
            } else {
                PropertiesComponent.getInstance().setValue(KEY_SHARED_UPDATE_KEY, normalized);
            }
            return;
        }
        MybatisXSettings.getInstance().getOrCreateDataExtractor().setUpdateKeyToken(normalized);
    }

    public static @NotNull List<ExtractorDescriptor> listBuiltInExtractors() {
        return List.of(
            builtIn(ExtractorDescriptor.ID_BUILTIN_SQL_IN, "sqlConvert.extractor.builtin.sqlIn", ExtractorDescriptor.Kind.BUILTIN_SQL_IN),
            builtIn(ExtractorDescriptor.ID_BUILTIN_SQL_INSERT, "sqlConvert.extractor.builtin.sqlInsert", ExtractorDescriptor.Kind.BUILTIN_SQL_INSERT),
            builtIn(ExtractorDescriptor.ID_BUILTIN_SQL_INSERT_MULTIROW, "sqlConvert.extractor.builtin.sqlInsertMultirow", ExtractorDescriptor.Kind.BUILTIN_SQL_INSERT_MULTIROW),
            builtIn(ExtractorDescriptor.ID_BUILTIN_SQL_UPDATE, "sqlConvert.extractor.builtin.sqlUpdate", ExtractorDescriptor.Kind.BUILTIN_SQL_UPDATE),
            builtIn(ExtractorDescriptor.ID_BUILTIN_WHERE_CLAUSE, "sqlConvert.extractor.builtin.whereClause", ExtractorDescriptor.Kind.BUILTIN_WHERE_CLAUSE),
            builtIn(ExtractorDescriptor.ID_BUILTIN_SQL_DELETE, "sqlConvert.extractor.builtin.sqlDelete", ExtractorDescriptor.Kind.BUILTIN_SQL_DELETE),
            builtIn(ExtractorDescriptor.ID_BUILTIN_JSON, "sqlConvert.extractor.builtin.json", ExtractorDescriptor.Kind.BUILTIN_JSON),
            builtIn(ExtractorDescriptor.ID_BUILTIN_JSON_LINES, "sqlConvert.extractor.builtin.jsonLines", ExtractorDescriptor.Kind.BUILTIN_JSON_LINES),
            builtIn(ExtractorDescriptor.ID_BUILTIN_MARKDOWN, "sqlConvert.extractor.builtin.markdown", ExtractorDescriptor.Kind.BUILTIN_MARKDOWN),
            builtIn(ExtractorDescriptor.ID_BUILTIN_HTML, "sqlConvert.extractor.builtin.html", ExtractorDescriptor.Kind.BUILTIN_HTML),
            builtIn(ExtractorDescriptor.ID_BUILTIN_XML, "sqlConvert.extractor.builtin.xml", ExtractorDescriptor.Kind.BUILTIN_XML),
            builtIn(ExtractorDescriptor.ID_BUILTIN_PRETTY, "sqlConvert.extractor.builtin.pretty", ExtractorDescriptor.Kind.BUILTIN_PRETTY),
            builtIn(ExtractorDescriptor.ID_BUILTIN_ONE_ROW, "sqlConvert.extractor.builtin.oneRow", ExtractorDescriptor.Kind.BUILTIN_ONE_ROW)
        );
    }

    private static @NotNull ExtractorDescriptor builtIn(@NotNull String id,
                                                        @NotNull String bundleKey,
                                                        @NotNull ExtractorDescriptor.Kind kind) {
        return new ExtractorDescriptor(
            id,
            MybatisXBundle.message(bundleKey),
            kind,
            ExtractorDescriptor.Source.BUILTIN,
            null, null, true, null
        );
    }

    public static @NotNull List<CsvFormatSpec> listCsvFormats() {
        ExtractorConfigMode mode = getEffectiveMode();
        List<CsvFormatSpec> dataGrip = (mode == ExtractorConfigMode.SHARED_DATAGRIP || mode == ExtractorConfigMode.MERGED)
            ? DataGripExtractorPaths.readDataGripCsvFormats(DataGripExtractorPaths.getDataGripCsvFormatsXml())
            : List.of();
        DataExtractorSettingsState state = MybatisXSettings.getInstance().getDataExtractor();
        List<CsvFormatSpec> mybatisX = (mode == ExtractorConfigMode.MYBATISX_STANDALONE || mode == ExtractorConfigMode.MERGED)
            && state != null && state.getCsvFormats() != null
            ? state.getCsvFormats()
            : List.of();
        return mergeCsvFormats(mode, dataGrip, mybatisX);
    }

    /**
     * Pure merge helper exposed for unit testing.
     */
    public static @NotNull List<CsvFormatSpec> mergeCsvFormats(@NotNull ExtractorConfigMode mode,
                                                               @NotNull List<CsvFormatSpec> dataGripFormats,
                                                               @NotNull List<CsvFormatSpec> mybatisXFormats) {
        Map<String, CsvFormatSpec> merged = new LinkedHashMap<>();
        for (CsvFormatSpec spec : CsvFormatSpec.builtInDefaults()) {
            merged.put(normalizeKey(spec.getName()), spec.copy());
        }
        if (mode == ExtractorConfigMode.SHARED_DATAGRIP || mode == ExtractorConfigMode.MERGED) {
            for (CsvFormatSpec spec : dataGripFormats) {
                merged.put(normalizeKey(spec.getName()), spec.copy());
            }
        }
        if (mode == ExtractorConfigMode.MYBATISX_STANDALONE || mode == ExtractorConfigMode.MERGED) {
            for (CsvFormatSpec spec : mybatisXFormats) {
                merged.put(normalizeKey(spec.getName()), spec.copy());
            }
        }
        return new ArrayList<>(merged.values());
    }

    public static void saveCsvFormats(@NotNull List<CsvFormatSpec> formats) throws IOException {
        ExtractorConfigMode mode = getEffectiveMode();
        List<CsvFormatSpec> copies = new ArrayList<>(formats.size());
        for (CsvFormatSpec f : formats) {
            copies.add(f.copy());
        }
        if (mode == ExtractorConfigMode.SHARED_DATAGRIP) {
            DataGripExtractorPaths.writeDataGripCsvFormats(DataGripExtractorPaths.getDataGripCsvFormatsXml(), copies);
            return;
        }
        MybatisXSettings.getInstance().getOrCreateDataExtractor().setCsvFormats(copies);
    }

    public static @NotNull List<ExtractorDescriptor> listCsvExtractors() {
        List<CsvFormatSpec> formats = listCsvFormats();
        List<ExtractorDescriptor> out = new ArrayList<>(formats.size());
        for (CsvFormatSpec format : formats) {
            String display = localizedCsvDisplayName(format);
            out.add(new ExtractorDescriptor(
                ExtractorDescriptor.csvId(format.getId()),
                display,
                ExtractorDescriptor.Kind.CSV_FORMAT,
                ExtractorDescriptor.Source.BUILTIN,
                format, null, true, null
            ));
        }
        return out;
    }

    public static @NotNull List<ExtractorDescriptor> listScriptExtractors() {
        ExtractorConfigMode mode = getEffectiveMode();
        GroovyRuntimeLocator.GroovyRuntimeInfo groovy = GroovyRuntimeLocator.resolveGroovy(getConfiguredGroovyPath());
        GroovyRuntimeLocator.JsRuntimeInfo js = GroovyRuntimeLocator.detectJavaScriptEngine();

        List<Path> dataGripScripts = (mode == ExtractorConfigMode.SHARED_DATAGRIP || mode == ExtractorConfigMode.MERGED)
            ? scanScriptDirectory(DataGripExtractorPaths.getDataGripScriptDir())
            : List.of();
        List<Path> mybatisXScripts = (mode == ExtractorConfigMode.MYBATISX_STANDALONE || mode == ExtractorConfigMode.MERGED)
            ? scanScriptDirectory(getMybatisXScriptDir())
            : List.of();

        return mergeScriptDescriptors(mode, dataGripScripts, mybatisXScripts, groovy, js);
    }

    /**
     * Pure merge helper exposed for unit testing.
     * In {@link ExtractorConfigMode#MERGED}, scripts with matching lowercase filename resolve in favor
     * of MybatisX over DataGrip.
     */
    public static @NotNull List<ExtractorDescriptor> mergeScriptDescriptors(
        @NotNull ExtractorConfigMode mode,
        @NotNull List<Path> dataGripScripts,
        @NotNull List<Path> mybatisXScripts,
        @NotNull GroovyRuntimeLocator.GroovyRuntimeInfo groovy,
        @NotNull GroovyRuntimeLocator.JsRuntimeInfo js
    ) {
        record Candidate(ExtractorDescriptor.Source source, Path path, String fileName, boolean isGroovy) {
        }

        Map<String, Candidate> byKey = new LinkedHashMap<>();
        if (mode == ExtractorConfigMode.SHARED_DATAGRIP || mode == ExtractorConfigMode.MERGED) {
            for (Path p : dataGripScripts) {
                String fn = p.getFileName().toString();
                boolean isGroovy = fn.toLowerCase(Locale.ROOT).endsWith(".groovy");
                byKey.put(scriptMergeKey(fn), new Candidate(ExtractorDescriptor.Source.DATAGRIP, p, fn, isGroovy));
            }
        }
        if (mode == ExtractorConfigMode.MYBATISX_STANDALONE || mode == ExtractorConfigMode.MERGED) {
            for (Path p : mybatisXScripts) {
                String fn = p.getFileName().toString();
                boolean isGroovy = fn.toLowerCase(Locale.ROOT).endsWith(".groovy");
                byKey.put(scriptMergeKey(fn), new Candidate(ExtractorDescriptor.Source.MYBATISX, p, fn, isGroovy));
            }
        }

        // Detect base names appearing in both groovy and js so we label them "HTML (groovy)" / "HTML (js)"
        Map<String, Set<String>> extsByBase = new LinkedHashMap<>();
        for (Candidate c : byKey.values()) {
            String base = stripScriptExtensions(c.fileName());
            extsByBase.computeIfAbsent(base.toLowerCase(Locale.ROOT), k -> new LinkedHashSet<>())
                .add(c.isGroovy() ? "groovy" : "js");
        }

        List<ExtractorDescriptor> out = new ArrayList<>(byKey.size());
        for (Candidate c : byKey.values()) {
            String base = stripScriptExtensions(c.fileName());
            Set<String> exts = extsByBase.getOrDefault(base.toLowerCase(Locale.ROOT), Set.of());
            String display = exts.size() > 1
                ? base + " (" + (c.isGroovy() ? "groovy" : "js") + ")"
                : base;
            ExtractorDescriptor.Kind kind = c.isGroovy()
                ? ExtractorDescriptor.Kind.GROOVY_SCRIPT
                : ExtractorDescriptor.Kind.JS_SCRIPT;
            boolean available = c.isGroovy() ? groovy.available() : js.available();
            String unavailableReason = available
                ? null
                : (c.isGroovy()
                    ? MybatisXBundle.message("sqlConvert.extractor.groovyUnavailable")
                    : MybatisXBundle.message("sqlConvert.extractor.jsUnavailable"));
            out.add(new ExtractorDescriptor(
                ExtractorDescriptor.scriptId(c.source(), c.fileName()),
                display,
                kind,
                c.source(),
                null,
                c.path(),
                available,
                unavailableReason
            ));
        }

        out.sort(Comparator.comparing(ExtractorDescriptor::displayName, String.CASE_INSENSITIVE_ORDER));
        return out;
    }

    public static @NotNull List<ExtractorDescriptor> listAllExtractors() {
        List<ExtractorDescriptor> all = new ArrayList<>();
        all.addAll(listBuiltInExtractors());
        all.addAll(listCsvExtractors());
        all.addAll(listScriptExtractors());
        return all;
    }

    public static @NotNull ExtractorDescriptor getActiveExtractor() {
        List<ExtractorDescriptor> all = listAllExtractors();
        String preferredId = resolveActiveExtractorId(all);
        if (preferredId != null) {
            for (ExtractorDescriptor d : all) {
                if (d.id().equals(preferredId)) {
                    return d;
                }
            }
        }
        // Default to TSV if available, else CSV, else first item
        for (ExtractorDescriptor d : all) {
            if (d.id().equals(ExtractorDescriptor.csvId(CsvFormatSpec.ID_TSV))) {
                return d;
            }
        }
        for (ExtractorDescriptor d : all) {
            if (d.id().equals(ExtractorDescriptor.csvId(CsvFormatSpec.ID_CSV))) {
                return d;
            }
        }
        return all.get(0);
    }

    public static void setActiveExtractor(@NotNull ExtractorDescriptor descriptor) {
        ExtractorConfigMode mode = getEffectiveMode();
        if (mode == ExtractorConfigMode.SHARED_DATAGRIP) {
            PropertiesComponent.getInstance().setValue(KEY_SHARED_ACTIVE_EXTRACTOR, descriptor.id());
            return;
        }
        MybatisXSettings.getInstance().getOrCreateDataExtractor().setActiveExtractorId(descriptor.id());
    }

    private static @Nullable String resolveActiveExtractorId(@NotNull List<ExtractorDescriptor> all) {
        ExtractorConfigMode mode = getEffectiveMode();
        if (mode == ExtractorConfigMode.MYBATISX_STANDALONE) {
            DataExtractorSettingsState state = MybatisXSettings.getInstance().getDataExtractor();
            return state != null ? state.getActiveExtractorId() : null;
        }
        if (mode == ExtractorConfigMode.MERGED) {
            DataExtractorSettingsState state = MybatisXSettings.getInstance().getDataExtractor();
            if (state != null && state.getActiveExtractorId() != null && !state.getActiveExtractorId().isBlank()) {
                return state.getActiveExtractorId();
            }
            return matchDataGripActiveExtractor(all);
        }
        // SHARED_DATAGRIP
        String shared = PropertiesComponent.getInstance().getValue(KEY_SHARED_ACTIVE_EXTRACTOR);
        if (shared != null && !shared.isBlank()) {
            return shared;
        }
        return matchDataGripActiveExtractor(all);
    }

    private static @Nullable String matchDataGripActiveExtractor(@NotNull List<ExtractorDescriptor> all) {
        String name = DataGripExtractorPaths.readDataGripActiveExtractorName(
            DataGripExtractorPaths.getDataGripDatabaseSettingsXml()
        );
        if (name == null || name.isBlank()) {
            return null;
        }
        for (ExtractorDescriptor d : all) {
            if (d.displayName().equalsIgnoreCase(name) || d.id().equalsIgnoreCase(name)) {
                return d.id();
            }
            if (d.csvFormat() != null && d.csvFormat().getName().equalsIgnoreCase(name)) {
                return d.id();
            }
        }
        return null;
    }

    public static void openScriptDirectory(@NotNull Path dir) {
        try {
            if (!Files.exists(dir)) {
                Files.createDirectories(dir);
            }
            if (RevealFileAction.isSupported()) {
                RevealFileAction.openDirectory(dir.toFile());
                return;
            }
            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().open(dir.toFile());
            }
        } catch (Exception ex) {
            LOG.warn("Failed to open extractor script directory: " + dir, ex);
        }
    }

    public static @NotNull List<Path> scanScriptDirectory(@NotNull Path dir) {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        List<Path> out = new ArrayList<>();
        try (Stream<Path> stream = Files.list(dir)) {
            stream.filter(Files::isRegularFile)
                .filter(p -> {
                    String lower = p.getFileName().toString().toLowerCase(Locale.ROOT);
                    return lower.endsWith(".groovy") || lower.endsWith(".js");
                })
                .sorted(Comparator.comparing(p -> p.getFileName().toString(), String.CASE_INSENSITIVE_ORDER))
                .forEach(out::add);
        } catch (IOException ex) {
            LOG.debug("Failed to scan extractor scripts directory: " + dir, ex);
        }
        return out;
    }

    static @NotNull String scriptMergeKey(@NotNull String fileName) {
        String lower = fileName.trim().toLowerCase(Locale.ROOT);
        String ext = lower.endsWith(".groovy") ? ".groovy" : ".js";
        return stripScriptExtensions(lower).toLowerCase(Locale.ROOT) + ext;
    }

    static @NotNull String stripScriptExtensions(@NotNull String fileName) {
        String name = fileName;
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".groovy")) {
            name = name.substring(0, name.length() - ".groovy".length());
        } else if (lower.endsWith(".js")) {
            name = name.substring(0, name.length() - ".js".length());
        }
        lower = name.toLowerCase(Locale.ROOT);
        for (String sec : SECONDARY_SCRIPT_EXTS) {
            if (lower.endsWith(sec)) {
                name = name.substring(0, name.length() - sec.length());
                break;
            }
        }
        lower = name.toLowerCase(Locale.ROOT);
        if (lower.endsWith("-groovy")) {
            name = name.substring(0, name.length() - "-groovy".length());
        } else if (lower.endsWith("-javascript")) {
            name = name.substring(0, name.length() - "-javascript".length());
        } else if (lower.endsWith("-js")) {
            name = name.substring(0, name.length() - "-js".length());
        }
        return name;
    }

    private static @NotNull String localizedCsvDisplayName(@NotNull CsvFormatSpec format) {
        return switch (format.getId()) {
            case CsvFormatSpec.ID_PIPE -> MybatisXBundle.message("sqlConvert.extractor.csv.pipe");
            case CsvFormatSpec.ID_SEMICOLON -> MybatisXBundle.message("sqlConvert.extractor.csv.semicolon");
            default -> format.getName();
        };
    }

    private static @NotNull String normalizeKey(@NotNull String name) {
        return name.trim().toLowerCase(Locale.ROOT);
    }
}
