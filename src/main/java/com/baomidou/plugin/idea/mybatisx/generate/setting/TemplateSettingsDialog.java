package com.baomidou.plugin.idea.mybatisx.generate.setting;

import com.baomidou.plugin.idea.mybatisx.generate.dto.ConfigSetting;
import com.baomidou.plugin.idea.mybatisx.generate.dto.TemplateSettingDTO;
import com.baomidou.plugin.idea.mybatisx.generate.util.XmlUtils;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.intellij.ide.extensionResources.ExtensionsRootType;
import com.intellij.ide.scratch.ScratchFileService;
import com.intellij.openapi.extensions.PluginId;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.util.ui.JBUI;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.*;
import javax.swing.event.TreeSelectionEvent;
import javax.swing.event.TreeSelectionListener;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import javax.swing.tree.TreeSelectionModel;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.List;

/**
 * 模板设置对话框
 */
@Slf4j
public class TemplateSettingsDialog extends DialogWrapper {

    private static final List<String> BUNDLED_TEMPLATES = List.of(
        "default-all", "default-empty", "mybatis-plus2", "mybatis-plus3",
        "custom-model-swagger", "openapi3"
    );

    private final Project project;
    private JTree templateTree;
    private JPanel metadataPanel;
    private JTextField configNameField;
    private JTextField configFileField;
    private JTextField fileNameField;
    private JTextField suffixField;
    private JTextField packageNameField;
    private JTextField encodingField;
    private JTextField basePathField;
    private JButton openInEditorButton;

    private File templatesDir;
    private Map<String, ConfigSetting> settingsMap;
    private String currentTemplateName;
    private String currentConfigName;

    public TemplateSettingsDialog(Project project) {
        super(project);
        this.project = project;
        init();
    }

