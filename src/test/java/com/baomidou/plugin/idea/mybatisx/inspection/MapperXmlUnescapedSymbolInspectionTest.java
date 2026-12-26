package com.baomidou.plugin.idea.mybatisx.inspection;

import com.baomidou.plugin.idea.mybatisx.format.config.XmlComparisonFixStrategy;
import com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings;
import com.intellij.codeInsight.daemon.impl.HighlightInfo;
import com.intellij.codeInsight.intention.IntentionAction;
import com.intellij.lang.annotation.HighlightSeverity;
import com.intellij.psi.PsiFile;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;

import java.util.List;

public class MapperXmlUnescapedSymbolInspectionTest extends BasePlatformTestCase {

    private XmlComparisonFixStrategy originalStrategy;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        originalStrategy = MybatisXSettings.getInstance().getXmlComparisonFixStrategyOption();
        MybatisXSettings.getInstance().setXmlComparisonFixStrategyOption(XmlComparisonFixStrategy.ENTITY);
        myFixture.enableInspections(MapperXmlUnescapedSymbolInspection.class);
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            MybatisXSettings.getInstance().setXmlComparisonFixStrategyOption(originalStrategy);
        } finally {
            super.tearDown();
        }
    }

    public void testReportsErrorAndFixesWithXmlEntityByDefault() {
        PsiFile file = myFixture.addFileToProject("mapper/StockMapper.xml",
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <mapper namespace="com.example.StockMapper">
                <select id="selectMatchedEpc" resultType="map">
                    SELECT CASE WHEN tp.avail_qty <caret>> 0 THEN 'AVAILABLE' ELSE 'OCCUPIED' END AS status
                    FROM mrc_tag_position tp
                </select>
            </mapper>
            """
        );
        myFixture.configureFromExistingVirtualFile(file.getVirtualFile());

        List<HighlightInfo> errors = myFixture.doHighlighting().stream()
            .filter(info -> info.getSeverity() == HighlightSeverity.ERROR
                && info.getDescription() != null
                && info.getDescription().contains(">"))
            .toList();
        assertSize(1, errors);
        String description = errors.get(0).getDescription();
        String tooltip = errors.get(0).getToolTip();
        assertTrue("Expected literal '&gt;' entity in description, got: " + description,
            description != null && description.contains("'&gt;'"));
        assertTrue("Expected HTML-escaped '&amp;gt;' in tooltip, got: " + tooltip,
            tooltip != null && tooltip.contains("&amp;gt;"));

        List<IntentionAction> fixes = myFixture.getAvailableIntentions().stream()
            .filter(a -> a.getText().contains("&gt;") || a.getText().contains("<![CDATA[>]]>"))
            .toList();
        assertTrue("Expected both entity and CDATA quick-fixes, got: " + fixes, fixes.size() >= 2);
        assertTrue("Entity fix should be prioritized when strategy=ENTITY: " + fixes.get(0).getText(),
            fixes.get(0).getText().contains("&gt;"));

        myFixture.launchAction(fixes.get(0));
        assertTrue(myFixture.getFile().getText().contains("tp.avail_qty &gt; 0"));
        assertEmpty(findInspectionErrors());
    }

    public void testUsesCdataFixFirstWhenConfigured() {
        MybatisXSettings.getInstance().setXmlComparisonFixStrategyOption(XmlComparisonFixStrategy.CDATA);
        PsiFile file = myFixture.addFileToProject("mapper/StockMapper.xml",
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <mapper namespace="com.example.StockMapper">
                <select id="selectMatchedEpc" resultType="map">
                    SELECT * FROM t WHERE qty <caret><= 10
                </select>
            </mapper>
            """
        );
        myFixture.configureFromExistingVirtualFile(file.getVirtualFile());

        List<HighlightInfo> errors = findInspectionErrors();
        assertFalse(errors.isEmpty());
        String description = errors.get(0).getDescription();
        String tooltip = errors.get(0).getToolTip();
        assertTrue("Expected '<=' and '<![CDATA[<=]]>' in description, got: " + description,
            description != null && description.contains("<=") && description.contains("<![CDATA[<=]]>"));
        assertTrue("Expected HTML-escaped CDATA snippet in tooltip, got: " + tooltip,
            tooltip != null && tooltip.contains("&lt;![CDATA[&lt;=]]&gt;"));

        List<IntentionAction> fixes = myFixture.getAvailableIntentions().stream()
            .filter(a -> a.getText().contains("&lt;=") || a.getText().contains("<![CDATA[<=]]>"))
            .toList();
        assertTrue("Expected both CDATA and entity quick-fixes, got: " + fixes, fixes.size() >= 2);
        assertTrue("CDATA fix should be prioritized when strategy=CDATA: " + fixes.get(0).getText(),
            fixes.get(0).getText().contains("<![CDATA[<=]]>"));

        myFixture.launchAction(fixes.get(0));
        assertTrue(myFixture.getFile().getText().contains("qty <![CDATA[<=]]> 10"));
        assertEmpty(findInspectionErrors());
    }

    public void testDoesNotReportInsideCdataOrDynamicTagAttributes() {
        PsiFile file = myFixture.addFileToProject("mapper/CleanMapper.xml",
            """
            <?xml version="1.0" encoding="UTF-8"?>
            <mapper namespace="com.example.CleanMapper">
                <select id="find" resultType="map">
                    SELECT * FROM t
                    <where>
                        <if test="age != null and age > 0">
                            AND age &gt;= #{age}
                        </if>
                        <![CDATA[
                            AND qty < 100 AND amount > 0
                        ]]>
                    </where>
                </select>
            </mapper>
            """
        );
        myFixture.configureFromExistingVirtualFile(file.getVirtualFile());
        assertEmpty(findInspectionErrors());
    }

    private List<HighlightInfo> findInspectionErrors() {
        return myFixture.doHighlighting().stream()
            .filter(info -> info.getSeverity() == HighlightSeverity.ERROR
                && info.getDescription() != null
                && (info.getDescription().contains("CDATA")
                    || info.getDescription().contains("unescaped")
                    || info.getDescription().contains("未转义")))
            .toList();
    }
}
