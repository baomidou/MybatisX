package com.baomidou.plugin.idea.mybatisx.smartjpa.common.iftest;

import com.baomidou.plugin.idea.mybatisx.dom.model.Mapper;
import com.baomidou.plugin.idea.mybatisx.setting.MybatisXSettings;
import com.baomidou.plugin.idea.mybatisx.smartjpa.common.MapperClassGenerateFactory;
import com.baomidou.plugin.idea.mybatisx.smartjpa.common.appender.JdbcTypeUtils;
import com.baomidou.plugin.idea.mybatisx.smartjpa.component.TxField;
import com.baomidou.plugin.idea.mybatisx.smartjpa.operate.generate.EmptyGenerator;
import com.baomidou.plugin.idea.mybatisx.smartjpa.operate.generate.Generator;
import com.baomidou.plugin.idea.mybatisx.smartjpa.operate.generate.MybatisXmlGenerator;
import com.intellij.openapi.project.Project;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * The type Never contains field wrapper.
 *
 * @author ls9527
 */
public class NeverContainsFieldWrapper implements ConditionFieldWrapper {
    private final Project project;
    private final Map<String, TxField> txFieldMap;
    private Mapper mapper;

    public NeverContainsFieldWrapper(Project project, List<TxField> allFields) {
        this.project = project;
        txFieldMap = allFields.stream().collect(Collectors.toMap(TxField::getFieldName, x -> x, (a, b) -> a));
    }

    @Override
    public String wrapConditionText(String fieldName, String templateText) {
        return templateText;
    }

    @Override
    public String wrapWhere(String content) {
        return "where \n" + content;
    }

    /**
     * 默认的 查询所有字段的方式
     *
     * @return
     */
    @Override
    public String getAllFields() {
        return "<include refid=\"Base_Column_List\" />";
    }

    @Override
    public String getResultMap() {
        return "BaseResultMap";
    }

    @Override
    public String getResultType() {
        return null;
    }

    @Override
    public Boolean isResultType() {
        return false;
    }

    @Override
    public Generator getGenerator(MapperClassGenerateFactory mapperClassGenerateFactory) {
        if (mapper == null) {
            return new EmptyGenerator();
        }
        return new MybatisXmlGenerator(mapperClassGenerateFactory, mapper, project);
    }

    @Override
    public void setMapper(Mapper mapper) {
        this.mapper = mapper;
    }

    @Override
    public String wrapDefaultDateIfNecessary(String columnName, String fieldValue) {
        return fieldValue;
    }

    @Override
    public List<String> getDefaultDateList() {
        return Collections.emptyList();
    }

    @Override
    public List<TxField> getResultTxFields() {
        return Collections.emptyList();
    }

    @Override
    public int getNewline() {
        return 3;
    }

    @Override
    public String wrapperField(String originName, String name, String canonicalTypeText) {
        TxField txField = txFieldMap.get(originName);
        if (txField != null) {
            String jdbcType = txField.getJdbcType();
            if (jdbcType != null) {
                return "#{" + name +
                    ",jdbcType=" + jdbcType +
                    "}";
            }
        }
        // 默认jdbcType 映射方式
        return JdbcTypeUtils.wrapperField(name, canonicalTypeText);
    }

    @Override
    public String wrapperBetweenCondition(String fieldName, String begin, String end, String canonicalTypeText) {
        return canonicalTypeText;
    }

    @Override
    public boolean isOptionalMode() {
        return MybatisXSettings.getInstance().isJpaOptionalMode();
    }
}
