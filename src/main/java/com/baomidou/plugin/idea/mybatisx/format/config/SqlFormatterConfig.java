package com.baomidou.plugin.idea.mybatisx.format.config;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Mutable root configuration model parsed from YAML/JSON or constructed programmatically,
 * together with {@link ResolvedFormatConfig} holding validated preset-merged defaults.
 */
public class SqlFormatterConfig {
    private String dialect = "ansi";
    private boolean dialectExplicit;
    private Map<String, CustomDialectConfig> customDialects = new LinkedHashMap<>();
    private StyleConfig style = new StyleConfig();
    private MybatisConfig mybatis = new MybatisConfig();

    public static SqlFormatterConfig defaults() {
        return new SqlFormatterConfig();
    }

    public static SqlFormatterConfig merge(SqlFormatterConfig base, SqlFormatterConfig override) {
        SqlFormatterConfig merged = base == null ? SqlFormatterConfig.defaults() : base.copy();
        if (override == null) {
            return merged;
        }
        if (override.isDialectExplicit() && override.getDialect() != null && !override.getDialect().isBlank()) {
            merged.setDialect(override.getDialect());
        }
        if (override.getCustomDialects() != null && !override.getCustomDialects().isEmpty()) {
            for (Map.Entry<String, CustomDialectConfig> entry : override.getCustomDialects().entrySet()) {
                if (entry.getKey() == null || entry.getKey().isBlank() || entry.getValue() == null) {
                    continue;
                }
                String key = entry.getKey().trim();
                String existingKey = findCaseInsensitiveKey(merged.customDialects, key);
                if (existingKey != null) {
                    CustomDialectConfig combined = merged.customDialects.get(existingKey).mergeWith(entry.getValue());
                    if (!existingKey.equals(key)) {
                        merged.customDialects.remove(existingKey);
                    }
                    merged.customDialects.put(key, combined);
                } else {
                    merged.customDialects.put(key, entry.getValue().mutableCopy());
                }
            }
        }
        if (override.getStyle() != null) {
            merged.getStyle().mergeFrom(override.getStyle());
        }
        if (override.getMybatis() != null) {
            merged.getMybatis().mergeFrom(override.getMybatis());
        }
        return merged;
    }

    private static String findCaseInsensitiveKey(Map<String, ?> map, String targetKey) {
        if (map.containsKey(targetKey)) {
            return targetKey;
        }
        for (String existing : map.keySet()) {
            if (existing != null && existing.equalsIgnoreCase(targetKey)) {
                return existing;
            }
        }
        return null;
    }

    public SqlFormatterConfig mergeWith(SqlFormatterConfig override) {
        return merge(this, override);
    }

    public SqlFormatterConfig copy() {
        SqlFormatterConfig copy = new SqlFormatterConfig();
        copy.dialect = this.dialect;
        copy.dialectExplicit = this.dialectExplicit;
        if (this.customDialects != null) {
            for (Map.Entry<String, CustomDialectConfig> entry : this.customDialects.entrySet()) {
                if (entry.getKey() != null && !entry.getKey().isBlank() && entry.getValue() != null) {
                    copy.customDialects.put(entry.getKey().trim(), entry.getValue().mutableCopy());
                }
            }
        }
        copy.style = this.style == null ? new StyleConfig() : this.style.copy();
        copy.mybatis = this.mybatis == null ? new MybatisConfig() : this.mybatis.copy();
        return copy;
    }

    public String getDialect() {
        return dialect;
    }

    public boolean isDialectExplicit() {
        return dialectExplicit;
    }

    public SqlFormatterConfig setDialect(String dialect) {
        this.dialect = (dialect == null || dialect.isBlank()) ? "ansi" : dialect.trim();
        this.dialectExplicit = dialect != null && !dialect.isBlank();
        return this;
    }

    public Map<String, CustomDialectConfig> getCustomDialects() {
        return customDialects;
    }

    public SqlFormatterConfig setCustomDialects(Map<String, CustomDialectConfig> customDialects) {
        this.customDialects = customDialects == null ? new LinkedHashMap<>() : new LinkedHashMap<>(customDialects);
        return this;
    }

    public SqlFormatterConfig putCustomDialect(String name, CustomDialectConfig config) {
        if (name != null && !name.isBlank() && config != null) {
            this.customDialects.put(name.trim(), config);
        }
        return this;
    }

    public StyleConfig getStyle() {
        return style;
    }

    public SqlFormatterConfig setStyle(StyleConfig style) {
        this.style = style == null ? new StyleConfig() : style;
        return this;
    }

    public MybatisConfig getMybatis() {
        return mybatis;
    }

    public SqlFormatterConfig setMybatis(MybatisConfig mybatis) {
        this.mybatis = mybatis == null ? new MybatisConfig() : mybatis;
        return this;
    }

