package com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Pure-Java formatters for built-in query result copy rules (CSV/TSV/Pipe/Semicolon,
 * SQL IN, SQL Insert, SQL Insert Multirow, SQL Update with PK/unique-index targeting,
 * Where Clause, SQL Delete, JSON, JSON Lines, Markdown, HTML, XML, Pretty, and One-Row).
 */
public final class BuiltInResultFormatters {

    private static final Pattern SAFE_IDENTIFIER = Pattern.compile("[a-zA-Z_][a-zA-Z0-9_]*");
    private static final Pattern PLAIN_NUMBER = Pattern.compile("-?\\d+(\\.\\d+)?");

    private BuiltInResultFormatters() {
    }

    public static @NotNull String formatCsv(@NotNull ResultSelectionData rawData, @NotNull CsvFormatSpec format) {
        ResultSelectionData data = rawData.filtered();
        if (data.getColumnCount() == 0) {
            return "";
        }
        String valSep = format.getValueSeparator();
        String recSep = format.getRecordSeparator();
        String rowPrefix = format.getRowPrefix();
        String rowSuffix = format.getRowSuffix();
        String colPrefix = format.getColumnPrefix();
        String colSuffix = format.getColumnSuffix();
        String nullText = format.getNullText();
        String quote = format.getQuoteChar();
        CsvFormatSpec.QuotationPolicy policy = format.resolveQuotationPolicy();
        CsvFormatSpec.EscapeMethod escape = format.resolveEscapeMethod();
        boolean trim = format.isTrimWhitespace();

        StringBuilder out = new StringBuilder(Math.max(128, data.getRowCount() * data.getColumnCount() * 12));
        boolean wroteLine = false;

        if (format.isFirstRowIsHeader()) {
            out.append(rowPrefix);
            for (int c = 0; c < data.getColumnCount(); c++) {
                if (c > 0) {
                    out.append(valSep);
                }
                out.append(colPrefix);
                out.append(formatCsvField(data.getColumns().get(c).name(), valSep, quote, policy, escape, trim));
                out.append(colSuffix);
            }
            out.append(rowSuffix);
            wroteLine = true;
        }

        for (int r = 0; r < data.getRowCount(); r++) {
            if (wroteLine) {
                out.append(recSep);
            }
            out.append(rowPrefix);
            for (int c = 0; c < data.getColumnCount(); c++) {
                if (c > 0) {
                    out.append(valSep);
                }
                out.append(colPrefix);
                if (!data.isCellSelected(r, c)) {
                    // Preserve column alignment for non-contiguous selections
                    out.append(colSuffix);
                    continue;
                }
                Object value = data.getValueAt(r, c);
                if (value == null) {
                    out.append(nullText);
                } else {
                    String text = valueToPlainString(value);
                    out.append(formatCsvField(text, valSep, quote, policy, escape, trim));
                }
                out.append(colSuffix);
            }
            out.append(rowSuffix);
            wroteLine = true;
        }
        return out.toString();
    }

    private static @NotNull String formatCsvField(@NotNull String raw,
                                                  @NotNull String valSep,
                                                  @NotNull String quote,
                                                  @NotNull CsvFormatSpec.QuotationPolicy policy,
                                                  @NotNull CsvFormatSpec.EscapeMethod escape,
                                                  boolean trim) {
        String text = trim ? raw.trim() : raw;
        if (quote.isEmpty() || policy == CsvFormatSpec.QuotationPolicy.NEVER) {
            return text;
        }
        boolean mustQuote = policy == CsvFormatSpec.QuotationPolicy.ALWAYS
            || (!valSep.isEmpty() && text.contains(valSep))
            || text.contains(quote)
            || text.contains("\n")
            || text.contains("\r");
        if (!mustQuote) {
            return text;
        }
        String escaped;
        if (escape == CsvFormatSpec.EscapeMethod.BACKSLASH) {
            escaped = text.replace("\\", "\\\\").replace(quote, "\\" + quote);
        } else {
            escaped = text.replace(quote, quote + quote);
        }
        return quote + escaped + quote;
    }

