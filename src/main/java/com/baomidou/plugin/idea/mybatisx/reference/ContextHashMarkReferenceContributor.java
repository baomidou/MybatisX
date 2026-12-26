package com.baomidou.plugin.idea.mybatisx.reference;

import com.baomidou.plugin.idea.mybatisx.tip.hashmark.CompositeHashMarkTip;
import com.baomidou.plugin.idea.mybatisx.util.DomUtils;
import com.baomidou.plugin.idea.mybatisx.util.OgnlUtils;
import com.intellij.lang.injection.InjectedLanguageManager;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.util.TextRange;
import com.intellij.patterns.PlatformPatterns;
import com.intellij.patterns.PsiElementPattern;
import com.intellij.patterns.StandardPatterns;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiReference;
import com.intellij.psi.PsiReferenceBase;
import com.intellij.psi.PsiReferenceContributor;
import com.intellij.psi.PsiReferenceProvider;
import com.intellij.psi.PsiReferenceRegistrar;
import com.intellij.psi.impl.source.tree.LeafPsiElement;
import com.intellij.psi.xml.XmlText;
import com.intellij.psi.xml.XmlToken;
import com.intellij.util.ProcessingContext;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * 参考 com.intellij.spring.el.contextProviders.extensions.SpringElCommentReferenceContributor
 *
 * @author ls9527
 */
public class ContextHashMarkReferenceContributor extends PsiReferenceContributor {

    private static final String SIMPLE_PREFIX_STR = HashMarkPlaceholderParser.PREFIX;
    public static final PsiElementPattern.Capture<PsiElement> EL_VAR_COMMENT = PlatformPatterns.psiElement(PsiElement.class)
        .withText(StandardPatterns.string().contains(SIMPLE_PREFIX_STR).contains("}"));

    interface HashMarkPsiReference extends PsiReference {
    }

    @Override
    public void registerReferenceProviders(@NotNull PsiReferenceRegistrar registrar) {
        registrar.registerReferenceProvider(EL_VAR_COMMENT, new PsiReferenceProvider() {
            @Override
            public PsiReference @NotNull [] getReferencesByElement(@NotNull PsiElement element, @NotNull ProcessingContext context) {
                if (DumbService.isDumb(element.getProject())) {
                    return PsiReference.EMPTY_ARRAY;
                }
                String value = element.getText();
                if (value == null) {
                    return PsiReference.EMPTY_ARRAY;
                }
                if (element instanceof XmlToken || element instanceof XmlText) {
                    if (!DomUtils.isMybatisFile(element.getContainingFile())) {
                        return PsiReference.EMPTY_ARRAY;
                    }
                    List<PsiReference> references = new ArrayList<>();
                    for (HashMarkPlaceholderParser.ParsedHashMark parsed : HashMarkPlaceholderParser.parseAll(value)) {
                        addPlaceholderReferences(element, parsed, references);
                    }
                    return references.toArray(PsiReference.EMPTY_ARRAY);
                }
                if (!isSqlHashMarkElement(element) || !value.startsWith(SIMPLE_PREFIX_STR)) {
                    return PsiReference.EMPTY_ARRAY;
                }
                int braceIndex = value.indexOf('}');
                if (braceIndex <= SIMPLE_PREFIX_STR.length()) {
                    return PsiReference.EMPTY_ARRAY;
                }
                HashMarkPlaceholderParser.ParsedHashMark parsed = HashMarkPlaceholderParser.parseSingle(value, 0, braceIndex);
                if (parsed == null) {
                    return PsiReference.EMPTY_ARRAY;
                }
                List<PsiReference> references = new ArrayList<>();
                addPlaceholderReferences(element, parsed, references);
                return references.toArray(PsiReference.EMPTY_ARRAY);
            }
        });
    }

    private void addPlaceholderReferences(@NotNull PsiElement element,
                                          @NotNull HashMarkPlaceholderParser.ParsedHashMark parsed,
                                          @NotNull List<PsiReference> references) {
        TextRange variableRange = parsed.variableRange();
        if (variableRange != null) {
            references.add(new HashMarkReference(element, variableRange));
        }
        for (HashMarkPlaceholderParser.OptionSegment option : parsed.options()) {
            if (HashMarkPlaceholderParser.isNavigableOptionKey(option.key())) {
                references.add(new HashMarkOptionReference(element, option.keyRange(), option, true));
            }
            if (option.valueRange() != null && HashMarkPlaceholderParser.isNavigableOptionValue(option.key())) {
                references.add(new HashMarkOptionReference(element, option.valueRange(), option, false));
            }
        }
    }

    private boolean isSqlHashMarkElement(@NotNull PsiElement element) {
        String text = element.getText();
        if (text.indexOf('#', SIMPLE_PREFIX_STR.length()) != -1) {
            return false;
        }
        PsiElement parent = element.getParent();
        if (parent != null && text.equals(parent.getText()) && element instanceof LeafPsiElement) {
            return false;
        }
        return isInMybatisContext(element);
    }

    private boolean isInMybatisContext(@NotNull PsiElement element) {
        PsiFile topLevelFile = InjectedLanguageManager.getInstance(element.getProject()).getTopLevelFile(element);
        if (DomUtils.isMybatisFile(topLevelFile)) {
            return true;
        }
        if (OgnlUtils.findAnnotationMethod(element) != null) {
            return true;
        }
        return !OgnlUtils.findCandidatePsiMethods(element).isEmpty();
    }

    private static class HashMarkReference extends PsiReferenceBase<PsiElement> implements HashMarkPsiReference {

        private final CompositeHashMarkTip compositeHashMarkTip;

        public HashMarkReference(@NotNull PsiElement element, TextRange rangeInElement) {
            super(element, rangeInElement);
            compositeHashMarkTip = new CompositeHashMarkTip(element.getProject());
        }

        @Override
        public boolean isSoft() {
            if (DumbService.isDumb(myElement.getProject())) {
                return true;
            }
            return super.isSoft();
        }

        @Override
        public @Nullable PsiElement resolve() {
            if (DumbService.isDumb(myElement.getProject())) {
                return null;
            }
            return compositeHashMarkTip.findReference(this.myElement, getRangeInElement());
        }
    }

    private static class HashMarkOptionReference extends PsiReferenceBase<PsiElement> implements HashMarkPsiReference {

        private final HashMarkPlaceholderParser.OptionSegment option;
        private final boolean keyReference;

        public HashMarkOptionReference(@NotNull PsiElement element,
                                       @NotNull TextRange rangeInElement,
                                       @NotNull HashMarkPlaceholderParser.OptionSegment option,
                                       boolean keyReference) {
            super(element, rangeInElement, true);
            this.option = option;
            this.keyReference = keyReference;
        }

        @Override
        public boolean isSoft() {
            return true;
        }

        @Override
        public @Nullable PsiElement resolve() {
            if (DumbService.isDumb(myElement.getProject())) {
                return null;
            }
            return keyReference
                ? HashMarkPlaceholderParser.resolveOptionKey(myElement, option)
                : HashMarkPlaceholderParser.resolveOptionValue(myElement, option);
        }
    }
}
