package com.baomidou.plugin.idea.mybatisx.datasource.ui;

import com.baomidou.plugin.idea.mybatisx.datasource.model.DbmsType;
import com.baomidou.plugin.idea.mybatisx.datasource.model.MybatisXDataSourceConfig;
import com.baomidou.plugin.idea.mybatisx.datasource.model.SecretMasker;
import com.baomidou.plugin.idea.mybatisx.datasource.model.SshAuthType;
import com.baomidou.plugin.idea.mybatisx.datasource.model.SshTunnelConfig;
import com.baomidou.plugin.idea.mybatisx.datasource.ui.DBeaverImportParser.DBeaverParseException;
import com.baomidou.plugin.idea.mybatisx.datasource.ui.DBeaverImportParser.ParseResult;
import com.baomidou.plugin.idea.mybatisx.datasource.ui.DBeaverImportParser.ParsedConnection;
import com.baomidou.plugin.idea.mybatisx.datasource.ui.DBeaverImportParser.PasswordStatus;
import com.baomidou.plugin.idea.mybatisx.datasource.ui.DBeaverImportParser.SkippedConnection;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.intellij.openapi.fileChooser.FileChooser;
import com.intellij.openapi.fileChooser.FileChooserDescriptor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.ui.JBColor;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTextField;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.ListSelectionModel;
import javax.swing.table.AbstractTableModel;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Dialog that lets the user choose a DBeaver 6.1+ {@code .dbeaver} directory,
 * {@code data-sources.json} file, or {@code .dbp} archive, preview and select supported
 * connections, and import them into MyBatisX standalone data sources.
 * <p>
 * All decrypted DB passwords, SSH passwords, and SSH key passphrases stay in {@code char[]}
 * buffers and are explicitly zero-filled on cancel, reload, or dialog disposal.
 */
public final class DBeaverImportDataSourceDialog extends DialogWrapper {

    public static final class ImportedDBeaverDataSource {
        private final MybatisXDataSourceConfig config;
        private char @Nullable [] dbPassword;
        private char @Nullable [] sshPassword;
        private char @Nullable [] sshPassphrase;

        ImportedDBeaverDataSource(@NotNull MybatisXDataSourceConfig config,
                                  char @Nullable [] dbPassword,
                                  char @Nullable [] sshPassword,
                                  char @Nullable [] sshPassphrase) {
            this.config = config;
            this.dbPassword = (dbPassword != null && dbPassword.length > 0)
                ? Arrays.copyOf(dbPassword, dbPassword.length)
                : null;
            this.sshPassword = (sshPassword != null && sshPassword.length > 0)
                ? Arrays.copyOf(sshPassword, sshPassword.length)
                : null;
            this.sshPassphrase = (sshPassphrase != null && sshPassphrase.length > 0)
                ? Arrays.copyOf(sshPassphrase, sshPassphrase.length)
                : null;
        }

        public @NotNull MybatisXDataSourceConfig config() {
            return config;
        }

        public boolean hasDbPassword() {
            return dbPassword != null && dbPassword.length > 0;
        }

        public char @Nullable [] takeDbPassword() {
            char[] current = this.dbPassword;
            this.dbPassword = null;
            return current;
        }

        public boolean hasSshPassword() {
            return sshPassword != null && sshPassword.length > 0;
        }

        public char @Nullable [] takeSshPassword() {
            char[] current = this.sshPassword;
            this.sshPassword = null;
            return current;
        }

        public boolean hasSshPassphrase() {
            return sshPassphrase != null && sshPassphrase.length > 0;
        }

        public char @Nullable [] takeSshPassphrase() {
            char[] current = this.sshPassphrase;
            this.sshPassphrase = null;
            return current;
        }

        public void wipe() {
            if (dbPassword != null) {
                Arrays.fill(dbPassword, '\0');
                dbPassword = null;
            }
            if (sshPassword != null) {
                Arrays.fill(sshPassword, '\0');
                sshPassword = null;
            }
            if (sshPassphrase != null) {
                Arrays.fill(sshPassphrase, '\0');
                sshPassphrase = null;
            }
        }
    }

    static final class PreviewRow {
        boolean selected = true;
        final MybatisXDataSourceConfig config;
        final PasswordStatus dbPasswordStatus;
        final PasswordStatus sshPasswordStatus;
        final PasswordStatus sshPassphraseStatus;
        private char @Nullable [] dbPassword;
        private char @Nullable [] sshPassword;
        private char @Nullable [] sshPassphrase;

