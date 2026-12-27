package com.baomidou.plugin.idea.mybatisx.datasource.ui;

import com.baomidou.plugin.idea.mybatisx.datasource.model.AuthType;
import com.baomidou.plugin.idea.mybatisx.datasource.model.DbmsType;
import com.baomidou.plugin.idea.mybatisx.datasource.model.JdbcUrlComposer;
import com.baomidou.plugin.idea.mybatisx.datasource.model.MybatisXDataSourceConfig;
import com.baomidou.plugin.idea.mybatisx.datasource.model.SshAuthType;
import com.baomidou.plugin.idea.mybatisx.datasource.ui.DBeaverImportDataSourceDialog.ImportedDBeaverDataSource;
import com.baomidou.plugin.idea.mybatisx.datasource.ui.DBeaverImportDataSourceDialog.PreviewRow;
import com.baomidou.plugin.idea.mybatisx.datasource.ui.DBeaverImportParser.DBeaverParseException;
import com.baomidou.plugin.idea.mybatisx.datasource.ui.DBeaverImportParser.ParseResult;
import com.baomidou.plugin.idea.mybatisx.datasource.ui.DBeaverImportParser.ParsedConnection;
import com.baomidou.plugin.idea.mybatisx.datasource.ui.DBeaverImportParser.PasswordStatus;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Unit tests for {@link DBeaverImportParser}: {@code data-sources.json} parsing across DBMS types,
 * {@code credentials-config.json} AES-128-CBC round-trip decryption, silent failure degradation,
 * SSH tunnel &amp; secret extraction, {@code .dbp} ZIP extraction with zip-slip / size limits,
 * default directory detection, and {@code char[]} memory wiping.
 */
public class DBeaverImportParserTest {

