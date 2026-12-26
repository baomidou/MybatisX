package com.baomidou.plugin.idea.mybatisx.dateparam;

import com.baomidou.plugin.idea.mybatisx.reference.HashMarkPlaceholderParser;
import com.baomidou.plugin.idea.mybatisx.reference.HashMarkPlaceholderParser.OptionSegment;
import com.baomidou.plugin.idea.mybatisx.reference.HashMarkPlaceholderParser.ParsedHashMark;
import com.intellij.openapi.util.TextRange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Pure-Java utility for rewriting {@code jdbcType=...} inside a MyBatis {@code #{...}} placeholder
 * while preserving all other options ({@code javaType}, {@code typeHandler}, {@code mode}, etc.).
 */
public final class DateParamPlaceholderRewriter {

    private DateParamPlaceholderRewriter() {
    }

    /**
     * Sets or updates {@code jdbcType=<targetJdbcType>} inside {@code placeholderText}
     * (e.g. {@code #{startTime}} -> {@code #{startTime, jdbcType=DATE}}).
     */
    public static @NotNull String setJdbcType(@NotNull String placeholderText, @NotNull String targetJdbcType) {
        if (!placeholderText.startsWith("#{") || !placeholderText.endsWith("}")) {
            return placeholderText;
        }
        ParsedHashMark parsed = HashMarkPlaceholderParser.parseSingle(
            placeholderText, 0, placeholderText.length() - 1
        );
        if (parsed == null) {
            return placeholderText;
        }
        OptionSegment existing = findOption(parsed.options(), "jdbcType");
        if (existing != null) {
            if (existing.valueRange() != null) {
                TextRange valRange = existing.valueRange();
                return placeholderText.substring(0, valRange.getStartOffset())
                    + targetJdbcType
                    + placeholderText.substring(valRange.getEndOffset());
            }
            int keyEnd = existing.keyRange().getEndOffset();
            int after = keyEnd;
            while (after < placeholderText.length() - 1
                && (Character.isWhitespace(placeholderText.charAt(after)) || placeholderText.charAt(after) == '=')) {
                after++;
            }
            return placeholderText.substring(0, keyEnd)
                + "=" + targetJdbcType
                + placeholderText.substring(after);
        }

        int closeIdx = placeholderText.length() - 1;
        int insertPos = closeIdx;
        while (insertPos > 2 && Character.isWhitespace(placeholderText.charAt(insertPos - 1))) {
            insertPos--;
        }
        String suffix = placeholderText.substring(insertPos);
        String prefix = placeholderText.substring(0, insertPos);
        if (prefix.endsWith(",")) {
            return prefix + " jdbcType=" + targetJdbcType + suffix;
        }
        return prefix + ", jdbcType=" + targetJdbcType + suffix;
    }

    /**
     * Removes the {@code jdbcType=...} option (and its separator comma) from {@code placeholderText}
     * (e.g. {@code #{startTime, jdbcType=DATE}} -> {@code #{startTime}}).
     */
    public static @NotNull String removeJdbcType(@NotNull String placeholderText) {
        if (!placeholderText.startsWith("#{") || !placeholderText.endsWith("}")) {
            return placeholderText;
        }
        ParsedHashMark parsed = HashMarkPlaceholderParser.parseSingle(
            placeholderText, 0, placeholderText.length() - 1
        );
        if (parsed == null) {
            return placeholderText;
        }
        OptionSegment existing = findOption(parsed.options(), "jdbcType");
        if (existing == null) {
            return placeholderText;
        }

        int segStart = existing.keyRange().getStartOffset();
        int segEnd = existing.valueRange() != null
            ? existing.valueRange().getEndOffset()
            : existing.keyRange().getEndOffset();
        // Include trailing '=' if value was empty
        if (existing.valueRange() == null) {
            while (segEnd < placeholderText.length() - 1
                && (Character.isWhitespace(placeholderText.charAt(segEnd)) || placeholderText.charAt(segEnd) == '=')) {
                segEnd++;
            }
        }

        // Expand backward to consume the preceding comma and spaces
        int left = segStart;
        while (left > 2 && Character.isWhitespace(placeholderText.charAt(left - 1))) {
            left--;
        }
        if (left > 2 && placeholderText.charAt(left - 1) == ',') {
            left--;
            while (left > 2 && Character.isWhitespace(placeholderText.charAt(left - 1))) {
                left--;
            }
            // Also trim whitespace right after the removed option up to the next comma or closing brace
            int right = segEnd;
            while (right < placeholderText.length() - 1 && Character.isWhitespace(placeholderText.charAt(right))) {
                right++;
            }
            return placeholderText.substring(0, left) + placeholderText.substring(right);
        }

        // Fallback: no preceding comma (malformed), try consuming trailing comma
        int right = segEnd;
        while (right < placeholderText.length() - 1 && Character.isWhitespace(placeholderText.charAt(right))) {
            right++;
        }
        if (right < placeholderText.length() - 1 && placeholderText.charAt(right) == ',') {
            right++;
            while (right < placeholderText.length() - 1 && Character.isWhitespace(placeholderText.charAt(right))) {
                right++;
            }
        }
        return placeholderText.substring(0, segStart) + placeholderText.substring(right);
    }

    public static @Nullable String getOptionValue(@NotNull List<OptionSegment> options, @NotNull String key) {
        OptionSegment seg = findOption(options, key);
        if (seg == null || seg.value() == null) {
            return null;
        }
        String trimmed = seg.value().trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static @Nullable OptionSegment findOption(@NotNull List<OptionSegment> options, @NotNull String key) {
        for (OptionSegment opt : options) {
            if (key.equalsIgnoreCase(opt.key())) {
                return opt;
            }
        }
        return null;
    }
}
