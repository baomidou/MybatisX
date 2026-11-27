package com.baomidou.plugin.idea.mybatisx.format.config;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Zero-dependency parser for YAML and JSON configuration files.
 * <p>
 * Supports nested maps, dotted keys (e.g. {@code customDialects.gaussdb.extends}),
 * YAML block/flow lists, single/double quoted strings with escapes, and quote-aware comment stripping.
 */
public final class StructuredConfigParser {
    private StructuredConfigParser() {
    }

    public static Map<String, Object> parseJson(String text) {
        if (text == null || text.isBlank()) {
            return new LinkedHashMap<>();
        }
        JsonParser parser = new JsonParser(text);
        Object root = parser.parseRoot();
        if (!(root instanceof Map<?, ?>)) {
            throw new ConfigValidationException("", "JSON root must be an object");
        }
        return normalizeMap((Map<?, ?>) root);
    }

    public static Map<String, Object> parseYaml(String text) {
        if (text == null || text.isBlank()) {
            return new LinkedHashMap<>();
        }
        List<YamlLine> lines = preprocessYamlLines(text);
        if (lines.isEmpty()) {
            return new LinkedHashMap<>();
        }
        YamlParser parser = new YamlParser(lines);
        Object root = parser.parseDocument();
        if (root == null) {
            return new LinkedHashMap<>();
        }
        if (!(root instanceof Map<?, ?>)) {
            throw new ConfigValidationException("", "YAML root must be a mapping");
        }
        return normalizeMap((Map<?, ?>) root);
    }

    public static Map<String, Object> parseAuto(String text, String fileNameHint) {
        if (text == null || text.isBlank()) {
            return new LinkedHashMap<>();
        }
        String hint = fileNameHint == null ? "" : fileNameHint.toLowerCase();
        String trimmed = stripBom(text).trim();
        if (hint.endsWith(".json") || trimmed.startsWith("{")) {
            return parseJson(trimmed);
        }
        return parseYaml(text);
    }

