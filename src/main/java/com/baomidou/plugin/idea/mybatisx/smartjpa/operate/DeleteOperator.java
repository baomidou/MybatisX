package com.baomidou.plugin.idea.mybatisx.smartjpa.operate;


import com.baomidou.plugin.idea.mybatisx.dom.model.Mapper;
import com.baomidou.plugin.idea.mybatisx.setting.config.StatementGenerators;
import com.baomidou.plugin.idea.mybatisx.smartjpa.common.MapperClassGenerateFactory;
import com.baomidou.plugin.idea.mybatisx.smartjpa.common.SyntaxAppender;
import com.baomidou.plugin.idea.mybatisx.smartjpa.common.appender.AreaSequence;
import com.baomidou.plugin.idea.mybatisx.smartjpa.common.appender.CompositeAppender;
import com.baomidou.plugin.idea.mybatisx.smartjpa.common.appender.CustomAreaAppender;
import com.baomidou.plugin.idea.mybatisx.smartjpa.common.appender.CustomFieldAppender;
import com.baomidou.plugin.idea.mybatisx.smartjpa.common.appender.CustomJoinAppender;
import com.baomidou.plugin.idea.mybatisx.smartjpa.common.factory.ConditionAppenderFactory;
import com.baomidou.plugin.idea.mybatisx.smartjpa.common.factory.ResultAppenderFactory;
import com.baomidou.plugin.idea.mybatisx.smartjpa.common.iftest.ConditionFieldWrapper;
import com.baomidou.plugin.idea.mybatisx.smartjpa.component.TxField;
import com.baomidou.plugin.idea.mybatisx.smartjpa.component.TxParameter;
import com.baomidou.plugin.idea.mybatisx.smartjpa.component.TxReturnDescriptor;
import com.baomidou.plugin.idea.mybatisx.smartjpa.operate.generate.Generator;
import com.baomidou.plugin.idea.mybatisx.smartjpa.operate.manager.StatementBlock;
import com.baomidou.plugin.idea.mybatisx.smartjpa.util.SyntaxAppenderWrapper;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiMethod;

import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Set;

/**
 * The type Delete operator.
 */
public class DeleteOperator extends BaseOperatorManager {

    private final Set<String> primaryKeyNames = new HashSet<>();

    /**
     * Instantiates a new Delete operator.
     *
     * @param mappingField the mapping field
     */
    public DeleteOperator(final List<TxField> mappingField) {
        super.setOperatorNameList(StatementGenerators.DELETE_GENERATOR.getPatterns());
        for (TxField field : mappingField) {
            if (Boolean.TRUE.equals(field.getPrimaryKey())) {
                if (field.getFieldName() != null) {
                    primaryKeyNames.add(field.getFieldName());
                }
                if (field.getColumnName() != null) {
                    primaryKeyNames.add(field.getColumnName());
                }
            }
        }
        this.init(mappingField);
    }


    /**
     * Init.
     *
     * @param mappingField the mapping field
     */
    public void init(final List<TxField> mappingField) {
        for (String areaName : getOperatorNameList()) {
            // 没有结果集字段
            final ResultAppenderFactory resultAppenderFactory = new DeleteResultAppenderFactory(areaName);
            ConditionAppenderFactory conditionAppenderFactory = new ConditionAppenderFactory(areaName, mappingField);
            for (TxField field : mappingField) {
                // 区域条件 : delete + By + field
                CompositeAppender areaByAppender = new CompositeAppender(
                    CustomAreaAppender.createCustomAreaAppender(areaName, ResultAppenderFactory.RESULT, AreaSequence.AREA, AreaSequence.RESULT, resultAppenderFactory),
                    CustomAreaAppender.createCustomAreaAppender("By", "By", AreaSequence.AREA, AreaSequence.CONDITION, conditionAppenderFactory),
                    new CustomFieldAppender(field, AreaSequence.CONDITION)
                );
                resultAppenderFactory.registerAppender(areaByAppender);

                // 区域条件 : delete  By : and + field
                CompositeAppender andAppender = new CompositeAppender(
                    new CustomJoinAppender("And", " AND", AreaSequence.CONDITION),
                    new CustomFieldAppender(field, AreaSequence.CONDITION)
                );
                resultAppenderFactory.registerAppender(andAppender);

                // 区域条件 : delete  By : or + field
                CompositeAppender orAppender = new CompositeAppender(
                    new CustomJoinAppender("Or", " OR", AreaSequence.CONDITION),
                    new CustomFieldAppender(field, AreaSequence.CONDITION)
                );
                resultAppenderFactory.registerAppender(orAppender);
            }

            StatementBlock statementBlock = new StatementBlock();
            statementBlock.setTagName(areaName);
            statementBlock.setResultAppenderFactory(resultAppenderFactory);
            statementBlock.setConditionAppenderFactory(conditionAppenderFactory);
            statementBlock.setReturnWrapper(TxReturnDescriptor.createByOrigin(null, "int"));
            this.registerStatementBlock(statementBlock);
        }

    }

