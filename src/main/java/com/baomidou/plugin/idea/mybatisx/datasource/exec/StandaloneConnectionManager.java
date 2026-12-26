package com.baomidou.plugin.idea.mybatisx.datasource.exec;

import com.baomidou.plugin.idea.mybatisx.datasource.driver.JdbcDriverManager;
import com.baomidou.plugin.idea.mybatisx.datasource.driver.JdbcDriverManager.LoadedDriver;
import com.baomidou.plugin.idea.mybatisx.datasource.model.AuthType;
import com.baomidou.plugin.idea.mybatisx.datasource.model.JdbcUrlComposer;
import com.baomidou.plugin.idea.mybatisx.datasource.model.JdbcUrlComposer.HostPort;
import com.baomidou.plugin.idea.mybatisx.datasource.model.MybatisXDataSourceConfig;
import com.baomidou.plugin.idea.mybatisx.datasource.model.PasswordStoragePolicy;
import com.baomidou.plugin.idea.mybatisx.datasource.model.SecretMasker;
import com.baomidou.plugin.idea.mybatisx.datasource.model.SshAuthType;
import com.baomidou.plugin.idea.mybatisx.datasource.model.SshTunnelConfig;
import com.baomidou.plugin.idea.mybatisx.datasource.model.UrlParamEntry;
import com.baomidou.plugin.idea.mybatisx.datasource.network.IdeProxyResolver;
import com.baomidou.plugin.idea.mybatisx.datasource.network.IdeProxyResolver.ResolvedProxy;
import com.baomidou.plugin.idea.mybatisx.datasource.network.LocalProxyRelay;
import com.baomidou.plugin.idea.mybatisx.datasource.network.SshTunnelManager;
import com.baomidou.plugin.idea.mybatisx.datasource.network.SshTunnelManager.SshResolvedSecrets;
import com.baomidou.plugin.idea.mybatisx.datasource.network.TunnelEndpoint;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.DataSourceSecretStore;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.DataSourceSecretStore.SecretKind;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.DataSourceSecretStore.TransientSecrets;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.MybatisXDataSourceState;
import com.baomidou.plugin.idea.mybatisx.datasource.ui.PasswordPromptDialog;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.Driver;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/**
 * Establishes isolated JDBC connections for MyBatisX standalone DataSources with full support for:
 * <ul>
 *   <li>Dynamic driver resolution via {@link JdbcDriverManager}</li>
 *   <li>Merged global + per-datasource default URL parameters via {@link JdbcUrlComposer}</li>
 *   <li>Secure credential resolution via {@link DataSourceSecretStore} &amp; interactive prompts</li>
 *   <li>SSH tunnels (single-hop, multi-hop jump host, OpenSSH config) &amp; SOCKS5/HTTP/IDE proxies</li>
 *   <li>Automatic secret redaction in all error messages via {@link SecretMasker}</li>
 * </ul>
 */
public final class StandaloneConnectionManager {

    private StandaloneConnectionManager() {
    }

    public static final class ManagedJdbcConnection implements AutoCloseable {
        private final Connection connection;
        private final TunnelEndpoint tunnelEndpoint;
        private final List<String> runtimeSecrets;
        private final String maskedEffectiveUrl;

        ManagedJdbcConnection(@NotNull Connection connection,
                              @NotNull TunnelEndpoint tunnelEndpoint,
                              @NotNull List<String> runtimeSecrets,
                              @NotNull String maskedEffectiveUrl) {
            this.connection = connection;
            this.tunnelEndpoint = tunnelEndpoint;
            this.runtimeSecrets = List.copyOf(runtimeSecrets);
            this.maskedEffectiveUrl = maskedEffectiveUrl;
        }

        public @NotNull Connection getConnection() {
            return connection;
        }

        public @NotNull List<String> getRuntimeSecrets() {
            return runtimeSecrets;
        }

