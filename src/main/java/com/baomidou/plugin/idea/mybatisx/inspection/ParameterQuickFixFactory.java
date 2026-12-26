package com.baomidou.plugin.idea.mybatisx.inspection;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.inspection.ParameterCandidateRanker.ParameterCandidate;
import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer;
import com.intellij.codeInsight.intention.PriorityAction;
import com.intellij.codeInsight.intention.preview.IntentionPreviewInfo;
import com.intellij.codeInspection.LocalQuickFix;
import com.intellij.codeInspection.ProblemDescriptor;
import com.intellij.codeInspection.ProblemDescriptorBase;
import com.intellij.lang.injection.InjectedLanguageManager;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.RangeMarker;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.openapi.ui.popup.JBPopupListener;
import com.intellij.openapi.ui.popup.LightweightWindowEvent;
import com.intellij.openapi.ui.popup.ListPopup;
import com.intellij.openapi.ui.popup.PopupStep;
import com.intellij.openapi.ui.popup.util.BaseListPopupStep;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Builds ranked {@link LocalQuickFix} actions for unresolved MyBatis parameter references:
 * lists direct one-click replacements (prioritizing the closest match) and adds a searchable
 * chooser popup when there are many available parameters.
 */
public final class ParameterQuickFixFactory {

    static final int MAX_DIRECT_FIXES_WITHOUT_CHOOSER = 8;
    static final int MAX_DIRECT_FIXES_WITH_CHOOSER = 6;

    private ParameterQuickFixFactory() {
    }

    public static LocalQuickFix @NotNull [] createQuickFixes(@NotNull String expectedText,
                                                             @Nullable String failingSegment,
                                                             @NotNull List<ParameterCandidate> candidates) {
        return createQuickFixes(expectedText, failingSegment, candidates, null);
    }

    public static LocalQuickFix @NotNull [] createQuickFixes(@NotNull String expectedText,
                                                             @Nullable String failingSegment,
                                                             @NotNull List<ParameterCandidate> candidates,
                                                             @Nullable TextRange fallbackRangeInElement) {
        if (candidates.isEmpty()) {
            return LocalQuickFix.EMPTY_ARRAY;
        }
        boolean useChooser = candidates.size() > MAX_DIRECT_FIXES_WITHOUT_CHOOSER;
        int directCount = useChooser
            ? Math.min(MAX_DIRECT_FIXES_WITH_CHOOSER, candidates.size())
            : candidates.size();

        boolean highConfidenceFirst = ParameterCandidateRanker.isHighConfidenceMatch(
            expectedText, candidates.get(0), failingSegment, candidates.size()
        );

        List<LocalQuickFix> fixes = new ArrayList<>(directCount + (useChooser ? 1 : 0));
        for (int i = 0; i < directCount; i++) {
            ParameterCandidate candidate = candidates.get(i);
            PriorityAction.Priority priority = (i == 0 && highConfidenceFirst)
                ? PriorityAction.Priority.HIGH
                : PriorityAction.Priority.NORMAL;
            fixes.add(new ReplaceParameterFix(expectedText, candidate, priority, fallbackRangeInElement));
        }
        if (useChooser) {
            fixes.add(new ChooseParameterFix(expectedText, List.copyOf(candidates), fallbackRangeInElement));
        }
        return fixes.toArray(LocalQuickFix.EMPTY_ARRAY);
    }

    static @NotNull String formatCandidateDisplay(@NotNull ParameterCandidate candidate) {
        String typeText = candidate.typeText();
        if (typeText != null && !typeText.isBlank()) {
            return candidate.path() + " (" + typeText + ")";
        }
        return candidate.path();
    }

    private static @Nullable TextRange resolveCurrentRange(@NotNull ProblemDescriptor descriptor,
                                                           @NotNull PsiElement element,
                                                           @Nullable TextRange fallbackRangeInElement) {
        int baseOffset = element.getTextRange().getStartOffset();
        if (descriptor instanceof ProblemDescriptorBase base) {
            TextRange inElement = base.getTextRangeInElement();
            if (inElement != null) {
                return inElement.shiftRight(baseOffset);
            }
        }
        if (fallbackRangeInElement != null) {
            return fallbackRangeInElement.shiftRight(baseOffset);
        }
        return element.getTextRange();
    }

