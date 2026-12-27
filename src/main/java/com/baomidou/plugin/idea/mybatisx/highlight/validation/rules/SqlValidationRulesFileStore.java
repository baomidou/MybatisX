package com.baomidou.plugin.idea.mybatisx.highlight.validation.rules;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.engine.MiniJsonParser;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Pure Java store for the standalone global SQL validation rules JSON file
 * ({@code $APP_CONFIG$/mybatisx-sql-validation-rules.json}).
 * <p>
 * Keeps external file editing (IDE editor with JSON Schema or AI tools) as the single source of truth,
 * migrates legacy {@code validationRulesJson} strings safely without deleting the backup field,
 * and performs partial updates for basic {@code ignoreIdentifiers} / {@code ignorePropertyNames}
 * lists while preserving all advanced keys untouched.
 */
public final class SqlValidationRulesFileStore {

    public static final String FILE_NAME = "mybatisx-sql-validation-rules.json";

    public static final String MINIMAL_TEMPLATE_JSON = """
        {
          "dialects": {
          }
        }
        """;

    public static final String SAMPLE_MYSQL_JSON = """
        {
          "dialects": {
            "mysql": {
              "astRules": [
                { "node": "binaryOp", "operator": "COLLATE", "action": "skipRight" }
              ],
              "ignoreIdentifiers": [],
              "ignorePropertyNames": [],
              "excludeIdentifiers": [],
              "excludePropertyNames": [],
              "functionArgTokenRules": [
                {
                  "functions": ["CONVERT"],
                  "tokenPattern": "^(?:utf8mb4|utf8|latin1)(?:_[a-z0-9]+)*$"
                }
              ],
              "parserRewrites": [
                {
                  "name": "strip-example-hint",
                  "pattern": "/\\\\*\\\\+[^*]*\\\\*/",
                  "replacement": " ",
                  "action": "replace",
                  "skipCommentsAndStrings": false
                }
              ]
            }
          }
        }
        """;

    private static volatile @Nullable Path cachedPath;
    private static volatile @Nullable FileTime cachedMtime;
    private static volatile long cachedSize = -1L;
    private static volatile @Nullable String cachedContent;

    private SqlValidationRulesFileStore() {
    }

    /**
     * Reads the rules JSON file with lightweight mtime+size caching.
     * Returns {@code null} when the file does not exist or is blank.
     */
    public static @Nullable String readCached(@NotNull Path file) {
        try {
            if (!Files.isRegularFile(file)) {
                return null;
            }
            FileTime mtime = Files.getLastModifiedTime(file);
            long size = Files.size(file);
            if (file.equals(cachedPath) && mtime.equals(cachedMtime) && size == cachedSize) {
                return cachedContent;
            }
            String content = Files.readString(file, StandardCharsets.UTF_8);
            String normalized = content.isBlank() ? null : content;
            cachedPath = file;
            cachedMtime = mtime;
            cachedSize = size;
            cachedContent = normalized;
            return normalized;
        } catch (IOException ignored) {
            return null;
        }
    }

    public static void invalidateCache() {
        cachedPath = null;
        cachedMtime = null;
        cachedSize = -1L;
        cachedContent = null;
    }

    /**
     * Reads raw UTF-8 text from {@code file}, returning empty string when absent.
     */
    public static @NotNull String readRaw(@NotNull Path file) throws IOException {
        if (!Files.isRegularFile(file)) {
            return "";
        }
        return Files.readString(file, StandardCharsets.UTF_8);
    }

    /**
     * Writes raw JSON text to {@code file} atomically (with non-atomic fallback) and invalidates caches.
     */
    public static void writeRaw(@NotNull Path file, @NotNull String content) throws IOException {
        Path parent = file.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Path temp = file.resolveSibling(file.getFileName().toString() + ".tmp");
        String normalized = content.endsWith("\n") ? content : content + "\n";
        Files.writeString(temp, normalized, StandardCharsets.UTF_8);
        try {
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException ignored) {
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        }
        invalidateCache();
    }