        public @NotNull String getMaskedEffectiveUrl() {
            return maskedEffectiveUrl;
        }

        @Override
        public void close() {
            try {
                connection.close();
            } catch (Exception ignored) {
            }
            tunnelEndpoint.close();
        }
    }

    public record ConnectionTestResult(boolean success,
                                       @Nullable String productName,
                                       @Nullable String productVersion,
                                       @Nullable String driverName,
                                       @Nullable String driverVersion,
                                       long durationMs,
                                       @NotNull String maskedUrl,
                                       @Nullable String errorMessage) {
    }

    /**
     * Opens a JDBC connection for the given standalone DataSource configuration.
     * Must be invoked from a background thread (never EDT).
     */
    public static @NotNull ManagedJdbcConnection openConnection(@Nullable Project project,
                                                                @NotNull MybatisXDataSourceConfig config,
                                                                @Nullable List<UrlParamEntry> globalDefaultParams,
                                                                @Nullable TransientSecrets transientSecrets,
                                                                boolean reuseSshPool,
                                                                boolean promptIfMissing) throws IOException, SQLException {
        List<String> runtimeSecrets = new ArrayList<>();
        List<UrlParamEntry> effectiveDefaults = globalDefaultParams != null
            ? globalDefaultParams
            : MybatisXDataSourceState.getInstance().getEffectiveDefaultUrlParams(config.getDbmsTypeOption());

        String effectiveUrl = JdbcUrlComposer.composeEffectiveUrl(config, effectiveDefaults);
        if (effectiveUrl.isBlank()) {
            throw new IOException("JDBC URL is empty. Please configure Host/Database or a custom JDBC URL.");
        }
        String maskedUrl = SecretMasker.maskJdbcUrl(effectiveUrl);

        LoadedDriver loadedDriver = JdbcDriverManager.getInstance().loadDriver(project, config);

        // 1. Resolve DB credentials
        String dbUser = config.getAuthTypeOption() == AuthType.USER_PASSWORD ? config.getUsername() : "";
        String dbPassword = null;
        if (config.getAuthTypeOption() == AuthType.USER_PASSWORD) {
            dbPassword = resolveSecret(
                project,
                config.getId(),
                displayName(config),
                SecretKind.DB_PASSWORD,
                dbUser,
                config.getPasswordStoragePolicyOption(),
                transientSecrets,
                promptIfMissing && !dbUser.isBlank()
            );
            recordSecret(runtimeSecrets, dbPassword);
        }

        // 2. Resolve optional network proxy & SSH tunnel
        HostPort targetHostPort = JdbcUrlComposer.resolveTargetHostPort(config);
        TunnelEndpoint endpoint = TunnelEndpoint.direct(
            targetHostPort != null ? targetHostPort.host() : "localhost",
            targetHostPort != null ? targetHostPort.port() : 0
        );
        String connectUrl = effectiveUrl;

        try {
            SshTunnelConfig ssh = config.getSsh();
            if (ssh.isEnabled()) {
                if (targetHostPort == null) {
                    throw new IOException("SSH tunnel requires a network target host and port in the DataSource URL.");
                }
                ResolvedProxy sshProxy = null;
                if (ssh.isUseProxyForSsh() && config.getProxy().isActive()) {
                    String proxyPass = resolveProxyPassword(project, config, transientSecrets, promptIfMissing);
                    recordSecret(runtimeSecrets, proxyPass);
                    sshProxy = IdeProxyResolver.resolve(config.getProxy(), ssh.getHost(), ssh.getPort(), proxyPass);
                    if (sshProxy != null) {
                        recordSecret(runtimeSecrets, sshProxy.password());
                    }
                }
                SshResolvedSecrets sshSecrets = resolveSshSecrets(project, config, sshProxy, transientSecrets, promptIfMissing);
                runtimeSecrets.addAll(sshSecrets.allSecretValues());
                endpoint = SshTunnelManager.getInstance().openTunnel(
                    config,
                    targetHostPort.host(),
                    targetHostPort.port(),
                    sshSecrets,
                    reuseSshPool
                );
                if (endpoint.isTunneled()) {
                    connectUrl = JdbcUrlComposer.rewriteHostPort(effectiveUrl, endpoint.getEffectiveHost(), endpoint.getEffectivePort());
                }
            } else if (config.getProxy().isActive() && targetHostPort != null) {
                String proxyPass = resolveProxyPassword(project, config, transientSecrets, promptIfMissing);
                recordSecret(runtimeSecrets, proxyPass);
                ResolvedProxy resolvedProxy = IdeProxyResolver.resolve(
                    config.getProxy(),
                    targetHostPort.host(),
                    targetHostPort.port(),
                    proxyPass
                );
                if (resolvedProxy != null) {
                    recordSecret(runtimeSecrets, resolvedProxy.password());
                    LocalProxyRelay relay = new LocalProxyRelay(
                        resolvedProxy,
                        targetHostPort.host(),
                        targetHostPort.port(),
                        config.getConnectTimeoutSeconds() * 1000
                    );
                    try {
                        relay.verifyUpstreamReachable();
                    } catch (IOException ex) {
                        relay.close();
                        throw ex;
                    }
                    endpoint = TunnelEndpoint.tunneled(relay.getLocalHost(), relay.getLocalPort(), relay::close);
                    connectUrl = JdbcUrlComposer.rewriteHostPort(effectiveUrl, endpoint.getEffectiveHost(), endpoint.getEffectivePort());
                }
            }

            // 3. Connect through isolated JDBC Driver
            Properties props = new Properties();
            if (config.getAuthTypeOption() == AuthType.USER_PASSWORD) {
                if (!dbUser.isBlank()) {
                    props.setProperty("user", dbUser);
                }
                if (dbPassword != null) {
                    props.setProperty("password", dbPassword);
                }
            }

            Connection conn = connectWithDriver(loadedDriver.driver(), loadedDriver.classLoader(), connectUrl, props, maskedUrl);
            if (config.isReadOnly()) {
                try {
                    conn.setReadOnly(true);
                } catch (SQLException | RuntimeException ignored) {
                }
            }
            return new ManagedJdbcConnection(conn, endpoint, runtimeSecrets, maskedUrl);
        } catch (Throwable ex) {
            endpoint.close();
            String safeMsg = SecretMasker.maskExceptionMessage(formatThrowable(ex), runtimeSecrets);
            if (ex instanceof SQLException sqlEx) {
                throw new SQLException(safeMsg, sqlEx.getSQLState(), sqlEx.getErrorCode());
            }
            if (ex instanceof IOException) {
                throw new IOException(safeMsg);
            }
            throw new IOException(safeMsg);
        }
    }

