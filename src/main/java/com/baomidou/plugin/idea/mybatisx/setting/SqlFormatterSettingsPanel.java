package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.format.SqlFormatterFacade;
import com.baomidou.plugin.idea.mybatisx.format.config.AnnotationSqlStyle;
import com.baomidou.plugin.idea.mybatisx.format.config.CaseOption;
import com.baomidou.plugin.idea.mybatisx.format.config.ConfigLoader;
import com.baomidou.plugin.idea.mybatisx.format.ide.MybatisSqlPostFormatProcessor;
import com.baomidou.plugin.idea.mybatisx.format.config.CommaPosition;
import com.baomidou.plugin.idea.mybatisx.format.config.CustomDialectConfig;
import com.baomidou.plugin.idea.mybatisx.format.config.DynamicTagAlignment;
import com.baomidou.plugin.idea.mybatisx.format.config.DynamicTagBodyIndent;
import com.baomidou.plugin.idea.mybatisx.format.config.KeywordAlignment;
import com.baomidou.plugin.idea.mybatisx.format.config.ParenCloseAlignment;
import com.baomidou.plugin.idea.mybatisx.format.config.ParenOpenAlignment;
import com.baomidou.plugin.idea.mybatisx.format.config.OperatorPosition;
import com.baomidou.plugin.idea.mybatisx.format.config.SelectColumnsMode;
import com.baomidou.plugin.idea.mybatisx.format.config.SemicolonMode;
import com.baomidou.plugin.idea.mybatisx.format.config.SqlFormatterConfig;
import com.baomidou.plugin.idea.mybatisx.format.config.SqlFormatterConfig.ResolvedFormatConfig;
import com.baomidou.plugin.idea.mybatisx.format.config.SqlHighlightingMode;
import com.baomidou.plugin.idea.mybatisx.format.config.StylePreset;
import com.baomidou.plugin.idea.mybatisx.format.dialect.BuiltInDialects;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlDialect;
import com.baomidou.plugin.idea.mybatisx.highlight.SqlLanguageResolver;
import com.baomidou.plugin.idea.mybatisx.highlight.XmlAndMyBatisSqlEditorHighlighter;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.SqlSyntaxError;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.SqlSyntaxValidator;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.ui.HelpTutorialButton;
import java.util.Locale;
import com.intellij.ide.DataManager;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.WriteAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.editor.EditorSettings;
import com.intellij.openapi.editor.ScrollType;
import com.intellij.openapi.editor.colors.CodeInsightColors;
import com.intellij.openapi.editor.colors.EditorColorsManager;
import com.intellij.openapi.editor.colors.EditorColorsScheme;
import com.intellij.openapi.editor.colors.EditorFontType;
import com.intellij.openapi.editor.ex.EditorEx;
import com.intellij.openapi.editor.markup.EffectType;
import com.intellij.openapi.editor.markup.HighlighterLayer;
import com.intellij.openapi.editor.markup.HighlighterTargetArea;
import com.intellij.openapi.editor.markup.MarkupModel;
import com.intellij.openapi.editor.markup.RangeHighlighter;
import com.intellij.openapi.editor.markup.TextAttributes;
import com.intellij.ui.JBColor;
import com.intellij.openapi.util.text.StringUtilRt;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManager;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.JBIntSpinner;
import com.intellij.ui.SimpleListCellRenderer;
import com.intellij.ui.TitledSeparator;
import com.intellij.ui.ToolbarDecorator;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBOptionButton;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTabbedPane;
import com.intellij.ui.components.JBTextArea;
import com.intellij.ui.components.JBTextField;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.AbstractAction;
import javax.swing.AbstractCellEditor;
import javax.swing.Action;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JFormattedTextField;
import javax.swing.JPanel;
import javax.swing.JScrollBar;
import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableCellEditor;
import javax.swing.table.TableCellRenderer;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.awt.event.KeyEvent;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.text.ParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Swing settings panel for configuring global SQL & MyBatis formatter options.
 */
public class SqlFormatterSettingsPanel {
    private static final String PREVIEW_CHAR_MEASURE_SAMPLE =
        "INSERT INTO t_user(id, user_name, nick_name) VALUES (#{id,jdbcType=NUMERIC}, #{userName})";
    private static final int PREVIEW_RIGHT_MARGIN_RESERVE_COLS = 3;
    private static final int PREVIEW_MIN_EFFECTIVE_COLS = 20;

    public enum PreviewMode {
        SELECT,
        INSERT,
        UPDATE,
        DELETE,
        ANNOTATION_SELECT,
        ALL
    }

    private static final String PREVIEW_ANNOTATION_SELECT_SQL = """
        <script>select u.id, coalesce(u.nick_name, u.user_name) as display_name, cast(u.age as varchar) as age_text, u.created_at from t_user u left join t_dept d on u.dept_id = d.id where u.status = 1 and u.age >= 18 and u.dept_id in (select d2.id from t_dept d2 where d2.active = 1 or d2.level > 2) <if test="keyword != null">and u.user_name like concat('%', #{keyword}, '%')</if> order by u.id desc;</script>""";

    private static final String PREVIEW_SELECT_BODY = """
            <select id="findUsers" resultType="com.example.User">
                select u.id, coalesce(u.nick_name, u.user_name) as display_name, cast(u.age as varchar) as age_text, u.created_at from t_user u left join t_dept d on u.dept_id = d.id where u.status = 1 and u.age >= 18 and u.dept_id in (select d2.id from t_dept d2 where d2.active = 1 or d2.level > 2 and d2.org_id in (select o.id from t_org o where o.status = 1)) <if test="keyword != null">and u.user_name like concat('%', #{keyword}, '%')</if> order by u.id desc;
            </select>""";

    private static final String PREVIEW_INSERT_BODY = """
            <insert id="insertUser">
                insert into t_user(id, user_name, nick_name, age_text, dept_id, create_time) values (#{id,jdbcType=NUMERIC}, coalesce(#{userName,jdbcType=VARCHAR}, 'guest'), #{nickName,jdbcType=VARCHAR}, cast(#{age,jdbcType=NUMERIC} as varchar), (select d.id from t_dept d left join t_org o on d.org_id = o.id where d.id = #{deptId} and o.status = 1 or o.type = 'CORE'), now());
            </insert>""";

    private static final String PREVIEW_UPDATE_BODY = """
            <update id="updateUser">
                update t_user set user_name = coalesce(#{userName,jdbcType=VARCHAR}, user_name), nick_name = #{nickName,jdbcType=VARCHAR}, age_text = cast(#{age,jdbcType=NUMERIC} as varchar), updated_at = now() <if test="deptId != null">, dept_id = #{deptId,jdbcType=NUMERIC}</if> where id = #{id,jdbcType=NUMERIC} and status >= 1 and dept_id in (select d.id from t_dept d left join t_org o on d.org_id = o.id where d.active = 1 or o.level > 0);
            </update>""";

    private static final String PREVIEW_DELETE_BODY = """
            <delete id="deleteUserById">
                delete from t_user where id = #{id,jdbcType=NUMERIC} and status != 0 and coalesce(nick_name, user_name) != cast(#{excludeName} as varchar) <if test="deptId != null">and dept_id in (select d.id from t_dept d left join t_org o on d.org_id = o.id where d.id = #{deptId} and o.active = 1 or o.level >= 2)</if>;
            </delete>""";

    private final JPanel rootPanel = new JPanel(new BorderLayout(0, 6));

    private final JBCheckBox enableSqlFormatCheckBox = new JBCheckBox("", true);
    private final JBLabel hintLabel = new JBLabel();
    private final JButton resetPresetButton = new JButton();
    private final Action generateFileAction = new AbstractAction() {
        @Override
        public void actionPerformed(ActionEvent e) {
            generateProjectSqlFormatFile();
        }
    };
    private final Action copyYamlAction = new AbstractAction() {
        @Override
        public void actionPerformed(ActionEvent e) {
            copyAsYaml();
        }
    };
    private final JBOptionButton exportSqlFormatButton = new JBOptionButton(generateFileAction, new Action[]{copyYamlAction});
    private final JBTabbedPane tabbedPane = new JBTabbedPane();

    // Basic Settings controls (low cognitive load: general, CRUD & subquery, MyBatis)
    private final TitledSeparator basicGeneralSeparator = new TitledSeparator();
    private final TitledSeparator basicCrudSeparator = new TitledSeparator();
    private final TitledSeparator basicMybatisSeparator = new TitledSeparator();

    private final JBLabel dialectLabel = new JBLabel();
    private final JBLabel presetLabel = new JBLabel();
    private final JBLabel indentSizeLabel = new JBLabel();
    private final JBLabel keywordCaseLabel = new JBLabel();

    private final ComboBox<String> dialectCombo = new ComboBox<>();
    private final ComboBox<StylePreset> presetCombo = new ComboBox<>(StylePreset.values());
    private final JBIntSpinner indentSizeSpinner = new JBIntSpinner(4, 1, 16);
    private final ComboBox<CaseOption> keywordCaseCombo = new ComboBox<>(CaseOption.values());

    private final JBLabel selectColumnsLabel = new JBLabel();
    private final ComboBox<SelectColumnsMode> selectColumnsCombo = new ComboBox<>(SelectColumnsMode.values());
    private final JBLabel insertColumnsLabel = new JBLabel();
    private final ComboBox<SelectColumnsMode> insertColumnsCombo = new ComboBox<>(SelectColumnsMode.values());
    private final JBCheckBox joinBreakCheckBox = new JBCheckBox();
    private final JBLabel logicalOperatorLabel = new JBLabel();
    private final ComboBox<OperatorPosition> logicalOperatorCombo = new ComboBox<>(OperatorPosition.values());
    private final JBCheckBox subqueryNewlineCheckBox = new JBCheckBox();

    private final JBCheckBox formatDynamicTagsCheckBox = new JBCheckBox();
    private final JBCheckBox formatAnnotationSqlCheckBox = new JBCheckBox();
    private final JBCheckBox reformatStatementAtCaretOnlyCheckBox = new JBCheckBox("", true);
    private final JBLabel highlightingModeLabel = new JBLabel();
    private final ComboBox<SqlHighlightingMode> highlightingModeCombo = new ComboBox<>(SqlHighlightingMode.values());
    private final JBCheckBox enableSqlSyntaxValidationCheckBox = new JBCheckBox("", false);

    // Advanced Settings table (fine-grained options + custom dialects dialog)
    private final JBLabel advancedHintLabel = new JBLabel();
    private final JBTextField advancedSearchField = new JBTextField();
    private final JButton resetAdvancedButton = new JButton();
    private final JButton customDialectsButton = new JButton();
    private final Map<AdvancedSettingId, Object> advancedValues = new EnumMap<>(AdvancedSettingId.class);
    private final AdvancedSettingsTableModel advancedTableModel = new AdvancedSettingsTableModel();
    private final JBTable advancedSettingsTable = new JBTable(advancedTableModel);

    private final JBLabel customDialectsDescLabel = new JBLabel();
    private final Map<String, CustomDialectConfig> customDialects = new LinkedHashMap<>();
    private final CustomDialectTableModel customDialectTableModel = new CustomDialectTableModel();
    private final JBTable customDialectTable = new JBTable(customDialectTableModel);

    private final HelpTutorialButton overviewHelpButton =
        new HelpTutorialButton("tutorial.sqlFormatter.overview.title", "tutorial.sqlFormatter.overview.body");
    private final HelpTutorialButton dialectHelpButton =
        new HelpTutorialButton("tutorial.sqlFormatter.dialect.title", "tutorial.sqlFormatter.dialect.body");
    private final HelpTutorialButton presetHelpButton =
        new HelpTutorialButton("tutorial.sqlFormatter.preset.title", "tutorial.sqlFormatter.preset.body");
    private final HelpTutorialButton selectColumnsHelpButton =
        new HelpTutorialButton("tutorial.sqlFormatter.columnsWrap.title", "tutorial.sqlFormatter.columnsWrap.body");
    private final HelpTutorialButton insertColumnsHelpButton =
        new HelpTutorialButton("tutorial.sqlFormatter.columnsWrap.title", "tutorial.sqlFormatter.columnsWrap.body");
    private final HelpTutorialButton logicalOperatorHelpButton =
        new HelpTutorialButton("tutorial.sqlFormatter.logicalOperator.title", "tutorial.sqlFormatter.logicalOperator.body");
    private final HelpTutorialButton dynamicTagsHelpButton =
        new HelpTutorialButton("tutorial.sqlFormatter.dynamicTags.title", "tutorial.sqlFormatter.dynamicTags.body");
    private final HelpTutorialButton caretStatementHelpButton =
        new HelpTutorialButton("tutorial.sqlFormatter.caretStatement.title", "tutorial.sqlFormatter.caretStatement.body");
    private final HelpTutorialButton highlightingModeHelpButton =
        new HelpTutorialButton("tutorial.sqlFormatter.highlightingMode.title", "tutorial.sqlFormatter.highlightingMode.body");
    private final HelpTutorialButton syntaxValidationHelpButton =
        new HelpTutorialButton("tutorial.sqlFormatter.syntaxValidation.title", "tutorial.sqlFormatter.syntaxValidation.body");
    private final HelpTutorialButton advancedHelpButton =
        new HelpTutorialButton("tutorial.sqlFormatter.advanced.title", "tutorial.sqlFormatter.advanced.body");
    private final HelpTutorialButton customDialectsHelpButton =
        new HelpTutorialButton("tutorial.sqlFormatter.customDialects.title", "tutorial.sqlFormatter.customDialects.body");
    private final List<HelpTutorialButton> helpButtons = List.of(
        overviewHelpButton,
        dialectHelpButton,
        presetHelpButton,
        selectColumnsHelpButton,
        insertColumnsHelpButton,
        logicalOperatorHelpButton,
        dynamicTagsHelpButton,
        caretStatementHelpButton,
        highlightingModeHelpButton,
        syntaxValidationHelpButton,
        advancedHelpButton,
        customDialectsHelpButton
    );

