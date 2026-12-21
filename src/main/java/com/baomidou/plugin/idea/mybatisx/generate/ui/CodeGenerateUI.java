package com.baomidou.plugin.idea.mybatisx.generate.ui;

import org.jetbrains.annotations.NotNull;
import com.baomidou.plugin.idea.mybatisx.generate.dto.ConfigSetting;
import com.baomidou.plugin.idea.mybatisx.generate.dto.DomainInfo;
import com.baomidou.plugin.idea.mybatisx.generate.dto.GenerateConfig;
import com.baomidou.plugin.idea.mybatisx.generate.dto.ModuleInfoGo;
import com.baomidou.plugin.idea.mybatisx.generate.dto.TemplateAnnotationType;
import com.baomidou.plugin.idea.mybatisx.generate.dto.TemplateSettingDTO;
import com.baomidou.plugin.idea.mybatisx.generate.typemapping.TypeMappingCatalog;
import com.baomidou.plugin.idea.mybatisx.generate.typemapping.TypeMappingOption;
import com.baomidou.plugin.idea.mybatisx.generate.typemapping.TypeMappingSelection;
import com.baomidou.plugin.idea.mybatisx.generate.util.DomainPlaceHolder;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.ui.HelpTutorialButton;
import com.baomidou.plugin.idea.mybatisx.util.CollectionUtils;
import com.baomidou.plugin.idea.mybatisx.util.StringUtils;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.ActionToolbarPosition;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.module.ModuleManager;
import com.intellij.openapi.module.ModuleUtilCore;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ModuleRootManager;
import com.intellij.openapi.roots.ui.configuration.ChooseModulesDialog;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.ui.AnActionButton;
import com.intellij.ui.ToolbarDecorator;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.table.TableView;
import com.intellij.uiDesigner.core.GridConstraints;
import com.intellij.util.PlatformIcons;
import com.intellij.util.ui.ColumnInfo;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.ListTableModel;
import com.intellij.util.ui.UIUtil;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.*;
import javax.swing.event.CellEditorListener;
import javax.swing.event.ChangeEvent;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableCellEditor;
import javax.swing.table.TableCellRenderer;
import java.awt.*;
import java.awt.event.ItemEvent;
import java.awt.event.ItemListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

@Slf4j
public class CodeGenerateUI {
    public static final String DOMAIN = "domain";
    final ListTableModel<ModuleInfoGo> model = new ListTableModel<>(
        new MyBaitsXModuleInfo("config name", MybatisXBundle.message("generator.codeGenerate.column.configName"), false),
        new MyBaitsXModuleInfo("module path", MybatisXBundle.message("generator.codeGenerate.column.modulePath"), true, true),
        new MyBaitsXModuleInfo("base path", MybatisXBundle.message("generator.codeGenerate.column.basePath"), true),
        new MyBaitsXModuleInfo("package name", MybatisXBundle.message("generator.codeGenerate.column.packageName"), true)
    );
    private final ButtonGroup templateButtonGroup = new ButtonGroup();
    @Getter
    private JPanel rootPanel;
    private JCheckBox commentCheckBox;
    private JCheckBox lombokCheckBox;
    private JCheckBox actualColumnCheckBox;
    private JCheckBox JSR310DateAPICheckBox;
    private JCheckBox useActualColumnAnnotationInjectCheckBox;
    private JCheckBox toStringHashCodeEqualsCheckBox;
    private JPanel containingPanel;
    private JRadioButton JPARadioButton;
    private JRadioButton mybatisPlus3RadioButton;
    private JRadioButton mybatisPlus2RadioButton;
    private JRadioButton noneRadioButton;
    private JPanel templateExtraPanel;
    private JPanel templateExtraRadiosPanel;
    private JCheckBox needsModelCheckBox;
    private JCheckBox serializableCheckBox;
    private JCheckBox needJdbcTypeCheckBox;
    private JComboBox<TypeMappingOption> typeMappingComboBox;
    private JLabel optionsLabel;
    private JLabel annotationLabel;
    private JLabel typeMappingLabel;
    private JLabel templateLabel;
    private Project project;
    private DomainInfo domainInfo;
    private String selectedTemplateName;
    private boolean refresh = false;
    private boolean initRadioTemplates = false;
    private boolean updatingTemplateSelection = false;
    private GenerateConfig currentGenerateConfig;
    private String currentDefaultsTemplatesName;
    private Map<String, ConfigSetting> currentTemplateSettingMap;
    private final JBLabel domainTemplateNoticeLabel = new JBLabel();
    private final Map<TemplateAnnotationType, JRadioButton> annotationButtons = new EnumMap<>(TemplateAnnotationType.class);
    private final HelpTutorialButton annotationHelpButton =
        new HelpTutorialButton("tutorial.generator.annotation.title", "tutorial.generator.annotation.body");
    private final HelpTutorialButton optionsHelpButton =
        new HelpTutorialButton("tutorial.generator.options.title", "tutorial.generator.options.body");
    private final HelpTutorialButton templateHelpButton =
        new HelpTutorialButton("tutorial.generator.template.title", "tutorial.generator.template.body");

