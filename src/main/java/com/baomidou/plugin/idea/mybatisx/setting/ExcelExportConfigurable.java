package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.intellij.openapi.options.SearchableConfigurable;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;

/**
 * Global IntelliJ Settings configurable under {@code Settings -> Tools -> MybatisX -> Excel Export}.
 */
public class ExcelExportConfigurable implements SearchableConfigurable {

    public static final String ID = "mybatisx.excelExport";

    private final MybatisXSettings settings;
    private ExcelExportSettingsPanel panel;
    private Runnable languageChangeListener;

    public ExcelExportConfigurable() {
        this.settings = MybatisXSettings.getInstance();
    }

    @Override
    public @NotNull String getId() {
        return ID;
    }

    @Override
    public @Nls String getDisplayName() {
        return MybatisXBundle.message("settings.excelExport.displayName");
    }

    @Override
    public @Nullable JComponent createComponent() {
        if (panel == null) {
            panel = new ExcelExportSettingsPanel();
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
        panel.loadFrom(settings.getExcelExport());
        return panel.getRootPanel();
    }

    @Override
    public boolean isModified() {
        if (panel == null) {
            return false;
        }
        ExcelExportSettingsState saved = settings.getExcelExport().normalized();
        ExcelExportSettingsState current = panel.buildState().normalized();
        return !current.equals(saved);
    }

    @Override
    public void apply() {
        if (panel == null) {
            return;
        }
        settings.setExcelExport(panel.buildState().normalized());
    }

    @Override
    public void reset() {
        if (panel != null) {
            panel.applyTexts();
            panel.loadFrom(settings.getExcelExport());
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
