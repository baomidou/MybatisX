package com.baomidou.plugin.idea.mybatisx.ui;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.setting.PluginLanguage;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.ui.popup.JBPopup;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.openapi.ui.popup.JBPopupListener;
import com.intellij.openapi.ui.popup.LightweightWindowEvent;
import com.intellij.ui.ColorUtil;
import com.intellij.ui.JBColor;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.uiDesigner.core.GridConstraints;
import com.intellij.uiDesigner.core.GridLayoutManager;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.Icon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JEditorPane;
import javax.swing.JPanel;
import javax.swing.ScrollPaneConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.text.html.HTMLEditorKit;
import javax.swing.text.html.StyleSheet;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

/**
 * Compact question-mark (?) help button that displays a rich tutorial popup
 * both on mouse hover and on click.
 */
public class HelpTutorialButton extends JButton {

    private static final int HOVER_SHOW_DELAY_MS = 220;
    private static final int HOVER_HIDE_DELAY_MS = 180;
    private static final int POPUP_CONTENT_WIDTH_PX = 400;
    private static final int POPUP_MIN_HEIGHT_PX = 64;
    private static final int POPUP_MAX_HEIGHT_PX = 340;

    private final String titleKey;
    private final String bodyKey;

    private @Nullable PluginLanguage language;
    private String tutorialTitle = "";
    private String tutorialBodyHtml = "";

    private final Timer hoverShowTimer;
    private final Timer hoverHideTimer;

    private @Nullable JBPopup activePopup;
    private @Nullable JBLabel popupTitleLabel;
    private @Nullable JEditorPane popupBodyPane;
    private @Nullable JBLabel popupFooterLabel;
    private @Nullable JButton popupCloseButton;
    private boolean popupPinned;
    private boolean mouseOverButton;
    private boolean mouseOverPopup;

    public HelpTutorialButton(@NotNull String titleKey, @NotNull String bodyKey) {
        this.titleKey = titleKey;
        this.bodyKey = bodyKey;

        Icon helpIcon = AllIcons.General.ContextHelp;
        setIcon(helpIcon);
        setBorderPainted(false);
        setContentAreaFilled(false);
        setFocusPainted(false);
        setOpaque(false);
        setMargin(JBUI.emptyInsets());
        setBorder(JBUI.Borders.empty(0, 3));
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        setFocusable(true);

        if (helpIcon != null) {
            Dimension iconDim = new Dimension(
                helpIcon.getIconWidth() + JBUI.scale(6),
                helpIcon.getIconHeight() + JBUI.scale(4)
            );
            setPreferredSize(iconDim);
            setMinimumSize(iconDim);
            setMaximumSize(iconDim);
        }

        hoverShowTimer = new Timer(HOVER_SHOW_DELAY_MS, e -> {
            if (mouseOverButton && !isPopupVisible()) {
                showTutorialPopup(false);
            }
        });
        hoverShowTimer.setRepeats(false);

        hoverHideTimer = new Timer(HOVER_HIDE_DELAY_MS, e -> {
            if (!popupPinned && !mouseOverButton && !mouseOverPopup) {
                closePopup();
            }
        });
        hoverHideTimer.setRepeats(false);

        addMouseListener(new MouseAdapter() {
            @Override
            public void mouseEntered(MouseEvent e) {
                mouseOverButton = true;
                hoverHideTimer.stop();
                if (!isPopupVisible()) {
                    hoverShowTimer.restart();
                }
            }

            @Override
            public void mouseExited(MouseEvent e) {
                mouseOverButton = false;
                hoverShowTimer.stop();
                if (isPopupVisible() && !popupPinned) {
                    hoverHideTimer.restart();
                }
            }
        });

        addActionListener(e -> onButtonClicked());

        applyTexts(MybatisXBundle.getConfiguredLanguage());
    }

    public @NotNull String getTitleKey() {
        return titleKey;
    }

    public @NotNull String getBodyKey() {
        return bodyKey;
    }

    public @NotNull String getTutorialTitle() {
        return tutorialTitle;
    }

    public @NotNull String getTutorialBodyHtml() {
        return tutorialBodyHtml;
    }

    public void applyTexts() {
        applyTexts(MybatisXBundle.getConfiguredLanguage());
    }