    public CodeGenerateUI() {
        annotationButtons.put(TemplateAnnotationType.NONE, noneRadioButton);
        annotationButtons.put(TemplateAnnotationType.MYBATIS_PLUS3, mybatisPlus3RadioButton);
        annotationButtons.put(TemplateAnnotationType.MYBATIS_PLUS2, mybatisPlus2RadioButton);
        annotationButtons.put(TemplateAnnotationType.JPA, JPARadioButton);

        HelpTutorialButton.attachNextTo(annotationLabel, annotationHelpButton);
        HelpTutorialButton.attachNextTo(optionsLabel, optionsHelpButton);
        HelpTutorialButton.attachNextTo(templateLabel, templateHelpButton);

        domainTemplateNoticeLabel.setIcon(AllIcons.General.Information);
        domainTemplateNoticeLabel.setForeground(UIUtil.getContextHelpForeground());
        domainTemplateNoticeLabel.setBorder(JBUI.Borders.empty(2, 0));
        domainTemplateNoticeLabel.setVisible(false);
        applyTexts();
    }

    private void applyTexts() {
        annotationLabel.setText(MybatisXBundle.message("generator.codeGenerate.annotation"));
        noneRadioButton.setText(MybatisXBundle.message("generator.codeGenerate.annotation.none"));
        mybatisPlus3RadioButton.setText(MybatisXBundle.message("generator.codeGenerate.annotation.mybatisPlus3"));
        mybatisPlus2RadioButton.setText(MybatisXBundle.message("generator.codeGenerate.annotation.mybatisPlus2"));
        JPARadioButton.setText(MybatisXBundle.message("generator.codeGenerate.annotation.jpa"));

        optionsLabel.setText(MybatisXBundle.message("generator.codeGenerate.options"));
        commentCheckBox.setText(MybatisXBundle.message("generator.codeGenerate.option.comment"));
        toStringHashCodeEqualsCheckBox.setText(MybatisXBundle.message("generator.codeGenerate.option.toStringHashCodeEquals"));
        lombokCheckBox.setText(MybatisXBundle.message("generator.codeGenerate.option.lombok"));
        actualColumnCheckBox.setText(MybatisXBundle.message("generator.codeGenerate.option.actualColumn"));
        useActualColumnAnnotationInjectCheckBox.setText(MybatisXBundle.message("generator.codeGenerate.option.actualColumnAnnotation"));
        JSR310DateAPICheckBox.setText(MybatisXBundle.message("generator.codeGenerate.option.jsr310"));
        needsModelCheckBox.setText(MybatisXBundle.message("generator.codeGenerate.option.model"));
        serializableCheckBox.setText(MybatisXBundle.message("generator.codeGenerate.option.serializable"));
        needJdbcTypeCheckBox.setText(MybatisXBundle.message("generator.codeGenerate.option.jdbcType"));

        typeMappingLabel.setText(MybatisXBundle.message("generator.codeGenerate.typeMapping"));
        templateLabel.setText(MybatisXBundle.message("generator.codeGenerate.template"));
        domainTemplateNoticeLabel.setText(MybatisXBundle.message("generator.codeGenerate.notice.customDomainTemplate"));
        annotationHelpButton.applyTexts();
        optionsHelpButton.applyTexts();
        templateHelpButton.applyTexts();
    }

