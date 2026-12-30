package com.baomidou.plugin.idea.mybatisx.sqlconvert.engine;

import com.baomidou.plugin.idea.mybatisx.format.mybatis.MybatisXmlNode;
import com.baomidou.plugin.idea.mybatisx.format.mybatis.MybatisXmlScanner;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlStatementSource;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableSpec;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableType;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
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
 * Extracts ordered user-input variable specifications from a MyBatis XML statement,
 * combining XML placeholders ({@code #{...}} / {@code ${...}}), dynamic tags
 * ({@code <if>}, {@code <when>}, {@code <foreach>}, {@code <bind>}, {@code <include>}),
 * {@code jdbcType}/{@code javaType} hints, OGNL type hints, and resolved Java/Kotlin method types.
 */
public final class SqlVariableExtractor {

    static final Pattern XML_ATTR_PATTERN =
        Pattern.compile("([a-zA-Z_][\\w:-]*)\\s*=\\s*(\"([^\"]*)\"|'([^']*)')");

    static final Pattern PROPERTY_TAG_PATTERN =
        Pattern.compile("<property\\b([^>]*)/?>", Pattern.CASE_INSENSITIVE);

    private static final Pattern PLACEHOLDER_PATTERN =
        Pattern.compile("([#$])\\{([^}]+)}");

    private static final Pattern OGNL_PATH_PATTERN =
        Pattern.compile("(?<![@\\w.])([a-zA-Z_$][\\w$]*(?:\\.[a-zA-Z_$][\\w$]*)*)");

    private static final Set<String> OGNL_KEYWORDS = Set.of(
        "null", "true", "false", "and", "or", "not", "in", "eq", "neq",
        "lt", "lte", "gt", "gte", "mod", "instanceof", "new", "__str__"
    );

    private static final Set<String> OGNL_SPECIAL_PROPERTIES = Set.of(
        "size", "length", "isEmpty", "empty", "keys", "values", "entrySet"
    );

    private static final Set<String> PAGINATION_END_KEYWORDS = Set.of(
        "SELECT", "FROM", "WHERE", "AND", "OR", "NOT", "IN", "IS", "AS", "ON", "BY",
        "ORDER", "GROUP", "HAVING", "UNION", "EXCEPT", "INTERSECT", "FOR", "INTO", "LOCK",
        "LIMIT", "OFFSET", "FETCH", "FIRST", "NEXT", "ROW", "ROWS", "ONLY", "WITH", "TIES",
        "SET", "VALUES", "JOIN", "LEFT", "RIGHT", "INNER", "OUTER", "CROSS",
        "END", "ELSE", "THEN", "WHEN", "CASE", "LIKE", "BETWEEN", "EXISTS", "RETURNING", "OPTION"
    );

    private SqlVariableExtractor() {
    }

    public static @NotNull List<SqlVariableSpec> extract(@NotNull SqlStatementSource source) {
        MybatisXmlScanner scanner = new MybatisXmlScanner();
        MybatisXmlScanner.ScanResult scan = scanner.scanSqlFragment(source.getRawXmlBody());
        if (!scan.isValid()) {
            return List.of();
        }
        Collector collector = new Collector(source);
        collector.extract(scan.getNodes());
        return collector.buildSpecs();
    }

    /**
     * Builds initial {@link SqlVariableValue} entries for a dialog session, restoring any saved
     * values from {@code previousValues} where available and choosing clean defaults otherwise.
     */
    public static @NotNull Map<String, SqlVariableValue> buildInitialValues(
        @NotNull List<SqlVariableSpec> specs,
        @Nullable Map<String, SqlVariableValue> previousValues
    ) {
        return buildInitialValues(specs, previousValues, SqlVariableSpec.DEFAULT_LIMIT_SAMPLE_VALUE);
    }

    /**
     * Builds initial {@link SqlVariableValue} entries for a dialog session, restoring any saved
     * values from {@code previousValues} where available and using {@code defaultMaxRows} as the
     * default sample value for SQL pagination {@code LIMIT}/{@code FETCH} count variables.
     */
    public static @NotNull Map<String, SqlVariableValue> buildInitialValues(
        @NotNull List<SqlVariableSpec> specs,
        @Nullable Map<String, SqlVariableValue> previousValues,
        int defaultMaxRows
    ) {
        return buildInitialValues(specs, previousValues, defaultMaxRows, null);
    }

    public static @NotNull Map<String, SqlVariableValue> buildInitialValues(
        @NotNull List<SqlVariableSpec> specs,
        @Nullable Map<String, SqlVariableValue> previousValues,
        int defaultMaxRows,
        @Nullable Map<String, String> callerDefaults
    ) {
        Map<String, SqlVariableValue> result = new LinkedHashMap<>();
        boolean manyVariables = specs.size() > 5;
        boolean hasAnyRequired = specs.stream().anyMatch(SqlVariableSpec::isRequired);
        int autoEnabledOptionalCount = 0;

        for (SqlVariableSpec spec : specs) {
            if (previousValues != null && previousValues.containsKey(spec.getName())) {
                result.put(spec.getName(), previousValues.get(spec.getName()).copy());
                continue;
            }
            String callerVal = resolveCallerDefaultForSpec(spec.getName(), callerDefaults);
            if (callerVal != null) {
                result.put(spec.getName(), new SqlVariableValue(true, spec.getType(), callerVal));
                continue;
            }
            boolean enabled;
            if (!manyVariables) {
                enabled = true;
            } else if (spec.isRequired()) {
                enabled = true;
            } else if (!hasAnyRequired && autoEnabledOptionalCount < 3) {
                enabled = true;
                autoEnabledOptionalCount++;
            } else {
                enabled = false;
            }
            result.put(spec.getName(), new SqlVariableValue(enabled, spec.getType(), spec.buildDefaultSampleValue(defaultMaxRows)));
        }
        return result;
    }

    private static @Nullable String resolveCallerDefaultForSpec(@NotNull String specName,
                                                                @Nullable Map<String, String> callerDefaults) {
        if (callerDefaults == null || callerDefaults.isEmpty()) {
            return null;
        }
        if (callerDefaults.containsKey(specName)) {
            return callerDefaults.get(specName);
        }
        return null;
    }

    /**
     * Applies a JSON object string (e.g. {@code {"id": 10, "user": {"name": "Tom"}, "ids": [1,2]}})
     * onto {@code targetValues}. Returns the number of matched variables updated.
     */
    public static int applyJsonObject(@NotNull String jsonText,
                                      @NotNull List<SqlVariableSpec> specs,
                                      @NotNull Map<String, SqlVariableValue> targetValues) {
        Object parsed = MiniJsonParser.parse(jsonText);
        if (!(parsed instanceof Map<?, ?> rootMap)) {
            throw new MiniJsonParser.JsonParseException("Expected a JSON object { ... }");
        }
        Map<String, Object> flat = new LinkedHashMap<>();
        flattenJsonMap("", rootMap, flat);

        int updated = 0;
        for (SqlVariableSpec spec : specs) {
            String key = spec.getName();
            boolean hasKey = flat.containsKey(key);
            Object val = flat.get(key);
            if (!hasKey) {
                // Also support matching leaf segment when user provides flat JSON for single-param POJO (e.g. "name" -> "user.name")
                int dot = key.lastIndexOf('.');
                if (dot >= 0 && dot + 1 < key.length()) {
                    String leaf = key.substring(dot + 1);
                    if (flat.containsKey(leaf)) {
                        hasKey = true;
                        val = flat.get(leaf);
                    }
                }
            }
            if (!hasKey) {
                continue;
            }
            SqlVariableValue current = targetValues.computeIfAbsent(
                key, k -> new SqlVariableValue(true, spec.getType(), "")
            );
            if (val == null) {
                current.setEnabled(false);
            } else {
                current.setEnabled(true);
                if (val instanceof List<?> || val instanceof Map<?, ?>) {
                    current.setType(SqlVariableType.COLLECTION);
                    current.setRawText(MiniJsonParser.toJson(val));
                } else {
                    if (val instanceof Boolean && current.getType() != SqlVariableType.RAW) {
                        current.setType(SqlVariableType.BOOLEAN);
                    } else if (val instanceof Number && current.getType() != SqlVariableType.RAW
                        && current.getType() != SqlVariableType.STRING) {
                        current.setType(SqlVariableType.NUMBER);
                    }
                    current.setRawText(String.valueOf(val));
                }
            }
            updated++;
        }
        return updated;
    }

    private static void flattenJsonMap(@NotNull String prefix,
                                       @NotNull Map<?, ?> map,
                                       @NotNull Map<String, Object> out) {
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            String key = String.valueOf(entry.getKey());
            String fullKey = prefix.isEmpty() ? key : prefix + "." + key;
            Object val = entry.getValue();
            out.put(fullKey, val);
            if (val instanceof Map<?, ?> nested) {
                flattenJsonMap(fullKey, nested, out);
            }
        }
    }

    static @Nullable String readXmlAttribute(@NotNull String openTag, @NotNull String attrName) {
        Matcher m = XML_ATTR_PATTERN.matcher(openTag);
        while (m.find()) {
            if (attrName.equalsIgnoreCase(m.group(1))) {
                String dq = m.group(3);
                return dq != null ? dq : m.group(4);
            }
        }
        return null;
    }

    static @NotNull Map<String, String> readIncludeProperties(@NotNull MybatisXmlNode includeNode) {
        Map<String, String> props = new LinkedHashMap<>();
        if (includeNode.isSelfClosing() || includeNode.getChildren().isEmpty()) {
            return props;
        }
        StringBuilder raw = new StringBuilder();
        for (MybatisXmlNode child : includeNode.getChildren()) {
            if (child.getRawText() != null) {
                raw.append(child.getRawText());
            }
        }
        Matcher m = PROPERTY_TAG_PATTERN.matcher(raw.toString());
        while (m.find()) {
            String attrs = m.group(1);
            String name = readXmlAttribute(attrs, "name");
            String value = readXmlAttribute(attrs, "value");
            if (name != null && !name.isBlank() && value != null) {
                props.put(name.trim(), value);
            }
        }
        return props;
    }

    static @NotNull String applyIncludeProperties(@NotNull String fragment, @NotNull Map<String, String> props) {
        if (props.isEmpty() || fragment.isEmpty()) {
            return fragment;
        }
        String result = fragment;
        for (Map.Entry<String, String> entry : props.entrySet()) {
            result = result.replace("${" + entry.getKey() + "}", entry.getValue());
        }
        return result;
    }

    record ParsedPlaceholder(@NotNull String path,
                             @Nullable String jdbcType,
                             @Nullable String javaType,
                             boolean isRaw) {
    }

    static @Nullable ParsedPlaceholder parsePlaceholderBody(@NotNull String body, boolean isRaw) {
        String trimmed = body.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        String[] segments = trimmed.split(",");
        String path = segments[0].trim();
        if (path.isEmpty()) {
            return null;
        }
        String jdbcType = null;
        String javaType = null;
        for (int i = 1; i < segments.length; i++) {
            String seg = segments[i].trim();
            int eq = seg.indexOf('=');
            if (eq > 0 && eq + 1 < seg.length()) {
                String k = seg.substring(0, eq).trim();
                String v = seg.substring(eq + 1).trim();
                if ("jdbcType".equalsIgnoreCase(k)) {
                    jdbcType = v;
                } else if ("javaType".equalsIgnoreCase(k)) {
                    javaType = v;
                }
            }
        }
        return new ParsedPlaceholder(path, jdbcType, javaType, isRaw);
    }

    private static final class ScopeFrame {
        final @Nullable ScopeFrame parent;
        final @Nullable String foreachCollection;
        final @Nullable String foreachItem;
        final @Nullable String foreachIndex;
        final Set<String> boundNames = new HashSet<>();

        ScopeFrame(@Nullable ScopeFrame parent,
                   @Nullable String foreachCollection,
                   @Nullable String foreachItem,
                   @Nullable String foreachIndex) {
            this.parent = parent;
            this.foreachCollection = foreachCollection;
            this.foreachItem = foreachItem;
            this.foreachIndex = foreachIndex;
        }

        boolean isBoundLocal(@NotNull String rootIdent) {
            for (ScopeFrame f = this; f != null; f = f.parent) {
                if (f.boundNames.contains(rootIdent)) {
                    return true;
                }
            }
            return false;
        }

        @Nullable ScopeFrame findForeachItemOwner(@NotNull String rootIdent) {
            for (ScopeFrame f = this; f != null; f = f.parent) {
                if (rootIdent.equals(f.foreachItem)) {
                    return f;
                }
            }
            return null;
        }

        boolean isForeachIndex(@NotNull String rootIdent) {
            for (ScopeFrame f = this; f != null; f = f.parent) {
                if (rootIdent.equals(f.foreachIndex)) {
                    return true;
                }
            }
            return false;
        }
    }

    private static final class MutableSpec {
        final String name;
        boolean required;
        boolean rawPlaceholder;
        boolean usedInDirectPlaceholderOrForeach;
        @Nullable SqlVariableType jdbcInferredType;
        @Nullable SqlVariableType javaInferredType;
        @Nullable SqlVariableType ognlInferredType;
        @Nullable SqlVariableType sqlContextInferredType;
        @Nullable SqlVariableType explicitCollectionType;
        @Nullable SqlVariableType collectionElementType;
        final Map<String, SqlVariableType> collectionItemFields = new LinkedHashMap<>();
        @Nullable String jdbcTypeHint;
        @Nullable String javaTypeHint;
        SqlVariableSpec.PaginationRole paginationRole = SqlVariableSpec.PaginationRole.NONE;

        MutableSpec(String name) {
            this.name = name;
        }

        SqlVariableType resolveFinalType() {
            if (explicitCollectionType != null) {
                return SqlVariableType.COLLECTION;
            }
            if (rawPlaceholder && jdbcInferredType == null && javaInferredType == null) {
                return SqlVariableType.RAW;
            }
            if (jdbcInferredType != null) {
                return jdbcInferredType;
            }
            if (javaInferredType != null) {
                return javaInferredType;
            }
            if (sqlContextInferredType != null) {
                return sqlContextInferredType;
            }
            if (ognlInferredType != null) {
                return ognlInferredType;
            }
            return SqlVariableType.STRING;
        }
    }

    private static final class Collector {
        private final SqlStatementSource source;
        private final MybatisXmlScanner scanner = new MybatisXmlScanner();
        private final Map<String, MutableSpec> specs = new LinkedHashMap<>();

        Collector(SqlStatementSource source) {
            this.source = source;
        }

        void extract(@NotNull List<MybatisXmlNode> nodes) {
            PaginationClauseTracker tracker = new PaginationClauseTracker(this);
            walk(nodes, false, new ScopeFrame(null, null, null, null), new HashSet<>(), tracker);
            tracker.finish();
        }

        void walk(@NotNull List<MybatisXmlNode> nodes,
                  boolean insideConditional,
                  @NotNull ScopeFrame scope,
                  @NotNull Set<String> activeIncludes,
                  @NotNull PaginationClauseTracker paginationTracker) {
            for (MybatisXmlNode node : nodes) {
                switch (node.getKind()) {
                    case TEXT, RAW_OUTSIDE -> {
                        scanPlaceholders(node.getRawText(), insideConditional, scope);
                        paginationTracker.scan(node.getRawText(), scope);
                    }
                    case CDATA_SECTION -> {
                        String raw = node.getRawText();
                        int start = raw.startsWith("<![CDATA[") ? 9 : 0;
                        int end = raw.endsWith("]]>") ? raw.length() - 3 : raw.length();
                        if (end > start) {
                            String cdataBody = raw.substring(start, end);
                            scanPlaceholders(cdataBody, insideConditional, scope);
                            paginationTracker.scan(cdataBody, scope);
                        }
                    }
                    case XML_COMMENT -> {
                        // Comments do not declare runtime variables
                    }
                    case DYNAMIC_ELEMENT, STATEMENT_ELEMENT ->
                        handleElement(node, insideConditional, scope, activeIncludes, paginationTracker);
                }
            }
        }

        private void handleElement(@NotNull MybatisXmlNode node,
                                   boolean insideConditional,
                                   @NotNull ScopeFrame scope,
                                   @NotNull Set<String> activeIncludes,
                                   @NotNull PaginationClauseTracker paginationTracker) {
            String tag = node.getTagName() == null ? "" : node.getTagName().toLowerCase(Locale.ROOT);
            String openTag = node.getOpenTag();
            switch (tag) {
                case "include" -> {
                    String refid = readXmlAttribute(openTag, "refid");
                    if (refid != null && !refid.isBlank()) {
                        String cleanRef = refid.trim();
                        if (activeIncludes.add(cleanRef)) {
                            try {
                                Optional<String> resolved = source.getFragmentResolver().resolve(cleanRef);
                                if (resolved.isPresent()) {
                                    Map<String, String> props = readIncludeProperties(node);
                                    String expanded = applyIncludeProperties(resolved.get(), props);
                                    MybatisXmlScanner.ScanResult incScan = scanner.scanSqlFragment(expanded);
                                    if (incScan.isValid()) {
                                        walk(incScan.getNodes(), insideConditional, scope, activeIncludes, paginationTracker);
                                    }
                                }
                            } finally {
                                activeIncludes.remove(cleanRef);
                            }
                        }
                    }
                }
                case "choose" -> {
                    PaginationClauseTracker base = paginationTracker.copy();
                    for (MybatisXmlNode child : node.getChildren()) {
                        String childTag = child.getTagName() == null ? "" : child.getTagName().toLowerCase(Locale.ROOT);
                        if ("when".equals(childTag) || "otherwise".equals(childTag)) {
                            PaginationClauseTracker branch = base.copy();
                            handleElement(child, true, scope, activeIncludes, branch);
                            branch.finish();
                        }
                    }
                    paginationTracker.resetToNone();
                }
                case "if", "when" -> {
                    String test = readXmlAttribute(openTag, "test");
                    if (test != null && !test.isBlank()) {
                        scanOgnlExpression(test, scope);
                    }
                    walk(node.getChildren(), true, scope, activeIncludes, paginationTracker);
                }
                case "otherwise" -> walk(node.getChildren(), true, scope, activeIncludes, paginationTracker);
                case "bind" -> {
                    String name = readXmlAttribute(openTag, "name");
                    String value = readXmlAttribute(openTag, "value");
                    if (value != null && !value.isBlank()) {
                        scanOgnlExpression(value, scope);
                    }
                    if (name != null && !name.isBlank()) {
                        scope.boundNames.add(name.trim());
                    }
                }
                case "foreach" -> {
                    String collection = readXmlAttribute(openTag, "collection");
                    String item = readXmlAttribute(openTag, "item");
                    String index = readXmlAttribute(openTag, "index");
                    String cleanCollection = collection == null ? null : collection.trim();
                    if (cleanCollection != null && !cleanCollection.isEmpty()) {
                        String root = rootSegment(cleanCollection);
                        if (!scope.isBoundLocal(root) && scope.findForeachItemOwner(root) == null && !scope.isForeachIndex(root)) {
                            MutableSpec colSpec = getOrCreate(cleanCollection);
                            colSpec.explicitCollectionType = SqlVariableType.COLLECTION;
                            colSpec.usedInDirectPlaceholderOrForeach = true;
                            if (!insideConditional) {
                                colSpec.required = true;
                            }
                            SqlVariableType elemHint = source.getCollectionElementHints().get(cleanCollection);
                            if (elemHint != null && colSpec.collectionElementType == null) {
                                colSpec.collectionElementType = elemHint;
                            }
                        }
                    }
                    ScopeFrame childScope = new ScopeFrame(
                        scope,
                        cleanCollection,
                        item == null || item.isBlank() ? null : item.trim(),
                        index == null || index.isBlank() ? null : index.trim()
                    );
                    walk(node.getChildren(), insideConditional, childScope, activeIncludes, paginationTracker);
                }
                case "selectkey" -> {
                    // Skip <selectKey> when extracting main statement variables
                }
                default -> walk(node.getChildren(), insideConditional, scope, activeIncludes, paginationTracker);
            }
        }

        private void scanPlaceholders(@Nullable String text, boolean insideConditional, @NotNull ScopeFrame scope) {
            if (text == null || text.isEmpty()) {
                return;
            }
            Matcher matcher = PLACEHOLDER_PATTERN.matcher(text);
            while (matcher.find()) {
                boolean isRaw = "$".equals(matcher.group(1));
                ParsedPlaceholder parsed = parsePlaceholderBody(matcher.group(2), isRaw);
                if (parsed == null) {
                    continue;
                }
                String path = normalizeIndexPath(parsed.path());
                String root = rootSegment(path);
                if (scope.isBoundLocal(root) || scope.isForeachIndex(root)) {
                    continue;
                }
                ScopeFrame foreachOwner = scope.findForeachItemOwner(root);
                if (foreachOwner != null && foreachOwner.foreachCollection != null) {
                    recordForeachItemUsage(foreachOwner.foreachCollection, path, parsed);
                    continue;
                }

                MutableSpec spec = getOrCreate(path);
                spec.usedInDirectPlaceholderOrForeach = true;
                if (!insideConditional) {
                    spec.required = true;
                }
                if (isRaw) {
                    spec.rawPlaceholder = true;
                }
                if (parsed.jdbcType() != null && spec.jdbcTypeHint == null) {
                    spec.jdbcTypeHint = parsed.jdbcType();
                    SqlVariableType fromJdbc = SqlVariableType.fromJdbcType(parsed.jdbcType());
                    if (fromJdbc != null) {
                        spec.jdbcInferredType = fromJdbc;
                    }
                }
                if (parsed.javaType() != null && spec.javaInferredType == null) {
                    SqlVariableType fromJava = SqlVariableType.fromJavaTypeName(parsed.javaType());
                    if (fromJava != null) {
                        spec.javaInferredType = fromJava;
                        spec.javaTypeHint = parsed.javaType();
                    }
                }
            }
        }

        private void recordForeachItemUsage(@NotNull String collectionName,
                                            @NotNull String itemPath,
                                            @NotNull ParsedPlaceholder parsed) {
            MutableSpec colSpec = getOrCreate(collectionName);
            colSpec.explicitCollectionType = SqlVariableType.COLLECTION;
            SqlVariableType fieldType = null;
            if (parsed.jdbcType() != null) {
                fieldType = SqlVariableType.fromJdbcType(parsed.jdbcType());
            }
            if (fieldType == null && parsed.javaType() != null) {
                fieldType = SqlVariableType.fromJavaTypeName(parsed.javaType());
            }
            if (fieldType == null) {
                fieldType = source.getJavaTypeHints().get(itemPath);
            }

            int dot = itemPath.indexOf('.');
            if (dot > 0 && dot + 1 < itemPath.length()) {
                String propName = itemPath.substring(dot + 1);
                colSpec.collectionItemFields.putIfAbsent(
                    propName,
                    fieldType != null ? fieldType : SqlVariableType.STRING
                );
            } else if (fieldType != null && colSpec.collectionElementType == null) {
                colSpec.collectionElementType = fieldType;
            }
        }

        private void scanOgnlExpression(@NotNull String rawExpr, @NotNull ScopeFrame scope) {
            String expr = OgnlExpressionEvaluator.decodeXmlEntities(rawExpr);
            String stripped = maskStringLiteralsAndStaticCalls(expr);
            Matcher m = OGNL_PATH_PATTERN.matcher(stripped);
            while (m.find()) {
                String candidate = m.group(1);
                int matchEnd = m.end();
                // Trim trailing method call (e.g., "user.name.isEmpty" before "(" -> "user.name")
                boolean followedByCall = matchEnd < stripped.length() && stripped.charAt(matchEnd) == '(';
                String varPath = stripTrailingMethodOrSpecialProp(candidate, followedByCall);
                if (varPath == null || varPath.isEmpty()) {
                    continue;
                }
                String root = rootSegment(varPath);
                if (OGNL_KEYWORDS.contains(root.toLowerCase(Locale.ROOT))) {
                    continue;
                }
                if (scope.isBoundLocal(root) || scope.isForeachIndex(root) || scope.findForeachItemOwner(root) != null) {
                    continue;
                }
                MutableSpec spec = getOrCreate(varPath);
                SqlVariableType hint = inferOgnlTypeHint(stripped, candidate, matchEnd);
                if (hint != null && spec.ognlInferredType == null) {
                    spec.ognlInferredType = hint;
                }
            }
        }

        private @Nullable SqlVariableType inferOgnlTypeHint(@NotNull String strippedExpr,
                                                            @NotNull String candidate,
                                                            int matchEnd) {
            String lowerCandidate = candidate.toLowerCase(Locale.ROOT);
            if (lowerCandidate.endsWith(".size") || lowerCandidate.endsWith(".isempty") || lowerCandidate.endsWith(".empty")) {
                return SqlVariableType.COLLECTION;
            }
            if (lowerCandidate.endsWith(".length") || lowerCandidate.endsWith(".trim")
                || lowerCandidate.endsWith(".startswith") || lowerCandidate.endsWith(".endswith")
                || lowerCandidate.endsWith(".contains")) {
                return SqlVariableType.STRING;
            }
            String after = strippedExpr.substring(Math.min(matchEnd, strippedExpr.length())).trim();
            if (after.startsWith("==") || after.startsWith("!=") || after.startsWith("eq ") || after.startsWith("neq ")) {
                String rhs = after.replaceFirst("^(==|!=|eq\\s+|neq\\s+)\\s*", "");
                if (rhs.startsWith("true") || rhs.startsWith("false")) {
                    return SqlVariableType.BOOLEAN;
                }
                if (rhs.startsWith("__STR__")) {
                    return SqlVariableType.STRING;
                }
                if (!rhs.isEmpty() && (Character.isDigit(rhs.charAt(0)) || rhs.charAt(0) == '-')) {
                    return SqlVariableType.NUMBER;
                }
            }
            if (after.startsWith(">") || after.startsWith("<")
                || after.startsWith("-") || after.startsWith("*") || after.startsWith("/")) {
                return SqlVariableType.NUMBER;
            }
            return null;
        }

        private static @Nullable String stripTrailingMethodOrSpecialProp(@NotNull String path, boolean followedByParen) {
            String[] parts = path.split("\\.");
            int limit = parts.length;
            if (followedByParen) {
                limit--;
            }
            while (limit > 0 && OGNL_SPECIAL_PROPERTIES.contains(parts[limit - 1])) {
                limit--;
            }
            if (limit <= 0) {
                return null;
            }
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < limit; i++) {
                if (i > 0) {
                    sb.append('.');
                }
                sb.append(parts[i]);
            }
            return sb.toString();
        }

        private static @NotNull String maskStringLiteralsAndStaticCalls(@NotNull String expr) {
            StringBuilder sb = new StringBuilder(expr.length());
            int len = expr.length();
            int i = 0;
            while (i < len) {
                char c = expr.charAt(i);
                if (c == '\'' || c == '"') {
                    char q = c;
                    i++;
                    while (i < len) {
                        char ch = expr.charAt(i++);
                        if (ch == '\\' && i < len) {
                            i++;
                        } else if (ch == q) {
                            break;
                        }
                    }
                    sb.append("__STR__");
                    continue;
                }
                if (c == '@') {
                    int second = expr.indexOf('@', i + 1);
                    if (second > i) {
                        int memberEnd = second + 1;
                        while (memberEnd < len && (Character.isLetterOrDigit(expr.charAt(memberEnd)) || expr.charAt(memberEnd) == '_')) {
                            memberEnd++;
                        }
                        sb.append(" ");
                        i = memberEnd;
                        continue;
                    }
                }
                sb.append(c);
                i++;
            }
            return sb.toString();
        }

        private MutableSpec getOrCreate(@NotNull String name) {
            return specs.computeIfAbsent(name, key -> {
                MutableSpec ms = new MutableSpec(key);
                SqlVariableType javaHint = source.getJavaTypeHints().get(key);
                if (javaHint != null) {
                    ms.javaInferredType = javaHint;
                }
                String javaDisplay = source.getJavaTypeDisplayNames().get(key);
                if (javaDisplay != null) {
                    ms.javaTypeHint = javaDisplay;
                }
                return ms;
            });
        }

        private void markPaginationNumericHint(@NotNull String varPath) {
            MutableSpec spec = specs.get(varPath);
            if (spec != null && spec.sqlContextInferredType == null) {
                spec.sqlContextInferredType = SqlVariableType.NUMBER;
            }
        }

        private void markPaginationRole(@NotNull String varPath, @NotNull SqlVariableSpec.PaginationRole role) {
            MutableSpec spec = specs.get(varPath);
            if (spec == null) {
                return;
            }
            if (spec.sqlContextInferredType == null) {
                spec.sqlContextInferredType = SqlVariableType.NUMBER;
            }
            if (role != SqlVariableSpec.PaginationRole.NONE && spec.paginationRole == SqlVariableSpec.PaginationRole.NONE) {
                spec.paginationRole = role;
            }
        }

        private @NotNull List<SqlVariableSpec> buildSpecs() {
            // Suppress pure parent-container variables (e.g. "user" from `<if test="user != null">`)
            // when child paths like "user.name" exist and "user" is not directly used in #{user}/${user}/<foreach>.
            Set<String> parentPrefixes = new HashSet<>();
            for (String name : specs.keySet()) {
                int dot = name.indexOf('.');
                while (dot > 0) {
                    parentPrefixes.add(name.substring(0, dot));
                    dot = name.indexOf('.', dot + 1);
                }
            }

            List<SqlVariableSpec> result = new ArrayList<>();
            for (MutableSpec ms : specs.values()) {
                if (!ms.usedInDirectPlaceholderOrForeach && parentPrefixes.contains(ms.name)) {
                    continue;
                }
                result.add(new SqlVariableSpec(
                    ms.name,
                    ms.resolveFinalType(),
                    ms.required,
                    ms.rawPlaceholder,
                    ms.collectionElementType,
                    ms.collectionItemFields,
                    ms.jdbcTypeHint,
                    ms.javaTypeHint,
                    ms.paginationRole
                ));
            }
            return result;
        }

        private static String normalizeIndexPath(@NotNull String path) {
            // Keep bracket indices like ids[0] intact for direct lookup, just collapse inner whitespace
            return path.replaceAll("\\s+", "");
        }

        private static String rootSegment(@NotNull String path) {
            int dot = path.indexOf('.');
            int bracket = path.indexOf('[');
            int cut = -1;
            if (dot >= 0 && bracket >= 0) {
                cut = Math.min(dot, bracket);
            } else if (dot >= 0) {
                cut = dot;
            } else if (bracket >= 0) {
                cut = bracket;
            }
            return cut >= 0 ? path.substring(0, cut) : path;
        }
    }

    /**
     * Lightweight SQL pagination clause tracker that recognizes {@code LIMIT #{count}},
     * {@code LIMIT #{offset}, #{count}}, {@code LIMIT #{count} OFFSET #{offset}},
     * and {@code OFFSET #{offset} ROWS FETCH FIRST/NEXT #{count} ROWS ONLY} across
     * dynamic XML nodes while ignoring SQL comments, string literals, and column names.
     */
    private static final class PaginationClauseTracker {
        private enum State {
            NONE,
            EXPECT_LIMIT_FIRST,
            EXPECT_LIMIT_SECOND,
            EXPECT_OFFSET,
            AFTER_FETCH,
            EXPECT_FETCH_COUNT
        }

        private final Collector collector;
        private State state = State.NONE;
        private boolean prevTokenWasDot;
        private int exprParenDepth;
        private int exprTokenCount;
        private int exprPlaceholderCount;
        private @Nullable String exprSinglePlaceholder;
        private boolean exprHasNonPlaceholderToken;

        PaginationClauseTracker(@NotNull Collector collector) {
            this.collector = collector;
        }

        PaginationClauseTracker copy() {
            PaginationClauseTracker clone = new PaginationClauseTracker(this.collector);
            clone.state = this.state;
            clone.prevTokenWasDot = this.prevTokenWasDot;
            clone.exprParenDepth = this.exprParenDepth;
            clone.exprTokenCount = this.exprTokenCount;
            clone.exprPlaceholderCount = this.exprPlaceholderCount;
            clone.exprSinglePlaceholder = this.exprSinglePlaceholder;
            clone.exprHasNonPlaceholderToken = this.exprHasNonPlaceholderToken;
            return clone;
        }

        void finish() {
            flushExpr(false);
        }

        void resetToNone() {
            state = State.NONE;
            clearExpr();
        }

        private void enterState(@NotNull State next) {
            state = next;
            clearExpr();
        }

        private void clearExpr() {
            exprParenDepth = 0;
            exprTokenCount = 0;
            exprPlaceholderCount = 0;
            exprSinglePlaceholder = null;
            exprHasNonPlaceholderToken = false;
        }

        private boolean isInValueState() {
            return state == State.EXPECT_LIMIT_FIRST
                || state == State.EXPECT_LIMIT_SECOND
                || state == State.EXPECT_OFFSET
                || state == State.EXPECT_FETCH_COUNT;
        }

        private boolean isBarePlaceholder() {
            return exprPlaceholderCount == 1 && !exprHasNonPlaceholderToken && exprSinglePlaceholder != null;
        }

        private void flushExpr(boolean commaFollowed) {
            switch (state) {
                case EXPECT_LIMIT_FIRST -> {
                    if (commaFollowed) {
                        if (isBarePlaceholder()) {
                            collector.markPaginationRole(exprSinglePlaceholder, SqlVariableSpec.PaginationRole.OFFSET);
                        }
                        enterState(State.EXPECT_LIMIT_SECOND);
                    } else {
                        if (isBarePlaceholder()) {
                            collector.markPaginationRole(exprSinglePlaceholder, SqlVariableSpec.PaginationRole.LIMIT);
                        }
                        resetToNone();
                    }
                }
                case EXPECT_LIMIT_SECOND, EXPECT_FETCH_COUNT -> {
                    if (isBarePlaceholder()) {
                        collector.markPaginationRole(exprSinglePlaceholder, SqlVariableSpec.PaginationRole.LIMIT);
                    }
                    resetToNone();
                }
                case EXPECT_OFFSET -> {
                    if (isBarePlaceholder()) {
                        collector.markPaginationRole(exprSinglePlaceholder, SqlVariableSpec.PaginationRole.OFFSET);
                    }
                    resetToNone();
                }
                case AFTER_FETCH, NONE -> resetToNone();
            }
        }

        void scan(@Nullable String text, @NotNull ScopeFrame scope) {
            if (text == null || text.isEmpty()) {
                return;
            }
            int len = text.length();
            int i = 0;
            while (i < len) {
                char c = text.charAt(i);
                if (Character.isWhitespace(c)) {
                    i++;
                    continue;
                }
                // SQL single-line comment: -- ...
                if (c == '-' && i + 1 < len && text.charAt(i + 1) == '-') {
                    i += 2;
                    while (i < len && text.charAt(i) != '\n') {
                        i++;
                    }
                    continue;
                }
                // SQL block comment: /* ... */
                if (c == '/' && i + 1 < len && text.charAt(i + 1) == '*') {
                    i += 2;
                    while (i + 1 < len && !(text.charAt(i) == '*' && text.charAt(i + 1) == '/')) {
                        i++;
                    }
                    i = i + 1 < len ? i + 2 : len;
                    continue;
                }
                // MyBatis placeholder: #{...} or ${...}
                if ((c == '#' || c == '$') && i + 1 < len && text.charAt(i + 1) == '{') {
                    int close = text.indexOf('}', i + 2);
                    if (close > i + 2) {
                        String body = text.substring(i + 2, close);
                        ParsedPlaceholder parsed = parsePlaceholderBody(body, c == '$');
                        String varPath = null;
                        if (parsed != null) {
                            String path = Collector.normalizeIndexPath(parsed.path());
                            String root = Collector.rootSegment(path);
                            if (!scope.isBoundLocal(root)
                                && !scope.isForeachIndex(root)
                                && scope.findForeachItemOwner(root) == null) {
                                varPath = path;
                            }
                        }
                        onPlaceholder(varPath);
                        i = close + 1;
                        continue;
                    }
                }
                // Quoted string literal or quoted identifier
                if (c == '\'' || c == '"' || c == '`') {
                    char q = c;
                    i++;
                    while (i < len) {
                        char ch = text.charAt(i++);
                        if (ch == '\\' && q != '`' && i < len) {
                            i++;
                        } else if (ch == q) {
                            if (i < len && text.charAt(i) == q) {
                                i++;
                            } else {
                                break;
                            }
                        }
                    }
                    onOther();
                    continue;
                }
                // Numeric literal
                if (Character.isDigit(c)) {
                    i++;
                    while (i < len && (Character.isDigit(text.charAt(i)) || text.charAt(i) == '.')) {
                        i++;
                    }
                    onNumber();
                    continue;
                }
                // Identifier or keyword
                if (Character.isLetter(c) || c == '_') {
                    int start = i;
                    i++;
                    while (i < len && (Character.isLetterOrDigit(text.charAt(i)) || text.charAt(i) == '_')) {
                        i++;
                    }
                    String upper = text.substring(start, i).toUpperCase(Locale.ROOT);
                    int look = i;
                    while (look < len && Character.isWhitespace(text.charAt(look))) {
                        look++;
                    }
                    boolean followedByParen = look < len && text.charAt(look) == '(';
                    onWord(upper, followedByParen);
                    continue;
                }
                // Punctuation & operators
                switch (c) {
                    case '(' -> onLParen();
                    case ')' -> onRParen();
                    case ',' -> onComma();
                    case '.' -> onDot();
                    case '+', '-', '*', '/', '%' -> onArithOp();
                    default -> onOther();
                }
                i++;
            }
        }

        private void onPlaceholder(@Nullable String varPath) {
            prevTokenWasDot = false;
            if (state == State.AFTER_FETCH) {
                resetToNone();
                return;
            }
            if (!isInValueState()) {
                return;
            }
            exprTokenCount++;
            if (varPath != null) {
                collector.markPaginationNumericHint(varPath);
                exprPlaceholderCount++;
                if (exprPlaceholderCount == 1 && !exprHasNonPlaceholderToken) {
                    exprSinglePlaceholder = varPath;
                } else {
                    exprSinglePlaceholder = null;
                }
            } else {
                exprHasNonPlaceholderToken = true;
                exprSinglePlaceholder = null;
            }
        }

        private void onNumber() {
            prevTokenWasDot = false;
            if (state == State.AFTER_FETCH) {
                resetToNone();
                return;
            }
            if (!isInValueState()) {
                return;
            }
            exprTokenCount++;
            exprHasNonPlaceholderToken = true;
            exprSinglePlaceholder = null;
        }

        private void onArithOp() {
            prevTokenWasDot = false;
            if (state == State.AFTER_FETCH) {
                resetToNone();
                return;
            }
            if (!isInValueState()) {
                return;
            }
            exprTokenCount++;
            exprHasNonPlaceholderToken = true;
            exprSinglePlaceholder = null;
        }

        private void onLParen() {
            prevTokenWasDot = false;
            if (state == State.AFTER_FETCH) {
                resetToNone();
                return;
            }
            if (isInValueState()) {
                exprParenDepth++;
            }
        }

        private void onRParen() {
            prevTokenWasDot = false;
            if (state == State.AFTER_FETCH) {
                resetToNone();
                return;
            }
            if (!isInValueState()) {
                return;
            }
            if (exprParenDepth > 0) {
                exprParenDepth--;
            } else {
                flushExpr(false);
            }
        }

        private void onComma() {
            prevTokenWasDot = false;
            if (state == State.AFTER_FETCH) {
                resetToNone();
                return;
            }
            if (!isInValueState()) {
                return;
            }
            if (exprParenDepth > 0) {
                exprHasNonPlaceholderToken = true;
                exprSinglePlaceholder = null;
            } else if (state == State.EXPECT_LIMIT_FIRST && exprTokenCount > 0) {
                flushExpr(true);
            } else {
                flushExpr(false);
            }
        }

        private void onDot() {
            if (isInValueState() && exprParenDepth > 0) {
                exprHasNonPlaceholderToken = true;
                exprSinglePlaceholder = null;
                prevTokenWasDot = true;
                return;
            }
            if (state != State.NONE) {
                flushExpr(false);
            }
            prevTokenWasDot = true;
        }

        private void onOther() {
            prevTokenWasDot = false;
            if (state == State.AFTER_FETCH) {
                resetToNone();
                return;
            }
            if (!isInValueState()) {
                return;
            }
            if (exprParenDepth > 0) {
                exprHasNonPlaceholderToken = true;
                exprSinglePlaceholder = null;
            } else {
                flushExpr(false);
            }
        }

        private void onWord(@NotNull String upper, boolean followedByParen) {
            if (state == State.NONE) {
                boolean qualified = prevTokenWasDot;
                prevTokenWasDot = false;
                if (!qualified) {
                    if ("LIMIT".equals(upper)) {
                        enterState(State.EXPECT_LIMIT_FIRST);
                    } else if ("OFFSET".equals(upper)) {
                        enterState(State.EXPECT_OFFSET);
                    } else if ("FETCH".equals(upper)) {
                        enterState(State.AFTER_FETCH);
                    }
                }
                return;
            }
            if (state == State.AFTER_FETCH) {
                prevTokenWasDot = false;
                if ("FIRST".equals(upper) || "NEXT".equals(upper)) {
                    enterState(State.EXPECT_FETCH_COUNT);
                } else {
                    resetToNone();
                    onWord(upper, followedByParen);
                }
                return;
            }
            // Value state
            prevTokenWasDot = false;
            if (exprParenDepth > 0) {
                exprTokenCount++;
                exprHasNonPlaceholderToken = true;
                exprSinglePlaceholder = null;
                return;
            }
            if (exprTokenCount == 0 && "ALL".equals(upper) && state == State.EXPECT_LIMIT_FIRST) {
                exprTokenCount++;
                exprHasNonPlaceholderToken = true;
                exprSinglePlaceholder = null;
                return;
            }
            if (followedByParen && !PAGINATION_END_KEYWORDS.contains(upper)) {
                exprTokenCount++;
                exprHasNonPlaceholderToken = true;
                exprSinglePlaceholder = null;
                return;
            }
            flushExpr(false);
            onWord(upper, followedByParen);
        }
    }
}
