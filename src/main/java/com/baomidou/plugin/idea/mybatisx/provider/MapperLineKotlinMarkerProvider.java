package com.baomidou.plugin.idea.mybatisx.provider;

import com.baomidou.plugin.idea.mybatisx.provider.filter.AbstractElementFilter;
import com.baomidou.plugin.idea.mybatisx.service.KotlinService;
import com.baomidou.plugin.idea.mybatisx.util.Icons;
import com.baomidou.plugin.idea.mybatisx.util.StringUtils;
import com.intellij.codeInsight.daemon.LineMarkerInfo;
import com.intellij.codeInsight.daemon.LineMarkerProviderDescriptor;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.NotNullLazyValue;
import com.intellij.psi.PsiElement;
import com.intellij.psi.SmartPointerManager;
import com.intellij.psi.SmartPsiElementPointer;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.psi.KtClass;
import org.jetbrains.kotlin.psi.KtNamedFunction;

import javax.swing.*;
import java.util.Collection;
import java.util.Collections;

/**
 * Kotlin Mapper 接口与方法到 Mapper XML 的跳转图标提供器。
 * 采用 Fast Pass + 叶子节点锚定 + {@code MybatisMapperXmlIndex} O(1) 判定 + 延迟目标解析 + {@link DumbAware}。
 *
 * @author yanglin
 */
public class MapperLineKotlinMarkerProvider extends LineMarkerProviderDescriptor implements DumbAware {

    @Override
    @Nullable
    public LineMarkerInfo<?> getLineMarkerInfo(@NotNull PsiElement element) {
        // 仅拦截叶子节点，避免重复扫描复合 PSI 节点
        if (element.getFirstChild() != null) {
            return null;
        }
        PsiElement parent = element.getParent();
        if (parent instanceof KtClass ktClass) {
            if (!ktClass.isInterface() || element != ktClass.getNameIdentifier()) {
                return null;
            }
            return createKtClassMarker(element, ktClass);
        }
        if (parent instanceof KtNamedFunction ktFunction) {
            if (element != ktFunction.getNameIdentifier()) {
                return null;
            }
            return createKtFunctionMarker(element, ktFunction);
        }
        return null;
    }

    @Nullable
    private LineMarkerInfo<?> createKtClassMarker(@NotNull PsiElement leafAnchor, @NotNull KtClass ktClass) {
        Project project = ktClass.getProject();
        if (DumbService.isDumb(project)) {
            return DumbModeMapperMarkerHelper.createJavaOrKotlinClassMarker(
                leafAnchor,
                KotlinService.resolveCanonicalNamespace(ktClass)
            );
        }
        KotlinService kotlinService = KotlinService.getInstance(project);
        if (kotlinService == null || !kotlinService.hasMapperXml(ktClass)) {
            return null;
        }
        SmartPsiElementPointer<KtClass> pointer = SmartPointerManager.getInstance(project).createSmartPsiElementPointer(ktClass);
        NotNullLazyValue<Collection<? extends PsiElement>> lazyTargets = NotNullLazyValue.<Collection<? extends PsiElement>>lazy(() -> {
            KtClass targetClass = pointer.getElement();
            if (targetClass == null || !targetClass.isValid()) {
                return Collections.emptyList();
            }
            KotlinService service = KotlinService.getInstance(targetClass.getProject());
            if (service == null) {
                return Collections.emptyList();
            }
            return service.findMapperXmlTags(targetClass);
        });
        return AbstractElementFilter.createLazyXmlMarker(leafAnchor, lazyTargets);
    }

    @Nullable
    private LineMarkerInfo<?> createKtFunctionMarker(@NotNull PsiElement leafAnchor, @NotNull KtNamedFunction ktFunction) {
        Project project = ktFunction.getProject();
        if (DumbService.isDumb(project)) {
            KtClass parentClass = PsiTreeUtil.getParentOfType(ktFunction, KtClass.class);
            String methodName = ktFunction.getName();
            if (parentClass == null || !parentClass.isInterface() || StringUtils.isBlank(methodName)) {
                return null;
            }
            return DumbModeMapperMarkerHelper.createJavaOrKotlinMethodMarker(
                leafAnchor,
                KotlinService.resolveCanonicalNamespace(parentClass),
                methodName
            );
        }
        KotlinService kotlinService = KotlinService.getInstance(project);
        if (kotlinService == null || !kotlinService.hasStatement(ktFunction)) {
            return null;
        }
        SmartPsiElementPointer<KtNamedFunction> pointer = SmartPointerManager.getInstance(project).createSmartPsiElementPointer(ktFunction);
        NotNullLazyValue<Collection<? extends PsiElement>> lazyTargets = NotNullLazyValue.<Collection<? extends PsiElement>>lazy(() -> {
            KtNamedFunction targetFn = pointer.getElement();
            if (targetFn == null || !targetFn.isValid()) {
                return Collections.emptyList();
            }
            KotlinService service = KotlinService.getInstance(targetFn.getProject());
            if (service == null) {
                return Collections.emptyList();
            }
            return service.findStatementXmlTags(targetFn);
        });
        return AbstractElementFilter.createLazyXmlMarker(leafAnchor, lazyTargets);
    }

    @Override
    @NotNull
    public String getName() {
        return "MyBatisX Kotlin Mapper line marker";
    }

    @Override
    @NotNull
    public Icon getIcon() {
        return Icons.MAPPER_LINE_MARKER_ICON;
    }
}