    /**
     * Merges preset baselines with explicit user overrides and validates numeric bounds.
     */
    public ResolvedFormatConfig resolve() {
        StyleConfig effectiveStyle = this.style == null ? new StyleConfig() : this.style;
        StylePreset preset = effectiveStyle.getPreset() == null ? StylePreset.STANDARD : effectiveStyle.getPreset();

        Baseline baseline = Baseline.forPreset(preset);

        int indentSize = pick(effectiveStyle.getIndentSize(), baseline.indentSize);
        if (indentSize < 1 || indentSize > 16) {
            throw new ConfigValidationException("style.indentSize", "Must be between 1 and 16, got: " + indentSize);
        }

        boolean useTabs = pick(effectiveStyle.getUseTabs(), baseline.useTabs);
        int maxLineLength = pick(effectiveStyle.getMaxLineLength(), baseline.maxLineLength);
        if (maxLineLength < 20 || maxLineLength > 500) {
            throw new ConfigValidationException("style.maxLineLength", "Must be between 20 and 500, got: " + maxLineLength);
        }
        boolean preserveBlankLines = pick(effectiveStyle.getPreserveBlankLines(), false);

        CaseConfig c = effectiveStyle.getCaseConfig();
        CaseOption kwCase = pick(c == null ? null : c.getKeywords(), baseline.keywordCase);
        CaseOption fnCase = pick(c == null ? null : c.getFunctions(), baseline.functionCase);
        CaseOption dtCase = pick(c == null ? null : c.getDataTypes(), baseline.dataTypeCase);
        CaseOption idCase = pick(c == null ? null : c.getIdentifiers(), baseline.identifierCase);

        NewlinesConfig n = effectiveStyle.getNewlines();
        boolean majorClauses = pick(n == null ? null : n.getMajorClauses(), baseline.majorClauses);
        SelectColumnsMode selectColumns = pick(n == null ? null : n.getSelectColumns(), baseline.selectColumns);
        InsertWidthMode selectWidthMode = pick(n == null ? null : n.getSelectWidthMode(), baseline.selectWidthMode);
        int selectMaxLineLength = pick(n == null ? null : n.getSelectMaxLineLength(), baseline.selectMaxLineLength);
        if (selectMaxLineLength < 20 || selectMaxLineLength > 500) {
            throw new ConfigValidationException("style.newlines.selectMaxLineLength", "Must be between 20 and 500, got: " + selectMaxLineLength);
        }
        SelectColumnsMode insertColumns = pick(n == null ? null : n.getInsertColumns(), baseline.insertColumns);
        InsertWidthMode insertWidthMode = pick(n == null ? null : n.getInsertWidthMode(), baseline.insertWidthMode);
        int insertMaxLineLength = pick(n == null ? null : n.getInsertMaxLineLength(), baseline.insertMaxLineLength);
        if (insertMaxLineLength < 20 || insertMaxLineLength > 500) {
            throw new ConfigValidationException("style.newlines.insertMaxLineLength", "Must be between 20 and 500, got: " + insertMaxLineLength);
        }
        CommaPosition commaPosition = pick(n == null ? null : n.getCommaPosition(), baseline.commaPosition);
        boolean joinBreak = pick(n == null ? null : n.getJoinBreak(), baseline.joinBreak);
        boolean joinOnNewLine = pick(n == null ? null : n.getJoinOnNewLine(), baseline.joinOnNewLine);
        OperatorPosition logicalOperator = pick(n == null ? null : n.getLogicalOperator(), baseline.logicalOperator);
        boolean subqueryNewline = pick(n == null ? null : n.getSubqueryNewline(), baseline.subqueryNewline);
        SelectColumnsMode windowOverWrap = pick(n == null ? null : n.getWindowOverWrap(), baseline.windowOverWrap);
        SelectColumnsMode functionCallWrap = pick(n == null ? null : n.getFunctionCallWrap(), baseline.functionCallWrap);
        int functionCallMaxLength = pick(n == null ? null : n.getFunctionCallMaxLength(), baseline.functionCallMaxLength);
        if (functionCallMaxLength < 10 || functionCallMaxLength > 500) {
            throw new ConfigValidationException("style.newlines.functionCallMaxLength", "Must be between 10 and 500, got: " + functionCallMaxLength);
        }

        AlignmentConfig a = effectiveStyle.getAlignment();
        KeywordAlignment keywordAlignment = pick(a == null ? null : a.getKeywords(), baseline.keywordAlignment);
        boolean alignAliases = pick(a == null ? null : a.getAliases(), baseline.alignAliases);
        boolean alignOperators = pick(a == null ? null : a.getOperators(), baseline.alignOperators);
        ParenOpenAlignment parenOpenAlignment = pick(a == null ? null : a.getParenOpen(), baseline.parenOpenAlignment);
        ParenCloseAlignment parenCloseAlignment = pick(a == null ? null : a.getParenClose(), baseline.parenCloseAlignment);

        SemicolonMode semicolon = pick(effectiveStyle.getSemicolon(), baseline.semicolon);

        MybatisConfig mb = this.mybatis == null ? new MybatisConfig() : this.mybatis;
        boolean preservePlaceholders = pick(mb.getPreservePlaceholders(), true);
        boolean formatDynamicTags = pick(mb.getFormatDynamicTags(), true);
        DynamicTagAlignment dynamicTagAlignment = pick(mb.getDynamicTagAlignment(), DynamicTagAlignment.WITH_SQL);
        DynamicTagBodyIndent branchTagBodyIndent = pick(mb.getBranchTagBodyIndent(), DynamicTagBodyIndent.INDENT);
        DynamicTagBodyIndent containerTagBodyIndent = pick(mb.getContainerTagBodyIndent(), DynamicTagBodyIndent.INDENT);
        boolean formatAnnotationSql = pick(mb.getFormatAnnotationSql(), true);
        AnnotationSqlStyle annotationSqlStyle = pick(mb.getAnnotationSqlStyle(), AnnotationSqlStyle.PRESERVE);

        Map<String, CustomDialectConfig> customCopy = new LinkedHashMap<>();
        if (this.customDialects != null) {
            for (Map.Entry<String, CustomDialectConfig> entry : this.customDialects.entrySet()) {
                if (entry.getKey() != null && !entry.getKey().isBlank() && entry.getValue() != null) {
                    customCopy.put(entry.getKey().trim(), entry.getValue().copy());
                }
            }
        }
        validateCustomDialects(customCopy);

        return new ResolvedFormatConfig(
            this.dialect == null || this.dialect.isBlank() ? "ansi" : this.dialect.trim(),
            Collections.unmodifiableMap(customCopy),
            preset,
            indentSize,
            useTabs,
            maxLineLength,
            preserveBlankLines,
            kwCase,
            fnCase,
            dtCase,
            idCase,
            majorClauses,
            selectColumns,
            selectWidthMode,
            selectMaxLineLength,
            insertColumns,
            insertWidthMode,
            insertMaxLineLength,
            commaPosition,
            joinBreak,
            joinOnNewLine,
            logicalOperator,
            subqueryNewline,
            windowOverWrap,
            functionCallWrap,
            functionCallMaxLength,
            keywordAlignment,
            alignAliases,
            alignOperators,
            parenOpenAlignment,
            parenCloseAlignment,
            semicolon,
            preservePlaceholders,
            formatDynamicTags,
            dynamicTagAlignment,
            branchTagBodyIndent,
            containerTagBodyIndent,
            formatAnnotationSql,
            annotationSqlStyle
        );
    }

    public static ResolvedFormatConfig presetDefaults(StylePreset preset) {
        SqlFormatterConfig tmp = new SqlFormatterConfig();
        tmp.getStyle().setPreset(preset == null ? StylePreset.STANDARD : preset);
        return tmp.resolve();
    }