    public static @NotNull String formatSqlIn(@NotNull ResultSelectionData rawData) {
        ResultSelectionData data = rawData.filtered();
        if (data.isEmpty()) {
            return "";
        }
        String dialect = data.getDialectId();
        if (data.getColumnCount() == 1) {
            ResultColumnMeta col = data.getColumns().get(0);
            Set<String> literals = new LinkedHashSet<>();
            for (int r = 0; r < data.getRowCount(); r++) {
                if (!data.isCellSelected(r, 0)) {
                    continue;
                }
                literals.add(formatSqlLiteral(data.getValueAt(r, 0), col, dialect));
            }
            if (literals.isEmpty()) {
                return "";
            }
            return "(" + String.join(", ", literals) + ")";
        }

        Set<String> tuples = new LinkedHashSet<>();
        for (int r = 0; r < data.getRowCount(); r++) {
            List<String> vals = new ArrayList<>();
            for (int c = 0; c < data.getColumnCount(); c++) {
                if (!data.isCellSelected(r, c)) {
                    continue;
                }
                ResultColumnMeta col = data.getColumns().get(c);
                vals.add(formatSqlLiteral(data.getValueAt(r, c), col, dialect));
            }
            if (vals.isEmpty()) {
                continue;
            }
            tuples.add(vals.size() == 1 ? vals.get(0) : "(" + String.join(", ", vals) + ")");
        }
        if (tuples.isEmpty()) {
            return "";
        }
        return "(" + String.join(", ", tuples) + ")";
    }

    public static @NotNull String formatSqlInsert(@NotNull ResultSelectionData rawData) {
        ResultSelectionData data = rawData.filtered();
        if (data.isEmpty()) {
            return "";
        }
        String dialect = data.getDialectId();
        String table = quoteTableName(data.getEffectiveTableName(), dialect);
        StringBuilder out = new StringBuilder(data.getRowCount() * 64);

        for (int r = 0; r < data.getRowCount(); r++) {
            List<String> cols = new ArrayList<>();
            List<String> vals = new ArrayList<>();
            for (int c = 0; c < data.getColumnCount(); c++) {
                if (!data.isCellSelected(r, c)) {
                    continue;
                }
                ResultColumnMeta meta = data.getColumns().get(c);
                cols.add(quoteIdentifier(meta.name(), dialect));
                vals.add(formatSqlLiteral(data.getValueAt(r, c), meta, dialect));
            }
            if (cols.isEmpty()) {
                continue;
            }
            if (out.length() > 0) {
                out.append('\n');
            }
            out.append("INSERT INTO ")
                .append(table)
                .append(" (")
                .append(String.join(", ", cols))
                .append(") VALUES (")
                .append(String.join(", ", vals))
                .append(");");
        }
        return out.toString();
    }

    public static @NotNull String formatSqlInsertMultirow(@NotNull ResultSelectionData rawData) {
        ResultSelectionData data = rawData.filtered();
        if (data.isEmpty()) {
            return "";
        }
        String dialect = data.getDialectId();
        String lowerDialect = dialect == null ? "" : dialect.toLowerCase(Locale.ROOT);
        boolean isOracle = lowerDialect.contains("oracle");
        String table = quoteTableName(data.getEffectiveTableName(), dialect);

        // Group consecutive rows sharing the exact same selected column list so sparse selections stay valid SQL.
        List<String> statements = new ArrayList<>();
        List<Integer> currentCols = null;
        List<String> currentTuples = new ArrayList<>();

        for (int r = 0; r < data.getRowCount(); r++) {
            List<Integer> rowCols = new ArrayList<>();
            List<String> rowVals = new ArrayList<>();
            for (int c = 0; c < data.getColumnCount(); c++) {
                if (!data.isCellSelected(r, c)) {
                    continue;
                }
                ResultColumnMeta meta = data.getColumns().get(c);
                rowCols.add(c);
                rowVals.add(formatSqlLiteral(data.getValueAt(r, c), meta, dialect));
            }
            if (rowCols.isEmpty()) {
                continue;
            }
            if (currentCols != null && !currentCols.equals(rowCols)) {
                statements.add(buildMultirowInsertStatement(table, data.getColumns(), currentCols, currentTuples, dialect, isOracle));
                currentTuples.clear();
            }
            currentCols = rowCols;
            currentTuples.add("(" + String.join(", ", rowVals) + ")");
        }
        if (currentCols != null && !currentTuples.isEmpty()) {
            statements.add(buildMultirowInsertStatement(table, data.getColumns(), currentCols, currentTuples, dialect, isOracle));
        }
        return String.join("\n", statements);
    }

