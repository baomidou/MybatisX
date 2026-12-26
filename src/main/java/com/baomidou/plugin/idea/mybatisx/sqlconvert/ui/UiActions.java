package com.baomidou.plugin.idea.mybatisx.sqlconvert.ui;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.DumbAwareToggleAction;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.Icon;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Small EDT-bound action helpers so Swing panels can build platform popups (ListPopup / ActionPopupMenu)
 * instead of raw {@code JPopupMenu} items.
 */
final class UiActions {

    private static final BooleanSupplier ALWAYS = () -> true;

    private UiActions() {
    }

    static @NotNull DumbAwareAction action(@NotNull String text, @Nullable Icon icon, @NotNull Runnable onPerform) {
        return action(text, icon, ALWAYS, null, onPerform);
    }

    static @NotNull DumbAwareAction action(@NotNull String text,
                                           @Nullable Icon icon,
                                           @NotNull BooleanSupplier enabled,
                                           @Nullable Supplier<String> description,
                                           @NotNull Runnable onPerform) {
        return new DumbAwareAction(text, null, icon) {
            @Override
            public void update(@NotNull AnActionEvent e) {
                e.getPresentation().setEnabled(enabled.getAsBoolean());
                if (description != null) {
                    e.getPresentation().setDescription(description.get());
                }
            }

            @Override
            public void actionPerformed(@NotNull AnActionEvent e) {
                onPerform.run();
            }

            @Override
            public @NotNull ActionUpdateThread getActionUpdateThread() {
                return ActionUpdateThread.EDT;
            }
        };
    }

    static @NotNull DumbAwareToggleAction toggle(@NotNull String text,
                                                 @NotNull BooleanSupplier selected,
                                                 @NotNull BooleanSupplier enabled,
                                                 @Nullable Supplier<String> description,
                                                 @NotNull Consumer<Boolean> onToggle) {
        return new DumbAwareToggleAction(text) {
            @Override
            public boolean isSelected(@NotNull AnActionEvent e) {
                return selected.getAsBoolean();
            }

            @Override
            public void setSelected(@NotNull AnActionEvent e, boolean state) {
                onToggle.accept(state);
            }

            @Override
            public void update(@NotNull AnActionEvent e) {
                super.update(e);
                e.getPresentation().setEnabled(enabled.getAsBoolean());
                if (description != null) {
                    e.getPresentation().setDescription(description.get());
                }
            }

            @Override
            public @NotNull ActionUpdateThread getActionUpdateThread() {
                return ActionUpdateThread.EDT;
            }
        };
    }

    static @NotNull BooleanSupplier always() {
        return ALWAYS;
    }
}