    @Override
    public String getTagName() {
        return "delete";
    }

    @Override
    public void generateMapperXml(String id,
                                  LinkedList<SyntaxAppender> jpaList,
                                  PsiClass entityClass,
                                  PsiMethod psiMethod,
                                  String tableName,
                                  Generator mybatisXmlGenerator,
                                  ConditionFieldWrapper conditionFieldWrapper,
                                  List<TxField> resultFields) {
        ConditionFieldWrapper safeWrapper = wrapPrimaryKeySafe(conditionFieldWrapper);
        String mapperXml = super.generateXml(jpaList, entityClass, psiMethod, tableName, safeWrapper);
        mybatisXmlGenerator.generateDelete(id, mapperXml);
    }

    /**
     * 主键作为删除条件时禁止包裹 {@code <if test="...">}，避免传参为空时触发全表删除。
     */
    ConditionFieldWrapper wrapPrimaryKeySafe(ConditionFieldWrapper delegate) {
        if (primaryKeyNames.isEmpty() || delegate == null) {
            return delegate;
        }
        return new PrimaryKeySafeConditionFieldWrapper(delegate, primaryKeyNames);
    }

    private static class PrimaryKeySafeConditionFieldWrapper implements ConditionFieldWrapper {
        private final ConditionFieldWrapper delegate;
        private final Set<String> primaryKeyNames;

        private PrimaryKeySafeConditionFieldWrapper(ConditionFieldWrapper delegate, Set<String> primaryKeyNames) {
            this.delegate = delegate;
            this.primaryKeyNames = primaryKeyNames;
        }

        @Override
        public String wrapConditionText(String fieldName, String templateText) {
            if (primaryKeyNames.contains(fieldName)) {
                return templateText;
            }
            return delegate.wrapConditionText(fieldName, templateText);
        }

        @Override
        public String wrapWhere(String content) {
            return delegate.wrapWhere(content);
        }

        @Override
        public String getAllFields() {
            return delegate.getAllFields();
        }

        @Override
        public String getResultMap() {
            return delegate.getResultMap();
        }

        @Override
        public String getResultType() {
            return delegate.getResultType();
        }

        @Override
        public Boolean isResultType() {
            return delegate.isResultType();
        }

        @Override
        public Generator getGenerator(MapperClassGenerateFactory mapperClassGenerateFactory) {
            return delegate.getGenerator(mapperClassGenerateFactory);
        }

        @Override
        public void setMapper(Mapper mapper) {
            delegate.setMapper(mapper);
        }

        @Override
        public String wrapDefaultDateIfNecessary(String columnName, String fieldValue) {
            return delegate.wrapDefaultDateIfNecessary(columnName, fieldValue);
        }

        @Override
        public List<String> getDefaultDateList() {
            return delegate.getDefaultDateList();
        }

        @Override
        public List<TxField> getResultTxFields() {
            return delegate.getResultTxFields();
        }

        @Override
        public int getNewline() {
            return delegate.getNewline();
        }

        @Override
        public String wrapperField(String originName, String name, String canonicalTypeText) {
            return delegate.wrapperField(originName, name, canonicalTypeText);
        }

        @Override
        public String wrapperBetweenCondition(String fieldName, String begin, String end, String templateText) {
            if (primaryKeyNames.contains(fieldName)) {
                return templateText;
            }
            return delegate.wrapperBetweenCondition(fieldName, begin, end, templateText);
        }

        @Override
        public boolean isOptionalMode() {
            return delegate.isOptionalMode();
        }
    }

    private static class DeleteResultAppenderFactory extends ResultAppenderFactory {

        /**
         * Instantiates a new Delete result appender factory.
         *
         * @param pattern the pattern
         */
        public DeleteResultAppenderFactory(String pattern) {
            super(pattern);
        }

        @Override
        public String getTemplateText(String tableName, PsiClass entityClass,
                                      LinkedList<TxParameter> parameters,
                                      LinkedList<SyntaxAppenderWrapper> collector, ConditionFieldWrapper conditionFieldWrapper) {


            return "delete from " + tableName;
        }
    }
}