    private static @NotNull String buildMultirowInsertStatement(@NotNull String table,
                                                                @NotNull List<ResultColumnMeta> allColumns,
                                                                @NotNull List<Integer> colIndices,
                                                                @NotNull List<String> valueTuples,
                                                                @Nullable String dialect,
                                                                boolean isOracle) {
        List<String> quotedCols = new ArrayList<>(colIndices.size());
        for (int idx : colIndices) {
            quotedCols.add(quoteIdentifier(allColumns.get(idx).name(), dialect));
        }
        String colList = String.join(", ", quotedCols);
        if (valueTuples.size() == 1) {
            return "INSERT INTO " + table + " (" + colList + ") VALUES " + valueTuples.get(0) + ";";
        }
        if (isOracle) {
            StringBuilder sb = new StringBuilder();
            sb.append("INSERT ALL\n");
            for (String tuple : valueTuples) {
                sb.append("  INTO ").append(table).append(" (").append(colList).append(") VALUES ").append(tuple).append('\n');
            }
            sb.append("SELECT 1 FROM DUAL;");
            return sb.toString();
        }
        StringBuilder sb = new StringBuilder();
        sb.append("INSERT INTO ").append(table).append(" (").append(colList).append(")\nVALUES ");
        for (int i = 0; i < valueTuples.size(); i++) {
            if (i > 0) {
                sb.append(",\n       ");
            }
            sb.append(valueTuples.get(i));
        }
        sb.append(';');
        return sb.toString();
    }

    public static @NotNull String formatSqlUpdate(@NotNull ResultSelectionData rawData) {
        return formatSqlUpdate(rawData, null);
    }

    public static @NotNull String formatSqlUpdate(@NotNull ResultSelectionData rawData,
                                                  @Nullable String updateKeyToken) {
        ResultSelectionData data = rawData.filtered();
        if (data.isEmpty()) {
            return "";
        }
        String dialect = data.getDialectId();
        String table = quoteTableName(data.getEffectiveTableName(), dialect);
        StringBuilder out = new StringBuilder(data.getRowCount() * 64);

        for (int r = 0; r < data.getRowCount(); r++) {
            List<Integer> selectedCols = new ArrayList<>();
            for (int c = 0; c < data.getColumnCount(); c++) {
                if (data.isCellSelected(r, c)) {
                    selectedCols.add(c);
                }
            }
            if (selectedCols.isEmpty()) {
                continue;
            }
            List<Integer> keyCols = resolveWhereKeyColumns(data, selectedCols, updateKeyToken, true);
            Set<Integer> keyColSet = new LinkedHashSet<>(keyCols);
            boolean skipKeyColsInSet = selectedCols.size() > keyColSet.size();

            List<String> assignments = new ArrayList<>();
            for (int c : selectedCols) {
                if (skipKeyColsInSet && keyColSet.contains(c)) {
                    continue;
                }
                ResultColumnMeta meta = data.getColumns().get(c);
                assignments.add(quoteIdentifier(meta.name(), dialect)
                    + " = "
                    + formatSqlLiteral(data.getValueAt(r, c), meta, dialect));
            }
            List<String> whereParts = new ArrayList<>(keyCols.size());
            for (int keyCol : keyCols) {
                ResultColumnMeta keyMeta = data.getColumns().get(keyCol);
                whereParts.add(buildEqualsPredicate(keyMeta, data.getValueAt(r, keyCol), dialect));
            }

            if (out.length() > 0) {
                out.append('\n');
            }
            out.append("UPDATE ")
                .append(table)
                .append(" SET ")
                .append(String.join(", ", assignments))
                .append(" WHERE ")
                .append(String.join(" AND ", whereParts))
                .append(';');
        }
        return out.toString();
    }

    public static @NotNull String formatSqlDelete(@NotNull ResultSelectionData rawData) {
        return formatSqlDelete(rawData, null);
    }

