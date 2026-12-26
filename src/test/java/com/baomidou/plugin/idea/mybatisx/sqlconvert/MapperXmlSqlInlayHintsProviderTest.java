package com.baomidou.plugin.idea.mybatisx.sqlconvert;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.ide.MapperXmlSqlInlayHintsProvider;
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
import com.intellij.psi.xml.XmlTag;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * Regression tests for {@link MapperXmlSqlInlayHintsProvider} ensuring inlay hint collection
 * does not terminate after the first statement tag in a Mapper XML file.
 */
public class MapperXmlSqlInlayHintsProviderTest extends LightJavaCodeInsightFixtureTestCase {

    public void testCollectContinuesAcrossAllStatementTags() {
        PsiFile file = myFixture.configureByText(
            "UserMapper.xml",
            """
            <mapper namespace="com.example.UserMapper">
                <select id="selectFirst">
                    SELECT id FROM t_user WHERE id = #{id}
                </select>
                <!-- comment between statements -->
                <select id="selectSecond">
                    SELECT name FROM t_user WHERE id = #{id}
                </select>
                <insert id="insertOne">
                    INSERT INTO t_user(name) VALUES (#{name})
                </insert>
                <update id="updateOne">
                    UPDATE t_user SET name = #{name} WHERE id = #{id}
                </update>
                <delete id="deleteOne">
                    DELETE FROM t_user WHERE id = #{id}
                </delete>
            </mapper>
            """
        );

        List<Integer> collectedOffsets = new ArrayList<>();
        InlayHintsSink recordingSink = new RecordingSink(collectedOffsets);

        MapperXmlSqlInlayHintsProvider provider = new MapperXmlSqlInlayHintsProvider();
        InlayHintsCollector collector = provider.getCollectorFor(
            file,
            myFixture.getEditor(),
            new NoSettings(),
            recordingSink
        );
        assertNotNull(collector);

        // Simulate InlayHintsPass: stop calling collector once it returns false.
        boolean active = true;
        for (PsiElement element : PsiTreeUtil.findChildrenOfType(file, PsiElement.class)) {
            if (!active) {
                break;
            }
            active = collector.collect(element, myFixture.getEditor(), recordingSink);
        }

        assertTrue("Collector must keep returning true after collecting hints", active);
        assertEquals("Expected hints for all 5 SQL statement tags", 5, collectedOffsets.size());

        List<XmlTag> statementTags = PsiTreeUtil.findChildrenOfType(file, XmlTag.class).stream()
            .filter(MapperXmlSqlInlayHintsProvider::isTargetStatementTag)
            .toList();
        assertEquals(5, statementTags.size());
        for (int i = 0; i < statementTags.size(); i++) {
            assertEquals(
                "Hint offset must match tag start offset for " + statementTags.get(i).getAttributeValue("id"),
                statementTags.get(i).getTextRange().getStartOffset(),
                collectedOffsets.get(i).intValue()
            );
        }
    }

    public void testNonMapperXmlReturnsNullCollector() {
        PsiFile file = myFixture.configureByText(
            "config.xml",
            "<configuration><settings/></configuration>"
        );
        MapperXmlSqlInlayHintsProvider provider = new MapperXmlSqlInlayHintsProvider();
        InlayHintsCollector collector = provider.getCollectorFor(
            file,
            myFixture.getEditor(),
            new NoSettings(),
            new RecordingSink(new ArrayList<>())
        );
        assertNull(collector);
    }

    private static final class RecordingSink implements InlayHintsSink {
        private final List<Integer> blockOffsets;

        private RecordingSink(List<Integer> blockOffsets) {
            this.blockOffsets = blockOffsets;
        }

        @Override
        public void addInlineElement(int offset,
                                     boolean relatesToPrecedingText,
                                     @NotNull InlayPresentation presentation,
                                     boolean placeAtTheEndOfLine) {
        }

        @Override
        public void addInlineElement(int offset,
                                     @NotNull RootInlayPresentation<?> presentation,
                                     @NotNull HorizontalConstraints constraints) {
        }

        @Override
        public void addBlockElement(int offset,
                                    boolean relatesToPrecedingText,
                                    boolean showAbove,
                                    int priority,
                                    @NotNull InlayPresentation presentation) {
            assertTrue("Hints should be placed above statement tag", showAbove);
            blockOffsets.add(offset);
        }

        @Override
        public void addBlockElement(int offset,
                                    boolean showAbove,
                                    @NotNull RootInlayPresentation<?> presentation,
                                    @NotNull BlockConstraints constraints) {
            assertTrue("Hints should be placed above statement tag", showAbove);
            blockOffsets.add(offset);
        }
    }
}
