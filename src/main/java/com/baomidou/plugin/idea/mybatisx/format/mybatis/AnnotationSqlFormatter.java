package com.baomidou.plugin.idea.mybatisx.format.mybatis;

import com.baomidou.plugin.idea.mybatisx.format.config.AnnotationSqlStyle;
import com.baomidou.plugin.idea.mybatisx.format.config.SqlFormatterConfig.ResolvedFormatConfig;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlDialect;
import com.baomidou.plugin.idea.mybatisx.format.engine.FormatResult;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Pure-Java formatter for MyBatis SQL annotations ({@code @Select}, {@code @Insert},
 * {@code @Update}, {@code @Delete}) in {@code .java} and {@code .kt} source files.
 * Used by {@code SqlFormatterFacade.formatContent} and {@code SqlFormatterCli}.
 */
public final class AnnotationSqlFormatter {

    private static final Set<String> STATEMENT_ANNOTATIONS = Set.of("Select", "Insert", "Update", "Delete");
    private static final String SCRIPT_OPEN = "<script>";
    private static final String SCRIPT_CLOSE = "</script>";

    private AnnotationSqlFormatter() {
    }

    public static FormatResult formatSource(String source,
                                            boolean kotlin,
                                            ResolvedFormatConfig config,
                                            SqlDialect dialect,
                                            MybatisSqlFormatter mybatisFormatter,
                                            Integer adaptiveInsertWidth) {
        String dialectId = config.getDialect();
        if (source == null || source.isBlank() || !config.isFormatAnnotationSql()) {
            return new FormatResult(source == null ? "" : source, dialectId, false, false, true, List.of());
        }
        // Quick pre-check to avoid scanning non-mapper files
        if (!containsStatementAnnotationHint(source)) {
            return new FormatResult(source, dialectId, false, false, true, List.of());
        }

        List<Replacement> replacements = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        boolean degraded = false;

        int n = source.length();
        int i = 0;
        while (i < n) {
            char c = source.charAt(i);
            if (c == '/' && i + 1 < n && source.charAt(i + 1) == '/') {
                i = skipLineComment(source, i + 2);
                continue;
            }
            if (c == '/' && i + 1 < n && source.charAt(i + 1) == '*') {
                i = skipBlockComment(source, i + 2);
                continue;
            }
            if (c == '"' && i + 2 < n && source.charAt(i + 1) == '"' && source.charAt(i + 2) == '"') {
                i = skipTextBlock(source, i + 3);
                continue;
            }
            if (c == '"') {
                i = skipQuotedString(source, i + 1, '"');
                continue;
            }
            if (c == '\'') {
                i = skipQuotedString(source, i + 1, '\'');
                continue;
            }
            if (c != '@') {
                i++;
                continue;
            }

            int nameStart = skipWhitespace(source, i + 1);
            int nameEnd = scanQualifiedIdentifierEnd(source, nameStart);
            if (nameEnd <= nameStart) {
                i++;
                continue;
            }
            String qualifiedName = source.substring(nameStart, nameEnd);
            int lastDot = qualifiedName.lastIndexOf('.');
            String simpleName = lastDot >= 0 ? qualifiedName.substring(lastDot + 1) : qualifiedName;
            if (!STATEMENT_ANNOTATIONS.contains(simpleName)) {
                i = nameEnd;
                continue;
            }

            int openParen = skipWhitespace(source, nameEnd);
            if (openParen >= n || source.charAt(openParen) != '(') {
                i = nameEnd;
                continue;
            }
            int closeParen = findMatchingParen(source, openParen);
            if (closeParen < 0) {
                i = openParen + 1;
                continue;
            }

            int valueStart = skipWhitespace(source, openParen + 1);
            if (startsWithValueAssignment(source, valueStart, closeParen)) {
                int eq = source.indexOf('=', valueStart);
                valueStart = skipWhitespace(source, eq + 1);
            }
            int valueEnd = trimTrailingWhitespace(source, valueStart, closeParen);
            if (valueStart < valueEnd) {
                ParsedValue parsed = parseAnnotationValue(source, valueStart, valueEnd, kotlin);
                if (parsed != null) {
                    String baseIndent = lineIndentAt(source, i);
                    FormatOutcome outcome = renderFormattedValue(
                        parsed, baseIndent, kotlin, config, dialect, mybatisFormatter, adaptiveInsertWidth
                    );
                    if (outcome.degraded) {
                        degraded = true;
                    }
                    warnings.addAll(outcome.warnings);
                    if (outcome.text != null && !outcome.text.equals(source.substring(valueStart, valueEnd))) {
                        replacements.add(new Replacement(valueStart, valueEnd, outcome.text));
                    }
                }
            }
            i = closeParen + 1;
        }

        if (replacements.isEmpty()) {
            return new FormatResult(source, dialectId, false, degraded, false, warnings);
        }
        StringBuilder out = new StringBuilder(source);
        for (int idx = replacements.size() - 1; idx >= 0; idx--) {
            Replacement r = replacements.get(idx);
            out.replace(r.start, r.end, r.text);
        }
        return new FormatResult(out.toString(), dialectId, false, degraded, false, warnings);
    }