    public void applyTexts(@Nullable PluginLanguage targetLanguage) {
        this.language = targetLanguage == null ? MybatisXBundle.getConfiguredLanguage() : targetLanguage;
        this.tutorialTitle = MybatisXBundle.message(this.language, titleKey);
        this.tutorialBodyHtml = MybatisXBundle.message(this.language, bodyKey);

        getAccessibleContext().setAccessibleName(this.tutorialTitle);
        getAccessibleContext().setAccessibleDescription(stripHtmlTags(this.tutorialBodyHtml));

        if (isPopupVisible()) {
            refreshPopupContents();
        }
    }

    public boolean isPopupVisible() {
        return activePopup != null && !activePopup.isDisposed() && activePopup.isVisible();
    }

    public boolean isPopupPinned() {
        return popupPinned && isPopupVisible();
    }

    public void showTutorialPopup(boolean pinned) {
        if (!canShowRichPopup()) {
            return;
        }
        if (isPopupVisible()) {
            if (pinned && !popupPinned) {
                promoteToPinned();
            } else {
                refreshPopupContents();
            }
            return;
        }
        this.popupPinned = pinned;
        this.mouseOverPopup = false;

        JPanel content = buildPopupContent();
        JBPopup popup = JBPopupFactory.getInstance()
            .createComponentPopupBuilder(content, popupBodyPane)
            .setRequestFocus(pinned)
            .setFocusable(true)
            .setResizable(true)
            .setMovable(true)
            .setCancelOnClickOutside(true)
            .setCancelOnOtherWindowOpen(true)
            .setCancelKeyEnabled(true)
            .setShowBorder(true)
            .setShowShadow(true)
            .createPopup();

        popup.addListener(new JBPopupListener() {
            @Override
            public void onClosed(@NotNull LightweightWindowEvent event) {
                hoverHideTimer.stop();
                activePopup = null;
                popupPinned = false;
                mouseOverPopup = false;
                popupTitleLabel = null;
                popupBodyPane = null;
                popupFooterLabel = null;
                popupCloseButton = null;
            }
        });

        this.activePopup = popup;
        popup.showUnderneathOf(this);
    }

    public void closePopup() {
        hoverShowTimer.stop();
        hoverHideTimer.stop();
        JBPopup popup = this.activePopup;
        this.activePopup = null;
        this.popupPinned = false;
        this.mouseOverPopup = false;
        if (popup != null && !popup.isDisposed()) {
            popup.cancel();
        }
    }

    @Override
    public void removeNotify() {
        closePopup();
        super.removeNotify();
    }

    private void onButtonClicked() {
        hoverShowTimer.stop();
        hoverHideTimer.stop();
        if (isPopupVisible()) {
            if (popupPinned) {
                closePopup();
            } else {
                promoteToPinned();
            }
        } else {
            showTutorialPopup(true);
        }
    }

    private void promoteToPinned() {
        this.popupPinned = true;
        refreshPopupContents();
        if (popupBodyPane != null) {
            popupBodyPane.requestFocusInWindow();
        }
    }

    private boolean canShowRichPopup() {
        if (GraphicsEnvironment.isHeadless()) {
            return false;
        }
        if (ApplicationManager.getApplication() == null || !isShowing()) {
            return false;
        }
        return JBPopupFactory.getInstance() != null;
    }

