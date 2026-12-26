package com.baomidou.plugin.idea.mybatisx.reference;

import com.baomidou.plugin.idea.mybatisx.highlight.MyBatisXSqlPlaceholderElement;
import com.baomidou.plugin.idea.mybatisx.tip.hashmark.CompositeHashMarkTip;
import com.intellij.codeInsight.navigation.actions.GotoDeclarationHandler;
import com.intellij.lang.injection.InjectedLanguageManager;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiReference;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Enables Ctrl+Click / Ctrl+B navigation from {@code #{param}} placeholders inside SQL
 * (including MyBatis Mapper annotations and nested {@code <script>} SQL) to the corresponding
 * Mapper method parameter, Java field, or MyBatis parameter option target (such as {@code jdbcType}).
 */
public class HashMarkGotoDeclarationHandler implements GotoDeclarationHandler {

    @Override
    public PsiElement @Nullable [] getGotoDeclarationTargets(@Nullable PsiElement sourceElement, int offset, Editor editor) {
        if (sourceElement == null || DumbService.isDumb(sourceElement.getProject())) {
            return null;
        }
        PsiElement hashMarkElement = findHashMarkElement(sourceElement);
        if (hashMarkElement == null) {
            return null;
        }
        String text = hashMarkElement.getText();
        int braceIndex = text.indexOf('}');
        HashMarkPlaceholderParser.ParsedPlaceholder parsed = HashMarkPlaceholderParser.parseSinglePlaceholder(text, 0, braceIndex);
        if (parsed == null) {
            return null;
        }

        // Defer to granular sub-range PsiReferences when available so Ctrl+Hover underlines
        // variable and jdbcType independently rather than underlining the entire #{...} token.
        if (shouldDeferToPsiReferences(sourceElement, hashMarkElement, parsed)) {
            return null;
        }

        int relOffset = computeRelativeOffset(hashMarkElement, offset);
        if (relOffset < 0 || relOffset > text.length()) {
            return null;
        }

        PsiElement target = resolveTargetAtOffset(hashMarkElement, parsed, relOffset);
        if (target == null) {
            return null;
        }
        return new PsiElement[]{target};
    }

    private boolean shouldDeferToPsiReferences(@NotNull PsiElement sourceElement,
                                               @NotNull PsiElement hashMarkElement,
                                               @NotNull HashMarkPlaceholderParser.ParsedPlaceholder parsed) {
        if (sourceElement instanceof MyBatisXSqlPlaceholderElement
            || sourceElement.getParent() instanceof MyBatisXSqlPlaceholderElement
            || hashMarkElement instanceof MyBatisXSqlPlaceholderElement) {
            return hasContributedHashMarkReferences(sourceElement, hashMarkElement);
        }
        return !parsed.options().isEmpty() && hasContributedHashMarkReferences(sourceElement, hashMarkElement);
    }

    private boolean hasContributedHashMarkReferences(@NotNull PsiElement sourceElement,
                                                     @NotNull PsiElement hashMarkElement) {
        PsiElement[] candidates = new PsiElement[]{
            sourceElement,
            sourceElement.getParent(),
            hashMarkElement,
            hashMarkElement.getParent()
        };
        for (PsiElement candidate : candidates) {
            if (candidate == null) {
                continue;
            }
            for (PsiReference reference : candidate.getReferences()) {
                if (reference instanceof ContextHashMarkReferenceContributor.HashMarkPsiReference) {
                    return true;
                }
            }
        }
        return false;
    }

    private int computeRelativeOffset(@NotNull PsiElement hashMarkElement, int offset) {
        TextRange elementRange = hashMarkElement.getTextRange();
        if (elementRange == null) {
            return -1;
        }
        if (elementRange.containsOffset(offset)) {
            return offset - elementRange.getStartOffset();
        }
        PsiFile containingFile = hashMarkElement.getContainingFile();
        InjectedLanguageManager manager = InjectedLanguageManager.getInstance(hashMarkElement.getProject());
        if (containingFile != null && manager.isInjectedFragment(containingFile)) {
            TextRange hostRange = manager.injectedToHost(hashMarkElement, elementRange);
            if (hostRange != null && hostRange.containsOffset(offset)) {
                return offset - hostRange.getStartOffset();
            }
        }
        return -1;
    }

    private @Nullable PsiElement resolveTargetAtOffset(@NotNull PsiElement hashMarkElement,
                                                       @NotNull HashMarkPlaceholderParser.ParsedPlaceholder parsed,
                                                       int relOffset) {
        TextRange variableRange = parsed.variableRange();
        if (variableRange != null && variableRange.containsOffset(relOffset)) {
            return new CompositeHashMarkTip(hashMarkElement.getProject()).findReference(hashMarkElement, variableRange);
        }

        if (!parsed.dollar()) {
            for (HashMarkPlaceholderParser.OptionSegment option : parsed.options()) {
                if (option.valueRange() != null
                    && option.valueRange().containsOffset(relOffset)
                    && HashMarkPlaceholderParser.isNavigableOptionValue(option.key())) {
                    return HashMarkPlaceholderParser.resolveOptionValue(hashMarkElement, option);
                }
                if (option.keyRange().containsOffset(relOffset)
                    && HashMarkPlaceholderParser.isNavigableOptionKey(option.key())) {
                    return HashMarkPlaceholderParser.resolveOptionKey(hashMarkElement, option);
                }
            }
        }

        // Preserve compatibility for simple #{param} / ${param} without options when invoked at the opening prefix offset.
        if (parsed.options().isEmpty() && variableRange != null && relOffset >= 0 && relOffset < variableRange.getStartOffset()) {
            return new CompositeHashMarkTip(hashMarkElement.getProject()).findReference(hashMarkElement, variableRange);
        }

        return null;
    }

    private @Nullable PsiElement findHashMarkElement(@Nullable PsiElement sourceElement) {
        PsiElement current = sourceElement;
        for (int i = 0; i < 3 && current != null; i++) {
            String text = current.getText();
            if (text != null
                && (text.startsWith(HashMarkPlaceholderParser.PREFIX) || text.startsWith(HashMarkPlaceholderParser.DOLLAR_PREFIX))
                && text.contains("}")
                && text.indexOf(HashMarkPlaceholderParser.PREFIX, 2) == -1
                && text.indexOf(HashMarkPlaceholderParser.DOLLAR_PREFIX, 2) == -1) {
                return current;
            }
            current = current.getParent();
        }
        return null;
    }
}
