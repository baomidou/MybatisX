package com.baomidou.plugin.idea.mybatisx.datasource.ui;

import com.baomidou.plugin.idea.mybatisx.datasource.model.DataSourceProviderMode;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.MybatisXDataSourceState;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.ProjectMapperDataSourceService;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.setting.DataSourceQueryConfigurable;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.DataSourceDescriptor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.SchemaDescriptor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.DataSourceRanker;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.ui.DataSourceTreeSelector;
import com.baomidou.plugin.idea.mybatisx.util.DomUtils;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.fileEditor.FileEditor;
import com.intellij.openapi.options.ShowSettingsUtil;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import com.intellij.ui.EditorNotificationProvider;
import com.intellij.ui.JBColor;
import com.intellij.ui.SimpleListCellRenderer;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.event.ActionListener;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

/**
 * Editor top bar shown at the top of MyBatis Mapper XML files to switch the single project-shared
 * DataSource and Database/Schema (following MyBatisX's configured {@link DataSourceProviderMode})
 * and toggle tag-level SQL syntax &amp; column validation.
 * <p>
 * IMPORTANT: Contains zero {@code com.intellij.database.*} imports so Community Edition runs safely.
 */
public final class MapperXmlDataSourceEditorNotificationProvider implements EditorNotificationProvider, DumbAware {

    private static final Color OK_FG = new JBColor(new Color(0x1A7F37), new Color(0x57AB5A));
    private static final Color WARN_FG = new JBColor(new Color(0x9A6700), new Color(0xE3B341));

    private record BannerSnapshot(
        @NotNull DataSourceProviderMode mode,
        boolean databasePluginAvailable,
        boolean validateTagSqlSyntax,
        @NotNull List<DataSourceDescriptor> dataSources,
        @Nullable DataSourceDescriptor selectedDs,
        @NotNull List<SchemaDescriptor> schemas,
        @Nullable String selectedSchemaKey,
        boolean refreshing,
        int loadedTableCount
    ) {
    }

    @Override
    public @NotNull Function<? super @NotNull FileEditor, ? extends @Nullable JComponent> collectNotificationData(
        @NotNull Project project,
        @NotNull VirtualFile file
    ) {
        if (project.isDisposed() || !file.isValid() || file.isDirectory()) {
            return fileEditor -> null;
        }
        if (!"xml".equalsIgnoreCase(file.getExtension())) {
            return fileEditor -> null;
        }
        boolean isMapperXml = ReadAction.compute(() -> {
            if (project.isDisposed()) {
                return false;
            }
            PsiFile psiFile = PsiManager.getInstance(project).findFile(file);
            return DomUtils.isMybatisFile(psiFile);
        });
        if (!isMapperXml) {
            return fileEditor -> null;
        }

        ProjectMapperDataSourceService service = ProjectMapperDataSourceService.getInstance(project);
        if (service == null) {
            return fileEditor -> null;
        }
        DataSourceProviderMode mode = service.getActiveProviderMode();
        if (mode == DataSourceProviderMode.NONE) {
            return fileEditor -> null;
        }

        boolean dbAvailable = service.isDatabasePluginAvailable();
        boolean validateEnabled = MybatisXDataSourceState.isValidateTagSqlSyntaxSafe();
        SqlExecutionBridge bridge = SqlExecutionBridge.getInstance(project);

        List<DataSourceDescriptor> dataSources = bridge != null
            ? ReadAction.compute(bridge::listDataSources)
            : List.of();
        String savedDsId = service.getActiveDataSourceId();
        String savedSchemaKey = service.getActiveSchemaKey();

        DataSourceDescriptor selectedDs = findById(dataSources, savedDsId);
        List<SchemaDescriptor> schemas = List.of();
        boolean refreshing = false;
        int loadedTableCount = 0;

        if (selectedDs != null && bridge != null) {
            schemas = !selectedDs.schemas().isEmpty()
                ? selectedDs.schemas()
                : ReadAction.compute(() -> bridge.listSchemas(selectedDs.id()));
            refreshing = bridge.isMetadataRefreshing(selectedDs.id());
            String effectiveSchema = savedSchemaKey;
            loadedTableCount = ReadAction.compute(() -> bridge.getLoadedTableCount(selectedDs.id(), effectiveSchema));
        }

        BannerSnapshot snapshot = new BannerSnapshot(
            mode,
            dbAvailable,
            validateEnabled,
            dataSources,
            selectedDs,
            schemas,
            savedSchemaKey,
            refreshing,
            loadedTableCount
        );
        return fileEditor -> buildHeaderBar(project, service, snapshot);
    }

