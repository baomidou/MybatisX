package com.baomidou.plugin.idea.mybatisx.datasource.model;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/**
 * Persistent configuration of a standalone MyBatisX DataSource.
 * <p>
 * Security: Contains ZERO password/passphrase/token fields. All credentials live in IntelliJ's
 * {@code PasswordSafe} (or transient in-memory session storage) via {@code DataSourceSecretStore}.
 */
public class MybatisXDataSourceConfig implements Serializable {

    public static final String ORACLE_MODE_SERVICE = "SERVICE_NAME";
    public static final String ORACLE_MODE_SID = "SID";

    private String id = UUID.randomUUID().toString();
    private String name = "";
    private String groupPath = "";
    private String dbmsType = DbmsType.MYSQL.name();

    private boolean useCustomUrl;
    private String host = "localhost";
    private int port = 3306;
    private String database = "";
    private String oracleConnectionMode = ORACLE_MODE_SERVICE;
    private String customJdbcUrl = "";

    private String authType = AuthType.USER_PASSWORD.name();
    private String username = "";
    private String passwordStoragePolicy = PasswordStoragePolicy.FOREVER.name();
    private boolean readOnly;

    private boolean applyDefaultUrlParams = true;
    private List<UrlParamEntry> urlParams = new ArrayList<>();

    private String driverClassName = "";
    private List<String> driverJarPaths = new ArrayList<>();

    private int connectTimeoutSeconds = 15;
    private int queryTimeoutSeconds = 60;

    private SshTunnelConfig ssh = new SshTunnelConfig();
    private NetworkProxyConfig proxy = new NetworkProxyConfig();
    private String comment = "";

    public MybatisXDataSourceConfig() {
    }

    public static @NotNull MybatisXDataSourceConfig createDefault(@NotNull String name, @NotNull DbmsType dbms) {
        MybatisXDataSourceConfig cfg = new MybatisXDataSourceConfig();
        cfg.setId(UUID.randomUUID().toString());
        cfg.setName(name);
        cfg.setDbmsTypeOption(dbms);
        cfg.setHost(dbms.isFileBased() ? "" : "localhost");
        cfg.setPort(dbms.getDefaultPort());
        cfg.setUseCustomUrl(dbms == DbmsType.CUSTOM);
        cfg.setAuthTypeOption(dbms == DbmsType.SQLITE ? AuthType.NO_AUTH : AuthType.USER_PASSWORD);
        cfg.setApplyDefaultUrlParams(true);
        return cfg;
    }

    public @NotNull String getId() {
        if (id == null || id.isBlank()) {
            id = UUID.randomUUID().toString();
        }
        return id;
    }

    public void setId(@Nullable String id) {
        this.id = (id == null || id.isBlank()) ? UUID.randomUUID().toString() : id.trim();
    }

    public @NotNull String getName() {
        return name == null ? "" : name;
    }

    public void setName(@Nullable String name) {
        this.name = name == null ? "" : name.trim();
    }

    public @NotNull String getGroupPath() {
        return groupPath == null ? "" : groupPath;
    }

    public void setGroupPath(@Nullable String groupPath) {
        this.groupPath = groupPath == null ? "" : groupPath.trim();
    }

    public @NotNull String getDbmsType() {
        return DbmsType.fromCode(dbmsType).name();
    }

    public void setDbmsType(@Nullable String dbmsType) {
        this.dbmsType = DbmsType.fromCode(dbmsType).name();
    }

    public @NotNull DbmsType getDbmsTypeOption() {
        return DbmsType.fromCode(dbmsType);
    }

    public void setDbmsTypeOption(@Nullable DbmsType type) {
        this.dbmsType = (type == null ? DbmsType.MYSQL : type).name();
    }

    public boolean isUseCustomUrl() {
        return useCustomUrl;
    }

    public void setUseCustomUrl(boolean useCustomUrl) {
        this.useCustomUrl = useCustomUrl;
    }

    public @NotNull String getHost() {
        return host == null ? "" : host;
    }

    public void setHost(@Nullable String host) {
        this.host = host == null ? "" : host.trim();
    }

    public int getPort() {
        return port;
    }

    public void setPort(int port) {
        this.port = port >= 0 && port <= 65535 ? port : 0;
    }

    public @NotNull String getDatabase() {
        return database == null ? "" : database;
    }

    public void setDatabase(@Nullable String database) {
        this.database = database == null ? "" : database.trim();
    }

    public @NotNull String getOracleConnectionMode() {
        if (oracleConnectionMode != null && ORACLE_MODE_SID.equalsIgnoreCase(oracleConnectionMode.trim())) {
            return ORACLE_MODE_SID;
        }
        return ORACLE_MODE_SERVICE;
    }

