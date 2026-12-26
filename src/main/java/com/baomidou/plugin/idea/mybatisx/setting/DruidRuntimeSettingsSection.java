package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.highlight.validation.druid.DruidArtifactLocator;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.druid.DruidArtifactLocator.DownloadedDruidJar;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.druid.DruidArtifactLocator.RemoteVersionCatalog;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.druid.DruidEngineManager;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.druid.DruidEngineManager.RuntimeStatus;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.druid.DruidEngineManager.SmokeTestOutcome;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.druid.DruidRuntimeConfig;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.druid.DruidRuntimeMode;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.druid.DruidVersion;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.intellij.ide.DataManager;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.fileChooser.FileChooser;
import com.intellij.openapi.fileChooser.FileChooserDescriptor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManager;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.ui.JBColor;
import com.intellij.ui.SimpleListCellRenderer;
import com.intellij.ui.TitledSeparator;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextField;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.table.AbstractTableModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Self-contained Swing section embedded in {@link SqlLanguageSettingsPanel} for managing
 * the Alibaba Druid SQL parser runtime at both application scope and optional project override scope.
 * <p>
 * Performs zero network calls during construction or {@link #applyTexts()}; Maven metadata checks,
 * downloads, and smoke tests execute asynchronously on pooled threads only when triggered by the user.
 */
final class DruidRuntimeSettingsSection {

    private static final Color STATUS_OK_COLOR = new JBColor(new Color(0x2E7D32), new Color(0x81C784));
    private static final Color STATUS_WARN_COLOR = new JBColor(new Color(0xB26A00), new Color(0xFFD54F));
    private static final Color STATUS_ERR_COLOR = new JBColor(new Color(0xC62828), new Color(0xEF9A9A));

    private enum EditScope {
        GLOBAL,
        PROJECT
    }

    private final TitledSeparator separator = new TitledSeparator();
    private final JTextArea hintArea = createWrapHintArea();
    private final JBLabel scopeLabel = new JBLabel();
    private final ComboBox<EditScope> scopeCombo = new ComboBox<>(EditScope.values());
    private final JBCheckBox projectOverrideCheckBox = new JBCheckBox();

    private final JBLabel modeLabel = new JBLabel();
    private final ComboBox<DruidRuntimeMode> modeCombo = new ComboBox<>(DruidRuntimeMode.values());

    private final JBLabel localJarLabel = new JBLabel();
    private final JBTextField localJarField = new JBTextField();
    private final JButton browseJarButton = new JButton();
    private final JButton testJarButton = new JButton();

    private final JBLabel versionLabel = new JBLabel();
    private final ComboBox<String> versionCombo = new ComboBox<>();
    private final JButton checkVersionsButton = new JButton();
    private final JButton downloadVersionButton = new JButton();
    private final JButton manageCacheButton = new JButton();

    private final JBCheckBox autoNewerProjectCheckBox = new JBCheckBox();

    private final JBLabel statusLabel = new JBLabel();
    private final JButton refreshStatusButton = new JButton();

    private final JPanel rootPanel;

    private DruidRuntimeConfig globalDraft = new DruidRuntimeConfig();
    private DruidRuntimeConfig projectDraft = new DruidRuntimeConfig();
    private boolean projectOverrideDraft;
    private EditScope currentScope = EditScope.GLOBAL;
    private @Nullable Project activeProject;
    private boolean updatingUi;
    private volatile boolean disposed;
    private boolean busy;

    DruidRuntimeSettingsSection() {
        hintArea.setForeground(UIUtil.getContextHelpForeground());
        scopeLabel.setLabelFor(scopeCombo);
        modeLabel.setLabelFor(modeCombo);
        localJarLabel.setLabelFor(localJarField);
        versionLabel.setLabelFor(versionCombo);

        scopeCombo.setRenderer(SimpleListCellRenderer.create("", scope -> {
            if (scope == EditScope.PROJECT) {
                if (activeProject != null && !activeProject.isDisposed()) {
                    return MybatisXBundle.message("druid.settings.scope.project", activeProject.getName());
                }
                return MybatisXBundle.message("druid.settings.scope.projectNone");
            }
            return MybatisXBundle.message("druid.settings.scope.global");
        }));
        modeCombo.setRenderer(SimpleListCellRenderer.create("", mode -> {
            if (mode == null) {
                return "";
            }
            return switch (mode) {
                case BUNDLED -> MybatisXBundle.message("druid.settings.mode.BUNDLED", DruidVersion.getBundledVersion());
                case LOCAL_JAR -> MybatisXBundle.message("druid.settings.mode.LOCAL_JAR");
                case DOWNLOADED -> MybatisXBundle.message("druid.settings.mode.DOWNLOADED");
            };
        }));

        versionCombo.setEditable(true);

        JPanel scopeRow = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(8), 0));
        scopeRow.setOpaque(false);
        scopeRow.add(scopeCombo);
        scopeRow.add(projectOverrideCheckBox);

        JPanel localJarRow = new JPanel(new BorderLayout(JBUI.scale(6), 0));
        localJarRow.setOpaque(false);
        localJarRow.add(localJarField, BorderLayout.CENTER);
        JPanel localJarButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(4), 0));
        localJarButtons.setOpaque(false);
        localJarButtons.add(browseJarButton);
        localJarButtons.add(testJarButton);
        localJarRow.add(localJarButtons, BorderLayout.EAST);

        JPanel versionRow = new JPanel(new BorderLayout(JBUI.scale(6), 0));
        versionRow.setOpaque(false);
        versionRow.add(versionCombo, BorderLayout.CENTER);
        JPanel versionButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(4), 0));
        versionButtons.setOpaque(false);
        versionButtons.add(checkVersionsButton);
        versionButtons.add(downloadVersionButton);
        versionButtons.add(manageCacheButton);
        versionRow.add(versionButtons, BorderLayout.EAST);

        JPanel statusRow = new JPanel(new BorderLayout(JBUI.scale(8), 0));
        statusRow.setOpaque(false);
        statusLabel.setFont(JBUI.Fonts.smallFont());
        statusRow.add(statusLabel, BorderLayout.CENTER);
        statusRow.add(refreshStatusButton, BorderLayout.EAST);

        JPanel body = FormBuilder.createFormBuilder()
            .addComponent(hintArea)
            .addVerticalGap(4)
            .addLabeledComponent(scopeLabel, scopeRow)
            .addLabeledComponent(modeLabel, modeCombo)
            .addLabeledComponent(localJarLabel, localJarRow)
            .addLabeledComponent(versionLabel, versionRow)
            .addComponent(autoNewerProjectCheckBox)
            .addVerticalGap(4)
            .addComponent(statusRow)
            .getPanel();

        rootPanel = new JPanel(new BorderLayout(0, JBUI.scale(4)));
        rootPanel.setOpaque(false);
        rootPanel.add(separator, BorderLayout.NORTH);
        rootPanel.add(body, BorderLayout.CENTER);

        wireListeners();
        populateCachedVersionsIntoCombo(null);
        updateControlStates();
        applyTexts();
    }

    private void wireListeners() {
        scopeCombo.addActionListener(e -> {
            if (updatingUi) {
                return;
            }
            EditScope next = (EditScope) scopeCombo.getSelectedItem();
            if (next == null || next == currentScope) {
                return;
            }
            if (next == EditScope.PROJECT && (activeProject == null || activeProject.isDisposed())) {
                updatingUi = true;
                try {
                    scopeCombo.setSelectedItem(EditScope.GLOBAL);
                } finally {
                    updatingUi = false;
                }
                return;
            }
            saveControlsToCurrentDraft();
            currentScope = next;
            loadCurrentDraftToControls();
        });

        projectOverrideCheckBox.addActionListener(e -> {
            if (updatingUi) {
                return;
            }
            projectOverrideDraft = projectOverrideCheckBox.isSelected();
            updateControlStates();
        });

        modeCombo.addActionListener(e -> {
            if (updatingUi) {
                return;
            }
            saveControlsToCurrentDraft();
            updateControlStates();
        });

        browseJarButton.addActionListener(e -> browseForLocalJar());
        testJarButton.addActionListener(e -> testCurrentDraftAsync());
        checkVersionsButton.addActionListener(e -> checkAvailableVersionsAsync());
        downloadVersionButton.addActionListener(e -> downloadSelectedVersionAsync());
        manageCacheButton.addActionListener(e -> openCacheManagerDialog());
        refreshStatusButton.addActionListener(e -> refreshEffectiveStatusAsync(true));
    }

    @NotNull JComponent getComponent() {
        return rootPanel;
    }

    void dispose() {
        disposed = true;
    }

    void loadState(@Nullable Project project,
                   @Nullable DruidRuntimeConfig globalConfig,
                   boolean projectOverride,
                   @Nullable DruidRuntimeConfig projectConfig) {
        this.activeProject = (project != null && !project.isDisposed()) ? project : resolveActiveProject();
        this.globalDraft = globalConfig == null ? new DruidRuntimeConfig() : globalConfig.copy();
        this.projectDraft = projectConfig == null ? new DruidRuntimeConfig() : projectConfig.copy();
        this.projectOverrideDraft = projectOverride;
        if (this.activeProject == null && currentScope == EditScope.PROJECT) {
            currentScope = EditScope.GLOBAL;
        }
        updatingUi = true;
        try {
            scopeCombo.setSelectedItem(currentScope);
            scopeCombo.repaint();
        } finally {
            updatingUi = false;
        }
        populateCachedVersionsIntoCombo(getActiveDraft().getDownloadedVersion());
        loadCurrentDraftToControls();
        refreshEffectiveStatusLabel(null);
    }

    @NotNull DruidRuntimeConfig getGlobalConfigCopy() {
        saveControlsToCurrentDraft();
        return globalDraft.copy();
    }

    boolean isProjectOverrideEnabled() {
        saveControlsToCurrentDraft();
        return projectOverrideDraft;
    }

    @NotNull DruidRuntimeConfig getProjectConfigCopy() {
        saveControlsToCurrentDraft();
        return projectDraft.copy();
    }

    @Nullable Project getActiveProject() {
        if (activeProject != null && !activeProject.isDisposed()) {
            return activeProject;
        }
        return resolveActiveProject();
    }

    void applyTexts() {
        separator.setText(MybatisXBundle.message("druid.settings.section.title"));
        hintArea.setText(MybatisXBundle.message("druid.settings.hint", DruidVersion.getBundledVersion()));
        scopeLabel.setText(MybatisXBundle.message("druid.settings.label.scope"));
        projectOverrideCheckBox.setText(MybatisXBundle.message("druid.settings.checkbox.projectOverride"));
        modeLabel.setText(MybatisXBundle.message("druid.settings.label.mode"));
        localJarLabel.setText(MybatisXBundle.message("druid.settings.label.localJar"));
        localJarField.getEmptyText().setText(MybatisXBundle.message("druid.settings.placeholder.localJar"));
        browseJarButton.setText(MybatisXBundle.message("druid.settings.button.browse"));
        testJarButton.setText(MybatisXBundle.message("druid.settings.button.test"));
        versionLabel.setText(MybatisXBundle.message("druid.settings.label.version"));
        checkVersionsButton.setText(MybatisXBundle.message("druid.settings.button.checkVersions"));
        downloadVersionButton.setText(MybatisXBundle.message("druid.settings.button.download"));
        manageCacheButton.setText(MybatisXBundle.message("druid.settings.button.manageCache"));
        autoNewerProjectCheckBox.setText(MybatisXBundle.message("druid.settings.checkbox.autoNewerProject"));
        refreshStatusButton.setText(MybatisXBundle.message("druid.settings.button.refreshStatus"));
        scopeCombo.repaint();
        modeCombo.repaint();
        refreshEffectiveStatusLabel(null);
    }

    private @NotNull DruidRuntimeConfig getActiveDraft() {
        return currentScope == EditScope.PROJECT ? projectDraft : globalDraft;
    }

    private void saveControlsToCurrentDraft() {
        if (updatingUi) {
            return;
        }
        DruidRuntimeConfig draft = getActiveDraft();
        Object selectedMode = modeCombo.getSelectedItem();
        draft.setModeOption(selectedMode instanceof DruidRuntimeMode m ? m : DruidRuntimeMode.BUNDLED);
        draft.setLocalJarPath(localJarField.getText());
        draft.setDownloadedVersion(getSelectedVersionText());
        draft.setAutoUseNewerProjectDruid(autoNewerProjectCheckBox.isSelected());
        if (currentScope == EditScope.PROJECT) {
            projectOverrideDraft = projectOverrideCheckBox.isSelected();
        }
    }

    private void loadCurrentDraftToControls() {
        DruidRuntimeConfig draft = getActiveDraft();
        boolean prev = updatingUi;
        updatingUi = true;
        try {
            projectOverrideCheckBox.setSelected(projectOverrideDraft);
            modeCombo.setSelectedItem(draft.resolveMode());
            localJarField.setText(draft.getLocalJarPath());
            setVersionComboText(draft.getDownloadedVersion());
            autoNewerProjectCheckBox.setSelected(draft.isAutoUseNewerProjectDruid());
        } finally {
            updatingUi = prev;
        }
        updateControlStates();
    }

    private void updateControlStates() {
        boolean hasProject = activeProject != null && !activeProject.isDisposed();
        boolean isProjectScope = currentScope == EditScope.PROJECT;
        projectOverrideCheckBox.setVisible(isProjectScope);
        projectOverrideCheckBox.setEnabled(!busy && hasProject);
        scopeCombo.setEnabled(!busy);

        boolean fieldsEditable = !busy && (!isProjectScope || projectOverrideDraft);
        DruidRuntimeMode mode = modeCombo.getSelectedItem() instanceof DruidRuntimeMode m
            ? m
            : DruidRuntimeMode.BUNDLED;

        modeCombo.setEnabled(fieldsEditable);
        localJarLabel.setEnabled(fieldsEditable && mode == DruidRuntimeMode.LOCAL_JAR);
        localJarField.setEnabled(fieldsEditable && mode == DruidRuntimeMode.LOCAL_JAR);
        browseJarButton.setEnabled(fieldsEditable && mode == DruidRuntimeMode.LOCAL_JAR);
        testJarButton.setEnabled(fieldsEditable && mode != DruidRuntimeMode.BUNDLED);

        boolean versionEditable = fieldsEditable && mode == DruidRuntimeMode.DOWNLOADED;
        versionLabel.setEnabled(versionEditable);
        versionCombo.setEnabled(versionEditable);
        checkVersionsButton.setEnabled(!busy && mode == DruidRuntimeMode.DOWNLOADED);
        downloadVersionButton.setEnabled(versionEditable);
        manageCacheButton.setEnabled(!busy);

        autoNewerProjectCheckBox.setEnabled(fieldsEditable && mode == DruidRuntimeMode.BUNDLED);
        refreshStatusButton.setEnabled(!busy);
    }

    private @NotNull String getSelectedVersionText() {
        Object item = versionCombo.isEditable() ? versionCombo.getEditor().getItem() : versionCombo.getSelectedItem();
        if (item == null) {
            item = versionCombo.getSelectedItem();
        }
        return item == null ? "" : String.valueOf(item).trim();
    }

    private void setVersionComboText(@Nullable String version) {
        String clean = version == null ? "" : version.trim();
        DefaultComboBoxModel<String> model = (DefaultComboBoxModel<String>) versionCombo.getModel();
        if (!clean.isEmpty() && model.getIndexOf(clean) < 0) {
            model.addElement(clean);
        }
        versionCombo.setSelectedItem(clean);
    }

    private void populateCachedVersionsIntoCombo(@Nullable String preferVersion) {
        DefaultComboBoxModel<String> model = new DefaultComboBoxModel<>();
        try {
            for (DownloadedDruidJar jar : DruidArtifactLocator.listDownloadedJars()) {
                if (model.getIndexOf(jar.version()) < 0) {
                    model.addElement(jar.version());
                }
            }
        } catch (RuntimeException ignored) {
        }
        String prefer = preferVersion == null ? "" : preferVersion.trim();
        if (!prefer.isEmpty() && model.getIndexOf(prefer) < 0) {
            model.insertElementAt(prefer, 0);
        }
        boolean prev = updatingUi;
        updatingUi = true;
        try {
            versionCombo.setModel(model);
            if (!prefer.isEmpty()) {
                versionCombo.setSelectedItem(prefer);
            } else if (model.getSize() > 0) {
                versionCombo.setSelectedIndex(0);
            }
        } finally {
            updatingUi = prev;
        }
    }

    private void browseForLocalJar() {
        FileChooserDescriptor descriptor = new FileChooserDescriptor(true, false, true, true, false, false)
            .withFileFilter(vf -> vf.isDirectory() || vf.getName().toLowerCase(Locale.ROOT).endsWith(".jar"))
            .withTitle(MybatisXBundle.message("druid.settings.chooser.title"));
        VirtualFile picked = FileChooser.chooseFile(descriptor, getActiveProject(), null);
        if (picked != null) {
            localJarField.setText(picked.getPath());
            saveControlsToCurrentDraft();
            testJarPathAsync(Path.of(picked.getPath()));
        }
    }

    private void testCurrentDraftAsync() {
        saveControlsToCurrentDraft();
        DruidRuntimeConfig draft = getActiveDraft();
        Path target = switch (draft.resolveMode()) {
            case LOCAL_JAR -> draft.getLocalJarPath().isEmpty() ? null : Path.of(draft.getLocalJarPath());
            case DOWNLOADED -> DruidArtifactLocator.resolveDownloadedJarPath(draft.getDownloadedVersion());
            case BUNDLED -> null;
        };
        if (target == null) {
            setStatus(STATUS_WARN_COLOR, MybatisXBundle.message("druid.settings.status.noJarSelected"));
            return;
        }
        testJarPathAsync(target);
    }

    private void testJarPathAsync(@NotNull Path jarPath) {
        if (ApplicationManager.getApplication() == null) {
            return;
        }
        setBusy(true);
        setStatus(UIUtil.getContextHelpForeground(), MybatisXBundle.message("druid.settings.status.testing", jarPath.getFileName()));
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            SmokeTestOutcome outcome = DruidEngineManager.smokeTestJar(jarPath);
            SwingUtilities.invokeLater(() -> {
                if (disposed) {
                    return;
                }
                setBusy(false);
                if (!outcome.success()) {
                    setStatus(STATUS_ERR_COLOR, MybatisXBundle.message("druid.settings.status.testFailed", outcome.errorMessage()));
                } else if (outcome.olderThanBundled()) {
                    setStatus(STATUS_WARN_COLOR, MybatisXBundle.message(
                        "druid.settings.status.testOlderWarn", outcome.version(), DruidVersion.getBundledVersion()
                    ));
                } else {
                    setStatus(STATUS_OK_COLOR, MybatisXBundle.message("druid.settings.status.testOk", outcome.version()));
                }
            });
        });
    }

    private void checkAvailableVersionsAsync() {
        if (ApplicationManager.getApplication() == null) {
            return;
        }
        setBusy(true);
        setStatus(UIUtil.getContextHelpForeground(), MybatisXBundle.message("druid.settings.status.checkingVersions"));
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            try {
                RemoteVersionCatalog catalog = DruidArtifactLocator.fetchAvailableVersions();
                SwingUtilities.invokeLater(() -> {
                    if (disposed) {
                        return;
                    }
                    setBusy(false);
                    String currentText = getSelectedVersionText();
                    List<String> versions = catalog.stableVersionsDesc().isEmpty()
                        ? catalog.allVersionsDesc()
                        : catalog.stableVersionsDesc();
                    DefaultComboBoxModel<String> model = new DefaultComboBoxModel<>();
                    for (String v : versions) {
                        model.addElement(v);
                    }
                    if (!currentText.isEmpty() && model.getIndexOf(currentText) < 0) {
                        model.insertElementAt(currentText, 0);
                    }
                    boolean prev = updatingUi;
                    updatingUi = true;
                    try {
                        versionCombo.setModel(model);
                        if (!currentText.isEmpty()) {
                            versionCombo.setSelectedItem(currentText);
                        } else if (catalog.releaseVersion() != null && model.getIndexOf(catalog.releaseVersion()) >= 0) {
                            versionCombo.setSelectedItem(catalog.releaseVersion());
                        } else if (model.getSize() > 0) {
                            versionCombo.setSelectedIndex(0);
                        }
                    } finally {
                        updatingUi = prev;
                    }
                    String latest = catalog.releaseVersion() != null
                        ? catalog.releaseVersion()
                        : (versions.isEmpty() ? "?" : versions.get(0));
                    String bundled = DruidVersion.getBundledVersion();
                    if (DruidVersion.isNewer(latest, bundled)) {
                        setStatus(STATUS_OK_COLOR, MybatisXBundle.message(
                            "druid.settings.status.newerFound", latest, bundled, versions.size()
                        ));
                    } else {
                        setStatus(STATUS_OK_COLOR, MybatisXBundle.message(
                            "druid.settings.status.upToDate", bundled, versions.size()
                        ));
                    }
                });
            } catch (IOException ex) {
                SwingUtilities.invokeLater(() -> {
                    if (disposed) {
                        return;
                    }
                    setBusy(false);
                    setStatus(STATUS_ERR_COLOR, MybatisXBundle.message(
                        "druid.settings.status.checkFailed", DruidArtifactLocator.describeThrowable(ex)
                    ));
                });
            }
        });
    }

    private void downloadSelectedVersionAsync() {
        String version = getSelectedVersionText();
        if (!DruidVersion.isValidVersionSyntax(version)) {
            setStatus(STATUS_ERR_COLOR, MybatisXBundle.message("druid.settings.status.invalidVersion", version));
            return;
        }
        if (ApplicationManager.getApplication() == null) {
            return;
        }
        setBusy(true);
        setStatus(UIUtil.getContextHelpForeground(), MybatisXBundle.message("druid.settings.status.downloading", version));
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            try {
                Path downloaded = DruidArtifactLocator.downloadAndVerifyDruid(version, msg ->
                    SwingUtilities.invokeLater(() -> {
                        if (!disposed) {
                            setStatus(UIUtil.getContextHelpForeground(), msg);
                        }
                    })
                );
                SwingUtilities.invokeLater(() -> {
                    if (disposed) {
                        return;
                    }
                    setBusy(false);
                    populateCachedVersionsIntoCombo(version);
                    getActiveDraft().setDownloadedVersion(version);
                    if (DruidVersion.isOlder(version, DruidVersion.getBundledVersion())) {
                        setStatus(STATUS_WARN_COLOR, MybatisXBundle.message(
                            "druid.settings.status.downloadedOlderWarn", version, DruidVersion.getBundledVersion()
                        ));
                    } else {
                        setStatus(STATUS_OK_COLOR, MybatisXBundle.message(
                            "druid.settings.status.downloadedOk", version, downloaded.getFileName()
                        ));
                    }
                });
            } catch (IOException ex) {
                SwingUtilities.invokeLater(() -> {
                    if (disposed) {
                        return;
                    }
                    setBusy(false);
                    setStatus(STATUS_ERR_COLOR, MybatisXBundle.message(
                        "druid.settings.status.downloadFailed", version, DruidArtifactLocator.describeThrowable(ex)
                    ));
                });
            }
        });
    }

    private void openCacheManagerDialog() {
        List<DownloadedDruidJar> jars = new ArrayList<>(DruidArtifactLocator.listDownloadedJars());
        CacheTableModel model = new CacheTableModel(jars);
        JBTable table = new JBTable(model);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setFillsViewportHeight(true);

        JButton deleteBtn = new JButton(MybatisXBundle.message("druid.settings.cache.delete"));
        deleteBtn.addActionListener(e -> {
            int row = table.getSelectedRow();
            if (row < 0 || row >= jars.size()) {
                return;
            }
            DownloadedDruidJar target = jars.get(row);
            try {
                DruidEngineManager mgr = DruidEngineManager.getInstanceOrNull();
                if (mgr != null) {
                    mgr.deleteDownloadedJar(target.jarPath());
                } else {
                    java.nio.file.Files.deleteIfExists(target.jarPath());
                }
                jars.remove(row);
                model.fireTableDataChanged();
                populateCachedVersionsIntoCombo(getSelectedVersionText());
            } catch (IOException ex) {
                Messages.showErrorDialog(
                    rootPanel,
                    DruidArtifactLocator.describeThrowable(ex),
                    MybatisXBundle.message("druid.settings.cache.title")
                );
            }
        });

        JBLabel dirLabel = new JBLabel(MybatisXBundle.message(
            "druid.settings.cache.dir", DruidArtifactLocator.getCacheRootDir().toString()
        ));
        dirLabel.setFont(JBUI.Fonts.smallFont());
        dirLabel.setForeground(UIUtil.getContextHelpForeground());

        JPanel south = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        south.add(deleteBtn);

        JPanel content = new JPanel(new BorderLayout(0, JBUI.scale(6)));
        content.add(dirLabel, BorderLayout.NORTH);
        JBScrollPane scroll = new JBScrollPane(table);
        scroll.setPreferredSize(new Dimension(JBUI.scale(520), JBUI.scale(220)));
        content.add(scroll, BorderLayout.CENTER);
        content.add(south, BorderLayout.SOUTH);

        DialogWrapper dialog = new DialogWrapper(rootPanel, false) {
            {
                setTitle(MybatisXBundle.message("druid.settings.cache.title"));
                init();
            }

            @Override
            protected @Nullable JComponent createCenterPanel() {
                return content;
            }
        };
        dialog.show();
    }

    private void refreshEffectiveStatusAsync(boolean clearProbe) {
        if (ApplicationManager.getApplication() == null) {
            refreshEffectiveStatusLabel(null);
            return;
        }
        Project proj = getActiveProject();
        setBusy(true);
        setStatus(UIUtil.getContextHelpForeground(), MybatisXBundle.message("druid.settings.status.refreshing"));
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            DruidEngineManager mgr = DruidEngineManager.getInstanceOrNull();
            if (mgr != null && clearProbe) {
                mgr.clearProjectProbeCache(proj);
            }
            RuntimeStatus status = DruidEngineManager.getStatus(proj);
            SwingUtilities.invokeLater(() -> {
                if (disposed) {
                    return;
                }
                setBusy(false);
                refreshEffectiveStatusLabel(status);
            });
        });
    }

    private void refreshEffectiveStatusLabel(@Nullable RuntimeStatus explicitStatus) {
        RuntimeStatus status = explicitStatus != null ? explicitStatus : safeFastStatus();
        String scopeText = status.fromProjectOverride()
            ? MybatisXBundle.message("druid.settings.status.scopeProject")
            : MybatisXBundle.message("druid.settings.status.scopeGlobal");
        String sourceText = MybatisXBundle.message("druid.settings.source." + status.effectiveSource().name());
        if (status.fallbackOccurred()) {
            setStatus(STATUS_ERR_COLOR, MybatisXBundle.message(
                "druid.settings.status.fallback", status.effectiveVersion(), status.fallbackReason()
            ));
        } else if (status.olderThanBundled()) {
            setStatus(STATUS_WARN_COLOR, MybatisXBundle.message(
                "druid.settings.status.activeOlder",
                sourceText, status.effectiveVersion(), status.bundledVersion(), scopeText
            ));
        } else {
            setStatus(STATUS_OK_COLOR, MybatisXBundle.message(
                "druid.settings.status.active", sourceText, status.effectiveVersion(), scopeText
            ));
        }
    }

    private @NotNull RuntimeStatus safeFastStatus() {
        String bundled = DruidVersion.getBundledVersion();
        return new RuntimeStatus(
            DruidEngineManager.EffectiveSource.BUNDLED, bundled, null, false, false, null, false, bundled
        );
    }

    private void setBusy(boolean nextBusy) {
        this.busy = nextBusy;
        updateControlStates();
    }

    private void setStatus(@NotNull Color color, @NotNull String text) {
        statusLabel.setForeground(color);
        statusLabel.setText(text);
    }

    private @Nullable Project resolveActiveProject() {
        try {
            Project project = CommonDataKeys.PROJECT.getData(DataManager.getInstance().getDataContext(rootPanel));
            if (project != null && !project.isDisposed()) {
                return project;
            }
            for (Project open : ProjectManager.getInstance().getOpenProjects()) {
                if (open != null && !open.isDisposed()) {
                    return open;
                }
            }
        } catch (RuntimeException ignored) {
        }
        return null;
    }

    private static @NotNull JTextArea createWrapHintArea() {
        JTextArea area = new JTextArea();
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setEditable(false);
        area.setFocusable(false);
        area.setOpaque(false);
        area.setBorder(JBUI.Borders.empty());
        area.setFont(JBUI.Fonts.smallFont());
        area.setColumns(20);
        area.setMinimumSize(new Dimension(0, 0));
        return area;
    }

    private static final class CacheTableModel extends AbstractTableModel {
        private final List<DownloadedDruidJar> rows;
        private final String[] columns = {
            "druid.settings.cache.col.version",
            "druid.settings.cache.col.size",
            "druid.settings.cache.col.path"
        };

        CacheTableModel(@NotNull List<DownloadedDruidJar> rows) {
            this.rows = rows;
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return columns.length;
        }

        @Override
        public String getColumnName(int column) {
            return MybatisXBundle.message(columns[column]);
        }

        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            DownloadedDruidJar item = rows.get(rowIndex);
            return switch (columnIndex) {
                case 0 -> item.version();
                case 1 -> formatSize(item.sizeBytes());
                case 2 -> item.jarPath().toString();
                default -> "";
            };
        }

        private static @NotNull String formatSize(long bytes) {
            if (bytes < 1024) {
                return bytes + " B";
            }
            if (bytes < 1024 * 1024) {
                return String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0);
            }
            return String.format(Locale.ROOT, "%.2f MB", bytes / (1024.0 * 1024.0));
        }
    }
}
