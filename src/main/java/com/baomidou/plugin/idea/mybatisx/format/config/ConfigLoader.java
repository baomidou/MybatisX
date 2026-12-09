package com.baomidou.plugin.idea.mybatisx.format.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Loads and validates {@link SqlFormatterConfig} from YAML/JSON files or strings.
 */
public final class ConfigLoader {
    public static final String PROJECT_CONFIG_FILE_NAME = ".sqlformat";

    private ConfigLoader() {
    }

    public static SqlFormatterConfig load(Path path) throws IOException {
        if (path == null) {
            return SqlFormatterConfig.defaults();
        }
        String content = Files.readString(path, StandardCharsets.UTF_8);
        return loadAuto(content, path.getFileName().toString());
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
        SqlFormatterConfig base = globalBase == null ? SqlFormatterConfig.defaults() : globalBase.copy();
        if (content == null || content.isBlank()) {
            base.resolve();
            return base;
        }
        SqlFormatterConfig overlay = loadAuto(content, fileNameHint);
        SqlFormatterConfig merged = SqlFormatterConfig.merge(base, overlay);
        merged.resolve();
        return merged;
    }

    public static List<Path> discoverProjectConfigFiles(Path projectRoot, Path targetFile) {
        List<Path> found = new ArrayList<>();
        Path normalizedRoot = projectRoot != null ? projectRoot.toAbsolutePath().normalize() : null;
        if (normalizedRoot != null) {
            Path rootCfg = normalizedRoot.resolve(PROJECT_CONFIG_FILE_NAME);
            if (Files.isRegularFile(rootCfg)) {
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
                Path candidate = dir.resolve(PROJECT_CONFIG_FILE_NAME);
                if (Files.isRegularFile(candidate)) {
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

    public static SqlFormatterConfig loadFromYaml(String yamlContent) {
        Map<String, Object> root = StructuredConfigParser.parseYaml(yamlContent);
        return bindRoot(root);
    }

    public static SqlFormatterConfig loadFromJson(String jsonContent) {
        Map<String, Object> root = StructuredConfigParser.parseJson(jsonContent);
        return bindRoot(root);
    }

    public static SqlFormatterConfig loadAuto(String content, String fileNameHint) {
        Map<String, Object> root = StructuredConfigParser.parseAuto(content, fileNameHint);
        return bindRoot(root);
    }

    private static SqlFormatterConfig bindRoot(Map<String, Object> root) {
        SqlFormatterConfig config = new SqlFormatterConfig();
        if (root == null || root.isEmpty()) {
            return config;
        }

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
                dialects.put(dialectName, bindCustomDialect(body, "customDialects." + dialectName));
            }
            config.setCustomDialects(dialects);
        }

        Object styleRaw = root.get("style");
        if (styleRaw != null) {
            config.setStyle(bindStyle(asMap(styleRaw, "style")));
        }

        Object mybatisRaw = root.get("mybatis");
        if (mybatisRaw != null) {
            config.setMybatis(bindMybatis(asMap(mybatisRaw, "mybatis")));
        }

        // Validate immediately by attempting resolution
        config.resolve();
        return config;
    }

    private static CustomDialectConfig bindCustomDialect(Map<String, Object> map, String path) {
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
        if (map.containsKey("identifierQuote")) {
            custom.setIdentifierQuote(asString(map.get("identifierQuote"), path + ".identifierQuote"));
        }
        if (map.containsKey("stringQuote")) {
            custom.setStringQuote(asString(map.get("stringQuote"), path + ".stringQuote"));
        }
        return custom;
    }

    private static SqlFormatterConfig.StyleConfig bindStyle(Map<String, Object> map) {
        SqlFormatterConfig.StyleConfig style = new SqlFormatterConfig.StyleConfig();
        if (map.containsKey("preset")) {
            style.setPreset(StylePreset.fromString(asString(map.get("preset"), "style.preset"), StylePreset.STANDARD));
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
        if (map.containsKey("case")) {
            style.setCaseConfig(bindCase(asMap(map.get("case"), "style.case")));
        }
        if (map.containsKey("newlines")) {
            style.setNewlines(bindNewlines(asMap(map.get("newlines"), "style.newlines")));
        }
        if (map.containsKey("alignment")) {
            style.setAlignment(bindAlignment(asMap(map.get("alignment"), "style.alignment")));
        }
        if (map.containsKey("semicolon")) {
            style.setSemicolon(SemicolonMode.fromString(asString(map.get("semicolon"), "style.semicolon"), null));
        }
        return style;
    }

    private static SqlFormatterConfig.CaseConfig bindCase(Map<String, Object> map) {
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

    private static SqlFormatterConfig.NewlinesConfig bindNewlines(Map<String, Object> map) {
        SqlFormatterConfig.NewlinesConfig n = new SqlFormatterConfig.NewlinesConfig();
        if (map.containsKey("majorClauses")) {
            n.setMajorClauses(asBoolean(map.get("majorClauses"), "style.newlines.majorClauses"));
        }
        if (map.containsKey("selectColumns")) {
            n.setSelectColumns(SelectColumnsMode.fromString(asString(map.get("selectColumns"), "style.newlines.selectColumns"), null));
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
        return n;
    }

    private static SqlFormatterConfig.AlignmentConfig bindAlignment(Map<String, Object> map) {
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

    private static SqlFormatterConfig.MybatisConfig bindMybatis(Map<String, Object> map) {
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

    private static String describe(Object value) {
        return value == null ? "null" : value.getClass().getSimpleName();
    }
}
