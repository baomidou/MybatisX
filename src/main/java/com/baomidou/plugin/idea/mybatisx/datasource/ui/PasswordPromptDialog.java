package com.baomidou.plugin.idea.mybatisx.datasource.ui;

import com.baomidou.plugin.idea.mybatisx.datasource.storage.DataSourceSecretStore.SecretKind;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBPasswordField;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;
import javax.swing.JPanel;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Compact modal dialog that securely prompts the user for a database, SSH, or proxy secret
 * when {@code PasswordStoragePolicy.NEVER} is active or no stored secret exists.
 */
public final class PasswordPromptDialog extends DialogWrapper {

    public record PromptResult(char @NotNull [] password, boolean rememberForSession) {
        public void wipe() {
            Arrays.fill(password, '\0');
        }
    }

    private final JBPasswordField passwordField = new JBPasswordField();
    private final JBCheckBox rememberSessionCheckBox;
    private final String dataSourceName;
    private final SecretKind secretKind;
    private final @Nullable String accountHint;

    private PasswordPromptDialog(@Nullable Project project,
                                 @NotNull String dataSourceName,
                                 @NotNull SecretKind secretKind,
                                 @Nullable String accountHint) {
        super(project, true);
        this.dataSourceName = dataSourceName;
        this.secretKind = secretKind;
        this.accountHint = accountHint;
        this.rememberSessionCheckBox = new JBCheckBox(
            MybatisXBundle.message("dataSource.prompt.rememberSession"),
            false
        );
        setTitle(MybatisXBundle.message("dataSource.prompt.title"));
        setOKButtonText(MybatisXBundle.message("common.button.ok"));
        setCancelButtonText(MybatisXBundle.message("common.button.cancel"));
        init();
    }

    /**
     * Prompts on EDT safely from a background thread (blocks caller thread until user confirms/cancels).
     * Returns {@code null} if cancelled or running in headless/unit-test mode.
     */
    public static @Nullable PromptResult promptOnEdt(@Nullable Project project,
                                                     @NotNull String dataSourceName,
                                                     @NotNull SecretKind secretKind,
                                                     @Nullable String accountHint) {
        if (ApplicationManager.getApplication() == null
            || ApplicationManager.getApplication().isHeadlessEnvironment()) {
            return null;
        }
        AtomicReference<PromptResult> ref = new AtomicReference<>();
        ApplicationManager.getApplication().invokeAndWait(() -> {
            if (project != null && project.isDisposed()) {
                return;
            }
            PasswordPromptDialog dialog = new PasswordPromptDialog(project, dataSourceName, secretKind, accountHint);
            if (dialog.showAndGet()) {
                char[] entered = dialog.passwordField.getPassword();
                ref.set(new PromptResult(entered != null ? entered : new char[0], dialog.rememberSessionCheckBox.isSelected()));
            }
        }, ModalityState.any());
        return ref.get();
    }

    @Override
    protected @NotNull JComponent createCenterPanel() {
        String kindLabel = switch (secretKind) {
            case DB_PASSWORD -> MybatisXBundle.message("dataSource.prompt.kind.dbPassword");
            case SSH_PASSWORD -> MybatisXBundle.message("dataSource.prompt.kind.sshPassword");
            case SSH_PASSPHRASE -> MybatisXBundle.message("dataSource.prompt.kind.sshPassphrase");
            case SSH_JUMP_PASSWORD -> MybatisXBundle.message("dataSource.prompt.kind.sshJumpPassword");
            case SSH_JUMP_PASSPHRASE -> MybatisXBundle.message("dataSource.prompt.kind.sshJumpPassphrase");
            case PROXY_PASSWORD -> MybatisXBundle.message("dataSource.prompt.kind.proxyPassword");
        };

        FormBuilder fb = FormBuilder.createFormBuilder()
            .addComponent(new JBLabel(MybatisXBundle.message("dataSource.prompt.header", dataSourceName, kindLabel)))
            .addVerticalGap(6);
        if (accountHint != null && !accountHint.isBlank()) {
            fb.addLabeledComponent(
                new JBLabel(MybatisXBundle.message("dataSource.prompt.accountLabel")),
                new JBLabel(accountHint)
            );
        }
        passwordField.setColumns(26);
        fb.addLabeledComponent(
            new JBLabel(MybatisXBundle.message("dataSource.prompt.secretLabel")),
            passwordField
        );
        fb.addComponent(rememberSessionCheckBox);

        JPanel panel = fb.getPanel();
        panel.setBorder(JBUI.Borders.empty(4, 6));
        return panel;
    }

    @Override
    public @Nullable JComponent getPreferredFocusedComponent() {
        return passwordField;
    }
}
