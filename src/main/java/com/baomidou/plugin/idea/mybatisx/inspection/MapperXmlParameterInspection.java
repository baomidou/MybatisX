package com.baomidou.plugin.idea.mybatisx.inspection;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.injection.MapperXmlSqlInjector;
import com.baomidou.plugin.idea.mybatisx.reference.HashMarkPlaceholderParser;
import com.baomidou.plugin.idea.mybatisx.reference.HashMarkPlaceholderParser.ParsedPlaceholder;
import com.baomidou.plugin.idea.mybatisx.reference.TestParamReferenceContributor;
import com.baomidou.plugin.idea.mybatisx.util.DomUtils;
import com.intellij.codeInspection.LocalInspectionTool;
import com.intellij.codeInspection.LocalQuickFix;
import com.intellij.codeInspection.ProblemDescriptor;
import com.intellij.codeInspection.ProblemHighlightType;
import com.intellij.codeInspection.ProblemsHolder;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiReference;
import com.intellij.psi.xml.XmlAttributeValue;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Validates {@code #{...}} and {@code ${...}} parameter placeholders inside MyBatis Mapper XML
 * statement tags ({@code <select>}, {@code <insert>}, {@code <update>}, {@code <delete>}, {@code <sql>},
 * including {@code <![CDATA[...]]>} and injected {@code <script>} XML) against the bound Mapper method
 * parameters, {@code <bind>} variables, and {@code <foreach>} loop variables.
 * <p>
 * Unresolved variables are highlighted in red ({@link ProblemHighlightType#LIKE_UNKNOWN_SYMBOL},
 * default severity {@code ERROR}) with ranked quick-fixes listing actual available parameters.
 */
public class MapperXmlParameterInspection extends LocalInspectionTool {

    @Override
    public @Nullable String getStaticDescription() {
        return MybatisXBundle.message("mapperXml.inspection.unresolvedParam.description");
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
                } else if (element instanceof XmlAttributeValue attrValue) {
                    inspectOgnlAttributeValue(attrValue, holder, isOnTheFly);
                }
            }
        };
    }

    private static void inspectOgnlAttributeValue(@NotNull XmlAttributeValue attrValue,
                                                  @NotNull ProblemsHolder holder,
                                                  boolean isOnTheFly) {
        if (DumbService.isDumb(attrValue.getProject())) {
            return;
        }
        boolean isCollection = TestParamReferenceContributor.COLLECTION_ATTRIBUTE_VALUE.accepts(attrValue);
        if (!isCollection
            && !TestParamReferenceContributor.TEST_ATTRIBUTE_VALUE.accepts(attrValue)
            && !TestParamReferenceContributor.BIND_ATTRIBUTE_VALUE.accepts(attrValue)) {
            return;
        }
        for (PsiReference reference : attrValue.getReferences()) {
            if (!(reference instanceof TestParamReferenceContributor.TestParamReference testRef)) {
                continue;
            }
            String expr = testRef.getExpressionValue();
            if (expr.isEmpty() || expr.startsWith("@") || testRef.isSoft() || testRef.resolve() != null) {
                continue;
            }
            MapperParameterValidator.ValidationResult result = MapperParameterValidator.validate(
                attrValue, expr, true, false, isCollection
            );
            if (result.valid()) {
                continue;
            }
            TextRange relRange = testRef.getRangeInElement();
            String message = MapperParameterValidator.buildErrorMessage(expr, result);
            LocalQuickFix[] fixes = ParameterQuickFixFactory.createQuickFixes(
                expr, result.failingSegment(), result.suggestions(), relRange
            );
            ProblemDescriptor descriptor = holder.getManager().createProblemDescriptor(
                attrValue,
                relRange,
                message,
                ProblemHighlightType.LIKE_UNKNOWN_SYMBOL,
                isOnTheFly,
                fixes
            );
            holder.registerProblem(descriptor);
        }
    }

    private static void inspectXmlText(@NotNull XmlText xmlText,
                                       @NotNull ProblemsHolder holder,
                                       boolean isOnTheFly) {
        if (DumbService.isDumb(xmlText.getProject()) || !MapperXmlSqlInjector.isInsideStatementTag(xmlText)) {
            return;
        }
        String hostText = xmlText.getText();
        if (hostText == null || (!hostText.contains("#{") && !hostText.contains("${"))) {
            return;
        }
        List<TextRange> sqlRanges = MapperXmlSqlInjector.collectSqlRanges(xmlText);
        if (sqlRanges.isEmpty()) {
            return;
        }

        int hostLen = hostText.length();
        for (TextRange segRange : sqlRanges) {
            int segStart = Math.max(0, segRange.getStartOffset());
            int segEnd = Math.min(hostLen, segRange.getEndOffset());
            if (segStart >= segEnd) {
                continue;
            }
            String segment = hostText.substring(segStart, segEnd);
            if (!segment.contains("#{") && !segment.contains("${")) {
                continue;
            }
            List<ParsedPlaceholder> placeholders = HashMarkPlaceholderParser.parseAllPlaceholders(segment);
            for (ParsedPlaceholder parsed : placeholders) {
                TextRange varRange = parsed.variableRange();
                if (varRange == null) {
                    continue;
                }
                String varExpr = varRange.substring(segment);
                if (varExpr.isEmpty()) {
                    continue;
                }
                MapperParameterValidator.ValidationResult result = MapperParameterValidator.validate(
                    xmlText, varExpr, parsed.dollar(), parsed.dollar()
                );
                if (result.valid()) {
                    continue;
                }
                TextRange relRange = new TextRange(
                    segStart + varRange.getStartOffset(),
                    segStart + varRange.getEndOffset()
                );
                String message = MapperParameterValidator.buildErrorMessage(varExpr, result);
                LocalQuickFix[] fixes = ParameterQuickFixFactory.createQuickFixes(
                    varExpr, result.failingSegment(), result.suggestions(), relRange
                );
                ProblemDescriptor descriptor = holder.getManager().createProblemDescriptor(
                    xmlText,
                    relRange,
                    message,
                    ProblemHighlightType.LIKE_UNKNOWN_SYMBOL,
                    isOnTheFly,
                    fixes
                );
                holder.registerProblem(descriptor);
            }
        }
    }
}
