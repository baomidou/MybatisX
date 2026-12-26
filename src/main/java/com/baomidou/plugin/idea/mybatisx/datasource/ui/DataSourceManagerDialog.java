package com.baomidou.plugin.idea.mybatisx.datasource.ui;

import com.baomidou.plugin.idea.mybatisx.datasource.ui.DataSourceSettingsPanel.WorkingSnapshot;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;

/**
 * Modal dialog wrapping {@link DataSourceSettingsPanel} so users can add, edit, test, or import
 * MyBatisX standalone DataSources directly from {@code ConvertXmlToSqlDialog} or pop out from IDE Settings.
 */
public final class DataSourceManagerDialog extends DialogWrapper {

    private static final String DIMENSION_KEY = "com.baomidou.plugin.idea.mybatisx.datasource.DataSourceManagerDialog";

    private final DataSourceSettingsPanel panel;
    private final boolean snapshotOnly;
    private @Nullable WorkingSnapshot resultSnapshot;

    public DataSourceManagerDialog(@Nullable Project project) {
        this(project, null, false);
    }

    private DataSourceManagerDialog(@Nullable Project project,
                                    @Nullable WorkingSnapshot initialSnapshot,
                                    boolean snapshotOnly) {
        super(project, true);
        this.snapshotOnly = snapshotOnly;
        this.panel = new DataSourceSettingsPanel(project, null, initialSnapshot);
        setTitle(MybatisXBundle.message("dataSource.managerDialog.title"));
        setOKButtonText(MybatisXBundle.message("common.button.ok"));
        setCancelButtonText(MybatisXBundle.message("common.button.cancel"));
        setResizable(true);
        init();
    }

    public static @NotNull DataSourceManagerDialog forSnapshot(@Nullable Project project,
                                                               @NotNull WorkingSnapshot initialSnapshot) {
        return new DataSourceManagerDialog(project, initialSnapshot, true);
    }

    public @Nullable WorkingSnapshot takeResultSnapshot() {
        WorkingSnapshot snapshot = this.resultSnapshot;
        this.resultSnapshot = null;
        return snapshot;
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
        if (snapshotOnly) {
            resultSnapshot = panel.captureWorkingSnapshot();
        } else {
            panel.applyToState();
        }
        super.doOKAction();
    }

    @Override
    protected void dispose() {
        if (!isOK() && resultSnapshot != null) {
            resultSnapshot.wipe();
            resultSnapshot = null;
        }
        panel.dispose();
        super.dispose();
    }
}
