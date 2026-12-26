package com.baomidou.plugin.idea.mybatisx.format.dialect;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/**
 * Unit tests for {@link DbVersion}.
 */
public class DbVersionTest {

    @Test
    public void parsesMysqlPostgresqlAndOracleProductVersions() {
        assertEquals(new DbVersion(5, 7, 44), DbVersion.parse("5.7.44-log"));
        assertEquals(new DbVersion(8, 0, 36), DbVersion.parse("8.0.36-0ubuntu0.22.04.1"));
        assertEquals(new DbVersion(8, 4, 2), DbVersion.parse("8.4.2-LTS"));
        assertEquals(new DbVersion(9, 0, 1), DbVersion.parse("9.0.1"));
        assertEquals(new DbVersion(10, 11, 6), DbVersion.parse("10.11.6-MariaDB"));
        assertEquals(new DbVersion(5, 7, 25), DbVersion.parse("5.7.25-TiDB-v7.5.0"));

        assertEquals(new DbVersion(16, 2, 0), DbVersion.parse("16.2 (Debian 16.2-1.pgdg120+2)"));
        assertEquals(new DbVersion(15, 6, 0), DbVersion.parse("PostgreSQL 15.6 on x86_64-pc-linux-gnu"));
        assertEquals(new DbVersion(9, 5, 25), DbVersion.parse("9.5.25"));

        assertEquals(
            new DbVersion(19, 3, 0),
            DbVersion.parse("Oracle Database 19c Enterprise Edition Release 19.3.0.0.0 - Production")
        );
        assertEquals(
            new DbVersion(12, 2, 0),
            DbVersion.parse("Oracle Database 12c Enterprise Edition Release 12.2.0.1.0 - 64bit Production")
        );
        assertEquals(
            new DbVersion(11, 2, 0),
            DbVersion.parse("Oracle Database 11g Enterprise Edition Release 11.2.0.4.0 - 64bit Production")
        );
        assertEquals(
            new DbVersion(23, 0, 0),
            DbVersion.parse("Oracle Database 23ai Free Release 23.0.0.0.0 - Develop, Learn, and Run for Free")
        );
    }

    @Test
    public void parsesAndValidatesManualUserInputs() {
        assertEquals(new DbVersion(8, 0, 0), DbVersion.parseUserInput("8.0"));
        assertEquals(new DbVersion(8, 0, 21), DbVersion.parseUserInput("8.0.21"));
        assertEquals(new DbVersion(16, 0, 0), DbVersion.parseUserInput("16"));
        assertEquals(new DbVersion(19, 0, 0), DbVersion.parseUserInput("19c"));
        assertEquals(new DbVersion(11, 0, 0), DbVersion.parseUserInput("11g"));
        assertEquals(new DbVersion(23, 0, 0), DbVersion.parseUserInput("23ai"));
        assertEquals(new DbVersion(8, 4, 0), DbVersion.parseUserInput("v8.4"));

        assertTrue(DbVersion.isValidUserInput(""));
        assertTrue(DbVersion.isValidUserInput("   "));
        assertTrue(DbVersion.isValidUserInput("5.7"));
        assertTrue(DbVersion.isValidUserInput("19c"));
        assertTrue(DbVersion.isValidUserInput("23ai"));

        assertFalse(DbVersion.isValidUserInput("abc"));
        assertFalse(DbVersion.isValidUserInput("0.0"));
        assertFalse(DbVersion.isValidUserInput("mysql 8.0"));
    }

    @Test
    public void rejectsUninitializedZeroAndEmptyVersions() {
        assertNull(DbVersion.parse(null));
        assertNull(DbVersion.parse(""));
        assertNull(DbVersion.parse("0"));
        assertNull(DbVersion.parse("0.0"));
        assertNull(DbVersion.parse("0.0.0"));
        assertNull(DbVersion.parse("unknown"));
    }

    @Test
    public void comparesAndFormatsVersionsAccurately() {
        DbVersion v56 = DbVersion.parse("5.6");
        DbVersion v57 = DbVersion.parse("5.7");
        DbVersion v5722 = DbVersion.parse("5.7.22");
        DbVersion v80 = DbVersion.parse("8.0");
        DbVersion v8021 = DbVersion.parse("8.0.21");

        assertNotNull(v56);
        assertNotNull(v57);
        assertNotNull(v5722);
        assertNotNull(v80);
        assertNotNull(v8021);

        assertFalse(v56.isAtLeast(v57));
        assertTrue(v57.isAtLeast(v57));
        assertFalse(v57.isAtLeast(v5722));
        assertTrue(v5722.isAtLeast(v57));
        assertTrue(v80.isAtLeast(v5722));
        assertFalse(v80.isAtLeast(v8021));
        assertTrue(v8021.isAtLeast(v80));

        assertEquals("5.7", v57.toShortString());
        assertEquals("5.7.22", v5722.toShortString());
        assertEquals("8.0", v80.toShortString());
        assertEquals("8.0.21", v8021.toShortString());
    }
}
