package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.setting.config.StatementGenerators;
import com.google.common.base.Joiner;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.PersistentStateComponent;
import com.intellij.openapi.components.RoamingType;
import com.intellij.openapi.components.State;
import com.intellij.openapi.components.Storage;
import com.intellij.util.xmlb.XmlSerializerUtil;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.Serializable;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The type Mybatis setting.
 * 这里是全局配置, 所以配置文件在目录($APP_CONFIG$)下
 *
 * @author yanglin
 */
@Setter
@Getter
@State(
    name = "MybatisXSettings",
    storages = @Storage(value = "mybatisx.xml", roamingType = RoamingType.DISABLED))
public class MybatisXSettings implements PersistentStateComponent<MybatisXSettings>, Serializable {

    private static final Joiner joiner = Joiner.on(";");
    // 配置的默认值
    private String mapperIcon;
    private String insertGenerator;
    private String updateGenerator;
    private String deleteGenerator;
    private String selectGenerator;
    /**
     * 强制找字段
     */
    private Boolean forceFindField;
    /**
     * 是否启用 SQL 格式化（默认开启，在 SQL Formatter 页面中控制）
     */
    private Boolean enableSqlFormatter;
    /**
     * 无选区且光标位于 Mapper 语句标签内时，是否仅格式化当前标签（默认开启）
     */
    private Boolean reformatStatementAtCaretOnly;
    /**
     * MyBatisX 内置 SQL 着色模式（AUTO / ALWAYS / DISABLED，默认 AUTO：无 SQL 插件时自动启用）
     */
    private String sqlHighlightingMode;
    /**
     * 社区版无外部 SQL 插件时，是否为独立 .sql 文件启用内置 SQL 着色与校验（默认开启）
     */
    private Boolean sqlHighlightStandaloneSqlFiles;
    /**
     * SQL 语法校验模式（AUTO / ALWAYS / DISABLED，默认 AUTO：无 SQL 插件时自动启用）
     */
    private String sqlValidationMode;
    /**
     * Mapper XML 中未转义比较/特殊符号（<, >, &）的默认快速修复策略（ENTITY / CDATA，默认 ENTITY）
     */
    private String xmlComparisonFixStrategy;
    /**
     * 是否在 Mapper XML 日期/时间参数占位符右侧显示实际传参粒度行内提示（默认开启）
     */
    private Boolean enableDateParamInlayHints;
    /**
     * Mapper XML 日期/时间参数行内提示的展示风格（FORMAT / EXAMPLE / LABEL，默认 FORMAT）
     */
    private String dateParamHintDisplayStyle;
    /**
     * @deprecated Unified into {@link #sqlValidationMode}; kept for XML migration compatibility.
     */
    @Deprecated
    private Boolean enableSqlSyntaxValidation;
    /**
     * SQL 格式化全局配置
     */
    private SqlFormatterSettingsState sqlFormatter;
    /**
     * 查询结果提取器（自定义 Groovy / CSV 复制规则）配置。
     * 当存在 DataGrip / Database 插件时默认保持 {@code null}，不自动初始化独立配置。
     */
    private DataExtractorSettingsState dataExtractor;
    /**
     * 查询结果 Excel (.xlsx) 导出配置（默认导出范围、列名替换策略、是否导出原始查询语句）
     */
    private ExcelExportSettingsState excelExport;
    /**
     * Mapper XML {@code <foreach>} 智能补全与常用属性模板配置
     */
    private ForeachCompletionSettingsState foreachCompletion;
    /**
     * Mapper XML 通用智能补全（{@code <if>} 类型判空、常用动态标签与 SQL 语法模板库）配置
     */
    private SqlCompletionSettingsState sqlCompletion;
    /**
     * SQL 关键字与数据库版本高亮规则配置（默认兜底版本与自定义关键字版本表）
     */
    private SqlKeywordVersionSettingsState sqlKeywordVersion;
    /**
     * Alibaba Druid SQL 解析器运行时配置（默认使用内置版本，可按需覆盖为本地 JAR 或下载版本）
     */
    private com.baomidou.plugin.idea.mybatisx.highlight.validation.druid.DruidRuntimeConfig druidRuntime;
    /**
     * @deprecated Unified into {@code sqlFormatter.annotationSqlStyle}; kept for XML migration compatibility.
     */
    private Boolean useJdk17TextBlock;
    /**
     * JPA 风格方法生成是否启用 Optional 返回模式（默认关闭）
     */
    private Boolean jpaOptionalMode;
    /**
     * 插件界面语言偏好（默认跟随编辑器语言，可切换英语或简体中文）
     */
    private String language;

    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private final transient List<Runnable> languageChangeListeners = new CopyOnWriteArrayList<>();

    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private final transient List<Runnable> excelExportSettingsChangeListeners = new CopyOnWriteArrayList<>();

