package com.baomidou.plugin.idea.mybatisx.format.action;

import com.baomidou.plugin.idea.mybatisx.format.SqlFormatterFacade;
import com.baomidou.plugin.idea.mybatisx.format.SqlFormatterProjectResolver;
import com.baomidou.plugin.idea.mybatisx.format.SqlFormatterProjectResolver.ResolveResult;
import com.baomidou.plugin.idea.mybatisx.format.engine.FormatResult;
import com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings;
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
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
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
        Project project = e.getProject();
        if (project == null || !MybatisXSettings.getInstance().isShowFormatSqlAction()) {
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
        if (project == null || !MybatisXSettings.getInstance().isShowFormatSqlAction()) {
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
        ResolveResult resolved = SqlFormatterProjectResolver.resolve(project, file);
        SqlFormatterFacade facade = resolved.getFacade();
        FormatResult result = facade.formatSql(selectedText);

        List<String> allWarnings = new ArrayList<>(resolved.getWarnings());
        allWarnings.addAll(result.getWarnings());
        if (!allWarnings.isEmpty()) {
            notifyWarnings(project, allWarnings);
        }

        if (!result.isSkipped() && !selectedText.equals(result.getFormattedText())) {
            int start = selection.getSelectionStart();
            int end = selection.getSelectionEnd();
            WriteCommandAction.runWriteCommandAction(project, "Format SQL Selection", null, () ->
                editor.getDocument().replaceString(start, end, result.getFormattedText())
            );
        }
    }

    private void formatDocument(Project project, Document document, VirtualFile file) {
        String original = document.getText();
        ResolveResult resolved = SqlFormatterProjectResolver.resolve(project, file);
        FormatResult result = resolved.getFacade().formatContent(original, file.getName());

        List<String> allWarnings = new ArrayList<>(resolved.getWarnings());
        allWarnings.addAll(result.getWarnings());
        if (!allWarnings.isEmpty()) {
            notifyWarnings(project, allWarnings);
        }

        if (!result.isSkipped() && !original.equals(result.getFormattedText())) {
            WriteCommandAction.runWriteCommandAction(project, "Format SQL", null, () ->
                document.setText(result.getFormattedText())
            );
        }
    }

    private static boolean isSupportedFile(VirtualFile file) {
        if (file == null || file.isDirectory()) {
            return false;
        }
        String name = file.getName().toLowerCase(Locale.ROOT);
        return name.endsWith(".sql") || name.endsWith(".xml");
    }

    private static void notifyWarnings(Project project, List<String> warnings) {
        NotificationGroup group = NotificationGroupManager.getInstance().getNotificationGroup("MybatisX Notification");
        if (group != null && !warnings.isEmpty()) {
            group.createNotification(
                "MyBatisX SQL Formatter",
                String.join("\n", warnings),
                NotificationType.WARNING
            ).notify(project);
        }
    }
}
