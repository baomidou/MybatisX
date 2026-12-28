package com.baomidou.plugin.idea.mybatisx.reference;

import com.baomidou.plugin.idea.mybatisx.util.DomUtils;
import com.intellij.lang.injection.InjectedLanguageManager;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.PsiReference;
import com.intellij.psi.javadoc.PsiDocTag;
import com.intellij.psi.util.PsiTreeUtil;
import com.intellij.psi.xml.XmlText;
import com.intellij.usages.PsiElementUsageTarget;
import com.intellij.usages.Usage;
import com.intellij.usages.UsageTarget;
import com.intellij.usages.rules.PsiElementUsage;
import com.intellij.usages.rules.UsageFilteringRule;
import com.intellij.usages.rules.UsageFilteringRuleProvider;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.Collections;

/**
 * Hides Javadoc {@code @param} tag usages and duplicate injected SQL placeholder usages
 * when viewing usages of a bound MyBatis Mapper method parameter in Find Usages / Show Usages.
 */
public class MapperParamDocUsageFilteringRuleProvider implements UsageFilteringRuleProvider {

    private static final UsageFilteringRule RULE = new MapperParamDocUsageFilteringRule();

    @Override
    public @NotNull Collection<? extends UsageFilteringRule> getApplicableRules(@NotNull Project project) {
        return Collections.emptyList();
    }

    @Override
    @SuppressWarnings("deprecation")
    public UsageFilteringRule @NotNull [] getActiveRules(@NotNull Project project) {
        return new UsageFilteringRule[]{RULE};
    }

    public static boolean isDuplicateInjectedXmlPlaceholderUsage(@NotNull PsiElement usageElement,
                                                                 @Nullable Class<? extends PsiReference> referenceClass) {
        Project project = usageElement.getProject();
        if (DumbService.isDumb(project)) {
            return false;
        }
        PsiFile file = usageElement.getContainingFile();
        if (file == null) {
            return false;
        }
        InjectedLanguageManager injectedManager = InjectedLanguageManager.getInstance(project);
        if (!injectedManager.isInjectedFragment(file)) {
            return false;
        }
        PsiElement host = injectedManager.getInjectionHost(usageElement);
        if (!(host instanceof XmlText xmlText)) {
            return false;
        }
        if (!DomUtils.isMybatisFile(xmlText.getContainingFile())) {
            return false;
        }
        // ContextHashMarkReferenceContributor already attaches the exact same reference on the host XmlText.
        if (referenceClass != null && ContextHashMarkReferenceContributor.HashMarkPsiReference.class.isAssignableFrom(referenceClass)) {
            return true;
        }
        String text = usageElement.getText();
        return text != null && HashMarkPlaceholderParser.hasPlaceholder(text);
    }

    static final class MapperParamDocUsageFilteringRule implements UsageFilteringRule {

        @Override
        public @NotNull String getRuleId() {
            return "mybatisx.hideMapperParamDocUsages";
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
            if (!hasBoundMapperParameterTarget(targets)) {
                return true;
            }
            if (isJavaDocParamTag(usageElement)) {
                return false;
            }
            return !isDuplicateInjectedXmlPlaceholderUsage(usageElement, elementUsage.getReferenceClass());
        }

        private static boolean hasBoundMapperParameterTarget(UsageTarget @NotNull [] targets) {
            if (targets.length == 0) {
                return false;
            }
            for (UsageTarget target : targets) {
                if (!(target instanceof PsiElementUsageTarget psiTarget)) {
                    continue;
                }
                PsiElement targetElement = psiTarget.getElement();
                if (targetElement instanceof PsiParameter psiParameter) {
                    PsiMethod method = PsiTreeUtil.getParentOfType(psiParameter, PsiMethod.class);
                    if (method != null && MapperParameterReferenceSearch.isBoundMapperMethod(method)) {
                        return true;
                    }
                }
            }
            return false;
        }

        static boolean isJavaDocParamTag(@NotNull PsiElement element) {
            PsiDocTag docTag = PsiTreeUtil.getParentOfType(element, PsiDocTag.class, false);
            return docTag != null && "param".equals(docTag.getName());
        }
    }
}
