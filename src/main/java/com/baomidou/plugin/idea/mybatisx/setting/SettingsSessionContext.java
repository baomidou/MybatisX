package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.datasource.model.DataSourceProviderMode;
import com.baomidou.plugin.idea.mybatisx.datasource.storage.MybatisXDataSourceState;
import com.baomidou.plugin.idea.mybatisx.format.config.CustomDialectConfig;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.DataGripExtractorPaths;
import com.baomidou.plugin.idea.mybatisx.ui.HelpTutorialButton;
import com.intellij.icons.AllIcons;
import com.intellij.ide.DataManager;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.options.ex.Settings;
import com.intellij.ui.JBColor;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.JBFont;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.SwingConstants;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.event.ActionListener;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Shared in-memory draft context for a single IntelliJ Settings dialog session under
 * {@code Settings -> Tools -> MybatisX}.
 * <p>
 * Enables immediate cross-page cascading updates before the user clicks Apply:
 * <ul>
 *   <li>Switching {@link DataSourceProviderMode} on the parent "Data Sources &amp; Query" page
 *       immediately enables/disables child pages ("MyBatisX Data Sources", "Result Copy / Extractors",
 *       and "Excel Export").</li>
 *   <li>Editing the shared global SQL dialect or custom dialects on "SQL Language &amp; Editing"
 *       immediately broadcasts read-only updates to "SQL Formatter" and "SQL Highlighting &amp; Validation".</li>
 * </ul>
 */
public final class SettingsSessionContext {

    public static final Color WARN_BANNER_BG = new JBColor(new Color(0xFFF8E1), new Color(0x3D3520));
    public static final Color INFO_BANNER_BG = new JBColor(new Color(0xF0F6FC), new Color(0x2B3038));

    private final boolean databasePluginAvailable;
    private volatile @NotNull DataSourceProviderMode providerModeDraft;
    private final List<Consumer<DataSourceProviderMode>> providerModeListeners = new CopyOnWriteArrayList<>();

    private volatile boolean validateTagSqlSyntaxDraft;
    private final List<ValidateTagSqlSyntaxDraftListener> validateTagSqlSyntaxListeners = new CopyOnWriteArrayList<>();

    private @NotNull String sqlDialectDraft;
    private final Map<String, CustomDialectConfig> customDialectsDraft = new LinkedHashMap<>();
    private final List<SqlDialectDraftListener> sqlDialectListeners = new CopyOnWriteArrayList<>();

    @FunctionalInterface
    public interface ValidateTagSqlSyntaxDraftListener {
        void onValidateTagSqlSyntaxDraftChanged(boolean enabled, @Nullable Object source);
    }

    @FunctionalInterface
    public interface SqlDialectDraftListener {
        void onSqlDialectDraftChanged(@NotNull String dialect,
                                      @NotNull Map<String, CustomDialectConfig> customDialects,
                                      @Nullable Object source);
    }

    public SettingsSessionContext() {
        this.databasePluginAvailable = DataGripExtractorPaths.isDatabasePluginAvailable();
        this.providerModeDraft = resolvePersistedProviderMode(databasePluginAvailable);
        this.validateTagSqlSyntaxDraft = MybatisXDataSourceState.isValidateTagSqlSyntaxSafe();
        this.sqlDialectDraft = "ansi";
        resetSqlDialectFromState(null);
    }

    public boolean isDatabasePluginAvailable() {
        return databasePluginAvailable;
    }

    public @NotNull DataSourceProviderMode getProviderModeDraft() {
        return providerModeDraft;
    }

    public boolean isMybatisXDataSourceActive() {
        return providerModeDraft == DataSourceProviderMode.MYBATISX;
    }

    public void setProviderModeDraft(@NotNull DataSourceProviderMode mode) {
        DataSourceProviderMode effective = (mode == DataSourceProviderMode.DATAGRIP && !databasePluginAvailable)
            ? DataSourceProviderMode.MYBATISX
            : mode;
        if (this.providerModeDraft == effective) {
            return;
        }
        this.providerModeDraft = effective;
        for (Consumer<DataSourceProviderMode> listener : providerModeListeners) {
            listener.accept(effective);
        }
    }

    public void resetProviderModeFromState() {
        setProviderModeDraft(resolvePersistedProviderMode(databasePluginAvailable));
    }

    public void addProviderModeListener(@NotNull Consumer<DataSourceProviderMode> listener) {
        providerModeListeners.add(listener);
    }

    public void removeProviderModeListener(@NotNull Consumer<DataSourceProviderMode> listener) {
        providerModeListeners.remove(listener);
    }

