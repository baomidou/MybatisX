package com.baomidou.plugin.idea.mybatisx.kotlin;

import com.baomidou.plugin.idea.mybatisx.kotlin.sqlconvert.KotlinCallerRunSqlLineMarkerProvider;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.engine.MybatisXmlSqlConverter;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.engine.SqlVariableExtractor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.CallerSqlExtractor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.MapperMethodSqlExtractor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlConversionResult;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlFormatStyle;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlStatementSource;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableSpec;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableType;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableValue;
import com.intellij.codeInsight.daemon.LineMarkerInfo;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.util.PsiTreeUtil;
import org.junit.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Kotlin caller-site SQL extraction and Gutter LineMarker tests covering {@code KtQueryWrapper},
 * {@code BaseMapper} CRUD calls, {@code Blog().apply { ... }}, Service {@code ktQuery()...list()},
 * Kotlin {@code data class} {@code @TableField} constructor parameter resolution, and custom Mapper
 * named-argument literal prefill.
 */
public class KotlinCallerSqlExtractorTest extends BaseKotlinIntentionTest {

    @Test
    public void testKotlinCallerKtQueryWrapperApplyInsertChainAndCustomPrefill() {
        addMybatisAndPersistenceStubs();
        addKotlinMpStubs();
        addKotlinBlogEntity();

        myFixture.addFileToProject("mapper/KtBlogMapper.xml", """
            <!DOCTYPE mapper PUBLIC "-//mybatis.org//DTD Mapper 3.0//EN" "http://mybatis.org/dtd/mybatis-3-mapper.dtd">
            <mapper namespace="com.baomidou.mybatis3.mapper.KtBlogMapper">
                <select id="findByTitleAndMinAge">
                    SELECT id, title, create_time FROM t_blog
                    WHERE title = #{title} AND age &gt;= #{minAge}
                </select>
            </mapper>
            """);

        myFixture.addFileToProject("com/baomidou/mybatis3/mapper/KtBlogMapper.kt", """
            package com.baomidou.mybatis3.mapper

            import com.baomidou.mybatis3.domain.Blog
            import com.baomidou.mybatisplus.core.mapper.BaseMapper
            import org.apache.ibatis.annotations.Param

            interface KtBlogMapper : BaseMapper<Blog> {
                fun findByTitleAndMinAge(@Param("title") title: String, @Param("minAge") minAge: Int): List<Blog>
            }
            """);

        PsiFile ktService = myFixture.configureByText("KtBlogBizHandler.kt", """
            package com.baomidou.mybatis3.service

            import com.baomidou.mybatis3.domain.Blog
            import com.baomidou.mybatis3.mapper.KtBlogMapper
            import com.baomidou.mybatisplus.extension.kotlin.KtQueryWrapper
            import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl
            import java.util.Date

            class KtBlogBizHandler(
                private val blogMapper: KtBlogMapper
            ) : ServiceImpl<KtBlogMapper, Blog>() {

                fun queryWithKtWrapper(keyword: String?, afterDate: Date?): List<Blog> {
                    val w = KtQueryWrapper(Blog::class.java)
                        .eq(Blog::age, 18)
                    if (keyword != null) {
                        w.like(Blog::title, keyword)
                    }
                    if (afterDate != null) {
                        w.ge(Blog::createTime, afterDate)
                    }
                    return blogMapper.selectList(w)
                }

                fun createAndChainQuery(): List<Blog> {
                    val entity = Blog(title = "hello-kt").apply {
                        age = 25
                    }
                    blogMapper.insert(entity)
                    blogMapper.findByTitleAndMinAge(minAge = 30, title = "named-kt")
                    return ktQuery().eq(Blog::title, "chain-kt").list()
                }
            }
            """);

        // 1. KtQueryWrapper + Blog::createTime (@TableField("create_time") on Kotlin data class ctor param)
        String sqlKtWrapper = extractKtSingleLine(ktService, "blogMapper.selectList(w)", Map.of(
            "keyword", new SqlVariableValue(true, SqlVariableType.STRING, "kotlin"),
            "afterDate", new SqlVariableValue(true, SqlVariableType.DATETIME, "2026-01-01 00:00:00")
        ));
        assertTrue("Expected t_blog table: " + sqlKtWrapper, sqlKtWrapper.contains("FROM t_blog"));
        assertTrue("Expected age = 18: " + sqlKtWrapper, sqlKtWrapper.contains("age = 18"));
        assertTrue("Expected title LIKE: " + sqlKtWrapper, sqlKtWrapper.contains("CONCAT('%', 'kotlin', '%')"));
        assertTrue("Expected Kotlin @TableField create_time mapping: " + sqlKtWrapper,
            sqlKtWrapper.contains("create_time >="));

        // 2. Kotlin named constructor + .apply { age = 25 } + BaseMapper.insert
        String sqlInsert = extractKtSingleLine(ktService, "blogMapper.insert(entity)", Map.of());
        assertTrue("Expected INSERT INTO t_blog (title, age) VALUES ('hello-kt', 25): " + sqlInsert,
            sqlInsert.contains("INSERT INTO t_blog (title, age) VALUES ('hello-kt', 25)"));

        // 3. Service ktQuery().eq(Blog::title, "chain-kt").list()
        String sqlChain = extractKtSingleLine(ktService, ".list()", Map.of());
        assertTrue("Expected ktQuery chain SELECT: " + sqlChain,
            sqlChain.contains("FROM t_blog") && sqlChain.contains("title = 'chain-kt'"));

        // 4. Custom Mapper call with out-of-order Kotlin named arguments -> prefills exact @Param variables
        int customIdx = ktService.getText().indexOf("findByTitleAndMinAge");
        CallerSqlExtractor.CallerTarget customTarget = CallerSqlExtractor.findEnclosingCallerTarget(ktService, customIdx + 2);
        assertNotNull(customTarget);
        assertEquals(CallerSqlExtractor.CallerCallKind.CUSTOM_MAPPER_METHOD, customTarget.kind());
        PsiElement customEl = customTarget.callPointer().getElement();
        assertNotNull(customEl);
        MapperMethodSqlExtractor.ExtractedTarget customExt = CallerSqlExtractor.extract(getProject(), customEl);
        assertNotNull(customExt);
        List<SqlVariableSpec> customSpecs = SqlVariableExtractor.extract(customExt.source());
        Map<String, SqlVariableValue> customVals = SqlVariableExtractor.buildInitialValues(
            customSpecs, null, 200, customExt.source().getInitialVariableDefaults()
        );
        assertEquals("named-kt", customVals.get("title").getRawText());
        assertEquals("30", customVals.get("minAge").getRawText());

        // 5. KotlinCallerRunSqlLineMarkerProvider renders exactly 4 Gutter icons (1 per runnable call line)
        List<LineMarkerInfo<?>> markers = new ArrayList<>();
        List<PsiElement> allElements = new ArrayList<>(PsiTreeUtil.findChildrenOfType(ktService, PsiElement.class));
        new KotlinCallerRunSqlLineMarkerProvider().collectSlowLineMarkers(allElements, markers);
        assertEquals("Expected 4 Gutter icons across KtBlogBizHandler: " + markers.size(), 4, markers.size());
    }

