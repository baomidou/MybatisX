package com.baomidou.plugin.idea.mybatisx.generate.typemapping;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.intellij.ide.extensionResources.ExtensionsRootType;
import com.intellij.ide.scratch.ScratchFileService;
import com.intellij.openapi.extensions.PluginId;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import com.intellij.ui.ToolbarDecorator;
import com.intellij.util.ui.JBUI;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.*;
import javax.swing.border.TitledBorder;
import javax.swing.table.AbstractTableModel;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.io.File;
import java.nio.file.Files;
import java.util.*;
import java.util.List;

/**
 * 类型映射设置对话框（表格交互）
 */
@Slf4j
public class TypeMappingSettingsDialog extends DialogWrapper {

    private static final List<String> BUNDLED_MAPPINGS = List.of("mysql.json", "postgresql.json", "oracle.json");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private final Project project;
    private String mappingFileName;
    private JTable rulesTable;
    private List<RuleRow> ruleRows = new ArrayList<>();
    private Map<String, Boolean> optionsMap = new LinkedHashMap<>();
    private Map<String, String> aliasesMap = new LinkedHashMap<>();
    private List<RewriteRow> rewrites = new ArrayList<>();

    private JComboBox<String> mappingCombo;
    private JPanel optionsPanel;

    public TypeMappingSettingsDialog(@NotNull Project project) {
        super(project);
        this.project = project;
        List<TypeMappingOption> options = TypeMappingCatalog.listOptions();
        if (options.isEmpty() || options.get(0) == null) {
            mappingFileName = "mysql.json";
        } else {
            mappingFileName = options.get(0).getFileName();
        }
        defaultTo(mappingFileName);
        init();
    }

    private void defaultTo(String fileName) {
        this.mappingFileName = fileName;
        TypeMapping mapping = TypeMappingCatalog.load(fileName);
        if (mapping != null) {
            ruleRows = new ArrayList<>();
            for (TypeMapping.Rule r : mapping.rules) {
                ruleRows.add(new RuleRow(
                    r.type, r.unsigned, formatWhen(r.when),
                    formatJava(r.javaType), r.jdbcType, r.enabledBy
                ));
            }
            optionsMap = mapping.options != null ? mapping.options : new LinkedHashMap<>();
            aliasesMap = mapping.aliases != null ? mapping.aliases : new LinkedHashMap<>();
            rewrites = new ArrayList<>();
            if (mapping.rewrites != null) {
                for (TypeMapping.Rewrite rw : mapping.rewrites) {
                    rewrites.add(new RewriteRow(rw.from, rw.type, rw.unsigned));
                }
            }
        }
    }

    private static String formatWhen(TypeMapping.When w) {
        if (w == null) return "";
        List<String> parts = new ArrayList<>();
        if (w.length != null) parts.add("length=" + w.length);
        if (w.scale != null) parts.add("scale=" + w.scale);
        if (w.scaleMin != null) parts.add("scaleMin=" + w.scaleMin);
        if (w.precisionMax != null) parts.add("precisionMax=" + w.precisionMax);
        return String.join(", ", parts);
    }

    private static String formatJava(JsonElement javaElement) {
        if (javaElement == null || javaElement.isJsonNull()) return "";
        if (javaElement.isJsonPrimitive()) return javaElement.getAsString();
        if (javaElement.isJsonObject()) {
            StringBuilder sb = new StringBuilder("{");
            boolean first = true;
            for (Map.Entry<String, JsonElement> e : javaElement.getAsJsonObject().entrySet()) {
                if (!first) sb.append(", ");
                sb.append(e.getKey()).append(": ").append(e.getValue().getAsString());
                first = false;
            }
            return sb.append("}").toString();
        }
        return javaElement.toString();
    }

    private void onMappingChanged() {
        String selected = (String) mappingCombo.getSelectedItem();
        if (selected != null) {
            defaultTo(selected);
            rulesTable.setModel(new RuleTableModel(ruleRows));
            rebuildOptionsPanel();
        }
    }

