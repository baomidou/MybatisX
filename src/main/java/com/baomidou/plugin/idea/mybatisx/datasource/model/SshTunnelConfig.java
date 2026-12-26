package com.baomidou.plugin.idea.mybatisx.datasource.model;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.Serializable;
import java.util.Locale;
import java.util.Objects;

/**
 * Persistent SSH tunnel configuration (supports direct bastion, multi-hop jump host / ProxyJump,
 * password / private-key / OpenSSH config authentication, and routing SSH over HTTP/SOCKS5 proxy).
 * <p>
 * Security: Contains ZERO password or passphrase fields. All secrets are stored via
 * {@link com.baomidou.plugin.idea.mybatisx.datasource.storage.DataSourceSecretStore}.
 */
public class SshTunnelConfig implements Serializable {

    public static final String HOST_KEY_NO = "NO";
    public static final String HOST_KEY_ACCEPT_NEW = "ACCEPT_NEW";
    public static final String HOST_KEY_YES = "YES";

    private boolean enabled;
    private String host = "";
    private int port = 22;
    private String username = "";
    private String authType = SshAuthType.PASSWORD.name();
    private String privateKeyPath = "";
    private String openSshConfigPath = "";
    private String hostKeyCheckingMode = HOST_KEY_NO;
    private String knownHostsPath = "";
    private int connectTimeoutSeconds = 15;
    private int keepAliveIntervalSeconds = 30;
    private boolean useProxyForSsh = true;
    private String passwordStoragePolicy = PasswordStoragePolicy.FOREVER.name();

    // Optional multi-hop jump host (bastion -> jump -> target SSH -> DB)
    private boolean jumpHostEnabled;
    private String jumpHost = "";
    private int jumpPort = 22;
    private String jumpUsername = "";
    private String jumpAuthType = SshAuthType.PASSWORD.name();
    private String jumpPrivateKeyPath = "";

