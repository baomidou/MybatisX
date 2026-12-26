package com.baomidou.plugin.idea.mybatisx.datasource.network;

import com.baomidou.plugin.idea.mybatisx.datasource.model.MybatisXDataSourceConfig;
import com.baomidou.plugin.idea.mybatisx.datasource.model.ProxyType;
import com.baomidou.plugin.idea.mybatisx.datasource.model.SecretMasker;
import com.baomidou.plugin.idea.mybatisx.datasource.model.SshAuthType;
import com.baomidou.plugin.idea.mybatisx.datasource.model.SshTunnelConfig;
import com.baomidou.plugin.idea.mybatisx.datasource.network.IdeProxyResolver.ResolvedProxy;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.diagnostic.Logger;
import com.jcraft.jsch.ConfigRepository;
import com.jcraft.jsch.JSch;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.OpenSSHConfig;
import com.jcraft.jsch.Proxy;
import com.jcraft.jsch.ProxyHTTP;
import com.jcraft.jsch.ProxySOCKS5;
import com.jcraft.jsch.Session;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages SSH local port-forwarding tunnels (single-hop bastion, multi-hop jump host / ProxyJump,
 * OpenSSH {@code ~/.ssh/config}, and SSH over HTTP/SOCKS5/IDE proxy) with safe lifecycle cleanup.
 */
public final class SshTunnelManager implements Disposable {

    private static final Logger LOG = Logger.getInstance(SshTunnelManager.class);

    public record SshResolvedSecrets(@Nullable String sshPassword,
                                     @Nullable String sshPassphrase,
                                     @Nullable String jumpPassword,
                                     @Nullable String jumpPassphrase,
                                     @Nullable ResolvedProxy proxy) {
        public @NotNull List<String> allSecretValues() {
            List<String> list = new ArrayList<>();
            addIfPresent(list, sshPassword);
            addIfPresent(list, sshPassphrase);
            addIfPresent(list, jumpPassword);
            addIfPresent(list, jumpPassphrase);
            if (proxy != null) {
                addIfPresent(list, proxy.password());
            }
            return list;
        }

        private static void addIfPresent(@NotNull List<String> list, @Nullable String value) {
            if (value != null && !value.isEmpty()) {
                list.add(value);
            }
        }
    }

    private static final class ActiveTunnel {
        final String fingerprint;
        final @Nullable Session jumpSession;
        final Session primarySession;
        final int localPort;

        ActiveTunnel(@NotNull String fingerprint,
                     @Nullable Session jumpSession,
                     @NotNull Session primarySession,
                     int localPort) {
            this.fingerprint = fingerprint;
            this.jumpSession = jumpSession;
            this.primarySession = primarySession;
            this.localPort = localPort;
        }

        boolean isAlive() {
            boolean primaryOk = primarySession.isConnected();
            boolean jumpOk = jumpSession == null || jumpSession.isConnected();
            return primaryOk && jumpOk;
        }

        void disconnectQuietly() {
            try {
                if (primarySession.isConnected()) {
                    primarySession.disconnect();
                }
            } catch (Exception ignored) {
            }
            if (jumpSession != null) {
                try {
                    if (jumpSession.isConnected()) {
                        jumpSession.disconnect();
                    }
                } catch (Exception ignored) {
                }
            }
        }
    }

    private final Map<String, ActiveTunnel> pooledTunnels = new ConcurrentHashMap<>();
    private final Map<String, Object> tunnelLocks = new ConcurrentHashMap<>();

    public static @NotNull SshTunnelManager getInstance() {
        return ApplicationManager.getApplication().getService(SshTunnelManager.class);
    }

