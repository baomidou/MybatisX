package com.baomidou.plugin.idea.mybatisx.kotlin.contributor;

import com.baomidou.plugin.idea.mybatisx.kotlin.util.KotlinPsiUtils;
import com.baomidou.plugin.idea.mybatisx.smartjpa.ui.SmartJpaCompletionProvider;
import com.baomidou.plugin.idea.mybatisx.system.contributor.MapperMethodCompletionContributor;
import com.intellij.codeInsight.completion.CompletionContributor;
import com.intellij.codeInsight.completion.CompletionParameters;
import com.intellij.codeInsight.completion.CompletionResultSet;
import com.intellij.codeInsight.completion.CompletionType;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiComment;
import com.intellij.psi.PsiDocCommentBase;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiInvalidElementAccessException;
import com.intellij.psi.tree.IElementType;
import com.intellij.psi.util.PsiTreeUtil;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.kotlin.lexer.KtTokens;
import org.jetbrains.kotlin.psi.KtAnnotationEntry;
import org.jetbrains.kotlin.psi.KtClass;
import org.jetbrains.kotlin.psi.KtClassBody;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtModifierList;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtParameterList;
import org.jetbrains.kotlin.psi.KtStringTemplateExpression;
import org.jetbrains.kotlin.psi.KtTypeParameterList;
import org.jetbrains.kotlin.psi.KtTypeReference;

import java.util.Optional;

/**
 * SmartJPA method name completion contributor for Kotlin Mapper interfaces.
 */
@Slf4j
public class KotlinMapperMethodCompletionContributor extends CompletionContributor {

    @Override
    public void fillCompletionVariants(@NotNull CompletionParameters parameters, @NotNull CompletionResultSet result) {
        super.fillCompletionVariants(parameters, result);

        KtClass ktClass = resolveValidMapperInterface(parameters);
        if (ktClass == null) {
            return;
        }

        Optional<PsiClass> mapperClassOpt = KotlinPsiUtils.toPsiClass(ktClass);
        if (mapperClassOpt.isEmpty()) {
            return;
        }
        PsiClass mapperClass = mapperClassOpt.get();
        if (!MapperMethodCompletionContributor.isMapperClass(mapperClass)) {
            return;
        }

        try {
            new SmartJpaCompletionProvider().addCompletion(parameters, result, mapperClass);
        } catch (ProcessCanceledException e) {
            throw e;
        } catch (PsiInvalidElementAccessException e) {
            log.info("Kotlin JPA completion skipped due to invalid PSI element", e);
        } catch (Throwable e) {
            log.error("Kotlin JPA 自动提示异常", e);
        }
    }

    @Nullable
    private KtClass resolveValidMapperInterface(@NotNull CompletionParameters parameters) {
        if (parameters.getCompletionType() != CompletionType.BASIC) {
            return null;
        }
        PsiElement position = parameters.getPosition();
        if (isInCommentOrLiteral(parameters, position)) {
            return null;
        }

        KtClassOrObject enclosingClassOrObject = PsiTreeUtil.getParentOfType(position, KtClassOrObject.class, false);
        if (!(enclosingClassOrObject instanceof KtClass ktClass) || !ktClass.isInterface()) {
            return null;
        }

        KtClassBody classBody = PsiTreeUtil.getParentOfType(position, KtClassBody.class, false);
        if (classBody == null || classBody.getParent() != ktClass
            || position == classBody.getLBrace() || position == classBody.getRBrace()) {
            return null;
        }

        if (PsiTreeUtil.getParentOfType(position, KtAnnotationEntry.class, false) != null
            || PsiTreeUtil.getParentOfType(position, KtParameterList.class, false) != null
            || PsiTreeUtil.getParentOfType(position, KtTypeParameterList.class, false) != null) {
            return null;
        }

        KtNamedFunction ktFunction = PsiTreeUtil.getParentOfType(position, KtNamedFunction.class, false);
        if (ktFunction != null) {
            return isIncompleteClassLevelFunction(parameters, ktFunction, classBody, position) ? ktClass : null;
        }

        if (PsiTreeUtil.getParentOfType(position, KtTypeReference.class, false) != null
            || PsiTreeUtil.getParentOfType(position, KtModifierList.class, false) != null) {
            return null;
        }

        KtDeclaration enclosingDecl = PsiTreeUtil.getParentOfType(position, KtDeclaration.class, false);
        if (enclosingDecl != null && enclosingDecl != ktClass) {
            return null;
        }

        return ktClass;
    }

    private boolean isIncompleteClassLevelFunction(@NotNull CompletionParameters parameters,
                                                   @NotNull KtNamedFunction ktFunction,
                                                   @NotNull KtClassBody classBody,
                                                   @NotNull PsiElement position) {
        if (ktFunction.getParent() != classBody
            || ktFunction.hasBody()
            || ktFunction.getTypeReference() != null) {
            return false;
        }
        if (PsiTreeUtil.getParentOfType(position, KtModifierList.class, false) != null) {
            return false;
        }
        // Kotlin CompletionInitializationContributor inserts "IntellijIdeaRulezzz.f()" after `fun `,
        // causing the copy file to parse a synthetic receiver and empty "()". Inspect original PSI instead.
        PsiElement origElement = parameters.getOriginalPosition();
        if (origElement == null && parameters.getOffset() > 0) {
            origElement = parameters.getOriginalFile().findElementAt(parameters.getOffset() - 1);
        }
        KtNamedFunction origFunction = PsiTreeUtil.getParentOfType(origElement, KtNamedFunction.class, false);
        if (origFunction == null && origElement instanceof com.intellij.psi.PsiWhiteSpace) {
            PsiElement prev = PsiTreeUtil.skipWhitespacesBackward(origElement);
            if (prev instanceof KtNamedFunction prevFn) {
                origFunction = prevFn;
                origElement = null;
            }
        }
        if (origFunction == null) {
            return false;
        }
        if (origFunction.getValueParameterList() != null
            || origFunction.hasBody()
            || origFunction.getTypeReference() != null
            || origFunction.getReceiverTypeReference() != null) {
            return false;
        }
        PsiElement origName = origFunction.getNameIdentifier();
        return origName == null || origElement == null || PsiTreeUtil.isAncestor(origName, origElement, false);
    }

    private boolean isInCommentOrLiteral(@NotNull CompletionParameters parameters, @NotNull PsiElement position) {
        if (MapperMethodCompletionContributor.inCommentOrLiteral(parameters)) {
            return true;
        }
        IElementType tokenType = position.getNode() != null ? position.getNode().getElementType() : null;
        if (tokenType != null && (KtTokens.COMMENTS.contains(tokenType) || KtTokens.STRINGS.contains(tokenType))) {
            return true;
        }
        return PsiTreeUtil.getParentOfType(position, PsiComment.class, false) != null
            || PsiTreeUtil.getParentOfType(position, PsiDocCommentBase.class, false) != null
            || PsiTreeUtil.getParentOfType(position, KtStringTemplateExpression.class, false) != null;
    }
}
