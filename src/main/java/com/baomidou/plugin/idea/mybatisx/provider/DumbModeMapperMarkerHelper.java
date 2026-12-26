package com.baomidou.plugin.idea.mybatisx.provider;

import com.baomidou.plugin.idea.mybatisx.index.MapperQuickLinkCache;
import com.baomidou.plugin.idea.mybatisx.index.MybatisMapperXmlScanner;
import com.baomidou.plugin.idea.mybatisx.util.Icons;
import com.intellij.codeInsight.daemon.LineMarkerInfo;
import com.intellij.openapi.editor.markup.GutterIconRenderer;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.openapi.ui.popup.PopupStep;
import com.intellij.openapi.ui.popup.util.BaseListPopupStep;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.xml.XmlToken;
import com.intellij.ui.awt.RelativePoint;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.*;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;

/**
 * Dumb Mode（项目启动/切换分支/依赖刷新建索引期）下的轻量跳转小鸟构建器。
 * <p>
 * 仅依赖 VFS 与 {@link MapperQuickLinkCache} 热缓存 + {@link MybatisMapperXmlScanner} 文本核验，
 * 全程零索引访问（绝不抛出 {@code IndexNotReadyException}），且严格校验目标文本匹配以保证零误报。
 * 建索引完成后由权威索引与 PSI 无缝接管。
 */
public final class DumbModeMapperMarkerHelper {

    private DumbModeMapperMarkerHelper() {
    }

    private record DumbJumpTarget(@NotNull VirtualFile file, int offset, @NotNull String label) {
    }

    @Nullable
    public static LineMarkerInfo<PsiElement> createJavaOrKotlinClassMarker(@NotNull PsiElement leafAnchor,
                                                                           @NotNull String canonicalNamespace) {
        if (canonicalNamespace.isEmpty()) {
            return null;
        }
        Project project = leafAnchor.getProject();
        MapperQuickLinkCache cache = MapperQuickLinkCache.getInstance(project);
        if (cache == null) {
            return null;
        }
        PsiFile containingFile = leafAnchor.getContainingFile();
        VirtualFile sourceFile = containingFile != null ? containingFile.getVirtualFile() : null;
        List<VirtualFile> candidates = cache.findCandidateXmlFilesInDumbMode(canonicalNamespace, sourceFile);
        if (candidates.isEmpty()) {
            return null;
        }
        List<DumbJumpTarget> targets = new ArrayList<>(candidates.size());
        for (VirtualFile xmlFile : candidates) {
            ProgressManager.checkCanceled();
            CharSequence text = MapperQuickLinkCache.loadFileText(xmlFile);
            if (text == null) {
                continue;
            }
            MybatisMapperXmlScanner.ScanResult scanned = MybatisMapperXmlScanner.scan(text);
            if (scanned != null && canonicalNamespace.equals(scanned.getCanonicalNamespace())) {
                targets.add(new DumbJumpTarget(xmlFile, Math.max(0, scanned.getMapperTagOffset()), xmlFile.getName()));
            }
        }
        if (targets.isEmpty()) {
            return null;
        }
        return createMarker(
            leafAnchor,
            Icons.MAPPER_LINE_MARKER_ICON,
            "Navigation to target in mapper xml",
            "MyBatisX Mapper navigation",
            targets
        );
    }

    @Nullable
    public static LineMarkerInfo<PsiElement> createJavaOrKotlinMethodMarker(@NotNull PsiElement leafAnchor,
                                                                            @NotNull String canonicalNamespace,
                                                                            @NotNull String methodName) {
        if (canonicalNamespace.isEmpty() || methodName.isEmpty()) {
            return null;
        }
        Project project = leafAnchor.getProject();
        MapperQuickLinkCache cache = MapperQuickLinkCache.getInstance(project);
        if (cache == null) {
            return null;
        }
        PsiFile containingFile = leafAnchor.getContainingFile();
        VirtualFile sourceFile = containingFile != null ? containingFile.getVirtualFile() : null;
        List<VirtualFile> candidates = cache.findCandidateXmlFilesInDumbMode(canonicalNamespace, sourceFile);
        if (candidates.isEmpty()) {
            return null;
        }
        List<DumbJumpTarget> targets = new ArrayList<>(candidates.size());
        for (VirtualFile xmlFile : candidates) {
            ProgressManager.checkCanceled();
            CharSequence text = MapperQuickLinkCache.loadFileText(xmlFile);
            if (text == null) {
                continue;
            }
            MybatisMapperXmlScanner.ScanResult scanned = MybatisMapperXmlScanner.scan(text);
            if (scanned != null
                && canonicalNamespace.equals(scanned.getCanonicalNamespace())
                && scanned.getStatementIds().contains(methodName)) {
                int offset = MybatisMapperXmlScanner.findStatementTagOffset(text, methodName);
                if (offset >= 0) {
                    targets.add(new DumbJumpTarget(xmlFile, offset, xmlFile.getName() + " (" + methodName + ")"));
                }
            }
        }
        if (targets.isEmpty()) {
            return null;
        }
        return createMarker(
            leafAnchor,
            Icons.MAPPER_LINE_MARKER_ICON,
            "Navigation to target in mapper xml",
            "MyBatisX Mapper method navigation",
            targets
        );
    }

