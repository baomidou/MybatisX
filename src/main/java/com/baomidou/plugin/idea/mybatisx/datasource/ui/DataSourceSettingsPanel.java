package com.baomidou.plugin.idea.mybatisx.datasource.ui;

import com.baomidou.plugin.idea.mybatisx.datasource.driver.JdbcDriverManager;
import com.baomidou.plugin.idea.mybatisx.datasource.driver.JdbcDriverManager.DriverResolution;
import com.baomidou.plugin.idea.mybatisx.datasource.exec.StandaloneConnectionManager;
import com.baomidou.plugin.idea.mybatisx.datasource.exec.StandaloneConnectionManager.ConnectionTestResult;
import com.baomidou.plugin.idea.mybatisx.datasource.exporter.DBeaverDataSourceExporter;
import com.baomidou.plugin.idea.mybatisx.datasource.exporter.NavicatNcxExporter;
import com.baomidou.plugin.idea.mybatisx.datasource.exporter.NavicatNcxExporter.ExportCredentials;
import com.baomidou.plugin.idea.mybatisx.datasource.model.AuthType;
import com.baomidou.plugin.idea.mybatisx.datasource.model.DataSourceProviderMode;
import com.baomidou.plugin.idea.mybatisx.datasource.model.DbmsType;
import com.baomidou.plugin.idea.mybatisx.datasource.model.JdbcUrlComposer;
import com.baomidou.plugin.idea.mybatisx.datasource.model.MybatisXDataSourceConfig;
import com.baomidou.plugin.idea.mybatisx.datasource.model.NetworkProxyConfig;
import com.baomidou.plugin.idea.mybatisx.datasource.model.PasswordStoragePolicy;
import com.baomidou.plugin.idea.mybatisx.datasource.model.ProxyType;
import com.baomidou.plugin.idea.mybatisx.datasource.model.SecretMasker;
import com.baomidou.plugin.idea.mybatisx.datasource.model.SshAuthType;
import com.baomidou.plugin.idea.mybatisx.datasource.model.SshTunnelConfig;
import com.baomidou.plugin.idea.mybatisx.datasource.model.UrlParamEntry;
import com.baomidou.plugin.idea.mybatisx.datasource.network.SshTunnelManager;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.DataSourceSecretStore;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.DataSourceSecretStore.SecretKind;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.DataSourceSecretStore.TransientSecrets;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.MybatisXDataSourceState;
import com.baomidou.plugin.idea.mybatisx.datasource.ui.DBeaverImportDataSourceDialog.ImportedDBeaverDataSource;
import com.baomidou.plugin.idea.mybatisx.datasource.ui.NavicatImportDataSourceDialog.ImportedNavicatDataSource;
import com.baomidou.plugin.idea.mybatisx.datasource.ui.SpringImportDataSourceDialog.ImportedDataSource;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.setting.DataSourceQueryConfigurable;
import com.baomidou.plugin.idea.mybatisx.setting.SettingsSessionContext;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.DataGripExtractorPaths;
import com.baomidou.plugin.idea.mybatisx.ui.HelpTutorialButton;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.fileChooser.FileChooser;
import com.intellij.openapi.fileChooser.FileChooserDescriptor;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManager;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.ui.ColoredListCellRenderer;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.JBColor;
import com.intellij.ui.OnePixelSplitter;
import com.intellij.ui.SimpleListCellRenderer;
import com.intellij.ui.SimpleTextAttributes;
import com.intellij.ui.TitledSeparator;
import com.intellij.ui.ToolbarDecorator;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBList;
import com.intellij.ui.components.JBPasswordField;
import com.intellij.ui.components.JBScrollPane;
import com.intellij.ui.components.JBTabbedPane;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.PlatformIcons;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.ListSelectionModel;
import javax.swing.ScrollPaneConstants;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Rectangle;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Full-featured IntelliJ-styled settings &amp; management panel for MyBatisX standalone DataSources:
 * <ul>
 *   <li>Master-detail DataSource editor (General / SSH &amp; Proxy / URL Params / Driver &amp; Advanced)</li>
 *   <li>Strict password masking &amp; IntelliJ {@code PasswordSafe} integration (no plaintext XML secrets)</li>
 *   <li>SSH tunnel (password, key pair, OpenSSH config, multi-hop jump host) &amp; SOCKS5 / HTTP / IDE proxy</li>
 *   <li>Per-DBMS Global Default URL Parameters &amp; per-DataSource override/merge preview</li>
 *   <li>Dynamic JDBC driver auto-discovery &amp; optional Maven download</li>
 *   <li>Spring Boot config discovery import &amp; asynchronous Test Connection</li>
 * </ul>
 */
public final class DataSourceSettingsPanel {

    private static final Color SUCCESS_FG = new JBColor(new Color(0x1A7F37), new Color(0x57AB5A));
    private static final Color ERROR_FG = new JBColor(new Color(0xCF222E), new Color(0xF85149));
    private static final Color WARN_FG = new JBColor(new Color(0x9A6700), new Color(0xE3B341));
    private static final Color INFO_BG = new JBColor(new Color(0xF0F6FC), new Color(0x232B36));

    private static final String CARD_EMPTY = "EMPTY";
    private static final String CARD_EDITOR = "EDITOR";

    static final int MIN_PANEL_WIDTH = 520;
    static final int MIN_PANEL_HEIGHT = 360;

    public static final class WorkingSnapshot implements AutoCloseable {
        final List<MybatisXDataSourceConfig> dataSources;
        final Map<DbmsType, List<UrlParamEntry>> defaultsByDbms;
        final Map<String, TransientSecrets> pendingSecrets;
        final Set<String> deletedIds;
        final @Nullable String selectedDsId;
        final String mavenRepo;
        final String driversDir;
        final boolean showInUltimate;
        final @NotNull DataSourceProviderMode providerMode;
        final boolean validateTagSqlSyntax;
        final int activeMainTab;
        final int activeDetailTab;

        WorkingSnapshot(@NotNull List<MybatisXDataSourceConfig> dataSources,
                        @NotNull Map<DbmsType, List<UrlParamEntry>> defaultsByDbms,
                        @NotNull Map<String, TransientSecrets> pendingSecrets,
                        @NotNull Set<String> deletedIds,
                        @Nullable String selectedDsId,
                        @NotNull String mavenRepo,
                        @NotNull String driversDir,
                        boolean showInUltimate,
                        int activeMainTab,
                        int activeDetailTab) {
            this(
                dataSources,
                defaultsByDbms,
                pendingSecrets,
                deletedIds,
                selectedDsId,
                mavenRepo,
                driversDir,
                showInUltimate,
                DataSourceProviderMode.resolveEffective(null, DataGripExtractorPaths.isDatabasePluginAvailable()),
                true,
                activeMainTab,
                activeDetailTab
            );
        }

        WorkingSnapshot(@NotNull List<MybatisXDataSourceConfig> dataSources,
                        @NotNull Map<DbmsType, List<UrlParamEntry>> defaultsByDbms,
                        @NotNull Map<String, TransientSecrets> pendingSecrets,
                        @NotNull Set<String> deletedIds,
                        @Nullable String selectedDsId,
                        @NotNull String mavenRepo,
                        @NotNull String driversDir,
                        boolean showInUltimate,
                        @NotNull DataSourceProviderMode providerMode,
                        boolean validateTagSqlSyntax,
                        int activeMainTab,
                        int activeDetailTab) {
            this.dataSources = dataSources;
            this.defaultsByDbms = defaultsByDbms;
            this.pendingSecrets = new LinkedHashMap<>(pendingSecrets);
            this.deletedIds = deletedIds;
            this.selectedDsId = selectedDsId;
            this.mavenRepo = mavenRepo;
            this.driversDir = driversDir;
            this.showInUltimate = showInUltimate;
            this.providerMode = providerMode;
            this.validateTagSqlSyntax = validateTagSqlSyntax;
            this.activeMainTab = activeMainTab;
            this.activeDetailTab = activeDetailTab;
        }

        public void wipe() {
            for (TransientSecrets ts : pendingSecrets.values()) {
                if (ts != null) {
                    ts.wipe();
                }
            }
            pendingSecrets.clear();
        }

        @Override
        public void close() {
            wipe();
        }
    }

    private final @Nullable Project contextProject;
    private final boolean databasePluginAvailable = DataGripExtractorPaths.isDatabasePluginAvailable();

    // Working copies (never mutate persisted state until apply())
    private final List<MybatisXDataSourceConfig> workingDataSources = new ArrayList<>();
    private final Map<DbmsType, List<UrlParamEntry>> workingDefaultsByDbms = new EnumMap<>(DbmsType.class);
    private final Map<String, TransientSecrets> pendingSecretsByDsId = new LinkedHashMap<>();
    private final Set<String> pendingDeletedIds = new LinkedHashSet<>();
    private final Map<String, Map<SecretKind, Boolean>> storedSecretPresence = new LinkedHashMap<>();

    private boolean loadingUi;
    private boolean disposed;
    private @Nullable MybatisXDataSourceConfig currentEditingDs;
    private DbmsType currentDefaultParamsDbms = DbmsType.MYSQL;

    // Root & Top Tabs
    private final JPanel rootPanel;
    private JPanel envBannerPanel;
    private final SettingsSessionContext.CascadeDisabledBanner cascadeBanner =
        new SettingsSessionContext.CascadeDisabledBanner(() ->
            SettingsSessionContext.navigateToConfigurable(getRootPanel(), DataSourceQueryConfigurable.ID)
        );
    private @NotNull DataSourceProviderMode activeProviderMode = DataSourceProviderMode.MYBATISX;
    private boolean cascadeEnabled = true;
    private final JBLabel envBannerIconLabel = new JBLabel(AllIcons.General.Information);
    private final WrappingHintArea envBannerArea = new WrappingHintArea();
    private final HelpTutorialButton overviewHelpButton =
        new HelpTutorialButton("tutorial.dataSource.overview.title", "tutorial.dataSource.overview.body");
    private final JBLabel providerModeLabel = new JBLabel();
    private final ComboBox<DataSourceProviderMode> providerModeCombo = new ComboBox<>(DataSourceProviderMode.values());
    private final JBCheckBox validateTagSqlSyntaxCheck = new JBCheckBox("", true);
    private final JBTabbedPane mainTabs = new JBTabbedPane();

    // Left list of DataSources
    private final DefaultListModel<MybatisXDataSourceConfig> dsListModel = new DefaultListModel<>();
    private final JBList<MybatisXDataSourceConfig> dsList = new JBList<>(dsListModel);

    // Right card layout
    private final CardLayout rightCardLayout = new CardLayout();
    private final JPanel rightCardPanel = new JPanel(rightCardLayout);
    private final JBLabel emptySelectionLabel = new JBLabel("", SwingConstants.CENTER);
    private final JBTabbedPane detailTabs = new JBTabbedPane();

    // --- Detail Tab 1: General ---
    private final JBLabel nameLabel = new JBLabel();
    private final JBTextField nameField = new JBTextField();
    private final JBLabel groupLabel = new JBLabel();
    private final JBTextField groupField = new JBTextField();
    private final JBLabel dbmsLabel = new JBLabel();
    private final ComboBox<DbmsType> dbmsCombo = new ComboBox<>(DbmsType.values());
    private final JBCheckBox useCustomUrlCheck = new JBCheckBox();
    private final JBLabel hostLabel = new JBLabel();
    private final JBTextField hostField = new JBTextField();
    private final JBLabel portLabel = new JBLabel();
    private final JBTextField portField = new JBTextField();
    private final JBLabel databaseLabel = new JBLabel();
    private final JBTextField databaseField = new JBTextField();
    private final JButton browseDbFileButton = new JButton();
    private final JBLabel oracleModeLabel = new JBLabel();
    private final ComboBox<String> oracleModeCombo = new ComboBox<>(new String[]{
        MybatisXDataSourceConfig.ORACLE_MODE_SERVICE,
        MybatisXDataSourceConfig.ORACLE_MODE_SID
    });
    private final JBLabel customUrlLabel = new JBLabel();
    private final JBTextField customUrlField = new JBTextField();
    private final WrappingHintArea urlSanitizeHintArea = new WrappingHintArea();

    private final JBLabel authTypeLabel = new JBLabel();
    private final ComboBox<AuthType> authTypeCombo = new ComboBox<>(AuthType.values());
    private final JBLabel usernameLabel = new JBLabel();
    private final JBTextField usernameField = new JBTextField();
    private final JBLabel passwordLabel = new JBLabel();
    private final JBPasswordField dbPasswordField = new JBPasswordField();
    private final JToggleButton dbPasswordRevealToggle = new JToggleButton(AllIcons.Actions.Show);
    private final JButton dbPasswordClearButton = new JButton();
    private final WrappingHintArea dbPasswordStatusArea = new WrappingHintArea();
    private final JBLabel passwordPolicyLabel = new JBLabel();
    private final ComboBox<PasswordStoragePolicy> dbPasswordPolicyCombo = new ComboBox<>(PasswordStoragePolicy.values());
    private final JBCheckBox readOnlyCheck = new JBCheckBox();
    private final JBLabel commentLabel = new JBLabel();
    private final JBTextField commentField = new JBTextField();
    private final JBLabel effectiveUrlPreviewLabel = new JBLabel();
    private final JBTextField effectiveUrlPreviewField = new JBTextField();

    // --- Detail Tab 2: SSH & Proxy ---
    private final TitledSeparator sshSectionSeparator = new TitledSeparator();
    private final JBCheckBox sshEnabledCheck = new JBCheckBox();
    private final JBLabel sshHostLabel = new JBLabel();
    private final JBTextField sshHostField = new JBTextField();
    private final JBLabel sshPortLabel = new JBLabel();
    private final JBTextField sshPortField = new JBTextField();
    private final JBLabel sshUserLabel = new JBLabel();
    private final JBTextField sshUserField = new JBTextField();
    private final JBLabel sshAuthTypeLabel = new JBLabel();
    private final ComboBox<SshAuthType> sshAuthTypeCombo = new ComboBox<>(SshAuthType.values());
    private final JBLabel sshPasswordLabel = new JBLabel();
    private final JBPasswordField sshPasswordField = new JBPasswordField();
    private final JButton sshPasswordClearButton = new JButton();
    private final JBLabel sshKeyPathLabel = new JBLabel();
    private final JBTextField sshKeyPathField = new JBTextField();
    private final JButton browseSshKeyButton = new JButton();
    private final JBLabel sshPassphraseLabel = new JBLabel();
    private final JBPasswordField sshPassphraseField = new JBPasswordField();
    private final JButton sshPassphraseClearButton = new JButton();
    private final JBLabel sshOpenSshConfigLabel = new JBLabel();
    private final JBTextField sshOpenSshConfigField = new JBTextField();
    private final JButton browseOpenSshConfigButton = new JButton();
    private final JBLabel sshHostKeyModeLabel = new JBLabel();
    private final ComboBox<String> sshHostKeyModeCombo = new ComboBox<>(new String[]{
        SshTunnelConfig.HOST_KEY_NO,
        SshTunnelConfig.HOST_KEY_ACCEPT_NEW,
        SshTunnelConfig.HOST_KEY_YES
    });
    private final JBLabel sshKnownHostsLabel = new JBLabel();
    private final JBTextField sshKnownHostsField = new JBTextField();
    private final JBLabel sshKeepAliveLabel = new JBLabel();
    private final JBTextField sshKeepAliveField = new JBTextField();
    private final JBLabel sshPolicyLabel = new JBLabel();
    private final ComboBox<PasswordStoragePolicy> sshPolicyCombo = new ComboBox<>(PasswordStoragePolicy.values());
    private final JBCheckBox sshUseProxyCheck = new JBCheckBox();

    private final TitledSeparator jumpSectionSeparator = new TitledSeparator();
    private final JBCheckBox jumpEnabledCheck = new JBCheckBox();
    private final JBLabel jumpHostLabel = new JBLabel();
    private final JBTextField jumpHostField = new JBTextField();
    private final JBLabel jumpPortLabel = new JBLabel();
    private final JBTextField jumpPortField = new JBTextField();
    private final JBLabel jumpUserLabel = new JBLabel();
    private final JBTextField jumpUserField = new JBTextField();
    private final JBLabel jumpAuthTypeLabel = new JBLabel();
    private final ComboBox<SshAuthType> jumpAuthTypeCombo = new ComboBox<>(new SshAuthType[]{
        SshAuthType.PASSWORD, SshAuthType.KEY_PAIR
    });
    private final JBLabel jumpPasswordLabel = new JBLabel();
    private final JBPasswordField jumpPasswordField = new JBPasswordField();
    private final JButton jumpPasswordClearButton = new JButton();
    private final JBLabel jumpKeyPathLabel = new JBLabel();
    private final JBTextField jumpKeyPathField = new JBTextField();
    private final JButton browseJumpKeyButton = new JButton();
    private final JBLabel jumpPassphraseLabel = new JBLabel();
    private final JBPasswordField jumpPassphraseField = new JBPasswordField();
    private final JButton jumpPassphraseClearButton = new JButton();

