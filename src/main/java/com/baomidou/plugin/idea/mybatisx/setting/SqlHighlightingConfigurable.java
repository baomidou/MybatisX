package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.datasource.storage.MybatisXDataSourceState;
import com.baomidou.plugin.idea.mybatisx.format.config.SqlHighlightingMode;
import com.baomidou.plugin.idea.mybatisx.format.config.SqlValidationMode;
import com.baomidou.plugin.idea.mybatisx.format.config.XmlComparisonFixStrategy;
import com.baomidou.plugin.idea.mybatisx.format.dialect.DbVersion;
import com.baomidou.plugin.idea.mybatisx.highlight.MyBatisXSqlColorSchemeHelper;
import com.baomidou.plugin.idea.mybatisx.highlight.SqlLanguageResolver;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.intellij.openapi.options.ConfigurationException;
import com.intellij.openapi.options.SearchableConfigurable;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;
import java.util.Objects;

/**
 * Dedicated Settings submenu under {@code Settings -> Tools -> MybatisX -> SQL Highlighting & Validation}
 * controlling MyBatisX built-in SQL syntax highlighting, standalone {@code .sql} file fallback support
 * for Community Edition, and Druid SQL syntax validation. Global SQL dialect is managed centrally in
 * {@link SqlLanguageConfigurable}.
 */
public class SqlHighlightingConfigurable implements SearchableConfigurable {

    public static final String ID = "mybatisx.sqlHighlighting";

    private final MybatisXSettings settings;
    private final @Nullable SettingsSessionContext sessionContext;
    private SqlHighlightingSettingsPanel panel;
    private Runnable languageChangeListener;
    private SettingsSessionContext.SqlDialectDraftListener dialectDraftListener;
    private SettingsSessionContext.ValidateTagSqlSyntaxDraftListener validateTagSqlListener;

    public SqlHighlightingConfigurable() {
        this(null);
    }

    public SqlHighlightingConfigurable(@Nullable SettingsSessionContext sessionContext) {
        this.settings = MybatisXSettings.getInstance();
        this.sessionContext = sessionContext;
    }

    @Override
    public @NotNull String getId() {
        return ID;
    }

    @Override
    public @Nls String getDisplayName() {
        return MybatisXBundle.message("settings.sqlHighlighting.displayName");
    }

