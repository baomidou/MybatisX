package com.baomidou.plugin.idea.mybatisx.datasource.ui;

import com.baomidou.plugin.idea.mybatisx.datasource.model.AuthType;
import com.baomidou.plugin.idea.mybatisx.datasource.model.DbmsType;
import com.baomidou.plugin.idea.mybatisx.datasource.model.MybatisXDataSourceConfig;
import com.baomidou.plugin.idea.mybatisx.datasource.model.SecretMasker;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.SpringConfigDataSourceScanner.CredentialPair;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.JdbcUrlParser;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.SpringConfigDataSourceScanner;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.SpringConfigDataSourceScanner.ParsedConfigFile;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.match.SpringConfigDataSourceScanner.RawJdbcEntry;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.module.ModuleManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ModuleRootManager;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.table.JBTable;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.ListSelectionModel;
import javax.swing.table.AbstractTableModel;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Discovers JDBC DataSources from the current project's Spring Boot / Spring config files
 * ({@code application*.yml}, {@code bootstrap*.yml}, {@code *.properties}, etc.) and lets
 * the user import selected entries (including detected username &amp; password) into MyBatisX
 * standalone DataSources backed by IntelliJ {@code PasswordSafe}.
 */
public final class SpringImportDataSourceDialog extends DialogWrapper {

    private static final long MAX_FILE_BYTES = 256 * 1024;
    private static final int MAX_DEPTH = 4;

    public static final class ImportedDataSource {
        private final MybatisXDataSourceConfig config;
        private char @Nullable [] password;

        ImportedDataSource(@NotNull MybatisXDataSourceConfig config, char @Nullable [] password) {
            this.config = config;
            this.password = (password != null && password.length > 0)
                ? Arrays.copyOf(password, password.length)
                : null;
        }

        public @NotNull MybatisXDataSourceConfig config() {
            return config;
        }

        public boolean hasPassword() {
            return password != null && password.length > 0;
        }

        public char @Nullable [] takePassword() {
            char[] current = this.password;
            this.password = null;
            return current;
        }

        public void wipe() {
            if (password != null) {
                Arrays.fill(password, '\0');
                password = null;
            }
        }
    }

    public record ConfigInput(@NotNull String fileName, @NotNull String content) {
    }

    static final class DiscoveredRow {
        boolean selected = true;
        final String suggestedName;
        final String sourceLabel;
        final DbmsType dbms;
        final JdbcUrlParser.ParsedJdbcUrl parsedUrl;
        final String maskedUrl;
        final String sanitizedRawUrl;
        final @Nullable String extractedUser;
        private char @Nullable [] extractedPassword;

        DiscoveredRow(@NotNull String suggestedName,
                      @NotNull String sourceLabel,
                      @NotNull DbmsType dbms,
                      @NotNull JdbcUrlParser.ParsedJdbcUrl parsedUrl,
                      @NotNull String sanitizedRawUrl,
                      @Nullable String extractedUser,
                      @Nullable String extractedPassword) {
            this.suggestedName = suggestedName;
            this.sourceLabel = sourceLabel;
            this.dbms = dbms;
            this.parsedUrl = parsedUrl;
            this.sanitizedRawUrl = sanitizedRawUrl;
            this.maskedUrl = SecretMasker.maskJdbcUrl(sanitizedRawUrl);
            this.extractedUser = extractedUser;
            this.extractedPassword = (extractedPassword != null && !extractedPassword.isEmpty())
                ? extractedPassword.toCharArray()
                : null;
        }

        boolean hasPassword() {
            return extractedPassword != null && extractedPassword.length > 0;
        }

        char @Nullable [] copyPassword() {
            return extractedPassword == null ? null : Arrays.copyOf(extractedPassword, extractedPassword.length);
        }

        void adoptPasswordIfMissing(@Nullable String candidatePassword) {
            if (!hasPassword() && candidatePassword != null && !candidatePassword.isEmpty()) {
                this.extractedPassword = candidatePassword.toCharArray();
            }
        }

        void wipePassword() {
            if (extractedPassword != null) {
                Arrays.fill(extractedPassword, '\0');
                extractedPassword = null;
            }
        }
    }

