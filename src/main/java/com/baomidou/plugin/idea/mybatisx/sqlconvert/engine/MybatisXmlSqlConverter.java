package com.baomidou.plugin.idea.mybatisx.sqlconvert.engine;

import com.baomidou.plugin.idea.mybatisx.format.SqlFormatterFacade;
import com.baomidou.plugin.idea.mybatisx.format.config.SqlFormatterConfig;
import com.baomidou.plugin.idea.mybatisx.format.config.StylePreset;
import com.baomidou.plugin.idea.mybatisx.format.engine.FormatResult;
import com.baomidou.plugin.idea.mybatisx.format.mybatis.MybatisXmlNode;
import com.baomidou.plugin.idea.mybatisx.format.mybatis.MybatisXmlScanner;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlConversionResult;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlConversionResult.BoundParameter;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlFormatStyle;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlStatementSource;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableSpec;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableType;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Evaluates a MyBatis XML statement with user-supplied variable values to produce executable SQL
 * (and a corresponding parameterized {@code ?} SQL representation).
 */
public final class MybatisXmlSqlConverter {

    private static final String[] WHERE_PREFIX_OVERRIDES = {"AND", "OR"};
    private static final String[] SET_OVERRIDES = {","};

    private static final Pattern PLACEHOLDER_PATTERN = Pattern.compile("([#$])\\{([^}]+)}");

    private MybatisXmlSqlConverter() {
    }

    public static @NotNull SqlConversionResult convert(@NotNull SqlStatementSource source,
                                                       @NotNull List<SqlVariableSpec> specs,
                                                       @NotNull Map<String, SqlVariableValue> values,
                                                       boolean formatSql,
                                                       @Nullable SqlFormatterConfig formatterConfig,
                                                       @Nullable String dialectOverride) {
        return convert(
            source,
            specs,
            values,
            formatSql ? SqlFormatStyle.DEFAULT : SqlFormatStyle.RAW,
            formatterConfig,
            dialectOverride
        );
    }

    public static @NotNull SqlConversionResult convert(@NotNull SqlStatementSource source,
                                                       @NotNull List<SqlVariableSpec> specs,
                                                       @NotNull Map<String, SqlVariableValue> values,
                                                       @NotNull SqlFormatStyle formatStyle,
                                                       @Nullable SqlFormatterConfig formatterConfig,
                                                       @Nullable String dialectOverride) {
        MybatisXmlScanner scanner = new MybatisXmlScanner();
        MybatisXmlScanner.ScanResult scan = scanner.scanSqlFragment(source.getRawXmlBody());
        if (!scan.isValid()) {
            String err = scan.getError() != null ? scan.getError() : "Invalid XML fragment";
            return new SqlConversionResult(
                source.getRawXmlBody().trim(),
                source.getRawXmlBody().trim(),
                List.of(),
                0,
                0,
                List.of("XML parse error: " + err)
            );
        }

        Map<String, SqlVariableSpec> specByName = new HashMap<>();
        for (SqlVariableSpec spec : specs) {
            specByName.put(spec.getName(), spec);
        }

        Map<String, Object> rootScope = buildRootOgnlScope(specs, values);
        EvalContext ctx = new EvalContext(source, specByName, values);

        RenderedPair pair = ctx.renderNodes(scan.getNodes(), rootScope);

        String rawExecutable = cleanupSqlWhitespace(pair.executable);
        String rawParameterized = cleanupSqlWhitespace(pair.parameterized);

        String finalExecutable = formatSqlText(rawExecutable, formatStyle, formatterConfig, dialectOverride);
        String finalParameterized = formatSqlText(rawParameterized, formatStyle, formatterConfig, dialectOverride);

        return new SqlConversionResult(
            finalExecutable,
            finalParameterized,
            ctx.boundParameters,
            ctx.substitutedCount,
            ctx.expandedIncludeCount,
            ctx.warnings
        );
    }

