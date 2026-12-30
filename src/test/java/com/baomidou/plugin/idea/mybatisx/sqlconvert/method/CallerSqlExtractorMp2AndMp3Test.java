package com.baomidou.plugin.idea.mybatisx.sqlconvert.method;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.engine.MybatisXmlSqlConverter;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.engine.SqlVariableExtractor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.XmlDataSourceContext;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.XmlDataSourceContextResolver;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlConversionResult;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlFormatStyle;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlStatementSource;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableSpec;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableType;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableValue;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Comprehensive caller-site SQL extraction tests covering MyBatis-Plus 2 ({@code BaseMapper},
 * {@code EntityWrapper}, {@code Condition}, {@code RowBounds}, {@code selectOne(entity)},
 * {@code insertAllColumn}, {@code updateAllColumnById}, {@code updateForSet}) and MyBatis-Plus 3
 * ({@code BaseMapper}, {@code LambdaQueryWrapper}, {@code Page}, {@code ServiceImpl} {@code baseMapper}
 * & {@code lambdaQuery()...list()/page()}, {@code ChainWrappers}, {@code Db}), plus custom Mapper
 * literal argument prefill and Service {@code @DS} propagation.
 */
public class CallerSqlExtractorMp2AndMp3Test extends LightJavaCodeInsightFixtureTestCase {

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        addCommonMybatisAndMp2Mp3Stubs();
    }

    private void addCommonMybatisAndMp2Mp3Stubs() {
        // MyBatis core annotations & RowBounds
        myFixture.addClass("""
            package org.apache.ibatis.annotations;
            import java.lang.annotation.*;
            @Retention(RetentionPolicy.RUNTIME)
            public @interface Param { String value(); }
            """);
        myFixture.addClass("""
            package org.apache.ibatis.annotations;
            import java.lang.annotation.*;
            @Retention(RetentionPolicy.RUNTIME)
            public @interface Select { String[] value(); }
            """);
        myFixture.addClass("""
            package org.apache.ibatis.session;
            public class RowBounds {
                public static final int NO_ROW_OFFSET = 0;
                public static final int NO_ROW_LIMIT = Integer.MAX_VALUE;
                public RowBounds() {}
                public RowBounds(int offset, int limit) {}
            }
            """);
        myFixture.addClass("""
            package com.baomidou.dynamic.datasource.annotation;
            import java.lang.annotation.*;
            @Retention(RetentionPolicy.RUNTIME)
            public @interface DS { String value(); }
            """);

        // ===================== MyBatis-Plus 2.x stubs =====================
        myFixture.addClass("""
            package com.baomidou.mybatisplus.annotations;
            import java.lang.annotation.*;
            @Retention(RetentionPolicy.RUNTIME)
            public @interface TableName { String value() default ""; }
            """);
        myFixture.addClass("""
            package com.baomidou.mybatisplus.annotations;
            import java.lang.annotation.*;
            @Retention(RetentionPolicy.RUNTIME)
            public @interface TableId { String value() default ""; }
            """);
        myFixture.addClass("""
            package com.baomidou.mybatisplus.annotations;
            import java.lang.annotation.*;
            @Retention(RetentionPolicy.RUNTIME)
            public @interface TableField { String value() default ""; boolean exist() default true; }
            """);
        myFixture.addClass("""
            package com.baomidou.mybatisplus.annotations;
            import java.lang.annotation.*;
            @Retention(RetentionPolicy.RUNTIME)
            public @interface TableLogic { String value() default ""; String delval() default ""; }
            """);
        myFixture.addClass("""
            package com.baomidou.mybatisplus.mapper;
            import java.util.Collection;
            public abstract class Wrapper<T> {
                public Wrapper<T> eq(String column, Object params) { return this; }
                public Wrapper<T> eq(boolean condition, String column, Object params) { return this; }
                public Wrapper<T> ge(String column, Object params) { return this; }
                public Wrapper<T> like(String column, String value) { return this; }
                public Wrapper<T> in(String column, Collection<?> value) { return this; }
                public Wrapper<T> where(String sqlWhere, Object... params) { return this; }
                public Wrapper<T> and(String sqlAnd, Object... params) { return this; }
                public Wrapper<T> andNew() { return this; }
                public Wrapper<T> andNew(String sqlAnd, Object... params) { return this; }
                public Wrapper<T> or() { return this; }
                public Wrapper<T> or(String sqlOr, Object... params) { return this; }
                public Wrapper<T> orNew() { return this; }
                public Wrapper<T> orNew(String sqlOr, Object... params) { return this; }
                public Wrapper<T> setSqlSelect(String... columns) { return this; }
                public Wrapper<T> orderBy(String columns) { return this; }
                public Wrapper<T> orderBy(String columns, boolean isAsc) { return this; }
                public Wrapper<T> orderAsc(Collection<String> columns) { return this; }
                public Wrapper<T> orderDesc(Collection<String> columns) { return this; }
                public Wrapper<T> last(String limit) { return this; }
            }
            """);
        myFixture.addClass("""
            package com.baomidou.mybatisplus.mapper;
            public class EntityWrapper<T> extends Wrapper<T> {
                public EntityWrapper() {}
                public EntityWrapper(T entity) {}
            }
            """);
        myFixture.addClass("""
            package com.baomidou.mybatisplus.mapper;
            public class Condition extends Wrapper<Object> {
                public static Condition create() { return new Condition(); }
                public static Wrapper wrapper() { return new Condition(); }
            }
            """);
        myFixture.addClass("""
            package com.baomidou.mybatisplus.mapper;
            import org.apache.ibatis.session.RowBounds;
            import java.io.Serializable;
            import java.util.Collection;
            import java.util.List;
            import java.util.Map;
            public interface BaseMapper<T> {
                Integer insert(T entity);
                Integer insertAllColumn(T entity);
                Integer deleteById(Serializable id);
                Integer deleteByMap(Map<String, Object> columnMap);
                Integer delete(Wrapper<T> wrapper);
                Integer deleteBatchIds(Collection<? extends Serializable> idList);
                Integer updateById(T entity);
                Integer updateAllColumnById(T entity);
                Integer update(T entity, Wrapper<T> wrapper);
                Integer updateForSet(String setStr, Wrapper<T> wrapper);
                T selectById(Serializable id);
                List<T> selectBatchIds(Collection<? extends Serializable> idList);
                List<T> selectByMap(Map<String, Object> columnMap);
                T selectOne(T entity);
                Integer selectCount(Wrapper<T> wrapper);
                List<T> selectList(Wrapper<T> wrapper);
                List<Map<String, Object>> selectMaps(Wrapper<T> wrapper);
                List<Object> selectObjs(Wrapper<T> wrapper);
                List<T> selectPage(RowBounds rowBounds, Wrapper<T> wrapper);
                List<Map<String, Object>> selectMapsPage(RowBounds rowBounds, Wrapper<T> wrapper);
            }
            """);

        // ===================== MyBatis-Plus 3.x stubs =====================
        myFixture.addClass("""
            package com.baomidou.mybatisplus.annotation;
            import java.lang.annotation.*;
            @Retention(RetentionPolicy.RUNTIME)
            public @interface TableName { String value() default ""; }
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
            package com.baomidou.mybatisplus.core.metadata;
            public interface IPage<T> {}
            """);
        myFixture.addClass("""
            package com.baomidou.mybatisplus.extension.plugins.pagination;
            import com.baomidou.mybatisplus.core.metadata.IPage;
            public class Page<T> implements IPage<T> {
                public Page() {}
                public Page(long current, long size) {}
                public static <T> Page<T> of(long current, long size) { return new Page<>(current, size); }
                public Page<T> setCurrent(long current) { return this; }
                public Page<T> setSize(long size) { return this; }
            }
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
            public class LambdaQueryWrapper<T> extends Wrapper<T> {
                public LambdaQueryWrapper() {}
                public LambdaQueryWrapper(T entity) {}
                public LambdaQueryWrapper(Class<T> entityClass) {}
                public <V> LambdaQueryWrapper<T> eq(SFunction<T, V> col, Object val) { return this; }
                public <V> LambdaQueryWrapper<T> eq(boolean cond, SFunction<T, V> col, Object val) { return this; }
                public <V> LambdaQueryWrapper<T> like(SFunction<T, V> col, Object val) { return this; }
                public <V> LambdaQueryWrapper<T> in(SFunction<T, V> col, Collection<?> val) { return this; }
                public <V> LambdaQueryWrapper<T> orderByDesc(SFunction<T, ?>... cols) { return this; }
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
            package com.baomidou.mybatisplus.core.toolkit;
            import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
            import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
            public final class Wrappers {
                public static <T> LambdaQueryWrapper<T> lambdaQuery() { return new LambdaQueryWrapper<>(); }
                public static <T> LambdaQueryWrapper<T> lambdaQuery(Class<T> cls) { return new LambdaQueryWrapper<>(cls); }
                public static <T> LambdaUpdateWrapper<T> lambdaUpdate() { return new LambdaUpdateWrapper<>(); }
            }
            """);
        myFixture.addClass("""
            package com.baomidou.mybatisplus.core.mapper;
            import com.baomidou.mybatisplus.core.conditions.Wrapper;
            import com.baomidou.mybatisplus.core.metadata.IPage;
            import java.io.Serializable;
            import java.util.Collection;
            import java.util.List;
            import java.util.Map;
            public interface BaseMapper<T> {
                int insert(T entity);
                int deleteById(Serializable id);
                int deleteById(T entity);
                int deleteByIds(Collection<?> idList);
                int deleteByMap(Map<String, Object> columnMap);
                int delete(Wrapper<T> queryWrapper);
                int updateById(T entity);
                int update(T entity, Wrapper<T> updateWrapper);
                int update(Wrapper<T> updateWrapper);
                T selectById(Serializable id);
                List<T> selectByIds(Collection<? extends Serializable> idList);
                List<T> selectByMap(Map<String, Object> columnMap);
                T selectOne(Wrapper<T> queryWrapper);
                default T selectOne(Wrapper<T> queryWrapper, boolean throwEx) { return null; }
                boolean exists(Wrapper<T> queryWrapper);
                Long selectCount(Wrapper<T> queryWrapper);
                List<T> selectList(Wrapper<T> queryWrapper);
                <P extends IPage<T>> P selectPage(P page, Wrapper<T> queryWrapper);
            }
            """);
        myFixture.addClass("""
            package com.baomidou.mybatisplus.extension.conditions.query;
            import com.baomidou.mybatisplus.core.metadata.IPage;
            import com.baomidou.mybatisplus.core.toolkit.support.SFunction;
            import java.util.List;
            import java.util.Optional;
            public class LambdaQueryChainWrapper<T> {
                public <V> LambdaQueryChainWrapper<T> eq(SFunction<T, V> col, Object val) { return this; }
                public <V> LambdaQueryChainWrapper<T> like(SFunction<T, V> col, Object val) { return this; }
                public List<T> list() { return List.of(); }
                public T one() { return null; }
                public Optional<T> oneOpt() { return Optional.empty(); }
                public Long count() { return 0L; }
                public boolean exists() { return false; }
                public <P extends IPage<T>> P page(P page) { return page; }
            }
            """);
        myFixture.addClass("""
            package com.baomidou.mybatisplus.extension.conditions.update;
            import com.baomidou.mybatisplus.core.toolkit.support.SFunction;
            public class LambdaUpdateChainWrapper<T> {
                public <V> LambdaUpdateChainWrapper<T> set(SFunction<T, V> col, Object val) { return this; }
                public <V> LambdaUpdateChainWrapper<T> eq(SFunction<T, V> col, Object val) { return this; }
                public boolean update() { return true; }
                public boolean update(T entity) { return true; }
                public boolean remove() { return true; }
            }
            """);
        myFixture.addClass("""
            package com.baomidou.mybatisplus.extension.toolkit;
            import com.baomidou.mybatisplus.core.mapper.BaseMapper;
            import com.baomidou.mybatisplus.extension.conditions.query.LambdaQueryChainWrapper;
            import com.baomidou.mybatisplus.extension.conditions.update.LambdaUpdateChainWrapper;
            public final class ChainWrappers {
                public static <T> LambdaQueryChainWrapper<T> lambdaQueryChain(BaseMapper<T> mapper) {
                    return new LambdaQueryChainWrapper<>();
                }
                public static <T> LambdaUpdateChainWrapper<T> lambdaUpdateChain(BaseMapper<T> mapper) {
                    return new LambdaUpdateChainWrapper<>();
                }
            }
            """);
        myFixture.addClass("""
            package com.baomidou.mybatisplus.extension.toolkit;
            import com.baomidou.mybatisplus.extension.conditions.query.LambdaQueryChainWrapper;
            import com.baomidou.mybatisplus.extension.conditions.update.LambdaUpdateChainWrapper;
            public final class Db {
                public static <T> LambdaQueryChainWrapper<T> lambdaQuery(Class<T> entityClass) {
                    return new LambdaQueryChainWrapper<>();
                }
                public static <T> LambdaUpdateChainWrapper<T> lambdaUpdate(Class<T> entityClass) {
                    return new LambdaUpdateChainWrapper<>();
                }
            }
            """);
        myFixture.addClass("""
            package com.baomidou.mybatisplus.extension.service;
            import com.baomidou.mybatisplus.extension.conditions.query.LambdaQueryChainWrapper;
            import com.baomidou.mybatisplus.extension.conditions.update.LambdaUpdateChainWrapper;
            public interface IService<T> {
                default LambdaQueryChainWrapper<T> lambdaQuery() { return new LambdaQueryChainWrapper<>(); }
                default LambdaUpdateChainWrapper<T> lambdaUpdate() { return new LambdaUpdateChainWrapper<>(); }
            }
            """);
        myFixture.addClass("""
            package com.baomidou.mybatisplus.extension.service.impl;
            import com.baomidou.mybatisplus.core.mapper.BaseMapper;
            import com.baomidou.mybatisplus.extension.service.IService;
            public class ServiceImpl<M extends BaseMapper<T>, T> implements IService<T> {
                protected M baseMapper;
                public M getBaseMapper() { return baseMapper; }
            }
            """);
    }

    public void testMybatisPlus2CallerEntityWrapperCrudAndRowBounds() {
        myFixture.addClass("""
            package com.example.mp2;
            import com.baomidou.mybatisplus.annotations.*;
            @TableName("mp2_blog")
            public class Mp2Blog {
                @TableId("blog_id")
                private Long id;
                private String title;
                @TableField("view_count")
                private Integer viewCount;
                @TableLogic(value = "0", delval = "1")
                private Integer deleted;

                public Long getId() { return id; }
                public void setId(Long id) { this.id = id; }
                public String getTitle() { return title; }
                public void setTitle(String title) { this.title = title; }
                public Integer getViewCount() { return viewCount; }
                public void setViewCount(Integer viewCount) { this.viewCount = viewCount; }
            }
            """);
        myFixture.addClass("""
            package com.example.mp2;
            import com.baomidou.mybatisplus.mapper.BaseMapper;
            public interface Mp2BlogMapper extends BaseMapper<Mp2Blog> {}
            """);

        PsiFile serviceFile = myFixture.configureByText("Mp2BlogManager.java", """
            package com.example.mp2;
            import com.baomidou.mybatisplus.mapper.Condition;
            import com.baomidou.mybatisplus.mapper.EntityWrapper;
            import org.apache.ibatis.session.RowBounds;
            import java.util.HashMap;
            import java.util.List;
            import java.util.Map;

            public class Mp2BlogManager {
                private Mp2BlogMapper blogMapper;

                public List<Mp2Blog> queryMp2(String keyword, Integer minViews) {
                    EntityWrapper<Mp2Blog> ew = new EntityWrapper<>();
                    ew.setSqlSelect("blog_id, title")
                      .eq("title", "hello")
                      .where("view_count >= {0}", minViews)
                      .orNew("title = {0}", "featured")
                      .orderBy("blog_id DESC");
                    if (keyword != null) {
                        ew.like("title", keyword);
                    }
                    return blogMapper.selectPage(new RowBounds(20, 10), ew);
                }

                public Mp2Blog findOneByEntity() {
                    Mp2Blog probe = new Mp2Blog();
                    probe.setTitle("exact");
                    probe.setViewCount(5);
                    return blogMapper.selectOne(probe);
                }

                public void writeOperations() {
                    Mp2Blog b = new Mp2Blog();
                    b.setId(99L);
                    b.setTitle("mp2-post");
                    blogMapper.insert(b);
                    blogMapper.insertAllColumn(b);
                    blogMapper.updateAllColumnById(b);
                    blogMapper.updateForSet("view_count = view_count + 1", Condition.create().eq("blog_id", 99L));

                    Map<String, Object> cm = new HashMap<>();
                    cm.put("title", "obsolete");
                    blogMapper.deleteByMap(cm);
                }
            }
            """);

        // 1. MP2 EntityWrapper + RowBounds(20, 10) -> LIMIT 10 OFFSET 20 + @TableLogic
        String sqlPage = extractAndRenderSingleLine(serviceFile, "blogMapper.selectPage", Map.of(
            "minViews", new SqlVariableValue(true, SqlVariableType.NUMBER, "100"),
            "keyword", new SqlVariableValue(true, SqlVariableType.STRING, "mybatis")
        ));
        assertTrue("Expected explicit select columns: " + sqlPage, sqlPage.contains("SELECT blog_id, title FROM mp2_blog"));
        assertTrue("Expected @TableLogic deleted = 0: " + sqlPage, sqlPage.contains("deleted = 0"));
        assertTrue("Expected where {0} substitution: " + sqlPage, sqlPage.contains("view_count >= 100"));
        assertTrue("Expected orNew group: " + sqlPage, sqlPage.toUpperCase(Locale.ROOT).contains("OR "));
        assertTrue("Expected conditional like: " + sqlPage, sqlPage.contains("CONCAT('%', 'mybatis', '%')"));
        assertTrue("Expected ORDER BY blog_id DESC: " + sqlPage, sqlPage.toUpperCase(Locale.ROOT).contains("ORDER BY BLOG_ID DESC"));
        assertTrue("Expected RowBounds LIMIT 10 OFFSET 20: " + sqlPage, sqlPage.toUpperCase(Locale.ROOT).contains("LIMIT 10 OFFSET 20"));

        // 2. MP2 selectOne(T entity) -> equality WHERE on probe fields
        String sqlOne = extractAndRenderSingleLine(serviceFile, "blogMapper.selectOne", Map.of());
        assertTrue("Expected probe title = 'exact': " + sqlOne, sqlOne.contains("title = 'exact'"));
        assertTrue("Expected probe view_count = 5: " + sqlOne, sqlOne.contains("view_count = 5"));

        // 3. MP2 insert vs insertAllColumn
        String sqlInsert = extractAndRenderSingleLine(serviceFile, "blogMapper.insert(b)", Map.of());
        assertTrue("Selective insert should only include set fields: " + sqlInsert,
            sqlInsert.contains("INSERT INTO mp2_blog (blog_id, title) VALUES (99, 'mp2-post')"));

        String sqlInsertAll = extractAndRenderSingleLine(serviceFile, "blogMapper.insertAllColumn(b)", Map.of());
        assertTrue("insertAllColumn must include unset columns as NULL: " + sqlInsertAll,
            sqlInsertAll.contains("view_count") && sqlInsertAll.contains("NULL"));

        // 4. MP2 updateAllColumnById & updateForSet & deleteByMap (logic delete -> UPDATE)
        String sqlUpdateAll = extractAndRenderSingleLine(serviceFile, "blogMapper.updateAllColumnById(b)", Map.of());
        assertTrue("updateAllColumnById must set NULL for unset columns and match PK: " + sqlUpdateAll,
            sqlUpdateAll.contains("view_count = NULL") && sqlUpdateAll.contains("blog_id = 99"));

        String sqlUpdateForSet = extractAndRenderSingleLine(serviceFile, "blogMapper.updateForSet", Map.of());
        assertTrue("updateForSet must render raw SET and Condition.create(): " + sqlUpdateForSet,
            sqlUpdateForSet.contains("view_count = view_count + 1") && sqlUpdateForSet.contains("blog_id = 99"));

        String sqlDeleteByMap = extractAndRenderSingleLine(serviceFile, "blogMapper.deleteByMap(cm)", Map.of());
        assertTrue("deleteByMap with @TableLogic must render logical UPDATE: " + sqlDeleteByMap,
            sqlDeleteByMap.toUpperCase(Locale.ROOT).startsWith("UPDATE MP2_BLOG SET DELETED = 1")
                && sqlDeleteByMap.contains("title = 'obsolete'"));
    }

    public void testMybatisPlus3CallerAndServiceLambdaChains() {
        myFixture.addClass("""
            package com.example.mp3;
            import com.baomidou.mybatisplus.annotation.*;
            @TableName("t_user")
            public class UserDO {
                @TableId("id")
                private Long id;
                private String username;
                private Integer status;
                public Long getId() { return id; }
                public void setId(Long id) { this.id = id; }
                public String getUsername() { return username; }
                public void setUsername(String username) { this.username = username; }
                public Integer getStatus() { return status; }
                public void setStatus(Integer status) { this.status = status; }
            }
            """);
        myFixture.addClass("""
            package com.example.mp3;
            import com.baomidou.mybatisplus.core.mapper.BaseMapper;
            public interface UserMapper extends BaseMapper<UserDO> {}
            """);

        PsiFile bizFile = myFixture.configureByText("AccountDomainHandler.java", """
            package com.example.mp3;
            import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
            import com.baomidou.mybatisplus.core.toolkit.Wrappers;
            import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
            import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
            import com.baomidou.mybatisplus.extension.toolkit.ChainWrappers;
            import com.baomidou.mybatisplus.extension.toolkit.Db;
            import java.util.List;

            public class AccountDomainHandler extends ServiceImpl<UserMapper, UserDO> {
                private UserMapper userMapper;

                public Page<UserDO> searchUsers(String keyword) {
                    LambdaQueryWrapper<UserDO> w = Wrappers.lambdaQuery();
                    w.eq(UserDO::getStatus, 1);
                    if (keyword != null) {
                        w.like(UserDO::getUsername, keyword);
                    }
                    return userMapper.selectPage(new Page<>(3, 15), w);
                }

                public void serviceLambdaAndDbCalls(Long userId) {
                    baseMapper.selectById(userId);
                    this.lambdaQuery().eq(UserDO::getStatus, 1).page(Page.of(2, 10));
                    lambdaUpdate().set(UserDO::getStatus, 0).eq(UserDO::getId, userId).update();
                    ChainWrappers.lambdaQueryChain(userMapper).eq(UserDO::getUsername, "admin").one();
                    Db.lambdaQuery(UserDO.class).eq(UserDO::getStatus, 2).exists();
                }
            }
            """);

        // 1. Non-*Service class name + Page(3, 15) -> LIMIT 15 OFFSET 30
        String sqlPage = extractAndRenderSingleLine(bizFile, "userMapper.selectPage", Map.of(
            "keyword", new SqlVariableValue(false, SqlVariableType.STRING, "")
        ));
        assertTrue(sqlPage.contains("FROM t_user"));
        assertTrue(sqlPage.contains("status = 1"));
        assertFalse("Disabled keyword guard should omit username LIKE: " + sqlPage, sqlPage.contains("username"));
        assertTrue("Expected Page(3,15) -> LIMIT 15 OFFSET 30: " + sqlPage,
            sqlPage.toUpperCase(Locale.ROOT).contains("LIMIT 15 OFFSET 30"));

        // 2. ServiceImpl baseMapper.selectById
        String sqlBaseMapper = extractAndRenderSingleLine(bizFile, "baseMapper.selectById", Map.of(
            "userId", new SqlVariableValue(true, SqlVariableType.NUMBER, "77")
        ));
        assertTrue("Expected baseMapper generic resolution to t_user: " + sqlBaseMapper,
            sqlBaseMapper.contains("FROM t_user") && sqlBaseMapper.contains("id = 77"));

        // 3. ServiceImpl this.lambdaQuery()...page(Page.of(2, 10)) -> LIMIT 10 OFFSET 10
        String sqlLambdaQuery = extractAndRenderSingleLine(bizFile, ".page(Page.of(2, 10))", Map.of());
        assertTrue("Expected lambdaQuery page -> LIMIT 10 OFFSET 10: " + sqlLambdaQuery,
            sqlLambdaQuery.contains("FROM t_user") && sqlLambdaQuery.toUpperCase(Locale.ROOT).contains("LIMIT 10 OFFSET 10"));

        // 4. ServiceImpl lambdaUpdate()...update()
        String sqlLambdaUpdate = extractAndRenderSingleLine(bizFile, ".update()", Map.of(
            "userId", new SqlVariableValue(true, SqlVariableType.NUMBER, "88")
        ));
        assertTrue("Expected lambdaUpdate UPDATE t_user: " + sqlLambdaUpdate,
            sqlLambdaUpdate.toUpperCase(Locale.ROOT).startsWith("UPDATE T_USER")
                && sqlLambdaUpdate.contains("status = 0") && sqlLambdaUpdate.contains("id = 88"));

        // 5. ChainWrappers.lambdaQueryChain(userMapper)...one()
        String sqlChainWrapper = extractAndRenderSingleLine(bizFile, ".one()", Map.of());
        assertTrue(sqlChainWrapper.contains("FROM t_user") && sqlChainWrapper.contains("username = 'admin'"));

        // 6. Db.lambdaQuery(UserDO.class)...exists()
        String sqlDbExists = extractAndRenderSingleLine(bizFile, ".exists()", Map.of());
        assertTrue("Expected SELECT 1 FROM t_user ... LIMIT 1: " + sqlDbExists,
            sqlDbExists.contains("SELECT 1 FROM t_user") && sqlDbExists.contains("status = 2")
                && sqlDbExists.toUpperCase(Locale.ROOT).contains("LIMIT 1"));
    }

    public void testCustomMapperCallPrefillsCallerLiteralsAndPropagatesCallerDsAnnotation() {
        myFixture.addClass("""
            package com.example.custom;
            import org.apache.ibatis.annotations.Param;
            import java.util.List;
            public interface OrderMapper {
                List<Object> selectOrders(@Param("status") String status, @Param("minAmount") Integer minAmount);
            }
            """);
        myFixture.addFileToProject("mapper/OrderMapper.xml", """
            <!DOCTYPE mapper PUBLIC "-//mybatis.org//DTD Mapper 3.0//EN" "http://mybatis.org/dtd/mybatis-3-mapper.dtd">
            <mapper namespace="com.example.custom.OrderMapper">
                <select id="selectOrders">
                    SELECT id, order_no FROM t_order
                    WHERE status = #{status} AND amount &gt;= #{minAmount}
                </select>
            </mapper>
            """);

        PsiFile callerFile = myFixture.configureByText("OrderFacade.java", """
            package com.example.custom;
            import com.baomidou.dynamic.datasource.annotation.DS;
            import java.util.List;
            public class OrderFacade {
                private OrderMapper orderMapper;

                @DS("slave_order")
                public List<Object> loadPaidOrders(Integer dynamicMin) {
                    return orderMapper.selectOrders("PAID", dynamicMin);
                }
            }
            """);

        int offset = callerFile.getText().indexOf("selectOrders(\"PAID\"");
        CallerSqlExtractor.CallerTarget target = CallerSqlExtractor.findEnclosingCallerTarget(callerFile, offset);
        assertNotNull(target);
        assertEquals(CallerSqlExtractor.CallerCallKind.CUSTOM_MAPPER_METHOD, target.kind());

        PsiElement callEl = target.callPointer().getElement();
        assertNotNull(callEl);
        MapperMethodSqlExtractor.ExtractedTarget extracted = CallerSqlExtractor.extract(getProject(), callEl);
        assertNotNull(extracted);
        SqlStatementSource source = extracted.source();

        // Caller literal "PAID" must pre-populate initial variable values while keeping specs editable
        List<SqlVariableSpec> specs = SqlVariableExtractor.extract(source);
        assertEquals(2, specs.size());
        Map<String, SqlVariableValue> initialVals = SqlVariableExtractor.buildInitialValues(
            specs, null, 200, source.getInitialVariableDefaults()
        );
        assertEquals("PAID", initialVals.get("status").getRawText());
        assertTrue(initialVals.get("status").isEnabled());

        // Caller @DS("slave_order") must propagate to XmlDataSourceContextResolver
        XmlDataSourceContext dsCtx = XmlDataSourceContextResolver.resolve(getProject(), extracted.virtualFile(), source);
        assertTrue("Expected slave_order DS hint in " + dsCtx.getDsAnnotationHints(),
            dsCtx.getDsAnnotationHints().contains("slave_order"));
    }

    private String extractAndRenderSingleLine(PsiFile file,
                                              String callSnippet,
                                              Map<String, SqlVariableValue> overrides) {
        int idx = file.getText().indexOf(callSnippet);
        assertTrue("Snippet not found: " + callSnippet, idx >= 0);
        // Move caret onto the method name inside callSnippet
        int dot = callSnippet.indexOf('.');
        int caretOffset = dot >= 0 ? idx + dot + 1 : idx;
        CallerSqlExtractor.CallerTarget target = CallerSqlExtractor.findEnclosingCallerTarget(file, caretOffset);
        assertNotNull("Expected runnable caller target at: " + callSnippet, target);
        PsiElement callEl = target.callPointer().getElement();
        assertNotNull(callEl);
        MapperMethodSqlExtractor.ExtractedTarget extracted = CallerSqlExtractor.extract(getProject(), callEl);
        assertNotNull("Expected SQL extraction for: " + callSnippet, extracted);

        SqlStatementSource source = extracted.source();
        assertEquals(SqlStatementSource.SourceKind.CALLER_MP, source.getSourceKind());
        List<SqlVariableSpec> specs = SqlVariableExtractor.extract(source);
        Map<String, SqlVariableValue> vals = new LinkedHashMap<>(
            SqlVariableExtractor.buildInitialValues(specs, null, 200, source.getInitialVariableDefaults())
        );
        vals.putAll(overrides);
        SqlConversionResult res = MybatisXmlSqlConverter.convert(
            source, specs, vals, SqlFormatStyle.SINGLE_LINE, null, "mysql"
        );
        return res.getExecutableSql();
    }

    public void testMp3InsertBuilderAndSameClassHelperInlining() {
        myFixture.addClass("""
            package com.example.mp3.generic;
            public final class ItemCode {
                private static final ItemCode UNKNOWN = new ItemCode("UNKNOWN", "Unknown Item");
                private final String value;
                private final String name;
                public ItemCode(String value, String name) {
                    this.value = value;
                    this.name = name;
                }
                public static ItemCode unknown() {
                    return UNKNOWN;
                }
                public String value() { return value; }
                public String name() { return name; }
            }
            """);
        myFixture.addClass("""
            package com.example.mp3.generic;
            public enum ItemStatusEnum {
                INIT("INIT"),
                DONE("DONE");
                private final String code;
                ItemStatusEnum(String code) { this.code = code; }
                public String getCode() { return code; }
            }
            """);
        myFixture.addClass("""
            package com.example.mp3.generic;
            public class GenericInput {
                private String name;
                public String getName() { return name; }
            }
            """);
        myFixture.addClass("""
            package com.example.mp3.generic;
            import com.baomidou.mybatisplus.annotation.TableName;
            @TableName("t_generic_item")
            public class GenericItemDO {
                private String groupNo;
                private String name;
                private String code;
                private String label;
                private Long initQty;
                private Long countQty;
                private String status;

                public void setGroupNo(String groupNo) { this.groupNo = groupNo; }
                public void setName(String name) { this.name = name; }
                public void setCode(String code) { this.code = code; }
                public void setLabel(String label) { this.label = label; }
                public void setInitQty(Long initQty) { this.initQty = initQty; }
                public void setCountQty(Long countQty) { this.countQty = countQty; }
                public void setStatus(String status) { this.status = status; }

                public static Builder builder() { return new Builder(); }

                public static final class Builder {
                    public Builder groupNo(String v) { return this; }
                    public Builder name(String v) { return this; }
                    public Builder code(String v) { return this; }
                    public Builder label(String v) { return this; }
                    public Builder initQty(Long v) { return this; }
                    public Builder countQty(Long v) { return this; }
                    public Builder status(String v) { return this; }
                    public GenericItemDO build() { return new GenericItemDO(); }
                }
            }
            """);
        myFixture.addClass("""
            package com.example.mp3.generic;
            import com.baomidou.mybatisplus.core.mapper.BaseMapper;
            public interface GenericItemMapper extends BaseMapper<GenericItemDO> {}
            """);

        PsiFile serviceFile = myFixture.configureByText("GenericItemService.java", """
            package com.example.mp3.generic;
            public class GenericItemService {
                private static final String DEFAULT_GROUP = "DEFAULT_GRP";
                private GenericItemMapper itemMapper;

                public void saveDirectBuilder(GenericInput cmd, long count) {
                    itemMapper.insert(GenericItemDO.builder()
                        .groupNo(DEFAULT_GROUP)
                        .name(cmd.getName())
                        .code(ItemCode.unknown().value())
                        .label(ItemCode.unknown().name())
                        .initQty(0L)
                        .countQty(count)
                        .status(ItemStatusEnum.INIT.getCode())
                        .build());
                }

                public void saveViaBuilderHelper(GenericInput cmd, long count) {
                    itemMapper.insert(buildGenericItem(cmd, count));
                }

                public void saveViaSetterHelper(GenericInput cmd, long count) {
                    itemMapper.insert(buildGenericItemViaSetters(cmd, count));
                }

                private GenericItemDO buildGenericItem(GenericInput input, long qty) {
                    return GenericItemDO.builder()
                        .groupNo(DEFAULT_GROUP)
                        .name(input.getName())
                        .code(ItemCode.unknown().value())
                        .label(ItemCode.unknown().name())
                        .initQty(0L)
                        .countQty(qty)
                        .status(ItemStatusEnum.INIT.getCode())
                        .build();
                }

                private GenericItemDO buildGenericItemViaSetters(GenericInput input, long qty) {
                    GenericItemDO item = new GenericItemDO();
                    item.setGroupNo(DEFAULT_GROUP);
                    item.setName(input.getName());
                    item.setCode(ItemCode.unknown().value());
                    item.setInitQty(0L);
                    item.setCountQty(qty);
                    item.setStatus(ItemStatusEnum.DONE.getCode());
                    return item;
                }
            }
            """);

        // 1. Direct @Builder call
        String directSql = extractAndRenderSingleLine(
            serviceFile,
            "itemMapper.insert(GenericItemDO.builder()",
            Map.of(
                "cmd.name", new SqlVariableValue(true, SqlVariableType.STRING, "alpha"),
                "count", new SqlVariableValue(true, SqlVariableType.NUMBER, "7")
            )
        );
        assertTrue("Expected literal DEFAULT_GRP in: " + directSql, directSql.contains("'DEFAULT_GRP'"));
        assertTrue("Expected literal UNKNOWN in: " + directSql, directSql.contains("'UNKNOWN'"));
        assertTrue("Expected literal Unknown Item in: " + directSql, directSql.contains("'Unknown Item'"));
        assertTrue("Expected literal INIT in: " + directSql, directSql.contains("'INIT'"));
        assertTrue("Expected literal 0 in: " + directSql, directSql.contains(", 0,") || directSql.contains(", 0)"));
        assertTrue("Expected caller param alpha in: " + directSql, directSql.contains("'alpha'"));
        assertTrue("Expected caller param 7 in: " + directSql, directSql.contains(", 7,") || directSql.contains(", 7)"));
        assertFalse("Must not degrade to entity.* vars: " + directSql, directSql.contains("code_1") || directSql.contains("status_1"));

        // 2. Same-class helper returning @Builder (with parameter mapping input->cmd, qty->count)
        String helperSql = extractAndRenderSingleLine(
            serviceFile,
            "itemMapper.insert(buildGenericItem(cmd, count))",
            Map.of(
                "cmd.name", new SqlVariableValue(true, SqlVariableType.STRING, "beta"),
                "count", new SqlVariableValue(true, SqlVariableType.NUMBER, "9")
            )
        );
        assertTrue("Expected literal DEFAULT_GRP in: " + helperSql, helperSql.contains("'DEFAULT_GRP'"));
        assertTrue("Expected literal UNKNOWN in: " + helperSql, helperSql.contains("'UNKNOWN'"));
        assertTrue("Expected literal Unknown Item in: " + helperSql, helperSql.contains("'Unknown Item'"));
        assertTrue("Expected literal INIT in: " + helperSql, helperSql.contains("'INIT'"));
        assertTrue("Expected literal 0 in: " + helperSql, helperSql.contains(", 0,") || helperSql.contains(", 0)"));
        assertTrue("Expected mapped caller param beta in: " + helperSql, helperSql.contains("'beta'"));
        assertTrue("Expected mapped caller param 9 in: " + helperSql, helperSql.contains(", 9,") || helperSql.contains(", 9)"));
        assertFalse("Must not degrade to entity.* vars: " + helperSql, helperSql.contains("code_1") || helperSql.contains("status_1"));

        // 3. Same-class helper using local entity variable + setters
        String setterHelperSql = extractAndRenderSingleLine(
            serviceFile,
            "itemMapper.insert(buildGenericItemViaSetters(cmd, count))",
            Map.of(
                "cmd.name", new SqlVariableValue(true, SqlVariableType.STRING, "gamma"),
                "count", new SqlVariableValue(true, SqlVariableType.NUMBER, "12")
            )
        );
        assertTrue("Expected literal DEFAULT_GRP in: " + setterHelperSql, setterHelperSql.contains("'DEFAULT_GRP'"));
        assertTrue("Expected literal UNKNOWN in: " + setterHelperSql, setterHelperSql.contains("'UNKNOWN'"));
        assertTrue("Expected literal DONE in: " + setterHelperSql, setterHelperSql.contains("'DONE'"));
        assertTrue("Expected mapped caller param gamma in: " + setterHelperSql, setterHelperSql.contains("'gamma'"));
        assertTrue("Expected mapped caller param 12 in: " + setterHelperSql, setterHelperSql.contains(", 12,") || setterHelperSql.contains(", 12)"));
    }
}
