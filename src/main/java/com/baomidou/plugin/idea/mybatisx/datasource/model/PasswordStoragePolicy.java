package com.baomidou.plugin.idea.mybatisx.datasource.model;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * Controls how passwords and passphrases are stored in compliance with IntelliJ Platform guidelines:
 * <ul>
 *   <li>{@link #FOREVER}: Stored exclusively in IntelliJ's {@code PasswordSafe} (OS keychain / KeePass), never in XML.</li>
 *   <li>{@link #SESSION}: Kept only in memory ({@code char[]}) for the current IDE session and wiped on dispose.</li>
 *   <li>{@link #NEVER}: Never stored; prompts the user securely when connecting.</li>
 * </ul>
 */
public enum PasswordStoragePolicy {
    FOREVER("dataSource.passwordPolicy.forever"),
    SESSION("dataSource.passwordPolicy.session"),
    NEVER("dataSource.passwordPolicy.never");

    private final String bundleKey;

    PasswordStoragePolicy(@NotNull String bundleKey) {
        this.bundleKey = bundleKey;
    }

    public @NotNull String getBundleKey() {
        return bundleKey;
    }

    public static @NotNull PasswordStoragePolicy fromCode(@Nullable String code) {
        if (code == null || code.isBlank()) {
            return FOREVER;
        }
        try {
            return PasswordStoragePolicy.valueOf(code.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return FOREVER;
        }
    }
}
