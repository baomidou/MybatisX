package com.baomidou.plugin.idea.mybatisx.highlight;

import com.intellij.extapi.psi.ASTWrapperPsiElement;
import com.intellij.lang.ASTNode;
import com.intellij.psi.ContributedReferenceHost;
import com.intellij.psi.PsiReference;
import com.intellij.psi.impl.source.resolve.reference.ReferenceProvidersRegistry;
import org.jetbrains.annotations.NotNull;

/**
 * Composite PSI element wrapping a MyBatis {@code #{...}} placeholder token inside {@link MyBatisXSqlFile}
 * so reference contributors can attach independent sub-range {@link PsiReference}s for the variable
 * and options such as {@code jdbcType=VARCHAR}.
 */
public class MyBatisXSqlPlaceholderElement extends ASTWrapperPsiElement implements ContributedReferenceHost {

    public MyBatisXSqlPlaceholderElement(@NotNull ASTNode node) {
        super(node);
    }

    @Override
    public PsiReference @NotNull [] getReferences() {
        return ReferenceProvidersRegistry.getReferencesFromProviders(this);
    }
}