    public String toYaml() {
        ResolvedFormatConfig resolved = resolve();
        StringBuilder sb = new StringBuilder();
        sb.append("dialect: ").append(yamlScalar(resolved.getDialect())).append('\n');
        if (!resolved.getCustomDialects().isEmpty()) {
            sb.append("customDialects:\n");
            for (Map.Entry<String, CustomDialectConfig> entry : resolved.getCustomDialects().entrySet()) {
                CustomDialectConfig cd = entry.getValue();
                sb.append("  ").append(yamlScalar(entry.getKey())).append(":\n");
                if (cd.getExtendsDialect() != null && !cd.getExtendsDialect().isBlank()) {
                    sb.append("    extends: ").append(yamlScalar(cd.getExtendsDialect())).append('\n');
                }
                if (cd.getExtraKeywords() != null && !cd.getExtraKeywords().isEmpty()) {
                    sb.append("    extraKeywords:\n");
                    for (String kw : cd.getExtraKeywords()) {
                        sb.append("      - ").append(yamlScalar(kw)).append('\n');
                    }
                }
                if (cd.getExtraFunctions() != null && !cd.getExtraFunctions().isEmpty()) {
                    sb.append("    extraFunctions:\n");
                    for (String fn : cd.getExtraFunctions()) {
                        sb.append("      - ").append(yamlScalar(fn)).append('\n');
                    }
                }
                if (cd.getExtraDataTypes() != null && !cd.getExtraDataTypes().isEmpty()) {
                    sb.append("    extraDataTypes:\n");
                    for (String dt : cd.getExtraDataTypes()) {
                        sb.append("      - ").append(yamlScalar(dt)).append('\n');
                    }
                }
                if (cd.getIdentifierQuote() != null && !cd.getIdentifierQuote().isBlank()) {
                    sb.append("    identifierQuote: ").append(yamlScalar(cd.getIdentifierQuote())).append('\n');
                }
                if (cd.getStringQuote() != null && !cd.getStringQuote().isBlank()) {
                    sb.append("    stringQuote: ").append(yamlScalar(cd.getStringQuote())).append('\n');
                }
                if (cd.getSupportsDollarQuotedStrings() != null) {
                    sb.append("    supportsDollarQuotedStrings: ").append(cd.getSupportsDollarQuotedStrings()).append('\n');
                }
                if (cd.getSupportsHashLineComment() != null) {
                    sb.append("    supportsHashLineComment: ").append(cd.getSupportsHashLineComment()).append('\n');
                }
            }
        }
        sb.append("style:\n");
        sb.append("  preset: ").append(resolved.getPreset().name().toLowerCase(Locale.ROOT)).append('\n');
        sb.append("  indentSize: ").append(resolved.getIndentSize()).append('\n');
        sb.append("  useTabs: ").append(resolved.isUseTabs()).append('\n');
        sb.append("  maxLineLength: ").append(resolved.getMaxLineLength()).append('\n');
        sb.append("  preserveBlankLines: ").append(resolved.isPreserveBlankLines()).append('\n');
        sb.append("  case:\n");
        sb.append("    keywords: ").append(resolved.getKeywordCase().name().toLowerCase(Locale.ROOT)).append('\n');
        sb.append("    functions: ").append(resolved.getFunctionCase().name().toLowerCase(Locale.ROOT)).append('\n');
        sb.append("    dataTypes: ").append(resolved.getDataTypeCase().name().toLowerCase(Locale.ROOT)).append('\n');
        sb.append("    identifiers: ").append(resolved.getIdentifierCase().name().toLowerCase(Locale.ROOT)).append('\n');
        sb.append("  newlines:\n");
        sb.append("    majorClauses: ").append(resolved.isMajorClauses()).append('\n');
        sb.append("    selectColumns: ").append(resolved.getSelectColumns().name().toLowerCase(Locale.ROOT)).append('\n');
        sb.append("    selectWidthMode: ").append(resolved.getSelectWidthMode().name().toLowerCase(Locale.ROOT)).append('\n');
        sb.append("    selectMaxLineLength: ").append(resolved.getSelectMaxLineLength()).append('\n');
        sb.append("    insertColumns: ").append(resolved.getInsertColumns().name().toLowerCase(Locale.ROOT)).append('\n');
        sb.append("    insertWidthMode: ").append(resolved.getInsertWidthMode().name().toLowerCase(Locale.ROOT)).append('\n');
        sb.append("    insertMaxLineLength: ").append(resolved.getInsertMaxLineLength()).append('\n');
        sb.append("    commaPosition: ").append(resolved.getCommaPosition().name().toLowerCase(Locale.ROOT)).append('\n');
        sb.append("    joinBreak: ").append(resolved.isJoinBreak()).append('\n');
        sb.append("    joinOnNewLine: ").append(resolved.isJoinOnNewLine()).append('\n');
        sb.append("    logicalOperator: ").append(resolved.getLogicalOperator().name().toLowerCase(Locale.ROOT)).append('\n');
        sb.append("    subqueryNewline: ").append(resolved.isSubqueryNewline()).append('\n');
        sb.append("    windowOverWrap: ").append(resolved.getWindowOverWrap().name().toLowerCase(Locale.ROOT)).append('\n');
        sb.append("    functionCallWrap: ").append(resolved.getFunctionCallWrap().name().toLowerCase(Locale.ROOT)).append('\n');
        sb.append("    functionCallMaxLength: ").append(resolved.getFunctionCallMaxLength()).append('\n');
        sb.append("  alignment:\n");
        sb.append("    keywords: ").append(resolved.getKeywordAlignment().name().toLowerCase(Locale.ROOT)).append('\n');
        sb.append("    aliases: ").append(resolved.isAlignAliases()).append('\n');
        sb.append("    operators: ").append(resolved.isAlignOperators()).append('\n');
        sb.append("    parenOpen: ").append(resolved.getParenOpenAlignment().name().toLowerCase(Locale.ROOT)).append('\n');
        sb.append("    parenClose: ").append(resolved.getParenCloseAlignment().name().toLowerCase(Locale.ROOT)).append('\n');
        sb.append("  semicolon: ").append(resolved.getSemicolon().name().toLowerCase(Locale.ROOT)).append('\n');
        sb.append("mybatis:\n");
        sb.append("  preservePlaceholders: ").append(resolved.isPreservePlaceholders()).append('\n');
        sb.append("  formatDynamicTags: ").append(resolved.isFormatDynamicTags()).append('\n');
        sb.append("  dynamicTagAlignment: ").append(resolved.getDynamicTagAlignment().name().toLowerCase(Locale.ROOT)).append('\n');
        sb.append("  branchTagBodyIndent: ").append(resolved.getBranchTagBodyIndent().name().toLowerCase(Locale.ROOT)).append('\n');
        sb.append("  containerTagBodyIndent: ").append(resolved.getContainerTagBodyIndent().name().toLowerCase(Locale.ROOT)).append('\n');
        sb.append("  formatAnnotationSql: ").append(resolved.isFormatAnnotationSql()).append('\n');
        sb.append("  annotationSqlStyle: ").append(resolved.getAnnotationSqlStyle().name().toLowerCase(Locale.ROOT)).append('\n');
        return sb.toString();
    }

    private static void validateCustomDialects(Map<String, CustomDialectConfig> customDialects) {
        for (Map.Entry<String, CustomDialectConfig> entry : customDialects.entrySet()) {
            String name = entry.getKey();
            CustomDialectConfig cfg = entry.getValue();
            validateQuoteChar(name, "identifierQuote", cfg.getIdentifierQuote());
            validateQuoteChar(name, "stringQuote", cfg.getStringQuote());

            java.util.Set<String> visited = new java.util.HashSet<>();
            String current = name.toLowerCase(Locale.ROOT);
            visited.add(current);
            CustomDialectConfig cursor = cfg;
            while (cursor != null && cursor.getExtendsDialect() != null && !cursor.getExtendsDialect().isBlank()) {
                String parent = cursor.getExtendsDialect().trim().toLowerCase(Locale.ROOT);
                if (!visited.add(parent)) {
                    throw new ConfigValidationException(
                        "customDialects." + name + ".extends",
                        "Circular dialect inheritance detected involving: " + cursor.getExtendsDialect()
                    );
                }
                cursor = customDialects.get(parent);
                if (cursor == null) {
                    for (Map.Entry<String, CustomDialectConfig> candidate : customDialects.entrySet()) {
                        if (candidate.getKey().equalsIgnoreCase(parent)) {
                            cursor = candidate.getValue();
                            break;
                        }
                    }
                }
            }
        }
    }

    private static void validateQuoteChar(String dialectName, String field, String quote) {
        if (quote == null || quote.isEmpty()) {
            return;
        }
        boolean validBracketPair = "identifierQuote".equals(field) && "[]".equals(quote);
        if (!validBracketPair && (quote.length() != 1 || Character.isWhitespace(quote.charAt(0)))) {
            throw new ConfigValidationException(
                "customDialects." + dialectName + "." + field,
                "Quote must be a single non-whitespace character (or [] for identifierQuote), got: '" + quote + "'"
            );
        }
    }

