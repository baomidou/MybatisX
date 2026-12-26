package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.datasource.model.DataSourceProviderMode;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.BuiltInResultFormatters;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.BundledExtractorCatalog;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.CsvFormatSpec;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.DataExtractorEngine;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.DataExtractorRegistry;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.DataGripExtractorPaths;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.ExtractorConfigMode;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.ExtractorDescriptor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.GroovyRuntimeLocator;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.ResultColumnMeta;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.ResultSelectionData;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.ScriptExtractorRunner;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.TableKeyInfo;
import com.intellij.icons.AllIcons;
import com.intellij.ide.DataManager;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.fileChooser.FileChooser;
import com.intellij.openapi.fileChooser.FileChooserDescriptor;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.options.ConfigurationException;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManager;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.ui.ColoredListCellRenderer;
import com.intellij.ui.JBColor;
import com.intellij.ui.JBSplitter;
import com.intellij.ui.SimpleTextAttributes;
import com.intellij.ui.TitledSeparator;
import com.intellij.ui.components.JBCheckBox;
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

import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.ListSelectionModel;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Types;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Unified settings UI panel for query result data extractors:
 * <ul>
 *   <li>Config mode (Shared DataGrip / MybatisX Standalone / Merged)</li>
 *   <li>Local Groovy runtime detection &amp; test, JS engine status</li>
 *   <li>Concrete directory configuration (MybatisX &amp; DataGrip directories)</li>
 *   <li>Unified master-detail format manager combining CSV/delimited formats ({@code csv-formats.xml})
 *       and all default/custom {@code .groovy} / {@code .js} scripts, editable both inline and by
 *       jumping directly to the backing file or directory</li>
 * </ul>
 */
public class DataExtractorSettingsPanel {

    private static final Color SUCCESS_FG = new JBColor(new Color(0x1A7F37), new Color(0x3FB950));
    private static final Color ERROR_FG = new JBColor(new Color(0xCF222E), new Color(0xF85149));

    private static final String CARD_EMPTY = "empty";
    private static final String CARD_CSV = "csv";
    private static final String CARD_SCRIPT = "script";

    private final boolean databasePluginAvailable = DataGripExtractorPaths.isDatabasePluginAvailable();

    // Top configuration controls
    private final JPanel rootPanel;
    private final JPanel contentContainer;
    private final SettingsSessionContext.CascadeDisabledBanner cascadeBanner;
    private @NotNull DataSourceProviderMode activeProviderMode = DataSourceProviderMode.MYBATISX;
    private boolean cascadeEnabled = true;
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

    // Unified formats master-detail section
    private final TitledSeparator formatsSeparator = new TitledSeparator();
    private final JButton addFormatButton = createIconButton(AllIcons.General.Add);
    private final JButton duplicateFormatButton = createIconButton(AllIcons.Actions.Copy);
    private final JButton removeFormatButton = createIconButton(AllIcons.General.Remove);
    private final JButton restoreDefaultsButton = createIconButton(AllIcons.Actions.MoreHorizontal);
    private final JButton refreshFormatsButton = createIconButton(AllIcons.Actions.Refresh);

    private final DefaultListModel<FormatItem> formatListModel = new DefaultListModel<>();
    private final JBList<FormatItem> formatList = new JBList<>(formatListModel);

    // Detail pane header (concrete backing file + quick open/reveal)
    private final JBLabel filePathLabel = new JBLabel();
    private final JButton openInEditorButton = new JButton();
    private final JButton revealInFolderButton = new JButton();

    private final CardLayout detailCardLayout = new CardLayout();
    private final JPanel detailCardsPanel = new JPanel(detailCardLayout);
    private final JBLabel emptySelectionLabel = new JBLabel();

    // CSV inline editor widgets
    private final JBLabel csvNameLabel = new JBLabel();
    private final JBTextField csvNameField = new JBTextField();
    private final JBLabel csvValueSepLabel = new JBLabel();
    private final JBTextField csvValueSepField = new JBTextField();
    private final JBLabel csvRecordSepLabel = new JBLabel();
    private final ComboBox<RecordSeparatorItem> csvRecordSepCombo = new ComboBox<>(new RecordSeparatorItem[]{
        new RecordSeparatorItem("\\n (LF)", "\n"),
        new RecordSeparatorItem("\\r\\n (CRLF)", "\r\n"),
        new RecordSeparatorItem("\\r (CR)", "\r")
    });
    private final JBLabel csvNullTextLabel = new JBLabel();
    private final JBTextField csvNullTextField = new JBTextField();
    private final JBLabel csvQuotationLabel = new JBLabel();
    private final ComboBox<CsvFormatSpec.QuotationPolicy> csvQuotationCombo =
        new ComboBox<>(CsvFormatSpec.QuotationPolicy.values());
    private final JBLabel csvQuoteCharLabel = new JBLabel();
    private final JBTextField csvQuoteCharField = new JBTextField();
    private final JBLabel csvEscapeLabel = new JBLabel();
    private final ComboBox<CsvFormatSpec.EscapeMethod> csvEscapeCombo =
        new ComboBox<>(CsvFormatSpec.EscapeMethod.values());
    private final JBCheckBox csvFirstRowHeaderCheck = new JBCheckBox();
    private final JBCheckBox csvTrimWhitespaceCheck = new JBCheckBox();
    private final JBLabel csvRowAffixLabel = new JBLabel();
    private final JBTextField csvRowPrefixField = new JBTextField();
    private final JBTextField csvRowSuffixField = new JBTextField();
    private final JBLabel csvColAffixLabel = new JBLabel();
    private final JBTextField csvColPrefixField = new JBTextField();
    private final JBTextField csvColSuffixField = new JBTextField();
    private final JBLabel csvPreviewTitleLabel = new JBLabel();
    private final JBTextArea csvPreviewArea = new JBTextArea();

    // Script inline editor widgets
    private final JBLabel scriptDescLabel = new JBLabel();
    private final JButton runPreviewButton = new JButton();
    private final JButton restoreScriptButton = new JButton();
    private final JBTextArea scriptEditorArea = new JBTextArea();
    private final JBLabel scriptPreviewTitleLabel = new JBLabel();
    private final JBTextArea scriptPreviewArea = new JBTextArea();

    // Working state for unified editing
    private final List<CsvFormatSpec> baselineCsvFormats = new ArrayList<>();
    private final List<CsvFormatSpec> workingCsvFormats = new ArrayList<>();
    private final Map<String, ScriptEntry> baselineScripts = new LinkedHashMap<>();
    private final Map<String, ScriptEntry> workingScripts = new LinkedHashMap<>();
    private final Set<Path> deletedScriptPaths = new LinkedHashSet<>();

    private @NotNull ExtractorConfigMode loadedMode;
    private @Nullable FormatItem currentSelection;
    private boolean loadingUi;
    private boolean disposed;

    private final AtomicInteger previewGeneration = new AtomicInteger(0);
    private final Timer scriptPreviewTimer;

    private record RecordSeparatorItem(@NotNull String label, @NotNull String value) {
        @Override
        public String toString() {
            return label;
        }
    }

    private static final class ScriptEntry {
        final @NotNull String key;
        final @NotNull String fileName;
        final @NotNull ExtractorDescriptor.Source source;
        final @NotNull Path filePath;
        final boolean isGroovy;
        final boolean isNew;
        @NotNull String content;

        ScriptEntry(@NotNull String key,
                    @NotNull String fileName,
                    @NotNull ExtractorDescriptor.Source source,
                    @NotNull Path filePath,
                    boolean isGroovy,
                    boolean isNew,
                    @NotNull String content) {
            this.key = key;
            this.fileName = fileName;
            this.source = source;
            this.filePath = filePath;
            this.isGroovy = isGroovy;
            this.isNew = isNew;
            this.content = content;
        }

        ScriptEntry copy() {
            return new ScriptEntry(key, fileName, source, filePath, isGroovy, isNew, content);
        }
    }

    private static final class FormatItem {
        final boolean isCsv;
        final @Nullable CsvFormatSpec csvSpec;
        final @Nullable ScriptEntry scriptEntry;
        final boolean sectionBoundary;

        private FormatItem(boolean isCsv,
                           @Nullable CsvFormatSpec csvSpec,
                           @Nullable ScriptEntry scriptEntry,
                           boolean sectionBoundary) {
            this.isCsv = isCsv;
            this.csvSpec = csvSpec;
            this.scriptEntry = scriptEntry;
            this.sectionBoundary = sectionBoundary;
        }

        static FormatItem csv(@NotNull CsvFormatSpec spec) {
            return new FormatItem(true, spec, null, false);
        }

        static FormatItem script(@NotNull ScriptEntry entry, boolean sectionBoundary) {
            return new FormatItem(false, null, entry, sectionBoundary);
        }

        @NotNull String selectionKey() {
            if (isCsv && csvSpec != null) {
                return "csv:" + csvSpec.getId();
            }
            if (scriptEntry != null) {
                return "script:" + scriptEntry.key;
            }
            return "";
        }
    }