    private static @NotNull JComponent buildHeaderBar(@NotNull Project project,
                                                      @NotNull ProjectMapperDataSourceService service,
                                                      @NotNull BannerSnapshot snapshot) {
        JPanel bar = new JPanel(new BorderLayout(JBUI.scale(8), 0));
        bar.setBackground(UIUtil.getPanelBackground());
        bar.setBorder(JBUI.Borders.compound(
            JBUI.Borders.customLineBottom(JBColor.border()),
            JBUI.Borders.empty(3, 8)
        ));

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0));
        left.setOpaque(false);

        String modeShort = MybatisXBundle.message(snapshot.mode().getBundleKey());
        JBLabel dsLabel = new JBLabel(
            MybatisXBundle.message("xmlDataSource.bar.dataSourceLabel", modeShort),
            AllIcons.Nodes.DataTables,
            JBLabel.LEFT
        );
        dsLabel.setFont(JBUI.Fonts.smallFont());
        dsLabel.setToolTipText(MybatisXBundle.message("xmlDataSource.bar.sharedProjectTooltip"));
        left.add(dsLabel);

        if (snapshot.mode() == DataSourceProviderMode.DATAGRIP && !snapshot.databasePluginAvailable()) {
            JBLabel warnLabel = new JBLabel(
                MybatisXBundle.message("xmlDataSource.status.dataGripUnavailable"),
                AllIcons.General.Warning,
                JBLabel.LEFT
            );
            warnLabel.setFont(JBUI.Fonts.smallFont());
            warnLabel.setForeground(WARN_FG);
            left.add(warnLabel);

            ActionLink switchLink = new ActionLink(
                MybatisXBundle.message("xmlDataSource.action.switchToMybatisX"),
                (ActionListener) e -> {
                    MybatisXDataSourceState state = MybatisXDataSourceState.getInstance();
                    state.setProviderMode(DataSourceProviderMode.MYBATISX);
                    state.notifyChanged();
                }
            );
            switchLink.setFont(JBUI.Fonts.smallFont());
            left.add(switchLink);
        } else {
            AtomicBoolean updating = new AtomicBoolean(false);

            DataSourceTreeSelector dsSelector = new DataSourceTreeSelector((chosenDs, explicitSchema) -> {
                if (updating.get() || project.isDisposed()) {
                    return;
                }
                String resolvedSchema = resolveInitialSchemaKey(project, chosenDs, explicitSchema, snapshot);
                service.setSelection(snapshot.mode(), chosenDs.id(), resolvedSchema);
            });
            dsSelector.setMinimumAndPreferredWidth(JBUI.scale(200));
            dsSelector.setPlaceholderText(MybatisXBundle.message("xmlDataSource.placeholder.selectDataSource"));
            dsSelector.setClearHandler(() -> {
                if (!project.isDisposed()) {
                    service.clearSelection(snapshot.mode());
                }
            });
            dsSelector.setDataSources(snapshot.dataSources(), snapshot.selectedDs(), snapshot.selectedSchemaKey());
            left.add(dsSelector);

            JBLabel schemaLabel = new JBLabel(MybatisXBundle.message("xmlDataSource.bar.databaseLabel"));
            schemaLabel.setFont(JBUI.Fonts.smallFont());
            left.add(schemaLabel);

            ComboBox<SchemaDescriptor> schemaCombo = new ComboBox<>();
            schemaCombo.setMinimumAndPreferredWidth(JBUI.scale(130));
            schemaCombo.setRenderer(SimpleListCellRenderer.create((label, schema, index) -> {
                if (schema == null || schema.key().isBlank()) {
                    label.setText(MybatisXBundle.message("sqlConvert.schema.default"));
                    label.setIcon(null);
                } else {
                    label.setText(schema.displayName());
                    label.setIcon(schema.icon() != null ? schema.icon() : AllIcons.Nodes.DataSchema);
                }
            }));

            updating.set(true);
            try {
                DefaultComboBoxModel<SchemaDescriptor> model = new DefaultComboBoxModel<>();
                SchemaDescriptor defaultItem = new SchemaDescriptor("", MybatisXBundle.message("sqlConvert.schema.default"));
                SchemaDescriptor matched = null;
                for (SchemaDescriptor s : snapshot.schemas()) {
                    model.addElement(s);
                    if (snapshot.selectedSchemaKey() != null && Objects.equals(s.key(), snapshot.selectedSchemaKey())) {
                        matched = s;
                    }
                }
                if (snapshot.selectedSchemaKey() != null && !snapshot.selectedSchemaKey().isBlank() && matched == null) {
                    matched = new SchemaDescriptor(snapshot.selectedSchemaKey(), snapshot.selectedSchemaKey(), AllIcons.Nodes.DataSchema);
                    model.addElement(matched);
                }
                model.addElement(defaultItem);
                schemaCombo.setModel(model);
                schemaCombo.setSelectedItem(matched != null ? matched : defaultItem);
                schemaCombo.setEnabled(snapshot.selectedDs() != null);
            } finally {
                updating.set(false);
            }
            dsSelector.matchHeightOf(schemaCombo);

            schemaCombo.addActionListener(e -> {
                if (updating.get() || project.isDisposed() || snapshot.selectedDs() == null) {
                    return;
                }
                SchemaDescriptor chosen = (SchemaDescriptor) schemaCombo.getSelectedItem();
                String key = chosen != null ? chosen.key() : "";
                service.setSelection(snapshot.mode(), snapshot.selectedDs().id(), key);
            });
            left.add(schemaCombo);

            JButton refreshBtn = new JButton(AllIcons.Actions.Refresh);
            refreshBtn.setFocusable(false);
            int btnHeight = Math.max(JBUI.scale(24), schemaCombo.getPreferredSize().height);
            refreshBtn.setPreferredSize(new Dimension(JBUI.scale(26), btnHeight));
            refreshBtn.setToolTipText(MybatisXBundle.message("xmlDataSource.tooltip.refreshMetadata"));
            refreshBtn.setEnabled(snapshot.selectedDs() != null);
            refreshBtn.addActionListener(e -> {
                if (!project.isDisposed()) {
                    service.forceRefreshMetadata();
                }
            });
            left.add(refreshBtn);

            addStatusComponent(left, project, snapshot);
        }

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, JBUI.scale(6), 0));
        right.setOpaque(false);

        JBCheckBox validateCheck = new JBCheckBox(
            MybatisXBundle.message("xmlDataSource.bar.validateTagSql"),
            snapshot.validateTagSqlSyntax()
        );
        validateCheck.setOpaque(false);
        validateCheck.setFocusable(false);
        validateCheck.setFont(JBUI.Fonts.smallFont());
        validateCheck.setToolTipText(MybatisXBundle.message("xmlDataSource.tooltip.validateTagSql"));
        validateCheck.addActionListener(e -> {
            MybatisXDataSourceState state = MybatisXDataSourceState.getInstance();
            state.setValidateTagSqlSyntax(validateCheck.isSelected());
            state.notifyChanged();
        });
        right.add(validateCheck);

        JButton settingsBtn = new JButton(AllIcons.General.Settings);
        settingsBtn.setFocusable(false);
        settingsBtn.setPreferredSize(JBUI.size(26, JBUI.scale(24)));
        settingsBtn.setToolTipText(MybatisXBundle.message("xmlDataSource.tooltip.openDataSourceSettings"));
        settingsBtn.addActionListener(e -> {
            if (!project.isDisposed()) {
                if (snapshot.mode() == DataSourceProviderMode.MYBATISX) {
                    new DataSourceManagerDialog(project).show();
                } else {
                    ShowSettingsUtil.getInstance().showSettingsDialog(project, DataSourceQueryConfigurable.class);
                }
            }
        });
        right.add(settingsBtn);

        bar.add(left, BorderLayout.CENTER);
        bar.add(right, BorderLayout.EAST);
        return bar;
    }

    private static void addStatusComponent(@NotNull JPanel target,
                                           @NotNull Project project,
                                           @NotNull BannerSnapshot snapshot) {
        if (snapshot.dataSources().isEmpty()) {
            if (snapshot.mode() == DataSourceProviderMode.MYBATISX) {
                ActionLink configLink = new ActionLink(
                    MybatisXBundle.message("xmlDataSource.action.configureMybatisX"),
                    (ActionListener) e -> {
                        if (!project.isDisposed()) {
                            new DataSourceManagerDialog(project).show();
                        }
                    }
                );
                configLink.setFont(JBUI.Fonts.smallFont());
                target.add(configLink);
            } else {
                JBLabel hint = new JBLabel(MybatisXBundle.message("xmlDataSource.status.noDataGripSources"));
                hint.setFont(JBUI.Fonts.smallFont());
                hint.setForeground(UIUtil.getContextHelpForeground());
                target.add(hint);
            }
            return;
        }

        if (snapshot.selectedDs() == null) {
            JBLabel hint = new JBLabel(MybatisXBundle.message("xmlDataSource.status.selectHint"));
            hint.setFont(JBUI.Fonts.smallFont());
            hint.setForeground(UIUtil.getContextHelpForeground());
            target.add(hint);
            return;
        }

        if (snapshot.refreshing()) {
            JBLabel syncing = new JBLabel(
                MybatisXBundle.message("xmlDataSource.status.syncing"),
                AllIcons.Process.Step_1,
                JBLabel.LEFT
            );
            syncing.setFont(JBUI.Fonts.smallFont());
            syncing.setForeground(UIUtil.getContextHelpForeground());
            target.add(syncing);
            return;
        }

        if (snapshot.loadedTableCount() > 0) {
            JBLabel loaded = new JBLabel(
                MybatisXBundle.message("xmlDataSource.status.tablesLoaded", snapshot.loadedTableCount()),
                AllIcons.General.InspectionsOK,
                JBLabel.LEFT
            );
            loaded.setFont(JBUI.Fonts.smallFont());
            loaded.setForeground(OK_FG);
            loaded.setToolTipText(MybatisXBundle.message("xmlDataSource.bar.sharedProjectTooltip"));
            target.add(loaded);
        } else {
            String key = snapshot.mode() == DataSourceProviderMode.DATAGRIP
                ? "xmlDataSource.status.noMetadataDataGrip"
                : "xmlDataSource.status.noMetadataMybatisX";
            JBLabel emptyMeta = new JBLabel(MybatisXBundle.message(key), AllIcons.General.Warning, JBLabel.LEFT);
            emptyMeta.setFont(JBUI.Fonts.smallFont());
            emptyMeta.setForeground(WARN_FG);
            target.add(emptyMeta);
        }
    }

    private static @Nullable String resolveInitialSchemaKey(@NotNull Project project,
                                                            @NotNull DataSourceDescriptor chosenDs,
                                                            @Nullable String explicitSchema,
                                                            @NotNull BannerSnapshot snapshot) {
        if (explicitSchema != null) {
            return explicitSchema;
        }
        // Keep currently selected schema if re-selecting the same DataSource
        if (snapshot.selectedDs() != null && Objects.equals(snapshot.selectedDs().id(), chosenDs.id())
            && snapshot.selectedSchemaKey() != null && !snapshot.selectedSchemaKey().isBlank()) {
            return snapshot.selectedSchemaKey();
        }
        List<SchemaDescriptor> schemas = chosenDs.schemas();
        if (schemas.isEmpty()) {
            SqlExecutionBridge bridge = SqlExecutionBridge.getInstance(project);
            if (bridge != null) {
                schemas = ReadAction.compute(() -> bridge.listSchemas(chosenDs.id()));
            }
        }
        if (schemas.size() == 1) {
            return schemas.get(0).key();
        }
        for (SchemaDescriptor s : schemas) {
            if (!DataSourceRanker.isSystemSchema(s.key())) {
                return s.key();
            }
        }
        return schemas.isEmpty() ? "" : schemas.get(0).key();
    }

    private static @Nullable DataSourceDescriptor findById(@NotNull List<DataSourceDescriptor> list,
                                                           @Nullable String id) {
        if (id == null || id.isBlank()) {
            return null;
        }
        for (DataSourceDescriptor ds : list) {
            if (Objects.equals(ds.id(), id)) {
                return ds;
            }
        }
        return null;
    }
}