    private static String yamlScalar(String value) {
        if (value == null) {
            return "null";
        }
        String lower = value.toLowerCase(Locale.ROOT);
        boolean reservedOrNumeric = "true".equals(lower)
            || "false".equals(lower)
            || "null".equals(lower)
            || "yes".equals(lower)
            || "no".equals(lower)
            || "on".equals(lower)
            || "off".equals(lower)
            || "~".equals(value)
            || value.matches("[-+]?(?:\\d+(?:\\.\\d*)?|\\.\\d+)(?:[eE][-+]?\\d+)?")
            || value.matches("0[xXoObB][0-9a-fA-F_]+");
        if (value.isEmpty()
            || reservedOrNumeric
            || value.contains(":")
            || value.contains("#")
            || value.contains("'")
            || value.contains("\"")
            || value.contains("`")
            || value.contains("[")
            || value.contains("]")
            || value.contains("{")
            || value.contains("}")
            || Character.isWhitespace(value.charAt(0))
            || Character.isWhitespace(value.charAt(value.length() - 1))) {
            return "'" + value.replace("'", "''") + "'";
        }
        return value;
    }

    private static <T> T pick(T overrideValue, T fallback) {
        return overrideValue != null ? overrideValue : fallback;
    }

    private static final class Baseline {
        final int indentSize;
        final boolean useTabs;
        final int maxLineLength;
        final CaseOption keywordCase;
        final CaseOption functionCase;
        final CaseOption dataTypeCase;
        final CaseOption identifierCase;
        final boolean majorClauses;
        final SelectColumnsMode selectColumns;
        final InsertWidthMode selectWidthMode;
        final int selectMaxLineLength;
        final SelectColumnsMode insertColumns;
        final InsertWidthMode insertWidthMode;
        final int insertMaxLineLength;
        final CommaPosition commaPosition;
        final boolean joinBreak;
        final boolean joinOnNewLine;
        final OperatorPosition logicalOperator;
        final boolean subqueryNewline;
        final SelectColumnsMode windowOverWrap;
        final SelectColumnsMode functionCallWrap;
        final int functionCallMaxLength;
        final KeywordAlignment keywordAlignment;
        final boolean alignAliases;
        final boolean alignOperators;
        final ParenOpenAlignment parenOpenAlignment;
        final ParenCloseAlignment parenCloseAlignment;
        final SemicolonMode semicolon;

        private Baseline(int indentSize, boolean useTabs, int maxLineLength,
                         CaseOption keywordCase, CaseOption functionCase,
                         CaseOption dataTypeCase, CaseOption identifierCase,
                         boolean majorClauses, SelectColumnsMode selectColumns,
                         InsertWidthMode selectWidthMode, int selectMaxLineLength,
                         SelectColumnsMode insertColumns,
                         InsertWidthMode insertWidthMode, int insertMaxLineLength,
                         CommaPosition commaPosition, boolean joinBreak,
                         boolean joinOnNewLine, OperatorPosition logicalOperator,
                         boolean subqueryNewline, SelectColumnsMode windowOverWrap,
                         SelectColumnsMode functionCallWrap, int functionCallMaxLength,
                         KeywordAlignment keywordAlignment,
                         boolean alignAliases, boolean alignOperators,
                         ParenOpenAlignment parenOpenAlignment,
                         ParenCloseAlignment parenCloseAlignment,
                         SemicolonMode semicolon) {
            this.indentSize = indentSize;
            this.useTabs = useTabs;
            this.maxLineLength = maxLineLength;
            this.keywordCase = keywordCase;
            this.functionCase = functionCase;
            this.dataTypeCase = dataTypeCase;
            this.identifierCase = identifierCase;
            this.majorClauses = majorClauses;
            this.selectColumns = selectColumns;
            this.selectWidthMode = selectWidthMode;
            this.selectMaxLineLength = selectMaxLineLength;
            this.insertColumns = insertColumns;
            this.insertWidthMode = insertWidthMode;
            this.insertMaxLineLength = insertMaxLineLength;
            this.commaPosition = commaPosition;
            this.joinBreak = joinBreak;
            this.joinOnNewLine = joinOnNewLine;
            this.logicalOperator = logicalOperator;
            this.subqueryNewline = subqueryNewline;
            this.windowOverWrap = windowOverWrap;
            this.functionCallWrap = functionCallWrap;
            this.functionCallMaxLength = functionCallMaxLength;
            this.keywordAlignment = keywordAlignment;
            this.alignAliases = alignAliases;
            this.alignOperators = alignOperators;
            this.parenOpenAlignment = parenOpenAlignment;
            this.parenCloseAlignment = parenCloseAlignment;
            this.semicolon = semicolon;
        }

        static Baseline forPreset(StylePreset preset) {
            return switch (preset) {
                case COMPACT -> new Baseline(
                    2, false, 120,
                    CaseOption.UPPER, CaseOption.UPPER, CaseOption.UPPER, CaseOption.PRESERVE,
                    true, SelectColumnsMode.AUTO, InsertWidthMode.ADAPTIVE, 120, SelectColumnsMode.AUTO, InsertWidthMode.ADAPTIVE, 120, CommaPosition.AFTER,
                    true, false, OperatorPosition.AFTER, false, SelectColumnsMode.NEVER,
                    SelectColumnsMode.AUTO, 40,
                    KeywordAlignment.NONE, false, false, ParenOpenAlignment.LINE_START_INDENT, ParenCloseAlignment.LINE_START, SemicolonMode.PRESERVE
                );
                case ALIGNED -> new Baseline(
                    4, false, 100,
                    CaseOption.UPPER, CaseOption.UPPER, CaseOption.UPPER, CaseOption.PRESERVE,
                    true, SelectColumnsMode.ALWAYS, InsertWidthMode.ADAPTIVE, 100, SelectColumnsMode.AUTO, InsertWidthMode.ADAPTIVE, 100, CommaPosition.BEFORE,
                    true, true, OperatorPosition.BEFORE, true, SelectColumnsMode.NEVER,
                    SelectColumnsMode.AUTO, 40,
                    KeywordAlignment.RIGHT, true, true, ParenOpenAlignment.LINE_START_INDENT, ParenCloseAlignment.LINE_START, SemicolonMode.PRESERVE
                );
                case STANDARD -> new Baseline(
                    4, false, 100,
                    CaseOption.UPPER, CaseOption.UPPER, CaseOption.UPPER, CaseOption.PRESERVE,
                    true, SelectColumnsMode.ALWAYS, InsertWidthMode.ADAPTIVE, 100, SelectColumnsMode.AUTO, InsertWidthMode.ADAPTIVE, 100, CommaPosition.AFTER,
                    true, false, OperatorPosition.BEFORE, true, SelectColumnsMode.NEVER,
                    SelectColumnsMode.AUTO, 40,
                    KeywordAlignment.NONE, false, false, ParenOpenAlignment.LINE_START_INDENT, ParenCloseAlignment.LINE_START, SemicolonMode.PRESERVE
                );
            };
        }
    }

