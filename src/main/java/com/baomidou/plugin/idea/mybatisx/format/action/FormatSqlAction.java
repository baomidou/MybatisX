package com.baomidou.plugin.idea.mybatisx.format.action;

import com.baomidou.plugin.idea.mybatisx.format.SqlFormatterFacade;
import com.baomidou.plugin.idea.mybatisx.format.SqlFormatterProjectResolver;
import com.baomidou.plugin.idea.mybatisx.format.SqlFormatterProjectResolver.ResolveResult;
import com.baomidou.plugin.idea.mybatisx.format.engine.FormatResult;
import com.baomidou.plugin.idea.mybatisx.format.ide.EditorViewportWidthResolver;
import com.baomidou.plugin.idea.mybatisx.format.ide.MapperStatementFormattingSupport;
import com.baomidou.plugin.idea.mybatisx.format.ide.MybatisSqlPostFormatProcessor;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings;
import com.baomidou.plugin.idea.mybatisx.util.DomUtils;
import com.intellij.application.options.CodeStyle;
import com.intellij.lang.injection.InjectedLanguageManager;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.IdeActions;
import com.intellij.openapi.actionSystem.Shortcut;
import com.intellij.openapi.actionSystem.ShortcutSet;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.SelectionModel;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.keymap.KeymapUtil;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiFile;
import com.intellij.psi.impl.source.tree.injected.InjectedLanguageEditorUtil;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlTag;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Formats SQL files, MyBatis Mapper XML files, or selected SQL text using global MybatisX
 * settings merged with project-level {@code .sqlformat} overrides.
 */
public class FormatSqlAction extends AnAction {

    public static final String ACTION_ID = "mybatisx.formatSql";

    /**
     * Displays this action's own keymap shortcut when explicitly configured, otherwise falls back
     * to the active {@code ReformatCode} shortcut (e.g. {@code Ctrl+Alt+L} / {@code ⌥⌘L}) so popup
     * menus show the formatting shortcut without adding a conflicting keymap binding.
     */
    private static final ShortcutSet DISPLAY_SHORTCUT_SET = () -> {
        Shortcut[] ownShortcuts = KeymapUtil.getActiveKeymapShortcuts(ACTION_ID).getShortcuts();
        if (ownShortcuts.length > 0) {
            return ownShortcuts;
        }
        return KeymapUtil.getActiveKeymapShortcuts(IdeActions.ACTION_EDITOR_REFORMAT).getShortcuts();
    };

    public FormatSqlAction() {
        super.setShortcutSet(DISPLAY_SHORTCUT_SET);
    }

    @Override
    public void setShortcutSet(@NotNull ShortcutSet shortcutSet) {
        super.setShortcutSet(DISPLAY_SHORTCUT_SET);
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.BGT;
    }

    @Override
    public void update(@NotNull AnActionEvent e) {
        e.getPresentation().setText(MybatisXBundle.message("action.mybatisx.formatSql.text"));
        e.getPresentation().setDescription(MybatisXBundle.message("action.mybatisx.formatSql.description"));
        Project project = e.getProject();
        MybatisXSettings settings = MybatisXSettings.getInstance();
        if (project == null || !settings.isSqlFormatterEnabled()) {
            e.getPresentation().setEnabledAndVisible(false);
            return;
        }
        Editor editor = e.getData(CommonDataKeys.EDITOR);
        if (editor != null && editor.getSelectionModel().hasSelection()) {
            e.getPresentation().setEnabledAndVisible(true);
            return;
        }
        VirtualFile[] files = e.getData(CommonDataKeys.VIRTUAL_FILE_ARRAY);
        if (files != null && files.length > 0) {
            for (VirtualFile file : files) {
                if (isSupportedFile(file)) {
                    e.getPresentation().setEnabledAndVisible(true);
                    return;
                }
            }
        }
        VirtualFile singleFile = e.getData(CommonDataKeys.VIRTUAL_FILE);
        e.getPresentation().setEnabledAndVisible(isSupportedFile(singleFile));
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent e) {
        Project project = e.getProject();
        MybatisXSettings settings = MybatisXSettings.getInstance();
        if (project == null || !settings.isSqlFormatterEnabled()) {
            return;
        }
        Editor rawEditor = e.getData(CommonDataKeys.EDITOR);
        Editor editor = rawEditor != null ? InjectedLanguageEditorUtil.getTopLevelEditor(rawEditor) : null;
        VirtualFile activeFile = e.getData(CommonDataKeys.VIRTUAL_FILE);
        if (activeFile == null && editor != null) {
            PsiFile psiFile = PsiDocumentManager.getInstance(project).getPsiFile(editor.getDocument());
            if (psiFile != null) {
                activeFile = psiFile.getVirtualFile();
            }
        }

        if (editor != null && editor.getSelectionModel().hasSelection()) {
            formatEditorSelection(project, editor, activeFile);
            return;
        }

        if (editor != null && settings.isReformatStatementAtCaretOnly()
            && formatMapperStatementAtCaret(project, editor, activeFile)) {
            return;
        }

        if (editor != null && activeFile != null && isSupportedFile(activeFile)) {
            formatDocument(project, editor.getDocument(), activeFile);
            return;
        }

        VirtualFile[] files = e.getData(CommonDataKeys.VIRTUAL_FILE_ARRAY);
        if (files != null) {
            for (VirtualFile file : files) {
                if (isSupportedFile(file)) {
                    Document doc = FileDocumentManager.getInstance().getDocument(file);
                    if (doc != null) {
                        formatDocument(project, doc, file);
                    }
                }
            }
        }
    }