    /**
     * Opens (or reuses when {@code reusePooled} is true) an SSH tunnel forwarding
     * {@code 127.0.0.1:<localPort>} to {@code targetHost:targetPort}.
     */
    public @NotNull TunnelEndpoint openTunnel(@NotNull MybatisXDataSourceConfig dsConfig,
                                              @NotNull String targetHost,
                                              int targetPort,
                                              @NotNull SshResolvedSecrets secrets,
                                              boolean reusePooled) throws IOException {
        SshTunnelConfig ssh = dsConfig.getSsh();
        if (!ssh.isEnabled()) {
            return TunnelEndpoint.direct(targetHost, targetPort);
        }

        if (!reusePooled) {
            ActiveTunnel ephemeral = createTunnel(ssh, targetHost, targetPort, secrets);
            return TunnelEndpoint.tunneled("127.0.0.1", ephemeral.localPort, ephemeral::disconnectQuietly);
        }

        String poolKey = dsConfig.getId();
        String fingerprint = buildFingerprint(ssh, targetHost, targetPort, secrets.proxy());
        Object lock = tunnelLocks.computeIfAbsent(poolKey, k -> new Object());
        synchronized (lock) {
            ActiveTunnel existing = pooledTunnels.get(poolKey);
            if (existing != null && existing.fingerprint.equals(fingerprint) && existing.isAlive()) {
                return TunnelEndpoint.tunneled("127.0.0.1", existing.localPort, null);
            }
            if (existing != null) {
                existing.disconnectQuietly();
                pooledTunnels.remove(poolKey);
            }
            ActiveTunnel created = createTunnel(ssh, targetHost, targetPort, secrets);
            pooledTunnels.put(poolKey, created);
            return TunnelEndpoint.tunneled("127.0.0.1", created.localPort, null);
        }
    }

    /**
     * Closes and removes any pooled SSH tunnel for the given DataSource ID.
     */
    public void invalidateTunnel(@Nullable String dataSourceId) {
        if (dataSourceId == null || dataSourceId.isBlank()) {
            return;
        }
        ActiveTunnel removed = pooledTunnels.remove(dataSourceId);
        if (removed != null) {
            removed.disconnectQuietly();
        }
    }

