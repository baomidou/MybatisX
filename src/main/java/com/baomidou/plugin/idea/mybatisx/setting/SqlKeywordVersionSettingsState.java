package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.format.dialect.BuiltInDialects;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlKeywordVersionRegistry;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlKeywordVersionRegistry.KeywordVersionEntry;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlKeywordVersionRegistry.TokenKind;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlKeywordVersionRegistry.UserKeywordVersionConfig;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Persistent global configuration for database version fallback defaults (used when DataSource
 * version auto-detection is unavailable or lacks DB permissions) and user-defined keyword-version
 * rules for MySQL, PostgreSQL, and Oracle.
 * <p>
 * Stored inside {@link MybatisXSettings} ({@code $APP_CONFIG$/mybatisx.xml}).
 * Contains ZERO {@code com.intellij.database.*} references.
 */
public class SqlKeywordVersionSettingsState implements Serializable {

    public static final String DEFAULT_MYSQL_VERSION = "8.0";
    public static final String DEFAULT_POSTGRESQL_VERSION = "16.0";
    public static final String DEFAULT_ORACLE_VERSION = "19.0";

    private String mysqlDefaultVersion = DEFAULT_MYSQL_VERSION;
    private String postgresqlDefaultVersion = DEFAULT_POSTGRESQL_VERSION;
    private String oracleDefaultVersion = DEFAULT_ORACLE_VERSION;
    private List<CustomKeywordRuleState> customRules = new ArrayList<>();

    public SqlKeywordVersionSettingsState() {
    }

    public @NotNull String getMysqlDefaultVersion() {
        return mysqlDefaultVersion == null ? DEFAULT_MYSQL_VERSION : mysqlDefaultVersion;
    }

    public void setMysqlDefaultVersion(@Nullable String mysqlDefaultVersion) {
        this.mysqlDefaultVersion = mysqlDefaultVersion == null ? "" : mysqlDefaultVersion.trim();
    }

    public @NotNull String getPostgresqlDefaultVersion() {
        return postgresqlDefaultVersion == null ? DEFAULT_POSTGRESQL_VERSION : postgresqlDefaultVersion;
    }

    public void setPostgresqlDefaultVersion(@Nullable String postgresqlDefaultVersion) {
        this.postgresqlDefaultVersion = postgresqlDefaultVersion == null ? "" : postgresqlDefaultVersion.trim();
    }

    public @NotNull String getOracleDefaultVersion() {
        return oracleDefaultVersion == null ? DEFAULT_ORACLE_VERSION : oracleDefaultVersion;
    }

    public void setOracleDefaultVersion(@Nullable String oracleDefaultVersion) {
        this.oracleDefaultVersion = oracleDefaultVersion == null ? "" : oracleDefaultVersion.trim();
    }

    public @Nullable String getDefaultVersionForDialect(@Nullable String dialectName) {
        if (dialectName == null || dialectName.isBlank()) {
            return null;
        }
        String canonical = BuiltInDialects.canonicalName(dialectName);
        return switch (canonical) {
            case "mysql" -> getMysqlDefaultVersion();
            case "postgresql" -> getPostgresqlDefaultVersion();
            case "oracle" -> getOracleDefaultVersion();
            default -> null;
        };
    }

    public @NotNull List<CustomKeywordRuleState> getCustomRules() {
        if (customRules == null) {
            customRules = new ArrayList<>();
        }
        return customRules;
    }

    public void setCustomRules(@Nullable List<CustomKeywordRuleState> customRules) {
        List<CustomKeywordRuleState> copy = new ArrayList<>();
        if (customRules != null) {
            for (CustomKeywordRuleState rule : customRules) {
                if (rule != null && !rule.getToken().isBlank() && !rule.getDialect().isBlank()) {
                    copy.add(rule.copy());
                }
            }
        }
        this.customRules = copy;
    }

    public @NotNull UserKeywordVersionConfig toUserKeywordVersionConfig() {
        Map<String, String> defaults = new LinkedHashMap<>();
        defaults.put("mysql", getMysqlDefaultVersion());
        defaults.put("postgresql", getPostgresqlDefaultVersion());
        defaults.put("oracle", getOracleDefaultVersion());

        List<KeywordVersionEntry> entries = new ArrayList<>();
        for (CustomKeywordRuleState rule : getCustomRules()) {
            if (rule == null || rule.getToken().isBlank() || rule.getDialect().isBlank()) {
                continue;
            }
            entries.add(rule.toEntry());
        }
        return new UserKeywordVersionConfig(defaults, entries);
    }

