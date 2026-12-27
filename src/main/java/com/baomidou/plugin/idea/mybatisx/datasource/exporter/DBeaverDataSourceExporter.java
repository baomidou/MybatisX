package com.baomidou.plugin.idea.mybatisx.datasource.exporter;

import com.baomidou.plugin.idea.mybatisx.datasource.exporter.NavicatNcxExporter.ExportCredentials;
import com.baomidou.plugin.idea.mybatisx.datasource.model.DbmsType;
import com.baomidou.plugin.idea.mybatisx.datasource.model.JdbcUrlComposer;
import com.baomidou.plugin.idea.mybatisx.datasource.model.MybatisXDataSourceConfig;
import com.baomidou.plugin.idea.mybatisx.datasource.model.SshAuthType;
import com.baomidou.plugin.idea.mybatisx.datasource.model.SshTunnelConfig;
import com.baomidou.plugin.idea.mybatisx.datasource.model.UrlParamEntry;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CharsetEncoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pure-Java exporter generating DBeaver 6.1+ compatible {@code data-sources.json} and
 * optional AES-128-CBC encrypted {@code credentials-config.json} files.
 * <p>
 * Note: DBeaver's default local credential encryption uses a well-known fixed AES key
 * (reversible obfuscation, not strong encryption). Passwords are only exported when
 * explicitly opted in by the caller.
 */
public final class DBeaverDataSourceExporter {

    public static final String DATA_SOURCES_FILE = "data-sources.json";
    public static final String CREDENTIALS_FILE = "credentials-config.json";

    /**
     * DBeaver's standard hardcoded local AES-128 key: {@code babb4a9f774ab853c96c2d653dfe544a}.
     */
    static final byte[] DBEAVER_AES_KEY = new byte[]{
        (byte) 0xba, (byte) 0xbb, (byte) 0x4a, (byte) 0x9f,
        (byte) 0x77, (byte) 0x4a, (byte) 0xb8, (byte) 0x53,
        (byte) 0xc9, (byte) 0x6c, (byte) 0x2d, (byte) 0x65,
        (byte) 0x3d, (byte) 0xfe, (byte) 0x54, (byte) 0x4a
    };

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private DBeaverDataSourceExporter() {
    }

    public record DriverRef(@NotNull String provider, @NotNull String driver) {
    }

    public record ExportBundle(
        int exportedCount,
        @NotNull String dataSourcesJson,
        byte @Nullable [] encryptedCredentials
    ) {
        public boolean hasCredentialsFile() {
            return encryptedCredentials != null && encryptedCredentials.length > 0;
        }
    }

    public static @NotNull DriverRef mapDriver(@NotNull DbmsType dbms) {
        return switch (dbms) {
            case MYSQL -> new DriverRef("mysql", "mysql8");
            case MARIADB -> new DriverRef("mysql", "mariaDB");
            case POSTGRESQL -> new DriverRef("postgresql", "postgres-jdbc");
            case ORACLE -> new DriverRef("oracle", "oracle_thin");
            case SQLSERVER -> new DriverRef("sqlserver", "microsoft");
            case SQLITE -> new DriverRef("sqlite", "sqlite_jdbc");
            case CLICKHOUSE -> new DriverRef("generic", "yandex_clickhouse");
            case DM -> new DriverRef("generic", "dameng");
            case KINGBASE -> new DriverRef("generic", "kingbase");
            case OCEANBASE -> new DriverRef("mysql", "oceanbase");
            case TIDB -> new DriverRef("mysql", "tidb");
            case DORIS, STARROCKS -> new DriverRef("mysql", "mysql8");
            case DB2 -> new DriverRef("db2", "db2_jdbc");
            case H2 -> new DriverRef("h2", "h2_embedded");
            case CUSTOM -> new DriverRef("generic", "generic");
        };
    }

    public static @NotNull ExportBundle exportToDirectory(
        @NotNull List<MybatisXDataSourceConfig> configs,
        @Nullable Map<DbmsType, List<UrlParamEntry>> defaultUrlParamsByDbms,
        @Nullable Map<String, ExportCredentials> credentialsByDsId,
        boolean includePasswords,
        @NotNull Path targetDir
    ) throws IOException {
        ExportBundle bundle = buildExportBundle(configs, defaultUrlParamsByDbms, credentialsByDsId, includePasswords);
        Files.createDirectories(targetDir);
        Files.writeString(targetDir.resolve(DATA_SOURCES_FILE), bundle.dataSourcesJson(), StandardCharsets.UTF_8);
        if (bundle.hasCredentialsFile() && bundle.encryptedCredentials() != null) {
            Files.write(targetDir.resolve(CREDENTIALS_FILE), bundle.encryptedCredentials());
        }
        return bundle;
    }