    public static @NotNull String formatSqlDelete(@NotNull ResultSelectionData rawData,
                                                  @Nullable String keyToken) {
        ResultSelectionData data = rawData.filtered();
        if (data.isEmpty()) {
            return "";
        }
        String dialect = data.getDialectId();
        String table = quoteTableName(data.getEffectiveTableName(), dialect);
        StringBuilder out = new StringBuilder(data.getRowCount() * 48);

        for (int r = 0; r < data.getRowCount(); r++) {
            List<Integer> selectedCols = new ArrayList<>();
            for (int c = 0; c < data.getColumnCount(); c++) {
                if (data.isCellSelected(r, c)) {
                    selectedCols.add(c);
                }
            }
            if (selectedCols.isEmpty()) {
                continue;
            }
            List<Integer> keyCols = resolveWhereKeyColumns(data, selectedCols, keyToken, false);
            List<String> whereParts = new ArrayList<>(keyCols.size());
            for (int keyCol : keyCols) {
                ResultColumnMeta meta = data.getColumns().get(keyCol);
                whereParts.add(buildEqualsPredicate(meta, data.getValueAt(r, keyCol), dialect));
            }
            if (out.length() > 0) {
                out.append('\n');
            }
            out.append("DELETE FROM ")
                .append(table)
                .append(" WHERE ")
                .append(String.join(" AND ", whereParts))
                .append(';');
        }
        return out.toString();
    }

    public static @NotNull String formatWhereClause(@NotNull ResultSelectionData rawData) {
        ResultSelectionData data = rawData.filtered();
        if (data.isEmpty()) {
            return "";
        }
        String dialect = data.getDialectId();

        // Single-column fast path: col = v / col IN (v1, v2, ...)
        if (data.getColumnCount() == 1) {
            ResultColumnMeta col = data.getColumns().get(0);
            String quotedCol = quoteIdentifier(col.name(), dialect);
            Set<String> nonNullLiterals = new LinkedHashSet<>();
            boolean hasNull = false;
            for (int r = 0; r < data.getRowCount(); r++) {
                if (!data.isCellSelected(r, 0)) {
                    continue;
                }
                Object val = data.getValueAt(r, 0);
                if (val == null) {
                    hasNull = true;
                } else {
                    nonNullLiterals.add(formatSqlLiteral(val, col, dialect));
                }
            }
            if (nonNullLiterals.isEmpty() && !hasNull) {
                return "";
            }
            if (nonNullLiterals.isEmpty()) {
                return quotedCol + " IS NULL";
            }
            String mainExpr;
            if (nonNullLiterals.size() == 1) {
                mainExpr = quotedCol + " = " + nonNullLiterals.iterator().next();
            } else {
                mainExpr = quotedCol + " IN (" + String.join(", ", nonNullLiterals) + ")";
            }
            return hasNull ? "(" + mainExpr + " OR " + quotedCol + " IS NULL)" : mainExpr;
        }

        // Multi-column path: (c1 = v1 AND c2 = v2) OR (...)
        List<String> rowPredicates = new ArrayList<>();
        for (int r = 0; r < data.getRowCount(); r++) {
            List<String> parts = new ArrayList<>();
            for (int c = 0; c < data.getColumnCount(); c++) {
                if (!data.isCellSelected(r, c)) {
                    continue;
                }
                ResultColumnMeta col = data.getColumns().get(c);
                parts.add(buildEqualsPredicate(col, data.getValueAt(r, c), dialect));
            }
            if (!parts.isEmpty()) {
                String expr = String.join(" AND ", parts);
                rowPredicates.add(parts.size() > 1 ? "(" + expr + ")" : expr);
            }
        }
        return String.join("\n  OR ", rowPredicates);
    }

    public static @NotNull String formatJson(@NotNull ResultSelectionData rawData) {
        ResultSelectionData data = rawData.filtered();
        if (data.isEmpty()) {
            return "[]";
        }
        StringBuilder out = new StringBuilder(data.getRowCount() * 64);
        out.append("[\n");
        boolean firstRow = true;
        for (int r = 0; r < data.getRowCount(); r++) {
            String rowObj = formatJsonRowObject(data, r, true);
            if (rowObj == null) {
                continue;
            }
            if (!firstRow) {
                out.append(",\n");
            }
            out.append(rowObj);
            firstRow = false;
        }
        if (!firstRow) {
            out.append('\n');
        }
        out.append(']');
        return out.toString();
    }

    public static @NotNull String formatJsonLines(@NotNull ResultSelectionData rawData) {
        ResultSelectionData data = rawData.filtered();
        if (data.isEmpty()) {
            return "";
        }
        List<String> lines = new ArrayList<>(data.getRowCount());
        for (int r = 0; r < data.getRowCount(); r++) {
            String rowObj = formatJsonRowObject(data, r, false);
            if (rowObj != null) {
                lines.add(rowObj);
            }
        }
        return String.join("\n", lines);
    }

