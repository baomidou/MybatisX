package com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.setting.DataExtractorSettingsState;
import com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings;
import com.intellij.ide.actions.RevealFileAction;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.vfs.LocalFileSystem;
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
 * Resolves available CSV and scripted (Groovy/JS) data extractors backed by concrete files on disk
 * according to the configured {@link ExtractorConfigMode}:
 * <ul>
 *   <li>{@link ExtractorConfigMode#SHARED_DATAGRIP}: reads DataGrip {@code options/csv-formats.xml} and
 *       DataGrip's {@code extensions/com.intellij.database/data/extractors} scripts directly (with
 *       materialized MybatisX default scripts filling in any canonical formats absent from DataGrip);
 *       never initializes MybatisX's own XML settings state unless edited.</li>
 *   <li>{@link ExtractorConfigMode#MYBATISX_STANDALONE}: stores CSV formats ({@code csv-formats.xml})
 *       and all default/custom scripts ({@code *.groovy} / {@code *.js}) in the MybatisX extractors directory.</li>
 *   <li>{@link ExtractorConfigMode#MERGED}: merges DataGrip and MybatisX scripts &amp; CSV formats with
 *       MybatisX taking precedence on conflicts.</li>
 * </ul>
 */
public final class DataExtractorRegistry {

    private static final Logger LOG = Logger.getInstance(DataExtractorRegistry.class);
    private static final String KEY_SHARED_ACTIVE_EXTRACTOR = "mybatisx.sqlConvert.sharedActiveExtractorId";
    private static final String KEY_SHARED_UPDATE_KEY = "mybatisx.sqlConvert.sharedUpdateKeyToken";
    private static final String KEY_SHARED_SKIP_COMPUTED = "mybatisx.sqlConvert.sharedSkipComputed";
    private static final String KEY_SHARED_SKIP_GENERATED = "mybatisx.sqlConvert.sharedSkipGenerated";
    private static final String KEY_SEEDED_DEFAULTS_PREFIX = "mybatisx.dataExtractor.seededDefaults.v2:";
    private static final String[] SECONDARY_SCRIPT_EXTS = {
        ".jsonl", ".ndjson", ".html", ".csv", ".tsv", ".json", ".md", ".sql", ".xml", ".txt", ".py", ".yaml", ".yml", ".java", ".kt"
    };

    private DataExtractorRegistry() {
    }

    public static @NotNull ExtractorConfigMode getEffectiveMode() {
        boolean hasDb = DataGripExtractorPaths.isDatabasePluginAvailable();
        DataExtractorSettingsState state = getSettingsStateSafely();
        if (state == null) {
            return hasDb ? ExtractorConfigMode.SHARED_DATAGRIP : ExtractorConfigMode.MYBATISX_STANDALONE;
        }
        return state.resolveConfigMode(hasDb);
    }

    public static @Nullable String getConfiguredGroovyPath() {
        DataExtractorSettingsState state = getSettingsStateSafely();
        return state != null ? state.getGroovyRuntimePath() : null;
    }

    public static @NotNull Path getMybatisXScriptDir() {
        DataExtractorSettingsState state = getSettingsStateSafely();
        return DataGripExtractorPaths.getMybatisXScriptDir(state != null ? state.getCustomScriptDir() : null);
    }

    public static @NotNull Path getDataGripScriptDir() {
        return DataGripExtractorPaths.getDataGripScriptDir();
    }

    public static @NotNull Path getActiveCsvFormatsXml() {
        return getActiveCsvFormatsXml(getEffectiveMode(), getMybatisXScriptDir());
    }

    public static @NotNull Path getActiveCsvFormatsXml(@NotNull ExtractorConfigMode mode,
                                                       @NotNull Path mybatisXScriptDir) {
        if (mode == ExtractorConfigMode.SHARED_DATAGRIP) {
            return DataGripExtractorPaths.getDataGripCsvFormatsXml();
        }
        return DataGripExtractorPaths.getMybatisXCsvFormatsXml(mybatisXScriptDir.toString());
    }

    /**
     * Ensures default MybatisX {@code .groovy} extractor scripts and {@code csv-formats.xml} are
     * materialized into the MybatisX extractors directory once per directory path without overwriting
     * any existing user files.
     */
    public static void ensureMybatisXDefaultsMaterialized() {
        ensureMybatisXDefaultsMaterialized(getMybatisXScriptDir(), true);
    }

    public static void ensureMybatisXDefaultsMaterialized(@NotNull Path mybatisXDir) {
        ensureMybatisXDefaultsMaterialized(mybatisXDir, true);
    }

    public static void ensureMybatisXDefaultsMaterialized(@NotNull Path mybatisXDir, boolean materializeCsvXml) {
        if (materializeCsvXml) {
            Path csvXml = DataGripExtractorPaths.getMybatisXCsvFormatsXml(mybatisXDir.toString());
            if (!Files.exists(csvXml)) {
                DataExtractorSettingsState state = getSettingsStateSafely();
                List<CsvFormatSpec> legacy = state != null ? state.getCsvFormats() : null;
                DataGripExtractorPaths.ensureMybatisXCsvFormatsFile(csvXml, legacy);
                refreshVfsPath(csvXml);
            }
        }
        String markerKey = KEY_SEEDED_DEFAULTS_PREFIX + normalizePathKey(mybatisXDir);
        if (!isSeededMarkerPresent(markerKey, mybatisXDir)) {
            int migrated = BundledExtractorCatalog.migrateBundledScripts(mybatisXDir);
            int created = BundledExtractorCatalog.materializeMissingDefaults(mybatisXDir);
            markSeeded(markerKey);
            if (migrated > 0 || created > 0) {
                refreshVfsPath(mybatisXDir);
            }
        }
    }

    public static boolean isSkipComputedColumns() {
        ExtractorConfigMode mode = getEffectiveMode();
        if (mode == ExtractorConfigMode.SHARED_DATAGRIP) {
            return PropertiesComponent.getInstance().getBoolean(KEY_SHARED_SKIP_COMPUTED, false);
        }
        DataExtractorSettingsState state = getSettingsStateSafely();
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
        DataExtractorSettingsState state = getSettingsStateSafely();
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
            DataExtractorSettingsState state = getSettingsStateSafely();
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

    public static @NotNull List<CsvFormatSpec> listCsvFormats() {
        return listCsvFormats(getEffectiveMode(), getMybatisXScriptDir());
    }

    public static @NotNull List<CsvFormatSpec> listCsvFormats(@NotNull ExtractorConfigMode mode,
                                                              @NotNull Path mybatisXDir) {
        if (mode == ExtractorConfigMode.MYBATISX_STANDALONE) {
            ensureMybatisXDefaultsMaterialized(mybatisXDir, true);
            Path mxCsv = DataGripExtractorPaths.getMybatisXCsvFormatsXml(mybatisXDir.toString());
            List<CsvFormatSpec> disk = DataGripExtractorPaths.readDataGripCsvFormats(mxCsv);
            if (!disk.isEmpty()) {
                return disk;
            }
            DataExtractorSettingsState state = getSettingsStateSafely();
            if (state != null && state.getCsvFormats() != null && !state.getCsvFormats().isEmpty()) {
                return mergeCsvFormats(mode, List.of(), state.getCsvFormats());
            }
            return CsvFormatSpec.builtInDefaults();
        }

        List<CsvFormatSpec> dataGrip = DataGripExtractorPaths.readDataGripCsvFormatsWithFallback(
            DataGripExtractorPaths.getDataGripCsvFormatsXml(),
            DataGripExtractorPaths.getDataGripDatabaseSettingsXml()
        );
        if (mode == ExtractorConfigMode.SHARED_DATAGRIP) {
            return mergeCsvFormats(mode, dataGrip, List.of());
        }

        // MERGED: DataGrip base + MybatisX overrides
        ensureMybatisXDefaultsMaterialized(mybatisXDir, true);
        Path mxCsv = DataGripExtractorPaths.getMybatisXCsvFormatsXml(mybatisXDir.toString());
        List<CsvFormatSpec> mybatisX = DataGripExtractorPaths.readDataGripCsvFormats(mxCsv);
        if (mybatisX.isEmpty()) {
            DataExtractorSettingsState state = getSettingsStateSafely();
            if (state != null && state.getCsvFormats() != null) {
                mybatisX = state.getCsvFormats();
            }
        }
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
            merged.put(csvMergeKey(spec), spec.copy());
        }
        if (mode == ExtractorConfigMode.SHARED_DATAGRIP || mode == ExtractorConfigMode.MERGED) {
            for (CsvFormatSpec spec : dataGripFormats) {
                merged.put(csvMergeKey(spec), spec.copy());
            }
        }
        if (mode == ExtractorConfigMode.MYBATISX_STANDALONE || mode == ExtractorConfigMode.MERGED) {
            for (CsvFormatSpec spec : mybatisXFormats) {
                merged.put(csvMergeKey(spec), spec.copy());
            }
        }
        return new ArrayList<>(merged.values());
    }

    public static void saveCsvFormats(@NotNull List<CsvFormatSpec> formats) throws IOException {
        saveCsvFormats(getEffectiveMode(), getMybatisXScriptDir(), formats);
    }

    public static void saveCsvFormats(@NotNull ExtractorConfigMode mode,
                                      @NotNull Path mybatisXDir,
                                      @NotNull List<CsvFormatSpec> formats) throws IOException {
        List<CsvFormatSpec> copies = new ArrayList<>(formats.size());
        for (CsvFormatSpec f : formats) {
            copies.add(f.copy());
        }
        Path targetXml = getActiveCsvFormatsXml(mode, mybatisXDir);
        DataGripExtractorPaths.writeDataGripCsvFormats(targetXml, copies);
        refreshVfsPath(targetXml);
        if (mode != ExtractorConfigMode.SHARED_DATAGRIP) {
            DataExtractorSettingsState state = getSettingsStateSafely();
            if (state != null && state.getCsvFormats() != null) {
                state.setCsvFormats(null);
            }
        }
    }

    public static @NotNull List<ExtractorDescriptor> listCsvExtractors() {
        return listCsvExtractors(getEffectiveMode(), getMybatisXScriptDir());
    }

    public static @NotNull List<ExtractorDescriptor> listCsvExtractors(@NotNull ExtractorConfigMode mode,
                                                                       @NotNull Path mybatisXDir) {
        List<CsvFormatSpec> formats = listCsvFormats(mode, mybatisXDir);
        ExtractorDescriptor.Source source = mode == ExtractorConfigMode.SHARED_DATAGRIP
            ? ExtractorDescriptor.Source.DATAGRIP
            : ExtractorDescriptor.Source.MYBATISX;
        Path xmlPath = getActiveCsvFormatsXml(mode, mybatisXDir);
        List<ExtractorDescriptor> out = new ArrayList<>(formats.size());
        for (CsvFormatSpec format : formats) {
            String display = localizedCsvDisplayName(format);
            out.add(new ExtractorDescriptor(
                ExtractorDescriptor.csvId(format.getId()),
                display,
                ExtractorDescriptor.Kind.CSV_FORMAT,
                source,
                format,
                xmlPath,
                true,
                null
            ));
        }
        return out;
    }

    public static @NotNull List<ExtractorDescriptor> listScriptExtractors() {
        return listScriptExtractors(getEffectiveMode(), getMybatisXScriptDir(), getConfiguredGroovyPath());
    }

    public static @NotNull List<ExtractorDescriptor> listScriptExtractors(@NotNull ExtractorConfigMode mode,
                                                                          @NotNull Path mybatisXDir,
                                                                          @Nullable String configuredGroovyPath) {
        GroovyRuntimeLocator.GroovyRuntimeInfo groovy = GroovyRuntimeLocator.resolveGroovy(configuredGroovyPath);
        GroovyRuntimeLocator.JsRuntimeInfo js = GroovyRuntimeLocator.detectJavaScriptEngine();

        // Ensure default scripts exist in MybatisX directory (in SHARED_DATAGRIP only .groovy defaults are seeded
        // as fallback for canonical SQL/JSONL extractors not shipped as .groovy files in DataGrip).
        ensureMybatisXDefaultsMaterialized(mybatisXDir, mode != ExtractorConfigMode.SHARED_DATAGRIP);

        List<Path> dataGripScripts = (mode == ExtractorConfigMode.SHARED_DATAGRIP || mode == ExtractorConfigMode.MERGED)
            ? scanScriptDirectory(DataGripExtractorPaths.getDataGripScriptDir())
            : List.of();
        List<Path> mybatisXScripts = scanScriptDirectory(mybatisXDir);

        return mergeScriptDescriptors(mode, dataGripScripts, mybatisXScripts, groovy, js);
    }

    /**
     * Pure merge helper exposed for unit testing.
     * <ul>
     *   <li>{@link ExtractorConfigMode#SHARED_DATAGRIP}: DataGrip scripts always take precedence;
     *       canonical bundled default scripts from {@code mybatisXScripts} fill in any missing defaults.</li>
     *   <li>{@link ExtractorConfigMode#MYBATISX_STANDALONE}: uses {@code mybatisXScripts} exclusively.</li>
     *   <li>{@link ExtractorConfigMode#MERGED}: merges by normalized script key with MybatisX overriding DataGrip.</li>
     * </ul>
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
        if (mode == ExtractorConfigMode.SHARED_DATAGRIP) {
            // Seed missing bundled defaults first (only canonical bundled entries, never standalone custom scripts)
            for (Path p : mybatisXScripts) {
                String fn = p.getFileName().toString();
                if (BundledExtractorCatalog.findByFileName(fn) != null) {
                    boolean isGroovy = fn.toLowerCase(Locale.ROOT).endsWith(".groovy");
                    byKey.put(scriptMergeKey(fn), new Candidate(ExtractorDescriptor.Source.MYBATISX, p, fn, isGroovy));
                }
            }
            // DataGrip scripts take strict precedence over defaults
            for (Path p : dataGripScripts) {
                String fn = p.getFileName().toString();
                boolean isGroovy = fn.toLowerCase(Locale.ROOT).endsWith(".groovy");
                byKey.put(scriptMergeKey(fn), new Candidate(ExtractorDescriptor.Source.DATAGRIP, p, fn, isGroovy));
            }
        } else if (mode == ExtractorConfigMode.MERGED) {
            for (Path p : dataGripScripts) {
                String fn = p.getFileName().toString();
                boolean isGroovy = fn.toLowerCase(Locale.ROOT).endsWith(".groovy");
                byKey.put(scriptMergeKey(fn), new Candidate(ExtractorDescriptor.Source.DATAGRIP, p, fn, isGroovy));
            }
            for (Path p : mybatisXScripts) {
                String fn = p.getFileName().toString();
                boolean isGroovy = fn.toLowerCase(Locale.ROOT).endsWith(".groovy");
                byKey.put(scriptMergeKey(fn), new Candidate(ExtractorDescriptor.Source.MYBATISX, p, fn, isGroovy));
            }
        } else {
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
            BundledExtractorCatalog.BundledExtractorEntry bundled = c.isGroovy()
                ? BundledExtractorCatalog.findByFileName(c.fileName())
                : null;
            String display;
            if (exts.size() > 1) {
                display = base + " (" + (c.isGroovy() ? "groovy" : "js") + ")";
            } else if (bundled != null) {
                display = MybatisXBundle.message(bundled.displayNameKey());
            } else {
                display = base;
            }
            ExtractorDescriptor.Kind kind = c.isGroovy()
                ? ExtractorDescriptor.Kind.GROOVY_SCRIPT
                : ExtractorDescriptor.Kind.JS_SCRIPT;
            boolean pureJavaFallback = c.isGroovy() && !groovy.available()
                && BundledExtractorCatalog.isUnmodifiedBundledScript(c.path());
            boolean available = c.isGroovy() ? (groovy.available() || pureJavaFallback) : js.available();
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

        out.sort((a, b) -> {
            BundledExtractorCatalog.BundledExtractorEntry ba = a.bundledEntry();
            BundledExtractorCatalog.BundledExtractorEntry bb = b.bundledEntry();
            int oa = ba != null ? ba.sortOrder() : Integer.MAX_VALUE;
            int ob = bb != null ? bb.sortOrder() : Integer.MAX_VALUE;
            if (oa != ob) {
                return Integer.compare(oa, ob);
            }
            return String.CASE_INSENSITIVE_ORDER.compare(a.displayName(), b.displayName());
        });
        return out;
    }

    public static @NotNull ExtractorDescriptor createDtoExtractor() {
        return new ExtractorDescriptor(
            ExtractorDescriptor.ID_BUILTIN_DTO,
            MybatisXBundle.message("sqlConvert.extractor.builtin.dto"),
            ExtractorDescriptor.Kind.BUILTIN_DTO,
            ExtractorDescriptor.Source.BUILTIN,
            null,
            null,
            true,
            null
        );
    }

    public static @NotNull List<ExtractorDescriptor> listAllExtractors() {
        List<ExtractorDescriptor> all = new ArrayList<>();
        all.addAll(listCsvExtractors());
        all.addAll(listScriptExtractors());
        all.add(createDtoExtractor());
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
            // Migrate legacy builtin:* IDs (e.g. "builtin:sql_insert") seamlessly to their materialized scripts
            BundledExtractorCatalog.BundledExtractorEntry legacy = BundledExtractorCatalog.findByLegacyBuiltinId(preferredId);
            if (legacy != null) {
                for (ExtractorDescriptor d : all) {
                    if (legacy.equals(d.bundledEntry())) {
                        return d;
                    }
                }
            }
            // Also match by script filename when switching between DataGrip / MybatisX sources
            if (preferredId.startsWith("script:")) {
                int lastColon = preferredId.lastIndexOf(':');
                if (lastColon >= 0 && lastColon + 1 < preferredId.length()) {
                    String targetKey = scriptMergeKey(preferredId.substring(lastColon + 1));
                    for (ExtractorDescriptor d : all) {
                        if (d.scriptPath() != null && d.scriptPath().getFileName() != null
                            && scriptMergeKey(d.scriptPath().getFileName().toString()).equals(targetKey)) {
                            return d;
                        }
                    }
                }
            }
            // Match built-in delimited formats by canonical id (DataGrip may store e.g. "Pipe-separated_id")
            String csvPrefix = ExtractorDescriptor.csvId("");
            if (preferredId.startsWith(csvPrefix)) {
                ExtractorDescriptor csv = findCsvByCanonicalId(all, canonicalCsvAlias(preferredId.substring(csvPrefix.length())));
                if (csv != null) {
                    return csv;
                }
            }
        }
        // Default to TSV if available, else CSV, else first item
        ExtractorDescriptor tsv = findCsvByCanonicalId(all, CsvFormatSpec.ID_TSV);
        if (tsv != null) {
            return tsv;
        }
        ExtractorDescriptor csv = findCsvByCanonicalId(all, CsvFormatSpec.ID_CSV);
        if (csv != null) {
            return csv;
        }
        if (!all.isEmpty()) {
            return all.get(0);
        }
        CsvFormatSpec fallbackTsv = CsvFormatSpec.defaultTsv();
        return new ExtractorDescriptor(
            ExtractorDescriptor.csvId(fallbackTsv.getId()),
            fallbackTsv.getName(),
            ExtractorDescriptor.Kind.CSV_FORMAT,
            ExtractorDescriptor.Source.BUILTIN,
            fallbackTsv,
            getActiveCsvFormatsXml(),
            true,
            null
        );
    }

    private static @Nullable ExtractorDescriptor findCsvByCanonicalId(@NotNull List<ExtractorDescriptor> all,
                                                                      @Nullable String canonicalId) {
        if (canonicalId == null) {
            return null;
        }
        for (ExtractorDescriptor d : all) {
            if (d.csvFormat() != null && canonicalId.equals(canonicalCsvId(d.csvFormat()))) {
                return d;
            }
        }
        return null;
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
            DataExtractorSettingsState state = getSettingsStateSafely();
            return state != null ? state.getActiveExtractorId() : null;
        }
        if (mode == ExtractorConfigMode.MERGED) {
            DataExtractorSettingsState state = getSettingsStateSafely();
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
            if (d.scriptPath() != null && d.scriptPath().getFileName() != null) {
                String fn = d.scriptPath().getFileName().toString();
                if (fn.equalsIgnoreCase(name) || stripScriptExtensions(fn).equalsIgnoreCase(name)) {
                    return d.id();
                }
            }
        }
        return null;
    }

    public static void openScriptDirectory(@NotNull Path dir) {
        try {
            if (normalizePathKey(dir).equals(normalizePathKey(getMybatisXScriptDir()))) {
                ensureMybatisXDefaultsMaterialized(dir, true);
            }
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

    public static void revealFileInDirectory(@NotNull Path file) {
        try {
            if (Files.isRegularFile(file)) {
                if (RevealFileAction.isSupported()) {
                    RevealFileAction.openFile(file.toFile());
                    return;
                }
            }
            Path parent = file.getParent();
            if (parent != null) {
                openScriptDirectory(parent);
            }
        } catch (Exception ex) {
            LOG.warn("Failed to reveal extractor file: " + file, ex);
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

    public static @NotNull String scriptMergeKey(@NotNull String fileName) {
        String lower = fileName.trim().toLowerCase(Locale.ROOT);
        String ext = lower.endsWith(".groovy") ? ".groovy" : (lower.endsWith(".js") ? ".js" : "");
        return stripScriptExtensions(lower).toLowerCase(Locale.ROOT) + ext;
    }

    public static @NotNull String stripScriptExtensions(@NotNull String fileName) {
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

    public static @NotNull String localizedCsvDisplayName(@NotNull CsvFormatSpec format) {
        String canonical = canonicalCsvId(format);
        return switch (canonical == null ? format.getId() : canonical) {
            case CsvFormatSpec.ID_CSV -> "CSV";
            case CsvFormatSpec.ID_TSV -> "TSV";
            case CsvFormatSpec.ID_PIPE -> MybatisXBundle.message("sqlConvert.extractor.csv.pipe");
            case CsvFormatSpec.ID_SEMICOLON -> MybatisXBundle.message("sqlConvert.extractor.csv.semicolon");
            default -> format.getName();
        };
    }

    private static @NotNull String csvMergeKey(@NotNull CsvFormatSpec spec) {
        String canonical = canonicalCsvId(spec);
        if (canonical != null) {
            return "id:" + canonical;
        }
        return "name:" + normalizeKey(spec.getName());
    }

    /**
     * Maps the four built-in delimited formats to their canonical id regardless of how DataGrip stored them
     * (e.g. id {@code Pipe-separated_id}, English name {@code Pipe-separated} or localized name {@code \u7ba1\u9053\u5206\u9694}),
     * so DataGrip and MybatisX copies of the same format merge instead of being listed twice.
     */
    static @Nullable String canonicalCsvId(@NotNull CsvFormatSpec spec) {
        String byId = canonicalCsvAlias(spec.getId());
        return byId != null ? byId : canonicalCsvAlias(spec.getName());
    }

    private static @Nullable String canonicalCsvAlias(@Nullable String raw) {
        if (raw == null) {
            return null;
        }
        String v = raw.trim().toLowerCase(Locale.ROOT);
        if (v.endsWith("_id")) {
            v = v.substring(0, v.length() - 3).trim();
        }
        return switch (v) {
            case "csv", "comma-separated (csv)", "comma-separated values (csv)", "comma-separated values" -> CsvFormatSpec.ID_CSV;
            case "tsv", "tab-separated (tsv)", "tab-separated values (tsv)", "tab-separated values" -> CsvFormatSpec.ID_TSV;
            case "pipe", "pipe-separated", "\u7ba1\u9053\u5206\u9694", "\u7ba1\u9053\u7b26\u5206\u9694", "\u7ad6\u7ebf\u5206\u9694" -> CsvFormatSpec.ID_PIPE;
            case "semicolon", "semicolon-separated", "\u4ee5\u5206\u53f7\u5206\u9694", "\u5206\u53f7\u5206\u9694" -> CsvFormatSpec.ID_SEMICOLON;
            default -> null;
        };
    }

    private static @NotNull String normalizeKey(@NotNull String name) {
        return name.trim().toLowerCase(Locale.ROOT);
    }

    private static @NotNull String normalizePathKey(@NotNull Path path) {
        try {
            return path.toAbsolutePath().normalize().toString().toLowerCase(Locale.ROOT);
        } catch (Exception ignored) {
            return path.toString().toLowerCase(Locale.ROOT);
        }
    }

    private static @Nullable DataExtractorSettingsState getSettingsStateSafely() {
        try {
            if (ApplicationManager.getApplication() == null) {
                return null;
            }
            return MybatisXSettings.getInstance().getDataExtractor();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean isSeededMarkerPresent(@NotNull String markerKey, @NotNull Path dir) {
        try {
            if (ApplicationManager.getApplication() != null) {
                return PropertiesComponent.getInstance().getBoolean(markerKey, false);
            }
        } catch (Throwable ignored) {
        }
        return !scanScriptDirectory(dir).isEmpty();
    }

    private static void markSeeded(@NotNull String markerKey) {
        try {
            if (ApplicationManager.getApplication() != null) {
                PropertiesComponent.getInstance().setValue(markerKey, true, false);
            }
        } catch (Throwable ignored) {
        }
    }

    public static void refreshVfsPath(@Nullable Path path) {
        if (path == null) {
            return;
        }
        try {
            if (ApplicationManager.getApplication() != null) {
                LocalFileSystem.getInstance().refreshAndFindFileByIoFile(path.toFile());
            }
        } catch (Throwable ignored) {
        }
    }
}