    public static class StyleConfig {
        private StylePreset preset = StylePreset.STANDARD;
        private boolean presetExplicit;
        private Integer indentSize;
        private Boolean useTabs;
        private Integer maxLineLength;
        private Boolean preserveBlankLines;
        private CaseConfig caseConfig = new CaseConfig();
        private NewlinesConfig newlines = new NewlinesConfig();
        private AlignmentConfig alignment = new AlignmentConfig();
        private SemicolonMode semicolon;

        public StylePreset getPreset() {
            return preset;
        }

        public boolean isPresetExplicit() {
            return presetExplicit;
        }

        public StyleConfig setPreset(StylePreset preset) {
            this.preset = preset == null ? StylePreset.STANDARD : preset;
            this.presetExplicit = preset != null;
            return this;
        }

        public void mergeFrom(StyleConfig override) {
            if (override == null) {
                return;
            }
            if (override.presetExplicit && override.preset != null) {
                this.setPreset(override.preset);
            }
            if (override.indentSize != null) {
                this.indentSize = override.indentSize;
            }
            if (override.useTabs != null) {
                this.useTabs = override.useTabs;
            }
            if (override.maxLineLength != null) {
                this.maxLineLength = override.maxLineLength;
            }
            if (override.preserveBlankLines != null) {
                this.preserveBlankLines = override.preserveBlankLines;
            }
            if (override.caseConfig != null) {
                if (this.caseConfig == null) {
                    this.caseConfig = new CaseConfig();
                }
                this.caseConfig.mergeFrom(override.caseConfig);
            }
            if (override.newlines != null) {
                if (this.newlines == null) {
                    this.newlines = new NewlinesConfig();
                }
                this.newlines.mergeFrom(override.newlines);
            }
            if (override.alignment != null) {
                if (this.alignment == null) {
                    this.alignment = new AlignmentConfig();
                }
                this.alignment.mergeFrom(override.alignment);
            }
            if (override.semicolon != null) {
                this.semicolon = override.semicolon;
            }
        }

        public StyleConfig copy() {
            StyleConfig copy = new StyleConfig();
            copy.preset = this.preset;
            copy.presetExplicit = this.presetExplicit;
            copy.indentSize = this.indentSize;
            copy.useTabs = this.useTabs;
            copy.maxLineLength = this.maxLineLength;
            copy.preserveBlankLines = this.preserveBlankLines;
            copy.caseConfig = this.caseConfig == null ? new CaseConfig() : this.caseConfig.copy();
            copy.newlines = this.newlines == null ? new NewlinesConfig() : this.newlines.copy();
            copy.alignment = this.alignment == null ? new AlignmentConfig() : this.alignment.copy();
            copy.semicolon = this.semicolon;
            return copy;
        }

        public Integer getIndentSize() {
            return indentSize;
        }

        public StyleConfig setIndentSize(Integer indentSize) {
            this.indentSize = indentSize;
            return this;
        }

        public Boolean getUseTabs() {
            return useTabs;
        }

        public StyleConfig setUseTabs(Boolean useTabs) {
            this.useTabs = useTabs;
            return this;
        }

        public Integer getMaxLineLength() {
            return maxLineLength;
        }

        public StyleConfig setMaxLineLength(Integer maxLineLength) {
            this.maxLineLength = maxLineLength;
            return this;
        }

        public Boolean getPreserveBlankLines() {
            return preserveBlankLines;
        }

        public StyleConfig setPreserveBlankLines(Boolean preserveBlankLines) {
            this.preserveBlankLines = preserveBlankLines;
            return this;
        }

        public CaseConfig getCaseConfig() {
            return caseConfig;
        }

        public StyleConfig setCaseConfig(CaseConfig caseConfig) {
            this.caseConfig = caseConfig == null ? new CaseConfig() : caseConfig;
            return this;
        }

        public NewlinesConfig getNewlines() {
            return newlines;
        }

        public StyleConfig setNewlines(NewlinesConfig newlines) {
            this.newlines = newlines == null ? new NewlinesConfig() : newlines;
            return this;
        }

        public AlignmentConfig getAlignment() {
            return alignment;
        }

        public StyleConfig setAlignment(AlignmentConfig alignment) {
            this.alignment = alignment == null ? new AlignmentConfig() : alignment;
            return this;
        }

        public SemicolonMode getSemicolon() {
            return semicolon;
        }

        public StyleConfig setSemicolon(SemicolonMode semicolon) {
            this.semicolon = semicolon;
            return this;
        }
    }

    public static class CaseConfig {
        private CaseOption keywords;
        private CaseOption functions;
        private CaseOption dataTypes;
        private CaseOption identifiers;

        public CaseOption getKeywords() {
            return keywords;
        }

        public CaseConfig setKeywords(CaseOption keywords) {
            this.keywords = keywords;
            return this;
        }

        public CaseOption getFunctions() {
            return functions;
        }

        public CaseConfig setFunctions(CaseOption functions) {
            this.functions = functions;
            return this;
        }

        public CaseOption getDataTypes() {
            return dataTypes;
        }

        public CaseConfig setDataTypes(CaseOption dataTypes) {
            this.dataTypes = dataTypes;
            return this;
        }

        public CaseOption getIdentifiers() {
            return identifiers;
        }

        public CaseConfig setIdentifiers(CaseOption identifiers) {
            this.identifiers = identifiers;
            return this;
        }

        public void mergeFrom(CaseConfig override) {
            if (override == null) return;
            if (override.keywords != null) this.keywords = override.keywords;
            if (override.functions != null) this.functions = override.functions;
            if (override.dataTypes != null) this.dataTypes = override.dataTypes;
            if (override.identifiers != null) this.identifiers = override.identifiers;
        }

        public CaseConfig copy() {
            CaseConfig copy = new CaseConfig();
            copy.keywords = this.keywords;
            copy.functions = this.functions;
            copy.dataTypes = this.dataTypes;
            copy.identifiers = this.identifiers;
            return copy;
        }
    }

    public static class NewlinesConfig {
        private Boolean majorClauses;
        private SelectColumnsMode selectColumns;
        private InsertWidthMode selectWidthMode;
        private Integer selectMaxLineLength;
        private SelectColumnsMode insertColumns;
        private InsertWidthMode insertWidthMode;
        private Integer insertMaxLineLength;
        private CommaPosition commaPosition;
        private Boolean joinBreak;
        private Boolean joinOnNewLine;
        private OperatorPosition logicalOperator;
        private Boolean subqueryNewline;
        private SelectColumnsMode windowOverWrap;
        private SelectColumnsMode functionCallWrap;
        private Integer functionCallMaxLength;

        public Boolean getMajorClauses() {
            return majorClauses;
        }

        public NewlinesConfig setMajorClauses(Boolean majorClauses) {
            this.majorClauses = majorClauses;
            return this;
        }

        public SelectColumnsMode getSelectColumns() {
            return selectColumns;
        }

        public NewlinesConfig setSelectColumns(SelectColumnsMode selectColumns) {
            this.selectColumns = selectColumns;
            return this;
        }

        public InsertWidthMode getSelectWidthMode() {
            return selectWidthMode;
        }

        public NewlinesConfig setSelectWidthMode(InsertWidthMode selectWidthMode) {
            this.selectWidthMode = selectWidthMode;
            return this;
        }

        public Integer getSelectMaxLineLength() {
            return selectMaxLineLength;
        }