    /**
     * Gets instance.
     *
     * @return the instance
     */
    public static MybatisXSettings getInstance() {
        MybatisXSettings service = ApplicationManager.getApplication().getService(MybatisXSettings.class);
        // 配置的默认值
        if (service.insertGenerator == null) {
            service.insertGenerator = joiner.join(StatementGenerators.INSERT_GENERATOR.getPatterns());
        }
        if (service.updateGenerator == null) {
            service.updateGenerator = joiner.join(StatementGenerators.UPDATE_GENERATOR.getPatterns());
        }
        if (service.deleteGenerator == null) {
            service.deleteGenerator = joiner.join(StatementGenerators.DELETE_GENERATOR.getPatterns());
        }
        if (service.selectGenerator == null) {
            service.selectGenerator = joiner.join(StatementGenerators.SELECT_GENERATOR.getPatterns());
        }
        if (service.mapperIcon == null) {
            service.mapperIcon = MapperIcon.BIRD.name();
        }
        if (service.forceFindField == null) {
            service.forceFindField = Boolean.TRUE;
        }
        if (service.enableSqlFormatter == null) {
            service.enableSqlFormatter = Boolean.TRUE;
        }
        if (service.reformatStatementAtCaretOnly == null) {
            service.reformatStatementAtCaretOnly = Boolean.TRUE;
        }
        if (service.sqlHighlightingMode == null) {
            service.sqlHighlightingMode = com.baomidou.plugin.idea.mybatisx.format.config.SqlHighlightingMode.AUTO.name();
        }
        if (service.sqlHighlightStandaloneSqlFiles == null) {
            service.sqlHighlightStandaloneSqlFiles = Boolean.TRUE;
        }
        if (service.sqlValidationMode == null) {
            service.sqlValidationMode = Boolean.TRUE.equals(service.enableSqlSyntaxValidation)
                ? com.baomidou.plugin.idea.mybatisx.format.config.SqlValidationMode.ALWAYS.name()
                : com.baomidou.plugin.idea.mybatisx.format.config.SqlValidationMode.AUTO.name();
        }
        if (service.xmlComparisonFixStrategy == null) {
            service.xmlComparisonFixStrategy = com.baomidou.plugin.idea.mybatisx.format.config.XmlComparisonFixStrategy.ENTITY.name();
        }
        if (service.enableDateParamInlayHints == null) {
            service.enableDateParamInlayHints = Boolean.TRUE;
        }
        if (service.dateParamHintDisplayStyle == null) {
            service.dateParamHintDisplayStyle = DateParamHintDisplayStyle.FORMAT.name();
        }
        if (service.sqlFormatter == null) {
            service.sqlFormatter = new SqlFormatterSettingsState();
        }
        if (service.jpaOptionalMode == null) {
            service.jpaOptionalMode = Boolean.FALSE;
        }
        if (service.language == null) {
            service.language = PluginLanguage.FOLLOW_IDE.name();
        }
        return service;
    }

    public com.baomidou.plugin.idea.mybatisx.format.config.SqlHighlightingMode getSqlHighlightingModeOption() {
        return com.baomidou.plugin.idea.mybatisx.format.config.SqlHighlightingMode.fromString(sqlHighlightingMode);
    }

    public void setSqlHighlightingModeOption(com.baomidou.plugin.idea.mybatisx.format.config.SqlHighlightingMode mode) {
        this.sqlHighlightingMode = (mode == null
            ? com.baomidou.plugin.idea.mybatisx.format.config.SqlHighlightingMode.AUTO
            : mode).name();
    }

    public com.baomidou.plugin.idea.mybatisx.format.config.SqlValidationMode getSqlValidationModeOption() {
        if (sqlValidationMode == null || sqlValidationMode.isBlank()) {
            return Boolean.TRUE.equals(enableSqlSyntaxValidation)
                ? com.baomidou.plugin.idea.mybatisx.format.config.SqlValidationMode.ALWAYS
                : com.baomidou.plugin.idea.mybatisx.format.config.SqlValidationMode.AUTO;
        }
        return com.baomidou.plugin.idea.mybatisx.format.config.SqlValidationMode.fromString(sqlValidationMode);
    }

    public void setSqlValidationModeOption(com.baomidou.plugin.idea.mybatisx.format.config.SqlValidationMode mode) {
        this.sqlValidationMode = (mode == null
            ? com.baomidou.plugin.idea.mybatisx.format.config.SqlValidationMode.AUTO
            : mode).name();
        this.enableSqlSyntaxValidation = null;
    }

