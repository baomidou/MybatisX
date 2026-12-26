package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.datasource.model.DataSourceProviderMode;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.DataGripExtractorPaths;
import com.intellij.openapi.options.ConfigurationException;
import com.intellij.openapi.options.SearchableConfigurable;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;
import java.util.function.Consumer;

/**
 * Global IntelliJ Settings configurable for query result data extractors under
 * {@code Settings -> Tools -> MybatisX -> Data Sources & Query -> Result Copy / Extractors}.
 */
public class DataExtractorConfigurable implements SearchableConfigurable {

    public static final String ID = "mybatisx.dataExtractor";

    private final MybatisXSettings settings;
    private final @Nullable SettingsSessionContext sessionContext;
    private DataExtractorSettingsPanel panel;
    private Runnable languageChangeListener;
    private Consumer<DataSourceProviderMode> providerModeListener;

    public DataExtractorConfigurable() {
        this(null);
    }

    public DataExtractorConfigurable(@Nullable SettingsSessionContext sessionContext) {
        this.settings = MybatisXSettings.getInstance();
        this.sessionContext = sessionContext;
    }

    @Override
    public @NotNull String getId() {
        return ID;
    }

    @Override
    public @Nls String getDisplayName() {
        return MybatisXBundle.message("settings.dataExtractor.displayName");
    }

    @Override
    public @Nullable JComponent createComponent() {
        if (panel == null) {
            panel = new DataExtractorSettingsPanel();
        }
        if (languageChangeListener == null) {
            languageChangeListener = () -> {
                if (panel != null) {
                    panel.applyTexts();
                }
            };
            settings.addLanguageChangeListener(languageChangeListener);
        }
        if (sessionContext != null && providerModeListener == null) {
            providerModeListener = mode -> {
                if (panel != null) {
                    panel.applyProviderMode(mode);
                }
            };
            sessionContext.addProviderModeListener(providerModeListener);
        }
        panel.applyTexts();
        panel.loadFrom(settings.getDataExtractor());
        panel.applyProviderMode(resolveEffectiveProviderMode());
        return panel.getRootPanel();
    }

    private @NotNull DataSourceProviderMode resolveEffectiveProviderMode() {
        if (sessionContext != null) {
            return sessionContext.getProviderModeDraft();
        }
        return SettingsSessionContext.resolvePersistedProviderMode(
            DataGripExtractorPaths.isDatabasePluginAvailable()
        );
    }

    @Override
    public boolean isModified() {
        return panel != null && panel.isModified(settings.getDataExtractor());
    }

    @Override
    public void apply() throws ConfigurationException {
        if (panel == null) {
            return;
        }
        panel.applyTo(settings);
    }

    @Override
    public void reset() {
        if (panel != null) {
            panel.applyTexts();
            panel.loadFrom(settings.getDataExtractor());
            panel.applyProviderMode(resolveEffectiveProviderMode());
        }
    }

    @Override
    public void disposeUIResources() {
        if (languageChangeListener != null) {
            settings.removeLanguageChangeListener(languageChangeListener);
            languageChangeListener = null;
        }
        if (sessionContext != null && providerModeListener != null) {
            sessionContext.removeProviderModeListener(providerModeListener);
            providerModeListener = null;
        }
        if (panel != null) {
            panel.dispose();
            panel = null;
        }
    }
}