    private @NotNull ActiveTunnel createTunnel(@NotNull SshTunnelConfig ssh,
                                               @NotNull String targetDbHost,
                                               int targetDbPort,
                                               @NotNull SshResolvedSecrets secrets) throws IOException {
        Session jumpSession = null;
        Session primarySession = null;
        try {
            int timeoutMs = ssh.getConnectTimeoutSeconds() * 1000;
            int keepAliveMs = ssh.getKeepAliveIntervalSeconds() * 1000;
            Proxy jschProxy = ssh.isUseProxyForSsh() ? buildJschProxy(secrets.proxy()) : null;

            String primaryHost = ssh.getHost();
            int primaryPort = ssh.getPort();
            String primaryUser = ssh.getUsername();
            String primaryKeyPath = ssh.getPrivateKeyPath();
            String openSshProxyJump = null;

            // Optional OpenSSH ~/.ssh/config resolution
            OpenSSHConfig openSshConfig = null;
            if (ssh.getAuthTypeOption() == SshAuthType.OPENSSH_CONFIG) {
                Path cfgPath = resolveOpenSshConfigPath(ssh.getOpenSshConfigPath());
                if (!Files.isRegularFile(cfgPath)) {
                    throw new IOException("OpenSSH config file not found: " + cfgPath);
                }
                openSshConfig = OpenSSHConfig.parseFile(cfgPath.toAbsolutePath().toString());
                ConfigRepository.Config hostCfg = openSshConfig.getConfig(primaryHost);
                if (hostCfg != null) {
                    if (hostCfg.getHostname() != null && !hostCfg.getHostname().isBlank()) {
                        primaryHost = hostCfg.getHostname().trim();
                    }
                    if (hostCfg.getPort() > 0) {
                        primaryPort = hostCfg.getPort();
                    }
                    if ((primaryUser == null || primaryUser.isBlank()) && hostCfg.getUser() != null) {
                        primaryUser = hostCfg.getUser().trim();
                    }
                    String identityFile = hostCfg.getValue("IdentityFile");
                    if (identityFile != null && !identityFile.isBlank()) {
                        primaryKeyPath = identityFile.trim();
                    }
                    openSshProxyJump = hostCfg.getValue("ProxyJump");
                }
            }

            if (primaryHost == null || primaryHost.isBlank()) {
                throw new IOException("SSH host is empty");
            }
            if (primaryUser == null || primaryUser.isBlank()) {
                primaryUser = System.getProperty("user.name", "root");
            }

            // Optional multi-hop jump host (explicit UI jump host OR OpenSSH ProxyJump)
            String connectHostForPrimary = primaryHost;
            int connectPortForPrimary = primaryPort;
            Proxy proxyForPrimary = jschProxy;

            if (ssh.isJumpHostEnabled() && !ssh.getJumpHost().isBlank()) {
                JSch jumpJsch = new JSch();
                configureKnownHosts(jumpJsch, ssh);
                String jUser = ssh.getJumpUsername().isBlank() ? primaryUser : ssh.getJumpUsername();
                configureAuthIdentity(jumpJsch, ssh.getJumpAuthTypeOption(), ssh.getJumpPrivateKeyPath(), secrets.jumpPassphrase());
                jumpSession = jumpJsch.getSession(jUser, ssh.getJumpHost(), ssh.getJumpPort());
                applySessionOptions(jumpSession, ssh, timeoutMs, keepAliveMs, jschProxy);
                if (ssh.getJumpAuthTypeOption() == SshAuthType.PASSWORD && secrets.jumpPassword() != null) {
                    jumpSession.setPassword(secrets.jumpPassword());
                }
                jumpSession.connect(timeoutMs);
                int jumpLocalPort = jumpSession.setPortForwardingL("127.0.0.1", 0, primaryHost, primaryPort);
                connectHostForPrimary = "127.0.0.1";
                connectPortForPrimary = jumpLocalPort;
                proxyForPrimary = null; // Proxy already applied on outermost jump hop
            } else if (openSshConfig != null && openSshProxyJump != null && !openSshProxyJump.isBlank()
                && !"none".equalsIgnoreCase(openSshProxyJump.trim())) {
                String firstJump = openSshProxyJump.split(",")[0].trim();
                JumpTarget jt = parseJumpSpec(firstJump, openSshConfig, primaryUser);
                JSch jumpJsch = new JSch();
                configureKnownHosts(jumpJsch, ssh);
                jumpJsch.setConfigRepository(openSshConfig);
                if (jt.identityFile() != null && !jt.identityFile().isBlank()) {
                    addIdentityExpanded(jumpJsch, jt.identityFile(), secrets.jumpPassphrase() != null ? secrets.jumpPassphrase() : secrets.sshPassphrase());
                }
                jumpSession = jumpJsch.getSession(jt.user(), jt.host(), jt.port());
                applySessionOptions(jumpSession, ssh, timeoutMs, keepAliveMs, jschProxy);
                if (secrets.jumpPassword() != null) {
                    jumpSession.setPassword(secrets.jumpPassword());
                }
                jumpSession.connect(timeoutMs);
                int jumpLocalPort = jumpSession.setPortForwardingL("127.0.0.1", 0, primaryHost, primaryPort);
                connectHostForPrimary = "127.0.0.1";
                connectPortForPrimary = jumpLocalPort;
                proxyForPrimary = null;
            }

            // Primary SSH bastion session
            JSch primaryJsch = new JSch();
            configureKnownHosts(primaryJsch, ssh);
            if (openSshConfig != null) {
                primaryJsch.setConfigRepository(openSshConfig);
            }
            if (ssh.getAuthTypeOption() == SshAuthType.KEY_PAIR) {
                configureAuthIdentity(primaryJsch, SshAuthType.KEY_PAIR, primaryKeyPath, secrets.sshPassphrase());
            } else if (ssh.getAuthTypeOption() == SshAuthType.OPENSSH_CONFIG) {
                if (primaryKeyPath != null && !primaryKeyPath.isBlank()) {
                    addIdentityExpanded(primaryJsch, primaryKeyPath, secrets.sshPassphrase());
                } else {
                    addDefaultSshIdentitiesIfPresent(primaryJsch, secrets.sshPassphrase());
                }
            }

            primarySession = primaryJsch.getSession(primaryUser, connectHostForPrimary, connectPortForPrimary);
            applySessionOptions(primarySession, ssh, timeoutMs, keepAliveMs, proxyForPrimary);
            if (secrets.sshPassword() != null && !secrets.sshPassword().isEmpty()
                && (ssh.getAuthTypeOption() == SshAuthType.PASSWORD || ssh.getAuthTypeOption() == SshAuthType.OPENSSH_CONFIG)) {
                primarySession.setPassword(secrets.sshPassword());
            }
            primarySession.connect(timeoutMs);

            int localPort = primarySession.setPortForwardingL("127.0.0.1", 0, targetDbHost, targetDbPort);
            String fp = buildFingerprint(ssh, targetDbHost, targetDbPort, secrets.proxy());
            return new ActiveTunnel(fp, jumpSession, primarySession, localPort);
        } catch (Throwable ex) {
            if (primarySession != null && primarySession.isConnected()) {
                try {
                    primarySession.disconnect();
                } catch (Exception ignored) {
                }
            }
            if (jumpSession != null && jumpSession.isConnected()) {
                try {
                    jumpSession.disconnect();
                } catch (Exception ignored) {
                }
            }
            String maskedMsg = SecretMasker.maskExceptionMessage(
                ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName(),
                secrets.allSecretValues()
            );
            LOG.warn("SSH tunnel creation failed for host " + ssh.getHost() + ": " + maskedMsg);
            throw new IOException("SSH tunnel failed: " + maskedMsg, ex);
        }
    }

