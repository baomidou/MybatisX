package com.baomidou.plugin.idea.mybatisx.datasource.model;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.Serializable;
import java.util.Objects;

/**
 * Single JDBC URL parameter entry (key / value / enabled flag).
 * Serializable as a plain JavaBean for IntelliJ {@code XmlSerializer}.
 */
public class UrlParamEntry implements Serializable {

    private String key = "";
    private String value = "";
    private boolean enabled = true;

    public UrlParamEntry() {
    }

    public UrlParamEntry(@Nullable String key, @Nullable String value, boolean enabled) {
        this.key = key == null ? "" : key.trim();
        this.value = value == null ? "" : value.trim();
        this.enabled = enabled;
    }

    public @NotNull String getKey() {
        return key == null ? "" : key;
    }

    public void setKey(@Nullable String key) {
        this.key = key == null ? "" : key.trim();
    }

    public @NotNull String getValue() {
        return value == null ? "" : value;
    }

    public void setValue(@Nullable String value) {
        this.value = value == null ? "" : value.trim();
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public @NotNull UrlParamEntry copy() {
        return new UrlParamEntry(getKey(), getValue(), enabled);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof UrlParamEntry that)) return false;
        return enabled == that.enabled
            && Objects.equals(getKey(), that.getKey())
            && Objects.equals(getValue(), that.getValue());
    }

    @Override
    public int hashCode() {
        return Objects.hash(getKey(), getValue(), enabled);
    }

    @Override
    public String toString() {
        String displayVal = SecretMasker.isSensitiveParamKey(getKey())
            ? SecretMasker.MASK
            : getValue();
        return getKey() + "=" + displayVal + (enabled ? "" : " (disabled)");
    }
}
