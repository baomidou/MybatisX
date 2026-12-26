package com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor;

import com.intellij.openapi.diagnostic.Logger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Canonical catalog of default DataGrip-compatible Groovy extractor scripts bundled inside
 * {@code /extensions/data/extractors/} and materialized onto disk so every default format is
 * inspectable, editable, and interoperable with JetBrains DataGrip.
 */
public final class BundledExtractorCatalog {

    private static final Logger LOG = Logger.getInstance(BundledExtractorCatalog.class);
    private static final String RESOURCE_PREFIX = "/extensions/data/extractors/";

    public static final String NEW_GROOVY_SCRIPT_TEMPLATE = """
        /*
         * Custom DataGrip / MybatisX compatible Groovy data extractor.
         * Available variables:
         *   COLUMNS, ALL_COLUMNS, ROWS, OUT, FORMATTER, TRANSPOSED, TABLE, DIALECT, NEWLINE, PROJECT
         */
        def nl = binding.hasVariable('NEWLINE') && NEWLINE != null ? NEWLINE : '\\n'
        def lines = []
        ROWS.each { row ->
            def values = COLUMNS.collect { col ->
                def val = row.value(col)
                val == null ? 'NULL' : FORMATTER.format(row, col)
            }
            lines.add(values.join(' | '))
        }
        OUT.append(lines.join(nl))
        """;

    public enum Group {
        SQL,
        STRUCTURED
    }

    public record BundledExtractorEntry(
        @NotNull String fileName,
        @NotNull Group group,
        @NotNull String displayNameKey,
        @NotNull String descriptionKey,
        @NotNull String legacyBuiltinId,
        @NotNull ExtractorDescriptor.Kind fallbackKind,
        boolean supportsUpdateKey,
        int sortOrder
    ) {
        public @NotNull String mergeKey() {
            return DataExtractorRegistry.scriptMergeKey(fileName);
        }
    }

    private static final List<BundledExtractorEntry> ENTRIES = List.of(
        new BundledExtractorEntry(
            "SQL-Insert-Statements.sql.groovy",
            Group.SQL,
            "sqlConvert.extractor.builtin.sqlInsert",
            "settings.dataExtractor.builtinDesc.sqlInsert",
            ExtractorDescriptor.ID_BUILTIN_SQL_INSERT,
            ExtractorDescriptor.Kind.BUILTIN_SQL_INSERT,
            false,
            20
        ),
        new BundledExtractorEntry(
            "SQL-Insert-Multirow.sql.groovy",
            Group.SQL,
            "sqlConvert.extractor.builtin.sqlInsertMultirow",
            "settings.dataExtractor.builtinDesc.sqlInsertMultirow",
            ExtractorDescriptor.ID_BUILTIN_SQL_INSERT_MULTIROW,
            ExtractorDescriptor.Kind.BUILTIN_SQL_INSERT_MULTIROW,
            false,
            30
        ),
        new BundledExtractorEntry(
            "SQL-Update-Statements.sql.groovy",
            Group.SQL,
            "sqlConvert.extractor.builtin.sqlUpdate",
            "settings.dataExtractor.builtinDesc.sqlUpdate",
            ExtractorDescriptor.ID_BUILTIN_SQL_UPDATE,
            ExtractorDescriptor.Kind.BUILTIN_SQL_UPDATE,
            true,
            40
        ),
        new BundledExtractorEntry(
            "SQL-Delete-Statements.sql.groovy",
            Group.SQL,
            "sqlConvert.extractor.builtin.sqlDelete",
            "settings.dataExtractor.builtinDesc.sqlDelete",
            ExtractorDescriptor.ID_BUILTIN_SQL_DELETE,
            ExtractorDescriptor.Kind.BUILTIN_SQL_DELETE,
            true,
            50
        ),
        new BundledExtractorEntry(
            "JSON-Groovy.json.groovy",
            Group.STRUCTURED,
            "sqlConvert.extractor.builtin.json",
            "settings.dataExtractor.builtinDesc.json",
            ExtractorDescriptor.ID_BUILTIN_JSON,
            ExtractorDescriptor.Kind.BUILTIN_JSON,
            false,
            110
        ),
        new BundledExtractorEntry(
            "JSON-Lines-Groovy.jsonl.groovy",
            Group.STRUCTURED,
            "sqlConvert.extractor.builtin.jsonLines",
            "settings.dataExtractor.builtinDesc.jsonLines",
            ExtractorDescriptor.ID_BUILTIN_JSON_LINES,
            ExtractorDescriptor.Kind.BUILTIN_JSON_LINES,
            false,
            120
        ),
        new BundledExtractorEntry(
            "Markdown-Groovy.md.groovy",
            Group.STRUCTURED,
            "sqlConvert.extractor.builtin.markdown",
            "settings.dataExtractor.builtinDesc.markdown",
            ExtractorDescriptor.ID_BUILTIN_MARKDOWN,
            ExtractorDescriptor.Kind.BUILTIN_MARKDOWN,
            false,
            130
        ),
        new BundledExtractorEntry(
            "HTML-Groovy.html.groovy",
            Group.STRUCTURED,
            "sqlConvert.extractor.builtin.html",
            "settings.dataExtractor.builtinDesc.html",
            ExtractorDescriptor.ID_BUILTIN_HTML,
            ExtractorDescriptor.Kind.BUILTIN_HTML,
            false,
            140
        ),
        new BundledExtractorEntry(
            "XML-Groovy.xml.groovy",
            Group.STRUCTURED,
            "sqlConvert.extractor.builtin.xml",
            "settings.dataExtractor.builtinDesc.xml",
            ExtractorDescriptor.ID_BUILTIN_XML,
            ExtractorDescriptor.Kind.BUILTIN_XML,
            false,
            150
        ),
        new BundledExtractorEntry(
            "Pretty-Groovy.txt.groovy",
            Group.STRUCTURED,
            "sqlConvert.extractor.builtin.pretty",
            "settings.dataExtractor.builtinDesc.pretty",
            ExtractorDescriptor.ID_BUILTIN_PRETTY,
            ExtractorDescriptor.Kind.BUILTIN_PRETTY,
            false,
            160
        ),
        new BundledExtractorEntry(
            "One-Row.sql.groovy",
            Group.STRUCTURED,
            "sqlConvert.extractor.builtin.oneRow",
            "settings.dataExtractor.builtinDesc.oneRow",
            ExtractorDescriptor.ID_BUILTIN_ONE_ROW,
            ExtractorDescriptor.Kind.BUILTIN_ONE_ROW,
            false,
            170
        )
    );

