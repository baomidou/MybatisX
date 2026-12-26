package com.baomidou.plugin.idea.mybatisx.datasource.model;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * Controls the granularity at which MyBatisX binds DataSource and Database/Schema selections
 * for Mapper XML files:
 * <ul>
 *   <li>{@link #PROJECT}: Single DataSource &amp; Database shared across the entire project (default).</li>
 *   <li>{@link #XML_FILE}: Per Mapper XML file binding (falls back to {@link #PROJECT} when unset).</li>
 *   <li>{@link #TAG}: Per statement tag ({@code <select>}, {@code <insert>}, {@code <update>},
 *       {@code <delete>}) binding (falls back to {@link #XML_FILE} then {@link #PROJECT} when unset).</li>
 * </ul>
 */
public enum DataSourceBindingScope {

    PROJECT("dataSource.bindingScope.project"),
    XML_FILE("dataSource.bindingScope.xmlFile"),
    TAG("dataSource.bindingScope.tag");

    private final String bundleKey;

    DataSourceBindingScope(@NotNull String bundleKey) {
        this.bundleKey = bundleKey;
    }

    public @NotNull String getBundleKey() {
        return bundleKey;
    }

    public static @NotNull DataSourceBindingScope fromCode(@Nullable String code) {
        if (code == null || code.isBlank()) {
            return PROJECT;
        }
        try {
            return DataSourceBindingScope.valueOf(code.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return PROJECT;
        }
    }
}
