package com.baomidou.plugin.idea.mybatisx.sqlconvert.ui;

import com.baomidou.plugin.idea.mybatisx.datasource.model.DataSourceProviderMode;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.MybatisXDataSourceState;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.ProjectMapperDataSourceService;
import com.baomidou.plugin.idea.mybatisx.datasource.ui.DataSourceManagerDialog;
import com.baomidou.plugin.idea.mybatisx.format.SqlFormatterProjectResolver;
import com.baomidou.plugin.idea.mybatisx.format.config.SqlFormatterConfig;
import com.baomidou.plugin.idea.mybatisx.format.dialect.BuiltInDialects;
import com.baomidou.plugin.idea.mybatisx.format.dialect.DbVersion;
import com.baomidou.plugin.idea.mybatisx.format.dialect.DialectRegistry;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlDialect;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlKeywordVersionRegistry;
import com.baomidou.plugin.idea.mybatisx.highlight.MyBatisXSqlFileType;
import com.baomidou.plugin.idea.mybatisx.highlight.MyBatisXSqlSyntaxHighlighter;
import com.baomidou.plugin.idea.mybatisx.highlight.SqlLanguageResolver;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.setting.DataSourceQueryConfigurable;
import com.baomidou.plugin.idea.mybatisx.setting.ExcelExportConfigurable;
import com.baomidou.plugin.idea.mybatisx.setting.ExcelExportDefaultScope;
import com.baomidou.plugin.idea.mybatisx.setting.ExcelExportHeaderMode;
import com.baomidou.plugin.idea.mybatisx.setting.ExcelExportSettingsState;
import com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.SqlCompletionContextAnalyzer;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.SqlPreviewCompletionContext;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.ColumnCommentLookupResult;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.DataSourceDescriptor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.SchemaDescriptor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.SqlExecutionOutcome;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.SqlExecutionRequest;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.TableColumnLookup;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.engine.MiniJsonParser;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.DataExtractorEngine;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.ExcelColumnHeaderResolver;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.ExtractorDescriptor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.ResultColumnMeta;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.ResultExcelExporter;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.ResultSelectionData;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.engine.MybatisXmlSqlConverter;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.engine.SqlExecutionSafetyClassifier;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.engine.SqlVariableExtractor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.ide.SqlVariableSessionStore;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.DataSourceRanker;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.XmlDataSourceContext;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.XmlDataSourceContextResolver;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.LogicDeleteMode;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlConversionResult;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlFormatStyle;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlStatementSource;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableSpec;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableType;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableValue;
import com.baomidou.plugin.idea.mybatisx.ui.HelpTutorialButton;
import com.intellij.codeInsight.AutoPopupController;
import com.intellij.icons.AllIcons;
import com.intellij.ide.actions.RevealFileAction;
import com.intellij.notification.Notification;
import com.intellij.notification.NotificationAction;
import com.intellij.notification.NotificationGroup;
import com.intellij.notification.NotificationGroupManager;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.KeepPopupOnPerform;
import com.intellij.openapi.actionSystem.Presentation;
import com.intellij.openapi.actionSystem.Separator;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.editor.EditorSettings;
import com.intellij.openapi.editor.ScrollType;
import com.intellij.openapi.editor.colors.EditorColorsManager;
import com.intellij.openapi.editor.colors.EditorColorsScheme;
import com.intellij.openapi.editor.event.DocumentEvent;
import com.intellij.openapi.editor.event.DocumentListener;
import com.intellij.openapi.editor.ex.EditorEx;
import com.intellij.openapi.editor.ex.util.LexerEditorHighlighter;
import com.intellij.openapi.fileChooser.FileChooserFactory;
import com.intellij.openapi.fileChooser.FileSaverDescriptor;
import com.intellij.openapi.fileChooser.FileSaverDialog;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.options.ShowSettingsUtil;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.DumbAwareToggleAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.MessageDialogBuilder;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.util.text.StringUtilRt;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileWrapper;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiFileFactory;
import com.intellij.ui.JBColor;
import com.intellij.ui.OnePixelSplitter;
import com.intellij.ui.SimpleListCellRenderer;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBOptionButton;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextArea;
import com.intellij.ui.components.JBTextField;
import com.intellij.ui.table.JBTable;
import com.intellij.util.LocalTimeCounter;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.AbstractAction;
import javax.swing.AbstractCellEditor;
import javax.swing.Action;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultCellEditor;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTable;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.Timer;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableCellEditor;
import javax.swing.table.TableColumn;
import javax.swing.table.TableColumnModel;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EventObject;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Interactive dialog for converting MyBatis Mapper XML statements into executable SQL:
 * <ul>
 *   <li>Live variable editor (enable/null toggle, type selector, live keystroke updates, JSON bulk import)</li>
 *   <li>Syntax-highlighted SQL preview with optional MyBatisX formatting and auto-inferred dialect</li>
 *   <li>IntelliJ IDEA Ultimate (when {@code com.intellij.database} is available): select configured DataSource &amp; Schema,
 *       execute SQL asynchronously with inline ResultSet grid / affected row count / error viewer, or open in Database Console</li>
 *   <li>IntelliJ IDEA Community (without Database plugin): graceful adaptation focusing on one-click SQL copy</li>
 * </ul>
 * <p>
 * IMPORTANT: Contains ZERO {@code com.intellij.database.*} imports.
 */
public final class ConvertXmlToSqlDialog extends DialogWrapper {

    private static final String DIMENSION_KEY = "com.baomidou.plugin.idea.mybatisx.sqlconvert.ConvertXmlToSqlDialog";
    private static final int COL_ENABLED = 0;
    private static final int COL_NAME = 1;
    private static final int COL_TYPE = 2;
    private static final int COL_VALUE = 3;

    private static final Integer[] MAX_ROWS_OPTIONS = {100, 200, 500, 1000, 0};
    private static final String CARD_TABLE = "TABLE";
    private static final String CARD_MESSAGE = "MESSAGE";

    private static final Color WARNING_FG = new JBColor(new Color(0x9A6700), new Color(0xE3B341));
    private static final Color SUCCESS_FG = new JBColor(new Color(0x1A7F37), new Color(0x57AB5A));
    private static final Color ERROR_FG = new JBColor(new Color(0xCF222E), new Color(0xF85149));
    private static final Color BANNER_BG = new JBColor(new Color(0xF0F6FC), new Color(0x232B36));
    private static final Color WARN_BANNER_BG = new JBColor(new Color(0xFFF8C5), new Color(0x3B2F14));

    private final Project project;
    private SqlStatementSource source;
    private final @Nullable VirtualFile sourceFile;
    private final @Nullable SqlExecutionBridge dbBridge;
    private final List<SqlVariableSpec> variableSpecs;
    private final Map<String, SqlVariableValue> variableValues;
    private final SqlFormatterConfig formatterConfig;
    private final DialectRegistry dialectRegistry;

    // Timers & execution coordination
    private final Timer regenerateDebounceTimer;
    private final Timer copyFeedbackTimer;
    private final AtomicLong executionSeq = new AtomicLong(0);
    private final AtomicReference<Runnable> activeCancelHook = new AtomicReference<>();
    private boolean disposed;
    private boolean updatingSqlProgrammatically;
    private boolean manuallyEdited;
    private boolean skipDmlConfirmInDialog;
    private boolean sqlRunning;
    private @Nullable SqlConversionResult lastConversionResult;
    private @Nullable SqlExecutionRequest lastExecutedRequest;
    private @Nullable SqlExecutionOutcome lastExecutionOutcome;
    private final Map<String, Map<String, String>> cachedTableComments = new LinkedHashMap<>();
    private final @Nullable Runnable excelExportSettingsListener;
    private final @Nullable Runnable dataSourceStateListener;

    // Execution DB toolbar components (adapts to DataSourceProviderMode: DATAGRIP / MYBATISX / NONE)
    private @Nullable JPanel dataSourceBar;
    private @Nullable JPanel disabledProviderBanner;
    private @Nullable DataSourceTreeSelector dataSourceSelector;
    private @Nullable ComboBox<SchemaDescriptor> schemaCombo;
    private @Nullable JBLabel maxRowsLabel;
    private @Nullable ComboBox<Integer> maxRowsCombo;
    private @Nullable JButton refreshDsButton;
    private @Nullable JButton manageDsButton;
    private @Nullable JButton executeButton;
    private @Nullable JButton stopButton;
    private @Nullable JButton openConsoleButton;
    private @Nullable JPanel noDataSourceBanner;
    private @Nullable JBLabel emptyDsLabel;
    private @Nullable ActionLink configureDsLink;
    private @Nullable JBLabel shortcutHintLabel;
    private boolean updatingDataSourceCombos;
    private int lastAppliedLimitDefault;
    private final java.util.Set<String> autoSyncedDsIds = new java.util.HashSet<>();
    private @Nullable XmlDataSourceContext dataSourceContext;
    private @Nullable DataSourceRanker.RankResult lastRankResult;

    // Variables table
    private final VariableTableModel variableTableModel;
    private final JBTable variableTable;

    // SQL preview editor
    private final ComboBox<SqlFormatStyle> formatStyleCombo;
    private final @Nullable ComboBox<LogicDeleteMode> logicDeleteModeCombo;
    private final JPanel extractionWarningBanner;
    private final JBLabel extractionWarningLabel;
    private String inferredDialectName;
    private @Nullable String inferredDatabaseVersion;
    private final JButton reformatSqlButton;
    private final JBLabel manualEditBadge;
    private final ActionLink resetSqlLink;
    private final @Nullable EditorEx sqlEditor;
    private final @Nullable JBTextArea fallbackSqlArea;
    private final SqlPreviewCompletionContext completionContext;
    private final JBLabel sqlStatusLabel;
    private final JBLabel sqlWarningLabel;
    private boolean updatingFormatControls;

    // Collapsible execution result panel (Ultimate only)
    private final OnePixelSplitter verticalSplitter;
    private @Nullable JPanel resultPanel;
    private @Nullable JBLabel resultStatusLabel;
    private @Nullable JBLabel resultSelectionSummaryLabel;
    private @Nullable ExtractorSelectorButton extractorSelectorButton;
    private @Nullable CardLayout resultCardLayout;
    private @Nullable JPanel resultCardsPanel;
    private @Nullable ResultTablePanel resultTablePanel;
    private @Nullable JBTextArea resultMessageArea;

    // Bottom copy / export actions & feedback
    private final JBLabel copyFeedbackLabel = new JBLabel();
    private @Nullable Action exportExcelMainAction;
    private final @Nullable JBOptionButton exportExcelOptionButton;
    private final Action copySqlAction;
    private final Action copySingleLineAction;
    private final Action copyParameterizedAction;
    private final JBOptionButton copyOptionButton;

