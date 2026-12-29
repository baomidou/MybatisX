package com.baomidou.plugin.idea.mybatisx.datasource.ui;

import com.baomidou.plugin.idea.mybatisx.datasource.model.DataSourceBindingScope;
import com.baomidou.plugin.idea.mybatisx.datasource.model.DataSourceProviderMode;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.MybatisXDataSourceState;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.ProjectMapperDataSourceService;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.ProjectMapperDataSourceService.ResolvedBinding;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.ProjectMapperDataSourceService.ResolvedDialectInfo;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.ProjectMapperDataSourceService.VersionSource;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlKeywordVersionRegistry;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.injection.IdeaBuiltInSqlInjectionManager;
import com.baomidou.plugin.idea.mybatisx.setting.DataSourceQueryConfigurable;
import com.baomidou.plugin.idea.mybatisx.setting.SettingsSessionContext;
import com.baomidou.plugin.idea.mybatisx.setting.SqlHighlightingConfigurable;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.MapperAnnotationSqlSupport;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.DataSourceDescriptor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.SchemaDescriptor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.DataSourceRanker;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.ui.DataSourceTreeSelector;
import com.baomidou.plugin.idea.mybatisx.util.DomUtils;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.event.CaretEvent;
import com.intellij.openapi.editor.event.CaretListener;
import com.intellij.openapi.fileEditor.FileEditor;
import com.intellij.openapi.fileEditor.TextEditor;
import com.intellij.openapi.options.ShowSettingsUtil;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.xml.XmlTag;
import com.intellij.ui.EditorNotificationProvider;
import com.intellij.ui.EditorNotifications;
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
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

/**
 * Editor top bar shown at the top of MyBatis Mapper XML files to switch the active
 * DataSource and Database/Schema (at {@link DataSourceBindingScope#PROJECT},
 * {@link DataSourceBindingScope#XML_FILE}, or {@link DataSourceBindingScope#TAG} scope),
 * monitor/trigger IDEA native SQL Resolution Scopes sync in DataGrip mode,
 * and toggle tag-level SQL syntax &amp; column validation.
 * <p>
 * IMPORTANT: Contains zero {@code com.intellij.database.*} or {@code com.intellij.sql.*} imports
 * so Community Edition runs safely.
 */
public final class MapperXmlDataSourceEditorNotificationProvider implements EditorNotificationProvider, DumbAware {

    private static final Color OK_FG = new JBColor(new Color(0x1A7F37), new Color(0x57AB5A));
    private static final Color WARN_FG = new JBColor(new Color(0x9A6700), new Color(0xE3B341));
    private static final Set<String> STATEMENT_TAGS = Set.of("select", "insert", "update", "delete");
    private static final Key<Boolean> TAG_CARET_LISTENER_KEY = Key.create("mybatisx.xmlDataSource.tagCaretListener");