    public void fillData(Project project,
                         GenerateConfig generateConfig,
                         DomainInfo domainInfo,
                         String defaultsTemplatesName,
                         Map<String, ConfigSetting> templateSettingMap) {
        fillData(project, generateConfig, domainInfo, defaultsTemplatesName, templateSettingMap, null);
    }

    public void fillData(Project project,
                         GenerateConfig generateConfig,
                         DomainInfo domainInfo,
                         String defaultsTemplatesName,
                         Map<String, ConfigSetting> templateSettingMap,
                         @Nullable String databaseType) {
        this.project = project;
        this.domainInfo = domainInfo;

        selectAnnotation(generateConfig.getAnnotationType());
        commentCheckBox.setSelected(generateConfig.isNeedsComment());
        if (generateConfig.isNeedsModel() != null) {
            needsModelCheckBox.setSelected(generateConfig.isNeedsModel());
        }
        serializableCheckBox.setSelected(generateConfig.isNeedSerializable());
        needJdbcTypeCheckBox.setSelected(generateConfig.isNeedJdbcType());
        toStringHashCodeEqualsCheckBox.setSelected(generateConfig.isNeedToStringHashcodeEquals());
        lombokCheckBox.setSelected(generateConfig.isUseLombokPlugin());
        actualColumnCheckBox.setSelected(generateConfig.isUseActualColumns());
        JSR310DateAPICheckBox.setSelected(generateConfig.isJsr310Support());
        useActualColumnAnnotationInjectCheckBox.setSelected(generateConfig.isUseActualColumnAnnotationInject());

        fillTypeMapping(generateConfig.getTypeMapping(), databaseType);
        initTemplates(generateConfig, defaultsTemplatesName, templateSettingMap);
    }

    private void selectDefaultTemplateRadio(List<TemplateSettingDTO> list, String templatesName) {
        String targetName = templatesName;
        if (StringUtils.isEmpty(targetName)) {
            Enumeration<AbstractButton> elements = templateButtonGroup.getElements();
            if (elements.hasMoreElements()) {
                targetName = elements.nextElement().getText();
            }
        }
        if (targetName == null) {
            return;
        }
        updatingTemplateSelection = true;
        try {
            Enumeration<AbstractButton> elements = templateButtonGroup.getElements();
            while (elements.hasMoreElements()) {
                AbstractButton button = elements.nextElement();
                if (targetName.equals(button.getText())) {
                    button.setSelected(true);
                    break;
                }
            }
        } finally {
            updatingTemplateSelection = false;
        }
        initSelectedModuleTable(list, domainInfo.getModulePath());
    }

