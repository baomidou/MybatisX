package com.baomidou.plugin.idea.mybatisx.format.config;

import java.util.Locale;

/**
 * Placement policy for MyBatis dynamic SQL XML tags ({@code <if>}, {@code <foreach>},
 * {@code <where>}, {@code <set>}, {@code <choose>}, {@code <trim>}, etc.) while keeping
 * the SQL inside tags aligned together with the surrounding main SQL.
 */
public enum DynamicTagAlignment {
    /** Place dynamic tags flush at column 0 (leftmost edge). */
    LEFTMOST,
    /** Align dynamic tags with the enclosing SQL block. */
    WITH_SQL;

    public static DynamicTagAlignment fromString(String value, DynamicTagAlignment defaultValue) {
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        for (DynamicTagAlignment alignment : values()) {
            if (alignment.name().equals(normalized)) {
                return alignment;
            }
        }
        throw new ConfigValidationException("mybatis.dynamicTagAlignment", "Unsupported dynamic tag alignment: " + value);
    }
}
