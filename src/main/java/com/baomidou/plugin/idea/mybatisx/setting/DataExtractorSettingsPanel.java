package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.BuiltInResultFormatters;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.CsvFormatSpec;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.DataExtractorRegistry;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.DataGripExtractorPaths;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.ExtractorConfigMode;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.ExtractorDescriptor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.GroovyRuntimeLocator;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.ResultColumnMeta;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.ResultSelectionData;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.TableKeyInfo;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.ui.CsvFormatConfigDialog;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.fileChooser.FileChooser;
import com.intellij.openapi.fileChooser.FileChooserDescriptor;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.ui.JBColor;
import com.intellij.ui.TitledSeparator;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBList;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextArea;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.ListSelectionModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.io.IOException;
import java.sql.Types;
import java.util.List;

/**
 * Settings UI panel for query result copy extractors: config mode (Shared DataGrip /
 * MybatisX Standalone / Merged), local Groovy runtime detection & test, JS engine status,
 * script directory paths, and CSV format editor entry.
 */
public class DataExtractorSettingsPanel {

    private static final Color SUCCESS_FG = new JBColor(new Color(0x1A7F37), new Color(0x3FB950));
    private static final Color ERROR_FG = new JBColor(new Color(0xCF222E), new Color(0xF85149));

    private final boolean databasePluginAvailable = DataGripExtractorPaths.isDatabasePluginAvailable();

    private final JPanel rootPanel;
    private final TitledSeparator modeSeparator = new TitledSeparator();
    private final JBLabel modeLabel = new JBLabel();
    private final ComboBox<ExtractorConfigMode> modeCombo = new ComboBox<>(ExtractorConfigMode.values());
    private final JBLabel modeHintLabel = new JBLabel();

    private final TitledSeparator runtimeSeparator = new TitledSeparator();
    private final JBLabel groovyPathLabel = new JBLabel();
    private final JBTextField groovyPathField = new JBTextField();
    private final JButton browseGroovyButton = new JButton();
    private final JButton detectGroovyButton = new JButton();
    private final JButton testGroovyButton = new JButton();
    private final JBLabel groovyStatusLabel = new JBLabel();

    private final JBLabel jsTitleLabel = new JBLabel();
    private final JBLabel jsStatusLabel = new JBLabel();

    private final TitledSeparator dirSeparator = new TitledSeparator();
    private final JBLabel scriptDirLabel = new JBLabel();
    private final JBTextField scriptDirField = new JBTextField();
    private final JButton browseScriptDirButton = new JButton();
    private final JButton openMybatisDirButton = new JButton();
    private final JButton openDataGripDirButton = new JButton();
    private final JBLabel dirHintLabel = new JBLabel();

    private final TitledSeparator builtInSeparator = new TitledSeparator();
    private final DefaultListModel<ExtractorDescriptor> builtInListModel = new DefaultListModel<>();
    private final JBList<ExtractorDescriptor> builtInList = new JBList<>(builtInListModel);
    private final JBLabel builtInDescLabel = new JBLabel();
    private final JBTextArea builtInPreviewArea = new JBTextArea();

    private final TitledSeparator csvSeparator = new TitledSeparator();
    private final JButton configureCsvButton = new JButton();
    private final JBLabel csvHintLabel = new JBLabel();

    private @Nullable List<CsvFormatSpec> pendingCsvFormats;