    /**
     * Ensures {@code file} exists. If missing and {@code legacyJson} is non-blank, migrates the legacy
     * payload into {@code file}. Otherwise returns {@code false} without creating an empty file.
     */
    public static boolean migrateLegacyIfNeeded(@NotNull Path file, @Nullable String legacyJson) {
        if (legacyJson == null || legacyJson.isBlank()) {
            return false;
        }
        if (Files.isRegularFile(file)) {
            return false;
        }
        try {
            String formatted = formatIfValid(legacyJson);
            writeRaw(file, formatted);
            return true;
        } catch (IOException ignored) {
            return false;
        }
    }

    /**
     * Ensures {@code file} exists so the user can open it directly in the editor.
     */
    public static void ensureFileExists(@NotNull Path file, @Nullable String legacyJson) throws IOException {
        if (Files.isRegularFile(file)) {
            return;
        }
        if (legacyJson != null && !legacyJson.isBlank()) {
            writeRaw(file, formatIfValid(legacyJson));
        } else {
            writeRaw(file, MINIMAL_TEMPLATE_JSON);
        }
    }

    /**
     * Reads basic {@code ignoreIdentifiers} and {@code ignorePropertyNames} for every dialect key
     * present in {@code rawJson}. Returns empty map when blank or invalid.
     */
    @SuppressWarnings("unchecked")
    public static @NotNull Map<String, BasicIgnoreLists> readAllBasicIgnoreLists(@Nullable String rawJson) {
        Map<String, BasicIgnoreLists> result = new LinkedHashMap<>();
        if (rawJson == null || rawJson.isBlank()) {
            return result;
        }
        Object parsed;
        try {
            parsed = MiniJsonParser.parse(rawJson);
        } catch (RuntimeException ignored) {
            return result;
        }
        if (!(parsed instanceof Map<?, ?> rootRaw)) {
            return result;
        }
        Map<String, Object> dialectsMap = extractDialectsMap((Map<String, Object>) rootRaw);
        if (dialectsMap == null) {
            return result;
        }
        for (Map.Entry<String, Object> entry : dialectsMap.entrySet()) {
            String key = normalizeDialectKey(entry.getKey());
            if (key.isEmpty() || !(entry.getValue() instanceof Map<?, ?> bodyRaw)) {
                continue;
            }
            Map<String, Object> body = (Map<String, Object>) bodyRaw;
            List<String> ids = extractStringList(body.get("ignoreIdentifiers"));
            List<String> props = extractStringList(body.get("ignorePropertyNames"));
            if (!ids.isEmpty() || !props.isEmpty()) {
                result.put(key, new BasicIgnoreLists(ids, props));
            }
        }
        return result;
    }

    /**
     * Partially updates only {@code ignoreIdentifiers} and {@code ignorePropertyNames} for the
     * supplied dialect keys inside {@code rawJson}, preserving all other top-level keys, dialects,
     * and advanced rule sections ({@code astRules}, {@code functionArgTokenRules},
     * {@code parserRewrites}, {@code excludeIdentifiers}, {@code excludePropertyNames}, {@code disabled}).
     */
    @SuppressWarnings("unchecked")
    public static @NotNull String applyBasicIgnoreUpdates(@Nullable String rawJson,
                                                          @NotNull Map<String, BasicIgnoreLists> updates) {
        Map<String, Object> root = new LinkedHashMap<>();
        boolean hadShorthandRoot = false;
        if (rawJson != null && !rawJson.isBlank()) {
            Object parsed = MiniJsonParser.parse(rawJson);
            if (!(parsed instanceof Map<?, ?> parsedMap)) {
                throw new IllegalArgumentException("Rules JSON root must be a JSON object");
            }
            root.putAll((Map<String, Object>) parsedMap);
        }

        Map<String, Object> dialects;
        Object rawDialects = root.get("dialects");
        if (rawDialects instanceof Map<?, ?> existingDialects) {
            dialects = new LinkedHashMap<>((Map<String, Object>) existingDialects);
        } else if (rawDialects == null && containsRuleSectionKey(root)) {
            // Promote single-dialect shorthand root under "*" without losing existing rules.
            hadShorthandRoot = true;
            dialects = new LinkedHashMap<>();
            Map<String, Object> moved = new LinkedHashMap<>(root);
            root.clear();
            dialects.put("*", moved);
        } else if (rawDialects == null) {
            dialects = new LinkedHashMap<>();
        } else {
            throw new IllegalArgumentException("'dialects' must be a JSON object");
        }

        for (Map.Entry<String, BasicIgnoreLists> entry : updates.entrySet()) {
            String key = normalizeDialectKey(entry.getKey());
            if (key.isEmpty()) {
                continue;
            }
            BasicIgnoreLists lists = entry.getValue() == null ? BasicIgnoreLists.EMPTY : entry.getValue();
            Object existingObj = findEntryIgnoreCase(dialects, key);
            Map<String, Object> body;
            String actualKey = findKeyIgnoreCase(dialects, key);
            if (actualKey == null) {
                actualKey = key;
                body = new LinkedHashMap<>();
            } else if (existingObj instanceof Map<?, ?> existingBody) {
                body = new LinkedHashMap<>((Map<String, Object>) existingBody);
            } else {
                body = new LinkedHashMap<>();
            }

            List<String> normIds = normalizeTokenList(lists.ignoreIdentifiers());
            List<String> normProps = normalizeTokenList(lists.ignorePropertyNames());

            if (normIds.isEmpty()) {
                body.remove("ignoreIdentifiers");
            } else {
                body.put("ignoreIdentifiers", normIds);
            }
            if (normProps.isEmpty()) {
                body.remove("ignorePropertyNames");
            } else {
                body.put("ignorePropertyNames", normProps);
            }

            if (body.isEmpty()) {
                dialects.remove(actualKey);
            } else {
                dialects.put(actualKey, body);
            }
        }

        if (hadShorthandRoot || !dialects.isEmpty() || root.containsKey("dialects")) {
            root.put("dialects", dialects);
        } else {
            root.put("dialects", new LinkedHashMap<>());
        }
        return toPrettyJson(root) + "\n";
    }