    private static boolean containsStatementAnnotationHint(String source) {
        return source.contains("@Select")
            || source.contains("@Insert")
            || source.contains("@Update")
            || source.contains("@Delete")
            || source.contains("annotations.Select")
            || source.contains("annotations.Insert")
            || source.contains("annotations.Update")
            || source.contains("annotations.Delete");
    }

    private static FormatOutcome renderFormattedValue(ParsedValue parsed,
                                                      String baseIndent,
                                                      boolean kotlin,
                                                      ResolvedFormatConfig config,
                                                      SqlDialect dialect,
                                                      MybatisSqlFormatter mybatisFormatter,
                                                      Integer adaptiveInsertWidth) {
        String sql = parsed.sql;
        if (sql == null || sql.isBlank()) {
            return new FormatOutcome(null, false, List.of());
        }
        String trimmed = sql.trim();
        String lower = trimmed.toLowerCase(Locale.ROOT);
        boolean script = lower.startsWith(SCRIPT_OPEN) && lower.endsWith(SCRIPT_CLOSE)
            && trimmed.length() >= SCRIPT_OPEN.length() + SCRIPT_CLOSE.length();
        String body = script
            ? trimmed.substring(SCRIPT_OPEN.length(), trimmed.length() - SCRIPT_CLOSE.length())
            : trimmed;
        if (body.isBlank()) {
            return new FormatOutcome(null, false, List.of());
        }

        AnnotationSqlStyle style = config.getAnnotationSqlStyle();
        AnnotationSqlStyle effectiveStyle = style == AnnotationSqlStyle.PRESERVE
            ? parsed.detectedStyle
            : style;

        String indentUnit = "    ";
        String continuationIndent = "        ";
        String targetIndent = effectiveStyle == AnnotationSqlStyle.STRING_CONCAT
            ? baseIndent + continuationIndent
            : baseIndent + indentUnit;
        Integer effectiveWidth = adaptiveInsertWidth == null
            ? null
            : Math.max(20, adaptiveInsertWidth - targetIndent.length());

        FormatResult result = mybatisFormatter.formatStandaloneSqlOrDynamic(body, config, dialect, effectiveWidth);
        if (result.isSkipped() || result.getFormattedText().isBlank()) {
            return new FormatOutcome(null, result.isDegraded(), result.getWarnings());
        }

        List<String> lines = new ArrayList<>(Arrays.asList(stripTrailingNewlines(result.getFormattedText()).split("\r?\n", -1)));
        for (int i = 0; i < lines.size(); i++) {
            lines.set(i, stripTrailingSpaces(lines.get(i)));
        }
        if (script) {
            String unit = config.indentUnit();
            List<String> wrapped = new ArrayList<>(lines.size() + 2);
            wrapped.add(SCRIPT_OPEN);
            for (String line : lines) {
                wrapped.add(line.isEmpty() ? line : unit + line);
            }
            wrapped.add(SCRIPT_CLOSE);
            lines = wrapped;
        }

        String rendered = switch (effectiveStyle) {
            case TEXT_BLOCK -> renderTextBlock(lines, baseIndent + indentUnit);
            case STRING_ARRAY -> renderArray(lines, baseIndent, baseIndent + indentUnit, kotlin);
            case STRING_CONCAT -> renderConcatenation(lines, baseIndent + continuationIndent);
            case PRESERVE -> renderSingleLine(lines);
        };
        return new FormatOutcome(rendered, result.isDegraded(), result.getWarnings());
    }

