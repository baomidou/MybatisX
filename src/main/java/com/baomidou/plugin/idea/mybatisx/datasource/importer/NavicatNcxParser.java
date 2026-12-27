package com.baomidou.plugin.idea.mybatisx.datasource.importer;

import com.baomidou.plugin.idea.mybatisx.datasource.model.AuthType;
import com.baomidou.plugin.idea.mybatisx.datasource.model.DbmsType;
import com.baomidou.plugin.idea.mybatisx.datasource.model.MybatisXDataSourceConfig;
import com.baomidou.plugin.idea.mybatisx.datasource.model.SshAuthType;
import com.baomidou.plugin.idea.mybatisx.datasource.model.SshTunnelConfig;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.ErrorHandler;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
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
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Pure-Java parser for Navicat {@code .ncx} connection export files (zero extra dependencies;
 * uses only standard JDK XML &amp; {@code javax.crypto} APIs).
 * <p>
 * Security properties:
 * <ul>
 *   <li>Strictly disables DTD/XXE external entity resolution during XML parsing.</li>
 *   <li>Supports Navicat 12+ (AES-128-CBC) and Navicat 11 (Blowfish) password decryption with
 *       graceful degradation on malformed or incompatible ciphertexts.</li>
 *   <li>Holds decrypted passwords exclusively in {@code char[]} buffers (never {@link String})
 *       and provides explicit {@code wipe()} / {@link AutoCloseable} zero-fill cleanup.</li>
 * </ul>
 */
public final class NavicatNcxParser {

