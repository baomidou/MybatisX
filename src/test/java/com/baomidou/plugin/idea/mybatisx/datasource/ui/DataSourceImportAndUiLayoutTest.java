package com.baomidou.plugin.idea.mybatisx.datasource.ui;

import com.baomidou.plugin.idea.mybatisx.datasource.model.AuthType;
import com.baomidou.plugin.idea.mybatisx.datasource.model.DbmsType;
import com.baomidou.plugin.idea.mybatisx.datasource.model.MybatisXDataSourceConfig;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.DataSourceSecretStore.SecretKind;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.DataSourceSecretStore.TransientSecrets;
import com.baomidou.plugin.idea.mybatisx.datasource.ui.SpringImportDataSourceDialog.ConfigInput;
import com.baomidou.plugin.idea.mybatisx.datasource.ui.SpringImportDataSourceDialog.DiscoveredRow;
import com.baomidou.plugin.idea.mybatisx.datasource.ui.SpringImportDataSourceDialog.ImportedDataSource;
import com.baomidou.plugin.idea.mybatisx.setting.DataSourceConfigurable;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import com.intellij.util.ui.JBUI;

import javax.swing.JComponent;
import javax.swing.JViewport;
import javax.swing.Scrollable;
import java.awt.Dimension;
import java.util.Arrays;
import java.util.List;

/**
 * Tests Spring datasource credential import (username + password) and adaptive layout sizing
 * of {@link DataSourceSettingsPanel} / {@link DataSourceConfigurable}.
 */
public class DataSourceImportAndUiLayoutTest extends LightJavaCodeInsightFixtureTestCase {

    public void testDiscoverAndBuildImportedDataSourcesIncludesUsernameAndPassword() {
        String baseYaml = """
            spring:
              datasource:
                username: shared_root
                password: SharedSecret!88
            """;
        String devYaml = """
            spring:
              datasource:
                url: jdbc:mysql://192.168.0.89:3306/test_f1_ftw?useSSL=false
            """;
        String druidYaml = """
            spring:
              datasource:
                druid:
                  master:
                    url: jdbc:mysql://127.0.0.1:3306/ruoyi_vue_pro
                    username: ry_admin
                    password: RyPassword#9
                  slave:
                    url: jdbc:mysql://inline_user:InlinePwd@127.0.0.1:3307/ruoyi_ro?password=ignored
            """;

        List<DiscoveredRow> rows = SpringImportDataSourceDialog.discoverFromModuleFiles(
            "ftw-admin-server",
            List.of(
                new ConfigInput("application.yml", baseYaml),
                new ConfigInput("application-dev.yml", devYaml),
                new ConfigInput("application-druid.yml", druidYaml)
            )
        );

        assertEquals(3, rows.size());
        List<ImportedDataSource> imported = SpringImportDataSourceDialog.buildImportedDataSources(rows);
        assertEquals(3, imported.size());

        try {
            ImportedDataSource dev = imported.get(0);
            assertEquals("shared_root", dev.config().getUsername());
            assertTrue(dev.hasPassword());
            char[] devPwd = dev.takePassword();
            assertNotNull(devPwd);
            assertEquals("SharedSecret!88", new String(devPwd));
            Arrays.fill(devPwd, '\0');

            ImportedDataSource master = imported.get(1);
            assertEquals("ry_admin", master.config().getUsername());
            assertTrue(master.hasPassword());
            char[] masterPwd = master.takePassword();
            assertNotNull(masterPwd);
            assertEquals("RyPassword#9", new String(masterPwd));
            Arrays.fill(masterPwd, '\0');

            ImportedDataSource slave = imported.get(2);
            assertEquals("inline_user", slave.config().getUsername());
            assertTrue(slave.hasPassword());
            char[] slavePwd = slave.takePassword();
            assertNotNull(slavePwd);
            assertEquals("InlinePwd", new String(slavePwd));
            Arrays.fill(slavePwd, '\0');
            assertEquals(AuthType.USER_PASSWORD, slave.config().getAuthTypeOption());
        } finally {
            for (ImportedDataSource item : imported) {
                item.wipe();
            }
            for (DiscoveredRow row : rows) {
                row.wipePassword();
            }
        }
    }

