package com.baomidou.plugin.idea.mybatisx.highlight.validation;

import com.baomidou.plugin.idea.mybatisx.datasource.model.DataSourceProviderMode;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.ProjectMapperDataSourceService;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlDialect;
import com.baomidou.plugin.idea.mybatisx.highlight.SqlLanguageResolver;
import com.intellij.lang.annotation.AnnotationHolder;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiElement;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Shared helper for Java and Kotlin annotation SQL assembly, caret offset mapping,
 * and syntax + schema validation.
 * <p>
 * Tracks character-level mapping from concatenated/unescaped annotation text back to exact
 * document offsets. Contains zero {@code com.intellij.database.*} or {@code org.jetbrains.kotlin.*} imports.
 */
public final class AnnotationSqlValidationSupport {

    private static final String SCRIPT_OPEN_TAG = "<script>";
    private static final String SCRIPT_CLOSE_TAG = "</script>";

    private AnnotationSqlValidationSupport() {
    }

    public record Fragment(@NotNull PsiElement host,
                           @NotNull TextRange valueRange,
                           @NotNull String joinSuffix,
                           boolean unescape) {
        public Fragment(@NotNull PsiElement host, @NotNull TextRange valueRange, @NotNull String joinSuffix) {
            this(host, valueRange, joinSuffix, true);
        }
    }

    public record FragmentSpan(int docStart, int docEnd, int combinedStart, int combinedEnd) {
    }

    public record AssembledSql(
        @NotNull String combined,
        @NotNull List<Integer> docStarts,
        @NotNull List<Integer> docEnds,
        @NotNull List<FragmentSpan> fragmentSpans,
        int sliceStart,
        int sliceEnd,
        boolean isScript
    ) {
        public @NotNull String sliceText() {
            if (sliceStart >= sliceEnd) {
                return "";
            }
            return combined.substring(sliceStart, sliceEnd);
        }

        /**
         * Maps a host document offset into the sliced SQL / {@code <script>} XML body offset,
         * or returns {@code -1} if {@code hostOffset} falls outside every literal value range
         * or inside the {@code <script>} / {@code </script>} wrapper tags.
         */
        public int mapHostOffsetToSlice(int hostOffset) {
            int combinedOffset = -1;
            for (FragmentSpan span : fragmentSpans) {
                if (hostOffset < span.docStart() || hostOffset > span.docEnd()) {
                    continue;
                }
                if (span.combinedStart() == span.combinedEnd()) {
                    combinedOffset = span.combinedStart();
                    break;
                }
                combinedOffset = span.combinedEnd();
                for (int k = span.combinedStart(); k < span.combinedEnd(); k++) {
                    if (hostOffset <= docStarts.get(k)) {
                        combinedOffset = k;
                        break;
                    }
                    if (hostOffset < docEnds.get(k)) {
                        combinedOffset = k + 1;
                        break;
                    }
                }
                break;
            }
            if (combinedOffset < 0) {
                return -1;
            }
            if (isScript && (combinedOffset < sliceStart || combinedOffset > sliceEnd)) {
                return -1;
            }
            int rel = combinedOffset - sliceStart;
            int sliceLen = Math.max(0, sliceEnd - sliceStart);
            return Math.max(0, Math.min(rel, sliceLen));
        }
    }

    public static @NotNull AssembledSql assemble(@NotNull List<Fragment> fragments) {
        StringBuilder combined = new StringBuilder();
        List<Integer> docStarts = new ArrayList<>();
        List<Integer> docEnds = new ArrayList<>();
        List<FragmentSpan> fragmentSpans = new ArrayList<>(fragments.size());

        for (int i = 0; i < fragments.size(); i++) {
            Fragment fragment = fragments.get(i);
            String hostText = fragment.host().getText();
            int hostBase = fragment.host().getTextRange().getStartOffset();
            int start = Math.max(0, Math.min(fragment.valueRange().getStartOffset(), hostText.length()));
            int end = Math.max(start, Math.min(fragment.valueRange().getEndOffset(), hostText.length()));
            int combinedStart = combined.length();
            if (fragment.unescape()) {
                appendUnescaped(hostText, hostBase, start, end, combined, docStarts, docEnds);
            } else {
                appendRaw(hostText, hostBase, start, end, combined, docStarts, docEnds);
            }
            int combinedEnd = combined.length();
            fragmentSpans.add(new FragmentSpan(hostBase + start, hostBase + end, combinedStart, combinedEnd));
            if (i < fragments.size() - 1 && !fragment.joinSuffix().isEmpty()) {
                int anchor = hostBase + end;
                for (int j = 0; j < fragment.joinSuffix().length(); j++) {
                    combined.append(fragment.joinSuffix().charAt(j));
                    docStarts.add(anchor);
                    docEnds.add(anchor);
                }
            }
        }

        String text = combined.toString();
        int sliceStart = 0;
        int sliceEnd = text.length();
        boolean isScript = isScriptText(text);
        if (isScript) {
            int openIdx = text.indexOf(SCRIPT_OPEN_TAG);
            int closeIdx = text.lastIndexOf(SCRIPT_CLOSE_TAG);
            if (openIdx >= 0) {
                sliceStart = openIdx + SCRIPT_OPEN_TAG.length();
            }
            if (closeIdx >= sliceStart) {
                sliceEnd = closeIdx;
            }
        }

        return new AssembledSql(text, docStarts, docEnds, fragmentSpans, sliceStart, sliceEnd, isScript);
    }

    public static void validateAndAnnotate(@NotNull List<Fragment> fragments, @NotNull AnnotationHolder holder) {
        validateAndAnnotate(fragments, holder, null, null);
    }

