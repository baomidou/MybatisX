package com.baomidou.plugin.idea.mybatisx.sqlconvert.candidate;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.candidate.VariableCandidate.CandidateSource;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.engine.MiniJsonParser;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Merges candidate values across sources with deterministic priority and deduplication,
 * and handles collection multi-select toggle semantics.
 */
public final class CandidateMergeEngine {

    public static final int DEFAULT_MAX_CANDIDATES = 16;

    private CandidateMergeEngine() {
    }

    /**
     * Merges candidates in priority order: {@code PASTE -> HISTORY -> DB_RECENT -> PRESET},
     * deduplicating by exact trimmed value.
     */
    public static @NotNull List<VariableCandidate> merge(@Nullable List<String> pasteValues,
                                                         @Nullable List<String> historyValues,
                                                         @Nullable List<String> dbRecentValues,
                                                         @Nullable List<VariableCandidate> presets,
                                                         int maxTotal) {
        int cap = maxTotal > 0 ? maxTotal : DEFAULT_MAX_CANDIDATES;
        Map<String, VariableCandidate> merged = new LinkedHashMap<>();

        addRawList(merged, pasteValues, CandidateSource.PASTE, cap);
        addRawList(merged, historyValues, CandidateSource.HISTORY, cap);
        addRawList(merged, dbRecentValues, CandidateSource.DB_RECENT, cap);

        if (presets != null) {
            for (VariableCandidate preset : presets) {
                if (merged.size() >= cap) {
                    break;
                }
                String v = preset.value().trim();
                if (!v.isEmpty()) {
                    merged.putIfAbsent(v, preset);
                }
            }
        }
        return Collections.unmodifiableList(new ArrayList<>(merged.values()));
    }

    private static void addRawList(@NotNull Map<String, VariableCandidate> out,
                                   @Nullable List<String> rawValues,
                                   @NotNull CandidateSource source,
                                   int cap) {
        if (rawValues == null) {
            return;
        }
        for (String raw : rawValues) {
            if (out.size() >= cap) {
                break;
            }
            if (raw == null) {
                continue;
            }
            String trimmed = raw.trim();
            if (!trimmed.isEmpty()) {
                out.putIfAbsent(trimmed, VariableCandidate.of(trimmed, source));
            }
        }
    }

    /**
     * Checks whether {@code item} is currently present in a collection variable's raw text
     * (supporting both comma/newline separated values and JSON arrays).
     */
    public static boolean containsCollectionItem(@Nullable String currentRawText, @NotNull String item) {
        String target = item.trim();
        if (target.isEmpty() || currentRawText == null || currentRawText.isBlank()) {
            return false;
        }
        return parseScalarCollectionItems(currentRawText).contains(target);
    }

    /**
     * Toggles {@code item} inside a collection variable's raw text: removes it if already present,
     * otherwise appends it. Preserves JSON array formatting when the input was a JSON array.
     */
    public static @NotNull String toggleCollectionItem(@Nullable String currentRawText,
                                                       @NotNull String item,
                                                       @Nullable SqlVariableType elementType) {
        String target = item.trim();
        if (target.isEmpty()) {
            return currentRawText == null ? "" : currentRawText;
        }
        String trimmedCurrent = currentRawText == null ? "" : currentRawText.trim();
        boolean wasJsonArray = trimmedCurrent.startsWith("[") && trimmedCurrent.endsWith("]");

        Set<String> items = parseScalarCollectionItems(trimmedCurrent);
        if (items.contains(target)) {
            items.remove(target);
        } else {
            items.add(target);
        }

        if (items.isEmpty()) {
            return "";
        }
        if (wasJsonArray) {
            List<Object> jsonList = new ArrayList<>(items.size());
            for (String s : items) {
                if (elementType == SqlVariableType.NUMBER) {
                    Number n = MiniJsonParser.tryParseNumber(s);
                    jsonList.add(n != null ? n : s);
                } else if (elementType == SqlVariableType.BOOLEAN) {
                    jsonList.add(Boolean.parseBoolean(s));
                } else {
                    jsonList.add(s);
                }
            }
            return MiniJsonParser.toJson(jsonList);
        }
        return String.join(", ", items);
    }

    static @NotNull Set<String> parseScalarCollectionItems(@Nullable String rawText) {
        Set<String> items = new LinkedHashSet<>();
        if (rawText == null || rawText.isBlank()) {
            return items;
        }
        String trimmed = rawText.trim();
        if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
            try {
                Object parsed = MiniJsonParser.parse(trimmed);
                if (parsed instanceof List<?> list) {
                    for (Object elem : list) {
                        if (elem != null) {
                            String s = (elem instanceof Map<?, ?> || elem instanceof List<?>)
                                ? MiniJsonParser.toJson(elem)
                                : String.valueOf(elem).trim();
                            if (!s.isEmpty()) {
                                items.add(s);
                            }
                        }
                    }
                    return items;
                }
            } catch (MiniJsonParser.JsonParseException ignored) {
            }
        }
        String[] parts = trimmed.split("[,;\\r\\n]+");
        for (String part : parts) {
            String clean = part.trim();
            if (clean.length() >= 2
                && ((clean.startsWith("\"") && clean.endsWith("\""))
                || (clean.startsWith("'") && clean.endsWith("'")))) {
                clean = clean.substring(1, clean.length() - 1).trim();
            }
            if (!clean.isEmpty()) {
                items.add(clean);
            }
        }
        return items;
    }
}
