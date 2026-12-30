package com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;

/**
 * Descriptor for a selectable data extractor shown in the query result toolbar dropdown.
 */
public record ExtractorDescriptor(
    @NotNull String id,
    @NotNull String displayName,
    @NotNull Kind kind,
    @NotNull Source source,
    @Nullable CsvFormatSpec csvFormat,
    @Nullable Path scriptPath,
    boolean available,
    @Nullable String unavailableReason
) {
    public static final String ID_BUILTIN_SQL_INSERT = "builtin:sql_insert";
    public static final String ID_BUILTIN_SQL_INSERT_MULTIROW = "builtin:sql_insert_multirow";
    public static final String ID_BUILTIN_SQL_UPDATE = "builtin:sql_update";
    public static final String ID_BUILTIN_SQL_DELETE = "builtin:sql_delete";
    public static final String ID_BUILTIN_JSON = "builtin:json";
    public static final String ID_BUILTIN_JSON_LINES = "builtin:json_lines";
    public static final String ID_BUILTIN_MARKDOWN = "builtin:markdown";
    public static final String ID_BUILTIN_HTML = "builtin:html";
    public static final String ID_BUILTIN_XML = "builtin:xml";
    public static final String ID_BUILTIN_PRETTY = "builtin:pretty";
    public static final String ID_BUILTIN_ONE_ROW = "builtin:one_row";
    public static final String ID_BUILTIN_DTO = "builtin:dto";

    public enum Kind {
        BUILTIN_SQL_INSERT,
        BUILTIN_SQL_INSERT_MULTIROW,
        BUILTIN_SQL_UPDATE,
        BUILTIN_SQL_DELETE,
        BUILTIN_JSON,
        BUILTIN_JSON_LINES,
        BUILTIN_MARKDOWN,
        BUILTIN_HTML,
        BUILTIN_XML,
        BUILTIN_PRETTY,
        BUILTIN_ONE_ROW,
        BUILTIN_DTO,
        CSV_FORMAT,
        GROOVY_SCRIPT,
        JS_SCRIPT
    }

    public enum Source {
        BUILTIN,
        DATAGRIP,
        MYBATISX
    }

    public static @NotNull String csvId(@NotNull String formatId) {
        return "csv:" + formatId;
    }

    public static @NotNull String scriptId(@NotNull Source source, @NotNull String fileName) {
        return "script:" + source.name().toLowerCase(java.util.Locale.ROOT) + ":" + fileName;
    }

    public boolean isScript() {
        return kind == Kind.GROOVY_SCRIPT || kind == Kind.JS_SCRIPT;
    }

    public boolean isCsv() {
        return kind == Kind.CSV_FORMAT;
    }

    public boolean isInteractiveDto() {
        return kind == Kind.BUILTIN_DTO;
    }

    public @Nullable BundledExtractorCatalog.BundledExtractorEntry bundledEntry() {
        if (scriptPath != null && scriptPath.getFileName() != null) {
            return BundledExtractorCatalog.findByFileName(scriptPath.getFileName().toString());
        }
        return BundledExtractorCatalog.findByLegacyBuiltinId(id);
    }

    public boolean supportsUpdateKeySelection() {
        if (kind == Kind.BUILTIN_SQL_UPDATE || kind == Kind.BUILTIN_SQL_DELETE) {
            return true;
        }
        BundledExtractorCatalog.BundledExtractorEntry entry = bundledEntry();
        return entry != null && entry.supportsUpdateKey();
    }

    public boolean isSqlGroup() {
        return switch (kind) {
            case BUILTIN_SQL_INSERT, BUILTIN_SQL_INSERT_MULTIROW,
                 BUILTIN_SQL_UPDATE, BUILTIN_SQL_DELETE -> true;
            default -> {
                BundledExtractorCatalog.BundledExtractorEntry entry = bundledEntry();
                yield entry != null && entry.group() == BundledExtractorCatalog.Group.SQL;
            }
        };
    }
}
