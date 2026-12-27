package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.datasource.storage.MybatisXDataSourceState;
import com.baomidou.plugin.idea.mybatisx.format.config.CustomDialectConfig;
import com.baomidou.plugin.idea.mybatisx.format.config.SqlHighlightingMode;
import com.baomidou.plugin.idea.mybatisx.format.config.SqlValidationMode;
import com.baomidou.plugin.idea.mybatisx.format.config.XmlComparisonFixStrategy;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlDialect;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlKeywordVersionRegistry;
import com.baomidou.plugin.idea.mybatisx.highlight.MyBatisXSqlColorSchemeHelper;
import com.baomidou.plugin.idea.mybatisx.highlight.MyBatisXSqlColorSettingsPage;
import com.baomidou.plugin.idea.mybatisx.highlight.SqlLanguageResolver;
import com.baomidou.plugin.idea.mybatisx.highlight.XmlAndMyBatisSqlEditorHighlighter;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.SqlSyntaxError;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.SqlSyntaxValidator;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.ui.HelpTutorialButton;
import com.intellij.application.options.colors.ColorAndFontOptions;
import com.intellij.ide.DataManager;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManager;
import com.intellij.ide.highlighter.XmlFileHighlighter;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.editor.EditorSettings;
import com.intellij.openapi.editor.ScrollType;
import com.intellij.openapi.editor.colors.CodeInsightColors;
import com.intellij.openapi.editor.colors.EditorColorsManager;
import com.intellij.openapi.editor.colors.EditorColorsScheme;
import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.openapi.editor.ex.EditorEx;
import com.intellij.openapi.editor.ex.util.LexerEditorHighlighter;
import com.intellij.openapi.editor.markup.EffectType;
import com.intellij.openapi.editor.markup.HighlighterLayer;
import com.intellij.openapi.editor.markup.HighlighterTargetArea;
import com.intellij.openapi.editor.markup.MarkupModel;
import com.intellij.openapi.editor.markup.RangeHighlighter;
import com.intellij.openapi.editor.markup.TextAttributes;
import com.intellij.openapi.fileTypes.PlainSyntaxHighlighterFactory;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.text.StringUtilRt;
import com.intellij.util.messages.MessageBusConnection;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.JBColor;
import com.intellij.ui.SimpleListCellRenderer;
import com.intellij.ui.TitledSeparator;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextArea;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.event.DocumentEvent;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.event.ActionListener;
import java.awt.FlowLayout;
import java.awt.Font;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Swing settings panel for configuring MyBatisX built-in SQL syntax highlighting,
 * standalone {@code .sql} file fallback support in Community Edition, Druid SQL syntax validation,
 * read-only global SQL dialect display, and an interactive highlighting & validation preview.
 */
public class SqlHighlightingSettingsPanel {

    public enum PreviewSample {
        MAPPER_VALID,
        MAPPER_ERROR,
        ANNOTATION_SCRIPT,
        PLAIN_SQL,
        VERSIONED_KEYWORDS
    }

    private static final String SAMPLE_MAPPER_VALID = """
        <mapper namespace="com.example.UserMapper">
            <sql id="Base_Column_List">
                id, user_name, nick_name, age, status
            </sql>

            <select id="findUsers" resultType="com.example.User">
                SELECT
                    <include refid="Base_Column_List"/>
                FROM t_user u
                <where>
                    <if test="status != null">
                        AND u.status = #{status,jdbcType=NUMERIC}
                    </if>
                    <if test="minAge != null">
                        AND u.age &gt;= #{minAge,jdbcType=NUMERIC}
                    </if>
                    <if test="ids != null and ids.size() &gt; 0">
                        AND u.id IN
                        <foreach collection="ids" item="id" open="(" separator="," close=")">
                            #{id,jdbcType=NUMERIC}
                        </foreach>
                    </if>
                </where>
                ORDER BY ${orderByClause}
            </select>
        </mapper>""";

    private static final String SAMPLE_MAPPER_ERROR = """
        <mapper namespace="com.example.UserMapper">
            <sql id="Base_Column_List">
                id, user_name, age
            </sql>

            <select id="findBrokenUsers" resultType="com.example.User">
                SELECT
                    <include refid="Base_Column_List"/>,
                FROM t_user
                WHERE id = #{id,jdbcType=NUMERIC}
            </select>
        </mapper>""";

    private static final String SAMPLE_ANNOTATION_SCRIPT = """
        <script>
        UPDATE t_user
        <set>
            <if test="userName != null">user_name = #{userName,jdbcType=VARCHAR},</if>
            <if test="age != null">age = #{age,jdbcType=NUMERIC},</if>
        </set>
        WHERE id = #{id,jdbcType=NUMERIC}
        </script>""";

    private static final String SAMPLE_PLAIN_SQL = """
        -- Standalone SQL preview
        SELECT
            u.id,
            COALESCE(u.nick_name, 'guest') AS display_name,
            JSON_ARRAY(JSON_QUOTE(u.nick_name)) AS nick_json,
            CAST(u.age AS VARCHAR) AS age_text
        FROM t_user u
        LEFT JOIN t_dept d ON u.dept_id = d.id
        WHERE u.status = 1
          AND u.age >= 18
        ORDER BY u.id DESC;""";

    private static final String SAMPLE_VERSIONED_KEYWORDS = """
        -- Version-gated keywords & functions preview (try changing default version: 5.6 / 5.7 / 8.0 / 9.0)
        WITH active_records AS (
            SELECT
                r.id,
                JSON_UNQUOTE(JSON_EXTRACT(r.payload, '$.epc')) AS epc,
                JSON_ARRAY(JSON_QUOTE(r.biz_no)) AS biz_json,
                JSON_VALUE(r.payload, '$.status') AS status_val,
                ROW_NUMBER() OVER (PARTITION BY r.biz_no ORDER BY r.id DESC) AS rn
            FROM ftw_data_change_record r
            WHERE r.deleted = 0
        )
        SELECT id, epc, biz_json, status_val
        FROM active_records
        WHERE rn = 1;""";

    private static final Color STATUS_OK_COLOR = new JBColor(new Color(0x1B7F37), new Color(0x57AB5A));
    private static final Color STATUS_ERROR_COLOR = new JBColor(new Color(0xC62828), new Color(0xF75464));

