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
            case BUILTIN_SQL_UPDATE -> BuiltInResultFormatters.formatSqlUpdate(selection);
            case BUILTIN_WHERE_CLAUSE -> BuiltInResultFormatters.formatWhereClause(selection);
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
                yield ScriptExtractorRunner.runGroovyScript(
                    extractor.scriptPath(),
                    selection,
                    DataExtractorRegistry.getConfiguredGroovyPath(),
                    project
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
}
