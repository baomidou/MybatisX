package com.baomidou.plugin.idea.mybatisx.highlight.validation;

import com.alibaba.druid.DbType;
import com.baomidou.plugin.idea.mybatisx.format.dialect.BuiltInDialects;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SqlSyntaxValidatorTest {

    @Test
    public void mapsBuiltInDialectsToDruidDbTypes() {
        assertEquals(DbType.mysql, SqlSyntaxValidator.resolveDbType(BuiltInDialects.find("mysql")));
        assertEquals(DbType.mysql, SqlSyntaxValidator.resolveDbType(BuiltInDialects.find("mariadb")));
        assertEquals(DbType.postgresql, SqlSyntaxValidator.resolveDbType(BuiltInDialects.find("postgresql")));
        assertEquals(DbType.oracle, SqlSyntaxValidator.resolveDbType(BuiltInDialects.find("oracle")));
        assertEquals(DbType.sqlserver, SqlSyntaxValidator.resolveDbType(BuiltInDialects.find("sqlserver")));
        assertEquals(DbType.sqlite, SqlSyntaxValidator.resolveDbType(BuiltInDialects.find("sqlite")));
        assertEquals(DbType.bigquery, SqlSyntaxValidator.resolveDbType(BuiltInDialects.find("bigquery")));
        assertEquals(DbType.snowflake, SqlSyntaxValidator.resolveDbType(BuiltInDialects.find("snowflake")));
        assertEquals(DbType.other, SqlSyntaxValidator.resolveDbType(BuiltInDialects.ansi()));
    }

    @Test
    public void acceptsValidPlainSqlAcrossDialects() {
        assertTrue(SqlSyntaxValidator.validateStatement(
            "SELECT id, name FROM `user` WHERE id = #{id,jdbcType=BIGINT} AND status = 1 LIMIT #{offset}, #{size}",
            BuiltInDialects.find("mysql")
        ).isEmpty());

        assertTrue(SqlSyntaxValidator.validateStatement(
            "SELECT id, name FROM \"users\" WHERE id = #{id} ORDER BY ${orderBy} DESC LIMIT 10",
            BuiltInDialects.find("postgresql")
        ).isEmpty());

        assertTrue(SqlSyntaxValidator.validateStatement(
            "SELECT id, NVL(name, 'N/A') FROM users WHERE rownum <= #{limit}",
            BuiltInDialects.find("oracle")
        ).isEmpty());

        assertTrue(SqlSyntaxValidator.validateStatement(
            "SELECT TOP 10 [id], [name] FROM [users] WHERE [id] = #{id}",
            BuiltInDialects.find("sqlserver")
        ).isEmpty());

        assertTrue(SqlSyntaxValidator.validateStatement(
            "SELECT id, name FROM ${tableName} WHERE name = #{name} LIMIT ${offset}, ${size}",
            BuiltInDialects.find("mysql")
        ).isEmpty());

        assertTrue(SqlSyntaxValidator.validateStatement(
            "INSERT INTO user (id, name) VALUES (#{id}, #{name})",
            BuiltInDialects.ansi()
        ).isEmpty());

        assertTrue(SqlSyntaxValidator.validateStatement(
            "UPDATE user SET name = #{name}, updated_at = NOW() WHERE id = #{id}",
            BuiltInDialects.find("mysql")
        ).isEmpty());

        assertTrue(SqlSyntaxValidator.validateStatement(
            "DELETE FROM user WHERE id = #{id}",
            BuiltInDialects.ansi()
        ).isEmpty());
    }

    @Test
    public void ignoresPlaceholdersInsideQuotesAndComments() {
        assertTrue(SqlSyntaxValidator.validateStatement(
            "SELECT '#{not_closed' FROM user -- #{ignored\nWHERE id = #{id}",
            BuiltInDialects.find("mysql")
        ).isEmpty());

        assertTrue(SqlSyntaxValidator.validateStatement(
            "SELECT id FROM user # mysql hash comment #{ignored}\nWHERE id = #{id}",
            BuiltInDialects.find("mysql")
        ).isEmpty());
    }

    @Test
    public void reportsSyntaxErrorsWithMappedOffsets() {
        String badFrom = "SELECT id, FROM user WHERE id = 1";
        List<SqlSyntaxError> trailingComma = SqlSyntaxValidator.validateStatement(badFrom, BuiltInDialects.find("mysql"));
        assertFalse("Expected trailing comma error", trailingComma.isEmpty());
        SqlSyntaxError err1 = trailingComma.get(0);
        assertTrue(err1.startOffset() >= 0 && err1.endOffset() <= badFrom.length());
        assertTrue(err1.endOffset() > err1.startOffset());

        String badUpdate = "UPDATE user SET name = WHERE id = #{id}";
        List<SqlSyntaxError> missingRhs = SqlSyntaxValidator.validateStatement(badUpdate, BuiltInDialects.find("mysql"));
        assertFalse("Expected missing RHS error", missingRhs.isEmpty());
        SqlSyntaxError err2 = missingRhs.get(0);
        String snippet = badUpdate.substring(err2.startOffset(), err2.endOffset());
        assertEquals("WHERE", snippet);

        String badSelect = "SELECT * FORM user";
        List<SqlSyntaxError> typoFrom = SqlSyntaxValidator.validateStatement(badSelect, BuiltInDialects.find("mysql"));
        assertFalse("Expected typo FROM error", typoFrom.isEmpty());

        String badFromTypo = "SELECT id FROMF t_blog WHERE id = 1";
        List<SqlSyntaxError> fromfErrors = SqlSyntaxValidator.validateStatement(badFromTypo, BuiltInDialects.find("mysql"));
        assertFalse("Expected FROMF typo error", fromfErrors.isEmpty());
        String msg = fromfErrors.get(0).message();
        assertFalse("Expected internal coordinates to be stripped: " + msg, msg.contains("pos ") || msg.contains("line "));
        assertTrue("Expected unexpected identifier message: " + msg, msg.contains("Unexpected identifier 't_blog'"));
        assertTrue("Expected keyword suggestion: " + msg, msg.contains("did you mean 'FROM' instead of 'FROMF'?"));
    }

    @Test
    public void formatsFriendlyDruidErrorMessages() {
        String trailingComma = "SELECT id, FROM user WHERE id = 1";
        List<SqlSyntaxError> errors = SqlSyntaxValidator.validateStatement(trailingComma, BuiltInDialects.find("mysql"));
        assertFalse(errors.isEmpty());
        String msg = errors.get(0).message();
        assertFalse("Expected internal coordinates to be stripped: " + msg, msg.contains("pos ") || msg.contains("line "));
        assertFalse("Expected raw 'not supported.' prefix to be cleaned: " + msg, msg.toLowerCase().startsWith("not supported."));
    }

    @Test
    public void validatesPreviewMapperXmlAndMapsOffsets() {
        String mapperXml = """
            <mapper namespace="com.example.UserMapper">
                <select id="findUsers" resultType="com.example.User">
                    SELECT u.1234if1d, u.created_at
                    FROMx t_user u
                </select>
            </mapper>
            """;
        List<SqlSyntaxError> errors = SqlSyntaxValidator.validateDocumentText(mapperXml, BuiltInDialects.find("mysql"));
        assertFalse("Expected syntax error in mapper preview XML", errors.isEmpty());
        SqlSyntaxError err = errors.get(0);
        assertTrue(err.startOffset() >= 0 && err.endOffset() <= mapperXml.length());
        assertTrue(err.endOffset() > err.startOffset());

        String scriptXml = "<script>SELECT * FORM t_user</script>";
        List<SqlSyntaxError> scriptErrors = SqlSyntaxValidator.validateDocumentText(scriptXml, BuiltInDialects.find("mysql"));
        assertFalse("Expected syntax error in <script> preview XML", scriptErrors.isEmpty());

        String bareSelect = "<select id=\"q\">SELECT * FORM t_user</select>";
        List<SqlSyntaxError> bareErrors = SqlSyntaxValidator.validateDocumentText(bareSelect, BuiltInDialects.find("mysql"));
        assertFalse("Expected syntax error in bare <select> preview XML", bareErrors.isEmpty());
    }

    @Test
    public void reportsUnclosedMybatisPlaceholder() {
        String unclosedHash = "SELECT * FROM user WHERE id = #{id";
        List<SqlSyntaxError> hashErrors = SqlSyntaxValidator.validateStatement(unclosedHash, BuiltInDialects.ansi());
        assertEquals(1, hashErrors.size());
        assertEquals("#{", unclosedHash.substring(hashErrors.get(0).startOffset(), hashErrors.get(0).endOffset()));

        String unclosedDollar = "SELECT * FROM ${table";
        List<SqlSyntaxError> dollarErrors = SqlSyntaxValidator.validateStatement(unclosedDollar, BuiltInDialects.ansi());
        assertEquals(1, dollarErrors.size());
        assertEquals("${", unclosedDollar.substring(dollarErrors.get(0).startOffset(), dollarErrors.get(0).endOffset()));
    }

    @Test
    public void handlesMybatisDynamicXmlTagsAndEntities() {
        String selectXml = """
            SELECT id, name
            FROM user
            <where>
              <if test="name != null">
                AND name = #{name}
              </if>
              <if test="minAge != null">
                AND age &gt;= #{minAge}
              </if>
              <if test="maxAge != null">
                <![CDATA[ AND age <= #{maxAge} ]]>
              </if>
              <if test="ids != null and ids.size() > 0">
                AND id IN
                <foreach collection="ids" item="id" open="(" separator="," close=")">
                  #{id}
                </foreach>
              </if>
            </where>
            <choose>
              <when test="sortBy == 'name'">
                ORDER BY name ASC
              </when>
              <otherwise>
                ORDER BY id DESC
              </otherwise>
            </choose>
            """;
        assertTrue(SqlSyntaxValidator.validateMybatisXmlStatement(selectXml, BuiltInDialects.find("mysql")).isEmpty());

        String updateXml = """
            UPDATE user
            <set>
              <if test="name != null">name = #{name},</if>
              <if test="email != null">email = #{email},</if>
            </set>
            WHERE id = #{id}
            """;
        assertTrue(SqlSyntaxValidator.validateMybatisXmlStatement(updateXml, BuiltInDialects.find("mysql")).isEmpty());

        String trimXml = """
            SELECT id FROM user
            <trim prefix="WHERE" prefixOverrides="AND |OR ">
              <if test="status != null">
                OR status = #{status}
              </if>
            </trim>
            """;
        assertTrue(SqlSyntaxValidator.validateMybatisXmlStatement(trimXml, BuiltInDialects.find("mysql")).isEmpty());
    }

    @Test
    public void detectsSyntaxErrorInsideXmlAndMapsToOriginalOffset() {
        String badXml = """
            SELECT id, name
            FROM user
            <where>
              <if test="id != null">
                AND id =
              </if>
            </where>
            """;
        List<SqlSyntaxError> errors = SqlSyntaxValidator.validateMybatisXmlStatement(badXml, BuiltInDialects.find("mysql"));
        assertFalse("Expected error inside <if>", errors.isEmpty());
        SqlSyntaxError err = errors.get(0);
        assertTrue(err.startOffset() >= 0 && err.endOffset() <= badXml.length());
        assertTrue(err.endOffset() > err.startOffset());
    }

    @Test
    public void skipsStatementsWithIncludeOrMalformedXml() {
        String withInclude = """
            SELECT <include refid="Base_Column_List"/>
            FROM user
            WHERE id = #{id}
            """;
        assertTrue(SqlSyntaxValidator.validateMybatisXmlStatement(withInclude, BuiltInDialects.find("mysql")).isEmpty());

        String malformed = "SELECT * FROM user <if test=\"a\"> AND a = 1";
        assertTrue(SqlSyntaxValidator.validateMybatisXmlStatement(malformed, BuiltInDialects.find("mysql")).isEmpty());

        String wrapperSegment = "SELECT u.id FROM t_user u ${ew.customSqlSegment}";
        assertTrue(SqlSyntaxValidator.validateMybatisXmlStatement(wrapperSegment, BuiltInDialects.find("mysql")).isEmpty());
    }

    @Test
    public void expandsResolvableIncludesAndHandlesCyclesSafely() {
        java.util.Map<String, String> fragments = java.util.Map.of(
            "Base_Column_List", "id, age, content, title, money",
            "Nested_Cols", "<include refid=\"Base_Column_List\"/>, create_time",
            "Cycle_A", "<include refid=\"Cycle_B\"/>",
            "Cycle_B", "<include refid=\"Cycle_A\"/>"
        );

        String validWithInclude = """
            SELECT
                <include refid="Base_Column_List"/>
            FROM t_blog
            WHERE id = #{id,jdbcType=NUMERIC}
            """;
        assertTrue(SqlSyntaxValidator.validateMybatisXmlStatement(
            validWithInclude, BuiltInDialects.find("mysql"), fragments::get
        ).isEmpty());

        String validNestedInclude = """
            SELECT <include refid="Nested_Cols"/>
            FROM t_blog
            WHERE id = #{id}
            """;
        assertTrue(SqlSyntaxValidator.validateMybatisXmlStatement(
            validNestedInclude, BuiltInDialects.find("mysql"), fragments::get
        ).isEmpty());

        String brokenAfterInclude = """
            SELECT
                <include refid="Base_Column_List"/>,
            FROM t_blog
            WHERE id = #{id}
            """;
        List<SqlSyntaxError> errors = SqlSyntaxValidator.validateMybatisXmlStatement(
            brokenAfterInclude, BuiltInDialects.find("mysql"), fragments::get
        );
        assertFalse("Expected trailing comma error when <include> resolves", errors.isEmpty());
        SqlSyntaxError err = errors.get(0);
        assertTrue(err.startOffset() >= 0 && err.endOffset() <= brokenAfterInclude.length());
        assertEquals("FROM", brokenAfterInclude.substring(err.startOffset(), err.endOffset()));

        // Cyclic includes must safely skip without StackOverflowError or false positives
        String cyclic = "SELECT <include refid=\"Cycle_A\"/> FROM t_blog";
        assertTrue(SqlSyntaxValidator.validateMybatisXmlStatement(
            cyclic, BuiltInDialects.find("mysql"), fragments::get
        ).isEmpty());

        // Document validation expands local <sql id="..."> inside <mapper>
        String mapperDoc = """
            <mapper namespace="demo.BlogMapper">
                <sql id="Base_Column_List">id, title</sql>
                <select id="bad">
                    SELECT <include refid="Base_Column_List"/>, FROM t_blog
                </select>
            </mapper>
            """;
        List<SqlSyntaxError> docErrors = SqlSyntaxValidator.validateDocumentText(mapperDoc, BuiltInDialects.find("mysql"));
        assertFalse("Expected document validation to expand <include> and report error", docErrors.isEmpty());
    }

    @Test
    public void validatesRealSampleMapperStatementsWithoutFalsePositives() throws Exception {
        java.nio.file.Path mapperDir = java.nio.file.Paths.get("sample/mybatis3-demo/src/main/resources/mapper/format-mysql/after");
        if (!java.nio.file.Files.isDirectory(mapperDir)) {
            return;
        }
        com.baomidou.plugin.idea.mybatisx.format.mybatis.MybatisXmlScanner scanner =
            new com.baomidou.plugin.idea.mybatisx.format.mybatis.MybatisXmlScanner();
        com.baomidou.plugin.idea.mybatisx.format.dialect.SqlDialect mysql = BuiltInDialects.find("mysql");
        try (java.util.stream.Stream<java.nio.file.Path> files = java.nio.file.Files.list(mapperDir)) {
            for (java.nio.file.Path file : files.filter(p -> p.toString().endsWith(".xml")).sorted().toList()) {
                String xml = java.nio.file.Files.readString(file, java.nio.charset.StandardCharsets.UTF_8);
                var scan = scanner.scanMapperXml(xml);
                assertTrue("Expected valid mapper XML: " + file.getFileName(), scan.isValid());
                for (var node : scan.getNodes()) {
                    if (node.getKind() != com.baomidou.plugin.idea.mybatisx.format.mybatis.MybatisXmlNode.Kind.STATEMENT_ELEMENT) {
                        continue;
                    }
                    String tag = node.getTagName().toLowerCase(java.util.Locale.ROOT);
                    if ("sql".equals(tag)) {
                        continue;
                    }
                    StringBuilder body = new StringBuilder();
                    for (var child : node.getChildren()) {
                        appendNode(child, body);
                    }
                    List<SqlSyntaxError> errors = SqlSyntaxValidator.validateMybatisXmlStatement(body.toString(), mysql);
                    assertTrue("Unexpected error in " + file.getFileName() + " <" + tag + ">: " + errors + "\n" + body, errors.isEmpty());
                }
            }
        }
    }

    private static void appendNode(com.baomidou.plugin.idea.mybatisx.format.mybatis.MybatisXmlNode node, StringBuilder out) {
        switch (node.getKind()) {
            case TEXT, RAW_OUTSIDE, CDATA_SECTION, XML_COMMENT -> out.append(node.getRawText());
            case DYNAMIC_ELEMENT, STATEMENT_ELEMENT -> {
                out.append(node.getOpenTag());
                if (!node.isSelfClosing()) {
                    for (var child : node.getChildren()) {
                        appendNode(child, out);
                    }
                    out.append(node.getCloseTag());
                }
            }
        }
    }

    @Test
    public void handlesBlankAndCommentOnlyInput() {
        assertTrue(SqlSyntaxValidator.validateStatement("", BuiltInDialects.ansi()).isEmpty());
        assertTrue(SqlSyntaxValidator.validateStatement("   \n\t ", BuiltInDialects.ansi()).isEmpty());
        assertTrue(SqlSyntaxValidator.validateMybatisXmlStatement("<!-- just a comment -->", BuiltInDialects.ansi()).isEmpty());
    }
}