        PreviewRow(@NotNull ParsedConnection parsed) {
            this.config = parsed.config().copy();
            this.dbPasswordStatus = parsed.dbPasswordStatus();
            this.sshPasswordStatus = parsed.sshPasswordStatus();
            this.sshPassphraseStatus = parsed.sshPassphraseStatus();
            this.dbPassword = parsed.copyDbPassword();
            this.sshPassword = parsed.copySshPassword();
            this.sshPassphrase = parsed.copySshPassphrase();
        }

        char @Nullable [] copyDbPassword() {
            return dbPassword == null ? null : Arrays.copyOf(dbPassword, dbPassword.length);
        }

        char @Nullable [] copySshPassword() {
            return sshPassword == null ? null : Arrays.copyOf(sshPassword, sshPassword.length);
        }

        char @Nullable [] copySshPassphrase() {
            return sshPassphrase == null ? null : Arrays.copyOf(sshPassphrase, sshPassphrase.length);
        }

        void wipePasswords() {
            if (dbPassword != null) {
                Arrays.fill(dbPassword, '\0');
                dbPassword = null;
            }
            if (sshPassword != null) {
                Arrays.fill(sshPassword, '\0');
                sshPassword = null;
            }
            if (sshPassphrase != null) {
                Arrays.fill(sshPassphrase, '\0');
                sshPassphrase = null;
            }
        }
    }

    private final @Nullable Project project;
    private final List<PreviewRow> rows = new ArrayList<>();
    private final DBeaverTableModel tableModel = new DBeaverTableModel(rows, this::updateOkActionState);
    private final JBTextField filePathField = new JBTextField();
    private final JButton selectAllButton = new JButton();
    private final JButton deselectAllButton = new JButton();
    private final JTextArea statusArea = new JTextArea();
    private JBTable table;

    public DBeaverImportDataSourceDialog(@Nullable Project project) {
        super(project, true);
        this.project = project;
        setTitle(MybatisXBundle.message("dbeaverImport.title"));
        setOKButtonText(MybatisXBundle.message("dbeaverImport.importButton"));
        setCancelButtonText(MybatisXBundle.message("common.button.cancel"));
        setResizable(true);
        init();
        updateOkActionState();
    }

    public @NotNull List<ImportedDBeaverDataSource> buildImportedDataSources() {
        return buildImportedDataSources(rows);
    }

    static @NotNull List<ImportedDBeaverDataSource> buildImportedDataSources(@NotNull List<PreviewRow> rows) {
        List<ImportedDBeaverDataSource> out = new ArrayList<>();
        for (PreviewRow row : rows) {
            if (!row.selected) {
                continue;
            }
            char[] dbPwd = row.copyDbPassword();
            char[] sshPwd = row.copySshPassword();
            char[] sshPassphrase = row.copySshPassphrase();
            try {
                out.add(new ImportedDBeaverDataSource(row.config.copy(), dbPwd, sshPwd, sshPassphrase));
            } finally {
                if (dbPwd != null) Arrays.fill(dbPwd, '\0');
                if (sshPwd != null) Arrays.fill(sshPwd, '\0');
                if (sshPassphrase != null) Arrays.fill(sshPassphrase, '\0');
            }
        }
        return out;
    }

    public void wipeSecrets() {
        for (PreviewRow row : rows) {
            row.wipePasswords();
        }
    }

    @Override
    public void doCancelAction() {
        wipeSecrets();
        super.doCancelAction();
    }

    @Override
    protected void dispose() {
        if (!isOK()) {
            wipeSecrets();
        }
        super.dispose();
    }