    public ConvertXmlToSqlDialog(@NotNull Project project,
                                 @NotNull SqlStatementSource source,
                                 @Nullable VirtualFile sourceFile) {
        super(project, true, IdeModalityType.MODELESS);
        this.project = project;
        this.source = source;
        this.sourceFile = sourceFile;
        this.dbBridge = SqlExecutionBridge.getInstance(project);

        SqlFormatterProjectResolver.ResolveResult resolvedFormatter =
            SqlFormatterProjectResolver.resolve(project, sourceFile);
        this.formatterConfig = resolvedFormatter.getConfig();
        this.dialectRegistry = resolvedFormatter.getFacade().getDialectRegistry();

        this.variableSpecs = SqlVariableExtractor.extract(source);
        int initialMaxRows = SqlVariableSessionStore.getMaxRows(project);
        this.lastAppliedLimitDefault = SqlVariableSpec.resolveEffectiveLimitDefault(initialMaxRows);
        Map<String, SqlVariableValue> previous = SqlVariableSessionStore.loadVariables(project, source.getStatementKey());
        this.variableValues = SqlVariableExtractor.buildInitialValues(variableSpecs, previous, initialMaxRows);

        this.regenerateDebounceTimer = new Timer(45, e -> regenerateSql(false));
        this.regenerateDebounceTimer.setRepeats(false);

        this.copyFeedbackTimer = new Timer(2500, e -> {
            copyFeedbackLabel.setText("");
            copyFeedbackLabel.setToolTipText(null);
        });
        this.copyFeedbackTimer.setRepeats(false);

        this.variableTableModel = new VariableTableModel();
        this.variableTable = createVariableTable();

        this.formatStyleCombo = createFormatStyleCombo();
        this.logicDeleteModeCombo = source.supportsLogicDeleteSwitching() ? createLogicDeleteModeCombo() : null;
        this.extractionWarningLabel = new JBLabel();
        this.extractionWarningLabel.setFont(JBUI.Fonts.smallFont());
        this.extractionWarningLabel.setForeground(WARNING_FG);
        this.extractionWarningLabel.setIcon(AllIcons.General.Warning);
        this.extractionWarningBanner = new JPanel(new BorderLayout(JBUI.scale(6), 0));
        this.extractionWarningBanner.setBackground(WARN_BANNER_BG);
        this.extractionWarningBanner.setBorder(JBUI.Borders.compound(
            JBUI.Borders.customLine(JBColor.border()),
            JBUI.Borders.empty(4, 8)
        ));
        this.extractionWarningBanner.add(this.extractionWarningLabel, BorderLayout.CENTER);
        updateExtractionWarningBanner();
        this.inferredDialectName = resolveDefaultDialectName();
        this.reformatSqlButton = new JButton(MybatisXBundle.message("sqlConvert.button.reformat"), AllIcons.Actions.PrettyPrint);
        this.reformatSqlButton.setToolTipText(MybatisXBundle.message("sqlConvert.tooltip.reformat"));
        this.reformatSqlButton.addActionListener(e -> onReformatSqlClicked());
        this.manualEditBadge = new JBLabel(MybatisXBundle.message("sqlConvert.badge.manuallyEdited"));
        this.manualEditBadge.setForeground(WARNING_FG);
        this.manualEditBadge.setFont(JBUI.Fonts.smallFont());
        this.manualEditBadge.setVisible(false);

        this.resetSqlLink = new ActionLink(MybatisXBundle.message("sqlConvert.link.resetSql"), (ActionListener) e -> {
            manuallyEdited = false;
            updateManualEditBadge();
            regenerateSql(true);
        });
        this.resetSqlLink.setFont(JBUI.Fonts.smallFont());
        this.resetSqlLink.setVisible(false);

        this.completionContext = new SqlPreviewCompletionContext(
            this.dbBridge,
            this::resolveEffectiveDialect,
            () -> this.formatterConfig.resolve().getKeywordCase()
        );

        EditorEx createdEditor = createSqlEditor();
        if (createdEditor != null) {
            this.sqlEditor = createdEditor;
            this.fallbackSqlArea = null;
        } else {
            this.sqlEditor = null;
            this.fallbackSqlArea = new JBTextArea();
            this.fallbackSqlArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, UIUtil.getLabelFont().getSize()));
        }
        this.sqlStatusLabel = new JBLabel();
        this.sqlStatusLabel.setFont(JBUI.Fonts.smallFont());
        this.sqlStatusLabel.setForeground(UIUtil.getContextHelpForeground());

        this.sqlWarningLabel = new JBLabel();
        this.sqlWarningLabel.setFont(JBUI.Fonts.smallFont());
        this.sqlWarningLabel.setForeground(WARNING_FG);
        this.sqlWarningLabel.setIcon(AllIcons.General.Warning);
        this.sqlWarningLabel.setVisible(false);

        this.verticalSplitter = new OnePixelSplitter(true, 0.62f);

        if (dbBridge != null) {
            ExcelExportDefaultScope initialScope = MybatisXSettings.getInstance().getExcelExport().resolveDefaultScope();
            this.exportExcelMainAction = createExcelMainAction(initialScope);
            this.exportExcelOptionButton = new JBOptionButton(exportExcelMainAction, null);
            this.exportExcelOptionButton.setAddSeparator(false);
            this.exportExcelOptionButton.setOptions(buildExcelExportOptionActions());
            this.exportExcelOptionButton.setOptionTooltipText(
                MybatisXBundle.message("sqlConvert.tooltip.exportExcelDropdown")
            );
            updateExportExcelState();
            this.excelExportSettingsListener = () -> ApplicationManager.getApplication().invokeLater(() -> {
                if (!disposed) {
                    applyExcelExportButtonConfig();
                }
            }, ModalityState.any());
            MybatisXSettings.getInstance().addExcelExportSettingsChangeListener(this.excelExportSettingsListener);
            this.dataSourceStateListener = () -> ApplicationManager.getApplication().invokeLater(() -> {
                if (!disposed && !project.isDisposed()) {
                    applyProviderModeUi();
                    reloadDataSources(false);
                }
            }, ModalityState.any());
            MybatisXDataSourceState.getInstance().addChangeListener(this.dataSourceStateListener);
        } else {
            this.exportExcelMainAction = null;
            this.exportExcelOptionButton = null;
            this.excelExportSettingsListener = null;
            this.dataSourceStateListener = null;
        }

        this.copySqlAction = new AbstractAction(MybatisXBundle.message("sqlConvert.button.copySql"), AllIcons.Actions.Copy) {
            @Override
            public void actionPerformed(ActionEvent e) {
                copyCurrentSql(CopyMode.EXECUTABLE);
            }
        };
        this.copySingleLineAction = new AbstractAction(MybatisXBundle.message("sqlConvert.button.copySingleLine")) {
            @Override
            public void actionPerformed(ActionEvent e) {
                copyCurrentSql(CopyMode.SINGLE_LINE);
            }
        };
        this.copyParameterizedAction = new AbstractAction(MybatisXBundle.message("sqlConvert.button.copyParameterized")) {
            @Override
            public void actionPerformed(ActionEvent e) {
                copyCurrentSql(CopyMode.PARAMETERIZED);
            }
        };
        this.copyOptionButton = new JBOptionButton(copySqlAction, new Action[]{copySingleLineAction, copyParameterizedAction});
        if (dbBridge == null) {
            this.copyOptionButton.putClientProperty(DialogWrapper.DEFAULT_ACTION, Boolean.TRUE);
        }

        setTitle(MybatisXBundle.message("sqlConvert.dialog.title", source.getDisplayTitle()));
        setCancelButtonText(MybatisXBundle.message("sqlConvert.button.close"));
        setResizable(true);
        init();

        if (dbBridge != null) {
            applyProviderModeUi();
            reloadDataSources(true);
        }
        regenerateSql(true);
        registerShortcuts();
    }

    private enum CopyMode {
        EXECUTABLE,
        SINGLE_LINE,
        PARAMETERIZED
    }

    private enum ExcelExportScope {
        SELECTED,
        ALL
    }

    @Override
    protected @NotNull String getDimensionServiceKey() {
        return DIMENSION_KEY;
    }

    @Override
    protected @NotNull JComponent createCenterPanel() {
        JPanel root = new JPanel(new BorderLayout(0, JBUI.scale(8)));
        root.setPreferredSize(JBUI.size(1060, 680));
        root.setMinimumSize(JBUI.size(760, 460));

        // 1. Top Bar (Ultimate DataSource execution bar OR Community guidance banner)
        root.add(dbBridge != null ? buildUltimateTopPanel() : buildCommunityBanner(), BorderLayout.NORTH);

        // 2. Center Split Pane: Left Variables | Right SQL Preview
        OnePixelSplitter workspaceSplitter = new OnePixelSplitter(false, 0.43f);
        workspaceSplitter.setFirstComponent(buildVariablesPanel());
        workspaceSplitter.setSecondComponent(buildSqlPreviewPanel());
        workspaceSplitter.setHonorComponentsMinimumSize(true);

        verticalSplitter.setFirstComponent(workspaceSplitter);
        if (dbBridge != null) {
            this.resultPanel = buildResultPanel();
            // Keep result panel collapsed until the user executes SQL
            verticalSplitter.setSecondComponent(null);
        }
        root.add(verticalSplitter, BorderLayout.CENTER);
        return root;
    }

    @Override
    protected @NotNull JComponent createSouthPanel() {
        JPanel south = new JPanel(new BorderLayout(JBUI.scale(12), 0));
        south.setBorder(JBUI.Borders.compound(
            JBUI.Borders.customLineTop(JBColor.border()),
            JBUI.Borders.empty(10, 0, 2, 0)
        ));

        JPanel left = new JPanel();
        left.setLayout(new BoxLayout(left, BoxLayout.X_AXIS));
        left.setOpaque(false);
        shortcutHintLabel = new JBLabel(MybatisXBundle.message(
            dbBridge != null ? "sqlConvert.hint.shortcutsUltimate" : "sqlConvert.hint.shortcutsCommunity"
        ));
        shortcutHintLabel.setFont(JBUI.Fonts.smallFont());
        shortcutHintLabel.setForeground(UIUtil.getContextHelpForeground());
        shortcutHintLabel.setAlignmentY(Component.CENTER_ALIGNMENT);
        left.add(shortcutHintLabel);
        left.add(Box.createHorizontalStrut(JBUI.scale(10)));

        copyFeedbackLabel.setFont(JBUI.Fonts.smallFont());
        copyFeedbackLabel.setForeground(SUCCESS_FG);
        copyFeedbackLabel.setAlignmentY(Component.CENTER_ALIGNMENT);
        left.add(copyFeedbackLabel);
        south.add(left, BorderLayout.CENTER);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, JBUI.scale(8), 0));
        right.setOpaque(false);
        if (exportExcelOptionButton != null) {
            right.add(exportExcelOptionButton);
        }
        right.add(copyOptionButton);
        JButton closeButton = createJButtonForAction(getCancelAction());
        right.add(closeButton);
        south.add(right, BorderLayout.EAST);
        return south;
    }

    @Override
    public @Nullable JComponent getPreferredFocusedComponent() {
        if (!variableSpecs.isEmpty()) {
            return variableTable;
        }
        return sqlEditor != null ? sqlEditor.getContentComponent() : fallbackSqlArea;
    }

    private JPanel buildUltimateTopPanel() {
        JPanel wrapper = new JPanel(new BorderLayout(0, JBUI.scale(6)));
        wrapper.setOpaque(false);

        JPanel bar = new JPanel(new BorderLayout(JBUI.scale(8), 0));
        bar.setBorder(JBUI.Borders.compound(
            JBUI.Borders.customLine(JBColor.border()),
            JBUI.Borders.empty(6, 10)
        ));
        bar.setBackground(UIUtil.getPanelBackground());
        this.dataSourceBar = bar;

        JPanel selectors = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0));
        selectors.setOpaque(false);

        JBLabel dsLabel = new JBLabel(MybatisXBundle.message("sqlConvert.label.dataSource"));
        dsLabel.setFont(JBFont.label().asBold());
        selectors.add(dsLabel);

        dataSourceSelector = new DataSourceTreeSelector((ds, schemaKey) -> {
            if (!updatingDataSourceCombos) {
                onDataSourceSelected(ds, schemaKey, true);
            }
        });
        dataSourceSelector.setMinimumAndPreferredWidth(JBUI.scale(220));
        selectors.add(dataSourceSelector);

        JBLabel schemaLabel = new JBLabel(MybatisXBundle.message("sqlConvert.label.schema"));
        selectors.add(schemaLabel);

        schemaCombo = new ComboBox<>();
        schemaCombo.setMinimumAndPreferredWidth(JBUI.scale(140));
        schemaCombo.setRenderer(SimpleListCellRenderer.create((label, schema, index) -> {
            if (schema == null || schema.key().isBlank()) {
                label.setText(MybatisXBundle.message("sqlConvert.schema.default"));
                label.setIcon(null);
            } else {
                label.setText(schema.displayName());
                label.setIcon(schema.icon());
            }
        }));
        schemaCombo.addActionListener(e -> {
            if (!updatingDataSourceCombos) {
                SchemaDescriptor selected = (SchemaDescriptor) schemaCombo.getSelectedItem();
                String key = selected != null ? selected.key() : "";
                DataSourceDescriptor currentDs = dataSourceSelector != null ? dataSourceSelector.getSelectedDataSource() : null;
                if (currentDs != null) {
                    SqlVariableSessionStore.setLastSchemaKey(project, currentScopeKey(), currentDs.id(), key);
                } else {
                    SqlVariableSessionStore.setLastSchemaKey(project, key);
                }
                if (dataSourceSelector != null) {
                    dataSourceSelector.setSelectedSchemaKey(key);
                }
                completionContext.setSchemaKey(key);
            }
        });
        dataSourceSelector.matchHeightOf(schemaCombo);
        selectors.add(schemaCombo);

        refreshDsButton = new JButton(AllIcons.Actions.Refresh);
        refreshDsButton.setToolTipText(MybatisXBundle.message("sqlConvert.tooltip.refreshDataSources"));
        refreshDsButton.setPreferredSize(JBUI.size(28, 28));
        refreshDsButton.addActionListener(e -> {
            reloadDataSources(false);
            DataSourceDescriptor active = dataSourceSelector != null ? dataSourceSelector.getSelectedDataSource() : null;
            if (active != null && dbBridge != null) {
                triggerBackgroundMetadataSync(active.id());
            }
        });
        selectors.add(refreshDsButton);

        manageDsButton = new JButton(AllIcons.General.Settings);
        manageDsButton.setToolTipText(MybatisXBundle.message("sqlConvert.tooltip.manageDataSources"));
        manageDsButton.setPreferredSize(JBUI.size(28, 28));
        manageDsButton.addActionListener(e -> onManageDataSourcesClicked());
        selectors.add(manageDsButton);

        maxRowsLabel = new JBLabel(MybatisXBundle.message("sqlConvert.label.maxRows"));
        selectors.add(maxRowsLabel);

        maxRowsCombo = new ComboBox<>(MAX_ROWS_OPTIONS);
        maxRowsCombo.setRenderer(SimpleListCellRenderer.create("", val ->
            val == null || val <= 0 ? MybatisXBundle.message("sqlConvert.maxRows.unlimited") : String.valueOf(val)
        ));
        int savedMaxRows = SqlVariableSessionStore.getMaxRows(project);
        maxRowsCombo.setSelectedItem(savedMaxRows);
        maxRowsCombo.addActionListener(e -> {
            Integer chosen = (Integer) maxRowsCombo.getSelectedItem();
            if (chosen != null) {
                SqlVariableSessionStore.setMaxRows(project, chosen);
                syncLimitVariablesWithMaxRows(chosen);
            }
        });
        selectors.add(maxRowsCombo);

        bar.add(selectors, BorderLayout.CENTER);

        JPanel runActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, JBUI.scale(6), 0));
        runActions.setOpaque(false);

        executeButton = new JButton(MybatisXBundle.message("sqlConvert.button.execute"), AllIcons.Actions.Execute);
        executeButton.setToolTipText(MybatisXBundle.message("sqlConvert.tooltip.execute"));
        executeButton.putClientProperty(DialogWrapper.DEFAULT_ACTION, Boolean.TRUE);
        executeButton.addActionListener(e -> executeCurrentSql());
        runActions.add(executeButton);

        stopButton = new JButton(MybatisXBundle.message("sqlConvert.button.stop"), AllIcons.Actions.Suspend);
        stopButton.setEnabled(false);
        stopButton.addActionListener(e -> cancelRunningExecution());
        runActions.add(stopButton);

        openConsoleButton = new JButton(MybatisXBundle.message("sqlConvert.button.openConsole"), AllIcons.Nodes.Console);
        openConsoleButton.setToolTipText(MybatisXBundle.message("sqlConvert.tooltip.openConsole"));
        openConsoleButton.addActionListener(e -> openCurrentSqlInConsole());
        openConsoleButton.setVisible(dbBridge != null && dbBridge.isDatabasePluginAvailable());
        runActions.add(openConsoleButton);

        bar.add(runActions, BorderLayout.EAST);
        wrapper.add(bar, BorderLayout.NORTH);

        disabledProviderBanner = new JPanel(new BorderLayout(JBUI.scale(8), 0));
        disabledProviderBanner.setBackground(BANNER_BG);
        disabledProviderBanner.setBorder(JBUI.Borders.compound(
            JBUI.Borders.customLine(JBColor.border()),
            JBUI.Borders.empty(6, 10)
        ));
        JBLabel disabledInfo = new JBLabel(
            MybatisXBundle.message("sqlConvert.banner.dataSourceDisabled"),
            AllIcons.General.Information,
            SwingConstants.LEFT
        );
        disabledInfo.setFont(JBUI.Fonts.smallFont());
        disabledProviderBanner.add(disabledInfo, BorderLayout.CENTER);
        ActionLink openProviderSettingsLink = new ActionLink(
            MybatisXBundle.message("sqlConvert.action.openDataSourceSettings"),
            (ActionListener) e -> openDataSourceProviderSettings()
        );
        openProviderSettingsLink.setFont(JBFont.label().asBold());
        disabledProviderBanner.add(openProviderSettingsLink, BorderLayout.EAST);
        disabledProviderBanner.setVisible(false);
        wrapper.add(disabledProviderBanner, BorderLayout.CENTER);

        noDataSourceBanner = new JPanel(new BorderLayout(JBUI.scale(8), 0));
        noDataSourceBanner.setBackground(WARN_BANNER_BG);
        noDataSourceBanner.setBorder(JBUI.Borders.compound(
            JBUI.Borders.customLine(JBColor.border()),
            JBUI.Borders.empty(5, 10)
        ));
        boolean hasIdeDb = dbBridge != null && dbBridge.isDatabasePluginAvailable();
        emptyDsLabel = new JBLabel(
            MybatisXBundle.message(hasIdeDb ? "sqlConvert.banner.noDataSource" : "sqlConvert.banner.noDataSourceStandalone"),
            AllIcons.General.Warning,
            SwingConstants.LEFT
        );
        emptyDsLabel.setFont(JBUI.Fonts.smallFont());
        noDataSourceBanner.add(emptyDsLabel, BorderLayout.CENTER);

        configureDsLink = new ActionLink(
            MybatisXBundle.message("sqlConvert.action.configureDataSources"),
            (ActionListener) e -> onManageDataSourcesClicked()
        );
        configureDsLink.setFont(JBFont.label().asBold());
        noDataSourceBanner.add(configureDsLink, BorderLayout.EAST);
        noDataSourceBanner.setVisible(false);
        wrapper.add(noDataSourceBanner, BorderLayout.SOUTH);

        return wrapper;
    }

    private JPanel buildCommunityBanner() {
        JPanel banner = new JPanel(new BorderLayout(JBUI.scale(8), 0));
        banner.setBackground(BANNER_BG);
        banner.setBorder(JBUI.Borders.compound(
            JBUI.Borders.customLine(JBColor.border()),
            JBUI.Borders.empty(6, 10)
        ));
        JBLabel info = new JBLabel(
            MybatisXBundle.message("sqlConvert.banner.communityMode"),
            AllIcons.General.Information,
            SwingConstants.LEFT
        );
        info.setFont(JBUI.Fonts.smallFont());
        banner.add(info, BorderLayout.CENTER);
        return banner;
    }

    private JPanel buildVariablesPanel() {
        JPanel panel = new JPanel(new BorderLayout(0, JBUI.scale(6)));
        panel.setBorder(JBUI.Borders.emptyRight(6));
        panel.setMinimumSize(JBUI.size(320, 220));

        JPanel header = new JPanel(new BorderLayout(JBUI.scale(6), 0));
        header.setOpaque(false);

        JPanel titleGroup = new JPanel();
        titleGroup.setLayout(new BoxLayout(titleGroup, BoxLayout.X_AXIS));
        titleGroup.setOpaque(false);
        JBLabel title = new JBLabel(MybatisXBundle.message("sqlConvert.section.variables", variableSpecs.size()));
        title.setFont(JBFont.label().asBold());
        titleGroup.add(title);
        titleGroup.add(Box.createHorizontalStrut(JBUI.scale(2)));
        titleGroup.add(new HelpTutorialButton("tutorial.sqlConvert.overview.title", "tutorial.sqlConvert.overview.body"));
        header.add(titleGroup, BorderLayout.WEST);

        JPanel quickActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, JBUI.scale(8), 0));
        quickActions.setOpaque(false);
        boolean hasVars = !variableSpecs.isEmpty();

        ActionLink enableAllLink = new ActionLink(MybatisXBundle.message("sqlConvert.action.enableAll"), (ActionListener) e -> setAllVariablesEnabled(true));
        enableAllLink.setFont(JBUI.Fonts.smallFont());
        enableAllLink.setEnabled(hasVars);

        ActionLink requiredOnlyLink = new ActionLink(MybatisXBundle.message("sqlConvert.action.requiredOnly"), (ActionListener) e -> enableRequiredOnly());
        requiredOnlyLink.setFont(JBUI.Fonts.smallFont());
        requiredOnlyLink.setEnabled(hasVars);

        ActionLink nullAllLink = new ActionLink(MybatisXBundle.message("sqlConvert.action.nullAll"), (ActionListener) e -> setAllVariablesEnabled(false));
        nullAllLink.setFont(JBUI.Fonts.smallFont());
        nullAllLink.setEnabled(hasVars);

        ActionLink fillSampleLink = new ActionLink(MybatisXBundle.message("sqlConvert.action.fillSamples"), (ActionListener) e -> fillSampleValues());
        fillSampleLink.setFont(JBUI.Fonts.smallFont());
        fillSampleLink.setEnabled(hasVars);

        ActionLink importJsonLink = new ActionLink(MybatisXBundle.message("sqlConvert.action.importJson"), (ActionListener) e -> openJsonImportDialog());
        importJsonLink.setFont(JBUI.Fonts.smallFont());
        importJsonLink.setEnabled(hasVars);

        quickActions.add(enableAllLink);
        quickActions.add(requiredOnlyLink);
        quickActions.add(nullAllLink);
        quickActions.add(fillSampleLink);
        quickActions.add(importJsonLink);
        header.add(quickActions, BorderLayout.EAST);

        panel.add(header, BorderLayout.NORTH);

        JBScrollPane scrollPane = new JBScrollPane(variableTable);
        scrollPane.setBorder(JBUI.Borders.customLine(JBColor.border()));
        panel.add(scrollPane, BorderLayout.CENTER);

        JBLabel hint = new JBLabel(MybatisXBundle.message("sqlConvert.hint.variables"));
        hint.setFont(JBUI.Fonts.smallFont());
        hint.setForeground(UIUtil.getContextHelpForeground());
        panel.add(hint, BorderLayout.SOUTH);

        return panel;
    }

    private JPanel buildSqlPreviewPanel() {
        JPanel panel = new JPanel(new BorderLayout(0, JBUI.scale(6)));
        panel.setBorder(JBUI.Borders.emptyLeft(6));
        panel.setMinimumSize(JBUI.size(360, 220));

        JPanel header = new JPanel(new BorderLayout(JBUI.scale(8), 0));
        header.setOpaque(false);

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0));
        left.setOpaque(false);
        JBLabel title = new JBLabel(MybatisXBundle.message("sqlConvert.section.sqlPreview"));
        title.setFont(JBFont.label().asBold());
        left.add(title);
        left.add(manualEditBadge);
        left.add(resetSqlLink);
        header.add(left, BorderLayout.WEST);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, JBUI.scale(6), 0));
        right.setOpaque(false);
        if (logicDeleteModeCombo != null) {
            right.add(new JBLabel(MybatisXBundle.message("sqlConvert.label.logicDelete")));
            right.add(logicDeleteModeCombo);
        }
        right.add(new JBLabel(MybatisXBundle.message("sqlConvert.label.formatStyle")));
        right.add(formatStyleCombo);
        right.add(reformatSqlButton);
        header.add(right, BorderLayout.EAST);

        JPanel northContainer = new JPanel(new BorderLayout(0, JBUI.scale(4)));
        northContainer.setOpaque(false);
        northContainer.add(header, BorderLayout.NORTH);
        northContainer.add(extractionWarningBanner, BorderLayout.SOUTH);
        panel.add(northContainer, BorderLayout.NORTH);

        JComponent editorComp;
        if (sqlEditor != null) {
            editorComp = sqlEditor.getComponent();
            editorComp.setBorder(JBUI.Borders.customLine(JBColor.border()));
        } else {
            JBScrollPane scroll = new JBScrollPane(fallbackSqlArea);
            scroll.setBorder(JBUI.Borders.customLine(JBColor.border()));
            editorComp = scroll;
        }
        panel.add(editorComp, BorderLayout.CENTER);

        JPanel footer = new JPanel(new BorderLayout(JBUI.scale(8), 0));
        footer.setOpaque(false);
        footer.add(sqlStatusLabel, BorderLayout.WEST);
        footer.add(sqlWarningLabel, BorderLayout.EAST);
        panel.add(footer, BorderLayout.SOUTH);

        return panel;
    }

    private JPanel buildResultPanel() {
        JPanel panel = new JPanel(new BorderLayout(0, JBUI.scale(4)));
        panel.setBorder(JBUI.Borders.emptyTop(6));
        panel.setMinimumSize(JBUI.size(300, 140));

        JPanel header = new JPanel(new BorderLayout(JBUI.scale(8), 0));
        header.setOpaque(false);
        header.setBorder(JBUI.Borders.empty(2, 2, 2, 0));

        JPanel statusLeft = new JPanel();
        statusLeft.setLayout(new BoxLayout(statusLeft, BoxLayout.X_AXIS));
        statusLeft.setOpaque(false);

        resultStatusLabel = new JBLabel(MybatisXBundle.message("sqlConvert.result.ready"));
        resultStatusLabel.setFont(JBFont.label().asBold());
        resultStatusLabel.setAlignmentY(Component.CENTER_ALIGNMENT);
        statusLeft.add(resultStatusLabel);

        resultSelectionSummaryLabel = new JBLabel();
        resultSelectionSummaryLabel.setFont(JBUI.Fonts.smallFont());
        resultSelectionSummaryLabel.setForeground(UIUtil.getContextHelpForeground());
        resultSelectionSummaryLabel.setBorder(JBUI.Borders.emptyLeft(10));
        resultSelectionSummaryLabel.setAlignmentY(Component.CENTER_ALIGNMENT);
        resultSelectionSummaryLabel.setVisible(false);
        statusLeft.add(resultSelectionSummaryLabel);

        header.add(statusLeft, BorderLayout.WEST);

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, JBUI.scale(6), 0));
        actions.setOpaque(false);

        extractorSelectorButton = new ExtractorSelectorButton(project, descriptor ->
            showFeedbackMessage(MybatisXBundle.message("sqlConvert.feedback.extractorChanged", descriptor.displayName()))
        );
        extractorSelectorButton.setVisible(false);
        actions.add(extractorSelectorButton);

        JButton collapseBtn = new JButton(AllIcons.Actions.Close);
        collapseBtn.setToolTipText(MybatisXBundle.message("sqlConvert.result.collapse"));
        collapseBtn.setBorderPainted(false);
        collapseBtn.setContentAreaFilled(false);
        collapseBtn.setPreferredSize(JBUI.size(24, 24));
        collapseBtn.addActionListener(e -> verticalSplitter.setSecondComponent(null));
        actions.add(collapseBtn);

        header.add(actions, BorderLayout.EAST);
        panel.add(header, BorderLayout.NORTH);

        resultCardLayout = new CardLayout();
        resultCardsPanel = new JPanel(resultCardLayout);
        resultCardsPanel.setBorder(JBUI.Borders.customLine(JBColor.border()));

        resultTablePanel = new ResultTablePanel(this::copySelectedResult);
        resultTablePanel.setExtractorSelector(extractorSelectorButton);
        resultTablePanel.setExportCallbacks(
            () -> exportResultsToExcel(ExcelExportScope.SELECTED),
            () -> exportResultsToExcel(ExcelExportScope.ALL)
        );
        resultTablePanel.addSelectionChangeListener(() -> {
            updateExportExcelState();
            updateResultSelectionSummary();
        });
        resultCardsPanel.add(resultTablePanel, CARD_TABLE);

        resultMessageArea = new JBTextArea();
        resultMessageArea.setEditable(false);
        resultMessageArea.setLineWrap(true);
        resultMessageArea.setWrapStyleWord(true);
        resultMessageArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, UIUtil.getLabelFont().getSize()));
        resultMessageArea.setBorder(JBUI.Borders.empty(8));
        resultCardsPanel.add(new JBScrollPane(resultMessageArea), CARD_MESSAGE);

        panel.add(resultCardsPanel, BorderLayout.CENTER);
        return panel;
    }

    private JBTable createVariableTable() {
        JBTable table = new JBTable(variableTableModel);
        table.setRowHeight(JBUI.scale(28));
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setStriped(true);
        table.putClientProperty("terminateEditOnFocusLost", Boolean.FALSE);
        table.getEmptyText().setText(MybatisXBundle.message("sqlConvert.variables.empty"));
        table.getTableHeader().setReorderingAllowed(false);

        TableColumnModel cm = table.getColumnModel();
        TableColumn enabledCol = cm.getColumn(COL_ENABLED);
        enabledCol.setPreferredWidth(JBUI.scale(48));
        enabledCol.setMinWidth(JBUI.scale(42));
        enabledCol.setMaxWidth(JBUI.scale(56));

        TableColumn nameCol = cm.getColumn(COL_NAME);
        nameCol.setPreferredWidth(JBUI.scale(130));
        nameCol.setMinWidth(JBUI.scale(90));
        nameCol.setCellRenderer(new VariableNameCellRenderer());

        TableColumn typeCol = cm.getColumn(COL_TYPE);
        typeCol.setPreferredWidth(JBUI.scale(96));
        typeCol.setMinWidth(JBUI.scale(80));
        typeCol.setMaxWidth(JBUI.scale(130));
        ComboBox<SqlVariableType> typeEditorCombo = new ComboBox<>(SqlVariableType.values());
        typeEditorCombo.setRenderer(SimpleListCellRenderer.create("", t ->
            t == null ? "" : MybatisXBundle.message(t.getBundleKey())
        ));
        DefaultCellEditor typeCellEditor = new DefaultCellEditor(typeEditorCombo);
        typeCellEditor.setClickCountToStart(1);
        typeCol.setCellEditor(typeCellEditor);
        typeCol.setCellRenderer(new VariableTypeCellRenderer());

        TableColumn valueCol = cm.getColumn(COL_VALUE);
        valueCol.setPreferredWidth(JBUI.scale(180));
        valueCol.setCellEditor(new LiveValueCellEditor());
        valueCol.setCellRenderer(new VariableValueCellRenderer());

        return table;
    }

    private ComboBox<SqlFormatStyle> createFormatStyleCombo() {
        ComboBox<SqlFormatStyle> combo = new ComboBox<>(SqlFormatStyle.values());
        combo.setRenderer(SimpleListCellRenderer.create("", style ->
            style == null ? "" : MybatisXBundle.message(style.getBundleKey())
        ));
        combo.setSelectedItem(SqlVariableSessionStore.getFormatStyle(project));
        combo.addActionListener(e -> {
            if (updatingFormatControls) {
                return;
            }
            SqlFormatStyle chosen = getSelectedFormatStyle();
            SqlVariableSessionStore.setFormatStyle(project, chosen);
            if (!manuallyEdited) {
                regenerateSql(true);
            } else if (chosen.isFormattingEnabled()) {
                reformatCurrentSqlInPlace(false);
            }
        });
        return combo;
    }

    private ComboBox<LogicDeleteMode> createLogicDeleteModeCombo() {
        ComboBox<LogicDeleteMode> combo = new ComboBox<>(LogicDeleteMode.values());
        combo.setRenderer(SimpleListCellRenderer.create("", mode ->
            mode == null ? "" : MybatisXBundle.message(mode.getBundleKey())
        ));
        combo.setToolTipText(MybatisXBundle.message("sqlConvert.tooltip.logicDeleteMode"));
        LogicDeleteMode initial = source.getLogicDeleteMode();
        combo.setSelectedItem(initial != null ? initial : LogicDeleteMode.AUTO);
        combo.addActionListener(e -> {
            if (updatingFormatControls) {
                return;
            }
            Object sel = combo.getSelectedItem();
            if (sel instanceof LogicDeleteMode chosen) {
                this.source = this.source.withLogicDeleteMode(chosen);
                updateExtractionWarningBanner();
                this.manuallyEdited = false;
                updateManualEditBadge();
                regenerateSql(true);
            }
        });
        return combo;
    }

    private void updateExtractionWarningBanner() {
        List<String> extractionWarnings = source.getExtractionWarnings();
        if (extractionWarnings.isEmpty()) {
            extractionWarningBanner.setVisible(false);
            extractionWarningLabel.setText("");
            extractionWarningLabel.setToolTipText(null);
            return;
        }
        String summary = extractionWarnings.size() == 1
            ? extractionWarnings.get(0)
            : MybatisXBundle.message("sqlConvert.banner.extractionWarnings", extractionWarnings.size(), extractionWarnings.get(0));
        extractionWarningLabel.setText(summary);
        StringBuilder html = new StringBuilder("<html>");
        for (int i = 0; i < extractionWarnings.size(); i++) {
            if (i > 0) {
                html.append("<br/>");
            }
            html.append("&bull; ").append(escapeHtml(extractionWarnings.get(i)));
        }
        html.append("</html>");
        extractionWarningLabel.setToolTipText(html.toString());
        extractionWarningBanner.setVisible(true);
    }

    private static @NotNull String escapeHtml(@NotNull String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private @NotNull String resolveDefaultDialectName() {
        String initialDialect = formatterConfig.resolve().getDialect();
        if (initialDialect == null || initialDialect.isBlank()) {
            return "ansi";
        }
        return BuiltInDialects.find(initialDialect) != null
            ? BuiltInDialects.canonicalName(initialDialect)
            : initialDialect.trim();
    }

    private void updateInferredDialect(@Nullable String suggestedDialect) {
        updateInferredDialect(suggestedDialect, null);
    }

    private void updateInferredDialect(@Nullable String suggestedDialect, @Nullable String detectedVersion) {
        String next;
        if (suggestedDialect != null && !suggestedDialect.isBlank()) {
            next = BuiltInDialects.find(suggestedDialect) != null
                ? BuiltInDialects.canonicalName(suggestedDialect)
                : suggestedDialect.trim();
        } else {
            next = resolveDefaultDialectName();
        }
        String normVer = (detectedVersion == null || detectedVersion.isBlank()) ? null : detectedVersion.trim();
        if (!Objects.equals(inferredDialectName, next) || !Objects.equals(inferredDatabaseVersion, normVer)) {
            inferredDialectName = next;
            inferredDatabaseVersion = normVer;
            refreshSqlHighlighter();
        }
    }

    private @NotNull SqlFormatStyle getSelectedFormatStyle() {
        Object sel = formatStyleCombo.getSelectedItem();
        return sel instanceof SqlFormatStyle style ? style : SqlFormatStyle.DEFAULT;
    }

    private @NotNull String getEffectiveDialectName() {
        return inferredDialectName != null && !inferredDialectName.isBlank()
            ? inferredDialectName
            : resolveDefaultDialectName();
    }

    private void onReformatSqlClicked() {
        if (disposed) {
            return;
        }
        SqlFormatStyle style = getSelectedFormatStyle();
        if (!style.isFormattingEnabled()) {
            updatingFormatControls = true;
            try {
                formatStyleCombo.setSelectedItem(SqlFormatStyle.DEFAULT);
            } finally {
                updatingFormatControls = false;
            }
            SqlVariableSessionStore.setFormatStyle(project, SqlFormatStyle.DEFAULT);
        }
        reformatCurrentSqlInPlace(true);
    }

    private void reformatCurrentSqlInPlace(boolean showFeedback) {
        if (disposed) {
            return;
        }
        String currentSql = getCurrentSqlText();
        if (currentSql.isBlank()) {
            return;
        }
        SqlFormatStyle style = getSelectedFormatStyle();
        if (!style.isFormattingEnabled()) {
            style = SqlFormatStyle.DEFAULT;
        }
        String formatted = MybatisXmlSqlConverter.formatSqlText(
            currentSql,
            style,
            formatterConfig,
            getEffectiveDialectName()
        );
        setSqlEditorText(formatted);
        if (showFeedback) {
            showFeedbackMessage(MybatisXBundle.message("sqlConvert.feedback.reformatted"));
        }
    }

    private @Nullable EditorEx createSqlEditor() {
        EditorFactory factory = EditorFactory.getInstance();
        if (factory == null) {
            return null;
        }
        Document doc = null;
        PsiFile psiFile = null;
        PsiFileFactory psiFileFactory = PsiFileFactory.getInstance(project);
        if (psiFileFactory != null) {
            psiFile = psiFileFactory.createFileFromText(
                "mybatisx_sql_preview",
                MyBatisXSqlFileType.INSTANCE,
                "",
                LocalTimeCounter.currentTime(),
                true
            );
            psiFile.putUserData(SqlPreviewCompletionContext.KEY, completionContext);
            doc = PsiDocumentManager.getInstance(project).getDocument(psiFile);
        }
        if (doc == null) {
            doc = factory.createDocument("");
        }
        EditorEx editor = (EditorEx) factory.createEditor(doc, project, MyBatisXSqlFileType.INSTANCE, false);
        editor.putUserData(SqlPreviewCompletionContext.KEY, completionContext);
        EditorSettings settings = editor.getSettings();
        settings.setLineNumbersShown(true);
        settings.setLineMarkerAreaShown(false);
        settings.setFoldingOutlineShown(false);
        settings.setRightMarginShown(false);
        settings.setIndentGuidesShown(false);
        settings.setAdditionalLinesCount(1);
        settings.setAdditionalColumnsCount(2);
        settings.setVirtualSpace(false);
        settings.setCaretRowShown(true);
        EditorColorsScheme scheme = EditorColorsManager.getInstance().getGlobalScheme();
        editor.setColorsScheme(scheme);
        editor.setHighlighter(new LexerEditorHighlighter(
            new MyBatisXSqlSyntaxHighlighter(this::resolveEffectiveDialect),
            scheme
        ));
        editor.setHorizontalScrollbarVisible(true);
        editor.setVerticalScrollbarVisible(true);

        doc.addDocumentListener(new DocumentListener() {
            @Override
            public void documentChanged(@NotNull DocumentEvent event) {
                if (!updatingSqlProgrammatically) {
                    manuallyEdited = true;
                    updateManualEditBadge();
                    scheduleAutoPopupOnEdit(event);
                }
            }
        });
        return editor;
    }

    private void scheduleAutoPopupOnEdit(@NotNull DocumentEvent event) {
        if (disposed || sqlEditor == null || sqlEditor.isDisposed()) {
            return;
        }
        if (event.getNewLength() != 1 || event.getOldLength() != 0) {
            return;
        }
        CharSequence fragment = event.getNewFragment();
        if (fragment.length() != 1) {
            return;
        }
        char ch = fragment.charAt(0);
        if (ch != '.' && !Character.isLetter(ch) && ch != '_') {
            return;
        }
        if (ch == '.') {
            int caretAfter = event.getOffset() + 1;
            String docText = sqlEditor.getDocument().getText();
            if (SqlCompletionContextAnalyzer.isInsideLiteralOrCommentOrPlaceholder(
                docText, caretAfter, resolveEffectiveDialect()
            )) {
                return;
            }
        }
        ModalityState modality = ModalityState.stateForComponent(sqlEditor.getComponent());
        ApplicationManager.getApplication().invokeLater(() -> {
            if (!disposed && !project.isDisposed() && !sqlEditor.isDisposed()) {
                AutoPopupController.getInstance(project).scheduleAutoPopup(sqlEditor);
            }
        }, modality);
    }

    private void refreshSqlHighlighter() {
        if (sqlEditor != null && !sqlEditor.isDisposed()) {
            EditorColorsScheme scheme = EditorColorsManager.getInstance().getGlobalScheme();
            sqlEditor.setHighlighter(new LexerEditorHighlighter(
                new MyBatisXSqlSyntaxHighlighter(this::resolveEffectiveDialect),
                scheme
            ));
        }
    }

    private @NotNull SqlDialect resolveEffectiveDialect() {
        SqlLanguageResolver.ensureKeywordVersionProviderRegistered();
        SqlDialect base = dialectRegistry.resolve(getEffectiveDialectName());
        DbVersion ver = DbVersion.parse(inferredDatabaseVersion);
        if (ver == null) {
            ver = SqlKeywordVersionRegistry.resolveDefaultVersion(base.getName());
        }
        return SqlKeywordVersionRegistry.applyVersion(base, ver);
    }

    private void scheduleRegenerateSql() {
        if (!disposed) {
            regenerateDebounceTimer.restart();
        }
    }

    private void regenerateSql(boolean forceImmediate) {
        if (disposed) {
            return;
        }
        if (forceImmediate) {
            regenerateDebounceTimer.stop();
        }
        String dialectName = getEffectiveDialectName();
        SqlConversionResult result = MybatisXmlSqlConverter.convert(
            source,
            variableSpecs,
            variableValues,
            getSelectedFormatStyle(),
            formatterConfig,
            dialectName
        );
        this.lastConversionResult = result;
        this.manuallyEdited = false;
        updateManualEditBadge();
        setSqlEditorText(result.getExecutableSql());
        updateSqlFooterStatus(result);
        SqlVariableSessionStore.saveVariables(project, source.getStatementKey(), variableValues);
    }

    private void setSqlEditorText(@NotNull String sql) {
        updatingSqlProgrammatically = true;
        try {
            if (sqlEditor != null && !sqlEditor.isDisposed()) {
                String normalized = StringUtilRt.convertLineSeparators(sql);
                ApplicationManager.getApplication().runWriteAction(() -> {
                    sqlEditor.getDocument().setText(normalized);
                    sqlEditor.getCaretModel().moveToOffset(0);
                    sqlEditor.getScrollingModel().scrollToCaret(ScrollType.RELATIVE);
                });
            } else if (fallbackSqlArea != null) {
                fallbackSqlArea.setText(sql);
                fallbackSqlArea.setCaretPosition(0);
            }
        } finally {
            updatingSqlProgrammatically = false;
        }
    }

    private @NotNull String getCurrentSqlText() {
        if (sqlEditor != null && !sqlEditor.isDisposed()) {
            return sqlEditor.getDocument().getText();
        }
        return fallbackSqlArea != null ? fallbackSqlArea.getText() : "";
    }

    private void updateManualEditBadge() {
        manualEditBadge.setVisible(manuallyEdited);
        resetSqlLink.setVisible(manuallyEdited);
    }

    private void updateSqlFooterStatus(@NotNull SqlConversionResult result) {
        sqlStatusLabel.setText(MybatisXBundle.message(
            "sqlConvert.status.summary",
            result.getSubstitutedPlaceholderCount(),
            result.getExpandedIncludeCount()
        ));
        List<String> warnings = result.getWarnings();
        if (warnings.isEmpty()) {
            sqlWarningLabel.setVisible(false);
            sqlWarningLabel.setText("");
            sqlWarningLabel.setToolTipText(null);
        } else {
            sqlWarningLabel.setText(warnings.size() == 1
                ? warnings.get(0)
                : MybatisXBundle.message("sqlConvert.status.warningCount", warnings.size()));
            sqlWarningLabel.setToolTipText("<html>" + String.join("<br/>", warnings) + "</html>");
            sqlWarningLabel.setVisible(true);
        }
    }

    private void stopCellEditing() {
        if (variableTable.isEditing()) {
            TableCellEditor editor = variableTable.getCellEditor();
            if (editor != null) {
                editor.stopCellEditing();
            }
        }
    }

    private void setAllVariablesEnabled(boolean enabled) {
        stopCellEditing();
        for (SqlVariableSpec spec : variableSpecs) {
            SqlVariableValue val = variableValues.get(spec.getName());
            if (val != null) {
                val.setEnabled(enabled);
            }
        }
        variableTableModel.fireTableDataChanged();
        regenerateSql(true);
    }

    private void enableRequiredOnly() {
        stopCellEditing();
        for (SqlVariableSpec spec : variableSpecs) {
            SqlVariableValue val = variableValues.get(spec.getName());
            if (val != null) {
                val.setEnabled(spec.isRequired());
            }
        }
        variableTableModel.fireTableDataChanged();
        regenerateSql(true);
    }

    private int resolveCurrentMaxRows() {
        if (maxRowsCombo != null) {
            Integer selected = (Integer) maxRowsCombo.getSelectedItem();
            if (selected != null) {
                return selected;
            }
        }
        return SqlVariableSessionStore.getMaxRows(project);
    }

    private void syncLimitVariablesWithMaxRows(int chosenMaxRows) {
        if (chosenMaxRows <= 0) {
            return;
        }
        String previousDefault = String.valueOf(lastAppliedLimitDefault);
        String nextDefault = String.valueOf(chosenMaxRows);
        lastAppliedLimitDefault = chosenMaxRows;
        if (previousDefault.equals(nextDefault)) {
            return;
        }
        stopCellEditing();
        boolean updated = false;
        for (SqlVariableSpec spec : variableSpecs) {
            if (spec.getPaginationRole() != SqlVariableSpec.PaginationRole.LIMIT) {
                continue;
            }
            SqlVariableValue val = variableValues.get(spec.getName());
            if (val != null && previousDefault.equals(val.getRawText().trim())) {
                val.setRawText(nextDefault);
                updated = true;
            }
        }
        if (updated) {
            variableTableModel.fireTableDataChanged();
            if (!manuallyEdited) {
                regenerateSql(true);
            } else {
                SqlVariableSessionStore.saveVariables(project, source.getStatementKey(), variableValues);
            }
        }
    }

    private void fillSampleValues() {
        stopCellEditing();
        int currentMaxRows = resolveCurrentMaxRows();
        lastAppliedLimitDefault = SqlVariableSpec.resolveEffectiveLimitDefault(currentMaxRows);
        for (SqlVariableSpec spec : variableSpecs) {
            SqlVariableValue val = variableValues.get(spec.getName());
            if (val != null) {
                val.setEnabled(true);
                val.setType(spec.getType());
                val.setRawText(spec.buildDefaultSampleValue(currentMaxRows));
            }
        }
        variableTableModel.fireTableDataChanged();
        regenerateSql(true);
    }

    private void openJsonImportDialog() {
        stopCellEditing();
        String template = buildCurrentVariablesJsonTemplate();
        JsonVariableImportDialog dialog = new JsonVariableImportDialog(project, template);
        if (dialog.showAndGet()) {
            try {
                int updated = SqlVariableExtractor.applyJsonObject(dialog.getJsonText(), variableSpecs, variableValues);
                variableTableModel.fireTableDataChanged();
                regenerateSql(true);
                showFeedbackMessage(MybatisXBundle.message("sqlConvert.jsonImport.updated", updated));
            } catch (MiniJsonParser.JsonParseException ex) {
                Messages.showErrorDialog(
                    project,
                    MybatisXBundle.message("sqlConvert.jsonImport.invalid", ex.getMessage()),
                    MybatisXBundle.message("sqlConvert.jsonImport.title")
                );
            }
        }
    }

    private @NotNull String buildCurrentVariablesJsonTemplate() {
        Map<String, Object> root = new LinkedHashMap<>();
        for (SqlVariableSpec spec : variableSpecs) {
            SqlVariableValue val = variableValues.get(spec.getName());
            Object jsonVal;
            if (val == null || !val.isEnabled()) {
                jsonVal = null;
            } else if (val.getType() == SqlVariableType.NUMBER) {
                Number n = MiniJsonParser.tryParseNumber(val.getRawText());
                jsonVal = n != null ? n : val.getRawText();
            } else if (val.getType() == SqlVariableType.BOOLEAN) {
                jsonVal = Boolean.parseBoolean(val.getRawText().trim());
            } else if (val.getType() == SqlVariableType.COLLECTION) {
                jsonVal = MiniJsonParser.parseCollectionInput(val.getRawText(), spec.getCollectionElementType());
            } else {
                jsonVal = val.getRawText();
            }
            root.put(spec.getName(), jsonVal);
        }
        return prettyPrintTopLevelJson(root);
    }

    private static @NotNull String prettyPrintTopLevelJson(@NotNull Map<String, Object> map) {
        if (map.isEmpty()) {
            return "{\n  \n}";
        }
        StringBuilder sb = new StringBuilder("{\n");
        int i = 0;
        for (Map.Entry<String, Object> entry : map.entrySet()) {
            sb.append("  ").append(MiniJsonParser.toJson(entry.getKey())).append(": ")
                .append(MiniJsonParser.toJson(entry.getValue()));
            if (++i < map.size()) {
                sb.append(',');
            }
            sb.append('\n');
        }
        sb.append('}');
        return sb.toString();
    }

    private @NotNull DataSourceProviderMode resolveProviderMode() {
        if (dbBridge == null) {
            return DataSourceProviderMode.NONE;
        }
        return dbBridge.getProviderMode();
    }

    private boolean isInlineExecutionAllowed() {
        return dbBridge != null && dbBridge.supportsInlineExecution();
    }

    private void applyProviderModeUi() {
        DataSourceProviderMode mode = resolveProviderMode();
        boolean isMybatisX = mode == DataSourceProviderMode.MYBATISX;
        boolean isDataGrip = mode == DataSourceProviderMode.DATAGRIP;
        boolean isNone = mode == DataSourceProviderMode.NONE;
        boolean inlineAllowed = isInlineExecutionAllowed();

        if (dataSourceBar != null) {
            dataSourceBar.setVisible(!isNone);
        }
        if (disabledProviderBanner != null) {
            disabledProviderBanner.setVisible(isNone);
        }
        if (maxRowsLabel != null) {
            maxRowsLabel.setVisible(inlineAllowed);
        }
        if (maxRowsCombo != null) {
            maxRowsCombo.setVisible(inlineAllowed);
        }
        if (executeButton != null) {
            executeButton.setVisible(inlineAllowed);
            executeButton.putClientProperty(DialogWrapper.DEFAULT_ACTION, inlineAllowed ? Boolean.TRUE : null);
        }
        if (stopButton != null) {
            stopButton.setVisible(inlineAllowed);
        }
        if (openConsoleButton != null) {
            openConsoleButton.setVisible(isDataGrip);
            openConsoleButton.putClientProperty(DialogWrapper.DEFAULT_ACTION, null);
        }
        copyOptionButton.putClientProperty(DialogWrapper.DEFAULT_ACTION, isNone ? Boolean.TRUE : null);

        if (manageDsButton != null) {
            manageDsButton.setToolTipText(MybatisXBundle.message(
                isMybatisX ? "sqlConvert.tooltip.manageDataSources" : "sqlConvert.tooltip.openDataSourceSettings"
            ));
        }
        if (emptyDsLabel != null) {
            emptyDsLabel.setText(MybatisXBundle.message(
                isDataGrip ? "sqlConvert.banner.noDataSource" : "sqlConvert.banner.noDataSourceStandalone"
            ));
        }
        if (configureDsLink != null) {
            configureDsLink.setText(MybatisXBundle.message(
                isDataGrip ? "sqlConvert.action.openDataSourceSettings" : "sqlConvert.action.configureDataSources"
            ));
        }
        if (shortcutHintLabel != null) {
            String hintKey = inlineAllowed
                ? "sqlConvert.hint.shortcutsUltimate"
                : "sqlConvert.hint.shortcutsCommunity";
            shortcutHintLabel.setText(MybatisXBundle.message(hintKey));
        }
        if (!inlineAllowed) {
            if (sqlRunning) {
                cancelRunningExecution();
            }
            verticalSplitter.setSecondComponent(null);
            if (extractorSelectorButton != null) {
                extractorSelectorButton.setVisible(false);
            }
        }
        updateExportExcelState();
    }

    private void reloadDataSources(boolean isInitialLoad) {
        if (dbBridge == null || dataSourceSelector == null || schemaCombo == null) {
            return;
        }
        if (resolveProviderMode() == DataSourceProviderMode.NONE) {
            updatingDataSourceCombos = true;
            try {
                dataSourceSelector.setDataSources(List.of(), null, null);
                schemaCombo.setModel(new DefaultComboBoxModel<>(new SchemaDescriptor[]{
                    new SchemaDescriptor("", MybatisXBundle.message("sqlConvert.schema.default"))
                }));
                schemaCombo.setEnabled(false);
            } finally {
                updatingDataSourceCombos = false;
            }
            completionContext.setTarget(null, null);
            updateInferredDialect(null);
            if (noDataSourceBanner != null) {
                noDataSourceBanner.setVisible(false);
            }
            if (executeButton != null) {
                executeButton.setEnabled(false);
            }
            if (openConsoleButton != null) {
                openConsoleButton.setEnabled(false);
            }
            return;
        }
        XmlDataSourceContext context = ReadAction.compute(
            () -> XmlDataSourceContextResolver.resolve(project, sourceFile, source)
        );
        this.dataSourceContext = context;
        String scopeKey = context.getScopeKey();

        List<DataSourceDescriptor> rawDataSources = ReadAction.compute(dbBridge::listDataSources);
        Map<String, Map<String, Integer>> tableHits = context.getReferencedTableNames().isEmpty()
            ? Map.of()
            : ReadAction.compute(() -> dbBridge.matchTablesByDataSource(context.getReferencedTableNames()));

        DataSourceDescriptor currentDs = dataSourceSelector.getSelectedDataSource();
        SchemaDescriptor currentSchema = (SchemaDescriptor) schemaCombo.getSelectedItem();

        String preferredId;
        String confirmedDsId = null;
        String confirmedSchemaKey = null;
        Map<String, String> savedSchemasByDs = new LinkedHashMap<>();
        if (isInitialLoad) {
            ProjectMapperDataSourceService projectDsService = ProjectMapperDataSourceService.getInstance(project);
            String filePath = sourceFile != null ? sourceFile.getPath() : null;
            String stmtId = source.getStatementId();
            ProjectMapperDataSourceService.ResolvedBinding resolvedBinding = projectDsService != null
                ? projectDsService.resolveEffectiveBinding(filePath, stmtId)
                : null;
            if (resolvedBinding != null) {
                confirmedDsId = resolvedBinding.dataSourceId();
                confirmedSchemaKey = resolvedBinding.normalizedSchemaKey();
            }
            preferredId = confirmedDsId != null ? confirmedDsId : SqlVariableSessionStore.getLastDataSourceId(project, scopeKey);
            for (DataSourceDescriptor ds : rawDataSources) {
                String savedSchema = SqlVariableSessionStore.getLastSchemaKey(project, scopeKey, ds.id());
                if (savedSchema != null && !savedSchema.isBlank()) {
                    savedSchemasByDs.put(ds.id(), savedSchema);
                }
            }
            if (confirmedDsId != null && confirmedSchemaKey != null && !confirmedSchemaKey.isBlank()) {
                savedSchemasByDs.put(confirmedDsId, confirmedSchemaKey);
            }
        } else {
            preferredId = currentDs != null ? currentDs.id() : null;
            if (preferredId != null && currentSchema != null && !currentSchema.key().isBlank()) {
                savedSchemasByDs.put(preferredId, currentSchema.key());
            }
        }

        String tagLower = source.getTagName().toLowerCase(Locale.ROOT);
        boolean sqlIsMutating = "insert".equals(tagLower) || "update".equals(tagLower) || "delete".equals(tagLower);

        DataSourceRanker.RankResult rankResult = DataSourceRanker.rank(
            rawDataSources,
            context,
            tableHits,
            preferredId,
            savedSchemasByDs,
            sqlIsMutating
        );
        this.lastRankResult = rankResult;

        List<DataSourceDescriptor> dataSources = rankResult.rankedDataSources();
        DataSourceDescriptor selected = rankResult.recommendedDataSource();
        String recommendedSchemaKey = selected != null ? rankResult.getRecommendedSchema(selected.id()) : null;

        if (isInitialLoad && confirmedDsId != null) {
            for (DataSourceDescriptor ds : dataSources) {
                if (Objects.equals(ds.id(), confirmedDsId)) {
                    selected = ds;
                    if (confirmedSchemaKey != null && !confirmedSchemaKey.isBlank()) {
                        recommendedSchemaKey = confirmedSchemaKey;
                    }
                    break;
                }
            }
        }

        updatingDataSourceCombos = true;
        try {
            dataSourceSelector.setDataSources(dataSources, selected, recommendedSchemaKey);
        } finally {
            updatingDataSourceCombos = false;
        }

        boolean hasDs = selected != null;
        if (noDataSourceBanner != null) {
            noDataSourceBanner.setVisible(!hasDs);
        }
        if (executeButton != null) {
            executeButton.setEnabled(hasDs && activeCancelHook.get() == null);
        }
        if (openConsoleButton != null) {
            openConsoleButton.setEnabled(hasDs && dbBridge.supportsOpenInConsole(selected.id()));
        }
        schemaCombo.setEnabled(hasDs);

        if (hasDs) {
            completionContext.invalidateCache();
            onDataSourceSelected(selected, recommendedSchemaKey, false);
        } else {
            completionContext.setTarget(null, null);
            updateInferredDialect(null);
            schemaCombo.setModel(new DefaultComboBoxModel<>(new SchemaDescriptor[]{
                new SchemaDescriptor("", MybatisXBundle.message("sqlConvert.schema.default"))
            }));
        }
    }

    private void onDataSourceSelected(@NotNull DataSourceDescriptor selected,
                                      @Nullable String explicitSchemaKey,
                                      boolean persistSelection) {
        if (dbBridge == null || dataSourceSelector == null || schemaCombo == null) {
            return;
        }
        String scopeKey = currentScopeKey();
        if (persistSelection) {
            SqlVariableSessionStore.setLastDataSourceId(project, scopeKey, selected.id());
        }

        List<SchemaDescriptor> schemas = !selected.schemas().isEmpty()
            ? selected.schemas()
            : ReadAction.compute(() -> dbBridge.listSchemas(selected.id()));

        String targetSchemaKey;
        if (explicitSchemaKey != null) {
            targetSchemaKey = explicitSchemaKey;
        } else {
            String savedForDs = SqlVariableSessionStore.getLastSchemaKey(project, scopeKey, selected.id());
            if (savedForDs != null && !savedForDs.isBlank()) {
                targetSchemaKey = savedForDs;
            } else {
                targetSchemaKey = lastRankResult != null ? lastRankResult.getRecommendedSchema(selected.id()) : null;
            }
        }

        updatingDataSourceCombos = true;
        try {
            DefaultComboBoxModel<SchemaDescriptor> schemaModel = new DefaultComboBoxModel<>();
            SchemaDescriptor defaultItem = new SchemaDescriptor("", MybatisXBundle.message("sqlConvert.schema.default"));
            SchemaDescriptor chosen = null;
            SchemaDescriptor firstNonSystem = null;

            // Place ranked schemas FIRST (highest likelihood at the top), and <Default> at the bottom.
            for (SchemaDescriptor s : schemas) {
                schemaModel.addElement(s);
                if (firstNonSystem == null && !DataSourceRanker.isSystemSchema(s.key())) {
                    firstNonSystem = s;
                }
                if (targetSchemaKey != null && !targetSchemaKey.isBlank() && Objects.equals(s.key(), targetSchemaKey)) {
                    chosen = s;
                }
            }
            schemaModel.addElement(defaultItem);

            if (chosen == null) {
                if (explicitSchemaKey != null && !explicitSchemaKey.isBlank()) {
                    chosen = new SchemaDescriptor(explicitSchemaKey, explicitSchemaKey, AllIcons.Nodes.DataSchema);
                    schemaModel.insertElementAt(chosen, 0);
                } else if (explicitSchemaKey != null && explicitSchemaKey.isBlank()) {
                    chosen = defaultItem;
                } else if (schemas.size() == 1) {
                    // Only 1 schema exists -> directly fill it in
                    chosen = schemas.get(0);
                } else if (firstNonSystem != null) {
                    // Multiple schemas -> auto-select the highest-likelihood non-system schema
                    chosen = firstNonSystem;
                } else {
                    chosen = defaultItem;
                }
            }

            schemaCombo.setModel(schemaModel);
            schemaCombo.setSelectedItem(chosen);
            String effectiveSchemaKey = chosen != null && !chosen.key().isBlank() ? chosen.key() : "";
            if (persistSelection && explicitSchemaKey != null) {
                SqlVariableSessionStore.setLastSchemaKey(project, scopeKey, selected.id(), effectiveSchemaKey);
            }
            dataSourceSelector.setSelectedSchemaKey(effectiveSchemaKey);
            completionContext.setTarget(selected.id(), effectiveSchemaKey);

            String suggestedDialect = ReadAction.compute(() -> dbBridge.suggestFormatterDialect(selected.id()));
            String detectedVersion = ReadAction.compute(() -> dbBridge.getDatabaseVersion(selected.id()));
            updateInferredDialect(suggestedDialect, detectedVersion);
        } finally {
            updatingDataSourceCombos = false;
        }

        if (openConsoleButton != null) {
            boolean supportsConsole = dbBridge.supportsOpenInConsole(selected.id());
            openConsoleButton.setEnabled(supportsConsole);
            openConsoleButton.setToolTipText(MybatisXBundle.message(
                supportsConsole ? "sqlConvert.tooltip.openConsole" : "sqlConvert.tooltip.openConsoleUnavailable"
            ));
        }
        if (schemas.size() <= 1 && autoSyncedDsIds.add(selected.id())) {
            triggerBackgroundMetadataSync(selected.id());
        }

        if (!manuallyEdited) {
            regenerateSql(true);
        }
    }

    private void onManageDataSourcesClicked() {
        if (resolveProviderMode() == DataSourceProviderMode.MYBATISX) {
            openDataSourceManager();
        } else {
            openDataSourceProviderSettings();
        }
    }

    private void openDataSourceProviderSettings() {
        ShowSettingsUtil.getInstance().showSettingsDialog(project, DataSourceQueryConfigurable.class);
        applyProviderModeUi();
        reloadDataSources(false);
    }

    private void openDataSourceManager() {
        DataSourceManagerDialog dialog = new DataSourceManagerDialog(project);
        if (dialog.showAndGet()) {
            reloadDataSources(false);
        }
    }

    private void triggerBackgroundMetadataSync(@NotNull String dataSourceId) {
        if (dbBridge == null) {
            return;
        }
        dbBridge.triggerMetadataRefresh(dataSourceId, () ->
            ApplicationManager.getApplication().invokeLater(() -> {
                if (disposed || project.isDisposed() || dataSourceSelector == null) {
                    return;
                }
                DataSourceDescriptor current = dataSourceSelector.getSelectedDataSource();
                if (current != null && Objects.equals(current.id(), dataSourceId)) {
                    completionContext.invalidateCache();
                    List<SchemaDescriptor> updatedSchemas = ReadAction.compute(() -> dbBridge.listSchemas(dataSourceId));
                    if (schemaCombo != null && updatedSchemas.size() > current.schemas().size()) {
                        reloadDataSources(false);
                    }
                }
            }, ModalityState.any())
        );
    }

    private @NotNull String currentScopeKey() {
        if (dataSourceContext != null) {
            return dataSourceContext.getScopeKey();
        }
        String basePath = project.getBasePath();
        return basePath != null ? "project:" + basePath.toLowerCase(Locale.ROOT) : "project:__default__";
    }

    private void executeCurrentSql() {
        if (dbBridge == null || dataSourceSelector == null || !isInlineExecutionAllowed()) {
            return;
        }
        stopCellEditing();
        DataSourceDescriptor ds = dataSourceSelector.getSelectedDataSource();
        if (ds == null) {
            return;
        }
        String sql = getCurrentSqlText().trim();
        if (sql.isEmpty()) {
            showResultError(MybatisXBundle.message("sqlConvert.execute.emptySql"), 0);
            return;
        }

        SqlExecutionSafetyClassifier.RiskLevel risk = SqlExecutionSafetyClassifier.classify(sql);
        if (ds.readOnly() && risk != SqlExecutionSafetyClassifier.RiskLevel.READ_ONLY) {
            Messages.showWarningDialog(
                project,
                MybatisXBundle.message("sqlConvert.safety.readOnlyBlocked", ds.name()),
                MybatisXBundle.message("sqlConvert.safety.title")
            );
            return;
        }
        if (risk == SqlExecutionSafetyClassifier.RiskLevel.DANGEROUS_UNFILTERED_WRITE) {
            int answer = Messages.showYesNoDialog(
                project,
                MybatisXBundle.message("sqlConvert.safety.dangerousWriteConfirm", ds.name(), abbreviateSql(sql)),
                MybatisXBundle.message("sqlConvert.safety.dangerousTitle"),
                MybatisXBundle.message("sqlConvert.safety.executeAnyway"),
                MybatisXBundle.message("common.button.cancel"),
                Messages.getWarningIcon()
            );
            if (answer != Messages.YES) {
                return;
            }
        } else if (risk == SqlExecutionSafetyClassifier.RiskLevel.MUTATING && !skipDmlConfirmInDialog) {
            boolean confirmed = MessageDialogBuilder.yesNo(
                    MybatisXBundle.message("sqlConvert.safety.title"),
                    MybatisXBundle.message("sqlConvert.safety.dmlConfirm", ds.name(), abbreviateSql(sql))
                )
                .yesText(MybatisXBundle.message("sqlConvert.button.execute"))
                .noText(MybatisXBundle.message("common.button.cancel"))
                .icon(Messages.getQuestionIcon())
                .doNotAsk(new com.intellij.openapi.ui.DoNotAskOption.Adapter() {
                    @Override
                    public void rememberChoice(boolean isSelected, int exitCode) {
                        if (isSelected && exitCode == Messages.YES) {
                            skipDmlConfirmInDialog = true;
                        }
                    }

                    @Override
                    public @NotNull String getDoNotShowMessage() {
                        return MybatisXBundle.message("sqlConvert.safety.dontAskInDialog");
                    }
                })
                .ask(project);
            if (!confirmed) {
                return;
            }
        }

        SchemaDescriptor schema = schemaCombo != null ? (SchemaDescriptor) schemaCombo.getSelectedItem() : null;
        String schemaKey = schema != null && !schema.key().isBlank() ? schema.key() : null;
        String scopeKey = currentScopeKey();
        SqlVariableSessionStore.setLastDataSourceId(project, scopeKey, ds.id());
        SqlVariableSessionStore.setLastSchemaKey(project, scopeKey, ds.id(), schemaKey != null ? schemaKey : "");
        Integer maxRowsObj = maxRowsCombo != null ? (Integer) maxRowsCombo.getSelectedItem() : 200;
        int maxRows = maxRowsObj != null ? maxRowsObj : 200;

        long seq = executionSeq.incrementAndGet();
        activeCancelHook.set(null);
        setRunningState(true);
        ensureResultPanelExpanded();
        if (resultStatusLabel != null) {
            resultStatusLabel.setIcon(AllIcons.Process.Step_1);
            resultStatusLabel.setForeground(UIUtil.getLabelForeground());
            resultStatusLabel.setText(MybatisXBundle.message("sqlConvert.result.running", ds.name()));
        }
        if (extractorSelectorButton != null) {
            extractorSelectorButton.setVisible(false);
        }

        SqlExecutionRequest request = new SqlExecutionRequest(ds.id(), schemaKey, sql, maxRows);
        String taskTitle = MybatisXBundle.message("sqlConvert.result.running", ds.name());
        ProgressManager.getInstance().run(new Task.Backgroundable(project, taskTitle, true) {
            private final AtomicReference<Runnable> stmtCancelHook = new AtomicReference<>();
            private volatile Runnable combinedCancelHook;

            @Override
            public void onCancel() {
                Runnable stmtCancel = stmtCancelHook.getAndSet(null);
                if (stmtCancel != null) {
                    ApplicationManager.getApplication().executeOnPooledThread(stmtCancel);
                }
                if (executionSeq.compareAndSet(seq, seq + 1)) {
                    long cancelledSeq = seq + 1;
                    Runnable combined = combinedCancelHook;
                    if (combined != null) {
                        activeCancelHook.compareAndSet(combined, null);
                    }
                    ApplicationManager.getApplication().invokeLater(() -> {
                        if (disposed || executionSeq.get() != cancelledSeq) {
                            return;
                        }
                        setRunningState(false);
                        if (resultStatusLabel != null) {
                            resultStatusLabel.setIcon(AllIcons.General.Warning);
                            resultStatusLabel.setForeground(WARNING_FG);
                            resultStatusLabel.setText(MybatisXBundle.message("sqlConvert.result.cancelled"));
                        }
                    }, ModalityState.any());
                }
            }

            @Override
            public void run(@NotNull ProgressIndicator indicator) {
                indicator.setIndeterminate(true);
                Runnable combined = () -> {
                    indicator.cancel();
                    Runnable stmtCancel = stmtCancelHook.getAndSet(null);
                    if (stmtCancel != null) {
                        stmtCancel.run();
                    }
                };
                combinedCancelHook = combined;
                activeCancelHook.set(combined);
                if (disposed || executionSeq.get() != seq) {
                    activeCancelHook.compareAndSet(combined, null);
                    indicator.cancel();
                    return;
                }
                SqlExecutionOutcome outcome = dbBridge.executeSql(request, hook -> {
                    if (executionSeq.get() == seq && !indicator.isCanceled()) {
                        stmtCancelHook.set(hook);
                    } else if (hook != null) {
                        ApplicationManager.getApplication().executeOnPooledThread(hook);
                    }
                });
                stmtCancelHook.set(null);
                if (indicator.isCanceled()) {
                    activeCancelHook.compareAndSet(combined, null);
                    return;
                }
                ApplicationManager.getApplication().invokeLater(() -> {
                    if (disposed || executionSeq.get() != seq) {
                        return;
                    }
                    activeCancelHook.set(null);
                    setRunningState(false);
                    ConvertXmlToSqlDialog.this.lastExecutedRequest = request;
                    displayExecutionOutcome(outcome);
                }, ModalityState.any());
            }
        });
    }

    private void cancelRunningExecution() {
        Runnable cancel = activeCancelHook.getAndSet(null);
        executionSeq.incrementAndGet();
        setRunningState(false);
        if (resultStatusLabel != null) {
            resultStatusLabel.setIcon(AllIcons.General.Warning);
            resultStatusLabel.setForeground(WARNING_FG);
            resultStatusLabel.setText(MybatisXBundle.message("sqlConvert.result.cancelled"));
        }
        if (cancel != null) {
            ApplicationManager.getApplication().executeOnPooledThread(cancel);
        }
    }

    private void openCurrentSqlInConsole() {
        if (dbBridge == null || dataSourceSelector == null) {
            return;
        }
        stopCellEditing();
        DataSourceDescriptor ds = dataSourceSelector.getSelectedDataSource();
        if (ds == null) {
            return;
        }
        SchemaDescriptor schema = schemaCombo != null ? (SchemaDescriptor) schemaCombo.getSelectedItem() : null;
        String schemaKey = schema != null && !schema.key().isBlank() ? schema.key() : null;
        String scopeKey = currentScopeKey();
        SqlVariableSessionStore.setLastDataSourceId(project, scopeKey, ds.id());
        SqlVariableSessionStore.setLastSchemaKey(project, scopeKey, ds.id(), schemaKey != null ? schemaKey : "");
        String sql = getCurrentSqlText();
        boolean opened = dbBridge.openInConsole(ds.id(), schemaKey, sql);
        if (opened) {
            showFeedbackMessage(MybatisXBundle.message("sqlConvert.console.opened", ds.name()));
        } else {
            Messages.showWarningDialog(
                project,
                MybatisXBundle.message("sqlConvert.console.openFailed"),
                MybatisXBundle.message("sqlConvert.button.openConsole")
            );
        }
    }

    private void setRunningState(boolean running) {
        this.sqlRunning = running;
        boolean hasDs = dataSourceSelector != null && dataSourceSelector.getSelectedDataSource() != null;
        if (executeButton != null) {
            executeButton.setEnabled(!running && hasDs);
        }
        if (stopButton != null) {
            stopButton.setEnabled(running);
        }
        if (dataSourceSelector != null) {
            dataSourceSelector.setEnabled(!running);
        }
        if (schemaCombo != null) {
            schemaCombo.setEnabled(!running && hasDs);
        }
        updateExportExcelState();
    }

    private void ensureResultPanelExpanded() {
        if (resultPanel != null && verticalSplitter.getSecondComponent() == null) {
            verticalSplitter.setSecondComponent(resultPanel);
            verticalSplitter.setProportion(0.56f);
            verticalSplitter.revalidate();
        }
    }

    private void displayExecutionOutcome(@NotNull SqlExecutionOutcome outcome) {
        this.lastExecutionOutcome = outcome;
        this.cachedTableComments.clear();
        ensureResultPanelExpanded();
        if (!outcome.success()) {
            showResultError(outcome.errorMessage() != null ? outcome.errorMessage() : "Unknown error", outcome.durationMs());
            return;
        }
        if (outcome.hasResultSet()) {
            if (resultTablePanel != null && resultCardLayout != null && resultCardsPanel != null) {
                resultTablePanel.setOutcome(outcome);
                resultCardLayout.show(resultCardsPanel, CARD_TABLE);
            }
            if (resultStatusLabel != null) {
                resultStatusLabel.setIcon(AllIcons.General.InspectionsOK);
                resultStatusLabel.setForeground(SUCCESS_FG);
                resultStatusLabel.setText(outcome.truncated()
                    ? MybatisXBundle.message("sqlConvert.result.querySuccessTruncated", outcome.rows().size(), outcome.durationMs())
                    : MybatisXBundle.message("sqlConvert.result.querySuccess", outcome.rows().size(), outcome.durationMs()));
            }
            boolean hasRows = !outcome.rows().isEmpty();
            if (extractorSelectorButton != null) {
                extractorSelectorButton.setHasComputedOrGeneratedMetadata(
                    resultTablePanel != null && resultTablePanel.hasComputedOrGeneratedMetadata()
                );
                if (resultTablePanel != null) {
                    extractorSelectorButton.setTableMetadata(
                        resultTablePanel.getTableKeys(),
                        resultTablePanel.getColumnNames()
                    );
                }
                extractorSelectorButton.refreshFromRegistry();
                extractorSelectorButton.setVisible(hasRows);
            }
        } else {
            String msg = MybatisXBundle.message("sqlConvert.result.dmlSuccess", outcome.affectedRows(), outcome.durationMs());
            if (resultStatusLabel != null) {
                resultStatusLabel.setIcon(AllIcons.General.InspectionsOK);
                resultStatusLabel.setForeground(SUCCESS_FG);
                resultStatusLabel.setText(msg);
            }
            if (resultMessageArea != null && resultCardLayout != null && resultCardsPanel != null) {
                resultMessageArea.setForeground(UIUtil.getLabelForeground());
                resultMessageArea.setText(msg);
                resultMessageArea.setCaretPosition(0);
                resultCardLayout.show(resultCardsPanel, CARD_MESSAGE);
            }
            if (extractorSelectorButton != null) {
                extractorSelectorButton.setVisible(false);
            }
            if (resultSelectionSummaryLabel != null) {
                resultSelectionSummaryLabel.setVisible(false);
            }
        }
        updateExportExcelState();
        updateResultSelectionSummary();
    }

    private void updateResultSelectionSummary() {
        if (resultSelectionSummaryLabel == null) {
            return;
        }
        boolean showingTable = lastExecutionOutcome != null
            && lastExecutionOutcome.success()
            && lastExecutionOutcome.hasResultSet()
            && resultTablePanel != null;
        String summary = showingTable ? resultTablePanel.getSelectionSummaryText() : null;
        if (summary == null || summary.isBlank()) {
            resultSelectionSummaryLabel.setText("");
            resultSelectionSummaryLabel.setVisible(false);
        } else {
            resultSelectionSummaryLabel.setText("· " + summary);
            resultSelectionSummaryLabel.setVisible(true);
        }
    }

    private void showResultError(@NotNull String errorMessage, long durationMs) {
        if (resultSelectionSummaryLabel != null) {
            resultSelectionSummaryLabel.setVisible(false);
        }
        if (lastExecutionOutcome != null && lastExecutionOutcome.success()) {
            lastExecutionOutcome = null;
        }
        this.cachedTableComments.clear();
        ensureResultPanelExpanded();
        if (resultStatusLabel != null) {
            resultStatusLabel.setIcon(AllIcons.General.Error);
            resultStatusLabel.setForeground(ERROR_FG);
            resultStatusLabel.setText(MybatisXBundle.message("sqlConvert.result.failed", durationMs));
        }
        if (resultMessageArea != null && resultCardLayout != null && resultCardsPanel != null) {
            resultMessageArea.setForeground(ERROR_FG);
            resultMessageArea.setText(errorMessage);
            resultMessageArea.setCaretPosition(0);
            resultCardLayout.show(resultCardsPanel, CARD_MESSAGE);
        }
        if (extractorSelectorButton != null) {
            extractorSelectorButton.setVisible(false);
        }
        updateExportExcelState();
    }

    private void copyCurrentSql(@NotNull CopyMode mode) {
        stopCellEditing();
        String currentSql = getCurrentSqlText().trim();
        String textToCopy;
        String feedbackKey;
        switch (mode) {
            case SINGLE_LINE -> {
                textToCopy = MybatisXmlSqlConverter.toSingleLineSql(currentSql);
                feedbackKey = "sqlConvert.feedback.copiedSingleLine";
            }
            case PARAMETERIZED -> {
                if (lastConversionResult != null && !manuallyEdited) {
                    textToCopy = MybatisXmlSqlConverter.formatParameterizedCopyText(lastConversionResult);
                } else {
                    textToCopy = currentSql;
                }
                feedbackKey = "sqlConvert.feedback.copiedParameterized";
            }
            default -> {
                textToCopy = currentSql;
                feedbackKey = "sqlConvert.feedback.copied";
            }
        }
        CopyPasteManager.getInstance().setContents(new StringSelection(textToCopy));
        showFeedbackMessage(MybatisXBundle.message(feedbackKey));
    }

    private @NotNull Action createExcelMainAction(@NotNull ExcelExportDefaultScope defaultScope) {
        if (defaultScope == ExcelExportDefaultScope.SELECTED) {
            return new AbstractAction(
                MybatisXBundle.message("sqlConvert.button.exportExcelSelectedShort"),
                AllIcons.ToolbarDecorator.Export
            ) {
                @Override
                public void actionPerformed(ActionEvent e) {
                    exportResultsToExcel(ExcelExportScope.SELECTED);
                }
            };
        }
        return new AbstractAction(
            MybatisXBundle.message("sqlConvert.button.exportExcelAllShort"),
            AllIcons.ToolbarDecorator.Export
        ) {
            @Override
            public void actionPerformed(ActionEvent e) {
                exportResultsToExcel(ExcelExportScope.ALL);
            }
        };
    }

    private @NotNull List<AnAction> buildExcelExportOptionActions() {
        List<AnAction> options = new ArrayList<>(10);
        options.add(Separator.create(MybatisXBundle.message("sqlConvert.export.menu.scopeSection")));
        options.add(createExcelScopeToggleAction(ExcelExportDefaultScope.ALL));
        options.add(createExcelScopeToggleAction(ExcelExportDefaultScope.SELECTED));
        options.add(Separator.create(MybatisXBundle.message("sqlConvert.export.menu.headerSection")));
        options.add(createExcelHeaderModeToggleAction(ExcelExportHeaderMode.ORIGINAL_NAME));
        options.add(createExcelHeaderModeToggleAction(ExcelExportHeaderMode.COLUMN_COMMENT));
        options.add(Separator.create(MybatisXBundle.message("sqlConvert.export.menu.extraSection")));
        options.add(createExcelOriginalSqlToggleAction());
        options.add(Separator.create());
        options.add(createOpenExcelExportSettingsAction());
        return options;
    }

    private @NotNull AnAction createExcelScopeToggleAction(@NotNull ExcelExportDefaultScope targetScope) {
        DumbAwareToggleAction action = new DumbAwareToggleAction(
            () -> MybatisXBundle.message(targetScope.getSettingBundleKey())
        ) {
            @Override
            public @NotNull ActionUpdateThread getActionUpdateThread() {
                return ActionUpdateThread.EDT;
            }

            @Override
            public boolean isSelected(@NotNull AnActionEvent e) {
                return MybatisXSettings.getInstance().getExcelExport().resolveDefaultScope() == targetScope;
            }

            @Override
            public void setSelected(@NotNull AnActionEvent e, boolean state) {
                switchExcelExportScope(targetScope);
            }
        };
        action.getTemplatePresentation().setKeepPopupOnPerform(KeepPopupOnPerform.Never);
        return action;
    }

    private @NotNull AnAction createExcelHeaderModeToggleAction(@NotNull ExcelExportHeaderMode targetMode) {
        DumbAwareToggleAction action = new DumbAwareToggleAction(
            () -> MybatisXBundle.message(targetMode.getBundleKey())
        ) {
            @Override
            public @NotNull ActionUpdateThread getActionUpdateThread() {
                return ActionUpdateThread.EDT;
            }

            @Override
            public boolean isSelected(@NotNull AnActionEvent e) {
                return MybatisXSettings.getInstance().getExcelExport().resolveHeaderMode() == targetMode;
            }

            @Override
            public void setSelected(@NotNull AnActionEvent e, boolean state) {
                switchExcelExportHeaderMode(targetMode);
            }
        };
        action.getTemplatePresentation().setKeepPopupOnPerform(KeepPopupOnPerform.Never);
        return action;
    }

    private @NotNull AnAction createExcelOriginalSqlToggleAction() {
        DumbAwareToggleAction action = new DumbAwareToggleAction(
            () -> MybatisXBundle.message("sqlConvert.export.menu.originalSql")
        ) {
            @Override
            public @NotNull ActionUpdateThread getActionUpdateThread() {
                return ActionUpdateThread.EDT;
            }

            @Override
            public boolean isSelected(@NotNull AnActionEvent e) {
                return MybatisXSettings.getInstance().getExcelExport().resolveExportOriginalSql();
            }

            @Override
            public void setSelected(@NotNull AnActionEvent e, boolean state) {
                switchExcelExportOriginalSql(state);
            }
        };
        action.getTemplatePresentation().setKeepPopupOnPerform(KeepPopupOnPerform.Never);
        return action;
    }

    private @NotNull AnAction createOpenExcelExportSettingsAction() {
        return new DumbAwareAction(
            () -> MybatisXBundle.message("sqlConvert.button.exportExcelSettings"),
            Presentation.NULL_STRING,
            AllIcons.General.Settings
        ) {
            @Override
            public @NotNull ActionUpdateThread getActionUpdateThread() {
                return ActionUpdateThread.EDT;
            }

            @Override
            public void actionPerformed(@NotNull AnActionEvent e) {
                ShowSettingsUtil.getInstance().showSettingsDialog(project, ExcelExportConfigurable.class);
                applyExcelExportButtonConfig();
            }
        };
    }

    private void switchExcelExportScope(@NotNull ExcelExportDefaultScope targetScope) {
        MybatisXSettings.getInstance().updateExcelExportDefaultScope(targetScope);
        showExcelExportRuleFeedback();
    }

    private void switchExcelExportHeaderMode(@NotNull ExcelExportHeaderMode targetMode) {
        MybatisXSettings.getInstance().updateExcelExportHeaderMode(targetMode);
        showExcelExportRuleFeedback();
    }

    private void switchExcelExportOriginalSql(boolean enabled) {
        MybatisXSettings.getInstance().updateExcelExportOriginalSql(enabled);
        showExcelExportRuleFeedback();
    }

    private void showExcelExportRuleFeedback() {
        ExcelExportSettingsState state = MybatisXSettings.getInstance().getExcelExport();
        String scopeText = MybatisXBundle.message(state.resolveDefaultScope().getButtonBundleKey());
        String headerText = MybatisXBundle.message(state.resolveHeaderMode().getBundleKey());
        String originalSqlText = MybatisXBundle.message(
            state.resolveExportOriginalSql()
                ? "sqlConvert.export.originalSql.on"
                : "sqlConvert.export.originalSql.off"
        );
        showFeedbackMessage(MybatisXBundle.message(
            "sqlConvert.feedback.exportRuleSwitched",
            scopeText,
            headerText,
            originalSqlText
        ));
    }

    private void applyExcelExportButtonConfig() {
        if (exportExcelOptionButton == null) {
            return;
        }
        ExcelExportSettingsState excelSettings = MybatisXSettings.getInstance().getExcelExport();
        ExcelExportDefaultScope defaultScope = excelSettings.resolveDefaultScope();
        this.exportExcelMainAction = createExcelMainAction(defaultScope);
        exportExcelOptionButton.setAction(exportExcelMainAction);
        exportExcelOptionButton.setOptions(buildExcelExportOptionActions());
        exportExcelOptionButton.setOptionTooltipText(
            MybatisXBundle.message("sqlConvert.tooltip.exportExcelDropdown")
        );
        updateExportExcelState();
        exportExcelOptionButton.revalidate();
        exportExcelOptionButton.repaint();
    }

    private void updateExportExcelState() {
        if (exportExcelOptionButton == null) {
            return;
        }
        boolean inlineAllowed = isInlineExecutionAllowed();
        exportExcelOptionButton.setVisible(inlineAllowed);
        if (!inlineAllowed) {
            exportExcelOptionButton.setEnabled(false);
            return;
        }
        boolean hasResultSet = !sqlRunning
            && lastExecutionOutcome != null
            && lastExecutionOutcome.success()
            && lastExecutionOutcome.hasResultSet()
            && !lastExecutionOutcome.columnNames().isEmpty()
            && resultTablePanel != null
            && resultTablePanel.hasResultColumns();
        ExcelExportSettingsState excelSettings = MybatisXSettings.getInstance().getExcelExport();
        ExcelExportDefaultScope defaultScope = excelSettings.resolveDefaultScope();
        ExcelExportHeaderMode headerMode = excelSettings.resolveHeaderMode();

        if (exportExcelMainAction != null) {
            // Keep main button (and dropdown arrow) enabled whenever results exist so switching rules is always reachable
            exportExcelMainAction.setEnabled(hasResultSet);
        }
        exportExcelOptionButton.setEnabled(hasResultSet);
        if (hasResultSet) {
            String mainText = MybatisXBundle.message(defaultScope.getButtonBundleKey());
            String headerText = MybatisXBundle.message(headerMode.getBundleKey());
            String originalSqlText = MybatisXBundle.message(
                excelSettings.resolveExportOriginalSql()
                    ? "sqlConvert.export.originalSql.on"
                    : "sqlConvert.export.originalSql.off"
            );
            exportExcelOptionButton.setToolTipText(MybatisXBundle.message(
                "sqlConvert.tooltip.exportExcelReadyConfigured",
                mainText,
                headerText,
                originalSqlText
            ));
        } else {
            exportExcelOptionButton.setToolTipText(MybatisXBundle.message("sqlConvert.tooltip.exportExcelDisabled"));
        }
    }

    private void exportResultsToExcel(@NotNull ExcelExportScope scope) {
        if (resultTablePanel == null
            || lastExecutionOutcome == null
            || !lastExecutionOutcome.success()
            || !lastExecutionOutcome.hasResultSet()
            || lastExecutionOutcome.columnNames().isEmpty()) {
            showFeedbackMessage(MybatisXBundle.message("sqlConvert.export.noResult"), WARNING_FG);
            return;
        }

        boolean selectionOnly = scope == ExcelExportScope.SELECTED;
        ResultSelectionData snapshotToWrite = null;
        SqlExecutionRequest fullQueryRequest = null;

        if (selectionOnly) {
            snapshotToWrite = resultTablePanel.buildSelectionData(false);
            if (snapshotToWrite == null || snapshotToWrite.isEmpty()) {
                showFeedbackMessage(MybatisXBundle.message("sqlConvert.export.noSelection"), WARNING_FG);
                return;
            }
        } else {
            if (lastExecutionOutcome.truncated()
                && lastExecutedRequest != null
                && dbBridge != null
                && SqlExecutionSafetyClassifier.classify(lastExecutedRequest.sql()) == SqlExecutionSafetyClassifier.RiskLevel.READ_ONLY) {
                int loadedRows = lastExecutionOutcome.rows().size();
                int choice = Messages.showYesNoCancelDialog(
                    project,
                    MybatisXBundle.message("sqlConvert.export.truncatedPrompt", lastExecutedRequest.maxRows(), loadedRows),
                    MybatisXBundle.message("sqlConvert.export.truncatedTitle"),
                    MybatisXBundle.message("sqlConvert.export.requeryAll"),
                    MybatisXBundle.message("sqlConvert.export.exportLoadedOnly", loadedRows),
                    MybatisXBundle.message("common.button.cancel"),
                    Messages.getQuestionIcon()
                );
                if (choice == Messages.CANCEL) {
                    return;
                }
                if (choice == Messages.YES) {
                    fullQueryRequest = new SqlExecutionRequest(
                        lastExecutedRequest.dataSourceId(),
                        lastExecutedRequest.schemaKey(),
                        lastExecutedRequest.sql(),
                        0
                    );
                }
            }
            if (fullQueryRequest == null) {
                snapshotToWrite = resultTablePanel.buildAllRowsData();
                if (snapshotToWrite == null || snapshotToWrite.getColumnCount() == 0) {
                    showFeedbackMessage(MybatisXBundle.message("sqlConvert.export.noResult"), WARNING_FG);
                    return;
                }
            }
        }

        // Resolve column comment headers right when the user clicks Export if configured to COLUMN_COMMENT
        ExcelColumnHeaderResolver.HeaderResolutionResult headerResolution = null;
        ExcelExportHeaderMode headerMode = MybatisXSettings.getInstance().getExcelExport().resolveHeaderMode();
        if (headerMode == ExcelExportHeaderMode.COLUMN_COMMENT) {
            List<ResultColumnMeta> fullCols = resultTablePanel.getAllColumnMetas();
            List<ResultColumnMeta> targetCols = selectionOnly && snapshotToWrite != null
                ? snapshotToWrite.getColumns()
                : fullCols;
            headerResolution = resolveExcelHeadersWithProgress(fullCols, targetCols);
            if (headerResolution == null) {
                // User cancelled metadata resolution progress
                showFeedbackMessage(MybatisXBundle.message("sqlConvert.feedback.exportCancelled"), WARNING_FG);
                return;
            }
            if (headerResolution.commentUnavailable()) {
                int fallbackChoice = Messages.showYesNoDialog(
                    project,
                    MybatisXBundle.message("sqlConvert.export.commentPermissionDeniedPrompt"),
                    MybatisXBundle.message("sqlConvert.export.dialogTitle"),
                    MybatisXBundle.message("sqlConvert.export.continueWithOriginalNames"),
                    MybatisXBundle.message("common.button.cancel"),
                    Messages.getWarningIcon()
                );
                if (fallbackChoice != Messages.YES) {
                    showFeedbackMessage(MybatisXBundle.message("sqlConvert.export.commentPermissionDenied"), WARNING_FG);
                    return;
                }
                headerResolution = null;
            }
        }

        Path targetPath = chooseExcelSavePath(selectionOnly);
        if (targetPath == null) {
            return;
        }

        String sheetName = ResultExcelExporter.sanitizeSheetName(resolveExportBaseName());
        boolean exportOriginalSql = MybatisXSettings.getInstance().getExcelExport().resolveExportOriginalSql();
        String executedSql = lastExecutedRequest != null ? lastExecutedRequest.sql() : getCurrentSqlText();
        final ResultExcelExporter.SqlSheetSpec finalSqlSheetSpec =
            (exportOriginalSql && executedSql != null && !executedSql.isBlank())
                ? new ResultExcelExporter.SqlSheetSpec(
                    executedSql,
                    MybatisXBundle.message("sqlConvert.export.sqlSheetName"),
                    MybatisXBundle.message("sqlConvert.export.sqlSheetHeader")
                )
                : null;
        final ResultSelectionData finalSnapshot = snapshotToWrite;
        final SqlExecutionRequest finalFullQuery = fullQueryRequest;
        final ExcelColumnHeaderResolver.HeaderResolutionResult finalHeaderResolution = headerResolution;

        ProgressManager.getInstance().run(new Task.Backgroundable(
            project,
            MybatisXBundle.message("sqlConvert.export.taskTitle"),
            true
        ) {
            private final AtomicReference<Runnable> exportCancelHook = new AtomicReference<>();

            @Override
            public void onCancel() {
                Runnable hook = exportCancelHook.getAndSet(null);
                if (hook != null) {
                    ApplicationManager.getApplication().executeOnPooledThread(hook);
                }
            }

            @Override
            public void run(@NotNull ProgressIndicator indicator) {
                indicator.setIndeterminate(true);
                try {
                    ResultSelectionData dataToExport = finalSnapshot;
                    if (finalFullQuery != null && dbBridge != null) {
                        indicator.setText(MybatisXBundle.message("sqlConvert.export.progressQuerying"));
                        SqlExecutionOutcome fullOutcome = dbBridge.executeSql(finalFullQuery, hook -> {
                            exportCancelHook.set(hook);
                            if (indicator.isCanceled() && hook != null) {
                                hook.run();
                            }
                        });
                        exportCancelHook.set(null);
                        indicator.checkCanceled();
                        if (!fullOutcome.success()) {
                            String err = fullOutcome.errorMessage() != null && !fullOutcome.errorMessage().isBlank()
                                ? fullOutcome.errorMessage()
                                : "Unknown error";
                            throw new IllegalStateException(err);
                        }
                        if (!fullOutcome.hasResultSet() || fullOutcome.columnNames().isEmpty()) {
                            throw new IllegalStateException(MybatisXBundle.message("sqlConvert.export.noResult"));
                        }
                        dataToExport = ResultExcelExporter.fromOutcome(fullOutcome);
                    }
                    if (dataToExport == null) {
                        throw new IllegalStateException(MybatisXBundle.message("sqlConvert.export.noResult"));
                    }
                    if (finalHeaderResolution != null) {
                        dataToExport = finalHeaderResolution.applyTo(dataToExport);
                    }
                    indicator.checkCanceled();
                    indicator.setText(MybatisXBundle.message("sqlConvert.export.progressWriting", dataToExport.getRowCount()));
                    ResultExcelExporter.ExportSummary summary = ResultExcelExporter.export(
                        dataToExport,
                        targetPath,
                        sheetName,
                        finalSqlSheetSpec,
                        indicator::checkCanceled
                    );
                    LocalFileSystem.getInstance().refreshAndFindFileByNioFile(targetPath);
                    ApplicationManager.getApplication().invokeLater(() -> {
                        if (!disposed) {
                            String fileName = targetPath.getFileName() != null
                                ? targetPath.getFileName().toString()
                                : targetPath.toString();
                            showFeedbackMessage(
                                MybatisXBundle.message(
                                    "sqlConvert.feedback.exportedExcel",
                                    summary.rowCount(),
                                    summary.columnCount(),
                                    fileName
                                ),
                                SUCCESS_FG,
                                targetPath.toString()
                            );
                        }
                        notifyExcelExportSuccess(targetPath, summary);
                    }, ModalityState.any());
                } catch (ProcessCanceledException pce) {
                    ApplicationManager.getApplication().invokeLater(() -> {
                        if (!disposed) {
                            showFeedbackMessage(MybatisXBundle.message("sqlConvert.feedback.exportCancelled"), WARNING_FG);
                        }
                    }, ModalityState.any());
                    throw pce;
                } catch (Throwable ex) {
                    String errMsg = ex.getMessage() != null && !ex.getMessage().isBlank()
                        ? ex.getMessage()
                        : ex.getClass().getSimpleName();
                    ApplicationManager.getApplication().invokeLater(() -> {
                        if (!disposed) {
                            Messages.showErrorDialog(
                                project,
                                MybatisXBundle.message("sqlConvert.export.failed", errMsg),
                                MybatisXBundle.message("sqlConvert.export.dialogTitle")
                            );
                        }
                    }, ModalityState.any());
                }
            }
        });
    }

    private @Nullable ExcelColumnHeaderResolver.HeaderResolutionResult resolveExcelHeadersWithProgress(
        @NotNull List<ResultColumnMeta> fullCols,
        @NotNull List<ResultColumnMeta> targetCols
    ) {
        String executedSql = lastExecutedRequest != null ? lastExecutedRequest.sql() : getCurrentSqlText();
        String dialectId = lastExecutionOutcome != null && lastExecutionOutcome.dialectId() != null
            ? lastExecutionOutcome.dialectId()
            : getEffectiveDialectName();
        String defaultSchema = lastExecutedRequest != null && lastExecutedRequest.schemaKey() != null
            ? lastExecutedRequest.schemaKey()
            : (lastExecutionOutcome != null ? lastExecutionOutcome.inferredSchemaName() : null);
        DataSourceDescriptor selectedDs = dataSourceSelector != null ? dataSourceSelector.getSelectedDataSource() : null;
        String dsId = lastExecutedRequest != null
            ? lastExecutedRequest.dataSourceId()
            : (selectedDs != null ? selectedDs.id() : null);

        AtomicReference<ExcelColumnHeaderResolver.HeaderResolutionResult> resultRef = new AtomicReference<>();
        boolean completed = ProgressManager.getInstance().runProcessWithProgressSynchronously(() -> {
            ExcelColumnHeaderResolver.HeaderResolutionResult res = ExcelColumnHeaderResolver.resolve(
                fullCols,
                targetCols,
                executedSql,
                dialectId,
                defaultSchema,
                tables -> fetchCommentsWithCache(dsId, defaultSchema, tables),
                project
            );
            resultRef.set(res);
        }, MybatisXBundle.message("sqlConvert.export.progressLoadingComments"), true, project);
        return completed ? resultRef.get() : null;
    }

    private @NotNull ColumnCommentLookupResult fetchCommentsWithCache(
        @Nullable String dataSourceId,
        @Nullable String defaultSchema,
        @NotNull java.util.Collection<TableColumnLookup> tables
    ) {
        if (tables.isEmpty()) {
            return ColumnCommentLookupResult.empty();
        }
        List<TableColumnLookup> uncached = new ArrayList<>();
        synchronized (cachedTableComments) {
            for (TableColumnLookup t : tables) {
                Map<String, String> existing = cachedTableComments.get(t.tableName().trim().toLowerCase(Locale.ROOT));
                if (existing == null || existing.isEmpty()) {
                    uncached.add(t);
                }
            }
        }
        boolean accessible = !uncached.isEmpty() ? false : true;
        boolean permissionDenied = false;
        String failureReason = null;
        if (!uncached.isEmpty() && dbBridge != null && dataSourceId != null && !dataSourceId.isBlank()) {
            ColumnCommentLookupResult fetched = dbBridge.fetchColumnComments(dataSourceId, defaultSchema, uncached);
            accessible = fetched.metadataAccessible();
            permissionDenied = fetched.permissionDenied();
            failureReason = fetched.failureReason();
            synchronized (cachedTableComments) {
                for (Map.Entry<String, Map<String, String>> entry : fetched.commentsByTableAndColumn().entrySet()) {
                    if (entry.getValue() == null || entry.getValue().isEmpty()) {
                        continue;
                    }
                    cachedTableComments
                        .computeIfAbsent(entry.getKey(), k -> new LinkedHashMap<>())
                        .putAll(entry.getValue());
                }
            }
        }
        Map<String, Map<String, String>> snapshot = new LinkedHashMap<>();
        synchronized (cachedTableComments) {
            for (Map.Entry<String, Map<String, String>> entry : cachedTableComments.entrySet()) {
                snapshot.put(entry.getKey(), new LinkedHashMap<>(entry.getValue()));
            }
        }
        return new ColumnCommentLookupResult(snapshot, accessible || !snapshot.isEmpty(), permissionDenied, failureReason);
    }

    private @Nullable Path chooseExcelSavePath(boolean selectionOnly) {
        FileSaverDescriptor descriptor = new FileSaverDescriptor(
            MybatisXBundle.message("sqlConvert.export.saveDialogTitle"),
            MybatisXBundle.message("sqlConvert.export.saveDialogDescription"),
            "xlsx"
        );
        FileSaverDialog saverDialog = FileChooserFactory.getInstance().createSaveFileDialog(descriptor, project);
        Path baseDir = resolveInitialExportDir();
        String defaultFileName = ResultExcelExporter.suggestDefaultFileName(resolveExportBaseName(), selectionOnly);
        VirtualFileWrapper wrapper = saverDialog.save(baseDir, defaultFileName);
        if (wrapper == null) {
            return null;
        }
        File selectedFile = wrapper.getFile();
        Path path = selectedFile.toPath();
        String fileName = path.getFileName() != null ? path.getFileName().toString() : defaultFileName;
        if (!fileName.toLowerCase(Locale.ROOT).endsWith(".xlsx")) {
            path = path.resolveSibling(fileName + ".xlsx");
        }
        Path normalized = path.toAbsolutePath().normalize();
        Path parent = normalized.getParent();
        if (parent != null) {
            SqlVariableSessionStore.setLastExportDir(project, parent.toString());
        }
        return normalized;
    }

    private @NotNull Path resolveInitialExportDir() {
        String lastDir = SqlVariableSessionStore.getLastExportDir(project);
        if (lastDir != null && !lastDir.isBlank()) {
            try {
                Path candidate = Path.of(lastDir);
                if (Files.isDirectory(candidate)) {
                    return candidate;
                }
            } catch (Exception ignored) {
            }
        }
        String basePath = project.getBasePath();
        if (basePath != null && !basePath.isBlank()) {
            try {
                Path candidate = Path.of(basePath);
                if (Files.isDirectory(candidate)) {
                    return candidate;
                }
            } catch (Exception ignored) {
            }
        }
        return Path.of(System.getProperty("user.home", "."));
    }

    private @NotNull String resolveExportBaseName() {
        if (!source.getStatementId().isBlank()) {
            return source.getStatementId();
        }
        if (lastExecutionOutcome != null
            && lastExecutionOutcome.inferredTableName() != null
            && !lastExecutionOutcome.inferredTableName().isBlank()) {
            return lastExecutionOutcome.inferredTableName();
        }
        return "query_result";
    }

    private void notifyExcelExportSuccess(@NotNull Path targetPath,
                                          @NotNull ResultExcelExporter.ExportSummary summary) {
        if (project.isDisposed()) {
            return;
        }
        try {
            NotificationGroup group = NotificationGroupManager.getInstance().getNotificationGroup("MybatisX Notification");
            if (group == null) {
                return;
            }
            String content = MybatisXBundle.message(
                "sqlConvert.export.notificationContent",
                summary.rowCount(),
                summary.columnCount(),
                targetPath.toString()
            );
            Notification notification = group.createNotification(
                MybatisXBundle.message("sqlConvert.export.dialogTitle"),
                content,
                NotificationType.INFORMATION
            );
            File ioFile = targetPath.toFile();
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                notification.addAction(new NotificationAction(MybatisXBundle.message("sqlConvert.export.actionOpenFile")) {
                    @Override
                    public void actionPerformed(@NotNull AnActionEvent e, @NotNull Notification n) {
                        ApplicationManager.getApplication().executeOnPooledThread(() -> {
                            try {
                                Desktop.getDesktop().open(ioFile);
                            } catch (Exception ignored) {
                            }
                        });
                        n.expire();
                    }
                });
            }
            if (RevealFileAction.isSupported()) {
                notification.addAction(new NotificationAction(MybatisXBundle.message("sqlConvert.export.actionRevealFile")) {
                    @Override
                    public void actionPerformed(@NotNull AnActionEvent e, @NotNull Notification n) {
                        RevealFileAction.openFile(ioFile);
                        n.expire();
                    }
                });
            }
            notification.notify(project);
        } catch (Throwable ignored) {
        }
    }

    private void copySelectedResult() {
        if (resultTablePanel == null || extractorSelectorButton == null) {
            return;
        }
        ResultSelectionData selection = resultTablePanel.buildSelectionData();
        if (selection == null || selection.isEmpty()) {
            showFeedbackMessage(MybatisXBundle.message("sqlConvert.feedback.noSelection"), WARNING_FG);
            return;
        }
        ExtractorDescriptor extractor = extractorSelectorButton.getActiveExtractor();
        if (!extractor.available()) {
            String reason = extractor.unavailableReason() != null
                ? extractor.unavailableReason()
                : MybatisXBundle.message("sqlConvert.extractor.unavailable");
            showFeedbackMessage(reason, ERROR_FG);
            return;
        }
        if (extractor.isScript()) {
            ApplicationManager.getApplication().executeOnPooledThread(() -> {
                try {
                    String text = DataExtractorEngine.extract(extractor, selection, project);
                    ApplicationManager.getApplication().invokeLater(() -> {
                        if (disposed) {
                            return;
                        }
                        CopyPasteManager.getInstance().setContents(new StringSelection(text));
                        showFeedbackMessage(MybatisXBundle.message(
                            "sqlConvert.feedback.copiedExtracted",
                            extractor.displayName(),
                            selection.getRowCount(),
                            selection.getColumnCount()
                        ), SUCCESS_FG);
                    }, ModalityState.any());
                } catch (Exception ex) {
                    String errMsg = ex.getMessage() != null && !ex.getMessage().isBlank()
                        ? ex.getMessage()
                        : ex.getClass().getSimpleName();
                    ApplicationManager.getApplication().invokeLater(() -> {
                        if (disposed) {
                            return;
                        }
                        Messages.showErrorDialog(
                            project,
                            MybatisXBundle.message("sqlConvert.extractor.runFailed", extractor.displayName(), errMsg),
                            MybatisXBundle.message("sqlConvert.extractor.menuTitle")
                        );
                    }, ModalityState.any());
                }
            });
            return;
        }
        try {
            String text = DataExtractorEngine.extract(extractor, selection, project);
            CopyPasteManager.getInstance().setContents(new StringSelection(text));
            showFeedbackMessage(MybatisXBundle.message(
                "sqlConvert.feedback.copiedExtracted",
                extractor.displayName(),
                selection.getRowCount(),
                selection.getColumnCount()
            ), SUCCESS_FG);
        } catch (Exception ex) {
            String errMsg = ex.getMessage() != null && !ex.getMessage().isBlank()
                ? ex.getMessage()
                : ex.getClass().getSimpleName();
            Messages.showErrorDialog(
                project,
                MybatisXBundle.message("sqlConvert.extractor.runFailed", extractor.displayName(), errMsg),
                MybatisXBundle.message("sqlConvert.extractor.menuTitle")
            );
        }
    }

    private void showFeedbackMessage(@NotNull String text) {
        showFeedbackMessage(text, SUCCESS_FG);
    }

    private void showFeedbackMessage(@NotNull String text, @NotNull Color color) {
        showFeedbackMessage(text, color, null);
    }

    private void showFeedbackMessage(@NotNull String text, @NotNull Color color, @Nullable String tooltip) {
        copyFeedbackLabel.setForeground(color);
        copyFeedbackLabel.setText(text);
        copyFeedbackLabel.setToolTipText(tooltip);
        copyFeedbackTimer.restart();
    }

    private void registerShortcuts() {
        JComponent rootPane = getRootPane();
        if (rootPane == null) {
            return;
        }
        int menuMask = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        rootPane.registerKeyboardAction(
            e -> {
                if (isInlineExecutionAllowed()
                    && executeButton != null && executeButton.isVisible() && executeButton.isEnabled()) {
                    executeCurrentSql();
                } else if (resolveProviderMode() == DataSourceProviderMode.DATAGRIP
                    && openConsoleButton != null && openConsoleButton.isVisible() && openConsoleButton.isEnabled()) {
                    openCurrentSqlInConsole();
                }
            },
            KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, menuMask),
            JComponent.WHEN_IN_FOCUSED_WINDOW
        );
        rootPane.registerKeyboardAction(
            e -> copyCurrentSql(CopyMode.EXECUTABLE),
            KeyStroke.getKeyStroke(KeyEvent.VK_C, menuMask | InputEvent.SHIFT_DOWN_MASK),
            JComponent.WHEN_IN_FOCUSED_WINDOW
        );
        rootPane.registerKeyboardAction(
            e -> onReformatSqlClicked(),
            KeyStroke.getKeyStroke(KeyEvent.VK_L, menuMask | InputEvent.ALT_DOWN_MASK),
            JComponent.WHEN_IN_FOCUSED_WINDOW
        );
    }

    private static @NotNull String abbreviateSql(@NotNull String sql) {
        String compact = sql.trim();
        return compact.length() > 320 ? compact.substring(0, 317) + "..." : compact;
    }

    @Override
    protected void dispose() {
        disposed = true;
        if (excelExportSettingsListener != null) {
            MybatisXSettings.getInstance().removeExcelExportSettingsChangeListener(excelExportSettingsListener);
        }
        if (dataSourceStateListener != null) {
            MybatisXDataSourceState.getInstance().removeChangeListener(dataSourceStateListener);
        }
        regenerateDebounceTimer.stop();
        copyFeedbackTimer.stop();
        stopCellEditing();
        SqlVariableSessionStore.saveVariables(project, source.getStatementKey(), variableValues);
        Runnable cancel = activeCancelHook.getAndSet(null);
        if (cancel != null) {
            ApplicationManager.getApplication().executeOnPooledThread(cancel);
        }
        if (sqlEditor != null && !sqlEditor.isDisposed()) {
            EditorFactory.getInstance().releaseEditor(sqlEditor);
        }
        completionContext.invalidateCache();
        super.dispose();
    }

    private final class VariableTableModel extends AbstractTableModel {
        @Override
        public int getRowCount() {
            return variableSpecs.size();
        }

        @Override
        public int getColumnCount() {
            return 4;
        }

        @Override
        public String getColumnName(int column) {
            return switch (column) {
                case COL_ENABLED -> MybatisXBundle.message("sqlConvert.table.col.enabled");
                case COL_NAME -> MybatisXBundle.message("sqlConvert.table.col.name");
                case COL_TYPE -> MybatisXBundle.message("sqlConvert.table.col.type");
                case COL_VALUE -> MybatisXBundle.message("sqlConvert.table.col.value");
                default -> "";
            };
        }

        @Override
        public Class<?> getColumnClass(int columnIndex) {
            return switch (columnIndex) {
                case COL_ENABLED -> Boolean.class;
                case COL_TYPE -> SqlVariableType.class;
                default -> String.class;
            };
        }

        @Override
        public boolean isCellEditable(int rowIndex, int columnIndex) {
            return columnIndex != COL_NAME;
        }

        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            SqlVariableSpec spec = variableSpecs.get(rowIndex);
            SqlVariableValue val = variableValues.get(spec.getName());
            return switch (columnIndex) {
                case COL_ENABLED -> val != null && val.isEnabled();
                case COL_NAME -> spec.getName();
                case COL_TYPE -> val != null ? val.getType() : spec.getType();
                case COL_VALUE -> val != null ? val.getRawText() : "";
                default -> "";
            };
        }

        @Override
        public void setValueAt(Object aValue, int rowIndex, int columnIndex) {
            if (rowIndex < 0 || rowIndex >= variableSpecs.size()) {
                return;
            }
            SqlVariableSpec spec = variableSpecs.get(rowIndex);
            SqlVariableValue val = variableValues.computeIfAbsent(
                spec.getName(), k -> new SqlVariableValue(true, spec.getType(), "")
            );
            switch (columnIndex) {
                case COL_ENABLED -> {
                    val.setEnabled(Boolean.TRUE.equals(aValue));
                    fireTableRowsUpdated(rowIndex, rowIndex);
                    regenerateSql(true);
                }
                case COL_TYPE -> {
                    if (aValue instanceof SqlVariableType newType) {
                        val.setType(newType);
                        fireTableCellUpdated(rowIndex, COL_TYPE);
                        regenerateSql(true);
                    }
                }
                case COL_VALUE -> {
                    String text = aValue == null ? "" : String.valueOf(aValue);
                    val.setRawText(text);
                    fireTableCellUpdated(rowIndex, COL_VALUE);
                    scheduleRegenerateSql();
                }
                default -> {
                }
            }
        }
    }

    private final class VariableNameCellRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                       boolean hasFocus, int row, int column) {
            JLabel label = (JLabel) super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            if (row >= 0 && row < variableSpecs.size()) {
                SqlVariableSpec spec = variableSpecs.get(row);
                SqlVariableValue val = variableValues.get(spec.getName());
                boolean enabled = val != null && val.isEnabled();
                StringBuilder display = new StringBuilder(spec.getName());
                if (spec.isRawPlaceholder()) {
                    display.append(" ${}");
                }
                if (spec.isRequired()) {
                    display.append(" *");
                }
                label.setText(display.toString());
                label.setFont(enabled ? JBFont.label().asBold() : JBFont.label());
                if (!isSelected) {
                    label.setForeground(enabled ? UIUtil.getLabelForeground() : UIUtil.getContextHelpForeground());
                }
                label.setToolTipText(buildVariableTooltip(spec));
            }
            return label;
        }

        private @NotNull String buildVariableTooltip(@NotNull SqlVariableSpec spec) {
            List<String> lines = new ArrayList<>();
            lines.add("<b>" + spec.getName() + "</b>" + (spec.isRequired()
                ? " (" + MybatisXBundle.message("sqlConvert.tooltip.required") + ")"
                : " (" + MybatisXBundle.message("sqlConvert.tooltip.optional") + ")"));
            if (spec.isRawPlaceholder()) {
                lines.add(MybatisXBundle.message("sqlConvert.tooltip.rawPlaceholder"));
            }
            if (spec.getJdbcTypeHint() != null) {
                lines.add("jdbcType: " + spec.getJdbcTypeHint());
            }
            if (spec.getJavaTypeHint() != null) {
                lines.add("Java: " + spec.getJavaTypeHint());
            }
            if (!spec.getCollectionItemFields().isEmpty()) {
                lines.add("Item fields: " + String.join(", ", spec.getCollectionItemFields().keySet()));
            }
            return "<html>" + String.join("<br/>", lines) + "</html>";
        }
    }

    private final class VariableTypeCellRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                       boolean hasFocus, int row, int column) {
            JLabel label = (JLabel) super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            if (value instanceof SqlVariableType type) {
                label.setText(MybatisXBundle.message(type.getBundleKey()));
            }
            if (!isSelected && row >= 0 && row < variableSpecs.size()) {
                SqlVariableValue val = variableValues.get(variableSpecs.get(row).getName());
                boolean enabled = val != null && val.isEnabled();
                label.setForeground(enabled ? UIUtil.getLabelForeground() : UIUtil.getContextHelpForeground());
            }
            return label;
        }
    }

    private final class VariableValueCellRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                       boolean hasFocus, int row, int column) {
            JLabel label = (JLabel) super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            String text = value == null ? "" : String.valueOf(value);
            if (row >= 0 && row < variableSpecs.size()) {
                SqlVariableValue val = variableValues.get(variableSpecs.get(row).getName());
                boolean enabled = val != null && val.isEnabled();
                if (!enabled) {
                    label.setText(text.isEmpty() ? "(null)" : "(null) " + text);
                    label.setFont(JBFont.label().asItalic());
                    if (!isSelected) {
                        label.setForeground(UIUtil.getContextHelpForeground());
                    }
                } else {
                    label.setText(text);
                    label.setFont(JBFont.label());
                    if (!isSelected) {
                        label.setForeground(UIUtil.getLabelForeground());
                    }
                }
            }
            return label;
        }
    }

    /**
     * Single-click live cell editor that propagates every keystroke directly to the variable
     * model and schedules immediate SQL preview updates without requiring Enter or focus loss.
     */
    private final class LiveValueCellEditor extends AbstractCellEditor implements TableCellEditor {
        private final JBTextField textField = new JBTextField();
        private int editingRow = -1;
        private boolean loading;

        LiveValueCellEditor() {
            textField.setBorder(JBUI.Borders.empty(0, 4));
            textField.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
                @Override
                public void insertUpdate(javax.swing.event.DocumentEvent e) {
                    onLiveEdit();
                }

                @Override
                public void removeUpdate(javax.swing.event.DocumentEvent e) {
                    onLiveEdit();
                }

                @Override
                public void changedUpdate(javax.swing.event.DocumentEvent e) {
                    onLiveEdit();
                }
            });
            textField.addActionListener(e -> stopCellEditing());
        }

        private void onLiveEdit() {
            if (loading || editingRow < 0 || editingRow >= variableSpecs.size()) {
                return;
            }
            String text = textField.getText();
            SqlVariableSpec spec = variableSpecs.get(editingRow);
            SqlVariableValue val = variableValues.get(spec.getName());
            if (val == null) {
                return;
            }
            val.setRawText(text);
            if (!val.isEnabled() && !text.isEmpty()) {
                val.setEnabled(true);
                variableTable.repaint(variableTable.getCellRect(editingRow, COL_ENABLED, false));
                variableTable.repaint(variableTable.getCellRect(editingRow, COL_NAME, false));
            }
            scheduleRegenerateSql();
        }

        @Override
        public boolean isCellEditable(EventObject e) {
            if (e instanceof MouseEvent me) {
                return me.getClickCount() >= 1;
            }
            return true;
        }

        @Override
        public Component getTableCellEditorComponent(JTable table, Object value, boolean isSelected, int row, int column) {
            this.editingRow = row;
            this.loading = true;
            try {
                textField.setText(value == null ? "" : String.valueOf(value));
                textField.selectAll();
            } finally {
                this.loading = false;
            }
            return textField;
        }

        @Override
        public Object getCellEditorValue() {
            return textField.getText();
        }
    }
}