    private JPanel buildPopupContent() {
        Color cardBg = JBColor.namedColor("ToolTip.background", UIUtil.getPanelBackground());
        Color headerBg = JBColor.namedColor("ToolTip.Actions.background",
            new JBColor(new Color(0xF5F7FA), new Color(0x2E3033)));

        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(cardBg);

        JPanel header = new JPanel(new BorderLayout(JBUI.scale(8), 0));
        header.setBackground(headerBg);
        header.setBorder(JBUI.Borders.compound(
            JBUI.Borders.customLineBottom(JBColor.border()),
            JBUI.Borders.empty(8, 12)
        ));

        popupTitleLabel = new JBLabel(tutorialTitle, AllIcons.General.ContextHelp, JBLabel.LEFT);
        popupTitleLabel.setFont(JBFont.label().asBold());
        popupTitleLabel.setIconTextGap(JBUI.scale(6));
        header.add(popupTitleLabel, BorderLayout.CENTER);

        popupCloseButton = new JButton(AllIcons.Actions.Close);
        popupCloseButton.setRolloverIcon(AllIcons.Actions.CloseHovered);
        popupCloseButton.setBorderPainted(false);
        popupCloseButton.setContentAreaFilled(false);
        popupCloseButton.setFocusPainted(false);
        popupCloseButton.setOpaque(false);
        popupCloseButton.setMargin(JBUI.emptyInsets());
        popupCloseButton.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        popupCloseButton.addActionListener(e -> closePopup());
        popupCloseButton.setVisible(popupPinned);
        header.add(popupCloseButton, BorderLayout.EAST);

        popupBodyPane = createHtmlBodyPane();
        updateBodyPaneText();

        JBScrollPane scrollPane = new JBScrollPane(
            popupBodyPane,
            ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
            ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER
        );
        scrollPane.setBorder(JBUI.Borders.empty());
        scrollPane.getViewport().setBackground(cardBg);
        scrollPane.setBackground(cardBg);
        scrollPane.setPreferredSize(computePreferredBodySize(popupBodyPane));

        JPanel footer = new JPanel(new BorderLayout());
        footer.setBackground(headerBg);
        footer.setBorder(JBUI.Borders.compound(
            JBUI.Borders.customLineTop(JBColor.border()),
            JBUI.Borders.empty(5, 12)
        ));
        popupFooterLabel = new JBLabel();
        popupFooterLabel.setFont(JBUI.Fonts.smallFont());
        popupFooterLabel.setForeground(UIUtil.getContextHelpForeground());
        updateFooterText();
        footer.add(popupFooterLabel, BorderLayout.WEST);

        MouseAdapter popupHoverTracker = new MouseAdapter() {
            @Override
            public void mouseEntered(MouseEvent e) {
                mouseOverPopup = true;
                hoverHideTimer.stop();
            }

            @Override
            public void mouseExited(MouseEvent e) {
                Component source = e.getComponent();
                if (source != null) {
                    var pt = SwingUtilities.convertPoint(source, e.getPoint(), root);
                    if (root.contains(pt)) {
                        return;
                    }
                }
                mouseOverPopup = false;
                if (!popupPinned && !mouseOverButton) {
                    hoverHideTimer.restart();
                }
            }
        };
        installHoverTrackerRecursively(root, popupHoverTracker);

        root.add(header, BorderLayout.NORTH);
        root.add(scrollPane, BorderLayout.CENTER);
        root.add(footer, BorderLayout.SOUTH);
        return root;
    }