    private static void replaceRangeAndRefresh(@NotNull Project project,
                                               @NotNull PsiFile targetFile,
                                               @NotNull Document document,
                                               int start,
                                               int end,
                                               @NotNull String expectedText,
                                               @NotNull String replacement) {
        if (start < 0 || end > document.getTextLength() || start >= end) {
            return;
        }
        String actual = document.getCharsSequence().subSequence(start, end).toString();
        if (!expectedText.equals(actual)) {
            return;
        }
        document.replaceString(start, end, replacement);
        if (targetFile.isPhysical()) {
            PsiDocumentManager.getInstance(project).commitDocument(document);
            PsiFile topLevel = InjectedLanguageManager.getInstance(project).getTopLevelFile(targetFile);
            DaemonCodeAnalyzer.getInstance(project).restart(topLevel != null ? topLevel : targetFile);
        }
    }

    public static final class ReplaceParameterFix implements LocalQuickFix, PriorityAction {

        private final String expectedText;
        private final ParameterCandidate candidate;
        private final Priority priority;
        private final @Nullable TextRange fallbackRangeInElement;

        public ReplaceParameterFix(@NotNull String expectedText,
                                   @NotNull ParameterCandidate candidate,
                                   @NotNull Priority priority,
                                   @Nullable TextRange fallbackRangeInElement) {
            this.expectedText = expectedText;
            this.candidate = candidate;
            this.priority = priority;
            this.fallbackRangeInElement = fallbackRangeInElement;
        }

        public @NotNull String getReplacement() {
            return candidate.path();
        }

        @Override
        public @NotNull Priority getPriority() {
            return priority;
        }

        @Override
        public @NotNull String getName() {
            String typeText = candidate.typeText();
            if (typeText != null && !typeText.isBlank()) {
                return MybatisXBundle.message(
                    "mapperXml.inspection.unresolvedParam.fix.replaceWithType",
                    candidate.path(),
                    typeText
                );
            }
            return MybatisXBundle.message(
                "mapperXml.inspection.unresolvedParam.fix.replace",
                candidate.path()
            );
        }

        @Override
        public @NotNull String getFamilyName() {
            return MybatisXBundle.message("mapperXml.inspection.unresolvedParam.fix.family");
        }

        @Override
        public void applyFix(@NotNull Project project, @NotNull ProblemDescriptor descriptor) {
            PsiElement element = descriptor.getPsiElement();
            if (element == null) {
                return;
            }
            PsiFile targetFile = element.getContainingFile();
            if (targetFile == null) {
                return;
            }
            Document document = PsiDocumentManager.getInstance(project).getDocument(targetFile);
            if (document == null) {
                return;
            }
            TextRange range = resolveCurrentRange(descriptor, element, fallbackRangeInElement);
            if (range == null) {
                return;
            }
            replaceRangeAndRefresh(
                project,
                targetFile,
                document,
                range.getStartOffset(),
                range.getEndOffset(),
                expectedText,
                candidate.path()
            );
        }
    }

    public static final class ChooseParameterFix implements LocalQuickFix, PriorityAction {

        private final String expectedText;
        private final List<ParameterCandidate> candidates;
        private final @Nullable TextRange fallbackRangeInElement;

        public ChooseParameterFix(@NotNull String expectedText,
                                  @NotNull List<ParameterCandidate> candidates,
                                  @Nullable TextRange fallbackRangeInElement) {
            this.expectedText = expectedText;
            this.candidates = candidates;
            this.fallbackRangeInElement = fallbackRangeInElement;
        }

        public @NotNull List<ParameterCandidate> getCandidates() {
            return candidates;
        }

        @Override
        public boolean startInWriteAction() {
            return false;
        }