    private static ParsedValue parseAnnotationValue(String s, int start, int end, boolean kotlin) {
        if (start >= end) {
            return null;
        }
        char first = s.charAt(start);
        char last = s.charAt(end - 1);
        if ((first == '{' && last == '}') || (kotlin && first == '[' && last == ']')) {
            List<String> elements = parseArrayElements(s, start + 1, end - 1, kotlin);
            if (elements == null || elements.isEmpty()) {
                return null;
            }
            if (elements.size() == 1 && s.substring(start + 1, end - 1).trim().startsWith("\"\"\"")) {
                return new ParsedValue(elements.get(0), AnnotationSqlStyle.TEXT_BLOCK);
            }
            StringBuilder joined = new StringBuilder();
            for (String part : elements) {
                joined.append(part).append(' ');
            }
            return new ParsedValue(joined.toString(), AnnotationSqlStyle.STRING_ARRAY);
        }

        List<StringLiteralToken> tokens = parsePlusSeparatedStrings(s, start, end, kotlin);
        if (tokens == null || tokens.isEmpty()) {
            return null;
        }
        if (tokens.size() == 1) {
            StringLiteralToken tok = tokens.get(0);
            if (tok.textBlock) {
                return new ParsedValue(tok.value, AnnotationSqlStyle.TEXT_BLOCK);
            }
            return new ParsedValue(tok.value, AnnotationSqlStyle.PRESERVE);
        }
        StringBuilder joined = new StringBuilder();
        boolean hasTextBlock = false;
        for (StringLiteralToken tok : tokens) {
            hasTextBlock |= tok.textBlock;
            joined.append(tok.value);
        }
        return new ParsedValue(joined.toString(), hasTextBlock ? AnnotationSqlStyle.TEXT_BLOCK : AnnotationSqlStyle.STRING_CONCAT);
    }

    private static List<String> parseArrayElements(String s, int start, int end, boolean kotlin) {
        List<String> items = new ArrayList<>();
        int i = skipWhitespaceAndComments(s, start, end);
        while (i < end) {
            StringLiteralToken tok = readStringLiteral(s, i, end, kotlin);
            if (tok == null) {
                return null;
            }
            items.add(tok.value);
            i = skipWhitespaceAndComments(s, tok.nextIndex, end);
            if (i < end) {
                if (s.charAt(i) != ',') {
                    return null;
                }
                i = skipWhitespaceAndComments(s, i + 1, end);
            }
        }
        return items;
    }

    private static List<StringLiteralToken> parsePlusSeparatedStrings(String s, int start, int end, boolean kotlin) {
        List<StringLiteralToken> tokens = new ArrayList<>();
        int i = skipWhitespaceAndComments(s, start, end);
        while (i < end) {
            StringLiteralToken tok = readStringLiteral(s, i, end, kotlin);
            if (tok == null) {
                return null;
            }
            tokens.add(tok);
            i = skipWhitespaceAndComments(s, tok.nextIndex, end);
            if (i < end) {
                if (s.charAt(i) != '+') {
                    return null;
                }
                i = skipWhitespaceAndComments(s, i + 1, end);
            }
        }
        return tokens;
    }

