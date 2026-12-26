package com.baomidou.plugin.idea.mybatisx.sqlconvert.ui;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.engine.MiniJsonParser;
import com.intellij.lang.Language;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.editor.EditorSettings;
import com.intellij.openapi.editor.colors.EditorColorsManager;
import com.intellij.openapi.editor.colors.EditorColorsScheme;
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
import java.util.Map;

/**
 * Lightweight modal dialog allowing users to paste a JSON object to bulk-populate
 * SQL conversion variables. Uses IntelliJ's native {@link LanguageTextField} so the
 * JSON language plugin provides syntax highlighting, semantic property-key coloring,
 * live syntax/inspection diagnostics, error stripe markers, and editor features.
 */
final class JsonVariableImportDialog extends DialogWrapper {

    private final @Nullable LanguageTextField jsonEditorField;
    private final @Nullable JBTextArea fallbackJsonArea;

    JsonVariableImportDialog(@Nullable Project project, @NotNull String initialTemplate) {
        super(project, true);
        setTitle(MybatisXBundle.message("sqlConvert.jsonImport.title"));
        setOKButtonText(MybatisXBundle.message("sqlConvert.jsonImport.apply"));
        setCancelButtonText(MybatisXBundle.message("common.button.cancel"));
        String normalized = StringUtil.convertLineSeparators(initialTemplate);
        LanguageTextField createdField = createJsonEditorField(project, normalized);
        if (createdField != null) {
            this.jsonEditorField = createdField;
            this.fallbackJsonArea = null;
        } else {
            this.jsonEditorField = null;
            this.fallbackJsonArea = new JBTextArea(12, 54);
            this.fallbackJsonArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, UIUtil.getLabelFont().getSize()));
            this.fallbackJsonArea.setText(normalized);
            this.fallbackJsonArea.setCaretPosition(0);
        }
        init();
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
        JBLabel hint = new JBLabel(MybatisXBundle.message("sqlConvert.jsonImport.hint"));
        hint.setForeground(UIUtil.getContextHelpForeground());
        panel.add(hint, BorderLayout.NORTH);

        JComponent inputComponent = jsonEditorField != null
            ? jsonEditorField
            : new JBScrollPane(fallbackJsonArea);
        inputComponent.setPreferredSize(JBUI.size(520, 260));
        panel.add(inputComponent, BorderLayout.CENTER);
        return panel;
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
            return new ValidationInfo(MybatisXBundle.message("sqlConvert.jsonImport.empty"), target);
        }
        try {
            Object parsed = MiniJsonParser.parse(text);
            if (!(parsed instanceof Map<?, ?>)) {
                return new ValidationInfo(MybatisXBundle.message("sqlConvert.jsonImport.objectRequired"), target);
            }
        } catch (MiniJsonParser.JsonParseException ex) {
            return new ValidationInfo(MybatisXBundle.message("sqlConvert.jsonImport.invalid", ex.getMessage()), target);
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