    @Test
    public void testParseDataSourcesMultiDbmsWithAndWithoutUrl() throws Exception {
        String dataSourcesJson = """
            {
              "connections": {
                "conn-mysql": {
                  "provider": "mysql",
                  "driver": "mysql8",
                  "name": "sample-mysql",
                  "folder": "Prod/Core",
                  "configuration": {
                    "url": "jdbc:mysql://10.1.0.1:3307/orders_db?useSSL=false",
                    "host": "10.1.0.1",
                    "port": "3307",
                    "database": "orders_db",
                    "auth-properties": { "user": "mysql_user" }
                  }
                },
                "conn-maria": {
                  "provider": "mysql",
                  "driver": "mariaDB",
                  "name": "sample-maria",
                  "folder": "Stage\\\\Billing",
                  "configuration": {
                    "host": "10.1.0.2",
                    "port": "3306",
                    "database": "billing_db"
                  }
                },
                "conn-pg": {
                  "provider": "postgresql",
                  "driver": "postgres-jdbc",
                  "name": "sample-pg",
                  "configuration": {
                    "url": "jdbc:postgresql://10.1.0.3:5432/analytics_db"
                  }
                },
                "conn-ora-svc": {
                  "provider": "oracle",
                  "driver": "oracle_thin",
                  "name": "sample-oracle-svc",
                  "configuration": {
                    "url": "jdbc:oracle:thin:@//10.1.0.4:1521/ORCLPDB"
                  }
                },
                "conn-ora-sid": {
                  "provider": "oracle",
                  "driver": "oracle_thin",
                  "name": "sample-oracle-sid",
                  "configuration": {
                    "host": "10.1.0.5",
                    "port": "1521",
                    "database": "XE",
                    "provider-properties": { "@dbeaver-sid-service@": "SID" }
                  }
                },
                "conn-mssql": {
                  "provider": "sqlserver",
                  "driver": "microsoft",
                  "name": "sample-mssql",
                  "configuration": {
                    "url": "jdbc:sqlserver://10.1.0.6:1433;databaseName=erp_demo"
                  }
                },
                "conn-sqlite": {
                  "provider": "sqlite",
                  "driver": "sqlite_jdbc",
                  "name": "sample-sqlite",
                  "configuration": {
                    "url": "jdbc:sqlite:/tmp/example/local_app.db",
                    "database": "/tmp/example/local_app.db"
                  }
                },
                "conn-ch": {
                  "provider": "generic",
                  "driver": "yandex_clickhouse",
                  "name": "sample-clickhouse",
                  "configuration": {
                    "host": "10.1.0.7",
                    "port": "8123",
                    "database": "events"
                  }
                },
                "conn-dm": {
                  "provider": "generic",
                  "driver": "dm8",
                  "name": "sample-dm",
                  "configuration": {
                    "host": "10.1.0.8",
                    "port": "5236",
                    "database": "DEMO_SCHEMA"
                  }
                },
                "conn-kingbase": {
                  "provider": "postgresql",
                  "driver": "kingbase8",
                  "name": "sample-kingbase",
                  "configuration": {
                    "host": "10.1.0.9",
                    "port": "54321",
                    "database": "kb_test"
                  }
                },
                "conn-ob": {
                  "provider": "oceanbase",
                  "driver": "oceanbase_mysql",
                  "name": "sample-oceanbase",
                  "configuration": {
                    "url": "jdbc:mysql://10.1.0.10:2881/ob_app"
                  }
                },
                "conn-tidb": {
                  "provider": "mysql",
                  "driver": "tidb",
                  "name": "sample-tidb",
                  "configuration": {
                    "url": "jdbc:mysql://10.1.0.11:4000/tidb_main"
                  }
                },
                "conn-doris": {
                  "provider": "mysql",
                  "driver": "apache_doris",
                  "name": "sample-doris",
                  "configuration": {
                    "host": "10.1.0.12",
                    "port": "9030",
                    "database": "doris_dw"
                  }
                },
                "conn-starrocks": {
                  "provider": "mysql",
                  "driver": "starrocks",
                  "name": "sample-starrocks",
                  "configuration": {
                    "url": "jdbc:mysql://10.1.0.13:9030/sr_dw"
                  }
                },
                "conn-redis": {
                  "provider": "redis",
                  "driver": "redis",
                  "name": "unsupported-redis",
                  "configuration": { "host": "10.1.0.20", "port": "6379" }
                },
                "conn-mongo": {
                  "provider": "mongodb",
                  "driver": "mongo",
                  "name": "unsupported-mongo",
                  "configuration": { "host": "10.1.0.21", "port": "27017" }
                }
              }
            }
            """;

        try (ParseResult result = DBeaverImportParser.parseJson(dataSourcesJson, null, "data-sources.json")) {
            assertEquals(14, result.connections().size());
            assertEquals(2, result.skippedCount());
            assertEquals(2, result.skippedConnections().size());
            assertEquals(2, result.warnings().size());
            assertFalse(result.isCredentialsFileFound());
            assertFalse(result.isCredentialsDecryptFailed());

            Map<String, ParsedConnection> byId = indexById(result.connections());

            // MySQL with URL, folder -> groupPath, auth-properties username
            ParsedConnection mysql = byId.get("conn-mysql");
            assertNotNull(mysql);
            assertEquals("sample-mysql", mysql.config().getName());
            assertEquals("Prod/Core", mysql.config().getGroupPath());
            assertEquals(DbmsType.MYSQL, mysql.config().getDbmsTypeOption());
            assertEquals("10.1.0.1", mysql.config().getHost());
            assertEquals(3307, mysql.config().getPort());
            assertEquals("orders_db", mysql.config().getDatabase());
            assertEquals("mysql_user", mysql.config().getUsername());
            assertEquals(PasswordStatus.MISSING, mysql.dbPasswordStatus());
            assertNull(mysql.copyDbPassword());

            // MariaDB without URL + backslash groupPath normalization
            ParsedConnection maria = byId.get("conn-maria");
            assertEquals(DbmsType.MARIADB, maria.config().getDbmsTypeOption());
            assertEquals("Stage/Billing", maria.config().getGroupPath());
            assertEquals("10.1.0.2", maria.config().getHost());
            assertEquals(3306, maria.config().getPort());
            assertEquals("billing_db", maria.config().getDatabase());

            // PostgreSQL
            ParsedConnection pg = byId.get("conn-pg");
            assertEquals(DbmsType.POSTGRESQL, pg.config().getDbmsTypeOption());
            assertEquals("analytics_db", pg.config().getDatabase());

            // Oracle ServiceName via URL
            ParsedConnection oraSvc = byId.get("conn-ora-svc");
            assertEquals(DbmsType.ORACLE, oraSvc.config().getDbmsTypeOption());
            assertEquals(MybatisXDataSourceConfig.ORACLE_MODE_SERVICE, oraSvc.config().getOracleConnectionMode());
            assertEquals("ORCLPDB", oraSvc.config().getDatabase());
            assertTrue(JdbcUrlComposer.composeEffectiveUrl(oraSvc.config(), List.of())
                .startsWith("jdbc:oracle:thin:@//10.1.0.4:1521/ORCLPDB"));

            // Oracle SID without URL
            ParsedConnection oraSid = byId.get("conn-ora-sid");
            assertEquals(DbmsType.ORACLE, oraSid.config().getDbmsTypeOption());
            assertEquals(MybatisXDataSourceConfig.ORACLE_MODE_SID, oraSid.config().getOracleConnectionMode());
            assertEquals("XE", oraSid.config().getDatabase());
            assertTrue(JdbcUrlComposer.composeEffectiveUrl(oraSid.config(), List.of())
                .startsWith("jdbc:oracle:thin:@10.1.0.5:1521:XE"));

            // SQL Server
            ParsedConnection mssql = byId.get("conn-mssql");
            assertEquals(DbmsType.SQLSERVER, mssql.config().getDbmsTypeOption());
            assertEquals("erp_demo", mssql.config().getDatabase());

            // SQLite keeps full file path and NO_AUTH
            ParsedConnection sqlite = byId.get("conn-sqlite");
            assertEquals(DbmsType.SQLITE, sqlite.config().getDbmsTypeOption());
            assertEquals("/tmp/example/local_app.db", sqlite.config().getDatabase());
            assertEquals("", sqlite.config().getHost());
            assertEquals(0, sqlite.config().getPort());
            assertEquals(AuthType.NO_AUTH, sqlite.config().getAuthTypeOption());
            assertEquals("jdbc:sqlite:/tmp/example/local_app.db",
                JdbcUrlComposer.composeEffectiveUrl(sqlite.config(), List.of()));

            // ClickHouse, DM, Kingbase, OceanBase, TiDB, Doris, StarRocks
            assertEquals(DbmsType.CLICKHOUSE, byId.get("conn-ch").config().getDbmsTypeOption());
            assertEquals(DbmsType.DM, byId.get("conn-dm").config().getDbmsTypeOption());
            assertEquals(DbmsType.KINGBASE, byId.get("conn-kingbase").config().getDbmsTypeOption());
            assertEquals(DbmsType.OCEANBASE, byId.get("conn-ob").config().getDbmsTypeOption());
            assertEquals(DbmsType.TIDB, byId.get("conn-tidb").config().getDbmsTypeOption());
            assertEquals(4000, byId.get("conn-tidb").config().getPort());
            assertEquals(DbmsType.DORIS, byId.get("conn-doris").config().getDbmsTypeOption());
            assertEquals(DbmsType.STARROCKS, byId.get("conn-starrocks").config().getDbmsTypeOption());
        }
    }

