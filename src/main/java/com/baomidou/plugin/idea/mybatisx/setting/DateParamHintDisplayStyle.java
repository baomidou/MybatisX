package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * Display style for inline date/time parameter inlay hints in MyBatis Mapper XML.
 */
public enum DateParamHintDisplayStyle {

    /**
     * Pattern style (default): e.g. {@code yyyy-MM-dd HH:mm:ss} / {@code yyyy-MM-dd}.
     */
    FORMAT("settings.dateParam.displayStyle.FORMAT"),

    /**
     * Concrete sample value style: e.g. {@code 2026-12-26 14:35:20} / {@code 2026-12-26}.
     */
    EXAMPLE("settings.dateParam.displayStyle.EXAMPLE"),

    /**
     * Semantic label style: e.g. {@code 年月日时分秒} / {@code 仅年月日}.
     */
    LABEL("settings.dateParam.displayStyle.LABEL");

    private final String bundleKey;

    DateParamHintDisplayStyle(@NotNull String bundleKey) {
        this.bundleKey = bundleKey;
    }

    public @NotNull String getBundleKey() {
        return bundleKey;
    }

    public @NotNull String getDisplayName() {
        return MybatisXBundle.message(bundleKey);
    }

    public static @NotNull DateParamHintDisplayStyle fromString(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return FORMAT;
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        for (DateParamHintDisplayStyle value : values()) {
            if (value.name().equals(normalized)) {
                return value;
            }
        }
        return FORMAT;
    }
}
