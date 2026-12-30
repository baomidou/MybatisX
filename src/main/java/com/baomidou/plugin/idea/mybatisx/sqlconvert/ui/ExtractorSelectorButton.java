package com.baomidou.plugin.idea.mybatisx.sqlconvert.ui;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.setting.DataExtractorConfigurable;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.DataExtractorRegistry;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.ExtractorConfigMode;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.ExtractorDescriptor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.TableKeyInfo;
import com.intellij.icons.AllIcons;
import com.intellij.ide.DataManager;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.actionSystem.KeepPopupOnPerform;
import com.intellij.openapi.options.ShowSettingsUtil;
import com.intellij.openapi.project.DumbAwareToggleAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.openapi.ui.popup.ListPopup;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JButton;
import javax.swing.SwingConstants;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Compact DataGrip-style extractor selector button (e.g., {@code CSV ▾} / {@code TSV ▾}).
 * Selecting an extractor only updates the active copy rule and never mutates the clipboard.
 */
public class ExtractorSelectorButton extends JButton {

    private final @Nullable Project project;
    private @NotNull ExtractorDescriptor activeExtractor;
    private final @Nullable Consumer<ExtractorDescriptor> onExtractorChanged;
    private boolean hasComputedOrGeneratedMetadata;
    private @NotNull List<TableKeyInfo> tableKeys = List.of();
    private @NotNull List<String> resultColumnNames = List.of();

    public ExtractorSelectorButton(@Nullable Project project,
                                   @Nullable Consumer<ExtractorDescriptor> onExtractorChanged) {
        this.project = project;
        this.onExtractorChanged = onExtractorChanged;
        this.activeExtractor = DataExtractorRegistry.getActiveExtractor();
        setIcon(AllIcons.General.ArrowDown);
        setHorizontalTextPosition(SwingConstants.LEFT);
        setIconTextGap(JBUI.scale(4));
        setFocusable(false);
        setMargin(JBUI.insets(2, 8, 2, 6));
        setToolTipText(MybatisXBundle.message("sqlConvert.extractor.tooltip"));
        updateButtonLabel();
        addActionListener(e -> showPopup());
    }

    public @NotNull ExtractorDescriptor getActiveExtractor() {
        return activeExtractor;
    }

    public void setHasComputedOrGeneratedMetadata(boolean hasMetadata) {
        this.hasComputedOrGeneratedMetadata = hasMetadata;
    }

    public void setTableMetadata(@NotNull List<TableKeyInfo> tableKeys, @NotNull List<String> columnNames) {
        this.tableKeys = List.copyOf(tableKeys);
        this.resultColumnNames = List.copyOf(columnNames);
        updateButtonLabel();
    }

    public void refreshFromRegistry() {
        this.activeExtractor = DataExtractorRegistry.getActiveExtractor();
        updateButtonLabel();
    }

    public void setActiveExtractor(@NotNull ExtractorDescriptor descriptor) {
        this.activeExtractor = descriptor;
        DataExtractorRegistry.setActiveExtractor(descriptor);
        updateButtonLabel();
        if (onExtractorChanged != null) {
            onExtractorChanged.accept(descriptor);
        }
    }

    private void selectSqlUpdateWithKey(@NotNull ExtractorDescriptor descriptor, @NotNull String keyToken) {
        DataExtractorRegistry.setUpdateKeyToken(keyToken);
        setActiveExtractor(descriptor);
    }

    private void updateButtonLabel() {
        if (activeExtractor.supportsUpdateKeySelection()) {
            String suffix = formatActiveUpdateKeySuffix();
            if (suffix != null && !suffix.isEmpty()) {
                setText(activeExtractor.displayName() + " (" + suffix + ")");
                return;
            }
        }
        setText(activeExtractor.displayName());
    }

    private @Nullable String formatActiveUpdateKeySuffix() {
        String token = DataExtractorRegistry.getUpdateKeyToken();
        if (TableKeyInfo.isAutoToken(token)) {
            return null;
        }
        if (TableKeyInfo.isPrimaryKeyToken(token)) {
            for (TableKeyInfo key : tableKeys) {
                if (key.primaryKey()) {
                    return key.joinedColumns();
                }
            }
            return MybatisXBundle.message("sqlConvert.extractor.updateKey.pkShort");
        }
        if (token.startsWith(TableKeyInfo.TOKEN_INDEX_PREFIX)) {
            return token.substring(TableKeyInfo.TOKEN_INDEX_PREFIX.length()).trim();
        }
        return null;
    }

    private void showPopup() {
        ListPopup popup = JBPopupFactory.getInstance().createActionGroupPopup(
            MybatisXBundle.message("sqlConvert.extractor.menuTitle"),
            buildActionGroup(true),
            DataManager.getInstance().getDataContext(this),
            JBPopupFactory.ActionSelectionAid.SPEEDSEARCH,
            true
        );
        popup.setAdText(MybatisXBundle.message("sqlConvert.extractor.adText"), SwingConstants.LEFT);
        popup.showUnderneathOf(this);
    }