    @Override
    protected @Nullable JComponent createCenterPanel() {
        try {
            templatesDir = resolveTemplatesDir();
        } catch (IOException e) {
            log.warn("无法解析模板目录", e);
        }
        settingsMap = DefaultSettingsConfig.defaultSettings();

        JPanel mainPanel = new JPanel(new BorderLayout());
        JPanel toolbar = createToolbar();
        JSplitPane splitPane = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, createTreePanel(), createMetadataPanel());
        splitPane.setResizeWeight(0.35);
        splitPane.setBorder(JBUI.Borders.empty());
        mainPanel.add(toolbar, BorderLayout.NORTH);
        mainPanel.add(splitPane, BorderLayout.CENTER);
        return mainPanel;
    }

    private JPanel createToolbar() {
        JPanel panel = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 5));
        panel.add(new JButton(new AbstractAction(MybatisXBundle.message("template.button.new")) {
            @Override public void actionPerformed(ActionEvent e) { createNewTemplate(); }
        }));
        panel.add(new JButton(new AbstractAction(MybatisXBundle.message("template.button.copy")) {
            @Override public void actionPerformed(ActionEvent e) { copyTemplate(); }
        }));
        panel.add(new JButton(new AbstractAction(MybatisXBundle.message("template.button.delete")) {
            @Override public void actionPerformed(ActionEvent e) { deleteTemplate(); }
        }));
        return panel;
    }

    private JComponent createTreePanel() {
        JPanel panel = new JPanel(new BorderLayout());
        DefaultMutableTreeNode root = buildTreeRoot();
        templateTree = new JTree(root);
        templateTree.setRootVisible(false);
        templateTree.expandRow(0);
        templateTree.getSelectionModel().setSelectionMode(TreeSelectionModel.SINGLE_TREE_SELECTION);
        templateTree.addTreeSelectionListener(new TreeSelectionListener() {
            @Override
            public void valueChanged(TreeSelectionEvent e) {
                onTreeSelection();
            }
        });
        JScrollPane scroll = new JScrollPane(templateTree);
        panel.add(scroll, BorderLayout.CENTER);
        return panel;
    }

    private JPanel createMetadataPanel() {
        metadataPanel = new JPanel(new GridBagLayout());
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = JBUI.insets(4);
        gbc.anchor = GridBagConstraints.WEST;
        gbc.fill = GridBagConstraints.HORIZONTAL;

        addFormRow(gbc, 0, MybatisXBundle.message("template.field.configName"), configNameField = new JTextField(25));
        addFormRow(gbc, 1, MybatisXBundle.message("template.field.configFile"), configFileField = new JTextField(25));
        addFormRow(gbc, 2, MybatisXBundle.message("template.field.fileName"), fileNameField = new JTextField(25));
        addFormRow(gbc, 3, MybatisXBundle.message("template.field.suffix"), suffixField = new JTextField(25));
        addFormRow(gbc, 4, MybatisXBundle.message("template.field.packageName"), packageNameField = new JTextField(25));
        addFormRow(gbc, 5, MybatisXBundle.message("template.field.encoding"), encodingField = new JTextField(25));
        addFormRow(gbc, 6, MybatisXBundle.message("template.field.basePath"), basePathField = new JTextField(25));

        JPanel buttonRow = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        openInEditorButton = new JButton(MybatisXBundle.message("template.button.openInEditor"));
        openInEditorButton.setEnabled(false);
        openInEditorButton.addActionListener(e -> openTemplateFile());
        buttonRow.add(openInEditorButton);
        gbc.gridx = 1; gbc.gridy = 7; gbc.anchor = GridBagConstraints.EAST;
        metadataPanel.add(buttonRow, gbc);
        return metadataPanel;
    }

    private void addFormRow(GridBagConstraints gbc, int y, String label, JComponent field) {
        gbc.gridx = 0; gbc.gridy = y; gbc.weightx = 0;
        metadataPanel.add(new JLabel(label), gbc);
        gbc.gridx = 1; gbc.gridy = y; gbc.weightx = 1;
        metadataPanel.add(field, gbc);
    }

    private DefaultMutableTreeNode buildTreeRoot() {
        DefaultMutableTreeNode root = new DefaultMutableTreeNode("Templates");
        for (Map.Entry<String, ConfigSetting> entry : settingsMap.entrySet()) {
            DefaultMutableTreeNode templateNode = new DefaultMutableTreeNode(entry.getKey());
            for (TemplateSettingDTO dto : entry.getValue().getTemplateSettingDTOList()) {
                templateNode.add(new DefaultMutableTreeNode(dto.getConfigName()));
            }
            root.add(templateNode);
        }
        return root;
    }

    private void onTreeSelection() {
        TreePath path = templateTree.getSelectionPath();
        if (path == null || path.getPathCount() < 3) {
            openInEditorButton.setEnabled(false);
            return;
        }
        currentTemplateName = (String) ((DefaultMutableTreeNode) path.getPathComponent(1)).getUserObject();
        currentConfigName = (String) ((DefaultMutableTreeNode) path.getPathComponent(2)).getUserObject();

        ConfigSetting cs = settingsMap.get(currentTemplateName);
        if (cs == null) return;
        for (TemplateSettingDTO dto : cs.getTemplateSettingDTOList()) {
            if (dto.getConfigName().equals(currentConfigName)) {
                configNameField.setText(dto.getConfigName());
                configFileField.setText(dto.getConfigFile());
                fileNameField.setText(dto.getFileName());
                suffixField.setText(dto.getSuffix());
                packageNameField.setText(dto.getPackageName());
                encodingField.setText(dto.getEncoding());
                basePathField.setText(dto.getBasePath());
                openInEditorButton.setEnabled(true);
                return;
            }
        }
    }

    private void createNewTemplate() {
        String name = Messages.showInputDialog(project.getComponent(JPanel.class),
            MybatisXBundle.message("template.dialog.name"),
            MybatisXBundle.message("template.dialog.newTitle"), Messages.getQuestionIcon(), null, null);
        if (name == null || name.isBlank()) return;
        if (settingsMap.containsKey(name)) {
            Messages.showErrorDialog(project, MybatisXBundle.message("template.dialog.exists"), MybatisXBundle.message("template.dialog.newTitle"));
            return;
        }
        String sourceName = currentTemplateName != null ? currentTemplateName : "mybatis-plus3";
        copyTemplateFolder(sourceName, name);
        refreshAfterChange();
        Messages.showInfoMessage(project, MybatisXBundle.message("template.dialog.created"), MybatisXBundle.message("template.dialog.newTitle"));
    }

    private void copyTemplate() {
        if (currentTemplateName == null) return;
        String name = Messages.showInputDialog(project.getComponent(JPanel.class),
            MybatisXBundle.message("template.dialog.name"),
            MybatisXBundle.message("template.dialog.copyTitle"), Messages.getQuestionIcon(), null, null);
        if (name == null || name.isBlank()) return;
        if (settingsMap.containsKey(name)) {
            Messages.showErrorDialog(project, MybatisXBundle.message("template.dialog.exists"), MybatisXBundle.message("template.dialog.copyTitle"));
            return;
        }
        copyTemplateFolder(currentTemplateName, name);
        refreshAfterChange();
        Messages.showInfoMessage(project, MybatisXBundle.message("template.dialog.copied"), MybatisXBundle.message("template.dialog.copyTitle"));
    }

    private void deleteTemplate() {
        if (currentTemplateName == null) return;
        if (BUNDLED_TEMPLATES.contains(currentTemplateName)) {
            Messages.showErrorDialog(project,
                MybatisXBundle.message("template.dialog.builtinProtected"),
                MybatisXBundle.message("template.dialog.deleteTitle"));
            return;
        }
        int rc = Messages.showYesNoDialog(project,
            MybatisXBundle.message("template.dialog.confirmDelete", currentTemplateName),
            MybatisXBundle.message("template.dialog.deleteTitle"),
            null);
        if (rc != Messages.YES) return;
        File dir = new File(templatesDir, currentTemplateName);
        deleteRecursively(dir.toPath());
        refreshAfterChange();
    }

    private void refreshAfterChange() {
        settingsMap = DefaultSettingsConfig.defaultSettings();
        DefaultTreeModel model = new DefaultTreeModel(buildTreeRoot());
        templateTree.setModel(model);
        templateTree.expandRow(0);
    }

    private void copyTemplateFolder(String sourceName, String targetName) {
        try {
            File sourceDir = new File(templatesDir, sourceName);
            File targetDir = new File(templatesDir, targetName);
            if (!targetDir.exists()) targetDir.mkdirs();
            File[] files = sourceDir.listFiles();
            if (files != null) {
                for (File f : files) {
                    Files.copy(f.toPath(), new File(targetDir, f.getName()).toPath(), StandardCopyOption.REPLACE_EXISTING);
                }
            }
        } catch (IOException e) {
            log.warn("复制模板目录失败", e);
        }
    }

    private void deleteRecursively(Path path) {
        try {
            Files.walk(path)
                .sorted(Comparator.reverseOrder())
                .forEach(p -> {
                    try { Files.deleteIfExists(p); } catch (IOException ignored) {}
                });
        } catch (IOException ignored) {}
    }

    private void openTemplateFile() {
        if (currentTemplateName == null || currentConfigName == null) return;
        ConfigSetting cs = settingsMap.get(currentTemplateName);
        if (cs == null) return;
        for (TemplateSettingDTO dto : cs.getTemplateSettingDTOList()) {
            if (dto.getConfigName().equals(currentConfigName) && dto.getConfigFile() != null) {
                File file = new File(cs.getPath(), dto.getConfigFile());
                VirtualFile vf = LocalFileSystem.getInstance().findFileByIoFile(file);
                if (vf != null) FileEditorManager.getInstance(project).openFile(vf, true);
                return;
            }
        }
    }

    private void applyChanges() {
        TreePath path = templateTree.getSelectionPath();
        if (path == null || path.getPathCount() < 3 || currentTemplateName == null) return;

        ConfigSetting cs = settingsMap.get(currentTemplateName);
        if (cs == null || cs.getTemplateSettingDTOList() == null) return;

        for (int i = 0; i < cs.getTemplateSettingDTOList().size(); i++) {
            TemplateSettingDTO dto = cs.getTemplateSettingDTOList().get(i);
            if (dto.getConfigName().equals(currentConfigName)) {
                dto.setFileName(fileNameField.getText());
                dto.setSuffix(suffixField.getText());
                dto.setPackageName(packageNameField.getText());
                dto.setEncoding(encodingField.getText());
                dto.setBasePath(basePathField.getText());
                try {
                    File metaFile = new File(cs.getPath(), ".meta.xml");
                    String xml = XmlUtils.writeTemplates(cs.getTemplateSettingDTOList());
                    Files.writeString(metaFile.toPath(), xml);
                    log.info("模板元数据已保存: {}", metaFile.getAbsolutePath());
                } catch (IOException e) {
                    log.error("保存模板元数据失败", e);
                }
                return;
            }
        }
    }

    @Override
    protected void doOKAction() {
        applyChanges();
        super.doOKAction();
    }

    @Override
    @NonNls
    protected @NotNull String getDimensionServiceKey() {
        return "MybatisX.TemplateSettingsDialog";
    }

    @Override
    public JComponent getPreferredFocusedComponent() {
        return templateTree;
    }

    private File resolveTemplatesDir() throws IOException {
        PluginId id = Objects.requireNonNull(PluginId.findId("com.baomidou.plugin.idea.mybatisx"));
        ScratchFileService scratchFileService = ScratchFileService.getInstance();
        ExtensionsRootType rootType = ExtensionsRootType.getInstance();
        String root = scratchFileService.getRootPath(rootType) + "/" + id.getIdString() + "/templates";
        File dir = new File(root);
        if (!dir.exists()) {
            rootType.extractBundledResources(id, "");
        }
        return dir;
    }
}
