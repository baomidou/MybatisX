package com.baomidou.plugin.idea.mybatisx.format.ide;

import com.baomidou.plugin.idea.mybatisx.format.SqlFormatterFacade;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiFile;
import com.intellij.psi.codeStyle.CodeStyleSettings;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Optional Kotlin SQL annotation formatting bridge registered only when the Kotlin plugin is enabled.
 * Keeps {@link MybatisSqlPostFormatProcessor} free of direct {@code org.jetbrains.kotlin.*} references.
 */
public interface KotlinAnnotationSqlFormatter {

    @NotNull
    List<MybatisSqlPostFormatProcessor.Replacement> collectReplacements(@NotNull PsiFile file,
                                                                        @NotNull Document document,
                                                                        @NotNull TextRange range,
                                                                        @NotNull SqlFormatterFacade facade,
                                                                        @NotNull CodeStyleSettings settings,
                                                                        @Nullable Integer adaptiveInsertWidth);
}
