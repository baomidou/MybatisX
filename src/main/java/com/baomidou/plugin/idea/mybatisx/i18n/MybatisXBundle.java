package com.baomidou.plugin.idea.mybatisx.i18n;

import com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings;
import com.baomidou.plugin.idea.mybatisx.setting.PluginLanguage;
import com.intellij.DynamicBundle;
import com.intellij.openapi.application.Application;
import com.intellij.openapi.application.ApplicationManager;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.text.MessageFormat;
import java.util.Locale;
import java.util.MissingResourceException;
import java.util.ResourceBundle;

/**
 * Internationalization resource bundle for MyBatisX settings, buttons, and actions.
 * <p>
 * Defaults to following the IntelliJ IDE UI language ({@link DynamicBundle#getLocale()}),
 * and can be overridden via the MyBatisX main settings language dropdown (English or Simplified Chinese).
 */
public final class MybatisXBundle {
    public static final String BUNDLE_NAME = "messages.MybatisXBundle";

    private static final ResourceBundle.Control NO_FALLBACK_CONTROL =
        ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES);

    private static volatile ResourceBundle englishBundle;
    private static volatile ResourceBundle chineseBundle;

    private MybatisXBundle() {
    }

    /**
     * Resolves a localized message using the currently configured MyBatisX language (or IDE language by default).
     */
    @NotNull
    public static String message(@NotNull String key, Object... params) {
        return message(resolveEffectiveLanguage(getConfiguredLanguage()), key, params);
    }

    /**
     * Resolves a localized message for a specific {@link PluginLanguage} selection.
     * When {@link PluginLanguage#FOLLOW_IDE} is passed, it resolves against the active IDE locale.
     */
    @NotNull
    public static String message(@Nullable PluginLanguage language, @NotNull String key, Object... params) {
        PluginLanguage effective = resolveEffectiveLanguage(language);
        ResourceBundle bundle = getBundle(effective);
        String pattern;
        try {
            pattern = bundle.getString(key);
        } catch (MissingResourceException ex) {
            ResourceBundle fallback = getBundle(PluginLanguage.ENGLISH);
            try {
                pattern = fallback.getString(key);
            } catch (MissingResourceException ignored) {
                return key;
            }
        }
        if (params == null || params.length == 0) {
            return pattern;
        }
        return MessageFormat.format(pattern, params);
    }

    /**
     * Returns the configured language preference from {@link MybatisXSettings}, or {@link PluginLanguage#FOLLOW_IDE}
     * if the IntelliJ Application container is unavailable (e.g., standalone unit tests).
     */
    @NotNull
    public static PluginLanguage getConfiguredLanguage() {
        try {
            Application application = ApplicationManager.getApplication();
            if (application != null) {
                return MybatisXSettings.getInstance().getLanguageOption();
            }
        } catch (Throwable ignored) {
        }
        return PluginLanguage.FOLLOW_IDE;
    }

    /**
     * Resolves {@link PluginLanguage#FOLLOW_IDE} to either {@link PluginLanguage#CHINESE} or {@link PluginLanguage#ENGLISH}
     * based on the editor's UI locale.
     */
    @NotNull
    public static PluginLanguage resolveEffectiveLanguage(@Nullable PluginLanguage preferred) {
        PluginLanguage candidate = preferred == null ? PluginLanguage.FOLLOW_IDE : preferred;
        if (candidate == PluginLanguage.ENGLISH || candidate == PluginLanguage.CHINESE) {
            return candidate;
        }
        return resolveFromLocale(getIdeLocale());
    }

    @NotNull
    public static PluginLanguage resolveFromLocale(@Nullable Locale locale) {
        if (locale != null && "zh".equalsIgnoreCase(locale.getLanguage())) {
            return PluginLanguage.CHINESE;
        }
        return PluginLanguage.ENGLISH;
    }

    @NotNull
    public static Locale toResourceLocale(@Nullable PluginLanguage language) {
        return resolveEffectiveLanguage(language) == PluginLanguage.CHINESE
            ? Locale.SIMPLIFIED_CHINESE
            : Locale.ROOT;
    }

    @NotNull
    public static Locale getIdeLocale() {
        try {
            Locale locale = DynamicBundle.getLocale();
            if (locale != null) {
                return locale;
            }
        } catch (Throwable ignored) {
        }
        return Locale.getDefault();
    }

    @NotNull
    private static ResourceBundle getBundle(@NotNull PluginLanguage effective) {
        if (effective == PluginLanguage.CHINESE) {
            ResourceBundle cached = chineseBundle;
            if (cached == null) {
                cached = ResourceBundle.getBundle(
                    BUNDLE_NAME,
                    Locale.SIMPLIFIED_CHINESE,
                    MybatisXBundle.class.getClassLoader(),
                    NO_FALLBACK_CONTROL
                );
                chineseBundle = cached;
            }
            return cached;
        }
        ResourceBundle cached = englishBundle;
        if (cached == null) {
            cached = ResourceBundle.getBundle(
                BUNDLE_NAME,
                Locale.ROOT,
                MybatisXBundle.class.getClassLoader(),
                NO_FALLBACK_CONTROL
            );
            englishBundle = cached;
        }
        return cached;
    }
}