    public void testSettingsPanelAdaptsToViewportWithBoundedMinimumAndPreferredSize() {
        DataSourceConfigurable configurable = new DataSourceConfigurable();
        try {
            JComponent root = configurable.createComponent();
            assertNotNull(root);
            assertTrue("Root panel must implement Scrollable for adaptive Settings layout", root instanceof Scrollable);

            Dimension minSize = root.getMinimumSize();
            Dimension prefSize = root.getPreferredSize();
            assertTrue("Minimum width should stay compact: " + minSize.width,
                minSize.width <= JBUI.scale(DataSourceSettingsPanel.MIN_PANEL_WIDTH));
            assertTrue("Preferred width should stay compact to avoid outer horizontal scrollbar: " + prefSize.width,
                prefSize.width <= JBUI.scale(720));
            assertTrue("Preferred height should stay compact to avoid outer vertical scrollbar: " + prefSize.height,
                prefSize.height <= JBUI.scale(560));

            Scrollable scrollable = (Scrollable) root;
            JViewport viewport = new JViewport();
            viewport.setView(root);

            viewport.setSize(new Dimension(JBUI.scale(760), JBUI.scale(560)));
            assertTrue(scrollable.getScrollableTracksViewportWidth());
            assertTrue(scrollable.getScrollableTracksViewportHeight());

            viewport.setSize(new Dimension(JBUI.scale(400), JBUI.scale(260)));
            assertFalse("Horizontal scroll should activate below MIN_PANEL_WIDTH",
                scrollable.getScrollableTracksViewportWidth());
            assertFalse("Vertical scroll should activate below MIN_PANEL_HEIGHT",
                scrollable.getScrollableTracksViewportHeight());
        } finally {
            configurable.disposeUIResources();
        }
    }

    public void testWorkingSnapshotRoundTripPreservesEditsAndSecrets() {
        DataSourceSettingsPanel sourcePanel = new DataSourceSettingsPanel(getProject(), () -> {});
        try {
            MybatisXDataSourceConfig cfg = MybatisXDataSourceConfig.createDefault("spring-imported", DbmsType.MYSQL);
            cfg.setHost("10.10.0.1");
            cfg.setDatabase("app_db");
            cfg.setUsername("app_user");

            TransientSecrets ts = new TransientSecrets();
            ts.put(SecretKind.DB_PASSWORD, "Secret123!".toCharArray());

            java.util.Map<DbmsType, List<com.baomidou.plugin.idea.mybatisx.datasource.model.UrlParamEntry>> defaultsCopy;
            try (DataSourceSettingsPanel.WorkingSnapshot baseline = sourcePanel.captureWorkingSnapshot()) {
                defaultsCopy = baseline.defaultsByDbms;
            }

            try (DataSourceSettingsPanel.WorkingSnapshot seed = new DataSourceSettingsPanel.WorkingSnapshot(
                List.of(cfg),
                defaultsCopy,
                java.util.Map.of(cfg.getId(), ts),
                java.util.Set.of(),
                cfg.getId(),
                "",
                "",
                false,
                0,
                0
            )) {
                sourcePanel.restoreWorkingSnapshot(seed);
            }

            assertTrue(sourcePanel.isModified());
            try (DataSourceSettingsPanel.WorkingSnapshot exported = sourcePanel.captureWorkingSnapshot()) {
                assertEquals(1, exported.dataSources.size());
                assertEquals("app_user", exported.dataSources.get(0).getUsername());
                TransientSecrets copiedSecrets = exported.pendingSecrets.get(cfg.getId());
                assertNotNull(copiedSecrets);
                assertEquals("Secret123!", copiedSecrets.getAsString(SecretKind.DB_PASSWORD));
            }
        } finally {
            sourcePanel.dispose();
        }
    }
}
