package com.baomidou.plugin.idea.mybatisx.kotlin.completion;

import com.baomidou.plugin.idea.mybatisx.highlight.validation.AnnotationSqlValidationSupport.Fragment;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.KotlinAnnotationSqlSupport;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.MapperAnnotationSqlSupport;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.MapperAnnotationSqlSupport.AnnotationSqlStatement;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.ElementManipulators;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.lexer.KtTokens;
import org.jetbrains.kotlin.psi.KtAnnotationEntry;
import org.jetbrains.kotlin.psi.KtBinaryExpression;
import org.jetbrains.kotlin.psi.KtCollectionLiteralExpression;
import org.jetbrains.kotlin.psi.KtExpression;
import org.jetbrains.kotlin.psi.KtFile;
import org.jetbrains.kotlin.psi.KtImportDirective;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtStringTemplateEntry;
import org.jetbrains.kotlin.psi.KtStringTemplateEntryWithExpression;
import org.jetbrains.kotlin.psi.KtStringTemplateExpression;
import org.jetbrains.kotlin.psi.ValueArgument;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Kotlin plugin implementation of {@link KotlinAnnotationSqlSupport}.
 * Loaded only via {@code withKotlin.xml} when {@code org.jetbrains.kotlin} is enabled.
 */
public final class KotlinAnnotationSqlSupportImpl implements KotlinAnnotationSqlSupport {

    private static final Set<String> STATEMENT_ANNOTATION_NAMES = Set.of("Select", "Insert", "Update", "Delete");
    private static final String MYBATIS_ANNOTATIONS_PKG = "org.apache.ibatis.annotations";
    private static final String MYBATIS_ANNOTATIONS_PREFIX = MYBATIS_ANNOTATIONS_PKG + ".";

