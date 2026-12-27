package com.baomidou.plugin.idea.mybatisx.datasource.importer;

import com.baomidou.plugin.idea.mybatisx.datasource.importer.NavicatNcxParser.DecryptResult;
import com.baomidou.plugin.idea.mybatisx.datasource.importer.NavicatNcxParser.NcxParseException;
import com.baomidou.plugin.idea.mybatisx.datasource.importer.NavicatNcxParser.ParseResult;
import com.baomidou.plugin.idea.mybatisx.datasource.importer.NavicatNcxParser.ParsedConnection;
import com.baomidou.plugin.idea.mybatisx.datasource.importer.NavicatNcxParser.PasswordStatus;
import com.baomidou.plugin.idea.mybatisx.datasource.model.AuthType;
import com.baomidou.plugin.idea.mybatisx.datasource.model.DbmsType;
import com.baomidou.plugin.idea.mybatisx.datasource.model.JdbcUrlComposer;
import com.baomidou.plugin.idea.mybatisx.datasource.model.MybatisXDataSourceConfig;
import com.baomidou.plugin.idea.mybatisx.datasource.model.SshAuthType;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Unit tests for {@link NavicatNcxParser}: Navicat 11 (Blowfish) &amp; 12+ (AES-128-CBC)
 * decryption round-trips, failure degradation, DBMS mappings, SSH tunnel extraction,
 * unsupported ConnType skipping, XXE protection, and {@code char[]} memory wiping.
 */
public class NavicatNcxParserTest {

    @Test
    public void testNavicat12AesRoundTrip() {
        // Known Navicat 12+ AES-128-CBC vector: "123456" -> "833E4ABBC56C89041A9070F043641E3B"
        assertEquals("833E4ABBC56C89041A9070F043641E3B", NavicatNcxParser.encryptNavicat12("123456".toCharArray()));
        char[] knownV12 = NavicatNcxParser.decryptNavicat12("833E4ABBC56C89041A9070F043641E3B");
        assertNotNull(knownV12);
        assertArrayEquals("123456".toCharArray(), knownV12);
        Arrays.fill(knownV12, '\0');

        String[] samples = {
            "123456",
            "0123456789ABCDEF",
            "Complex#Pass$2026!LongerThan16Bytes",
            "中文密码@MyBatisX!"
        };
        for (String sample : samples) {
            char[] input = sample.toCharArray();
            String hex = NavicatNcxParser.encryptNavicat12(input);
            assertTrue("AES ciphertext should be multiple of 32 hex chars", hex.length() >= 32 && hex.length() % 32 == 0);

            char[] direct = NavicatNcxParser.decryptNavicat12(hex);
            assertNotNull("Direct Navicat 12+ decrypt failed for " + sample, direct);
            assertArrayEquals(input, direct);
            Arrays.fill(direct, '\0');

            try (DecryptResult auto = NavicatNcxParser.decryptPassword(hex)) {
                assertEquals(PasswordStatus.DECRYPTED, auto.status());
                assertTrue(auto.hasPassword());
                char[] autoChars = auto.copyPassword();
                assertNotNull(autoChars);
                assertArrayEquals(input, autoChars);
                Arrays.fill(autoChars, '\0');
            }
            Arrays.fill(input, '\0');
        }
    }

    @Test
    public void testNavicat11BlowfishRoundTripAndKnownVector() {
        // Known Navicat 11 Blowfish vector: "123456" -> "15057D7BA390"
        char[] knownPlain = NavicatNcxParser.decryptNavicat11("15057D7BA390");
        assertNotNull(knownPlain);
        assertArrayEquals("123456".toCharArray(), knownPlain);
        Arrays.fill(knownPlain, '\0');

        assertEquals("15057D7BA390", NavicatNcxParser.encryptNavicat11("123456".toCharArray()));

        String[] samples = {
            "123456",
            "12345678",
            "MyNav11Pass!9",
            "Exactly16Bytes!!",
            "测试11密码!"
        };
        for (String sample : samples) {
            char[] input = sample.toCharArray();
            String hex = NavicatNcxParser.encryptNavicat11(input);

            char[] direct = NavicatNcxParser.decryptNavicat11(hex);
            assertNotNull("Direct Navicat 11 decrypt failed for " + sample, direct);
            assertArrayEquals(input, direct);
            Arrays.fill(direct, '\0');

            try (DecryptResult auto = NavicatNcxParser.decryptPassword(hex)) {
                assertEquals("Auto-detect failed for Navicat 11 sample: " + sample, PasswordStatus.DECRYPTED, auto.status());
                char[] autoChars = auto.copyPassword();
                assertNotNull(autoChars);
                assertArrayEquals(input, autoChars);
                Arrays.fill(autoChars, '\0');
            }
            Arrays.fill(input, '\0');
        }
    }