    public static @NotNull ExportBundle buildExportBundle(
        @NotNull List<MybatisXDataSourceConfig> configs,
        @Nullable Map<DbmsType, List<UrlParamEntry>> defaultUrlParamsByDbms,
        @Nullable Map<String, ExportCredentials> credentialsByDsId,
        boolean includePasswords
    ) throws IOException {
        JsonObject root = new JsonObject();
        JsonObject foldersObj = new JsonObject();
        JsonObject connectionsObj = new JsonObject();
        JsonObject credentialsObj = new JsonObject();
        Set<String> seenFolders = new LinkedHashSet<>();
        int exportedCount = 0;

        for (MybatisXDataSourceConfig cfg : configs) {
            if (cfg == null) {
                continue;
            }
            DbmsType dbms = cfg.getDbmsTypeOption();
            DriverRef driverRef = mapDriver(dbms);
            String connId = sanitizeConnectionId(cfg.getId(), driverRef.driver(), exportedCount);

            JsonObject conn = new JsonObject();
            conn.addProperty("provider", driverRef.provider());
            conn.addProperty("driver", driverRef.driver());
            conn.addProperty("name", cfg.getName());
            conn.addProperty("save-password", includePasswords);
            conn.addProperty("read-only", cfg.isReadOnly());

            String folder = normalizeFolderPath(cfg.getGroupPath());
            if (!folder.isEmpty()) {
                conn.addProperty("folder", folder);
                registerFolderHierarchy(seenFolders, folder);
            }

            List<UrlParamEntry> defaults = defaultUrlParamsByDbms != null
                ? defaultUrlParamsByDbms.get(dbms)
                : null;
            String effectiveUrl = JdbcUrlComposer.composeEffectiveUrl(cfg, defaults);

            JsonObject configuration = new JsonObject();
            if (dbms != DbmsType.SQLITE) {
                configuration.addProperty("host", cfg.getHost());
                int port = cfg.getPort() > 0 ? cfg.getPort() : dbms.getDefaultPort();
                configuration.addProperty("port", String.valueOf(port));
            }
            if (!cfg.getDatabase().isBlank()) {
                configuration.addProperty("database", cfg.getDatabase());
            }
            if (!effectiveUrl.isBlank()) {
                configuration.addProperty("url", effectiveUrl);
            }
            configuration.addProperty("type", "dev");
            configuration.addProperty("auth-model", "native");
            if (dbms == DbmsType.ORACLE) {
                boolean isSid = MybatisXDataSourceConfig.ORACLE_MODE_SID.equalsIgnoreCase(cfg.getOracleConnectionMode());
                JsonObject providerProps = new JsonObject();
                providerProps.addProperty("@dbeaver-sid-service@", isSid ? "SID" : "SERVICE");
                configuration.add("provider-properties", providerProps);
            }

            SshTunnelConfig ssh = cfg.getSsh();
            if (ssh.isEnabled() && !ssh.getHost().isBlank()) {
                JsonObject handlers = new JsonObject();
                JsonObject sshObj = new JsonObject();
                sshObj.addProperty("type", "TUNNEL");
                sshObj.addProperty("enabled", true);
                sshObj.addProperty("save-password", includePasswords);
                JsonObject props = new JsonObject();
                props.addProperty("host", ssh.getHost());
                props.addProperty("port", ssh.getPort() > 0 ? ssh.getPort() : 22);
                boolean isKeyPair = ssh.getAuthTypeOption() == SshAuthType.KEY_PAIR;
                props.addProperty("authType", isKeyPair ? "PUBLIC_KEY" : "PASSWORD");
                if (isKeyPair && !ssh.getPrivateKeyPath().isBlank()) {
                    props.addProperty("keyPath", ssh.getPrivateKeyPath());
                }
                sshObj.add("properties", props);
                handlers.add("ssh_tunnel", sshObj);
                configuration.add("handlers", handlers);
            }

            conn.add("configuration", configuration);
            connectionsObj.add(connId, conn);

            // Credentials block (written only when includePasswords is true)
            if (includePasswords) {
                ExportCredentials creds = credentialsByDsId != null ? credentialsByDsId.get(cfg.getId()) : null;
                JsonObject connCred = new JsonObject();

                JsonObject mainCred = new JsonObject();
                if (!cfg.getUsername().isBlank()) {
                    mainCred.addProperty("user", cfg.getUsername());
                }
                if (creds != null && creds.dbPassword() != null && creds.dbPassword().length > 0) {
                    mainCred.addProperty("password", new String(creds.dbPassword()));
                }
                if (mainCred.size() > 0) {
                    connCred.add("#connection", mainCred);
                }

                if (ssh.isEnabled() && !ssh.getHost().isBlank()) {
                    JsonObject sshCred = new JsonObject();
                    if (!ssh.getUsername().isBlank()) {
                        sshCred.addProperty("user", ssh.getUsername());
                    }
                    boolean isKeyPair = ssh.getAuthTypeOption() == SshAuthType.KEY_PAIR;
                    if (creds != null) {
                        if (isKeyPair && creds.sshPassphrase() != null && creds.sshPassphrase().length > 0) {
                            // DBeaver SSHTunnelImpl stores key passphrases in #handler-ssh_tunnel.password
                            sshCred.addProperty("password", new String(creds.sshPassphrase()));
                        } else if (!isKeyPair && creds.sshPassword() != null && creds.sshPassword().length > 0) {
                            sshCred.addProperty("password", new String(creds.sshPassword()));
                        }
                    }
                    if (sshCred.size() > 0) {
                        connCred.add("#handler-ssh_tunnel", sshCred);
                    }
                }

                if (connCred.size() > 0) {
                    credentialsObj.add(connId, connCred);
                }
            }

            exportedCount++;
        }

        for (String folder : seenFolders) {
            foldersObj.add(folder, new JsonObject());
        }
        root.add("folders", foldersObj);
        root.add("connections", connectionsObj);

        String dataSourcesJson = GSON.toJson(root);
        byte[] encryptedCreds = null;
        if (includePasswords && credentialsObj.size() > 0) {
            char[] credChars = GSON.toJson(credentialsObj).toCharArray();
            try {
                encryptedCreds = encryptCredentials(credChars);
            } finally {
                Arrays.fill(credChars, '\0');
            }
        }
        return new ExportBundle(exportedCount, dataSourcesJson, encryptedCreds);
    }

