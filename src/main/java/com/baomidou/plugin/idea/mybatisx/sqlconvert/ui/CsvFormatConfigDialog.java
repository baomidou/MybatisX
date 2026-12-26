package com.baomidou.plugin.idea.mybatisx.sqlconvert.ui;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.BuiltInResultFormatters;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.CsvFormatSpec;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.ResultColumnMeta;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.ResultSelectionData;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.ui.JBColor;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBList;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextArea;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.ListSelectionModel;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Modal editor mirroring DataGrip's CSV Format configuration dialog with live preview.
 */
public class CsvFormatConfigDialog extends DialogWrapper {

    private static @NotNull ResultSelectionData createSampleData() {
        List<Object> row2 = new ArrayList<>();
        row2.add(2L);
        row2.add("Bob");
        row2.add(null);
        return new ResultSelectionData(
            List.of(
                new ResultColumnMeta(0, "id", "BIGINT", Types.BIGINT, "users", false, false),
                new ResultColumnMeta(1, "name", "VARCHAR", Types.VARCHAR, "users", false, false),
                new ResultColumnMeta(2, "note", "VARCHAR", Types.VARCHAR, "users", false, false)
            ),
            List.of(
                List.of(1L, "Alice", "hello, \"world\""),
                row2
            ),
            null, "users", null, "mysql", false, false, false
        );
    }

    private final DefaultListModel<CsvFormatSpec> listModel = new DefaultListModel<>();
    private final JBList<CsvFormatSpec> formatList = new JBList<>(listModel);

    private final JBTextField nameField = new JBTextField();
    private final JBTextField valueSepField = new JBTextField();
    private final ComboBox<RecordSeparatorItem> recordSepCombo = new ComboBox<>(new RecordSeparatorItem[]{
        new RecordSeparatorItem("\\n (LF)", "\n"),
        new RecordSeparatorItem("\\r\\n (CRLF)", "\r\n"),
        new RecordSeparatorItem("\\r (CR)", "\r")
    });
    private final JBTextField nullTextField = new JBTextField();
    private final ComboBox<CsvFormatSpec.QuotationPolicy> quotationCombo =
        new ComboBox<>(CsvFormatSpec.QuotationPolicy.values());
    private final JBTextField quoteCharField = new JBTextField();
    private final ComboBox<CsvFormatSpec.EscapeMethod> escapeCombo =
        new ComboBox<>(CsvFormatSpec.EscapeMethod.values());
    private final JBCheckBox trimWhitespaceCheck = new JBCheckBox();
    private final JBCheckBox firstRowHeaderCheck = new JBCheckBox();
    private final JBTextField rowPrefixField = new JBTextField();
    private final JBTextField rowSuffixField = new JBTextField();
    private final JBTextField colPrefixField = new JBTextField();
    private final JBTextField colSuffixField = new JBTextField();
    private final JBTextArea previewArea = new JBTextArea();

    private boolean loadingSelection;
    private int currentIndex = -1;

    private record RecordSeparatorItem(@NotNull String label, @NotNull String value) {
        @Override
        public String toString() {
            return label;
        }
    }

    public CsvFormatConfigDialog(@Nullable Project project,
                                 @NotNull List<CsvFormatSpec> initialFormats,
                                 @Nullable String selectFormatId) {
        super(project, true);
        setTitle(MybatisXBundle.message("sqlConvert.csvDialog.title"));
        for (CsvFormatSpec spec : initialFormats) {
            listModel.addElement(spec.copy());
        }
        if (listModel.isEmpty()) {
            for (CsvFormatSpec spec : CsvFormatSpec.builtInDefaults()) {
                listModel.addElement(spec);
            }
        }
        trimWhitespaceCheck.setText(MybatisXBundle.message("sqlConvert.csvDialog.trimWhitespace"));
        firstRowHeaderCheck.setText(MybatisXBundle.message("sqlConvert.csvDialog.firstRowHeader"));

        initListeners();
        init();

        int toSelect = 0;
        if (selectFormatId != null) {
            for (int i = 0; i < listModel.size(); i++) {
                if (listModel.get(i).getId().equals(selectFormatId)) {
                    toSelect = i;
                    break;
                }
            }
        }
        formatList.setSelectedIndex(toSelect);
    }