    @Override
    protected @NotNull JComponent createCenterPanel() {
        JPanel root = new JPanel(new BorderLayout(0, JBUI.scale(8)));
        root.setPreferredSize(JBUI.size(980, 440));
        root.setMinimumSize(JBUI.size(680, 320));

        // Top section: hint + file/directory chooser + selection buttons
        JPanel topPanel = new JPanel(new BorderLayout(0, JBUI.scale(6)));

        JTextArea hint = createWrappingLabel(MybatisXBundle.message("dbeaverImport.hint"));
        topPanel.add(hint, BorderLayout.NORTH);

        JPanel fileRow = new JPanel(new BorderLayout(JBUI.scale(6), 0));
        JBLabel fileLabel = new JBLabel(MybatisXBundle.message("dbeaverImport.fileLabel"));
        filePathField.setEditable(false);
        filePathField.getEmptyText().setText(MybatisXBundle.message("dbeaverImport.filePlaceholder"));
        JButton browseButton = new JButton(MybatisXBundle.message("dbeaverImport.browse"));
        browseButton.addActionListener(e -> chooseAndLoadSource());
        fileRow.add(fileLabel, BorderLayout.WEST);
        fileRow.add(filePathField, BorderLayout.CENTER);
        fileRow.add(browseButton, BorderLayout.EAST);
        topPanel.add(fileRow, BorderLayout.CENTER);

        JPanel selectionBar = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0));
        selectionBar.setBorder(JBUI.Borders.emptyTop(2));
        selectAllButton.setText(MybatisXBundle.message("dbeaverImport.selectAll"));
        selectAllButton.setEnabled(false);
        selectAllButton.addActionListener(e -> setAllSelected(true));
        deselectAllButton.setText(MybatisXBundle.message("dbeaverImport.deselectAll"));
        deselectAllButton.setEnabled(false);
        deselectAllButton.addActionListener(e -> setAllSelected(false));
        selectionBar.add(selectAllButton);
        selectionBar.add(deselectAllButton);
        topPanel.add(selectionBar, BorderLayout.SOUTH);

        root.add(topPanel, BorderLayout.NORTH);

        // Center table
        table = new JBTable(tableModel);
        table.setRowHeight(JBUI.scale(24));
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.getEmptyText().setText(MybatisXBundle.message("dbeaverImport.emptyInitial"));
        table.getColumnModel().getColumn(0).setMaxWidth(JBUI.scale(48));
        table.getColumnModel().getColumn(1).setPreferredWidth(JBUI.scale(140));
        table.getColumnModel().getColumn(2).setPreferredWidth(JBUI.scale(95));
        table.getColumnModel().getColumn(3).setPreferredWidth(JBUI.scale(85));
        table.getColumnModel().getColumn(4).setPreferredWidth(JBUI.scale(190));
        table.getColumnModel().getColumn(5).setPreferredWidth(JBUI.scale(100));
        table.getColumnModel().getColumn(6).setPreferredWidth(JBUI.scale(85));
        table.getColumnModel().getColumn(7).setPreferredWidth(JBUI.scale(105));
        table.getColumnModel().getColumn(8).setPreferredWidth(JBUI.scale(105));
        root.add(new JBScrollPane(table), BorderLayout.CENTER);

        // Bottom status / skipped / warning area
        configureWrappingArea(statusArea);
        statusArea.setText("");
        statusArea.setVisible(false);
        root.add(statusArea, BorderLayout.SOUTH);

        return root;
    }

    private void chooseAndLoadSource() {
        FileChooserDescriptor descriptor = new FileChooserDescriptor(true, true, false, false, false, false)
            .withShowHiddenFiles(true)
            .withFileFilter(vf -> vf.isDirectory()
                || "data-sources.json".equalsIgnoreCase(vf.getName())
                || "dbp".equalsIgnoreCase(vf.getExtension()))
            .withTitle(MybatisXBundle.message("dbeaverImport.chooseTitle"))
            .withDescription(MybatisXBundle.message("dbeaverImport.chooseDesc"));

        VirtualFile initialSelection = null;
        Path defaultDir = DBeaverImportParser.findExistingDefaultDBeaverDirectory();
        if (defaultDir != null) {
            initialSelection = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(defaultDir);
        }

        VirtualFile selected = FileChooser.chooseFile(descriptor, project, initialSelection);
        if (selected == null) {
            return;
        }
        Path path = Path.of(selected.getPath());
        filePathField.setText(path.toString());
        loadFromPath(path);
    }

    void loadFromPath(@NotNull Path path) {
        wipeSecrets();
        rows.clear();
        try (ParseResult result = DBeaverImportParser.parse(path)) {
            boolean anyDecryptFailed = result.isCredentialsDecryptFailed();
            for (ParsedConnection conn : result.connections()) {
                rows.add(new PreviewRow(conn));
                if (conn.dbPasswordStatus() == PasswordStatus.DECRYPT_FAILED
                    || conn.sshPasswordStatus() == PasswordStatus.DECRYPT_FAILED
                    || conn.sshPassphraseStatus() == PasswordStatus.DECRYPT_FAILED) {
                    anyDecryptFailed = true;
                }
            }
            tableModel.fireTableDataChanged();
            if (table != null) {
                table.getEmptyText().setText(MybatisXBundle.message("dbeaverImport.emptyParsed"));
            }

            StringBuilder status = new StringBuilder();
            String sourceName = path.getFileName() != null ? path.getFileName().toString() : path.toString();
            status.append(MybatisXBundle.message("dbeaverImport.status.loaded", rows.size(), sourceName));
            if (result.skippedCount() > 0) {
                status.append('\n').append(MybatisXBundle.message(
                    "dbeaverImport.status.skipped",
                    result.skippedCount(),
                    formatSkippedSummary(result.skippedConnections())
                ));
            }
            if (anyDecryptFailed) {
                status.append('\n').append(MybatisXBundle.message("dbeaverImport.status.decryptFailedNote"));
            }
            boolean warn = result.skippedCount() > 0 || anyDecryptFailed;
            statusArea.setForeground(warn ? JBColor.namedColor("Label.warningForeground", JBColor.ORANGE.darker()) : UIUtil.getContextHelpForeground());
            statusArea.setText(status.toString());
            statusArea.setVisible(true);
            statusArea.revalidate();
            statusArea.repaint();
        } catch (DBeaverParseException ex) {
            tableModel.fireTableDataChanged();
            if (table != null) {
                table.getEmptyText().setText(MybatisXBundle.message("dbeaverImport.emptyParsed"));
            }
            String errMsg = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
            statusArea.setForeground(JBColor.RED);
            statusArea.setText(MybatisXBundle.message("dbeaverImport.error.parseFailed", errMsg));
            statusArea.setVisible(true);
            statusArea.revalidate();
            statusArea.repaint();
        } finally {
            updateOkActionState();
        }
    }

    private void setAllSelected(boolean selected) {
        for (PreviewRow row : rows) {
            row.selected = selected;
        }
        tableModel.fireTableDataChanged();
        updateOkActionState();
    }

    private void updateOkActionState() {
        boolean hasRows = !rows.isEmpty();
        selectAllButton.setEnabled(hasRows);
        deselectAllButton.setEnabled(hasRows);
        boolean anySelected = false;
        for (PreviewRow row : rows) {
            if (row.selected) {
                anySelected = true;
                break;
            }
        }
        getOKAction().setEnabled(anySelected);
    }

    private static @NotNull String formatSkippedSummary(@NotNull List<SkippedConnection> skipped) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (SkippedConnection item : skipped) {
            counts.merge(item.rawType(), 1, Integer::sum);
        }
        StringBuilder sb = new StringBuilder();
        boolean first = true;
        for (Map.Entry<String, Integer> entry : counts.entrySet()) {
            if (!first) {
                sb.append(", ");
            }
            first = false;
            sb.append(entry.getKey());
            if (entry.getValue() > 1) {
                sb.append(" ×").append(entry.getValue());
            }
        }
        return sb.toString();
    }

    private static @NotNull String formatEndpoint(@NotNull MybatisXDataSourceConfig cfg) {
        if (cfg.isUseCustomUrl() && !cfg.getCustomJdbcUrl().isBlank()) {
            return SecretMasker.maskJdbcUrl(cfg.getCustomJdbcUrl());
        }
        DbmsType dbms = cfg.getDbmsTypeOption();
        if (dbms == DbmsType.SQLITE) {
            return cfg.getDatabase().isBlank() ? ":memory:" : cfg.getDatabase();
        }
        String host = cfg.getHost().isBlank() ? "localhost" : cfg.getHost();
        if (cfg.getPort() > 0) {
            return host + ":" + cfg.getPort();
        }
        return host;
    }

    private static @NotNull String formatPasswordStatus(@NotNull PasswordStatus status) {
        return switch (status) {
            case DECRYPTED -> MybatisXBundle.message("dbeaverImport.pwdStatus.decrypted");
            case MISSING -> MybatisXBundle.message("dbeaverImport.pwdStatus.missing");
            case DECRYPT_FAILED -> MybatisXBundle.message("dbeaverImport.pwdStatus.failed");
        };
    }

    private static @NotNull String formatSshStatus(@NotNull PreviewRow row) {
        SshTunnelConfig ssh = row.config.getSsh();
        if (!ssh.isEnabled()) {
            return "-";
        }
        if (row.sshPasswordStatus == PasswordStatus.DECRYPT_FAILED
            || row.sshPassphraseStatus == PasswordStatus.DECRYPT_FAILED) {
            return MybatisXBundle.message("dbeaverImport.ssh.pwdFailed");
        }
        if (ssh.getAuthTypeOption() == SshAuthType.KEY_PAIR) {
            if (row.sshPassphraseStatus == PasswordStatus.DECRYPTED) {
                return MybatisXBundle.message("dbeaverImport.ssh.keyPairWithPassphrase");
            }
            return MybatisXBundle.message("dbeaverImport.ssh.keyPair");
        }
        if (row.sshPasswordStatus == PasswordStatus.DECRYPTED) {
            return MybatisXBundle.message("dbeaverImport.ssh.enabledWithPwd");
        }
        return MybatisXBundle.message("dbeaverImport.ssh.enabled");
    }

    private static @NotNull JTextArea createWrappingLabel(@NotNull String text) {
        JTextArea area = new JTextArea(text);
        configureWrappingArea(area);
        return area;
    }

    private static void configureWrappingArea(@NotNull JTextArea area) {
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setEditable(false);
        area.setFocusable(false);
        area.setOpaque(false);
        area.setBorder(JBUI.Borders.empty());
        area.setFont(JBUI.Fonts.smallFont());
        area.setForeground(UIUtil.getContextHelpForeground());
        area.setColumns(24);
        area.setMinimumSize(new Dimension(0, 0));
    }

    private static final class DBeaverTableModel extends AbstractTableModel {
        private final List<PreviewRow> rows;
        private final Runnable onSelectionChanged;

        DBeaverTableModel(@NotNull List<PreviewRow> rows, @NotNull Runnable onSelectionChanged) {
            this.rows = rows;
            this.onSelectionChanged = onSelectionChanged;
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return 9;
        }

        @Override
        public String getColumnName(int column) {
            return switch (column) {
                case 0 -> MybatisXBundle.message("dbeaverImport.col.select");
                case 1 -> MybatisXBundle.message("dbeaverImport.col.name");
                case 2 -> MybatisXBundle.message("dbeaverImport.col.group");
                case 3 -> MybatisXBundle.message("dbeaverImport.col.dbms");
                case 4 -> MybatisXBundle.message("dbeaverImport.col.endpoint");
                case 5 -> MybatisXBundle.message("dbeaverImport.col.database");
                case 6 -> MybatisXBundle.message("dbeaverImport.col.username");
                case 7 -> MybatisXBundle.message("dbeaverImport.col.passwordStatus");
                case 8 -> MybatisXBundle.message("dbeaverImport.col.ssh");
                default -> "";
            };
        }

        @Override
        public Class<?> getColumnClass(int columnIndex) {
            return columnIndex == 0 ? Boolean.class : String.class;
        }

        @Override
        public boolean isCellEditable(int rowIndex, int columnIndex) {
            return columnIndex == 0;
        }

        @Override
        public Object getValueAt(int rowIndex, int columnIndex) {
            PreviewRow r = rows.get(rowIndex);
            return switch (columnIndex) {
                case 0 -> r.selected;
                case 1 -> r.config.getName();
                case 2 -> !r.config.getGroupPath().isBlank() ? r.config.getGroupPath() : "-";
                case 3 -> r.config.getDbmsTypeOption().getDisplayName();
                case 4 -> formatEndpoint(r.config);
                case 5 -> !r.config.getDatabase().isBlank() ? r.config.getDatabase() : "-";
                case 6 -> !r.config.getUsername().isBlank() ? r.config.getUsername() : "-";
                case 7 -> formatPasswordStatus(r.dbPasswordStatus);
                case 8 -> formatSshStatus(r);
                default -> "";
            };
        }

        @Override
        public void setValueAt(Object aValue, int rowIndex, int columnIndex) {
            if (columnIndex == 0 && rowIndex >= 0 && rowIndex < rows.size()) {
                rows.get(rowIndex).selected = Boolean.TRUE.equals(aValue);
                fireTableCellUpdated(rowIndex, 0);
                onSelectionChanged.run();
            }
        }
    }
}
