package com.baomidou.plugin.idea.mybatisx.highlight.validation.druid;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.Serializable;
import java.util.Objects;

/**
 * Serializable configuration describing which Druid runtime JAR should be used.
 * Reused at both application scope ({@code MybatisXSettings}) and optional project-level
 * override scope ({@code ProjectDruidSettingsService}).
 * <p>
 * Pure Java bean compatible with IntelliJ {@code XmlSerializerUtil}.
 */
public class DruidRuntimeConfig implements Serializable {

    private String mode = DruidRuntimeMode.BUNDLED.name();
    private String localJarPath = "";
    private String downloadedVersion = "";
    private boolean autoUseNewerProjectDruid = false;

    public DruidRuntimeConfig() {
    }

    public DruidRuntimeConfig(@NotNull DruidRuntimeMode mode,
                              @Nullable String localJarPath,
                              @Nullable String downloadedVersion,
                              boolean autoUseNewerProjectDruid) {
        this.mode = mode.name();
        this.localJarPath = trim(localJarPath);
        this.downloadedVersion = trim(downloadedVersion);
        this.autoUseNewerProjectDruid = autoUseNewerProjectDruid;
    }

    public String getMode() {
        return mode;
    }

    public void setMode(@Nullable String mode) {
        this.mode = trim(mode).isEmpty() ? DruidRuntimeMode.BUNDLED.name() : trim(mode);
    }

    public @NotNull DruidRuntimeMode resolveMode() {
        String raw = trim(mode);
        if (raw.isEmpty()) {
            return DruidRuntimeMode.BUNDLED;
        }
        try {
            return DruidRuntimeMode.valueOf(raw);
        } catch (IllegalArgumentException ignored) {
            return DruidRuntimeMode.BUNDLED;
        }
    }

    public void setModeOption(@Nullable DruidRuntimeMode option) {
        this.mode = (option == null ? DruidRuntimeMode.BUNDLED : option).name();
    }

    public String getLocalJarPath() {
        return localJarPath == null ? "" : localJarPath;
    }

    public void setLocalJarPath(@Nullable String localJarPath) {
        this.localJarPath = trim(localJarPath);
    }

    public String getDownloadedVersion() {
        return downloadedVersion == null ? "" : downloadedVersion;
    }

    public void setDownloadedVersion(@Nullable String downloadedVersion) {
        this.downloadedVersion = trim(downloadedVersion);
    }

    public boolean isAutoUseNewerProjectDruid() {
        return autoUseNewerProjectDruid;
    }

    public void setAutoUseNewerProjectDruid(boolean autoUseNewerProjectDruid) {
        this.autoUseNewerProjectDruid = autoUseNewerProjectDruid;
    }

    public @NotNull DruidRuntimeConfig copy() {
        return new DruidRuntimeConfig(
            resolveMode(),
            getLocalJarPath(),
            getDownloadedVersion(),
            isAutoUseNewerProjectDruid()
        );
    }

    public @NotNull DruidRuntimeConfig normalized() {
        return copy();
    }

    public boolean isDefault() {
        return resolveMode() == DruidRuntimeMode.BUNDLED
            && getLocalJarPath().isEmpty()
            && getDownloadedVersion().isEmpty()
            && !isAutoUseNewerProjectDruid();
    }

    private static @NotNull String trim(@Nullable String raw) {
        return raw == null ? "" : raw.trim();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof DruidRuntimeConfig that)) {
            return false;
        }
        return autoUseNewerProjectDruid == that.autoUseNewerProjectDruid
            && resolveMode() == that.resolveMode()
            && Objects.equals(getLocalJarPath(), that.getLocalJarPath())
            && Objects.equals(getDownloadedVersion(), that.getDownloadedVersion());
    }

    @Override
    public int hashCode() {
        return Objects.hash(resolveMode(), getLocalJarPath(), getDownloadedVersion(), autoUseNewerProjectDruid);
    }

    @Override
    public String toString() {
        return "DruidRuntimeConfig{mode=" + resolveMode()
            + ", localJarPath='" + getLocalJarPath()
            + "', downloadedVersion='" + getDownloadedVersion()
            + "', autoUseNewerProjectDruid=" + autoUseNewerProjectDruid + '}';
    }
}
