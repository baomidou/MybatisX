package com.baomidou.plugin.idea.mybatisx.provider.filter;

import com.baomidou.plugin.idea.mybatisx.provider.GotoMapperXmlSchemaTypePresentationProvider;
import com.baomidou.plugin.idea.mybatisx.util.Icons;
import com.baomidou.plugin.idea.mybatisx.util.MapperUtils;
import com.intellij.codeInsight.daemon.RelatedItemLineMarkerInfo;
import com.intellij.codeInsight.navigation.NavigationGutterIconBuilder;
import com.intellij.ide.util.PsiElementListCellRenderer;
import com.intellij.openapi.editor.markup.GutterIconRenderer;
import com.intellij.openapi.util.NotNullLazyValue;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiNameIdentifierOwner;
import com.intellij.psi.impl.source.xml.XmlTagImpl;
import com.intellij.psi.xml.XmlTag;
import com.intellij.util.xml.DomElement;
import org.jetbrains.annotations.NotNull;

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

public abstract class AbstractElementFilter {

    protected abstract Collection<? extends DomElement> getResults(@NotNull PsiElement element);

    public void collectNavigationMarkers(@NotNull PsiElement element, @NotNull Collection<? super RelatedItemLineMarkerInfo<?>> result) {
        final Collection<? extends DomElement> results = getResults(element);
        if (!results.isEmpty()) {
            final List<XmlTag> xmlTags = results.stream().map(DomElement::getXmlTag).collect(Collectors.toList());
            NavigationGutterIconBuilder<PsiElement> builder =
                NavigationGutterIconBuilder.create(Icons.MAPPER_LINE_MARKER_ICON)
                    .setCellRenderer(new MapperXmlCellRenderer())
                    .setAlignment(GutterIconRenderer.Alignment.CENTER)
                    .setTargets(xmlTags)
                    .setTooltipTitle("Navigation to target in mapper xml");
            final PsiElement targetMarkerInfo = Objects.requireNonNull(((PsiNameIdentifierOwner) element).getNameIdentifier());
            result.add(builder.createLineMarkerInfo(targetMarkerInfo));
        }
    }

    /**
     * 构造延迟解析目标的 Mapper XML 跳转图标信息：渲染图标时零 XML/DOM 加载，点击或调用 Related Symbol 时再按需解析。
     */
    @NotNull
    public static RelatedItemLineMarkerInfo<PsiElement> createLazyXmlMarker(
        @NotNull PsiElement leafAnchor,
        @NotNull NotNullLazyValue<Collection<? extends PsiElement>> lazyTargets
    ) {
        NavigationGutterIconBuilder<PsiElement> builder =
            NavigationGutterIconBuilder.create(Icons.MAPPER_LINE_MARKER_ICON)
                .setCellRenderer(new MapperXmlCellRenderer())
                .setAlignment(GutterIconRenderer.Alignment.CENTER)
                .setTargets(lazyTargets)
                .setTooltipText("Navigation to target in mapper xml")
                .setTooltipTitle("Navigation to target in mapper xml");
        return builder.createLineMarkerInfo(leafAnchor);
    }

    public static class MapperXmlCellRenderer extends PsiElementListCellRenderer<PsiElement> {
        @Override
        public String getElementText(PsiElement element) {
            if (element instanceof XmlTagImpl xmlTag && MapperUtils.isElementWithinMybatisFile(xmlTag)) {
                return GotoMapperXmlSchemaTypePresentationProvider.getContainerText(xmlTag);
            }
            return element.getContainingFile().getName();
        }

        @Override
        public String getContainerText(PsiElement element, String pattern) {
            return null;
        }
    }
}
