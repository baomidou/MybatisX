package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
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
    private final JBTextField contextTriggerField = new JBTextField();
    private final JBCheckBox enabledCheckBox = new JBCheckBox("", true);
    private final JBCheckBox insertBodyCheckBox = new JBCheckBox("", false);
    private final JBCheckBox wrapWithIfCheckBox = new JBCheckBox("", false);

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
        wrapWithIfCheckBox.setText(MybatisXBundle.message("foreachCompletion.dialog.wrapWithIf"));

        if (existing != null) {
            nameField.setText(existing.getName() == null || existing.getName().isBlank()
                ? existing.resolveDisplayName()
                : existing.getName());
            openField.setText(nullToEmpty(existing.getOpen()));
            separatorField.setText(nullToEmpty(existing.getSeparator()));
            closeField.setText(nullToEmpty(existing.getClose()));
            contextTriggerField.setText(existing.resolveEffectiveContextTrigger());
            enabledCheckBox.setSelected(existing.isEnabled());
            insertBodyCheckBox.setSelected(existing.isInsertItemBody());
            wrapWithIfCheckBox.setSelected(existing.isWrapWithIf());
        }
        init();
    }

    @Override
    protected @Nullable JComponent createCenterPanel() {
        JBLabel contextHint = new JBLabel(MybatisXBundle.message("foreachCompletion.dialog.contextTriggerHint"));
        contextHint.setFont(JBUI.Fonts.smallFont());
        contextHint.setForeground(UIUtil.getContextHelpForeground());

        JPanel panel = FormBuilder.createFormBuilder()
            .addLabeledComponent(MybatisXBundle.message("foreachCompletion.dialog.name"), nameField)
            .addLabeledComponent(MybatisXBundle.message("foreachCompletion.dialog.open"), openField)
            .addLabeledComponent(MybatisXBundle.message("foreachCompletion.dialog.separator"), separatorField)
            .addLabeledComponent(MybatisXBundle.message("foreachCompletion.dialog.close"), closeField)
            .addLabeledComponent(MybatisXBundle.message("foreachCompletion.dialog.contextTrigger"), contextTriggerField)
            .addComponentToRightColumn(contextHint)
            .addComponent(enabledCheckBox)
            .addComponent(insertBodyCheckBox)
            .addComponent(wrapWithIfCheckBox)
            .getPanel();
        panel.setPreferredSize(new Dimension(JBUI.scale(480), JBUI.scale(280)));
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
            insertBodyCheckBox.isSelected(),
            getTrimmed(contextTriggerField),
            wrapWithIfCheckBox.isSelected()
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
