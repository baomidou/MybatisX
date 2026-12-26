package com.baomidou.plugin.idea.mybatisx.provider;

import com.baomidou.plugin.idea.mybatisx.dom.model.IdDomElement;
import com.baomidou.plugin.idea.mybatisx.dom.model.Mapper;
import com.baomidou.plugin.idea.mybatisx.provider.filter.AbstractElementFilter;
import com.baomidou.plugin.idea.mybatisx.provider.filter.EmptyAbstractElementFilter;
import com.baomidou.plugin.idea.mybatisx.service.JavaService;
import com.intellij.codeInsight.daemon.RelatedItemLineMarkerInfo;
import com.intellij.codeInsight.daemon.RelatedItemLineMarkerProvider;
import com.intellij.openapi.project.DumbService;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiMethod;
import com.intellij.util.CommonProcessors;
import com.intellij.util.xml.DomElement;
import org.jetbrains.annotations.NotNull;

import java.util.Collection;

/**
 * The type Mapper line marker provider.
 *
 * @author yanglin
 */
public class MapperLineMarkerProvider extends RelatedItemLineMarkerProvider {

    @Override
    protected void collectNavigationMarkers(@NotNull PsiElement element, @NotNull Collection<? super RelatedItemLineMarkerInfo<?>> result) {
        if (DumbService.isDumb(element.getProject())) {
            return;
        }
        AbstractElementFilter filter = determineElementFilter(element);
        filter.collectNavigationMarkers(element, result);
    }

    @NotNull
    private AbstractElementFilter determineElementFilter(@NotNull PsiElement element) {
        AbstractElementFilter filter = null;
        // 只有接口才可能是 Mapper，非接口直接跳过，避免任何 XML 检索
        if (element instanceof PsiClass psiClass) {
            if (psiClass.isInterface() && !psiClass.isAnnotationType()) {
                filter = new PsiClassAbstractElementFilter();
            }
        }
        if (filter == null && element instanceof PsiMethod psiMethod) {
            PsiClass containingClass = psiMethod.getContainingClass();
            // default 方法不产生跳转到 xml 的 marker
            if (containingClass != null && containingClass.isInterface() && !containingClass.isAnnotationType()
                && !psiMethod.hasModifierProperty(com.intellij.psi.PsiModifier.DEFAULT) && psiMethod.getBody() == null) {
                filter = new PsiMethodAbstractElementFilter();
            }
        }
        if (filter == null) {
            filter = new EmptyAbstractElementFilter();
        }
        return filter;
    }


    /**
     * PsiClass过滤器
     */
    private static class PsiClassAbstractElementFilter extends AbstractElementFilter {

        @Override
        protected Collection<? extends DomElement> getResults(@NotNull PsiElement element) {
            // 可跳转的节点加入跳转标识
            CommonProcessors.CollectProcessor<Mapper> processor = new CommonProcessors.CollectProcessor<>();
            JavaService.getInstance(element.getProject()).processClass((PsiClass) element, processor);
            return processor.getResults();
        }

    }

    /**
     * PsiMethod 过滤器
     */
    private static class PsiMethodAbstractElementFilter extends AbstractElementFilter {

        @Override
        protected Collection<? extends DomElement> getResults(@NotNull PsiElement element) {
            CommonProcessors.CollectProcessor<IdDomElement> processor = new CommonProcessors.CollectProcessor<>();
            JavaService instance = JavaService.getInstance(element.getProject());
            if (instance != null) {
                instance.processMethod(((PsiMethod) element), processor);
            }

            return processor.getResults();
        }

    }
}
