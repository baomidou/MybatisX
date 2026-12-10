package com.baomidou.plugin.idea.mybatisx.generate.typemapping;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.ui.HelpTutorialButton;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.ui.JBColor;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.Nullable;

import javax.swing.BorderFactory;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.event.ActionListener;
import java.awt.event.ItemListener;
import java.util.List;
import java.util.Map;

/**
 * 映射规则新增/编辑弹窗：用表单和下拉框替代手写 DSL。
 */
final class RuleEditDialog extends DialogWrapper {

    static final String[] JAVA_TYPE_SUGGESTIONS = {
        "String", "Integer", "Long", "BigDecimal", "BigInteger", "Boolean",
        "LocalDateTime", "LocalDate", "LocalTime", "Date", "Timestamp", "Time",
        "Double", "Float", "Short", "Byte", "byte[]",
        "int", "long", "boolean", "double", "float"
    };

    static final String[] JDBC_TYPE_SUGGESTIONS = {
        "VARCHAR", "CHAR", "LONGVARCHAR", "INTEGER", "BIGINT", "SMALLINT", "TINYINT",
        "DECIMAL", "NUMERIC", "DOUBLE", "FLOAT", "REAL", "BIT", "BOOLEAN",
        "DATE", "TIME", "TIMESTAMP", "BINARY", "VARBINARY", "LONGVARBINARY",
        "BLOB", "CLOB", "NCHAR", "NVARCHAR", "LONGNVARCHAR", "NCLOB", "OTHER"
    };

    private final JTextField dbTypeField = new JTextField(22);
    private final ComboBox<String> javaTypeCombo = createEditableCombo(JAVA_TYPE_SUGGESTIONS, false);
    private final ComboBox<String> legacyJavaTypeCombo = createEditableCombo(JAVA_TYPE_SUGGESTIONS, true);
    private final ComboBox<String> jdbcTypeCombo = createEditableCombo(JDBC_TYPE_SUGGESTIONS, true);

    private final JCheckBox enabledCheck = new JCheckBox();
    private final JCheckBox unsignedCheck = new JCheckBox();
    private final JBTextField lengthMinField = createRangeBoundField(true);
    private final JBTextField lengthMaxField = createRangeBoundField(false);
    private final JBTextField scaleMinField = createRangeBoundField(true);
    private final JBTextField scaleMaxField = createRangeBoundField(false);
    private final JBTextField precisionMinField = createRangeBoundField(true);
    private final JBTextField precisionMaxField = createRangeBoundField(false);
    private final @Nullable RulePredicateFlowPanel flowPanel;

    RuleEditDialog(JComponent parent,
                   boolean isNew,
                   @Nullable RuleValues initial,
                   @Nullable FlowContext flowContext) {
        this(parent, isNew ? "typeMapping.ruleDialog.addTitle" : "typeMapping.ruleDialog.editTitle", initial, flowContext);
    }

    RuleEditDialog(JComponent parent,
                   String titleKey,
                   @Nullable RuleValues initial,
                   @Nullable FlowContext flowContext) {
        super(parent, true);
        setTitle(MybatisXBundle.message(titleKey));

        if (initial != null) {
            dbTypeField.setText(nullToEmpty(initial.type));
            setComboText(javaTypeCombo, nullToEmpty(initial.java));
            setComboText(legacyJavaTypeCombo, nullToEmpty(initial.javaLegacy));
            setComboText(jdbcTypeCombo, nullToEmpty(initial.jdbcType));
            enabledCheck.setSelected(initial.enabled);
            unsignedCheck.setSelected(Boolean.TRUE.equals(initial.unsigned));
            lengthMinField.setText(intToText(initial.lengthMin));
            lengthMaxField.setText(intToText(initial.lengthMax));
            scaleMinField.setText(intToText(initial.scaleMin));
            scaleMaxField.setText(intToText(initial.scaleMax));
            precisionMinField.setText(intToText(initial.precisionMin));
            precisionMaxField.setText(intToText(initial.precisionMax));
        } else {
            enabledCheck.setSelected(true);
        }

        if (flowContext != null) {
            this.flowPanel = new RulePredicateFlowPanel(flowContext.rewrites(), flowContext.aliases(), flowContext.nodes());
            this.flowPanel.updateCurrentRule(getValuesSafe());
            installLiveFlowSync();
        } else {
            this.flowPanel = null;
        }
        init();
    }

