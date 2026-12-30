package com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor;

import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Single entry point executing any built-in, CSV, or scripted extractor against a selected
 * subset of query result cells.
 */
public final class DataExtractorEngine {

    private DataExtractorEngine() {
    }

    public static @NotNull String extract(@NotNull ExtractorDescriptor extractor,
                                          @NotNull ResultSelectionData selection) throws Exception {
        return extract(extractor, selection, null);
    }

    public static @NotNull String extract(@NotNull ExtractorDescriptor extractor,
                                          @NotNull ResultSelectionData selection,
                                          @Nullable Project project) throws Exception {
        if (selection.isEmpty()) {
            return "";
        }
        return switch (extractor.kind()) {
            case BUILTIN_SQL_INSERT -> BuiltInResultFormatters.formatSqlInsert(selection);
            case BUILTIN_SQL_INSERT_MULTIROW -> BuiltInResultFormatters.formatSqlInsertMultirow(selection);
            case BUILTIN_SQL_UPDATE -> BuiltInResultFormatters.formatSqlUpdate(selection, DataExtractorRegistry.getUpdateKeyToken());
            case BUILTIN_SQL_DELETE -> BuiltInResultFormatters.formatSqlDelete(selection, DataExtractorRegistry.getUpdateKeyToken());
            case BUILTIN_JSON -> BuiltInResultFormatters.formatJson(selection);
            case BUILTIN_JSON_LINES -> BuiltInResultFormatters.formatJsonLines(selection);
            case BUILTIN_MARKDOWN -> BuiltInResultFormatters.formatMarkdown(selection);
            case BUILTIN_HTML -> BuiltInResultFormatters.formatHtml(selection);
            case BUILTIN_XML -> BuiltInResultFormatters.formatXml(selection);
            case BUILTIN_PRETTY -> BuiltInResultFormatters.formatPretty(selection);
            case BUILTIN_ONE_ROW -> BuiltInResultFormatters.formatOneRow(selection);
            case BUILTIN_DTO -> "";
            case CSV_FORMAT -> {
                CsvFormatSpec spec = extractor.csvFormat() != null
                    ? extractor.csvFormat()
                    : CsvFormatSpec.defaultCsv();
                yield BuiltInResultFormatters.formatCsv(selection, spec);
            }
            case GROOVY_SCRIPT -> {
                if (extractor.scriptPath() == null) {
                    throw new IllegalStateException("Script path is missing for extractor: " + extractor.displayName());
                }
                String groovyPath = DataExtractorRegistry.getConfiguredGroovyPath();
                String updateKeyToken = DataExtractorRegistry.getUpdateKeyToken();
                GroovyRuntimeLocator.GroovyRuntimeInfo runtime = GroovyRuntimeLocator.resolveGroovy(groovyPath);
                if (!runtime.available()) {
                    ExtractorDescriptor.Kind fallback = BundledExtractorCatalog.resolvePureJavaFallbackKind(extractor.scriptPath());
                    if (fallback != null) {
                        yield extractBuiltInFallback(fallback, selection, updateKeyToken);
                    }
                }
                yield ScriptExtractorRunner.runGroovyScript(
                    extractor.scriptPath(),
                    selection,
                    groovyPath,
                    project,
                    updateKeyToken
                );
            }
            case JS_SCRIPT -> {
                if (extractor.scriptPath() == null) {
                    throw new IllegalStateException("Script path is missing for extractor: " + extractor.displayName());
                }
                yield ScriptExtractorRunner.runJsScript(extractor.scriptPath(), selection, project);
            }
        };
    }

    public static @NotNull String extractBuiltInFallback(@NotNull ExtractorDescriptor.Kind kind,
                                                         @NotNull ResultSelectionData selection,
                                                         @Nullable String updateKeyToken) {
        return switch (kind) {
            case BUILTIN_SQL_INSERT -> BuiltInResultFormatters.formatSqlInsert(selection);
            case BUILTIN_SQL_INSERT_MULTIROW -> BuiltInResultFormatters.formatSqlInsertMultirow(selection);
            case BUILTIN_SQL_UPDATE -> BuiltInResultFormatters.formatSqlUpdate(selection, updateKeyToken);
            case BUILTIN_SQL_DELETE -> BuiltInResultFormatters.formatSqlDelete(selection, updateKeyToken);
            case BUILTIN_JSON -> BuiltInResultFormatters.formatJson(selection);
            case BUILTIN_JSON_LINES -> BuiltInResultFormatters.formatJsonLines(selection);
            case BUILTIN_MARKDOWN -> BuiltInResultFormatters.formatMarkdown(selection);
            case BUILTIN_HTML -> BuiltInResultFormatters.formatHtml(selection);
            case BUILTIN_XML -> BuiltInResultFormatters.formatXml(selection);
            case BUILTIN_PRETTY -> BuiltInResultFormatters.formatPretty(selection);
            case BUILTIN_ONE_ROW -> BuiltInResultFormatters.formatOneRow(selection);
            default -> "";
        };
    }
}
