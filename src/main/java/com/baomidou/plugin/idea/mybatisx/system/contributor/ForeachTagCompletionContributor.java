package com.baomidou.plugin.idea.mybatisx.system.contributor;

import com.baomidou.plugin.idea.mybatisx.reference.ForeachCompletionSupport;
import com.baomidou.plugin.idea.mybatisx.reference.ForeachCompletionSupport.CollectionCandidate;
import com.baomidou.plugin.idea.mybatisx.setting.ForeachCompletionSettingsState;
import com.baomidou.plugin.idea.mybatisx.setting.ForeachItemNamingStrategy;
import com.baomidou.plugin.idea.mybatisx.setting.ForeachTemplateConfig;
import com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings;
import com.baomidou.plugin.idea.mybatisx.util.DomUtils;
import com.baomidou.plugin.idea.mybatisx.util.OgnlUtils;
import com.intellij.codeInsight.completion.CompletionContributor;
import com.intellij.codeInsight.completion.CompletionParameters;
import com.intellij.codeInsight.completion.CompletionResultSet;
import com.intellij.codeInsight.completion.CompletionType;
import com.intellij.codeInsight.completion.PrioritizedLookupElement;
import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.codeInsight.lookup.LookupElementBuilder;
import com.intellij.lang.injection.InjectedLanguageManager;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.xml.XmlAttributeValue;
import com.intellij.psi.xml.XmlTag;
import com.intellij.util.PlatformIcons;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Provides smart one-shot {@code <foreach ...>} snippet completions inside Mapper XML SQL bodies
 * when the user types {@code for} / {@code foreach} (or {@code <for} / {@code <foreach}).
 */
public class ForeachTagCompletionContributor extends CompletionContributor {

    private static final Set<String> STATEMENT_TAGS = Set.of(
        "select", "insert", "update", "delete", "sql",
        "if", "where", "set", "trim", "when", "otherwise", "foreach", "choose"
    );
    private static final String TARGET_KEYWORD = "foreach";

