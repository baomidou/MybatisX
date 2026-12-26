package com.baomidou.plugin.idea.mybatisx.generate.typemapping;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.ui.HelpTutorialButton;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.intellij.icons.AllIcons;
import com.intellij.ide.DataManager;
import com.intellij.ide.extensionResources.ExtensionsRootType;
import com.intellij.ide.scratch.ScratchFileService;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionPlaces;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.extensions.PluginId;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.options.ConfigurationException;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManager;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.ui.ColoredTableCellRenderer;
import com.intellij.ui.SimpleTextAttributes;
import com.intellij.ui.ToolbarDecorator;
import com.intellij.ui.table.JBTable;
import com.intellij.util.PlatformIcons;
import com.intellij.util.ui.JBUI;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.BorderFactory;
import javax.swing.DefaultCellEditor;
import javax.swing.DefaultComboBoxModel;
import javax.swing.DropMode;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.TransferHandler;
import javax.swing.border.TitledBorder;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableCellEditor;
import javax.swing.table.TableColumnModel;
import java.awt.BorderLayout;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.dnd.DragSource;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * 类型映射设置面板：表格编辑规则，映射文件用图标操作新建、复制和删除。
 */
@Slf4j
public class TypeMappingSettingsPanel {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final JPanel rootPanel = new JPanel(new BorderLayout(8, 8));
    private final JLabel mappingLabel = new JLabel();
    private final ComboBox<String> mappingCombo = new ComboBox<>();
    private final JButton newButton = createIconButton(AllIcons.General.Add);
    private final JButton copyButton = createIconButton(AllIcons.Actions.Copy);
    private final JButton deleteButton = createIconButton(AllIcons.General.Remove);
    private final JButton moreButton = createIconButton(AllIcons.Actions.MoreHorizontal);
    private final HelpTutorialButton overviewHelpButton =
        new HelpTutorialButton("tutorial.typeMapping.overview.title", "tutorial.typeMapping.overview.body");

    private final JPanel rulesPanel = new JPanel(new BorderLayout());
    private final TitledBorder rulesBorder = BorderFactory.createTitledBorder("");
    private final JBTable rulesTable = new JBTable();

    private final Map<String, MappingState> baselineStates = new LinkedHashMap<>();
    private final Map<String, MappingState> workingStates = new LinkedHashMap<>();
    private String currentFileName;
    private boolean updatingCombo;

    public TypeMappingSettingsPanel() {
        initUi();
    }

    public JComponent getRootPanel() {
        return rootPanel;
    }

