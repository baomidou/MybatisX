package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.format.config.CustomDialectConfig;
import com.baomidou.plugin.idea.mybatisx.format.dialect.BuiltInDialects;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.ui.SimpleListCellRenderer;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.DefaultComboBoxModel;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import java.awt.Dimension;
import java.awt.Font;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Reusable modal editor dialog for adding or editing a custom SQL dialect definition.
 * Used by {@link SqlLanguageSettingsPanel}.
 * <p>
 * Preserves hidden {@link CustomDialectConfig} fields ({@code extraDataTypes},
 * {@code supportsDollarQuotedStrings}, {@code supportsHashLineComment}) on edit so existing
 * configurations are never silently dropped.
 */
final class CustomDialectEditorDialog extends DialogWrapper {

    private final JBTextField nameField = new JBTextField();
    private final ComboBox<String> extendsCombo = new ComboBox<>();
    private final ComboBox<String> idQuoteCombo = new ComboBox<>();
    private final ComboBox<String> strQuoteCombo = new ComboBox<>();
    private final JTextArea extraKeywordsArea = createTokenArea();
    private final JTextArea extraFunctionsArea = createTokenArea();
    private final Set<String> knownDialects;
    private final @Nullable CustomDialectConfig existingConfig;

    CustomDialectEditorDialog(@NotNull JComponent parent,
                              @Nullable String name,
                              @Nullable CustomDialectConfig existing,
                              @Nullable Set<String> knownDialects) {
        super(parent, true);
        this.knownDialects = knownDialects == null ? Set.of() : knownDialects;
        this.existingConfig = existing == null ? null : existing.mutableCopy();
        setTitle(MybatisXBundle.message(name == null
            ? "sqlFormatter.customDialect.dialog.addTitle"
            : "sqlFormatter.customDialect.dialog.editTitle"));
        setOKButtonText(MybatisXBundle.message("common.button.ok"));
        setCancelButtonText(MybatisXBundle.message("common.button.cancel"));

        configureCombos(existing);

        if (name != null) {
            nameField.setText(name);
        }
        if (existing != null) {
            String ext = existing.getExtendsDialect() == null ? "" : existing.getExtendsDialect().trim();
            setComboValue(extendsCombo, ext.isEmpty() ? "mysql" : ext);
            setComboValue(idQuoteCombo, existing.getIdentifierQuote() == null ? "" : existing.getIdentifierQuote().trim());
            setComboValue(strQuoteCombo, existing.getStringQuote() == null ? "" : existing.getStringQuote().trim());
            extraKeywordsArea.setText(String.join(", ", existing.getExtraKeywords()));
            extraFunctionsArea.setText(String.join(", ", existing.getExtraFunctions()));
        } else {
            setComboValue(extendsCombo, "mysql");
            setComboValue(idQuoteCombo, "");
            setComboValue(strQuoteCombo, "");
        }
        init();
    }

    private void configureCombos(@Nullable CustomDialectConfig existing) {
        extendsCombo.setEditable(true);
        DefaultComboBoxModel<String> extendsModel = new DefaultComboBoxModel<>();
        Set<String> items = new LinkedHashSet<>(BuiltInDialects.EXPOSED_DIALECTS);
        for (String known : knownDialects) {
            if (BuiltInDialects.find(known) == null) {
                items.add(known);
            }
        }
        if (existing != null && existing.getExtendsDialect() != null && !existing.getExtendsDialect().isBlank()) {
            items.add(existing.getExtendsDialect().trim());
        }
        for (String item : items) {
            extendsModel.addElement(item);
        }
        extendsCombo.setModel(extendsModel);
        extendsCombo.setRenderer(SimpleListCellRenderer.create((label, value, index) -> {
            if (value == null) {
                label.setText("");
            } else if ("postgresql".equalsIgnoreCase(value) || "oracle".equalsIgnoreCase(value)) {
                label.setText(value + " " + MybatisXBundle.message("settings.sqlLanguage.dialect.previewSuffix"));
            } else {
                label.setText(value);
            }
        }));

        idQuoteCombo.setEditable(true);
        idQuoteCombo.setModel(new DefaultComboBoxModel<>(new String[]{"", "`", "\"", "[]"}));
        idQuoteCombo.setRenderer(SimpleListCellRenderer.create((label, value, index) -> {
            if (value == null || value.isEmpty()) {
                label.setText(MybatisXBundle.message("sqlFormatter.customDialect.dialog.quoteInherit"));
            } else {
                label.setText(value);
            }
        }));

        strQuoteCombo.setEditable(true);
        strQuoteCombo.setModel(new DefaultComboBoxModel<>(new String[]{"", "'", "\""}));
        strQuoteCombo.setRenderer(SimpleListCellRenderer.create((label, value, index) -> {
            if (value == null || value.isEmpty()) {
                label.setText(MybatisXBundle.message("sqlFormatter.customDialect.dialog.quoteInherit"));
            } else {
                label.setText(value);
            }
        }));
    }

