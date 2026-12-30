package com.baomidou.plugin.idea.mybatisx.sqlconvert.ui;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.ResultSelectionData;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.dto.DtoCodeGenerator;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.dto.DtoCodeGenerator.DtoClassOptions;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.dto.DtoCodeGenerator.DtoGenerationOptions;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.dto.DtoFieldSpec;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.dto.DtoGenerationStyle;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.dto.DtoListWrapper;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.dto.DtoPsiHelper;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.dto.DtoTargetSpec;
import com.intellij.ide.highlighter.JavaFileType;
import com.intellij.ide.util.PackageChooserDialog;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.ide.util.TreeClassChooser;
import com.intellij.ide.util.TreeClassChooserFactory;
import com.intellij.openapi.editor.ex.EditorEx;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.ui.TextFieldWithBrowseButton;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiDirectory;
import com.intellij.psi.PsiPackage;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.ui.EditorTextField;
import com.intellij.ui.JBColor;
import com.intellij.ui.SimpleListCellRenderer;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBRadioButton;
import com.intellij.ui.components.JBTabbedPane;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.util.List;
import java.util.Map;

/**
 * Configuration and live preview dialog for copying query result rows as Java DTO instantiation code.
 * Supports both creating a brand-new DTO (with optional {@code .java} file creation) and matching an
 * existing project DTO class via PSI inspection.
 */
public class DtoCopyDialog extends DialogWrapper {

    private static final String PREF_PREFIX = "mybatisx.sqlConvert.dtoCopy.";
    private static final String PREF_MODE = PREF_PREFIX + "mode";
    private static final String PREF_PACKAGE = PREF_PREFIX + "package";
    private static final String PREF_EXISTING_FQN = PREF_PREFIX + "existingFqn";
    private static final String PREF_STYLE = PREF_PREFIX + "style";
    private static final String PREF_LIST_WRAPPER = PREF_PREFIX + "listWrapper";
    private static final String PREF_INCLUDE_NULLS = PREF_PREFIX + "includeNulls";
    private static final String PREF_USE_LOMBOK = PREF_PREFIX + "useLombok";
    private static final String PREF_GENERATE_BUILDER = PREF_PREFIX + "generateBuilder";

    private static final String CARD_NEW = "NEW";
    private static final String CARD_EXISTING = "EXISTING";

    private static final Color SUCCESS_FG = new JBColor(new Color(0x1A7F37), new Color(0x57AB5A));
    private static final Color WARNING_FG = new JBColor(new Color(0x9A6700), new Color(0xE3B341));
    private static final Color ERROR_FG = new JBColor(new Color(0xCF222E), new Color(0xF85149));

    private final @NotNull Project project;
    private final @NotNull ResultSelectionData selection;
    private final @Nullable VirtualFile hintFile;
    private final @Nullable Map<String, Map<String, String>> commentsByTable;
    private final @NotNull List<DtoFieldSpec> newDtoFields;

    // Mode switch
    private final JBRadioButton newModeRadio = new JBRadioButton(MybatisXBundle.message("sqlConvert.dto.mode.new"));
    private final JBRadioButton existingModeRadio = new JBRadioButton(MybatisXBundle.message("sqlConvert.dto.mode.existing"));
    private final CardLayout modeCardLayout = new CardLayout();
    private final JPanel modeCardPanel = new JPanel(modeCardLayout);

    // New DTO controls
    private final JBTextField newClassNameField = new JBTextField();
    private final TextFieldWithBrowseButton packageField = new TextFieldWithBrowseButton();
    private final JBCheckBox useLombokCheckBox = new JBCheckBox(MybatisXBundle.message("sqlConvert.dto.option.useLombok"));
    private final JBCheckBox generateBuilderCheckBox = new JBCheckBox(MybatisXBundle.message("sqlConvert.dto.option.generateBuilder"));
    private final JButton createFileButton = new JButton(MybatisXBundle.message("sqlConvert.dto.action.createFile"));
    private @Nullable PsiDirectory selectedPackageDir;