    /**
     * Tests connectivity against the supplied (possibly unsaved) DataSource configuration.
     * Must be invoked from a background thread (never EDT).
     */
    public static @NotNull ConnectionTestResult testConnection(@Nullable Project project,
                                                               @NotNull MybatisXDataSourceConfig config,
                                                               @Nullable List<UrlParamEntry> globalDefaultParams,
                                                               @Nullable TransientSecrets transientSecrets) {
        long startNs = System.nanoTime();
        List<UrlParamEntry> defaults = globalDefaultParams != null
            ? globalDefaultParams
            : MybatisXDataSourceState.getInstance().getEffectiveDefaultUrlParams(config.getDbmsTypeOption());
        String maskedUrl = JdbcUrlComposer.composeMaskedDisplayUrl(config, defaults);
        try (ManagedJdbcConnection managed = openConnection(project, config, defaults, transientSecrets, false, true)) {
            Connection conn = managed.getConnection();
            String product = "";
            String productVer = "";
            String driverName = "";
            String driverVer = "";
            try {
                DatabaseMetaData meta = conn.getMetaData();
                if (meta != null) {
                    product = safeStr(meta.getDatabaseProductName());
                    productVer = safeStr(meta.getDatabaseProductVersion());
                    driverName = safeStr(meta.getDriverName());
                    driverVer = safeStr(meta.getDriverVersion());
                }
            } catch (SQLException ignored) {
            }
            return new ConnectionTestResult(
                true, product, productVer, driverName, driverVer, elapsedMs(startNs), managed.getMaskedEffectiveUrl(), null
            );
        } catch (Throwable ex) {
            String msg = SecretMasker.maskExceptionMessage(formatThrowable(ex), List.of());
            return new ConnectionTestResult(false, null, null, null, null, elapsedMs(startNs), maskedUrl, msg);
        }
    }

