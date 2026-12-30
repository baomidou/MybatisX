package com.baomidou.plugin.idea.mybatisx.sqlconvert.candidate;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A single clickable candidate value chip displayed beneath a variable input.
 */
public record VariableCandidate(
    @NotNull String value,
    @NotNull String displayLabel,
    @NotNull CandidateSource source,
    @Nullable String tooltip
) {
    public enum CandidateSource {
        PASTE,
        HISTORY,
        DB_RECENT,
        PRESET
    }

    public static VariableCandidate of(@NotNull String value, @NotNull CandidateSource source) {
        return new VariableCandidate(value, value, source, null);
    }

    public static VariableCandidate of(@NotNull String value,
                                       @NotNull String displayLabel,
                                       @NotNull CandidateSource source,
                                       @Nullable String tooltip) {
        return new VariableCandidate(value, displayLabel, source, tooltip);
    }
}