        public NewlinesConfig setSelectMaxLineLength(Integer selectMaxLineLength) {
            this.selectMaxLineLength = selectMaxLineLength;
            return this;
        }

        public SelectColumnsMode getInsertColumns() {
            return insertColumns;
        }

        public NewlinesConfig setInsertColumns(SelectColumnsMode insertColumns) {
            this.insertColumns = insertColumns;
            return this;
        }

        public InsertWidthMode getInsertWidthMode() {
            return insertWidthMode;
        }

        public NewlinesConfig setInsertWidthMode(InsertWidthMode insertWidthMode) {
            this.insertWidthMode = insertWidthMode;
            return this;
        }

        public Integer getInsertMaxLineLength() {
            return insertMaxLineLength;
        }

        public NewlinesConfig setInsertMaxLineLength(Integer insertMaxLineLength) {
            this.insertMaxLineLength = insertMaxLineLength;
            return this;
        }

        public CommaPosition getCommaPosition() {
            return commaPosition;
        }

        public NewlinesConfig setCommaPosition(CommaPosition commaPosition) {
            this.commaPosition = commaPosition;
            return this;
        }

        public Boolean getJoinBreak() {
            return joinBreak;
        }

        public NewlinesConfig setJoinBreak(Boolean joinBreak) {
            this.joinBreak = joinBreak;
            return this;
        }

        public Boolean getJoinOnNewLine() {
            return joinOnNewLine;
        }

        public NewlinesConfig setJoinOnNewLine(Boolean joinOnNewLine) {
            this.joinOnNewLine = joinOnNewLine;
            return this;
        }

        public OperatorPosition getLogicalOperator() {
            return logicalOperator;
        }

        public NewlinesConfig setLogicalOperator(OperatorPosition logicalOperator) {
            this.logicalOperator = logicalOperator;
            return this;
        }

        public Boolean getSubqueryNewline() {
            return subqueryNewline;
        }

        public NewlinesConfig setSubqueryNewline(Boolean subqueryNewline) {
            this.subqueryNewline = subqueryNewline;
            return this;
        }

        public SelectColumnsMode getWindowOverWrap() {
            return windowOverWrap;
        }

        public NewlinesConfig setWindowOverWrap(SelectColumnsMode windowOverWrap) {
            this.windowOverWrap = windowOverWrap;
            return this;
        }

        public SelectColumnsMode getFunctionCallWrap() {
            return functionCallWrap;
        }

        public NewlinesConfig setFunctionCallWrap(SelectColumnsMode functionCallWrap) {
            this.functionCallWrap = functionCallWrap;
            return this;
        }

        public Integer getFunctionCallMaxLength() {
            return functionCallMaxLength;
        }

        public NewlinesConfig setFunctionCallMaxLength(Integer functionCallMaxLength) {
            this.functionCallMaxLength = functionCallMaxLength;
            return this;
        }

        public void mergeFrom(NewlinesConfig override) {
            if (override == null) return;
            if (override.majorClauses != null) this.majorClauses = override.majorClauses;
            if (override.selectColumns != null) this.selectColumns = override.selectColumns;
            if (override.selectWidthMode != null) this.selectWidthMode = override.selectWidthMode;
            if (override.selectMaxLineLength != null) this.selectMaxLineLength = override.selectMaxLineLength;
            if (override.insertColumns != null) this.insertColumns = override.insertColumns;
            if (override.insertWidthMode != null) this.insertWidthMode = override.insertWidthMode;
            if (override.insertMaxLineLength != null) this.insertMaxLineLength = override.insertMaxLineLength;
            if (override.commaPosition != null) this.commaPosition = override.commaPosition;
            if (override.joinBreak != null) this.joinBreak = override.joinBreak;
            if (override.joinOnNewLine != null) this.joinOnNewLine = override.joinOnNewLine;
            if (override.logicalOperator != null) this.logicalOperator = override.logicalOperator;
            if (override.subqueryNewline != null) this.subqueryNewline = override.subqueryNewline;
            if (override.windowOverWrap != null) this.windowOverWrap = override.windowOverWrap;
            if (override.functionCallWrap != null) this.functionCallWrap = override.functionCallWrap;
            if (override.functionCallMaxLength != null) this.functionCallMaxLength = override.functionCallMaxLength;
        }

        public NewlinesConfig copy() {
            NewlinesConfig copy = new NewlinesConfig();
            copy.majorClauses = this.majorClauses;
            copy.selectColumns = this.selectColumns;
            copy.selectWidthMode = this.selectWidthMode;
            copy.selectMaxLineLength = this.selectMaxLineLength;
            copy.insertColumns = this.insertColumns;
            copy.insertWidthMode = this.insertWidthMode;
            copy.insertMaxLineLength = this.insertMaxLineLength;
            copy.commaPosition = this.commaPosition;
            copy.joinBreak = this.joinBreak;
            copy.joinOnNewLine = this.joinOnNewLine;
            copy.logicalOperator = this.logicalOperator;
            copy.subqueryNewline = this.subqueryNewline;
            copy.windowOverWrap = this.windowOverWrap;
            copy.functionCallWrap = this.functionCallWrap;
            copy.functionCallMaxLength = this.functionCallMaxLength;
            return copy;
        }
    }

    public static class AlignmentConfig {
        private KeywordAlignment keywords;
        private Boolean aliases;
        private Boolean operators;
        private ParenOpenAlignment parenOpen;
        private ParenCloseAlignment parenClose;

        public KeywordAlignment getKeywords() {
            return keywords;
        }

        public AlignmentConfig setKeywords(KeywordAlignment keywords) {
            this.keywords = keywords;
            return this;
        }

        public Boolean getAliases() {
            return aliases;
        }

        public AlignmentConfig setAliases(Boolean aliases) {
            this.aliases = aliases;
            return this;
        }

        public Boolean getOperators() {
            return operators;
        }

        public AlignmentConfig setOperators(Boolean operators) {
            this.operators = operators;
            return this;
        }

        public ParenOpenAlignment getParenOpen() {
            return parenOpen;
        }

        public AlignmentConfig setParenOpen(ParenOpenAlignment parenOpen) {
            this.parenOpen = parenOpen;
            return this;
        }

        public ParenCloseAlignment getParenClose() {
            return parenClose;
        }

        public AlignmentConfig setParenClose(ParenCloseAlignment parenClose) {
            this.parenClose = parenClose;
            return this;
        }

        public void mergeFrom(AlignmentConfig override) {
            if (override == null) return;
            if (override.keywords != null) this.keywords = override.keywords;
            if (override.aliases != null) this.aliases = override.aliases;
            if (override.operators != null) this.operators = override.operators;
            if (override.parenOpen != null) this.parenOpen = override.parenOpen;
            if (override.parenClose != null) this.parenClose = override.parenClose;
        }

        public AlignmentConfig copy() {
            AlignmentConfig copy = new AlignmentConfig();
            copy.keywords = this.keywords;
            copy.aliases = this.aliases;
            copy.operators = this.operators;
            copy.parenOpen = this.parenOpen;
            copy.parenClose = this.parenClose;
            return copy;
        }
    }

