package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.format.SqlFormatterFacade;
import com.baomidou.plugin.idea.mybatisx.format.config.CaseOption;
import com.baomidou.plugin.idea.mybatisx.format.config.CommaPosition;
import com.baomidou.plugin.idea.mybatisx.format.config.CustomDialectConfig;
import com.baomidou.plugin.idea.mybatisx.format.config.KeywordAlignment;
import com.baomidou.plugin.idea.mybatisx.format.config.OperatorPosition;
import com.baomidou.plugin.idea.mybatisx.format.config.SelectColumnsMode;
import com.baomidou.plugin.idea.mybatisx.format.config.SemicolonMode;
import com.baomidou.plugin.idea.mybatisx.format.config.SqlFormatterConfig;
import com.baomidou.plugin.idea.mybatisx.format.config.SqlFormatterConfig.ResolvedFormatConfig;
import com.baomidou.plugin.idea.mybatisx.format.config.StylePreset;
import com.baomidou.plugin.idea.mybatisx.format.dialect.BuiltInDialects;
import com.intellij.openapi.ide.CopyPasteManager;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.ui.JBIntSpinner;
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
import javax.swing.ListSelectionModel;
import javax.swing.table.AbstractTableModel;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionListener;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Swing settings panel for configuring global SQL & MyBatis formatter options.
 */
public class SqlFormatterSettingsPanel {
    private static final String PREVIEW_SAMPLE = """
        <mapper namespace="com.example.UserMapper">
            <select id="findUsers" resultType="com.example.User">
                select u.id, coalesce(u.nick_name, u.user_name) as display_name, u.age from t_user u left join t_dept d on u.dept_id = d.id where u.status = 1 and u.age >= 18 <if test="keyword != null">and u.user_name like concat('%', #{keyword}, '%')</if> order by u.id desc;
            </select>
        </mapper>""";

    private static final String CARD_ENABLED = "enabled";
    private static final String CARD_DISABLED = "disabled";

    private final CardLayout cardLayout = new CardLayout();
    private final JPanel rootPanel = new JPanel(cardLayout);
    private final JPanel contentPanel = new JPanel(new BorderLayout(0, 6));

    private final JBCheckBox enableSqlFormatCheckBox = new JBCheckBox("Enable SQL Formatting on Reformat Code (Ctrl+Alt+L)", true);
    private final ComboBox<String> dialectCombo = new ComboBox<>();
    private final ComboBox<StylePreset> presetCombo = new ComboBox<>(StylePreset.values());
    private final JBIntSpinner indentSizeSpinner = new JBIntSpinner(4, 1, 16);
    private final JBCheckBox useTabsCheckBox = new JBCheckBox("Use tabs instead of spaces");
    private final JBIntSpinner maxLineLengthSpinner = new JBIntSpinner(100, 20, 500);
    private final ComboBox<SemicolonMode> semicolonCombo = new ComboBox<>(SemicolonMode.values());

    private final ComboBox<CaseOption> keywordCaseCombo = new ComboBox<>(CaseOption.values());
    private final ComboBox<CaseOption> functionCaseCombo = new ComboBox<>(CaseOption.values());
    private final ComboBox<CaseOption> dataTypeCaseCombo = new ComboBox<>(CaseOption.values());
    private final ComboBox<CaseOption> identifierCaseCombo = new ComboBox<>(CaseOption.values());

    private final JBCheckBox majorClausesCheckBox = new JBCheckBox("Break before major clauses (SELECT/FROM/WHERE/...)");
    private final ComboBox<SelectColumnsMode> selectColumnsCombo = new ComboBox<>(SelectColumnsMode.values());
    private final ComboBox<CommaPosition> commaPositionCombo = new ComboBox<>(CommaPosition.values());
    private final JBCheckBox joinBreakCheckBox = new JBCheckBox("Break before JOIN clauses");
    private final JBCheckBox joinOnNewLineCheckBox = new JBCheckBox("Break before JOIN ON condition");
    private final ComboBox<OperatorPosition> logicalOperatorCombo = new ComboBox<>(OperatorPosition.values());
    private final JBCheckBox subqueryNewlineCheckBox = new JBCheckBox("Format subqueries across multiple lines");

    private final ComboBox<KeywordAlignment> keywordAlignmentCombo = new ComboBox<>(KeywordAlignment.values());
    private final JBCheckBox alignAliasesCheckBox = new JBCheckBox("Align AS column aliases");
    private final JBCheckBox alignOperatorsCheckBox = new JBCheckBox("Align comparison operators (=, <>, ...)");

