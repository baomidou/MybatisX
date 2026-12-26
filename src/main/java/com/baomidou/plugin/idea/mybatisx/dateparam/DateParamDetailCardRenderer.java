package com.baomidou.plugin.idea.mybatisx.dateparam;

import com.baomidou.plugin.idea.mybatisx.dateparam.DateParamAnalysisEngine.AnalysisInput;
import com.baomidou.plugin.idea.mybatisx.dateparam.DateParamAnalysisEngine.AnalysisResult;
import com.baomidou.plugin.idea.mybatisx.dateparam.DateParamAnalysisEngine.DateParamGranularity;
import com.baomidou.plugin.idea.mybatisx.dateparam.DateParamAnalysisEngine.DateParamRisk;
import com.baomidou.plugin.idea.mybatisx.dateparam.DateParamAnalysisEngine.RuntimeExample;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.setting.SqlHighlightingConfigurable;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.ide.ConvertXmlToSqlAction;
import com.intellij.codeInsight.daemon.DaemonCodeAnalyzer;
import com.intellij.openapi.command.WriteCommandAction;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.options.ShowSettingsUtil;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.popup.JBPopup;
import com.intellij.openapi.ui.popup.JBPopupFactory;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.SmartPsiElementPointer;
import com.intellij.psi.xml.XmlTag;
import com.intellij.psi.xml.XmlText;
import com.intellij.ui.ColorUtil;
import com.intellij.ui.JBColor;
import com.intellij.ui.awt.RelativePoint;
import com.intellij.ui.components.ActionLink;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JEditorPane;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.event.ActionListener;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Renders rich hover tooltips and interactive click-to-inspect popup cards for date/time
 * MyBatis {@code #{...}} parameters, including derivation details, runtime SQL examples,
 * mismatch warnings, and one-click {@code jdbcType} toggle actions.
 */
public final class DateParamDetailCardRenderer {

    private static final Color WARN_BG = new JBColor(new Color(0xFFF6E0), new Color(0x4A3A18));
    private static final Color WARN_FG = new JBColor(new Color(0x8A5300), new Color(0xF5C469));
    private static final Color WARN_BORDER = new JBColor(new Color(0xE8C06A), new Color(0x7A5C22));
    private static final Color CODE_BG = new JBColor(new Color(0xF4F6F8), new Color(0x2B2D30));
    private static final Color CODE_BORDER = new JBColor(new Color(0xDCE1E8), new Color(0x3F434A));
    private static final Color BADGE_BG = new JBColor(new Color(0xE6F2FF), new Color(0x243B53));
    private static final Color BADGE_FG = new JBColor(new Color(0x0B5CAD), new Color(0x7CC4FA));
    private static final Color MUTED_FG = new JBColor(new Color(0x5E6673), new Color(0x9AA0A6));

    private DateParamDetailCardRenderer() {
    }

    /**
     * Builds concise HTML for IntelliJ inlay hover tooltip.
     */
    public static @NotNull String buildTooltipHtml(@NotNull AnalysisResult result) {
        return buildCardHtml(result, true);
    }

    /**
     * Opens an interactive popup card anchored to {@code anchorPoint} showing the full derivation,
     * runtime SQL parameter example, risk alerts, and one-click actions.
     */
    public static void showInteractivePopup(@NotNull Project project,
                                            @NotNull Editor editor,
                                            @NotNull SmartPsiElementPointer<XmlText> xmlTextPointer,
                                            @NotNull TextRange rangeInXmlText,
                                            @NotNull SmartPsiElementPointer<XmlTag> statementTagPointer,
                                            @NotNull AnalysisResult result,
                                            @NotNull RelativePoint anchorPoint) {
        if (project.isDisposed() || editor.isDisposed()) {
            return;
        }
        AtomicReference<JBPopup> popupRef = new AtomicReference<>();

        JPanel root = new JPanel(new BorderLayout(0, JBUI.scale(6)));
        root.setBorder(JBUI.Borders.empty(10, 12, 8, 12));

        JEditorPane pane = new JEditorPane();
        pane.setContentType("text/html");
        pane.setEditable(false);
        pane.setOpaque(false);
        pane.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.TRUE);
        pane.setFont(UIUtil.getLabelFont());
        pane.setText(buildCardHtml(result, false));
        pane.setCaretPosition(0);

        // Constrain popup width cleanly while letting height fit content
        int maxWidth = JBUI.scale(520);
        pane.setSize(new Dimension(maxWidth, Short.MAX_VALUE));
        Dimension pref = pane.getPreferredSize();
        pane.setPreferredSize(new Dimension(Math.min(maxWidth, Math.max(JBUI.scale(380), pref.width + JBUI.scale(8))), pref.height));
        root.add(pane, BorderLayout.CENTER);

        JPanel actionBar = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(12), JBUI.scale(2)));
        actionBar.setOpaque(false);
        actionBar.setBorder(JBUI.Borders.customLine(CODE_BORDER, 1, 0, 0, 0));

        if (result.hasIneffectiveJdbcType()) {
            actionBar.add(new ActionLink(
                MybatisXBundle.message("dateParam.popup.action.removeIneffectiveJdbcType"),
                (ActionListener) e -> {
                    closePopup(popupRef);
                    rewritePlaceholder(project, editor, xmlTextPointer, rangeInXmlText, null);
                }
            ));
        } else {
            if (result.canSwitchToDateOnly()) {
                actionBar.add(new ActionLink(
                    MybatisXBundle.message("dateParam.popup.action.switchDateOnly"),
                    (ActionListener) e -> {
                        closePopup(popupRef);
                        rewritePlaceholder(project, editor, xmlTextPointer, rangeInXmlText, "DATE");
                    }
                ));
            }
            if (result.canSwitchToDateTime()) {
                actionBar.add(new ActionLink(
                    MybatisXBundle.message("dateParam.popup.action.switchDateTime"),
                    (ActionListener) e -> {
                        closePopup(popupRef);
                        rewritePlaceholder(project, editor, xmlTextPointer, rangeInXmlText, null);
                    }
                ));
            }
        }

        actionBar.add(new ActionLink(
            MybatisXBundle.message("dateParam.popup.action.previewSql"),
            (ActionListener) e -> {
                closePopup(popupRef);
                ConvertXmlToSqlAction.openConvertDialog(project, statementTagPointer);
            }
        ));

        actionBar.add(new ActionLink(
            MybatisXBundle.message("dateParam.popup.action.openSettings"),
            (ActionListener) e -> {
                closePopup(popupRef);
                ShowSettingsUtil.getInstance().showSettingsDialog(project, SqlHighlightingConfigurable.class);
            }
        ));

        root.add(actionBar, BorderLayout.SOUTH);

        JBPopup popup = JBPopupFactory.getInstance()
            .createComponentPopupBuilder(root, null)
            .setTitle(MybatisXBundle.message("dateParam.popup.title", result.input().variableExpr()))
            .setRequestFocus(true)
            .setFocusable(true)
            .setMovable(true)
            .setCancelOnClickOutside(true)
            .setCancelKeyEnabled(true)
            .createPopup();
        popupRef.set(popup);
        popup.show(anchorPoint);
    }

    private static void closePopup(@NotNull AtomicReference<JBPopup> ref) {
        JBPopup popup = ref.get();
        if (popup != null && !popup.isDisposed()) {
            popup.cancel();
        }
    }

    private static void rewritePlaceholder(@NotNull Project project,
                                           @NotNull Editor editor,
                                           @NotNull SmartPsiElementPointer<XmlText> xmlTextPointer,
                                           @NotNull TextRange rangeInXmlText,
                                           @Nullable String targetJdbcType) {
        if (project.isDisposed() || editor.isDisposed()) {
            return;
        }
        XmlText xmlText = xmlTextPointer.getElement();
        if (xmlText == null || !xmlText.isValid()) {
            return;
        }
        int baseStart = xmlText.getTextRange().getStartOffset();
        int docStart = baseStart + rangeInXmlText.getStartOffset();
        int docEnd = baseStart + rangeInXmlText.getEndOffset();
        Document doc = editor.getDocument();
        if (docStart < 0 || docEnd > doc.getTextLength() || docStart >= docEnd) {
            return;
        }
        String current = doc.getText(new TextRange(docStart, docEnd));
        String updated = targetJdbcType == null
            ? DateParamPlaceholderRewriter.removeJdbcType(current)
            : DateParamPlaceholderRewriter.setJdbcType(current, targetJdbcType);
        if (updated.equals(current)) {
            return;
        }
        String commandName = targetJdbcType == null
            ? MybatisXBundle.message("dateParam.intention.switchDateTime")
            : MybatisXBundle.message("dateParam.intention.switchDateOnly");
        WriteCommandAction.runWriteCommandAction(project, commandName, null, () -> {
            doc.replaceString(docStart, docEnd, updated);
            PsiDocumentManager.getInstance(project).commitDocument(doc);
        });
        DaemonCodeAnalyzer.getInstance(project).restart();
    }

    public static @NotNull String buildCardHtml(@NotNull AnalysisResult result, boolean forTooltip) {
        AnalysisInput in = result.input();
        RuntimeExample ex = result.runtimeExample();

        String badgeBg = toHtmlHex(result.hasWarnings() ? WARN_BG : BADGE_BG);
        String badgeFg = toHtmlHex(result.hasWarnings() ? WARN_FG : BADGE_FG);
        String mutedFg = toHtmlHex(MUTED_FG);
        String codeBg = toHtmlHex(CODE_BG);
        String codeBorder = toHtmlHex(CODE_BORDER);
        String warnBg = toHtmlHex(WARN_BG);
        String warnFg = toHtmlHex(WARN_FG);
        String warnBorder = toHtmlHex(WARN_BORDER);

        String granularityTitle = describeGranularity(result.granularity());
        String javaDesc = formatJavaDescription(in);
        String xmlDesc = formatXmlHandlerDescription(in, result);
        String dbDesc = formatDbColumnDescription(in, result);

        Font labelFont = UIUtil.getLabelFont();
        String fontFamily = labelFont != null ? labelFont.getFamily() : "SansSerif";

        StringBuilder sb = new StringBuilder(1024);
        sb.append("<html><body style='margin:0;padding:0;font-family:")
            .append(escape(fontFamily))
            .append(";'>");

        // Headline badge
        sb.append("<div style='margin-bottom:6px;'>")
            .append("<span style='background-color:").append(badgeBg)
            .append(";color:").append(badgeFg)
            .append(";padding:2px 6px;font-weight:bold;'>")
            .append(escape(granularityTitle))
            .append("</span>")
            .append("</div>");

        // 3-row derivation table
        sb.append("<table cellspacing='2' cellpadding='2' style='width:100%;'>");
        appendRow(sb, MybatisXBundle.message("dateParam.card.row.javaType"), javaDesc, mutedFg);
        appendRow(sb, MybatisXBundle.message("dateParam.card.row.xmlBinding"), xmlDesc, mutedFg);
        appendRow(sb, MybatisXBundle.message("dateParam.card.row.dbColumn"), dbDesc, mutedFg);
        sb.append("</table>");

        // Runtime SQL example block
        sb.append("<div style='margin-top:6px;margin-bottom:3px;font-weight:bold;'>")
            .append(escape(MybatisXBundle.message("dateParam.card.section.example", ex.sampleInput())))
            .append("</div>");
        sb.append("<div style='background-color:").append(codeBg)
            .append(";border:1px solid ").append(codeBorder)
            .append(";padding:6px 8px;font-family:monospace;font-size:95%;'>");
        sb.append("<span style='color:").append(mutedFg).append(";'>==&gt; Preparing: </span>")
            .append(escape(ex.preparingSql())).append("<br/>");
        sb.append("<span style='color:").append(mutedFg).append(";'>==&gt; Parameters: </span><b>")
            .append(escape(ex.parametersLog())).append("</b><br/>");
        sb.append("<span style='color:").append(mutedFg).append(";'>-- ")
            .append(escape(MybatisXBundle.message("dateParam.card.effectiveSql", result.effectiveDialectDisplay())))
            .append(":</span><br/>");
        sb.append("<b>").append(escape(ex.effectiveDbSql())).append("</b>");
        if (ex.effectiveDbNote() != null && !ex.effectiveDbNote().isBlank()) {
            sb.append("<br/><span style='color:").append(warnFg).append(";'>")
                .append(escape(ex.effectiveDbNote())).append("</span>");
        }
        sb.append("</div>");

        // Warnings section
        if (!result.risks().isEmpty()) {
            sb.append("<div style='margin-top:6px;background-color:").append(warnBg)
                .append(";border:1px solid ").append(warnBorder)
                .append(";color:").append(warnFg)
                .append(";padding:5px 8px;'>");
            for (int i = 0; i < result.risks().size(); i++) {
                DateParamRisk risk = result.risks().get(i);
                if (i > 0) {
                    sb.append("<br/>");
                }
                sb.append("&#9888; ").append(escape(risk.message()));
            }
            sb.append("</div>");
        }

        if (forTooltip) {
            sb.append("<div style='margin-top:5px;color:").append(mutedFg).append(";font-size:90%;'>")
                .append(escape(MybatisXBundle.message("dateParam.tooltip.clickHint")))
                .append("</div>");
        }

        sb.append("</body></html>");
        return sb.toString();
    }

    private static void appendRow(@NotNull StringBuilder sb,
                                  @NotNull String label,
                                  @NotNull String value,
                                  @NotNull String mutedFg) {
        sb.append("<tr>")
            .append("<td valign='top' style='white-space:nowrap;color:").append(mutedFg).append(";padding-right:8px;'>")
            .append(escape(label))
            .append("</td>")
            .append("<td valign='top'>")
            .append(escape(value))
            .append("</td>")
            .append("</tr>");
    }

    private static @NotNull String describeGranularity(@NotNull DateParamGranularity granularity) {
        return switch (granularity) {
            case DATE_TIME -> MybatisXBundle.message("dateParam.granularity.full.dateTime");
            case DATE_ONLY -> MybatisXBundle.message("dateParam.granularity.full.dateOnly");
            case TIME_ONLY -> MybatisXBundle.message("dateParam.granularity.full.timeOnly");
            case RAW_STRING -> MybatisXBundle.message("dateParam.granularity.full.rawString");
            case CUSTOM_HANDLER -> MybatisXBundle.message("dateParam.granularity.full.customHandler");
            case UNKNOWN -> MybatisXBundle.message("dateParam.granularity.full.unknown");
        };
    }

    private static @NotNull String formatJavaDescription(@NotNull AnalysisInput in) {
        String type = in.javaTypeFqn() != null ? in.javaTypeFqn() : in.javaTypeAttr();
        if (type == null || type.isBlank()) {
            return MybatisXBundle.message("dateParam.card.javaUnknown");
        }
        if (in.javaOwnerLabel() != null && !in.javaOwnerLabel().isBlank()) {
            return type + " (" + in.javaOwnerLabel() + ")";
        }
        return type;
    }

    private static @NotNull String formatXmlHandlerDescription(@NotNull AnalysisInput in,
                                                               @NotNull AnalysisResult result) {
        String jdbcPart = (in.jdbcType() != null && !in.jdbcType().isBlank())
            ? "jdbcType=" + in.jdbcType()
            : MybatisXBundle.message("dateParam.card.noJdbcType");
        return jdbcPart + " -> " + result.typeHandlerDisplay() + " (" + result.jdbcBindingMethod() + ")";
    }

    private static @NotNull String formatDbColumnDescription(@NotNull AnalysisInput in,
                                                             @NotNull AnalysisResult result) {
        String dialect = result.effectiveDialectDisplay();
        if (!in.dataSourceConnected()) {
            if (in.columnDisplayExpr() != null) {
                return dialect + " · " + in.columnDisplayExpr() + " ("
                    + MybatisXBundle.message("dateParam.card.noDataSource") + ")";
            }
            return dialect + " (" + MybatisXBundle.message("dateParam.card.noDataSource") + ")";
        }
        String colName = in.tableName() != null && in.columnName() != null
            ? in.tableName() + "." + in.columnName()
            : (in.columnDisplayExpr() != null ? in.columnDisplayExpr() : null);
        if (colName == null) {
            return dialect + " (" + MybatisXBundle.message("dateParam.card.columnNotDetected") + ")";
        }
        if (in.columnDataType() != null && !in.columnDataType().isBlank()) {
            return dialect + " · " + colName + " (" + in.columnDataType() + ")";
        }
        return dialect + " · " + colName + " (" + MybatisXBundle.message("dateParam.card.columnTypeUnavailable") + ")";
    }

    private static @NotNull String toHtmlHex(@NotNull Color color) {
        return "#" + ColorUtil.toHex(color);
    }

    private static @NotNull String escape(@NotNull String raw) {
        return StringUtil.escapeXmlEntities(raw);
    }
}
