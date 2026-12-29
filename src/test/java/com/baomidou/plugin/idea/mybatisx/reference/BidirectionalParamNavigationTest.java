package com.baomidou.plugin.idea.mybatisx.reference;

import com.baomidou.plugin.idea.mybatisx.format.config.SqlHighlightingMode;
import com.baomidou.plugin.idea.mybatisx.highlight.MyBatisXSqlPlaceholderElement;
import com.baomidou.plugin.idea.mybatisx.highlight.SqlLanguageResolver;
import com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings;
import com.intellij.lang.injection.InjectedLanguageManager;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.PsiReference;
import com.intellij.psi.javadoc.PsiDocTag;
import com.intellij.psi.search.searches.ReferencesSearch;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import com.intellij.usageView.UsageInfo;
import com.intellij.usages.PsiElementUsageTarget;
import com.intellij.usages.UsageInfo2UsageAdapter;
import com.intellij.usages.UsageTarget;
import com.intellij.usages.rules.UsageFilteringRule;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.Test;

import java.util.Collection;
import java.util.Objects;

/**
 * Verifies bidirectional navigation between Java Mapper parameters / POJO fields and Mapper XML
 * {@code #{...}}, {@code ${...}}, {@code <if test>}, {@code <foreach collection>}, {@code <bind value>},
 * and {@code <include>}d {@code <sql>} fragments.
 */
public class BidirectionalParamNavigationTest extends LightJavaCodeInsightFixtureTestCase {