    @Override
    public boolean hasStatementAnnotation(@NotNull PsiFile file) {
        if (!(file instanceof KtFile ktFile)) {
            return false;
        }
        if (!mayImportOrMentionMybatisStatementAnnotation(ktFile)) {
            return false;
        }
        for (KtAnnotationEntry entry : PsiTreeUtil.findChildrenOfType(ktFile, KtAnnotationEntry.class)) {
            if (isStatementAnnotation(entry, ktFile)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public @Nullable String resolveStatementIdAtOffset(@NotNull PsiFile file, int offset) {
        if (!(file instanceof KtFile ktFile)) {
            return null;
        }
        int len = ktFile.getTextLength();
        if (len <= 0) {
            return null;
        }
        int safeOffset = Math.max(0, Math.min(offset, len - 1));
        PsiElement leaf = ktFile.findElementAt(safeOffset);
        return leaf != null ? findEnclosingStatementId(leaf) : null;
    }

    @Override
    public @Nullable String findEnclosingStatementId(@NotNull PsiElement element) {
        PsiFile file = element.getContainingFile();
        if (!(file instanceof KtFile ktFile)) {
            return null;
        }
        KtNamedFunction fn = PsiTreeUtil.getParentOfType(element, KtNamedFunction.class, false);
        if (fn == null) {
            return null;
        }
        for (KtAnnotationEntry entry : fn.getAnnotationEntries()) {
            if (isStatementAnnotation(entry, ktFile)) {
                String name = fn.getName();
                return (name == null || name.isBlank()) ? null : name.trim();
            }
        }
        return null;
    }

    @Override
    public boolean isInsideStatementAnnotationLiteral(@NotNull PsiFile file, int hostOffset) {
        return resolveStatementAtOffset(file, hostOffset) != null;
    }

    @Override
    public @Nullable AnnotationSqlStatement resolveStatementAtOffset(@NotNull PsiFile file, int hostOffset) {
        if (!(file instanceof KtFile ktFile)) {
            return null;
        }
        int len = ktFile.getTextLength();
        if (len <= 0) {
            return null;
        }
        int probe = Math.max(0, Math.min(hostOffset, len - 1));
        PsiElement leaf = ktFile.findElementAt(probe);
        KtStringTemplateExpression str = leaf != null
            ? PsiTreeUtil.getParentOfType(leaf, KtStringTemplateExpression.class, false)
            : null;
        if (str == null && probe > 0) {
            PsiElement prev = ktFile.findElementAt(probe - 1);
            if (prev != null) {
                str = PsiTreeUtil.getParentOfType(prev, KtStringTemplateExpression.class, false);
            }
        }
        if (str == null) {
            return null;
        }
        KtAnnotationEntry entry = PsiTreeUtil.getParentOfType(str, KtAnnotationEntry.class, true);
        if (entry == null || !isStatementAnnotation(entry, ktFile)) {
            return null;
        }
        KtExpression valueExpr = findValueExpression(entry);
        if (valueExpr == null || !PsiTreeUtil.isAncestor(valueExpr, str, false)) {
            return null;
        }
        List<Fragment> fragments = new ArrayList<>();
        if (!collectFragments(valueExpr, fragments, true)) {
            return null;
        }
        KtNamedFunction fn = PsiTreeUtil.getParentOfType(entry, KtNamedFunction.class, true);
        String statementId = fn != null && fn.getName() != null && !fn.getName().isBlank() ? fn.getName().trim() : null;
        return MapperAnnotationSqlSupport.buildStatementFromFragments(ktFile, statementId, fragments, hostOffset);
    }

    public static boolean isStatementAnnotation(@NotNull KtAnnotationEntry entry, @NotNull KtFile ktFile) {
        var callee = entry.getCalleeExpression();
        if (callee == null) {
            return false;
        }
        String text = callee.getText().trim();
        if (text.startsWith(MYBATIS_ANNOTATIONS_PREFIX)) {
            return STATEMENT_ANNOTATION_NAMES.contains(text.substring(MYBATIS_ANNOTATIONS_PREFIX.length()));
        }
        for (KtImportDirective directive : ktFile.getImportDirectives()) {
            if (directive.getImportedFqName() == null) {
                continue;
            }
            String fq = directive.getImportedFqName().asString();
            if (MYBATIS_ANNOTATIONS_PKG.equals(fq) && directive.isAllUnder()
                && STATEMENT_ANNOTATION_NAMES.contains(text)) {
                return true;
            }
            if (fq.startsWith(MYBATIS_ANNOTATIONS_PREFIX)) {
                String simple = fq.substring(MYBATIS_ANNOTATIONS_PREFIX.length());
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

    public static @Nullable KtExpression findValueExpression(@NotNull KtAnnotationEntry entry) {
        for (ValueArgument arg : entry.getValueArguments()) {
            if (!arg.isNamed() || (arg.getArgumentName() != null && "value".equals(arg.getArgumentName().getAsName().asString()))) {
                return arg.getArgumentExpression();
            }
        }
        return null;
    }

    public static boolean collectFragments(@NotNull KtExpression expr,
                                           @NotNull List<Fragment> out,
                                           boolean allowEmpty) {
        if (expr instanceof KtStringTemplateExpression str) {
            return addStringFragment(str, "", out, allowEmpty);
        }
        if (expr instanceof KtCollectionLiteralExpression collection) {
            for (KtExpression inner : collection.getInnerExpressions()) {
                if (inner instanceof KtStringTemplateExpression str) {
                    if (!addStringFragment(str, "\n", out, allowEmpty)) {
                        return false;
                    }
                } else {
                    return false;
                }
            }
            return true;
        }
        if (expr instanceof KtBinaryExpression) {
            return collectPlusParts(expr, out, allowEmpty);
        }
        return false;
    }

    private static boolean collectPlusParts(@Nullable KtExpression expr,
                                            @NotNull List<Fragment> out,
                                            boolean allowEmpty) {
        if (expr instanceof KtStringTemplateExpression str) {
            return addStringFragment(str, "", out, allowEmpty);
        }
        if (expr instanceof KtBinaryExpression bin && bin.getOperationToken() == KtTokens.PLUS) {
            return collectPlusParts(bin.getLeft(), out, allowEmpty)
                && collectPlusParts(bin.getRight(), out, allowEmpty);
        }
        return false;
    }

    private static boolean addStringFragment(@NotNull KtStringTemplateExpression str,
                                             @NotNull String joinSuffix,
                                             @NotNull List<Fragment> out,
                                             boolean allowEmpty) {
        for (KtStringTemplateEntry entry : str.getEntries()) {
            if (entry instanceof KtStringTemplateEntryWithExpression) {
                return false;
            }
        }
        TextRange range = ElementManipulators.getValueTextRange(str);
        if (allowEmpty || !range.isEmpty()) {
            boolean unescape = !str.getText().startsWith("\"\"\"");
            out.add(new Fragment(str, range, joinSuffix, unescape));
        }
        return true;
    }

    private static boolean mayImportOrMentionMybatisStatementAnnotation(@NotNull KtFile ktFile) {
        for (KtImportDirective directive : ktFile.getImportDirectives()) {
            if (directive.getImportedFqName() == null) {
                continue;
            }
            String fq = directive.getImportedFqName().asString();
            if (MYBATIS_ANNOTATIONS_PKG.equals(fq) || fq.startsWith(MYBATIS_ANNOTATIONS_PREFIX)) {
                return true;
            }
        }
        return ktFile.getText().contains(MYBATIS_ANNOTATIONS_PREFIX);
    }
}
