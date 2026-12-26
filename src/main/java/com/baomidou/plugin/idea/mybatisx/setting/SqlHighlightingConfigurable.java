package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.datasource.storage.MybatisXDataSourceState;
import com.baomidou.plugin.idea.mybatisx.format.config.SqlHighlightingMode;
import com.baomidou.plugin.idea.mybatisx.format.config.SqlValidationMode;
import com.baomidou.plugin.idea.mybatisx.format.config.XmlComparisonFixStrategy;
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
 * for Community Edition, Druid SQL syntax validation, and analysis dialect selection.
 */
public class SqlHighlightingConfigurable implements SearchableConfigurable {

    public static final String ID = "mybatisx.sqlHighlighting";

    private final MybatisXSettings settings;
    private final @Nullable SettingsSessionContext sessionContext;
    private SqlHighlightingSettingsPanel panel;
    private Runnable languageChangeListener;
    private SettingsSessionContext.SqlDialectDraftListener dialectDraftListener;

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
        panel.loadFrom(settings);
        if (sessionContext != null) {
            panel.updateInheritedDialect(sessionContext.getSqlDialectDraft(), sessionContext.getCustomDialectsDraftCopy());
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
            || !Objects.equals(panel.getSelectedAnalysisDialect(), normalizeDialect(settings.getSqlAnalysisDialect()));
    }

    @Override
    public void apply() throws ConfigurationException {
        if (panel == null) {
            return;
        }
        SqlHighlightingMode prevHighlight = settings.getSqlHighlightingModeOption();
        boolean prevStandalone = settings.isSqlHighlightStandaloneSqlFiles();
        SqlValidationMode prevValidation = settings.getSqlValidationModeOption();
        boolean prevValidateTagSql = MybatisXDataSourceState.isValidateTagSqlSyntaxSafe();
        XmlComparisonFixStrategy prevFixStrategy = settings.getXmlComparisonFixStrategyOption();
        String prevDialect = normalizeDialect(settings.getSqlAnalysisDialect());

        SqlHighlightingMode nextHighlight = panel.getSqlHighlightingMode();
        boolean nextStandalone = panel.isHighlightStandaloneSqlFiles();
        SqlValidationMode nextValidation = panel.getSqlValidationMode();
        boolean nextValidateTagSql = panel.isValidateTagSqlSyntax();
        XmlComparisonFixStrategy nextFixStrategy = panel.getXmlComparisonFixStrategy();
        String nextDialect = panel.getSelectedAnalysisDialect();

        settings.setSqlHighlightingModeOption(nextHighlight);
        settings.setSqlHighlightStandaloneSqlFiles(nextStandalone);
        settings.setSqlValidationModeOption(nextValidation);
        settings.setXmlComparisonFixStrategyOption(nextFixStrategy);
        settings.setSqlAnalysisDialect(nextDialect.isEmpty() ? null : nextDialect);

        boolean tagValidationChanged = prevValidateTagSql != nextValidateTagSql;
        if (tagValidationChanged) {
            MybatisXDataSourceState dsState = MybatisXDataSourceState.getInstance();
            dsState.setValidateTagSqlSyntax(nextValidateTagSql);
            dsState.notifyChanged();
        }

        boolean highlightChanged = prevHighlight != nextHighlight || prevStandalone != nextStandalone;
        boolean dialectChanged = !Objects.equals(prevDialect, nextDialect);
        boolean validationChanged = prevValidation != nextValidation || prevFixStrategy != nextFixStrategy || tagValidationChanged;
        if (highlightChanged || dialectChanged || validationChanged) {
            SqlLanguageResolver.invalidateAndRefreshEditors(highlightChanged || dialectChanged);
        }
    }

    @Override
    public void reset() {
        if (panel != null) {
            panel.applyTexts();
            panel.loadFrom(settings);
            if (sessionContext != null) {
                panel.updateInheritedDialect(sessionContext.getSqlDialectDraft(), sessionContext.getCustomDialectsDraftCopy());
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

    private static @NotNull String normalizeDialect(@Nullable String raw) {
        return raw == null ? "" : raw.trim();
    }
}
