package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.format.config.ConfigValidationException;
import com.baomidou.plugin.idea.mybatisx.format.config.SqlHighlightingMode;
import com.baomidou.plugin.idea.mybatisx.highlight.SqlLanguageResolver;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import java.util.Objects;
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
    private Runnable languageChangeListener;

    public SqlFormatterConfigurable() {
        this.settings = MybatisXSettings.getInstance();
    }

    @Override
    public @NotNull String getId() {
        return "mybatisx.sqlFormatter";
    }

    @Override
    public @Nls String getDisplayName() {
        return MybatisXBundle.message("settings.sqlFormatter.displayName");
    }

    @Override
    public @Nullable JComponent createComponent() {
        if (panel == null) {
            panel = new SqlFormatterSettingsPanel();
        }
        if (languageChangeListener == null) {
            languageChangeListener = () -> {
                if (panel != null) {
                    panel.applyTexts();
                }
            };
            settings.addLanguageChangeListener(languageChangeListener);
        }
        panel.applyTexts();
        panel.loadFrom(settings.getSqlFormatter());
        panel.setSqlFormattingEnabled(settings.isSqlFormatterEnabled());
        panel.setReformatStatementAtCaretOnly(settings.isReformatStatementAtCaretOnly());
        panel.setSqlHighlightingMode(settings.getSqlHighlightingModeOption());
        panel.setSqlSyntaxValidationEnabled(settings.isSqlSyntaxValidationEnabled());
        return panel.getRootPanel();
    }

    @Override
    public boolean isModified() {
        if (panel == null) {
            return false;
        }
        return panel.isSqlFormattingEnabled() != settings.isSqlFormatterEnabled()
            || panel.isReformatStatementAtCaretOnly() != settings.isReformatStatementAtCaretOnly()
            || panel.getSqlHighlightingMode() != settings.getSqlHighlightingModeOption()
            || panel.isSqlSyntaxValidationEnabled() != settings.isSqlSyntaxValidationEnabled()
            || !panel.toSettingsState().normalized().equals(settings.getSqlFormatter().normalized());
    }

    @Override
    public void apply() throws ConfigurationException {
        if (panel == null) {
            return;
        }
        try {
            var cfg = panel.toSqlFormatterConfig();
            cfg.resolve();
            SqlHighlightingMode prevMode = settings.getSqlHighlightingModeOption();
            SqlHighlightingMode nextMode = panel.getSqlHighlightingMode();
            String prevDialect = settings.getSqlFormatter().getDialect();
            var prevCustom = settings.getSqlFormatter().getCustomDialects();
            boolean modeChanged = prevMode != nextMode;
            boolean validationChanged = settings.isSqlSyntaxValidationEnabled() != panel.isSqlSyntaxValidationEnabled();

            settings.setEnableSqlFormatter(panel.isSqlFormattingEnabled());
            settings.setReformatStatementAtCaretOnly(panel.isReformatStatementAtCaretOnly());
            settings.setSqlHighlightingModeOption(nextMode);
            settings.setEnableSqlSyntaxValidation(panel.isSqlSyntaxValidationEnabled());
            settings.getSqlFormatter().applyFrom(cfg);
            settings.getSqlFormatter().setConfigFileOrder(panel.toSettingsState().getConfigFileOrder());

            boolean dialectChanged = !Objects.equals(prevDialect, settings.getSqlFormatter().getDialect())
                || !Objects.equals(prevCustom, settings.getSqlFormatter().getCustomDialects());
            if (modeChanged || dialectChanged || validationChanged) {
                SqlLanguageResolver.invalidateAndRefreshEditors(modeChanged);
            }
        } catch (ConfigValidationException ex) {
            throw new ConfigurationException(ex.getMessage());
        }
    }

    @Override
    public void reset() {
        if (panel != null) {
            panel.applyTexts();
            panel.loadFrom(settings.getSqlFormatter());
            panel.setSqlFormattingEnabled(settings.isSqlFormatterEnabled());
            panel.setReformatStatementAtCaretOnly(settings.isReformatStatementAtCaretOnly());
            panel.setSqlHighlightingMode(settings.getSqlHighlightingModeOption());
            panel.setSqlSyntaxValidationEnabled(settings.isSqlSyntaxValidationEnabled());
        }
    }

    @Override
    public void disposeUIResources() {
        if (languageChangeListener != null) {
            settings.removeLanguageChangeListener(languageChangeListener);
            languageChangeListener = null;
        }
        if (panel != null) {
            panel.dispose();
            panel = null;
        }
    }
}
