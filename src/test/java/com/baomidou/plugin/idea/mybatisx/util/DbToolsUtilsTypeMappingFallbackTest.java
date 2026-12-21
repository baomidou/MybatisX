package com.baomidou.plugin.idea.mybatisx.util;

import com.baomidou.plugin.idea.mybatisx.generate.typemapping.TypeMappingOption;
import com.baomidou.plugin.idea.mybatisx.generate.typemapping.TypeMappingSelection;
import org.junit.Assert;
import org.junit.Test;

import java.sql.Types;
import java.util.List;

public class DbToolsUtilsTypeMappingFallbackTest {

    @Test
    public void shouldMapPostgresAndModernTypesWithoutFallingBackToObject() {
        Assert.assertEquals(Types.SMALLINT, DbToolsUtils.convertTypeNameToJdbcType("int2", "PostgreSQL"));
        Assert.assertEquals(Types.INTEGER, DbToolsUtils.convertTypeNameToJdbcType("int4", "PostgreSQL"));
        Assert.assertEquals(Types.INTEGER, DbToolsUtils.convertTypeNameToJdbcType("serial", "PostgreSQL"));
        Assert.assertEquals(Types.BIGINT, DbToolsUtils.convertTypeNameToJdbcType("int8", "PostgreSQL"));
        Assert.assertEquals(Types.BIGINT, DbToolsUtils.convertTypeNameToJdbcType("bigserial", "PostgreSQL"));
        Assert.assertEquals(Types.BIGINT, DbToolsUtils.convertTypeNameToJdbcType("oid", "PostgreSQL"));
        Assert.assertEquals(Types.REAL, DbToolsUtils.convertTypeNameToJdbcType("float4", "PostgreSQL"));
        Assert.assertEquals(Types.DOUBLE, DbToolsUtils.convertTypeNameToJdbcType("float8", "PostgreSQL"));
        Assert.assertEquals(Types.CHAR, DbToolsUtils.convertTypeNameToJdbcType("bpchar", "PostgreSQL"));
        Assert.assertEquals(Types.TIMESTAMP, DbToolsUtils.convertTypeNameToJdbcType("timestamptz", "PostgreSQL"));
        Assert.assertEquals(Types.VARCHAR, DbToolsUtils.convertTypeNameToJdbcType("jsonb", "PostgreSQL"));
        Assert.assertEquals(Types.VARCHAR, DbToolsUtils.convertTypeNameToJdbcType("uuid", "PostgreSQL"));
        Assert.assertEquals(Types.LONGVARBINARY, DbToolsUtils.convertTypeNameToJdbcType("bytea", "PostgreSQL"));
    }

    @Test
    public void shouldExtractExtendedJdbcUrlsAndSafelyHandleNullTable() {
        Assert.assertEquals("", DbToolsUtils.extractDatabaseType(null));
        Assert.assertEquals("MySql", DbToolsUtils.extractDatabaseTypeFromUrl("jdbc:mariadb://localhost:3306/app"));
        Assert.assertEquals("PostgreSQL", DbToolsUtils.extractDatabaseTypeFromUrl("jdbc:kingbase8://localhost:54321/app"));
        Assert.assertEquals("Oracle", DbToolsUtils.extractDatabaseTypeFromUrl("jdbc:dm://localhost:5236/app"));
    }

    @Test
    public void shouldSelectTypeMappingMatchingDatabaseDialectWhenUnset() {
        List<TypeMappingOption> options = List.of(
            new TypeMappingOption("mysql.json", "MySQL"),
            new TypeMappingOption("postgresql.json", "PostgreSQL"),
            new TypeMappingOption("oracle.json", "Oracle")
        );
        Assert.assertEquals("postgresql.json", TypeMappingSelection.choose(options, null, "PostgreSQL").getFileName());
        Assert.assertEquals("oracle.json", TypeMappingSelection.choose(options, "", "Oracle").getFileName());
        Assert.assertEquals("mysql.json", TypeMappingSelection.choose(options, "mysql.json", "PostgreSQL").getFileName());
    }
}