    private final TitledSeparator proxySectionSeparator = new TitledSeparator();
    private final JBLabel proxyTypeLabel = new JBLabel();
    private final ComboBox<ProxyType> proxyTypeCombo = new ComboBox<>(ProxyType.values());
    private final JBLabel proxyHostLabel = new JBLabel();
    private final JBTextField proxyHostField = new JBTextField();
    private final JBLabel proxyPortLabel = new JBLabel();
    private final JBTextField proxyPortField = new JBTextField();
    private final JBCheckBox proxyAuthCheck = new JBCheckBox();
    private final JBLabel proxyUserLabel = new JBLabel();
    private final JBTextField proxyUserField = new JBTextField();
    private final JBLabel proxyPasswordLabel = new JBLabel();
    private final JBPasswordField proxyPasswordField = new JBPasswordField();
    private final JButton proxyPasswordClearButton = new JButton();
    private final JBLabel proxyPolicyLabel = new JBLabel();
    private final ComboBox<PasswordStoragePolicy> proxyPolicyCombo = new ComboBox<>(PasswordStoragePolicy.values());

    // --- Detail Tab 3: URL Params ---
    private final JBCheckBox applyDefaultUrlParamsCheck = new JBCheckBox();
    private final UrlParamsTablePanel dsUrlParamsTable = new UrlParamsTablePanel();
    private final WrappingHintArea dsUrlParamsHintArea = new WrappingHintArea();
    private final JBLabel dsUrlParamsPreviewLabel = new JBLabel();
    private final JBTextField dsUrlParamsPreviewField = new JBTextField();

    // --- Detail Tab 4: Driver & Advanced ---
    private final JBLabel driverStatusTitleLabel = new JBLabel();
    private final JBLabel driverStatusLabel = new JBLabel();
    private final JButton detectDriverButton = new JButton(AllIcons.Actions.Refresh);
    private final JButton downloadDriverButton = new JButton(AllIcons.Actions.Download);
    private final JBLabel driverClassLabel = new JBLabel();
    private final JBTextField driverClassField = new JBTextField();
    private final JBLabel driverJarsLabel = new JBLabel();
    private final DefaultListModel<String> driverJarsModel = new DefaultListModel<>();
    private final JBList<String> driverJarsList = new JBList<>(driverJarsModel);
    private final JBLabel connectTimeoutLabel = new JBLabel();
    private final JBTextField connectTimeoutField = new JBTextField();
    private final JBLabel queryTimeoutLabel = new JBLabel();
    private final JBTextField queryTimeoutField = new JBTextField();

    // Bottom Test Connection bar
    private final JButton testConnectionButton = new JButton(AllIcons.Actions.Execute);
    private final JBLabel testResultLabel = new JBLabel();

    // --- Main Tab 2: Global Default URL Params & Driver Settings ---
    private final TitledSeparator defaultParamsSeparator = new TitledSeparator();
    private final JBLabel defaultParamsDbmsLabel = new JBLabel();
    private final ComboBox<DbmsType> defaultParamsDbmsCombo = new ComboBox<>(DbmsType.values());
    private final JButton resetDefaultParamsButton = new JButton();
    private final UrlParamsTablePanel defaultUrlParamsTable = new UrlParamsTablePanel();
    private final JBLabel defaultParamsPreviewLabel = new JBLabel();
    private final JBTextField defaultParamsPreviewField = new JBTextField();
    private final TitledSeparator globalOptionsSeparator = new TitledSeparator();
    private final JBLabel mavenRepoLabel = new JBLabel();
    private final JBTextField mavenRepoField = new JBTextField();
    private final JBLabel driversDirLabel = new JBLabel();
    private final JBTextField driversDirField = new JBTextField();
    private final JButton browseDriversDirButton = new JButton();
    private final JBCheckBox showInUltimateCheck = new JBCheckBox();

    private char defaultPasswordEchoChar;

    public DataSourceSettingsPanel(@Nullable Project project) {
        this(project, null, null);
    }

    public DataSourceSettingsPanel(@Nullable Project project, @Nullable Runnable popOutHandler) {
        this(project, popOutHandler, null);
    }

    DataSourceSettingsPanel(@Nullable Project project,
                            @Nullable Runnable popOutHandler,
                            @Nullable WorkingSnapshot initialSnapshot) {
        this.contextProject = project;
        this.defaultPasswordEchoChar = dbPasswordField.getEchoChar() == 0 ? '\u2022' : dbPasswordField.getEchoChar();

        configureRenderers();
        configureFields();

        AdaptiveRootPanel root = new AdaptiveRootPanel();
        root.setBorder(JBUI.Borders.empty(4, 6));
        root.setMinimumSize(JBUI.size(MIN_PANEL_WIDTH, MIN_PANEL_HEIGHT));
        JPanel northHeader = new JPanel(new BorderLayout(0, 0));
        northHeader.setOpaque(false);
        this.envBannerPanel = buildEnvironmentBanner();
        northHeader.add(this.envBannerPanel, BorderLayout.NORTH);
        northHeader.add(this.cascadeBanner.getPanel(), BorderLayout.SOUTH);
        root.add(northHeader, BorderLayout.NORTH);

        mainTabs.addTab("", buildDataSourcesTab());
        mainTabs.addTab("", buildGlobalDefaultsTab());
        mainTabs.setMinimumSize(JBUI.size(460, 260));
        root.add(mainTabs, BorderLayout.CENTER);
        this.rootPanel = root;

        wireListeners();
        applyTexts();
        if (initialSnapshot != null) {
            restoreWorkingSnapshot(initialSnapshot);
        } else {
            resetFromState();
        }
    }

    public @NotNull JPanel getRootPanel() {
        return rootPanel;
    }

    public void commitEditsForSnapshot() {
        commitCurrentDsEditorToModel();
        saveCurrentDefaultParamsTableToMap();
    }

    public @NotNull WorkingSnapshot captureWorkingSnapshot() {
        commitEditsForSnapshot();
        List<MybatisXDataSourceConfig> dsCopies = new ArrayList<>(workingDataSources.size());
        for (MybatisXDataSourceConfig cfg : workingDataSources) {
            if (cfg != null) {
                dsCopies.add(cfg.copy());
            }
        }
        Map<DbmsType, List<UrlParamEntry>> defaultsCopy = new EnumMap<>(DbmsType.class);
        for (Map.Entry<DbmsType, List<UrlParamEntry>> e : workingDefaultsByDbms.entrySet()) {
            defaultsCopy.put(e.getKey(), copyParams(e.getValue()));
        }
        Map<String, TransientSecrets> secretsCopy = new LinkedHashMap<>();
        for (Map.Entry<String, TransientSecrets> e : pendingSecretsByDsId.entrySet()) {
            if (e.getValue() != null && !e.getValue().isEmpty()) {
                secretsCopy.put(e.getKey(), e.getValue().copy());
            }
        }
        return new WorkingSnapshot(
            dsCopies,
            defaultsCopy,
            secretsCopy,
            new LinkedHashSet<>(pendingDeletedIds),
            currentEditingDs != null ? currentEditingDs.getId() : null,
            mavenRepoField.getText(),
            driversDirField.getText(),
            showInUltimateCheck.isSelected(),
            getSelectedProviderMode(),
            validateTagSqlSyntaxCheck.isSelected(),
            mainTabs.getSelectedIndex(),
            detailTabs.getSelectedIndex()
        );
    }

    public void restoreWorkingSnapshot(@NotNull WorkingSnapshot snapshot) {
        wipePendingSecrets();
        pendingDeletedIds.clear();
        storedSecretPresence.clear();
        workingDataSources.clear();
        for (MybatisXDataSourceConfig cfg : snapshot.dataSources) {
            if (cfg != null) {
                workingDataSources.add(cfg.copy());
            }
        }
        workingDefaultsByDbms.clear();
        for (Map.Entry<DbmsType, List<UrlParamEntry>> e : snapshot.defaultsByDbms.entrySet()) {
            workingDefaultsByDbms.put(e.getKey(), copyParams(e.getValue()));
        }
        for (Map.Entry<String, TransientSecrets> e : snapshot.pendingSecrets.entrySet()) {
            if (e.getValue() != null && !e.getValue().isEmpty()) {
                pendingSecretsByDsId.put(e.getKey(), e.getValue().copy());
            }
        }
        pendingDeletedIds.addAll(snapshot.deletedIds);

        loadingUi = true;
        try {
            dsListModel.clear();
            for (MybatisXDataSourceConfig cfg : workingDataSources) {
                dsListModel.addElement(cfg);
            }
            mavenRepoField.setText(snapshot.mavenRepo);
            driversDirField.setText(snapshot.driversDir);
            showInUltimateCheck.setSelected(snapshot.showInUltimate);
            providerModeCombo.setSelectedItem(snapshot.providerMode);
            validateTagSqlSyntaxCheck.setSelected(snapshot.validateTagSqlSyntax);
            defaultParamsDbmsCombo.setSelectedItem(currentDefaultParamsDbms);
            loadDefaultParamsTableFor(currentDefaultParamsDbms);
            testResultLabel.setText("");
            if (snapshot.activeMainTab >= 0 && snapshot.activeMainTab < mainTabs.getTabCount()) {
                mainTabs.setSelectedIndex(snapshot.activeMainTab);
            }
            if (snapshot.activeDetailTab >= 0 && snapshot.activeDetailTab < detailTabs.getTabCount()) {
                detailTabs.setSelectedIndex(snapshot.activeDetailTab);
            }
        } finally {
            loadingUi = false;
        }

        int selectIdx = -1;
        if (snapshot.selectedDsId != null) {
            for (int i = 0; i < workingDataSources.size(); i++) {
                if (Objects.equals(workingDataSources.get(i).getId(), snapshot.selectedDsId)) {
                    selectIdx = i;
                    break;
                }
            }
        }
        if (selectIdx < 0 && !workingDataSources.isEmpty()) {
            selectIdx = 0;
        }
        if (selectIdx >= 0) {
            dsList.setSelectedIndex(selectIdx);
            loadSelectedDsIntoEditor();
        } else {
            currentEditingDs = null;
            rightCardLayout.show(rightCardPanel, CARD_EMPTY);
        }
        rootPanel.revalidate();
        rootPanel.repaint();
    }

    private @Nullable Project resolveActiveProject() {
        if (contextProject != null && !contextProject.isDisposed()) {
            return contextProject;
        }
        try {
            Project[] open = ProjectManager.getInstance().getOpenProjects();
            for (Project p : open) {
                if (p != null && !p.isDisposed()) {
                    return p;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private void configureRenderers() {
        dsList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        dsList.setCellRenderer(new ColoredListCellRenderer<>() {
            @Override
            protected void customizeCellRenderer(@NotNull JList<? extends MybatisXDataSourceConfig> list,
                                                 MybatisXDataSourceConfig value,
                                                 int index,
                                                 boolean selected,
                                                 boolean hasFocus) {
                if (value == null) return;
                setIcon(AllIcons.Nodes.DataTables);
                String display = value.getName().isBlank() ? value.getId() : value.getName();
                append(display, SimpleTextAttributes.REGULAR_BOLD_ATTRIBUTES);
                append(" [" + value.getDbmsTypeOption().getDisplayName() + "]", SimpleTextAttributes.GRAYED_ATTRIBUTES);
                if (value.getSsh().isEnabled()) {
                    append(" SSH", SimpleTextAttributes.LINK_PLAIN_ATTRIBUTES);
                }
                if (value.getProxy().isActive()) {
                    append(" Proxy", SimpleTextAttributes.GRAYED_ITALIC_ATTRIBUTES);
                }
                if (value.isReadOnly()) {
                    append(" (RO)", SimpleTextAttributes.GRAYED_ATTRIBUTES);
                }
                if (!value.getGroupPath().isBlank()) {
                    append("  · " + value.getGroupPath(), SimpleTextAttributes.GRAYED_ATTRIBUTES);
                }
            }
        });

        authTypeCombo.setRenderer(SimpleListCellRenderer.create("", v ->
            v == null ? "" : MybatisXBundle.message(v.getBundleKey())
        ));
        SimpleListCellRenderer<PasswordStoragePolicy> policyRenderer = SimpleListCellRenderer.create("", v ->
            v == null ? "" : MybatisXBundle.message(v.getBundleKey())
        );
        dbPasswordPolicyCombo.setRenderer(policyRenderer);
        sshPolicyCombo.setRenderer(policyRenderer);
        proxyPolicyCombo.setRenderer(policyRenderer);

        SimpleListCellRenderer<SshAuthType> sshAuthRenderer = SimpleListCellRenderer.create("", v ->
            v == null ? "" : MybatisXBundle.message(v.getBundleKey())
        );
        sshAuthTypeCombo.setRenderer(sshAuthRenderer);
        jumpAuthTypeCombo.setRenderer(sshAuthRenderer);

        proxyTypeCombo.setRenderer(SimpleListCellRenderer.create("", v ->
            v == null ? "" : MybatisXBundle.message(v.getBundleKey())
        ));

        sshHostKeyModeCombo.setRenderer(SimpleListCellRenderer.create("", mode -> {
            if (SshTunnelConfig.HOST_KEY_YES.equals(mode)) {
                return MybatisXBundle.message("dataSource.sshHostKey.yes");
            }
            if (SshTunnelConfig.HOST_KEY_ACCEPT_NEW.equals(mode)) {
                return MybatisXBundle.message("dataSource.sshHostKey.acceptNew");
            }
            return MybatisXBundle.message("dataSource.sshHostKey.no");
        }));

        oracleModeCombo.setRenderer(SimpleListCellRenderer.create("", mode ->
            MybatisXDataSourceConfig.ORACLE_MODE_SID.equals(mode) ? "SID" : "Service Name"
        ));

        providerModeCombo.setRenderer(SimpleListCellRenderer.create("", mode -> {
            if (mode == null) {
                return "";
            }
            String text = MybatisXBundle.message(mode.getBundleKey());
            if (mode == DataSourceProviderMode.DATAGRIP && !databasePluginAvailable) {
                return MybatisXBundle.message("dataSource.providerMode.datagripUnavailable", text);
            }
            return text;
        }));
    }

    private void configureFields() {
        Font mono = new Font(Font.MONOSPACED, Font.PLAIN, Math.max(11, UIUtil.getLabelFont().getSize() - 1));
        effectiveUrlPreviewField.setEditable(false);
        effectiveUrlPreviewField.setFont(mono);
        dsUrlParamsPreviewField.setEditable(false);
        dsUrlParamsPreviewField.setFont(mono);
        defaultParamsPreviewField.setEditable(false);
        defaultParamsPreviewField.setFont(mono);

        configureStretchInput(nameField);
        configureStretchInput(groupField);
        configureStretchInput(hostField);
        configureStretchInput(databaseField);
        configureStretchInput(customUrlField);
        configureStretchInput(usernameField);
        configureStretchInput(dbPasswordField);
        configureStretchInput(commentField);
        configureStretchInput(effectiveUrlPreviewField);

        configureStretchInput(sshHostField);
        configureStretchInput(sshUserField);
        configureStretchInput(sshPasswordField);
        configureStretchInput(sshKeyPathField);
        configureStretchInput(sshPassphraseField);
        configureStretchInput(sshOpenSshConfigField);
        configureStretchInput(sshKnownHostsField);
        configureStretchInput(sshKeepAliveField);

        configureStretchInput(jumpHostField);
        configureStretchInput(jumpUserField);
        configureStretchInput(jumpPasswordField);
        configureStretchInput(jumpKeyPathField);
        configureStretchInput(jumpPassphraseField);

        configureStretchInput(proxyHostField);
        configureStretchInput(proxyUserField);
        configureStretchInput(proxyPasswordField);

        configureStretchInput(dsUrlParamsPreviewField);
        configureStretchInput(driverClassField);
        configureStretchInput(defaultParamsPreviewField);
        configureStretchInput(mavenRepoField);
        configureStretchInput(driversDirField);

        configureNumericInput(portField, 7);
        configureNumericInput(sshPortField, 6);
        configureNumericInput(jumpPortField, 6);
        configureNumericInput(proxyPortField, 6);
        configureNumericInput(connectTimeoutField, 6);
        configureNumericInput(queryTimeoutField, 6);

        configureAdaptiveCombo(dbmsCombo);
        configureAdaptiveCombo(oracleModeCombo);
        configureAdaptiveCombo(authTypeCombo);
        configureAdaptiveCombo(dbPasswordPolicyCombo);
        configureAdaptiveCombo(sshAuthTypeCombo);
        configureAdaptiveCombo(sshHostKeyModeCombo);
        configureAdaptiveCombo(sshPolicyCombo);
        configureAdaptiveCombo(jumpAuthTypeCombo);
        configureAdaptiveCombo(proxyTypeCombo);
        configureAdaptiveCombo(proxyPolicyCombo);
        configureAdaptiveCombo(defaultParamsDbmsCombo);
        configureAdaptiveCombo(providerModeCombo);

        configureAdaptiveCheckBox(useCustomUrlCheck);
        configureAdaptiveCheckBox(readOnlyCheck);
        configureAdaptiveCheckBox(sshEnabledCheck);
        configureAdaptiveCheckBox(sshUseProxyCheck);
        configureAdaptiveCheckBox(jumpEnabledCheck);
        configureAdaptiveCheckBox(proxyAuthCheck);
        configureAdaptiveCheckBox(applyDefaultUrlParamsCheck);
        configureAdaptiveCheckBox(showInUltimateCheck);
        configureAdaptiveCheckBox(validateTagSqlSyntaxCheck);

        envBannerArea.setFont(JBUI.Fonts.smallFont());
        envBannerArea.setForeground(UIUtil.getLabelForeground());

        urlSanitizeHintArea.setFont(JBUI.Fonts.smallFont());
        urlSanitizeHintArea.setForeground(WARN_FG);
        urlSanitizeHintArea.setVisible(false);

        dbPasswordStatusArea.setFont(JBUI.Fonts.smallFont());
        dbPasswordStatusArea.setForeground(UIUtil.getContextHelpForeground());
        dsUrlParamsHintArea.setFont(JBUI.Fonts.smallFont());
        dsUrlParamsHintArea.setForeground(UIUtil.getContextHelpForeground());

        driverStatusLabel.setFont(JBUI.Fonts.smallFont());
        driverStatusLabel.setMinimumSize(new Dimension(0, JBUI.scale(20)));
        testResultLabel.setFont(JBUI.Fonts.smallFont());
        testResultLabel.setMinimumSize(new Dimension(0, JBUI.scale(20)));
        emptySelectionLabel.setMinimumSize(new Dimension(0, JBUI.scale(20)));

        dbPasswordRevealToggle.setPreferredSize(JBUI.size(28, 26));
        dbPasswordRevealToggle.setFocusable(false);
    }

    private static void configureStretchInput(@NotNull JTextField field) {
        field.setColumns(14);
        Dimension pref = field.getPreferredSize();
        field.setMinimumSize(new Dimension(JBUI.scale(60), pref != null ? pref.height : JBUI.scale(26)));
    }

    private static void configureNumericInput(@NotNull JTextField field, int columns) {
        field.setColumns(columns);
        Dimension pref = field.getPreferredSize();
        field.setMinimumSize(new Dimension(JBUI.scale(48), pref != null ? pref.height : JBUI.scale(26)));
    }

    private static void configureAdaptiveCombo(@NotNull ComboBox<?> combo) {
        Dimension pref = combo.getPreferredSize();
        combo.setMinimumSize(new Dimension(JBUI.scale(90), pref != null ? pref.height : JBUI.scale(26)));
    }

    private static void configureAdaptiveCheckBox(@NotNull JBCheckBox checkBox) {
        Dimension pref = checkBox.getPreferredSize();
        checkBox.setMinimumSize(new Dimension(JBUI.scale(90), pref != null ? pref.height : JBUI.scale(22)));
    }

    private JPanel buildEnvironmentBanner() {
        JPanel banner = new JPanel(new BorderLayout(JBUI.scale(6), 0));
        banner.setBackground(INFO_BG);
        banner.setBorder(JBUI.Borders.compound(
            JBUI.Borders.customLine(JBColor.border()),
            JBUI.Borders.empty(6, 10)
        ));
        envBannerIconLabel.setVerticalAlignment(SwingConstants.TOP);
        banner.add(envBannerIconLabel, BorderLayout.WEST);
        banner.add(envBannerArea, BorderLayout.CENTER);

        JPanel bannerActions = new JPanel(new FlowLayout(FlowLayout.RIGHT, JBUI.scale(4), 0));
        bannerActions.setOpaque(false);
        bannerActions.add(overviewHelpButton);
        banner.add(bannerActions, BorderLayout.EAST);
        return banner;
    }

    private JPanel buildProviderModeBar() {
        JPanel row = new JPanel(new BorderLayout(JBUI.scale(8), 0));
        row.setBorder(JBUI.Borders.compound(
            JBUI.Borders.customLine(JBColor.border()),
            JBUI.Borders.empty(4, 10)
        ));

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0));
        left.setOpaque(false);
        providerModeLabel.setLabelFor(providerModeCombo);
        left.add(providerModeLabel);
        left.add(providerModeCombo);
        row.add(left, BorderLayout.WEST);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, JBUI.scale(4), 0));
        right.setOpaque(false);
        right.add(validateTagSqlSyntaxCheck);
        row.add(right, BorderLayout.EAST);
        return row;
    }

