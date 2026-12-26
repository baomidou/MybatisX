package com.baomidou.plugin.idea.mybatisx.injection;

import com.baomidou.plugin.idea.mybatisx.datasource.storage.MybatisXDataSourceState;
import com.baomidou.plugin.idea.mybatisx.highlight.SqlLanguageResolver;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManager;
import com.intellij.ui.EditorNotifications;
import org.intellij.plugins.intelliLang.Configuration;
import org.intellij.plugins.intelliLang.inject.config.BaseInjection;
import org.intellij.plugins.intelliLang.inject.config.InjectionPlace;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Detects, disables, and restores IntelliJ Ultimate's built-in IntelliLang XML SQL injection rules
 * targeting MyBatis / iBatis Mapper XML files ({@code xmlInjections.xml} from {@code javaee-persistence-impl}).
 * <p>
 * Keeps all IntelliLang type references inside a lazy inner helper so environments without
 * {@code org.intellij.intelliLang} (or Community Edition) continue to run safely.
 */
public final class IdeaBuiltInSqlInjectionManager {

    private static final Logger LOG = Logger.getInstance(IdeaBuiltInSqlInjectionManager.class);
    private static final String XML_INJECTOR_ID = "xml";

    private static final Set<String> KNOWN_MYBATIS_DISPLAY_NAMES = Set.of(
        "mybatis sql|select|insert|update|delete",
        "mybatis sql|select|insert|update|delete|statement",
        "ibatis mapped-statement"
    );

    private static final List<String> KNOWN_MYBATIS_DTD_MARKERS = List.of(
        "mybatis.org/dtd/mybatis-3-mapper.dtd",
        "ibatis.apache.org/dtd/ibatis-3-mapper.dtd",
        "ibatis.apache.org/dtd/sql-map-2.dtd",
        "ibatis.com/dtd/sql-map.dtd"
    );

    private static volatile Boolean cachedAvailable;
    private static final Object AUTO_DISABLE_LOCK = new Object();

    /**
     * Decision outcome for one-time startup migration of IDEA built-in MyBatis XML SQL injection rules.
     */
    public enum AutoDisableDecision {
        /** Do nothing and keep the migration flag unchanged (already migrated, unavailable, or no rules yet). */
        SKIP,
        /** Rules exist and are already disabled; record migration complete without modifying rules. */
        MARK_ONLY,
        /** Rules exist and at least one is enabled; disable them and record migration complete. */
        DISABLE_AND_MARK
    }

    private IdeaBuiltInSqlInjectionManager() {
    }

