package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.DataGripExtractorPaths;
import com.intellij.openapi.options.SearchableConfigurable;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;

/**
 * Global IntelliJ Settings configurable for query result data extractors
 * (mode selection, local Groovy runtime auto-detection/override, script directories, CSV formats).
 */
public class DataExtractorConfigurable implements SearchableConfigurable {

    private final MybatisXSettings settings;
    private DataExtractorSettingsPanel panel;
    private Runnable languageChangeListener;

    public DataExtractorConfigurable() {
        this.settings = MybatisXSettings.getInstance();
    }

    @Override
    public @NotNull String getId() {
        return "mybatisx.dataExtractor";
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
        panel.applyTexts();
        panel.loadFrom(settings.getDataExtractor());
        return panel.getRootPanel();
    }

    @Override
    public boolean isModified() {
        if (panel == null) {
            return false;
        }
        boolean hasDb = DataGripExtractorPaths.isDatabasePluginAvailable();
        DataExtractorSettingsState saved = settings.getDataExtractor();
        DataExtractorSettingsState savedNormalized = (saved != null ? saved : new DataExtractorSettingsState()).normalized(hasDb);
        DataExtractorSettingsState uiNormalized = panel.buildState(saved).normalized(hasDb);
        return !uiNormalized.equals(savedNormalized);
    }

    @Override
    public void apply() {
        if (panel == null) {
            return;
        }
        DataExtractorSettingsState updated = panel.buildState(settings.getDataExtractor());
        if (panel.isDefaultCleanSharedState(updated)) {
            // Keep MybatisX extractor settings uninitialized when using default clean Shared DataGrip mode
            settings.setDataExtractor(null);
        } else {
            settings.setDataExtractor(updated);
        }
    }

    @Override
    public void reset() {
        if (panel != null) {
            panel.applyTexts();
            panel.loadFrom(settings.getDataExtractor());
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