    private void installHoverTrackerRecursively(Component component, MouseAdapter tracker) {
        component.addMouseListener(tracker);
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                installHoverTrackerRecursively(child, tracker);
            }
        }
    }

    private JEditorPane createHtmlBodyPane() {
        JEditorPane pane = new JEditorPane();
        HTMLEditorKit kit = new HTMLEditorKit();
        StyleSheet styleSheet = kit.getStyleSheet();

        Font labelFont = UIUtil.getLabelFont();
        String fontFamily = labelFont.getFamily();
        int fontSize = labelFont.getSize();
        String textHex = "#" + ColorUtil.toHex(UIUtil.getLabelForeground());
        String mutedHex = "#" + ColorUtil.toHex(UIUtil.getContextHelpForeground());
        String codeBgHex = "#" + ColorUtil.toHex(new JBColor(new Color(0xEFF1F5), new Color(0x383A40)));
        String tipBgHex = "#" + ColorUtil.toHex(new JBColor(new Color(0xEDF4FF), new Color(0x253042)));
        String tipBorderHex = "#" + ColorUtil.toHex(new JBColor(new Color(0x3574F0), new Color(0x548AF7)));
        String borderHex = "#" + ColorUtil.toHex(JBColor.border());

        styleSheet.addRule("body { font-family: '" + fontFamily + "', sans-serif; font-size: " + fontSize + "pt; color: " + textHex + "; margin: 0; padding: 0; line-height: 1.45; }");
        styleSheet.addRule("p { margin: 0 0 6px 0; }");
        styleSheet.addRule("ul, ol { margin: 2px 0 6px 18px; padding: 0; }");
        styleSheet.addRule("li { margin: 2px 0; }");
        styleSheet.addRule("code { font-family: monospace; background-color: " + codeBgHex + "; padding: 1px 4px; }");
        styleSheet.addRule("pre { font-family: monospace; background-color: " + codeBgHex + "; border: 1px solid " + borderHex + "; padding: 6px 8px; margin: 4px 0 6px 0; }");
        styleSheet.addRule(".tip { background-color: " + tipBgHex + "; border-left: 3px solid " + tipBorderHex + "; padding: 6px 8px; margin-top: 6px; }");
        styleSheet.addRule(".muted { color: " + mutedHex + "; }");

        pane.setEditorKit(kit);
        pane.setEditable(false);
        pane.setOpaque(false);
        pane.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.TRUE);
        pane.setBorder(JBUI.Borders.empty(10, 12));
        return pane;
    }

    private void updateBodyPaneText() {
        if (popupBodyPane == null) {
            return;
        }
        popupBodyPane.setText("<html><body>" + tutorialBodyHtml + "</body></html>");
        popupBodyPane.setCaretPosition(0);
    }

    private void updateFooterText() {
        if (popupFooterLabel == null) {
            return;
        }
        String key = popupPinned ? "tutorial.popup.footer.pinned" : "tutorial.popup.footer.hover";
        popupFooterLabel.setText(MybatisXBundle.message(language, key));
    }

    private void refreshPopupContents() {
        if (popupTitleLabel != null) {
            popupTitleLabel.setText(tutorialTitle);
        }
        if (popupCloseButton != null) {
            popupCloseButton.setVisible(popupPinned);
        }
        updateBodyPaneText();
        updateFooterText();
        if (popupBodyPane != null && activePopup != null && !activePopup.isDisposed()) {
            activePopup.pack(true, true);
        }
    }

    private Dimension computePreferredBodySize(JEditorPane pane) {
        int targetWidth = JBUI.scale(POPUP_CONTENT_WIDTH_PX);
        pane.setSize(new Dimension(targetWidth, Short.MAX_VALUE));
        Dimension pref = pane.getPreferredSize();
        int height = Math.max(JBUI.scale(POPUP_MIN_HEIGHT_PX), Math.min(JBUI.scale(POPUP_MAX_HEIGHT_PX), pref.height + JBUI.scale(8)));
        return new Dimension(targetWidth, height);
    }

    private static String stripHtmlTags(String html) {
        if (html == null) {
            return "";
        }
        return html.replaceAll("<[^>]+>", " ").replaceAll("\\s+", " ").trim();
    }

    /**
     * Wraps {@code target} and {@code helpButton} side-by-side without stretching a gap between them.
     */
    public static JPanel wrap(@NotNull JComponent target, @NotNull HelpTutorialButton helpButton) {
        JPanel wrapper = new JPanel();
        wrapper.setLayout(new BoxLayout(wrapper, BoxLayout.X_AXIS));
        wrapper.setOpaque(false);
        target.setAlignmentY(Component.CENTER_ALIGNMENT);
        helpButton.setAlignmentY(Component.CENTER_ALIGNMENT);
        wrapper.add(target);
        wrapper.add(Box.createHorizontalStrut(JBUI.scale(4)));
        wrapper.add(helpButton);
        return wrapper;
    }

    /**
     * Replaces {@code target} in its parent container with {@link #wrap(JComponent, HelpTutorialButton)},
     * preserving layout constraints in {@link GridLayoutManager} or {@link GridBagLayout}.
     */
    public static void attachNextTo(@NotNull JComponent target, @NotNull HelpTutorialButton helpButton) {
        Container parent = target.getParent();
        if (parent == null) {
            return;
        }
        int componentIndex = -1;
        for (int i = 0; i < parent.getComponentCount(); i++) {
            if (parent.getComponent(i) == target) {
                componentIndex = i;
                break;
            }
        }
        if (componentIndex < 0) {
            return;
        }
        if (parent.getLayout() instanceof GridLayoutManager glm) {
            GridConstraints constraints = (GridConstraints) glm.getConstraintsForComponent(target).clone();
            parent.remove(target);
            parent.add(wrap(target, helpButton), constraints, componentIndex);
            parent.revalidate();
            parent.repaint();
        } else if (parent.getLayout() instanceof GridBagLayout gbl) {
            GridBagConstraints constraints = (GridBagConstraints) gbl.getConstraints(target).clone();
            parent.remove(target);
            parent.add(wrap(target, helpButton), constraints, componentIndex);
            parent.revalidate();
            parent.repaint();
        }
    }
}
