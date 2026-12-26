package com.baomidou.plugin.idea.mybatisx.inspection;

import com.baomidou.plugin.idea.mybatisx.format.config.XmlComparisonFixStrategy;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings;
import com.baomidou.plugin.idea.mybatisx.util.DomUtils;
import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer;
import com.intellij.codeInsight.intention.PriorityAction;
import com.intellij.codeInspection.InspectionManager;
import com.intellij.codeInspection.LocalInspectionTool;
import com.intellij.codeInspection.LocalQuickFix;
import com.intellij.codeInspection.ProblemDescriptor;
import com.intellij.codeInspection.ProblemDescriptorBase;
import com.intellij.codeInspection.ProblemHighlightType;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.xml.XmlFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Checks MyBatis Mapper XML SQL statement bodies for unescaped XML special symbols
 * ({@code <}, {@code >}, {@code &}, and compound SQL operators such as {@code <=}, {@code >=},
 * {@code <>}, {@code <=>}, {@code ->}, {@code ->>}, {@code <<}, {@code >>}, {@code &&})
 * outside {@code <![CDATA[...]]>}, reporting them as {@code ERROR} with configurable quick-fixes
 * (defaulting to XML entities {@code &lt;} / {@code &gt;} / {@code &amp;}, with optional CDATA wrapping).
 */
public class MapperXmlUnescapedSymbolInspection extends LocalInspectionTool implements DumbAware {

    @Override
    public @Nullable String getStaticDescription() {
        return MybatisXBundle.message("mapperXml.inspection.unescapedSymbol.description");
    }

    @Override
    public boolean runForWholeFile() {
        return true;
    }

    @Override
    public ProblemDescriptor @Nullable [] checkFile(@NotNull PsiFile file,
                                                    @NotNull InspectionManager manager,
                                                    boolean isOnTheFly) {
        if (!(file instanceof XmlFile) || !DomUtils.isMybatisFile(file)) {
            return null;
        }
        String text = file.getText();
        List<MapperXmlUnescapedSymbolScanner.UnescapedSymbol> findings = MapperXmlUnescapedSymbolScanner.scanMapperXml(text);
        if (findings.isEmpty()) {
            return null;
        }

        XmlComparisonFixStrategy strategy = resolveFixStrategy();
        ProblemDescriptor[] descriptors = new ProblemDescriptor[findings.size()];
        for (int i = 0; i < findings.size(); i++) {
            MapperXmlUnescapedSymbolScanner.UnescapedSymbol finding = findings.get(i);
            LocalQuickFix entityFix = new ReplaceUnescapedSymbolFix(
                finding.symbol(),
                finding.entityReplacement(),
                false,
                strategy == XmlComparisonFixStrategy.ENTITY
            );
            LocalQuickFix cdataFix = new ReplaceUnescapedSymbolFix(
                finding.symbol(),
                finding.cdataReplacement(),
                true,
                strategy == XmlComparisonFixStrategy.CDATA
            );
            LocalQuickFix[] fixes = strategy == XmlComparisonFixStrategy.CDATA
                ? new LocalQuickFix[]{cdataFix, entityFix}
                : new LocalQuickFix[]{entityFix, cdataFix};

            String preferredReplacement = strategy == XmlComparisonFixStrategy.CDATA
                ? finding.cdataReplacement()
                : finding.entityReplacement();
            String message = MybatisXBundle.message(
                "mapperXml.inspection.unescapedSymbol.message",
                StringUtil.escapeXmlEntities(finding.symbol()),
                StringUtil.escapeXmlEntities(preferredReplacement)
            );

            descriptors[i] = manager.createProblemDescriptor(
                file,
                new TextRange(finding.startOffset(), finding.endOffset()),
                message,
                ProblemHighlightType.GENERIC_ERROR_OR_WARNING,
                isOnTheFly,
                fixes
            );
        }
        return descriptors;
    }

    private static @NotNull XmlComparisonFixStrategy resolveFixStrategy() {
        if (ApplicationManager.getApplication() == null) {
            return XmlComparisonFixStrategy.ENTITY;
        }
        return MybatisXSettings.getInstance().getXmlComparisonFixStrategyOption();
    }

    private static final class ReplaceUnescapedSymbolFix implements LocalQuickFix, PriorityAction {

        private final String expectedSymbol;
        private final String replacement;
        private final boolean cdata;
        private final boolean preferred;

        private ReplaceUnescapedSymbolFix(@NotNull String expectedSymbol,
                                          @NotNull String replacement,
                                          boolean cdata,
                                          boolean preferred) {
            this.expectedSymbol = expectedSymbol;
            this.replacement = replacement;
            this.cdata = cdata;
            this.preferred = preferred;
        }

        @Override
        public @NotNull Priority getPriority() {
            return preferred ? Priority.HIGH : Priority.NORMAL;
        }

        @Override
        public @NotNull String getName() {
            return MybatisXBundle.message(
                cdata
                    ? "mapperXml.inspection.unescapedSymbol.fix.cdata"
                    : "mapperXml.inspection.unescapedSymbol.fix.entity",
                expectedSymbol,
                replacement
            );
        }

        @Override
        public @NotNull String getFamilyName() {
            return MybatisXBundle.message(
                cdata
                    ? "mapperXml.inspection.unescapedSymbol.fix.cdata.family"
                    : "mapperXml.inspection.unescapedSymbol.fix.entity.family"
            );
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
            TextRange range = resolveCurrentRange(descriptor, element);
            if (range == null) {
                return;
            }
            int start = range.getStartOffset();
            int end = range.getEndOffset();
            if (start < 0 || end > document.getTextLength() || start >= end) {
                return;
            }
            String actual = document.getCharsSequence().subSequence(start, end).toString();
            if (!expectedSymbol.equals(actual)) {
                return;
            }
            document.replaceString(start, end, replacement);
            if (targetFile.isPhysical()) {
                PsiDocumentManager.getInstance(project).commitDocument(document);
                DaemonCodeAnalyzer.getInstance(project).restart(targetFile);
            }
        }

        private static @Nullable TextRange resolveCurrentRange(@NotNull ProblemDescriptor descriptor,
                                                               @NotNull PsiElement element) {
            if (descriptor instanceof ProblemDescriptorBase base) {
                TextRange inElement = base.getTextRangeInElement();
                if (inElement != null) {
                    int baseOffset = element.getTextRange().getStartOffset();
                    return inElement.shiftRight(baseOffset);
                }
            }
            return element.getTextRange();
        }
    }
}
