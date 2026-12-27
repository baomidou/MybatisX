package com.baomidou.plugin.idea.mybatisx.datasource.ui;

import com.baomidou.plugin.idea.mybatisx.datasource.exporter.DBeaverDataSourceExporter;
import com.baomidou.plugin.idea.mybatisx.datasource.exporter.NavicatNcxExporter;
import com.baomidou.plugin.idea.mybatisx.datasource.model.DbmsType;
import com.baomidou.plugin.idea.mybatisx.datasource.model.MybatisXDataSourceConfig;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.setting.SettingsSessionContext;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.fileChooser.FileChooser;
import com.intellij.openapi.fileChooser.FileChooserDescriptor;
import com.intellij.openapi.fileChooser.FileChooserFactory;
import com.intellij.openapi.fileChooser.FileSaverDescriptor;
import com.intellij.openapi.fileChooser.FileSaverDialog;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileWrapper;
import com.intellij.ui.JBColor;
import com.intellij.ui.SimpleListCellRenderer;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextField;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.table.AbstractTableModel;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Dialog allowing users to export MyBatisX standalone data sources to either
 * Navicat ({@code .ncx}) or DBeaver 6.1+ ({@code data-sources.json} + optional
 * {@code credentials-config.json}).
 * <p>
 * Password export is <b>opt-in (unchecked by default)</b> with an explicit security warning
 * because both Navicat and DBeaver use fixed, publicly known local encryption keys.
 */
public final class ExportDataSourcesDialog extends DialogWrapper {

    public enum ExportFormat {
        NAVICAT_NCX("dataSource.export.format.navicat"),
        DBEAVER_JSON("dataSource.export.format.dbeaver");

        private final String bundleKey;

        ExportFormat(@NotNull String bundleKey) {
            this.bundleKey = bundleKey;
        }

        public @NotNull String getDisplayName() {
            return MybatisXBundle.message(bundleKey);
        }
    }

    private static final class ExportRow {
        boolean selected = true;
        final MybatisXDataSourceConfig config;

        ExportRow(@NotNull MybatisXDataSourceConfig config) {
            this.config = config;
        }
    }

    private final @Nullable Project project;
    private final List<ExportRow> rows = new ArrayList<>();
    private final ComboBox<ExportFormat> formatCombo = new ComboBox<>(ExportFormat.values());
    private final JBTextField targetPathField = new JBTextField();
    private final JButton browseButton = new JButton();
    private final JBCheckBox includePasswordsCheck = new JBCheckBox("", false);
    private final JBLabel passwordWarningLabel = new JBLabel("", AllIcons.General.Warning, SwingConstants.LEFT);
    private final JBLabel targetPathLabel = new JBLabel();
    private final JBLabel statusLabel = new JBLabel();
    private final JButton selectAllButton = new JButton();
    private final JButton deselectAllButton = new JButton();
    private final ExportTableModel tableModel;
    private JBTable table;

    public ExportDataSourcesDialog(@Nullable Project project,
                                   @NotNull List<MybatisXDataSourceConfig> configs,
                                   @NotNull ExportFormat defaultFormat) {
        super(project, true);
        this.project = project;
        for (MybatisXDataSourceConfig cfg : configs) {
            if (cfg != null) {
                rows.add(new ExportRow(cfg.copy()));
            }
        }
        this.tableModel = new ExportTableModel(rows, this::getSelectedFormat, this::updateStatusAndOk);

        setTitle(MybatisXBundle.message("dataSource.export.title"));
        setOKButtonText(MybatisXBundle.message("dataSource.export.button"));
        setCancelButtonText(MybatisXBundle.message("common.button.cancel"));
        setResizable(true);

        formatCombo.setRenderer(SimpleListCellRenderer.create((label, value, index) ->
            label.setText(value == null ? "" : value.getDisplayName())));
        formatCombo.setSelectedItem(defaultFormat);
        formatCombo.addActionListener(e -> onFormatChanged());

        init();
        onFormatChanged();
    }

    public @NotNull ExportFormat getSelectedFormat() {
        Object sel = formatCombo.getSelectedItem();
        return sel instanceof ExportFormat f ? f : ExportFormat.NAVICAT_NCX;
    }

    public boolean isIncludePasswords() {
        return includePasswordsCheck.isSelected();
    }

    public @NotNull Path getTargetPath() {
        return Path.of(targetPathField.getText().trim());
    }