    private final List<DiscoveredRow> rows;
    private final ImportTableModel tableModel;

    public SpringImportDataSourceDialog(@NotNull Project project) {
        super(project, true);
        this.rows = scanProjectConfigs(project);
        this.tableModel = new ImportTableModel(rows);
        setTitle(MybatisXBundle.message("dataSource.importSpring.title"));
        setOKButtonText(MybatisXBundle.message("dataSource.importSpring.importButton"));
        setCancelButtonText(MybatisXBundle.message("common.button.cancel"));
        setResizable(true);
        init();
        getOKAction().setEnabled(!rows.isEmpty());
    }

    public @NotNull List<ImportedDataSource> buildImportedDataSources() {
        return buildImportedDataSources(rows);
    }

    public @NotNull List<MybatisXDataSourceConfig> buildImportedConfigs() {
        List<ImportedDataSource> items = buildImportedDataSources();
        List<MybatisXDataSourceConfig> configs = new ArrayList<>(items.size());
        for (ImportedDataSource item : items) {
            configs.add(item.config());
            item.wipe();
        }
        return configs;
    }

    static @NotNull List<ImportedDataSource> buildImportedDataSources(@NotNull List<DiscoveredRow> rows) {
        List<ImportedDataSource> out = new ArrayList<>();
        for (DiscoveredRow row : rows) {
            if (!row.selected) {
                continue;
            }
            MybatisXDataSourceConfig cfg = MybatisXDataSourceConfig.createDefault(row.suggestedName, row.dbms);
            JdbcUrlParser.ParsedJdbcUrl p = row.parsedUrl;
            if (p.host() != null && !p.host().isBlank() && !row.dbms.isFileBased() && row.dbms != DbmsType.CUSTOM) {
                cfg.setUseCustomUrl(false);
                cfg.setHost(p.host());
                Integer effectivePort = p.effectivePort();
                cfg.setPort(effectivePort != null ? effectivePort : row.dbms.getDefaultPort());
                String db = p.database() != null ? p.database() : (p.schema() != null ? p.schema() : "");
                cfg.setDatabase(db);
            } else {
                cfg.setUseCustomUrl(true);
                cfg.setCustomJdbcUrl(row.sanitizedRawUrl);
            }
            if (row.extractedUser != null && !row.extractedUser.isBlank()) {
                cfg.setUsername(row.extractedUser);
                if (cfg.getAuthTypeOption() == AuthType.NO_AUTH) {
                    cfg.setAuthTypeOption(AuthType.USER_PASSWORD);
                }
            }
            if (row.hasPassword() && cfg.getAuthTypeOption() == AuthType.NO_AUTH) {
                cfg.setAuthTypeOption(AuthType.USER_PASSWORD);
            }
            cfg.setComment("Imported from " + row.sourceLabel);
            out.add(new ImportedDataSource(cfg, row.copyPassword()));
        }
        return out;
    }

    public void wipeSecrets() {
        for (DiscoveredRow row : rows) {
            row.wipePassword();
        }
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
        root.setPreferredSize(JBUI.size(860, 360));
        root.setMinimumSize(JBUI.size(620, 260));

        JTextArea hint = new JTextArea(MybatisXBundle.message("dataSource.importSpring.hint"));
        hint.setLineWrap(true);
        hint.setWrapStyleWord(true);
        hint.setEditable(false);
        hint.setFocusable(false);
        hint.setOpaque(false);
        hint.setBorder(JBUI.Borders.empty());
        hint.setFont(JBUI.Fonts.smallFont());
        hint.setForeground(UIUtil.getContextHelpForeground());
        hint.setColumns(24);
        hint.setMinimumSize(new Dimension(0, 0));
        root.add(hint, BorderLayout.NORTH);

        JBTable table = new JBTable(tableModel);
        table.setRowHeight(JBUI.scale(24));
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.getEmptyText().setText(MybatisXBundle.message("dataSource.importSpring.empty"));
        table.getColumnModel().getColumn(0).setMaxWidth(JBUI.scale(48));
        table.getColumnModel().getColumn(1).setPreferredWidth(JBUI.scale(150));
        table.getColumnModel().getColumn(2).setPreferredWidth(JBUI.scale(80));
        table.getColumnModel().getColumn(3).setPreferredWidth(JBUI.scale(100));
        table.getColumnModel().getColumn(4).setPreferredWidth(JBUI.scale(70));
        table.getColumnModel().getColumn(5).setPreferredWidth(JBUI.scale(140));
        table.getColumnModel().getColumn(6).setPreferredWidth(JBUI.scale(260));

        root.add(new JBScrollPane(table), BorderLayout.CENTER);
        return root;
    }

