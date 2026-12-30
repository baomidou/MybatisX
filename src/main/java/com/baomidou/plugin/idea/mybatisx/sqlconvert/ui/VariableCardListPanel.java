package com.baomidou.plugin.idea.mybatisx.sqlconvert.ui;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.candidate.BuiltinPresetCandidateProvider;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.candidate.CandidateMergeEngine;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.candidate.VariableCandidate;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.candidate.VariableCandidate.CandidateSource;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableSpec;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableType;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.model.SqlVariableValue;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.paste.SmartPasteAligner.UnmatchedEntry;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.sample.DbRecentSampleResult;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.sample.DbRecentSampleResult.SampleTuple;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.sample.RecentSortMode;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.sample.SqlVariableColumnBindingExtractor.VariableColumnBinding;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.JBMenuItem;
import com.intellij.openapi.ui.JBPopupMenu;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.ui.JBColor;
import com.intellij.ui.SimpleListCellRenderer;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.ScrollPaneConstants;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Chip-first compact two-row card list for SQL conversion variables.
 * <p>
 * Layout:
 * <ul>
 *   <li>Optional top DB Sample Bar: sort toggle (最近更新 / 最近创建) + one-click joint record tuples.</li>
 *   <li>Optional Unmatched Paste Bar: displays misaligned pasted key-value chips so users can assign them with one click.</li>
 *   <li>Scrollable list of variable cards: Row 1 has enable checkbox, variable name, live text field, and type combo;
 *       Row 2 displays clickable candidate chips (paste -> history -> DB recent -> presets) with active state & overflow popup.</li>
 * </ul>
 */
final class VariableCardListPanel extends JPanel {

    private static final int MAX_VISIBLE_CHIPS = 6;
    private static final int MAX_VISIBLE_TUPLES = 4;
    private static final int MAX_CHIP_LABEL_LEN = 22;

    private static final Color CHIP_BG = new JBColor(new Color(0xF3F5F8), new Color(0x2F3237));
    private static final Color CHIP_HOVER_BG = new JBColor(new Color(0xE6ECF5), new Color(0x3A3E46));
    private static final Color CHIP_ACTIVE_BG = new JBColor(new Color(0xDCEBFF), new Color(0x253B59));
    private static final Color CHIP_BORDER = new JBColor(new Color(0xD3DAE3), new Color(0x4A4E57));
    private static final Color CHIP_ACTIVE_BORDER = new JBColor(new Color(0x3574F0), new Color(0x548AF7));
    private static final Color CHIP_ACTIVE_FG = new JBColor(new Color(0x1748A8), new Color(0xA6C8FF));

    private static final Color DOT_PASTE = new JBColor(new Color(0x9A4DFF), new Color(0xC084FC));
    private static final Color DOT_HISTORY = new JBColor(new Color(0x2563EB), new Color(0x60A5FA));
    private static final Color DOT_DB = new JBColor(new Color(0x16A34A), new Color(0x4ADE80));
    private static final Color DOT_PRESET = new JBColor(new Color(0x64748B), new Color(0x94A3B8));

    private static final Color SAMPLE_BAR_BG = new JBColor(new Color(0xF5F8FC), new Color(0x252930));
    private static final Color UNMATCHED_BAR_BG = new JBColor(new Color(0xFFFBEB), new Color(0x362F1D));

    private final List<SqlVariableSpec> variableSpecs;
    private final Map<String, SqlVariableValue> variableValues;
    private final Map<String, VariableColumnBinding> columnBindings;
    private final Consumer<Boolean> onVariablesChanged;
    private final BiConsumer<RecentSortMode, Boolean> onSortOrRefreshRequested;
    private final Consumer<String> onFeedback;

    // Candidate sources per variable
    private final Map<String, List<String>> historyByVar = new LinkedHashMap<>();
    private final Map<String, List<String>> pasteByVar = new LinkedHashMap<>();
    private final Map<String, List<String>> dbRecentByVar = new LinkedHashMap<>();
    private final List<UnmatchedEntry> unmatchedEntries = new ArrayList<>();
    private @Nullable DbRecentSampleResult latestSampleResult;
    private RecentSortMode currentSortMode = RecentSortMode.UPDATE_TIME;
    private boolean dbSamplingAvailable;
    private boolean dbSamplingLoading;

    // Top bars
    private final JPanel topBarsPanel;
    private final JPanel dbSamplePanel;
    private final JBLabel dbSampleStatusLabel;
    private final ChipToggleButton sortUpdateBtn;
    private final ChipToggleButton sortCreateBtn;
    private final JButton refreshSampleBtn;
    private final JPanel tupleChipsRow;
    private final JPanel unmatchedPastePanel;
    private final JPanel unmatchedChipsRow;

    // Variable cards
    private final Map<String, VariableCard> cardsByName = new LinkedHashMap<>();
    private final List<VariableCard> orderedCards = new ArrayList<>();
    private @Nullable String lastFocusedVarName;