    /**
     * Encrypts DBeaver {@code credentials-config.json} plaintext using AES-128-CBC with
     * a random 16-byte IV prepended to the ciphertext.
     */
    static byte @NotNull [] encryptCredentials(char @NotNull [] plaintext) throws IOException {
        byte[] plainBytes = encodeUtf8Bytes(plaintext);
        try {
            byte[] iv = new byte[16];
            SECURE_RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(DBEAVER_AES_KEY, "AES"), new IvParameterSpec(iv));
            byte[] ciphertext = cipher.doFinal(plainBytes);
            byte[] out = new byte[iv.length + ciphertext.length];
            System.arraycopy(iv, 0, out, 0, iv.length);
            System.arraycopy(ciphertext, 0, out, iv.length, ciphertext.length);
            Arrays.fill(ciphertext, (byte) 0);
            return out;
        } catch (GeneralSecurityException ex) {
            throw new IOException("Failed to encrypt DBeaver credentials: " + ex.getMessage(), ex);
        } finally {
            Arrays.fill(plainBytes, (byte) 0);
        }
    }

    /**
     * Decrypts DBeaver {@code credentials-config.json} bytes (first 16 bytes = IV).
     * Used for round-trip verification in unit tests.
     */
    static char @NotNull [] decryptCredentials(byte @NotNull [] fileBytes) throws IOException {
        if (fileBytes.length <= 16) {
            throw new IOException("Invalid DBeaver credentials file: too short");
        }
        byte[] iv = Arrays.copyOfRange(fileBytes, 0, 16);
        byte[] ciphertext = Arrays.copyOfRange(fileBytes, 16, fileBytes.length);
        byte[] plainBytes = null;
        try {
            Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(DBEAVER_AES_KEY, "AES"), new IvParameterSpec(iv));
            plainBytes = cipher.doFinal(ciphertext);
            CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
            CharBuffer cb = decoder.decode(ByteBuffer.wrap(plainBytes));
            char[] chars = new char[cb.remaining()];
            cb.get(chars);
            if (cb.hasArray()) {
                Arrays.fill(cb.array(), '\0');
            }
            return chars;
        } catch (GeneralSecurityException | CharacterCodingException ex) {
            throw new IOException("Failed to decrypt DBeaver credentials: " + ex.getMessage(), ex);
        } finally {
            Arrays.fill(iv, (byte) 0);
            Arrays.fill(ciphertext, (byte) 0);
            if (plainBytes != null) {
                Arrays.fill(plainBytes, (byte) 0);
            }
        }
    }

    private static @NotNull String sanitizeConnectionId(@Nullable String rawId,
                                                        @NotNull String driver,
                                                        int index) {
        if (rawId != null && !rawId.isBlank()) {
            return rawId.trim();
        }
        return driver + "-" + (index + 1);
    }

    private static @NotNull String normalizeFolderPath(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String cleaned = raw.replace('\\', '/').trim();
        StringBuilder sb = new StringBuilder();
        for (String part : cleaned.split("/")) {
            String trimmed = part.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append('/');
            }
            sb.append(trimmed);
        }
        return sb.toString();
    }

    private static void registerFolderHierarchy(@NotNull Set<String> seen, @NotNull String folder) {
        String[] parts = folder.split("/");
        StringBuilder path = new StringBuilder();
        for (String part : parts) {
            if (path.length() > 0) {
                path.append('/');
            }
            path.append(part);
            seen.add(path.toString());
        }
    }

    private static byte @NotNull [] encodeUtf8Bytes(char @NotNull [] chars) throws IOException {
        CharsetEncoder encoder = StandardCharsets.UTF_8.newEncoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT);
        ByteBuffer bb = null;
        try {
            bb = encoder.encode(CharBuffer.wrap(chars));
            byte[] out = new byte[bb.remaining()];
            bb.get(out);
            return out;
        } catch (CharacterCodingException ex) {
            throw new IOException("Invalid UTF-8 characters in credentials", ex);
        } finally {
            if (bb != null && bb.hasArray()) {
                Arrays.fill(bb.array(), (byte) 0);
            }
        }
    }
}