    @Override
    protected @Nullable JComponent createCenterPanel() {
        JPanel mainPanel = new JPanel(new BorderLayout(8, 8));
        mainPanel.setBorder(JBUI.Borders.empty(10));

        JPanel topPanel = new JPanel(new BorderLayout(8, 5));
        JPanel comboRow = new JPanel(new BorderLayout(5, 0));
        comboRow.add(new JLabel(MybatisXBundle.message("typeMapping.label.mapping")), BorderLayout.WEST);
        List<TypeMappingOption> options = TypeMappingCatalog.listOptions();
        DefaultComboBoxModel<String> model = new DefaultComboBoxModel<>();
        for (TypeMappingOption opt : options) model.addElement(opt.getFileName());
        mappingCombo = new JComboBox<>(model);
        if (mappingFileName != null) mappingCombo.setSelectedItem(mappingFileName);
        mappingCombo.addActionListener(e -> onMappingChanged());
        comboRow.add(mappingCombo, BorderLayout.CENTER);

        JPanel buttonRow = new JPanel(new FlowLayout(FlowLayout.RIGHT, 5, 0));
        buttonRow.add(new JButton(new AbstractAction(MybatisXBundle.message("typeMapping.button.new")) {
            @Override public void actionPerformed(ActionEvent ev) { newMapping(); }
        }));
        buttonRow.add(new JButton(new AbstractAction(MybatisXBundle.message("typeMapping.button.delete")) {
            @Override public void actionPerformed(ActionEvent ev) { deleteMapping(); }
        }));
        topPanel.add(comboRow, BorderLayout.CENTER);
        topPanel.add(buttonRow, BorderLayout.EAST);

        mainPanel.add(topPanel, BorderLayout.NORTH);

        // Rules table area
        rulesTable = new JTable(new RuleTableModel(ruleRows));
        rulesTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        JPanel rulesPanel = new JPanel(new BorderLayout());
        rulesPanel.setBorder(BorderFactory.createTitledBorder(
            MybatisXBundle.message("typeMapping.label.rules")));
        rulesPanel.add(
            ToolbarDecorator.createDecorator(rulesTable)
                .setAddAction(e -> {
                    ruleRows.add(new RuleRow("", null, "", "", "", null));
                    refreshRulesTable();
                })
                .setRemoveAction(e -> {
                    int idx = rulesTable.getSelectedRow();
                    if (idx >= 0) { ruleRows.remove(idx); refreshRulesTable(); }
                })
                .setMoveUpAction(e -> {
                    int idx = rulesTable.getSelectedRow();
                    if (idx > 0) { Collections.swap(ruleRows, idx, idx - 1); refreshRulesTable(); rulesTable.setRowSelectionInterval(idx-1, idx-1); }
                })
                .setMoveDownAction(e -> {
                    int idx = rulesTable.getSelectedRow();
                    if (idx >= 0 && idx < ruleRows.size() - 1) { Collections.swap(ruleRows, idx, idx + 1); refreshRulesTable(); rulesTable.setRowSelectionInterval(idx+1, idx+1); }
                })
                .createPanel(),
            BorderLayout.CENTER
        );
        mainPanel.add(rulesPanel, BorderLayout.CENTER);

        // Options area
        optionsPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 20, 5));
        rebuildOptionsPanel();
        JPanel optionsWrapper = new JPanel(new BorderLayout());
        optionsWrapper.setBorder(BorderFactory.createTitledBorder(
            MybatisXBundle.message("typeMapping.label.options")));
        optionsWrapper.add(optionsPanel, BorderLayout.WEST);
        mainPanel.add(optionsWrapper, BorderLayout.SOUTH);

        return mainPanel;
    }

    private void rebuildOptionsPanel() {
        optionsPanel.removeAll();
        for (Map.Entry<String, Boolean> entry : optionsMap.entrySet()) {
            JCheckBox cb = new JCheckBox(entry.getKey(), entry.getValue());
            cb.putClientProperty("key", entry.getKey());
            cb.addActionListener(ev -> {
                optionsMap.put(entry.getKey(), cb.isSelected());
            });
            optionsPanel.add(cb);
        }
        optionsPanel.revalidate();
    }

    private void refreshRulesTable() {
        rulesTable.setModel(new RuleTableModel(ruleRows));
    }

    @Override
    protected void doOKAction() {
        try {
            saveChanges();
            super.doOKAction();
        } catch (Exception e) {
            log.error("保存类型映射失败", e);
            Messages.showErrorDialog(project,
                MybatisXBundle.message("typeMapping.dialog.saveError"),
                MybatisXBundle.message("typeMapping.dialog.saveErrorTitle"));
        }
    }

    @Override
    @NonNls
    protected @NotNull String getDimensionServiceKey() {
        return "MybatisX.TypeMappingSettingsDialog";
    }

    private void newMapping() {
        String name = Messages.showInputDialog(project.getComponent(JPanel.class),
            MybatisXBundle.message("typeMapping.dialog.newName"),
            MybatisXBundle.message("typeMapping.dialog.newTitle"),
            Messages.getQuestionIcon(), null, null);
        if (name == null || name.isBlank()) return;
        String fileName = name.endsWith(".json") ? name : name + ".json";
        try {
            File dir = getMappingDir();
            if (!dir.exists()) dir.mkdirs();
            File file = new File(dir, fileName);
            if (file.exists()) {
                Messages.showErrorDialog(project,
                    MybatisXBundle.message("typeMapping.dialog.exists"),
                    MybatisXBundle.message("typeMapping.dialog.newTitle"));
                return;
            }
            JsonObject obj = new JsonObject();
            obj.addProperty("name", name);
            obj.add("rules", new JsonArray());
            obj.add("options", new JsonObject());
            obj.add("aliases", new JsonObject());
            obj.add("rewrites", new JsonArray());
            Files.writeString(file.toPath(), GSON.toJson(obj));
            Messages.showInfoMessage(project,
                MybatisXBundle.message("typeMapping.dialog.created"),
                MybatisXBundle.message("typeMapping.dialog.newTitle"));
        } catch (Exception ex) {
            log.warn("创建类型映射失败", ex);
        }
    }

    private void deleteMapping() {
        String selected = (String) mappingCombo.getSelectedItem();
        if (selected == null) return;
        if (BUNDLED_MAPPINGS.contains(selected)) {
            Messages.showErrorDialog(project,
                MybatisXBundle.message("typeMapping.dialog.builtinProtected"),
                MybatisXBundle.message("typeMapping.dialog.deleteTitle"));
            return;
        }
        int rc = Messages.showYesNoDialog(project,
            MybatisXBundle.message("typeMapping.dialog.confirmDelete", selected),
            MybatisXBundle.message("typeMapping.dialog.deleteTitle"),
            null);
        if (rc != Messages.YES) return;
        try {
            File file = new File(getMappingDir(), selected);
            Files.deleteIfExists(file.toPath());
        } catch (Exception ignored) {}
    }

    private void saveChanges() throws Exception {
        String fileName = (String) mappingCombo.getSelectedItem();
        if (fileName == null) return;
        JsonObject obj = new JsonObject();
        obj.addProperty("name", fileName.replace(".json", ""));

        JsonArray rulesArr = new JsonArray();
        for (RuleRow row : ruleRows) {
            JsonObject rule = new JsonObject();
            rule.addProperty("type", row.type == null ? "" : row.type);
            if (row.unsigned != null && row.unsigned) rule.addProperty("unsigned", true);
            if (row.when != null && !row.when.isEmpty()) {
                JsonObject when = parseWhen(row.when);
                if (when != null) rule.add("when", when);
            }
            if (row.enabledBy != null && !row.enabledBy.isEmpty()) {
                rule.addProperty("enabledBy", row.enabledBy);
            }
            rule.add("java", parseJava(row.java));
            if (row.jdbcType != null && !row.jdbcType.isEmpty()) {
                rule.addProperty("jdbcType", row.jdbcType);
            }
            rulesArr.add(rule);
        }
        obj.add("rules", rulesArr);

        JsonObject options = new JsonObject();
        for (Map.Entry<String, Boolean> e : optionsMap.entrySet()) {
            options.addProperty(e.getKey(), e.getValue());
        }
        obj.add("options", options);

        JsonObject aliases = new JsonObject();
        for (Map.Entry<String, String> e : aliasesMap.entrySet()) {
            aliases.addProperty(e.getKey(), e.getValue());
        }
        obj.add("aliases", aliases);

        JsonArray rwArr = new JsonArray();
        for (RewriteRow rw : this.rewrites) {
            JsonObject r = new JsonObject();
            r.addProperty("from", rw.from);
            r.addProperty("type", rw.type);
            if (rw.unsigned != null && rw.unsigned) r.addProperty("unsigned", true);
            rwArr.add(r);
        }
        obj.add("rewrites", rwArr);

        File file = new File(getMappingDir(), fileName);
        Files.writeString(file.toPath(), GSON.toJson(obj));
    }

    private static JsonObject parseWhen(String whenStr) {
        if (whenStr == null || whenStr.isBlank()) return null;
        JsonObject when = new JsonObject();
        for (String part : whenStr.split(",")) {
            String[] kv = part.trim().split("=", 2);
            if (kv.length != 2) continue;
            try {
                switch (kv[0]) {
                    case "length" -> when.addProperty("length", Integer.parseInt(kv[1]));
                    case "scale" -> when.addProperty("scale", Integer.parseInt(kv[1]));
                    case "scaleMin" -> when.addProperty("scaleMin", Integer.parseInt(kv[1]));
                    case "precisionMax" -> when.addProperty("precisionMax", Integer.parseInt(kv[1]));
                }
            } catch (NumberFormatException ignored) {}
        }
        return when;
    }

    private static JsonElement parseJava(String javaStr) {
        if (javaStr == null || javaStr.isBlank()) return new JsonPrimitive("");
        if (javaStr.startsWith("{") && javaStr.endsWith("}")) {
            String inner = javaStr.substring(1, javaStr.length() - 1).trim();
            if (inner.isEmpty()) return new JsonPrimitive("");
            JsonObject obj = new JsonObject();
            for (String part : inner.split(",")) {
                String[] kv = part.trim().split(":", 2);
                if (kv.length == 2) {
                    obj.addProperty(kv[0].trim(), kv[1].trim());
                }
            }
            return obj;
        }
        return new JsonPrimitive(javaStr);
    }

    private File getMappingDir() throws Exception {
        PluginId id = Objects.requireNonNull(PluginId.findId("com.baomidou.plugin.idea.mybatisx"));
        ScratchFileService sfs = ScratchFileService.getInstance();
        ExtensionsRootType root = ExtensionsRootType.getInstance();
        String rootPath = sfs.getRootPath(root);
        String dirPath = rootPath + "/" + id.getIdString() + "/type-mapping";
        File dir = new File(dirPath);
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    // ---- Table model ----

    private static class RuleRow {
        String type;
        Boolean unsigned;
        String when;
        String java;
        String jdbcType;
        String enabledBy;

        RuleRow(String type, Boolean unsigned, String when, String java, String jdbcType, String enabledBy) {
            this.type = type;
            this.unsigned = unsigned;
            this.when = when;
            this.java = java;
            this.jdbcType = jdbcType;
            this.enabledBy = enabledBy;
        }

        String getUnsignedLabel() { return (unsigned != null && unsigned) ? "Yes" : ""; }
    }

    private static class RewriteRow {
        String from;
        String type;
        Boolean unsigned;
        RewriteRow(String from, String type, Boolean unsigned) {
            this.from = from; this.type = type; this.unsigned = unsigned;
        }
    }

    private static class RuleTableModel extends AbstractTableModel {
        private static final String[] HEADERS = {
            "Type", "Unsigned", "When", "Java Type", "JDBC Type", "Enabled By"
        };
        private final List<RuleRow> rows;

        RuleTableModel(List<RuleRow> rows) { this.rows = rows; }

        @Override public int getRowCount() { return rows.size(); }
        @Override public int getColumnCount() { return HEADERS.length; }
        @Override public String getColumnName(int col) { return HEADERS[col]; }
        @Override public boolean isCellEditable(int row, int col) { return true; }

        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            RuleRow r = rows.get(rowIndex);
            return switch (columnIndex) {
                case 0 -> r.type == null ? "" : r.type;
                case 1 -> r.getUnsignedLabel();
                case 2 -> r.when == null ? "" : r.when;
                case 3 -> r.java == null ? "" : r.java;
                case 4 -> r.jdbcType == null ? "" : r.jdbcType;
                case 5 -> r.enabledBy == null ? "" : r.enabledBy;
                default -> "";
            };
        }

        @Override
        public void setValueAt(Object value, int rowIndex, int columnIndex) {
            RuleRow r = rows.get(rowIndex);
            String v = (String) value;
            switch (columnIndex) {
                case 0 -> r.type = v;
                case 1 -> r.unsigned = "Yes".equalsIgnoreCase(v);
                case 2 -> r.when = v;
                case 3 -> r.java = v;
                case 4 -> r.jdbcType = v;
                case 5 -> r.enabledBy = v;
            }
            fireTableCellUpdated(rowIndex, columnIndex);
        }

        @Override
        public Class<?> getColumnClass(int columnIndex) {
            return String.class;
        }
    }
}
