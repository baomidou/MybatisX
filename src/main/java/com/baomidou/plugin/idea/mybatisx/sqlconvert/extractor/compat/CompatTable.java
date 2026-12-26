package com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.compat;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * DataGrip-compatible {@code TABLE} / schema node stub exposed to extractor scripts.
 */
public class CompatTable {

    private final String name;
    private final @Nullable CompatTable parent;

    public CompatTable(@NotNull String name, @Nullable CompatTable parent) {
        this.name = name;
        this.parent = parent;
    }

    public @NotNull String getName() {
        return name;
    }

    public @NotNull String name() {
        return name;
    }

    public @Nullable CompatTable getParent() {
        return parent;
    }

    public @Nullable CompatTable parent() {
        return parent;
    }

    public @Nullable CompatTable getDasParent() {
        return parent;
    }

    public @NotNull String getComment() {
        return "";
    }

    public @NotNull Object getDasObject() {
        return this;
    }

    @Override
    public String toString() {
        return name;
    }
}