    // Existing DTO controls
    private final TextFieldWithBrowseButton existingClassField = new TextFieldWithBrowseButton();
    private final JBLabel existingSummaryLabel = new JBLabel(" ");
    private @Nullable DtoTargetSpec inspectedExistingTarget;

    // Shared generation options
    private final ComboBox<DtoGenerationStyle> styleCombo = new ComboBox<>(DtoGenerationStyle.values());
    private final ComboBox<DtoListWrapper> listWrapperCombo = new ComboBox<>(DtoListWrapper.values());
    private final JBCheckBox includeNullsCheckBox = new JBCheckBox(MybatisXBundle.message("sqlConvert.dto.option.includeNulls"));

    // Preview editors
    private final EditorTextField instantiationPreview;
    private final EditorTextField classDefPreview;
    private final JBTabbedPane previewTabs = new JBTabbedPane();
    private final JBLabel statusLabel = new JBLabel(" ");

    private boolean suppressAutoUpdate;
    private @NotNull String generatedInstantiationCode = "";
    private @NotNull String generatedClassSource = "";

    public DtoCopyDialog(@NotNull Project project,
                         @NotNull ResultSelectionData selection,
                         @Nullable String methodName,
                         @Nullable VirtualFile hintFile,
                         @Nullable Map<String, Map<String, String>> commentsByTable) {
        super(project, true);
        this.project = project;
        this.selection = selection;
        this.hintFile = hintFile;
        this.commentsByTable = commentsByTable;
        this.newDtoFields = DtoCodeGenerator.buildFieldsForNewDto(selection, commentsByTable);

        this.instantiationPreview = createJavaPreviewEditor(project);
        this.classDefPreview = createJavaPreviewEditor(project);

        setTitle(MybatisXBundle.message("sqlConvert.dto.dialog.title"));
        setOKButtonText(MybatisXBundle.message("sqlConvert.dto.action.copy"));
        setCancelButtonText(MybatisXBundle.message("sqlConvert.dto.action.cancel"));

        initControls(methodName);
        loadPreferences();
        init();
        refreshPreview();
    }

    public @NotNull String getGeneratedInstantiationCode() {
        return generatedInstantiationCode;
    }

    public @NotNull String getTargetClassName() {
        DtoTargetSpec spec = buildActiveTargetSpec();
        return spec != null ? spec.className() : "";
    }

    private void initControls(@Nullable String methodName) {
        ButtonGroup modeGroup = new ButtonGroup();
        modeGroup.add(newModeRadio);
        modeGroup.add(existingModeRadio);

        String inferredName = DtoCodeGenerator.inferDefaultClassName(selection.getTableName(), methodName);
        newClassNameField.setText(inferredName);
        newClassNameField.setColumns(24);
        newClassNameField.getEmptyText().setText("QueryResultDTO");

        packageField.addActionListener(e -> choosePackage());
        existingClassField.addActionListener(e -> chooseExistingClass());
        existingClassField.getTextField().getDocument().addDocumentListener(new SimpleDocListener(() -> {
            if (!suppressAutoUpdate) {
                inspectTypedExistingClass(false);
            }
        }));

        newClassNameField.getDocument().addDocumentListener(new SimpleDocListener(this::refreshPreview));
        packageField.getTextField().getDocument().addDocumentListener(new SimpleDocListener(() -> {
            selectedPackageDir = null;
            refreshPreview();
        }));

        styleCombo.setRenderer(SimpleListCellRenderer.create((label, value, index) -> {
            if (value == null) {
                return;
            }
            String text = switch (value) {
                case SETTER -> MybatisXBundle.message("sqlConvert.dto.style.setter");
                case BUILDER -> MybatisXBundle.message("sqlConvert.dto.style.builder");
                case CONSTRUCTOR -> MybatisXBundle.message("sqlConvert.dto.style.constructor");
            };
            label.setText(text);
        }));

        listWrapperCombo.setRenderer(SimpleListCellRenderer.create((label, value, index) -> {
            if (value == null) {
                return;
            }
            label.setText(value.getFactoryExpression() + "(...)");
        }));
        listWrapperCombo.setEnabled(selection.getRowCount() > 1);

        newModeRadio.addActionListener(e -> onModeChanged());
        existingModeRadio.addActionListener(e -> onModeChanged());
        styleCombo.addActionListener(e -> {
            if (!suppressAutoUpdate) {
                refreshPreview();
            }
        });
        listWrapperCombo.addActionListener(e -> {
            if (!suppressAutoUpdate) {
                refreshPreview();
            }
        });
        includeNullsCheckBox.addActionListener(e -> refreshPreview());
        useLombokCheckBox.addActionListener(e -> {
            generateBuilderCheckBox.setEnabled(useLombokCheckBox.isSelected());
            refreshPreview();
        });
        generateBuilderCheckBox.addActionListener(e -> refreshPreview());
        createFileButton.addActionListener(e -> onCreateDtoFile());
    }

