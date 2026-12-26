package com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Pure-Java formatters for built-in query result copy rules (CSV/TSV/Pipe/Semicolon,
 * SQL Insert, SQL Update, Where Clause, and JSON).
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

    public static @NotNull String formatSqlUpdate(@NotNull ResultSelectionData rawData) {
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
            int keyCol = pickWhereKeyColumn(data.getColumns(), selectedCols);
            List<String> assignments = new ArrayList<>();
            for (int c : selectedCols) {
                if (selectedCols.size() > 1 && c == keyCol) {
                    continue;
                }
                ResultColumnMeta meta = data.getColumns().get(c);
                assignments.add(quoteIdentifier(meta.name(), dialect)
                    + " = "
                    + formatSqlLiteral(data.getValueAt(r, c), meta, dialect));
            }
            ResultColumnMeta keyMeta = data.getColumns().get(keyCol);
            String keyPredicate = buildEqualsPredicate(keyMeta, data.getValueAt(r, keyCol), dialect);

            if (out.length() > 0) {
                out.append('\n');
            }
            out.append("UPDATE ")
                .append(table)
                .append(" SET ")
                .append(String.join(", ", assignments))
                .append(" WHERE ")
                .append(keyPredicate)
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
