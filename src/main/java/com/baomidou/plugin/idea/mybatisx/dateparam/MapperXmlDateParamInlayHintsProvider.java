package com.baomidou.plugin.idea.mybatisx.dateparam;

import com.baomidou.plugin.idea.mybatisx.dateparam.DateParamAnalysisEngine.AnalysisResult;
import com.baomidou.plugin.idea.mybatisx.dateparam.MapperXmlDateParamResolver.ResolvedPlaceholder;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.setting.DateParamHintDisplayStyle;
import com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings;
import com.baomidou.plugin.idea.mybatisx.util.DomUtils;
import com.intellij.codeInsight.hints.ChangeListener;
import com.intellij.codeInsight.hints.FactoryInlayHintsCollector;
import com.intellij.codeInsight.hints.ImmediateConfigurable;
import com.intellij.codeInsight.hints.InlayHintsCollector;
import com.intellij.codeInsight.hints.InlayHintsProvider;
import com.intellij.codeInsight.hints.InlayHintsSink;
import com.intellij.codeInsight.hints.NoSettings;
import com.intellij.codeInsight.hints.SettingsKey;
import com.intellij.codeInsight.hints.presentation.InlayPresentation;
import com.intellij.codeInsight.hints.presentation.PresentationFactory;
import com.intellij.lang.Language;
import com.intellij.lang.xml.XMLLanguage;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.SmartPointerManager;
import com.intellij.psi.SmartPsiElementPointer;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlTag;
import com.intellij.psi.xml.XmlText;
import com.intellij.ui.SimpleListCellRenderer;
import com.intellij.ui.awt.RelativePoint;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.Point;
import java.util.List;

/**
 * Inline inlay hints provider rendered right after date/time {@code #{...}} placeholders in
 * MyBatis Mapper XML statements. Shows the effective runtime binding granularity (format pattern,
 * example value, or semantic label — configurable in MyBatisX Settings, defaulting to format pattern),
 * with rich hover tooltips and click-to-inspect derivation cards.
 */
public class MapperXmlDateParamInlayHintsProvider implements InlayHintsProvider<NoSettings> {

    public static final SettingsKey<NoSettings> KEY = new SettingsKey<>("mybatisx.mapper.xml.dateParam.inlay");

    private static final String PREVIEW_XML = """
        <mapper namespace="com.example.ProductTraceMapper">
            <select id="selectLogs">
                SELECT * FROM mrc_asset_tag_log l
                WHERE l.operate_time &gt;= #{startTime}
                  AND l.operate_time &lt;= #{endTime, jdbcType=DATE}
            </select>
        </mapper>
        """;

    @Override
    public @NotNull SettingsKey<NoSettings> getKey() {
        return KEY;
    }

    @Override
    public @NotNull String getName() {
        return MybatisXBundle.message("dateParam.inlay.providerName");
    }

    @Override
    public @Nullable String getPreviewText() {
        return PREVIEW_XML;
    }

    @Override
    public @NotNull NoSettings createSettings() {
        return new NoSettings();
    }

