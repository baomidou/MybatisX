package com.baomidou.plugin.idea.mybatisx.kotlin.highlight;

import com.baomidou.plugin.idea.mybatisx.highlight.validation.AnnotationSqlValidationSupport;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.MybatisXmlSqlSyntaxAnnotator;
import com.baomidou.plugin.idea.mybatisx.kotlin.completion.KotlinAnnotationSqlSupportImpl;
import com.intellij.lang.annotation.AnnotationHolder;
import com.intellij.lang.annotation.Annotator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.kotlin.psi.KtAnnotationEntry;
import org.jetbrains.kotlin.psi.KtExpression;
import org.jetbrains.kotlin.psi.KtFile;
import org.jetbrains.kotlin.psi.KtNamedFunction;

import java.util.ArrayList;
import java.util.List;

/**
 * Validates SQL statements inside Kotlin MyBatis annotations ({@code @Select}, {@code @Insert},
 * {@code @Update}, {@code @Delete}) using the bound DataSource dialect, DB version, and cached
 * schema metadata, skipping Kotlin string interpolation templates.
 * <p>
 * Loaded only via {@code withKotlin.xml} when {@code org.jetbrains.kotlin} is enabled.
 * Controlled by the same toggle as Mapper XML ({@code MybatisXDataSourceState#isValidateTagSqlSyntax()}
 * and {@code SqlValidationMode}).
 */
public class KotlinMapperAnnotationSqlSyntaxAnnotator implements Annotator, DumbAware {

    @Override
    public void annotate(@NotNull PsiElement element, @NotNull AnnotationHolder holder) {
        if (!MybatisXmlSqlSyntaxAnnotator.isMapperTagSqlValidationEnabled()) {
            return;
        }
        if (!(element instanceof KtAnnotationEntry entry)) {
            return;
        }
        if (!(entry.getContainingFile() instanceof KtFile ktFile)) {
            return;
        }
        ProgressManager.checkCanceled();
        if (!KotlinAnnotationSqlSupportImpl.isStatementAnnotation(entry, ktFile)) {
            return;
        }

        KtExpression valueExpr = KotlinAnnotationSqlSupportImpl.findValueExpression(entry);
        if (valueExpr == null) {
            return;
        }

        List<AnnotationSqlValidationSupport.Fragment> fragments = new ArrayList<>();
        if (!KotlinAnnotationSqlSupportImpl.collectFragments(valueExpr, fragments, false) || fragments.isEmpty()) {
            return;
        }

        VirtualFile vf = ktFile.getVirtualFile();
        String filePath = vf != null ? vf.getPath() : null;
        KtNamedFunction fn = PsiTreeUtil.getParentOfType(entry, KtNamedFunction.class, true);
        String statementId = fn != null && fn.getName() != null && !fn.getName().isBlank() ? fn.getName().trim() : null;
        AnnotationSqlValidationSupport.validateAndAnnotate(fragments, holder, filePath, statementId);
    }
}
