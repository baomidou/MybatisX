package com.baomidou.plugin.idea.mybatisx.sqlconvert.method;

import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Optional Kotlin caller-site SQL inspection and extraction bridge registered via
 * {@code withKotlin.xml} when {@code org.jetbrains.kotlin} is enabled.
 * Keeps core classes completely free of direct {@code org.jetbrains.kotlin.*} imports.
 */
public interface KotlinCallerSqlSupport {

    /**
     * Inspects a leaf identifier inside a Kotlin file to determine if it is the callee identifier
     * of a runnable Mapper or Service ChainWrapper call (used by the Kotlin Gutter LineMarker).
     */
    @Nullable CallerSqlExtractor.CallerTarget inspectLeafIdentifier(@NotNull PsiElement leafIdentifier);

    /**
     * Finds the innermost enclosing runnable Kotlin Mapper or Service ChainWrapper call at
     * {@code hostOffset} (used by the editor Action and Alt+Enter Intention).
     */
    @Nullable CallerSqlExtractor.CallerTarget findEnclosingCallAtOffset(@NotNull PsiFile file, int hostOffset);

    /**
     * Extracts a {@link MapperMethodSqlExtractor.ExtractedTarget} snapshot from a Kotlin call
     * expression PSI element. Must be called inside a read action.
     */
    @Nullable MapperMethodSqlExtractor.ExtractedTarget extract(@NotNull Project project, @NotNull PsiElement ktCallElement);
}