    @Nullable
    public static LineMarkerInfo<PsiElement> createXmlMapperMarker(@NotNull XmlToken leafAnchor,
                                                                   @NotNull String canonicalNamespace) {
        if (canonicalNamespace.isEmpty()) {
            return null;
        }
        Project project = leafAnchor.getProject();
        MapperQuickLinkCache cache = MapperQuickLinkCache.getInstance(project);
        if (cache == null) {
            return null;
        }
        PsiFile containingFile = leafAnchor.getContainingFile();
        VirtualFile xmlFile = containingFile != null ? containingFile.getVirtualFile() : null;
        List<VirtualFile> candidates = cache.findCandidateSourceFilesInDumbMode(canonicalNamespace, xmlFile);
        if (candidates.isEmpty()) {
            return null;
        }
        String simpleName = MapperQuickLinkCache.extractSimpleName(canonicalNamespace);
        List<DumbJumpTarget> targets = new ArrayList<>(candidates.size());
        for (VirtualFile srcFile : candidates) {
            ProgressManager.checkCanceled();
            CharSequence text = MapperQuickLinkCache.loadFileText(srcFile);
            if (text == null) {
                continue;
            }
            int offset = MybatisMapperXmlScanner.findJavaOrKotlinTypeOffset(text, simpleName);
            if (offset >= 0) {
                targets.add(new DumbJumpTarget(srcFile, offset, canonicalNamespace));
            }
        }
        if (targets.isEmpty()) {
            return null;
        }
        return createMarker(
            leafAnchor,
            Icons.STATEMENT_LINE_MARKER_ICON,
            "Data access object found - " + canonicalNamespace,
            "MyBatisX Statement navigation",
            targets
        );
    }

    @Nullable
    public static LineMarkerInfo<PsiElement> createXmlStatementMarker(@NotNull XmlToken leafAnchor,
                                                                      @NotNull String canonicalNamespace,
                                                                      @NotNull String statementId) {
        if (canonicalNamespace.isEmpty() || statementId.isEmpty()) {
            return null;
        }
        Project project = leafAnchor.getProject();
        MapperQuickLinkCache cache = MapperQuickLinkCache.getInstance(project);
        if (cache == null) {
            return null;
        }
        PsiFile containingFile = leafAnchor.getContainingFile();
        VirtualFile xmlFile = containingFile != null ? containingFile.getVirtualFile() : null;
        List<VirtualFile> candidates = cache.findCandidateSourceFilesInDumbMode(canonicalNamespace, xmlFile);
        if (candidates.isEmpty()) {
            return null;
        }
        String simpleName = MapperQuickLinkCache.extractSimpleName(canonicalNamespace);
        List<DumbJumpTarget> targets = new ArrayList<>(candidates.size());
        for (VirtualFile srcFile : candidates) {
            ProgressManager.checkCanceled();
            CharSequence text = MapperQuickLinkCache.loadFileText(srcFile);
            if (text == null) {
                continue;
            }
            if (MybatisMapperXmlScanner.findJavaOrKotlinTypeOffset(text, simpleName) < 0) {
                continue;
            }
            int methodOffset = MybatisMapperXmlScanner.findJavaOrKotlinMethodOffset(text, statementId);
            if (methodOffset >= 0) {
                targets.add(new DumbJumpTarget(srcFile, methodOffset, simpleName + "#" + statementId));
            }
        }
        if (targets.isEmpty()) {
            return null;
        }
        return createMarker(
            leafAnchor,
            Icons.STATEMENT_LINE_MARKER_ICON,
            "Data access object found - " + simpleName + "#" + statementId,
            "MyBatisX Statement method navigation",
            targets
        );
    }

    @NotNull
    private static LineMarkerInfo<PsiElement> createMarker(@NotNull PsiElement leafAnchor,
                                                           @NotNull Icon icon,
                                                           @NotNull String tooltip,
                                                           @NotNull String accessibleName,
                                                           @NotNull List<DumbJumpTarget> targets) {
        return new LineMarkerInfo<>(
            leafAnchor,
            leafAnchor.getTextRange(),
            icon,
            element -> tooltip,
            (mouseEvent, elt) -> navigateToTargets(elt.getProject(), mouseEvent, targets, icon),
            GutterIconRenderer.Alignment.CENTER,
            () -> accessibleName
        );
    }

    private static void navigateToTargets(@NotNull Project project,
                                          @Nullable MouseEvent mouseEvent,
                                          @NotNull List<DumbJumpTarget> targets,
                                          @NotNull Icon icon) {
        if (project.isDisposed() || targets.isEmpty()) {
            return;
        }
        List<DumbJumpTarget> validTargets = new ArrayList<>(targets.size());
        for (DumbJumpTarget target : targets) {
            if (target.file().isValid()) {
                validTargets.add(target);
            }
        }
        if (validTargets.isEmpty()) {
            return;
        }
        if (validTargets.size() == 1) {
            DumbJumpTarget single = validTargets.get(0);
            new OpenFileDescriptor(project, single.file(), single.offset()).navigate(true);
            return;
        }
        BaseListPopupStep<DumbJumpTarget> step = new BaseListPopupStep<>("Choose Navigation Target", validTargets) {
            @Override
            public @NotNull String getTextFor(DumbJumpTarget value) {
                return value.label();
            }

            @Override
            public Icon getIconFor(DumbJumpTarget value) {
                return icon;
            }

            @Override
            public @Nullable PopupStep<?> onChosen(DumbJumpTarget selectedValue, boolean finalChoice) {
                if (selectedValue != null && selectedValue.file().isValid()) {
                    new OpenFileDescriptor(project, selectedValue.file(), selectedValue.offset()).navigate(true);
                }
                return FINAL_CHOICE;
            }
        };
        if (mouseEvent != null) {
            JBPopupFactory.getInstance().createListPopup(step).show(new RelativePoint(mouseEvent));
        } else {
            JBPopupFactory.getInstance().createListPopup(step).showInFocusCenter();
        }
    }
}
