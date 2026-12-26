package com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.SqlExecutionOutcome;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.BufferedOutputStream;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Zero-dependency streaming OOXML ({@code .xlsx}) exporter for SQL query results.
 * <p>
 * Writes standards-compliant Excel 2007+ workbooks directly to a {@link ZipOutputStream}
 * with frozen bold headers, AutoFilter, CJK-aware column widths, typed numeric/boolean/date cells,
 * lossless text preservation for &gt;15-digit IDs (such as Snowflake {@code BIGINT} values),
 * XML 1.0 control-character sanitization, and automatic multi-sheet splitting if a query exceeds
 * Excel's 1,048,576-row worksheet limit.
 * <p>
 * IMPORTANT: Contains ZERO {@code com.intellij.database.*} imports.
 */
public final class ResultExcelExporter {

    public static final int MAX_EXCEL_COLUMNS = 16_384;
    public static final int MAX_EXCEL_ROWS_PER_SHEET = 1_048_576;
    public static final int MAX_DATA_ROWS_PER_SHEET = MAX_EXCEL_ROWS_PER_SHEET - 1;
    public static final int MAX_CELL_CHARS = 32_767;

    private static final int STYLE_GENERAL = 0;
    private static final int STYLE_HEADER = 1;
    private static final int STYLE_INTEGER = 2;
    private static final int STYLE_DATE = 3;
    private static final int STYLE_DATETIME = 4;
    private static final int STYLE_TIME = 5;
    private static final int STYLE_TEXT = 6;
    private static final int STYLE_SQL_LINE = 7;

    private static final String DEFAULT_SQL_SHEET_NAME = "Original SQL";
    private static final String DEFAULT_SQL_HEADER_TEXT = "Original SQL";
    private static final double MIN_SQL_COLUMN_WIDTH = 40.0d;
    private static final double MAX_SQL_COLUMN_WIDTH = 160.0d;
    private static final double MAX_EXCEL_ROW_HEIGHT = 409.0d;
    private static final double SQL_LINE_HEIGHT_PT = 15.0d;
    private static final int MAX_ESTIMATED_VISUAL_LINES = 27;

    private static final long MAX_SAFE_EXCEL_LONG = 999_999_999_999_999L;
    private static final long MIN_SAFE_EXCEL_LONG = -999_999_999_999_999L;
    private static final BigInteger MAX_SAFE_EXCEL_BIGINTEGER = BigInteger.valueOf(MAX_SAFE_EXCEL_LONG);
    private static final BigInteger MIN_SAFE_EXCEL_BIGINTEGER = BigInteger.valueOf(MIN_SAFE_EXCEL_LONG);
    private static final BigDecimal MAX_SAFE_EXCEL_DECIMAL = BigDecimal.valueOf(MAX_SAFE_EXCEL_LONG);
    private static final BigDecimal MIN_SAFE_EXCEL_DECIMAL = BigDecimal.valueOf(MIN_SAFE_EXCEL_LONG);

    private static final LocalDate EXCEL_EPOCH = LocalDate.of(1899, 12, 30);
    private static final LocalDate MIN_EXCEL_SERIAL_DATE = LocalDate.of(1900, 3, 1);
    private static final double NANOS_PER_DAY = 86_400_000_000_000.0d;
    private static final int WIDTH_SAMPLE_LIMIT = 500;
    private static final double MIN_COLUMN_WIDTH = 10.0d;
    private static final double MAX_COLUMN_WIDTH = 50.0d;

    private static final DateTimeFormatter FILENAME_TIME_FMT = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss", Locale.ROOT);

    private ResultExcelExporter() {
    }

    public record ExportSummary(int rowCount, int columnCount, int sheetCount) {
    }

    /**
     * Optional specification for appending an extra worksheet containing the executed SQL statement.
     */
    public record SqlSheetSpec(@NotNull String sqlText,
                               @Nullable String sheetName,
                               @Nullable String headerText) {
    }

    /**
     * Converts a {@link SqlExecutionOutcome} directly into a {@link ResultSelectionData} snapshot
     * containing all columns and all rows (without skipping computed/generated columns).
     */
    public static @NotNull ResultSelectionData fromOutcome(@NotNull SqlExecutionOutcome outcome) {
        List<String> names = outcome.columnNames();
        List<String> types = outcome.columnTypes();
        List<Integer> jdbcTypes = outcome.columnJdbcTypes();
        List<String> tableNames = outcome.columnTableNames();
        List<String> originNames = outcome.columnOriginNames();
        List<String> originSchemas = outcome.columnOriginSchemas();
        List<Boolean> computedFlags = outcome.columnComputed();
        List<Boolean> generatedFlags = outcome.columnGenerated();

        int colCount = names.size();
        List<ResultColumnMeta> columns = new ArrayList<>(colCount);
        for (int c = 0; c < colCount; c++) {
            String name = names.get(c) != null ? names.get(c) : ("col_" + (c + 1));
            String typeName = c < types.size() && types.get(c) != null ? types.get(c) : "";
            int jdbcType = c < jdbcTypes.size() && jdbcTypes.get(c) != null ? jdbcTypes.get(c) : Types.OTHER;
            String tbl = c < tableNames.size() ? tableNames.get(c) : null;
            String origCol = c < originNames.size() ? originNames.get(c) : null;
            String origSch = c < originSchemas.size() ? originSchemas.get(c) : null;
            boolean computed = c < computedFlags.size() && Boolean.TRUE.equals(computedFlags.get(c));
            boolean generated = c < generatedFlags.size() && Boolean.TRUE.equals(generatedFlags.get(c));
            String cleanTbl = tbl != null && !tbl.isBlank() ? tbl : null;
            columns.add(new ResultColumnMeta(
                c,
                name,
                typeName,
                jdbcType,
                cleanTbl,
                computed,
                generated,
                origSch != null && !origSch.isBlank() ? origSch : null,
                cleanTbl,
                origCol != null && !origCol.isBlank() ? origCol : null
            ));
        }

        List<List<Object>> rawRows = outcome.rawRows();
        List<List<String>> displayRows = outcome.rows();
        List<List<Object>> rows;
        if (!rawRows.isEmpty()) {
            rows = rawRows;
        } else {
            rows = new ArrayList<>(displayRows.size());
            for (List<String> displayRow : displayRows) {
                rows.add(new ArrayList<>(displayRow));
            }
        }
        return new ResultSelectionData(
            columns,
            rows,
            null,
            outcome.inferredTableName(),
            outcome.inferredSchemaName(),
            outcome.dialectId(),
            false,
            false,
            false
        );
    }