    @Test
    public void testCredentialsAesRoundTripAndConnectionIdAssociation() throws Exception {
        String dataSourcesJson = """
            {
              "connections": {
                "ds-alpha": {
                  "provider": "mysql",
                  "driver": "mysql8",
                  "name": "Alpha DB",
                  "configuration": {
                    "host": "10.2.0.1",
                    "port": "3306",
                    "database": "alpha"
                  }
                },
                "ds-beta": {
                  "provider": "postgresql",
                  "driver": "postgres-jdbc",
                  "name": "Beta DB",
                  "configuration": {
                    "host": "10.2.0.2",
                    "port": "5432",
                    "database": "beta",
                    "auth-properties": { "user": "fallback_pg" }
                  }
                }
              }
            }
            """;

        String credentialsJson = """
            {
              "ds-alpha": {
                "#connection": {
                  "user": "alpha_admin",
                  "password": "Alpha#Secret!中文2026"
                }
              }
            }
            """;

        byte[] encrypted = DBeaverImportParser.encryptCredentialsBytes(credentialsJson.getBytes(StandardCharsets.UTF_8));
        assertTrue("Encrypted payload should contain 16-byte IV + ciphertext blocks", encrypted.length >= 32);

        byte[] decrypted = DBeaverImportParser.decryptCredentialsBytes(encrypted);
        assertNotNull(decrypted);
        assertEquals(credentialsJson, new String(decrypted, StandardCharsets.UTF_8));
        Arrays.fill(decrypted, (byte) 0);

        try (ParseResult result = DBeaverImportParser.parseJson(dataSourcesJson, encrypted, "test")) {
            assertTrue(result.isCredentialsFileFound());
            assertFalse(result.isCredentialsDecryptFailed());
            assertEquals(2, result.connections().size());

            Map<String, ParsedConnection> byId = indexById(result.connections());
            ParsedConnection alpha = byId.get("ds-alpha");
            assertEquals("alpha_admin", alpha.config().getUsername());
            assertEquals(PasswordStatus.DECRYPTED, alpha.dbPasswordStatus());
            char[] alphaPwd = alpha.copyDbPassword();
            assertNotNull(alphaPwd);
            assertArrayEquals("Alpha#Secret!中文2026".toCharArray(), alphaPwd);
            Arrays.fill(alphaPwd, '\0');

            // ds-beta has no entry in credentials-config.json -> fallback to auth-properties username + MISSING password
            ParsedConnection beta = byId.get("ds-beta");
            assertEquals("fallback_pg", beta.config().getUsername());
            assertEquals(PasswordStatus.MISSING, beta.dbPasswordStatus());
            assertNull(beta.copyDbPassword());
        }
    }