    private static @Nullable String formatJsonRowObject(@NotNull ResultSelectionData data, int rowIdx, boolean pretty) {
        StringBuilder sb = new StringBuilder();
        boolean any = false;
        sb.append(pretty ? "  {\n" : "{");
        for (int c = 0; c < data.getColumnCount(); c++) {
            if (!data.isCellSelected(rowIdx, c)) {
                continue;
            }
            if (any) {
                sb.append(pretty ? ",\n" : ", ");
            }
            if (pretty) {
                sb.append("    ");
            }
            ResultColumnMeta col = data.getColumns().get(c);
            sb.append('"').append(escapeJsonString(col.name())).append("\": ");
            sb.append(formatJsonLiteral(data.getValueAt(rowIdx, c), col));
            any = true;
        }
        if (!any) {
            return null;
        }
        sb.append(pretty ? "\n  }" : "}");
        return sb.toString();
    }

    private static @NotNull String formatJsonLiteral(@Nullable Object value, @NotNull ResultColumnMeta col) {
        if (value == null) {
            return "null";
        }
        if (value instanceof BigDecimal bd) {
            return bd.toPlainString();
        }
        if (value instanceof Double d) {
            return Double.isFinite(d) ? Double.toString(d) : "\"" + d + "\"";
        }
        if (value instanceof Float f) {
            return Float.isFinite(f) ? Float.toString(f) : "\"" + f + "\"";
        }
        if (value instanceof Number || value instanceof Boolean) {
            return String.valueOf(value);
        }
        String text = valueToPlainString(value);
        if (col.isNumeric() && PLAIN_NUMBER.matcher(text.trim()).matches()) {
            return text.trim();
        }
        if (col.isBoolean()) {
            String lower = text.trim().toLowerCase(Locale.ROOT);
            if ("true".equals(lower) || "false".equals(lower)) {
                return lower;
            }
        }
        return "\"" + escapeJsonString(text) + "\"";
    }

