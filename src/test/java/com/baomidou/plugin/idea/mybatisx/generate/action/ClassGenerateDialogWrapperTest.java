package com.baomidou.plugin.idea.mybatisx.generate.action;

import com.baomidou.plugin.idea.mybatisx.generate.dto.GenerateConfig;
import com.baomidou.plugin.idea.mybatisx.generate.dto.ModuleInfoGo;
import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.TestDialog;
import com.intellij.openapi.ui.TestDialogManager;
import com.intellij.openapi.util.Disposer;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;

import javax.swing.Action;
import javax.swing.JPanel;
import javax.swing.JTextField;
import java.awt.event.ActionEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;

/**
 * End-to-end tests for {@link ClassGenerateDialogWrapper} wizard page transitions.
 */
public class ClassGenerateDialogWrapperTest extends LightJavaCodeInsightFixtureTestCase {

    public void testWizardNextPreviousAndFinishFlowWithRealTemplates() throws Exception {
        Path tempModuleDir = Files.createTempDirectory("mybatisx-wizard-test");
        TestDialog previousTestDialog = TestDialogManager.setTestDialog(TestDialog.OK);
        ClassGenerateDialogWrapper dialog = new ClassGenerateDialogWrapper(getProject());
        try {
            dialog.fillData(getProject(), Collections.emptyList());

            Action[] actions = dialog.createActions();
            assertEquals(3, actions.length);
            Action previousAction = actions[0];
            Action okAction = actions[1];

            // Initial page is 0 (TablePreviewUI)
            assertFalse(previousAction.isEnabled());
            assertEquals(MybatisXBundle.message("generator.button.next"), okAction.getValue(Action.NAME));
            assertVisibleCard(dialog, "tablePreviewUI");

            // Empty modulePath blocks transition and keeps wizard on page 0
            setModulePath(dialog, "");
            dialog.doOKAction();
            assertFalse(previousAction.isEnabled());
            assertEquals(MybatisXBundle.message("generator.button.next"), okAction.getValue(Action.NAME));
            assertVisibleCard(dialog, "tablePreviewUI");

            // Non-existent modulePath also blocks transition and keeps wizard on page 0
            setModulePath(dialog, tempModuleDir.resolve("missing-dir").toString());
            dialog.doOKAction();
            assertFalse(previousAction.isEnabled());
            assertEquals(MybatisXBundle.message("generator.button.next"), okAction.getValue(Action.NAME));
            assertVisibleCard(dialog, "tablePreviewUI");

            // Valid modulePath advances to page 1 (CodeGenerateUI) with real DefaultSettingsConfig + DomainPlaceHolder
            setModulePath(dialog, tempModuleDir.toString());
            dialog.doOKAction();
            assertTrue(previousAction.isEnabled());
            assertEquals(MybatisXBundle.message("generator.button.finish"), okAction.getValue(Action.NAME));
            assertVisibleCard(dialog, "codeGenerateUI");

            // Previous returns to page 0
            previousAction.actionPerformed(new ActionEvent(this, ActionEvent.ACTION_PERFORMED, "previous"));
            assertFalse(previousAction.isEnabled());
            assertEquals(MybatisXBundle.message("generator.button.next"), okAction.getValue(Action.NAME));
            assertVisibleCard(dialog, "tablePreviewUI");

            // Next again transitions cleanly to page 1
            dialog.doOKAction();
            assertTrue(previousAction.isEnabled());
            assertEquals(MybatisXBundle.message("generator.button.finish"), okAction.getValue(Action.NAME));
            assertVisibleCard(dialog, "codeGenerateUI");

            // Finish on page 1 completes dialog and produces GenerateConfig with replaced placeholders
            dialog.doOKAction();
            assertEquals(DialogWrapper.OK_EXIT_CODE, dialog.getExitCode());

            GenerateConfig result = dialog.determineGenerateConfig();
            assertNotNull(result.getTemplatesName());
            assertFalse(result.getModuleUIInfoList().isEmpty());
            ModuleInfoGo firstModule = result.getModuleUIInfoList().get(0);
            assertEquals(tempModuleDir.toString(), firstModule.getModulePath());
        } finally {
            TestDialogManager.setTestDialog(previousTestDialog);
            Disposer.dispose(dialog.getDisposable());
            Files.deleteIfExists(tempModuleDir);
        }
    }

    private static void setModulePath(ClassGenerateDialogWrapper dialog, String path) {
        Object tablePreviewUI = extractField(dialog, "tablePreviewUI", Object.class);
        JTextField moduleChooseTextField = extractField(tablePreviewUI, "moduleChooseTextField", JTextField.class);
        moduleChooseTextField.setText(path);
    }

    private static void assertVisibleCard(ClassGenerateDialogWrapper dialog, String expectedUiField) {
        Object expectedUi = extractField(dialog, expectedUiField, Object.class);
        JPanel expectedPanel = extractField(expectedUi, "rootPanel", JPanel.class);
        assertTrue("Expected " + expectedUiField + " panel to be visible", expectedPanel.isVisible());
    }

    private static <T> T extractField(Object target, String fieldName, Class<T> type) {
        try {
            var field = target.getClass().getDeclaredField(fieldName);
            field.setAccessible(true);
            return type.cast(field.get(target));
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }
}