    @Test
    public void testCredentialsFailureDegradesSilentlyWithoutLeakingSecrets() throws Exception {
        String dataSourcesJson = """
            {
              "connections": {
                "ds-1": {
                  "provider": "mysql",
                  "driver": "mysql8",
                  "name": "Secured DB",
                  "configuration": {
                    "host": "10.3.0.1",
                    "port": "3306",
                    "database": "secured",
                    "auth-properties": { "user": "svc_user" }
                  }
                }
              }
            }
            """;

        String secretMarker = "NeverLeakPlaintext#999";
        String credentialsJson = "{\"ds-1\":{\"#connection\":{\"user\":\"svc_user\",\"password\":\"" + secretMarker + "\"}}}";

        // 1. Wrong key (simulates custom DBeaver master/project password)
        byte[] wrongKey = new byte[16];
        Arrays.fill(wrongKey, (byte) 0x5A);
        byte[] iv = new byte[16];
        Arrays.fill(iv, (byte) 0x11);
        byte[] wrongKeyEncrypted = DBeaverImportParser.encryptCredentialsBytes(
            credentialsJson.getBytes(StandardCharsets.UTF_8),
            wrongKey,
            iv
        );

        try (ParseResult result = DBeaverImportParser.parseJson(dataSourcesJson, wrongKeyEncrypted, "custom-key")) {
            assertTrue(result.isCredentialsFileFound());
            assertTrue(result.isCredentialsDecryptFailed());
            assertEquals(1, result.connections().size());
            ParsedConnection conn = result.connections().get(0);
            assertEquals("svc_user", conn.config().getUsername());
            assertEquals(PasswordStatus.DECRYPT_FAILED, conn.dbPasswordStatus());
            assertNull(conn.copyDbPassword());
            for (String w : result.warnings()) {
                assertFalse("Warning must never leak plaintext", w.contains(secretMarker));
            }
        }

        // 2. Corrupted / truncated bytes
        byte[][] corruptedSamples = {
            new byte[]{1, 2, 3, 4},
            new byte[33], // non-block-aligned ciphertext
            "CORRUPTED_CIPHER_TEXT_PAYLOAD_123456".getBytes(StandardCharsets.UTF_8)
        };
        for (byte[] bad : corruptedSamples) {
            assertNull(DBeaverImportParser.decryptCredentialsBytes(bad));
            try (ParseResult result = DBeaverImportParser.parseJson(dataSourcesJson, bad, "corrupted")) {
                assertTrue(result.isCredentialsDecryptFailed());
                assertEquals(1, result.connections().size());
                assertEquals(PasswordStatus.DECRYPT_FAILED, result.connections().get(0).dbPasswordStatus());
                assertNull(result.connections().get(0).copyDbPassword());
            }
        }
    }

