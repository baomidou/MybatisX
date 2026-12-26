package com.baomidou.plugin.idea.mybatisx.provider;

import com.intellij.codeInsight.daemon.LineMarkerInfo;
import com.intellij.codeInsight.daemon.LineMarkerProviderDescriptor;
import com.intellij.codeInsight.navigation.NavigationGutterIconBuilder;
import com.intellij.codeInspection.InspectionsBundle;
import com.intellij.navigation.GotoRelatedItem;
import com.intellij.psi.PsiElement;
import com.intellij.util.NotNullFunction;
import com.intellij.util.containers.ContainerUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.*;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * The type Simple line marker provider.
 * 升级为继承 {@link LineMarkerProviderDescriptor}，默认在 Fast Pass ({@link #getLineMarkerInfo}) 返回
 * {@code RelatedItemLineMarkerInfo}，同时保留 {@code Goto Related Symbol} 与 Gutter Icon 设置项支持。
 *
 * @param <F> the type parameter
 * @param <T> the type parameter
 * @author yanglin
 */
public abstract class SimpleLineMarkerProvider<F extends PsiElement, T extends PsiElement> extends LineMarkerProviderDescriptor {
    protected static final NotNullFunction<PsiElement, Collection<? extends PsiElement>> DEFAULT_PSI_CONVERTOR =
        ContainerUtil::createMaybeSingletonList;
    protected static final NotNullFunction<PsiElement, Collection<? extends GotoRelatedItem>> PSI_GOTO_RELATED_ITEM_PROVIDER =
        dom -> List.of(new GotoRelatedItem(dom, InspectionsBundle.message("xml.goto.group")));

    @Override
    @Nullable
    @SuppressWarnings("unchecked")
    public LineMarkerInfo<?> getLineMarkerInfo(@NotNull PsiElement element) {
        if (!isTheElement(element)) {
            return null;
        }
        Optional<? extends T[]> processResult = apply((F) element);
        if (processResult.isEmpty()) {
            return null;
        }
        T[] arrays = processResult.get();
        if (arrays.length == 0) {
            return null;
        }
        NavigationGutterIconBuilder<T> navigationGutterIconBuilder =
            NavigationGutterIconBuilder.create(getIcon(), DEFAULT_PSI_CONVERTOR, PSI_GOTO_RELATED_ITEM_PROVIDER);
        navigationGutterIconBuilder.setTooltipTitle(getTooltip(arrays[0], element));
        navigationGutterIconBuilder.setTargets(arrays);
        return navigationGutterIconBuilder.createLineMarkerInfo(element);
    }

    /**
     * Is the element boolean.
     *
     * @param element the element
     * @return the boolean
     */
    public abstract boolean isTheElement(@NotNull PsiElement element);

    /**
     * Apply optional.
     *
     * @param from the from
     * @return the optional
     */
    public abstract Optional<? extends T[]> apply(@NotNull F from);

    /**
     * Gets icon.
     *
     * @return the icon
     */
    @Override
    @NotNull
    public abstract Icon getIcon();

    @NotNull
    public abstract String getTooltip(T array, @NotNull PsiElement target);
}