    @Override
    public @NotNull ImmediateConfigurable createConfigurable(@NotNull NoSettings settings) {
        return new ImmediateConfigurable() {
            @Override
            public @NotNull JComponent createComponent(@NotNull ChangeListener listener) {
                JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(6), JBUI.scale(2)));
                JBLabel label = new JBLabel(MybatisXBundle.message("settings.dateParam.displayStyle.label"));
                ComboBox<DateParamHintDisplayStyle> styleCombo = new ComboBox<>(DateParamHintDisplayStyle.values());
                styleCombo.setRenderer(SimpleListCellRenderer.create("", DateParamHintDisplayStyle::getDisplayName));
                styleCombo.setSelectedItem(MybatisXSettings.getInstance().getDateParamHintDisplayStyleOption());
                styleCombo.addActionListener(e -> {
                    Object selected = styleCombo.getSelectedItem();
                    if (selected instanceof DateParamHintDisplayStyle style) {
                        MybatisXSettings.getInstance().setDateParamHintDisplayStyleOption(style);
                        listener.settingsChanged();
                    }
                });
                panel.add(label);
                panel.add(styleCombo);
                return panel;
            }
        };
    }

    @Override
    public boolean isLanguageSupported(@NotNull Language language) {
        return XMLLanguage.INSTANCE.isKindOf(language);
    }

    @Override
    public boolean isVisibleInSettings() {
        return true;
    }

    @Override
    public @Nullable InlayHintsCollector getCollectorFor(@NotNull PsiFile file,
                                                         @NotNull Editor editor,
                                                         @NotNull NoSettings settings,
                                                         @NotNull InlayHintsSink sink) {
        if (!MybatisXSettings.getInstance().isDateParamInlayHintsEnabled()) {
            return null;
        }
        if (!(file instanceof XmlFile) || !DomUtils.isMybatisFile(file)) {
            return null;
        }
        if (DumbService.isDumb(file.getProject())) {
            return null;
        }
        DateParamHintDisplayStyle style = MybatisXSettings.getInstance().getDateParamHintDisplayStyleOption();
        return new Collector(editor, file.getProject(), style);
    }

    private static final class Collector extends FactoryInlayHintsCollector {

        private final Project project;
        private final DateParamHintDisplayStyle displayStyle;

        Collector(@NotNull Editor editor,
                  @NotNull Project project,
                  @NotNull DateParamHintDisplayStyle displayStyle) {
            super(editor);
            this.project = project;
            this.displayStyle = displayStyle;
        }

        @Override
        public boolean collect(@NotNull PsiElement element,
                               @NotNull Editor editor,
                               @NotNull InlayHintsSink sink) {
            if (!(element instanceof XmlText xmlText)) {
                return true;
            }
            if (project.isDisposed() || DumbService.isDumb(project)) {
                return false;
            }
            if (!xmlText.isValid()) {
                return true;
            }
            List<ResolvedPlaceholder> items = MapperXmlDateParamResolver.resolveInXmlText(xmlText);
            if (items.isEmpty()) {
                return true;
            }

            PresentationFactory factory = getFactory();
            SmartPointerManager pointerManager = SmartPointerManager.getInstance(project);
            SmartPsiElementPointer<XmlText> xmlTextPointer = pointerManager.createSmartPsiElementPointer(xmlText);

            for (ResolvedPlaceholder item : items) {
                AnalysisResult analysis = item.analysis();
                String label = analysis.formatInlayLabel(displayStyle);
                String tooltipHtml = DateParamDetailCardRenderer.buildTooltipHtml(analysis);

                SmartPsiElementPointer<XmlTag> tagPointer =
                    pointerManager.createSmartPsiElementPointer(item.statementTag());
                TextRange rangeInXmlText = item.rangeInXmlText();

                InlayPresentation pill = factory.roundWithBackground(factory.smallText(label));
                InlayPresentation clickable = factory.referenceOnHover(pill, (event, translated) -> {
                    if (!SwingUtilities.isLeftMouseButton(event) || project.isDisposed() || editor.isDisposed()) {
                        return;
                    }
                    Point screenPoint = event.getPoint();
                    Component comp = event.getComponent() != null ? event.getComponent() : editor.getContentComponent();
                    RelativePoint anchor = new RelativePoint(comp, new Point(screenPoint.x, screenPoint.y + JBUI.scale(14)));
                    DateParamDetailCardRenderer.showInteractivePopup(
                        project,
                        editor,
                        xmlTextPointer,
                        rangeInXmlText,
                        tagPointer,
                        analysis,
                        anchor
                    );
                });
                InlayPresentation withTooltip = factory.withTooltip(tooltipHtml, clickable);
                InlayPresentation padded = factory.inset(withTooltip, JBUI.scale(4), 0, 0, 0);

                int offset = item.rangeInFile().getEndOffset();
                sink.addInlineElement(offset, true, padded, false);
            }
            return true;
        }
    }
}
