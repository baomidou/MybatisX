package com.baomidou.plugin.idea.mybatisx.sqlconvert.ide;

import com.baomidou.plugin.idea.mybatisx.datasource.storage.MybatisXDataSourceState;
import com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings;
import com.baomidou.plugin.idea.mybatisx.setting.PluginLanguage;
import com.intellij.codeInsight.daemon.LineMarkerInfo;
import com.intellij.openapi.actionSystem.ActionUiKind;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.Presentation;
import com.intellij.openapi.actionSystem.impl.SimpleDataContext;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;

import java.util.ArrayList;
import java.util.List;

/**
 * Tests for {@link CallerRunSqlLineMarkerProvider}, {@link ConvertXmlToSqlAction}, and
 * {@link ConvertXmlToSqlIntention} at caller sites: Gutter rendering, same-line multi-call
 * aggregation, setting toggle, zero false positives on ordinary calls, and i18n presentation.
 */
public class CallerRunSqlLineMarkerAndIntentionTest extends LightJavaCodeInsightFixtureTestCase {

    private boolean prevShowCallerGutter;
    private String prevLanguage;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        prevShowCallerGutter = MybatisXDataSourceState.getInstance().isShowCallerRunSqlGutter();
        prevLanguage = MybatisXSettings.getInstance().getLanguage();
        MybatisXDataSourceState.getInstance().setShowCallerRunSqlGutter(true);

        myFixture.addClass("""
            package org.apache.ibatis.annotations;
            import java.lang.annotation.*;
            @Retention(RetentionPolicy.RUNTIME)
            public @interface Select { String[] value(); }
            """);
        myFixture.addClass("""
            package com.baomidou.mybatisplus.core.mapper;
            import java.io.Serializable;
            public interface BaseMapper<T> {
                T selectById(Serializable id);
                int deleteById(Serializable id);
            }
            """);
        myFixture.addClass("""
            package com.example;
            public class ItemDO {
                private Long id;
                public Long getId() { return id; }
            }
            """);
        myFixture.addClass("""
            package com.example;
            import com.baomidou.mybatisplus.core.mapper.BaseMapper;
            import org.apache.ibatis.annotations.Select;
            public interface ItemMapper extends BaseMapper<ItemDO> {
                @Select("SELECT id FROM item_do WHERE id = #{id}")
                ItemDO findAnnotated(Long id);
            }
            """);
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            MybatisXDataSourceState.getInstance().setShowCallerRunSqlGutter(prevShowCallerGutter);
            MybatisXSettings.getInstance().setLanguageOption(PluginLanguage.fromCode(prevLanguage));
        } finally {
            super.tearDown();
        }
    }

    public void testGutterIconsSameLineAggregationToggleAndActionIntention() {
        PsiFile serviceFile = myFixture.configureByText("ItemService.java", """
            package com.example;
            import java.util.ArrayList;
            import java.util.List;

            public class ItemService {
                private ItemMapper itemMapper;

                public void process(Long a, Long b) {
                    List<String> localList = new ArrayList<>();
                    localList.add("x");
                    localList.remove(0);
                    System.out.println(localList.size());

                    ItemDO first = itemMapper.selectById(a);
                    ItemDO second = itemMapper.findAnnotated(b);
                    compareTwo(itemMapper.selectById(a), itemMapper.deleteById(b));
                }

                private void compareTwo(Object x, Object y) {}
            }
            """);

        // 1. Collect Gutter markers: 3 lines with Mapper calls (the 3rd line merges 2 calls into 1 icon!),
        //    and ZERO false positives on localList.add / localList.remove / System.out.println / compareTwo!
        List<LineMarkerInfo<?>> markers = collectMarkers(serviceFile);
        assertEquals("Expected 3 Gutter icons (2 single-call lines + 1 merged 2-call line)", 3, markers.size());

        MybatisXSettings.getInstance().setLanguageOption(PluginLanguage.CHINESE);
        List<LineMarkerInfo<?>> zhMarkers = collectMarkers(serviceFile);
        assertTrue(zhMarkers.get(0).getLineMarkerTooltip().contains("itemMapper.selectById(a)"));
        assertTrue(
            "Merged same-line tooltip must mention 2 calls: " + zhMarkers.get(2).getLineMarkerTooltip(),
            zhMarkers.get(2).getLineMarkerTooltip().contains("2")
        );

        // 2. Disabling showCallerRunSqlGutter hides all caller Gutter icons
        MybatisXDataSourceState.getInstance().setShowCallerRunSqlGutter(false);
        assertTrue(collectMarkers(serviceFile).isEmpty());
        MybatisXDataSourceState.getInstance().setShowCallerRunSqlGutter(true);

        // 3. Action & Intention at caller call expression vs ordinary call
        ConvertXmlToSqlIntention intention = new ConvertXmlToSqlIntention();
        ConvertXmlToSqlAction action = new ConvertXmlToSqlAction();

        int onMapperCall = serviceFile.getText().indexOf("selectById(a)");
        myFixture.getEditor().getCaretModel().moveToOffset(onMapperCall + 3);
        assertTrue(intention.isAvailable(getProject(), myFixture.getEditor(), serviceFile));
        assertEquals("[MybatisX] 运行 SQL", intention.getText());
        Presentation zhPres = updateAction(action, serviceFile);
        assertTrue(zhPres.isEnabledAndVisible());
        assertEquals("运行 SQL (MyBatisX)", zhPres.getText());

        MybatisXSettings.getInstance().setLanguageOption(PluginLanguage.ENGLISH);
        assertTrue(intention.isAvailable(getProject(), myFixture.getEditor(), serviceFile));
        assertEquals("[MybatisX] Run SQL", intention.getText());
        Presentation enPres = updateAction(action, serviceFile);
        assertTrue(enPres.isEnabledAndVisible());
        assertEquals("Run SQL (MyBatisX)", enPres.getText());

        // On localList.remove(0) -> NOT available!
        int onListRemove = serviceFile.getText().indexOf("remove(0)");
        myFixture.getEditor().getCaretModel().moveToOffset(onListRemove + 2);
        assertFalse(intention.isAvailable(getProject(), myFixture.getEditor(), serviceFile));
        assertFalse(updateAction(action, serviceFile).isEnabledAndVisible());
    }

    private List<LineMarkerInfo<?>> collectMarkers(PsiFile file) {
        List<LineMarkerInfo<?>> out = new ArrayList<>();
        List<PsiElement> elements = new ArrayList<>(PsiTreeUtil.findChildrenOfType(file, PsiElement.class));
        CallerRunSqlLineMarkerProvider provider = new CallerRunSqlLineMarkerProvider();
        for (PsiElement el : elements) {
            assertNull("Fast pass must always return null", provider.getLineMarkerInfo(el));
        }
        provider.collectSlowLineMarkers(elements, out);
        return out;
    }

    private Presentation updateAction(AnAction action, PsiFile file) {
        var ctx = SimpleDataContext.builder()
            .add(CommonDataKeys.PROJECT, getProject())
            .add(CommonDataKeys.EDITOR, myFixture.getEditor())
            .add(CommonDataKeys.PSI_FILE, file)
            .build();
        AnActionEvent event = AnActionEvent.createEvent(
            action, ctx, new Presentation(), "test", ActionUiKind.NONE, null
        );
        action.update(event);
        return event.getPresentation();
    }
}
