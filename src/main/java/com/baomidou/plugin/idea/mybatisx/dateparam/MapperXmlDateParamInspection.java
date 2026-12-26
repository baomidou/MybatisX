package com.baomidou.plugin.idea.mybatisx.dateparam;

import com.baomidou.plugin.idea.mybatisx.dateparam.DateParamAnalysisEngine.DateParamRisk;
import com.baomidou.plugin.idea.mybatisx.dateparam.DateParamAnalysisEngine.RiskSeverity;
import com.baomidou.plugin.idea.mybatisx.dateparam.DateParamAnalysisEngine.SuggestedFix;
import com.baomidou.plugin.idea.mybatisx.dateparam.MapperXmlDateParamResolver.ResolvedPlaceholder;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.util.DomUtils;
import com.intellij.codeInspection.LocalInspectionTool;
import com.intellij.codeInspection.LocalQuickFix;
import com.intellij.codeInspection.ProblemDescriptor;
import com.intellij.codeInspection.ProblemHighlightType;
import com.intellij.codeInspection.ProblemsHolder;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiFile;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Inspects date/time {@code #{...}} parameter placeholders in MyBatis Mapper XML statements
 * against both Java parameter types and database column metadata (dialect-aware), warning about:
 * <ul>
 *   <li>Ineffective {@code jdbcType=DATE/TIME} on {@code java.time.LocalDateTime} / {@code Timestamp} / {@code Instant}</li>
 *   <li>Date-only parameters compared against {@code DATETIME}/{@code TIMESTAMP} (or Oracle/DM {@code DATE}) with {@code <=}/{@code <}/{@code BETWEEN}</li>
 *   <li>Date-time parameters compared against {@code DATE}-only columns</li>
 *   <li>Oracle/DM {@code DATE} column index risks and {@code VARCHAR} vs temporal implicit conversion risks</li>
 * </ul>
 */
public class MapperXmlDateParamInspection extends LocalInspectionTool {

    @Override
    public @Nullable String getStaticDescription() {
        return MybatisXBundle.message("mapperXml.inspection.dateParam.description");
    }

    @Override
    public @NotNull PsiElementVisitor buildVisitor(@NotNull ProblemsHolder holder, boolean isOnTheFly) {
        PsiFile file = holder.getFile();
        if (!(file instanceof XmlFile) || !DomUtils.isMybatisFile(file) || DumbService.isDumb(file.getProject())) {
            return PsiElementVisitor.EMPTY_VISITOR;
        }
        return new PsiElementVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement element) {
                if (element instanceof XmlText xmlText) {
                    inspectXmlText(xmlText, holder, isOnTheFly);
                }
            }
        };
    }

    private static void inspectXmlText(@NotNull XmlText xmlText,
                                       @NotNull ProblemsHolder holder,
                                       boolean isOnTheFly) {
        List<ResolvedPlaceholder> resolved = MapperXmlDateParamResolver.resolveInXmlText(xmlText);
        if (resolved.isEmpty()) {
            return;
        }
        for (ResolvedPlaceholder item : resolved) {
            List<DateParamRisk> risks = item.analysis().risks();
            if (risks.isEmpty()) {
                continue;
            }
            TextRange relRange = item.rangeInXmlText();
            for (DateParamRisk risk : risks) {
                ProblemHighlightType highlightType = risk.severity() == RiskSeverity.WARNING
                    ? ProblemHighlightType.WARNING
                    : ProblemHighlightType.WEAK_WARNING;
                LocalQuickFix[] fixes = createQuickFixes(risk, relRange);
                ProblemDescriptor descriptor = holder.getManager().createProblemDescriptor(
                    xmlText,
                    relRange,
                    risk.message(),
                    highlightType,
                    isOnTheFly,
                    fixes
                );
                holder.registerProblem(descriptor);
            }
        }
    }

    private static LocalQuickFix @NotNull [] createQuickFixes(@NotNull DateParamRisk risk,
                                                              @NotNull TextRange relRange) {
        List<LocalQuickFix> fixes = new ArrayList<>();
        switch (risk.suggestedFix()) {
            case REMOVE_JDBC_TYPE -> {
                String label = risk.kind() == DateParamAnalysisEngine.RiskKind.INEFFECTIVE_JDBC_TYPE_ON_JAVA_TIME
                    ? MybatisXBundle.message("dateParam.fix.removeIneffectiveJdbcType")
                    : MybatisXBundle.message("dateParam.fix.removeJdbcTypeForDateTime");
                fixes.add(new RewriteJdbcTypeQuickFix(label, relRange, null));
                if (risk.kind() != DateParamAnalysisEngine.RiskKind.INEFFECTIVE_JDBC_TYPE_ON_JAVA_TIME) {
                    fixes.add(new RewriteJdbcTypeQuickFix(
                        MybatisXBundle.message("dateParam.fix.setJdbcTypeTimestamp"),
                        relRange,
                        "TIMESTAMP"
                    ));
                }
            }
            case SET_JDBC_TYPE_DATE -> fixes.add(new RewriteJdbcTypeQuickFix(
                MybatisXBundle.message("dateParam.fix.setJdbcTypeDate"),
                relRange,
                "DATE"
            ));
            case SET_JDBC_TYPE_TIMESTAMP -> fixes.add(new RewriteJdbcTypeQuickFix(
                MybatisXBundle.message("dateParam.fix.setJdbcTypeTimestamp"),
                relRange,
                "TIMESTAMP"
            ));
            case NONE -> {
            }
        }
        return fixes.toArray(LocalQuickFix.EMPTY_ARRAY);
    }

    private static final class RewriteJdbcTypeQuickFix implements LocalQuickFix {

        private final String name;
        private final TextRange rangeInElement;
        private final @Nullable String targetJdbcType;

        private RewriteJdbcTypeQuickFix(@NotNull String name,
                                        @NotNull TextRange rangeInElement,
                                        @Nullable String targetJdbcType) {
            this.name = name;
            this.rangeInElement = rangeInElement;
            this.targetJdbcType = targetJdbcType;
        }

        @Override
        public @NotNull String getName() {
            return name;
        }

        @Override
        public @NotNull String getFamilyName() {
            return MybatisXBundle.message("dateParam.fix.familyName");
        }

        @Override
        public void applyFix(@NotNull Project project, @NotNull ProblemDescriptor descriptor) {
            PsiElement element = descriptor.getPsiElement();
            if (element == null || !element.isValid()) {
                return;
            }
            PsiFile file = element.getContainingFile();
            if (file == null) {
                return;
            }
            PsiDocumentManager docManager = PsiDocumentManager.getInstance(project);
            Document doc = docManager.getDocument(file);
            if (doc == null) {
                return;
            }
            int elemStart = element.getTextRange().getStartOffset();
            int start = elemStart + rangeInElement.getStartOffset();
            int end = elemStart + rangeInElement.getEndOffset();
            if (start < 0 || end > doc.getTextLength() || start >= end) {
                return;
            }
            String current = doc.getText(new TextRange(start, end));
            String updated = targetJdbcType == null
                ? DateParamPlaceholderRewriter.removeJdbcType(current)
                : DateParamPlaceholderRewriter.setJdbcType(current, targetJdbcType);
            if (!updated.equals(current)) {
                doc.replaceString(start, end, updated);
                docManager.commitDocument(doc);
            }
        }
    }
}