    VariableCardListPanel(@NotNull List<SqlVariableSpec> variableSpecs,
                          @NotNull Map<String, SqlVariableValue> variableValues,
                          @NotNull Map<String, VariableColumnBinding> columnBindings,
                          @NotNull Consumer<Boolean> onVariablesChanged,
                          @NotNull BiConsumer<RecentSortMode, Boolean> onSortOrRefreshRequested,
                          @NotNull Consumer<String> onFeedback) {
        super(new BorderLayout(0, 0));
        this.variableSpecs = variableSpecs;
        this.variableValues = variableValues;
        this.columnBindings = columnBindings;
        this.onVariablesChanged = onVariablesChanged;
        this.onSortOrRefreshRequested = onSortOrRefreshRequested;
        this.onFeedback = onFeedback;

        setBorder(JBUI.Borders.customLine(JBColor.border()));

        // Top bars container (DB Sample Bar + Unmatched Paste Bar)
        this.topBarsPanel = new JPanel();
        this.topBarsPanel.setLayout(new BoxLayout(this.topBarsPanel, BoxLayout.Y_AXIS));
        this.topBarsPanel.setOpaque(false);

        // 1. DB Sample Bar
        this.dbSamplePanel = new JPanel(new BorderLayout(0, JBUI.scale(4)));
        this.dbSamplePanel.setBackground(SAMPLE_BAR_BG);
        this.dbSamplePanel.setBorder(JBUI.Borders.compound(
            JBUI.Borders.customLineBottom(JBColor.border()),
            JBUI.Borders.empty(5, 8)
        ));

        JPanel sampleHeader = new JPanel(new BorderLayout(JBUI.scale(6), 0));
        sampleHeader.setOpaque(false);

        this.dbSampleStatusLabel = new JBLabel(MybatisXBundle.message("sqlConvert.sample.title"), AllIcons.Nodes.DataTables, SwingConstants.LEFT);
        this.dbSampleStatusLabel.setFont(JBUI.Fonts.smallFont());
        this.dbSampleStatusLabel.setForeground(UIUtil.getContextHelpForeground());
        sampleHeader.add(this.dbSampleStatusLabel, BorderLayout.CENTER);

        JPanel sampleControls = new JPanel(new FlowLayout(FlowLayout.RIGHT, JBUI.scale(4), 0));
        sampleControls.setOpaque(false);

        this.sortUpdateBtn = new ChipToggleButton(MybatisXBundle.message("sqlConvert.sample.sort.updateTime"), true);
        this.sortUpdateBtn.addActionListener(e -> switchSortMode(RecentSortMode.UPDATE_TIME));

        this.sortCreateBtn = new ChipToggleButton(MybatisXBundle.message("sqlConvert.sample.sort.createTime"), false);
        this.sortCreateBtn.addActionListener(e -> switchSortMode(RecentSortMode.CREATE_TIME));

        this.refreshSampleBtn = new JButton(AllIcons.Actions.Refresh);
        this.refreshSampleBtn.setToolTipText(MybatisXBundle.message("sqlConvert.sample.refreshTooltip"));
        this.refreshSampleBtn.setBorderPainted(false);
        this.refreshSampleBtn.setContentAreaFilled(false);
        this.refreshSampleBtn.setPreferredSize(JBUI.size(20, 20));
        this.refreshSampleBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        this.refreshSampleBtn.addActionListener(e -> onSortOrRefreshRequested.accept(currentSortMode, true));

        sampleControls.add(this.sortUpdateBtn);
        sampleControls.add(this.sortCreateBtn);
        sampleControls.add(this.refreshSampleBtn);
        sampleHeader.add(sampleControls, BorderLayout.EAST);
        this.dbSamplePanel.add(sampleHeader, BorderLayout.NORTH);

        this.tupleChipsRow = new JPanel(new WrapLayout(FlowLayout.LEFT, JBUI.scale(4), JBUI.scale(3)));
        this.tupleChipsRow.setOpaque(false);
        this.tupleChipsRow.setVisible(false);
        this.dbSamplePanel.add(this.tupleChipsRow, BorderLayout.CENTER);
        this.dbSamplePanel.setVisible(false);
        this.topBarsPanel.add(this.dbSamplePanel);

        // 2. Unmatched Paste Bar
        this.unmatchedPastePanel = new JPanel(new BorderLayout(0, JBUI.scale(4)));
        this.unmatchedPastePanel.setBackground(UNMATCHED_BAR_BG);
        this.unmatchedPastePanel.setBorder(JBUI.Borders.compound(
            JBUI.Borders.customLineBottom(JBColor.border()),
            JBUI.Borders.empty(5, 8)
        ));

        JPanel unmatchedHeader = new JPanel(new BorderLayout(JBUI.scale(6), 0));
        unmatchedHeader.setOpaque(false);
        JBLabel unmatchedLabel = new JBLabel(
            MybatisXBundle.message("sqlConvert.smartPaste.unmatchedHeader"),
            AllIcons.General.BalloonInformation,
            SwingConstants.LEFT
        );
        unmatchedLabel.setFont(JBUI.Fonts.smallFont());
        unmatchedHeader.add(unmatchedLabel, BorderLayout.CENTER);

        JButton dismissUnmatchedBtn = new JButton(AllIcons.Actions.Close);
        dismissUnmatchedBtn.setToolTipText(MybatisXBundle.message("sqlConvert.button.close"));
        dismissUnmatchedBtn.setBorderPainted(false);
        dismissUnmatchedBtn.setContentAreaFilled(false);
        dismissUnmatchedBtn.setPreferredSize(JBUI.size(18, 18));
        dismissUnmatchedBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        dismissUnmatchedBtn.addActionListener(e -> clearUnmatchedEntries());
        unmatchedHeader.add(dismissUnmatchedBtn, BorderLayout.EAST);
        this.unmatchedPastePanel.add(unmatchedHeader, BorderLayout.NORTH);

        this.unmatchedChipsRow = new JPanel(new WrapLayout(FlowLayout.LEFT, JBUI.scale(4), JBUI.scale(3)));
        this.unmatchedChipsRow.setOpaque(false);
        this.unmatchedPastePanel.add(this.unmatchedChipsRow, BorderLayout.CENTER);
        this.unmatchedPastePanel.setVisible(false);
        this.topBarsPanel.add(this.unmatchedPastePanel);

        add(this.topBarsPanel, BorderLayout.NORTH);

        // 3. Scrollable Variable Cards Container
        ScrollableCardsContainer cardsContainer = new ScrollableCardsContainer();
        cardsContainer.setLayout(new BoxLayout(cardsContainer, BoxLayout.Y_AXIS));
        cardsContainer.setBackground(UIUtil.getTableBackground());

        if (variableSpecs.isEmpty()) {
            JPanel emptyPanel = new JPanel(new BorderLayout());
            emptyPanel.setOpaque(false);
            emptyPanel.setBorder(JBUI.Borders.empty(24, 12));
            JBLabel emptyLabel = new JBLabel(MybatisXBundle.message("sqlConvert.variables.empty"), SwingConstants.CENTER);
            emptyLabel.setForeground(UIUtil.getContextHelpForeground());
            emptyPanel.add(emptyLabel, BorderLayout.CENTER);
            cardsContainer.add(emptyPanel);
        } else {
            int uniformNameWidth = computeUniformNameWidth(variableSpecs);
            for (int i = 0; i < variableSpecs.size(); i++) {
                SqlVariableSpec spec = variableSpecs.get(i);
                VariableCard card = new VariableCard(spec, uniformNameWidth, i % 2 == 1);
                cardsByName.put(spec.getName(), card);
                orderedCards.add(card);
                cardsContainer.add(card);
            }
            cardsContainer.add(Box.createVerticalGlue());
        }

        JBScrollPane scrollPane = new JBScrollPane(
            cardsContainer,
            ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
            ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER
        );
        scrollPane.setBorder(JBUI.Borders.empty());
        scrollPane.getVerticalScrollBar().setUnitIncrement(JBUI.scale(16));
        add(scrollPane, BorderLayout.CENTER);
    }