    private static @NotNull Connection connectWithDriver(@NotNull Driver driver,
                                                         @NotNull ClassLoader driverClassLoader,
                                                         @NotNull String connectUrl,
                                                         @NotNull Properties props,
                                                         @NotNull String maskedUrl) throws SQLException {
        ClassLoader prevTccl = Thread.currentThread().getContextClassLoader();
        Thread.currentThread().setContextClassLoader(driverClassLoader);
        try {
            Connection conn = driver.connect(connectUrl, props);
            if (conn == null) {
                throw new SQLException("Loaded JDBC driver (" + driver.getClass().getName()
                    + ") does not accept URL: " + maskedUrl);
            }
            return conn;
        } finally {
            Thread.currentThread().setContextClassLoader(prevTccl);
        }
    }

    private static @Nullable String resolveProxyPassword(@Nullable Project project,
                                                         @NotNull MybatisXDataSourceConfig config,
                                                         @Nullable TransientSecrets transientSecrets,
                                                         boolean promptIfMissing) {
        if (!config.getProxy().isAuthEnabled()) {
            return null;
        }
        return resolveSecret(
            project,
            config.getId(),
            displayName(config),
            SecretKind.PROXY_PASSWORD,
            config.getProxy().getUsername(),
            config.getProxy().getPasswordStoragePolicyOption(),
            transientSecrets,
            promptIfMissing
        );
    }

    private static @NotNull SshResolvedSecrets resolveSshSecrets(@Nullable Project project,
                                                                 @NotNull MybatisXDataSourceConfig config,
                                                                 @Nullable ResolvedProxy proxy,
                                                                 @Nullable TransientSecrets transientSecrets,
                                                                 boolean promptIfMissing) {
        SshTunnelConfig ssh = config.getSsh();
        PasswordStoragePolicy policy = ssh.getPasswordStoragePolicyOption();
        String name = displayName(config);

        String sshPass = null;
        String sshPassphrase = null;
        if (ssh.getAuthTypeOption() == SshAuthType.PASSWORD) {
            sshPass = resolveSecret(project, config.getId(), name, SecretKind.SSH_PASSWORD,
                ssh.getUsername() + "@" + ssh.getHost(), policy, transientSecrets, promptIfMissing);
        } else if (ssh.getAuthTypeOption() == SshAuthType.KEY_PAIR) {
            // Passphrase is optional (keys may be unencrypted), so only use stored/transient value without mandatory prompt
            sshPassphrase = resolveSecret(project, config.getId(), name, SecretKind.SSH_PASSPHRASE,
                ssh.getPrivateKeyPath(), policy, transientSecrets, false);
        } else if (ssh.getAuthTypeOption() == SshAuthType.OPENSSH_CONFIG) {
            sshPass = resolveSecret(project, config.getId(), name, SecretKind.SSH_PASSWORD,
                ssh.getHost(), policy, transientSecrets, false);
            sshPassphrase = resolveSecret(project, config.getId(), name, SecretKind.SSH_PASSPHRASE,
                ssh.getHost(), policy, transientSecrets, false);
        }

        String jumpPass = null;
        String jumpPassphrase = null;
        if (ssh.isJumpHostEnabled() && !ssh.getJumpHost().isBlank()) {
            if (ssh.getJumpAuthTypeOption() == SshAuthType.PASSWORD) {
                jumpPass = resolveSecret(project, config.getId(), name, SecretKind.SSH_JUMP_PASSWORD,
                    ssh.getJumpUsername() + "@" + ssh.getJumpHost(), policy, transientSecrets, promptIfMissing);
            } else if (ssh.getJumpAuthTypeOption() == SshAuthType.KEY_PAIR) {
                jumpPassphrase = resolveSecret(project, config.getId(), name, SecretKind.SSH_JUMP_PASSPHRASE,
                    ssh.getJumpPrivateKeyPath(), policy, transientSecrets, false);
            }
        }
        return new SshResolvedSecrets(sshPass, sshPassphrase, jumpPass, jumpPassphrase, proxy);
    }

