package com.baomidou.plugin.idea.mybatisx.format.action;

import com.baomidou.plugin.idea.mybatisx.format.SqlFormatterFacade;
import com.baomidou.plugin.idea.mybatisx.format.SqlFormatterProjectResolver;
import com.baomidou.plugin.idea.mybatisx.format.SqlFormatterProjectResolver.ResolveResult;
import com.baomidou.plugin.idea.mybatisx.format.engine.FormatResult;
import com.baomidou.plugin.idea.mybatisx.format.ide.EditorViewportWidthResolver;
import com.baomidou.plugin.idea.mybatisx.format.ide.MybatisSqlPostFormatProcessor;
import com.baomidou.plugin.idea.mybatisx.format.mybatis.MybatisXmlScanner;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings;
import com.baomidou.plugin.idea.mybatisx.util.DomUtils;
import com.intellij.application.options.CodeStyle;
import com.intellij.notification.NotificationGroup;
import com.intellij.notification.NotificationGroupManager;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.SelectionModel;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiFile;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlTag;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Formats SQL files, MyBatis Mapper XML files, or selected SQL text using global MybatisX
 * settings merged with project-level {@code .sqlformat} overrides.
 */
public class FormatSqlAction extends AnAction {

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
        if (project == null || !settings.isSqlFormatterEnabled() || !settings.isShowFormatSqlAction()) {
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
        if (project == null || !settings.isSqlFormatterEnabled() || !settings.isShowFormatSqlAction()) {
            return;
        }
        Editor editor = e.getData(CommonDataKeys.EDITOR);
        VirtualFile activeFile = e.getData(CommonDataKeys.VIRTUAL_FILE);

        if (editor != null && editor.getSelectionModel().hasSelection()) {
            formatEditorSelection(project, editor, activeFile);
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
            notifyWarnings(project, allWarnings);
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

    private void formatSelectedMapperStatements(Project project,
                                                Editor editor,
                                                Document document,
                                                XmlFile xmlFile,
                                                VirtualFile file,
                                                SelectionModel selection) {
        XmlTag root = xmlFile.getRootTag();
        if (root == null) {
            return;
        }
        int selStart = selection.getSelectionStart();
        int selEnd = selection.getSelectionEnd();
        List<XmlTag> targetTags = new ArrayList<>();
        for (XmlTag tag : root.getSubTags()) {
            String name = tag.getName().toLowerCase(Locale.ROOT);
            if (!MybatisXmlScanner.STATEMENT_TAGS.contains(name)) {
                continue;
            }
            TextRange tagRange = tag.getTextRange();
            boolean overlaps = selStart < selEnd
                ? (Math.max(selStart, tagRange.getStartOffset()) < Math.min(selEnd, tagRange.getEndOffset()))
                : tagRange.containsOffset(selStart);
            if (overlaps) {
                targetTags.add(tag);
            }
        }
        if (targetTags.isEmpty()) {
            return;
        }

        ResolveResult resolved = SqlFormatterProjectResolver.resolve(project, file);
        SqlFormatterFacade facade = resolved.getFacade();
        Integer adaptiveInsertWidth = EditorViewportWidthResolver.resolveColumns(editor);

        List<String> allWarnings = new ArrayList<>(resolved.getWarnings());
        List<TagReplacement> replacements = new ArrayList<>();
        for (XmlTag tag : targetTags) {
            TextRange tagRange = tag.getTextRange();
            String original = tag.getText();
            String leadingIndent = MybatisSqlPostFormatProcessor.lineIndentAt(document, tagRange.getStartOffset());
            FormatResult formatted = facade.formatMapperStatement(original, leadingIndent, adaptiveInsertWidth);
            allWarnings.addAll(formatted.getWarnings());
            if (!formatted.isSkipped() && !original.equals(formatted.getFormattedText())) {
                replacements.add(new TagReplacement(tagRange.getStartOffset(), tagRange.getEndOffset(), formatted.getFormattedText()));
            }
        }
        if (!allWarnings.isEmpty()) {
            notifyWarnings(project, allWarnings);
        }
        if (replacements.isEmpty()) {
            return;
        }
        replacements.sort(Comparator.comparingInt(TagReplacement::start).reversed());
        WriteCommandAction.runWriteCommandAction(
            project,
            MybatisXBundle.message("action.mybatisx.formatSql.command.selection"),
            null,
            () -> {
                for (TagReplacement r : replacements) {
                    document.replaceString(r.start(), r.end(), r.text());
                }
            }
        );
    }

    private record TagReplacement(int start, int end, String text) {
    }

    private void formatDocument(Project project, Document document, VirtualFile file) {
        String lowerName = file.getName().toLowerCase(Locale.ROOT);
        ResolveResult resolved = SqlFormatterProjectResolver.resolve(project, file);
        if (lowerName.endsWith(".java") || lowerName.endsWith(".kt")) {
            if (!resolved.getWarnings().isEmpty()) {
                notifyWarnings(project, resolved.getWarnings());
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
            notifyWarnings(project, allWarnings);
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

    private static void notifyWarnings(Project project, List<String> warnings) {
        NotificationGroup group = NotificationGroupManager.getInstance().getNotificationGroup("MybatisX Notification");
        if (group != null && !warnings.isEmpty()) {
            group.createNotification(
                MybatisXBundle.message("action.mybatisx.formatSql.notificationTitle"),
                String.join("\n", warnings),
                NotificationType.WARNING
            ).notify(project);
        }
    }
}
