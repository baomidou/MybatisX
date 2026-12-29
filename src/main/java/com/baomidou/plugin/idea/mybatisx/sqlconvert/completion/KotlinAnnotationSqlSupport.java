package com.baomidou.plugin.idea.mybatisx.sqlconvert.completion;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.completion.MapperAnnotationSqlSupport.AnnotationSqlStatement;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Optional Kotlin SQL annotation support bridge registered only when the Kotlin plugin is enabled.
 * Keeps core classes free of direct {@code org.jetbrains.kotlin.*} imports.
 */
public interface KotlinAnnotationSqlSupport {

    boolean hasStatementAnnotation(@NotNull PsiFile file);

    @Nullable String resolveStatementIdAtOffset(@NotNull PsiFile file, int offset);

    @Nullable String findEnclosingStatementId(@NotNull PsiElement element);

    boolean isInsideStatementAnnotationLiteral(@NotNull PsiFile file, int hostOffset);

    @Nullable AnnotationSqlStatement resolveStatementAtOffset(@NotNull PsiFile file, int hostOffset);
}
