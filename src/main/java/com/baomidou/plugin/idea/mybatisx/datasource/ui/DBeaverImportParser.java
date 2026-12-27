package com.baomidou.plugin.idea.mybatisx.datasource.ui;

import com.baomidou.plugin.idea.mybatisx.datasource.model.AuthType;
import com.baomidou.plugin.idea.mybatisx.datasource.model.DbmsType;
import com.baomidou.plugin.idea.mybatisx.datasource.model.MybatisXDataSourceConfig;
import com.baomidou.plugin.idea.mybatisx.datasource.model.SecretMasker;
import com.baomidou.plugin.idea.mybatisx.datasource.model.SshAuthType;
import com.baomidou.plugin.idea.mybatisx.datasource.model.SshTunnelConfig;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.JdbcUrlParser;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayOutputStream;
import java.io.CharArrayReader;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Pure-Java parser and credential decryptor for DBeaver 6.1+ data source configurations.
 * <p>
 * Supports:
 * <ul>
 *   <li>A {@code .dbeaver} directory or a {@code data-sources.json} file (auto-detecting sibling {@code credentials-config.json})</li>
 *   <li>DBeaver {@code .dbp} ZIP export archives (with zip-slip path validation and strict decompression size limits)</li>
 * </ul>
 * <p>
 * Security:
 * <ul>
 *   <li>Uses JDK {@code javax.crypto} AES-128-CBC (PKCS5Padding) with DBeaver's default local key.</li>
 *   <li>Missing, malformed, or custom-key-encrypted {@code credentials-config.json} files degrade silently
 *       to empty passwords without ever logging or emitting ciphertext or plaintext.</li>
 *   <li>Decrypted passwords and passphrases are stored exclusively in {@code char[]} buffers and zero-filled via {@link ParseResult#wipe()}.</li>
 * </ul>
 */
public final class DBeaverImportParser {

    /**
     * DBeaver 6.1+ default local AES-128 key ({@code babb4a9f774ab853c96c2d653dfe544a}, 16 bytes).
     */
    private static final byte[] DEFAULT_CREDENTIAL_KEY = new byte[]{
        (byte) 0xba, (byte) 0xbb, (byte) 0x4a, (byte) 0x9f,
        (byte) 0x77, (byte) 0x4a, (byte) 0xb8, (byte) 0x53,
        (byte) 0xc9, (byte) 0x6c, (byte) 0x2d, (byte) 0x65,
        (byte) 0x3d, (byte) 0xfe, (byte) 0x54, (byte) 0x4a
    };

    private static final String AES_CBC_TRANSFORMATION = "AES/CBC/PKCS5Padding";
    private static final int AES_BLOCK_BYTES = 16;

    /** Maximum allowed bytes for a single config file or ZIP entry (5 MB). */
    public static final int MAX_ENTRY_BYTES = 5 * 1024 * 1024;
    /** Maximum allowed total extracted bytes across a {@code .dbp} archive (5 MB). */
    public static final int MAX_TOTAL_ARCHIVE_BYTES = 5 * 1024 * 1024;
    /** Maximum ZIP entries inspected in a {@code .dbp} archive to guard against archive DoS. */
    private static final int MAX_ZIP_ENTRIES = 2000;

    private static final String DATA_SOURCES_FILE = "data-sources.json";
    private static final String CREDENTIALS_FILE = "credentials-config.json";

    private static final Pattern ORACLE_URL_SID_PATTERN = Pattern.compile(
        "^jdbc:oracle:[^:]*:@(?!//)[^/?:;]+(?::\\d+)?:[^?;]+.*$",
        Pattern.CASE_INSENSITIVE
    );
    private static final Pattern ORACLE_URL_SERVICE_PATTERN = Pattern.compile(
        "^jdbc:oracle:[^:]*:@//.*$",
        Pattern.CASE_INSENSITIVE
    );

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private DBeaverImportParser() {
    }

    public enum PasswordStatus {
        DECRYPTED,
        MISSING,
        DECRYPT_FAILED
    }

    public record SkippedConnection(@NotNull String id,
                                    @NotNull String name,
                                    @NotNull String rawType,
                                    @NotNull String reason) {
    }

    public static final class DBeaverParseException extends Exception {
        public DBeaverParseException(@NotNull String message) {
            super(message);
        }

        public DBeaverParseException(@NotNull String message, @Nullable Throwable cause) {
            super(message, cause);
        }
    }

    public static final class ParsedConnection implements AutoCloseable {
        private final String connectionId;
        private final MybatisXDataSourceConfig config;
        private final PasswordStatus dbPasswordStatus;
        private final PasswordStatus sshPasswordStatus;
        private final PasswordStatus sshPassphraseStatus;
        private char @Nullable [] dbPassword;
        private char @Nullable [] sshPassword;
        private char @Nullable [] sshPassphrase;

        ParsedConnection(@NotNull String connectionId,
                         @NotNull MybatisXDataSourceConfig config,
                         @NotNull PasswordStatus dbPasswordStatus,
                         char @Nullable [] dbPassword,
                         @NotNull PasswordStatus sshPasswordStatus,
                         char @Nullable [] sshPassword,
                         @NotNull PasswordStatus sshPassphraseStatus,
                         char @Nullable [] sshPassphrase) {
            this.connectionId = connectionId;
            this.config = config;
            this.dbPasswordStatus = dbPasswordStatus;
            this.dbPassword = copyNonEmpty(dbPassword);
            this.sshPasswordStatus = sshPasswordStatus;
            this.sshPassword = copyNonEmpty(sshPassword);
            this.sshPassphraseStatus = sshPassphraseStatus;
            this.sshPassphrase = copyNonEmpty(sshPassphrase);
        }

        public @NotNull String connectionId() {
            return connectionId;
        }

        public @NotNull MybatisXDataSourceConfig config() {
            return config;
        }

        public @NotNull PasswordStatus dbPasswordStatus() {
            return dbPasswordStatus;
        }

        public @NotNull PasswordStatus sshPasswordStatus() {
            return sshPasswordStatus;
        }

        public @NotNull PasswordStatus sshPassphraseStatus() {
            return sshPassphraseStatus;
        }

        public boolean hasDbPassword() {
            return dbPassword != null && dbPassword.length > 0;
        }

        public char @Nullable [] copyDbPassword() {
            return dbPassword == null ? null : Arrays.copyOf(dbPassword, dbPassword.length);
        }

        public boolean hasSshPassword() {
            return sshPassword != null && sshPassword.length > 0;
        }

        public char @Nullable [] copySshPassword() {
            return sshPassword == null ? null : Arrays.copyOf(sshPassword, sshPassword.length);
        }

        public boolean hasSshPassphrase() {
            return sshPassphrase != null && sshPassphrase.length > 0;
        }

        public char @Nullable [] copySshPassphrase() {
            return sshPassphrase == null ? null : Arrays.copyOf(sshPassphrase, sshPassphrase.length);
        }

        char @Nullable [] dbPasswordRefForTest() {
            return dbPassword;
        }

        char @Nullable [] sshPasswordRefForTest() {
            return sshPassword;
        }

        char @Nullable [] sshPassphraseRefForTest() {
            return sshPassphrase;
        }

        public void wipe() {
            if (dbPassword != null) {
                Arrays.fill(dbPassword, '\0');
                dbPassword = null;
            }
            if (sshPassword != null) {
                Arrays.fill(sshPassword, '\0');
                sshPassword = null;
            }
            if (sshPassphrase != null) {
                Arrays.fill(sshPassphrase, '\0');
                sshPassphrase = null;
            }
        }

        @Override
        public void close() {
            wipe();
        }
    }

    public static final class ParseResult implements AutoCloseable {
        private final List<ParsedConnection> connections;
        private final List<SkippedConnection> skippedConnections;
        private final List<String> warnings;
        private final boolean credentialsFileFound;
        private final boolean credentialsDecryptFailed;

        ParseResult(@NotNull List<ParsedConnection> connections,
                    @NotNull List<SkippedConnection> skippedConnections,
                    @NotNull List<String> warnings,
                    boolean credentialsFileFound,
                    boolean credentialsDecryptFailed) {
            this.connections = Collections.unmodifiableList(new ArrayList<>(connections));
            this.skippedConnections = Collections.unmodifiableList(new ArrayList<>(skippedConnections));
            this.warnings = Collections.unmodifiableList(new ArrayList<>(warnings));
            this.credentialsFileFound = credentialsFileFound;
            this.credentialsDecryptFailed = credentialsDecryptFailed;
        }

        public @NotNull List<ParsedConnection> connections() {
            return connections;
        }

        public @NotNull List<SkippedConnection> skippedConnections() {
            return skippedConnections;
        }

        public int skippedCount() {
            return skippedConnections.size();
        }

        public @NotNull List<String> warnings() {
            return warnings;
        }

        public boolean isCredentialsFileFound() {
            return credentialsFileFound;
        }

        public boolean isCredentialsDecryptFailed() {
            return credentialsDecryptFailed;
        }

        public void wipe() {
            for (ParsedConnection conn : connections) {
                conn.wipe();
            }
        }

        @Override
        public void close() {
            wipe();
        }
    }

    /**
     * Computes the default DBeaver 6.1+ {@code .dbeaver} directory for the current OS.
     * Intended only for initializing a file chooser location — never used for silent auto-scanning.
     */
    public static @Nullable Path detectDefaultDBeaverDirectory() {
        return resolveDefaultDBeaverDirectory(
            System.getProperty("os.name", ""),
            System.getProperty("user.home"),
            System.getenv("APPDATA")
        );
    }

    /**
     * Returns the default DBeaver {@code .dbeaver} directory if and only if it exists and is readable.
     */
    public static @Nullable Path findExistingDefaultDBeaverDirectory() {
        Path candidate = detectDefaultDBeaverDirectory();
        if (candidate != null && Files.isDirectory(candidate) && Files.isReadable(candidate)) {
            return candidate;
        }
        return null;
    }

    static @Nullable Path resolveDefaultDBeaverDirectory(@NotNull String osName,
                                                         @Nullable String userHome,
                                                         @Nullable String appData) {
        String lowerOs = osName.toLowerCase(Locale.ROOT);
        if (lowerOs.contains("win")) {
            if (appData != null && !appData.isBlank()) {
                return Path.of(appData.trim(), "DBeaverData", "workspace6", "General", ".dbeaver");
            }
            if (userHome != null && !userHome.isBlank()) {
                return Path.of(userHome.trim(), "AppData", "Roaming", "DBeaverData", "workspace6", "General", ".dbeaver");
            }
            return null;
        }
        if (lowerOs.contains("mac") || lowerOs.contains("darwin")) {
            if (userHome != null && !userHome.isBlank()) {
                return Path.of(userHome.trim(), "Library", "DBeaverData", "workspace6", "General", ".dbeaver");
            }
            return null;
        }
        if (userHome != null && !userHome.isBlank()) {
            return Path.of(userHome.trim(), ".local", "share", "DBeaverData", "workspace6", "General", ".dbeaver");
        }
        return null;
    }

    /**
     * Parses a DBeaver {@code .dbeaver} directory, {@code data-sources.json} file, or {@code .dbp} archive.
     */
    public static @NotNull ParseResult parse(@NotNull Path sourcePath) throws DBeaverParseException {
        if (!Files.exists(sourcePath)) {
            throw new DBeaverParseException("Path does not exist: " + sourcePath);
        }

        if (Files.isDirectory(sourcePath)) {
            Path dataSourcesFile = sourcePath.resolve(DATA_SOURCES_FILE);
            if (!Files.isRegularFile(dataSourcesFile)) {
                Path nested = sourcePath.resolve(".dbeaver").resolve(DATA_SOURCES_FILE);
                if (Files.isRegularFile(nested)) {
                    dataSourcesFile = nested;
                } else {
                    throw new DBeaverParseException("No data-sources.json found in directory: " + sourcePath);
                }
            }
            return parseDataSourcesFile(dataSourcesFile);
        }

        String fileName = sourcePath.getFileName() != null ? sourcePath.getFileName().toString() : "";
        if (fileName.toLowerCase(Locale.ROOT).endsWith(".dbp")) {
            try (InputStream in = Files.newInputStream(sourcePath)) {
                return parseDbpArchive(in, fileName);
            } catch (IOException ex) {
                throw new DBeaverParseException("Failed to read .dbp archive: " + ex.getMessage(), ex);
            }
        }

        return parseDataSourcesFile(sourcePath);
    }

    private static @NotNull ParseResult parseDataSourcesFile(@NotNull Path dataSourcesFile) throws DBeaverParseException {
        if (!Files.isRegularFile(dataSourcesFile)) {
            throw new DBeaverParseException("Not a readable file: " + dataSourcesFile);
        }
        String jsonText;
        try {
            long size = Files.size(dataSourcesFile);
            if (size > MAX_ENTRY_BYTES) {
                throw new DBeaverParseException("data-sources.json exceeds maximum allowed size (" + MAX_ENTRY_BYTES + " bytes)");
            }
            byte[] raw = readBoundedStream(Files.newInputStream(dataSourcesFile), MAX_ENTRY_BYTES, "data-sources.json");
            jsonText = new String(raw, StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new DBeaverParseException("Failed to read data-sources.json: " + ex.getMessage(), ex);
        }

        byte[] credentialsBytes = null;
        boolean credentialsOversized = false;
        Path parent = dataSourcesFile.getParent();
        if (parent != null) {
            Path credFile = parent.resolve(CREDENTIALS_FILE);
            if (Files.isRegularFile(credFile) && Files.isReadable(credFile)) {
                try {
                    long credSize = Files.size(credFile);
                    if (credSize > MAX_ENTRY_BYTES) {
                        credentialsOversized = true;
                    } else if (credSize > 0) {
                        credentialsBytes = readBoundedStream(Files.newInputStream(credFile), MAX_ENTRY_BYTES, CREDENTIALS_FILE);
                    }
                } catch (IOException | DBeaverParseException ignored) {
                    credentialsOversized = true;
                }
            }
        }

        String label = dataSourcesFile.getFileName() != null
            ? dataSourcesFile.getFileName().toString()
            : DATA_SOURCES_FILE;
        try {
            if (credentialsOversized) {
                // Trigger silent DECRYPT_FAILED degradation without leaking file details
                return parseJson(jsonText, new byte[]{0}, label);
            }
            return parseJson(jsonText, credentialsBytes, label);
        } finally {
            if (credentialsBytes != null) {
                Arrays.fill(credentialsBytes, (byte) 0);
            }
        }
    }

    /**
     * Parses a DBeaver {@code .dbp} ZIP archive stream with strict path-traversal and size limits.
     */
    public static @NotNull ParseResult parseDbpArchive(@NotNull InputStream zipStream,
                                                       @Nullable String sourceLabel) throws DBeaverParseException {
        return parseDbpArchive(zipStream, sourceLabel, MAX_ENTRY_BYTES, MAX_TOTAL_ARCHIVE_BYTES);
    }

    static @NotNull ParseResult parseDbpArchive(@NotNull InputStream zipStream,
                                                @Nullable String sourceLabel,
                                                int maxEntryBytes,
                                                int maxTotalBytes) throws DBeaverParseException {
        Map<String, String> dataSourcesByDir = new LinkedHashMap<>();
        Map<String, byte[]> credentialsByDir = new LinkedHashMap<>();

        try (ZipInputStream zis = new ZipInputStream(zipStream, StandardCharsets.UTF_8)) {
            int entryCount = 0;
            int totalExtractedBytes = 0;
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                entryCount++;
                if (entryCount > MAX_ZIP_ENTRIES) {
                    throw new DBeaverParseException("Archive exceeds maximum allowed entry count (" + MAX_ZIP_ENTRIES + ")");
                }
                String normalized = validateAndNormalizeZipEntryName(entry.getName());
                if (entry.isDirectory()) {
                    zis.closeEntry();
                    continue;
                }

                String matchedDir = matchAllowedConfigDir(normalized, DATA_SOURCES_FILE);
                if (matchedDir != null) {
                    int remainingBudget = maxTotalBytes - totalExtractedBytes;
                    if (remainingBudget < 0) {
                        throw new DBeaverParseException("Archive total extracted size exceeds limit (" + maxTotalBytes + " bytes)");
                    }
                    int limit = Math.min(maxEntryBytes, remainingBudget);
                    byte[] bytes = readZipEntryBounded(zis, limit, maxEntryBytes, maxTotalBytes, totalExtractedBytes);
                    totalExtractedBytes += bytes.length;
                    dataSourcesByDir.put(matchedDir, new String(bytes, StandardCharsets.UTF_8));
                    zis.closeEntry();
                    continue;
                }

                String credDir = matchAllowedConfigDir(normalized, CREDENTIALS_FILE);
                if (credDir != null) {
                    int remainingBudget = maxTotalBytes - totalExtractedBytes;
                    if (remainingBudget < 0) {
                        throw new DBeaverParseException("Archive total extracted size exceeds limit (" + maxTotalBytes + " bytes)");
                    }
                    int limit = Math.min(maxEntryBytes, remainingBudget);
                    byte[] bytes = readZipEntryBounded(zis, limit, maxEntryBytes, maxTotalBytes, totalExtractedBytes);
                    totalExtractedBytes += bytes.length;
                    byte[] previous = credentialsByDir.put(credDir, bytes);
                    if (previous != null) {
                        Arrays.fill(previous, (byte) 0);
                    }
                    zis.closeEntry();
                    continue;
                }

                zis.closeEntry();
            }

            if (dataSourcesByDir.isEmpty()) {
                throw new DBeaverParseException("No data-sources.json found in .dbp archive");
            }

            List<ParsedConnection> allConnections = new ArrayList<>();
            List<SkippedConnection> allSkipped = new ArrayList<>();
            List<String> allWarnings = new ArrayList<>();
            boolean anyCredFound = false;
            boolean anyCredFailed = false;

            try {
                for (Map.Entry<String, String> dsEntry : dataSourcesByDir.entrySet()) {
                    String dirKey = dsEntry.getKey();
                    byte[] credBytes = credentialsByDir.get(dirKey);
                    ParseResult partial = parseJson(dsEntry.getValue(), credBytes, sourceLabel);
                    allConnections.addAll(partial.connections());
                    allSkipped.addAll(partial.skippedConnections());
                    allWarnings.addAll(partial.warnings());
                    if (partial.isCredentialsFileFound()) {
                        anyCredFound = true;
                    }
                    if (partial.isCredentialsDecryptFailed()) {
                        anyCredFailed = true;
                    }
                }
            } catch (DBeaverParseException ex) {
                for (ParsedConnection conn : allConnections) {
                    conn.wipe();
                }
                throw ex;
            }

            return new ParseResult(allConnections, allSkipped, allWarnings, anyCredFound, anyCredFailed);
        } catch (IOException ex) {
            throw new DBeaverParseException("Failed to read .dbp archive: " + ex.getMessage(), ex);
        } finally {
            for (byte[] bytes : credentialsByDir.values()) {
                if (bytes != null) {
                    Arrays.fill(bytes, (byte) 0);
                }
            }
            credentialsByDir.clear();
        }
    }

    /**
     * Parses a {@code data-sources.json} string together with optional raw encrypted
     * {@code credentials-config.json} bytes.
     */
    public static @NotNull ParseResult parseJson(@NotNull String dataSourcesJson,
                                                 byte @Nullable [] encryptedCredentialsBytes,
                                                 @Nullable String sourceLabel) throws DBeaverParseException {
        JsonObject root = parseDataSourcesRoot(dataSourcesJson);
        JsonObject connectionsObj = getJsonObject(root, "connections");
        if (connectionsObj == null) {
            return new ParseResult(
                List.of(),
                List.of(),
                List.of(),
                encryptedCredentialsBytes != null && encryptedCredentialsBytes.length > 0,
                false
            );
        }

        boolean credentialsFound = encryptedCredentialsBytes != null && encryptedCredentialsBytes.length > 0;
        boolean credentialsDecryptFailed = false;
        Map<String, ConnectionCredentials> credentialsByConnId = null;

        if (credentialsFound) {
            credentialsByConnId = decryptAndParseCredentials(encryptedCredentialsBytes);
            if (credentialsByConnId == null) {
                credentialsDecryptFailed = true;
            }
        }

        List<ParsedConnection> parsed = new ArrayList<>();
        List<SkippedConnection> skipped = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        if (credentialsDecryptFailed) {
            warnings.add("Failed to decrypt credentials-config.json; passwords were left empty.");
        }

        try {
            for (Map.Entry<String, JsonElement> entry : connectionsObj.entrySet()) {
                String connId = entry.getKey();
                if (entry.getValue() == null || !entry.getValue().isJsonObject()) {
                    continue;
                }
                JsonObject connObj = entry.getValue().getAsJsonObject();
                ConnectionCredentials creds = credentialsByConnId != null ? credentialsByConnId.get(connId) : null;
                parseSingleConnection(
                    connId,
                    connObj,
                    creds,
                    credentialsDecryptFailed,
                    sourceLabel,
                    parsed,
                    skipped,
                    warnings
                );
            }
            return new ParseResult(parsed, skipped, warnings, credentialsFound, credentialsDecryptFailed);
        } catch (RuntimeException ex) {
            for (ParsedConnection conn : parsed) {
                conn.wipe();
            }
            throw new DBeaverParseException("Unexpected error while parsing DBeaver configuration", ex);
        } finally {
            if (credentialsByConnId != null) {
                for (ConnectionCredentials creds : credentialsByConnId.values()) {
                    creds.wipe();
                }
                credentialsByConnId.clear();
            }
        }
    }

    private static void parseSingleConnection(@NotNull String connId,
                                              @NotNull JsonObject connObj,
                                              @Nullable ConnectionCredentials creds,
                                              boolean credentialsDecryptFailed,
                                              @Nullable String sourceLabel,
                                              @NotNull List<ParsedConnection> outParsed,
                                              @NotNull List<SkippedConnection> outSkipped,
                                              @NotNull List<String> outWarnings) {
        String name = getString(connObj, "name");
        if (name == null || name.isBlank()) {
            name = connId;
        }
        String provider = getString(connObj, "provider");
        String driver = getString(connObj, "driver");
        String folder = normalizeGroupPath(getString(connObj, "folder"));
        Boolean savePassword = getBoolean(connObj, "save-password");
        Boolean readOnly = getBoolean(connObj, "read-only");

        JsonObject configObj = getJsonObject(connObj, "configuration");
        String rawUrl = configObj != null ? getString(configObj, "url") : null;
        String host = configObj != null ? getString(configObj, "host") : null;
        Integer port = configObj != null ? getPort(configObj, "port") : null;
        String database = configObj != null ? getString(configObj, "database") : null;
        String server = configObj != null ? getString(configObj, "server") : null;

        SecretMasker.SanitizedUrlResult sanitizedUrlResult = (rawUrl != null && !rawUrl.isBlank())
            ? SecretMasker.extractAndStripUrlSecrets(rawUrl)
            : null;
        String sanitizedUrl = sanitizedUrlResult != null ? sanitizedUrlResult.sanitizedUrl() : null;
        JdbcUrlParser.ParsedJdbcUrl parsedUrl = (sanitizedUrl != null && !sanitizedUrl.isBlank())
            ? JdbcUrlParser.parse(sanitizedUrl)
            : null;

        DbmsType dbms = resolveDbmsType(provider, driver, sanitizedUrl);
        if (dbms == null) {
            String rawType = buildRawTypeLabel(provider, driver);
            String reason = "Unsupported database type: " + rawType;
            outSkipped.add(new SkippedConnection(connId, name, rawType, reason));
            outWarnings.add("Skipped connection '" + name + "' (" + reason + ")");
            return;
        }

        MybatisXDataSourceConfig cfg = MybatisXDataSourceConfig.createDefault(name, dbms);
        if (!folder.isEmpty()) {
            cfg.setGroupPath(folder);
        }
        if (Boolean.TRUE.equals(readOnly)) {
            cfg.setReadOnly(true);
        }

        // Populate connection target fields (URL takes priority when parseable)
        populateTargetFields(cfg, dbms, configObj, sanitizedUrl, parsedUrl, host, port, database, server);

        // Resolve DB username & password
        JsonObject authProps = configObj != null ? getJsonObject(configObj, "auth-properties") : null;
        String username = firstNonBlank(
            creds != null ? creds.dbUser : null,
            getFirstString(authProps, "user", "username", "userName"),
            getFirstString(configObj, "user", "username", "userName"),
            sanitizedUrlResult != null ? sanitizedUrlResult.extractedUsername() : null
        );
        if (username != null) {
            cfg.setUsername(username);
            if (cfg.getAuthTypeOption() == AuthType.NO_AUTH) {
                cfg.setAuthTypeOption(AuthType.USER_PASSWORD);
            }
        }

        char[] dbPwd = null;
        PasswordStatus dbPwdStatus;
        if (creds != null && creds.dbPassword != null && creds.dbPassword.length > 0) {
            dbPwd = Arrays.copyOf(creds.dbPassword, creds.dbPassword.length);
            dbPwdStatus = PasswordStatus.DECRYPTED;
        } else if (sanitizedUrlResult != null
            && sanitizedUrlResult.extractedPassword() != null
            && !sanitizedUrlResult.extractedPassword().isEmpty()) {
            dbPwd = sanitizedUrlResult.extractedPassword().toCharArray();
            dbPwdStatus = PasswordStatus.DECRYPTED;
        } else {
            String inlineAuthPwd = getString(authProps, "password");
            if (inlineAuthPwd != null && !inlineAuthPwd.isEmpty()) {
                dbPwd = inlineAuthPwd.toCharArray();
                dbPwdStatus = PasswordStatus.DECRYPTED;
            } else if (credentialsDecryptFailed && !Boolean.FALSE.equals(savePassword) && dbms != DbmsType.SQLITE) {
                dbPwdStatus = PasswordStatus.DECRYPT_FAILED;
            } else {
                dbPwdStatus = PasswordStatus.MISSING;
            }
        }

        if (dbPwd != null && dbPwd.length > 0 && cfg.getAuthTypeOption() == AuthType.NO_AUTH) {
            cfg.setAuthTypeOption(AuthType.USER_PASSWORD);
        }

        // Parse SSH tunnel handler & secrets
        SshExtractResult sshResult = extractSshTunnel(connObj, configObj, creds, credentialsDecryptFailed);
        if (sshResult.tunnelConfig != null) {
            cfg.setSsh(sshResult.tunnelConfig);
        }

        cfg.setComment(sourceLabel != null && !sourceLabel.isBlank()
            ? "Imported from DBeaver (" + sourceLabel + ")"
            : "Imported from DBeaver");

        try {
            outParsed.add(new ParsedConnection(
                connId,
                cfg,
                dbPwdStatus,
                dbPwd,
                sshResult.sshPasswordStatus,
                sshResult.sshPassword,
                sshResult.sshPassphraseStatus,
                sshResult.sshPassphrase
            ));
        } finally {
            if (dbPwd != null) {
                Arrays.fill(dbPwd, '\0');
            }
            sshResult.wipe();
        }
    }

    private static void populateTargetFields(@NotNull MybatisXDataSourceConfig cfg,
                                             @NotNull DbmsType dbms,
                                             @Nullable JsonObject configObj,
                                             @Nullable String sanitizedUrl,
                                             @Nullable JdbcUrlParser.ParsedJdbcUrl parsedUrl,
                                             @Nullable String host,
                                             @Nullable Integer port,
                                             @Nullable String database,
                                             @Nullable String server) {
        if (dbms == DbmsType.SQLITE) {
            cfg.setUseCustomUrl(false);
            cfg.setHost("");
            cfg.setPort(0);
            String dbFile = firstNonBlank(database, extractSqlitePath(sanitizedUrl), server);
            cfg.setDatabase(dbFile != null ? dbFile : "");
            return;
        }

        if (dbms == DbmsType.ORACLE) {
            cfg.setOracleConnectionMode(detectOracleMode(sanitizedUrl, configObj));
        }

        if (parsedUrl != null && parsedUrl.host() != null && !parsedUrl.host().isBlank() && !dbms.isFileBased()) {
            cfg.setUseCustomUrl(false);
            cfg.setHost(parsedUrl.host());
            int resolvedPort = parsedUrl.port() != null
                ? parsedUrl.port()
                : (port != null ? port : dbms.getDefaultPort());
            cfg.setPort(resolvedPort);
            String resolvedDb = firstNonBlank(
                parsedUrl.database(),
                parsedUrl.schema(),
                database,
                server
            );
            cfg.setDatabase(resolvedDb != null ? resolvedDb : "");
            return;
        }

        // URL present but couldn't be decomposed (e.g., Oracle TNS descriptor, H2 embedded URL, custom JDBC params)
        if (sanitizedUrl != null && !sanitizedUrl.isBlank()
            && sanitizedUrl.regionMatches(true, 0, "jdbc:", 0, 5)
            && (dbms.isFileBased() || host == null || host.isBlank())) {
            cfg.setUseCustomUrl(true);
            cfg.setCustomJdbcUrl(sanitizedUrl);
            if (database != null && !database.isBlank()) {
                cfg.setDatabase(database);
            } else if (parsedUrl != null && parsedUrl.database() != null) {
                cfg.setDatabase(parsedUrl.database());
            }
            return;
        }

        // Fallback to structured host/port/database/server fields
        cfg.setUseCustomUrl(false);
        String resolvedHost = firstNonBlank(host, server);
        cfg.setHost(resolvedHost != null ? resolvedHost : "localhost");
        cfg.setPort(port != null ? port : dbms.getDefaultPort());
        String resolvedDb = firstNonBlank(
            database,
            (host != null && !host.isBlank()) ? server : null
        );
        cfg.setDatabase(resolvedDb != null ? resolvedDb : "");
    }

    private static @NotNull String detectOracleMode(@Nullable String sanitizedUrl,
                                                    @Nullable JsonObject configObj) {
        if (sanitizedUrl != null && !sanitizedUrl.isBlank()) {
            if (ORACLE_URL_SERVICE_PATTERN.matcher(sanitizedUrl.trim()).matches()) {
                return MybatisXDataSourceConfig.ORACLE_MODE_SERVICE;
            }
            if (ORACLE_URL_SID_PATTERN.matcher(sanitizedUrl.trim()).matches()) {
                return MybatisXDataSourceConfig.ORACLE_MODE_SID;
            }
        }
        JsonObject providerProps = configObj != null ? getJsonObject(configObj, "provider-properties") : null;
        String sidOrService = getFirstString(providerProps, "@dbeaver-sid-service@", "sid-service", "connectionType");
        if (sidOrService != null && "SID".equalsIgnoreCase(sidOrService.trim())) {
            return MybatisXDataSourceConfig.ORACLE_MODE_SID;
        }
        return MybatisXDataSourceConfig.ORACLE_MODE_SERVICE;
    }

    private static @Nullable String extractSqlitePath(@Nullable String sanitizedUrl) {
        if (sanitizedUrl == null || sanitizedUrl.isBlank()) {
            return null;
        }
        String trimmed = sanitizedUrl.trim();
        if (!trimmed.regionMatches(true, 0, "jdbc:sqlite:", 0, "jdbc:sqlite:".length())) {
            return null;
        }
        String rest = trimmed.substring("jdbc:sqlite:".length());
        int q = rest.indexOf('?');
        if (q >= 0) {
            rest = rest.substring(0, q);
        }
        return rest.isBlank() ? null : rest;
    }

    private static @NotNull SshExtractResult extractSshTunnel(@NotNull JsonObject connObj,
                                                              @Nullable JsonObject configObj,
                                                              @Nullable ConnectionCredentials creds,
                                                              boolean credentialsDecryptFailed) {
        JsonObject handlers = configObj != null ? getJsonObject(configObj, "handlers") : null;
        if (handlers == null) {
            handlers = getJsonObject(connObj, "handlers");
        }
        JsonObject sshObj = handlers != null ? getJsonObject(handlers, "ssh_tunnel") : null;
        if (sshObj == null) {
            return SshExtractResult.disabled();
        }

        Boolean enabledFlag = getBoolean(sshObj, "enabled");
        if (!Boolean.TRUE.equals(enabledFlag)) {
            return SshExtractResult.disabled();
        }

        JsonObject props = getJsonObject(sshObj, "properties");
        String sshHost = firstNonBlank(getString(props, "host"), getString(sshObj, "host"));
        Integer sshPort = getPort(props, "port");
        if (sshPort == null) {
            sshPort = getPort(sshObj, "port");
        }
        String sshUser = firstNonBlank(
            creds != null ? creds.sshUser : null,
            getFirstString(props, "user", "userName", "username"),
            getFirstString(sshObj, "user", "userName", "username")
        );
        String keyPath = firstNonBlank(
            getFirstString(props, "keyPath", "keypath", "privateKey", "keyFile"),
            getFirstString(sshObj, "keyPath", "keypath", "privateKey", "keyFile")
        );
        String rawAuthType = firstNonBlank(getString(props, "authType"), getString(sshObj, "authType"));

        SshTunnelConfig ssh = new SshTunnelConfig();
        ssh.setEnabled(true);
        if (sshHost != null) {
            ssh.setHost(sshHost);
        }
        ssh.setPort(sshPort != null ? sshPort : 22);
        if (sshUser != null) {
            ssh.setUsername(sshUser);
        }
        if (keyPath != null) {
            ssh.setPrivateKeyPath(keyPath);
        }
        SshAuthType authType = resolveSshAuthType(rawAuthType, keyPath);
        ssh.setAuthTypeOption(authType);

        Boolean sshSavePassword = getBoolean(sshObj, "save-password");
        char[] sshPwd = null;
        char[] sshPassphrase = null;
        PasswordStatus sshPwdStatus = PasswordStatus.MISSING;
        PasswordStatus sshPassphraseStatus = PasswordStatus.MISSING;

        if (credentialsDecryptFailed) {
            if (!Boolean.FALSE.equals(sshSavePassword)) {
                if (authType == SshAuthType.KEY_PAIR) {
                    sshPassphraseStatus = PasswordStatus.DECRYPT_FAILED;
                } else {
                    sshPwdStatus = PasswordStatus.DECRYPT_FAILED;
                }
            }
        } else if (creds != null) {
            if (creds.sshPassphrase != null && creds.sshPassphrase.length > 0) {
                sshPassphrase = Arrays.copyOf(creds.sshPassphrase, creds.sshPassphrase.length);
                sshPassphraseStatus = PasswordStatus.DECRYPTED;
            }
            if (creds.sshPassword != null && creds.sshPassword.length > 0) {
                // DBeaver's SSHTunnelImpl stores key passphrases in #handler-ssh_tunnel.password when PUBLIC_KEY is used
                if (authType == SshAuthType.KEY_PAIR && sshPassphrase == null) {
                    sshPassphrase = Arrays.copyOf(creds.sshPassword, creds.sshPassword.length);
                    sshPassphraseStatus = PasswordStatus.DECRYPTED;
                } else {
                    sshPwd = Arrays.copyOf(creds.sshPassword, creds.sshPassword.length);
                    sshPwdStatus = PasswordStatus.DECRYPTED;
                }
            }
        }

        return new SshExtractResult(ssh, sshPwdStatus, sshPwd, sshPassphraseStatus, sshPassphrase);
    }

    private static @NotNull SshAuthType resolveSshAuthType(@Nullable String rawAuthType,
                                                           @Nullable String keyPath) {
        if (rawAuthType != null && !rawAuthType.isBlank()) {
            String norm = rawAuthType.trim().toUpperCase(Locale.ROOT);
            if (norm.contains("PUBLIC_KEY") || norm.contains("KEY_PAIR") || norm.contains("PRIVATE_KEY") || "KEY".equals(norm)) {
                return SshAuthType.KEY_PAIR;
            }
            if (norm.contains("OPENSSH") || norm.contains("SSH_CONFIG") || norm.contains("AGENT")) {
                return (keyPath != null && !keyPath.isBlank()) ? SshAuthType.KEY_PAIR : SshAuthType.OPENSSH_CONFIG;
            }
            if (norm.contains("PASSWORD")) {
                return SshAuthType.PASSWORD;
            }
        }
        return (keyPath != null && !keyPath.isBlank()) ? SshAuthType.KEY_PAIR : SshAuthType.PASSWORD;
    }

    /**
     * Resolves a supported {@link DbmsType} from DBeaver's {@code provider}, {@code driver},
     * and optional JDBC {@code url}. Returns {@code null} for unsupported database types so
     * callers skip them cleanly.
     */
    static @Nullable DbmsType resolveDbmsType(@Nullable String provider,
                                              @Nullable String driver,
                                              @Nullable String jdbcUrl) {
        DbmsType fromMeta = detectDbmsFromProviderOrDriver(provider, driver);
        DbmsType fromUrl = (jdbcUrl != null && !jdbcUrl.isBlank()) ? DbmsType.detectFromUrl(jdbcUrl) : DbmsType.CUSTOM;

        // Specialized MySQL/PostgreSQL derivatives share generic JDBC URL prefixes (jdbc:mysql://, jdbc:postgresql://),
        // so preserve the more specific driver/provider classification when present.
        if (fromMeta != null && isSpecializedVariant(fromMeta)) {
            return fromMeta;
        }
        if (fromUrl != DbmsType.CUSTOM) {
            return fromUrl;
        }
        return fromMeta;
    }

    private static boolean isSpecializedVariant(@NotNull DbmsType type) {
        return switch (type) {
            case TIDB, DORIS, STARROCKS, OCEANBASE, MARIADB, KINGBASE, DM -> true;
            default -> false;
        };
    }

    private static @Nullable DbmsType detectDbmsFromProviderOrDriver(@Nullable String provider,
                                                                     @Nullable String driver) {
        String p = provider == null ? "" : provider.trim().toLowerCase(Locale.ROOT);
        String d = driver == null ? "" : driver.trim().toLowerCase(Locale.ROOT);

        // 1. Check specific/specialized dialects first (driver often distinguishes them from generic mysql/postgresql)
        if (containsAny(d, p, "tidb")) return DbmsType.TIDB;
        if (containsAny(d, p, "starrocks")) return DbmsType.STARROCKS;
        if (containsAny(d, p, "doris")) return DbmsType.DORIS;
        if (containsAny(d, p, "oceanbase")) return DbmsType.OCEANBASE;
        if (containsAny(d, p, "mariadb")) return DbmsType.MARIADB;
        if (containsAny(d, p, "kingbase")) return DbmsType.KINGBASE;
        if (isDmToken(d) || isDmToken(p)) return DbmsType.DM;
        if (containsAny(d, p, "clickhouse")) return DbmsType.CLICKHOUSE;
        if (containsAny(d, p, "sqlite")) return DbmsType.SQLITE;

        // 2. Standard DBMS providers/drivers
        if (containsAny(d, p, "oracle")) return DbmsType.ORACLE;
        if (containsAny(d, p, "sqlserver", "mssql", "jtds")) return DbmsType.SQLSERVER;
        if (containsAny(d, p, "postgresql", "postgres", "pgsql")) return DbmsType.POSTGRESQL;
        if (containsAny(d, p, "mysql")) return DbmsType.MYSQL;
        if (containsAny(d, p, "db2")) return DbmsType.DB2;
        if (isH2Token(d) || isH2Token(p)) return DbmsType.H2;

        return null;
    }

    private static boolean containsAny(@NotNull String first, @NotNull String second, @NotNull String... tokens) {
        for (String token : tokens) {
            if (first.contains(token) || second.contains(token)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isDmToken(@NotNull String token) {
        if (token.isEmpty()) {
            return false;
        }
        return "dm".equals(token)
            || token.startsWith("dm_")
            || token.startsWith("dm-")
            || token.startsWith("dm7")
            || token.startsWith("dm8")
            || token.contains("dameng")
            || token.contains("dmjdbc")
            || token.contains("dm_jdbc")
            || token.contains("dm-jdbc");
    }

    private static boolean isH2Token(@NotNull String token) {
        if (token.isEmpty()) {
            return false;
        }
        return "h2".equals(token)
            || token.startsWith("h2_")
            || token.startsWith("h2-")
            || token.startsWith("h2.");
    }

    private static @NotNull String buildRawTypeLabel(@Nullable String provider, @Nullable String driver) {
        boolean hasP = provider != null && !provider.isBlank();
        boolean hasD = driver != null && !driver.isBlank();
        if (hasP && hasD) {
            return provider.trim() + "/" + driver.trim();
        }
        if (hasP) {
            return provider.trim();
        }
        if (hasD) {
            return driver.trim();
        }
        return "(unknown)";
    }

    /**
     * Decrypts DBeaver's default AES-128-CBC {@code credentials-config.json} payload.
     * First 16 bytes are the IV; remaining bytes are PKCS5-padded AES-128-CBC ciphertext.
     * Returns {@code null} on any format, key, or padding error without logging or throwing.
     */
    static byte @Nullable [] decryptCredentialsBytes(byte @Nullable [] encryptedBytes) {
        return decryptCredentialsBytes(encryptedBytes, DEFAULT_CREDENTIAL_KEY);
    }

    static byte @Nullable [] decryptCredentialsBytes(byte @Nullable [] encryptedBytes, byte @NotNull [] key) {
        if (encryptedBytes == null
            || encryptedBytes.length < AES_BLOCK_BYTES * 2
            || (encryptedBytes.length - AES_BLOCK_BYTES) % AES_BLOCK_BYTES != 0
            || key.length != AES_BLOCK_BYTES) {
            return null;
        }
        try {
            Cipher cipher = Cipher.getInstance(AES_CBC_TRANSFORMATION);
            SecretKeySpec keySpec = new SecretKeySpec(key, "AES");
            IvParameterSpec ivSpec = new IvParameterSpec(encryptedBytes, 0, AES_BLOCK_BYTES);
            cipher.init(Cipher.DECRYPT_MODE, keySpec, ivSpec);
            return cipher.doFinal(encryptedBytes, AES_BLOCK_BYTES, encryptedBytes.length - AES_BLOCK_BYTES);
        } catch (GeneralSecurityException | RuntimeException ignored) {
            return null;
        }
    }

    /**
     * Encrypts plaintext bytes using DBeaver's default AES-128-CBC key and a random 16-byte IV.
     * Provided for deterministic in-memory unit tests.
     */
    static byte @NotNull [] encryptCredentialsBytes(byte @NotNull [] plaintextBytes) {
        byte[] iv = new byte[AES_BLOCK_BYTES];
        SECURE_RANDOM.nextBytes(iv);
        return encryptCredentialsBytes(plaintextBytes, DEFAULT_CREDENTIAL_KEY, iv);
    }

    static byte @NotNull [] encryptCredentialsBytes(byte @NotNull [] plaintextBytes,
                                                    byte @NotNull [] key,
                                                    byte @NotNull [] iv) {
        try {
            Cipher cipher = Cipher.getInstance(AES_CBC_TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new IvParameterSpec(iv, 0, AES_BLOCK_BYTES));
            byte[] cipherBytes = cipher.doFinal(plaintextBytes);
            byte[] out = new byte[AES_BLOCK_BYTES + cipherBytes.length];
            System.arraycopy(iv, 0, out, 0, AES_BLOCK_BYTES);
            System.arraycopy(cipherBytes, 0, out, AES_BLOCK_BYTES, cipherBytes.length);
            return out;
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("AES/CBC/PKCS5Padding encryption failed", ex);
        }
    }

    private static @Nullable Map<String, ConnectionCredentials> decryptAndParseCredentials(byte @NotNull [] encryptedBytes) {
        byte[] decrypted = decryptCredentialsBytes(encryptedBytes);
        if (decrypted == null || decrypted.length == 0) {
            return null;
        }
        char[] decodedChars = null;
        try {
            CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
            CharBuffer charBuf = decoder.decode(ByteBuffer.wrap(decrypted));
            int len = charBuf.remaining();
            decodedChars = new char[len];
            charBuf.get(decodedChars);
            if (charBuf.hasArray()) {
                Arrays.fill(charBuf.array(), '\0');
            }
            int offset = (len > 0 && decodedChars[0] == '\uFEFF') ? 1 : 0;
            JsonElement parsedElem;
            try (CharArrayReader reader = new CharArrayReader(decodedChars, offset, len - offset)) {
                parsedElem = JsonParser.parseReader(reader);
            }
            if (parsedElem == null || !parsedElem.isJsonObject()) {
                return null;
            }
            return extractCredentialsMap(parsedElem.getAsJsonObject());
        } catch (CharacterCodingException | RuntimeException ignored) {
            return null;
        } finally {
            Arrays.fill(decrypted, (byte) 0);
            if (decodedChars != null) {
                Arrays.fill(decodedChars, '\0');
            }
        }
    }

    private static @NotNull Map<String, ConnectionCredentials> extractCredentialsMap(@NotNull JsonObject root) {
        Map<String, ConnectionCredentials> map = new LinkedHashMap<>();
        for (Map.Entry<String, JsonElement> entry : root.entrySet()) {
            if (entry.getValue() == null || !entry.getValue().isJsonObject()) {
                continue;
            }
            JsonObject connCredObj = entry.getValue().getAsJsonObject();
            JsonObject dbCred = getJsonObject(connCredObj, "#connection");
            JsonObject sshCred = firstJsonObject(connCredObj, "#handler-ssh_tunnel", "ssh_tunnel", "#ssh_tunnel");

            String dbUser = getFirstString(dbCred, "user", "userName", "username");
            char[] dbPwd = getCharArray(dbCred, "password");

            String sshUser = getFirstString(sshCred, "user", "userName", "username");
            char[] sshPwd = getCharArray(sshCred, "password");
            char[] sshPassphrase = getFirstCharArray(sshCred, "keyPassphrase", "passphrase", "key-passphrase", "keyPassword");

            map.put(entry.getKey(), new ConnectionCredentials(dbUser, dbPwd, sshUser, sshPwd, sshPassphrase));
        }
        return map;
    }

    private static @NotNull JsonObject parseDataSourcesRoot(@NotNull String dataSourcesJson) throws DBeaverParseException {
        if (dataSourcesJson.isBlank()) {
            throw new DBeaverParseException("data-sources.json is empty");
        }
        String content = dataSourcesJson.charAt(0) == '\uFEFF' ? dataSourcesJson.substring(1) : dataSourcesJson;
        try {
            JsonElement elem = JsonParser.parseString(content);
            if (elem == null || !elem.isJsonObject()) {
                throw new DBeaverParseException("Invalid data-sources.json: root element must be a JSON object");
            }
            return elem.getAsJsonObject();
        } catch (JsonParseException ex) {
            throw new DBeaverParseException("Invalid JSON syntax in data-sources.json", ex);
        }
    }

    private static @NotNull String validateAndNormalizeZipEntryName(@Nullable String rawName) throws DBeaverParseException {
        if (rawName == null || rawName.isEmpty()) {
            throw new DBeaverParseException("Invalid archive entry: empty path");
        }
        if (rawName.indexOf('\0') >= 0) {
            throw new DBeaverParseException("Invalid archive entry path (NUL byte detected)");
        }
        String normalized = rawName.replace('\\', '/');
        while (normalized.startsWith("./")) {
            normalized = normalized.substring(2);
        }
        if (normalized.startsWith("/")) {
            throw new DBeaverParseException("Invalid archive entry path (absolute path rejected): " + rawName);
        }
        String[] segments = normalized.split("/");
        for (int i = 0; i < segments.length; i++) {
            String seg = segments[i];
            if ("..".equals(seg)) {
                throw new DBeaverParseException("Invalid archive entry path (path traversal rejected): " + rawName);
            }
            if (i == 0 && seg.contains(":")) {
                throw new DBeaverParseException("Invalid archive entry path (drive prefix rejected): " + rawName);
            }
        }
        return normalized;
    }

    /**
     * Strictly matches DBeaver {@code .dbp} config file paths:
     * <ul>
     *   <li>{@code <targetFile>} (root)</li>
     *   <li>{@code .dbeaver/<targetFile>}</li>
     *   <li>{@code <projectPath>/.dbeaver/<targetFile>} (e.g. {@code projects/General/.dbeaver/data-sources.json})</li>
     * </ul>
     * Returns the parent directory key if matched, or {@code null} otherwise.
     */
    private static @Nullable String matchAllowedConfigDir(@NotNull String normalizedPath,
                                                          @NotNull String targetFileName) {
        if (normalizedPath.equalsIgnoreCase(targetFileName)) {
            return "";
        }
        int lastSlash = normalizedPath.lastIndexOf('/');
        if (lastSlash < 0) {
            return null;
        }
        String fileName = normalizedPath.substring(lastSlash + 1);
        if (!fileName.equalsIgnoreCase(targetFileName)) {
            return null;
        }
        String parentDir = normalizedPath.substring(0, lastSlash);
        if (parentDir.equalsIgnoreCase(".dbeaver") || parentDir.toLowerCase(Locale.ROOT).endsWith("/.dbeaver")) {
            return parentDir;
        }
        return null;
    }

    private static byte @NotNull [] readZipEntryBounded(@NotNull ZipInputStream zis,
                                                        int effectiveLimit,
                                                        int maxEntryBytes,
                                                        int maxTotalBytes,
                                                        int alreadyReadTotal) throws IOException, DBeaverParseException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int entryRead = 0;
        int n;
        while ((n = zis.read(buffer)) != -1) {
            entryRead += n;
            if (entryRead > maxEntryBytes) {
                throw new DBeaverParseException("Archive entry exceeds maximum allowed size (" + maxEntryBytes + " bytes)");
            }
            if (alreadyReadTotal + entryRead > maxTotalBytes || entryRead > effectiveLimit) {
                throw new DBeaverParseException("Archive total extracted size exceeds maximum allowed size (" + maxTotalBytes + " bytes)");
            }
            baos.write(buffer, 0, n);
        }
        return baos.toByteArray();
    }

    private static byte @NotNull [] readBoundedStream(@NotNull InputStream in,
                                                      int maxBytes,
                                                      @NotNull String label) throws IOException, DBeaverParseException {
        try (InputStream stream = in) {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int total = 0;
            int n;
            while ((n = stream.read(buffer)) != -1) {
                total += n;
                if (total > maxBytes) {
                    throw new DBeaverParseException(label + " exceeds maximum allowed size (" + maxBytes + " bytes)");
                }
                baos.write(buffer, 0, n);
            }
            return baos.toByteArray();
        }
    }

    private static @NotNull String normalizeGroupPath(@Nullable String folder) {
        if (folder == null || folder.isBlank()) {
            return "";
        }
        String normalized = folder.trim().replace('\\', '/');
        while (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized.trim();
    }

    private static @Nullable JsonObject getJsonObject(@Nullable JsonObject obj, @NotNull String key) {
        if (obj == null || !obj.has(key)) {
            return null;
        }
        JsonElement el = obj.get(key);
        return (el != null && el.isJsonObject()) ? el.getAsJsonObject() : null;
    }

    private static @Nullable JsonObject firstJsonObject(@Nullable JsonObject obj, @NotNull String... keys) {
        if (obj == null) {
            return null;
        }
        for (String key : keys) {
            JsonObject found = getJsonObject(obj, key);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static @Nullable String getString(@Nullable JsonObject obj, @NotNull String key) {
        if (obj == null || !obj.has(key)) {
            return null;
        }
        JsonElement el = obj.get(key);
        if (el == null || !el.isJsonPrimitive()) {
            return null;
        }
        String val = el.getAsString();
        return val == null || val.isEmpty() ? null : val;
    }

    private static @Nullable String getFirstString(@Nullable JsonObject obj, @NotNull String... keys) {
        if (obj == null) {
            return null;
        }
        for (String key : keys) {
            String val = getString(obj, key);
            if (val != null && !val.isBlank()) {
                return val.trim();
            }
        }
        return null;
    }

    private static char @Nullable [] getCharArray(@Nullable JsonObject obj, @NotNull String key) {
        String val = getString(obj, key);
        return (val != null && !val.isEmpty()) ? val.toCharArray() : null;
    }

    private static char @Nullable [] getFirstCharArray(@Nullable JsonObject obj, @NotNull String... keys) {
        if (obj == null) {
            return null;
        }
        for (String key : keys) {
            char[] val = getCharArray(obj, key);
            if (val != null && val.length > 0) {
                return val;
            }
        }
        return null;
    }

    private static @Nullable Boolean getBoolean(@Nullable JsonObject obj, @NotNull String key) {
        if (obj == null || !obj.has(key)) {
            return null;
        }
        JsonElement el = obj.get(key);
        if (el == null || !el.isJsonPrimitive()) {
            return null;
        }
        JsonPrimitive prim = el.getAsJsonPrimitive();
        if (prim.isBoolean()) {
            return prim.getAsBoolean();
        }
        if (prim.isString()) {
            String s = prim.getAsString().trim();
            if ("true".equalsIgnoreCase(s)) return Boolean.TRUE;
            if ("false".equalsIgnoreCase(s)) return Boolean.FALSE;
        }
        return null;
    }

    private static @Nullable Integer getPort(@Nullable JsonObject obj, @NotNull String key) {
        if (obj == null || !obj.has(key)) {
            return null;
        }
        JsonElement el = obj.get(key);
        if (el == null || !el.isJsonPrimitive()) {
            return null;
        }
        try {
            int val = el.getAsJsonPrimitive().isNumber()
                ? el.getAsInt()
                : Integer.parseInt(el.getAsString().trim());
            return (val > 0 && val <= 65535) ? val : null;
        } catch (NumberFormatException | UnsupportedOperationException ignored) {
            return null;
        }
    }

    private static @Nullable String firstNonBlank(@Nullable String... candidates) {
        for (String c : candidates) {
            if (c != null && !c.isBlank()) {
                return c.trim();
            }
        }
        return null;
    }

    private static char @Nullable [] copyNonEmpty(char @Nullable [] chars) {
        return (chars != null && chars.length > 0) ? Arrays.copyOf(chars, chars.length) : null;
    }

    private static final class ConnectionCredentials {
        final @Nullable String dbUser;
        char @Nullable [] dbPassword;
        final @Nullable String sshUser;
        char @Nullable [] sshPassword;
        char @Nullable [] sshPassphrase;

        ConnectionCredentials(@Nullable String dbUser,
                              char @Nullable [] dbPassword,
                              @Nullable String sshUser,
                              char @Nullable [] sshPassword,
                              char @Nullable [] sshPassphrase) {
            this.dbUser = dbUser;
            this.dbPassword = dbPassword;
            this.sshUser = sshUser;
            this.sshPassword = sshPassword;
            this.sshPassphrase = sshPassphrase;
        }

        void wipe() {
            if (dbPassword != null) {
                Arrays.fill(dbPassword, '\0');
                dbPassword = null;
            }
            if (sshPassword != null) {
                Arrays.fill(sshPassword, '\0');
                sshPassword = null;
            }
            if (sshPassphrase != null) {
                Arrays.fill(sshPassphrase, '\0');
                sshPassphrase = null;
            }
        }
    }

    private static final class SshExtractResult {
        final @Nullable SshTunnelConfig tunnelConfig;
        final @NotNull PasswordStatus sshPasswordStatus;
        char @Nullable [] sshPassword;
        final @NotNull PasswordStatus sshPassphraseStatus;
        char @Nullable [] sshPassphrase;

        SshExtractResult(@Nullable SshTunnelConfig tunnelConfig,
                         @NotNull PasswordStatus sshPasswordStatus,
                         char @Nullable [] sshPassword,
                         @NotNull PasswordStatus sshPassphraseStatus,
                         char @Nullable [] sshPassphrase) {
            this.tunnelConfig = tunnelConfig;
            this.sshPasswordStatus = sshPasswordStatus;
            this.sshPassword = sshPassword;
            this.sshPassphraseStatus = sshPassphraseStatus;
            this.sshPassphrase = sshPassphrase;
        }

        static @NotNull SshExtractResult disabled() {
            return new SshExtractResult(null, PasswordStatus.MISSING, null, PasswordStatus.MISSING, null);
        }

        void wipe() {
            if (sshPassword != null) {
                Arrays.fill(sshPassword, '\0');
                sshPassword = null;
            }
            if (sshPassphrase != null) {
                Arrays.fill(sshPassphrase, '\0');
                sshPassphrase = null;
            }
        }
    }
}