    public boolean isValidateTagSqlSyntaxDraft() {
        return validateTagSqlSyntaxDraft;
    }

    public void setValidateTagSqlSyntaxDraft(boolean enabled, @Nullable Object source) {
        if (this.validateTagSqlSyntaxDraft == enabled) {
            return;
        }
        this.validateTagSqlSyntaxDraft = enabled;
        for (ValidateTagSqlSyntaxDraftListener listener : validateTagSqlSyntaxListeners) {
            listener.onValidateTagSqlSyntaxDraftChanged(enabled, source);
        }
    }

    public void resetValidateTagSqlSyntaxFromState(@Nullable Object source) {
        setValidateTagSqlSyntaxDraft(MybatisXDataSourceState.isValidateTagSqlSyntaxSafe(), source);
    }

    public void addValidateTagSqlSyntaxListener(@NotNull ValidateTagSqlSyntaxDraftListener listener) {
        validateTagSqlSyntaxListeners.add(listener);
    }

    public void removeValidateTagSqlSyntaxListener(@NotNull ValidateTagSqlSyntaxDraftListener listener) {
        validateTagSqlSyntaxListeners.remove(listener);
    }

    public synchronized @NotNull String getSqlDialectDraft() {
        return sqlDialectDraft;
    }

    public synchronized @NotNull Map<String, CustomDialectConfig> getCustomDialectsDraftCopy() {
        return deepCopyCustomDialects(customDialectsDraft);
    }

    public void updateSqlDialectDraft(@Nullable String dialect,
                                      @Nullable Map<String, CustomDialectConfig> customDialects,
                                      @Nullable Object source) {
        String normalizedDialect = (dialect == null || dialect.isBlank()) ? "ansi" : dialect.trim();
        Map<String, CustomDialectConfig> nextCustom = deepCopyCustomDialects(customDialects);
        boolean changed;
        synchronized (this) {
            changed = !Objects.equals(this.sqlDialectDraft, normalizedDialect)
                || !customDialectMapsEqual(this.customDialectsDraft, nextCustom);
            if (changed) {
                this.sqlDialectDraft = normalizedDialect;
                this.customDialectsDraft.clear();
                this.customDialectsDraft.putAll(nextCustom);
            }
        }
        if (changed) {
            for (SqlDialectDraftListener listener : sqlDialectListeners) {
                listener.onSqlDialectDraftChanged(normalizedDialect, deepCopyCustomDialects(nextCustom), source);
            }
        }
    }

    public void resetSqlDialectFromState(@Nullable Object source) {
        String persistedDialect = "ansi";
        Map<String, CustomDialectConfig> persistedCustom = new LinkedHashMap<>();
        if (ApplicationManager.getApplication() != null) {
            try {
                SqlFormatterSettingsState state = MybatisXSettings.getInstance().getSqlFormatter();
                if (state != null) {
                    if (state.getDialect() != null && !state.getDialect().isBlank()) {
                        persistedDialect = state.getDialect().trim();
                    }
                    if (state.getCustomDialects() != null) {
                        for (Map.Entry<String, SqlFormatterSettingsState.CustomDialectState> entry : state.getCustomDialects().entrySet()) {
                            if (entry.getKey() != null && !entry.getKey().isBlank() && entry.getValue() != null) {
                                persistedCustom.put(entry.getKey().trim(), entry.getValue().toCustomDialectConfig());
                            }
                        }
                    }
                }
            } catch (RuntimeException ignored) {
            }
        }
        updateSqlDialectDraft(persistedDialect, persistedCustom, source);
    }

    public void addSqlDialectListener(@NotNull SqlDialectDraftListener listener) {
        sqlDialectListeners.add(listener);
    }

    public void removeSqlDialectListener(@NotNull SqlDialectDraftListener listener) {
        sqlDialectListeners.remove(listener);
    }

    public static @NotNull DataSourceProviderMode resolvePersistedProviderMode(boolean databasePluginAvailable) {
        if (ApplicationManager.getApplication() == null) {
            return databasePluginAvailable ? DataSourceProviderMode.DATAGRIP : DataSourceProviderMode.MYBATISX;
        }
        try {
            MybatisXDataSourceState state = MybatisXDataSourceState.getInstance();
            if (state != null) {
                return state.resolveProviderMode(databasePluginAvailable);
            }
        } catch (RuntimeException ignored) {
        }
        return databasePluginAvailable ? DataSourceProviderMode.DATAGRIP : DataSourceProviderMode.MYBATISX;
    }

