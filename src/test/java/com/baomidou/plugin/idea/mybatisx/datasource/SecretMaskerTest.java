package com.baomidou.plugin.idea.mybatisx.datasource;

import com.baomidou.plugin.idea.mybatisx.datasource.model.DbmsType;
import com.baomidou.plugin.idea.mybatisx.datasource.model.MybatisXDataSourceConfig;
import com.baomidou.plugin.idea.mybatisx.datasource.model.NetworkProxyConfig;
import com.baomidou.plugin.idea.mybatisx.datasource.model.SecretMasker;
import com.baomidou.plugin.idea.mybatisx.datasource.model.SshTunnelConfig;
import com.baomidou.plugin.idea.mybatisx.datasource.model.UrlParamEntry;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.MybatisXDataSourceState;
import org.junit.Test;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Locale;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Unit tests verifying password masking, JDBC URL credential stripping, exception redaction,
 * and persistent model compliance (zero plaintext secret fields).
 */
public class SecretMaskerTest {

    @Test
    public void testMaskJdbcUrlRedactsUserinfoAndSensitiveParams() {
        String raw = "jdbc:mysql://admin:SuperSecret!99@10.0.1.20:3306/app_db?useSSL=false&password=TopSecret123&sslTrustStorePassword=trustPwd&serverTimezone=UTC";
        String masked = SecretMasker.maskJdbcUrl(raw);

        assertFalse(masked.contains("SuperSecret!99"));
        assertFalse(masked.contains("TopSecret123"));
        assertFalse(masked.contains("trustPwd"));
        assertTrue(masked.contains("admin:******@10.0.1.20:3306/app_db"));
        assertTrue(masked.contains("password=******"));
        assertTrue(masked.contains("sslTrustStorePassword=******"));
        assertTrue(masked.contains("useSSL=false"));
        assertTrue(masked.contains("serverTimezone=UTC"));
    }

    @Test
    public void testMaskJdbcUrlSupportsSqlServerSemicolonParams() {
        String raw = "jdbc:sqlserver://10.0.0.8:1433;databaseName=erp;user=sa;password=MySqlServer#1;encrypt=true";
        String masked = SecretMasker.maskJdbcUrl(raw);

        assertFalse(masked.contains("MySqlServer#1"));
        assertTrue(masked.contains(";password=******;"));
        assertTrue(masked.contains(";databaseName=erp;"));
        assertTrue(masked.contains(";encrypt=true"));
    }

    @Test
    public void testExtractAndStripUrlSecretsCleansUrlWithoutDanglingDelimiters() {
        SecretMasker.SanitizedUrlResult res1 = SecretMasker.extractAndStripUrlSecrets(
            "jdbc:mysql://root:pass123@localhost:3306/demo?password=urlPass&useSSL=false"
        );
        assertTrue(res1.hadSecrets());
        assertEquals("root", res1.extractedUsername());
        assertEquals("pass123", res1.extractedPassword());
        assertEquals("jdbc:mysql://localhost:3306/demo?useSSL=false", res1.sanitizedUrl());

        SecretMasker.SanitizedUrlResult res2 = SecretMasker.extractAndStripUrlSecrets(
            "jdbc:postgresql://db.internal:5432/orders?password=pgSecret"
        );
        assertTrue(res2.hadSecrets());
        assertEquals("pgSecret", res2.extractedPassword());
        assertEquals("jdbc:postgresql://db.internal:5432/orders", res2.sanitizedUrl());

        SecretMasker.SanitizedUrlResult clean = SecretMasker.extractAndStripUrlSecrets(
            "jdbc:mysql://localhost:3306/demo?useUnicode=true"
        );
        assertFalse(clean.hadSecrets());
        assertNull(clean.extractedPassword());
        assertEquals("jdbc:mysql://localhost:3306/demo?useUnicode=true", clean.sanitizedUrl());
    }

    @Test
    public void testMaskExceptionMessageRedactsUrlsAndKnownRuntimeSecrets() {
        String rawError = "Access denied for jdbc:mysql://db:3306/app?password=InlinePwd using secret MyRuntimePass99! (passphrase=KeyPhrase88)";
        String masked = SecretMasker.maskExceptionMessage(rawError, List.of("MyRuntimePass99!", "KeyPhrase88"));

        assertFalse(masked.contains("InlinePwd"));
        assertFalse(masked.contains("MyRuntimePass99!"));
        assertFalse(masked.contains("KeyPhrase88"));
        assertTrue(masked.contains("password=******"));
        assertTrue(masked.contains("******"));
    }

    @Test
    public void testUrlParamEntryToStringMasksSensitiveKey() {
        UrlParamEntry sensitive = new UrlParamEntry("trustStorePassword", "changeit", true);
        assertFalse(sensitive.toString().contains("changeit"));
        assertTrue(sensitive.toString().contains(SecretMasker.MASK));

        UrlParamEntry normal = new UrlParamEntry("useUnicode", "true", true);
        assertEquals("useUnicode=true", normal.toString());
    }

    @Test
    public void testPersistedModelsContainZeroPlaintextSecretFields() {
        Class<?>[] persistedClasses = {
            MybatisXDataSourceState.class,
            MybatisXDataSourceConfig.class,
            SshTunnelConfig.class,
            NetworkProxyConfig.class
        };
        for (Class<?> cls : persistedClasses) {
            for (Field f : cls.getDeclaredFields()) {
                String lower = f.getName().toLowerCase(Locale.ROOT);
                // Storage policy fields like passwordStoragePolicy are metadata enums, not secrets
                if (lower.contains("policy")) {
                    continue;
                }
                assertFalse(
                    "Persisted XML class " + cls.getSimpleName() + " must NOT hold plaintext secret field: " + f.getName(),
                    lower.contains("password") || lower.contains("passphrase") || lower.contains("secret")
                );
            }
        }
    }

    @Test
    public void testSummaryForLogNeverLeaksInlineSecret() {
        MybatisXDataSourceConfig cfg = MybatisXDataSourceConfig.createDefault("prod", DbmsType.MYSQL);
        cfg.setUseCustomUrl(true);
        cfg.setCustomJdbcUrl("jdbc:mysql://10.1.1.1:3306/erp?password=ShouldNotAppear&useSSL=false");
        String logSummary = cfg.summaryForLog();
        assertFalse(logSummary.contains("ShouldNotAppear"));
        assertTrue(logSummary.contains("password=******"));
    }
}