        @Override
        public @NotNull IntentionPreviewInfo generatePreview(@NotNull Project project,
                                                             @NotNull ProblemDescriptor previewDescriptor) {
            return IntentionPreviewInfo.EMPTY;
        }

        @Override
        public @NotNull Priority getPriority() {
            return Priority.LOW;
        }

        @Override
        public @NotNull String getName() {
            return MybatisXBundle.message(
                "mapperXml.inspection.unresolvedParam.fix.chooseAll",
                candidates.size()
            );
        }

        @Override
        public @NotNull String getFamilyName() {
            return MybatisXBundle.message("mapperXml.inspection.unresolvedParam.fix.family");
        }

        @Override
        public void applyFix(@NotNull Project project, @NotNull ProblemDescriptor descriptor) {
            PsiElement element = descriptor.getPsiElement();
            if (element == null || !element.isValid()) {
                return;
            }
            PsiFile targetFile = element.getContainingFile();
            if (targetFile == null) {
                return;
            }
            TextRange range = resolveCurrentRange(descriptor, element, fallbackRangeInElement);
            if (range == null) {
                return;
            }

            // Always create RangeMarker on the physical top-level host Document (DocumentWindow does not reliably support RangeMarker).
            InjectedLanguageManager injectedManager = InjectedLanguageManager.getInstance(project);
            PsiFile hostFile = targetFile;
            TextRange hostRange = range;
            if (injectedManager.isInjectedFragment(targetFile)) {
                PsiFile topLevel = injectedManager.getTopLevelFile(targetFile);
                TextRange mapped = injectedManager.injectedToHost(element, range);
                if (topLevel == null || mapped == null) {
                    return;
                }
                hostFile = topLevel;
                hostRange = mapped;
            }

            Document hostDocument = PsiDocumentManager.getInstance(project).getDocument(hostFile);
            if (hostDocument == null) {
                return;
            }
            int start = hostRange.getStartOffset();
            int end = hostRange.getEndOffset();
            if (start < 0 || end > hostDocument.getTextLength() || start >= end) {
                return;
            }
            RangeMarker marker = hostDocument.createRangeMarker(start, end);
            PsiFile finalHostFile = hostFile;
            String title = MybatisXBundle.message("mapperXml.inspection.unresolvedParam.choosePopup.title", expectedText);

            BaseListPopupStep<ParameterCandidate> step = new BaseListPopupStep<>(title, candidates) {
                @Override
                public @NotNull String getTextFor(ParameterCandidate value) {
                    return formatCandidateDisplay(value);
                }

                @Override
                public boolean isSpeedSearchEnabled() {
                    return true;
                }

                @Override
                public @Nullable PopupStep<?> onChosen(ParameterCandidate selectedValue, boolean finalChoice) {
                    if (selectedValue == null) {
                        return FINAL_CHOICE;
                    }
                    return doFinalStep(() -> {
                        try {
                            if (!marker.isValid() || project.isDisposed()) {
                                return;
                            }
                            WriteCommandAction.runWriteCommandAction(
                                project,
                                getFamilyName(),
                                null,
                                () -> replaceRangeAndRefresh(
                                    project,
                                    finalHostFile,
                                    hostDocument,
                                    marker.getStartOffset(),
                                    marker.getEndOffset(),
                                    expectedText,
                                    selectedValue.path()
                                )
                            );
                        } finally {
                            marker.dispose();
                        }
                    });
                }
            };

            ListPopup popup = JBPopupFactory.getInstance().createListPopup(step);
            popup.addListener(new JBPopupListener() {
                @Override
                public void onClosed(@NotNull LightweightWindowEvent event) {
                    if (!event.isOk() && marker.isValid()) {
                        marker.dispose();
                    }
                }
            });

            Editor editor = FileEditorManager.getInstance(project).getSelectedTextEditor();
            if (editor != null) {
                popup.showInBestPositionFor(editor);
            } else {
                popup.showInFocusCenter();
            }
        }
    }
}