    /**
     * Suggests a clean default {@code .xlsx} filename based on the MyBatis statement or table name.
     */
    public static @NotNull String suggestDefaultFileName(@Nullable String baseName, boolean selectionOnly) {
        return suggestDefaultFileName(baseName, selectionOnly, LocalDateTime.now());
    }

    static @NotNull String suggestDefaultFileName(@Nullable String baseName,
                                                  boolean selectionOnly,
                                                  @NotNull LocalDateTime timestamp) {
        String cleaned = sanitizeFileBaseName(baseName);
        String suffix = selectionOnly ? "_selected_" : "_";
        return cleaned + suffix + FILENAME_TIME_FMT.format(timestamp) + ".xlsx";
    }

    /**
     * Sanitizes a worksheet name to conform to Excel's 31-character and forbidden-character rules.
     */
    public static @NotNull String sanitizeSheetName(@Nullable String rawName) {
        if (rawName == null) {
            return "Result";
        }
        StringBuilder sb = new StringBuilder(Math.min(rawName.length(), 31));
        for (int i = 0; i < rawName.length(); i++) {
            char ch = rawName.charAt(i);
            if (ch == '\\' || ch == '/' || ch == '?' || ch == '*' || ch == '[' || ch == ']' || ch == ':'
                || ch < 0x20 || ch == 0x7F) {
                sb.append('_');
            } else {
                sb.append(ch);
            }
        }
        String trimmed = sb.toString().trim();
        while (trimmed.startsWith("'")) {
            trimmed = trimmed.substring(1).trim();
        }
        while (trimmed.endsWith("'")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1).trim();
        }
        if (trimmed.length() > 31) {
            trimmed = trimmed.substring(0, 31).trim();
            while (trimmed.endsWith("'")) {
                trimmed = trimmed.substring(0, trimmed.length() - 1).trim();
            }
        }
        return trimmed.isEmpty() ? "Result" : trimmed;
    }

    /**
     * Exports {@code data} to {@code targetFile} atomically (via a temporary file in the same
     * directory so failed or cancelled exports never leave a corrupted workbook behind).
     */
    public static @NotNull ExportSummary export(@NotNull ResultSelectionData data,
                                                @NotNull Path targetFile,
                                                @Nullable String sheetName) throws IOException {
        return export(data, targetFile, sheetName, null);
    }

    public static @NotNull ExportSummary export(@NotNull ResultSelectionData data,
                                                @NotNull Path targetFile,
                                                @Nullable String sheetName,
                                                @Nullable Runnable cancelCheck) throws IOException {
        return export(data, targetFile, sheetName, null, cancelCheck);
    }

    public static @NotNull ExportSummary export(@NotNull ResultSelectionData data,
                                                @NotNull Path targetFile,
                                                @Nullable String sheetName,
                                                @Nullable SqlSheetSpec sqlSheet,
                                                @Nullable Runnable cancelCheck) throws IOException {
        Path normalized = targetFile.toAbsolutePath().normalize();
        Path parent = normalized.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Path tempFile = parent != null
            ? Files.createTempFile(parent, ".mybatisx-export-", ".xlsx.tmp")
            : Files.createTempFile("mybatisx-export-", ".xlsx.tmp");
        try {
            ExportSummary summary;
            try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(tempFile), 65_536)) {
                summary = export(data, out, sheetName, sqlSheet, cancelCheck);
            }
            moveReplace(tempFile, normalized);
            return summary;
        } finally {
            try {
                Files.deleteIfExists(tempFile);
            } catch (IOException ignored) {
            }
        }
    }

    /**
     * Writes an OOXML {@code .xlsx} workbook to {@code outputStream} without closing the caller's stream.
     */
    public static @NotNull ExportSummary export(@NotNull ResultSelectionData data,
                                                @NotNull OutputStream outputStream,
                                                @Nullable String sheetName) throws IOException {
        return export(data, outputStream, sheetName, null, null);
    }

    public static @NotNull ExportSummary export(@NotNull ResultSelectionData data,
                                                @NotNull OutputStream outputStream,
                                                @Nullable String sheetName,
                                                @Nullable Runnable cancelCheck) throws IOException {
        return export(data, outputStream, sheetName, null, cancelCheck);
    }

    public static @NotNull ExportSummary export(@NotNull ResultSelectionData data,
                                                @NotNull OutputStream outputStream,
                                                @Nullable String sheetName,
                                                @Nullable SqlSheetSpec sqlSheet,
                                                @Nullable Runnable cancelCheck) throws IOException {
        return export(data, outputStream, sheetName, MAX_DATA_ROWS_PER_SHEET, sqlSheet, cancelCheck);
    }

    static @NotNull ExportSummary export(@NotNull ResultSelectionData data,
                                         @NotNull OutputStream outputStream,
                                         @Nullable String sheetName,
                                         int maxDataRowsPerSheet,
                                         @Nullable Runnable cancelCheck) throws IOException {
        return export(data, outputStream, sheetName, maxDataRowsPerSheet, null, cancelCheck);
    }

    static @NotNull ExportSummary export(@NotNull ResultSelectionData data,
                                         @NotNull OutputStream outputStream,
                                         @Nullable String sheetName,
                                         int maxDataRowsPerSheet,
                                         @Nullable SqlSheetSpec sqlSheet,
                                         @Nullable Runnable cancelCheck) throws IOException {
        List<ResultColumnMeta> allColumns = data.getColumns();
        if (allColumns.isEmpty()) {
            throw new IllegalArgumentException("Result set has no columns to export.");
        }
        int colCount = Math.min(allColumns.size(), MAX_EXCEL_COLUMNS);
        List<ResultColumnMeta> columns = colCount == allColumns.size() ? allColumns : allColumns.subList(0, colCount);
        int totalRows = data.getRowCount();
        int rowsPerSheet = Math.max(1, Math.min(maxDataRowsPerSheet, MAX_DATA_ROWS_PER_SHEET));
        int dataSheetCount = Math.max(1, (totalRows + rowsPerSheet - 1) / rowsPerSheet);
        boolean includeSqlSheet = sqlSheet != null && !sqlSheet.sqlText().isBlank();
        int totalSheetCount = dataSheetCount + (includeSqlSheet ? 1 : 0);
        List<String> sheetNames = buildUniqueSheetNames(
            sanitizeSheetName(sheetName),
            dataSheetCount,
            includeSqlSheet,
            includeSqlSheet ? sqlSheet.sheetName() : null
        );

        ZipOutputStream zos = new ZipOutputStream(outputStream, StandardCharsets.UTF_8);
        try {
            writeTextEntry(zos, "[Content_Types].xml", buildContentTypesXml(totalSheetCount));
            writeTextEntry(zos, "_rels/.rels", buildRootRelsXml());
            writeTextEntry(zos, "xl/workbook.xml", buildWorkbookXml(sheetNames));
            writeTextEntry(zos, "xl/_rels/workbook.xml.rels", buildWorkbookRelsXml(totalSheetCount));
            writeTextEntry(zos, "xl/styles.xml", buildStylesXml());

            for (int sheetIdx = 0; sheetIdx < dataSheetCount; sheetIdx++) {
                checkCanceled(cancelCheck);
                int startRow = sheetIdx * rowsPerSheet;
                int endRow = Math.min(totalRows, startRow + rowsPerSheet);
                writeWorksheetEntry(
                    zos,
                    "xl/worksheets/sheet" + (sheetIdx + 1) + ".xml",
                    columns,
                    data,
                    startRow,
                    endRow,
                    sheetIdx == 0,
                    cancelCheck
                );
            }
            if (includeSqlSheet) {
                checkCanceled(cancelCheck);
                String headerText = sqlSheet.headerText() != null && !sqlSheet.headerText().isBlank()
                    ? sqlSheet.headerText()
                    : DEFAULT_SQL_HEADER_TEXT;
                writeSqlWorksheetEntry(
                    zos,
                    "xl/worksheets/sheet" + totalSheetCount + ".xml",
                    headerText,
                    sqlSheet.sqlText(),
                    cancelCheck
                );
            }
            zos.finish();
            zos.flush();
        } catch (IOException ex) {
            throw ex;
        }
        return new ExportSummary(totalRows, colCount, totalSheetCount);
    }

    private static void writeWorksheetEntry(@NotNull ZipOutputStream zos,
                                            @NotNull String entryPath,
                                            @NotNull List<ResultColumnMeta> columns,
                                            @NotNull ResultSelectionData data,
                                            int startRow,
                                            int endRow,
                                            boolean tabSelected,
                                            @Nullable Runnable cancelCheck) throws IOException {
        int colCount = columns.size();
        int dataRowCount = Math.max(0, endRow - startRow);
        int totalSheetRows = dataRowCount + 1;
        String lastColLetters = toColumnLetters(colCount - 1);
        String sheetRange = "A1:" + lastColLetters + totalSheetRows;
        String[] colLettersCache = new String[colCount];
        for (int c = 0; c < colCount; c++) {
            colLettersCache[c] = toColumnLetters(c);
        }
        double[] colWidths = computeColumnWidths(columns, data, startRow, endRow);

        zos.putNextEntry(new ZipEntry(entryPath));
        BufferedWriter w = new BufferedWriter(new OutputStreamWriter(zos, StandardCharsets.UTF_8), 32_768);
        w.write("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>");
        w.write("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">");
        w.write("<dimension ref=\"");
        w.write(sheetRange);
        w.write("\"/>");
        w.write("<sheetViews><sheetView");
        if (tabSelected) {
            w.write(" tabSelected=\"1\"");
        }
        w.write(" workbookViewId=\"0\"><pane ySplit=\"1\" topLeftCell=\"A2\" activePane=\"bottomLeft\" state=\"frozen\"/></sheetView></sheetViews>");
        w.write("<sheetFormatPr defaultRowHeight=\"18\"/>");

        // Column widths
        w.write("<cols>");
        for (int c = 0; c < colCount; c++) {
            int oneBased = c + 1;
            w.write("<col min=\"");
            w.write(Integer.toString(oneBased));
            w.write("\" max=\"");
            w.write(Integer.toString(oneBased));
            w.write("\" width=\"");
            w.write(String.format(Locale.ROOT, "%.2f", colWidths[c]));
            w.write("\" customWidth=\"1\"/>");
        }
        w.write("</cols>");

        // Sheet data
        w.write("<sheetData>");

        // Row 1: Header row
        w.write("<row r=\"1\" ht=\"22\" customHeight=\"1\">");
        for (int c = 0; c < colCount; c++) {
            writeInlineStringCell(w, colLettersCache[c], 1, STYLE_HEADER, columns.get(c).name());
        }
        w.write("</row>");

        // Data rows
        for (int r = startRow; r < endRow; r++) {
            if (((r - startRow) & 0xFF) == 0) {
                checkCanceled(cancelCheck);
            }
            int excelRowNum = (r - startRow) + 2;
            w.write("<row r=\"");
            w.write(Integer.toString(excelRowNum));
            w.write("\">");
            for (int c = 0; c < colCount; c++) {
                if (!data.isCellSelected(r, c)) {
                    continue;
                }
                Object value = data.getValueAt(r, c);
                if (value == null) {
                    continue;
                }
                writeTypedCell(w, colLettersCache[c], excelRowNum, value);
            }
            w.write("</row>");
        }

        w.write("</sheetData>");
        w.write("<autoFilter ref=\"");
        w.write(sheetRange);
        w.write("\"/>");
        w.write("</worksheet>");
        w.flush();
        zos.closeEntry();
    }

    private static void writeSqlWorksheetEntry(@NotNull ZipOutputStream zos,
                                               @NotNull String entryPath,
                                               @NotNull String headerText,
                                               @NotNull String sqlText,
                                               @Nullable Runnable cancelCheck) throws IOException {
        List<String> sqlChunks = splitSqlChunksForCells(sqlText);
        int maxChunks = Math.min(sqlChunks.size(), MAX_DATA_ROWS_PER_SHEET);
        int totalSheetRows = maxChunks + 1;
        String sheetRange = "A1:A" + totalSheetRows;

        double colWidth = Math.max(
            estimateDisplayWidth(headerText) + 4.0d,
            estimateMaxSqlLineWidth(sqlChunks, WIDTH_SAMPLE_LIMIT) + 4.0d
        );
        colWidth = Math.max(MIN_SQL_COLUMN_WIDTH, Math.min(MAX_SQL_COLUMN_WIDTH, colWidth));

        zos.putNextEntry(new ZipEntry(entryPath));
        BufferedWriter w = new BufferedWriter(new OutputStreamWriter(zos, StandardCharsets.UTF_8), 32_768);
        w.write("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>");
        w.write("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">");
        w.write("<dimension ref=\"");
        w.write(sheetRange);
        w.write("\"/>");
        w.write("<sheetViews><sheetView workbookViewId=\"0\"><pane ySplit=\"1\" topLeftCell=\"A2\" activePane=\"bottomLeft\" state=\"frozen\"/></sheetView></sheetViews>");
        w.write("<sheetFormatPr defaultRowHeight=\"18\"/>");
        w.write("<cols><col min=\"1\" max=\"1\" width=\"");
        w.write(String.format(Locale.ROOT, "%.2f", colWidth));
        w.write("\" customWidth=\"1\"/></cols>");
        w.write("<sheetData>");

        // Row 1: Header row
        w.write("<row r=\"1\" ht=\"22\" customHeight=\"1\">");
        writeInlineStringCell(w, "A", 1, STYLE_HEADER, headerText);
        w.write("</row>");

        // Row 2: Entire SQL in a single wrapped cell (only split across rows if exceeding Excel's 32,767-char cell limit)
        for (int i = 0; i < maxChunks; i++) {
            if ((i & 0xFF) == 0) {
                checkCanceled(cancelCheck);
            }
            String chunk = sqlChunks.get(i);
            int excelRowNum = i + 2;
            double rowHeight = estimateSqlChunkRowHeight(chunk, colWidth);
            w.write("<row r=\"");
            w.write(Integer.toString(excelRowNum));
            w.write("\" ht=\"");
            w.write(String.format(Locale.ROOT, "%.2f", rowHeight));
            w.write("\" customHeight=\"1\">");
            writeInlineStringCell(w, "A", excelRowNum, STYLE_SQL_LINE, chunk);
            w.write("</row>");
        }

        w.write("</sheetData>");
        w.write("</worksheet>");
        w.flush();
        zos.closeEntry();
    }

    private static @NotNull List<String> splitSqlChunksForCells(@NotNull String rawSql) {
        String sanitized = normalizeAndFilterXmlText(rawSql);
        if (sanitized.length() <= MAX_CELL_CHARS) {
            return List.of(sanitized);
        }
        List<String> chunks = new ArrayList<>();
        int len = sanitized.length();
        int pos = 0;
        while (pos < len) {
            int end = Math.min(len, pos + MAX_CELL_CHARS);
            if (end < len) {
                int lastNewline = sanitized.lastIndexOf('\n', end - 1);
                if (lastNewline > pos + (MAX_CELL_CHARS / 2)) {
                    end = lastNewline + 1;
                } else if (Character.isHighSurrogate(sanitized.charAt(end - 1))) {
                    end--;
                }
                if (end <= pos) {
                    end = Math.min(len, pos + 1);
                }
            }
            chunks.add(sanitized.substring(pos, end));
            pos = end;
        }
        return chunks;
    }

    private static @NotNull String normalizeAndFilterXmlText(@NotNull String raw) {
        int len = raw.length();
        StringBuilder sb = new StringBuilder(len);
        for (int i = 0; i < len; i++) {
            char ch = raw.charAt(i);
            if (ch == '\r') {
                if (i + 1 < len && raw.charAt(i + 1) == '\n') {
                    i++;
                }
                ch = '\n';
            }
            if (Character.isHighSurrogate(ch)) {
                if (i + 1 < len && Character.isLowSurrogate(raw.charAt(i + 1))) {
                    sb.append(ch);
                    sb.append(raw.charAt(++i));
                }
                continue;
            }
            if (Character.isLowSurrogate(ch) || !isValidXml10Char(ch)) {
                continue;
            }
            sb.append(ch);
        }
        return sb.toString();
    }

    private static double estimateMaxSqlLineWidth(@NotNull List<String> sqlChunks, int maxLines) {
        double maxLine = 0.0d;
        double current = 0.0d;
        int linesSeen = 0;
        for (String chunk : sqlChunks) {
            int len = chunk.length();
            for (int i = 0; i < len; i++) {
                char ch = chunk.charAt(i);
                if (ch == '\n') {
                    if (current > maxLine) {
                        maxLine = current;
                    }
                    current = 0.0d;
                    if (++linesSeen >= maxLines) {
                        return maxLine;
                    }
                } else {
                    current += isWideChar(ch) ? 2.0d : 1.15d;
                }
            }
        }
        return Math.max(maxLine, current);
    }

    private static double estimateSqlChunkRowHeight(@NotNull String chunk, double colWidth) {
        double usableWidth = Math.max(1.0d, colWidth - 2.0d);
        int visualLines = 0;
        double currentWidth = 0.0d;
        int len = chunk.length();
        for (int i = 0; i < len; i++) {
            char ch = chunk.charAt(i);
            if (ch == '\n') {
                visualLines += Math.max(1, (int) Math.ceil(currentWidth / usableWidth));
                currentWidth = 0.0d;
                if (visualLines >= MAX_ESTIMATED_VISUAL_LINES) {
                    return MAX_EXCEL_ROW_HEIGHT;
                }
            } else {
                currentWidth += isWideChar(ch) ? 2.0d : 1.15d;
            }
        }
        visualLines += Math.max(1, (int) Math.ceil(currentWidth / usableWidth));
        return Math.min(MAX_EXCEL_ROW_HEIGHT, Math.max(22.0d, visualLines * SQL_LINE_HEIGHT_PT + 8.0d));
    }

    private static void writeTypedCell(@NotNull BufferedWriter w,
                                       @NotNull String colLetters,
                                       int rowNum,
                                       @NotNull Object value) throws IOException {
        if (value instanceof Boolean b) {
            writeBooleanCell(w, colLetters, rowNum, b);
            return;
        }
        if (value instanceof Byte || value instanceof Short || value instanceof Integer) {
            writeNumericCell(w, colLetters, rowNum, STYLE_INTEGER, value.toString());
            return;
        }
        if (value instanceof Long l) {
            if (l >= MIN_SAFE_EXCEL_LONG && l <= MAX_SAFE_EXCEL_LONG) {
                writeNumericCell(w, colLetters, rowNum, STYLE_INTEGER, Long.toString(l));
            } else {
                writeInlineStringCell(w, colLetters, rowNum, STYLE_TEXT, Long.toString(l));
            }
            return;
        }
        if (value instanceof BigInteger bi) {
            if (bi.compareTo(MIN_SAFE_EXCEL_BIGINTEGER) >= 0 && bi.compareTo(MAX_SAFE_EXCEL_BIGINTEGER) <= 0) {
                writeNumericCell(w, colLetters, rowNum, STYLE_INTEGER, bi.toString());
            } else {
                writeInlineStringCell(w, colLetters, rowNum, STYLE_TEXT, bi.toString());
            }
            return;
        }
        if (value instanceof BigDecimal bd) {
            writeBigDecimalCell(w, colLetters, rowNum, bd);
            return;
        }
        if (value instanceof Double d) {
            if (Double.isFinite(d)) {
                writeNumericCell(w, colLetters, rowNum, STYLE_GENERAL, Double.toString(d));
            } else {
                writeInlineStringCell(w, colLetters, rowNum, STYLE_TEXT, Double.toString(d));
            }
            return;
        }
        if (value instanceof Float f) {
            if (Float.isFinite(f)) {
                writeNumericCell(w, colLetters, rowNum, STYLE_GENERAL, Float.toString(f));
            } else {
                writeInlineStringCell(w, colLetters, rowNum, STYLE_TEXT, Float.toString(f));
            }
            return;
        }
        if (value instanceof java.sql.Date sqlDate) {
            writeLocalDateCell(w, colLetters, rowNum, sqlDate.toLocalDate());
            return;
        }
        if (value instanceof java.sql.Time sqlTime) {
            writeLocalTimeCell(w, colLetters, rowNum, sqlTime.toLocalTime());
            return;
        }
        if (value instanceof java.sql.Timestamp ts) {
            writeLocalDateTimeCell(w, colLetters, rowNum, ts.toLocalDateTime());
            return;
        }
        if (value instanceof Date utilDate) {
            LocalDateTime ldt = Instant.ofEpochMilli(utilDate.getTime())
                .atZone(ZoneId.systemDefault())
                .toLocalDateTime();
            writeLocalDateTimeCell(w, colLetters, rowNum, ldt);
            return;
        }
        if (value instanceof LocalDate ld) {
            writeLocalDateCell(w, colLetters, rowNum, ld);
            return;
        }
        if (value instanceof LocalTime lt) {
            writeLocalTimeCell(w, colLetters, rowNum, lt);
            return;
        }
        if (value instanceof LocalDateTime ldt) {
            writeLocalDateTimeCell(w, colLetters, rowNum, ldt);
            return;
        }
        String text = BuiltInResultFormatters.valueToPlainString(value);
        writeInlineStringCell(w, colLetters, rowNum, STYLE_GENERAL, text);
    }

    private static void writeBigDecimalCell(@NotNull BufferedWriter w,
                                            @NotNull String colLetters,
                                            int rowNum,
                                            @NotNull BigDecimal bd) throws IOException {
        if (bd.signum() == 0) {
            int style = bd.scale() <= 0 ? STYLE_INTEGER : STYLE_GENERAL;
            writeNumericCell(w, colLetters, rowNum, style, "0");
            return;
        }
        BigDecimal normalized = bd.stripTrailingZeros();
        int sigDigits = normalized.precision();
        double asDouble = bd.doubleValue();
        boolean safeDouble = sigDigits <= 15 && Double.isFinite(asDouble) && asDouble != 0.0d;
        if (!safeDouble) {
            writeInlineStringCell(w, colLetters, rowNum, STYLE_TEXT, bd.toPlainString());
            return;
        }
        if (normalized.scale() <= 0
            && bd.compareTo(MIN_SAFE_EXCEL_DECIMAL) >= 0
            && bd.compareTo(MAX_SAFE_EXCEL_DECIMAL) <= 0) {
            int style = bd.scale() <= 0 ? STYLE_INTEGER : STYLE_GENERAL;
            writeNumericCell(w, colLetters, rowNum, style, bd.scale() <= 0 ? bd.toBigInteger().toString() : bd.toPlainString());
            return;
        }
        if (normalized.scale() <= 300 && normalized.scale() >= -300) {
            writeNumericCell(w, colLetters, rowNum, STYLE_GENERAL, bd.toPlainString());
        } else {
            writeInlineStringCell(w, colLetters, rowNum, STYLE_TEXT, bd.toPlainString());
        }
    }

    private static void writeLocalDateCell(@NotNull BufferedWriter w,
                                           @NotNull String colLetters,
                                           int rowNum,
                                           @NotNull LocalDate ld) throws IOException {
        if (ld.isBefore(MIN_EXCEL_SERIAL_DATE)) {
            writeInlineStringCell(w, colLetters, rowNum, STYLE_TEXT, ld.toString());
            return;
        }
        long serial = ChronoUnit.DAYS.between(EXCEL_EPOCH, ld);
        writeNumericCell(w, colLetters, rowNum, STYLE_DATE, Long.toString(serial));
    }

    private static void writeLocalTimeCell(@NotNull BufferedWriter w,
                                           @NotNull String colLetters,
                                           int rowNum,
                                           @NotNull LocalTime lt) throws IOException {
        double serial = lt.toNanoOfDay() / NANOS_PER_DAY;
        writeNumericCell(w, colLetters, rowNum, STYLE_TIME, Double.toString(serial));
    }

    private static void writeLocalDateTimeCell(@NotNull BufferedWriter w,
                                               @NotNull String colLetters,
                                               int rowNum,
                                               @NotNull LocalDateTime ldt) throws IOException {
        LocalDate ld = ldt.toLocalDate();
        if (ld.isBefore(MIN_EXCEL_SERIAL_DATE)) {
            writeInlineStringCell(w, colLetters, rowNum, STYLE_TEXT, ldt.toString());
            return;
        }
        long days = ChronoUnit.DAYS.between(EXCEL_EPOCH, ld);
        double fraction = ldt.toLocalTime().toNanoOfDay() / NANOS_PER_DAY;
        writeNumericCell(w, colLetters, rowNum, STYLE_DATETIME, Double.toString(days + fraction));
    }

    private static void writeNumericCell(@NotNull BufferedWriter w,
                                         @NotNull String colLetters,
                                         int rowNum,
                                         int styleIdx,
                                         @NotNull String numericLiteral) throws IOException {
        w.write("<c r=\"");
        w.write(colLetters);
        w.write(Integer.toString(rowNum));
        if (styleIdx != STYLE_GENERAL) {
            w.write("\" s=\"");
            w.write(Integer.toString(styleIdx));
        }
        w.write("\" t=\"n\"><v>");
        w.write(numericLiteral);
        w.write("</v></c>");
    }

    private static void writeBooleanCell(@NotNull BufferedWriter w,
                                         @NotNull String colLetters,
                                         int rowNum,
                                         boolean value) throws IOException {
        w.write("<c r=\"");
        w.write(colLetters);
        w.write(Integer.toString(rowNum));
        w.write("\" t=\"b\"><v>");
        w.write(value ? "1" : "0");
        w.write("</v></c>");
    }

    private static void writeInlineStringCell(@NotNull BufferedWriter w,
                                              @NotNull String colLetters,
                                              int rowNum,
                                              int styleIdx,
                                              @NotNull String rawText) throws IOException {
        String sanitized = sanitizeCellText(rawText);
        w.write("<c r=\"");
        w.write(colLetters);
        w.write(Integer.toString(rowNum));
        if (styleIdx != STYLE_GENERAL) {
            w.write("\" s=\"");
            w.write(Integer.toString(styleIdx));
        }
        w.write("\" t=\"inlineStr\"><is><t");
        if (needsXmlSpacePreserve(sanitized)) {
            w.write(" xml:space=\"preserve\"");
        }
        w.write('>');
        writeXmlEscaped(w, sanitized);
        w.write("</t></is></c>");
    }

    private static double[] computeColumnWidths(@NotNull List<ResultColumnMeta> columns,
                                                @NotNull ResultSelectionData data,
                                                int startRow,
                                                int endRow) {
        int colCount = columns.size();
        double[] widths = new double[colCount];
        for (int c = 0; c < colCount; c++) {
            // Extra space on header for bold font + AutoFilter dropdown arrow
            widths[c] = estimateDisplayWidth(columns.get(c).name()) + 4.5d;
        }
        int sampleEnd = Math.min(endRow, startRow + WIDTH_SAMPLE_LIMIT);
        for (int r = startRow; r < sampleEnd; r++) {
            for (int c = 0; c < colCount; c++) {
                if (!data.isCellSelected(r, c)) {
                    continue;
                }
                Object val = data.getValueAt(r, c);
                if (val == null) {
                    continue;
                }
                double w = estimateValueWidth(val) + 2.5d;
                if (w > widths[c]) {
                    widths[c] = w;
                }
            }
        }
        for (int c = 0; c < colCount; c++) {
            widths[c] = Math.max(MIN_COLUMN_WIDTH, Math.min(MAX_COLUMN_WIDTH, widths[c]));
        }
        return widths;
    }

    private static double estimateValueWidth(@NotNull Object value) {
        if (value instanceof java.sql.Date || value instanceof LocalDate) {
            return 12.0d;
        }
        if (value instanceof java.sql.Time || value instanceof LocalTime) {
            return 10.0d;
        }
        if (value instanceof java.sql.Timestamp || value instanceof LocalDateTime || value instanceof Date) {
            return 20.0d;
        }
        if (value instanceof Boolean) {
            return 6.0d;
        }
        return estimateDisplayWidth(BuiltInResultFormatters.valueToPlainString(value));
    }

    private static double estimateDisplayWidth(@Nullable String text) {
        if (text == null || text.isEmpty()) {
            return 0.0d;
        }
        double maxLine = 0.0d;
        double current = 0.0d;
        int limit = Math.min(text.length(), 200);
        for (int i = 0; i < limit; i++) {
            char ch = text.charAt(i);
            if (ch == '\n' || ch == '\r') {
                if (current > maxLine) {
                    maxLine = current;
                }
                current = 0.0d;
            } else {
                current += isWideChar(ch) ? 2.0d : 1.05d;
            }
        }
        return Math.max(maxLine, current);
    }

    private static boolean isWideChar(char ch) {
        return ch >= 0x1100 && (
            (ch <= 0x115F)
                || (ch >= 0x2E80 && ch <= 0xA4CF)
                || (ch >= 0xAC00 && ch <= 0xD7A3)
                || (ch >= 0xF900 && ch <= 0xFAFF)
                || (ch >= 0xFE10 && ch <= 0xFE6F)
                || (ch >= 0xFF00 && ch <= 0xFF60)
                || (ch >= 0xFFE0 && ch <= 0xFFE6)
        );
    }

    static @NotNull String toColumnLetters(int zeroBasedColumnIndex) {
        StringBuilder sb = new StringBuilder(4);
        int n = zeroBasedColumnIndex + 1;
        while (n > 0) {
            int rem = (n - 1) % 26;
            sb.append((char) ('A' + rem));
            n = (n - 1) / 26;
        }
        return sb.reverse().toString();
    }

    static @NotNull String sanitizeCellText(@NotNull String raw) {
        StringBuilder sb = new StringBuilder(Math.min(raw.length(), MAX_CELL_CHARS));
        int len = raw.length();
        boolean truncated = false;
        for (int i = 0; i < len; i++) {
            char ch = raw.charAt(i);
            if (ch == '\r') {
                if (i + 1 < len && raw.charAt(i + 1) == '\n') {
                    i++;
                }
                ch = '\n';
            }
            if (Character.isHighSurrogate(ch)) {
                if (i + 1 < len && Character.isLowSurrogate(raw.charAt(i + 1))) {
                    if (sb.length() + 2 > MAX_CELL_CHARS) {
                        truncated = true;
                        break;
                    }
                    sb.append(ch);
                    sb.append(raw.charAt(++i));
                }
                continue;
            }
            if (Character.isLowSurrogate(ch) || !isValidXml10Char(ch)) {
                continue;
            }
            if (sb.length() + 1 > MAX_CELL_CHARS) {
                truncated = true;
                break;
            }
            sb.append(ch);
        }
        if (truncated && sb.length() >= 3) {
            int cut = MAX_CELL_CHARS - 3;
            if (cut > 0 && Character.isHighSurrogate(sb.charAt(cut - 1))) {
                cut--;
            }
            sb.setLength(cut);
            sb.append("...");
        }
        return sb.toString();
    }

    private static boolean isValidXml10Char(char ch) {
        return ch == 0x09
            || ch == 0x0A
            || ch == 0x0D
            || (ch >= 0x20 && ch <= 0xD7FF)
            || (ch >= 0xE000 && ch <= 0xFFFD);
    }

    private static boolean needsXmlSpacePreserve(@NotNull String text) {
        if (text.isEmpty()) {
            return false;
        }
        if (Character.isWhitespace(text.charAt(0)) || Character.isWhitespace(text.charAt(text.length() - 1))) {
            return true;
        }
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == '\n' || ch == '\t') {
                return true;
            }
        }
        return false;
    }

    private static void writeXmlEscaped(@NotNull BufferedWriter w, @NotNull String text) throws IOException {
        int start = 0;
        int len = text.length();
        for (int i = 0; i < len; i++) {
            String replacement = switch (text.charAt(i)) {
                case '&' -> "&amp;";
                case '<' -> "&lt;";
                case '>' -> "&gt;";
                default -> null;
            };
            if (replacement != null) {
                if (i > start) {
                    w.write(text, start, i - start);
                }
                w.write(replacement);
                start = i + 1;
            }
        }
        if (start < len) {
            w.write(text, start, len - start);
        }
    }

    private static @NotNull String escapeXmlAttribute(@NotNull String text) {
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            switch (ch) {
                case '&' -> sb.append("&amp;");
                case '<' -> sb.append("&lt;");
                case '>' -> sb.append("&gt;");
                case '"' -> sb.append("&quot;");
                case '\'' -> sb.append("&apos;");
                default -> {
                    if (isValidXml10Char(ch)) {
                        sb.append(ch);
                    }
                }
            }
        }
        return sb.toString();
    }

    private static @NotNull List<String> buildUniqueSheetNames(@NotNull String baseName,
                                                               int dataSheetCount,
                                                               boolean includeSql,
                                                               @Nullable String rawSqlSheetName) {
        int totalCount = dataSheetCount + (includeSql ? 1 : 0);
        if (totalCount <= 1) {
            return List.of(baseName);
        }
        List<String> names = new ArrayList<>(totalCount);
        Set<String> usedLower = new LinkedHashSet<>();
        for (int i = 0; i < dataSheetCount; i++) {
            String candidate;
            if (i == 0) {
                candidate = baseName;
            } else {
                String suffix = " (" + (i + 1) + ")";
                int maxPrefix = Math.max(1, 31 - suffix.length());
                String prefix = baseName.length() > maxPrefix ? baseName.substring(0, maxPrefix).trim() : baseName;
                candidate = sanitizeSheetName(prefix + suffix);
            }
            candidate = deduplicateSheetName(candidate, baseName, usedLower);
            names.add(candidate);
        }
        if (includeSql) {
            String sqlBase = rawSqlSheetName == null || rawSqlSheetName.isBlank()
                ? DEFAULT_SQL_SHEET_NAME
                : sanitizeSheetName(rawSqlSheetName);
            names.add(deduplicateSheetName(sqlBase, sqlBase, usedLower));
        }
        return names;
    }

    private static @NotNull String deduplicateSheetName(@NotNull String initialCandidate,
                                                        @NotNull String baseName,
                                                        @NotNull Set<String> usedLower) {
        String candidate = initialCandidate;
        int dedup = 2;
        while (!usedLower.add(candidate.toLowerCase(Locale.ROOT))) {
            String suffix = "_" + dedup++;
            int maxPrefix = Math.max(1, 31 - suffix.length());
            String prefix = baseName.length() > maxPrefix ? baseName.substring(0, maxPrefix) : baseName;
            candidate = sanitizeSheetName(prefix + suffix);
        }
        return candidate;
    }

    private static @NotNull String sanitizeFileBaseName(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return "query_result";
        }
        StringBuilder sb = new StringBuilder(Math.min(raw.length(), 80));
        for (int i = 0; i < raw.length() && sb.length() < 80; i++) {
            char ch = raw.charAt(i);
            if (ch == '\\' || ch == '/' || ch == ':' || ch == '*' || ch == '?'
                || ch == '"' || ch == '<' || ch == '>' || ch == '|' || ch < 0x20 || ch == 0x7F) {
                sb.append('_');
            } else {
                sb.append(ch);
            }
        }
        String cleaned = sb.toString().trim();
        while (cleaned.endsWith(".")) {
            cleaned = cleaned.substring(0, cleaned.length() - 1).trim();
        }
        return cleaned.isEmpty() ? "query_result" : cleaned;
    }

    private static void writeTextEntry(@NotNull ZipOutputStream zos,
                                       @NotNull String path,
                                       @NotNull String xmlContent) throws IOException {
        zos.putNextEntry(new ZipEntry(path));
        zos.write(xmlContent.getBytes(StandardCharsets.UTF_8));
        zos.closeEntry();
    }

    private static @NotNull String buildContentTypesXml(int sheetCount) {
        StringBuilder sb = new StringBuilder(512);
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
            .append("<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">")
            .append("<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>")
            .append("<Default Extension=\"xml\" ContentType=\"application/xml\"/>")
            .append("<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>")
            .append("<Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/>");
        for (int i = 1; i <= sheetCount; i++) {
            sb.append("<Override PartName=\"/xl/worksheets/sheet")
                .append(i)
                .append(".xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>");
        }
        sb.append("</Types>");
        return sb.toString();
    }

    private static @NotNull String buildRootRelsXml() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
            + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
            + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/>"
            + "</Relationships>";
    }

    private static @NotNull String buildWorkbookXml(@NotNull List<String> sheetNames) {
        StringBuilder sb = new StringBuilder(256);
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
            .append("<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" ")
            .append("xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">")
            .append("<sheets>");
        for (int i = 0; i < sheetNames.size(); i++) {
            int id = i + 1;
            sb.append("<sheet name=\"")
                .append(escapeXmlAttribute(sheetNames.get(i)))
                .append("\" sheetId=\"")
                .append(id)
                .append("\" r:id=\"rId")
                .append(id)
                .append("\"/>");
        }
        sb.append("</sheets></workbook>");
        return sb.toString();
    }

    private static @NotNull String buildWorkbookRelsXml(int sheetCount) {
        StringBuilder sb = new StringBuilder(384);
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
            .append("<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">");
        for (int i = 1; i <= sheetCount; i++) {
            sb.append("<Relationship Id=\"rId")
                .append(i)
                .append("\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet")
                .append(i)
                .append(".xml\"/>");
        }
        sb.append("<Relationship Id=\"rId")
            .append(sheetCount + 1)
            .append("\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>")
            .append("</Relationships>");
        return sb.toString();
    }

    private static @NotNull String buildStylesXml() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
            + "<styleSheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">"
            + "<numFmts count=\"3\">"
            + "<numFmt numFmtId=\"164\" formatCode=\"yyyy-mm-dd\"/>"
            + "<numFmt numFmtId=\"165\" formatCode=\"yyyy-mm-dd hh:mm:ss\"/>"
            + "<numFmt numFmtId=\"166\" formatCode=\"hh:mm:ss\"/>"
            + "</numFmts>"
            + "<fonts count=\"3\">"
            + "<font><sz val=\"11\"/><name val=\"Calibri\"/></font>"
            + "<font><b/><sz val=\"11\"/><color rgb=\"FF1F2328\"/><name val=\"Calibri\"/></font>"
            + "<font><sz val=\"11\"/><name val=\"Consolas\"/></font>"
            + "</fonts>"
            + "<fills count=\"3\">"
            + "<fill><patternFill patternType=\"none\"/></fill>"
            + "<fill><patternFill patternType=\"gray125\"/></fill>"
            + "<fill><patternFill patternType=\"solid\"><fgColor rgb=\"FFF2F4F7\"/><bgColor indexed=\"64\"/></patternFill></fill>"
            + "</fills>"
            + "<borders count=\"2\">"
            + "<border><left/><right/><top/><bottom/><diagonal/></border>"
            + "<border><left/><right/><top/><bottom style=\"thin\"><color rgb=\"FFD0D7DE\"/></bottom><diagonal/></border>"
            + "</borders>"
            + "<cellStyleXfs count=\"1\">"
            + "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/>"
            + "</cellStyleXfs>"
            + "<cellXfs count=\"8\">"
            + "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/>"
            + "<xf numFmtId=\"0\" fontId=\"1\" fillId=\"2\" borderId=\"1\" xfId=\"0\" applyFont=\"1\" applyFill=\"1\" applyBorder=\"1\" applyAlignment=\"1\"><alignment vertical=\"center\"/></xf>"
            + "<xf numFmtId=\"1\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/>"
            + "<xf numFmtId=\"164\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/>"
            + "<xf numFmtId=\"165\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/>"
            + "<xf numFmtId=\"166\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/>"
            + "<xf numFmtId=\"49\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/>"
            + "<xf numFmtId=\"49\" fontId=\"2\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\" applyFont=\"1\" applyAlignment=\"1\"><alignment horizontal=\"left\" vertical=\"top\" wrapText=\"1\"/></xf>"
            + "</cellXfs>"
            + "<cellStyles count=\"1\">"
            + "<cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/>"
            + "</cellStyles>"
            + "</styleSheet>";
    }

    private static void moveReplace(@NotNull Path source, @NotNull Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException atomicEx) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void checkCanceled(@Nullable Runnable cancelCheck) {
        if (cancelCheck != null) {
            cancelCheck.run();
        }
    }
}
