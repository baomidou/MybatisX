package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.format.config.AnnotationSqlStyle;
import com.baomidou.plugin.idea.mybatisx.format.config.CaseOption;
import com.baomidou.plugin.idea.mybatisx.format.config.CommaPosition;
import com.baomidou.plugin.idea.mybatisx.format.config.CustomDialectConfig;
import com.baomidou.plugin.idea.mybatisx.format.config.DynamicTagAlignment;
import com.baomidou.plugin.idea.mybatisx.format.config.InsertWidthMode;
import com.baomidou.plugin.idea.mybatisx.format.config.KeywordAlignment;
import com.baomidou.plugin.idea.mybatisx.format.config.ParenCloseAlignment;
import com.baomidou.plugin.idea.mybatisx.format.config.ParenOpenAlignment;
import com.baomidou.plugin.idea.mybatisx.format.config.OperatorPosition;
import com.baomidou.plugin.idea.mybatisx.format.config.SelectColumnsMode;
import com.baomidou.plugin.idea.mybatisx.format.config.SemicolonMode;
import com.baomidou.plugin.idea.mybatisx.format.config.SqlFormatterConfig;
import com.baomidou.plugin.idea.mybatisx.format.config.SqlFormatterConfig.ResolvedFormatConfig;
import com.baomidou.plugin.idea.mybatisx.format.config.StylePreset;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Persistent global SQL formatter settings stored inside {@link MybatisXSettings} ($APP_CONFIG$/mybatisx.xml).
 * Style properties matching the selected {@link StylePreset} baseline are kept null so project-level
 * {@code .sqlformat} preset overrides inherit cleanly.
 */
public class SqlFormatterSettingsState implements Serializable {

    private String dialect = "ansi";
    private String preset = StylePreset.STANDARD.name();
    private Integer indentSize;
    private Boolean useTabs;
    private Integer maxLineLength;
    private Boolean preserveBlankLines;
    private String keywordCase;
    private String functionCase;
    private String dataTypeCase;
    private String identifierCase;
    private Boolean majorClauses;
    private String selectColumns;
    private String selectWidthMode;
    private Integer selectMaxLineLength;
    private String insertColumns;
    private String insertWidthMode;
    private Integer insertMaxLineLength;
    private String commaPosition;
    private Boolean joinBreak;
    private Boolean joinOnNewLine;
    private String logicalOperator;
    private Boolean subqueryNewline;
    private String windowOverWrap;
    private String functionCallWrap;
    private String caseWhenWrap;
    private String keywordAlignment;
    private Boolean alignAliases;
    private Boolean alignOperators;
    private String parenOpenAlignment;
    private String parenCloseAlignment;
    private String semicolon;
    private Boolean preservePlaceholders = Boolean.TRUE;
    private Boolean formatDynamicTags = Boolean.TRUE;
    private String dynamicTagAlignment;
    private String branchTagBodyIndent;
    private String containerTagBodyIndent;
    private Boolean formatAnnotationSql = Boolean.TRUE;
    private String annotationSqlStyle;
    private String configFileOrder;
    private String validationRulesJson;
    private Map<String, CustomDialectState> customDialects = new LinkedHashMap<>();

    public SqlFormatterSettingsState() {
    }

    public String getDialect() {
        return dialect;
    }

    public void setDialect(String dialect) {
        this.dialect = dialect;
    }

    public String getPreset() {
        return preset;
    }

    public void setPreset(String preset) {
        this.preset = preset;
    }

    public Integer getIndentSize() {
        return indentSize;
    }

    public void setIndentSize(Integer indentSize) {
        this.indentSize = indentSize;
    }

    public Boolean getUseTabs() {
        return useTabs;
    }

    public void setUseTabs(Boolean useTabs) {
        this.useTabs = useTabs;
    }

    public Integer getMaxLineLength() {
        return maxLineLength;
    }

    public void setMaxLineLength(Integer maxLineLength) {
        this.maxLineLength = maxLineLength;
    }

    public Boolean getPreserveBlankLines() {
        return preserveBlankLines;
    }

