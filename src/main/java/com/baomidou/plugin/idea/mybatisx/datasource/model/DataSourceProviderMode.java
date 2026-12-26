package com.baomidou.plugin.idea.mybatisx.datasource.model;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * Controls which DataSource provider MyBatisX uses for Mapper XML validation, SQL execution,
 * and schema/column metadata resolution.
 * <ul>
 *   <li>{@link #DATAGRIP}: Use IntelliJ IDEA Ultimate / DataGrip Database Tools DataSources (default when plugin is installed).</li>
 *   <li>{@link #MYBATISX}: Use MyBatisX standalone DataSources (default in Community Edition / without DataGrip plugin).</li>
 *   <li>{@link #NONE}: Do not bind any DataSource (SQL syntax validation still works without DB metadata).</li>
 * </ul>
 */
public enum DataSourceProviderMode {

    DATAGRIP("dataSource.providerMode.datagrip"),
    MYBATISX("dataSource.providerMode.mybatisx"),
    NONE("dataSource.providerMode.none");

    private final String bundleKey;

    DataSourceProviderMode(@NotNull String bundleKey) {
        this.bundleKey = bundleKey;
    }

    public @NotNull String getBundleKey() {
        return bundleKey;
    }

    public static @Nullable DataSourceProviderMode fromCode(@Nullable String code) {
        if (code == null || code.isBlank()) {
            return null;
        }
        try {
            return DataSourceProviderMode.valueOf(code.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    public static @NotNull DataSourceProviderMode resolveEffective(@Nullable String configuredCode,
                                                                   boolean databasePluginAvailable) {
        DataSourceProviderMode explicit = fromCode(configuredCode);
        if (explicit != null) {
            if (explicit == DATAGRIP && !databasePluginAvailable) {
                return MYBATISX;
            }
            return explicit;
        }
        return databasePluginAvailable ? DATAGRIP : MYBATISX;
    }
}
