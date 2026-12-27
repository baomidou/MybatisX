package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.datasource.model.DataSourceBindingScope;
import com.baomidou.plugin.idea.mybatisx.datasource.model.DataSourceProviderMode;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.MybatisXDataSourceState;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.options.SearchableConfigurable;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;

/**
 * Parent Settings group under {@code Settings -> Tools -> MybatisX -> Data Sources & Query}.
 * <p>
 * Owns {@link DataSourceProviderMode} and groups all MyBatisX data-source / query-result child
 * configurables ({@link DataSourceConfigurable}, {@link DataExtractorConfigurable},
 * {@link ExcelExportConfigurable}) so they cascade live when the provider mode changes.
 */
public class DataSourceQueryConfigurable implements SearchableConfigurable, Configurable.Composite {

    public static final String ID = "mybatisx.dataSourceQuery";

    private final MybatisXSettings settings;
    private final SettingsSessionContext sessionContext;
    private DataSourceQuerySettingsPanel panel;
    private Configurable[] children;
    private Runnable languageChangeListener;
    private SettingsSessionContext.ValidateTagSqlSyntaxDraftListener validateTagSqlListener;

    public DataSourceQueryConfigurable() {
        this(new SettingsSessionContext());
    }

    public DataSourceQueryConfigurable(@NotNull SettingsSessionContext sessionContext) {
        this.settings = MybatisXSettings.getInstance();
        this.sessionContext = sessionContext;
    }

    @Override
    public @NotNull String getId() {
        return ID;
    }

    @Override
    public @Nls String getDisplayName() {
        return MybatisXBundle.message("settings.dataSourceQuery.displayName");
    }

    @Override
    public Configurable @NotNull [] getConfigurables() {
        if (children == null) {
            children = new Configurable[]{
                new DataSourceConfigurable(sessionContext),
                new DataExtractorConfigurable(sessionContext),
                new ExcelExportConfigurable(sessionContext)
            };
        }
        return children;
    }

    @Override
    public @Nullable JComponent createComponent() {
        if (panel == null) {
            panel = new DataSourceQuerySettingsPanel(
                sessionContext.isDatabasePluginAvailable(),
                sessionContext::setProviderModeDraft,
                enabled -> sessionContext.setValidateTagSqlSyntaxDraft(enabled, this)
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
        if (validateTagSqlListener == null) {
            validateTagSqlListener = (enabled, source) -> {
                if (source != this && panel != null) {
                    panel.setValidateTagSqlSyntax(enabled);
                }
            };
            sessionContext.addValidateTagSqlSyntaxListener(validateTagSqlListener);
        }
        MybatisXDataSourceState state = MybatisXDataSourceState.getInstance();
        panel.applyTexts();
        panel.setSelectedMode(sessionContext.getProviderModeDraft());
        panel.setBindingScope(state.resolveBindingScope());
        panel.setSyncIdeaSqlResolutionScope(state.isSyncIdeaSqlResolutionScope());
        panel.setShowMapperXmlDataSourceBar(state.isShowMapperXmlDataSourceBar());
        panel.setValidateTagSqlSyntax(sessionContext.isValidateTagSqlSyntaxDraft());
        return panel.getRootPanel();
    }

    @Override
    public boolean isModified() {
        if (panel == null) {
            return false;
        }
        MybatisXDataSourceState state = MybatisXDataSourceState.getInstance();
        DataSourceProviderMode saved = state.resolveProviderMode(sessionContext.isDatabasePluginAvailable());
        return panel.getSelectedMode() != saved
            || panel.getSelectedBindingScope() != state.resolveBindingScope()
            || panel.isSyncIdeaSqlResolutionScope() != state.isSyncIdeaSqlResolutionScope()
            || panel.isShowMapperXmlDataSourceBar() != state.isShowMapperXmlDataSourceBar()
            || panel.isValidateTagSqlSyntax() != state.isValidateTagSqlSyntax();
    }

    @Override
    public void apply() {
        if (panel == null) {
            return;
        }
        DataSourceProviderMode selected = panel.getSelectedMode();
        DataSourceBindingScope bindingScope = panel.getSelectedBindingScope();
        boolean syncIdeaScope = panel.isSyncIdeaSqlResolutionScope();
        boolean showXmlDataSourceBar = panel.isShowMapperXmlDataSourceBar();
        boolean validateTagSql = panel.isValidateTagSqlSyntax();
        MybatisXDataSourceState state = MybatisXDataSourceState.getInstance();
        state.setProviderMode(selected);
        state.setBindingScope(bindingScope);
        state.setSyncIdeaSqlResolutionScope(syncIdeaScope);
        state.setShowMapperXmlDataSourceBar(showXmlDataSourceBar);
        state.setValidateTagSqlSyntax(validateTagSql);
        sessionContext.setProviderModeDraft(selected);
        sessionContext.setValidateTagSqlSyntaxDraft(validateTagSql, this);
        state.notifyChanged();
    }

    @Override
    public void reset() {
        sessionContext.resetProviderModeFromState();
        sessionContext.resetValidateTagSqlSyntaxFromState(null);
        if (panel != null) {
            MybatisXDataSourceState state = MybatisXDataSourceState.getInstance();
            panel.applyTexts();
            panel.setSelectedMode(sessionContext.getProviderModeDraft());
            panel.setBindingScope(state.resolveBindingScope());
            panel.setSyncIdeaSqlResolutionScope(state.isSyncIdeaSqlResolutionScope());
            panel.setShowMapperXmlDataSourceBar(state.isShowMapperXmlDataSourceBar());
            panel.setValidateTagSqlSyntax(sessionContext.isValidateTagSqlSyntaxDraft());
        }
    }

    @Override
    public void disposeUIResources() {
        if (languageChangeListener != null) {
            settings.removeLanguageChangeListener(languageChangeListener);
            languageChangeListener = null;
        }
        if (validateTagSqlListener != null) {
            sessionContext.removeValidateTagSqlSyntaxListener(validateTagSqlListener);
            validateTagSqlListener = null;
        }
        panel = null;
    }
}
