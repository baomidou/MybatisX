package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.ui.SimpleListCellRenderer;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import java.awt.Dimension;
import java.awt.Font;

/**
 * Modal dialog for adding or editing a configurable MyBatis XML tag / SQL syntax template.
 */
final class SqlSnippetTemplateEditorDialog extends DialogWrapper {

    private final @Nullable String existingId;
    private final JBTextField nameField = new JBTextField();
    private final ComboBox<SqlSnippetCategory> categoryCombo = new ComboBox<>(SqlSnippetCategory.values());
    private final JBTextField triggersField = new JBTextField();
    private final JBTextField dialectsField = new JBTextField();
    private final JBTextField contextKeywordsField = new JBTextField();
    private final JBTextField descriptionField = new JBTextField();
    private final JTextArea bodyArea = new JTextArea(9, 48);
    private final JBCheckBox enabledCheckBox = new JBCheckBox("", true);

    SqlSnippetTemplateEditorDialog(@NotNull JComponent parent, @Nullable SqlSnippetTemplateConfig existing) {
        super(parent, true);
        this.existingId = existing == null ? null : existing.getId();
        setTitle(MybatisXBundle.message(existing == null
            ? "sqlCompletion.snippet.dialog.addTitle"
            : "sqlCompletion.snippet.dialog.editTitle"));
        setOKButtonText(MybatisXBundle.message("common.button.ok"));
        setCancelButtonText(MybatisXBundle.message("common.button.cancel"));

        categoryCombo.setRenderer(SimpleListCellRenderer.create("", cat ->
            cat == null ? "" : MybatisXBundle.message("sqlCompletion.snippet.category." + cat.name())
        ));
        categoryCombo.setSelectedItem(SqlSnippetCategory.CUSTOM);
        enabledCheckBox.setText(MybatisXBundle.message("sqlCompletion.snippet.dialog.enabled"));

        bodyArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, JBUI.Fonts.label().getSize()));
        bodyArea.setLineWrap(false);
        bodyArea.setTabSize(4);

        if (existing != null) {
            nameField.setText(existing.getName() == null || existing.getName().isBlank()
                ? existing.resolveDisplayName()
                : existing.getName());
            categoryCombo.setSelectedItem(existing.resolveCategory());
            triggersField.setText(nullToEmpty(existing.getTriggers()));
            dialectsField.setText(nullToEmpty(existing.getDialects()));
            contextKeywordsField.setText(nullToEmpty(existing.getContextKeywords()));
            descriptionField.setText(existing.getDescription() == null || existing.getDescription().isBlank()
                ? existing.resolveDisplayDescription()
                : existing.getDescription());
            bodyArea.setText(nullToEmpty(existing.getBody()));
            bodyArea.setCaretPosition(0);
            enabledCheckBox.setSelected(existing.isEnabled());
        }
        init();
    }

    @Override
    protected @Nullable JComponent createCenterPanel() {
        JBLabel triggersHint = createHint(MybatisXBundle.message("sqlCompletion.snippet.dialog.triggersHint"));
        JBLabel dialectsHint = createHint(MybatisXBundle.message("sqlCompletion.snippet.dialog.dialectsHint"));
        JBLabel contextHint = createHint(MybatisXBundle.message("sqlCompletion.snippet.dialog.contextHint"));
        JTextArea variablesHint = new JTextArea(MybatisXBundle.message("sqlCompletion.snippet.dialog.variablesHint"));
        variablesHint.setEditable(false);
        variablesHint.setFocusable(false);
        variablesHint.setOpaque(false);
        variablesHint.setLineWrap(true);
        variablesHint.setWrapStyleWord(true);
        variablesHint.setFont(JBUI.Fonts.smallFont());
        variablesHint.setForeground(UIUtil.getContextHelpForeground());
        variablesHint.setBorder(JBUI.Borders.empty());

        JBScrollPane bodyScroll = new JBScrollPane(bodyArea);
        bodyScroll.setPreferredSize(new Dimension(JBUI.scale(520), JBUI.scale(170)));

        JPanel panel = FormBuilder.createFormBuilder()
            .addLabeledComponent(MybatisXBundle.message("sqlCompletion.snippet.dialog.name"), nameField)
            .addLabeledComponent(MybatisXBundle.message("sqlCompletion.snippet.dialog.category"), categoryCombo)
            .addLabeledComponent(MybatisXBundle.message("sqlCompletion.snippet.dialog.triggers"), triggersField)
            .addComponentToRightColumn(triggersHint)
            .addLabeledComponent(MybatisXBundle.message("sqlCompletion.snippet.dialog.dialects"), dialectsField)
            .addComponentToRightColumn(dialectsHint)
            .addLabeledComponent(MybatisXBundle.message("sqlCompletion.snippet.dialog.context"), contextKeywordsField)
            .addComponentToRightColumn(contextHint)
            .addLabeledComponent(MybatisXBundle.message("sqlCompletion.snippet.dialog.description"), descriptionField)
            .addLabeledComponent(MybatisXBundle.message("sqlCompletion.snippet.dialog.body"), bodyScroll, true)
            .addComponent(variablesHint)
            .addVerticalGap(4)
            .addComponent(enabledCheckBox)
            .getPanel();
        panel.setPreferredSize(new Dimension(JBUI.scale(600), JBUI.scale(480)));
        return panel;
    }

    @Override
    protected @Nullable ValidationInfo doValidate() {
        if (getTrimmed(nameField).isEmpty()) {
            return new ValidationInfo(MybatisXBundle.message("sqlCompletion.snippet.dialog.nameEmpty"), nameField);
        }
        if (getTrimmed(triggersField).isEmpty()) {
            return new ValidationInfo(MybatisXBundle.message("sqlCompletion.snippet.dialog.triggersEmpty"), triggersField);
        }
        String body = bodyArea.getText();
        if (body == null || body.isBlank()) {
            return new ValidationInfo(MybatisXBundle.message("sqlCompletion.snippet.dialog.bodyEmpty"), bodyArea);
        }
        return null;
    }

    @NotNull SqlSnippetTemplateConfig toConfig() {
        SqlSnippetCategory selectedCategory = categoryCombo.getSelectedItem() instanceof SqlSnippetCategory cat
            ? cat
            : SqlSnippetCategory.CUSTOM;
        return new SqlSnippetTemplateConfig(
            existingId,
            getTrimmed(nameField),
            selectedCategory,
            enabledCheckBox.isSelected(),
            getTrimmed(triggersField),
            getTrimmed(dialectsField),
            getTrimmed(contextKeywordsField),
            getTrimmed(descriptionField),
            bodyArea.getText() == null ? "" : bodyArea.getText()
        );
    }

    private static @NotNull JBLabel createHint(@NotNull String text) {
        JBLabel label = new JBLabel(text);
        label.setFont(JBUI.Fonts.smallFont());
        label.setForeground(UIUtil.getContextHelpForeground());
        return label;
    }

    private static @NotNull String getTrimmed(@NotNull JBTextField field) {
        String text = field.getText();
        return text == null ? "" : text.trim();
    }

    private static @NotNull String nullToEmpty(@Nullable String value) {
        return value == null ? "" : value;
    }
}
