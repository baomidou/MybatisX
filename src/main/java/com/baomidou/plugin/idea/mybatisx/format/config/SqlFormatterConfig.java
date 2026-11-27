package com.baomidou.plugin.idea.mybatisx.format.config;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Mutable root configuration model parsed from YAML/JSON or constructed programmatically,
 * together with {@link ResolvedFormatConfig} holding validated preset-merged defaults.
 */
public class SqlFormatterConfig {
    private String dialect = "ansi";
    private Map<String, CustomDialectConfig> customDialects = new LinkedHashMap<>();
    private StyleConfig style = new StyleConfig();
    private MybatisConfig mybatis = new MybatisConfig();

    public static SqlFormatterConfig defaults() {
        return new SqlFormatterConfig();
    }

    public String getDialect() {
        return dialect;
    }

    public SqlFormatterConfig setDialect(String dialect) {
        this.dialect = (dialect == null || dialect.isBlank()) ? "ansi" : dialect.trim();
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
        if (maxLineLength < 20) {
            throw new ConfigValidationException("style.maxLineLength", "Must be >= 20, got: " + maxLineLength);
        }

        CaseConfig c = effectiveStyle.getCaseConfig();
        CaseOption kwCase = pick(c == null ? null : c.getKeywords(), baseline.keywordCase);
        CaseOption fnCase = pick(c == null ? null : c.getFunctions(), baseline.functionCase);
        CaseOption dtCase = pick(c == null ? null : c.getDataTypes(), baseline.dataTypeCase);
        CaseOption idCase = pick(c == null ? null : c.getIdentifiers(), baseline.identifierCase);

        NewlinesConfig n = effectiveStyle.getNewlines();
        boolean majorClauses = pick(n == null ? null : n.getMajorClauses(), baseline.majorClauses);
        SelectColumnsMode selectColumns = pick(n == null ? null : n.getSelectColumns(), baseline.selectColumns);
        CommaPosition commaPosition = pick(n == null ? null : n.getCommaPosition(), baseline.commaPosition);
        boolean joinBreak = pick(n == null ? null : n.getJoinBreak(), baseline.joinBreak);
        boolean joinOnNewLine = pick(n == null ? null : n.getJoinOnNewLine(), baseline.joinOnNewLine);
        OperatorPosition logicalOperator = pick(n == null ? null : n.getLogicalOperator(), baseline.logicalOperator);
        boolean subqueryNewline = pick(n == null ? null : n.getSubqueryNewline(), baseline.subqueryNewline);

        AlignmentConfig a = effectiveStyle.getAlignment();
        KeywordAlignment keywordAlignment = pick(a == null ? null : a.getKeywords(), baseline.keywordAlignment);
        boolean alignAliases = pick(a == null ? null : a.getAliases(), baseline.alignAliases);
        boolean alignOperators = pick(a == null ? null : a.getOperators(), baseline.alignOperators);

        SemicolonMode semicolon = pick(effectiveStyle.getSemicolon(), baseline.semicolon);

        MybatisConfig mb = this.mybatis == null ? new MybatisConfig() : this.mybatis;
        boolean preservePlaceholders = pick(mb.getPreservePlaceholders(), true);
        boolean formatDynamicTags = pick(mb.getFormatDynamicTags(), true);

        Map<String, CustomDialectConfig> customCopy = new LinkedHashMap<>();
        if (this.customDialects != null) {
            for (Map.Entry<String, CustomDialectConfig> entry : this.customDialects.entrySet()) {
                if (entry.getKey() != null && !entry.getKey().isBlank() && entry.getValue() != null) {
                    customCopy.put(entry.getKey().trim(), entry.getValue().copy());
                }
            }
        }

        return new ResolvedFormatConfig(
            this.dialect == null || this.dialect.isBlank() ? "ansi" : this.dialect.trim(),
            Collections.unmodifiableMap(customCopy),
            preset,
            indentSize,
            useTabs,
            maxLineLength,
            kwCase,
            fnCase,
            dtCase,
            idCase,
            majorClauses,
            selectColumns,
            commaPosition,
            joinBreak,
            joinOnNewLine,
            logicalOperator,
            subqueryNewline,
            keywordAlignment,
            alignAliases,
            alignOperators,
            semicolon,
            preservePlaceholders,
            formatDynamicTags
        );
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
        final CommaPosition commaPosition;
        final boolean joinBreak;
        final boolean joinOnNewLine;
        final OperatorPosition logicalOperator;
        final boolean subqueryNewline;
        final KeywordAlignment keywordAlignment;
        final boolean alignAliases;
        final boolean alignOperators;
        final SemicolonMode semicolon;

        private Baseline(int indentSize, boolean useTabs, int maxLineLength,
                         CaseOption keywordCase, CaseOption functionCase,
                         CaseOption dataTypeCase, CaseOption identifierCase,
                         boolean majorClauses, SelectColumnsMode selectColumns,
                         CommaPosition commaPosition, boolean joinBreak,
                         boolean joinOnNewLine, OperatorPosition logicalOperator,
                         boolean subqueryNewline, KeywordAlignment keywordAlignment,
                         boolean alignAliases, boolean alignOperators,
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
            this.commaPosition = commaPosition;
            this.joinBreak = joinBreak;
            this.joinOnNewLine = joinOnNewLine;
            this.logicalOperator = logicalOperator;
            this.subqueryNewline = subqueryNewline;
            this.keywordAlignment = keywordAlignment;
            this.alignAliases = alignAliases;
            this.alignOperators = alignOperators;
            this.semicolon = semicolon;
        }

        static Baseline forPreset(StylePreset preset) {
            return switch (preset) {
                case COMPACT -> new Baseline(
                    2, false, 120,
                    CaseOption.UPPER, CaseOption.UPPER, CaseOption.UPPER, CaseOption.PRESERVE,
                    true, SelectColumnsMode.AUTO, CommaPosition.AFTER,
                    true, false, OperatorPosition.AFTER, false,
                    KeywordAlignment.NONE, false, false, SemicolonMode.PRESERVE
                );
                case ALIGNED -> new Baseline(
                    4, false, 100,
                    CaseOption.UPPER, CaseOption.UPPER, CaseOption.UPPER, CaseOption.PRESERVE,
                    true, SelectColumnsMode.ALWAYS, CommaPosition.BEFORE,
                    true, true, OperatorPosition.BEFORE, true,
                    KeywordAlignment.RIGHT, true, true, SemicolonMode.PRESERVE
                );
                case STANDARD -> new Baseline(
                    4, false, 100,
                    CaseOption.UPPER, CaseOption.UPPER, CaseOption.UPPER, CaseOption.PRESERVE,
                    true, SelectColumnsMode.ALWAYS, CommaPosition.AFTER,
                    true, false, OperatorPosition.BEFORE, true,
                    KeywordAlignment.NONE, false, false, SemicolonMode.PRESERVE
                );
            };
        }
    }