    public com.baomidou.plugin.idea.mybatisx.format.config.XmlComparisonFixStrategy getXmlComparisonFixStrategyOption() {
        return com.baomidou.plugin.idea.mybatisx.format.config.XmlComparisonFixStrategy.fromString(xmlComparisonFixStrategy);
    }

    public void setXmlComparisonFixStrategyOption(com.baomidou.plugin.idea.mybatisx.format.config.XmlComparisonFixStrategy strategy) {
        this.xmlComparisonFixStrategy = (strategy == null
            ? com.baomidou.plugin.idea.mybatisx.format.config.XmlComparisonFixStrategy.ENTITY
            : strategy).name();
    }

    public boolean isDateParamInlayHintsEnabled() {
        return !Boolean.FALSE.equals(enableDateParamInlayHints);
    }

    public void setDateParamInlayHintsEnabled(boolean enabled) {
        this.enableDateParamInlayHints = enabled;
    }

    public @NotNull DateParamHintDisplayStyle getDateParamHintDisplayStyleOption() {
        return DateParamHintDisplayStyle.fromString(dateParamHintDisplayStyle);
    }

    public void setDateParamHintDisplayStyleOption(@Nullable DateParamHintDisplayStyle style) {
        this.dateParamHintDisplayStyle = (style == null ? DateParamHintDisplayStyle.FORMAT : style).name();
    }

    public boolean isSqlHighlightStandaloneSqlFiles() {
        return !Boolean.FALSE.equals(sqlHighlightStandaloneSqlFiles);
    }

    public PluginLanguage getLanguageOption() {
        return PluginLanguage.fromCode(language);
    }

    public void setLanguageOption(PluginLanguage option) {
        PluginLanguage target = option == null ? PluginLanguage.FOLLOW_IDE : option;
        String next = target.name();
        boolean changed = !next.equals(this.language);
        this.language = next;
        if (changed) {
            notifyLanguageChanged();
        }
    }

    public void addLanguageChangeListener(@NotNull Runnable listener) {
        languageChangeListeners.add(listener);
    }

    public void removeLanguageChangeListener(@NotNull Runnable listener) {
        languageChangeListeners.remove(listener);
    }

    public void notifyLanguageChanged() {
        for (Runnable listener : languageChangeListeners) {
            listener.run();
        }
    }

    public boolean isUseJdk17TextBlock() {
        return !Boolean.FALSE.equals(useJdk17TextBlock);
    }

    public boolean isJpaOptionalMode() {
        return Boolean.TRUE.equals(jpaOptionalMode);
    }

    public boolean isSqlFormatterEnabled() {
        return !Boolean.FALSE.equals(enableSqlFormatter);
    }

    public boolean isReformatStatementAtCaretOnly() {
        return !Boolean.FALSE.equals(reformatStatementAtCaretOnly);
    }

    public boolean isSqlSyntaxValidationEnabled() {
        return getSqlValidationModeOption() != com.baomidou.plugin.idea.mybatisx.format.config.SqlValidationMode.DISABLED;
    }

    public SqlFormatterSettingsState getSqlFormatter() {
        if (sqlFormatter == null) {
            sqlFormatter = new SqlFormatterSettingsState();
        }
        return sqlFormatter;
    }

    public @Nullable DataExtractorSettingsState getDataExtractor() {
        return dataExtractor;
    }

    public @NotNull DataExtractorSettingsState getOrCreateDataExtractor() {
        if (dataExtractor == null) {
            dataExtractor = new DataExtractorSettingsState();
        }
        return dataExtractor;
    }

    public @NotNull ExcelExportSettingsState getExcelExport() {
        if (excelExport == null) {
            excelExport = new ExcelExportSettingsState();
        }
        return excelExport;
    }

    public void setExcelExport(@Nullable ExcelExportSettingsState excelExport) {
        this.excelExport = excelExport == null ? new ExcelExportSettingsState() : excelExport.copy();
        notifyExcelExportSettingsChanged();
    }

    public @NotNull ForeachCompletionSettingsState getForeachCompletion() {
        if (foreachCompletion == null) {
            foreachCompletion = new ForeachCompletionSettingsState();
        }
        return foreachCompletion;
    }

    public void setForeachCompletion(@Nullable ForeachCompletionSettingsState foreachCompletion) {
        this.foreachCompletion = foreachCompletion == null
            ? new ForeachCompletionSettingsState()
            : foreachCompletion.copy();
    }

    public @NotNull SqlCompletionSettingsState getSqlCompletion() {
        if (sqlCompletion == null) {
            sqlCompletion = new SqlCompletionSettingsState();
        }
        return sqlCompletion;
    }

