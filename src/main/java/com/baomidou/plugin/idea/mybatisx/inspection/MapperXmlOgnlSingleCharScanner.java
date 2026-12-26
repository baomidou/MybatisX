package com.baomidou.plugin.idea.mybatisx.inspection;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Pure scanner for detecting single-character single-quoted OGNL literals (such as {@code 'a'}, {@code '1'})
 * used in equality comparisons ({@code ==}, {@code !=}, {@code eq}, {@code neq}) or string equality calls
 * ({@code equals}, {@code equalsIgnoreCase}, {@code equalsAny}) inside MyBatis XML attributes.
 * <p>
 * In MyBatis OGNL, single-quoted literals of length 1 are parsed as {@link Character} rather than
 * {@link String} (whereas {@code ''} and multi-character literals such as {@code 'saz'} are parsed as
 * {@link String}). Comparing a {@code String} or {@code Number} against a {@code Character} either throws
 * {@link NumberFormatException} or compares against the character's Unicode/ASCII code point silently.
 */
public final class MapperXmlOgnlSingleCharScanner {

    private static final Set<String> EQUALS_METHODS = Set.of("equals", "equalsIgnoreCase", "equalsAny");

    private MapperXmlOgnlSingleCharScanner() {
    }

    public enum Kind {
        COMPARISON_NON_DIGIT,
        COMPARISON_DIGIT,
        EQUALS_CALL
    }

    public record Finding(
        @NotNull Kind kind,
        int highlightStart,
        int highlightEnd,
        int literalStart,
        int literalEnd,
        @NotNull String rawLiteral,
        @NotNull String rawInner,
        char charValue,
        @Nullable String otherOperandExpr
    ) {
        public boolean isDigitChar() {
            return charValue >= '0' && charValue <= '9';
        }
    }

    private enum TokenType {
        SINGLE_QUOTED,
        DOUBLE_QUOTED,
        IDENT,
        OP_EQ,
        OP_NEQ,
        OP_BOUNDARY,
        DOT,
        COMMA,
        LPAREN,
        RPAREN,
        LBRACKET,
        RBRACKET,
        LBRACE,
        RBRACE,
        OTHER
    }

    private record Token(
        TokenType type,
        String text,
        int rawStart,
        int rawEnd,
        boolean singleChar,
        char charValue,
        String rawInner
    ) {
    }

    private record DecodedXml(String text, int[] rawStarts, int[] rawEnds) {
        int rawStartOf(int decodedIndex) {
            if (rawStarts.length == 0) {
                return 0;
            }
            if (decodedIndex <= 0) {
                return rawStarts[0];
            }
            if (decodedIndex >= rawStarts.length) {
                return rawEnds[rawEnds.length - 1];
            }
            return rawStarts[decodedIndex];
        }

        int rawEndOf(int decodedEndExclusive) {
            if (rawEnds.length == 0) {
                return 0;
            }
            if (decodedEndExclusive <= 0) {
                return rawStarts[0];
            }
            if (decodedEndExclusive >= rawEnds.length) {
                return rawEnds[rawEnds.length - 1];
            }
            return rawEnds[decodedEndExclusive - 1];
        }
    }

