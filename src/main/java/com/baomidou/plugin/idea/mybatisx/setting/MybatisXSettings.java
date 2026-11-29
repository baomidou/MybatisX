package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.setting.config.StatementGenerators;
import com.google.common.base.Joiner;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.PersistentStateComponent;
import com.intellij.openapi.components.RoamingType;
import com.intellij.openapi.components.State;
import com.intellij.openapi.components.Storage;
import com.intellij.util.xmlb.XmlSerializerUtil;
import lombok.Getter;
import lombok.Setter;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.Serializable;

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
     * 是否展示 SQL 格式化配置选项（默认关闭，在 MybatisX 主配置中控制，供开发者调试）
     */
    private Boolean showSqlFormatterOptions;
    /**
     * 是否显示 "Format SQL (MyBatisX)" 菜单动作（默认开启）
     */
    private Boolean showFormatSqlAction;
    /**
     * SQL 格式化全局配置
     */
    private SqlFormatterSettingsState sqlFormatter;
    /**
     * Annotation 生成 SQL 时是否使用 JDK 17+ Text Block（"""）语法（默认开启）
     */
    private Boolean useJdk17TextBlock;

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
        if (service.showSqlFormatterOptions == null) {
            service.showSqlFormatterOptions = Boolean.FALSE;
        }
        if (service.showFormatSqlAction == null) {
            service.showFormatSqlAction = Boolean.TRUE;
        }
        if (service.sqlFormatter == null) {
            service.sqlFormatter = new SqlFormatterSettingsState();
        }
        if (service.useJdk17TextBlock == null) {
            service.useJdk17TextBlock = Boolean.TRUE;
        }
        return service;
    }

    public boolean isUseJdk17TextBlock() {
        return !Boolean.FALSE.equals(useJdk17TextBlock);
    }

    public boolean isSqlFormatterEnabled() {
        return !Boolean.FALSE.equals(enableSqlFormatter);
    }

    public boolean isShowSqlFormatterOptions() {
        return Boolean.TRUE.equals(showSqlFormatterOptions);
    }

    public boolean isShowFormatSqlAction() {
        return !Boolean.FALSE.equals(showFormatSqlAction);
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
        XmlSerializerUtil.copyBean(state, this);
    }

    public enum MapperIcon {
        DEFAULT,
        BIRD
    }
}
