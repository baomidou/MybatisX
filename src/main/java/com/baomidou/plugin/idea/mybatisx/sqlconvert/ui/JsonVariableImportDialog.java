package com.baomidou.plugin.idea.mybatisx.sqlconvert.ui;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableSpec;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.paste.SmartPasteAligner;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.paste.SmartPasteParser;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.sample.SqlVariableColumnBindingExtractor.VariableColumnBinding;
import com.intellij.lang.Language;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.editor.EditorSettings;
import com.intellij.openapi.editor.colors.EditorColorsManager;
import com.intellij.openapi.editor.colors.EditorColorsScheme;
import com.intellij.openapi.editor.event.DocumentEvent;
import com.intellij.openapi.editor.event.DocumentListener;
import com.intellij.openapi.editor.ex.EditorEx;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.fileTypes.FileTypeManager;
import com.intellij.openapi.fileTypes.LanguageFileType;
import com.intellij.openapi.fileTypes.PlainTextLanguage;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.ui.ErrorStripeEditorCustomization;
import com.intellij.ui.LanguageTextField;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextArea;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.Font;
import java.util.List;
import java.util.Map;

/**
 * Lightweight modal dialog allowing users to paste JSON, URL query strings, key-value text,
 * or TSV tables from web pages to bulk-populate SQL conversion variables with smart alignment.
 * Uses IntelliJ's native {@link LanguageTextField} so the JSON language plugin provides syntax
 * highlighting, semantic property-key coloring, live diagnostics, and error stripe markers.
 */
final class JsonVariableImportDialog extends DialogWrapper {

    private final @Nullable LanguageTextField jsonEditorField;
    private final @Nullable JBTextArea fallbackJsonArea;
    private final List<SqlVariableSpec> variableSpecs;
    private final Map<String, VariableColumnBinding> columnBindings;
    private final JBLabel liveSummaryLabel = new JBLabel();

    JsonVariableImportDialog(@Nullable Project project, @NotNull String initialTemplate) {
        this(project, initialTemplate, List.of(), Map.of());
    }

    JsonVariableImportDialog(@Nullable Project project,
                             @NotNull String initialTemplate,
                             @NotNull List<SqlVariableSpec> variableSpecs,
                             @NotNull Map<String, VariableColumnBinding> columnBindings) {
        super(project, true);
        this.variableSpecs = variableSpecs;
        this.columnBindings = columnBindings;
        setTitle(MybatisXBundle.message("sqlConvert.smartPaste.title"));
        setOKButtonText(MybatisXBundle.message("sqlConvert.jsonImport.apply"));
        setCancelButtonText(MybatisXBundle.message("common.button.cancel"));
        String normalized = StringUtil.convertLineSeparators(initialTemplate);
        LanguageTextField createdField = createJsonEditorField(project, normalized);
        if (createdField != null) {
            this.jsonEditorField = createdField;
            this.fallbackJsonArea = null;
            this.jsonEditorField.getDocument().addDocumentListener(new DocumentListener() {
                @Override
                public void documentChanged(@NotNull DocumentEvent event) {
                    updateLiveSummary();
                }
            });
        } else {
            this.jsonEditorField = null;
            this.fallbackJsonArea = new JBTextArea(12, 54);
            this.fallbackJsonArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, UIUtil.getLabelFont().getSize()));
            this.fallbackJsonArea.setText(normalized);
            this.fallbackJsonArea.setCaretPosition(0);
            this.fallbackJsonArea.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
                @Override
                public void insertUpdate(javax.swing.event.DocumentEvent e) {
                    updateLiveSummary();
                }

                @Override
                public void removeUpdate(javax.swing.event.DocumentEvent e) {
                    updateLiveSummary();
                }