    public void setPreserveBlankLines(Boolean preserveBlankLines) {
        this.preserveBlankLines = preserveBlankLines;
    }

    public String getKeywordCase() {
        return keywordCase;
    }

    public void setKeywordCase(String keywordCase) {
        this.keywordCase = keywordCase;
    }

    public String getFunctionCase() {
        return functionCase;
    }

    public void setFunctionCase(String functionCase) {
        this.functionCase = functionCase;
    }

    public String getDataTypeCase() {
        return dataTypeCase;
    }

    public void setDataTypeCase(String dataTypeCase) {
        this.dataTypeCase = dataTypeCase;
    }

    public String getIdentifierCase() {
        return identifierCase;
    }

    public void setIdentifierCase(String identifierCase) {
        this.identifierCase = identifierCase;
    }

    public Boolean getMajorClauses() {
        return majorClauses;
    }

    public void setMajorClauses(Boolean majorClauses) {
        this.majorClauses = majorClauses;
    }

    public String getSelectColumns() {
        return selectColumns;
    }

    public void setSelectColumns(String selectColumns) {
        this.selectColumns = selectColumns;
    }

    public String getSelectWidthMode() {
        return selectWidthMode;
    }

    public void setSelectWidthMode(String selectWidthMode) {
        this.selectWidthMode = selectWidthMode;
    }

    public Integer getSelectMaxLineLength() {
        return selectMaxLineLength;
    }

    public void setSelectMaxLineLength(Integer selectMaxLineLength) {
        this.selectMaxLineLength = selectMaxLineLength;
    }

    public String getInsertColumns() {
        return insertColumns;
    }

    public void setInsertColumns(String insertColumns) {
        this.insertColumns = insertColumns;
    }

    public String getInsertWidthMode() {
        return insertWidthMode;
    }

    public void setInsertWidthMode(String insertWidthMode) {
        this.insertWidthMode = insertWidthMode;
    }

    public Integer getInsertMaxLineLength() {
        return insertMaxLineLength;
    }

    public void setInsertMaxLineLength(Integer insertMaxLineLength) {
        this.insertMaxLineLength = insertMaxLineLength;
    }

    public String getCommaPosition() {
        return commaPosition;
    }

    public void setCommaPosition(String commaPosition) {
        this.commaPosition = commaPosition;
    }

    public Boolean getJoinBreak() {
        return joinBreak;
    }

    public void setJoinBreak(Boolean joinBreak) {
        this.joinBreak = joinBreak;
    }

    public Boolean getJoinOnNewLine() {
        return joinOnNewLine;
    }

    public void setJoinOnNewLine(Boolean joinOnNewLine) {
        this.joinOnNewLine = joinOnNewLine;
    }

    public String getLogicalOperator() {
        return logicalOperator;
    }

    public void setLogicalOperator(String logicalOperator) {
        this.logicalOperator = logicalOperator;
    }

    public Boolean getSubqueryNewline() {
        return subqueryNewline;
    }

    public void setSubqueryNewline(Boolean subqueryNewline) {
        this.subqueryNewline = subqueryNewline;
    }

    public String getWindowOverWrap() {
        return windowOverWrap;
    }

    public void setWindowOverWrap(String windowOverWrap) {
        this.windowOverWrap = windowOverWrap;
    }

    public String getFunctionCallWrap() {
        return functionCallWrap;
    }

    public void setFunctionCallWrap(String functionCallWrap) {
        this.functionCallWrap = functionCallWrap;
    }

    public String getCaseWhenWrap() {
        return caseWhenWrap;
    }

    public void setCaseWhenWrap(String caseWhenWrap) {
        this.caseWhenWrap = caseWhenWrap;
    }

    public String getKeywordAlignment() {
        return keywordAlignment;
    }

    public void setKeywordAlignment(String keywordAlignment) {
        this.keywordAlignment = keywordAlignment;
    }

    public Boolean getAlignAliases() {
        return alignAliases;
    }

    public void setAlignAliases(Boolean alignAliases) {
        this.alignAliases = alignAliases;
    }

