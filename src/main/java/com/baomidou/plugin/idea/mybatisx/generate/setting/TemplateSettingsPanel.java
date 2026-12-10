package com.baomidou.plugin.idea.mybatisx.generate.setting;

import com.baomidou.plugin.idea.mybatisx.generate.dto.ConfigSetting;
import com.baomidou.plugin.idea.mybatisx.generate.dto.TemplateSettingDTO;
import com.baomidou.plugin.idea.mybatisx.generate.ui.CodeGenerateUI;
import com.baomidou.plugin.idea.mybatisx.generate.util.XmlUtils;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.ui.HelpTutorialButton;
import com.intellij.icons.AllIcons;
import com.intellij.ide.DataManager;
import com.intellij.ide.extensionResources.ExtensionsRootType;
import com.intellij.ide.scratch.ScratchFileService;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.extensions.PluginId;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.options.ConfigurationException;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManager;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.ui.JBColor;
import com.intellij.ui.JBSplitter;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.treeStructure.Tree;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import javax.swing.tree.TreeSelectionModel;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Rectangle;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 模板设置面板：树形浏览 + 元数据表单编辑 + 新建/复制/删除 + 在编辑器中打开。
 */
@Slf4j
public class TemplateSettingsPanel {

    private static final List<String> BUNDLED_TEMPLATES = List.of(
        "default-all", "default-empty", "mybatis-plus2", "mybatis-plus3",
        "mybatis-plus3-kotlin", "custom-model-swagger", "openapi3"
    );

    private final JPanel rootPanel = new ViewportWidthPanel();
    private final JButton newButton = new JButton();
    private final JButton copyButton = new JButton();
    private final JButton deleteButton = new JButton();
    private final JButton openInEditorButton = new JButton();

    private final Tree templateTree = new Tree();
    private final JLabel configNameLabel = new JLabel();
    private final JLabel configFileLabel = new JLabel();
    private final JLabel fileNameLabel = new JLabel();
    private final JLabel suffixLabel = new JLabel();
    private final JLabel packageNameLabel = new JLabel();
    private final JLabel encodingLabel = new JLabel();
    private final JLabel basePathLabel = new JLabel();

    private static final String CARD_EMPTY = "empty";
    private static final String CARD_NOTICE = "notice";

    private final JTextField configNameField = new JTextField(15);
    private final JTextField configFileField = new JTextField(15);
    private final JTextField fileNameField = new JTextField(15);
    private final JTextField suffixField = new JTextField(15);
    private final JTextField packageNameField = new JTextField(15);
    private final JTextField encodingField = new JTextField(15);
    private final JTextField basePathField = new JTextField(15);
    private final CardLayout domainNoticeCardLayout = new CardLayout();
    private final JPanel domainNoticeCardPanel = new JPanel(domainNoticeCardLayout);
    private final JPanel domainNoticePanel = new JPanel(new BorderLayout(8, 0));
    private final JTextArea domainNoticeArea = createDomainNoticeArea();
    private boolean domainNoticeVisible;

    private final HelpTutorialButton overviewHelpButton =
        new HelpTutorialButton("tutorial.template.overview.title", "tutorial.template.overview.body");
    private final HelpTutorialButton fileNameHelpButton =
        new HelpTutorialButton("tutorial.template.fileName.title", "tutorial.template.fileName.body");
    private final HelpTutorialButton basePathHelpButton =
        new HelpTutorialButton("tutorial.template.basePath.title", "tutorial.template.basePath.body");
    private final List<HelpTutorialButton> helpButtons = List.of(
        overviewHelpButton, fileNameHelpButton, basePathHelpButton
    );

    private File templatesDir;
    private Map<String, ConfigSetting> baselineMap = new LinkedHashMap<>();
    private Map<String, ConfigSetting> workingMap = new LinkedHashMap<>();
    private String currentTemplateName;
    private String currentConfigName;
    private boolean updatingFields;

    public TemplateSettingsPanel() {
        initUi();
    }

    public JComponent getRootPanel() {
        return rootPanel;
    }

