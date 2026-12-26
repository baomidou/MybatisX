package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.format.config.ConfigValidationException;
import com.baomidou.plugin.idea.mybatisx.format.config.CustomDialectConfig;
import com.baomidou.plugin.idea.mybatisx.format.config.SqlFormatterConfig;
import com.baomidou.plugin.idea.mybatisx.highlight.SqlLanguageResolver;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.rules.SqlValidationRuleRegistry;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.options.ConfigurationException;
import com.intellij.openapi.options.SearchableConfigurable;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Parent Settings group under {@code Settings -> Tools -> MybatisX -> SQL Language & Editing}.
 * <p>
 * Hosts the shared global default SQL dialect and custom SQL dialects, and groups
 * {@link SqlFormatterConfigurable} and {@link SqlHighlightingConfigurable} as child pages.
 */
public class SqlLanguageConfigurable implements SearchableConfigurable, Configurable.Composite {

    public static final String ID = "mybatisx.sqlLanguage";

    private final MybatisXSettings settings;
    private final SettingsSessionContext sessionContext;
    private SqlLanguageSettingsPanel panel;
    private Configurable[] children;
    private Runnable languageChangeListener;
    private SettingsSessionContext.SqlDialectDraftListener dialectDraftListener;

    public SqlLanguageConfigurable() {
        this(new SettingsSessionContext());
    }

    public SqlLanguageConfigurable(@NotNull SettingsSessionContext sessionContext) {
        this.settings = MybatisXSettings.getInstance();
        this.sessionContext = sessionContext;
    }

    @Override
    public @NotNull String getId() {
        return ID;
    }

    @Override
    public @Nls String getDisplayName() {
        return MybatisXBundle.message("settings.sqlLanguage.displayName");
    }

    @Override
    public Configurable @NotNull [] getConfigurables() {
        if (children == null) {
            children = new Configurable[]{
                new SqlFormatterConfigurable(sessionContext),
                new SqlHighlightingConfigurable(sessionContext)
            };
        }
        return children;
    }

    @Override
    public @Nullable JComponent createComponent() {
        if (panel == null) {
            panel = new SqlLanguageSettingsPanel((dialect, custom) ->
                sessionContext.updateSqlDialectDraft(dialect, custom, this)
            );
        }
        if (languageChangeListener == null) {
            languageChangeListener = () -> {
                if (panel != null) {
                    panel.applyTexts();
                }
            };
            settings.addLanguageChangeListener(languageChangeListener);
        }
        if (dialectDraftListener == null) {
            dialectDraftListener = (dialect, custom, source) -> {
                if (source != this && panel != null) {
                    panel.loadDialectState(dialect, custom);
                }
            };
            sessionContext.addSqlDialectListener(dialectDraftListener);
        }
        panel.applyTexts();
        panel.loadDialectState(sessionContext.getSqlDialectDraft(), sessionContext.getCustomDialectsDraftCopy());
        panel.loadValidationRulesJson(settings.getSqlFormatter().getValidationRulesJson());
        panel.loadForeachCompletionState(settings.getForeachCompletion());
        return panel.getRootPanel();
    }

    @Override
    public boolean isModified() {
        if (panel == null) {
            return false;
        }
        SqlFormatterSettingsState savedState = settings.getSqlFormatter();
        String savedDialect = (savedState.getDialect() == null || savedState.getDialect().isBlank())
            ? "ansi"
            : savedState.getDialect().trim();
        Map<String, CustomDialectConfig> savedCustom = extractCustomDialects(savedState);
        String savedRules = savedState.getValidationRulesJson() == null ? "" : savedState.getValidationRulesJson().trim();
        return !Objects.equals(panel.getSelectedDialect(), savedDialect)
            || !SettingsSessionContext.customDialectMapsEqual(panel.getCustomDialectsCopy(), savedCustom)
            || !Objects.equals(panel.getValidationRulesJson(), savedRules)
            || !Objects.equals(panel.getForeachCompletionStateCopy(), settings.getForeachCompletion());
    }

