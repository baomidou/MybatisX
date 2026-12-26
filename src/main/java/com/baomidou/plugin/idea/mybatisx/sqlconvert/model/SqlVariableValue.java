package com.baomidou.plugin.idea.mybatisx.sqlconvert.model;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * User-editable runtime input for a single SQL variable.
 * When {@link #enabled} is {@code false}, the variable evaluates as {@code null}
 * (so {@code <if test="x != null">} branches are omitted while preserving the typed draft text).
 */
public final class SqlVariableValue {
    private boolean enabled;
    private SqlVariableType type;
    private String rawText;

    public SqlVariableValue(boolean enabled, @NotNull SqlVariableType type, @Nullable String rawText) {
        this.enabled = enabled;
        this.type = Objects.requireNonNull(type, "type");
        this.rawText = rawText == null ? "" : rawText;
    }

    public static SqlVariableValue of(boolean enabled, @NotNull SqlVariableType type, @Nullable String rawText) {
        return new SqlVariableValue(enabled, type, rawText);
    }

    public static SqlVariableValue enabled(@NotNull SqlVariableType type, @Nullable String rawText) {
        return new SqlVariableValue(true, type, rawText);
    }

    public static SqlVariableValue disabled(@NotNull SqlVariableType type, @Nullable String rawText) {
        return new SqlVariableValue(false, type, rawText);
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public @NotNull SqlVariableType getType() {
        return type;
    }

    public void setType(@NotNull SqlVariableType type) {
        this.type = Objects.requireNonNull(type, "type");
    }

    public @NotNull String getRawText() {
        return rawText;
    }

    public void setRawText(@Nullable String rawText) {
        this.rawText = rawText == null ? "" : rawText;
    }

    public @NotNull SqlVariableValue copy() {
        return new SqlVariableValue(enabled, type, rawText);
    }
}