    private void initTemplates(GenerateConfig generateConfig,
                               String defaultsTemplatesName,
                               Map<String, ConfigSetting> templateSettingMap) {
        if (templateSettingMap.isEmpty()) {
            throw new RuntimeException("模板列表为空, 请加入模板");
        }
        this.currentGenerateConfig = generateConfig;
        this.currentDefaultsTemplatesName = defaultsTemplatesName;
        this.currentTemplateSettingMap = templateSettingMap;
        this.selectedTemplateName = determineTemplateName(templateSettingMap, generateConfig.getTemplatesName());

        if (templateExtraPanel.getComponentCount() == 0) {
            TableView<ModuleInfoGo> tableView = new TableView<>(model);
            GridConstraints gridConstraints = new GridConstraints();
            gridConstraints.setFill(GridConstraints.FILL_HORIZONTAL);
            initPanel(tableView, gridConstraints);
        }

        boolean attachListeners = !initRadioTemplates;
        initRaidoLayout(templateSettingMap.keySet());
        updateTemplateRadioTooltips(templateSettingMap);

        if (attachListeners) {
            ItemListener itemListener = e -> {
                if (!updatingTemplateSelection && e.getStateChange() == ItemEvent.SELECTED
                    && e.getItem() instanceof JRadioButton radioButton) {
                    onTemplateRadioSelected(radioButton.getText());
                }
            };
            Enumeration<AbstractButton> radios = templateButtonGroup.getElements();
            while (radios.hasMoreElements()) {
                radios.nextElement().addItemListener(itemListener);
            }
        }
        if (StringUtils.isEmpty(selectedTemplateName)) {
            log.info("默认选中模板为空");
            updateDomainTemplateOptionState(null);
            return;
        }
        ConfigSetting configSetting = templateSettingMap.get(selectedTemplateName);
        if (configSetting == null) {
            updateDomainTemplateOptionState(null);
            return;
        }
        selectDefaultTemplateRadio(configSetting.getTemplateSettingDTOList(), this.selectedTemplateName);
        updateDomainTemplateOptionState(configSetting);
    }

    private void onTemplateRadioSelected(String templatesName) {
        ConfigSetting configSetting = resolveTemplateSetting(templatesName);
        List<ModuleInfoGo> moduleUIInfoList = buildModuleUIInfos(templatesName, configSetting.getTemplateSettingDTOList());
        initMemoryModuleTable(moduleUIInfoList);
        selectedTemplateName = templatesName;
        updateDomainTemplateOptionState(configSetting);
    }

    private List<ModuleInfoGo> buildModuleUIInfos(String templatesName, List<TemplateSettingDTO> list) {
        if (!refresh && currentGenerateConfig != null && templatesName.equals(currentGenerateConfig.getTemplatesName())) {
            List<ModuleInfoGo> savedList = currentGenerateConfig.getModuleUIInfoList();
            if (isValidModuleInfoList(savedList)) {
                return savedList;
            }
        }
        List<ModuleInfoGo> moduleUIInfoList = new ArrayList<>(list.size());
        for (TemplateSettingDTO dto : list) {
            moduleUIInfoList.add(createItem(domainInfo.getModulePath(), dto));
        }
        return moduleUIInfoList;
    }

    private boolean isValidModuleInfoList(List<ModuleInfoGo> moduleUIInfoList) {
        if (CollectionUtils.isEmpty(moduleUIInfoList)) {
            return false;
        }
        for (ModuleInfoGo info : moduleUIInfoList) {
            if (info.getFileNameWithSuffix() == null
                || info.getModulePath() == null
                || info.getEncoding() == null
                || info.getFileName() == null
                || info.getConfigName() == null
                || info.getBasePath() == null
                || info.getPackageName() == null
                || info.getConfigFileName() == null) {
                return false;
            }
        }
        return true;
    }

    private ConfigSetting resolveTemplateSetting(String templatesName) {
        ConfigSetting configSetting = !StringUtils.isEmpty(templatesName)
            ? currentTemplateSettingMap.get(templatesName)
            : null;
        if (configSetting == null && !StringUtils.isEmpty(currentDefaultsTemplatesName)) {
            configSetting = currentTemplateSettingMap.get(currentDefaultsTemplatesName);
        }
        return configSetting != null
            ? configSetting
            : currentTemplateSettingMap.values().iterator().next();
    }

