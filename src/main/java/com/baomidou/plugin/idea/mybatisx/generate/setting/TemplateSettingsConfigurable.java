package com.baomidou.plugin.idea.mybatisx.generate.setting;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings;
import com.intellij.openapi.options.ConfigurationException;
import com.intellij.openapi.options.SearchableConfigurable;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;

/**
 * 全局模板设置页（挂载在 Settings -> MybatisX 下）。
 */
public class TemplateSettingsConfigurable implements SearchableConfigurable {

    private final MybatisXSettings settings;
    private TemplateSettingsPanel panel;
    private Runnable languageChangeListener;

    public TemplateSettingsConfigurable() {
        this.settings = MybatisXSettings.getInstance();
    }

    @Override
    public @NotNull String getId() {
        return "mybatisx.templateSettings";
    }

    @Override
    public @Nls String getDisplayName() {
        return MybatisXBundle.message("settings.templateSettings.displayName");
    }

    @Override
    public @Nullable JComponent createComponent() {
        if (panel == null) {
            panel = new TemplateSettingsPanel();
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
        panel.reset();
        return panel.getRootPanel();
    }

    @Override
    public boolean isModified() {
        return panel != null && panel.isModified();
    }

    @Override
    public void apply() throws ConfigurationException {
        if (panel != null) {
            panel.apply();
        }
    }

    @Override
    public void reset() {
        if (panel != null) {
            panel.applyTexts();
            panel.reset();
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
