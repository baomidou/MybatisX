package com.baomidou.plugin.idea.mybatisx.highlight.validation;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.MapperAnnotationSqlSupport;
import com.intellij.lang.annotation.AnnotationHolder;
import com.intellij.lang.annotation.Annotator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiNameValuePair;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * Validates SQL statements inside Java MyBatis annotations ({@code @Select}, {@code @Insert},
 * {@code @Update}, {@code @Delete}), including {@code <script>} blocks, text blocks, string arrays,
 * and concatenation, using the bound DataSource dialect, DB version, and cached schema metadata.
 * <p>
 * Controlled by the same toggle as Mapper XML ({@code MybatisXDataSourceState#isValidateTagSqlSyntax()}
 * and {@code SqlValidationMode}).
 */
public class MapperJavaAnnotationSqlSyntaxAnnotator implements Annotator, DumbAware {

    @Override
    public void annotate(@NotNull PsiElement element, @NotNull AnnotationHolder holder) {
        if (!MybatisXmlSqlSyntaxAnnotator.isMapperTagSqlValidationEnabled()) {
            return;
        }
        if (!(element instanceof PsiAnnotation annotation)) {
            return;
        }
        ProgressManager.checkCanceled();
        if (!MapperAnnotationSqlSupport.isStatementAnnotation(annotation)) {
            return;
        }

        PsiNameValuePair valuePair = MapperAnnotationSqlSupport.findValuePair(annotation);
        if (valuePair == null || valuePair.getValue() == null) {
            return;
        }

        List<AnnotationSqlValidationSupport.Fragment> fragments = new ArrayList<>();
        MapperAnnotationSqlSupport.collectJavaFragments(valuePair.getValue(), fragments, false);
        if (fragments.isEmpty()) {
            return;
        }

        PsiFile containingFile = annotation.getContainingFile();
        VirtualFile vf = containingFile != null ? containingFile.getVirtualFile() : null;
        String filePath = vf != null ? vf.getPath() : null;
        PsiMethod method = PsiTreeUtil.getParentOfType(annotation, PsiMethod.class, true);
        String statementId = method != null && !method.getName().isBlank() ? method.getName().trim() : null;
        AnnotationSqlValidationSupport.validateAndAnnotate(fragments, holder, filePath, statementId);
    }
}
