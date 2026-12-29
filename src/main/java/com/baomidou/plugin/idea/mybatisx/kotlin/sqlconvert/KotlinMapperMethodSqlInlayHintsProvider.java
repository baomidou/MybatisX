package com.baomidou.plugin.idea.mybatisx.kotlin.sqlconvert;

import com.baomidou.plugin.idea.mybatisx.datasource.storage.MybatisXDataSourceState;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.kotlin.sqlconvert.KotlinMapperMethodSqlSupportImpl.KotlinMethodKind;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.ide.ConvertXmlToSqlAction;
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
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.colors.EditorFontType;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.SmartPointerManager;
import com.intellij.psi.SmartPsiElementPointer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.psi.KtClass;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtFile;
import org.jetbrains.kotlin.psi.KtNamedFunction;

import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

/**
 * Lightweight inline CodeLens-style "Run SQL" inlay hints rendered above Kotlin Mapper interface
 * functions annotated with {@code @Select/@Insert/@Update/@Delete} or bound to Mapper XML tags.
 * Registered only via {@code withKotlin.xml} when the Kotlin plugin is enabled.
 */
public class KotlinMapperMethodSqlInlayHintsProvider implements InlayHintsProvider<NoSettings> {

    public static final SettingsKey<NoSettings> KEY = new SettingsKey<>("mybatisx.kotlin.mapper.method.sql.inlay");

    private static final String PREVIEW_KOTLIN = """
        import org.apache.ibatis.annotations.Select

        interface UserMapper {
            @Select("SELECT id, name FROM t_user WHERE id = #{id}")
            fun selectById(id: Long): UserDO?
        }
        """;

    @Override
    public @NotNull SettingsKey<NoSettings> getKey() {
        return KEY;
    }

    @Override
    public @NotNull String getName() {
        return MybatisXBundle.message("sqlConvert.kotlinMethodInlay.providerName");
    }

    @Override
    public @Nullable String getPreviewText() {
        return PREVIEW_KOTLIN;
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
        return "kotlin".equalsIgnoreCase(language.getID());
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
        if (!(file instanceof KtFile ktFile)) {
            return null;
        }
        boolean showAnn = MybatisXDataSourceState.isShowAnnotationSqlInlaySafe();
        boolean showXml = MybatisXDataSourceState.isShowXmlBoundMethodSqlInlaySafe();
        if (!showAnn && !showXml) {
            return null;
        }
        if (!containsInterface(ktFile)) {
            return null;
        }
        return new Collector(editor, file.getProject(), showAnn, showXml);
    }

    private static boolean containsInterface(@NotNull KtFile ktFile) {
        for (KtDeclaration decl : ktFile.getDeclarations()) {
            if (decl instanceof KtClass ktClass && ktClass.isInterface()) {
                return true;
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

    private static int computeIndentPixels(@NotNull Project project, @NotNull Editor editor, int anchorOffset) {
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
        private final boolean showXmlBound;

        Collector(@NotNull Editor editor,
                  @NotNull Project project,
                  boolean showAnnotation,
                  boolean showXmlBound) {
            super(editor);
            this.project = project;
            this.showAnnotation = showAnnotation;
            this.showXmlBound = showXmlBound;
        }

        @Override
        public boolean collect(@NotNull PsiElement element,
                               @NotNull Editor editor,
                               @NotNull InlayHintsSink sink) {
            if (!(element instanceof KtNamedFunction fn)) {
                return true;
            }
            if (project.isDisposed()) {
                return false;
            }
            if (!fn.isValid()) {
                return true;
            }
            KotlinMethodKind kind = KotlinMapperMethodSqlSupportImpl.classifyKotlinFunction(fn);
            if (kind == null) {
                return true;
            }
            if ((kind == KotlinMethodKind.ANNOTATION && !showAnnotation)
                || (kind == KotlinMethodKind.XML_BOUND && !showXmlBound)) {
                return true;
            }

            int anchorOffset = KotlinMapperMethodSqlSupportImpl.computeFunctionAnchorOffset(fn);
            SmartPsiElementPointer<PsiElement> fnPointer =
                SmartPointerManager.getInstance(project).createSmartPsiElementPointer(fn);

            String tooltipKey = kind == KotlinMethodKind.ANNOTATION
                ? "sqlConvert.methodInlay.tooltip.annotation"
                : "sqlConvert.methodInlay.tooltip.xmlBound";

            PresentationFactory factory = getFactory();
            InlayPresentation label = factory.smallText(MybatisXBundle.message("sqlConvert.inlay.convertSql"));
            InlayPresentation clickable = factory.withTooltip(
                MybatisXBundle.message(tooltipKey),
                factory.referenceOnHover(label, (event, point) -> {
                    if (SwingUtilities.isLeftMouseButton(event) && !project.isDisposed() && !editor.isDisposed()) {
                        commitEditorDocument(project, editor);
                        ConvertXmlToSqlAction.openKotlinMethodConvertDialog(project, fnPointer);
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
