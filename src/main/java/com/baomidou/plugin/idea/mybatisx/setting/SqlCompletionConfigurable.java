package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.intellij.openapi.options.ConfigurationException;
import com.intellij.openapi.options.SearchableConfigurable;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;
import java.util.Objects;

/**
 * Dedicated Settings submenu under
 * {@code Settings -> Tools -> MybatisX -> SQL Language & Editing -> SQL Smart Completion}
 * controlling smart {@code <if>}, {@code <foreach>}, {@code <include>}, dynamic tag, and SQL syntax
 * completion behavior and customizable template libraries.
 */
public class SqlCompletionConfigurable implements SearchableConfigurable {

    public static final String ID = "mybatisx.sqlCompletion";

    private final MybatisXSettings settings;
    private final @Nullable SettingsSessionContext sessionContext;
    private SqlCompletionSettingsPanel panel;
    private Runnable languageChangeListener;
    private SettingsSessionContext.SqlDialectDraftListener dialectDraftListener;

    public SqlCompletionConfigurable() {
        this(null);
    }

    public SqlCompletionConfigurable(@Nullable SettingsSessionContext sessionContext) {
        this.settings = MybatisXSettings.getInstance();
        this.sessionContext = sessionContext;
    }

    @Override
    public @NotNull String getId() {
        return ID;
    }

    @Override
    public @Nls String getDisplayName() {
        return MybatisXBundle.message("settings.sqlCompletion.displayName");
    }

    @Override
    public @Nullable JComponent createComponent() {
        if (panel == null) {
            panel = new SqlCompletionSettingsPanel();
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
                if (panel != null) {
                    panel.updateInheritedDialect(dialect, custom);
                }
            };
            sessionContext.addSqlDialectListener(dialectDraftListener);
        }
        panel.applyTexts();
        panel.loadFrom(settings.getSqlCompletion(), settings.getForeachCompletion());
        if (sessionContext != null) {
            panel.updateInheritedDialect(sessionContext.getSqlDialectDraft(), sessionContext.getCustomDialectsDraftCopy());
        } else {
            panel.updateInheritedDialect(settings.getSqlFormatter().getDialect(), null);
        }
        return panel.getRootPanel();
    }

    @Override
    public boolean isModified() {
        if (panel == null) {
            return false;
        }
        return !Objects.equals(panel.getSqlCompletionStateCopy(), settings.getSqlCompletion())
            || !Objects.equals(panel.getForeachCompletionStateCopy(), settings.getForeachCompletion());
    }

    @Override
    public void apply() throws ConfigurationException {
        if (panel == null) {
            return;
        }
        settings.setSqlCompletion(panel.getSqlCompletionStateCopy());
        settings.setForeachCompletion(panel.getForeachCompletionStateCopy());
    }

    @Override
    public void reset() {
        if (panel != null) {
            panel.applyTexts();
            panel.loadFrom(settings.getSqlCompletion(), settings.getForeachCompletion());
            if (sessionContext != null) {
                panel.updateInheritedDialect(sessionContext.getSqlDialectDraft(), sessionContext.getCustomDialectsDraftCopy());
            } else {
                panel.updateInheritedDialect(settings.getSqlFormatter().getDialect(), null);
            }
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
