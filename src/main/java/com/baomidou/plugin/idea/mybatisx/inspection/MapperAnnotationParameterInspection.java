package com.baomidou.plugin.idea.mybatisx.inspection;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.injection.MapperAnnotationInjector;
import com.baomidou.plugin.idea.mybatisx.reference.HashMarkPlaceholderParser;
import com.baomidou.plugin.idea.mybatisx.reference.HashMarkPlaceholderParser.ParsedPlaceholder;
import com.intellij.codeInspection.LocalInspectionTool;
import com.intellij.codeInspection.LocalQuickFix;
import com.intellij.codeInspection.ProblemDescriptor;
import com.intellij.codeInspection.ProblemHighlightType;
import com.intellij.codeInspection.ProblemsHolder;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.ElementManipulators;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiAnnotationMemberValue;
import com.intellij.psi.PsiArrayInitializerMemberValue;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiLiteralExpression;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiNameValuePair;
import com.intellij.psi.PsiPolyadicExpression;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Validates {@code #{...}} and {@code ${...}} parameter placeholders inside plain (non-{@code <script>})
 * Java MyBatis statement annotations ({@code @Select}, {@code @Insert}, {@code @Update}, {@code @Delete}).
 * <p>
 * {@code <script>} annotations are skipped here because {@link MapperAnnotationInjector} injects Mapper XML
 * and {@link MapperXmlParameterInspection} validates them with full dynamic tag scope awareness.
 */
public class MapperAnnotationParameterInspection extends LocalInspectionTool {

    @Override
    public @Nullable String getStaticDescription() {
        return MybatisXBundle.message("mapperAnnotation.inspection.unresolvedParam.description");
    }

    @Override
    public @NotNull PsiElementVisitor buildVisitor(@NotNull ProblemsHolder holder, boolean isOnTheFly) {
        PsiFile file = holder.getFile();
        if (!(file instanceof PsiJavaFile) || DumbService.isDumb(file.getProject())) {
            return PsiElementVisitor.EMPTY_VISITOR;
        }
        return new PsiElementVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement element) {
                if (element instanceof PsiAnnotation annotation) {
                    inspectAnnotation(annotation, holder, isOnTheFly);
                }
            }
        };
    }

    private static void inspectAnnotation(@NotNull PsiAnnotation annotation,
                                          @NotNull ProblemsHolder holder,
                                          boolean isOnTheFly) {
        if (DumbService.isDumb(annotation.getProject()) || !MapperAnnotationInjector.isStatementAnnotation(annotation)) {
            return;
        }
        PsiMethod method = PsiTreeUtil.getParentOfType(annotation, PsiMethod.class);
        if (method == null || annotation.getParent() != method.getModifierList()) {
            return;
        }
        PsiNameValuePair valuePair = findValuePair(annotation);
        if (valuePair == null || valuePair.getValue() == null) {
            return;
        }

        List<PsiLiteralExpression> literals = new ArrayList<>();
        collectLiterals(valuePair.getValue(), literals);
        if (literals.isEmpty()) {
            return;
        }

        StringBuilder combined = new StringBuilder();
        for (PsiLiteralExpression literal : literals) {
            if (literal.getValue() instanceof String s) {
                combined.append(s);
            }
        }
        if (combined.toString().trim().toLowerCase(Locale.ROOT).startsWith("<script>")) {
            // <script> blocks are validated by MapperXmlParameterInspection on the injected XML
            return;
        }

        for (PsiLiteralExpression literal : literals) {
            inspectLiteral(literal, method, holder, isOnTheFly);
        }
    }

    private static void inspectLiteral(@NotNull PsiLiteralExpression literal,
                                       @NotNull PsiMethod method,
                                       @NotNull ProblemsHolder holder,
                                       boolean isOnTheFly) {
        String rawText = literal.getText();
        if (rawText == null || (!rawText.contains("#{") && !rawText.contains("${"))) {
            return;
        }
        TextRange valueRange = ElementManipulators.getValueTextRange(literal);
        int valStart = Math.max(0, Math.min(valueRange.getStartOffset(), rawText.length()));
        int valEnd = Math.max(valStart, Math.min(valueRange.getEndOffset(), rawText.length()));
        if (valStart >= valEnd) {
            return;
        }
        String slice = rawText.substring(valStart, valEnd);
        for (ParsedPlaceholder parsed : HashMarkPlaceholderParser.parseAllPlaceholders(slice)) {
            TextRange varRange = parsed.variableRange();
            if (varRange == null) {
                continue;
            }
            String varExpr = varRange.substring(slice);
            if (varExpr.isEmpty()) {
                continue;
            }
            MapperParameterValidator.ValidationResult result = MapperParameterValidator.validateForMethod(
                method, literal, varExpr, parsed.dollar(), parsed.dollar()
            );
            if (result.valid()) {
                continue;
            }
            TextRange relRange = new TextRange(
                valStart + varRange.getStartOffset(),
                valStart + varRange.getEndOffset()
            );
            String message = MapperParameterValidator.buildErrorMessage(varExpr, result);
            LocalQuickFix[] fixes = ParameterQuickFixFactory.createQuickFixes(
                varExpr, result.failingSegment(), result.suggestions(), relRange
            );
            ProblemDescriptor descriptor = holder.getManager().createProblemDescriptor(
                literal,
                relRange,
                message,
                ProblemHighlightType.LIKE_UNKNOWN_SYMBOL,
                isOnTheFly,
                fixes
            );
            holder.registerProblem(descriptor);
        }
    }

    private static @Nullable PsiNameValuePair findValuePair(@NotNull PsiAnnotation annotation) {
        for (PsiNameValuePair pair : annotation.getParameterList().getAttributes()) {
            String name = pair.getName();
            if (name == null || "value".equals(name)) {
                return pair;
            }
        }
        return null;
    }

    private static void collectLiterals(@NotNull PsiAnnotationMemberValue value,
                                        @NotNull List<PsiLiteralExpression> out) {
        if (value instanceof PsiLiteralExpression literal) {
            if (literal.getValue() instanceof String) {
                out.add(literal);
            }
        } else if (value instanceof PsiArrayInitializerMemberValue array) {
            for (PsiAnnotationMemberValue init : array.getInitializers()) {
                collectLiterals(init, out);
            }
        } else if (value instanceof PsiPolyadicExpression poly) {
            for (PsiElement operand : poly.getOperands()) {
                if (operand instanceof PsiLiteralExpression literal && literal.getValue() instanceof String) {
                    out.add(literal);
                }
            }
        }
    }
}
