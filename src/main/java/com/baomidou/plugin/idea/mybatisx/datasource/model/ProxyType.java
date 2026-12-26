package com.baomidou.plugin.idea.mybatisx.datasource.model;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * Network proxy modes supported for direct JDBC connections and SSH bastion connections.
 */
public enum ProxyType {
    NONE("dataSource.proxyType.none"),
    IDE_PROXY("dataSource.proxyType.ideProxy"),
    SOCKS5("dataSource.proxyType.socks5"),
    HTTP("dataSource.proxyType.http");

    private final String bundleKey;

    ProxyType(@NotNull String bundleKey) {
        this.bundleKey = bundleKey;
    }

    public @NotNull String getBundleKey() {
        return bundleKey;
    }

    public static @NotNull ProxyType fromCode(@Nullable String code) {
        if (code == null || code.isBlank()) {
            return NONE;
        }
        try {
            return ProxyType.valueOf(code.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return NONE;
        }
    }
}
