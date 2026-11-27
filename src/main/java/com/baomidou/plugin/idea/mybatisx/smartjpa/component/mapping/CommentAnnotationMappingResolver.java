package com.baomidou.plugin.idea.mybatisx.smartjpa.component.mapping;


import com.baomidou.plugin.idea.mybatisx.smartjpa.component.TxField;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiComment;
import com.intellij.psi.PsiDocCommentBase;
import com.intellij.psi.PsiElement;
import com.intellij.psi.javadoc.PsiDocComment;
import com.intellij.psi.javadoc.PsiDocTag;
import com.intellij.psi.javadoc.PsiDocTagValue;
import com.intellij.psi.util.PsiTreeUtil;
import org.apache.commons.lang3.StringUtils;

import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 在接口上加入注释, 注释内部加入注解:  @Entity com.xx.xx.User
 */
public class CommentAnnotationMappingResolver extends JpaMappingResolver implements EntityMappingResolver {


    /**
     * The constant TABLE_ENTITY.
     */
    public static final String TABLE_ENTITY = "Entity";

    public static final String TABLE_NAME = "TableName";

    @Override
    public List<TxField> findFields(PsiClass mapperClass, PsiClass entityClass) {
        return initDataByCamel(entityClass);
    }

    @Override
    public Optional<PsiClass> findEntity(PsiClass mapperClass) {
        String entityText = findDocTagValue(mapperClass, TABLE_ENTITY);
        if (StringUtils.isNotBlank(entityText)) {
            JavaPsiFacade instance = JavaPsiFacade.getInstance(mapperClass.getProject());
            PsiClass entityClass = instance.findClass(entityText, mapperClass.getResolveScope());
            if (entityClass != null) {
                return Optional.of(entityClass);
            }
        }
        return Optional.empty();
    }

    @Override
    public Optional<String> findTableName(PsiClass entityClass) {
        String tableNameText = findDocTagValue(entityClass, TABLE_NAME);
        if (StringUtils.isNotBlank(tableNameText)) {
            return Optional.of(tableNameText);
        }
        return getTableNameByJpa(entityClass);
    }

    private String findDocTagValue(PsiClass psiClass, String tagName) {
        if (psiClass == null) {
            return null;
        }
        PsiDocComment docComment = psiClass.getDocComment();
        if (docComment != null) {
            PsiDocTag docTag = docComment.findTagByName(tagName);
            if (docTag != null) {
                PsiDocTagValue valueElement = docTag.getValueElement();
                if (valueElement != null && StringUtils.isNotBlank(valueElement.getText())) {
                    return valueElement.getText().trim();
                }
            }
        }
        // 兼容 Kotlin KDoc 等非 Java PsiDocComment 实现
        PsiElement nav = psiClass.getNavigationElement();
        if (nav != null) {
            PsiDocCommentBase docBase = PsiTreeUtil.getChildOfType(nav, PsiDocCommentBase.class);
            String commentText = docBase != null ? docBase.getText() : null;
            if (commentText == null) {
                PsiComment comment = PsiTreeUtil.getChildOfType(nav, PsiComment.class);
                if (comment != null && comment.getText().startsWith("/**")) {
                    commentText = comment.getText();
                }
            }
            if (commentText != null) {
                Matcher matcher = Pattern.compile("@" + Pattern.quote(tagName) + "\\s+([\\w.$]+)").matcher(commentText);
                if (matcher.find()) {
                    return matcher.group(1);
                }
            }
        }
        return null;
    }

}
