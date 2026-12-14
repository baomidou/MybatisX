package com.baomidou.plugin.idea.mybatisx.provider;

import com.baomidou.plugin.idea.mybatisx.dom.model.Mapper;
import com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings;
import com.baomidou.plugin.idea.mybatisx.util.MapperUtils;
import com.intellij.ide.IconProvider;
import com.intellij.lang.Language;
import com.intellij.lang.java.JavaLanguage;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.util.IconLoader;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.*;
import java.util.Collection;

import static com.baomidou.plugin.idea.mybatisx.util.Icons.IMAGES_MAPPER_METHOD_SVG;
import static com.baomidou.plugin.idea.mybatisx.util.Icons.IMAGES_STATEMENT_SVG;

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
            return IconLoader.getIcon(IMAGES_STATEMENT_SVG, this.getClass());
        }
        if (MapperUtils.isElementWithinMybatisFile(element)) {
            return IconLoader.getIcon(IMAGES_MAPPER_METHOD_SVG, this.getClass());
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
        if (!mayMapperClass.isInterface()) {
            return false;
        }

        Collection<Mapper> mappers = MapperUtils.findMappers(element.getProject(), mayMapperClass);
        return !mappers.isEmpty();
    }
}