    public DataExtractorSettingsPanel() {
        this.loadedMode = databasePluginAvailable
            ? ExtractorConfigMode.SHARED_DATAGRIP
            : ExtractorConfigMode.MYBATISX_STANDALONE;
        this.scriptPreviewTimer = new Timer(350, e -> triggerScriptPreviewAsync());
        this.scriptPreviewTimer.setRepeats(false);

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

        modeHintLabel.setFont(JBUI.Fonts.smallFont());
        modeHintLabel.setForeground(UIUtil.getContextHelpForeground());
        groovyStatusLabel.setFont(JBUI.Fonts.smallFont());
        jsStatusLabel.setFont(JBUI.Fonts.smallFont());
        dirHintLabel.setFont(JBUI.Fonts.smallFont());
        dirHintLabel.setForeground(UIUtil.getContextHelpForeground());
        filePathLabel.setFont(JBUI.Fonts.smallFont());
        filePathLabel.setForeground(UIUtil.getContextHelpForeground());
        scriptDescLabel.setFont(JBUI.Fonts.smallFont());
        scriptDescLabel.setForeground(UIUtil.getContextHelpForeground());

        JPanel groovyRow = new JPanel(new BorderLayout(JBUI.scale(6), 0));
        groovyRow.add(groovyPathField, BorderLayout.CENTER);
        JPanel groovyBtns = new JPanel(new FlowLayout(FlowLayout.RIGHT, JBUI.scale(4), 0));
        groovyBtns.add(browseGroovyButton);
        groovyBtns.add(detectGroovyButton);
        groovyBtns.add(testGroovyButton);
        groovyRow.add(groovyBtns, BorderLayout.EAST);

        JPanel runtimeStatusRow = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(8), 0));
        runtimeStatusRow.add(groovyStatusLabel);
        runtimeStatusRow.add(jsTitleLabel);
        runtimeStatusRow.add(jsStatusLabel);

        JPanel scriptDirRow = new JPanel(new BorderLayout(JBUI.scale(6), 0));
        scriptDirRow.add(scriptDirField, BorderLayout.CENTER);
        JPanel dirBtns = new JPanel(new FlowLayout(FlowLayout.RIGHT, JBUI.scale(4), 0));
        dirBtns.add(browseScriptDirButton);
        dirBtns.add(openMybatisDirButton);
        dirBtns.add(openDataGripDirButton);
        scriptDirRow.add(dirBtns, BorderLayout.EAST);

        JPanel topPanel = FormBuilder.createFormBuilder()
            .addComponent(modeSeparator)
            .addLabeledComponent(modeLabel, modeCombo)
            .addComponent(modeHintLabel)
            .addVerticalGap(6)
            .addComponent(runtimeSeparator)
            .addLabeledComponent(groovyPathLabel, groovyRow)
            .addComponent(runtimeStatusRow)
            .addVerticalGap(6)
            .addComponent(dirSeparator)
            .addLabeledComponent(scriptDirLabel, scriptDirRow)
            .addComponent(dirHintLabel)
            .getPanel();

        JPanel formatsSection = buildUnifiedFormatsSection();

        cascadeBanner = new SettingsSessionContext.CascadeDisabledBanner(() ->
            SettingsSessionContext.navigateToConfigurable(getRootPanel(), DataSourceQueryConfigurable.ID)
        );

        contentContainer = new JPanel(new BorderLayout(0, JBUI.scale(8)));
        contentContainer.add(topPanel, BorderLayout.NORTH);
        contentContainer.add(formatsSection, BorderLayout.CENTER);

        rootPanel = new JPanel(new BorderLayout(0, JBUI.scale(8)));
        rootPanel.setBorder(JBUI.Borders.empty(6, 10));
        rootPanel.add(cascadeBanner.getPanel(), BorderLayout.NORTH);
        rootPanel.add(contentContainer, BorderLayout.CENTER);

        wireActions();
        applyTexts();
    }

    private @NotNull JPanel buildUnifiedFormatsSection() {
        // Left side: toolbar + unified format list
        JPanel listToolbar = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(2), 0));
        listToolbar.add(addFormatButton);
        listToolbar.add(duplicateFormatButton);
        listToolbar.add(removeFormatButton);
        listToolbar.add(restoreDefaultsButton);
        listToolbar.add(refreshFormatsButton);

        formatList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        formatList.setCellRenderer(new FormatListCellRenderer());

        JBScrollPane listScroll = new JBScrollPane(formatList);
        listScroll.setBorder(JBUI.Borders.customLine(JBColor.border()));

        JPanel leftPane = new JPanel(new BorderLayout(0, JBUI.scale(4)));
        leftPane.setMinimumSize(new Dimension(JBUI.scale(215), JBUI.scale(280)));
        leftPane.add(listToolbar, BorderLayout.NORTH);
        leftPane.add(listScroll, BorderLayout.CENTER);

        // Right side: backing file bar + CardLayout (CSV editor / Script editor / Empty)
        openInEditorButton.setIcon(AllIcons.Actions.Show);
        revealInFolderButton.setIcon(AllIcons.Nodes.Folder);
        JPanel fileButtons = new JPanel(new FlowLayout(FlowLayout.RIGHT, JBUI.scale(4), 0));
        fileButtons.add(openInEditorButton);
        fileButtons.add(revealInFolderButton);

        JPanel fileBar = new JPanel(new BorderLayout(JBUI.scale(6), 0));
        fileBar.setBorder(JBUI.Borders.compound(
            JBUI.Borders.customLineBottom(JBColor.border()),
            JBUI.Borders.emptyBottom(4)
        ));
        fileBar.add(filePathLabel, BorderLayout.CENTER);
        fileBar.add(fileButtons, BorderLayout.EAST);

        JPanel emptyPanel = new JPanel(new BorderLayout());
        emptySelectionLabel.setForeground(UIUtil.getContextHelpForeground());
        emptySelectionLabel.setHorizontalAlignment(JBLabel.CENTER);
        emptyPanel.add(emptySelectionLabel, BorderLayout.CENTER);

        detailCardsPanel.add(emptyPanel, CARD_EMPTY);
        detailCardsPanel.add(buildCsvEditorCard(), CARD_CSV);
        detailCardsPanel.add(buildScriptEditorCard(), CARD_SCRIPT);
        detailCardLayout.show(detailCardsPanel, CARD_EMPTY);

        JPanel rightPane = new JPanel(new BorderLayout(0, JBUI.scale(6)));
        rightPane.setBorder(JBUI.Borders.emptyLeft(6));
        rightPane.setMinimumSize(new Dimension(JBUI.scale(380), JBUI.scale(280)));
        rightPane.add(fileBar, BorderLayout.NORTH);
        rightPane.add(detailCardsPanel, BorderLayout.CENTER);

        JBSplitter splitter = new JBSplitter(false, 0.30f);
        splitter.setFirstComponent(leftPane);
        splitter.setSecondComponent(rightPane);
        splitter.setPreferredSize(new Dimension(JBUI.scale(760), JBUI.scale(390)));
        splitter.setMinimumSize(new Dimension(JBUI.scale(600), JBUI.scale(300)));

        JPanel section = new JPanel(new BorderLayout(0, JBUI.scale(6)));
        section.add(formatsSeparator, BorderLayout.NORTH);
        section.add(splitter, BorderLayout.CENTER);
        return section;
    }

    private @NotNull JPanel buildCsvEditorCard() {
        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = JBUI.insets(3, 4);
        gbc.anchor = GridBagConstraints.WEST;
        gbc.fill = GridBagConstraints.HORIZONTAL;

        addTwoColRow(form, gbc, 0, csvNameLabel, csvNameField, csvValueSepLabel, csvValueSepField);
        addTwoColRow(form, gbc, 1, csvRecordSepLabel, csvRecordSepCombo, csvNullTextLabel, csvNullTextField);
        addTwoColRow(form, gbc, 2, csvQuotationLabel, csvQuotationCombo, csvQuoteCharLabel, csvQuoteCharField);

        JPanel checkRow = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(8), 0));
        checkRow.add(csvFirstRowHeaderCheck);
        checkRow.add(csvTrimWhitespaceCheck);
        addTwoColRow(form, gbc, 3, csvEscapeLabel, csvEscapeCombo, new JBLabel(), checkRow);

        addTwoColRow(
            form, gbc, 4,
            csvRowAffixLabel, twoFieldsPanel(csvRowPrefixField, csvRowSuffixField),
            csvColAffixLabel, twoFieldsPanel(csvColPrefixField, csvColSuffixField)
        );

        csvPreviewTitleLabel.setFont(JBUI.Fonts.smallFont().asBold());
        csvPreviewArea.setEditable(false);
        csvPreviewArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, UIUtil.getLabelFont().getSize()));
        csvPreviewArea.setRows(6);
        JBScrollPane previewScroll = new JBScrollPane(csvPreviewArea);
        previewScroll.setBorder(JBUI.Borders.customLine(JBColor.border()));

        JPanel previewWrapper = new JPanel(new BorderLayout(0, JBUI.scale(4)));
        previewWrapper.add(csvPreviewTitleLabel, BorderLayout.NORTH);
        previewWrapper.add(previewScroll, BorderLayout.CENTER);

        JPanel card = new JPanel(new BorderLayout(0, JBUI.scale(8)));
        card.add(form, BorderLayout.NORTH);
        card.add(previewWrapper, BorderLayout.CENTER);
        return card;
    }

    private static void addTwoColRow(@NotNull JPanel form,
                                     @NotNull GridBagConstraints gbc,
                                     int row,
                                     @NotNull JComponent leftLabel,
                                     @NotNull JComponent leftField,
                                     @NotNull JComponent rightLabel,
                                     @NotNull JComponent rightField) {
        gbc.gridy = row;
        gbc.gridx = 0;
        gbc.weightx = 0;
        form.add(leftLabel, gbc);
        gbc.gridx = 1;
        gbc.weightx = 0.5;
        form.add(leftField, gbc);
        gbc.gridx = 2;
        gbc.weightx = 0;
        form.add(rightLabel, gbc);
        gbc.gridx = 3;
        gbc.weightx = 0.5;
        form.add(rightField, gbc);
    }

    private static @NotNull JPanel twoFieldsPanel(@NotNull JBTextField left, @NotNull JBTextField right) {
        JPanel p = new JPanel(new GridLayout(1, 2, JBUI.scale(4), 0));
        p.add(left);
        p.add(right);
        return p;
    }

    private @NotNull JPanel buildScriptEditorCard() {
        runPreviewButton.setIcon(AllIcons.Actions.Execute);
        JPanel scriptActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, JBUI.scale(4), 0));
        scriptActions.add(restoreScriptButton);
        scriptActions.add(runPreviewButton);

        JPanel infoRow = new JPanel(new BorderLayout(JBUI.scale(6), 0));
        infoRow.add(scriptDescLabel, BorderLayout.CENTER);
        infoRow.add(scriptActions, BorderLayout.EAST);

        Font mono = new Font(Font.MONOSPACED, Font.PLAIN, UIUtil.getLabelFont().getSize());
        scriptEditorArea.setFont(mono);
        scriptEditorArea.setTabSize(4);
        JBScrollPane codeScroll = new JBScrollPane(scriptEditorArea);
        codeScroll.setBorder(JBUI.Borders.customLine(JBColor.border()));

        scriptPreviewTitleLabel.setFont(JBUI.Fonts.smallFont().asBold());
        scriptPreviewArea.setEditable(false);
        scriptPreviewArea.setFont(mono);
        JBScrollPane previewScroll = new JBScrollPane(scriptPreviewArea);
        previewScroll.setBorder(JBUI.Borders.customLine(JBColor.border()));

        JPanel previewPanel = new JPanel(new BorderLayout(0, JBUI.scale(4)));
        previewPanel.add(scriptPreviewTitleLabel, BorderLayout.NORTH);
        previewPanel.add(previewScroll, BorderLayout.CENTER);

        JBSplitter verticalSplit = new JBSplitter(true, 0.62f);
        verticalSplit.setFirstComponent(codeScroll);
        verticalSplit.setSecondComponent(previewPanel);

        JPanel card = new JPanel(new BorderLayout(0, JBUI.scale(6)));
        card.add(infoRow, BorderLayout.NORTH);
        card.add(verticalSplit, BorderLayout.CENTER);
        return card;
    }

    private void wireActions() {
        modeCombo.addActionListener(e -> {
            if (loadingUi) {
                return;
            }
            ExtractorConfigMode nextMode = getSelectedMode();
            updateModeHintAndButtons();
            if (nextMode != loadedMode) {
                if (hasUnsavedFormatEdits()) {
                    int answer = Messages.showYesNoDialog(
                        rootPanel,
                        MybatisXBundle.message("settings.dataExtractor.confirmModeSwitch"),
                        MybatisXBundle.message("settings.dataExtractor.displayName"),
                        Messages.getQuestionIcon()
                    );
                    if (answer != Messages.YES) {
                        loadingUi = true;
                        try {
                            modeCombo.setSelectedItem(loadedMode);
                            updateModeHintAndButtons();
                        } finally {
                            loadingUi = false;
                        }
                        return;
                    }
                }
                reloadFormatsFromDisk(null);
            }
        });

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
                if (!hasUnsavedFormatEdits()) {
                    reloadFormatsFromDisk(null);
                }
            }
        });

        openMybatisDirButton.addActionListener(e -> {
            Path targetDir = getEffectiveMybatisXDir();
            DataExtractorRegistry.ensureMybatisXDefaultsMaterialized(targetDir, true);
            DataExtractorRegistry.openScriptDirectory(targetDir);
            if (!hasUnsavedFormatEdits()) {
                reloadFormatsFromDisk(currentSelection != null ? currentSelection.selectionKey() : null);
            }
        });

        openDataGripDirButton.addActionListener(e ->
            DataExtractorRegistry.openScriptDirectory(DataGripExtractorPaths.getDataGripScriptDir())
        );

        // Unified list selection & toolbar actions
        formatList.addListSelectionListener(e -> {
            if (e.getValueIsAdjusting() || loadingUi) {
                return;
            }
            saveCurrentEditorIntoWorkingModel();
            currentSelection = formatList.getSelectedValue();
            loadSelectedItemIntoEditor();
        });

        addFormatButton.addActionListener(e -> showAddFormatMenu());
        duplicateFormatButton.addActionListener(e -> duplicateSelectedFormat());
        removeFormatButton.addActionListener(e -> removeSelectedFormat());
        restoreDefaultsButton.addActionListener(e -> showRestoreDefaultsMenu());
        refreshFormatsButton.addActionListener(e -> onRefreshClicked());

        openInEditorButton.addActionListener(e -> openSelectedFileInEditor());
        revealInFolderButton.addActionListener(e -> revealSelectedFileInFolder());

        // CSV inline field live listeners
        DocumentListener csvDocListener = new SimpleDocumentListener(this::onCsvFieldChanged);
        csvNameField.getDocument().addDocumentListener(csvDocListener);
        csvValueSepField.getDocument().addDocumentListener(csvDocListener);
        csvNullTextField.getDocument().addDocumentListener(csvDocListener);
        csvQuoteCharField.getDocument().addDocumentListener(csvDocListener);
        csvRowPrefixField.getDocument().addDocumentListener(csvDocListener);
        csvRowSuffixField.getDocument().addDocumentListener(csvDocListener);
        csvColPrefixField.getDocument().addDocumentListener(csvDocListener);
        csvColSuffixField.getDocument().addDocumentListener(csvDocListener);
        csvRecordSepCombo.addActionListener(e -> onCsvFieldChanged());
        csvQuotationCombo.addActionListener(e -> onCsvFieldChanged());
        csvEscapeCombo.addActionListener(e -> onCsvFieldChanged());
        csvFirstRowHeaderCheck.addActionListener(e -> onCsvFieldChanged());
        csvTrimWhitespaceCheck.addActionListener(e -> onCsvFieldChanged());

        // Script inline editor listeners
        scriptEditorArea.getDocument().addDocumentListener(new SimpleDocumentListener(this::onScriptContentChanged));
        runPreviewButton.addActionListener(e -> triggerScriptPreviewAsync());
        restoreScriptButton.addActionListener(e -> restoreSelectedBundledScript());
    }

    public @NotNull JPanel getRootPanel() {
        return rootPanel;
    }

    public void dispose() {
        disposed = true;
        scriptPreviewTimer.stop();
        previewGeneration.incrementAndGet();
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

        formatsSeparator.setText(MybatisXBundle.message("settings.dataExtractor.section.formats"));
        addFormatButton.setToolTipText(MybatisXBundle.message("settings.dataExtractor.formats.add"));
        duplicateFormatButton.setToolTipText(MybatisXBundle.message("settings.dataExtractor.formats.duplicate"));
        removeFormatButton.setToolTipText(MybatisXBundle.message("settings.dataExtractor.formats.remove"));
        restoreDefaultsButton.setToolTipText(MybatisXBundle.message("settings.dataExtractor.formats.restoreMenu"));
        refreshFormatsButton.setToolTipText(MybatisXBundle.message("settings.dataExtractor.formats.refresh"));

        openInEditorButton.setText(MybatisXBundle.message("settings.dataExtractor.button.openInEditor"));
        revealInFolderButton.setText(MybatisXBundle.message("settings.dataExtractor.button.revealInFolder"));
        emptySelectionLabel.setText(MybatisXBundle.message("settings.dataExtractor.formats.emptySelection"));

        csvNameLabel.setText(MybatisXBundle.message("sqlConvert.csvDialog.name"));
        csvValueSepLabel.setText(MybatisXBundle.message("sqlConvert.csvDialog.valueSeparator"));
        csvRecordSepLabel.setText(MybatisXBundle.message("sqlConvert.csvDialog.recordSeparator"));
        csvNullTextLabel.setText(MybatisXBundle.message("sqlConvert.csvDialog.nullText"));
        csvQuotationLabel.setText(MybatisXBundle.message("sqlConvert.csvDialog.quotationPolicy"));
        csvQuoteCharLabel.setText(MybatisXBundle.message("sqlConvert.csvDialog.quoteChar"));
        csvEscapeLabel.setText(MybatisXBundle.message("sqlConvert.csvDialog.escapeMethod"));
        csvFirstRowHeaderCheck.setText(MybatisXBundle.message("sqlConvert.csvDialog.firstRowHeader"));
        csvTrimWhitespaceCheck.setText(MybatisXBundle.message("sqlConvert.csvDialog.trimWhitespace"));
        csvRowAffixLabel.setText(MybatisXBundle.message("sqlConvert.csvDialog.rowPrefixSuffix"));
        csvColAffixLabel.setText(MybatisXBundle.message("sqlConvert.csvDialog.colPrefixSuffix"));
        csvPreviewTitleLabel.setText(MybatisXBundle.message("sqlConvert.csvDialog.preview"));

        runPreviewButton.setText(MybatisXBundle.message("settings.dataExtractor.button.runPreview"));
        restoreScriptButton.setText(MybatisXBundle.message("settings.dataExtractor.button.restoreDefault"));
        scriptPreviewTitleLabel.setText(MybatisXBundle.message("sqlConvert.csvDialog.preview"));

        modeCombo.repaint();
        formatList.repaint();
        updateCascadeState();
        updateModeHintAndButtons();
        updateSelectionHeaderAndButtons();
        refreshRuntimeStatusAsync(blankToNull(groovyPathField.getText()));
    }

    public void applyProviderMode(@NotNull DataSourceProviderMode mode) {
        this.activeProviderMode = mode;
        this.cascadeEnabled = mode == DataSourceProviderMode.MYBATISX;
        updateCascadeState();
    }

    public boolean isCascadeEnabled() {
        return cascadeEnabled;
    }

    private void updateCascadeState() {
        boolean disabled = !cascadeEnabled;
        String msgKey = activeProviderMode == DataSourceProviderMode.DATAGRIP
            ? "settings.cascade.disabledByDataGrip.dataExtractor"
            : "settings.cascade.disabledByNone.dataExtractor";
        cascadeBanner.update(
            disabled,
            MybatisXBundle.message(msgKey),
            MybatisXBundle.message("settings.cascade.switchProviderLink")
        );
        SettingsSessionContext.setComponentTreeEnabled(contentContainer, cascadeEnabled);
        if (cascadeEnabled) {
            updateModeHintAndButtons();
            updateSelectionHeaderAndButtons();
        }
        rootPanel.revalidate();
        rootPanel.repaint();
    }

    public void loadFrom(@Nullable DataExtractorSettingsState state) {
        loadingUi = true;
        try {
            ExtractorConfigMode mode = state != null
                ? state.resolveConfigMode(databasePluginAvailable)
                : (databasePluginAvailable ? ExtractorConfigMode.SHARED_DATAGRIP : ExtractorConfigMode.MYBATISX_STANDALONE);
            modeCombo.setSelectedItem(mode);
            groovyPathField.setText(state != null && state.getGroovyRuntimePath() != null ? state.getGroovyRuntimePath() : "");
            scriptDirField.setText(state != null && state.getCustomScriptDir() != null ? state.getCustomScriptDir() : "");
            updateModeHintAndButtons();
        } finally {
            loadingUi = false;
        }
        reloadFormatsFromDisk(currentSelection != null ? currentSelection.selectionKey() : null);
        refreshRuntimeStatusAsync(blankToNull(groovyPathField.getText()));
    }

    public boolean isModified(@Nullable DataExtractorSettingsState saved) {
        saveCurrentEditorIntoWorkingModel();
        DataExtractorSettingsState savedNormalized = (saved != null ? saved : new DataExtractorSettingsState())
            .normalized(databasePluginAvailable);
        DataExtractorSettingsState uiNormalized = buildState(saved).normalized(databasePluginAvailable);
        if (!uiNormalized.equals(savedNormalized)) {
            return true;
        }
        return hasUnsavedFormatEdits();
    }

    public void applyTo(@NotNull MybatisXSettings settings) throws ConfigurationException {
        if (currentSelection != null && currentSelection.isCsv && csvNameField.getText().trim().isEmpty()) {
            throw new ConfigurationException(MybatisXBundle.message("sqlConvert.csvDialog.nameRequired"));
        }
        saveCurrentEditorIntoWorkingModel();

        ExtractorConfigMode selectedMode = getSelectedMode();
        Path mybatisXDir = getEffectiveMybatisXDir();

        // 1. Save global settings state (keeping clean null state in default SHARED_DATAGRIP)
        DataExtractorSettingsState updated = buildState(settings.getDataExtractor());
        if (selectedMode != ExtractorConfigMode.SHARED_DATAGRIP && isCsvModified()) {
            updated.setCsvFormats(null);
        }
        if (isDefaultCleanSharedState(updated)) {
            settings.setDataExtractor(null);
        } else {
            settings.setDataExtractor(updated);
        }

        // 2. Save modified CSV formats to active csv-formats.xml
        if (isCsvModified()) {
            try {
                DataExtractorRegistry.saveCsvFormats(selectedMode, mybatisXDir, workingCsvFormats);
            } catch (IOException ex) {
                throw new ConfigurationException(
                    MybatisXBundle.message("sqlConvert.csvDialog.saveFailed", ex.getMessage())
                );
            }
        }

        // 3. Apply script deletions and saves
        if (isScriptsModified()) {
            try {
                for (Path deleted : deletedScriptPaths) {
                    Files.deleteIfExists(deleted);
                    DataExtractorRegistry.refreshVfsPath(deleted.getParent());
                }
                for (ScriptEntry entry : workingScripts.values()) {
                    ScriptEntry base = baselineScripts.get(entry.key);
                    boolean needsWrite = entry.isNew || base == null || !Objects.equals(base.content, entry.content);
                    if (!needsWrite) {
                        continue;
                    }
                    Path target = resolveWritePathForScript(entry, selectedMode, mybatisXDir);
                    Path parent = target.getParent();
                    if (parent != null) {
                        Files.createDirectories(parent);
                    }
                    Files.writeString(target, entry.content, StandardCharsets.UTF_8);
                    DataExtractorRegistry.refreshVfsPath(target);
                }
            } catch (IOException ex) {
                throw new ConfigurationException(
                    MybatisXBundle.message("settings.dataExtractor.script.saveFailed", ex.getMessage())
                );
            }
        }

        // Reload clean baseline from disk
        String keepKey = currentSelection != null ? currentSelection.selectionKey() : null;
        reloadFormatsFromDisk(keepKey);
    }

    public @NotNull DataExtractorSettingsState buildState(@Nullable DataExtractorSettingsState base) {
        DataExtractorSettingsState state = base != null ? base.copy() : new DataExtractorSettingsState();
        ExtractorConfigMode selectedMode = getSelectedMode();
        state.setConfigMode(selectedMode.name());
        state.setGroovyRuntimePath(blankToNull(groovyPathField.getText()));
        state.setCustomScriptDir(blankToNull(scriptDirField.getText()));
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

    private void reloadFormatsFromDisk(@Nullable String preferredSelectionKey) {
        ExtractorConfigMode mode = getSelectedMode();
        Path mybatisXDir = getEffectiveMybatisXDir();
        loadedMode = mode;

        // Load CSV formats from active file (materializes defaults for Standalone/Merged)
        List<CsvFormatSpec> loadedCsv = DataExtractorRegistry.listCsvFormats(mode, mybatisXDir);
        baselineCsvFormats.clear();
        workingCsvFormats.clear();
        for (CsvFormatSpec spec : loadedCsv) {
            baselineCsvFormats.add(spec.copy());
            workingCsvFormats.add(spec.copy());
        }

        // Load scripts from active directory(ies) (materializes default .groovy scripts)
        List<ExtractorDescriptor> descriptors = DataExtractorRegistry.listScriptExtractors(
            mode, mybatisXDir, blankToNull(groovyPathField.getText())
        );
        baselineScripts.clear();
        workingScripts.clear();
        deletedScriptPaths.clear();

        for (ExtractorDescriptor d : descriptors) {
            Path path = d.scriptPath();
            if (path == null || path.getFileName() == null) {
                continue;
            }
            String fileName = path.getFileName().toString();
            String key = DataExtractorRegistry.scriptMergeKey(fileName);
            String content = "";
            try {
                if (Files.isRegularFile(path)) {
                    content = Files.readString(path, StandardCharsets.UTF_8);
                }
            } catch (IOException ignored) {
            }
            boolean isGroovy = fileName.toLowerCase(Locale.ROOT).endsWith(".groovy");
            ScriptEntry entry = new ScriptEntry(key, fileName, d.source(), path, isGroovy, false, content);
            baselineScripts.put(key, entry.copy());
            workingScripts.put(key, entry);
        }

        rebuildFormatList(preferredSelectionKey);
    }

    private void rebuildFormatList(@Nullable String preferredSelectionKey) {
        loadingUi = true;
        try {
            formatListModel.clear();
            for (CsvFormatSpec spec : workingCsvFormats) {
                formatListModel.addElement(FormatItem.csv(spec));
            }

            List<ScriptEntry> sqlEntries = new ArrayList<>();
            List<ScriptEntry> otherEntries = new ArrayList<>();
            for (ScriptEntry entry : workingScripts.values()) {
                if (BundledExtractorCatalog.isSqlGroup(entry.fileName)) {
                    sqlEntries.add(entry);
                } else {
                    otherEntries.add(entry);
                }
            }
            sortScriptEntries(sqlEntries);
            sortScriptEntries(otherEntries);

            for (int i = 0; i < sqlEntries.size(); i++) {
                formatListModel.addElement(FormatItem.script(sqlEntries.get(i), i == 0 && !workingCsvFormats.isEmpty()));
            }
            for (int i = 0; i < otherEntries.size(); i++) {
                boolean boundary = i == 0 && (!workingCsvFormats.isEmpty() || !sqlEntries.isEmpty());
                formatListModel.addElement(FormatItem.script(otherEntries.get(i), boundary));
            }

            int toSelect = -1;
            if (preferredSelectionKey != null) {
                for (int i = 0; i < formatListModel.size(); i++) {
                    if (preferredSelectionKey.equals(formatListModel.get(i).selectionKey())) {
                        toSelect = i;
                        break;
                    }
                }
            }
            if (toSelect < 0 && !formatListModel.isEmpty()) {
                toSelect = 0;
            }
            if (toSelect >= 0) {
                formatList.setSelectedIndex(toSelect);
                currentSelection = formatListModel.get(toSelect);
            } else {
                currentSelection = null;
            }
        } finally {
            loadingUi = false;
        }
        loadSelectedItemIntoEditor();
    }

    private static void sortScriptEntries(@NotNull List<ScriptEntry> list) {
        list.sort((a, b) -> {
            BundledExtractorCatalog.BundledExtractorEntry ba = BundledExtractorCatalog.findByFileName(a.fileName);
            BundledExtractorCatalog.BundledExtractorEntry bb = BundledExtractorCatalog.findByFileName(b.fileName);
            int oa = ba != null ? ba.sortOrder() : Integer.MAX_VALUE;
            int ob = bb != null ? bb.sortOrder() : Integer.MAX_VALUE;
            if (oa != ob) {
                return Integer.compare(oa, ob);
            }
            return String.CASE_INSENSITIVE_ORDER.compare(a.fileName, b.fileName);
        });
    }

    private void loadSelectedItemIntoEditor() {
        scriptPreviewTimer.stop();
        loadingUi = true;
        try {
            if (currentSelection == null) {
                detailCardLayout.show(detailCardsPanel, CARD_EMPTY);
                updateSelectionHeaderAndButtons();
                return;
            }
            if (currentSelection.isCsv && currentSelection.csvSpec != null) {
                CsvFormatSpec spec = currentSelection.csvSpec;
                csvNameField.setText(spec.getName());
                csvValueSepField.setText(CsvFormatSpec.escapeControlChars(spec.getValueSeparator()));
                selectRecordSeparator(spec.getRecordSeparator());
                csvNullTextField.setText(spec.getNullText());
                csvQuotationCombo.setSelectedItem(spec.resolveQuotationPolicy());
                csvQuoteCharField.setText(spec.getQuoteChar());
                csvEscapeCombo.setSelectedItem(spec.resolveEscapeMethod());
                csvTrimWhitespaceCheck.setSelected(spec.isTrimWhitespace());
                csvFirstRowHeaderCheck.setSelected(spec.isFirstRowIsHeader());
                csvRowPrefixField.setText(CsvFormatSpec.escapeControlChars(spec.getRowPrefix()));
                csvRowSuffixField.setText(CsvFormatSpec.escapeControlChars(spec.getRowSuffix()));
                csvColPrefixField.setText(CsvFormatSpec.escapeControlChars(spec.getColumnPrefix()));
                csvColSuffixField.setText(CsvFormatSpec.escapeControlChars(spec.getColumnSuffix()));
                detailCardLayout.show(detailCardsPanel, CARD_CSV);
                updateCsvPreview(spec);
            } else if (currentSelection.scriptEntry != null) {
                ScriptEntry entry = currentSelection.scriptEntry;
                scriptEditorArea.setText(entry.content);
                scriptEditorArea.setCaretPosition(0);
                BundledExtractorCatalog.BundledExtractorEntry bundled = BundledExtractorCatalog.findByFileName(entry.fileName);
                if (bundled != null) {
                    scriptDescLabel.setText(MybatisXBundle.message(bundled.descriptionKey()));
                } else {
                    scriptDescLabel.setText(MybatisXBundle.message("settings.dataExtractor.script.customHint", entry.fileName));
                }
                detailCardLayout.show(detailCardsPanel, CARD_SCRIPT);
            }
        } finally {
            loadingUi = false;
        }
        updateSelectionHeaderAndButtons();
        if (currentSelection != null && !currentSelection.isCsv) {
            triggerScriptPreviewAsync();
        }
    }

    private void saveCurrentEditorIntoWorkingModel() {
        if (loadingUi || currentSelection == null) {
            return;
        }
        if (currentSelection.isCsv && currentSelection.csvSpec != null) {
            CsvFormatSpec spec = currentSelection.csvSpec;
            String trimmedName = csvNameField.getText().trim();
            if (!trimmedName.isEmpty()) {
                spec.setName(trimmedName);
            }
            spec.setValueSeparator(CsvFormatSpec.unescapeControlChars(csvValueSepField.getText()));
            RecordSeparatorItem rec = (RecordSeparatorItem) csvRecordSepCombo.getSelectedItem();
            if (rec != null) {
                spec.setRecordSeparator(rec.value());
            }
            spec.setNullText(csvNullTextField.getText());
            CsvFormatSpec.QuotationPolicy qp = (CsvFormatSpec.QuotationPolicy) csvQuotationCombo.getSelectedItem();
            if (qp != null) {
                spec.setQuotationPolicyEnum(qp);
            }
            spec.setQuoteChar(csvQuoteCharField.getText());
            CsvFormatSpec.EscapeMethod em = (CsvFormatSpec.EscapeMethod) csvEscapeCombo.getSelectedItem();
            if (em != null) {
                spec.setEscapeMethodEnum(em);
            }
            spec.setTrimWhitespace(csvTrimWhitespaceCheck.isSelected());
            spec.setFirstRowIsHeader(csvFirstRowHeaderCheck.isSelected());
            spec.setRowPrefix(CsvFormatSpec.unescapeControlChars(csvRowPrefixField.getText()));
            spec.setRowSuffix(CsvFormatSpec.unescapeControlChars(csvRowSuffixField.getText()));
            spec.setColumnPrefix(CsvFormatSpec.unescapeControlChars(csvColPrefixField.getText()));
            spec.setColumnSuffix(CsvFormatSpec.unescapeControlChars(csvColSuffixField.getText()));
        } else if (currentSelection.scriptEntry != null) {
            currentSelection.scriptEntry.content = scriptEditorArea.getText();
        }
    }

    private void onCsvFieldChanged() {
        if (loadingUi || currentSelection == null || !currentSelection.isCsv || currentSelection.csvSpec == null) {
            return;
        }
        saveCurrentEditorIntoWorkingModel();
        updateCsvPreview(currentSelection.csvSpec);
        formatList.repaint();
    }

    private void updateCsvPreview(@NotNull CsvFormatSpec spec) {
        String rendered = BuiltInResultFormatters.formatCsv(createPreviewSample(), spec);
        csvPreviewArea.setText(rendered);
        csvPreviewArea.setCaretPosition(0);
    }

    private void onScriptContentChanged() {
        if (loadingUi || currentSelection == null || currentSelection.isCsv || currentSelection.scriptEntry == null) {
            return;
        }
        currentSelection.scriptEntry.content = scriptEditorArea.getText();
        updateSelectionHeaderAndButtons();
        formatList.repaint();
        scriptPreviewTimer.restart();
    }

    private void triggerScriptPreviewAsync() {
        if (disposed || currentSelection == null || currentSelection.isCsv || currentSelection.scriptEntry == null) {
            return;
        }
        final ScriptEntry entry = currentSelection.scriptEntry;
        final String scriptText = entry.content;
        final String fileName = entry.fileName;
        final boolean isGroovy = entry.isGroovy;
        final String manualGroovyPath = blankToNull(groovyPathField.getText());
        final int gen = previewGeneration.incrementAndGet();

        scriptPreviewArea.setForeground(UIUtil.getContextHelpForeground());
        scriptPreviewArea.setText(MybatisXBundle.message("settings.dataExtractor.preview.running"));

        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            ResultSelectionData sample = createPreviewSample();
            String output;
            boolean isError = false;
            try {
                if (isGroovy) {
                    GroovyRuntimeLocator.GroovyRuntimeInfo runtime = GroovyRuntimeLocator.resolveGroovy(manualGroovyPath);
                    if (runtime.available()) {
                        output = ScriptExtractorRunner.runGroovyScriptText(
                            scriptText, fileName, sample, manualGroovyPath, null, TableKeyInfo.TOKEN_PRIMARY_KEY
                        );
                    } else if (BundledExtractorCatalog.matchesBundledContent(fileName, scriptText)) {
                        BundledExtractorCatalog.BundledExtractorEntry bundled = BundledExtractorCatalog.findByFileName(fileName);
                        output = bundled != null
                            ? DataExtractorEngine.extractBuiltInFallback(bundled.fallbackKind(), sample, TableKeyInfo.TOKEN_PRIMARY_KEY)
                            : "";
                    } else {
                        isError = true;
                        output = MybatisXBundle.message("sqlConvert.extractor.groovyUnavailable");
                    }
                } else {
                    output = ScriptExtractorRunner.runJsScriptText(scriptText, sample, null);
                }
            } catch (Exception ex) {
                isError = true;
                String msg = ex.getMessage() != null && !ex.getMessage().isBlank()
                    ? ex.getMessage()
                    : ex.getClass().getSimpleName();
                output = MybatisXBundle.message("settings.dataExtractor.preview.error", msg);
            }

            final String finalOut = output;
            final boolean finalErr = isError;
            ApplicationManager.getApplication().invokeLater(() -> {
                if (disposed || gen != previewGeneration.get()) {
                    return;
                }
                scriptPreviewArea.setForeground(finalErr ? ERROR_FG : UIUtil.getLabelForeground());
                scriptPreviewArea.setText(finalOut);
                scriptPreviewArea.setCaretPosition(0);
            }, ModalityState.any());
        });
    }

    private void showAddFormatMenu() {
        JPopupMenu popup = new JPopupMenu();
        JMenuItem addCsv = new JMenuItem(
            MybatisXBundle.message("settings.dataExtractor.formats.newCsv"),
            AllIcons.Nodes.DataTables
        );
        addCsv.addActionListener(e -> createNewCsvFormat());

        JMenuItem addScript = new JMenuItem(
            MybatisXBundle.message("settings.dataExtractor.formats.newGroovy"),
            AllIcons.Nodes.Function
        );
        addScript.addActionListener(e -> createNewGroovyScript());

        popup.add(addCsv);
        popup.add(addScript);
        popup.show(addFormatButton, 0, addFormatButton.getHeight());
    }

    private void createNewCsvFormat() {
        saveCurrentEditorIntoWorkingModel();
        CsvFormatSpec created = CsvFormatSpec.defaultCsv();
        created.setId("custom_" + UUID.randomUUID().toString().substring(0, 8));
        created.setName("Custom CSV " + (workingCsvFormats.size() + 1));
        workingCsvFormats.add(created);
        rebuildFormatList("csv:" + created.getId());
        csvNameField.requestFocusInWindow();
        csvNameField.selectAll();
    }

    private void createNewGroovyScript() {
        saveCurrentEditorIntoWorkingModel();
        String raw = Messages.showInputDialog(
            rootPanel,
            MybatisXBundle.message("settings.dataExtractor.script.newPrompt"),
            MybatisXBundle.message("settings.dataExtractor.formats.newGroovy"),
            Messages.getQuestionIcon(),
            "Custom-Format.txt.groovy",
            null
        );
        String fileName = normalizeNewScriptFileName(raw);
        if (fileName == null) {
            return;
        }
        String key = DataExtractorRegistry.scriptMergeKey(fileName);
        if (workingScripts.containsKey(key)) {
            Messages.showErrorDialog(
                rootPanel,
                MybatisXBundle.message("settings.dataExtractor.script.duplicateName", fileName),
                MybatisXBundle.message("settings.dataExtractor.displayName")
            );
            return;
        }
        ExtractorConfigMode mode = getSelectedMode();
        ExtractorDescriptor.Source source = mode == ExtractorConfigMode.SHARED_DATAGRIP
            ? ExtractorDescriptor.Source.DATAGRIP
            : ExtractorDescriptor.Source.MYBATISX;
        Path dir = mode == ExtractorConfigMode.SHARED_DATAGRIP
            ? DataGripExtractorPaths.getDataGripScriptDir()
            : getEffectiveMybatisXDir();
        Path filePath = dir.resolve(fileName);
        boolean isGroovy = fileName.toLowerCase(Locale.ROOT).endsWith(".groovy");
        String initialContent = isGroovy
            ? BundledExtractorCatalog.NEW_GROOVY_SCRIPT_TEMPLATE
            : "// DataGrip / MybatisX JS extractor\nROWS.forEach(function(row) { OUT.append(FORMATTER.format(row, COLUMNS[0]) + NEWLINE); });\n";
        ScriptEntry created = new ScriptEntry(key, fileName, source, filePath, isGroovy, true, initialContent);
        workingScripts.put(key, created);
        deletedScriptPaths.remove(filePath);
        rebuildFormatList("script:" + key);
        scriptEditorArea.requestFocusInWindow();
    }

    private void duplicateSelectedFormat() {
        if (currentSelection == null) {
            return;
        }
        saveCurrentEditorIntoWorkingModel();
        if (currentSelection.isCsv && currentSelection.csvSpec != null) {
            CsvFormatSpec copy = currentSelection.csvSpec.copy();
            copy.setId("custom_" + UUID.randomUUID().toString().substring(0, 8));
            copy.setName(copy.getName() + " Copy");
            workingCsvFormats.add(copy);
            rebuildFormatList("csv:" + copy.getId());
            return;
        }
        if (currentSelection.scriptEntry != null) {
            ScriptEntry orig = currentSelection.scriptEntry;
            String suggested = suggestCopyScriptFileName(orig.fileName);
            String raw = Messages.showInputDialog(
                rootPanel,
                MybatisXBundle.message("settings.dataExtractor.script.duplicatePrompt"),
                MybatisXBundle.message("settings.dataExtractor.formats.duplicate"),
                Messages.getQuestionIcon(),
                suggested,
                null
            );
            String fileName = normalizeNewScriptFileName(raw);
            if (fileName == null) {
                return;
            }
            String key = DataExtractorRegistry.scriptMergeKey(fileName);
            if (workingScripts.containsKey(key)) {
                Messages.showErrorDialog(
                    rootPanel,
                    MybatisXBundle.message("settings.dataExtractor.script.duplicateName", fileName),
                    MybatisXBundle.message("settings.dataExtractor.displayName")
                );
                return;
            }
            ExtractorConfigMode mode = getSelectedMode();
            ExtractorDescriptor.Source source = mode == ExtractorConfigMode.SHARED_DATAGRIP
                ? ExtractorDescriptor.Source.DATAGRIP
                : ExtractorDescriptor.Source.MYBATISX;
            Path dir = mode == ExtractorConfigMode.SHARED_DATAGRIP
                ? DataGripExtractorPaths.getDataGripScriptDir()
                : getEffectiveMybatisXDir();
            Path filePath = dir.resolve(fileName);
            boolean isGroovy = fileName.toLowerCase(Locale.ROOT).endsWith(".groovy");
            ScriptEntry copy = new ScriptEntry(key, fileName, source, filePath, isGroovy, true, orig.content);
            workingScripts.put(key, copy);
            deletedScriptPaths.remove(filePath);
            rebuildFormatList("script:" + key);
        }
    }

    private void removeSelectedFormat() {
        if (currentSelection == null) {
            return;
        }
        saveCurrentEditorIntoWorkingModel();
        if (currentSelection.isCsv && currentSelection.csvSpec != null) {
            if (workingCsvFormats.size() <= 1) {
                Messages.showInfoMessage(
                    rootPanel,
                    MybatisXBundle.message("settings.dataExtractor.csv.keepAtLeastOne"),
                    MybatisXBundle.message("settings.dataExtractor.displayName")
                );
                return;
            }
            int idx = formatList.getSelectedIndex();
            workingCsvFormats.remove(currentSelection.csvSpec);
            String nextKey = pickNeighborSelectionKey(idx);
            rebuildFormatList(nextKey);
            return;
        }
        if (currentSelection.scriptEntry != null) {
            ScriptEntry entry = currentSelection.scriptEntry;
            if (getSelectedMode() == ExtractorConfigMode.MERGED && entry.source == ExtractorDescriptor.Source.DATAGRIP && !entry.isNew) {
                Messages.showInfoMessage(
                    rootPanel,
                    MybatisXBundle.message("settings.dataExtractor.script.cannotDeleteDataGripInMerged"),
                    MybatisXBundle.message("settings.dataExtractor.displayName")
                );
                return;
            }
            int idx = formatList.getSelectedIndex();
            workingScripts.remove(entry.key);
            if (!entry.isNew && Files.exists(entry.filePath)) {
                deletedScriptPaths.add(entry.filePath);
            }
            String nextKey = pickNeighborSelectionKey(idx);
            rebuildFormatList(nextKey);
        }
    }

    private @Nullable String pickNeighborSelectionKey(int removedIdx) {
        if (formatListModel.size() <= 1) {
            return null;
        }
        int nextIdx = removedIdx + 1 < formatListModel.size() ? removedIdx + 1 : removedIdx - 1;
        return nextIdx >= 0 && nextIdx < formatListModel.size() ? formatListModel.get(nextIdx).selectionKey() : null;
    }

    private void showRestoreDefaultsMenu() {
        JPopupMenu popup = new JPopupMenu();
        if (currentSelection != null && !currentSelection.isCsv && currentSelection.scriptEntry != null) {
            BundledExtractorCatalog.BundledExtractorEntry bundled =
                BundledExtractorCatalog.findByFileName(currentSelection.scriptEntry.fileName);
            if (bundled != null) {
                JMenuItem restoreOne = new JMenuItem(
                    MybatisXBundle.message("settings.dataExtractor.restore.currentScript", bundled.fileName())
                );
                restoreOne.addActionListener(e -> restoreSelectedBundledScript());
                popup.add(restoreOne);
                popup.addSeparator();
            }
        }
        JMenuItem restoreMissingScripts = new JMenuItem(
            MybatisXBundle.message("settings.dataExtractor.restore.missingScripts")
        );
        restoreMissingScripts.addActionListener(e -> restoreMissingDefaultScripts());
        popup.add(restoreMissingScripts);

        JMenuItem restoreDefaultCsv = new JMenuItem(
            MybatisXBundle.message("settings.dataExtractor.restore.defaultCsv")
        );
        restoreDefaultCsv.addActionListener(e -> restoreDefaultCsvFormats());
        popup.add(restoreDefaultCsv);

        popup.show(restoreDefaultsButton, 0, restoreDefaultsButton.getHeight());
    }

    private void restoreSelectedBundledScript() {
        if (currentSelection == null || currentSelection.isCsv || currentSelection.scriptEntry == null) {
            return;
        }
        String content = BundledExtractorCatalog.loadBundledContent(currentSelection.scriptEntry.fileName);
        if (content == null || content.isEmpty()) {
            return;
        }
        currentSelection.scriptEntry.content = content;
        loadingUi = true;
        try {
            scriptEditorArea.setText(content);
            scriptEditorArea.setCaretPosition(0);
        } finally {
            loadingUi = false;
        }
        updateSelectionHeaderAndButtons();
        formatList.repaint();
        triggerScriptPreviewAsync();
    }

    private void restoreMissingDefaultScripts() {
        saveCurrentEditorIntoWorkingModel();
        ExtractorConfigMode mode = getSelectedMode();
        Path targetDir = mode == ExtractorConfigMode.SHARED_DATAGRIP
            ? DataGripExtractorPaths.getDataGripScriptDir()
            : getEffectiveMybatisXDir();
        ExtractorDescriptor.Source source = mode == ExtractorConfigMode.SHARED_DATAGRIP
            ? ExtractorDescriptor.Source.DATAGRIP
            : ExtractorDescriptor.Source.MYBATISX;
        int added = 0;
        for (BundledExtractorCatalog.BundledExtractorEntry bundled : BundledExtractorCatalog.listEntries()) {
            String key = bundled.mergeKey();
            if (workingScripts.containsKey(key)) {
                continue;
            }
            String content = BundledExtractorCatalog.loadBundledContent(bundled.fileName());
            if (content == null || content.isEmpty()) {
                continue;
            }
            Path path = targetDir.resolve(bundled.fileName());
            workingScripts.put(key, new ScriptEntry(key, bundled.fileName(), source, path, true, true, content));
            deletedScriptPaths.remove(path);
            added++;
        }
        if (added > 0) {
            rebuildFormatList(currentSelection != null ? currentSelection.selectionKey() : null);
        }
    }

    private void restoreDefaultCsvFormats() {
        saveCurrentEditorIntoWorkingModel();
        Map<String, CsvFormatSpec> byId = new LinkedHashMap<>();
        for (CsvFormatSpec def : CsvFormatSpec.builtInDefaults()) {
            byId.put(def.getId().toLowerCase(Locale.ROOT), def.copy());
        }
        for (CsvFormatSpec existing : workingCsvFormats) {
            String idKey = existing.getId().toLowerCase(Locale.ROOT);
            if (!byId.containsKey(idKey)) {
                byId.put(idKey, existing.copy());
            }
        }
        workingCsvFormats.clear();
        workingCsvFormats.addAll(byId.values());
        rebuildFormatList(currentSelection != null ? currentSelection.selectionKey() : "csv:" + CsvFormatSpec.ID_CSV);
    }

    private void onRefreshClicked() {
        if (hasUnsavedFormatEdits()) {
            int answer = Messages.showYesNoDialog(
                rootPanel,
                MybatisXBundle.message("settings.dataExtractor.confirmRefreshDiscard"),
                MybatisXBundle.message("settings.dataExtractor.displayName"),
                Messages.getQuestionIcon()
            );
            if (answer != Messages.YES) {
                return;
            }
        }
        reloadFormatsFromDisk(currentSelection != null ? currentSelection.selectionKey() : null);
    }

    private void openSelectedFileInEditor() {
        if (currentSelection == null) {
            return;
        }
        saveCurrentEditorIntoWorkingModel();
        Path targetPath = ensureSelectedFileOnDiskBeforeExternalOpen();
        if (targetPath == null) {
            return;
        }
        Project project = resolveActiveProject();
        if (project == null) {
            DataExtractorRegistry.revealFileInDirectory(targetPath);
            return;
        }
        VirtualFile vf = LocalFileSystem.getInstance().refreshAndFindFileByIoFile(targetPath.toFile());
        if (vf != null) {
            FileEditorManager.getInstance(project).openFile(vf, true);
        } else {
            DataExtractorRegistry.revealFileInDirectory(targetPath);
        }
    }

    private void revealSelectedFileInFolder() {
        if (currentSelection == null) {
            return;
        }
        saveCurrentEditorIntoWorkingModel();
        Path targetPath = resolveTargetPathForSelection(currentSelection);
        if (targetPath == null) {
            return;
        }
        if (!Files.exists(targetPath)) {
            if (currentSelection.isCsv) {
                try {
                    DataExtractorRegistry.saveCsvFormats(getSelectedMode(), getEffectiveMybatisXDir(), workingCsvFormats);
                    syncCsvBaseline();
                } catch (IOException ignored) {
                }
            } else if (currentSelection.scriptEntry != null && currentSelection.scriptEntry.isNew) {
                Path parent = targetPath.getParent();
                if (parent != null) {
                    DataExtractorRegistry.openScriptDirectory(parent);
                    return;
                }
            }
        }
        DataExtractorRegistry.revealFileInDirectory(targetPath);
    }

    private @Nullable Path ensureSelectedFileOnDiskBeforeExternalOpen() {
        if (currentSelection == null) {
            return null;
        }
        ExtractorConfigMode mode = getSelectedMode();
        Path mybatisXDir = getEffectiveMybatisXDir();
        if (currentSelection.isCsv) {
            Path xmlPath = DataExtractorRegistry.getActiveCsvFormatsXml(mode, mybatisXDir);
            boolean needSave = isCsvModified() || !Files.exists(xmlPath);
            if (needSave && isCsvModified()) {
                int ans = Messages.showYesNoCancelDialog(
                    rootPanel,
                    MybatisXBundle.message("settings.dataExtractor.saveBeforeOpenPrompt"),
                    MybatisXBundle.message("settings.dataExtractor.displayName"),
                    Messages.getQuestionIcon()
                );
                if (ans == Messages.CANCEL) {
                    return null;
                }
                if (ans == Messages.YES) {
                    try {
                        DataExtractorRegistry.saveCsvFormats(mode, mybatisXDir, workingCsvFormats);
                        syncCsvBaseline();
                        formatList.repaint();
                    } catch (IOException ex) {
                        Messages.showErrorDialog(
                            rootPanel,
                            MybatisXBundle.message("sqlConvert.csvDialog.saveFailed", ex.getMessage()),
                            MybatisXBundle.message("settings.dataExtractor.displayName")
                        );
                        return null;
                    }
                }
            } else if (!Files.exists(xmlPath)) {
                try {
                    DataExtractorRegistry.saveCsvFormats(mode, mybatisXDir, workingCsvFormats);
                    syncCsvBaseline();
                } catch (IOException ex) {
                    Messages.showErrorDialog(
                        rootPanel,
                        MybatisXBundle.message("sqlConvert.csvDialog.saveFailed", ex.getMessage()),
                        MybatisXBundle.message("settings.dataExtractor.displayName")
                    );
                    return null;
                }
            }
            return xmlPath;
        }

        ScriptEntry entry = currentSelection.scriptEntry;
        if (entry == null) {
            return null;
        }
        Path targetPath = resolveWritePathForScript(entry, mode, mybatisXDir);
        boolean scriptDirty = isScriptEntryDirty(entry);
        if (scriptDirty || !Files.exists(targetPath)) {
            int ans = Messages.showYesNoCancelDialog(
                rootPanel,
                MybatisXBundle.message("settings.dataExtractor.saveBeforeOpenPrompt"),
                MybatisXBundle.message("settings.dataExtractor.displayName"),
                Messages.getQuestionIcon()
            );
            if (ans == Messages.CANCEL) {
                return null;
            }
            if (ans == Messages.YES) {
                try {
                    Path parent = targetPath.getParent();
                    if (parent != null) {
                        Files.createDirectories(parent);
                    }
                    Files.writeString(targetPath, entry.content, StandardCharsets.UTF_8);
                    DataExtractorRegistry.refreshVfsPath(targetPath);
                    ExtractorDescriptor.Source savedSource =
                        targetPath.toAbsolutePath().normalize().startsWith(DataGripExtractorPaths.getDataGripScriptDir().toAbsolutePath().normalize())
                            ? ExtractorDescriptor.Source.DATAGRIP
                            : ExtractorDescriptor.Source.MYBATISX;
                    ScriptEntry saved = new ScriptEntry(entry.key, entry.fileName, savedSource, targetPath, entry.isGroovy, false, entry.content);
                    workingScripts.put(entry.key, saved);
                    baselineScripts.put(entry.key, saved.copy());
                    deletedScriptPaths.remove(targetPath);
                    rebuildFormatList("script:" + entry.key);
                } catch (IOException ex) {
                    Messages.showErrorDialog(
                        rootPanel,
                        MybatisXBundle.message("settings.dataExtractor.script.saveFailed", ex.getMessage()),
                        MybatisXBundle.message("settings.dataExtractor.displayName")
                    );
                    return null;
                }
            } else if (!Files.exists(entry.filePath)) {
                return null;
            } else {
                return entry.filePath;
            }
        }
        return targetPath;
    }

    private void syncCsvBaseline() {
        baselineCsvFormats.clear();
        for (CsvFormatSpec spec : workingCsvFormats) {
            baselineCsvFormats.add(spec.copy());
        }
    }

    private void updateSelectionHeaderAndButtons() {
        boolean hasSelection = currentSelection != null;
        duplicateFormatButton.setEnabled(cascadeEnabled && hasSelection);
        removeFormatButton.setEnabled(cascadeEnabled && hasSelection);
        openInEditorButton.setEnabled(cascadeEnabled && hasSelection);
        revealInFolderButton.setEnabled(cascadeEnabled && hasSelection);

        if (!hasSelection) {
            filePathLabel.setText("");
            filePathLabel.setToolTipText(null);
            restoreScriptButton.setVisible(false);
            return;
        }

        Path path = resolveTargetPathForSelection(currentSelection);
        String sourceTag = resolveSourceTagForSelection(currentSelection);
        if (path != null) {
            String full = path.toString();
            filePathLabel.setText(sourceTag + " · " + abbreviatePath(full));
            filePathLabel.setToolTipText(full);
        } else {
            filePathLabel.setText(sourceTag);
            filePathLabel.setToolTipText(null);
        }

        if (!currentSelection.isCsv && currentSelection.scriptEntry != null) {
            ScriptEntry entry = currentSelection.scriptEntry;
            BundledExtractorCatalog.BundledExtractorEntry bundled = BundledExtractorCatalog.findByFileName(entry.fileName);
            boolean isBundled = bundled != null;
            restoreScriptButton.setVisible(isBundled);
            restoreScriptButton.setEnabled(cascadeEnabled && isBundled && !BundledExtractorCatalog.matchesBundledContent(entry.fileName, entry.content));
        } else {
            restoreScriptButton.setVisible(false);
        }
    }

    private @Nullable Path resolveTargetPathForSelection(@NotNull FormatItem item) {
        ExtractorConfigMode mode = getSelectedMode();
        Path mybatisXDir = getEffectiveMybatisXDir();
        if (item.isCsv) {
            return DataExtractorRegistry.getActiveCsvFormatsXml(mode, mybatisXDir);
        }
        if (item.scriptEntry != null) {
            return isScriptEntryDirty(item.scriptEntry)
                ? resolveWritePathForScript(item.scriptEntry, mode, mybatisXDir)
                : item.scriptEntry.filePath;
        }
        return null;
    }

    private @NotNull Path resolveWritePathForScript(@NotNull ScriptEntry entry,
                                                    @NotNull ExtractorConfigMode mode,
                                                    @NotNull Path mybatisXDir) {
        // In MERGED mode, editing a DataGrip script writes an override copy into MybatisX dir
        // so DataGrip's original file remains untouched.
        if (mode == ExtractorConfigMode.MERGED && entry.source == ExtractorDescriptor.Source.DATAGRIP) {
            return mybatisXDir.resolve(entry.fileName);
        }
        return entry.filePath;
    }

    private @NotNull String resolveSourceTagForSelection(@NotNull FormatItem item) {
        ExtractorConfigMode mode = getSelectedMode();
        if (item.isCsv) {
            return mode == ExtractorConfigMode.SHARED_DATAGRIP ? "DataGrip" : "MybatisX";
        }
        if (item.scriptEntry != null) {
            return item.scriptEntry.source == ExtractorDescriptor.Source.DATAGRIP ? "DataGrip" : "MybatisX";
        }
        return "";
    }

    private boolean hasUnsavedFormatEdits() {
        return isCsvModified() || isScriptsModified();
    }

    private boolean isCsvModified() {
        return !workingCsvFormats.equals(baselineCsvFormats);
    }

    private boolean isScriptsModified() {
        if (!deletedScriptPaths.isEmpty()) {
            return true;
        }
        if (workingScripts.size() != baselineScripts.size()) {
            return true;
        }
        for (ScriptEntry entry : workingScripts.values()) {
            if (isScriptEntryDirty(entry)) {
                return true;
            }
        }
        return false;
    }

    private boolean isScriptEntryDirty(@NotNull ScriptEntry entry) {
        if (entry.isNew) {
            return true;
        }
        ScriptEntry base = baselineScripts.get(entry.key);
        return base == null || !Objects.equals(base.content, entry.content);
    }

    private boolean isCsvSpecDirty(@NotNull CsvFormatSpec spec) {
        for (CsvFormatSpec base : baselineCsvFormats) {
            if (base.getId().equals(spec.getId())) {
                return !base.equals(spec);
            }
        }
        return true;
    }

    private @NotNull ExtractorConfigMode getSelectedMode() {
        ExtractorConfigMode mode = (ExtractorConfigMode) modeCombo.getSelectedItem();
        if (mode != null) {
            return mode;
        }
        return databasePluginAvailable ? ExtractorConfigMode.SHARED_DATAGRIP : ExtractorConfigMode.MYBATISX_STANDALONE;
    }

    private @NotNull Path getEffectiveMybatisXDir() {
        return DataGripExtractorPaths.getMybatisXScriptDir(scriptDirField.getText());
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
        openDataGripDirButton.setEnabled(cascadeEnabled && (databasePluginAvailable || Files.isDirectory(DataGripExtractorPaths.getDataGripScriptDir())));
    }

    private void selectRecordSeparator(@NotNull String raw) {
        for (int i = 0; i < csvRecordSepCombo.getItemCount(); i++) {
            if (csvRecordSepCombo.getItemAt(i).value().equals(raw)) {
                csvRecordSepCombo.setSelectedIndex(i);
                return;
            }
        }
        csvRecordSepCombo.setSelectedIndex(0);
    }

    private void refreshRuntimeStatusAsync(@Nullable String manualPath) {
        groovyStatusLabel.setForeground(UIUtil.getContextHelpForeground());
        groovyStatusLabel.setText(MybatisXBundle.message("settings.dataExtractor.groovy.detecting"));
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            GroovyRuntimeLocator.GroovyRuntimeInfo groovy = GroovyRuntimeLocator.resolveGroovy(manualPath);
            GroovyRuntimeLocator.JsRuntimeInfo js = GroovyRuntimeLocator.detectJavaScriptEngine();
            ApplicationManager.getApplication().invokeLater(() -> {
                if (disposed) {
                    return;
                }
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
                    if (disposed) {
                        return;
                    }
                    testGroovyButton.setEnabled(cascadeEnabled);
                    groovyStatusLabel.setForeground(SUCCESS_FG);
                    groovyStatusLabel.setText(MybatisXBundle.message("settings.dataExtractor.groovy.testSuccess", result));
                }, ModalityState.any());
            } catch (Exception ex) {
                ApplicationManager.getApplication().invokeLater(() -> {
                    if (disposed) {
                        return;
                    }
                    testGroovyButton.setEnabled(cascadeEnabled);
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

    private @Nullable Project resolveActiveProject() {
        try {
            Project project = CommonDataKeys.PROJECT.getData(DataManager.getInstance().getDataContext(rootPanel));
            if (project != null && !project.isDisposed()) {
                return project;
            }
            for (Project open : ProjectManager.getInstance().getOpenProjects()) {
                if (!open.isDisposed()) {
                    return open;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static @Nullable String normalizeNewScriptFileName(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.contains("..") || trimmed.contains("/") || trimmed.contains("\\")) {
            return null;
        }
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (!lower.endsWith(".groovy") && !lower.endsWith(".js")) {
            trimmed = trimmed + ".groovy";
        }
        return trimmed;
    }

    private static @NotNull String suggestCopyScriptFileName(@NotNull String orig) {
        int dot = orig.indexOf('.');
        if (dot > 0) {
            return orig.substring(0, dot) + "-Copy" + orig.substring(dot);
        }
        return orig + "-Copy.groovy";
    }

    private static @NotNull String abbreviatePath(@NotNull String full) {
        if (full.length() <= 68) {
            return full;
        }
        return "..." + full.substring(full.length() - 65);
    }

    private static @NotNull JButton createIconButton(@NotNull Icon icon) {
        JButton btn = new JButton(icon);
        btn.setFocusable(false);
        btn.setPreferredSize(JBUI.size(26, 26));
        return btn;
    }

    private static @NotNull ResultSelectionData createPreviewSample() {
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

    private final class FormatListCellRenderer extends ColoredListCellRenderer<FormatItem> {
        @Override
        protected void customizeCellRenderer(@NotNull JList<? extends FormatItem> list,
                                             FormatItem value,
                                             int index,
                                             boolean selected,
                                             boolean hasFocus) {
            if (value == null) {
                return;
            }
            if (value.sectionBoundary) {
                setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(1, 0, 0, 0, JBColor.border()),
                    JBUI.Borders.empty(3, 6, 2, 6)
                ));
            } else {
                setBorder(JBUI.Borders.empty(2, 6));
            }
            if (value.isCsv && value.csvSpec != null) {
                setIcon(AllIcons.Nodes.DataTables);
                String name = DataExtractorRegistry.localizedCsvDisplayName(value.csvSpec);
                boolean dirty = isCsvSpecDirty(value.csvSpec);
                append(name, dirty ? SimpleTextAttributes.REGULAR_BOLD_ATTRIBUTES : SimpleTextAttributes.REGULAR_ATTRIBUTES);
                append(dirty ? "  CSV *" : "  CSV", SimpleTextAttributes.GRAYED_ATTRIBUTES);
            } else if (value.scriptEntry != null) {
                ScriptEntry entry = value.scriptEntry;
                boolean isSql = BundledExtractorCatalog.isSqlGroup(entry.fileName);
                setIcon(isSql ? AllIcons.Nodes.Console : AllIcons.Nodes.Function);
                BundledExtractorCatalog.BundledExtractorEntry bundled = BundledExtractorCatalog.findByFileName(entry.fileName);
                String display = bundled != null
                    ? MybatisXBundle.message(bundled.displayNameKey())
                    : DataExtractorRegistry.stripScriptExtensions(entry.fileName);
                boolean dirty = isScriptEntryDirty(entry);
                append(display, dirty ? SimpleTextAttributes.REGULAR_BOLD_ATTRIBUTES : SimpleTextAttributes.REGULAR_ATTRIBUTES);
                StringBuilder meta = new StringBuilder("  ");
                meta.append(entry.fileName);
                if (entry.source == ExtractorDescriptor.Source.DATAGRIP) {
                    meta.append(" [DataGrip]");
                }
                if (dirty) {
                    meta.append(" *");
                }
                append(meta.toString(), SimpleTextAttributes.GRAYED_ATTRIBUTES);
            }
        }
    }

    private static final class SimpleDocumentListener implements DocumentListener {
        private final Runnable onChange;

        SimpleDocumentListener(@NotNull Runnable onChange) {
            this.onChange = onChange;
        }

        @Override
        public void insertUpdate(DocumentEvent e) {
            onChange.run();
        }

        @Override
        public void removeUpdate(DocumentEvent e) {
            onChange.run();
        }

        @Override
        public void changedUpdate(DocumentEvent e) {
            onChange.run();
        }
    }
}
