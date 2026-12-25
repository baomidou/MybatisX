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
     * 是否启用 SQL 语法校验（基于 Druid 解析器，默认关闭）
     */
    private Boolean enableSqlSyntaxValidation;
    /**
     * SQL 格式化全局配置
     */
    private SqlFormatterSettingsState sqlFormatter;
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
        if (service.enableSqlSyntaxValidation == null) {
            service.enableSqlSyntaxValidation = Boolean.FALSE;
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
        return Boolean.TRUE.equals(enableSqlSyntaxValidation);
    }

    public SqlFormatterSettingsState getSqlFormatter() {
        if (sqlFormatter == null) {
            sqlFormatter = new SqlFormatterSettingsState();
        }
        return sqlFormatter;
    }

    @Nullable
    @Override
    public MybatisXSettings getState() {
        return this;
    }

    @Override
    public void loadState(@NotNull MybatisXSettings state) {
        Boolean legacyFlag = state.getUseJdk17TextBlock();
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
    }

    public enum MapperIcon {
        DEFAULT,
        BIRD
    }
}
