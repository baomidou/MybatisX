package com.baomidou.plugin.idea.mybatisx.datasource.exporter;

import com.baomidou.plugin.idea.mybatisx.datasource.exporter.NavicatNcxExporter.ExportCredentials;
import com.baomidou.plugin.idea.mybatisx.datasource.importer.NavicatNcxParser;
import com.baomidou.plugin.idea.mybatisx.datasource.model.DbmsType;
import com.baomidou.plugin.idea.mybatisx.datasource.model.MybatisXDataSourceConfig;
import com.baomidou.plugin.idea.mybatisx.datasource.model.SshAuthType;
import com.baomidou.plugin.idea.mybatisx.datasource.model.SshTunnelConfig;
import com.baomidou.plugin.idea.mybatisx.datasource.ui.DBeaverImportParser;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Round-trip unit tests for {@link NavicatNcxExporter} and {@link DBeaverDataSourceExporter}.
 */
public class DataSourceExportersTest {

    @Test
    public void testNavicatExportRoundTripsWithPasswordsGroupsOracleAndSsh() throws Exception {
        MybatisXDataSourceConfig mysql = MybatisXDataSourceConfig.createDefault("Order & Pay \"DB\"", DbmsType.MYSQL);
        mysql.setGroupPath("Prod/Core");
        mysql.setHost("db.internal");
        mysql.setPort(3307);
        mysql.setDatabase("orders");
        mysql.setUsername("order_user");
        SshTunnelConfig ssh = mysql.getSsh();
        ssh.setEnabled(true);
        ssh.setHost("bastion.internal");
        ssh.setPort(2222);
        ssh.setUsername("jump");
        ssh.setAuthTypeOption(SshAuthType.PASSWORD);

        MybatisXDataSourceConfig oracleSid = MybatisXDataSourceConfig.createDefault("Legacy Oracle", DbmsType.ORACLE);
        oracleSid.setHost("ora.internal");
        oracleSid.setPort(1521);
        oracleSid.setDatabase("ORCL");
        oracleSid.setOracleConnectionMode(MybatisXDataSourceConfig.ORACLE_MODE_SID);
        oracleSid.setUsername("ora_ro");

        MybatisXDataSourceConfig sqlite = MybatisXDataSourceConfig.createDefault("Local Cache", DbmsType.SQLITE);
        sqlite.setDatabase("/tmp/cache.db");

        MybatisXDataSourceConfig clickhouse = MybatisXDataSourceConfig.createDefault("Analytics CH", DbmsType.CLICKHOUSE);
        clickhouse.setHost("ch.internal");
        clickhouse.setPort(8123);
        clickhouse.setDatabase("events");

        Map<String, ExportCredentials> creds = new LinkedHashMap<>();
        creds.put(mysql.getId(), new ExportCredentials("P@ss&123".toCharArray(), "Ssh!Secret".toCharArray(), null));
        creds.put(oracleSid.getId(), new ExportCredentials("OraPwd#9".toCharArray(), null, null));

        try {
            NavicatNcxExporter.ExportResult res = NavicatNcxExporter.exportToXml(
                List.of(mysql, oracleSid, sqlite, clickhouse),
                creds,
                true
            );
            assertEquals(3, res.exportedCount());
            assertEquals(1, res.skippedConnections().size());
            assertEquals("Analytics CH", res.skippedConnections().get(0).name());
            assertFalse("Plaintext DB password must never appear in XML", res.xmlContent().contains("P@ss&123"));
            assertFalse("Plaintext SSH password must never appear in XML", res.xmlContent().contains("Ssh!Secret"));

            try (NavicatNcxParser.ParseResult parsed = NavicatNcxParser.parseXml(res.xmlContent(), "export.ncx")) {
                assertEquals(3, parsed.connections().size());
                assertEquals(0, parsed.skippedCount());

                NavicatNcxParser.ParsedConnection pMysql = parsed.connections().get(0);
                assertEquals("Order & Pay \"DB\"", pMysql.config().getName());
                assertEquals("Prod/Core", pMysql.config().getGroupPath());
                assertEquals(DbmsType.MYSQL, pMysql.config().getDbmsTypeOption());
                assertEquals("db.internal", pMysql.config().getHost());
                assertEquals(3307, pMysql.config().getPort());
                assertEquals("orders", pMysql.config().getDatabase());
                assertEquals("order_user", pMysql.config().getUsername());
                assertEquals(NavicatNcxParser.PasswordStatus.DECRYPTED, pMysql.dbPasswordStatus());
                assertEquals("P@ss&123", new String(pMysql.takeDbPassword()));
                assertTrue(pMysql.config().getSsh().isEnabled());
                assertEquals("bastion.internal", pMysql.config().getSsh().getHost());
                assertEquals(2222, pMysql.config().getSsh().getPort());
                assertEquals(NavicatNcxParser.PasswordStatus.DECRYPTED, pMysql.sshPasswordStatus());
                assertEquals("Ssh!Secret", new String(pMysql.takeSshPassword()));

                NavicatNcxParser.ParsedConnection pOracle = parsed.connections().get(1);
                assertEquals(DbmsType.ORACLE, pOracle.config().getDbmsTypeOption());
                assertEquals(MybatisXDataSourceConfig.ORACLE_MODE_SID, pOracle.config().getOracleConnectionMode());
                assertEquals("ORCL", pOracle.config().getDatabase());
                assertEquals("OraPwd#9", new String(pOracle.takeDbPassword()));

                NavicatNcxParser.ParsedConnection pSqlite = parsed.connections().get(2);
                assertEquals(DbmsType.SQLITE, pSqlite.config().getDbmsTypeOption());
                assertEquals("/tmp/cache.db", pSqlite.config().getDatabase());
            }
        } finally {
            for (ExportCredentials c : creds.values()) {
                c.wipe();
            }
        }
    }

