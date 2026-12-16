package com.baomidou.plugin.idea.mybatisx.generate.typemapping;

import org.junit.Assert;
import org.junit.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

public class TypeMappingEngineTest {
    private final TypeMappingEngine engine = new TypeMappingEngine();
    private final TypeMapping mysql = load("mysql.json");
    private final TypeMapping postgresql = load("postgresql.json");
    private final TypeMapping oracle = load("oracle.json");

    @Test
    public void mysqlIntegersFollowSignedAndUnsignedRange() {
        Assert.assertEquals("java.lang.Integer", javaType(mysql, "int(11)", false));
        Assert.assertEquals("java.lang.Integer", javaType(mysql, "int(11)", true));
        Assert.assertEquals("java.lang.Long", javaType(mysql, "int(11) unsigned", false));
        Assert.assertEquals("java.lang.Long", javaType(mysql, "unsigned int(11)", true));
        Assert.assertEquals("java.lang.Long", javaType(mysql, "int(11) unsigned zerofill", false));
        Assert.assertEquals("INTEGER", jdbcType(mysql, "int unsigned"));
        Assert.assertEquals("java.math.BigInteger", javaType(mysql, "serial", false));
        Assert.assertEquals("java.lang.Integer", javaType(mysql, "tinyint(1)", false));
    }

    @Test
    public void disabledRuleIsSkippedAndEnabledRuleMatches() {
        String json = """
            {
              "name": "EnabledTest",
              "rules": [
                { "type": "tinyint", "when": { "lengthMin": 1, "lengthMax": 1 }, "enabled": false, "java": "Boolean", "jdbcType": "TINYINT" },
                { "type": "tinyint", "java": "Integer", "jdbcType": "TINYINT" }
              ]
            }
            """;
        TypeMapping custom = TypeMappingLoader.parse(json).orElseThrow();
        Assert.assertEquals("java.lang.Integer", javaType(custom, "tinyint(1)", false));

        custom.rules.get(0).enabled = true;
        Assert.assertEquals("java.lang.Boolean", javaType(custom, "tinyint(1)", false));
        Assert.assertEquals("java.lang.Integer", javaType(custom, "tinyint(4)", false));
    }

    @Test
    public void mysqlDecimalUsesScaleAndPrecision() {
        Assert.assertEquals("java.lang.Long", javaType(mysql, "decimal(10,0)", false));
        Assert.assertEquals("java.math.BigDecimal", javaType(mysql, "decimal(10,2)", false));
        Assert.assertEquals("java.lang.Integer", javaType(mysql, "decimal(9,0)", false));
        Assert.assertEquals("java.math.BigDecimal", javaType(mysql, "decimal(19,0)", false));
    }

    @Test
    public void mysqlDatesFollowJsr310Switch() {
        Assert.assertEquals("java.time.LocalDate", javaType(mysql, "date", false));
        Assert.assertEquals("java.util.Date", javaType(mysql, "date", false, false));
        Assert.assertEquals("java.sql.Timestamp", javaType(mysql, "timestamp", false, false));
    }

    @Test
    public void postgresqlUsesItsOwnIntegerAndTimeNames() {
        Assert.assertEquals("java.lang.Integer", javaType(postgresql, "int4", false));
        Assert.assertEquals("java.time.LocalDateTime", javaType(postgresql, "timestamptz", false));
        Assert.assertEquals("java.time.LocalDateTime", javaType(postgresql, "timestamp without time zone", false));
        Assert.assertEquals("java.time.LocalTime", javaType(postgresql, "time with time zone", false));
        Assert.assertEquals("java.lang.String", javaType(postgresql, "bpchar(10)", false));
        Assert.assertEquals("java.lang.Float", javaType(postgresql, "float4", false));
        Assert.assertEquals("java.lang.Double", javaType(postgresql, "float", false));
        Assert.assertEquals("java.lang.Long", javaType(postgresql, "oid", false));
    }

    @Test
    public void oracleNumberAndDateIncludeTime() {
        Assert.assertEquals("java.lang.Long", javaType(oracle, "number(10,0)", false));
        Assert.assertEquals("java.math.BigDecimal", javaType(oracle, "integer", false));
        Assert.assertEquals("java.time.LocalDateTime", javaType(oracle, "date", false));
        Assert.assertEquals("TIMESTAMP", jdbcType(oracle, "date"));
    }

    @Test
    public void invalidJsonIsSkipped() {
        Assert.assertTrue(TypeMappingLoader.parse("{").isEmpty());
        Assert.assertTrue(TypeMappingLoader.parse("{\"name\":\"x\"}").isEmpty());
    }

