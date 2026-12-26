package com.baomidou.plugin.idea.mybatisx.setting;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Logical category for configurable MyBatis XML tag and SQL syntax completion snippets.
 */
public enum SqlSnippetCategory {
    MYBATIS_TAG,
    SQL_SYNTAX,
    CUSTOM;

    public static @NotNull SqlSnippetCategory fromCode(@Nullable String code) {
        if (code == null || code.isBlank()) {
            return CUSTOM;
        }
        String normalized = code.trim();
        for (SqlSnippetCategory category : values()) {
            if (category.name().equalsIgnoreCase(normalized)) {
                return category;
            }
        }
        return CUSTOM;
    }
}
