package com.baomidou.plugin.idea.mybatisx.datasource.model;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.Serializable;
import java.util.Objects;

/**
 * Persistent network proxy configuration (Direct / IDE Proxy / SOCKS5 / HTTP CONNECT).
 * <p>
 * Security: Contains ZERO password fields. Proxy passwords are stored exclusively via
 * {@link com.baomidou.plugin.idea.mybatisx.datasource.storage.DataSourceSecretStore}.
 */
public class NetworkProxyConfig implements Serializable {

    private String type = ProxyType.NONE.name();
    private String host = "";
    private int port = 1080;
    private boolean authEnabled;
    private String username = "";
    private String passwordStoragePolicy = PasswordStoragePolicy.FOREVER.name();

    public NetworkProxyConfig() {
    }

    public @NotNull String getType() {
        return ProxyType.fromCode(type).name();
    }

    public void setType(@Nullable String type) {
        this.type = ProxyType.fromCode(type).name();
    }

    public @NotNull ProxyType getTypeOption() {
        return ProxyType.fromCode(type);
    }

    public void setTypeOption(@Nullable ProxyType typeOption) {
        this.type = (typeOption == null ? ProxyType.NONE : typeOption).name();
    }

    public @NotNull String getHost() {
        return host == null ? "" : host;
    }

    public void setHost(@Nullable String host) {
        this.host = host == null ? "" : host.trim();
    }

    public int getPort() {
        if (port > 0 && port <= 65535) {
            return port;
        }
        return getTypeOption() == ProxyType.HTTP ? 8080 : 1080;
    }

    public void setPort(int port) {
        this.port = port > 0 && port <= 65535 ? port : (getTypeOption() == ProxyType.HTTP ? 8080 : 1080);
    }

    public boolean isAuthEnabled() {
        return authEnabled;
    }

    public void setAuthEnabled(boolean authEnabled) {
        this.authEnabled = authEnabled;
    }

    public @NotNull String getUsername() {
        return username == null ? "" : username;
    }

    public void setUsername(@Nullable String username) {
        this.username = username == null ? "" : username.trim();
    }

    public @NotNull String getPasswordStoragePolicy() {
        return PasswordStoragePolicy.fromCode(passwordStoragePolicy).name();
    }

    public void setPasswordStoragePolicy(@Nullable String passwordStoragePolicy) {
        this.passwordStoragePolicy = PasswordStoragePolicy.fromCode(passwordStoragePolicy).name();
    }

    public @NotNull PasswordStoragePolicy getPasswordStoragePolicyOption() {
        return PasswordStoragePolicy.fromCode(passwordStoragePolicy);
    }

    public boolean isActive() {
        ProxyType t = getTypeOption();
        if (t == ProxyType.NONE) {
            return false;
        }
        if (t == ProxyType.IDE_PROXY) {
            return true;
        }
        return !getHost().isBlank();
    }

    public @NotNull NetworkProxyConfig copy() {
        NetworkProxyConfig copy = new NetworkProxyConfig();
        copy.type = this.getType();
        copy.host = this.getHost();
        copy.port = this.getPort();
        copy.authEnabled = this.authEnabled;
        copy.username = this.getUsername();
        copy.passwordStoragePolicy = this.getPasswordStoragePolicy();
        return copy;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof NetworkProxyConfig that)) return false;
        return getPort() == that.getPort()
            && authEnabled == that.authEnabled
            && Objects.equals(getType(), that.getType())
            && Objects.equals(getHost(), that.getHost())
            && Objects.equals(getUsername(), that.getUsername())
            && Objects.equals(getPasswordStoragePolicy(), that.getPasswordStoragePolicy());
    }

    @Override
    public int hashCode() {
        return Objects.hash(getType(), getHost(), getPort(), authEnabled, getUsername(), getPasswordStoragePolicy());
    }

    @Override
    public String toString() {
        return "NetworkProxyConfig{type=" + getType()
            + ", host='" + getHost() + '\''
            + ", port=" + getPort()
            + ", auth=" + authEnabled + '}';
    }
}
