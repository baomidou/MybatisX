package com.baomidou.plugin.idea.mybatisx.datasource.storage;

import com.baomidou.plugin.idea.mybatisx.datasource.model.PasswordStoragePolicy;
import com.intellij.credentialStore.CredentialAttributes;
import com.intellij.credentialStore.CredentialAttributesKt;
import com.intellij.credentialStore.Credentials;
import com.intellij.ide.passwordSafe.PasswordSafe;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.diagnostic.Logger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Secure credential store for MyBatisX standalone DataSources.
 * <p>
 * Complies with IntelliJ Platform plugin security rules:
 * <ul>
 *   <li>Persisted passwords/passphrases are stored exclusively in {@link PasswordSafe} (OS keychain / KeePass).</li>
 *   <li>Session-only secrets live in memory as {@code char[]} and are explicitly zero-filled on removal/dispose.</li>
 *   <li>Blocking {@link PasswordSafe} operations must be invoked on pooled/background threads, never on EDT.</li>
 * </ul>
 */
public final class DataSourceSecretStore implements Disposable {

    private static final Logger LOG = Logger.getInstance(DataSourceSecretStore.class);
    private static final String SUBSYSTEM = "MybatisX.DataSource";

    public enum SecretKind {
        DB_PASSWORD("db_password"),
        SSH_PASSWORD("ssh_password"),
        SSH_PASSPHRASE("ssh_passphrase"),
        SSH_JUMP_PASSWORD("ssh_jump_password"),
        SSH_JUMP_PASSPHRASE("ssh_jump_passphrase"),
        PROXY_PASSWORD("proxy_password");

        private final String key;

        SecretKind(@NotNull String key) {
            this.key = key;
        }

        public @NotNull String getKey() {
            return key;
        }
    }

    /**
     * Holds unsaved in-memory secrets (for example during "Test Connection" or pending Apply)
     * and supports explicit zero-fill cleanup via {@link #wipe()}.
     */
    public static final class TransientSecrets implements AutoCloseable {
        private final Map<SecretKind, char[]> values = new EnumMap<>(SecretKind.class);
        private final Map<SecretKind, Boolean> cleared = new EnumMap<>(SecretKind.class);

        public void put(@NotNull SecretKind kind, @Nullable char[] secret) {
            clearEntry(kind);
            cleared.remove(kind);
            if (secret != null && secret.length > 0) {
                values.put(kind, Arrays.copyOf(secret, secret.length));
            }
        }

        public void markCleared(@NotNull SecretKind kind) {
            clearEntry(kind);
            cleared.put(kind, Boolean.TRUE);
        }

        public boolean isMarkedCleared(@NotNull SecretKind kind) {
            return Boolean.TRUE.equals(cleared.get(kind));
        }

        public boolean hasOverride(@NotNull SecretKind kind) {
            return values.containsKey(kind) || isMarkedCleared(kind);
        }

        public @Nullable String getAsString(@NotNull SecretKind kind) {
            char[] chars = values.get(kind);
            return chars == null ? null : new String(chars);
        }

        public @Nullable char[] getCopy(@NotNull SecretKind kind) {
            char[] chars = values.get(kind);
            return chars == null ? null : Arrays.copyOf(chars, chars.length);
        }

        public boolean isEmpty() {
            return values.isEmpty() && cleared.isEmpty();
        }

        public @NotNull TransientSecrets copy() {
            TransientSecrets copy = new TransientSecrets();
            for (Map.Entry<SecretKind, char[]> e : values.entrySet()) {
                copy.put(e.getKey(), e.getValue());
            }
            for (Map.Entry<SecretKind, Boolean> e : cleared.entrySet()) {
                if (Boolean.TRUE.equals(e.getValue())) {
                    copy.markCleared(e.getKey());
                }
            }
            return copy;
        }

        private void clearEntry(@NotNull SecretKind kind) {
            char[] old = values.remove(kind);
            if (old != null) {
                Arrays.fill(old, '\0');
            }
        }

        public void wipe() {
            for (char[] chars : values.values()) {
                if (chars != null) {
                    Arrays.fill(chars, '\0');
                }
            }
            values.clear();
            cleared.clear();
        }

