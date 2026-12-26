package com.baomidou.plugin.idea.mybatisx.datasource;

import com.baomidou.plugin.idea.mybatisx.datasource.model.DbmsType;
import com.baomidou.plugin.idea.mybatisx.datasource.model.JdbcUrlComposer;
import com.baomidou.plugin.idea.mybatisx.datasource.model.MybatisXDataSourceConfig;
import com.baomidou.plugin.idea.mybatisx.datasource.model.UrlParamEntry;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Unit tests for JDBC URL composition, global/per-datasource default URL parameter merging,
 * and SSH/proxy host:port rewriting across multiple database dialects.
 */
public class JdbcUrlComposerTest {

    @Test
    public void testMysqlComposesAndMergesGlobalAndPerDataSourceParams() {
        MybatisXDataSourceConfig cfg = MybatisXDataSourceConfig.createDefault("dev-mysql", DbmsType.MYSQL);
        cfg.setHost("10.0.1.50");
        cfg.setPort(3306);
        cfg.setDatabase("ftw_db");
        cfg.setApplyDefaultUrlParams(true);
        cfg.setUrlParams(List.of(
            new UrlParamEntry("serverTimezone", "UTC", true),        // override global default
            new UrlParamEntry("useSSL", "false", false),             // suppress global default
            new UrlParamEntry("rewriteBatchedStatements", "true", true) // append new param
        ));

        List<UrlParamEntry> globalDefaults = List.of(
            new UrlParamEntry("useUnicode", "true", true),
            new UrlParamEntry("serverTimezone", "Asia/Shanghai", true),
            new UrlParamEntry("useSSL", "false", true)
        );

        String url = JdbcUrlComposer.composeEffectiveUrl(cfg, globalDefaults);
        assertEquals(
            "jdbc:mysql://10.0.1.50:3306/ftw_db?useUnicode=true&serverTimezone=UTC&rewriteBatchedStatements=true",
            url
        );
    }

    @Test
    public void testInlineCustomUrlParamsTakeHighestPrecedenceWithoutDuplication() {
        MybatisXDataSourceConfig cfg = MybatisXDataSourceConfig.createDefault("custom-mysql", DbmsType.MYSQL);
        cfg.setUseCustomUrl(true);
        cfg.setCustomJdbcUrl("jdbc:mysql://10.0.2.10:3306/app?serverTimezone=GMT%2B8&zeroDateTimeBehavior=CONVERT_TO_NULL");
        cfg.setApplyDefaultUrlParams(true);

        List<UrlParamEntry> globalDefaults = List.of(
            new UrlParamEntry("useUnicode", "true", true),
            new UrlParamEntry("serverTimezone", "Asia/Shanghai", true)
        );

        String url = JdbcUrlComposer.composeEffectiveUrl(cfg, globalDefaults);
        assertTrue(url.contains("useUnicode=true"));
        assertTrue(url.contains("serverTimezone=GMT%2B8"));
        assertFalse(url.contains("Asia/Shanghai"));
        assertTrue(url.contains("zeroDateTimeBehavior=CONVERT_TO_NULL"));
    }

    @Test
    public void testSqlServerAndOracleAndDb2UrlFormatting() {
        MybatisXDataSourceConfig mssql = MybatisXDataSourceConfig.createDefault("ms", DbmsType.SQLSERVER);
        mssql.setHost("sql.corp.local");
        mssql.setPort(1433);
        mssql.setDatabase("erp");
        String mssqlUrl = JdbcUrlComposer.composeEffectiveUrl(mssql, List.of(
            new UrlParamEntry("encrypt", "true", true),
            new UrlParamEntry("trustServerCertificate", "true", true)
        ));
        assertEquals("jdbc:sqlserver://sql.corp.local:1433;databaseName=erp;encrypt=true;trustServerCertificate=true", mssqlUrl);

        MybatisXDataSourceConfig oracleSvc = MybatisXDataSourceConfig.createDefault("ora1", DbmsType.ORACLE);
        oracleSvc.setHost("ora.corp.local");
        oracleSvc.setPort(1521);
        oracleSvc.setDatabase("ORCLPDB1");
        oracleSvc.setOracleConnectionMode(MybatisXDataSourceConfig.ORACLE_MODE_SERVICE);
        oracleSvc.setApplyDefaultUrlParams(false);
        assertEquals("jdbc:oracle:thin:@//ora.corp.local:1521/ORCLPDB1", JdbcUrlComposer.composeEffectiveUrl(oracleSvc, List.of()));

        MybatisXDataSourceConfig oracleSid = oracleSvc.copy();
        oracleSid.setOracleConnectionMode(MybatisXDataSourceConfig.ORACLE_MODE_SID);
        assertEquals("jdbc:oracle:thin:@ora.corp.local:1521:ORCLPDB1", JdbcUrlComposer.composeEffectiveUrl(oracleSid, List.of()));

        MybatisXDataSourceConfig db2 = MybatisXDataSourceConfig.createDefault("db2", DbmsType.DB2);
        db2.setHost("db2.corp.local");
        db2.setPort(50000);
        db2.setDatabase("SAMPLE");
        String db2Url = JdbcUrlComposer.composeEffectiveUrl(db2, List.of(new UrlParamEntry("currentSchema", "APP", true)));
        assertEquals("jdbc:db2://db2.corp.local:50000/SAMPLE:currentSchema=APP;", db2Url);
    }

