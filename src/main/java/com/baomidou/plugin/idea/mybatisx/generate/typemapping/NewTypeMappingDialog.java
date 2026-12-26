package com.baomidou.plugin.idea.mybatisx.generate.typemapping;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.Nullable;

import javax.swing.DefaultComboBoxModel;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Predicate;

/**
 * 新建或复制类型映射：填写名称，并选择从哪一份现有映射复制，或从空白开始。
 */
final class NewTypeMappingDialog extends DialogWrapper {

    static final class SourceChoice {
        final @Nullable String fileName;
        private final String label;

        SourceChoice(@Nullable String fileName, String label) {
            this.fileName = fileName;
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    static final class Result {
        final String name;
        final @Nullable String sourceFileName;

        Result(String name, @Nullable String sourceFileName) {
            this.name = name;
            this.sourceFileName = sourceFileName;
        }
    }

    private final JBTextField nameField = new JBTextField(24);
    private final ComboBox<SourceChoice> sourceCombo = new ComboBox<>();
    private final Predicate<String> nameTaken;

    NewTypeMappingDialog(JComponent parent,
                         boolean lockSource,
                         String initialName,
                         List<SourceChoice> sources,
                         @Nullable String selectedSourceFileName,
                         Predicate<String> nameTaken) {
        super(parent, true);
        this.nameTaken = nameTaken;
        setTitle(MybatisXBundle.message(lockSource
            ? "typeMapping.dialog.copyTitle"
            : "typeMapping.dialog.newTitle"));
        nameField.setText(initialName == null ? "" : initialName);
        nameField.selectAll();

        DefaultComboBoxModel<SourceChoice> model = new DefaultComboBoxModel<>();
        for (SourceChoice source : sources) {
            model.addElement(source);
        }
        sourceCombo.setModel(model);
        for (int i = 0; i < sourceCombo.getItemCount(); i++) {
            SourceChoice choice = sourceCombo.getItemAt(i);
            if (choice != null && Objects.equals(choice.fileName, selectedSourceFileName)) {
                sourceCombo.setSelectedIndex(i);
                break;
            }
        }
        sourceCombo.setEnabled(!lockSource);
        init();
    }

    @Override
    protected @Nullable JComponent createCenterPanel() {
        JPanel form = new JPanel(new GridBagLayout());
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = JBUI.insets(4);
        gbc.anchor = GridBagConstraints.WEST;
        gbc.fill = GridBagConstraints.HORIZONTAL;

        gbc.gridx = 0;
        gbc.gridy = 0;
        gbc.weightx = 0;
        form.add(new JLabel(MybatisXBundle.message("typeMapping.dialog.name")), gbc);
        gbc.gridx = 1;
        gbc.weightx = 1;
        form.add(nameField, gbc);

        gbc.gridx = 0;
        gbc.gridy = 1;
        gbc.weightx = 0;
        form.add(new JLabel(MybatisXBundle.message("typeMapping.dialog.basedOn")), gbc);
        gbc.gridx = 1;
        gbc.weightx = 1;
        form.add(sourceCombo, gbc);
        return form;
    }

    @Override
    public @Nullable JComponent getPreferredFocusedComponent() {
        return nameField;
    }

    @Override
    protected @Nullable ValidationInfo doValidate() {
        String name = nameField.getText() == null ? "" : nameField.getText().trim();
        if (name.isEmpty() || mappingStem(name).isBlank()) {
            return new ValidationInfo(MybatisXBundle.message("typeMapping.dialog.nameRequired"), nameField);
        }
        if (name.contains("..") || name.contains("/") || name.contains("\\")) {
            return new ValidationInfo(MybatisXBundle.message("typeMapping.dialog.invalidName"), nameField);
        }
        if (nameTaken.test(name)) {
            String fileName = name.toLowerCase(Locale.ROOT).endsWith(".json") ? name : name + ".json";
            return new ValidationInfo(MybatisXBundle.message("typeMapping.dialog.exists", fileName), nameField);
        }
        return null;
    }

    Result getResult() {
        SourceChoice choice = (SourceChoice) sourceCombo.getSelectedItem();
        String name = nameField.getText() == null ? "" : nameField.getText().trim();
        return new Result(name, choice == null ? null : choice.fileName);
    }

    private static String mappingStem(String name) {
        if (name.toLowerCase(Locale.ROOT).endsWith(".json")) {
            return name.substring(0, name.length() - 5).trim();
        }
        return name.trim();
    }
}