    private void initUi() {
        rootPanel.setBorder(JBUI.Borders.empty(4));

        JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEFT, 5, 5));
        newButton.addActionListener(e -> createNewTemplate());
        copyButton.addActionListener(e -> copyTemplate());
        deleteButton.addActionListener(e -> deleteTemplate());
        toolbar.add(newButton);
        toolbar.add(copyButton);
        toolbar.add(deleteButton);
        toolbar.add(overviewHelpButton);

        templateTree.setRootVisible(false);
        templateTree.getSelectionModel().setSelectionMode(TreeSelectionModel.SINGLE_TREE_SELECTION);
        templateTree.addTreeSelectionListener(e -> onTreeSelection());

        JPanel metadataPanel = createMetadataPanel();
        metadataPanel.setMinimumSize(new Dimension(JBUI.scale(240), 0));

        JBScrollPane treeScrollPane = new JBScrollPane(templateTree);
        treeScrollPane.setPreferredSize(new Dimension(JBUI.scale(180), 0));
        treeScrollPane.setMinimumSize(new Dimension(JBUI.scale(140), 0));

        JBSplitter splitter = new JBSplitter(false, 0.28f);
        splitter.setFirstComponent(treeScrollPane);
        splitter.setSecondComponent(metadataPanel);

        rootPanel.add(toolbar, BorderLayout.NORTH);
        rootPanel.add(splitter, BorderLayout.CENTER);
    }

    private JPanel createMetadataPanel() {
        JPanel container = new JPanel(new BorderLayout());
        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(JBUI.Borders.empty(4, 12, 4, 4));
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = JBUI.insets(4);
        gbc.anchor = GridBagConstraints.WEST;
        gbc.fill = GridBagConstraints.HORIZONTAL;

        configNameField.setEditable(false);
        configFileField.setEditable(false);

        addFormRow(form, gbc, 0, configNameLabel, configNameField);
        addFormRow(form, gbc, 1, configFileLabel, configFileField);
        addFormRow(form, gbc, 2, HelpTutorialButton.wrap(fileNameLabel, fileNameHelpButton), fileNameField);
        addFormRow(form, gbc, 3, suffixLabel, suffixField);
        addFormRow(form, gbc, 4, packageNameLabel, packageNameField);
        addFormRow(form, gbc, 5, encodingLabel, encodingField);
        addFormRow(form, gbc, 6, HelpTutorialButton.wrap(basePathLabel, basePathHelpButton), basePathField);

        JPanel buttonRow = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        openInEditorButton.setEnabled(false);
        openInEditorButton.addActionListener(e -> openTemplateFile());
        buttonRow.add(openInEditorButton);
        gbc.gridx = 1;
        gbc.gridy = 7;
        gbc.weightx = 1;
        gbc.anchor = GridBagConstraints.EAST;
        form.add(buttonRow, gbc);

        JLabel noticeIconLabel = new JLabel(AllIcons.General.Information);
        noticeIconLabel.setVerticalAlignment(SwingConstants.TOP);
        domainNoticePanel.setBorder(JBUI.Borders.compound(
            JBUI.Borders.customLineTop(JBColor.border()),
            JBUI.Borders.emptyTop(8)
        ));
        domainNoticePanel.add(noticeIconLabel, BorderLayout.WEST);
        domainNoticePanel.add(domainNoticeArea, BorderLayout.CENTER);

        JPanel noticeWrapper = new JPanel(new BorderLayout());
        noticeWrapper.add(domainNoticePanel, BorderLayout.SOUTH);

        JPanel emptyCard = new JPanel();
        emptyCard.setPreferredSize(new Dimension(0, 0));
        emptyCard.setMinimumSize(new Dimension(0, 0));

        domainNoticeCardPanel.setPreferredSize(new Dimension(0, 0));
        domainNoticeCardPanel.setMinimumSize(new Dimension(0, 0));
        domainNoticeCardPanel.add(emptyCard, CARD_EMPTY);
        domainNoticeCardPanel.add(noticeWrapper, CARD_NOTICE);
        setDomainNoticeVisible(false);

        GridBagConstraints noticeGbc = new GridBagConstraints();
        noticeGbc.insets = JBUI.insets(12, 4, 4, 4);
        noticeGbc.gridx = 0;
        noticeGbc.gridy = 8;
        noticeGbc.gridwidth = 2;
        noticeGbc.weightx = 1;
        noticeGbc.weighty = 1;
        noticeGbc.fill = GridBagConstraints.BOTH;
        form.add(domainNoticeCardPanel, noticeGbc);

        container.add(form, BorderLayout.CENTER);
        return container;
    }

    private static JTextArea createDomainNoticeArea() {
        JTextArea area = new JTextArea();
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setEditable(false);
        area.setFocusable(false);
        area.setOpaque(false);
        area.setBorder(JBUI.Borders.empty());
        area.setFont(JBUI.Fonts.smallFont());
        area.setForeground(UIUtil.getContextHelpForeground());
        area.setColumns(1);
        area.setMinimumSize(new Dimension(0, 0));
        return area;
    }

    private void addFormRow(JPanel form, GridBagConstraints gbc, int y, JComponent label, JComponent field) {
        gbc.gridx = 0;
        gbc.gridy = y;
        gbc.weightx = 0;
        form.add(label, gbc);
        gbc.gridx = 1;
        gbc.gridy = y;
        gbc.weightx = 1;
        form.add(field, gbc);
    }

    public void applyTexts() {
        newButton.setText(MybatisXBundle.message("template.button.new"));
        copyButton.setText(MybatisXBundle.message("template.button.copy"));
        deleteButton.setText(MybatisXBundle.message("template.button.delete"));
        openInEditorButton.setText(MybatisXBundle.message("template.button.openInEditor"));

        configNameLabel.setText(MybatisXBundle.message("template.field.configName"));
        configFileLabel.setText(MybatisXBundle.message("template.field.configFile"));
        fileNameLabel.setText(MybatisXBundle.message("template.field.fileName"));
        suffixLabel.setText(MybatisXBundle.message("template.field.suffix"));
        packageNameLabel.setText(MybatisXBundle.message("template.field.packageName"));
        encodingLabel.setText(MybatisXBundle.message("template.field.encoding"));
        basePathLabel.setText(MybatisXBundle.message("template.field.basePath"));
        domainNoticeArea.setText(MybatisXBundle.message("template.notice.customDomain"));
        for (HelpTutorialButton helpButton : helpButtons) {
            helpButton.applyTexts();
        }
    }

    public void reset() {
        try {
            templatesDir = resolveTemplatesDir();
        } catch (IOException e) {
            log.warn("无法解析模板目录", e);
        }
        baselineMap = DefaultSettingsConfig.defaultSettings();
        workingMap = deepCopySettingsMap(baselineMap);
        currentTemplateName = null;
        currentConfigName = null;
        clearFields();
        rebuildTree(null, null);
    }

    public boolean isModified() {
        commitCurrentFields();
        for (Map.Entry<String, ConfigSetting> entry : workingMap.entrySet()) {
            ConfigSetting base = baselineMap.get(entry.getKey());
            if (base == null) {
                return true;
            }
            if (!dtoListsEqual(entry.getValue().getTemplateSettingDTOList(), base.getTemplateSettingDTOList())) {
                return true;
            }
        }
        return false;
    }

    public void apply() throws ConfigurationException {
        commitCurrentFields();
        for (Map.Entry<String, ConfigSetting> entry : workingMap.entrySet()) {
            String templateName = entry.getKey();
            ConfigSetting working = entry.getValue();
            ConfigSetting base = baselineMap.get(templateName);
            if (base != null && dtoListsEqual(working.getTemplateSettingDTOList(), base.getTemplateSettingDTOList())) {
                continue;
            }
            try {
                File metaFile = new File(working.getPath(), ".meta.xml");
                String xml = XmlUtils.writeTemplates(working.getTemplateSettingDTOList());
                Files.writeString(metaFile.toPath(), xml);
                log.info("模板元数据已保存: {}", metaFile.getAbsolutePath());
            } catch (IOException e) {
                log.error("保存模板元数据失败", e);
                throw new ConfigurationException(e.getMessage());
            }
        }
        baselineMap = deepCopySettingsMap(workingMap);
    }

    private void onTreeSelection() {
        commitCurrentFields();
        TreePath path = templateTree.getSelectionPath();
        if (path == null) {
            currentTemplateName = null;
            currentConfigName = null;
            clearFields();
            return;
        }
        if (path.getPathCount() == 2) {
            currentTemplateName = (String) ((DefaultMutableTreeNode) path.getPathComponent(1)).getUserObject();
            currentConfigName = null;
            clearFields();
            return;
        }
        if (path.getPathCount() < 3) {
            currentTemplateName = null;
            currentConfigName = null;
            clearFields();
            return;
        }
        currentTemplateName = (String) ((DefaultMutableTreeNode) path.getPathComponent(1)).getUserObject();
        currentConfigName = (String) ((DefaultMutableTreeNode) path.getPathComponent(2)).getUserObject();

        TemplateSettingDTO dto = findDto(workingMap, currentTemplateName, currentConfigName);
        if (dto == null) {
            clearFields();
            return;
        }
        updatingFields = true;
        try {
            configNameField.setText(nullToEmpty(dto.getConfigName()));
            configFileField.setText(nullToEmpty(dto.getConfigFile()));
            fileNameField.setText(nullToEmpty(dto.getFileName()));
            suffixField.setText(nullToEmpty(dto.getSuffix()));
            packageNameField.setText(nullToEmpty(dto.getPackageName()));
            encodingField.setText(nullToEmpty(dto.getEncoding()));
            basePathField.setText(nullToEmpty(dto.getBasePath()));
            setMetadataFieldsEnabled(true);
            openInEditorButton.setEnabled(dto.getConfigFile() != null && !dto.getConfigFile().isEmpty());
            setDomainNoticeVisible(isDomainTemplate(dto));
        } finally {
            updatingFields = false;
        }
    }

    private void setDomainNoticeVisible(boolean visible) {
        domainNoticeVisible = visible;
        domainNoticeCardLayout.show(domainNoticeCardPanel, visible ? CARD_NOTICE : CARD_EMPTY);
    }

    boolean isDomainNoticeVisible() {
        return domainNoticeVisible;
    }

    static boolean isDomainTemplate(@Nullable TemplateSettingDTO dto) {
        return dto != null && CodeGenerateUI.DOMAIN.equals(dto.getConfigName());
    }

    /**
     * 跟随外层 Settings 滚动视口宽度自适应，避免切换 Domain 说明时触发横向滚动条或挤压左侧树宽度。
     */
    private static final class ViewportWidthPanel extends JPanel implements Scrollable {
        private ViewportWidthPanel() {
            super(new BorderLayout(0, 6));
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
            return JBUI.scale(16);
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
            return JBUI.scale(64);
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return getParent() != null && getPreferredSize().height <= getParent().getHeight();
        }
    }

    private void commitCurrentFields() {
        if (updatingFields || currentTemplateName == null || currentConfigName == null) {
            return;
        }
        TemplateSettingDTO dto = findDto(workingMap, currentTemplateName, currentConfigName);
        if (dto == null) {
            return;
        }
        dto.setFileName(fileNameField.getText());
        dto.setSuffix(suffixField.getText());
        dto.setPackageName(packageNameField.getText());
        dto.setEncoding(encodingField.getText());
        dto.setBasePath(basePathField.getText());
    }

    private void clearFields() {
        updatingFields = true;
        try {
            configNameField.setText("");
            configFileField.setText("");
            fileNameField.setText("");
            suffixField.setText("");
            packageNameField.setText("");
            encodingField.setText("");
            basePathField.setText("");
            setMetadataFieldsEnabled(false);
            openInEditorButton.setEnabled(false);
            setDomainNoticeVisible(false);
        } finally {
            updatingFields = false;
        }
    }

    private void setMetadataFieldsEnabled(boolean enabled) {
        fileNameField.setEnabled(enabled);
        suffixField.setEnabled(enabled);
        packageNameField.setEnabled(enabled);
        encodingField.setEnabled(enabled);
        basePathField.setEnabled(enabled);
    }

    private void rebuildTree(@Nullable String selectTemplate, @Nullable String selectConfig) {
        DefaultMutableTreeNode root = new DefaultMutableTreeNode("Templates");
        DefaultMutableTreeNode targetNode = null;
        for (Map.Entry<String, ConfigSetting> entry : workingMap.entrySet()) {
            DefaultMutableTreeNode templateNode = new DefaultMutableTreeNode(entry.getKey());
            if (entry.getKey().equals(selectTemplate) && selectConfig == null) {
                targetNode = templateNode;
            }
            for (TemplateSettingDTO dto : entry.getValue().getTemplateSettingDTOList()) {
                DefaultMutableTreeNode configNode = new DefaultMutableTreeNode(dto.getConfigName());
                templateNode.add(configNode);
                if (entry.getKey().equals(selectTemplate) && dto.getConfigName().equals(selectConfig)) {
                    targetNode = configNode;
                }
            }
            root.add(templateNode);
        }
        templateTree.setModel(new DefaultTreeModel(root));
        if (targetNode != null) {
            TreePath treePath = new TreePath(targetNode.getPath());
            templateTree.setSelectionPath(treePath);
            templateTree.scrollPathToVisible(treePath);
        } else if (root.getChildCount() > 0) {
            templateTree.expandRow(0);
        }
    }

    private void createNewTemplate() {
        String name = Messages.showInputDialog(
            rootPanel,
            MybatisXBundle.message("template.dialog.name"),
            MybatisXBundle.message("template.dialog.newTitle"),
            Messages.getQuestionIcon()
        );
        if (name == null || name.isBlank()) {
            return;
        }
        name = name.trim();
        if (!isSafeName(name)) {
            Messages.showErrorDialog(
                rootPanel,
                MybatisXBundle.message("template.dialog.invalidName"),
                MybatisXBundle.message("template.dialog.newTitle")
            );
            return;
        }
        if (workingMap.containsKey(name)) {
            Messages.showErrorDialog(
                rootPanel,
                MybatisXBundle.message("template.dialog.exists", name),
                MybatisXBundle.message("template.dialog.newTitle")
            );
            return;
        }
        String sourceName = currentTemplateName != null ? currentTemplateName : "mybatis-plus3";
        copyTemplateFolder(sourceName, name);
        reloadAfterDiskChange(name);
        Messages.showInfoMessage(
            rootPanel,
            MybatisXBundle.message("template.dialog.created", name),
            MybatisXBundle.message("template.dialog.newTitle")
        );
    }

    private void copyTemplate() {
        if (currentTemplateName == null) {
            return;
        }
        String name = Messages.showInputDialog(
            rootPanel,
            MybatisXBundle.message("template.dialog.name"),
            MybatisXBundle.message("template.dialog.copyTitle"),
            Messages.getQuestionIcon()
        );
        if (name == null || name.isBlank()) {
            return;
        }
        name = name.trim();
        if (!isSafeName(name)) {
            Messages.showErrorDialog(
                rootPanel,
                MybatisXBundle.message("template.dialog.invalidName"),
                MybatisXBundle.message("template.dialog.copyTitle")
            );
            return;
        }
        if (workingMap.containsKey(name)) {
            Messages.showErrorDialog(
                rootPanel,
                MybatisXBundle.message("template.dialog.exists", name),
                MybatisXBundle.message("template.dialog.copyTitle")
            );
            return;
        }
        copyTemplateFolder(currentTemplateName, name);
        reloadAfterDiskChange(name);
        Messages.showInfoMessage(
            rootPanel,
            MybatisXBundle.message("template.dialog.copied", name),
            MybatisXBundle.message("template.dialog.copyTitle")
        );
    }

    private void deleteTemplate() {
        if (currentTemplateName == null) {
            return;
        }
        if (BUNDLED_TEMPLATES.contains(currentTemplateName)) {
            Messages.showErrorDialog(
                rootPanel,
                MybatisXBundle.message("template.dialog.builtinProtected"),
                MybatisXBundle.message("template.dialog.deleteTitle")
            );
            return;
        }
        int rc = Messages.showYesNoDialog(
            rootPanel,
            MybatisXBundle.message("template.dialog.confirmDelete", currentTemplateName),
            MybatisXBundle.message("template.dialog.deleteTitle"),
            Messages.getQuestionIcon()
        );
        if (rc != Messages.YES) {
            return;
        }
        if (templatesDir != null) {
            File dir = new File(templatesDir, currentTemplateName);
            deleteRecursively(dir.toPath());
        }
        reloadAfterDiskChange(null);
    }

    private void reloadAfterDiskChange(@Nullable String selectTemplate) {
        commitCurrentFields();
        Map<String, ConfigSetting> diskMap = DefaultSettingsConfig.defaultSettings();
        baselineMap = diskMap;
        // Preserve any uncommitted metadata edits on remaining existing templates
        Map<String, ConfigSetting> nextWorking = deepCopySettingsMap(diskMap);
        for (Map.Entry<String, ConfigSetting> entry : workingMap.entrySet()) {
            if (nextWorking.containsKey(entry.getKey())) {
                nextWorking.put(entry.getKey(), entry.getValue());
            }
        }
        workingMap = nextWorking;
        currentTemplateName = null;
        currentConfigName = null;
        clearFields();
        rebuildTree(selectTemplate, null);
    }

    private void copyTemplateFolder(String sourceName, String targetName) {
        if (templatesDir == null) {
            return;
        }
        try {
            File sourceDir = new File(templatesDir, sourceName);
            File targetDir = new File(templatesDir, targetName);
            if (!targetDir.exists()) {
                targetDir.mkdirs();
            }
            File[] files = sourceDir.listFiles();
            if (files != null) {
                for (File f : files) {
                    if (f.isFile()) {
                        Files.copy(f.toPath(), new File(targetDir, f.getName()).toPath(), StandardCopyOption.REPLACE_EXISTING);
                    }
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
                    try {
                        Files.deleteIfExists(p);
                    } catch (IOException ignored) {
                    }
                });
        } catch (IOException ignored) {
        }
    }

    private void openTemplateFile() {
        if (currentTemplateName == null || currentConfigName == null) {
            return;
        }
        ConfigSetting cs = workingMap.get(currentTemplateName);
        if (cs == null) {
            return;
        }
        TemplateSettingDTO dto = findDto(workingMap, currentTemplateName, currentConfigName);
        if (dto == null || dto.getConfigFile() == null) {
            return;
        }
        Project project = resolveActiveProject();
        if (project == null) {
            return;
        }
        File file = new File(cs.getPath(), dto.getConfigFile());
        VirtualFile vf = LocalFileSystem.getInstance().refreshAndFindFileByIoFile(file);
        if (vf != null) {
            FileEditorManager.getInstance(project).openFile(vf, true);
        }
    }

    private @Nullable Project resolveActiveProject() {
        Project project = CommonDataKeys.PROJECT.getData(DataManager.getInstance().getDataContext(rootPanel));
        if (project != null && !project.isDisposed()) {
            return project;
        }
        for (Project open : ProjectManager.getInstance().getOpenProjects()) {
            if (!open.isDisposed()) {
                return open;
            }
        }
        return null;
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

    private static boolean isSafeName(String name) {
        return !name.contains("..") && !name.contains("/") && !name.contains("\\");
    }

    private static @Nullable TemplateSettingDTO findDto(Map<String, ConfigSetting> map,
                                                        String templateName,
                                                        String configName) {
        ConfigSetting cs = map.get(templateName);
        if (cs == null || cs.getTemplateSettingDTOList() == null) {
            return null;
        }
        for (TemplateSettingDTO dto : cs.getTemplateSettingDTOList()) {
            if (Objects.equals(dto.getConfigName(), configName)) {
                return dto;
            }
        }
        return null;
    }

    private static Map<String, ConfigSetting> deepCopySettingsMap(Map<String, ConfigSetting> source) {
        Map<String, ConfigSetting> copy = new LinkedHashMap<>();
        for (Map.Entry<String, ConfigSetting> entry : source.entrySet()) {
            ConfigSetting cs = entry.getValue();
            ConfigSetting csCopy = new ConfigSetting();
            csCopy.setName(cs.getName());
            csCopy.setPath(cs.getPath());
            List<TemplateSettingDTO> dtoCopies = new ArrayList<>();
            if (cs.getTemplateSettingDTOList() != null) {
                for (TemplateSettingDTO dto : cs.getTemplateSettingDTOList()) {
                    TemplateSettingDTO d = new TemplateSettingDTO();
                    d.setConfigName(dto.getConfigName());
                    d.setConfigFile(dto.getConfigFile());
                    d.setFileName(dto.getFileName());
                    d.setSuffix(dto.getSuffix());
                    d.setPackageName(dto.getPackageName());
                    d.setEncoding(dto.getEncoding());
                    d.setBasePath(dto.getBasePath());
                    d.setExistsFileNames(dto.getExistsFileNames());
                    dtoCopies.add(d);
                }
            }
            csCopy.setTemplateSettingDTOList(dtoCopies);
            copy.put(entry.getKey(), csCopy);
        }
        return copy;
    }

    private static boolean dtoListsEqual(@Nullable List<TemplateSettingDTO> a, @Nullable List<TemplateSettingDTO> b) {
        if (a == b) return true;
        if (a == null || b == null || a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) {
            TemplateSettingDTO d1 = a.get(i);
            TemplateSettingDTO d2 = b.get(i);
            if (!Objects.equals(nullToEmpty(d1.getConfigName()), nullToEmpty(d2.getConfigName()))
                || !Objects.equals(nullToEmpty(d1.getConfigFile()), nullToEmpty(d2.getConfigFile()))
                || !Objects.equals(nullToEmpty(d1.getFileName()), nullToEmpty(d2.getFileName()))
                || !Objects.equals(nullToEmpty(d1.getSuffix()), nullToEmpty(d2.getSuffix()))
                || !Objects.equals(nullToEmpty(d1.getPackageName()), nullToEmpty(d2.getPackageName()))
                || !Objects.equals(nullToEmpty(d1.getEncoding()), nullToEmpty(d2.getEncoding()))
                || !Objects.equals(nullToEmpty(d1.getBasePath()), nullToEmpty(d2.getBasePath()))) {
                return false;
            }
        }
        return true;
    }

    private static @NotNull String nullToEmpty(@Nullable String value) {
        return value == null ? "" : value;
    }
}
