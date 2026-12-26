package com.baomidou.plugin.idea.mybatisx.injection;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.startup.StartupActivity;
import org.jetbrains.annotations.NotNull;

/**
 * One-time startup migration that disables IntelliJ Ultimate's built-in MyBatis/iBatis XML SQL
 * injection rules so MyBatisX can manage highlighting, completion, and validation without false
 * "Cannot resolve table" errors. Runs at most once per IDE config; users can restore anytime in Settings.
 */
public final class IdeaBuiltInSqlInjectionAutoDisableActivity implements StartupActivity.DumbAware {

    @Override
    public void runActivity(@NotNull Project project) {
        if (project.isDisposed() || !IdeaBuiltInSqlInjectionManager.isAvailable()) {
            return;
        }
        ApplicationManager.getApplication().invokeLater(() -> {
            if (!project.isDisposed()) {
                IdeaBuiltInSqlInjectionManager.autoDisableOnceIfNeeded(project);
            }
        }, project.getDisposed());
    }
}
