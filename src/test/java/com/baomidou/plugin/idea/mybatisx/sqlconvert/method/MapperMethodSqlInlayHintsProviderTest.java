package com.baomidou.plugin.idea.mybatisx.sqlconvert.method;

import com.baomidou.plugin.idea.mybatisx.datasource.storage.MybatisXDataSourceState;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.ide.MapperMethodSqlInlayHintsProvider;
import com.intellij.codeInsight.hints.BlockConstraints;
import com.intellij.codeInsight.hints.HorizontalConstraints;
import com.intellij.codeInsight.hints.InlayHintsCollector;
import com.intellij.codeInsight.hints.InlayHintsSink;
import com.intellij.codeInsight.hints.NoSettings;
import com.intellij.codeInsight.hints.presentation.InlayPresentation;
import com.intellij.codeInsight.hints.presentation.RootInlayPresentation;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * Tests for {@link MapperMethodSqlInlayHintsProvider}: anchor positioning (skipping Javadoc),
 * coverage across annotation / default Wrapper / XML-bound abstract methods, strict vs lenient
 * parse mode, settings toggles, and fast-path skipping of non-interface classes.
 */
public class MapperMethodSqlInlayHintsProviderTest extends LightJavaCodeInsightFixtureTestCase {

    private boolean prevAnn;
    private boolean prevDef;
    private boolean prevXml;
    private DefaultMethodParseMode prevParseMode;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        MybatisXDataSourceState state = MybatisXDataSourceState.getInstance();
        prevAnn = state.isShowAnnotationSqlInlay();
        prevDef = state.isShowDefaultMethodSqlInlay();
        prevXml = state.isShowXmlBoundMethodSqlInlay();
        prevParseMode = state.resolveDefaultMethodParseMode();
        state.setShowAnnotationSqlInlay(true);
        state.setShowDefaultMethodSqlInlay(true);
        state.setShowXmlBoundMethodSqlInlay(true);
        state.setDefaultMethodParseModeEnum(DefaultMethodParseMode.LENIENT);

