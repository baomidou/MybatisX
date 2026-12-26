package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.ui.HelpTutorialButton;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.ui.SimpleListCellRenderer;
import com.intellij.ui.TitledSeparator;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBRadioButton;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;

import javax.swing.ButtonGroup;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JTextField;
import java.awt.FlowLayout;
import java.util.List;

/**
 * Root general settings panel for {@code Settings -> Tools -> MybatisX},
 * clearly partitioned into three domain sections:
 * <ol>
 *   <li>General &amp; Appearance (Interface Language, Mapper Icon)</li>
 *   <li>New Mapper Pattern Keywords (Insert / Delete / Update / Select)</li>
 *   <li>SmartJPA Completion &amp; Generation (Force Find Field, JPA Optional Mode)</li>
 * </ol>
 *
 * @author yanglin
 */
public class MybatisSettingForm {

    public JTextField insertPatternTextField;
    public JTextField deletePatternTextField;
    public JTextField updatePatternTextField;
    public JTextField selectPatternTextField;
    public JPanel mainPanel;

    public JRadioButton defaultRadioButton;
    public JRadioButton birdRadioButton;
    public JRadioButton yesRadioButton;
    public JRadioButton noRadioButton;
    public JRadioButton jpaOptionalOnRadioButton;
    public JRadioButton jpaOptionalOffRadioButton;

    public JLabel patternsHintLabel;
    public JLabel insertLabel;
    public JLabel deleteLabel;
    public JLabel updateLabel;
    public JLabel selectLabel;
    public JLabel mapperIconLabel;
    public JLabel forceFindFieldLabel;
    public JLabel jpaOptionalLabel;
    public JLabel languageLabel;
    public JComboBox<PluginLanguage> languageComboBox;

    public final TitledSeparator generalSeparator = new TitledSeparator();
    public final TitledSeparator patternsSeparator = new TitledSeparator();
    public final TitledSeparator smartJpaSeparator = new TitledSeparator();

    private final HelpTutorialButton patternsHelpButton =
        new HelpTutorialButton("tutorial.mybatis.patterns.title", "tutorial.mybatis.patterns.body");
    private final HelpTutorialButton mapperIconHelpButton =
        new HelpTutorialButton("tutorial.mybatis.mapperIcon.title", "tutorial.mybatis.mapperIcon.body");
    private final HelpTutorialButton forceFindFieldHelpButton =
        new HelpTutorialButton("tutorial.mybatis.forceFindField.title", "tutorial.mybatis.forceFindField.body");
    private final HelpTutorialButton jpaOptionalHelpButton =
        new HelpTutorialButton("tutorial.mybatis.jpaOptional.title", "tutorial.mybatis.jpaOptional.body");
    private final List<HelpTutorialButton> helpButtons = List.of(
        patternsHelpButton, mapperIconHelpButton, forceFindFieldHelpButton, jpaOptionalHelpButton
    );

    private PluginLanguage displayLanguage = PluginLanguage.FOLLOW_IDE;
    private boolean updatingUi;

    public MybatisSettingForm() {
        languageLabel = new JBLabel();
        languageComboBox = new ComboBox<>();
        mapperIconLabel = new JBLabel();
        defaultRadioButton = new JBRadioButton();
        birdRadioButton = new JBRadioButton();

        patternsHintLabel = new JBLabel();
        patternsHintLabel.setFont(JBUI.Fonts.smallFont());
        patternsHintLabel.setForeground(UIUtil.getContextHelpForeground());
        insertLabel = new JBLabel();
        insertPatternTextField = new JBTextField();
        deleteLabel = new JBLabel();
        deletePatternTextField = new JBTextField();
        updateLabel = new JBLabel();
        updatePatternTextField = new JBTextField();
        selectLabel = new JBLabel();
        selectPatternTextField = new JBTextField();

        forceFindFieldLabel = new JBLabel();
        yesRadioButton = new JBRadioButton();
        noRadioButton = new JBRadioButton();
        jpaOptionalLabel = new JBLabel();
        jpaOptionalOnRadioButton = new JBRadioButton();
        jpaOptionalOffRadioButton = new JBRadioButton();
        jpaOptionalOffRadioButton.setSelected(true);

        ButtonGroup mapperIconGroup = new ButtonGroup();
        mapperIconGroup.add(defaultRadioButton);
        mapperIconGroup.add(birdRadioButton);

        ButtonGroup forceFindFieldGroup = new ButtonGroup();
        forceFindFieldGroup.add(yesRadioButton);
        forceFindFieldGroup.add(noRadioButton);

        ButtonGroup jpaOptionalGroup = new ButtonGroup();
        jpaOptionalGroup.add(jpaOptionalOnRadioButton);
        jpaOptionalGroup.add(jpaOptionalOffRadioButton);

        initLanguageComboBox();

        mainPanel = FormBuilder.createFormBuilder()
            .addComponent(generalSeparator)
            .addLabeledComponent(languageLabel, languageComboBox)
            .addLabeledComponent(
                HelpTutorialButton.wrap(mapperIconLabel, mapperIconHelpButton),
                radioRow(defaultRadioButton, birdRadioButton)
            )
            .addVerticalGap(8)
            .addComponent(patternsSeparator)
            .addComponent(HelpTutorialButton.wrap(patternsHintLabel, patternsHelpButton))
            .addLabeledComponent(insertLabel, insertPatternTextField)
            .addLabeledComponent(deleteLabel, deletePatternTextField)
            .addLabeledComponent(updateLabel, updatePatternTextField)
            .addLabeledComponent(selectLabel, selectPatternTextField)
            .addVerticalGap(8)
            .addComponent(smartJpaSeparator)
            .addLabeledComponent(
                HelpTutorialButton.wrap(forceFindFieldLabel, forceFindFieldHelpButton),
                radioRow(yesRadioButton, noRadioButton)
            )
            .addLabeledComponent(
                HelpTutorialButton.wrap(jpaOptionalLabel, jpaOptionalHelpButton),
                radioRow(jpaOptionalOnRadioButton, jpaOptionalOffRadioButton)
            )
            .addComponentFillVertically(new JPanel(), 0)
            .getPanel();
        mainPanel.setBorder(JBUI.Borders.empty(6, 10));

        applyTexts(MybatisXBundle.getConfiguredLanguage());
    }

