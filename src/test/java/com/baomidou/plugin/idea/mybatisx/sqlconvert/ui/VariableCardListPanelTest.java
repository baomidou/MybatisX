package com.baomidou.plugin.idea.mybatisx.sqlconvert.ui;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableSpec;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableType;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableValue;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.paste.SmartPasteAligner.UnmatchedEntry;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.sample.DbRecentSampleResult;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.sample.DbRecentSampleResult.SampleTuple;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.sample.SqlVariableColumnBindingExtractor.VariableColumnBinding;
import org.junit.Test;

import javax.swing.AbstractButton;
import java.awt.Component;
import java.awt.Container;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class VariableCardListPanelTest {

    @Test
    public void testChipClickSwitchesScalarTogglesCollectionAndAppliesTuple() {
        List<SqlVariableSpec> specs = List.of(
            new SqlVariableSpec("subjectNo", SqlVariableType.STRING, true, false, null, null, null, null),
            new SqlVariableSpec("areaNo", SqlVariableType.STRING, true, false, null, null, null, null),
            new SqlVariableSpec("skuCodes", SqlVariableType.COLLECTION, false, false, SqlVariableType.STRING, null, null, null)
        );
        Map<String, SqlVariableValue> values = new LinkedHashMap<>();
        values.put("subjectNo", SqlVariableValue.enabled(SqlVariableType.STRING, "subjectNo_1"));
        values.put("areaNo", SqlVariableValue.enabled(SqlVariableType.STRING, "areaNo_1"));
        values.put("skuCodes", SqlVariableValue.disabled(SqlVariableType.COLLECTION, ""));

        Map<String, VariableColumnBinding> bindings = Map.of(
            "subjectNo", new VariableColumnBinding("subjectNo", "tp", null, "mrc_tag_position", "subject_no", "="),
            "areaNo", new VariableColumnBinding("areaNo", "wl", null, "ftw_warehouse_location", "warehouse_area_no", "=")
        );

        AtomicInteger changeCount = new AtomicInteger(0);
        VariableCardListPanel panel = new VariableCardListPanel(
            specs,
            values,
            bindings,
            immediate -> changeCount.incrementAndGet(),
            (mode, force) -> {
            },
            msg -> {
            }
        );

        panel.setDbSamplingAvailable(true);
        SampleTuple tuple1 = new SampleTuple(
            Map.of("subjectNo", "SUBJ_DB_1", "areaNo", "AREA_DB_1"),
            "12-30 10:00",
            "SUBJ_DB_1 / AREA_DB_1 (12-30 10:00)"
        );
        panel.applyDbSampleResult(new DbRecentSampleResult(
            true,
            List.of(tuple1),
            Map.of(
                "subjectNo", List.of("SUBJ_DB_1", "SUBJ_DB_2"),
                "areaNo", List.of("AREA_DB_1"),
                "skuCodes", List.of("SKU_A", "SKU_B")
            ),
            "update_time",
            false,
            null
        ));

        // 1. Click a DB recent chip for scalar variable
        AbstractButton subj2Chip = findButtonByText(panel, "SUBJ_DB_2");
        assertNotNull("Expected DB recent chip SUBJ_DB_2", subj2Chip);
        subj2Chip.doClick();
        assertEquals("SUBJ_DB_2", values.get("subjectNo").getRawText());
        assertTrue(values.get("subjectNo").isEnabled());
        assertTrue(changeCount.get() >= 1);

        // 2. Click collection chips to multi-select toggle (add SKU_A, add SKU_B, then remove SKU_A)
        AbstractButton skuAChip = findButtonByText(panel, "SKU_A");
        assertNotNull(skuAChip);
        skuAChip.doClick();
        assertTrue(values.get("skuCodes").isEnabled());
        assertEquals("SKU_A", values.get("skuCodes").getRawText());

        AbstractButton skuBChip = findButtonByText(panel, "SKU_B");
        assertNotNull(skuBChip);
        skuBChip.doClick();
        assertEquals("SKU_A, SKU_B", values.get("skuCodes").getRawText());

        AbstractButton activeSkuAChip = findButtonByText(panel, "✓ SKU_A");
        assertNotNull("Selected collection chip should display checkmark", activeSkuAChip);
        activeSkuAChip.doClick();
        assertEquals("SKU_B", values.get("skuCodes").getRawText());

        // 3. Click joint tuple chip to fill both subjectNo & areaNo together
        AbstractButton tupleChip = findButtonContaining(panel, "SUBJ_DB_1 / AREA_DB_1");
        assertNotNull("Expected joint tuple chip", tupleChip);
        tupleChip.doClick();
        assertEquals("SUBJ_DB_1", values.get("subjectNo").getRawText());
        assertEquals("AREA_DB_1", values.get("areaNo").getRawText());

        // 4. Verify unmatched paste bar displays unmatched entries and clears cleanly
        panel.setPasteCandidates(Map.of(), List.of(new UnmatchedEntry("zoneCode", "Z99", false)));
        AbstractButton unmatchedChip = findButtonContaining(panel, "zoneCode: Z99");
        assertNotNull("Expected unmatched paste chip", unmatchedChip);
        panel.clearUnmatchedEntries();
        assertFalse(findAllButtons(panel).stream().anyMatch(b -> b.getText() != null && b.getText().contains("zoneCode: Z99")));
    }

    private static AbstractButton findButtonByText(Container root, String exactText) {
        for (AbstractButton btn : findAllButtons(root)) {
            if (exactText.equals(btn.getText())) {
                return btn;
            }
        }
        return null;
    }

    private static AbstractButton findButtonContaining(Container root, String needle) {
        for (AbstractButton btn : findAllButtons(root)) {
            if (btn.getText() != null && btn.getText().contains(needle)) {
                return btn;
            }
        }
        return null;
    }

    private static List<AbstractButton> findAllButtons(Container root) {
        List<AbstractButton> result = new ArrayList<>();
        collectButtons(root, result);
        return result;
    }

    private static void collectButtons(Container container, List<AbstractButton> out) {
        for (Component c : container.getComponents()) {
            if (c instanceof AbstractButton btn && btn.isVisible()) {
                out.add(btn);
            }
            if (c instanceof Container child && child.isVisible()) {
                collectButtons(child, out);
            }
        }
    }
}
