package com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor;

import org.jetbrains.annotations.NotNull;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Delimited text format specification mirroring DataGrip's CSV format editor.
 * Kept as a plain JavaBean with a public no-arg constructor so IntelliJ XML serialization
 * persists it cleanly inside {@code mybatisx.xml}.
 */
public class CsvFormatSpec implements Serializable {

    public static final String ID_CSV = "csv";
    public static final String ID_TSV = "tsv";
    public static final String ID_PIPE = "pipe";
    public static final String ID_SEMICOLON = "semicolon";

    public enum QuotationPolicy {
        AS_NEEDED,
        ALWAYS,
        NEVER
    }

    public enum EscapeMethod {
        DUPLICATE,
        BACKSLASH
    }

    private String id = ID_CSV;
    private String name = "CSV";
    private String valueSeparator = ",";
    private String recordSeparator = "\n";
    private String nullText = "";
    private String quotationPolicy = QuotationPolicy.AS_NEEDED.name();
    private String quoteChar = "\"";
    private String escapeMethod = EscapeMethod.DUPLICATE.name();
    private boolean trimWhitespace = false;
    private boolean firstRowIsHeader = true;
    private String rowPrefix = "";
    private String rowSuffix = "";
    private String columnPrefix = "";
    private String columnSuffix = "";

    public CsvFormatSpec() {
    }

    public CsvFormatSpec(@NotNull String id,
                         @NotNull String name,
                         @NotNull String valueSeparator,
                         @NotNull String recordSeparator,
                         @NotNull String nullText,
                         @NotNull QuotationPolicy quotationPolicy,
                         @NotNull String quoteChar,
                         @NotNull EscapeMethod escapeMethod,
                         boolean trimWhitespace,
                         boolean firstRowIsHeader) {
        this.id = id;
        this.name = name;
        this.valueSeparator = valueSeparator;
        this.recordSeparator = recordSeparator;
        this.nullText = nullText;
        this.quotationPolicy = quotationPolicy.name();
        this.quoteChar = quoteChar;
        this.escapeMethod = escapeMethod.name();
        this.trimWhitespace = trimWhitespace;
        this.firstRowIsHeader = firstRowIsHeader;
    }

    public static @NotNull CsvFormatSpec defaultCsv() {
        return new CsvFormatSpec(
            ID_CSV, "CSV", ",", "\n", "",
            QuotationPolicy.AS_NEEDED, "\"", EscapeMethod.DUPLICATE, false, true
        );
    }

    public static @NotNull CsvFormatSpec defaultTsv() {
        return new CsvFormatSpec(
            ID_TSV, "TSV", "\t", "\n", "",
            QuotationPolicy.AS_NEEDED, "\"", EscapeMethod.DUPLICATE, false, true
        );
    }

    public static @NotNull CsvFormatSpec defaultPipe() {
        return new CsvFormatSpec(
            ID_PIPE, "Pipe-separated", "|", "\n", "",
            QuotationPolicy.AS_NEEDED, "\"", EscapeMethod.DUPLICATE, false, true
        );
    }

    public static @NotNull CsvFormatSpec defaultSemicolon() {
        return new CsvFormatSpec(
            ID_SEMICOLON, "Semicolon-separated", ";", "\n", "",
            QuotationPolicy.AS_NEEDED, "\"", EscapeMethod.DUPLICATE, false, true
        );
    }

    public static @NotNull List<CsvFormatSpec> builtInDefaults() {
        List<CsvFormatSpec> list = new ArrayList<>(4);
        list.add(defaultCsv());
        list.add(defaultTsv());
        list.add(defaultPipe());
        list.add(defaultSemicolon());
        return list;
    }

