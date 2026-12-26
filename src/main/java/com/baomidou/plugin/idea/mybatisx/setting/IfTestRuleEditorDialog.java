package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.ui.DocumentAdapter;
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
import javax.swing.event.DocumentEvent;
import java.awt.Dimension;
import java.awt.Font;

/**
 * Modal dialog for editing an {@code <if test="...">} type-category expression rule.
 */
final class IfTestRuleEditorDialog extends DialogWrapper {

    private final IfTestTypeCategory category;
    private final JBLabel categoryValueLabel = new JBLabel();
    private final JBTextField expressionField = new JBTextField();
    private final JBLabel previewValueLabel = new JBLabel();
    private final JBLabel hintLabel = new JBLabel();
    private final JBCheckBox enabledCheckBox = new JBCheckBox("", true);

    IfTestRuleEditorDialog(@NotNull JComponent parent, @NotNull IfTestRuleConfig existing) {
        super(parent, true);
        this.category = existing.resolveCategory();
        setTitle(MybatisXBundle.message("sqlCompletion.ifRule.dialog.editTitle"));
        setOKButtonText(MybatisXBundle.message("common.button.ok"));
        setCancelButtonText(MybatisXBundle.message("common.button.cancel"));

        categoryValueLabel.setText(MybatisXBundle.message("sqlCompletion.ifRule.category." + category.name())
            + " (" + MybatisXBundle.message("sqlCompletion.ifRule.types." + category.name()) + ")");
        expressionField.setFont(new Font(Font.MONOSPACED, Font.PLAIN, JBUI.Fonts.label().getSize()));
        expressionField.setText(existing.resolveExpressionTemplate());
        enabledCheckBox.setText(MybatisXBundle.message("sqlCompletion.ifRule.dialog.enabled"));
        enabledCheckBox.setSelected(existing.isEnabled());

        hintLabel.setFont(JBUI.Fonts.smallFont());
        hintLabel.setForeground(UIUtil.getContextHelpForeground());
        hintLabel.setText(MybatisXBundle.message("sqlCompletion.ifRule.dialog.hint"));

        previewValueLabel.setFont(new Font(Font.MONOSPACED, Font.PLAIN, JBUI.Fonts.smallFont().getSize()));
        previewValueLabel.setForeground(UIUtil.getContextHelpForeground());

        expressionField.getDocument().addDocumentListener(new DocumentAdapter() {
            @Override
            protected void textChanged(@NotNull DocumentEvent e) {
                updatePreview();
            }
        });
        updatePreview();
        init();
    }

    @Override
    protected @Nullable JComponent createCenterPanel() {
        JPanel panel = FormBuilder.createFormBuilder()
            .addLabeledComponent(MybatisXBundle.message("sqlCompletion.ifRule.dialog.category"), categoryValueLabel)
            .addLabeledComponent(MybatisXBundle.message("sqlCompletion.ifRule.dialog.expression"), expressionField)
            .addComponent(hintLabel)
            .addLabeledComponent(MybatisXBundle.message("sqlCompletion.ifRule.dialog.preview"), previewValueLabel)
            .addVerticalGap(4)
            .addComponent(enabledCheckBox)
            .getPanel();
        panel.setPreferredSize(new Dimension(JBUI.scale(480), JBUI.scale(175)));
        return panel;
    }

    @Override
    protected @Nullable ValidationInfo doValidate() {
        String text = getTrimmed(expressionField);
        if (text.isEmpty()) {
            return new ValidationInfo(MybatisXBundle.message("sqlCompletion.ifRule.dialog.expressionEmpty"), expressionField);
        }
        return null;
    }

    @NotNull IfTestRuleConfig toConfig() {
        return new IfTestRuleConfig(category, enabledCheckBox.isSelected(), getTrimmed(expressionField));
    }

    private void updatePreview() {
        String sampleVar = switch (category) {
            case STRING -> "userName";
            case COLLECTION -> "orderIds";
            case ARRAY -> "tagCodes";
            case MAP -> "extraMap";
            case OTHER -> "status";
        };
        String raw = getTrimmed(expressionField);
        String rendered = raw.isEmpty()
            ? ""
            : raw.replace("${param}", sampleVar).replace("$PARAM$", sampleVar);
        previewValueLabel.setText("<if test=\"" + rendered + "\">");
    }

    private static @NotNull String getTrimmed(@NotNull JBTextField field) {
        String text = field.getText();
        return text == null ? "" : text.trim();
    }
}
