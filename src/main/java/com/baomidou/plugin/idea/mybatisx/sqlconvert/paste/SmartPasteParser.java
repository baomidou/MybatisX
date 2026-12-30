package com.baomidou.plugin.idea.mybatisx.sqlconvert.paste;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.engine.MiniJsonParser;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Fault-tolerant multi-format parser for text copied from web pages, Chrome DevTools,
 * Swagger/Apifox, URL query strings, tables (TSV), or plain key-value blocks.
 */
public final class SmartPasteParser {

    private static final Pattern KV_COLON_OR_EQUALS = Pattern.compile(
        "^\\s*[\"']?([^\"':=：\\t]{1,80}?)[\"']?\\s*[:=：]\\s*(.*?)\\s*,?\\s*$"
    );

    public enum FormatType {
        JSON_OBJECT,
        JSON_ARRAY,
        URL_QUERY,
        TSV_TABLE,
        KEY_VALUE_LINES,
        UNKNOWN
    }

    public record ParsedEntry(
        @NotNull String key,
        @Nullable String rawValue,
        boolean isNull,
        boolean isCollectionLike,
        @Nullable Boolean booleanHint,
        @Nullable Number numberHint
    ) {
    }

    public record ParseResult(
        @NotNull FormatType format,
        @NotNull List<ParsedEntry> entries,
        @NotNull Map<String, List<String>> extraCandidatesByKey
    ) {
        public static ParseResult empty() {
            return new ParseResult(FormatType.UNKNOWN, List.of(), Map.of());
        }

        public boolean isEmpty() {
            return entries.isEmpty();
        }
    }

    private SmartPasteParser() {
    }

    public static @NotNull ParseResult parse(@Nullable String rawText) {
        if (rawText == null || rawText.isBlank()) {
            return ParseResult.empty();
        }
        String trimmed = rawText.trim();

        // 1. JSON object or JSON array of objects
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            ParseResult jsonRes = tryParseJson(trimmed);
            if (!jsonRes.isEmpty()) {
                return jsonRes;
            }
        }

        // 2. URL or query string (single line)
        ParseResult urlRes = tryParseUrlOrQuery(trimmed);
        if (!urlRes.isEmpty()) {
            return urlRes;
        }

        // 3. Multi-row TSV table copied from web table / spreadsheet
        ParseResult tsvRes = tryParseTsvTable(trimmed);
        if (!tsvRes.isEmpty()) {
            return tsvRes;
        }

        // 4. Key-value lines (key: value / key：value / key = value / key\tvalue)
        ParseResult kvRes = tryParseKeyValueLines(trimmed);
        if (!kvRes.isEmpty()) {
            return kvRes;
        }