    private final JBCheckBox preservePlaceholdersCheckBox = new JBCheckBox("Preserve #{...} / ${...} placeholders verbatim");
    private final JBCheckBox formatDynamicTagsCheckBox = new JBCheckBox("Format SQL inside MyBatis dynamic tags (<if>, <where>, ...)");

    private final Map<String, CustomDialectConfig> customDialects = new LinkedHashMap<>();
    private final CustomDialectTableModel customDialectTableModel = new CustomDialectTableModel();
    private final JBTable customDialectTable = new JBTable(customDialectTableModel);

    private final JBTextArea previewArea = new JBTextArea();
    private boolean updatingUi;

    public SqlFormatterSettingsPanel() {
        dialectCombo.setEditable(true);

        JPanel topBanner = new JPanel(new BorderLayout(8, 4));
        topBanner.setBorder(JBUI.Borders.emptyBottom(6));
        JBLabel hintLabel = new JBLabel(
            "Global defaults ($APP_CONFIG$/mybatisx.xml). Project .sqlformat (YAML/JSON) merges with higher priority."
        );
        JPanel bannerActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        JButton resetPresetButton = new JButton("Reset Style to Preset");
        resetPresetButton.addActionListener(e -> applyPresetBaseline((StylePreset) presetCombo.getSelectedItem()));
        JButton copyYamlButton = new JButton("Copy as .sqlformat");
        copyYamlButton.addActionListener(e -> copyAsYaml());
        bannerActions.add(resetPresetButton);
        bannerActions.add(copyYamlButton);
        topBanner.add(enableSqlFormatCheckBox, BorderLayout.NORTH);
        topBanner.add(hintLabel, BorderLayout.CENTER);
        topBanner.add(bannerActions, BorderLayout.EAST);

        JBTabbedPane tabbedPane = new JBTabbedPane();
        tabbedPane.addTab("General & Case", buildGeneralAndCasePanel());
        tabbedPane.addTab("Layout & MyBatis", buildLayoutAndMybatisPanel());
        tabbedPane.addTab("Custom Dialects", buildCustomDialectsPanel());

        previewArea.setEditable(false);
        previewArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        previewArea.setRows(9);
        JBScrollPane previewScroll = new JBScrollPane(previewArea);
        previewScroll.setPreferredSize(new Dimension(-1, 175));
        JPanel previewPanel = FormBuilder.createFormBuilder()
            .addLabeledComponent("Live Preview:", previewScroll, true)
            .getPanel();
        previewPanel.setBorder(JBUI.Borders.emptyTop(6));

        contentPanel.add(topBanner, BorderLayout.NORTH);
        contentPanel.add(tabbedPane, BorderLayout.CENTER);
        contentPanel.add(previewPanel, BorderLayout.SOUTH);

        JPanel disabledPanel = new JPanel(new BorderLayout());
        disabledPanel.setBorder(JBUI.Borders.empty(16));
        disabledPanel.add(
            new JBLabel("SQL Formatter options are hidden by default. Enable \"Show SQL Formatter options (Debug)\" in MybatisX settings to view or customize them."),
            BorderLayout.NORTH
        );
        rootPanel.add(contentPanel, CARD_ENABLED);
        rootPanel.add(disabledPanel, CARD_DISABLED);
        cardLayout.show(rootPanel, CARD_DISABLED);

        installListeners();
        refreshDialectCombo("ansi");
        updatePreview();
    }

    public void setOptionsVisible(boolean visible) {
        cardLayout.show(rootPanel, visible ? CARD_ENABLED : CARD_DISABLED);
    }

    public boolean isSqlFormattingEnabled() {
        return enableSqlFormatCheckBox.isSelected();
    }

    public void setSqlFormattingEnabled(boolean enabled) {
        enableSqlFormatCheckBox.setSelected(enabled);
    }

    private JPanel buildGeneralAndCasePanel() {
        return FormBuilder.createFormBuilder()
            .addLabeledComponent("Dialect:", dialectCombo)
            .addLabeledComponent("Style preset:", presetCombo)
            .addLabeledComponent("Indent size (1-16):", indentSizeSpinner)
            .addComponent(useTabsCheckBox)
            .addLabeledComponent("Max line length (>= 20):", maxLineLengthSpinner)
            .addLabeledComponent("Trailing semicolon:", semicolonCombo)
            .addSeparator()
            .addLabeledComponent("Keywords case:", keywordCaseCombo)
            .addLabeledComponent("Functions case:", functionCaseCombo)
            .addLabeledComponent("Data types case:", dataTypeCaseCombo)
            .addLabeledComponent("Identifiers case:", identifierCaseCombo)
            .addComponentFillVertically(new JPanel(), 0)
            .getPanel();
    }