    @Override
    public @Nullable JComponent createComponent() {
        if (panel == null) {
            panel = new SqlHighlightingSettingsPanel();
            if (sessionContext != null) {
                panel.setOnValidateTagSqlSyntaxChanged(enabled ->
                    sessionContext.setValidateTagSqlSyntaxDraft(enabled, this)
                );
            }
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
        if (sessionContext != null && validateTagSqlListener == null) {
            validateTagSqlListener = (enabled, source) -> {
                if (source != this && panel != null) {
                    panel.setValidateTagSqlSyntax(enabled);
                }
            };
            sessionContext.addValidateTagSqlSyntaxListener(validateTagSqlListener);
        }
        panel.applyTexts();
        panel.loadFrom(settings);
        if (sessionContext != null) {
            panel.updateInheritedDialect(sessionContext.getSqlDialectDraft(), sessionContext.getCustomDialectsDraftCopy());
            panel.setValidateTagSqlSyntax(sessionContext.isValidateTagSqlSyntaxDraft());
        }
        return panel.getRootPanel();
    }

    @Override
    public boolean isModified() {
        if (panel == null) {
            return false;
        }
        return panel.getSqlHighlightingMode() != settings.getSqlHighlightingModeOption()
            || panel.isHighlightStandaloneSqlFiles() != settings.isSqlHighlightStandaloneSqlFiles()
            || panel.getSqlValidationMode() != settings.getSqlValidationModeOption()
            || panel.isValidateTagSqlSyntax() != MybatisXDataSourceState.isValidateTagSqlSyntaxSafe()
            || panel.getXmlComparisonFixStrategy() != settings.getXmlComparisonFixStrategyOption()
            || panel.isDateParamInlayHintsEnabled() != settings.isDateParamInlayHintsEnabled()
            || panel.getDateParamHintDisplayStyle() != settings.getDateParamHintDisplayStyleOption()
            || !Objects.equals(panel.getKeywordVersionSettings(), settings.getSqlKeywordVersion().normalized())
            || panel.hasPendingColorOverrides();
    }

    @Override
    public void apply() throws ConfigurationException {
        if (panel == null) {
            return;
        }
        SqlKeywordVersionSettingsState nextKeywordVersion = panel.getKeywordVersionSettings();
        validateDefaultVersionInput("MySQL", nextKeywordVersion.getMysqlDefaultVersion());
        validateDefaultVersionInput("PostgreSQL", nextKeywordVersion.getPostgresqlDefaultVersion());
        validateDefaultVersionInput("Oracle", nextKeywordVersion.getOracleDefaultVersion());

        SqlHighlightingMode prevHighlight = settings.getSqlHighlightingModeOption();
        boolean prevStandalone = settings.isSqlHighlightStandaloneSqlFiles();
        SqlValidationMode prevValidation = settings.getSqlValidationModeOption();
        boolean prevValidateTagSql = MybatisXDataSourceState.isValidateTagSqlSyntaxSafe();
        XmlComparisonFixStrategy prevFixStrategy = settings.getXmlComparisonFixStrategyOption();
        boolean prevDateParamInlay = settings.isDateParamInlayHintsEnabled();
        DateParamHintDisplayStyle prevDateParamStyle = settings.getDateParamHintDisplayStyleOption();
        SqlKeywordVersionSettingsState prevKeywordVersion = settings.getSqlKeywordVersion().normalized();

        SqlHighlightingMode nextHighlight = panel.getSqlHighlightingMode();
        boolean nextStandalone = panel.isHighlightStandaloneSqlFiles();
        SqlValidationMode nextValidation = panel.getSqlValidationMode();
        boolean nextValidateTagSql = panel.isValidateTagSqlSyntax();
        XmlComparisonFixStrategy nextFixStrategy = panel.getXmlComparisonFixStrategy();
        boolean nextDateParamInlay = panel.isDateParamInlayHintsEnabled();
        DateParamHintDisplayStyle nextDateParamStyle = panel.getDateParamHintDisplayStyle();

        settings.setSqlHighlightingModeOption(nextHighlight);
        settings.setSqlHighlightStandaloneSqlFiles(nextStandalone);
        settings.setSqlValidationModeOption(nextValidation);
        settings.setXmlComparisonFixStrategyOption(nextFixStrategy);
        settings.setDateParamInlayHintsEnabled(nextDateParamInlay);
        settings.setDateParamHintDisplayStyleOption(nextDateParamStyle);
        settings.setSqlKeywordVersion(nextKeywordVersion);

        boolean tagValidationChanged = prevValidateTagSql != nextValidateTagSql;
        if (tagValidationChanged) {
            MybatisXDataSourceState dsState = MybatisXDataSourceState.getInstance();
            dsState.setValidateTagSqlSyntax(nextValidateTagSql);
            dsState.notifyChanged();
        }
        if (sessionContext != null) {
            sessionContext.setValidateTagSqlSyntaxDraft(nextValidateTagSql, this);
        }

        boolean dateParamChanged = prevDateParamInlay != nextDateParamInlay || prevDateParamStyle != nextDateParamStyle;
        boolean keywordVersionChanged = !Objects.equals(prevKeywordVersion, nextKeywordVersion);
        boolean colorsChanged = MyBatisXSqlColorSchemeHelper.applyColorOverrides(panel.getDraftColorOverrides());
        panel.clearDraftColorOverrides();
        boolean highlightChanged = prevHighlight != nextHighlight || prevStandalone != nextStandalone || keywordVersionChanged;
        boolean validationChanged = prevValidation != nextValidation || prevFixStrategy != nextFixStrategy || tagValidationChanged;
        if (highlightChanged || validationChanged || dateParamChanged || colorsChanged) {
            SqlLanguageResolver.invalidateAndRefreshEditors(highlightChanged);
        }
    }

    private static void validateDefaultVersionInput(@NotNull String dialectDisplay,
                                                    @Nullable String rawVersion) throws ConfigurationException {
        if (!DbVersion.isValidUserInput(rawVersion)) {
            throw new ConfigurationException(
                MybatisXBundle.message("sqlHighlighting.error.invalidDbVersion", dialectDisplay, rawVersion)
            );
        }
    }

    @Override
    public void reset() {
        if (panel != null) {
            panel.applyTexts();
            panel.loadFrom(settings);
            if (sessionContext != null) {
                panel.updateInheritedDialect(sessionContext.getSqlDialectDraft(), sessionContext.getCustomDialectsDraftCopy());
                panel.setValidateTagSqlSyntax(sessionContext.isValidateTagSqlSyntaxDraft());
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
        if (sessionContext != null && validateTagSqlListener != null) {
            sessionContext.removeValidateTagSqlSyntaxListener(validateTagSqlListener);
            validateTagSqlListener = null;
        }
        if (panel != null) {
            panel.dispose();
            panel = null;
        }
    }
}
