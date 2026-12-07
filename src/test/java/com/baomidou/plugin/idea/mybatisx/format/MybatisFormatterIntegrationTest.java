package com.baomidou.plugin.idea.mybatisx.format;

import com.baomidou.plugin.idea.mybatisx.format.cli.SqlFormatterCli;
import com.baomidou.plugin.idea.mybatisx.format.config.ConfigLoader;
import com.baomidou.plugin.idea.mybatisx.format.config.SqlFormatterConfig;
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
        assertTrue(formatted.contains("AND title LIKE CONCAT('%', #{title, jdbcType=VARCHAR}, '%')"));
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

        // With 100-col adaptive editor width: VALUES and <foreach> tuples wrap within 100 chars
        FormatResult narrow = facade.formatMapperXml(xml, "mysql", 100);
        assertFalse(narrow.isDegraded());
        for (String line : narrow.getFormattedText().split("\n")) {
            if (line.contains("#{")) {
                assertTrue("Line exceeded 100 chars: " + line, line.length() <= 100);
            }
        }
        assertEquals(narrow.getFormattedText(), facade.formatMapperXml(narrow.getFormattedText(), "mysql", 100).getFormattedText());

        // With 220-col wide editor width: tuples remain compact single lines
        FormatResult wide = facade.formatMapperXml(xml, "mysql", 220);
        assertTrue(wide.getFormattedText().contains(
            "(#{item.id,jdbcType=NUMERIC}, #{item.title,jdbcType=VARCHAR}, #{item.content,jdbcType=VARCHAR}, #{item.money,jdbcType=DECIMAL}, #{item.age,jdbcType=NUMERIC}, #{item.createTime,jdbcType=TIMESTAMP})"
        ));
        assertEquals(wide.getFormattedText(), facade.formatMapperXml(wide.getFormattedText(), "mysql", 220).getFormattedText());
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
}
