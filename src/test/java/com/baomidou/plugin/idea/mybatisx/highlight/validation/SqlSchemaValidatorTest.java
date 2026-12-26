package com.baomidou.plugin.idea.mybatisx.highlight.validation;

import com.baomidou.plugin.idea.mybatisx.format.dialect.BuiltInDialects;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.SqlSchemaIssue.Kind;
import com.baomidou.plugin.idea.mybatisx.highlight.validation.SqlSyntaxValidator.ValidationResult;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.Test;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SqlSchemaValidatorTest {

    private static SqlSchemaMetadata buildSampleSchema() {
        Map<String, Map<String, List<String>>> db = new LinkedHashMap<>();
        Map<String, List<String>> mainSchema = new LinkedHashMap<>();
        mainSchema.put("t_sku", List.of("id", "sku_code", "sku_name", "spu_name", "style_no", "barcode", "sku_spec", "sku_url"));
        mainSchema.put("ftw_factory_location", List.of("id", "factory_no", "factory_name", "workshop_no", "workshop_name", "location_no", "location_name"));
        mainSchema.put("mrc_material_pos", List.of("id", "sku_code", "last_location_no", "last_location_name"));
        mainSchema.put("mrc_tag_position", List.of("id", "sku_code", "location_no", "avail_qty", "frozen_qty"));
        mainSchema.put("t_user", List.of("id", "user_name", "age", "status", "dept_id", "created_at"));
        mainSchema.put("t_order", List.of("id", "user_id", "amount", "status"));
        db.put("main_db", mainSchema);

        Map<String, List<String>> auditSchema = new LinkedHashMap<>();
        auditSchema.put("t_audit_log", List.of("id", "action", "operator_id"));
        db.put("audit_db", auditSchema);

        return new SqlSchemaMetadata() {
            @Override
            public boolean hasLoadedTables() {
                return true;
            }

            @Override
            public @NotNull TableLookup lookupTable(@Nullable String explicitSchema, @NotNull String tableName) {
                String schemaKey = (explicitSchema == null || explicitSchema.isBlank())
                    ? "main_db"
                    : explicitSchema.trim().toLowerCase(Locale.ROOT);
                Map<String, List<String>> tables = db.get(schemaKey);
                if (tables == null) {
                    return TableLookup.UNKNOWN;
                }
                return tables.containsKey(tableName.trim().toLowerCase(Locale.ROOT))
                    ? TableLookup.EXISTS
                    : TableLookup.NOT_FOUND;
            }

            @Override
            public @Nullable Collection<String> getTableColumns(@Nullable String explicitSchema, @NotNull String tableName) {
                String schemaKey = (explicitSchema == null || explicitSchema.isBlank())
                    ? "main_db"
                    : explicitSchema.trim().toLowerCase(Locale.ROOT);
                Map<String, List<String>> tables = db.get(schemaKey);
                if (tables == null) {
                    return null;
                }
                return tables.get(tableName.trim().toLowerCase(Locale.ROOT));
            }

            @Override
            public @NotNull Collection<String> getAvailableTableNames(@Nullable String explicitSchema) {
                String schemaKey = (explicitSchema == null || explicitSchema.isBlank())
                    ? "main_db"
                    : explicitSchema.trim().toLowerCase(Locale.ROOT);
                Map<String, List<String>> tables = db.get(schemaKey);
                return tables != null ? tables.keySet() : List.of();
            }
        };
    }

    @Test
    public void acceptsComplexRealWorldMybatisQueryWithFunctionsEntitiesAndOrderByAliases() {
        String xmlBody = """
            SELECT
                s.sku_code AS skuCode,
                s.sku_name AS skuName,
                fl.factory_no AS factoryNo,
                IFNULL(fl.factory_name, '工厂') AS factoryName,
                IFNULL(NULLIF(mat.last_location_no, ''), fl.location_no) AS locationCode,
                TRIM(CONCAT_WS(' · ',
                    NULLIF(fl.workshop_name, ''),
                    NULLIF(IFNULL(NULLIF(mat.last_location_no, ''), fl.location_no), '')
                )) AS fullLocationPath,
                IFNULL(SUM(tp.avail_qty + tp.frozen_qty), 0) AS stock,
                IFNULL(SUM(CASE WHEN tp.avail_qty &gt; 0 THEN 1 ELSE 0 END), 0) AS availCount
            FROM t_sku s
            LEFT JOIN mrc_tag_position tp ON tp.sku_code = s.sku_code
            LEFT JOIN ftw_factory_location fl ON fl.location_no = tp.location_no
            LEFT JOIN mrc_material_pos mat ON mat.sku_code = s.sku_code
            <where>
                <if test="factoryNo != null">
                    AND fl.factory_no = #{factoryNo}
                </if>
                <if test="minQty != null">
                    AND tp.avail_qty &gt;= #{minQty}
                </if>
            </where>
            GROUP BY s.sku_code, s.sku_name, fl.factory_no, fl.factory_name, fl.workshop_name, fl.location_no, mat.last_location_no
            ORDER BY stock DESC, locationCode ASC
            """;

        ValidationResult result = SqlSyntaxValidator.validateMybatisXmlStatementWithSchema(
            xmlBody, BuiltInDialects.find("mysql"), null, buildSampleSchema()
        );
        assertTrue("Expected zero syntax errors, got: " + result.syntaxErrors(), result.syntaxErrors().isEmpty());
        assertTrue("Expected zero schema issues, got: " + result.schemaIssues(), result.schemaIssues().isEmpty());
    }

    @Test
    public void detectsUnknownQualifiedAndUnqualifiedColumnsWithSuggestionsAndExactRanges() {
        String xmlBody = """
            SELECT s.sku_cod, s.sku_name
            FROM t_sku s
            WHERE s.barcod = #{barcode}
            """;

        ValidationResult result = SqlSyntaxValidator.validateMybatisXmlStatementWithSchema(
            xmlBody, BuiltInDialects.find("mysql"), null, buildSampleSchema()
        );
        assertTrue(result.syntaxErrors().isEmpty());
        assertEquals(2, result.schemaIssues().size());

        SqlSchemaIssue first = result.schemaIssues().get(0);
        assertEquals(Kind.UNKNOWN_COLUMN, first.kind());
        assertEquals("sku_cod", first.symbol());
        assertEquals("sku_code", first.suggestion());
        assertEquals("sku_cod", xmlBody.substring(first.startOffset(), first.endOffset()));

        SqlSchemaIssue second = result.schemaIssues().get(1);
        assertEquals(Kind.UNKNOWN_COLUMN, second.kind());
        assertEquals("barcod", second.symbol());
        assertEquals("barcode", second.suggestion());
        assertEquals("barcod", xmlBody.substring(second.startOffset(), second.endOffset()));

        String unqualified = "SELECT id, user_nmae FROM t_user WHERE age > 18";
        ValidationResult unqualRes = SqlSyntaxValidator.validateStatementWithSchema(
            unqualified, BuiltInDialects.find("mysql"), buildSampleSchema()
        );
        assertEquals(1, unqualRes.schemaIssues().size());
        SqlSchemaIssue unqualIssue = unqualRes.schemaIssues().get(0);
        assertEquals(Kind.UNKNOWN_COLUMN, unqualIssue.kind());
        assertEquals("user_nmae", unqualIssue.symbol());
        assertEquals("user_name", unqualIssue.suggestion());
        assertEquals("user_nmae", unqualified.substring(unqualIssue.startOffset(), unqualIssue.endOffset()));
    }

    @Test
    public void detectsUnknownTableWithoutCascadingColumnErrors() {
        String sql = "SELECT u.id, u.fake_col FROM t_usr u WHERE u.status = 1";
        ValidationResult result = SqlSyntaxValidator.validateStatementWithSchema(
            sql, BuiltInDialects.find("mysql"), buildSampleSchema()
        );
        assertTrue(result.syntaxErrors().isEmpty());
        assertEquals("Expected only UNKNOWN_TABLE without cascading column errors", 1, result.schemaIssues().size());
        SqlSchemaIssue issue = result.schemaIssues().get(0);
        assertEquals(Kind.UNKNOWN_TABLE, issue.kind());
        assertEquals("t_usr", issue.symbol());
        assertEquals("t_user", issue.suggestion());
        assertEquals("t_usr", sql.substring(issue.startOffset(), issue.endOffset()));
    }

    @Test
    public void detectsUnknownQualifierEvenWithoutDatabaseMetadata() {
        String sql = "SELECT x.user_name FROM t_user u WHERE u.id = #{id}";
        ValidationResult result = SqlSyntaxValidator.validateStatementWithSchema(
            sql, BuiltInDialects.find("mysql"), SqlSchemaMetadata.EMPTY
        );
        assertTrue(result.syntaxErrors().isEmpty());
        assertEquals(1, result.schemaIssues().size());
        SqlSchemaIssue issue = result.schemaIssues().get(0);
        assertEquals(Kind.UNKNOWN_QUALIFIER, issue.kind());
        assertEquals("x", issue.symbol());
        assertEquals("x", sql.substring(issue.startOffset(), issue.endOffset()));
    }

    @Test
    public void validatesExplicitIntrospectedSchemaAndSkipsUnintrospectedExternalSchema() {
        String knownExt = "SELECT a.id, a.bad_field FROM audit_db.t_audit_log a";
        ValidationResult resKnown = SqlSyntaxValidator.validateStatementWithSchema(
            knownExt, BuiltInDialects.find("mysql"), buildSampleSchema()
        );
        assertEquals(1, resKnown.schemaIssues().size());
        assertEquals("bad_field", resKnown.schemaIssues().get(0).symbol());

        String unknownExt = "SELECT e.anything FROM unintrospected_db.t_external e WHERE e.foo = 1";
        ValidationResult resUnknown = SqlSyntaxValidator.validateStatementWithSchema(
            unknownExt, BuiltInDialects.find("mysql"), buildSampleSchema()
        );
        assertTrue("Unintrospected external schema must not produce false positives: " + resUnknown.schemaIssues(),
            resUnknown.schemaIssues().isEmpty());
    }

    @Test
    public void validatesCtesDerivedSubqueriesAndCorrelatedSubqueries() {
        String valid = """
            WITH active_users AS (
                SELECT u.id, u.user_name AS uname
                FROM t_user u
                WHERE u.status = 1
            )
            SELECT au.id, au.uname, sub.total_amt
            FROM active_users au
            LEFT JOIN (
                SELECT o.user_id, SUM(o.amount) AS total_amt
                FROM t_order o
                GROUP BY o.user_id
            ) sub ON sub.user_id = au.id
            WHERE EXISTS (
                SELECT 1 FROM t_order o2 WHERE o2.user_id = au.id AND o2.status = 1
            )
            """;
        ValidationResult validRes = SqlSyntaxValidator.validateStatementWithSchema(
            valid, BuiltInDialects.find("mysql"), buildSampleSchema()
        );
        assertTrue("Expected valid CTE/subquery query to pass: " + validRes.schemaIssues(), validRes.isValid());

        String invalid = """
            WITH active_users AS (
                SELECT u.id, u.user_name AS uname
                FROM t_user u
            )
            SELECT au.wrong_cte_col
            FROM active_users au
            """;
        ValidationResult invalidRes = SqlSyntaxValidator.validateStatementWithSchema(
            invalid, BuiltInDialects.find("mysql"), buildSampleSchema()
        );
        assertEquals(1, invalidRes.schemaIssues().size());
        assertEquals("wrong_cte_col", invalidRes.schemaIssues().get(0).symbol());
    }

    @Test
    public void validatesInsertUpdateDeleteAndUpsertClauses() {
        String badInsert = "INSERT INTO t_user (id, user_name, ghost_col) VALUES (#{id}, #{name}, #{g})";
        ValidationResult insRes = SqlSyntaxValidator.validateStatementWithSchema(
            badInsert, BuiltInDialects.find("mysql"), buildSampleSchema()
        );
        assertEquals(1, insRes.schemaIssues().size());
        assertEquals("ghost_col", insRes.schemaIssues().get(0).symbol());

        String validMysqlUpsert = """
            INSERT INTO t_user (id, user_name, age)
            VALUES (#{id}, #{name}, #{age})
            ON DUPLICATE KEY UPDATE user_name = VALUES(user_name), age = #{age}
            """;
        assertTrue(SqlSyntaxValidator.validateStatementWithSchema(
            validMysqlUpsert, BuiltInDialects.find("mysql"), buildSampleSchema()
        ).isValid());

        String validPgUpsert = """
            INSERT INTO t_user (id, user_name, age)
            VALUES (#{id}, #{name}, #{age})
            ON CONFLICT (id) DO UPDATE SET user_name = EXCLUDED.user_name, age = EXCLUDED.age
            """;
        assertTrue(SqlSyntaxValidator.validateStatementWithSchema(
            validPgUpsert, BuiltInDialects.find("postgresql"), buildSampleSchema()
        ).isValid());

        String badUpdate = """
            UPDATE t_user u
            <set>
                <if test="name != null">u.user_name = #{name},</if>
                <if test="bad != null">u.non_exist = #{bad},</if>
            </set>
            WHERE u.id = #{id}
            """;
        ValidationResult updRes = SqlSyntaxValidator.validateMybatisXmlStatementWithSchema(
            badUpdate, BuiltInDialects.find("mysql"), null, buildSampleSchema()
        );
        assertEquals(1, updRes.schemaIssues().size());
        assertEquals("non_exist", updRes.schemaIssues().get(0).symbol());

        String multiDelete = "DELETE u FROM t_user u JOIN t_order o ON o.user_id = u.id WHERE o.status = 0";
        assertTrue("Multi-table DELETE target alias must not be flagged as unknown table",
            SqlSyntaxValidator.validateStatementWithSchema(
                multiDelete, BuiltInDialects.find("mysql"), buildSampleSchema()
            ).isValid());

        String badDelete = "DELETE FROM t_user WHERE wrong_id = #{id}";
        ValidationResult delRes = SqlSyntaxValidator.validateStatementWithSchema(
            badDelete, BuiltInDialects.find("mysql"), buildSampleSchema()
        );
        assertEquals(1, delRes.schemaIssues().size());
        assertEquals("wrong_id", delRes.schemaIssues().get(0).symbol());
    }

    @Test
    public void skipsDynamicTablePlaceholderAndValidatesExpandedIncludes() {
        String dynamicTbl = "SELECT id, anything FROM ${tableName} WHERE foo = #{bar}";
        assertTrue(SqlSyntaxValidator.validateStatementWithSchema(
            dynamicTbl, BuiltInDialects.find("mysql"), buildSampleSchema()
        ).isValid());

        Map<String, String> fragments = Map.of("Cols", "id, user_name, missing_col");
        String withInclude = "SELECT <include refid=\"Cols\"/> FROM t_user WHERE id = #{id}";
        ValidationResult res = SqlSyntaxValidator.validateMybatisXmlStatementWithSchema(
            withInclude, BuiltInDialects.find("mysql"), fragments::get, buildSampleSchema()
        );
        assertEquals(1, res.schemaIssues().size());
        assertEquals("missing_col", res.schemaIssues().get(0).symbol());
        assertEquals("<include refid=\"Cols\"/>",
            withInclude.substring(res.schemaIssues().get(0).startOffset(), res.schemaIssues().get(0).endOffset()));
    }

    @Test
    public void handlesTimestampDiffConvertAndDateIntervalWithoutFalsePositives() {
        String sql = """
            SELECT
                TIMESTAMPDIFF(DAY, u.created_at, CURRENT_TIMESTAMP) AS days_old,
                DATE_ADD(u.created_at, INTERVAL 7 DAY) AS plus_week,
                CAST(u.age AS SIGNED) AS age_num,
                CONVERT(u.user_name, CHAR) AS name_str
            FROM t_user u
            WHERE u.status = 1
            """;
        ValidationResult res = SqlSyntaxValidator.validateStatementWithSchema(
            sql, BuiltInDialects.find("mysql"), buildSampleSchema()
        );
        assertTrue("Expected zero false positives on temporal/cast functions: " + res.schemaIssues(), res.isValid());
    }
}