    private static @Nullable String resolveSecret(@Nullable Project project,
                                                  @NotNull String dataSourceId,
                                                  @NotNull String dsName,
                                                  @NotNull SecretKind kind,
                                                  @Nullable String accountHint,
                                                  @NotNull PasswordStoragePolicy policy,
                                                  @Nullable TransientSecrets transientSecrets,
                                                  boolean promptIfMissing) {
        if (transientSecrets != null && transientSecrets.hasOverride(kind)) {
            if (transientSecrets.isMarkedCleared(kind)) {
                return null;
            }
            return transientSecrets.getAsString(kind);
        }
        DataSourceSecretStore store = DataSourceSecretStore.getInstance();
        String stored = store.getStoredSecret(dataSourceId, kind, policy);
        if (stored != null && !stored.isEmpty()) {
            return stored;
        }
        if (promptIfMissing && policy == PasswordStoragePolicy.NEVER) {
            PasswordPromptDialog.PromptResult prompted = PasswordPromptDialog.promptOnEdt(
                project, dsName, kind, accountHint
            );
            if (prompted != null) {
                try {
                    if (prompted.rememberForSession() && prompted.password().length > 0) {
                        store.putSessionSecret(dataSourceId, kind, prompted.password());
                    }
                    return prompted.password().length > 0 ? new String(prompted.password()) : null;
                } finally {
                    prompted.wipe();
                }
            }
        }
        return null;
    }

    private static void recordSecret(@NotNull List<String> list, @Nullable String secret) {
        if (secret != null && !secret.isEmpty()) {
            list.add(secret);
        }
    }

    private static @NotNull String displayName(@NotNull MybatisXDataSourceConfig config) {
        return config.getName().isBlank() ? config.getHost() : config.getName();
    }

    private static @NotNull String safeStr(@Nullable String s) {
        return s == null ? "" : s.trim();
    }

    private static @NotNull String formatThrowable(@NotNull Throwable ex) {
        Throwable root = ex;
        while (root.getCause() != null && root.getCause() != root) {
            if (root instanceof SQLException) {
                break;
            }
            root = root.getCause();
        }
        if (root instanceof SQLException sqlEx) {
            StringBuilder sb = new StringBuilder();
            if (sqlEx.getSQLState() != null && !sqlEx.getSQLState().isBlank()) {
                sb.append('[').append(sqlEx.getSQLState()).append("] ");
            }
            if (sqlEx.getErrorCode() != 0) {
                sb.append("(Code ").append(sqlEx.getErrorCode()).append(") ");
            }
            sb.append(sqlEx.getMessage() != null ? sqlEx.getMessage() : sqlEx.toString());
            return sb.toString();
        }
        String msg = root.getMessage();
        return (msg == null || msg.isBlank()) ? root.getClass().getSimpleName() : msg;
    }

    private static long elapsedMs(long startNs) {
        return Math.max(0L, (System.nanoTime() - startNs) / 1_000_000L);
    }
}