    private JPanel buildLayoutAndMybatisPanel() {
        return FormBuilder.createFormBuilder()
            .addComponent(majorClausesCheckBox)
            .addLabeledComponent("SELECT columns:", selectColumnsCombo)
            .addLabeledComponent("Comma position:", commaPositionCombo)
            .addComponent(joinBreakCheckBox)
            .addComponent(joinOnNewLineCheckBox)
            .addLabeledComponent("Logical operator (AND/OR):", logicalOperatorCombo)
            .addComponent(subqueryNewlineCheckBox)
            .addSeparator()
            .addLabeledComponent("Keyword river alignment:", keywordAlignmentCombo)
            .addComponent(alignAliasesCheckBox)
            .addComponent(alignOperatorsCheckBox)
            .addSeparator()
            .addComponent(preservePlaceholdersCheckBox)
            .addComponent(formatDynamicTagsCheckBox)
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
        panel.add(new JBLabel("Define custom SQL dialects extending built-in or other custom dialects:"), BorderLayout.NORTH);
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
        useTabsCheckBox.addActionListener(previewTrigger);
        maxLineLengthSpinner.addChangeListener(e -> {
            if (!updatingUi) {
                updatePreview();
            }
        });
        semicolonCombo.addActionListener(previewTrigger);

        keywordCaseCombo.addActionListener(previewTrigger);
        functionCaseCombo.addActionListener(previewTrigger);
        dataTypeCaseCombo.addActionListener(previewTrigger);
        identifierCaseCombo.addActionListener(previewTrigger);

        majorClausesCheckBox.addActionListener(previewTrigger);
        selectColumnsCombo.addActionListener(previewTrigger);
        commaPositionCombo.addActionListener(previewTrigger);
        joinBreakCheckBox.addActionListener(previewTrigger);
        joinOnNewLineCheckBox.addActionListener(previewTrigger);
        logicalOperatorCombo.addActionListener(previewTrigger);
        subqueryNewlineCheckBox.addActionListener(previewTrigger);

        keywordAlignmentCombo.addActionListener(previewTrigger);
        alignAliasesCheckBox.addActionListener(previewTrigger);
        alignOperatorsCheckBox.addActionListener(previewTrigger);

        preservePlaceholdersCheckBox.addActionListener(previewTrigger);
        formatDynamicTagsCheckBox.addActionListener(previewTrigger);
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
            commaPositionCombo.setSelectedItem(baseline.getCommaPosition());
            joinBreakCheckBox.setSelected(baseline.isJoinBreak());
            joinOnNewLineCheckBox.setSelected(baseline.isJoinOnNewLine());
            logicalOperatorCombo.setSelectedItem(baseline.getLogicalOperator());
            subqueryNewlineCheckBox.setSelected(baseline.isSubqueryNewline());

            keywordAlignmentCombo.setSelectedItem(baseline.getKeywordAlignment());
            alignAliasesCheckBox.setSelected(baseline.isAlignAliases());
            alignOperatorsCheckBox.setSelected(baseline.isAlignOperators());
        } finally {
            updatingUi = false;
        }
        updatePreview();
    }

    private void addCustomDialect() {
        CustomDialectEditorDialog dialog = new CustomDialectEditorDialog(rootPanel, null, null);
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
        CustomDialectEditorDialog dialog = new CustomDialectEditorDialog(rootPanel, oldName, existing);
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

    private void updatePreview() {
        try {
            SqlFormatterConfig cfg = toSqlFormatterConfig();
            SqlFormatterFacade facade = new SqlFormatterFacade(cfg);
            String formatted = facade.formatMapperXml(PREVIEW_SAMPLE).getFormattedText();
            previewArea.setText(formatted);
            previewArea.setCaretPosition(0);
        } catch (RuntimeException ex) {
            previewArea.setText("Invalid configuration: " + ex.getMessage());
        }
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
            semicolonCombo.setSelectedItem(resolved.getSemicolon());

            keywordCaseCombo.setSelectedItem(resolved.getKeywordCase());
            functionCaseCombo.setSelectedItem(resolved.getFunctionCase());
            dataTypeCaseCombo.setSelectedItem(resolved.getDataTypeCase());
            identifierCaseCombo.setSelectedItem(resolved.getIdentifierCase());

            majorClausesCheckBox.setSelected(resolved.isMajorClauses());
            selectColumnsCombo.setSelectedItem(resolved.getSelectColumns());
            commaPositionCombo.setSelectedItem(resolved.getCommaPosition());
            joinBreakCheckBox.setSelected(resolved.isJoinBreak());
            joinOnNewLineCheckBox.setSelected(resolved.isJoinOnNewLine());
            logicalOperatorCombo.setSelectedItem(resolved.getLogicalOperator());
            subqueryNewlineCheckBox.setSelected(resolved.isSubqueryNewline());

            keywordAlignmentCombo.setSelectedItem(resolved.getKeywordAlignment());
            alignAliasesCheckBox.setSelected(resolved.isAlignAliases());
            alignOperatorsCheckBox.setSelected(resolved.isAlignOperators());

            preservePlaceholdersCheckBox.setSelected(resolved.isPreservePlaceholders());
            formatDynamicTagsCheckBox.setSelected(resolved.isFormatDynamicTags());
        } finally {
            updatingUi = false;
        }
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
        style.setSemicolon((SemicolonMode) semicolonCombo.getSelectedItem());

        SqlFormatterConfig.CaseConfig caseCfg = style.getCaseConfig();
        caseCfg.setKeywords((CaseOption) keywordCaseCombo.getSelectedItem());
        caseCfg.setFunctions((CaseOption) functionCaseCombo.getSelectedItem());
        caseCfg.setDataTypes((CaseOption) dataTypeCaseCombo.getSelectedItem());
        caseCfg.setIdentifiers((CaseOption) identifierCaseCombo.getSelectedItem());

        SqlFormatterConfig.NewlinesConfig nl = style.getNewlines();
        nl.setMajorClauses(majorClausesCheckBox.isSelected());
        nl.setSelectColumns((SelectColumnsMode) selectColumnsCombo.getSelectedItem());
        nl.setCommaPosition((CommaPosition) commaPositionCombo.getSelectedItem());
        nl.setJoinBreak(joinBreakCheckBox.isSelected());
        nl.setJoinOnNewLine(joinOnNewLineCheckBox.isSelected());
        nl.setLogicalOperator((OperatorPosition) logicalOperatorCombo.getSelectedItem());
        nl.setSubqueryNewline(subqueryNewlineCheckBox.isSelected());

        SqlFormatterConfig.AlignmentConfig align = style.getAlignment();
        align.setKeywords((KeywordAlignment) keywordAlignmentCombo.getSelectedItem());
        align.setAliases(alignAliasesCheckBox.isSelected());
        align.setOperators(alignOperatorsCheckBox.isSelected());

        SqlFormatterConfig.MybatisConfig mybatis = cfg.getMybatis();
        mybatis.setPreservePlaceholders(preservePlaceholdersCheckBox.isSelected());
        mybatis.setFormatDynamicTags(formatDynamicTagsCheckBox.isSelected());

        return cfg;
    }

    public SqlFormatterSettingsState toSettingsState() {
        SqlFormatterSettingsState state = new SqlFormatterSettingsState();
        state.applyFrom(toSqlFormatterConfig());
        return state;
    }

    private final class CustomDialectTableModel extends AbstractTableModel {
        private final String[] columns = {"Name", "Extends", "Id Quote", "Str Quote", "Extra Keywords", "Extra Functions"};

        @Override
        public int getRowCount() {
            return customDialects.size();
        }

        @Override
        public int getColumnCount() {
            return columns.length;
        }

        @Override
        public String getColumnName(int column) {
            return columns[column];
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

        CustomDialectEditorDialog(JComponent parent, @Nullable String name, @Nullable CustomDialectConfig existing) {
            super(parent, true);
            setTitle(name == null ? "Add Custom Dialect" : "Edit Custom Dialect");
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
                .addLabeledComponent("Dialect name:", nameField)
                .addLabeledComponent("Extends dialect:", extendsField)
                .addLabeledComponent("Identifier quote (e.g. `, \", []):", idQuoteField)
                .addLabeledComponent("String quote (e.g. '):", strQuoteField)
                .addLabeledComponent("Extra keywords (comma-separated):", extraKeywordsField)
                .addLabeledComponent("Extra functions (comma-separated):", extraFunctionsField)
                .getPanel();
            panel.setPreferredSize(new Dimension(440, 210));
            return panel;
        }

        @Override
        protected @Nullable ValidationInfo doValidate() {
            if (nameField.getText() == null || nameField.getText().isBlank()) {
                return new ValidationInfo("Dialect name must not be empty", nameField);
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