    public static class StyleConfig {
        private StylePreset preset = StylePreset.STANDARD;
        private Integer indentSize;
        private Boolean useTabs;
        private Integer maxLineLength;
        private CaseConfig caseConfig = new CaseConfig();
        private NewlinesConfig newlines = new NewlinesConfig();
        private AlignmentConfig alignment = new AlignmentConfig();
        private SemicolonMode semicolon;

        public StylePreset getPreset() {
            return preset;
        }

        public StyleConfig setPreset(StylePreset preset) {
            this.preset = preset == null ? StylePreset.STANDARD : preset;
            return this;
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
    }

    public static class NewlinesConfig {
        private Boolean majorClauses;
        private SelectColumnsMode selectColumns;
        private CommaPosition commaPosition;
        private Boolean joinBreak;
        private Boolean joinOnNewLine;
        private OperatorPosition logicalOperator;
        private Boolean subqueryNewline;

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
    }

    public static class AlignmentConfig {
        private KeywordAlignment keywords;
        private Boolean aliases;
        private Boolean operators;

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
    }

    public static class MybatisConfig {
        private Boolean preservePlaceholders;
        private Boolean formatDynamicTags;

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
        private final CaseOption keywordCase;
        private final CaseOption functionCase;
        private final CaseOption dataTypeCase;
        private final CaseOption identifierCase;
        private final boolean majorClauses;
        private final SelectColumnsMode selectColumns;
        private final CommaPosition commaPosition;
        private final boolean joinBreak;
        private final boolean joinOnNewLine;
        private final OperatorPosition logicalOperator;
        private final boolean subqueryNewline;
        private final KeywordAlignment keywordAlignment;
        private final boolean alignAliases;
        private final boolean alignOperators;
        private final SemicolonMode semicolon;
        private final boolean preservePlaceholders;
        private final boolean formatDynamicTags;

        public ResolvedFormatConfig(String dialect,
                                    Map<String, CustomDialectConfig> customDialects,
                                    StylePreset preset,
                                    int indentSize,
                                    boolean useTabs,
                                    int maxLineLength,
                                    CaseOption keywordCase,
                                    CaseOption functionCase,
                                    CaseOption dataTypeCase,
                                    CaseOption identifierCase,
                                    boolean majorClauses,
                                    SelectColumnsMode selectColumns,
                                    CommaPosition commaPosition,
                                    boolean joinBreak,
                                    boolean joinOnNewLine,
                                    OperatorPosition logicalOperator,
                                    boolean subqueryNewline,
                                    KeywordAlignment keywordAlignment,
                                    boolean alignAliases,
                                    boolean alignOperators,
                                    SemicolonMode semicolon,
                                    boolean preservePlaceholders,
                                    boolean formatDynamicTags) {
            this.dialect = dialect;
            this.customDialects = customDialects;
            this.preset = preset;
            this.indentSize = indentSize;
            this.useTabs = useTabs;
            this.maxLineLength = maxLineLength;
            this.keywordCase = keywordCase;
            this.functionCase = functionCase;
            this.dataTypeCase = dataTypeCase;
            this.identifierCase = identifierCase;
            this.majorClauses = majorClauses;
            this.selectColumns = selectColumns;
            this.commaPosition = commaPosition;
            this.joinBreak = joinBreak;
            this.joinOnNewLine = joinOnNewLine;
            this.logicalOperator = logicalOperator;
            this.subqueryNewline = subqueryNewline;
            this.keywordAlignment = keywordAlignment;
            this.alignAliases = alignAliases;
            this.alignOperators = alignOperators;
            this.semicolon = semicolon;
            this.preservePlaceholders = preservePlaceholders;
            this.formatDynamicTags = formatDynamicTags;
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

        public KeywordAlignment getKeywordAlignment() {
            return keywordAlignment;
        }

        public boolean isAlignAliases() {
            return alignAliases;
        }

        public boolean isAlignOperators() {
            return alignOperators;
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

        public String indentUnit() {
            return useTabs ? "\t" : " ".repeat(indentSize);
        }

        public int indentDisplayWidth() {
            return useTabs ? 4 : indentSize;
        }
    }
}