    private static int computeUniformNameWidth(@NotNull List<SqlVariableSpec> specs) {
        int maxChars = 8;
        for (SqlVariableSpec spec : specs) {
            int len = spec.getName().length() + (spec.isRequired() ? 2 : 0) + (spec.isRawPlaceholder() ? 4 : 0);
            if (len > maxChars) {
                maxChars = len;
            }
        }
        int estimated = JBUI.scale(Math.min(145, Math.max(88, maxChars * 7 + 16)));
        return estimated;
    }

    public @Nullable JComponent getPreferredFocusComponent() {
        if (!orderedCards.isEmpty()) {
            return orderedCards.get(0).valueField;
        }
        return this;
    }

    public @NotNull RecentSortMode getCurrentSortMode() {
        return currentSortMode;
    }

    public void setHistoryByVariable(@NotNull Map<String, List<String>> historyMap) {
        this.historyByVar.clear();
        this.historyByVar.putAll(historyMap);
        for (VariableCard card : orderedCards) {
            card.rebuildChips();
        }
    }

    public void setPasteCandidates(@NotNull Map<String, List<String>> pasteCandidates,
                                   @NotNull List<UnmatchedEntry> unmatched) {
        this.pasteByVar.clear();
        this.pasteByVar.putAll(pasteCandidates);
        this.unmatchedEntries.clear();
        this.unmatchedEntries.addAll(unmatched);
        rebuildUnmatchedBar();
        for (VariableCard card : orderedCards) {
            card.rebuildChips();
        }
    }

    public void clearUnmatchedEntries() {
        this.unmatchedEntries.clear();
        rebuildUnmatchedBar();
    }

    public void setDbSamplingAvailable(boolean available) {
        this.dbSamplingAvailable = available;
        this.dbSamplePanel.setVisible(available);
        if (!available) {
            this.dbRecentByVar.clear();
            this.latestSampleResult = null;
            this.tupleChipsRow.removeAll();
            this.tupleChipsRow.setVisible(false);
            for (VariableCard card : orderedCards) {
                card.rebuildChips();
            }
        }
        revalidate();
        repaint();
    }

    public void setDbSamplingLoading(boolean loading) {
        this.dbSamplingLoading = loading;
        if (!dbSamplingAvailable) {
            return;
        }
        this.refreshSampleBtn.setEnabled(!loading);
        if (loading) {
            this.dbSampleStatusLabel.setIcon(AllIcons.Process.Step_1);
            this.dbSampleStatusLabel.setText(MybatisXBundle.message("sqlConvert.sample.loading"));
        }
    }

    public void applyDbSampleResult(@Nullable DbRecentSampleResult result) {
        this.dbSamplingLoading = false;
        this.refreshSampleBtn.setEnabled(true);
        this.latestSampleResult = result;
        this.dbRecentByVar.clear();

        if (!dbSamplingAvailable) {
            return;
        }

        if (result != null && result.hasAnyData()) {
            this.dbRecentByVar.putAll(result.valuesByVariable());
            this.dbSampleStatusLabel.setIcon(AllIcons.Nodes.DataTables);
            if (result.sortColumnUsed() != null && !result.sortColumnUsed().isBlank()) {
                this.dbSampleStatusLabel.setText(MybatisXBundle.message("sqlConvert.sample.loadedWithSort", result.sortColumnUsed()));
            } else {
                this.dbSampleStatusLabel.setText(MybatisXBundle.message("sqlConvert.sample.loaded"));
            }
            rebuildTupleChips(result.tuples());
        } else {
            this.dbSampleStatusLabel.setIcon(AllIcons.Nodes.DataTables);
            this.dbSampleStatusLabel.setText(MybatisXBundle.message("sqlConvert.sample.empty"));
            this.tupleChipsRow.removeAll();
            this.tupleChipsRow.setVisible(false);
        }

        for (VariableCard card : orderedCards) {
            card.rebuildChips();
        }
        revalidate();
        repaint();
    }

    public void refreshFromModel() {
        for (VariableCard card : orderedCards) {
            card.syncFromModel();
        }
        revalidate();
        repaint();
    }