    /**
     * Scans the unquoted raw XML content of a {@code test} (or {@code value}) attribute for
     * MyBatis OGNL single-character single-quoted literal pitfalls.
     * All returned offsets are 0-based relative to {@code rawAttrContent}.
     */
    public static @NotNull List<Finding> scanExpression(@Nullable String rawAttrContent) {
        if (rawAttrContent == null || rawAttrContent.isBlank()) {
            return List.of();
        }
        if (rawAttrContent.indexOf('\'') < 0 && !rawAttrContent.contains("&apos;")) {
            return List.of();
        }

        DecodedXml decoded = decodeXmlEntities(rawAttrContent);
        List<Token> tokens = tokenize(decoded, rawAttrContent);
        if (tokens.isEmpty()) {
            return List.of();
        }

        List<Finding> findings = new ArrayList<>();
        // 1. Scan == / != / eq / neq comparisons
        for (int i = 0; i < tokens.size(); i++) {
            Token op = tokens.get(i);
            if (op.type != TokenType.OP_EQ && op.type != TokenType.OP_NEQ) {
                continue;
            }
            int leftStart = findLeftOperandStart(tokens, i - 1);
            int leftEnd = i - 1;
            int rightStart = i + 1;
            int rightEnd = findRightOperandEnd(tokens, i + 1);
            if (leftStart > leftEnd || rightStart > rightEnd) {
                continue;
            }

            Token rightChar = extractBareSingleCharLiteral(tokens, rightStart, rightEnd);
            Token leftChar = extractBareSingleCharLiteral(tokens, leftStart, leftEnd);
            if (rightChar != null && leftChar != null) {
                // Comparing two char literals ('a' == 'b') is valid Character-vs-Character comparison
                continue;
            }

            if (rightChar != null) {
                String leftExpr = sliceDecodedExpr(tokens, leftStart, leftEnd, decoded.text);
                if (shouldSkipOtherOperand(leftExpr)) {
                    continue;
                }
                findings.add(buildFinding(
                    isAsciiDigit(rightChar.charValue) ? Kind.COMPARISON_DIGIT : Kind.COMPARISON_NON_DIGIT,
                    tokens.get(leftStart).rawStart,
                    tokens.get(rightEnd).rawEnd,
                    rightChar,
                    rawAttrContent,
                    leftExpr
                ));
            } else if (leftChar != null) {
                String rightExpr = sliceDecodedExpr(tokens, rightStart, rightEnd, decoded.text);
                if (shouldSkipOtherOperand(rightExpr)) {
                    continue;
                }
                findings.add(buildFinding(
                    isAsciiDigit(leftChar.charValue) ? Kind.COMPARISON_DIGIT : Kind.COMPARISON_NON_DIGIT,
                    tokens.get(leftStart).rawStart,
                    tokens.get(rightEnd).rawEnd,
                    leftChar,
                    rawAttrContent,
                    rightExpr
                ));
            }
        }

        // 2. Scan .equals('a'), .equalsIgnoreCase('a'), 'a'.equals(x), @...@equals(x, 'a')
        for (int i = 0; i < tokens.size(); i++) {
            Token tok = tokens.get(i);
            if (tok.type != TokenType.IDENT || i + 1 >= tokens.size() || tokens.get(i + 1).type != TokenType.LPAREN) {
                continue;
            }
            String methodName = extractMethodName(tok.text);
            if (methodName == null || !EQUALS_METHODS.contains(methodName)) {
                continue;
            }
            int closeParen = findMatchingParen(tokens, i + 1);
            if (closeParen < 0) {
                continue;
            }
            List<int[]> argSpans = splitArguments(tokens, i + 2, closeParen - 1);
            if (argSpans.isEmpty()) {
                continue;
            }

            if (tok.text.startsWith("@")) {
                // Static call: @java.util.Objects@equals(skuCode, 'a') / @...StrUtil@equals(skuCode, 'a')
                if (argSpans.size() < 2) {
                    continue;
                }
                int[] firstArg = argSpans.get(0);
                Token firstChar = extractBareSingleCharLiteral(tokens, firstArg[0], firstArg[1]);
                if (firstChar != null && argSpans.size() == 2) {
                    int[] secondArg = argSpans.get(1);
                    if (extractBareSingleCharLiteral(tokens, secondArg[0], secondArg[1]) == null) {
                        String otherExpr = sliceDecodedExpr(tokens, secondArg[0], secondArg[1], decoded.text);
                        if (!shouldSkipOtherOperand(otherExpr)) {
                            findings.add(buildFinding(
                                Kind.EQUALS_CALL,
                                tok.rawStart,
                                tokens.get(closeParen).rawEnd,
                                firstChar,
                                rawAttrContent,
                                otherExpr
                            ));
                        }
                    }
                    continue;
                }
                String firstExpr = sliceDecodedExpr(tokens, firstArg[0], firstArg[1], decoded.text);
                if (shouldSkipOtherOperand(firstExpr)) {
                    continue;
                }
                for (int a = 1; a < argSpans.size(); a++) {
                    int[] span = argSpans.get(a);
                    Token argChar = extractBareSingleCharLiteral(tokens, span[0], span[1]);
                    if (argChar != null) {
                        findings.add(buildFinding(
                            Kind.EQUALS_CALL,
                            tok.rawStart,
                            tokens.get(closeParen).rawEnd,
                            argChar,
                            rawAttrContent,
                            firstExpr
                        ));
                    }
                }
            } else if (i >= 2 && tokens.get(i - 1).type == TokenType.DOT) {
                // Instance call: receiver.equals('a') or 'a'.equals(skuCode)
                int recvEnd = i - 2;
                int recvStart = findReceiverStart(tokens, recvEnd);
                if (recvStart > recvEnd) {
                    continue;
                }
                Token recvChar = extractBareSingleCharLiteral(tokens, recvStart, recvEnd);
                if (recvChar != null) {
                    // Yoda style: 'a'.equals(skuCode)
                    int[] arg0 = argSpans.get(0);
                    if (extractBareSingleCharLiteral(tokens, arg0[0], arg0[1]) != null) {
                        continue;
                    }
                    String otherExpr = sliceDecodedExpr(tokens, arg0[0], arg0[1], decoded.text);
                    if (shouldSkipOtherOperand(otherExpr)) {
                        continue;
                    }
                    findings.add(buildFinding(
                        Kind.EQUALS_CALL,
                        tokens.get(recvStart).rawStart,
                        tokens.get(closeParen).rawEnd,
                        recvChar,
                        rawAttrContent,
                        otherExpr
                    ));
                } else {
                    // Normal style: skuCode.equals('a') / skuCode.equalsIgnoreCase('a')
                    String recvExpr = sliceDecodedExpr(tokens, recvStart, recvEnd, decoded.text);
                    if (shouldSkipOtherOperand(recvExpr)) {
                        continue;
                    }
                    for (int[] span : argSpans) {
                        Token argChar = extractBareSingleCharLiteral(tokens, span[0], span[1]);
                        if (argChar != null) {
                            findings.add(buildFinding(
                                Kind.EQUALS_CALL,
                                tokens.get(recvStart).rawStart,
                                tokens.get(closeParen).rawEnd,
                                argChar,
                                rawAttrContent,
                                recvExpr
                            ));
                        }
                    }
                }
            }
        }

        return findings;
    }