    private static JTextArea createTokenArea() {
        JTextArea area = new JTextArea(3, 30);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setFont(new Font(Font.MONOSPACED, Font.PLAIN, JBUI.Fonts.label().getSize()));
        return area;
    }

    private static void setComboValue(@NotNull ComboBox<String> combo, @NotNull String value) {
        combo.setSelectedItem(value);
        if (combo.isEditable() && combo.getEditor() != null) {
            combo.getEditor().setItem(value);
        }
    }

    private static @NotNull String getComboValue(@NotNull ComboBox<String> combo) {
        Object val = (combo.isEditable() && combo.getEditor() != null)
            ? combo.getEditor().getItem()
            : combo.getSelectedItem();
        if (val == null) {
            val = combo.getSelectedItem();
        }
        return val == null ? "" : String.valueOf(val).trim();
    }

    @Override
    protected @Nullable JComponent createCenterPanel() {
        JBScrollPane keywordsScroll = new JBScrollPane(extraKeywordsArea);
        keywordsScroll.setPreferredSize(new Dimension(320, JBUI.scale(68)));
        JBScrollPane functionsScroll = new JBScrollPane(extraFunctionsArea);
        functionsScroll.setPreferredSize(new Dimension(320, JBUI.scale(68)));

        JPanel panel = FormBuilder.createFormBuilder()
            .addLabeledComponent(MybatisXBundle.message("sqlFormatter.customDialect.dialog.name"), nameField)
            .addLabeledComponent(MybatisXBundle.message("sqlFormatter.customDialect.dialog.extends"), extendsCombo)
            .addLabeledComponent(MybatisXBundle.message("sqlFormatter.customDialect.dialog.idQuote"), idQuoteCombo)
            .addLabeledComponent(MybatisXBundle.message("sqlFormatter.customDialect.dialog.strQuote"), strQuoteCombo)
            .addLabeledComponent(MybatisXBundle.message("sqlFormatter.customDialect.dialog.extraKeywords"), keywordsScroll)
            .addLabeledComponent(MybatisXBundle.message("sqlFormatter.customDialect.dialog.extraFunctions"), functionsScroll)
            .getPanel();
        panel.setPreferredSize(new Dimension(480, 320));
        return panel;
    }

    @Override
    protected @Nullable ValidationInfo doValidate() {
        String name = nameField.getText() == null ? "" : nameField.getText().trim();
        if (name.isEmpty()) {
            return new ValidationInfo(MybatisXBundle.message("sqlFormatter.customDialect.dialog.nameEmpty"), nameField);
        }
        String parentDialect = getComboValue(extendsCombo);
        if (!parentDialect.isEmpty()) {
            if (parentDialect.equalsIgnoreCase(name)) {
                return new ValidationInfo(MybatisXBundle.message("sqlFormatter.customDialect.dialog.extendsSelf"), extendsCombo);
            }
            if (!knownDialects.contains(parentDialect.toLowerCase(Locale.ROOT))) {
                return new ValidationInfo(
                    MybatisXBundle.message("sqlFormatter.customDialect.dialog.extendsUnknown", parentDialect),
                    extendsCombo
                );
            }
        }
        String idQuote = getComboValue(idQuoteCombo);
        if (!idQuote.isEmpty() && idQuote.length() != 1 && !"[]".equals(idQuote)) {
            return new ValidationInfo(MybatisXBundle.message("sqlFormatter.customDialect.dialog.quoteInvalid"), idQuoteCombo);
        }
        String strQuote = getComboValue(strQuoteCombo);
        if (!strQuote.isEmpty() && strQuote.length() != 1) {
            return new ValidationInfo(MybatisXBundle.message("sqlFormatter.customDialect.dialog.quoteInvalid"), strQuoteCombo);
        }
        return null;
    }

    @NotNull String getDialectName() {
        return nameField.getText().trim();
    }

    @NotNull CustomDialectConfig toCustomDialectConfig() {
        // Preserve hidden fields (extraDataTypes, supportsDollarQuotedStrings, supportsHashLineComment)
        CustomDialectConfig cfg = existingConfig != null ? existingConfig.mutableCopy() : new CustomDialectConfig();
        String parentDialect = getComboValue(extendsCombo);
        cfg.setExtendsDialect(parentDialect.isEmpty() ? null : parentDialect);
        String idQuote = getComboValue(idQuoteCombo);
        cfg.setIdentifierQuote(idQuote.isEmpty() ? null : idQuote);
        String strQuote = getComboValue(strQuoteCombo);
        cfg.setStringQuote(strQuote.isEmpty() ? null : strQuote);
        cfg.setExtraKeywords(parseTokenList(extraKeywordsArea.getText()));
        cfg.setExtraFunctions(parseTokenList(extraFunctionsArea.getText()));
        return cfg;
    }

    private static List<String> parseTokenList(@Nullable String text) {
        List<String> list = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return list;
        }
        Arrays.stream(text.split("[,\\r\\n;]+"))
            .map(String::trim)
            .filter(s -> !s.isEmpty())
            .forEach(list::add);
        return list;
    }
}
