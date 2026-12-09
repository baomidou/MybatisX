package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.format.SqlFormatterFacade;
import com.baomidou.plugin.idea.mybatisx.format.config.AnnotationSqlStyle;
import com.baomidou.plugin.idea.mybatisx.format.config.CaseOption;
import com.baomidou.plugin.idea.mybatisx.format.config.ConfigLoader;
import com.baomidou.plugin.idea.mybatisx.format.ide.MybatisSqlPostFormatProcessor;
import com.baomidou.plugin.idea.mybatisx.format.config.CommaPosition;
import com.baomidou.plugin.idea.mybatisx.format.config.CustomDialectConfig;
import com.baomidou.plugin.idea.mybatisx.format.config.DynamicTagAlignment;
import com.baomidou.plugin.idea.mybatisx.format.config.InsertWidthMode;
import com.baomidou.plugin.idea.mybatisx.format.config.KeywordAlignment;
import com.baomidou.plugin.idea.mybatisx.format.config.ParenCloseAlignment;
import com.baomidou.plugin.idea.mybatisx.format.config.ParenOpenAlignment;
import com.baomidou.plugin.idea.mybatisx.format.config.OperatorPosition;
import com.baomidou.plugin.idea.mybatisx.format.config.SelectColumnsMode;
import com.baomidou.plugin.idea.mybatisx.format.config.SemicolonMode;
import com.baomidou.plugin.idea.mybatisx.format.config.SqlFormatterConfig;
import com.baomidou.plugin.idea.mybatisx.format.config.SqlFormatterConfig.ResolvedFormatConfig;
import com.baomidou.plugin.idea.mybatisx.format.config.StylePreset;
import com.baomidou.plugin.idea.mybatisx.format.dialect.BuiltInDialects;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import java.util.Locale;
import com.intellij.ide.DataManager;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.WriteAction;
import com.intellij.openapi.editor.colors.EditorColorsManager;
import com.intellij.openapi.editor.colors.EditorFontType;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManager;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.ui.JBIntSpinner;
import com.intellij.ui.SimpleListCellRenderer;
import com.intellij.ui.ToolbarDecorator;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTabbedPane;
import com.intellij.ui.components.JBTextArea;
import com.intellij.ui.components.JBTextField;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.Nullable;

