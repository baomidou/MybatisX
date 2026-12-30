package com.baomidou.plugin.idea.mybatisx.sqlconvert.sample;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Result of sampling recent real database values for SQL conversion variables.
 */
public record DbRecentSampleResult(
    boolean success,
    @NotNull List<SampleTuple> tuples,
    @NotNull Map<String, List<String>> valuesByVariable,
    @Nullable String sortColumnUsed,
    boolean degradedToSingleColumn,
    @Nullable String statusMessage
) {
    public record SampleTuple(
        @NotNull Map<String, String> valuesByVariable,
        @Nullable String timestampDisplay,
        @NotNull String summaryLabel
    ) {
        public SampleTuple(@NotNull Map<String, String> valuesByVariable,
                           @Nullable String timestampDisplay,
                           @NotNull String summaryLabel) {
            this.valuesByVariable = Collections.unmodifiableMap(new LinkedHashMap<>(valuesByVariable));
            this.timestampDisplay = timestampDisplay;
            this.summaryLabel = summaryLabel;
        }
    }

    public static DbRecentSampleResult empty(@Nullable String statusMessage) {
        return new DbRecentSampleResult(false, List.of(), Map.of(), null, false, statusMessage);
    }

    public boolean hasAnyData() {
        return !tuples.isEmpty() || !valuesByVariable.isEmpty();
    }
}