    public Boolean getAlignOperators() {
        return alignOperators;
    }

    public void setAlignOperators(Boolean alignOperators) {
        this.alignOperators = alignOperators;
    }

    public String getParenOpenAlignment() {
        return parenOpenAlignment;
    }

    public void setParenOpenAlignment(String parenOpenAlignment) {
        this.parenOpenAlignment = parenOpenAlignment;
    }

    public String getParenCloseAlignment() {
        return parenCloseAlignment;
    }

    public void setParenCloseAlignment(String parenCloseAlignment) {
        this.parenCloseAlignment = parenCloseAlignment;
    }

    public String getSemicolon() {
        return semicolon;
    }

    public void setSemicolon(String semicolon) {
        this.semicolon = semicolon;
    }

    public Boolean getPreservePlaceholders() {
        return preservePlaceholders;
    }

    public void setPreservePlaceholders(Boolean preservePlaceholders) {
        this.preservePlaceholders = preservePlaceholders;
    }

    public Boolean getFormatDynamicTags() {
        return formatDynamicTags;
    }

    public void setFormatDynamicTags(Boolean formatDynamicTags) {
        this.formatDynamicTags = formatDynamicTags;
    }

    public String getDynamicTagAlignment() {
        return dynamicTagAlignment;
    }

    public void setDynamicTagAlignment(String dynamicTagAlignment) {
        this.dynamicTagAlignment = dynamicTagAlignment;
    }

    public String getBranchTagBodyIndent() {
        return branchTagBodyIndent;
    }

    public void setBranchTagBodyIndent(String branchTagBodyIndent) {
        this.branchTagBodyIndent = branchTagBodyIndent;
    }

    public String getContainerTagBodyIndent() {
        return containerTagBodyIndent;
    }

    public void setContainerTagBodyIndent(String containerTagBodyIndent) {
        this.containerTagBodyIndent = containerTagBodyIndent;
    }

    public Boolean getFormatAnnotationSql() {
        return formatAnnotationSql;
    }

    public void setFormatAnnotationSql(Boolean formatAnnotationSql) {
        this.formatAnnotationSql = formatAnnotationSql;
    }

    public String getAnnotationSqlStyle() {
        return annotationSqlStyle;
    }

    public void setAnnotationSqlStyle(String annotationSqlStyle) {
        this.annotationSqlStyle = annotationSqlStyle;
    }

    public String getConfigFileOrder() {
        return configFileOrder;
    }

    public void setConfigFileOrder(String configFileOrder) {
        this.configFileOrder = configFileOrder;
    }

    public String getValidationRulesJson() {
        return validationRulesJson;
    }

    public void setValidationRulesJson(String validationRulesJson) {
        this.validationRulesJson = validationRulesJson;
    }

    public Map<String, CustomDialectState> getCustomDialects() {
        return customDialects;
    }

    public void setCustomDialects(Map<String, CustomDialectState> customDialects) {
        this.customDialects = customDialects == null ? new LinkedHashMap<>() : new LinkedHashMap<>(customDialects);
    }

