package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.datasource.model.DataSourceProviderMode;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.intellij.openapi.options.SearchableConfigurable;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;
import java.util.function.Consumer;

/**
 * Global IntelliJ Settings configurable under
 * {@code Settings -> Tools -> MybatisX -> Data Sources & Query -> Excel Export}.
 */
public class ExcelExportConfigurable implements SearchableConfigurable {

    public static final String ID = "mybatisx.excelExport";

    private final MybatisXSettings settings;
    private final @Nullable SettingsSessionContext sessionContext;
    private ExcelExportSettingsPanel panel;
    private Runnable languageChangeListener;
    private Consumer<DataSourceProviderMode> providerModeListener;

    public ExcelExportConfigurable() {
        this(null);
    }

    public ExcelExportConfigurable(@Nullable SettingsSessionContext sessionContext) {
        this.settings = MybatisXSettings.getInstance();
        this.sessionContext = sessionContext;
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
        if (sessionContext != null && providerModeListener == null) {
            providerModeListener = mode -> {
                if (panel != null) {
                    panel.applyProviderMode(mode);
                }
            };
            sessionContext.addProviderModeListener(providerModeListener);
        }
        panel.applyTexts();
        panel.loadFrom(settings.getExcelExport());
        panel.applyProviderMode(resolveEffectiveProviderMode());
        return panel.getRootPanel();
    }

    private @NotNull DataSourceProviderMode resolveEffectiveProviderMode() {
        if (sessionContext != null) {
            return sessionContext.getProviderModeDraft();
        }
        return SettingsSessionContext.resolvePersistedProviderMode(
            com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.DataGripExtractorPaths.isDatabasePluginAvailable()
        );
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
        panel = null;
    }
}