    private void initUi() {
        rootPanel.setBorder(JBUI.Borders.empty(6));

        JPanel topPanel = new JPanel(new BorderLayout(8, 5));
        JPanel comboRow = new JPanel(new BorderLayout(5, 0));
        comboRow.add(mappingLabel, BorderLayout.WEST);
        mappingCombo.addActionListener(e -> onMappingChanged());
        comboRow.add(mappingCombo, BorderLayout.CENTER);

        JPanel buttonRow = new JPanel(new FlowLayout(FlowLayout.RIGHT, JBUI.scale(2), 0));
        newButton.addActionListener(e -> newMapping());
        copyButton.addActionListener(e -> copyMapping());
        deleteButton.addActionListener(e -> deleteMapping());
        moreButton.addActionListener(e -> showMoreActions());
        copyButton.setEnabled(false);
        deleteButton.setEnabled(false);
        buttonRow.add(newButton);
        buttonRow.add(copyButton);
        buttonRow.add(deleteButton);
        buttonRow.add(moreButton);
        buttonRow.add(overviewHelpButton);

        topPanel.add(comboRow, BorderLayout.CENTER);
        topPanel.add(buttonRow, BorderLayout.EAST);
        rootPanel.add(topPanel, BorderLayout.NORTH);

        rulesTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        rulesTable.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        rulesTable.setRowHeight(JBUI.scale(24));
        rulesTable.setDragEnabled(true);
        rulesTable.setDropMode(DropMode.INSERT_ROWS);
        rulesTable.setTransferHandler(new RuleTableRowTransferHandler());
        rulesTable.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) {
                    int row = rulesTable.rowAtPoint(e.getPoint());
                    int col = rulesTable.columnAtPoint(e.getPoint());
                    if (row >= 0 && col == 1) {
                        editSelectedRule();
                    }
                }
            }
        });
        rulesPanel.setBorder(rulesBorder);
        rulesPanel.add(
            ToolbarDecorator.createDecorator(rulesTable)
                .setAddAction(e -> addNewRule())
                .setEditAction(e -> editSelectedRule())
                .addExtraAction(new DumbAwareAction(
                    () -> MybatisXBundle.message("typeMapping.ruleAction.copy"),
                    PlatformIcons.COPY_ICON
                ) {
                    @Override
                    public void actionPerformed(@NotNull AnActionEvent e) {
                        copySelectedRule();
                    }

                    @Override
                    public void update(@NotNull AnActionEvent e) {
                        e.getPresentation().setEnabled(
                            currentWorkingState() != null && rulesTable.getSelectedRow() >= 0
                        );
                    }

                    @Override
                    public @NotNull ActionUpdateThread getActionUpdateThread() {
                        return ActionUpdateThread.EDT;
                    }
                })
                .setRemoveAction(e -> {
                    MappingState state = currentWorkingState();
                    if (state == null) return;
                    stopTableEditing();
                    int idx = rulesTable.getSelectedRow();
                    if (idx >= 0 && idx < state.ruleRows.size()) {
                        state.ruleRows.remove(idx);
                        refreshRulesTable(state);
                    }
                })
                .setMoveUpAction(e -> {
                    MappingState state = currentWorkingState();
                    if (state == null) return;
                    stopTableEditing();
                    int idx = rulesTable.getSelectedRow();
                    if (idx > 0 && idx < state.ruleRows.size()) {
                        Collections.swap(state.ruleRows, idx, idx - 1);
                        refreshRulesTable(state);
                        rulesTable.setRowSelectionInterval(idx - 1, idx - 1);
                    }
                })
                .setMoveDownAction(e -> {
                    MappingState state = currentWorkingState();
                    if (state == null) return;
                    stopTableEditing();
                    int idx = rulesTable.getSelectedRow();
                    if (idx >= 0 && idx < state.ruleRows.size() - 1) {
                        Collections.swap(state.ruleRows, idx, idx + 1);
                        refreshRulesTable(state);
                        rulesTable.setRowSelectionInterval(idx + 1, idx + 1);
                    }
                })
                .createPanel(),
            BorderLayout.CENTER
        );
        rootPanel.add(rulesPanel, BorderLayout.CENTER);
    }

    public void applyTexts() {
        mappingLabel.setText(MybatisXBundle.message("typeMapping.label.mapping"));
        newButton.setToolTipText(MybatisXBundle.message("typeMapping.button.new"));
        copyButton.setToolTipText(MybatisXBundle.message("typeMapping.button.copy"));
        moreButton.setToolTipText(MybatisXBundle.message("typeMapping.button.more"));
        updateMappingActionState();
        rulesBorder.setTitle(MybatisXBundle.message("typeMapping.label.rules"));
        overviewHelpButton.applyTexts();
        refreshTableHeaders();
        rulesTable.repaint();
        rulesPanel.repaint();
    }

    private void refreshTableHeaders() {
        if (!(rulesTable.getModel() instanceof RuleTableModel model)) {
            return;
        }
        TableColumnModel columnModel = rulesTable.getColumnModel();
        int count = Math.min(columnModel.getColumnCount(), model.getColumnCount());
        for (int i = 0; i < count; i++) {
            columnModel.getColumn(i).setHeaderValue(model.getColumnName(i));
        }
        if (rulesTable.getTableHeader() != null) {
            rulesTable.getTableHeader().repaint();
        }
    }

    public void reset() {
        stopTableEditing();
        baselineStates.clear();
        workingStates.clear();
        String preferred = currentFileName;
        reloadCombo(preferred);
        loadSelectedMapping();
    }

    public boolean isModified() {
        stopTableEditing();
        for (Map.Entry<String, MappingState> entry : workingStates.entrySet()) {
            MappingState base = baselineStates.get(entry.getKey());
            if (base == null || !entry.getValue().equalsState(base)) {
                return true;
            }
        }
        return false;
    }

    public void apply() throws ConfigurationException {
        stopTableEditing();
        for (Map.Entry<String, MappingState> entry : workingStates.entrySet()) {
            String fileName = entry.getKey();
            MappingState working = entry.getValue();
            MappingState base = baselineStates.get(fileName);
            if (base != null && working.equalsState(base)) {
                continue;
            }
            try {
                saveMapping(fileName, working);
                baselineStates.put(fileName, working.copy());
            } catch (Exception e) {
                log.error("保存类型映射失败: {}", fileName, e);
                throw new ConfigurationException(MybatisXBundle.message("typeMapping.dialog.saveError"));
            }
        }
    }

    private void reloadCombo(@Nullable String selectFileName) {
        updatingCombo = true;
        try {
            List<TypeMappingOption> options = TypeMappingCatalog.listOptions();
            DefaultComboBoxModel<String> model = new DefaultComboBoxModel<>();
            for (TypeMappingOption opt : options) {
                model.addElement(opt.getFileName());
            }
            mappingCombo.setModel(model);
            if (model.getSize() == 0) {
                currentFileName = null;
            } else if (selectFileName != null && model.getIndexOf(selectFileName) >= 0) {
                mappingCombo.setSelectedItem(selectFileName);
                currentFileName = selectFileName;
            } else {
                String first = model.getElementAt(0);
                mappingCombo.setSelectedItem(first);
                currentFileName = first;
            }
        } finally {
            updatingCombo = false;
        }
    }

    private void onMappingChanged() {
        if (updatingCombo) {
            return;
        }
        stopTableEditing();
        currentFileName = (String) mappingCombo.getSelectedItem();
        loadSelectedMapping();
    }

    private void loadSelectedMapping() {
        if (currentFileName == null) {
            rulesTable.setModel(new RuleTableModel(List.of()));
            updateMappingActionState();
            return;
        }
        MappingState state = ensureLoaded(currentFileName);
        if (state == null) {
            rulesTable.setModel(new RuleTableModel(List.of()));
            updateMappingActionState();
            return;
        }
        refreshRulesTable(state);
        updateMappingActionState();
    }

    private void updateMappingActionState() {
        boolean hasFile = currentFileName != null;
        boolean hasState = hasFile && workingStates.get(currentFileName) != null;
        boolean bundled = TypeMappingCatalog.isBundled(currentFileName);
        copyButton.setEnabled(hasState);
        deleteButton.setEnabled(hasFile && !bundled);
        if (bundled && currentFileName != null) {
            deleteButton.setToolTipText(MybatisXBundle.message("typeMapping.dialog.builtinProtected", currentFileName));
        } else {
            deleteButton.setToolTipText(MybatisXBundle.message("typeMapping.button.delete"));
        }
    }

    private @Nullable MappingState currentWorkingState() {
        if (currentFileName == null) {
            return null;
        }
        return ensureLoaded(currentFileName);
    }

    private @Nullable MappingState ensureLoaded(String fileName) {
        MappingState working = workingStates.get(fileName);
        if (working != null) {
            return working;
        }
        TypeMapping mapping = TypeMappingCatalog.load(fileName);
        if (mapping == null) {
            return null;
        }
        MappingState loaded = MappingState.from(mapping);
        baselineStates.put(fileName, loaded.copy());
        workingStates.put(fileName, loaded);
        return loaded;
    }

    private void refreshRulesTable(MappingState state) {
        rulesTable.setModel(new RuleTableModel(state.ruleRows));
        configureTableColumns();
    }

    private void configureTableColumns() {
        TableColumnModel cm = rulesTable.getColumnModel();
        if (cm.getColumnCount() < 4) {
            return;
        }
        var enabledCol = cm.getColumn(0);
        int width = JBUI.scale(48);
        enabledCol.setPreferredWidth(width);
        enabledCol.setMaxWidth(JBUI.scale(64));
        enabledCol.setMinWidth(JBUI.scale(36));
        cm.getColumn(1).setCellRenderer(new DbTypeCellRenderer());
        cm.getColumn(2).setCellEditor(new DefaultCellEditor(
            RuleEditDialog.createEditableCombo(RuleEditDialog.JAVA_TYPE_SUGGESTIONS, false)));
        cm.getColumn(3).setCellEditor(new DefaultCellEditor(
            RuleEditDialog.createEditableCombo(RuleEditDialog.JDBC_TYPE_SUGGESTIONS, true)));
    }

    private void addNewRule() {
        MappingState state = currentWorkingState();
        if (state == null) {
            return;
        }
        stopTableEditing();
        int selected = rulesTable.getSelectedRow();
        int insertAt = (selected >= 0 && selected < state.ruleRows.size()) ? selected + 1 : state.ruleRows.size();
        RuleEditDialog.RuleValues blank = new RuleEditDialog.RuleValues(
            "", null, null, null, null, null, null, null, "", null, "", true
        );
        RuleEditDialog.FlowContext flowContext = buildFlowContext(state, -1, insertAt, blank);
        RuleEditDialog dialog = new RuleEditDialog(rootPanel, true, null, flowContext);
        if (dialog.showAndGet()) {
            RuleRow created = RuleRow.fromValues(dialog.getValues());
            int newSelection = applyFlowOrderAndGetSelection(state, dialog.getOrderedFlowNodes(), created);
            refreshRulesTable(state);
            if (newSelection >= 0 && newSelection < state.ruleRows.size()) {
                rulesTable.setRowSelectionInterval(newSelection, newSelection);
            }
        }
    }

    private void editSelectedRule() {
        MappingState state = currentWorkingState();
        if (state == null) {
            return;
        }
        stopTableEditing();
        int idx = rulesTable.getSelectedRow();
        if (idx < 0 || idx >= state.ruleRows.size()) {
            return;
        }
        RuleRow current = state.ruleRows.get(idx);
        RuleEditDialog.RuleValues initial = current.toValues();
        RuleEditDialog.FlowContext flowContext = buildFlowContext(state, idx, -1, initial);
        RuleEditDialog dialog = new RuleEditDialog(rootPanel, false, initial, flowContext);
        if (dialog.showAndGet()) {
            RuleRow updated = RuleRow.fromValues(dialog.getValues());
            int newSelection = applyFlowOrderAndGetSelection(state, dialog.getOrderedFlowNodes(), updated);
            refreshRulesTable(state);
            if (newSelection >= 0 && newSelection < state.ruleRows.size()) {
                rulesTable.setRowSelectionInterval(newSelection, newSelection);
            }
        }
    }

    private void copySelectedRule() {
        MappingState state = currentWorkingState();
        if (state == null) {
            return;
        }
        stopTableEditing();
        int idx = rulesTable.getSelectedRow();
        if (idx < 0 || idx >= state.ruleRows.size()) {
            return;
        }
        RuleRow current = state.ruleRows.get(idx);
        RuleEditDialog.RuleValues initial = current.toValues();
        RuleEditDialog.FlowContext flowContext = buildFlowContext(state, -1, idx + 1, initial);
        RuleEditDialog dialog = new RuleEditDialog(rootPanel, "typeMapping.ruleDialog.copyTitle", initial, flowContext);
        if (dialog.showAndGet()) {
            RuleRow copied = RuleRow.fromValues(dialog.getValues());
            int newSelection = applyFlowOrderAndGetSelection(state, dialog.getOrderedFlowNodes(), copied);
            refreshRulesTable(state);
            if (newSelection >= 0 && newSelection < state.ruleRows.size()) {
                rulesTable.setRowSelectionInterval(newSelection, newSelection);
            }
        }
    }

    private static RuleEditDialog.FlowContext buildFlowContext(MappingState state,
                                                               int editingIndex,
                                                               int insertIndex,
                                                               RuleEditDialog.RuleValues currentValues) {
        List<RulePredicateFlowPanel.FlowNode> nodes = new ArrayList<>(state.ruleRows.size() + 1);
        for (int i = 0; i < state.ruleRows.size(); i++) {
            if (editingIndex < 0 && i == insertIndex) {
                nodes.add(new RulePredicateFlowPanel.FlowNode(-1, true, currentValues));
            }
            boolean isCurrent = i == editingIndex;
            nodes.add(new RulePredicateFlowPanel.FlowNode(
                i,
                isCurrent,
                isCurrent ? currentValues : state.ruleRows.get(i).toValues()
            ));
        }
        if (editingIndex < 0 && insertIndex >= state.ruleRows.size()) {
            nodes.add(new RulePredicateFlowPanel.FlowNode(-1, true, currentValues));
        }
        return new RuleEditDialog.FlowContext(state.aliasesMap, nodes);
    }

    private static int applyFlowOrderAndGetSelection(MappingState state,
                                                     List<RulePredicateFlowPanel.FlowNode> orderedNodes,
                                                     RuleRow currentRow) {
        List<RuleRow> reordered = new ArrayList<>(orderedNodes.size());
        int currentIdx = -1;
        for (RulePredicateFlowPanel.FlowNode node : orderedNodes) {
            if (node.current) {
                currentIdx = reordered.size();
                reordered.add(currentRow);
            } else if (node.sourceIndex >= 0 && node.sourceIndex < state.ruleRows.size()) {
                reordered.add(state.ruleRows.get(node.sourceIndex));
            }
        }
        state.ruleRows.clear();
        state.ruleRows.addAll(reordered);
        return currentIdx;
    }

    private void stopTableEditing() {
        if (rulesTable.isEditing()) {
            TableCellEditor editor = rulesTable.getCellEditor();
            if (editor != null) {
                editor.stopCellEditing();
            }
        }
    }

    private void newMapping() {
        openCreateDialog(false);
    }

    private void copyMapping() {
        if (currentFileName == null || workingStates.get(currentFileName) == null) {
            return;
        }
        openCreateDialog(true);
    }

    private void openCreateDialog(boolean copyMode) {
        stopTableEditing();
        List<TypeMappingOption> options = TypeMappingCatalog.listOptions();
        List<NewTypeMappingDialog.SourceChoice> sources = new ArrayList<>();
        if (!copyMode) {
            sources.add(new NewTypeMappingDialog.SourceChoice(
                null, MybatisXBundle.message("typeMapping.dialog.blank")));
        }
        for (TypeMappingOption option : options) {
            if (copyMode && !option.getFileName().equals(currentFileName)) {
                continue;
            }
            sources.add(new NewTypeMappingDialog.SourceChoice(option.getFileName(), sourceChoiceLabel(option)));
        }
        if (copyMode && sources.isEmpty() && currentFileName != null) {
            sources.add(new NewTypeMappingDialog.SourceChoice(currentFileName, currentFileName));
        }
        if (sources.isEmpty()) {
            return;
        }
        String initialName = copyMode ? suggestCopyName(currentFileName) : "";
        String selectedSource = currentFileName;
        NewTypeMappingDialog dialog = new NewTypeMappingDialog(
            rootPanel,
            copyMode,
            initialName,
            sources,
            selectedSource,
            this::mappingNameTaken
        );
        if (!dialog.showAndGet()) {
            return;
        }
        NewTypeMappingDialog.Result result = dialog.getResult();
        createMapping(result.name, result.sourceFileName);
    }

    private void createMapping(String rawName, @Nullable String sourceFileName) {
        String trimmed = rawName == null ? "" : rawName.trim();
        String displayName = mappingStem(trimmed);
        String fileName = toMappingFileName(trimmed);
        if (displayName.isBlank() || !isSafeName(trimmed) || mappingNameTaken(trimmed)) {
            return;
        }
        try {
            MappingState state;
            if (sourceFileName == null) {
                state = new MappingState(displayName, new ArrayList<>(), new LinkedHashMap<>());
            } else {
                MappingState source = workingStates.get(sourceFileName);
                if (source == null) {
                    source = ensureLoaded(sourceFileName);
                }
                if (source == null) {
                    Messages.showErrorDialog(
                        rootPanel,
                        MybatisXBundle.message("typeMapping.dialog.sourceMissing", sourceFileName),
                        MybatisXBundle.message("typeMapping.dialog.newTitle")
                    );
                    return;
                }
                MappingState copied = source.copy();
                state = new MappingState(displayName, copied.ruleRows, copied.aliasesMap);
            }
            saveMapping(fileName, state);
            baselineStates.put(fileName, state.copy());
            workingStates.put(fileName, state);
            reloadCombo(fileName);
            loadSelectedMapping();
        } catch (Exception ex) {
            log.warn("创建类型映射失败", ex);
            Messages.showErrorDialog(
                rootPanel,
                MybatisXBundle.message("typeMapping.dialog.saveError"),
                MybatisXBundle.message("typeMapping.dialog.saveErrorTitle")
            );
        }
    }

    private void showMoreActions() {
        DefaultActionGroup group = new DefaultActionGroup();
        group.add(new DumbAwareAction(MybatisXBundle.message("typeMapping.button.restoreDefault")) {
            @Override
            public void actionPerformed(@NotNull AnActionEvent e) {
                restoreDefaultMapping();
            }

            @Override
            public void update(@NotNull AnActionEvent e) {
                e.getPresentation().setEnabled(TypeMappingCatalog.isBundled(currentFileName));
            }

            @Override
            public @NotNull ActionUpdateThread getActionUpdateThread() {
                return ActionUpdateThread.EDT;
            }
        });
        group.add(new DumbAwareAction(MybatisXBundle.message("typeMapping.button.openInEditor")) {
            @Override
            public void actionPerformed(@NotNull AnActionEvent e) {
                openMappingFile();
            }

            @Override
            public void update(@NotNull AnActionEvent e) {
                e.getPresentation().setEnabled(currentFileName != null);
            }

            @Override
            public @NotNull ActionUpdateThread getActionUpdateThread() {
                return ActionUpdateThread.EDT;
            }
        });
        ActionManager.getInstance()
            .createActionPopupMenu(ActionPlaces.POPUP, group)
            .getComponent()
            .show(moreButton, 0, moreButton.getHeight());
    }

    private String suggestCopyName(@Nullable String fileName) {
        String stem = mappingStem(fileName == null ? "" : fileName);
        if (stem.isBlank()) {
            stem = "mapping";
        }
        String candidate = stem + "-copy";
        if (!mappingNameTaken(candidate)) {
            return candidate;
        }
        for (int i = 2; i < 100; i++) {
            candidate = stem + "-copy" + i;
            if (!mappingNameTaken(candidate)) {
                return candidate;
            }
        }
        return stem + "-copy";
    }

    private boolean mappingNameTaken(String rawName) {
        String fileName = toMappingFileName(rawName);
        for (int i = 0; i < mappingCombo.getItemCount(); i++) {
            Object existing = mappingCombo.getItemAt(i);
            if (existing != null && existing.toString().equalsIgnoreCase(fileName)) {
                return true;
            }
        }
        try {
            return new File(getMappingDir(), fileName).exists();
        } catch (Exception ex) {
            return false;
        }
    }

    private static String sourceChoiceLabel(TypeMappingOption option) {
        String display = option.getDisplayName();
        String fileName = option.getFileName();
        String stem = mappingStem(fileName);
        if (display == null || display.isBlank() || display.equals(fileName) || display.equals(stem)) {
            return display == null || display.isBlank() ? fileName : display;
        }
        return display + " (" + fileName + ")";
    }

    private static String toMappingFileName(String rawName) {
        String trimmed = rawName == null ? "" : rawName.trim();
        if (trimmed.toLowerCase(Locale.ROOT).endsWith(".json")) {
            return trimmed;
        }
        return trimmed + ".json";
    }

    private static String mappingStem(String name) {
        String trimmed = name == null ? "" : name.trim();
        if (trimmed.toLowerCase(Locale.ROOT).endsWith(".json")) {
            return trimmed.substring(0, trimmed.length() - 5).trim();
        }
        return trimmed;
    }

    private static JButton createIconButton(javax.swing.Icon icon) {
        JButton button = new JButton(icon);
        button.setFocusable(false);
        button.setBorderPainted(false);
        button.setContentAreaFilled(false);
        button.setMargin(JBUI.emptyInsets());
        int size = JBUI.scale(24);
        button.setPreferredSize(new Dimension(size, size));
        return button;
    }

    private void deleteMapping() {
        String selected = (String) mappingCombo.getSelectedItem();
        if (selected == null) {
            return;
        }
        if (TypeMappingCatalog.isBundled(selected)) {
            Messages.showErrorDialog(
                rootPanel,
                MybatisXBundle.message("typeMapping.dialog.builtinProtected", selected),
                MybatisXBundle.message("typeMapping.dialog.deleteTitle")
            );
            return;
        }
        int rc = Messages.showYesNoDialog(
            rootPanel,
            MybatisXBundle.message("typeMapping.dialog.confirmDelete", selected),
            MybatisXBundle.message("typeMapping.dialog.deleteTitle"),
            Messages.getQuestionIcon()
        );
        if (rc != Messages.YES) {
            return;
        }
        try {
            File file = new File(getMappingDir(), selected);
            Files.deleteIfExists(file.toPath());
            baselineStates.remove(selected);
            workingStates.remove(selected);
            reloadCombo(null);
            loadSelectedMapping();
        } catch (Exception ex) {
            log.warn("删除类型映射失败: {}", selected, ex);
        }
    }

    private void restoreDefaultMapping() {
        String selected = currentFileName;
        if (!TypeMappingCatalog.isBundled(selected)) {
            return;
        }
        int rc = Messages.showYesNoDialog(
            rootPanel,
            MybatisXBundle.message("typeMapping.dialog.confirmRestore", selected),
            MybatisXBundle.message("typeMapping.dialog.restoreTitle"),
            Messages.getQuestionIcon()
        );
        if (rc != Messages.YES) {
            return;
        }
        try {
            stopTableEditing();
            TypeMapping restored = TypeMappingCatalog.restoreBundled(selected).orElse(null);
            if (restored == null) {
                Messages.showErrorDialog(
                    rootPanel,
                    MybatisXBundle.message("typeMapping.dialog.restoreError", selected),
                    MybatisXBundle.message("typeMapping.dialog.restoreTitle")
                );
                return;
            }
            MappingState state = MappingState.from(restored);
            baselineStates.put(selected, state.copy());
            workingStates.put(selected, state);
            refreshRulesTable(state);
        } catch (Exception ex) {
            log.warn("恢复默认类型映射失败: {}", selected, ex);
            Messages.showErrorDialog(
                rootPanel,
                MybatisXBundle.message("typeMapping.dialog.restoreError", selected),
                MybatisXBundle.message("typeMapping.dialog.restoreTitle")
            );
        }
    }

    private void saveMapping(String fileName, MappingState state) throws Exception {
        JsonObject obj = new JsonObject();
        obj.addProperty("name", state.displayName != null && !state.displayName.isBlank()
            ? state.displayName
            : fileName.replace(".json", ""));

        JsonArray rulesArr = new JsonArray();
        for (RuleRow row : state.ruleRows) {
            JsonObject rule = new JsonObject();
            rule.addProperty("type", row.type == null ? "" : row.type);
            if (Boolean.TRUE.equals(row.unsigned)) {
                rule.addProperty("unsigned", true);
            }
            JsonObject when = row.toWhenJson();
            if (when != null && when.size() > 0) {
                rule.add("when", when);
            }
            if (!row.enabled) {
                rule.addProperty("enabled", false);
            }
            rule.add("java", row.toJavaJson());
            if (row.jdbcType != null && !row.jdbcType.isEmpty()) {
                rule.addProperty("jdbcType", row.jdbcType);
            }
            rulesArr.add(rule);
        }
        obj.add("rules", rulesArr);

        JsonObject aliases = new JsonObject();
        for (Map.Entry<String, String> e : state.aliasesMap.entrySet()) {
            aliases.addProperty(e.getKey(), e.getValue());
        }
        obj.add("aliases", aliases);

        File file = new File(getMappingDir(), fileName);
        Files.writeString(file.toPath(), GSON.toJson(obj));
    }

    private void openMappingFile() {
        if (currentFileName == null || !isSafeName(currentFileName)) {
            return;
        }
        Project project = resolveActiveProject();
        if (project == null) {
            return;
        }
        try {
            File file = new File(getMappingDir(), currentFileName);
            if (!file.isFile()) {
                TypeMappingCatalog.listOptions();
            }
            VirtualFile vf = LocalFileSystem.getInstance().refreshAndFindFileByIoFile(file);
            if (vf != null) {
                FileEditorManager.getInstance(project).openFile(vf, true);
            }
        } catch (Exception ex) {
            log.warn("在编辑器中打开类型映射文件失败: {}", currentFileName, ex);
        }
    }

    private @Nullable Project resolveActiveProject() {
        Project project = CommonDataKeys.PROJECT.getData(DataManager.getInstance().getDataContext(rootPanel));
        if (project != null && !project.isDisposed()) {
            return project;
        }
        for (Project open : ProjectManager.getInstance().getOpenProjects()) {
            if (!open.isDisposed()) {
                return open;
            }
        }
        return null;
    }

    private static boolean isSafeName(String name) {
        return !name.contains("..") && !name.contains("/") && !name.contains("\\");
    }

    private static File getMappingDir() throws Exception {
        PluginId id = Objects.requireNonNull(PluginId.findId("com.baomidou.plugin.idea.mybatisx"));
        ScratchFileService sfs = ScratchFileService.getInstance();
        ExtensionsRootType root = ExtensionsRootType.getInstance();
        String rootPath = sfs.getRootPath(root);
        String dirPath = rootPath + "/" + id.getIdString() + "/type-mapping";
        File dir = new File(dirPath);
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir;
    }

    private static class MappingState {
        final String displayName;
        final List<RuleRow> ruleRows;
        final Map<String, String> aliasesMap;

        MappingState(String displayName,
                     List<RuleRow> ruleRows,
                     Map<String, String> aliasesMap) {
            this.displayName = displayName;
            this.ruleRows = ruleRows;
            this.aliasesMap = aliasesMap;
        }

        static MappingState from(TypeMapping mapping) {
            List<RuleRow> rows = new ArrayList<>();
            if (mapping.rules != null) {
                for (TypeMapping.Rule r : mapping.rules) {
                    rows.add(RuleRow.fromRule(r));
                }
            }
            Map<String, String> aliases = mapping.aliases != null
                ? new LinkedHashMap<>(mapping.aliases)
                : new LinkedHashMap<>();
            return new MappingState(mapping.name, rows, aliases);
        }

        MappingState copy() {
            List<RuleRow> rowCopies = new ArrayList<>(ruleRows.size());
            for (RuleRow r : ruleRows) {
                rowCopies.add(r.copy());
            }
            return new MappingState(
                displayName,
                rowCopies,
                new LinkedHashMap<>(aliasesMap)
            );
        }

        boolean equalsState(MappingState other) {
            if (other == null) return false;
            if (ruleRows.size() != other.ruleRows.size()) return false;
            for (int i = 0; i < ruleRows.size(); i++) {
                if (!ruleRows.get(i).equalsRow(other.ruleRows.get(i))) {
                    return false;
                }
            }
            return true;
        }
    }

    private static class RuleRow {
        String type;
        Boolean unsigned;
        Integer lengthMin;
        Integer lengthMax;
        Integer scaleMin;
        Integer scaleMax;
        Integer precisionMin;
        Integer precisionMax;
        String java;
        String javaLegacy;
        String jdbcType;
        boolean enabled;

        RuleRow(String type,
                Boolean unsigned,
                Integer lengthMin,
                Integer lengthMax,
                Integer scaleMin,
                Integer scaleMax,
                Integer precisionMin,
                Integer precisionMax,
                String java,
                String javaLegacy,
                String jdbcType,
                boolean enabled) {
            this.type = type;
            this.unsigned = unsigned;
            this.lengthMin = lengthMin;
            this.lengthMax = lengthMax;
            this.scaleMin = scaleMin;
            this.scaleMax = scaleMax;
            this.precisionMin = precisionMin;
            this.precisionMax = precisionMax;
            this.java = java;
            this.javaLegacy = javaLegacy;
            this.jdbcType = jdbcType;
            this.enabled = enabled;
        }

        static RuleRow fromRule(TypeMapping.Rule r) {
            String javaPrimary = "";
            String legacy = null;
            if (r.javaType != null && !r.javaType.isJsonNull()) {
                if (r.javaType.isJsonPrimitive()) {
                    javaPrimary = r.javaType.getAsString();
                } else if (r.javaType.isJsonObject()) {
                    JsonObject obj = r.javaType.getAsJsonObject();
                    if (obj.has("jsr310") && obj.get("jsr310").isJsonPrimitive()) {
                        javaPrimary = obj.get("jsr310").getAsString();
                    }
                    if (obj.has("legacy") && obj.get("legacy").isJsonPrimitive()) {
                        legacy = obj.get("legacy").getAsString();
                    }
                }
            }
            TypeMapping.When w = r.when;
            Integer lMin = w == null ? null : (w.lengthMin != null ? w.lengthMin : w.length);
            Integer lMax = w == null ? null : (w.lengthMax != null ? w.lengthMax : (w.length != null ? w.length : (w.lengthLt != null ? w.lengthLt - 1 : null)));
            Integer sMin = w == null ? null : (w.scaleMin != null ? w.scaleMin : w.scale);
            Integer sMax = w == null ? null : (w.scaleMax != null ? w.scaleMax : (w.scale != null ? w.scale : (w.scaleLt != null ? w.scaleLt - 1 : null)));
            Integer pMin = w == null ? null : w.precisionMin;
            Integer pMax = w == null ? null : (w.precisionMax != null ? w.precisionMax : (w.precisionLt != null ? w.precisionLt - 1 : null));
            return new RuleRow(
                r.type,
                r.unsigned,
                lMin,
                lMax,
                sMin,
                sMax,
                pMin,
                pMax,
                javaPrimary,
                legacy,
                r.jdbcType,
                r.enabled == null || r.enabled
            );
        }

        static RuleRow fromValues(RuleEditDialog.RuleValues v) {
            return new RuleRow(
                v.type(), v.unsigned(),
                v.lengthMin(), v.lengthMax(),
                v.scaleMin(), v.scaleMax(),
                v.precisionMin(), v.precisionMax(),
                v.java(), v.javaLegacy(), v.jdbcType(), v.enabled()
            );
        }

        RuleEditDialog.RuleValues toValues() {
            return new RuleEditDialog.RuleValues(
                type, unsigned,
                lengthMin, lengthMax,
                scaleMin, scaleMax,
                precisionMin, precisionMax,
                java, javaLegacy, jdbcType, enabled
            );
        }

        RuleRow copy() {
            return new RuleRow(
                type, unsigned,
                lengthMin, lengthMax,
                scaleMin, scaleMax,
                precisionMin, precisionMax,
                java, javaLegacy, jdbcType, enabled
            );
        }

        @Nullable JsonObject toWhenJson() {
            JsonObject when = new JsonObject();
            if (lengthMin != null) when.addProperty("lengthMin", lengthMin);
            if (lengthMax != null) when.addProperty("lengthMax", lengthMax);
            if (scaleMin != null) when.addProperty("scaleMin", scaleMin);
            if (scaleMax != null) when.addProperty("scaleMax", scaleMax);
            if (precisionMin != null) when.addProperty("precisionMin", precisionMin);
            if (precisionMax != null) when.addProperty("precisionMax", precisionMax);
            return when.size() > 0 ? when : null;
        }

        JsonElement toJavaJson() {
            String primary = java == null ? "" : java.trim();
            if (javaLegacy != null && !javaLegacy.isBlank() && !javaLegacy.trim().equals(primary)) {
                JsonObject obj = new JsonObject();
                obj.addProperty("jsr310", primary);
                obj.addProperty("legacy", javaLegacy.trim());
                return obj;
            }
            return new JsonPrimitive(primary);
        }

        String buildConditionSummary() {
            return formatConditions(unsigned, lengthMin, lengthMax, scaleMin, scaleMax, precisionMin, precisionMax);
        }

        private static String formatConditions(@Nullable Boolean unsigned,
                                               @Nullable Integer lengthMin,
                                               @Nullable Integer lengthMax,
                                               @Nullable Integer scaleMin,
                                               @Nullable Integer scaleMax,
                                               @Nullable Integer precisionMin,
                                               @Nullable Integer precisionMax) {
            List<String> parts = new ArrayList<>();
            if (Boolean.TRUE.equals(unsigned)) {
                parts.add(MybatisXBundle.message("typeMapping.condition.unsigned"));
            }
            appendRangeSummary(parts, "typeMapping.condition.lengthRange", lengthMin, lengthMax);
            appendRangeSummary(parts, "typeMapping.condition.scaleRange", scaleMin, scaleMax);
            appendRangeSummary(parts, "typeMapping.condition.precisionRange", precisionMin, precisionMax);
            return String.join(", ", parts);
        }

        private static void appendRangeSummary(List<String> parts,
                                               String messageKey,
                                               @Nullable Integer min,
                                               @Nullable Integer max) {
            if (min == null && max == null) {
                return;
            }
            String left = min != null ? "[" + min : "(-∞";
            String right = max != null ? max + "]" : "+∞)";
            parts.add(MybatisXBundle.message(messageKey, left + ", " + right));
        }

        String getJavaDisplay() {
            String primary = nullToEmpty(java);
            if (javaLegacy != null && !javaLegacy.isBlank() && !javaLegacy.equals(primary)) {
                return primary + " / " + javaLegacy;
            }
            return primary;
        }

        boolean equalsRow(RuleRow other) {
            return Objects.equals(nullToEmpty(type), nullToEmpty(other.type))
                && Boolean.TRUE.equals(unsigned) == Boolean.TRUE.equals(other.unsigned)
                && Objects.equals(lengthMin, other.lengthMin)
                && Objects.equals(lengthMax, other.lengthMax)
                && Objects.equals(scaleMin, other.scaleMin)
                && Objects.equals(scaleMax, other.scaleMax)
                && Objects.equals(precisionMin, other.precisionMin)
                && Objects.equals(precisionMax, other.precisionMax)
                && Objects.equals(nullToEmpty(java), nullToEmpty(other.java))
                && Objects.equals(nullToEmpty(javaLegacy), nullToEmpty(other.javaLegacy))
                && Objects.equals(nullToEmpty(jdbcType), nullToEmpty(other.jdbcType))
                && enabled == other.enabled;
        }

        private static String nullToEmpty(String s) {
            return s == null ? "" : s;
        }
    }

    private static class DbTypeCellRenderer extends ColoredTableCellRenderer {
        @Override
        protected void customizeCellRenderer(@NotNull JTable table,
                                             @Nullable Object value,
                                             boolean selected,
                                             boolean hasFocus,
                                             int row,
                                             int column) {
            if (table.getModel() instanceof RuleTableModel model && row >= 0 && row < model.getRowCount()) {
                RuleRow r = model.getRow(row);
                SimpleTextAttributes typeAttrs = r.enabled
                    ? SimpleTextAttributes.REGULAR_ATTRIBUTES
                    : SimpleTextAttributes.GRAYED_ATTRIBUTES;
                append(r.type == null ? "" : r.type, typeAttrs);
                String summary = r.buildConditionSummary();
                if (!summary.isEmpty()) {
                    append("  (" + summary + ")", SimpleTextAttributes.GRAYED_ATTRIBUTES);
                }
            } else if (value != null) {
                append(value.toString(), SimpleTextAttributes.REGULAR_ATTRIBUTES);
            }
        }
    }

    private static class RuleTableModel extends AbstractTableModel {
        private static final String[] HEADER_KEYS = {
            "typeMapping.column.enabled",
            "typeMapping.column.type",
            "typeMapping.column.javaType",
            "typeMapping.column.jdbcType"
        };
        private final List<RuleRow> rows;

        RuleTableModel(List<RuleRow> rows) {
            this.rows = rows;
        }

        RuleRow getRow(int rowIndex) {
            return rows.get(rowIndex);
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return HEADER_KEYS.length;
        }

        @Override
        public String getColumnName(int col) {
            return MybatisXBundle.message(HEADER_KEYS[col]);
        }

        @Override
        public boolean isCellEditable(int row, int col) {
            return col == 0 || col == 2 || col == 3;
        }

        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            RuleRow r = rows.get(rowIndex);
            return switch (columnIndex) {
                case 0 -> r.enabled;
                case 1 -> r.type == null ? "" : r.type;
                case 2 -> r.getJavaDisplay();
                case 3 -> r.jdbcType == null ? "" : r.jdbcType;
                default -> "";
            };
        }

        @Override
        public void setValueAt(Object value, int rowIndex, int columnIndex) {
            RuleRow r = rows.get(rowIndex);
            switch (columnIndex) {
                case 0 -> r.enabled = Boolean.TRUE.equals(value);
                case 2 -> {
                    String v = value == null ? "" : value.toString().trim();
                    int slash = v.indexOf('/');
                    if (slash > 0) {
                        r.java = v.substring(0, slash).trim();
                        String leg = v.substring(slash + 1).trim();
                        r.javaLegacy = leg.isEmpty() ? null : leg;
                    } else {
                        r.java = v;
                        r.javaLegacy = null;
                    }
                }
                case 3 -> r.jdbcType = value == null ? "" : value.toString().trim();
            }
            fireTableCellUpdated(rowIndex, columnIndex);
        }

        @Override
        public Class<?> getColumnClass(int columnIndex) {
            return columnIndex == 0 ? Boolean.class : String.class;
        }
    }

    static String formatRuleConditions(RuleEditDialog.RuleValues v) {
        return RuleRow.formatConditions(
            v.unsigned(), v.lengthMin(), v.lengthMax(),
            v.scaleMin(), v.scaleMax(), v.precisionMin(), v.precisionMax()
        );
    }

    private final class RuleTableRowTransferHandler extends TransferHandler {
        private final DataFlavor localRowFlavor = new DataFlavor(Integer.class, "RuleRowIndex");

        @Override
        protected Transferable createTransferable(JComponent c) {
            stopTableEditing();
            int row = rulesTable.getSelectedRow();
            return new Transferable() {
                @Override
                public DataFlavor[] getTransferDataFlavors() {
                    return new DataFlavor[]{localRowFlavor};
                }

                @Override
                public boolean isDataFlavorSupported(DataFlavor flavor) {
                    return localRowFlavor.equals(flavor);
                }

                @Override
                public Object getTransferData(DataFlavor flavor) {
                    return row;
                }
            };
        }

        @Override
        public boolean canImport(TransferSupport info) {
            boolean can = info.isDrop()
                && info.isDataFlavorSupported(localRowFlavor)
                && info.getComponent() == rulesTable;
            rulesTable.setCursor(can ? DragSource.DefaultMoveDrop : DragSource.DefaultMoveNoDrop);
            return can;
        }

        @Override
        public int getSourceActions(JComponent c) {
            return MOVE;
        }

        @Override
        public boolean importData(TransferSupport info) {
            if (!canImport(info)) {
                return false;
            }
            MappingState state = currentWorkingState();
            if (state == null) {
                return false;
            }
            JTable.DropLocation dl = (JTable.DropLocation) info.getDropLocation();
            int targetIdx = dl.getRow();
            try {
                int sourceIdx = (Integer) info.getTransferable().getTransferData(localRowFlavor);
                if (sourceIdx < 0 || sourceIdx >= state.ruleRows.size()) {
                    return false;
                }
                if (targetIdx > sourceIdx) {
                    targetIdx--;
                }
                targetIdx = Math.max(0, Math.min(targetIdx, state.ruleRows.size() - 1));
                if (sourceIdx != targetIdx) {
                    RuleRow moved = state.ruleRows.remove(sourceIdx);
                    state.ruleRows.add(targetIdx, moved);
                    refreshRulesTable(state);
                    rulesTable.setRowSelectionInterval(targetIdx, targetIdx);
                }
                return true;
            } catch (Exception ex) {
                return false;
            }
        }

        @Override
        protected void exportDone(JComponent c, Transferable data, int action) {
            rulesTable.setCursor(Cursor.getDefaultCursor());
        }
    }
}