    private static JPanel radioRow(JRadioButton first, JRadioButton second) {
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(12), 0));
        row.setOpaque(false);
        row.add(first);
        row.add(second);
        return row;
    }

    private void initLanguageComboBox() {
        DefaultComboBoxModel<PluginLanguage> model = new DefaultComboBoxModel<>(PluginLanguage.values());
        languageComboBox.setModel(model);
        languageComboBox.setRenderer(SimpleListCellRenderer.create("", this::formatLanguageOption));
        languageComboBox.addActionListener(e -> {
            if (!updatingUi) {
                applyTexts(getSelectedLanguage());
            }
        });
    }

    private String formatLanguageOption(PluginLanguage option) {
        PluginLanguage target = option == null ? PluginLanguage.FOLLOW_IDE : option;
        return switch (target) {
            case FOLLOW_IDE -> MybatisXBundle.message(displayLanguage, "language.followIde");
            case ENGLISH -> MybatisXBundle.message(displayLanguage, "language.english");
            case CHINESE -> MybatisXBundle.message(displayLanguage, "language.chinese");
        };
    }

    public PluginLanguage getSelectedLanguage() {
        Object item = languageComboBox.getSelectedItem();
        return item instanceof PluginLanguage lang ? lang : PluginLanguage.FOLLOW_IDE;
    }

    public void setSelectedLanguage(PluginLanguage language) {
        updatingUi = true;
        try {
            languageComboBox.setSelectedItem(language == null ? PluginLanguage.FOLLOW_IDE : language);
        } finally {
            updatingUi = false;
        }
    }

    public void applyTexts(PluginLanguage language) {
        this.displayLanguage = language == null ? PluginLanguage.FOLLOW_IDE : language;
        generalSeparator.setText(MybatisXBundle.message(displayLanguage, "settings.mybatisx.section.general"));
        patternsSeparator.setText(MybatisXBundle.message(displayLanguage, "settings.mybatisx.borderTitle"));
        smartJpaSeparator.setText(MybatisXBundle.message(displayLanguage, "settings.mybatisx.section.smartJpa"));
        patternsHintLabel.setText(MybatisXBundle.message(displayLanguage, "settings.mybatisx.patternsHint"));
        insertLabel.setText(MybatisXBundle.message(displayLanguage, "settings.mybatisx.insert"));
        deleteLabel.setText(MybatisXBundle.message(displayLanguage, "settings.mybatisx.delete"));
        updateLabel.setText(MybatisXBundle.message(displayLanguage, "settings.mybatisx.update"));
        selectLabel.setText(MybatisXBundle.message(displayLanguage, "settings.mybatisx.select"));
        mapperIconLabel.setText(MybatisXBundle.message(displayLanguage, "settings.mybatisx.mapperIcon"));
        defaultRadioButton.setText(MybatisXBundle.message(displayLanguage, "settings.mybatisx.mapperIcon.default"));
        birdRadioButton.setText(MybatisXBundle.message(displayLanguage, "settings.mybatisx.mapperIcon.bird"));
        forceFindFieldLabel.setText(MybatisXBundle.message(displayLanguage, "settings.mybatisx.forceFindField"));
        yesRadioButton.setText(MybatisXBundle.message(displayLanguage, "settings.mybatisx.yes"));
        noRadioButton.setText(MybatisXBundle.message(displayLanguage, "settings.mybatisx.no"));
        jpaOptionalLabel.setText(MybatisXBundle.message(displayLanguage, "settings.mybatisx.jpaOptionalMode"));
        jpaOptionalOnRadioButton.setText(MybatisXBundle.message(displayLanguage, "settings.mybatisx.jpaOptionalMode.on"));
        jpaOptionalOffRadioButton.setText(MybatisXBundle.message(displayLanguage, "settings.mybatisx.jpaOptionalMode.off"));
        languageLabel.setText(MybatisXBundle.message(displayLanguage, "language.label"));
        for (HelpTutorialButton helpButton : helpButtons) {
            helpButton.applyTexts(displayLanguage);
        }
        languageComboBox.repaint();
        mainPanel.revalidate();
        mainPanel.repaint();
    }
}