    /**
     * Converts a double-quoted XML attribute value (e.g. {@code "skuCode != null and skuCode != 'a'"})
     * into a single-quoted XML attribute value with double-quoted OGNL string literals
     * (e.g. {@code 'skuCode != null and skuCode != "a"'}).
     *
     * @return the converted full attribute value text including outer single quotes, or {@code null}
     * if conversion would be unsafe or produce invalid XML/OGNL.
     */
    public static @Nullable String convertAttributeToSingleQuotes(@Nullable String fullXmlAttrValueText) {
        if (fullXmlAttrValueText == null || fullXmlAttrValueText.length() < 2) {
            return null;
        }
        if (fullXmlAttrValueText.charAt(0) != '"'
            || fullXmlAttrValueText.charAt(fullXmlAttrValueText.length() - 1) != '"') {
            return null;
        }
        String inner = fullXmlAttrValueText.substring(1, fullXmlAttrValueText.length() - 1);
        if (inner.contains("&quot;") || inner.contains("&apos;")) {
            return null;
        }

        StringBuilder out = new StringBuilder(fullXmlAttrValueText.length());
        out.append('\'');
        int len = inner.length();
        int i = 0;
        boolean convertedAny = false;
        while (i < len) {
            char c = inner.charAt(i);
            if (c == '\'') {
                int j = i + 1;
                StringBuilder litBody = new StringBuilder();
                boolean closed = false;
                while (j < len) {
                    char ch = inner.charAt(j);
                    if (ch == '\\' && j + 1 < len) {
                        char next = inner.charAt(j + 1);
                        if (next == '\'') {
                            // Unescaped apostrophe inside single-quoted XML attribute is illegal XML
                            return null;
                        }
                        if (next == '"') {
                            litBody.append("\\\"");
                        } else {
                            litBody.append('\\').append(next);
                        }
                        j += 2;
                        continue;
                    }
                    if (ch == '\'') {
                        closed = true;
                        j++;
                        break;
                    }
                    if (ch == '"') {
                        // Raw double quote cannot appear unescaped inside a double-quoted OGNL string without escaping
                        litBody.append("\\\"");
                    } else {
                        litBody.append(ch);
                    }
                    j++;
                }
                if (!closed) {
                    return null;
                }
                out.append('"').append(litBody).append('"');
                convertedAny = true;
                i = j;
                continue;
            }
            if (c == '"') {
                return null;
            }
            out.append(c);
            i++;
        }
        if (!convertedAny) {
            return null;
        }
        out.append('\'');
        return out.toString();
    }