    private static @NotNull List<DiscoveredRow> scanProjectConfigs(@NotNull Project project) {
        return ReadAction.compute(() -> {
            Map<String, DiscoveredRow> dedupRows = new LinkedHashMap<>();
            Set<VirtualFile> scannedDirs = new LinkedHashSet<>();

            Module[] modules = ModuleManager.getInstance(project).getModules();
            for (Module module : modules) {
                List<ConfigInput> moduleInputs = new ArrayList<>();
                Set<VirtualFile> moduleFiles = new LinkedHashSet<>();
                for (VirtualFile root : ModuleRootManager.getInstance(module).getSourceRoots()) {
                    if (scannedDirs.add(root)) {
                        collectCandidateFiles(root, 0, moduleFiles);
                    }
                }
                for (VirtualFile contentRoot : ModuleRootManager.getInstance(module).getContentRoots()) {
                    VirtualFile resDir = contentRoot.findFileByRelativePath("src/main/resources");
                    if (resDir != null && resDir.isDirectory() && scannedDirs.add(resDir)) {
                        collectCandidateFiles(resDir, 0, moduleFiles);
                    }
                }
                for (VirtualFile file : moduleFiles) {
                    try {
                        String text = new String(VfsUtilCore.loadText(file).getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
                        moduleInputs.add(new ConfigInput(file.getName(), text));
                    } catch (IOException ignored) {
                    }
                }
                discoverIntoMap(module.getName(), moduleInputs, dedupRows);
            }
            return new ArrayList<>(dedupRows.values());
        });
    }

    static @NotNull List<DiscoveredRow> discoverFromModuleFiles(@NotNull String moduleName,
                                                                 @NotNull List<ConfigInput> files) {
        Map<String, DiscoveredRow> dedupRows = new LinkedHashMap<>();
        discoverIntoMap(moduleName, files, dedupRows);
        return new ArrayList<>(dedupRows.values());
    }

    private static void discoverIntoMap(@NotNull String moduleName,
                                        @NotNull List<ConfigInput> files,
                                        @NotNull Map<String, DiscoveredRow> dedupRows) {
        if (files.isEmpty()) {
            return;
        }
        Map<String, String> moduleBaseFlat = new LinkedHashMap<>();
        for (ConfigInput input : files) {
            Map<String, String> base = SpringConfigDataSourceScanner.extractBaseFlatProperties(input.fileName(), input.content());
            if (!base.isEmpty()) {
                moduleBaseFlat.putAll(base);
            }
        }
        for (ConfigInput input : files) {
            ParsedConfigFile parsed = SpringConfigDataSourceScanner.parseContent(input.fileName(), input.content());
            for (RawJdbcEntry entry : parsed.jdbcEntries()) {
                SecretMasker.SanitizedUrlResult sanitized = SecretMasker.extractAndStripUrlSecrets(entry.parsedUrl().rawUrl());
                String username = entry.username();
                String password = entry.password();
                boolean isProfiled = parsed.fileProfile() != null || entry.documentProfile() != null;
                if (isProfiled && !moduleBaseFlat.isEmpty()) {
                    CredentialPair fallback = SpringConfigDataSourceScanner.resolveFallbackCredentials(
                        entry.propertyKey(), username, password, moduleBaseFlat
                    );
                    username = fallback.username();
                    password = fallback.password();
                }
                if (username == null || username.isBlank()) {
                    username = sanitized.extractedUsername();
                }
                if (password == null || password.isEmpty()) {
                    password = sanitized.extractedPassword();
                }

                String dedupKey = sanitized.sanitizedUrl() + "|" + (username != null ? username : "");
                DiscoveredRow existing = dedupRows.get(dedupKey);
                if (existing != null) {
                    existing.adoptPasswordIfMissing(password);
                    continue;
                }

                DbmsType dbms = DbmsType.detectFromUrl(sanitized.sanitizedUrl());
                String baseName = buildSuggestedName(moduleName, entry, parsed);
                String sourceLabel = moduleName + "/" + input.fileName();
                dedupRows.put(dedupKey, new DiscoveredRow(
                    baseName,
                    sourceLabel,
                    dbms,
                    entry.parsedUrl(),
                    sanitized.sanitizedUrl(),
                    username,
                    password
                ));
            }
        }
    }

    private static void collectCandidateFiles(@NotNull VirtualFile dir,
                                              int depth,
                                              @NotNull Set<VirtualFile> out) {
        if (depth > MAX_DEPTH || !dir.isDirectory()) {
            return;
        }
        VirtualFile[] children = dir.getChildren();
        if (children == null) {
            return;
        }
        for (VirtualFile child : children) {
            if (child.isDirectory()) {
                String name = child.getName();
                if (!name.startsWith(".") && !"target".equals(name) && !"build".equals(name) && !"node_modules".equals(name)) {
                    collectCandidateFiles(child, depth + 1, out);
                }
                continue;
            }
            if (!SpringConfigDataSourceScanner.isCandidateConfigFileName(child.getName())) {
                continue;
            }
            if (child.getLength() <= 0 || child.getLength() > MAX_FILE_BYTES) {
                continue;
            }
            out.add(child);
        }
    }

    private static @NotNull String buildSuggestedName(@NotNull String moduleName,
                                                      @NotNull RawJdbcEntry entry,
                                                      @NotNull ParsedConfigFile parsed) {
        StringBuilder sb = new StringBuilder();
        if (entry.parsedUrl().database() != null && !entry.parsedUrl().database().isBlank()) {
            sb.append(entry.parsedUrl().database());
        } else {
            sb.append(moduleName);
        }
        String profile = entry.documentProfile() != null ? entry.documentProfile() : parsed.fileProfile();
        if (profile != null && !profile.isBlank()) {
            sb.append(" (").append(profile).append(')');
        }
        if (entry.configKey() != null && !entry.configKey().isBlank()) {
            sb.append(" [").append(entry.configKey()).append(']');
        }
        return sb.toString();
    }

    private static final class ImportTableModel extends AbstractTableModel {
        private final List<DiscoveredRow> rows;

        ImportTableModel(@NotNull List<DiscoveredRow> rows) {
            this.rows = rows;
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
        public String getColumnName(int column) {
            return switch (column) {
                case 0 -> MybatisXBundle.message("dataSource.importSpring.col.select");
                case 1 -> MybatisXBundle.message("dataSource.importSpring.col.name");
                case 2 -> MybatisXBundle.message("dataSource.importSpring.col.dbms");
                case 3 -> MybatisXBundle.message("dataSource.importSpring.col.username");
                case 4 -> MybatisXBundle.message("dataSource.importSpring.col.password");
                case 5 -> MybatisXBundle.message("dataSource.importSpring.col.source");
                case 6 -> MybatisXBundle.message("dataSource.importSpring.col.url");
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
            DiscoveredRow r = rows.get(rowIndex);
            return switch (columnIndex) {
                case 0 -> r.selected;
                case 1 -> r.suggestedName;
                case 2 -> r.dbms.getDisplayName();
                case 3 -> (r.extractedUser != null && !r.extractedUser.isBlank()) ? r.extractedUser : "-";
                case 4 -> r.hasPassword() ? SecretMasker.MASK : "-";
                case 5 -> r.sourceLabel;
                case 6 -> r.maskedUrl;
                default -> "";
            };
        }

        @Override
        public void setValueAt(Object aValue, int rowIndex, int columnIndex) {
            if (columnIndex == 0 && rowIndex >= 0 && rowIndex < rows.size()) {
                rows.get(rowIndex).selected = Boolean.TRUE.equals(aValue);
                fireTableCellUpdated(rowIndex, 0);
            }
        }
    }
}
