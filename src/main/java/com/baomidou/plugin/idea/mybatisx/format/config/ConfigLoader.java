package com.baomidou.plugin.idea.mybatisx.format.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Loads and validates {@link SqlFormatterConfig} from YAML/JSON files or strings.
 */
public final class ConfigLoader {
    public static final String PROJECT_CONFIG_FILE_NAME = ".sqlformat";
    public static final List<String> DEFAULT_CONFIG_FILE_NAMES = List.of(
        ".sqlformat", ".sqlformat.yml", ".sqlformat.yaml", ".sqlformat.json"
    );

    private static final Set<String> ROOT_KEYS = Set.of("dialect", "customDialects", "style", "mybatis");
    private static final Set<String> CUSTOM_DIALECT_KEYS = Set.of(
        "extends", "extendsDialect", "extraKeywords", "extraFunctions", "extraDataTypes",
        "identifierQuote", "stringQuote", "supportsDollarQuotedStrings", "supportsHashLineComment"
    );
    private static final Set<String> STYLE_KEYS = Set.of(
        "preset", "indentSize", "useTabs", "maxLineLength", "preserveBlankLines",
        "case", "newlines", "alignment", "semicolon"
    );
    private static final Set<String> CASE_KEYS = Set.of(
        "keywords", "functions", "dataTypes", "identifiers"
    );
    private static final Set<String> NEWLINES_KEYS = Set.of(
        "majorClauses", "selectColumns", "selectWidthMode", "selectMaxLineLength",
        "insertColumns", "insertWidthMode", "insertMaxLineLength",
        "commaPosition", "joinBreak", "joinOnNewLine", "logicalOperator", "subqueryNewline", "windowOverWrap",
        "functionCallWrap", "caseWhenWrap"
    );
    private static final Set<String> ALIGNMENT_KEYS = Set.of(
        "keywords", "aliases", "operators", "parenOpen", "parenClose"
    );
    private static final Set<String> MYBATIS_KEYS = Set.of(
        "preservePlaceholders", "formatDynamicTags", "dynamicTagAlignment",
        "branchTagBodyIndent", "containerTagBodyIndent", "formatAnnotationSql", "annotationSqlStyle"
    );
    private static final List<String> ALL_QUALIFIED_KEYS = List.of(
        "dialect", "customDialects", "style", "mybatis",
        "style.preset", "style.indentSize", "style.useTabs", "style.maxLineLength", "style.preserveBlankLines", "style.semicolon",
        "style.case.keywords", "style.case.functions", "style.case.dataTypes", "style.case.identifiers",
        "style.newlines.majorClauses", "style.newlines.selectColumns",
        "style.newlines.selectWidthMode", "style.newlines.selectMaxLineLength",
        "style.newlines.insertColumns",
        "style.newlines.insertWidthMode", "style.newlines.insertMaxLineLength", "style.newlines.commaPosition",
        "style.newlines.joinBreak", "style.newlines.joinOnNewLine", "style.newlines.logicalOperator",
        "style.newlines.subqueryNewline", "style.newlines.windowOverWrap",
        "style.newlines.functionCallWrap", "style.newlines.caseWhenWrap",
        "style.alignment.keywords", "style.alignment.aliases", "style.alignment.operators",
        "style.alignment.parenOpen", "style.alignment.parenClose",
        "mybatis.preservePlaceholders", "mybatis.formatDynamicTags", "mybatis.dynamicTagAlignment",
        "mybatis.branchTagBodyIndent", "mybatis.containerTagBodyIndent",
        "mybatis.formatAnnotationSql", "mybatis.annotationSqlStyle"
    );

    public static final class LoadResult {
        private final SqlFormatterConfig config;
        private final List<String> warnings;

        public LoadResult(SqlFormatterConfig config, List<String> warnings) {
            this.config = config;
            this.warnings = Collections.unmodifiableList(new ArrayList<>(warnings));
        }

        public SqlFormatterConfig getConfig() {
            return config;
        }

        public List<String> getWarnings() {
            return warnings;
        }
    }

    private ConfigLoader() {
    }

    public static SqlFormatterConfig load(Path path) throws IOException {
        return load(path, false);
    }

