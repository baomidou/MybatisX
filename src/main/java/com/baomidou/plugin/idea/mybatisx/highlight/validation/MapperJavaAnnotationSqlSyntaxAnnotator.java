package com.baomidou.plugin.idea.mybatisx.highlight.validation;

import com.baomidou.plugin.idea.mybatisx.highlight.SqlLanguageResolver;
import com.baomidou.plugin.idea.mybatisx.injection.MapperAnnotationInjector;
import com.intellij.lang.annotation.AnnotationHolder;
import com.intellij.lang.annotation.Annotator;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.ElementManipulators;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiAnnotationMemberValue;
import com.intellij.psi.PsiArrayInitializerMemberValue;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiLiteralExpression;
import com.intellij.psi.PsiNameValuePair;
import com.intellij.psi.PsiPolyadicExpression;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * Validates SQL statements inside Java MyBatis annotations ({@code @Select}, {@code @Insert},
 * {@code @Update}, {@code @Delete}), including {@code <script>} blocks, string arrays, and concatenation.
 * <p>
 * Disabled by default; controlled by {@code MybatisXSettings#isSqlSyntaxValidationEnabled()}.
 */
public class MapperJavaAnnotationSqlSyntaxAnnotator implements Annotator {

    @Override
    public void annotate(@NotNull PsiElement element, @NotNull AnnotationHolder holder) {
        if (!SqlLanguageResolver.isSqlSyntaxValidationEnabled()) {
            return;
        }
        if (!(element instanceof PsiAnnotation annotation)) {
            return;
        }
        if (DumbService.isDumb(element.getProject()) || !MapperAnnotationInjector.isStatementAnnotation(annotation)) {
            return;
        }

        PsiNameValuePair valuePair = findValuePair(annotation);
        if (valuePair == null || valuePair.getValue() == null) {
            return;
        }

        List<AnnotationSqlValidationSupport.Fragment> fragments = new ArrayList<>();
        collectFragments(valuePair.getValue(), fragments);
        AnnotationSqlValidationSupport.validateAndAnnotate(fragments, holder);
    }

    private static PsiNameValuePair findValuePair(@NotNull PsiAnnotation annotation) {
        for (PsiNameValuePair pair : annotation.getParameterList().getAttributes()) {
            String name = pair.getName();
            if (name == null || "value".equals(name)) {
                return pair;
            }
        }
        return null;
    }

    private static void collectFragments(@NotNull PsiAnnotationMemberValue value,
                                         @NotNull List<AnnotationSqlValidationSupport.Fragment> out) {
        if (value instanceof PsiLiteralExpression literal) {
            addLiteral(literal, "", out);
        } else if (value instanceof PsiArrayInitializerMemberValue array) {
            for (PsiAnnotationMemberValue init : array.getInitializers()) {
                if (init instanceof PsiLiteralExpression literal) {
                    addLiteral(literal, "\n", out);
                } else if (init instanceof PsiPolyadicExpression poly) {
                    collectPolyadic(poly, "\n", out);
                }
            }
        } else if (value instanceof PsiPolyadicExpression poly) {
            collectPolyadic(poly, "", out);
        }
    }

    private static void collectPolyadic(@NotNull PsiPolyadicExpression poly,
                                        @NotNull String trailingJoin,
                                        @NotNull List<AnnotationSqlValidationSupport.Fragment> out) {
        int before = out.size();
        for (PsiElement operand : poly.getOperands()) {
            if (operand instanceof PsiLiteralExpression literal) {
                addLiteral(literal, "", out);
            }
        }
        if (!trailingJoin.isEmpty() && out.size() > before) {
            int lastIdx = out.size() - 1;
            AnnotationSqlValidationSupport.Fragment last = out.get(lastIdx);
            out.set(lastIdx, new AnnotationSqlValidationSupport.Fragment(last.host(), last.valueRange(), trailingJoin));
        }
    }

    private static void addLiteral(@NotNull PsiLiteralExpression literal,
                                   @NotNull String joinSuffix,
                                   @NotNull List<AnnotationSqlValidationSupport.Fragment> out) {
        if (!(literal.getValue() instanceof String)) {
            return;
        }
        TextRange range = ElementManipulators.getValueTextRange(literal);
        if (!range.isEmpty()) {
            out.add(new AnnotationSqlValidationSupport.Fragment(literal, range, joinSuffix));
        }
    }
}