    public void setSqlCompletion(@Nullable SqlCompletionSettingsState sqlCompletion) {
        this.sqlCompletion = sqlCompletion == null
            ? new SqlCompletionSettingsState()
            : sqlCompletion.copy();
    }

    public @NotNull SqlKeywordVersionSettingsState getSqlKeywordVersion() {
        if (sqlKeywordVersion == null) {
            sqlKeywordVersion = new SqlKeywordVersionSettingsState();
        }
        return sqlKeywordVersion;
    }

    public void setSqlKeywordVersion(@Nullable SqlKeywordVersionSettingsState sqlKeywordVersion) {
        this.sqlKeywordVersion = sqlKeywordVersion == null
            ? new SqlKeywordVersionSettingsState()
            : sqlKeywordVersion.copy();
    }

    public @NotNull com.baomidou.plugin.idea.mybatisx.highlight.validation.druid.DruidRuntimeConfig getDruidRuntime() {
        if (druidRuntime == null) {
            druidRuntime = new com.baomidou.plugin.idea.mybatisx.highlight.validation.druid.DruidRuntimeConfig();
        }
        return druidRuntime;
    }

    public void setDruidRuntime(@Nullable com.baomidou.plugin.idea.mybatisx.highlight.validation.druid.DruidRuntimeConfig druidRuntime) {
        this.druidRuntime = druidRuntime == null
            ? new com.baomidou.plugin.idea.mybatisx.highlight.validation.druid.DruidRuntimeConfig()
            : druidRuntime.copy();
    }

    public void updateExcelExportDefaultScope(@NotNull ExcelExportDefaultScope scope) {
        ExcelExportSettingsState current = getExcelExport().normalized();
        if (current.resolveDefaultScope() == scope) {
            return;
        }
        setExcelExport(current.withDefaultScope(scope));
    }

    public void updateExcelExportHeaderMode(@NotNull ExcelExportHeaderMode mode) {
        ExcelExportSettingsState current = getExcelExport().normalized();
        if (current.resolveHeaderMode() == mode) {
            return;
        }
        setExcelExport(current.withHeaderMode(mode));
    }

    public void updateExcelExportOriginalSql(boolean exportOriginalSql) {
        ExcelExportSettingsState current = getExcelExport().normalized();
        if (current.resolveExportOriginalSql() == exportOriginalSql) {
            return;
        }
        setExcelExport(current.withExportOriginalSql(exportOriginalSql));
    }

    public void addExcelExportSettingsChangeListener(@NotNull Runnable listener) {
        excelExportSettingsChangeListeners.add(listener);
    }

    public void removeExcelExportSettingsChangeListener(@NotNull Runnable listener) {
        excelExportSettingsChangeListeners.remove(listener);
    }

    public void notifyExcelExportSettingsChanged() {
        for (Runnable listener : excelExportSettingsChangeListeners) {
            listener.run();
        }
    }

    @Nullable
    @Override
    public MybatisXSettings getState() {
        return this;
    }

    @Override
    public void loadState(@NotNull MybatisXSettings state) {
        Boolean legacyFlag = state.getUseJdk17TextBlock();
        Boolean legacySqlValidation = state.getEnableSqlSyntaxValidation();
        String incomingValidationMode = state.getSqlValidationMode();
        XmlSerializerUtil.copyBean(state, this);
        // One-time silent migration from legacy useJdk17TextBlock=false to unified annotationSqlStyle
        if (Boolean.FALSE.equals(this.useJdk17TextBlock) || Boolean.FALSE.equals(legacyFlag)) {
            if (getSqlFormatter().getAnnotationSqlStyle() == null) {
                getSqlFormatter().setAnnotationSqlStyle(
                    com.baomidou.plugin.idea.mybatisx.format.config.AnnotationSqlStyle.STRING_CONCAT.name()
                );
            }
            this.useJdk17TextBlock = null;
        }
        // One-time silent migration from legacy boolean enableSqlSyntaxValidation to 3-state SqlValidationMode
        if (incomingValidationMode == null || incomingValidationMode.isBlank()) {
            this.sqlValidationMode = (Boolean.TRUE.equals(legacySqlValidation) || Boolean.TRUE.equals(this.enableSqlSyntaxValidation))
                ? com.baomidou.plugin.idea.mybatisx.format.config.SqlValidationMode.ALWAYS.name()
                : com.baomidou.plugin.idea.mybatisx.format.config.SqlValidationMode.AUTO.name();
            this.enableSqlSyntaxValidation = null;
        }
    }

    public enum MapperIcon {
        DEFAULT,
        BIRD
    }
}