    public static SqlFormatterConfig load(Path path, boolean strict) throws IOException {
        if (path == null) {
            return SqlFormatterConfig.defaults();
        }
        String content = Files.readString(path, StandardCharsets.UTF_8);
        return loadAuto(content, path.getFileName().toString(), strict);
    }

    public static LoadResult loadWithWarnings(Path path) throws IOException {
        if (path == null) {
            return new LoadResult(SqlFormatterConfig.defaults(), List.of());
        }
        String content = Files.readString(path, StandardCharsets.UTF_8);
        return loadAutoWithWarnings(content, path.getFileName().toString());
    }

    public static SqlFormatterConfig loadMerged(SqlFormatterConfig globalBase, Path... overridePaths) throws IOException {
        SqlFormatterConfig current = globalBase == null ? SqlFormatterConfig.defaults() : globalBase.copy();
        if (overridePaths != null) {
            for (Path overridePath : overridePaths) {
                if (overridePath != null && Files.isRegularFile(overridePath)) {
                    SqlFormatterConfig overlay = load(overridePath);
                    current = SqlFormatterConfig.merge(current, overlay);
                }
            }
        }
        current.resolve();
        return current;
    }

    public static SqlFormatterConfig mergeFromContent(SqlFormatterConfig globalBase, String content, String fileNameHint) {
        return mergeFromContentWithWarnings(globalBase, content, fileNameHint).getConfig();
    }

    public static LoadResult mergeFromContentWithWarnings(SqlFormatterConfig globalBase, String content, String fileNameHint) {
        SqlFormatterConfig base = globalBase == null ? SqlFormatterConfig.defaults() : globalBase.copy();
        if (content == null || content.isBlank()) {
            base.resolve();
            return new LoadResult(base, List.of());
        }
        LoadResult overlay = loadAutoWithWarnings(content, fileNameHint);
        SqlFormatterConfig merged = SqlFormatterConfig.merge(base, overlay.getConfig());
        merged.resolve();
        return new LoadResult(merged, overlay.getWarnings());
    }

