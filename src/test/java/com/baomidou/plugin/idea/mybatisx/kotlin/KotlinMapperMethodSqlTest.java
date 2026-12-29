package com.baomidou.plugin.idea.mybatisx.kotlin;

import com.baomidou.plugin.idea.mybatisx.kotlin.sqlconvert.KotlinMapperMethodSqlInlayHintsProvider;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.engine.MybatisXmlSqlConverter;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.engine.SqlVariableExtractor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.method.MapperMethodSqlExtractor;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlConversionResult;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlFormatStyle;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlStatementSource;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableSpec;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableType;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableValue;
import com.intellij.codeInsight.hints.BlockConstraints;
import com.intellij.codeInsight.hints.HorizontalConstraints;
import com.intellij.codeInsight.hints.InlayHintsCollector;
import com.intellij.codeInsight.hints.InlayHintsSink;
import com.intellij.codeInsight.hints.NoSettings;
import com.intellij.codeInsight.hints.presentation.InlayPresentation;
import com.intellij.codeInsight.hints.presentation.RootInlayPresentation;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Tests for Kotlin Mapper method Run SQL extraction and inlay hints
 * ({@code @Select/@Update} annotations and XML-bound abstract functions).
 */
public class KotlinMapperMethodSqlTest extends BaseKotlinIntentionTest {

    @Test
    public void testKotlinAnnotationAndXmlBoundExtractionAndInlays() {
        addMybatisAndPersistenceStubs();

        myFixture.addFileToProject(
            "mapper/KtOrderMapper.xml",
            """
            <!DOCTYPE mapper PUBLIC "-//mybatis.org//DTD Mapper 3.0//EN" "http://mybatis.org/dtd/mybatis-3-mapper.dtd">
            <mapper namespace="com.example.kt.KtOrderMapper">
                <select id="findByXml">
                    SELECT id, order_no FROM t_order WHERE id = #{id}
                </select>
            </mapper>
            """
        );

        PsiFile ktFile = myFixture.configureByText(
            "KtOrderMapper.kt",
            """
            package com.example.kt

            import org.apache.ibatis.annotations.Param
            import org.apache.ibatis.annotations.Select
            import org.apache.ibatis.annotations.Update

            interface KtOrderMapper {
                /**
                 * KDoc should be skipped for anchor placement.
                 */
                @Update(\"\"\"
                    UPDATE t_order
                    SET status = CASE WHEN qty < 10 THEN 'LOW' ELSE 'OK' END
                    WHERE order_no = #{orderNo}
                \"\"\")
                fun updateStatus(@Param("orderNo") orderNo: String): Int

                fun findByXml(@Param("id") id: Long): Any?

                fun helperOnly(): String = "noop"
            }
            """
        );

        // 1. Annotation extraction with raw '<'
        int updateOffset = ktFile.getText().indexOf("updateStatus");
        PsiElement updateFn = MapperMethodSqlExtractor.findEnclosingKotlinMapperFunction(ktFile, updateOffset);
        assertNotNull(updateFn);
        MapperMethodSqlExtractor.ExtractedTarget annTarget = MapperMethodSqlExtractor.extractKotlin(getProject(), updateFn);
        assertNotNull(annTarget);
        assertEquals(SqlStatementSource.SourceKind.ANNOTATION, annTarget.source().getSourceKind());
        assertEquals("update", annTarget.source().getTagName());
        assertEquals(SqlVariableType.STRING, annTarget.source().getJavaTypeHints().get("orderNo"));
        List<SqlVariableSpec> specs = SqlVariableExtractor.extract(annTarget.source());
        SqlConversionResult conv = MybatisXmlSqlConverter.convert(
            annTarget.source(),
            specs,
            Map.of("orderNo", new SqlVariableValue(true, SqlVariableType.STRING, "ORD-1")),
            SqlFormatStyle.SINGLE_LINE, null, "mysql"
        );
        assertTrue(conv.getWarnings().isEmpty());
        assertTrue(conv.getExecutableSql().contains("qty < 10"));
        assertTrue(conv.getExecutableSql().contains("order_no = 'ORD-1'"));

        // 2. XML-bound function extraction
        int xmlFnOffset = ktFile.getText().indexOf("findByXml");
        PsiElement xmlFn = MapperMethodSqlExtractor.findEnclosingKotlinMapperFunction(ktFile, xmlFnOffset);
        assertNotNull(xmlFn);
        MapperMethodSqlExtractor.ExtractedTarget xmlTarget = MapperMethodSqlExtractor.extractKotlin(getProject(), xmlFn);
        assertNotNull(xmlTarget);
        assertEquals(SqlStatementSource.SourceKind.XML, xmlTarget.source().getSourceKind());
        assertTrue(xmlTarget.source().getRawXmlBody().contains("SELECT id, order_no FROM t_order"));

        // 3. Inlay provider collects 2 hints (annotation + XML-bound) and skips helperOnly + KDoc
        List<Integer> offsets = new ArrayList<>();
        RecordingSink sink = new RecordingSink(offsets);
        KotlinMapperMethodSqlInlayHintsProvider provider = new KotlinMapperMethodSqlInlayHintsProvider();
        InlayHintsCollector collector = provider.getCollectorFor(ktFile, myFixture.getEditor(), new NoSettings(), sink);
        assertNotNull(collector);
        for (PsiElement el : PsiTreeUtil.findChildrenOfType(ktFile, PsiElement.class)) {
            assertTrue(collector.collect(el, myFixture.getEditor(), sink));
        }
        assertEquals(2, offsets.size());
        int atUpdateOffset = ktFile.getText().indexOf("@Update");
        assertEquals("Anchor must skip KDoc and sit on @Update", atUpdateOffset, offsets.get(0).intValue());
    }

    private static final class RecordingSink implements InlayHintsSink {
        private final List<Integer> offsets;

        private RecordingSink(List<Integer> offsets) {
            this.offsets = offsets;
        }

        @Override
        public void addInlineElement(int offset, boolean relatesToPrecedingText,
                                     @NotNull InlayPresentation presentation, boolean placeAtTheEndOfLine) {
        }

        @Override
        public void addInlineElement(int offset, @NotNull RootInlayPresentation<?> presentation,
                                     @NotNull HorizontalConstraints constraints) {
        }

        @Override
        public void addBlockElement(int offset, boolean relatesToPrecedingText,
                                    boolean showAbove, int priority, @NotNull InlayPresentation presentation) {
            offsets.add(offset);
        }

        @Override
        public void addBlockElement(int offset, boolean showAbove,
                                    @NotNull RootInlayPresentation<?> presentation, @NotNull BlockConstraints constraints) {
            offsets.add(offset);
        }
    }
}