    private void initListeners() {
        formatList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        formatList.addListSelectionListener(e -> {
            if (e.getValueIsAdjusting()) {
                return;
            }
            saveCurrentFormIntoModel();
            currentIndex = formatList.getSelectedIndex();
            loadSelectedIntoForm();
        });

        DocumentListener livePreview = new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                onFieldChanged();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                onFieldChanged();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                onFieldChanged();
            }
        };
        nameField.getDocument().addDocumentListener(livePreview);
        valueSepField.getDocument().addDocumentListener(livePreview);
        nullTextField.getDocument().addDocumentListener(livePreview);
        quoteCharField.getDocument().addDocumentListener(livePreview);
        rowPrefixField.getDocument().addDocumentListener(livePreview);
        rowSuffixField.getDocument().addDocumentListener(livePreview);
        colPrefixField.getDocument().addDocumentListener(livePreview);
        colSuffixField.getDocument().addDocumentListener(livePreview);

        recordSepCombo.addActionListener(e -> onFieldChanged());
        quotationCombo.addActionListener(e -> onFieldChanged());
        escapeCombo.addActionListener(e -> onFieldChanged());
        trimWhitespaceCheck.addActionListener(e -> onFieldChanged());
        firstRowHeaderCheck.addActionListener(e -> onFieldChanged());
    }

    private void onFieldChanged() {
        if (loadingSelection) {
            return;
        }
        saveCurrentFormIntoModel();
        formatList.repaint();
        updatePreview();
    }

    private void loadSelectedIntoForm() {
        loadingSelection = true;
        try {
            if (currentIndex < 0 || currentIndex >= listModel.size()) {
                return;
            }
            CsvFormatSpec spec = listModel.get(currentIndex);
            nameField.setText(spec.getName());
            valueSepField.setText(CsvFormatSpec.escapeControlChars(spec.getValueSeparator()));
            selectRecordSeparator(spec.getRecordSeparator());
            nullTextField.setText(spec.getNullText());
            quotationCombo.setSelectedItem(spec.resolveQuotationPolicy());
            quoteCharField.setText(spec.getQuoteChar());
            escapeCombo.setSelectedItem(spec.resolveEscapeMethod());
            trimWhitespaceCheck.setSelected(spec.isTrimWhitespace());
            firstRowHeaderCheck.setSelected(spec.isFirstRowIsHeader());
            rowPrefixField.setText(CsvFormatSpec.escapeControlChars(spec.getRowPrefix()));
            rowSuffixField.setText(CsvFormatSpec.escapeControlChars(spec.getRowSuffix()));
            colPrefixField.setText(CsvFormatSpec.escapeControlChars(spec.getColumnPrefix()));
            colSuffixField.setText(CsvFormatSpec.escapeControlChars(spec.getColumnSuffix()));
        } finally {
            loadingSelection = false;
        }
        updatePreview();
    }

    private void saveCurrentFormIntoModel() {
        if (loadingSelection || currentIndex < 0 || currentIndex >= listModel.size()) {
            return;
        }
        CsvFormatSpec spec = listModel.get(currentIndex);
        String name = nameField.getText().trim();
        if (!name.isEmpty()) {
            spec.setName(name);
        }
        spec.setValueSeparator(CsvFormatSpec.unescapeControlChars(valueSepField.getText()));
        RecordSeparatorItem rec = (RecordSeparatorItem) recordSepCombo.getSelectedItem();
        if (rec != null) {
            spec.setRecordSeparator(rec.value());
        }
        spec.setNullText(nullTextField.getText());
        CsvFormatSpec.QuotationPolicy qp = (CsvFormatSpec.QuotationPolicy) quotationCombo.getSelectedItem();
        if (qp != null) {
            spec.setQuotationPolicyEnum(qp);
        }
        spec.setQuoteChar(quoteCharField.getText());
        CsvFormatSpec.EscapeMethod em = (CsvFormatSpec.EscapeMethod) escapeCombo.getSelectedItem();
        if (em != null) {
            spec.setEscapeMethodEnum(em);
        }
        spec.setTrimWhitespace(trimWhitespaceCheck.isSelected());
        spec.setFirstRowIsHeader(firstRowHeaderCheck.isSelected());
        spec.setRowPrefix(CsvFormatSpec.unescapeControlChars(rowPrefixField.getText()));
        spec.setRowSuffix(CsvFormatSpec.unescapeControlChars(rowSuffixField.getText()));
        spec.setColumnPrefix(CsvFormatSpec.unescapeControlChars(colPrefixField.getText()));
        spec.setColumnSuffix(CsvFormatSpec.unescapeControlChars(colSuffixField.getText()));
    }

    private void selectRecordSeparator(@NotNull String raw) {
        for (int i = 0; i < recordSepCombo.getItemCount(); i++) {
            if (recordSepCombo.getItemAt(i).value().equals(raw)) {
                recordSepCombo.setSelectedIndex(i);
                return;
            }
        }
        recordSepCombo.setSelectedIndex(0);
    }

    private void updatePreview() {
        if (currentIndex < 0 || currentIndex >= listModel.size()) {
            previewArea.setText("");
            return;
        }
        CsvFormatSpec spec = listModel.get(currentIndex);
        String rendered = BuiltInResultFormatters.formatCsv(createSampleData(), spec);
        previewArea.setText(rendered);
        previewArea.setCaretPosition(0);
    }

    @Override
    protected @Nullable JComponent createCenterPanel() {
        JPanel root = new JPanel(new BorderLayout(JBUI.scale(12), JBUI.scale(8)));
        root.setPreferredSize(JBUI.size(720, 480));

        // Left: format list with add / duplicate / remove toolbar
        JPanel left = new JPanel(new BorderLayout(0, JBUI.scale(4)));
        left.setPreferredSize(JBUI.size(190, 400));

        JPanel listActions = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(4), 0));
        JButton addBtn = new JButton(AllIcons.General.Add);
        addBtn.setToolTipText(MybatisXBundle.message("sqlConvert.csvDialog.add"));
        addBtn.setPreferredSize(JBUI.size(26, 26));
        addBtn.addActionListener(e -> {
            saveCurrentFormIntoModel();
            CsvFormatSpec created = CsvFormatSpec.defaultCsv();
            created.setId("custom_" + UUID.randomUUID().toString().substring(0, 8));
            created.setName("Custom " + (listModel.size() + 1));
            listModel.addElement(created);
            formatList.setSelectedIndex(listModel.size() - 1);
        });
        JButton dupBtn = new JButton(AllIcons.Actions.Copy);
        dupBtn.setToolTipText(MybatisXBundle.message("sqlConvert.csvDialog.duplicate"));
        dupBtn.setPreferredSize(JBUI.size(26, 26));
        dupBtn.addActionListener(e -> {
            int idx = formatList.getSelectedIndex();
            if (idx < 0) return;
            saveCurrentFormIntoModel();
            CsvFormatSpec copy = listModel.get(idx).copy();
            copy.setId("custom_" + UUID.randomUUID().toString().substring(0, 8));
            copy.setName(copy.getName() + " Copy");
            listModel.addElement(copy);
            formatList.setSelectedIndex(listModel.size() - 1);
        });
        JButton remBtn = new JButton(AllIcons.General.Remove);
        remBtn.setToolTipText(MybatisXBundle.message("sqlConvert.csvDialog.remove"));
        remBtn.setPreferredSize(JBUI.size(26, 26));
        remBtn.addActionListener(e -> {
            int idx = formatList.getSelectedIndex();
            if (idx < 0 || listModel.size() <= 1) return;
            listModel.remove(idx);
            formatList.setSelectedIndex(Math.min(idx, listModel.size() - 1));
        });
        listActions.add(addBtn);
        listActions.add(dupBtn);
        listActions.add(remBtn);
        left.add(listActions, BorderLayout.NORTH);

        JBScrollPane listScroll = new JBScrollPane(formatList);
        listScroll.setBorder(JBUI.Borders.customLine(JBColor.border()));
        left.add(listScroll, BorderLayout.CENTER);
        root.add(left, BorderLayout.WEST);

        // Right: form + live preview
        JPanel formPanel = FormBuilder.createFormBuilder()
            .addLabeledComponent(MybatisXBundle.message("sqlConvert.csvDialog.name"), nameField)
            .addLabeledComponent(MybatisXBundle.message("sqlConvert.csvDialog.valueSeparator"), valueSepField)
            .addLabeledComponent(MybatisXBundle.message("sqlConvert.csvDialog.recordSeparator"), recordSepCombo)
            .addLabeledComponent(MybatisXBundle.message("sqlConvert.csvDialog.nullText"), nullTextField)
            .addLabeledComponent(MybatisXBundle.message("sqlConvert.csvDialog.quotationPolicy"), quotationCombo)
            .addLabeledComponent(MybatisXBundle.message("sqlConvert.csvDialog.quoteChar"), quoteCharField)
            .addLabeledComponent(MybatisXBundle.message("sqlConvert.csvDialog.escapeMethod"), escapeCombo)
            .addComponent(firstRowHeaderCheck)
            .addComponent(trimWhitespaceCheck)
            .addLabeledComponent(MybatisXBundle.message("sqlConvert.csvDialog.rowPrefixSuffix"), twoFieldsPanel(rowPrefixField, rowSuffixField))
            .addLabeledComponent(MybatisXBundle.message("sqlConvert.csvDialog.colPrefixSuffix"), twoFieldsPanel(colPrefixField, colSuffixField))
            .getPanel();

        previewArea.setEditable(false);
        previewArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, UIUtil.getLabelFont().getSize()));
        previewArea.setRows(5);
        JBScrollPane previewScroll = new JBScrollPane(previewArea);
        previewScroll.setBorder(JBUI.Borders.customLine(JBColor.border()));
        previewScroll.setPreferredSize(new Dimension(480, JBUI.scale(105)));

        JPanel previewWrapper = new JPanel(new BorderLayout(0, JBUI.scale(4)));
        JBLabel previewTitle = new JBLabel(MybatisXBundle.message("sqlConvert.csvDialog.preview"));
        previewTitle.setFont(JBUI.Fonts.smallFont().asBold());
        previewWrapper.add(previewTitle, BorderLayout.NORTH);
        previewWrapper.add(previewScroll, BorderLayout.CENTER);

        JPanel right = new JPanel(new BorderLayout(0, JBUI.scale(10)));
        right.add(formPanel, BorderLayout.NORTH);
        right.add(previewWrapper, BorderLayout.CENTER);
        root.add(right, BorderLayout.CENTER);

        JBLabel builtinHint = new JBLabel(MybatisXBundle.message("sqlConvert.csvDialog.builtinHint"));
        builtinHint.setFont(JBUI.Fonts.smallFont());
        builtinHint.setForeground(UIUtil.getContextHelpForeground());
        root.add(builtinHint, BorderLayout.SOUTH);

        return root;
    }

    private static JPanel twoFieldsPanel(@NotNull JBTextField left, @NotNull JBTextField right) {
        JPanel p = new JPanel(new java.awt.GridLayout(1, 2, JBUI.scale(6), 0));
        p.add(left);
        p.add(right);
        return p;
    }

    @Override
    protected @Nullable ValidationInfo doValidate() {
        saveCurrentFormIntoModel();
        if (nameField.getText().trim().isEmpty()) {
            return new ValidationInfo(MybatisXBundle.message("sqlConvert.csvDialog.nameRequired"), nameField);
        }
        return null;
    }

    public @NotNull List<CsvFormatSpec> getFormats() {
        saveCurrentFormIntoModel();
        List<CsvFormatSpec> out = new ArrayList<>(listModel.size());
        for (int i = 0; i < listModel.size(); i++) {
            out.add(listModel.get(i).copy());
        }
        return out;
    }

    public @Nullable String getSelectedFormatId() {
        int idx = formatList.getSelectedIndex();
        if (idx >= 0 && idx < listModel.size()) {
            return listModel.get(idx).getId();
        }
        return null;
    }
}