    public static List<String> parseConfigFileDiscoveryOrder(String raw) {
        if (raw == null || raw.isBlank()) {
            return DEFAULT_CONFIG_FILE_NAMES;
        }
        List<String> parsed = new ArrayList<>();
        for (String part : raw.split("[,;\\r\\n]+")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty() && !parsed.contains(trimmed)) {
                parsed.add(trimmed);
            }
        }
        return parsed.isEmpty() ? DEFAULT_CONFIG_FILE_NAMES : Collections.unmodifiableList(parsed);
    }

    public static String formatConfigFileDiscoveryOrder(List<String> order) {
        List<String> effective = (order == null || order.isEmpty()) ? DEFAULT_CONFIG_FILE_NAMES : order;
        return String.join(", ", effective);
    }

    public static List<Path> discoverProjectConfigFiles(Path projectRoot, Path targetFile) {
        return discoverProjectConfigFiles(projectRoot, targetFile, DEFAULT_CONFIG_FILE_NAMES);
    }

    public static List<Path> discoverProjectConfigFiles(Path projectRoot, Path targetFile, List<String> fileOrder) {
        List<String> effectiveOrder = (fileOrder == null || fileOrder.isEmpty()) ? DEFAULT_CONFIG_FILE_NAMES : fileOrder;
        List<Path> found = new ArrayList<>();
        Path normalizedRoot = projectRoot != null ? projectRoot.toAbsolutePath().normalize() : null;
        if (normalizedRoot != null) {
            Path rootCfg = resolveConfigFileInDirectory(normalizedRoot, effectiveOrder);
            if (rootCfg != null) {
                found.add(rootCfg);
            }
        }
        if (targetFile != null) {
            Path dir = targetFile.toAbsolutePath().normalize();
            if (!Files.isDirectory(dir)) {
                dir = dir.getParent();
            }
            List<Path> nested = new ArrayList<>();
            while (dir != null) {
                if (normalizedRoot != null && dir.equals(normalizedRoot)) {
                    break;
                }
                if (normalizedRoot != null && !dir.startsWith(normalizedRoot)) {
                    break;
                }
                Path candidate = resolveConfigFileInDirectory(dir, effectiveOrder);
                if (candidate != null) {
                    nested.add(candidate);
                }
                if (normalizedRoot == null) {
                    break;
                }
                dir = dir.getParent();
            }
            for (int i = nested.size() - 1; i >= 0; i--) {
                found.add(nested.get(i));
            }
        }
        return found;
    }

    private static Path resolveConfigFileInDirectory(Path dir, List<String> fileOrder) {
        if (dir == null || fileOrder == null) {
            return null;
        }
        for (String name : fileOrder) {
            if (name == null || name.isBlank()) {
                continue;
            }
            Path candidate = dir.resolve(name.trim());
            if (Files.isRegularFile(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    public static SqlFormatterConfig loadFromYaml(String yamlContent) {
        return loadFromYamlWithWarnings(yamlContent).getConfig();
    }

    public static LoadResult loadFromYamlWithWarnings(String yamlContent) {
        Map<String, Object> root = StructuredConfigParser.parseYaml(yamlContent);
        return bindRootWithWarnings(root, false);
    }

    public static SqlFormatterConfig loadFromJson(String jsonContent) {
        return loadFromJsonWithWarnings(jsonContent).getConfig();
    }

    public static LoadResult loadFromJsonWithWarnings(String jsonContent) {
        Map<String, Object> root = StructuredConfigParser.parseJson(jsonContent);
        return bindRootWithWarnings(root, false);
    }

    public static SqlFormatterConfig loadAuto(String content, String fileNameHint) {
        return loadAuto(content, fileNameHint, false);
    }

    public static SqlFormatterConfig loadAuto(String content, String fileNameHint, boolean strict) {
        Map<String, Object> root = StructuredConfigParser.parseAuto(content, fileNameHint);
        return bindRootWithWarnings(root, strict).getConfig();
    }

    public static LoadResult loadAutoWithWarnings(String content, String fileNameHint) {
        Map<String, Object> root = StructuredConfigParser.parseAuto(content, fileNameHint);
        return bindRootWithWarnings(root, false);
    }

    private static LoadResult bindRootWithWarnings(Map<String, Object> root, boolean strict) {
        SqlFormatterConfig config = new SqlFormatterConfig();
        List<String> warnings = new ArrayList<>();
        if (root == null || root.isEmpty()) {
            return new LoadResult(config, warnings);
        }

        checkUnknownKeys(root, ROOT_KEYS, "", warnings, strict);

        if (root.containsKey("dialect")) {
            config.setDialect(asString(root.get("dialect"), "dialect"));
        }

        Object customRaw = root.get("customDialects");
        if (customRaw != null) {
            Map<String, Object> customMap = asMap(customRaw, "customDialects");
            Map<String, CustomDialectConfig> dialects = new LinkedHashMap<>();
            for (Map.Entry<String, Object> entry : customMap.entrySet()) {
                String dialectName = entry.getKey();
                Map<String, Object> body = asMap(entry.getValue(), "customDialects." + dialectName);
                dialects.put(dialectName, bindCustomDialect(body, "customDialects." + dialectName, warnings, strict));
            }
            config.setCustomDialects(dialects);
        }

        Object styleRaw = root.get("style");
        if (styleRaw != null) {
            config.setStyle(bindStyle(asMap(styleRaw, "style"), warnings, strict));
        }

        Object mybatisRaw = root.get("mybatis");
        if (mybatisRaw != null) {
            config.setMybatis(bindMybatis(asMap(mybatisRaw, "mybatis"), warnings, strict));
        }

        // Validate immediately by attempting resolution
        config.resolve();
        return new LoadResult(config, warnings);
    }

    private static CustomDialectConfig bindCustomDialect(Map<String, Object> map, String path,
                                                         List<String> warnings, boolean strict) {
        checkUnknownKeys(map, CUSTOM_DIALECT_KEYS, path, warnings, strict);
        CustomDialectConfig custom = new CustomDialectConfig();
        if (map.containsKey("extends")) {
            custom.setExtendsDialect(asString(map.get("extends"), path + ".extends"));
        } else if (map.containsKey("extendsDialect")) {
            custom.setExtendsDialect(asString(map.get("extendsDialect"), path + ".extendsDialect"));
        }
        if (map.containsKey("extraKeywords")) {
            custom.setExtraKeywords(asStringList(map.get("extraKeywords"), path + ".extraKeywords"));
        }
        if (map.containsKey("extraFunctions")) {
            custom.setExtraFunctions(asStringList(map.get("extraFunctions"), path + ".extraFunctions"));
        }
        if (map.containsKey("extraDataTypes")) {
            custom.setExtraDataTypes(asStringList(map.get("extraDataTypes"), path + ".extraDataTypes"));
        }
        if (map.containsKey("identifierQuote")) {
            custom.setIdentifierQuote(asString(map.get("identifierQuote"), path + ".identifierQuote"));
        }
        if (map.containsKey("stringQuote")) {
            custom.setStringQuote(asString(map.get("stringQuote"), path + ".stringQuote"));
        }
        if (map.containsKey("supportsDollarQuotedStrings")) {
            custom.setSupportsDollarQuotedStrings(
                asBoolean(map.get("supportsDollarQuotedStrings"), path + ".supportsDollarQuotedStrings")
            );
        }
        if (map.containsKey("supportsHashLineComment")) {
            custom.setSupportsHashLineComment(
                asBoolean(map.get("supportsHashLineComment"), path + ".supportsHashLineComment")
            );
        }
        return custom;
    }

    private static SqlFormatterConfig.StyleConfig bindStyle(Map<String, Object> map,
                                                            List<String> warnings, boolean strict) {
        checkUnknownKeys(map, STYLE_KEYS, "style", warnings, strict);
        SqlFormatterConfig.StyleConfig style = new SqlFormatterConfig.StyleConfig();
        if (map.containsKey("preset")) {
            String presetStr = asString(map.get("preset"), "style.preset");
            if (presetStr != null && !presetStr.isBlank()) {
                style.setPreset(StylePreset.fromString(presetStr, StylePreset.STANDARD));
            }
        }
        if (map.containsKey("indentSize")) {
            style.setIndentSize(asInteger(map.get("indentSize"), "style.indentSize"));
        }
        if (map.containsKey("useTabs")) {
            style.setUseTabs(asBoolean(map.get("useTabs"), "style.useTabs"));
        }
        if (map.containsKey("maxLineLength")) {
            style.setMaxLineLength(asInteger(map.get("maxLineLength"), "style.maxLineLength"));
        }
        if (map.containsKey("preserveBlankLines")) {
            style.setPreserveBlankLines(asBoolean(map.get("preserveBlankLines"), "style.preserveBlankLines"));
        }
        if (map.containsKey("case")) {
            style.setCaseConfig(bindCase(asMap(map.get("case"), "style.case"), warnings, strict));
        }
        if (map.containsKey("newlines")) {
            style.setNewlines(bindNewlines(asMap(map.get("newlines"), "style.newlines"), warnings, strict));
        }
        if (map.containsKey("alignment")) {
            style.setAlignment(bindAlignment(asMap(map.get("alignment"), "style.alignment"), warnings, strict));
        }
        if (map.containsKey("semicolon")) {
            style.setSemicolon(SemicolonMode.fromString(asString(map.get("semicolon"), "style.semicolon"), null));
        }
        return style;
    }

    private static SqlFormatterConfig.CaseConfig bindCase(Map<String, Object> map,
                                                          List<String> warnings, boolean strict) {
        checkUnknownKeys(map, CASE_KEYS, "style.case", warnings, strict);
        SqlFormatterConfig.CaseConfig c = new SqlFormatterConfig.CaseConfig();
        if (map.containsKey("keywords")) {
            c.setKeywords(CaseOption.fromString(asString(map.get("keywords"), "style.case.keywords"), null, "style.case.keywords"));
        }
        if (map.containsKey("functions")) {
            c.setFunctions(CaseOption.fromString(asString(map.get("functions"), "style.case.functions"), null, "style.case.functions"));
        }
        if (map.containsKey("dataTypes")) {
            c.setDataTypes(CaseOption.fromString(asString(map.get("dataTypes"), "style.case.dataTypes"), null, "style.case.dataTypes"));
        }
        if (map.containsKey("identifiers")) {
            c.setIdentifiers(CaseOption.fromString(asString(map.get("identifiers"), "style.case.identifiers"), null, "style.case.identifiers"));
        }
        return c;
    }

    private static SqlFormatterConfig.NewlinesConfig bindNewlines(Map<String, Object> map,
                                                                  List<String> warnings, boolean strict) {
        Map<String, Object> keysToCheck = map;
        if (map.containsKey("functionCallMaxLength")) {
            keysToCheck = new LinkedHashMap<>(map);
            keysToCheck.remove("functionCallMaxLength");
        }
        checkUnknownKeys(keysToCheck, NEWLINES_KEYS, "style.newlines", warnings, strict);
        SqlFormatterConfig.NewlinesConfig n = new SqlFormatterConfig.NewlinesConfig();
        if (map.containsKey("majorClauses")) {
            n.setMajorClauses(asBoolean(map.get("majorClauses"), "style.newlines.majorClauses"));
        }
        if (map.containsKey("selectColumns")) {
            n.setSelectColumns(SelectColumnsMode.fromString(asString(map.get("selectColumns"), "style.newlines.selectColumns"), null));
        }
        if (map.containsKey("selectWidthMode")) {
            n.setSelectWidthMode(InsertWidthMode.fromString(
                asString(map.get("selectWidthMode"), "style.newlines.selectWidthMode"),
                null,
                "style.newlines.selectWidthMode"));
        }
        if (map.containsKey("selectMaxLineLength")) {
            n.setSelectMaxLineLength(asInteger(map.get("selectMaxLineLength"), "style.newlines.selectMaxLineLength"));
        }
        if (map.containsKey("insertColumns")) {
            n.setInsertColumns(SelectColumnsMode.fromString(
                asString(map.get("insertColumns"), "style.newlines.insertColumns"),
                null,
                "style.newlines.insertColumns"));
        }
        if (map.containsKey("insertWidthMode")) {
            String rawWidthMode = asString(map.get("insertWidthMode"), "style.newlines.insertWidthMode");
            if (rawWidthMode != null && "FORCE_NEWLINE".equalsIgnoreCase(rawWidthMode.trim())) {
                // Backward compatibility: migrate legacy insertWidthMode=force_newline to insertColumns=always
                n.setInsertWidthMode(InsertWidthMode.ADAPTIVE);
                if (n.getInsertColumns() == null) {
                    n.setInsertColumns(SelectColumnsMode.ALWAYS);
                }
            } else {
                n.setInsertWidthMode(InsertWidthMode.fromString(rawWidthMode, null));
            }
        }
        if (map.containsKey("insertMaxLineLength")) {
            n.setInsertMaxLineLength(asInteger(map.get("insertMaxLineLength"), "style.newlines.insertMaxLineLength"));
        }
        if (map.containsKey("commaPosition")) {
            n.setCommaPosition(CommaPosition.fromString(asString(map.get("commaPosition"), "style.newlines.commaPosition"), null));
        }
        if (map.containsKey("joinBreak")) {
            n.setJoinBreak(asBoolean(map.get("joinBreak"), "style.newlines.joinBreak"));
        }
        if (map.containsKey("joinOnNewLine")) {
            n.setJoinOnNewLine(asBoolean(map.get("joinOnNewLine"), "style.newlines.joinOnNewLine"));
        }
        if (map.containsKey("logicalOperator")) {
            n.setLogicalOperator(OperatorPosition.fromString(asString(map.get("logicalOperator"), "style.newlines.logicalOperator"), null));
        }
        if (map.containsKey("subqueryNewline")) {
            n.setSubqueryNewline(asBoolean(map.get("subqueryNewline"), "style.newlines.subqueryNewline"));
        }
        if (map.containsKey("windowOverWrap")) {
            n.setWindowOverWrap(SelectColumnsMode.fromString(
                asString(map.get("windowOverWrap"), "style.newlines.windowOverWrap"),
                null,
                "style.newlines.windowOverWrap"));
        }
        if (map.containsKey("functionCallWrap")) {
            n.setFunctionCallWrap(SelectColumnsMode.fromString(
                asString(map.get("functionCallWrap"), "style.newlines.functionCallWrap"),
                null,
                "style.newlines.functionCallWrap"));
        }
        if (map.containsKey("caseWhenWrap")) {
            n.setCaseWhenWrap(SelectColumnsMode.fromString(
                asString(map.get("caseWhenWrap"), "style.newlines.caseWhenWrap"),
                null,
                "style.newlines.caseWhenWrap"));
        }
        if (map.containsKey("functionCallMaxLength")) {
            // Deprecated: functionCallWrap AUTO now uses style.maxLineLength directly; ignore silently for compatibility
        }
        return n;
    }

    private static SqlFormatterConfig.AlignmentConfig bindAlignment(Map<String, Object> map,
                                                                    List<String> warnings, boolean strict) {
        checkUnknownKeys(map, ALIGNMENT_KEYS, "style.alignment", warnings, strict);
        SqlFormatterConfig.AlignmentConfig a = new SqlFormatterConfig.AlignmentConfig();
        if (map.containsKey("keywords")) {
            a.setKeywords(KeywordAlignment.fromString(asString(map.get("keywords"), "style.alignment.keywords"), null));
        }
        if (map.containsKey("aliases")) {
            a.setAliases(asBoolean(map.get("aliases"), "style.alignment.aliases"));
        }
        if (map.containsKey("operators")) {
            a.setOperators(asBoolean(map.get("operators"), "style.alignment.operators"));
        }
        if (map.containsKey("parenOpen")) {
            a.setParenOpen(ParenOpenAlignment.fromString(asString(map.get("parenOpen"), "style.alignment.parenOpen"), null));
        }
        if (map.containsKey("parenClose")) {
            a.setParenClose(ParenCloseAlignment.fromString(asString(map.get("parenClose"), "style.alignment.parenClose"), null));
        }
        return a;
    }

    private static SqlFormatterConfig.MybatisConfig bindMybatis(Map<String, Object> map,
                                                                List<String> warnings, boolean strict) {
        checkUnknownKeys(map, MYBATIS_KEYS, "mybatis", warnings, strict);
        SqlFormatterConfig.MybatisConfig m = new SqlFormatterConfig.MybatisConfig();
        if (map.containsKey("preservePlaceholders")) {
            m.setPreservePlaceholders(asBoolean(map.get("preservePlaceholders"), "mybatis.preservePlaceholders"));
        }
        if (map.containsKey("formatDynamicTags")) {
            m.setFormatDynamicTags(asBoolean(map.get("formatDynamicTags"), "mybatis.formatDynamicTags"));
        }
        if (map.containsKey("dynamicTagAlignment")) {
            m.setDynamicTagAlignment(DynamicTagAlignment.fromString(
                asString(map.get("dynamicTagAlignment"), "mybatis.dynamicTagAlignment"), null));
        }
        if (map.containsKey("branchTagBodyIndent")) {
            m.setBranchTagBodyIndent(DynamicTagBodyIndent.fromString(
                asString(map.get("branchTagBodyIndent"), "mybatis.branchTagBodyIndent"),
                null,
                "mybatis.branchTagBodyIndent"));
        }
        if (map.containsKey("containerTagBodyIndent")) {
            m.setContainerTagBodyIndent(DynamicTagBodyIndent.fromString(
                asString(map.get("containerTagBodyIndent"), "mybatis.containerTagBodyIndent"),
                null,
                "mybatis.containerTagBodyIndent"));
        }
        if (map.containsKey("formatAnnotationSql")) {
            m.setFormatAnnotationSql(asBoolean(map.get("formatAnnotationSql"), "mybatis.formatAnnotationSql"));
        }
        if (map.containsKey("annotationSqlStyle")) {
            m.setAnnotationSqlStyle(AnnotationSqlStyle.fromString(
                asString(map.get("annotationSqlStyle"), "mybatis.annotationSqlStyle"), null));
        }
        return m;
    }

    private static Map<String, Object> asMap(Object value, String path) {
        if (value instanceof Map<?, ?>) {
            Map<?, ?> raw = (Map<?, ?>) value;
            Map<String, Object> copy = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : raw.entrySet()) {
                copy.put(String.valueOf(entry.getKey()), entry.getValue());
            }
            return copy;
        }
        throw new ConfigValidationException(path, "Expected object/map, got: " + describe(value));
    }

    private static String asString(Object value, String path) {
        if (value == null) {
            return null;
        }
        if (value instanceof Map<?, ?> || value instanceof List<?>) {
            throw new ConfigValidationException(path, "Expected scalar string, got: " + describe(value));
        }
        return String.valueOf(value);
    }

    private static Integer asInteger(Object value, String path) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number) {
            return ((Number) value).intValue();
        }
        if (value instanceof String) {
            String s = (String) value;
            try {
                return Integer.parseInt(s.trim());
            } catch (NumberFormatException e) {
                throw new ConfigValidationException(path, "Expected integer, got: '" + s + "'", e);
            }
        }
        throw new ConfigValidationException(path, "Expected integer, got: " + describe(value));
    }

    private static Boolean asBoolean(Object value, String path) {
        if (value == null) {
            return null;
        }
        if (value instanceof Boolean) {
            return (Boolean) value;
        }
        if (value instanceof String) {
            String trimmed = ((String) value).trim().toLowerCase();
            if ("true".equals(trimmed)) return Boolean.TRUE;
            if ("false".equals(trimmed)) return Boolean.FALSE;
        }
        throw new ConfigValidationException(path, "Expected boolean, got: " + describe(value));
    }

    private static List<String> asStringList(Object value, String path) {
        if (value == null) {
            return new ArrayList<>();
        }
        if (value instanceof List<?>) {
            List<?> list = (List<?>) value;
            List<String> result = new ArrayList<>(list.size());
            for (Object item : list) {
                if (item != null) {
                    result.add(String.valueOf(item).trim());
                }
            }
            return result;
        }
        if (value instanceof String) {
            String s = (String) value;
            List<String> result = new ArrayList<>();
            for (String part : s.split(",")) {
                if (!part.isBlank()) {
                    result.add(part.trim());
                }
            }
            return result;
        }
        throw new ConfigValidationException(path, "Expected list of strings, got: " + describe(value));
    }

    private static void checkUnknownKeys(Map<String, Object> map,
                                         Set<String> validKeys,
                                         String sectionPrefix,
                                         List<String> warnings,
                                         boolean strict) {
        for (String key : map.keySet()) {
            if (key == null || validKeys.contains(key)) {
                continue;
            }
            String fullPath = sectionPrefix.isEmpty() ? key : sectionPrefix + "." + key;
            String suggestion = suggestKey(key, validKeys, sectionPrefix);
            String msg = suggestion != null
                ? "Unknown key '" + fullPath + "' (did you mean '" + suggestion + "'?)"
                : "Unknown key '" + fullPath + "'";
            if (strict) {
                throw new ConfigValidationException(fullPath, msg);
            }
            warnings.add(msg);
        }
    }

    private static String suggestKey(String unknownKey, Set<String> sameLevelKeys, String sectionPrefix) {
        String normUnknown = normalizeKey(unknownKey);
        String best = null;
        int bestDist = Integer.MAX_VALUE;
        for (String candidate : sameLevelKeys) {
            if (normalizeKey(candidate).equals(normUnknown)) {
                return sectionPrefix.isEmpty() ? candidate : sectionPrefix + "." + candidate;
            }
            int d = levenshtein(unknownKey.toLowerCase(Locale.ROOT), candidate.toLowerCase(Locale.ROOT));
            if (d < bestDist) {
                bestDist = d;
                best = sectionPrefix.isEmpty() ? candidate : sectionPrefix + "." + candidate;
            }
        }
        int threshold = Math.max(2, unknownKey.length() / 2);
        if (best != null && bestDist <= threshold) {
            return best;
        }
        // Check cross-section qualified keys (e.g., indentSize placed at root instead of style.indentSize)
        for (String qualified : ALL_QUALIFIED_KEYS) {
            String leaf = qualified.contains(".") ? qualified.substring(qualified.lastIndexOf('.') + 1) : qualified;
            if (normalizeKey(leaf).equals(normUnknown)) {
                return qualified;
            }
        }
        return null;
    }

    private static String normalizeKey(String key) {
        StringBuilder sb = new StringBuilder(key.length());
        for (int i = 0; i < key.length(); i++) {
            char c = key.charAt(i);
            if (c != '_' && c != '-') {
                sb.append(Character.toLowerCase(c));
            }
        }
        return sb.toString();
    }

    private static int levenshtein(String a, String b) {
        int[] prev = new int[b.length() + 1];
        int[] curr = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            prev[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            curr[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                curr[j] = Math.min(Math.min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] tmp = prev;
            prev = curr;
            curr = tmp;
        }
        return prev[b.length()];
    }

    private static String describe(Object value) {
        return value == null ? "null" : value.getClass().getSimpleName();
    }
}