    private final JBLabel livePreviewLabel = new JBLabel();
    private final JBLabel previewOriginalLabel = new JBLabel();
    private final JBLabel previewFormattedLabel = new JBLabel();
    private final JBLabel previewModeLabel = new JBLabel();
    private final ComboBox<PreviewMode> previewModeCombo = new ComboBox<>(PreviewMode.values());
    private final JBTextArea previewSourceArea = new JBTextArea();
    private final JBScrollPane previewSourceScroll;
    private final JBTextArea previewArea = new JBTextArea();
    private final JBScrollPane previewScroll;
    private final @Nullable EditorEx previewSourceEditor;
    private final @Nullable EditorEx previewEditor;
    private final List<RangeHighlighter> previewSourceErrorHighlighters = new ArrayList<>();
    private final List<RangeHighlighter> previewFormattedErrorHighlighters = new ArrayList<>();
    private final JPanel previewPanel;
    private final AtomicLong previewGeneration = new AtomicLong();
    private final ExecutorService previewExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "MybatisX-SqlFormatter-Preview");
        thread.setDaemon(true);
        return thread;
    });
    private final Timer previewDebounceTimer;
    private volatile boolean disposed;
    private boolean updatingUi;
    private boolean updatingPreviewSource;

    public SqlFormatterSettingsPanel() {
        dialectCombo.setEditable(true);
        installEnumRenderers();
        initDefaultAdvancedValues();

        JPanel topBanner = new JPanel(new BorderLayout(8, 4));
        topBanner.setBorder(JBUI.Borders.emptyBottom(6));
        JPanel bannerActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        resetPresetButton.addActionListener(e -> applyPresetBaseline((StylePreset) presetCombo.getSelectedItem()));
        bannerActions.add(exportSqlFormatButton);

        topBanner.add(HelpTutorialButton.wrap(enableSqlFormatCheckBox, overviewHelpButton), BorderLayout.NORTH);
        topBanner.add(hintLabel, BorderLayout.CENTER);
        topBanner.add(bannerActions, BorderLayout.EAST);

        tabbedPane.addTab("", buildBasicPanel());
        tabbedPane.addTab("", buildAdvancedPanel());

        Font previewFont = resolvePreviewFont();
        String initialSample = getPreviewSample(PreviewMode.SELECT);
        JComponent previewSourceComponent;
        JComponent previewFormattedComponent;
        if (ApplicationManager.getApplication() != null) {
            previewSourceEditor = createHighlightedPreviewEditor(false, initialSample);
            previewEditor = createHighlightedPreviewEditor(true, "");
            previewSourceComponent = previewSourceEditor.getComponent();
            previewSourceComponent.setPreferredSize(new Dimension(-1, 300));
            previewFormattedComponent = previewEditor.getComponent();
            previewFormattedComponent.setPreferredSize(new Dimension(-1, 300));
            previewSourceScroll = null;
            previewScroll = null;
        } else {
            previewSourceEditor = null;
            previewEditor = null;
            previewSourceArea.setEditable(true);
            previewSourceArea.setFont(previewFont);
            previewSourceArea.setRows(16);
            previewSourceArea.setText(initialSample);
            previewSourceArea.setCaretPosition(0);
            previewSourceScroll = new JBScrollPane(previewSourceArea);
            previewSourceScroll.setPreferredSize(new Dimension(-1, 300));
            previewSourceComponent = previewSourceScroll;

            previewArea.setEditable(false);
            previewArea.setFont(previewFont);
            previewArea.setRows(16);
            previewScroll = new JBScrollPane(previewArea);
            previewScroll.setPreferredSize(new Dimension(-1, 300));
            previewFormattedComponent = previewScroll;
        }
        previewDebounceTimer = new Timer(50, e -> dispatchPreviewUpdate());
        previewDebounceTimer.setRepeats(false);
        JPanel previewHeader = new JPanel(new BorderLayout(8, 0));
        previewHeader.add(livePreviewLabel, BorderLayout.WEST);
        JPanel previewModePanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        previewModePanel.add(previewModeLabel);
        previewModePanel.add(previewModeCombo);
        previewHeader.add(previewModePanel, BorderLayout.EAST);

        JPanel leftPreviewPane = new JPanel(new BorderLayout(0, 2));
        leftPreviewPane.add(previewOriginalLabel, BorderLayout.NORTH);
        leftPreviewPane.add(previewSourceComponent, BorderLayout.CENTER);

        JPanel rightPreviewPane = new JPanel(new BorderLayout(0, 2));
        rightPreviewPane.add(previewFormattedLabel, BorderLayout.NORTH);
        rightPreviewPane.add(previewFormattedComponent, BorderLayout.CENTER);

        JPanel splitPreviewPanel = new JPanel(new GridLayout(1, 2, 8, 0));
        splitPreviewPanel.add(leftPreviewPane);
        splitPreviewPanel.add(rightPreviewPane);

        previewPanel = new JPanel(new BorderLayout(0, 4));
        previewPanel.add(previewHeader, BorderLayout.NORTH);
        previewPanel.add(splitPreviewPanel, BorderLayout.CENTER);
        previewPanel.setBorder(JBUI.Borders.emptyTop(6));

        rootPanel.add(topBanner, BorderLayout.NORTH);
        rootPanel.add(tabbedPane, BorderLayout.CENTER);
        rootPanel.add(previewPanel, BorderLayout.SOUTH);

        installListeners();
        applyTexts();
        refreshDialectCombo("ansi");
        applyPresetBaseline(StylePreset.STANDARD);
        updateFormattingEnabledState();
    }

    private void initDefaultAdvancedValues() {
        ResolvedFormatConfig baseline = SqlFormatterConfig.presetDefaults(StylePreset.STANDARD);
        String defaultOrder = ConfigLoader.formatConfigFileDiscoveryOrder(ConfigLoader.parseConfigFileDiscoveryOrder(null));
        for (AdvancedSettingId id : AdvancedSettingId.values()) {
            advancedValues.put(id, id.extractFrom(baseline, defaultOrder));
        }
    }

    private void installEnumRenderers() {
        presetCombo.setRenderer(SimpleListCellRenderer.create("", preset ->
            preset == null ? "" : MybatisXBundle.message("sqlFormatter.enum.preset." + preset.name())
        ));
        keywordCaseCombo.setRenderer(SimpleListCellRenderer.create("", opt ->
            opt == null ? "" : MybatisXBundle.message("sqlFormatter.enum.case." + opt.name())
        ));
        SimpleListCellRenderer<SelectColumnsMode> columnsRenderer = SimpleListCellRenderer.create("", mode ->
            mode == null ? "" : MybatisXBundle.message("sqlFormatter.enum.selectColumns." + mode.name())
        );
        selectColumnsCombo.setRenderer(columnsRenderer);
        insertColumnsCombo.setRenderer(columnsRenderer);
        logicalOperatorCombo.setRenderer(SimpleListCellRenderer.create("", pos ->
            pos == null ? "" : MybatisXBundle.message("sqlFormatter.enum.operatorPosition." + pos.name())
        ));
        previewModeCombo.setRenderer(SimpleListCellRenderer.create("", mode ->
            mode == null ? "" : MybatisXBundle.message("sqlFormatter.enum.previewMode." + mode.name())
        ));
        previewModeCombo.setSelectedItem(PreviewMode.SELECT);
        highlightingModeCombo.setRenderer(SimpleListCellRenderer.create("", mode ->
            mode == null ? "" : MybatisXBundle.message("sqlFormatter.highlightingMode." + mode.name())
        ));
        highlightingModeCombo.setSelectedItem(SqlHighlightingMode.AUTO);
    }

    /**
     * Applies localized text to every label, tab, checkbox, button, table header, and combo renderer.
     */
    public void applyTexts() {
        enableSqlFormatCheckBox.setText(MybatisXBundle.message("sqlFormatter.enable"));
        hintLabel.setText(MybatisXBundle.message("sqlFormatter.hint"));
        resetPresetButton.setText(MybatisXBundle.message("sqlFormatter.button.resetPreset"));
        generateFileAction.putValue(Action.NAME, MybatisXBundle.message("sqlFormatter.button.generateFile"));
        generateFileAction.putValue(Action.SHORT_DESCRIPTION, MybatisXBundle.message("sqlFormatter.tooltip.generateFile"));
        copyYamlAction.putValue(Action.NAME, MybatisXBundle.message("sqlFormatter.button.copyYaml"));
        exportSqlFormatButton.setToolTipText(MybatisXBundle.message("sqlFormatter.tooltip.generateFile"));

        tabbedPane.setTitleAt(0, MybatisXBundle.message("sqlFormatter.tab.basic"));
        tabbedPane.setTitleAt(1, MybatisXBundle.message("sqlFormatter.tab.advanced"));

        basicGeneralSeparator.setText(MybatisXBundle.message("sqlFormatter.basic.section.general"));
        basicCrudSeparator.setText(MybatisXBundle.message("sqlFormatter.basic.section.crudSubquery"));
        basicMybatisSeparator.setText(MybatisXBundle.message("sqlFormatter.basic.section.mybatis"));

        dialectLabel.setText(MybatisXBundle.message("sqlFormatter.label.dialect"));
        presetLabel.setText(MybatisXBundle.message("sqlFormatter.label.preset"));
        updateIndentSizeLabel();
        keywordCaseLabel.setText(MybatisXBundle.message("sqlFormatter.label.keywordCase"));

        selectColumnsLabel.setText(MybatisXBundle.message("sqlFormatter.label.selectColumns"));
        insertColumnsLabel.setText(MybatisXBundle.message("sqlFormatter.label.insertColumns"));
        joinBreakCheckBox.setText(MybatisXBundle.message("sqlFormatter.checkbox.joinBreak"));
        logicalOperatorLabel.setText(MybatisXBundle.message("sqlFormatter.label.logicalOperator"));
        subqueryNewlineCheckBox.setText(MybatisXBundle.message("sqlFormatter.checkbox.subqueryNewline"));

        formatDynamicTagsCheckBox.setText(MybatisXBundle.message("sqlFormatter.checkbox.formatDynamicTags"));
        formatAnnotationSqlCheckBox.setText(MybatisXBundle.message("sqlFormatter.checkbox.formatAnnotationSql"));
        reformatStatementAtCaretOnlyCheckBox.setText(MybatisXBundle.message("sqlFormatter.checkbox.reformatStatementAtCaretOnly"));
        reformatStatementAtCaretOnlyCheckBox.setToolTipText(MybatisXBundle.message("sqlFormatter.tooltip.reformatStatementAtCaretOnly"));
        highlightingModeLabel.setText(MybatisXBundle.message("sqlFormatter.label.highlightingMode"));
        enableSqlSyntaxValidationCheckBox.setText(MybatisXBundle.message("sqlFormatter.checkbox.syntaxValidation"));
        enableSqlSyntaxValidationCheckBox.setToolTipText(MybatisXBundle.message("sqlFormatter.tooltip.syntaxValidation"));

        advancedHintLabel.setText(MybatisXBundle.message("sqlFormatter.advanced.hint"));
        advancedSearchField.getEmptyText().setText(MybatisXBundle.message("sqlFormatter.advanced.searchPlaceholder"));
        resetAdvancedButton.setText(MybatisXBundle.message("sqlFormatter.advanced.button.reset"));
        customDialectsButton.setText(MybatisXBundle.message("sqlFormatter.advanced.button.customDialects"));
        advancedTableModel.fireTableStructureChanged();
        configureAdvancedTableColumns();

        customDialectsDescLabel.setText(MybatisXBundle.message("sqlFormatter.customDialects.description"));
        customDialectTableModel.fireTableStructureChanged();
        livePreviewLabel.setText(MybatisXBundle.message("sqlFormatter.label.livePreview"));
        previewOriginalLabel.setText(MybatisXBundle.message("sqlFormatter.label.previewOriginal"));
        previewFormattedLabel.setText(MybatisXBundle.message("sqlFormatter.label.previewFormatted"));
        previewModeLabel.setText(MybatisXBundle.message("sqlFormatter.label.previewMode"));

        for (HelpTutorialButton helpButton : helpButtons) {
            helpButton.applyTexts();
        }

        presetCombo.repaint();
        keywordCaseCombo.repaint();
        selectColumnsCombo.repaint();
        insertColumnsCombo.repaint();
        logicalOperatorCombo.repaint();
        previewModeCombo.repaint();
        highlightingModeCombo.repaint();
        advancedSettingsTable.repaint();

        rootPanel.revalidate();
        rootPanel.repaint();
    }

    public boolean isSqlFormattingEnabled() {
        return enableSqlFormatCheckBox.isSelected();
    }

    public void setSqlFormattingEnabled(boolean enabled) {
        enableSqlFormatCheckBox.setSelected(enabled);
        updateFormattingEnabledState();
    }

    public boolean isReformatStatementAtCaretOnly() {
        return reformatStatementAtCaretOnlyCheckBox.isSelected();
    }

    public void setReformatStatementAtCaretOnly(boolean enabled) {
        reformatStatementAtCaretOnlyCheckBox.setSelected(enabled);
    }

    public @NotNull SqlHighlightingMode getSqlHighlightingMode() {
        Object selected = highlightingModeCombo.getSelectedItem();
        return selected instanceof SqlHighlightingMode mode ? mode : SqlHighlightingMode.AUTO;
    }

    public void setSqlHighlightingMode(@Nullable SqlHighlightingMode mode) {
        highlightingModeCombo.setSelectedItem(mode == null ? SqlHighlightingMode.AUTO : mode);
    }

    public boolean isSqlSyntaxValidationEnabled() {
        return enableSqlSyntaxValidationCheckBox.isSelected();
    }

    public void setSqlSyntaxValidationEnabled(boolean enabled) {
        enableSqlSyntaxValidationCheckBox.setSelected(enabled);
        if (!updatingUi) {
            updatePreview();
        }
    }

    private JPanel buildBasicPanel() {
        JPanel presetRow = new JPanel(new BorderLayout(6, 0));
        presetRow.add(presetCombo, BorderLayout.CENTER);
        presetRow.add(resetPresetButton, BorderLayout.EAST);

        dialectLabel.setLabelFor(dialectCombo);
        presetLabel.setLabelFor(presetCombo);
        selectColumnsLabel.setLabelFor(selectColumnsCombo);
        insertColumnsLabel.setLabelFor(insertColumnsCombo);
        logicalOperatorLabel.setLabelFor(logicalOperatorCombo);
        highlightingModeLabel.setLabelFor(highlightingModeCombo);

        JPanel panel = FormBuilder.createFormBuilder()
            .addComponent(basicGeneralSeparator)
            .addLabeledComponent(HelpTutorialButton.wrap(dialectLabel, dialectHelpButton), dialectCombo)
            .addLabeledComponent(HelpTutorialButton.wrap(presetLabel, presetHelpButton), presetRow)
            .addLabeledComponent(indentSizeLabel, indentSizeSpinner)
            .addLabeledComponent(keywordCaseLabel, keywordCaseCombo)
            .addComponent(basicCrudSeparator)
            .addLabeledComponent(HelpTutorialButton.wrap(selectColumnsLabel, selectColumnsHelpButton), selectColumnsCombo)
            .addLabeledComponent(HelpTutorialButton.wrap(insertColumnsLabel, insertColumnsHelpButton), insertColumnsCombo)
            .addComponent(joinBreakCheckBox)
            .addLabeledComponent(HelpTutorialButton.wrap(logicalOperatorLabel, logicalOperatorHelpButton), logicalOperatorCombo)
            .addComponent(subqueryNewlineCheckBox)
            .addComponent(basicMybatisSeparator)
            .addComponent(HelpTutorialButton.wrap(formatDynamicTagsCheckBox, dynamicTagsHelpButton))
            .addComponent(formatAnnotationSqlCheckBox)
            .addComponent(HelpTutorialButton.wrap(reformatStatementAtCaretOnlyCheckBox, caretStatementHelpButton))
            .addLabeledComponent(HelpTutorialButton.wrap(highlightingModeLabel, highlightingModeHelpButton), highlightingModeCombo)
            .addComponent(HelpTutorialButton.wrap(enableSqlSyntaxValidationCheckBox, syntaxValidationHelpButton))
            .addComponentFillVertically(new JPanel(), 0)
            .getPanel();
        panel.setBorder(JBUI.Borders.emptyTop(4));
        return panel;
    }

    private JPanel buildAdvancedPanel() {
        advancedSettingsTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        advancedSettingsTable.setFillsViewportHeight(true);
        advancedSettingsTable.setRowHeight(28);
        advancedSettingsTable.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        configureAdvancedTableColumns();

        JPanel toolbar = new JPanel(new BorderLayout(8, 0));
        toolbar.add(advancedSearchField, BorderLayout.CENTER);
        JPanel rightActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        rightActions.add(resetAdvancedButton);
        rightActions.add(customDialectsButton);
        toolbar.add(rightActions, BorderLayout.EAST);

        JPanel header = new JPanel(new BorderLayout(0, 6));
        header.add(HelpTutorialButton.wrap(advancedHintLabel, advancedHelpButton), BorderLayout.NORTH);
        header.add(toolbar, BorderLayout.CENTER);

        JBScrollPane tableScroll = new JBScrollPane(advancedSettingsTable);
        tableScroll.setPreferredSize(new Dimension(-1, 240));

        JPanel panel = new JPanel(new BorderLayout(0, 6));
        panel.setBorder(JBUI.Borders.emptyTop(6));
        panel.add(header, BorderLayout.NORTH);
        panel.add(tableScroll, BorderLayout.CENTER);
        return panel;
    }

    private void configureAdvancedTableColumns() {
        if (advancedSettingsTable.getColumnModel().getColumnCount() < AdvancedSettingsTableModel.COLUMN_COUNT) {
            return;
        }
        advancedSettingsTable.getColumnModel().getColumn(AdvancedSettingsTableModel.COL_NAME).setPreferredWidth(180);
        advancedSettingsTable.getColumnModel().getColumn(AdvancedSettingsTableModel.COL_NAME).setCellRenderer(new AdvancedNameCellRenderer());
        advancedSettingsTable.getColumnModel().getColumn(AdvancedSettingsTableModel.COL_KEY).setPreferredWidth(215);
        advancedSettingsTable.getColumnModel().getColumn(AdvancedSettingsTableModel.COL_KEY).setCellRenderer(new AdvancedKeyCellRenderer());
        advancedSettingsTable.getColumnModel().getColumn(AdvancedSettingsTableModel.COL_VALUE).setPreferredWidth(155);
        advancedSettingsTable.getColumnModel().getColumn(AdvancedSettingsTableModel.COL_VALUE).setCellRenderer(new AdvancedValueCellRenderer());
        advancedSettingsTable.getColumnModel().getColumn(AdvancedSettingsTableModel.COL_VALUE).setCellEditor(new AdvancedValueCellEditor());
        advancedSettingsTable.getColumnModel().getColumn(AdvancedSettingsTableModel.COL_DESCRIPTION).setPreferredWidth(270);
        advancedSettingsTable.getColumnModel().getColumn(AdvancedSettingsTableModel.COL_DESCRIPTION).setCellRenderer(new AdvancedDescriptionCellRenderer());
    }

    private void installListeners() {
        ActionListener previewTrigger = e -> {
            if (!updatingUi) {
                updatePreview();
            }
        };

        enableSqlFormatCheckBox.addActionListener(e -> updateFormattingEnabledState());
        dialectCombo.addActionListener(e -> {
            if (!updatingUi) {
                refreshPreviewHighlighters();
                updatePreview();
            }
        });
        presetCombo.addActionListener(e -> {
            if (!updatingUi) {
                applyPresetBaseline((StylePreset) presetCombo.getSelectedItem());
            }
        });
        indentSizeSpinner.addChangeListener(e -> {
            if (!updatingUi) {
                updatePreview();
            }
        });
        keywordCaseCombo.addActionListener(previewTrigger);

        selectColumnsCombo.addActionListener(e -> {
            if (!updatingUi) {
                advancedTableModel.fireTableDataChanged();
                updatePreview();
            }
        });
        insertColumnsCombo.addActionListener(e -> {
            if (!updatingUi) {
                advancedTableModel.fireTableDataChanged();
                updatePreview();
            }
        });
        joinBreakCheckBox.addActionListener(previewTrigger);
        logicalOperatorCombo.addActionListener(previewTrigger);
        subqueryNewlineCheckBox.addActionListener(previewTrigger);

        formatDynamicTagsCheckBox.addActionListener(previewTrigger);
        formatAnnotationSqlCheckBox.addActionListener(previewTrigger);
        enableSqlSyntaxValidationCheckBox.addActionListener(previewTrigger);
        previewModeCombo.addActionListener(e -> {
            if (!updatingUi) {
                loadPreviewSample((PreviewMode) previewModeCombo.getSelectedItem());
                updatePreview();
            }
        });
        if (previewSourceEditor != null) {
            previewSourceEditor.getDocument().addDocumentListener(new com.intellij.openapi.editor.event.DocumentListener() {
                @Override
                public void documentChanged(@NotNull com.intellij.openapi.editor.event.DocumentEvent event) {
                    if (!updatingPreviewSource && !updatingUi) {
                        updatePreview();
                    }
                }
            });
        } else {
            previewSourceArea.getDocument().addDocumentListener(new DocumentAdapter() {
                @Override
                protected void textChanged(@NotNull DocumentEvent e) {
                    if (!updatingPreviewSource && !updatingUi) {
                        updatePreview();
                    }
                }
            });
        }

        advancedSearchField.getDocument().addDocumentListener(new DocumentAdapter() {
            @Override
            protected void textChanged(DocumentEvent e) {
                advancedTableModel.refreshFilter();
            }
        });
        resetAdvancedButton.addActionListener(e -> resetAdvancedSettings());
        customDialectsButton.addActionListener(e -> openCustomDialectsDialog());
    }

    private void applyPresetBaseline(StylePreset preset) {
        StylePreset target = preset == null ? StylePreset.STANDARD : preset;
        ResolvedFormatConfig baseline = SqlFormatterConfig.presetDefaults(target);
        updatingUi = true;
        try {
            presetCombo.setSelectedItem(target);
            indentSizeSpinner.setNumber(baseline.getIndentSize());
            keywordCaseCombo.setSelectedItem(baseline.getKeywordCase());

            selectColumnsCombo.setSelectedItem(baseline.getSelectColumns());
            insertColumnsCombo.setSelectedItem(baseline.getInsertColumns());
            joinBreakCheckBox.setSelected(baseline.isJoinBreak());
            logicalOperatorCombo.setSelectedItem(baseline.getLogicalOperator());
            subqueryNewlineCheckBox.setSelected(baseline.isSubqueryNewline());

            for (AdvancedSettingId id : AdvancedSettingId.values()) {
                if (id.presetControlled) {
                    advancedValues.put(id, id.extractFrom(baseline, null));
                }
            }
            advancedTableModel.fireTableDataChanged();
        } finally {
            updatingUi = false;
        }
        updateIndentSizeLabel();
        updatePreview();
    }

    private void resetAdvancedSettings() {
        StylePreset target = (StylePreset) presetCombo.getSelectedItem();
        ResolvedFormatConfig baseline = SqlFormatterConfig.presetDefaults(target == null ? StylePreset.STANDARD : target);
        String defaultOrder = ConfigLoader.formatConfigFileDiscoveryOrder(ConfigLoader.parseConfigFileDiscoveryOrder(null));
        if (advancedSettingsTable.isEditing() && advancedSettingsTable.getCellEditor() != null) {
            advancedSettingsTable.getCellEditor().cancelCellEditing();
        }
        updatingUi = true;
        try {
            for (AdvancedSettingId id : AdvancedSettingId.values()) {
                advancedValues.put(id, id.extractFrom(baseline, defaultOrder));
            }
            advancedTableModel.fireTableDataChanged();
        } finally {
            updatingUi = false;
        }
        updateIndentSizeLabel();
        updatePreview();
    }

    private void openCustomDialectsDialog() {
        customDialectTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        customDialectTable.setFillsViewportHeight(true);
        JPanel decoratorPanel = ToolbarDecorator.createDecorator(customDialectTable)
            .setAddAction(button -> addCustomDialect())
            .setEditAction(button -> editSelectedCustomDialect())
            .setRemoveAction(button -> removeSelectedCustomDialect())
            .createPanel();

        JPanel content = new JPanel(new BorderLayout(0, 6));
        content.add(HelpTutorialButton.wrap(customDialectsDescLabel, customDialectsHelpButton), BorderLayout.NORTH);
        content.add(decoratorPanel, BorderLayout.CENTER);
        content.setPreferredSize(new Dimension(620, 280));

        DialogWrapper dialog = new DialogWrapper(rootPanel, true) {
            {
                setTitle(MybatisXBundle.message("sqlFormatter.advanced.dialog.customDialectsTitle"));
                setOKButtonText(MybatisXBundle.message("common.button.ok"));
                init();
            }

            @Override
            protected @Nullable JComponent createCenterPanel() {
                return content;
            }

            @Override
            protected javax.swing.Action @NotNull [] createActions() {
                return new javax.swing.Action[]{getOKAction()};
            }
        };
        dialog.show();
    }

    private void updateFormattingEnabledState() {
        boolean enabled = enableSqlFormatCheckBox.isSelected();
        if (!enabled && advancedSettingsTable.isEditing() && advancedSettingsTable.getCellEditor() != null) {
            advancedSettingsTable.getCellEditor().cancelCellEditing();
        }
        exportSqlFormatButton.setEnabled(enabled);
        setComponentTreeEnabled(tabbedPane, enabled);
        setComponentTreeEnabled(previewPanel, enabled);
        advancedSettingsTable.repaint();
    }

    private static void setComponentTreeEnabled(Component root, boolean enabled) {
        if (root == null || root instanceof HelpTutorialButton) {
            return;
        }
        root.setEnabled(enabled);
        if (root instanceof java.awt.Container container) {
            for (Component child : container.getComponents()) {
                setComponentTreeEnabled(child, enabled);
            }
        }
    }

    private boolean isAdvancedSettingEnabled(AdvancedSettingId id) {
        if (!enableSqlFormatCheckBox.isSelected()) {
            return false;
        }
        return true;
    }

    private @Nullable String getAdvancedDisabledReason(AdvancedSettingId id) {
        return null;
    }

    private void updateIndentSizeLabel() {
        boolean useTabs = Boolean.TRUE.equals(advancedValues.get(AdvancedSettingId.USE_TABS));
        indentSizeLabel.setText(MybatisXBundle.message(
            useTabs ? "sqlFormatter.label.tabWidth" : "sqlFormatter.label.indentSize"
        ));
    }

    private void addCustomDialect() {
        CustomDialectEditorDialog dialog = new CustomDialectEditorDialog(rootPanel, null, null, collectKnownDialectIds(null));
        if (dialog.showAndGet()) {
            String name = dialog.getDialectName();
            customDialects.put(name, dialog.toCustomDialectConfig());
            customDialectTableModel.fireTableDataChanged();
            refreshDialectCombo(getSelectedDialect());
            refreshPreviewHighlighters();
            updatePreview();
        }
    }

    private void editSelectedCustomDialect() {
        int row = customDialectTable.getSelectedRow();
        if (row < 0) {
            return;
        }
        String oldName = customDialectTableModel.getKeyAt(row);
        CustomDialectConfig existing = customDialects.get(oldName);
        CustomDialectEditorDialog dialog = new CustomDialectEditorDialog(rootPanel, oldName, existing, collectKnownDialectIds(oldName));
        if (dialog.showAndGet()) {
            String newName = dialog.getDialectName();
            if (!oldName.equals(newName)) {
                customDialects.remove(oldName);
            }
            customDialects.put(newName, dialog.toCustomDialectConfig());
            customDialectTableModel.fireTableDataChanged();
            refreshDialectCombo(getSelectedDialect());
            refreshPreviewHighlighters();
            updatePreview();
        }
    }

    private java.util.Set<String> collectKnownDialectIds(@Nullable String excludeCustomName) {
        java.util.Set<String> ids = new java.util.LinkedHashSet<>(BuiltInDialects.all().keySet());
        for (String key : customDialects.keySet()) {
            if (excludeCustomName == null || !key.equalsIgnoreCase(excludeCustomName)) {
                ids.add(key.toLowerCase(Locale.ROOT));
            }
        }
        return ids;
    }

    private void removeSelectedCustomDialect() {
        int row = customDialectTable.getSelectedRow();
        if (row < 0) {
            return;
        }
        String key = customDialectTableModel.getKeyAt(row);
        customDialects.remove(key);
        customDialectTableModel.fireTableDataChanged();
        refreshDialectCombo(getSelectedDialect());
        refreshPreviewHighlighters();
        updatePreview();
    }

    private void refreshDialectCombo(String selected) {
        boolean prevUpdating = updatingUi;
        updatingUi = true;
        try {
            DefaultComboBoxModel<String> model = new DefaultComboBoxModel<>();
            for (String builtIn : BuiltInDialects.all().keySet()) {
                model.addElement(builtIn);
            }
            for (String custom : customDialects.keySet()) {
                if (model.getIndexOf(custom) < 0) {
                    model.addElement(custom);
                }
            }
            dialectCombo.setModel(model);
            String target = (selected == null || selected.isBlank()) ? "ansi" : selected.trim();
            dialectCombo.setSelectedItem(target);
        } finally {
            updatingUi = prevUpdating;
        }
    }

    private String getSelectedDialect() {
        Object editorItem = dialectCombo.isEditable()
            ? dialectCombo.getEditor().getItem()
            : dialectCombo.getSelectedItem();
        if (editorItem == null) {
            editorItem = dialectCombo.getSelectedItem();
        }
        String val = editorItem == null ? "ansi" : String.valueOf(editorItem).trim();
        return val.isEmpty() ? "ansi" : val;
    }

    private void copyAsYaml() {
        try {
            String yaml = toSqlFormatterConfig().toYaml();
            CopyPasteManager.getInstance().setContents(new StringSelection(yaml));
        } catch (RuntimeException ignored) {
        }
    }

    private void generateProjectSqlFormatFile() {
        Project project = resolveActiveProject();
        if (project == null || project.getBasePath() == null) {
            Messages.showWarningDialog(
                rootPanel,
                MybatisXBundle.message("sqlFormatter.dialog.generateFile.noProject"),
                MybatisXBundle.message("sqlFormatter.dialog.generateFile.title")
            );
            return;
        }
        String yaml;
        try {
            yaml = toSqlFormatterConfig().toYaml();
        } catch (RuntimeException ex) {
            Messages.showErrorDialog(
                rootPanel,
                MybatisXBundle.message("sqlFormatter.preview.invalidConfig", ex.getMessage()),
                MybatisXBundle.message("sqlFormatter.dialog.generateFile.title")
            );
            return;
        }
        Path targetPath = Paths.get(project.getBasePath(), ConfigLoader.PROJECT_CONFIG_FILE_NAME);
        if (Files.exists(targetPath)) {
            int choice = Messages.showYesNoDialog(
                rootPanel,
                MybatisXBundle.message("sqlFormatter.dialog.generateFile.overwriteConfirm", targetPath.toString()),
                MybatisXBundle.message("sqlFormatter.dialog.generateFile.title"),
                Messages.getQuestionIcon()
            );
            if (choice != Messages.YES) {
                return;
            }
        }
        try {
            WriteAction.run(() -> writeProjectConfigFile(Paths.get(project.getBasePath()), yaml));
            VirtualFile vf = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(targetPath);
            if (vf != null) {
                vf.refresh(false, false);
            }
            Messages.showInfoMessage(
                rootPanel,
                MybatisXBundle.message("sqlFormatter.dialog.generateFile.success", targetPath.toString()),
                MybatisXBundle.message("sqlFormatter.dialog.generateFile.title")
            );
        } catch (IOException ex) {
            Messages.showErrorDialog(
                rootPanel,
                MybatisXBundle.message("sqlFormatter.dialog.generateFile.failed", ex.getMessage()),
                MybatisXBundle.message("sqlFormatter.dialog.generateFile.title")
            );
        }
    }

    public static Path writeProjectConfigFile(Path projectRoot, String yamlContent) throws IOException {
        Path targetPath = projectRoot.resolve(ConfigLoader.PROJECT_CONFIG_FILE_NAME);
        if (targetPath.getParent() != null) {
            Files.createDirectories(targetPath.getParent());
        }
        Files.writeString(targetPath, yamlContent, StandardCharsets.UTF_8);
        return targetPath;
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

    private void updatePreview() {
        if (disposed) {
            return;
        }
        previewDebounceTimer.restart();
    }

    private void loadPreviewSample(@Nullable PreviewMode mode) {
        updatingPreviewSource = true;
        try {
            setPreviewText(previewSourceEditor, previewSourceArea, getPreviewSample(mode));
        } finally {
            updatingPreviewSource = false;
        }
    }

    private void dispatchPreviewUpdate() {
        if (disposed) {
            return;
        }
        final SqlFormatterConfig cfg;
        final Integer previewAdaptiveWidth;
        final PreviewMode selectedPreviewMode = (PreviewMode) previewModeCombo.getSelectedItem();
        final String previewSource = getPreviewSourceText();
        final boolean syntaxValidationEnabled = enableSqlSyntaxValidationCheckBox.isSelected();
        final SqlDialect previewDialect = resolvePreviewDialect();
        try {
            cfg = toSqlFormatterConfig();
            previewAdaptiveWidth = computePreviewAdaptiveColumns();
        } catch (RuntimeException ex) {
            setPreviewText(previewEditor, previewArea, MybatisXBundle.message("sqlFormatter.preview.invalidConfig", ex.getMessage()));
            clearPreviewErrorHighlighters(previewSourceEditor, previewSourceErrorHighlighters);
            clearPreviewErrorHighlighters(previewEditor, previewFormattedErrorHighlighters);
            return;
        }
        long generation = previewGeneration.incrementAndGet();
        previewExecutor.execute(() -> {
            if (disposed || generation != previewGeneration.get()) {
                return;
            }
            String resultText;
            try {
                SqlFormatterFacade facade = new SqlFormatterFacade(cfg);
                if (selectedPreviewMode == PreviewMode.ANNOTATION_SELECT) {
                    resultText = MybatisSqlPostFormatProcessor.formatAnnotationPreview(
                        previewSource, facade, previewAdaptiveWidth);
                } else {
                    String trimmed = previewSource == null ? "" : previewSource.trim();
                    boolean looksLikeMapperXml = trimmed.contains("<mapper")
                        || trimmed.startsWith("<select")
                        || trimmed.startsWith("<insert")
                        || trimmed.startsWith("<update")
                        || trimmed.startsWith("<delete")
                        || trimmed.startsWith("<sql");
                    var formatResult = looksLikeMapperXml
                        ? facade.formatMapperXml(previewSource, null, previewAdaptiveWidth)
                        : facade.formatSql(previewSource, null, previewAdaptiveWidth);
                    resultText = formatResult.getFormattedText();
                    if (!formatResult.getWarnings().isEmpty()) {
                        resultText = "<!-- WARNING: " + String.join(" | ", formatResult.getWarnings()) + " -->\n" + resultText;
                    }
                }
            } catch (RuntimeException ex) {
                resultText = MybatisXBundle.message("sqlFormatter.preview.invalidConfig", ex.getMessage());
            }
            List<SqlSyntaxError> sourceErrors = List.of();
            List<SqlSyntaxError> formattedErrors = List.of();
            if (syntaxValidationEnabled && !disposed && generation == previewGeneration.get()) {
                sourceErrors = SqlSyntaxValidator.validateDocumentText(previewSource, previewDialect);
                formattedErrors = SqlSyntaxValidator.validateDocumentText(resultText, previewDialect);
            }
            if (disposed || generation != previewGeneration.get()) {
                return;
            }
            final String textToApply = resultText;
            final List<SqlSyntaxError> finalSourceErrors = sourceErrors;
            final List<SqlSyntaxError> finalFormattedErrors = formattedErrors;
            SwingUtilities.invokeLater(() -> {
                if (!disposed && generation == previewGeneration.get()) {
                    setPreviewText(previewEditor, previewArea, textToApply);
                    applyPreviewErrorHighlighters(previewSourceEditor, previewSourceErrorHighlighters, finalSourceErrors);
                    applyPreviewErrorHighlighters(previewEditor, previewFormattedErrorHighlighters, finalFormattedErrors);
                }
            });
        });
    }

    public static String getPreviewSample(PreviewMode mode) {
        PreviewMode effective = mode == null ? PreviewMode.SELECT : mode;
        if (effective == PreviewMode.ANNOTATION_SELECT) {
            return PREVIEW_ANNOTATION_SELECT_SQL;
        }
        String body = switch (effective) {
            case SELECT -> PREVIEW_SELECT_BODY;
            case INSERT -> PREVIEW_INSERT_BODY;
            case UPDATE -> PREVIEW_UPDATE_BODY;
            case DELETE -> PREVIEW_DELETE_BODY;
            case ALL -> String.join("\n", PREVIEW_SELECT_BODY, PREVIEW_INSERT_BODY, PREVIEW_UPDATE_BODY, PREVIEW_DELETE_BODY);
            case ANNOTATION_SELECT -> PREVIEW_ANNOTATION_SELECT_SQL;
        };
        return "<mapper namespace=\"com.example.UserMapper\">\n" + body + "\n</mapper>";
    }

    /**
     * Releases background preview resources when the settings dialog is closed.
     */
    public void dispose() {
        disposed = true;
        previewDebounceTimer.stop();
        previewExecutor.shutdownNow();
        if (previewSourceEditor != null && !previewSourceEditor.isDisposed()) {
            clearPreviewErrorHighlighters(previewSourceEditor, previewSourceErrorHighlighters);
            EditorFactory.getInstance().releaseEditor(previewSourceEditor);
        }
        if (previewEditor != null && !previewEditor.isDisposed()) {
            clearPreviewErrorHighlighters(previewEditor, previewFormattedErrorHighlighters);
            EditorFactory.getInstance().releaseEditor(previewEditor);
        }
    }

    private @NotNull EditorEx createHighlightedPreviewEditor(boolean readOnly, @NotNull String initialText) {
        String normalized = StringUtilRt.convertLineSeparators(initialText);
        Document document = EditorFactory.getInstance().createDocument(normalized);
        EditorEx editor = readOnly
            ? (EditorEx) EditorFactory.getInstance().createViewer(document)
            : (EditorEx) EditorFactory.getInstance().createEditor(document);
        EditorSettings settings = editor.getSettings();
        settings.setLineNumbersShown(false);
        settings.setLineMarkerAreaShown(false);
        settings.setFoldingOutlineShown(false);
        settings.setRightMarginShown(false);
        settings.setIndentGuidesShown(false);
        settings.setAdditionalLinesCount(0);
        settings.setAdditionalColumnsCount(1);
        settings.setVirtualSpace(false);
        settings.setCaretRowShown(!readOnly);
        EditorColorsScheme scheme = EditorColorsManager.getInstance().getGlobalScheme();
        editor.setColorsScheme(scheme);
        editor.setHighlighter(new XmlAndMyBatisSqlEditorHighlighter(scheme, this::resolvePreviewDialect));
        editor.setHorizontalScrollbarVisible(true);
        editor.setVerticalScrollbarVisible(true);
        return editor;
    }

    private @NotNull SqlDialect resolvePreviewDialect() {
        return SqlLanguageResolver.resolveDialect(getSelectedDialect(), customDialects);
    }

    private void refreshPreviewHighlighters() {
        if (previewSourceEditor == null && previewEditor == null) {
            return;
        }
        EditorColorsScheme scheme = EditorColorsManager.getInstance().getGlobalScheme();
        if (previewSourceEditor != null && !previewSourceEditor.isDisposed()) {
            previewSourceEditor.setHighlighter(new XmlAndMyBatisSqlEditorHighlighter(scheme, this::resolvePreviewDialect));
        }
        if (previewEditor != null && !previewEditor.isDisposed()) {
            previewEditor.setHighlighter(new XmlAndMyBatisSqlEditorHighlighter(scheme, this::resolvePreviewDialect));
        }
    }

    private @NotNull String getPreviewSourceText() {
        if (previewSourceEditor != null && !previewSourceEditor.isDisposed()) {
            return previewSourceEditor.getDocument().getText();
        }
        return previewSourceArea.getText();
    }

    private static void clearPreviewErrorHighlighters(@Nullable EditorEx editor,
                                                      @NotNull List<RangeHighlighter> tracked) {
        if (editor != null && !editor.isDisposed()) {
            MarkupModel markup = editor.getMarkupModel();
            for (RangeHighlighter highlighter : tracked) {
                if (highlighter.isValid()) {
                    markup.removeHighlighter(highlighter);
                }
            }
        }
        tracked.clear();
    }

    private static void applyPreviewErrorHighlighters(@Nullable EditorEx editor,
                                                      @NotNull List<RangeHighlighter> tracked,
                                                      @NotNull List<SqlSyntaxError> errors) {
        clearPreviewErrorHighlighters(editor, tracked);
        if (editor == null || editor.isDisposed() || errors.isEmpty()) {
            return;
        }
        Document doc = editor.getDocument();
        int docLen = doc.getTextLength();
        if (docLen == 0) {
            return;
        }
        EditorColorsScheme scheme = editor.getColorsScheme();
        TextAttributes base = scheme.getAttributes(CodeInsightColors.ERRORS_ATTRIBUTES);
        java.awt.Color errorColor = base != null && base.getEffectColor() != null ? base.getEffectColor() : JBColor.RED;
        TextAttributes waveAttrs = new TextAttributes();
        waveAttrs.setEffectType(EffectType.WAVE_UNDERSCORE);
        waveAttrs.setEffectColor(errorColor);
        waveAttrs.setErrorStripeColor(errorColor);

        MarkupModel markup = editor.getMarkupModel();
        for (SqlSyntaxError error : errors) {
            int start = Math.max(0, Math.min(error.startOffset(), docLen - 1));
            int end = Math.max(start + 1, Math.min(error.endOffset(), docLen));
            RangeHighlighter highlighter = markup.addRangeHighlighter(
                start,
                end,
                HighlighterLayer.ERROR,
                waveAttrs,
                HighlighterTargetArea.EXACT_RANGE
            );
            highlighter.setErrorStripeTooltip(error.message());
            tracked.add(highlighter);
        }
    }

    private static void setPreviewText(@Nullable EditorEx editor, @NotNull JBTextArea fallback, @Nullable String text) {
        String safe = text == null ? "" : text;
        if (editor != null && !editor.isDisposed()) {
            String normalized = StringUtilRt.convertLineSeparators(safe);
            ApplicationManager.getApplication().runWriteAction(() -> editor.getDocument().setText(normalized));
            editor.getCaretModel().moveToOffset(0);
            editor.getScrollingModel().scrollToCaret(ScrollType.RELATIVE);
            return;
        }
        fallback.setText(safe);
        fallback.setCaretPosition(0);
    }

    private static Font resolvePreviewFont() {
        try {
            if (ApplicationManager.getApplication() != null) {
                Font editorFont = EditorColorsManager.getInstance().getGlobalScheme().getFont(EditorFontType.PLAIN);
                if (editorFont != null && editorFont.getSize() > 0) {
                    return editorFont;
                }
            }
        } catch (RuntimeException ignored) {
        }
        return new Font(Font.MONOSPACED, Font.PLAIN, 12);
    }

    private Integer computePreviewAdaptiveColumns() {
        if (previewEditor != null && !previewEditor.isDisposed()) {
            int viewportWidth = previewEditor.getScrollingModel().getVisibleArea().width;
            if (viewportWidth <= 0) {
                viewportWidth = previewEditor.getContentComponent().getWidth();
            }
            Insets insets = previewEditor.getContentComponent().getInsets();
            int horizontalInsets = insets != null ? insets.left + insets.right : 0;
            int usablePixelWidth = viewportWidth - horizontalInsets;
            Font font = previewEditor.getColorsScheme().getFont(EditorFontType.PLAIN);
            FontMetrics fm = previewEditor.getContentComponent().getFontMetrics(font);
            Graphics graphics = previewEditor.getContentComponent().getGraphics();
            double sampleWidthPx = graphics != null
                ? fm.getStringBounds(PREVIEW_CHAR_MEASURE_SAMPLE, graphics).getWidth()
                : fm.stringWidth(PREVIEW_CHAR_MEASURE_SAMPLE);
            return computeColumnsFromSampleWidth(usablePixelWidth, sampleWidthPx, PREVIEW_CHAR_MEASURE_SAMPLE.length());
        }
        if (previewScroll == null) {
            return null;
        }
        int viewportWidth = previewScroll.getViewport().getExtentSize().width;
        if (viewportWidth <= 0) {
            viewportWidth = previewArea.getWidth();
        }
        Insets insets = previewArea.getInsets();
        int horizontalInsets = insets != null ? insets.left + insets.right : 0;
        int verticalScrollReserve = 0;
        JScrollBar verticalBar = previewScroll.getVerticalScrollBar();
        if (verticalBar != null && !verticalBar.isVisible()) {
            verticalScrollReserve = Math.max(0, verticalBar.getPreferredSize().width);
        }
        int usablePixelWidth = viewportWidth - horizontalInsets - verticalScrollReserve;
        FontMetrics fm = previewArea.getFontMetrics(previewArea.getFont());
        Graphics graphics = previewArea.getGraphics();
        double sampleWidthPx = graphics != null
            ? fm.getStringBounds(PREVIEW_CHAR_MEASURE_SAMPLE, graphics).getWidth()
            : fm.stringWidth(PREVIEW_CHAR_MEASURE_SAMPLE);
        return computeColumnsFromSampleWidth(usablePixelWidth, sampleWidthPx, PREVIEW_CHAR_MEASURE_SAMPLE.length());
    }

    public static @Nullable Integer computeColumnsFromSampleWidth(int usablePixelWidth, double sampleWidthPx, int sampleLength) {
        if (usablePixelWidth <= 0 || sampleWidthPx <= 0 || sampleLength <= 0) {
            return null;
        }
        double avgCharWidth = sampleWidthPx / sampleLength;
        int cols = (int) Math.floor(usablePixelWidth / avgCharWidth) - PREVIEW_RIGHT_MARGIN_RESERVE_COLS;
        return Math.max(PREVIEW_MIN_EFFECTIVE_COLS, cols);
    }

    public JPanel getRootPanel() {
        return rootPanel;
    }

    public void loadFrom(SqlFormatterSettingsState state) {
        SqlFormatterSettingsState effective = state == null ? new SqlFormatterSettingsState() : state;
        SqlFormatterConfig cfg = effective.toSqlFormatterConfig();
        ResolvedFormatConfig resolved = cfg.resolve();
        String normalizedOrder = ConfigLoader.formatConfigFileDiscoveryOrder(
            ConfigLoader.parseConfigFileDiscoveryOrder(effective.getConfigFileOrder())
        );

        if (advancedSettingsTable.isEditing() && advancedSettingsTable.getCellEditor() != null) {
            advancedSettingsTable.getCellEditor().cancelCellEditing();
        }
        updatingUi = true;
        try {
            customDialects.clear();
            for (Map.Entry<String, CustomDialectConfig> entry : resolved.getCustomDialects().entrySet()) {
                customDialects.put(entry.getKey(), entry.getValue().mutableCopy());
            }
            customDialectTableModel.fireTableDataChanged();
            refreshDialectCombo(resolved.getDialect());

            presetCombo.setSelectedItem(resolved.getPreset());
            indentSizeSpinner.setNumber(resolved.getIndentSize());
            keywordCaseCombo.setSelectedItem(resolved.getKeywordCase());

            selectColumnsCombo.setSelectedItem(resolved.getSelectColumns());
            insertColumnsCombo.setSelectedItem(resolved.getInsertColumns());
            joinBreakCheckBox.setSelected(resolved.isJoinBreak());
            logicalOperatorCombo.setSelectedItem(resolved.getLogicalOperator());
            subqueryNewlineCheckBox.setSelected(resolved.isSubqueryNewline());

            formatDynamicTagsCheckBox.setSelected(resolved.isFormatDynamicTags());
            formatAnnotationSqlCheckBox.setSelected(resolved.isFormatAnnotationSql());

            for (AdvancedSettingId id : AdvancedSettingId.values()) {
                advancedValues.put(id, id.extractFrom(resolved, normalizedOrder));
            }
            advancedTableModel.fireTableDataChanged();
        } finally {
            updatingUi = false;
        }
        updateIndentSizeLabel();
        updatePreview();
    }

    public SqlFormatterConfig toSqlFormatterConfig() {
        SqlFormatterConfig cfg = SqlFormatterConfig.defaults();
        cfg.setDialect(getSelectedDialect());
        for (Map.Entry<String, CustomDialectConfig> entry : customDialects.entrySet()) {
            cfg.putCustomDialect(entry.getKey(), entry.getValue().mutableCopy());
        }

        SqlFormatterConfig.StyleConfig style = cfg.getStyle();
        style.setPreset((StylePreset) presetCombo.getSelectedItem());
        style.setIndentSize(indentSizeSpinner.getNumber());
        style.setUseTabs(getBoolAdv(AdvancedSettingId.USE_TABS));
        style.setMaxLineLength(getIntAdv(AdvancedSettingId.MAX_LINE_LENGTH));
        style.setPreserveBlankLines(false);
        style.setSemicolon(getEnumAdv(AdvancedSettingId.SEMICOLON, SemicolonMode.class));

        SqlFormatterConfig.CaseConfig caseCfg = style.getCaseConfig();
        caseCfg.setKeywords((CaseOption) keywordCaseCombo.getSelectedItem());
        caseCfg.setFunctions(getEnumAdv(AdvancedSettingId.FUNCTION_CASE, CaseOption.class));
        caseCfg.setDataTypes(getEnumAdv(AdvancedSettingId.DATA_TYPE_CASE, CaseOption.class));
        caseCfg.setIdentifiers(getEnumAdv(AdvancedSettingId.IDENTIFIER_CASE, CaseOption.class));

        SqlFormatterConfig.NewlinesConfig nl = style.getNewlines();
        nl.setMajorClauses(getBoolAdv(AdvancedSettingId.MAJOR_CLAUSES));
        nl.setSelectColumns((SelectColumnsMode) selectColumnsCombo.getSelectedItem());
        nl.setInsertColumns((SelectColumnsMode) insertColumnsCombo.getSelectedItem());
        nl.setCommaPosition(getEnumAdv(AdvancedSettingId.COMMA_POSITION, CommaPosition.class));
        nl.setJoinBreak(joinBreakCheckBox.isSelected());
        nl.setJoinOnNewLine(getBoolAdv(AdvancedSettingId.JOIN_ON_NEW_LINE));
        nl.setLogicalOperator((OperatorPosition) logicalOperatorCombo.getSelectedItem());
        nl.setSubqueryNewline(subqueryNewlineCheckBox.isSelected());
        nl.setWindowOverWrap(getEnumAdv(AdvancedSettingId.WINDOW_OVER_WRAP, SelectColumnsMode.class));
        nl.setFunctionCallWrap(getEnumAdv(AdvancedSettingId.FUNCTION_CALL_WRAP, SelectColumnsMode.class));
        nl.setCaseWhenWrap(getEnumAdv(AdvancedSettingId.CASE_WHEN_WRAP, SelectColumnsMode.class));

        SqlFormatterConfig.AlignmentConfig align = style.getAlignment();
        align.setKeywords(getEnumAdv(AdvancedSettingId.KEYWORD_ALIGNMENT, KeywordAlignment.class));
        align.setAliases(getBoolAdv(AdvancedSettingId.ALIGN_ALIASES));
        align.setOperators(getBoolAdv(AdvancedSettingId.ALIGN_OPERATORS));
        align.setParenOpen(getEnumAdv(AdvancedSettingId.PAREN_OPEN_ALIGNMENT, ParenOpenAlignment.class));
        align.setParenClose(getEnumAdv(AdvancedSettingId.PAREN_CLOSE_ALIGNMENT, ParenCloseAlignment.class));

        SqlFormatterConfig.MybatisConfig mybatis = cfg.getMybatis();
        mybatis.setPreservePlaceholders(getBoolAdv(AdvancedSettingId.PRESERVE_PLACEHOLDERS));
        mybatis.setFormatDynamicTags(formatDynamicTagsCheckBox.isSelected());
        mybatis.setDynamicTagAlignment(getEnumAdv(AdvancedSettingId.DYNAMIC_TAG_ALIGNMENT, DynamicTagAlignment.class));
        mybatis.setBranchTagBodyIndent(getEnumAdv(AdvancedSettingId.BRANCH_TAG_BODY_INDENT, DynamicTagBodyIndent.class));
        mybatis.setContainerTagBodyIndent(getEnumAdv(AdvancedSettingId.CONTAINER_TAG_BODY_INDENT, DynamicTagBodyIndent.class));
        mybatis.setFormatAnnotationSql(formatAnnotationSqlCheckBox.isSelected());
        mybatis.setAnnotationSqlStyle(getEnumAdv(AdvancedSettingId.ANNOTATION_SQL_STYLE, AnnotationSqlStyle.class));

        return cfg;
    }

    public SqlFormatterSettingsState toSettingsState() {
        SqlFormatterSettingsState state = new SqlFormatterSettingsState();
        state.applyFrom(toSqlFormatterConfig());
        String orderVal = getStringAdv(AdvancedSettingId.CONFIG_FILE_ORDER);
        state.setConfigFileOrder(ConfigLoader.formatConfigFileDiscoveryOrder(
            ConfigLoader.parseConfigFileDiscoveryOrder(orderVal)
        ));
        return state;
    }

    private boolean getBoolAdv(AdvancedSettingId id) {
        return Boolean.TRUE.equals(advancedValues.get(id));
    }

    private int getIntAdv(AdvancedSettingId id) {
        Object val = advancedValues.get(id);
        return val instanceof Number ? ((Number) val).intValue() : id.min;
    }

    private <E extends Enum<E>> E getEnumAdv(AdvancedSettingId id, Class<E> enumClass) {
        Object val = advancedValues.get(id);
        if (enumClass.isInstance(val)) {
            return enumClass.cast(val);
        }
        return enumClass.getEnumConstants()[0];
    }

    private String getStringAdv(AdvancedSettingId id) {
        Object val = advancedValues.get(id);
        return val == null ? "" : String.valueOf(val);
    }

    private enum AdvancedValueType {
        BOOLEAN,
        INT,
        ENUM,
        STRING
    }

    private enum AdvancedSettingId {
        USE_TABS("style.useTabs", "sqlFormatter.checkbox.useTabs", "sqlFormatter.advanced.desc.useTabs",
            AdvancedValueType.BOOLEAN, true, 0, 0, null, null),
        MAX_LINE_LENGTH("style.maxLineLength", "sqlFormatter.label.maxLineLength", "sqlFormatter.advanced.desc.maxLineLength",
            AdvancedValueType.INT, true, 20, 500, null, null),
        SEMICOLON("style.semicolon", "sqlFormatter.label.semicolon", "sqlFormatter.advanced.desc.semicolon",
            AdvancedValueType.ENUM, true, 0, 0, SemicolonMode.class, "sqlFormatter.enum.semicolon."),
        FUNCTION_CASE("style.case.functions", "sqlFormatter.label.functionCase", "sqlFormatter.advanced.desc.functionCase",
            AdvancedValueType.ENUM, true, 0, 0, CaseOption.class, "sqlFormatter.enum.case."),
        DATA_TYPE_CASE("style.case.dataTypes", "sqlFormatter.label.dataTypeCase", "sqlFormatter.advanced.desc.dataTypeCase",
            AdvancedValueType.ENUM, true, 0, 0, CaseOption.class, "sqlFormatter.enum.case."),
        IDENTIFIER_CASE("style.case.identifiers", "sqlFormatter.label.identifierCase", "sqlFormatter.advanced.desc.identifierCase",
            AdvancedValueType.ENUM, true, 0, 0, CaseOption.class, "sqlFormatter.enum.case."),
        MAJOR_CLAUSES("style.newlines.majorClauses", "sqlFormatter.checkbox.majorClauses", "sqlFormatter.advanced.desc.majorClauses",
            AdvancedValueType.BOOLEAN, true, 0, 0, null, null),
        COMMA_POSITION("style.newlines.commaPosition", "sqlFormatter.label.commaPosition", "sqlFormatter.advanced.desc.commaPosition",
            AdvancedValueType.ENUM, true, 0, 0, CommaPosition.class, "sqlFormatter.enum.commaPosition."),
        JOIN_ON_NEW_LINE("style.newlines.joinOnNewLine", "sqlFormatter.checkbox.joinOnNewLine", "sqlFormatter.advanced.desc.joinOnNewLine",
            AdvancedValueType.BOOLEAN, true, 0, 0, null, null),
        WINDOW_OVER_WRAP("style.newlines.windowOverWrap", "sqlFormatter.label.windowOverWrap", "sqlFormatter.advanced.desc.windowOverWrap",
            AdvancedValueType.ENUM, true, 0, 0, SelectColumnsMode.class, "sqlFormatter.enum.selectColumns."),
        FUNCTION_CALL_WRAP("style.newlines.functionCallWrap", "sqlFormatter.label.functionCallWrap", "sqlFormatter.advanced.desc.functionCallWrap",
            AdvancedValueType.ENUM, true, 0, 0, SelectColumnsMode.class, "sqlFormatter.enum.selectColumns."),
        CASE_WHEN_WRAP("style.newlines.caseWhenWrap", "sqlFormatter.label.caseWhenWrap", "sqlFormatter.advanced.desc.caseWhenWrap",
            AdvancedValueType.ENUM, true, 0, 0, SelectColumnsMode.class, "sqlFormatter.enum.selectColumns."),
        KEYWORD_ALIGNMENT("style.alignment.keywords", "sqlFormatter.label.keywordAlignment", "sqlFormatter.advanced.desc.keywordAlignment",
            AdvancedValueType.ENUM, true, 0, 0, KeywordAlignment.class, "sqlFormatter.enum.keywordAlignment."),
        ALIGN_ALIASES("style.alignment.aliases", "sqlFormatter.checkbox.alignAliases", "sqlFormatter.advanced.desc.alignAliases",
            AdvancedValueType.BOOLEAN, true, 0, 0, null, null),
        ALIGN_OPERATORS("style.alignment.operators", "sqlFormatter.checkbox.alignOperators", "sqlFormatter.advanced.desc.alignOperators",
            AdvancedValueType.BOOLEAN, true, 0, 0, null, null),
        PAREN_OPEN_ALIGNMENT("style.alignment.parenOpen", "sqlFormatter.label.parenOpenAlignment", "sqlFormatter.advanced.desc.parenOpenAlignment",
            AdvancedValueType.ENUM, true, 0, 0, ParenOpenAlignment.class, "sqlFormatter.enum.parenOpenAlignment."),
        PAREN_CLOSE_ALIGNMENT("style.alignment.parenClose", "sqlFormatter.label.parenCloseAlignment", "sqlFormatter.advanced.desc.parenCloseAlignment",
            AdvancedValueType.ENUM, true, 0, 0, ParenCloseAlignment.class, "sqlFormatter.enum.parenCloseAlignment."),
        PRESERVE_PLACEHOLDERS("mybatis.preservePlaceholders", "sqlFormatter.checkbox.preservePlaceholders", "sqlFormatter.advanced.desc.preservePlaceholders",
            AdvancedValueType.BOOLEAN, false, 0, 0, null, null),
        DYNAMIC_TAG_ALIGNMENT("mybatis.dynamicTagAlignment", "sqlFormatter.label.dynamicTagAlignment", "sqlFormatter.advanced.desc.dynamicTagAlignment",
            AdvancedValueType.ENUM, false, 0, 0, DynamicTagAlignment.class, "sqlFormatter.enum.dynamicTagAlignment."),
        BRANCH_TAG_BODY_INDENT("mybatis.branchTagBodyIndent", "sqlFormatter.label.branchTagBodyIndent", "sqlFormatter.advanced.desc.branchTagBodyIndent",
            AdvancedValueType.ENUM, false, 0, 0, DynamicTagBodyIndent.class, "sqlFormatter.enum.dynamicTagBodyIndent."),
        CONTAINER_TAG_BODY_INDENT("mybatis.containerTagBodyIndent", "sqlFormatter.label.containerTagBodyIndent", "sqlFormatter.advanced.desc.containerTagBodyIndent",
            AdvancedValueType.ENUM, false, 0, 0, DynamicTagBodyIndent.class, "sqlFormatter.enum.dynamicTagBodyIndent."),
        ANNOTATION_SQL_STYLE("mybatis.annotationSqlStyle", "sqlFormatter.label.annotationSqlStyle", "sqlFormatter.advanced.desc.annotationSqlStyle",
            AdvancedValueType.ENUM, false, 0, 0, AnnotationSqlStyle.class, "sqlFormatter.enum.annotationSqlStyle."),
        CONFIG_FILE_ORDER("configFileOrder", "sqlFormatter.label.configFileOrder", "sqlFormatter.advanced.desc.configFileOrder",
            AdvancedValueType.STRING, false, 0, 0, null, null);

        final String yamlKey;
        final String nameKey;
        final String descKey;
        final AdvancedValueType type;
        final boolean presetControlled;
        final int min;
        final int max;
        final @Nullable Class<? extends Enum<?>> enumClass;
        final @Nullable String enumI18nPrefix;

        AdvancedSettingId(String yamlKey,
                          String nameKey,
                          String descKey,
                          AdvancedValueType type,
                          boolean presetControlled,
                          int min,
                          int max,
                          @Nullable Class<? extends Enum<?>> enumClass,
                          @Nullable String enumI18nPrefix) {
            this.yamlKey = yamlKey;
            this.nameKey = nameKey;
            this.descKey = descKey;
            this.type = type;
            this.presetControlled = presetControlled;
            this.min = min;
            this.max = max;
            this.enumClass = enumClass;
            this.enumI18nPrefix = enumI18nPrefix;
        }

        String displayName() {
            String raw = MybatisXBundle.message(nameKey).trim();
            if (raw.endsWith(":") || raw.endsWith("：")) {
                return raw.substring(0, raw.length() - 1).trim();
            }
            return raw;
        }

        String description() {
            return MybatisXBundle.message(descKey);
        }

        String enumOptionsSummary() {
            if (type != AdvancedValueType.ENUM || enumClass == null) {
                return "";
            }
            Enum<?>[] constants = enumClass.getEnumConstants();
            if (constants == null || constants.length == 0) {
                return "";
            }
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < constants.length; i++) {
                if (i > 0) {
                    sb.append(" / ");
                }
                sb.append(constants[i].name().toUpperCase(Locale.ROOT));
            }
            return sb.toString();
        }

        String descriptionWithOptions() {
            String base = description();
            if (type == AdvancedValueType.ENUM) {
                String options = enumOptionsSummary();
                if (!options.isEmpty()) {
                    return base + MybatisXBundle.message("sqlFormatter.advanced.optionsSuffix", options);
                }
            }
            return base;
        }

        String descriptionTooltipHtml() {
            StringBuilder sb = new StringBuilder("<html>");
            sb.append(StringUtil.escapeXmlEntities(description()));
            appendConstraintsHtml(sb);
            sb.append("</html>");
            return sb.toString();
        }

        String valueTooltipHtml(@Nullable Object value) {
            String rawValue = switch (type) {
                case ENUM -> value instanceof Enum<?> e ? e.name().toUpperCase(Locale.ROOT) : "";
                case BOOLEAN -> String.valueOf(Boolean.TRUE.equals(value));
                case INT, STRING -> value == null ? "" : String.valueOf(value);
            };
            StringBuilder sb = new StringBuilder("<html>");
            sb.append("<b>")
                .append(StringUtil.escapeXmlEntities(
                    MybatisXBundle.message("sqlFormatter.advanced.tooltip.currentValue", rawValue)))
                .append("</b>");
            appendConstraintsHtml(sb);
            sb.append("</html>");
            return sb.toString();
        }

        private void appendConstraintsHtml(StringBuilder sb) {
            switch (type) {
                case ENUM -> {
                    Enum<?>[] constants = enumClass == null ? null : enumClass.getEnumConstants();
                    if (constants != null && constants.length > 0) {
                        sb.append("<br><br><b>")
                            .append(StringUtil.escapeXmlEntities(
                                MybatisXBundle.message("sqlFormatter.advanced.tooltip.optionsTitle")))
                            .append("</b>");
                        for (Enum<?> constant : constants) {
                            String code = constant.name().toUpperCase(Locale.ROOT);
                            String label = formatEnum(constant);
                            sb.append("<br>&nbsp;&nbsp;<code>")
                                .append(StringUtil.escapeXmlEntities(code))
                                .append("</code>");
                            if (!label.isEmpty() && !label.equalsIgnoreCase(code)) {
                                sb.append(" — ").append(StringUtil.escapeXmlEntities(label));
                            }
                        }
                    }
                }
                case BOOLEAN -> sb.append("<br><br>")
                    .append(StringUtil.escapeXmlEntities(
                        MybatisXBundle.message("sqlFormatter.advanced.tooltip.boolean")));
                case INT -> sb.append("<br><br>")
                    .append(StringUtil.escapeXmlEntities(
                        MybatisXBundle.message("sqlFormatter.advanced.tooltip.range", min, max)));
                case STRING -> {
                    // No additional enum or range constraints
                }
            }
        }

        String formatEnum(Object value) {
            if (value instanceof Enum<?> e && enumI18nPrefix != null) {
                return MybatisXBundle.message(enumI18nPrefix + e.name());
            }
            return value == null ? "" : String.valueOf(value);
        }

        Object extractFrom(ResolvedFormatConfig cfg, @Nullable String configFileOrder) {
            return switch (this) {
                case USE_TABS -> cfg.isUseTabs();
                case MAX_LINE_LENGTH -> cfg.getMaxLineLength();
                case SEMICOLON -> cfg.getSemicolon();
                case FUNCTION_CASE -> cfg.getFunctionCase();
                case DATA_TYPE_CASE -> cfg.getDataTypeCase();
                case IDENTIFIER_CASE -> cfg.getIdentifierCase();
                case MAJOR_CLAUSES -> cfg.isMajorClauses();
                case COMMA_POSITION -> cfg.getCommaPosition();
                case JOIN_ON_NEW_LINE -> cfg.isJoinOnNewLine();
                case WINDOW_OVER_WRAP -> cfg.getWindowOverWrap();
                case FUNCTION_CALL_WRAP -> cfg.getFunctionCallWrap();
                case CASE_WHEN_WRAP -> cfg.getCaseWhenWrap();
                case KEYWORD_ALIGNMENT -> cfg.getKeywordAlignment();
                case ALIGN_ALIASES -> cfg.isAlignAliases();
                case ALIGN_OPERATORS -> cfg.isAlignOperators();
                case PAREN_OPEN_ALIGNMENT -> cfg.getParenOpenAlignment();
                case PAREN_CLOSE_ALIGNMENT -> cfg.getParenCloseAlignment();
                case PRESERVE_PLACEHOLDERS -> cfg.isPreservePlaceholders();
                case DYNAMIC_TAG_ALIGNMENT -> cfg.getDynamicTagAlignment();
                case BRANCH_TAG_BODY_INDENT -> cfg.getBranchTagBodyIndent();
                case CONTAINER_TAG_BODY_INDENT -> cfg.getContainerTagBodyIndent();
                case ANNOTATION_SQL_STYLE -> cfg.getAnnotationSqlStyle();
                case CONFIG_FILE_ORDER -> configFileOrder == null
                    ? ConfigLoader.formatConfigFileDiscoveryOrder(ConfigLoader.parseConfigFileDiscoveryOrder(null))
                    : configFileOrder;
            };
        }
    }

    private final class AdvancedSettingsTableModel extends AbstractTableModel {
        static final int COL_NAME = 0;
        static final int COL_KEY = 1;
        static final int COL_VALUE = 2;
        static final int COL_DESCRIPTION = 3;
        static final int COLUMN_COUNT = 4;

        private final String[] columnKeys = {
            "sqlFormatter.advanced.column.name",
            "sqlFormatter.advanced.column.key",
            "sqlFormatter.advanced.column.value",
            "sqlFormatter.advanced.column.description"
        };
        private final List<AdvancedSettingId> visibleRows = new ArrayList<>(Arrays.asList(AdvancedSettingId.values()));

        void refreshFilter() {
            String query = advancedSearchField.getText() == null
                ? ""
                : advancedSearchField.getText().trim().toLowerCase(Locale.ROOT);
            visibleRows.clear();
            for (AdvancedSettingId id : AdvancedSettingId.values()) {
                if (query.isEmpty()
                    || id.displayName().toLowerCase(Locale.ROOT).contains(query)
                    || id.descriptionWithOptions().toLowerCase(Locale.ROOT).contains(query)
                    || id.yamlKey.toLowerCase(Locale.ROOT).contains(query)) {
                    visibleRows.add(id);
                }
            }
            fireTableDataChanged();
        }

        AdvancedSettingId getSettingAt(int row) {
            return visibleRows.get(row);
        }

        boolean isModifiedFromBaseline(AdvancedSettingId id) {
            StylePreset preset = (StylePreset) presetCombo.getSelectedItem();
            ResolvedFormatConfig baseline = SqlFormatterConfig.presetDefaults(preset == null ? StylePreset.STANDARD : preset);
            String defaultOrder = ConfigLoader.formatConfigFileDiscoveryOrder(ConfigLoader.parseConfigFileDiscoveryOrder(null));
            Object baselineVal = id.extractFrom(baseline, defaultOrder);
            return !Objects.equals(advancedValues.get(id), baselineVal);
        }

        @Override
        public int getRowCount() {
            return visibleRows.size();
        }

        @Override
        public int getColumnCount() {
            return columnKeys.length;
        }

        @Override
        public String getColumnName(int column) {
            return MybatisXBundle.message(columnKeys[column]);
        }

        @Override
        public boolean isCellEditable(int rowIndex, int columnIndex) {
            return columnIndex == COL_VALUE && rowIndex >= 0 && rowIndex < visibleRows.size()
                && isAdvancedSettingEnabled(visibleRows.get(rowIndex));
        }

        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            AdvancedSettingId id = visibleRows.get(rowIndex);
            return switch (columnIndex) {
                case COL_NAME -> id.displayName();
                case COL_KEY -> id.yamlKey;
                case COL_VALUE -> advancedValues.get(id);
                case COL_DESCRIPTION -> id.descriptionWithOptions();
                default -> "";
            };
        }

        @Override
        public void setValueAt(Object aValue, int rowIndex, int columnIndex) {
            if (columnIndex != COL_VALUE || rowIndex < 0 || rowIndex >= visibleRows.size()) {
                return;
            }
            AdvancedSettingId id = visibleRows.get(rowIndex);
            Object normalized = switch (id.type) {
                case BOOLEAN -> Boolean.TRUE.equals(aValue);
                case INT -> {
                    int parsed = aValue instanceof Number n ? n.intValue() : Integer.parseInt(String.valueOf(aValue).trim());
                    yield Math.max(id.min, Math.min(id.max, parsed));
                }
                case ENUM -> aValue;
                case STRING -> aValue == null ? "" : String.valueOf(aValue).trim();
            };
            advancedValues.put(id, normalized);
            fireTableCellUpdated(rowIndex, COL_NAME);
            fireTableCellUpdated(rowIndex, COL_VALUE);
            if (id == AdvancedSettingId.USE_TABS) {
                updateIndentSizeLabel();
            }
            if (!updatingUi) {
                updatePreview();
            }
        }
    }

    private void applyRowDisabledStyle(Component comp, JTable table, boolean isSelected, @Nullable AdvancedSettingId id) {
        boolean rowEnabled = id == null || isAdvancedSettingEnabled(id);
        comp.setEnabled(rowEnabled);
        if (!rowEnabled) {
            comp.setForeground(UIManager.getColor("Label.disabledForeground"));
        } else {
            comp.setForeground(isSelected ? table.getSelectionForeground() : table.getForeground());
        }
        if (comp instanceof JComponent jc && id != null) {
            String disabledReason = getAdvancedDisabledReason(id);
            jc.setToolTipText(disabledReason != null
                ? disabledReason + " (" + id.yamlKey + ")"
                : id.yamlKey);
        }
    }

    private final class AdvancedNameCellRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected, boolean hasFocus, int row, int column) {
            Component comp = super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            if (row >= 0 && row < advancedTableModel.getRowCount()) {
                AdvancedSettingId id = advancedTableModel.getSettingAt(row);
                boolean modified = advancedTableModel.isModifiedFromBaseline(id);
                comp.setFont(comp.getFont().deriveFont(modified ? Font.BOLD : Font.PLAIN));
                applyRowDisabledStyle(comp, table, isSelected, id);
            }
            return comp;
        }
    }

    private final class AdvancedKeyCellRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected, boolean hasFocus, int row, int column) {
            Component comp = super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            AdvancedSettingId id = (row >= 0 && row < advancedTableModel.getRowCount())
                ? advancedTableModel.getSettingAt(row)
                : null;
            comp.setFont(new Font(Font.MONOSPACED, Font.PLAIN, comp.getFont().getSize()));
            applyRowDisabledStyle(comp, table, isSelected, id);
            if (id != null && isAdvancedSettingEnabled(id) && !isSelected) {
                comp.setForeground(UIUtil.getContextHelpForeground());
            }
            return comp;
        }
    }

    private final class AdvancedDescriptionCellRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected, boolean hasFocus, int row, int column) {
            Component comp = super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
            AdvancedSettingId id = (row >= 0 && row < advancedTableModel.getRowCount())
                ? advancedTableModel.getSettingAt(row)
                : null;
            applyRowDisabledStyle(comp, table, isSelected, id);
            if (comp instanceof JComponent jc && id != null && getAdvancedDisabledReason(id) == null) {
                jc.setToolTipText(id.descriptionTooltipHtml());
            }
            return comp;
        }
    }

    private final class AdvancedValueCellRenderer implements TableCellRenderer {
        private final DefaultTableCellRenderer textRenderer = new DefaultTableCellRenderer();
        private final JCheckBox checkBox = new JCheckBox();

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected, boolean hasFocus, int row, int column) {
            AdvancedSettingId id = (row >= 0 && row < advancedTableModel.getRowCount())
                ? advancedTableModel.getSettingAt(row)
                : null;
            boolean rowEnabled = id == null || isAdvancedSettingEnabled(id);
            if (id != null && id.type == AdvancedValueType.BOOLEAN) {
                checkBox.setSelected(Boolean.TRUE.equals(value));
                checkBox.setOpaque(true);
                checkBox.setBackground(isSelected ? table.getSelectionBackground() : table.getBackground());
                applyRowDisabledStyle(checkBox, table, isSelected, id);
                checkBox.setEnabled(rowEnabled);
                if (getAdvancedDisabledReason(id) == null) {
                    checkBox.setToolTipText(id.valueTooltipHtml(value));
                }
                return checkBox;
            }
            String display = id != null && id.type == AdvancedValueType.ENUM
                ? id.formatEnum(value)
                : (value == null ? "" : String.valueOf(value));
            Component comp = textRenderer.getTableCellRendererComponent(table, display, isSelected, hasFocus, row, column);
            applyRowDisabledStyle(comp, table, isSelected, id);
            if (comp instanceof JComponent jc && id != null && getAdvancedDisabledReason(id) == null) {
                jc.setToolTipText(id.valueTooltipHtml(value));
            }
            return comp;
        }
    }

    private final class AdvancedValueCellEditor extends AbstractCellEditor implements TableCellEditor {
        private final JCheckBox checkBox = new JCheckBox();
        private final ComboBox<Object> comboBox = new ComboBox<>();
        private final JBIntSpinner intSpinner = new JBIntSpinner(100, 1, 500);
        private final JBTextField textField = new JBTextField();
        private @Nullable AdvancedSettingId currentId;

        AdvancedValueCellEditor() {
            checkBox.addActionListener(e -> stopCellEditing());
            comboBox.addActionListener(e -> {
                if (currentId != null && currentId.type == AdvancedValueType.ENUM) {
                    stopCellEditing();
                }
            });
            textField.addActionListener(e -> stopCellEditing());
            if (intSpinner.getEditor() instanceof JSpinner.DefaultEditor defaultEditor) {
                JFormattedTextField spinnerTextField = defaultEditor.getTextField();
                spinnerTextField.addActionListener(e -> stopCellEditing());
            }
            KeyStroke enterKey = KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0);
            intSpinner.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT).put(enterKey, "commitAndStopEditing");
            intSpinner.getActionMap().put("commitAndStopEditing", new AbstractAction() {
                @Override
                public void actionPerformed(ActionEvent e) {
                    stopCellEditing();
                }
            });
        }

        @Override
        public boolean stopCellEditing() {
            if (currentId != null && currentId.type == AdvancedValueType.INT) {
                commitSpinnerEdit();
            }
            return super.stopCellEditing();
        }

        private void commitSpinnerEdit() {
            try {
                intSpinner.commitEdit();
            } catch (ParseException ex) {
                if (intSpinner.getEditor() instanceof JSpinner.DefaultEditor defaultEditor) {
                    String text = defaultEditor.getTextField().getText();
                    if (text != null) {
                        try {
                            int parsed = Integer.parseInt(text.trim());
                            int clamped = Math.max(intSpinner.getMin(), Math.min(intSpinner.getMax(), parsed));
                            intSpinner.setNumber(clamped);
                        } catch (NumberFormatException ignored) {
                            // Keep current spinner number when input is not a valid integer
                        }
                    }
                }
            }
        }

        @Override
        public Component getTableCellEditorComponent(JTable table, Object value, boolean isSelected, int row, int column) {
            currentId = advancedTableModel.getSettingAt(row);
            return switch (currentId.type) {
                case BOOLEAN -> {
                    checkBox.setSelected(Boolean.TRUE.equals(value));
                    checkBox.setBackground(table.getSelectionBackground());
                    yield checkBox;
                }
                case ENUM -> {
                    Enum<?>[] constants = currentId.enumClass == null ? new Enum<?>[0] : currentId.enumClass.getEnumConstants();
                    final AdvancedSettingId idRef = currentId;
                    currentId = null;
                    comboBox.setModel(new DefaultComboBoxModel<>(constants));
                    comboBox.setRenderer(SimpleListCellRenderer.create("", idRef::formatEnum));
                    comboBox.setSelectedItem(value);
                    currentId = idRef;
                    yield comboBox;
                }
                case INT -> {
                    intSpinner.setMin(currentId.min);
                    intSpinner.setMax(currentId.max);
                    int val = value instanceof Number n ? n.intValue() : currentId.min;
                    intSpinner.setNumber(Math.max(currentId.min, Math.min(currentId.max, val)));
                    yield intSpinner;
                }
                case STRING -> {
                    textField.setText(value == null ? "" : String.valueOf(value));
                    yield textField;
                }
            };
        }

        @Override
        public Object getCellEditorValue() {
            if (currentId == null) {
                return "";
            }
            return switch (currentId.type) {
                case BOOLEAN -> checkBox.isSelected();
                case ENUM -> comboBox.getSelectedItem();
                case INT -> intSpinner.getNumber();
                case STRING -> textField.getText();
            };
        }
    }

    private final class CustomDialectTableModel extends AbstractTableModel {
        private final String[] columnKeys = {
            "sqlFormatter.customDialects.column.name",
            "sqlFormatter.customDialects.column.extends",
            "sqlFormatter.customDialects.column.idQuote",
            "sqlFormatter.customDialects.column.strQuote",
            "sqlFormatter.customDialects.column.extraKeywords",
            "sqlFormatter.customDialects.column.extraFunctions"
        };

        @Override
        public int getRowCount() {
            return customDialects.size();
        }

        @Override
        public int getColumnCount() {
            return columnKeys.length;
        }

        @Override
        public String getColumnName(int column) {
            return MybatisXBundle.message(columnKeys[column]);
        }

        String getKeyAt(int row) {
            return new ArrayList<>(customDialects.keySet()).get(row);
        }

        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            String key = getKeyAt(rowIndex);
            CustomDialectConfig cfg = customDialects.get(key);
            if (cfg == null) {
                return "";
            }
            return switch (columnIndex) {
                case 0 -> key;
                case 1 -> safeStr(cfg.getExtendsDialect());
                case 2 -> safeStr(cfg.getIdentifierQuote());
                case 3 -> safeStr(cfg.getStringQuote());
                case 4 -> String.join(", ", cfg.getExtraKeywords());
                case 5 -> String.join(", ", cfg.getExtraFunctions());
                default -> "";
            };
        }

        private String safeStr(String s) {
            return s == null ? "" : s;
        }
    }

    private static final class CustomDialectEditorDialog extends DialogWrapper {
        private final JBTextField nameField = new JBTextField();
        private final JBTextField extendsField = new JBTextField();
        private final JBTextField idQuoteField = new JBTextField();
        private final JBTextField strQuoteField = new JBTextField();
        private final JBTextField extraKeywordsField = new JBTextField();
        private final JBTextField extraFunctionsField = new JBTextField();
        private final java.util.Set<String> knownDialects;

        CustomDialectEditorDialog(JComponent parent,
                                  @Nullable String name,
                                  @Nullable CustomDialectConfig existing,
                                  java.util.Set<String> knownDialects) {
            super(parent, true);
            this.knownDialects = knownDialects == null ? java.util.Set.of() : knownDialects;
            setTitle(MybatisXBundle.message(name == null
                ? "sqlFormatter.customDialect.dialog.addTitle"
                : "sqlFormatter.customDialect.dialog.editTitle"));
            setOKButtonText(MybatisXBundle.message("common.button.ok"));
            setCancelButtonText(MybatisXBundle.message("common.button.cancel"));
            if (name != null) {
                nameField.setText(name);
            }
            if (existing != null) {
                extendsField.setText(existing.getExtendsDialect() == null ? "" : existing.getExtendsDialect());
                idQuoteField.setText(existing.getIdentifierQuote() == null ? "" : existing.getIdentifierQuote());
                strQuoteField.setText(existing.getStringQuote() == null ? "" : existing.getStringQuote());
                extraKeywordsField.setText(String.join(", ", existing.getExtraKeywords()));
                extraFunctionsField.setText(String.join(", ", existing.getExtraFunctions()));
            } else {
                extendsField.setText("ansi");
            }
            init();
        }

        @Override
        protected @Nullable JComponent createCenterPanel() {
            JPanel panel = FormBuilder.createFormBuilder()
                .addLabeledComponent(MybatisXBundle.message("sqlFormatter.customDialect.dialog.name"), nameField)
                .addLabeledComponent(MybatisXBundle.message("sqlFormatter.customDialect.dialog.extends"), extendsField)
                .addLabeledComponent(MybatisXBundle.message("sqlFormatter.customDialect.dialog.idQuote"), idQuoteField)
                .addLabeledComponent(MybatisXBundle.message("sqlFormatter.customDialect.dialog.strQuote"), strQuoteField)
                .addLabeledComponent(MybatisXBundle.message("sqlFormatter.customDialect.dialog.extraKeywords"), extraKeywordsField)
                .addLabeledComponent(MybatisXBundle.message("sqlFormatter.customDialect.dialog.extraFunctions"), extraFunctionsField)
                .getPanel();
            panel.setPreferredSize(new Dimension(440, 210));
            return panel;
        }

        @Override
        protected @Nullable ValidationInfo doValidate() {
            String name = nameField.getText() == null ? "" : nameField.getText().trim();
            if (name.isEmpty()) {
                return new ValidationInfo(MybatisXBundle.message("sqlFormatter.customDialect.dialog.nameEmpty"), nameField);
            }
            String parentDialect = extendsField.getText() == null ? "" : extendsField.getText().trim();
            if (!parentDialect.isEmpty()) {
                if (parentDialect.equalsIgnoreCase(name)) {
                    return new ValidationInfo(MybatisXBundle.message("sqlFormatter.customDialect.dialog.extendsSelf"), extendsField);
                }
                if (!knownDialects.contains(parentDialect.toLowerCase(Locale.ROOT))) {
                    return new ValidationInfo(
                        MybatisXBundle.message("sqlFormatter.customDialect.dialog.extendsUnknown", parentDialect),
                        extendsField
                    );
                }
            }
            String idQuote = idQuoteField.getText() == null ? "" : idQuoteField.getText().trim();
            if (!idQuote.isEmpty() && idQuote.length() != 1 && !"[]".equals(idQuote)) {
                return new ValidationInfo(MybatisXBundle.message("sqlFormatter.customDialect.dialog.quoteInvalid"), idQuoteField);
            }
            String strQuote = strQuoteField.getText() == null ? "" : strQuoteField.getText().trim();
            if (!strQuote.isEmpty() && strQuote.length() != 1) {
                return new ValidationInfo(MybatisXBundle.message("sqlFormatter.customDialect.dialog.quoteInvalid"), strQuoteField);
            }
            return null;
        }

        String getDialectName() {
            return nameField.getText().trim();
        }

        CustomDialectConfig toCustomDialectConfig() {
            CustomDialectConfig cfg = new CustomDialectConfig();
            if (!extendsField.getText().isBlank()) {
                cfg.setExtendsDialect(extendsField.getText().trim());
            }
            if (!idQuoteField.getText().isBlank()) {
                cfg.setIdentifierQuote(idQuoteField.getText().trim());
            }
            if (!strQuoteField.getText().isBlank()) {
                cfg.setStringQuote(strQuoteField.getText().trim());
            }
            cfg.setExtraKeywords(parseCommaList(extraKeywordsField.getText()));
            cfg.setExtraFunctions(parseCommaList(extraFunctionsField.getText()));
            return cfg;
        }

        private static List<String> parseCommaList(String text) {
            List<String> list = new ArrayList<>();
            if (text == null || text.isBlank()) {
                return list;
            }
            Arrays.stream(text.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .forEach(list::add);
            return list;
        }
    }
}
