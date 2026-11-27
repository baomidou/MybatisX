package com.baomidou.plugin.idea.mybatisx.format;

import com.baomidou.plugin.idea.mybatisx.format.config.CustomDialectConfig;
import com.baomidou.plugin.idea.mybatisx.format.dialect.DialectRegistry;
import com.baomidou.plugin.idea.mybatisx.format.dialect.QuotePair;
import com.baomidou.plugin.idea.mybatisx.format.dialect.SqlDialect;
import org.junit.Test;

import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class DialectRegistryTest {

    @Test
    public void testBuiltInMainstreamDialectsAndAliases() {
        DialectRegistry registry = new DialectRegistry();

        SqlDialect mysql = registry.resolve("mysql");
        assertEquals("mysql", mysql.getName());
        assertFalse(mysql.isFallbackUsed());
        assertEquals(QuotePair.BACKTICK, mysql.getPrimaryIdentifierQuote());
        assertTrue(mysql.isCompoundKeyword("ON DUPLICATE KEY UPDATE"));
        assertTrue(mysql.isFunction("IFNULL"));

        SqlDialect pg = registry.resolve("postgres");
        assertEquals("postgresql", pg.getName());
        assertTrue(pg.isSupportsDollarQuotedStrings());
        assertTrue(pg.isKeyword("ILIKE"));
        assertTrue(pg.isFunction("JSONB_BUILD_OBJECT"));

        SqlDialect mssql = registry.resolve("sqlserver");
        assertEquals(QuotePair.BRACKETS, mssql.getPrimaryIdentifierQuote());
        assertTrue(mssql.isKeyword("TOP"));
        assertTrue(mssql.isCompoundKeyword("CROSS APPLY"));

        SqlDialect oracle = registry.resolve("Oracle");
        assertTrue(oracle.isCompoundKeyword("CONNECT BY"));
        assertTrue(oracle.isFunction("NVL"));
        assertTrue(oracle.isDataType("VARCHAR2"));

        assertTrue(registry.resolve("sqlite").isKeyword("WITHOUT"));
        assertTrue(registry.resolve("bigquery").isKeyword("QUALIFY"));
        assertTrue(registry.resolve("snowflake").isFunction("OBJECT_CONSTRUCT"));
    }

    @Test
    public void testUnknownDialectFallsBackToAnsiGracefully() {
        DialectRegistry registry = new DialectRegistry();
        SqlDialect unknown = registry.resolve("kingbase_v9_unknown");

        assertEquals("ansi", unknown.getName());
        assertEquals("kingbase_v9_unknown", unknown.getRequestedName());
        assertTrue(unknown.isFallbackUsed());
        assertNotNull(unknown.getFallbackWarning());
        assertTrue(unknown.getFallbackWarning().contains("kingbase_v9_unknown"));
        assertTrue(unknown.isKeyword("SELECT"));
    }

    @Test
    public void testCustomDialectMultiLevelInheritanceAndIncrementalExtension() {
        CustomDialectConfig level1 = new CustomDialectConfig()
            .setExtendsDialect("postgresql")
            .setExtraKeywords(List.of("DISTRIBUTE BY", "COMPRESS"))
            .setExtraFunctions(List.of("GAUSS_HASH"))
            .setIdentifierQuote("\"")
            .setStringQuote("'");

        CustomDialectConfig level2 = new CustomDialectConfig()
            .setExtendsDialect("gaussdb")
            .setExtraKeywords(List.of("CUSTOM AUDIT"))
            .setExtraFunctions(List.of("AUDIT_MASK"))
            .setIdentifierQuote("`");

        DialectRegistry registry = new DialectRegistry(Map.of(
            "gaussdb", level1,
            "gaussdb_sec", level2
        ));

        SqlDialect resolved = registry.resolve("gaussdb_sec");
        assertFalse(resolved.isFallbackUsed());
        // Inherited from postgresql
        assertTrue(resolved.isKeyword("ILIKE"));
        assertTrue(resolved.isSupportsDollarQuotedStrings());
        // Inherited from gaussdb
        assertTrue(resolved.isCompoundKeyword("DISTRIBUTE BY"));
        assertTrue(resolved.isFunction("GAUSS_HASH"));
        // Extended on gaussdb_sec
        assertTrue(resolved.isCompoundKeyword("CUSTOM AUDIT"));
        assertTrue(resolved.isFunction("AUDIT_MASK"));
        assertEquals(QuotePair.BACKTICK, resolved.getPrimaryIdentifierQuote());
    }

    @Test
    public void testCircularDialectInheritanceProtection() {
        CustomDialectConfig a = new CustomDialectConfig().setExtendsDialect("dialect_b");
        CustomDialectConfig b = new CustomDialectConfig().setExtendsDialect("dialect_a");
        DialectRegistry registry = new DialectRegistry(Map.of(
            "dialect_a", a,
            "dialect_b", b
        ));

        SqlDialect resolved = registry.resolve("dialect_a");
        assertTrue(resolved.isFallbackUsed());
        assertNotNull(resolved.getFallbackWarning());
        assertTrue(resolved.getFallbackWarning().contains("Circular"));
    }
}
