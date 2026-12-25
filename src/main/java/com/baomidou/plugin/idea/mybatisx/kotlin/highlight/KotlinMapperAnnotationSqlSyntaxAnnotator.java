package com.baomidou.plugin.idea.mybatisx.kotlin.highlight;

import com.baomidou.plugin.idea.mybatisx.highlight.SqlLanguageResolver;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.AnnotationSqlValidationSupport;
import com.intellij.lang.annotation.AnnotationHolder;
import com.intellij.lang.annotation.Annotator;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.ElementManipulators;
import com.intellij.psi.PsiElement;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.lexer.KtTokens;
import org.jetbrains.kotlin.psi.KtAnnotationEntry;
import org.jetbrains.kotlin.psi.KtBinaryExpression;
import org.jetbrains.kotlin.psi.KtCollectionLiteralExpression;
import org.jetbrains.kotlin.psi.KtExpression;
import org.jetbrains.kotlin.psi.KtFile;
import org.jetbrains.kotlin.psi.KtImportDirective;
import org.jetbrains.kotlin.psi.KtStringTemplateEntry;
import org.jetbrains.kotlin.psi.KtStringTemplateEntryWithExpression;
import org.jetbrains.kotlin.psi.KtStringTemplateExpression;
import org.jetbrains.kotlin.psi.ValueArgument;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Validates SQL statements inside Kotlin MyBatis annotations ({@code @Select}, {@code @Insert},
 * {@code @Update}, {@code @Delete}), skipping Kotlin string interpolation templates.
 * <p>
 * Loaded only via {@code withKotlin.xml} when {@code org.jetbrains.kotlin} is enabled.
 * Disabled by default; controlled by {@code MybatisXSettings#isSqlSyntaxValidationEnabled()}.
 */
public class KotlinMapperAnnotationSqlSyntaxAnnotator implements Annotator {

    private static final Set<String> STATEMENT_ANNOTATION_NAMES = Set.of("Select", "Insert", "Update", "Delete");
    private static final String MYBATIS_ANNOTATIONS_PKG = "org.apache.ibatis.annotations.";

    @Override
    public void annotate(@NotNull PsiElement element, @NotNull AnnotationHolder holder) {
        if (!SqlLanguageResolver.isSqlSyntaxValidationEnabled()) {
            return;
        }
        if (!(element instanceof KtAnnotationEntry entry)) {
            return;
        }
        if (DumbService.isDumb(element.getProject()) || !(entry.getContainingFile() instanceof KtFile ktFile)) {
            return;
        }
        if (!isStatementAnnotation(entry, ktFile)) {
            return;
        }

        KtExpression valueExpr = findValueExpression(entry);
        if (valueExpr == null) {
            return;
        }

        List<AnnotationSqlValidationSupport.Fragment> fragments = new ArrayList<>();
        if (!collectFragments(valueExpr, fragments)) {
            return;
        }
        AnnotationSqlValidationSupport.validateAndAnnotate(fragments, holder);
    }

    private static @Nullable KtExpression findValueExpression(@NotNull KtAnnotationEntry entry) {
        for (ValueArgument arg : entry.getValueArguments()) {
            if (!arg.isNamed() || (arg.getArgumentName() != null && "value".equals(arg.getArgumentName().getAsName().asString()))) {
                return arg.getArgumentExpression();
            }
        }
        return null;
    }

    private static boolean collectFragments(@NotNull KtExpression expr,
                                            @NotNull List<AnnotationSqlValidationSupport.Fragment> out) {
        if (expr instanceof KtStringTemplateExpression str) {
            return addStringFragment(str, "", out);
        }
        if (expr instanceof KtCollectionLiteralExpression collection) {
            for (KtExpression inner : collection.getInnerExpressions()) {
                if (inner instanceof KtStringTemplateExpression str) {
                    if (!addStringFragment(str, "\n", out)) {
                        return false;
                    }
                } else {
                    return false;
                }
            }
            return true;
        }
        if (expr instanceof KtBinaryExpression) {
            return collectPlusParts(expr, out);
        }
        return false;
    }

    private static boolean collectPlusParts(@Nullable KtExpression expr,
                                            @NotNull List<AnnotationSqlValidationSupport.Fragment> out) {
        if (expr instanceof KtStringTemplateExpression str) {
            return addStringFragment(str, "", out);
        }
        if (expr instanceof KtBinaryExpression bin && bin.getOperationToken() == KtTokens.PLUS) {
            return collectPlusParts(bin.getLeft(), out) && collectPlusParts(bin.getRight(), out);
        }
        return false;
    }

    private static boolean addStringFragment(@NotNull KtStringTemplateExpression str,
                                             @NotNull String joinSuffix,
                                             @NotNull List<AnnotationSqlValidationSupport.Fragment> out) {
        for (KtStringTemplateEntry entry : str.getEntries()) {
            if (entry instanceof KtStringTemplateEntryWithExpression) {
                // Skip strings containing Kotlin template expressions ($foo / ${bar}) to prevent false positives.
                return false;
            }
        }
        TextRange range = ElementManipulators.getValueTextRange(str);
        if (!range.isEmpty()) {
            out.add(new AnnotationSqlValidationSupport.Fragment(str, range, joinSuffix));
        }
        return true;
    }

    private static boolean isStatementAnnotation(@NotNull KtAnnotationEntry entry, @NotNull KtFile ktFile) {
        var callee = entry.getCalleeExpression();
        if (callee == null) {
            return false;
        }
        String text = callee.getText();
        if (text.startsWith(MYBATIS_ANNOTATIONS_PKG)) {
            return STATEMENT_ANNOTATION_NAMES.contains(text.substring(MYBATIS_ANNOTATIONS_PKG.length()));
        }
        for (KtImportDirective directive : ktFile.getImportDirectives()) {
            if (directive.getImportedFqName() == null) {
                continue;
            }
            String fq = directive.getImportedFqName().asString();
            if ("org.apache.ibatis.annotations".equals(fq) && directive.isAllUnder()
                && STATEMENT_ANNOTATION_NAMES.contains(text)) {
                return true;
            }
            if (fq.startsWith(MYBATIS_ANNOTATIONS_PKG)) {
                String simple = fq.substring(MYBATIS_ANNOTATIONS_PKG.length());
                if (STATEMENT_ANNOTATION_NAMES.contains(simple)) {
                    String alias = directive.getAliasName();
                    String effectiveName = (alias != null && !alias.isBlank()) ? alias : simple;
                    if (effectiveName.equals(text)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }
}