    private static @NotNull String escapeJsonString(@NotNull String raw) {
        StringBuilder sb = new StringBuilder(raw.length() + 8);
        for (int i = 0; i < raw.length(); i++) {
            char ch = raw.charAt(i);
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
                        sb.append(String.format("\\u%04x", (int) ch));
                    } else {
                        sb.append(ch);
                    }
                }
            }
        }
        return sb.toString();
    }

    public static @NotNull String formatMarkdown(@NotNull ResultSelectionData rawData) {
        ResultSelectionData data = rawData.filtered();
        if (data.getColumnCount() == 0) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        out.append('|');
        for (ResultColumnMeta col : data.getColumns()) {
            out.append(' ').append(escapeMarkdownCell(col.name())).append(" |");
        }
        out.append("\n|");
        for (int c = 0; c < data.getColumnCount(); c++) {
            out.append(" --- |");
        }
        for (int r = 0; r < data.getRowCount(); r++) {
            out.append("\n|");
            for (int c = 0; c < data.getColumnCount(); c++) {
                String cell = !data.isCellSelected(r, c)
                    ? ""
                    : (data.getValueAt(r, c) == null ? "" : escapeMarkdownCell(valueToPlainString(data.getValueAt(r, c))));
                out.append(' ').append(cell).append(" |");
            }
        }
        return out.toString();
    }

    private static @NotNull String escapeMarkdownCell(@NotNull String raw) {
        return raw.replace("|", "\\|").replace("\r\n", "<br>").replace("\n", "<br>").replace("\r", "<br>");
    }

    public static @NotNull String formatHtml(@NotNull ResultSelectionData rawData) {
        ResultSelectionData data = rawData.filtered();
        if (data.getColumnCount() == 0) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        out.append("<table>\n  <thead>\n    <tr>\n");
        for (ResultColumnMeta col : data.getColumns()) {
            out.append("      <th>").append(escapeXmlText(col.name())).append("</th>\n");
        }
        out.append("    </tr>\n  </thead>\n  <tbody>\n");
        for (int r = 0; r < data.getRowCount(); r++) {
            out.append("    <tr>\n");
            for (int c = 0; c < data.getColumnCount(); c++) {
                Object val = data.isCellSelected(r, c) ? data.getValueAt(r, c) : null;
                String cell = val == null ? "" : escapeXmlText(valueToPlainString(val));
                out.append("      <td>").append(cell).append("</td>\n");
            }
            out.append("    </tr>\n");
        }
        out.append("  </tbody>\n</table>");
        return out.toString();
    }

    public static @NotNull String formatXml(@NotNull ResultSelectionData rawData) {
        ResultSelectionData data = rawData.filtered();
        if (data.getColumnCount() == 0) {
            return "<data/>";
        }
        StringBuilder out = new StringBuilder();
        out.append("<data>\n");
        for (int r = 0; r < data.getRowCount(); r++) {
            out.append("  <row>\n");
            for (int c = 0; c < data.getColumnCount(); c++) {
                if (!data.isCellSelected(r, c)) {
                    continue;
                }
                String tag = sanitizeXmlTag(data.getColumns().get(c).name());
                Object val = data.getValueAt(r, c);
                if (val == null) {
                    out.append("    <").append(tag).append("/>\n");
                } else {
                    out.append("    <").append(tag).append('>')
                        .append(escapeXmlText(valueToPlainString(val)))
                        .append("</").append(tag).append(">\n");
                }
            }
            out.append("  </row>\n");
        }
        out.append("</data>");
        return out.toString();
    }

    private static @NotNull String sanitizeXmlTag(@NotNull String raw) {
        String cleaned = raw.trim().replaceAll("[^a-zA-Z0-9_.-]", "_");
        if (cleaned.isEmpty()) {
            return "col";
        }
        char first = cleaned.charAt(0);
        if (!Character.isLetter(first) && first != '_') {
            return "_" + cleaned;
        }
        return cleaned;
    }

    private static @NotNull String escapeXmlText(@NotNull String raw) {
        return raw.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;");
    }

    public static @NotNull String formatPretty(@NotNull ResultSelectionData rawData) {
        ResultSelectionData data = rawData.filtered();
        int colCount = data.getColumnCount();
        if (colCount == 0) {
            return "";
        }
        int[] widths = new int[colCount];
        String[] headers = new String[colCount];
        for (int c = 0; c < colCount; c++) {
            headers[c] = singleLine(data.getColumns().get(c).name());
            widths[c] = displayWidth(headers[c]);
        }
        List<String[]> rowCells = new ArrayList<>(data.getRowCount());
        for (int r = 0; r < data.getRowCount(); r++) {
            String[] cells = new String[colCount];
            for (int c = 0; c < colCount; c++) {
                if (!data.isCellSelected(r, c)) {
                    cells[c] = "";
                } else {
                    Object val = data.getValueAt(r, c);
                    cells[c] = val == null ? "<null>" : singleLine(valueToPlainString(val));
                }
                widths[c] = Math.max(widths[c], displayWidth(cells[c]));
            }
            rowCells.add(cells);
        }

        StringBuilder border = new StringBuilder("+");
        for (int w : widths) {
            border.append("-".repeat(w + 2)).append('+');
        }
        String sepLine = border.toString();

        StringBuilder out = new StringBuilder();
        out.append(sepLine).append('\n');
        appendPrettyRow(out, headers, widths);
        out.append('\n').append(sepLine);
        for (String[] row : rowCells) {
            out.append('\n');
            appendPrettyRow(out, row, widths);
        }
        out.append('\n').append(sepLine);
        return out.toString();
    }

    private static void appendPrettyRow(@NotNull StringBuilder out, @NotNull String[] cells, int[] widths) {
        out.append('|');
        for (int c = 0; c < widths.length; c++) {
            String cell = cells[c];
            int pad = Math.max(0, widths[c] - displayWidth(cell));
            out.append(' ').append(cell).append(" ".repeat(pad)).append(" |");
        }
    }

    private static @NotNull String singleLine(@NotNull String raw) {
        return raw.replace("\r\n", " ").replace("\n", " ").replace("\r", " ");
    }

    private static int displayWidth(@NotNull String text) {
        int w = 0;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            w += isWideChar(ch) ? 2 : 1;
        }
        return w;
    }

    private static boolean isWideChar(char ch) {
        return ch >= 0x1100 && (
            ch <= 0x115F
                || (ch >= 0x2E80 && ch <= 0xA4CF)
                || (ch >= 0xAC00 && ch <= 0xD7A3)
                || (ch >= 0xF900 && ch <= 0xFAFF)
                || (ch >= 0xFE10 && ch <= 0xFE6F)
                || (ch >= 0xFF00 && ch <= 0xFF60)
                || (ch >= 0xFFE0 && ch <= 0xFFE6)
        );
    }

    public static @NotNull String formatOneRow(@NotNull ResultSelectionData rawData) {
        ResultSelectionData data = rawData.filtered();
        if (data.isEmpty()) {
            return "";
        }
        List<String> values = new ArrayList<>();
        for (int r = 0; r < data.getRowCount(); r++) {
            for (int c = 0; c < data.getColumnCount(); c++) {
                if (!data.isCellSelected(r, c)) {
                    continue;
                }
                Object val = data.getValueAt(r, c);
                values.add(val == null ? "null" : singleLine(valueToPlainString(val)));
            }
        }
        return String.join(", ", values);
    }

    private static @NotNull List<Integer> resolveWhereKeyColumns(@NotNull ResultSelectionData data,
                                                                 @NotNull List<Integer> selectedCols,
                                                                 @Nullable String keyToken,
                                                                 boolean singleColumnFallback) {
        Map<String, Integer> colIndexByLowerName = new LinkedHashMap<>();
        for (int c : selectedCols) {
            colIndexByLowerName.putIfAbsent(data.getColumns().get(c).name().toLowerCase(Locale.ROOT), c);
        }

        List<TableKeyInfo> tableKeys = data.getTableKeys();
        if (!TableKeyInfo.isAutoToken(keyToken)) {
            if (TableKeyInfo.isPrimaryKeyToken(keyToken)) {
                for (TableKeyInfo key : tableKeys) {
                    if (key.primaryKey()) {
                        List<Integer> matched = matchTableKeyColumns(key, colIndexByLowerName);
                        if (matched != null) {
                            return matched;
                        }
                    }
                }
            } else if (keyToken != null && keyToken.startsWith(TableKeyInfo.TOKEN_INDEX_PREFIX)) {
                String targetName = keyToken.substring(TableKeyInfo.TOKEN_INDEX_PREFIX.length()).trim();
                for (TableKeyInfo key : tableKeys) {
                    if (!key.primaryKey() && key.name().equalsIgnoreCase(targetName)) {
                        List<Integer> matched = matchTableKeyColumns(key, colIndexByLowerName);
                        if (matched != null) {
                            return matched;
                        }
                    }
                }
            }
        }

        // Auto fallback: primary key -> unique index -> id -> *_id -> first column (or all cols for DELETE)
        for (TableKeyInfo key : tableKeys) {
            if (key.primaryKey()) {
                List<Integer> matched = matchTableKeyColumns(key, colIndexByLowerName);
                if (matched != null) {
                    return matched;
                }
            }
        }
        for (TableKeyInfo key : tableKeys) {
            if (!key.primaryKey()) {
                List<Integer> matched = matchTableKeyColumns(key, colIndexByLowerName);
                if (matched != null) {
                    return matched;
                }
            }
        }
        if (singleColumnFallback) {
            return List.of(pickWhereKeyColumn(data.getColumns(), selectedCols));
        }
        return selectedCols;
    }

    private static @Nullable List<Integer> matchTableKeyColumns(@NotNull TableKeyInfo key,
                                                                @NotNull Map<String, Integer> colIndexByLowerName) {
        if (key.columnNames().isEmpty()) {
            return null;
        }
        List<Integer> matched = new ArrayList<>(key.columnNames().size());
        for (String colName : key.columnNames()) {
            Integer idx = colIndexByLowerName.get(colName.toLowerCase(Locale.ROOT));
            if (idx == null) {
                return null;
            }
            matched.add(idx);
        }
        return matched;
    }

    private static @NotNull String buildEqualsPredicate(@NotNull ResultColumnMeta col,
                                                        @Nullable Object value,
                                                        @Nullable String dialect) {
        String quoted = quoteIdentifier(col.name(), dialect);
        if (value == null) {
            return quoted + " IS NULL";
        }
        return quoted + " = " + formatSqlLiteral(value, col, dialect);
    }

    private static int pickWhereKeyColumn(@NotNull List<ResultColumnMeta> columns,
                                          @NotNull List<Integer> selectedCols) {
        for (int c : selectedCols) {
            String name = columns.get(c).name();
            if ("id".equalsIgnoreCase(name)) {
                return c;
            }
        }
        for (int c : selectedCols) {
            String lower = columns.get(c).name().toLowerCase(Locale.ROOT);
            if (lower.endsWith("_id")) {
                return c;
            }
        }
        return selectedCols.get(0);
    }

    public static @NotNull String formatSqlLiteral(@Nullable Object value,
                                                   @Nullable ResultColumnMeta col,
                                                   @Nullable String dialectId) {
        if (value == null) {
            return "NULL";
        }
        String lowerDialect = dialectId == null ? "" : dialectId.toLowerCase(Locale.ROOT);
        if (value instanceof BigDecimal bd) {
            return bd.toPlainString();
        }
        if (value instanceof Number) {
            return String.valueOf(value);
        }
        if (value instanceof Boolean b) {
            if (lowerDialect.contains("sqlserver") || lowerDialect.contains("mssql") || lowerDialect.contains("oracle")) {
                return b ? "1" : "0";
            }
            return b ? "true" : "false";
        }
        if (value instanceof byte[] bytes) {
            String hex = toHexUpper(bytes);
            if (lowerDialect.contains("sqlserver") || lowerDialect.contains("mssql")) {
                return "0x" + hex;
            }
            return "X'" + hex + "'";
        }
        String str = valueToPlainString(value);
        if (col != null && col.isNumeric() && PLAIN_NUMBER.matcher(str.trim()).matches()) {
            return str.trim();
        }
        if (col != null && col.isBoolean()) {
            String lower = str.trim().toLowerCase(Locale.ROOT);
            if ("true".equals(lower) || "false".equals(lower)) {
                boolean boolVal = "true".equals(lower);
                if (lowerDialect.contains("sqlserver") || lowerDialect.contains("mssql") || lowerDialect.contains("oracle")) {
                    return boolVal ? "1" : "0";
                }
                return lower;
            }
        }
        boolean escapeBackslash = lowerDialect.contains("mysql")
            || lowerDialect.contains("maria")
            || lowerDialect.contains("tidb")
            || lowerDialect.contains("doris");
        String escaped = str.replace("'", "''");
        if (escapeBackslash) {
            escaped = escaped.replace("\\", "\\\\");
        }
        return "'" + escaped + "'";
    }

    public static @NotNull String quoteTableName(@NotNull String tableName, @Nullable String dialectId) {
        if (tableName.contains(".")) {
            String[] parts = tableName.split("\\.");
            List<String> quoted = new ArrayList<>(parts.length);
            for (String p : parts) {
                if (!p.isBlank()) {
                    quoted.add(quoteIdentifier(p.trim(), dialectId));
                }
            }
            return String.join(".", quoted);
        }
        return quoteIdentifier(tableName, dialectId);
    }

    public static @NotNull String quoteIdentifier(@NotNull String identifier, @Nullable String dialectId) {
        if (SAFE_IDENTIFIER.matcher(identifier).matches()) {
            return identifier;
        }
        String lower = dialectId == null ? "" : dialectId.toLowerCase(Locale.ROOT);
        if (lower.contains("mysql") || lower.contains("maria") || lower.contains("tidb") || lower.contains("doris")) {
            return "`" + identifier.replace("`", "``") + "`";
        }
        if (lower.contains("sqlserver") || lower.contains("mssql")) {
            return "[" + identifier.replace("]", "]]") + "]";
        }
        return "\"" + identifier.replace("\"", "\"\"") + "\"";
    }

    public static @NotNull String valueToPlainString(@NotNull Object value) {
        if (value instanceof BigDecimal bd) {
            return bd.toPlainString();
        }
        if (value instanceof byte[] bytes) {
            int limit = Math.min(bytes.length, 64);
            StringBuilder sb = new StringBuilder(limit * 2 + 16);
            sb.append("0x");
            for (int i = 0; i < limit; i++) {
                sb.append(String.format("%02X", bytes[i]));
            }
            if (bytes.length > limit) {
                sb.append("...(").append(bytes.length).append(" bytes)");
            }
            return sb.toString();
        }
        return String.valueOf(value);
    }

    private static @NotNull String toHexUpper(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format("%02X", b));
        }
        return sb.toString();
    }
}
