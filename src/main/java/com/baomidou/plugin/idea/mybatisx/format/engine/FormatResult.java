package com.baomidou.plugin.idea.mybatisx.format.engine;

import java.util.Collections;
import java.util.List;

/**
 * Formatting outcome including formatted text, resolved dialect, and non-fatal warnings.
 */
public final class FormatResult {
    private final String formattedText;
    private final String resolvedDialect;
    private final boolean dialectFallback;
    private final boolean degraded;
    private final boolean skipped;
    private final List<String> warnings;

    public FormatResult(String formattedText,
                        String resolvedDialect,
                        boolean dialectFallback,
                        boolean degraded,
                        boolean skipped,
                        List<String> warnings) {
        this.formattedText = formattedText;
        this.resolvedDialect = resolvedDialect;
        this.dialectFallback = dialectFallback;
        this.degraded = degraded;
        this.skipped = skipped;
        this.warnings = warnings == null ? List.of() : Collections.unmodifiableList(warnings);
    }

    public String getFormattedText() {
        return formattedText;
    }

    public String getResolvedDialect() {
        return resolvedDialect;
    }

    public boolean isDialectFallback() {
        return dialectFallback;
    }

    public boolean isDegraded() {
        return degraded;
    }

    public boolean isSkipped() {
        return skipped;
    }

    public List<String> getWarnings() {
        return warnings;
    }
}
