package com.baomidou.plugin.idea.mybatisx.service;

import com.intellij.psi.PsiClass;
import org.jetbrains.annotations.NotNull;

import java.util.Optional;

/**
 * Optional Kotlin class resolution bridge registered only when the Kotlin plugin is enabled.
 */
public interface KotlinClassResolver {

    Optional<PsiClass> findClass(@NotNull String qualifiedName);

    PsiClass @NotNull [] findClasses(@NotNull String qualifiedName);
}
