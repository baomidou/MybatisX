package com.baomidou.plugin.idea.mybatisx.inspection;

import com.baomidou.plugin.idea.mybatisx.inspection.MapperXmlOgnlSingleCharScanner.Finding;
import com.baomidou.plugin.idea.mybatisx.inspection.MapperXmlOgnlSingleCharScanner.Kind;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class MapperXmlOgnlSingleCharScannerTest {

    @Test
    public void testDetectsSingleCharComparisons() {
        String expr = "skuCode != null and skuCode != 'a'";
        List<Finding> findings = MapperXmlOgnlSingleCharScanner.scanExpression(expr);
        assertEquals(1, findings.size());
        Finding f = findings.get(0);
        assertEquals(Kind.COMPARISON_NON_DIGIT, f.kind());
        assertEquals("skuCode != 'a'", expr.substring(f.highlightStart(), f.highlightEnd()));
        assertEquals("'a'", expr.substring(f.literalStart(), f.literalEnd()));
        assertEquals('a', f.charValue());
        assertEquals("skuCode", f.otherOperandExpr());
    }

    @Test
    public void testDetectsDigitSingleCharAndYodaAndKeywordOperators() {
        String expr = "skuCode == '1' or '0' != status or type eq '9' or flag neq 'Y'";
        List<Finding> findings = MapperXmlOgnlSingleCharScanner.scanExpression(expr);
        assertEquals(4, findings.size());

        assertEquals(Kind.COMPARISON_DIGIT, findings.get(0).kind());
        assertEquals("skuCode == '1'", expr.substring(findings.get(0).highlightStart(), findings.get(0).highlightEnd()));
        assertEquals('1', findings.get(0).charValue());

        assertEquals(Kind.COMPARISON_DIGIT, findings.get(1).kind());
        assertEquals("'0' != status", expr.substring(findings.get(1).highlightStart(), findings.get(1).highlightEnd()));
        assertEquals("status", findings.get(1).otherOperandExpr());

        assertEquals(Kind.COMPARISON_DIGIT, findings.get(2).kind());
        assertEquals("type eq '9'", expr.substring(findings.get(2).highlightStart(), findings.get(2).highlightEnd()));

        assertEquals(Kind.COMPARISON_NON_DIGIT, findings.get(3).kind());
        assertEquals("flag neq 'Y'", expr.substring(findings.get(3).highlightStart(), findings.get(3).highlightEnd()));
    }

    @Test
    public void testDetectsEqualsCalls() {
        String expr = "skuCode.equals('a') or '1'.equals(skuCode) or skuCode.equalsIgnoreCase('Y') "
            + "or @java.util.Objects@equals(skuCode, 'b')";
        List<Finding> findings = MapperXmlOgnlSingleCharScanner.scanExpression(expr);
        assertEquals(4, findings.size());

        assertEquals(Kind.EQUALS_CALL, findings.get(0).kind());
        assertEquals("skuCode.equals('a')", expr.substring(findings.get(0).highlightStart(), findings.get(0).highlightEnd()));
        assertEquals("'a'", findings.get(0).rawLiteral());
        assertEquals("skuCode", findings.get(0).otherOperandExpr());

        assertEquals(Kind.EQUALS_CALL, findings.get(1).kind());
        assertEquals("'1'.equals(skuCode)", expr.substring(findings.get(1).highlightStart(), findings.get(1).highlightEnd()));
        assertEquals("'1'", findings.get(1).rawLiteral());
        assertEquals("skuCode", findings.get(1).otherOperandExpr());

        assertEquals(Kind.EQUALS_CALL, findings.get(2).kind());
        assertEquals("skuCode.equalsIgnoreCase('Y')", expr.substring(findings.get(2).highlightStart(), findings.get(2).highlightEnd()));

        assertEquals(Kind.EQUALS_CALL, findings.get(3).kind());
        assertEquals("@java.util.Objects@equals(skuCode, 'b')", expr.substring(findings.get(3).highlightStart(), findings.get(3).highlightEnd()));
        assertEquals("'b'", findings.get(3).rawLiteral());
        assertEquals("skuCode", findings.get(3).otherOperandExpr());
    }

    @Test
    public void testIgnoresSafeExpressions() {
        assertTrue(MapperXmlOgnlSingleCharScanner.scanExpression("skuCode != null and skuCode != ''").isEmpty());
        assertTrue(MapperXmlOgnlSingleCharScanner.scanExpression("skuCode != null and skuCode != 'saz'").isEmpty());
        assertTrue(MapperXmlOgnlSingleCharScanner.scanExpression("skuCode == 'ab'").isEmpty());
        assertTrue(MapperXmlOgnlSingleCharScanner.scanExpression("skuCode == '12'").isEmpty());
        assertTrue(MapperXmlOgnlSingleCharScanner.scanExpression("skuCode != 'a'.toString()").isEmpty());
        assertTrue(MapperXmlOgnlSingleCharScanner.scanExpression("'1'.toString() == skuCode").isEmpty());
        assertTrue(MapperXmlOgnlSingleCharScanner.scanExpression("skuCode.equals('a'.toString())").isEmpty());
        assertTrue(MapperXmlOgnlSingleCharScanner.scanExpression("'a'.toString().equals(skuCode)").isEmpty());
        assertTrue(MapperXmlOgnlSingleCharScanner.scanExpression("skuCode != \"a\"").isEmpty());
        assertTrue(MapperXmlOgnlSingleCharScanner.scanExpression("skuCode != &quot;a&quot;").isEmpty());
        assertTrue(MapperXmlOgnlSingleCharScanner.scanExpression("skuCode.equals(&quot;a&quot;)").isEmpty());
        assertTrue(MapperXmlOgnlSingleCharScanner.scanExpression("skuCode.charAt(0) == 'a'").isEmpty());
        assertTrue(MapperXmlOgnlSingleCharScanner.scanExpression("'a' == 'b'").isEmpty());
        assertTrue(MapperXmlOgnlSingleCharScanner.scanExpression("'a' != null").isEmpty());
    }

    @Test
    public void testDetectsXmlAposEntitySingleChar() {
        String expr = "skuCode != &apos;a&apos;";
        List<Finding> findings = MapperXmlOgnlSingleCharScanner.scanExpression(expr);
        assertEquals(1, findings.size());
        Finding f = findings.get(0);
        assertEquals("skuCode != &apos;a&apos;", expr.substring(f.highlightStart(), f.highlightEnd()));
        assertEquals("&apos;a&apos;", expr.substring(f.literalStart(), f.literalEnd()));
        assertEquals('a', f.charValue());
    }

    @Test
    public void testConvertAttributeToSingleQuotes() {
        assertEquals(
            "'skuCode != null and skuCode != \"a\"'",
            MapperXmlOgnlSingleCharScanner.convertAttributeToSingleQuotes("\"skuCode != null and skuCode != 'a'\"")
        );
        assertEquals(
            "'skuCode != null and skuCode != \"\" and skuCode != \"1\"'",
            MapperXmlOgnlSingleCharScanner.convertAttributeToSingleQuotes("\"skuCode != null and skuCode != '' and skuCode != '1'\"")
        );
        // Unsafe when escaped single quote exists inside literal
        assertNull(MapperXmlOgnlSingleCharScanner.convertAttributeToSingleQuotes("\"skuCode != 'it\\'s'\""));
        // Already single-quoted
        assertNull(MapperXmlOgnlSingleCharScanner.convertAttributeToSingleQuotes("'skuCode != \"a\"'"));
    }
}