    private static Map<String, Object> normalizeMap(Map<?, ?> raw) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : raw.entrySet()) {
            if (entry.getKey() == null) {
                continue;
            }
            String key = String.valueOf(entry.getKey()).trim();
            Object val = entry.getValue();
            if (val instanceof Map<?, ?>) {
                val = normalizeMap((Map<?, ?>) val);
            }
            insertDotted(result, key, val);
        }
        return result;
    }

    @SuppressWarnings("unchecked")
    private static void insertDotted(Map<String, Object> target, String key, Object value) {
        int dot = key.indexOf('.');
        if (dot <= 0) {
            if (value instanceof Map<?, ?> && target.get(key) instanceof Map<?, ?>) {
                Map<String, Object> merged = new LinkedHashMap<>((Map<String, Object>) target.get(key));
                merged.putAll((Map<String, Object>) value);
                target.put(key, merged);
            } else {
                target.put(key, value);
            }
            return;
        }
        String head = key.substring(0, dot).trim();
        String tail = key.substring(dot + 1).trim();
        Object child = target.computeIfAbsent(head, k -> new LinkedHashMap<String, Object>());
        if (!(child instanceof Map<?, ?>)) {
            child = new LinkedHashMap<String, Object>();
            target.put(head, child);
        }
        insertDotted((Map<String, Object>) child, tail, value);
    }

    private static String stripBom(String text) {
        return (!text.isEmpty() && text.charAt(0) == '\uFEFF') ? text.substring(1) : text;
    }

    // -------------------------------------------------------------------------
    // JSON recursive-descent parser (supports //, /* */ comments & trailing commas)
    // -------------------------------------------------------------------------

    private static final class JsonParser {
        private final String src;
        private int pos;

        JsonParser(String src) {
            this.src = stripBom(src);
        }

        Object parseRoot() {
            skipWhitespaceAndComments();
            if (pos >= src.length()) {
                return new LinkedHashMap<>();
            }
            Object val = parseValue();
            skipWhitespaceAndComments();
            if (pos < src.length()) {
                throw new ConfigValidationException("", "Unexpected trailing token in JSON at index " + pos);
            }
            return val;
        }

        private Object parseValue() {
            skipWhitespaceAndComments();
            if (pos >= src.length()) {
                throw new ConfigValidationException("", "Unexpected end of JSON input");
            }
            char c = src.charAt(pos);
            switch (c) {
                case '{':
                    return parseObject();
                case '[':
                    return parseArray();
                case '"':
                    return parseString();
                case 't':
                case 'f':
                    return parseBoolean();
                case 'n':
                    return parseNull();
                default:
                    if (c == '-' || (c >= '0' && c <= '9')) {
                        return parseNumber();
                    }
                    throw new ConfigValidationException("", "Unexpected character '" + c + "' at index " + pos);
            }
        }

        private Map<String, Object> parseObject() {
            expect('{');
            Map<String, Object> map = new LinkedHashMap<>();
            skipWhitespaceAndComments();
            if (peek('}')) {
                pos++;
                return map;
            }
            while (pos < src.length()) {
                skipWhitespaceAndComments();
                if (peek('}')) {
                    pos++;
                    return map;
                }
                if (src.charAt(pos) != '"') {
                    throw new ConfigValidationException("", "Expected string key in JSON object at index " + pos);
                }
                String key = parseString();
                skipWhitespaceAndComments();
                expect(':');
                Object val = parseValue();
                map.put(key, val);
                skipWhitespaceAndComments();
                if (peek(',')) {
                    pos++;
                    continue;
                }
                if (peek('}')) {
                    pos++;
                    return map;
                }
                throw new ConfigValidationException("", "Expected ',' or '}' in JSON object at index " + pos);
            }
            throw new ConfigValidationException("", "Unterminated JSON object");
        }

        private List<Object> parseArray() {
            expect('[');
            List<Object> list = new ArrayList<>();
            skipWhitespaceAndComments();
            if (peek(']')) {
                pos++;
                return list;
            }
            while (pos < src.length()) {
                skipWhitespaceAndComments();
                if (peek(']')) {
                    pos++;
                    return list;
                }
                list.add(parseValue());
                skipWhitespaceAndComments();
                if (peek(',')) {
                    pos++;
                    continue;
                }
                if (peek(']')) {
                    pos++;
                    return list;
                }
                throw new ConfigValidationException("", "Expected ',' or ']' in JSON array at index " + pos);
            }
            throw new ConfigValidationException("", "Unterminated JSON array");
        }

        private String parseString() {
            expect('"');
            StringBuilder sb = new StringBuilder();
            while (pos < src.length()) {
                char c = src.charAt(pos++);
                if (c == '"') {
                    return sb.toString();
                }
                if (c == '\\') {
                    if (pos >= src.length()) {
                        throw new ConfigValidationException("", "Unterminated escape sequence in JSON string");
                    }
                    char esc = src.charAt(pos++);
                    switch (esc) {
                        case '"':
                        case '\\':
                        case '/':
                            sb.append(esc);
                            break;
                        case 'b':
                            sb.append('\b');
                            break;
                        case 'f':
                            sb.append('\f');
                            break;
                        case 'n':
                            sb.append('\n');
                            break;
                        case 'r':
                            sb.append('\r');
                            break;
                        case 't':
                            sb.append('\t');
                            break;
                        case 'u':
                            if (pos + 4 > src.length()) {
                                throw new ConfigValidationException("", "Invalid unicode escape in JSON string");
                            }
                            String hex = src.substring(pos, pos + 4);
                            pos += 4;
                            sb.append((char) Integer.parseInt(hex, 16));
                            break;
                        default:
                            throw new ConfigValidationException("", "Invalid escape '\\" + esc + "' in JSON string");
                    }
                } else {
                    sb.append(c);
                }
            }
            throw new ConfigValidationException("", "Unterminated JSON string");
        }

        private Object parseBoolean() {
            if (src.startsWith("true", pos)) {
                pos += 4;
                return Boolean.TRUE;
            }
            if (src.startsWith("false", pos)) {
                pos += 5;
                return Boolean.FALSE;
            }
            throw new ConfigValidationException("", "Invalid boolean literal at index " + pos);
        }

        private Object parseNull() {
            if (src.startsWith("null", pos)) {
                pos += 4;
                return null;
            }
            throw new ConfigValidationException("", "Invalid null literal at index " + pos);
        }

        private Number parseNumber() {
            int start = pos;
            if (src.charAt(pos) == '-') {
                pos++;
            }
            while (pos < src.length() && Character.isDigit(src.charAt(pos))) {
                pos++;
            }
            boolean isFloat = false;
            if (pos < src.length() && src.charAt(pos) == '.') {
                isFloat = true;
                pos++;
                while (pos < src.length() && Character.isDigit(src.charAt(pos))) {
                    pos++;
                }
            }
            if (pos < src.length() && (src.charAt(pos) == 'e' || src.charAt(pos) == 'E')) {
                isFloat = true;
                pos++;
                if (pos < src.length() && (src.charAt(pos) == '+' || src.charAt(pos) == '-')) {
                    pos++;
                }
                while (pos < src.length() && Character.isDigit(src.charAt(pos))) {
                    pos++;
                }
            }
            String num = src.substring(start, pos);
            try {
                if (isFloat) {
                    return Double.parseDouble(num);
                }
                long l = Long.parseLong(num);
                if (l >= Integer.MIN_VALUE && l <= Integer.MAX_VALUE) {
                    return (int) l;
                }
                return l;
            } catch (NumberFormatException ex) {
                throw new ConfigValidationException("", "Invalid number literal: " + num, ex);
            }
        }

        private void skipWhitespaceAndComments() {
            while (pos < src.length()) {
                char c = src.charAt(pos);
                if (Character.isWhitespace(c)) {
                    pos++;
                } else if (c == '/' && pos + 1 < src.length() && src.charAt(pos + 1) == '/') {
                    pos += 2;
                    while (pos < src.length() && src.charAt(pos) != '\n') {
                        pos++;
                    }
                } else if (c == '/' && pos + 1 < src.length() && src.charAt(pos + 1) == '*') {
                    pos += 2;
                    int end = src.indexOf("*/", pos);
                    if (end < 0) {
                        pos = src.length();
                    } else {
                        pos = end + 2;
                    }
                } else {
                    break;
                }
            }
        }

        private boolean peek(char expected) {
            return pos < src.length() && src.charAt(pos) == expected;
        }

        private void expect(char expected) {
            if (pos >= src.length() || src.charAt(pos) != expected) {
                throw new ConfigValidationException("", "Expected '" + expected + "' at index " + pos);
            }
            pos++;
        }
    }

    // -------------------------------------------------------------------------
    // Indentation-aware YAML parser
    // -------------------------------------------------------------------------

    private static final class YamlLine {
        private final int lineNo;
        private final int indent;
        private final String content;

        YamlLine(int lineNo, int indent, String content) {
            this.lineNo = lineNo;
            this.indent = indent;
            this.content = content;
        }

        int lineNo() {
            return lineNo;
        }

        int indent() {
            return indent;
        }

        String content() {
            return content;
        }
    }

    private static List<YamlLine> preprocessYamlLines(String raw) {
        String clean = stripBom(raw);
        String[] split = clean.split("\\r?\\n", -1);
        List<YamlLine> result = new ArrayList<>();
        for (int i = 0; i < split.length; i++) {
            String line = split[i];
            int indent = 0;
            while (indent < line.length() && line.charAt(indent) == ' ') {
                indent++;
            }
            if (indent < line.length() && line.charAt(indent) == '\t') {
                throw new ConfigValidationException("", "Tabs are not allowed for YAML indentation on line " + (i + 1));
            }
            String stripped = stripYamlComment(line.substring(indent)).trim();
            if (stripped.isEmpty() || stripped.equals("---") || stripped.equals("...")) {
                continue;
            }
            result.add(new YamlLine(i + 1, indent, stripped));
        }
        return result;
    }

    private static String stripYamlComment(String text) {
        boolean inSingle = false;
        boolean inDouble = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\'' && !inDouble) {
                if (inSingle && i + 1 < text.length() && text.charAt(i + 1) == '\'') {
                    i++;
                    continue;
                }
                inSingle = !inSingle;
            } else if (c == '"' && !inSingle) {
                if (inDouble && isEscaped(text, i)) {
                    continue;
                }
                inDouble = !inDouble;
            } else if (c == '#' && !inSingle && !inDouble) {
                if (i == 0 || Character.isWhitespace(text.charAt(i - 1))) {
                    return text.substring(0, i);
                }
            }
        }
        return text;
    }

    private static boolean isEscaped(String s, int index) {
        int backslashes = 0;
        for (int i = index - 1; i >= 0 && s.charAt(i) == '\\'; i--) {
            backslashes++;
        }
        return (backslashes % 2) == 1;
    }

    private static final class YamlParser {
        private final List<YamlLine> lines;
        private int idx;

        YamlParser(List<YamlLine> lines) {
            this.lines = lines;
        }

        Object parseDocument() {
            if (idx >= lines.size()) {
                return null;
            }
            YamlLine first = lines.get(idx);
            if (isSequenceItem(first.content())) {
                return parseSequence(first.indent());
            }
            return parseMapping(first.indent());
        }

        private Map<String, Object> parseMapping(int expectedIndent) {
            Map<String, Object> map = new LinkedHashMap<>();
            while (idx < lines.size()) {
                YamlLine line = lines.get(idx);
                if (line.indent() < expectedIndent) {
                    break;
                }
                if (line.indent() > expectedIndent) {
                    throw new ConfigValidationException("", "Unexpected YAML indentation on line " + line.lineNo());
                }
                if (isSequenceItem(line.content())) {
                    break;
                }
                int colon = findMappingColon(line.content());
                if (colon < 0) {
                    throw new ConfigValidationException("", "Expected 'key: value' on YAML line " + line.lineNo() + ": " + line.content());
                }
                String rawKey = line.content().substring(0, colon).trim();
                String key = unquoteScalar(rawKey);
                String rest = line.content().substring(colon + 1).trim();
                idx++;

                if (rest.isEmpty()) {
                    if (idx < lines.size()) {
                        YamlLine next = lines.get(idx);
                        if (next.indent() > expectedIndent) {
                            if (isSequenceItem(next.content())) {
                                map.put(key, parseSequence(next.indent()));
                            } else {
                                map.put(key, parseMapping(next.indent()));
                            }
                            continue;
                        }
                        if (next.indent() == expectedIndent && isSequenceItem(next.content())) {
                            // Support YAML sequences aligned at the parent key's indentation column.
                            map.put(key, parseSequence(next.indent()));
                            continue;
                        }
                    }
                    map.put(key, new LinkedHashMap<>());
                } else {
                    map.put(key, parseInlineValue(rest));
                }
            }
            return map;
        }

        private List<Object> parseSequence(int expectedIndent) {
            List<Object> list = new ArrayList<>();
            while (idx < lines.size()) {
                YamlLine line = lines.get(idx);
                if (line.indent() < expectedIndent || !isSequenceItem(line.content())) {
                    break;
                }
                if (line.indent() > expectedIndent) {
                    throw new ConfigValidationException("", "Unexpected sequence indentation on YAML line " + line.lineNo());
                }
                String afterDash = line.content().length() == 1 ? "" : line.content().substring(1).trim();
                idx++;
                if (afterDash.isEmpty()) {
                    if (idx < lines.size() && lines.get(idx).indent() > expectedIndent) {
                        YamlLine next = lines.get(idx);
                        list.add(isSequenceItem(next.content())
                            ? parseSequence(next.indent())
                            : parseMapping(next.indent()));
                    } else {
                        list.add(null);
                    }
                } else {
                    int colon = findMappingColon(afterDash);
                    if (colon > 0) {
                        Map<String, Object> itemMap = new LinkedHashMap<>();
                        String k = unquoteScalar(afterDash.substring(0, colon).trim());
                        String v = afterDash.substring(colon + 1).trim();
                        itemMap.put(k, v.isEmpty() ? null : parseInlineValue(v));
                        if (idx < lines.size() && lines.get(idx).indent() > expectedIndent) {
                            Map<String, Object> tail = parseMapping(lines.get(idx).indent());
                            itemMap.putAll(tail);
                        }
                        list.add(itemMap);
                    } else {
                        list.add(parseInlineValue(afterDash));
                    }
                }
            }
            return list;
        }

        private static boolean isSequenceItem(String content) {
            return content.equals("-") || content.startsWith("- ");
        }

        private static int findMappingColon(String content) {
            boolean inSingle = false;
            boolean inDouble = false;
            for (int i = 0; i < content.length(); i++) {
                char c = content.charAt(i);
                if (c == '\'' && !inDouble) {
                    if (inSingle && i + 1 < content.length() && content.charAt(i + 1) == '\'') {
                        i++;
                        continue;
                    }
                    inSingle = !inSingle;
                } else if (c == '"' && !inSingle) {
                    if (inDouble && isEscaped(content, i)) {
                        continue;
                    }
                    inDouble = !inDouble;
                } else if (c == ':' && !inSingle && !inDouble) {
                    if (i + 1 == content.length() || Character.isWhitespace(content.charAt(i + 1))) {
                        return i;
                    }
                }
            }
            return -1;
        }

        private static Object parseInlineValue(String raw) {
            String trimmed = raw.trim();
            if (trimmed.isEmpty()) {
                return null;
            }
            if ((trimmed.startsWith("[") && trimmed.endsWith("]"))
                || (trimmed.startsWith("{") && trimmed.endsWith("}"))) {
                return parseFlowValue(trimmed);
            }
            if (trimmed.startsWith("\"") && trimmed.endsWith("\"") && trimmed.length() >= 2) {
                return unescapeDoubleQuoted(trimmed.substring(1, trimmed.length() - 1));
            }
            if (trimmed.startsWith("'") && trimmed.endsWith("'") && trimmed.length() >= 2) {
                return trimmed.substring(1, trimmed.length() - 1).replace("''", "'");
            }
            if ("null".equalsIgnoreCase(trimmed) || "~".equals(trimmed)) {
                return null;
            }
            if ("true".equalsIgnoreCase(trimmed)) {
                return Boolean.TRUE;
            }
            if ("false".equalsIgnoreCase(trimmed)) {
                return Boolean.FALSE;
            }
            if (trimmed.matches("-?\\d+")) {
                try {
                    long val = Long.parseLong(trimmed);
                    return (val >= Integer.MIN_VALUE && val <= Integer.MAX_VALUE) ? (int) val : val;
                } catch (NumberFormatException ignored) {
                    return trimmed;
                }
            }
            if (trimmed.matches("-?\\d+\\.\\d+")) {
                try {
                    return Double.parseDouble(trimmed);
                } catch (NumberFormatException ignored) {
                    return trimmed;
                }
            }
            return trimmed;
        }

        private static Object parseFlowValue(String trimmed) {
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                String inner = trimmed.substring(1, trimmed.length() - 1).trim();
                List<Object> list = new ArrayList<>();
                if (inner.isEmpty()) {
                    return list;
                }
                for (String elem : splitTopLevel(inner, ',')) {
                    list.add(parseInlineValue(elem));
                }
                return list;
            }
            String inner = trimmed.substring(1, trimmed.length() - 1).trim();
            Map<String, Object> map = new LinkedHashMap<>();
            if (inner.isEmpty()) {
                return map;
            }
            for (String entry : splitTopLevel(inner, ',')) {
                int colon = findMappingColon(entry);
                if (colon > 0) {
                    String k = unquoteScalar(entry.substring(0, colon).trim());
                    String v = entry.substring(colon + 1).trim();
                    map.put(k, parseInlineValue(v));
                }
            }
            return map;
        }

        private static List<String> splitTopLevel(String text, char delimiter) {
            List<String> parts = new ArrayList<>();
            boolean inSingle = false;
            boolean inDouble = false;
            int bracketDepth = 0;
            int braceDepth = 0;
            int start = 0;
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                if (c == '\'' && !inDouble) {
                    inSingle = !inSingle;
                } else if (c == '"' && !inSingle && !isEscaped(text, i)) {
                    inDouble = !inDouble;
                } else if (!inSingle && !inDouble) {
                    if (c == '[') bracketDepth++;
                    else if (c == ']' && bracketDepth > 0) bracketDepth--;
                    else if (c == '{') braceDepth++;
                    else if (c == '}' && braceDepth > 0) braceDepth--;
                    else if (c == delimiter && bracketDepth == 0 && braceDepth == 0) {
                        parts.add(text.substring(start, i));
                        start = i + 1;
                    }
                }
            }
            parts.add(text.substring(start));
            return parts;
        }

        private static String unquoteScalar(String scalar) {
            if (scalar.length() >= 2 && scalar.startsWith("\"") && scalar.endsWith("\"")) {
                return unescapeDoubleQuoted(scalar.substring(1, scalar.length() - 1));
            }
            if (scalar.length() >= 2 && scalar.startsWith("'") && scalar.endsWith("'")) {
                return scalar.substring(1, scalar.length() - 1).replace("''", "'");
            }
            return scalar;
        }

        private static String unescapeDoubleQuoted(String raw) {
            StringBuilder sb = new StringBuilder(raw.length());
            for (int i = 0; i < raw.length(); i++) {
                char c = raw.charAt(i);
                if (c == '\\' && i + 1 < raw.length()) {
                    char next = raw.charAt(++i);
                    switch (next) {
                        case '"':
                        case '\\':
                        case '/':
                            sb.append(next);
                            break;
                        case 'n':
                            sb.append('\n');
                            break;
                        case 'r':
                            sb.append('\r');
                            break;
                        case 't':
                            sb.append('\t');
                            break;
                        default:
                            sb.append('\\');
                            sb.append(next);
                            break;
                    }
                } else {
                    sb.append(c);
                }
            }
            return sb.toString();
        }
    }
}