    private void initPanel(TableView<ModuleInfoGo> tableView,
                           GridConstraints gridConstraints) {
        JPanel decoratorPanel = ToolbarDecorator.createDecorator(tableView)
            .setToolbarPosition(ActionToolbarPosition.LEFT)
            .addExtraAction((AnAction) (new AnActionButton(MybatisXBundle.message("generator.button.refreshTemplate"), PlatformIcons.SYNCHRONIZE_ICON) {
                @Override
                public void actionPerformed(@NotNull AnActionEvent e) {
                    AbstractButton selectedTemplateName = findSelectedTemplateName();
                    if (selectedTemplateName == null || currentTemplateSettingMap == null) {
                        return;
                    }
                    ConfigSetting configSetting = currentTemplateSettingMap.get(selectedTemplateName.getText());
                    if (configSetting == null) {
                        return;
                    }
                    initSelectedModuleTable(configSetting.getTemplateSettingDTOList(), domainInfo.getModulePath());
                    refresh = true;
                }

                @Override
                public @NotNull ActionUpdateThread getActionUpdateThread() {
                    return ActionUpdateThread.BGT;
                }
            }))
            .disableAddAction()
            .disableUpDownActions()
            .setPreferredSize(new Dimension(860, 200))
            .createPanel();

        JPanel wrapperPanel = new JPanel(new BorderLayout(0, 6));
        wrapperPanel.add(domainTemplateNoticeLabel, BorderLayout.NORTH);
        wrapperPanel.add(decoratorPanel, BorderLayout.CENTER);
        templateExtraPanel.add(wrapperPanel, gridConstraints);
    }

    static boolean hasCustomDomainTemplate(@Nullable ConfigSetting configSetting) {
        if (configSetting == null || CollectionUtils.isEmpty(configSetting.getTemplateSettingDTOList())) {
            return false;
        }
        for (TemplateSettingDTO dto : configSetting.getTemplateSettingDTOList()) {
            if (dto == null || !DOMAIN.equals(dto.getConfigName())) {
                continue;
            }
            String configFile = dto.getConfigFile();
            if (StringUtils.isEmpty(configFile)) {
                continue;
            }
            if (dto.getExistsFileNames() == null || dto.getExistsFileNames().contains(configFile)) {
                return true;
            }
        }
        return false;
    }

    private void updateTemplateRadioTooltips(Map<String, ConfigSetting> templateSettingMap) {
        String customDomainTooltip = MybatisXBundle.message("generator.codeGenerate.tooltip.customDomainTemplateRadio");
        Enumeration<AbstractButton> elements = templateButtonGroup.getElements();
        while (elements.hasMoreElements()) {
            AbstractButton button = elements.nextElement();
            ConfigSetting setting = templateSettingMap.get(button.getText());
            button.setToolTipText(hasCustomDomainTemplate(setting) ? customDomainTooltip : null);
        }
    }

    private void updateDomainTemplateOptionState(@Nullable ConfigSetting configSetting) {
        boolean customDomain = hasCustomDomainTemplate(configSetting);
        boolean entityOptionsEnabled = !customDomain;
        String disabledTooltip = customDomain
            ? MybatisXBundle.message("generator.codeGenerate.tooltip.disabledByCustomDomainTemplate")
            : null;

        annotationLabel.setEnabled(entityOptionsEnabled);
        annotationLabel.setToolTipText(disabledTooltip);

        for (JComponent component : Arrays.asList(
            noneRadioButton,
            mybatisPlus3RadioButton,
            mybatisPlus2RadioButton,
            JPARadioButton,
            commentCheckBox,
            toStringHashCodeEqualsCheckBox,
            lombokCheckBox,
            useActualColumnAnnotationInjectCheckBox,
            needsModelCheckBox,
            serializableCheckBox
        )) {
            component.setEnabled(entityOptionsEnabled);
            component.setToolTipText(disabledTooltip);
        }

        domainTemplateNoticeLabel.setVisible(customDomain);
        templateExtraPanel.revalidate();
        templateExtraPanel.repaint();
    }

    private String determineTemplateName(Map<String, ConfigSetting> templateSettingMap, String templatesName) {
        // 使用上一次生成代码的模板
        String selectedTemplateName = templatesName;
        // 由于升级IDEA, 导致选择的模板在本地不存在, 清空默认选则
        if (selectedTemplateName != null && !templateSettingMap.containsKey(selectedTemplateName)) {
            selectedTemplateName = null;
        }
        // 如果是第一次生成代码, 使用模板列表的第一个模板
        if (StringUtils.isEmpty(selectedTemplateName)) {
            selectedTemplateName = templateSettingMap.keySet().iterator().next();
        }
        return selectedTemplateName;
    }