    public SqlFormatterConfig toSqlFormatterConfig() {
        SqlFormatterConfig config = SqlFormatterConfig.defaults();
        config.setDialect((dialect == null || dialect.isBlank()) ? "ansi" : dialect.trim());

        StylePreset resolvedPreset = safePreset(preset);
        SqlFormatterConfig.StyleConfig style = config.getStyle();
        style.setPreset(resolvedPreset);
        style.setIndentSize(indentSize);
        style.setUseTabs(useTabs);
        style.setMaxLineLength(maxLineLength);
        style.setPreserveBlankLines(false);
        style.setSemicolon(safeEnum(semicolon, SemicolonMode.class));

        SqlFormatterConfig.CaseConfig caseConfig = style.getCaseConfig();
        caseConfig.setKeywords(safeEnum(keywordCase, CaseOption.class));
        caseConfig.setFunctions(safeEnum(functionCase, CaseOption.class));
        caseConfig.setDataTypes(safeEnum(dataTypeCase, CaseOption.class));
        caseConfig.setIdentifiers(safeEnum(identifierCase, CaseOption.class));

        SqlFormatterConfig.NewlinesConfig newlines = style.getNewlines();
        newlines.setMajorClauses(majorClauses);
        newlines.setSelectColumns(safeEnum(selectColumns, SelectColumnsMode.class));
        newlines.setSelectWidthMode(safeEnum(selectWidthMode, InsertWidthMode.class));
        newlines.setSelectMaxLineLength(selectMaxLineLength);
        SelectColumnsMode resolvedInsertColumns = safeEnum(insertColumns, SelectColumnsMode.class);
        if (insertWidthMode != null && "FORCE_NEWLINE".equalsIgnoreCase(insertWidthMode.trim())) {
            newlines.setInsertWidthMode(InsertWidthMode.ADAPTIVE);
            if (resolvedInsertColumns == null) {
                resolvedInsertColumns = SelectColumnsMode.ALWAYS;
            }
        } else {
            newlines.setInsertWidthMode(safeEnum(insertWidthMode, InsertWidthMode.class));
        }
        newlines.setInsertColumns(resolvedInsertColumns);
        newlines.setInsertMaxLineLength(insertMaxLineLength);
        newlines.setCommaPosition(safeEnum(commaPosition, CommaPosition.class));
        newlines.setJoinBreak(joinBreak);
        newlines.setJoinOnNewLine(joinOnNewLine);
        newlines.setLogicalOperator(safeEnum(logicalOperator, OperatorPosition.class));
        newlines.setSubqueryNewline(subqueryNewline);
        newlines.setWindowOverWrap(safeEnum(windowOverWrap, SelectColumnsMode.class));
        newlines.setFunctionCallWrap(safeEnum(functionCallWrap, SelectColumnsMode.class));
        newlines.setCaseWhenWrap(safeEnum(caseWhenWrap, SelectColumnsMode.class));

        SqlFormatterConfig.AlignmentConfig alignment = style.getAlignment();
        alignment.setKeywords(safeEnum(keywordAlignment, KeywordAlignment.class));
        alignment.setAliases(alignAliases);
        alignment.setOperators(alignOperators);
        alignment.setParenOpen(safeEnum(parenOpenAlignment, ParenOpenAlignment.class));
        alignment.setParenClose(safeEnum(parenCloseAlignment, ParenCloseAlignment.class));

        SqlFormatterConfig.MybatisConfig mybatis = config.getMybatis();
        mybatis.setPreservePlaceholders(preservePlaceholders == null ? Boolean.TRUE : preservePlaceholders);
        mybatis.setFormatDynamicTags(formatDynamicTags == null ? Boolean.TRUE : formatDynamicTags);
        mybatis.setDynamicTagAlignment(safeEnum(dynamicTagAlignment, DynamicTagAlignment.class));
        mybatis.setBranchTagBodyIndent(safeEnum(branchTagBodyIndent, com.baomidou.plugin.idea.mybatisx.format.config.DynamicTagBodyIndent.class));
        mybatis.setContainerTagBodyIndent(safeEnum(containerTagBodyIndent, com.baomidou.plugin.idea.mybatisx.format.config.DynamicTagBodyIndent.class));
        mybatis.setFormatAnnotationSql(formatAnnotationSql == null ? Boolean.TRUE : formatAnnotationSql);
        mybatis.setAnnotationSqlStyle(safeEnum(annotationSqlStyle, AnnotationSqlStyle.class));

        if (customDialects != null) {
            for (Map.Entry<String, CustomDialectState> entry : customDialects.entrySet()) {
                if (entry.getKey() != null && !entry.getKey().isBlank() && entry.getValue() != null) {
                    config.putCustomDialect(entry.getKey().trim(), entry.getValue().toCustomDialectConfig());
                }
            }
        }
        return config;
    }