    @Override
    protected @Nullable JComponent createCenterPanel() {
        JPanel root = new JPanel(new BorderLayout(0, 10));
        root.setBorder(JBUI.Borders.empty(4));

        JPanel mainForm = new JPanel(new GridBagLayout());
        GridBagConstraints gbc = createGbc();
        addRow(mainForm, gbc, 0, MybatisXBundle.message("typeMapping.ruleDialog.dbType"), dbTypeField);
        addRow(mainForm, gbc, 1, MybatisXBundle.message("typeMapping.ruleDialog.javaType"), javaTypeCombo);
        addRow(mainForm, gbc, 2, MybatisXBundle.message("typeMapping.ruleDialog.jdbcType"), jdbcTypeCombo);
        addRowWithHelp(mainForm, gbc, 3, MybatisXBundle.message("typeMapping.ruleDialog.legacyJavaType"),
            legacyJavaTypeCombo,
            new HelpTutorialButton("tutorial.typeMapping.legacyJava.title", "tutorial.typeMapping.legacyJava.body"));

        enabledCheck.setText(MybatisXBundle.message("typeMapping.ruleDialog.enabled"));
        gbc.gridx = 0;
        gbc.gridy = 4;
        gbc.gridwidth = 2;
        gbc.weightx = 1;
        mainForm.add(enabledCheck, gbc);
        gbc.gridwidth = 1;

        JPanel condPanel = new JPanel(new GridBagLayout());
        condPanel.setBorder(BorderFactory.createTitledBorder(MybatisXBundle.message("typeMapping.ruleDialog.conditions")));
        GridBagConstraints cgbc = createGbc();

        unsignedCheck.setText(MybatisXBundle.message("typeMapping.ruleDialog.unsigned"));
        cgbc.gridx = 0;
        cgbc.gridy = 0;
        cgbc.gridwidth = 2;
        cgbc.weightx = 1;
        condPanel.add(unsignedCheck, cgbc);
        cgbc.gridwidth = 1;

        addRow(condPanel, cgbc, 1, MybatisXBundle.message("typeMapping.ruleDialog.lengthRange"), createIntervalRow(lengthMinField, lengthMaxField));
        addRow(condPanel, cgbc, 2, MybatisXBundle.message("typeMapping.ruleDialog.scaleRange"), createIntervalRow(scaleMinField, scaleMaxField));
        addRow(condPanel, cgbc, 3, MybatisXBundle.message("typeMapping.ruleDialog.precisionRange"), createIntervalRow(precisionMinField, precisionMaxField));

        JBLabel rangeHint = new JBLabel(MybatisXBundle.message("typeMapping.ruleDialog.rangeHint"), UIUtil.ComponentStyle.SMALL);
        rangeHint.setForeground(JBColor.GRAY);
        cgbc.gridx = 0;
        cgbc.gridy = 4;
        cgbc.gridwidth = 2;
        cgbc.weightx = 1;
        condPanel.add(HelpTutorialButton.wrap(rangeHint,
            new HelpTutorialButton("tutorial.typeMapping.conditions.title", "tutorial.typeMapping.conditions.body")), cgbc);
        cgbc.gridwidth = 1;

        root.add(mainForm, BorderLayout.NORTH);
        root.add(condPanel, BorderLayout.CENTER);
        if (flowPanel != null) {
            root.add(flowPanel, BorderLayout.SOUTH);
        }
        return root;
    }