    private @NotNull DataSourceProviderMode getSelectedProviderMode() {
        Object sel = providerModeCombo.getSelectedItem();
        if (sel instanceof DataSourceProviderMode mode) {
            return mode;
        }
        return DataSourceProviderMode.resolveEffective(null, databasePluginAvailable);
    }

    private JComponent buildDataSourcesTab() {
        dsList.setVisibleRowCount(8);
        JPanel leftPanel = ToolbarDecorator.createDecorator(dsList)
            .setAddAction(btn -> addNewDataSource())
            .setAddActionUpdater(e -> cascadeEnabled)
            .setRemoveAction(btn -> removeSelectedDataSource())
            .setRemoveActionUpdater(e -> cascadeEnabled && dsList.getSelectedValue() != null)
            .addExtraAction(new DumbAwareAction(
                () -> MybatisXBundle.message("dataSource.action.duplicate"),
                PlatformIcons.COPY_ICON
            ) {
                @Override
                public void actionPerformed(@NotNull AnActionEvent e) {
                    duplicateSelectedDataSource();
                }

                @Override
                public void update(@NotNull AnActionEvent e) {
                    e.getPresentation().setEnabled(cascadeEnabled && dsList.getSelectedValue() != null);
                }

                @Override
                public @NotNull ActionUpdateThread getActionUpdateThread() {
                    return ActionUpdateThread.EDT;
                }
            })
            .addExtraAction(new DumbAwareAction(
                () -> MybatisXBundle.message("dataSource.action.importSpring"),
                AllIcons.Actions.Download
            ) {
                @Override
                public void actionPerformed(@NotNull AnActionEvent e) {
                    importFromSpringConfig();
                }

                @Override
                public void update(@NotNull AnActionEvent e) {
                    e.getPresentation().setEnabled(cascadeEnabled && resolveActiveProject() != null);
                }

                @Override
                public @NotNull ActionUpdateThread getActionUpdateThread() {
                    return ActionUpdateThread.EDT;
                }
            })
            .addExtraAction(new DumbAwareAction(
                () -> MybatisXBundle.message("dataSource.action.importNavicat"),
                AllIcons.ToolbarDecorator.Import
            ) {
                @Override
                public void actionPerformed(@NotNull AnActionEvent e) {
                    importFromNavicat();
                }

                @Override
                public void update(@NotNull AnActionEvent e) {
                    e.getPresentation().setEnabled(cascadeEnabled);
                }

                @Override
                public @NotNull ActionUpdateThread getActionUpdateThread() {
                    return ActionUpdateThread.EDT;
                }
            })
            .addExtraAction(new DumbAwareAction(
                () -> MybatisXBundle.message("dataSource.action.importDBeaver"),
                AllIcons.Nodes.DataTables
            ) {
                @Override
                public void actionPerformed(@NotNull AnActionEvent e) {
                    importFromDBeaver();
                }

                @Override
                public void update(@NotNull AnActionEvent e) {
                    e.getPresentation().setEnabled(cascadeEnabled);
                }

                @Override
                public @NotNull ActionUpdateThread getActionUpdateThread() {
                    return ActionUpdateThread.EDT;
                }
            })
            .addExtraAction(new DumbAwareAction(
                () -> MybatisXBundle.message("dataSource.action.export"),
                AllIcons.ToolbarDecorator.Export
            ) {
                @Override
                public void actionPerformed(@NotNull AnActionEvent e) {
                    exportDataSources();
                }

                @Override
                public void update(@NotNull AnActionEvent e) {
                    e.getPresentation().setEnabled(cascadeEnabled && !workingDataSources.isEmpty());
                }

                @Override
                public @NotNull ActionUpdateThread getActionUpdateThread() {
                    return ActionUpdateThread.EDT;
                }
            })
            .disableUpDownActions()
            .createPanel();
        leftPanel.setMinimumSize(JBUI.size(165, 200));
        leftPanel.setPreferredSize(JBUI.size(210, 320));

        // Empty card
        JPanel emptyCard = new JPanel(new BorderLayout());
        emptySelectionLabel.setForeground(UIUtil.getContextHelpForeground());
        emptyCard.add(emptySelectionLabel, BorderLayout.CENTER);
        rightCardPanel.add(emptyCard, CARD_EMPTY);

        // Editor card
        detailTabs.addTab("", buildGeneralSubTab());
        detailTabs.addTab("", buildSshProxySubTab());
        detailTabs.addTab("", buildDsUrlParamsSubTab());
        detailTabs.addTab("", buildDriverSubTab());
        detailTabs.setMinimumSize(JBUI.size(240, 170));

        JPanel testBar = new JPanel(new BorderLayout(JBUI.scale(8), 0));
        testBar.setBorder(JBUI.Borders.compound(
            JBUI.Borders.customLineTop(JBColor.border()),
            JBUI.Borders.empty(6, 4, 2, 4)
        ));
        JPanel testLeft = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0));
        testLeft.setOpaque(false);
        testLeft.add(testConnectionButton);
        testBar.add(testLeft, BorderLayout.WEST);
        testBar.add(testResultLabel, BorderLayout.CENTER);

        JPanel editorCard = new JPanel(new BorderLayout(0, JBUI.scale(6)));
        editorCard.add(detailTabs, BorderLayout.CENTER);
        editorCard.add(testBar, BorderLayout.SOUTH);
        rightCardPanel.add(editorCard, CARD_EDITOR);
        rightCardPanel.setMinimumSize(JBUI.size(260, 200));
        rightCardPanel.setPreferredSize(JBUI.size(390, 360));

        OnePixelSplitter splitter = new OnePixelSplitter(false, 0.30f);
        splitter.setFirstComponent(leftPanel);
        splitter.setSecondComponent(rightCardPanel);
        splitter.setHonorComponentsMinimumSize(true);
        return splitter;
    }

    private JComponent buildGeneralSubTab() {
        JPanel hostPortRow = new JPanel(new BorderLayout(JBUI.scale(8), 0));
        hostPortRow.add(hostField, BorderLayout.CENTER);
        JPanel portPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, JBUI.scale(4), 0));
        portPanel.add(portLabel);
        portPanel.add(portField);
        hostPortRow.add(portPanel, BorderLayout.EAST);

        JPanel dbRow = new JPanel(new BorderLayout(JBUI.scale(6), 0));
        dbRow.add(databaseField, BorderLayout.CENTER);
        dbRow.add(browseDbFileButton, BorderLayout.EAST);

        JPanel pwdRow = new JPanel(new BorderLayout(JBUI.scale(4), 0));
        pwdRow.add(dbPasswordField, BorderLayout.CENTER);
        JPanel pwdBtns = new JPanel(new FlowLayout(FlowLayout.RIGHT, JBUI.scale(4), 0));
        pwdBtns.add(dbPasswordRevealToggle);
        pwdBtns.add(dbPasswordClearButton);
        pwdRow.add(pwdBtns, BorderLayout.EAST);

        JPanel form = FormBuilder.createFormBuilder()
            .addLabeledComponent(nameLabel, nameField)
            .addLabeledComponent(groupLabel, groupField)
            .addLabeledComponent(dbmsLabel, dbmsCombo)
            .addComponent(useCustomUrlCheck)
            .addLabeledComponent(hostLabel, hostPortRow)
            .addLabeledComponent(databaseLabel, dbRow)
            .addLabeledComponent(oracleModeLabel, oracleModeCombo)
            .addLabeledComponent(customUrlLabel, customUrlField)
            .addComponent(urlSanitizeHintArea)
            .addSeparator(8)
            .addLabeledComponent(authTypeLabel, authTypeCombo)
            .addLabeledComponent(usernameLabel, usernameField)
            .addLabeledComponent(passwordLabel, pwdRow)
            .addComponent(dbPasswordStatusArea)
            .addLabeledComponent(passwordPolicyLabel, dbPasswordPolicyCombo)
            .addComponent(readOnlyCheck)
            .addLabeledComponent(commentLabel, commentField)
            .addSeparator(8)
            .addLabeledComponent(effectiveUrlPreviewLabel, effectiveUrlPreviewField)
            .addComponentFillVertically(new JPanel(), 0)
            .getPanel();
        form.setBorder(JBUI.Borders.empty(8, 10));
        return wrapFormScrollPane(form, 360, 320, 220, 160);
    }

    private JComponent buildSshProxySubTab() {
        JPanel sshHostPortRow = new JPanel(new BorderLayout(JBUI.scale(8), 0));
        sshHostPortRow.add(sshHostField, BorderLayout.CENTER);
        JPanel sp = new JPanel(new FlowLayout(FlowLayout.RIGHT, JBUI.scale(4), 0));
        sp.add(sshPortLabel);
        sp.add(sshPortField);
        sshHostPortRow.add(sp, BorderLayout.EAST);

        JPanel sshPwdRow = new JPanel(new BorderLayout(JBUI.scale(4), 0));
        sshPwdRow.add(sshPasswordField, BorderLayout.CENTER);
        sshPwdRow.add(sshPasswordClearButton, BorderLayout.EAST);

        JPanel sshKeyRow = new JPanel(new BorderLayout(JBUI.scale(4), 0));
        sshKeyRow.add(sshKeyPathField, BorderLayout.CENTER);
        sshKeyRow.add(browseSshKeyButton, BorderLayout.EAST);

        JPanel sshPassphraseRow = new JPanel(new BorderLayout(JBUI.scale(4), 0));
        sshPassphraseRow.add(sshPassphraseField, BorderLayout.CENTER);
        sshPassphraseRow.add(sshPassphraseClearButton, BorderLayout.EAST);

        JPanel openSshRow = new JPanel(new BorderLayout(JBUI.scale(4), 0));
        openSshRow.add(sshOpenSshConfigField, BorderLayout.CENTER);
        openSshRow.add(browseOpenSshConfigButton, BorderLayout.EAST);

        JPanel jumpHostPortRow = new JPanel(new BorderLayout(JBUI.scale(8), 0));
        jumpHostPortRow.add(jumpHostField, BorderLayout.CENTER);
        JPanel jp = new JPanel(new FlowLayout(FlowLayout.RIGHT, JBUI.scale(4), 0));
        jp.add(jumpPortLabel);
        jp.add(jumpPortField);
        jumpHostPortRow.add(jp, BorderLayout.EAST);

        JPanel jumpPwdRow = new JPanel(new BorderLayout(JBUI.scale(4), 0));
        jumpPwdRow.add(jumpPasswordField, BorderLayout.CENTER);
        jumpPwdRow.add(jumpPasswordClearButton, BorderLayout.EAST);

        JPanel jumpKeyRow = new JPanel(new BorderLayout(JBUI.scale(4), 0));
        jumpKeyRow.add(jumpKeyPathField, BorderLayout.CENTER);
        jumpKeyRow.add(browseJumpKeyButton, BorderLayout.EAST);

        JPanel jumpPhraseRow = new JPanel(new BorderLayout(JBUI.scale(4), 0));
        jumpPhraseRow.add(jumpPassphraseField, BorderLayout.CENTER);
        jumpPhraseRow.add(jumpPassphraseClearButton, BorderLayout.EAST);

        JPanel proxyHostPortRow = new JPanel(new BorderLayout(JBUI.scale(8), 0));
        proxyHostPortRow.add(proxyHostField, BorderLayout.CENTER);
        JPanel pp = new JPanel(new FlowLayout(FlowLayout.RIGHT, JBUI.scale(4), 0));
        pp.add(proxyPortLabel);
        pp.add(proxyPortField);
        proxyHostPortRow.add(pp, BorderLayout.EAST);

        JPanel proxyPwdRow = new JPanel(new BorderLayout(JBUI.scale(4), 0));
        proxyPwdRow.add(proxyPasswordField, BorderLayout.CENTER);
        proxyPwdRow.add(proxyPasswordClearButton, BorderLayout.EAST);

        JPanel form = FormBuilder.createFormBuilder()
            .addComponent(sshSectionSeparator)
            .addComponent(sshEnabledCheck)
            .addLabeledComponent(sshHostLabel, sshHostPortRow)
            .addLabeledComponent(sshUserLabel, sshUserField)
            .addLabeledComponent(sshAuthTypeLabel, sshAuthTypeCombo)
            .addLabeledComponent(sshPasswordLabel, sshPwdRow)
            .addLabeledComponent(sshKeyPathLabel, sshKeyRow)
            .addLabeledComponent(sshPassphraseLabel, sshPassphraseRow)
            .addLabeledComponent(sshOpenSshConfigLabel, openSshRow)
            .addLabeledComponent(sshHostKeyModeLabel, sshHostKeyModeCombo)
            .addLabeledComponent(sshKnownHostsLabel, sshKnownHostsField)
            .addLabeledComponent(sshKeepAliveLabel, sshKeepAliveField)
            .addLabeledComponent(sshPolicyLabel, sshPolicyCombo)
            .addComponent(sshUseProxyCheck)
            .addVerticalGap(8)
            .addComponent(jumpSectionSeparator)
            .addComponent(jumpEnabledCheck)
            .addLabeledComponent(jumpHostLabel, jumpHostPortRow)
            .addLabeledComponent(jumpUserLabel, jumpUserField)
            .addLabeledComponent(jumpAuthTypeLabel, jumpAuthTypeCombo)
            .addLabeledComponent(jumpPasswordLabel, jumpPwdRow)
            .addLabeledComponent(jumpKeyPathLabel, jumpKeyRow)
            .addLabeledComponent(jumpPassphraseLabel, jumpPhraseRow)
            .addVerticalGap(8)
            .addComponent(proxySectionSeparator)
            .addLabeledComponent(proxyTypeLabel, proxyTypeCombo)
            .addLabeledComponent(proxyHostLabel, proxyHostPortRow)
            .addComponent(proxyAuthCheck)
            .addLabeledComponent(proxyUserLabel, proxyUserField)
            .addLabeledComponent(proxyPasswordLabel, proxyPwdRow)
            .addLabeledComponent(proxyPolicyLabel, proxyPolicyCombo)
            .addComponentFillVertically(new JPanel(), 0)
            .getPanel();
        form.setBorder(JBUI.Borders.empty(8, 10));
        return wrapFormScrollPane(form, 360, 320, 220, 160);
    }

    private JComponent buildDsUrlParamsSubTab() {
        JPanel top = new JPanel(new BorderLayout(0, JBUI.scale(4)));
        top.add(applyDefaultUrlParamsCheck, BorderLayout.NORTH);
        top.add(dsUrlParamsHintArea, BorderLayout.SOUTH);

        JPanel previewPanel = new JPanel(new BorderLayout(JBUI.scale(6), 0));
        previewPanel.add(dsUrlParamsPreviewLabel, BorderLayout.WEST);
        previewPanel.add(dsUrlParamsPreviewField, BorderLayout.CENTER);

        dsUrlParamsTable.setPreferredSize(JBUI.size(320, 180));
        dsUrlParamsTable.setMinimumSize(JBUI.size(180, 110));

        JPanel panel = new JPanel(new BorderLayout(0, JBUI.scale(8)));
        panel.setBorder(JBUI.Borders.empty(8, 10));
        panel.add(top, BorderLayout.NORTH);
        panel.add(dsUrlParamsTable, BorderLayout.CENTER);
        panel.add(previewPanel, BorderLayout.SOUTH);
        panel.setPreferredSize(JBUI.size(360, 320));
        panel.setMinimumSize(JBUI.size(220, 160));
        return panel;
    }

    private JComponent buildDriverSubTab() {
        JPanel driverStatusRow = new JPanel(new BorderLayout(JBUI.scale(6), 0));
        driverStatusRow.add(driverStatusLabel, BorderLayout.CENTER);
        JPanel driverBtns = new JPanel(new FlowLayout(FlowLayout.RIGHT, JBUI.scale(4), 0));
        driverBtns.add(detectDriverButton);
        driverBtns.add(downloadDriverButton);
        driverStatusRow.add(driverBtns, BorderLayout.EAST);

        driverJarsList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        JPanel jarsPanel = ToolbarDecorator.createDecorator(driverJarsList)
            .setAddAction(btn -> addDriverJarPath())
            .setAddActionUpdater(e -> cascadeEnabled)
            .setRemoveAction(btn -> removeSelectedDriverJarPath())
            .setRemoveActionUpdater(e -> cascadeEnabled && driverJarsList.getSelectedIndex() >= 0)
            .disableUpDownActions()
            .createPanel();
        jarsPanel.setPreferredSize(JBUI.size(260, 105));
        jarsPanel.setMinimumSize(JBUI.size(160, 80));

        JPanel form = FormBuilder.createFormBuilder()
            .addLabeledComponent(driverStatusTitleLabel, driverStatusRow)
            .addLabeledComponent(driverClassLabel, driverClassField)
            .addLabeledComponent(driverJarsLabel, jarsPanel, 1, true)
            .addLabeledComponent(connectTimeoutLabel, connectTimeoutField)
            .addLabeledComponent(queryTimeoutLabel, queryTimeoutField)
            .addComponentFillVertically(new JPanel(), 0)
            .getPanel();
        form.setBorder(JBUI.Borders.empty(8, 10));
        return wrapFormScrollPane(form, 360, 300, 220, 150);
    }

    private JComponent buildGlobalDefaultsTab() {
        JPanel dbmsRow = new JPanel(new BorderLayout(JBUI.scale(8), 0));
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0));
        left.add(defaultParamsDbmsLabel);
        left.add(defaultParamsDbmsCombo);
        dbmsRow.add(left, BorderLayout.WEST);
        dbmsRow.add(resetDefaultParamsButton, BorderLayout.EAST);

        JPanel previewRow = new JPanel(new BorderLayout(JBUI.scale(6), 0));
        previewRow.add(defaultParamsPreviewLabel, BorderLayout.WEST);
        previewRow.add(defaultParamsPreviewField, BorderLayout.CENTER);

        JPanel tableContainer = new JPanel(new BorderLayout(0, JBUI.scale(6)));
        tableContainer.add(dbmsRow, BorderLayout.NORTH);
        defaultUrlParamsTable.setPreferredSize(JBUI.size(320, 180));
        defaultUrlParamsTable.setMinimumSize(JBUI.size(200, 120));
        tableContainer.add(defaultUrlParamsTable, BorderLayout.CENTER);
        tableContainer.add(previewRow, BorderLayout.SOUTH);

        JPanel driversDirRow = new JPanel(new BorderLayout(JBUI.scale(6), 0));
        driversDirRow.add(driversDirField, BorderLayout.CENTER);
        driversDirRow.add(browseDriversDirButton, BorderLayout.EAST);

        FormBuilder fb = FormBuilder.createFormBuilder()
            .addComponent(defaultParamsSeparator)
            .addComponentFillVertically(tableContainer, 4)
            .addVerticalGap(8)
            .addComponent(globalOptionsSeparator)
            .addLabeledComponent(mavenRepoLabel, mavenRepoField)
            .addLabeledComponent(driversDirLabel, driversDirRow);

        JPanel panel = fb.getPanel();
        panel.setBorder(JBUI.Borders.empty(8, 10));
        return wrapFormScrollPane(panel, 460, 340, 240, 180);
    }

    private static @NotNull JBScrollPane wrapFormScrollPane(@NotNull JPanel content,
                                                           int prefWidth,
                                                           int prefHeight,
                                                           int minWidth,
                                                           int minHeight) {
        ViewportTrackPanel track = new ViewportTrackPanel(content);
        JBScrollPane scroll = new JBScrollPane(
            track,
            ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,
            ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER
        );
        scroll.setBorder(JBUI.Borders.empty());
        scroll.setPreferredSize(JBUI.size(prefWidth, prefHeight));
        scroll.setMinimumSize(JBUI.size(minWidth, minHeight));
        return scroll;
    }

    private static final class AdaptiveRootPanel extends JPanel implements Scrollable {
        private AdaptiveRootPanel() {
            super(new BorderLayout(0, JBUI.scale(8)));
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
            Container parent = getParent();
            return parent == null || parent.getWidth() >= JBUI.scale(MIN_PANEL_WIDTH);
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            Container parent = getParent();
            return parent == null || parent.getHeight() >= JBUI.scale(MIN_PANEL_HEIGHT);
        }
    }

    private static final class ViewportTrackPanel extends JPanel implements Scrollable {
        private ViewportTrackPanel(@NotNull JPanel content) {
            super(new BorderLayout());
            add(content, BorderLayout.CENTER);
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
            Container parent = getParent();
            return parent != null && getPreferredSize().height <= parent.getHeight();
        }
    }

    private static final class WrappingHintArea extends JTextArea {
        private int lastLaidOutWidth = -1;

        private WrappingHintArea() {
            setLineWrap(true);
            setWrapStyleWord(true);
            setEditable(false);
            setFocusable(false);
            setOpaque(false);
            setBorder(JBUI.Borders.empty());
            setColumns(16);
            setMinimumSize(new Dimension(0, 0));
            addComponentListener(new ComponentAdapter() {
                @Override
                public void componentResized(ComponentEvent e) {
                    int w = getWidth();
                    if (w > 0 && w != lastLaidOutWidth) {
                        lastLaidOutWidth = w;
                        SwingUtilities.invokeLater(() -> {
                            revalidate();
                            Container parent = getParent();
                            if (parent != null) {
                                parent.revalidate();
                            }
                        });
                    }
                }
            });
        }

        @Override
        public Dimension getPreferredSize() {
            Container parent = getParent();
            if (getWidth() <= 0 && (parent == null || parent.getWidth() <= 0)) {
                int lineH = Math.max(JBUI.scale(14), getRowHeight());
                int rows = getText().isEmpty() ? 1 : 2;
                return new Dimension(JBUI.scale(180), lineH * rows + JBUI.scale(4));
            }
            Dimension pref = super.getPreferredSize();
            return new Dimension(Math.min(pref.width, JBUI.scale(180)), pref.height);
        }
    }

    private void wireListeners() {
        dsList.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && !loadingUi) {
                commitCurrentDsEditorToModel();
                loadSelectedDsIntoEditor();
            }
        });

        DocumentAdapter liveSyncAdapter = new DocumentAdapter() {
            @Override
            protected void textChanged(@NotNull DocumentEvent e) {
                if (!loadingUi) {
                    commitCurrentDsEditorToModel();
                    updateLiveUrlPreviews();
                    dsList.repaint();
                }
            }
        };

        nameField.getDocument().addDocumentListener(liveSyncAdapter);
        groupField.getDocument().addDocumentListener(liveSyncAdapter);
        hostField.getDocument().addDocumentListener(liveSyncAdapter);
        portField.getDocument().addDocumentListener(liveSyncAdapter);
        databaseField.getDocument().addDocumentListener(liveSyncAdapter);
        customUrlField.getDocument().addDocumentListener(liveSyncAdapter);
        usernameField.getDocument().addDocumentListener(liveSyncAdapter);
        commentField.getDocument().addDocumentListener(liveSyncAdapter);
        driverClassField.getDocument().addDocumentListener(liveSyncAdapter);
        connectTimeoutField.getDocument().addDocumentListener(liveSyncAdapter);
        queryTimeoutField.getDocument().addDocumentListener(liveSyncAdapter);

        sshHostField.getDocument().addDocumentListener(liveSyncAdapter);
        sshPortField.getDocument().addDocumentListener(liveSyncAdapter);
        sshUserField.getDocument().addDocumentListener(liveSyncAdapter);
        sshKeyPathField.getDocument().addDocumentListener(liveSyncAdapter);
        sshOpenSshConfigField.getDocument().addDocumentListener(liveSyncAdapter);
        sshKnownHostsField.getDocument().addDocumentListener(liveSyncAdapter);
        sshKeepAliveField.getDocument().addDocumentListener(liveSyncAdapter);
        jumpHostField.getDocument().addDocumentListener(liveSyncAdapter);
        jumpPortField.getDocument().addDocumentListener(liveSyncAdapter);
        jumpUserField.getDocument().addDocumentListener(liveSyncAdapter);
        jumpKeyPathField.getDocument().addDocumentListener(liveSyncAdapter);
        proxyHostField.getDocument().addDocumentListener(liveSyncAdapter);
        proxyPortField.getDocument().addDocumentListener(liveSyncAdapter);
        proxyUserField.getDocument().addDocumentListener(liveSyncAdapter);

        wirePasswordField(dbPasswordField, SecretKind.DB_PASSWORD);
        wirePasswordField(sshPasswordField, SecretKind.SSH_PASSWORD);
        wirePasswordField(sshPassphraseField, SecretKind.SSH_PASSPHRASE);
        wirePasswordField(jumpPasswordField, SecretKind.SSH_JUMP_PASSWORD);
        wirePasswordField(jumpPassphraseField, SecretKind.SSH_JUMP_PASSPHRASE);
        wirePasswordField(proxyPasswordField, SecretKind.PROXY_PASSWORD);

        dbPasswordRevealToggle.addActionListener(e -> {
            // Only reveals characters typed in the current editing session (never loads stored secrets into plaintext)
            dbPasswordField.setEchoChar(dbPasswordRevealToggle.isSelected() ? (char) 0 : defaultPasswordEchoChar);
        });

        dbPasswordClearButton.addActionListener(e -> markSecretCleared(SecretKind.DB_PASSWORD, dbPasswordField));
        sshPasswordClearButton.addActionListener(e -> markSecretCleared(SecretKind.SSH_PASSWORD, sshPasswordField));
        sshPassphraseClearButton.addActionListener(e -> markSecretCleared(SecretKind.SSH_PASSPHRASE, sshPassphraseField));
        jumpPasswordClearButton.addActionListener(e -> markSecretCleared(SecretKind.SSH_JUMP_PASSWORD, jumpPasswordField));
        jumpPassphraseClearButton.addActionListener(e -> markSecretCleared(SecretKind.SSH_JUMP_PASSPHRASE, jumpPassphraseField));
        proxyPasswordClearButton.addActionListener(e -> markSecretCleared(SecretKind.PROXY_PASSWORD, proxyPasswordField));

        dbmsCombo.addActionListener(e -> {
            if (!loadingUi && currentEditingDs != null) {
                DbmsType chosen = (DbmsType) dbmsCombo.getSelectedItem();
                if (chosen != null) {
                    if (chosen == DbmsType.CUSTOM) {
                        useCustomUrlCheck.setSelected(true);
                    } else if (chosen.getDefaultPort() > 0) {
                        portField.setText(String.valueOf(chosen.getDefaultPort()));
                    }
                    commitCurrentDsEditorToModel();
                    updateEditorFieldStates();
                    updateLiveUrlPreviews();
                    refreshDriverStatusAsync();
                    dsList.repaint();
                }
            }
        });

        useCustomUrlCheck.addActionListener(e -> {
            if (!loadingUi) {
                if (useCustomUrlCheck.isSelected() && customUrlField.getText().isBlank() && currentEditingDs != null) {
                    String built = JdbcUrlComposer.buildBaseUrl(
                        currentEditingDs.getDbmsTypeOption(),
                        hostField.getText(),
                        parseIntOrDefault(portField.getText(), currentEditingDs.getDbmsTypeOption().getDefaultPort()),
                        databaseField.getText(),
                        (String) oracleModeCombo.getSelectedItem()
                    );
                    customUrlField.setText(built);
                }
                commitCurrentDsEditorToModel();
                updateEditorFieldStates();
                updateLiveUrlPreviews();
            }
        });

        oracleModeCombo.addActionListener(e -> onSimpleControlChanged());
        authTypeCombo.addActionListener(e -> onSimpleControlChanged());
        dbPasswordPolicyCombo.addActionListener(e -> onSimpleControlChanged());
        readOnlyCheck.addActionListener(e -> onSimpleControlChanged());
        applyDefaultUrlParamsCheck.addActionListener(e -> onSimpleControlChanged());

        sshEnabledCheck.addActionListener(e -> onSimpleControlChanged());
        sshAuthTypeCombo.addActionListener(e -> onSimpleControlChanged());
        sshHostKeyModeCombo.addActionListener(e -> onSimpleControlChanged());
        sshPolicyCombo.addActionListener(e -> onSimpleControlChanged());
        sshUseProxyCheck.addActionListener(e -> onSimpleControlChanged());
        jumpEnabledCheck.addActionListener(e -> onSimpleControlChanged());
        jumpAuthTypeCombo.addActionListener(e -> onSimpleControlChanged());

        proxyTypeCombo.addActionListener(e -> {
            if (!loadingUi) {
                ProxyType pt = (ProxyType) proxyTypeCombo.getSelectedItem();
                if (pt == ProxyType.HTTP && ("1080".equals(proxyPortField.getText().trim()) || proxyPortField.getText().isBlank())) {
                    proxyPortField.setText("8080");
                } else if (pt == ProxyType.SOCKS5 && ("8080".equals(proxyPortField.getText().trim()) || proxyPortField.getText().isBlank())) {
                    proxyPortField.setText("1080");
                }
                onSimpleControlChanged();
            }
        });
        proxyAuthCheck.addActionListener(e -> onSimpleControlChanged());
        proxyPolicyCombo.addActionListener(e -> onSimpleControlChanged());

        dsUrlParamsTable.setOnChanged(() -> {
            if (!loadingUi) {
                commitCurrentDsEditorToModel();
                updateLiveUrlPreviews();
            }
        });

        browseDbFileButton.addActionListener(e -> chooseFileInto(databaseField, true, false, "dataSource.choose.dbFile"));
        browseSshKeyButton.addActionListener(e -> chooseFileInto(sshKeyPathField, true, false, "dataSource.choose.sshKey"));
        browseOpenSshConfigButton.addActionListener(e -> chooseFileInto(sshOpenSshConfigField, true, false, "dataSource.choose.openSshConfig"));
        browseJumpKeyButton.addActionListener(e -> chooseFileInto(jumpKeyPathField, true, false, "dataSource.choose.sshKey"));
        browseDriversDirButton.addActionListener(e -> chooseFileInto(driversDirField, false, true, "dataSource.choose.driversDir"));

        detectDriverButton.addActionListener(e -> refreshDriverStatusAsync());
        downloadDriverButton.addActionListener(e -> downloadDriverAsync());
        testConnectionButton.addActionListener(e -> runTestConnectionAsync());

        // Global Default URL Params tab listeners
        defaultParamsDbmsCombo.addActionListener(e -> {
            if (!loadingUi) {
                saveCurrentDefaultParamsTableToMap();
                DbmsType next = (DbmsType) defaultParamsDbmsCombo.getSelectedItem();
                if (next != null) {
                    currentDefaultParamsDbms = next;
                    loadDefaultParamsTableFor(next);
                }
            }
        });
        defaultUrlParamsTable.setOnChanged(() -> {
            if (!loadingUi) {
                saveCurrentDefaultParamsTableToMap();
                updateDefaultParamsPreview();
                updateLiveUrlPreviews();
            }
        });
        resetDefaultParamsButton.addActionListener(e -> {
            List<UrlParamEntry> builtIn = currentDefaultParamsDbms.buildBuiltInDefaultUrlParams();
            workingDefaultsByDbms.put(currentDefaultParamsDbms, copyParams(builtIn));
            loadDefaultParamsTableFor(currentDefaultParamsDbms);
            updateLiveUrlPreviews();
        });
    }

    private void onSimpleControlChanged() {
        if (!loadingUi) {
            commitCurrentDsEditorToModel();
            updateEditorFieldStates();
            updateLiveUrlPreviews();
            dsList.repaint();
        }
    }

    private void wirePasswordField(@NotNull JBPasswordField field, @NotNull SecretKind kind) {
        field.getDocument().addDocumentListener(new DocumentAdapter() {
            @Override
            protected void textChanged(@NotNull DocumentEvent e) {
                if (loadingUi || currentEditingDs == null) {
                    return;
                }
                char[] chars = field.getPassword();
                TransientSecrets ts = pendingSecretsByDsId.computeIfAbsent(currentEditingDs.getId(), k -> new TransientSecrets());
                if (chars != null && chars.length > 0) {
                    try {
                        ts.put(kind, chars);
                    } finally {
                        java.util.Arrays.fill(chars, '\0');
                    }
                } else {
                    // Empty field while editing means "keep existing stored secret unless Clear was clicked"
                    if (!ts.isMarkedCleared(kind)) {
                        ts.put(kind, null);
                    }
                }
                updatePasswordPlaceholdersForCurrentDs();
            }
        });
    }

    private void markSecretCleared(@NotNull SecretKind kind, @NotNull JBPasswordField field) {
        if (currentEditingDs == null) {
            return;
        }
        loadingUi = true;
        try {
            field.setText("");
        } finally {
            loadingUi = false;
        }
        pendingSecretsByDsId.computeIfAbsent(currentEditingDs.getId(), k -> new TransientSecrets()).markCleared(kind);
        updatePasswordPlaceholdersForCurrentDs();
    }

    public void applyTexts() {
        envBannerArea.setText(MybatisXBundle.message(
            databasePluginAvailable ? "dataSource.env.ultimateMode" : "dataSource.env.communityMode"
        ));
        overviewHelpButton.applyTexts();

        providerModeLabel.setText(MybatisXBundle.message("dataSource.providerMode.label"));
        providerModeCombo.setToolTipText(MybatisXBundle.message("dataSource.providerMode.tooltip"));
        providerModeCombo.repaint();
        validateTagSqlSyntaxCheck.setText(MybatisXBundle.message("dataSource.validateTagSqlSyntax.label"));
        validateTagSqlSyntaxCheck.setToolTipText(MybatisXBundle.message("dataSource.validateTagSqlSyntax.tooltip"));

        mainTabs.setTitleAt(0, MybatisXBundle.message("dataSource.tab.dataSources"));
        mainTabs.setTitleAt(1, MybatisXBundle.message("dataSource.tab.defaultUrlParams"));

        dsList.getEmptyText().setText(MybatisXBundle.message("dataSource.list.empty"));
        emptySelectionLabel.setText(MybatisXBundle.message("dataSource.editor.emptyHint"));

        detailTabs.setTitleAt(0, MybatisXBundle.message("dataSource.subtab.general"));
        detailTabs.setTitleAt(1, MybatisXBundle.message("dataSource.subtab.sshProxy"));
        detailTabs.setTitleAt(2, MybatisXBundle.message("dataSource.subtab.urlParams"));
        detailTabs.setTitleAt(3, MybatisXBundle.message("dataSource.subtab.driver"));

        nameLabel.setText(MybatisXBundle.message("dataSource.field.name"));
        groupLabel.setText(MybatisXBundle.message("dataSource.field.group"));
        groupField.getEmptyText().setText(MybatisXBundle.message("dataSource.field.groupPlaceholder"));
        dbmsLabel.setText(MybatisXBundle.message("dataSource.field.dbms"));
        useCustomUrlCheck.setText(MybatisXBundle.message("dataSource.field.useCustomUrl"));
        useCustomUrlCheck.setToolTipText(useCustomUrlCheck.getText());
        hostLabel.setText(MybatisXBundle.message("dataSource.field.host"));
        portLabel.setText(MybatisXBundle.message("dataSource.field.port"));
        databaseLabel.setText(MybatisXBundle.message("dataSource.field.database"));
        browseDbFileButton.setText(MybatisXBundle.message("dataSource.button.browse"));
        oracleModeLabel.setText(MybatisXBundle.message("dataSource.field.oracleMode"));
        customUrlLabel.setText(MybatisXBundle.message("dataSource.field.customUrl"));
        authTypeLabel.setText(MybatisXBundle.message("dataSource.field.authType"));
        usernameLabel.setText(MybatisXBundle.message("dataSource.field.username"));
        passwordLabel.setText(MybatisXBundle.message("dataSource.field.password"));
        dbPasswordRevealToggle.setToolTipText(MybatisXBundle.message("dataSource.tooltip.revealTypedPassword"));
        dbPasswordClearButton.setText(MybatisXBundle.message("dataSource.button.clearSecret"));
        passwordPolicyLabel.setText(MybatisXBundle.message("dataSource.field.passwordPolicy"));
        readOnlyCheck.setText(MybatisXBundle.message("dataSource.field.readOnly"));
        readOnlyCheck.setToolTipText(readOnlyCheck.getText());
        commentLabel.setText(MybatisXBundle.message("dataSource.field.comment"));
        effectiveUrlPreviewLabel.setText(MybatisXBundle.message("dataSource.field.effectiveUrlPreview"));

        sshSectionSeparator.setText(MybatisXBundle.message("dataSource.section.ssh"));
        sshEnabledCheck.setText(MybatisXBundle.message("dataSource.ssh.enabled"));
        sshHostLabel.setText(MybatisXBundle.message("dataSource.ssh.host"));
        sshPortLabel.setText(MybatisXBundle.message("dataSource.field.port"));
        sshUserLabel.setText(MybatisXBundle.message("dataSource.ssh.username"));
        sshAuthTypeLabel.setText(MybatisXBundle.message("dataSource.ssh.authType"));
        sshPasswordLabel.setText(MybatisXBundle.message("dataSource.ssh.password"));
        sshPasswordClearButton.setText(MybatisXBundle.message("dataSource.button.clearSecret"));
        sshKeyPathLabel.setText(MybatisXBundle.message("dataSource.ssh.privateKey"));
        sshKeyPathField.getEmptyText().setText("~/.ssh/id_ed25519");
        browseSshKeyButton.setText(MybatisXBundle.message("dataSource.button.browse"));
        sshPassphraseLabel.setText(MybatisXBundle.message("dataSource.ssh.passphrase"));
        sshPassphraseClearButton.setText(MybatisXBundle.message("dataSource.button.clearSecret"));
        sshOpenSshConfigLabel.setText(MybatisXBundle.message("dataSource.ssh.openSshConfig"));
        sshOpenSshConfigField.getEmptyText().setText("~/.ssh/config");
        browseOpenSshConfigButton.setText(MybatisXBundle.message("dataSource.button.browse"));
        sshHostKeyModeLabel.setText(MybatisXBundle.message("dataSource.ssh.hostKeyMode"));
        sshKnownHostsLabel.setText(MybatisXBundle.message("dataSource.ssh.knownHosts"));
        sshKnownHostsField.getEmptyText().setText("~/.ssh/known_hosts");
        sshKeepAliveLabel.setText(MybatisXBundle.message("dataSource.ssh.keepAlive"));
        sshPolicyLabel.setText(MybatisXBundle.message("dataSource.field.passwordPolicy"));
        sshUseProxyCheck.setText(MybatisXBundle.message("dataSource.ssh.useProxy"));
        sshUseProxyCheck.setToolTipText(sshUseProxyCheck.getText());

        jumpSectionSeparator.setText(MybatisXBundle.message("dataSource.section.jumpHost"));
        jumpEnabledCheck.setText(MybatisXBundle.message("dataSource.jump.enabled"));
        jumpEnabledCheck.setToolTipText(jumpEnabledCheck.getText());
        jumpHostLabel.setText(MybatisXBundle.message("dataSource.jump.host"));
        jumpPortLabel.setText(MybatisXBundle.message("dataSource.field.port"));
        jumpUserLabel.setText(MybatisXBundle.message("dataSource.jump.username"));
        jumpAuthTypeLabel.setText(MybatisXBundle.message("dataSource.ssh.authType"));
        jumpPasswordLabel.setText(MybatisXBundle.message("dataSource.ssh.password"));
        jumpPasswordClearButton.setText(MybatisXBundle.message("dataSource.button.clearSecret"));
        jumpKeyPathLabel.setText(MybatisXBundle.message("dataSource.ssh.privateKey"));
        browseJumpKeyButton.setText(MybatisXBundle.message("dataSource.button.browse"));
        jumpPassphraseLabel.setText(MybatisXBundle.message("dataSource.ssh.passphrase"));
        jumpPassphraseClearButton.setText(MybatisXBundle.message("dataSource.button.clearSecret"));

        proxySectionSeparator.setText(MybatisXBundle.message("dataSource.section.proxy"));
        proxyTypeLabel.setText(MybatisXBundle.message("dataSource.proxy.type"));
        proxyHostLabel.setText(MybatisXBundle.message("dataSource.proxy.host"));
        proxyPortLabel.setText(MybatisXBundle.message("dataSource.field.port"));
        proxyAuthCheck.setText(MybatisXBundle.message("dataSource.proxy.authEnabled"));
        proxyUserLabel.setText(MybatisXBundle.message("dataSource.field.username"));
        proxyPasswordLabel.setText(MybatisXBundle.message("dataSource.field.password"));
        proxyPasswordClearButton.setText(MybatisXBundle.message("dataSource.button.clearSecret"));
        proxyPolicyLabel.setText(MybatisXBundle.message("dataSource.field.passwordPolicy"));

        applyDefaultUrlParamsCheck.setText(MybatisXBundle.message("dataSource.urlParams.applyDefaults"));
        applyDefaultUrlParamsCheck.setToolTipText(applyDefaultUrlParamsCheck.getText());
        dsUrlParamsHintArea.setText(MybatisXBundle.message("dataSource.urlParams.overrideHint"));
        dsUrlParamsPreviewLabel.setText(MybatisXBundle.message("dataSource.field.effectiveUrlPreview"));
        dsUrlParamsTable.applyTexts();

        driverStatusTitleLabel.setText(MybatisXBundle.message("dataSource.driver.statusLabel"));
        detectDriverButton.setText(MybatisXBundle.message("dataSource.driver.detect"));
        downloadDriverButton.setText(MybatisXBundle.message("dataSource.driver.download"));
        driverClassLabel.setText(MybatisXBundle.message("dataSource.driver.className"));
        driverJarsLabel.setText(MybatisXBundle.message("dataSource.driver.customJars"));
        driverJarsList.getEmptyText().setText(MybatisXBundle.message("dataSource.driver.customJarsEmpty"));
        connectTimeoutLabel.setText(MybatisXBundle.message("dataSource.advanced.connectTimeout"));
        queryTimeoutLabel.setText(MybatisXBundle.message("dataSource.advanced.queryTimeout"));

        testConnectionButton.setText(MybatisXBundle.message("dataSource.button.testConnection"));

        defaultParamsSeparator.setText(MybatisXBundle.message("dataSource.defaults.section.urlParams"));
        defaultParamsDbmsLabel.setText(MybatisXBundle.message("dataSource.field.dbms"));
        resetDefaultParamsButton.setText(MybatisXBundle.message("dataSource.defaults.button.reset"));
        defaultUrlParamsTable.applyTexts();
        defaultParamsPreviewLabel.setText(MybatisXBundle.message("dataSource.defaults.previewLabel"));
        globalOptionsSeparator.setText(MybatisXBundle.message("dataSource.defaults.section.globalOptions"));
        mavenRepoLabel.setText(MybatisXBundle.message("dataSource.defaults.mavenRepo"));
        mavenRepoField.getEmptyText().setText("https://maven.aliyun.com/repository/public");
        driversDirLabel.setText(MybatisXBundle.message("dataSource.defaults.driversDir"));
        driversDirField.getEmptyText().setText(JdbcDriverManager.getDriversRootDir().toString());
        browseDriversDirButton.setText(MybatisXBundle.message("dataSource.button.browse"));
        showInUltimateCheck.setText(MybatisXBundle.message("dataSource.defaults.showInUltimate"));
        showInUltimateCheck.setToolTipText(showInUltimateCheck.getText());

        updateCascadeState();
        updatePasswordPlaceholdersForCurrentDs();
    }

    public void applyProviderMode(@NotNull DataSourceProviderMode mode) {
        this.activeProviderMode = mode;
        this.cascadeEnabled = mode == DataSourceProviderMode.MYBATISX;
        updateCascadeState();
    }

    public boolean isCascadeEnabled() {
        return cascadeEnabled;
    }

    private void updateCascadeState() {
        boolean disabled = !cascadeEnabled;
        if (envBannerPanel != null) {
            envBannerPanel.setVisible(cascadeEnabled);
        }
        String msgKey = activeProviderMode == DataSourceProviderMode.DATAGRIP
            ? "settings.cascade.disabledByDataGrip.dataSources"
            : "settings.cascade.disabledByNone.dataSources";
        cascadeBanner.update(
            disabled,
            MybatisXBundle.message(msgKey),
            MybatisXBundle.message("settings.cascade.switchProviderLink")
        );
        SettingsSessionContext.setComponentTreeEnabled(mainTabs, cascadeEnabled);
        if (cascadeEnabled) {
            updateEditorFieldStates();
        }
        rootPanel.revalidate();
        rootPanel.repaint();
    }

    public void resetFromState() {
        MybatisXDataSourceState state = MybatisXDataSourceState.getInstance();
        wipePendingSecrets();
        pendingDeletedIds.clear();
        storedSecretPresence.clear();
        workingDataSources.clear();
        for (MybatisXDataSourceConfig cfg : state.getDataSources()) {
            if (cfg != null) {
                workingDataSources.add(cfg.copy());
            }
        }
        workingDefaultsByDbms.clear();
        workingDefaultsByDbms.putAll(state.snapshotEffectiveDefaultUrlParamsMap());

        loadingUi = true;
        try {
            dsListModel.clear();
            for (MybatisXDataSourceConfig cfg : workingDataSources) {
                dsListModel.addElement(cfg);
            }
            mavenRepoField.setText(state.getCustomDriverDownloadRepoUrl());
            driversDirField.setText(state.getCustomDriversDir());
            showInUltimateCheck.setSelected(state.isShowInUltimateWhenDatabasePluginPresent());
            providerModeCombo.setSelectedItem(state.resolveProviderMode(databasePluginAvailable));
            validateTagSqlSyntaxCheck.setSelected(state.isValidateTagSqlSyntax());
            defaultParamsDbmsCombo.setSelectedItem(currentDefaultParamsDbms);
            loadDefaultParamsTableFor(currentDefaultParamsDbms);
            testResultLabel.setText("");
        } finally {
            loadingUi = false;
        }

        if (!workingDataSources.isEmpty()) {
            dsList.setSelectedIndex(0);
            loadSelectedDsIntoEditor();
        } else {
            currentEditingDs = null;
            rightCardLayout.show(rightCardPanel, CARD_EMPTY);
        }
    }

    public boolean isModified() {
        commitCurrentDsEditorToModel();
        saveCurrentDefaultParamsTableToMap();
        if (!pendingDeletedIds.isEmpty()) {
            return true;
        }
        for (TransientSecrets ts : pendingSecretsByDsId.values()) {
            if (!ts.isEmpty()) {
                return true;
            }
        }
        MybatisXDataSourceState state = MybatisXDataSourceState.getInstance();
        if (!workingDataSources.equals(state.getDataSources())) {
            return true;
        }
        if (!workingDefaultsByDbms.equals(state.snapshotEffectiveDefaultUrlParamsMap())) {
            return true;
        }
        if (!Objects.equals(mavenRepoField.getText().trim(), state.getCustomDriverDownloadRepoUrl())) {
            return true;
        }
        if (!Objects.equals(driversDirField.getText().trim(), state.getCustomDriversDir())) {
            return true;
        }
        return false;
    }

    public void applyToState() {
        commitCurrentDsEditorToModel();
        saveCurrentDefaultParamsTableToMap();

        // Sanitize any accidentally pasted passwords from custom JDBC URLs into pendingSecrets before XML persistence
        for (MybatisXDataSourceConfig cfg : workingDataSources) {
            if (cfg.isUseCustomUrl() && !cfg.getCustomJdbcUrl().isBlank()) {
                SecretMasker.SanitizedUrlResult sanitized = SecretMasker.extractAndStripUrlSecrets(cfg.getCustomJdbcUrl());
                if (sanitized.hadSecrets()) {
                    cfg.setCustomJdbcUrl(sanitized.sanitizedUrl());
                    if (cfg.getUsername().isBlank() && sanitized.extractedUsername() != null) {
                        cfg.setUsername(sanitized.extractedUsername());
                    }
                    if (sanitized.extractedPassword() != null && !sanitized.extractedPassword().isEmpty()) {
                        TransientSecrets ts = pendingSecretsByDsId.computeIfAbsent(cfg.getId(), k -> new TransientSecrets());
                        if (!ts.hasOverride(SecretKind.DB_PASSWORD)) {
                            ts.put(SecretKind.DB_PASSWORD, sanitized.extractedPassword().toCharArray());
                        }
                    }
                }
            }
            if (cfg.getName().isBlank()) {
                cfg.setName(cfg.getDbmsTypeOption().getDisplayName() + "@"
                    + (cfg.getHost().isBlank() ? "datasource" : cfg.getHost()));
            }
        }

        MybatisXDataSourceState state = MybatisXDataSourceState.getInstance();
        state.setDataSources(workingDataSources);
        state.replaceDefaultUrlParamsMap(workingDefaultsByDbms);
        state.setCustomDriverDownloadRepoUrl(mavenRepoField.getText());
        state.setCustomDriversDir(driversDirField.getText());

        // Snapshot secret updates & deletions to apply safely off-EDT
        Set<String> idsToDelete = new LinkedHashSet<>(pendingDeletedIds);
        pendingDeletedIds.clear();

        List<MybatisXDataSourceConfig> savedConfigsSnapshot = new ArrayList<>(workingDataSources.size());
        Map<String, TransientSecrets> secretsToSave = new LinkedHashMap<>();
        for (MybatisXDataSourceConfig cfg : workingDataSources) {
            savedConfigsSnapshot.add(cfg.copy());
            TransientSecrets ts = pendingSecretsByDsId.remove(cfg.getId());
            if (ts != null) {
                secretsToSave.put(cfg.getId(), ts);
            }
        }
        wipePendingSecrets();

        // Invalidate stale SSH tunnels for deleted or updated configs
        SshTunnelManager sshMgr = SshTunnelManager.getInstance();
        for (String deletedId : idsToDelete) {
            sshMgr.invalidateTunnel(deletedId);
        }
        for (MybatisXDataSourceConfig cfg : savedConfigsSnapshot) {
            sshMgr.invalidateTunnel(cfg.getId());
        }

        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            DataSourceSecretStore secretStore = DataSourceSecretStore.getInstance();
            try {
                for (String deletedId : idsToDelete) {
                    secretStore.deleteAllSecrets(deletedId);
                }
                for (MybatisXDataSourceConfig cfg : savedConfigsSnapshot) {
                    TransientSecrets ts = secretsToSave.get(cfg.getId());
                    persistSecretsForConfig(secretStore, cfg, ts);
                }
            } finally {
                for (TransientSecrets ts : secretsToSave.values()) {
                    ts.wipe();
                }
            }
            if (!disposed) {
                ApplicationManager.getApplication().invokeLater(() -> {
                    if (!disposed) {
                        clearAllPasswordInputs();
                        probeStoredSecretPresenceAsync(currentEditingDs);
                    }
                }, ModalityState.any());
            }
        });

        state.notifyChanged();
        if (currentEditingDs != null) {
            loadingUi = true;
            try {
                customUrlField.setText(currentEditingDs.getCustomJdbcUrl());
                usernameField.setText(currentEditingDs.getUsername());
                nameField.setText(currentEditingDs.getName());
            } finally {
                loadingUi = false;
            }
            updateLiveUrlPreviews();
            dsList.repaint();
        }
    }

    private static void persistSecretsForConfig(@NotNull DataSourceSecretStore store,
                                                @NotNull MybatisXDataSourceConfig cfg,
                                                @Nullable TransientSecrets ts) {
        String id = cfg.getId();
        PasswordStoragePolicy dbPolicy = cfg.getPasswordStoragePolicyOption();
        PasswordStoragePolicy sshPolicy = cfg.getSsh().getPasswordStoragePolicyOption();
        PasswordStoragePolicy proxyPolicy = cfg.getProxy().getPasswordStoragePolicyOption();

        applySecretSlot(store, id, SecretKind.DB_PASSWORD, cfg.getUsername(), dbPolicy, ts);
        applySecretSlot(store, id, SecretKind.SSH_PASSWORD, cfg.getSsh().getUsername(), sshPolicy, ts);
        applySecretSlot(store, id, SecretKind.SSH_PASSPHRASE, cfg.getSsh().getPrivateKeyPath(), sshPolicy, ts);
        applySecretSlot(store, id, SecretKind.SSH_JUMP_PASSWORD, cfg.getSsh().getJumpUsername(), sshPolicy, ts);
        applySecretSlot(store, id, SecretKind.SSH_JUMP_PASSPHRASE, cfg.getSsh().getJumpPrivateKeyPath(), sshPolicy, ts);
        applySecretSlot(store, id, SecretKind.PROXY_PASSWORD, cfg.getProxy().getUsername(), proxyPolicy, ts);
    }

    private static void applySecretSlot(@NotNull DataSourceSecretStore store,
                                        @NotNull String dsId,
                                        @NotNull SecretKind kind,
                                        @Nullable String userName,
                                        @NotNull PasswordStoragePolicy policy,
                                        @Nullable TransientSecrets ts) {
        if (ts != null && ts.isMarkedCleared(kind)) {
            store.deleteSecret(dsId, kind);
            return;
        }
        char[] typed = ts != null ? ts.getCopy(kind) : null;
        if (typed != null && typed.length > 0) {
            try {
                store.saveSecret(dsId, kind, userName, typed, policy);
            } finally {
                java.util.Arrays.fill(typed, '\0');
            }
        } else {
            store.migratePolicyIfNeeded(dsId, kind, userName, policy);
        }
    }

    public void dispose() {
        disposed = true;
        wipePendingSecrets();
    }

    private void addNewDataSource() {
        commitCurrentDsEditorToModel();
        String baseName = MybatisXBundle.message("dataSource.defaultNewName");
        String uniqueName = generateUniqueName(baseName);
        MybatisXDataSourceConfig created = MybatisXDataSourceConfig.createDefault(uniqueName, DbmsType.MYSQL);
        loadingUi = true;
        try {
            workingDataSources.add(created);
            dsListModel.addElement(created);
            dsList.setSelectedValue(created, true);
        } finally {
            loadingUi = false;
        }
        loadSelectedDsIntoEditor();
        nameField.requestFocusInWindow();
        nameField.selectAll();
    }

    private void duplicateSelectedDataSource() {
        commitCurrentDsEditorToModel();
        MybatisXDataSourceConfig selected = dsList.getSelectedValue();
        if (selected == null) {
            return;
        }
        MybatisXDataSourceConfig clone = selected.copy();
        clone.setId(UUID.randomUUID().toString());
        clone.setName(generateUniqueName(selected.getName() + " Copy"));
        loadingUi = true;
        try {
            workingDataSources.add(clone);
            dsListModel.addElement(clone);
            dsList.setSelectedValue(clone, true);
        } finally {
            loadingUi = false;
        }
        loadSelectedDsIntoEditor();
    }

    private void removeSelectedDataSource() {
        int idx = dsList.getSelectedIndex();
        if (idx < 0 || idx >= workingDataSources.size()) {
            return;
        }
        MybatisXDataSourceConfig removed;
        loadingUi = true;
        try {
            removed = workingDataSources.remove(idx);
            dsListModel.removeElementAt(idx);
            pendingDeletedIds.add(removed.getId());
            TransientSecrets oldTs = pendingSecretsByDsId.remove(removed.getId());
            if (oldTs != null) {
                oldTs.wipe();
            }
            storedSecretPresence.remove(removed.getId());
            currentEditingDs = null;
            if (!workingDataSources.isEmpty()) {
                int nextIdx = Math.min(idx, workingDataSources.size() - 1);
                dsList.setSelectedIndex(nextIdx);
            }
        } finally {
            loadingUi = false;
        }

        if (!workingDataSources.isEmpty()) {
            loadSelectedDsIntoEditor();
        } else {
            rightCardLayout.show(rightCardPanel, CARD_EMPTY);
        }
    }

    private void importFromSpringConfig() {
        Project project = resolveActiveProject();
        if (project == null) {
            return;
        }
        commitCurrentDsEditorToModel();
        SpringImportDataSourceDialog dialog = new SpringImportDataSourceDialog(project);
        try {
            if (!dialog.showAndGet()) {
                return;
            }
            List<ImportedDataSource> imported = dialog.buildImportedDataSources();
            if (imported.isEmpty()) {
                return;
            }
            MybatisXDataSourceConfig lastAdded = null;
            loadingUi = true;
            try {
                for (ImportedDataSource item : imported) {
                    MybatisXDataSourceConfig cfg = item.config();
                    cfg.setName(generateUniqueName(cfg.getName()));
                    workingDataSources.add(cfg);
                    dsListModel.addElement(cfg);
                    putPendingSecret(cfg.getId(), SecretKind.DB_PASSWORD, item.takePassword());
                    item.wipe();
                    lastAdded = cfg;
                }
                if (lastAdded != null) {
                    dsList.setSelectedValue(lastAdded, true);
                }
            } finally {
                loadingUi = false;
                for (ImportedDataSource item : imported) {
                    item.wipe();
                }
            }
            if (lastAdded != null) {
                loadSelectedDsIntoEditor();
            }
        } finally {
            dialog.wipeSecrets();
        }
    }

    private void importFromNavicat() {
        commitCurrentDsEditorToModel();
        NavicatImportDataSourceDialog dialog = new NavicatImportDataSourceDialog(resolveActiveProject());
        try {
            if (!dialog.showAndGet()) {
                return;
            }
            List<ImportedNavicatDataSource> imported = dialog.buildImportedDataSources();
            if (imported.isEmpty()) {
                return;
            }
            MybatisXDataSourceConfig lastAdded = null;
            loadingUi = true;
            try {
                for (ImportedNavicatDataSource item : imported) {
                    MybatisXDataSourceConfig cfg = item.config();
                    cfg.setName(generateUniqueName(cfg.getName()));
                    workingDataSources.add(cfg);
                    dsListModel.addElement(cfg);
                    putPendingSecret(cfg.getId(), SecretKind.DB_PASSWORD, item.takeDbPassword());
                    putPendingSecret(cfg.getId(), SecretKind.SSH_PASSWORD, item.takeSshPassword());
                    item.wipe();
                    lastAdded = cfg;
                }
                if (lastAdded != null) {
                    dsList.setSelectedValue(lastAdded, true);
                }
            } finally {
                loadingUi = false;
                for (ImportedNavicatDataSource item : imported) {
                    item.wipe();
                }
            }
            if (lastAdded != null) {
                loadSelectedDsIntoEditor();
            }
        } finally {
            dialog.wipeSecrets();
        }
    }

    private void importFromDBeaver() {
        commitCurrentDsEditorToModel();
        DBeaverImportDataSourceDialog dialog = new DBeaverImportDataSourceDialog(resolveActiveProject());
        try {
            if (!dialog.showAndGet()) {
                return;
            }
            List<ImportedDBeaverDataSource> imported = dialog.buildImportedDataSources();
            if (imported.isEmpty()) {
                return;
            }
            MybatisXDataSourceConfig lastAdded = null;
            loadingUi = true;
            try {
                for (ImportedDBeaverDataSource item : imported) {
                    MybatisXDataSourceConfig cfg = item.config();
                    cfg.setName(generateUniqueName(cfg.getName()));
                    workingDataSources.add(cfg);
                    dsListModel.addElement(cfg);
                    putPendingSecret(cfg.getId(), SecretKind.DB_PASSWORD, item.takeDbPassword());
                    putPendingSecret(cfg.getId(), SecretKind.SSH_PASSWORD, item.takeSshPassword());
                    putPendingSecret(cfg.getId(), SecretKind.SSH_PASSPHRASE, item.takeSshPassphrase());
                    item.wipe();
                    lastAdded = cfg;
                }
                if (lastAdded != null) {
                    dsList.setSelectedValue(lastAdded, true);
                }
            } finally {
                loadingUi = false;
                for (ImportedDBeaverDataSource item : imported) {
                    item.wipe();
                }
            }
            if (lastAdded != null) {
                loadSelectedDsIntoEditor();
            }
        } finally {
            dialog.wipeSecrets();
        }
    }

    private void exportDataSources() {
        commitCurrentDsEditorToModel();
        if (workingDataSources.isEmpty()) {
            return;
        }
        Project project = resolveActiveProject();
        ExportDataSourcesDialog dialog = new ExportDataSourcesDialog(
            project,
            workingDataSources,
            ExportDataSourcesDialog.ExportFormat.NAVICAT_NCX
        );
        if (!dialog.showAndGet()) {
            return;
        }
        List<MybatisXDataSourceConfig> selectedConfigs = dialog.getSelectedConfigs();
        if (selectedConfigs.isEmpty()) {
            return;
        }
        ExportDataSourcesDialog.ExportFormat format = dialog.getSelectedFormat();
        boolean includePasswords = dialog.isIncludePasswords();
        java.nio.file.Path targetPath = dialog.getTargetPath();
        Map<DbmsType, List<UrlParamEntry>> defaultsSnapshot = new EnumMap<>(DbmsType.class);
        for (Map.Entry<DbmsType, List<UrlParamEntry>> e : workingDefaultsByDbms.entrySet()) {
            defaultsSnapshot.put(e.getKey(), copyParams(e.getValue()));
        }
        Map<String, TransientSecrets> pendingSnapshot = new LinkedHashMap<>();
        if (includePasswords) {
            for (MybatisXDataSourceConfig cfg : selectedConfigs) {
                TransientSecrets ts = pendingSecretsByDsId.get(cfg.getId());
                if (ts != null) {
                    pendingSnapshot.put(cfg.getId(), ts.copy());
                }
            }
        }

        final String[] errorHolder = new String[1];
        final int[] exportedHolder = new int[1];
        final int[] skippedHolder = new int[1];
        final boolean[] wroteCredsHolder = new boolean[1];

        Runnable task = () -> {
            Map<String, ExportCredentials> credsMap = new LinkedHashMap<>();
            try {
                if (includePasswords) {
                    DataSourceSecretStore secretStore = DataSourceSecretStore.getInstance();
                    for (MybatisXDataSourceConfig cfg : selectedConfigs) {
                        TransientSecrets pending = pendingSnapshot.get(cfg.getId());
                        char[] dbPwd = resolveSecretForExport(secretStore, pending, cfg.getId(), SecretKind.DB_PASSWORD, cfg.getPasswordStoragePolicyOption());
                        char[] sshPwd = resolveSecretForExport(secretStore, pending, cfg.getId(), SecretKind.SSH_PASSWORD, cfg.getSsh().getPasswordStoragePolicyOption());
                        char[] sshPass = resolveSecretForExport(secretStore, pending, cfg.getId(), SecretKind.SSH_PASSPHRASE, cfg.getSsh().getPasswordStoragePolicyOption());
                        credsMap.put(cfg.getId(), new ExportCredentials(dbPwd, sshPwd, sshPass));
                        if (dbPwd != null) Arrays.fill(dbPwd, '\0');
                        if (sshPwd != null) Arrays.fill(sshPwd, '\0');
                        if (sshPass != null) Arrays.fill(sshPass, '\0');
                    }
                }
                if (format == ExportDataSourcesDialog.ExportFormat.NAVICAT_NCX) {
                    NavicatNcxExporter.ExportResult res = NavicatNcxExporter.exportToFile(
                        selectedConfigs, credsMap, includePasswords, targetPath
                    );
                    exportedHolder[0] = res.exportedCount();
                    skippedHolder[0] = res.skippedConnections().size();
                } else {
                    DBeaverDataSourceExporter.ExportBundle res = DBeaverDataSourceExporter.exportToDirectory(
                        selectedConfigs, defaultsSnapshot, credsMap, includePasswords, targetPath
                    );
                    exportedHolder[0] = res.exportedCount();
                    wroteCredsHolder[0] = res.hasCredentialsFile();
                }
            } catch (Exception ex) {
                errorHolder[0] = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
            } finally {
                for (ExportCredentials c : credsMap.values()) {
                    c.wipe();
                }
                for (TransientSecrets ts : pendingSnapshot.values()) {
                    ts.wipe();
                }
            }
        };

        boolean finished = ProgressManager.getInstance().runProcessWithProgressSynchronously(
            task,
            MybatisXBundle.message("dataSource.export.progressTitle"),
            false,
            project
        );
        if (!finished) {
            return;
        }
        if (errorHolder[0] != null) {
            Messages.showErrorDialog(
                rootPanel,
                MybatisXBundle.message("dataSource.export.error.failed", errorHolder[0]),
                MybatisXBundle.message("dataSource.export.title")
            );
            return;
        }
        String summary;
        if (format == ExportDataSourcesDialog.ExportFormat.NAVICAT_NCX) {
            summary = skippedHolder[0] > 0
                ? MybatisXBundle.message("dataSource.export.success.navicatWithSkip", exportedHolder[0], skippedHolder[0], targetPath.toString())
                : MybatisXBundle.message("dataSource.export.success.navicat", exportedHolder[0], targetPath.toString());
        } else {
            summary = wroteCredsHolder[0]
                ? MybatisXBundle.message("dataSource.export.success.dbeaverWithCreds", exportedHolder[0], targetPath.toString())
                : MybatisXBundle.message("dataSource.export.success.dbeaver", exportedHolder[0], targetPath.toString());
        }
        Messages.showInfoMessage(rootPanel, summary, MybatisXBundle.message("dataSource.export.title"));
    }

    private static char @Nullable [] resolveSecretForExport(@NotNull DataSourceSecretStore store,
                                                            @Nullable TransientSecrets pending,
                                                            @NotNull String dsId,
                                                            @NotNull SecretKind kind,
                                                            @NotNull PasswordStoragePolicy policy) {
        if (pending != null) {
            if (pending.isMarkedCleared(kind)) {
                return null;
            }
            char[] pendingVal = pending.getCopy(kind);
            if (pendingVal != null && pendingVal.length > 0) {
                return pendingVal;
            }
        }
        String stored = store.getStoredSecret(dsId, kind, policy);
        return (stored != null && !stored.isEmpty()) ? stored.toCharArray() : null;
    }

    private void putPendingSecret(@NotNull String dataSourceId,
                                  @NotNull SecretKind kind,
                                  char @Nullable [] secret) {
        if (secret == null || secret.length == 0) {
            return;
        }
        try {
            TransientSecrets ts = pendingSecretsByDsId.computeIfAbsent(dataSourceId, k -> new TransientSecrets());
            ts.put(kind, secret);
        } finally {
            Arrays.fill(secret, '\0');
        }
    }

    private void loadSelectedDsIntoEditor() {
        MybatisXDataSourceConfig selected = dsList.getSelectedValue();
        currentEditingDs = selected;
        if (selected == null) {
            rightCardLayout.show(rightCardPanel, CARD_EMPTY);
            return;
        }
        loadingUi = true;
        try {
            nameField.setText(selected.getName());
            groupField.setText(selected.getGroupPath());
            dbmsCombo.setSelectedItem(selected.getDbmsTypeOption());
            useCustomUrlCheck.setSelected(selected.isUseCustomUrl());
            hostField.setText(selected.getHost());
            portField.setText(selected.getPort() > 0 ? String.valueOf(selected.getPort()) : "");
            databaseField.setText(selected.getDatabase());
            oracleModeCombo.setSelectedItem(selected.getOracleConnectionMode());
            customUrlField.setText(selected.getCustomJdbcUrl());
            authTypeCombo.setSelectedItem(selected.getAuthTypeOption());
            usernameField.setText(selected.getUsername());
            dbPasswordPolicyCombo.setSelectedItem(selected.getPasswordStoragePolicyOption());
            readOnlyCheck.setSelected(selected.isReadOnly());
            commentField.setText(selected.getComment());

            // SSH & Jump Host
            SshTunnelConfig ssh = selected.getSsh();
            sshEnabledCheck.setSelected(ssh.isEnabled());
            sshHostField.setText(ssh.getHost());
            sshPortField.setText(String.valueOf(ssh.getPort()));
            sshUserField.setText(ssh.getUsername());
            sshAuthTypeCombo.setSelectedItem(ssh.getAuthTypeOption());
            sshKeyPathField.setText(ssh.getPrivateKeyPath());
            sshOpenSshConfigField.setText(ssh.getOpenSshConfigPath());
            sshHostKeyModeCombo.setSelectedItem(ssh.getHostKeyCheckingMode());
            sshKnownHostsField.setText(ssh.getKnownHostsPath());
            sshKeepAliveField.setText(String.valueOf(ssh.getKeepAliveIntervalSeconds()));
            sshPolicyCombo.setSelectedItem(ssh.getPasswordStoragePolicyOption());
            sshUseProxyCheck.setSelected(ssh.isUseProxyForSsh());

            jumpEnabledCheck.setSelected(ssh.isJumpHostEnabled());
            jumpHostField.setText(ssh.getJumpHost());
            jumpPortField.setText(String.valueOf(ssh.getJumpPort()));
            jumpUserField.setText(ssh.getJumpUsername());
            jumpAuthTypeCombo.setSelectedItem(ssh.getJumpAuthTypeOption());
            jumpKeyPathField.setText(ssh.getJumpPrivateKeyPath());

            // Proxy
            NetworkProxyConfig proxy = selected.getProxy();
            proxyTypeCombo.setSelectedItem(proxy.getTypeOption());
            proxyHostField.setText(proxy.getHost());
            proxyPortField.setText(String.valueOf(proxy.getPort()));
            proxyAuthCheck.setSelected(proxy.isAuthEnabled());
            proxyUserField.setText(proxy.getUsername());
            proxyPolicyCombo.setSelectedItem(proxy.getPasswordStoragePolicyOption());

            // URL Params
            applyDefaultUrlParamsCheck.setSelected(selected.isApplyDefaultUrlParams());
            dsUrlParamsTable.setEntries(selected.getUrlParams());

            // Driver & Timeouts
            driverClassField.setText(selected.getDriverClassName());
            driverClassField.getEmptyText().setText(selected.getDbmsTypeOption().getDriverClassName());
            driverJarsModel.clear();
            for (String jar : selected.getDriverJarPaths()) {
                driverJarsModel.addElement(jar);
            }
            connectTimeoutField.setText(String.valueOf(selected.getConnectTimeoutSeconds()));
            queryTimeoutField.setText(String.valueOf(selected.getQueryTimeoutSeconds()));

            // Restore any pending unsaved typed secrets into password boxes (masked!)
            TransientSecrets pending = pendingSecretsByDsId.get(selected.getId());
            setPasswordFieldFromPending(dbPasswordField, pending, SecretKind.DB_PASSWORD);
            setPasswordFieldFromPending(sshPasswordField, pending, SecretKind.SSH_PASSWORD);
            setPasswordFieldFromPending(sshPassphraseField, pending, SecretKind.SSH_PASSPHRASE);
            setPasswordFieldFromPending(jumpPasswordField, pending, SecretKind.SSH_JUMP_PASSWORD);
            setPasswordFieldFromPending(jumpPassphraseField, pending, SecretKind.SSH_JUMP_PASSPHRASE);
            setPasswordFieldFromPending(proxyPasswordField, pending, SecretKind.PROXY_PASSWORD);
            dbPasswordRevealToggle.setSelected(false);
            dbPasswordField.setEchoChar(defaultPasswordEchoChar);
            testResultLabel.setText("");
        } finally {
            loadingUi = false;
        }

        rightCardLayout.show(rightCardPanel, CARD_EDITOR);
        updateEditorFieldStates();
        updateLiveUrlPreviews();
        updatePasswordPlaceholdersForCurrentDs();
        probeStoredSecretPresenceAsync(selected);
        refreshDriverStatusAsync();
    }

    private void commitCurrentDsEditorToModel() {
        MybatisXDataSourceConfig ds = currentEditingDs;
        if (ds == null || loadingUi) {
            return;
        }
        ds.setName(nameField.getText());
        ds.setGroupPath(groupField.getText());
        DbmsType dbms = (DbmsType) dbmsCombo.getSelectedItem();
        if (dbms != null) {
            ds.setDbmsTypeOption(dbms);
        }
        ds.setUseCustomUrl(useCustomUrlCheck.isSelected());
        ds.setHost(hostField.getText());
        ds.setPort(parseIntOrDefault(portField.getText(), ds.getDbmsTypeOption().getDefaultPort()));
        ds.setDatabase(databaseField.getText());
        ds.setOracleConnectionMode((String) oracleModeCombo.getSelectedItem());
        ds.setCustomJdbcUrl(customUrlField.getText());

        AuthType authType = (AuthType) authTypeCombo.getSelectedItem();
        ds.setAuthTypeOption(authType);
        ds.setUsername(usernameField.getText());
        ds.setPasswordStoragePolicyOption((PasswordStoragePolicy) dbPasswordPolicyCombo.getSelectedItem());
        ds.setReadOnly(readOnlyCheck.isSelected());
        ds.setComment(commentField.getText());

        // SSH
        SshTunnelConfig ssh = ds.getSsh();
        ssh.setEnabled(sshEnabledCheck.isSelected());
        ssh.setHost(sshHostField.getText());
        ssh.setPort(parseIntOrDefault(sshPortField.getText(), 22));
        ssh.setUsername(sshUserField.getText());
        ssh.setAuthTypeOption((SshAuthType) sshAuthTypeCombo.getSelectedItem());
        ssh.setPrivateKeyPath(sshKeyPathField.getText());
        ssh.setOpenSshConfigPath(sshOpenSshConfigField.getText());
        ssh.setHostKeyCheckingMode((String) sshHostKeyModeCombo.getSelectedItem());
        ssh.setKnownHostsPath(sshKnownHostsField.getText());
        ssh.setKeepAliveIntervalSeconds(parseIntOrDefault(sshKeepAliveField.getText(), 30));
        ssh.setPasswordStoragePolicy(((PasswordStoragePolicy) sshPolicyCombo.getSelectedItem()) != null
            ? ((PasswordStoragePolicy) sshPolicyCombo.getSelectedItem()).name()
            : PasswordStoragePolicy.FOREVER.name());
        ssh.setUseProxyForSsh(sshUseProxyCheck.isSelected());

        ssh.setJumpHostEnabled(jumpEnabledCheck.isSelected());
        ssh.setJumpHost(jumpHostField.getText());
        ssh.setJumpPort(parseIntOrDefault(jumpPortField.getText(), 22));
        ssh.setJumpUsername(jumpUserField.getText());
        SshAuthType jumpAuth = (SshAuthType) jumpAuthTypeCombo.getSelectedItem();
        ssh.setJumpAuthType(jumpAuth != null ? jumpAuth.name() : SshAuthType.PASSWORD.name());
        ssh.setJumpPrivateKeyPath(jumpKeyPathField.getText());

        // Proxy
        NetworkProxyConfig proxy = ds.getProxy();
        proxy.setTypeOption((ProxyType) proxyTypeCombo.getSelectedItem());
        proxy.setHost(proxyHostField.getText());
        proxy.setPort(parseIntOrDefault(proxyPortField.getText(), proxy.getTypeOption() == ProxyType.HTTP ? 8080 : 1080));
        proxy.setAuthEnabled(proxyAuthCheck.isSelected());
        proxy.setUsername(proxyUserField.getText());
        PasswordStoragePolicy proxyPolicy = (PasswordStoragePolicy) proxyPolicyCombo.getSelectedItem();
        proxy.setPasswordStoragePolicy(proxyPolicy != null ? proxyPolicy.name() : PasswordStoragePolicy.FOREVER.name());

        // URL Params
        ds.setApplyDefaultUrlParams(applyDefaultUrlParamsCheck.isSelected());
        ds.setUrlParams(dsUrlParamsTable.getEntriesCopy());

        // Driver & Advanced
        ds.setDriverClassName(driverClassField.getText());
        List<String> jars = new ArrayList<>(driverJarsModel.size());
        for (int i = 0; i < driverJarsModel.size(); i++) {
            jars.add(driverJarsModel.get(i));
        }
        ds.setDriverJarPaths(jars);
        ds.setConnectTimeoutSeconds(parseIntOrDefault(connectTimeoutField.getText(), 15));
        ds.setQueryTimeoutSeconds(parseIntOrDefault(queryTimeoutField.getText(), 60));
    }

    private void updateEditorFieldStates() {
        if (!cascadeEnabled) {
            SettingsSessionContext.setComponentTreeEnabled(mainTabs, false);
            return;
        }
        MybatisXDataSourceConfig ds = currentEditingDs;
        if (ds == null) {
            return;
        }
        DbmsType dbms = ds.getDbmsTypeOption();
        boolean customUrl = useCustomUrlCheck.isSelected();
        boolean structured = !customUrl;
        boolean fileBased = dbms.isFileBased();
        boolean isOracle = dbms == DbmsType.ORACLE;

        hostField.setEnabled(structured && !fileBased);
        portField.setEnabled(structured && !fileBased);
        databaseField.setEnabled(structured);
        browseDbFileButton.setVisible(structured && fileBased);
        oracleModeLabel.setVisible(structured && isOracle);
        oracleModeCombo.setVisible(structured && isOracle);
        customUrlField.setEnabled(customUrl);

        boolean userAuth = ds.getAuthTypeOption() == AuthType.USER_PASSWORD;
        usernameField.setEnabled(userAuth);
        dbPasswordField.setEnabled(userAuth);
        dbPasswordRevealToggle.setEnabled(userAuth);
        dbPasswordClearButton.setEnabled(userAuth);
        dbPasswordPolicyCombo.setEnabled(userAuth);

        // SSH field enablement
        boolean sshOn = sshEnabledCheck.isSelected();
        SshAuthType sshAuth = ds.getSsh().getAuthTypeOption();
        sshHostField.setEnabled(sshOn);
        sshPortField.setEnabled(sshOn);
        sshUserField.setEnabled(sshOn);
        sshAuthTypeCombo.setEnabled(sshOn);
        sshPasswordField.setEnabled(sshOn && (sshAuth == SshAuthType.PASSWORD || sshAuth == SshAuthType.OPENSSH_CONFIG));
        sshPasswordClearButton.setEnabled(sshPasswordField.isEnabled());
        sshKeyPathField.setEnabled(sshOn && sshAuth == SshAuthType.KEY_PAIR);
        browseSshKeyButton.setEnabled(sshKeyPathField.isEnabled());
        sshPassphraseField.setEnabled(sshOn && (sshAuth == SshAuthType.KEY_PAIR || sshAuth == SshAuthType.OPENSSH_CONFIG));
        sshPassphraseClearButton.setEnabled(sshPassphraseField.isEnabled());
        sshOpenSshConfigField.setEnabled(sshOn && sshAuth == SshAuthType.OPENSSH_CONFIG);
        browseOpenSshConfigButton.setEnabled(sshOpenSshConfigField.isEnabled());
        sshHostKeyModeCombo.setEnabled(sshOn);
        sshKnownHostsField.setEnabled(sshOn && !SshTunnelConfig.HOST_KEY_NO.equals(ds.getSsh().getHostKeyCheckingMode()));
        sshKeepAliveField.setEnabled(sshOn);
        sshPolicyCombo.setEnabled(sshOn);
        sshUseProxyCheck.setEnabled(sshOn);

        jumpEnabledCheck.setEnabled(sshOn);
        boolean jumpOn = sshOn && jumpEnabledCheck.isSelected();
        SshAuthType jumpAuth = ds.getSsh().getJumpAuthTypeOption();
        jumpHostField.setEnabled(jumpOn);
        jumpPortField.setEnabled(jumpOn);
        jumpUserField.setEnabled(jumpOn);
        jumpAuthTypeCombo.setEnabled(jumpOn);
        jumpPasswordField.setEnabled(jumpOn && jumpAuth == SshAuthType.PASSWORD);
        jumpPasswordClearButton.setEnabled(jumpPasswordField.isEnabled());
        jumpKeyPathField.setEnabled(jumpOn && jumpAuth == SshAuthType.KEY_PAIR);
        browseJumpKeyButton.setEnabled(jumpKeyPathField.isEnabled());
        jumpPassphraseField.setEnabled(jumpOn && jumpAuth == SshAuthType.KEY_PAIR);
        jumpPassphraseClearButton.setEnabled(jumpPassphraseField.isEnabled());

        // Proxy field enablement
        ProxyType proxyType = ds.getProxy().getTypeOption();
        boolean customProxy = proxyType == ProxyType.SOCKS5 || proxyType == ProxyType.HTTP;
        proxyHostField.setEnabled(customProxy);
        proxyPortField.setEnabled(customProxy);
        proxyAuthCheck.setEnabled(customProxy);
        boolean proxyAuthOn = customProxy && proxyAuthCheck.isSelected();
        proxyUserField.setEnabled(proxyAuthOn);
        proxyPasswordField.setEnabled(proxyAuthOn);
        proxyPasswordClearButton.setEnabled(proxyAuthOn);
        proxyPolicyCombo.setEnabled(proxyAuthOn);

        driverClassField.getEmptyText().setText(dbms.getDriverClassName());
        downloadDriverButton.setEnabled(dbms.supportsAutoDownload());
    }

    private void updateLiveUrlPreviews() {
        MybatisXDataSourceConfig ds = currentEditingDs;
        if (ds == null) {
            effectiveUrlPreviewField.setText("");
            effectiveUrlPreviewField.setToolTipText(null);
            dsUrlParamsPreviewField.setText("");
            dsUrlParamsPreviewField.setToolTipText(null);
            urlSanitizeHintArea.setVisible(false);
            return;
        }
        List<UrlParamEntry> defaults = workingDefaultsByDbms.get(ds.getDbmsTypeOption());
        String masked = JdbcUrlComposer.composeMaskedDisplayUrl(ds, defaults);
        effectiveUrlPreviewField.setText(masked);
        effectiveUrlPreviewField.setCaretPosition(0);
        effectiveUrlPreviewField.setToolTipText(masked.isEmpty() ? null : masked);
        dsUrlParamsPreviewField.setText(masked);
        dsUrlParamsPreviewField.setCaretPosition(0);
        dsUrlParamsPreviewField.setToolTipText(masked.isEmpty() ? null : masked);

        boolean urlHasRawSecret = ds.isUseCustomUrl()
            && SecretMasker.extractAndStripUrlSecrets(ds.getCustomJdbcUrl()).hadSecrets();
        urlSanitizeHintArea.setVisible(urlHasRawSecret);
        if (urlHasRawSecret) {
            urlSanitizeHintArea.setText(MybatisXBundle.message("dataSource.warning.urlContainsSecret"));
        }
    }

    private void updatePasswordPlaceholdersForCurrentDs() {
        MybatisXDataSourceConfig ds = currentEditingDs;
        if (ds == null) {
            return;
        }
        String dsId = ds.getId();
        Map<SecretKind, Boolean> stored = storedSecretPresence.getOrDefault(dsId, Map.of());
        TransientSecrets pending = pendingSecretsByDsId.get(dsId);

        updateSinglePasswordHint(dbPasswordField, SecretKind.DB_PASSWORD, ds.getPasswordStoragePolicyOption(), stored, pending);
        updateSinglePasswordHint(sshPasswordField, SecretKind.SSH_PASSWORD, ds.getSsh().getPasswordStoragePolicyOption(), stored, pending);
        updateSinglePasswordHint(sshPassphraseField, SecretKind.SSH_PASSPHRASE, ds.getSsh().getPasswordStoragePolicyOption(), stored, pending);
        updateSinglePasswordHint(jumpPasswordField, SecretKind.SSH_JUMP_PASSWORD, ds.getSsh().getPasswordStoragePolicyOption(), stored, pending);
        updateSinglePasswordHint(jumpPassphraseField, SecretKind.SSH_JUMP_PASSPHRASE, ds.getSsh().getPasswordStoragePolicyOption(), stored, pending);
        updateSinglePasswordHint(proxyPasswordField, SecretKind.PROXY_PASSWORD, ds.getProxy().getPasswordStoragePolicyOption(), stored, pending);

        boolean hasDbStored = Boolean.TRUE.equals(stored.get(SecretKind.DB_PASSWORD));
        boolean dbCleared = pending != null && pending.isMarkedCleared(SecretKind.DB_PASSWORD);
        boolean dbTyped = pending != null && pending.getAsString(SecretKind.DB_PASSWORD) != null;
        if (dbTyped) {
            dbPasswordStatusArea.setText(MybatisXBundle.message("dataSource.secretStatus.pendingSave"));
        } else if (dbCleared) {
            dbPasswordStatusArea.setText(MybatisXBundle.message("dataSource.secretStatus.willClear"));
        } else if (hasDbStored) {
            dbPasswordStatusArea.setText(MybatisXBundle.message("dataSource.secretStatus.storedSafe"));
        } else {
            dbPasswordStatusArea.setText(MybatisXBundle.message("dataSource.secretStatus.notSet"));
        }
    }

    private static void updateSinglePasswordHint(@NotNull JBPasswordField field,
                                                 @NotNull SecretKind kind,
                                                 @NotNull PasswordStoragePolicy policy,
                                                 @NotNull Map<SecretKind, Boolean> stored,
                                                 @Nullable TransientSecrets pending) {
        boolean cleared = pending != null && pending.isMarkedCleared(kind);
        boolean hasStored = !cleared && Boolean.TRUE.equals(stored.get(kind));
        if (hasStored) {
            field.getEmptyText().setText(MybatisXBundle.message("dataSource.password.placeholderSaved"));
        } else if (policy == PasswordStoragePolicy.NEVER) {
            field.getEmptyText().setText(MybatisXBundle.message("dataSource.password.placeholderAsk"));
        } else {
            field.getEmptyText().setText(MybatisXBundle.message("dataSource.password.placeholderEmpty"));
        }
    }

    private void probeStoredSecretPresenceAsync(@Nullable MybatisXDataSourceConfig ds) {
        if (ds == null) {
            return;
        }
        String dsId = ds.getId();
        PasswordStoragePolicy dbPolicy = ds.getPasswordStoragePolicyOption();
        PasswordStoragePolicy sshPolicy = ds.getSsh().getPasswordStoragePolicyOption();
        PasswordStoragePolicy proxyPolicy = ds.getProxy().getPasswordStoragePolicyOption();

        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            DataSourceSecretStore store = DataSourceSecretStore.getInstance();
            Map<SecretKind, Boolean> result = new EnumMap<>(SecretKind.class);
            result.put(SecretKind.DB_PASSWORD, store.hasStoredSecret(dsId, SecretKind.DB_PASSWORD, dbPolicy));
            result.put(SecretKind.SSH_PASSWORD, store.hasStoredSecret(dsId, SecretKind.SSH_PASSWORD, sshPolicy));
            result.put(SecretKind.SSH_PASSPHRASE, store.hasStoredSecret(dsId, SecretKind.SSH_PASSPHRASE, sshPolicy));
            result.put(SecretKind.SSH_JUMP_PASSWORD, store.hasStoredSecret(dsId, SecretKind.SSH_JUMP_PASSWORD, sshPolicy));
            result.put(SecretKind.SSH_JUMP_PASSPHRASE, store.hasStoredSecret(dsId, SecretKind.SSH_JUMP_PASSPHRASE, sshPolicy));
            result.put(SecretKind.PROXY_PASSWORD, store.hasStoredSecret(dsId, SecretKind.PROXY_PASSWORD, proxyPolicy));

            ApplicationManager.getApplication().invokeLater(() -> {
                if (disposed) return;
                storedSecretPresence.put(dsId, result);
                if (currentEditingDs != null && Objects.equals(currentEditingDs.getId(), dsId)) {
                    updatePasswordPlaceholdersForCurrentDs();
                }
            }, ModalityState.any());
        });
    }

    private void refreshDriverStatusAsync() {
        MybatisXDataSourceConfig ds = currentEditingDs;
        if (ds == null) {
            return;
        }
        MybatisXDataSourceConfig snapshot = ds.copy();
        Project project = resolveActiveProject();
        driverStatusLabel.setForeground(UIUtil.getContextHelpForeground());
        driverStatusLabel.setText(MybatisXBundle.message("dataSource.driver.detecting"));

        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            DriverResolution res = JdbcDriverManager.getInstance().resolveDriver(project, snapshot);
            ApplicationManager.getApplication().invokeLater(() -> {
                if (disposed || currentEditingDs == null || !Objects.equals(currentEditingDs.getId(), snapshot.getId())) {
                    return;
                }
                if (res.found()) {
                    driverStatusLabel.setForeground(SUCCESS_FG);
                    driverStatusLabel.setIcon(AllIcons.General.InspectionsOK);
                    String text = MybatisXBundle.message(
                        "dataSource.driver.found",
                        formatDriverSource(res.source()),
                        res.detail() != null ? res.detail() : ""
                    );
                    driverStatusLabel.setText(text);
                    driverStatusLabel.setToolTipText(text);
                } else {
                    driverStatusLabel.setForeground(WARN_FG);
                    driverStatusLabel.setIcon(AllIcons.General.Warning);
                    String text = MybatisXBundle.message("dataSource.driver.notFound");
                    driverStatusLabel.setText(text);
                    driverStatusLabel.setToolTipText(text);
                }
            }, ModalityState.any());
        });
    }

    private void downloadDriverAsync() {
        MybatisXDataSourceConfig ds = currentEditingDs;
        if (ds == null) {
            return;
        }
        DbmsType dbms = ds.getDbmsTypeOption();
        if (!dbms.supportsAutoDownload()) {
            return;
        }
        downloadDriverButton.setEnabled(false);
        driverStatusLabel.setIcon(AllIcons.Process.Step_1);
        driverStatusLabel.setForeground(UIUtil.getLabelForeground());
        driverStatusLabel.setText(MybatisXBundle.message("dataSource.driver.downloading", dbms.getDisplayName()));

        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            try {
                Path downloaded = JdbcDriverManager.getInstance().downloadDriver(dbms, msg ->
                    ApplicationManager.getApplication().invokeLater(() -> {
                        if (!disposed) {
                            driverStatusLabel.setText(msg);
                        }
                    }, ModalityState.any())
                );
                ApplicationManager.getApplication().invokeLater(() -> {
                    if (disposed) return;
                    downloadDriverButton.setEnabled(true);
                    driverStatusLabel.setIcon(AllIcons.General.InspectionsOK);
                    driverStatusLabel.setForeground(SUCCESS_FG);
                    String text = MybatisXBundle.message(
                        "dataSource.driver.downloadSuccess", downloaded.getFileName().toString()
                    );
                    driverStatusLabel.setText(text);
                    driverStatusLabel.setToolTipText(text);
                }, ModalityState.any());
            } catch (Exception ex) {
                String err = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
                ApplicationManager.getApplication().invokeLater(() -> {
                    if (disposed) return;
                    downloadDriverButton.setEnabled(dbms.supportsAutoDownload());
                    driverStatusLabel.setIcon(AllIcons.General.Error);
                    driverStatusLabel.setForeground(ERROR_FG);
                    String text = MybatisXBundle.message("dataSource.driver.downloadFailed", err);
                    driverStatusLabel.setText(text);
                    driverStatusLabel.setToolTipText(text);
                }, ModalityState.any());
            }
        });
    }

    private void runTestConnectionAsync() {
        commitCurrentDsEditorToModel();
        saveCurrentDefaultParamsTableToMap();
        MybatisXDataSourceConfig ds = currentEditingDs;
        if (ds == null) {
            return;
        }
        MybatisXDataSourceConfig snapshot = ds.copy();
        List<UrlParamEntry> defaults = copyParams(workingDefaultsByDbms.get(snapshot.getDbmsTypeOption()));
        TransientSecrets pending = pendingSecretsByDsId.get(snapshot.getId());
        TransientSecrets secretsCopy = pending != null ? pending.copy() : new TransientSecrets();
        Project project = resolveActiveProject();

        // If user pasted raw password inside customUrl without clicking Apply yet, honor it transiently for Test Connection
        if (snapshot.isUseCustomUrl() && !snapshot.getCustomJdbcUrl().isBlank()) {
            SecretMasker.SanitizedUrlResult san = SecretMasker.extractAndStripUrlSecrets(snapshot.getCustomJdbcUrl());
            if (san.hadSecrets()) {
                snapshot.setCustomJdbcUrl(san.sanitizedUrl());
                if (snapshot.getUsername().isBlank() && san.extractedUsername() != null) {
                    snapshot.setUsername(san.extractedUsername());
                }
                if (!secretsCopy.hasOverride(SecretKind.DB_PASSWORD) && san.extractedPassword() != null) {
                    secretsCopy.put(SecretKind.DB_PASSWORD, san.extractedPassword().toCharArray());
                }
            }
        }

        testConnectionButton.setEnabled(false);
        testResultLabel.setIcon(AllIcons.Process.Step_1);
        testResultLabel.setForeground(UIUtil.getLabelForeground());
        testResultLabel.setText(MybatisXBundle.message("dataSource.test.running"));

        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            try (TransientSecrets autoWipe = secretsCopy) {
                ConnectionTestResult result = StandaloneConnectionManager.testConnection(
                    project, snapshot, defaults, autoWipe
                );
                ApplicationManager.getApplication().invokeLater(() -> {
                    if (disposed) return;
                    testConnectionButton.setEnabled(true);
                    if (result.success()) {
                        testResultLabel.setIcon(AllIcons.General.InspectionsOK);
                        testResultLabel.setForeground(SUCCESS_FG);
                        String serverInfo = (result.productName() != null ? result.productName() : "")
                            + (result.productVersion() != null && !result.productVersion().isBlank()
                            ? " " + result.productVersion() : "");
                        testResultLabel.setText(MybatisXBundle.message(
                            "dataSource.test.success", serverInfo.trim(), result.durationMs()
                        ));
                        testResultLabel.setToolTipText(result.maskedUrl());
                    } else {
                        testResultLabel.setIcon(AllIcons.General.Error);
                        testResultLabel.setForeground(ERROR_FG);
                        String err = result.errorMessage() != null ? result.errorMessage() : "Connection failed";
                        testResultLabel.setText(MybatisXBundle.message("dataSource.test.failed", abbreviate(err, 110)));
                        testResultLabel.setToolTipText("<html>" + escapeHtml(err) + "</html>");
                    }
                }, ModalityState.any());
            }
        });
    }

    private void addDriverJarPath() {
        FileChooserDescriptor desc = new FileChooserDescriptor(true, true, true, true, false, true);
        desc.setTitle(MybatisXBundle.message("dataSource.choose.driverJar"));
        VirtualFile[] picked = FileChooser.chooseFiles(desc, resolveActiveProject(), null);
        if (picked.length == 0) {
            return;
        }
        for (VirtualFile vf : picked) {
            String path = vf.getPath();
            if (!driverJarsModel.contains(path)) {
                driverJarsModel.addElement(path);
            }
        }
        commitCurrentDsEditorToModel();
        refreshDriverStatusAsync();
    }

    private void removeSelectedDriverJarPath() {
        int idx = driverJarsList.getSelectedIndex();
        if (idx >= 0) {
            driverJarsModel.removeElementAt(idx);
            commitCurrentDsEditorToModel();
            refreshDriverStatusAsync();
        }
    }

    private void chooseFileInto(@NotNull JBTextField target, boolean files, boolean dirs, @NotNull String titleKey) {
        FileChooserDescriptor desc = new FileChooserDescriptor(files, dirs, false, false, false, false);
        desc.setTitle(MybatisXBundle.message(titleKey));
        VirtualFile picked = FileChooser.chooseFile(desc, resolveActiveProject(), null);
        if (picked != null) {
            target.setText(picked.getPath());
        }
    }

    private void loadDefaultParamsTableFor(@NotNull DbmsType dbms) {
        List<UrlParamEntry> list = workingDefaultsByDbms.computeIfAbsent(dbms, DbmsType::buildBuiltInDefaultUrlParams);
        loadingUi = true;
        try {
            defaultUrlParamsTable.setEntries(list);
        } finally {
            loadingUi = false;
        }
        updateDefaultParamsPreview();
    }

    private void saveCurrentDefaultParamsTableToMap() {
        workingDefaultsByDbms.put(currentDefaultParamsDbms, defaultUrlParamsTable.getEntriesCopy());
    }

    private void updateDefaultParamsPreview() {
        List<UrlParamEntry> params = workingDefaultsByDbms.getOrDefault(currentDefaultParamsDbms, List.of());
        String preview = JdbcUrlComposer.buildSamplePreviewUrl(currentDefaultParamsDbms, params);
        defaultParamsPreviewField.setText(preview);
        defaultParamsPreviewField.setCaretPosition(0);
        defaultParamsPreviewField.setToolTipText(preview.isEmpty() ? null : preview);
    }

    private void clearAllPasswordInputs() {
        loadingUi = true;
        try {
            dbPasswordField.setText("");
            sshPasswordField.setText("");
            sshPassphraseField.setText("");
            jumpPasswordField.setText("");
            jumpPassphraseField.setText("");
            proxyPasswordField.setText("");
            dbPasswordRevealToggle.setSelected(false);
            dbPasswordField.setEchoChar(defaultPasswordEchoChar);
        } finally {
            loadingUi = false;
        }
    }

    private void wipePendingSecrets() {
        for (TransientSecrets ts : pendingSecretsByDsId.values()) {
            ts.wipe();
        }
        pendingSecretsByDsId.clear();
    }

    private @NotNull String generateUniqueName(@NotNull String base) {
        String candidate = base.trim();
        if (candidate.isEmpty()) {
            candidate = "DataSource";
        }
        Set<String> existing = new LinkedHashSet<>();
        for (MybatisXDataSourceConfig ds : workingDataSources) {
            existing.add(ds.getName().toLowerCase(java.util.Locale.ROOT));
        }
        if (!existing.contains(candidate.toLowerCase(java.util.Locale.ROOT))) {
            return candidate;
        }
        for (int i = 2; i < 1000; i++) {
            String next = candidate + " (" + i + ")";
            if (!existing.contains(next.toLowerCase(java.util.Locale.ROOT))) {
                return next;
            }
        }
        return candidate + " " + UUID.randomUUID().toString().substring(0, 4);
    }

    private static void setPasswordFieldFromPending(@NotNull JBPasswordField field,
                                                    @Nullable TransientSecrets pending,
                                                    @NotNull SecretKind kind) {
        String val = pending != null ? pending.getAsString(kind) : null;
        field.setText(val != null ? val : "");
    }

    private static @NotNull String formatDriverSource(@NotNull JdbcDriverManager.DriverSource source) {
        return switch (source) {
            case CUSTOM_JARS -> MybatisXBundle.message("dataSource.driver.source.custom");
            case PROJECT_LIBRARY -> MybatisXBundle.message("dataSource.driver.source.project");
            case MYBATISX_CACHE -> MybatisXBundle.message("dataSource.driver.source.mybatisx");
            case DATAGRIP_CACHE -> MybatisXBundle.message("dataSource.driver.source.datagrip");
            case MAVEN_LOCAL -> MybatisXBundle.message("dataSource.driver.source.maven");
            case GRADLE_CACHE -> MybatisXBundle.message("dataSource.driver.source.gradle");
            case NOT_FOUND -> "";
        };
    }

    private static @NotNull List<UrlParamEntry> copyParams(@Nullable List<UrlParamEntry> list) {
        List<UrlParamEntry> out = new ArrayList<>();
        if (list != null) {
            for (UrlParamEntry e : list) {
                if (e != null) {
                    out.add(e.copy());
                }
            }
        }
        return out;
    }

    private static int parseIntOrDefault(@Nullable String text, int fallback) {
        if (text == null || text.isBlank()) {
            return fallback;
        }
        try {
            return Integer.parseInt(text.trim());
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static @NotNull String abbreviate(@NotNull String text, int maxLen) {
        String oneLine = text.replace('\r', ' ').replace('\n', ' ').trim();
        return oneLine.length() > maxLen ? oneLine.substring(0, maxLen - 3) + "..." : oneLine;
    }

    private static @NotNull String escapeHtml(@NotNull String text) {
        return text.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\n", "<br/>");
    }
}