    @Test
    public void testSshTunnelMappingAndSecretsExtraction() throws Exception {
        String dataSourcesJson = """
            {
              "connections": {
                "ssh-pwd": {
                  "provider": "mysql",
                  "driver": "mysql8",
                  "name": "SSH Password Conn",
                  "configuration": {
                    "host": "127.0.0.1",
                    "port": "3306",
                    "database": "app",
                    "handlers": {
                      "ssh_tunnel": {
                        "type": "TUNNEL",
                        "enabled": true,
                        "properties": {
                          "host": "bastion.example.internal",
                          "port": 2222,
                          "authType": "PASSWORD",
                          "user": "ops_user"
                        }
                      }
                    }
                  }
                },
                "ssh-key-explicit": {
                  "provider": "postgresql",
                  "driver": "postgres-jdbc",
                  "name": "SSH Key Explicit Passphrase",
                  "configuration": {
                    "host": "10.4.0.2",
                    "port": "5432",
                    "database": "dw",
                    "handlers": {
                      "ssh_tunnel": {
                        "type": "TUNNEL",
                        "enabled": true,
                        "properties": {
                          "host": "jump.example.internal",
                          "port": "22",
                          "authType": "PUBLIC_KEY",
                          "keyPath": "/home/ops/.ssh/id_ed25519"
                        }
                      }
                    }
                  }
                },
                "ssh-key-dbeaver-pwd": {
                  "provider": "mysql",
                  "driver": "mysql8",
                  "name": "SSH Key Passphrase In Password Field",
                  "configuration": {
                    "host": "10.4.0.3",
                    "port": "3306",
                    "database": "metrics",
                    "handlers": {
                      "ssh_tunnel": {
                        "type": "TUNNEL",
                        "enabled": true,
                        "properties": {
                          "host": "jump2.example.internal",
                          "port": 2200,
                          "authType": "PUBLIC_KEY",
                          "keyPath": "/home/ops/.ssh/id_rsa",
                          "user": "deploy"
                        }
                      }
                    }
                  }
                },
                "ssh-disabled": {
                  "provider": "mysql",
                  "driver": "mysql8",
                  "name": "SSH Disabled",
                  "configuration": {
                    "host": "10.4.0.4",
                    "port": "3306",
                    "database": "plain",
                    "handlers": {
                      "ssh_tunnel": {
                        "enabled": false,
                        "properties": { "host": "ignored.host", "port": 22 }
                      }
                    }
                  }
                }
              }
            }
            """;

        String credentialsJson = """
            {
              "ssh-pwd": {
                "#connection": { "user": "db_u", "password": "DbSecret1!" },
                "#handler-ssh_tunnel": { "user": "ops_user", "password": "SshPassword2!" }
              },
              "ssh-key-explicit": {
                "#connection": { "user": "pg_u", "password": "PgSecret3!" },
                "#handler-ssh_tunnel": { "user": "key_user", "keyPassphrase": "KeyPassphrase4!" }
              },
              "ssh-key-dbeaver-pwd": {
                "#connection": { "user": "m_u", "password": "MetricsSecret5!" },
                "#handler-ssh_tunnel": { "password": "KeyPassInPwdField6!" }
              },
              "ssh-disabled": {
                "#handler-ssh_tunnel": { "password": "ShouldNotBeExtracted" }
              }
            }
            """;

        byte[] encrypted = DBeaverImportParser.encryptCredentialsBytes(credentialsJson.getBytes(StandardCharsets.UTF_8));
        try (ParseResult result = DBeaverImportParser.parseJson(dataSourcesJson, encrypted, "ssh-test")) {
            Map<String, ParsedConnection> byId = indexById(result.connections());

            ParsedConnection pwdConn = byId.get("ssh-pwd");
            assertTrue(pwdConn.config().getSsh().isEnabled());
            assertEquals("bastion.example.internal", pwdConn.config().getSsh().getHost());
            assertEquals(2222, pwdConn.config().getSsh().getPort());
            assertEquals("ops_user", pwdConn.config().getSsh().getUsername());
            assertEquals(SshAuthType.PASSWORD, pwdConn.config().getSsh().getAuthTypeOption());
            assertEquals(PasswordStatus.DECRYPTED, pwdConn.sshPasswordStatus());
            assertArrayEquals("SshPassword2!".toCharArray(), pwdConn.copySshPassword());
            assertNull(pwdConn.copySshPassphrase());

            ParsedConnection keyExplicit = byId.get("ssh-key-explicit");
            assertTrue(keyExplicit.config().getSsh().isEnabled());
            assertEquals("key_user", keyExplicit.config().getSsh().getUsername());
            assertEquals(SshAuthType.KEY_PAIR, keyExplicit.config().getSsh().getAuthTypeOption());
            assertEquals("/home/ops/.ssh/id_ed25519", keyExplicit.config().getSsh().getPrivateKeyPath());
            assertEquals(PasswordStatus.DECRYPTED, keyExplicit.sshPassphraseStatus());
            assertArrayEquals("KeyPassphrase4!".toCharArray(), keyExplicit.copySshPassphrase());

            ParsedConnection keyInPwd = byId.get("ssh-key-dbeaver-pwd");
            assertTrue(keyInPwd.config().getSsh().isEnabled());
            assertEquals(SshAuthType.KEY_PAIR, keyInPwd.config().getSsh().getAuthTypeOption());
            assertEquals(PasswordStatus.DECRYPTED, keyInPwd.sshPassphraseStatus());
            assertArrayEquals("KeyPassInPwdField6!".toCharArray(), keyInPwd.copySshPassphrase());
            assertNull(keyInPwd.copySshPassword());

            ParsedConnection disabled = byId.get("ssh-disabled");
            assertFalse(disabled.config().getSsh().isEnabled());
            assertNull(disabled.copySshPassword());
            assertNull(disabled.copySshPassphrase());
        }
    }

