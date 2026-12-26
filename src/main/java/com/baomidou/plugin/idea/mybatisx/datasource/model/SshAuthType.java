package com.baomidou.plugin.idea.mybatisx.datasource.model;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * SSH tunnel authentication methods supported by MyBatisX standalone data sources.
 */
public enum SshAuthType {
    PASSWORD("dataSource.sshAuth.password"),
    KEY_PAIR("dataSource.sshAuth.keyPair"),
    OPENSSH_CONFIG("dataSource.sshAuth.openSshConfig");

    private final String bundleKey;

    SshAuthType(@NotNull String bundleKey) {
        this.bundleKey = bundleKey;
    }

    public @NotNull String getBundleKey() {
        return bundleKey;
    }

    public static @NotNull SshAuthType fromCode(@Nullable String code) {
        if (code == null || code.isBlank()) {
            return PASSWORD;
        }
        try {
            return SshAuthType.valueOf(code.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return PASSWORD;
        }
    }
}
