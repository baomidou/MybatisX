package com.baomidou.plugin.idea.mybatisx.sqlconvert.ide;

import com.baomidou.plugin.idea.mybatisx.datasource.storage.MybatisXDataSourceState;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.CallerSqlExtractor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.CallerSqlExtractor.CallerTarget;
import com.intellij.codeInsight.daemon.LineMarkerInfo;
import com.intellij.codeInsight.daemon.LineMarkerProviderDescriptor;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.editor.markup.GutterIconRenderer;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.ui.awt.RelativePoint;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.DefaultListCellRenderer;
import javax.swing.Icon;
import javax.swing.JList;
import javax.swing.ListSelectionModel;
import java.awt.Component;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Gutter "Run SQL" icon provider on caller-site MyBatis-Plus 2 / 3 {@code BaseMapper} calls,
 * custom Mapper method calls, and Service Lambda / {@code ChainWrappers} / {@code Db} terminal calls.
 * <p>
 * Runs exclusively during {@link #collectSlowLineMarkers} (zero Fast-Pass UI overhead) and merges
 * multiple runnable calls on the same document line into a single Gutter icon with a chooser popup.
 */
public class CallerRunSqlLineMarkerProvider extends LineMarkerProviderDescriptor {

    private record LineGroup(
        @NotNull PsiElement firstLeafAnchor,
        @NotNull List<CallerTarget> targets
    ) {
    }

    @Override
    public @NotNull String getName() {
        return MybatisXBundle.message("sqlConvert.callerGutter.providerName");
    }

    @Override
    public @NotNull Icon getIcon() {
        return AllIcons.Actions.Execute;
    }

    @Override
    public @Nullable LineMarkerInfo<?> getLineMarkerInfo(@NotNull PsiElement element) {
        // Defer all method/type resolution to background collectSlowLineMarkers
        return null;
    }

    @Override
    public void collectSlowLineMarkers(@NotNull List<? extends PsiElement> elements,
                                       @NotNull Collection<? super LineMarkerInfo<?>> result) {
        collectLineMarkersForLeaves(elements, result);
    }

    public static void collectLineMarkersForLeaves(@NotNull List<? extends PsiElement> elements,
                                                   @NotNull Collection<? super LineMarkerInfo<?>> result) {
        if (elements.isEmpty() || !MybatisXDataSourceState.isShowCallerRunSqlGutterSafe()) {
            return;
        }
        PsiElement sample = elements.get(0);
        Project project = sample.getProject();
        if (project.isDisposed() || DumbService.isDumb(project)) {
            return;
        }

        Map<String, LineGroup> byFileAndLine = new LinkedHashMap<>();
        for (PsiElement element : elements) {
            if (!element.isValid() || element.getFirstChild() != null) {
                continue;
            }
            CallerTarget target = CallerSqlExtractor.inspectLeafElement(element);
            if (target == null) {
                continue;
            }
            PsiFile file = element.getContainingFile();
            String fileKey = file != null && file.getVirtualFile() != null
                ? file.getVirtualFile().getPath()
                : String.valueOf(System.identityHashCode(file));
            String groupKey = fileKey + "#" + target.lineNumber();
            LineGroup group = byFileAndLine.computeIfAbsent(
                groupKey,
                k -> new LineGroup(element, new ArrayList<>(2))
            );
            group.targets().add(target);
        }

        for (LineGroup group : byFileAndLine.values()) {
            result.add(buildLineMarker(project, group.firstLeafAnchor(), List.copyOf(group.targets())));
        }
    }

    private static @NotNull LineMarkerInfo<PsiElement> buildLineMarker(@NotNull Project project,
                                                                       @NotNull PsiElement anchorLeaf,
                                                                       @NotNull List<CallerTarget> targets) {
        String tooltip = targets.size() == 1
            ? MybatisXBundle.message("sqlConvert.callerGutter.tooltip.single", targets.get(0).displaySummary())
            : MybatisXBundle.message("sqlConvert.callerGutter.tooltip.multiple", targets.size());

        return new LineMarkerInfo<>(
            anchorLeaf,
            anchorLeaf.getTextRange(),
            AllIcons.Actions.Execute,
            el -> tooltip,
            (mouseEvent, elt) -> onGutterIconClicked(project, elt, targets, mouseEvent),
            GutterIconRenderer.Alignment.RIGHT,
            () -> tooltip
        );
    }

    private static void onGutterIconClicked(@NotNull Project project,
                                            @Nullable PsiElement anchorLeaf,
                                            @NotNull List<CallerTarget> targets,
                                            @Nullable MouseEvent mouseEvent) {
        if (project.isDisposed() || targets.isEmpty()) {
            return;
        }
        if (anchorLeaf != null && anchorLeaf.isValid()) {
            PsiFile file = anchorLeaf.getContainingFile();
            if (file != null) {
                var docManager = PsiDocumentManager.getInstance(project);
                var doc = docManager.getDocument(file);
                if (doc != null && docManager.isUncommited(doc)) {
                    docManager.commitDocument(doc);
                }
            }
        }
        if (targets.size() == 1 || mouseEvent == null) {
            ConvertXmlToSqlAction.openCallerConvertDialog(project, targets.get(0).callPointer());
            return;
        }
        JBPopupFactory.getInstance()
            .createPopupChooserBuilder(targets)
            .setTitle(MybatisXBundle.message("sqlConvert.callerGutter.chooser.title"))
            .setSelectionMode(ListSelectionModel.SINGLE_SELECTION)
            .setRenderer(new DefaultListCellRenderer() {
                @Override
                public Component getListCellRendererComponent(JList<?> list,
                                                              Object value,
                                                              int index,
                                                              boolean isSelected,
                                                              boolean cellHasFocus) {
                    super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                    if (value instanceof CallerTarget ct) {
                        setIcon(AllIcons.Actions.Execute);
                        setText((index + 1) + ". " + ct.displaySummary());
                    }
                    return this;
                }
            })
            .setItemChosenCallback(chosen -> {
                if (chosen != null && !project.isDisposed()) {
                    ConvertXmlToSqlAction.openCallerConvertDialog(project, chosen.callPointer());
                }
            })
            .createPopup()
            .show(new RelativePoint(mouseEvent));
    }
}