    @Test
    public void testPasswordDecryptDegradationAndMissing() {
        try (DecryptResult missingNull = NavicatNcxParser.decryptPassword(null);
             DecryptResult missingBlank = NavicatNcxParser.decryptPassword("   ")) {
            assertEquals(PasswordStatus.MISSING, missingNull.status());
            assertFalse(missingNull.hasPassword());
            assertNull(missingNull.copyPassword());

            assertEquals(PasswordStatus.MISSING, missingBlank.status());
            assertFalse(missingBlank.hasPassword());
        }

        // Corrupted / invalid ciphertexts must gracefully degrade to DECRYPT_FAILED
        String validAes = NavicatNcxParser.encryptNavicat12("ValidSecret123456!".toCharArray());
        // Flip the first byte (corrupts plaintext UTF-8) and last byte (corrupts PKCS#7 padding)
        char flippedFirst = validAes.charAt(0) == '0' ? 'F' : '0';
        String corruptedAesFirst = flippedFirst + validAes.substring(1);
        char flippedLast = validAes.charAt(validAes.length() - 1) == '0' ? 'F' : '0';
        String corruptedAesLast = validAes.substring(0, validAes.length() - 1) + flippedLast;

        String[] invalidHexes = {
            "NOT_VALID_HEX!",
            "ABC",
            "00112233445566778899AABBCCDDEEFF",
            corruptedAesFirst,
            corruptedAesLast
        };
        for (String bad : invalidHexes) {
            try (DecryptResult res = NavicatNcxParser.decryptPassword(bad)) {
                assertEquals("Expected DECRYPT_FAILED for: " + bad, PasswordStatus.DECRYPT_FAILED, res.status());
                assertFalse(res.hasPassword());
                assertNull(res.copyPassword());
            }
        }
    }