    @Override
    public void fillCompletionVariants(@NotNull CompletionParameters parameters, @NotNull CompletionResultSet result) {
        if (parameters.getCompletionType() != CompletionType.BASIC) {
            return;
        }
        Project project = parameters.getEditor().getProject();
        if (project == null || DumbService.isDumb(project)) {
            return;
        }
        if (!MybatisXSettings.getInstance().getSqlCompletion().isSmartTagCompletionEnabled()) {
            return;
        }

        PsiElement position = parameters.getOriginalPosition();
        if (position == null) {
            position = parameters.getPosition();
        }
        InjectedLanguageManager manager = InjectedLanguageManager.getInstance(project);
        PsiFile topLevelFile = manager.getTopLevelFile(position);
        if (!DomUtils.isMybatisFile(topLevelFile)) {
            return;
        }

        PsiFile containingFile = position.getContainingFile();
        CharSequence fileText = containingFile.getText();
        int caretOffset = parameters.getOffset();
        if (isInsidePlaceholder(fileText, caretOffset)) {
            return;
        }

        PrefixInfo prefixInfo = extractPrefix(fileText, caretOffset);
        if (prefixInfo == null) {
            return;
        }

        PsiElement xmlElement = resolveXmlElement(manager, topLevelFile, position, containingFile);
        if (xmlElement == null) {
            return;
        }
        int hostOffset = topLevelFile.equals(containingFile)
            ? caretOffset
            : manager.injectedToHost(position, caretOffset);
        PsiFile originalTopFile = topLevelFile.getOriginalFile();
        if (originalTopFile != topLevelFile && originalTopFile.getTextLength() > 0) {
            int lookupOffset = Math.max(0, Math.min(hostOffset - 1, originalTopFile.getTextLength() - 1));
            PsiElement originalAt = originalTopFile.findElementAt(lookupOffset);
            if (originalAt != null) {
                xmlElement = originalAt;
            }
        }
        if (PsiTreeUtil.getParentOfType(xmlElement, XmlAttributeValue.class, false) != null) {
            return;
        }
        XmlTag enclosingTag = PsiTreeUtil.getParentOfType(xmlElement, XmlTag.class, true);
        if (enclosingTag == null || !STATEMENT_TAGS.contains(enclosingTag.getName())) {
            // If user typed "<for", the enclosing tag might be the incomplete "<for" tag itself
            if (prefixInfo.hasLeadingAngleBracket() && enclosingTag != null) {
                enclosingTag = PsiTreeUtil.getParentOfType(enclosingTag, XmlTag.class, true);
            }
            if (enclosingTag == null || !STATEMENT_TAGS.contains(enclosingTag.getName())) {
                return;
            }
        }

        ForeachCompletionSettingsState settings = ForeachCompletionSupport.getSettings();
        List<ForeachTemplateConfig> enabledTemplates = settings.resolveEnabledTemplates();
        if (enabledTemplates.isEmpty()) {
            return;
        }

        CharSequence hostText = originalTopFile.getText();
        int contextOffset = Math.max(0, hostOffset - prefixInfo.prefix().length());
        List<ForeachTemplateConfig> orderedTemplates = ForeachCompletionSupport.orderTemplatesForContext(
            enabledTemplates, hostText, contextOffset
        );
        ForeachItemNamingStrategy namingStrategy = settings.resolveItemNamingStrategy();
        boolean autoMapIndex = settings.isAutoIndexForMapEnabled();

        List<PsiMethod> psiMethods = OgnlUtils.findCandidatePsiMethods(enclosingTag);
        if (psiMethods.isEmpty()) {
            psiMethods = resolveMethodsFromBrokenXml(enclosingTag);
        }
        List<CollectionCandidate> candidates = ForeachCompletionSupport.collectCandidates(enclosingTag, psiMethods)
            .stream()
            .filter(c -> c.kind().isIterableOrMap())
            .toList();

        CompletionResultSet prefixed = result.withPrefixMatcher(prefixInfo.prefix());

        if (candidates.isEmpty()) {
            for (int i = 0; i < orderedTemplates.size(); i++) {
                ForeachTemplateConfig tpl = orderedTemplates.get(i);
                String tail = "  [" + tpl.resolveDisplayName() + "] " + tpl.formatAttributesPreview();
                LookupElement element = LookupElementBuilder
                    .create(new SnippetKey("", tpl.resolveDisplayName(), i), TARGET_KEYWORD)
                    .withPresentableText("<foreach ...>")
                    .withTailText(tail, true)
                    .withTypeText("MyBatis")
                    .withIcon(PlatformIcons.XML_TAG_ICON)
                    .withInsertHandler(ForeachCompletionSupport.createFullTagInsertHandler(
                        "", "item", tpl, namingStrategy, prefixInfo.hasLeadingAngleBracket()
                    ));
                prefixed.addElement(PrioritizedLookupElement.withPriority(element, 100.0 - i));
            }
            return;
        }

        for (int cIdx = 0; cIdx < candidates.size(); cIdx++) {
            CollectionCandidate candidate = candidates.get(cIdx);
            String indexName = (candidate.kind() == ForeachCompletionSupport.CollectionKind.MAP && autoMapIndex)
                ? "key"
                : null;
            String itemName = ForeachCompletionSupport.deriveItemName(candidate.name(), namingStrategy, candidate.kind());
            double candidateWeight = candidate.basePriority() - (cIdx * 0.5);
            for (int tIdx = 0; tIdx < orderedTemplates.size(); tIdx++) {
                ForeachTemplateConfig tpl = orderedTemplates.get(tIdx);
                boolean contextMatched = ForeachCompletionSupport.matchesContextTrigger(
                    tpl.resolveEffectiveContextTrigger(), hostText, contextOffset
                );
                String tail = "  collection=\"" + candidate.name() + "\" [" + tpl.resolveDisplayName() + "]";
                LookupElement element = LookupElementBuilder
                    .create(new SnippetKey(candidate.name(), tpl.resolveDisplayName(), tIdx), TARGET_KEYWORD)
                    .withLookupString(candidate.name())
                    .withPresentableText("foreach (" + candidate.name() + ")")
                    .withTailText(tail, true)
                    .withTypeText(candidate.typeText())
                    .withIcon(candidate.icon() != null ? candidate.icon() : PlatformIcons.XML_TAG_ICON)
                    .withInsertHandler(ForeachCompletionSupport.createFullTagInsertHandler(
                        candidate.name(), itemName, indexName, candidate.kind(), candidate.typeText(),
                        tpl, namingStrategy, prefixInfo.hasLeadingAngleBracket()
                    ));
                double priority = candidateWeight + (contextMatched ? 60.0 : 0.0) - (tIdx * 0.05);
                prefixed.addElement(PrioritizedLookupElement.withPriority(element, priority));
            }
        }
    }

