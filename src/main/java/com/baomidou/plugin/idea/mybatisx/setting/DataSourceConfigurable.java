package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.datasource.model.DataSourceProviderMode;
import com.baomidou.plugin.idea.mybatisx.datasource.ui.DataSourceManagerDialog;
import com.baomidou.plugin.idea.mybatisx.datasource.ui.DataSourceSettingsPanel;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.DataGripExtractorPaths;
import com.intellij.openapi.options.SearchableConfigurable;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManager;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;
import java.util.function.Consumer;

/**
 * Global IntelliJ Settings configurable for MyBatisX standalone DataSources, SSH tunnels,
 * network proxies, and per-DBMS default URL parameters under
 * {@code Settings -> Tools -> MybatisX -> Data Sources & Query -> MyBatisX Data Sources}.
 */
public class DataSourceConfigurable implements SearchableConfigurable {

    public static final String ID = "mybatisx.dataSources";

    private final MybatisXSettings settings;
    private final @Nullable SettingsSessionContext sessionContext;
    private DataSourceSettingsPanel panel;
    private Runnable languageChangeListener;
    private Consumer<DataSourceProviderMode> providerModeListener;

    public DataSourceConfigurable() {
        this(null);
    }

    public DataSourceConfigurable(@Nullable SettingsSessionContext sessionContext) {
        this.settings = MybatisXSettings.getInstance();
        this.sessionContext = sessionContext;
    }

    @Override
    public @NotNull String getId() {
        return ID;
    }

    @Override
    public @Nls String getDisplayName() {
        return MybatisXBundle.message("settings.dataSources.displayName");
    }

    @Override
    public @Nullable JComponent createComponent() {
        if (panel == null) {
            panel = new DataSourceSettingsPanel(null, this::openInStandaloneDialog);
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

    private void openInStandaloneDialog() {
        if (panel == null) {
            return;
        }
        Project project = resolveActiveProject();
        try (DataSourceSettingsPanel.WorkingSnapshot snapshot = panel.captureWorkingSnapshot()) {
            DataSourceManagerDialog dialog = DataSourceManagerDialog.forSnapshot(project, snapshot);
            if (dialog.showAndGet()) {
                try (DataSourceSettingsPanel.WorkingSnapshot updated = dialog.takeResultSnapshot()) {
                    if (updated != null && panel != null) {
                        panel.restoreWorkingSnapshot(updated);
                    }
                }
            }
        }
    }

    private static @Nullable Project resolveActiveProject() {
        try {
            Project[] open = ProjectManager.getInstance().getOpenProjects();
            for (Project p : open) {
                if (p != null && !p.isDisposed()) {
                    return p;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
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
