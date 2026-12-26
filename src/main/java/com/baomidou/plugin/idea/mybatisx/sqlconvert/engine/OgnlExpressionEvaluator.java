package com.baomidou.plugin.idea.mybatisx.sqlconvert.engine;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Array;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Safe, zero-dependency OGNL expression evaluator tailored for MyBatis dynamic SQL
 * ({@code <if test="...">}, {@code <when test="...">}, and {@code <bind value="..."/>}).
 * <p>
 * Does not execute arbitrary Java reflection/constructors, while supporting real-world MyBatis
 * idioms: logical/relational/arithmetic/ternary/in operators, nested property navigation,
 * array/list/map indexing, common String/Collection methods, and common static utility helpers
 * ({@code StringUtils.isNotBlank}, {@code StrUtil.isEmpty}, {@code CollUtil.isNotEmpty}, etc.).
 */
public final class OgnlExpressionEvaluator {

    private OgnlExpressionEvaluator() {
    }

    public static final class EvaluationException extends RuntimeException {
        public EvaluationException(String message) {
            super(message);
        }
    }

    public static boolean evaluateBoolean(@Nullable String expression, @NotNull Map<String, Object> context) {
        return toBoolean(evaluate(expression, context));
    }

    public static @Nullable Object evaluate(@Nullable String expression, @NotNull Map<String, Object> context) {
        if (expression == null || expression.isBlank()) {
            return null;
        }
        String normalized = decodeXmlEntities(expression).trim();
        if (normalized.isEmpty()) {
            return null;
        }
        List<Token> tokens = tokenize(normalized);
        Parser parser = new Parser(tokens, context);
        Object result = parser.parseTernary();
        if (!parser.isAtEnd()) {
            throw new EvaluationException("Unexpected token '" + parser.peek().text + "' in OGNL expression: " + expression);
        }
        return result;
    }

    public static boolean toBoolean(@Nullable Object value) {
        if (value == null) {
            return false;
        }
        if (value instanceof Boolean b) {
            return b;
        }
        if (value instanceof Number n) {
            return BigDecimal.ZERO.compareTo(toBigDecimal(n)) != 0;
        }
        if (value instanceof Character c) {
            return c != 0;
        }
        if (value instanceof CharSequence s) {
            return s.length() > 0;
        }
        return true;
    }

    public static @NotNull String decodeXmlEntities(@NotNull String text) {
        if (text.indexOf('&') < 0) {
            return text;
        }
        StringBuilder sb = new StringBuilder(text.length());
        int len = text.length();
        int i = 0;
        while (i < len) {
            char c = text.charAt(i);
            if (c == '&') {
                int semi = text.indexOf(';', i + 1);
                if (semi > i + 1 && semi - i <= 10) {
                    String entity = text.substring(i, semi + 1);
                    String decoded = switch (entity) {
                        case "&lt;" -> "<";
                        case "&gt;" -> ">";
                        case "&amp;" -> "&";
                        case "&quot;" -> "\"";
                        case "&apos;" -> "'";
                        default -> decodeNumericEntity(entity);
                    };
                    if (decoded != null) {
                        sb.append(decoded);
                        i = semi + 1;
                        continue;
                    }
                }
            }
            sb.append(c);
            i++;
        }
        return sb.toString();
    }

    private static @Nullable String decodeNumericEntity(@NotNull String entity) {
        try {
            if (entity.startsWith("&#x") || entity.startsWith("&#X")) {
                int cp = Integer.parseInt(entity.substring(3, entity.length() - 1), 16);
                return new String(Character.toChars(cp));
            }
            if (entity.startsWith("&#")) {
                int cp = Integer.parseInt(entity.substring(2, entity.length() - 1), 10);
                return new String(Character.toChars(cp));
            }
        } catch (IllegalArgumentException ignored) {
            return null;
        }
        return null;
    }