    @Test
    public void testDbpArchiveParsingAndSecurityLimits() throws Exception {
        String dsJson = """
            {
              "connections": {
                "zip-conn": {
                  "provider": "mysql",
                  "driver": "mysql8",
                  "name": "Zip Imported DB",
                  "folder": "Archive/Demo",
                  "configuration": {
                    "url": "jdbc:mysql://10.5.0.1:3306/zip_db"
                  }
                }
              }
            }
            """;
        String credJson = """
            {
              "zip-conn": {
                "#connection": { "user": "zip_user", "password": "ZipPassword#7" }
              }
            }
            """;
        byte[] encCred = DBeaverImportParser.encryptCredentialsBytes(credJson.getBytes(StandardCharsets.UTF_8));

        // 1. Valid .dbp archive with standard DBeaver project layout
        Map<String, byte[]> validEntries = new LinkedHashMap<>();
        validEntries.put("projects/General/.dbeaver/data-sources.json", dsJson.getBytes(StandardCharsets.UTF_8));
        validEntries.put("projects/General/.dbeaver/credentials-config.json", encCred);
        byte[] validZip = createZipBytes(validEntries);

        try (ParseResult result = DBeaverImportParser.parseDbpArchive(new ByteArrayInputStream(validZip), "export.dbp")) {
            assertEquals(1, result.connections().size());
            ParsedConnection conn = result.connections().get(0);
            assertEquals("Zip Imported DB", conn.config().getName());
            assertEquals("Archive/Demo", conn.config().getGroupPath());
            assertEquals("zip_user", conn.config().getUsername());
            assertEquals(PasswordStatus.DECRYPTED, conn.dbPasswordStatus());
            assertArrayEquals("ZipPassword#7".toCharArray(), conn.copyDbPassword());
        }

        // 2. Zip-slip path traversal must be rejected
        String[] maliciousPaths = {
            "../../etc/passwd",
            "projects/../../.dbeaver/data-sources.json",
            "/etc/data-sources.json",
            "C:/Windows/data-sources.json"
        };
        for (String evilPath : maliciousPaths) {
            Map<String, byte[]> evilEntries = new LinkedHashMap<>();
            evilEntries.put(evilPath, dsJson.getBytes(StandardCharsets.UTF_8));
            byte[] evilZip = createZipBytes(evilEntries);
            try {
                DBeaverImportParser.parseDbpArchive(new ByteArrayInputStream(evilZip), "evil.dbp");
                fail("Expected DBeaverParseException for zip-slip entry: " + evilPath);
            } catch (DBeaverParseException expected) {
                assertNotNull(expected.getMessage());
            }
        }

        // 3. Oversized entry (zip-bomb guard) must be rejected
        byte[] oversized = new byte[4096];
        Arrays.fill(oversized, (byte) ' ');
        Map<String, byte[]> bombEntries = new LinkedHashMap<>();
        bombEntries.put(".dbeaver/data-sources.json", oversized);
        byte[] bombZip = createZipBytes(bombEntries);
        try {
            DBeaverImportParser.parseDbpArchive(new ByteArrayInputStream(bombZip), "bomb.dbp", 1024, 2048);
            fail("Expected DBeaverParseException when entry exceeds maxEntryBytes");
        } catch (DBeaverParseException expected) {
            assertTrue(expected.getMessage().contains("size"));
        }
    }