        @Override
        public void close() {
            wipe();
        }
    }

    private final ConcurrentHashMap<String, char[]> sessionSecrets = new ConcurrentHashMap<>();

    public static @NotNull DataSourceSecretStore getInstance() {
        return ApplicationManager.getApplication().getService(DataSourceSecretStore.class);
    }

    public static @NotNull CredentialAttributes createAttributes(@NotNull String dataSourceId,
                                                                 @NotNull SecretKind kind) {
        String serviceName = CredentialAttributesKt.generateServiceName(SUBSYSTEM, buildCompositeKey(dataSourceId, kind));
        return new CredentialAttributes(serviceName);
    }

    /**
     * Saves or removes a secret according to the configured {@link PasswordStoragePolicy}.
     * Must be invoked from a background thread (never EDT) when {@code policy == FOREVER}.
     */
    public void saveSecret(@NotNull String dataSourceId,
                           @NotNull SecretKind kind,
                           @Nullable String userName,
                           @Nullable char[] secret,
                           @NotNull PasswordStoragePolicy policy) {
        String compositeKey = buildCompositeKey(dataSourceId, kind);
        boolean hasValue = secret != null && secret.length > 0;
        switch (policy) {
            case FOREVER -> {
                removeSessionSecret(compositeKey);
                setPasswordSafe(dataSourceId, kind, userName, hasValue ? secret : null);
            }
            case SESSION -> {
                setPasswordSafe(dataSourceId, kind, userName, null);
                if (hasValue) {
                    putSessionSecretInternal(compositeKey, secret);
                } else {
                    removeSessionSecret(compositeKey);
                }
            }
            case NEVER -> {
                removeSessionSecret(compositeKey);
                setPasswordSafe(dataSourceId, kind, userName, null);
            }
        }
    }

    /**
     * Stores a temporary session-only secret (e.g. when user checks "Remember for this session" in prompt).
     */
    public void putSessionSecret(@NotNull String dataSourceId,
                                 @NotNull SecretKind kind,
                                 @Nullable char[] secret) {
        String compositeKey = buildCompositeKey(dataSourceId, kind);
        if (secret == null || secret.length == 0) {
            removeSessionSecret(compositeKey);
        } else {
            putSessionSecretInternal(compositeKey, secret);
        }
    }

    /**
     * Reads a stored secret (checks session cache first, then {@link PasswordSafe} if {@code policy == FOREVER}).
     * Must be invoked on a background thread (never EDT).
     */
    public @Nullable String getStoredSecret(@NotNull String dataSourceId,
                                            @NotNull SecretKind kind,
                                            @NotNull PasswordStoragePolicy policy) {
        String compositeKey = buildCompositeKey(dataSourceId, kind);
        char[] sessionVal = sessionSecrets.get(compositeKey);
        if (sessionVal != null && sessionVal.length > 0) {
            return new String(sessionVal);
        }
        if (policy != PasswordStoragePolicy.FOREVER) {
            return null;
        }
        try {
            PasswordSafe safe = PasswordSafe.getInstance();
            if (safe == null) {
                return null;
            }
            CredentialAttributes attrs = createAttributes(dataSourceId, kind);
            String password = safe.getPassword(attrs);
            return (password == null || password.isEmpty()) ? null : password;
        } catch (Throwable ex) {
            LOG.warn("Failed to read secret from PasswordSafe for key " + compositeKey, ex);
            return null;
        }
    }

    /**
     * Checks whether a non-empty secret exists for the given DataSource & slot.
     * Must be invoked on a background thread (never EDT).
     */
    public boolean hasStoredSecret(@NotNull String dataSourceId,
                                   @NotNull SecretKind kind,
                                   @NotNull PasswordStoragePolicy policy) {
        String compositeKey = buildCompositeKey(dataSourceId, kind);
        char[] sessionVal = sessionSecrets.get(compositeKey);
        if (sessionVal != null && sessionVal.length > 0) {
            return true;
        }
        if (policy != PasswordStoragePolicy.FOREVER) {
            return false;
        }
        String stored = getStoredSecret(dataSourceId, kind, policy);
        return stored != null && !stored.isEmpty();
    }