    @Test
    public void testParseAllSupportedDbmsMappingsAndGroupPaths() throws Exception {
        String mysqlPwdHex = NavicatNcxParser.encryptNavicat12("Mysql#12".toCharArray());
        String mariaPwdHex = NavicatNcxParser.encryptNavicat11("Maria11!".toCharArray());
        String oraPwdHex = NavicatNcxParser.encryptNavicat12("OraclePwd".toCharArray());
        String mssqlPwdHex = NavicatNcxParser.encryptNavicat12("SqlSrvPwd".toCharArray());

        String xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <Connections Ver="1.1">
              <Group Name="Prod">
                <Group Name="Core">
                  <Connection ConnectionName="prod-mysql" ConnType="MYSQL" Host="10.0.0.1" Port="3307"
                              Database="orders_db" UserName="root" Password="%s" />
                </Group>
              </Group>
              <Connection ConnectionName="stage-maria" ConnType="MARIADB" Host="10.0.0.2" Port="3306"
                          Database="billing" UserName="maria_user" Password="%s" />
              <Connection ConnectionName="analytics-pg" ConnType="PGSQL" Host="10.0.0.3" Port="5432"
                          InitialDatabase="analytics" UserName="pg_admin" Password="" />
              <Connection ConnectionName="ora-service" ConnType="ORA" Host="10.0.0.4" Port="1521"
                          OraConnType="ServiceName" Database="ORCLPDB" UserName="system" Password="%s" />
              <Connection ConnectionName="ora-sid" ConnType="ORACLE" Host="10.0.0.5" Port="1521"
                          OraConnType="SID" Database="XE" UserName="scott" Password="INVALID_HEX" />
              <Connection ConnectionName="erp-mssql" ConnType="MSSQL" Host="10.0.0.6" Port="1433"
                          InitialDatabase="erp_prod" UserName="sa" Password="%s" />
              <Connection ConnectionName="local-sqlite" ConnType="SQLITE" DatabaseFileName="/var/data/app.db" />
            </Connections>
            """.formatted(mysqlPwdHex, mariaPwdHex, oraPwdHex, mssqlPwdHex);

        try (ParseResult result = NavicatNcxParser.parseXml(xml, "sample.ncx")) {
            assertEquals(0, result.skippedCount());
            List<ParsedConnection> conns = result.connections();
            assertEquals(7, conns.size());

            // 1. MySQL in nested Group
            ParsedConnection mysql = conns.get(0);
            assertEquals("prod-mysql", mysql.config().getName());
            assertEquals("Prod/Core", mysql.config().getGroupPath());
            assertEquals(DbmsType.MYSQL, mysql.config().getDbmsTypeOption());
            assertEquals("10.0.0.1", mysql.config().getHost());
            assertEquals(3307, mysql.config().getPort());
            assertEquals("orders_db", mysql.config().getDatabase());
            assertEquals("root", mysql.config().getUsername());
            assertEquals(PasswordStatus.DECRYPTED, mysql.dbPasswordStatus());
            assertArrayEquals("Mysql#12".toCharArray(), mysql.copyDbPassword());
            assertTrue(mysql.config().getComment().contains("sample.ncx"));

            // 2. MariaDB with Navicat 11 Blowfish password
            ParsedConnection maria = conns.get(1);
            assertEquals(DbmsType.MARIADB, maria.config().getDbmsTypeOption());
            assertEquals("billing", maria.config().getDatabase());
            assertEquals(PasswordStatus.DECRYPTED, maria.dbPasswordStatus());
            assertArrayEquals("Maria11!".toCharArray(), maria.copyDbPassword());

            // 3. PostgreSQL with InitialDatabase & missing password
            ParsedConnection pg = conns.get(2);
            assertEquals(DbmsType.POSTGRESQL, pg.config().getDbmsTypeOption());
            assertEquals("analytics", pg.config().getDatabase());
            assertEquals(5432, pg.config().getPort());
            assertEquals(PasswordStatus.MISSING, pg.dbPasswordStatus());
            assertNull(pg.copyDbPassword());

            // 4. Oracle ServiceName
            ParsedConnection oraSvc = conns.get(3);
            assertEquals(DbmsType.ORACLE, oraSvc.config().getDbmsTypeOption());
            assertEquals(MybatisXDataSourceConfig.ORACLE_MODE_SERVICE, oraSvc.config().getOracleConnectionMode());
            assertEquals("ORCLPDB", oraSvc.config().getDatabase());
            assertEquals(PasswordStatus.DECRYPTED, oraSvc.dbPasswordStatus());
            assertTrue(JdbcUrlComposer.composeEffectiveUrl(oraSvc.config(), List.of())
                .startsWith("jdbc:oracle:thin:@//10.0.0.4:1521/ORCLPDB"));

            // 5. Oracle SID with failed password degradation
            ParsedConnection oraSid = conns.get(4);
            assertEquals(DbmsType.ORACLE, oraSid.config().getDbmsTypeOption());
            assertEquals(MybatisXDataSourceConfig.ORACLE_MODE_SID, oraSid.config().getOracleConnectionMode());
            assertEquals("XE", oraSid.config().getDatabase());
            assertEquals(PasswordStatus.DECRYPT_FAILED, oraSid.dbPasswordStatus());
            assertNull(oraSid.copyDbPassword());
            assertTrue(JdbcUrlComposer.composeEffectiveUrl(oraSid.config(), List.of())
                .startsWith("jdbc:oracle:thin:@10.0.0.5:1521:XE"));

            // 6. SQL Server
            ParsedConnection mssql = conns.get(5);
            assertEquals(DbmsType.SQLSERVER, mssql.config().getDbmsTypeOption());
            assertEquals("erp_prod", mssql.config().getDatabase());
            assertEquals(1433, mssql.config().getPort());
            assertEquals(PasswordStatus.DECRYPTED, mssql.dbPasswordStatus());
            assertArrayEquals("SqlSrvPwd".toCharArray(), mssql.copyDbPassword());

            // 7. SQLite
            ParsedConnection sqlite = conns.get(6);
            assertEquals(DbmsType.SQLITE, sqlite.config().getDbmsTypeOption());
            assertEquals("/var/data/app.db", sqlite.config().getDatabase());
            assertEquals("", sqlite.config().getHost());
            assertEquals(0, sqlite.config().getPort());
            assertEquals(AuthType.NO_AUTH, sqlite.config().getAuthTypeOption());
            assertEquals("jdbc:sqlite:/var/data/app.db", JdbcUrlComposer.composeEffectiveUrl(sqlite.config(), List.of()));
        }
    }

    @Test
    public void testParseSshTunnelFields() throws Exception {
        String dbPwdHex = NavicatNcxParser.encryptNavicat12("DbPass#1".toCharArray());
        String sshPwdHex = NavicatNcxParser.encryptNavicat12("SshBastion#2".toCharArray());

        String xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <Connections Ver="1.1">
              <Connection ConnectionName="ssh-pwd-conn" ConnType="MYSQL" Host="127.0.0.1" Port="3306"
                          Database="app" UserName="app" Password="%s"
                          SSH="true" SSH_Host="bastion.internal" SSH_Port="2222" SSH_UserName="ops"
                          SSH_AuthenMethod="Password" SSH_Password="%s" />
              <Connection ConnectionName="ssh-key-conn" ConnType="PGSQL" Host="10.1.0.5" Port="5432"
                          Database="warehouse" UserName="pg"
                          SSH="true" SSH_Host="jump.internal" SSH_Port="22" SSH_UserName="deployer"
                          SSH_AuthenMethod="PublicKey" SSH_PrivateKey="/home/deployer/.ssh/id_ed25519"
                          SSH_Password="BAD_HEX" />
              <Connection ConnectionName="ssh-disabled" ConnType="MYSQL" Host="127.0.0.1" Port="3306"
                          SSH="false" SSH_Host="stale.host" SSH_Password="%s" />
            </Connections>
            """.formatted(dbPwdHex, sshPwdHex, sshPwdHex);

        try (ParseResult result = NavicatNcxParser.parseXml(xml, null)) {
            assertEquals(3, result.connections().size());

            ParsedConnection pwdConn = result.connections().get(0);
            assertTrue(pwdConn.config().getSsh().isEnabled());
            assertEquals("bastion.internal", pwdConn.config().getSsh().getHost());
            assertEquals(2222, pwdConn.config().getSsh().getPort());
            assertEquals("ops", pwdConn.config().getSsh().getUsername());
            assertEquals(SshAuthType.PASSWORD, pwdConn.config().getSsh().getAuthTypeOption());
            assertEquals(PasswordStatus.DECRYPTED, pwdConn.sshPasswordStatus());
            assertArrayEquals("SshBastion#2".toCharArray(), pwdConn.copySshPassword());

            ParsedConnection keyConn = result.connections().get(1);
            assertTrue(keyConn.config().getSsh().isEnabled());
            assertEquals(SshAuthType.KEY_PAIR, keyConn.config().getSsh().getAuthTypeOption());
            assertEquals("/home/deployer/.ssh/id_ed25519", keyConn.config().getSsh().getPrivateKeyPath());
            assertEquals(PasswordStatus.DECRYPT_FAILED, keyConn.sshPasswordStatus());
            assertNull(keyConn.copySshPassword());

            ParsedConnection disabledConn = result.connections().get(2);
            assertFalse(disabledConn.config().getSsh().isEnabled());
            assertEquals(PasswordStatus.MISSING, disabledConn.sshPasswordStatus());
            assertNull(disabledConn.copySshPassword());
        }
    }