                @Override
                public void changedUpdate(javax.swing.event.DocumentEvent e) {
                    updateLiveSummary();
                }
            });
        }
        init();
        updateLiveSummary();
    }

    static @Nullable LanguageTextField createJsonEditorField(@Nullable Project project,
                                                             @NotNull String initialText) {
        if (ApplicationManager.getApplication() == null || EditorFactory.getInstance() == null) {
            return null;
        }
        Language jsonLanguage = resolveJsonLanguage();
        LanguageTextField field = new LanguageTextField(jsonLanguage, project, initialText, false);
        field.setFontInheritedFromLAF(false);
        field.setCaretPosition(0);
        field.addSettingsProvider(JsonVariableImportDialog::configureJsonEditor);
        return field;
    }

    static void configureJsonEditor(@NotNull EditorEx editor) {
        EditorSettings settings = editor.getSettings();
        settings.setLineNumbersShown(true);
        settings.setLineMarkerAreaShown(false);
        settings.setFoldingOutlineShown(false);
        settings.setRightMarginShown(false);
        settings.setIndentGuidesShown(true);
        settings.setAdditionalLinesCount(1);
        settings.setAdditionalColumnsCount(2);
        settings.setVirtualSpace(false);
        settings.setCaretRowShown(true);
        EditorColorsScheme scheme = EditorColorsManager.getInstance().getGlobalScheme();
        editor.setColorsScheme(scheme);
        editor.setBackgroundColor(scheme.getDefaultBackground());
        editor.setHorizontalScrollbarVisible(true);
        editor.setVerticalScrollbarVisible(true);
        ErrorStripeEditorCustomization.ENABLED.customize(editor);
    }

    static @NotNull Language resolveJsonLanguage() {
        Language jsonLang = Language.findLanguageByID("JSON");
        if (jsonLang != null) {
            return jsonLang;
        }
        FileTypeManager fileTypeManager = FileTypeManager.getInstance();
        if (fileTypeManager != null) {
            FileType byExt = fileTypeManager.getFileTypeByExtension("json");
            if (byExt instanceof LanguageFileType languageFileType) {
                return languageFileType.getLanguage();
            }
        }
        return PlainTextLanguage.INSTANCE;
    }

    @Override
    protected @NotNull JComponent createCenterPanel() {
        JPanel panel = new JPanel(new BorderLayout(0, JBUI.scale(6)));
        JBLabel hint = new JBLabel(MybatisXBundle.message("sqlConvert.smartPaste.hint"));
        hint.setForeground(UIUtil.getContextHelpForeground());
        panel.add(hint, BorderLayout.NORTH);

        JComponent inputComponent = jsonEditorField != null
            ? jsonEditorField
            : new JBScrollPane(fallbackJsonArea);
        inputComponent.setPreferredSize(JBUI.size(540, 270));
        panel.add(inputComponent, BorderLayout.CENTER);

        liveSummaryLabel.setFont(JBUI.Fonts.smallFont());
        liveSummaryLabel.setForeground(UIUtil.getContextHelpForeground());
        panel.add(liveSummaryLabel, BorderLayout.SOUTH);
        return panel;
    }

    private void updateLiveSummary() {
        if (variableSpecs.isEmpty()) {
            liveSummaryLabel.setText("");
            return;
        }
        String text = getJsonText();
        if (text.isBlank()) {
            liveSummaryLabel.setText("");
            return;
        }
        SmartPasteParser.ParseResult parsed = SmartPasteParser.parse(text);
        if (parsed.isEmpty()) {
            liveSummaryLabel.setText(MybatisXBundle.message("sqlConvert.smartPaste.unrecognized"));
            return;
        }
        SmartPasteAligner.AlignmentResult aligned = SmartPasteAligner.align(parsed, variableSpecs, columnBindings);
        liveSummaryLabel.setText(MybatisXBundle.message(
            "sqlConvert.smartPaste.livePreview",
            parsed.entries().size(),
            aligned.matched().size(),
            aligned.unmatched().size()
        ));
    }

    @Override
    public @Nullable JComponent getPreferredFocusedComponent() {
        return jsonEditorField != null ? jsonEditorField.getFocusTarget() : fallbackJsonArea;
    }

    @Override
    protected @Nullable ValidationInfo doValidate() {
        String text = getJsonText();
        JComponent target = jsonEditorField != null ? jsonEditorField : fallbackJsonArea;
        if (text.isBlank()) {
            return new ValidationInfo(MybatisXBundle.message("sqlConvert.smartPaste.empty"), target);
        }
        SmartPasteParser.ParseResult parsed = SmartPasteParser.parse(text);
        if (parsed.isEmpty()) {
            return new ValidationInfo(MybatisXBundle.message("sqlConvert.smartPaste.unrecognized"), target);
        }
        return null;
    }

    @NotNull String getJsonText() {
        if (jsonEditorField != null) {
            return jsonEditorField.getText();
        }
        return fallbackJsonArea != null ? fallbackJsonArea.getText() : "";
    }
}
