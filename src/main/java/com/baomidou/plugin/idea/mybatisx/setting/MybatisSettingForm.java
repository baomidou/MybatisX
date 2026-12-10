package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.ui.HelpTutorialButton;
import com.intellij.ui.SimpleListCellRenderer;

import javax.swing.*;
import javax.swing.border.TitledBorder;
import java.util.List;

/**
 * The type Mybatis setting form.
 *
 * @author yanglin
 */
public class MybatisSettingForm {

    /**
     * The Insert pattern text field.
     */
    public JTextField insertPatternTextField;

    /**
     * The Delete pattern text field.
     */
    public JTextField deletePatternTextField;

    /**
     * The Update pattern text field.
     */
    public JTextField updatePatternTextField;

    /**
     * The Select pattern text field.
     */
    public JTextField selectPatternTextField;

    /**
     * The Main panel.
     */
    public JPanel mainPanel;

    /**
     * default icon
     */
    public JRadioButton defaultRadioButton;
    /**
     * Bird Icon
     */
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
        attachHelpButtons();
        initLanguageComboBox();
        applyTexts(MybatisXBundle.getConfiguredLanguage());
    }

    private void attachHelpButtons() {
        HelpTutorialButton.attachNextTo(patternsHintLabel, patternsHelpButton);
        HelpTutorialButton.attachNextTo(mapperIconLabel, mapperIconHelpButton);
        HelpTutorialButton.attachNextTo(forceFindFieldLabel, forceFindFieldHelpButton);
        HelpTutorialButton.attachNextTo(jpaOptionalLabel, jpaOptionalHelpButton);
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
        if (mainPanel.getBorder() instanceof TitledBorder titledBorder) {
            titledBorder.setTitle(MybatisXBundle.message(displayLanguage, "settings.mybatisx.borderTitle"));
        }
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