    private void switchSortMode(@NotNull RecentSortMode mode) {
        if (this.currentSortMode == mode && !dbSamplingLoading) {
            onSortOrRefreshRequested.accept(mode, true);
            return;
        }
        this.currentSortMode = mode;
        this.sortUpdateBtn.setSelectedState(mode == RecentSortMode.UPDATE_TIME);
        this.sortCreateBtn.setSelectedState(mode == RecentSortMode.CREATE_TIME);
        onSortOrRefreshRequested.accept(mode, false);
    }

    private void rebuildTupleChips(@NotNull List<SampleTuple> tuples) {
        tupleChipsRow.removeAll();
        if (tuples.isEmpty()) {
            tupleChipsRow.setVisible(false);
            return;
        }
        JBLabel prefix = new JBLabel(MybatisXBundle.message("sqlConvert.sample.tuplePrefix"));
        prefix.setFont(JBUI.Fonts.smallFont());
        prefix.setForeground(UIUtil.getContextHelpForeground());
        tupleChipsRow.add(prefix);

        int limit = Math.min(MAX_VISIBLE_TUPLES, tuples.size());
        for (int i = 0; i < limit; i++) {
            SampleTuple tuple = tuples.get(i);
            boolean active = isTupleActive(tuple);
            CandidateChipButton chip = new CandidateChipButton(
                abbreviate(tuple.summaryLabel(), 28),
                DOT_DB,
                active,
                false
            );
            chip.setToolTipText(buildTupleTooltip(tuple));
            chip.addActionListener(e -> applySampleTuple(tuple));
            tupleChipsRow.add(chip);
        }
        if (tuples.size() > limit) {
            int moreCount = tuples.size() - limit;
            CandidateChipButton moreBtn = new CandidateChipButton("+" + moreCount, null, false, false);
            moreBtn.setToolTipText(MybatisXBundle.message("sqlConvert.sample.moreTuplesTooltip"));
            moreBtn.addActionListener(e -> showMoreTuplesPopup(moreBtn, tuples));
            tupleChipsRow.add(moreBtn);
        }
        tupleChipsRow.setVisible(true);
    }

    private boolean isTupleActive(@NotNull SampleTuple tuple) {
        if (tuple.valuesByVariable().isEmpty()) {
            return false;
        }
        for (Map.Entry<String, String> entry : tuple.valuesByVariable().entrySet()) {
            SqlVariableValue val = variableValues.get(entry.getKey());
            if (val == null || !val.isEnabled() || !entry.getValue().equals(val.getRawText().trim())) {
                return false;
            }
        }
        return true;
    }

    private void applySampleTuple(@NotNull SampleTuple tuple) {
        for (Map.Entry<String, String> entry : tuple.valuesByVariable().entrySet()) {
            SqlVariableValue val = variableValues.get(entry.getKey());
            if (val != null) {
                val.setEnabled(true);
                val.setRawText(entry.getValue());
            }
        }
        refreshFromModel();
        if (latestSampleResult != null) {
            rebuildTupleChips(latestSampleResult.tuples());
        }
        onVariablesChanged.accept(true);
        onFeedback.accept(MybatisXBundle.message("sqlConvert.sample.tupleApplied", tuple.valuesByVariable().size()));
    }

    private void showMoreTuplesPopup(@NotNull Component anchor, @NotNull List<SampleTuple> tuples) {
        JBPopupFactory.getInstance()
            .createPopupChooserBuilder(tuples)
            .setTitle(MybatisXBundle.message("sqlConvert.sample.chooseTupleTitle"))
            .setRenderer(SimpleListCellRenderer.create("", SampleTuple::summaryLabel))
            .setItemChosenCallback(this::applySampleTuple)
            .createPopup()
            .showUnderneathOf(anchor);
    }

    private @NotNull String buildTupleTooltip(@NotNull SampleTuple tuple) {
        StringBuilder sb = new StringBuilder("<html><b>")
            .append(escapeHtml(MybatisXBundle.message("sqlConvert.sample.tupleTooltipTitle")))
            .append("</b>");
        if (tuple.timestampDisplay() != null) {
            sb.append(" (").append(escapeHtml(tuple.timestampDisplay())).append(')');
        }
        for (Map.Entry<String, String> e : tuple.valuesByVariable().entrySet()) {
            sb.append("<br/>").append(escapeHtml(e.getKey())).append(" = <b>").append(escapeHtml(e.getValue())).append("</b>");
        }
        sb.append("</html>");
        return sb.toString();
    }

    private void rebuildUnmatchedBar() {
        unmatchedChipsRow.removeAll();
        if (unmatchedEntries.isEmpty()) {
            unmatchedPastePanel.setVisible(false);
            revalidate();
            repaint();
            return;
        }
        for (UnmatchedEntry entry : unmatchedEntries) {
            String label = abbreviate(entry.sourceKey() + ": " + entry.value(), 28);
            CandidateChipButton chip = new CandidateChipButton(label, DOT_PASTE, false, false);
            chip.setToolTipText("<html><b>" + escapeHtml(entry.sourceKey()) + "</b> = "
                + escapeHtml(entry.value()) + "<br/>"
                + escapeHtml(MybatisXBundle.message("sqlConvert.smartPaste.unmatchedChipHint")) + "</html>");
            chip.addActionListener(e -> showAssignUnmatchedMenu(chip, entry));
            unmatchedChipsRow.add(chip);
        }
        unmatchedPastePanel.setVisible(true);
        revalidate();
        repaint();
    }

