package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.generate.setting.TemplateSettingsConfigurable;
import com.baomidou.plugin.idea.mybatisx.generate.typemapping.TypeMappingSettingsConfigurable;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.options.SearchableConfigurable;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.*;
import java.util.Objects;

/**
 * The type Mybatis configurable.
 *
 * @author yanglin
 */
public class MybatisConfigurable implements SearchableConfigurable, Configurable.Composite {

    private final MybatisXSettings mybatisXSettings;

    private MybatisSettingForm mybatisSettingForm;
    private Configurable[] childConfigurables;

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
        return MybatisXBundle.message("settings.mybatisx.displayName");
    }

    @Override
    public Configurable @NotNull [] getConfigurables() {
        if (childConfigurables == null) {
            childConfigurables = new Configurable[]{
                new SqlFormatterConfigurable(),
                new TemplateSettingsConfigurable(),
                new TypeMappingSettingsConfigurable()
            };
        }
        return childConfigurables;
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
        }
        return mybatisSettingForm.mainPanel;
    }

    @Override
    public boolean isModified() {
        if (mybatisSettingForm == null) {
            return false;
        }
        return !mybatisXSettings.getInsertGenerator().equals(mybatisSettingForm.insertPatternTextField.getText())
            || !mybatisXSettings.getDeleteGenerator().equals(mybatisSettingForm.deletePatternTextField.getText())
            || !mybatisXSettings.getUpdateGenerator().equals(mybatisSettingForm.updatePatternTextField.getText())
            || !mybatisXSettings.getSelectGenerator().equals(mybatisSettingForm.selectPatternTextField.getText())
            || (mybatisSettingForm.defaultRadioButton.isSelected() ?
            MybatisXSettings.MapperIcon.BIRD.name().equals(mybatisXSettings.getMapperIcon())
            : MybatisXSettings.MapperIcon.DEFAULT.name().equals(mybatisXSettings.getMapperIcon()))
            || (mybatisSettingForm.yesRadioButton.isSelected() != mybatisXSettings.getForceFindField())
            || (mybatisSettingForm.jdk17PlusRadioButton.isSelected() != mybatisXSettings.isUseJdk17TextBlock())
            || (mybatisSettingForm.jpaOptionalOnRadioButton.isSelected() != mybatisXSettings.isJpaOptionalMode())
            || !Objects.equals(mybatisXSettings.getLanguageOption(), mybatisSettingForm.getSelectedLanguage());
    }

    @Override
    public void apply() {
        if (mybatisSettingForm == null) {
            return;
        }
        mybatisXSettings.setInsertGenerator(mybatisSettingForm.insertPatternTextField.getText());
        mybatisXSettings.setDeleteGenerator(mybatisSettingForm.deletePatternTextField.getText());
        mybatisXSettings.setUpdateGenerator(mybatisSettingForm.updatePatternTextField.getText());
        mybatisXSettings.setSelectGenerator(mybatisSettingForm.selectPatternTextField.getText());

        String mapperIcon = mybatisSettingForm.defaultRadioButton.isSelected() ?
            MybatisXSettings.MapperIcon.DEFAULT.name() :
            MybatisXSettings.MapperIcon.BIRD.name();
        mybatisXSettings.setMapperIcon(mapperIcon);
        mybatisXSettings.setForceFindField(mybatisSettingForm.yesRadioButton.isSelected());
        mybatisXSettings.setUseJdk17TextBlock(mybatisSettingForm.jdk17PlusRadioButton.isSelected());
        mybatisXSettings.setJpaOptionalMode(mybatisSettingForm.jpaOptionalOnRadioButton.isSelected());
        PluginLanguage selectedLanguage = mybatisSettingForm.getSelectedLanguage();
        mybatisXSettings.setLanguageOption(selectedLanguage);
        mybatisSettingForm.applyTexts(selectedLanguage);
    }

    @Override
    public void reset() {
        if (mybatisSettingForm == null) {
            return;
        }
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
        boolean useJdk17TextBlock = mybatisXSettings.isUseJdk17TextBlock();
        mybatisSettingForm.jdk17PlusRadioButton.setSelected(useJdk17TextBlock);
        mybatisSettingForm.beforeJdk17RadioButton.setSelected(!useJdk17TextBlock);
        boolean jpaOptionalMode = mybatisXSettings.isJpaOptionalMode();
        mybatisSettingForm.jpaOptionalOnRadioButton.setSelected(jpaOptionalMode);
        mybatisSettingForm.jpaOptionalOffRadioButton.setSelected(!jpaOptionalMode);
        PluginLanguage savedLanguage = mybatisXSettings.getLanguageOption();
        mybatisSettingForm.setSelectedLanguage(savedLanguage);
        mybatisSettingForm.applyTexts(savedLanguage);
    }

    @Override
    public void disposeUIResources() {
        mybatisSettingForm = null;
    }

}