    private void loadPreferences() {
        PropertiesComponent props = PropertiesComponent.getInstance(project);
        String savedMode = props.getValue(PREF_MODE, CARD_NEW);
        String savedPackage = props.getValue(PREF_PACKAGE, "");
        String savedFqn = props.getValue(PREF_EXISTING_FQN, "");
        String savedStyle = props.getValue(PREF_STYLE, DtoGenerationStyle.BUILDER.name());
        String savedWrapper = props.getValue(PREF_LIST_WRAPPER, DtoListWrapper.LIST_OF.name());

        suppressAutoUpdate = true;
        try {
            packageField.setText(savedPackage);
            existingClassField.setText(savedFqn);
            useLombokCheckBox.setSelected(props.getBoolean(PREF_USE_LOMBOK, true));
            generateBuilderCheckBox.setSelected(props.getBoolean(PREF_GENERATE_BUILDER, true));
            generateBuilderCheckBox.setEnabled(useLombokCheckBox.isSelected());
            includeNullsCheckBox.setSelected(props.getBoolean(PREF_INCLUDE_NULLS, false));

            try {
                styleCombo.setSelectedItem(DtoGenerationStyle.valueOf(savedStyle));
            } catch (IllegalArgumentException ignored) {
                styleCombo.setSelectedItem(DtoGenerationStyle.BUILDER);
            }
            try {
                listWrapperCombo.setSelectedItem(DtoListWrapper.valueOf(savedWrapper));
            } catch (IllegalArgumentException ignored) {
                listWrapperCombo.setSelectedItem(DtoListWrapper.LIST_OF);
            }

            if (CARD_EXISTING.equals(savedMode)) {
                existingModeRadio.setSelected(true);
            } else {
                newModeRadio.setSelected(true);
            }
        } finally {
            suppressAutoUpdate = false;
        }

        if (existingModeRadio.isSelected() && !savedFqn.isBlank()) {
            inspectTypedExistingClass(false);
        }
        onModeChanged();
    }

    private void savePreferences() {
        PropertiesComponent props = PropertiesComponent.getInstance(project);
        props.setValue(PREF_MODE, existingModeRadio.isSelected() ? CARD_EXISTING : CARD_NEW);
        props.setValue(PREF_PACKAGE, packageField.getText().trim());
        props.setValue(PREF_EXISTING_FQN, existingClassField.getText().trim());
        DtoGenerationStyle style = (DtoGenerationStyle) styleCombo.getSelectedItem();
        if (style != null) {
            props.setValue(PREF_STYLE, style.name());
        }
        DtoListWrapper wrapper = (DtoListWrapper) listWrapperCombo.getSelectedItem();
        if (wrapper != null) {
            props.setValue(PREF_LIST_WRAPPER, wrapper.name());
        }
        props.setValue(PREF_INCLUDE_NULLS, includeNullsCheckBox.isSelected());
        props.setValue(PREF_USE_LOMBOK, useLombokCheckBox.isSelected());
        props.setValue(PREF_GENERATE_BUILDER, generateBuilderCheckBox.isSelected());
    }

