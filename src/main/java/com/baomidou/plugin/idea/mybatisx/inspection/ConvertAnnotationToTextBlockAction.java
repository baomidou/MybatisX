package com.baomidou.plugin.idea.mybatisx.inspection;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.inspection.MapperAnnotationTextBlockInspection.BatchConvertResult;
import com.baomidou.plugin.idea.mybatisx.inspection.MapperAnnotationTextBlockInspection.ScanResult;
import com.intellij.notification.NotificationGroupManager;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.LangDataKeys;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ModuleRootManager;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaFile;
import org.jetbrains.annotations.NotNull;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Converts MyBatis statement annotations ({@code @Select}, {@code @Insert}, {@code @Update}, {@code @Delete})
 * to Java Text Blocks ({@code """..."""}) for the current Java file or selected folders/files/modules.
 */
public class ConvertAnnotationToTextBlockAction extends AnAction {

    public static final String ACTION_ID = "mybatisx.convertAnnotationToTextBlock";
    private static final String NOTIFICATION_GROUP_ID = "MybatisX Notification";

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.BGT;
    }

    @Override
    public void update(@NotNull AnActionEvent e) {
        e.getPresentation().setText(MybatisXBundle.message("action.mybatisx.convertAnnotationToTextBlock.text"));
        e.getPresentation().setDescription(MybatisXBundle.message("action.mybatisx.convertAnnotationToTextBlock.description"));

        Project project = e.getProject();
        if (project == null) {
            e.getPresentation().setEnabledAndVisible(false);
            return;
        }
        Editor editor = e.getData(CommonDataKeys.EDITOR);
        if (editor != null) {
            PsiFile psiFile = e.getData(CommonDataKeys.PSI_FILE);
            boolean visible = psiFile instanceof PsiJavaFile javaFile
                && MapperAnnotationTextBlockInspection.isModuleJdkAbove17(javaFile);
            e.getPresentation().setEnabledAndVisible(visible);
            return;
        }
        Set<VirtualFile> targets = collectTargetRoots(e);
        e.getPresentation().setEnabledAndVisible(!targets.isEmpty());
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent e) {
        Project project = e.getProject();
        if (project == null) {
            return;
        }
        Editor editor = e.getData(CommonDataKeys.EDITOR);
        if (editor != null) {
            PsiDocumentManager docManager = PsiDocumentManager.getInstance(project);
            if (docManager.isUncommited(editor.getDocument())) {
                docManager.commitDocument(editor.getDocument());
            }
            PsiFile psiFile = docManager.getPsiFile(editor.getDocument());
            if (!(psiFile instanceof PsiJavaFile javaFile)) {
                return;
            }
            if (!MapperAnnotationTextBlockInspection.isModuleJdkAbove17(javaFile)) {
                notify(project, MybatisXBundle.message("mapperAnnotation.textBlock.notify.jdkTooLow"), NotificationType.INFORMATION);
                return;
            }
            int converted = MapperAnnotationTextBlockInspection.convertFile(project, javaFile);
            if (converted > 0) {
                notify(project, MybatisXBundle.message("mapperAnnotation.textBlock.notify.fileDone", converted), NotificationType.INFORMATION);
            } else {
                notify(project, MybatisXBundle.message("mapperAnnotation.textBlock.notify.noneFound"), NotificationType.INFORMATION);
            }
            return;
        }

        Set<VirtualFile> roots = collectTargetRoots(e);
        if (roots.isEmpty()) {
            return;
        }

        // Single Java file in Project View: convert directly with notification (no unnecessary dialog)
        if (roots.size() == 1) {
            VirtualFile single = roots.iterator().next();
            if (!single.isDirectory() && "java".equalsIgnoreCase(single.getExtension())) {
                BatchConvertResult result = MapperAnnotationTextBlockInspection.convertFiles(project, List.of(single));
                notifyBatchResult(project, result);
                return;
            }
        }

        ScanResult scanResult = ProgressManager.getInstance().runProcessWithProgressSynchronously(
            () -> ReadAction.compute(() -> MapperAnnotationTextBlockInspection.scanTargets(
                project, roots, ProgressManager.getInstance().getProgressIndicator()
            )),
            MybatisXBundle.message("mapperAnnotation.textBlock.progress.scanning"),
            true,
            project
        );

        if (scanResult == null) {
            return;
        }
        if (scanResult.entries().isEmpty()) {
            String message = scanResult.skippedJdkFiles() > 0
                ? MybatisXBundle.message("mapperAnnotation.textBlock.notify.noneFoundWithSkip", scanResult.skippedJdkFiles())
                : MybatisXBundle.message("mapperAnnotation.textBlock.notify.noneFound");
            notify(project, message, NotificationType.INFORMATION);
            return;
        }

        ConvertAnnotationToTextBlockDialog dialog = new ConvertAnnotationToTextBlockDialog(project, scanResult);
        if (!dialog.showAndGet()) {
            return;
        }
        List<VirtualFile> selectedFiles = dialog.getSelectedFiles();
        if (selectedFiles.isEmpty()) {
            return;
        }
        BatchConvertResult result = MapperAnnotationTextBlockInspection.convertFiles(project, selectedFiles);
        notifyBatchResult(project, result);
    }

    private static @NotNull Set<VirtualFile> collectTargetRoots(@NotNull AnActionEvent e) {
        Set<VirtualFile> roots = new LinkedHashSet<>();
        VirtualFile[] files = e.getData(CommonDataKeys.VIRTUAL_FILE_ARRAY);
        if (files != null) {
            for (VirtualFile vf : files) {
                if (vf != null && vf.isValid() && (vf.isDirectory() || "java".equalsIgnoreCase(vf.getExtension()))) {
                    roots.add(vf);
                }
            }
        }
        if (roots.isEmpty()) {
            VirtualFile single = e.getData(CommonDataKeys.VIRTUAL_FILE);
            if (single != null && single.isValid() && (single.isDirectory() || "java".equalsIgnoreCase(single.getExtension()))) {
                roots.add(single);
            }
        }
        Module module = e.getData(LangDataKeys.MODULE_CONTEXT);
        if (module != null) {
            roots.addAll(Arrays.asList(ModuleRootManager.getInstance(module).getSourceRoots(false)));
        }
        return roots;
    }

    private static void notifyBatchResult(@NotNull Project project, @NotNull BatchConvertResult result) {
        if (result.convertedAnnotations() > 0) {
            String message = result.skippedJdkFiles() > 0
                ? MybatisXBundle.message(
                    "mapperAnnotation.textBlock.notify.batchDoneWithSkip",
                    result.convertedFiles(),
                    result.convertedAnnotations(),
                    result.skippedJdkFiles()
                )
                : MybatisXBundle.message(
                    "mapperAnnotation.textBlock.notify.batchDone",
                    result.convertedFiles(),
                    result.convertedAnnotations()
                );
            notify(project, message, NotificationType.INFORMATION);
        } else {
            String message = result.skippedJdkFiles() > 0
                ? MybatisXBundle.message("mapperAnnotation.textBlock.notify.noneFoundWithSkip", result.skippedJdkFiles())
                : MybatisXBundle.message("mapperAnnotation.textBlock.notify.noneFound");
            notify(project, message, NotificationType.INFORMATION);
        }
    }

    private static void notify(@NotNull Project project, @NotNull String content, @NotNull NotificationType type) {
        NotificationGroupManager.getInstance()
            .getNotificationGroup(NOTIFICATION_GROUP_ID)
            .createNotification(
                MybatisXBundle.message("mapperAnnotation.textBlock.notify.title"),
                content,
                type
            )
            .notify(project);
    }
}