    private record BannerSnapshot(
        @NotNull DataSourceProviderMode mode,
        @NotNull DataSourceBindingScope bindingScope,
        @NotNull VirtualFile file,
        boolean isAnnotationFile,
        @Nullable String activeStatementId,
        @Nullable DataSourceBindingScope bindingSourceScope,
        boolean databasePluginAvailable,
        boolean validateTagSqlSyntax,
        @NotNull List<DataSourceDescriptor> dataSources,
        @Nullable DataSourceDescriptor selectedDs,
        @NotNull List<SchemaDescriptor> schemas,
        @Nullable String selectedSchemaKey,
        boolean refreshing,
        int loadedTableCount,
        boolean ideaBuiltInSqlInjectionEnabled,
        @Nullable ResolvedDialectInfo dialectInfo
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
        boolean isXmlFile = "xml".equalsIgnoreCase(file.getExtension());
        boolean isAnnotationFile = !isXmlFile && MapperAnnotationSqlSupport.isSupportedCodeFile(file);
        if (!isXmlFile && !isAnnotationFile) {
            return fileEditor -> null;
        }
        boolean supported = ReadAction.compute(() -> {
            if (project.isDisposed()) {
                return false;
            }
            PsiFile psiFile = PsiManager.getInstance(project).findFile(file);
            return isXmlFile
                ? DomUtils.isMybatisFile(psiFile)
                : MapperAnnotationSqlSupport.hasStatementAnnotation(psiFile);
        });
        if (!supported) {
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
        if (!MybatisXDataSourceState.isShowMapperXmlDataSourceBarSafe()) {
            return fileEditor -> null;
        }

        DataSourceBindingScope bindingScope = service.getBindingScope();
        boolean dbAvailable = service.isDatabasePluginAvailable();
        boolean validateEnabled = MybatisXDataSourceState.isValidateTagSqlSyntaxSafe();
        SqlExecutionBridge bridge = SqlExecutionBridge.getInstance(project);
        List<DataSourceDescriptor> dataSources = bridge != null
            ? ReadAction.compute(bridge::listDataSources)
            : List.of();

        return fileEditor -> {
            String activeStatementId = null;
            if (bindingScope == DataSourceBindingScope.TAG && fileEditor instanceof TextEditor textEditor) {
                activeStatementId = installCaretListenerAndResolveTagId(project, file, textEditor);
            }
            ResolvedBinding resolved = service.resolveEffectiveBindingForMode(
                mode, bindingScope, file.getPath(), activeStatementId
            );
            String effectiveDsId = resolved != null ? resolved.dataSourceId() : null;
            String effectiveSchemaKey = resolved != null ? resolved.normalizedSchemaKey() : null;
            DataSourceBindingScope sourceScope = resolved != null ? resolved.sourceScope() : null;

            DataSourceDescriptor selectedDs = findById(dataSources, effectiveDsId);
            List<SchemaDescriptor> schemas = List.of();
            boolean refreshing = false;
            int loadedTableCount = 0;

            if (selectedDs != null && bridge != null) {
                final String dsId = selectedDs.id();
                schemas = !selectedDs.schemas().isEmpty()
                    ? selectedDs.schemas()
                    : ReadAction.compute(() -> bridge.listSchemas(dsId));
                refreshing = bridge.isMetadataRefreshing(dsId);
                loadedTableCount = ReadAction.compute(() -> bridge.getLoadedTableCount(dsId, effectiveSchemaKey));
            }

            boolean ideaBuiltInSqlInjectionEnabled = !isAnnotationFile
                && IdeaBuiltInSqlInjectionManager.hasEnabledMybatisMapperSqlInjection(project);
            ResolvedDialectInfo dialectInfo = selectedDs != null
                ? service.resolveEffectiveDialectInfo(file.getPath(), activeStatementId)
                : null;

            BannerSnapshot snapshot = new BannerSnapshot(
                mode,
                bindingScope,
                file,
                isAnnotationFile,
                activeStatementId,
                sourceScope,
                dbAvailable,
                validateEnabled,
                dataSources,
                selectedDs,
                schemas,
                effectiveSchemaKey,
                refreshing,
                loadedTableCount,
                ideaBuiltInSqlInjectionEnabled,
                dialectInfo
            );
            return buildHeaderBar(project, service, snapshot);
        };
    }

    private static @Nullable String installCaretListenerAndResolveTagId(@NotNull Project project,
                                                                        @NotNull VirtualFile file,
                                                                        @NotNull TextEditor textEditor) {
        Editor editor = textEditor.getEditor();
        String currentId = resolveStatementIdAtOffset(project, file, editor.getCaretModel().getOffset());
        if (!Boolean.TRUE.equals(editor.getUserData(TAG_CARET_LISTENER_KEY))) {
            editor.putUserData(TAG_CARET_LISTENER_KEY, Boolean.TRUE);
            AtomicReference<String> lastStmtId = new AtomicReference<>(currentId);
            editor.getCaretModel().addCaretListener(new CaretListener() {
                @Override
                public void caretPositionChanged(@NotNull CaretEvent event) {
                    if (project.isDisposed() || !file.isValid()) {
                        return;
                    }
                    ProjectMapperDataSourceService svc = ProjectMapperDataSourceService.getInstance(project);
                    if (svc == null || svc.getBindingScope() != DataSourceBindingScope.TAG) {
                        return;
                    }
                    int offset = event.getEditor().getCaretModel().getOffset();
                    String nextId = resolveStatementIdAtOffset(project, file, offset);
                    String prevId = lastStmtId.getAndSet(nextId);
                    if (!Objects.equals(prevId, nextId)) {
                        EditorNotifications.getInstance(project).updateNotifications(file);
                    }
                }
            });
        }
        return currentId;
    }

    private static @Nullable String resolveStatementIdAtOffset(@NotNull Project project,
                                                               @NotNull VirtualFile file,
                                                               int offset) {
        return ReadAction.compute(() -> {
            if (project.isDisposed() || !file.isValid()) {
                return null;
            }
            PsiFile psiFile = PsiManager.getInstance(project).findFile(file);
            if (psiFile == null) {
                return null;
            }
            if (!"xml".equalsIgnoreCase(file.getExtension())) {
                return MapperAnnotationSqlSupport.resolveStatementIdAtOffset(psiFile, offset);
            }
            int safeOffset = Math.max(0, Math.min(offset, Math.max(0, psiFile.getTextLength() - 1)));
            PsiElement leaf = psiFile.findElementAt(safeOffset);
            if (leaf == null) {
                return null;
            }
            XmlTag tag = PsiTreeUtil.getParentOfType(leaf, XmlTag.class, false);
            while (tag != null) {
                String name = tag.getName().toLowerCase(Locale.ROOT);
                if (STATEMENT_TAGS.contains(name)) {
                    String id = tag.getAttributeValue("id");
                    return (id == null || id.isBlank()) ? null : id.trim();
                }
                tag = tag.getParentTag();
            }
            return null;
        });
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
        String scopeLabel = buildScopeBadgeText(snapshot);
        JBLabel dsLabel = new JBLabel(
            MybatisXBundle.message("xmlDataSource.bar.dataSourceLabelScoped", modeShort, scopeLabel),
            AllIcons.Nodes.DataTables,
            JBLabel.LEFT
        );
        dsLabel.setFont(JBUI.Fonts.smallFont());
        dsLabel.setToolTipText(buildScopeTooltip(snapshot));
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
                applySelectionForScope(service, snapshot, chosenDs.id(), resolvedSchema);
            });
            dsSelector.setMinimumAndPreferredWidth(JBUI.scale(200));
            dsSelector.setPlaceholderText(MybatisXBundle.message("xmlDataSource.placeholder.selectDataSource"));
            dsSelector.setClearHandler(() -> {
                if (!project.isDisposed()) {
                    clearSelectionForScope(service, snapshot);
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
                applySelectionForScope(service, snapshot, snapshot.selectedDs().id(), key);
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
                    service.forceRefreshMetadata(snapshot.file().getPath(), snapshot.activeStatementId());
                }
            });
            left.add(refreshBtn);

