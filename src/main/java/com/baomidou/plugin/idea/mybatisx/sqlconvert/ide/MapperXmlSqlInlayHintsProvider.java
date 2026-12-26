package com.baomidou.plugin.idea.mybatisx.sqlconvert.ide;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.util.DomUtils;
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
import com.intellij.lang.xml.XMLLanguage;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.colors.EditorFontType;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.SmartPointerManager;
import com.intellij.psi.SmartPsiElementPointer;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlTag;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import java.util.Locale;
import java.util.Set;

/**
 * Lightweight inline CodeLens-style inlay hints rendered above MyBatis Mapper XML
 * {@code <select>}, {@code <insert>}, {@code <update>}, and {@code <delete>} tags.
 */
public class MapperXmlSqlInlayHintsProvider implements InlayHintsProvider<NoSettings> {

    public static final SettingsKey<NoSettings> KEY = new SettingsKey<>("mybatisx.mapper.xml.sql.inlay");

    private static final Set<String> SQL_STATEMENT_TAGS = Set.of("select", "insert", "update", "delete");

    private static final String PREVIEW_XML = """
        <mapper namespace="com.example.UserMapper">
            <select id="selectById">
                SELECT id, name FROM t_user WHERE id = #{id}
            </select>
        </mapper>
        """;

    @Override
    public @NotNull SettingsKey<NoSettings> getKey() {
        return KEY;
    }

    @Override
    public @NotNull String getName() {
        return MybatisXBundle.message("sqlConvert.inlay.providerName");
    }

    @Override
    public @Nullable String getPreviewText() {
        return PREVIEW_XML;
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
        return XMLLanguage.INSTANCE.isKindOf(language);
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
        if (!(file instanceof XmlFile) || !DomUtils.isMybatisFile(file)) {
            return null;
        }
        return new Collector(editor, file.getProject());
    }

    public static boolean isTargetStatementTag(@Nullable XmlTag tag) {
        if (tag == null) {
            return false;
        }
        String name = tag.getName().toLowerCase(Locale.ROOT);
        if (!SQL_STATEMENT_TAGS.contains(name)) {
            return false;
        }
        XmlTag parent = tag.getParentTag();
        return parent != null && "mapper".equals(parent.getName());
    }

    private static void commitEditorDocument(@NotNull Project project, @NotNull Editor editor) {
        PsiDocumentManager docManager = PsiDocumentManager.getInstance(project);
        Document document = editor.getDocument();
        if (docManager.isUncommited(document)) {
            docManager.commitDocument(document);
        }
    }

    private static int computeIndentPixels(@NotNull Project project, @NotNull Editor editor, int tagStartOffset) {
        Document document = editor.getDocument();
        if (editor.isDisposed() || tagStartOffset <= 0 || tagStartOffset > document.getTextLength()) {
            return 0;
        }
        int line = document.getLineNumber(tagStartOffset);
        int lineStart = document.getLineStartOffset(line);
        CharSequence chars = document.getCharsSequence();
        int tabSize = Math.max(1, editor.getSettings().getTabSize(project));
        int cols = 0;
        for (int i = lineStart; i < tagStartOffset; i++) {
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

        Collector(@NotNull Editor editor, @NotNull Project project) {
            super(editor);
            this.project = project;
        }

        @Override
        public boolean collect(@NotNull PsiElement element,
                               @NotNull Editor editor,
                               @NotNull InlayHintsSink sink) {
            if (!(element instanceof XmlTag tag) || !isTargetStatementTag(tag)) {
                return true;
            }
            if (project.isDisposed()) {
                return false;
            }
            if (!tag.isValid()) {
                return true;
            }
            int tagStartOffset = tag.getTextRange().getStartOffset();
            SmartPsiElementPointer<XmlTag> tagPointer =
                SmartPointerManager.getInstance(project).createSmartPsiElementPointer(tag);

            PresentationFactory factory = getFactory();
            InlayPresentation convertText = factory.smallText(MybatisXBundle.message("sqlConvert.inlay.convertSql"));
            InlayPresentation convertItem = factory.withTooltip(
                MybatisXBundle.message("sqlConvert.inlay.convertSql.tooltip"),
                factory.referenceOnHover(convertText, (event, point) -> {
                    if (SwingUtilities.isLeftMouseButton(event) && !project.isDisposed() && !editor.isDisposed()) {
                        commitEditorDocument(project, editor);
                        ConvertXmlToSqlAction.openConvertDialog(project, tagPointer);
                    }
                })
            );
            InlayPresentation separator = factory.smallText(" | ");
            InlayPresentation copyText = factory.smallText(MybatisXBundle.message("sqlConvert.inlay.copySql"));
            InlayPresentation copyItem = factory.withTooltip(
                MybatisXBundle.message("sqlConvert.inlay.copySql.tooltip"),
                factory.referenceOnHover(copyText, (event, point) -> {
                    if (SwingUtilities.isLeftMouseButton(event) && !project.isDisposed() && !editor.isDisposed()) {
                        commitEditorDocument(project, editor);
                        ConvertXmlToSqlAction.copyConvertedSql(project, tagPointer);
                    }
                })
            );

            InlayPresentation row = factory.seq(convertItem, separator, copyItem);
            int leftIndentPx = computeIndentPixels(project, editor, tagStartOffset);
            InlayPresentation positioned = factory.inset(row, leftIndentPx, 0, 2, 0);
            sink.addBlockElement(tagStartOffset, true, true, 0, positioned);
            return true;
        }
    }
}