        myFixture.addClass("""
            package org.apache.ibatis.annotations;
            import java.lang.annotation.*;
            @Retention(RetentionPolicy.RUNTIME)
            public @interface Select { String[] value(); }
            """);
        myFixture.addClass("""
            package com.baomidou.mybatisplus.core.conditions;
            public abstract class Wrapper<T> {}
            """);
        myFixture.addClass("""
            package com.baomidou.mybatisplus.core.conditions.query;
            import com.baomidou.mybatisplus.core.conditions.Wrapper;
            import java.util.function.Function;
            public class LambdaQueryWrapper<T> extends Wrapper<T> {
                public <V> LambdaQueryWrapper<T> eq(Function<T, V> col, Object val) { return this; }
            }
            """);
        myFixture.addClass("""
            package com.baomidou.mybatisplus.core.mapper;
            import com.baomidou.mybatisplus.core.conditions.Wrapper;
            import java.util.List;
            public interface BaseMapper<T> {
                List<T> selectList(Wrapper<T> wrapper);
            }
            """);
        myFixture.addClass("""
            package com.example;
            public class DemoDO {
                private String code;
                public String getCode() { return code; }
            }
            """);
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            MybatisXDataSourceState state = MybatisXDataSourceState.getInstance();
            state.setShowAnnotationSqlInlay(prevAnn);
            state.setShowDefaultMethodSqlInlay(prevDef);
            state.setShowXmlBoundMethodSqlInlay(prevXml);
            state.setDefaultMethodParseModeEnum(prevParseMode);
        } finally {
            super.tearDown();
        }
    }

    public void testInlayCollectsAnnotationDefaultAndXmlBoundAndSkipsJavadocAndHelper() {
        myFixture.addFileToProject(
            "mapper/DemoMapper.xml",
            """
            <!DOCTYPE mapper PUBLIC "-//mybatis.org//DTD Mapper 3.0//EN" "http://mybatis.org/dtd/mybatis-3-mapper.dtd">
            <mapper namespace="com.example.DemoMapper">
                <select id="selectFromXml">SELECT code FROM demo</select>
            </mapper>
            """
        );
        PsiFile file = myFixture.configureByText(
            "DemoMapper.java",
            """
            package com.example;
            import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
            import com.baomidou.mybatisplus.core.mapper.BaseMapper;
            import org.apache.ibatis.annotations.Select;
            import java.util.List;

            public interface DemoMapper extends BaseMapper<DemoDO> {

                /**
                 * Javadoc should be skipped when positioning the Run SQL inlay hint.
                 */
                @Select("SELECT code FROM demo WHERE code = #{code}")
                DemoDO selectByAnnotation(String code);

                default List<DemoDO> selectByDefaultWrapper(String code) {
                    return selectList(new LambdaQueryWrapper<DemoDO>().eq(DemoDO::getCode, code));
                }

                default List<DemoDO> selectWithEarlyReturn(String code) {
                    if (code == null) {
                        return List.of();
                    }
                    return selectList(new LambdaQueryWrapper<DemoDO>().eq(DemoDO::getCode, code));
                }

                DemoDO selectFromXml();

                default String pureUtility(String x) {
                    return x == null ? "" : x.trim();
                }
            }
            """
        );

        // Lenient mode: 4 methods (annotation + 2 default + xml-bound), helper skipped
        List<Integer> lenientOffsets = collectOffsets(file);
        assertEquals(4, lenientOffsets.size());

        // Verify Javadoc was skipped: anchor lands on '@Select', not '/**'
        PsiClass cls = ((PsiJavaFile) file).getClasses()[0];
        PsiMethod annMethod = cls.findMethodsByName("selectByAnnotation", false)[0];
        int annOffset = annMethod.getModifierList().getAnnotations()[0].getTextRange().getStartOffset();
        assertEquals(annOffset, lenientOffsets.get(0).intValue());

        // Strict mode: selectWithEarlyReturn hidden -> 3 methods
        MybatisXDataSourceState.getInstance().setDefaultMethodParseModeEnum(DefaultMethodParseMode.STRICT);
        List<Integer> strictOffsets = collectOffsets(file);
        assertEquals(3, strictOffsets.size());

        // Disable default & xml-bound toggles -> only 1 annotation method remains
        MybatisXDataSourceState.getInstance().setDefaultMethodParseModeEnum(DefaultMethodParseMode.LENIENT);
        MybatisXDataSourceState.getInstance().setShowDefaultMethodSqlInlay(false);
        MybatisXDataSourceState.getInstance().setShowXmlBoundMethodSqlInlay(false);
        List<Integer> annOnlyOffsets = collectOffsets(file);
        assertEquals(1, annOnlyOffsets.size());
    }

    public void testNonInterfaceJavaClassReturnsNullCollector() {
        PsiFile file = myFixture.configureByText(
            "PlainService.java",
            """
            package com.example;
            public class PlainService {
                public String hello() { return "hi"; }
            }
            """
        );
        MapperMethodSqlInlayHintsProvider provider = new MapperMethodSqlInlayHintsProvider();
        InlayHintsCollector collector = provider.getCollectorFor(
            file,
            myFixture.getEditor(),
            new NoSettings(),
            new RecordingSink(new ArrayList<>())
        );
        assertNull("Non-interface Java classes must skip inlay collection in fast path", collector);
    }

    private List<Integer> collectOffsets(PsiFile file) {
        List<Integer> offsets = new ArrayList<>();
        RecordingSink sink = new RecordingSink(offsets);
        MapperMethodSqlInlayHintsProvider provider = new MapperMethodSqlInlayHintsProvider();
        InlayHintsCollector collector = provider.getCollectorFor(file, myFixture.getEditor(), new NoSettings(), sink);
        assertNotNull(collector);
        boolean active = true;
        for (PsiElement el : PsiTreeUtil.findChildrenOfType(file, PsiElement.class)) {
            if (!active) {
                break;
            }
            active = collector.collect(el, myFixture.getEditor(), sink);
        }
        assertTrue(active);
        return offsets;
    }

    private static final class RecordingSink implements InlayHintsSink {
        private final List<Integer> blockOffsets;

        private RecordingSink(List<Integer> blockOffsets) {
            this.blockOffsets = blockOffsets;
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
            assertTrue("Method Run SQL inlay must render above method", showAbove);
            blockOffsets.add(offset);
        }

        @Override
        public void addBlockElement(int offset, boolean showAbove,
                                    @NotNull RootInlayPresentation<?> presentation, @NotNull BlockConstraints constraints) {
            assertTrue("Method Run SQL inlay must render above method", showAbove);
            blockOffsets.add(offset);
        }
    }
}
