package com.baomidou.plugin.idea.mybatisx.sqlconvert.db;

import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Marker service interface for the optional IntelliJ IDEA Ultimate {@code com.intellij.database}
 * bridge implementation ({@code DatabasePluginSqlExecutionBridge}), registered exclusively in
 * {@code META-INF/database.xml}.
 * <p>
 * IMPORTANT: Contains ZERO {@code com.intellij.database.*} imports so Community Edition runs
 * cleanly without {@link NoClassDefFoundError}.
 */
public interface IdeDatabaseSqlExecutionBridge extends SqlExecutionBridge {

    static @Nullable IdeDatabaseSqlExecutionBridge getInstance(@NotNull Project project) {
        if (project.isDisposed()) {
            return null;
        }
        try {
            return project.getService(IdeDatabaseSqlExecutionBridge.class);
        } catch (LinkageError | RuntimeException ignored) {
            return null;
        }
    }
}