    @Override
    public void apply() throws ConfigurationException {
        if (panel == null) {
            return;
        }
        String nextDialect = panel.getSelectedDialect();
        Map<String, CustomDialectConfig> nextCustom = panel.getCustomDialectsCopy();
        String nextRules = panel.getValidationRulesJson();

        String rulesError = SqlValidationRuleRegistry.validateRulesJson(nextRules);
        if (rulesError != null) {
            throw new ConfigurationException(
                MybatisXBundle.message("settings.sqlLanguage.validationRules.invalid", rulesError)
            );
        }

        // Validate dialect & custom dialect inheritance chain before persisting
        SqlFormatterConfig validator = settings.getSqlFormatter().toSqlFormatterConfig();
        validator.setDialect(nextDialect);
        validator.setCustomDialects(nextCustom);
        try {
            validator.resolve();
        } catch (ConfigValidationException ex) {
            throw new ConfigurationException(ex.getMessage());
        }

        SqlFormatterSettingsState state = settings.getSqlFormatter();
        String prevDialect = state.getDialect();
        Map<String, CustomDialectConfig> prevCustom = extractCustomDialects(state);
        String prevRules = state.getValidationRulesJson() == null ? "" : state.getValidationRulesJson().trim();

        state.setDialect(nextDialect);
        state.setValidationRulesJson(nextRules.isEmpty() ? null : nextRules);
        Map<String, SqlFormatterSettingsState.CustomDialectState> persistedCustom = new LinkedHashMap<>();
        for (Map.Entry<String, CustomDialectConfig> entry : nextCustom.entrySet()) {
            persistedCustom.put(entry.getKey(), SqlFormatterSettingsState.CustomDialectState.from(entry.getValue()));
        }
        state.setCustomDialects(persistedCustom);
        settings.setForeachCompletion(panel.getForeachCompletionStateCopy());
        sessionContext.updateSqlDialectDraft(nextDialect, nextCustom, this);

        boolean dialectChanged = !Objects.equals(prevDialect, nextDialect)
            || !SettingsSessionContext.customDialectMapsEqual(prevCustom, nextCustom)
            || !Objects.equals(prevRules, nextRules);
        if (dialectChanged) {
            SqlLanguageResolver.invalidateAndRefreshEditors(true);
        }
    }

    @Override
    public void reset() {
        sessionContext.resetSqlDialectFromState(null);
        if (panel != null) {
            panel.applyTexts();
            panel.loadDialectState(sessionContext.getSqlDialectDraft(), sessionContext.getCustomDialectsDraftCopy());
            panel.loadValidationRulesJson(settings.getSqlFormatter().getValidationRulesJson());
            panel.loadForeachCompletionState(settings.getForeachCompletion());
        }
    }

    @Override
    public void disposeUIResources() {
        if (languageChangeListener != null) {
            settings.removeLanguageChangeListener(languageChangeListener);
            languageChangeListener = null;
        }
        if (dialectDraftListener != null) {
            sessionContext.removeSqlDialectListener(dialectDraftListener);
            dialectDraftListener = null;
        }
        panel = null;
    }

    private static @NotNull Map<String, CustomDialectConfig> extractCustomDialects(@Nullable SqlFormatterSettingsState state) {
        Map<String, CustomDialectConfig> out = new LinkedHashMap<>();
        if (state != null && state.getCustomDialects() != null) {
            for (Map.Entry<String, SqlFormatterSettingsState.CustomDialectState> entry : state.getCustomDialects().entrySet()) {
                if (entry.getKey() != null && !entry.getKey().isBlank() && entry.getValue() != null) {
                    out.put(entry.getKey().trim(), entry.getValue().toCustomDialectConfig());
                }
            }
        }
        return out;
    }
}
