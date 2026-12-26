package com.baomidou.plugin.idea.mybatisx.provider;

import com.baomidou.plugin.idea.mybatisx.annotation.Annotation;
import com.baomidou.plugin.idea.mybatisx.index.MybatisMapperXmlIndex;
import com.baomidou.plugin.idea.mybatisx.model.MapperNamespace;
import com.baomidou.plugin.idea.mybatisx.util.Icons;
import com.baomidou.plugin.idea.mybatisx.util.JavaUtils;
import com.baomidou.plugin.idea.mybatisx.util.StringUtils;
import com.intellij.codeInsight.daemon.LineMarkerInfo;
import com.intellij.codeInsight.daemon.LineMarkerProviderDescriptor;
import com.intellij.codeInsight.navigation.NavigationGutterIconBuilder;
import com.intellij.openapi.editor.markup.GutterIconRenderer;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiAnnotation;
import com.intellij.psi.PsiAnnotationMemberValue;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiIdentifier;
import com.intellij.psi.PsiType;
import com.intellij.psi.impl.source.PsiClassReferenceType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.*;
import java.util.Optional;

/**
 * The type Injection line marker provider.
 * 升级为 Fast Pass + 叶子 {@link PsiIdentifier} 锚定 + 直接 {@code resolve()} + O(1) {@link MybatisMapperXmlIndex} 判定。
 *
 * @author yanglin
 */
public class InjectionLineMarkerProvider extends LineMarkerProviderDescriptor {

    @Override
    @Nullable
    public LineMarkerInfo<?> getLineMarkerInfo(@NotNull PsiElement element) {
        if (!(element instanceof PsiIdentifier)) {
            return null;
        }
        PsiElement parent = element.getParent();
        if (!(parent instanceof PsiField field) || element != field.getNameIdentifier()) {
            return null;
        }
        Project project = element.getProject();
        if (DumbService.isDumb(project) || !isTargetField(field)) {
            return null;
        }

        PsiType type = field.getType();
        if (!(type instanceof PsiClassReferenceType refType)) {
            return null;
        }

        PsiClass psiClass = refType.resolve();
        if (psiClass == null || !psiClass.isInterface() || psiClass.isAnnotationType()) {
            return null;
        }

        String canonicalNs = MapperNamespace.fromPsiClass(psiClass).getCanonicalName();
        if (canonicalNs.isEmpty() || !MybatisMapperXmlIndex.hasMapper(project, canonicalNs)) {
            return null;
        }

        NavigationGutterIconBuilder<PsiElement> builder =
            NavigationGutterIconBuilder.create(Icons.STATEMENT_LINE_MARKER_ICON)
                .setAlignment(GutterIconRenderer.Alignment.CENTER)
                .setTarget(psiClass)
                .setTooltipTitle("Data access object found - " + psiClass.getQualifiedName());
        return builder.createLineMarkerInfo(element);
    }

    @Override
    @NotNull
    public String getName() {
        return "MyBatisX Mapper injection line marker";
    }

    @Override
    @NotNull
    public Icon getIcon() {
        return Icons.STATEMENT_LINE_MARKER_ICON;
    }

    private boolean isTargetField(PsiField field) {
        if (JavaUtils.isAnnotationPresent(field, Annotation.AUTOWIRED)) {
            return true;
        }
        Optional<PsiAnnotation> resourceAnno = JavaUtils.getPsiAnnotation(field, Annotation.RESOURCE);
        if (resourceAnno.isPresent()) {
            PsiAnnotationMemberValue nameValue = resourceAnno.get().findAttributeValue("name");
            if (nameValue == null) {
                return true;
            } else {
                String name = nameValue.getText().replace("\"", "");
                return StringUtils.isBlank(name) || name.equals(field.getName());
            }
        }
        return false;
    }

}
