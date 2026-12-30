package com.baomidou.plugin.idea.mybatisx.sqlconvert.sample;

import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Ordering preference when sampling recent real values from database tables.
 */
public enum RecentSortMode {
    UPDATE_TIME(
        "sqlConvert.sample.sort.updateTime",
        List.of(
            "update_time", "updated_at", "gmt_modified", "modify_time",
            "modified_time", "last_update_time", "updated_time", "update_date", "utime"
        )
    ),
    CREATE_TIME(
        "sqlConvert.sample.sort.createTime",
        List.of(
            "create_time", "created_at", "gmt_create", "created_time",
            "create_date", "gmt_created", "add_time", "ctime"
        )
    ),
    PRIMARY_KEY(
        "sqlConvert.sample.sort.primaryKey",
        List.of("id")
    );

    private final String bundleKey;
    private final List<String> preferredColumns;

    RecentSortMode(@NotNull String bundleKey, @NotNull List<String> preferredColumns) {
        this.bundleKey = bundleKey;
        this.preferredColumns = preferredColumns;
    }

    public @NotNull String getBundleKey() {
        return bundleKey;
    }

    public @NotNull List<String> getPreferredColumns() {
        return preferredColumns;
    }
}