    private void formatEditorSelection(Project project, Editor editor, VirtualFile file) {
        SelectionModel selection = editor.getSelectionModel();
        String selectedText = selection.getSelectedText();
        if (selectedText == null || selectedText.isBlank()) {
            return;
        }
        Document document = editor.getDocument();
        PsiDocumentManager documentManager = PsiDocumentManager.getInstance(project);
        if (documentManager.isUncommited(document)) {
            documentManager.commitDocument(document);
        }
        PsiFile psiFile = documentManager.getPsiFile(document);
        if (psiFile instanceof XmlFile xmlFile && DomUtils.isMybatisFile(xmlFile)) {
            formatSelectedMapperStatements(project, editor, document, xmlFile, file, selection);
            return;
        }

        ResolveResult resolved = SqlFormatterProjectResolver.resolve(project, file);
        SqlFormatterFacade facade = resolved.getFacade();
        Integer adaptiveInsertWidth = EditorViewportWidthResolver.resolveColumns(editor);
        FormatResult result = facade.formatSql(selectedText, null, adaptiveInsertWidth);

        List<String> allWarnings = new ArrayList<>(resolved.getWarnings());
        allWarnings.addAll(result.getWarnings());
        if (!allWarnings.isEmpty()) {
            MapperStatementFormattingSupport.notifyWarnings(project, allWarnings);
        }

        if (!result.isSkipped() && !selectedText.equals(result.getFormattedText())) {
            int start = selection.getSelectionStart();
            int end = selection.getSelectionEnd();
            WriteCommandAction.runWriteCommandAction(
                project,
                MybatisXBundle.message("action.mybatisx.formatSql.command.selection"),
                null,
                () -> document.replaceString(start, end, result.getFormattedText())
            );
        }
    }

    private boolean formatMapperStatementAtCaret(Project project, Editor editor, VirtualFile activeFile) {
        Document document = editor.getDocument();
        PsiDocumentManager documentManager = PsiDocumentManager.getInstance(project);
        if (documentManager.isUncommited(document)) {
            documentManager.commitDocument(document);
        }
        PsiFile psiFile = documentManager.getPsiFile(document);
        if (!(psiFile instanceof XmlFile xmlFile)
            || !DomUtils.isMybatisFile(xmlFile)
            || InjectedLanguageManager.getInstance(project).isInjectedFragment(xmlFile)) {
            return false;
        }
        List<XmlTag> targetTags = MapperStatementFormattingSupport.findStatementTagsAtCarets(xmlFile, editor);
        if (targetTags.isEmpty()) {
            return false;
        }
        VirtualFile targetFile = activeFile != null ? activeFile : xmlFile.getVirtualFile();
        MapperStatementFormattingSupport.formatStatementTags(
            project,
            editor,
            document,
            targetFile,
            targetTags,
            MybatisXBundle.message("action.mybatisx.formatSql.command.selection"),
            true
        );
        return true;
    }

    private void formatSelectedMapperStatements(Project project,
                                                Editor editor,
                                                Document document,
                                                XmlFile xmlFile,
                                                VirtualFile file,
                                                SelectionModel selection) {
        List<XmlTag> targetTags = MapperStatementFormattingSupport.findOverlappingStatementTags(
            xmlFile, selection.getSelectionStart(), selection.getSelectionEnd()
        );
        MapperStatementFormattingSupport.formatStatementTags(
            project,
            editor,
            document,
            file,
            targetTags,
            MybatisXBundle.message("action.mybatisx.formatSql.command.selection"),
            true
        );
    }

    private void formatDocument(Project project, Document document, VirtualFile file) {
        String lowerName = file.getName().toLowerCase(Locale.ROOT);
        ResolveResult resolved = SqlFormatterProjectResolver.resolve(project, file);
        if (lowerName.endsWith(".java") || lowerName.endsWith(".kt")) {
            if (!resolved.getWarnings().isEmpty()) {
                MapperStatementFormattingSupport.notifyWarnings(project, resolved.getWarnings());
            }
            PsiDocumentManager documentManager = PsiDocumentManager.getInstance(project);
            PsiFile psiFile = documentManager.getPsiFile(document);
            if (psiFile != null) {
                WriteCommandAction.runWriteCommandAction(
                    project,
                    MybatisXBundle.message("action.mybatisx.formatSql.command.document"),
                    null,
                    () -> MybatisSqlPostFormatProcessor.formatFile(psiFile, document, CodeStyle.getSettings(psiFile))
                );
            }
            return;
        }
        String original = document.getText();
        Integer adaptiveInsertWidth = EditorViewportWidthResolver.resolveColumns(project, document);
        FormatResult result = resolved.getFacade().formatContent(original, file.getName(), null, adaptiveInsertWidth);

        List<String> allWarnings = new ArrayList<>(resolved.getWarnings());
        allWarnings.addAll(result.getWarnings());
        if (!allWarnings.isEmpty()) {
            MapperStatementFormattingSupport.notifyWarnings(project, allWarnings);
        }

        if (!result.isSkipped() && !original.equals(result.getFormattedText())) {
            WriteCommandAction.runWriteCommandAction(
                project,
                MybatisXBundle.message("action.mybatisx.formatSql.command.document"),
                null,
                () -> document.setText(result.getFormattedText())
            );
        }
    }

    private static boolean isSupportedFile(VirtualFile file) {
        if (file == null || file.isDirectory()) {
            return false;
        }
        String name = file.getName().toLowerCase(Locale.ROOT);
        return name.endsWith(".sql")
            || name.endsWith(".xml")
            || name.endsWith(".java")
            || name.endsWith(".kt");
    }
}
