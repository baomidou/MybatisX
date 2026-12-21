package com.baomidou.plugin.idea.mybatisx.reference;

import com.baomidou.plugin.idea.mybatisx.tip.hashmark.CompositeHashMarkTip;
import com.baomidou.plugin.idea.mybatisx.util.DomUtils;
import com.baomidou.plugin.idea.mybatisx.util.OgnlUtils;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.util.TextRange;
import com.intellij.patterns.PlatformPatterns;
import com.intellij.patterns.PsiElementPattern;
import com.intellij.patterns.StandardPatterns;
import com.intellij.psi.PsiElement;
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

    private static final String SIMPLE_PREFIX_STR = "#{";
    public static final PsiElementPattern.Capture<PsiElement> EL_VAR_COMMENT = PlatformPatterns.psiElement(PsiElement.class)
        .withText(StandardPatterns.string().contains(SIMPLE_PREFIX_STR).contains("}"));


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
                int prefixLength = SIMPLE_PREFIX_STR.length();
                if (element instanceof XmlToken || element instanceof XmlText) {
                    if (!DomUtils.isMybatisFile(element.getContainingFile())) {
                        return PsiReference.EMPTY_ARRAY;
                    }
                    List<PsiReference> references = new ArrayList<>();
                    int searchFrom = 0;
                    while (searchFrom < value.length()) {
                        int start = value.indexOf(SIMPLE_PREFIX_STR, searchFrom);
                        if (start == -1) {
                            break;
                        }
                        int braceIndex = value.indexOf('}', start + prefixLength);
                        if (braceIndex == -1) {
                            break;
                        }
                        if (braceIndex > start + prefixLength) {
                            int commaIndex = value.indexOf(',', start + prefixLength);
                            int endIndex = (commaIndex > start + prefixLength && commaIndex < braceIndex) ? commaIndex : braceIndex;
                            TextRange property = new TextRange(start + prefixLength, endIndex);
                            references.add(new HashMarkReference(element, property));
                        }
                        searchFrom = braceIndex + 1;
                    }
                    return references.toArray(PsiReference.EMPTY_ARRAY);
                }
                if (!isSqlHashMarkElement(element) || !value.startsWith(SIMPLE_PREFIX_STR)) {
                    return PsiReference.EMPTY_ARRAY;
                }
                int braceIndex = value.indexOf('}');
                if (braceIndex <= prefixLength) {
                    return PsiReference.EMPTY_ARRAY;
                }
                int commaIndex = value.indexOf(',');
                int endIndex = (commaIndex > prefixLength && commaIndex < braceIndex) ? commaIndex : braceIndex;
                TextRange property = new TextRange(prefixLength, endIndex);
                return new PsiReference[]{new HashMarkReference(element, property)};
            }
        });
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
        return !OgnlUtils.findCandidatePsiMethods(element).isEmpty();
    }

    private static class HashMarkReference extends PsiReferenceBase<PsiElement> {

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

}