    public static class MybatisConfig {
        private Boolean preservePlaceholders;
        private Boolean formatDynamicTags;
        private DynamicTagAlignment dynamicTagAlignment;
        private DynamicTagBodyIndent branchTagBodyIndent;
        private DynamicTagBodyIndent containerTagBodyIndent;
        private Boolean formatAnnotationSql;
        private AnnotationSqlStyle annotationSqlStyle;

        public Boolean getPreservePlaceholders() {
            return preservePlaceholders;
        }

        public MybatisConfig setPreservePlaceholders(Boolean preservePlaceholders) {
            this.preservePlaceholders = preservePlaceholders;
            return this;
        }

        public Boolean getFormatDynamicTags() {
            return formatDynamicTags;
        }

        public MybatisConfig setFormatDynamicTags(Boolean formatDynamicTags) {
            this.formatDynamicTags = formatDynamicTags;
            return this;
        }

        public DynamicTagAlignment getDynamicTagAlignment() {
            return dynamicTagAlignment;
        }

        public MybatisConfig setDynamicTagAlignment(DynamicTagAlignment dynamicTagAlignment) {
            this.dynamicTagAlignment = dynamicTagAlignment;
            return this;
        }

        public DynamicTagBodyIndent getBranchTagBodyIndent() {
            return branchTagBodyIndent;
        }

        public MybatisConfig setBranchTagBodyIndent(DynamicTagBodyIndent branchTagBodyIndent) {
            this.branchTagBodyIndent = branchTagBodyIndent;
            return this;
        }

        public DynamicTagBodyIndent getContainerTagBodyIndent() {
            return containerTagBodyIndent;
        }

        public MybatisConfig setContainerTagBodyIndent(DynamicTagBodyIndent containerTagBodyIndent) {
            this.containerTagBodyIndent = containerTagBodyIndent;
            return this;
        }

        public Boolean getFormatAnnotationSql() {
            return formatAnnotationSql;
        }

        public MybatisConfig setFormatAnnotationSql(Boolean formatAnnotationSql) {
            this.formatAnnotationSql = formatAnnotationSql;
            return this;
        }

        public AnnotationSqlStyle getAnnotationSqlStyle() {
            return annotationSqlStyle;
        }

        public MybatisConfig setAnnotationSqlStyle(AnnotationSqlStyle annotationSqlStyle) {
            this.annotationSqlStyle = annotationSqlStyle;
            return this;
        }

        public void mergeFrom(MybatisConfig override) {
            if (override == null) return;
            if (override.preservePlaceholders != null) this.preservePlaceholders = override.preservePlaceholders;
            if (override.formatDynamicTags != null) this.formatDynamicTags = override.formatDynamicTags;
            if (override.dynamicTagAlignment != null) this.dynamicTagAlignment = override.dynamicTagAlignment;
            if (override.branchTagBodyIndent != null) this.branchTagBodyIndent = override.branchTagBodyIndent;
            if (override.containerTagBodyIndent != null) this.containerTagBodyIndent = override.containerTagBodyIndent;
            if (override.formatAnnotationSql != null) this.formatAnnotationSql = override.formatAnnotationSql;
            if (override.annotationSqlStyle != null) this.annotationSqlStyle = override.annotationSqlStyle;
        }

        public MybatisConfig copy() {
            MybatisConfig copy = new MybatisConfig();
            copy.preservePlaceholders = this.preservePlaceholders;
            copy.formatDynamicTags = this.formatDynamicTags;
            copy.dynamicTagAlignment = this.dynamicTagAlignment;
            copy.branchTagBodyIndent = this.branchTagBodyIndent;
            copy.containerTagBodyIndent = this.containerTagBodyIndent;
            copy.formatAnnotationSql = this.formatAnnotationSql;
            copy.annotationSqlStyle = this.annotationSqlStyle;
            return copy;
        }
    }

    /**
     * Immutable resolved formatter configuration after applying preset baselines and overrides.
     */
    public static final class ResolvedFormatConfig {
        private final String dialect;
        private final Map<String, CustomDialectConfig> customDialects;
        private final StylePreset preset;
        private final int indentSize;
        private final boolean useTabs;
        private final int maxLineLength;
        private final boolean preserveBlankLines;
        private final CaseOption keywordCase;
        private final CaseOption functionCase;
        private final CaseOption dataTypeCase;
        private final CaseOption identifierCase;
        private final boolean majorClauses;
        private final SelectColumnsMode selectColumns;
        private final InsertWidthMode selectWidthMode;
        private final int selectMaxLineLength;
        private final SelectColumnsMode insertColumns;
        private final InsertWidthMode insertWidthMode;
        private final int insertMaxLineLength;
        private final CommaPosition commaPosition;
        private final boolean joinBreak;
        private final boolean joinOnNewLine;
        private final OperatorPosition logicalOperator;
        private final boolean subqueryNewline;
        private final SelectColumnsMode windowOverWrap;
        private final SelectColumnsMode functionCallWrap;
        private final int functionCallMaxLength;
        private final KeywordAlignment keywordAlignment;
        private final boolean alignAliases;
        private final boolean alignOperators;
        private final ParenOpenAlignment parenOpenAlignment;
        private final ParenCloseAlignment parenCloseAlignment;
        private final SemicolonMode semicolon;
        private final boolean preservePlaceholders;
        private final boolean formatDynamicTags;
        private final DynamicTagAlignment dynamicTagAlignment;
        private final DynamicTagBodyIndent branchTagBodyIndent;
        private final DynamicTagBodyIndent containerTagBodyIndent;
        private final boolean formatAnnotationSql;
        private final AnnotationSqlStyle annotationSqlStyle;

        public ResolvedFormatConfig(String dialect,
                                    Map<String, CustomDialectConfig> customDialects,
                                    StylePreset preset,
                                    int indentSize,
                                    boolean useTabs,
                                    int maxLineLength,
                                    boolean preserveBlankLines,
                                    CaseOption keywordCase,
                                    CaseOption functionCase,
                                    CaseOption dataTypeCase,
                                    CaseOption identifierCase,
                                    boolean majorClauses,
                                    SelectColumnsMode selectColumns,
                                    InsertWidthMode selectWidthMode,
                                    int selectMaxLineLength,
                                    SelectColumnsMode insertColumns,
                                    InsertWidthMode insertWidthMode,
                                    int insertMaxLineLength,
                                    CommaPosition commaPosition,
                                    boolean joinBreak,
                                    boolean joinOnNewLine,
                                    OperatorPosition logicalOperator,
                                    boolean subqueryNewline,
                                    SelectColumnsMode windowOverWrap,
                                    SelectColumnsMode functionCallWrap,
                                    int functionCallMaxLength,
                                    KeywordAlignment keywordAlignment,
                                    boolean alignAliases,
                                    boolean alignOperators,
                                    ParenOpenAlignment parenOpenAlignment,
                                    ParenCloseAlignment parenCloseAlignment,
                                    SemicolonMode semicolon,
                                    boolean preservePlaceholders,
                                    boolean formatDynamicTags,
                                    DynamicTagAlignment dynamicTagAlignment,
                                    DynamicTagBodyIndent branchTagBodyIndent,
                                    DynamicTagBodyIndent containerTagBodyIndent,
                                    boolean formatAnnotationSql,
                                    AnnotationSqlStyle annotationSqlStyle) {
            this.dialect = dialect;
            this.customDialects = customDialects;
            this.preset = preset;
            this.indentSize = indentSize;
            this.useTabs = useTabs;
            this.maxLineLength = maxLineLength;
            this.preserveBlankLines = preserveBlankLines;
            this.keywordCase = keywordCase;
            this.functionCase = functionCase;
            this.dataTypeCase = dataTypeCase;
            this.identifierCase = identifierCase;
            this.majorClauses = majorClauses;
            this.selectColumns = selectColumns;
            this.selectWidthMode = selectWidthMode;
            this.selectMaxLineLength = selectMaxLineLength;
            this.insertColumns = insertColumns;
            this.insertWidthMode = insertWidthMode;
            this.insertMaxLineLength = insertMaxLineLength;
            this.commaPosition = commaPosition;
            this.joinBreak = joinBreak;
            this.joinOnNewLine = joinOnNewLine;
            this.logicalOperator = logicalOperator;
            this.subqueryNewline = subqueryNewline;
            this.windowOverWrap = windowOverWrap;
            this.functionCallWrap = functionCallWrap;
            this.functionCallMaxLength = functionCallMaxLength;
            this.keywordAlignment = keywordAlignment;
            this.alignAliases = alignAliases;
            this.alignOperators = alignOperators;
            this.parenOpenAlignment = parenOpenAlignment;
            this.parenCloseAlignment = parenCloseAlignment;
            this.semicolon = semicolon;
            this.preservePlaceholders = preservePlaceholders;
            this.formatDynamicTags = formatDynamicTags;
            this.dynamicTagAlignment = dynamicTagAlignment;
            this.branchTagBodyIndent = branchTagBodyIndent;
            this.containerTagBodyIndent = containerTagBodyIndent;
            this.formatAnnotationSql = formatAnnotationSql;
            this.annotationSqlStyle = annotationSqlStyle;
        }