    /**
     * Checks whether {@code rawJson} contains any substantive rule definitions beyond an empty
     * {@code {"dialects": {}}} wrapper.
     */
    @SuppressWarnings("unchecked")
    public static boolean hasMeaningfulRules(@Nullable String rawJson) {
        if (rawJson == null || rawJson.isBlank()) {
            return false;
        }
        try {
            Object parsed = MiniJsonParser.parse(rawJson);
            if (!(parsed instanceof Map<?, ?> rootRaw)) {
                return true;
            }
            Map<String, Object> dialects = extractDialectsMap((Map<String, Object>) rootRaw);
            if (dialects == null) {
                return true;
            }
            for (Object value : dialects.values()) {
                if (value instanceof Map<?, ?> body && !body.isEmpty()) {
                    return true;
                }
            }
            return false;
        } catch (RuntimeException ignored) {
            return true;
        }
    }

    public static @NotNull String formatIfValid(@NotNull String rawJson) {
        try {
            Object parsed = MiniJsonParser.parse(rawJson);
            return toPrettyJson(parsed) + "\n";
        } catch (RuntimeException ignored) {
            return rawJson.endsWith("\n") ? rawJson : rawJson + "\n";
        }
    }

    @SuppressWarnings("unchecked")
    private static @Nullable Map<String, Object> extractDialectsMap(@NotNull Map<String, Object> root) {
        Object dialectsRaw = root.get("dialects");
        if (dialectsRaw instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        if (dialectsRaw == null && containsRuleSectionKey(root)) {
            Map<String, Object> single = new LinkedHashMap<>();
            single.put("*", root);
            return single;
        }
        return dialectsRaw == null ? Map.of() : null;
    }

    private static boolean containsRuleSectionKey(@NotNull Map<String, Object> root) {
        return root.containsKey("astRules")
            || root.containsKey("ignoreIdentifiers")
            || root.containsKey("ignorePropertyNames")
            || root.containsKey("excludeIdentifiers")
            || root.containsKey("excludePropertyNames")
            || root.containsKey("functionArgTokenRules")
            || root.containsKey("parserRewrites")
            || root.containsKey("disabled");
    }

    private static @Nullable String findKeyIgnoreCase(@NotNull Map<String, Object> map, @NotNull String key) {
        for (String existing : map.keySet()) {
            if (existing != null && existing.trim().equalsIgnoreCase(key)) {
                return existing;
            }
        }
        return null;
    }

    private static @Nullable Object findEntryIgnoreCase(@NotNull Map<String, Object> map, @NotNull String key) {
        String match = findKeyIgnoreCase(map, key);
        return match == null ? null : map.get(match);
    }

    private static @NotNull List<String> extractStringList(@Nullable Object raw) {
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (Object item : list) {
            if (item instanceof String s) {
                String trimmed = s.trim();
                if (!trimmed.isEmpty()) {
                    out.add(trimmed);
                }
            }
        }
        return out;
    }

    public static @NotNull List<String> normalizeTokenList(@Nullable Collection<String> tokens) {
        if (tokens == null || tokens.isEmpty()) {
            return List.of();
        }
        Set<String> seen = new LinkedHashSet<>();
        for (String token : tokens) {
            if (token != null) {
                String trimmed = token.trim();
                if (!trimmed.isEmpty()) {
                    seen.add(trimmed);
                }
            }
        }
        return new ArrayList<>(seen);
    }

    public static @NotNull List<String> parseTokenInput(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        String[] parts = raw.split("[,\\r\\n;]+");
        List<String> out = new ArrayList<>();
        for (String part : parts) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                out.add(trimmed);
            }
        }
        return normalizeTokenList(out);
    }

    private static @NotNull String normalizeDialectKey(@Nullable String raw) {
        return raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
    }

    static @NotNull String toPrettyJson(@Nullable Object value) {
        StringBuilder sb = new StringBuilder();
        writeJson(sb, value, 0);
        return sb.toString();
    }

    private static void writeJson(@NotNull StringBuilder sb, @Nullable Object value, int indent) {
        if (value == null) {
            sb.append("null");
        } else if (value instanceof Boolean || value instanceof Number) {
            sb.append(value);
        } else if (value instanceof String s) {
            writeJsonString(sb, s);
        } else if (value instanceof Map<?, ?> map) {
            if (map.isEmpty()) {
                sb.append("{}");
                return;
            }
            sb.append("{\n");
            Iterator<? extends Map.Entry<?, ?>> it = map.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<?, ?> entry = it.next();
                appendIndent(sb, indent + 1);
                writeJsonString(sb, String.valueOf(entry.getKey()));
                sb.append(": ");
                writeJson(sb, entry.getValue(), indent + 1);
                if (it.hasNext()) {
                    sb.append(',');
                }
                sb.append('\n');
            }
            appendIndent(sb, indent);
            sb.append('}');
        } else if (value instanceof List<?> list) {
            if (list.isEmpty()) {
                sb.append("[]");
                return;
            }
            boolean allSimple = true;
            for (Object item : list) {
                if (item instanceof Map<?, ?> || item instanceof List<?>) {
                    allSimple = false;
                    break;
                }
            }
            if (allSimple && list.size() <= 8) {
                sb.append('[');
                for (int i = 0; i < list.size(); i++) {
                    if (i > 0) {
                        sb.append(", ");
                    }
                    writeJson(sb, list.get(i), indent);
                }
                sb.append(']');
                return;
            }
            sb.append("[\n");
            for (int i = 0; i < list.size(); i++) {
                appendIndent(sb, indent + 1);
                writeJson(sb, list.get(i), indent + 1);
                if (i + 1 < list.size()) {
                    sb.append(',');
                }
                sb.append('\n');
            }
            appendIndent(sb, indent);
            sb.append(']');
        } else {
            writeJsonString(sb, String.valueOf(value));
        }
    }

    private static void appendIndent(@NotNull StringBuilder sb, int level) {
        sb.append("  ".repeat(Math.max(0, level)));
    }

    private static void writeJsonString(@NotNull StringBuilder sb, @NotNull String s) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            switch (ch) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (ch < 0x20) {
                        sb.append(String.format(Locale.ROOT, "\\u%04x", (int) ch));
                    } else {
                        sb.append(ch);
                    }
                }
            }
        }
        sb.append('"');
    }

    public record BasicIgnoreLists(@NotNull List<String> ignoreIdentifiers,
                                   @NotNull List<String> ignorePropertyNames) {
        public static final BasicIgnoreLists EMPTY = new BasicIgnoreLists(List.of(), List.of());

        public boolean isEmpty() {
            return ignoreIdentifiers.isEmpty() && ignorePropertyNames.isEmpty();
        }
    }
}
