package com.baomidou.plugin.idea.mybatisx.reference;

import com.baomidou.plugin.idea.mybatisx.index.MybatisMapperXmlIndex;
import com.baomidou.plugin.idea.mybatisx.service.JavaService;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiAnonymousClass;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.PsiParameter;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.search.SearchScope;
import com.intellij.psi.search.UseScopeEnlarger;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Expands the default IntelliJ use scope of:
 * <ul>
 *     <li>Mapper method {@link PsiParameter}s (whose default scope is limited to the Java method) to include
 *         the bound Mapper XML files, enabling Ctrl+Click / Ctrl+B / Find Usages into XML {@code #{...}},
 *         {@code ${...}}, and dynamic SQL attributes.</li>
 *     <li>Non-public, non-static POJO/DTO {@link PsiField}s (whose default scope is limited to the declaring
 *         class or package) to include indexed Mapper XML files so fields referenced via {@code #{param.field}},
 *         {@code ${param.field}}, {@code #{field}}, {@code <if test="...">}, and {@code <result property="...">}
 *         support bidirectional navigation and Find Usages.</li>
 * </ul>
 */
public class MapperElementUseScopeEnlarger extends UseScopeEnlarger {

    @Override
    public @Nullable SearchScope getAdditionalUseScope(@NotNull PsiElement element) {
        Project project = element.getProject();
        if (DumbService.isDumb(project)) {
            return null;
        }
        if (element instanceof PsiParameter psiParameter) {
            PsiMethod method = PsiTreeUtil.getParentOfType(psiParameter, PsiMethod.class);
            if (method == null) {
                return null;
            }
            List<VirtualFile> files = JavaService.getInstance(project).findStatementFiles(method);
            return files.isEmpty() ? null : GlobalSearchScope.filesScope(project, files);
        }
        if (element instanceof PsiField psiField) {
            if (psiField.hasModifierProperty(PsiModifier.PUBLIC)
                || psiField.hasModifierProperty(PsiModifier.PROTECTED)
                || psiField.hasModifierProperty(PsiModifier.STATIC)) {
                return null;
            }
            PsiClass containingClass = psiField.getContainingClass();
            if (containingClass == null
                || containingClass instanceof PsiAnonymousClass
                || containingClass.isInterface()
                || containingClass.isAnnotationType()) {
                return null;
            }
            GlobalSearchScope scope = MybatisMapperXmlIndex.getAllMapperFilesScope(project);
            return GlobalSearchScope.EMPTY_SCOPE.equals(scope) ? null : scope;
        }
        return null;
    }
}
