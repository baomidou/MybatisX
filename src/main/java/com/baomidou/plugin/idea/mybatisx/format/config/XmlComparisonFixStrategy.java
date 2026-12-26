package com.baomidou.plugin.idea.mybatisx.format.config;

import java.util.Locale;

/**
 * Default quick-fix strategy for unescaped XML special symbols ({@code <}, {@code >}, {@code &})
 * inside MyBatis Mapper XML SQL statement bodies.
 */
public enum XmlComparisonFixStrategy {
    /**
     * Converts unescaped symbols to XML character entities ({@code &lt;}, {@code &gt;}, {@code &amp;}).
     */
    ENTITY,
    /**
     * Wraps unescaped symbols or operators in a CDATA section ({@code <![CDATA[...]]>}).
     */
    CDATA;

    public static XmlComparisonFixStrategy fromString(String raw) {
        if (raw == null || raw.isBlank()) {
            return ENTITY;
        }
        try {
            return valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return ENTITY;
        }
    }
}
