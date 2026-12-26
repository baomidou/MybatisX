package com.baomidou.plugin.idea.mybatisx.setting;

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
                sessionContext::setProviderModeDraft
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
        panel.applyTexts();
        panel.setSelectedMode(sessionContext.getProviderModeDraft());
        return panel.getRootPanel();
    }

    @Override
    public boolean isModified() {
        if (panel == null) {
            return false;
        }
        DataSourceProviderMode saved = MybatisXDataSourceState.getInstance()
            .resolveProviderMode(sessionContext.isDatabasePluginAvailable());
        return panel.getSelectedMode() != saved;
    }

    @Override
    public void apply() {
        if (panel == null) {
            return;
        }
        DataSourceProviderMode selected = panel.getSelectedMode();
        MybatisXDataSourceState state = MybatisXDataSourceState.getInstance();
        state.setProviderMode(selected);
        sessionContext.setProviderModeDraft(selected);
        state.notifyChanged();
    }

    @Override
    public void reset() {
        sessionContext.resetProviderModeFromState();
        if (panel != null) {
            panel.applyTexts();
            panel.setSelectedMode(sessionContext.getProviderModeDraft());
        }
    }

    @Override
    public void disposeUIResources() {
        if (languageChangeListener != null) {
            settings.removeLanguageChangeListener(languageChangeListener);
            languageChangeListener = null;
        }
        panel = null;
    }
}