    private static final long MAX_NCX_BYTES = 10L * 1024 * 1024;
    private static final String NAVICAT11_KEY_SEED = "3DC5CA39";
    private static final byte[] NAVICAT12_KEY = "libcckeylibcckey".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] NAVICAT12_IV = "libcciv libcciv ".getBytes(StandardCharsets.US_ASCII);
    private static final char[] HEX_UPPER = "0123456789ABCDEF".toCharArray();

    private NavicatNcxParser() {
    }

    public enum PasswordStatus {
        DECRYPTED,
        MISSING,
        DECRYPT_FAILED
    }

    public record SkippedConnection(@NotNull String name, @NotNull String rawConnType) {
    }

    public static final class NcxParseException extends IOException {
        public NcxParseException(@NotNull String message) {
            super(message);
        }

        public NcxParseException(@NotNull String message, @Nullable Throwable cause) {
            super(message, cause);
        }
    }

    public static final class DecryptResult implements AutoCloseable {
        private final PasswordStatus status;
        private char @Nullable [] password;

        private DecryptResult(@NotNull PasswordStatus status, char @Nullable [] password) {
            this.status = status;
            this.password = password;
        }

        public static @NotNull DecryptResult missing() {
            return new DecryptResult(PasswordStatus.MISSING, null);
        }

        public static @NotNull DecryptResult failed() {
            return new DecryptResult(PasswordStatus.DECRYPT_FAILED, null);
        }

        public static @NotNull DecryptResult decrypted(char @NotNull [] password) {
            return new DecryptResult(PasswordStatus.DECRYPTED, password);
        }

        public @NotNull PasswordStatus status() {
            return status;
        }

        public boolean hasPassword() {
            return password != null && password.length > 0;
        }

        public char @Nullable [] copyPassword() {
            return password == null ? null : Arrays.copyOf(password, password.length);
        }

        public char @Nullable [] takePassword() {
            char[] current = this.password;
            this.password = null;
            return current;
        }

        public void wipe() {
            if (password != null) {
                Arrays.fill(password, '\0');
                password = null;
            }
        }

        @Override
        public void close() {
            wipe();
        }
    }

    public static final class ParsedConnection implements AutoCloseable {
        private final MybatisXDataSourceConfig config;
        private final String rawConnType;
        private final PasswordStatus dbPasswordStatus;
        private final PasswordStatus sshPasswordStatus;
        private char @Nullable [] dbPassword;
        private char @Nullable [] sshPassword;

        ParsedConnection(@NotNull MybatisXDataSourceConfig config,
                         @NotNull String rawConnType,
                         @NotNull PasswordStatus dbPasswordStatus,
                         char @Nullable [] dbPassword,
                         @NotNull PasswordStatus sshPasswordStatus,
                         char @Nullable [] sshPassword) {
            this.config = config;
            this.rawConnType = rawConnType;
            this.dbPasswordStatus = dbPasswordStatus;
            this.dbPassword = dbPassword;
            this.sshPasswordStatus = sshPasswordStatus;
            this.sshPassword = sshPassword;
        }

        public @NotNull MybatisXDataSourceConfig config() {
            return config;
        }

        public @NotNull String rawConnType() {
            return rawConnType;
        }

        public @NotNull PasswordStatus dbPasswordStatus() {
            return dbPasswordStatus;
        }

        public @NotNull PasswordStatus sshPasswordStatus() {
            return sshPasswordStatus;
        }

        public boolean hasDbPassword() {
            return dbPassword != null && dbPassword.length > 0;
        }

        public boolean hasSshPassword() {
            return sshPassword != null && sshPassword.length > 0;
        }

        public char @Nullable [] copyDbPassword() {
            return dbPassword == null ? null : Arrays.copyOf(dbPassword, dbPassword.length);
        }

        public char @Nullable [] takeDbPassword() {
            char[] current = this.dbPassword;
            this.dbPassword = null;
            return current;
        }

        public char @Nullable [] copySshPassword() {
            return sshPassword == null ? null : Arrays.copyOf(sshPassword, sshPassword.length);
        }

        public char @Nullable [] takeSshPassword() {
            char[] current = this.sshPassword;
            this.sshPassword = null;
            return current;
        }

        char @Nullable [] dbPasswordRefForTest() {
            return dbPassword;
        }

        char @Nullable [] sshPasswordRefForTest() {
            return sshPassword;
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
        }

        @Override
        public void close() {
            wipe();
        }
    }

    public static final class ParseResult implements AutoCloseable {
        private final List<ParsedConnection> connections;
        private final List<SkippedConnection> skippedConnections;

        ParseResult(@NotNull List<ParsedConnection> connections,
                    @NotNull List<SkippedConnection> skippedConnections) {
            this.connections = Collections.unmodifiableList(new ArrayList<>(connections));
            this.skippedConnections = Collections.unmodifiableList(new ArrayList<>(skippedConnections));
        }

        public @NotNull List<ParsedConnection> connections() {
            return connections;
        }

        public int skippedCount() {
            return skippedConnections.size();
        }

        public @NotNull List<SkippedConnection> skippedConnections() {
            return skippedConnections;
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

    public static @NotNull ParseResult parse(@NotNull Path ncxFile) throws NcxParseException {
        if (!Files.isRegularFile(ncxFile)) {
            throw new NcxParseException("Navicat .ncx file does not exist: " + ncxFile);
        }
        try {
            long size = Files.size(ncxFile);
            if (size > MAX_NCX_BYTES) {
                throw new NcxParseException("Navicat .ncx file exceeds maximum allowed size (10 MB)");
            }
            try (InputStream in = Files.newInputStream(ncxFile)) {
                Path fileName = ncxFile.getFileName();
                return parse(in, fileName != null ? fileName.toString() : null);
            }
        } catch (NcxParseException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new NcxParseException("Failed to read .ncx file: " + ex.getMessage(), ex);
        }
    }

    public static @NotNull ParseResult parseXml(@NotNull String xmlContent,
                                                @Nullable String sourceLabel) throws NcxParseException {
        byte[] bytes = xmlContent.getBytes(StandardCharsets.UTF_8);
        try (InputStream in = new ByteArrayInputStream(bytes)) {
            return parse(in, sourceLabel);
        } catch (NcxParseException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new NcxParseException("Failed to parse .ncx XML: " + ex.getMessage(), ex);
        }
    }

    public static @NotNull ParseResult parse(@NotNull InputStream in,
                                             @Nullable String sourceLabel) throws NcxParseException {
        Document doc = parseSecureXml(in);
        Element root = doc.getDocumentElement();
        if (root == null || !"Connections".equalsIgnoreCase(root.getTagName())) {
            String tag = root == null ? "<null>" : root.getTagName();
            throw new NcxParseException("Invalid Navicat .ncx root element: " + tag);
        }

        List<ParsedConnection> connections = new ArrayList<>();
        List<SkippedConnection> skipped = new ArrayList<>();
        collectConnections(root, "", sourceLabel, connections, skipped);
        return new ParseResult(connections, skipped);
    }

    private static @NotNull Document parseSecureXml(@NotNull InputStream in) throws NcxParseException {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            try {
                factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
                factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            } catch (IllegalArgumentException ignored) {
                // Some JAXP implementations do not support these attributes when disallow-doctype-decl is active.
            }
            DocumentBuilder builder = factory.newDocumentBuilder();
            builder.setErrorHandler(new ErrorHandler() {
                @Override
                public void warning(SAXParseException exception) {
                }

                @Override
                public void error(SAXParseException exception) throws SAXException {
                    throw exception;
                }

                @Override
                public void fatalError(SAXParseException exception) throws SAXException {
                    throw exception;
                }
            });
            return builder.parse(in);
        } catch (ParserConfigurationException | SAXException | IOException ex) {
            throw new NcxParseException("Failed to parse .ncx XML: " + ex.getMessage(), ex);
        }
    }

    private static void collectConnections(@NotNull Element container,
                                           @NotNull String currentGroupPath,
                                           @Nullable String sourceLabel,
                                           @NotNull List<ParsedConnection> outConnections,
                                           @NotNull List<SkippedConnection> outSkipped) {
        NodeList children = container.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node node = children.item(i);
            if (!(node instanceof Element el)) {
                continue;
            }
            String tag = el.getTagName();
            if ("Connection".equalsIgnoreCase(tag)) {
                parseConnectionElement(el, currentGroupPath, sourceLabel, outConnections, outSkipped);
            } else if ("Group".equalsIgnoreCase(tag)) {
                String groupName = firstNonBlank(attr(el, "Name"), attr(el, "GroupName"));
                String nextGroup = joinGroupPath(currentGroupPath, groupName);
                collectConnections(el, nextGroup, sourceLabel, outConnections, outSkipped);
            } else {
                collectConnections(el, currentGroupPath, sourceLabel, outConnections, outSkipped);
            }
        }
    }

    private static void parseConnectionElement(@NotNull Element el,
                                               @NotNull String groupPath,
                                               @Nullable String sourceLabel,
                                               @NotNull List<ParsedConnection> outConnections,
                                               @NotNull List<SkippedConnection> outSkipped) {
        String rawConnType = attr(el, "ConnType");
        String rawName = firstNonBlank(attr(el, "ConnectionName"), attr(el, "Name"));
        DbmsType dbms = mapConnType(rawConnType);
        if (dbms == null) {
            String displayName = !rawName.isBlank() ? rawName : "(unnamed)";
            String displayType = !rawConnType.isBlank() ? rawConnType : "(unknown)";
            outSkipped.add(new SkippedConnection(displayName, displayType));
            return;
        }

        String host = attr(el, "Host");
        int port = parsePort(attr(el, "Port"), dbms.getDefaultPort());
        String database = resolveDatabase(el, dbms);
        String name = resolveConnectionName(rawName, host, database, dbms);

        MybatisXDataSourceConfig cfg = MybatisXDataSourceConfig.createDefault(name, dbms);
        String effectiveGroup = !groupPath.isBlank() ? groupPath : attr(el, "GroupName");
        if (!effectiveGroup.isBlank()) {
            cfg.setGroupPath(effectiveGroup);
        }

        if (dbms == DbmsType.SQLITE) {
            cfg.setUseCustomUrl(false);
            cfg.setHost("");
            cfg.setPort(0);
            cfg.setDatabase(database);
        } else {
            cfg.setUseCustomUrl(false);
            cfg.setHost(!host.isBlank() ? host : "localhost");
            cfg.setPort(port > 0 ? port : dbms.getDefaultPort());
            cfg.setDatabase(database);
            if (dbms == DbmsType.ORACLE) {
                cfg.setOracleConnectionMode(resolveOracleMode(el));
            }
        }

        String username = firstNonBlank(attr(el, "UserName"), attr(el, "Username"));
        cfg.setUsername(username);

        String encryptedDbPwd = attr(el, "Password");
        PasswordStatus dbPwdStatus;
        char[] dbPwd;
        try (DecryptResult res = decryptPassword(encryptedDbPwd)) {
            dbPwdStatus = res.status();
            dbPwd = res.takePassword();
        }

        if (dbms == DbmsType.SQLITE) {
            boolean hasCred = !username.isBlank() || (dbPwd != null && dbPwd.length > 0);
            cfg.setAuthTypeOption(hasCred ? AuthType.USER_PASSWORD : AuthType.NO_AUTH);
        } else {
            cfg.setAuthTypeOption(AuthType.USER_PASSWORD);
        }

        // SSH tunnel fields
        PasswordStatus sshPwdStatus = PasswordStatus.MISSING;
        char[] sshPwd = null;
        if (parseBoolean(attr(el, "SSH"))) {
            SshTunnelConfig ssh = cfg.getSsh();
            ssh.setEnabled(true);
            ssh.setHost(attr(el, "SSH_Host"));
            ssh.setPort(parsePort(attr(el, "SSH_Port"), 22));
            ssh.setUsername(firstNonBlank(attr(el, "SSH_UserName"), attr(el, "SSH_User")));
            String sshAuth = firstNonBlank(attr(el, "SSH_AuthenMethod"), attr(el, "SSH_AuthMethod"));
            ssh.setAuthTypeOption(mapSshAuthType(sshAuth));
            String privateKey = firstNonBlank(attr(el, "SSH_PrivateKey"), attr(el, "SSH_PrivateKeyFile"));
            if (!privateKey.isBlank()) {
                ssh.setPrivateKeyPath(privateKey);
            }
            String encryptedSshPwd = attr(el, "SSH_Password");
            try (DecryptResult sshRes = decryptPassword(encryptedSshPwd)) {
                sshPwdStatus = sshRes.status();
                sshPwd = sshRes.takePassword();
            }
        }

        cfg.setComment(sourceLabel != null && !sourceLabel.isBlank()
            ? "Imported from Navicat (" + sourceLabel + ")"
            : "Imported from Navicat");

        outConnections.add(new ParsedConnection(
            cfg,
            rawConnType,
            dbPwdStatus,
            dbPwd,
            sshPwdStatus,
            sshPwd
        ));
    }

    public static @Nullable DbmsType mapConnType(@Nullable String rawConnType) {
        if (rawConnType == null || rawConnType.isBlank()) {
            return null;
        }
        String norm = rawConnType.trim().toUpperCase(Locale.ROOT);
        return switch (norm) {
            case "MYSQL" -> DbmsType.MYSQL;
            case "MARIADB" -> DbmsType.MARIADB;
            case "PGSQL", "POSTGRESQL", "POSTGRES" -> DbmsType.POSTGRESQL;
            case "ORA", "ORACLE" -> DbmsType.ORACLE;
            case "MSSQL", "SQLSERVER", "SQL_SERVER" -> DbmsType.SQLSERVER;
            case "SQLITE", "SQLITE3" -> DbmsType.SQLITE;
            default -> null;
        };
    }

    private static @NotNull String resolveDatabase(@NotNull Element el, @NotNull DbmsType dbms) {
        if (dbms == DbmsType.SQLITE) {
            return firstNonBlank(attr(el, "DatabaseFileName"), attr(el, "FileName"), attr(el, "Database"));
        }
        if (dbms == DbmsType.ORACLE) {
            return firstNonBlank(attr(el, "Database"), attr(el, "ServiceName"), attr(el, "SID"), attr(el, "InitialDatabase"));
        }
        return firstNonBlank(attr(el, "Database"), attr(el, "InitialDatabase"));
    }

    private static @NotNull String resolveOracleMode(@NotNull Element el) {
        String oraType = firstNonBlank(attr(el, "OraConnType"), attr(el, "OracleConnType"));
        if (!oraType.isBlank()) {
            String norm = oraType.trim().toUpperCase(Locale.ROOT);
            if ("SID".equals(norm)) {
                return MybatisXDataSourceConfig.ORACLE_MODE_SID;
            }
            return MybatisXDataSourceConfig.ORACLE_MODE_SERVICE;
        }
        if (!attr(el, "SID").isBlank() && attr(el, "ServiceName").isBlank() && attr(el, "Database").isBlank()) {
            return MybatisXDataSourceConfig.ORACLE_MODE_SID;
        }
        return MybatisXDataSourceConfig.ORACLE_MODE_SERVICE;
    }

    private static @NotNull SshAuthType mapSshAuthType(@NotNull String raw) {
        String norm = raw.trim().toUpperCase(Locale.ROOT);
        if ("PUBLICKEY".equals(norm) || "KEY_PAIR".equals(norm) || "KEYPAIR".equals(norm) || "PRIVATEKEY".equals(norm)) {
            return SshAuthType.KEY_PAIR;
        }
        return SshAuthType.PASSWORD;
    }

    private static @NotNull String resolveConnectionName(@NotNull String rawName,
                                                         @NotNull String host,
                                                         @NotNull String database,
                                                         @NotNull DbmsType dbms) {
        if (!rawName.isBlank()) {
            return rawName;
        }
        if (!host.isBlank()) {
            return database.isBlank() ? host : host + "/" + database;
        }
        if (!database.isBlank()) {
            return database;
        }
        return dbms.getDisplayName();
    }

    /**
     * Decrypts a Navicat hex-encoded password, auto-detecting Navicat 12+ (AES-128-CBC)
     * and Navicat 11 (Blowfish). Never throws on invalid/corrupted input; degrades to
     * {@link PasswordStatus#DECRYPT_FAILED}.
     */
    public static @NotNull DecryptResult decryptPassword(@Nullable String encryptedHex) {
        if (encryptedHex == null || encryptedHex.isBlank()) {
            return DecryptResult.missing();
        }
        byte[] cipherBytes = decodeHex(encryptedHex.trim());
        if (cipherBytes == null || cipherBytes.length == 0) {
            return DecryptResult.failed();
        }
        try {
            if (cipherBytes.length >= 16 && cipherBytes.length % 16 == 0) {
                char[] v12 = decryptNavicat12Bytes(cipherBytes);
                if (v12 != null) {
                    if (v12.length == 0) {
                        return DecryptResult.missing();
                    }
                    return DecryptResult.decrypted(v12);
                }
            }
            char[] v11 = decryptNavicat11Bytes(cipherBytes);
            if (v11 != null && v11.length > 0) {
                return DecryptResult.decrypted(v11);
            }
            return DecryptResult.failed();
        } finally {
            Arrays.fill(cipherBytes, (byte) 0);
        }
    }

    /**
     * Decrypts a Navicat 12+ (AES-128-CBC / PKCS5Padding) hex ciphertext into a {@code char[]},
     * or returns {@code null} if invalid.
     */
    public static char @Nullable [] decryptNavicat12(@Nullable String encryptedHex) {
        if (encryptedHex == null || encryptedHex.isBlank()) {
            return null;
        }
        byte[] cipherBytes = decodeHex(encryptedHex.trim());
        if (cipherBytes == null) {
            return null;
        }
        try {
            return decryptNavicat12Bytes(cipherBytes);
        } finally {
            Arrays.fill(cipherBytes, (byte) 0);
        }
    }

    /**
     * Decrypts a Navicat 11 (Blowfish ECB/CFB hybrid) hex ciphertext into a {@code char[]},
     * or returns {@code null} if invalid.
     */
    public static char @Nullable [] decryptNavicat11(@Nullable String encryptedHex) {
        if (encryptedHex == null || encryptedHex.isBlank()) {
            return null;
        }
        byte[] cipherBytes = decodeHex(encryptedHex.trim());
        if (cipherBytes == null) {
            return null;
        }
        try {
            return decryptNavicat11Bytes(cipherBytes);
        } finally {
            Arrays.fill(cipherBytes, (byte) 0);
        }
    }

    private static char @Nullable [] decryptNavicat12Bytes(byte @NotNull [] cipherBytes) {
        if (cipherBytes.length < 16 || cipherBytes.length % 16 != 0) {
            return null;
        }
        byte[] plainBytes = null;
        try {
            Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
            cipher.init(
                Cipher.DECRYPT_MODE,
                new SecretKeySpec(NAVICAT12_KEY, "AES"),
                new IvParameterSpec(NAVICAT12_IV)
            );
            plainBytes = cipher.doFinal(cipherBytes);
            return decodeStrictUtf8Chars(plainBytes);
        } catch (GeneralSecurityException ex) {
            return null;
        } finally {
            if (plainBytes != null) {
                Arrays.fill(plainBytes, (byte) 0);
            }
        }
    }

    private static char @Nullable [] decryptNavicat11Bytes(byte @NotNull [] cipherBytes) {
        if (cipherBytes.length == 0) {
            return null;
        }
        byte[] keyBytes = null;
        byte[] iv = null;
        byte[] cv = null;
        byte[] plainBytes = new byte[cipherBytes.length];
        try {
            keyBytes = MessageDigest.getInstance("SHA-1")
                .digest(NAVICAT11_KEY_SEED.getBytes(StandardCharsets.US_ASCII));
            SecretKeySpec keySpec = new SecretKeySpec(keyBytes, "Blowfish");

            Cipher encCipher = Cipher.getInstance("Blowfish/ECB/NoPadding");
            encCipher.init(Cipher.ENCRYPT_MODE, keySpec);
            byte[] allOnes = new byte[]{-1, -1, -1, -1, -1, -1, -1, -1};
            iv = encCipher.doFinal(allOnes);
            cv = Arrays.copyOf(iv, iv.length);

            Cipher decCipher = Cipher.getInstance("Blowfish/ECB/NoPadding");
            decCipher.init(Cipher.DECRYPT_MODE, keySpec);

            int round = cipherBytes.length / 8;
            int leftLength = cipherBytes.length % 8;
            byte[] block = new byte[8];
            try {
                for (int i = 0; i < round; i++) {
                    System.arraycopy(cipherBytes, i * 8, block, 0, 8);
                    byte[] decrypted = decCipher.doFinal(block);
                    try {
                        xorInPlace(decrypted, cv, 8);
                        System.arraycopy(decrypted, 0, plainBytes, i * 8, 8);
                        xorInPlace(cv, block, 8);
                    } finally {
                        Arrays.fill(decrypted, (byte) 0);
                    }
                }
                if (leftLength > 0) {
                    byte[] encCv = encCipher.doFinal(cv);
                    try {
                        for (int j = 0; j < leftLength; j++) {
                            plainBytes[round * 8 + j] = (byte) (cipherBytes[round * 8 + j] ^ encCv[j]);
                        }
                    } finally {
                        Arrays.fill(encCv, (byte) 0);
                    }
                }
            } finally {
                Arrays.fill(block, (byte) 0);
            }
            return decodeStrictUtf8Chars(plainBytes);
        } catch (GeneralSecurityException ex) {
            return null;
        } finally {
            Arrays.fill(plainBytes, (byte) 0);
            if (cv != null) Arrays.fill(cv, (byte) 0);
            if (iv != null) Arrays.fill(iv, (byte) 0);
            if (keyBytes != null) Arrays.fill(keyBytes, (byte) 0);
        }
    }

    /**
     * Encrypts plaintext using Navicat 12+ (AES-128-CBC / PKCS5Padding). Used for export and round-trip tests.
     */
    public static @NotNull String encryptNavicat12(char @NotNull [] plaintext) {
        byte[] plainBytes = encodeUtf8Bytes(plaintext);
        byte[] cipherBytes = null;
        try {
            Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
            cipher.init(
                Cipher.ENCRYPT_MODE,
                new SecretKeySpec(NAVICAT12_KEY, "AES"),
                new IvParameterSpec(NAVICAT12_IV)
            );
            cipherBytes = cipher.doFinal(plainBytes);
            return encodeHexUpper(cipherBytes);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Navicat 12+ AES encryption failed", ex);
        } finally {
            Arrays.fill(plainBytes, (byte) 0);
            if (cipherBytes != null) {
                Arrays.fill(cipherBytes, (byte) 0);
            }
        }
    }

    /**
     * Encrypts plaintext using Navicat 11 (Blowfish). Used for round-trip tests.
     */
    static @NotNull String encryptNavicat11(char @NotNull [] plaintext) {
        byte[] plainBytes = encodeUtf8Bytes(plaintext);
        byte[] keyBytes = null;
        byte[] iv = null;
        byte[] cv = null;
        byte[] out = new byte[plainBytes.length];
        try {
            keyBytes = MessageDigest.getInstance("SHA-1")
                .digest(NAVICAT11_KEY_SEED.getBytes(StandardCharsets.US_ASCII));
            SecretKeySpec keySpec = new SecretKeySpec(keyBytes, "Blowfish");

            Cipher encCipher = Cipher.getInstance("Blowfish/ECB/NoPadding");
            encCipher.init(Cipher.ENCRYPT_MODE, keySpec);
            byte[] allOnes = new byte[]{-1, -1, -1, -1, -1, -1, -1, -1};
            iv = encCipher.doFinal(allOnes);
            cv = Arrays.copyOf(iv, iv.length);

            int round = plainBytes.length / 8;
            int leftLength = plainBytes.length % 8;
            byte[] block = new byte[8];
            try {
                for (int i = 0; i < round; i++) {
                    System.arraycopy(plainBytes, i * 8, block, 0, 8);
                    xorInPlace(block, cv, 8);
                    byte[] encrypted = encCipher.doFinal(block);
                    try {
                        System.arraycopy(encrypted, 0, out, i * 8, 8);
                        xorInPlace(cv, encrypted, 8);
                    } finally {
                        Arrays.fill(encrypted, (byte) 0);
                    }
                }
                if (leftLength > 0) {
                    byte[] encCv = encCipher.doFinal(cv);
                    try {
                        for (int j = 0; j < leftLength; j++) {
                            out[round * 8 + j] = (byte) (plainBytes[round * 8 + j] ^ encCv[j]);
                        }
                    } finally {
                        Arrays.fill(encCv, (byte) 0);
                    }
                }
            } finally {
                Arrays.fill(block, (byte) 0);
            }
            return encodeHexUpper(out);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Navicat 11 Blowfish encryption failed", ex);
        } finally {
            Arrays.fill(plainBytes, (byte) 0);
            Arrays.fill(out, (byte) 0);
            if (cv != null) Arrays.fill(cv, (byte) 0);
            if (iv != null) Arrays.fill(iv, (byte) 0);
            if (keyBytes != null) Arrays.fill(keyBytes, (byte) 0);
        }
    }

    private static char @Nullable [] decodeStrictUtf8Chars(byte @NotNull [] bytes) {
        CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT);
        CharBuffer cb = null;
        try {
            cb = decoder.decode(ByteBuffer.wrap(bytes));
            char[] chars = new char[cb.remaining()];
            cb.get(chars);
            if (!isPlausiblePassword(chars)) {
                Arrays.fill(chars, '\0');
                return null;
            }
            return chars;
        } catch (CharacterCodingException ex) {
            return null;
        } finally {
            if (cb != null && cb.hasArray()) {
                Arrays.fill(cb.array(), '\0');
            }
        }
    }

    private static boolean isPlausiblePassword(char @NotNull [] chars) {
        for (int i = 0; i < chars.length; i++) {
            char ch = chars[i];
            if (ch == '\0' || ch == '\uFFFD') {
                return false;
            }
            if (Character.isISOControl(ch) && ch != '\t' && ch != '\n' && ch != '\r') {
                return false;
            }
            if (Character.isHighSurrogate(ch)) {
                if (i + 1 >= chars.length || !Character.isLowSurrogate(chars[i + 1])) {
                    return false;
                }
                int cp = Character.toCodePoint(ch, chars[++i]);
                int type = Character.getType(cp);
                if (type == Character.UNASSIGNED || type == Character.PRIVATE_USE) {
                    return false;
                }
                continue;
            }
            if (Character.isLowSurrogate(ch)) {
                return false;
            }
            int type = Character.getType(ch);
            if (type == Character.UNASSIGNED || type == Character.PRIVATE_USE) {
                return false;
            }
        }
        return true;
    }

    private static byte @NotNull [] encodeUtf8Bytes(char @NotNull [] chars) {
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
            throw new IllegalArgumentException("Invalid UTF-8 characters in plaintext", ex);
        } finally {
            if (bb != null && bb.hasArray()) {
                Arrays.fill(bb.array(), (byte) 0);
            }
        }
    }

    private static byte @Nullable [] decodeHex(@NotNull String hex) {
        int len = hex.length();
        if (len == 0 || (len & 1) != 0) {
            return null;
        }
        byte[] out = new byte[len / 2];
        for (int i = 0; i < len; i += 2) {
            int hi = Character.digit(hex.charAt(i), 16);
            int lo = Character.digit(hex.charAt(i + 1), 16);
            if (hi < 0 || lo < 0) {
                Arrays.fill(out, (byte) 0);
                return null;
            }
            out[i / 2] = (byte) ((hi << 4) | lo);
        }
        return out;
    }

    private static @NotNull String encodeHexUpper(byte @NotNull [] bytes) {
        char[] chars = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            int v = bytes[i] & 0xFF;
            chars[i * 2] = HEX_UPPER[v >>> 4];
            chars[i * 2 + 1] = HEX_UPPER[v & 0x0F];
        }
        return new String(chars);
    }

    private static void xorInPlace(byte @NotNull [] target, byte @NotNull [] mask, int length) {
        for (int i = 0; i < length; i++) {
            target[i] ^= mask[i];
        }
    }

    private static @NotNull String attr(@NotNull Element el, @NotNull String name) {
        if (!el.hasAttribute(name)) {
            return "";
        }
        String val = el.getAttribute(name);
        return val == null ? "" : val.trim();
    }

    private static @NotNull String firstNonBlank(@NotNull String... candidates) {
        for (String c : candidates) {
            if (c != null && !c.isBlank()) {
                return c.trim();
            }
        }
        return "";
    }

    private static @NotNull String joinGroupPath(@NotNull String parent, @NotNull String child) {
        if (child.isBlank()) {
            return parent;
        }
        return parent.isBlank() ? child : parent + "/" + child;
    }

    private static int parsePort(@NotNull String raw, int defaultPort) {
        if (raw.isBlank()) {
            return defaultPort;
        }
        try {
            int p = Integer.parseInt(raw.trim());
            return (p > 0 && p <= 65535) ? p : defaultPort;
        } catch (NumberFormatException ignored) {
            return defaultPort;
        }
    }

    private static boolean parseBoolean(@NotNull String raw) {
        if (raw.isBlank()) {
            return false;
        }
        String norm = raw.trim().toLowerCase(Locale.ROOT);
        return "true".equals(norm) || "1".equals(norm) || "yes".equals(norm);
    }
}
