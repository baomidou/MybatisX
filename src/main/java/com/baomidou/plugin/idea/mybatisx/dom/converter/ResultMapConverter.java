package com.baomidou.plugin.idea.mybatisx.dom.converter;

import com.baomidou.plugin.idea.mybatisx.dom.model.IdDomElement;
import com.baomidou.plugin.idea.mybatisx.dom.model.Mapper;
import com.baomidou.plugin.idea.mybatisx.dom.model.ResultMap;
import com.baomidou.plugin.idea.mybatisx.util.MapperUtils;
import com.google.common.collect.Collections2;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.ElementManipulators;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiReference;
import com.intellij.psi.PsiReferenceBase;
import com.intellij.psi.xml.XmlAttributeValue;
import com.intellij.util.xml.ConvertContext;
import com.intellij.util.xml.DomElement;
import com.intellij.util.xml.GenericDomValue;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * The type Result map converter.
 *
 * @author yanglin
 */
public class ResultMapConverter extends IdBasedTagConverter {

    @Nullable
    @Override
    public XmlAttributeValue fromString(@Nullable @NonNls String value, @NotNull ConvertContext context) {
        if (isMultiResultMapSupported(context) && value != null && value.contains(",")) {
            String[] parts = value.split(",", -1);
            XmlAttributeValue firstResolved = null;
            for (String rawPart : parts) {
                String part = rawPart.trim();
                if (part.isEmpty()) {
                    return null;
                }
                XmlAttributeValue resolved = super.fromString(part, context);
                if (resolved == null) {
                    return null;
                }
                if (firstResolved == null) {
                    firstResolved = resolved;
                }
            }
            return firstResolved;
        }
        return super.fromString(value, context);
    }

    @Override
    public PsiReference @NotNull [] createReferences(GenericDomValue<XmlAttributeValue> value, PsiElement element, ConvertContext context) {
        if (isMultiResultMapSupported(context)) {
            TextRange valueRange = ElementManipulators.getValueTextRange(element);
            String rawValue = valueRange.substring(element.getText());
            if (rawValue.contains(",")) {
                List<PsiReference> refs = new ArrayList<>();
                int start = 0;
                int len = rawValue.length();
                while (start <= len) {
                    int comma = rawValue.indexOf(',', start);
                    int end = comma == -1 ? len : comma;
                    int tokenStart = start;
                    while (tokenStart < end && Character.isWhitespace(rawValue.charAt(tokenStart))) {
                        tokenStart++;
                    }
                    int tokenEnd = end;
                    while (tokenEnd > tokenStart && Character.isWhitespace(rawValue.charAt(tokenEnd - 1))) {
                        tokenEnd--;
                    }
                    String token = rawValue.substring(tokenStart, tokenEnd);
                    TextRange refRange = new TextRange(
                        valueRange.getStartOffset() + tokenStart,
                        valueRange.getStartOffset() + tokenEnd
                    );
                    refs.add(new MultiResultMapReference(element, refRange, context, token));
                    if (comma == -1) {
                        break;
                    }
                    start = comma + 1;
                }
                return refs.toArray(PsiReference.EMPTY_ARRAY);
            }
        }
        return super.createReferences(value, element, context);
    }

    private boolean isMultiResultMapSupported(@NotNull ConvertContext context) {
        DomElement invocationElement = context.getInvocationElement();
        return !(invocationElement.getParent() instanceof ResultMap);
    }

    private class MultiResultMapReference extends PsiReferenceBase<PsiElement> {
        private final ConvertContext context;
        private final String token;

        private MultiResultMapReference(@NotNull PsiElement element,
                                        @NotNull TextRange rangeInElement,
                                        @NotNull ConvertContext context,
                                        @NotNull String token) {
            super(element, rangeInElement, false);
            this.context = context;
            this.token = token;
        }

        @Override
        public @Nullable PsiElement resolve() {
            if (token.isEmpty()) {
                return null;
            }
            return ResultMapConverter.super.fromString(token, context);
        }

        @Override
        public Object @NotNull [] getVariants() {
            Mapper contextMapper = MapperUtils.getMapper(context.getInvocationElement());
            Set<String> variants = new LinkedHashSet<>();
            for (Mapper mapper : MapperUtils.findMappers(context.getProject())) {
                for (IdDomElement ele : getComparisons(mapper, context)) {
                    variants.add(MapperUtils.getIdSignature(ele, contextMapper));
                }
            }
            return variants.toArray(new String[0]);
        }
    }

    @NotNull
    @Override
    public Collection<? extends IdDomElement> getComparisons(@Nullable Mapper mapper, ConvertContext context) {
        if (mapper==null){
            return Collections.emptyList();
        }
        DomElement invocationElement = context.getInvocationElement();
        if (isContextElementOfResultMap(mapper, invocationElement)) {
            return doFilterResultMapItself(mapper, (ResultMap) invocationElement.getParent());
        } else {
            return mapper.getResultMaps();
        }
    }

    private boolean isContextElementOfResultMap(Mapper mapper, DomElement invocationElement) {
        return MapperUtils.isMapperWithSameNamespace(MapperUtils.getMapper(invocationElement), mapper)
            && invocationElement.getParent() instanceof ResultMap;
    }

    private Collection<? extends IdDomElement> doFilterResultMapItself(Mapper mapper, final ResultMap resultMap) {
        return Collections2.filter(mapper.getResultMaps(), input -> !Objects.equals(MapperUtils.getId(input), MapperUtils.getId(resultMap)));
    }
}
