package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.datasource.ui.DataSourceSettingsPanel;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.intellij.openapi.options.SearchableConfigurable;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;

/**
 * Global IntelliJ Settings configurable for MyBatisX standalone DataSources, SSH tunnels,
 * network proxies, and per-DBMS default URL parameters.
 */
public class DataSourceConfigurable implements SearchableConfigurable {

    private final MybatisXSettings settings;
    private DataSourceSettingsPanel panel;
    private Runnable languageChangeListener;

    public DataSourceConfigurable() {
        this.settings = MybatisXSettings.getInstance();
    }

    @Override
    public @NotNull String getId() {
        return "mybatisx.dataSources";
    }

    @Override
    public @Nls String getDisplayName() {
        return MybatisXBundle.message("settings.dataSources.displayName");
    }

    @Override
    public @Nullable JComponent createComponent() {
        if (panel == null) {
            panel = new DataSourceSettingsPanel(null);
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
        return panel.getRootPanel();
    }

    @Override
    public boolean isModified() {
        return panel != null && panel.isModified();
    }

    @Override
    public void apply() {
        if (panel != null) {
            panel.applyToState();
        }
    }

    @Override
    public void reset() {
        if (panel != null) {
            panel.applyTexts();
            panel.resetFromState();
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