    private static void applySessionOptions(@NotNull Session session,
                                            @NotNull SshTunnelConfig ssh,
                                            int timeoutMs,
                                            int keepAliveMs,
                                            @Nullable Proxy proxy) throws JSchException {
        String checkingMode = switch (ssh.getHostKeyCheckingMode()) {
            case SshTunnelConfig.HOST_KEY_YES -> "yes";
            case SshTunnelConfig.HOST_KEY_ACCEPT_NEW -> "accept-new";
            default -> "no";
        };
        session.setConfig("StrictHostKeyChecking", checkingMode);
        session.setConfig("PreferredAuthentications", "publickey,keyboard-interactive,password");
        session.setTimeout(timeoutMs);
        if (keepAliveMs > 0) {
            session.setServerAliveInterval(keepAliveMs);
            session.setServerAliveCountMax(3);
        }
        if (proxy != null) {
            session.setProxy(proxy);
        }
    }

    private static void configureKnownHosts(@NotNull JSch jsch, @NotNull SshTunnelConfig ssh) {
        if (SshTunnelConfig.HOST_KEY_NO.equals(ssh.getHostKeyCheckingMode())) {
            return;
        }
        Path knownHosts = ssh.getKnownHostsPath().isBlank()
            ? Path.of(System.getProperty("user.home", "."), ".ssh", "known_hosts")
            : expandHomePath(ssh.getKnownHostsPath());
        if (Files.isRegularFile(knownHosts)) {
            try {
                jsch.setKnownHosts(knownHosts.toAbsolutePath().toString());
            } catch (JSchException ex) {
                LOG.debug("Could not load known_hosts: " + knownHosts, ex);
            }
        }
    }

    private static void configureAuthIdentity(@NotNull JSch jsch,
                                              @NotNull SshAuthType authType,
                                              @Nullable String keyPath,
                                              @Nullable String passphrase) throws IOException, JSchException {
        if (authType != SshAuthType.KEY_PAIR) {
            return;
        }
        if (keyPath == null || keyPath.isBlank()) {
            throw new IOException("SSH private key path is required for Key Pair authentication");
        }
        addIdentityExpanded(jsch, keyPath, passphrase);
    }

    private static void addIdentityExpanded(@NotNull JSch jsch,
                                            @NotNull String keyPath,
                                            @Nullable String passphrase) throws IOException, JSchException {
        Path expanded = expandHomePath(keyPath);
        if (!Files.isRegularFile(expanded)) {
            throw new IOException("SSH private key file not found: " + expanded);
        }
        String abs = expanded.toAbsolutePath().toString();
        if (passphrase != null && !passphrase.isEmpty()) {
            jsch.addIdentity(abs, passphrase);
        } else {
            jsch.addIdentity(abs);
        }
    }

    private static void addDefaultSshIdentitiesIfPresent(@NotNull JSch jsch, @Nullable String passphrase) {
        Path sshDir = Path.of(System.getProperty("user.home", "."), ".ssh");
        for (String name : List.of("id_ed25519", "id_ecdsa", "id_rsa")) {
            Path candidate = sshDir.resolve(name);
            if (Files.isRegularFile(candidate)) {
                try {
                    addIdentityExpanded(jsch, candidate.toString(), passphrase);
                } catch (Exception ex) {
                    LOG.debug("Skipping default SSH key " + candidate + ": " + ex.getMessage());
                }
            }
        }
    }

