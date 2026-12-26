package com.baomidou.plugin.idea.mybatisx.sqlconvert.engine;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Lightweight, zero-dependency recursive-descent JSON parser and helper utilities
 * for parsing {@code <foreach>} collection inputs and bulk JSON variable imports.
 */
public final class MiniJsonParser {

    private MiniJsonParser() {
    }

    public static final class JsonParseException extends RuntimeException {
        public JsonParseException(String message) {
            super(message);
        }
    }

    public static @Nullable Object parse(@NotNull String json) {
        Parser parser = new Parser(json);
        Object value = parser.parseValue();
        parser.skipWhitespace();
        if (parser.pos < parser.len) {
            throw new JsonParseException("Unexpected trailing character '" + parser.src.charAt(parser.pos) + "' at position " + parser.pos);
        }
        return value;
    }

    /**
     * Parses user-supplied {@code <foreach>} collection text into a list of elements.
     * Supports:
     * <ul>
     *   <li>JSON array: {@code [1, 2, 3]}, {@code ["a", "b"]}, {@code [{"id": 1, "title": "t"}]}</li>
     *   <li>JSON object (converted to a single-element list or map entries when needed)</li>
     *   <li>Comma- or newline-separated scalar values: {@code 1, 2, 3} or {@code apple, banana}</li>
     * </ul>
     */
    public static @NotNull List<Object> parseCollectionInput(@Nullable String rawText,
                                                             @Nullable SqlVariableType elementTypeHint) {
        if (rawText == null) {
            return List.of();
        }
        String trimmed = rawText.trim();
        if (trimmed.isEmpty()) {
            return List.of();
        }
        if (trimmed.startsWith("[")) {
            try {
                Object parsed = parse(trimmed);
                if (parsed instanceof List<?> list) {
                    return new ArrayList<>(list);
                }
            } catch (JsonParseException ignored) {
                // Fall through to plain comma-separated splitting
            }
        }
        if (trimmed.startsWith("{")) {
            try {
                Object parsed = parse(trimmed);
                if (parsed instanceof Map<?, ?> map) {
                    List<Object> single = new ArrayList<>(1);
                    single.add(map);
                    return single;
                }
            } catch (JsonParseException ignored) {
                // Fall through
            }
        }
        List<Object> items = new ArrayList<>();
        String[] parts = trimmed.split("[,\\r\\n]+");
        for (String part : parts) {
            String token = part.trim();
            if (token.isEmpty()) {
                continue;
            }
            if ((token.startsWith("'") && token.endsWith("'") && token.length() >= 2)
                || (token.startsWith("\"") && token.endsWith("\"") && token.length() >= 2)) {
                items.add(token.substring(1, token.length() - 1));
                continue;
            }
            items.add(convertScalarToken(token, elementTypeHint));
        }
        return items;
    }

    private static Object convertScalarToken(@NotNull String token, @Nullable SqlVariableType hint) {
        if ("null".equalsIgnoreCase(token)) {
            return null;
        }
        if (hint == SqlVariableType.NUMBER) {
            Number num = tryParseNumber(token);
            if (num != null) {
                return num;
            }
        } else if (hint == SqlVariableType.BOOLEAN) {
            if ("true".equalsIgnoreCase(token)) {
                return Boolean.TRUE;
            }
            if ("false".equalsIgnoreCase(token)) {
                return Boolean.FALSE;
            }
        } else if (hint == null) {
            if ("true".equalsIgnoreCase(token)) {
                return Boolean.TRUE;
            }
            if ("false".equalsIgnoreCase(token)) {
                return Boolean.FALSE;
            }
            Number num = tryParseNumber(token);
            if (num != null) {
                return num;
            }
        }
        return token;
    }

