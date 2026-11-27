package com.baomidou.plugin.idea.mybatisx.smartjpa.ui;

import com.baomidou.plugin.idea.mybatisx.smartjpa.common.SyntaxAppender;
import com.baomidou.plugin.idea.mybatisx.smartjpa.component.TxField;
import com.baomidou.plugin.idea.mybatisx.smartjpa.component.mapping.EntityMappingHolder;
import com.baomidou.plugin.idea.mybatisx.smartjpa.component.mapping.EntityMappingResolverFactory;
import com.baomidou.plugin.idea.mybatisx.smartjpa.db.adaptor.DbmsAdaptor;
import com.baomidou.plugin.idea.mybatisx.smartjpa.operate.manager.AreaOperateManager;
import com.baomidou.plugin.idea.mybatisx.smartjpa.operate.manager.AreaOperateManagerFactory;
import com.intellij.codeInsight.completion.CompletionParameters;
import com.intellij.codeInsight.completion.CompletionResultSet;
import com.intellij.codeInsight.completion.CompletionUtil;
import com.intellij.codeInsight.completion.InsertHandler;
import com.intellij.codeInsight.completion.JavaCompletionSorting;
import com.intellij.codeInsight.completion.PrioritizedLookupElement;
import com.intellij.codeInsight.lookup.LookupElement;
import com.intellij.codeInsight.lookup.LookupElementBuilder;
import com.intellij.lang.java.JavaLanguage;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.IconLoader;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiClass;
import com.intellij.sql.dialects.SqlLanguageDialect;
import com.intellij.sql.psi.SqlPsiFacade;
import lombok.extern.slf4j.Slf4j;
import org.jetbrains.annotations.NotNull;

import java.util.LinkedList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import static com.baomidou.plugin.idea.mybatisx.util.Icons.IMAGES_MAPPER_METHOD_SVG;

/**
 * The type Smart jpa completion provider.
 */
@Slf4j
public class SmartJpaCompletionProvider {

    /**
     * Add completion.
     *
     * @param parameters  the parameters
     * @param result      the result
     * @param mapperClass the mapper class
     */
    public void addCompletion(@NotNull final CompletionParameters parameters, @NotNull final CompletionResultSet result, PsiClass mapperClass) {
        String prefix = CompletionUtil.findJavaIdentifierPrefix(parameters);
        // 按照 mybatisplus3 > mybatisplus2 > resultMap 的顺序查找映射关系
        final Optional<AreaOperateManager> operateManagerOptional = getAreaOperateManager(mapperClass, parameters);
        if (operateManagerOptional.isEmpty()) {
            log.info("不支持的区域操作管理器, prefix: {} ", prefix);
            return;
        }
        AreaOperateManager areaOperateManager = operateManagerOptional.get();
        // 添加排序（仅对 Java 语言启用 JavaCompletionSorting，避免干扰 Kotlin 等其他语言）
        CompletionResultSet completionResultSet = parameters.getPosition().getLanguage().isKindOf(JavaLanguage.INSTANCE)
            ? JavaCompletionSorting.addJavaSorting(parameters, result)
            : result;

        final LinkedList<SyntaxAppender> splitList = areaOperateManager.splitAppenderByText(prefix);

        if (!splitList.isEmpty()) {
            final SyntaxAppender last = splitList.getLast();
            last.pollLast(splitList);
        }
        // 将语句划分为可以划分的字符串
        final String splitString = splitList.stream().map(SyntaxAppender::getText).collect(Collectors.joining());

        // 获得一个完成结果集,  可能是原先的也可能是新的
        completionResultSet = this.getCompletionResultSet(completionResultSet, prefix, splitString);

        // 获得提示列表
        List<String> appendList;
        if (!splitList.isEmpty()) {
            appendList = areaOperateManager.getCompletionContent(splitList);
        } else {
            appendList = areaOperateManager.getCompletionContent();
        }
        // 自动提示
        SmartJpaCompletionInsertHandler daoCompletionInsertHandler =
            new SmartJpaCompletionInsertHandler(parameters.getEditor(), parameters.getEditor().getProject());
        // 通用字段
        List<LookupElement> lookupElementList = appendList.stream()
            .map(x -> buildLookupElement(x, daoCompletionInsertHandler))
            .collect(Collectors.toList());
        // 添加到提示
        completionResultSet.addAllElements(lookupElementList);
    }

    /**
     * 初始化实体映射与方言对应的区域操作管理器
     *
     * @param mapperClass the mapper class
     * @param parameters  the completion parameters
     * @return the area operate manager
     */
    @NotNull
    private Optional<AreaOperateManager> getAreaOperateManager(PsiClass mapperClass, @NotNull CompletionParameters parameters) {
        Editor editor = parameters.getEditor();
        Project project = editor.getProject();
        if (project == null) {
            return Optional.empty();
        }
        EntityMappingResolverFactory entityMappingResolverFactory = new EntityMappingResolverFactory(project);
        EntityMappingHolder entityMappingHolder = entityMappingResolverFactory.searchEntity(mapperClass);
        PsiClass entityClass = entityMappingHolder.getEntityClass();

        if (entityClass == null) {
            return Optional.empty();
        }
        // 第一次初始化
        List<TxField> mappingField = entityMappingHolder.getFields();
        // 旗舰版根据配置生成, 社区版固定为mysql的形式
        DbmsAdaptor dbms = DbmsAdaptor.MYSQL;
        try {
            VirtualFile virtualFile = parameters.getOriginalFile().getVirtualFile();
            if (virtualFile == null && mapperClass.getContainingFile() != null) {
                virtualFile = mapperClass.getContainingFile().getVirtualFile();
            }
            if (virtualFile != null) {
                SqlPsiFacade instance = SqlPsiFacade.getInstance(project);
                SqlLanguageDialect dialectMapping = instance.getDialectMapping(virtualFile);
                if (dialectMapping != null) {
                    dbms = DbmsAdaptor.castOf(dialectMapping.getDbms());
                }
            }
        } catch (NoClassDefFoundError ignore) {
        }

        AreaOperateManager areaOperateManager = AreaOperateManagerFactory.getAreaOperateManagerByDbms(dbms,
            mappingField,
            entityClass,
            null,
            null);

        return Optional.of(areaOperateManager);
    }


    @NotNull
    private CompletionResultSet getCompletionResultSet(@NotNull final CompletionResultSet resultSet,
                                                       final String prefix,
                                                       final String splitString) {
        CompletionResultSet completionResultSet = resultSet;
        if (prefix.length() >= splitString.length()) {
            final String newFragmentPrefix = prefix.substring(splitString.length());
            completionResultSet = completionResultSet.withPrefixMatcher(newFragmentPrefix);
            log.info("getCompletionResultSet changed prefix: {}", completionResultSet.getPrefixMatcher().getPrefix());
        }
        return completionResultSet;
    }


    private LookupElement buildLookupElement(final String str, InsertHandler<LookupElement> insertHandler) {
        LookupElementBuilder builder = LookupElementBuilder.create(str)
            .withIcon(IconLoader.getIcon(IMAGES_MAPPER_METHOD_SVG, this.getClass()))
            .bold()
            .withInsertHandler(insertHandler);
        return PrioritizedLookupElement.withPriority(builder, 100.0);
    }
}
