package com.baomidou.plugin.idea.mybatisx.system.contributor;

import com.baomidou.plugin.idea.mybatisx.dom.model.Mapper;
import com.baomidou.plugin.idea.mybatisx.inspection.MapperMethodInspection;
import com.baomidou.plugin.idea.mybatisx.smartjpa.component.mapping.CommentAnnotationMappingResolver;
import com.baomidou.plugin.idea.mybatisx.smartjpa.ui.SmartJpaCompletionProvider;
import com.baomidou.plugin.idea.mybatisx.util.MapperUtils;
import com.intellij.codeInsight.completion.CompletionContributor;
import com.intellij.codeInsight.completion.CompletionParameters;
import com.intellij.codeInsight.completion.CompletionResultSet;
import com.intellij.codeInsight.completion.CompletionType;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.highlighter.HighlighterIterator;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.util.Key;
import com.intellij.psi.CustomHighlighterTokenType;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiClassType;
import com.intellij.psi.PsiComment;
import com.intellij.psi.PsiDocCommentBase;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiInvalidElementAccessException;
import com.intellij.psi.PsiJavaCodeReferenceElement;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiReferenceList;
import com.intellij.psi.javadoc.PsiDocComment;
import com.intellij.psi.tree.IElementType;
import com.intellij.psi.util.PsiTreeUtil;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.NotNull;

import java.util.Optional;
import java.util.regex.Pattern;

/**
 * mapper的jpa方法提示
 */
@Slf4j
public class MapperMethodCompletionContributor extends CompletionContributor {

    /**
     * The constant FOUND.
     */
    public static final Key<Boolean> FOUND = Key.create("mapper.found");

    /**
     * The constant MAPPER.
     */
    public static final Key<PsiClass> MAPPER = Key.create("mapper.mapper");

    public static boolean inCommentOrLiteral(@NotNull CompletionParameters parameters) {
        HighlighterIterator iterator = parameters.getEditor().getHighlighter().createIterator(parameters.getOffset());
        if (iterator.atEnd()) {
            return false;
        }

        IElementType elementType = iterator.getTokenType();
        if (elementType == CustomHighlighterTokenType.WHITESPACE) {
            iterator.retreat();
            elementType = iterator.getTokenType();
        }
        return elementType == CustomHighlighterTokenType.LINE_COMMENT ||
            elementType == CustomHighlighterTokenType.MULTI_LINE_COMMENT ||
            elementType == CustomHighlighterTokenType.STRING ||
            elementType == CustomHighlighterTokenType.SINGLE_QUOTED_STRING;
    }

    /**
     * 填充变量
     * <p>
     * 这一层做验证
     *
     * @param parameters
     * @param result
     */
    @Override
    public void fillCompletionVariants(@NotNull CompletionParameters parameters, @NotNull CompletionResultSet result) {
        super.fillCompletionVariants(parameters, result);
        Editor editor = parameters.getEditor();
        Boolean found = editor.getUserData(FOUND);
        if (found != null && !found) {
            return;
        }
        PsiClass mapperClass = editor.getUserData(MAPPER);
        if (mapperClass == null) {
            PsiClass foundMapperClass = PsiTreeUtil.getParentOfType(parameters.getOriginalPosition(), PsiClass.class);
            Optional<PsiClass> mapperClassOptional = getIfIsMapper(foundMapperClass);
            if (mapperClassOptional.isPresent()) {
                mapperClass = mapperClassOptional.get();
                editor.putUserData(MAPPER, mapperClass);
                editor.putUserData(FOUND, true);
            } else {
                editor.putUserData(FOUND, false);
                return;
            }
        }
        if (!checkPosition(parameters)) {
            log.info("JPA 提示位置错误, 无法提示");
            return;
        }

        log.info("MapperMethodCompletionContributor.fillCompletionVariants start");

        try {
            SmartJpaCompletionProvider smartJpaCompletionProvider = new SmartJpaCompletionProvider();
            smartJpaCompletionProvider.addCompletion(parameters, result, mapperClass);
        } catch (ProcessCanceledException e) {
            log.info("未知的取消原因", e);
            throw e;
        } catch (PsiInvalidElementAccessException e) {
            log.info("无法访问节点", e);
        } catch (Throwable e) {
            log.error("自动提示异常", e);
        }

        log.info("MapperMethodCompletionContributor.fillCompletionVariants end");

    }

    /**
     * Check whether the given {@link PsiClass} is a MyBatis/MyBatis-Plus Mapper interface.
     *
     * @param mapperClass candidate mapper class
     * @return true if recognized as a mapper interface
     */
    public static boolean isMapperClass(PsiClass mapperClass) {
        return resolveIfIsMapper(mapperClass).isPresent();
    }

