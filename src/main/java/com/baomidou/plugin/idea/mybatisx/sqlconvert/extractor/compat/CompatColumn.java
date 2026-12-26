package com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.compat;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.ResultColumnMeta;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * DataGrip-compatible column object passed inside {@code COLUMNS} and {@code ALL_COLUMNS}.
 */
public class CompatColumn {

    private final ResultColumnMeta meta;
    private final int index;
    private final @Nullable CompatTable table;

    public CompatColumn(@NotNull ResultColumnMeta meta, int index, @Nullable CompatTable table) {
        this.meta = meta;
        this.index = index;
        this.table = table;
    }

    public int getIndex() {
        return index;
    }

    public int columnNumber() {
        return index;
    }

    public int getColumnNumber() {
        return index;
    }

    public int position() {
        return index + 1;
    }

    public int getPosition() {
        return index + 1;
    }

    public @NotNull String name() {
        return meta.name();
    }

    public @NotNull String getName() {
        return meta.name();
    }

    public @NotNull String dataType() {
        return meta.typeName();
    }

    public @NotNull String getDataType() {
        return meta.typeName();
    }

    public @NotNull String typeName() {
        return meta.typeName();
    }

    public @NotNull String getTypeName() {
        return meta.typeName();
    }

    public int type() {
        return meta.jdbcType();
    }

    public int getType() {
        return meta.jdbcType();
    }

    public int getJdbcType() {
        return meta.jdbcType();
    }

    public @NotNull String comment() {
        return "";
    }

    public @NotNull String getComment() {
        return "";
    }

    public @Nullable CompatTable getTable() {
        return table;
    }

    public @Nullable String getTableName() {
        return meta.tableName() != null ? meta.tableName() : (table != null ? table.getName() : null);
    }

    public boolean isComputed() {
        return meta.computed();
    }

    public boolean isGenerated() {
        return meta.generated();
    }

    public @NotNull ResultColumnMeta getMeta() {
        return meta;
    }

    @Override
    public String toString() {
        return meta.name();
    }
}
