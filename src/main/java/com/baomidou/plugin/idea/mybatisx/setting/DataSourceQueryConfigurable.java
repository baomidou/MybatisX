package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.datasource.model.DataSourceBindingScope;
import com.baomidou.plugin.idea.mybatisx.datasource.model.DataSourceProviderMode;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.MybatisXDataSourceState;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer;
import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.options.SearchableConfigurable;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManager;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;
import java.util.Objects;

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
        panel.setShowAnnotationSqlInlay(state.isShowAnnotationSqlInlay());
        panel.setShowDefaultMethodSqlInlay(state.isShowDefaultMethodSqlInlay());
        panel.setShowXmlBoundMethodSqlInlay(state.isShowXmlBoundMethodSqlInlay());
        panel.setShowCallerRunSqlGutter(state.isShowCallerRunSqlGutter());
        panel.setDefaultMethodParseMode(state.resolveDefaultMethodParseMode());
        panel.setDefaultMethodLogicDeleteMode(state.resolveDefaultMethodLogicDeleteMode());
        panel.setDefaultLogicDeleteColumn(state.getDefaultLogicDeleteColumn());
        panel.setDefaultLogicNotDeletedValue(state.getDefaultLogicNotDeletedValue());
        panel.setDefaultLogicDeletedValue(state.getDefaultLogicDeletedValue());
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
            || panel.isValidateTagSqlSyntax() != state.isValidateTagSqlSyntax()
            || panel.isShowAnnotationSqlInlay() != state.isShowAnnotationSqlInlay()
            || panel.isShowDefaultMethodSqlInlay() != state.isShowDefaultMethodSqlInlay()
            || panel.isShowXmlBoundMethodSqlInlay() != state.isShowXmlBoundMethodSqlInlay()
            || panel.isShowCallerRunSqlGutter() != state.isShowCallerRunSqlGutter()
            || panel.getDefaultMethodParseMode() != state.resolveDefaultMethodParseMode()
            || panel.getDefaultMethodLogicDeleteMode() != state.resolveDefaultMethodLogicDeleteMode()
            || !Objects.equals(panel.getDefaultLogicDeleteColumn(), state.getDefaultLogicDeleteColumn())
            || !Objects.equals(panel.getDefaultLogicNotDeletedValue(), state.getDefaultLogicNotDeletedValue())
            || !Objects.equals(panel.getDefaultLogicDeletedValue(), state.getDefaultLogicDeletedValue());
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
        boolean inlaySettingsChanged = panel.isShowAnnotationSqlInlay() != state.isShowAnnotationSqlInlay()
            || panel.isShowDefaultMethodSqlInlay() != state.isShowDefaultMethodSqlInlay()
            || panel.isShowXmlBoundMethodSqlInlay() != state.isShowXmlBoundMethodSqlInlay()
            || panel.isShowCallerRunSqlGutter() != state.isShowCallerRunSqlGutter()
            || panel.getDefaultMethodParseMode() != state.resolveDefaultMethodParseMode();
        state.setProviderMode(selected);
        state.setBindingScope(bindingScope);
        state.setSyncIdeaSqlResolutionScope(syncIdeaScope);
        state.setShowMapperXmlDataSourceBar(showXmlDataSourceBar);
        state.setValidateTagSqlSyntax(validateTagSql);
        state.setShowAnnotationSqlInlay(panel.isShowAnnotationSqlInlay());
        state.setShowDefaultMethodSqlInlay(panel.isShowDefaultMethodSqlInlay());
        state.setShowXmlBoundMethodSqlInlay(panel.isShowXmlBoundMethodSqlInlay());
        state.setShowCallerRunSqlGutter(panel.isShowCallerRunSqlGutter());
        state.setDefaultMethodParseModeEnum(panel.getDefaultMethodParseMode());
        state.setDefaultMethodLogicDeleteModeEnum(panel.getDefaultMethodLogicDeleteMode());
        state.setDefaultLogicDeleteColumn(panel.getDefaultLogicDeleteColumn());
        state.setDefaultLogicNotDeletedValue(panel.getDefaultLogicNotDeletedValue());
        state.setDefaultLogicDeletedValue(panel.getDefaultLogicDeletedValue());
        sessionContext.setProviderModeDraft(selected);
        sessionContext.setValidateTagSqlSyntaxDraft(validateTagSql, this);
        state.notifyChanged();
        if (inlaySettingsChanged) {
            for (Project project : ProjectManager.getInstance().getOpenProjects()) {
                if (!project.isDisposed()) {
                    DaemonCodeAnalyzer.getInstance(project).restart();
                }
            }
        }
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
            panel.setShowAnnotationSqlInlay(state.isShowAnnotationSqlInlay());
            panel.setShowDefaultMethodSqlInlay(state.isShowDefaultMethodSqlInlay());
            panel.setShowXmlBoundMethodSqlInlay(state.isShowXmlBoundMethodSqlInlay());
            panel.setShowCallerRunSqlGutter(state.isShowCallerRunSqlGutter());
            panel.setDefaultMethodParseMode(state.resolveDefaultMethodParseMode());
            panel.setDefaultMethodLogicDeleteMode(state.resolveDefaultMethodLogicDeleteMode());
            panel.setDefaultLogicDeleteColumn(state.getDefaultLogicDeleteColumn());
            panel.setDefaultLogicNotDeletedValue(state.getDefaultLogicNotDeletedValue());
            panel.setDefaultLogicDeletedValue(state.getDefaultLogicDeletedValue());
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