    @Test
    public void testParseFromDirectoryAndDirectFilePath() throws Exception {
        String dsJson = """
            {
              "connections": {
                "dir-conn": {
                  "provider": "postgresql",
                  "driver": "postgres-jdbc",
                  "name": "Dir PG",
                  "configuration": {
                    "host": "10.6.0.1",
                    "port": "5432",
                    "database": "dir_db"
                  }
                }
              }
            }
            """;
        String credJson = "{\"dir-conn\":{\"#connection\":{\"user\":\"dir_user\",\"password\":\"DirPwd!8\"}}}";
        byte[] encCred = DBeaverImportParser.encryptCredentialsBytes(credJson.getBytes(StandardCharsets.UTF_8));

        Path tempDir = Files.createTempDirectory("dbeaver-import-test-");
        Path dbeaverDir = tempDir.resolve(".dbeaver");
        Files.createDirectories(dbeaverDir);
        Path dsFile = dbeaverDir.resolve("data-sources.json");
        Path credFile = dbeaverDir.resolve("credentials-config.json");
        try {
            Files.writeString(dsFile, dsJson, StandardCharsets.UTF_8);
            Files.write(credFile, encCred);

            // Parse from .dbeaver directory
            try (ParseResult dirResult = DBeaverImportParser.parse(dbeaverDir)) {
                assertEquals(1, dirResult.connections().size());
                assertArrayEquals("DirPwd!8".toCharArray(), dirResult.connections().get(0).copyDbPassword());
            }

            // Parse directly from data-sources.json (auto-detects sibling credentials-config.json)
            try (ParseResult fileResult = DBeaverImportParser.parse(dsFile)) {
                assertEquals(1, fileResult.connections().size());
                assertArrayEquals("DirPwd!8".toCharArray(), fileResult.connections().get(0).copyDbPassword());
            }
        } finally {
            Files.deleteIfExists(credFile);
            Files.deleteIfExists(dsFile);
            Files.deleteIfExists(dbeaverDir);
            Files.deleteIfExists(tempDir);
        }
    }

    @Test
    public void testDefaultDirectoryResolutionPerOs() {
        Path win = DBeaverImportParser.resolveDefaultDBeaverDirectory("Windows 11", "C:\\Users\\demo", "C:\\Users\\demo\\AppData\\Roaming");
        assertNotNull(win);
        assertTrue(win.toString().replace('\\', '/').endsWith("AppData/Roaming/DBeaverData/workspace6/General/.dbeaver"));

        Path mac = DBeaverImportParser.resolveDefaultDBeaverDirectory("Mac OS X", "/Users/demo", null);
        assertNotNull(mac);
        assertTrue(mac.toString().replace('\\', '/').endsWith("/Users/demo/Library/DBeaverData/workspace6/General/.dbeaver"));

        Path linux = DBeaverImportParser.resolveDefaultDBeaverDirectory("Linux", "/home/demo", null);
        assertNotNull(linux);
        assertTrue(linux.toString().replace('\\', '/').endsWith("/home/demo/.local/share/DBeaverData/workspace6/General/.dbeaver"));
    }