    private void initRaidoLayout(Set<String> strings) {
        if (initRadioTemplates) {
            return;
        }
        // N 行 3 列 的排版模式
        GridLayout templateRadioLayout = new GridLayout(0, 3, 0, 0);
        templateExtraRadiosPanel.setLayout(templateRadioLayout);
        // 添加动态模板组

        for (String templateName : strings) {
            JRadioButton comp = new JRadioButton();
            comp.setText(templateName);
            templateButtonGroup.add(comp);
            templateExtraRadiosPanel.add(comp);
        }
        initRadioTemplates = true;
    }

    private AbstractButton findSelectedTemplateName() {
        Enumeration<AbstractButton> elements = templateButtonGroup.getElements();
        while (elements.hasMoreElements()) {
            AbstractButton abstractButton = elements.nextElement();
            if (abstractButton.isSelected()) {
                return abstractButton;
            }
        }
        return null;
    }

    private void initMemoryModuleTable(List<ModuleInfoGo> list) {
        List<ModuleInfoGo> rows = new ArrayList<>(list.size());
        for (ModuleInfoGo item : list) {
            if (item == null) {
                continue;
            }
            // domain 域特殊处理, 不可更改
            rows.add(DOMAIN.equals(item.getConfigName()) ? createItemX(item) : item);
        }
        model.setItems(rows);
    }

    @NotNull
    private ModuleInfoGo createItemX(ModuleInfoGo item) {
        ModuleInfoGo itemX = new ModuleInfoGo();
        itemX.setModulePath(domainInfo.getModulePath());
        itemX.setBasePath(domainInfo.getBasePath());
        itemX.setEncoding(domainInfo.getEncoding());
        itemX.setFileName(domainInfo.getFileName());
        itemX.setPackageName(domainInfo.getBasePackage() + "." + domainInfo.getRelativePackage());
        String suffix = resolveDomainSuffix(item);
        itemX.setSuffix(suffix);
        itemX.setFileNameWithSuffix(domainInfo.getFileName() + suffix);
        itemX.setConfigFileName(item.getConfigFileName());
        itemX.setConfigName(DOMAIN);
        return itemX;
    }

    static String resolveDomainSuffix(@Nullable ModuleInfoGo item) {
        if (item == null) {
            return ".java";
        }
        if (!StringUtils.isEmpty(item.getSuffix())) {
            return item.getSuffix();
        }
        String fileNameWithSuffix = item.getFileNameWithSuffix();
        if (!StringUtils.isEmpty(fileNameWithSuffix)) {
            String fileName = item.getFileName();
            if (!StringUtils.isEmpty(fileName) && fileNameWithSuffix.startsWith(fileName)
                && fileNameWithSuffix.length() > fileName.length()) {
                return fileNameWithSuffix.substring(fileName.length());
            }
            int lastDot = fileNameWithSuffix.lastIndexOf('.');
            if (lastDot >= 0) {
                return fileNameWithSuffix.substring(lastDot);
            }
        }
        return ".java";
    }

    /**
     * 初始化默认的模块选择表格
     */
    private void initSelectedModuleTable(List<TemplateSettingDTO> list, String modulePath) {
        if (CollectionUtils.isEmpty(list)) {
            return;
        }
        List<ModuleInfoGo> moduleInfoGoList = new ArrayList<>(list.size());
        for (TemplateSettingDTO templateSettingDTO : list) {
            moduleInfoGoList.add(createItem(modulePath, templateSettingDTO));
        }
        initMemoryModuleTable(moduleInfoGoList);
    }