    private final JPanel rootPanel = new JPanel(new BorderLayout(0, 8));

    private final JBLabel environmentStatusLabel = new JBLabel();

    private final TitledSeparator highlightingSeparator = new TitledSeparator();
    private final JBLabel highlightingModeLabel = new JBLabel();
    private final ComboBox<SqlHighlightingMode> highlightingModeCombo = new ComboBox<>(SqlHighlightingMode.values());
    private final JBCheckBox highlightStandaloneSqlCheckBox = new JBCheckBox("", true);
    private final JBLabel colorSchemeLabel = new JBLabel();
    private final JButton editColorsButton = new JButton();
    private final ActionLink customizeColorsLink =
        new ActionLink("", (ActionListener) e -> openColorSchemeSettings());

    private final TitledSeparator validationSeparator = new TitledSeparator();
    private final JBLabel validationModeLabel = new JBLabel();
    private final ComboBox<SqlValidationMode> validationModeCombo = new ComboBox<>(SqlValidationMode.values());
    private final JBCheckBox validateTagSqlSyntaxCheckBox = new JBCheckBox("", true);

    private final TitledSeparator xmlInspectionSeparator = new TitledSeparator();
    private final JBLabel xmlComparisonFixStrategyLabel = new JBLabel();
    private final ComboBox<XmlComparisonFixStrategy> xmlComparisonFixStrategyCombo = new ComboBox<>(XmlComparisonFixStrategy.values());
    private final JBCheckBox enableDateParamInlayHintsCheckBox = new JBCheckBox("", true);
    private final JBLabel dateParamHintDisplayStyleLabel = new JBLabel();
    private final ComboBox<DateParamHintDisplayStyle> dateParamHintDisplayStyleCombo =
        new ComboBox<>(DateParamHintDisplayStyle.values());

    private final TitledSeparator dialectSeparator = new TitledSeparator();
    private final JBLabel dialectLabel = new JBLabel();
    private final JBLabel inheritedDialectValueLabel = new JBLabel("ansi");
    private final ActionLink editDialectLink = new ActionLink("", (ActionListener) e ->
        SettingsSessionContext.navigateToConfigurable(getRootPanel(), SqlLanguageConfigurable.ID));

    private final TitledSeparator keywordVersionSeparator = new TitledSeparator();
    private final JBLabel defaultVersionsLabel = new JBLabel();
    private final JBLabel mysqlVersionLabel = new JBLabel("MySQL:");
    private final JBTextField mysqlVersionField = new JBTextField(7);
    private final JBLabel postgresqlVersionLabel = new JBLabel("PostgreSQL:");
    private final JBTextField postgresqlVersionField = new JBTextField(7);
    private final JBLabel oracleVersionLabel = new JBLabel("Oracle:");
    private final JBTextField oracleVersionField = new JBTextField(7);
    private final JBLabel defaultVersionsHintLabel = new JBLabel();
    private final JBLabel keywordTableLabel = new JBLabel();
    private final JBLabel keywordTableSummaryLabel = new JBLabel();
    private final JButton configureKeywordTableButton = new JButton();

    private final HelpTutorialButton highlightingModeHelpButton =
        new HelpTutorialButton("tutorial.sqlHighlighting.mode.title", "tutorial.sqlHighlighting.mode.body");
    private final HelpTutorialButton standaloneSqlHelpButton =
        new HelpTutorialButton("tutorial.sqlHighlighting.standaloneSql.title", "tutorial.sqlHighlighting.standaloneSql.body");
    private final HelpTutorialButton validationModeHelpButton =
        new HelpTutorialButton("tutorial.sqlHighlighting.validationMode.title", "tutorial.sqlHighlighting.validationMode.body");
    private final HelpTutorialButton xmlComparisonFixStrategyHelpButton =
        new HelpTutorialButton("tutorial.sqlHighlighting.xmlFixStrategy.title", "tutorial.sqlHighlighting.xmlFixStrategy.body");
    private final HelpTutorialButton dateParamHintHelpButton =
        new HelpTutorialButton("tutorial.sqlHighlighting.dateParamHint.title", "tutorial.sqlHighlighting.dateParamHint.body");
    private final HelpTutorialButton dialectHelpButton =
        new HelpTutorialButton("tutorial.sqlHighlighting.dialect.title", "tutorial.sqlHighlighting.dialect.body");
    private final HelpTutorialButton keywordVersionHelpButton =
        new HelpTutorialButton("tutorial.sqlHighlighting.keywordVersion.title", "tutorial.sqlHighlighting.keywordVersion.body");
    private final List<HelpTutorialButton> helpButtons = List.of(
        highlightingModeHelpButton,
        standaloneSqlHelpButton,
        validationModeHelpButton,
        xmlComparisonFixStrategyHelpButton,
        dateParamHintHelpButton,
        dialectHelpButton,
        keywordVersionHelpButton
    );

    private final JBLabel previewHeaderLabel = new JBLabel();
    private final JBLabel previewSampleLabel = new JBLabel();
    private final ComboBox<PreviewSample> previewSampleCombo = new ComboBox<>(PreviewSample.values());
    private final JBTextArea previewFallbackArea = new JBTextArea();
    private final @Nullable EditorEx previewEditor;
    private final List<RangeHighlighter> previewErrorHighlighters = new ArrayList<>();
    private final JBLabel validationStatusLabel = new JBLabel();