    private void showAssignUnmatchedMenu(@NotNull Component anchor, @NotNull UnmatchedEntry entry) {
        JBPopupMenu menu = new JBPopupMenu();
        if (lastFocusedVarName != null && cardsByName.containsKey(lastFocusedVarName)) {
            JBMenuItem focusedItem = new JBMenuItem(
                MybatisXBundle.message("sqlConvert.smartPaste.assignToFocused", lastFocusedVarName)
            );
            focusedItem.setFont(JBFont.label().asBold());
            String target = lastFocusedVarName;
            focusedItem.addActionListener(e -> assignUnmatchedToVariable(entry, target));
            menu.add(focusedItem);
            menu.addSeparator();
        }
        for (SqlVariableSpec spec : variableSpecs) {
            VariableColumnBinding binding = columnBindings.get(spec.getName());
            String text = binding != null
                ? spec.getName() + "  (" + binding.columnName() + ")"
                : spec.getName();
            JBMenuItem item = new JBMenuItem(text);
            item.addActionListener(e -> assignUnmatchedToVariable(entry, spec.getName()));
            menu.add(item);
        }
        menu.show(anchor, 0, anchor.getHeight());
    }

    private void assignUnmatchedToVariable(@NotNull UnmatchedEntry entry, @NotNull String varName) {
        VariableCard card = cardsByName.get(varName);
        if (card == null) {
            return;
        }
        card.applyCandidateValue(entry.value());
        pasteByVar.computeIfAbsent(varName, k -> new ArrayList<>());
        List<String> list = new ArrayList<>(pasteByVar.get(varName));
        if (!list.contains(entry.value())) {
            list.add(0, entry.value());
            pasteByVar.put(varName, list);
        }
        card.rebuildChips();
        unmatchedEntries.remove(entry);
        rebuildUnmatchedBar();
        onFeedback.accept(MybatisXBundle.message("sqlConvert.smartPaste.assigned", entry.sourceKey(), varName));
    }

    private static @NotNull String abbreviate(@NotNull String text, int maxLen) {
        if (text.length() <= maxLen) {
            return text;
        }
        return text.substring(0, Math.max(1, maxLen - 1)) + "…";
    }

