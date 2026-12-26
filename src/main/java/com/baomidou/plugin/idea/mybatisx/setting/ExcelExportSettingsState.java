package com.baomidou.plugin.idea.mybatisx.setting;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.Serializable;
import java.util.Objects;

/**
 * Persistent global plugin settings for Excel ({@code .xlsx}) export in {@link MybatisXSettings}.
 */
public class ExcelExportSettingsState implements Serializable {

    private @Nullable String headerMode;
    private @Nullable String defaultScope;

    public ExcelExportSettingsState() {
    }

    public @Nullable String getHeaderMode() {
        return headerMode;
    }

    public void setHeaderMode(@Nullable String headerMode) {
        this.headerMode = headerMode;
    }

    public @NotNull ExcelExportHeaderMode resolveHeaderMode() {
        return ExcelExportHeaderMode.fromCode(headerMode);
    }

    public void setHeaderModeOption(@Nullable ExcelExportHeaderMode mode) {
        this.headerMode = (mode == null ? ExcelExportHeaderMode.ORIGINAL_NAME : mode).name();
    }

    public @Nullable String getDefaultScope() {
        return defaultScope;
    }

    public void setDefaultScope(@Nullable String defaultScope) {
        this.defaultScope = defaultScope;
    }

    public @NotNull ExcelExportDefaultScope resolveDefaultScope() {
        return ExcelExportDefaultScope.fromCode(defaultScope);
    }

    public void setDefaultScopeOption(@Nullable ExcelExportDefaultScope scope) {
        this.defaultScope = (scope == null ? ExcelExportDefaultScope.ALL : scope).name();
    }

    public @NotNull ExcelExportSettingsState copy() {
        ExcelExportSettingsState copy = new ExcelExportSettingsState();
        copy.headerMode = this.headerMode;
        copy.defaultScope = this.defaultScope;
        return copy;
    }

    public @NotNull ExcelExportSettingsState normalized() {
        ExcelExportSettingsState copy = new ExcelExportSettingsState();
        copy.headerMode = resolveHeaderMode().name();
        copy.defaultScope = resolveDefaultScope().name();
        return copy;
    }

    public @NotNull ExcelExportSettingsState withDefaultScope(@NotNull ExcelExportDefaultScope scope) {
        ExcelExportSettingsState copy = normalized();
        copy.setDefaultScopeOption(scope);
        return copy;
    }

    public @NotNull ExcelExportSettingsState withHeaderMode(@NotNull ExcelExportHeaderMode mode) {
        ExcelExportSettingsState copy = normalized();
        copy.setHeaderModeOption(mode);
        return copy;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof ExcelExportSettingsState that)) return false;
        return Objects.equals(headerMode, that.headerMode)
            && Objects.equals(defaultScope, that.defaultScope);
    }

    @Override
    public int hashCode() {
        return Objects.hash(headerMode, defaultScope);
    }
}
