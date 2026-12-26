package com.baomidou.plugin.idea.mybatisx.sqlconvert.ui;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.CsvFormatSpec;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.DataExtractorRegistry;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.ExtractorConfigMode;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.ExtractorDescriptor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.TableKeyInfo;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.intellij.ui.JBColor;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JButton;
import javax.swing.JCheckBoxMenuItem;
import javax.swing.JLabel;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JPopupMenu;
import javax.swing.JSeparator;
import javax.swing.SwingConstants;
import java.io.IOException;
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
    private @Nullable Consumer<ExtractorDescriptor> onExtractorChanged;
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
        if (activeExtractor.kind() == ExtractorDescriptor.Kind.BUILTIN_SQL_UPDATE) {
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
        JPopupMenu menu = new JPopupMenu();
        populateExtractorMenu(menu, true);
        menu.show(this, Math.max(0, getWidth() - menu.getPreferredSize().width), getHeight());
    }

    /**
     * Populates a popup menu or submenu with the full DataGrip-style extractor groups.
     * Reused by {@link ResultTablePanel}'s right-click context menu.
     */
    public void populateExtractorMenu(@NotNull JPopupMenu menu, boolean includeHeaderAndActions) {
        if (includeHeaderAndActions) {
            JLabel title = new JLabel(MybatisXBundle.message("sqlConvert.extractor.menuTitle"));
            title.setFont(JBFont.label().asBold());
            title.setForeground(UIUtil.getLabelForeground());
            title.setBorder(JBUI.Borders.empty(4, 12, 4, 12));
            menu.add(title);
            menu.add(new JSeparator());
        }

        // Group 1: Built-in SQL & structured formats
        addSectionHeader(menu, MybatisXBundle.message("sqlConvert.extractor.group.builtinSql"));
        boolean addedStructuredHeader = false;
        for (ExtractorDescriptor d : DataExtractorRegistry.listBuiltInExtractors()) {
            if (!addedStructuredHeader && isStructuredKind(d.kind())) {
                menu.add(new JSeparator());
                addSectionHeader(menu, MybatisXBundle.message("sqlConvert.extractor.group.structured"));
                addedStructuredHeader = true;
            }
            if (d.kind() == ExtractorDescriptor.Kind.BUILTIN_SQL_UPDATE) {
                menu.add(buildSqlUpdateSubmenu(d));
            } else {
                menu.add(buildExtractorItem(d));
            }
        }
        menu.add(new JSeparator());
        JCheckBoxMenuItem skipComputed = new JCheckBoxMenuItem(
            MybatisXBundle.message("sqlConvert.extractor.skipComputed"),
            DataExtractorRegistry.isSkipComputedColumns()
        );
        skipComputed.setToolTipText(hasComputedOrGeneratedMetadata
            ? MybatisXBundle.message("sqlConvert.extractor.skipComputed.tooltip")
            : MybatisXBundle.message("sqlConvert.extractor.metadataUnavailable"));
        skipComputed.setEnabled(hasComputedOrGeneratedMetadata || skipComputed.isSelected());
        skipComputed.addActionListener(e -> DataExtractorRegistry.setSkipComputedColumns(skipComputed.isSelected()));
        menu.add(skipComputed);

        JCheckBoxMenuItem skipGenerated = new JCheckBoxMenuItem(
            MybatisXBundle.message("sqlConvert.extractor.skipGenerated"),
            DataExtractorRegistry.isSkipGeneratedColumns()
        );
        skipGenerated.setToolTipText(hasComputedOrGeneratedMetadata
            ? MybatisXBundle.message("sqlConvert.extractor.skipGenerated.tooltip")
            : MybatisXBundle.message("sqlConvert.extractor.metadataUnavailable"));
        skipGenerated.setEnabled(hasComputedOrGeneratedMetadata || skipGenerated.isSelected());
        skipGenerated.addActionListener(e -> DataExtractorRegistry.setSkipGeneratedColumns(skipGenerated.isSelected()));
        menu.add(skipGenerated);

        // Group 2: CSV
        menu.add(new JSeparator());
        addSectionHeader(menu, MybatisXBundle.message("sqlConvert.extractor.group.csv"));
        for (ExtractorDescriptor d : DataExtractorRegistry.listCsvExtractors()) {
            menu.add(buildExtractorItem(d));
        }
        if (includeHeaderAndActions) {
            JMenuItem configCsv = new JMenuItem(
                MybatisXBundle.message("sqlConvert.extractor.configureCsv"),
                AllIcons.General.Settings
            );
            configCsv.addActionListener(e -> openCsvFormatDialog());
            menu.add(configCsv);
        }

        // Group 3: Scripts
        menu.add(new JSeparator());
        addSectionHeader(menu, MybatisXBundle.message("sqlConvert.extractor.group.scripts"));
        List<ExtractorDescriptor> scripts = DataExtractorRegistry.listScriptExtractors();
        if (scripts.isEmpty()) {
            JMenuItem emptyItem = new JMenuItem(MybatisXBundle.message("sqlConvert.extractor.noScripts"));
            emptyItem.setEnabled(false);
            menu.add(emptyItem);
        } else {
            for (ExtractorDescriptor d : scripts) {
                menu.add(buildExtractorItem(d));
            }
        }

        if (includeHeaderAndActions) {
            menu.add(new JSeparator());
            JMenuItem refreshItem = new JMenuItem(
                MybatisXBundle.message("sqlConvert.extractor.refreshScripts"),
                AllIcons.Actions.Refresh
            );
            refreshItem.addActionListener(e -> refreshFromRegistry());
            menu.add(refreshItem);
            addOpenScriptDirEntry(menu);
        }
    }

    public void populateSwitchSubmenu(@NotNull JMenu submenu) {
        JPopupMenu temp = new JPopupMenu();
        populateExtractorMenu(temp, false);
        while (temp.getComponentCount() > 0) {
            submenu.add(temp.getComponent(0));
        }
    }

    private void addOpenScriptDirEntry(@NotNull JPopupMenu menu) {
        ExtractorConfigMode mode = DataExtractorRegistry.getEffectiveMode();
        if (mode == ExtractorConfigMode.MERGED) {
            JMenu dirMenu = new JMenu(MybatisXBundle.message("sqlConvert.extractor.goToScriptDir"));
            dirMenu.setIcon(AllIcons.Nodes.Folder);
            JMenuItem dgItem = new JMenuItem(MybatisXBundle.message("sqlConvert.extractor.goToDataGripScriptDir"));
            dgItem.addActionListener(e -> DataExtractorRegistry.openScriptDirectory(DataExtractorRegistry.getDataGripScriptDir()));
            JMenuItem mxItem = new JMenuItem(MybatisXBundle.message("sqlConvert.extractor.goToMybatisXScriptDir"));
            mxItem.addActionListener(e -> DataExtractorRegistry.openScriptDirectory(DataExtractorRegistry.getMybatisXScriptDir()));
            dirMenu.add(dgItem);
            dirMenu.add(mxItem);
            menu.add(dirMenu);
        } else {
            JMenuItem dirItem = new JMenuItem(
                MybatisXBundle.message("sqlConvert.extractor.goToScriptDir"),
                AllIcons.Nodes.Folder
            );
            dirItem.addActionListener(e -> {
                if (mode == ExtractorConfigMode.SHARED_DATAGRIP) {
                    DataExtractorRegistry.openScriptDirectory(DataExtractorRegistry.getDataGripScriptDir());
                } else {
                    DataExtractorRegistry.openScriptDirectory(DataExtractorRegistry.getMybatisXScriptDir());
                }
            });
            menu.add(dirItem);
        }
    }

    private void openCsvFormatDialog() {
        List<CsvFormatSpec> formats = DataExtractorRegistry.listCsvFormats();
        String currentCsvId = activeExtractor.csvFormat() != null ? activeExtractor.csvFormat().getId() : CsvFormatSpec.ID_CSV;
        CsvFormatConfigDialog dialog = new CsvFormatConfigDialog(project, formats, currentCsvId);
        if (!dialog.showAndGet()) {
            return;
        }
        try {
            DataExtractorRegistry.saveCsvFormats(dialog.getFormats());
            refreshFromRegistry();
            String selectedId = dialog.getSelectedFormatId();
            if (selectedId != null) {
                for (ExtractorDescriptor d : DataExtractorRegistry.listCsvExtractors()) {
                    if (d.csvFormat() != null && d.csvFormat().getId().equals(selectedId)) {
                        setActiveExtractor(d);
                        break;
                    }
                }
            }
        } catch (IOException ex) {
            Messages.showErrorDialog(
                project,
                MybatisXBundle.message("sqlConvert.csvDialog.saveFailed", ex.getMessage()),
                MybatisXBundle.message("sqlConvert.csvDialog.title")
            );
        }
    }

    private @NotNull JMenu buildSqlUpdateSubmenu(@NotNull ExtractorDescriptor descriptor) {
        boolean isUpdateActive = descriptor.id().equals(activeExtractor.id());
        String activeToken = DataExtractorRegistry.getUpdateKeyToken();

        JMenu submenu = new JMenu(descriptor.displayName());
        if (isUpdateActive) {
            submenu.setIcon(AllIcons.Actions.Checked);
        }

        Set<String> availableCols = new LinkedHashSet<>();
        for (String col : resultColumnNames) {
            if (col != null && !col.isBlank()) {
                availableCols.add(col.trim().toLowerCase(Locale.ROOT));
            }
        }

        boolean matchedExplicitKey = false;
        if (tableKeys.isEmpty()) {
            JMenuItem noKeysItem = new JMenuItem(MybatisXBundle.message("sqlConvert.extractor.updateKey.none"));
            noKeysItem.setEnabled(false);
            submenu.add(noKeysItem);
        } else {
            for (TableKeyInfo key : tableKeys) {
                boolean keyColumnsPresent = availableCols.isEmpty() || containsAllColumns(availableCols, key.columnNames());
                boolean checked = isUpdateActive && tokenMatchesKey(activeToken, key);
                if (checked) {
                    matchedExplicitKey = true;
                }
                String label = key.primaryKey()
                    ? MybatisXBundle.message("sqlConvert.extractor.updateKey.primaryKey", key.joinedColumns())
                    : MybatisXBundle.message("sqlConvert.extractor.updateKey.uniqueIndex", key.name(), key.joinedColumns());
                JCheckBoxMenuItem keyItem = new JCheckBoxMenuItem(label, checked);
                if (!keyColumnsPresent) {
                    keyItem.setEnabled(false);
                    keyItem.setToolTipText(MybatisXBundle.message("sqlConvert.extractor.updateKey.missingColumns", key.joinedColumns()));
                }
                keyItem.addActionListener(e -> selectSqlUpdateWithKey(descriptor, key.selectionToken()));
                submenu.add(keyItem);
            }
        }

        submenu.addSeparator();
        boolean autoChecked = isUpdateActive && (TableKeyInfo.isAutoToken(activeToken) || !matchedExplicitKey);
        JCheckBoxMenuItem autoItem = new JCheckBoxMenuItem(
            MybatisXBundle.message("sqlConvert.extractor.updateKey.auto"),
            autoChecked
        );
        autoItem.setToolTipText(MybatisXBundle.message("sqlConvert.extractor.updateKey.autoTooltip"));
        autoItem.addActionListener(e -> selectSqlUpdateWithKey(descriptor, TableKeyInfo.TOKEN_AUTO));
        submenu.add(autoItem);
        return submenu;
    }

    private static boolean isStructuredKind(@NotNull ExtractorDescriptor.Kind kind) {
        return switch (kind) {
            case BUILTIN_JSON, BUILTIN_JSON_LINES, BUILTIN_MARKDOWN,
                 BUILTIN_HTML, BUILTIN_XML, BUILTIN_PRETTY, BUILTIN_ONE_ROW -> true;
            default -> false;
        };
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

    private @NotNull JMenuItem buildExtractorItem(@NotNull ExtractorDescriptor d) {
        JCheckBoxMenuItem item = new JCheckBoxMenuItem(d.displayName(), d.id().equals(activeExtractor.id()));
        if (!d.available()) {
            item.setEnabled(false);
            item.setToolTipText(d.unavailableReason());
        } else if (d.isScript() && DataExtractorRegistry.getEffectiveMode() == ExtractorConfigMode.MERGED) {
            String srcLabel = d.source() == ExtractorDescriptor.Source.MYBATISX ? "MybatisX" : "DataGrip";
            item.setToolTipText(srcLabel + " · " + (d.scriptPath() != null ? d.scriptPath().getFileName() : ""));
        }
        item.addActionListener(e -> setActiveExtractor(d));
        return item;
    }

    private static void addSectionHeader(@NotNull JPopupMenu menu, @NotNull String text) {
        JLabel label = new JLabel(text);
        label.setFont(JBUI.Fonts.smallFont());
        label.setForeground(JBColor.GRAY);
        label.setBorder(JBUI.Borders.empty(4, 12, 2, 12));
        menu.add(label);
    }
}