    @NotNull
    private static ModuleInfoGo createItem(String modulePath, TemplateSettingDTO templateSettingDTO) {
        ModuleInfoGo item = new ModuleInfoGo();
        item.setConfigName(templateSettingDTO.getConfigName());
        // 默认使用实体模块的模块路径
        item.setModulePath(modulePath);
        item.setBasePath(templateSettingDTO.getBasePath());
        item.setFileName(templateSettingDTO.getFileName());
        item.setSuffix(templateSettingDTO.getSuffix());
        item.setFileNameWithSuffix(templateSettingDTO.getFileName() + templateSettingDTO.getSuffix());
        item.setPackageName(templateSettingDTO.getPackageName());
        item.setEncoding(templateSettingDTO.getEncoding());
        item.setConfigFileName(templateSettingDTO.getConfigFile());
        return item;
    }

    /**
     * 选择注解类型
     */
    private void selectAnnotation(String annotationType) {
        TemplateAnnotationType type = annotationType == null
            ? TemplateAnnotationType.NONE
            : TemplateAnnotationType.valueOf(annotationType);
        annotationButtons.getOrDefault(type, noneRadioButton).setSelected(true);
    }

    public void refreshGenerateConfig(GenerateConfig generateConfig) {
        List<ModuleInfoGo> moduleUIInfoList = IntStream.range(0, model.getRowCount())
            .mapToObj(model::getRowValue)
            .collect(Collectors.toList());
        generateConfig.setModuleUIInfoList(moduleUIInfoList);
        generateConfig.setNeedsComment(commentCheckBox.isSelected());
        generateConfig.setNeedsModel(needsModelCheckBox.isSelected());
        generateConfig.setNeedSerializable(serializableCheckBox.isSelected());
        generateConfig.setNeedJdbcType(needJdbcTypeCheckBox.isSelected());
        generateConfig.setNeedToStringHashcodeEquals(toStringHashCodeEqualsCheckBox.isSelected());
        generateConfig.setUseLombokPlugin(lombokCheckBox.isSelected());
        generateConfig.setUseActualColumns(actualColumnCheckBox.isSelected());
        generateConfig.setUseActualColumnAnnotationInject(useActualColumnAnnotationInjectCheckBox.isSelected());
        generateConfig.setJsr310Support(JSR310DateAPICheckBox.isSelected());
        Object selectedMapping = typeMappingComboBox.getSelectedItem();
        generateConfig.setTypeMapping(selectedMapping instanceof TypeMappingOption option ? option.getFileName() : null);
        generateConfig.setAnnotationType(findAnnotationType());

        AbstractButton selectedTemplateButton = findSelectedTemplateName();
        generateConfig.setTemplatesName(selectedTemplateButton != null ? selectedTemplateButton.getText() : null);
    }

    private void fillTypeMapping(String savedFileName, @Nullable String databaseType) {
        List<TypeMappingOption> options = TypeMappingCatalog.listOptions();
        typeMappingComboBox.removeAllItems();
        for (TypeMappingOption option : options) {
            typeMappingComboBox.addItem(option);
        }
        TypeMappingOption selected = TypeMappingSelection.choose(options, savedFileName, databaseType);
        if (selected != null) {
            typeMappingComboBox.setSelectedItem(selected);
        }
        typeMappingComboBox.setEnabled(!options.isEmpty());
    }

    @Nullable
    private String findAnnotationType() {
        for (Map.Entry<TemplateAnnotationType, JRadioButton> entry : annotationButtons.entrySet()) {
            if (entry.getValue().isSelected()) {
                return entry.getKey().name();
            }
        }
        return null;
    }

    private class MyBaitsXModuleInfo extends ColumnInfo<ModuleInfoGo, String> {

        private final String columnKey;
        private final boolean editable;
        private boolean moduleEditor;

        public MyBaitsXModuleInfo(String columnKey, String displayName, boolean editable) {
            super(displayName);
            this.columnKey = columnKey;
            this.editable = editable;
        }

        public MyBaitsXModuleInfo(String columnKey, String displayName, boolean editable, boolean moduleEditor) {
            super(displayName);
            this.columnKey = columnKey;
            this.editable = editable;
            this.moduleEditor = moduleEditor;
        }

