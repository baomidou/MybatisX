package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.ui.FormBuilder;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;
import javax.swing.JPanel;
import java.awt.Dimension;

/**
 * Modal dialog for adding or editing a {@code <foreach>} completion attribute template.
 */
final class ForeachTemplateEditorDialog extends DialogWrapper {

    private final @Nullable String existingId;
    private final JBTextField nameField = new JBTextField();
    private final JBTextField openField = new JBTextField();
    private final JBTextField separatorField = new JBTextField();
    private final JBTextField closeField = new JBTextField();
    private final JBCheckBox enabledCheckBox = new JBCheckBox("", true);
    private final JBCheckBox insertBodyCheckBox = new JBCheckBox("", false);

    ForeachTemplateEditorDialog(@NotNull JComponent parent, @Nullable ForeachTemplateConfig existing) {
        super(parent, true);
        this.existingId = existing == null ? null : existing.getId();
        setTitle(MybatisXBundle.message(existing == null
            ? "foreachCompletion.dialog.addTitle"
            : "foreachCompletion.dialog.editTitle"));
        setOKButtonText(MybatisXBundle.message("common.button.ok"));
        setCancelButtonText(MybatisXBundle.message("common.button.cancel"));
        enabledCheckBox.setText(MybatisXBundle.message("foreachCompletion.dialog.enabled"));
        insertBodyCheckBox.setText(MybatisXBundle.message("foreachCompletion.dialog.insertBody"));

        if (existing != null) {
            nameField.setText(existing.getName() == null || existing.getName().isBlank()
                ? existing.resolveDisplayName()
                : existing.getName());
            openField.setText(nullToEmpty(existing.getOpen()));
            separatorField.setText(nullToEmpty(existing.getSeparator()));
            closeField.setText(nullToEmpty(existing.getClose()));
            enabledCheckBox.setSelected(existing.isEnabled());
            insertBodyCheckBox.setSelected(existing.isInsertItemBody());
        }
        init();
    }

    @Override
    protected @Nullable JComponent createCenterPanel() {
        JPanel panel = FormBuilder.createFormBuilder()
            .addLabeledComponent(MybatisXBundle.message("foreachCompletion.dialog.name"), nameField)
            .addLabeledComponent(MybatisXBundle.message("foreachCompletion.dialog.open"), openField)
            .addLabeledComponent(MybatisXBundle.message("foreachCompletion.dialog.separator"), separatorField)
            .addLabeledComponent(MybatisXBundle.message("foreachCompletion.dialog.close"), closeField)
            .addComponent(enabledCheckBox)
            .addComponent(insertBodyCheckBox)
            .getPanel();
        panel.setPreferredSize(new Dimension(420, 200));
        return panel;
    }

    @Override
    protected @Nullable ValidationInfo doValidate() {
        String name = getTrimmed(nameField);
        if (name.isEmpty()) {
            return new ValidationInfo(MybatisXBundle.message("foreachCompletion.dialog.nameEmpty"), nameField);
        }
        return null;
    }

    @NotNull ForeachTemplateConfig toConfig() {
        return new ForeachTemplateConfig(
            existingId,
            getTrimmed(nameField),
            enabledCheckBox.isSelected(),
            nullToEmpty(openField.getText()),
            nullToEmpty(separatorField.getText()),
            nullToEmpty(closeField.getText()),
            insertBodyCheckBox.isSelected()
        );
    }

    private static @NotNull String getTrimmed(@NotNull JBTextField field) {
        String text = field.getText();
        return text == null ? "" : text.trim();
    }

    private static @NotNull String nullToEmpty(@Nullable String value) {
        return value == null ? "" : value;
    }
}
