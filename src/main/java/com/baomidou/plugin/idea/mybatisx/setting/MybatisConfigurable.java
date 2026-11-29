package com.baomidou.plugin.idea.mybatisx.setting;

import com.intellij.ide.DataManager;
import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.options.SearchableConfigurable;
import com.intellij.openapi.options.ex.Settings;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.*;

/**
 * The type Mybatis configurable.
 *
 * @author yanglin
 */
public class MybatisConfigurable implements SearchableConfigurable {

    private final MybatisXSettings mybatisXSettings;

    private MybatisSettingForm mybatisSettingForm;

    /**
     * Instantiates a new Mybatis configurable.
     */
    public MybatisConfigurable() {
        mybatisXSettings = MybatisXSettings.getInstance();
    }

    @NotNull
    @Override
    public String getId() {
        return "MybatisX";
    }

    @Override
    public Runnable enableSearch(String option) {
        return null;
    }

    @Nls
    @Override
    public String getDisplayName() {
        return getId();
    }

    @Nullable
    @Override
    public String getHelpTopic() {
        return getId();
    }

    @Nullable
    @Override
    public JComponent createComponent() {
        if (null == mybatisSettingForm) {
            this.mybatisSettingForm = new MybatisSettingForm();
            this.mybatisSettingForm.sqlFormatterCheckBox.addActionListener(e -> updateSqlFormatterLinkVisibility());
            this.mybatisSettingForm.configureSqlFormatterButton.addActionListener(e -> openSqlFormatterSettings());
        }
        return mybatisSettingForm.mainPanel;
    }

    private void updateSqlFormatterLinkVisibility() {
        if (mybatisSettingForm != null && mybatisSettingForm.configureSqlFormatterButton != null) {
            mybatisSettingForm.configureSqlFormatterButton.setVisible(mybatisSettingForm.sqlFormatterCheckBox.isSelected());
        }
    }

    private void openSqlFormatterSettings() {
        if (mybatisSettingForm == null || mybatisSettingForm.mainPanel == null) {
            return;
        }
        mybatisXSettings.setShowSqlFormatterOptions(mybatisSettingForm.sqlFormatterCheckBox.isSelected());
        Settings settings = Settings.KEY.getData(DataManager.getInstance().getDataContext(mybatisSettingForm.mainPanel));
        if (settings != null) {
            Configurable target = settings.find("mybatisx.sqlFormatter");
            if (target != null) {
                settings.select(target);
            }
        }
    }

    @Override
    public boolean isModified() {
        return !mybatisXSettings.getInsertGenerator().equals(mybatisSettingForm.insertPatternTextField.getText())
            || !mybatisXSettings.getDeleteGenerator().equals(mybatisSettingForm.deletePatternTextField.getText())
            || !mybatisXSettings.getUpdateGenerator().equals(mybatisSettingForm.updatePatternTextField.getText())
            || !mybatisXSettings.getSelectGenerator().equals(mybatisSettingForm.selectPatternTextField.getText())
            || (mybatisSettingForm.defaultRadioButton.isSelected() ?
            MybatisXSettings.MapperIcon.BIRD.name().equals(mybatisXSettings.getMapperIcon())
            : MybatisXSettings.MapperIcon.DEFAULT.name().equals(mybatisXSettings.getMapperIcon()))
            || (mybatisSettingForm.yesRadioButton.isSelected() != mybatisXSettings.getForceFindField())
            || (mybatisSettingForm.sqlFormatterCheckBox.isSelected() != mybatisXSettings.isShowSqlFormatterOptions())
            || (mybatisSettingForm.showFormatSqlMenuCheckBox.isSelected() != mybatisXSettings.isShowFormatSqlAction())
            || (mybatisSettingForm.jdk17PlusRadioButton.isSelected() != mybatisXSettings.isUseJdk17TextBlock());
    }

    @Override
    public void apply() {
        mybatisXSettings.setInsertGenerator(mybatisSettingForm.insertPatternTextField.getText());
        mybatisXSettings.setDeleteGenerator(mybatisSettingForm.deletePatternTextField.getText());
        mybatisXSettings.setUpdateGenerator(mybatisSettingForm.updatePatternTextField.getText());
        mybatisXSettings.setSelectGenerator(mybatisSettingForm.selectPatternTextField.getText());

        String mapperIcon = mybatisSettingForm.defaultRadioButton.isSelected() ?
            MybatisXSettings.MapperIcon.DEFAULT.name() :
            MybatisXSettings.MapperIcon.BIRD.name();
        mybatisXSettings.setMapperIcon(mapperIcon);
        mybatisXSettings.setForceFindField(mybatisSettingForm.yesRadioButton.isSelected());
        mybatisXSettings.setShowSqlFormatterOptions(mybatisSettingForm.sqlFormatterCheckBox.isSelected());
        mybatisXSettings.setShowFormatSqlAction(mybatisSettingForm.showFormatSqlMenuCheckBox.isSelected());
        mybatisXSettings.setUseJdk17TextBlock(mybatisSettingForm.jdk17PlusRadioButton.isSelected());
    }

    @Override
    public void reset() {
        mybatisSettingForm.insertPatternTextField.setText(mybatisXSettings.getInsertGenerator());
        mybatisSettingForm.deletePatternTextField.setText(mybatisXSettings.getDeleteGenerator());
        mybatisSettingForm.updatePatternTextField.setText(mybatisXSettings.getUpdateGenerator());
        mybatisSettingForm.selectPatternTextField.setText(mybatisXSettings.getSelectGenerator());

        JRadioButton jRadioButton = mybatisSettingForm.birdRadioButton;
        if (MybatisXSettings.MapperIcon.DEFAULT.name().equals(mybatisXSettings.getMapperIcon())) {
            jRadioButton = mybatisSettingForm.defaultRadioButton;
        }
        jRadioButton.setSelected(true);
        mybatisSettingForm.yesRadioButton.setSelected(mybatisXSettings.getForceFindField());
        mybatisSettingForm.noRadioButton.setSelected(!mybatisXSettings.getForceFindField());
        mybatisSettingForm.sqlFormatterCheckBox.setSelected(mybatisXSettings.isShowSqlFormatterOptions());
        mybatisSettingForm.showFormatSqlMenuCheckBox.setSelected(mybatisXSettings.isShowFormatSqlAction());
        boolean useJdk17TextBlock = mybatisXSettings.isUseJdk17TextBlock();
        mybatisSettingForm.jdk17PlusRadioButton.setSelected(useJdk17TextBlock);
        mybatisSettingForm.beforeJdk17RadioButton.setSelected(!useJdk17TextBlock);
        updateSqlFormatterLinkVisibility();
    }

    @Override
    public void disposeUIResources() {
        mybatisSettingForm.mainPanel = null;
    }

}
