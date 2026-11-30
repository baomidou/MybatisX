package com.baomidou.plugin.idea.mybatisx.setting;

import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * UI language preference for MyBatisX configuration and action controls.
 */
public enum PluginLanguage {
    FOLLOW_IDE,
    ENGLISH,
    CHINESE;

    /**
     * Parses a persisted language code into {@link PluginLanguage}, defaulting to {@link #FOLLOW_IDE}.
     */
    public static PluginLanguage fromCode(@Nullable String code) {
        if (code == null || code.isBlank()) {
            return FOLLOW_IDE;
        }
        String normalized = code.trim().toUpperCase(Locale.ROOT);
        return switch (normalized) {
            case "EN", "ENGLISH", "EN_US", "EN_GB" -> ENGLISH;
            case "ZH", "ZH_CN", "ZH-CN", "ZH_HANS", "CHINESE", "SIMPLIFIED_CHINESE" -> CHINESE;
            case "AUTO", "FOLLOW_IDE", "IDE", "DEFAULT" -> FOLLOW_IDE;
            default -> FOLLOW_IDE;
        };
    }
}