    private SqlHighlightingMode prevHighlightMode;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        prevHighlightMode = MybatisXSettings.getInstance().getSqlHighlightingModeOption();
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            MybatisXSettings.getInstance().setSqlHighlightingModeOption(prevHighlightMode);
            SqlLanguageResolver.invalidateAndRefreshEditors(false);
        } finally {
            super.tearDown();
        }
    }

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return JAVA_17;
    }

    private void addMybatisStubs() {
        myFixture.addClass(
            "package org.apache.ibatis.annotations;\n" +
                "public @interface Param { String value(); }\n"
        );
        myFixture.addClass(
            "package org.apache.ibatis.annotations;\n" +
                "public @interface Select { String[] value(); }\n"
        );
    }

    @Test
    public void testForwardDollarPlaceholderNavigationInInjectedMyBatisXSqlAndPlainXml() {
        addMybatisStubs();
        myFixture.addClass(
            "package demo;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "public interface TraceMapper {\n" +
                "    int selectByOrder(@Param(\"orderCol\") String orderCol);\n" +
                "}\n"
        );

        MybatisXSettings.getInstance().setSqlHighlightingModeOption(SqlHighlightingMode.ALWAYS);
        SqlLanguageResolver.invalidateAndRefreshEditors(false);

        PsiFile xmlFile = myFixture.configureByText("TraceMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\">\n" +
                "<mapper namespace=\"demo.TraceMapper\">\n" +
                "    <select id=\"selectByOrder\">\n" +
                "        SELECT 1 FROM t ORDER BY ${orderCol}\n" +
                "    </select>\n" +
                "</mapper>\n"
        );

        int hostStart = xmlFile.getText().indexOf("${orderCol}");
        PsiElement injectedLeaf = InjectedLanguageManager.getInstance(getProject())
            .findInjectedElementAt(xmlFile, hostStart + 2);
        assertNotNull("Expected injected MyBatisXSql leaf at ${orderCol}", injectedLeaf);
        assertInstanceOf(injectedLeaf.getParent(), MyBatisXSqlPlaceholderElement.class);

        PsiFile injectedFile = injectedLeaf.getContainingFile();
        PsiReference injectedRef = injectedFile.findReferenceAt(injectedLeaf.getTextRange().getStartOffset() + 2);
        assertNotNull("Expected variable reference on ${orderCol}", injectedRef);
        assertEquals("orderCol", injectedRef.getRangeInElement().substring(injectedRef.getElement().getText()));
        PsiElement resolved = injectedRef.resolve();
        assertInstanceOf(resolved, PsiParameter.class);
        assertEquals("orderCol", ((PsiParameter) resolved).getName());

        MybatisXSettings.getInstance().setSqlHighlightingModeOption(SqlHighlightingMode.DISABLED);
        SqlLanguageResolver.invalidateAndRefreshEditors(false);
        PsiReference plainRef = xmlFile.findReferenceAt(hostStart + 2);
        assertNotNull("Expected variable reference on ${orderCol} in plain XML", plainRef);
        assertEquals(resolved, plainRef.resolve());
    }

    @Test
    public void testReverseNavigationFromMapperParameterToXmlPlaceholdersAndOgnl() {
        addMybatisStubs();
        PsiFile mapperJava = myFixture.configureByText("ProductTraceMapper.java",
            "package demo;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "public interface ProductTraceMapper {\n" +
                "    int selectProductBaseInfo(\n" +
                "        @Param(\"startTime\") String startTime,\n" +
                "        @Param(\"sort_col\") String sortColumn\n" +
                "    );\n" +
                "}\n"
        );

        myFixture.addFileToProject("ProductTraceMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\">\n" +
                "<mapper namespace=\"demo.ProductTraceMapper\">\n" +
                "    <sql id=\"extraDateFilter\">\n" +
                "        AND updated_at &gt;= #{startTime}\n" +
                "    </sql>\n" +
                "    <select id=\"selectProductBaseInfo\">\n" +
                "        SELECT 1 FROM product_trace\n" +
                "        <!-- #{startTime} commented out must be ignored -->\n" +
                "        <where>\n" +
                "            <if test=\"startTime != null and startTime != ''\">\n" +
                "                <![CDATA[ AND created_at >= #{startTime, jdbcType=DATE} ]]>\n" +
                "            </if>\n" +
                "            <include refid=\"extraDateFilter\"/>\n" +
                "        </where>\n" +
                "        ORDER BY ${sort_col}\n" +
                "    </select>\n" +
                "</mapper>\n"
        );

        PsiClass mapperClass = myFixture.findClass("demo.ProductTraceMapper");
        PsiMethod method = mapperClass.getMethods()[0];
        PsiParameter startTimeParam = method.getParameterList().getParameters()[0];
        PsiParameter sortColParam = method.getParameterList().getParameters()[1];

        Collection<PsiReference> startTimeUsages = ReferencesSearch.search(startTimeParam).findAll();
        boolean foundCdataHash = false;
        boolean foundIncludedSqlHash = false;
        boolean foundIfTest = false;
        for (PsiReference ref : startTimeUsages) {
            String hostText = ref.getElement().getText();
            String matched = ref.getRangeInElement().substring(hostText);
            assertEquals("startTime", matched);
            assertFalse("Must ignore commented placeholder", hostText.contains("commented out"));
            if (hostText.contains("created_at >= #{startTime")) {
                foundCdataHash = true;
            }
            if (hostText.contains("updated_at")) {
                foundIncludedSqlHash = true;
            }
            if (hostText.contains("startTime != null")) {
                foundIfTest = true;
            }
        }
        assertTrue("Expected #{startTime} inside CDATA", foundCdataHash);
        assertTrue("Expected #{startTime} inside <include>d <sql>", foundIncludedSqlHash);
        assertTrue("Expected startTime inside <if test>", foundIfTest);

        // @Param("sort_col") alias differs from Java parameter name sortColumn
        Collection<PsiReference> sortUsages = ReferencesSearch.search(sortColParam).findAll();
        boolean foundDollarAlias = false;
        for (PsiReference ref : sortUsages) {
            String hostText = ref.getElement().getText();
            if (hostText.contains("${sort_col}") && "sort_col".equals(ref.getRangeInElement().substring(hostText))) {
                foundDollarAlias = true;
            }
        }
        assertTrue("Expected ${sort_col} usage for aliased @Param parameter", foundDollarAlias);

        // Direct Ctrl+Click on "startTime" string literal inside @Param("startTime")
        int paramLiteralOffset = mapperJava.getText().indexOf("\"startTime\"") + 2;
        PsiElement literalLeaf = mapperJava.findElementAt(paramLiteralOffset);
        PsiElement[] gotoTargets = new MapperParamGotoDeclarationHandler()
            .getGotoDeclarationTargets(literalLeaf, paramLiteralOffset, myFixture.getEditor());
        assertNotNull("Expected @Param(\"startTime\") goto targets", gotoTargets);
        assertTrue("Expected at least 3 XML targets (2 in <if test>, CDATA #{}, <sql> #{})", gotoTargets.length >= 3);
    }

    @Test
    public void testReverseNavigationFromPrivatePojoFieldToXmlHashAndDollar() {
        addMybatisStubs();
        myFixture.addClass(
            "package demo;\n" +
                "public class TraceQuery {\n" +
                "    private String startTime;\n" +
                "    private String orderCol;\n" +
                "    public String getStartTime() { return startTime; }\n" +
                "    public String getOrderCol() { return orderCol; }\n" +
                "}\n"
        );
        myFixture.addClass(
            "package demo;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "public interface TraceQueryMapper {\n" +
                "    int selectByQuery(@Param(\"q\") TraceQuery query);\n" +
                "}\n"
        );
        myFixture.addFileToProject("TraceQueryMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\">\n" +
                "<mapper namespace=\"demo.TraceQueryMapper\">\n" +
                "    <select id=\"selectByQuery\">\n" +
                "        SELECT 1 FROM product_trace\n" +
                "        <if test=\"q.startTime != null\">\n" +
                "            AND created_at &gt;= #{q.startTime}\n" +
                "        </if>\n" +
                "        ORDER BY ${q.orderCol}\n" +
                "    </select>\n" +
                "</mapper>\n"
        );

        PsiClass queryClass = myFixture.findClass("demo.TraceQuery");
        PsiField startTimeField = queryClass.findFieldByName("startTime", false);
        PsiField orderColField = queryClass.findFieldByName("orderCol", false);
        assertNotNull(startTimeField);
        assertNotNull(orderColField);

        Collection<PsiReference> startFieldUsages = ReferencesSearch.search(startTimeField).findAll();
        boolean foundXmlHash = false;
        boolean foundXmlTest = false;
        for (PsiReference ref : startFieldUsages) {
            if ("TraceQueryMapper.xml".equals(ref.getElement().getContainingFile().getName())) {
                String text = ref.getElement().getText();
                if (text.contains("#{q.startTime}")) {
                    foundXmlHash = true;
                }
                if (text.contains("q.startTime != null")) {
                    foundXmlTest = true;
                }
            }
        }
        assertTrue("Expected private POJO field usage in #{q.startTime}", foundXmlHash);
        assertTrue("Expected private POJO field usage in <if test=\"q.startTime != null\">", foundXmlTest);

        Collection<PsiReference> orderFieldUsages = ReferencesSearch.search(orderColField).findAll();
        boolean foundXmlDollar = false;
        for (PsiReference ref : orderFieldUsages) {
            if ("TraceQueryMapper.xml".equals(ref.getElement().getContainingFile().getName())
                && ref.getElement().getText().contains("${q.orderCol}")) {
                foundXmlDollar = true;
            }
        }
        assertTrue("Expected private POJO field usage in ${q.orderCol}", foundXmlDollar);
    }

    @Test
    public void testShadowingByForeachAndBindIsRespected() {
        addMybatisStubs();
        myFixture.addClass(
            "package demo;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "import java.util.List;\n" +
                "public interface ShadowMapper {\n" +
                "    int selectWithShadow(@Param(\"item\") String item, @Param(\"items\") List<String> items);\n" +
                "}\n"
        );
        myFixture.addFileToProject("ShadowMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\">\n" +
                "<mapper namespace=\"demo.ShadowMapper\">\n" +
                "    <select id=\"selectWithShadow\">\n" +
                "        SELECT 1 FROM t\n" +
                "        WHERE a = #{item}\n" +
                "        AND b IN\n" +
                "        <foreach collection=\"items\" item=\"item\" open=\"(\" separator=\",\" close=\")\">\n" +
                "            #{item}\n" +
                "        </foreach>\n" +
                "        <bind name=\"item\" value=\"'%' + item + '%'\"/>\n" +
                "        AND c LIKE #{item}\n" +
                "    </select>\n" +
                "</mapper>\n"
        );

        PsiClass mapperClass = myFixture.findClass("demo.ShadowMapper");
        PsiParameter itemParam = mapperClass.getMethods()[0].getParameterList().getParameters()[0];
        Collection<PsiReference> usages = ReferencesSearch.search(itemParam).findAll();

        InjectedLanguageManager ilm = InjectedLanguageManager.getInstance(getProject());
        java.util.Set<String> matchedHostSpans = new java.util.HashSet<>();
        for (PsiReference ref : usages) {
            PsiElement elem = ref.getElement();
            PsiElement hostOrElem = ilm.isInjectedFragment(elem.getContainingFile())
                ? ilm.getInjectionHost(elem)
                : elem;
            assertNotNull("Expected valid host element for usage: " + elem.getText(), hostOrElem);
            com.intellij.psi.xml.XmlTag enclosingTag = PsiTreeUtil.getParentOfType(hostOrElem, com.intellij.psi.xml.XmlTag.class, false);
            assertFalse("Shadowed #{item} inside <foreach> must not match method parameter",
                enclosingTag != null && "foreach".equals(enclosingTag.getName()));
            String hostText = hostOrElem.getText();
            assertFalse("Shadowed #{item} after <bind name=\"item\"> must not match method parameter",
                hostText.contains("AND c LIKE"));
            if (hostText.contains("WHERE a = #{item}")) {
                matchedHostSpans.add("where-item");
            } else if (hostText.contains("'%' + item + '%'")) {
                matchedHostSpans.add("bind-value-item");
            }
        }
        assertEquals("Expected exactly 2 non-shadowed usages (WHERE a = #{item} and <bind value>)", 2, matchedHostSpans.size());
    }

    @Test
    public void testMapperParamExcludesJavadocAndDeduplicatesXmlUsages() {
        addMybatisStubs();
        PsiFile mapperJava = myFixture.configureByText("FactoryOrderBoxMapper.java",
            "package demo;\n" +
                "import org.apache.ibatis.annotations.Param;\n" +
                "public interface FactoryOrderBoxMapper {\n" +
                "    /**\n" +
                "     * Update QC status.\n" +
                "     * @param orderNo order number\n" +
                "     */\n" +
                "    int updateQualityControlStatus(@Param(\"orderNo\") String orderNo);\n" +
                "\n" +
                "    /**\n" +
                "     * Default helper.\n" +
                "     * @param orderNo helper order number\n" +
                "     */\n" +
                "    default int helper(String orderNo) {\n" +
                "        return orderNo == null ? 0 : 1;\n" +
                "    }\n" +
                "}\n"
        );
        myFixture.addFileToProject("FactoryOrderBoxMapper.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                "<!DOCTYPE mapper PUBLIC \"-//mybatis.org//DTD Mapper 3.0//EN\" \"http://mybatis.org/dtd/mybatis-3-mapper.dtd\">\n" +
                "<mapper namespace=\"demo.FactoryOrderBoxMapper\">\n" +
                "    <update id=\"updateQualityControlStatus\">\n" +
                "        UPDATE t_box SET status = 1 WHERE order_no = #{orderNo}\n" +
                "    </update>\n" +
                "</mapper>\n"
        );

        MybatisXSettings.getInstance().setSqlHighlightingModeOption(SqlHighlightingMode.ALWAYS);
        SqlLanguageResolver.invalidateAndRefreshEditors(false);

        PsiClass mapperClass = myFixture.findClass("demo.FactoryOrderBoxMapper");
        PsiMethod xmlMethod = mapperClass.findMethodsByName("updateQualityControlStatus", false)[0];
        PsiParameter xmlParam = xmlMethod.getParameterList().getParameters()[0];
        PsiMethod defaultMethod = mapperClass.findMethodsByName("helper", false)[0];
        PsiParameter defaultParam = defaultMethod.getParameterList().getParameters()[0];

        // 1. Ctrl+Click / Ctrl+B on parameter identifier jumps straight to XML without Javadoc @param or duplicates.
        PsiElement paramIdentifier = xmlParam.getNameIdentifier();
        assertNotNull(paramIdentifier);
        PsiElement[] gotoTargets = new MapperParamGotoDeclarationHandler()
            .getGotoDeclarationTargets(paramIdentifier, paramIdentifier.getTextOffset(), myFixture.getEditor());
        assertNotNull("Expected direct goto target from parameter name", gotoTargets);
        assertEquals("Expected exactly 1 deduplicated XML target", 1, gotoTargets.length);
        assertEquals("FactoryOrderBoxMapper.xml", gotoTargets[0].getContainingFile().getName());

        // 2. Default method parameter must NOT be hijacked by MapperParamGotoDeclarationHandler.
        PsiElement defaultParamId = defaultParam.getNameIdentifier();
        assertNotNull(defaultParamId);
        assertNull("Default method parameter must keep IDEA default navigation",
            new MapperParamGotoDeclarationHandler()
                .getGotoDeclarationTargets(defaultParamId, defaultParamId.getTextOffset(), myFixture.getEditor()));

        // 3. UsageFilteringRule hides Javadoc @param and injected SQL duplicate for bound Mapper parameter,
        //    keeps host XML reference, and preserves Javadoc @param for default/non-mapper methods.
        UsageFilteringRule rule = new MapperParamDocUsageFilteringRuleProvider().getActiveRules(getProject())[0];
        UsageTarget[] mapperTargets = new UsageTarget[]{simplePsiTarget(xmlParam)};
        UsageTarget[] defaultTargets = new UsageTarget[]{simplePsiTarget(defaultParam)};

        Collection<PsiReference> allRefs = ReferencesSearch.search(xmlParam).findAll();
        int visibleXmlCount = 0;
        boolean sawJavadocRef = false;
        for (PsiReference ref : allRefs) {
            UsageInfo2UsageAdapter usage = new UsageInfo2UsageAdapter(new UsageInfo(ref));
            PsiDocTag docTag = PsiTreeUtil.getParentOfType(ref.getElement(), PsiDocTag.class, false);
            if (docTag != null && "param".equals(docTag.getName())) {
                sawJavadocRef = true;
                assertFalse("Mapper Javadoc @param must be hidden", rule.isVisible(usage, mapperTargets));
                assertEquals("Javadoc @param must still resolve back to parameter", xmlParam, ref.resolve());
            } else if ("FactoryOrderBoxMapper.xml".equals(ref.getElement().getContainingFile().getName())
                || (ref.getElement().getContainingFile().getVirtualFile() != null
                && ref.getElement().getContainingFile().getVirtualFile().getName().equals("FactoryOrderBoxMapper.xml"))) {
                if (rule.isVisible(usage, mapperTargets)) {
                    visibleXmlCount++;
                }
            }
        }
        assertTrue("Expected Javadoc @param reference to still exist for forward navigation", sawJavadocRef);
        assertEquals("Expected exactly 1 visible XML usage after filtering/dedup", 1, visibleXmlCount);

        // Verify default method Javadoc @param stays visible.
        boolean sawVisibleDefaultDoc = false;
        for (PsiReference ref : ReferencesSearch.search(defaultParam).findAll()) {
            PsiDocTag docTag = PsiTreeUtil.getParentOfType(ref.getElement(), PsiDocTag.class, false);
            if (docTag != null && "param".equals(docTag.getName())) {
                UsageInfo2UsageAdapter usage = new UsageInfo2UsageAdapter(new UsageInfo(ref));
                assertTrue("Default method Javadoc @param must remain visible", rule.isVisible(usage, defaultTargets));
                sawVisibleDefaultDoc = true;
            }
        }
        assertTrue("Expected default method Javadoc @param reference", sawVisibleDefaultDoc);

        // Sanity check with SQL highlighting disabled (plain XML mode).
        MybatisXSettings.getInstance().setSqlHighlightingModeOption(SqlHighlightingMode.DISABLED);
        SqlLanguageResolver.invalidateAndRefreshEditors(false);
        int plainVisibleXmlCount = 0;
        for (PsiReference ref : ReferencesSearch.search(xmlParam).findAll()) {
            if ("FactoryOrderBoxMapper.xml".equals(ref.getElement().getContainingFile().getName())) {
                UsageInfo2UsageAdapter usage = new UsageInfo2UsageAdapter(new UsageInfo(ref));
                if (rule.isVisible(usage, mapperTargets)) {
                    plainVisibleXmlCount++;
                }
            }
        }
        assertEquals("Expected exactly 1 visible XML usage in plain XML mode", 1, plainVisibleXmlCount);

        assertNotNull(mapperJava);
    }

    private static UsageTarget simplePsiTarget(@NotNull PsiElement element) {
        return new PsiElementUsageTarget() {
            @Override
            public @NotNull PsiElement getElement() {
                return element;
            }

            @Override
            public void findUsages() {
            }

            @Override
            public @NotNull String getName() {
                return Objects.toString(element.getText(), "");
            }

            @Override
            public @NotNull com.intellij.navigation.ItemPresentation getPresentation() {
                return new com.intellij.navigation.ItemPresentation() {
                    @Override
                    public @Nullable String getPresentableText() {
                        return getName();
                    }

                    @Override
                    public @Nullable javax.swing.Icon getIcon(boolean unused) {
                        return null;
                    }
                };
            }

            @Override
            public boolean isValid() {
                return element.isValid();
            }
        };
    }
}
