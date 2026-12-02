package com.baomidou.plugin.idea.mybatisx.generate.typemapping;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.Nullable;

import javax.swing.BorderFactory;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import java.awt.BorderLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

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

    private final JCheckBox unsignedCheck = new JCheckBox();
    private final JTextField lengthField = new JTextField(8);
    private final JTextField scaleField = new JTextField(8);
    private final JTextField scaleMinField = new JTextField(8);
    private final JTextField precisionMaxField = new JTextField(8);
    private final ComboBox<String> enabledByCombo;

    RuleEditDialog(JComponent parent,
                   boolean isNew,
                   @Nullable RuleValues initial,
                   Collection<String> optionKeys) {
        super(parent, true);
        setTitle(MybatisXBundle.message(isNew ? "typeMapping.ruleDialog.addTitle" : "typeMapping.ruleDialog.editTitle"));

        List<String> optItems = new ArrayList<>();
        optItems.add("");
        if (optionKeys != null) {
            optItems.addAll(optionKeys);
        }
        enabledByCombo = createEditableCombo(optItems.toArray(new String[0]), false);

        if (initial != null) {
            dbTypeField.setText(nullToEmpty(initial.type));
            setComboText(javaTypeCombo, nullToEmpty(initial.java));
            setComboText(legacyJavaTypeCombo, nullToEmpty(initial.javaLegacy));
            setComboText(jdbcTypeCombo, nullToEmpty(initial.jdbcType));
            unsignedCheck.setSelected(Boolean.TRUE.equals(initial.unsigned));
            lengthField.setText(initial.length == null ? "" : String.valueOf(initial.length));
            scaleField.setText(initial.scale == null ? "" : String.valueOf(initial.scale));
            scaleMinField.setText(initial.scaleMin == null ? "" : String.valueOf(initial.scaleMin));
            precisionMaxField.setText(initial.precisionMax == null ? "" : String.valueOf(initial.precisionMax));
            setComboText(enabledByCombo, nullToEmpty(initial.enabledBy));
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
        addRow(mainForm, gbc, 3, MybatisXBundle.message("typeMapping.ruleDialog.legacyJavaType"), legacyJavaTypeCombo);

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

        addRow(condPanel, cgbc, 1, MybatisXBundle.message("typeMapping.ruleDialog.length"), lengthField);
        addRow(condPanel, cgbc, 2, MybatisXBundle.message("typeMapping.ruleDialog.scale"), scaleField);
        addRow(condPanel, cgbc, 3, MybatisXBundle.message("typeMapping.ruleDialog.scaleMin"), scaleMinField);
        addRow(condPanel, cgbc, 4, MybatisXBundle.message("typeMapping.ruleDialog.precisionMax"), precisionMaxField);
        addRow(condPanel, cgbc, 5, MybatisXBundle.message("typeMapping.ruleDialog.enabledBy"), enabledByCombo);

        root.add(mainForm, BorderLayout.NORTH);
        root.add(condPanel, BorderLayout.CENTER);
        return root;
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
        for (JTextField numField : new JTextField[]{lengthField, scaleField, scaleMinField, precisionMaxField}) {
            String txt = numField.getText();
            if (txt != null && !txt.isBlank()) {
                try {
                    Integer.parseInt(txt.trim());
                } catch (NumberFormatException ex) {
                    return new ValidationInfo(MybatisXBundle.message("typeMapping.ruleDialog.invalidNumber"), numField);
                }
            }
        }
        return null;
    }

    RuleValues getValues() {
        return new RuleValues(
            dbTypeField.getText().trim(),
            unsignedCheck.isSelected() ? Boolean.TRUE : null,
            parseIntOrNull(lengthField.getText()),
            parseIntOrNull(scaleField.getText()),
            parseIntOrNull(scaleMinField.getText()),
            parseIntOrNull(precisionMaxField.getText()),
            getComboText(javaTypeCombo),
            emptyToNull(getComboText(legacyJavaTypeCombo)),
            getComboText(jdbcTypeCombo),
            emptyToNull(getComboText(enabledByCombo))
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

    private static @Nullable Integer parseIntOrNull(@Nullable String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        return Integer.valueOf(text.trim());
    }

    private static String nullToEmpty(@Nullable String s) {
        return s == null ? "" : s;
    }

    private static @Nullable String emptyToNull(@Nullable String s) {
        return (s == null || s.isBlank()) ? null : s;
    }

    record RuleValues(
        String type,
        @Nullable Boolean unsigned,
        @Nullable Integer length,
        @Nullable Integer scale,
        @Nullable Integer scaleMin,
        @Nullable Integer precisionMax,
        String java,
        @Nullable String javaLegacy,
        String jdbcType,
        @Nullable String enabledBy
    ) {
    }
}