    public static void validateAndAnnotate(@NotNull List<Fragment> fragments,
                                           @NotNull AnnotationHolder holder,
                                           @Nullable String filePath,
                                           @Nullable String statementId) {
        if (fragments.isEmpty()) {
            return;
        }
        AssembledSql assembled = assemble(fragments);
        if (assembled.combined().isBlank() || assembled.sliceStart() >= assembled.sliceEnd()) {
            return;
        }

        String sqlSlice = assembled.sliceText();
        Project project = fragments.get(0).host().getProject();
        ProjectMapperDataSourceService dsService = ProjectMapperDataSourceService.getInstance(project);
        DataSourceProviderMode mode = dsService != null ? dsService.getActiveProviderMode() : null;
        SqlDialect dialect = dsService != null
            ? dsService.resolveEffectiveDialect(filePath, statementId)
            : SqlLanguageResolver.resolveGlobalDialect();
        boolean runSchemaValidation = dsService != null
            && MybatisXmlSqlSyntaxAnnotator.shouldRunSchemaValidation(mode, SqlLanguageResolver.hasExternalSqlLanguage());
        SqlSchemaMetadata schemaMetadata = runSchemaValidation
            ? dsService.resolveEffectiveSchemaMetadata(filePath, statementId)
            : null;

        SqlLanguageResolver.ensureValidationRulesProviderRegistered();
        SqlSyntaxValidator.ValidationResult result = assembled.isScript()
            ? SqlSyntaxValidator.validateMybatisXmlStatementWithSchema(sqlSlice, dialect, null, schemaMetadata, project)
            : SqlSyntaxValidator.validateStatementWithSchema(sqlSlice, dialect, schemaMetadata, null, project);

        if (result.syntaxErrors().isEmpty() && result.schemaIssues().isEmpty()) {
            return;
        }

        int docLen = fragments.get(0).host().getContainingFile().getTextLength();
        for (SqlSyntaxError error : result.syntaxErrors()) {
            reportMappedError(holder, assembled, docLen, error.startOffset(), error.endOffset(), error.message());
        }
        for (SqlSchemaIssue issue : result.schemaIssues()) {
            reportMappedError(
                holder,
                assembled,
                docLen,
                issue.startOffset(),
                issue.endOffset(),
                MybatisXmlSqlSyntaxAnnotator.formatSchemaIssue(issue)
            );
        }
    }

    private static void reportMappedError(@NotNull AnnotationHolder holder,
                                          @NotNull AssembledSql assembled,
                                          int docLen,
                                          int sliceRelStart,
                                          int sliceRelEnd,
                                          @NotNull String message) {
        List<Integer> docStarts = assembled.docStarts();
        List<Integer> docEnds = assembled.docEnds();
        int totalMapped = docStarts.size();
        if (totalMapped == 0) {
            return;
        }
        int mapStartIdx = Math.max(0, Math.min(assembled.sliceStart() + sliceRelStart, totalMapped - 1));
        int mapEndIdx = Math.max(mapStartIdx + 1, Math.min(assembled.sliceStart() + sliceRelEnd, totalMapped));
        int minDoc = Integer.MAX_VALUE;
        int maxDoc = -1;
        for (int k = mapStartIdx; k < mapEndIdx; k++) {
            int s = docStarts.get(k);
            int e = docEnds.get(k);
            if (s < minDoc) {
                minDoc = s;
            }
            if (e > maxDoc) {
                maxDoc = e;
            }
        }
        if (minDoc == Integer.MAX_VALUE || maxDoc < minDoc) {
            return;
        }
        if (maxDoc == minDoc) {
            if (minDoc < docLen) {
                maxDoc = minDoc + 1;
            } else if (minDoc > 0) {
                minDoc -= 1;
            }
        }
        holder.newAnnotation(HighlightSeverity.ERROR, message)
            .range(new TextRange(minDoc, maxDoc))
            .create();
    }

    private static boolean isScriptText(@NotNull String text) {
        return text.trim().startsWith(SCRIPT_OPEN_TAG);
    }

    private static void appendRaw(@NotNull String hostText,
                                  int hostBase,
                                  int start,
                                  int end,
                                  @NotNull StringBuilder out,
                                  @NotNull List<Integer> docStarts,
                                  @NotNull List<Integer> docEnds) {
        for (int i = start; i < end; i++) {
            out.append(hostText.charAt(i));
            docStarts.add(hostBase + i);
            docEnds.add(hostBase + i + 1);
        }
    }

    private static void appendUnescaped(@NotNull String hostText,
                                        int hostBase,
                                        int start,
                                        int end,
                                        @NotNull StringBuilder out,
                                        @NotNull List<Integer> docStarts,
                                        @NotNull List<Integer> docEnds) {
        int i = start;
        while (i < end) {
            char c = hostText.charAt(i);
            if (c == '\\' && i + 1 < end) {
                char next = hostText.charAt(i + 1);
                if (next == '\n') {
                    i += 2;
                    continue;
                }
                if (next == '\r') {
                    i += (i + 2 < end && hostText.charAt(i + 2) == '\n') ? 3 : 2;
                    continue;
                }
                char decoded = switch (next) {
                    case 'n' -> '\n';
                    case 'r' -> '\r';
                    case 't' -> '\t';
                    case '"' -> '"';
                    case '\'' -> '\'';
                    case '\\' -> '\\';
                    case 's' -> ' ';
                    default -> 0;
                };
                if (decoded != 0) {
                    out.append(decoded);
                    docStarts.add(hostBase + i);
                    docEnds.add(hostBase + i + 2);
                    i += 2;
                    continue;
                }
            }
            out.append(c);
            docStarts.add(hostBase + i);
            docEnds.add(hostBase + i + 1);
            i++;
        }
    }
}