    /**
     * Builds the unified DataGrip-style extractor action group (all backed by concrete files on disk).
     * Rendered by the platform ListPopup for the button and reused by {@link ResultTablePanel}'s context menu.
     */
    public @NotNull DefaultActionGroup buildActionGroup(boolean includeActions) {
        DefaultActionGroup group = new DefaultActionGroup();

        List<ExtractorDescriptor> allScripts = DataExtractorRegistry.listScriptExtractors();
        List<ExtractorDescriptor> sqlScripts = new ArrayList<>();
        List<ExtractorDescriptor> otherScripts = new ArrayList<>();
        for (ExtractorDescriptor d : allScripts) {
            if (d.isSqlGroup()) {
                sqlScripts.add(d);
            } else {
                otherScripts.add(d);
            }
        }

        // Group 1: SQL extractors (materialized .groovy scripts) + column skip toggles
        if (!sqlScripts.isEmpty()) {
            group.addSeparator(MybatisXBundle.message("sqlConvert.extractor.group.sql"));
            for (ExtractorDescriptor d : sqlScripts) {
                group.add(d.supportsUpdateKeySelection() ? buildSqlUpdateGroup(d) : buildExtractorAction(d));
            }
        }
        group.addSeparator();
        group.add(UiActions.toggle(
            MybatisXBundle.message("sqlConvert.extractor.skipComputed"),
            DataExtractorRegistry::isSkipComputedColumns,
            () -> hasComputedOrGeneratedMetadata || DataExtractorRegistry.isSkipComputedColumns(),
            () -> hasComputedOrGeneratedMetadata
                ? MybatisXBundle.message("sqlConvert.extractor.skipComputed.tooltip")
                : MybatisXBundle.message("sqlConvert.extractor.metadataUnavailable"),
            DataExtractorRegistry::setSkipComputedColumns
        ));
        group.add(UiActions.toggle(
            MybatisXBundle.message("sqlConvert.extractor.skipGenerated"),
            DataExtractorRegistry::isSkipGeneratedColumns,
            () -> hasComputedOrGeneratedMetadata || DataExtractorRegistry.isSkipGeneratedColumns(),
            () -> hasComputedOrGeneratedMetadata
                ? MybatisXBundle.message("sqlConvert.extractor.skipGenerated.tooltip")
                : MybatisXBundle.message("sqlConvert.extractor.metadataUnavailable"),
            DataExtractorRegistry::setSkipGeneratedColumns
        ));

        // Group 2: CSV / Delimited formats (backed by csv-formats.xml)
        group.addSeparator(MybatisXBundle.message("sqlConvert.extractor.group.csv"));
        for (ExtractorDescriptor d : DataExtractorRegistry.listCsvExtractors()) {
            group.add(buildExtractorAction(d));
        }
        if (includeActions) {
            group.add(UiActions.action(
                MybatisXBundle.message("sqlConvert.extractor.configureFormats"),
                AllIcons.General.Settings,
                this::openExtractorSettings
            ));
        }

        // Group 3: Structured / Custom Scripts (.groovy / .js)
        group.addSeparator(MybatisXBundle.message("sqlConvert.extractor.group.scripts"));
        if (otherScripts.isEmpty()) {
            group.add(UiActions.action(
                MybatisXBundle.message("sqlConvert.extractor.noScripts"), null, () -> false, null, () -> { }
            ));
        } else {
            for (ExtractorDescriptor d : otherScripts) {
                group.add(buildExtractorAction(d));
            }
        }
        group.add(buildExtractorAction(DataExtractorRegistry.createDtoExtractor()));

        if (includeActions) {
            group.add(UiActions.action(
                MybatisXBundle.message("sqlConvert.extractor.refreshScripts"),
                AllIcons.Actions.Refresh,
                this::refreshFromRegistry
            ));
            group.add(buildOpenScriptDirAction());
        }
        return group;
    }

    private void openExtractorSettings() {
        ShowSettingsUtil.getInstance().showSettingsDialog(project, DataExtractorConfigurable.class);
        refreshFromRegistry();
    }

    private @NotNull AnAction buildOpenScriptDirAction() {
        String text = MybatisXBundle.message("sqlConvert.extractor.goToScriptDir");
        ExtractorConfigMode mode = DataExtractorRegistry.getEffectiveMode();
        if (mode == ExtractorConfigMode.MERGED) {
            DefaultActionGroup dirGroup = new DefaultActionGroup(text, true);
            dirGroup.getTemplatePresentation().setIcon(AllIcons.Nodes.Folder);
            dirGroup.add(UiActions.action(
                MybatisXBundle.message("sqlConvert.extractor.goToDataGripScriptDir"), null,
                () -> DataExtractorRegistry.openScriptDirectory(DataExtractorRegistry.getDataGripScriptDir())
            ));
            dirGroup.add(UiActions.action(
                MybatisXBundle.message("sqlConvert.extractor.goToMybatisXScriptDir"), null,
                () -> DataExtractorRegistry.openScriptDirectory(DataExtractorRegistry.getMybatisXScriptDir())
            ));
            return dirGroup;
        }
        return UiActions.action(text, AllIcons.Nodes.Folder, () -> DataExtractorRegistry.openScriptDirectory(
            mode == ExtractorConfigMode.SHARED_DATAGRIP
                ? DataExtractorRegistry.getDataGripScriptDir()
                : DataExtractorRegistry.getMybatisXScriptDir()
        ));
    }

