package com.baomidou.plugin.idea.mybatisx.highlight.validation;

import com.baomidou.plugin.idea.mybatisx.highlight.SqlLanguageResolver;
import com.intellij.lang.annotation.AnnotationHolder;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiElement;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * Shared helper for Java and Kotlin annotation SQL syntax annotators.
 * Tracks character-level mapping from concatenated/unescaped annotation text back to exact document offsets.
 */
public final class AnnotationSqlValidationSupport {

    private static final String SCRIPT_OPEN_TAG = "<script>";
    private static final String SCRIPT_CLOSE_TAG = "</script>";

    private AnnotationSqlValidationSupport() {
    }

    public record Fragment(@NotNull PsiElement host, @NotNull TextRange valueRange, @NotNull String joinSuffix) {
    }

    public static void validateAndAnnotate(@NotNull List<Fragment> fragments, @NotNull AnnotationHolder holder) {
        if (fragments.isEmpty()) {
            return;
        }
        StringBuilder combined = new StringBuilder();
        List<Integer> docStarts = new ArrayList<>();
        List<Integer> docEnds = new ArrayList<>();

        for (int i = 0; i < fragments.size(); i++) {
            Fragment fragment = fragments.get(i);
            String hostText = fragment.host().getText();
            int hostBase = fragment.host().getTextRange().getStartOffset();
            int start = Math.max(0, Math.min(fragment.valueRange().getStartOffset(), hostText.length()));
            int end = Math.max(start, Math.min(fragment.valueRange().getEndOffset(), hostText.length()));
            appendUnescaped(hostText, hostBase, start, end, combined, docStarts, docEnds);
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
        if (text.isBlank()) {
            return;
        }

        int sliceStart = 0;
        int sliceEnd = text.length();
        boolean isScript = isScriptText(text);
        if (isScript) {
            int openIdx = text.indexOf(SCRIPT_OPEN_TAG);
            int closeIdx = text.lastIndexOf(SCRIPT_CLOSE_TAG);
            if (openIdx >= 0) {
                sliceStart = openIdx + SCRIPT_OPEN_TAG.length();
            }
            if (closeIdx > sliceStart) {
                sliceEnd = closeIdx;
            }
        }

        if (sliceStart >= sliceEnd) {
            return;
        }

        String sqlSlice = text.substring(sliceStart, sliceEnd);
        com.intellij.openapi.project.Project project = fragments.get(0).host().getProject();
        List<SqlSyntaxError> errors = isScript
            ? SqlSyntaxValidator.validateMybatisXmlStatement(sqlSlice, SqlLanguageResolver.resolveGlobalDialect(), project)
            : SqlSyntaxValidator.validateStatement(sqlSlice, SqlLanguageResolver.resolveGlobalDialect(), project);

        if (errors.isEmpty()) {
            return;
        }

        int totalMapped = docStarts.size();
        for (SqlSyntaxError error : errors) {
            int mapStartIdx = Math.max(0, Math.min(sliceStart + error.startOffset(), totalMapped - 1));
            int mapEndIdx = Math.max(mapStartIdx + 1, Math.min(sliceStart + error.endOffset(), totalMapped));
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
                continue;
            }
            if (maxDoc == minDoc) {
                int docLen = fragments.get(0).host().getContainingFile().getTextLength();
                if (minDoc < docLen) {
                    maxDoc = minDoc + 1;
                } else if (minDoc > 0) {
                    minDoc -= 1;
                }
            }
            holder.newAnnotation(HighlightSeverity.ERROR, error.message())
                .range(new TextRange(minDoc, maxDoc))
                .create();
        }
    }

    private static boolean isScriptText(@NotNull String text) {
        return text.trim().startsWith(SCRIPT_OPEN_TAG);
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
