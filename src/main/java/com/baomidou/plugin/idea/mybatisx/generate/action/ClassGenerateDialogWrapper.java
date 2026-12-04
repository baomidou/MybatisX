package com.baomidou.plugin.idea.mybatisx.generate.action;

import com.baomidou.plugin.idea.mybatisx.generate.dto.ConfigSetting;
import com.baomidou.plugin.idea.mybatisx.generate.dto.DefaultGenerateConfig;
import com.baomidou.plugin.idea.mybatisx.generate.dto.DomainInfo;
import com.baomidou.plugin.idea.mybatisx.generate.dto.GenerateConfig;
import com.baomidou.plugin.idea.mybatisx.generate.dto.TemplateContext;
import com.baomidou.plugin.idea.mybatisx.generate.setting.TemplatesSettings;
import com.baomidou.plugin.idea.mybatisx.generate.ui.CodeGenerateUI;
import com.baomidou.plugin.idea.mybatisx.generate.ui.TablePreviewUI;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.util.StringUtils;
import com.intellij.database.psi.DbTable;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.*;
import java.awt.event.ActionEvent;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Slf4j
public class ClassGenerateDialogWrapper extends DialogWrapper {

    private final CodeGenerateUI codeGenerateUI = new CodeGenerateUI();

    private final TablePreviewUI tablePreviewUI = new TablePreviewUI();

    private final JPanel rootPanel = new JPanel();

    private final java.util.List<JPanel> containerPanelList;

    private final Action previousAction;
    private final int lastPage = 1;
    private int page = 0;
    private Project project;
    private List<DbTable> tableElements;
    private GenerateConfig generateConfig;

    protected ClassGenerateDialogWrapper(@Nullable Project project) {
        super(project);
        this.setTitle(MybatisXBundle.message("generator.dialog.title"));
        setOKButtonText(MybatisXBundle.message("generator.button.next"));
        setCancelButtonText(MybatisXBundle.message("generator.button.cancel"));

        previousAction = new DialogWrapperAction(MybatisXBundle.message("generator.button.previous")) {
            @Override
            protected void doAction(ActionEvent e) {
                page = page - 1;
                switchPage(page);
                previousAction.setEnabled(false);
                setOKButtonText(MybatisXBundle.message("generator.button.next"));
            }
        };
        // 默认禁用 上一个设置
        previousAction.setEnabled(false);
        // 初始化容器列表
        java.util.List<JPanel> list = new ArrayList<>();
        list.add(tablePreviewUI.getRootPanel());
        list.add(codeGenerateUI.getRootPanel());
        containerPanelList = list;
        // 默认切换到第一页
        switchPage(0);

        super.init();
    }

    @Override
    protected void doOKAction() {
        if (page == lastPage) {
            super.doOKAction();
            return;
        }
        // 替换第二个panel的占位符
        DomainInfo domainInfo = tablePreviewUI.buildDomainInfo();
        if (StringUtils.isEmpty(domainInfo.getModulePath())) {
            Messages.showMessageDialog(
                MybatisXBundle.message("generator.message.selectModule"),
                MybatisXBundle.message("generator.message.title"),
                Messages.getWarningIcon()
            );
            return;
        }
        if (!new File(domainInfo.getModulePath()).exists()) {
            Messages.showMessageDialog(
                MybatisXBundle.message("generator.message.illegalModulePath"),
                MybatisXBundle.message("generator.message.title"),
                Messages.getWarningIcon()
            );
            return;
        }
        TemplatesSettings templatesSettings = TemplatesSettings.getInstance(project);
        final TemplateContext templateContext = templatesSettings.getTemplateConfigs();
        final Map<String, ConfigSetting> settingMap = templatesSettings.getTemplateSettingMap();
        if (settingMap.isEmpty()) {
            throw new RuntimeException("无法获取模板");
        }
        int nextPage = page + 1;
        codeGenerateUI.fillData(project,
            generateConfig,
            domainInfo,
            templateContext.getTemplateName(),
            settingMap);
        switchPage(nextPage);
        page = nextPage;
        setOKButtonText(MybatisXBundle.message("generator.button.finish"));
        previousAction.setEnabled(true);

    }

    private void switchPage(int newPage) {
        rootPanel.removeAll();
        JPanel comp = containerPanelList.get(newPage);
        rootPanel.add(comp);
        rootPanel.repaint();//刷新页面，重绘面板
        rootPanel.validate();//使重绘的面板确认生效
    }

    @Nullable
    @Override
    protected JComponent createCenterPanel() {
        return rootPanel;
    }

    @Override
    protected Action @NotNull [] createActions() {
        return new Action[]{previousAction, getOKAction(), getCancelAction()};
    }

    public void fillData(Project project, List<DbTable> tableElements) {
        this.project = project;
        this.tableElements = tableElements;
        TemplatesSettings templatesSettings = TemplatesSettings.getInstance(project);
        final TemplateContext templateContext = templatesSettings.getTemplateConfigs();
        generateConfig = templateContext.getGenerateConfig();
        if (generateConfig == null) {
            generateConfig = new DefaultGenerateConfig(templateContext);
        }

        final Map<String, ConfigSetting> settingMap = templatesSettings.getTemplateSettingMap();
        if (settingMap.isEmpty()) {
            throw new RuntimeException("无法获取模板");
        }

        tablePreviewUI.fillData(project, tableElements, generateConfig);

    }

    public GenerateConfig determineGenerateConfig() {
        GenerateConfig generateConfig = new GenerateConfig();
        codeGenerateUI.refreshGenerateConfig(generateConfig);
        tablePreviewUI.refreshGenerateConfig(generateConfig);
        return generateConfig;
    }


}