    @Test
    public void leftClosedRightClosedRangesMatchBoundariesCorrectly() {
        String json = """
            {
              "name": "ClosedRangeTest",
              "rules": [
                { "type": "varchar", "when": { "lengthMin": 1, "lengthMax": 9 }, "java": "String", "jdbcType": "VARCHAR" },
                { "type": "varchar", "when": { "lengthMin": 10 }, "java": "Object", "jdbcType": "LONGVARCHAR" },
                { "type": "decimal", "when": { "scaleMin": 0, "scaleMax": 1, "precisionMin": 5, "precisionMax": 9 }, "java": "Integer", "jdbcType": "DECIMAL" },
                { "type": "decimal", "java": "BigDecimal", "jdbcType": "DECIMAL" }
              ]
            }
            """;
        TypeMapping mapping = TypeMappingLoader.parse(json).orElseThrow();
        // length in [1, 9]: 1 included, 9 included, 10 excluded (falls through to [10, +∞))
        Assert.assertEquals("java.lang.String", javaType(mapping, "varchar(1)", false));
        Assert.assertEquals("java.lang.String", javaType(mapping, "varchar(9)", false));
        Assert.assertEquals("Object", javaType(mapping, "varchar(10)", false));
        // scale in [0, 1] and precision in [5, 9]
        Assert.assertEquals("java.math.BigDecimal", javaType(mapping, "decimal(4,0)", false));
        Assert.assertEquals("java.lang.Integer", javaType(mapping, "decimal(5,0)", false));
        Assert.assertEquals("java.lang.Integer", javaType(mapping, "decimal(9,1)", false));
        Assert.assertEquals("java.math.BigDecimal", javaType(mapping, "decimal(9,2)", false));
        Assert.assertEquals("java.math.BigDecimal", javaType(mapping, "decimal(10,0)", false));
    }

    @Test
    public void legacyWhenFieldsRemainCompatible() {
        String json = """
            {
              "name": "LegacyTest",
              "rules": [
                { "type": "tinyint", "when": { "length": 1 }, "java": "Boolean", "jdbcType": "TINYINT" },
                { "type": "decimal", "when": { "scale": 0, "precisionMax": 9 }, "java": "Integer", "jdbcType": "DECIMAL" },
                { "type": "decimal", "java": "BigDecimal", "jdbcType": "DECIMAL" }
              ]
            }
            """;
        TypeMapping mapping = TypeMappingLoader.parse(json).orElseThrow();
        Assert.assertEquals("java.lang.Boolean", javaType(mapping, "tinyint(1)", false));
        Assert.assertEquals("java.lang.Integer", javaType(mapping, "decimal(9,0)", false));
        Assert.assertEquals("java.math.BigDecimal", javaType(mapping, "decimal(10,0)", false));
    }

    @Test
    public void matchDetailReportsMatchedRuleIndexInOrder() {
        var first = engine.matchDetail(mysql, "decimal(10,2)", null, null, false, true).orElseThrow();
        var second = engine.matchDetail(mysql, "decimal(9,0)", null, null, false, true).orElseThrow();
        var third = engine.matchDetail(mysql, "decimal(10,0)", null, null, false, true).orElseThrow();
        Assert.assertTrue(first.ruleIndex() < second.ruleIndex());
        Assert.assertTrue(second.ruleIndex() < third.ruleIndex());
        Assert.assertEquals("java.math.BigDecimal", first.mapped().javaType());
        Assert.assertEquals("java.lang.Integer", second.mapped().javaType());
        Assert.assertEquals("java.lang.Long", third.mapped().javaType());
    }

    @Test
    public void bundledCatalogIdentifiesAndReadsBuiltinTemplates() {
        Assert.assertTrue(TypeMappingCatalog.isBundled("mysql.json"));
        Assert.assertTrue(TypeMappingCatalog.isBundled("postgresql.json"));
        Assert.assertTrue(TypeMappingCatalog.isBundled("oracle.json"));
        Assert.assertFalse(TypeMappingCatalog.isBundled("custom.json"));
        Assert.assertFalse(TypeMappingCatalog.isBundled(null));

        TypeMapping bundledMysql = TypeMappingCatalog.readBundled("mysql.json").orElseThrow();
        Assert.assertEquals("java.lang.Integer", javaType(bundledMysql, "tinyint(1)", false));
        Assert.assertTrue(TypeMappingCatalog.readBundled("custom.json").isEmpty());
    }

    @Test
    public void selectionRemembersFileAndFallsBackToMysql() {
        List<TypeMappingOption> options = List.of(
            new TypeMappingOption("oracle.json", "Oracle"),
            new TypeMappingOption("mysql.json", "MySQL"),
            new TypeMappingOption("custom.json", "Custom")
        );
        Assert.assertEquals("mysql.json", TypeMappingSelection.choose(options, null).getFileName());
        Assert.assertEquals("custom.json", TypeMappingSelection.choose(options, "custom.json").getFileName());
        Assert.assertEquals("mysql.json", TypeMappingSelection.choose(options, "missing.json").getFileName());
        Assert.assertEquals("oracle.json", TypeMappingSelection.choose(
            List.of(new TypeMappingOption("oracle.json", "Oracle")), "missing.json").getFileName());
    }

    private String javaType(TypeMapping mapping, String rawType, boolean nullable) {
        return javaType(mapping, rawType, nullable, true);
    }

    private String javaType(TypeMapping mapping, String rawType, boolean nullable, boolean jsr310) {
        return engine.match(mapping, rawType, null, null, nullable, jsr310)
            .orElseThrow(() -> new AssertionError(rawType))
            .javaType();
    }

    private String jdbcType(TypeMapping mapping, String rawType) {
        return engine.match(mapping, rawType, null, null, false, true)
            .orElseThrow(() -> new AssertionError(rawType))
            .jdbcType();
    }

    private static TypeMapping load(String fileName) {
        String path = "/extensions/type-mapping/" + fileName;
        try (InputStream input = TypeMappingEngineTest.class.getResourceAsStream(path)) {
            if (input == null) {
                throw new IllegalStateException("缺少映射文件: " + path);
            }
            String json = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            return TypeMappingLoader.parse(json).orElseThrow(() -> new IllegalStateException("无法解析: " + fileName));
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