    private static Finding buildFinding(@NotNull Kind kind,
                                        int highlightStart,
                                        int highlightEnd,
                                        @NotNull Token literal,
                                        @NotNull String rawAttrContent,
                                        @Nullable String otherOperandExpr) {
        String rawLit = rawAttrContent.substring(literal.rawStart, literal.rawEnd);
        return new Finding(
            kind,
            highlightStart,
            highlightEnd,
            literal.rawStart,
            literal.rawEnd,
            rawLit,
            literal.rawInner,
            literal.charValue,
            otherOperandExpr
        );
    }

    private static boolean isAsciiDigit(char c) {
        return c >= '0' && c <= '9';
    }

    private static @Nullable String extractMethodName(@NotNull String ident) {
        if (ident.startsWith("@")) {
            int lastAt = ident.lastIndexOf('@');
            if (lastAt > 0 && lastAt + 1 < ident.length()) {
                return ident.substring(lastAt + 1);
            }
            return null;
        }
        return ident;
    }

    private static boolean shouldSkipOtherOperand(@Nullable String expr) {
        if (expr == null) {
            return true;
        }
        String trimmed = stripOuterParens(expr.trim());
        if (trimmed.isEmpty()) {
            return true;
        }
        if ("null".equals(trimmed) || "true".equals(trimmed) || "false".equals(trimmed)) {
            return true;
        }
        // charAt(...) always returns primitive char in Java
        if (trimmed.matches(".*\\.charAt\\s*\\([^()]*\\)$")) {
            return true;
        }
        return false;
    }

    private static @NotNull String stripOuterParens(@NotNull String expr) {
        String current = expr;
        while (current.length() >= 2 && current.charAt(0) == '(' && current.charAt(current.length() - 1) == ')') {
            int depth = 0;
            boolean wrapsWhole = true;
            for (int i = 0; i < current.length(); i++) {
                char c = current.charAt(i);
                if (c == '(') {
                    depth++;
                } else if (c == ')') {
                    depth--;
                    if (depth == 0 && i < current.length() - 1) {
                        wrapsWhole = false;
                        break;
                    }
                }
            }
            if (!wrapsWhole) {
                break;
            }
            current = current.substring(1, current.length() - 1).trim();
        }
        return current;
    }

    private static @Nullable Token extractBareSingleCharLiteral(@NotNull List<Token> tokens, int start, int end) {
        int s = start;
        int e = end;
        while (s < e && tokens.get(s).type == TokenType.LPAREN && tokens.get(e).type == TokenType.RPAREN
            && findMatchingParen(tokens, s) == e) {
            s++;
            e--;
        }
        if (s != e) {
            return null;
        }
        Token tok = tokens.get(s);
        return tok.type == TokenType.SINGLE_QUOTED && tok.singleChar ? tok : null;
    }

    private static int findLeftOperandStart(@NotNull List<Token> tokens, int endIdx) {
        int depth = 0;
        int i = endIdx;
        while (i >= 0) {
            Token t = tokens.get(i);
            if (t.type == TokenType.RPAREN || t.type == TokenType.RBRACKET || t.type == TokenType.RBRACE) {
                depth++;
                i--;
                continue;
            }
            if (t.type == TokenType.LPAREN || t.type == TokenType.LBRACKET || t.type == TokenType.LBRACE) {
                if (depth == 0) {
                    break;
                }
                depth--;
                i--;
                continue;
            }
            if (depth == 0 && (t.type == TokenType.OP_BOUNDARY
                || t.type == TokenType.OP_EQ
                || t.type == TokenType.OP_NEQ
                || t.type == TokenType.COMMA)) {
                break;
            }
            i--;
        }
        return i + 1;
    }

