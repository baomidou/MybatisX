package com.baomidou.plugin.idea.mybatisx.provider;

import com.baomidou.plugin.idea.mybatisx.provider.filter.AbstractElementFilter;
import com.baomidou.plugin.idea.mybatisx.service.JavaService;
import com.baomidou.plugin.idea.mybatisx.util.Icons;
import com.intellij.codeInsight.daemon.LineMarkerInfo;
import com.intellij.codeInsight.daemon.LineMarkerProviderDescriptor;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.NotNullLazyValue;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiIdentifier;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.SmartPointerManager;
import com.intellij.psi.SmartPsiElementPointer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.*;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;

/**
 * Java Mapper 接口与方法到 Mapper XML 的跳转图标提供器。
 * <p>
 * 性能设计：
 * <ul>
 *     <li>继承 {@link LineMarkerProviderDescriptor} 在 Fast Pass ({@link #getLineMarkerInfo}) 直接返回，优先渲染可见区域；</li>
 *     <li>仅锚定叶子节点 {@link PsiIdentifier}，95%+ 无关 PSI 节点单次 instanceof 即短路；</li>
 *     <li>Smart Mode 基于 {@code MybatisMapperXmlIndex} 做 O(1) 判定 + {@link NotNullLazyValue} 延迟解析目标 XML；</li>
 *     <li>实现 {@link DumbAware}，建索引期间通过热缓存与轻量文本核验提前渲染并支持跳转。</li>
 * </ul>
 *
 * @author yanglin
 */
public class MapperLineMarkerProvider extends LineMarkerProviderDescriptor implements DumbAware {

    @Override
    @Nullable
    public LineMarkerInfo<?> getLineMarkerInfo(@NotNull PsiElement element) {
        if (!(element instanceof PsiIdentifier)) {
            return null;
        }
        PsiElement parent = element.getParent();
        if (parent instanceof PsiClass psiClass) {
            if (element != psiClass.getNameIdentifier() || !psiClass.isInterface() || psiClass.isAnnotationType()) {
                return null;
            }
            return createClassLineMarker(element, psiClass);
        }
        if (parent instanceof PsiMethod psiMethod) {
            if (element != psiMethod.getNameIdentifier()) {
                return null;
            }
            PsiClass containingClass = psiMethod.getContainingClass();
            // default / static / 带方法体方法不产生跳转到 xml 的 marker
            if (containingClass == null
                || !containingClass.isInterface()
                || containingClass.isAnnotationType()
                || psiMethod.hasModifierProperty(PsiModifier.DEFAULT)
                || psiMethod.getBody() != null) {
                return null;
            }
            return createMethodLineMarker(element, containingClass, psiMethod);
        }
        return null;
    }

    @Nullable
    private LineMarkerInfo<?> createClassLineMarker(@NotNull PsiElement leafAnchor, @NotNull PsiClass psiClass) {
        Project project = psiClass.getProject();
        if (DumbService.isDumb(project)) {
            String canonicalNs = buildCanonicalNameWithoutIndex(psiClass);
            return DumbModeMapperMarkerHelper.createJavaOrKotlinClassMarker(leafAnchor, canonicalNs);
        }
        JavaService javaService = JavaService.getInstance(project);
        if (javaService == null || !javaService.hasMapperXml(psiClass)) {
            return null;
        }
        SmartPsiElementPointer<PsiClass> pointer = SmartPointerManager.getInstance(project).createSmartPsiElementPointer(psiClass);
        NotNullLazyValue<Collection<? extends PsiElement>> lazyTargets = NotNullLazyValue.<Collection<? extends PsiElement>>lazy(() -> {
            PsiClass targetClass = pointer.getElement();
            if (targetClass == null || !targetClass.isValid()) {
                return Collections.emptyList();
            }
            JavaService service = JavaService.getInstance(targetClass.getProject());
            if (service == null) {
                return Collections.emptyList();
            }
            return service.findMapperXmlTags(targetClass);
        });
        return AbstractElementFilter.createLazyXmlMarker(leafAnchor, lazyTargets);
    }

    @Nullable
    private LineMarkerInfo<?> createMethodLineMarker(@NotNull PsiElement leafAnchor,
                                                     @NotNull PsiClass containingClass,
                                                     @NotNull PsiMethod psiMethod) {
        Project project = psiMethod.getProject();
        if (DumbService.isDumb(project)) {
            String canonicalNs = buildCanonicalNameWithoutIndex(containingClass);
            return DumbModeMapperMarkerHelper.createJavaOrKotlinMethodMarker(leafAnchor, canonicalNs, psiMethod.getName());
        }
        JavaService javaService = JavaService.getInstance(project);
        if (javaService == null || !javaService.hasStatement(psiMethod)) {
            return null;
        }
        SmartPsiElementPointer<PsiMethod> pointer = SmartPointerManager.getInstance(project).createSmartPsiElementPointer(psiMethod);
        NotNullLazyValue<Collection<? extends PsiElement>> lazyTargets = NotNullLazyValue.<Collection<? extends PsiElement>>lazy(() -> {
            PsiMethod targetMethod = pointer.getElement();
            if (targetMethod == null || !targetMethod.isValid()) {
                return Collections.emptyList();
            }
            JavaService service = JavaService.getInstance(targetMethod.getProject());
            if (service == null) {
                return Collections.emptyList();
            }
            return service.findStatementXmlTags(targetMethod);
        });
        return AbstractElementFilter.createLazyXmlMarker(leafAnchor, lazyTargets);
    }

    /**
     * 纯当前文件 PSI 拼接规范类名（含内部类 Outer.Inner），零索引访问，安全用于 Dumb Mode。
     */
    @NotNull
    private static String buildCanonicalNameWithoutIndex(@NotNull PsiClass psiClass) {
        Deque<String> classNames = new ArrayDeque<>(2);
        PsiClass current = psiClass;
        while (current != null) {
            String name = current.getName();
            if (name == null || name.isEmpty()) {
                return "";
            }
            classNames.addFirst(name);
            current = current.getContainingClass();
        }
        StringBuilder sb = new StringBuilder();
        PsiFile file = psiClass.getContainingFile();
        if (file instanceof PsiJavaFile javaFile) {
            String pkg = javaFile.getPackageName();
            if (!pkg.isEmpty()) {
                sb.append(pkg).append('.');
            }
        }
        boolean first = true;
        for (String name : classNames) {
            if (!first) {
                sb.append('.');
            }
            sb.append(name);
            first = false;
        }
        return sb.toString();
    }

    @Override
    @NotNull
    public String getName() {
        return "MyBatisX Mapper line marker";
    }

    @Override
    @NotNull
    public Icon getIcon() {
        return Icons.MAPPER_LINE_MARKER_ICON;
    }
}