    /**
     * Find mapper class optional.
     *
     * @param mapperClass the mapperClass
     * @return the optional
     */
    @NotNull
    protected Optional<PsiClass> getIfIsMapper(PsiClass mapperClass) {
        return resolveIfIsMapper(mapperClass);
    }

    @NotNull
    private static Optional<PsiClass> resolveIfIsMapper(PsiClass mapperClass) {
        if (mapperClass == null) {
            return Optional.empty();
        }
        Optional<Mapper> firstMapper = MapperUtils.findFirstMapper(mapperClass.getProject(), mapperClass);
        if (firstMapper.isPresent()) {
            return Optional.of(mapperClass);
        }
        log.info("当前类不是mapper接口, 不提示. class: {}", mapperClass.getQualifiedName());
        Optional<PsiClass> psiMapper = getMapperIfHasAnnotation(mapperClass);
        if (psiMapper.isPresent()) {
            return psiMapper;
        }
        return getMapperIfExtendsFromMybatisPlus(mapperClass);
    }

    @NotNull
    private static Optional<PsiClass> getMapperIfHasAnnotation(PsiClass mapperClass) {
        // 支持 mapper 接口上面写 @Entity 注解（兼容 Java Javadoc 与 Kotlin KDoc）
        PsiDocComment docComment = mapperClass.getDocComment();
        if (docComment != null && docComment.findTagByName(CommentAnnotationMappingResolver.TABLE_ENTITY) != null) {
            return Optional.of(mapperClass);
        }
        PsiElement nav = mapperClass.getNavigationElement();
        if (nav != null) {
            PsiDocCommentBase docBase = PsiTreeUtil.getChildOfType(nav, PsiDocCommentBase.class);
            String commentText = docBase != null ? docBase.getText() : null;
            if (commentText == null) {
                PsiComment comment = PsiTreeUtil.getChildOfType(nav, PsiComment.class);
                if (comment != null && comment.getText().startsWith("/**")) {
                    commentText = comment.getText();
                }
            }
            if (commentText != null && Pattern.compile("@" + Pattern.quote(CommentAnnotationMappingResolver.TABLE_ENTITY) + "\\s+[\\w.$]+")
                .matcher(commentText).find()) {
                return Optional.of(mapperClass);
            }
        }
        return Optional.empty();
    }

    @NotNull
    private static Optional<PsiClass> getMapperIfExtendsFromMybatisPlus(PsiClass mapperClass) {
        final PsiReferenceList extendsList = mapperClass.getExtendsList();
        if (extendsList != null) {
            final PsiJavaCodeReferenceElement[] referenceElements = extendsList.getReferenceElements();
            for (PsiJavaCodeReferenceElement referenceElement : referenceElements) {
                final String qualifiedName = referenceElement.getQualifiedName();
                if (MapperMethodInspection.MYBATIS_PLUS_BASE_MAPPER_NAMES.contains(qualifiedName)) {
                    return Optional.of(mapperClass);
                }
            }
        }
        // 兼容 Kotlin LightClass (extendsList.getReferenceElements() 可能为空) 以及多层继承
        for (PsiClassType superType : mapperClass.getExtendsListTypes()) {
            PsiClass resolved = superType.resolve();
            if (resolved != null && MapperMethodInspection.MYBATIS_PLUS_BASE_MAPPER_NAMES.contains(resolved.getQualifiedName())) {
                return Optional.of(mapperClass);
            }
        }
        JavaPsiFacade javaPsiFacade = JavaPsiFacade.getInstance(mapperClass.getProject());
        for (String baseMapperName : MapperMethodInspection.MYBATIS_PLUS_BASE_MAPPER_NAMES) {
            PsiClass baseMapperClass = javaPsiFacade.findClass(baseMapperName, mapperClass.getResolveScope());
            if (baseMapperClass != null && mapperClass.isInheritor(baseMapperClass, true)) {
                return Optional.of(mapperClass);
            }
        }
        return Optional.empty();
    }


    private boolean checkPosition(CompletionParameters parameters) {
        if (parameters.getCompletionType() != CompletionType.BASIC) {
            log.info("类型不是 BASIC");
            return false;
        }

        // 验证当前类必须是接口
        PsiElement originalPosition = parameters.getOriginalPosition();

        PsiMethod currentMethod = PsiTreeUtil.getParentOfType(originalPosition, PsiMethod.class);
        if (currentMethod != null) {
            log.info("当前位置在方法体内部, 不提示");
            return false;
        }

        PsiClass mapperClass = PsiTreeUtil.getParentOfType(originalPosition, PsiClass.class);
        if (mapperClass == null || !mapperClass.isInterface()) {
            log.info("当前类不是接口, 不提示");
            return false;
        }
        if (inCommentOrLiteral(parameters)) {
            log.info("注释区间不提示");
            return false;
        }
        return true;
    }

}
