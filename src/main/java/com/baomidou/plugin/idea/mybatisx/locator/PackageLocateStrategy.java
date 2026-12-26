package com.baomidou.plugin.idea.mybatisx.locator;

import com.baomidou.plugin.idea.mybatisx.index.MybatisMapperXmlIndex;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaFile;
import org.jetbrains.annotations.NotNull;

/**
 * The type Package locate strategy.
 *
 * @author yanglin
 */
public class PackageLocateStrategy extends LocateStrategy {

    @Override
    public boolean apply(@NotNull PsiClass clazz) {
        Project project = clazz.getProject();
        if (DumbService.isDumb(project)) {
            return false;
        }
        PsiFile containingFile = clazz.getContainingFile();
        if (!(containingFile instanceof PsiJavaFile javaFile)) {
            return false;
        }
        String packageName = javaFile.getPackageName();
        return MybatisMapperXmlIndex.getAllMapperPackageNames(project).contains(packageName);
    }

}
