package com.baomidou.plugin.idea.mybatisx.setting;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Strategy for choosing the default {@code item} attribute name when inserting
 * a {@code <foreach>} completion template.
 */
public enum ForeachItemNamingStrategy {
    /**
     * Derive a singular item variable name from the collection name (e.g. {@code tagCodes -> code},
     * {@code orderIds -> id}, {@code boxLocationList -> boxLocation}), falling back to {@code item}.
     */
    SMART_SINGULAR,
    /**
     * Always use {@code item}.
     */
    FIXED_ITEM,
    /**
     * Pre-fill the smart singular name inside an interactive template hotspot so pressing Tab lets
     * the user rename it and pressing Enter jumps directly to the tag body.
     */
    INTERACTIVE_PLACEHOLDER;

    public static @NotNull ForeachItemNamingStrategy fromCode(@Nullable String code) {
        if (code == null || code.isBlank()) {
            return SMART_SINGULAR;
        }
        String normalized = code.trim();
        for (ForeachItemNamingStrategy strategy : values()) {
            if (strategy.name().equalsIgnoreCase(normalized)) {
                return strategy;
            }
        }
        return SMART_SINGULAR;
    }
}