    private static StringLiteralToken readStringLiteral(String s, int start, int end, boolean kotlin) {
        if (start + 5 < end && s.startsWith("\"\"\"", start)) {
            int contentStart = start + 3;
            int close = s.indexOf("\"\"\"", contentStart);
            if (close < 0 || close + 3 > end) {
                return null;
            }
            String raw = s.substring(contentStart, close);
            if (kotlin && containsKotlinInterpolation(raw)) {
                return null;
            }
            return new StringLiteralToken(unescapeTextBlock(raw), true, close + 3);
        }
        if (start < end && s.charAt(start) == '"') {
            StringBuilder sb = new StringBuilder();
            int i = start + 1;
            while (i < end) {
                char c = s.charAt(i);
                if (c == '\n' || c == '\r') {
                    return null;
                }
                if (c == '"') {
                    String val = sb.toString();
                    if (kotlin && containsKotlinInterpolation(val)) {
                        return null;
                    }
                    return new StringLiteralToken(val, false, i + 1);
                }
                if (c == '\\' && i + 1 < end) {
                    char next = s.charAt(i + 1);
                    switch (next) {
                        case 'n' -> sb.append('\n');
                        case 'r' -> sb.append('\r');
                        case 't' -> sb.append('\t');
                        case '\\' -> sb.append('\\');
                        case '"' -> sb.append('"');
                        case '\'' -> sb.append('\'');
                        case '$' -> sb.append('$');
                        default -> sb.append(next);
                    }
                    i += 2;
                    continue;
                }
                if (kotlin && c == '$') {
                    return null;
                }
                sb.append(c);
                i++;
            }
        }
        return null;
    }

    private static boolean containsKotlinInterpolation(String raw) {
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '\\') {
                i++;
                continue;
            }
            if (c == '$' && i + 1 < raw.length()) {
                char next = raw.charAt(i + 1);
                if (next == '{' || Character.isJavaIdentifierStart(next)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String unescapeTextBlock(String raw) {
        String normalized = raw.replace("\r\n", "\n");
        if (normalized.startsWith("\n")) {
            normalized = normalized.substring(1);
        }
        return normalized.stripIndent().replace("\\\"\"\"", "\"\"\"");
    }

    private static String renderTextBlock(List<String> lines, String contentIndent) {
        StringBuilder sb = new StringBuilder("\"\"\"\n");
        for (String line : lines) {
            if (!line.isEmpty()) {
                sb.append(contentIndent).append(line.replace("\\", "\\\\").replace("\"\"\"", "\\\"\"\""));
            }
            sb.append('\n');
        }
        sb.append(contentIndent).append("\"\"\"");
        return sb.toString();
    }

    private static String renderArray(List<String> lines, String closingIndent, String elementIndent, boolean kotlin) {
        StringBuilder sb = new StringBuilder(kotlin ? "[\n" : "{\n");
        List<String> nonEmpty = lines.stream().filter(l -> !l.isBlank()).toList();
        for (int i = 0; i < nonEmpty.size(); i++) {
            sb.append(elementIndent).append('"').append(escapeJavaString(nonEmpty.get(i))).append('"');
            if (i < nonEmpty.size() - 1) {
                sb.append(',');
            }
            sb.append('\n');
        }
        sb.append(closingIndent).append(kotlin ? ']' : '}');
        return sb.toString();
    }

    private static String renderConcatenation(List<String> lines, String continuationIndent) {
        List<String> nonEmpty = lines.stream().filter(l -> !l.isBlank()).toList();
        if (nonEmpty.isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < nonEmpty.size(); i++) {
            boolean last = i == nonEmpty.size() - 1;
            String line = nonEmpty.get(i);
            if (!last && line.contains("--")) {
                line = line + "\n";
            } else if (!last) {
                line = line + " ";
            }
            if (i > 0) {
                sb.append(" +\n").append(continuationIndent);
            }
            sb.append('"').append(escapeJavaString(line)).append('"');
        }
        return sb.toString();
    }

    private static String renderSingleLine(List<String> lines) {
        StringBuilder sb = new StringBuilder();
        for (String line : lines) {
            String t = line.trim();
            if (t.isEmpty()) {
                continue;
            }
            if (t.contains("--")) {
                return null;
            }
            if (sb.length() > 0) {
                sb.append(' ');
            }
            sb.append(t);
        }
        return sb.length() == 0 ? null : "\"" + escapeJavaString(sb.toString()) + "\"";
    }

    private static String escapeJavaString(String text) {
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '\\' -> sb.append("\\\\");
                case '"' -> sb.append("\\\"");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> sb.append(c);
            }
        }
        return sb.toString();
    }

    private static boolean startsWithValueAssignment(String s, int start, int limit) {
        if (start + 5 > limit || !s.startsWith("value", start)) {
            return false;
        }
        int afterName = skipWhitespace(s, start + 5);
        return afterName < limit && s.charAt(afterName) == '=';
    }

