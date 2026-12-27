package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.highlight.MyBatisXSqlColorSchemeHelper;
import com.baomidou.plugin.idea.mybatisx.highlight.MyBatisXSqlColorSchemeHelper.ColorItem;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.intellij.openapi.editor.colors.EditorColorsScheme;
import com.intellij.openapi.editor.colors.TextAttributesKey;
import com.intellij.openapi.editor.markup.TextAttributes;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.ui.ColorChooserService;
import com.intellij.ui.JBColor;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Modal dialog allowing users to directly view and customize foreground colors and font styles
 * (bold / italic) for all MyBatisX SQL highlighting token categories (including functions such as
 * {@code JSON_QUOTE} / {@code JSON_ARRAY}, keywords, data types, operators, placeholders, etc.).
 * <p>
 * Edits are returned as a diff map against the active {@link EditorColorsScheme} so the parent
 * {@link SqlHighlightingSettingsPanel} can preview changes live and persist them atomically on Apply.
 */
public final class SqlColorCustomizationDialog extends DialogWrapper {

    private final @Nullable EditorColorsScheme baseScheme;
    private final Map<TextAttributesKey, TextAttributes> workingAttributes = new LinkedHashMap<>();
    private final List<RowBinding> rows = new ArrayList<>();

    public SqlColorCustomizationDialog(@NotNull Component parent,
                                       @Nullable EditorColorsScheme baseScheme,
                                       @Nullable Map<TextAttributesKey, TextAttributes> pendingOverrides) {
        super(parent, true);
        this.baseScheme = baseScheme;
        for (ColorItem item : MyBatisXSqlColorSchemeHelper.getColorItems()) {
            TextAttributes initial;
            if (pendingOverrides != null && pendingOverrides.containsKey(item.key())) {
                initial = pendingOverrides.get(item.key()).clone();
            } else {
                initial = MyBatisXSqlColorSchemeHelper.resolveEffectiveAttributes(baseScheme, item.key());
            }
            workingAttributes.put(item.key(), initial);
        }
        setTitle(MybatisXBundle.message("sqlHighlighting.colorDialog.title"));
        setOKButtonText(MybatisXBundle.message("common.button.ok"));
        setCancelButtonText(MybatisXBundle.message("common.button.cancel"));
        init();
    }

    /**
     * Returns only the entries that differ from {@link #baseScheme}'s persisted attributes.
     */
    public @NotNull Map<TextAttributesKey, TextAttributes> getOverrides() {
        Map<TextAttributesKey, TextAttributes> diff = new LinkedHashMap<>();
        for (ColorItem item : MyBatisXSqlColorSchemeHelper.getColorItems()) {
            TextAttributes edited = workingAttributes.get(item.key());
            TextAttributes base = MyBatisXSqlColorSchemeHelper.resolveEffectiveAttributes(baseScheme, item.key());
            if (edited != null && !MyBatisXSqlColorSchemeHelper.attributesEqual(base, edited)) {
                diff.put(item.key(), edited.clone());
            }
        }
        return diff;
    }