    public @NotNull List<MybatisXDataSourceConfig> getSelectedConfigs() {
        List<MybatisXDataSourceConfig> out = new ArrayList<>();
        for (ExportRow row : rows) {
            if (row.selected) {
                out.add(row.config.copy());
            }
        }
        return out;
    }

    @Override
    protected @NotNull JComponent createCenterPanel() {
        table = new JBTable(tableModel);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setRowHeight(JBUI.scale(24));
        table.getColumnModel().getColumn(0).setMaxWidth(JBUI.scale(48));
        table.getColumnModel().getColumn(2).setPreferredWidth(JBUI.scale(100));
        table.getColumnModel().getColumn(3).setPreferredWidth(JBUI.scale(90));
        table.getColumnModel().getColumn(4).setPreferredWidth(JBUI.scale(160));
        table.getColumnModel().getColumn(5).setPreferredWidth(JBUI.scale(60));
        table.getColumnModel().getColumn(6).setPreferredWidth(JBUI.scale(95));

        JBScrollPane scrollPane = new JBScrollPane(table);
        scrollPane.setPreferredSize(JBUI.size(700, 240));
        scrollPane.setMinimumSize(JBUI.size(480, 140));

        targetPathField.getEmptyText().setText(MybatisXBundle.message("dataSource.export.targetPlaceholder"));
        browseButton.setText(MybatisXBundle.message("dataSource.button.browse"));
        browseButton.addActionListener(e -> chooseTargetPath());

        JPanel pathRow = new JPanel(new BorderLayout(JBUI.scale(6), 0));
        pathRow.setOpaque(false);
        pathRow.add(targetPathField, BorderLayout.CENTER);
        pathRow.add(browseButton, BorderLayout.EAST);

        includePasswordsCheck.setText(MybatisXBundle.message("dataSource.export.includePasswords"));
        includePasswordsCheck.addActionListener(e -> passwordWarningLabel.setVisible(includePasswordsCheck.isSelected()));

        passwordWarningLabel.setText("<html>" + MybatisXBundle.message("dataSource.export.passwordWarning") + "</html>");
        passwordWarningLabel.setFont(JBUI.Fonts.smallFont());
        passwordWarningLabel.setForeground(UIUtil.getContextHelpForeground());
        passwordWarningLabel.setVisible(false);

        JPanel warnPanel = new JPanel(new BorderLayout(JBUI.scale(6), 0));
        warnPanel.setOpaque(false);
        warnPanel.setBorder(JBUI.Borders.emptyLeft(20));
        warnPanel.add(passwordWarningLabel, BorderLayout.CENTER);

        JPanel topForm = FormBuilder.createFormBuilder()
            .addLabeledComponent(MybatisXBundle.message("dataSource.export.formatLabel"), formatCombo)
            .addLabeledComponent(targetPathLabel, pathRow)
            .addComponent(includePasswordsCheck)
            .addComponent(warnPanel)
            .getPanel();

        selectAllButton.setText(MybatisXBundle.message("dataSource.export.selectAll"));
        selectAllButton.addActionListener(e -> setAllSelected(true));
        deselectAllButton.setText(MybatisXBundle.message("dataSource.export.deselectAll"));
        deselectAllButton.addActionListener(e -> setAllSelected(false));

        JPanel selActions = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0));
        selActions.setOpaque(false);
        selActions.add(selectAllButton);
        selActions.add(deselectAllButton);

        statusLabel.setFont(JBUI.Fonts.smallFont());
        statusLabel.setForeground(UIUtil.getContextHelpForeground());

        JPanel bottomBar = new JPanel(new BorderLayout(JBUI.scale(8), 0));
        bottomBar.setBorder(JBUI.Borders.emptyTop(6));
        bottomBar.add(selActions, BorderLayout.WEST);
        bottomBar.add(statusLabel, BorderLayout.CENTER);

        JPanel root = new JPanel(new BorderLayout(0, JBUI.scale(8)));
        root.setPreferredSize(new Dimension(JBUI.scale(720), JBUI.scale(420)));
        root.add(topForm, BorderLayout.NORTH);
        root.add(scrollPane, BorderLayout.CENTER);
        root.add(bottomBar, BorderLayout.SOUTH);

        JPanel banner = new JPanel(new BorderLayout());
        banner.setBackground(SettingsSessionContext.INFO_BANNER_BG);
        banner.setBorder(JBUI.Borders.compound(
            JBUI.Borders.customLine(JBColor.border()),
            JBUI.Borders.empty(6, 10)
        ));
        JBLabel hint = new JBLabel("<html>" + MybatisXBundle.message("dataSource.export.hint") + "</html>", AllIcons.General.Information, SwingConstants.LEFT);
        hint.setFont(JBUI.Fonts.smallFont());
        banner.add(hint, BorderLayout.CENTER);

        JPanel wrapper = new JPanel(new BorderLayout(0, JBUI.scale(8)));
        wrapper.add(banner, BorderLayout.NORTH);
        wrapper.add(root, BorderLayout.CENTER);
        return wrapper;
    }

    private void onFormatChanged() {
        ExportFormat fmt = getSelectedFormat();
        if (fmt == ExportFormat.NAVICAT_NCX) {
            targetPathLabel.setText(MybatisXBundle.message("dataSource.export.targetFileLabel"));
        } else {
            targetPathLabel.setText(MybatisXBundle.message("dataSource.export.targetDirLabel"));
        }
        tableModel.fireTableDataChanged();
        updateStatusAndOk();
    }

    private void chooseTargetPath() {
        if (getSelectedFormat() == ExportFormat.NAVICAT_NCX) {
            FileSaverDescriptor descriptor = new FileSaverDescriptor(
                MybatisXBundle.message("dataSource.export.chooseNcxTitle"),
                MybatisXBundle.message("dataSource.export.chooseNcxDesc"),
                "ncx"
            );
            FileSaverDialog saver = FileChooserFactory.getInstance().createSaveFileDialog(descriptor, project);
            VirtualFileWrapper wrapper = saver.save((VirtualFile) null, "mybatisx-connections.ncx");
            if (wrapper != null) {
                Path path = wrapper.getFile().toPath();
                if (!path.getFileName().toString().toLowerCase().endsWith(".ncx")) {
                    path = path.resolveSibling(path.getFileName() + ".ncx");
                }
                targetPathField.setText(path.toAbsolutePath().toString());
            }
        } else {
            FileChooserDescriptor descriptor = new FileChooserDescriptor(false, true, false, false, false, false);
            descriptor.setTitle(MybatisXBundle.message("dataSource.export.chooseDirTitle"));
            descriptor.setDescription(MybatisXBundle.message("dataSource.export.chooseDirDesc"));
            VirtualFile chosen = FileChooser.chooseFile(descriptor, project, null);
            if (chosen != null) {
                targetPathField.setText(Path.of(chosen.getPath()).toAbsolutePath().toString());
            }
        }
        updateStatusAndOk();
    }

    private void setAllSelected(boolean selected) {
        for (ExportRow row : rows) {
            row.selected = selected;
        }
        tableModel.fireTableDataChanged();
        updateStatusAndOk();
    }

    private void updateStatusAndOk() {
        ExportFormat fmt = getSelectedFormat();
        int selectedCount = 0;
        int compatibleCount = 0;
        int skippedCount = 0;
        for (ExportRow row : rows) {
            if (!row.selected) {
                continue;
            }
            selectedCount++;
            if (isCompatible(fmt, row.config.getDbmsTypeOption())) {
                compatibleCount++;
            } else {
                skippedCount++;
            }
        }
        if (skippedCount > 0) {
            statusLabel.setText(MybatisXBundle.message("dataSource.export.statusWithSkip", compatibleCount, skippedCount));
        } else {
            statusLabel.setText(MybatisXBundle.message("dataSource.export.status", selectedCount));
        }
        setOKActionEnabled(compatibleCount > 0);
    }

    @Override
    protected @Nullable ValidationInfo doValidate() {
        String rawPath = targetPathField.getText().trim();
        if (rawPath.isEmpty()) {
            return new ValidationInfo(MybatisXBundle.message("dataSource.export.error.emptyPath"), targetPathField);
        }
        ExportFormat fmt = getSelectedFormat();
        Path target = Path.of(rawPath);
        if (fmt == ExportFormat.DBEAVER_JSON && Files.isRegularFile(target)) {
            return new ValidationInfo(MybatisXBundle.message("dataSource.export.error.notADirectory"), targetPathField);
        }
        if (fmt == ExportFormat.NAVICAT_NCX && Files.isDirectory(target)) {
            return new ValidationInfo(MybatisXBundle.message("dataSource.export.error.isADirectory"), targetPathField);
        }
        return null;
    }

    @Override
    protected void doOKAction() {
        ValidationInfo info = doValidate();
        if (info != null) {
            super.doOKAction();
            return;
        }
        Path target = getTargetPath();
        boolean exists;
        if (getSelectedFormat() == ExportFormat.NAVICAT_NCX) {
            exists = Files.exists(target);
        } else {
            exists = Files.exists(target.resolve(DBeaverDataSourceExporter.DATA_SOURCES_FILE))
                || (isIncludePasswords() && Files.exists(target.resolve(DBeaverDataSourceExporter.CREDENTIALS_FILE)));
        }
        if (exists) {
            int choice = Messages.showYesNoDialog(
                getContentPanel(),
                MybatisXBundle.message("dataSource.export.overwriteConfirm", target.toString()),
                MybatisXBundle.message("dataSource.export.overwriteTitle"),
                Messages.getWarningIcon()
            );
            if (choice != Messages.YES) {
                return;
            }
        }
        super.doOKAction();
    }

    private static boolean isCompatible(@NotNull ExportFormat fmt, @NotNull DbmsType dbms) {
        return fmt == ExportFormat.DBEAVER_JSON || NavicatNcxExporter.isSupported(dbms);
    }

    private static final class ExportTableModel extends AbstractTableModel {
        private final List<ExportRow> rows;
        private final java.util.function.Supplier<ExportFormat> formatSupplier;
        private final Runnable onSelectionChanged;

        ExportTableModel(@NotNull List<ExportRow> rows,
                         @NotNull java.util.function.Supplier<ExportFormat> formatSupplier,
                         @NotNull Runnable onSelectionChanged) {
            this.rows = rows;
            this.formatSupplier = formatSupplier;
            this.onSelectionChanged = onSelectionChanged;
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return 7;
        }

        @Override
        public @NotNull String getColumnName(int column) {
            return switch (column) {
                case 0 -> MybatisXBundle.message("dataSource.export.col.select");
                case 1 -> MybatisXBundle.message("dataSource.export.col.name");
                case 2 -> MybatisXBundle.message("dataSource.export.col.group");
                case 3 -> MybatisXBundle.message("dataSource.export.col.dbms");
                case 4 -> MybatisXBundle.message("dataSource.export.col.endpoint");
                case 5 -> MybatisXBundle.message("dataSource.export.col.ssh");
                case 6 -> MybatisXBundle.message("dataSource.export.col.status");
                default -> "";
            };
        }

        @Override
        public @NotNull Class<?> getColumnClass(int columnIndex) {
            return columnIndex == 0 ? Boolean.class : String.class;
        }

        @Override
        public boolean isCellEditable(int rowIndex, int columnIndex) {
            return columnIndex == 0;
        }

        @Override
        public @Nullable Object getValueAt(int rowIndex, int columnIndex) {
            ExportRow row = rows.get(rowIndex);
            MybatisXDataSourceConfig cfg = row.config;
            DbmsType dbms = cfg.getDbmsTypeOption();
            return switch (columnIndex) {
                case 0 -> row.selected;
                case 1 -> cfg.getName();
                case 2 -> cfg.getGroupPath();
                case 3 -> dbms.getDisplayName();
                case 4 -> formatEndpoint(cfg, dbms);
                case 5 -> cfg.getSsh().isEnabled() ? "SSH" : "";
                case 6 -> isCompatible(formatSupplier.get(), dbms)
                    ? MybatisXBundle.message("dataSource.export.rowStatus.supported")
                    : MybatisXBundle.message("dataSource.export.rowStatus.unsupported");
                default -> "";
            };
        }

        @Override
        public void setValueAt(Object aValue, int rowIndex, int columnIndex) {
            if (columnIndex == 0 && aValue instanceof Boolean b) {
                rows.get(rowIndex).selected = b;
                fireTableCellUpdated(rowIndex, columnIndex);
                onSelectionChanged.run();
            }
        }

        private static @NotNull String formatEndpoint(@NotNull MybatisXDataSourceConfig cfg, @NotNull DbmsType dbms) {
            if (dbms == DbmsType.SQLITE) {
                return cfg.getDatabase();
            }
            if (cfg.isUseCustomUrl()) {
                return cfg.getCustomJdbcUrl();
            }
            int port = cfg.getPort() > 0 ? cfg.getPort() : dbms.getDefaultPort();
            return cfg.getHost() + ":" + port;
        }
    }
}