    private static int findRightOperandEnd(@NotNull List<Token> tokens, int startIdx) {
        int depth = 0;
        int i = startIdx;
        while (i < tokens.size()) {
            Token t = tokens.get(i);
            if (t.type == TokenType.LPAREN || t.type == TokenType.LBRACKET || t.type == TokenType.LBRACE) {
                depth++;
                i++;
                continue;
            }
            if (t.type == TokenType.RPAREN || t.type == TokenType.RBRACKET || t.type == TokenType.RBRACE) {
                if (depth == 0) {
                    break;
                }
                depth--;
                i++;
                continue;
            }
            if (depth == 0 && (t.type == TokenType.OP_BOUNDARY
                || t.type == TokenType.OP_EQ
                || t.type == TokenType.OP_NEQ
                || t.type == TokenType.COMMA)) {
                break;
            }
            i++;
        }
        return i - 1;
    }

    private static int findReceiverStart(@NotNull List<Token> tokens, int recvEnd) {
        int depth = 0;
        int i = recvEnd;
        while (i >= 0) {
            Token t = tokens.get(i);
            if (t.type == TokenType.RPAREN || t.type == TokenType.RBRACKET || t.type == TokenType.RBRACE) {
                depth++;
                i--;
                continue;
            }
            if (t.type == TokenType.LPAREN || t.type == TokenType.LBRACKET || t.type == TokenType.LBRACE) {
                if (depth == 0) {
                    break;
                }
                depth--;
                i--;
                continue;
            }
            if (depth == 0) {
                if (t.type == TokenType.IDENT
                    || t.type == TokenType.DOT
                    || t.type == TokenType.SINGLE_QUOTED
                    || t.type == TokenType.DOUBLE_QUOTED) {
                    i--;
                    continue;
                }
                break;
            }
            i--;
        }
        return i + 1;
    }

