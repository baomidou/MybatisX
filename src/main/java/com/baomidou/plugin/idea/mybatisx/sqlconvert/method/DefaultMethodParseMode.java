package com.baomidou.plugin.idea.mybatisx.sqlconvert.method;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * Controls how strictly Java {@code default} Mapper methods with non-SQL Java logic
 * (early-return guards, unrecognized calls, complex stream post-processing) are handled.
 */
public enum DefaultMethodParseMode {
    /**
     * Best-effort parsing: still shows "Run SQL", degrades unrecognized expressions to editable
     * variables, and displays warnings in the dialog for skipped Java logic.
     */
    LENIENT("sqlConvert.defaultParseMode.LENIENT"),

    /**
     * Strict mode: hides the "Run SQL" inlay hint whenever a {@code default} method contains
     * Java logic that cannot be faithfully represented in SQL alone.
     */
    STRICT("sqlConvert.defaultParseMode.STRICT");

    private final String bundleKey;

    DefaultMethodParseMode(@NotNull String bundleKey) {
        this.bundleKey = bundleKey;
    }

    public @NotNull String getBundleKey() {
        return bundleKey;
    }

    public static @NotNull DefaultMethodParseMode fromName(@Nullable String name) {
        if (name == null || name.isBlank()) {
            return LENIENT;
        }
        String normalized = name.trim().toUpperCase(Locale.ROOT);
        for (DefaultMethodParseMode mode : values()) {
            if (mode.name().equals(normalized)) {
                return mode;
            }
        }
        return LENIENT;
    }
}
