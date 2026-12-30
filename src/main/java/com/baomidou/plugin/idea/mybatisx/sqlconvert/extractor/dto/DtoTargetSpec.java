package com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.dto;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Target DTO metadata used for both instantiation code generation and new DTO class source generation.
 */
public record DtoTargetSpec(
    @NotNull String className,
    @Nullable String packageName,
    boolean existingClass,
    @NotNull DtoGenerationStyle style,
    @NotNull DtoGenerationStyle recommendedStyle,
    boolean hasBuilder,
    boolean hasNoArgConstructor,
    boolean hasAllArgsConstructor,
    boolean isRecord,
    @NotNull List<String> constructorFieldOrder,
    @NotNull List<DtoFieldSpec> fields,
    int totalResultColumns,
    int matchedColumnCount
) {
    public @NotNull DtoTargetSpec withStyle(@NotNull DtoGenerationStyle newStyle) {
        return new DtoTargetSpec(
            className,
            packageName,
            existingClass,
            newStyle,
            recommendedStyle,
            hasBuilder,
            hasNoArgConstructor,
            hasAllArgsConstructor,
            isRecord,
            constructorFieldOrder,
            fields,
            totalResultColumns,
            matchedColumnCount
        );
    }
}