    private static int findMatchingParen(@NotNull List<Token> tokens, int openParenIdx) {
        int depth = 0;
        for (int i = openParenIdx; i < tokens.size(); i++) {
            TokenType type = tokens.get(i).type;
            if (type == TokenType.LPAREN) {
                depth++;
            } else if (type == TokenType.RPAREN) {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    private static @NotNull List<int[]> splitArguments(@NotNull List<Token> tokens, int start, int end) {
        List<int[]> args = new ArrayList<>();
        if (start > end) {
            return args;
        }
        int depth = 0;
        int argStart = start;
        for (int i = start; i <= end; i++) {
            TokenType type = tokens.get(i).type;
            if (type == TokenType.LPAREN || type == TokenType.LBRACKET || type == TokenType.LBRACE) {
                depth++;
            } else if (type == TokenType.RPAREN || type == TokenType.RBRACKET || type == TokenType.RBRACE) {
                depth--;
            } else if (type == TokenType.COMMA && depth == 0) {
                if (argStart <= i - 1) {
                    args.add(new int[]{argStart, i - 1});
                }
                argStart = i + 1;
            }
        }
        if (argStart <= end) {
            args.add(new int[]{argStart, end});
        }
        return args;
    }

    private static @NotNull String sliceDecodedExpr(@NotNull List<Token> tokens, int start, int end, @NotNull String decodedText) {
        StringBuilder sb = new StringBuilder();
        for (int i = start; i <= end; i++) {
            if (i > start) {
                Token prev = tokens.get(i - 1);
                Token cur = tokens.get(i);
                if (prev.type != TokenType.DOT && cur.type != TokenType.DOT
                    && prev.type != TokenType.LPAREN && cur.type != TokenType.RPAREN
                    && cur.type != TokenType.LPAREN && cur.type != TokenType.LBRACKET
                    && prev.type != TokenType.LBRACKET && cur.type != TokenType.RBRACKET
                    && cur.type != TokenType.COMMA) {
                    sb.append(' ');
                }
            }
            sb.append(tokens.get(i).text);
        }
        return sb.toString().trim();
    }

    private static @NotNull List<Token> tokenize(@NotNull DecodedXml decoded, @NotNull String rawText) {
        String src = decoded.text;
        int len = src.length();
        List<Token> tokens = new ArrayList<>();
        int i = 0;
        while (i < len) {
            char c = src.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
                continue;
            }
            if (c == '\'' || c == '"') {
                int start = i;
                int j = i + 1;
                StringBuilder body = new StringBuilder();
                boolean closed = false;
                while (j < len) {
                    char ch = src.charAt(j);
                    if (ch == '\\' && j + 1 < len) {
                        body.append(ch).append(src.charAt(j + 1));
                        j += 2;
                        continue;
                    }
                    if (ch == c) {
                        closed = true;
                        j++;
                        break;
                    }
                    body.append(ch);
                    j++;
                }
                if (!closed) {
                    break;
                }
                String rawInner = body.toString();
                int rStart = decoded.rawStartOf(start);
                int rEnd = decoded.rawEndOf(j);
                if (c == '\'') {
                    Character single = parseSingleOgnlChar(rawInner);
                    tokens.add(new Token(
                        TokenType.SINGLE_QUOTED,
                        src.substring(start, j),
                        rStart,
                        rEnd,
                        single != null,
                        single != null ? single : 0,
                        rawInner
                    ));
                } else {
                    tokens.add(new Token(
                        TokenType.DOUBLE_QUOTED,
                        src.substring(start, j),
                        rStart,
                        rEnd,
                        false,
                        (char) 0,
                        rawInner
                    ));
                }
                i = j;
                continue;
            }
            if (c == '@') {
                int secondAt = src.indexOf('@', i + 1);
                if (secondAt > i) {
                    int end = secondAt + 1;
                    while (end < len && isIdentPart(src.charAt(end))) {
                        end++;
                    }
                    tokens.add(new Token(
                        TokenType.IDENT,
                        src.substring(i, end),
                        decoded.rawStartOf(i),
                        decoded.rawEndOf(end),
                        false,
                        (char) 0,
                        ""
                    ));
                    i = end;
                    continue;
                }
            }
            if (i + 1 < len) {
                String two = src.substring(i, i + 2);
                TokenType twoType = switch (two) {
                    case "==" -> TokenType.OP_EQ;
                    case "!=" -> TokenType.OP_NEQ;
                    case "&&", "||", "<=", ">=" -> TokenType.OP_BOUNDARY;
                    default -> null;
                };
                if (twoType != null) {
                    tokens.add(new Token(twoType, two, decoded.rawStartOf(i), decoded.rawEndOf(i + 2), false, (char) 0, ""));
                    i += 2;
                    continue;
                }
            }
            if (isIdentStart(c) || Character.isDigit(c)) {
                int start = i;
                while (i < len && isIdentPart(src.charAt(i))) {
                    i++;
                }
                String word = src.substring(start, i);
                String lower = word.toLowerCase(Locale.ROOT);
                TokenType type = switch (lower) {
                    case "eq" -> TokenType.OP_EQ;
                    case "neq" -> TokenType.OP_NEQ;
                    case "and", "or", "not", "lt", "lte", "gt", "gte", "in", "instanceof", "mod", "div" -> TokenType.OP_BOUNDARY;
                    default -> TokenType.IDENT;
                };
                tokens.add(new Token(type, word, decoded.rawStartOf(start), decoded.rawEndOf(i), false, (char) 0, ""));
                continue;
            }
            TokenType oneType = switch (c) {
                case '.' -> TokenType.DOT;
                case ',' -> TokenType.COMMA;
                case '(' -> TokenType.LPAREN;
                case ')' -> TokenType.RPAREN;
                case '[' -> TokenType.LBRACKET;
                case ']' -> TokenType.RBRACKET;
                case '{' -> TokenType.LBRACE;
                case '}' -> TokenType.RBRACE;
                case '<', '>', '?', ':', '!', '+', '-', '*', '/', '%', '=', '&', '|', '^' -> TokenType.OP_BOUNDARY;
                default -> TokenType.OTHER;
            };
            tokens.add(new Token(oneType, String.valueOf(c), decoded.rawStartOf(i), decoded.rawEndOf(i + 1), false, (char) 0, ""));
            i++;
        }
        return tokens;
    }

    /**
     * Evaluates whether the raw inner body of a single-quoted OGNL literal represents
     * exactly one Java {@code char} (following OGNL's escape rules).
     * Returns {@code null} for empty ({@code ''}) or multi-character ({@code 'ab'}, {@code 'saz'}) literals.
     */
    static @Nullable Character parseSingleOgnlChar(@NotNull String rawInner) {
        int len = rawInner.length();
        if (len == 0) {
            return null;
        }
        if (rawInner.charAt(0) != '\\') {
            return len == 1 ? rawInner.charAt(0) : null;
        }
        if (len == 1) {
            return null;
        }
        char esc = rawInner.charAt(1);
        if (esc == 'u') {
            if (len != 6) {
                return null;
            }
            try {
                return (char) Integer.parseInt(rawInner.substring(2, 6), 16);
            } catch (NumberFormatException ex) {
                return null;
            }
        }
        if (esc >= '0' && esc <= '7') {
            if (len > 4) {
                return null;
            }
            for (int k = 1; k < len; k++) {
                char d = rawInner.charAt(k);
                if (d < '0' || d > '7') {
                    return null;
                }
            }
            int code = Integer.parseInt(rawInner.substring(1), 8);
            return code <= 0xFF ? (char) code : null;
        }
        if (len != 2) {
            return null;
        }
        return switch (esc) {
            case 'n' -> '\n';
            case 'r' -> '\r';
            case 't' -> '\t';
            case 'b' -> '\b';
            case 'f' -> '\f';
            case '\\' -> '\\';
            case '\'' -> '\'';
            case '"' -> '"';
            default -> esc;
        };
    }

    private static @NotNull DecodedXml decodeXmlEntities(@NotNull String raw) {
        int len = raw.length();
        StringBuilder sb = new StringBuilder(len);
        int[] starts = new int[len];
        int[] ends = new int[len];
        int outIdx = 0;
        int i = 0;
        while (i < len) {
            char c = raw.charAt(i);
            if (c == '&') {
                int semi = raw.indexOf(';', i + 1);
                if (semi > i + 1 && semi - i <= 10) {
                    String entity = raw.substring(i, semi + 1);
                    String decoded = switch (entity) {
                        case "&lt;" -> "<";
                        case "&gt;" -> ">";
                        case "&amp;" -> "&";
                        case "&quot;" -> "\"";
                        case "&apos;" -> "'";
                        default -> decodeNumericEntity(entity);
                    };
                    if (decoded != null) {
                        for (int k = 0; k < decoded.length(); k++) {
                            if (outIdx >= starts.length) {
                                int newLen = starts.length * 2 + 8;
                                starts = java.util.Arrays.copyOf(starts, newLen);
                                ends = java.util.Arrays.copyOf(ends, newLen);
                            }
                            sb.append(decoded.charAt(k));
                            starts[outIdx] = i;
                            ends[outIdx] = semi + 1;
                            outIdx++;
                        }
                        i = semi + 1;
                        continue;
                    }
                }
            }
            if (outIdx >= starts.length) {
                int newLen = starts.length * 2 + 8;
                starts = java.util.Arrays.copyOf(starts, newLen);
                ends = java.util.Arrays.copyOf(ends, newLen);
            }
            sb.append(c);
            starts[outIdx] = i;
            ends[outIdx] = i + 1;
            outIdx++;
            i++;
        }
        return new DecodedXml(
            sb.toString(),
            java.util.Arrays.copyOf(starts, outIdx),
            java.util.Arrays.copyOf(ends, outIdx)
        );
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

    private static boolean isIdentStart(char c) {
        return Character.isLetter(c) || c == '_' || c == '$';
    }

    private static boolean isIdentPart(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '$';
    }
}