    public void applyFrom(SqlFormatterConfig config) {
        if (config == null) {
            return;
        }
        ResolvedFormatConfig resolved = config.resolve();
        this.dialect = resolved.getDialect();
        StylePreset resolvedPreset = resolved.getPreset();
        this.preset = resolvedPreset.name();

        ResolvedFormatConfig baseline = SqlFormatterConfig.presetDefaults(resolvedPreset);
        this.indentSize = diff(resolved.getIndentSize(), baseline.getIndentSize());
        this.useTabs = diff(resolved.isUseTabs(), baseline.isUseTabs());
        this.maxLineLength = diff(resolved.getMaxLineLength(), baseline.getMaxLineLength());
        this.preserveBlankLines = null;
        this.keywordCase = diffEnumName(resolved.getKeywordCase(), baseline.getKeywordCase());
        this.functionCase = diffEnumName(resolved.getFunctionCase(), baseline.getFunctionCase());
        this.dataTypeCase = diffEnumName(resolved.getDataTypeCase(), baseline.getDataTypeCase());
        this.identifierCase = diffEnumName(resolved.getIdentifierCase(), baseline.getIdentifierCase());
        this.majorClauses = diff(resolved.isMajorClauses(), baseline.isMajorClauses());
        this.selectColumns = diffEnumName(resolved.getSelectColumns(), baseline.getSelectColumns());
        this.selectWidthMode = diffEnumName(resolved.getSelectWidthMode(), baseline.getSelectWidthMode());
        this.selectMaxLineLength = diff(resolved.getSelectMaxLineLength(), baseline.getSelectMaxLineLength());
        this.insertColumns = diffEnumName(resolved.getInsertColumns(), baseline.getInsertColumns());
        this.insertWidthMode = diffEnumName(resolved.getInsertWidthMode(), baseline.getInsertWidthMode());
        this.insertMaxLineLength = diff(resolved.getInsertMaxLineLength(), baseline.getInsertMaxLineLength());
        this.commaPosition = diffEnumName(resolved.getCommaPosition(), baseline.getCommaPosition());
        this.joinBreak = diff(resolved.isJoinBreak(), baseline.isJoinBreak());
        this.joinOnNewLine = diff(resolved.isJoinOnNewLine(), baseline.isJoinOnNewLine());
        this.logicalOperator = diffEnumName(resolved.getLogicalOperator(), baseline.getLogicalOperator());
        this.subqueryNewline = diff(resolved.isSubqueryNewline(), baseline.isSubqueryNewline());
        this.windowOverWrap = diffEnumName(resolved.getWindowOverWrap(), baseline.getWindowOverWrap());
        this.functionCallWrap = diffEnumName(resolved.getFunctionCallWrap(), baseline.getFunctionCallWrap());
        this.caseWhenWrap = diffEnumName(resolved.getCaseWhenWrap(), baseline.getCaseWhenWrap());
        this.keywordAlignment = diffEnumName(resolved.getKeywordAlignment(), baseline.getKeywordAlignment());
        this.alignAliases = diff(resolved.isAlignAliases(), baseline.isAlignAliases());
        this.alignOperators = diff(resolved.isAlignOperators(), baseline.isAlignOperators());
        this.parenOpenAlignment = diffEnumName(resolved.getParenOpenAlignment(), baseline.getParenOpenAlignment());
        this.parenCloseAlignment = diffEnumName(resolved.getParenCloseAlignment(), baseline.getParenCloseAlignment());
        this.semicolon = diffEnumName(resolved.getSemicolon(), baseline.getSemicolon());
        this.preservePlaceholders = resolved.isPreservePlaceholders();
        this.formatDynamicTags = resolved.isFormatDynamicTags();
        this.dynamicTagAlignment = diffEnumName(resolved.getDynamicTagAlignment(), DynamicTagAlignment.WITH_SQL);
        this.branchTagBodyIndent = diffEnumName(resolved.getBranchTagBodyIndent(), com.baomidou.plugin.idea.mybatisx.format.config.DynamicTagBodyIndent.INDENT);
        this.containerTagBodyIndent = diffEnumName(resolved.getContainerTagBodyIndent(), com.baomidou.plugin.idea.mybatisx.format.config.DynamicTagBodyIndent.INDENT);
        this.formatAnnotationSql = resolved.isFormatAnnotationSql();
        this.annotationSqlStyle = diffEnumName(resolved.getAnnotationSqlStyle(), baseline.getAnnotationSqlStyle());

        this.customDialects = new LinkedHashMap<>();
        for (Map.Entry<String, CustomDialectConfig> entry : resolved.getCustomDialects().entrySet()) {
            this.customDialects.put(entry.getKey(), CustomDialectState.from(entry.getValue()));
        }
    }