    @Test
    public void testWipeZeroesAllPasswordCharArrays() throws Exception {
        String dsJson = """
            {
              "connections": {
                "wipe-conn": {
                  "provider": "mysql",
                  "driver": "mysql8",
                  "name": "Wipe Test",
                  "configuration": {
                    "host": "127.0.0.1",
                    "port": "3306",
                    "database": "wipe_db",
                    "handlers": {
                      "ssh_tunnel": {
                        "enabled": true,
                        "properties": {
                          "host": "bastion",
                          "port": 22,
                          "authType": "PUBLIC_KEY",
                          "keyPath": "/tmp/id_rsa",
                          "user": "ops"
                        }
                      }
                    }
                  }
                }
              }
            }
            """;
        String credJson = """
            {
              "wipe-conn": {
                "#connection": { "user": "root", "password": "DbTopSecret!" },
                "#handler-ssh_tunnel": {
                  "user": "ops",
                  "password": "SshPassword!",
                  "keyPassphrase": "KeyPassphrase!"
                }
              }
            }
            """;
        byte[] encCred = DBeaverImportParser.encryptCredentialsBytes(credJson.getBytes(StandardCharsets.UTF_8));

        ParseResult result = DBeaverImportParser.parseJson(dsJson, encCred, null);
        ParsedConnection conn = result.connections().get(0);

        // Build dialog preview row & ImportedDBeaverDataSource before wiping parser result
        PreviewRow row = new PreviewRow(conn);
        List<ImportedDBeaverDataSource> imported = DBeaverImportDataSourceDialog.buildImportedDataSources(List.of(row));
        assertEquals(1, imported.size());
        ImportedDBeaverDataSource item = imported.get(0);
        assertTrue(item.hasDbPassword());
        assertTrue(item.hasSshPassword());
        assertTrue(item.hasSshPassphrase());

        char[] dbRef = conn.dbPasswordRefForTest();
        char[] sshPwdRef = conn.sshPasswordRefForTest();
        char[] sshPassRef = conn.sshPassphraseRefForTest();
        assertNotNull(dbRef);
        assertNotNull(sshPwdRef);
        assertNotNull(sshPassRef);

        result.wipe();
        row.wipePasswords();
        item.wipe();

        assertFalse(conn.hasDbPassword());
        assertFalse(conn.hasSshPassword());
        assertFalse(conn.hasSshPassphrase());
        assertNull(conn.copyDbPassword());
        assertNull(conn.copySshPassword());
        assertNull(conn.copySshPassphrase());
        assertFalse(item.hasDbPassword());
        assertFalse(item.hasSshPassword());
        assertFalse(item.hasSshPassphrase());

        for (char c : dbRef) {
            assertEquals("DB password buffer must be zeroed after wipe()", '\0', c);
        }
        for (char c : sshPwdRef) {
            assertEquals("SSH password buffer must be zeroed after wipe()", '\0', c);
        }
        for (char c : sshPassRef) {
            assertEquals("SSH passphrase buffer must be zeroed after wipe()", '\0', c);
        }
    }

    private static Map<String, ParsedConnection> indexById(List<ParsedConnection> connections) {
        Map<String, ParsedConnection> map = new LinkedHashMap<>();
        for (ParsedConnection conn : connections) {
            map.put(conn.connectionId(), conn);
        }
        return map;
    }

    private static byte[] createZipBytes(Map<String, byte[]> entries) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(baos, StandardCharsets.UTF_8)) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                zos.putNextEntry(new ZipEntry(entry.getKey()));
                zos.write(entry.getValue());
                zos.closeEntry();
            }
        }
        return baos.toByteArray();
    }
}
