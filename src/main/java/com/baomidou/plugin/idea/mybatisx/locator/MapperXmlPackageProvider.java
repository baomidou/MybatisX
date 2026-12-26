package com.baomidou.plugin.idea.mybatisx.locator;

import com.baomidou.plugin.idea.mybatisx.index.MybatisMapperXmlIndex;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ProjectRootManager;
import com.intellij.openapi.util.Key;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiPackage;
import com.intellij.psi.util.CachedValue;
import com.intellij.psi.util.CachedValueProvider;
import com.intellij.psi.util.CachedValuesManager;
import org.jetbrains.annotations.NotNull;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * The type Mapper xml package provider.
 * 基于 {@link MybatisMapperXmlIndex} 与项目级缓存提供 Mapper 包集合，避免每次检查全量扫描 XML 与查类。
 *
 * @author yanglin
 */
public class MapperXmlPackageProvider extends PackageProvider {

    private static final Key<CachedValue<Set<PsiPackage>>> MAPPER_PACKAGES_KEY =
        Key.create("mybatisx.mapperXmlPsiPackages");

    @NotNull
    @Override
    public Set<PsiPackage> getPackages(@NotNull Project project) {
        if (DumbService.isDumb(project)) {
            return Collections.emptySet();
        }
        return CachedValuesManager.getManager(project).getCachedValue(project, MAPPER_PACKAGES_KEY, () -> {
            Set<String> packageNames = MybatisMapperXmlIndex.getAllMapperPackageNames(project);
            if (packageNames.isEmpty()) {
                return CachedValueProvider.Result.create(
                    Collections.emptySet(),
                    MybatisMapperXmlIndex.getModificationTracker(project),
                    ProjectRootManager.getInstance(project)
                );
            }
            JavaPsiFacade javaPsiFacade = JavaPsiFacade.getInstance(project);
            Set<PsiPackage> res = new HashSet<>(packageNames.size());
            for (String packageName : packageNames) {
                ProgressManager.checkCanceled();
                PsiPackage pkg = javaPsiFacade.findPackage(packageName);
                if (pkg != null) {
                    res.add(pkg);
                }
            }
            return CachedValueProvider.Result.create(
                Collections.unmodifiableSet(res),
                MybatisMapperXmlIndex.getModificationTracker(project),
                ProjectRootManager.getInstance(project)
            );
        }, false);
    }

}