    @Override
    protected @Nullable JComponent createCenterPanel() {
        JBLabel hintLabel = new JBLabel(MybatisXBundle.message("sqlHighlighting.colorDialog.hint"));
        hintLabel.setFont(JBUI.Fonts.smallFont());
        hintLabel.setForeground(UIUtil.getContextHelpForeground());
        hintLabel.setBorder(JBUI.Borders.emptyBottom(6));

        JPanel listPanel = new JPanel(new GridBagLayout());
        listPanel.setBorder(JBUI.Borders.empty(4, 6));

        GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridy = 0;
        gbc.insets = JBUI.insets(3, 6);
        gbc.anchor = GridBagConstraints.WEST;
        gbc.fill = GridBagConstraints.HORIZONTAL;

        addHeaderRow(listPanel, gbc);

        Color editorBg = baseScheme != null && baseScheme.getDefaultBackground() != null
            ? baseScheme.getDefaultBackground()
            : UIUtil.getTextFieldBackground();
        Color editorFg = baseScheme != null && baseScheme.getDefaultForeground() != null
            ? baseScheme.getDefaultForeground()
            : UIUtil.getLabelForeground();

        for (ColorItem item : MyBatisXSqlColorSchemeHelper.getColorItems()) {
            gbc.gridy++;
            RowBinding binding = buildRow(item, editorBg, editorFg);
            rows.add(binding);

            gbc.gridx = 0;
            gbc.weightx = 0.0;
            listPanel.add(binding.nameLabel, gbc);

            gbc.gridx = 1;
            gbc.weightx = 1.0;
            listPanel.add(binding.sampleWrapper, gbc);

            gbc.gridx = 2;
            gbc.weightx = 0.0;
            listPanel.add(binding.colorButton, gbc);

            gbc.gridx = 3;
            gbc.weightx = 0.0;
            listPanel.add(binding.boldCheckBox, gbc);

            gbc.gridx = 4;
            gbc.weightx = 0.0;
            listPanel.add(binding.italicCheckBox, gbc);

            gbc.gridx = 5;
            gbc.weightx = 0.0;
            listPanel.add(binding.resetButton, gbc);
        }

        // Push rows to top
        gbc.gridy++;
        gbc.gridx = 0;
        gbc.weighty = 1.0;
        listPanel.add(new JPanel(), gbc);

        JBScrollPane scrollPane = new JBScrollPane(listPanel);
        scrollPane.setPreferredSize(new Dimension(JBUI.scale(740), JBUI.scale(440)));
        scrollPane.getVerticalScrollBar().setUnitIncrement(JBUI.scale(16));

        JButton resetAllButton = new JButton(MybatisXBundle.message("sqlHighlighting.colorDialog.resetAll"));
        resetAllButton.addActionListener(e -> resetAllToDefaults());

        JPanel footerPanel = new JPanel(new BorderLayout());
        footerPanel.setBorder(JBUI.Borders.emptyTop(6));
        JPanel leftActions = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        leftActions.add(resetAllButton);
        footerPanel.add(leftActions, BorderLayout.WEST);

        JPanel root = new JPanel(new BorderLayout(0, JBUI.scale(4)));
        root.add(hintLabel, BorderLayout.NORTH);
        root.add(scrollPane, BorderLayout.CENTER);
        root.add(footerPanel, BorderLayout.SOUTH);
        return root;
    }

    private void addHeaderRow(@NotNull JPanel panel, @NotNull GridBagConstraints gbc) {
        Font boldFont = JBUI.Fonts.label().asBold();
        String[] headers = {
            MybatisXBundle.message("sqlHighlighting.colorDialog.col.token"),
            MybatisXBundle.message("sqlHighlighting.colorDialog.col.preview"),
            MybatisXBundle.message("sqlHighlighting.colorDialog.col.color"),
            MybatisXBundle.message("sqlHighlighting.colorDialog.col.bold"),
            MybatisXBundle.message("sqlHighlighting.colorDialog.col.italic"),
            ""
        };
        for (int col = 0; col < headers.length; col++) {
            JBLabel label = new JBLabel(headers[col]);
            label.setFont(boldFont);
            gbc.gridx = col;
            gbc.weightx = (col == 1) ? 1.0 : 0.0;
            panel.add(label, gbc);
        }
    }

    private @NotNull RowBinding buildRow(@NotNull ColorItem item,
                                         @NotNull Color editorBg,
                                         @NotNull Color editorFg) {
        JBLabel nameLabel = new JBLabel(item.displayName());

        JBLabel sampleLabel = new JBLabel(item.sampleText());
        sampleLabel.setFont(new Font(Font.MONOSPACED, Font.PLAIN, JBUI.scaleFontSize(12f)));
        sampleLabel.setBorder(JBUI.Borders.empty(3, 8));
        JPanel sampleWrapper = new JPanel();
        sampleWrapper.setLayout(new BoxLayout(sampleWrapper, BoxLayout.X_AXIS));
        sampleWrapper.setOpaque(true);
        sampleWrapper.setBackground(editorBg);
        sampleWrapper.setBorder(BorderFactory.createLineBorder(JBColor.border(), 1));
        sampleWrapper.add(sampleLabel);

        JButton colorButton = new JButton();
        colorButton.setPreferredSize(new Dimension(JBUI.scale(96), JBUI.scale(26)));
        colorButton.setFocusPainted(false);

        JBCheckBox boldCheck = new JBCheckBox();
        JBCheckBox italicCheck = new JBCheckBox();

        JButton resetButton = new JButton(MybatisXBundle.message("sqlHighlighting.colorDialog.resetRow"));

        RowBinding binding = new RowBinding(
            item, nameLabel, sampleLabel, sampleWrapper, colorButton, boldCheck, italicCheck, resetButton, editorFg
        );
        binding.syncUiFromAttributes(workingAttributes.get(item.key()));

        colorButton.addActionListener(e -> {
            TextAttributes current = workingAttributes.get(item.key());
            Color initial = current != null && current.getForegroundColor() != null
                ? current.getForegroundColor()
                : editorFg;
            Color chosen = ColorChooserService.getInstance().showDialog(
                colorButton,
                MybatisXBundle.message("sqlHighlighting.colorDialog.chooseTitle", item.displayName()),
                initial
            );
            if (chosen != null) {
                TextAttributes updated = MyBatisXSqlColorSchemeHelper.withStyle(
                    current != null ? current : new TextAttributes(),
                    chosen,
                    boldCheck.isSelected(),
                    italicCheck.isSelected()
                );
                workingAttributes.put(item.key(), updated);
                binding.syncUiFromAttributes(updated);
            }
        });

        boldCheck.addActionListener(e -> {
            TextAttributes current = workingAttributes.get(item.key());
            Color fg = current != null ? current.getForegroundColor() : null;
            TextAttributes updated = MyBatisXSqlColorSchemeHelper.withStyle(
                current != null ? current : new TextAttributes(),
                fg,
                boldCheck.isSelected(),
                italicCheck.isSelected()
            );
            workingAttributes.put(item.key(), updated);
            binding.syncUiFromAttributes(updated);
        });

        italicCheck.addActionListener(e -> {
            TextAttributes current = workingAttributes.get(item.key());
            Color fg = current != null ? current.getForegroundColor() : null;
            TextAttributes updated = MyBatisXSqlColorSchemeHelper.withStyle(
                current != null ? current : new TextAttributes(),
                fg,
                boldCheck.isSelected(),
                italicCheck.isSelected()
            );
            workingAttributes.put(item.key(), updated);
            binding.syncUiFromAttributes(updated);
        });

        resetButton.addActionListener(e -> {
            TextAttributes defaults = MyBatisXSqlColorSchemeHelper.resolveDefaultAttributes(baseScheme, item.key());
            workingAttributes.put(item.key(), defaults);
            binding.syncUiFromAttributes(defaults);
        });

        return binding;
    }