    @Test
    public void testNavicatExportWithoutPasswordsOmitsEncryptedValues() throws Exception {
        MybatisXDataSourceConfig mysql = MybatisXDataSourceConfig.createDefault("NoPwd", DbmsType.MYSQL);
        mysql.setHost("127.0.0.1");
        mysql.setDatabase("demo");
        mysql.setUsername("root");

        Map<String, ExportCredentials> creds = Map.of(
            mysql.getId(),
            new ExportCredentials("ShouldNotExport".toCharArray(), null, null)
        );
        try {
            NavicatNcxExporter.ExportResult res = NavicatNcxExporter.exportToXml(List.of(mysql), creds, false);
            assertEquals(1, res.exportedCount());
            assertFalse(res.xmlContent().contains(" Password="));
            assertFalse(res.xmlContent().contains("SSH_Password="));
            try (NavicatNcxParser.ParseResult parsed = NavicatNcxParser.parseXml(res.xmlContent(), "nopwd.ncx")) {
                NavicatNcxParser.ParsedConnection c = parsed.connections().get(0);
                assertEquals(NavicatNcxParser.PasswordStatus.MISSING, c.dbPasswordStatus());
                assertFalse(c.hasDbPassword());
            }
        } finally {
            creds.get(mysql.getId()).wipe();
        }
    }