            addStatusComponent(left, project, service, snapshot);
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
        settingsBtn.setPreferredSize(JBUI.size(26, 24));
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

        if (!snapshot.ideaBuiltInSqlInjectionEnabled()) {
            return bar;
        }

        JPanel container = new JPanel(new BorderLayout());
        container.add(bar, BorderLayout.CENTER);
        container.add(buildIdeaSqlInjectionWarningStrip(project), BorderLayout.SOUTH);
        return container;
    }

    private static @NotNull JComponent buildIdeaSqlInjectionWarningStrip(@NotNull Project project) {
        JPanel strip = new JPanel(new BorderLayout(JBUI.scale(8), 0));
        strip.setBackground(SettingsSessionContext.WARN_BANNER_BG);
        strip.setBorder(JBUI.Borders.compound(
            JBUI.Borders.customLineBottom(JBColor.border()),
            JBUI.Borders.empty(3, 8)
        ));

        String tooltip = MybatisXBundle.message("xmlDataSource.tooltip.ideaSqlInjectionEnabled");
        JBLabel warnLabel = new JBLabel(
            "<html>" + MybatisXBundle.message("xmlDataSource.status.ideaSqlInjectionEnabled") + "</html>",
            AllIcons.General.Warning,
            JBLabel.LEFT
        );
        warnLabel.setFont(JBUI.Fonts.smallFont());
        warnLabel.setForeground(WARN_FG);
        warnLabel.setToolTipText(tooltip);
        strip.add(warnLabel, BorderLayout.CENTER);

        ActionLink disableLink = new ActionLink(
            MybatisXBundle.message("xmlDataSource.action.disableIdeaSqlInjection"),
            (ActionListener) e -> {
                if (!project.isDisposed()) {
                    MybatisXDataSourceState state = MybatisXDataSourceState.getInstance();
                    if (state != null) {
                        state.setAutoDisabledIdeaSqlInjectionOnce(true);
                    }
                    IdeaBuiltInSqlInjectionManager.setMybatisMapperSqlInjectionEnabled(project, false);
                }
            }
        );
        disableLink.setFont(JBUI.Fonts.smallFont());
        disableLink.setToolTipText(tooltip);
        strip.add(disableLink, BorderLayout.EAST);
        return strip;
    }

    private static void applySelectionForScope(@NotNull ProjectMapperDataSourceService service,
                                               @NotNull BannerSnapshot snapshot,
                                               @NotNull String dataSourceId,
                                               @Nullable String schemaKey) {
        switch (snapshot.bindingScope()) {
            case PROJECT -> service.setSelection(snapshot.mode(), dataSourceId, schemaKey);
            case XML_FILE -> service.setFileSelection(snapshot.mode(), snapshot.file(), snapshot.file().getPath(), dataSourceId, schemaKey);
            case TAG -> {
                if (snapshot.activeStatementId() != null) {
                    service.setTagSelection(
                        snapshot.mode(), snapshot.file(), snapshot.file().getPath(),
                        snapshot.activeStatementId(), dataSourceId, schemaKey
                    );
                } else {
                    service.setFileSelection(snapshot.mode(), snapshot.file(), snapshot.file().getPath(), dataSourceId, schemaKey);
                }
            }
        }
    }

    private static void clearSelectionForScope(@NotNull ProjectMapperDataSourceService service,
                                               @NotNull BannerSnapshot snapshot) {
        switch (snapshot.bindingScope()) {
            case PROJECT -> service.clearSelection(snapshot.mode());
            case XML_FILE -> service.clearFileSelection(snapshot.mode(), snapshot.file(), snapshot.file().getPath());
            case TAG -> {
                if (snapshot.activeStatementId() != null) {
                    service.clearTagSelection(
                        snapshot.mode(), snapshot.file(), snapshot.file().getPath(), snapshot.activeStatementId()
                    );
                } else {
                    service.clearFileSelection(snapshot.mode(), snapshot.file(), snapshot.file().getPath());
                }
            }
        }
    }

    private static @NotNull String buildScopeBadgeText(@NotNull BannerSnapshot snapshot) {
        return switch (snapshot.bindingScope()) {
            case PROJECT -> MybatisXBundle.message("xmlDataSource.scope.project");
            case XML_FILE -> MybatisXBundle.message(
                snapshot.isAnnotationFile() ? "xmlDataSource.scope.codeFile" : "xmlDataSource.scope.xmlFile"
            );
            case TAG -> snapshot.activeStatementId() != null
                ? MybatisXBundle.message(
                    snapshot.isAnnotationFile() ? "xmlDataSource.scope.method" : "xmlDataSource.scope.tag",
                    snapshot.activeStatementId()
                )
                : MybatisXBundle.message(
                    snapshot.isAnnotationFile() ? "xmlDataSource.scope.codeFile" : "xmlDataSource.scope.xmlFile"
                );
        };
    }

    private static @NotNull String buildScopeTooltip(@NotNull BannerSnapshot snapshot) {
        String base = switch (snapshot.bindingScope()) {
            case PROJECT -> MybatisXBundle.message("xmlDataSource.bar.sharedProjectTooltip");
            case XML_FILE -> MybatisXBundle.message(
                snapshot.isAnnotationFile() ? "xmlDataSource.bar.codeFileScopeTooltip" : "xmlDataSource.bar.xmlFileScopeTooltip"
            );
            case TAG -> MybatisXBundle.message(
                snapshot.isAnnotationFile() ? "xmlDataSource.bar.methodScopeTooltip" : "xmlDataSource.bar.tagScopeTooltip"
            );
        };
        if (snapshot.bindingSourceScope() != null && snapshot.bindingSourceScope() != snapshot.bindingScope()) {
            String inheritedFrom = MybatisXBundle.message(snapshot.bindingSourceScope().getBundleKey());
            return base + " " + MybatisXBundle.message("xmlDataSource.bar.inheritedHint", inheritedFrom);
        }
        return base;
    }

    private static void addStatusComponent(@NotNull JPanel target,
                                           @NotNull Project project,
                                           @NotNull ProjectMapperDataSourceService service,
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
            loaded.setToolTipText(buildScopeTooltip(snapshot));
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

        addVersionBadge(target, project, snapshot);
    }

    private static void addVersionBadge(@NotNull JPanel target,
                                        @NotNull Project project,
                                        @NotNull BannerSnapshot snapshot) {
        ResolvedDialectInfo info = snapshot.dialectInfo();
        if (info == null || !SqlKeywordVersionRegistry.isVersionedDialect(info.canonicalDialect())) {
            return;
        }
        String dialectLabel = formatDialectLabel(info.canonicalDialect());
        if (info.versionSource() == VersionSource.DATASOURCE_DETECTED && info.effectiveVersion() != null) {
            String shortVer = info.effectiveVersion().toShortString();
            JBLabel verLabel = new JBLabel(
                MybatisXBundle.message("xmlDataSource.status.versionDetected", shortVer)
            );
            verLabel.setFont(JBUI.Fonts.smallFont());
            verLabel.setForeground(UIUtil.getContextHelpForeground());
            String detail = (info.rawDetectedVersion() != null && !info.rawDetectedVersion().isBlank())
                ? info.rawDetectedVersion()
                : shortVer;
            verLabel.setToolTipText(MybatisXBundle.message("xmlDataSource.tooltip.versionDetected", dialectLabel, detail));
            target.add(verLabel);
        } else if (info.versionSource() == VersionSource.DEFAULT_FALLBACK && info.effectiveVersion() != null) {
            String shortVer = info.effectiveVersion().toShortString();
            ActionLink fallbackLink = new ActionLink(
                MybatisXBundle.message("xmlDataSource.status.versionDefault", shortVer),
                (ActionListener) e -> {
                    if (!project.isDisposed()) {
                        ShowSettingsUtil.getInstance().showSettingsDialog(project, SqlHighlightingConfigurable.class);
                    }
                }
            );
            fallbackLink.setFont(JBUI.Fonts.smallFont());
            fallbackLink.setToolTipText(MybatisXBundle.message("xmlDataSource.tooltip.versionDefault", dialectLabel, shortVer));
            target.add(fallbackLink);
        } else {
            ActionLink genericLink = new ActionLink(
                MybatisXBundle.message("xmlDataSource.status.versionGenericOnly"),
                (ActionListener) e -> {
                    if (!project.isDisposed()) {
                        ShowSettingsUtil.getInstance().showSettingsDialog(project, SqlHighlightingConfigurable.class);
                    }
                }
            );
            genericLink.setFont(JBUI.Fonts.smallFont());
            genericLink.setToolTipText(MybatisXBundle.message("xmlDataSource.tooltip.versionGenericOnly", dialectLabel));
            target.add(genericLink);
        }
    }

    private static @NotNull String formatDialectLabel(@NotNull String canonical) {
        return switch (canonical) {
            case "mysql" -> "MySQL";
            case "postgresql" -> "PostgreSQL";
            case "oracle" -> "Oracle";
            default -> canonical.toUpperCase(Locale.ROOT);
        };
    }

    private static @Nullable String resolveInitialSchemaKey(@NotNull Project project,
                                                            @NotNull DataSourceDescriptor chosenDs,
                                                            @Nullable String explicitSchema,
                                                            @NotNull BannerSnapshot snapshot) {
        if (explicitSchema != null) {
            return explicitSchema;
        }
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