    public SqlFormatterSettingsState copy() {
        SqlFormatterSettingsState copy = new SqlFormatterSettingsState();
        copy.dialect = this.dialect;
        copy.preset = this.preset;
        copy.indentSize = this.indentSize;
        copy.useTabs = this.useTabs;
        copy.maxLineLength = this.maxLineLength;
        copy.preserveBlankLines = this.preserveBlankLines;
        copy.keywordCase = this.keywordCase;
        copy.functionCase = this.functionCase;
        copy.dataTypeCase = this.dataTypeCase;
        copy.identifierCase = this.identifierCase;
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
        copy.caseWhenWrap = this.caseWhenWrap;
        copy.keywordAlignment = this.keywordAlignment;
        copy.alignAliases = this.alignAliases;
        copy.alignOperators = this.alignOperators;
        copy.parenOpenAlignment = this.parenOpenAlignment;
        copy.parenCloseAlignment = this.parenCloseAlignment;
        copy.semicolon = this.semicolon;
        copy.preservePlaceholders = this.preservePlaceholders;
        copy.formatDynamicTags = this.formatDynamicTags;
        copy.dynamicTagAlignment = this.dynamicTagAlignment;
        copy.branchTagBodyIndent = this.branchTagBodyIndent;
        copy.containerTagBodyIndent = this.containerTagBodyIndent;
        copy.formatAnnotationSql = this.formatAnnotationSql;
        copy.annotationSqlStyle = this.annotationSqlStyle;
        copy.configFileOrder = this.configFileOrder;
        copy.validationRulesJson = this.validationRulesJson;
        copy.customDialects = new LinkedHashMap<>();
        if (this.customDialects != null) {
            for (Map.Entry<String, CustomDialectState> entry : this.customDialects.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null) {
                    copy.customDialects.put(entry.getKey(), entry.getValue().copy());
                }
            }
        }
        return copy;
    }

    /**
     * Returns a copy with legacy null defaults filled in so deserialized older states compare
     * accurately against current UI state without false modification positives.
     */
    public SqlFormatterSettingsState normalized() {
        SqlFormatterSettingsState copy = copy();
        if (copy.dialect == null || copy.dialect.isBlank()) {
            copy.dialect = "ansi";
        }
        if (copy.preset == null || copy.preset.isBlank()) {
            copy.preset = StylePreset.STANDARD.name();
        }
        if (copy.preservePlaceholders == null) {
            copy.preservePlaceholders = Boolean.TRUE;
        }
        if (copy.formatDynamicTags == null) {
            copy.formatDynamicTags = Boolean.TRUE;
        }
        if (copy.formatAnnotationSql == null) {
            copy.formatAnnotationSql = Boolean.TRUE;
        }
        if (copy.configFileOrder == null || copy.configFileOrder.isBlank()) {
            copy.configFileOrder = com.baomidou.plugin.idea.mybatisx.format.config.ConfigLoader.formatConfigFileDiscoveryOrder(null);
        } else {
            copy.configFileOrder = com.baomidou.plugin.idea.mybatisx.format.config.ConfigLoader.formatConfigFileDiscoveryOrder(
                com.baomidou.plugin.idea.mybatisx.format.config.ConfigLoader.parseConfigFileDiscoveryOrder(copy.configFileOrder)
            );
        }
        if (copy.customDialects == null) {
            copy.customDialects = new LinkedHashMap<>();
        }
        return copy;
    }

    private static <T> T diff(T actual, T baseline) {
        return Objects.equals(actual, baseline) ? null : actual;
    }

    private static <E extends Enum<E>> String diffEnumName(E actual, E baseline) {
        return Objects.equals(actual, baseline) ? null : actual.name();
    }

    private static StylePreset safePreset(String value) {
        if (value == null || value.isBlank()) {
            return StylePreset.STANDARD;
        }
        try {
            return StylePreset.fromString(value, StylePreset.STANDARD);
        } catch (RuntimeException ignored) {
            return StylePreset.STANDARD;
        }
    }

    private static <E extends Enum<E>> E safeEnum(String value, Class<E> enumType) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Enum.valueOf(enumType, value.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof SqlFormatterSettingsState)) return false;
        SqlFormatterSettingsState that = (SqlFormatterSettingsState) o;
        return Objects.equals(dialect, that.dialect)
            && Objects.equals(preset, that.preset)
            && Objects.equals(indentSize, that.indentSize)
            && Objects.equals(useTabs, that.useTabs)
            && Objects.equals(maxLineLength, that.maxLineLength)
            && Objects.equals(preserveBlankLines, that.preserveBlankLines)
            && Objects.equals(keywordCase, that.keywordCase)
            && Objects.equals(functionCase, that.functionCase)
            && Objects.equals(dataTypeCase, that.dataTypeCase)
            && Objects.equals(identifierCase, that.identifierCase)
            && Objects.equals(majorClauses, that.majorClauses)
            && Objects.equals(selectColumns, that.selectColumns)
            && Objects.equals(selectWidthMode, that.selectWidthMode)
            && Objects.equals(selectMaxLineLength, that.selectMaxLineLength)
            && Objects.equals(insertColumns, that.insertColumns)
            && Objects.equals(insertWidthMode, that.insertWidthMode)
            && Objects.equals(insertMaxLineLength, that.insertMaxLineLength)
            && Objects.equals(commaPosition, that.commaPosition)
            && Objects.equals(joinBreak, that.joinBreak)
            && Objects.equals(joinOnNewLine, that.joinOnNewLine)
            && Objects.equals(logicalOperator, that.logicalOperator)
            && Objects.equals(subqueryNewline, that.subqueryNewline)
            && Objects.equals(windowOverWrap, that.windowOverWrap)
            && Objects.equals(functionCallWrap, that.functionCallWrap)
            && Objects.equals(caseWhenWrap, that.caseWhenWrap)
            && Objects.equals(keywordAlignment, that.keywordAlignment)
            && Objects.equals(alignAliases, that.alignAliases)
            && Objects.equals(alignOperators, that.alignOperators)
            && Objects.equals(parenOpenAlignment, that.parenOpenAlignment)
            && Objects.equals(parenCloseAlignment, that.parenCloseAlignment)
            && Objects.equals(semicolon, that.semicolon)
            && Objects.equals(preservePlaceholders, that.preservePlaceholders)
            && Objects.equals(formatDynamicTags, that.formatDynamicTags)
            && Objects.equals(dynamicTagAlignment, that.dynamicTagAlignment)
            && Objects.equals(branchTagBodyIndent, that.branchTagBodyIndent)
            && Objects.equals(containerTagBodyIndent, that.containerTagBodyIndent)
            && Objects.equals(formatAnnotationSql, that.formatAnnotationSql)
            && Objects.equals(annotationSqlStyle, that.annotationSqlStyle)
            && Objects.equals(configFileOrder, that.configFileOrder)
            && Objects.equals(validationRulesJson, that.validationRulesJson)
            && Objects.equals(customDialects, that.customDialects);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
            dialect, preset, indentSize, useTabs, maxLineLength, preserveBlankLines,
            keywordCase, functionCase, dataTypeCase, identifierCase,
            majorClauses, selectColumns, selectWidthMode, selectMaxLineLength, insertColumns, insertWidthMode, insertMaxLineLength, commaPosition, joinBreak,
            joinOnNewLine, logicalOperator, subqueryNewline, windowOverWrap, functionCallWrap, caseWhenWrap,
            keywordAlignment, alignAliases, alignOperators, parenOpenAlignment, parenCloseAlignment, semicolon,
            preservePlaceholders, formatDynamicTags, dynamicTagAlignment, branchTagBodyIndent, containerTagBodyIndent,
            formatAnnotationSql, annotationSqlStyle,
            configFileOrder, validationRulesJson, customDialects
        );
    }

    public static class CustomDialectState implements Serializable {
        private String extendsDialect;
        private List<String> extraKeywords = new ArrayList<>();
        private List<String> extraFunctions = new ArrayList<>();
        private String identifierQuote;
        private String stringQuote;

        public CustomDialectState() {
        }

        public String getExtendsDialect() {
            return extendsDialect;
        }

        public void setExtendsDialect(String extendsDialect) {
            this.extendsDialect = extendsDialect;
        }

        public List<String> getExtraKeywords() {
            return extraKeywords;
        }

        public void setExtraKeywords(List<String> extraKeywords) {
            this.extraKeywords = extraKeywords == null ? new ArrayList<>() : new ArrayList<>(extraKeywords);
        }

        public List<String> getExtraFunctions() {
            return extraFunctions;
        }

        public void setExtraFunctions(List<String> extraFunctions) {
            this.extraFunctions = extraFunctions == null ? new ArrayList<>() : new ArrayList<>(extraFunctions);
        }

        public String getIdentifierQuote() {
            return identifierQuote;
        }

        public void setIdentifierQuote(String identifierQuote) {
            this.identifierQuote = identifierQuote;
        }

        public String getStringQuote() {
            return stringQuote;
        }

        public void setStringQuote(String stringQuote) {
            this.stringQuote = stringQuote;
        }

        public CustomDialectConfig toCustomDialectConfig() {
            CustomDialectConfig cfg = new CustomDialectConfig();
            if (extendsDialect != null && !extendsDialect.isBlank()) {
                cfg.setExtendsDialect(extendsDialect.trim());
            }
            if (extraKeywords != null && !extraKeywords.isEmpty()) {
                cfg.setExtraKeywords(extraKeywords);
            }
            if (extraFunctions != null && !extraFunctions.isEmpty()) {
                cfg.setExtraFunctions(extraFunctions);
            }
            if (identifierQuote != null && !identifierQuote.isBlank()) {
                cfg.setIdentifierQuote(identifierQuote);
            }
            if (stringQuote != null && !stringQuote.isBlank()) {
                cfg.setStringQuote(stringQuote);
            }
            return cfg;
        }

        public static CustomDialectState from(CustomDialectConfig cfg) {
            CustomDialectState state = new CustomDialectState();
            if (cfg == null) {
                return state;
            }
            state.extendsDialect = cfg.getExtendsDialect();
            state.extraKeywords = cfg.getExtraKeywords() == null ? new ArrayList<>() : new ArrayList<>(cfg.getExtraKeywords());
            state.extraFunctions = cfg.getExtraFunctions() == null ? new ArrayList<>() : new ArrayList<>(cfg.getExtraFunctions());
            state.identifierQuote = cfg.getIdentifierQuote();
            state.stringQuote = cfg.getStringQuote();
            return state;
        }

        public CustomDialectState copy() {
            CustomDialectState copy = new CustomDialectState();
            copy.extendsDialect = this.extendsDialect;
            copy.extraKeywords = this.extraKeywords == null ? new ArrayList<>() : new ArrayList<>(this.extraKeywords);
            copy.extraFunctions = this.extraFunctions == null ? new ArrayList<>() : new ArrayList<>(this.extraFunctions);
            copy.identifierQuote = this.identifierQuote;
            copy.stringQuote = this.stringQuote;
            return copy;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof CustomDialectState)) return false;
            CustomDialectState that = (CustomDialectState) o;
            return Objects.equals(extendsDialect, that.extendsDialect)
                && Objects.equals(extraKeywords, that.extraKeywords)
                && Objects.equals(extraFunctions, that.extraFunctions)
                && Objects.equals(identifierQuote, that.identifierQuote)
                && Objects.equals(stringQuote, that.stringQuote);
        }

        @Override
        public int hashCode() {
            return Objects.hash(extendsDialect, extraKeywords, extraFunctions, identifierQuote, stringQuote);
        }
    }
}
