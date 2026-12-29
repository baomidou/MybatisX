package com.baomidou.plugin.idea.mybatisx.sqlconvert.method;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * Controls how MyBatis-Plus logical deletion is applied when generating SQL from a Mapper
 * {@code default} Wrapper method.
 */
public enum LogicDeleteMode {
    /**
     * Automatically detects {@code @TableLogic} on the entity/superclasses and falls back to
     * {@code application*.yml/properties} global MyBatis-Plus logic-delete configuration.
     */
    AUTO("sqlConvert.logicDeleteMode.AUTO"),

    /**
     * Forces logical-delete semantics even if {@code @TableLogic} is not detected on the entity
     * (falling back to configured default column and values).
     */
    LOGIC_DELETE("sqlConvert.logicDeleteMode.LOGIC_DELETE"),

    /**
     * Ignores logical deletion completely (queries include deleted rows; {@code delete} emits
     * physical {@code DELETE FROM}).
     */
    PHYSICAL("sqlConvert.logicDeleteMode.PHYSICAL");

    private final String bundleKey;

    LogicDeleteMode(@NotNull String bundleKey) {
        this.bundleKey = bundleKey;
    }

    public @NotNull String getBundleKey() {
        return bundleKey;
    }

    public static @NotNull LogicDeleteMode fromName(@Nullable String name) {
        if (name == null || name.isBlank()) {
            return AUTO;
        }
        String normalized = name.trim().toUpperCase(Locale.ROOT);
        for (LogicDeleteMode mode : values()) {
            if (mode.name().equals(normalized)) {
                return mode;
            }
        }
        return AUTO;
    }
}