    private @NotNull AnAction buildSqlUpdateGroup(@NotNull ExtractorDescriptor descriptor) {
        DefaultActionGroup submenu = new DefaultActionGroup(descriptor.displayName(), true) {
            @Override
            public void update(@NotNull AnActionEvent e) {
                e.getPresentation().setIcon(isActive(descriptor) ? AllIcons.Actions.Checked : null);
            }

            @Override
            public @NotNull ActionUpdateThread getActionUpdateThread() {
                return ActionUpdateThread.EDT;
            }
        };

        Set<String> availableCols = new LinkedHashSet<>();
        for (String col : resultColumnNames) {
            if (col != null && !col.isBlank()) {
                availableCols.add(col.trim().toLowerCase(Locale.ROOT));
            }
        }

        if (tableKeys.isEmpty()) {
            submenu.add(UiActions.action(
                MybatisXBundle.message("sqlConvert.extractor.updateKey.none"), null, () -> false, null, () -> { }
            ));
        } else {
            for (TableKeyInfo key : tableKeys) {
                boolean keyColumnsPresent = availableCols.isEmpty() || containsAllColumns(availableCols, key.columnNames());
                String label = key.primaryKey()
                    ? MybatisXBundle.message("sqlConvert.extractor.updateKey.primaryKey", key.joinedColumns())
                    : MybatisXBundle.message("sqlConvert.extractor.updateKey.uniqueIndex", key.name(), key.joinedColumns());
                submenu.add(closeOnPerform(UiActions.toggle(
                    label,
                    () -> isActive(descriptor) && tokenMatchesKey(DataExtractorRegistry.getUpdateKeyToken(), key),
                    () -> keyColumnsPresent,
                    keyColumnsPresent ? null
                        : () -> MybatisXBundle.message("sqlConvert.extractor.updateKey.missingColumns", key.joinedColumns()),
                    state -> selectSqlUpdateWithKey(descriptor, key.selectionToken())
                )));
            }
        }

        submenu.addSeparator();
        submenu.add(closeOnPerform(UiActions.toggle(
            MybatisXBundle.message("sqlConvert.extractor.updateKey.auto"),
            () -> isActive(descriptor) && !matchesAnyExplicitKey(DataExtractorRegistry.getUpdateKeyToken()),
            UiActions.always(),
            () -> MybatisXBundle.message("sqlConvert.extractor.updateKey.autoTooltip"),
            state -> selectSqlUpdateWithKey(descriptor, TableKeyInfo.TOKEN_AUTO)
        )));
        return submenu;
    }

    private boolean isActive(@NotNull ExtractorDescriptor d) {
        return d.id().equals(activeExtractor.id());
    }

    private boolean matchesAnyExplicitKey(@NotNull String token) {
        for (TableKeyInfo key : tableKeys) {
            if (tokenMatchesKey(token, key)) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsAllColumns(@NotNull Set<String> availableLower, @NotNull List<String> required) {
        for (String col : required) {
            if (!availableLower.contains(col.toLowerCase(Locale.ROOT))) {
                return false;
            }
        }
        return true;
    }

    private static boolean tokenMatchesKey(@NotNull String activeToken, @NotNull TableKeyInfo key) {
        if (TableKeyInfo.isAutoToken(activeToken)) {
            return false;
        }
        if (key.primaryKey()) {
            return TableKeyInfo.isPrimaryKeyToken(activeToken);
        }
        return activeToken.equalsIgnoreCase(key.selectionToken());
    }

    private @NotNull AnAction buildExtractorAction(@NotNull ExtractorDescriptor d) {
        String description;
        if (!d.available()) {
            description = d.unavailableReason();
        } else if (d.isScript() && d.scriptPath() != null) {
            String srcLabel = d.source() == ExtractorDescriptor.Source.MYBATISX ? "MybatisX" : "DataGrip";
            description = srcLabel + " · " + d.scriptPath().getFileName();
        } else {
            description = null;
        }
        return closeOnPerform(UiActions.toggle(
            d.displayName(),
            () -> isActive(d),
            d::available,
            description == null ? null : () -> description,
            state -> setActiveExtractor(d)
        ));
    }

    private static @NotNull DumbAwareToggleAction closeOnPerform(@NotNull DumbAwareToggleAction action) {
        action.getTemplatePresentation().setKeepPopupOnPerform(KeepPopupOnPerform.Never);
        return action;
    }
}
