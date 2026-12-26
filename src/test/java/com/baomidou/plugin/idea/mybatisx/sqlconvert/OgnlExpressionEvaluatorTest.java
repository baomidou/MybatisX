package com.baomidou.plugin.idea.mybatisx.sqlconvert;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.engine.OgnlExpressionEvaluator;
import org.junit.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class OgnlExpressionEvaluatorTest {

    @Test
    public void testNullEmptyAndLogicalOperators() {
        Map<String, Object> ctx = new HashMap<>();
        ctx.put("id", 42L);
        ctx.put("title", "hello");
        ctx.put("emptyStr", "");
        ctx.put("nullVal", null);
        ctx.put("flag", Boolean.TRUE);

        assertTrue(OgnlExpressionEvaluator.evaluateBoolean("id != null", ctx));
        assertFalse(OgnlExpressionEvaluator.evaluateBoolean("nullVal != null", ctx));
        assertTrue(OgnlExpressionEvaluator.evaluateBoolean("title != null and title != ''", ctx));
        assertFalse(OgnlExpressionEvaluator.evaluateBoolean("emptyStr != null and emptyStr != ''", ctx));
        assertTrue(OgnlExpressionEvaluator.evaluateBoolean("emptyStr != null && emptyStr == ''", ctx));
        assertTrue(OgnlExpressionEvaluator.evaluateBoolean("nullVal == null or id == 42", ctx));
        assertTrue(OgnlExpressionEvaluator.evaluateBoolean("flag", ctx));
        assertFalse(OgnlExpressionEvaluator.evaluateBoolean("!flag", ctx));
        assertTrue(OgnlExpressionEvaluator.evaluateBoolean("not (id < 10)", ctx));
    }

    @Test
    public void testXmlEntitiesAndRelationalOperators() {
        Map<String, Object> ctx = Map.of("age", 25L, "status", "1", "score", 9.5);
        assertTrue(OgnlExpressionEvaluator.evaluateBoolean("age &gt;= 18 &amp;&amp; age &lt; 60", ctx));
        assertTrue(OgnlExpressionEvaluator.evaluateBoolean("status == '1'", ctx));
        assertTrue(OgnlExpressionEvaluator.evaluateBoolean("score gt 9 and age lte 25", ctx));
        assertTrue(OgnlExpressionEvaluator.evaluateBoolean("status in ('1', '2', '3')", ctx));
        assertTrue(OgnlExpressionEvaluator.evaluateBoolean("status not in ('8', '9')", ctx));
    }

    @Test
    public void testDottedPrefixViewAndCollectionMethods() {
        Map<String, Object> activeUser = new HashMap<>();
        activeUser.put("user.name", "Alice");
        activeUser.put("user.age", 30L);
        activeUser.put("ids", List.of(1L, 2L, 3L));

        assertTrue(OgnlExpressionEvaluator.evaluateBoolean("user != null and user.name != null", activeUser));
        assertTrue(OgnlExpressionEvaluator.evaluateBoolean("user.name.startsWith('Al')", activeUser));
        assertTrue(OgnlExpressionEvaluator.evaluateBoolean("ids != null and ids.size() > 0", activeUser));
        assertTrue(OgnlExpressionEvaluator.evaluateBoolean("ids != null and !ids.isEmpty()", activeUser));
        assertEquals(2L, OgnlExpressionEvaluator.evaluate("ids[1]", activeUser));

        Map<String, Object> nullUser = new HashMap<>();
        nullUser.put("user.name", null);
        nullUser.put("user.age", null);
        assertFalse(OgnlExpressionEvaluator.evaluateBoolean("user != null", nullUser));
    }

    @Test
    public void testStaticUtilityHelpersAndBindConcat() {
        Map<String, Object> ctx = new HashMap<>();
        ctx.put("keyword", "mybatis");
        ctx.put("blank", "   ");
        ctx.put("items", List.of("a"));

        assertTrue(OgnlExpressionEvaluator.evaluateBoolean("@org.apache.commons.lang3.StringUtils@isNotBlank(keyword)", ctx));
        assertFalse(OgnlExpressionEvaluator.evaluateBoolean("@cn.hutool.core.util.StrUtil@isNotBlank(blank)", ctx));
        assertTrue(OgnlExpressionEvaluator.evaluateBoolean("@org.springframework.util.StringUtils@hasText(keyword)", ctx));
        assertTrue(OgnlExpressionEvaluator.evaluateBoolean("@cn.hutool.core.collection.CollUtil@isNotEmpty(items)", ctx));
        assertEquals("%mybatis%", OgnlExpressionEvaluator.evaluate("'%' + keyword + '%'", ctx));
        assertEquals("YES", OgnlExpressionEvaluator.evaluate("keyword != null ? 'YES' : 'NO'", ctx));
    }
}