        @Override
        public boolean isCellEditable(ModuleInfoGo moduleUIInfo) {
            return editable;
        }

        @Nullable
        @Override
        public TableCellRenderer getRenderer(ModuleInfoGo moduleUIInfo) {
            return new DefaultTableCellRenderer();
        }

        private void chooseModule(JTextField textField, ModuleInfoGo moduleUIInfo, DefaultCellEditor cellEditor) {
            if (DOMAIN.equals(moduleUIInfo.getConfigName())) {
                return;
            }
            Module[] modules = ModuleManager.getInstance(project).getModules();
            ChooseModulesDialog dialog = new ChooseModulesDialog(
                project,
                Arrays.asList(modules),
                MybatisXBundle.message("generator.chooseModule.title"),
                MybatisXBundle.message("generator.chooseModule.description")
            );
            dialog.setSingleSelectionMode();
            dialog.show();

            List<Module> chosenElements = dialog.getChosenElements();
            if (!chosenElements.isEmpty()) {
                Module module = chosenElements.getFirst();
                String modulePath = findModulePath(module);
                textField.setText(modulePath);
                setValue(moduleUIInfo, modulePath);
                cellEditor.stopCellEditing();
            }
        }

        @Nullable
        @Override
        public TableCellEditor getEditor(ModuleInfoGo moduleUIInfo) {
            JTextField textField = new JTextField();
            DefaultCellEditor defaultCellEditor = new DefaultCellEditor(textField);
            if (moduleEditor) {
                // 模块选择
                textField.addMouseListener(new MouseAdapter() {
                    @Override
                    public void mouseClicked(MouseEvent e) {
                        chooseModule(textField, moduleUIInfo, defaultCellEditor);
                    }
                });
            }

            defaultCellEditor.addCellEditorListener(new CellEditorListener() {
                @Override
                public void editingStopped(ChangeEvent e) {
                    setValue(moduleUIInfo, defaultCellEditor.getCellEditorValue().toString());
                }

                @Override
                public void editingCanceled(ChangeEvent e) {

                }
            });
            return defaultCellEditor;
        }

        @Override
        public void setValue(ModuleInfoGo item, String value) {
            // domain模板不支持属性的更改
            if (item == null || DOMAIN.equals(item.getConfigName())) {
                return;
            }
            switch (columnKey) {
                case "module path" -> item.setModulePath(value);
                case "base path" -> item.setBasePath(value);
                case "package name" -> item.setPackageName(value);
            }
        }

        private String findModulePath(Module module) {
            return resolveModuleDirectoryPath(module);
        }

        @Nullable
        @Override
        public String valueOf(ModuleInfoGo item) {
            if (item == null) {
                return "";
            }
            return switch (columnKey) {
                case "config name" -> item.getConfigName();
                case "module path" -> DomainPlaceHolder.replace(item.getModulePath(), domainInfo);
                case "base path" -> DomainPlaceHolder.replace(item.getBasePath(), domainInfo);
                case "package name" -> DomainPlaceHolder.replace(item.getPackageName(), domainInfo);
                default -> null;
            };
        }
    }

    /**
     * 解析模块根目录路径，优先读取 ContentRoots，避免返回 .iml 文件路径或 Gradle 模块空值。
     */
    static String resolveModuleDirectoryPath(@Nullable Module module) {
        if (module == null) {
            return "";
        }
        VirtualFile[] contentRoots = ModuleRootManager.getInstance(module).getContentRoots();
        if (contentRoots.length > 0) {
            String path = contentRoots[0].getPath();
            int ideaIdx = path.indexOf("/.idea");
            if (ideaIdx > 0) {
                path = path.substring(0, ideaIdx);
            }
            return path;
        }
        VirtualFile moduleFile = module.getModuleFile();
        if (moduleFile != null && moduleFile.getParent() != null) {
            return moduleFile.getParent().getPath();
        }
        String moduleDirPath = ModuleUtilCore.getModuleDirPath(module);
        return moduleDirPath != null ? moduleDirPath : "";
    }


}