    private static int findMatchingParen(String s, int openParen) {
        int depth = 0;
        int n = s.length();
        int i = openParen;
        while (i < n) {
            char c = s.charAt(i);
            if (c == '/' && i + 1 < n && s.charAt(i + 1) == '/') {
                i = skipLineComment(s, i + 2);
                continue;
            }
            if (c == '/' && i + 1 < n && s.charAt(i + 1) == '*') {
                i = skipBlockComment(s, i + 2);
                continue;
            }
            if (c == '"' && i + 2 < n && s.charAt(i + 1) == '"' && s.charAt(i + 2) == '"') {
                i = skipTextBlock(s, i + 3);
                continue;
            }
            if (c == '"') {
                i = skipQuotedString(s, i + 1, '"');
                continue;
            }
            if (c == '\'') {
                i = skipQuotedString(s, i + 1, '\'');
                continue;
            }
            if (c == '(') {
                depth++;
            } else if (c == ')') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
            i++;
        }
        return -1;
    }

    private static int skipWhitespace(String s, int i) {
        while (i < s.length() && Character.isWhitespace(s.charAt(i))) {
            i++;
        }
        return i;
    }

    private static int skipWhitespaceAndComments(String s, int i, int end) {
        while (i < end) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
            } else if (c == '/' && i + 1 < end && s.charAt(i + 1) == '/') {
                i = Math.min(end, skipLineComment(s, i + 2));
            } else if (c == '/' && i + 1 < end && s.charAt(i + 1) == '*') {
                i = Math.min(end, skipBlockComment(s, i + 2));
            } else {
                break;
            }
        }
        return i;
    }

    private static int trimTrailingWhitespace(String s, int start, int end) {
        while (end > start && Character.isWhitespace(s.charAt(end - 1))) {
            end--;
        }
        return end;
    }

    private static int scanQualifiedIdentifierEnd(String s, int start) {
        int i = start;
        if (i >= s.length() || !Character.isJavaIdentifierStart(s.charAt(i))) {
            return start;
        }
        while (i < s.length()) {
            char c = s.charAt(i);
            if (Character.isJavaIdentifierPart(c) || c == '.') {
                i++;
            } else {
                break;
            }
        }
        return i;
    }

    private static int skipLineComment(String s, int i) {
        while (i < s.length() && s.charAt(i) != '\n') {
            i++;
        }
        return i;
    }

    private static int skipBlockComment(String s, int i) {
        int close = s.indexOf("*/", i);
        return close < 0 ? s.length() : close + 2;
    }

    private static int skipTextBlock(String s, int i) {
        int close = s.indexOf("\"\"\"", i);
        return close < 0 ? s.length() : close + 3;
    }

    private static int skipQuotedString(String s, int i, char quote) {
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == '\\') {
                i += 2;
                continue;
            }
            if (c == quote) {
                return i + 1;
            }
            i++;
        }
        return s.length();
    }

    private static String lineIndentAt(String s, int offset) {
        int lineStart = offset;
        while (lineStart > 0 && s.charAt(lineStart - 1) != '\n') {
            lineStart--;
        }
        int i = lineStart;
        while (i < offset && (s.charAt(i) == ' ' || s.charAt(i) == '\t')) {
            i++;
        }
        return s.substring(lineStart, i);
    }

    private static String stripTrailingNewlines(String text) {
        int end = text.length();
        while (end > 0 && (text.charAt(end - 1) == '\n' || text.charAt(end - 1) == '\r')) {
            end--;
        }
        return text.substring(0, end);
    }

    private static String stripTrailingSpaces(String text) {
        int end = text.length();
        while (end > 0 && (text.charAt(end - 1) == ' ' || text.charAt(end - 1) == '\t')) {
            end--;
        }
        return text.substring(0, end);
    }

    private record StringLiteralToken(String value, boolean textBlock, int nextIndex) {
    }

    private record ParsedValue(String sql, AnnotationSqlStyle detectedStyle) {
    }

    private record FormatOutcome(String text, boolean degraded, List<String> warnings) {
    }

    private record Replacement(int start, int end, String text) {
    }
}
