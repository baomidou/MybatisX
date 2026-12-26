package com.baomidou.plugin.idea.mybatisx.sqlconvert;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.DataSourceDescriptor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.SchemaDescriptor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.DataSourceRanker;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.DataSourceRanker.RankResult;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.JdbcUrlParser;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.JdbcUrlParser.ParsedJdbcUrl;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.SpringConfigDataSourceScanner;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.SpringConfigDataSourceScanner.ParsedConfigFile;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.SqlTableReferenceExtractor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.SqlTableReferenceExtractor.SqlTableRef;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.XmlDataSourceContext;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.XmlDataSourceContext.JdbcEndpointHint;
import org.junit.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class DataSourceMatchAndRankTest {

    @Test
    public void testJdbcUrlParserCommonDialectsAndWrappers() {
        ParsedJdbcUrl mysql = JdbcUrlParser.parse("jdbc:mysql://192.168.1.10:3306/test_f1_ftw?useUnicode=true&serverTimezone=Asia/Shanghai");
        assertNotNull(mysql);
        assertEquals("mysql", mysql.dbms());
        assertEquals("192.168.1.10", mysql.normalizedHost());
        assertEquals(Integer.valueOf(3306), mysql.effectivePort());
        assertEquals("test_f1_ftw", mysql.database());

        ParsedJdbcUrl wrapped = JdbcUrlParser.parse("jdbc:p6spy:mysql:replication://127.0.0.1/ftw_db?useSSL=false");
        assertNotNull(wrapped);
        assertEquals("mysql", wrapped.dbms());
        assertEquals("localhost", wrapped.normalizedHost());
        assertEquals(Integer.valueOf(3306), wrapped.effectivePort());
        assertEquals("ftw_db", wrapped.database());

        ParsedJdbcUrl pg = JdbcUrlParser.parse("jdbc:postgresql://db.internal:5432/retail?currentSchema=app_retail");
        assertNotNull(pg);
        assertEquals("postgresql", pg.dbms());
        assertEquals("db.internal", pg.normalizedHost());
        assertEquals(Integer.valueOf(5432), pg.effectivePort());
        assertEquals("retail", pg.database());
        assertEquals("app_retail", pg.schema());

        ParsedJdbcUrl mssql = JdbcUrlParser.parse("jdbc:sqlserver://10.0.0.5:1433;databaseName=erp_prod;encrypt=false");
        assertNotNull(mssql);
        assertEquals("sqlserver", mssql.dbms());
        assertEquals("10.0.0.5", mssql.normalizedHost());
        assertEquals(Integer.valueOf(1433), mssql.effectivePort());
        assertEquals("erp_prod", mssql.database());

        ParsedJdbcUrl oracle = JdbcUrlParser.parse("jdbc:oracle:thin:@//10.0.0.8:1521/orclpdb1");
        assertNotNull(oracle);
        assertEquals("oracle", oracle.dbms());
        assertEquals("10.0.0.8", oracle.normalizedHost());
        assertEquals(Integer.valueOf(1521), oracle.effectivePort());
        assertEquals("orclpdb1", oracle.database());
    }

    @Test
    public void testSqlTableReferenceExtractorHandlesJoinsCtesAndQualifiedNames() {
        String xmlBody = """
            <!-- comment referencing FROM fake_table -->
            WITH active_tags AS (
                SELECT tag_uid FROM mrc_asset_tag WHERE deleted = 0
            )
            SELECT fl.workshop_no
            FROM mrc_tag_position tp
            INNER JOIN active_tags atg ON tp.tag_uid = atg.tag_uid
            LEFT JOIN `test_f1_ftw`.`ftw_factory_location` fl ON fl.location_no = tp.location_no
            <where>
                <if test="skuCode != null">
                    AND tp.item_code = #{skuCode}
                </if>
            </where>
            """;

        List<SqlTableRef> refs = SqlTableReferenceExtractor.extractFromRawText(xmlBody);
        assertEquals(3, refs.size());
        assertEquals("mrc_asset_tag", refs.get(0).tableName());
        assertEquals("mrc_tag_position", refs.get(1).tableName());
        assertEquals("test_f1_ftw", refs.get(2).schemaQualifier());
        assertEquals("ftw_factory_location", refs.get(2).tableName());
    }

    @Test
    public void testSpringConfigScannerParsesYamlPlaceholdersAndDynamicDatasources() {
        String yaml = """
            spring:
              application:
                name: dtb-ftw-admin
              profiles:
                active: local
              datasource:
                dynamic:
                  datasource:
                    master:
                      url: jdbc:mysql://${DB_HOST:192.168.10.20}:3306/${DB_NAME:test_f1_ftw}?useUnicode=true
                    slave:
                      url: jdbc:mysql://192.168.10.21:3306/test_f1_ftw_ro
            """;

        ParsedConfigFile parsed = SpringConfigDataSourceScanner.parseContent("application-local.yml", yaml);
        assertEquals("local", parsed.fileProfile());
        assertTrue(parsed.activeProfiles().contains("local"));
        assertTrue(parsed.applicationNames().contains("dtb-ftw-admin"));
        assertEquals(2, parsed.jdbcEntries().size());
        assertEquals("master", parsed.jdbcEntries().get(0).configKey());
        assertEquals("192.168.10.20", parsed.jdbcEntries().get(0).parsedUrl().normalizedHost());
        assertEquals("test_f1_ftw", parsed.jdbcEntries().get(0).parsedUrl().database());
        assertEquals("slave", parsed.jdbcEntries().get(1).configKey());
        assertEquals("test_f1_ftw_ro", parsed.jdbcEntries().get(1).parsedUrl().database());
    }

    @Test
    public void testSpringConfigScannerExtractsCredentialsAcrossFormats() {
        String yaml = """
            spring:
              datasource:
                username: ${DB_USER:base_user}
                password: ${DB_PASS:base_pass}
                dynamic:
                  datasource:
                    master:
                      url: jdbc:mysql://192.168.0.89:3306/test_f1_ftw
                      username: ftw_admin
                      password: ftw_secret#1
                    slave:
                      url: jdbc:mysql://192.168.0.90:3306/test_f1_ftw_ro
                      username: ro_user
                      password: ""
                hikari:
                  jdbc-url: jdbc:postgresql://10.0.0.2:5432/analytics
            ---
            spring:
              config:
                activate:
                  on-profile: dev
              datasource:
                url: jdbc:mysql://127.0.0.1:3306/ruoyi_dev
            """;

        ParsedConfigFile parsedYaml = SpringConfigDataSourceScanner.parseContent("application.yml", yaml);
        assertEquals(4, parsedYaml.jdbcEntries().size());

        assertEquals("ftw_admin", parsedYaml.jdbcEntries().get(0).username());
        assertEquals("ftw_secret#1", parsedYaml.jdbcEntries().get(0).password());

        assertEquals("ro_user", parsedYaml.jdbcEntries().get(1).username());
        assertNull("Explicit empty password should remain null", parsedYaml.jdbcEntries().get(1).password());

        // Hikari jdbc-url falls back to parent spring.datasource.username/password
        assertEquals("base_user", parsedYaml.jdbcEntries().get(2).username());
        assertEquals("base_pass", parsedYaml.jdbcEntries().get(2).password());

        // Profiled document inherits base doc username/password when omitted
        assertEquals("dev", parsedYaml.jdbcEntries().get(3).documentProfile());
        assertEquals("base_user", parsedYaml.jdbcEntries().get(3).username());
        assertEquals("base_pass", parsedYaml.jdbcEntries().get(3).password());

        String props = """
            jdbc.url=jdbc:mysql://127.0.0.1:3306/demo_props?useSSL=false
            jdbc.username=props_user
            jdbc.password=props_pwd
            spring.datasource.url=jdbc:mysql://127.0.0.1:3306/unresolved_env
            spring.datasource.username=${UNRESOLVED_USER}
            spring.datasource.password=${UNRESOLVED_PASS}
            """;
        ParsedConfigFile parsedProps = SpringConfigDataSourceScanner.parseContent("jdbc.properties", props);
        assertEquals(2, parsedProps.jdbcEntries().size());
        assertEquals("props_user", parsedProps.jdbcEntries().get(0).username());
        assertEquals("props_pwd", parsedProps.jdbcEntries().get(0).password());
        assertNull(parsedProps.jdbcEntries().get(1).username());
        assertNull(parsedProps.jdbcEntries().get(1).password());

        String xml = """
            <configuration>
              <environments default="dev">
                <environment id="dev">
                  <dataSource type="POOLED">
                    <property name="url" value="jdbc:mysql://localhost:3306/xml_db?useSSL=false"/>
                    <property name="username" value="xml_user"/>
                    <property name="password" value="xml_pass&amp;1"/>
                  </dataSource>
                </environment>
              </environments>
            </configuration>
            """;
        ParsedConfigFile parsedXml = SpringConfigDataSourceScanner.parseContent("mybatis-config.xml", xml);
        assertEquals(1, parsedXml.jdbcEntries().size());
        assertEquals("xml_user", parsedXml.jdbcEntries().get(0).username());
        assertEquals("xml_pass&1", parsedXml.jdbcEntries().get(0).password());
    }

    @Test
    public void testSingleDataSourceAndSingleSchemaDirectlyFilledIn() {
        DataSourceDescriptor onlyDs = ds("ds-1", "F1", "MySQL", "jdbc:mysql://10.0.0.1:3306", null,
            List.of(schema("test_f1_ftw")));

        RankResult result = DataSourceRanker.rank(
            List.of(onlyDs),
            XmlDataSourceContext.empty("root:/work/dtb-ftw-admin"),
            Map.of(),
            null,
            Map.of(),
            false
        );

        assertNotNull(result.recommendedDataSource());
        assertEquals("ds-1", result.recommendedDataSource().id());
        assertEquals("test_f1_ftw", result.getRecommendedSchema("ds-1"));
    }

    @Test
    public void testSystemSchemasSinkBelowBusinessSchema() {
        DataSourceDescriptor f1 = ds("ds-f1", "F1", "MySQL", "jdbc:mysql://10.0.0.1:3306", "F1",
            List.of(
                schema("information_schema"),
                schema("mysql"),
                schema("performance_schema"),
                schema("sys"),
                schema("test_f1_ftw")
            ));

        RankResult result = DataSourceRanker.rank(
            List.of(f1),
            XmlDataSourceContext.empty("root:/work/app"),
            Map.of(),
            null,
            Map.of(),
            false
        );

        assertEquals("ds-f1", result.recommendedDataSource().id());
        assertEquals("test_f1_ftw", result.getRecommendedSchema("ds-f1"));
        assertEquals("test_f1_ftw", result.rankedDataSources().get(0).schemas().get(0).key());
    }

    @Test
    public void testRanksByProjectConfigHostPortAndDatabase() {
        DataSourceDescriptor pxw = ds("ds-pxw", "PXW", "MySQL", "jdbc:mysql://192.168.1.50:3306", "PXW",
            List.of(schema("information_schema"), schema("test_pxw_erp")));
        DataSourceDescriptor f1 = ds("ds-f1", "F1", "MySQL", "jdbc:mysql://192.168.1.20:3306", "F1",
            List.of(schema("information_schema"), schema("other_db"), schema("test_f1_ftw")));
        DataSourceDescriptor pg = ds("ds-pg", "Analytics", "PostgreSQL", "jdbc:postgresql://192.168.1.99:5432/bi", null,
            List.of(schema("public")));

        ParsedJdbcUrl localUrl = JdbcUrlParser.parse("jdbc:mysql://192.168.1.20:3306/test_f1_ftw?useSSL=false");
        assertNotNull(localUrl);
        XmlDataSourceContext ctx = new XmlDataSourceContext(
            "root:/work/dtb-ftw-admin",
            "dtb-ftw-admin",
            "ftw-module-retail",
            "ftw-module-retail/src/main/resources/mapper/factory/AppFactoryStockMapper.xml",
            "com.dtb.ftw.module.retail.dal.mysql.factory.AppFactoryStockMapper",
            Set.of("dtb-ftw-admin"),
            Set.of(),
            List.of(
                new SqlTableRef(null, "mrc_tag_position"),
                new SqlTableRef(null, "ftw_factory_location")
            ),
            List.of(new JdbcEndpointHint(localUrl, "master", "local", true, 2)),
            Set.of("dtb", "ftw", "retail", "factory")
        );

        RankResult result = DataSourceRanker.rank(
            List.of(pxw, pg, f1),
            ctx,
            Map.of(),
            null,
            Map.of(),
            false
        );

        assertEquals("ds-f1", result.recommendedDataSource().id());
        assertEquals("ds-f1", result.rankedDataSources().get(0).id());
        assertEquals("test_f1_ftw", result.getRecommendedSchema("ds-f1"));
        assertEquals("test_f1_ftw", result.rankedDataSources().get(0).schemas().get(0).key());
    }

    @Test
    public void testRanksByTableHitsEvenWithoutLocalApplicationYml() {
        DataSourceDescriptor dsA = ds("ds-a", "DB-Alpha", "MySQL", "jdbc:mysql://10.0.0.1:3306", null,
            List.of(schema("alpha_db"), schema("beta_db")));
        DataSourceDescriptor dsB = ds("ds-b", "F1", "MySQL", "jdbc:mysql://10.0.0.2:3306", null,
            List.of(schema("archive_db"), schema("test_f1_ftw")));

        XmlDataSourceContext ctx = new XmlDataSourceContext(
            "root:/work/app",
            "unknown-project",
            "mod-a",
            "mapper/StockMapper.xml",
            "com.example.StockMapper",
            Set.of(),
            Set.of(),
            List.of(
                new SqlTableRef(null, "mrc_tag_position"),
                new SqlTableRef(null, "mrc_asset_tag"),
                new SqlTableRef(null, "ftw_factory_location")
            ),
            List.of(),
            Set.of()
        );

        Map<String, Map<String, Integer>> tableHits = Map.of(
            "ds-b", Map.of("test_f1_ftw", 3)
        );

        RankResult result = DataSourceRanker.rank(
            List.of(dsA, dsB),
            ctx,
            tableHits,
            null,
            Map.of(),
            false
        );

        assertEquals("ds-b", result.recommendedDataSource().id());
        assertEquals("ds-b", result.rankedDataSources().get(0).id());
        assertEquals("test_f1_ftw", result.getRecommendedSchema("ds-b"));
        assertEquals("test_f1_ftw", result.rankedDataSources().get(0).schemas().get(0).key());
    }

    @Test
    public void testExplicitSavedPreferenceIsRespectedWhileKeepingHighestRankedFirst() {
        DataSourceDescriptor dsF1 = ds("ds-f1", "F1", "MySQL", "jdbc:mysql://10.0.0.1:3306/test_f1_ftw", null,
            List.of(schema("test_f1_ftw"), schema("test_f1_backup")));
        DataSourceDescriptor dsF2 = ds("ds-f2", "F2", "MySQL", "jdbc:mysql://10.0.0.2:3306/test_f2", null,
            List.of(schema("test_f2")));

        ParsedJdbcUrl url = JdbcUrlParser.parse("jdbc:mysql://10.0.0.1:3306/test_f1_ftw");
        assertNotNull(url);
        XmlDataSourceContext ctx = new XmlDataSourceContext(
            "root:/work/dtb-ftw-admin",
            "dtb-ftw-admin",
            "ftw-module-retail",
            null,
            "",
            Set.of(),
            Set.of(),
            List.of(),
            List.of(new JdbcEndpointHint(url, null, "local", true, 1)),
            Set.of("ftw")
        );

        RankResult result = DataSourceRanker.rank(
            List.of(dsF2, dsF1),
            ctx,
            Map.of(),
            "ds-f2",
            Map.of("ds-f2", "test_f2", "ds-f1", "test_f1_backup"),
            false
        );

        // Ranking still places highest-likelihood F1 first in dropdown,
        // while honoring user's explicit saved preference F2 / test_f2.
        assertEquals("ds-f1", result.rankedDataSources().get(0).id());
        assertEquals("ds-f2", result.recommendedDataSource().id());
        assertEquals("test_f2", result.getRecommendedSchema("ds-f2"));
        assertEquals("test_f1_backup", result.getRecommendedSchema("ds-f1"));
    }

    private static DataSourceDescriptor ds(String id, String name, String dbms, String url, String groupPath, List<SchemaDescriptor> schemas) {
        return new DataSourceDescriptor(id, name, dbms, url, false, null, groupPath, schemas);
    }

    private static SchemaDescriptor schema(String key) {
        return new SchemaDescriptor(key, key, null);
    }
}