    /**
     * Builds the effective {@link SqlFormatterConfig} for a selected {@link SqlFormatStyle}.
     */
    public static @NotNull SqlFormatterConfig resolveFormatterConfig(@NotNull SqlFormatStyle style,
                                                                     @Nullable SqlFormatterConfig baseConfig) {
        SqlFormatterConfig effective = baseConfig != null ? baseConfig.copy() : SqlFormatterConfig.defaults();
        StylePreset preset = style.getPreset();
        if (preset != null) {
            SqlFormatterConfig.StyleConfig cleanStyle = new SqlFormatterConfig.StyleConfig();
            cleanStyle.setPreset(preset);
            effective.setStyle(cleanStyle);
        }
        return effective;
    }

    /**
     * Formats standalone SQL text according to the chosen {@link SqlFormatStyle} and SQL dialect.
     * Used both for automatic XML conversion and for on-demand reformatting of manually edited SQL.
     */
    public static @NotNull String formatSqlText(@Nullable String sql,
                                                @NotNull SqlFormatStyle style,
                                                @Nullable SqlFormatterConfig baseConfig,
                                                @Nullable String dialectOverride) {
        if (sql == null || sql.isBlank()) {
            return "";
        }
        if (style == SqlFormatStyle.RAW) {
            return sql;
        }
        if (style == SqlFormatStyle.SINGLE_LINE) {
            return toSingleLineSql(sql);
        }
        SqlFormatterConfig cfg = resolveFormatterConfig(style, baseConfig);
        SqlFormatterFacade facade = new SqlFormatterFacade(cfg);
        FormatResult formatted = facade.formatSql(sql, dialectOverride);
        if (!formatted.isSkipped() && formatted.getFormattedText() != null && !formatted.getFormattedText().isBlank()) {
            return formatted.getFormattedText().trim();
        }
        return sql.trim();
    }

