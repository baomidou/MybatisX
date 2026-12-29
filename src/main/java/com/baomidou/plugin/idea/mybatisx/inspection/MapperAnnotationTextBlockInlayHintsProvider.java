package com.baomidou.plugin.idea.mybatisx.inspection;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.intellij.codeInsight.hints.ChangeListener;
import com.intellij.codeInsight.hints.FactoryInlayHintsCollector;
import com.intellij.codeInsight.hints.ImmediateConfigurable;
import com.intellij.codeInsight.hints.InlayHintsCollector;
import com.intellij.codeInsight.hints.InlayHintsProvider;
import com.intellij.codeInsight.hints.InlayHintsSink;
import com.intellij.codeInsight.hints.NoSettings;
import com.intellij.codeInsight.hints.SettingsKey;
import com.intellij.codeInsight.hints.presentation.InlayPresentation;
import com.intellij.codeInsight.hints.presentation.PresentationFactory;
import com.intellij.lang.Language;
import com.intellij.lang.java.JavaLanguage;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.colors.EditorFontType;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.openapi.ui.popup.PopupStep;
import com.intellij.openapi.ui.popup.util.BaseListPopupStep;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiAnnotationMemberValue;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.SmartPointerManager;
import com.intellij.psi.SmartPsiElementPointer;
import com.intellij.ui.awt.RelativePoint;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import java.awt.event.MouseEvent;
import java.util.List;

/**
 * Lightweight inline CodeLens-style inlay hint rendered above convertible MyBatis statement annotations
 * ({@code @Select}, {@code @Insert}, {@code @Update}, {@code @Delete}) when the module JDK language level is above 17.
 */
public class MapperAnnotationTextBlockInlayHintsProvider implements InlayHintsProvider<NoSettings> {

    public static final SettingsKey<NoSettings> KEY = new SettingsKey<>("mybatisx.mapper.annotation.textblock.inlay");

    private static final String PREVIEW_JAVA = """
        public interface UserMapper {
            @Update({
                "<script>",
                "UPDATE t_user SET status = 0",
                "</script>"
            })
            int disableAll();
        }
        """;

    @Override
    public @NotNull SettingsKey<NoSettings> getKey() {
        return KEY;
    }

    @Override
    public @NotNull String getName() {
        return MybatisXBundle.message("mapperAnnotation.inlay.textBlock.providerName");
    }

    @Override
    public @Nullable String getPreviewText() {
        return PREVIEW_JAVA;
    }

    @Override
    public @NotNull NoSettings createSettings() {
        return new NoSettings();
    }

    @Override
    public @NotNull ImmediateConfigurable createConfigurable(@NotNull NoSettings settings) {
        return new ImmediateConfigurable() {
            @Override
            public @NotNull JComponent createComponent(@NotNull ChangeListener listener) {
                return new JPanel();
            }
        };
    }

    @Override
    public boolean isLanguageSupported(@NotNull Language language) {
        return JavaLanguage.INSTANCE.isKindOf(language);
    }

    @Override
    public boolean isVisibleInSettings() {
        return true;
    }

    @Override
    public @Nullable InlayHintsCollector getCollectorFor(@NotNull PsiFile file,
                                                         @NotNull Editor editor,
                                                         @NotNull NoSettings settings,
                                                         @NotNull InlayHintsSink sink) {
        if (!(file instanceof PsiJavaFile javaFile) || !MapperAnnotationTextBlockInspection.isModuleJdkAbove17(javaFile)) {
            return null;
        }
        return new Collector(editor, file.getProject());
    }

    private static void commitEditorDocument(@NotNull Project project, @NotNull Editor editor) {
        PsiDocumentManager docManager = PsiDocumentManager.getInstance(project);
        Document document = editor.getDocument();
        if (docManager.isUncommited(document)) {
            docManager.commitDocument(document);
        }
    }

    private static int computeIndentPixels(@NotNull Project project, @NotNull Editor editor, int offset) {
        Document document = editor.getDocument();
        if (editor.isDisposed() || offset <= 0 || offset > document.getTextLength()) {
            return 0;
        }
        int line = document.getLineNumber(offset);
        int lineStart = document.getLineStartOffset(line);
        CharSequence chars = document.getCharsSequence();
        int tabSize = Math.max(1, editor.getSettings().getTabSize(project));
        int cols = 0;
        for (int i = lineStart; i < offset; i++) {
            char c = chars.charAt(i);
            if (c == '\t') {
                cols += tabSize - (cols % tabSize);
            } else {
                cols += 1;
            }
        }
        int spaceWidth = editor.getContentComponent()
            .getFontMetrics(editor.getColorsScheme().getFont(EditorFontType.PLAIN))
            .charWidth(' ');
        if (spaceWidth <= 0) {
            spaceWidth = 7;
        }
        return cols * spaceWidth;
    }

