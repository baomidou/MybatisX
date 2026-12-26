package com.baomidou.plugin.idea.mybatisx.kotlin.reference;

import com.baomidou.plugin.idea.mybatisx.kotlin.util.KotlinPsiUtils;
import com.baomidou.plugin.idea.mybatisx.reference.MapperParameterReferenceSearch;
import com.intellij.openapi.application.QueryExecutorBase;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.PsiReference;
import com.intellij.psi.search.searches.ReferencesSearch;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.util.Processor;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtParameter;

import java.util.List;
import java.util.Optional;

/**
 * Enables reverse navigation (Find Usages / Show Usages / Ctrl+Click) from Kotlin Mapper
 * {@link KtParameter}s to bound Mapper XML {@code #{...}}, {@code ${...}}, and dynamic SQL attributes.
 */
public class KotlinMapperParameterReferenceSearch extends QueryExecutorBase<PsiReference, ReferencesSearch.SearchParameters> {

    public KotlinMapperParameterReferenceSearch() {
        super(true);
    }

    @Override
    public void processQuery(@NotNull ReferencesSearch.SearchParameters queryParameters,
                             @NotNull Processor<? super PsiReference> consumer) {
        if (!(queryParameters.getElementToSearch() instanceof KtParameter ktParameter)) {
            return;
        }
        PsiParameter psiParameter = resolvePsiParameter(ktParameter);
        if (psiParameter == null) {
            return;
        }
        MapperParameterReferenceSearch.searchForParameter(
            psiParameter,
            ktParameter,
            queryParameters.getEffectiveSearchScope(),
            consumer
        );
    }

    static @Nullable PsiParameter resolvePsiParameter(@NotNull KtParameter ktParameter) {
        if (ktParameter.hasValOrVar()) {
            return null;
        }
        KtNamedFunction ktFunction = PsiTreeUtil.getParentOfType(ktParameter, KtNamedFunction.class);
        if (ktFunction == null) {
            return null;
        }
        List<KtParameter> valueParams = ktFunction.getValueParameters();
        int index = valueParams.indexOf(ktParameter);
        if (index < 0) {
            return null;
        }
        Optional<PsiMethod> psiMethodOpt = KotlinPsiUtils.toPsiMethod(ktFunction);
        if (psiMethodOpt.isEmpty()) {
            return null;
        }
        PsiParameter[] javaParams = psiMethodOpt.get().getParameterList().getParameters();
        return index < javaParams.length ? javaParams[index] : null;
    }
}