    @Test
    public void testDBeaverExportRoundTripsThroughImporterAndDecryptsCredentials() throws Exception {
        MybatisXDataSourceConfig pg = MybatisXDataSourceConfig.createDefault("PG Prod", DbmsType.POSTGRESQL);
        pg.setGroupPath("Cloud/PG");
        pg.setHost("pg.internal");
        pg.setPort(5432);
        pg.setDatabase("analytics");
        pg.setUsername("pg_admin");
        SshTunnelConfig ssh = pg.getSsh();
        ssh.setEnabled(true);
        ssh.setHost("bastion.pg");
        ssh.setPort(22);
        ssh.setUsername("ops");
        ssh.setAuthTypeOption(SshAuthType.KEY_PAIR);
        ssh.setPrivateKeyPath("/home/ops/.ssh/id_ed25519");

        MybatisXDataSourceConfig ch = MybatisXDataSourceConfig.createDefault("CH Main", DbmsType.CLICKHOUSE);
        ch.setHost("ch.internal");
        ch.setPort(8123);
        ch.setDatabase("logs");
        ch.setUsername("default");

        Map<String, ExportCredentials> creds = new LinkedHashMap<>();
        creds.put(pg.getId(), new ExportCredentials("PgSecret!1".toCharArray(), null, "KeyPass#2".toCharArray()));
        creds.put(ch.getId(), new ExportCredentials("ChPwd$3".toCharArray(), null, null));

        Path tempDir = Files.createTempDirectory("dbeaver-export-test");
        try {
            DBeaverDataSourceExporter.ExportBundle bundle = DBeaverDataSourceExporter.exportToDirectory(
                List.of(pg, ch),
                null,
                creds,
                true,
                tempDir
            );
            assertEquals(2, bundle.exportedCount());
            assertTrue(bundle.hasCredentialsFile());
            assertTrue(Files.isRegularFile(tempDir.resolve(DBeaverDataSourceExporter.DATA_SOURCES_FILE)));
            assertTrue(Files.isRegularFile(tempDir.resolve(DBeaverDataSourceExporter.CREDENTIALS_FILE)));
            assertFalse("Plaintext password must not appear in data-sources.json", bundle.dataSourcesJson().contains("PgSecret!1"));

            JsonObject root = JsonParser.parseString(bundle.dataSourcesJson()).getAsJsonObject();
            assertTrue(root.getAsJsonObject("folders").has("Cloud"));
            assertTrue(root.getAsJsonObject("folders").has("Cloud/PG"));
            assertTrue(root.getAsJsonObject("connections").has(pg.getId()));
            assertTrue(root.getAsJsonObject("connections").has(ch.getId()));

            // Verify raw AES decrypt round-trip matches DBeaver schema
            char[] decryptedChars = DBeaverDataSourceExporter.decryptCredentials(bundle.encryptedCredentials());
            try {
                JsonObject credRoot = JsonParser.parseString(new String(decryptedChars)).getAsJsonObject();
                JsonObject pgCred = credRoot.getAsJsonObject(pg.getId());
                assertEquals("PgSecret!1", pgCred.getAsJsonObject("#connection").get("password").getAsString());
                assertEquals("KeyPass#2", pgCred.getAsJsonObject("#handler-ssh_tunnel").get("password").getAsString());
            } finally {
                Arrays.fill(decryptedChars, '\0');
            }

            // Round-trip directly through DBeaverImportParser
            try (DBeaverImportParser.ParseResult parsed = DBeaverImportParser.parse(tempDir)) {
                assertEquals(2, parsed.connections().size());
                assertFalse(parsed.isCredentialsDecryptFailed());
                DBeaverImportParser.ParsedConnection pPg = parsed.connections().stream()
                    .filter(c -> "PG Prod".equals(c.config().getName()))
                    .findFirst()
                    .orElse(null);
                assertNotNull(pPg);
                assertEquals("Cloud/PG", pPg.config().getGroupPath());
                assertEquals(DbmsType.POSTGRESQL, pPg.config().getDbmsTypeOption());
                assertEquals("pg_admin", pPg.config().getUsername());
                assertEquals("PgSecret!1", new String(pPg.copyDbPassword()));
                assertTrue(pPg.config().getSsh().isEnabled());
                assertEquals(SshAuthType.KEY_PAIR, pPg.config().getSsh().getAuthTypeOption());
                assertEquals("/home/ops/.ssh/id_ed25519", pPg.config().getSsh().getPrivateKeyPath());
            }
        } finally {
            for (ExportCredentials c : creds.values()) {
                c.wipe();
            }
            Files.deleteIfExists(tempDir.resolve(DBeaverDataSourceExporter.DATA_SOURCES_FILE));
            Files.deleteIfExists(tempDir.resolve(DBeaverDataSourceExporter.CREDENTIALS_FILE));
            Files.deleteIfExists(tempDir);
        }
    }

    @Test
    public void testDBeaverExportWithoutPasswordsOmitsCredentialsFile() throws Exception {
        MybatisXDataSourceConfig mysql = MybatisXDataSourceConfig.createDefault("Demo", DbmsType.MYSQL);
        mysql.setHost("localhost");
        mysql.setDatabase("test");

        DBeaverDataSourceExporter.ExportBundle bundle = DBeaverDataSourceExporter.buildExportBundle(
            List.of(mysql),
            null,
            null,
            false
        );
        assertEquals(1, bundle.exportedCount());
        assertFalse(bundle.hasCredentialsFile());
        assertNull(bundle.encryptedCredentials());
    }

    @Test
    public void testExportCredentialsWipeClearsBuffers() {
        ExportCredentials creds = new ExportCredentials(
            "db".toCharArray(),
            "ssh".toCharArray(),
            "pass".toCharArray()
        );
        char[] dbRef = creds.dbPassword();
        char[] sshRef = creds.sshPassword();
        char[] passRef = creds.sshPassphrase();
        creds.wipe();
        assertNull(creds.dbPassword());
        assertNull(creds.sshPassword());
        assertNull(creds.sshPassphrase());
        assertArrayAllZero(dbRef);
        assertArrayAllZero(sshRef);
        assertArrayAllZero(passRef);
    }

    private static void assertArrayAllZero(char[] arr) {
        assertNotNull(arr);
        for (char c : arr) {
            assertEquals('\0', c);
        }
    }
}
