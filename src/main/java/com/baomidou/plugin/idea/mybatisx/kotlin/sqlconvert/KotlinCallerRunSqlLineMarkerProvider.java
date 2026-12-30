package com.baomidou.plugin.idea.mybatisx.kotlin.sqlconvert;

import com.baomidou.plugin.idea.mybatisx.i18n.MybatisXBundle;
import com.baomidou.plugin.idea.mybatisx.sqlconvert.ide.CallerRunSqlLineMarkerProvider;
import com.intellij.codeInsight.daemon.LineMarkerInfo;
import com.intellij.codeInsight.daemon.LineMarkerProviderDescriptor;
import com.intellij.icons.AllIcons;
import com.intellij.psi.PsiElement;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.Icon;
import java.util.Collection;
import java.util.List;

/**
 * Gutter "Run SQL" icon provider for Kotlin caller-site MyBatis-Plus 2 / 3 {@code BaseMapper},
 * custom Mapper, and {@code KtQueryWrapper} / Service chain calls.
 */
public class KotlinCallerRunSqlLineMarkerProvider extends LineMarkerProviderDescriptor {

    @Override
    public @NotNull String getName() {
        return MybatisXBundle.message("sqlConvert.kotlinCallerGutter.providerName");
    }

    @Override
    public @NotNull Icon getIcon() {
        return AllIcons.Actions.Execute;
    }

    @Override
    public @Nullable LineMarkerInfo<?> getLineMarkerInfo(@NotNull PsiElement element) {
        return null;
    }

    @Override
    public void collectSlowLineMarkers(@NotNull List<? extends PsiElement> elements,
                                       @NotNull Collection<? super LineMarkerInfo<?>> result) {
        CallerRunSqlLineMarkerProvider.collectLineMarkersForLeaves(elements, result);
    }
}
