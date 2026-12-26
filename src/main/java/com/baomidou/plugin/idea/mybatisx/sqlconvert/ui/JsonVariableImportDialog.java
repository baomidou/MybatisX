package com.baomidou.plugin.idea.mybatisx.sqlconvert.ui;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.engine.MiniJsonParser;
import com.intellij.lang.Language;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.editor.EditorSettings;
import com.intellij.openapi.editor.colors.EditorColorsManager;
import com.intellij.openapi.editor.ex.EditorEx;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.fileTypes.FileTypeManager;
import com.intellij.openapi.fileTypes.FileTypes;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiFileFactory;
import com.intellij.ui.JBColor;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextArea;
import com.intellij.util.LocalTimeCounter;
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
 * SQL conversion variables.
 */
final class JsonVariableImportDialog extends DialogWrapper {

    private final @Nullable Project project;
    private final @Nullable EditorEx jsonEditor;
    private final @Nullable JBTextArea fallbackJsonArea;

    JsonVariableImportDialog(@Nullable Project project, @NotNull String initialTemplate) {
        super(project, true);
        this.project = project;
        setTitle(MybatisXBundle.message("sqlConvert.jsonImport.title"));
        setOKButtonText(MybatisXBundle.message("sqlConvert.jsonImport.apply"));
        setCancelButtonText(MybatisXBundle.message("common.button.cancel"));
        String normalized = StringUtil.convertLineSeparators(initialTemplate);
        EditorEx createdEditor = createJsonEditor(normalized);
        if (createdEditor != null) {
            this.jsonEditor = createdEditor;
            this.fallbackJsonArea = null;
        } else {
            this.jsonEditor = null;
            this.fallbackJsonArea = new JBTextArea(12, 54);
            this.fallbackJsonArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, UIUtil.getLabelFont().getSize()));
            this.fallbackJsonArea.setText(normalized);
            this.fallbackJsonArea.setCaretPosition(0);
        }
        init();
    }

    private @Nullable EditorEx createJsonEditor(@NotNull String initialText) {
        EditorFactory factory = EditorFactory.getInstance();
        if (factory == null) {
            return null;
        }
        FileType fileType = resolveJsonFileType();
        Document doc = null;
        if (project != null) {
            PsiFileFactory psiFileFactory = PsiFileFactory.getInstance(project);
            if (psiFileFactory != null) {
                PsiFile psiFile = psiFileFactory.createFileFromText(
                    "variables.json",
                    fileType,
                    initialText,
                    LocalTimeCounter.currentTime(),
                    true
                );
                doc = PsiDocumentManager.getInstance(project).getDocument(psiFile);
            }
        }
        if (doc == null) {
            doc = factory.createDocument(initialText);
        }
        EditorEx editor = (EditorEx) factory.createEditor(doc, project, fileType, false);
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
        editor.setColorsScheme(EditorColorsManager.getInstance().getGlobalScheme());
        editor.setHorizontalScrollbarVisible(true);
        editor.setVerticalScrollbarVisible(true);
        editor.getCaretModel().moveToOffset(0);
        return editor;
    }

    private static @NotNull FileType resolveJsonFileType() {
        Language jsonLang = Language.findLanguageByID("JSON");
        if (jsonLang != null && jsonLang.getAssociatedFileType() != null) {
            return jsonLang.getAssociatedFileType();
        }
        FileType byExt = FileTypeManager.getInstance().getFileTypeByExtension("json");
        if (byExt != FileTypes.UNKNOWN && byExt != FileTypes.PLAIN_TEXT) {
            return byExt;
        }
        return FileTypes.PLAIN_TEXT;
    }

    @Override
    protected @NotNull JComponent createCenterPanel() {
        JPanel panel = new JPanel(new BorderLayout(0, JBUI.scale(6)));
        JBLabel hint = new JBLabel(MybatisXBundle.message("sqlConvert.jsonImport.hint"));
        hint.setForeground(UIUtil.getContextHelpForeground());
        panel.add(hint, BorderLayout.NORTH);

        JComponent inputComponent;
        if (jsonEditor != null) {
            inputComponent = jsonEditor.getComponent();
            inputComponent.setBorder(JBUI.Borders.customLine(JBColor.border()));
        } else {
            inputComponent = new JBScrollPane(fallbackJsonArea);
        }
        inputComponent.setPreferredSize(JBUI.size(520, 260));
        panel.add(inputComponent, BorderLayout.CENTER);
        return panel;
    }

    @Override
    public @Nullable JComponent getPreferredFocusedComponent() {
        return jsonEditor != null ? jsonEditor.getContentComponent() : fallbackJsonArea;
    }

    @Override
    protected @Nullable ValidationInfo doValidate() {
        String text = getJsonText();
        JComponent target = getPreferredFocusedComponent();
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

    @Override
    protected void dispose() {
        if (jsonEditor != null && !jsonEditor.isDisposed()) {
            EditorFactory.getInstance().releaseEditor(jsonEditor);
        }
        super.dispose();
    }

    @NotNull String getJsonText() {
        if (jsonEditor != null) {
            return jsonEditor.getDocument().getText();
        }
        return fallbackJsonArea != null ? fallbackJsonArea.getText() : "";
    }
}