    private static final Map<String, BundledExtractorEntry> BY_MERGE_KEY = new LinkedHashMap<>();
    private static final Map<String, BundledExtractorEntry> BY_FILE_NAME_LOWER = new LinkedHashMap<>();
    private static final Map<String, BundledExtractorEntry> BY_LEGACY_ID = new LinkedHashMap<>();
    private static final ConcurrentHashMap<String, String> CONTENT_CACHE = new ConcurrentHashMap<>();

    static {
        for (BundledExtractorEntry entry : ENTRIES) {
            BY_MERGE_KEY.put(entry.mergeKey(), entry);
            BY_FILE_NAME_LOWER.put(entry.fileName().toLowerCase(Locale.ROOT), entry);
            BY_LEGACY_ID.put(entry.legacyBuiltinId(), entry);
        }
    }

    private BundledExtractorCatalog() {
    }

    public static @NotNull List<BundledExtractorEntry> listEntries() {
        return ENTRIES;
    }

    public static @Nullable BundledExtractorEntry findByFileName(@Nullable String fileName) {
        if (fileName == null || fileName.isBlank()) {
            return null;
        }
        BundledExtractorEntry exact = BY_FILE_NAME_LOWER.get(fileName.trim().toLowerCase(Locale.ROOT));
        if (exact != null) {
            return exact;
        }
        return BY_MERGE_KEY.get(DataExtractorRegistry.scriptMergeKey(fileName));
    }

    public static @Nullable BundledExtractorEntry findByLegacyBuiltinId(@Nullable String legacyId) {
        if (legacyId == null || legacyId.isBlank()) {
            return null;
        }
        return BY_LEGACY_ID.get(legacyId.trim());
    }

    public static boolean isSqlUpdateScript(@Nullable String fileName) {
        BundledExtractorEntry entry = findByFileName(fileName);
        return entry != null && entry.supportsUpdateKey();
    }

    public static boolean isSqlGroup(@Nullable String fileName) {
        BundledExtractorEntry entry = findByFileName(fileName);
        return entry != null && entry.group() == Group.SQL;
    }

    public static @Nullable String loadBundledContent(@NotNull String fileName) {
        BundledExtractorEntry entry = findByFileName(fileName);
        if (entry == null) {
            return null;
        }
        return CONTENT_CACHE.computeIfAbsent(entry.fileName(), key -> {
            try (InputStream is = BundledExtractorCatalog.class.getResourceAsStream(RESOURCE_PREFIX + key)) {
                if (is == null) {
                    LOG.warn("Bundled extractor script resource not found: " + RESOURCE_PREFIX + key);
                    return "";
                }
                return new String(is.readAllBytes(), StandardCharsets.UTF_8);
            } catch (IOException ex) {
                LOG.warn("Failed to read bundled extractor script: " + key, ex);
                return "";
            }
        });
    }

    private static final Map<String, String> RETIRED_BUNDLED_SIGNATURES = Map.of(
        "SQL-IN.sql.groovy", "MybatisX / DataGrip compatible Groovy extractor: SQL IN",
        "Where-Clause.sql.groovy", "MybatisX / DataGrip compatible Groovy extractor: Where Clause"
    );