    private static @NotNull String escapeHtml(@NotNull String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static @NotNull Color dotColorFor(@NotNull CandidateSource source) {
        return switch (source) {
            case PASTE -> DOT_PASTE;
            case HISTORY -> DOT_HISTORY;
            case DB_RECENT -> DOT_DB;
            case PRESET -> DOT_PRESET;
        };
    }

    private static @NotNull String sourceLabelFor(@NotNull CandidateSource source) {
        return switch (source) {
            case PASTE -> MybatisXBundle.message("sqlConvert.candidate.source.paste");
            case HISTORY -> MybatisXBundle.message("sqlConvert.candidate.source.history");
            case DB_RECENT -> MybatisXBundle.message("sqlConvert.candidate.source.dbRecent");
            case PRESET -> MybatisXBundle.message("sqlConvert.candidate.source.preset");
        };
    }

    // -------------------------------------------------------------------------
    // Individual Variable Card (Row 1: control + input, Row 2: clickable chips)
    // -------------------------------------------------------------------------

    private final class VariableCard extends JPanel {
        private final SqlVariableSpec spec;
        private final JBCheckBox enabledCheckBox;
        private final JBLabel nameLabel;
        private final JBTextField valueField;
        private final ComboBox<SqlVariableType> typeCombo;
        private final JPanel chipsRow;
        private boolean syncing;

        VariableCard(@NotNull SqlVariableSpec spec, int uniformNameWidth, boolean alternateBg) {
            super(new BorderLayout(0, JBUI.scale(4)));
            this.spec = spec;
            setBackground(alternateBg
                ? UIUtil.getDecoratedRowColor()
                : UIUtil.getTableBackground());
            setBorder(JBUI.Borders.compound(
                JBUI.Borders.customLineBottom(JBColor.border()),
                JBUI.Borders.empty(6, 8, 6, 8)
            ));

            // Row 1: [Checkbox] [VarName] [TextField] [TypeCombo]
            JPanel topRow = new JPanel(new BorderLayout(JBUI.scale(6), 0));
            topRow.setOpaque(false);

            JPanel leftGroup = new JPanel();
            leftGroup.setLayout(new BoxLayout(leftGroup, BoxLayout.X_AXIS));
            leftGroup.setOpaque(false);

            this.enabledCheckBox = new JBCheckBox();
            this.enabledCheckBox.setOpaque(false);
            this.enabledCheckBox.setBorder(JBUI.Borders.emptyRight(4));
            this.enabledCheckBox.addActionListener(e -> {
                if (syncing) {
                    return;
                }
                SqlVariableValue val = getOrCreateValue();
                val.setEnabled(enabledCheckBox.isSelected());
                updateVisualStates();
                rebuildChips();
                if (latestSampleResult != null) {
                    rebuildTupleChips(latestSampleResult.tuples());
                }
                onVariablesChanged.accept(true);
            });
            leftGroup.add(this.enabledCheckBox);

            this.nameLabel = new JBLabel();
            Dimension nameSize = new Dimension(uniformNameWidth, JBUI.scale(24));
            this.nameLabel.setPreferredSize(nameSize);
            this.nameLabel.setMinimumSize(new Dimension(JBUI.scale(72), JBUI.scale(24)));
            this.nameLabel.setToolTipText(buildVariableTooltip(spec));
            leftGroup.add(this.nameLabel);
            topRow.add(leftGroup, BorderLayout.WEST);

            this.valueField = new JBTextField();
            this.valueField.getEmptyText().setText("(null)");
            this.valueField.setPreferredSize(new Dimension(JBUI.scale(140), JBUI.scale(26)));
            this.valueField.addFocusListener(new FocusAdapter() {
                @Override
                public void focusGained(FocusEvent e) {
                    lastFocusedVarName = spec.getName();
                }
            });
            this.valueField.getDocument().addDocumentListener(new DocumentListener() {
                @Override
                public void insertUpdate(DocumentEvent e) {
                    onTextEdited();
                }

                @Override
                public void removeUpdate(DocumentEvent e) {
                    onTextEdited();
                }

                @Override
                public void changedUpdate(DocumentEvent e) {
                    onTextEdited();
                }
            });
            topRow.add(this.valueField, BorderLayout.CENTER);

            this.typeCombo = new ComboBox<>(SqlVariableType.values());
            this.typeCombo.setFont(JBUI.Fonts.smallFont());
            this.typeCombo.setPreferredSize(new Dimension(JBUI.scale(84), JBUI.scale(26)));
            this.typeCombo.setMinimumAndPreferredWidth(JBUI.scale(84));
            this.typeCombo.setRenderer(SimpleListCellRenderer.create("", t ->
                t == null ? "" : MybatisXBundle.message(t.getBundleKey())
            ));
            this.typeCombo.addActionListener(e -> {
                if (syncing) {
                    return;
                }
                SqlVariableType chosen = (SqlVariableType) typeCombo.getSelectedItem();
                if (chosen != null) {
                    SqlVariableValue val = getOrCreateValue();
                    val.setType(chosen);
                    rebuildChips();
                    onVariablesChanged.accept(true);
                }
            });
            topRow.add(this.typeCombo, BorderLayout.EAST);
            add(topRow, BorderLayout.NORTH);

            // Row 2: Clickable Chips Row (indented neatly under the variable name/input)
            this.chipsRow = new JPanel(new WrapLayout(FlowLayout.LEFT, JBUI.scale(4), JBUI.scale(3)));
            this.chipsRow.setOpaque(false);
            this.chipsRow.setBorder(JBUI.Borders.emptyLeft(22));
            add(this.chipsRow, BorderLayout.CENTER);

            syncFromModel();
        }

        private @NotNull SqlVariableValue getOrCreateValue() {
            return variableValues.computeIfAbsent(
                spec.getName(), k -> new SqlVariableValue(true, spec.getType(), "")
            );
        }

        private void onTextEdited() {
            if (syncing) {
                return;
            }
            SqlVariableValue val = getOrCreateValue();
            String text = valueField.getText();
            val.setRawText(text);
            if (!val.isEnabled() && !text.isEmpty()) {
                val.setEnabled(true);
                syncing = true;
                try {
                    enabledCheckBox.setSelected(true);
                } finally {
                    syncing = false;
                }
                updateVisualStates();
            }
            rebuildChips();
            if (latestSampleResult != null) {
                rebuildTupleChips(latestSampleResult.tuples());
            }
            onVariablesChanged.accept(false);
        }

        void syncFromModel() {
            SqlVariableValue val = getOrCreateValue();
            syncing = true;
            try {
                enabledCheckBox.setSelected(val.isEnabled());
                if (!val.getRawText().equals(valueField.getText())) {
                    valueField.setText(val.getRawText());
                }
                typeCombo.setSelectedItem(val.getType());
            } finally {
                syncing = false;
            }
            updateVisualStates();
            rebuildChips();
        }

        private void updateVisualStates() {
            SqlVariableValue val = getOrCreateValue();
            boolean enabled = val.isEnabled();
            StringBuilder display = new StringBuilder(spec.getName());
            if (spec.isRawPlaceholder()) {
                display.append(" ${}");
            }
            if (spec.isRequired()) {
                display.append(" *");
            }
            nameLabel.setText(display.toString());
            nameLabel.setFont(enabled ? JBFont.label().asBold() : JBFont.label());
            nameLabel.setForeground(enabled ? UIUtil.getLabelForeground() : UIUtil.getContextHelpForeground());
            valueField.setForeground(enabled ? UIUtil.getTextFieldForeground() : UIUtil.getContextHelpForeground());
        }

        void rebuildChips() {
            SqlVariableValue val = getOrCreateValue();
            SqlVariableType effectiveType = val.getType();
            List<VariableCandidate> presets = BuiltinPresetCandidateProvider.provide(spec, effectiveType);
            List<VariableCandidate> merged = CandidateMergeEngine.merge(
                pasteByVar.get(spec.getName()),
                historyByVar.get(spec.getName()),
                dbRecentByVar.get(spec.getName()),
                presets,
                CandidateMergeEngine.DEFAULT_MAX_CANDIDATES
            );

            chipsRow.removeAll();
            if (merged.isEmpty()) {
                chipsRow.setVisible(false);
                revalidate();
                repaint();
                return;
            }

            boolean isCollection = effectiveType == SqlVariableType.COLLECTION;
            String currentRaw = val.getRawText().trim();
            boolean enabled = val.isEnabled();

            int visibleLimit = Math.min(MAX_VISIBLE_CHIPS, merged.size());
            for (int i = 0; i < visibleLimit; i++) {
                VariableCandidate candidate = merged.get(i);
                boolean active = enabled && (isCollection
                    ? CandidateMergeEngine.containsCollectionItem(currentRaw, candidate.value())
                    : candidate.value().equals(currentRaw));
                CandidateChipButton chip = new CandidateChipButton(
                    abbreviate(candidate.displayLabel(), MAX_CHIP_LABEL_LEN),
                    dotColorFor(candidate.source()),
                    active,
                    isCollection && active
                );
                chip.setToolTipText(buildCandidateTooltip(candidate, isCollection));
                chip.addActionListener(e -> applyCandidateValue(candidate.value()));
                chipsRow.add(chip);
            }

            if (merged.size() > visibleLimit) {
                int remaining = merged.size() - visibleLimit;
                CandidateChipButton moreBtn = new CandidateChipButton("+" + remaining, null, false, false);
                moreBtn.setToolTipText(MybatisXBundle.message("sqlConvert.candidate.moreTooltip", merged.size()));
                moreBtn.addActionListener(e -> showMoreCandidatesPopup(moreBtn, merged));
                chipsRow.add(moreBtn);
            }

            chipsRow.setVisible(true);
            revalidate();
            repaint();
        }

        void applyCandidateValue(@NotNull String candidateValue) {
            SqlVariableValue val = getOrCreateValue();
            if (val.getType() == SqlVariableType.COLLECTION) {
                String currentBase = val.isEnabled() ? val.getRawText() : "";
                String next = CandidateMergeEngine.toggleCollectionItem(
                    currentBase, candidateValue, spec.getCollectionElementType()
                );
                val.setRawText(next);
                val.setEnabled(!next.isBlank());
            } else {
                val.setEnabled(true);
                val.setRawText(candidateValue);
            }
            syncFromModel();
            if (latestSampleResult != null) {
                rebuildTupleChips(latestSampleResult.tuples());
            }
            onVariablesChanged.accept(true);
        }

        private void showMoreCandidatesPopup(@NotNull Component anchor, @NotNull List<VariableCandidate> allCandidates) {
            JBPopupFactory.getInstance()
                .createPopupChooserBuilder(allCandidates)
                .setTitle(MybatisXBundle.message("sqlConvert.candidate.chooseTitle", spec.getName()))
                .setRenderer(SimpleListCellRenderer.create("", c -> {
                    String tag = sourceLabelFor(c.source());
                    String text = c.displayLabel().equals(c.value())
                        ? c.value()
                        : c.displayLabel() + " (" + c.value() + ")";
                    return text + "  [" + tag + "]";
                }))
                .setItemChosenCallback(chosen -> applyCandidateValue(chosen.value()))
                .createPopup()
                .showUnderneathOf(anchor);
        }

        private @NotNull String buildCandidateTooltip(@NotNull VariableCandidate c, boolean isCollection) {
            StringBuilder sb = new StringBuilder("<html><b>").append(escapeHtml(c.value())).append("</b>");
            if (c.tooltip() != null && !c.tooltip().equals(c.value())) {
                sb.append(" (").append(escapeHtml(c.tooltip())).append(')');
            }
            sb.append("<br/>").append(escapeHtml(sourceLabelFor(c.source())));
            if (c.source() == CandidateSource.DB_RECENT) {
                VariableColumnBinding binding = columnBindings.get(spec.getName());
                if (binding != null) {
                    sb.append(" · ").append(escapeHtml(binding.displayQualifiedColumn()));
                }
            }
            if (isCollection) {
                sb.append("<br/>").append(escapeHtml(MybatisXBundle.message("sqlConvert.candidate.collectionHint")));
            }
            sb.append("</html>");
            return sb.toString();
        }

        private @NotNull String buildVariableTooltip(@NotNull SqlVariableSpec spec) {
            List<String> lines = new ArrayList<>();
            lines.add("<b>" + escapeHtml(spec.getName()) + "</b>" + (spec.isRequired()
                ? " (" + escapeHtml(MybatisXBundle.message("sqlConvert.tooltip.required")) + ")"
                : " (" + escapeHtml(MybatisXBundle.message("sqlConvert.tooltip.optional")) + ")"));
            VariableColumnBinding binding = columnBindings.get(spec.getName());
            if (binding != null) {
                lines.add("SQL: <code>" + escapeHtml(binding.tableName() + "." + binding.columnName()) + "</code>");
            }
            if (spec.isRawPlaceholder()) {
                lines.add(escapeHtml(MybatisXBundle.message("sqlConvert.tooltip.rawPlaceholder")));
            }
            if (spec.getJdbcTypeHint() != null) {
                lines.add("jdbcType: " + escapeHtml(spec.getJdbcTypeHint()));
            }
            if (spec.getJavaTypeHint() != null) {
                lines.add("Java: " + escapeHtml(spec.getJavaTypeHint()));
            }
            if (!spec.getCollectionItemFields().isEmpty()) {
                lines.add("Item fields: " + escapeHtml(String.join(", ", spec.getCollectionItemFields().keySet())));
            }
            return "<html>" + String.join("<br/>", lines) + "</html>";
        }
    }

    // -------------------------------------------------------------------------
    // Lightweight Custom-Painted Pill Chip & Sort Toggle Controls
    // -------------------------------------------------------------------------

    private static final class CandidateChipButton extends JButton {
        private final @Nullable Color dotColor;
        private final boolean active;
        private final boolean checkedMark;
        private boolean hovered;

        CandidateChipButton(@NotNull String label,
                            @Nullable Color dotColor,
                            boolean active,
                            boolean checkedMark) {
            super(checkedMark ? "✓ " + label : label);
            this.dotColor = dotColor;
            this.active = active;
            this.checkedMark = checkedMark;
            setFont(active ? JBUI.Fonts.smallFont().asBold() : JBUI.Fonts.smallFont());
            setForeground(active ? CHIP_ACTIVE_FG : UIUtil.getLabelForeground());
            setOpaque(false);
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            int leftPad = dotColor != null && !checkedMark ? JBUI.scale(15) : JBUI.scale(8);
            setMargin(new Insets(JBUI.scale(2), leftPad, JBUI.scale(2), JBUI.scale(8)));
            setBorder(JBUI.Borders.empty(2, leftPad, 2, 8));
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent e) {
                    hovered = true;
                    repaint();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    hovered = false;
                    repaint();
                }
            });
        }

        @Override
        public Dimension getPreferredSize() {
            FontMetrics fm = getFontMetrics(getFont());
            int textW = fm.stringWidth(getText());
            int leftPad = dotColor != null && !checkedMark ? JBUI.scale(16) : JBUI.scale(8);
            int rightPad = JBUI.scale(8);
            int w = textW + leftPad + rightPad;
            int h = Math.max(JBUI.scale(21), fm.getHeight() + JBUI.scale(6));
            return new Dimension(w, h);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                int w = getWidth();
                int h = getHeight();
                int arc = Math.min(h, JBUI.scale(10));

                Color bg = active ? CHIP_ACTIVE_BG : (hovered ? CHIP_HOVER_BG : CHIP_BG);
                Color border = active ? CHIP_ACTIVE_BORDER : CHIP_BORDER;

                g2.setColor(bg);
                g2.fillRoundRect(0, 0, w - 1, h - 1, arc, arc);
                g2.setColor(border);
                g2.drawRoundRect(0, 0, w - 1, h - 1, arc, arc);

                if (dotColor != null && !checkedMark) {
                    int dotSize = JBUI.scale(5);
                    int dotX = JBUI.scale(6);
                    int dotY = (h - dotSize) / 2;
                    g2.setColor(dotColor);
                    g2.fillOval(dotX, dotY, dotSize, dotSize);
                }

                FontMetrics fm = g2.getFontMetrics(getFont());
                g2.setFont(getFont());
                g2.setColor(getForeground());
                int textX = dotColor != null && !checkedMark ? JBUI.scale(15) : JBUI.scale(8);
                int textY = (h - fm.getHeight()) / 2 + fm.getAscent();
                g2.drawString(getText(), textX, textY);
            } finally {
                g2.dispose();
            }
        }
    }

    private static final class ChipToggleButton extends JButton {
        private boolean selectedState;
        private boolean hovered;

        ChipToggleButton(@NotNull String text, boolean selected) {
            super(text);
            this.selectedState = selected;
            setFont(JBUI.Fonts.smallFont());
            setOpaque(false);
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setBorder(JBUI.Borders.empty(2, 7, 2, 7));
            updateFontColor();
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent e) {
                    hovered = true;
                    repaint();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    hovered = false;
                    repaint();
                }
            });
        }

        void setSelectedState(boolean selected) {
            this.selectedState = selected;
            updateFontColor();
            repaint();
        }

        private void updateFontColor() {
            setFont(selectedState ? JBUI.Fonts.smallFont().asBold() : JBUI.Fonts.smallFont());
            setForeground(selectedState ? CHIP_ACTIVE_FG : UIUtil.getContextHelpForeground());
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                int w = getWidth();
                int h = getHeight();
                int arc = Math.min(h, JBUI.scale(8));
                if (selectedState || hovered) {
                    g2.setColor(selectedState ? CHIP_ACTIVE_BG : CHIP_HOVER_BG);
                    g2.fillRoundRect(0, 0, w - 1, h - 1, arc, arc);
                    g2.setColor(selectedState ? CHIP_ACTIVE_BORDER : CHIP_BORDER);
                    g2.drawRoundRect(0, 0, w - 1, h - 1, arc, arc);
                }
                FontMetrics fm = g2.getFontMetrics(getFont());
                g2.setFont(getFont());
                g2.setColor(getForeground());
                int textX = (w - fm.stringWidth(getText())) / 2;
                int textY = (h - fm.getHeight()) / 2 + fm.getAscent();
                g2.drawString(getText(), textX, textY);
            } finally {
                g2.dispose();
            }
        }
    }

    /**
     * Viewport-width-tracking container so wrapped chip panels recalculate height cleanly without horizontal scroll.
     */
    private static final class ScrollableCardsContainer extends JPanel implements Scrollable {
        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
            return JBUI.scale(24);
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
            return Math.max(JBUI.scale(48), visibleRect.height - JBUI.scale(24));
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return false;
        }
    }

    /**
     * FlowLayout subclass that computes wrapped preferred height based on its parent width,
     * allowing chip rows inside a vertical BoxLayout/JScrollPane to wrap onto multiple lines cleanly.
     */
    private static final class WrapLayout extends FlowLayout {
        WrapLayout(int align, int hgap, int vgap) {
            super(align, hgap, vgap);
        }

        @Override
        public Dimension preferredLayoutSize(Container target) {
            return layoutSize(target, true);
        }

        @Override
        public Dimension minimumLayoutSize(Container target) {
            Dimension min = layoutSize(target, false);
            min.width -= (getHgap() + 1);
            return min;
        }

        private Dimension layoutSize(Container target, boolean preferred) {
            synchronized (target.getTreeLock()) {
                int targetWidth = target.getSize().width;
                Container parent = target;
                while (targetWidth <= 0 && parent != null) {
                    targetWidth = parent.getSize().width;
                    parent = parent.getParent();
                }
                if (targetWidth <= 0) {
                    targetWidth = JBUI.scale(360);
                }

                int hgap = getHgap();
                int vgap = getVgap();
                Insets insets = target.getInsets();
                int horizontalInsetsAndGap = insets.left + insets.right + (hgap * 2);
                int maxWidth = Math.max(JBUI.scale(120), targetWidth - horizontalInsetsAndGap);

                Dimension dim = new Dimension(0, 0);
                int rowWidth = 0;
                int rowHeight = 0;
                int nmembers = target.getComponentCount();
                for (int i = 0; i < nmembers; i++) {
                    Component m = target.getComponent(i);
                    if (!m.isVisible()) {
                        continue;
                    }
                    Dimension d = preferred ? m.getPreferredSize() : m.getMinimumSize();
                    if (rowWidth + d.width > maxWidth && rowWidth > 0) {
                        addRow(dim, rowWidth, rowHeight);
                        rowWidth = 0;
                        rowHeight = 0;
                    }
                    if (rowWidth != 0) {
                        rowWidth += hgap;
                    }
                    rowWidth += d.width;
                    rowHeight = Math.max(rowHeight, d.height);
                }
                addRow(dim, rowWidth, rowHeight);
                dim.width += horizontalInsetsAndGap;
                dim.height += insets.top + insets.bottom + vgap * 2;
                return dim;
            }
        }

        private void addRow(Dimension dim, int rowWidth, int rowHeight) {
            dim.width = Math.max(dim.width, rowWidth);
            if (dim.height > 0) {
                dim.height += getVgap();
            }
            dim.height += rowHeight;
        }
    }
}