    /**
     * Pure predicate deciding whether an XML language injection rule targets MyBatis/iBatis Mapper SQL.
     */
    public static boolean isMybatisMapperSqlInjection(@Nullable String injectedLanguageId,
                                                      @Nullable String displayName,
                                                      @Nullable Collection<String> placeTexts) {
        if (injectedLanguageId == null || !"sql".equalsIgnoreCase(injectedLanguageId.trim())) {
            return false;
        }
        if (displayName != null) {
            String normalizedName = displayName.trim().toLowerCase(Locale.ROOT);
            if (KNOWN_MYBATIS_DISPLAY_NAMES.contains(normalizedName)) {
                return true;
            }
        }
        if (placeTexts != null) {
            for (String text : placeTexts) {
                if (text == null || text.isBlank()) {
                    continue;
                }
                String lower = text.toLowerCase(Locale.ROOT);
                for (String marker : KNOWN_MYBATIS_DTD_MARKERS) {
                    if (lower.contains(marker)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * Returns {@code true} when IntelliLang's {@link Configuration} service is present in this IDE.
     */
    public static boolean isAvailable() {
        if (ApplicationManager.getApplication() == null) {
            return false;
        }
        Boolean known = cachedAvailable;
        if (known != null) {
            return known;
        }
        boolean available;
        try {
            Class.forName("org.intellij.plugins.intelliLang.Configuration");
            available = IntelliLangAccess.isServicePresent();
        } catch (Throwable ignored) {
            available = false;
        }
        cachedAvailable = available;
        return available;
    }

    /**
     * Returns {@code true} if at least one built-in MyBatis/iBatis Mapper XML SQL injection rule is currently enabled.
     */
    public static boolean hasEnabledMybatisMapperSqlInjection(@Nullable Project project) {
        if (!isAvailable()) {
            return false;
        }
        try {
            return IntelliLangAccess.hasEnabledRules(project);
        } catch (Throwable ex) {
            LOG.debug("Failed to inspect built-in MyBatis SQL injection rules", ex);
            return false;
        }
    }

    /**
     * Returns {@code true} if matching built-in MyBatis/iBatis Mapper XML SQL injection rules exist
     * (whether enabled or disabled), so settings UI can offer a disable or restore button accurately.
     */
    public static boolean hasAnyMybatisMapperSqlInjectionRule(@Nullable Project project) {
        if (!isAvailable()) {
            return false;
        }
        try {
            return IntelliLangAccess.hasAnyRule(project);
        } catch (Throwable ex) {
            LOG.debug("Failed to enumerate built-in MyBatis SQL injection rules", ex);
            return false;
        }
    }

    /**
     * Returns {@code true} when built-in MyBatis/iBatis Mapper XML SQL injection rules are present
     * and all of them are currently disabled.
     */
    public static boolean areMybatisMapperSqlInjectionsDisabled(@Nullable Project project) {
        if (!isAvailable()) {
            return false;
        }
        try {
            return IntelliLangAccess.hasAnyRule(project) && !IntelliLangAccess.hasEnabledRules(project);
        } catch (Throwable ex) {
            LOG.debug("Failed to inspect disabled state of built-in MyBatis SQL injection rules", ex);
            return false;
        }
    }

    /**
     * Pure decision helper for one-time startup migration.
     * Marks migration complete once IntelliLang is available and matching rules exist;
     * disables rules only when at least one is still enabled.
     */
    public static @NotNull AutoDisableDecision decideOneTimeAutoDisable(boolean alreadyMigrated,
                                                                        boolean intelliLangAvailable,
                                                                        boolean hasAnyRule,
                                                                        boolean hasEnabledRule) {
        if (alreadyMigrated || !intelliLangAvailable || !hasAnyRule) {
            return AutoDisableDecision.SKIP;
        }
        return hasEnabledRule
            ? AutoDisableDecision.DISABLE_AND_MARK
            : AutoDisableDecision.MARK_ONLY;
    }

    /**
     * Runs a one-time automatic disable of IDEA's built-in MyBatis/iBatis XML SQL injection rules
     * for users upgrading from older versions. Once executed, manual re-enable in Settings is preserved.
     *
     * @return {@code true} if any injection rule was disabled by this invocation
     */
    public static boolean autoDisableOnceIfNeeded(@Nullable Project project) {
        if (ApplicationManager.getApplication() == null) {
            return false;
        }
        synchronized (AUTO_DISABLE_LOCK) {
            MybatisXDataSourceState state;
            try {
                state = MybatisXDataSourceState.getInstance();
            } catch (RuntimeException ignored) {
                return false;
            }
            if (state == null || state.isAutoDisabledIdeaSqlInjectionOnce()) {
                return false;
            }
            boolean available = isAvailable();
            boolean hasAny = available && hasAnyMybatisMapperSqlInjectionRule(project);
            boolean hasEnabled = hasAny && hasEnabledMybatisMapperSqlInjection(project);
            AutoDisableDecision decision = decideOneTimeAutoDisable(
                false,
                available,
                hasAny,
                hasEnabled
            );
            if (decision == AutoDisableDecision.SKIP) {
                return false;
            }
            state.setAutoDisabledIdeaSqlInjectionOnce(true);
            if (decision == AutoDisableDecision.DISABLE_AND_MARK) {
                boolean modified = setMybatisMapperSqlInjectionEnabled(project, false);
                if (modified) {
                    LOG.info("Auto-disabled IDEA built-in MyBatis/iBatis XML SQL injection rules once.");
                }
                return modified;
            }
            return false;
        }
    }

    /**
     * Enables or disables all IntelliLang built-in XML SQL injection rules targeting MyBatis/iBatis Mapper XML,
     * then reparses open editors and refreshes editor banners.
     *
     * @return {@code true} if at least one rule was modified
     */
    public static boolean setMybatisMapperSqlInjectionEnabled(@Nullable Project project, boolean enabled) {
        if (!isAvailable()) {
            return false;
        }
        boolean modified;
        try {
            modified = IntelliLangAccess.setRulesEnabled(project, enabled);
        } catch (Throwable ex) {
            LOG.warn("Failed to update built-in MyBatis SQL injection rules to enabled=" + enabled, ex);
            return false;
        }
        SqlLanguageResolver.invalidateAndRefreshEditors(true);
        notifyOpenProjects(project);
        return modified;
    }

    private static void notifyOpenProjects(@Nullable Project preferredProject) {
        if (ApplicationManager.getApplication() == null) {
            return;
        }
        Runnable task = () -> {
            if (preferredProject != null && !preferredProject.isDisposed()) {
                EditorNotifications.getInstance(preferredProject).updateAllNotifications();
            }
            for (Project open : ProjectManager.getInstance().getOpenProjects()) {
                if (!open.isDisposed() && open != preferredProject) {
                    EditorNotifications.getInstance(open).updateAllNotifications();
                }
            }
        };
        if (ApplicationManager.getApplication().isDispatchThread()) {
            task.run();
        } else {
            ApplicationManager.getApplication().invokeLater(task);
        }
    }

    private static final class IntelliLangAccess {

        private IntelliLangAccess() {
        }

        static boolean isServicePresent() {
            return Configuration.getInstance() != null;
        }

        static boolean hasAnyRule(@Nullable Project project) {
            for (Configuration cfg : collectConfigurations(project)) {
                List<BaseInjection> xmlInjections = cfg.getInjections(XML_INJECTOR_ID);
                if (xmlInjections == null) {
                    continue;
                }
                for (BaseInjection injection : xmlInjections) {
                    if (injection != null && matches(injection)) {
                        return true;
                    }
                }
            }
            return false;
        }

        static boolean hasEnabledRules(@Nullable Project project) {
            for (Configuration cfg : collectConfigurations(project)) {
                List<BaseInjection> xmlInjections = cfg.getInjections(XML_INJECTOR_ID);
                if (xmlInjections == null) {
                    continue;
                }
                for (BaseInjection injection : xmlInjections) {
                    if (injection != null && matches(injection) && hasAnyEnabledPlace(injection)) {
                        return true;
                    }
                }
            }
            return false;
        }

        static boolean setRulesEnabled(@Nullable Project project, boolean enabled) {
            boolean anyModified = false;
            for (Configuration cfg : collectConfigurations(project)) {
                List<BaseInjection> xmlInjections = cfg.getInjections(XML_INJECTOR_ID);
                if (xmlInjections == null || xmlInjections.isEmpty()) {
                    continue;
                }
                List<BaseInjection> toRemove = new ArrayList<>();
                List<BaseInjection> toAdd = new ArrayList<>();
                for (BaseInjection injection : new ArrayList<>(xmlInjections)) {
                    if (injection == null || !matches(injection)) {
                        continue;
                    }
                    InjectionPlace[] places = injection.getInjectionPlaces();
                    if (places == null || places.length == 0) {
                        continue;
                    }
                    boolean needsChange = false;
                    InjectionPlace[] updatedPlaces = new InjectionPlace[places.length];
                    for (int i = 0; i < places.length; i++) {
                        InjectionPlace place = places[i];
                        if (place != null && place.isEnabled() != enabled) {
                            updatedPlaces[i] = place.enabled(enabled);
                            needsChange = true;
                        } else {
                            updatedPlaces[i] = place;
                        }
                    }
                    if (!needsChange) {
                        continue;
                    }
                    BaseInjection copy = injection.copy();
                    copy.setInjectionPlaces(updatedPlaces);
                    toRemove.add(injection);
                    toAdd.add(copy);
                }
                if (!toRemove.isEmpty()) {
                    anyModified |= cfg.replaceInjections(toAdd, toRemove, false);
                }
            }
            return anyModified;
        }

        private static @NotNull Set<Configuration> collectConfigurations(@Nullable Project project) {
            Set<Configuration> configs = new LinkedHashSet<>();
            Configuration app = Configuration.getInstance();
            if (app != null) {
                configs.add(app);
            }
            if (project != null && !project.isDisposed()) {
                try {
                    Configuration proj = Configuration.getProjectInstance(project);
                    if (proj != null) {
                        configs.add(proj);
                    }
                } catch (Throwable ignored) {
                }
            }
            return configs;
        }

        private static boolean matches(@NotNull BaseInjection injection) {
            InjectionPlace[] places = injection.getInjectionPlaces();
            List<String> texts = new ArrayList<>(places == null ? 0 : places.length);
            if (places != null) {
                for (InjectionPlace place : places) {
                    if (place != null && place.getText() != null) {
                        texts.add(place.getText());
                    }
                }
            }
            return isMybatisMapperSqlInjection(injection.getInjectedLanguageId(), injection.getDisplayName(), texts);
        }

        private static boolean hasAnyEnabledPlace(@NotNull BaseInjection injection) {
            InjectionPlace[] places = injection.getInjectionPlaces();
            if (places == null || places.length == 0) {
                return false;
            }
            for (InjectionPlace place : places) {
                if (place != null && place.isEnabled()) {
                    return true;
                }
            }
            return false;
        }
    }
}