    private static @Nullable Proxy buildJschProxy(@Nullable ResolvedProxy resolved) {
        if (resolved == null) {
            return null;
        }
        if (resolved.protocol() == ProxyType.SOCKS5) {
            ProxySOCKS5 socks = new ProxySOCKS5(resolved.host(), resolved.port());
            if (resolved.hasAuth()) {
                socks.setUserPasswd(resolved.username(), resolved.password() != null ? resolved.password() : "");
            }
            return socks;
        }
        if (resolved.protocol() == ProxyType.HTTP) {
            ProxyHTTP http = new ProxyHTTP(resolved.host(), resolved.port());
            if (resolved.hasAuth()) {
                http.setUserPasswd(resolved.username(), resolved.password() != null ? resolved.password() : "");
            }
            return http;
        }
        return null;
    }

    private static @NotNull Path resolveOpenSshConfigPath(@Nullable String customPath) {
        if (customPath != null && !customPath.isBlank()) {
            return expandHomePath(customPath);
        }
        return Path.of(System.getProperty("user.home", "."), ".ssh", "config");
    }

    public static @NotNull Path expandHomePath(@NotNull String rawPath) {
        String trimmed = rawPath.trim();
        if (trimmed.equals("~")) {
            return Path.of(System.getProperty("user.home", "."));
        }
        if (trimmed.startsWith("~/") || trimmed.startsWith("~\\")) {
            return Path.of(System.getProperty("user.home", "."), trimmed.substring(2));
        }
        return Path.of(trimmed);
    }

    private static @NotNull JumpTarget parseJumpSpec(@NotNull String spec,
                                                     @NotNull OpenSSHConfig openSshConfig,
                                                     @NotNull String fallbackUser) {
        String user = null;
        String rest = spec.trim();
        int at = rest.indexOf('@');
        if (at > 0) {
            user = rest.substring(0, at).trim();
            rest = rest.substring(at + 1).trim();
        }
        String hostAlias = rest;
        int port = -1;
        int colon = rest.lastIndexOf(':');
        if (colon > 0 && !rest.endsWith("]")) {
            try {
                port = Integer.parseInt(rest.substring(colon + 1).trim());
                hostAlias = rest.substring(0, colon).trim();
            } catch (NumberFormatException ignored) {
            }
        }
        String resolvedHost = hostAlias;
        String identityFile = null;
        ConfigRepository.Config cfg = openSshConfig.getConfig(hostAlias);
        if (cfg != null) {
            if (cfg.getHostname() != null && !cfg.getHostname().isBlank()) {
                resolvedHost = cfg.getHostname().trim();
            }
            if (port <= 0 && cfg.getPort() > 0) {
                port = cfg.getPort();
            }
            if ((user == null || user.isBlank()) && cfg.getUser() != null && !cfg.getUser().isBlank()) {
                user = cfg.getUser().trim();
            }
            identityFile = cfg.getValue("IdentityFile");
        }
        return new JumpTarget(
            user == null || user.isBlank() ? fallbackUser : user,
            resolvedHost,
            port > 0 ? port : 22,
            identityFile
        );
    }

    private static @NotNull String buildFingerprint(@NotNull SshTunnelConfig ssh,
                                                    @NotNull String targetHost,
                                                    int targetPort,
                                                    @Nullable ResolvedProxy proxy) {
        return Objects.hash(
            ssh, targetHost, targetPort,
            proxy != null ? proxy.protocol() : null,
            proxy != null ? proxy.host() : null,
            proxy != null ? proxy.port() : 0,
            proxy != null ? proxy.username() : null
        ) + ":" + targetHost + ":" + targetPort;
    }

    @Override
    public void dispose() {
        for (ActiveTunnel tunnel : pooledTunnels.values()) {
            tunnel.disconnectQuietly();
        }
        pooledTunnels.clear();
        tunnelLocks.clear();
    }

    private record JumpTarget(@NotNull String user,
                              @NotNull String host,
                              int port,
                              @Nullable String identityFile) {
    }
}
