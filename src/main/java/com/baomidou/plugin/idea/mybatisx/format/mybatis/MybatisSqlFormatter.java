package com.baomidou.plugin.idea.mybatisx.format.mybatis;

import com.baomidou.plugin.idea.mybatisx.format.config.DynamicTagAlignment;
import com.baomidou.plugin.idea.mybatisx.format.config.DynamicTagBodyIndent;
import com.baomidou.plugin.idea.mybatisx.format.config.SemicolonMode;
import com.baomidou.plugin.idea.mybatisx.format.config.SqlFormatterConfig.ResolvedFormatConfig;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlDialect;
import com.baomidou.plugin.idea.mybatisx.format.engine.FormatResult;
import com.baomidou.plugin.idea.mybatisx.format.engine.SqlFormatterEngine;
import com.baomidou.plugin.idea.mybatisx.format.engine.SqlFormatterEngine.FragmentClauseHint;
import com.baomidou.plugin.idea.mybatisx.format.engine.SqlFormatterEngine.TagDescriptor;
import com.baomidou.plugin.idea.mybatisx.format.engine.SqlFormatterEngine.TagSemantic;
import com.baomidou.plugin.idea.mybatisx.format.lexer.SqlLexer;

import java.util.ArrayList;
import java.util.HashMap;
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
    private static final Pattern XML_ATTR_PATTERN_PREFIX = Pattern.compile("(?i)(?:^|\\s)prefix\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')");
    private static final Pattern XML_ATTR_PATTERN_OPEN = Pattern.compile("(?i)(?:^|\\s)open\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')");
    private static final Pattern XML_ATTR_PATTERN_CLOSE = Pattern.compile("(?i)(?:^|\\s)close\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')");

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
                // Reusable <sql> fragments are embedded via <include>, so never force trailing semicolons on them.
                ResolvedFormatConfig stmtConfig = "sql".equalsIgnoreCase(node.getTagName())
                    && config.getSemicolon() == SemicolonMode.ALWAYS
                    ? config.withSemicolon(SemicolonMode.PRESERVE)
                    : config;
                FragmentContext ctx = formatChildren(
                    node.getChildren(),
                    stmtIndentLevel + 1,
                    stmtConfig,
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
                    String normalizedBody = applyLineSeparator(ctx.formattedBody, lineSep);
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
                applyLineSeparator(plain.getFormattedText(), lineSep),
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
                applyLineSeparator(plain.getFormattedText(), lineSep),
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
            applyLineSeparator(ctx.formattedBody, lineSep),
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
        // Replace dynamic tags & CDATA sections with deterministic synthetic markers in ONE unified SQL buffer
        // so that SQL inside <if>/<where>/<set>/<foreach>/<choose>/<trim> aligns seamlessly with the main SQL.
        SyntheticStreamBuilder stream = new SyntheticStreamBuilder();
        boolean degraded = appendNodesToStream(
            children, baseIndentLevel, config, dialect, warnings, adaptiveInsertWidth, stream
        );

        FormatResult sqlRes = sqlEngine.formatWithDynamicPlaceholders(
            stream.syntheticSql.toString(),
            config,
            dialect,
            baseIndentLevel,
            clauseHint,
            adaptiveInsertWidth,
            stream.tagDescriptors
        );
        warnings.addAll(sqlRes.getWarnings());
        if (sqlRes.isDegraded()) {
            degraded = true;
        }
        String rendered = sqlRes.getFormattedText();
        // Expand remaining block/inline/operator markers back to XML
        rendered = expandMarkers(rendered, stream.markerReplacements);
        return new FragmentContext(rendered, degraded);
    }

    private static final class SyntheticStreamBuilder {
        final StringBuilder syntheticSql = new StringBuilder();
        final Map<String, String> markerReplacements = new LinkedHashMap<>();
        final Map<String, TagDescriptor> tagDescriptors = new HashMap<>();
        int inlineSeq;
        int blockSeq;
        int tagSeq;
        int opSeq;
    }

    private boolean appendNodesToStream(List<MybatisXmlNode> children,
                                        int baseIndentLevel,
                                        ResolvedFormatConfig config,
                                        SqlDialect dialect,
                                        List<String> warnings,
                                        Integer adaptiveInsertWidth,
                                        SyntheticStreamBuilder stream) {
        boolean degraded = false;
        for (MybatisXmlNode child : children) {
            switch (child.getKind()) {
                case TEXT -> stream.syntheticSql.append(child.getRawText());
                case XML_COMMENT -> {
                    String marker = SqlLexer.BLOCK_MARKER_PREFIX + (stream.blockSeq++) + SqlLexer.MARKER_SUFFIX;
                    stream.markerReplacements.put(marker, child.getRawText().trim());
                    ensureMarkerSeparator(stream.syntheticSql, marker, dialect);
                }
                case CDATA_SECTION -> {
                    String inner = extractCdataInner(child.getRawText());
                    String trimmedInner = inner.trim();
                    if (INLINE_COMPACT_COMPARATORS.contains(trimmedInner)) {
                        String marker = SqlLexer.OP_MARKER_PREFIX + (stream.opSeq++) + SqlLexer.MARKER_SUFFIX;
                        stream.markerReplacements.put(marker, "<![CDATA[ " + trimmedInner + " ]]>");
                        ensureSpaceSeparator(stream.syntheticSql, marker);
                    } else if (!config.isFormatDynamicTags()) {
                        String marker = SqlLexer.BLOCK_MARKER_PREFIX + (stream.blockSeq++) + SqlLexer.MARKER_SUFFIX;
                        stream.markerReplacements.put(marker, child.getRawText().trim());
                        ensureMarkerSeparator(stream.syntheticSql, marker, dialect);
                    } else if (trimmedInner.isEmpty()) {
                        String marker = SqlLexer.BLOCK_MARKER_PREFIX + (stream.blockSeq++) + SqlLexer.MARKER_SUFFIX;
                        stream.markerReplacements.put(marker, "<![CDATA[]]>");
                        stream.tagDescriptors.put(marker, new TagDescriptor("cdata", TagSemantic.CDATA, "<![CDATA[]]>", false, false, true));
                        ensureMarkerSeparator(stream.syntheticSql, marker, dialect);
                    } else {
                        String openMarker = SqlLexer.TAG_OPEN_MARKER_PREFIX + (stream.tagSeq++) + SqlLexer.MARKER_SUFFIX;
                        String closeMarker = SqlLexer.TAG_CLOSE_MARKER_PREFIX + (stream.tagSeq++) + SqlLexer.MARKER_SUFFIX;
                        stream.tagDescriptors.put(openMarker, new TagDescriptor("cdata", TagSemantic.CDATA, "<![CDATA[", false, false, true));
                        stream.tagDescriptors.put(closeMarker, new TagDescriptor("cdata", TagSemantic.CDATA, "]]>", false, false, true));
                        ensureMarkerSeparator(stream.syntheticSql, openMarker, dialect);
                        stream.syntheticSql.append(inner);
                        ensureMarkerSeparator(stream.syntheticSql, closeMarker, dialect);
                    }
                }
                case DYNAMIC_ELEMENT -> {
                    String tagLower = child.getTagName().toLowerCase(Locale.ROOT);
                    if (!config.isFormatDynamicTags()) {
                        String rawElem = reconstructRawElement(child);
                        String marker = "include".equals(tagLower)
                            ? SqlLexer.INLINE_MARKER_PREFIX + (stream.inlineSeq++) + SqlLexer.MARKER_SUFFIX
                            : SqlLexer.BLOCK_MARKER_PREFIX + (stream.blockSeq++) + SqlLexer.MARKER_SUFFIX;
                        stream.markerReplacements.put(marker, rawElem);
                        if ("include".equals(tagLower)) {
                            ensureSpaceSeparator(stream.syntheticSql, marker);
                        } else {
                            ensureMarkerSeparator(stream.syntheticSql, marker, dialect);
                        }
                        continue;
                    }

                    if ("include".equals(tagLower)) {
                        String marker = SqlLexer.INLINE_MARKER_PREFIX + (stream.inlineSeq++) + SqlLexer.MARKER_SUFFIX;
                        String text = child.isSelfClosing()
                            ? normalizeTagWhitespace(child.getOpenTag())
                            : reconstructRawElement(child);
                        stream.markerReplacements.put(marker, text);
                        ensureSpaceSeparator(stream.syntheticSql, marker);
                        continue;
                    }

                    if ("bind".equals(tagLower) && child.isSelfClosing()) {
                        String marker = SqlLexer.BLOCK_MARKER_PREFIX + (stream.blockSeq++) + SqlLexer.MARKER_SUFFIX;
                        String openTag = normalizeTagWhitespace(child.getOpenTag());
                        stream.markerReplacements.put(marker, openTag);
                        stream.tagDescriptors.put(marker, new TagDescriptor("bind", TagSemantic.IF, openTag, false, false, true));
                        ensureMarkerSeparator(stream.syntheticSql, marker, dialect);
                        continue;
                    }

                    if ("selectkey".equals(tagLower)) {
                        RenderedElement elem = renderSelectKeyElement(
                            child, baseIndentLevel, config, dialect, warnings, adaptiveInsertWidth
                        );
                        if (elem.degraded) {
                            degraded = true;
                        }
                        String marker = SqlLexer.BLOCK_MARKER_PREFIX + (stream.blockSeq++) + SqlLexer.MARKER_SUFFIX;
                        stream.markerReplacements.put(marker, elem.renderedWithoutLeadingIndent);
                        stream.tagDescriptors.put(marker, new TagDescriptor("selectKey", TagSemantic.IF, elem.renderedWithoutLeadingIndent, false, false, true));
                        ensureMarkerSeparator(stream.syntheticSql, marker, dialect);
                        continue;
                    }

                    String openTag = normalizeTagWhitespace(child.getOpenTag());
                    if (child.isSelfClosing()) {
                        String marker = SqlLexer.BLOCK_MARKER_PREFIX + (stream.blockSeq++) + SqlLexer.MARKER_SUFFIX;
                        stream.markerReplacements.put(marker, openTag);
                        stream.tagDescriptors.put(marker, new TagDescriptor(tagLower, TagSemantic.IF, openTag, false, false, true));
                        ensureMarkerSeparator(stream.syntheticSql, marker, dialect);
                        continue;
                    }

                    String closeTag = child.getCloseTag().trim();
                    if (hasOnlyBlankText(child.getChildren())) {
                        String combined = openTag + closeTag;
                        String marker = SqlLexer.BLOCK_MARKER_PREFIX + (stream.blockSeq++) + SqlLexer.MARKER_SUFFIX;
                        stream.markerReplacements.put(marker, combined);
                        stream.tagDescriptors.put(marker, new TagDescriptor(tagLower, TagSemantic.IF, combined, false, false, true));
                        ensureMarkerSeparator(stream.syntheticSql, marker, dialect);
                        continue;
                    }

                    TagSemantic semantic = classifyDynamicTagSemantic(tagLower, openTag);
                    String openAttr = extractXmlAttribute(XML_ATTR_PATTERN_OPEN, openTag);
                    String closeAttr = extractXmlAttribute(XML_ATTR_PATTERN_CLOSE, openTag);
                    String prefixAttr = extractXmlAttribute(XML_ATTR_PATTERN_PREFIX, openTag);
                    boolean hasOpenParenAttr = (openAttr != null && openAttr.contains("("))
                        || ("trim".equals(tagLower) && prefixAttr != null && prefixAttr.trim().endsWith("("));
                    boolean hasCloseParenAttr = (closeAttr != null && closeAttr.contains(")"))
                        || ("trim".equals(tagLower) && "(".equals(prefixAttr != null ? prefixAttr.trim() : null));

                    String openMarker = SqlLexer.TAG_OPEN_MARKER_PREFIX + (stream.tagSeq++) + SqlLexer.MARKER_SUFFIX;
                    String closeMarker = SqlLexer.TAG_CLOSE_MARKER_PREFIX + (stream.tagSeq++) + SqlLexer.MARKER_SUFFIX;
                    stream.tagDescriptors.put(openMarker, new TagDescriptor(tagLower, semantic, openTag, hasOpenParenAttr, hasCloseParenAttr, true));
                    stream.tagDescriptors.put(closeMarker, new TagDescriptor(tagLower, semantic, closeTag, hasOpenParenAttr, hasCloseParenAttr, true));

                    ensureMarkerSeparator(stream.syntheticSql, openMarker, dialect);
                    List<MybatisXmlNode> childNodes = "choose".equals(tagLower)
                        ? filterChooseChildren(child.getChildren())
                        : child.getChildren();
                    if (appendNodesToStream(childNodes, baseIndentLevel, config, dialect, warnings, adaptiveInsertWidth, stream)) {
                        degraded = true;
                    }
                    ensureMarkerSeparator(stream.syntheticSql, closeMarker, dialect);
                }
                default -> {
                }
            }
        }
        return degraded;
    }

    private RenderedElement renderSelectKeyElement(MybatisXmlNode elem,
                                                   int indentLevel,
                                                   ResolvedFormatConfig config,
                                                   SqlDialect dialect,
                                                   List<String> warnings,
                                                   Integer adaptiveInsertWidth) {
        String indentUnit = config.indentUnit();
        String openTag = normalizeTagWhitespace(elem.getOpenTag());
        if (elem.isSelfClosing()) {
            return new RenderedElement(openTag, false);
        }
        String closeTag = elem.getCloseTag().trim();
        int innerIndentLevel = (config.getDynamicTagAlignment() == DynamicTagAlignment.LEFTMOST
            || config.getContainerTagBodyIndent() == DynamicTagBodyIndent.ALIGN)
            ? indentLevel
            : indentLevel + 1;
        // <selectKey> runs as an embedded sub-statement in JDBC; avoid forcing trailing ';' under ALWAYS.
        ResolvedFormatConfig selectKeyConfig = config.getSemicolon() == SemicolonMode.ALWAYS
            ? config.withSemicolon(SemicolonMode.PRESERVE)
            : config;
        FragmentContext inner = formatChildren(
            elem.getChildren(), innerIndentLevel, selectKeyConfig, dialect, warnings, FragmentClauseHint.NONE, false, adaptiveInsertWidth
        );
        if (inner.formattedBody.isEmpty()) {
            return new RenderedElement(openTag + closeTag, inner.degraded);
        }
        String closeIndent = config.getDynamicTagAlignment() == DynamicTagAlignment.LEFTMOST
            ? ""
            : indentUnit.repeat(Math.max(0, indentLevel));
        String rendered = openTag + "\n" + inner.formattedBody + "\n" + closeIndent + closeTag;
        return new RenderedElement(rendered, inner.degraded);
    }

    private static List<MybatisXmlNode> filterChooseChildren(List<MybatisXmlNode> children) {
        List<MybatisXmlNode> filtered = new ArrayList<>(children.size());
        for (MybatisXmlNode child : children) {
            if (child.getKind() == MybatisXmlNode.Kind.TEXT && child.getRawText().isBlank()) {
                continue;
            }
            filtered.add(child);
        }
        return filtered;
    }

    private static boolean hasOnlyBlankText(List<MybatisXmlNode> children) {
        for (MybatisXmlNode child : children) {
            if (child.getKind() != MybatisXmlNode.Kind.TEXT || !child.getRawText().isBlank()) {
                return false;
            }
        }
        return true;
    }

    private static TagSemantic classifyDynamicTagSemantic(String tagLower, String openTag) {
        return switch (tagLower) {
            case "where" -> TagSemantic.WHERE;
            case "set" -> TagSemantic.SET;
            case "choose" -> TagSemantic.CHOOSE;
            case "when", "otherwise" -> TagSemantic.BRANCH;
            case "foreach" -> TagSemantic.FOREACH;
            case "trim" -> {
                String prefix = extractXmlAttribute(XML_ATTR_PATTERN_PREFIX, openTag);
                String trimmed = prefix == null ? "" : prefix.trim().toUpperCase(Locale.ROOT);
                if (trimmed.equals("WHERE") || trimmed.startsWith("WHERE ")) {
                    yield TagSemantic.WHERE;
                }
                if (trimmed.equals("SET") || trimmed.startsWith("SET ")) {
                    yield TagSemantic.SET;
                }
                if (trimmed.equals("(")) {
                    yield TagSemantic.TRIM_PAREN;
                }
                yield TagSemantic.IF;
            }
            default -> TagSemantic.IF;
        };
    }

    private static String extractXmlAttribute(Pattern pattern, String openTag) {
        if (openTag == null || openTag.isEmpty()) {
            return null;
        }
        Matcher matcher = pattern.matcher(openTag);
        if (matcher.find()) {
            return matcher.group(1) != null ? matcher.group(1) : matcher.group(2);
        }
        return null;
    }

    private static final class RenderedElement {
        final String renderedWithoutLeadingIndent;
        final boolean degraded;

        RenderedElement(String renderedWithoutLeadingIndent, boolean degraded) {
            this.renderedWithoutLeadingIndent = renderedWithoutLeadingIndent;
            this.degraded = degraded;
        }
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

    private static void ensureMarkerSeparator(StringBuilder sb, String marker, SqlDialect dialect) {
        if (sb.length() > 0) {
            if (endsWithUnclosedLineComment(sb, dialect)) {
                sb.append('\n');
            } else if (!Character.isWhitespace(sb.charAt(sb.length() - 1))) {
                sb.append(' ');
            }
        }
        sb.append(marker).append(' ');
    }

    /**
     * Checks whether the trailing line of {@code sb} contains an unclosed single-line comment
     * ({@code --} or dialect-enabled {@code #}), so a synthetic marker appended after it will not
     * be swallowed into the comment.
     */
    private static boolean endsWithUnclosedLineComment(CharSequence sb, SqlDialect dialect) {
        int lineStart = 0;
        for (int i = sb.length() - 1; i >= 0; i--) {
            char c = sb.charAt(i);
            if (c == '\n' || c == '\r') {
                lineStart = i + 1;
                break;
            }
        }
        boolean inSingle = false;
        boolean inDouble = false;
        boolean inBacktick = false;
        boolean inBlockComment = false;
        boolean hashComment = dialect != null && dialect.isSupportsHashLineComment();
        int len = sb.length();
        for (int i = lineStart; i < len; i++) {
            char c = sb.charAt(i);
            char next = i + 1 < len ? sb.charAt(i + 1) : '\0';
            if (inBlockComment) {
                if (c == '*' && next == '/') {
                    inBlockComment = false;
                    i++;
                }
                continue;
            }
            if (inSingle) {
                if (c == '\\' && next != '\0') {
                    i++;
                } else if (c == '\'' && next == '\'') {
                    i++;
                } else if (c == '\'') {
                    inSingle = false;
                }
                continue;
            }
            if (inDouble) {
                if (c == '\\' && next != '\0') {
                    i++;
                } else if (c == '"' && next == '"') {
                    i++;
                } else if (c == '"') {
                    inDouble = false;
                }
                continue;
            }
            if (inBacktick) {
                if (c == '`' && next == '`') {
                    i++;
                } else if (c == '`') {
                    inBacktick = false;
                }
                continue;
            }
            if (c == '/' && next == '*') {
                inBlockComment = true;
                i++;
            } else if (c == '\'') {
                inSingle = true;
            } else if (c == '"') {
                inDouble = true;
            } else if (c == '`') {
                inBacktick = true;
            } else if (c == '-' && next == '-') {
                return true;
            } else if (hashComment && c == '#' && next != '{') {
                return true;
            }
        }
        return false;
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

    private static String applyLineSeparator(String text, String lineSep) {
        return text.replace("\r\n", "\n").replace("\n", lineSep);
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
