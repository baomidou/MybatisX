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
import com.baomidou.plugin.idea.mybatisx.util.DbToolsUtils;
import com.baomidou.plugin.idea.mybatisx.util.StringUtils;
import com.intellij.database.psi.DbTable;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.io.File;
import java.util.List;
import java.util.Map;

@Slf4j
public class ClassGenerateDialogWrapper extends DialogWrapper {

    private static final int FIRST_PAGE = 0;
    private static final int LAST_PAGE = 1;

    private final CodeGenerateUI codeGenerateUI = new CodeGenerateUI();

    private final TablePreviewUI tablePreviewUI = new TablePreviewUI();

    private final CardLayout cardLayout = new CardLayout();

    private final JPanel rootPanel = new JPanel(cardLayout);

    private final Action previousAction;
    private int page = FIRST_PAGE;
    private Project project;
    private GenerateConfig generateConfig;
    private String detectedDatabaseType;

    protected ClassGenerateDialogWrapper(@Nullable Project project) {
        super(project);
        this.setTitle(MybatisXBundle.message("generator.dialog.title"));
        setCancelButtonText(MybatisXBundle.message("generator.button.cancel"));

        previousAction = new DialogWrapperAction(MybatisXBundle.message("generator.button.previous")) {
            @Override
            protected void doAction(ActionEvent e) {
                showStep(page - 1);
            }
        };

        rootPanel.add(tablePreviewUI.getRootPanel(), String.valueOf(FIRST_PAGE));
        rootPanel.add(codeGenerateUI.getRootPanel(), String.valueOf(LAST_PAGE));
        showStep(FIRST_PAGE);

        super.init();
    }

    @Override
    protected void doOKAction() {
        if (page == LAST_PAGE) {
            super.doOKAction();
            return;
        }
        DomainInfo domainInfo = tablePreviewUI.buildDomainInfo();
        if (!validateModulePath(domainInfo.getModulePath())) {
            return;
        }
        TemplatesSettings templatesSettings = TemplatesSettings.getInstance(project);
        final TemplateContext templateContext = templatesSettings.getTemplateConfigs();
        final Map<String, ConfigSetting> settingMap = templatesSettings.getTemplateSettingMap();
        if (settingMap.isEmpty()) {
            throw new RuntimeException("无法获取模板");
        }
        codeGenerateUI.fillData(project,
            generateConfig,
            domainInfo,
            templateContext.getTemplateName(),
            settingMap,
            detectedDatabaseType);
        showStep(page + 1);
    }

    private boolean validateModulePath(@Nullable String modulePath) {
        if (StringUtils.isEmpty(modulePath)) {
            Messages.showMessageDialog(
                MybatisXBundle.message("generator.message.selectModule"),
                MybatisXBundle.message("generator.message.title"),
                Messages.getWarningIcon()
            );
            return false;
        }
        if (!new File(modulePath).exists()) {
            Messages.showMessageDialog(
                MybatisXBundle.message("generator.message.illegalModulePath"),
                MybatisXBundle.message("generator.message.title"),
                Messages.getWarningIcon()
            );
            return false;
        }
        return true;
    }

    private void showStep(int targetPage) {
        page = targetPage;
        cardLayout.show(rootPanel, String.valueOf(targetPage));
        boolean isFirstPage = targetPage == FIRST_PAGE;
        previousAction.setEnabled(!isFirstPage);
        setOKButtonText(MybatisXBundle.message(
            isFirstPage ? "generator.button.next" : "generator.button.finish"));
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
        if (tableElements != null && !tableElements.isEmpty()) {
            this.detectedDatabaseType = DbToolsUtils.extractDatabaseType(tableElements.getFirst());
        }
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
