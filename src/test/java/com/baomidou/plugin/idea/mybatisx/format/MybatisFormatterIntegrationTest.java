package com.baomidou.plugin.idea.mybatisx.format;

import com.baomidou.plugin.idea.mybatisx.format.cli.SqlFormatterCli;
import com.baomidou.plugin.idea.mybatisx.format.config.ConfigLoader;
import com.baomidou.plugin.idea.mybatisx.format.config.DynamicTagAlignment;
import com.baomidou.plugin.idea.mybatisx.format.config.KeywordAlignment;
import com.baomidou.plugin.idea.mybatisx.format.config.ParenCloseAlignment;
import com.baomidou.plugin.idea.mybatisx.format.config.ParenOpenAlignment;
import com.baomidou.plugin.idea.mybatisx.format.config.SqlFormatterConfig;
import com.baomidou.plugin.idea.mybatisx.format.config.StylePreset;
import com.baomidou.plugin.idea.mybatisx.format.engine.FormatResult;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class MybatisFormatterIntegrationTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    @Test
    public void testPlaceholdersAndAllDynamicMybatisTagsWithIdempotency() {
        SqlFormatterConfig cfg = ConfigLoader.loadFromYaml("""
            dialect: mysql
            style:
              preset: standard
              case:
                keywords: upper
            mybatis:
              preservePlaceholders: true
              formatDynamicTags: true
            """);
        SqlFormatterFacade facade = new SqlFormatterFacade(cfg);

        String mapperXml = """
            <?xml version="1.0" encoding="UTF-8" ?>
            <!DOCTYPE mapper PUBLIC "-//mybatis.org//DTD Mapper 3.0//EN" "http://mybatis.org/dtd/mybatis-3-mapper.dtd">
            <mapper namespace="com.example.BlogMapper">
                <resultMap id="BaseResultMap" type="com.example.Blog">
                    <id column="id" property="id"/>
                </resultMap>

                <sql id="Base_Column_List">
                    id, title, content, age
                </sql>

                <select id="searchBlogs" resultMap="BaseResultMap">
                    select <include refid="Base_Column_List"/>, create_time
                    from t_blog
                    <where>
                        <if test="title != null and title != ''">
                            and title like concat('%', #{title, jdbcType=VARCHAR}, '%')
                        </if>
                        <if test="maxAge != null">
                            and age <![CDATA[  <= ]]> #{maxAge,jdbcType=NUMERIC}
                        </if>
                        <if test="minAge != null">
                            and age &gt;= #{minAge}
                        </if>
                        <choose>
                            <when test="status == 1">
                                and status = 1
                            </when>
                            <otherwise>
                                and status &lt;&gt; 9
                            </otherwise>
                        </choose>
                        <if test="ids != null and ids.size() > 0">
                            and id in
                            <foreach collection="ids" item="item" open="(" close=")" separator=",">
                                #{item, javaType=Long}
                            </foreach>
                        </if>
                    </where>
                    order by ${sortColumn} desc
                </select>

                <insert id="insertSelective">
                    insert into t_blog
                    <trim prefix="(" suffix=")" suffixOverrides=",">
                        <if test="id != null">id,</if>
                        <if test="title != null">title,</if>
                    </trim>
                    values
                    <trim prefix="(" suffix=")" suffixOverrides=",">
                        <if test="id != null">#{id},</if>
                        <if test="title != null">#{title, typeHandler=com.example.CustomHandler},</if>
                    </trim>
                </insert>

                <update id="updateSelective">
                    update t_blog
                    <set>
                        <if test="title != null">title = #{title},</if>
                        <if test="age != null">age = #{age},</if>
                    </set>
                    where id = #{id}
                </update>
            </mapper>
            """;

        FormatResult once = facade.formatMapperXml(mapperXml);
        String formatted = once.getFormattedText();

        assertFalse(once.isSkipped());
        assertFalse(once.isDegraded());
        // Placeholders untouched (exact spacing/casing inside #{...} and ${...})
        assertTrue(formatted.contains("#{title, jdbcType=VARCHAR}"));
        assertTrue(formatted.contains("#{title, typeHandler=com.example.CustomHandler}"));
        assertTrue(formatted.contains("${sortColumn}"));
        // Non-SQL resultMap untouched
        assertTrue(formatted.contains("<id column=\"id\" property=\"id\"/>"));
        // Dynamic tags preserved & SQL inside formatted
        assertTrue(formatted.contains("<include refid=\"Base_Column_List\"/>"));
        assertTrue(formatted.contains("<![CDATA[ <= ]]>"));
        assertTrue(formatted.contains("&gt;="));
        assertTrue(formatted.contains("&lt;&gt;"));
        assertTrue(formatted.contains("SELECT <include refid=\"Base_Column_List\"/>,"));
        assertTrue("Expected inline CONCAT(...) within maxLineLength preserving placeholder:\n" + formatted,
            formatted.contains("AND title LIKE CONCAT('%', #{title, jdbcType=VARCHAR}, '%')"));
        assertTrue(formatted.contains("ORDER BY ${sortColumn} DESC"));

        // Strict idempotency
        FormatResult twice = facade.formatMapperXml(formatted);
        assertEquals(formatted, twice.getFormattedText());
    }

    @Test
    public void testFormatDynamicTagsDisabledLeavesTagInteriorsUntouched() {
        SqlFormatterConfig cfg = SqlFormatterConfig.defaults().setDialect("mysql");
        cfg.getMybatis().setFormatDynamicTags(false);
        SqlFormatterFacade facade = new SqlFormatterFacade(cfg);

        String xml = """
            <mapper namespace="com.example.RawMapper">
                <select id="find">
                    select id, name from t_user
                    <where>
                        <if test="id != null">   and   id = #{id}  </if>
                    </where>
                </select>
            </mapper>
            """;

        FormatResult once = facade.formatMapperXml(xml);
        assertTrue(once.getFormattedText().contains("SELECT id,"));
        assertTrue(once.getFormattedText().contains("   and   id = #{id}  "));
        assertTrue(facade.verifyIdempotency(xml, "RawMapper.xml"));
    }

    @Test
    public void testSampleMapperXmlFilesIdempotency() throws Exception {
        SqlFormatterFacade facade = SqlFormatterFacade.fromConfigFile(Paths.get("config/sql-formatter.example.yml"));
        String[] sampleFiles = {
            "sample/mybatis3-demo/src/main/resources/mapper/BlogSelectMapper.xml",
            "sample/mybatis3-demo/src/main/resources/mapper/BlogUpdateMapper.xml",
            "sample/mybatis3-demo/src/main/resources/mapper/BlogInsertMapper.xml"
        };

        for (String pathStr : sampleFiles) {
            Path path = Paths.get(pathStr);
            if (!Files.exists(path)) {
                continue;
            }
            String content = Files.readString(path, StandardCharsets.UTF_8);
            FormatResult once = facade.formatMapperXml(content);
            FormatResult twice = facade.formatMapperXml(once.getFormattedText());
            assertEquals("Idempotency failed for " + pathStr, once.getFormattedText(), twice.getFormattedText());
        }
    }

    @Test
    public void testMalformedXmlGracefulFallbackAndCliBatchWorkflow() throws Exception {
        SqlFormatterFacade facade = SqlFormatterFacade.createDefault();
        String brokenXml = "<mapper namespace=\"x\"><select id=\"a\">select * from t <if test=\"1=1\">and a=1</select></mapper>";
        FormatResult brokenRes = facade.formatMapperXml(brokenXml);
        assertTrue(brokenRes.isDegraded());
        assertEquals(brokenXml, brokenRes.getFormattedText());

        // Non-mapper XML should be skipped cleanly
        Path root = tempFolder.newFolder("batch").toPath();
        Path mapperFile = root.resolve("UserMapper.xml");
        Path nonMapperXml = root.resolve("pom.xml");
        Path sqlFile = root.resolve("query.sql");

        Files.writeString(mapperFile, "<mapper namespace=\"u\"><select id=\"q\">select id,name from t_u where id=#{id}</select></mapper>", StandardCharsets.UTF_8);
        String pomContent = "<project><modelVersion>4.0.0</modelVersion></project>";
        Files.writeString(nonMapperXml, pomContent, StandardCharsets.UTF_8);
        Files.writeString(sqlFile, "select id,name from t_u where id=1;", StandardCharsets.UTF_8);

        ByteArrayOutputStream outBuf = new ByteArrayOutputStream();
        ByteArrayOutputStream errBuf = new ByteArrayOutputStream();

        // Check mode should fail initially (exit 1)
        int checkBefore = SqlFormatterCli.execute(
            new String[]{"--mode=check", "--target=" + root, "--dialect=mysql"},
            new PrintStream(outBuf),
            new PrintStream(errBuf)
        );
        assertEquals(1, checkBefore);

        // Format mode formats Mapper XML & SQL, skips pom.xml
        int formatExit = SqlFormatterCli.execute(
            new String[]{"--mode=format", "--target=" + root, "--dialect=mysql"},
            new PrintStream(outBuf),
            new PrintStream(errBuf)
        );
        assertEquals(0, formatExit);
        assertEquals(pomContent, Files.readString(nonMapperXml, StandardCharsets.UTF_8));
        assertTrue(Files.readString(mapperFile, StandardCharsets.UTF_8).contains("SELECT id,"));
        assertTrue(Files.readString(sqlFile, StandardCharsets.UTF_8).contains("SELECT id,"));

        // Check mode passes after formatting
        int checkAfter = SqlFormatterCli.execute(
            new String[]{"--mode=check", "--target=" + root, "--dialect=mysql"},
            new PrintStream(outBuf),
            new PrintStream(errBuf)
        );
        assertEquals(0, checkAfter);
    }

    @Test
    public void testInsertMapperXmlAdaptiveAndFixedWidthWrapping() {
        String xml = """
            <mapper namespace="com.example.BlogInsertMapper">
                <insert id="insertBatch">
                    INSERT INTO t_blog(id, title, content, money, age, create_time)
                    VALUES
                    <foreach collection="blogCollection" item="item" separator=",">
                        (#{item.id,jdbcType=NUMERIC}, #{item.title,jdbcType=VARCHAR}, #{item.content,jdbcType=VARCHAR}, #{item.money,jdbcType=DECIMAL}, #{item.age,jdbcType=NUMERIC}, #{item.createTime,jdbcType=TIMESTAMP})
                    </foreach>
                </insert>
                <insert id="insertAll">
                    INSERT INTO t_blog(id, title, content, money, age, create_time)
                    VALUES (#{id,jdbcType=NUMERIC}, #{title,jdbcType=VARCHAR}, #{content,jdbcType=VARCHAR}, #{money,jdbcType=DECIMAL}, #{age,jdbcType=NUMERIC}, #{createTime,jdbcType=TIMESTAMP})
                </insert>
            </mapper>
            """;

        SqlFormatterFacade facade = SqlFormatterFacade.createDefault();

        // With maxLineLength=100 (even when editor viewport is 220 cols): VALUES and <foreach> tuples wrap within 100 chars
        FormatResult narrow = facade.formatMapperXml(xml, "mysql", 220);
        assertFalse(narrow.isDegraded());
        for (String line : narrow.getFormattedText().split("\n")) {
            if (line.contains("#{")) {
                assertTrue("Line exceeded 100 chars: " + line, line.length() <= 100);
            }
        }
        assertEquals(narrow.getFormattedText(), facade.formatMapperXml(narrow.getFormattedText(), "mysql", 220).getFormattedText());

        // With maxLineLength=220: tuples remain compact single lines
        SqlFormatterConfig wideCfg = SqlFormatterConfig.defaults();
        wideCfg.getStyle().setMaxLineLength(220);
        SqlFormatterFacade wideFacade = new SqlFormatterFacade(wideCfg);
        FormatResult wide = wideFacade.formatMapperXml(xml, "mysql", 100);
        assertTrue(wide.getFormattedText().contains(
            "(#{item.id,jdbcType=NUMERIC}, #{item.title,jdbcType=VARCHAR}, #{item.content,jdbcType=VARCHAR}, #{item.money,jdbcType=DECIMAL}, #{item.age,jdbcType=NUMERIC}, #{item.createTime,jdbcType=TIMESTAMP})"
        ));
        assertEquals(wide.getFormattedText(), wideFacade.formatMapperXml(wide.getFormattedText(), "mysql", 100).getFormattedText());
    }

    @Test
    public void testAlignedPresetAndOperatorAlignmentWithDynamicBlockInWhereAndSet() {
        String xml = """
            <mapper namespace="com.example.UserMapper">
                <select id="findUsers" resultType="com.example.User">
                    select u.id, coalesce(u.nick_name, u.user_name) as display_name, u.age from t_user u left join t_dept d on u.dept_id = d.id where u.status = 1 and u.age >= 18 <if test="keyword != null">and u.user_name like concat('%', #{keyword}, '%')</if> order by u.id desc;
                </select>
                <update id="updateUser">
                    update t_user set user_name = #{userName}, <if test="age != null">age = #{age},</if> status = 1 where id = #{id} and tenant_id = #{tenantId}
                </update>
            </mapper>
            """;

        SqlFormatterConfig cfg = new SqlFormatterConfig();
        cfg.getStyle().setPreset(com.baomidou.plugin.idea.mybatisx.format.config.StylePreset.ALIGNED);
        cfg.getStyle().getAlignment().setAliases(true);
        cfg.getStyle().getAlignment().setOperators(true);

        SqlFormatterFacade facade = new SqlFormatterFacade(cfg);
        FormatResult res = facade.formatMapperXml(xml, "mysql");
        assertFalse(res.isDegraded());
        assertTrue(res.getFormattedText().contains("<if test=\"keyword != null\">"));
        assertTrue(res.getFormattedText().contains("<if test=\"age != null\">"));
        assertEquals(res.getFormattedText(), facade.formatMapperXml(res.getFormattedText(), "mysql").getFormattedText());
    }

    @Test
    public void testUnifiedDynamicTagAndMainSqlAlignment() {
        String xml = """
            <mapper namespace="com.example.UnifiedTagMapper">
                <select id="findUsers" resultType="com.example.User">
                    select u.id as user_id,
                    <if test="includeName">u.user_name as display_name,</if>
                    u.status as status_code
                    from t_user u
                    left join t_dept d on u.dept_id = d.id
                    <where>
                        <if test="status != null">and u.status = #{status}</if>
                        <if test="minAge != null">and u.age &gt;= #{minAge}</if>
                        <choose>
                            <when test="type == 1">and u.type = 1</when>
                            <otherwise>and u.role_code &lt;&gt; 'GUEST'</otherwise>
                        </choose>
                        <if test="deptIds != null">
                            and u.dept_id in (select d2.id from t_dept d2 where d2.active = 1
                            <if test="orgId != null">and d2.org_id = #{orgId}</if>
                            and d2.parent_id in
                            <foreach collection="deptIds" item="item" open="(" close=")" separator=",">#{item}</foreach>)
                        </if>
                    </where>
                    order by u.id desc
                </select>
                <update id="updateUser">
                    update t_user
                    <set>
                        <if test="userName != null">user_name = #{userName},</if>
                        <if test="deptId != null">, dept_id = #{deptId}</if>
                        updated_at = now()
                    </set>
                    where id = #{id}
                </update>
                <select id="findByCodes" resultType="com.example.User">
                    select id from t_user where code in (<foreach collection="codes" item="c" separator=",">#{c}</foreach>)
                </select>
            </mapper>
            """;

        // 1. ALIGNED preset + LEFTMOST tags + AFTER_OPENING + WITH_OPENING
        SqlFormatterConfig leftmostCfg = new SqlFormatterConfig();
        leftmostCfg.getStyle().setPreset(StylePreset.ALIGNED);
        leftmostCfg.getStyle().getAlignment()
            .setParenOpen(ParenOpenAlignment.AFTER_OPENING)
            .setParenClose(ParenCloseAlignment.WITH_OPENING);
        leftmostCfg.getMybatis().setDynamicTagAlignment(DynamicTagAlignment.LEFTMOST);

        SqlFormatterFacade leftmostFacade = new SqlFormatterFacade(leftmostCfg);
        FormatResult leftmostRes = leftmostFacade.formatMapperXml(xml, "mysql");
        assertFalse(leftmostRes.isDegraded());
        String leftmostOut = leftmostRes.getFormattedText();

        // All dynamic open/close tags are flush at column 0
        for (String line : leftmostOut.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("<if ") || trimmed.equals("</if>")
                || trimmed.equals("<where>") || trimmed.equals("</where>")
                || trimmed.equals("<choose>") || trimmed.equals("</choose>")
                || trimmed.startsWith("<when ") || trimmed.equals("</when>")
                || trimmed.equals("<otherwise>") || trimmed.equals("</otherwise>")
                || trimmed.startsWith("<foreach ") || trimmed.equals("</foreach>")
                || trimmed.equals("<set>") || trimmed.equals("</set>")) {
                assertTrue("Dynamic tag must be at col 0 in LEFTMOST mode: [" + line + "]", line.startsWith("<"));
            }
        }

        // SQL inside <if> aligns with main SQL river & aliases & operators
        int selectAliasCol = columnAt(leftmostOut, leftmostOut.indexOf("AS user_id"));
        int ifAliasCol = columnAt(leftmostOut, leftmostOut.indexOf("AS display_name"));
        int afterIfAliasCol = columnAt(leftmostOut, leftmostOut.indexOf("AS status_code"));
        assertEquals(selectAliasCol, ifAliasCol);
        assertEquals(selectAliasCol, afterIfAliasCol);

        int mainWhereAndCol = columnAt(leftmostOut, leftmostOut.indexOf("AND u.status"));
        int whenAndCol = columnAt(leftmostOut, leftmostOut.indexOf("AND u.type"));
        int otherwiseAndCol = columnAt(leftmostOut, leftmostOut.indexOf("AND u.role_code"));
        assertEquals(mainWhereAndCol, whenAndCol);
        assertEquals(mainWhereAndCol, otherwiseAndCol);

        int statusEqCol = columnAt(leftmostOut, leftmostOut.indexOf("= #{status}"));
        int ageCmpCol = columnAt(leftmostOut, leftmostOut.indexOf("&gt;= #{minAge}"));
        int roleCmpCol = columnAt(leftmostOut, leftmostOut.indexOf("&lt;&gt; 'GUEST'"));
        assertEquals(statusEqCol, ageCmpCol);
        assertEquals(statusEqCol, roleCmpCol);

        // <if> inside subquery aligns to subquery's '(' scope, NOT outer <select> scope
        int subWhereCol = columnAt(leftmostOut, leftmostOut.indexOf("WHERE d2.active"));
        int subIfAndCol = columnAt(leftmostOut, leftmostOut.indexOf("AND d2.org_id"));
        assertTrue(subIfAndCol > mainWhereAndCol);
        assertEquals(subWhereCol + "WHERE".length(), subIfAndCol + "AND".length());

        // <update><set> operators align across <if> tags
        int setUserEq = columnAt(leftmostOut, leftmostOut.indexOf("= #{userName}"));
        int setDeptEq = columnAt(leftmostOut, leftmostOut.indexOf("= #{deptId}"));
        int setUpdatedEq = columnAt(leftmostOut, leftmostOut.indexOf("= NOW()"));
        assertEquals(setUserEq, setDeptEq);
        assertEquals(setUserEq, setUpdatedEq);

        assertEquals(leftmostOut, leftmostFacade.formatMapperXml(leftmostOut, "mysql").getFormattedText());

        // 2. WITH_SQL dynamic tag alignment + STANDARD preset + NEWLINE_INDENT
        SqlFormatterConfig withSqlCfg = SqlFormatterConfig.defaults();
        withSqlCfg.getStyle().getAlignment()
            .setParenOpen(ParenOpenAlignment.NEWLINE_INDENT)
            .setParenClose(ParenCloseAlignment.WITH_OPENING);
        withSqlCfg.getMybatis().setDynamicTagAlignment(DynamicTagAlignment.WITH_SQL);

        SqlFormatterFacade withSqlFacade = new SqlFormatterFacade(withSqlCfg);
        FormatResult withSqlRes = withSqlFacade.formatMapperXml(xml, "mysql");
        assertFalse(withSqlRes.isDegraded());
        String withSqlOut = withSqlRes.getFormattedText();

        // In WITH_SQL mode, <where> aligns with SELECT/FROM at 8 spaces, nested tags indent one level per nesting depth,
        // and <if> inside subquery aligns with subquery SELECT/WHERE
        int selectCol = columnAt(withSqlOut, withSqlOut.indexOf("SELECT u.id"));
        int whereTagCol = columnAt(withSqlOut, withSqlOut.indexOf("<where>"));
        int whereCloseCol = columnAt(withSqlOut, withSqlOut.indexOf("</where>"));
        assertEquals(selectCol, whereTagCol);
        assertEquals(whereTagCol, whereCloseCol);

        int nestedIfCol = columnAt(withSqlOut, withSqlOut.indexOf("<if test=\"status != null\">"));
        int nestedChooseCol = columnAt(withSqlOut, withSqlOut.indexOf("<choose>"));
        int nestedWhenCol = columnAt(withSqlOut, withSqlOut.indexOf("<when test=\"type == 1\">"));
        assertEquals(whereTagCol + 4, nestedIfCol);
        assertEquals(whereTagCol + 4, nestedChooseCol);
        assertEquals(nestedChooseCol + 4, nestedWhenCol);

        int subSelectCol = columnAt(withSqlOut, withSqlOut.indexOf("SELECT d2.id"));
        int subIfTagCol = columnAt(withSqlOut, withSqlOut.indexOf("<if test=\"orgId != null\">"));
        assertEquals(subSelectCol, subIfTagCol);

        // Explicit IN (<foreach>#{c}</foreach>) aligns #{c} past '('
        int inCodesOpen = withSqlOut.indexOf("code IN (") + "code IN ".length();
        int foreachItemCol = columnAt(withSqlOut, withSqlOut.indexOf("#{c}"));
        assertEquals(columnAt(withSqlOut, inCodesOpen) + 4, foreachItemCol);

        assertEquals(withSqlOut, withSqlFacade.formatMapperXml(withSqlOut, "mysql").getFormattedText());

        // 3. Unbalanced parentheses spanning multiple <if> blocks still align as one unified subquery
        String unbalancedXml = """
            <mapper namespace="com.example.UnbalancedMapper">
                <select id="findUnbalanced">
                    select * from t_a where status = 1
                    <if test="hasSub">and id in (select b.id from t_b b where b.x = 1</if>
                    <if test="c != null">and b.y = #{c}</if>
                    <if test="hasSub">)</if>
                </select>
            </mapper>
            """;
        String unbalancedOut = leftmostFacade.formatMapperXml(unbalancedXml, "mysql").getFormattedText();
        int unbalOpenCol = columnAt(unbalancedOut, unbalancedOut.indexOf("IN (") + "IN ".length());
        int unbalSelectCol = columnAt(unbalancedOut, unbalancedOut.indexOf("SELECT b.id"));
        int unbalSubWhereIdx = unbalancedOut.indexOf("WHERE b.x = 1");
        int unbalSubWhereCol = columnAt(unbalancedOut, unbalSubWhereIdx);
        int unbalSubAndCol = columnAt(unbalancedOut, unbalancedOut.indexOf("AND b.y = #{c}"));
        int unbalCloseCol = columnAt(unbalancedOut, unbalancedOut.lastIndexOf(')'));
        assertEquals(unbalOpenCol + 1, unbalSelectCol);
        assertEquals(unbalSelectCol + "SELECT".length(), unbalSubWhereCol + "WHERE".length());
        assertEquals(unbalSubWhereCol + "WHERE".length(), unbalSubAndCol + "AND".length());
        assertEquals(columnAt(unbalancedOut, unbalancedOut.indexOf("= 1", unbalSubWhereIdx)),
            columnAt(unbalancedOut, unbalancedOut.indexOf("= #{c}")));
        assertEquals(unbalOpenCol, unbalCloseCol);
        assertEquals(unbalancedOut, leftmostFacade.formatMapperXml(unbalancedOut, "mysql").getFormattedText());
    }

    @Test
    public void testDynamicTagsInsideFunctionsAndParenExpressionsAlignUnderBothParenOpenModes() {
        String xml = """
            <mapper namespace="com.example.AllParenTagMapper">
                <select id="selectWithParenTags" resultType="com.example.User">
                    select concat(<if test="prefix != null">'PRE-',</if> u.first_name, u.last_name) as full_name
                    from t_user u
                    where u.status = 1
                    <if test="hasGroup">and (u.dept_id = 1</if>
                    <if test="role != null">and u.role = #{role}</if>
                    <if test="hasGroup">)</if>
                </select>
                <insert id="insertBatchLongTuples">
                    insert into t_item(item_id, item_code, item_name)
                    values
                    <foreach collection="items" item="it" separator=",">
                        (#{it.itemId,jdbcType=BIGINT}, #{it.itemCode,jdbcType=VARCHAR}, #{it.itemName,jdbcType=VARCHAR})
                    </foreach>
                </insert>
            </mapper>
            """;

        // 1. AFTER_OPENING + WITH_OPENING + LEFTMOST tags
        SqlFormatterConfig afterCfg = SqlFormatterConfig.defaults();
        afterCfg.getStyle().getAlignment()
            .setParenOpen(ParenOpenAlignment.AFTER_OPENING)
            .setParenClose(ParenCloseAlignment.WITH_OPENING);
        afterCfg.getMybatis().setDynamicTagAlignment(DynamicTagAlignment.LEFTMOST);
        SqlFormatterFacade afterFacade = new SqlFormatterFacade(afterCfg);

        String afterOut = afterFacade.formatMapperXml(xml, "mysql", 60).getFormattedText();
        int concatAfterOpen = columnAt(afterOut, afterOut.indexOf("CONCAT(") + "CONCAT".length());
        int concatAfterFirstArg = columnAt(afterOut, afterOut.indexOf("u.first_name"));
        assertEquals(concatAfterOpen + 1, concatAfterFirstArg);
        assertEquals(concatAfterOpen, columnAt(afterOut, afterOut.indexOf(") AS full_name")));

        int unbalancedParenOpen = columnAt(afterOut, afterOut.indexOf("AND (") + "AND ".length());
        assertEquals(unbalancedParenOpen + 1, columnAt(afterOut, afterOut.indexOf("u.dept_id = 1")));
        assertEquals(unbalancedParenOpen + 1, columnAt(afterOut, afterOut.indexOf("AND u.role = #{role}")));
        assertEquals(unbalancedParenOpen, columnAt(afterOut, afterOut.indexOf(")\n", afterOut.indexOf("AND u.role"))));

        int batchAfterOpen = columnAt(afterOut, afterOut.indexOf("(#{it.itemId"));
        assertEquals(batchAfterOpen + 1, columnAt(afterOut, afterOut.indexOf("#{it.itemName")));
        assertEquals(afterOut, afterFacade.formatMapperXml(afterOut, "mysql", 60).getFormattedText());

        // 2. NEWLINE_INDENT + WITH_OPENING + WITH_SQL tags
        SqlFormatterConfig newlineCfg = SqlFormatterConfig.defaults();
        newlineCfg.getStyle().getAlignment()
            .setParenOpen(ParenOpenAlignment.NEWLINE_INDENT)
            .setParenClose(ParenCloseAlignment.WITH_OPENING);
        newlineCfg.getMybatis().setDynamicTagAlignment(DynamicTagAlignment.WITH_SQL);
        SqlFormatterFacade newlineFacade = new SqlFormatterFacade(newlineCfg);

        String nlOut = newlineFacade.formatMapperXml(xml, "mysql", 60).getFormattedText();
        int concatNlOpen = columnAt(nlOut, nlOut.indexOf("CONCAT(") + "CONCAT".length());
        assertEquals(concatNlOpen + 4, columnAt(nlOut, nlOut.indexOf("'PRE-',")));
        assertEquals(concatNlOpen + 4, columnAt(nlOut, nlOut.indexOf("u.first_name")));
        assertEquals(concatNlOpen, columnAt(nlOut, nlOut.indexOf(") AS full_name")));

        int nlUnbalOpen = columnAt(nlOut, nlOut.indexOf("AND (") + "AND ".length());
        assertEquals(nlUnbalOpen + 4, columnAt(nlOut, nlOut.indexOf("u.dept_id = 1")));
        assertEquals(nlUnbalOpen + 4, columnAt(nlOut, nlOut.indexOf("AND u.role = #{role}")));

        int batchNlOpen = columnAt(nlOut, nlOut.indexOf("(\n", nlOut.indexOf("<foreach")));
        assertEquals(batchNlOpen + 4, columnAt(nlOut, nlOut.indexOf("#{it.itemId")));
        assertEquals(nlOut, newlineFacade.formatMapperXml(nlOut, "mysql", 60).getFormattedText());
    }

    @Test
    public void testSubqueryWhereWithNestedForeachDefaultAlignment() {
        String xml = """
            <mapper namespace="com.example.SubqueryTagMapper">
                <select id="selectLatestByBoxNos" resultType="java.util.Map">
                    SELECT a.id, a.train_no
                    FROM (
                        SELECT a.id, a.train_no, b.id AS box_id
                        FROM te_train_on_way_base_data_info a
                        LEFT JOIN te_ord_order_box b ON a.container_no = b.box_no
                            AND a.pick_up_reference = b.domestic_pickup_code
                        <where>
                            <foreach collection="boxNos" item="boxNo" open=" and a.container_no in (" close=")" separator=",">
                                #{boxNo}
                            </foreach>
                        </where>
                    ) a
                    WHERE a.row_num = 1
                </select>
            </mapper>
            """;

        SqlFormatterFacade defaultFacade = SqlFormatterFacade.createDefault();
        FormatResult res = defaultFacade.formatMapperXml(xml, "mysql");
        assertFalse(res.isDegraded());
        String out = res.getFormattedText();

        int subSelectCol = columnAt(out, out.indexOf("SELECT a.id,", out.indexOf("FROM (")));
        int subFromCol = columnAt(out, out.indexOf("FROM te_train_on_way_base_data_info"));
        int subLeftCol = columnAt(out, out.indexOf("LEFT JOIN te_ord_order_box"));
        int whereOpenCol = columnAt(out, out.indexOf("<where>"));
        int whereCloseCol = columnAt(out, out.indexOf("</where>"));
        int foreachOpenCol = columnAt(out, out.indexOf("<foreach "));
        int foreachCloseCol = columnAt(out, out.indexOf("</foreach>"));
        int boxNoCol = columnAt(out, out.indexOf("#{boxNo}"));

        assertEquals(subSelectCol, subFromCol);
        assertEquals(subSelectCol, subLeftCol);
        assertEquals(subSelectCol, whereOpenCol);
        assertEquals(whereOpenCol, whereCloseCol);
        assertEquals(whereOpenCol + 4, foreachOpenCol);
        assertEquals(foreachOpenCol, foreachCloseCol);
        assertEquals(foreachOpenCol + 4, boxNoCol);
        assertEquals(out, defaultFacade.formatMapperXml(out, "mysql").getFormattedText());
    }

    @Test
    public void testSemicolonAlwaysDoesNotAppendSemicolonToSqlFragmentsOrSelectKey() {
        SqlFormatterConfig cfg = ConfigLoader.loadFromYaml("""
            dialect: mysql
            style:
              semicolon: always
            """);
        SqlFormatterFacade facade = new SqlFormatterFacade(cfg);

        String mapperXml = """
            <mapper namespace="com.example.SemicolonMapper">
                <sql id="Base_Column_List">
                    id, user_name, status
                </sql>

                <select id="findUsers" resultType="com.example.User">
                    select <include refid="Base_Column_List"/> from t_user where status = 1
                </select>

                <insert id="insertUser">
                    <selectKey keyProperty="id" order="AFTER" resultType="long">
                        select last_insert_id()
                    </selectKey>
                    insert into t_user(user_name, status) values (#{userName}, #{status})
                </insert>
            </mapper>""";

        String formatted = facade.formatMapperXml(mapperXml, "mysql").getFormattedText();
        assertTrue("Reusable <sql> fragment must not end with semicolon:\n" + formatted,
            formatted.contains("status\n    </sql>"));
        assertTrue("<selectKey> must not force trailing semicolon under ALWAYS:\n" + formatted,
            formatted.contains("SELECT LAST_INSERT_ID()\n        </selectKey>"));
        assertTrue("Top-level <select> should get trailing semicolon:\n" + formatted,
            formatted.contains("WHERE status = 1;\n    </select>"));
        assertTrue("Top-level <insert> should get trailing semicolon:\n" + formatted,
            formatted.contains("VALUES (#{userName}, #{status});\n    </insert>"));
        assertEquals(formatted, facade.formatMapperXml(formatted, "mysql").getFormattedText());
    }

    @Test
    public void testCliFormatsJavaAndKotlinMapperAnnotations() throws Exception {
        Path root = tempFolder.newFolder("cli-annotations").toPath();
        Path javaMapper = root.resolve("UserJavaMapper.java");
        Path ktMapper = root.resolve("UserKtMapper.kt");

        Files.writeString(javaMapper, """
            package demo;
            import org.apache.ibatis.annotations.Select;
            public interface UserJavaMapper {
                @Select("select id, name from t_user where id = #{id}")
                Object selectById(Long id);
            }
            """, StandardCharsets.UTF_8);

        Files.writeString(ktMapper, """
            package demo
            import org.apache.ibatis.annotations.Update
            interface UserKtMapper {
                @Update(["update t_user", "set name = #{name}", "where id = #{id}"])
                fun updateName(id: Long, name: String): Int
            }
            """, StandardCharsets.UTF_8);

        ByteArrayOutputStream outBuf = new ByteArrayOutputStream();
        ByteArrayOutputStream errBuf = new ByteArrayOutputStream();
        int exit = SqlFormatterCli.execute(
            new String[]{"--mode=format", "--target=" + root, "--dialect=mysql"},
            new PrintStream(outBuf),
            new PrintStream(errBuf)
        );
        assertEquals(0, exit);

        String javaOut = Files.readString(javaMapper, StandardCharsets.UTF_8);
        String ktOut = Files.readString(ktMapper, StandardCharsets.UTF_8);
        assertTrue("Expected formatted Java annotation SQL:\n" + javaOut, javaOut.contains("SELECT id,"));
        assertTrue("Expected formatted Kotlin annotation SQL:\n" + ktOut, ktOut.contains("UPDATE t_user"));

        int checkExit = SqlFormatterCli.execute(
            new String[]{"--mode=check", "--target=" + root, "--dialect=mysql"},
            new PrintStream(outBuf),
            new PrintStream(errBuf)
        );
        assertEquals(0, checkExit);
    }

    @Test
    public void testLeftAlignedLeadingCommaIndependentFromClauseAndCliHelpMultiTarget() throws Exception {
        // #13: keywordAlignment = LEFT + commaPosition = BEFORE uses left-aligned leading comma,
        // and selectColumns = ALWAYS does not force FROM multi-table comma breaks
        SqlFormatterConfig leftCfg = ConfigLoader.loadFromYaml("""
            dialect: mysql
            style:
              newlines:
                selectColumns: always
                commaPosition: before
              alignment:
                keywords: left
            """);
        SqlFormatterFacade leftFacade = new SqlFormatterFacade(leftCfg);
        String formatted = leftFacade.formatSql("select id, name from t_user a, t_dept b where a.dept_id = b.id").getFormattedText();
        assertTrue("Expected left-aligned leading comma without river padding:\n" + formatted,
            formatted.contains("\n, name\n"));
        assertTrue("Expected FROM multi-table clause not forced to break by selectColumns=ALWAYS:\n" + formatted,
            formatted.contains("FROM   t_user a, t_dept b") || formatted.contains("FROM t_user a, t_dept b"));

        // #15: CLI --help exits 0 and multi-target discovers per-target .sqlformat.yml / .sqlformat.json
        ByteArrayOutputStream helpOut = new ByteArrayOutputStream();
        ByteArrayOutputStream helpErr = new ByteArrayOutputStream();
        int helpExit = SqlFormatterCli.execute(new String[]{"--help"}, new PrintStream(helpOut), new PrintStream(helpErr));
        assertEquals(0, helpExit);
        assertTrue(helpOut.toString(StandardCharsets.UTF_8).contains("Usage: SqlFormatterCli"));

        Path dirA = tempFolder.newFolder("target-a").toPath();
        Path dirB = tempFolder.newFolder("target-b").toPath();
        Files.writeString(dirA.resolve(".sqlformat.yml"), "style:\n  case:\n    keywords: lower\n", StandardCharsets.UTF_8);
        Files.writeString(dirB.resolve(".sqlformat.json"), "{\"style\":{\"case\":{\"keywords\":\"upper\"}}}\n", StandardCharsets.UTF_8);
        Path sqlA = dirA.resolve("a.sql");
        Path sqlB = dirB.resolve("b.sql");
        Files.writeString(sqlA, "Select id from t_a;", StandardCharsets.UTF_8);
        Files.writeString(sqlB, "select id from t_b;", StandardCharsets.UTF_8);

        int multiExit = SqlFormatterCli.execute(
            new String[]{"--mode=format", "--target=" + dirA + "," + dirB},
            new PrintStream(new ByteArrayOutputStream()),
            new PrintStream(new ByteArrayOutputStream())
        );
        assertEquals(0, multiExit);
        assertTrue("Expected lower keywords from .sqlformat.yml:\n" + Files.readString(sqlA),
            Files.readString(sqlA, StandardCharsets.UTF_8).contains("select id"));
        assertTrue("Expected upper keywords from .sqlformat.json:\n" + Files.readString(sqlB),
            Files.readString(sqlB, StandardCharsets.UTF_8).contains("SELECT id"));
    }

    @Test
    public void testBranchAndContainerTagBodyIndentModes() {
        String xml = """
            <mapper namespace="com.example.TagBodyIndentMapper">
                <select id="findUsers">
                    select id from t_user
                    <where>
                        <if test="a != null">and a = #{a}</if>
                        <choose>
                            <when test="b == 1">and b = 1</when>
                            <otherwise>and b = 2</otherwise>
                        </choose>
                    </where>
                </select>
                <insert id="insertUser">
                    <selectKey keyProperty="id" order="BEFORE" resultType="long">
                        select 1
                    </selectKey>
                    insert into t_user(id) values (#{id})
                </insert>
            </mapper>
            """;

        // 1. Default (INDENT + INDENT): <if> indents inside <where>, SQL indents inside <if> and <when>, <selectKey> indents SELECT 1
        SqlFormatterConfig defaultCfg = SqlFormatterConfig.defaults();
        assertEquals(com.baomidou.plugin.idea.mybatisx.format.config.DynamicTagBodyIndent.INDENT,
            defaultCfg.resolve().getBranchTagBodyIndent());
        assertEquals(com.baomidou.plugin.idea.mybatisx.format.config.DynamicTagBodyIndent.INDENT,
            defaultCfg.resolve().getContainerTagBodyIndent());
        String indentOut = new SqlFormatterFacade(defaultCfg).formatMapperXml(xml, "mysql").getFormattedText();
        int whereCol = columnAt(indentOut, indentOut.indexOf("<where>"));
        int ifCol = columnAt(indentOut, indentOut.indexOf("<if test=\"a != null\">"));
        int andACol = columnAt(indentOut, indentOut.indexOf("AND a = #{a}"));
        int whenCol = columnAt(indentOut, indentOut.indexOf("<when test=\"b == 1\">"));
        int andB1Col = columnAt(indentOut, indentOut.indexOf("AND b = 1"));
        int selectKeyCol = columnAt(indentOut, indentOut.indexOf("<selectKey"));
        int select1Col = columnAt(indentOut, indentOut.indexOf("SELECT 1"));
        assertEquals(whereCol + 4, ifCol);
        assertEquals(ifCol + 4, andACol);
        assertEquals(whenCol + 4, andB1Col);
        assertEquals(selectKeyCol + 4, select1Col);

        // 2. branchTagBodyIndent=ALIGN + containerTagBodyIndent=INDENT: <if> indents inside <where>, AND a aligns with <if>
        SqlFormatterConfig branchAlignCfg = SqlFormatterConfig.defaults();
        branchAlignCfg.getMybatis().setBranchTagBodyIndent(com.baomidou.plugin.idea.mybatisx.format.config.DynamicTagBodyIndent.ALIGN);
        String branchAlignOut = new SqlFormatterFacade(branchAlignCfg).formatMapperXml(xml, "mysql").getFormattedText();
        int baWhereCol = columnAt(branchAlignOut, branchAlignOut.indexOf("<where>"));
        int baIfCol = columnAt(branchAlignOut, branchAlignOut.indexOf("<if test=\"a != null\">"));
        int baAndACol = columnAt(branchAlignOut, branchAlignOut.indexOf("AND a = #{a}"));
        int baWhenCol = columnAt(branchAlignOut, branchAlignOut.indexOf("<when test=\"b == 1\">"));
        int baAndB1Col = columnAt(branchAlignOut, branchAlignOut.indexOf("AND b = 1"));
        assertEquals(baWhereCol + 4, baIfCol);
        assertEquals(baIfCol, baAndACol);
        assertEquals(baWhenCol, baAndB1Col);

        // 3. Both ALIGN: <if> aligns with <where>, AND a aligns with <if>, SELECT 1 aligns with <selectKey>
        SqlFormatterConfig bothAlignCfg = SqlFormatterConfig.defaults();
        bothAlignCfg.getMybatis()
            .setBranchTagBodyIndent(com.baomidou.plugin.idea.mybatisx.format.config.DynamicTagBodyIndent.ALIGN)
            .setContainerTagBodyIndent(com.baomidou.plugin.idea.mybatisx.format.config.DynamicTagBodyIndent.ALIGN);
        String bothAlignOut = new SqlFormatterFacade(bothAlignCfg).formatMapperXml(xml, "mysql").getFormattedText();
        int bothWhereCol = columnAt(bothAlignOut, bothAlignOut.indexOf("<where>"));
        int bothIfCol = columnAt(bothAlignOut, bothAlignOut.indexOf("<if test=\"a != null\">"));
        int bothAndACol = columnAt(bothAlignOut, bothAlignOut.indexOf("AND a = #{a}"));
        int bothSelectKeyCol = columnAt(bothAlignOut, bothAlignOut.indexOf("<selectKey"));
        int bothSelect1Col = columnAt(bothAlignOut, bothAlignOut.indexOf("SELECT 1"));
        assertEquals(bothWhereCol, bothIfCol);
        assertEquals(bothIfCol, bothAndACol);
        assertEquals(bothSelectKeyCol, bothSelect1Col);
    }

    @Test
    public void testSampleMysqlFormatShowcaseBeforeAfterAndIdempotency() throws Exception {
        Path baseDir = Paths.get("sample/mybatis3-demo/src/main/resources/mapper/format-mysql");
        Path configPath = baseDir.resolve(".sqlformat");
        Path beforeDir = baseDir.resolve("before");
        Path afterDir = baseDir.resolve("after");
        assertTrue("Missing .sqlformat in " + baseDir, Files.isRegularFile(configPath));
        assertTrue("Missing before/ directory in " + baseDir, Files.isDirectory(beforeDir));
        assertTrue("Missing after/ directory in " + baseDir, Files.isDirectory(afterDir));

        SqlFormatterFacade facade = SqlFormatterFacade.fromConfigFile(configPath);
        assertTrue("Expected mysql dialect, got: " + facade.getConfig().getDialect(),
            "mysql".equalsIgnoreCase(facade.getConfig().getDialect()));
        assertEquals(StylePreset.STANDARD, facade.getConfig().getPreset());

        java.util.List<String> expectedFiles = java.util.List.of(
            "01-select-query-joins.xml",
            "02-insert-upsert-batch.xml",
            "03-update-delete.xml",
            "04-dynamic-tags-cdata.xml",
            "05-mysql-functions-cte-window.xml",
            "06-subquery-union-edge-cases.xml"
        );
        try (var beforeStream = Files.list(beforeDir); var afterStream = Files.list(afterDir)) {
            java.util.List<String> actualBefore = beforeStream
                .filter(Files::isRegularFile)
                .map(p -> p.getFileName().toString())
                .sorted()
                .toList();
            java.util.List<String> actualAfter = afterStream
                .filter(Files::isRegularFile)
                .map(p -> p.getFileName().toString())
                .sorted()
                .toList();
            assertEquals(expectedFiles, actualBefore);
            assertEquals(expectedFiles, actualAfter);
        }

        for (String fileName : expectedFiles) {
            String beforeXml = Files.readString(beforeDir.resolve(fileName), StandardCharsets.UTF_8);
            String expectedAfterXml = Files.readString(afterDir.resolve(fileName), StandardCharsets.UTF_8);

            FormatResult formatted = facade.formatMapperXml(beforeXml);
            assertFalse("Unexpected degradation for " + fileName, formatted.isDegraded());
            assertFalse("Unexpected skip for " + fileName, formatted.isSkipped());
            assertTrue("Unexpected warnings for " + fileName + ": " + formatted.getWarnings(), formatted.getWarnings().isEmpty());
            assertEquals(
                "Formatted output mismatch for " + fileName,
                expectedAfterXml.replace("\r\n", "\n"),
                formatted.getFormattedText().replace("\r\n", "\n")
            );

            FormatResult secondPass = facade.formatMapperXml(expectedAfterXml);
            assertEquals(
                "Idempotency failed for " + fileName,
                expectedAfterXml.replace("\r\n", "\n"),
                secondPass.getFormattedText().replace("\r\n", "\n")
            );
        }
    }

    private static int columnAt(String text, int index) {
        assertTrue("Expected substring index >= 0", index >= 0);
        int lastNewline = text.lastIndexOf('\n', index);
        return index - (lastNewline + 1);
    }
}
