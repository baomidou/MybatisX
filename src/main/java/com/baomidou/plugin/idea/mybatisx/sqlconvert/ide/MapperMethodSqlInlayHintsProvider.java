package com.baomidou.plugin.idea.mybatisx.sqlconvert.ide;

import com.baomidou.plugin.idea.mybatisx.datasource.storage.MybatisXDataSourceState;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.DefaultMethodParseMode;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.MapperMethodSqlExtractor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.MapperMethodSqlExtractor.MethodSqlKind;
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
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.colors.EditorFontType;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.SmartPointerManager;
import com.intellij.psi.SmartPsiElementPointer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

/**
 * Lightweight inline CodeLens-style "Run SQL" inlay hints rendered above Java Mapper interface
 * methods:
 * <ul>
 *     <li>SQL annotation methods ({@code @Select}, {@code @Insert}, {@code @Update}, {@code @Delete})</li>
 *     <li>Java {@code default} MyBatis-Plus Wrapper / {@code BaseMapperX} methods</li>
 *     <li>Abstract Mapper methods bound to a Mapper XML {@code <select|insert|update|delete>} statement</li>
 * </ul>
 */
public class MapperMethodSqlInlayHintsProvider implements InlayHintsProvider<NoSettings> {

    public static final SettingsKey<NoSettings> KEY = new SettingsKey<>("mybatisx.mapper.method.sql.inlay");

    private static final String PREVIEW_JAVA = """
        import org.apache.ibatis.annotations.Select;

        public interface UserMapper {
            @Select("SELECT id, name FROM t_user WHERE id = #{id}")
            UserDO selectById(Long id);
        }
        """;

    @Override
    public @NotNull SettingsKey<NoSettings> getKey() {
        return KEY;
    }

    @Override
    public @NotNull String getName() {
        return MybatisXBundle.message("sqlConvert.methodInlay.providerName");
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
        if (!(file instanceof PsiJavaFile javaFile)) {
            return null;
        }
        boolean showAnn = MybatisXDataSourceState.isShowAnnotationSqlInlaySafe();
        boolean showDef = MybatisXDataSourceState.isShowDefaultMethodSqlInlaySafe();
        boolean showXml = MybatisXDataSourceState.isShowXmlBoundMethodSqlInlaySafe();
        if (!showAnn && !showDef && !showXml) {
            return null;
        }
        if (!containsInterface(javaFile)) {
            return null;
        }
        DefaultMethodParseMode parseMode = MybatisXDataSourceState.resolveDefaultMethodParseModeSafe();
        return new Collector(editor, file.getProject(), showAnn, showDef, showXml, parseMode);
    }

    private static boolean containsInterface(@NotNull PsiJavaFile javaFile) {
        for (PsiClass cls : javaFile.getClasses()) {
            if (cls.isInterface() && !cls.isAnnotationType()) {
                return true;
            }
            for (PsiClass inner : cls.getInnerClasses()) {
                if (inner.isInterface() && !inner.isAnnotationType()) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void commitEditorDocument(@NotNull Project project, @NotNull Editor editor) {
        PsiDocumentManager docManager = PsiDocumentManager.getInstance(project);
        Document document = editor.getDocument();
        if (docManager.isUncommited(document)) {
            docManager.commitDocument(document);
        }
    }

    static int computeIndentPixels(@NotNull Project project, @NotNull Editor editor, int anchorOffset) {
        Document document = editor.getDocument();
        if (editor.isDisposed() || anchorOffset <= 0 || anchorOffset > document.getTextLength()) {
            return 0;
        }
        int line = document.getLineNumber(anchorOffset);
        int lineStart = document.getLineStartOffset(line);
        CharSequence chars = document.getCharsSequence();
        int tabSize = Math.max(1, editor.getSettings().getTabSize(project));
        int cols = 0;
        for (int i = lineStart; i < anchorOffset; i++) {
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

    private static final class Collector extends FactoryInlayHintsCollector {

        private final Project project;
        private final boolean showAnnotation;
        private final boolean showDefault;
        private final boolean showXmlBound;
        private final DefaultMethodParseMode parseMode;

        Collector(@NotNull Editor editor,
                  @NotNull Project project,
                  boolean showAnnotation,
                  boolean showDefault,
                  boolean showXmlBound,
                  @NotNull DefaultMethodParseMode parseMode) {
            super(editor);
            this.project = project;
            this.showAnnotation = showAnnotation;
            this.showDefault = showDefault;
            this.showXmlBound = showXmlBound;
            this.parseMode = parseMode;
        }

        @Override
        public boolean collect(@NotNull PsiElement element,
                               @NotNull Editor editor,
                               @NotNull InlayHintsSink sink) {
            if (!(element instanceof PsiMethod method)) {
                return true;
            }
            if (project.isDisposed()) {
                return false;
            }
            if (!method.isValid()) {
                return true;
            }
            MethodSqlKind kind = MapperMethodSqlExtractor.classifyJavaMethod(method, parseMode);
            if (kind == null || !isKindEnabled(kind)) {
                return true;
            }

            int anchorOffset = MapperMethodSqlExtractor.computeMethodAnchorOffset(method);
            SmartPsiElementPointer<PsiMethod> methodPointer =
                SmartPointerManager.getInstance(project).createSmartPsiElementPointer(method);

            String tooltipKey = switch (kind) {
                case ANNOTATION -> "sqlConvert.methodInlay.tooltip.annotation";
                case DEFAULT_WRAPPER -> "sqlConvert.methodInlay.tooltip.defaultWrapper";
                case XML_BOUND -> "sqlConvert.methodInlay.tooltip.xmlBound";
            };

            PresentationFactory factory = getFactory();
            InlayPresentation label = factory.smallText(MybatisXBundle.message("sqlConvert.inlay.convertSql"));
            InlayPresentation clickable = factory.withTooltip(
                MybatisXBundle.message(tooltipKey),
                factory.referenceOnHover(label, (event, point) -> {
                    if (SwingUtilities.isLeftMouseButton(event) && !project.isDisposed() && !editor.isDisposed()) {
                        commitEditorDocument(project, editor);
                        ConvertXmlToSqlAction.openMethodConvertDialog(project, methodPointer);
                    }
                })
            );

            int leftIndentPx = computeIndentPixels(project, editor, anchorOffset);
            InlayPresentation positioned = factory.inset(clickable, leftIndentPx, 0, 2, 0);
            sink.addBlockElement(anchorOffset, true, true, 0, positioned);
            return true;
        }

        private boolean isKindEnabled(@NotNull MethodSqlKind kind) {
            return switch (kind) {
                case ANNOTATION -> showAnnotation;
                case DEFAULT_WRAPPER -> showDefault;
                case XML_BOUND -> showXmlBound;
            };
        }
    }
}