    @Test
    public void testRewriteHostPortPreservesAllProtocolsAndParameters() {
        assertEquals(
            "jdbc:mysql://127.0.0.1:54321/ftw_db?useSSL=false&serverTimezone=UTC",
            JdbcUrlComposer.rewriteHostPort("jdbc:mysql://10.0.1.50:3306/ftw_db?useSSL=false&serverTimezone=UTC", "127.0.0.1", 54321)
        );
        assertEquals(
            "jdbc:postgresql://127.0.0.1:41234/mydb?currentSchema=public",
            JdbcUrlComposer.rewriteHostPort("jdbc:postgresql://pg.internal/mydb?currentSchema=public", "127.0.0.1", 41234)
        );
        assertEquals(
            "jdbc:oracle:thin:@//127.0.0.1:45555/ORCLPDB1?oracle.net.CONNECT_TIMEOUT=10000",
            JdbcUrlComposer.rewriteHostPort("jdbc:oracle:thin:@//10.20.30.40:1521/ORCLPDB1?oracle.net.CONNECT_TIMEOUT=10000", "127.0.0.1", 45555)
        );
        assertEquals(
            "jdbc:oracle:thin:@127.0.0.1:45556:XE",
            JdbcUrlComposer.rewriteHostPort("jdbc:oracle:thin:@10.20.30.40:1521:XE", "127.0.0.1", 45556)
        );
        assertEquals(
            "jdbc:sqlserver://127.0.0.1:46666;databaseName=erp;encrypt=true",
            JdbcUrlComposer.rewriteHostPort("jdbc:sqlserver://10.1.2.3:1433;databaseName=erp;encrypt=true", "127.0.0.1", 46666)
        );
        assertEquals(
            "jdbc:dm://127.0.0.1:47777/SYSDBA?useUnicode=true",
            JdbcUrlComposer.rewriteHostPort("jdbc:dm://[fe80::1]:5236/SYSDBA?useUnicode=true", "127.0.0.1", 47777)
        );
    }

    @Test
    public void testResolveTargetHostPortFromStructuredAndCustomUrls() {
        MybatisXDataSourceConfig structured = MybatisXDataSourceConfig.createDefault("s", DbmsType.POSTGRESQL);
        structured.setHost("192.168.10.20");
        structured.setPort(5432);
        JdbcUrlComposer.HostPort hp1 = JdbcUrlComposer.resolveTargetHostPort(structured);
        assertNotNull(hp1);
        assertEquals("192.168.10.20", hp1.host());
        assertEquals(5432, hp1.port());

        MybatisXDataSourceConfig custom = MybatisXDataSourceConfig.createDefault("c", DbmsType.CUSTOM);
        custom.setUseCustomUrl(true);
        custom.setCustomJdbcUrl("jdbc:mysql://db.prod.internal:3307/shop?useSSL=true");
        JdbcUrlComposer.HostPort hp2 = JdbcUrlComposer.resolveTargetHostPort(custom);
        assertNotNull(hp2);
        assertEquals("db.prod.internal", hp2.host());
        assertEquals(3307, hp2.port());
    }
}