    /**
     * Resolves a dotted/indexed expression path (e.g. {@code user.name}, {@code ids[0]}) against {@code context}.
     */
    public static @Nullable Object resolvePath(@NotNull String path, @NotNull Map<String, Object> context) {
        String trimmed = path.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (context.containsKey(trimmed)) {
            return context.get(trimmed);
        }
        // Fallback: evaluate as OGNL expression (handles user.name, list[0], etc.)
        try {
            return evaluate(trimmed, context);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private enum TokenType {
        IDENT, NUMBER, STRING,
        STATIC_CALL, // @class@member
        LPAREN, RPAREN, LBRACKET, RBRACKET, LBRACE, RBRACE,
        DOT, COMMA, QUESTION, COLON,
        OR, AND, NOT,
        EQ, NEQ, LT, LTE, GT, GTE,
        IN, NOT_IN,
        PLUS, MINUS, STAR, SLASH, MOD,
        EOF
    }

    private record Token(TokenType type, String text) {
    }

    private static List<Token> tokenize(@NotNull String src) {
        List<Token> tokens = new ArrayList<>();
        int len = src.length();
        int i = 0;
        while (i < len) {
            char c = src.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
                continue;
            }
            if (c == '\'' || c == '"') {
                int end = i + 1;
                StringBuilder sb = new StringBuilder();
                while (end < len) {
                    char ch = src.charAt(end++);
                    if (ch == '\\' && end < len) {
                        char esc = src.charAt(end++);
                        switch (esc) {
                            case 'n' -> sb.append('\n');
                            case 'r' -> sb.append('\r');
                            case 't' -> sb.append('\t');
                            default -> sb.append(esc);
                        }
                    } else if (ch == c) {
                        break;
                    } else {
                        sb.append(ch);
                    }
                }
                tokens.add(new Token(TokenType.STRING, sb.toString()));
                i = end;
                continue;
            }
            if (c == '@') {
                int secondAt = src.indexOf('@', i + 1);
                if (secondAt > i) {
                    int memberEnd = secondAt + 1;
                    while (memberEnd < len && isIdentPart(src.charAt(memberEnd))) {
                        memberEnd++;
                    }
                    tokens.add(new Token(TokenType.STATIC_CALL, src.substring(i, memberEnd)));
                    i = memberEnd;
                    continue;
                }
            }
            if (Character.isDigit(c)) {
                int start = i;
                while (i < len && Character.isDigit(src.charAt(i))) {
                    i++;
                }
                if (i < len && src.charAt(i) == '.' && i + 1 < len && Character.isDigit(src.charAt(i + 1))) {
                    i++;
                    while (i < len && Character.isDigit(src.charAt(i))) {
                        i++;
                    }
                }
                if (i < len && (src.charAt(i) == 'L' || src.charAt(i) == 'l'
                    || src.charAt(i) == 'D' || src.charAt(i) == 'd'
                    || src.charAt(i) == 'F' || src.charAt(i) == 'f')) {
                    i++;
                }
                tokens.add(new Token(TokenType.NUMBER, src.substring(start, i)));
                continue;
            }
            if (isIdentStart(c)) {
                int start = i;
                while (i < len && isIdentPart(src.charAt(i))) {
                    i++;
                }
                String word = src.substring(start, i);
                String lower = word.toLowerCase(Locale.ROOT);
                switch (lower) {
                    case "and" -> tokens.add(new Token(TokenType.AND, word));
                    case "or" -> tokens.add(new Token(TokenType.OR, word));
                    case "not" -> {
                        // Look ahead for "not in"
                        int la = i;
                        while (la < len && Character.isWhitespace(src.charAt(la))) {
                            la++;
                        }
                        if (la + 2 <= len && src.substring(la, la + 2).equalsIgnoreCase("in")
                            && (la + 2 == len || !isIdentPart(src.charAt(la + 2)))) {
                            tokens.add(new Token(TokenType.NOT_IN, "not in"));
                            i = la + 2;
                        } else {
                            tokens.add(new Token(TokenType.NOT, word));
                        }
                    }
                    case "eq" -> tokens.add(new Token(TokenType.EQ, word));
                    case "neq" -> tokens.add(new Token(TokenType.NEQ, word));
                    case "lt" -> tokens.add(new Token(TokenType.LT, word));
                    case "lte" -> tokens.add(new Token(TokenType.LTE, word));
                    case "gt" -> tokens.add(new Token(TokenType.GT, word));
                    case "gte" -> tokens.add(new Token(TokenType.GTE, word));
                    case "in" -> tokens.add(new Token(TokenType.IN, word));
                    case "mod" -> tokens.add(new Token(TokenType.MOD, word));
                    default -> tokens.add(new Token(TokenType.IDENT, word));
                }
                continue;
            }
            // Two-character operators
            if (i + 1 < len) {
                String two = src.substring(i, i + 2);
                TokenType twoType = switch (two) {
                    case "&&" -> TokenType.AND;
                    case "||" -> TokenType.OR;
                    case "==" -> TokenType.EQ;
                    case "!=" -> TokenType.NEQ;
                    case "<=" -> TokenType.LTE;
                    case ">=" -> TokenType.GTE;
                    default -> null;
                };
                if (twoType != null) {
                    tokens.add(new Token(twoType, two));
                    i += 2;
                    continue;
                }
            }
            TokenType oneType = switch (c) {
                case '(' -> TokenType.LPAREN;
                case ')' -> TokenType.RPAREN;
                case '[' -> TokenType.LBRACKET;
                case ']' -> TokenType.RBRACKET;
                case '{' -> TokenType.LBRACE;
                case '}' -> TokenType.RBRACE;
                case '.' -> TokenType.DOT;
                case ',' -> TokenType.COMMA;
                case '?' -> TokenType.QUESTION;
                case ':' -> TokenType.COLON;
                case '!' -> TokenType.NOT;
                case '<' -> TokenType.LT;
                case '>' -> TokenType.GT;
                case '+' -> TokenType.PLUS;
                case '-' -> TokenType.MINUS;
                case '*' -> TokenType.STAR;
                case '/' -> TokenType.SLASH;
                case '%' -> TokenType.MOD;
                default -> throw new EvaluationException("Unsupported character '" + c + "' in OGNL expression");
            };
            tokens.add(new Token(oneType, String.valueOf(c)));
            i++;
        }
        tokens.add(new Token(TokenType.EOF, ""));
        return tokens;
    }

    private static boolean isIdentStart(char c) {
        return Character.isLetter(c) || c == '_' || c == '$';
    }

    private static boolean isIdentPart(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '$';
    }

    private static final class Parser {
        private final List<Token> tokens;
        private final Map<String, Object> context;
        private int pos;

        Parser(List<Token> tokens, Map<String, Object> context) {
            this.tokens = tokens;
            this.context = context;
        }

        Token peek() {
            return tokens.get(pos);
        }

        boolean isAtEnd() {
            return peek().type == TokenType.EOF;
        }

        boolean match(TokenType type) {
            if (peek().type == type) {
                pos++;
                return true;
            }
            return false;
        }

        Token consume(TokenType type, String message) {
            if (peek().type == type) {
                return tokens.get(pos++);
            }
            throw new EvaluationException(message + ", found '" + peek().text + "'");
        }

        Object parseTernary() {
            Object cond = parseOr();
            if (match(TokenType.QUESTION)) {
                Object thenVal = parseTernary();
                consume(TokenType.COLON, "Expected ':' in ternary expression");
                Object elseVal = parseTernary();
                return toBoolean(cond) ? thenVal : elseVal;
            }
            return cond;
        }

        Object parseOr() {
            Object left = parseAnd();
            while (match(TokenType.OR)) {
                Object right = parseAnd();
                left = toBoolean(left) || toBoolean(right);
            }
            return left;
        }

        Object parseAnd() {
            Object left = parseEquality();
            while (match(TokenType.AND)) {
                Object right = parseEquality();
                left = toBoolean(left) && toBoolean(right);
            }
            return left;
        }

        Object parseEquality() {
            Object left = parseRelational();
            while (true) {
                if (match(TokenType.EQ)) {
                    Object right = parseRelational();
                    left = areEqual(left, right);
                } else if (match(TokenType.NEQ)) {
                    Object right = parseRelational();
                    left = !areEqual(left, right);
                } else {
                    break;
                }
            }
            return left;
        }

        Object parseRelational() {
            Object left = parseAdditive();
            while (true) {
                if (match(TokenType.LT)) {
                    left = compareValues(left, parseAdditive()) < 0;
                } else if (match(TokenType.LTE)) {
                    left = compareValues(left, parseAdditive()) <= 0;
                } else if (match(TokenType.GT)) {
                    left = compareValues(left, parseAdditive()) > 0;
                } else if (match(TokenType.GTE)) {
                    left = compareValues(left, parseAdditive()) >= 0;
                } else if (match(TokenType.IN)) {
                    left = evalIn(left, parseInTarget());
                } else if (match(TokenType.NOT_IN)) {
                    left = !evalIn(left, parseInTarget());
                } else {
                    break;
                }
            }
            return left;
        }

        private Object parseInTarget() {
            if (match(TokenType.LPAREN) || match(TokenType.LBRACE)) {
                TokenType close = tokens.get(pos - 1).type == TokenType.LPAREN ? TokenType.RPAREN : TokenType.RBRACE;
                List<Object> items = new ArrayList<>();
                if (peek().type != close) {
                    do {
                        items.add(parseTernary());
                    } while (match(TokenType.COMMA));
                }
                consume(close, "Expected closing delimiter in 'in' expression");
                return items;
            }
            return parseAdditive();
        }

        Object parseAdditive() {
            Object left = parseMultiplicative();
            while (true) {
                if (match(TokenType.PLUS)) {
                    Object right = parseMultiplicative();
                    left = evalPlus(left, right);
                } else if (match(TokenType.MINUS)) {
                    Object right = parseMultiplicative();
                    left = evalNumericBinary(left, right, '-');
                } else {
                    break;
                }
            }
            return left;
        }

        Object parseMultiplicative() {
            Object left = parseUnary();
            while (true) {
                if (match(TokenType.STAR)) {
                    left = evalNumericBinary(left, parseUnary(), '*');
                } else if (match(TokenType.SLASH)) {
                    left = evalNumericBinary(left, parseUnary(), '/');
                } else if (match(TokenType.MOD)) {
                    left = evalNumericBinary(left, parseUnary(), '%');
                } else {
                    break;
                }
            }
            return left;
        }

        Object parseUnary() {
            if (match(TokenType.NOT)) {
                return !toBoolean(parseUnary());
            }
            if (match(TokenType.MINUS)) {
                Object val = parseUnary();
                return toBigDecimal(val).negate();
            }
            if (match(TokenType.PLUS)) {
                return parseUnary();
            }
            return parsePostfix();
        }

        Object parsePostfix() {
            Object current;
            StringBuilder pathTracker = null;
            Token first = peek();
            if (first.type == TokenType.IDENT && !"null".equals(first.text)
                && !"true".equals(first.text) && !"false".equals(first.text)) {
                pos++;
                pathTracker = new StringBuilder(first.text);
                current = lookupIdentifier(first.text);
            } else {
                current = parsePrimary();
            }

            while (true) {
                if (match(TokenType.DOT)) {
                    Token member = consume(TokenType.IDENT, "Expected property or method name after '.'");
                    if (match(TokenType.LPAREN)) {
                        List<Object> args = parseArgumentList();
                        current = invokeMethod(current, member.text, args);
                        pathTracker = null;
                    } else {
                        if (pathTracker != null) {
                            pathTracker.append('.').append(member.text);
                            String fullPath = pathTracker.toString();
                            if (context.containsKey(fullPath)) {
                                current = context.get(fullPath);
                                continue;
                            }
                        }
                        current = accessProperty(current, member.text);
                    }
                } else if (match(TokenType.LBRACKET)) {
                    Object index = parseTernary();
                    consume(TokenType.RBRACKET, "Expected ']'");
                    if (pathTracker != null && index != null) {
                        String bracketPath = pathTracker + "[" + index + "]";
                        if (context.containsKey(bracketPath)) {
                            current = context.get(bracketPath);
                            pathTracker = new StringBuilder(bracketPath);
                            continue;
                        }
                    }
                    current = accessIndex(current, index);
                    pathTracker = null;
                } else {
                    break;
                }
            }
            return current;
        }

        Object parsePrimary() {
            Token t = peek();
            if (match(TokenType.STRING)) {
                return t.text;
            }
            if (match(TokenType.NUMBER)) {
                return parseNumberLiteral(t.text);
            }
            if (match(TokenType.STATIC_CALL)) {
                if (match(TokenType.LPAREN)) {
                    List<Object> args = parseArgumentList();
                    return invokeStaticUtility(t.text, args);
                }
                return resolveStaticConstant(t.text);
            }
            if (match(TokenType.IDENT)) {
                if ("null".equals(t.text)) {
                    return null;
                }
                if ("true".equals(t.text)) {
                    return Boolean.TRUE;
                }
                if ("false".equals(t.text)) {
                    return Boolean.FALSE;
                }
                return lookupIdentifier(t.text);
            }
            if (match(TokenType.LPAREN)) {
                Object val = parseTernary();
                consume(TokenType.RPAREN, "Expected ')'");
                return val;
            }
            if (match(TokenType.LBRACE)) {
                List<Object> items = new ArrayList<>();
                if (peek().type != TokenType.RBRACE) {
                    do {
                        items.add(parseTernary());
                    } while (match(TokenType.COMMA));
                }
                consume(TokenType.RBRACE, "Expected '}'");
                return items;
            }
            throw new EvaluationException("Unexpected token '" + t.text + "'");
        }

        private List<Object> parseArgumentList() {
            List<Object> args = new ArrayList<>();
            if (peek().type != TokenType.RPAREN) {
                do {
                    args.add(parseTernary());
                } while (match(TokenType.COMMA));
            }
            consume(TokenType.RPAREN, "Expected ')' after arguments");
            return args;
        }

        private @Nullable Object lookupIdentifier(@NotNull String name) {
            if (context.containsKey(name)) {
                return context.get(name);
            }
            // Synthesize nested map view if dotted keys exist (e.g. context has "user.name" and expr accesses "user != null")
            String prefix = name + ".";
            boolean hasAny = false;
            boolean hasNonNull = false;
            for (Map.Entry<String, Object> entry : context.entrySet()) {
                if (entry.getKey().startsWith(prefix)) {
                    hasAny = true;
                    if (entry.getValue() != null) {
                        hasNonNull = true;
                        break;
                    }
                }
            }
            if (hasAny && hasNonNull) {
                return new DottedPrefixView(prefix, context);
            }
            return null;
        }
    }

    private record DottedPrefixView(String prefix, Map<String, Object> context) {
    }

    private static Number parseNumberLiteral(String text) {
        String clean = text;
        char last = clean.charAt(clean.length() - 1);
        if (last == 'L' || last == 'l' || last == 'D' || last == 'd' || last == 'F' || last == 'f') {
            clean = clean.substring(0, clean.length() - 1);
        }
        if (clean.indexOf('.') >= 0) {
            return new BigDecimal(clean);
        }
        try {
            return Long.parseLong(clean);
        } catch (NumberFormatException ex) {
            return new BigDecimal(clean);
        }
    }

    private static @Nullable Object accessProperty(@Nullable Object target, @NotNull String property) {
        if (target == null) {
            return null;
        }
        if (target instanceof DottedPrefixView view) {
            String fullKey = view.prefix + property;
            if (view.context.containsKey(fullKey)) {
                return view.context.get(fullKey);
            }
            String deeper = fullKey + ".";
            for (Map.Entry<String, Object> entry : view.context.entrySet()) {
                if (entry.getKey().startsWith(deeper) && entry.getValue() != null) {
                    return new DottedPrefixView(deeper, view.context);
                }
            }
            return null;
        }
        if (target instanceof Map<?, ?> map) {
            if (map.containsKey(property)) {
                return map.get(property);
            }
            if ("size".equals(property)) {
                return map.size();
            }
            if ("isEmpty".equals(property) || "empty".equals(property)) {
                return map.isEmpty();
            }
            if ("keys".equals(property)) {
                return map.keySet();
            }
            if ("values".equals(property)) {
                return map.values();
            }
            return null;
        }
        if (target instanceof Collection<?> col) {
            if ("size".equals(property) || "length".equals(property)) {
                return col.size();
            }
            if ("isEmpty".equals(property) || "empty".equals(property)) {
                return col.isEmpty();
            }
            return null;
        }
        if (target.getClass().isArray()) {
            if ("length".equals(property) || "size".equals(property)) {
                return Array.getLength(target);
            }
            if ("isEmpty".equals(property) || "empty".equals(property)) {
                return Array.getLength(target) == 0;
            }
            return null;
        }
        if (target instanceof CharSequence seq) {
            if ("length".equals(property) || "size".equals(property)) {
                return seq.length();
            }
            if ("isEmpty".equals(property) || "empty".equals(property)) {
                return seq.length() == 0;
            }
            return null;
        }
        return null;
    }

    private static @Nullable Object accessIndex(@Nullable Object target, @Nullable Object index) {
        if (target == null || index == null) {
            return null;
        }
        if (target instanceof Map<?, ?> map) {
            return map.get(index);
        }
        int idx = toInt(index);
        if (idx < 0) {
            return null;
        }
        if (target instanceof List<?> list) {
            return idx < list.size() ? list.get(idx) : null;
        }
        if (target.getClass().isArray()) {
            return idx < Array.getLength(target) ? Array.get(target, idx) : null;
        }
        if (target instanceof CharSequence seq) {
            return idx < seq.length() ? String.valueOf(seq.charAt(idx)) : null;
        }
        return null;
    }

    private static @Nullable Object invokeMethod(@Nullable Object target, @NotNull String method, @NotNull List<Object> args) {
        if (target == null) {
            return switch (method) {
                case "equals", "equalsIgnoreCase", "contains", "startsWith", "endsWith", "containsKey" -> Boolean.FALSE;
                case "isEmpty", "isBlank" -> Boolean.TRUE;
                case "size", "length" -> 0;
                default -> null;
            };
        }
        if (target instanceof Collection<?> col) {
            return switch (method) {
                case "size" -> col.size();
                case "isEmpty" -> col.isEmpty();
                case "contains" -> !args.isEmpty() && col.stream().anyMatch(e -> areEqual(e, args.get(0)));
                case "get" -> target instanceof List<?> list && !args.isEmpty() ? accessIndex(list, args.get(0)) : null;
                case "toString" -> col.toString();
                default -> null;
            };
        }
        if (target instanceof Map<?, ?> map) {
            return switch (method) {
                case "size" -> map.size();
                case "isEmpty" -> map.isEmpty();
                case "containsKey" -> !args.isEmpty() && map.containsKey(args.get(0));
                case "containsValue" -> !args.isEmpty() && map.containsValue(args.get(0));
                case "get" -> !args.isEmpty() ? map.get(args.get(0)) : null;
                case "toString" -> map.toString();
                default -> null;
            };
        }
        String s = String.valueOf(target);
        return switch (method) {
            case "length", "size" -> s.length();
            case "isEmpty" -> s.isEmpty();
            case "isBlank" -> s.isBlank();
            case "trim" -> s.trim();
            case "toLowerCase" -> s.toLowerCase(Locale.ROOT);
            case "toUpperCase" -> s.toUpperCase(Locale.ROOT);
            case "toString" -> s;
            case "equals" -> !args.isEmpty() && areEqual(target, args.get(0));
            case "equalsIgnoreCase" -> !args.isEmpty() && args.get(0) != null && s.equalsIgnoreCase(String.valueOf(args.get(0)));
            case "contains" -> !args.isEmpty() && args.get(0) != null && s.contains(String.valueOf(args.get(0)));
            case "startsWith" -> !args.isEmpty() && args.get(0) != null && s.startsWith(String.valueOf(args.get(0)));
            case "endsWith" -> !args.isEmpty() && args.get(0) != null && s.endsWith(String.valueOf(args.get(0)));
            case "indexOf" -> !args.isEmpty() && args.get(0) != null ? s.indexOf(String.valueOf(args.get(0))) : -1;
            case "substring" -> {
                if (args.size() == 1) {
                    int b = Math.max(0, Math.min(s.length(), toInt(args.get(0))));
                    yield s.substring(b);
                }
                if (args.size() >= 2) {
                    int b = Math.max(0, Math.min(s.length(), toInt(args.get(0))));
                    int e = Math.max(b, Math.min(s.length(), toInt(args.get(1))));
                    yield s.substring(b, e);
                }
                yield s;
            }
            case "replace" -> args.size() >= 2 && args.get(0) != null && args.get(1) != null
                ? s.replace(String.valueOf(args.get(0)), String.valueOf(args.get(1))) : s;
            case "split" -> !args.isEmpty() && args.get(0) != null
                ? List.of(s.split(String.valueOf(args.get(0)))) : List.of(s);
            default -> null;
        };
    }

    private static @Nullable Object invokeStaticUtility(@NotNull String staticCall, @NotNull List<Object> args) {
        int lastAt = staticCall.lastIndexOf('@');
        String method = lastAt >= 0 ? staticCall.substring(lastAt + 1) : staticCall;
        Object first = args.isEmpty() ? null : args.get(0);
        Object second = args.size() >= 2 ? args.get(1) : null;
        return switch (method) {
            case "isBlank" -> isBlankValue(first);
            case "isNotBlank", "hasText" -> !isBlankValue(first);
            case "isEmpty" -> isEmptyValue(first);
            case "isNotEmpty", "hasLength" -> !isEmptyValue(first);
            case "isNull" -> first == null;
            case "nonNull", "isNotNull" -> first != null;
            case "equals" -> areEqual(first, second);
            case "equalsIgnoreCase" -> first != null && second != null
                && String.valueOf(first).equalsIgnoreCase(String.valueOf(second));
            case "equalsAny" -> {
                if (args.size() < 2) {
                    yield Boolean.FALSE;
                }
                for (int i = 1; i < args.size(); i++) {
                    if (areEqual(first, args.get(i))) {
                        yield Boolean.TRUE;
                    }
                }
                yield Boolean.FALSE;
            }
            default -> null;
        };
    }

    private static @Nullable Object resolveStaticConstant(@NotNull String staticRef) {
        int lastAt = staticRef.lastIndexOf('@');
        String name = lastAt >= 0 ? staticRef.substring(lastAt + 1) : staticRef;
        if ("TRUE".equals(name)) {
            return Boolean.TRUE;
        }
        if ("FALSE".equals(name)) {
            return Boolean.FALSE;
        }
        if ("EMPTY".equals(name)) {
            return "";
        }
        return name;
    }

    private static boolean isEmptyValue(@Nullable Object v) {
        if (v == null) {
            return true;
        }
        if (v instanceof CharSequence s) {
            return s.length() == 0;
        }
        if (v instanceof Collection<?> c) {
            return c.isEmpty();
        }
        if (v instanceof Map<?, ?> m) {
            return m.isEmpty();
        }
        if (v.getClass().isArray()) {
            return Array.getLength(v) == 0;
        }
        return false;
    }

    private static boolean isBlankValue(@Nullable Object v) {
        if (v == null) {
            return true;
        }
        if (v instanceof CharSequence s) {
            return s.toString().isBlank();
        }
        return isEmptyValue(v);
    }

    private static boolean areEqual(@Nullable Object a, @Nullable Object b) {
        if (a == b) {
            return true;
        }
        if (a == null || b == null) {
            return false;
        }
        if (a instanceof Number na && b instanceof Number nb) {
            return toBigDecimal(na).compareTo(toBigDecimal(nb)) == 0;
        }
        if (a instanceof Boolean || b instanceof Boolean) {
            return String.valueOf(a).equalsIgnoreCase(String.valueOf(b));
        }
        if (a instanceof Number && b instanceof CharSequence sb) {
            Number parsed = MiniJsonParser.tryParseNumber(sb.toString());
            if (parsed != null) {
                return toBigDecimal((Number) a).compareTo(toBigDecimal(parsed)) == 0;
            }
        }
        if (b instanceof Number && a instanceof CharSequence sa) {
            Number parsed = MiniJsonParser.tryParseNumber(sa.toString());
            if (parsed != null) {
                return toBigDecimal(parsed).compareTo(toBigDecimal((Number) b)) == 0;
            }
        }
        return Objects.equals(String.valueOf(a), String.valueOf(b));
    }

    private static int compareValues(@Nullable Object a, @Nullable Object b) {
        if (a == null && b == null) {
            return 0;
        }
        if (a == null) {
            return -1;
        }
        if (b == null) {
            return 1;
        }
        Number na = a instanceof Number n ? n : MiniJsonParser.tryParseNumber(String.valueOf(a));
        Number nb = b instanceof Number n ? n : MiniJsonParser.tryParseNumber(String.valueOf(b));
        if (na != null && nb != null) {
            return toBigDecimal(na).compareTo(toBigDecimal(nb));
        }
        return String.valueOf(a).compareTo(String.valueOf(b));
    }

    private static boolean evalIn(@Nullable Object needle, @Nullable Object container) {
        if (container == null) {
            return false;
        }
        if (container instanceof Collection<?> col) {
            for (Object item : col) {
                if (areEqual(needle, item)) {
                    return true;
                }
            }
            return false;
        }
        if (container instanceof Map<?, ?> map) {
            return map.containsKey(needle);
        }
        if (container.getClass().isArray()) {
            int len = Array.getLength(container);
            for (int i = 0; i < len; i++) {
                if (areEqual(needle, Array.get(container, i))) {
                    return true;
                }
            }
            return false;
        }
        return areEqual(needle, container);
    }

    private static Object evalPlus(@Nullable Object a, @Nullable Object b) {
        if (a instanceof CharSequence || b instanceof CharSequence) {
            return (a == null ? "" : a.toString()) + (b == null ? "" : b.toString());
        }
        return evalNumericBinary(a, b, '+');
    }

    private static BigDecimal evalNumericBinary(@Nullable Object a, @Nullable Object b, char op) {
        BigDecimal da = toBigDecimal(a);
        BigDecimal db = toBigDecimal(b);
        return switch (op) {
            case '+' -> da.add(db);
            case '-' -> da.subtract(db);
            case '*' -> da.multiply(db);
            case '/' -> db.compareTo(BigDecimal.ZERO) == 0 ? BigDecimal.ZERO : da.divide(db, 10, RoundingMode.HALF_UP).stripTrailingZeros();
            case '%' -> db.compareTo(BigDecimal.ZERO) == 0 ? BigDecimal.ZERO : da.remainder(db);
            default -> BigDecimal.ZERO;
        };
    }

    private static BigDecimal toBigDecimal(@Nullable Object value) {
        if (value == null) {
            return BigDecimal.ZERO;
        }
        if (value instanceof BigDecimal bd) {
            return bd;
        }
        if (value instanceof Long || value instanceof Integer || value instanceof Short || value instanceof Byte) {
            return BigDecimal.valueOf(((Number) value).longValue());
        }
        if (value instanceof Number n) {
            return BigDecimal.valueOf(n.doubleValue());
        }
        Number parsed = MiniJsonParser.tryParseNumber(String.valueOf(value));
        return parsed != null ? toBigDecimal(parsed) : BigDecimal.ZERO;
    }

    private static int toInt(@Nullable Object value) {
        return toBigDecimal(value).intValue();
    }
}
