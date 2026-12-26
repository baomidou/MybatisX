package com.baomidou.plugin.idea.mybatisx.highlight.validation.druid;

import com.intellij.openapi.components.PersistentStateComponent;
import com.intellij.openapi.components.RoamingType;
import com.intellij.openapi.components.State;
import com.intellij.openapi.components.Storage;
import com.intellij.openapi.components.StoragePathMacros;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Project-level override for Druid parser runtime configuration.
 * Stored in {@code .idea/workspace.xml} ({@link StoragePathMacros#WORKSPACE_FILE}) so local
 * machine JAR paths never pollute shared VCS project settings.
 */
@State(
    name = "MybatisXProjectDruidSettings",
    storages = @Storage(value = StoragePathMacros.WORKSPACE_FILE, roamingType = RoamingType.DISABLED)
)
public final class ProjectDruidSettingsService
    implements PersistentStateComponent<ProjectDruidSettingsService.State> {

    public static final class State {
        public boolean overrideGlobal = false;
        public DruidRuntimeConfig runtime = new DruidRuntimeConfig();
    }

    private State state = new State();

    public static @Nullable ProjectDruidSettingsService getInstance(@Nullable Project project) {
        if (project == null || project.isDisposed()) {
            return null;
        }
        try {
            return project.getService(ProjectDruidSettingsService.class);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    public boolean isOverrideGlobal() {
        return state.overrideGlobal;
    }

    public void setOverrideGlobal(boolean overrideGlobal) {
        state.overrideGlobal = overrideGlobal;
    }

    public @NotNull DruidRuntimeConfig getRuntimeConfigCopy() {
        return state.runtime == null ? new DruidRuntimeConfig() : state.runtime.copy();
    }

    public void setRuntimeConfig(@Nullable DruidRuntimeConfig config) {
        state.runtime = config == null ? new DruidRuntimeConfig() : config.copy();
    }

    public void update(boolean overrideGlobal, @Nullable DruidRuntimeConfig config) {
        state.overrideGlobal = overrideGlobal;
        state.runtime = config == null ? new DruidRuntimeConfig() : config.copy();
    }

    @Override
    public @NotNull State getState() {
        return state;
    }

    @Override
    public void loadState(@NotNull State loaded) {
        State next = new State();
        if (loaded != null) {
            next.overrideGlobal = loaded.overrideGlobal;
            next.runtime = loaded.runtime == null ? new DruidRuntimeConfig() : loaded.runtime.copy();
        }
        this.state = next;
    }
}
