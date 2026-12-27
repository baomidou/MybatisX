package com.baomidou.plugin.idea.mybatisx.datasource.exporter;

import com.baomidou.plugin.idea.mybatisx.datasource.importer.NavicatNcxParser;
import com.baomidou.plugin.idea.mybatisx.datasource.model.DbmsType;
import com.baomidou.plugin.idea.mybatisx.datasource.model.MybatisXDataSourceConfig;
import com.baomidou.plugin.idea.mybatisx.datasource.model.SshAuthType;
import com.baomidou.plugin.idea.mybatisx.datasource.model.SshTunnelConfig;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.IOException;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure-Java exporter generating Navicat 12+ compatible {@code .ncx} XML files.
 * <p>
 * Reuses {@link NavicatNcxParser#encryptNavicat12(char[])} when the caller explicitly
 * opts in to including passwords. Note that Navicat's built-in encryption uses a fixed
 * public key (reversible obfuscation, not strong encryption).
 */
public final class NavicatNcxExporter {

    private static final String NCX_VERSION = "1.2";

    private NavicatNcxExporter() {
    }

    public record SkippedExport(@NotNull String name, @NotNull DbmsType dbmsType) {
    }

    public static final class ExportCredentials implements AutoCloseable {
        private char @Nullable [] dbPassword;
        private char @Nullable [] sshPassword;
        private char @Nullable [] sshPassphrase;

        public ExportCredentials(char @Nullable [] dbPassword,
                                 char @Nullable [] sshPassword,
                                 char @Nullable [] sshPassphrase) {
            this.dbPassword = copyNonEmpty(dbPassword);
            this.sshPassword = copyNonEmpty(sshPassword);
            this.sshPassphrase = copyNonEmpty(sshPassphrase);
        }

        public char @Nullable [] dbPassword() {
            return dbPassword;
        }

        public char @Nullable [] sshPassword() {
            return sshPassword;
        }

        public char @Nullable [] sshPassphrase() {
            return sshPassphrase;
        }

        public boolean hasAny() {
            return (dbPassword != null && dbPassword.length > 0)
                || (sshPassword != null && sshPassword.length > 0)
                || (sshPassphrase != null && sshPassphrase.length > 0);
        }

        public void wipe() {
            dbPassword = wipeChars(dbPassword);
            sshPassword = wipeChars(sshPassword);
            sshPassphrase = wipeChars(sshPassphrase);
        }

        @Override
        public void close() {
            wipe();
        }
    }

    public record ExportResult(
        int exportedCount,
        @NotNull List<SkippedExport> skippedConnections,
        @NotNull String xmlContent
    ) {
    }

    public static boolean isSupported(@NotNull DbmsType dbms) {
        return mapToNavicatConnType(dbms) != null;
    }

    public static @Nullable String mapToNavicatConnType(@NotNull DbmsType dbms) {
        return switch (dbms) {
            case MYSQL -> "MYSQL";
            case MARIADB -> "MARIADB";
            case POSTGRESQL -> "PGSQL";
            case ORACLE -> "ORACLE";
            case SQLSERVER -> "MSSQL";
            case SQLITE -> "SQLITE";
            default -> null;
        };
    }

    public static @NotNull ExportResult exportToFile(
        @NotNull List<MybatisXDataSourceConfig> configs,
        @Nullable Map<String, ExportCredentials> credentialsByDsId,
        boolean includePasswords,
        @NotNull Path targetFile
    ) throws IOException {
        ExportResult result = exportToXml(configs, credentialsByDsId, includePasswords);
        Path parent = targetFile.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Files.writeString(targetFile, result.xmlContent(), StandardCharsets.UTF_8);
        return result;
    }

    public static @NotNull ExportResult exportToXml(
        @NotNull List<MybatisXDataSourceConfig> configs,
        @Nullable Map<String, ExportCredentials> credentialsByDsId,
        boolean includePasswords
    ) throws IOException {
        Document doc = createDocument();
        Element root = doc.createElement("Connections");
        root.setAttribute("Ver", NCX_VERSION);
        doc.appendChild(root);

        Map<String, Element> groupElements = new LinkedHashMap<>();
        List<SkippedExport> skipped = new ArrayList<>();
        int exportedCount = 0;

        for (MybatisXDataSourceConfig cfg : configs) {
            if (cfg == null) {
                continue;
            }
            DbmsType dbms = cfg.getDbmsTypeOption();
            String connType = mapToNavicatConnType(dbms);
            if (connType == null) {
                skipped.add(new SkippedExport(cfg.getName(), dbms));
                continue;
            }

            Element parent = ensureGroupElement(doc, root, groupElements, cfg.getGroupPath());
            Element conn = doc.createElement("Connection");
            ExportCredentials creds = (includePasswords && credentialsByDsId != null)
                ? credentialsByDsId.get(cfg.getId())
                : null;

            conn.setAttribute("ConnectionName", cfg.getName());
            conn.setAttribute("ConnType", connType);

            if (dbms == DbmsType.SQLITE) {
                conn.setAttribute("DatabaseFileName", cfg.getDatabase());
            } else {
                conn.setAttribute("Host", cfg.getHost());
                int port = cfg.getPort() > 0 ? cfg.getPort() : dbms.getDefaultPort();
                conn.setAttribute("Port", String.valueOf(port));
                if (dbms == DbmsType.ORACLE) {
                    boolean isSid = MybatisXDataSourceConfig.ORACLE_MODE_SID.equalsIgnoreCase(cfg.getOracleConnectionMode());
                    conn.setAttribute("OraConnType", isSid ? "SID" : "SERVICE_NAME");
                    conn.setAttribute("Database", cfg.getDatabase());
                    if (isSid) {
                        conn.setAttribute("SID", cfg.getDatabase());
                    } else {
                        conn.setAttribute("ServiceName", cfg.getDatabase());
                    }
                } else {
                    conn.setAttribute("Database", cfg.getDatabase());
                }
            }

            if (!cfg.getUsername().isBlank()) {
                conn.setAttribute("UserName", cfg.getUsername());
            }

            if (includePasswords && creds != null && creds.dbPassword() != null && creds.dbPassword().length > 0) {
                conn.setAttribute("Password", NavicatNcxParser.encryptNavicat12(creds.dbPassword()));
                conn.setAttribute("SavePassword", "true");
            } else {
                conn.setAttribute("SavePassword", "false");
            }

            SshTunnelConfig ssh = cfg.getSsh();
            if (ssh.isEnabled() && !ssh.getHost().isBlank()) {
                conn.setAttribute("SSH", "true");
                conn.setAttribute("SSH_Host", ssh.getHost());
                conn.setAttribute("SSH_Port", String.valueOf(ssh.getPort() > 0 ? ssh.getPort() : 22));
                if (!ssh.getUsername().isBlank()) {
                    conn.setAttribute("SSH_UserName", ssh.getUsername());
                }
                boolean isKeyPair = ssh.getAuthTypeOption() == SshAuthType.KEY_PAIR;
                conn.setAttribute("SSH_AuthenMethod", isKeyPair ? "PublicKey" : "Password");
                if (isKeyPair && !ssh.getPrivateKeyPath().isBlank()) {
                    conn.setAttribute("SSH_PrivateKey", ssh.getPrivateKeyPath());
                }
                char[] sshSecret = (creds == null) ? null
                    : (isKeyPair ? creds.sshPassphrase() : creds.sshPassword());
                if (includePasswords && sshSecret != null && sshSecret.length > 0) {
                    conn.setAttribute("SSH_Password", NavicatNcxParser.encryptNavicat12(sshSecret));
                    conn.setAttribute("SSH_SavePassword", "true");
                } else {
                    conn.setAttribute("SSH_SavePassword", "false");
                }
            } else {
                conn.setAttribute("SSH", "false");
            }

            parent.appendChild(conn);
            exportedCount++;
        }

        return new ExportResult(exportedCount, Collections.unmodifiableList(skipped), serializeXml(doc));
    }

    private static @NotNull Element ensureGroupElement(@NotNull Document doc,
                                                       @NotNull Element root,
                                                       @NotNull Map<String, Element> cache,
                                                       @Nullable String rawGroupPath) {
        if (rawGroupPath == null || rawGroupPath.isBlank()) {
            return root;
        }
        String normalized = rawGroupPath.replace('\\', '/').trim();
        String[] parts = normalized.split("/");
        Element current = root;
        StringBuilder pathKey = new StringBuilder();
        for (String rawPart : parts) {
            String part = rawPart.trim();
            if (part.isEmpty()) {
                continue;
            }
            if (pathKey.length() > 0) {
                pathKey.append('/');
            }
            pathKey.append(part);
            String key = pathKey.toString();
            Element existing = cache.get(key);
            if (existing == null) {
                existing = doc.createElement("Group");
                existing.setAttribute("Name", part);
                current.appendChild(existing);
                cache.put(key, existing);
            }
            current = existing;
        }
        return current;
    }

    private static @NotNull Document createDocument() throws IOException {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            DocumentBuilder builder = factory.newDocumentBuilder();
            return builder.newDocument();
        } catch (ParserConfigurationException ex) {
            throw new IOException("Failed to initialize XML document builder: " + ex.getMessage(), ex);
        }
    }

    private static @NotNull String serializeXml(@NotNull Document doc) throws IOException {
        try {
            TransformerFactory tf = TransformerFactory.newInstance();
            tf.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            Transformer transformer = tf.newTransformer();
            transformer.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
            transformer.setOutputProperty(OutputKeys.INDENT, "yes");
            transformer.setOutputProperty("{http://xml.apache.org/xslt}indent-amount", "2");
            transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "no");
            StringWriter sw = new StringWriter();
            transformer.transform(new DOMSource(doc), new StreamResult(sw));
            return sw.toString();
        } catch (TransformerException ex) {
            throw new IOException("Failed to serialize Navicat .ncx XML: " + ex.getMessage(), ex);
        }
    }

    private static char @Nullable [] copyNonEmpty(char @Nullable [] input) {
        return (input != null && input.length > 0) ? Arrays.copyOf(input, input.length) : null;
    }

    private static char @Nullable [] wipeChars(char @Nullable [] input) {
        if (input != null) {
            Arrays.fill(input, '\0');
        }
        return null;
    }
}
