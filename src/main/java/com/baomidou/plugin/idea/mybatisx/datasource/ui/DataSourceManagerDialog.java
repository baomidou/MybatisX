package com.baomidou.plugin.idea.mybatisx.datasource.ui;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;

/**
 * Modal dialog wrapping {@link DataSourceSettingsPanel} so users can add, edit, test, or import
 * MyBatisX standalone DataSources directly from {@code ConvertXmlToSqlDialog} without navigating
 * through IDE Settings.
 */
public final class DataSourceManagerDialog extends DialogWrapper {

    private static final String DIMENSION_KEY = "com.baomidou.plugin.idea.mybatisx.datasource.DataSourceManagerDialog";

    private final DataSourceSettingsPanel panel;

    public DataSourceManagerDialog(@Nullable Project project) {
        super(project, true);
        this.panel = new DataSourceSettingsPanel(project);
        setTitle(MybatisXBundle.message("dataSource.managerDialog.title"));
        setOKButtonText(MybatisXBundle.message("common.button.ok"));
        setCancelButtonText(MybatisXBundle.message("common.button.cancel"));
        setResizable(true);
        init();
    }

    @Override
    protected @NotNull String getDimensionServiceKey() {
        return DIMENSION_KEY;
    }

    @Override
    protected @NotNull JComponent createCenterPanel() {
        JComponent root = panel.getRootPanel();
        root.setPreferredSize(JBUI.size(960, 620));
        root.setMinimumSize(JBUI.size(720, 480));
        return root;
    }

    @Override
    protected void doOKAction() {
        panel.applyToState();
        super.doOKAction();
    }

    @Override
    protected void dispose() {
        panel.dispose();
        super.dispose();
    }
}