    /**
     * Deletes a single secret slot from both session cache and {@link PasswordSafe}.
     * Must be invoked on a background thread (never EDT).
     */
    public void deleteSecret(@NotNull String dataSourceId, @NotNull SecretKind kind) {
        removeSessionSecret(buildCompositeKey(dataSourceId, kind));
        setPasswordSafe(dataSourceId, kind, null, null);
    }

    /**
     * Deletes ALL secret slots belonging to {@code dataSourceId}.
     * Must be invoked on a background thread (never EDT).
     */
    public void deleteAllSecrets(@NotNull String dataSourceId) {
        for (SecretKind kind : SecretKind.values()) {
            deleteSecret(dataSourceId, kind);
        }
    }

    /**
     * Adjusts storage backend when a user changes a DataSource's {@link PasswordStoragePolicy}
     * without re-typing the password (e.g. moving from FOREVER -> SESSION or FOREVER -> NEVER).
     * Must be invoked on a background thread.
     */
    public void migratePolicyIfNeeded(@NotNull String dataSourceId,
                                      @NotNull SecretKind kind,
                                      @Nullable String userName,
                                      @NotNull PasswordStoragePolicy newPolicy) {
        if (newPolicy == PasswordStoragePolicy.NEVER) {
            deleteSecret(dataSourceId, kind);
            return;
        }
        String compositeKey = buildCompositeKey(dataSourceId, kind);
        if (newPolicy == PasswordStoragePolicy.SESSION) {
            if (!sessionSecrets.containsKey(compositeKey)) {
                String fromSafe = getStoredSecret(dataSourceId, kind, PasswordStoragePolicy.FOREVER);
                if (fromSafe != null && !fromSafe.isEmpty()) {
                    putSessionSecretInternal(compositeKey, fromSafe.toCharArray());
                }
            }
            setPasswordSafe(dataSourceId, kind, userName, null);
        } else if (newPolicy == PasswordStoragePolicy.FOREVER) {
            char[] fromSession = sessionSecrets.get(compositeKey);
            if (fromSession != null && fromSession.length > 0) {
                setPasswordSafe(dataSourceId, kind, userName, fromSession);
                removeSessionSecret(compositeKey);
            }
        }
    }

    private void setPasswordSafe(@NotNull String dataSourceId,
                                 @NotNull SecretKind kind,
                                 @Nullable String userName,
                                 @Nullable char[] secret) {
        try {
            PasswordSafe safe = PasswordSafe.getInstance();
            if (safe == null) {
                return;
            }
            CredentialAttributes attrs = createAttributes(dataSourceId, kind);
            if (secret == null || secret.length == 0) {
                safe.set(attrs, null);
            } else {
                safe.set(attrs, new Credentials(userName != null ? userName : "", secret));
            }
        } catch (Throwable ex) {
            LOG.warn("Failed to update PasswordSafe for key " + buildCompositeKey(dataSourceId, kind), ex);
        }
    }

    private void putSessionSecretInternal(@NotNull String compositeKey, @NotNull char[] secret) {
        char[] copy = Arrays.copyOf(secret, secret.length);
        char[] previous = sessionSecrets.put(compositeKey, copy);
        if (previous != null) {
            Arrays.fill(previous, '\0');
        }
    }

    private void removeSessionSecret(@NotNull String compositeKey) {
        char[] previous = sessionSecrets.remove(compositeKey);
        if (previous != null) {
            Arrays.fill(previous, '\0');
        }
    }

    private static @NotNull String buildCompositeKey(@NotNull String dataSourceId, @NotNull SecretKind kind) {
        return dataSourceId + ":" + kind.getKey();
    }

    @Override
    public void dispose() {
        for (Map.Entry<String, char[]> entry : sessionSecrets.entrySet()) {
            char[] chars = entry.getValue();
            if (chars != null) {
                Arrays.fill(chars, '\0');
            }
        }
        sessionSecrets.clear();
    }
}
