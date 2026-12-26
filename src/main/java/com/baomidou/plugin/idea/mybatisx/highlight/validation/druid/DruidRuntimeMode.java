package com.baomidou.plugin.idea.mybatisx.highlight.validation.druid;

/**
 * Resolution mode for the Alibaba Druid SQL parser runtime used by SQL syntax validation,
 * schema validation, AST rules, and column origin lineage resolution.
 */
public enum DruidRuntimeMode {
    /**
     * Use the Druid JAR bundled inside the MybatisX plugin archive (zero configuration).
     * When {@link DruidRuntimeConfig#isAutoUseNewerProjectDruid()} is enabled, a strictly
     * newer Druid JAR found in the active project's dependencies overrides the bundled runtime.
     */
    BUNDLED,

    /**
     * Load a user-specified local {@code druid-*.jar} file.
     */
    LOCAL_JAR,

    /**
     * Load a Maven-downloaded {@code druid-<version>.jar} from the MybatisX cache directory
     * ({@code <IDE config>/extensions/mybatisx/druid/}).
     */
    DOWNLOADED
}