    public @NotNull String getId() {
        return id == null || id.isBlank() ? ID_CSV : id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public @NotNull String getName() {
        return name == null || name.isBlank() ? "CSV" : name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public @NotNull String getValueSeparator() {
        return valueSeparator == null ? "," : valueSeparator;
    }

    public void setValueSeparator(String valueSeparator) {
        this.valueSeparator = valueSeparator;
    }

    public @NotNull String getRecordSeparator() {
        return recordSeparator == null || recordSeparator.isEmpty() ? "\n" : recordSeparator;
    }

    public void setRecordSeparator(String recordSeparator) {
        this.recordSeparator = recordSeparator;
    }

    public @NotNull String getNullText() {
        return nullText == null ? "" : nullText;
    }

    public void setNullText(String nullText) {
        this.nullText = nullText;
    }

    public @NotNull String getQuotationPolicy() {
        return quotationPolicy == null || quotationPolicy.isBlank()
            ? QuotationPolicy.AS_NEEDED.name()
            : quotationPolicy;
    }

    public void setQuotationPolicy(String quotationPolicy) {
        this.quotationPolicy = quotationPolicy;
    }

    public @NotNull QuotationPolicy resolveQuotationPolicy() {
        if (quotationPolicy == null || quotationPolicy.isBlank()) {
            return QuotationPolicy.AS_NEEDED;
        }
        try {
            return QuotationPolicy.valueOf(quotationPolicy.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return QuotationPolicy.AS_NEEDED;
        }
    }

    public void setQuotationPolicyEnum(@NotNull QuotationPolicy policy) {
        this.quotationPolicy = policy.name();
    }

    public @NotNull String getQuoteChar() {
        return quoteChar == null ? "\"" : quoteChar;
    }

    public void setQuoteChar(String quoteChar) {
        this.quoteChar = quoteChar;
    }

    public @NotNull String getEscapeMethod() {
        return escapeMethod == null || escapeMethod.isBlank()
            ? EscapeMethod.DUPLICATE.name()
            : escapeMethod;
    }

    public void setEscapeMethod(String escapeMethod) {
        this.escapeMethod = escapeMethod;
    }

    public @NotNull EscapeMethod resolveEscapeMethod() {
        if (escapeMethod == null || escapeMethod.isBlank()) {
            return EscapeMethod.DUPLICATE;
        }
        try {
            return EscapeMethod.valueOf(escapeMethod.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return EscapeMethod.DUPLICATE;
        }
    }

    public void setEscapeMethodEnum(@NotNull EscapeMethod method) {
        this.escapeMethod = method.name();
    }

    public boolean isTrimWhitespace() {
        return trimWhitespace;
    }

    public void setTrimWhitespace(boolean trimWhitespace) {
        this.trimWhitespace = trimWhitespace;
    }

    public boolean isFirstRowIsHeader() {
        return firstRowIsHeader;
    }

    public void setFirstRowIsHeader(boolean firstRowIsHeader) {
        this.firstRowIsHeader = firstRowIsHeader;
    }

    public @NotNull String getRowPrefix() {
        return rowPrefix == null ? "" : rowPrefix;
    }

    public void setRowPrefix(String rowPrefix) {
        this.rowPrefix = rowPrefix;
    }

    public @NotNull String getRowSuffix() {
        return rowSuffix == null ? "" : rowSuffix;
    }

    public void setRowSuffix(String rowSuffix) {
        this.rowSuffix = rowSuffix;
    }

    public @NotNull String getColumnPrefix() {
        return columnPrefix == null ? "" : columnPrefix;
    }

    public void setColumnPrefix(String columnPrefix) {
        this.columnPrefix = columnPrefix;
    }

    public @NotNull String getColumnSuffix() {
        return columnSuffix == null ? "" : columnSuffix;
    }

    public void setColumnSuffix(String columnSuffix) {
        this.columnSuffix = columnSuffix;
    }

    public @NotNull CsvFormatSpec copy() {
        CsvFormatSpec copy = new CsvFormatSpec();
        copy.id = this.id;
        copy.name = this.name;
        copy.valueSeparator = this.valueSeparator;
        copy.recordSeparator = this.recordSeparator;
        copy.nullText = this.nullText;
        copy.quotationPolicy = this.quotationPolicy;
        copy.quoteChar = this.quoteChar;
        copy.escapeMethod = this.escapeMethod;
        copy.trimWhitespace = this.trimWhitespace;
        copy.firstRowIsHeader = this.firstRowIsHeader;
        copy.rowPrefix = this.rowPrefix;
        copy.rowSuffix = this.rowSuffix;
        copy.columnPrefix = this.columnPrefix;
        copy.columnSuffix = this.columnSuffix;
        return copy;
    }

    /**
     * Escapes control characters ({@code \t}, {@code \n}, {@code \r}) for single-line text inputs.
     */
    public static @NotNull String escapeControlChars(@NotNull String raw) {
        return raw.replace("\\", "\\\\")
            .replace("\t", "\\t")
            .replace("\r", "\\r")
            .replace("\n", "\\n");
    }

    /**
     * Unescapes {@code \t}, {@code \n}, {@code \r}, and {@code \\} typed by the user in format inputs.
     */
    public static @NotNull String unescapeControlChars(@NotNull String input) {
        StringBuilder sb = new StringBuilder(input.length());
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c == '\\' && i + 1 < input.length()) {
                char next = input.charAt(i + 1);
                switch (next) {
                    case 't' -> {
                        sb.append('\t');
                        i++;
                        continue;
                    }
                    case 'n' -> {
                        sb.append('\n');
                        i++;
                        continue;
                    }
                    case 'r' -> {
                        sb.append('\r');
                        i++;
                        continue;
                    }
                    case '\\' -> {
                        sb.append('\\');
                        i++;
                        continue;
                    }
                    default -> {
                    }
                }
            }
            sb.append(c);
        }
        return sb.toString();
    }

    @Override
    public String toString() {
        return getName();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof CsvFormatSpec that)) return false;
        return trimWhitespace == that.trimWhitespace
            && firstRowIsHeader == that.firstRowIsHeader
            && Objects.equals(getId(), that.getId())
            && Objects.equals(getName(), that.getName())
            && Objects.equals(getValueSeparator(), that.getValueSeparator())
            && Objects.equals(getRecordSeparator(), that.getRecordSeparator())
            && Objects.equals(getNullText(), that.getNullText())
            && Objects.equals(getQuotationPolicy(), that.getQuotationPolicy())
            && Objects.equals(getQuoteChar(), that.getQuoteChar())
            && Objects.equals(getEscapeMethod(), that.getEscapeMethod())
            && Objects.equals(getRowPrefix(), that.getRowPrefix())
            && Objects.equals(getRowSuffix(), that.getRowSuffix())
            && Objects.equals(getColumnPrefix(), that.getColumnPrefix())
            && Objects.equals(getColumnSuffix(), that.getColumnSuffix());
    }

    @Override
    public int hashCode() {
        return Objects.hash(
            getId(), getName(), getValueSeparator(), getRecordSeparator(), getNullText(),
            getQuotationPolicy(), getQuoteChar(), getEscapeMethod(),
            trimWhitespace, firstRowIsHeader,
            getRowPrefix(), getRowSuffix(), getColumnPrefix(), getColumnSuffix()
        );
    }
}
