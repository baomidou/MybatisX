package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.format.config.CustomDialectConfig;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.ui.FormBuilder;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;
import javax.swing.JPanel;
import java.awt.Dimension;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Reusable modal editor dialog for adding or editing a custom SQL dialect definition.
 * Shared between {@link SqlLanguageSettingsPanel} and {@link SqlFormatterSettingsPanel}.
 */
final class CustomDialectEditorDialog extends DialogWrapper {

    private final JBTextField nameField = new JBTextField();
    private final JBTextField extendsField = new JBTextField();
    private final JBTextField idQuoteField = new JBTextField();
    private final JBTextField strQuoteField = new JBTextField();
    private final JBTextField extraKeywordsField = new JBTextField();
    private final JBTextField extraFunctionsField = new JBTextField();
    private final Set<String> knownDialects;

    CustomDialectEditorDialog(@NotNull JComponent parent,
                              @Nullable String name,
                              @Nullable CustomDialectConfig existing,
                              @Nullable Set<String> knownDialects) {
        super(parent, true);
        this.knownDialects = knownDialects == null ? Set.of() : knownDialects;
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

    @NotNull String getDialectName() {
        return nameField.getText().trim();
    }

    @NotNull CustomDialectConfig toCustomDialectConfig() {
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

    private static List<String> parseCommaList(@Nullable String text) {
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
