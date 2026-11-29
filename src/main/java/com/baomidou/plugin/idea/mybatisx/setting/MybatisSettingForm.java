package com.baomidou.plugin.idea.mybatisx.setting;

import javax.swing.*;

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
    public JCheckBox sqlFormatterCheckBox;
    public JButton configureSqlFormatterButton;
    public JCheckBox showFormatSqlMenuCheckBox;
    public JRadioButton beforeJdk17RadioButton;
    public JRadioButton jdk17PlusRadioButton;

}