    @Override
    protected @Nullable JComponent createCenterPanel() {
        JPanel root = new JPanel(new BorderLayout(0, JBUI.scale(8)));
        root.setPreferredSize(JBUI.size(760, 560));

        // Top config panel
        JPanel top = new JPanel(new GridBagLayout());
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = JBUI.insets(2, 0, 2, 0);
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.weightx = 1.0;
        gbc.gridx = 0;

        // Row 0: mode switch
        JPanel modeRow = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(10), 0));
        modeRow.add(new JBLabel(MybatisXBundle.message("sqlConvert.dto.mode.label")));
        modeRow.add(newModeRadio);
        modeRow.add(existingModeRadio);
        JBLabel selectionInfo = new JBLabel(MybatisXBundle.message(
            "sqlConvert.dto.selectionInfo",
            selection.getRowCount(),
            selection.getColumnCount()
        ));
        selectionInfo.setForeground(JBColor.GRAY);
        modeRow.add(selectionInfo);
        gbc.gridy = 0;
        top.add(modeRow, gbc);

        // Row 1: mode-specific card
        modeCardPanel.add(buildNewDtoPanel(), CARD_NEW);
        modeCardPanel.add(buildExistingDtoPanel(), CARD_EXISTING);
        gbc.gridy = 1;
        gbc.insets = JBUI.insets(4, 0, 4, 0);
        top.add(modeCardPanel, gbc);

        // Row 2: shared options bar
        JPanel optionsRow = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(10), 0));
        optionsRow.add(new JBLabel(MybatisXBundle.message("sqlConvert.dto.style.label")));
        optionsRow.add(styleCombo);
        optionsRow.add(new JBLabel(MybatisXBundle.message("sqlConvert.dto.listWrapper.label")));
        optionsRow.add(listWrapperCombo);
        optionsRow.add(includeNullsCheckBox);
        gbc.gridy = 2;
        gbc.insets = JBUI.insets(2, 0, 4, 0);
        top.add(optionsRow, gbc);

        root.add(top, BorderLayout.NORTH);

        // Center preview tabs
        previewTabs.addTab(MybatisXBundle.message("sqlConvert.dto.tab.instantiation"), instantiationPreview);
        previewTabs.addTab(MybatisXBundle.message("sqlConvert.dto.tab.classDef"), classDefPreview);
        root.add(previewTabs, BorderLayout.CENTER);

        // Status line
        statusLabel.setBorder(JBUI.Borders.emptyTop(2));
        root.add(statusLabel, BorderLayout.SOUTH);
        return root;
    }

    private @NotNull JPanel buildNewDtoPanel() {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBorder(JBUI.Borders.compound(
            JBUI.Borders.customLine(JBColor.border(), 1),
            JBUI.Borders.empty(8, 10)
        ));
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = JBUI.insets(3, 4);
        gbc.fill = GridBagConstraints.HORIZONTAL;

        gbc.gridx = 0;
        gbc.gridy = 0;
        gbc.weightx = 0;
        panel.add(new JBLabel(MybatisXBundle.message("sqlConvert.dto.new.className")), gbc);

        gbc.gridx = 1;
        gbc.weightx = 0.4;
        panel.add(newClassNameField, gbc);

        gbc.gridx = 2;
        gbc.weightx = 0;
        panel.add(new JBLabel(MybatisXBundle.message("sqlConvert.dto.new.package")), gbc);

        gbc.gridx = 3;
        gbc.weightx = 0.6;
        panel.add(packageField, gbc);

        JPanel subRow = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(10), 0));
        subRow.add(useLombokCheckBox);
        subRow.add(generateBuilderCheckBox);
        subRow.add(createFileButton);

        gbc.gridx = 0;
        gbc.gridy = 1;
        gbc.gridwidth = 4;
        gbc.weightx = 1.0;
        panel.add(subRow, gbc);
        return panel;
    }

    private @NotNull JPanel buildExistingDtoPanel() {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBorder(JBUI.Borders.compound(
            JBUI.Borders.customLine(JBColor.border(), 1),
            JBUI.Borders.empty(8, 10)
        ));
        GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = JBUI.insets(3, 4);
        gbc.fill = GridBagConstraints.HORIZONTAL;

        gbc.gridx = 0;
        gbc.gridy = 0;
        gbc.weightx = 0;
        panel.add(new JBLabel(MybatisXBundle.message("sqlConvert.dto.existing.class")), gbc);

        gbc.gridx = 1;
        gbc.weightx = 1.0;
        panel.add(existingClassField, gbc);

        gbc.gridx = 0;
        gbc.gridy = 1;
        gbc.gridwidth = 2;
        gbc.weightx = 1.0;
        existingSummaryLabel.setForeground(JBColor.GRAY);
        panel.add(existingSummaryLabel, gbc);
        return panel;
    }

    private void onModeChanged() {
        boolean isExisting = existingModeRadio.isSelected();
        modeCardLayout.show(modeCardPanel, isExisting ? CARD_EXISTING : CARD_NEW);
        if (previewTabs.getTabCount() > 1) {
            previewTabs.setEnabledAt(1, !isExisting);
            if (isExisting && previewTabs.getSelectedIndex() == 1) {
                previewTabs.setSelectedIndex(0);
            }
        }
        refreshPreview();
    }

    private void choosePackage() {
        PackageChooserDialog chooser = new PackageChooserDialog(
            MybatisXBundle.message("sqlConvert.dto.new.choosePackageTitle"),
            project
        );
        String current = packageField.getText().trim();
        if (!current.isEmpty()) {
            chooser.selectPackage(current);
        }
        if (chooser.showAndGet()) {
            PsiPackage pkg = chooser.getSelectedPackage();
            if (pkg != null) {
                packageField.setText(pkg.getQualifiedName());
                PsiDirectory[] dirs = pkg.getDirectories(GlobalSearchScope.projectScope(project));
                selectedPackageDir = dirs.length > 0 ? dirs[0] : null;
                refreshPreview();
            }
        }
    }

    private void chooseExistingClass() {
        TreeClassChooser chooser = TreeClassChooserFactory.getInstance(project)
            .createNoInnerClassesScopeChooser(
                MybatisXBundle.message("sqlConvert.dto.existing.chooseClassTitle"),
                GlobalSearchScope.projectScope(project),
                psiClass -> !psiClass.isInterface() && !psiClass.isEnum() && !psiClass.isAnnotationType(),
                null
            );
        chooser.showDialog();
        PsiClass selected = chooser.getSelected();
        if (selected != null && selected.getQualifiedName() != null) {
            suppressAutoUpdate = true;
            try {
                existingClassField.setText(selected.getQualifiedName());
            } finally {
                suppressAutoUpdate = false;
            }
            applyInspectedClass(selected, true);
        }
    }

    private void inspectTypedExistingClass(boolean applyRecommendedStyle) {
        String fqn = existingClassField.getText().trim();
        if (fqn.isEmpty()) {
            inspectedExistingTarget = null;
            existingSummaryLabel.setText(MybatisXBundle.message("sqlConvert.dto.existing.emptyHint"));
            existingSummaryLabel.setForeground(JBColor.GRAY);
            refreshPreview();
            return;
        }
        PsiClass psiClass = DtoPsiHelper.findClass(project, fqn);
        if (psiClass == null) {
            inspectedExistingTarget = null;
            existingSummaryLabel.setText(MybatisXBundle.message("sqlConvert.dto.existing.notFound", fqn));
            existingSummaryLabel.setForeground(WARNING_FG);
            refreshPreview();
            return;
        }
        applyInspectedClass(psiClass, applyRecommendedStyle);
    }

    private void applyInspectedClass(@NotNull PsiClass psiClass, boolean applyRecommendedStyle) {
        DtoTargetSpec spec = DtoPsiHelper.inspectExistingClass(psiClass, selection);
        this.inspectedExistingTarget = spec;
        if (applyRecommendedStyle) {
            suppressAutoUpdate = true;
            try {
                styleCombo.setSelectedItem(spec.recommendedStyle());
            } finally {
                suppressAutoUpdate = false;
            }
        }
        String featureTag = spec.isRecord()
            ? "Record"
            : spec.hasBuilder()
                ? "@Builder"
                : spec.recommendedStyle() == DtoGenerationStyle.SETTER ? "Setter" : "AllArgs";
        existingSummaryLabel.setText(MybatisXBundle.message(
            "sqlConvert.dto.existing.summary",
            spec.matchedColumnCount(),
            spec.totalResultColumns(),
            featureTag
        ));
        existingSummaryLabel.setForeground(spec.matchedColumnCount() > 0 ? SUCCESS_FG : WARNING_FG);
        refreshPreview();
    }

    private void onCreateDtoFile() {
        String className = newClassNameField.getText().trim();
        if (className.isEmpty()) {
            setStatus(MybatisXBundle.message("sqlConvert.dto.error.emptyClassName"), ERROR_FG);
            newClassNameField.requestFocusInWindow();
            return;
        }
        String safeClassName = DtoCodeGenerator.sanitizeIdentifier(DtoCodeGenerator.toPascalCase(className));
        if (!safeClassName.equals(className)) {
            newClassNameField.setText(safeClassName);
            className = safeClassName;
        }
        String pkg = packageField.getText().trim();
        DtoTargetSpec spec = buildNewTargetSpec(className, pkg);
        String source = DtoCodeGenerator.generateDtoClassSource(spec, currentClassOptions());

        DtoPsiHelper.CreateFileResult result = DtoPsiHelper.createDtoJavaFile(
            project, selectedPackageDir, hintFile, pkg, className, source, false
        );
        if (result.status() == DtoPsiHelper.CreateStatus.ALREADY_EXISTS) {
            int confirm = Messages.showYesNoDialog(
                project,
                MybatisXBundle.message("sqlConvert.dto.file.overwriteConfirm", className + ".java"),
                MybatisXBundle.message("sqlConvert.dto.dialog.title"),
                Messages.getQuestionIcon()
            );
            if (confirm != Messages.YES) {
                return;
            }
            result = DtoPsiHelper.createDtoJavaFile(
                project, selectedPackageDir, hintFile, pkg, className, source, true
            );
        }
        if (result.status() == DtoPsiHelper.CreateStatus.CREATED || result.status() == DtoPsiHelper.CreateStatus.OVERWRITTEN) {
            setStatus(MybatisXBundle.message("sqlConvert.dto.file.created", className + ".java"), SUCCESS_FG);
            DtoPsiHelper.openFileInEditor(project, result.file());
        } else {
            setStatus(MybatisXBundle.message("sqlConvert.dto.file.failed",
                result.message() != null ? result.message() : "unknown error"), ERROR_FG);
        }
    }

    private void refreshPreview() {
        DtoTargetSpec spec = buildActiveTargetSpec();
        if (spec == null) {
            generatedInstantiationCode = "";
            generatedClassSource = "";
            instantiationPreview.setText(MybatisXBundle.message("sqlConvert.dto.preview.noTarget"));
            classDefPreview.setText("");
            setOKActionEnabled(false);
            return;
        }
        DtoGenerationOptions options = new DtoGenerationOptions(
            listWrapperCombo.getSelectedItem() instanceof DtoListWrapper w ? w : DtoListWrapper.LIST_OF,
            includeNullsCheckBox.isSelected()
        );
        generatedInstantiationCode = DtoCodeGenerator.generateInstantiationCode(selection, spec, options);
        instantiationPreview.setText(generatedInstantiationCode);

        if (!existingModeRadio.isSelected()) {
            generatedClassSource = DtoCodeGenerator.generateDtoClassSource(spec, currentClassOptions());
            classDefPreview.setText(generatedClassSource);
        } else {
            generatedClassSource = "";
            classDefPreview.setText("");
        }

        boolean canCopy = !spec.fields().isEmpty() && !generatedInstantiationCode.isBlank();
        setOKActionEnabled(canCopy);
    }

    private @Nullable DtoTargetSpec buildActiveTargetSpec() {
        DtoGenerationStyle style = styleCombo.getSelectedItem() instanceof DtoGenerationStyle s
            ? s
            : DtoGenerationStyle.SETTER;
        if (existingModeRadio.isSelected()) {
            if (inspectedExistingTarget == null) {
                return null;
            }
            return inspectedExistingTarget.withStyle(style);
        }
        String className = newClassNameField.getText().trim();
        if (className.isEmpty()) {
            return null;
        }
        return buildNewTargetSpec(className, packageField.getText().trim()).withStyle(style);
    }

    private @NotNull DtoTargetSpec buildNewTargetSpec(@NotNull String className, @NotNull String packageName) {
        DtoGenerationStyle style = styleCombo.getSelectedItem() instanceof DtoGenerationStyle s
            ? s
            : DtoGenerationStyle.BUILDER;
        boolean useLombok = useLombokCheckBox.isSelected();
        boolean genBuilder = useLombok && generateBuilderCheckBox.isSelected();
        return new DtoTargetSpec(
            className,
            packageName.isEmpty() ? null : packageName,
            false,
            style,
            genBuilder ? DtoGenerationStyle.BUILDER : DtoGenerationStyle.SETTER,
            genBuilder,
            true,
            genBuilder,
            false,
            List.of(),
            newDtoFields,
            selection.getColumnCount(),
            newDtoFields.size()
        );
    }

    private @NotNull DtoClassOptions currentClassOptions() {
        boolean lombok = useLombokCheckBox.isSelected();
        return new DtoClassOptions(lombok, lombok && generateBuilderCheckBox.isSelected());
    }

    private void setStatus(@NotNull String text, @NotNull Color color) {
        statusLabel.setText(text);
        statusLabel.setForeground(color);
    }

    @Override
    protected void doOKAction() {
        savePreferences();
        super.doOKAction();
    }

    private static @NotNull EditorTextField createJavaPreviewEditor(@NotNull Project project) {
        EditorTextField field = new EditorTextField("", project, JavaFileType.INSTANCE);
        field.setOneLineMode(false);
        field.setViewer(true);
        field.setPreferredSize(new Dimension(720, 320));
        field.addSettingsProvider(editor -> {
            if (editor instanceof EditorEx ex) {
                ex.setVerticalScrollbarVisible(true);
                ex.setHorizontalScrollbarVisible(true);
                ex.getSettings().setLineNumbersShown(true);
                ex.getSettings().setAdditionalLinesCount(1);
                ex.getSettings().setUseSoftWraps(false);
            }
        });
        return field;
    }

    private static final class SimpleDocListener implements DocumentListener {
        private final Runnable onChange;

        private SimpleDocListener(Runnable onChange) {
            this.onChange = onChange;
        }

        @Override
        public void insertUpdate(DocumentEvent e) {
            onChange.run();
        }

        @Override
        public void removeUpdate(DocumentEvent e) {
            onChange.run();
        }

        @Override
        public void changedUpdate(DocumentEvent e) {
            onChange.run();
        }
    }
}