        public String getDialect() {
            return dialect;
        }

        public Map<String, CustomDialectConfig> getCustomDialects() {
            return customDialects;
        }

        public StylePreset getPreset() {
            return preset;
        }

        public int getIndentSize() {
            return indentSize;
        }

        public boolean isUseTabs() {
            return useTabs;
        }

        public int getMaxLineLength() {
            return maxLineLength;
        }

        public boolean isPreserveBlankLines() {
            return preserveBlankLines;
        }

        public CaseOption getKeywordCase() {
            return keywordCase;
        }

        public CaseOption getFunctionCase() {
            return functionCase;
        }

        public CaseOption getDataTypeCase() {
            return dataTypeCase;
        }

        public CaseOption getIdentifierCase() {
            return identifierCase;
        }

        public boolean isMajorClauses() {
            return majorClauses;
        }

        public SelectColumnsMode getSelectColumns() {
            return selectColumns;
        }

        public InsertWidthMode getSelectWidthMode() {
            return selectWidthMode;
        }

        public int getSelectMaxLineLength() {
            return selectMaxLineLength;
        }

        /**
         * Resolves the effective max line length for SELECT projection lists when {@code selectColumns} is {@code AUTO},
         * given an optional runtime editor viewport width in columns.
         */
        public int resolveEffectiveSelectWidth(Integer adaptiveWidthColumns) {
            if (selectWidthMode == InsertWidthMode.FIXED) {
                return selectMaxLineLength;
            }
            if (adaptiveWidthColumns != null && adaptiveWidthColumns >= 20) {
                return adaptiveWidthColumns;
            }
            return maxLineLength;
        }

        public SelectColumnsMode getInsertColumns() {
            return insertColumns;
        }

        public InsertWidthMode getInsertWidthMode() {
            return insertWidthMode;
        }

        public int getInsertMaxLineLength() {
            return insertMaxLineLength;
        }

        /**
         * Resolves the effective max line length for INSERT statements/tuples given an optional
         * runtime editor viewport width in columns.
         */
        public int resolveEffectiveInsertWidth(Integer adaptiveWidthColumns) {
            if (insertWidthMode == InsertWidthMode.FIXED) {
                return insertMaxLineLength;
            }
            if (adaptiveWidthColumns != null && adaptiveWidthColumns >= 20) {
                return adaptiveWidthColumns;
            }
            return maxLineLength;
        }

        public CommaPosition getCommaPosition() {
            return commaPosition;
        }

        public boolean isJoinBreak() {
            return joinBreak;
        }

        public boolean isJoinOnNewLine() {
            return joinOnNewLine;
        }

        public OperatorPosition getLogicalOperator() {
            return logicalOperator;
        }

        public boolean isSubqueryNewline() {
            return subqueryNewline;
        }

        public SelectColumnsMode getWindowOverWrap() {
            return windowOverWrap;
        }

        public SelectColumnsMode getFunctionCallWrap() {
            return functionCallWrap;
        }

        public int getFunctionCallMaxLength() {
            return functionCallMaxLength;
        }

        public KeywordAlignment getKeywordAlignment() {
            return keywordAlignment;
        }

        public boolean isAlignAliases() {
            return alignAliases;
        }

        public boolean isAlignOperators() {
            return alignOperators;
        }

        public ParenOpenAlignment getParenOpenAlignment() {
            return parenOpenAlignment;
        }

        public ParenCloseAlignment getParenCloseAlignment() {
            return parenCloseAlignment;
        }

        public SemicolonMode getSemicolon() {
            return semicolon;
        }

        public boolean isPreservePlaceholders() {
            return preservePlaceholders;
        }

        public boolean isFormatDynamicTags() {
            return formatDynamicTags;
        }

        public DynamicTagAlignment getDynamicTagAlignment() {
            return dynamicTagAlignment;
        }

        public DynamicTagBodyIndent getBranchTagBodyIndent() {
            return branchTagBodyIndent;
        }

        public DynamicTagBodyIndent getContainerTagBodyIndent() {
            return containerTagBodyIndent;
        }

        public boolean isFormatAnnotationSql() {
            return formatAnnotationSql;
        }

        public AnnotationSqlStyle getAnnotationSqlStyle() {
            return annotationSqlStyle;
        }

        public String indentUnit() {
            return useTabs ? "\t" : " ".repeat(indentSize);
        }

        public int indentDisplayWidth() {
            return indentSize;
        }

        public ResolvedFormatConfig withSemicolon(SemicolonMode overrideSemicolon) {
            SemicolonMode target = overrideSemicolon == null ? this.semicolon : overrideSemicolon;
            if (target == this.semicolon) {
                return this;
            }
            return new ResolvedFormatConfig(
                dialect, customDialects, preset, indentSize, useTabs, maxLineLength, preserveBlankLines,
                keywordCase, functionCase, dataTypeCase, identifierCase,
                majorClauses, selectColumns, selectWidthMode, selectMaxLineLength, insertColumns, insertWidthMode, insertMaxLineLength,
                commaPosition, joinBreak, joinOnNewLine, logicalOperator, subqueryNewline, windowOverWrap,
                functionCallWrap, functionCallMaxLength,
                keywordAlignment, alignAliases, alignOperators, parenOpenAlignment, parenCloseAlignment,
                target, preservePlaceholders, formatDynamicTags, dynamicTagAlignment,
                branchTagBodyIndent, containerTagBodyIndent,
                formatAnnotationSql, annotationSqlStyle
            );
        }
    }
}
