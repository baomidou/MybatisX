package com.baomidou.plugin.idea.mybatisx.provider;

import com.baomidou.plugin.idea.mybatisx.index.MybatisMapperXmlIndex;
import com.baomidou.plugin.idea.mybatisx.model.MapperNamespace;
import com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings;
import com.baomidou.plugin.idea.mybatisx.util.Icons;
import com.baomidou.plugin.idea.mybatisx.util.MapperUtils;
import com.intellij.ide.IconProvider;
import com.intellij.lang.Language;
import com.intellij.lang.java.JavaLanguage;
import com.intellij.openapi.project.DumbService;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.*;

/**
 * mapper.xml 和 mapperClass 的文件图标修改为骚气的小鸟
 */
public class XmlAndMapperIconProvider extends IconProvider {
    private volatile MybatisXSettings instance;

    @NotNull
    private MybatisXSettings getInstance() {
        if (instance == null) {
            synchronized (XmlAndMapperIconProvider.class) {
                if (instance == null) {
                    instance = MybatisXSettings.getInstance();
                }
            }
        }
        return instance;
    }

    @Override
    public @Nullable
    Icon getIcon(@NotNull PsiElement element, int flags) {
        if (isDefaultIcon()) {
            return null;
        }
        if (isMapperClass(element)) {
            return Icons.STATEMENT_LINE_MARKER_ICON;
        }
        if (MapperUtils.isElementWithinMybatisFile(element)) {
            return Icons.MAPPER_LINE_MARKER_ICON;
        }
        return null;
    }

    /**
     * XML 和 Mapper 都使用默认图标
     */
    private boolean isDefaultIcon() {
        return getInstance().getMapperIcon() != null &&
            MybatisXSettings.MapperIcon.DEFAULT.name()
                .equals(getInstance().getMapperIcon());
    }

    private boolean isMapperClass(@NotNull PsiElement element) {
        if (DumbService.isDumb(element.getProject())) {
            return false;
        }
        Language language = element.getLanguage();
        if (!language.isKindOf(JavaLanguage.INSTANCE)) {
            return false;
        }
        if (!(element instanceof PsiClass mayMapperClass)) {
            return false;
        }
        if (!mayMapperClass.isInterface() || mayMapperClass.isAnnotationType()) {
            return false;
        }
        String canonicalNs = MapperNamespace.fromPsiClass(mayMapperClass).getCanonicalName();
        return !canonicalNs.isEmpty() && MybatisMapperXmlIndex.hasMapper(element.getProject(), canonicalNs);
    }
}
