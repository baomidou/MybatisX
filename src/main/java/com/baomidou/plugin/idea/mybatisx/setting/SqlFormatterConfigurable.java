package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.format.config.ConfigValidationException;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.intellij.openapi.options.ConfigurationException;
import com.intellij.openapi.options.SearchableConfigurable;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;

/**
 * Global IntelliJ Settings configurable for MybatisX SQL & MyBatis formatter options under
 * {@code Settings -> Tools -> MybatisX -> SQL Language & Editing -> SQL Formatter}.
 */
public class SqlFormatterConfigurable implements SearchableConfigurable {

    public static final String ID = "mybatisx.sqlFormatter";

    private final MybatisXSettings settings;
    private final @Nullable SettingsSessionContext sessionContext;
    private SqlFormatterSettingsPanel panel;
    private Runnable languageChangeListener;
    private SettingsSessionContext.SqlDialectDraftListener dialectDraftListener;

    public SqlFormatterConfigurable() {
        this(null);
    }

    public SqlFormatterConfigurable(@Nullable SettingsSessionContext sessionContext) {
        this.settings = MybatisXSettings.getInstance();
        this.sessionContext = sessionContext;
    }

    @Override
    public @NotNull String getId() {
        return ID;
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
        if (sessionContext != null && dialectDraftListener == null) {
            dialectDraftListener = (dialect, custom, source) -> {
                if (source != this && panel != null) {
                    panel.syncExternalDialect(dialect, custom);
                }
            };
            sessionContext.addSqlDialectListener(dialectDraftListener);
        }
        panel.applyTexts();
        panel.loadFrom(settings.getSqlFormatter());
        if (sessionContext != null) {
            panel.syncExternalDialect(sessionContext.getSqlDialectDraft(), sessionContext.getCustomDialectsDraftCopy());
        }
        panel.setSqlFormattingEnabled(settings.isSqlFormatterEnabled());
        panel.setReformatStatementAtCaretOnly(settings.isReformatStatementAtCaretOnly());
        return panel.getRootPanel();
    }

    @Override
    public boolean isModified() {
        if (panel == null) {
            return false;
        }
        SqlFormatterSettingsState draftState = panel.toSettingsState().normalized();
        SqlFormatterSettingsState savedState = settings.getSqlFormatter().normalized();
        // Dialect and custom dialects are owned exclusively by SqlLanguageConfigurable
        draftState.setDialect(savedState.getDialect());
        draftState.setCustomDialects(savedState.getCustomDialects());
        return panel.isSqlFormattingEnabled() != settings.isSqlFormatterEnabled()
            || panel.isReformatStatementAtCaretOnly() != settings.isReformatStatementAtCaretOnly()
            || !draftState.equals(savedState);
    }

    @Override
    public void apply() throws ConfigurationException {
        if (panel == null) {
            return;
        }
        try {
            var cfg = panel.toSqlFormatterConfig();
            cfg.resolve();
            SqlFormatterSettingsState target = settings.getSqlFormatter();
            String ownedDialect = target.getDialect();
            var ownedCustomDialects = target.getCustomDialects();

            settings.setEnableSqlFormatter(panel.isSqlFormattingEnabled());
            settings.setReformatStatementAtCaretOnly(panel.isReformatStatementAtCaretOnly());
            target.applyFrom(cfg);
            target.setDialect(ownedDialect);
            target.setCustomDialects(ownedCustomDialects);
            target.setConfigFileOrder(panel.toSettingsState().getConfigFileOrder());
        } catch (ConfigValidationException ex) {
            throw new ConfigurationException(ex.getMessage());
        }
    }

    @Override
    public void reset() {
        if (panel != null) {
            panel.applyTexts();
            panel.loadFrom(settings.getSqlFormatter());
            if (sessionContext != null) {
                panel.syncExternalDialect(sessionContext.getSqlDialectDraft(), sessionContext.getCustomDialectsDraftCopy());
            }
            panel.setSqlFormattingEnabled(settings.isSqlFormatterEnabled());
            panel.setReformatStatementAtCaretOnly(settings.isReformatStatementAtCaretOnly());
        }
    }

    @Override
    public void disposeUIResources() {
        if (languageChangeListener != null) {
            settings.removeLanguageChangeListener(languageChangeListener);
            languageChangeListener = null;
        }
        if (sessionContext != null && dialectDraftListener != null) {
            sessionContext.removeSqlDialectListener(dialectDraftListener);
            dialectDraftListener = null;
        }
        if (panel != null) {
            panel.dispose();
            panel = null;
        }
    }
}