        return ParseResult.empty();
    }

    private static @NotNull ParseResult tryParseJson(@NotNull String text) {
        try {
            Object parsed = MiniJsonParser.parse(text);
            if (parsed instanceof Map<?, ?> map) {
                Map<String, Object> flat = new LinkedHashMap<>();
                flattenJson("", map, flat);
                List<ParsedEntry> entries = new ArrayList<>();
                for (Map.Entry<String, Object> e : flat.entrySet()) {
                    entries.add(toJsonEntry(e.getKey(), e.getValue()));
                }
                return new ParseResult(FormatType.JSON_OBJECT, Collections.unmodifiableList(entries), Map.of());
            }
            if (parsed instanceof List<?> list && !list.isEmpty()) {
                List<ParsedEntry> primaryEntries = new ArrayList<>();
                Map<String, LinkedHashSet<String>> extras = new LinkedHashMap<>();
                boolean firstSet = false;
                for (Object item : list) {
                    if (!(item instanceof Map<?, ?> rowMap)) {
                        continue;
                    }
                    Map<String, Object> flat = new LinkedHashMap<>();
                    flattenJson("", rowMap, flat);
                    if (!firstSet) {
                        for (Map.Entry<String, Object> e : flat.entrySet()) {
                            primaryEntries.add(toJsonEntry(e.getKey(), e.getValue()));
                            if (e.getValue() != null && !(e.getValue() instanceof Map<?, ?>)) {
                                extras.computeIfAbsent(e.getKey(), k -> new LinkedHashSet<>())
                                    .add(stringifyJsonVal(e.getValue()));
                            }
                        }
                        firstSet = true;
                    } else {
                        for (Map.Entry<String, Object> e : flat.entrySet()) {
                            if (e.getValue() != null && !(e.getValue() instanceof Map<?, ?>)) {
                                extras.computeIfAbsent(e.getKey(), k -> new LinkedHashSet<>())
                                    .add(stringifyJsonVal(e.getValue()));
                            }
                        }
                    }
                }
                if (!primaryEntries.isEmpty()) {
                    return new ParseResult(
                        FormatType.JSON_ARRAY,
                        Collections.unmodifiableList(primaryEntries),
                        freezeSets(extras)
                    );
                }
            }
        } catch (MiniJsonParser.JsonParseException ignored) {
        }
        return ParseResult.empty();
    }

    private static @NotNull ParsedEntry toJsonEntry(@NotNull String key, @Nullable Object val) {
        if (val == null) {
            return new ParsedEntry(key, null, true, false, null, null);
        }
        if (val instanceof List<?> || val instanceof Map<?, ?>) {
            return new ParsedEntry(key, MiniJsonParser.toJson(val), false, true, null, null);
        }
        if (val instanceof Boolean b) {
            return new ParsedEntry(key, String.valueOf(b), false, false, b, null);
        }
        if (val instanceof Number n) {
            return new ParsedEntry(key, String.valueOf(n), false, false, null, n);
        }
        return new ParsedEntry(key, String.valueOf(val), false, false, null, null);
    }

    private static @NotNull String stringifyJsonVal(@NotNull Object val) {
        if (val instanceof List<?> || val instanceof Map<?, ?>) {
            return MiniJsonParser.toJson(val);
        }
        return String.valueOf(val);
    }

    private static void flattenJson(@NotNull String prefix,
                                    @NotNull Map<?, ?> map,
                                    @NotNull Map<String, Object> out) {
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            String key = String.valueOf(entry.getKey());
            String fullKey = prefix.isEmpty() ? key : prefix + "." + key;
            Object val = entry.getValue();
            if (val instanceof Map<?, ?> nested && !nested.isEmpty()) {
                flattenJson(fullKey, nested, out);
            } else {
                out.put(fullKey, val);
            }
        }
    }

    private static @NotNull ParseResult tryParseUrlOrQuery(@NotNull String text) {
        if (text.contains("\n") || text.contains("\r")) {
            return ParseResult.empty();
        }
        String queryPart = null;
        int qIdx = text.indexOf('?');
        if (qIdx >= 0 && qIdx + 1 < text.length()) {
            queryPart = text.substring(qIdx + 1);
        } else if (text.contains("=") && (text.contains("&") || !text.contains(" "))) {
            // Avoid mistaking `key = value` with spaces for URL query string
            if (!text.contains(" = ") && !text.contains(": ")) {
                queryPart = text;
            }
        }
        if (queryPart == null || queryPart.isBlank()) {
            return ParseResult.empty();
        }
        int hashIdx = queryPart.indexOf('#');
        if (hashIdx >= 0) {
            queryPart = queryPart.substring(0, hashIdx);
        }
        String[] pairs = queryPart.split("&");
        Map<String, List<String>> grouped = new LinkedHashMap<>();
        for (String pair : pairs) {
            int eq = pair.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String k = safeUrlDecode(pair.substring(0, eq)).trim();
            String v = safeUrlDecode(pair.substring(eq + 1)).trim();
            if (k.isEmpty()) {
                continue;
            }
            grouped.computeIfAbsent(k, x -> new ArrayList<>()).add(v);
        }
        if (grouped.isEmpty()) {
            return ParseResult.empty();
        }
        List<ParsedEntry> entries = new ArrayList<>();
        for (Map.Entry<String, List<String>> e : grouped.entrySet()) {
            List<String> vals = e.getValue();
            if (vals.size() > 1) {
                entries.add(new ParsedEntry(e.getKey(), String.join(", ", vals), false, true, null, null));
            } else {
                entries.add(buildScalarEntry(e.getKey(), vals.get(0)));
            }
        }
        return new ParseResult(FormatType.URL_QUERY, Collections.unmodifiableList(entries), Map.of());
    }

    private static @NotNull ParseResult tryParseTsvTable(@NotNull String text) {
        String[] rawLines = text.split("\\r?\\n");
        List<String> lines = new ArrayList<>();
        for (String line : rawLines) {
            if (!line.isBlank()) {
                lines.add(line);
            }
        }
        if (lines.size() < 2 || !lines.get(0).contains("\t")) {
            return ParseResult.empty();
        }
        String[] headers = lines.get(0).split("\t", -1);
        if (headers.length < 2) {
            return ParseResult.empty();
        }
        // Distinguish 2-column vertical KV list (`key1\tval1\nkey2\tval2`) from horizontal TSV table:
        // If exactly 2 columns and row 1..N look like different keys with 2 cells each, let KV parser handle it
        // unless header row looks like identifier column names AND there are >= 3 columns.
        if (headers.length == 2 && lines.size() >= 2 && looksLikeVerticalKeyValue(lines)) {
            return ParseResult.empty();
        }

        String[] firstData = lines.get(1).split("\t", -1);
        if (firstData.length < 2) {
            return ParseResult.empty();
        }
        List<ParsedEntry> entries = new ArrayList<>();
        Map<String, LinkedHashSet<String>> extras = new LinkedHashMap<>();
        int cols = Math.min(headers.length, firstData.length);
        for (int c = 0; c < cols; c++) {
            String h = unquote(headers[c].trim());
            if (h.isEmpty()) {
                continue;
            }
            String v = unquote(firstData[c].trim());
            entries.add(buildScalarEntry(h, v));
            if (!v.isEmpty() && !"null".equalsIgnoreCase(v)) {
                extras.computeIfAbsent(h, k -> new LinkedHashSet<>()).add(v);
            }
        }
        for (int r = 2; r < lines.size(); r++) {
            String[] row = lines.get(r).split("\t", -1);
            int limit = Math.min(headers.length, row.length);
            for (int c = 0; c < limit; c++) {
                String h = unquote(headers[c].trim());
                String v = unquote(row[c].trim());
                if (!h.isEmpty() && !v.isEmpty() && !"null".equalsIgnoreCase(v)) {
                    extras.computeIfAbsent(h, k -> new LinkedHashSet<>()).add(v);
                }
            }
        }
        return entries.isEmpty()
            ? ParseResult.empty()
            : new ParseResult(FormatType.TSV_TABLE, Collections.unmodifiableList(entries), freezeSets(extras));
    }

    private static boolean looksLikeVerticalKeyValue(@NotNull List<String> lines) {
        for (String line : lines) {
            String[] parts = line.split("\t", -1);
            if (parts.length != 2) {
                return false;
            }
        }
        // If line 0 col 1 contains digits or looks like a data value (not a simple identifier header), it's vertical KV
        String[] first = lines.get(0).split("\t", -1);
        String secondCell = first[1].trim();
        return secondCell.matches(".*\\d.*") || secondCell.contains("-") || secondCell.contains("/");
    }

    private static @NotNull ParseResult tryParseKeyValueLines(@NotNull String text) {
        String[] lines = text.split("\\r?\\n");
        List<ParsedEntry> entries = new ArrayList<>();
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty() || trimmed.equals("{") || trimmed.equals("}")) {
                continue;
            }
            // Tab-separated 2-column line: `warehouseNo\tWH01`
            if (trimmed.contains("\t")) {
                String[] parts = trimmed.split("\t+", 2);
                if (parts.length == 2) {
                    String k = unquote(parts[0].trim());
                    String v = unquote(parts[1].trim());
                    if (!k.isEmpty()) {
                        entries.add(buildScalarEntry(k, v));
                        continue;
                    }
                }
            }
            Matcher m = KV_COLON_OR_EQUALS.matcher(trimmed);
            if (m.matches()) {
                String k = unquote(m.group(1).trim());
                String rawVal = m.group(2).trim();
                if (!k.isEmpty() && !k.startsWith("//") && !k.startsWith("#")) {
                    // Check if value itself is a JSON array like ["A", "B"]
                    if (rawVal.startsWith("[") && rawVal.endsWith("]")) {
                        entries.add(new ParsedEntry(k, rawVal, false, true, null, null));
                    } else {
                        entries.add(buildScalarEntry(k, unquote(rawVal)));
                    }
                }
            }
        }
        return entries.isEmpty()
            ? ParseResult.empty()
            : new ParseResult(FormatType.KEY_VALUE_LINES, Collections.unmodifiableList(entries), Map.of());
    }

    private static @NotNull ParsedEntry buildScalarEntry(@NotNull String key, @NotNull String val) {
        if ("null".equalsIgnoreCase(val) || "<null>".equalsIgnoreCase(val)) {
            return new ParsedEntry(key, null, true, false, null, null);
        }
        if ("true".equalsIgnoreCase(val) || "false".equalsIgnoreCase(val)) {
            return new ParsedEntry(key, val.toLowerCase(), false, false, Boolean.parseBoolean(val), null);
        }
        Number num = MiniJsonParser.tryParseNumber(val);
        return new ParsedEntry(key, val, false, false, null, num);
    }

    private static @NotNull String unquote(@NotNull String s) {
        if (s.length() >= 2) {
            char first = s.charAt(0);
            char last = s.charAt(s.length() - 1);
            if ((first == '"' && last == '"') || (first == '\'' && last == '\'')) {
                return s.substring(1, s.length() - 1);
            }
        }
        return s;
    }

    private static @NotNull String safeUrlDecode(@NotNull String s) {
        try {
            return URLDecoder.decode(s, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException ex) {
            return s;
        }
    }

    private static @NotNull Map<String, List<String>> freezeSets(@NotNull Map<String, LinkedHashSet<String>> map) {
        Map<String, List<String>> out = new LinkedHashMap<>();
        for (Map.Entry<String, LinkedHashSet<String>> e : map.entrySet()) {
            if (!e.getValue().isEmpty()) {
                out.put(e.getKey(), Collections.unmodifiableList(new ArrayList<>(e.getValue())));
            }
        }
        return Collections.unmodifiableMap(out);
    }
}