    public DataExtractorSettingsPanel() {
        modeCombo.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                          boolean isSelected, boolean cellHasFocus) {
                super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (value instanceof ExtractorConfigMode mode) {
                    setText(MybatisXBundle.message(mode.getBundleKey()));
                }
                return this;
            }
        });
        modeCombo.addActionListener(e -> updateModeHintAndButtons());

        modeHintLabel.setFont(JBUI.Fonts.smallFont());
        modeHintLabel.setForeground(UIUtil.getContextHelpForeground());
        groovyStatusLabel.setFont(JBUI.Fonts.smallFont());
        jsStatusLabel.setFont(JBUI.Fonts.smallFont());
        dirHintLabel.setFont(JBUI.Fonts.smallFont());
        dirHintLabel.setForeground(UIUtil.getContextHelpForeground());
        csvHintLabel.setFont(JBUI.Fonts.smallFont());
        csvHintLabel.setForeground(UIUtil.getContextHelpForeground());

        JPanel groovyRow = new JPanel(new BorderLayout(JBUI.scale(6), 0));
        groovyRow.add(groovyPathField, BorderLayout.CENTER);
        JPanel groovyBtns = new JPanel(new FlowLayout(FlowLayout.RIGHT, JBUI.scale(4), 0));
        groovyBtns.add(browseGroovyButton);
        groovyBtns.add(detectGroovyButton);
        groovyBtns.add(testGroovyButton);
        groovyRow.add(groovyBtns, BorderLayout.EAST);

        JPanel scriptDirRow = new JPanel(new BorderLayout(JBUI.scale(6), 0));
        scriptDirRow.add(scriptDirField, BorderLayout.CENTER);
        JPanel dirBtns = new JPanel(new FlowLayout(FlowLayout.RIGHT, JBUI.scale(4), 0));
        dirBtns.add(browseScriptDirButton);
        dirBtns.add(openMybatisDirButton);
        dirBtns.add(openDataGripDirButton);
        scriptDirRow.add(dirBtns, BorderLayout.EAST);

        JPanel builtInPanel = new JPanel(new BorderLayout(JBUI.scale(10), 0));
        builtInPanel.setPreferredSize(new Dimension(0, JBUI.scale(185)));
        builtInList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        builtInList.setCellRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                          boolean isSelected, boolean cellHasFocus) {
                super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (value instanceof ExtractorDescriptor d) {
                    setText(d.displayName());
                }
                return this;
            }
        });
        builtInList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                updateBuiltInPreview();
            }
        });
        JBScrollPane builtInListScroll = new JBScrollPane(builtInList);
        builtInListScroll.setPreferredSize(new Dimension(JBUI.scale(190), JBUI.scale(185)));
        builtInListScroll.setBorder(JBUI.Borders.customLine(JBColor.border()));
        builtInPanel.add(builtInListScroll, BorderLayout.WEST);

        builtInDescLabel.setFont(JBUI.Fonts.smallFont());
        builtInDescLabel.setForeground(UIUtil.getContextHelpForeground());
        builtInPreviewArea.setEditable(false);
        builtInPreviewArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, UIUtil.getLabelFont().getSize()));
        JBScrollPane builtInPreviewScroll = new JBScrollPane(builtInPreviewArea);
        builtInPreviewScroll.setBorder(JBUI.Borders.customLine(JBColor.border()));

        JPanel builtInRight = new JPanel(new BorderLayout(0, JBUI.scale(4)));
        builtInRight.add(builtInDescLabel, BorderLayout.NORTH);
        builtInRight.add(builtInPreviewScroll, BorderLayout.CENTER);
        builtInPanel.add(builtInRight, BorderLayout.CENTER);

        JPanel csvRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        csvRow.add(configureCsvButton);

        rootPanel = FormBuilder.createFormBuilder()
            .addComponent(modeSeparator)
            .addLabeledComponent(modeLabel, modeCombo)
            .addComponent(modeHintLabel)
            .addVerticalGap(10)
            .addComponent(runtimeSeparator)
            .addLabeledComponent(groovyPathLabel, groovyRow)
            .addComponent(groovyStatusLabel)
            .addLabeledComponent(jsTitleLabel, jsStatusLabel)
            .addVerticalGap(10)
            .addComponent(dirSeparator)
            .addLabeledComponent(scriptDirLabel, scriptDirRow)
            .addComponent(dirHintLabel)
            .addVerticalGap(10)
            .addComponent(builtInSeparator)
            .addComponent(builtInPanel)
            .addVerticalGap(10)
            .addComponent(csvSeparator)
            .addComponent(csvRow)
            .addComponent(csvHintLabel)
            .addComponentFillVertically(new JPanel(), 0)
            .getPanel();
        rootPanel.setBorder(JBUI.Borders.empty(6, 10));

        wireActions();
        applyTexts();
    }

    private void wireActions() {
        browseGroovyButton.addActionListener(e -> {
            FileChooserDescriptor desc = new FileChooserDescriptor(true, true, true, true, false, false);
            desc.setTitle(MybatisXBundle.message("settings.dataExtractor.groovy.chooseTitle"));
            VirtualFile picked = FileChooser.chooseFile(desc, null, null);
            if (picked != null) {
                groovyPathField.setText(picked.getPath());
                refreshRuntimeStatusAsync(groovyPathField.getText());
            }
        });

        detectGroovyButton.addActionListener(e -> {
            groovyPathField.setText("");
            refreshRuntimeStatusAsync(null);
        });

        testGroovyButton.addActionListener(e -> runGroovyTestAsync());

        browseScriptDirButton.addActionListener(e -> {
            FileChooserDescriptor desc = new FileChooserDescriptor(false, true, false, false, false, false);
            desc.setTitle(MybatisXBundle.message("settings.dataExtractor.scriptDir.chooseTitle"));
            VirtualFile picked = FileChooser.chooseFile(desc, null, null);
            if (picked != null) {
                scriptDirField.setText(picked.getPath());
            }
        });

        openMybatisDirButton.addActionListener(e ->
            DataExtractorRegistry.openScriptDirectory(DataGripExtractorPaths.getMybatisXScriptDir(scriptDirField.getText()))
        );

        openDataGripDirButton.addActionListener(e ->
            DataExtractorRegistry.openScriptDirectory(DataGripExtractorPaths.getDataGripScriptDir())
        );

        configureCsvButton.addActionListener(e -> openCsvEditor());
    }

    private void openCsvEditor() {
        List<CsvFormatSpec> initial = pendingCsvFormats != null
            ? pendingCsvFormats
            : DataExtractorRegistry.listCsvFormats();
        CsvFormatConfigDialog dialog = new CsvFormatConfigDialog(null, initial, CsvFormatSpec.ID_CSV);
        if (!dialog.showAndGet()) {
            return;
        }
        ExtractorConfigMode selectedMode = getSelectedMode();
        if (selectedMode == ExtractorConfigMode.SHARED_DATAGRIP) {
            try {
                DataGripExtractorPaths.writeDataGripCsvFormats(
                    DataGripExtractorPaths.getDataGripCsvFormatsXml(),
                    dialog.getFormats()
                );
            } catch (IOException ex) {
                Messages.showErrorDialog(
                    MybatisXBundle.message("sqlConvert.csvDialog.saveFailed", ex.getMessage()),
                    MybatisXBundle.message("sqlConvert.csvDialog.title")
                );
            }
        } else {
            pendingCsvFormats = dialog.getFormats();
        }
    }

    public @NotNull JPanel getRootPanel() {
        return rootPanel;
    }

    public void applyTexts() {
        modeSeparator.setText(MybatisXBundle.message("settings.dataExtractor.section.mode"));
        modeLabel.setText(MybatisXBundle.message("settings.dataExtractor.mode.label"));
        runtimeSeparator.setText(MybatisXBundle.message("settings.dataExtractor.section.runtime"));
        groovyPathLabel.setText(MybatisXBundle.message("settings.dataExtractor.groovy.pathLabel"));
        groovyPathField.getEmptyText().setText(MybatisXBundle.message("settings.dataExtractor.groovy.pathPlaceholder"));
        browseGroovyButton.setText(MybatisXBundle.message("settings.dataExtractor.button.browse"));
        detectGroovyButton.setText(MybatisXBundle.message("settings.dataExtractor.button.autoDetect"));
        testGroovyButton.setText(MybatisXBundle.message("settings.dataExtractor.button.test"));
        jsTitleLabel.setText(MybatisXBundle.message("settings.dataExtractor.js.label"));

        dirSeparator.setText(MybatisXBundle.message("settings.dataExtractor.section.directories"));
        scriptDirLabel.setText(MybatisXBundle.message("settings.dataExtractor.scriptDir.label"));
        scriptDirField.getEmptyText().setText(DataGripExtractorPaths.getDefaultMybatisXScriptDir().toString());
        browseScriptDirButton.setText(MybatisXBundle.message("settings.dataExtractor.button.browse"));
        openMybatisDirButton.setText(MybatisXBundle.message("settings.dataExtractor.button.openMybatisDir"));
        openDataGripDirButton.setText(MybatisXBundle.message("settings.dataExtractor.button.openDataGripDir"));
        dirHintLabel.setText(MybatisXBundle.message("settings.dataExtractor.scriptDir.hint"));

        builtInSeparator.setText(MybatisXBundle.message("settings.dataExtractor.section.builtin"));
        reloadBuiltInList();

        csvSeparator.setText(MybatisXBundle.message("settings.dataExtractor.section.csv"));
        configureCsvButton.setText(MybatisXBundle.message("sqlConvert.extractor.configureCsv"));
        csvHintLabel.setText(MybatisXBundle.message("settings.dataExtractor.csv.hint"));

        modeCombo.repaint();
        updateModeHintAndButtons();
        refreshRuntimeStatusAsync(blankToNull(groovyPathField.getText()));
    }

    public void loadFrom(@Nullable DataExtractorSettingsState state) {
        ExtractorConfigMode mode = state != null
            ? state.resolveConfigMode(databasePluginAvailable)
            : (databasePluginAvailable ? ExtractorConfigMode.SHARED_DATAGRIP : ExtractorConfigMode.MYBATISX_STANDALONE);
        modeCombo.setSelectedItem(mode);
        groovyPathField.setText(state != null && state.getGroovyRuntimePath() != null ? state.getGroovyRuntimePath() : "");
        scriptDirField.setText(state != null && state.getCustomScriptDir() != null ? state.getCustomScriptDir() : "");
        pendingCsvFormats = state != null && state.getCsvFormats() != null ? state.getCsvFormats() : null;
        updateModeHintAndButtons();
        refreshRuntimeStatusAsync(blankToNull(groovyPathField.getText()));
    }

    public @NotNull DataExtractorSettingsState buildState(@Nullable DataExtractorSettingsState base) {
        DataExtractorSettingsState state = base != null ? base.copy() : new DataExtractorSettingsState();
        ExtractorConfigMode selectedMode = getSelectedMode();
        state.setConfigMode(selectedMode.name());
        state.setGroovyRuntimePath(blankToNull(groovyPathField.getText()));
        state.setCustomScriptDir(blankToNull(scriptDirField.getText()));
        if (pendingCsvFormats != null) {
            state.setCsvFormats(pendingCsvFormats);
        }
        return state;
    }

    public boolean isDefaultCleanSharedState(@NotNull DataExtractorSettingsState candidate) {
        ExtractorConfigMode defaultMode = databasePluginAvailable
            ? ExtractorConfigMode.SHARED_DATAGRIP
            : ExtractorConfigMode.MYBATISX_STANDALONE;
        return candidate.resolveConfigMode(databasePluginAvailable) == defaultMode
            && candidate.getActiveExtractorId() == null
            && candidate.getUpdateKeyToken() == null
            && candidate.getSkipComputedColumns() == null
            && candidate.getSkipGeneratedColumns() == null
            && candidate.getGroovyRuntimePath() == null
            && candidate.getCustomScriptDir() == null
            && candidate.getCsvFormats() == null;
    }

    private @NotNull ExtractorConfigMode getSelectedMode() {
        ExtractorConfigMode mode = (ExtractorConfigMode) modeCombo.getSelectedItem();
        if (mode != null) {
            return mode;
        }
        return databasePluginAvailable ? ExtractorConfigMode.SHARED_DATAGRIP : ExtractorConfigMode.MYBATISX_STANDALONE;
    }

    private void updateModeHintAndButtons() {
        ExtractorConfigMode mode = getSelectedMode();
        String dbStatus = databasePluginAvailable
            ? MybatisXBundle.message("settings.dataExtractor.dbPlugin.detected")
            : MybatisXBundle.message("settings.dataExtractor.dbPlugin.missing");
        String modeDesc = switch (mode) {
            case SHARED_DATAGRIP -> MybatisXBundle.message("settings.dataExtractor.mode.sharedDataGrip.hint");
            case MYBATISX_STANDALONE -> MybatisXBundle.message("settings.dataExtractor.mode.standalone.hint");
            case MERGED -> MybatisXBundle.message("settings.dataExtractor.mode.merged.hint");
        };
        modeHintLabel.setText(dbStatus + " — " + modeDesc);
        openDataGripDirButton.setEnabled(databasePluginAvailable || java.nio.file.Files.isDirectory(DataGripExtractorPaths.getDataGripScriptDir()));
    }

    private void refreshRuntimeStatusAsync(@Nullable String manualPath) {
        groovyStatusLabel.setForeground(UIUtil.getContextHelpForeground());
        groovyStatusLabel.setText(MybatisXBundle.message("settings.dataExtractor.groovy.detecting"));
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            GroovyRuntimeLocator.GroovyRuntimeInfo groovy = GroovyRuntimeLocator.resolveGroovy(manualPath);
            GroovyRuntimeLocator.JsRuntimeInfo js = GroovyRuntimeLocator.detectJavaScriptEngine();
            ApplicationManager.getApplication().invokeLater(() -> {
                if (groovy.available()) {
                    groovyStatusLabel.setForeground(SUCCESS_FG);
                    groovyStatusLabel.setText(MybatisXBundle.message(
                        "settings.dataExtractor.groovy.found",
                        formatGroovySource(groovy.source()),
                        groovy.version() != null ? groovy.version() : "?",
                        groovy.rootPath() != null ? groovy.rootPath().toString() : "IDE"
                    ));
                } else {
                    groovyStatusLabel.setForeground(ERROR_FG);
                    groovyStatusLabel.setText(MybatisXBundle.message("settings.dataExtractor.groovy.notFound"));
                }
                if (js.available()) {
                    jsStatusLabel.setForeground(SUCCESS_FG);
                    jsStatusLabel.setText(MybatisXBundle.message("settings.dataExtractor.js.found", js.engineName()));
                } else {
                    jsStatusLabel.setForeground(UIUtil.getContextHelpForeground());
                    jsStatusLabel.setText(MybatisXBundle.message("settings.dataExtractor.js.notFound"));
                }
            }, ModalityState.any());
        });
    }

    private void runGroovyTestAsync() {
        String manualPath = blankToNull(groovyPathField.getText());
        testGroovyButton.setEnabled(false);
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            try {
                GroovyRuntimeLocator.GroovyRuntimeInfo info = GroovyRuntimeLocator.resolveGroovy(manualPath);
                String result = GroovyRuntimeLocator.testGroovyRuntime(info);
                ApplicationManager.getApplication().invokeLater(() -> {
                    testGroovyButton.setEnabled(true);
                    groovyStatusLabel.setForeground(SUCCESS_FG);
                    groovyStatusLabel.setText(MybatisXBundle.message("settings.dataExtractor.groovy.testSuccess", result));
                }, ModalityState.any());
            } catch (Exception ex) {
                ApplicationManager.getApplication().invokeLater(() -> {
                    testGroovyButton.setEnabled(true);
                    groovyStatusLabel.setForeground(ERROR_FG);
                    groovyStatusLabel.setText(MybatisXBundle.message("settings.dataExtractor.groovy.testFailed", ex.getMessage()));
                }, ModalityState.any());
            }
        });
    }

    private static @NotNull String formatGroovySource(@NotNull GroovyRuntimeLocator.RuntimeSource source) {
        return switch (source) {
            case MANUAL_PATH -> MybatisXBundle.message("settings.dataExtractor.groovy.source.manual");
            case IDE_BUNDLED -> MybatisXBundle.message("settings.dataExtractor.groovy.source.ide");
            case AUTO_DETECTED_LOCAL -> MybatisXBundle.message("settings.dataExtractor.groovy.source.local");
            case NOT_FOUND -> "-";
        };
    }

    private void reloadBuiltInList() {
        ExtractorDescriptor prev = builtInList.getSelectedValue();
        String prevId = prev != null ? prev.id() : null;
        builtInListModel.clear();
        List<ExtractorDescriptor> list = DataExtractorRegistry.listBuiltInExtractors();
        int selectIdx = 0;
        for (int i = 0; i < list.size(); i++) {
            ExtractorDescriptor d = list.get(i);
            builtInListModel.addElement(d);
            if (prevId != null && prevId.equals(d.id())) {
                selectIdx = i;
            }
        }
        if (!builtInListModel.isEmpty()) {
            builtInList.setSelectedIndex(selectIdx);
        }
        updateBuiltInPreview();
    }

    private void updateBuiltInPreview() {
        ExtractorDescriptor selected = builtInList.getSelectedValue();
        if (selected == null) {
            builtInDescLabel.setText("");
            builtInPreviewArea.setText("");
            return;
        }
        ResultSelectionData sample = createBuiltInPreviewSample();
        String preview = switch (selected.kind()) {
            case BUILTIN_SQL_IN -> BuiltInResultFormatters.formatSqlIn(sample);
            case BUILTIN_SQL_INSERT -> BuiltInResultFormatters.formatSqlInsert(sample);
            case BUILTIN_SQL_INSERT_MULTIROW -> BuiltInResultFormatters.formatSqlInsertMultirow(sample);
            case BUILTIN_SQL_UPDATE -> BuiltInResultFormatters.formatSqlUpdate(sample, TableKeyInfo.TOKEN_PRIMARY_KEY);
            case BUILTIN_WHERE_CLAUSE -> BuiltInResultFormatters.formatWhereClause(sample);
            case BUILTIN_SQL_DELETE -> BuiltInResultFormatters.formatSqlDelete(sample, TableKeyInfo.TOKEN_PRIMARY_KEY);
            case BUILTIN_JSON -> BuiltInResultFormatters.formatJson(sample);
            case BUILTIN_JSON_LINES -> BuiltInResultFormatters.formatJsonLines(sample);
            case BUILTIN_MARKDOWN -> BuiltInResultFormatters.formatMarkdown(sample);
            case BUILTIN_HTML -> BuiltInResultFormatters.formatHtml(sample);
            case BUILTIN_XML -> BuiltInResultFormatters.formatXml(sample);
            case BUILTIN_PRETTY -> BuiltInResultFormatters.formatPretty(sample);
            case BUILTIN_ONE_ROW -> BuiltInResultFormatters.formatOneRow(sample);
            default -> "";
        };
        builtInDescLabel.setText(describeBuiltIn(selected.kind()));
        builtInPreviewArea.setText(preview);
        builtInPreviewArea.setCaretPosition(0);
    }

    private static @NotNull String describeBuiltIn(@NotNull ExtractorDescriptor.Kind kind) {
        return switch (kind) {
            case BUILTIN_SQL_IN -> MybatisXBundle.message("settings.dataExtractor.builtinDesc.sqlIn");
            case BUILTIN_SQL_INSERT -> MybatisXBundle.message("settings.dataExtractor.builtinDesc.sqlInsert");
            case BUILTIN_SQL_INSERT_MULTIROW -> MybatisXBundle.message("settings.dataExtractor.builtinDesc.sqlInsertMultirow");
            case BUILTIN_SQL_UPDATE -> MybatisXBundle.message("settings.dataExtractor.builtinDesc.sqlUpdate");
            case BUILTIN_WHERE_CLAUSE -> MybatisXBundle.message("settings.dataExtractor.builtinDesc.whereClause");
            case BUILTIN_SQL_DELETE -> MybatisXBundle.message("settings.dataExtractor.builtinDesc.sqlDelete");
            case BUILTIN_JSON -> MybatisXBundle.message("settings.dataExtractor.builtinDesc.json");
            case BUILTIN_JSON_LINES -> MybatisXBundle.message("settings.dataExtractor.builtinDesc.jsonLines");
            case BUILTIN_MARKDOWN -> MybatisXBundle.message("settings.dataExtractor.builtinDesc.markdown");
            case BUILTIN_HTML -> MybatisXBundle.message("settings.dataExtractor.builtinDesc.html");
            case BUILTIN_XML -> MybatisXBundle.message("settings.dataExtractor.builtinDesc.xml");
            case BUILTIN_PRETTY -> MybatisXBundle.message("settings.dataExtractor.builtinDesc.pretty");
            case BUILTIN_ONE_ROW -> MybatisXBundle.message("settings.dataExtractor.builtinDesc.oneRow");
            default -> "";
        };
    }

    private static @NotNull ResultSelectionData createBuiltInPreviewSample() {
        List<ResultColumnMeta> cols = List.of(
            new ResultColumnMeta(0, "id", "BIGINT", Types.BIGINT, "users", false, true),
            new ResultColumnMeta(1, "name", "VARCHAR", Types.VARCHAR, "users", false, false),
            new ResultColumnMeta(2, "email", "VARCHAR", Types.VARCHAR, "users", false, false),
            new ResultColumnMeta(3, "active", "BOOLEAN", Types.BOOLEAN, "users", false, false)
        );
        List<List<Object>> rows = List.of(
            List.of(1L, "Alice", "alice@example.com", Boolean.TRUE),
            List.of(2L, "Bob", "bob@example.com", Boolean.FALSE)
        );
        List<TableKeyInfo> keys = List.of(
            new TableKeyInfo("PRIMARY", true, List.of("id")),
            new TableKeyInfo("uk_email", false, List.of("email"))
        );
        return new ResultSelectionData(cols, rows, null, "users", "app", "mysql", false, false, false, keys);
    }

    private static @Nullable String blankToNull(@Nullable String raw) {
        return (raw == null || raw.isBlank()) ? null : raw.trim();
    }
}