    public SshTunnelConfig() {
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public @NotNull String getHost() {
        return host == null ? "" : host;
    }

    public void setHost(@Nullable String host) {
        this.host = host == null ? "" : host.trim();
    }

    public int getPort() {
        return port > 0 && port <= 65535 ? port : 22;
    }

    public void setPort(int port) {
        this.port = port > 0 && port <= 65535 ? port : 22;
    }

    public @NotNull String getUsername() {
        return username == null ? "" : username;
    }

    public void setUsername(@Nullable String username) {
        this.username = username == null ? "" : username.trim();
    }

    public @NotNull String getAuthType() {
        return authType == null || authType.isBlank() ? SshAuthType.PASSWORD.name() : authType;
    }

    public void setAuthType(@Nullable String authType) {
        this.authType = SshAuthType.fromCode(authType).name();
    }

    public @NotNull SshAuthType getAuthTypeOption() {
        return SshAuthType.fromCode(authType);
    }

    public void setAuthTypeOption(@Nullable SshAuthType type) {
        this.authType = (type == null ? SshAuthType.PASSWORD : type).name();
    }

    public @NotNull String getPrivateKeyPath() {
        return privateKeyPath == null ? "" : privateKeyPath;
    }

    public void setPrivateKeyPath(@Nullable String privateKeyPath) {
        this.privateKeyPath = privateKeyPath == null ? "" : privateKeyPath.trim();
    }

    public @NotNull String getOpenSshConfigPath() {
        return openSshConfigPath == null ? "" : openSshConfigPath;
    }

    public void setOpenSshConfigPath(@Nullable String openSshConfigPath) {
        this.openSshConfigPath = openSshConfigPath == null ? "" : openSshConfigPath.trim();
    }

    public @NotNull String getHostKeyCheckingMode() {
        if (hostKeyCheckingMode == null || hostKeyCheckingMode.isBlank()) {
            return HOST_KEY_NO;
        }
        String norm = hostKeyCheckingMode.trim().toUpperCase(Locale.ROOT);
        if (HOST_KEY_YES.equals(norm) || HOST_KEY_ACCEPT_NEW.equals(norm)) {
            return norm;
        }
        return HOST_KEY_NO;
    }

    public void setHostKeyCheckingMode(@Nullable String hostKeyCheckingMode) {
        if (hostKeyCheckingMode == null || hostKeyCheckingMode.isBlank()) {
            this.hostKeyCheckingMode = HOST_KEY_NO;
            return;
        }
        String norm = hostKeyCheckingMode.trim().toUpperCase(Locale.ROOT);
        if (HOST_KEY_YES.equals(norm) || HOST_KEY_ACCEPT_NEW.equals(norm) || HOST_KEY_NO.equals(norm)) {
            this.hostKeyCheckingMode = norm;
        } else {
            this.hostKeyCheckingMode = HOST_KEY_NO;
        }
    }

    public @NotNull String getKnownHostsPath() {
        return knownHostsPath == null ? "" : knownHostsPath;
    }

    public void setKnownHostsPath(@Nullable String knownHostsPath) {
        this.knownHostsPath = knownHostsPath == null ? "" : knownHostsPath.trim();
    }

    public int getConnectTimeoutSeconds() {
        return connectTimeoutSeconds > 0 ? connectTimeoutSeconds : 15;
    }

    public void setConnectTimeoutSeconds(int connectTimeoutSeconds) {
        this.connectTimeoutSeconds = connectTimeoutSeconds > 0 ? Math.min(connectTimeoutSeconds, 300) : 15;
    }

    public int getKeepAliveIntervalSeconds() {
        return Math.max(0, keepAliveIntervalSeconds);
    }

    public void setKeepAliveIntervalSeconds(int keepAliveIntervalSeconds) {
        this.keepAliveIntervalSeconds = Math.max(0, Math.min(keepAliveIntervalSeconds, 600));
    }

    public boolean isUseProxyForSsh() {
        return useProxyForSsh;
    }

    public void setUseProxyForSsh(boolean useProxyForSsh) {
        this.useProxyForSsh = useProxyForSsh;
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

    public boolean isJumpHostEnabled() {
        return jumpHostEnabled;
    }

    public void setJumpHostEnabled(boolean jumpHostEnabled) {
        this.jumpHostEnabled = jumpHostEnabled;
    }

    public @NotNull String getJumpHost() {
        return jumpHost == null ? "" : jumpHost;
    }

    public void setJumpHost(@Nullable String jumpHost) {
        this.jumpHost = jumpHost == null ? "" : jumpHost.trim();
    }

    public int getJumpPort() {
        return jumpPort > 0 && jumpPort <= 65535 ? jumpPort : 22;
    }

    public void setJumpPort(int jumpPort) {
        this.jumpPort = jumpPort > 0 && jumpPort <= 65535 ? jumpPort : 22;
    }

    public @NotNull String getJumpUsername() {
        return jumpUsername == null ? "" : jumpUsername;
    }

    public void setJumpUsername(@Nullable String jumpUsername) {
        this.jumpUsername = jumpUsername == null ? "" : jumpUsername.trim();
    }

    public @NotNull String getJumpAuthType() {
        return SshAuthType.fromCode(jumpAuthType).name();
    }

    public void setJumpAuthType(@Nullable String jumpAuthType) {
        this.jumpAuthType = SshAuthType.fromCode(jumpAuthType).name();
    }

    public @NotNull SshAuthType getJumpAuthTypeOption() {
        return SshAuthType.fromCode(jumpAuthType);
    }

    public @NotNull String getJumpPrivateKeyPath() {
        return jumpPrivateKeyPath == null ? "" : jumpPrivateKeyPath;
    }

    public void setJumpPrivateKeyPath(@Nullable String jumpPrivateKeyPath) {
        this.jumpPrivateKeyPath = jumpPrivateKeyPath == null ? "" : jumpPrivateKeyPath.trim();
    }

    public @NotNull SshTunnelConfig copy() {
        SshTunnelConfig copy = new SshTunnelConfig();
        copy.enabled = this.enabled;
        copy.host = this.getHost();
        copy.port = this.getPort();
        copy.username = this.getUsername();
        copy.authType = this.getAuthType();
        copy.privateKeyPath = this.getPrivateKeyPath();
        copy.openSshConfigPath = this.getOpenSshConfigPath();
        copy.hostKeyCheckingMode = this.getHostKeyCheckingMode();
        copy.knownHostsPath = this.getKnownHostsPath();
        copy.connectTimeoutSeconds = this.getConnectTimeoutSeconds();
        copy.keepAliveIntervalSeconds = this.getKeepAliveIntervalSeconds();
        copy.useProxyForSsh = this.useProxyForSsh;
        copy.passwordStoragePolicy = this.getPasswordStoragePolicy();
        copy.jumpHostEnabled = this.jumpHostEnabled;
        copy.jumpHost = this.getJumpHost();
        copy.jumpPort = this.getJumpPort();
        copy.jumpUsername = this.getJumpUsername();
        copy.jumpAuthType = this.getJumpAuthType();
        copy.jumpPrivateKeyPath = this.getJumpPrivateKeyPath();
        return copy;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof SshTunnelConfig that)) return false;
        return enabled == that.enabled
            && getPort() == that.getPort()
            && getConnectTimeoutSeconds() == that.getConnectTimeoutSeconds()
            && getKeepAliveIntervalSeconds() == that.getKeepAliveIntervalSeconds()
            && useProxyForSsh == that.useProxyForSsh
            && jumpHostEnabled == that.jumpHostEnabled
            && getJumpPort() == that.getJumpPort()
            && Objects.equals(getHost(), that.getHost())
            && Objects.equals(getUsername(), that.getUsername())
            && Objects.equals(getAuthType(), that.getAuthType())
            && Objects.equals(getPrivateKeyPath(), that.getPrivateKeyPath())
            && Objects.equals(getOpenSshConfigPath(), that.getOpenSshConfigPath())
            && Objects.equals(getHostKeyCheckingMode(), that.getHostKeyCheckingMode())
            && Objects.equals(getKnownHostsPath(), that.getKnownHostsPath())
            && Objects.equals(getPasswordStoragePolicy(), that.getPasswordStoragePolicy())
            && Objects.equals(getJumpHost(), that.getJumpHost())
            && Objects.equals(getJumpUsername(), that.getJumpUsername())
            && Objects.equals(getJumpAuthType(), that.getJumpAuthType())
            && Objects.equals(getJumpPrivateKeyPath(), that.getJumpPrivateKeyPath());
    }

    @Override
    public int hashCode() {
        return Objects.hash(
            enabled, getHost(), getPort(), getUsername(), getAuthType(), getPrivateKeyPath(),
            getOpenSshConfigPath(), getHostKeyCheckingMode(), getKnownHostsPath(),
            getConnectTimeoutSeconds(), getKeepAliveIntervalSeconds(), useProxyForSsh,
            getPasswordStoragePolicy(), jumpHostEnabled, getJumpHost(), getJumpPort(),
            getJumpUsername(), getJumpAuthType(), getJumpPrivateKeyPath()
        );
    }

    @Override
    public String toString() {
        return "SshTunnelConfig{enabled=" + enabled
            + ", host='" + getHost() + '\''
            + ", port=" + getPort()
            + ", user='" + getUsername() + '\''
            + ", auth=" + getAuthType()
            + (jumpHostEnabled ? ", jumpHost='" + getJumpHost() + ":" + getJumpPort() + '\'' : "")
            + '}';
    }
}
