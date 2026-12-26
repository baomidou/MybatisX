package com.baomidou.plugin.idea.mybatisx.datasource.model;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * Database authentication mode for a standalone MyBatisX data source.
 */
public enum AuthType {
    USER_PASSWORD("dataSource.authType.userPassword"),
    NO_AUTH("dataSource.authType.noAuth");

    private final String bundleKey;

    AuthType(@NotNull String bundleKey) {
        this.bundleKey = bundleKey;
    }

    public @NotNull String getBundleKey() {
        return bundleKey;
    }

    public static @NotNull AuthType fromCode(@Nullable String code) {
        if (code == null || code.isBlank()) {
            return USER_PASSWORD;
        }
        try {
            return AuthType.valueOf(code.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return USER_PASSWORD;
        }
    }
}