    public void setOracleConnectionMode(@Nullable String oracleConnectionMode) {
        this.oracleConnectionMode = (oracleConnectionMode != null
            && ORACLE_MODE_SID.equalsIgnoreCase(oracleConnectionMode.trim()))
            ? ORACLE_MODE_SID
            : ORACLE_MODE_SERVICE;
    }

    public @NotNull String getCustomJdbcUrl() {
        return customJdbcUrl == null ? "" : customJdbcUrl;
    }

    public void setCustomJdbcUrl(@Nullable String customJdbcUrl) {
        this.customJdbcUrl = customJdbcUrl == null ? "" : customJdbcUrl.trim();
    }

    public @NotNull String getAuthType() {
        return AuthType.fromCode(authType).name();
    }

    public void setAuthType(@Nullable String authType) {
        this.authType = AuthType.fromCode(authType).name();
    }

    public @NotNull AuthType getAuthTypeOption() {
        return AuthType.fromCode(authType);
    }

    public void setAuthTypeOption(@Nullable AuthType type) {
        this.authType = (type == null ? AuthType.USER_PASSWORD : type).name();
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

    public void setPasswordStoragePolicyOption(@Nullable PasswordStoragePolicy policy) {
        this.passwordStoragePolicy = (policy == null ? PasswordStoragePolicy.FOREVER : policy).name();
    }

    public boolean isReadOnly() {
        return readOnly;
    }

    public void setReadOnly(boolean readOnly) {
        this.readOnly = readOnly;
    }

    public boolean isApplyDefaultUrlParams() {
        return applyDefaultUrlParams;
    }

    public void setApplyDefaultUrlParams(boolean applyDefaultUrlParams) {
        this.applyDefaultUrlParams = applyDefaultUrlParams;
    }

    public @NotNull List<UrlParamEntry> getUrlParams() {
        if (urlParams == null) {
            urlParams = new ArrayList<>();
        }
        return urlParams;
    }

    public void setUrlParams(@Nullable List<UrlParamEntry> urlParams) {
        List<UrlParamEntry> copy = new ArrayList<>();
        if (urlParams != null) {
            for (UrlParamEntry entry : urlParams) {
                if (entry != null && !entry.getKey().isBlank()) {
                    copy.add(entry.copy());
                }
            }
        }
        this.urlParams = copy;
    }

    public @NotNull String getDriverClassName() {
        return driverClassName == null ? "" : driverClassName;
    }

    public void setDriverClassName(@Nullable String driverClassName) {
        this.driverClassName = driverClassName == null ? "" : driverClassName.trim();
    }

    public @NotNull List<String> getDriverJarPaths() {
        if (driverJarPaths == null) {
            driverJarPaths = new ArrayList<>();
        }
        return driverJarPaths;
    }

    public void setDriverJarPaths(@Nullable List<String> driverJarPaths) {
        List<String> copy = new ArrayList<>();
        if (driverJarPaths != null) {
            for (String path : driverJarPaths) {
                if (path != null && !path.isBlank()) {
                    copy.add(path.trim());
                }
            }
        }
        this.driverJarPaths = copy;
    }

    public int getConnectTimeoutSeconds() {
        return connectTimeoutSeconds > 0 ? connectTimeoutSeconds : 15;
    }

    public void setConnectTimeoutSeconds(int connectTimeoutSeconds) {
        this.connectTimeoutSeconds = connectTimeoutSeconds > 0 ? Math.min(connectTimeoutSeconds, 300) : 15;
    }

    public int getQueryTimeoutSeconds() {
        return Math.max(0, queryTimeoutSeconds);
    }

    public void setQueryTimeoutSeconds(int queryTimeoutSeconds) {
        this.queryTimeoutSeconds = Math.max(0, Math.min(queryTimeoutSeconds, 3600));
    }

    public @NotNull SshTunnelConfig getSsh() {
        if (ssh == null) {
            ssh = new SshTunnelConfig();
        }
        return ssh;
    }

    public void setSsh(@Nullable SshTunnelConfig ssh) {
        this.ssh = ssh == null ? new SshTunnelConfig() : ssh.copy();
    }

    public @NotNull NetworkProxyConfig getProxy() {
        if (proxy == null) {
            proxy = new NetworkProxyConfig();
        }
        return proxy;
    }

    public void setProxy(@Nullable NetworkProxyConfig proxy) {
        this.proxy = proxy == null ? new NetworkProxyConfig() : proxy.copy();
    }

    public @NotNull String getComment() {
        return comment == null ? "" : comment;
    }

    public void setComment(@Nullable String comment) {
        this.comment = comment == null ? "" : comment.trim();
    }

    public @NotNull String getEffectiveDriverClassName() {
        String custom = getDriverClassName();
        return !custom.isBlank() ? custom : getDbmsTypeOption().getDriverClassName();
    }

    public @NotNull MybatisXDataSourceConfig copy() {
        MybatisXDataSourceConfig copy = new MybatisXDataSourceConfig();
        copy.id = this.getId();
        copy.name = this.getName();
        copy.groupPath = this.getGroupPath();
        copy.dbmsType = this.getDbmsType();
        copy.useCustomUrl = this.useCustomUrl;
        copy.host = this.getHost();
        copy.port = this.port;
        copy.database = this.getDatabase();
        copy.oracleConnectionMode = this.getOracleConnectionMode();
        copy.customJdbcUrl = this.getCustomJdbcUrl();
        copy.authType = this.getAuthType();
        copy.username = this.getUsername();
        copy.passwordStoragePolicy = this.getPasswordStoragePolicy();
        copy.readOnly = this.readOnly;
        copy.applyDefaultUrlParams = this.applyDefaultUrlParams;
        copy.setUrlParams(this.getUrlParams());
        copy.driverClassName = this.getDriverClassName();
        copy.setDriverJarPaths(this.getDriverJarPaths());
        copy.connectTimeoutSeconds = this.getConnectTimeoutSeconds();
        copy.queryTimeoutSeconds = this.getQueryTimeoutSeconds();
        copy.ssh = this.getSsh().copy();
        copy.proxy = this.getProxy().copy();
        copy.comment = this.getComment();
        return copy;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof MybatisXDataSourceConfig that)) return false;
        return useCustomUrl == that.useCustomUrl
            && port == that.port
            && readOnly == that.readOnly
            && applyDefaultUrlParams == that.applyDefaultUrlParams
            && getConnectTimeoutSeconds() == that.getConnectTimeoutSeconds()
            && getQueryTimeoutSeconds() == that.getQueryTimeoutSeconds()
            && Objects.equals(getId(), that.getId())
            && Objects.equals(getName(), that.getName())
            && Objects.equals(getGroupPath(), that.getGroupPath())
            && Objects.equals(getDbmsType(), that.getDbmsType())
            && Objects.equals(getHost(), that.getHost())
            && Objects.equals(getDatabase(), that.getDatabase())
            && Objects.equals(getOracleConnectionMode(), that.getOracleConnectionMode())
            && Objects.equals(getCustomJdbcUrl(), that.getCustomJdbcUrl())
            && Objects.equals(getAuthType(), that.getAuthType())
            && Objects.equals(getUsername(), that.getUsername())
            && Objects.equals(getPasswordStoragePolicy(), that.getPasswordStoragePolicy())
            && Objects.equals(getUrlParams(), that.getUrlParams())
            && Objects.equals(getDriverClassName(), that.getDriverClassName())
            && Objects.equals(getDriverJarPaths(), that.getDriverJarPaths())
            && Objects.equals(getSsh(), that.getSsh())
            && Objects.equals(getProxy(), that.getProxy())
            && Objects.equals(getComment(), that.getComment());
    }

    @Override
    public int hashCode() {
        return Objects.hash(
            getId(), getName(), getGroupPath(), getDbmsType(), useCustomUrl, getHost(), port,
            getDatabase(), getOracleConnectionMode(), getCustomJdbcUrl(), getAuthType(), getUsername(),
            getPasswordStoragePolicy(), readOnly, applyDefaultUrlParams, getUrlParams(),
            getDriverClassName(), getDriverJarPaths(), getConnectTimeoutSeconds(),
            getQueryTimeoutSeconds(), getSsh(), getProxy(), getComment()
        );
    }

    @Override
    public String toString() {
        String displayName = getName().isBlank() ? getId() : getName();
        return displayName + " [" + getDbmsTypeOption().getDisplayName() + "]";
    }

    public @NotNull String summaryForLog() {
        return "MybatisXDataSourceConfig{id='" + getId()
            + "', name='" + getName()
            + "', dbms=" + getDbmsType().toLowerCase(Locale.ROOT)
            + ", url='" + SecretMasker.maskJdbcUrl(JdbcUrlComposer.composeEffectiveUrl(this, null))
            + "', ssh=" + getSsh().isEnabled()
            + ", proxy=" + getProxy().getType()
            + '}';
    }
}
