package com.baomidou.plugin.idea.mybatisx.format.action;

import com.baomidou.plugin.idea.mybatisx.format.ide.MapperStatementFormattingSupport;
import com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings;
import com.baomidou.plugin.idea.mybatisx.util.DomUtils;
import com.intellij.codeInsight.actions.ReformatCodeAction;
import com.intellij.codeInsight.actions.ReformatCodeProcessor;
import com.intellij.injected.editor.EditorWindow;
import com.intellij.lang.injection.InjectedLanguageManager;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiFile;
import com.intellij.psi.impl.source.tree.injected.InjectedLanguageEditorUtil;
import com.intellij.psi.xml.XmlFile;
import com.intellij.psi.xml.XmlTag;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Extends IDEA's built-in {@link ReformatCodeAction} ({@code Ctrl+Alt+L}) so that when invoked
 * without a selection inside a MyBatis Mapper XML statement tag ({@code <select>}, {@code <insert>},
 * {@code <update>}, {@code <delete>}, {@code <sql>}), only that statement tag is formatted.
 * <p>
 * Explicitly unwraps injected SQL editors ({@link EditorWindow}) back to the host Mapper XML
 * editor because {@link ReformatCodeAction} enables {@code setInjectedContext(true)}, which would
 * otherwise pass the injected SQL fragment instead of the host XML file when the caret is on SQL.
 * <p>
 * When the caret is outside statement tags (e.g., on {@code <mapper>}, {@code <resultMap>}, before
 * {@code <select}, or after {@code </select>}), or when the caret-only option is disabled,
 * formatting runs on the entire file.
 */
public class MybatisReformatCodeAction extends ReformatCodeAction {

    @Override
    public void actionPerformed(@NotNull AnActionEvent e) {
        MybatisXSettings settings = MybatisXSettings.getInstance();
        if (!settings.isSqlFormatterEnabled()) {
            super.actionPerformed(e);
            return;
        }
        Project project = e.getProject();
        Editor rawEditor = e.getData(CommonDataKeys.EDITOR);
        if (project == null || rawEditor == null) {
            super.actionPerformed(e);
            return;
        }

        Editor hostEditor = InjectedLanguageEditorUtil.getTopLevelEditor(rawEditor);
        Document hostDocument = hostEditor.getDocument();
        PsiDocumentManager documentManager = PsiDocumentManager.getInstance(project);
        if (documentManager.isUncommited(hostDocument)) {
            documentManager.commitDocument(hostDocument);
        }
        PsiFile hostPsiFile = documentManager.getPsiFile(hostDocument);
        if (!(hostPsiFile instanceof XmlFile xmlFile)
            || !xmlFile.isWritable()
            || !DomUtils.isMybatisFile(xmlFile)
            || InjectedLanguageManager.getInstance(project).isInjectedFragment(xmlFile)) {
            super.actionPerformed(e);
            return;
        }

        if (rawEditor instanceof EditorWindow editorWindow) {
            if (editorWindow.getSelectionModel().hasSelection()) {
                TextRange hostSelection = editorWindow.getDocument().injectedToHost(
                    TextRange.create(
                        editorWindow.getSelectionModel().getSelectionStart(),
                        editorWindow.getSelectionModel().getSelectionEnd()
                    )
                );
                List<XmlTag> selectedTags = MapperStatementFormattingSupport.findOverlappingStatementTags(
                    xmlFile, hostSelection.getStartOffset(), hostSelection.getEndOffset()
                );
                if (!selectedTags.isEmpty()) {
                    MapperStatementFormattingSupport.formatStatementTags(
                        project,
                        hostEditor,
                        hostDocument,
                        xmlFile.getVirtualFile(),
                        selectedTags,
                        ReformatCodeProcessor.getCommandName(),
                        false
                    );
                    return;
                }
            } else if (!settings.isReformatStatementAtCaretOnly()) {
                new ReformatCodeProcessor(xmlFile, false).run();
                return;
            }
        }

        if (!settings.isReformatStatementAtCaretOnly() || hostEditor.getSelectionModel().hasSelection()) {
            super.actionPerformed(e);
            return;
        }

        List<XmlTag> targetTags = MapperStatementFormattingSupport.findStatementTagsAtCarets(xmlFile, hostEditor);
        if (targetTags.isEmpty()) {
            super.actionPerformed(e);
            return;
        }

        MapperStatementFormattingSupport.formatStatementTags(
            project,
            hostEditor,
            hostDocument,
            xmlFile.getVirtualFile(),
            targetTags,
            ReformatCodeProcessor.getCommandName(),
            false
        );
    }
}