    public static @NotNull Map<String, CustomDialectConfig> deepCopyCustomDialects(
        @Nullable Map<String, CustomDialectConfig> source
    ) {
        Map<String, CustomDialectConfig> copy = new LinkedHashMap<>();
        if (source != null) {
            for (Map.Entry<String, CustomDialectConfig> entry : source.entrySet()) {
                if (entry.getKey() != null && !entry.getKey().isBlank() && entry.getValue() != null) {
                    copy.put(entry.getKey().trim(), entry.getValue().mutableCopy());
                }
            }
        }
        return copy;
    }

    public static boolean customDialectMapsEqual(@Nullable Map<String, CustomDialectConfig> a,
                                                 @Nullable Map<String, CustomDialectConfig> b) {
        if (a == b) {
            return true;
        }
        if (a == null || b == null || a.size() != b.size()) {
            return false;
        }
        for (Map.Entry<String, CustomDialectConfig> entry : a.entrySet()) {
            CustomDialectConfig other = b.get(entry.getKey());
            if (other == null) {
                return false;
            }
            CustomDialectConfig left = entry.getValue();
            if (!Objects.equals(left.getExtendsDialect(), other.getExtendsDialect())
                || !Objects.equals(left.getIdentifierQuote(), other.getIdentifierQuote())
                || !Objects.equals(left.getStringQuote(), other.getStringQuote())
                || !Objects.equals(left.getExtraKeywords(), other.getExtraKeywords())
                || !Objects.equals(left.getExtraFunctions(), other.getExtraFunctions())) {
                return false;
            }
        }
        return true;
    }

    /**
     * Recursively toggles component enablement while keeping {@link HelpTutorialButton} and
     * explicitly excluded subtrees (e.g. cascade warning banners with navigation links) interactive.
     */
    public static void setComponentTreeEnabled(@Nullable Component root,
                                               boolean enabled,
                                               @Nullable Component... skipSubtrees) {
        if (root == null || root instanceof HelpTutorialButton) {
            return;
        }
        if (skipSubtrees != null) {
            for (Component skip : skipSubtrees) {
                if (skip != null && root == skip) {
                    return;
                }
            }
        }
        root.setEnabled(enabled);
        if (root instanceof Container container) {
            for (Component child : container.getComponents()) {
                setComponentTreeEnabled(child, enabled, skipSubtrees);
            }
        }
    }

    /**
     * Navigates inside an open IntelliJ Settings dialog to another {@link Configurable} by ID.
     */
    public static boolean navigateToConfigurable(@NotNull Component anchor, @NotNull String configurableId) {
        if (ApplicationManager.getApplication() == null) {
            return false;
        }
        try {
            Settings settings = Settings.KEY.getData(DataManager.getInstance().getDataContext(anchor));
            if (settings == null) {
                return false;
            }
            Configurable target = settings.find(configurableId);
            if (target != null) {
                settings.select(target);
                return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /**
     * Standardized warning banner displayed at the top of child settings pages when disabled by
     * parent {@link DataSourceProviderMode}.
     */
    public static final class CascadeDisabledBanner {
        private final JPanel panel;
        private final JTextArea messageArea;
        private final ActionLink switchModeLink;

        public CascadeDisabledBanner(@NotNull Runnable onSwitchClick) {
            panel = new JPanel(new BorderLayout(JBUI.scale(8), 0));
            panel.setBackground(WARN_BANNER_BG);
            panel.setBorder(JBUI.Borders.compound(
                JBUI.Borders.customLine(JBColor.border()),
                JBUI.Borders.empty(6, 10)
            ));

            JBLabel iconLabel = new JBLabel(AllIcons.General.Warning);
            iconLabel.setVerticalAlignment(SwingConstants.TOP);
            panel.add(iconLabel, BorderLayout.WEST);

            messageArea = new JTextArea();
            messageArea.setLineWrap(true);
            messageArea.setWrapStyleWord(true);
            messageArea.setEditable(false);
            messageArea.setFocusable(false);
            messageArea.setOpaque(false);
            messageArea.setBorder(JBUI.Borders.empty());
            messageArea.setFont(JBUI.Fonts.smallFont());
            messageArea.setColumns(20);
            messageArea.setMinimumSize(new Dimension(0, 0));
            panel.add(messageArea, BorderLayout.CENTER);

            switchModeLink = new ActionLink("", (ActionListener) e -> onSwitchClick.run());
            switchModeLink.setFont(JBFont.label().asBold());
            panel.add(switchModeLink, BorderLayout.EAST);
            panel.setVisible(false);
        }

        public @NotNull JPanel getPanel() {
            return panel;
        }

        public void update(boolean visible, @NotNull String messageText, @NotNull String linkText) {
            messageArea.setText(messageText);
            switchModeLink.setText(linkText);
            panel.setVisible(visible);
        }
    }
}
