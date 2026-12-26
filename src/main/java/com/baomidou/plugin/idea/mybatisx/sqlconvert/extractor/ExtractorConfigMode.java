package com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * Storage and merge strategy for query result data extractors (CSV formats, active extractor,
 * and custom Groovy/JS script directories).
 */
public enum ExtractorConfigMode {
    /**
     * Reuse DataGrip / IntelliJ Database plugin configuration directly.
     * MybatisX independent extractor configuration stays uninitialized.
     */
    SHARED_DATAGRIP("settings.dataExtractor.mode.sharedDataGrip"),

    /**
     * Store CSV formats, active extractor, and script directory strictly inside MybatisX.
     */
    MYBATISX_STANDALONE("settings.dataExtractor.mode.standalone"),

    /**
     * Merge DataGrip and MybatisX configurations: scripts are merged by name with MybatisX taking
     * precedence on conflicts; CSV formats and active extractor prefer MybatisX and fall back to DataGrip.
     */
    MERGED("settings.dataExtractor.mode.merged");

    private final String bundleKey;

    ExtractorConfigMode(@NotNull String bundleKey) {
        this.bundleKey = bundleKey;
    }

    public @NotNull String getBundleKey() {
        return bundleKey;
    }

    public static @NotNull ExtractorConfigMode fromCode(@Nullable String code, @NotNull ExtractorConfigMode fallback) {
        if (code == null || code.isBlank()) {
            return fallback;
        }
        try {
            return ExtractorConfigMode.valueOf(code.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return fallback;
        }
    }
}
