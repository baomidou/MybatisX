package com.baomidou.plugin.idea.mybatisx.sqlconvert.method;

import com.baomidou.plugin.idea.mybatisx.datasource.storage.MybatisXDataSourceState;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.engine.MybatisXmlSqlConverter;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.engine.SqlVariableExtractor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlConversionResult;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlFormatStyle;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlStatementSource;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableSpec;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableType;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableValue;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiMethod;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * IntelliJ PSI integration tests for {@link JavaWrapperPsiParser} and {@link MapperMethodSqlExtractor},
 * covering {@code @Select/@Update} annotations, {@code default} Wrapper/LambdaX/QueryWrapper/BaseMapperX
 * methods, {@code @TableLogic} superclass & YAML detection, constants/enums, complex logic warnings,
 * and XML-bound abstract Mapper methods.
 */
public class MapperMethodSqlExtractorTest extends LightJavaCodeInsightFixtureTestCase {

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        addStubs();
    }

    private void addStubs() {
        myFixture.addClass("""
            package org.apache.ibatis.annotations;
            import java.lang.annotation.*;
            @Retention(RetentionPolicy.RUNTIME)
            public @interface Select { String[] value(); }
            """);
        myFixture.addClass("""
            package org.apache.ibatis.annotations;
            import java.lang.annotation.*;
            @Retention(RetentionPolicy.RUNTIME)
            public @interface Update { String[] value(); }
            """);
        myFixture.addClass("""
            package org.apache.ibatis.annotations;
            import java.lang.annotation.*;
            @Retention(RetentionPolicy.RUNTIME)
            public @interface Insert { String[] value(); }
            """);
        myFixture.addClass("""
            package org.apache.ibatis.annotations;
            import java.lang.annotation.*;
            @Retention(RetentionPolicy.RUNTIME)
            public @interface Delete { String[] value(); }
            """);
        myFixture.addClass("""
            package org.apache.ibatis.annotations;
            import java.lang.annotation.*;
            @Retention(RetentionPolicy.RUNTIME)
            public @interface Param { String value(); }
            """);
        myFixture.addClass("""
            package com.baomidou.mybatisplus.annotation;
            import java.lang.annotation.*;
            @Retention(RetentionPolicy.RUNTIME)
            public @interface TableName { String value() default ""; String schema() default ""; }
            """);
        myFixture.addClass("""
            package com.baomidou.mybatisplus.annotation;
            import java.lang.annotation.*;
            @Retention(RetentionPolicy.RUNTIME)
            public @interface TableId { String value() default ""; }
            """);
        myFixture.addClass("""
            package com.baomidou.mybatisplus.annotation;
            import java.lang.annotation.*;
            @Retention(RetentionPolicy.RUNTIME)
            public @interface TableField { String value() default ""; boolean exist() default true; }
            """);
        myFixture.addClass("""
            package com.baomidou.mybatisplus.annotation;
            import java.lang.annotation.*;
            @Retention(RetentionPolicy.RUNTIME)
            public @interface TableLogic { String value() default ""; String delval() default ""; }
            """);
        myFixture.addClass("""
            package com.baomidou.mybatisplus.core.toolkit.support;
            import java.io.Serializable;
            import java.util.function.Function;
            @FunctionalInterface
            public interface SFunction<T, R> extends Function<T, R>, Serializable {}
            """);
        myFixture.addClass("""
            package com.baomidou.mybatisplus.core.conditions;
            public abstract class Wrapper<T> {}
            """);
        myFixture.addClass("""
            package com.baomidou.mybatisplus.core.conditions.query;
            import com.baomidou.mybatisplus.core.conditions.Wrapper;
            import com.baomidou.mybatisplus.core.toolkit.support.SFunction;
            import java.util.Collection;
            import java.util.function.Consumer;
            public class LambdaQueryWrapper<T> extends Wrapper<T> {
                public <V> LambdaQueryWrapper<T> eq(SFunction<T, V> col, Object val) { return this; }
                public <V> LambdaQueryWrapper<T> eq(boolean cond, SFunction<T, V> col, Object val) { return this; }
                public <V> LambdaQueryWrapper<T> ne(SFunction<T, V> col, Object val) { return this; }
                public <V> LambdaQueryWrapper<T> like(SFunction<T, V> col, Object val) { return this; }
                public <V> LambdaQueryWrapper<T> in(SFunction<T, V> col, Collection<?> val) { return this; }
                public <V> LambdaQueryWrapper<T> in(SFunction<T, V> col, Object... val) { return this; }
                public <V> LambdaQueryWrapper<T> select(SFunction<T, ?>... cols) { return this; }
                public <V> LambdaQueryWrapper<T> orderByDesc(SFunction<T, ?>... cols) { return this; }
                public LambdaQueryWrapper<T> or() { return this; }
                public LambdaQueryWrapper<T> and(Consumer<LambdaQueryWrapper<T>> consumer) { return this; }
                public LambdaQueryWrapper<T> last(String lastSql) { return this; }
            }
            """);
        myFixture.addClass("""
            package com.baomidou.mybatisplus.core.conditions.query;
            import com.baomidou.mybatisplus.core.conditions.Wrapper;
            import java.util.Collection;
            public class QueryWrapper<T> extends Wrapper<T> {
                public QueryWrapper<T> eq(String col, Object val) { return this; }
                public QueryWrapper<T> in(String col, Collection<?> val) { return this; }
                public QueryWrapper<T> orderByAsc(String... cols) { return this; }
            }
            """);
        myFixture.addClass("""
            package com.baomidou.mybatisplus.core.conditions.update;
            import com.baomidou.mybatisplus.core.conditions.Wrapper;
            import com.baomidou.mybatisplus.core.toolkit.support.SFunction;
            public class LambdaUpdateWrapper<T> extends Wrapper<T> {
                public <V> LambdaUpdateWrapper<T> set(SFunction<T, V> col, Object val) { return this; }
                public LambdaUpdateWrapper<T> setSql(String sql) { return this; }
                public <V> LambdaUpdateWrapper<T> eq(SFunction<T, V> col, Object val) { return this; }
            }
            """);
        myFixture.addClass("""
            package com.example.framework.mybatis;
            import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
            import com.baomidou.mybatisplus.core.toolkit.support.SFunction;
            import java.util.Collection;
            public class LambdaQueryWrapperX<T> extends LambdaQueryWrapper<T> {
                public <V> LambdaQueryWrapperX<T> eqIfPresent(SFunction<T, V> col, Object val) { return this; }
                public <V> LambdaQueryWrapperX<T> likeIfPresent(SFunction<T, V> col, String val) { return this; }
                public <V> LambdaQueryWrapperX<T> inIfPresent(SFunction<T, V> col, Collection<?> val) { return this; }
                public <V> LambdaQueryWrapperX<T> betweenIfPresent(SFunction<T, V> col, Object val1, Object val2) { return this; }
                public <V> LambdaQueryWrapperX<T> betweenIfPresent(SFunction<T, V> col, Object[] vals) { return this; }
                @Override public <V> LambdaQueryWrapperX<T> eq(SFunction<T, V> col, Object val) { return this; }
                @Override public <V> LambdaQueryWrapperX<T> ne(SFunction<T, V> col, Object val) { return this; }
                @Override public <V> LambdaQueryWrapperX<T> select(SFunction<T, ?>... cols) { return this; }
                @Override public <V> LambdaQueryWrapperX<T> orderByDesc(SFunction<T, ?>... cols) { return this; }
            }
            """);
        myFixture.addClass("""
            package com.baomidou.mybatisplus.core.mapper;
            import com.baomidou.mybatisplus.core.conditions.Wrapper;
            import java.util.List;
            public interface BaseMapper<T> {
                List<T> selectList(Wrapper<T> queryWrapper);
                T selectOne(Wrapper<T> queryWrapper);
                Long selectCount(Wrapper<T> queryWrapper);
                boolean exists(Wrapper<T> queryWrapper);
                int delete(Wrapper<T> queryWrapper);
                int update(T entity, Wrapper<T> updateWrapper);
            }
            """);
        myFixture.addClass("""
            package com.example.framework.mybatis;
            import com.baomidou.mybatisplus.core.conditions.Wrapper;
            import com.baomidou.mybatisplus.core.mapper.BaseMapper;
            import com.baomidou.mybatisplus.core.toolkit.support.SFunction;
            import java.util.List;
            public interface BaseMapperX<T> extends BaseMapper<T> {
                default List<T> selectList(SFunction<T, ?> field, Object value) { return null; }
                default T selectFirstOne(SFunction<T, ?> field, Object value) { return null; }
                default Object selectPage(Object pageParam, Wrapper<T> queryWrapper) { return null; }
            }
            """);
        myFixture.addClass("""
            package com.example.dal;
            import com.baomidou.mybatisplus.annotation.TableLogic;
            import java.time.LocalDateTime;
            public abstract class BaseDO {
                private LocalDateTime createTime;
                private String updater;
                @TableLogic
                private Boolean deleted;
                public LocalDateTime getCreateTime() { return createTime; }
                public String getUpdater() { return updater; }
                public Boolean getDeleted() { return deleted; }
            }
            """);
        myFixture.addClass("""
            package com.example.dal;
            import com.baomidou.mybatisplus.annotation.TableField;
            import com.baomidou.mybatisplus.annotation.TableId;
            import com.baomidou.mybatisplus.annotation.TableName;
            @TableName("ftw_stocktaking_result_detail")
            public class StocktakingResultDetailDO extends BaseDO {
                @TableId
                private Long id;
                private String taskNo;
                private String skuCode;
                private String stocktakingResult;
                @TableField(exist = false)
                private String transientLabel;
                public Long getId() { return id; }
                public String getTaskNo() { return taskNo; }
                public String getSkuCode() { return skuCode; }
                public String getStocktakingResult() { return stocktakingResult; }
                public StocktakingResultDetailDO setSkuCode(String skuCode) { this.skuCode = skuCode; return this; }
            }
            """);
        myFixture.addClass("""
            package com.example.dal;
            public enum StocktakingResultEnum {
                MATCH("MATCH"),
                GAIN("GAIN"),
                LOSS("LOSS");
                private final String code;
                StocktakingResultEnum(String code) { this.code = code; }
                public String getCode() { return code; }
            }
            """);
        myFixture.addClass("""
            package com.example.dal;
            public class DetailPageReqVO {
                private String taskNo;
                private String skuCode;
                private java.time.LocalDateTime[] createTime;
                public String getTaskNo() { return taskNo; }
                public String getSkuCode() { return skuCode; }
                public java.time.LocalDateTime[] getCreateTime() { return createTime; }
            }
            """);
    }

    public void testScreenshotAnnotationUpdateMethodAndDefaultLambdaXMethods() {
        PsiFile file = myFixture.configureByText(
            "StocktakingResultDetailMapper.java",
            """
            package com.example.mapper;
            import com.example.dal.*;
            import com.example.framework.mybatis.*;
            import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
            import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
            import org.apache.ibatis.annotations.Param;
            import org.apache.ibatis.annotations.Select;
            import org.apache.ibatis.annotations.Update;
            import java.util.*;

            public interface StocktakingResultDetailMapper extends BaseMapperX<StocktakingResultDetailDO> {

                @Update(\"\"\"
                    UPDATE ftw_stocktaking_result_detail d
                    SET d.stocktaking_result = CASE WHEN COALESCE(d.scan_qty, 0) < d.system_qty THEN 'LOSS' ELSE 'GAIN' END,
                        d.updater = #{updater},
                        d.update_time = NOW()
                    WHERE d.deleted = b'0' AND d.task_no = #{taskNo}
                      AND d.sku_code != #{unmatchedSkuCode}
                    \"\"\")
                int updateDetailFromTagSummary(@Param("taskNo") String taskNo,
                                               @Param("updater") String updater,
                                               @Param("unmatchedSkuCode") String unmatchedSkuCode);

                @Select(\"<script>SELECT id, task_no FROM ftw_stocktaking_result_detail <where><if test='taskNo != null'>AND task_no = #{taskNo}</if></where></script>\")
                List<StocktakingResultDetailDO> selectByScript(@Param("taskNo") String taskNo);

                default List<StocktakingResultDetailDO> selectListByTaskNoAndSkuCode(String taskNo, String skuCode) {
                    return selectList(new LambdaQueryWrapperX<StocktakingResultDetailDO>()
                        .eq(StocktakingResultDetailDO::getTaskNo, taskNo)
                        .eqIfPresent(StocktakingResultDetailDO::getSkuCode, skuCode));
                }

                default List<StocktakingResultDetailDO> selectListByTaskNoAndSkuCodes(String taskNo, Collection<String> skuCodes) {
                    return selectList(new LambdaQueryWrapperX<StocktakingResultDetailDO>()
                        .eq(StocktakingResultDetailDO::getTaskNo, taskNo)
                        .inIfPresent(StocktakingResultDetailDO::getSkuCode, skuCodes));
                }

                default List<String> selectDistinctSkuCodes(String taskNo) {
                    return selectList(new LambdaQueryWrapperX<StocktakingResultDetailDO>()
                        .eq(StocktakingResultDetailDO::getTaskNo, taskNo)
                        .eq(StocktakingResultDetailDO::getStocktakingResult, StocktakingResultEnum.MATCH.getCode())
                        .in(StocktakingResultDetailDO::getSkuCode, List.of("A", "B")))
                        .stream().map(StocktakingResultDetailDO::getSkuCode).distinct().toList();
                }

                default Object selectPage(DetailPageReqVO reqVO) {
                    return selectPage(reqVO, new LambdaQueryWrapperX<StocktakingResultDetailDO>()
                        .eqIfPresent(StocktakingResultDetailDO::getTaskNo, reqVO.getTaskNo())
                        .likeIfPresent(StocktakingResultDetailDO::getSkuCode, reqVO.getSkuCode())
                        .betweenIfPresent(StocktakingResultDetailDO::getCreateTime, reqVO.getCreateTime())
                        .orderByDesc(StocktakingResultDetailDO::getId));
                }

                default List<StocktakingResultDetailDO> selectByShortcut(String taskNo) {
                    return selectList(StocktakingResultDetailDO::getTaskNo, taskNo);
                }

                default List<StocktakingResultDetailDO> selectByStringQueryWrapper(String taskNo) {
                    return selectList(new QueryWrapper<StocktakingResultDetailDO>()
                        .eq("task_no", taskNo)
                        .orderByAsc("id"));
                }

                default int updateSkuCode(String taskNo, String newSku) {
                    return update(null, new LambdaUpdateWrapper<StocktakingResultDetailDO>()
                        .set(StocktakingResultDetailDO::getSkuCode, newSku)
                        .eq(StocktakingResultDetailDO::getTaskNo, taskNo));
                }

                default int deleteByTaskNo(String taskNo) {
                    return delete(new LambdaQueryWrapperX<StocktakingResultDetailDO>()
                        .eq(StocktakingResultDetailDO::getTaskNo, taskNo));
                }

                default List<StocktakingResultDetailDO> selectWithEarlyReturnAndFilter(String taskNo) {
                    if (taskNo == null) {
                        return Collections.emptyList();
                    }
                    return selectList(new LambdaQueryWrapperX<StocktakingResultDetailDO>()
                        .eq(StocktakingResultDetailDO::getTaskNo, taskNo))
                        .stream().filter(d -> d.getSkuCode() != null).toList();
                }

                default String helperOnlyMethod(String a) {
                    return a == null ? "" : a.trim();
                }
            }
            """
        );

        PsiClass mapperClass = ((PsiJavaFile) file).getClasses()[0];

        // 1. Screenshot @Update text block with raw '<'
        PsiMethod updateMethod = mapperClass.findMethodsByName("updateDetailFromTagSummary", false)[0];
        MapperMethodSqlExtractor.ExtractedTarget annTarget = MapperMethodSqlExtractor.extract(getProject(), updateMethod);
        assertNotNull(annTarget);
        assertEquals(SqlStatementSource.SourceKind.ANNOTATION, annTarget.source().getSourceKind());
        assertEquals("update", annTarget.source().getTagName());
        assertEquals(SqlVariableType.STRING, annTarget.source().getJavaTypeHints().get("taskNo"));
        List<SqlVariableSpec> annSpecs = SqlVariableExtractor.extract(annTarget.source());
        assertEquals(3, annSpecs.size());
        SqlConversionResult annConv = MybatisXmlSqlConverter.convert(
            annTarget.source(),
            annSpecs,
            Map.of(
                "taskNo", new SqlVariableValue(true, SqlVariableType.STRING, "T001"),
                "updater", new SqlVariableValue(true, SqlVariableType.STRING, "alice"),
                "unmatchedSkuCode", new SqlVariableValue(true, SqlVariableType.STRING, "NONE")
            ),
            SqlFormatStyle.SINGLE_LINE, null, "mysql"
        );
        assertTrue("No XML errors for raw '<' in @Update: " + annConv.getWarnings(), annConv.getWarnings().isEmpty());
        assertTrue(annConv.getExecutableSql().contains("< d.system_qty"));
        assertTrue(annConv.getExecutableSql().contains("d.task_no = 'T001'"));

        // 2. @Select("<script>...") dynamic XML
        PsiMethod scriptMethod = mapperClass.findMethodsByName("selectByScript", false)[0];
        MapperMethodSqlExtractor.ExtractedTarget scriptTarget = MapperMethodSqlExtractor.extract(getProject(), scriptMethod);
        assertNotNull(scriptTarget);
        assertTrue(scriptTarget.source().getRawXmlBody().contains("<if test='taskNo != null'>"));

        // 3. Screenshot default LambdaQueryWrapperX (eq + eqIfPresent + inherited @TableLogic + excluded exist=false)
        PsiMethod defMethod1 = mapperClass.findMethodsByName("selectListByTaskNoAndSkuCode", false)[0];
        MapperMethodSqlExtractor.ExtractedTarget defTarget1 = MapperMethodSqlExtractor.extract(getProject(), defMethod1);
        assertNotNull(defTarget1);
        assertEquals(SqlStatementSource.SourceKind.DEFAULT_WRAPPER, defTarget1.source().getSourceKind());
        assertTrue(defTarget1.source().supportsLogicDeleteSwitching());
        String rawXml1 = defTarget1.source().getRawXmlBody();
        assertTrue("Expected table ftw_stocktaking_result_detail: " + rawXml1, rawXml1.contains("FROM ftw_stocktaking_result_detail"));
        assertTrue("Expected BaseDO superclass column create_time: " + rawXml1, rawXml1.contains("create_time"));
        assertFalse("Transient @TableField(exist=false) field must be excluded: " + rawXml1, rawXml1.contains("transient_label"));
        assertTrue("Expected auto-detected @TableLogic deleted = 0: " + rawXml1, rawXml1.contains("deleted = 0"));
        assertTrue("Expected dynamic <if> for eqIfPresent: " + rawXml1, rawXml1.contains("<if test=\"skuCode != null and skuCode != ''\">"));

        // Live switch to PHYSICAL removes deleted = 0
        SqlStatementSource phys1 = defTarget1.source().withLogicDeleteMode(LogicDeleteMode.PHYSICAL);
        assertFalse(phys1.getRawXmlBody().contains("deleted = 0"));

        // 4. Collection inIfPresent
        PsiMethod defMethod2 = mapperClass.findMethodsByName("selectListByTaskNoAndSkuCodes", false)[0];
        MapperMethodSqlExtractor.ExtractedTarget defTarget2 = MapperMethodSqlExtractor.extract(getProject(), defMethod2);
        assertNotNull(defTarget2);
        assertEquals(SqlVariableType.COLLECTION, defTarget2.source().getJavaTypeHints().get("skuCodes"));
        assertEquals(SqlVariableType.STRING, defTarget2.source().getCollectionElementHints().get("skuCodes"));
        assertTrue(defTarget2.source().getRawXmlBody().contains("<foreach collection=\"skuCodes\""));

        // 5. Enum getter inlining + List.of literal list + stream().map().distinct().toList()
        PsiMethod distinctMethod = mapperClass.findMethodsByName("selectDistinctSkuCodes", false)[0];
        MapperMethodSqlExtractor.ExtractedTarget distinctTarget = MapperMethodSqlExtractor.extract(getProject(), distinctMethod);
        assertNotNull(distinctTarget);
        String distinctXml = distinctTarget.source().getRawXmlBody();
        assertTrue("Expected SELECT DISTINCT sku_code: " + distinctXml, distinctXml.contains("SELECT DISTINCT sku_code"));
        assertTrue("Expected inlined enum getter 'MATCH': " + distinctXml, distinctXml.contains("stocktaking_result = 'MATCH'"));
        assertTrue("Expected inlined List.of('A', 'B'): " + distinctXml, distinctXml.contains("sku_code IN ('A', 'B')"));

        // 6. selectPage with reqVO getter paths + 2-arg betweenIfPresent array
        PsiMethod pageMethod = mapperClass.findMethodsByName("selectPage", false)[0];
        MapperMethodSqlExtractor.ExtractedTarget pageTarget = MapperMethodSqlExtractor.extract(getProject(), pageMethod);
        assertNotNull(pageTarget);
        String pageXml = pageTarget.source().getRawXmlBody();
        assertTrue("Expected reqVO.taskNo variable: " + pageXml, pageXml.contains("#{reqVO.taskNo}"));
        assertTrue("Expected LIKE CONCAT for likeIfPresent: " + pageXml, pageXml.contains("LIKE CONCAT('%', #{reqVO.skuCode}, '%')"));
        assertTrue("Expected split range vars for array betweenIfPresent: " + pageXml,
            pageXml.contains("#{reqVO.createTimeStart}") && pageXml.contains("#{reqVO.createTimeEnd}"));
        assertTrue("Expected ORDER BY id DESC: " + pageXml, pageXml.contains("ORDER BY id DESC"));

        // 7. BaseMapperX shortcut selectList(col, val)
        PsiMethod shortcutMethod = mapperClass.findMethodsByName("selectByShortcut", false)[0];
        MapperMethodSqlExtractor.ExtractedTarget shortcutTarget = MapperMethodSqlExtractor.extract(getProject(), shortcutMethod);
        assertNotNull(shortcutTarget);
        assertTrue(shortcutTarget.source().getRawXmlBody().contains("task_no = #{taskNo}"));

        // 8. String-column QueryWrapper
        PsiMethod qwMethod = mapperClass.findMethodsByName("selectByStringQueryWrapper", false)[0];
        MapperMethodSqlExtractor.ExtractedTarget qwTarget = MapperMethodSqlExtractor.extract(getProject(), qwMethod);
        assertNotNull(qwTarget);
        assertTrue(qwTarget.source().getRawXmlBody().contains("task_no = #{taskNo}"));
        assertTrue(qwTarget.source().getRawXmlBody().contains("ORDER BY id ASC"));

        // 9. LambdaUpdateWrapper
        PsiMethod updWrapperMethod = mapperClass.findMethodsByName("updateSkuCode", false)[0];
        MapperMethodSqlExtractor.ExtractedTarget updTarget = MapperMethodSqlExtractor.extract(getProject(), updWrapperMethod);
        assertNotNull(updTarget);
        assertEquals("update", updTarget.source().getTagName());
        assertTrue(updTarget.source().getRawXmlBody().contains("sku_code = #{newSku}"));

        // 10. delete(wrapper) with @TableLogic -> AUTO=soft UPDATE, PHYSICAL=physical DELETE
        PsiMethod delMethod = mapperClass.findMethodsByName("deleteByTaskNo", false)[0];
        MapperMethodSqlExtractor.ExtractedTarget delTarget = MapperMethodSqlExtractor.extract(getProject(), delMethod);
        assertNotNull(delTarget);
        assertEquals("update", delTarget.source().getTagName());
        assertTrue(delTarget.source().getRawXmlBody().contains("SET deleted = 1"));
        SqlStatementSource delPhysical = delTarget.source().withLogicDeleteMode(LogicDeleteMode.PHYSICAL);
        assertEquals("delete", delPhysical.getTagName());
        assertTrue(delPhysical.getRawXmlBody().startsWith("DELETE FROM ftw_stocktaking_result_detail"));

        // 11. Complex early return + .filter() -> lenient parses with warnings, strict hides inlay
        PsiMethod complexMethod = mapperClass.findMethodsByName("selectWithEarlyReturnAndFilter", false)[0];
        assertTrue(JavaWrapperPsiParser.shouldShowInlay(complexMethod, DefaultMethodParseMode.LENIENT));
        assertFalse(JavaWrapperPsiParser.shouldShowInlay(complexMethod, DefaultMethodParseMode.STRICT));
        Optional<WrapperSqlIr> complexIr = JavaWrapperPsiParser.parse(complexMethod);
        assertTrue(complexIr.isPresent());
        assertTrue(complexIr.get().hasUnsupportedLogic());
        assertTrue("Expected warnings for early return & .filter()", complexIr.get().warnings().size() >= 2);

        // 12. Pure Java default helper method -> never runnable
        PsiMethod helperMethod = mapperClass.findMethodsByName("helperOnlyMethod", false)[0];
        assertFalse(JavaWrapperPsiParser.shouldShowInlay(helperMethod, DefaultMethodParseMode.LENIENT));
        assertNull(MapperMethodSqlExtractor.extract(getProject(), helperMethod));
    }

    public void testXmlBoundAbstractMethodExtraction() {
        myFixture.addFileToProject(
            "mapper/XmlUserMapper.xml",
            """
            <!DOCTYPE mapper PUBLIC "-//mybatis.org//DTD Mapper 3.0//EN" "http://mybatis.org/dtd/mybatis-3-mapper.dtd">
            <mapper namespace="com.example.mapper.XmlUserMapper">
                <select id="findByEmail">
                    SELECT id, email FROM t_user WHERE email = #{email}
                </select>
            </mapper>
            """
        );
        PsiFile javaFile = myFixture.configureByText(
            "XmlUserMapper.java",
            """
            package com.example.mapper;
            import org.apache.ibatis.annotations.Param;
            public interface XmlUserMapper {
                Object findByEmail(@Param("email") String email);
            }
            """
        );
        PsiClass cls = ((PsiJavaFile) javaFile).getClasses()[0];
        PsiMethod method = cls.findMethodsByName("findByEmail", false)[0];
        assertEquals(
            MapperMethodSqlExtractor.MethodSqlKind.XML_BOUND,
            MapperMethodSqlExtractor.classifyJavaMethod(method, DefaultMethodParseMode.LENIENT)
        );
        MapperMethodSqlExtractor.ExtractedTarget target = MapperMethodSqlExtractor.extract(getProject(), method);
        assertNotNull(target);
        assertEquals(SqlStatementSource.SourceKind.XML, target.source().getSourceKind());
        assertEquals("findByEmail", target.source().getStatementId());
        assertTrue(target.source().getRawXmlBody().contains("SELECT id, email FROM t_user"));
    }

    public void testLocalWrapperVarOuterIfNestedAndOrAndGlobalYamlLogicDelete() {
        myFixture.addFileToProject(
            "application.yml",
            """
            mybatis-plus:
              global-config:
                db-config:
                  logic-delete-field: is_deleted
                  logic-delete-value: 1
                  logic-not-delete-value: 0
            """
        );
        myFixture.addClass("""
            package com.example.dal;
            import com.baomidou.mybatisplus.annotation.TableName;
            @TableName("t_plain_item")
            public class PlainItemDO {
                private Long id;
                private String code;
                private String name;
                private Integer isDeleted;
                public Long getId() { return id; }
                public String getCode() { return code; }
                public String getName() { return name; }
                public Integer getIsDeleted() { return isDeleted; }
            }
            """);
        PsiFile file = myFixture.configureByText(
            "PlainItemMapper.java",
            """
            package com.example.mapper;
            import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
            import com.baomidou.mybatisplus.core.mapper.BaseMapper;
            import com.example.dal.PlainItemDO;
            import java.util.List;

            public interface PlainItemMapper extends BaseMapper<PlainItemDO> {
                default List<PlainItemDO> searchItems(String code, String kw) {
                    LambdaQueryWrapper<PlainItemDO> wrapper = new LambdaQueryWrapper<>();
                    if (code != null) {
                        wrapper.eq(PlainItemDO::getCode, code);
                    }
                    wrapper.and(w -> w.eq(PlainItemDO::getCode, kw).or().like(PlainItemDO::getName, kw));
                    return selectList(wrapper);
                }
            }
            """
        );
        PsiClass cls = ((PsiJavaFile) file).getClasses()[0];
        PsiMethod method = cls.findMethodsByName("searchItems", false)[0];
        MapperMethodSqlExtractor.ExtractedTarget target = MapperMethodSqlExtractor.extract(getProject(), method);
        assertNotNull(target);
        String xml = target.source().getRawXmlBody();
        assertTrue("Expected global application.yml logic-delete is_deleted = 0: " + xml, xml.contains("is_deleted = 0"));
        assertTrue("Expected outer if folded into <if test=\"code != null\">: " + xml, xml.contains("<if test=\"code != null\">"));
        assertTrue("Expected nested OR group inside <trim>: " + xml, xml.contains("OR name LIKE CONCAT('%', #{kw}, '%')"));

        // Verify live conversion with code disabled and kw enabled
        List<SqlVariableSpec> specs = SqlVariableExtractor.extract(target.source());
        Map<String, SqlVariableValue> vals = new LinkedHashMap<>();
        vals.put("code", new SqlVariableValue(false, SqlVariableType.STRING, ""));
        vals.put("kw", new SqlVariableValue(true, SqlVariableType.STRING, "bolt"));
        SqlConversionResult res = MybatisXmlSqlConverter.convert(target.source(), specs, vals, SqlFormatStyle.SINGLE_LINE, null, "mysql");
        assertTrue(res.getWarnings().isEmpty());
        String sql = res.getExecutableSql();
        assertTrue(sql.contains("is_deleted = 0"));
        assertTrue(sql.contains("(code = 'bolt' OR name LIKE CONCAT('%', 'bolt', '%'))"));
    }

    public void testConvertXmlToSqlIntentionAvailableInsideJavaMapperMethods() {
        PsiFile file = myFixture.configureByText(
            "IntentionDemoMapper.java",
            """
            package com.example.mapper;
            import com.example.dal.StocktakingResultDetailDO;
            import com.example.framework.mybatis.BaseMapperX;
            import com.example.framework.mybatis.LambdaQueryWrapperX;
            import org.apache.ibatis.annotations.Select;
            import java.util.List;

            public interface IntentionDemoMapper extends BaseMapperX<StocktakingResultDetailDO> {
                @Select("SELECT id FROM ftw_stocktaking_result_detail WHERE task_no = #{taskNo}")
                List<StocktakingResultDetailDO> findByAnn(String taskNo);

                default List<StocktakingResultDetailDO> findByDef(String taskNo) {
                    return selectList(new LambdaQueryWrapperX<StocktakingResultDetailDO>()
                        .eq(StocktakingResultDetailDO::getTaskNo, taskNo));
                }
            }
            """
        );
        com.baomidou.plugin.idea.mybatisx.sqlconvert.ide.ConvertXmlToSqlIntention intention =
            new com.baomidou.plugin.idea.mybatisx.sqlconvert.ide.ConvertXmlToSqlIntention();

        int annOffset = file.getText().indexOf("SELECT id");
        myFixture.getEditor().getCaretModel().moveToOffset(annOffset);
        assertTrue("Intention must be available inside @Select literal", intention.isAvailable(getProject(), myFixture.getEditor(), file));

        int defOffset = file.getText().indexOf("getTaskNo");
        myFixture.getEditor().getCaretModel().moveToOffset(defOffset);
        assertTrue("Intention must be available inside default Wrapper method", intention.isAvailable(getProject(), myFixture.getEditor(), file));
    }

    public void testStaticFactoryAndValueObjectAccessorEvaluation() {
        myFixture.addClass("""
            package com.example.dal;
            import com.baomidou.mybatisplus.annotation.TableName;
            @TableName("t_generic_item")
            public class GenericItemDO {
                private Long id;
                private String code;
                private String tag;
                public Long getId() { return id; }
                public String getCode() { return code; }
                public String getTag() { return tag; }
            }
            """);
        myFixture.addClass("""
            package com.example.value;
            public final class ItemCode {
                private static final String FALLBACK_VALUE = "FALLBACK";
                public static final ItemCode SPECIAL = new ItemCode("SPECIAL_VAL");
                private static final ItemCode UNKNOWN = new ItemCode("UNKNOWN");
                private static final ItemCode DEFAULT_ITEM = of("DEFAULT");

                private final String value;

                public ItemCode(String value) {
                    this.value = value;
                }

                public static ItemCode of(String value) {
                    return new ItemCode(value);
                }

                public static ItemCode unknown() {
                    return UNKNOWN;
                }

                public static ItemCode defaultItem() {
                    return DEFAULT_ITEM;
                }

                public static String fallbackCode() {
                    return FALLBACK_VALUE;
                }

                public String value() {
                    return value;
                }
            }
            """);
        PsiFile file = myFixture.configureByText(
            "GenericItemMapper.java",
            """
            package com.example.mapper;
            import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
            import com.baomidou.mybatisplus.core.mapper.BaseMapper;
            import com.example.dal.GenericItemDO;
            import com.example.value.ItemCode;
            import java.util.List;

            public interface GenericItemMapper extends BaseMapper<GenericItemDO> {
                default List<GenericItemDO> findUnknown() {
                    return selectList(new LambdaQueryWrapper<GenericItemDO>()
                        .eq(GenericItemDO::getCode, ItemCode.unknown().value()));
                }

                default List<GenericItemDO> findDefaultViaFactory() {
                    return selectList(new LambdaQueryWrapper<GenericItemDO>()
                        .eq(GenericItemDO::getCode, ItemCode.defaultItem().value()));
                }

                default List<GenericItemDO> findSpecialField() {
                    return selectList(new LambdaQueryWrapper<GenericItemDO>()
                        .eq(GenericItemDO::getCode, ItemCode.SPECIAL.value()));
                }

                default List<GenericItemDO> findFallbackMethod() {
                    return selectList(new LambdaQueryWrapper<GenericItemDO>()
                        .eq(GenericItemDO::getTag, ItemCode.fallbackCode()));
                }
            }
            """
        );
        PsiClass cls = ((PsiJavaFile) file).getClasses()[0];

        assertConstantResolved(cls, "findUnknown", "code = 'UNKNOWN'");
        assertConstantResolved(cls, "findDefaultViaFactory", "code = 'DEFAULT'");
        assertConstantResolved(cls, "findSpecialField", "code = 'SPECIAL_VAL'");
        assertConstantResolved(cls, "findFallbackMethod", "tag = 'FALLBACK'");
    }

    private void assertConstantResolved(PsiClass mapperClass, String methodName, String expectedSqlFragment) {
        PsiMethod method = mapperClass.findMethodsByName(methodName, false)[0];
        Optional<WrapperSqlIr> irOpt = JavaWrapperPsiParser.parse(method);
        assertTrue("Expected parsed IR for " + methodName, irOpt.isPresent());
        assertTrue("Expected no fallback warnings for " + methodName + ", got: " + irOpt.get().warnings(),
            irOpt.get().warnings().isEmpty());
        MapperMethodSqlExtractor.ExtractedTarget target = MapperMethodSqlExtractor.extract(getProject(), method);
        assertNotNull("Expected extracted target for " + methodName, target);
        String xml = target.source().getRawXmlBody();
        assertTrue("Expected '" + expectedSqlFragment + "' in: " + xml, xml.contains(expectedSqlFragment));
    }
}