    @Test
    public void testUnsupportedConnTypesSkippedAndCounted() throws Exception {
        String xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <Connections Ver="1.1">
              <Connection ConnectionName="ok-mysql" ConnType="MYSQL" Host="localhost" Port="3306" />
              <Connection ConnectionName="cache-redis" ConnType="REDIS" Host="localhost" Port="6379" />
              <Connection ConnectionName="doc-mongo" ConnType="MONGODB" Host="localhost" Port="27017" />
              <Connection ConnectionName="dw-snowflake" ConnType="SNOWFLAKE" Host="acct.snowflake.com" />
              <Connection ConnectionName="missing-type" Host="localhost" />
              <Connection ConnectionName="ok-pg" ConnType="PGSQL" Host="localhost" Port="5432" />
            </Connections>
            """;

        try (ParseResult result = NavicatNcxParser.parseXml(xml, null)) {
            assertEquals(2, result.connections().size());
            assertEquals(4, result.skippedCount());
            assertEquals(4, result.skippedConnections().size());
            assertEquals("REDIS", result.skippedConnections().get(0).rawConnType());
            assertEquals("MONGODB", result.skippedConnections().get(1).rawConnType());
            assertEquals("SNOWFLAKE", result.skippedConnections().get(2).rawConnType());
            assertEquals("(unknown)", result.skippedConnections().get(3).rawConnType());
        }
    }

    @Test
    public void testXxeAndInvalidRootRejected() {
        String xxeXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <!DOCTYPE foo [
              <!ENTITY xxe SYSTEM "file:///etc/passwd">
            ]>
            <Connections Ver="1.1">
              <Connection ConnectionName="&xxe;" ConnType="MYSQL" Host="localhost" Port="3306" />
            </Connections>
            """;
        try {
            NavicatNcxParser.parseXml(xxeXml, "evil.ncx");
            fail("Expected NcxParseException when DOCTYPE/XXE is present");
        } catch (NcxParseException expected) {
            assertNotNull(expected.getMessage());
        }

        try {
            NavicatNcxParser.parseXml("<WrongRoot/>", "wrong.ncx");
            fail("Expected NcxParseException for non-Connections root element");
        } catch (NcxParseException expected) {
            assertTrue(expected.getMessage().contains("WrongRoot"));
        }
    }

