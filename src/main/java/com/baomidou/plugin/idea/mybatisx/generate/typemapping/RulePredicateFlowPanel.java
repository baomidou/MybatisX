package com.baomidou.plugin.idea.mybatisx.generate.typemapping;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.intellij.icons.AllIcons;
import com.intellij.ui.JBColor;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.Nullable;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.border.Border;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 规则编辑弹窗底部的谓词匹配规则图：
 * 按 if / else if / else(兜底) 展示同数据库类型的启用规则链，支持拖拽换序与实时试匹配。
 */
final class RulePredicateFlowPanel extends JPanel {

    private static final Color ACCENT_BORDER = new JBColor(new Color(0x3574F0), new Color(0x548AF7));
    private static final Color SELECTED_BORDER = new JBColor(new Color(0x2675BF), new Color(0x4A88C7));
    private static final Color MATCH_BORDER = new JBColor(new Color(0x2E8540), new Color(0x57965C));
    private static final Color MATCH_BG = new JBColor(new Color(0xEDF7EE), new Color(0x253627));
    private static final Color CURRENT_BG = new JBColor(new Color(0xEEF4FF), new Color(0x242D3D));
    private static final Color SELECTED_BG = new JBColor(new Color(0xE6F0FA), new Color(0x2E436E));
    private static final Color FALLBACK_BG = new JBColor(new Color(0xF7F7F7), new Color(0x2B2D30));
    private static final Color CARD_BORDER = new JBColor(new Color(0xD1D5DB), new Color(0x43454A));

    private final TypeMappingEngine engine = new TypeMappingEngine();
    private final List<TypeMapping.Rewrite> rewrites;
    private final Map<String, String> aliases;
    private final List<FlowNode> allNodes = new ArrayList<>();

    private final JBTextField testInputField = new JBTextField(16);
    private final JBLabel testResultLabel = new JBLabel();
    private final JButton moveUpButton = createToolbarButton(AllIcons.Actions.MoveUp, "typeMapping.flow.moveUp");
    private final JButton moveDownButton = createToolbarButton(AllIcons.Actions.MoveDown, "typeMapping.flow.moveDown");
    private final JPanel cardsContainer = new JPanel() {
        @Override
        protected void paintChildren(Graphics g) {
            super.paintChildren(g);
            paintDropIndicator(g);
        }
    };
    private final JBLabel disabledNoticeLabel = new JBLabel("", UIUtil.ComponentStyle.SMALL);

    private final List<FlowNode> activeChain = new ArrayList<>();
    private final List<JPanel> activeCardComponents = new ArrayList<>();
    private @Nullable FlowNode selectedNode;
    private int dragSourceIdx = -1;
    private int dragTargetIdx = -1;
    private int matchedActiveIdx = -1;

    RulePredicateFlowPanel(@Nullable List<TypeMapping.Rewrite> rewrites,
                           @Nullable Map<String, String> aliases,
                           List<FlowNode> initialNodes) {
        super(new BorderLayout(0, 6));
        this.rewrites = rewrites != null ? rewrites : List.of();
        this.aliases = aliases != null ? aliases : Map.of();
        for (FlowNode node : initialNodes) {
            FlowNode copy = node.copy();
            this.allNodes.add(copy);
            if (copy.current) {
                this.selectedNode = copy;
            }
        }

        setBorder(BorderFactory.createTitledBorder(MybatisXBundle.message("typeMapping.flow.title")));
        initHeader();
        initCardsArea();
    }