    public static @Nullable Number tryParseNumber(@Nullable String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        String s = token.trim();
        try {
            if (s.indexOf('.') >= 0 || s.indexOf('e') >= 0 || s.indexOf('E') >= 0) {
                return new BigDecimal(s);
            }
            return Long.parseLong(s);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    /**
     * Serializes a Java value (Map/List/Number/Boolean/String/null) into compact JSON.
     */
    public static @NotNull String toJson(@Nullable Object value) {
        StringBuilder sb = new StringBuilder();
        writeJson(value, sb);
        return sb.toString();
    }

    private static void writeJson(@Nullable Object value, @NotNull StringBuilder sb) {
        if (value == null) {
            sb.append("null");
            return;
        }
        if (value instanceof Boolean || value instanceof Number) {
            sb.append(value);
            return;
        }
        if (value instanceof Map<?, ?> map) {
            sb.append('{');
            int i = 0;
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (i++ > 0) {
                    sb.append(", ");
                }
                writeJsonString(String.valueOf(entry.getKey()), sb);
                sb.append(": ");
                writeJson(entry.getValue(), sb);
            }
            sb.append('}');
            return;
        }
        if (value instanceof List<?> list) {
            sb.append('[');
            for (int i = 0; i < list.size(); i++) {
                if (i > 0) {
                    sb.append(", ");
                }
                writeJson(list.get(i), sb);
            }
            sb.append(']');
            return;
        }
        writeJsonString(String.valueOf(value), sb);
    }

    private static void writeJsonString(@NotNull String text, @NotNull StringBuilder sb) {
        sb.append('"');
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        sb.append('"');
    }

    private static final class Parser {
        private final String src;
        private final int len;
        private int pos;

        Parser(String src) {
            this.src = src;
            this.len = src.length();
        }

        void skipWhitespace() {
            while (pos < len && Character.isWhitespace(src.charAt(pos))) {
                pos++;
            }
        }

        Object parseValue() {
            skipWhitespace();
            if (pos >= len) {
                throw new JsonParseException("Unexpected end of JSON input");
            }
            char c = src.charAt(pos);
            return switch (c) {
                case '{' -> parseObject();
                case '[' -> parseArray();
                case '"', '\'' -> parseString(c);
                case 't' -> parseLiteral("true", Boolean.TRUE);
                case 'f' -> parseLiteral("false", Boolean.FALSE);
                case 'n' -> parseLiteral("null", null);
                default -> {
                    if (c == '-' || (c >= '0' && c <= '9')) {
                        yield parseNumber();
                    }
                    throw new JsonParseException("Unexpected character '" + c + "' at position " + pos);
                }
            };
        }

        private Map<String, Object> parseObject() {
            pos++; // '{'
            Map<String, Object> map = new LinkedHashMap<>();
            skipWhitespace();
            if (pos < len && src.charAt(pos) == '}') {
                pos++;
                return map;
            }
            while (pos < len) {
                skipWhitespace();
                if (pos < len && src.charAt(pos) == '}') {
                    pos++;
                    return map;
                }
                char qc = src.charAt(pos);
                String key;
                if (qc == '"' || qc == '\'') {
                    key = parseString(qc);
                } else {
                    throw new JsonParseException("Expected string key at position " + pos);
                }
                skipWhitespace();
                if (pos >= len || src.charAt(pos) != ':') {
                    throw new JsonParseException("Expected ':' after key at position " + pos);
                }
                pos++;
                Object val = parseValue();
                map.put(key, val);
                skipWhitespace();
                if (pos < len && src.charAt(pos) == ',') {
                    pos++;
                    continue;
                }
                if (pos < len && src.charAt(pos) == '}') {
                    pos++;
                    return map;
                }
                throw new JsonParseException("Expected ',' or '}' at position " + pos);
            }
            throw new JsonParseException("Unterminated JSON object");
        }

        private List<Object> parseArray() {
            pos++; // '['
            List<Object> list = new ArrayList<>();
            skipWhitespace();
            if (pos < len && src.charAt(pos) == ']') {
                pos++;
                return list;
            }
            while (pos < len) {
                skipWhitespace();
                if (pos < len && src.charAt(pos) == ']') {
                    pos++;
                    return list;
                }
                list.add(parseValue());
                skipWhitespace();
                if (pos < len && src.charAt(pos) == ',') {
                    pos++;
                    continue;
                }
                if (pos < len && src.charAt(pos) == ']') {
                    pos++;
                    return list;
                }
                throw new JsonParseException("Expected ',' or ']' at position " + pos);
            }
            throw new JsonParseException("Unterminated JSON array");
        }

        private String parseString(char quote) {
            pos++; // opening quote
            StringBuilder sb = new StringBuilder();
            while (pos < len) {
                char c = src.charAt(pos++);
                if (c == quote) {
                    return sb.toString();
                }
                if (c == '\\') {
                    if (pos >= len) {
                        throw new JsonParseException("Unterminated escape sequence");
                    }
                    char esc = src.charAt(pos++);
                    switch (esc) {
                        case '"', '\'', '\\', '/' -> sb.append(esc);
                        case 'b' -> sb.append('\b');
                        case 'f' -> sb.append('\f');
                        case 'n' -> sb.append('\n');
                        case 'r' -> sb.append('\r');
                        case 't' -> sb.append('\t');
                        case 'u' -> {
                            if (pos + 4 > len) {
                                throw new JsonParseException("Invalid unicode escape at position " + pos);
                            }
                            String hex = src.substring(pos, pos + 4);
                            sb.append((char) Integer.parseInt(hex, 16));
                            pos += 4;
                        }
                        default -> sb.append(esc);
                    }
                } else {
                    sb.append(c);
                }
            }
            throw new JsonParseException("Unterminated string literal");
        }

        private Object parseLiteral(String literal, Object value) {
            if (src.startsWith(literal, pos)) {
                pos += literal.length();
                return value;
            }
            throw new JsonParseException("Unexpected token at position " + pos);
        }

        private Number parseNumber() {
            int start = pos;
            if (src.charAt(pos) == '-') {
                pos++;
            }
            while (pos < len && Character.isDigit(src.charAt(pos))) {
                pos++;
            }
            boolean decimal = false;
            if (pos < len && src.charAt(pos) == '.') {
                decimal = true;
                pos++;
                while (pos < len && Character.isDigit(src.charAt(pos))) {
                    pos++;
                }
            }
            if (pos < len && (src.charAt(pos) == 'e' || src.charAt(pos) == 'E')) {
                decimal = true;
                pos++;
                if (pos < len && (src.charAt(pos) == '+' || src.charAt(pos) == '-')) {
                    pos++;
                }
                while (pos < len && Character.isDigit(src.charAt(pos))) {
                    pos++;
                }
            }
            String token = src.substring(start, pos);
            try {
                return decimal ? new BigDecimal(token) : Long.parseLong(token);
            } catch (NumberFormatException ex) {
                return new BigDecimal(token);
            }
        }
    }
}