    @Test
    public void testWipeZeroesMemoryBuffers() throws Exception {
        String dbPwdHex = NavicatNcxParser.encryptNavicat12("TopSecretDb!".toCharArray());
        String sshPwdHex = NavicatNcxParser.encryptNavicat11("TopSsh!".toCharArray());
        String xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <Connections Ver="1.1">
              <Connection ConnectionName="wipe-test" ConnType="MYSQL" Host="127.0.0.1" Port="3306"
                          UserName="root" Password="%s"
                          SSH="true" SSH_Host="bastion" SSH_Port="22" SSH_UserName="ops" SSH_Password="%s" />
            </Connections>
            """.formatted(dbPwdHex, sshPwdHex);

        ParseResult result = NavicatNcxParser.parseXml(xml, null);
        ParsedConnection conn = result.connections().get(0);
        char[] dbRef = conn.dbPasswordRefForTest();
        char[] sshRef = conn.sshPasswordRefForTest();
        assertNotNull(dbRef);
        assertNotNull(sshRef);
        assertTrue(conn.hasDbPassword());
        assertTrue(conn.hasSshPassword());

        result.wipe();

        assertFalse(conn.hasDbPassword());
        assertFalse(conn.hasSshPassword());
        assertNull(conn.copyDbPassword());
        assertNull(conn.copySshPassword());
        for (char c : dbRef) {
            assertEquals("DB password char[] must be zero-filled after wipe()", '\0', c);
        }
        for (char c : sshRef) {
            assertEquals("SSH password char[] must be zero-filled after wipe()", '\0', c);
        }
    }

    @Test
    public void testParseFromFilePath() throws Exception {
        String pwdHex = NavicatNcxParser.encryptNavicat12("FilePwd99".toCharArray());
        String xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <Connections Ver="1.1">
              <Connection ConnectionName="file-conn" ConnType="MYSQL" Host="192.168.1.10" Port="3306"
                          Database="demo" UserName="dev" Password="%s" />
            </Connections>
            """.formatted(pwdHex);

        Path temp = Files.createTempFile("navicat-test-", ".ncx");
        try {
            Files.writeString(temp, xml, StandardCharsets.UTF_8);
            try (ParseResult result = NavicatNcxParser.parse(temp)) {
                assertEquals(1, result.connections().size());
                ParsedConnection conn = result.connections().get(0);
                assertEquals("file-conn", conn.config().getName());
                assertEquals("192.168.1.10", conn.config().getHost());
                assertArrayEquals("FilePwd99".toCharArray(), conn.copyDbPassword());
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
