package com.baomidou.plugin.idea.mybatisx.format.mybatis;

import com.baomidou.plugin.idea.mybatisx.format.config.SqlFormatterConfig.ResolvedFormatConfig;
import com.baomidou.plugin.idea.mybatisx.format.config.StylePreset;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlDialect;
import com.baomidou.plugin.idea.mybatisx.format.engine.FormatResult;
import com.baomidou.plugin.idea.mybatisx.format.engine.SqlFormatterEngine;
import com.baomidou.plugin.idea.mybatisx.format.engine.SqlFormatterEngine.FragmentClauseHint;
import com.baomidou.plugin.idea.mybatisx.format.lexer.SqlLexer;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Coordinates SQL formatting with MyBatis Mapper XML and dynamic SQL tags
 * ({@code <where>}, {@code <set>}, {@code <if>}, {@code <choose>}, {@code <foreach>},
 * {@code <trim>}, {@code <include>}, {@code <bind>}, {@code <selectKey>}, CDATA sections).
 * <p>
 * Guarantees structural tag preservation, placeholder protection ({@code #{...}}, {@code ${...}}),
 * consistent indentation, line-ending preservation, and strict idempotency.
 */
public final class MybatisSqlFormatter {
    private static final Set<String> INLINE_COMPACT_COMPARATORS = Set.of(
        "<", "<=", ">", ">=", "<>", "!="
    );

    private static final Pattern TRAILING_WS_AT_EOL = Pattern.compile("[ \\t]+$");

    private final MybatisXmlScanner scanner = new MybatisXmlScanner();
    private final SqlFormatterEngine sqlEngine = new SqlFormatterEngine();

    public FormatResult formatMapperXml(String xml, ResolvedFormatConfig config, SqlDialect dialect) {
        return formatMapperXml(xml, config, dialect, null);
    }

    public FormatResult formatMapperXml(String xml,
                                        ResolvedFormatConfig config,
                                        SqlDialect dialect,
                                        Integer adaptiveInsertWidth) {
        List<String> warnings = new ArrayList<>();
        if (dialect.isFallbackUsed() && dialect.getFallbackWarning() != null) {
            warnings.add(dialect.getFallbackWarning());
        }
        if (xml == null || xml.isEmpty()) {
            return new FormatResult(xml == null ? "" : xml, dialect.getName(), dialect.isFallbackUsed(), false, false, warnings);
        }

        String lineSep = detectLineSeparator(xml);
        MybatisXmlScanner.ScanResult scan = scanner.scanMapperXml(xml);
        if (!scan.isMapperDocument()) {
            return new FormatResult(xml, dialect.getName(), dialect.isFallbackUsed(), false, true, warnings);
        }
        if (!scan.isValid()) {
            warnings.add("XML scan degraded, returned input verbatim: " + scan.getError());
            return new FormatResult(xml, dialect.getName(), dialect.isFallbackUsed(), true, false, warnings);
        }

        boolean degraded = false;
        StringBuilder out = new StringBuilder(xml.length() + 128);
        String indentUnit = config.indentUnit();

        for (MybatisXmlNode node : scan.getNodes()) {
            if (node.getKind() == MybatisXmlNode.Kind.RAW_OUTSIDE) {
                out.append(node.getRawText());
                continue;
            }
            if (node.getKind() == MybatisXmlNode.Kind.STATEMENT_ELEMENT) {
                int stmtIndentLevel = detectPrecedingIndentLevel(out, config);
                String stmtIndent = indentUnit.repeat(stmtIndentLevel);
                String innerIndent = indentUnit.repeat(stmtIndentLevel + 1);
                String openTag = normalizeTagWhitespace(node.getOpenTag());

                if (node.isSelfClosing()) {
                    out.append(openTag);
                    continue;
                }

                boolean inInsertContext = "insert".equalsIgnoreCase(node.getTagName());
                FragmentContext ctx = formatChildren(
                    node.getChildren(),
                    stmtIndentLevel + 1,
                    config,
                    dialect,
                    warnings,
                    FragmentClauseHint.NONE,
                    inInsertContext,
                    adaptiveInsertWidth
                );
                if (ctx.degraded) {
                    degraded = true;
                }

                out.append(openTag);
                if (ctx.formattedBody.isEmpty()) {
                    out.append(node.getCloseTag().trim());
                } else {
                    String normalizedBody = ctx.formattedBody.replace("\n", lineSep);
                    out.append(lineSep)
                        .append(normalizedBody)
                        .append(lineSep)
                        .append(stmtIndent)
                        .append(node.getCloseTag().trim());
                }
            }
        }

        return new FormatResult(out.toString(), dialect.getName(), dialect.isFallbackUsed(), degraded, false, warnings);
    }

    /**
     * Formats a single Mapper statement element ({@code <select>}, {@code <insert>}, {@code <update>},
     * {@code <delete>}, {@code <sql>}) in isolation, e.g. when invoked from the IDE Reformat Code pipeline.
     * Only the element body is rewritten; the open/close tags keep their attributes.
     *
     * @param elementText   full element text starting with the open tag and ending with the close tag
     * @param leadingIndent whitespace preceding the open tag on its line (determines body indentation)
     */
    public FormatResult formatStatementElement(String elementText,
                                               String leadingIndent,
                                               ResolvedFormatConfig config,
                                               SqlDialect dialect) {
        return formatStatementElement(elementText, leadingIndent, config, dialect, null);
    }

    public FormatResult formatStatementElement(String elementText,
                                               String leadingIndent,
                                               ResolvedFormatConfig config,
                                               SqlDialect dialect,
                                               Integer adaptiveInsertWidth) {
        String indent = leadingIndent == null ? "" : leadingIndent;
        String prefix = "<mapper>\n" + indent;
        String suffix = "\n</mapper>";
        FormatResult wrapped = formatMapperXml(prefix + elementText + suffix, config, dialect, adaptiveInsertWidth);
        String text = wrapped.getFormattedText();
        if (wrapped.isSkipped() || !text.startsWith(prefix) || !text.endsWith(suffix)) {
            return new FormatResult(elementText, dialect.getName(), dialect.isFallbackUsed(),
                wrapped.isDegraded(), true, wrapped.getWarnings());
        }
        String body = text.substring(prefix.length(), text.length() - suffix.length());
        return new FormatResult(body, dialect.getName(), dialect.isFallbackUsed(),
            wrapped.isDegraded(), false, wrapped.getWarnings());
    }

    public FormatResult formatStandaloneSqlOrDynamic(String sql, ResolvedFormatConfig config, SqlDialect dialect) {
        return formatStandaloneSqlOrDynamic(sql, config, dialect, null);
    }

    public FormatResult formatStandaloneSqlOrDynamic(String sql,
                                                     ResolvedFormatConfig config,
                                                     SqlDialect dialect,
                                                     Integer adaptiveInsertWidth) {
        List<String> warnings = new ArrayList<>();
        if (dialect.isFallbackUsed() && dialect.getFallbackWarning() != null) {
            warnings.add(dialect.getFallbackWarning());
        }
        if (sql == null || sql.isBlank()) {
            return new FormatResult("", dialect.getName(), dialect.isFallbackUsed(), false, false, warnings);
        }
        String lineSep = detectLineSeparator(sql);
        MybatisXmlScanner.ScanResult scan = scanner.scanSqlFragment(sql);
        if (!scan.isValid()) {
            // Fall back cleanly to direct SQL formatting if XML dynamic tags are incomplete
            warnings.add("Dynamic tag scan degraded (" + scan.getError() + "), formatting as plain SQL");
            FormatResult plain = sqlEngine.format(sql, config, dialect, adaptiveInsertWidth);
            warnings.addAll(plain.getWarnings());
            return new FormatResult(
                plain.getFormattedText().replace("\n", lineSep),
                dialect.getName(),
                dialect.isFallbackUsed(),
                true,
                false,
                warnings
            );
        }
        boolean hasDynamicNodes = scan.getNodes().stream()
            .anyMatch(n -> n.getKind() == MybatisXmlNode.Kind.DYNAMIC_ELEMENT || n.getKind() == MybatisXmlNode.Kind.CDATA_SECTION);
        if (!hasDynamicNodes) {
            FormatResult plain = sqlEngine.format(sql, config, dialect, adaptiveInsertWidth);
            warnings.addAll(plain.getWarnings());
            return new FormatResult(
                plain.getFormattedText().replace("\n", lineSep),
                dialect.getName(),
                dialect.isFallbackUsed(),
                plain.isDegraded(),
                false,
                warnings
            );
        }
        boolean inInsertContext = containsKeywordIgnoreCase(sql, "INSERT");
        FragmentContext ctx = formatChildren(
            scan.getNodes(), 0, config, dialect, warnings, FragmentClauseHint.NONE, inInsertContext, adaptiveInsertWidth
        );
        return new FormatResult(
            ctx.formattedBody.replace("\n", lineSep),
            dialect.getName(),
            dialect.isFallbackUsed(),
            ctx.degraded,
            false,
            warnings
        );
    }

    private static final class FragmentContext {
        final String formattedBody;
        final boolean degraded;

        FragmentContext(String formattedBody, boolean degraded) {
            this.formattedBody = formattedBody;
            this.degraded = degraded;
        }
    }

    private FragmentContext formatChildren(List<MybatisXmlNode> children,
                                           int baseIndentLevel,
                                           ResolvedFormatConfig config,
                                           SqlDialect dialect,
                                           List<String> warnings,
                                           FragmentClauseHint clauseHint,
                                           boolean inInsertContext,
                                           Integer adaptiveInsertWidth) {
        if (children.isEmpty()) {
            return new FragmentContext("", false);
        }
        String indentUnit = config.indentUnit();
        String baseIndent = indentUnit.repeat(Math.max(0, baseIndentLevel));
        boolean degraded = false;

        // Replace dynamic tags & CDATA sections with deterministic synthetic markers in the SQL buffer
        StringBuilder syntheticSql = new StringBuilder();
        Map<String, String> markerReplacements = new LinkedHashMap<>();
        int inlineSeq = 0;
        int blockSeq = 0;
        int opSeq = 0;

        for (MybatisXmlNode child : children) {
            switch (child.getKind()) {
                case TEXT -> syntheticSql.append(child.getRawText());
                case XML_COMMENT -> {
                    String marker = SqlLexer.BLOCK_MARKER_PREFIX + (blockSeq++) + SqlLexer.MARKER_SUFFIX;
                    markerReplacements.put(marker, child.getRawText().trim());
                    ensureSurroundingNewlines(syntheticSql, marker);
                }
                case CDATA_SECTION -> {
                    String inner = extractCdataInner(child.getRawText());
                    String trimmedInner = inner.trim();
                    if (INLINE_COMPACT_COMPARATORS.contains(trimmedInner)) {
                        String marker = SqlLexer.OP_MARKER_PREFIX + (opSeq++) + SqlLexer.MARKER_SUFFIX;
                        markerReplacements.put(marker, "<![CDATA[ " + trimmedInner + " ]]>");
                        ensureSpaceSeparator(syntheticSql, marker);
                    } else if (!config.isFormatDynamicTags()) {
                        String marker = SqlLexer.BLOCK_MARKER_PREFIX + (blockSeq++) + SqlLexer.MARKER_SUFFIX;
                        markerReplacements.put(marker, child.getRawText().trim());
                        ensureSurroundingNewlines(syntheticSql, marker);
                    } else {
                        FormatResult cdataRes = sqlEngine.formatWithDynamicPlaceholders(
                            inner, config, dialect, baseIndentLevel + 1, FragmentClauseHint.NONE, adaptiveInsertWidth
                        );
                        warnings.addAll(cdataRes.getWarnings());
                        if (cdataRes.isDegraded()) {
                            degraded = true;
                        }
                        String formattedCdata;
                        if (cdataRes.getFormattedText().isEmpty()) {
                            formattedCdata = "<![CDATA[]]>";
                        } else if (!cdataRes.getFormattedText().contains("\n") && cdataRes.getFormattedText().trim().length() <= 60) {
                            formattedCdata = "<![CDATA[ " + cdataRes.getFormattedText().trim() + " ]]>";
                        } else {
                            formattedCdata = "<![CDATA[\n" + cdataRes.getFormattedText() + "\n" + baseIndent + "]]>";
                        }
                        String marker = SqlLexer.BLOCK_MARKER_PREFIX + (blockSeq++) + SqlLexer.MARKER_SUFFIX;
                        markerReplacements.put(marker, formattedCdata);
                        ensureSurroundingNewlines(syntheticSql, marker);
                    }
                }
                case DYNAMIC_ELEMENT -> {
                    String tagLower = child.getTagName().toLowerCase(Locale.ROOT);
                    if (!config.isFormatDynamicTags()) {
                        String rawElem = reconstructRawElement(child);
                        String marker = "include".equals(tagLower)
                            ? SqlLexer.INLINE_MARKER_PREFIX + (inlineSeq++) + SqlLexer.MARKER_SUFFIX
                            : SqlLexer.BLOCK_MARKER_PREFIX + (blockSeq++) + SqlLexer.MARKER_SUFFIX;
                        markerReplacements.put(marker, rawElem);
                        if ("include".equals(tagLower)) {
                            ensureSpaceSeparator(syntheticSql, marker);
                        } else {
                            ensureSurroundingNewlines(syntheticSql, marker);
                        }
                        continue;
                    }

                    if ("include".equals(tagLower) && child.isSelfClosing()) {
                        String marker = SqlLexer.INLINE_MARKER_PREFIX + (inlineSeq++) + SqlLexer.MARKER_SUFFIX;
                        markerReplacements.put(marker, normalizeTagWhitespace(child.getOpenTag()));
                        ensureSpaceSeparator(syntheticSql, marker);
                        continue;
                    }

                    if ("bind".equals(tagLower) && child.isSelfClosing()) {
                        String marker = SqlLexer.BLOCK_MARKER_PREFIX + (blockSeq++) + SqlLexer.MARKER_SUFFIX;
                        markerReplacements.put(marker, normalizeTagWhitespace(child.getOpenTag()));
                        ensureSurroundingNewlines(syntheticSql, marker);
                        continue;
                    }

                    boolean precedingValues = inInsertContext && containsKeywordIgnoreCase(syntheticSql.toString(), "VALUES");
                    RenderedElement elem = renderDynamicElement(
                        child, baseIndentLevel, config, dialect, warnings, inInsertContext, precedingValues, adaptiveInsertWidth
                    );
                    if (elem.degraded) {
                        degraded = true;
                    }
                    String marker = SqlLexer.BLOCK_MARKER_PREFIX + (blockSeq++) + SqlLexer.MARKER_SUFFIX;
                    markerReplacements.put(marker, elem.renderedWithoutLeadingIndent);
                    ensureSurroundingNewlines(syntheticSql, marker);
                }
                default -> {
                }
            }
        }

        FormatResult sqlRes = sqlEngine.formatWithDynamicPlaceholders(
            syntheticSql.toString(), config, dialect, baseIndentLevel, clauseHint, adaptiveInsertWidth
        );
        warnings.addAll(sqlRes.getWarnings());
        if (sqlRes.isDegraded()) {
            degraded = true;
        }
        String rendered = sqlRes.getFormattedText();
        // Expand markers back to XML tags (with proper indentation for multiline blocks)
        rendered = expandMarkers(rendered, markerReplacements);
        return new FragmentContext(rendered, degraded);
    }

    private static final class RenderedElement {
        final String renderedWithoutLeadingIndent;
        final boolean degraded;

        RenderedElement(String renderedWithoutLeadingIndent, boolean degraded) {
            this.renderedWithoutLeadingIndent = renderedWithoutLeadingIndent;
            this.degraded = degraded;
        }
    }

    private RenderedElement renderDynamicElement(MybatisXmlNode elem,
                                                 int indentLevel,
                                                 ResolvedFormatConfig config,
                                                 SqlDialect dialect,
                                                 List<String> warnings,
                                                 boolean inInsertContext,
                                                 boolean precedingValues,
                                                 Integer adaptiveInsertWidth) {
        String indentUnit = config.indentUnit();
        String currentIndent = indentUnit.repeat(Math.max(0, indentLevel));
        String openTag = normalizeTagWhitespace(elem.getOpenTag());

        if (elem.isSelfClosing()) {
            return new RenderedElement(openTag, false);
        }

        String tagLower = elem.getTagName().toLowerCase(Locale.ROOT);
        String closeTag = elem.getCloseTag().trim();

        if ("choose".equals(tagLower)) {
            StringBuilder sb = new StringBuilder(openTag);
            boolean degraded = false;
            String childIndent = indentUnit.repeat(indentLevel + 1);
            for (MybatisXmlNode child : elem.getChildren()) {
                if (child.getKind() == MybatisXmlNode.Kind.TEXT && child.getRawText().isBlank()) {
                    continue;
                }
                if (child.getKind() == MybatisXmlNode.Kind.DYNAMIC_ELEMENT) {
                    RenderedElement sub = renderDynamicElement(
                        child, indentLevel + 1, config, dialect, warnings, inInsertContext, precedingValues, adaptiveInsertWidth
                    );
                    if (sub.degraded) degraded = true;
                    sb.append('\n').append(childIndent).append(sub.renderedWithoutLeadingIndent);
                } else if (child.getKind() == MybatisXmlNode.Kind.XML_COMMENT) {
                    sb.append('\n').append(childIndent).append(child.getRawText().trim());
                }
            }
            sb.append('\n').append(currentIndent).append(closeTag);
            return new RenderedElement(sb.toString(), degraded);
        }

        FragmentClauseHint innerHint = "where".equals(tagLower)
            ? FragmentClauseHint.WHERE
            : ("set".equals(tagLower)
                ? FragmentClauseHint.SET
                : (inInsertContext && "foreach".equals(tagLower)
                    ? (precedingValues ? FragmentClauseHint.VALUES : FragmentClauseHint.INSERT)
                    : FragmentClauseHint.NONE));
        FragmentContext inner = formatChildren(
            elem.getChildren(), indentLevel + 1, config, dialect, warnings, innerHint, inInsertContext, adaptiveInsertWidth
        );
        if (inner.formattedBody.isEmpty()) {
            return new RenderedElement(openTag + closeTag, inner.degraded);
        }

        // Compact single-line optimization for simple leaf tags in COMPACT preset
        boolean isLeafElement = elem.getChildren().stream()
            .noneMatch(c -> c.getKind() == MybatisXmlNode.Kind.DYNAMIC_ELEMENT || c.getKind() == MybatisXmlNode.Kind.XML_COMMENT);
        if (config.getPreset() == StylePreset.COMPACT
            && isLeafElement
            && !inner.formattedBody.contains("\n")
            && !"where".equals(tagLower)
            && !"set".equals(tagLower)) {
            String singleBody = inner.formattedBody.trim();
            int totalLineLen = currentIndent.length() + openTag.length() + singleBody.length() + closeTag.length();
            if (totalLineLen <= config.getMaxLineLength()) {
                return new RenderedElement(openTag + singleBody + closeTag, inner.degraded);
            }
        }

        StringBuilder sb = new StringBuilder(openTag)
            .append('\n')
            .append(inner.formattedBody)
            .append('\n')
            .append(currentIndent)
            .append(closeTag);
        return new RenderedElement(sb.toString(), inner.degraded);
    }

    private static String expandMarkers(String rendered, Map<String, String> markerReplacements) {
        if (markerReplacements.isEmpty()) {
            return rendered;
        }
        String result = rendered;
        for (Map.Entry<String, String> entry : markerReplacements.entrySet()) {
            String marker = entry.getKey();
            String value = entry.getValue();
            int idx = result.indexOf(marker);
            if (idx < 0) {
                continue;
            }
            // Block marker: replacement string already embeds internal indentation for lines 2..N
            result = result.replace(marker, value);
        }
        return result;
    }

    private static void ensureSpaceSeparator(StringBuilder sb, String marker) {
        if (sb.length() > 0 && !Character.isWhitespace(sb.charAt(sb.length() - 1))) {
            sb.append(' ');
        }
        sb.append(marker).append(' ');
    }

    private static void ensureSurroundingNewlines(StringBuilder sb, String marker) {
        if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '\n') {
            sb.append('\n');
        }
        sb.append(marker).append('\n');
    }

    private static String extractCdataInner(String rawCdata) {
        if (rawCdata.startsWith("<![CDATA[") && rawCdata.endsWith("]]>")) {
            return rawCdata.substring(9, rawCdata.length() - 3);
        }
        return rawCdata;
    }

    private static String reconstructRawElement(MybatisXmlNode node) {
        if (node.getKind() == MybatisXmlNode.Kind.TEXT || node.getKind() == MybatisXmlNode.Kind.RAW_OUTSIDE) {
            return node.getRawText();
        }
        if (node.getKind() == MybatisXmlNode.Kind.CDATA_SECTION || node.getKind() == MybatisXmlNode.Kind.XML_COMMENT) {
            return node.getRawText();
        }
        if (node.isSelfClosing()) {
            return node.getOpenTag();
        }
        StringBuilder sb = new StringBuilder(node.getOpenTag());
        for (MybatisXmlNode child : node.getChildren()) {
            sb.append(reconstructRawElement(child));
        }
        sb.append(node.getCloseTag());
        return sb.toString();
    }

    private static String normalizeTagWhitespace(String openTag) {
        if (openTag == null) {
            return "";
        }
        return TRAILING_WS_AT_EOL.matcher(openTag.trim()).replaceAll("");
    }

    private static int detectPrecedingIndentLevel(StringBuilder out, ResolvedFormatConfig config) {
        int lastNl = out.lastIndexOf("\n");
        String tail = lastNl >= 0 ? out.substring(lastNl + 1) : out.toString();
        int spaces = 0;
        for (int i = 0; i < tail.length(); i++) {
            char c = tail.charAt(i);
            if (c == ' ') {
                spaces++;
            } else if (c == '\t') {
                spaces += config.indentDisplayWidth();
            } else {
                break;
            }
        }
        if (spaces == 0) {
            return 0;
        }
        return Math.max(1, Math.round((float) spaces / Math.max(1, config.indentDisplayWidth())));
    }

    private static boolean containsKeywordIgnoreCase(String text, String keyword) {
        if (text == null || text.isEmpty() || keyword == null || keyword.isEmpty()) {
            return false;
        }
        String upperText = text.toUpperCase(Locale.ROOT);
        String upperKw = keyword.toUpperCase(Locale.ROOT);
        int idx = 0;
        while ((idx = upperText.indexOf(upperKw, idx)) >= 0) {
            boolean leftBoundary = idx == 0 || !Character.isLetterOrDigit(upperText.charAt(idx - 1)) && upperText.charAt(idx - 1) != '_';
            int after = idx + upperKw.length();
            boolean rightBoundary = after >= upperText.length() || !Character.isLetterOrDigit(upperText.charAt(after)) && upperText.charAt(after) != '_';
            if (leftBoundary && rightBoundary) {
                return true;
            }
            idx = after;
        }
        return false;
    }

    private static String detectLineSeparator(String text) {
        int crlf = 0;
        int lf = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\r') {
                if (i + 1 < text.length() && text.charAt(i + 1) == '\n') {
                    crlf++;
                    i++;
                }
            } else if (c == '\n') {
                lf++;
            }
        }
        return crlf > lf ? "\r\n" : "\n";
    }
}