    private static @Nullable PrefixInfo extractPrefix(@NotNull CharSequence text, int caretOffset) {
        int end = Math.min(caretOffset, text.length());
        int start = end;
        while (start > 0 && Character.isLetter(text.charAt(start - 1))) {
            start--;
        }
        String prefix = text.subSequence(start, end).toString();
        if (prefix.length() < 3) {
            return null;
        }
        String lower = prefix.toLowerCase(Locale.ROOT);
        if (!TARGET_KEYWORD.startsWith(lower)) {
            return null;
        }
        boolean hasAngleBracket = start > 0 && text.charAt(start - 1) == '<';
        return new PrefixInfo(prefix, hasAngleBracket);
    }

    private static boolean isInsidePlaceholder(@NotNull CharSequence text, int offset) {
        int limit = Math.min(offset, text.length());
        for (int i = limit - 1; i > 0; i--) {
            char c = text.charAt(i);
            if (c == '}' || c == '\n' || c == '\r') {
                return false;
            }
            if (c == '{' && (text.charAt(i - 1) == '#' || text.charAt(i - 1) == '$')) {
                return true;
            }
        }
        return false;
    }

    private static @Nullable PsiElement resolveXmlElement(@NotNull InjectedLanguageManager manager,
                                                          @NotNull PsiFile topLevelFile,
                                                          @NotNull PsiElement position,
                                                          @NotNull PsiFile containingFile) {
        if (topLevelFile.equals(containingFile)) {
            return position;
        }
        int hostOffset = manager.injectedToHost(position, position.getTextOffset());
        return topLevelFile.findElementAt(Math.max(0, hostOffset));
    }

    private static @NotNull List<PsiMethod> resolveMethodsFromBrokenXml(@NotNull XmlTag startTag) {
        XmlTag cursor = startTag;
        String statementId = null;
        while (cursor != null) {
            String name = cursor.getName();
            if ("select".equals(name) || "insert".equals(name) || "update".equals(name) || "delete".equals(name)) {
                statementId = cursor.getAttributeValue("id");
                break;
            }
            cursor = cursor.getParentTag();
        }
        if (statementId == null || statementId.isBlank()) {
            return List.of();
        }
        XmlTag mapperTag = cursor;
        while (mapperTag != null && !"mapper".equals(mapperTag.getName())) {
            mapperTag = mapperTag.getParentTag();
        }
        if (mapperTag == null) {
            return List.of();
        }
        String namespace = mapperTag.getAttributeValue("namespace");
        if (namespace == null || namespace.isBlank()) {
            return List.of();
        }
        Project project = startTag.getProject();
        com.intellij.psi.PsiClass mapperClass = com.intellij.psi.JavaPsiFacade.getInstance(project)
            .findClass(namespace.trim(), com.intellij.psi.search.GlobalSearchScope.allScope(project));
        if (mapperClass == null) {
            return List.of();
        }
        PsiMethod[] methods = mapperClass.findMethodsByName(statementId.trim(), true);
        return methods.length == 0 ? List.of() : List.of(methods);
    }

    private record PrefixInfo(@NotNull String prefix, boolean hasLeadingAngleBracket) {
    }

    private record SnippetKey(@NotNull String collection, @NotNull String template, int index) {
    }
}
