package com.baomidou.plugin.idea.mybatisx.sqlconvert.model;

import com.baomidou.plugin.idea.mybatisx.format.config.StylePreset;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * Formatting style modes selectable in the XML-to-SQL preview toolbar.
 */
public enum SqlFormatStyle {
    DEFAULT("sqlConvert.formatStyle.DEFAULT", null),
    STANDARD("sqlConvert.formatStyle.STANDARD", StylePreset.STANDARD),
    COMPACT("sqlConvert.formatStyle.COMPACT", StylePreset.COMPACT),
    ALIGNED("sqlConvert.formatStyle.ALIGNED", StylePreset.ALIGNED),
    SINGLE_LINE("sqlConvert.formatStyle.SINGLE_LINE", null),
    RAW("sqlConvert.formatStyle.RAW", null);

    private final String bundleKey;
    private final @Nullable StylePreset preset;

    SqlFormatStyle(@NotNull String bundleKey, @Nullable StylePreset preset) {
        this.bundleKey = bundleKey;
        this.preset = preset;
    }

    public @NotNull String getBundleKey() {
        return bundleKey;
    }

    public @Nullable StylePreset getPreset() {
        return preset;
    }

    public boolean isFormattingEnabled() {
        return this != RAW;
    }

    public static @NotNull SqlFormatStyle fromName(@Nullable String name, @NotNull SqlFormatStyle fallback) {
        if (name == null || name.isBlank()) {
            return fallback;
        }
        String normalized = name.trim().toUpperCase(Locale.ROOT);
        for (SqlFormatStyle style : values()) {
            if (style.name().equals(normalized)) {
                return style;
            }
        }
        return fallback;
    }
}
