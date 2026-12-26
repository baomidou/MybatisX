package com.baomidou.plugin.idea.mybatisx.sqlconvert;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlSchemaSwitchPlanner;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class SqlSchemaSwitchPlannerTest {

    @Test
    public void testMysqlAndCompatibleDialectsUseBacktickUseStatement() {
        assertEquals(
            List.of("USE `test_f1_ftw`"),
            SqlSchemaSwitchPlanner.buildSwitchStatements("mysql", "test_f1_ftw", null, null)
        );
        assertEquals(
            List.of("USE `test_f1_ftw`"),
            SqlSchemaSwitchPlanner.buildSwitchStatements("mysql", "test_f1_ftw", "test_f1_ftw", null)
        );
        assertEquals(
            List.of("USE `my-db`"),
            SqlSchemaSwitchPlanner.buildSwitchStatements("mariadb", "my-db", null, null)
        );
        assertEquals(
            List.of("USE `analytics`"),
            SqlSchemaSwitchPlanner.buildSwitchStatements("clickhouse", "analytics", null, null)
        );
        assertEquals(
            List.of("USE `dw_prod`"),
            SqlSchemaSwitchPlanner.buildSwitchStatements("doris", "dw_prod", null, null)
        );
        assertEquals(
            List.of("USE `db``weird`"),
            SqlSchemaSwitchPlanner.buildSwitchStatements("mysql", "db`weird", null, null)
        );
    }

    @Test
    public void testSqlServerUsesBracketedCatalogName() {
        assertEquals(
            List.of("USE [sales_db]"),
            SqlSchemaSwitchPlanner.buildSwitchStatements("sqlserver", "sales_db.dbo", "dbo", "sales_db")
        );
        assertEquals(
            List.of("USE [sales_db]"),
            SqlSchemaSwitchPlanner.buildSwitchStatements("sqlserver", "sales_db.dbo", null, null)
        );
        assertEquals(
            List.of("USE [sales]]db]"),
            SqlSchemaSwitchPlanner.buildSwitchStatements("mssql", "sales]db", null, null)
        );
    }

    @Test
    public void testPostgresOracleDb2H2AndSnowflake() {
        assertEquals(
            List.of("SET search_path TO \"app_schema\""),
            SqlSchemaSwitchPlanner.buildSwitchStatements("postgresql", "mydb.app_schema", "app_schema", "mydb")
        );
        assertEquals(
            List.of("SET search_path TO \"public\""),
            SqlSchemaSwitchPlanner.buildSwitchStatements("postgresql", "public", null, null)
        );
        assertEquals(
            List.of("ALTER SESSION SET CURRENT_SCHEMA = \"ERP_USER\""),
            SqlSchemaSwitchPlanner.buildSwitchStatements("oracle", "ERP_USER", null, null)
        );
        assertEquals(
            List.of("ALTER SESSION SET CURRENT_SCHEMA = \"DM_APP\""),
            SqlSchemaSwitchPlanner.buildSwitchStatements("dm", "DM_APP", null, null)
        );
        assertEquals(
            List.of("SET CURRENT SCHEMA = \"DB2INST1\""),
            SqlSchemaSwitchPlanner.buildSwitchStatements("db2", "DB2INST1", null, null)
        );
        assertEquals(
            List.of("SET SCHEMA \"PUBLIC\""),
            SqlSchemaSwitchPlanner.buildSwitchStatements("h2", "PUBLIC", null, null)
        );
        assertEquals(
            List.of("USE DATABASE \"ANALYTICS\"", "USE SCHEMA \"PUBLIC\""),
            SqlSchemaSwitchPlanner.buildSwitchStatements("snowflake", "ANALYTICS.PUBLIC", "PUBLIC", "ANALYTICS")
        );
    }

    @Test
    public void testBlankSchemaOrUnsupportedDialectsReturnEmpty() {
        assertTrue(SqlSchemaSwitchPlanner.buildSwitchStatements("mysql", null, null, null).isEmpty());
        assertTrue(SqlSchemaSwitchPlanner.buildSwitchStatements("mysql", "   ", null, null).isEmpty());
        assertTrue(SqlSchemaSwitchPlanner.buildSwitchStatements("sqlite", "main", null, null).isEmpty());
        assertTrue(SqlSchemaSwitchPlanner.buildSwitchStatements("redis", "0", null, null).isEmpty());
        assertTrue(SqlSchemaSwitchPlanner.buildSwitchStatements(null, "test_f1_ftw", null, null).isEmpty());
    }
}