    /**
     * Collapses formatted multi-line SQL into a single-line SQL string while preserving string literals.
     */
    public static @NotNull String toSingleLineSql(@Nullable String sql) {
        if (sql == null || sql.isBlank()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(sql.length());
        boolean pendingSpace = false;
        int len = sql.length();
        int i = 0;
        while (i < len) {
            char c = sql.charAt(i);
            if (c == '\'' || c == '"' || c == '`') {
                if (pendingSpace && sb.length() > 0) {
                    sb.append(' ');
                    pendingSpace = false;
                }
                char q = c;
                sb.append(c);
                i++;
                while (i < len) {
                    char ch = sql.charAt(i++);
                    sb.append(ch);
                    if (ch == '\\' && i < len) {
                        sb.append(sql.charAt(i++));
                    } else if (ch == q) {
                        if (i < len && sql.charAt(i) == q) {
                            sb.append(sql.charAt(i++));
                        } else {
                            break;
                        }
                    }
                }
                continue;
            }
            if (Character.isWhitespace(c)) {
                pendingSpace = true;
                i++;
                continue;
            }
            if (pendingSpace && sb.length() > 0) {
                sb.append(' ');
                pendingSpace = false;
            }
            sb.append(c);
            i++;
        }
        return sb.toString().trim();
    }

    /**
     * Formats a MyBatis-style log summary containing the parameterized {@code ?} SQL and bound parameters.
     */
    public static @NotNull String formatParameterizedCopyText(@NotNull SqlConversionResult result) {
        StringBuilder sb = new StringBuilder();
        sb.append(result.getParameterizedSql());
        if (!result.getBoundParameters().isEmpty()) {
            sb.append("\n\n-- Parameters: ");
            for (int i = 0; i < result.getBoundParameters().size(); i++) {
                if (i > 0) {
                    sb.append(", ");
                }
                BoundParameter bp = result.getBoundParameters().get(i);
                if (bp.isNull()) {
                    sb.append("null");
                } else {
                    sb.append(bp.displayValue()).append('(').append(bp.type().name()).append(')');
                }
            }
        }
        return sb.toString();
    }

    private static Map<String, Object> buildRootOgnlScope(@NotNull List<SqlVariableSpec> specs,
                                                          @NotNull Map<String, SqlVariableValue> values) {
        Map<String, Object> scope = new LinkedHashMap<>();
        Map<String, SqlVariableSpec> specMap = new HashMap<>();
        for (SqlVariableSpec spec : specs) {
            specMap.put(spec.getName(), spec);
        }
        for (Map.Entry<String, SqlVariableValue> entry : values.entrySet()) {
            String key = entry.getKey();
            SqlVariableValue val = entry.getValue();
            SqlVariableSpec spec = specMap.get(key);
            Object runtimeVal = toRuntimeValue(val, spec != null ? spec.getCollectionElementType() : null);
            scope.put(key, runtimeVal);
        }
        // Ensure specs without explicit entries default to null in OGNL scope
        for (SqlVariableSpec spec : specs) {
            scope.putIfAbsent(spec.getName(), null);
        }
        return scope;
    }

    static @Nullable Object toRuntimeValue(@Nullable SqlVariableValue value,
                                           @Nullable SqlVariableType collectionElementHint) {
        if (value == null || !value.isEnabled()) {
            return null;
        }
        String raw = value.getRawText();
        return switch (value.getType()) {
            case NUMBER -> {
                Number n = MiniJsonParser.tryParseNumber(raw);
                yield n != null ? n : raw;
            }
            case BOOLEAN -> {
                String trimmed = raw.trim();
                if ("true".equalsIgnoreCase(trimmed) || "1".equals(trimmed)) {
                    yield Boolean.TRUE;
                }
                if ("false".equalsIgnoreCase(trimmed) || "0".equals(trimmed)) {
                    yield Boolean.FALSE;
                }
                yield Boolean.parseBoolean(trimmed);
            }
            case COLLECTION -> MiniJsonParser.parseCollectionInput(raw, collectionElementHint);
            case STRING, DATE, DATETIME, RAW -> raw;
        };
    }

    private record RenderedPair(String executable, String parameterized) {
        static final RenderedPair EMPTY = new RenderedPair("", "");
    }

    private static final class EvalContext {
        private final SqlStatementSource source;
        private final Map<String, SqlVariableSpec> specByName;
        private final Map<String, SqlVariableValue> values;
        private final MybatisXmlScanner scanner = new MybatisXmlScanner();
        private final Set<String> activeIncludes = new HashSet<>();
        private final List<BoundParameter> boundParameters = new ArrayList<>();
        private final List<String> warnings = new ArrayList<>();
        private int substitutedCount;
        private int expandedIncludeCount;

        EvalContext(SqlStatementSource source,
                    Map<String, SqlVariableSpec> specByName,
                    Map<String, SqlVariableValue> values) {
            this.source = source;
            this.specByName = specByName;
            this.values = values;
        }

        RenderedPair renderNodes(@NotNull List<MybatisXmlNode> nodes, @NotNull Map<String, Object> scope) {
            StringBuilder execBuf = new StringBuilder();
            StringBuilder paramBuf = new StringBuilder();
            Map<String, Object> localScope = new LinkedHashMap<>(scope);

            for (MybatisXmlNode node : nodes) {
                switch (node.getKind()) {
                    case TEXT, RAW_OUTSIDE -> {
                        String decoded = OgnlExpressionEvaluator.decodeXmlEntities(node.getRawText());
                        RenderedPair rendered = substitutePlaceholders(decoded, localScope);
                        appendSegment(execBuf, rendered.executable);
                        appendSegment(paramBuf, rendered.parameterized);
                    }
                    case CDATA_SECTION -> {
                        String raw = node.getRawText();
                        int start = raw.startsWith("<![CDATA[") ? 9 : 0;
                        int end = raw.endsWith("]]>") ? raw.length() - 3 : raw.length();
                        if (end > start) {
                            RenderedPair rendered = substitutePlaceholders(raw.substring(start, end), localScope);
                            appendSegment(execBuf, rendered.executable);
                            appendSegment(paramBuf, rendered.parameterized);
                        }
                    }
                    case XML_COMMENT -> {
                        ensureSpace(execBuf);
                        ensureSpace(paramBuf);
                    }
                    case DYNAMIC_ELEMENT, STATEMENT_ELEMENT -> {
                        RenderedPair rendered = renderElement(node, localScope);
                        if (!rendered.executable.isEmpty() || !rendered.parameterized.isEmpty()) {
                            appendSegment(execBuf, rendered.executable);
                            appendSegment(paramBuf, rendered.parameterized);
                        }
                    }
                }
            }
            return new RenderedPair(execBuf.toString(), paramBuf.toString());
        }

        private RenderedPair renderElement(@NotNull MybatisXmlNode node, @NotNull Map<String, Object> localScope) {
            String tag = node.getTagName() == null ? "" : node.getTagName().toLowerCase(Locale.ROOT);
            String openTag = node.getOpenTag();

            return switch (tag) {
                case "include" -> renderInclude(node, openTag, localScope);
                case "if" -> renderIf(node, openTag, localScope);
                case "choose" -> renderChoose(node, localScope);
                case "where" -> renderTrim(node, "WHERE", null, WHERE_PREFIX_OVERRIDES, null, localScope);
                case "set" -> renderTrim(node, "SET", null, SET_OVERRIDES, SET_OVERRIDES, localScope);
                case "trim" -> {
                    String prefix = SqlVariableExtractor.readXmlAttribute(openTag, "prefix");
                    String suffix = SqlVariableExtractor.readXmlAttribute(openTag, "suffix");
                    String prefixOv = SqlVariableExtractor.readXmlAttribute(openTag, "prefixOverrides");
                    String suffixOv = SqlVariableExtractor.readXmlAttribute(openTag, "suffixOverrides");
                    yield renderTrim(
                        node,
                        prefix,
                        suffix,
                        prefixOv == null || prefixOv.isBlank() ? null : prefixOv.split("\\|"),
                        suffixOv == null || suffixOv.isBlank() ? null : suffixOv.split("\\|"),
                        localScope
                    );
                }
                case "foreach" -> renderForeach(node, openTag, localScope);
                case "bind" -> {
                    String name = SqlVariableExtractor.readXmlAttribute(openTag, "name");
                    String valueExpr = SqlVariableExtractor.readXmlAttribute(openTag, "value");
                    if (name != null && !name.isBlank() && valueExpr != null) {
                        try {
                            Object evaluated = OgnlExpressionEvaluator.evaluate(valueExpr, localScope);
                            localScope.put(name.trim(), evaluated);
                        } catch (RuntimeException ex) {
                            addWarning("<bind name=\"" + name + "\"> evaluation failed: " + ex.getMessage());
                        }
                    }
                    yield RenderedPair.EMPTY;
                }
                case "selectkey" -> {
                    addWarning("Skipped <selectKey> block in converted SQL");
                    yield RenderedPair.EMPTY;
                }
                default -> renderNodes(node.getChildren(), localScope);
            };
        }

        private RenderedPair renderInclude(@NotNull MybatisXmlNode node,
                                           @NotNull String openTag,
                                           @NotNull Map<String, Object> localScope) {
            String refid = SqlVariableExtractor.readXmlAttribute(openTag, "refid");
            if (refid == null || refid.isBlank()) {
                return RenderedPair.EMPTY;
            }
            String cleanRef = refid.trim();
            if (!activeIncludes.add(cleanRef)) {
                addWarning("Detected cyclic <include refid=\"" + cleanRef + "\">");
                return RenderedPair.EMPTY;
            }
            try {
                Optional<String> resolved = source.getFragmentResolver().resolve(cleanRef);
                if (resolved.isEmpty()) {
                    addWarning("Unresolved <include refid=\"" + cleanRef + "\">");
                    String placeholder = "/* unresolved include: " + cleanRef + " */";
                    return new RenderedPair(placeholder, placeholder);
                }
                Map<String, String> props = SqlVariableExtractor.readIncludeProperties(node);
                String expandedXml = SqlVariableExtractor.applyIncludeProperties(resolved.get(), props);
                MybatisXmlScanner.ScanResult incScan = scanner.scanSqlFragment(expandedXml);
                if (!incScan.isValid()) {
                    addWarning("Malformed <sql id=\"" + cleanRef + "\">: " + incScan.getError());
                    return RenderedPair.EMPTY;
                }
                expandedIncludeCount++;
                return renderNodes(incScan.getNodes(), localScope);
            } finally {
                activeIncludes.remove(cleanRef);
            }
        }

        private RenderedPair renderIf(@NotNull MybatisXmlNode node,
                                      @NotNull String openTag,
                                      @NotNull Map<String, Object> localScope) {
            String test = SqlVariableExtractor.readXmlAttribute(openTag, "test");
            if (test == null || test.isBlank()) {
                return renderNodes(node.getChildren(), localScope);
            }
            try {
                if (OgnlExpressionEvaluator.evaluateBoolean(test, localScope)) {
                    return renderNodes(node.getChildren(), localScope);
                }
            } catch (RuntimeException ex) {
                addWarning("<if test=\"" + test + "\"> evaluation failed: " + ex.getMessage());
            }
            return RenderedPair.EMPTY;
        }

        private RenderedPair renderChoose(@NotNull MybatisXmlNode node, @NotNull Map<String, Object> localScope) {
            MybatisXmlNode otherwiseNode = null;
            for (MybatisXmlNode child : node.getChildren()) {
                if (child.getKind() != MybatisXmlNode.Kind.DYNAMIC_ELEMENT) {
                    continue;
                }
                String childTag = child.getTagName() == null ? "" : child.getTagName().toLowerCase(Locale.ROOT);
                if ("when".equals(childTag)) {
                    String test = SqlVariableExtractor.readXmlAttribute(child.getOpenTag(), "test");
                    try {
                        if (test == null || test.isBlank() || OgnlExpressionEvaluator.evaluateBoolean(test, localScope)) {
                            return renderNodes(child.getChildren(), localScope);
                        }
                    } catch (RuntimeException ex) {
                        addWarning("<when test=\"" + test + "\"> evaluation failed: " + ex.getMessage());
                    }
                } else if ("otherwise".equals(childTag)) {
                    otherwiseNode = child;
                }
            }
            return otherwiseNode != null ? renderNodes(otherwiseNode.getChildren(), localScope) : RenderedPair.EMPTY;
        }

        private RenderedPair renderTrim(@NotNull MybatisXmlNode node,
                                        @Nullable String prefix,
                                        @Nullable String suffix,
                                        @Nullable String[] prefixOverrides,
                                        @Nullable String[] suffixOverrides,
                                        @NotNull Map<String, Object> localScope) {
            RenderedPair body = renderNodes(node.getChildren(), localScope);
            String execTrimmed = applyTrim(body.executable, prefix, suffix, prefixOverrides, suffixOverrides);
            String paramTrimmed = applyTrim(body.parameterized, prefix, suffix, prefixOverrides, suffixOverrides);
            return new RenderedPair(execTrimmed, paramTrimmed);
        }

        private RenderedPair renderForeach(@NotNull MybatisXmlNode node,
                                           @NotNull String openTag,
                                           @NotNull Map<String, Object> localScope) {
            String collectionExpr = SqlVariableExtractor.readXmlAttribute(openTag, "collection");
            String itemName = SqlVariableExtractor.readXmlAttribute(openTag, "item");
            String indexName = SqlVariableExtractor.readXmlAttribute(openTag, "index");
            String open = SqlVariableExtractor.readXmlAttribute(openTag, "open");
            String close = SqlVariableExtractor.readXmlAttribute(openTag, "close");
            String separator = SqlVariableExtractor.readXmlAttribute(openTag, "separator");

            if (collectionExpr == null || collectionExpr.isBlank()) {
                return RenderedPair.EMPTY;
            }
            Object collectionObj = OgnlExpressionEvaluator.resolvePath(collectionExpr.trim(), localScope);
            if (collectionObj == null) {
                return RenderedPair.EMPTY;
            }

            List<Map.Entry<Object, Object>> entries = toIterableEntries(collectionObj);
            if (entries.isEmpty()) {
                return RenderedPair.EMPTY;
            }

            StringBuilder execOut = new StringBuilder();
            StringBuilder paramOut = new StringBuilder();
            if (open != null) {
                execOut.append(open);
                paramOut.append(open);
            }
            boolean first = true;
            for (Map.Entry<Object, Object> entry : entries) {
                Map<String, Object> iterScope = new LinkedHashMap<>(localScope);
                if (itemName != null && !itemName.isBlank()) {
                    iterScope.put(itemName.trim(), entry.getValue());
                }
                if (indexName != null && !indexName.isBlank()) {
                    iterScope.put(indexName.trim(), entry.getKey());
                }
                RenderedPair itemPair = renderNodes(node.getChildren(), iterScope);
                String execChunk = itemPair.executable.trim();
                String paramChunk = itemPair.parameterized.trim();
                if (execChunk.isEmpty() && paramChunk.isEmpty()) {
                    continue;
                }
                if (!first && separator != null) {
                    if (!separator.isEmpty() && Character.isLetterOrDigit(separator.charAt(0))) {
                        execOut.append(' ').append(separator).append(' ');
                        paramOut.append(' ').append(separator).append(' ');
                    } else {
                        execOut.append(separator).append(' ');
                        paramOut.append(separator).append(' ');
                    }
                }
                execOut.append(execChunk);
                paramOut.append(paramChunk);
                first = false;
            }
            if (first) {
                return RenderedPair.EMPTY;
            }
            if (close != null) {
                execOut.append(close);
                paramOut.append(close);
            }
            return new RenderedPair(execOut.toString(), paramOut.toString());
        }

        private RenderedPair substitutePlaceholders(@NotNull String text, @NotNull Map<String, Object> localScope) {
            if (text.indexOf('{') < 0) {
                return new RenderedPair(text, text);
            }
            Matcher matcher = PLACEHOLDER_PATTERN.matcher(text);
            if (!matcher.find()) {
                return new RenderedPair(text, text);
            }
            StringBuilder execOut = new StringBuilder(text.length());
            StringBuilder paramOut = new StringBuilder(text.length());
            int lastEnd = 0;
            do {
                String literalPrefix = text.substring(lastEnd, matcher.start());
                execOut.append(literalPrefix);
                paramOut.append(literalPrefix);

                boolean isRaw = "$".equals(matcher.group(1));
                SqlVariableExtractor.ParsedPlaceholder parsed =
                    SqlVariableExtractor.parsePlaceholderBody(matcher.group(2), isRaw);
                if (parsed == null) {
                    execOut.append(matcher.group(0));
                    paramOut.append(matcher.group(0));
                } else {
                    String path = parsed.path().replaceAll("\\s+", "");
                    SqlVariableValue directUserVal = values.get(path);
                    Object resolvedObj = resolvePlaceholderValue(path, directUserVal, localScope);
                    SqlVariableType effectiveType = resolveEffectiveType(path, parsed, directUserVal, resolvedObj);

                    substitutedCount++;
                    if (isRaw) {
                        String rawReplacement = resolvedObj == null ? "" : String.valueOf(resolvedObj);
                        execOut.append(rawReplacement);
                        paramOut.append(rawReplacement);
                    } else {
                        String sqlLiteral = formatSqlLiteral(resolvedObj, effectiveType);
                        execOut.append(sqlLiteral);
                        paramOut.append('?');
                        boundParameters.add(new BoundParameter(
                            path,
                            effectiveType,
                            resolvedObj == null ? null : String.valueOf(resolvedObj),
                            resolvedObj == null
                        ));
                    }
                }
                lastEnd = matcher.end();
            } while (matcher.find());

            String tail = text.substring(lastEnd);
            execOut.append(tail);
            paramOut.append(tail);
            return new RenderedPair(execOut.toString(), paramOut.toString());
        }

        private @Nullable Object resolvePlaceholderValue(@NotNull String path,
                                                         @Nullable SqlVariableValue directUserVal,
                                                         @NotNull Map<String, Object> localScope) {
            if (localScope.containsKey(path)) {
                return localScope.get(path);
            }
            Object evaluated = OgnlExpressionEvaluator.resolvePath(path, localScope);
            if (evaluated != null) {
                return evaluated;
            }
            if (directUserVal != null) {
                SqlVariableSpec spec = specByName.get(path);
                return toRuntimeValue(directUserVal, spec != null ? spec.getCollectionElementType() : null);
            }
            return null;
        }

        private @NotNull SqlVariableType resolveEffectiveType(@NotNull String path,
                                                              @NotNull SqlVariableExtractor.ParsedPlaceholder parsed,
                                                              @Nullable SqlVariableValue directUserVal,
                                                              @Nullable Object resolvedObj) {
            if (parsed.isRaw()) {
                return SqlVariableType.RAW;
            }
            if (directUserVal != null) {
                return directUserVal.getType();
            }
            if (parsed.jdbcType() != null) {
                SqlVariableType fromJdbc = SqlVariableType.fromJdbcType(parsed.jdbcType());
                if (fromJdbc != null) {
                    return fromJdbc;
                }
            }
            if (parsed.javaType() != null) {
                SqlVariableType fromJava = SqlVariableType.fromJavaTypeName(parsed.javaType());
                if (fromJava != null) {
                    return fromJava;
                }
            }
            if (resolvedObj instanceof Number) {
                return SqlVariableType.NUMBER;
            }
            if (resolvedObj instanceof Boolean) {
                return SqlVariableType.BOOLEAN;
            }
            SqlVariableSpec spec = specByName.get(path);
            return spec != null ? spec.getType() : SqlVariableType.STRING;
        }

        private void addWarning(@NotNull String message) {
            if (!warnings.contains(message)) {
                warnings.add(message);
            }
        }
    }

    static @NotNull String formatSqlLiteral(@Nullable Object value, @NotNull SqlVariableType type) {
        if (value == null) {
            return "NULL";
        }
        return switch (type) {
            case NUMBER -> {
                if (value instanceof BigDecimal bd) {
                    yield bd.toPlainString();
                }
                if (value instanceof Number) {
                    yield value.toString();
                }
                String s = value.toString().trim();
                yield s.isEmpty() ? "NULL" : s;
            }
            case BOOLEAN -> {
                if (value instanceof Boolean b) {
                    yield b ? "true" : "false";
                }
                String s = value.toString().trim();
                yield ("true".equalsIgnoreCase(s) || "1".equals(s)) ? "true" : "false";
            }
            case RAW -> value.toString();
            case COLLECTION -> {
                if (value instanceof Collection<?> col) {
                    StringBuilder sb = new StringBuilder();
                    int i = 0;
                    for (Object elem : col) {
                        if (i++ > 0) {
                            sb.append(", ");
                        }
                        if (elem == null) {
                            sb.append("NULL");
                        } else if (elem instanceof Number || elem instanceof Boolean) {
                            sb.append(elem);
                        } else {
                            sb.append(quoteSqlString(String.valueOf(elem)));
                        }
                    }
                    yield sb.toString();
                }
                yield quoteSqlString(String.valueOf(value));
            }
            case STRING, DATE, DATETIME -> quoteSqlString(String.valueOf(value));
        };
    }

    private static @NotNull String quoteSqlString(@NotNull String raw) {
        return "'" + raw.replace("'", "''") + "'";
    }

    private static @NotNull String applyTrim(@NotNull String body,
                                             @Nullable String prefix,
                                             @Nullable String suffix,
                                             @Nullable String[] prefixOverrides,
                                             @Nullable String[] suffixOverrides) {
        String trimmed = body.trim();
        if (trimmed.isEmpty()) {
            return "";
        }
        if (prefixOverrides != null) {
            trimmed = stripLeadingOverride(trimmed, prefixOverrides).trim();
        }
        if (suffixOverrides != null) {
            trimmed = stripTrailingOverride(trimmed, suffixOverrides).trim();
        }
        if (trimmed.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        if (prefix != null && !prefix.isEmpty()) {
            sb.append(prefix);
            if (!Character.isWhitespace(prefix.charAt(prefix.length() - 1)) && !trimmed.startsWith("(") && !prefix.endsWith("(")) {
                sb.append(' ');
            }
        }
        sb.append(trimmed);
        if (suffix != null && !suffix.isEmpty()) {
            if (!Character.isWhitespace(suffix.charAt(0)) && !suffix.startsWith(")")) {
                sb.append(' ');
            }
            sb.append(suffix);
        }
        return sb.toString();
    }

    private static @NotNull String stripLeadingOverride(@NotNull String text, @NotNull String[] overrides) {
        String upper = text.toUpperCase(Locale.ROOT);
        for (String rawOverride : overrides) {
            String token = rawOverride.trim();
            if (token.isEmpty()) {
                continue;
            }
            String tokenUpper = token.toUpperCase(Locale.ROOT);
            if (!upper.startsWith(tokenUpper)) {
                continue;
            }
            int end = tokenUpper.length();
            boolean endsWithWord = Character.isLetterOrDigit(tokenUpper.charAt(tokenUpper.length() - 1));
            if (endsWithWord && end < text.length() && isWordChar(text.charAt(end))) {
                continue;
            }
            return text.substring(end);
        }
        return text;
    }

    private static @NotNull String stripTrailingOverride(@NotNull String text, @NotNull String[] overrides) {
        String upper = text.toUpperCase(Locale.ROOT);
        for (String rawOverride : overrides) {
            String token = rawOverride.trim();
            if (token.isEmpty()) {
                continue;
            }
            String tokenUpper = token.toUpperCase(Locale.ROOT);
            if (!upper.endsWith(tokenUpper)) {
                continue;
            }
            int start = text.length() - tokenUpper.length();
            boolean startsWithWord = Character.isLetterOrDigit(tokenUpper.charAt(0));
            if (startsWithWord && start > 0 && isWordChar(text.charAt(start - 1))) {
                continue;
            }
            return text.substring(0, start);
        }
        return text;
    }

    private static boolean isWordChar(char c) {
        return Character.isLetterOrDigit(c) || c == '_';
    }

    private static List<Map.Entry<Object, Object>> toIterableEntries(@NotNull Object collectionObj) {
        List<Map.Entry<Object, Object>> entries = new ArrayList<>();
        if (collectionObj instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                entries.add(new SimpleEntry(entry.getKey(), entry.getValue()));
            }
        } else if (collectionObj instanceof Iterable<?> iterable) {
            int idx = 0;
            for (Object elem : iterable) {
                entries.add(new SimpleEntry(idx++, elem));
            }
        } else {
            entries.add(new SimpleEntry(0, collectionObj));
        }
        return entries;
    }

    /**
     * Allows {@code null} values unlike {@link Map#entry(Object, Object)}.
     */
    private static final class SimpleEntry implements Map.Entry<Object, Object> {
        private final Object key;
        private Object value;

        SimpleEntry(Object key, Object value) {
            this.key = key;
            this.value = value;
        }

        @Override
        public Object getKey() {
            return key;
        }

        @Override
        public Object getValue() {
            return value;
        }

        @Override
        public Object setValue(Object value) {
            Object old = this.value;
            this.value = value;
            return old;
        }
    }

    private static void ensureSpace(@NotNull StringBuilder sb) {
        if (sb.length() > 0 && !Character.isWhitespace(sb.charAt(sb.length() - 1))) {
            sb.append(' ');
        }
    }

    private static void appendSegment(@NotNull StringBuilder sb, @NotNull String segment) {
        if (segment.isEmpty()) {
            return;
        }
        if (sb.length() > 0) {
            char prev = sb.charAt(sb.length() - 1);
            char next = segment.charAt(0);
            if (!Character.isWhitespace(prev) && !Character.isWhitespace(next)
                && isWordChar(prev) && isWordChar(next)) {
                sb.append(' ');
            }
        }
        sb.append(segment);
    }

    private static @NotNull String cleanupSqlWhitespace(@NotNull String raw) {
        String normalized = raw.replace("\r\n", "\n").replace('\r', '\n');
        String[] lines = normalized.split("\n", -1);
        List<String> nonBlankLines = new ArrayList<>(lines.length);
        for (String line : lines) {
            String trimmedRight = stripTrailingSpaces(line);
            if (!trimmedRight.isBlank()) {
                nonBlankLines.add(trimmedRight);
            }
        }
        if (nonBlankLines.isEmpty()) {
            return "";
        }
        int minIndent = Integer.MAX_VALUE;
        for (String line : nonBlankLines) {
            int indent = 0;
            while (indent < line.length() && (line.charAt(indent) == ' ' || line.charAt(indent) == '\t')) {
                indent++;
            }
            if (indent < minIndent) {
                minIndent = indent;
            }
        }
        if (minIndent == Integer.MAX_VALUE) {
            minIndent = 0;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < nonBlankLines.size(); i++) {
            if (i > 0) {
                sb.append('\n');
            }
            String line = nonBlankLines.get(i);
            sb.append(minIndent < line.length() ? line.substring(minIndent) : line.trim());
        }
        return sb.toString().trim();
    }

    private static String stripTrailingSpaces(@NotNull String line) {
        int end = line.length();
        while (end > 0 && (line.charAt(end - 1) == ' ' || line.charAt(end - 1) == '\t')) {
            end--;
        }
        return line.substring(0, end);
    }
}