    private final AtomicLong previewGeneration = new AtomicLong();
    private final ExecutorService previewExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "MybatisX-SqlHighlighting-Preview");
        thread.setDaemon(true);
        return thread;
    });
    private final Timer previewDebounceTimer;

    private String formatterDialect = "ansi";
    private Map<String, CustomDialectConfig> customDialects = new LinkedHashMap<>();
    private List<SqlKeywordVersionSettingsState.CustomKeywordRuleState> customKeywordRules = new ArrayList<>();
    private final Map<TextAttributesKey, TextAttributes> draftColorOverrides = new LinkedHashMap<>();
    private final @Nullable Disposable colorSchemeListenerDisposable;
    private @Nullable Consumer<Boolean> onValidateTagSqlSyntaxChanged;
    private boolean updatingUi;
    private boolean updatingPreviewText;
    private volatile boolean disposed;

    public SqlHighlightingSettingsPanel() {
        installRenderers();

        environmentStatusLabel.setForeground(UIUtil.getContextHelpForeground());
        environmentStatusLabel.setBorder(JBUI.Borders.empty(0, 0, 4, 0));

        highlightingModeLabel.setLabelFor(highlightingModeCombo);
        validationModeLabel.setLabelFor(validationModeCombo);
        xmlComparisonFixStrategyLabel.setLabelFor(xmlComparisonFixStrategyCombo);
        dateParamHintDisplayStyleLabel.setLabelFor(dateParamHintDisplayStyleCombo);

        JPanel inheritedDialectRow = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(8), 0));
        inheritedDialectRow.setOpaque(false);
        inheritedDialectValueLabel.setFont(com.intellij.util.ui.JBFont.label().asBold());
        inheritedDialectRow.add(inheritedDialectValueLabel);
        inheritedDialectRow.add(editDialectLink);

        mysqlVersionField.setText(SqlKeywordVersionSettingsState.DEFAULT_MYSQL_VERSION);
        postgresqlVersionField.setText(SqlKeywordVersionSettingsState.DEFAULT_POSTGRESQL_VERSION);
        oracleVersionField.setText(SqlKeywordVersionSettingsState.DEFAULT_ORACLE_VERSION);

        JPanel defaultVersionsInputs = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0));
        defaultVersionsInputs.setOpaque(false);
        defaultVersionsInputs.add(mysqlVersionLabel);
        defaultVersionsInputs.add(mysqlVersionField);
        defaultVersionsInputs.add(postgresqlVersionLabel);
        defaultVersionsInputs.add(postgresqlVersionField);
        defaultVersionsInputs.add(oracleVersionLabel);
        defaultVersionsInputs.add(oracleVersionField);

        defaultVersionsHintLabel.setFont(JBUI.Fonts.smallFont());
        defaultVersionsHintLabel.setForeground(UIUtil.getContextHelpForeground());
        defaultVersionsHintLabel.setBorder(JBUI.Borders.emptyLeft(4));

        JPanel keywordTableRow = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(8), 0));
        keywordTableRow.setOpaque(false);
        keywordTableSummaryLabel.setForeground(UIUtil.getContextHelpForeground());
        keywordTableRow.add(keywordTableSummaryLabel);
        keywordTableRow.add(configureKeywordTableButton);

        JPanel colorSchemeRow = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(8), 0));
        colorSchemeRow.setOpaque(false);
        colorSchemeRow.add(editColorsButton);
        colorSchemeRow.add(customizeColorsLink);

        JPanel formPanel = FormBuilder.createFormBuilder()
            .addComponent(environmentStatusLabel)
            .addComponent(highlightingSeparator)
            .addLabeledComponent(HelpTutorialButton.wrap(highlightingModeLabel, highlightingModeHelpButton), highlightingModeCombo)
            .addComponent(HelpTutorialButton.wrap(highlightStandaloneSqlCheckBox, standaloneSqlHelpButton))
            .addLabeledComponent(colorSchemeLabel, colorSchemeRow)
            .addComponent(validationSeparator)
            .addLabeledComponent(HelpTutorialButton.wrap(validationModeLabel, validationModeHelpButton), validationModeCombo)
            .addComponent(validateTagSqlSyntaxCheckBox)
            .addComponent(xmlInspectionSeparator)
            .addLabeledComponent(HelpTutorialButton.wrap(xmlComparisonFixStrategyLabel, xmlComparisonFixStrategyHelpButton), xmlComparisonFixStrategyCombo)
            .addComponent(HelpTutorialButton.wrap(enableDateParamInlayHintsCheckBox, dateParamHintHelpButton))
            .addLabeledComponent(dateParamHintDisplayStyleLabel, dateParamHintDisplayStyleCombo)
            .addComponent(dialectSeparator)
            .addLabeledComponent(HelpTutorialButton.wrap(dialectLabel, dialectHelpButton), inheritedDialectRow)
            .addComponent(keywordVersionSeparator)
            .addLabeledComponent(HelpTutorialButton.wrap(defaultVersionsLabel, keywordVersionHelpButton), defaultVersionsInputs)
            .addComponent(defaultVersionsHintLabel)
            .addLabeledComponent(keywordTableLabel, keywordTableRow)
            .getPanel();

        String initialSample = getSampleText(PreviewSample.MAPPER_VALID);
        JComponent previewComponent;
        if (ApplicationManager.getApplication() != null && ApplicationManager.getApplication().isDispatchThread()) {
            previewEditor = createPreviewEditor(initialSample);
            previewComponent = previewEditor.getComponent();
            previewComponent.setPreferredSize(new Dimension(-1, 260));
        } else {
            previewEditor = null;
            previewFallbackArea.setEditable(true);
            previewFallbackArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
            previewFallbackArea.setRows(14);
            previewFallbackArea.setText(initialSample);
            previewFallbackArea.setCaretPosition(0);
            JBScrollPane scrollPane = new JBScrollPane(previewFallbackArea);
            scrollPane.setPreferredSize(new Dimension(-1, 260));
            previewComponent = scrollPane;
        }

        JPanel previewTopBar = new JPanel(new BorderLayout(8, 0));
        previewTopBar.add(previewHeaderLabel, BorderLayout.WEST);
        JPanel sampleSelector = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        sampleSelector.add(previewSampleLabel);
        sampleSelector.add(previewSampleCombo);
        previewTopBar.add(sampleSelector, BorderLayout.EAST);

        validationStatusLabel.setBorder(JBUI.Borders.emptyTop(4));

        JPanel previewPanel = new JPanel(new BorderLayout(0, 4));
        previewPanel.setBorder(JBUI.Borders.emptyTop(6));
        previewPanel.add(previewTopBar, BorderLayout.NORTH);
        previewPanel.add(previewComponent, BorderLayout.CENTER);
        previewPanel.add(validationStatusLabel, BorderLayout.SOUTH);

        rootPanel.add(formPanel, BorderLayout.NORTH);
        rootPanel.add(previewPanel, BorderLayout.CENTER);

        previewDebounceTimer = new Timer(60, e -> dispatchPreviewValidation());
        previewDebounceTimer.setRepeats(false);

        if (ApplicationManager.getApplication() != null) {
            colorSchemeListenerDisposable = Disposer.newDisposable("MyBatisX-SqlHighlightingSettingsPanel-ColorScheme");
            MessageBusConnection conn = ApplicationManager.getApplication().getMessageBus().connect(colorSchemeListenerDisposable);
            conn.subscribe(EditorColorsManager.TOPIC, scheme -> SwingUtilities.invokeLater(() -> {
                if (!disposed) {
                    refreshPreviewHighlighter();
                }
            }));
        } else {
            colorSchemeListenerDisposable = null;
        }

        installListeners();
        inheritedDialectValueLabel.setText(formatterDialect);
        applyTexts();
        updateControlStates();
        schedulePreviewValidation();
    }

    private void installRenderers() {
        highlightingModeCombo.setRenderer(SimpleListCellRenderer.create("", mode ->
            mode == null ? "" : MybatisXBundle.message("sqlHighlighting.highlightingMode." + mode.name())
        ));
        highlightingModeCombo.setSelectedItem(SqlHighlightingMode.AUTO);

        validationModeCombo.setRenderer(SimpleListCellRenderer.create("", mode ->
            mode == null ? "" : MybatisXBundle.message("sqlHighlighting.validationMode." + mode.name())
        ));
        validationModeCombo.setSelectedItem(SqlValidationMode.AUTO);

        xmlComparisonFixStrategyCombo.setRenderer(SimpleListCellRenderer.create("", strategy ->
            strategy == null ? "" : MybatisXBundle.message("sqlHighlighting.xmlFixStrategy." + strategy.name())
        ));
        xmlComparisonFixStrategyCombo.setSelectedItem(XmlComparisonFixStrategy.ENTITY);

        dateParamHintDisplayStyleCombo.setRenderer(SimpleListCellRenderer.create("", style ->
            style == null ? "" : style.getDisplayName()
        ));
        dateParamHintDisplayStyleCombo.setSelectedItem(DateParamHintDisplayStyle.FORMAT);

        previewSampleCombo.setRenderer(SimpleListCellRenderer.create("", sample ->
            sample == null ? "" : MybatisXBundle.message("sqlHighlighting.preview.sample." + sample.name())
        ));
        previewSampleCombo.setSelectedItem(PreviewSample.MAPPER_VALID);
    }

    private void installListeners() {
        highlightingModeCombo.addActionListener(e -> {
            if (!updatingUi) {
                updateControlStates();
                refreshPreviewHighlighter();
            }
        });
        validationModeCombo.addActionListener(e -> {
            if (!updatingUi) {
                updateControlStates();
                schedulePreviewValidation();
            }
        });
        validateTagSqlSyntaxCheckBox.addActionListener(e -> {
            if (!updatingUi && onValidateTagSqlSyntaxChanged != null) {
                onValidateTagSqlSyntaxChanged.accept(validateTagSqlSyntaxCheckBox.isSelected());
            }
        });
        enableDateParamInlayHintsCheckBox.addActionListener(e -> {
            if (!updatingUi) {
                updateControlStates();
            }
        });
        previewSampleCombo.addActionListener(e -> {
            if (!updatingUi) {
                loadPreviewSample((PreviewSample) previewSampleCombo.getSelectedItem());
                refreshPreviewHighlighter();
                schedulePreviewValidation();
            }
        });
        DocumentAdapter versionFieldListener = new DocumentAdapter() {
            @Override
            protected void textChanged(@NotNull DocumentEvent e) {
                if (!updatingUi) {
                    refreshPreviewHighlighter();
                }
            }
        };
        mysqlVersionField.getDocument().addDocumentListener(versionFieldListener);
        postgresqlVersionField.getDocument().addDocumentListener(versionFieldListener);
        oracleVersionField.getDocument().addDocumentListener(versionFieldListener);
        editColorsButton.addActionListener(e -> openColorCustomizationDialog());
        configureKeywordTableButton.addActionListener(e -> openKeywordVersionDialog());
        if (previewEditor != null) {
            previewEditor.getDocument().addDocumentListener(new com.intellij.openapi.editor.event.DocumentListener() {
                @Override
                public void documentChanged(@NotNull com.intellij.openapi.editor.event.DocumentEvent event) {
                    if (!updatingPreviewText && !updatingUi) {
                        schedulePreviewValidation();
                    }
                }
            });
        } else {
            previewFallbackArea.getDocument().addDocumentListener(new DocumentAdapter() {
                @Override
                protected void textChanged(@NotNull DocumentEvent e) {
                    if (!updatingPreviewText && !updatingUi) {
                        schedulePreviewValidation();
                    }
                }
            });
        }
    }

    public void applyTexts() {
        boolean hasExternal = SqlLanguageResolver.hasExternalSqlLanguage();
        environmentStatusLabel.setText(MybatisXBundle.message(
            hasExternal ? "sqlHighlighting.env.externalSqlDetected" : "sqlHighlighting.env.communityMode"
        ));

        highlightingSeparator.setText(MybatisXBundle.message("sqlHighlighting.section.highlighting"));
        highlightingModeLabel.setText(MybatisXBundle.message("sqlHighlighting.label.highlightingMode"));
        highlightStandaloneSqlCheckBox.setText(MybatisXBundle.message("sqlHighlighting.checkbox.standaloneSql"));
        highlightStandaloneSqlCheckBox.setToolTipText(MybatisXBundle.message("sqlHighlighting.tooltip.standaloneSql"));
        colorSchemeLabel.setText(MybatisXBundle.message("sqlHighlighting.label.colorScheme"));
        editColorsButton.setText(MybatisXBundle.message("sqlHighlighting.button.editColors"));
        customizeColorsLink.setText(MybatisXBundle.message("sqlHighlighting.link.customizeColors"));

        validationSeparator.setText(MybatisXBundle.message("sqlHighlighting.section.validation"));
        validationModeLabel.setText(MybatisXBundle.message("sqlHighlighting.label.validationMode"));
        validateTagSqlSyntaxCheckBox.setText(MybatisXBundle.message("dataSource.validateTagSqlSyntax.label"));
        validateTagSqlSyntaxCheckBox.setToolTipText(MybatisXBundle.message("dataSource.validateTagSqlSyntax.tooltip"));

        xmlInspectionSeparator.setText(MybatisXBundle.message("sqlHighlighting.section.xmlInspection"));
        xmlComparisonFixStrategyLabel.setText(MybatisXBundle.message("sqlHighlighting.label.xmlFixStrategy"));
        enableDateParamInlayHintsCheckBox.setText(MybatisXBundle.message("settings.dateParam.enableInlay.label"));
        enableDateParamInlayHintsCheckBox.setToolTipText(MybatisXBundle.message("settings.dateParam.enableInlay.tooltip"));
        dateParamHintDisplayStyleLabel.setText(MybatisXBundle.message("settings.dateParam.displayStyle.label"));

        dialectSeparator.setText(MybatisXBundle.message("sqlHighlighting.section.dialect"));
        dialectLabel.setText(MybatisXBundle.message("sqlHighlighting.label.dialect"));
        editDialectLink.setText(MybatisXBundle.message("settings.common.editGlobalDialect"));
        inheritedDialectValueLabel.setText(formatterDialect);

        keywordVersionSeparator.setText(MybatisXBundle.message("sqlHighlighting.section.keywordVersion"));
        defaultVersionsLabel.setText(MybatisXBundle.message("sqlHighlighting.label.defaultVersions"));
        defaultVersionsHintLabel.setText(MybatisXBundle.message("sqlHighlighting.hint.defaultVersions"));
        mysqlVersionField.getEmptyText().setText(SqlKeywordVersionSettingsState.DEFAULT_MYSQL_VERSION);
        postgresqlVersionField.getEmptyText().setText(SqlKeywordVersionSettingsState.DEFAULT_POSTGRESQL_VERSION);
        oracleVersionField.getEmptyText().setText(SqlKeywordVersionSettingsState.DEFAULT_ORACLE_VERSION);
        keywordTableLabel.setText(MybatisXBundle.message("sqlHighlighting.label.keywordTable"));
        configureKeywordTableButton.setText(MybatisXBundle.message("sqlHighlighting.button.configureKeywordTable"));
        updateKeywordTableSummary();

        previewHeaderLabel.setText(MybatisXBundle.message("sqlHighlighting.label.preview"));
        previewSampleLabel.setText(MybatisXBundle.message("sqlHighlighting.label.previewSample"));

        for (HelpTutorialButton button : helpButtons) {
            button.applyTexts();
        }

        updateControlStates();
        highlightingModeCombo.repaint();
        validationModeCombo.repaint();
        xmlComparisonFixStrategyCombo.repaint();
        dateParamHintDisplayStyleCombo.repaint();
        previewSampleCombo.repaint();
        schedulePreviewValidation();

        rootPanel.revalidate();
        rootPanel.repaint();
    }

    public void loadFrom(@NotNull MybatisXSettings settings) {
        SqlFormatterSettingsState fmtState = settings.getSqlFormatter();
        this.formatterDialect = (fmtState != null && fmtState.getDialect() != null && !fmtState.getDialect().isBlank())
            ? fmtState.getDialect().trim()
            : "ansi";
        Map<String, CustomDialectConfig> customCopy = new LinkedHashMap<>();
        if (fmtState != null && fmtState.getCustomDialects() != null) {
            for (Map.Entry<String, SqlFormatterSettingsState.CustomDialectState> entry : fmtState.getCustomDialects().entrySet()) {
                if (entry.getKey() != null && !entry.getKey().isBlank() && entry.getValue() != null) {
                    customCopy.put(entry.getKey().trim(), entry.getValue().toCustomDialectConfig());
                }
            }
        }
        this.customDialects = customCopy;

        updatingUi = true;
        try {
            highlightingModeCombo.setSelectedItem(settings.getSqlHighlightingModeOption());
            highlightStandaloneSqlCheckBox.setSelected(settings.isSqlHighlightStandaloneSqlFiles());
            validationModeCombo.setSelectedItem(settings.getSqlValidationModeOption());
            validateTagSqlSyntaxCheckBox.setSelected(MybatisXDataSourceState.isValidateTagSqlSyntaxSafe());
            xmlComparisonFixStrategyCombo.setSelectedItem(settings.getXmlComparisonFixStrategyOption());
            enableDateParamInlayHintsCheckBox.setSelected(settings.isDateParamInlayHintsEnabled());
            dateParamHintDisplayStyleCombo.setSelectedItem(settings.getDateParamHintDisplayStyleOption());
            inheritedDialectValueLabel.setText(formatterDialect);
            SqlKeywordVersionSettingsState kvState = settings.getSqlKeywordVersion().normalized();
            mysqlVersionField.setText(kvState.getMysqlDefaultVersion());
            postgresqlVersionField.setText(kvState.getPostgresqlDefaultVersion());
            oracleVersionField.setText(kvState.getOracleDefaultVersion());
            customKeywordRules = new ArrayList<>();
            for (SqlKeywordVersionSettingsState.CustomKeywordRuleState r : kvState.getCustomRules()) {
                customKeywordRules.add(r.copy());
            }
            draftColorOverrides.clear();
            updateKeywordTableSummary();
        } finally {
            updatingUi = false;
        }
        updateControlStates();
        refreshPreviewHighlighter();
        schedulePreviewValidation();
    }

    public @NotNull JPanel getRootPanel() {
        return rootPanel;
    }

    public @NotNull SqlHighlightingMode getSqlHighlightingMode() {
        Object selected = highlightingModeCombo.getSelectedItem();
        return selected instanceof SqlHighlightingMode mode ? mode : SqlHighlightingMode.AUTO;
    }

    public void setSqlHighlightingMode(@Nullable SqlHighlightingMode mode) {
        highlightingModeCombo.setSelectedItem(mode == null ? SqlHighlightingMode.AUTO : mode);
        updateControlStates();
        refreshPreviewHighlighter();
    }

    public boolean isHighlightStandaloneSqlFiles() {
        return highlightStandaloneSqlCheckBox.isSelected();
    }

    public void setHighlightStandaloneSqlFiles(boolean enabled) {
        highlightStandaloneSqlCheckBox.setSelected(enabled);
    }

    public @NotNull SqlValidationMode getSqlValidationMode() {
        Object selected = validationModeCombo.getSelectedItem();
        return selected instanceof SqlValidationMode mode ? mode : SqlValidationMode.AUTO;
    }

    public void setSqlValidationMode(@Nullable SqlValidationMode mode) {
        validationModeCombo.setSelectedItem(mode == null ? SqlValidationMode.AUTO : mode);
        updateControlStates();
        schedulePreviewValidation();
    }

    public boolean isValidateTagSqlSyntax() {
        return validateTagSqlSyntaxCheckBox.isSelected();
    }

    public void setValidateTagSqlSyntax(boolean enabled) {
        boolean prevUpdating = updatingUi;
        updatingUi = true;
        try {
            validateTagSqlSyntaxCheckBox.setSelected(enabled);
        } finally {
            updatingUi = prevUpdating;
        }
    }

    public void setOnValidateTagSqlSyntaxChanged(@Nullable Consumer<Boolean> listener) {
        this.onValidateTagSqlSyntaxChanged = listener;
    }

    public void updateInheritedDialect(@Nullable String dialect,
                                       @Nullable Map<String, CustomDialectConfig> custom) {
        this.formatterDialect = (dialect == null || dialect.isBlank()) ? "ansi" : dialect.trim();
        this.customDialects = SettingsSessionContext.deepCopyCustomDialects(custom);
        inheritedDialectValueLabel.setText(formatterDialect);
        refreshPreviewHighlighter();
        schedulePreviewValidation();
    }

    public @NotNull String getInheritedDialect() {
        return formatterDialect;
    }

    public @NotNull XmlComparisonFixStrategy getXmlComparisonFixStrategy() {
        Object selected = xmlComparisonFixStrategyCombo.getSelectedItem();
        return selected instanceof XmlComparisonFixStrategy strategy ? strategy : XmlComparisonFixStrategy.ENTITY;
    }

    public void setXmlComparisonFixStrategy(@Nullable XmlComparisonFixStrategy strategy) {
        xmlComparisonFixStrategyCombo.setSelectedItem(strategy == null ? XmlComparisonFixStrategy.ENTITY : strategy);
    }

    public boolean isDateParamInlayHintsEnabled() {
        return enableDateParamInlayHintsCheckBox.isSelected();
    }

    public void setDateParamInlayHintsEnabled(boolean enabled) {
        enableDateParamInlayHintsCheckBox.setSelected(enabled);
        updateControlStates();
    }

    public @NotNull DateParamHintDisplayStyle getDateParamHintDisplayStyle() {
        Object selected = dateParamHintDisplayStyleCombo.getSelectedItem();
        return selected instanceof DateParamHintDisplayStyle style ? style : DateParamHintDisplayStyle.FORMAT;
    }

    public void setDateParamHintDisplayStyle(@Nullable DateParamHintDisplayStyle style) {
        dateParamHintDisplayStyleCombo.setSelectedItem(style == null ? DateParamHintDisplayStyle.FORMAT : style);
    }

    public @NotNull SqlKeywordVersionSettingsState getKeywordVersionSettings() {
        SqlKeywordVersionSettingsState state = new SqlKeywordVersionSettingsState();
        state.setMysqlDefaultVersion(mysqlVersionField.getText());
        state.setPostgresqlDefaultVersion(postgresqlVersionField.getText());
        state.setOracleDefaultVersion(oracleVersionField.getText());
        state.setCustomRules(customKeywordRules);
        return state;
    }

    public void setKeywordVersionSettings(@Nullable SqlKeywordVersionSettingsState state) {
        SqlKeywordVersionSettingsState effective = state == null
            ? new SqlKeywordVersionSettingsState()
            : state.normalized();
        boolean prevUpdating = updatingUi;
        updatingUi = true;
        try {
            mysqlVersionField.setText(effective.getMysqlDefaultVersion());
            postgresqlVersionField.setText(effective.getPostgresqlDefaultVersion());
            oracleVersionField.setText(effective.getOracleDefaultVersion());
            customKeywordRules = new ArrayList<>();
            for (SqlKeywordVersionSettingsState.CustomKeywordRuleState r : effective.getCustomRules()) {
                customKeywordRules.add(r.copy());
            }
            updateKeywordTableSummary();
        } finally {
            updatingUi = prevUpdating;
        }
        refreshPreviewHighlighter();
    }

    public @NotNull String getMysqlDefaultVersion() {
        return mysqlVersionField.getText() == null ? "" : mysqlVersionField.getText().trim();
    }

    public void setMysqlDefaultVersion(@Nullable String version) {
        mysqlVersionField.setText(version == null ? "" : version.trim());
    }

    public @NotNull String getPostgresqlDefaultVersion() {
        return postgresqlVersionField.getText() == null ? "" : postgresqlVersionField.getText().trim();
    }

    public void setPostgresqlDefaultVersion(@Nullable String version) {
        postgresqlVersionField.setText(version == null ? "" : version.trim());
    }

    public @NotNull String getOracleDefaultVersion() {
        return oracleVersionField.getText() == null ? "" : oracleVersionField.getText().trim();
    }

    public void setOracleDefaultVersion(@Nullable String version) {
        oracleVersionField.setText(version == null ? "" : version.trim());
    }

    public boolean hasPendingColorOverrides() {
        return !draftColorOverrides.isEmpty();
    }

    public @NotNull Map<TextAttributesKey, TextAttributes> getDraftColorOverrides() {
        Map<TextAttributesKey, TextAttributes> copy = new LinkedHashMap<>();
        for (Map.Entry<TextAttributesKey, TextAttributes> entry : draftColorOverrides.entrySet()) {
            if (entry.getKey() != null && entry.getValue() != null) {
                copy.put(entry.getKey(), entry.getValue().clone());
            }
        }
        return copy;
    }

    public void setDraftColorOverrides(@Nullable Map<TextAttributesKey, TextAttributes> overrides) {
        draftColorOverrides.clear();
        if (overrides != null) {
            for (Map.Entry<TextAttributesKey, TextAttributes> entry : overrides.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null) {
                    draftColorOverrides.put(entry.getKey(), entry.getValue().clone());
                }
            }
        }
        refreshPreviewHighlighter();
    }

    public void clearDraftColorOverrides() {
        if (!draftColorOverrides.isEmpty()) {
            draftColorOverrides.clear();
            refreshPreviewHighlighter();
        }
    }

    public static @NotNull String getSampleText(@Nullable PreviewSample sample) {
        PreviewSample effective = sample == null ? PreviewSample.MAPPER_VALID : sample;
        return switch (effective) {
            case MAPPER_VALID -> SAMPLE_MAPPER_VALID;
            case MAPPER_ERROR -> SAMPLE_MAPPER_ERROR;
            case ANNOTATION_SCRIPT -> SAMPLE_ANNOTATION_SCRIPT;
            case PLAIN_SQL -> SAMPLE_PLAIN_SQL;
            case VERSIONED_KEYWORDS -> SAMPLE_VERSIONED_KEYWORDS;
        };
    }

    public void dispose() {
        disposed = true;
        previewDebounceTimer.stop();
        previewExecutor.shutdownNow();
        if (colorSchemeListenerDisposable != null) {
            Disposer.dispose(colorSchemeListenerDisposable);
        }
        if (previewEditor != null && !previewEditor.isDisposed()) {
            clearPreviewErrors();
            EditorFactory.getInstance().releaseEditor(previewEditor);
        }
    }

    private void updateControlStates() {
        boolean highlightingEnabled = getSqlHighlightingMode() != SqlHighlightingMode.DISABLED;
        boolean validationEnabled = getSqlValidationMode() != SqlValidationMode.DISABLED;
        boolean hasExternalSql = SqlLanguageResolver.hasExternalSqlLanguage();

        boolean standaloneAllowed = highlightingEnabled && !hasExternalSql;
        highlightStandaloneSqlCheckBox.setEnabled(standaloneAllowed);
        if (!highlightingEnabled) {
            highlightStandaloneSqlCheckBox.setToolTipText(MybatisXBundle.message("sqlHighlighting.tooltip.standaloneSqlDisabledByMode"));
        } else if (hasExternalSql) {
            highlightStandaloneSqlCheckBox.setToolTipText(MybatisXBundle.message("sqlHighlighting.tooltip.standaloneSqlDisabledByExternal"));
        } else {
            highlightStandaloneSqlCheckBox.setToolTipText(MybatisXBundle.message("sqlHighlighting.tooltip.standaloneSql"));
        }

        editColorsButton.setEnabled(highlightingEnabled);
        editColorsButton.setToolTipText(highlightingEnabled
            ? null
            : MybatisXBundle.message("sqlHighlighting.tooltip.colorSchemeDisabled"));
        customizeColorsLink.setEnabled(highlightingEnabled);
        customizeColorsLink.setToolTipText(highlightingEnabled
            ? null
            : MybatisXBundle.message("sqlHighlighting.tooltip.colorSchemeDisabled"));

        mysqlVersionField.setEnabled(highlightingEnabled);
        postgresqlVersionField.setEnabled(highlightingEnabled);
        oracleVersionField.setEnabled(highlightingEnabled);
        configureKeywordTableButton.setEnabled(highlightingEnabled);

        validateTagSqlSyntaxCheckBox.setEnabled(validationEnabled);
        validateTagSqlSyntaxCheckBox.setToolTipText(MybatisXBundle.message(
            validationEnabled
                ? "dataSource.validateTagSqlSyntax.tooltip"
                : "sqlHighlighting.tooltip.validateTagSqlDisabled"
        ));

        dateParamHintDisplayStyleCombo.setEnabled(enableDateParamInlayHintsCheckBox.isSelected());
    }

    private void openKeywordVersionDialog() {
        KeywordVersionConfigDialog dialog = new KeywordVersionConfigDialog(rootPanel, customKeywordRules);
        if (dialog.showAndGet()) {
            this.customKeywordRules = dialog.getCustomRules();
            updateKeywordTableSummary();
            refreshPreviewHighlighter();
        }
    }

    private void updateKeywordTableSummary() {
        int builtInCount = SqlKeywordVersionRegistry.getBuiltInEntries().size();
        int customCount = customKeywordRules.size();
        keywordTableSummaryLabel.setText(MybatisXBundle.message(
            "sqlHighlighting.summary.keywordTable",
            builtInCount,
            customCount
        ));
    }

    private @NotNull SqlDialect resolvePreviewDialect() {
        return SqlLanguageResolver.resolveDialect(formatterDialect, customDialects, getKeywordVersionSettings());
    }

    private void openColorCustomizationDialog() {
        EditorColorsScheme baseScheme = MyBatisXSqlColorSchemeHelper.getGlobalSchemeSafely();
        SqlColorCustomizationDialog dialog = new SqlColorCustomizationDialog(
            rootPanel,
            baseScheme,
            draftColorOverrides
        );
        if (dialog.showAndGet()) {
            setDraftColorOverrides(dialog.getOverrides());
        }
    }

    private void openColorSchemeSettings() {
        if (ApplicationManager.getApplication() == null) {
            return;
        }
        ColorAndFontOptions.selectOrEditColor(
            DataManager.getInstance().getDataContext(rootPanel),
            null,
            MyBatisXSqlColorSettingsPage.class
        );
    }

    private @NotNull EditorEx createPreviewEditor(@NotNull String initialText) {
        String normalized = StringUtilRt.convertLineSeparators(initialText);
        Document document = EditorFactory.getInstance().createDocument(normalized);
        EditorEx editor = (EditorEx) EditorFactory.getInstance().createEditor(document);
        EditorSettings settings = editor.getSettings();
        settings.setLineNumbersShown(true);
        settings.setLineMarkerAreaShown(false);
        settings.setFoldingOutlineShown(false);
        settings.setRightMarginShown(false);
        settings.setIndentGuidesShown(false);
        settings.setAdditionalLinesCount(0);
        settings.setAdditionalColumnsCount(1);
        settings.setVirtualSpace(false);
        settings.setCaretRowShown(true);
        EditorColorsScheme scheme = resolvePreviewColorScheme();
        editor.setColorsScheme(scheme);
        editor.setHighlighter(createHighlighterForCurrentMode(scheme, normalized));
        editor.setHorizontalScrollbarVisible(true);
        editor.setVerticalScrollbarVisible(true);
        return editor;
    }

    private @NotNull EditorColorsScheme resolvePreviewColorScheme() {
        EditorColorsScheme global = EditorColorsManager.getInstance().getGlobalScheme();
        return MyBatisXSqlColorSchemeHelper.createPreviewScheme(global, draftColorOverrides);
    }

    private @NotNull LexerEditorHighlighter createHighlighterForCurrentMode(@NotNull EditorColorsScheme scheme,
                                                                            @NotNull String text) {
        if (getSqlHighlightingMode() == SqlHighlightingMode.DISABLED) {
            boolean looksXml = text.trim().startsWith("<");
            if (looksXml) {
                return new LexerEditorHighlighter(new XmlFileHighlighter(), scheme);
            }
            return new LexerEditorHighlighter(
                new PlainSyntaxHighlighterFactory().getSyntaxHighlighter(null, null),
                scheme
            );
        }
        return new XmlAndMyBatisSqlEditorHighlighter(scheme, this::resolvePreviewDialect);
    }

    private void refreshPreviewHighlighter() {
        if (previewEditor == null || previewEditor.isDisposed()) {
            return;
        }
        EditorColorsScheme scheme = resolvePreviewColorScheme();
        previewEditor.setColorsScheme(scheme);
        previewEditor.setHighlighter(createHighlighterForCurrentMode(scheme, previewEditor.getDocument().getText()));
    }

    private void loadPreviewSample(@Nullable PreviewSample sample) {
        String text = getSampleText(sample);
        updatingPreviewText = true;
        try {
            if (previewEditor != null && !previewEditor.isDisposed()) {
                String normalized = StringUtilRt.convertLineSeparators(text);
                ApplicationManager.getApplication().runWriteAction(() -> previewEditor.getDocument().setText(normalized));
                previewEditor.getCaretModel().moveToOffset(0);
                previewEditor.getScrollingModel().scrollToCaret(ScrollType.RELATIVE);
            } else {
                previewFallbackArea.setText(text);
                previewFallbackArea.setCaretPosition(0);
            }
        } finally {
            updatingPreviewText = false;
        }
    }

    private @NotNull String getPreviewText() {
        if (previewEditor != null && !previewEditor.isDisposed()) {
            return previewEditor.getDocument().getText();
        }
        return previewFallbackArea.getText();
    }

    private void schedulePreviewValidation() {
        if (disposed) {
            return;
        }
        previewDebounceTimer.restart();
    }

    private void dispatchPreviewValidation() {
        if (disposed) {
            return;
        }
        SqlValidationMode mode = getSqlValidationMode();
        if (mode == SqlValidationMode.DISABLED) {
            clearPreviewErrors();
            validationStatusLabel.setForeground(UIUtil.getContextHelpForeground());
            validationStatusLabel.setText(MybatisXBundle.message("sqlHighlighting.preview.status.disabled"));
            return;
        }
        final String text = getPreviewText();
        final SqlDialect dialect = resolvePreviewDialect();
        final Project previewProject = resolveActiveProject();
        final boolean autoYieldsInUltimate = mode == SqlValidationMode.AUTO && SqlLanguageResolver.hasExternalSqlLanguage();
        final long generation = previewGeneration.incrementAndGet();

        previewExecutor.execute(() -> {
            if (disposed || generation != previewGeneration.get()) {
                return;
            }
            List<SqlSyntaxError> errors = SqlSyntaxValidator.validateDocumentText(text, dialect, previewProject);
            if (disposed || generation != previewGeneration.get()) {
                return;
            }
            SwingUtilities.invokeLater(() -> {
                if (!disposed && generation == previewGeneration.get()) {
                    applyPreviewErrors(errors);
                    updateValidationStatusLabel(errors, autoYieldsInUltimate);
                }
            });
        });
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

    private void updateValidationStatusLabel(@NotNull List<SqlSyntaxError> errors, boolean autoYieldsInUltimate) {
        if (errors.isEmpty()) {
            validationStatusLabel.setForeground(STATUS_OK_COLOR);
            validationStatusLabel.setText(MybatisXBundle.message(
                autoYieldsInUltimate
                    ? "sqlHighlighting.preview.status.okAutoYield"
                    : "sqlHighlighting.preview.status.ok"
            ));
            return;
        }
        SqlSyntaxError first = errors.get(0);
        validationStatusLabel.setForeground(STATUS_ERROR_COLOR);
        validationStatusLabel.setText(MybatisXBundle.message(
            "sqlHighlighting.preview.status.error",
            first.line(),
            first.column(),
            first.message()
        ));
    }

    private void clearPreviewErrors() {
        if (previewEditor != null && !previewEditor.isDisposed()) {
            MarkupModel markup = previewEditor.getMarkupModel();
            for (RangeHighlighter highlighter : previewErrorHighlighters) {
                if (highlighter.isValid()) {
                    markup.removeHighlighter(highlighter);
                }
            }
        }
        previewErrorHighlighters.clear();
    }

    private void applyPreviewErrors(@NotNull List<SqlSyntaxError> errors) {
        clearPreviewErrors();
        if (previewEditor == null || previewEditor.isDisposed() || errors.isEmpty()) {
            return;
        }
        int docLen = previewEditor.getDocument().getTextLength();
        if (docLen == 0) {
            return;
        }
        EditorColorsScheme scheme = previewEditor.getColorsScheme();
        TextAttributes base = scheme.getAttributes(CodeInsightColors.ERRORS_ATTRIBUTES);
        Color errorColor = base != null && base.getEffectColor() != null ? base.getEffectColor() : JBColor.RED;
        TextAttributes waveAttrs = new TextAttributes();
        waveAttrs.setEffectType(EffectType.WAVE_UNDERSCORE);
        waveAttrs.setEffectColor(errorColor);
        waveAttrs.setErrorStripeColor(errorColor);

        MarkupModel markup = previewEditor.getMarkupModel();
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
            previewErrorHighlighters.add(highlighter);
        }
    }
}