    private void installLiveFlowSync() {
        DocumentListener docListener = new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                syncFlow();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                syncFlow();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                syncFlow();
            }
        };
        for (JTextField field : new JTextField[]{
            dbTypeField, lengthMinField, lengthMaxField,
            scaleMinField, scaleMaxField, precisionMinField, precisionMaxField
        }) {
            field.getDocument().addDocumentListener(docListener);
        }
        installComboSync(javaTypeCombo, docListener);
        installComboSync(legacyJavaTypeCombo, docListener);
        installComboSync(jdbcTypeCombo, docListener);
        ItemListener itemListener = e -> syncFlow();
        enabledCheck.addItemListener(itemListener);
        unsignedCheck.addItemListener(itemListener);
    }

    private void installComboSync(ComboBox<String> combo, DocumentListener docListener) {
        ActionListener actionListener = e -> syncFlow();
        combo.addActionListener(actionListener);
        if (combo.isEditable() && combo.getEditor().getEditorComponent() instanceof JTextField editorField) {
            editorField.getDocument().addDocumentListener(docListener);
        }
    }

    private void syncFlow() {
        if (flowPanel != null) {
            flowPanel.updateCurrentRule(getValuesSafe());
        }
    }

    List<RulePredicateFlowPanel.FlowNode> getOrderedFlowNodes() {
        return flowPanel != null ? flowPanel.getOrderedNodes() : List.of();
    }

    private RuleValues getValuesSafe() {
        return new RuleValues(
            dbTypeField.getText() == null ? "" : dbTypeField.getText().trim(),
            unsignedCheck.isSelected() ? Boolean.TRUE : null,
            parseIntOrNullSafe(lengthMinField.getText()),
            parseIntOrNullSafe(lengthMaxField.getText()),
            parseIntOrNullSafe(scaleMinField.getText()),
            parseIntOrNullSafe(scaleMaxField.getText()),
            parseIntOrNullSafe(precisionMinField.getText()),
            parseIntOrNullSafe(precisionMaxField.getText()),
            getComboText(javaTypeCombo),
            emptyToNull(getComboText(legacyJavaTypeCombo)),
            getComboText(jdbcTypeCombo),
            enabledCheck.isSelected()
        );
    }

    @Override
    public @Nullable JComponent getPreferredFocusedComponent() {
        return dbTypeField;
    }

    @Override
    protected @Nullable ValidationInfo doValidate() {
        if (dbTypeField.getText() == null || dbTypeField.getText().isBlank()) {
            return new ValidationInfo(MybatisXBundle.message("typeMapping.ruleDialog.dbTypeRequired"), dbTypeField);
        }
        JBTextField[][] rangePairs = {
            {lengthMinField, lengthMaxField},
            {scaleMinField, scaleMaxField},
            {precisionMinField, precisionMaxField}
        };
        for (JBTextField[] pair : rangePairs) {
            Integer minVal = null;
            Integer maxVal = null;
            String minTxt = pair[0].getText();
            if (minTxt != null && !minTxt.isBlank()) {
                try {
                    minVal = Integer.parseInt(minTxt.trim());
                } catch (NumberFormatException ex) {
                    return new ValidationInfo(MybatisXBundle.message("typeMapping.ruleDialog.invalidNumber"), pair[0]);
                }
            }
            String maxTxt = pair[1].getText();
            if (maxTxt != null && !maxTxt.isBlank()) {
                try {
                    maxVal = Integer.parseInt(maxTxt.trim());
                } catch (NumberFormatException ex) {
                    return new ValidationInfo(MybatisXBundle.message("typeMapping.ruleDialog.invalidNumber"), pair[1]);
                }
            }
            if (minVal != null && maxVal != null && minVal > maxVal) {
                return new ValidationInfo(MybatisXBundle.message("typeMapping.ruleDialog.invalidRange"), pair[1]);
            }
        }
        return null;
    }

    RuleValues getValues() {
        return new RuleValues(
            dbTypeField.getText().trim(),
            unsignedCheck.isSelected() ? Boolean.TRUE : null,
            parseIntOrNull(lengthMinField.getText()),
            parseIntOrNull(lengthMaxField.getText()),
            parseIntOrNull(scaleMinField.getText()),
            parseIntOrNull(scaleMaxField.getText()),
            parseIntOrNull(precisionMinField.getText()),
            parseIntOrNull(precisionMaxField.getText()),
            getComboText(javaTypeCombo),
            emptyToNull(getComboText(legacyJavaTypeCombo)),
            getComboText(jdbcTypeCombo),
            enabledCheck.isSelected()
        );
    }

    static ComboBox<String> createEditableCombo(String[] items, boolean includeBlankFirst) {
        DefaultComboBoxModel<String> model = new DefaultComboBoxModel<>();
        if (includeBlankFirst) {
            model.addElement("");
        }
        for (String item : items) {
            model.addElement(item);
        }
        ComboBox<String> combo = new ComboBox<>(model);
        combo.setEditable(true);
        return combo;
    }

    private static GridBagConstraints createGbc() {
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = JBUI.insets(4);
        gbc.anchor = GridBagConstraints.WEST;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        return gbc;
    }

    private static void addRow(JPanel panel, GridBagConstraints gbc, int y, String label, JComponent field) {
        gbc.gridx = 0;
        gbc.gridy = y;
        gbc.weightx = 0;
        panel.add(new JLabel(label), gbc);
        gbc.gridx = 1;
        gbc.weightx = 1;
        panel.add(field, gbc);
    }

    private static void addRowWithHelp(JPanel panel,
                                       GridBagConstraints gbc,
                                       int y,
                                       String label,
                                       JComponent field,
                                       HelpTutorialButton helpButton) {
        gbc.gridx = 0;
        gbc.gridy = y;
        gbc.weightx = 0;
        panel.add(HelpTutorialButton.wrap(new JLabel(label), helpButton), gbc);
        gbc.gridx = 1;
        gbc.weightx = 1;
        panel.add(field, gbc);
    }

    private static void setComboText(ComboBox<String> combo, String text) {
        combo.setSelectedItem(text);
    }

    private static String getComboText(ComboBox<String> combo) {
        Object editorItem = combo.isEditable() ? combo.getEditor().getItem() : combo.getSelectedItem();
        if (editorItem == null) {
            editorItem = combo.getSelectedItem();
        }
        return editorItem == null ? "" : editorItem.toString().trim();
    }

    private static JBTextField createRangeBoundField(boolean lowerBound) {
        JBTextField field = new JBTextField(7);
        field.getEmptyText().setText(MybatisXBundle.message(
            lowerBound ? "typeMapping.ruleDialog.rangeMinHint" : "typeMapping.ruleDialog.rangeMaxHint"
        ));
        field.setToolTipText(MybatisXBundle.message(
            lowerBound ? "typeMapping.ruleDialog.rangeMinTooltip" : "typeMapping.ruleDialog.rangeMaxTooltip"
        ));
        return field;
    }

    private static JPanel createIntervalRow(JBTextField minField, JBTextField maxField) {
        JPanel panel = new JPanel(new GridBagLayout());
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridy = 0;
        gbc.anchor = GridBagConstraints.WEST;

        JLabel leftBracket = new JLabel("[");
        leftBracket.setFont(leftBracket.getFont().deriveFont(Font.BOLD));
        gbc.gridx = 0;
        gbc.insets = JBUI.insetsRight(4);
        panel.add(leftBracket, gbc);

        gbc.gridx = 1;
        gbc.weightx = 1;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.insets = JBUI.insetsRight(4);
        panel.add(minField, gbc);

        JLabel comma = new JLabel(",");
        gbc.gridx = 2;
        gbc.weightx = 0;
        gbc.fill = GridBagConstraints.NONE;
        gbc.insets = JBUI.insetsRight(4);
        panel.add(comma, gbc);

        gbc.gridx = 3;
        gbc.weightx = 1;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.insets = JBUI.insetsRight(4);
        panel.add(maxField, gbc);

        JLabel rightBracket = new JLabel("]");
        rightBracket.setFont(rightBracket.getFont().deriveFont(Font.BOLD));
        gbc.gridx = 4;
        gbc.weightx = 0;
        gbc.fill = GridBagConstraints.NONE;
        gbc.insets = JBUI.emptyInsets();
        panel.add(rightBracket, gbc);
        return panel;
    }

    private static String intToText(@Nullable Integer value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static @Nullable Integer parseIntOrNull(@Nullable String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        return Integer.valueOf(text.trim());
    }

    private static @Nullable Integer parseIntOrNullSafe(@Nullable String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return Integer.valueOf(text.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static String nullToEmpty(@Nullable String s) {
        return s == null ? "" : s;
    }

    private static @Nullable String emptyToNull(@Nullable String s) {
        return (s == null || s.isBlank()) ? null : s;
    }

    record FlowContext(
        @Nullable List<TypeMapping.Rewrite> rewrites,
        @Nullable Map<String, String> aliases,
        List<RulePredicateFlowPanel.FlowNode> nodes
    ) {
    }

    record RuleValues(
        String type,
        @Nullable Boolean unsigned,
        @Nullable Integer lengthMin,
        @Nullable Integer lengthMax,
        @Nullable Integer scaleMin,
        @Nullable Integer scaleMax,
        @Nullable Integer precisionMin,
        @Nullable Integer precisionMax,
        String java,
        @Nullable String javaLegacy,
        String jdbcType,
        boolean enabled
    ) {
    }
}
