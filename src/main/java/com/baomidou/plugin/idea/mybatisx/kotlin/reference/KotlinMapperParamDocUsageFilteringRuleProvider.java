package com.baomidou.plugin.idea.mybatisx.kotlin.reference;

import com.baomidou.plugin.idea.mybatisx.reference.MapperParamDocUsageFilteringRuleProvider;
import com.baomidou.plugin.idea.mybatisx.reference.MapperParameterReferenceSearch;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.usages.PsiElementUsageTarget;
import com.intellij.usages.Usage;
import com.intellij.usages.UsageTarget;
import com.intellij.usages.rules.PsiElementUsage;
import com.intellij.usages.rules.UsageFilteringRule;
import com.intellij.usages.rules.UsageFilteringRuleProvider;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.kotlin.kdoc.psi.impl.KDocTag;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtParameter;

import java.util.Collection;
import java.util.Collections;

/**
 * Hides KDoc {@code @param} tag usages and duplicate injected SQL placeholder usages
 * when viewing usages of a bound Kotlin MyBatis Mapper function parameter in Find Usages / Show Usages.
 */
public class KotlinMapperParamDocUsageFilteringRuleProvider implements UsageFilteringRuleProvider {

    private static final UsageFilteringRule RULE = new KotlinMapperParamDocUsageFilteringRule();

    @Override
    public @NotNull Collection<? extends UsageFilteringRule> getApplicableRules(@NotNull Project project) {
        return Collections.emptyList();
    }

    @Override
    @SuppressWarnings("deprecation")
    public UsageFilteringRule @NotNull [] getActiveRules(@NotNull Project project) {
        return new UsageFilteringRule[]{RULE};
    }

    static final class KotlinMapperParamDocUsageFilteringRule implements UsageFilteringRule {

        @Override
        public @NotNull String getRuleId() {
            return "mybatisx.hideKotlinMapperParamDocUsages";
        }

        @Override
        public boolean isVisible(@NotNull Usage usage, UsageTarget @NotNull [] targets) {
            if (!(usage instanceof PsiElementUsage elementUsage)) {
                return true;
            }
            PsiElement usageElement = elementUsage.getElement();
            if (usageElement == null || !usageElement.isValid()) {
                return true;
            }
            if (!hasBoundKotlinMapperParameterTarget(targets)) {
                return true;
            }
            if (isKDocParamTag(usageElement)) {
                return false;
            }
            return !MapperParamDocUsageFilteringRuleProvider
                .isDuplicateInjectedXmlPlaceholderUsage(usageElement, elementUsage.getReferenceClass());
        }

        private static boolean hasBoundKotlinMapperParameterTarget(UsageTarget @NotNull [] targets) {
            if (targets.length == 0) {
                return false;
            }
            for (UsageTarget target : targets) {
                if (!(target instanceof PsiElementUsageTarget psiTarget)) {
                    continue;
                }
                if (!(psiTarget.getElement() instanceof KtParameter ktParameter) || ktParameter.hasValOrVar()) {
                    continue;
                }
                KtNamedFunction ktFunction = PsiTreeUtil.getParentOfType(ktParameter, KtNamedFunction.class);
                if (ktFunction == null || ktFunction.hasBody() || !ktFunction.getValueParameters().contains(ktParameter)) {
                    continue;
                }
                PsiParameter psiParameter = KotlinMapperParameterReferenceSearch.resolvePsiParameter(ktParameter);
                if (psiParameter == null) {
                    continue;
                }
                PsiMethod method = PsiTreeUtil.getParentOfType(psiParameter, PsiMethod.class);
                if (method != null && MapperParameterReferenceSearch.isBoundMapperMethod(method)) {
                    return true;
                }
            }
            return false;
        }

        static boolean isKDocParamTag(@NotNull PsiElement element) {
            KDocTag kdocTag = PsiTreeUtil.getParentOfType(element, KDocTag.class, false);
            return kdocTag != null && "param".equals(kdocTag.getName());
        }
    }
}