    public @NotNull SqlKeywordVersionSettingsState copy() {
        SqlKeywordVersionSettingsState copy = new SqlKeywordVersionSettingsState();
        copy.mysqlDefaultVersion = this.getMysqlDefaultVersion();
        copy.postgresqlDefaultVersion = this.getPostgresqlDefaultVersion();
        copy.oracleDefaultVersion = this.getOracleDefaultVersion();
        copy.setCustomRules(this.getCustomRules());
        return copy;
    }

    public @NotNull SqlKeywordVersionSettingsState normalized() {
        return copy();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof SqlKeywordVersionSettingsState that)) return false;
        return Objects.equals(getMysqlDefaultVersion(), that.getMysqlDefaultVersion())
            && Objects.equals(getPostgresqlDefaultVersion(), that.getPostgresqlDefaultVersion())
            && Objects.equals(getOracleDefaultVersion(), that.getOracleDefaultVersion())
            && Objects.equals(getCustomRules(), that.getCustomRules());
    }

    @Override
    public int hashCode() {
        return Objects.hash(
            getMysqlDefaultVersion(),
            getPostgresqlDefaultVersion(),
            getOracleDefaultVersion(),
            getCustomRules()
        );
    }

    /**
     * Serializable bean representing one user-configured or overridden keyword-version rule.
     */
    public static class CustomKeywordRuleState implements Serializable {
        private String dialect = "mysql";
        private String tokenKind = TokenKind.KEYWORD.name();
        private String token = "";
        private String minVersion = "";
        private boolean enabled = true;

        public CustomKeywordRuleState() {
        }

        public CustomKeywordRuleState(@NotNull String dialect,
                                      @NotNull TokenKind kind,
                                      @NotNull String token,
                                      @Nullable String minVersion,
                                      boolean enabled) {
            this.dialect = SqlKeywordVersionRegistry.normalizeDialectKey(dialect);
            this.tokenKind = kind.name();
            this.token = SqlKeywordVersionRegistry.normalizeToken(token);
            this.minVersion = minVersion == null ? "" : minVersion.trim();
            this.enabled = enabled;
        }

        public @NotNull String getDialect() {
            return dialect == null ? "" : SqlKeywordVersionRegistry.normalizeDialectKey(dialect);
        }

        public void setDialect(@Nullable String dialect) {
            this.dialect = SqlKeywordVersionRegistry.normalizeDialectKey(dialect);
        }

        public @NotNull String getTokenKind() {
            return TokenKind.fromString(tokenKind).name();
        }

        public void setTokenKind(@Nullable String tokenKind) {
            this.tokenKind = TokenKind.fromString(tokenKind).name();
        }

        public @NotNull TokenKind getTokenKindOption() {
            return TokenKind.fromString(tokenKind);
        }

        public @NotNull String getToken() {
            return token == null ? "" : SqlKeywordVersionRegistry.normalizeToken(token);
        }

        public void setToken(@Nullable String token) {
            this.token = SqlKeywordVersionRegistry.normalizeToken(token);
        }

        public @NotNull String getMinVersion() {
            return minVersion == null ? "" : minVersion.trim();
        }

        public void setMinVersion(@Nullable String minVersion) {
            this.minVersion = minVersion == null ? "" : minVersion.trim();
        }

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public @NotNull KeywordVersionEntry toEntry() {
            return new KeywordVersionEntry(
                getDialect(),
                getTokenKindOption(),
                getToken(),
                getMinVersion().isEmpty() ? null : getMinVersion(),
                enabled,
                false
            );
        }

        public @NotNull CustomKeywordRuleState copy() {
            return new CustomKeywordRuleState(
                getDialect(),
                getTokenKindOption(),
                getToken(),
                getMinVersion(),
                enabled
            );
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof CustomKeywordRuleState that)) return false;
            return enabled == that.enabled
                && Objects.equals(getDialect(), that.getDialect())
                && Objects.equals(getTokenKind(), that.getTokenKind())
                && Objects.equals(getToken(), that.getToken())
                && Objects.equals(getMinVersion(), that.getMinVersion());
        }

        @Override
        public int hashCode() {
            return Objects.hash(getDialect(), getTokenKind(), getToken(), getMinVersion(), enabled);
        }
    }
}
