package com.baomidou.plugin.idea.mybatisx.sqlconvert.method;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlStatementSource;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Optional Kotlin Mapper method SQL extraction bridge registered via {@code withKotlin.xml}
 * when {@code org.jetbrains.kotlin} is enabled. Keeps core classes free of direct
 * {@code org.jetbrains.kotlin.*} imports.
 */
public interface KotlinMapperMethodSqlSupport {

    record ExtractedMethodTarget(
        @NotNull SqlStatementSource source,
        @Nullable VirtualFile virtualFile
    ) {
    }

    /**
     * Finds an enclosing Kotlin Mapper method ({@code KtNamedFunction} inside an interface)
     * at {@code hostOffset} that is backed by either a statement annotation
     * ({@code @Select/@Insert/@Update/@Delete}) or a Mapper XML statement tag.
     */
    @Nullable PsiElement findTargetFunctionAtOffset(@NotNull PsiFile file, int hostOffset);

    /**
     * Extracts a {@link SqlStatementSource} snapshot from a Kotlin Mapper function PSI element.
     * Must be called inside a read action.
     */
    @Nullable ExtractedMethodTarget extract(@NotNull Project project, @NotNull PsiElement ktFunctionElement);
}
