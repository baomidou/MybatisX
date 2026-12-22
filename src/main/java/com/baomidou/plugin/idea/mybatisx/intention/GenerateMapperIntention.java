package com.baomidou.plugin.idea.mybatisx.intention;

import com.baomidou.plugin.idea.mybatisx.model.MapperNamespace;

import com.baomidou.plugin.idea.mybatisx.service.EditorService;
import com.baomidou.plugin.idea.mybatisx.system.template.MybatisFileTemplateDescriptorFactory;
import com.baomidou.plugin.idea.mybatisx.ui.ClickableListener;
import com.baomidou.plugin.idea.mybatisx.ui.ListSelectionListener;
import com.baomidou.plugin.idea.mybatisx.ui.UiComponentFacade;
import com.baomidou.plugin.idea.mybatisx.util.CollectionUtils;
import com.baomidou.plugin.idea.mybatisx.util.MapperUtils;
import com.google.common.collect.Lists;
import com.google.common.collect.Maps;
import com.intellij.codeInsight.hint.HintManager;
import com.intellij.openapi.application.Application;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.module.ModuleUtil;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectUtil;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.*;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.util.IncorrectOperationException;
import org.jetbrains.annotations.NotNull;

import java.io.File;
import java.util.*;

/**
 * The type Generate mapper intention.
 *
 * @author yanglin
 */
public class GenerateMapperIntention extends GenericIntention {

    /**
     * Instantiates a new Generate mapper intention.
     */
    public GenerateMapperIntention() {
        super(GenerateMapperChooser.INSTANCE);
    }

    @NotNull
    @Override
    public String getText() {
        return "[MybatisX] Generate mapper of xml";
    }

    @Override
    public boolean startInWriteAction() {
        return false;
    }

    @Override
    public void invoke(@NotNull final Project project, final Editor editor, PsiFile file) throws IncorrectOperationException {
        PsiElement element = file.findElementAt(editor.getCaretModel().getOffset());
        PsiClass clazz = PsiTreeUtil.getParentOfType(element, PsiClass.class);
        if (clazz != null) {
            invokeForClass(project, editor, clazz);
        }
    }

    /**
     * Trigger Mapper XML file generation for the given Java or Kotlin light {@link PsiClass}.
     *
     * @param project the current project
     * @param editor  the active editor
     * @param clazz   the target mapper interface
     */
    public static void invokeForClass(@NotNull Project project, Editor editor, @NotNull PsiClass clazz) {
        Collection<PsiDirectory> directories = MapperUtils.findMapperDirectories(project);
        if (CollectionUtils.isEmpty(directories)) {
            handleChooseNewFolder(project, editor, clazz);
        } else {
            handleMultiDirectories(project, editor, clazz, directories);
        }
    }

    private static void handleMultiDirectories(Project project,
                                               final Editor editor,
                                               final PsiClass clazz,
                                               Collection<PsiDirectory> directories) {
        final Map<String, PsiDirectory> pathMap = getPathMap(directories);
        final ArrayList<String> keys = Lists.newArrayList(pathMap.keySet());
        ListSelectionListener popupListener = new ListSelectionListener() {
            @Override
            public void selected(int index) {
                processGenerate(project, editor, clazz, pathMap.get(keys.get(index)));
            }

            @Override
            public boolean isWriteAction() {
                return true;
            }
        };
        UiComponentFacade uiComponentFacade = UiComponentFacade.getInstance(project);
        uiComponentFacade.showListPopupWithSingleClickable("Choose folder",
            popupListener,
            "Choose another",
            getChooseFolderListener(editor, clazz),
            getPathTextForShown(project, keys, pathMap));
    }

    private static ClickableListener getChooseFolderListener(final Editor editor, final PsiClass clazz) {
        final Project project = clazz.getProject();
        return new ClickableListener() {
            @Override
            public void clicked() {
                handleChooseNewFolder(project, editor, clazz);
            }

            @Override
            public boolean isWriteAction() {
                return false;
            }
        };
    }

    private static void handleChooseNewFolder(Project project, Editor editor, PsiClass clazz) {
        UiComponentFacade uiComponentFacade = UiComponentFacade.getInstance(project);
        VirtualFile baseDir = ProjectUtil.guessProjectDir(project);
        uiComponentFacade.showSingleFolderSelectionDialog("Select target folder", baseDir, new VirtualFile[]{baseDir}, vf -> {
            if (null == vf) {
                return;
            }
            final PsiDirectory directory = PsiManager.getInstance(project).findDirectory(vf);
            final Application application = ApplicationManager.getApplication();
            if (application.isWriteAccessAllowed()) {
                processGenerate(project, editor, clazz, directory);
            } else {
                application.runWriteAction(() -> processGenerate(project, editor, clazz, directory));
            }
        });
    }

    private static String[] getPathTextForShown(Project project, List<String> paths, final Map<String, PsiDirectory> pathMap) {
        Collections.sort(paths);
        final String projectBasePath = project.getBasePath();

        return paths.stream().map(input -> {
            String relativePath = FileUtil.getRelativePath(projectBasePath, input, File.separatorChar);
            Module module = ModuleUtil.findModuleForPsiElement(pathMap.get(input));
            return null == module ? relativePath : ("[" + module.getName() + "] " + relativePath);
        }).toArray(String[]::new);
    }

    private static Map<String, PsiDirectory> getPathMap(Collection<PsiDirectory> directories) {
        Map<String, PsiDirectory> result = Maps.newHashMap();
        for (PsiDirectory directory : directories) {
            String presentableUrl = directory.getVirtualFile().getPresentableUrl();
            result.put(presentableUrl, directory);
        }
        return result;
    }

    private static void processGenerate(Project project, Editor editor, PsiClass mapperClass, PsiDirectory directory) {
        if (null == directory) {
            return;
        }
        if (!directory.isWritable()) {
            HintManager.getInstance().showErrorHint(editor, "Target directory is not writable");
            return;
        }
        try {
            Properties properties = new Properties();
            properties.setProperty("NAMESPACE", MapperNamespace.fromPsiClass(mapperClass).getJvmName());

            PsiElement psiFile = MapperUtils.createMapperFromFileTemplate(
                MybatisFileTemplateDescriptorFactory.MYBATIS_MAPPER_XML_TEMPLATE,
                Objects.requireNonNull(mapperClass.getName()),
                directory,
                properties,
                project);
            if (psiFile != null) {
                EditorService.getInstance(mapperClass.getProject()).scrollTo(psiFile, 0);
            }
        } catch (Exception e) {
            HintManager.getInstance().showErrorHint(editor, "Failed: " + e.getCause());
        }
    }

}
