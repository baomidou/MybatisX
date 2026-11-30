package com.baomidou.plugin.idea.mybatisx.format.ide;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.editor.ex.EditorEx;
import com.intellij.openapi.editor.ex.util.EditorUtil;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.Nullable;

import java.awt.Rectangle;

/**
 * Resolves the visible editor viewport width in monospace character columns so adaptive
 * SQL formatting can wrap INSERT statements to fit the user's current editor window width.
 */
public final class EditorViewportWidthResolver {
    private static final int RIGHT_MARGIN_RESERVE_COLS = 2;
    private static final int MIN_EFFECTIVE_COLS = 20;

    private EditorViewportWidthResolver() {
    }

    /**
     * Resolves visible viewport column count for the given project and document,
     * or {@code null} when running headless / off-EDT / without a laid-out editor.
     */
    public static @Nullable Integer resolveColumns(@Nullable Project project, @Nullable Document document) {
        if (project == null || project.isDisposed()) {
            return null;
        }
        var app = ApplicationManager.getApplication();
        if (app == null || !app.isDispatchThread()) {
            return null;
        }

        Editor selected = FileEditorManager.getInstance(project).getSelectedTextEditor();
        if (selected != null && document != null && selected.getDocument() == document) {
            Integer cols = resolveColumns(selected);
            if (cols != null) {
                return cols;
            }
        }

        if (document != null) {
            for (Editor editor : EditorFactory.getInstance().getEditors(document, project)) {
                Integer cols = resolveColumns(editor);
                if (cols != null) {
                    return cols;
                }
            }
        }

        return selected != null ? resolveColumns(selected) : null;
    }

    /**
     * Resolves visible viewport column count from a specific {@link Editor},
     * or {@code null} if the editor component is not laid out yet.
     */
    public static @Nullable Integer resolveColumns(@Nullable Editor editor) {
        if (editor == null || editor.isDisposed()) {
            return null;
        }
        var app = ApplicationManager.getApplication();
        if (app == null || !app.isDispatchThread()) {
            return null;
        }
        try {
            if (!editor.getComponent().isShowing()) {
                return null;
            }
            int pixelWidth = 0;
            if (editor instanceof EditorEx editorEx) {
                pixelWidth = editorEx.getScrollPane().getViewport().getExtentSize().width;
            }
            if (pixelWidth <= 0) {
                Rectangle visibleArea = editor.getScrollingModel().getVisibleArea();
                pixelWidth = visibleArea != null ? visibleArea.width : 0;
            }
            if (pixelWidth <= 0) {
                return null;
            }
            int charWidth = EditorUtil.getPlainSpaceWidth(editor);
            return computeColumnsFromPixelWidth(pixelWidth, charWidth);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    /**
     * Pure calculation converting viewport width and character width in pixels to usable columns.
     */
    public static @Nullable Integer computeColumnsFromPixelWidth(int pixelWidth, int charWidth) {
        if (pixelWidth <= 0 || charWidth <= 0) {
            return null;
        }
        int cols = (pixelWidth / charWidth) - RIGHT_MARGIN_RESERVE_COLS;
        return Math.max(MIN_EFFECTIVE_COLS, cols);
    }
}
