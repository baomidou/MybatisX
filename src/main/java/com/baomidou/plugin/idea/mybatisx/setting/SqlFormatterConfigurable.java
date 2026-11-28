package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.format.config.ConfigValidationException;
import com.intellij.openapi.options.ConfigurationException;
import com.intellij.openapi.options.SearchableConfigurable;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;

/**
 * Global IntelliJ Settings configurable for MybatisX SQL & MyBatis formatter options.
 */
public class SqlFormatterConfigurable implements SearchableConfigurable {
    private final MybatisXSettings settings;
    private SqlFormatterSettingsPanel panel;

    public SqlFormatterConfigurable() {
        this.settings = MybatisXSettings.getInstance();
    }

    @Override
    public @NotNull String getId() {
        return "mybatisx.sqlFormatter";
    }

    @Override
    public @Nls String getDisplayName() {
        return "SQL Formatter";
    }

    @Override
    public @Nullable JComponent createComponent() {
        if (panel == null) {
            panel = new SqlFormatterSettingsPanel();
        }
        panel.loadFrom(settings.getSqlFormatter());
        panel.setSqlFormattingEnabled(settings.isSqlFormatterEnabled());
        panel.setOptionsVisible(settings.isShowSqlFormatterOptions());
        return panel.getRootPanel();
    }

    @Override
    public boolean isModified() {
        if (panel == null || !settings.isShowSqlFormatterOptions()) {
            return false;
        }
        return panel.isSqlFormattingEnabled() != settings.isSqlFormatterEnabled()
            || !panel.toSettingsState().equals(settings.getSqlFormatter());
    }

    @Override
    public void apply() throws ConfigurationException {
        if (panel == null) {
            return;
        }
        try {
            var cfg = panel.toSqlFormatterConfig();
            cfg.resolve();
            settings.setEnableSqlFormatter(panel.isSqlFormattingEnabled());
            settings.getSqlFormatter().applyFrom(cfg);
        } catch (ConfigValidationException ex) {
            throw new ConfigurationException(ex.getMessage());
        }
    }

    @Override
    public void reset() {
        if (panel != null) {
            panel.loadFrom(settings.getSqlFormatter());
            panel.setSqlFormattingEnabled(settings.isSqlFormatterEnabled());
            panel.setOptionsVisible(settings.isShowSqlFormatterOptions());
        }
    }

    @Override
    public void disposeUIResources() {
        panel = null;
    }
}
