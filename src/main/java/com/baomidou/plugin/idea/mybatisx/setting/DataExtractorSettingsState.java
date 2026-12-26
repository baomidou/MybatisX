package com.baomidou.plugin.idea.mybatisx.setting;

import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.CsvFormatSpec;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.extractor.ExtractorConfigMode;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Persistent global settings for query result data extractors stored inside {@link MybatisXSettings}
 * ({@code $APP_CONFIG$/mybatisx.xml}).
 * <p>
 * When the IntelliJ Database plugin is installed, {@link MybatisXSettings} keeps this object {@code null}
 * by default so MybatisX does not initialize redundant extractor settings under
 * {@link ExtractorConfigMode#SHARED_DATAGRIP}.
 */
public class DataExtractorSettingsState implements Serializable {

    private @Nullable String configMode;
    private @Nullable String activeExtractorId;
    private @Nullable String updateKeyToken;
    private @Nullable Boolean skipComputedColumns;
    private @Nullable Boolean skipGeneratedColumns;
    private @Nullable String groovyRuntimePath;
    private @Nullable String customScriptDir;
    private @Nullable List<CsvFormatSpec> csvFormats;

    public DataExtractorSettingsState() {
    }

    public @Nullable String getConfigMode() {
        return configMode;
    }

    public void setConfigMode(@Nullable String configMode) {
        this.configMode = configMode;
    }

    public @NotNull ExtractorConfigMode resolveConfigMode(boolean databasePluginAvailable) {
        ExtractorConfigMode fallback = databasePluginAvailable
            ? ExtractorConfigMode.SHARED_DATAGRIP
            : ExtractorConfigMode.MYBATISX_STANDALONE;
        return ExtractorConfigMode.fromCode(configMode, fallback);
    }

    public @Nullable String getActiveExtractorId() {
        return activeExtractorId;
    }

    public void setActiveExtractorId(@Nullable String activeExtractorId) {
        this.activeExtractorId = activeExtractorId;
    }

    public @Nullable String getUpdateKeyToken() {
        return updateKeyToken;
    }

    public void setUpdateKeyToken(@Nullable String updateKeyToken) {
        this.updateKeyToken = (updateKeyToken == null || updateKeyToken.isBlank()) ? null : updateKeyToken.trim();
    }

    public @Nullable Boolean getSkipComputedColumns() {
        return skipComputedColumns;
    }

    public void setSkipComputedColumns(@Nullable Boolean skipComputedColumns) {
        this.skipComputedColumns = skipComputedColumns;
    }

    public boolean isSkipComputedColumnsEnabled() {
        return Boolean.TRUE.equals(skipComputedColumns);
    }

    public @Nullable Boolean getSkipGeneratedColumns() {
        return skipGeneratedColumns;
    }

    public void setSkipGeneratedColumns(@Nullable Boolean skipGeneratedColumns) {
        this.skipGeneratedColumns = skipGeneratedColumns;
    }

    public boolean isSkipGeneratedColumnsEnabled() {
        return Boolean.TRUE.equals(skipGeneratedColumns);
    }

    public @Nullable String getGroovyRuntimePath() {
        return groovyRuntimePath;
    }

    public void setGroovyRuntimePath(@Nullable String groovyRuntimePath) {
        this.groovyRuntimePath = (groovyRuntimePath == null || groovyRuntimePath.isBlank()) ? null : groovyRuntimePath.trim();
    }

    public @Nullable String getCustomScriptDir() {
        return customScriptDir;
    }

    public void setCustomScriptDir(@Nullable String customScriptDir) {
        this.customScriptDir = (customScriptDir == null || customScriptDir.isBlank()) ? null : customScriptDir.trim();
    }

    public @Nullable List<CsvFormatSpec> getCsvFormats() {
        return csvFormats;
    }

    public void setCsvFormats(@Nullable List<CsvFormatSpec> csvFormats) {
        if (csvFormats == null) {
            this.csvFormats = null;
            return;
        }
        List<CsvFormatSpec> copy = new ArrayList<>(csvFormats.size());
        for (CsvFormatSpec spec : csvFormats) {
            if (spec != null) {
                copy.add(spec.copy());
            }
        }
        this.csvFormats = copy;
    }

    public @NotNull DataExtractorSettingsState copy() {
        DataExtractorSettingsState copy = new DataExtractorSettingsState();
        copy.configMode = this.configMode;
        copy.activeExtractorId = this.activeExtractorId;
        copy.updateKeyToken = this.updateKeyToken;
        copy.skipComputedColumns = this.skipComputedColumns;
        copy.skipGeneratedColumns = this.skipGeneratedColumns;
        copy.groovyRuntimePath = this.groovyRuntimePath;
        copy.customScriptDir = this.customScriptDir;
        copy.setCsvFormats(this.csvFormats);
        return copy;
    }

    public @NotNull DataExtractorSettingsState normalized(boolean databasePluginAvailable) {
        DataExtractorSettingsState copy = copy();
        copy.configMode = copy.resolveConfigMode(databasePluginAvailable).name();
        if (copy.groovyRuntimePath != null && copy.groovyRuntimePath.isBlank()) {
            copy.groovyRuntimePath = null;
        }
        if (copy.customScriptDir != null && copy.customScriptDir.isBlank()) {
            copy.customScriptDir = null;
        }
        return copy;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof DataExtractorSettingsState that)) return false;
        return Objects.equals(configMode, that.configMode)
            && Objects.equals(activeExtractorId, that.activeExtractorId)
            && Objects.equals(updateKeyToken, that.updateKeyToken)
            && Objects.equals(skipComputedColumns, that.skipComputedColumns)
            && Objects.equals(skipGeneratedColumns, that.skipGeneratedColumns)
            && Objects.equals(groovyRuntimePath, that.groovyRuntimePath)
            && Objects.equals(customScriptDir, that.customScriptDir)
            && Objects.equals(csvFormats, that.csvFormats);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
            configMode, activeExtractorId, updateKeyToken, skipComputedColumns, skipGeneratedColumns,
            groovyRuntimePath, customScriptDir, csvFormats
        );
    }
}
