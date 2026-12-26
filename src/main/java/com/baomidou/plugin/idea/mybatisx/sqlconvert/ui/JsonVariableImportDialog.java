package com.baomidou.plugin.idea.mybatisx.sqlconvert.ui;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.engine.MiniJsonParser;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextArea;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.Font;
import java.util.Map;

/**
 * Lightweight modal dialog allowing users to paste a JSON object to bulk-populate
 * SQL conversion variables.
 */
final class JsonVariableImportDialog extends DialogWrapper {

    private final JBTextArea jsonArea = new JBTextArea(12, 54);

    JsonVariableImportDialog(@Nullable Project project, @NotNull String initialTemplate) {
        super(project, true);
        setTitle(MybatisXBundle.message("sqlConvert.jsonImport.title"));
        setOKButtonText(MybatisXBundle.message("sqlConvert.jsonImport.apply"));
        setCancelButtonText(MybatisXBundle.message("common.button.cancel"));
        jsonArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, UIUtil.getLabelFont().getSize()));
        jsonArea.setText(initialTemplate);
        jsonArea.setCaretPosition(0);
        init();
    }

    @Override
    protected @NotNull JComponent createCenterPanel() {
        JPanel panel = new JPanel(new BorderLayout(0, JBUI.scale(6)));
        JBLabel hint = new JBLabel(MybatisXBundle.message("sqlConvert.jsonImport.hint"));
        hint.setForeground(UIUtil.getContextHelpForeground());
        panel.add(hint, BorderLayout.NORTH);

        JBScrollPane scrollPane = new JBScrollPane(jsonArea);
        scrollPane.setPreferredSize(JBUI.size(520, 260));
        panel.add(scrollPane, BorderLayout.CENTER);
        return panel;
    }

    @Override
    public @Nullable JComponent getPreferredFocusedComponent() {
        return jsonArea;
    }

    @Override
    protected @Nullable ValidationInfo doValidate() {
        String text = jsonArea.getText();
        if (text == null || text.isBlank()) {
            return new ValidationInfo(MybatisXBundle.message("sqlConvert.jsonImport.empty"), jsonArea);
        }
        try {
            Object parsed = MiniJsonParser.parse(text);
            if (!(parsed instanceof Map<?, ?>)) {
                return new ValidationInfo(MybatisXBundle.message("sqlConvert.jsonImport.objectRequired"), jsonArea);
            }
        } catch (MiniJsonParser.JsonParseException ex) {
            return new ValidationInfo(MybatisXBundle.message("sqlConvert.jsonImport.invalid", ex.getMessage()), jsonArea);
        }
        return null;
    }

    @NotNull String getJsonText() {
        return jsonArea.getText();
    }
}
