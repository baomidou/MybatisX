package com.baomidou.plugin.idea.mybatisx.kotlin.smartjpa;

import com.baomidou.plugin.idea.mybatisx.smartjpa.common.iftest.ConditionFieldWrapper;
import com.baomidou.plugin.idea.mybatisx.smartjpa.common.iftest.NeverContainsFieldWrapper;
import com.baomidou.plugin.idea.mybatisx.smartjpa.component.TxField;
import com.intellij.codeInsight.intention.preview.IntentionPreviewInfo;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Optional;

/**
 * Intention action for generating Kotlin Mapper method and MyBatis XML statement from JPA method name.
 */
public class GenerateKotlinSmartJpaAction extends GenerateKotlinSmartJpaAdvanceAction {

    @NotNull
    @Override
    public String getText() {
        return "[MybatisX] Generate Mybatis Sql";
    }

    @Override
    protected Optional<ConditionFieldWrapper> getConditionFieldWrapper(@NotNull Project project,
                                                                       String defaultDateWord,
                                                                       List<TxField> allFields,
                                                                       List<String> resultFields,
                                                                       List<String> conditionFields,
                                                                       PsiClass entityClass,
                                                                       boolean isSelect,
                                                                       boolean supportOptional) {
        return Optional.of(new NeverContainsFieldWrapper(project, allFields));
    }

    @Override
    public boolean startInWriteAction() {
        return true;
    }

    @Override
    public @NotNull IntentionPreviewInfo generatePreview(@NotNull Project project, @NotNull Editor editor, @NotNull PsiFile file) {
        return IntentionPreviewInfo.EMPTY;
    }
}