    private String extractKtSingleLine(PsiFile ktFile,
                                       String snippet,
                                       Map<String, SqlVariableValue> overrides) {
        int idx = ktFile.getText().indexOf(snippet);
        assertTrue("Snippet not found: " + snippet, idx >= 0);
        int dot = snippet.indexOf('.');
        int offset = dot >= 0 ? idx + dot + 1 : idx;
        CallerSqlExtractor.CallerTarget target = CallerSqlExtractor.findEnclosingCallerTarget(ktFile, offset);
        assertNotNull("Expected Kotlin caller target at " + snippet, target);
        PsiElement el = target.callPointer().getElement();
        assertNotNull(el);
        MapperMethodSqlExtractor.ExtractedTarget extracted = CallerSqlExtractor.extract(getProject(), el);
        assertNotNull(extracted);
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
        assertTrue("Expected non-blank SQL for " + snippet, !res.getExecutableSql().toUpperCase(Locale.ROOT).isBlank());
        return res.getExecutableSql();
    }

    private void addKotlinMpStubs() {
        myFixture.addClass("""
            package com.baomidou.mybatisplus.core.conditions;
            public abstract class Wrapper<T> {}
            """);
        String baseMapperCode = """
            package com.baomidou.mybatisplus.core.mapper;
            import com.baomidou.mybatisplus.core.conditions.Wrapper;
            import java.io.Serializable;
            import java.util.List;
            public interface BaseMapper<T> {
                int insert(T entity);
                T selectById(Serializable id);
                List<T> selectList(Wrapper<T> queryWrapper);
            }
            """;
        var existingBaseMapper = myFixture.findFileInTempDir("com/baomidou/mybatisplus/core/mapper/BaseMapper.java");
        if (existingBaseMapper != null) {
            com.intellij.openapi.command.WriteCommandAction.runWriteCommandAction(getProject(), () -> {
                try {
                    com.intellij.openapi.vfs.VfsUtil.saveText(existingBaseMapper, baseMapperCode);
                } catch (java.io.IOException e) {
                    throw new RuntimeException(e);
                }
            });
        } else {
            myFixture.addClass(baseMapperCode);
        }
        myFixture.addFileToProject("com/baomidou/mybatisplus/extension/kotlin/KtWrappers.kt", """
            package com.baomidou.mybatisplus.extension.kotlin

            import com.baomidou.mybatisplus.core.conditions.Wrapper
            import kotlin.reflect.KProperty1

            class KtQueryWrapper<T : Any>(entityClass: Class<T>) : Wrapper<T>() {
                fun eq(column: KProperty1<T, *>, value: Any?): KtQueryWrapper<T> = this
                fun like(column: KProperty1<T, *>, value: Any?): KtQueryWrapper<T> = this
                fun ge(column: KProperty1<T, *>, value: Any?): KtQueryWrapper<T> = this
            }

            class KtQueryChainWrapper<T : Any> {
                fun eq(column: KProperty1<T, *>, value: Any?): KtQueryChainWrapper<T> = this
                fun list(): List<T> = emptyList()
            }
            """);
        myFixture.addFileToProject("com/baomidou/mybatisplus/extension/service/impl/ServiceImpl.kt", """
            package com.baomidou.mybatisplus.extension.service.impl

            import com.baomidou.mybatisplus.core.mapper.BaseMapper
            import com.baomidou.mybatisplus.extension.kotlin.KtQueryChainWrapper

            open class ServiceImpl<M : BaseMapper<T>, T : Any> {
                protected lateinit var baseMapper: M
                fun ktQuery(): KtQueryChainWrapper<T> = KtQueryChainWrapper()
            }
            """);
    }
}