    private void resetAllToDefaults() {
        for (RowBinding row : rows) {
            TextAttributes defaults = MyBatisXSqlColorSchemeHelper.resolveDefaultAttributes(baseScheme, row.item.key());
            workingAttributes.put(row.item.key(), defaults);
            row.syncUiFromAttributes(defaults);
        }
    }

    private static final class RowBinding {
        final ColorItem item;
        final JBLabel nameLabel;
        final JBLabel sampleLabel;
        final JPanel sampleWrapper;
        final JButton colorButton;
        final JBCheckBox boldCheckBox;
        final JBCheckBox italicCheckBox;
        final JButton resetButton;
        final Color defaultEditorFg;

        RowBinding(ColorItem item,
                   JBLabel nameLabel,
                   JBLabel sampleLabel,
                   JPanel sampleWrapper,
                   JButton colorButton,
                   JBCheckBox boldCheckBox,
                   JBCheckBox italicCheckBox,
                   JButton resetButton,
                   Color defaultEditorFg) {
            this.item = item;
            this.nameLabel = nameLabel;
            this.sampleLabel = sampleLabel;
            this.sampleWrapper = sampleWrapper;
            this.colorButton = colorButton;
            this.boldCheckBox = boldCheckBox;
            this.italicCheckBox = italicCheckBox;
            this.resetButton = resetButton;
            this.defaultEditorFg = defaultEditorFg;
        }

        void syncUiFromAttributes(@Nullable TextAttributes attrs) {
            Color fg = attrs != null && attrs.getForegroundColor() != null
                ? attrs.getForegroundColor()
                : defaultEditorFg;
            int fontType = attrs != null ? attrs.getFontType() : Font.PLAIN;
            boolean bold = (fontType & Font.BOLD) != 0;
            boolean italic = (fontType & Font.ITALIC) != 0;

            sampleLabel.setForeground(fg);
            sampleLabel.setFont(new Font(Font.MONOSPACED, fontType, JBUI.scaleFontSize(12f)));

            String hex = attrs != null && attrs.getForegroundColor() != null
                ? MyBatisXSqlColorSchemeHelper.toHex(attrs.getForegroundColor())
                : MybatisXBundle.message("sqlHighlighting.colorDialog.defaultColor");
            colorButton.setText(hex);
            colorButton.setIcon(new ColorSwatchIcon(fg));

            boldCheckBox.setSelected(bold);
            italicCheckBox.setSelected(italic);
        }
    }

    private static final class ColorSwatchIcon implements javax.swing.Icon {
        private final Color color;
        private final int size = JBUI.scale(12);

        ColorSwatchIcon(@NotNull Color color) {
            this.color = color;
        }

        @Override
        public void paintIcon(Component c, java.awt.Graphics g, int x, int y) {
            g.setColor(color);
            g.fillRect(x, y, size, size);
            g.setColor(JBColor.border());
            g.drawRect(x, y, size - 1, size - 1);
        }

        @Override
        public int getIconWidth() {
            return size;
        }

        @Override
        public int getIconHeight() {
            return size;
        }
    }
}