    /**
     * Cleans up unmodified retired bundled scripts and upgrades unmodified legacy bundled scripts
     * in {@code targetDir} without touching user-customized files.
     */
    public static int migrateBundledScripts(@NotNull Path targetDir) {
        if (!Files.isDirectory(targetDir)) {
            return 0;
        }
        int changed = 0;
        for (Map.Entry<String, String> retired : RETIRED_BUNDLED_SIGNATURES.entrySet()) {
            Path path = targetDir.resolve(retired.getKey());
            if (!Files.isRegularFile(path)) {
                continue;
            }
            try {
                String content = Files.readString(path, StandardCharsets.UTF_8);
                if (content.contains(retired.getValue())) {
                    Files.deleteIfExists(path);
                    changed++;
                }
            } catch (IOException ex) {
                LOG.warn("Failed to remove retired bundled extractor script: " + path, ex);
            }
        }
        Path deleteScript = targetDir.resolve("SQL-Delete-Statements.sql.groovy");
        if (Files.isRegularFile(deleteScript)) {
            try {
                String content = Files.readString(deleteScript, StandardCharsets.UTF_8);
                if (content.contains("def resolveDeleteKeyCols(List allCols, List selectedCols, List tableKeys)")
                    && !content.contains("UPDATE_KEY_TOKEN")) {
                    String updated = loadBundledContent("SQL-Delete-Statements.sql.groovy");
                    if (updated != null && !updated.isEmpty()) {
                        Files.writeString(deleteScript, updated, StandardCharsets.UTF_8);
                        changed++;
                    }
                }
            } catch (IOException ex) {
                LOG.warn("Failed to upgrade bundled SQL Delete extractor script: " + deleteScript, ex);
            }
        }
        return changed;
    }

    /**
     * Copies any missing bundled default {@code .groovy} scripts into {@code targetDir}.
     * Existing files (including user-modified copies) are never overwritten.
     */
    public static int materializeMissingDefaults(@NotNull Path targetDir) {
        int created = 0;
        try {
            Files.createDirectories(targetDir);
        } catch (IOException ex) {
            LOG.warn("Failed to create extractor scripts directory: " + targetDir, ex);
            return 0;
        }
        for (BundledExtractorEntry entry : ENTRIES) {
            Path target = targetDir.resolve(entry.fileName());
            if (Files.exists(target)) {
                continue;
            }
            String content = loadBundledContent(entry.fileName());
            if (content == null || content.isEmpty()) {
                continue;
            }
            try {
                Files.writeString(target, content, StandardCharsets.UTF_8);
                created++;
            } catch (IOException ex) {
                LOG.warn("Failed to materialize default extractor script: " + target, ex);
            }
        }
        return created;
    }

    /**
     * Overwrites a single bundled script in {@code targetDir} with its factory default content.
     */
    public static @Nullable Path restoreDefaultScript(@NotNull Path targetDir, @NotNull String fileName) throws IOException {
        BundledExtractorEntry entry = findByFileName(fileName);
        if (entry == null) {
            return null;
        }
        String content = loadBundledContent(entry.fileName());
        if (content == null || content.isEmpty()) {
            return null;
        }
        Files.createDirectories(targetDir);
        Path target = targetDir.resolve(entry.fileName());
        Files.writeString(target, content, StandardCharsets.UTF_8);
        return target;
    }

    /**
     * Returns {@code true} if {@code scriptPath} matches a bundled default script and its on-disk
     * content equals the bundled default (modulo CRLF/LF line endings). Used to allow a pure-Java
     * fallback when no Groovy runtime is available in the host IDE.
     */
    public static boolean isUnmodifiedBundledScript(@Nullable Path scriptPath) {
        if (scriptPath == null || !Files.isRegularFile(scriptPath) || scriptPath.getFileName() == null) {
            return false;
        }
        BundledExtractorEntry entry = findByFileName(scriptPath.getFileName().toString());
        if (entry == null) {
            return false;
        }
        String bundled = loadBundledContent(entry.fileName());
        if (bundled == null || bundled.isEmpty()) {
            return false;
        }
        try {
            String disk = Files.readString(scriptPath, StandardCharsets.UTF_8);
            return normalizeLineEndings(disk).equals(normalizeLineEndings(bundled));
        } catch (IOException ex) {
            return false;
        }
    }

    public static boolean matchesBundledContent(@Nullable String fileName, @Nullable String content) {
        if (fileName == null || content == null) {
            return false;
        }
        String bundled = loadBundledContent(fileName);
        if (bundled == null || bundled.isEmpty()) {
            return false;
        }
        return normalizeLineEndings(content).equals(normalizeLineEndings(bundled));
    }

    public static @Nullable ExtractorDescriptor.Kind resolvePureJavaFallbackKind(@Nullable Path scriptPath) {
        if (!isUnmodifiedBundledScript(scriptPath) || scriptPath == null || scriptPath.getFileName() == null) {
            return null;
        }
        BundledExtractorEntry entry = findByFileName(scriptPath.getFileName().toString());
        return entry != null ? entry.fallbackKind() : null;
    }

    private static @NotNull String normalizeLineEndings(@NotNull String raw) {
        return raw.replace("\r\n", "\n").replace("\r", "\n").trim();
    }
}