import javax.swing.DefaultComboBoxModel;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JScrollBar;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.table.AbstractTableModel;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionListener;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
    private final JBCheckBox showFormatSqlActionCheckBox = new JBCheckBox("", true);
    private final JBLabel hintLabel = new JBLabel();
    private final JButton resetPresetButton = new JButton();
    private final JButton copyYamlButton = new JButton();
    private final JButton generateFileButton = new JButton();
    private final JBTabbedPane tabbedPane = new JBTabbedPane();

    private final JBLabel dialectLabel = new JBLabel();
    private final JBLabel presetLabel = new JBLabel();
    private final JBLabel indentSizeLabel = new JBLabel();
    private final JBLabel maxLineLengthLabel = new JBLabel();
    private final JBLabel semicolonLabel = new JBLabel();
    private final JBLabel keywordCaseLabel = new JBLabel();
    private final JBLabel functionCaseLabel = new JBLabel();
    private final JBLabel dataTypeCaseLabel = new JBLabel();
    private final JBLabel identifierCaseLabel = new JBLabel();

    private final ComboBox<String> dialectCombo = new ComboBox<>();
    private final ComboBox<StylePreset> presetCombo = new ComboBox<>(StylePreset.values());
    private final JBIntSpinner indentSizeSpinner = new JBIntSpinner(4, 1, 16);
    private final JBCheckBox useTabsCheckBox = new JBCheckBox();
    private final JBIntSpinner maxLineLengthSpinner = new JBIntSpinner(100, 20, 500);
    private final JBCheckBox preserveBlankLinesCheckBox = new JBCheckBox();
    private final ComboBox<SemicolonMode> semicolonCombo = new ComboBox<>(SemicolonMode.values());

    private final ComboBox<CaseOption> keywordCaseCombo = new ComboBox<>(CaseOption.values());
    private final ComboBox<CaseOption> functionCaseCombo = new ComboBox<>(CaseOption.values());
    private final ComboBox<CaseOption> dataTypeCaseCombo = new ComboBox<>(CaseOption.values());
    private final ComboBox<CaseOption> identifierCaseCombo = new ComboBox<>(CaseOption.values());

    private final JBCheckBox majorClausesCheckBox = new JBCheckBox();
    private final JBLabel selectColumnsLabel = new JBLabel();
    private final ComboBox<SelectColumnsMode> selectColumnsCombo = new ComboBox<>(SelectColumnsMode.values());
    private final JBLabel insertColumnsLabel = new JBLabel();
    private final ComboBox<SelectColumnsMode> insertColumnsCombo = new ComboBox<>(SelectColumnsMode.values());
    private final JBLabel insertWidthModeLabel = new JBLabel();
    private final ComboBox<InsertWidthMode> insertWidthModeCombo = new ComboBox<>(InsertWidthMode.values());
    private final JBLabel insertMaxLineLengthLabel = new JBLabel();
    private final JBIntSpinner insertMaxLineLengthSpinner = new JBIntSpinner(100, 20, 500);
    private final JBLabel commaPositionLabel = new JBLabel();
    private final ComboBox<CommaPosition> commaPositionCombo = new ComboBox<>(CommaPosition.values());
    private final JBCheckBox joinBreakCheckBox = new JBCheckBox();
    private final JBCheckBox joinOnNewLineCheckBox = new JBCheckBox();
    private final JBLabel logicalOperatorLabel = new JBLabel();
    private final ComboBox<OperatorPosition> logicalOperatorCombo = new ComboBox<>(OperatorPosition.values());
    private final JBCheckBox subqueryNewlineCheckBox = new JBCheckBox();

    private final JBLabel keywordAlignmentLabel = new JBLabel();
    private final ComboBox<KeywordAlignment> keywordAlignmentCombo = new ComboBox<>(KeywordAlignment.values());
    private final JBCheckBox alignAliasesCheckBox = new JBCheckBox();
    private final JBCheckBox alignOperatorsCheckBox = new JBCheckBox();
    private final JBLabel parenOpenAlignmentLabel = new JBLabel();
    private final ComboBox<ParenOpenAlignment> parenOpenAlignmentCombo = new ComboBox<>(ParenOpenAlignment.values());
    private final JBLabel parenCloseAlignmentLabel = new JBLabel();
    private final ComboBox<ParenCloseAlignment> parenCloseAlignmentCombo = new ComboBox<>(ParenCloseAlignment.values());

    private final JBCheckBox preservePlaceholdersCheckBox = new JBCheckBox();
    private final JBCheckBox formatDynamicTagsCheckBox = new JBCheckBox();
    private final JBLabel dynamicTagAlignmentLabel = new JBLabel();
    private final ComboBox<DynamicTagAlignment> dynamicTagAlignmentCombo = new ComboBox<>(DynamicTagAlignment.values());
    private final JBCheckBox formatAnnotationSqlCheckBox = new JBCheckBox();
    private final JBLabel annotationSqlStyleLabel = new JBLabel();
    private final ComboBox<AnnotationSqlStyle> annotationSqlStyleCombo = new ComboBox<>(AnnotationSqlStyle.values());
    private final JBLabel configFileOrderLabel = new JBLabel();
    private final JBTextField configFileOrderField = new JBTextField();

    private final JBLabel customDialectsDescLabel = new JBLabel();
    private final Map<String, CustomDialectConfig> customDialects = new LinkedHashMap<>();
    private final CustomDialectTableModel customDialectTableModel = new CustomDialectTableModel();
    private final JBTable customDialectTable = new JBTable(customDialectTableModel);

    private final JBLabel livePreviewLabel = new JBLabel();
    private final JBLabel previewModeLabel = new JBLabel();
    private final ComboBox<PreviewMode> previewModeCombo = new ComboBox<>(PreviewMode.values());
    private final JBTextArea previewArea = new JBTextArea();
    private final JBScrollPane previewScroll;
    private final AtomicLong previewGeneration = new AtomicLong();
    private final ExecutorService previewExecutor = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "MybatisX-SqlFormatter-Preview");
        thread.setDaemon(true);
        return thread;
    });
    private final Timer previewDebounceTimer;
    private volatile boolean disposed;
    private boolean updatingUi;

    public SqlFormatterSettingsPanel() {
        dialectCombo.setEditable(true);
        installEnumRenderers();

        JPanel topBanner = new JPanel(new BorderLayout(8, 4));
        topBanner.setBorder(JBUI.Borders.emptyBottom(6));
        JPanel bannerActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        resetPresetButton.addActionListener(e -> applyPresetBaseline((StylePreset) presetCombo.getSelectedItem()));
        copyYamlButton.addActionListener(e -> copyAsYaml());
        generateFileButton.addActionListener(e -> generateProjectSqlFormatFile());
        bannerActions.add(resetPresetButton);
        bannerActions.add(copyYamlButton);
        bannerActions.add(generateFileButton);
        JPanel togglesPanel = new JPanel(new GridLayout(2, 1, 0, 2));
        togglesPanel.add(enableSqlFormatCheckBox);
        togglesPanel.add(showFormatSqlActionCheckBox);

        topBanner.add(togglesPanel, BorderLayout.NORTH);
        topBanner.add(hintLabel, BorderLayout.CENTER);
        topBanner.add(bannerActions, BorderLayout.EAST);

        tabbedPane.addTab("", buildGeneralAndCasePanel());
        tabbedPane.addTab("", buildLayoutAndMybatisPanel());
        tabbedPane.addTab("", buildCustomDialectsPanel());

        previewArea.setEditable(false);
        previewArea.setFont(resolvePreviewFont());
        previewArea.setRows(11);
        previewDebounceTimer = new Timer(50, e -> dispatchPreviewUpdate());
        previewDebounceTimer.setRepeats(false);
        previewScroll = new JBScrollPane(previewArea);
        previewScroll.setPreferredSize(new Dimension(-1, 200));
        previewScroll.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                if (!updatingUi
                    && insertColumnsCombo.getSelectedItem() == SelectColumnsMode.AUTO
                    && insertWidthModeCombo.getSelectedItem() == InsertWidthMode.ADAPTIVE) {
                    updatePreview();
                }
            }
        });
        JPanel previewHeader = new JPanel(new BorderLayout(8, 0));
        previewHeader.add(livePreviewLabel, BorderLayout.WEST);
        JPanel previewModePanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        previewModePanel.add(previewModeLabel);
        previewModePanel.add(previewModeCombo);
        previewHeader.add(previewModePanel, BorderLayout.EAST);

        JPanel previewPanel = new JPanel(new BorderLayout(0, 4));
        previewPanel.add(previewHeader, BorderLayout.NORTH);
        previewPanel.add(previewScroll, BorderLayout.CENTER);
        previewPanel.setBorder(JBUI.Borders.emptyTop(6));

        rootPanel.add(topBanner, BorderLayout.NORTH);
        rootPanel.add(tabbedPane, BorderLayout.CENTER);
        rootPanel.add(previewPanel, BorderLayout.SOUTH);

        installListeners();
        applyTexts();
        refreshDialectCombo("ansi");
        updateInsertWidthControls();
        updateDynamicTagControls();
        updateAnnotationStyleControls();
        updatePreview();
    }

    private void installEnumRenderers() {
        presetCombo.setRenderer(SimpleListCellRenderer.create("", preset ->
            preset == null ? "" : MybatisXBundle.message("sqlFormatter.enum.preset." + preset.name())
        ));
        semicolonCombo.setRenderer(SimpleListCellRenderer.create("", mode ->
            mode == null ? "" : MybatisXBundle.message("sqlFormatter.enum.semicolon." + mode.name())
        ));
        SimpleListCellRenderer<CaseOption> caseRenderer = SimpleListCellRenderer.create("", opt ->
            opt == null ? "" : MybatisXBundle.message("sqlFormatter.enum.case." + opt.name())
        );
        keywordCaseCombo.setRenderer(caseRenderer);
        functionCaseCombo.setRenderer(caseRenderer);
        dataTypeCaseCombo.setRenderer(caseRenderer);
        identifierCaseCombo.setRenderer(caseRenderer);

        SimpleListCellRenderer<SelectColumnsMode> columnsRenderer = SimpleListCellRenderer.create("", mode ->
            mode == null ? "" : MybatisXBundle.message("sqlFormatter.enum.selectColumns." + mode.name())
        );
        selectColumnsCombo.setRenderer(columnsRenderer);
        insertColumnsCombo.setRenderer(columnsRenderer);
        insertWidthModeCombo.setRenderer(SimpleListCellRenderer.create("", mode ->
            mode == null ? "" : MybatisXBundle.message("sqlFormatter.enum.insertWidthMode." + mode.name())
        ));
        commaPositionCombo.setRenderer(SimpleListCellRenderer.create("", pos ->
            pos == null ? "" : MybatisXBundle.message("sqlFormatter.enum.commaPosition." + pos.name())
        ));
        logicalOperatorCombo.setRenderer(SimpleListCellRenderer.create("", pos ->
            pos == null ? "" : MybatisXBundle.message("sqlFormatter.enum.operatorPosition." + pos.name())
        ));
        keywordAlignmentCombo.setRenderer(SimpleListCellRenderer.create("", alignment ->
            alignment == null ? "" : MybatisXBundle.message("sqlFormatter.enum.keywordAlignment." + alignment.name())
        ));
        parenOpenAlignmentCombo.setRenderer(SimpleListCellRenderer.create("", alignment ->
            alignment == null ? "" : MybatisXBundle.message("sqlFormatter.enum.parenOpenAlignment." + alignment.name())
        ));
        parenCloseAlignmentCombo.setRenderer(SimpleListCellRenderer.create("", alignment ->
            alignment == null ? "" : MybatisXBundle.message("sqlFormatter.enum.parenCloseAlignment." + alignment.name())
        ));
        dynamicTagAlignmentCombo.setRenderer(SimpleListCellRenderer.create("", alignment ->
            alignment == null ? "" : MybatisXBundle.message("sqlFormatter.enum.dynamicTagAlignment." + alignment.name())
        ));
        previewModeCombo.setRenderer(SimpleListCellRenderer.create("", mode ->
            mode == null ? "" : MybatisXBundle.message("sqlFormatter.enum.previewMode." + mode.name())
        ));
        annotationSqlStyleCombo.setRenderer(SimpleListCellRenderer.create("", style ->
            style == null ? "" : MybatisXBundle.message("sqlFormatter.enum.annotationSqlStyle." + style.name())
        ));
        previewModeCombo.setSelectedItem(PreviewMode.SELECT);
    }

    /**
     * Applies localized text to every label, tab, checkbox, button, table header, and combo renderer.
     */
    public void applyTexts() {
        enableSqlFormatCheckBox.setText(MybatisXBundle.message("sqlFormatter.enable"));
        showFormatSqlActionCheckBox.setText(MybatisXBundle.message("sqlFormatter.showAction"));
        hintLabel.setText(MybatisXBundle.message("sqlFormatter.hint"));
        resetPresetButton.setText(MybatisXBundle.message("sqlFormatter.button.resetPreset"));
        copyYamlButton.setText(MybatisXBundle.message("sqlFormatter.button.copyYaml"));
        generateFileButton.setText(MybatisXBundle.message("sqlFormatter.button.generateFile"));
        generateFileButton.setToolTipText(MybatisXBundle.message("sqlFormatter.tooltip.generateFile"));

        tabbedPane.setTitleAt(0, MybatisXBundle.message("sqlFormatter.tab.general"));
        tabbedPane.setTitleAt(1, MybatisXBundle.message("sqlFormatter.tab.layout"));
        tabbedPane.setTitleAt(2, MybatisXBundle.message("sqlFormatter.tab.customDialects"));

        dialectLabel.setText(MybatisXBundle.message("sqlFormatter.label.dialect"));
        presetLabel.setText(MybatisXBundle.message("sqlFormatter.label.preset"));
        updateIndentSizeLabel();
        useTabsCheckBox.setText(MybatisXBundle.message("sqlFormatter.checkbox.useTabs"));
        maxLineLengthLabel.setText(MybatisXBundle.message("sqlFormatter.label.maxLineLength"));
        preserveBlankLinesCheckBox.setText(MybatisXBundle.message("sqlFormatter.checkbox.preserveBlankLines"));
        semicolonLabel.setText(MybatisXBundle.message("sqlFormatter.label.semicolon"));
        keywordCaseLabel.setText(MybatisXBundle.message("sqlFormatter.label.keywordCase"));
        functionCaseLabel.setText(MybatisXBundle.message("sqlFormatter.label.functionCase"));
        dataTypeCaseLabel.setText(MybatisXBundle.message("sqlFormatter.label.dataTypeCase"));
        identifierCaseLabel.setText(MybatisXBundle.message("sqlFormatter.label.identifierCase"));

        majorClausesCheckBox.setText(MybatisXBundle.message("sqlFormatter.checkbox.majorClauses"));
        selectColumnsLabel.setText(MybatisXBundle.message("sqlFormatter.label.selectColumns"));
        insertColumnsLabel.setText(MybatisXBundle.message("sqlFormatter.label.insertColumns"));
        insertWidthModeLabel.setText(MybatisXBundle.message("sqlFormatter.label.insertWidthMode"));
        insertMaxLineLengthLabel.setText(MybatisXBundle.message("sqlFormatter.label.insertMaxLineLength"));
        insertMaxLineLengthSpinner.setToolTipText(MybatisXBundle.message("sqlFormatter.tooltip.insertMaxLineLength"));
        commaPositionLabel.setText(MybatisXBundle.message("sqlFormatter.label.commaPosition"));
        joinBreakCheckBox.setText(MybatisXBundle.message("sqlFormatter.checkbox.joinBreak"));
        joinOnNewLineCheckBox.setText(MybatisXBundle.message("sqlFormatter.checkbox.joinOnNewLine"));
        logicalOperatorLabel.setText(MybatisXBundle.message("sqlFormatter.label.logicalOperator"));
        subqueryNewlineCheckBox.setText(MybatisXBundle.message("sqlFormatter.checkbox.subqueryNewline"));
        keywordAlignmentLabel.setText(MybatisXBundle.message("sqlFormatter.label.keywordAlignment"));
        alignAliasesCheckBox.setText(MybatisXBundle.message("sqlFormatter.checkbox.alignAliases"));
        alignOperatorsCheckBox.setText(MybatisXBundle.message("sqlFormatter.checkbox.alignOperators"));
        parenOpenAlignmentLabel.setText(MybatisXBundle.message("sqlFormatter.label.parenOpenAlignment"));
        parenCloseAlignmentLabel.setText(MybatisXBundle.message("sqlFormatter.label.parenCloseAlignment"));
        preservePlaceholdersCheckBox.setText(MybatisXBundle.message("sqlFormatter.checkbox.preservePlaceholders"));
        formatDynamicTagsCheckBox.setText(MybatisXBundle.message("sqlFormatter.checkbox.formatDynamicTags"));
        dynamicTagAlignmentLabel.setText(MybatisXBundle.message("sqlFormatter.label.dynamicTagAlignment"));
        formatAnnotationSqlCheckBox.setText(MybatisXBundle.message("sqlFormatter.checkbox.formatAnnotationSql"));
        annotationSqlStyleLabel.setText(MybatisXBundle.message("sqlFormatter.label.annotationSqlStyle"));
        configFileOrderLabel.setText(MybatisXBundle.message("sqlFormatter.label.configFileOrder"));
        configFileOrderField.setToolTipText(MybatisXBundle.message("sqlFormatter.tooltip.configFileOrder"));

        customDialectsDescLabel.setText(MybatisXBundle.message("sqlFormatter.customDialects.description"));
        customDialectTableModel.fireTableStructureChanged();
        livePreviewLabel.setText(MybatisXBundle.message("sqlFormatter.label.livePreview"));
        previewModeLabel.setText(MybatisXBundle.message("sqlFormatter.label.previewMode"));

        presetCombo.repaint();
        semicolonCombo.repaint();
        keywordCaseCombo.repaint();
        functionCaseCombo.repaint();
        dataTypeCaseCombo.repaint();
        identifierCaseCombo.repaint();
        selectColumnsCombo.repaint();
        insertColumnsCombo.repaint();
        insertWidthModeCombo.repaint();
        commaPositionCombo.repaint();
        logicalOperatorCombo.repaint();
        keywordAlignmentCombo.repaint();
        parenOpenAlignmentCombo.repaint();
        parenCloseAlignmentCombo.repaint();
        dynamicTagAlignmentCombo.repaint();
        annotationSqlStyleCombo.repaint();
        previewModeCombo.repaint();

        rootPanel.revalidate();
        rootPanel.repaint();
    }

    public boolean isSqlFormattingEnabled() {
        return enableSqlFormatCheckBox.isSelected();
    }

    public void setSqlFormattingEnabled(boolean enabled) {
        enableSqlFormatCheckBox.setSelected(enabled);
    }

    public boolean isShowFormatSqlAction() {
        return showFormatSqlActionCheckBox.isSelected();
    }

    public void setShowFormatSqlAction(boolean show) {
        showFormatSqlActionCheckBox.setSelected(show);
    }

    private JPanel buildGeneralAndCasePanel() {
        return FormBuilder.createFormBuilder()
            .addLabeledComponent(dialectLabel, dialectCombo)
            .addLabeledComponent(presetLabel, presetCombo)
            .addLabeledComponent(indentSizeLabel, indentSizeSpinner)
            .addComponent(useTabsCheckBox)
            .addLabeledComponent(maxLineLengthLabel, maxLineLengthSpinner)
            .addComponent(preserveBlankLinesCheckBox)
            .addLabeledComponent(semicolonLabel, semicolonCombo)
            .addSeparator()
            .addLabeledComponent(keywordCaseLabel, keywordCaseCombo)
            .addLabeledComponent(functionCaseLabel, functionCaseCombo)
            .addLabeledComponent(dataTypeCaseLabel, dataTypeCaseCombo)
            .addLabeledComponent(identifierCaseLabel, identifierCaseCombo)
            .addComponentFillVertically(new JPanel(), 0)
            .getPanel();
    }

    private JPanel buildLayoutAndMybatisPanel() {
        return FormBuilder.createFormBuilder()
            .addComponent(majorClausesCheckBox)
            .addLabeledComponent(selectColumnsLabel, selectColumnsCombo)
            .addLabeledComponent(insertColumnsLabel, insertColumnsCombo)
            .addLabeledComponent(insertWidthModeLabel, insertWidthModeCombo)
            .addLabeledComponent(insertMaxLineLengthLabel, insertMaxLineLengthSpinner)
            .addLabeledComponent(commaPositionLabel, commaPositionCombo)
            .addComponent(joinBreakCheckBox)
            .addComponent(joinOnNewLineCheckBox)
            .addLabeledComponent(logicalOperatorLabel, logicalOperatorCombo)
            .addComponent(subqueryNewlineCheckBox)
            .addSeparator()
            .addLabeledComponent(keywordAlignmentLabel, keywordAlignmentCombo)
            .addComponent(alignAliasesCheckBox)
            .addComponent(alignOperatorsCheckBox)
            .addLabeledComponent(parenOpenAlignmentLabel, parenOpenAlignmentCombo)
            .addLabeledComponent(parenCloseAlignmentLabel, parenCloseAlignmentCombo)
            .addSeparator()
            .addComponent(preservePlaceholdersCheckBox)
            .addComponent(formatDynamicTagsCheckBox)
            .addLabeledComponent(dynamicTagAlignmentLabel, dynamicTagAlignmentCombo)
            .addComponent(formatAnnotationSqlCheckBox)
            .addLabeledComponent(annotationSqlStyleLabel, annotationSqlStyleCombo)
            .addLabeledComponent(configFileOrderLabel, configFileOrderField)
            .addComponentFillVertically(new JPanel(), 0)
            .getPanel();
    }

    private JPanel buildCustomDialectsPanel() {
        customDialectTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        customDialectTable.setFillsViewportHeight(true);

        JPanel decoratorPanel = ToolbarDecorator.createDecorator(customDialectTable)
            .setAddAction(button -> addCustomDialect())
            .setEditAction(button -> editSelectedCustomDialect())
            .setRemoveAction(button -> removeSelectedCustomDialect())
            .createPanel();

        JPanel panel = new JPanel(new BorderLayout(0, 6));
        panel.setBorder(JBUI.Borders.emptyTop(6));
        panel.add(customDialectsDescLabel, BorderLayout.NORTH);
        panel.add(decoratorPanel, BorderLayout.CENTER);
        return panel;
    }

    private void installListeners() {
        ActionListener previewTrigger = e -> {
            if (!updatingUi) {
                updatePreview();
            }
        };

        dialectCombo.addActionListener(previewTrigger);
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
        useTabsCheckBox.addActionListener(e -> {
            updateIndentSizeLabel();
            if (!updatingUi) {
                updatePreview();
            }
        });
        maxLineLengthSpinner.addChangeListener(e -> {
            if (!updatingUi) {
                updatePreview();
            }
        });
        preserveBlankLinesCheckBox.addActionListener(previewTrigger);
        semicolonCombo.addActionListener(previewTrigger);

        keywordCaseCombo.addActionListener(previewTrigger);
        functionCaseCombo.addActionListener(previewTrigger);
        dataTypeCaseCombo.addActionListener(previewTrigger);
        identifierCaseCombo.addActionListener(previewTrigger);

        majorClausesCheckBox.addActionListener(previewTrigger);
        selectColumnsCombo.addActionListener(previewTrigger);
        insertColumnsCombo.addActionListener(e -> {
            updateInsertWidthControls();
            if (!updatingUi) {
                updatePreview();
            }
        });
        insertWidthModeCombo.addActionListener(e -> {
            updateInsertWidthControls();
            if (!updatingUi) {
                updatePreview();
            }
        });
        insertMaxLineLengthSpinner.addChangeListener(e -> {
            if (!updatingUi) {
                updatePreview();
            }
        });
        commaPositionCombo.addActionListener(previewTrigger);
        joinBreakCheckBox.addActionListener(previewTrigger);
        joinOnNewLineCheckBox.addActionListener(previewTrigger);
        logicalOperatorCombo.addActionListener(previewTrigger);
        subqueryNewlineCheckBox.addActionListener(previewTrigger);

        keywordAlignmentCombo.addActionListener(previewTrigger);
        alignAliasesCheckBox.addActionListener(previewTrigger);
        alignOperatorsCheckBox.addActionListener(previewTrigger);
        parenOpenAlignmentCombo.addActionListener(previewTrigger);
        parenCloseAlignmentCombo.addActionListener(previewTrigger);

        preservePlaceholdersCheckBox.addActionListener(previewTrigger);
        formatDynamicTagsCheckBox.addActionListener(e -> {
            updateDynamicTagControls();
            if (!updatingUi) {
                updatePreview();
            }
        });
        dynamicTagAlignmentCombo.addActionListener(previewTrigger);
        formatAnnotationSqlCheckBox.addActionListener(e -> {
            updateAnnotationStyleControls();
            if (!updatingUi) {
                updatePreview();
            }
        });
        annotationSqlStyleCombo.addActionListener(previewTrigger);
        previewModeCombo.addActionListener(previewTrigger);
    }

    private void applyPresetBaseline(StylePreset preset) {
        StylePreset target = preset == null ? StylePreset.STANDARD : preset;
        ResolvedFormatConfig baseline = SqlFormatterConfig.presetDefaults(target);
        updatingUi = true;
        try {
            presetCombo.setSelectedItem(target);
            indentSizeSpinner.setNumber(baseline.getIndentSize());
            useTabsCheckBox.setSelected(baseline.isUseTabs());
            maxLineLengthSpinner.setNumber(baseline.getMaxLineLength());
            semicolonCombo.setSelectedItem(baseline.getSemicolon());

            keywordCaseCombo.setSelectedItem(baseline.getKeywordCase());
            functionCaseCombo.setSelectedItem(baseline.getFunctionCase());
            dataTypeCaseCombo.setSelectedItem(baseline.getDataTypeCase());
            identifierCaseCombo.setSelectedItem(baseline.getIdentifierCase());

            majorClausesCheckBox.setSelected(baseline.isMajorClauses());
            selectColumnsCombo.setSelectedItem(baseline.getSelectColumns());
            insertColumnsCombo.setSelectedItem(baseline.getInsertColumns());
            insertWidthModeCombo.setSelectedItem(baseline.getInsertWidthMode());
            insertMaxLineLengthSpinner.setNumber(baseline.getInsertMaxLineLength());
            commaPositionCombo.setSelectedItem(baseline.getCommaPosition());
            joinBreakCheckBox.setSelected(baseline.isJoinBreak());
            joinOnNewLineCheckBox.setSelected(baseline.isJoinOnNewLine());
            logicalOperatorCombo.setSelectedItem(baseline.getLogicalOperator());
            subqueryNewlineCheckBox.setSelected(baseline.isSubqueryNewline());

            keywordAlignmentCombo.setSelectedItem(baseline.getKeywordAlignment());
            alignAliasesCheckBox.setSelected(baseline.isAlignAliases());
            alignOperatorsCheckBox.setSelected(baseline.isAlignOperators());
            parenOpenAlignmentCombo.setSelectedItem(baseline.getParenOpenAlignment());
            parenCloseAlignmentCombo.setSelectedItem(baseline.getParenCloseAlignment());
        } finally {
            updatingUi = false;
        }
        updateIndentSizeLabel();
        updateInsertWidthControls();
        updateDynamicTagControls();
        updateAnnotationStyleControls();
        updatePreview();
    }

    private void updateIndentSizeLabel() {
        indentSizeLabel.setText(MybatisXBundle.message(
            useTabsCheckBox.isSelected() ? "sqlFormatter.label.tabWidth" : "sqlFormatter.label.indentSize"
        ));
    }

    private void updateInsertWidthControls() {
        boolean auto = insertColumnsCombo.getSelectedItem() == SelectColumnsMode.AUTO;
        insertWidthModeCombo.setEnabled(auto);
        boolean fixed = auto && insertWidthModeCombo.getSelectedItem() == InsertWidthMode.FIXED;
        insertMaxLineLengthSpinner.setEnabled(fixed);
    }

    private void updateDynamicTagControls() {
        dynamicTagAlignmentCombo.setEnabled(formatDynamicTagsCheckBox.isSelected());
    }

    private void updateAnnotationStyleControls() {
        annotationSqlStyleCombo.setEnabled(formatAnnotationSqlCheckBox.isSelected());
    }

    private void addCustomDialect() {
        CustomDialectEditorDialog dialog = new CustomDialectEditorDialog(rootPanel, null, null, collectKnownDialectIds(null));
        if (dialog.showAndGet()) {
            String name = dialog.getDialectName();
            customDialects.put(name, dialog.toCustomDialectConfig());
            customDialectTableModel.fireTableDataChanged();
            refreshDialectCombo(getSelectedDialect());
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

    private void dispatchPreviewUpdate() {
        if (disposed) {
            return;
        }
        final SqlFormatterConfig cfg;
        final Integer previewAdaptiveWidth;
        final PreviewMode selectedPreviewMode = (PreviewMode) previewModeCombo.getSelectedItem();
        final String previewSample = getPreviewSample(selectedPreviewMode);
        try {
            cfg = toSqlFormatterConfig();
            previewAdaptiveWidth = computePreviewAdaptiveColumns();
        } catch (RuntimeException ex) {
            previewArea.setText(MybatisXBundle.message("sqlFormatter.preview.invalidConfig", ex.getMessage()));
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
                        PREVIEW_ANNOTATION_SELECT_SQL, facade, previewAdaptiveWidth);
                } else {
                    var formatResult = facade.formatMapperXml(previewSample, null, previewAdaptiveWidth);
                    resultText = formatResult.getFormattedText();
                    if (!formatResult.getWarnings().isEmpty()) {
                        resultText = "<!-- WARNING: " + String.join(" | ", formatResult.getWarnings()) + " -->\n" + resultText;
                    }
                }
            } catch (RuntimeException ex) {
                resultText = MybatisXBundle.message("sqlFormatter.preview.invalidConfig", ex.getMessage());
            }
            if (disposed || generation != previewGeneration.get()) {
                return;
            }
            final String textToApply = resultText;
            SwingUtilities.invokeLater(() -> {
                if (!disposed && generation == previewGeneration.get()) {
                    previewArea.setText(textToApply);
                    previewArea.setCaretPosition(0);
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
            useTabsCheckBox.setSelected(resolved.isUseTabs());
            maxLineLengthSpinner.setNumber(resolved.getMaxLineLength());
            preserveBlankLinesCheckBox.setSelected(resolved.isPreserveBlankLines());
            semicolonCombo.setSelectedItem(resolved.getSemicolon());

            keywordCaseCombo.setSelectedItem(resolved.getKeywordCase());
            functionCaseCombo.setSelectedItem(resolved.getFunctionCase());
            dataTypeCaseCombo.setSelectedItem(resolved.getDataTypeCase());
            identifierCaseCombo.setSelectedItem(resolved.getIdentifierCase());

            majorClausesCheckBox.setSelected(resolved.isMajorClauses());
            selectColumnsCombo.setSelectedItem(resolved.getSelectColumns());
            insertColumnsCombo.setSelectedItem(resolved.getInsertColumns());
            insertWidthModeCombo.setSelectedItem(resolved.getInsertWidthMode());
            insertMaxLineLengthSpinner.setNumber(resolved.getInsertMaxLineLength());
            commaPositionCombo.setSelectedItem(resolved.getCommaPosition());
            joinBreakCheckBox.setSelected(resolved.isJoinBreak());
            joinOnNewLineCheckBox.setSelected(resolved.isJoinOnNewLine());
            logicalOperatorCombo.setSelectedItem(resolved.getLogicalOperator());
            subqueryNewlineCheckBox.setSelected(resolved.isSubqueryNewline());

            keywordAlignmentCombo.setSelectedItem(resolved.getKeywordAlignment());
            alignAliasesCheckBox.setSelected(resolved.isAlignAliases());
            alignOperatorsCheckBox.setSelected(resolved.isAlignOperators());
            parenOpenAlignmentCombo.setSelectedItem(resolved.getParenOpenAlignment());
            parenCloseAlignmentCombo.setSelectedItem(resolved.getParenCloseAlignment());

            preservePlaceholdersCheckBox.setSelected(resolved.isPreservePlaceholders());
            formatDynamicTagsCheckBox.setSelected(resolved.isFormatDynamicTags());
            dynamicTagAlignmentCombo.setSelectedItem(resolved.getDynamicTagAlignment());
            formatAnnotationSqlCheckBox.setSelected(resolved.isFormatAnnotationSql());
            annotationSqlStyleCombo.setSelectedItem(resolved.getAnnotationSqlStyle());
            configFileOrderField.setText(ConfigLoader.formatConfigFileDiscoveryOrder(
                ConfigLoader.parseConfigFileDiscoveryOrder(effective.getConfigFileOrder())
            ));
        } finally {
            updatingUi = false;
        }
        updateIndentSizeLabel();
        updateInsertWidthControls();
        updateDynamicTagControls();
        updateAnnotationStyleControls();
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
        style.setUseTabs(useTabsCheckBox.isSelected());
        style.setMaxLineLength(maxLineLengthSpinner.getNumber());
        style.setPreserveBlankLines(preserveBlankLinesCheckBox.isSelected());
        style.setSemicolon((SemicolonMode) semicolonCombo.getSelectedItem());

        SqlFormatterConfig.CaseConfig caseCfg = style.getCaseConfig();
        caseCfg.setKeywords((CaseOption) keywordCaseCombo.getSelectedItem());
        caseCfg.setFunctions((CaseOption) functionCaseCombo.getSelectedItem());
        caseCfg.setDataTypes((CaseOption) dataTypeCaseCombo.getSelectedItem());
        caseCfg.setIdentifiers((CaseOption) identifierCaseCombo.getSelectedItem());

        SqlFormatterConfig.NewlinesConfig nl = style.getNewlines();
        nl.setMajorClauses(majorClausesCheckBox.isSelected());
        nl.setSelectColumns((SelectColumnsMode) selectColumnsCombo.getSelectedItem());
        nl.setInsertColumns((SelectColumnsMode) insertColumnsCombo.getSelectedItem());
        nl.setInsertWidthMode((InsertWidthMode) insertWidthModeCombo.getSelectedItem());
        nl.setInsertMaxLineLength(insertMaxLineLengthSpinner.getNumber());
        nl.setCommaPosition((CommaPosition) commaPositionCombo.getSelectedItem());
        nl.setJoinBreak(joinBreakCheckBox.isSelected());
        nl.setJoinOnNewLine(joinOnNewLineCheckBox.isSelected());
        nl.setLogicalOperator((OperatorPosition) logicalOperatorCombo.getSelectedItem());
        nl.setSubqueryNewline(subqueryNewlineCheckBox.isSelected());

        SqlFormatterConfig.AlignmentConfig align = style.getAlignment();
        align.setKeywords((KeywordAlignment) keywordAlignmentCombo.getSelectedItem());
        align.setAliases(alignAliasesCheckBox.isSelected());
        align.setOperators(alignOperatorsCheckBox.isSelected());
        align.setParenOpen((ParenOpenAlignment) parenOpenAlignmentCombo.getSelectedItem());
        align.setParenClose((ParenCloseAlignment) parenCloseAlignmentCombo.getSelectedItem());

        SqlFormatterConfig.MybatisConfig mybatis = cfg.getMybatis();
        mybatis.setPreservePlaceholders(preservePlaceholdersCheckBox.isSelected());
        mybatis.setFormatDynamicTags(formatDynamicTagsCheckBox.isSelected());
        mybatis.setDynamicTagAlignment((DynamicTagAlignment) dynamicTagAlignmentCombo.getSelectedItem());
        mybatis.setFormatAnnotationSql(formatAnnotationSqlCheckBox.isSelected());
        mybatis.setAnnotationSqlStyle((AnnotationSqlStyle) annotationSqlStyleCombo.getSelectedItem());

        return cfg;
    }

    public SqlFormatterSettingsState toSettingsState() {
        SqlFormatterSettingsState state = new SqlFormatterSettingsState();
        state.applyFrom(toSqlFormatterConfig());
        state.setConfigFileOrder(ConfigLoader.formatConfigFileDiscoveryOrder(
            ConfigLoader.parseConfigFileDiscoveryOrder(configFileOrderField.getText())
        ));
        return state;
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