    private void initHeader() {
        JPanel top = new JPanel(new BorderLayout(6, 2));
        JPanel simRow = new JPanel(new BorderLayout(6, 0));
        JBLabel simLabel = new JBLabel(MybatisXBundle.message("typeMapping.flow.testLabel"));
        testInputField.getEmptyText().setText(MybatisXBundle.message("typeMapping.flow.testPlaceholder"));
        testInputField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                runSimulationAndRefresh();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                runSimulationAndRefresh();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                runSimulationAndRefresh();
            }
        });
        testResultLabel.setForeground(JBColor.GRAY);
        simRow.add(simLabel, BorderLayout.WEST);
        simRow.add(testInputField, BorderLayout.CENTER);
        simRow.add(testResultLabel, BorderLayout.EAST);

        disabledNoticeLabel.setForeground(JBColor.GRAY);
        disabledNoticeLabel.setVisible(false);

        top.add(simRow, BorderLayout.NORTH);
        top.add(disabledNoticeLabel, BorderLayout.SOUTH);
        add(top, BorderLayout.NORTH);
    }

    private void initCardsArea() {
        JPanel box = new JPanel(new BorderLayout());
        box.setBorder(JBUI.Borders.customLine(CARD_BORDER, 1));

        JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
        toolbar.setBorder(JBUI.Borders.customLineBottom(CARD_BORDER));
        moveUpButton.addActionListener(e -> moveSelectedBy(-1));
        moveDownButton.addActionListener(e -> moveSelectedBy(1));
        toolbar.add(moveUpButton);
        toolbar.add(moveDownButton);
        box.add(toolbar, BorderLayout.NORTH);

        cardsContainer.setLayout(new BoxLayout(cardsContainer, BoxLayout.Y_AXIS));
        cardsContainer.setBorder(JBUI.Borders.empty(4));
        JBScrollPane scrollPane = new JBScrollPane(cardsContainer);
        scrollPane.setPreferredSize(new Dimension(460, JBUI.scale(190)));
        scrollPane.setBorder(JBUI.Borders.empty());
        box.add(scrollPane, BorderLayout.CENTER);
        add(box, BorderLayout.CENTER);
    }

    private static JButton createToolbarButton(javax.swing.Icon icon, String tooltipKey) {
        JButton btn = new JButton(icon);
        btn.setToolTipText(MybatisXBundle.message(tooltipKey));
        btn.setFocusable(false);
        btn.setBorderPainted(false);
        btn.setContentAreaFilled(false);
        btn.setMargin(JBUI.emptyInsets());
        btn.setPreferredSize(new Dimension(JBUI.scale(24), JBUI.scale(24)));
        return btn;
    }

    private void moveSelectedBy(int delta) {
        int idx = findSelectedConditionalIndex();
        if (idx < 0) {
            return;
        }
        int target = idx + delta;
        int conditionalCount = countConditional();
        if (target < 0 || target >= conditionalCount) {
            return;
        }
        moveActiveConditional(idx, target);
        rebuildChainAndRefresh();
    }

    private int findSelectedConditionalIndex() {
        if (selectedNode == null) {
            return -1;
        }
        int conditionalCount = countConditional();
        for (int i = 0; i < conditionalCount; i++) {
            if (activeChain.get(i) == selectedNode) {
                return i;
            }
        }
        return -1;
    }

    private void updateMoveButtons() {
        int idx = findSelectedConditionalIndex();
        int conditionalCount = countConditional();
        moveUpButton.setEnabled(idx > 0 && conditionalCount > 1);
        moveDownButton.setEnabled(idx >= 0 && idx < conditionalCount - 1);
    }

    void updateCurrentRule(RuleEditDialog.RuleValues currentValues) {
        for (FlowNode node : allNodes) {
            if (node.current) {
                node.values = currentValues;
                break;
            }
        }
        rebuildChainAndRefresh();
    }

    List<FlowNode> getOrderedNodes() {
        return new ArrayList<>(allNodes);
    }

    private void rebuildChainAndRefresh() {
        activeChain.clear();
        String targetType = "";
        boolean currentDisabled = false;
        for (FlowNode node : allNodes) {
            if (node.current) {
                targetType = node.values.type() == null ? "" : node.values.type().trim();
                currentDisabled = !node.values.enabled();
                break;
            }
        }
        if (currentDisabled) {
            disabledNoticeLabel.setText(MybatisXBundle.message("typeMapping.flow.currentDisabled"));
            disabledNoticeLabel.setVisible(true);
        } else {
            disabledNoticeLabel.setVisible(false);
        }

        if (!targetType.isEmpty()) {
            List<FlowNode> conditional = new ArrayList<>();
            List<FlowNode> fallbacks = new ArrayList<>();
            for (FlowNode node : allNodes) {
                String t = node.values.type() == null ? "" : node.values.type().trim();
                if (!node.values.enabled() || !t.equalsIgnoreCase(targetType)) {
                    continue;
                }
                if (isFallback(node.values)) {
                    fallbacks.add(node);
                } else {
                    conditional.add(node);
                }
            }
            activeChain.addAll(conditional);
            activeChain.addAll(fallbacks);
            syncFallbackOrderIntoAllNodes(targetType, conditional, fallbacks);
        }

        evaluateSimulation();
        ensureValidSelection();
        renderCards();
        updateMoveButtons();
    }

    private void ensureValidSelection() {
        if (selectedNode != null && activeChain.contains(selectedNode) && !isFallback(selectedNode.values)) {
            return;
        }
        selectedNode = null;
        for (FlowNode node : activeChain) {
            if (!isFallback(node.values)) {
                if (node.current) {
                    selectedNode = node;
                    return;
                }
                if (selectedNode == null) {
                    selectedNode = node;
                }
            }
        }
    }

    private void syncFallbackOrderIntoAllNodes(String targetType,
                                               List<FlowNode> conditional,
                                               List<FlowNode> fallbacks) {
        List<FlowNode> merged = new ArrayList<>(conditional.size() + fallbacks.size());
        merged.addAll(conditional);
        merged.addAll(fallbacks);
        int cursor = 0;
        for (int i = 0; i < allNodes.size(); i++) {
            FlowNode node = allNodes.get(i);
            String t = node.values.type() == null ? "" : node.values.type().trim();
            if (node.values.enabled() && t.equalsIgnoreCase(targetType) && cursor < merged.size()) {
                allNodes.set(i, merged.get(cursor++));
            }
        }
    }

    private void runSimulationAndRefresh() {
        evaluateSimulation();
        renderCards();
    }

    private void evaluateSimulation() {
        matchedActiveIdx = -1;
        String input = testInputField.getText();
        if (input == null || input.isBlank() || activeChain.isEmpty()) {
            testResultLabel.setText("");
            return;
        }
        TypeMapping temp = new TypeMapping();
        temp.rewrites = rewrites;
        temp.aliases = aliases;
        temp.rules = new ArrayList<>(activeChain.size());
        for (FlowNode node : activeChain) {
            temp.rules.add(toRule(node.values));
        }
        var result = engine.matchDetail(temp, input.trim(), null, null, false, true);
        if (result.isPresent()) {
            matchedActiveIdx = result.get().ruleIndex();
            MappedColumnType mapped = result.get().mapped();
            testResultLabel.setText("→ " + mapped.javaType() + " (" + mapped.jdbcType() + ")");
            testResultLabel.setForeground(MATCH_BORDER);
        } else {
            testResultLabel.setText(MybatisXBundle.message("typeMapping.flow.noMatch"));
            testResultLabel.setForeground(JBColor.GRAY);
        }
    }

    private void renderCards() {
        cardsContainer.removeAll();
        activeCardComponents.clear();

        if (activeChain.isEmpty()) {
            JBLabel empty = new JBLabel(MybatisXBundle.message("typeMapping.flow.empty"), SwingConstants.CENTER);
            empty.setForeground(JBColor.GRAY);
            empty.setAlignmentX(Component.CENTER_ALIGNMENT);
            cardsContainer.add(Box.createVerticalGlue());
            cardsContainer.add(empty);
            cardsContainer.add(Box.createVerticalGlue());
            cardsContainer.revalidate();
            cardsContainer.repaint();
            return;
        }

        int conditionalCount = countConditional();
        for (int i = 0; i < activeChain.size(); i++) {
            if (i > 0) {
                cardsContainer.add(createConnector(false));
            }

            FlowNode node = activeChain.get(i);
            boolean fallback = isFallback(node.values);
            boolean matched = i == matchedActiveIdx;
            boolean selected = node == selectedNode;
            String keyword = fallback
                ? MybatisXBundle.message("typeMapping.flow.elseFallback")
                : (i == 0 ? "if" : "else if");

            JPanel card = createNodeCard(node, i, keyword, fallback, matched, selected, conditionalCount > 1);
            activeCardComponents.add(card);
            cardsContainer.add(card);
        }

        cardsContainer.revalidate();
        cardsContainer.repaint();
    }

    private JPanel createNodeCard(FlowNode node,
                                  int activeIdx,
                                  String keyword,
                                  boolean fallback,
                                  boolean matched,
                                  boolean selected,
                                  boolean canDragConditional) {
        JPanel card = new JPanel(new BorderLayout(8, 0));
        card.setMaximumSize(new Dimension(Integer.MAX_VALUE, JBUI.scale(42)));
        card.setAlignmentX(Component.CENTER_ALIGNMENT);

        Color borderColor = matched ? MATCH_BORDER : ((selected || node.current) ? ACCENT_BORDER : CARD_BORDER);
        int thickness = (matched || selected || node.current) ? 2 : 1;
        Border outer = BorderFactory.createLineBorder(borderColor, thickness, true);
        Border inner = JBUI.Borders.empty(5, 8);
        card.setBorder(BorderFactory.createCompoundBorder(outer, inner));

        if (matched) {
            card.setBackground(MATCH_BG);
        } else if (selected) {
            card.setBackground(SELECTED_BG);
        } else if (node.current) {
            card.setBackground(CURRENT_BG);
        } else if (fallback) {
            card.setBackground(FALLBACK_BG);
        } else {
            card.setBackground(UIUtil.getPanelBackground());
        }

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        left.setOpaque(false);
        if (!fallback && canDragConditional) {
            JBLabel dragIcon = new JBLabel(AllIcons.General.Drag);
            left.add(dragIcon);
        } else if (fallback) {
            JBLabel lockIcon = new JBLabel(AllIcons.Nodes.Padlock);
            lockIcon.setToolTipText(MybatisXBundle.message("typeMapping.flow.fallbackLocked"));
            left.add(lockIcon);
        }

        JBLabel kwLabel = new JBLabel(keyword);
        kwLabel.setFont(kwLabel.getFont().deriveFont(Font.BOLD));
        kwLabel.setForeground(fallback ? JBColor.GRAY : ACCENT_BORDER);
        left.add(kwLabel);

        String condText = fallback
            ? MybatisXBundle.message("typeMapping.flow.unconditional")
            : TypeMappingSettingsPanel.formatRuleConditions(node.values);
        JBLabel condLabel = new JBLabel(condText);
        left.add(condLabel);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        right.setOpaque(false);
        String javaDisplay = (node.values.java() == null || node.values.java().isBlank())
            ? "?"
            : node.values.java().trim();
        String jdbcDisplay = (node.values.jdbcType() == null || node.values.jdbcType().isBlank())
            ? ""
            : " (" + node.values.jdbcType().trim() + ")";
        JBLabel targetLabel = new JBLabel("→ " + javaDisplay + jdbcDisplay);
        targetLabel.setFont(targetLabel.getFont().deriveFont(Font.BOLD));
        right.add(targetLabel);

        if (node.current) {
            JBLabel badge = new JBLabel(MybatisXBundle.message("typeMapping.flow.currentBadge"));
            badge.setFont(badge.getFont().deriveFont(Font.BOLD, Math.max(10f, badge.getFont().getSize2D() - 1f)));
            badge.setForeground(ACCENT_BORDER);
            right.add(badge);
        }
        if (matched) {
            JBLabel matchBadge = new JBLabel(MybatisXBundle.message("typeMapping.flow.matchedBadge"));
            matchBadge.setFont(matchBadge.getFont().deriveFont(Font.BOLD, Math.max(10f, matchBadge.getFont().getSize2D() - 1f)));
            matchBadge.setForeground(MATCH_BORDER);
            right.add(matchBadge);
        }

        card.add(left, BorderLayout.CENTER);
        card.add(right, BorderLayout.EAST);

        if (!fallback) {
            card.setCursor(Cursor.getPredefinedCursor(canDragConditional ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
            if (canDragConditional) {
                card.setToolTipText(MybatisXBundle.message("typeMapping.flow.dragTooltip"));
            }
            MouseAdapter interactionHandler = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    if (!SwingUtilities.isLeftMouseButton(e)) {
                        return;
                    }
                    selectedNode = node;
                    updateMoveButtons();
                    if (canDragConditional) {
                        dragSourceIdx = activeIdx;
                        dragTargetIdx = activeIdx;
                        card.setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
                    }
                    cardsContainer.repaint();
                }

                @Override
                public void mouseDragged(MouseEvent e) {
                    if (!canDragConditional || dragSourceIdx < 0) {
                        return;
                    }
                    Point ptInContainer = SwingUtilities.convertPoint(card, e.getPoint(), cardsContainer);
                    int nextTarget = computeTargetIndex(ptInContainer.y);
                    if (nextTarget != dragTargetIdx) {
                        dragTargetIdx = nextTarget;
                        cardsContainer.repaint();
                    }
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    if (!SwingUtilities.isLeftMouseButton(e)) {
                        return;
                    }
                    card.setCursor(Cursor.getPredefinedCursor(canDragConditional ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR));
                    if (canDragConditional && dragSourceIdx >= 0 && dragTargetIdx >= 0) {
                        int insertIdx = dragTargetIdx > dragSourceIdx ? dragTargetIdx - 1 : dragTargetIdx;
                        int conditionalMax = countConditional() - 1;
                        insertIdx = Math.max(0, Math.min(insertIdx, conditionalMax));
                        if (insertIdx != dragSourceIdx) {
                            moveActiveConditional(dragSourceIdx, insertIdx);
                        }
                    }
                    dragSourceIdx = -1;
                    dragTargetIdx = -1;
                    rebuildChainAndRefresh();
                }
            };
            card.addMouseListener(interactionHandler);
            card.addMouseMotionListener(interactionHandler);
        }
        return card;
    }

    private void paintDropIndicator(Graphics g) {
        if (dragSourceIdx < 0 || dragTargetIdx < 0 || activeCardComponents.isEmpty()) {
            return;
        }
        int conditionalCount = countConditional();
        int idx = Math.max(0, Math.min(dragTargetIdx, conditionalCount));
        int y;
        if (idx == 0) {
            y = Math.max(2, activeCardComponents.get(0).getY() - 2);
        } else if (idx >= activeCardComponents.size()) {
            Component last = activeCardComponents.get(activeCardComponents.size() - 1);
            y = last.getY() + last.getHeight() + 2;
        } else {
            Component prev = activeCardComponents.get(idx - 1);
            Component next = activeCardComponents.get(idx);
            y = (prev.getY() + prev.getHeight() + next.getY()) / 2;
        }
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setColor(ACCENT_BORDER);
        g2.fillRect(JBUI.scale(4), y - JBUI.scale(2), cardsContainer.getWidth() - JBUI.scale(8), JBUI.scale(3));
        g2.dispose();
    }

    private int computeTargetIndex(int yInContainer) {
        int conditionalCount = countConditional();
        for (int i = 0; i < conditionalCount && i < activeCardComponents.size(); i++) {
            Component c = activeCardComponents.get(i);
            int midY = c.getY() + c.getHeight() / 2;
            if (yInContainer < midY) {
                return i;
            }
        }
        return conditionalCount;
    }

    private void moveActiveConditional(int fromActiveIdx, int toActiveIdx) {
        FlowNode moved = activeChain.get(fromActiveIdx);
        FlowNode target = activeChain.get(toActiveIdx);
        int fromAll = allNodes.indexOf(moved);
        int toAll = allNodes.indexOf(target);
        if (fromAll < 0 || toAll < 0) {
            return;
        }
        allNodes.remove(fromAll);
        allNodes.add(toAll, moved);
    }

    private int countConditional() {
        int count = 0;
        for (FlowNode node : activeChain) {
            if (!isFallback(node.values)) {
                count++;
            }
        }
        return count;
    }

    private static JPanel createConnector(boolean highlightDrop) {
        if (highlightDrop) {
            return createDropIndicator();
        }
        JPanel connector = new JPanel() {
            @Override
            protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(CARD_BORDER);
                int cx = getWidth() / 2;
                int h = getHeight();
                g2.drawLine(cx, 0, cx, h - 3);
                g2.fillPolygon(new int[]{cx - 3, cx + 3, cx}, new int[]{h - 4, h - 4, h}, 3);
                g2.dispose();
            }
        };
        connector.setOpaque(false);
        connector.setPreferredSize(new Dimension(20, JBUI.scale(14)));
        connector.setMaximumSize(new Dimension(Integer.MAX_VALUE, JBUI.scale(14)));
        return connector;
    }

    private static JPanel createDropIndicator() {
        JPanel bar = new JPanel();
        bar.setBackground(ACCENT_BORDER);
        bar.setPreferredSize(new Dimension(100, JBUI.scale(4)));
        bar.setMaximumSize(new Dimension(Integer.MAX_VALUE, JBUI.scale(4)));
        return bar;
    }

    static boolean isFallback(RuleEditDialog.RuleValues v) {
        return !Boolean.TRUE.equals(v.unsigned())
            && v.lengthMin() == null && v.lengthMax() == null
            && v.scaleMin() == null && v.scaleMax() == null
            && v.precisionMin() == null && v.precisionMax() == null;
    }

    private static TypeMapping.Rule toRule(RuleEditDialog.RuleValues v) {
        TypeMapping.Rule r = new TypeMapping.Rule();
        r.type = v.type();
        r.unsigned = v.unsigned();
        r.enabled = v.enabled();
        r.jdbcType = v.jdbcType();
        if (v.javaLegacy() != null && !v.javaLegacy().isBlank() && !v.javaLegacy().equals(v.java())) {
            JsonObject obj = new JsonObject();
            obj.addProperty("jsr310", v.java());
            obj.addProperty("legacy", v.javaLegacy());
            r.javaType = obj;
        } else {
            r.javaType = new JsonPrimitive(v.java() == null ? "" : v.java());
        }
        TypeMapping.When w = new TypeMapping.When();
        w.lengthMin = v.lengthMin();
        w.lengthMax = v.lengthMax();
        w.scaleMin = v.scaleMin();
        w.scaleMax = v.scaleMax();
        w.precisionMin = v.precisionMin();
        w.precisionMax = v.precisionMax();
        r.when = w;
        return r;
    }

    static final class FlowNode {
        final int sourceIndex;
        final boolean current;
        RuleEditDialog.RuleValues values;

        FlowNode(int sourceIndex, boolean current, RuleEditDialog.RuleValues values) {
            this.sourceIndex = sourceIndex;
            this.current = current;
            this.values = values;
        }

        FlowNode copy() {
            return new FlowNode(sourceIndex, current, values);
        }
    }
}
