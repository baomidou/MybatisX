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
import com.baomidou.plugin.idea.mybatisx.util.CollectionUtils;
import com.baomidou.plugin.idea.mybatisx.util.StringUtils;
import com.intellij.openapi.actionSystem.ActionToolbarPosition;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.module.ModuleManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ui.configuration.ChooseModulesDialog;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.ui.AnActionButton;
import com.intellij.ui.ToolbarDecorator;
import com.intellij.ui.table.TableView;
import com.intellij.uiDesigner.core.GridConstraints;
import com.intellij.util.PlatformIcons;
import com.intellij.util.ui.ColumnInfo;
import com.intellij.util.ui.ListTableModel;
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

    public CodeGenerateUI() {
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
    }

    public void fillData(Project project,
                         GenerateConfig generateConfig,
                         DomainInfo domainInfo,
                         String defaultsTemplatesName,
                         Map<String, ConfigSetting> templateSettingMap) {
        this.project = project;
        this.domainInfo = domainInfo;

        // 选择注解还是XML
        selectAnnotation(generateConfig.getAnnotationType());
        // 是否需要字段注释
        if (generateConfig.isNeedsComment()) {
            commentCheckBox.setSelected(true);
        }
        // 是否需要生成默认的模型类
        if (generateConfig.isNeedsModel() != null) {
            needsModelCheckBox.setSelected(generateConfig.isNeedsModel());
        }
        // 是否实现Serializable接口
        if (generateConfig.isNeedSerializable()) {
            serializableCheckBox.setSelected(true);
        }

        // 是否实现生成jdbcType
        if (generateConfig.isNeedJdbcType()) {
            needJdbcTypeCheckBox.setSelected(true);
        }

        // 需要生成 toString/hashcode/equals
        if (generateConfig.isNeedToStringHashcodeEquals()) {
            toStringHashCodeEqualsCheckBox.setSelected(true);
        }
        // 使用lombok 注解生成实体类
        if (generateConfig.isUseLombokPlugin()) {
            lombokCheckBox.setSelected(true);
        }
        // 使用数据库的字段作为列名
        if (generateConfig.isUseActualColumns()) {
            actualColumnCheckBox.setSelected(true);
        }
        // 使用LocalDate
        if (generateConfig.isJsr310Support()) {
            JSR310DateAPICheckBox.setSelected(true);
        }
        // 使用实际的列名注解
        if (generateConfig.isUseActualColumnAnnotationInject()) {
            useActualColumnAnnotationInjectCheckBox.setSelected(true);
        }
        fillTypeMapping(generateConfig.getTypeMapping());
        // 初始化表格, 用于展示要生成的文件模块
        initTemplates(generateConfig, defaultsTemplatesName, templateSettingMap);
        // 如果没有选择过, 就用上次选中的模板名称
    }

    private void selectDefaultTemplateRadio(List<TemplateSettingDTO> list, String templatesName) {
        // 选择默认的模板, 或者记忆的模板
        if (StringUtils.isEmpty(templatesName)) {
            final Enumeration<AbstractButton> elements = templateButtonGroup.getElements();
            if (elements.hasMoreElements()) {
                final AbstractButton abstractButton = elements.nextElement();
                templatesName = abstractButton.getText();
            }
        }
        // 如果找不到, 并且无法选中默认模板就不选择了
        if (templatesName == null) {
            return;
        }
        final Enumeration<AbstractButton> elements = templateButtonGroup.getElements();
        while (elements.hasMoreElements()) {
            final AbstractButton abstractButton = elements.nextElement();
            final String text = abstractButton.getText();
            if (templatesName.equals(text)) {
                abstractButton.setSelected(true);
                break;
            }
        }
        initSelectedModuleTable(list, domainInfo.getModulePath());
    }

    private void initTemplates(GenerateConfig generateConfig,
                               String defaultsTemplatesName,
                               Map<String, ConfigSetting> templateSettingMap) {
        if (templateSettingMap.isEmpty()) {
            throw new RuntimeException("模板列表为空, 请加入模板");
        }
        // 使用上一次生成代码的模板名称
        this.selectedTemplateName = determineTemplateName(templateSettingMap, generateConfig.getTemplatesName());
        TableView<ModuleInfoGo> tableView = new TableView<>(model);

        GridConstraints gridConstraints = new GridConstraints();
        gridConstraints.setFill(GridConstraints.FILL_HORIZONTAL);

        initPanel(templateSettingMap, tableView, gridConstraints);

        initRaidoLayout(templateSettingMap.keySet());

        final ItemListener itemListener = initItemListener(generateConfig, defaultsTemplatesName, templateSettingMap);

        final Enumeration<AbstractButton> radios = templateButtonGroup.getElements();
        while (radios.hasMoreElements()) {
            final JRadioButton radioButton = (JRadioButton) radios.nextElement();
            radioButton.addItemListener(itemListener);
        }
        if (StringUtils.isEmpty(selectedTemplateName)) {
            log.info("默认选中模板为空");
            return;
        }
        ConfigSetting configSetting = templateSettingMap.get(selectedTemplateName);
        if (configSetting == null) {
            return;
        }
        selectDefaultTemplateRadio(configSetting.getTemplateSettingDTOList(), this.selectedTemplateName);

    }

    private ItemListener initItemListener(GenerateConfig generateConfig, String defaultsTemplatesName, Map<String, ConfigSetting> templateSettingMap) {
        return new ItemListener() {

            @Override
            public void itemStateChanged(ItemEvent e) {
                final JRadioButton jRadioButton = (JRadioButton) e.getItem();
                // 只接受选择事件
                if (e.getStateChange() != ItemEvent.SELECTED) {
                    return;
                }
                String templatesName = jRadioButton.getText();
                ConfigSetting configSetting = buildTemplatesSettings(templatesName);
                List<ModuleInfoGo> moduleUIInfoList = buildModuleUIInfos(templatesName, configSetting.getTemplateSettingDTOList());
                initMemoryModuleTable(moduleUIInfoList);
                selectedTemplateName = jRadioButton.getText();
            }

            private List<ModuleInfoGo> buildModuleUIInfos(String templatesName, List<TemplateSettingDTO> list) {
                List<ModuleInfoGo> moduleUIInfoList = null;
                // 1. 优先选择默认的
                if (!refresh && templatesName.equals(generateConfig.getTemplatesName())) {
                    moduleUIInfoList = generateConfig.getModuleUIInfoList();
                    // 如果默认选择的数据是历史版本, 则重置为空. 使用插件的最新默认配置
                    boolean check = checkModuleInfo(moduleUIInfoList);
                    if (!check) {
                        moduleUIInfoList = null;
                    }
                }
                // 2. 其次根据选择的模板名称来决定使用哪个模板
                if (moduleUIInfoList == null) {
                    moduleUIInfoList = buildByTemplates(list, domainInfo.getModulePath());
                }
                return moduleUIInfoList;
            }

            private boolean checkModuleInfo(List<ModuleInfoGo> moduleUIInfoList) {
                for (ModuleInfoGo moduleInfoGo : moduleUIInfoList) {
                    if (moduleInfoGo.getFileNameWithSuffix() == null ||
                        moduleInfoGo.getModulePath() == null ||
                        moduleInfoGo.getEncoding() == null ||
                        moduleInfoGo.getFileName() == null ||
                        moduleInfoGo.getConfigName() == null ||
                        moduleInfoGo.getBasePath() == null ||
                        moduleInfoGo.getPackageName() == null ||
                        moduleInfoGo.getConfigFileName() == null) {
                        return false;
                    }
                }
                return true;
            }

            private ConfigSetting buildTemplatesSettings(String templatesName) {
                ConfigSetting configSetting = null;
                // 选择选定的模板
                if (!StringUtils.isEmpty(templatesName)) {
                    configSetting = templateSettingMap.get(templatesName);
                }
                // 选择默认模板
                if (configSetting == null && !StringUtils.isEmpty(defaultsTemplatesName)) {
                    configSetting = templateSettingMap.get(defaultsTemplatesName);
                }
                // 默认模板没有设置, 或者默认模板改了新的名字, 找到values的第一条记录
                if (configSetting == null) {
                    configSetting = templateSettingMap.values().iterator().next();
                }
                return configSetting;
            }

            private List<ModuleInfoGo> buildByTemplates(List<TemplateSettingDTO> list, String modulePath) {
                List<ModuleInfoGo> moduleUIInfoList = new ArrayList<>(list.size());
                // 添加列的内容
                for (TemplateSettingDTO templateSettingDTO : list) {
                    ModuleInfoGo item = createItem(modulePath, templateSettingDTO);
                    moduleUIInfoList.add(item);
                }
                return moduleUIInfoList;
            }
        };
    }

    private void initPanel(Map<String, ConfigSetting> templateSettingMap,
                           TableView<ModuleInfoGo> tableView,
                           GridConstraints gridConstraints) {
        templateExtraPanel.add(ToolbarDecorator.createDecorator(tableView)
            .setToolbarPosition(ActionToolbarPosition.LEFT)
            .addExtraAction((AnAction) (new AnActionButton(MybatisXBundle.message("generator.button.refreshTemplate"), PlatformIcons.SYNCHRONIZE_ICON) {
                @Override
                public void actionPerformed(@NotNull AnActionEvent e) {
                    AbstractButton selectedTemplateName = findSelectedTemplateName();
                    if (selectedTemplateName == null) {
                        return;
                    }
                    ConfigSetting configSetting = templateSettingMap.get(selectedTemplateName.getText());
                    if (configSetting == null) {
                        return;
                    }
                    initSelectedModuleTable(configSetting.getTemplateSettingDTOList(), domainInfo.getModulePath());
                    refresh = true;
                }

                @Override
                public @NotNull ActionUpdateThread getActionUpdateThread() {
                    return ActionUpdateThread.EDT;
                }
            }))
            .disableAddAction()
            .disableUpDownActions()
            .setPreferredSize(new Dimension(860, 200))
            .createPanel(), gridConstraints);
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
        AbstractButton selectedButton = null;
        Enumeration<AbstractButton> elements = templateButtonGroup.getElements();
        while (elements.hasMoreElements()) {
            AbstractButton abstractButton = elements.nextElement();
            if (abstractButton.isSelected()) {
                selectedButton = abstractButton;
            }
        }
        return selectedButton;
    }

    private void initMemoryModuleTable(List<ModuleInfoGo> list) {
        // 扩展面板的列表内容
        // 移除所有行, 重新刷新
        for (int rowCount = model.getRowCount(); rowCount > 0; rowCount--) {
            model.removeRow(rowCount - 1);
        }

        // 添加列的内容
        for (ModuleInfoGo item : list) {
            // 忽略为空的设置
            if (item == null) {
                continue;
            }
            // domain 域特殊处理, 不可更改
            if (DOMAIN.equals(item.getConfigName())) {
                item = createItemX(item);
            }
            model.addRow(item);
        }

    }

    @NotNull
    private ModuleInfoGo createItemX(ModuleInfoGo item) {
        ModuleInfoGo itemX = new ModuleInfoGo();
        itemX.setModulePath(domainInfo.getModulePath());
        itemX.setBasePath(domainInfo.getBasePath());
        itemX.setEncoding(domainInfo.getEncoding());
        itemX.setFileName(domainInfo.getFileName());
        itemX.setPackageName(domainInfo.getBasePackage() + "." + domainInfo.getRelativePackage());
        itemX.setFileNameWithSuffix(domainInfo.getFileName() + ".java");
        itemX.setConfigFileName(item.getConfigFileName());
        itemX.setConfigName(DOMAIN);
        return itemX;
    }

    /**
     * 初始化默认的模块选择表格
     */
    private void initSelectedModuleTable(List<TemplateSettingDTO> list, String modulePath) {
        if (CollectionUtils.isEmpty(list)) {
            return;
        }
        // 扩展面板的列表内容
        // 移除所有行, 重新刷新
        for (int rowCount = model.getRowCount(); rowCount > 0; rowCount--) {
            model.removeRow(rowCount - 1);
        }

        List<ModuleInfoGo> moduleInfoGoList = new ArrayList<>();
        // 添加列的内容
        for (TemplateSettingDTO templateSettingDTO : list) {
            ModuleInfoGo item = createItem(modulePath, templateSettingDTO);
            moduleInfoGoList.add(item);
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
        if (annotationType == null) {
            noneRadioButton.setSelected(true);
            return;
        }
        TemplateAnnotationType templateAnnotationType = TemplateAnnotationType.valueOf(annotationType);
        if (templateAnnotationType == TemplateAnnotationType.JPA) {
            JPARadioButton.setSelected(true);
        } else if (templateAnnotationType == TemplateAnnotationType.MYBATIS_PLUS3) {
            mybatisPlus3RadioButton.setSelected(true);
        } else if (templateAnnotationType == TemplateAnnotationType.MYBATIS_PLUS2) {
            mybatisPlus2RadioButton.setSelected(true);
        } else {
            noneRadioButton.setSelected(true);
        }
    }

    public void refreshGenerateConfig(GenerateConfig generateConfig) {

        List<ModuleInfoGo> moduleUIInfoList = IntStream.range(0, model.getRowCount())
            .mapToObj(model::getRowValue)
            .collect(Collectors.toList());
        generateConfig.setModuleUIInfoList(moduleUIInfoList);
        // 从1.4.7起改为基于模板生成, 所以不再需要那么多针对mapper的插件了
//        generateConfig.setOffsetLimit(pageCheckBox.isSelected());
//        generateConfig.setNeedForUpdate(toStringHashCodeEqualsCheckBox.isSelected());
//        generateConfig.setNeedMapperAnnotation(mapperAnnotationCheckBox.isSelected());
//        generateConfig.setRepositoryAnnotation(repositoryAnnotationCheckBox.isSelected());
//        generateConfig.setNeedMapperAnnotation(mapperAnnotationCheckBox.isSelected());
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
        if (selectedMapping instanceof TypeMappingOption option) {
            generateConfig.setTypeMapping(option.getFileName());
        } else {
            generateConfig.setTypeMapping(null);
        }


        String annotationTypeName = findAnnotationType();
        generateConfig.setAnnotationType(annotationTypeName);

        String templatesName = null;
        final Enumeration<AbstractButton> elements = templateButtonGroup.getElements();
        while (elements.hasMoreElements()) {
            final AbstractButton abstractButton = elements.nextElement();
            if (abstractButton.isSelected()) {
                templatesName = abstractButton.getText();
                break;
            }
        }
        generateConfig.setTemplatesName(templatesName);

    }

    private void fillTypeMapping(String savedFileName) {
        List<TypeMappingOption> options = TypeMappingCatalog.listOptions();
        typeMappingComboBox.removeAllItems();
        for (TypeMappingOption option : options) {
            typeMappingComboBox.addItem(option);
        }
        TypeMappingOption selected = TypeMappingSelection.choose(options, savedFileName);
        if (selected != null) {
            typeMappingComboBox.setSelectedItem(selected);
        }
        typeMappingComboBox.setEnabled(!options.isEmpty());
    }

    @Nullable
    private String findAnnotationType() {
        String annotationTypeName = null;
        if (noneRadioButton.isSelected()) {
            annotationTypeName = TemplateAnnotationType.NONE.name();
        }
        if (annotationTypeName == null && JPARadioButton.isSelected()) {
            annotationTypeName = TemplateAnnotationType.JPA.name();
        }
        if (annotationTypeName == null && mybatisPlus3RadioButton.isSelected()) {
            annotationTypeName = TemplateAnnotationType.MYBATIS_PLUS3.name();
        }
        if (annotationTypeName == null && mybatisPlus2RadioButton.isSelected()) {
            annotationTypeName = TemplateAnnotationType.MYBATIS_PLUS2.name();
        }
        return annotationTypeName;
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

        private void chooseModule(JTextField textField, ModuleInfoGo moduleUIInfo) {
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
            }
        }

        @Nullable
        @Override
        public TableCellEditor getEditor(ModuleInfoGo moduleUIInfo) {
            JTextField textField = new JTextField();
            if (moduleEditor) {
                // 模块选择
                textField.addMouseListener(new MouseAdapter() {
                    @Override
                    public void mouseClicked(MouseEvent e) {
                        chooseModule(textField, moduleUIInfo);
                    }
                });
            }

            DefaultCellEditor defaultCellEditor = new DefaultCellEditor(textField);
            defaultCellEditor.addCellEditorListener(new CellEditorListener() {
                @Override
                public void editingStopped(ChangeEvent e) {
                    // domain模板不支持属性的更改
                    if (DOMAIN.equals(moduleUIInfo.getConfigName())) {
                        // do nothing
                        return;
                    }
                    String s = defaultCellEditor.getCellEditorValue().toString();
                    switch (columnKey) {
                        case "module path" -> moduleUIInfo.setModulePath(s);
                        case "base path" -> moduleUIInfo.setBasePath(s);
                        case "package name" -> moduleUIInfo.setPackageName(s);
                    }
                }

                @Override
                public void editingCanceled(ChangeEvent e) {

                }
            });
            return defaultCellEditor;
        }

        private String findModulePath(Module module) {
            VirtualFile contentRoots = module.getModuleFile();
            if (contentRoots != null) {
                return contentRoots.getPath();
            }
            return "";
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


}