    private static void handleHintClick(@NotNull Project project,
                                        @NotNull Editor editor,
                                        @NotNull MouseEvent event,
                                        @NotNull SmartPsiElementPointer<PsiAnnotationMemberValue> valuePointer) {
        commitEditorDocument(project, editor);
        PsiAnnotationMemberValue value = valuePointer.getElement();
        if (value == null || !value.isValid() || !(value.getContainingFile() instanceof PsiJavaFile javaFile)) {
            return;
        }
        int totalInFile = MapperAnnotationTextBlockInspection.countConvertibleAnnotations(javaFile);
        if (totalInFile <= 1) {
            WriteCommandAction.runWriteCommandAction(
                project,
                MybatisXBundle.message("mapperAnnotation.inspection.textBlock.fix.family"),
                null,
                () -> MapperAnnotationTextBlockInspection.convertAnnotationValue(project, value)
            );
            return;
        }

        String currentLabel = MybatisXBundle.message("mapperAnnotation.inlay.textBlock.menu.current");
        String fileLabel = MybatisXBundle.message("mapperAnnotation.inlay.textBlock.menu.file", totalInFile);
        List<String> options = List.of(currentLabel, fileLabel);

        JBPopupFactory.getInstance().createListPopup(new BaseListPopupStep<>(
            MybatisXBundle.message("mapperAnnotation.inlay.textBlock.menu.title"),
            options
        ) {
            @Override
            public @Nullable PopupStep<?> onChosen(String selectedValue, boolean finalChoice) {
                return doFinalStep(() -> {
                    if (project.isDisposed() || editor.isDisposed()) {
                        return;
                    }
                    commitEditorDocument(project, editor);
                    PsiAnnotationMemberValue target = valuePointer.getElement();
                    if (target == null || !target.isValid() || !(target.getContainingFile() instanceof PsiJavaFile targetFile)) {
                        return;
                    }
                    if (currentLabel.equals(selectedValue)) {
                        WriteCommandAction.runWriteCommandAction(
                            project,
                            MybatisXBundle.message("mapperAnnotation.inspection.textBlock.fix.family"),
                            null,
                            () -> MapperAnnotationTextBlockInspection.convertAnnotationValue(project, target)
                        );
                    } else if (fileLabel.equals(selectedValue)) {
                        MapperAnnotationTextBlockInspection.convertFile(project, targetFile);
                    }
                });
            }
        }).show(new RelativePoint(event));
    }

    private static final class Collector extends FactoryInlayHintsCollector {

        private final Project project;

        Collector(@NotNull Editor editor, @NotNull Project project) {
            super(editor);
            this.project = project;
        }

        @Override
        public boolean collect(@NotNull PsiElement element,
                               @NotNull Editor editor,
                               @NotNull InlayHintsSink sink) {
            if (!(element instanceof PsiAnnotation annotation)) {
                return true;
            }
            if (project.isDisposed()) {
                return false;
            }
            if (!annotation.isValid()) {
                return true;
            }
            MapperAnnotationTextBlockInspection.ConvertibleAnnotation convertible =
                MapperAnnotationTextBlockInspection.resolveConvertibleAnnotation(annotation);
            if (convertible == null) {
                return true;
            }

            int anchorOffset = annotation.getTextRange().getStartOffset();
            SmartPsiElementPointer<PsiAnnotationMemberValue> valuePointer =
                SmartPointerManager.getInstance(project).createSmartPsiElementPointer(convertible.value());

            PresentationFactory factory = getFactory();
            InlayPresentation label = factory.smallText(MybatisXBundle.message("mapperAnnotation.inlay.textBlock.label"));
            InlayPresentation clickable = factory.withTooltip(
                MybatisXBundle.message("mapperAnnotation.inlay.textBlock.tooltip"),
                factory.referenceOnHover(label, (event, point) -> {
                    if (SwingUtilities.isLeftMouseButton(event) && !project.isDisposed() && !editor.isDisposed()) {
                        handleHintClick(project, editor, event, valuePointer);
                    }
                })
            );

            int leftIndentPx = computeIndentPixels(project, editor, anchorOffset);
            InlayPresentation positioned = factory.inset(clickable, leftIndentPx, 0, 2, 0);
            sink.addBlockElement(anchorOffset, true, true, 0, positioned);
            return true;
        }
    }
}
