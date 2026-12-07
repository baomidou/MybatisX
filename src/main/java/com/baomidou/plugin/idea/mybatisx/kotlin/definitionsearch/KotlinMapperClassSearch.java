package com.baomidou.plugin.idea.mybatisx.kotlin.definitionsearch;

import com.baomidou.plugin.idea.mybatisx.service.KotlinService;
import com.intellij.openapi.application.QueryExecutorBase;
import com.intellij.psi.PsiElement;
import com.intellij.psi.search.searches.DefinitionsScopedSearch;
import com.intellij.psi.xml.XmlElement;
import com.intellij.util.Processor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.kotlin.psi.KtClass;
import org.jetbrains.kotlin.psi.KtNamedFunction;

/**
 * 定义 Kotlin Mapper 跳转到 Mapper.xml (支持 Ctrl+Alt+B / Go to Implementation)
 */
public class KotlinMapperClassSearch extends QueryExecutorBase<PsiElement, DefinitionsScopedSearch.SearchParameters> {

    public KotlinMapperClassSearch() {
        super(true);
    }

    @Override
    public void processQuery(@NotNull DefinitionsScopedSearch.SearchParameters queryParameters,
                             @NotNull Processor<? super PsiElement> consumer) {
        final PsiElement element = queryParameters.getElement();
        if (element instanceof KtNamedFunction ktNamedFunction) {
            KotlinService.getInstance(ktNamedFunction.getProject())
                .processKotlinMethod(ktNamedFunction, idDom -> {
                    XmlElement xmlElement = idDom.getXmlElement();
                    return xmlElement == null || consumer.process(xmlElement);
                });
        } else if (element instanceof KtClass ktClass && ktClass.isInterface()) {
            KotlinService.getInstance(ktClass.getProject())
                .processKotlinClass(ktClass, mapper -> {
                    XmlElement xmlElement = mapper.getXmlElement();
                    return xmlElement == null || consumer.process(xmlElement);
                });
        }
    }
}
