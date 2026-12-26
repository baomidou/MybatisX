package com.baomidou.plugin.idea.mybatisx.injection;

import com.baomidou.plugin.idea.mybatisx.format.config.SqlHighlightingMode;
import com.baomidou.plugin.idea.mybatisx.highlight.SqlLanguageResolver;
import com.baomidou.plugin.idea.mybatisx.injection.IdeaBuiltInSqlInjectionManager.AutoDisableDecision;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Pure JUnit tests for {@link IdeaBuiltInSqlInjectionManager#isMybatisMapperSqlInjection}
 * and {@link SqlLanguageResolver#shouldInjectFallbackSql(SqlHighlightingMode, boolean, boolean)}.
 */
public class IdeaBuiltInSqlInjectionManagerTest {

    @Test
    public void testMatchesKnownMybatisAndIbatisRules() {
        assertTrue(IdeaBuiltInSqlInjectionManager.isMybatisMapperSqlInjection(
            "SQL",
            "MyBatis sql|select|insert|update|delete",
            List.of()
        ));
        assertTrue(IdeaBuiltInSqlInjectionManager.isMybatisMapperSqlInjection(
            "SQL",
            "MyBatis sql|select|insert|update|delete|statement",
            List.of()
        ));
        assertTrue(IdeaBuiltInSqlInjectionManager.isMybatisMapperSqlInjection(
            "SQL",
            "iBatis mapped-statement",
            List.of()
        ));
        assertTrue(IdeaBuiltInSqlInjectionManager.isMybatisMapperSqlInjection(
            "sql",
            "Custom localized name",
            List.of("xmlTag().withNamespace(string().oneOf(\"http://mybatis.org/dtd/mybatis-3-mapper.dtd\"))")
        ));
        assertTrue(IdeaBuiltInSqlInjectionManager.isMybatisMapperSqlInjection(
            "SQL",
            "Custom",
            List.of("xmlTag().withNamespace(string().equalTo(\"http://ibatis.apache.org/dtd/sql-map-2.dtd\"))")
        ));
    }

    @Test
    public void testIgnoresNonMybatisAndNonSqlRules() {
        assertFalse(IdeaBuiltInSqlInjectionManager.isMybatisMapperSqlInjection(
            "SQL",
            "JSTL query|update/@sql",
            List.of("xmlAttribute().withLocalName(string().equalTo(\"sql\")).withNamespace(\"http://java.sun.com/jsp/jstl/sql\")")
        ));
        assertFalse(IdeaBuiltInSqlInjectionManager.isMybatisMapperSqlInjection(
            "XML",
            "MyBatis sql|select|insert|update|delete",
            List.of("http://mybatis.org/dtd/mybatis-3-mapper.dtd")
        ));
        assertFalse(IdeaBuiltInSqlInjectionManager.isMybatisMapperSqlInjection(
            null,
            "MyBatis sql|select|insert|update|delete",
            List.of()
        ));
    }

    @Test
    public void testShouldInjectFallbackSqlFollowsHighlightingModeAndBuiltInRuleState() {
        assertFalse(SqlLanguageResolver.shouldInjectFallbackSql(SqlHighlightingMode.DISABLED, false, true));
        assertFalse(SqlLanguageResolver.shouldInjectFallbackSql(SqlHighlightingMode.DISABLED, true, true));

        assertTrue(SqlLanguageResolver.shouldInjectFallbackSql(SqlHighlightingMode.ALWAYS, false, false));
        assertTrue(SqlLanguageResolver.shouldInjectFallbackSql(SqlHighlightingMode.ALWAYS, true, false));

        assertTrue(SqlLanguageResolver.shouldInjectFallbackSql(SqlHighlightingMode.AUTO, false, false));
        assertFalse(SqlLanguageResolver.shouldInjectFallbackSql(SqlHighlightingMode.AUTO, true, false));
        assertTrue(SqlLanguageResolver.shouldInjectFallbackSql(SqlHighlightingMode.AUTO, true, true));
    }

    @Test
    public void testDecideOneTimeAutoDisable() {
        assertEquals(
            AutoDisableDecision.SKIP,
            IdeaBuiltInSqlInjectionManager.decideOneTimeAutoDisable(true, true, true, true)
        );
        assertEquals(
            AutoDisableDecision.SKIP,
            IdeaBuiltInSqlInjectionManager.decideOneTimeAutoDisable(false, false, true, true)
        );
        assertEquals(
            AutoDisableDecision.SKIP,
            IdeaBuiltInSqlInjectionManager.decideOneTimeAutoDisable(false, true, false, false)
        );
        assertEquals(
            AutoDisableDecision.MARK_ONLY,
            IdeaBuiltInSqlInjectionManager.decideOneTimeAutoDisable(false, true, true, false)
        );
        assertEquals(
            AutoDisableDecision.DISABLE_AND_MARK,
            IdeaBuiltInSqlInjectionManager.decideOneTimeAutoDisable(false, true, true, true)
        );
    }
}
