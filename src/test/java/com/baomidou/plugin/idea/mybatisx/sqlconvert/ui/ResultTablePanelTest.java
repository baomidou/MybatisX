package com.baomidou.plugin.idea.mybatisx.sqlconvert.ui;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.db.SqlExecutionBridge.SqlExecutionOutcome;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.TableKeyInfo;
import com.intellij.ui.table.JBTable;
import org.junit.Assert;
import org.junit.Test;

import javax.swing.JLabel;
import javax.swing.RowSorter;
import javax.swing.SortOrder;
import javax.swing.SwingConstants;
import javax.swing.table.TableCellRenderer;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class ResultTablePanelTest {

    @Test
    public void testNumericColumnSortsNumericallyInsteadOfLexicographically() {
        ResultTablePanel panel = new ResultTablePanel(() -> {
        });
        SqlExecutionOutcome outcome = SqlExecutionOutcome.resultSetRich(
            List.of("qty", "code"),
            List.of("INT", "VARCHAR"),
            List.of(
                List.of("10", "C"),
                List.of("2", "A"),
                List.of("100", "D"),
                List.of("1", "B")
            ),
            false,
            5L,
            List.of(Types.INTEGER, Types.VARCHAR),
            List.of("t_box", "t_box"),
            List.of(false, false),
            List.of(false, false),
            List.of(
                List.of(10, "C"),
                List.of(2, "A"),
                List.of(100, "D"),
                List.of(1, "B")
            ),
            "t_box",
            "app",
            "mysql"
        );
        panel.setOutcome(outcome);

        JBTable table = panel.getTable();
        table.getRowSorter().setSortKeys(List.of(new RowSorter.SortKey(0, SortOrder.ASCENDING)));

        Assert.assertEquals("1", table.getValueAt(0, 0));
        Assert.assertEquals("2", table.getValueAt(1, 0));
        Assert.assertEquals("10", table.getValueAt(2, 0));
        Assert.assertEquals("100", table.getValueAt(3, 0));
    }

    @Test
    public void testDataGripCellRenderingAlignmentNullAndStriping() {
        ResultTablePanel panel = new ResultTablePanel(() -> {
        });
        List<List<String>> rows = List.of(
            Arrays.asList("ENTRY001", "12", null),
            Arrays.asList("ENTRY002", "5", "FC-LOC-01")
        );
        List<List<Object>> rawRows = List.of(
            Arrays.asList("ENTRY001", 12, null),
            Arrays.asList("ENTRY002", 5, "FC-LOC-01")
        );
        SqlExecutionOutcome outcome = SqlExecutionOutcome.resultSetRich(
            List.of("orderNo", "boxTotal", "locationNo"),
            List.of("VARCHAR", "BIGINT", "VARCHAR"),
            rows,
            false,
            8L,
            List.of(Types.VARCHAR, Types.BIGINT, Types.VARCHAR),
            List.of("ftw_box", "ftw_box", "ftw_box"),
            List.of(false, false, false),
            List.of(false, false, false),
            rawRows,
            "ftw_box",
            "test",
            "mysql",
            List.of(new TableKeyInfo("PRIMARY", true, List.of("orderNo")))
        );
        panel.setOutcome(outcome);

        JBTable table = panel.getTable();
        Assert.assertTrue(table.getShowHorizontalLines());
        Assert.assertTrue(table.getShowVerticalLines());
        Assert.assertTrue(table.getFillsViewportHeight());

        TableCellRenderer renderer = table.getCellRenderer(0, 0);

        Component strComp = renderer.getTableCellRendererComponent(table, "ENTRY001", false, false, 0, 0);
        Assert.assertTrue(strComp instanceof JLabel);
        Assert.assertEquals(SwingConstants.LEFT, ((JLabel) strComp).getHorizontalAlignment());
        Color evenBg = strComp.getBackground();

        Component numComp = renderer.getTableCellRendererComponent(table, "12", false, false, 0, 1);
        Assert.assertTrue(numComp instanceof JLabel);
        Assert.assertEquals(SwingConstants.RIGHT, ((JLabel) numComp).getHorizontalAlignment());

        Component nullComp = renderer.getTableCellRendererComponent(table, null, false, false, 0, 2);
        Assert.assertTrue(nullComp instanceof JLabel);
        JLabel nullLabel = (JLabel) nullComp;
        Assert.assertEquals(ResultTablePanel.NULL_DISPLAY_TEXT, nullLabel.getText());
        Assert.assertTrue((nullLabel.getFont().getStyle() & Font.ITALIC) != 0);

        Component oddComp = renderer.getTableCellRendererComponent(table, "ENTRY002", false, false, 1, 0);
        Color oddBg = oddComp.getBackground();
        Assert.assertNotEquals("Alternating rows should use distinct zebra stripe backgrounds", evenBg, oddBg);
    }

    @Test
    public void testAutoFitSamplesRowsBeyondFirstFifty() {
        ResultTablePanel panel = new ResultTablePanel(() -> {
        });
        List<List<String>> rows = new ArrayList<>();
        for (int i = 0; i < 80; i++) {
            String loc = i == 75 ? "FAC-DG-CENTER-WAREHOUSE-01" : "A1";
            rows.add(List.of("ORD-" + i, loc));
        }
        SqlExecutionOutcome outcome = SqlExecutionOutcome.resultSet(
            List.of("orderNo", "locationNo"),
            List.of("VARCHAR", "VARCHAR"),
            rows,
            false,
            10L
        );
        panel.setOutcome(outcome);

        int shortColWidth = panel.getTable().getColumnModel().getColumn(0).getPreferredWidth();
        int wideColWidth = panel.getTable().getColumnModel().getColumn(1).getPreferredWidth();
        Assert.assertTrue(
            "Column width should account for wide values past row 50 (short=" + shortColWidth + ", wide=" + wideColWidth + ")",
            wideColWidth > shortColWidth
        );
    }

    @Test
    public void testFormatSingleLineDisplayReplacesNewlines() {
        Assert.assertEquals("line1 ↵ line2 ↵ line3", ResultTablePanel.formatSingleLineDisplay("line1\r\nline2\nline3"));
        Assert.assertEquals("plain", ResultTablePanel.formatSingleLineDisplay("plain"));
    }

    @Test
    public void testSelectionSummaryTextReflectsSingleAndMultiCellSelections() {
        ResultTablePanel panel = new ResultTablePanel(() -> {
        });
        SqlExecutionOutcome outcome = SqlExecutionOutcome.resultSet(
            List.of("a", "b"),
            List.of("VARCHAR", "INT"),
            List.of(List.of("x", "1"), List.of("y", "2")),
            false,
            3L
        );
        panel.setOutcome(outcome);
        Assert.assertNull(panel.getSelectionSummaryText());

        panel.getTable().setRowSelectionInterval(1, 1);
        panel.getTable().setColumnSelectionInterval(0, 0);
        String single = panel.getSelectionSummaryText();
        Assert.assertNotNull(single);
        Assert.assertTrue(single.contains("2"));
        Assert.assertTrue(single.contains("1"));

        panel.selectAllCells();
        String multi = panel.getSelectionSummaryText();
        Assert.assertNotNull(multi);
        Assert.assertTrue(multi.contains("2"));
    }

    @Test
    public void testCjkCellRenderingUsesFallbackFontAbleToDisplayChinese() {
        String sample = "Adidas 2026款 运动鞋 (白色-3XL)";
        Font latinOnly = new Font("Consolas", Font.PLAIN, 13);
        Font resolved = ResultTablePanel.resolveGridFallbackFont(latinOnly);
        Assert.assertEquals(
            "Fallback font should display all CJK characters: " + resolved,
            -1,
            resolved.canDisplayUpTo(sample)
        );

        ResultTablePanel panel = new ResultTablePanel(() -> {
        });
        SqlExecutionOutcome outcome = SqlExecutionOutcome.resultSet(
            List.of("sku_name"),
            List.of("VARCHAR"),
            List.of(List.of(sample)),
            false,
            2L
        );
        panel.setOutcome(outcome);

        JBTable table = panel.getTable();
        TableCellRenderer renderer = table.getCellRenderer(0, 0);
        Component comp = renderer.getTableCellRendererComponent(table, sample, false, false, 0, 0);
        Assert.assertTrue(comp instanceof JLabel);
        JLabel label = (JLabel) comp;
        Assert.assertEquals(sample, label.getText());
        Assert.assertEquals(
            "Rendered cell font should display all CJK characters: " + label.getFont(),
            -1,
            label.getFont().canDisplayUpTo(sample)
        );
    }
}
